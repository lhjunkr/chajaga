package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 앱의 웹 화면이 시스템 로그인 창의 결과를 받아 로그인을 마친다(AppLogin).
 *
 * JSON 만 받는다. 다른 사이트의 화면은 JSON 을 보낼 때 브라우저의 사전 확인(CORS)을 거쳐야 하고 우리는 허용하지 않는다.
 * 그래서 남이 자기 로그인을 이용자의 브라우저에 심는 것(로그인 CSRF)을 막는다.
 *
 * 배경: docs/decisions.md D-088
 */
@RestController
public class AppLoginController {

    record Result(String code, String verifier) {
    }

    private final AppLogin app;
    private final LoginKeeper keeper;

    public AppLoginController(AppLogin app, LoginKeeper keeper) {
        this.app = app;
        this.keeper = keeper;
    }

    @PostMapping(path = "/api/v1/login/app", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> finish(@RequestBody Result result, HttpServletRequest request, HttpServletResponse response) {
        Optional<OAuth2AuthenticationToken> login = app.redeem(result.code(), result.verifier());
        if (login.isEmpty()) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("message", "로그인하지 못했습니다. 다시 시도해 주세요."));
        }
        // 쓰던 세션을 잇지 않고 새로 만든다. 미리 심어 둔 세션 번호로 로그인되는 것(세션 고정)과 앞 사람의 값이 남는 것을 막는다
        HttpSession before = request.getSession(false);
        if (before != null) {
            before.invalidate();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(login.get());
        new HttpSessionSecurityContextRepository().saveContext(context, request, response);
        request.getSession().setMaxInactiveInterval(keeper.idleSeconds(login.get()));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
