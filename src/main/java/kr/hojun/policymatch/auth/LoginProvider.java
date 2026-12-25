package kr.hojun.policymatch.auth;

import java.util.Map;
import org.springframework.security.oauth2.client.registration.ClientRegistration;

/**
 * 로그인 회사 하나. 회사마다 다른 것(주소 · 키 · 회원번호의 모양 · 연결 끊기)만 여기에 적고, 나머지는 모든 회사가 함께 쓴다.
 * 구현을 빈으로 만들면 LoginProviders 가 모은다. 화면에 보이는 순서는 {@code @Order}.
 *
 * 배경: docs/decisions.md D-085 · D-086 · D-090
 */
public interface LoginProvider {

    /** member.provider 와 콜백 주소(/login/oauth2/code/{id})에 쓰는 이름. 회원을 구분하는 값이라 한 번 정하면 바꾸지 않는다. */
    String id();

    /** 기록 · 알림에 쓰는 우리말 이름. */
    String label();

    /** 키가 모두 있는지. 잘못됐으면 무엇이 잘못됐는지(설정 이름만). */
    LoginSetup setup();

    /** 키가 모두 있어 그 회사를 부를 수 있는지. 버튼을 보일지는 LoginProviders 가 정한다(LOGIN_OFF). */
    default boolean enabled() {
        return setup().on();
    }

    ClientRegistration registration();

    /** 회사가 준 사용자 정보에서 회원번호 하나만 꺼낸다. 없거나 그 회사의 모양이 아니면 빈 문자열이고, 로그인은 실패한다. */
    String memberNo(Map<String, Object> userInfo);

    /**
     * 탈퇴한 회원과 우리 앱의 연결을 그 회사에서 끊는다. 우리 쪽 정보를 지운 다음에 부른다.
     *
     * @param token keepsToken 인 회사의 갱신 토큰. 맡겨 둔 것이 없으면 null
     * @return 끊었으면 true, 설정이나 토큰이 없어 부르지 못했으면 false. 회사가 거절하거나 응답이 없으면 예외
     */
    boolean disconnect(String memberNo, String token);

    /** 연결을 끊는 데 이용자의 토큰이 필요한 회사인지. true 면 로그인할 때 갱신 토큰을 암호화해 맡긴다(LoginTokenVault). */
    default boolean keepsToken() {
        return false;
    }

    /** 로그인을 시작할 때 범위(scope)를 보내면 안 되는 회사인지. 이유는 AppleLogin 에 있다. */
    default boolean asksNoScope() {
        return false;
    }
}
