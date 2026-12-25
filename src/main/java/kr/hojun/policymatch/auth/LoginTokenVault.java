package kr.hojun.policymatch.auth;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 탈퇴할 때 연결을 끊는 데 쓸 토큰의 금고(member_login_token). AES-256-GCM 으로 암호화해 둔다.
 *
 * 키는 서버 설정(LOGIN_TOKEN_KEY, 32바이트를 Base64 로 적은 값)에만 둔다. DB 나 백업만 새어 나가서는 토큰을 읽을 수 없다.
 * 암호문은 (회사, 회원)에 묶는다(AAD). 다른 회원의 줄로 옮겨 놓으면 풀리지 않는다.
 * 키를 바꾸면 전에 저장한 토큰은 풀리지 않는다. 그 회원이 탈퇴하면 우리 쪽 정보는 지워지고 연결 끊기만 실패로 알려진다.
 *
 * 배경: docs/decisions.md D-086
 */
@Component
public class LoginTokenVault {

    private static final int IV = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;
    private final boolean wrong;
    private final JdbcTemplate jdbc;

    public LoginTokenVault(@Value("${login.token-key:}") String base64Key, JdbcTemplate jdbc) {
        String value = base64Key == null ? "" : base64Key.strip();
        this.key = parse(value);
        this.wrong = key == null && !value.isEmpty();
        this.jdbc = jdbc;
    }

    private static SecretKeySpec parse(String base64) {
        try {
            byte[] raw = Base64.getDecoder().decode(base64);
            return raw.length == 32 ? new SecretKeySpec(raw, "AES") : null;
        } catch (IllegalArgumentException e) {
            return null;   // 예외의 문장에 값의 일부가 들어 있을 수 있어 옮기지 않는다
        }
    }

    /** 토큰을 맡길 수 없으면 그 이유(설정 이름만), 맡길 수 있으면 null. 토큰이 필요한 회사의 로그인만 꺼진다. */
    String problem() {
        return key != null ? null : wrong ? "LOGIN_TOKEN_KEY 는 32바이트를 Base64 로 적은 값이어야 합니다(openssl rand -base64 32)."
                : "비어 있는 설정: LOGIN_TOKEN_KEY";
    }

    void save(String provider, long memberId, String token) {
        jdbc.update("""
                INSERT INTO member_login_token (member_id, token) VALUES (?, ?) AS n
                ON DUPLICATE KEY UPDATE token = n.token
                """, memberId, seal(provider, memberId, token));
    }

    /** 암호화한 그대로. 회원 줄을 지우기 전에 꺼내 두었다가 지운 뒤에 푼다. */
    public Optional<byte[]> sealed(long memberId) {
        return jdbc.queryForList("SELECT token FROM member_login_token WHERE member_id = ?", byte[].class, memberId).stream().findFirst();
    }

    /** 회사에서 이미 무효가 된 토큰을 지운다. */
    void forget(long memberId) {
        jdbc.update("DELETE FROM member_login_token WHERE member_id = ?", memberId);
    }

    private byte[] seal(String provider, long memberId, String token) {
        byte[] iv = new byte[IV];
        random.nextBytes(iv);
        byte[] body = run(Cipher.ENCRYPT_MODE, iv, provider, memberId, token.getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.allocate(IV + body.length).put(iv).put(body).array();
    }

    /** 키가 없거나 바뀌었거나 값이 손상됐으면 IllegalStateException. */
    public String open(String provider, long memberId, byte[] sealed) {
        if (sealed.length <= IV) {
            throw new IllegalStateException("로그인 토큰이 손상됐습니다.");
        }
        byte[] iv = Arrays.copyOf(sealed, IV);
        byte[] body = Arrays.copyOfRange(sealed, IV, sealed.length);
        return new String(run(Cipher.DECRYPT_MODE, iv, provider, memberId, body), StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, byte[] iv, String provider, long memberId, byte[] input) {
        if (key == null) {
            throw new IllegalStateException("LOGIN_TOKEN_KEY 가 없습니다.");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD((provider + ":" + memberId).getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("로그인 토큰을 다루지 못했습니다: " + e.getClass().getSimpleName());
        }
    }
}
