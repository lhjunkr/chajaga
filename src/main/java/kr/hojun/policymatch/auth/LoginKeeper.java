package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.CookieSerializer.CookieValue;
import org.springframework.stereotype.Component;

/**
 * 로그인을 얼마나 유지하는가: 마지막으로 쓴 때부터 회원 30일, 관리자 12시간.
 *
 * 끊는 기준은 서버의 세션이다(SPRING_SESSION). 요청이 올 때마다 마지막 시각이 바뀌고, 그때부터 유지 시간이 지나면 세션이 없어진다.
 * 쿠키는 세션 번호를 들고 있을 뿐이다. 기본 쿠키는 브라우저를 닫으면 사라지므로, 회원에게는 유지 기간을 적은 쿠키를 다시 준다.
 * 화면은 열릴 때마다 GET /api/v1/me 를 부르므로 그때 한 번만 다시 쓴다(MeController). 쓰는 동안에는 기간이 계속 새로 시작한다.
 *
 * 관리자는 하던 대로다: 12시간, 브라우저를 닫으면 사라지는 쿠키. 관리 화면은 다른 사람의 의견 · 이메일을 보여 주기 때문이다.
 * HttpOnly · SameSite · Secure 는 여기서 정하지 않는다. 스프링이 application.properties 대로 만든 CookieSerializer 를 그대로 쓴다.
 *
 * 배경: docs/decisions.md D-084
 */
@Component
public class LoginKeeper {

    private final CookieSerializer cookies;
    private final int memberSeconds;
    private final int adminSeconds;

    public LoginKeeper(CookieSerializer cookies,
                       @Value("${login.idle-days:30}") int idleDays,
                       @Value("${login.admin-idle-minutes:720}") int adminIdleMinutes) {
        if (idleDays < 1 || idleDays > 400 || adminIdleMinutes < 1) {
            throw new IllegalStateException("login.idle-days 는 1~400, login.admin-idle-minutes 는 1 이상이어야 합니다.");
        }
        this.cookies = cookies;
        this.memberSeconds = idleDays * 24 * 60 * 60;
        this.adminSeconds = adminIdleMinutes * 60;
    }

    /** 로그인을 마친 세션의 유지 시간(초). */
    int idleSeconds(Authentication login) {
        return isAdmin(login) ? adminSeconds : memberSeconds;
    }

    /** 로그인한 요청에서 부른다. 회원이면 세션과 쿠키의 기간을 다시 시작한다. 관리자는 건드리지 않는다. */
    void renew(HttpServletRequest request, HttpServletResponse response, Authentication login) {
        HttpSession session = request.getSession(false);
        if (session == null || isAdmin(login)) {
            return;
        }
        if (session.getMaxInactiveInterval() != memberSeconds) {
            session.setMaxInactiveInterval(memberSeconds);   // 유지 시간이 짧던 때 로그인한 회원
        }
        CookieValue cookie = new CookieValue(request, response, session.getId());
        cookie.setCookieMaxAge(memberSeconds);
        cookies.writeCookieValue(cookie);
    }

    private static boolean isAdmin(Authentication login) {
        return login.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
