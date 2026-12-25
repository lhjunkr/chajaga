package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 로그인 버튼을 누른 때부터 탈퇴까지, 실제 톰캣과 가짜 로그인 회사로 확인한다. (D-085) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"kakao.login.admin-key=test-admin-key", "admin.kakao-member-nos=9000000202"})
class LoginFlowTest {

    static final FakeLoginServer COMPANY = new FakeLoginServer();
    static final List<String> NOS = List.of("9000000201", "9000000202");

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
        registry.add("kakao.login.unlink-url", () -> COMPANY.url("https://kapi.kakao.com/v1/user/unlink"));
    }

    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;
    @Autowired MemberSessions sessions;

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
            sessions.deleteAll("kakao", no);
            members.find("kakao", no).ifPresent(members::delete);
        }
    }

    @AfterAll
    static void stop() {
        COMPANY.close();
    }

    @Test
    void 카카오로_로그인하면_회원번호만_남는다() throws Exception {
        Browser phone = new Browser();
        assertEquals("/", phone.login("kakao"));

        String me = phone.me();
        assertTrue(me.contains("\"loggedIn\":true") && me.contains("\"provider\":\"kakao\""), me);
        assertFalse(me.contains(COMPANY.memberNo), "회원번호는 화면에 주지 않는다");
        assertEquals(Map.of("provider", "kakao", "provider_user_id", COMPANY.memberNo),
                jdbc.queryForMap("SELECT provider, provider_user_id FROM member WHERE provider_user_id = ?", COMPANY.memberNo));
        // 세션에도 이름 · 이메일 · 토큰이 남지 않는다
        for (byte[] saved : jdbc.queryForList("""
                SELECT a.ATTRIBUTE_BYTES FROM SPRING_SESSION_ATTRIBUTES a JOIN SPRING_SESSION s ON s.PRIMARY_ID = a.SESSION_PRIMARY_ID
                WHERE s.PRINCIPAL_NAME = ?""", byte[].class, COMPANY.memberNo)) {
            String text = new String(saved, StandardCharsets.UTF_8);
            for (String secret : List.of("홍길동", "someone@example.com", "fake-access-", "fake-refresh-")) {
                assertFalse(text.contains(secret), secret);
            }
        }
    }

    @Test
    void 취소와_실패는_이유를_나눠_돌려보내고_회원을_만들지_않는다() throws Exception {
        for (Answer answer : List.of(Answer.CANCEL, Answer.TOKEN_ERROR, Answer.USER_INFO_ERROR, Answer.NO_MEMBER_NO)) {
            COMPANY.answer = answer;
            Browser phone = new Browser();
            assertEquals(answer == Answer.CANCEL ? "/?login=cancel" : "/?login=error", phone.login("kakao"), answer.name());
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
    void 연결_끊기가_실패해도_탈퇴된다() throws Exception {
        COMPANY.unlinkStatus = 500;
        Browser phone = new Browser();
        phone.login("kakao");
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
