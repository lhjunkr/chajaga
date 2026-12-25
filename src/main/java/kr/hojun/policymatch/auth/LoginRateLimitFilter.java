package kr.hojun.policymatch.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 로그인 시작 요청에 LoginRateLimiter 를 적용한다. 스프링 시큐리티 필터 체인 안에서만 쓴다.
 *
 * 이 클래스를 {@code @Component} 로 만들지 않는 이유: 빈으로 등록된 필터는 스프링 부트가 서블릿 필터로도 등록해
 * 모든 요청에 한 번 더 걸리기 때문이다.
 * 한도를 넘으면 세션을 만들기 전에 429 로 끊는다. 사람이 브라우저로 보는 화면이라 JSON 대신 짧은 안내 페이지를 준다.
 *
 * 켜지 않은 회사의 주소는 여기서 첫 화면으로 돌려보낸다. 그대로 두면 스프링이 500 으로 답한다(D-085).
 *
 * 배경: docs/decisions.md D-031 · D-085
 */
public class LoginRateLimitFilter extends OncePerRequestFilter {

    static final String PATH_PREFIX = "/oauth2/authorization/";

    private final LoginRateLimiter limiter;
    private final List<String> enabled;

    public LoginRateLimitFilter(LoginRateLimiter limiter, List<String> enabled) {
        this.limiter = limiter;
        this.enabled = enabled;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!enabled.contains(request.getRequestURI().substring(PATH_PREFIX.length()))) {
            response.sendRedirect("/?login=error");
            return;
        }
        // 앱에서 시작한 로그인의 값(AppLogin). 모양이 틀리면 끝까지 가도 앱이 쓸 수 없으므로 여기서 멈춘다
        String app = request.getParameter(AppLoginRequests.PARAM);
        if (app != null && !AppLogin.isChallenge(app)) {
            response.sendRedirect("/?login=error");
            return;
        }
        // 프록시(Caddy) 뒤에서도 getRemoteAddr() 는 사용자 IP 다(forward-headers-strategy=native)
        if (limiter.tryAcquire(request.getRemoteAddr())) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, "60");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write("""
                <!DOCTYPE html>
                <html lang="ko">
                <head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <title>잠시 후 다시 시도해 주세요 · 찾아가</title>
                <link rel="stylesheet" href="/css/app.css?v=18"></head>
                <body><div class="page">
                <div class="sign"><h1>로그인 요청이 너무 많습니다</h1><p>1분 뒤 다시 시도해 주세요.</p></div>
                <main class="view"><a class="btn" href="/">첫 화면으로</a></main>
                </div></body>
                </html>
                """);
    }
}
