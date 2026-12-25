package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 여러 로그인 회사를 함께 두는 규칙. (D-085) */
class LoginProviderTest {

    @Test
    void 키가_일부만_있으면_비어_있는_설정의_이름만_알린다() {
        assertTrue(LoginProvider.allOrNone("가", Map.of("A_ID", "x", "A_SECRET", "y")));
        assertFalse(LoginProvider.allOrNone("가", Map.of("A_ID", "", "A_SECRET", "")));
        String message = assertThrows(IllegalStateException.class,
                () -> LoginProvider.allOrNone("가", Map.of("A_ID", "top-secret-value", "A_SECRET", ""))).getMessage();
        assertTrue(message.contains("A_SECRET"), message);
        assertFalse(message.contains("top-secret-value"), message);
    }

    @Test
    void 키가_없는_회사는_목록에_없지만_탈퇴할_수_있게_찾을_수는_있다() {
        LoginProviders providers = new LoginProviders(List.of(KakaoLoginTest.kakao("", "")));
        assertTrue(providers.enabledIds().isEmpty());
        assertTrue(providers.find("kakao").isPresent());
        assertTrue(providers.find("nobody").isEmpty());
        assertEquals(List.of("kakao"), new LoginProviders(List.of(KakaoLoginTest.kakao("a", "b"))).enabledIds());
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
