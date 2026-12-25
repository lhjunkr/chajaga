package kr.hojun.policymatch.member;

import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

import java.util.List;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

/** 한 회원의 로그인 세션 전부. 탈퇴할 때 다른 기기의 세션까지 지운다 (D-049). */
@Component
public class MemberSessions {

    private final FindByIndexNameSessionRepository<? extends Session> sessions;

    public MemberSessions(FindByIndexNameSessionRepository<? extends Session> sessions) {
        this.sessions = sessions;
    }

    /** @return 지운 세션 수 */
    public int deleteAll(String provider, String providerUserId) {
        // 세션 표의 열쇠는 회원번호뿐이라, 다른 회사의 같은 번호까지 찾아진다. 지울 것은 그 회사로 로그인한 세션만이다(D-085)
        List<String> ids = sessions.findByPrincipalName(providerUserId).entrySet().stream()
                .filter(e -> e.getValue().getAttribute(SPRING_SECURITY_CONTEXT_KEY) instanceof SecurityContext context
                        && context.getAuthentication() instanceof OAuth2AuthenticationToken login
                        && provider.equals(login.getAuthorizedClientRegistrationId())
                        && providerUserId.equals(login.getName()))
                .map(e -> e.getKey()).toList();
        ids.forEach(sessions::deleteById);
        return ids.size();
    }
}
