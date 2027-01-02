package kr.hojun.policymatch.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 관리 토큰이 비었거나, 운영인데 공개된 예시 값(.env.example) 그대로면 헤더로는 관리 API 를 열 수 없다(503).
 *
 * 설정값(admin.token · APP_VERSION)으로 AdminToken 을 만들고 실제 AdminTokenFilter 의 응답 코드를 본다. DB 는 쓰지 않는다.
 * APP_VERSION 을 주지 않으면 로컬이다.
 *
 * 배경: docs/decisions.md D-092
 */
@ExtendWith(OutputCaptureExtension.class)
class AdminTokenTest {

    private static final String EXAMPLE = "change-me";
    private static final String PRODUCTION = "APP_VERSION=79b66e1";

    /** 필터를 직접 불러 인증 정보가 스레드에 남는다. 지우지 않으면 다음 테스트가 ADMIN 으로 시작한다. */
    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    /** 이 설정으로 뜬 서버에 X-Admin-Token 으로 given 을 보냈을 때의 응답 코드 */
    private static int statusOf(String given, String... settings) {
        AtomicInteger status = new AtomicInteger();
        new ApplicationContextRunner().withBean(AdminToken.class).withPropertyValues(settings).run(context -> {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/sources");
            request.addHeader(AdminTokenFilter.HEADER, given);
            MockHttpServletResponse response = new MockHttpServletResponse();
            new AdminTokenFilter(context.getBean(AdminToken.class), r -> true, r -> true)
                    .doFilter(request, response, new MockFilterChain());
            assertFalse(response.getContentAsString().contains(EXAMPLE), "응답에 토큰 값이 있다");
            status.set(response.getStatus());
        });
        return status.get();
    }

    @Test
    void 비어_있으면_로컬도_운영도_503() {
        assertEquals(503, statusOf("", "admin.token="));
        assertEquals(503, statusOf("", "admin.token=", PRODUCTION));
    }

    @Test
    void 로컬에서는_예시_값으로_열린다(CapturedOutput output) {
        assertEquals(200, statusOf(EXAMPLE, "admin.token=" + EXAMPLE));
        assertFalse(output.getAll().contains("ERROR"));
    }

    @Test
    void 운영에서_예시_값_그대로면_503() {
        assertEquals(503, statusOf(EXAMPLE, "admin.token=" + EXAMPLE, PRODUCTION));
    }

    @Test
    void 운영에서_예시_값_그대로면_뜰_때_이유를_한_번_남기고_값은_남기지_않는다(CapturedOutput output) {
        statusOf(EXAMPLE, "admin.token=" + EXAMPLE, PRODUCTION);
        assertEquals(1, output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains("ADMIN_TOKEN")).count());
        assertFalse(output.getAll().contains(EXAMPLE), "로그에 토큰 값이 있다");
    }

    @Test
    void 운영에서_바꾼_값은_열리고_틀린_값은_401(CapturedOutput output) {
        assertEquals(200, statusOf("my-own-token", "admin.token=my-own-token", PRODUCTION));
        assertEquals(401, statusOf(EXAMPLE, "admin.token=my-own-token", PRODUCTION));
        assertTrue(output.getAll().lines().noneMatch(l -> l.contains("ERROR")));
    }
}
