package kr.hojun.policymatch.auth;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import kr.hojun.policymatch.member.MemberStore;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

/**
 * 로그인이 끝나면 회원을 등록하고, 세션 유지 시간을 늘린 뒤 첫 화면("/")으로 보낸다.
 *
 * [세션 유지 시간]
 * 기본 유지 시간(server.servlet.session.timeout=10m)은 '로그인 중'인 세션용이다.
 * 로그인 버튼만 누르고 떠난 세션이 메모리에 오래 남지 않게 짧게 두고, 로그인을 마친 세션만 길게(회원 30일 · 관리자 12시간, LoginKeeper) 늘린다.
 *
 * [돌아갈 곳]
 * 항상 "/" 하나다(아이폰 앱의 로그인 창에서 온 것만 앱으로 돌아간다, D-088). 돌아갈 주소를 요청이 정하게 하면 남의 사이트로 보내는 열린 리다이렉트(open redirect)가 된다.
 * 로그인 전에 보던 검색 조건(# 뒤)은 화면이 sessionStorage 에 적어 두었다가 되살린다(js/start.js · all.html).
 *
 * [회원 등록]
 * 이 시점에 회원 행을 만든다(이미 있으면 그대로, MemberStore.ensure). 로그인이 필요한 API 는 이 행이 있어야 동작한다.
 * 연결을 끊는 데 토큰이 필요한 회사면 갱신 토큰도 이때 암호화해 맡긴다(LoginTokenVault, D-086).
 * 다른 기기에서 탈퇴해 행이 없어진 세션은 다음 요청 때 끊긴다(CurrentMember).
 *
 * 세션 ID 는 이 처리 전에 스프링 시큐리티가 새로 바꾼다(세션 고정 공격 방지, 기본 동작). 여기서 따로 하지 않는다.
 *
 * 배경: docs/decisions.md D-031 · D-084
 */
public class LoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final LoginKeeper keeper;
    private final MemberStore members;
    private final LoginTokenVault vault;
    private final AppLogin app;

    public LoginSuccessHandler(LoginKeeper keeper, MemberStore members, LoginTokenVault vault, AppLogin app) {
        super("/");
        setAlwaysUseDefaultTargetUrl(true);
        this.keeper = keeper;
        this.members = members;
        this.vault = vault;
        this.app = app;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        if (authentication instanceof OAuth2AuthenticationToken token) {
            String provider = token.getAuthorizedClientRegistrationId();
            long memberId = members.ensure(provider, token.getName());
            if (request.getAttribute(LoginTokenRepository.REFRESH_TOKEN) instanceof String refreshToken) {
                vault.save(provider, memberId, refreshToken);
            }
            String challenge = AppLoginRequests.challenge(request);
            if (challenge != null) {
                backToApp(request, response, app.issue(challenge, token));
                return;
            }
        }
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.setMaxInactiveInterval(keeper.idleSeconds(authentication));
        }
        super.onAuthenticationSuccess(request, response, authentication);
    }

    /** 아이폰 앱의 로그인 창이면 앱으로 돌려보낸다. 창에는 로그인을 남기지 않고, 사파리에서 하던 로그인이 있으면 그대로 둔다(AppLoginRequests). */
    private static void backToApp(HttpServletRequest request, HttpServletResponse response, String code) throws IOException {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) == null) {
            session.invalidate();
        }
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.sendRedirect(AppLogin.RETURN_TO + "?code=" + code);
    }
}
