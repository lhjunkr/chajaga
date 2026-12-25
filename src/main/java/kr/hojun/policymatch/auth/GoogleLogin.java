package kr.hojun.policymatch.auth;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

/**
 * 구글 로그인. Google Cloud 콘솔에서 만든 '웹 애플리케이션' OAuth 클라이언트의 ID · 비밀번호를 쓴다.
 *
 * 범위는 openid 하나다. 회원번호(sub)만 든 서명된 토큰이 오고 이름 · 이메일 · 사진은 오지 않는다.
 * 탈퇴할 때 연결을 끊으려고 갱신 토큰을 맡겨 둔다(access_type=offline). 구글은 처음 동의할 때만 갱신 토큰을 주므로,
 * 다시 로그인해 토큰이 오지 않으면 맡겨 둔 것을 그대로 둔다.
 *
 * 공식 문서: https://developers.google.com/identity/protocols/oauth2/web-server
 *           https://accounts.google.com/.well-known/openid-configuration (아래 주소의 근거)
 * 배경: docs/decisions.md D-087
 */
@Component
@Order(3)
public class GoogleLogin implements LoginProvider {

    static final String ID = "google";

    private final String clientId;
    private final String clientSecret;
    private final boolean enabled;
    private final TokenRevoker revoker;
    private final LoginAddresses addresses;

    public GoogleLogin(@Value("${google.login.client-id:}") String clientId,
                       @Value("${google.login.client-secret:}") String clientSecret,
                       LoginTokenVault vault, TokenRevoker revoker, LoginAddresses addresses) {
        this.clientId = clientId == null ? "" : clientId.strip();
        this.clientSecret = clientSecret == null ? "" : clientSecret.strip();
        this.enabled = LoginProvider.allOrNone(label(),
                Map.of("GOOGLE_CLIENT_ID", this.clientId, "GOOGLE_CLIENT_SECRET", this.clientSecret));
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
        return "구글";
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public ClientRegistration registration() {
        return ClientRegistration.withRegistrationId(ID)
                .clientName("Google")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid")
                .authorizationUri(addresses.of("https://accounts.google.com/o/oauth2/v2/auth") + "?access_type=offline")
                .tokenUri(addresses.of("https://oauth2.googleapis.com/token"))
                .jwkSetUri(addresses.of("https://www.googleapis.com/oauth2/v3/certs"))
                .issuerUri("https://accounts.google.com")
                .userNameAttributeName("sub")
                .build();
    }

    /** 구글 계정마다 하나인 번호: 255자 이내 ASCII, 대소문자를 구분한다. */
    @Override
    public String memberNo(Map<String, Object> userInfo) {
        String no = String.valueOf(userInfo.get("sub"));
        return userInfo.get("sub") != null && no.matches("[!-~]{1,255}") ? no : "";
    }

    @Override
    public boolean keepsToken() {
        return true;
    }

    @Override
    public boolean disconnect(String memberNo, String token) {
        if (token == null) {
            return false;
        }
        try {
            revoker.revoke(addresses.of("https://oauth2.googleapis.com/revoke"), Map.of("token", token));
        } catch (HttpClientErrorException.BadRequest e) {
            // 이용자가 구글 계정에서 먼저 끊었으면 토큰이 이미 무효다. 바라던 결과이므로 실패로 알리지 않는다
            if (!e.getResponseBodyAsString().contains("invalid_token")) {
                throw e;
            }
        }
        return true;
    }
}
