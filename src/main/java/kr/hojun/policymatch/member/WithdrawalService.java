package kr.hojun.policymatch.member;

import kr.hojun.policymatch.alert.AlertSender;
import kr.hojun.policymatch.auth.LoginProvider;
import kr.hojun.policymatch.auth.LoginProviders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 회원 탈퇴. 탈퇴 즉시 회원 데이터를 파기한다.
 *
 * 순서가 중요하다: (1) DB 에서 회원 행(즐겨찾기 · 여정 · 서류 · 조건은 ON DELETE CASCADE 로 함께)과 모든 기기의 세션을 지운다
 * → (2) 로그인 회사의 연결 끊기(LoginProvider.disconnect).
 * (2)가 실패해도(회사의 장애 · 키 문제) (1)은 이미 끝났으므로 우리 쪽 데이터는 남지 않는다. 실패는 디스코드로 알린다.
 * 알림 · 로그에는 회원번호를 넣지 않는다. 탈퇴한 사람의 번호를 다른 곳(디스코드 · 30일 보관 로그)에 남기지 않기 위해서다.
 * 연결이 남은 경우 이용자는 그 회사의 계정 설정(카카오는 '연결된 서비스 관리')에서 직접 끊을 수 있다(개인정보 처리방침 5항).
 *
 * 배경: docs/decisions.md D-031 · D-049 · D-085
 */
@Service
public class WithdrawalService {

    private static final Logger log = LoggerFactory.getLogger(WithdrawalService.class);

    public record Result(int deletedMembers, boolean unlinked) {}

    private final MemberStore members;
    private final MemberSessions sessions;
    private final LoginProviders providers;
    private final AlertSender alert;

    public WithdrawalService(MemberStore members, MemberSessions sessions, LoginProviders providers, AlertSender alert) {
        this.members = members;
        this.sessions = sessions;
        this.providers = providers;
        this.alert = alert;
    }

    public Result withdraw(String provider, String providerUserId) {
        int deleted = members.find(provider, providerUserId).map(members::delete).orElse(0);
        int ended = sessions.deleteAll(provider, providerUserId);
        log.info("회원 탈퇴 — 회원 행 {}개 · 세션 {}개 삭제", deleted, ended);

        boolean unlinked = false;
        LoginProvider login = providers.find(provider).orElse(null);
        if (login != null) {
            try {
                unlinked = login.disconnect(providerUserId);
                if (!unlinked) {
                    log.warn("{} 연결 끊기에 필요한 설정이 없어 건너뜀 (카카오는 KAKAO_ADMIN_KEY)", login.label());
                }
            } catch (RuntimeException e) {
                log.warn("{} 연결 끊기 실패: {}", login.label(), e.getClass().getSimpleName());
                alert.send("[chajaga] 회원 탈퇴 중 " + login.label() + " 연결 끊기가 실패했습니다. 우리 DB 의 회원 데이터는 삭제됐습니다. "
                        + "같은 일이 반복되면 " + login.label() + " 키와 상태를 확인하세요.");
            }
        }
        return new Result(deleted, unlinked);
    }
}
