package kr.hojun.policymatch.recommend;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.match.IncomeStatus;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.match.PolicyMatchRepository;

/**
 * 추천 후보 한 건: 매칭 결과 + 순서 규칙에 필요한 값.
 *
 * @param modes     화면에 쓸 수 있는 신청 방식(검증 통과 · 스위치 켜짐). 비어 있으면 방법 미상
 * @param annualKrw 화면에 쓸 수 있는 1년 금액. 금액 스위치가 꺼져 있으면 항상 null 이라 금액 단계가 저절로 비활성이 된다
 * @param hasMethod 신청 방법 원문이 있는가
 */
record Candidate(MatchedPolicy policy, String org, Set<ApplyMode> modes, Long annualKrw, boolean hasMethod) {

    /** 자격에서 사용자가 직접 확인할 것. 하나도 없으면 가장 확실한 단계다. */
    enum Check { INCOME, QUALIFICATION, AGE, PERIOD }

    List<Check> checks() {
        List<Check> checks = new ArrayList<>();
        if (policy.incomeStatus() == IncomeStatus.UNKNOWN) {
            checks.add(Check.INCOME);
        }
        if (policy.needsCheck()) {
            checks.add(Check.QUALIFICATION);
        }
        if (!PolicyMatchRepository.AGE_SOURCES.contains(policy.source())) {
            checks.add(Check.AGE);          // 나이 칸이 없는 출처의 빈 값은 '제한 없음'이 아니라 '모름'
        }
        if (policy.periodNeedsCheck()) {
            checks.add(Check.PERIOD);
        }
        return checks;
    }

    boolean certain() {
        return checks().isEmpty();
    }

    boolean noRoute() {
        return ApplyRoute.noRoute(modes, policy.applyUrl(), hasMethod);
    }

    LocalDate deadline() {
        return policy.applyEndDate();
    }
}
