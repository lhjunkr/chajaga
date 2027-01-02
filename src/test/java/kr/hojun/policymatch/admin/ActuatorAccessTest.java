package kr.hojun.policymatch.admin;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 지표는 관리자만 보고, metrics 말고는 아무것도 열지 않는다.
 * SecurityConfig 의 마지막 규칙이 permitAll 이라, 주소가 /actuator 로 돌아가면 누구나 본다.
 *
 * 배경: docs/decisions.md D-094
 */
@SpringBootTest(properties = "admin.token=test-token")
class ActuatorAccessTest {

    private static final String METRICS = "/api/v1/admin/actuator/metrics";

    @Autowired WebApplicationContext context;
    @Autowired MeterRegistry meters;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder asAdmin(String path) {
        return get(path).header(AdminTokenFilter.HEADER, "test-token");
    }

    @Test
    void 비로그인은_401_일반_회원은_403() throws Exception {
        for (String path : new String[] {METRICS, METRICS + "/hikaricp.connections.active"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(oauth2Login().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void 관리자_토큰으로_DB_연결_수를_본다() throws Exception {
        mvc.perform(asAdmin(METRICS)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.names", hasItem("hikaricp.connections.active")));
        mvc.perform(asAdmin(METRICS + "/hikaricp.connections.active")).andExpect(status().isOk())
                .andExpect(jsonPath("$.measurements[0].value").isNumber());
    }

    /** 속성 이름을 잘못 적어도 앱은 뜨고 p50 · p95 만 조용히 사라진다. 그래서 값이 나오는지 확인한다. */
    @Test
    void 응답_시간의_p50과_p95가_나온다() throws Exception {
        meters.timer("http.server.requests", "uri", "/test").record(Duration.ofMillis(10));

        for (String phi : new String[] {"0.5", "0.95"}) {
            mvc.perform(asAdmin(METRICS + "/http.server.requests.percentile").param("tag", "phi:" + phi))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void 기본_주소와_다른_항목은_관리자여도_404() throws Exception {
        for (String path : new String[] {"/actuator", "/actuator/metrics", "/api/v1/admin/actuator/env",
                "/api/v1/admin/actuator/beans", "/api/v1/admin/actuator/heapdump", "/api/v1/admin/actuator/loggers"}) {
            mvc.perform(asAdmin(path)).andExpect(status().isNotFound());
        }
    }
}
