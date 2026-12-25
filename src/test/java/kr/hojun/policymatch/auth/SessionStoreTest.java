package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.member.MemberSessions;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

/**
 * 세션을 DB 에 두었을 때의 동작 (D-049). 실제 톰캣으로 확인한다.
 * 세션 행을 앱 밖에서 만든 것처럼 저장소로 직접 넣고 쿠키만 들고 간다 → 톰캣 메모리에는 없는 세션이라 재시작한 뒤와 같은 상황이다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "admin.kakao-member-nos=9000000092")
class SessionStoreTest {

    static final String USER = "9000000091";
    static final String ADMIN = "9000000092";
    static final String FORMER_ADMIN = "9000000093";
    static final String CONTEXT = "SPRING_SECURITY_CONTEXT";

    @Value("${local.server.port}") int port;
    @Autowired FindByIndexNameSessionRepository<? extends Session> repository;
    @Autowired MemberSessions sessions;
    @Autowired MemberStore members;
    @Autowired JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void cleanUp() {
        for (String no : List.of(USER, ADMIN, FORMER_ADMIN)) {
            sessions.deleteAll("kakao", no);
            members.find("kakao", no).ifPresent(members::delete);
        }
    }

    private String login(String no, String... roles) {
        return login(repository, "kakao", no, roles);
    }

    private static <S extends Session> String login(FindByIndexNameSessionRepository<S> repository, String provider, String no, String... roles) {
        List<SimpleGrantedAuthority> authorities = List.of(roles).stream().map(SimpleGrantedAuthority::new).toList();
        S session = repository.createSession();
        session.setMaxInactiveInterval(Duration.ofHours(1));
        session.setAttribute(CONTEXT, new SecurityContextImpl(new OAuth2AuthenticationToken(
                new DefaultOAuth2User(authorities, Map.of("id", no), "id"), authorities, provider)));
        repository.save(session);
        return session.getId();
    }

    private HttpResponse<String> get(String path, String sessionId) throws Exception {
        String cookie = Base64.getEncoder().encodeToString(sessionId.getBytes(StandardCharsets.UTF_8));
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("X-Forwarded-For", "203.0.113.91").header("Cookie", "JSESSIONID=" + cookie).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void 톰캣_메모리에_없는_세션도_DB에서_읽어_로그인이_유지된다() throws Exception {
        String id = login(USER, "ROLE_USER");
        members.ensure("kakao", USER);
        assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":true"));
        assertEquals(200, get("/api/v1/me/journeys", id).statusCode());
    }

    @Test
    void 탈퇴용_삭제는_모든_기기의_세션을_지운다() throws Exception {
        String phone = login(USER, "ROLE_USER");
        String laptop = login(USER, "ROLE_USER");
        String other = login(ADMIN, "ROLE_USER");

        assertEquals(2, sessions.deleteAll("kakao", USER));

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?", Integer.class, USER));
        for (String id : List.of(phone, laptop)) {
            assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":false"));
        }
        assertNotNull(repository.findById(other), "다른 회원의 세션은 그대로다");
    }

    @Test
    void 탈퇴해도_다른_회사로_로그인한_같은_번호의_세션은_그대로다() throws Exception {
        String kakao = login(USER, "ROLE_USER");
        String naver = login(repository, "naver", USER, "ROLE_USER");
        try {
            assertEquals(1, sessions.deleteAll("kakao", USER));
            assertNull(repository.findById(kakao));
            assertTrue(get("/api/v1/me", naver).body().contains("\"provider\":\"naver\""));
        } finally {
            assertEquals(1, sessions.deleteAll("naver", USER));
        }
    }

    @Test
    void 관리자_목록에서_빠지면_남아_있는_세션으로_관리_경로에_못_들어간다() throws Exception {
        assertEquals(200, get("/admin.html", login(ADMIN, "ROLE_USER", "ROLE_ADMIN")).statusCode());
        assertEquals(403, get("/admin.html", login(FORMER_ADMIN, "ROLE_USER", "ROLE_ADMIN")).statusCode());
    }

    private static final int DAYS_30 = 30 * 24 * 60 * 60;

    private int idleOf(String id) {
        return jdbc.queryForObject("SELECT MAX_INACTIVE_INTERVAL FROM SPRING_SESSION WHERE SESSION_ID = ?", Integer.class, id);
    }

    private void lastUsed(String id, Duration ago) {
        long at = System.currentTimeMillis() - ago.toMillis();
        jdbc.update("UPDATE SPRING_SESSION SET LAST_ACCESS_TIME = ?, EXPIRY_TIME = ? + MAX_INACTIVE_INTERVAL * 1000 WHERE SESSION_ID = ?", at, at, id);
    }

    @Test
    void 화면을_열_때마다_로그인을_30일로_다시_늘린다() throws Exception {
        String id = login(USER, "ROLE_USER");   // 1시간짜리: 전에 로그인해 둔 회원과 같은 상황
        HttpResponse<String> me = get("/api/v1/me", id);

        List<String> cookies = me.headers().allValues("Set-Cookie");
        assertEquals(1, cookies.size(), cookies.toString());
        String cookie = cookies.get(0);
        assertTrue(cookie.startsWith("JSESSIONID=" + Base64.getEncoder().encodeToString(id.getBytes(StandardCharsets.UTF_8))), "세션 번호는 그대로다");
        for (String part : List.of("Max-Age=" + DAYS_30, "HttpOnly", "SameSite=Lax", "Path=/")) {
            assertTrue(cookie.contains(part), part + " → " + cookie);
        }
        assertEquals(DAYS_30, idleOf(id));

        HttpResponse<String> https = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
                .header("X-Forwarded-For", "203.0.113.91").header("X-Forwarded-Proto", "https")
                .header("Cookie", cookie.substring(0, cookie.indexOf(';'))).build(), HttpResponse.BodyHandlers.ofString());
        assertTrue(https.headers().firstValue("Set-Cookie").orElseThrow().contains("Secure"), "https 에서는 Secure 가 붙는다");
    }

    @Test
    void 마지막으로_쓴_때부터_30일이_지나면_끊긴다() throws Exception {
        String id = login(USER, "ROLE_USER");
        get("/api/v1/me", id);
        lastUsed(id, Duration.ofDays(29));
        assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":true"));
        lastUsed(id, Duration.ofDays(29));   // 방금 썼으므로 여기서 다시 30일
        assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":true"));
        lastUsed(id, Duration.ofDays(31));
        assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":false"));
    }

    @Test
    void 관리자는_12시간_그대로이고_브라우저를_닫으면_사라지는_쿠키를_쓴다() throws Exception {
        String id = login(ADMIN, "ROLE_USER", "ROLE_ADMIN");
        HttpResponse<String> me = get("/api/v1/me", id);
        assertTrue(me.body().contains("\"loggedIn\":true"));
        assertTrue(me.headers().allValues("Set-Cookie").isEmpty(), me.headers().allValues("Set-Cookie").toString());
        assertEquals(60 * 60, idleOf(id), "늘리지 않는다");
    }

    @Test
    void 로그아웃하면_30일짜리_쿠키도_바로_쓸_수_없다() throws Exception {
        String id = login(USER, "ROLE_USER");
        String token = get("/api/v1/me", id).body().replaceAll(".*\"csrfToken\":\"([^\"]+)\".*", "$1");
        String cookie = Base64.getEncoder().encodeToString(id.getBytes(StandardCharsets.UTF_8));
        HttpResponse<String> out = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/logout"))
                .header("X-Forwarded-For", "203.0.113.91").header("Cookie", "JSESSIONID=" + cookie).header("X-CSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(204, out.statusCode());
        List<String> cookies = out.headers().allValues("Set-Cookie");
        assertTrue(!cookies.isEmpty() && cookies.stream().allMatch(c -> c.startsWith("JSESSIONID=;") && c.contains(" 1970 ")), cookies.toString());
        assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":false"));
        assertNull(repository.findById(id));
    }

    @Test
    void 읽을_수_없는_세션_값은_500이_아니라_로그아웃이다() throws Exception {
        String id = login(USER, "ROLE_USER");
        jdbc.update("""
                UPDATE SPRING_SESSION_ATTRIBUTES SET ATTRIBUTE_BYTES = 'broken' WHERE SESSION_PRIMARY_ID =
                (SELECT PRIMARY_ID FROM SPRING_SESSION WHERE SESSION_ID = ?)""", id);
        HttpResponse<String> me = get("/api/v1/me", id);
        assertEquals(200, me.statusCode());
        assertTrue(me.body().contains("\"loggedIn\":false"), me.body());
        assertNull(repository.findById(id).getAttribute(CONTEXT));
    }
}
