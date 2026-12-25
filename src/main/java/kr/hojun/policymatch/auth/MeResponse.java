package kr.hojun.policymatch.auth;

import java.util.List;
import org.springframework.security.web.csrf.CsrfToken;

/**
 * GET /api/v1/me 응답.
 *
 * 배경: docs/decisions.md D-031
 *
 * @param loginAvailable 켜진 로그인이 하나라도 있는지. 배포 직전에 열어 둔 화면이 읽는다
 * @param loginProviders 켜진 로그인 회사(kakao …). 화면이 이 순서로 버튼을 보인다
 * @param loggedIn       지금 로그인한 상태인지
 * @param provider       로그인했을 때만 있음: 로그인한 회사
 * @param csrfHeader     로그인했을 때만 있음: CSRF 토큰을 실을 헤더 이름(X-CSRF-TOKEN)
 * @param csrfToken      로그인했을 때만 있음: CSRF 토큰 값. 로그아웃 · 즐겨찾기 저장 요청에 헤더로 싣는다
 */
public record MeResponse(boolean loginAvailable, List<String> loginProviders, boolean loggedIn, String provider,
                         String csrfHeader, String csrfToken) {

    static MeResponse anonymous(List<String> providers) {
        return new MeResponse(!providers.isEmpty(), providers, false, null, null, null);
    }

    static MeResponse loggedIn(String provider, CsrfToken csrf) {
        return new MeResponse(true, List.of(), true, provider, csrf.getHeaderName(), csrf.getToken());
    }
}
