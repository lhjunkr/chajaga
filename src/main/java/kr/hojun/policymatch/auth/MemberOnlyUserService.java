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
 * 로그인 회사의 사용자 정보에서 회원번호 하나만 남긴다.
 *
 * 회사는 이름 · 이메일 · 프로필 사진 같은 값도 함께 보낼 수 있다. 콘솔에서 받지 않게 두었어도 나중에 누군가 켤 수 있으므로
 * 서버에 남지 않도록 코드에서 한 번 더 버린다.
 * 기본 구현(DefaultOAuth2UserService)은 응답 전체를 사용자 속성과 권한(OAuth2UserAuthority)에 복사해 두므로 둘 다 새로 만든다.
 *
 * 권한: 모두 ROLE_USER. 카카오로 로그인했고 회원번호가 관리자 목록(AdminMembers)에 있으면 ROLE_ADMIN 도 준다(D-036).
 * 권한은 로그인할 때 한 번 정해 세션에 두고, 세션은 앱을 다시 띄워도 남는다. 그래서 목록에서 뺀 사람의 예전 세션이
 * 관리자로 남지 않도록 관리 경로는 요청마다 목록을 다시 확인한다(SecurityConfig).
 *
 * 배경: docs/decisions.md D-031 · D-036 · D-049 · D-085
 */
public class MemberOnlyUserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    /** 세션 속 회원번호의 속성 이름. 어느 회사든 같다. */
    static final String MEMBER_NO = "id";

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate;
    private final LoginProviders providers;
    private final AdminMembers admins;

    public MemberOnlyUserService(LoginProviders providers, AdminMembers admins) {
        this(new DefaultOAuth2UserService(), providers, admins);
    }

    /** 테스트용: 회사를 호출하는 부분을 가짜로 바꿔 넣는다. */
    MemberOnlyUserService(OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate, LoginProviders providers, AdminMembers admins) {
        this.delegate = delegate;
        this.providers = providers;
        this.admins = admins;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        LoginProvider provider = providers.require(request.getClientRegistration().getRegistrationId());
        Map<String, Object> userInfo;
        try {
            userInfo = delegate.loadUser(request).getAttributes();
        } catch (IllegalArgumentException e) {
            userInfo = Map.of();   // 기본 구현은 회원번호 자리가 비어 있으면 이 예외를 던진다. 500 대신 로그인 실패로 끝낸다
        }
        String memberNo = memberNo(provider, userInfo);
        return new DefaultOAuth2User(roles(provider, memberNo, admins), Map.<String, Object>of(MEMBER_NO, memberNo), MEMBER_NO);
    }

    static String memberNo(LoginProvider provider, Map<String, Object> userInfo) {
        String memberNo = provider.memberNo(userInfo);
        if (memberNo.isEmpty()) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response",
                    provider.label() + " 사용자 정보에 회원번호가 없습니다.", null));
        }
        return memberNo;
    }

    static List<SimpleGrantedAuthority> roles(LoginProvider provider, String memberNo, AdminMembers admins) {
        return admins.contains(provider.id(), memberNo)
                ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"))
                : List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }
}
