package kr.hojun.policymatch.question;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import kr.hojun.policymatch.question.PolicyQuestions.Outcome;
import kr.hojun.policymatch.question.PolicyQuestions.Question;
import kr.hojun.policymatch.question.QuestionCheck.Drafts;
import kr.hojun.policymatch.region.SidoNames;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.ObjectMapper;

/** AI 가 만든 질문을 원문과 맞춰 보는 규칙: 틀린 질문은 버리고, 버리거나 빠뜨린 조건은 원문 그대로 남기는가 (D-055). */
@SpringBootTest
class QuestionCheckTest {

    static final String INCOME = "재산 4억 이하(15~34세 청년은 재산 5억원 이하)";

    @Autowired SidoNames sido;
    @Autowired ObjectMapper json;

    QuestionPolicy policy(String qualification) {
        return new QuestionPolicy(1, "시험 정책", "기관", null, null, qualification, null, null, null, 15, 69, Set.of("11"));
    }

    QuestionCheck check(QuestionPolicy p) {
        return new QuestionCheck(p, QuestionInput.of(p), sido);
    }

    static String q(String question, String good, String otherwise, int n, String quote, String more) {
        return "{\"question\":\"" + question + "\",\"good\":\"" + good + "\",\"otherwise\":\"" + otherwise + "\",\"parts\":[{\"n\":" + n
                + ",\"quote\":\"" + quote + "\"}],\"anyOf\":false" + more + "}";
    }

    static String out(String types, String questions, String skip) {
        return "{\"types\":" + types + ",\"questions\":[" + questions + "],\"skip\":" + skip + "}";
    }

    Drafts read(QuestionPolicy p, String out) {
        return check(p).read(json.readTree(out));
    }

    @Test
    void 못_받는_조건은_아니요가_맞는_답이고_모르겠어요는_물어보기다() {
        QuestionPolicy p = policy("ㅇ 실업급여 수급 중인 자 제외");
        PolicyQuestions r = check(p).finish(read(p, out("[]", q("지금 실업급여를 받고 있나요?", "NO", "HARD", 1, "실업급여 수급 중인 자 제외", ""), "[]")));
        Question x = r.questions().get(0);
        assertEquals(List.of(Outcome.HARD, Outcome.OK, Outcome.ASK), List.of(x.yes(), x.no(), x.unknown()));
        assertTrue(r.direct().isEmpty());
    }

    @Test
    void 원문에_예외가_있으면_신청하기_어려움이_아니라_물어보기다() {
        QuestionPolicy p = policy("현재 취업 중인 자 제외 (단, 불완전 취업자는 예외)");
        PolicyQuestions r = check(p).finish(read(p, out("[]", q("지금 취업 중인가요?", "NO", "HARD", 1, "현재 취업 중인 자 제외", ""), "[]")));
        assertEquals(Outcome.ASK, r.questions().get(0).yes());
    }

    @Test
    void 숫자나_이상_이하가_원문과_다르면_버리고_원문을_직접_확인하게_한다() {
        QuestionPolicy p = policy("가구 중위소득 60% 이하");
        for (String wrong : List.of("가구 소득이 중위소득 50% 이하인가요?", "가구 소득이 중위소득 60% 미만인가요?")) {
            Drafts d = read(p, out("[]", q(wrong, "YES", "HARD", 1, "가구 중위소득 60% 이하", ""), "[]"));
            assertTrue(d.kept().isEmpty(), wrong);
            assertEquals("가구 중위소득 60% 이하", check(p).finish(d).direct().get(0).sentence());
        }
    }

    @Test
    void 근거가_원문에_없으면_버린다() {
        QuestionPolicy p = policy("무주택 세대주");
        assertEquals("QUOTE", read(p, out("[]", q("집이 있나요?", "NO", "HARD", 1, "무주택 세대원", ""), "[]")).rejected().get(0).reason());
    }

    @Test
    void 한_문장의_일부만_질문이_되면_그_문장을_남긴다() {
        QuestionPolicy p = policy("무주택 세대주이면서 재산 3억원 이하인 청년");
        PolicyQuestions r = check(p).finish(read(p, out("[]", q("본인 이름의 집이 있나요?", "NO", "HARD", 1, "무주택", ""), "[]")));
        assertEquals("PARTLY", r.direct().get(0).reason());
    }

