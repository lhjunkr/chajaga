package kr.hojun.policymatch.auth;

import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.admin.AdminMembers;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

/**
 * 카카오 사용자 정보 응답에서 회원번호(id) 하나만 남긴다.
 *
 * 카카오는 동의항목이 켜져 있으면 닉네임 · 프로필 사진 같은 값도 함께 보낸다. 콘솔에서 모두 '사용 안 함'으로 두었지만,
 * 나중에 누군가 콘솔에서 켜더라도 서버에 남지 않도록 코드에서 한 번 더 버린다.
 * 기본 구현(DefaultOAuth2UserService)은 응답 전체를 사용자 속성과 권한(OAuth2UserAuthority)에 복사해 두므로 둘 다 새로 만든다.
 *
 * 권한: 모두 ROLE_USER. 회원번호가 관리자 목록(AdminMembers)에 있으면 ROLE_ADMIN 도 준다(D-036).
 * 권한은 로그인할 때 한 번 정해 세션에 두고, 세션은 앱을 다시 띄워도 남는다. 그래서 목록에서 뺀 사람의 예전 세션이
 * 관리자로 남지 않도록 관리 경로는 요청마다 목록을 다시 확인한다(SecurityConfig).
 *
 * 배경: docs/decisions.md D-031 · D-036 · D-049
 */
public class KakaoOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    /** 카카오 회원번호의 속성 이름. 회원번호는 카카오가 앱마다 다르게 발급하는 사용자 번호다. */
    public static final String MEMBER_NO = "id";

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate;
    private final AdminMembers admins;

    public KakaoOAuth2UserService(AdminMembers admins) {
        this(new DefaultOAuth2UserService(), admins);
    }

    /** 테스트용: 카카오를 호출하는 부분을 가짜로 바꿔 넣는다. 관리자는 없다. */
    KakaoOAuth2UserService(OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate) {
        this(delegate, AdminMembers.none());
    }

    /** 테스트용: 카카오를 호출하는 부분을 가짜로 바꾸고 관리자 목록을 정한다. */
    KakaoOAuth2UserService(OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate, AdminMembers admins) {
        this.delegate = delegate;
        this.admins = admins;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        return onlyMemberNo(delegate.loadUser(request), admins);
    }

    static OAuth2User onlyMemberNo(OAuth2User kakaoUser, AdminMembers admins) {
        Object raw = kakaoUser.getAttributes().get(MEMBER_NO);
        String memberNo = raw == null ? "" : String.valueOf(raw);
        if (!memberNo.matches("[1-9][0-9]{0,18}")) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response",
                    "카카오 사용자 정보에 회원번호가 없습니다.", null));
        }
        List<SimpleGrantedAuthority> roles = admins.contains(memberNo)
                ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"))
                : List.of(new SimpleGrantedAuthority("ROLE_USER"));
        return new DefaultOAuth2User(roles, Map.<String, Object>of(MEMBER_NO, memberNo), MEMBER_NO);
    }
}
