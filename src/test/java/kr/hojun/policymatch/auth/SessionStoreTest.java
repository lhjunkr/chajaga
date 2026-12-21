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
            sessions.deleteAll(no);
            members.find("kakao", no).ifPresent(members::delete);
        }
    }

    private String login(String no, String... roles) {
        return login(repository, no, roles);
    }

    private static <S extends Session> String login(FindByIndexNameSessionRepository<S> repository, String no, String... roles) {
        List<SimpleGrantedAuthority> authorities = List.of(roles).stream().map(SimpleGrantedAuthority::new).toList();
        S session = repository.createSession();
        session.setMaxInactiveInterval(Duration.ofHours(1));
        session.setAttribute(CONTEXT, new SecurityContextImpl(new OAuth2AuthenticationToken(
                new DefaultOAuth2User(authorities, Map.of("id", no), "id"), authorities, "kakao")));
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

        assertEquals(2, sessions.deleteAll(USER));

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = ?", Integer.class, USER));
        for (String id : List.of(phone, laptop)) {
            assertTrue(get("/api/v1/me", id).body().contains("\"loggedIn\":false"));
        }
        assertNotNull(repository.findById(other), "다른 회원의 세션은 그대로다");
    }

    @Test
    void 관리자_목록에서_빠지면_남아_있는_세션으로_관리_경로에_못_들어간다() throws Exception {
        assertEquals(200, get("/admin.html", login(ADMIN, "ROLE_USER", "ROLE_ADMIN")).statusCode());
        assertEquals(403, get("/admin.html", login(FORMER_ADMIN, "ROLE_USER", "ROLE_ADMIN")).statusCode());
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
