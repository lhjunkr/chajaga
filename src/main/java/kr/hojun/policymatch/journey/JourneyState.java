package kr.hojun.policymatch.journey;

import java.util.Set;

/**
 * 여정의 상태와 허용 전이.
 *
 * <pre>
 * SELECTED → CHECKED → PREPARED → MOVED → SUBMITTED → APPROVED · REJECTED
 *                 └───(서류 없음)───↗
 * 제출 전에는 언제든 STOPPED, STOPPED 는 SELECTED 로 다시 시작
 * </pre>
 *
 *  - 자격 확인(CHECKED)은 건너뛸 수 없다. 서류를 떼기 전에 탈락 조건을 먼저 보게 하는 것이 이 서비스의 핵심이다.
 *  - 되돌리기는 두 가지만: 이동했다가 서류 보완(MOVED → PREPARED), 제출함을 잘못 누름(SUBMITTED → MOVED).
 *  - STOPPED 는 사용자가 직접 고를 때만 간다. AI 가 뽑은 제외 조건은 경고({@link Eligibility#WARNED})까지다.
 *
 * 배경: docs/decisions.md D-039 · D-047
 */
public enum JourneyState {

    SELECTED, CHECKED, PREPARED, MOVED, SUBMITTED, APPROVED, REJECTED, STOPPED;

    /** 여기서 갈 수 있는 상태. enum 상수는 서로를 생성자에서 가리킬 수 없어 switch 로 적는다. */
    public Set<JourneyState> next() {
        return switch (this) {
            case SELECTED -> Set.of(CHECKED, STOPPED);
            case CHECKED -> Set.of(PREPARED, MOVED, STOPPED);
            case PREPARED -> Set.of(MOVED, STOPPED);
            case MOVED -> Set.of(PREPARED, SUBMITTED, STOPPED);
            case SUBMITTED -> Set.of(MOVED, APPROVED, REJECTED);
            case STOPPED -> Set.of(SELECTED);
            case APPROVED, REJECTED -> Set.of();
        };
    }

    public boolean canMoveTo(JourneyState to) {
        return next().contains(to);
    }
}
