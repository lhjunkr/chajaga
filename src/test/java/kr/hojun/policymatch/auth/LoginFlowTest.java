package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.auth.FakeLoginServer.Answer;
import kr.hojun.policymatch.member.MemberSessions;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClientException;

/** 로그인 버튼을 누른 때부터 탈퇴까지, 실제 톰캣과 가짜 로그인 회사로 확인한다. (D-085 ~ D-089) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"kakao.login.admin-key=test-admin-key", "admin.kakao-member-nos=9000000202",
                "naver.login.client-id=test-naver-client", "naver.login.client-secret=test-naver-secret",
                "google.login.client-id=test-google-client", "google.login.client-secret=test-google-secret",
                "apple.login.client-id=" + FakeLoginServer.APPLE_CLIENT_ID, "apple.login.team-id=" + FakeLoginServer.APPLE_TEAM_ID,
                "apple.login.key-id=" + FakeLoginServer.APPLE_KEY_ID,
                "login.token-key=" + LoginTokenVaultTest.KEY})
class LoginFlowTest {

    static final FakeLoginServer COMPANY = new FakeLoginServer();
    static final List<String> NOS = List.of("9000000201", "9000000202", "aB+/9000000203=_-");
    static final List<String> COMPANIES = List.of("kakao", "naver", "google", "apple");

    @TestConfiguration
    static class ToFakeServer {
        @Bean
        @Primary
        LoginAddresses fakeAddresses() {
            return COMPANY.addresses();
        }
    }

    @DynamicPropertySource
    static void unlinkToFakeServer(DynamicPropertyRegistry registry) {
        registry.add("apple.login.private-key", () -> FakeLoginServer.APPLE_P8);
        registry.add("kakao.login.unlink-url", () -> COMPANY.url("https://kapi.kakao.com/v1/user/unlink"));
    }

    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;
    @Autowired MemberSessions sessions;
    @Autowired LoginTokenVault vault;
    @Autowired GoogleLogin google;
    @Autowired AppleLogin apple;

    private static int ip = 0;

    /** 브라우저 하나. 쿠키를 기억하고, 돌려보내는 주소를 하나씩 따라간다. */
    private final class Browser {
        final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).followRedirects(HttpClient.Redirect.NEVER).build();
        final String from = "203.0.113." + (100 + ip++ % 100);

        HttpResponse<String> send(String method, String url, String... headers) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).method(method, HttpRequest.BodyPublishers.noBody())
                    .header("X-Forwarded-For", from);
            if (headers.length > 0) {
                b.headers(headers);
            }
            return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        }

        /** 로그인 버튼 → 회사 → 콜백. 마지막에 우리 앱이 보낸 화면 주소를 돌려준다. */
        String login(String provider) throws Exception {
            HttpResponse<String> start = send("GET", app("/oauth2/authorization/" + provider));
            assertEquals(302, start.statusCode());
            String callback = location(send("GET", location(start)));
            return URI.create(location(send("GET", callback))).toString().replace(app(""), "");
        }

        /** 아이폰 앱의 로그인 창: 로그인 버튼 → 회사 → 콜백. 앱으로 돌아가는 주소를 돌려준다. */
        String loginWindow(String provider, String verifier) throws Exception {
            HttpResponse<String> start = send("GET", app("/oauth2/authorization/" + provider + "?app=" + AppLogin.challengeOf(verifier)));
            return location(send("GET", location(send("GET", location(start)))));
        }

        /** 앱의 웹 화면이 결과를 받아 로그인을 마친다. */
        HttpResponse<String> finish(String back, String verifier) throws Exception {
            return post("application/json", "{\"code\":\"" + back.replace("com.chajaga.app://login?code=", "") + "\",\"verifier\":\"" + verifier + "\"}");
        }

        HttpResponse<String> post(String type, String body) throws Exception {
            return http.send(HttpRequest.newBuilder(URI.create(app("/api/v1/login/app"))).header("Content-Type", type).header("X-Forwarded-For", from)
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }

        String me() throws Exception {
            return send("GET", app("/api/v1/me")).body();
        }

        int withdraw() throws Exception {
            String csrf = me().replaceAll(".*\"csrfToken\":\"([^\"]+)\".*", "$1");
            return send("DELETE", app("/api/v1/me"), "X-CSRF-TOKEN", csrf).statusCode();
        }
    }

    private String app(String path) {
        return "http://localhost:" + port + path;
    }

    private static String location(HttpResponse<String> response) {
        return response.headers().firstValue("Location").orElseThrow(() -> new AssertionError(response.statusCode() + " " + response.body()));
    }

    private int rows(String no) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM member WHERE provider_user_id = ?", Integer.class, no);
    }

    @AfterEach
    void cleanUp() {
        COMPANY.reset();
        COMPANY.memberNo = NOS.get(0);
        for (String no : NOS) {
            for (String company : COMPANIES) {
                sessions.deleteAll(company, no);
                members.find(company, no).ifPresent(members::delete);
            }
        }
    }

    @AfterAll
    static void stop() {
        COMPANY.close();
    }

    @ParameterizedTest
    @FieldSource("COMPANIES")
    void 로그인하면_회원번호만_남는다(String company) throws Exception {
        COMPANY.memberNo = company.equals("naver") ? NOS.get(2) : NOS.get(0);
        Browser phone = new Browser();
        assertEquals("/", phone.login(company));

        String me = phone.me();
        assertTrue(me.contains("\"loggedIn\":true") && me.contains("\"provider\":\"" + company + "\""), me);
        assertFalse(me.contains(COMPANY.memberNo), "회원번호는 화면에 주지 않는다");
        assertEquals(Map.of("provider", company, "provider_user_id", COMPANY.memberNo),
                jdbc.queryForMap("SELECT provider, provider_user_id FROM member WHERE provider_user_id = ?", COMPANY.memberNo));
        // 세션에도 이름 · 이메일 · 토큰이 남지 않는다
        for (byte[] saved : jdbc.queryForList("""
                SELECT a.ATTRIBUTE_BYTES FROM SPRING_SESSION_ATTRIBUTES a JOIN SPRING_SESSION s ON s.PRIMARY_ID = a.SESSION_PRIMARY_ID
                WHERE s.PRINCIPAL_NAME = ?""", byte[].class, COMPANY.memberNo)) {
            String text = new String(saved, StandardCharsets.UTF_8);
            for (String secret : List.of("홍길동", "someone@example.com", "fake-access-", "fake-refresh-", "eyJ")) {
                assertFalse(text.contains(secret), secret);
            }
        }
    }

    @ParameterizedTest
    @FieldSource("COMPANIES")
    void 취소와_실패는_이유를_나눠_돌려보내고_회원을_만들지_않는다(String company) throws Exception {
        for (Answer answer : Answer.values()) {
            boolean kakaoOnly = answer == Answer.USER_INFO_ERROR, oidcOnly = answer.compareTo(Answer.WRONG_KEY) >= 0;
            if (answer == Answer.AGREE || (company.equals("kakao") ? oidcOnly : kakaoOnly)) {
                continue;
            }
            COMPANY.answer = answer;
            Browser phone = new Browser();
            assertEquals(answer == Answer.CANCEL ? "/?login=cancel" : "/?login=error", phone.login(company), answer.name());
            assertTrue(phone.me().contains("\"loggedIn\":false"), answer.name());
            assertEquals(0, rows(COMPANY.memberNo), answer.name());
        }
    }

    @Test
    void 돌아온_주소를_다른_브라우저에서_열면_로그인되지_않는다() throws Exception {
        Browser mine = new Browser();
        String callback = location(mine.send("GET", location(mine.send("GET", app("/oauth2/authorization/kakao")))));
        Browser other = new Browser();
        assertEquals(app("/?login=error"), URI.create(app("/")).resolve(location(other.send("GET", callback))).toString());
        assertTrue(other.me().contains("\"loggedIn\":false"));
    }

    @Test
    void 탈퇴하면_카카오_연결을_끊고_모든_기기에서_로그아웃된다() throws Exception {
        Browser phone = new Browser(), laptop = new Browser();
        phone.login("kakao");
        laptop.login("kakao");

        assertEquals(204, phone.withdraw());

        assertEquals(0, rows(COMPANY.memberNo));
        assertTrue(phone.me().contains("\"loggedIn\":false"));
        assertTrue(laptop.me().contains("\"loggedIn\":false"));
        assertEquals(1, COMPANY.unlinks.size());
        assertEquals("KakaoAK test-admin-key", COMPANY.unlinks.get(0).authorization());
        assertEquals(Map.of("target_id_type", "user_id", "target_id", COMPANY.memberNo), COMPANY.unlinks.get(0).form());
    }

    @Test
    void 네이버를_탈퇴하면_맡겨_둔_토큰으로_연결을_끊고_토큰도_지운다() throws Exception {
        Browser phone = new Browser();
        phone.login("naver");
        long id = members.find("naver", COMPANY.memberNo).orElseThrow();
        byte[] first = vault.sealed(id).orElseThrow();
        assertFalse(new String(first, StandardCharsets.ISO_8859_1).contains("fake-refresh-"), "암호화해 둔다");
        new Browser().login("naver");
        String token = vault.open("naver", id, vault.sealed(id).orElseThrow());
        assertNotEquals(vault.open("naver", id, first), token, "다시 로그인하면 새 토큰으로 바꾼다");

        assertEquals(204, phone.withdraw());

        assertEquals(0, rows(COMPANY.memberNo));
        assertTrue(vault.sealed(id).isEmpty());
        assertEquals(1, COMPANY.unlinks.size());
        assertEquals("naver", COMPANY.unlinks.get(0).company());
        assertEquals(Map.of("client_id", "test-naver-client", "client_secret", "test-naver-secret", "token", token, "token_type_hint", "refresh_token"),
                COMPANY.unlinks.get(0).form());
    }

    @Test
    void 구글은_처음_한_번만_토큰을_주므로_다시_로그인해도_맡겨_둔_것으로_끊는다() throws Exception {
        Browser phone = new Browser();
        phone.login("google");
        long id = members.find("google", COMPANY.memberNo).orElseThrow();
        String token = vault.open("google", id, vault.sealed(id).orElseThrow());
        phone.login("google");
        assertEquals(token, vault.open("google", id, vault.sealed(id).orElseThrow()));

        assertEquals(204, phone.withdraw());

        assertTrue(vault.sealed(id).isEmpty());
        assertEquals(1, COMPANY.unlinks.size());
        assertEquals("google", COMPANY.unlinks.get(0).company());
        assertEquals(Map.of("token", token), COMPANY.unlinks.get(0).form());
        phone.login("google");
        assertTrue(vault.sealed(members.find("google", COMPANY.memberNo).orElseThrow()).isPresent(), "끊은 뒤 다시 가입하면 새 토큰을 받는다");
    }

    @Test
    void 이용자가_구글에서_먼저_끊었으면_실패로_보지_않는다() {
        COMPANY.unlinkStatus = 400;
        COMPANY.unlinkBody = "{\"error\":\"invalid_token\"}";
        assertTrue(google.disconnect("1", "t"));
        COMPANY.unlinkBody = "{\"error\":\"invalid_request\"}";
        assertThrows(RestClientException.class, () -> google.disconnect("1", "t"));
        assertFalse(google.disconnect("1", null), "맡겨 둔 토큰이 없으면 부르지 않는다");
    }

    @Test
    void 구글에는_회원번호만_요청하고_갱신_토큰을_달라고_한다() throws Exception {
        String to = location(new Browser().send("GET", app("/oauth2/authorization/google")));
        Map<String, String> q = FakeLoginServer.form(URI.create(to).getRawQuery());
        assertTrue(to.startsWith(COMPANY.url("https://accounts.google.com/o/oauth2/v2/auth?")), to);
        assertEquals("openid", q.get("scope"));
        assertEquals("offline", q.get("access_type"));
        assertEquals(app("/login/oauth2/code/google"), q.get("redirect_uri"));
        assertEquals("S256", q.get("code_challenge_method"));
        assertFalse(q.getOrDefault("nonce", "").isEmpty());
    }

    @Test
    void 애플에는_범위를_보내지_않고_비밀값은_그때그때_만든다() throws Exception {
        String to = location(new Browser().send("GET", app("/oauth2/authorization/apple")));
        Map<String, String> q = FakeLoginServer.form(URI.create(to).getRawQuery());
        assertTrue(to.startsWith(COMPANY.url("https://appleid.apple.com/auth/authorize?")), to);
        assertEquals(java.util.Set.of("response_type", "client_id", "state", "redirect_uri", "nonce", "response_mode"), q.keySet(), "문서에 있는 값만");
        assertEquals("query", q.get("response_mode"));
        assertEquals(app("/login/oauth2/code/apple"), q.get("redirect_uri"));

        // 앱을 띄운 채 시간이 흘러도 만료되지 않게: 부를 때마다 새로 만든다
        var secrets = java.util.Set.of(apple.registration().getClientSecret(), apple.registration().getClientSecret());
        assertEquals(2, secrets.size());
    }

    @Test
    void 애플에서_탈퇴하면_암호화해_둔_토큰으로_연결을_끊는다() throws Exception {
        Browser phone = new Browser();
        phone.login("apple");
        long id = members.find("apple", COMPANY.memberNo).orElseThrow();
        String token = vault.open("apple", id, vault.sealed(id).orElseThrow());
        assertEquals(204, phone.withdraw());
        Map<String, String> sent = COMPANY.unlinks.get(0).form();
        assertEquals(java.util.Set.of("client_id", "client_secret", "token", "token_type_hint"), sent.keySet());
        assertEquals(token, sent.get("token"));
        assertTrue(vault.sealed(id).isEmpty());
    }

    @Test
    void 애플의_연결_끊김_알림은_로그인만_끝내고_회원은_그대로_둔다() throws Exception {
        for (String type : List.of("consent-revoked", "account-deleted")) {
            for (boolean asText : List.of(true, false)) {
                Browser phone = new Browser(), kakao = new Browser();
                phone.login("apple");
                kakao.login("kakao");   // 번호가 같은 다른 회사의 회원
                long id = members.find("apple", COMPANY.memberNo).orElseThrow();
                Object events = asText ? "{\"type\":\"" + type + "\",\"sub\":\"" + COMPANY.memberNo + "\",\"event_time\":1}"
                        : Map.of("type", type, "sub", COMPANY.memberNo, "event_time", 1);
                assertEquals(200, notify(COMPANY.notification(FakeLoginServer.APPLE_CLIENT_ID, events, true)));
                assertTrue(phone.me().contains("\"loggedIn\":false"), type);
                assertTrue(kakao.me().contains("\"loggedIn\":true"), type);
                assertTrue(vault.sealed(id).isEmpty());
                assertEquals(id, members.find("apple", COMPANY.memberNo).orElseThrow(), "회원 정보는 지우지 않는다");
            }
        }
    }

    @Test
    void 애플이_보내지_않은_알림은_버린다() throws Exception {
        Browser phone = new Browser();
        phone.login("apple");
        Map<String, Object> events = Map.of("type", "consent-revoked", "sub", COMPANY.memberNo);
        assertEquals(400, notify(COMPANY.notification(FakeLoginServer.APPLE_CLIENT_ID, events, false)), "다른 키");
        assertEquals(400, notify(COMPANY.notification("com.example.other", events, true)), "다른 앱의 알림");
        assertEquals(400, notify("a.b.c"));
        assertEquals(200, notify(COMPANY.notification(FakeLoginServer.APPLE_CLIENT_ID, Map.of("type", "email-disabled", "sub", COMPANY.memberNo), true)));
        assertEquals(400, notify(COMPANY.notification(FakeLoginServer.APPLE_CLIENT_ID, "{깨진 글", true)));
        assertTrue(phone.me().contains("\"loggedIn\":true"));
    }

    private int notify(String payload) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(app(AppleNotificationController.PATH)))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"payload\":\"" + payload + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    @Test
    void 앱의_로그인_창에서_로그인하면_앱의_웹_화면만_로그인된다() throws Exception {
        Browser window = new Browser(), web = new Browser(), other = new Browser();
        String back = window.loginWindow("google", "V");

        assertTrue(back.matches("com\\.chajaga\\.app://login\\?code=[A-Za-z0-9_-]{43}"), back);
        assertTrue(window.me().contains("\"loggedIn\":false"), "로그인 창에는 남지 않는다");
        assertEquals(1, rows(COMPANY.memberNo));
        assertTrue(vault.sealed(members.find("google", COMPANY.memberNo).orElseThrow()).isPresent());

        assertEquals(204, web.finish(back, "V").statusCode());
        assertTrue(web.me().contains("\"provider\":\"google\""));
        assertEquals(400, other.finish(back, "V").statusCode(), "다시 쓸 수 없다");
        assertTrue(other.me().contains("\"loggedIn\":false"));
        assertEquals(30 * 24 * 60 * 60, jdbc.queryForObject("SELECT MAX_INACTIVE_INTERVAL FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?",
                Integer.class, COMPANY.memberNo), "보통 로그인처럼 30일");
        assertEquals(204, web.withdraw(), "앱에서도 탈퇴된다");
        assertEquals(1, COMPANY.unlinks.size());
    }

    @Test
    void 다른_기기에서는_앱_로그인을_마칠_수_없다() throws Exception {
        String back = new Browser().loginWindow("google", "V");
        Browser thief = new Browser();
        assertEquals(400, thief.finish(back, "다른 값").statusCode());
        assertTrue(thief.me().contains("\"loggedIn\":false"));
        assertEquals(400, new Browser().finish(back, "V").statusCode(), "틀린 뒤에는 맞는 값도 통하지 않는다");
    }

    @Test
    void 다른_사이트의_화면이_보낼_수_있는_모양은_받지_않는다() throws Exception {
        String back = new Browser().loginWindow("google", "V");
        String body = "{\"code\":\"" + back.replaceAll(".*code=", "") + "\",\"verifier\":\"V\"}";
        for (String type : List.of("text/plain", "application/x-www-form-urlencoded", "multipart/form-data; boundary=x")) {
            Browser victim = new Browser();
            assertTrue(victim.post(type, body).statusCode() >= 400, type);
            assertTrue(victim.me().contains("\"loggedIn\":false"), type);
        }
        HttpResponse<String> preflight = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(app("/api/v1/login/app")))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).header("Access-Control-Request-Headers", "content-type").build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(preflight.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
        assertEquals(400, new Browser().post("application/json", "{}").statusCode());
    }

    @Test
    void 앱에서_로그인해도_사파리에서_하던_로그인은_그대로다() throws Exception {
        COMPANY.memberNo = NOS.get(0);
        Browser safari = new Browser();
        safari.login("kakao");
        COMPANY.memberNo = NOS.get(1);
        String back = safari.loginWindow("google", "V");   // 로그인 창은 사파리와 쿠키를 나눈다
        assertTrue(back.contains("?code="), back);
        assertTrue(safari.me().contains("\"provider\":\"kakao\""), safari.me());

        Browser web = new Browser();
        web.finish(back, "V");
        assertTrue(web.me().contains("\"provider\":\"google\""));
    }

    @Test
    void 앱에서_그만둔_뒤의_보통_로그인은_앱으로_가지_않는다() throws Exception {
        Browser safari = new Browser();
        safari.send("GET", app("/oauth2/authorization/google?app=" + AppLogin.challengeOf("V")));
        assertEquals("/", safari.login("google"));
        assertTrue(safari.me().contains("\"loggedIn\":true"));
    }

    @Test
    void 앱_로그인의_취소와_실패도_앱으로_돌아간다() throws Exception {
        COMPANY.answer = Answer.CANCEL;
        assertEquals("com.chajaga.app://login?login=cancel", new Browser().loginWindow("google", "V"));
        assertEquals("com.chajaga.app://login?login=cancel", new Browser().loginWindow("apple", "V"));
        COMPANY.answer = Answer.WRONG_NONCE;
        assertEquals("com.chajaga.app://login?login=error", new Browser().loginWindow("google", "V"));
        assertEquals(0, rows(COMPANY.memberNo));
        assertEquals("/?login=error", URI.create(location(new Browser().send("GET", app("/oauth2/authorization/google?app=%3Cscript%3E")))).toString().replace(app(""), ""));
    }

    @Test
    void 앱_로그인을_마치면_세션_번호가_바뀌고_앞_사람의_로그인은_끝난다() throws Exception {
        Browser web = new Browser();
        COMPANY.memberNo = NOS.get(0);
        web.login("kakao");
        String before = jdbc.queryForObject("SELECT SESSION_ID FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?", String.class, NOS.get(0));
        COMPANY.memberNo = NOS.get(1);
        web.finish(new Browser().loginWindow("google", "V"), "V");
        assertTrue(web.me().contains("\"provider\":\"google\""));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION WHERE SESSION_ID = ?", Integer.class, before));
    }

    @Test
    void 카카오의_토큰은_맡지_않는다() throws Exception {
        new Browser().login("kakao");
        assertTrue(vault.sealed(members.find("kakao", COMPANY.memberNo).orElseThrow()).isEmpty());
    }

    @Test
    void 맡겨_둔_토큰을_풀_수_없어도_탈퇴된다() throws Exception {
        Browser phone = new Browser();
        phone.login("naver");
        jdbc.update("UPDATE member_login_token SET token = 'broken-broken-broken' WHERE member_id = ?", members.find("naver", COMPANY.memberNo).orElseThrow());
        assertEquals(204, phone.withdraw());
        assertEquals(0, rows(COMPANY.memberNo));
        assertTrue(COMPANY.unlinks.isEmpty());
    }

    @Test
    void 같은_번호라도_네이버로_로그인하면_다른_회원이고_관리자가_아니다() throws Exception {
        COMPANY.memberNo = NOS.get(1);
        Browser kakao = new Browser(), naver = new Browser();
        kakao.login("kakao");
        naver.login("naver");
        assertEquals(2, rows(COMPANY.memberNo));
        assertEquals(200, kakao.send("GET", app("/admin.html")).statusCode());
        assertEquals(403, naver.send("GET", app("/admin.html")).statusCode());
        assertEquals(204, naver.withdraw());
        assertTrue(kakao.me().contains("\"loggedIn\":true"), "다른 회사의 회원은 그대로다");
    }

    @Test
    void 네이버에는_회원번호만_요청한다() throws Exception {
        String to = location(new Browser().send("GET", app("/oauth2/authorization/naver")));
        Map<String, String> q = FakeLoginServer.form(URI.create(to).getRawQuery());
        assertTrue(to.startsWith(COMPANY.url("https://nid.naver.com/oauth2/authorize?")), to);
        assertEquals("openid", q.get("scope"));
        assertEquals(app("/login/oauth2/code/naver"), q.get("redirect_uri"));
        assertEquals("S256", q.get("code_challenge_method"));
        assertFalse(q.getOrDefault("nonce", "").isEmpty());
    }

    @ParameterizedTest
    @FieldSource("COMPANIES")
    void 연결_끊기가_실패해도_탈퇴된다(String company) throws Exception {
        COMPANY.unlinkStatus = 500;
        Browser phone = new Browser();
        phone.login(company);
        assertEquals(204, phone.withdraw());
        assertEquals(1, COMPANY.unlinks.size());
        assertEquals(0, rows(COMPANY.memberNo));
        assertTrue(phone.me().contains("\"loggedIn\":false"));
    }

    @Test
    void 관리자_카카오_회원은_관리자_화면을_연다() throws Exception {
        Browser member = new Browser();
        member.login("kakao");
        assertEquals(403, member.send("GET", app("/admin.html")).statusCode());
        COMPANY.memberNo = NOS.get(1);
        Browser admin = new Browser();
        admin.login("kakao");
        assertEquals(200, admin.send("GET", app("/admin.html")).statusCode());
    }

    @Test
    void 켜지_않은_회사의_로그인_주소는_첫_화면으로_돌려보낸다() throws Exception {
        Browser phone = new Browser();
        String to = location(phone.send("GET", app("/oauth2/authorization/nobody")));
        assertEquals(app("/?login=error"), URI.create(app("/")).resolve(to).toString());
        assertTrue(phone.me().contains("\"loggedIn\":false"));
    }
}
