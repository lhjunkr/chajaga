package kr.hojun.policymatch.member;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 지금 요청한 사람의 회원 id 를 찾는다.
 *
 * 세션에는 (로그인 제공자, 회원번호)만 있으므로 요청마다 회원 테이블에서 id 를 찾는다(유니크 키 조회 1번).
 * 회원 행이 없으면 다른 기기에서 탈퇴한 것이므로 이 세션도 끊고 401 을 준다.
 * 탈퇴가 모든 기기의 세션을 지우므로(MemberSessions) 보통은 걸리지 않고, 탈퇴와 동시에 들어온 요청을 위한 안전장치다.
 *
 * 배경: docs/decisions.md D-031 · D-049
 */
@Component
public class CurrentMember {

    private final MemberStore members;

    public CurrentMember(MemberStore members) {
        this.members = members;
    }

    public long require(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof OAuth2AuthenticationToken token)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        Optional<Long> id = members.find(token.getAuthorizedClientRegistrationId(), token.getName());
        if (id.isEmpty()) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "회원 정보가 없습니다. 다시 로그인해 주세요.");
        }
        return id.get();
    }
}
