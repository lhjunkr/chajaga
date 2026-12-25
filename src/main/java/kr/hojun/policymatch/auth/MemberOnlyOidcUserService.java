package kr.hojun.policymatch.auth;

import java.util.Map;
import kr.hojun.policymatch.admin.AdminMembers;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * OpenID Connect 로 로그인하는 회사(네이버 · 구글 · 애플)의 id_token 에서 회원번호 하나만 남긴다. MemberOnlyUserService 와 같은 일이다.
 *
 * 여기 오기 전에 스프링이 id_token 의 서명 · 만든 곳(iss) · 받는 앱(aud) · 만료 · nonce 를 확인한다.
 * 기본 구현은 id_token 원문을 사용자 정보에 넣어 세션까지 가져가므로, 회원번호만 든 것으로 새로 만든다.
 *
 * 배경: docs/decisions.md D-086
 */
public class MemberOnlyOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final LoginProviders providers;
    private final AdminMembers admins;

    public MemberOnlyOidcUserService(LoginProviders providers, AdminMembers admins) {
        this.providers = providers;
        this.admins = admins;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) throws OAuth2AuthenticationException {
        LoginProvider provider = providers.require(request.getClientRegistration().getRegistrationId());
        OidcIdToken from = request.getIdToken();
        String memberNo = MemberOnlyUserService.memberNo(provider, from.getClaims());
        OidcIdToken onlyMemberNo = new OidcIdToken("removed", from.getIssuedAt(), from.getExpiresAt(), Map.of("sub", memberNo));
        return new DefaultOidcUser(MemberOnlyUserService.roles(provider, memberNo, admins), onlyMemberNo);
    }
}
