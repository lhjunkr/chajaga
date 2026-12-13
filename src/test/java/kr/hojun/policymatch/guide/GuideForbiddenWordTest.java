package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 금지어 (D-041 ③ 대행 · 대필 없음, 12/13). 이 서비스는 신청을 대신하지 않는다 — 화면에 '대신 신청' 같은 안내가 나가면
 * 행정사법(대리 · 서류 작성) 위험이 생기고 서비스 원칙과도 어긋난다(legal-risk-12-09).
 * 그래서 AI 가 쓴 화면 문구에 금지어가 있으면 그 칸은 AI 문구 대신 '원문 그대로'를 보여 준다. 원문이 대리 신청을 안내하면 그건 원문으로 보인다.
 */
class GuideForbiddenWordTest {

    private final GuideValidator validator = new GuideValidator();
    private final GuideValidatorTest helper = new GuideValidatorTest();

    @Test
    void 금지어_다섯_개는_어느_칸에_있어도_그_칸을_막는다() {
        List<String> sentences = List.of("기관이 대행해 줘요", "신청서는 대필해도 돼요", "가족이 대신 신청할 수 있어요",
                "부모님이 대리 신청할 수 있어요", "담당자가 대신 작성해 줘요");
        for (String s : sentences) {
            GuideValidation v = helper.check("form_tip", helper.item("온라인 고용24 누리집에서 신청", s));
            assertEquals(FieldStatus.FAIL_FORBIDDEN, v.status(GuideField.FORM_TIP), s);
        }
        assertEquals(5, GuideValidator.FORBIDDEN_WORDS.size());
    }

    @Test
    void 띄어쓰기를_바꿔도_잡는다() {
        GuideValidation v = helper.check("pre_submit", helper.item("온라인 고용24 누리집에서 신청", "대 리  신 청은 안 돼요"));
        assertEquals(FieldStatus.FAIL_FORBIDDEN, v.status(GuideField.PRE_SUBMIT));
    }

    @Test
    void 서류의_옵션과_조건_문구도_검사한다() {
        ObjectNode doc = helper.item("[필수] 주민등록표 등·초본", "주민등록표 등본");
        doc.put("options", "");
        doc.put("condition", "대신 작성하는 경우");
        assertEquals(FieldStatus.FAIL_FORBIDDEN, helper.check("documents", doc).status(GuideField.DOCUMENTS));
    }

    @Test
    void 혜택_한_줄도_검사한다() {
        ObjectNode out = helper.emptyOutput();
        ObjectNode b = out.putObject("benefit");
        b.putArray("evidence").add("월 20만원, 최대 12개월 지원");
        b.putArray("types").add("CASH");
        b.put("summary", "월 20만원을 대행 수수료 없이 받아요");
        b.put("calc", "");
        b.putNull("annual_krw");
        assertEquals(FieldStatus.FAIL_FORBIDDEN, validator.validate(out, GuideValidatorTest.raw()).status(GuideField.BENEFIT));
    }

    @Test
    void 근거_원문에_있는_금지어는_막지_않는다() {
        // 원문: '대행 기관을 통한 접수 불가' — 근거는 원문 그대로 복사하는 것이므로 금지어 검사 대상이 아니다
        GuideValidation v = helper.check("pre_submit", helper.item("대행 기관을 통한 접수 불가", "본인이 직접 접수해야 해요"));
        assertEquals(FieldStatus.PASS, v.status(GuideField.PRE_SUBMIT));
    }

    @Test
    void 정답_세트에는_금지어가_없다() throws IOException {
        Map<Long, Map<String, String>> raws = helper.raws();
        for (Map.Entry<Long, JsonNode> e : helper.goldOutputs().entrySet()) {
            GuideValidation v = validator.validate(e.getValue(), raws.get(e.getKey()));
            v.reasons().forEach((f, r) -> assertTrue(!r.contains(FieldStatus.FAIL_FORBIDDEN), e.getKey() + " " + f));
        }
    }

    @Test
    void 프롬프트가_대신_해_주는_안내를_금지한다() throws IOException {
        // 모델 쪽 1차 방어(프롬프트 규칙 7) + 코드 쪽 2차 방어(이 검증기). 프롬프트 규칙이 지워지면 이 테스트가 깨진다
        String prompt = Files.readString(Path.of("src/main/resources/guide/prompt-common.md"));
        assertTrue(prompt.contains("대리 신청") && prompt.contains("대신 작성"), "prompt-common.md 규칙 7(대신 해 주는 내용은 쓰지 않음)이 필요");
    }
}
