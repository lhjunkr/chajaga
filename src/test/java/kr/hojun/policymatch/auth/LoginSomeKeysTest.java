package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 카카오는 키가 반쪽, 애플은 키가 깨짐, 네이버는 LOGIN_OFF, 구글만 멀쩡할 때: 구글만 켜지고 사이트는 그대로다. (D-090) */
@SpringBootTest(properties = {"kakao.login.client-id=top-secret-1", "kakao.login.client-secret=",
        "naver.login.client-id=top-secret-2", "naver.login.client-secret=top-secret-2",
        "google.login.client-id=top-secret-3", "google.login.client-secret=top-secret-3",
        "apple.login.client-id=top-secret-4", "apple.login.team-id=top-secret-4", "apple.login.key-id=top-secret-4", "apple.login.private-key=top-secret-4",
        "login.token-key=" + LoginTokenVaultTest.KEY, "login.off=naver"})
class LoginSomeKeysTest {

    @Autowired WebApplicationContext context;
    @Value("${admin.token}") String adminToken;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void 멀쩡한_회사만_켜지고_나머지는_그대로_동작한다() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(jsonPath("$.loginProviders.length()").value(1)).andExpect(jsonPath("$.loginProviders[0]").value("google"));
        String to = mvc.perform(get("/oauth2/authorization/google")).andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertEquals("https://accounts.google.com/o/oauth2/v2/auth", to.substring(0, to.indexOf('?')));
        for (String off : new String[] {"kakao", "naver", "apple"}) {
            mvc.perform(get("/oauth2/authorization/" + off)).andExpect(redirectedUrl("/?login=error"));
        }
        mvc.perform(get("/index.html")).andExpect(status().isOk());
    }

    @Test
    void 관리자만_회사별_상태를_보고_키의_값은_보이지_않는다() throws Exception {
        mvc.perform(get("/api/v1/admin/logins")).andExpect(status().isUnauthorized());
        String body = mvc.perform(get("/api/v1/admin/logins").header("X-Admin-Token", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].state").value("설정 오류")).andExpect(jsonPath("$[0].problem").value("비어 있는 설정: KAKAO_CLIENT_SECRET"))
                .andExpect(jsonPath("$[1].state").value("꺼짐"))
                .andExpect(jsonPath("$[2].state").value("켜짐"))
                .andExpect(jsonPath("$[3].state").value("설정 오류"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("top-secret"), body);
    }
}
