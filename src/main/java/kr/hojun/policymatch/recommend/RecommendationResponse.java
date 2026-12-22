package kr.hojun.policymatch.recommend;

import java.time.LocalDate;
import java.util.List;

/**
 * 추천 응답.
 *
 * @param candidates 순서를 매긴 후보 수(소득 미충족 · 신청 대상이 다른 정책은 뺀 수)
 * @param excluded   신청 대상이 달라 뺀 정책. 카드가 준비되기 전(기존 방식)이면 null
 */
public record RecommendationResponse(int candidates, List<Item> items, Excluded excluded) {

    /**
     * @param certain      직접 확인할 것이 없는가
     * @param checks       직접 확인할 것: INCOME · QUALIFICATION · AGE · PERIOD
     * @param deadlineSoon 마감이 7일 이내인가
     * @param annualKrw    검증된 1년 금액(원). 미상이거나 금액 스위치가 꺼져 있으면 null
     * @param card         한 줄 요약 · 받는 것 · 대상. 카드가 준비되기 전(기존 방식)이면 null
     * @param relations    이 정책과 함께 받을 때 주의할 후보 정책
     */
    public record Item(int rank, long policyId, String title, String source, String org,
                       boolean certain, List<String> checks,
                       LocalDate applyStartDate, LocalDate applyEndDate, boolean deadlineSoon,
                       Long annualKrw, ApplyRoute route, List<Related> relations, CardView card) {
    }

    /** @param type EXCLUSIVE 중복 불가 · DEDUCT 금액 차감 · REQUIRES 이 정책보다 먼저 받아야 함 */
    public record Related(String type, long policyId, String title) {
    }
}
