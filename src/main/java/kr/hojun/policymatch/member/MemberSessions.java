package kr.hojun.policymatch.member;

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
    public int deleteAll(String providerUserId) {
        var ids = sessions.findByPrincipalName(providerUserId).keySet();
        ids.forEach(sessions::deleteById);
        return ids.size();
    }
}
