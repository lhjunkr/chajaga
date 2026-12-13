package kr.hojun.policymatch.guide;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * 이중 추출 비교 (D-039 ②). 틀렸을 때 피해가 큰 1년 금액 · 제외 조건은 같은 정책을 두 번 뽑아 비교한다.
 *  - 1년 금액이 다르면 → 금액 미상(추천 순서의 금액 단계에서 뺌)
 *  - 제외 조건이 다르면 → '확인 필요'(AI 문구 대신 원문 보기를 권함)
 * 제외 조건이 '같다' = 한쪽의 모든 항목이 다른 쪽 어떤 항목과 같은 원문 부분(근거 위치가 짧은 쪽의 절반 이상 겹침)이고 반대도 그렇다.
 * 문장 표현이 달라도 같은 원문 문장을 가리키면 같은 조건으로 본다.
 *
 * 비용: 두 칸만 다시 뽑아도 요청은 한 번 더 → 12/12 추정 배치 1회 $4.32 ~ $6.27 의 최대 2배.
 * 밀리면 자르는 순서 1번(커리큘럼): 이중 추출 → 금액 칸만.
 * 기준 구현: scripts/guide-validate.py compare_double()
 */
public final class DoubleExtraction {

    private final GuideValidator validator;

    public DoubleExtraction(GuideValidator validator) {
        this.validator = validator;
    }

    public Result compare(JsonNode first, JsonNode second, Map<String, String> columns) {
        GuideValidation a = validator.validate(first, columns);
        GuideValidation b = validator.validate(second, columns);
        if (!a.formatOk() || !b.formatOk()) {
            return new Result(false, false);
        }
        boolean amount = Objects.equals(annual(first), annual(second));
        String hay = GuideEvidence.haystack(columns);
        List<BitSet> ra = regions(first.get("exclusion"), hay);
        List<BitSet> rb = regions(second.get("exclusion"), hay);
        boolean exclusion = covers(ra, rb) && covers(rb, ra);
        return new Result(amount, exclusion);
    }

    private static Object annual(JsonNode output) {
        JsonNode n = output.get("benefit").get("annual_krw");
        return n.isNull() ? null : n.bigIntegerValue();
    }

    private static List<BitSet> regions(JsonNode items, String hay) {
        List<BitSet> out = new ArrayList<>();
        for (JsonNode item : items.values()) {
            List<String> evidences = new ArrayList<>();
            item.get("evidence").values().forEach(e -> evidences.add(e.stringValue()));
            out.add(GuideEvidence.region(evidences, hay));
        }
        return out;
    }

    /** from 의 모든 항목이 to 의 어떤 항목과 같은 원문 부분인가. */
    private static boolean covers(List<BitSet> from, List<BitSet> to) {
        return from.stream().allMatch(x -> to.stream().anyMatch(y -> GuideEvidence.overlaps(x, y)));
    }

    /**
     * @param amountAgree    두 번의 1년 금액이 같음(둘 다 없음 포함). false 면 금액 미상
     * @param exclusionAgree 두 번의 제외 조건이 같은 원문 부분들. false 면 '확인 필요'
     */
    public record Result(boolean amountAgree, boolean exclusionAgree) {
    }
}
