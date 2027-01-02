package kr.hojun.policymatch.admin;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 관리용 토큰(ADMIN_TOKEN). 스크립트 · curl 이 X-Admin-Token 헤더에 실어 보내면,
 * AdminTokenFilter 가 이 값과 맞춰 보고 그 요청 한 번에만 ADMIN 역할을 준다.
 *
 * 비교는 MessageDigest.isEqual 로 한다. String.equals 는 앞 글자부터 다르면 바로 끝나서
 * 응답 시간 차이로 토큰을 한 글자씩 알아내는 타이밍 공격의 단서가 될 수 있다.
 *
 * 운영에서 값이 예시 값(.env.example) 그대로면 설정하지 않은 것으로 본다. 예시 값은 공개 리포에 있어 누구나 안다.
 * 로컬에서는 README 의 실행 명령이 쓰므로 그대로 통한다. 운영인지는 HealthController 처럼 APP_VERSION 으로 가린다.
 *
 * 배경: docs/decisions.md D-020 · D-036 · D-092
 */
@Component
public class AdminToken {

    private static final Logger log = LoggerFactory.getLogger(AdminToken.class);

    /** .env.example 의 ADMIN_TOKEN */
    private static final String EXAMPLE = "change-me";

    private final byte[] token;

    public AdminToken(@Value("${admin.token:}") String token, @Value("${APP_VERSION:local}") String version) {
        boolean exampleInProduction = EXAMPLE.equals(token) && !"local".equals(version);
        if (exampleInProduction) {
            log.error("ADMIN_TOKEN 이 예시 값 그대로라 X-Admin-Token 으로는 관리 API 를 열 수 없습니다(503). 서버 .env 의 값을 바꾸고 앱을 다시 띄우세요.");
        }
        this.token = token == null || exampleInProduction ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
    }

    /** 쓸 수 있는 토큰이 있는지. 비어 있거나 운영에서 예시 값 그대로면 헤더로는 아무도 관리자가 될 수 없다(필터가 503). */
    public boolean configured() {
        return token.length > 0;
    }

    /** 헤더 값이 설정된 토큰과 같은지. 서버에 토큰이 없거나 헤더가 없으면 false. */
    public boolean matches(String given) {
        if (token.length == 0 || given == null) {
            return false;
        }
        return MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8));
    }
}
