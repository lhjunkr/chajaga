package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

/** 카카오 로그인 설정 검증. (D-031) */
class KakaoLoginTest {

    static KakaoLogin kakao(String clientId, String clientSecret) {
        return new KakaoLogin(clientId, clientSecret, new KakaoUnlinkClient("", "http://127.0.0.1:1/unused"), new LoginAddresses());
    }

    @Test
    void 키가_둘_다_없으면_로그인만_꺼진다() {
        assertFalse(kakao("", "").enabled());
        assertFalse(kakao(null, "  ").enabled());
    }

    @Test
    void 키가_하나만_있으면_앱이_뜨지_않는다() {
        assertThrows(IllegalStateException.class, () -> kakao("client", ""));
        assertThrows(IllegalStateException.class, () -> kakao("", "secret"));
    }

    @Test
    void 카카오_등록_정보는_본문으로_인증하고_동의항목을_요청하지_않는다() {
        KakaoLogin login = kakao(" client ", "secret");
        ClientRegistration r = login.registration();

        assertTrue(login.enabled());
        assertEquals("client", r.getClientId());
        assertEquals(ClientAuthenticationMethod.CLIENT_SECRET_POST, r.getClientAuthenticationMethod());
        assertEquals(AuthorizationGrantType.AUTHORIZATION_CODE, r.getAuthorizationGrantType());
        assertTrue(r.getScopes().isEmpty(), "scope 를 요청하면 카카오 동의 화면에 개인정보 항목이 생긴다");
        assertEquals("{baseUrl}/login/oauth2/code/{registrationId}", r.getRedirectUri());
        assertEquals("https://kauth.kakao.com/oauth/authorize", r.getProviderDetails().getAuthorizationUri());
        assertEquals("https://kauth.kakao.com/oauth/token", r.getProviderDetails().getTokenUri());
        assertEquals("https://kapi.kakao.com/v2/user/me", r.getProviderDetails().getUserInfoEndpoint().getUri());
        assertEquals("id", r.getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName());
    }
}
