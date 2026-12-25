package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 화면이 로그인 상태를 묻는 API(GET /api/v1/me).
 *
 *  - 비로그인: 세션을 만들지 않고 {loginAvailable, loginProviders, loggedIn:false} 만 답한다. 그래서 쿠키가 생기지 않는다(비로그인 쿠키 0개 원칙, D-024).
 *  - 로그인: CSRF 토큰도 함께 준다. 화면은 로그아웃 · 즐겨찾기 저장처럼 세션 쿠키로 사용자를 알아보는 요청에
 *    이 값을 헤더로 실어 보낸다. 토큰은 세션 안에 저장되므로 비로그인 사용자에게는 만들지 않는다.
 *    화면은 열릴 때마다 이 API 를 부르므로 로그인 유지 기간도 여기서 다시 시작한다(LoginKeeper, D-084).
 *  - 어느 회사로 로그인했는지(provider)는 주고, 회원번호는 화면에 주지 않는다. 화면에서 쓸 곳이 없다.
 *  - 사람마다 응답이 다르므로 브라우저 · 중간 서버가 저장하지 않게 no-store 를 붙인다.
 *
 * 배경: docs/decisions.md D-031 · D-085
 */
@RestController
public class MeController {

    private final LoginProviders providers;
    private final LoginKeeper keeper;

    public MeController(LoginProviders providers, LoginKeeper keeper) {
        this.providers = providers;
        this.keeper = keeper;
    }

    @GetMapping("/api/v1/me")
    public ResponseEntity<MeResponse> me(HttpServletRequest request, HttpServletResponse response) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        CsrfToken csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        MeResponse body;
        if (authentication instanceof OAuth2AuthenticationToken login && csrf != null) {
            body = MeResponse.loggedIn(login.getAuthorizedClientRegistrationId(), csrf);
            keeper.renew(request, response, authentication);
        } else {
            body = MeResponse.anonymous(providers.enabledIds());
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
