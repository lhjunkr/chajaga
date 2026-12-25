package kr.hojun.policymatch.auth;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

/**
 * 네이버 로그인. 네이버 개발자센터 [내 애플리케이션]의 Client ID · Client Secret 을 쓴다.
 *
 * OpenID Connect 방식을 쓴다. 회원번호만 든 서명된 토큰(id_token)이 오므로, 이름 · 이메일이 함께 올 수 있는 프로필 API 를 부르지 않는다.
 * 탈퇴할 때 연결을 끊으려면 토큰이 있어야 해서 갱신 토큰을 암호화해 맡겨 둔다(LoginTokenVault).
 *
 * 공식 문서: https://developers.naver.com/docs/login/devguide/devguide.md 3.5(OIDC) · 4.3.2(토큰 폐기)
 * 배경: docs/decisions.md D-086
 */
@Component
@Order(2)
public class NaverLogin implements LoginProvider {

    static final String ID = "naver";

    private final String clientId;
    private final String clientSecret;
    private final boolean enabled;
    private final TokenRevoker revoker;
    private final LoginAddresses addresses;

    public NaverLogin(@Value("${naver.login.client-id:}") String clientId,
                      @Value("${naver.login.client-secret:}") String clientSecret,
                      LoginTokenVault vault, TokenRevoker revoker, LoginAddresses addresses) {
        this.clientId = clientId == null ? "" : clientId.strip();
        this.clientSecret = clientSecret == null ? "" : clientSecret.strip();
        this.enabled = LoginProvider.allOrNone(label(),
                Map.of("NAVER_CLIENT_ID", this.clientId, "NAVER_CLIENT_SECRET", this.clientSecret));
        LoginProvider.requireVault(this, vault);
        this.revoker = revoker;
        this.addresses = addresses;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return "네이버";
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public ClientRegistration registration() {
        return ClientRegistration.withRegistrationId(ID)
                .clientName("Naver")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid")
                .authorizationUri(addresses.of("https://nid.naver.com/oauth2/authorize"))
                .tokenUri(addresses.of("https://nid.naver.com/oauth2/token"))
                .jwkSetUri(addresses.of("https://nid.naver.com/oauth2/jwks"))
                // id_token 을 만든 곳이 네이버인지 확인하는 값. 주소로 쓰지 않으므로 테스트에서도 바꾸지 않는다
                .issuerUri("https://nid.naver.com")
                .userNameAttributeName("sub")
                .build();
    }

    /** 네이버가 앱마다 다르게 주는 번호: 64자 이내 BASE64. 대소문자를 구분한다. */
    @Override
    public String memberNo(Map<String, Object> userInfo) {
        String no = String.valueOf(userInfo.get("sub"));
        return userInfo.get("sub") != null && no.matches("[A-Za-z0-9+/=_-]{1,64}") ? no : "";
    }

    @Override
    public boolean keepsToken() {
        return true;
    }

    @Override
    public boolean disconnect(String memberNo, String token) {
        if (!enabled || token == null) {
            return false;
        }
        revoker.revoke(addresses.of("https://nid.naver.com/oauth2/revoke"), Map.of(
                "client_id", clientId, "client_secret", clientSecret, "token", token, "token_type_hint", "refresh_token"));
        return true;
    }
}
