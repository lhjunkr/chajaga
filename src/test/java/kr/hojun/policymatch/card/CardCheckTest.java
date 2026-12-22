package kr.hojun.policymatch.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.hojun.policymatch.region.SidoNames;
import kr.hojun.policymatch.region.SidoProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** AI 가 낸 카드를 원문과 맞춰 보는 규칙 (D-054). */
class CardCheckTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final SidoNames SIDO = new SidoNames(new SidoProperties(List.of(
            new SidoProperties.Region("11", List.of("서울", "서울특별시")),
            new SidoProperties.Region("12", List.of("전남광주", "전라남도"))), List.of("전국")));

    static CardCheck.Result check(String source, Map<String, Object> change) {
        return check("youth", source, change);
    }

    static CardCheck.Result check(String origin, String source, Map<String, Object> change) {
        Map<String, Object> out = new LinkedHashMap<>(Map.of("summary", "청년에게 월세를 지원해요", "kinds", List.of("COST"),
                "amount", "", "period", "", "targetEvidence", "", "targets", List.of("ANYONE"), "targetText", "",
                "residence", "NONE", "residencePlace", ""));
        out.putAll(change);
        CardTargetPolicy p = new CardTargetPolicy(1, origin, Map.of("title", "시험 정책"));
        return CardCheck.check(p, JSON.readTree(JSON.writeValueAsString(out)), source, SIDO);
    }

    @Test
    void 금액과_기간은_원문에_같은_숫자가_있을_때만_남긴다() {
        CardCheck.Result r = check("월세를 월 최대 200,000원까지 12개월 지원", Map.of("amount", "월 최대 200,000원", "period", "24개월"));
        assertEquals("월 최대 200,000원", r.card().orElseThrow().amount());
        assertNull(r.card().orElseThrow().period());
        assertEquals(List.of("PERIOD_NUMBER"), r.dropped());
    }

    @Test
    void 숫자는_단위까지_같고_더_큰_수의_일부가_아니어야_한다() {
        assertTrue(CardCheck.numbersIn("월 20만원", "매월 20 만원 지급"));
        assertFalse(CardCheck.numbersIn("20만원", "총 120만원"), "120만 의 뒷부분은 20만 이 아니다");
        assertFalse(CardCheck.numbersIn("20만원", "모집 20명"), "단위가 다르다");
        assertTrue(CardCheck.numbersIn("연 1.5%", "금리 1.5% 적용"));
    }

    @Test
    void 요약의_숫자가_원문과_다르면_요약만_버린다() {
        CardCheck.Result r = check("월 20만원 지원", Map.of("summary", "월세를 월 30만원 지원해요"));
        assertNull(r.card().orElseThrow().summary());
        assertEquals(List.of("SUMMARY_NUMBER"), r.dropped());
    }

    @Test
    void 특정_대상은_근거가_원문에_있고_그_대상의_낱말이_있어야_확인된다() {
        Map<String, Object> care = Map.of("targets", List.of("CARE_LEAVER"), "targetEvidence", "보호종료 5년 이내인 자립준비청년");
        PolicyCard ok = check("○ 지원대상: 보호종료 5년 이내인 자립준비청년", care).card().orElseThrow();
        assertTrue(ok.targetChecked() && ok.specialOnly());

        PolicyCard noEvidence = check("○ 지원대상: 청년", care).card().orElseThrow();
        assertFalse(noEvidence.targetChecked());
        assertFalse(noEvidence.specialOnly(), "근거가 없으면 거르지 않는다");

        PolicyCard wrongWord = check("취업을 준비하는 청년", Map.of("targets", List.of("DISABLED"), "targetEvidence", "취업을 준비하는 청년"))
                .card().orElseThrow();
        assertFalse(wrongWord.targetChecked(), "근거에 장애인이라는 말이 없다");
    }

    @Test
    void 누구나가_섞여_있으면_누구나로_본다() {
        PolicyCard c = check("장애인 우대", Map.of("targets", List.of("DISABLED", "ANYONE"))).card().orElseThrow();
        assertEquals(Set.of(CardTarget.ANYONE), c.targets());
    }

    @Test
    void 졸업자처럼_넓은_말은_그_밖의_특정_대상으로_거르지_않는다() {
        String src = "대상: IT계열 졸업(예정)자 · 전세사기피해자";
        assertFalse(check(src, Map.of("targets", List.of("OTHER_SPECIAL"), "targetText", "IT계열 졸업(예정)자", "targetEvidence",
                "IT계열 졸업(예정)자")).card().orElseThrow().specialOnly());
        assertTrue(check(src, Map.of("targets", List.of("OTHER_SPECIAL"), "targetText", "전세사기피해자", "targetEvidence",
                "전세사기피해자")).card().orElseThrow().specialOnly());
    }

    @Test
    void 기관만_신청한다는_판단은_대상_글이_사람이면_믿지_않는다() {
        assertTrue(check("대학 공모", Map.of("targets", List.of("ORGANIZATION"), "targetText", "대학")).card().orElseThrow().specialOnly());
        assertFalse(check("기업 및 청년", Map.of("targets", List.of("ORGANIZATION"), "targetText", "기업 및 청년")).card().orElseThrow()
                .specialOnly());
        assertFalse(check("청년희망학교 강사 모집", Map.of("targets", List.of("ORGANIZATION"), "targetEvidence", "청년희망학교 강사 모집"))
                .card().orElseThrow().specialOnly());
    }

    @Test
    void 사는_지역은_이름이_원문에_있을_때만_쓰고_온통청년만_본다() {
        Map<String, Object> gwangyang = Map.of("residence", "전남광주", "residencePlace", "광양시");
        assertEquals("12", check("(광양시) 청년 지원", gwangyang).card().orElseThrow().residence());
        assertNull(check("청년 지원", gwangyang).card().orElseThrow().residence());
        assertNull(check("alio", "근무지: 광양시", gwangyang).card().orElseThrow().residence(), "채용 공고의 근무지는 사는 곳 조건이 아니다");
    }

    @Test
    void 그_지역_밖에_사는_사람을_부르는_사업은_주민_전용으로_보지_않는다() {
        assertNull(check("(광양시) 광양시 외 타지역 거주 청년", Map.of("residence", "전남광주", "residencePlace", "광양시",
                "targetText", "광양시 외 타지역 거주 청년")).card().orElseThrow().residence());
    }

    @Test
    void 청년도_신청하는_사업은_기관_전용이_아니다() {
        assertFalse(check("청년 및 기업", Map.of("targets", List.of("ORGANIZATION"), "targetText", "만 15세~34세 청년 및 기업"))
                .card().orElseThrow().specialOnly());
    }
}
