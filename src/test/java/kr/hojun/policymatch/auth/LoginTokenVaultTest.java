package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 연결 끊기용 토큰의 암호화 보관. (D-086) */
@SpringBootTest
@Transactional
class LoginTokenVaultTest {

    /** 테스트용 키 두 개. 32바이트를 Base64 로 적은 것. */
    static final String KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    static final String OTHER_KEY = "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";

    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;

    @Test
    void 저장한_것을_같은_키로만_푼다() {
        LoginTokenVault vault = new LoginTokenVault(KEY, jdbc);
        long id = members.ensure("naver", "9000000211");
        vault.save("naver", id, "refresh-1");
        byte[] first = vault.sealed(id).orElseThrow();
        assertEquals("refresh-1", vault.open("naver", id, first));

        vault.save("naver", id, "refresh-1");
        assertFalse(Arrays.equals(first, vault.sealed(id).orElseThrow()), "같은 토큰이라도 암호문은 매번 다르다");

        assertThrows(IllegalStateException.class, () -> new LoginTokenVault(OTHER_KEY, jdbc).open("naver", id, first));
        assertThrows(IllegalStateException.class, () -> new LoginTokenVault("", jdbc).open("naver", id, first));
        assertThrows(IllegalStateException.class, () -> vault.open("naver", id + 1, first), "다른 회원의 줄로 옮기면 풀리지 않는다");
        assertThrows(IllegalStateException.class, () -> vault.open("google", id, first));
        first[first.length - 1] ^= 1;
        assertThrows(IllegalStateException.class, () -> vault.open("naver", id, first), "한 글자라도 바뀌면 풀리지 않는다");
        assertThrows(IllegalStateException.class, () -> vault.open("naver", id, new byte[3]));
    }

    @Test
    void 회원을_지우면_토큰도_지워진다() {
        LoginTokenVault vault = new LoginTokenVault(KEY, jdbc);
        long id = members.ensure("naver", "9000000212");
        vault.save("naver", id, "refresh-2");
        members.delete(id);
        assertTrue(vault.sealed(id).isEmpty());
    }

    @Test
    void 키의_모양이_틀리면_값을_적지_않고_알린다() {
        for (String bad : new String[] {"너무-짧은-키", "c2hvcnQ=", KEY + KEY}) {
            String message = assertThrows(IllegalStateException.class, () -> new LoginTokenVault(bad, jdbc)).getMessage();
            assertTrue(message.contains("LOGIN_TOKEN_KEY"), message);
            assertFalse(message.contains(bad), message);
        }
        assertFalse(new LoginTokenVault(" ", jdbc).ready());
        assertNotEquals(KEY, OTHER_KEY);
    }

    @Test
    void 네이버를_켜려면_키_세_개가_모두_있어야_한다() {
        assertFalse(naver("", "", "").enabled());
        assertFalse(naver("", "", KEY).enabled(), "암호화 키만 있는 것은 괜찮다");
        assertTrue(naver("id", "secret", KEY).enabled());
        assertTrue(assertThrows(IllegalStateException.class, () -> naver("id", "secret", "")).getMessage().contains("LOGIN_TOKEN_KEY"));
        assertTrue(assertThrows(IllegalStateException.class, () -> naver("id", "", KEY)).getMessage().contains("NAVER_CLIENT_SECRET"));
    }

    @Test
    void 구글도_키_세_개가_모두_있어야_한다() {
        assertFalse(google("", "", "").enabled());
        assertTrue(google("id", "secret", KEY).enabled());
        assertTrue(assertThrows(IllegalStateException.class, () -> google("id", "secret", "")).getMessage().contains("LOGIN_TOKEN_KEY"));
        assertTrue(assertThrows(IllegalStateException.class, () -> google("", "secret", KEY)).getMessage().contains("GOOGLE_CLIENT_ID"));
    }

    @Test
    void 애플은_키가_모두_맞아야_하고_오류에_값을_적지_않는다() {
        String p8 = FakeLoginServer.APPLE_P8;
        assertFalse(apple("", "", "", "", "").enabled());
        assertTrue(apple("c", "t", "k", p8, KEY).enabled());
        assertTrue(apple("c", "t", "k", "-----BEGIN PRIVATE KEY-----\n" + p8.substring(0, 64) + "\n" + p8.substring(64) + "\n-----END PRIVATE KEY-----\n", KEY).enabled(), "파일 그대로");
        assertTrue(apple("c", "t", "k", "-----BEGIN PRIVATE KEY-----\\n" + p8 + "\\n-----END PRIVATE KEY-----", KEY).enabled(), "줄바꿈을 글자로 적은 것");
        assertTrue(assertThrows(IllegalStateException.class, () -> apple("c", "t", "k", p8, "")).getMessage().contains("LOGIN_TOKEN_KEY"));
        assertTrue(assertThrows(IllegalStateException.class, () -> apple("c", "", "k", p8, KEY)).getMessage().contains("APPLE_TEAM_ID"));
        for (String wrong : new String[] {"secret-value", p8.substring(8), "한글"}) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> apple("c", "t", "k", wrong, KEY));
            assertTrue(e.getMessage().contains("APPLE_PRIVATE_KEY") && !e.getMessage().contains(wrong) && e.getCause() == null, e.getMessage());
        }
    }

    private AppleLogin apple(String id, String team, String keyId, String p8, String key) {
        return new AppleLogin(id, team, keyId, p8, new LoginTokenVault(key, jdbc), new TokenRevoker(), new LoginAddresses());
    }

    private GoogleLogin google(String id, String secret, String key) {
        return new GoogleLogin(id, secret, new LoginTokenVault(key, jdbc), new TokenRevoker(), new LoginAddresses());
    }

    private NaverLogin naver(String id, String secret, String key) {
        return new NaverLogin(id, secret, new LoginTokenVault(key, jdbc), new TokenRevoker(), new LoginAddresses());
    }
}
