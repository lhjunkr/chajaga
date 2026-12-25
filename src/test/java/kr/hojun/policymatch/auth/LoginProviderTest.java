package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 여러 로그인 회사를 함께 두는 규칙. (D-085 · D-090) */
class LoginProviderTest {

    private final List<String> alerts = new ArrayList<>();

    private LoginProviders all(String kakao, String naver, String google, String apple, String key, String off) {
        LoginTokenVault vault = new LoginTokenVault(key, null);
        LoginAddresses to = new LoginAddresses();
        TokenRevoker revoker = new TokenRevoker();
        String p8 = apple.isEmpty() ? "" : FakeLoginServer.APPLE_P8;
        return new LoginProviders(List.of(KakaoLoginTest.kakao(kakao, kakao), new NaverLogin(naver, naver, vault, revoker, to),
                new GoogleLogin(google, google, vault, revoker, to), new AppleLogin(apple, apple, apple, p8, vault, revoker, to)), off, alerts::add);
    }

    private static List<String> states(LoginProviders providers) {
        return providers.statuses().stream().map(LoginProviders.Status::state).toList();
    }

    @Test
    void 키가_하나도_없을_때_하나만_있을_때_모두_있을_때() {
        String x = "top-secret-value", key = LoginTokenVaultTest.KEY;
        assertEquals(List.of(), all("", "", "", "", "", "").enabledIds());
        assertEquals(List.of("꺼짐", "꺼짐", "꺼짐", "꺼짐"), states(all("", "", "", "", "", "")));
        assertTrue(all("", "", "", "", "", "").find("kakao").isPresent(), "키가 없어도 탈퇴할 수 있게 찾을 수는 있다");
        assertEquals(List.of("kakao"), all(x, "", "", "", "", "").enabledIds(), "카카오만이면 암호화 키가 없어도 된다");
        assertEquals(List.of("naver"), all("", x, "", "", key, "").enabledIds());
        assertEquals(List.of("google"), all("", "", x, "", key, "").enabledIds());
        assertEquals(List.of("apple"), all("", "", "", x, key, "").enabledIds());
        assertEquals(List.of("kakao", "naver", "google", "apple"), all(x, x, x, x, key, "").enabledIds());
    }

    @Test
    void 암호화_키가_없거나_틀리면_토큰이_필요한_회사만_꺼지고_알린다() {
        String x = "top-secret-value";
        for (String key : List.of("", "wrong-key-value")) {
            alerts.clear();
            LoginProviders providers = all(x, x, "", x, key, "");
            assertEquals(List.of("kakao"), providers.enabledIds());
            assertEquals(List.of("켜짐", "설정 오류", "꺼짐", "설정 오류"), states(providers));
            providers.report();
            String told = alerts.get(0) + providers.statuses();
            assertTrue(told.contains("LOGIN_TOKEN_KEY") && told.contains("네이버"), told);
            assertFalse(told.contains(x) || told.contains("wrong-key-value") || told.contains(FakeLoginServer.APPLE_P8), told);
        }
        alerts.clear();
        all(x, "", "", "", "", "").report();
        assertEquals(List.of(), alerts, "잘못된 것이 없으면 알리지 않는다");
    }

    @Test
    void 키를_둔_채_따로_끌_수_있고_탈퇴할_때_연결은_끊을_수_있다() {
        LoginProviders providers = all("x", "x", "x", "x", LoginTokenVaultTest.KEY, " Naver ,apple,nobody");
        assertEquals(List.of("kakao", "google"), providers.enabledIds());
        assertEquals(List.of("켜짐", "꺼짐", "켜짐", "꺼짐"), states(providers));
        assertTrue(providers.find("naver").orElseThrow().enabled(), "키는 남아 있다");
        assertTrue(providers.find("nobody").isEmpty());
        providers.report();
    }

    @Test
    void 키가_일부만_있으면_비어_있는_설정의_이름만_알린다() {
        LoginSetup setup = LoginSetup.of(Map.of("A_ID", "top-secret-value", "A_SECRET", "", "A_KEY", ""));
        assertEquals(LoginSetup.State.ERROR, setup.state());
        assertEquals("비어 있는 설정: A_KEY, A_SECRET", setup.problem());
    }

    @Test
    void 운영에서는_공식_주소를_쓰고_가짜_서버로_바꿀_설정이_없다() throws IOException {
        assertEquals("https://kauth.kakao.com/oauth/token", new LoginAddresses().of("https://kauth.kakao.com/oauth/token"));
        assertEquals(0, LoginAddresses.class.getDeclaredFields().length, "설정값을 읽지 않는다");
        try (var files = Files.walk(Path.of("src/main"))) {
            for (Path file : files.filter(f -> f.toString().matches(".*\\.(java|properties|yml)")).toList()) {
                String text = Files.readString(file);
                assertFalse(text.contains("extends LoginAddresses") || text.contains("new FakeLoginServer"), file.toString());
            }
        }
    }
}
