package kr.hojun.policymatch.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

/**
 * 애플 로그인. 애플 개발자 계정에서 만든 Services ID · 팀 ID · 키 ID · 비공개 키(.p8)를 쓴다.
 *
 * [비밀값] 애플은 정해진 비밀번호 대신, .p8 키로 서명한 짧은 증명서(JWT)를 받는다. 길어도 6개월이면 만료되므로 미리 만들어 두지 않고
 * 애플을 부를 때마다 5분짜리를 새로 만든다. 그래서 만료로 로그인이 멈추는 날이 오지 않는다.
 *
 * [범위] 이름 · 이메일을 요청하지 않는다. 범위를 하나라도 적으면 애플은 결과를 다른 사이트에서 온 POST 로 보내는데(form_post),
 * 그러면 세션 쿠키(SameSite=Lax)가 실려 오지 않는다. 적지 않으면 다른 회사처럼 주소로 돌아온다(AppLoginRequests 가 뺀다).
 *
 * 공식 문서: https://developer.apple.com/documentation/signinwithapplerestapi
 *           https://appleid.apple.com/.well-known/openid-configuration (아래 주소의 근거)
 * 배경: docs/decisions.md D-089
 */
@Component
@Order(4)
public class AppleLogin implements LoginProvider {

    static final String ID = "apple";
    static final String ISSUER = "https://appleid.apple.com";
    static final String KEYS = "https://appleid.apple.com/auth/keys";
    private static final Duration SECRET_LIFE = Duration.ofMinutes(5);

    private final String clientId;
    private final String teamId;
    private final String keyId;
    private final ECPrivateKey key;
    private final LoginSetup setup;
    private final TokenRevoker revoker;
    private final LoginAddresses addresses;

    public AppleLogin(@Value("${apple.login.client-id:}") String clientId,
                      @Value("${apple.login.team-id:}") String teamId,
                      @Value("${apple.login.key-id:}") String keyId,
                      @Value("${apple.login.private-key:}") String privateKey,
                      LoginTokenVault vault, TokenRevoker revoker, LoginAddresses addresses) {
        this.clientId = clientId == null ? "" : clientId.strip();
        this.teamId = teamId == null ? "" : teamId.strip();
        this.keyId = keyId == null ? "" : keyId.strip();
        String pem = privateKey == null ? "" : privateKey.strip();
        this.key = parse(pem);
        this.setup = LoginSetup.of(Map.of("APPLE_CLIENT_ID", this.clientId, "APPLE_TEAM_ID", this.teamId,
                        "APPLE_KEY_ID", this.keyId, "APPLE_PRIVATE_KEY", pem))
                .and(() -> key == null ? "APPLE_PRIVATE_KEY 를 읽을 수 없습니다. 애플에서 받은 .p8 파일의 내용이어야 합니다." : null)
                .and(vault::problem);
        this.revoker = revoker;
        this.addresses = addresses;
    }

    /** .p8 파일의 내용. 머리말 · 꼬리말과 줄바꿈은 있어도 없어도 된다(.env 에는 한 줄로 적는다). 비어 있거나 읽을 수 없으면 null. */
    private static ECPrivateKey parse(String pem) {
        String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replace("\\n", "").replaceAll("\\s", "");
        try {
            ECPrivateKey key = (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
            return key.getParams().getOrder().bitLength() == 256 ? key : null;   // 애플의 키는 P-256 이다
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return null;   // 예외의 문장에 값의 일부가 들어 있을 수 있어 옮기지 않는다
        }
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return "애플";
    }

    @Override
    public LoginSetup setup() {
        return setup;
    }

    String clientId() {
        return clientId;
    }

    /** 부를 때마다 비밀값을 새로 만든다. 토큰을 받을 때도 이것을 다시 부른다(SecurityConfig). */
    @Override
    public ClientRegistration registration() {
        return ClientRegistration.withRegistrationId(ID)
                .clientName("Apple")
                .clientId(clientId)
                .clientSecret(secret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                // 스프링에게 id_token 을 쓰는 방식임을 알리는 표시다. 애플에는 보내지 않는다(asksNoScope)
                .scope("openid")
                .authorizationUri(addresses.of("https://appleid.apple.com/auth/authorize") + "?response_mode=query")
                .tokenUri(addresses.of("https://appleid.apple.com/auth/token"))
                .jwkSetUri(addresses.of(KEYS))
                .issuerUri(ISSUER)
                .userNameAttributeName("sub")
                // 애플 문서에 없는 값(PKCE)은 보내지 않는다. 가로챈 코드는 비밀값과 nonce 때문에 쓸 수 없다
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(false).build())
                .build();
    }

    @Override
    public boolean asksNoScope() {
        return true;
    }

    /** 문서: https://developer.apple.com/documentation/accountorganizationaldatasharing/creating-a-client-secret */
    private String secret() {
        Instant now = Instant.now();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keyId).build(), new JWTClaimsSet.Builder()
                .issuer(teamId).subject(clientId).audience(ISSUER)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plus(SECRET_LIFE))).build());
        try {
            jwt.sign(new ECDSASigner(key, Curve.P_256));
        } catch (JOSEException e) {
            throw new IllegalStateException("애플에 보낼 비밀값을 만들지 못했습니다. APPLE_PRIVATE_KEY 를 확인하세요.");
        }
        return jwt.serialize();
    }

    /** 문서에 모양이 정해져 있지 않다. 다른 회사와 같은 한도(255자, 공백 없는 ASCII)만 확인한다. */
    @Override
    public String memberNo(Map<String, Object> userInfo) {
        String no = String.valueOf(userInfo.get("sub"));
        return userInfo.get("sub") != null && no.matches("[!-~]{1,255}") ? no : "";
    }

    @Override
    public boolean keepsToken() {
        return true;
    }

    /** 이용자가 먼저 끊었어도 애플은 200 으로 답한다. */
    @Override
    public boolean disconnect(String memberNo, String token) {
        if (!enabled() || token == null) {
            return false;
        }
        revoker.revoke(addresses.of("https://appleid.apple.com/auth/revoke"), Map.of(
                "client_id", clientId, "client_secret", secret(), "token", token, "token_type_hint", "refresh_token"));
        return true;
    }
}
