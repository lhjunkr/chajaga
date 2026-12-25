package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.session.web.http.DefaultCookieSerializer;

/** 로그인 유지 시간 설정 검증. 실제 유지 · 쿠키는 SessionStoreTest · LoginMemberTest 가 본다. (D-084) */
class LoginKeeperTest {

    @Test
    void 유지_시간이_없거나_브라우저_한도를_넘으면_앱이_뜨지_않는다() {
        DefaultCookieSerializer cookies = new DefaultCookieSerializer();
        assertDoesNotThrow(() -> new LoginKeeper(cookies, 30, 720));
        assertThrows(IllegalStateException.class, () -> new LoginKeeper(cookies, 0, 720));
        assertThrows(IllegalStateException.class, () -> new LoginKeeper(cookies, 401, 720));
        assertThrows(IllegalStateException.class, () -> new LoginKeeper(cookies, 30, 0));
    }
}