    @Test
    void 조건이_아니라고_한_문장도_조건_낱말이_있으면_남긴다() {
        QuestionPolicy p = policy("□ 지원대상\n재학생은 신청할 수 없음\n소득 기준 없음");
        PolicyQuestions r = check(p).finish(read(p, out("[]", "", "[1,2,3]")));
        assertEquals(List.of("재학생은 신청할 수 없음"), r.direct().stream().map(PolicyQuestions.Direct::sentence).toList());
    }

    @Test
    void 이미_확인한_나이와_시도만_적힌_문장은_남기지_않는다() {
        QuestionPolicy p = policy("서울에 거주하는 만 15세~69세\n서울 강남구에 거주하는 사람");
        PolicyQuestions r = check(p).finish(read(p, out("[]", "", "[]")));
        assertEquals(List.of("서울 강남구에 거주하는 사람"), r.direct().stream().map(PolicyQuestions.Direct::sentence).toList());
    }

    @Test
    void 나이마다_다른_기준은_적용_나이가_원문에_있을_때만_남긴다() {
        QuestionPolicy p = policy(INCOME);
        String young = q("가구 재산이 5억원 이하인가요?", "YES", "HARD", 1, "15~34세 청년은 재산 5억원 이하", ",\"ageMin\":15,\"ageMax\":34");
        String old = q("가구 재산이 4억 이하인가요?", "YES", "HARD", 1, "재산 4억 이하", ",\"ageMin\":35,\"ageMax\":69");
        PolicyQuestions r = check(p).finish(read(p, out("[]", young + "," + old, "[]")));
        assertEquals(2, r.questions().size());
        assertEquals(34, r.questions().get(0).maxAge());
        assertEquals(35, r.questions().get(1).minAge());
        assertEquals(null, r.questions().get(1).maxAge(), "정책 나이와 같은 끝은 제한이 아니다");
        assertTrue(r.direct().isEmpty());

        assertEquals("AGE", read(p, out("[]", old.replace("35", "45"), "[]")).rejected().get(0).reason());
    }

    @Test
    void 검사관의_판단이_다르면_버리고_걸리던_유형을_적어_둔다() {
        QuestionPolicy p = policy("Ⅰ유형 : 재산 4억 이하\nⅡ유형 : 재학생 제외");
        Drafts d = read(p, out("[\"Ⅰ유형\",\"Ⅱ유형\"]", q("재산이 4억 이하인가요?", "YES", "HARD", 1, "재산 4억 이하", ",\"types\":[\"Ⅰ유형\"]")
                + "," + q("지금 학교에 다니나요?", "YES", "HARD", 2, "재학생 제외", ",\"types\":[\"Ⅱ유형\"]"), "[]"));
        Drafts v = check(p).verify(d, json.readTree("{\"results\":[{\"q\":1,\"satisfies\":\"YES\",\"same\":true},{\"q\":2,\"satisfies\":\"NO\",\"same\":true}]}"));
        PolicyQuestions r = check(p).finish(v);
        assertEquals(1, r.questions().size());
        assertEquals(List.of("Ⅱ유형"), r.direct().get(0).types());
    }

    @Test
    void 하나만_해당하면_되는_조건은_보기를_원문_그대로_둔다() {
        QuestionPolicy p = policy("① 정신건강복지센터에서 인정하는 자\n② 자립준비청년");
        PolicyQuestions r = check(p).finish(read(p, out("[]", """
                {"question":"아래 중 하나에 해당하나요?","good":"YES","otherwise":"HARD","anyOf":true,
                 "parts":[{"n":1,"quote":"정신건강복지센터에서 인정하는 자"},{"n":2,"quote":"자립준비청년"}]}""", "[]")));
        assertEquals(List.of("정신건강복지센터에서 인정하는 자", "자립준비청년"), r.questions().get(0).choices());
        assertTrue(r.direct().isEmpty());
        assertFalse(r.questions().get(0).yes() == Outcome.HARD);
    }

    @Test
    void 뭉뚱그리거나_부정으로_묻거나_보기_없이_묻는_질문은_버린다() {
        QuestionPolicy p = policy("전용면적 85㎡ 이하 주택, 취업 이력이 없는 자");
        assertEquals("VAGUE", reason(p, q("전용면적 요건(85㎡ 이하 등)을 충족하나요?", "YES", "HARD", 1, "전용면적 85㎡ 이하 주택", "")));
        assertEquals("VAGUE", reason(p, q("이 조건으로 지원할 수 있나요?", "YES", "HARD", 1, "전용면적 85㎡ 이하 주택", "")));
        assertEquals("NEGATIVE", reason(p, q("취업 이력이 없나요?", "YES", "HARD", 1, "취업 이력이 없는 자", "")));
        assertEquals("CHOICES", reason(p, q("다음 중 하나에 해당하나요?", "YES", "HARD", 1, "취업 이력이 없는 자", "")));
    }

