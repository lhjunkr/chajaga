package kr.hojun.policymatch.auth;

import org.springframework.stereotype.Component;

/**
 * 로그인 회사의 주소. 운영에서는 코드에 적힌 공식 주소를 그대로 쓴다.
 *
 * 테스트는 이 빈을 바꿔 끼워 가짜 로그인 서버(src/test 의 FakeLoginServer)로 보낸다.
 * 주소를 바꾸는 설정값(환경변수)은 일부러 두지 않는다. 있으면 운영에서 로그인과 비밀 키를 다른 서버로 보낼 수 있게 된다.
 *
 * 배경: docs/decisions.md D-085
 */
@Component
public class LoginAddresses {

    public String of(String official) {
        return official;
    }
}
