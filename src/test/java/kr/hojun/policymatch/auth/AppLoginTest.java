package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

/** 앱으로 넘기는 한 번만 쓰는 값. (D-088) */
class AppLoginTest {

    private static final String VERIFIER = "phone-A-only";
    private final Instant[] now = {Instant.parse("2026-12-25T00:00:00Z")};
    private final AppLogin app = new AppLogin(new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now[0]; }
    });

    private String issue() {
        var roles = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        var login = new OAuth2AuthenticationToken(new DefaultOAuth2User(roles, Map.of("id", "1"), "id"), roles, "google");
        login.setDetails("로그인 창의 세션 번호");
        return app.issue(AppLogin.challengeOf(VERIFIER), login);
    }

    @Test
    void 한_번만_쓸_수_있다() {
        String code = issue();
        var login = app.redeem(code, VERIFIER).orElseThrow();
        assertEquals("1", login.getName());
        assertEquals(null, login.getDetails(), "로그인 창의 요청 정보는 넘기지 않는다");
        assertTrue(app.redeem(code, VERIFIER).isEmpty());
        assertNotEquals(issue(), issue());
    }

    @Test
    void 일분이_지나면_못_쓴다() {
        String inTime = issue(), late = issue();
        now[0] = now[0].plus(AppLogin.LIFE).minus(Duration.ofMillis(1));
        assertTrue(app.redeem(inTime, VERIFIER).isPresent());
        now[0] = now[0].plusMillis(1);
        assertTrue(app.redeem(late, VERIFIER).isEmpty());
    }

    @Test
    void 다른_기기는_못_쓰고_한_번_틀리면_맞는_기기도_못_쓴다() {
        String code = issue();
        assertTrue(app.redeem(code, "phone-B").isEmpty());
        assertTrue(app.redeem(code, VERIFIER).isEmpty());
        assertTrue(app.redeem(issue(), null).isEmpty());
        assertTrue(app.redeem(null, VERIFIER).isEmpty());
        assertTrue(app.redeem("없는 값", VERIFIER).isEmpty());
        assertTrue(app.redeem(issue(), AppLogin.challengeOf(VERIFIER)).isEmpty(), "주소에 보이는 해시로는 안 된다");
    }

    @Test
    void 해시의_모양만_받는다() {
        assertTrue(AppLogin.isChallenge(AppLogin.challengeOf("x")));
        for (String wrong : new String[] {null, "", "짧다", "a".repeat(42), "a".repeat(44), "a".repeat(42) + "=", "a".repeat(42) + "\n"}) {
            assertFalse(AppLogin.isChallenge(wrong), wrong);
        }
        // RFC 7636 부록 B 의 예
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", AppLogin.challengeOf("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
    }
}