    @Test
    void 원문에_없는_부부_합산을_보태면_버린다() {
        QuestionPolicy p = policy("연소득 5000만원 이하");
        assertEquals("WHOSE", reason(p, q("부부 합산 연소득이 5000만원 이하인가요?", "YES", "HARD", 1, "연소득 5000만원 이하", "")));
    }

    @Test
    void 나이만_묻는_질문은_모두에게_묻는다() {
        QuestionPolicy p = policy("만 45세 이하의 예비창업자");
        Drafts d = read(p, out("[]", q("만 45세 이하인가요?", "YES", "HARD", 1, "만 45세 이하", ",\"ageMax\":45"), "[]"));
        assertEquals(null, d.kept().get(0).maxAge(), "46세에게 묻지 않으면 신청할 수 있다고 잘못 알린다");
    }

    @Test
    void 나이에_다른_조건이_붙은_단서는_나이로_나누지_못한다() {
        QuestionPolicy p = policy("전용면적 85㎡ 이하 주택\n(단, 만25세 미만 단독세대주인 경우 60㎡ 이하 주택)");
        assertEquals("AGE", reason(p, q("집이 85㎡ 이하인가요?", "YES", "HARD", 1, "전용면적 85㎡ 이하 주택", ",\"ageMin\":25")));
    }

    @Test
    void 나이로_나눈_짝_하나를_버리면_남은_짝의_원문도_보인다() {
        QuestionPolicy p = policy("재산 4억 이하\n15~34세 청년은 재산 5억원 이하");
        Drafts d = read(p, out("[]", q("재산이 4억원 이하인가요?", "YES", "HARD", 1, "재산 4억 이하", ",\"ageMin\":35") + ","
                + q("재산이 6억원 이하인가요?", "YES", "HARD", 2, "15~34세 청년은 재산 5억원 이하", ",\"ageMax\":34"), "[]"));
        assertEquals(2, check(p).finish(d).direct().size());
    }

    @Test
    void 범위를_넓히는_괄호를_빠뜨리면_원문_글자로_붙인다() {
        QuestionPolicy p = policy("배우자(결혼예정자 포함)가 대출을 이용 중이면 신청 불가");
        Drafts d = read(p, out("[]", q("배우자가 대출을 이용 중인가요?", "NO", "HARD", 1, "배우자(결혼예정자 포함)가 대출을 이용 중이면 신청 불가", ""), "[]"));
        assertEquals("배우자가 대출을 이용 중인가요? (결혼예정자 포함)", d.kept().get(0).question());
    }

    @Test
    void 설명에서_짐작한_대상과_기관이_인정하는_조건은_물어보기다() {
        QuestionPolicy guess = new QuestionPolicy(1, "상담", "기관", "근로자의 권리를 지키는 상담", null, null, null, null, null, 15, 69, Set.of("11"));
        assertFalse(read(guess, out("[]", q("근로자인가요?", "YES", "HARD", 1, "근로자의", ""), "[]")).kept().get(0).hard());
        QuestionPolicy judged = policy("지자체가 필요하다고 인정하는 청년");
        assertFalse(read(judged, out("[]", q("지자체가 필요하다고 인정한 청년인가요?", "YES", "HARD", 1, "지자체가 필요하다고 인정하는 청년", ""), "[]")).kept().get(0).hard());
    }

    @Test
    void 유형의_문장을_묻지_못했으면_그_유형_이름을_붙여_남긴다() {
        QuestionPolicy p = policy("Ⅰ유형: 재산 4억원 이하\nⅡ유형: 소득 5천만원 이하");
        PolicyQuestions r = check(p).finish(read(p, out("[\"Ⅰ유형\",\"Ⅱ유형\"]",
                q("재산이 4억원 이하인가요?", "YES", "HARD", 1, "재산 4억원 이하", ",\"types\":[\"Ⅰ유형\"]"), "[]")));
        assertEquals(List.of("Ⅱ유형"), r.direct().get(0).types());
    }

    private String reason(QuestionPolicy p, String question) {
        return read(p, out("[]", question, "[]")).rejected().get(0).reason();
    }
}
