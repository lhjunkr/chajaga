package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * 이중 추출 비교 (D-039 ②, 12/13). 12/14 배치에서 1년 금액 · 제외 조건을 두 번 뽑아 다르면 금액 미상 · '확인 필요'.
 */
class DoubleExtractionTest {

    private final GuideValidatorTest helper = new GuideValidatorTest();
    private final DoubleExtraction comparer = new DoubleExtraction(new GuideValidator());

    private ObjectNode withAmountAndExclusion(Long annual, String... exclusionEvidence) {
        ObjectNode out = helper.emptyOutput();
        ObjectNode b = out.putObject("benefit");
        b.putArray("evidence").add("월 20만원, 최대 12개월 지원");
        b.putArray("types").add("CASH");
        b.put("summary", "월 20만원을 받아요");
        b.put("calc", "");
        if (annual == null) {
            b.putNull("annual_krw");
        } else {
            b.put("annual_krw", annual);
        }
        var ex = out.putArray("exclusion");
        for (String e : exclusionEvidence) {
            ex.add(helper.item(e, "해당하면 대상이 아니에요"));
        }
        return out;
    }

    @Test
    void 같은_결과면_둘_다_일치() {
        ObjectNode a = withAmountAndExclusion(2_400_000L, "소득 기준 중위소득 60% 이하");
        DoubleExtraction.Result r = comparer.compare(a, a.deepCopy(), GuideValidatorTest.raw());
        assertTrue(r.amountAgree());
        assertTrue(r.exclusionAgree());
    }

    @Test
    void 금액이_다르면_금액_불일치() {
        DoubleExtraction.Result r = comparer.compare(withAmountAndExclusion(2_400_000L), withAmountAndExclusion(200_000L),
                GuideValidatorTest.raw());
        assertFalse(r.amountAgree());
        assertTrue(r.exclusionAgree());     // 둘 다 제외 조건 없음 = 같음
    }

    @Test
    void 금액이_둘_다_없으면_일치() {
        assertTrue(comparer.compare(withAmountAndExclusion(null), withAmountAndExclusion(null), GuideValidatorTest.raw()).amountAgree());
    }

    @Test
    void 제외_조건은_문장이_달라도_같은_원문_부분이면_일치() {
        // 근거를 조금 다르게 잘라도(칸 이름이 붙어도) 같은 원문 문장을 가리키면 같은 조건
        ObjectNode a = withAmountAndExclusion(null, "소득 기준 중위소득 60% 이하");
        ObjectNode b = withAmountAndExclusion(null, "[추가 자격]\n중위소득 60% 이하");
        assertTrue(comparer.compare(a, b, GuideValidatorTest.raw()).exclusionAgree());
    }

    @Test
    void 제외_조건을_한쪽만_찾으면_불일치() {
        ObjectNode a = withAmountAndExclusion(null, "소득 기준 중위소득 60% 이하", "대행 기관을 통한 접수 불가");
        ObjectNode b = withAmountAndExclusion(null, "소득 기준 중위소득 60% 이하");
        assertFalse(comparer.compare(a, b, GuideValidatorTest.raw()).exclusionAgree());
        assertFalse(comparer.compare(b, a, GuideValidatorTest.raw()).exclusionAgree());
    }

    @Test
    void 한쪽이_형식_실패면_둘_다_불일치() {
        ObjectNode a = withAmountAndExclusion(2_400_000L);
        ObjectNode broken = a.deepCopy();
        broken.remove("conflict_hint");
        DoubleExtraction.Result r = comparer.compare(a, broken, GuideValidatorTest.raw());
        assertFalse(r.amountAgree());
        assertFalse(r.exclusionAgree());
    }
}
