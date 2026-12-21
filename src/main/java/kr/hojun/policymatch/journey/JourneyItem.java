package kr.hojun.policymatch.journey;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 화면에 주는 여정 한 건.
 *
 * @param next      지금 상태에서 갈 수 있는 상태. 화면은 이 값으로 버튼을 켠다(규칙을 화면에 다시 적지 않게)
 * @param documents 준비한 서류 코드: 함께 쓰는 서류 + 이 여정의 작성 서식
 * @param localOnly 저장한 뒤 건강 관련으로 분류된 정책. 화면이 브라우저로 옮긴 뒤 DELETE 한다
 */
public record JourneyItem(long policyId, String title, LocalDate applyEndDate, JourneyState state, Set<JourneyState> next,
                          Eligibility eligibility, LocalDateTime submittedAt, LocalDateTime updatedAt,
                          List<String> documents, boolean localOnly) {
}
