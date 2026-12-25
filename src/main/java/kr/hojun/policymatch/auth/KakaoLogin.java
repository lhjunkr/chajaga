package kr.hojun.policymatch.auth;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

/**
 * 카카오 로그인 설정.
 *
 * client-id 는 Kakao Developers 의 [앱] > [플랫폼 키] > [REST API 키], client-secret 은 그 키의 클라이언트 시크릿이다.
 *  - 둘 다 비어 있으면 카카오 로그인만 끈다. 사이트는 그대로 동작하고 화면은 버튼을 숨긴다(로그인은 선택 기능).
 *  - 하나만 있으면 설정 실수이므로 앱이 뜨지 않게 한다. 잘못된 설정은 배포 직후 헬스체크에서 드러나는 편이 낫다(D-020).
 *
 * 등록 정보를 application.properties(spring.security.oauth2.client.*)가 아닌 코드로 만드는 이유:
 * 스프링 부트 자동 설정은 client-id 가 비어 있으면 앱을 띄우지 않는다. "키가 없으면 로그인만 끄기"를 하려면 직접 만들어야 한다.
 *
 * 배경: docs/decisions.md D-031 · D-085
 */
@Component
@Order(1)
public class KakaoLogin implements LoginProvider {

    public static final String REGISTRATION_ID = "kakao";

    private final String clientId;
    private final String clientSecret;
    private final boolean enabled;
    private final KakaoUnlinkClient unlink;
    private final LoginAddresses addresses;

    public KakaoLogin(@Value("${kakao.login.client-id:}") String clientId,
                      @Value("${kakao.login.client-secret:}") String clientSecret,
                      KakaoUnlinkClient unlink, LoginAddresses addresses) {
        this.clientId = clientId == null ? "" : clientId.strip();
        this.clientSecret = clientSecret == null ? "" : clientSecret.strip();
        this.enabled = LoginProvider.allOrNone(label(),
                Map.of("KAKAO_CLIENT_ID", this.clientId, "KAKAO_CLIENT_SECRET", this.clientSecret));
        this.unlink = unlink;
        this.addresses = addresses;
    }

    @Override
    public String id() {
        return REGISTRATION_ID;
    }

    @Override
    public String label() {
        return "카카오";
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public ClientRegistration registration() {
        return ClientRegistration.withRegistrationId(REGISTRATION_ID)
                .clientName("Kakao")
                .clientId(clientId)
                .clientSecret(clientSecret)
                // 카카오는 client_id · client_secret 을 Authorization: Basic 헤더가 아니라 요청 본문(form)으로 받는다
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                // {baseUrl} 은 요청에서 만든다. Caddy 뒤에서는 X-Forwarded-Proto: https 덕분에 https://chajaga.com 이 된다
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri(addresses.of("https://kauth.kakao.com/oauth/authorize"))
                .tokenUri(addresses.of("https://kauth.kakao.com/oauth/token"))
                .userInfoUri(addresses.of("https://kapi.kakao.com/v2/user/me"))
                .userNameAttributeName("id")
                // scope 를 요청하지 않는다. 닉네임 · 프로필 사진 · 이메일 같은 동의항목은 받지 않는다
                .build();
    }

    /** 회원번호(id)는 카카오가 앱마다 다르게 주는 숫자다: 0 으로 시작하지 않는 1~19자리. */
    @Override
    public String memberNo(Map<String, Object> userInfo) {
        String no = String.valueOf(userInfo.get("id"));
        return no.matches("[1-9][0-9]{0,18}") ? no : "";
    }

    @Override
    public boolean disconnect(String memberNo, String token) {
        return unlink.unlink(memberNo);
    }
}
