package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;

/**
 * 로그인 회사의 토큰을 메모리에도 세션에도 남기지 않는다.
 *
 * 스프링 기본 동작은 로그인한 사람마다 토큰을 앱 메모리(InMemoryOAuth2AuthorizedClientService)에 쌓아 둔다.
 * 이 서비스는 로그인할 때 회원번호만 한 번 받고 회사의 API 를 다시 부르지 않으므로 토큰이 필요 없다.
 * 쓰지 않는 열쇠를 들고 있지 않으면, 서버가 뚫려도 이용자의 계정까지 넘어갈 수단이 없다.
 *
 * 탈퇴할 때 연결을 끊는 데 토큰이 꼭 필요한 회사(LoginProvider.keepsToken)만 갱신 토큰을 이 요청이 끝날 때까지 들고 있는다.
 * 이 시점에는 회원 줄이 아직 없어서, 회원을 등록하는 LoginSuccessHandler 가 이어받아 암호화해 맡긴다(LoginTokenVault).
 * 카카오는 앱의 어드민 키로 끊으므로 해당하지 않는다(KakaoUnlinkClient).
 *
 * 배경: docs/decisions.md D-031 · D-086
 */
public class LoginTokenRepository implements OAuth2AuthorizedClientRepository {

    static final String REFRESH_TOKEN = LoginTokenRepository.class.getName() + ".refreshToken";

    private final LoginProviders providers;

    public LoginTokenRepository(LoginProviders providers) {
        this.providers = providers;
    }

    @Override
    public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String clientRegistrationId,
                                                                     Authentication principal,
                                                                     HttpServletRequest request) {
        return null;
    }

    @Override
    public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                                     HttpServletRequest request, HttpServletResponse response) {
        if (client.getRefreshToken() != null && providers.require(client.getClientRegistration().getRegistrationId()).keepsToken()) {
            request.setAttribute(REFRESH_TOKEN, client.getRefreshToken().getTokenValue());
        }
    }

    @Override
    public void removeAuthorizedClient(String clientRegistrationId, Authentication principal,
                                       HttpServletRequest request, HttpServletResponse response) {
        // 저장한 것이 없다
    }
}
