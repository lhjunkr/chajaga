package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import kr.hojun.policymatch.admin.AdminMembers;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

/** 로그인 회사의 사용자 정보에서 회원번호만 남기는지 확인한다. 카카오를 호출하는 부분은 가짜로 바꾼다. (D-031 · D-085) */
class MemberOnlyUserServiceTest {

    static final KakaoLogin KAKAO = KakaoLoginTest.kakao("client", "secret");

    /** 카카오와 같은 모양의 회원번호를 주는 다른 회사. */
    static final LoginProvider OTHER = new LoginProvider() {
        @Override public String id() { return "other"; }
        @Override public String label() { return "다른 회사"; }
        @Override public LoginSetup setup() { return new LoginSetup(LoginSetup.State.ON, null); }
        @Override public ClientRegistration registration() {
            return ClientRegistration.withClientRegistration(KAKAO.registration()).registrationId("other").build();
        }
        @Override public String memberNo(Map<String, Object> userInfo) { return String.valueOf(userInfo.get("id")); }
        @Override public boolean disconnect(String memberNo, String token) { return false; }
    };

    private static OAuth2User load(LoginProvider provider, AdminMembers admins, Map<String, Object> attributes, String nameKey) {
        OAuth2User from = new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("OAUTH2_USER")), attributes, nameKey);
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "t", Instant.now(), Instant.now().plusSeconds(60));
        return new MemberOnlyUserService(request -> from, new LoginProviders(List.of(KAKAO, OTHER), "", text -> { }), admins)
                .loadUser(new OAuth2UserRequest(provider.registration(), token));
    }

    private static Set<String> roles(OAuth2User user) {
        return user.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }

    @Test
    void 회원번호만_남기고_닉네임_이메일_같은_나머지는_버린다() {
        Map<String, Object> response = Map.of(
                "id", 4321098765L,
                "connected_at", "2026-12-24T01:02:03Z",
                "properties", Map.of("nickname", "홍길동"),
                "kakao_account", Map.of("email", "someone@example.com"));

        OAuth2User user = load(KAKAO, AdminMembers.none(), response, "id");

        assertEquals(Map.of("id", "4321098765"), user.getAttributes());
        assertEquals("4321098765", user.getName());
        // 권한 안에도 응답 사본이 남지 않는다(기본 구현은 OAuth2UserAuthority 안에 응답 전체를 복사한다)
        assertEquals(List.of("ROLE_USER"),
                user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    @Test
    void 관리자_목록에_있는_회원번호만_ADMIN_역할을_받는다() {
        AdminMembers admins = new AdminMembers("4321098765");
        assertEquals(Set.of("ROLE_USER", "ROLE_ADMIN"), roles(load(KAKAO, admins, Map.of("id", 4321098765L), "id")));
        assertEquals(Set.of("ROLE_USER"), roles(load(KAKAO, admins, Map.of("id", 1111111111L), "id")));
    }

    @Test
    void 다른_회사의_회원번호가_관리자_번호와_같아도_관리자가_아니다() {
        AdminMembers admins = new AdminMembers("4321098765");
        OAuth2User same = load(OTHER, admins, Map.of("id", 4321098765L), "id");
        assertEquals("4321098765", same.getName());
        assertEquals(Set.of("ROLE_USER"), roles(same));
    }

    @Test
    void 회원번호가_없거나_숫자가_아니면_로그인을_막는다() {
        assertThrows(OAuth2AuthenticationException.class,
                () -> load(KAKAO, AdminMembers.none(), Map.of("connected_at", "2026-12-24T01:02:03Z"), "connected_at"));
        for (Object bad : new Object[] {"", "abc", "0", -1L, "12a"}) {
            assertThrows(OAuth2AuthenticationException.class,
                    () -> load(KAKAO, AdminMembers.none(), Map.of("id", bad), "id"), "id=" + bad);
        }
    }
}
