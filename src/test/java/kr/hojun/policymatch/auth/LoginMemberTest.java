package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.transaction.annotation.Transactional;

/** 카카오 로그인에 성공하면 회원 행이 생기고(두 번 로그인해도 하나), 세션 유지 시간이 늘어난다. 회원 30일 · 관리자 12시간 (D-084). */
@SpringBootTest
@Transactional
class LoginMemberTest {

    @Autowired MemberStore members;
    @Autowired JdbcTemplate jdbc;
    @Autowired LoginKeeper keeper;
    @Autowired LoginTokenVault vault;

    private int login(String... roles) throws Exception {
        List<SimpleGrantedAuthority> authorities = List.of(roles).stream().map(SimpleGrantedAuthority::new).toList();
        DefaultOAuth2User user = new DefaultOAuth2User(authorities, Map.<String, Object>of("id", "9000000010"), "id");
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        new LoginSuccessHandler(keeper, members, vault, new AppLogin())
                .onAuthenticationSuccess(request, response, new OAuth2AuthenticationToken(user, user.getAuthorities(), "kakao"));
        assertEquals("/", response.getRedirectedUrl());
        return session.getMaxInactiveInterval();
    }

    @Test
    void 로그인하면_회원_줄을_한_번만_만들고_세션을_30일로_늘리고_첫_화면으로_보낸다() throws Exception {
        assertEquals(30 * 24 * 60 * 60, login("ROLE_USER"));
        assertEquals(30 * 24 * 60 * 60, login("ROLE_USER"));
        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE provider = 'kakao' AND provider_user_id = '9000000010'", Integer.class);
        assertEquals(1, rows);
    }

    @Test
    void 관리자의_세션은_12시간이다() throws Exception {
        assertEquals(12 * 60 * 60, login("ROLE_USER", "ROLE_ADMIN"));
    }
}
