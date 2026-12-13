package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 자동 검증기 (D-039 ② · 12/13). 두 가지를 본다.
 *  1. 기준 구현(scripts/guide-validate.py)과 같은 판정인가 — 정답 21 · 파일럿 60 · 일부러 고장 낸 출력 23 = 104건 × 13칸 + 서류 사전 연결
 *  2. 규칙 하나하나가 의도대로 움직이는가 — 칸 이름 떼기 · 근거 · 숫자 · 금액 · 목록 칸 전체 실패 · 형식
 * 기대 결과를 다시 만들 때: python3 scripts/guide-validate.py
 */
class GuideValidatorTest {

    static final Path EXPECTED = Path.of("src/test/resources/guide/validate-expected-2026-12-13.jsonl");
    static final Path GOLD = Path.of("docs/guide-gold/gold-2026-12-11.json");
    static final Path GOLD_RAW = Path.of("docs/guide-gold/raw-2026-12-11.jsonl");
    static final Path EXTRA_RAW = Path.of("docs/guide-pilot/raw-extra-2026-12-12.jsonl");
    static final Path DICTIONARY = Path.of("docs/guide-dictionary/documents.tsv");

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final GuideValidator validator = new GuideValidator();

    // ------------------------------------------------------------------ 1. 기준 구현과 같은 판정

    @Test
    void 정답_파일럿_고장낸_출력_104건의_판정이_파이썬과_같다() throws IOException {
        Map<Long, Map<String, String>> raws = raws();
        Map<String, Map<Long, JsonNode>> runs = new HashMap<>();
        runs.put("gold", goldOutputs());
        for (String model : List.of("gemini-3.1-flash-lite", "gemini-3.5-flash-lite")) {
            Map<Long, JsonNode> outs = new HashMap<>();
            for (JsonNode p : mapper.readTree(Files.readString(Path.of("docs/guide-pilot/" + model + ".json"))).get("policies").values()) {
                outs.put(p.get("id").longValue(), p.get("output"));
            }
            runs.put(model, outs);
        }
        DocumentDictionary dictionary = DocumentDictionary.fromTsv(Files.readAllLines(DICTIONARY, StandardCharsets.UTF_8));

        int lines = 0;
        List<String> diffs = new ArrayList<>();
        for (String line : Files.readAllLines(EXPECTED, StandardCharsets.UTF_8)) {
            if (line.isBlank()) {
                continue;
            }
            lines++;
            JsonNode exp = mapper.readTree(line);
            String run = exp.get("run").stringValue();
            long id = exp.get("id").longValue();
            JsonNode output = run.startsWith("synthetic:") ? exp.get("output") : runs.get(run).get(id);
            GuideValidation v = validator.validate(output, raws.get(id));

            if (v.formatOk() != exp.get("format_ok").booleanValue()) {
                diffs.add(run + " " + id + " 형식 " + v.formatErrors());
            }
            for (String key : exp.get("fields").propertyNames()) {
                FieldStatus want = FieldStatus.valueOf(exp.get("fields").get(key).stringValue());
                FieldStatus got = v.status(GuideField.ofKey(key));
                if (want != got) {
                    diffs.add(run + " " + id + " " + key + " 파이썬 " + want + " · Java " + got + " " + v.reasons().get(GuideField.ofKey(key)));
                }
            }
            List<String> wantDocs = new ArrayList<>();
            exp.get("documents").values().forEach(n -> wantDocs.add(n.isNull() ? null : n.stringValue()));
            List<String> gotDocs = new ArrayList<>();
            if (v.formatOk()) {
                output.get("documents").values().forEach(d -> gotDocs.add(dictionary.link(d.get("value").stringValue()).orElse(null)));
            }
            if (!wantDocs.equals(gotDocs)) {
                diffs.add(run + " " + id + " 서류 연결 파이썬 " + wantDocs + " · Java " + gotDocs);
            }
        }
        assertEquals(104, lines, "기대 결과 줄 수 — scripts/guide-validate.py 를 다시 실행했는지 확인");
        assertTrue(diffs.isEmpty(), "파이썬 기준 구현과 다른 판정 " + diffs.size() + "건:\n" + String.join("\n", diffs));
    }

    @Test
    void 정답_세트는_모든_칸이_검증을_통과한다() throws IOException {
        Map<Long, Map<String, String>> raws = raws();
        for (Map.Entry<Long, JsonNode> e : goldOutputs().entrySet()) {
            GuideValidation v = validator.validate(e.getValue(), raws.get(e.getKey()));
            v.fields().forEach((f, s) -> assertFalse(s.failed(), e.getKey() + " " + f + " " + s + " — 정답도 같은 잣대를 통과해야 채점 기준이 된다"));
        }
    }

    // ------------------------------------------------------------------ 2. 규칙 하나하나

    @Test
    void 근거_앞의_칸_이름은_떼고_비교한다() {
        // 12/12 파일럿: 3.1 은 '[신청 방법]' 을 근거 첫 줄에 붙였고, 3.5 는 '[제목]' 을 근거 목록에 따로 넣었다
        assertEquals(FieldStatus.PASS, check("program_name", item("[신청 방법]\n온라인 고용24 누리집에서 신청", "고용24")).status(GuideField.PROGRAM_NAME));
        assertEquals(FieldStatus.PASS, nameWithEvidence("[제목]", "청년 월세 지원").status(GuideField.PROGRAM_NAME));
        // 칸 이름만 있으면 남는 근거가 없으므로 실패
        assertEquals(FieldStatus.FAIL_EVIDENCE, nameWithEvidence("[제목]").status(GuideField.PROGRAM_NAME));
        // 원문 안의 대괄호 말(칸 이름이 아님)은 떼지 않는다 → 원문 그대로 있으므로 통과
        assertEquals(FieldStatus.PASS, nameWithEvidence("[필수] 주민등록표 등·초본").status(GuideField.PROGRAM_NAME));
    }

    @Test
    void 원문에_없는_근거와_한_글자_근거는_실패한다() {
        assertEquals(FieldStatus.FAIL_EVIDENCE, nameWithEvidence("원문에 없는 문장").status(GuideField.PROGRAM_NAME));
        assertEquals(FieldStatus.FAIL_EVIDENCE, nameWithEvidence("청").status(GuideField.PROGRAM_NAME));
        // 공백 · 가운뎃점 변형(ㆍ) · HTML 기호(&nbsp;) 차이는 같은 글로 본다
        assertEquals(FieldStatus.PASS, nameWithEvidence("청년&nbsp;월세  지원").status(GuideField.PROGRAM_NAME));
        assertEquals(FieldStatus.PASS, nameWithEvidence("주민등록표 등ㆍ초본").status(GuideField.PROGRAM_NAME));
    }

    @Test
    void 화면_문구의_숫자는_근거에_있어야_한다() {
        assertEquals(FieldStatus.PASS, check("exclusion", item("월 20만원, 최대 12개월 지원", "월 20만원씩 12개월 받아요")).status(GuideField.EXCLUSION));
        assertEquals(FieldStatus.PASS, check("result_announce", item("결과 발표 2027.03.31", "2027년 3월 31일에 발표해요")).status(GuideField.RESULT_ANNOUNCE));
        assertEquals(FieldStatus.FAIL_NUMBER, check("exclusion", item("월 20만원, 최대 12개월 지원", "월 30만원씩 받아요")).status(GuideField.EXCLUSION));
    }

    @Test
    void 목록_칸은_항목_하나라도_틀리면_칸_전체가_원문_그대로다() {
        ObjectNode out = emptyOutput();
        ArrayNode ex = out.putArray("exclusion");
        ex.add(item("소득 기준 중위소득 60% 이하", "중위소득 60%를 넘으면 대상이 아니에요"));
        ex.add(item("원문에 없는 조건", "지어낸 조건이에요"));
        GuideValidation v = validator.validate(out, raw());
        assertEquals(FieldStatus.FAIL_EVIDENCE, v.status(GuideField.EXCLUSION));
        assertEquals(FieldStatus.EMPTY, v.status(GuideField.CHECK_QUESTION));
    }

    @Test
    void 일년_금액은_근거_금액_그대로이거나_월_금액_곱하기_12만_통과한다() {
        assertEquals(FieldStatus.PASS, amount(List.of("CASH"), "월 20만원, 최대 12개월 지원", 2_400_000L).status(GuideField.BENEFIT_AMOUNT));
        // 근거 금액 그대로도 통과 — 검증기는 그 금액이 '월'인지 '연'인지까지는 모른다(그 오류는 채점 · 이중 추출이 잡는다)
        assertEquals(FieldStatus.PASS, amount(List.of("CASH"), "월 20만원, 최대 12개월 지원", 200_000L).status(GuideField.BENEFIT_AMOUNT));
        assertEquals(FieldStatus.FAIL_AMOUNT, amount(List.of("CASH"), "월 20만원, 최대 12개월 지원", 2_000_000L).status(GuideField.BENEFIT_AMOUNT));
        // 대출은 금액 형태가 아니다(D-039 ③ 대출 제외)
        assertEquals(FieldStatus.FAIL_AMOUNT, amount(List.of("LOAN"), "월 20만원, 최대 12개월 지원", 2_400_000L).status(GuideField.BENEFIT_AMOUNT));
        // 금액이 틀려도 혜택 한 줄은 따로 통과할 수 있다 — 금액만 '미상'
        assertEquals(FieldStatus.PASS, amount(List.of("CASH"), "월 20만원, 최대 12개월 지원", 2_000_000L).status(GuideField.BENEFIT));
        // 금액이 없으면 EMPTY
        assertEquals(FieldStatus.EMPTY, check("exclusion", item("월 20만원, 최대 12개월 지원", "x")).status(GuideField.BENEFIT_AMOUNT));
    }

    @Test
    void 스키마와_다르면_정책_전체가_원문_그대로다() {
        ObjectNode badMode = emptyOutput();
        badMode.putObject("apply_mode").putArray("evidence");
        ((ObjectNode) badMode.get("apply_mode")).putArray("values").add("EMAIL");
        GuideValidation v = validator.validate(badMode, raw());
        assertFalse(v.formatOk());
        for (GuideField f : GuideField.values()) {
            assertEquals(FieldStatus.FAIL_FORMAT, v.status(f));
        }

        ObjectNode missing = emptyOutput();
        missing.remove("conflict_hint");
        assertFalse(validator.validate(missing, raw()).formatOk());

        ObjectNode badPass = emptyOutput();
        ObjectNode q = item("소득 기준 중위소득 60% 이하", "중위소득 60% 이하인가요?");
        q.put("pass", "모름");
        badPass.putArray("check_question").add(q);
        assertFalse(validator.validate(badPass, raw()).formatOk());
    }

    @Test
    void 신청_방식_허용_값은_enum_과_스키마가_같다() throws IOException {
        JsonNode schema = mapper.readTree(Files.readString(Path.of("src/main/resources/guide/schema.json")));
        List<String> modes = new ArrayList<>();
        schema.at("/properties/apply_mode/properties/values/items/enum").values().forEach(n -> modes.add(n.stringValue()));
        assertEquals(modes, java.util.Arrays.stream(ApplyMode.values()).map(Enum::name).toList());
        List<String> types = new ArrayList<>();
        schema.at("/properties/benefit/properties/types/items/enum").values().forEach(n -> types.add(n.stringValue()));
        assertEquals(types, java.util.Arrays.stream(BenefitType.values()).map(Enum::name).toList());
    }

    @Test
    void 빈_출력은_모든_칸이_EMPTY_다() {
        GuideValidation v = validator.validate(emptyOutput(), raw());
        assertTrue(v.formatOk());
        v.fields().values().forEach(s -> assertEquals(FieldStatus.EMPTY, s));
    }

    // ------------------------------------------------------------------ 도우미

    /** 시험용 원문 1건. */
    static Map<String, String> raw() {
        Map<String, String> m = new HashMap<>();
        m.put("title", "청년 월세 지원");
        m.put("support_content", "월 20만원, 최대 12개월 지원\n결과 발표 2027.03.31");
        m.put("apply_method", "온라인 고용24 누리집에서 신청");
        m.put("required_documents", "[필수] 주민등록표 등·초본");
        m.put("extra_qualification", "소득 기준 중위소득 60% 이하\n대행 기관을 통한 접수 불가");
        return m;
    }

    ObjectNode emptyOutput() {
        ObjectNode o = mapper.createObjectNode();
        ObjectNode pn = o.putObject("program_name");
        pn.putArray("evidence");
        pn.put("value", "");
        ObjectNode am = o.putObject("apply_mode");
        am.putArray("evidence");
        am.putArray("values");
        ObjectNode b = o.putObject("benefit");
        b.putArray("evidence");
        b.putArray("types");
        b.put("summary", "");
        b.put("calc", "");
        b.putNull("annual_krw");
        for (GuideField f : GuideField.values()) {
            if (f.isList()) {
                o.putArray(f.jsonKey());
            }
        }
        return o;
    }

    ObjectNode item(String evidence, String value) {
        ObjectNode i = mapper.createObjectNode();
        i.putArray("evidence").add(evidence);
        i.put("value", value);
        return i;
    }

    /** 칸 하나에 항목 하나를 넣어 검증. program_name 이면 단일 값으로 넣는다. */
    GuideValidation check(String key, ObjectNode item) {
        ObjectNode out = emptyOutput();
        if (key.equals("program_name")) {
            out.set("program_name", item);
        } else {
            out.putArray(key).add(item);
        }
        return validator.validate(out, raw());
    }

    GuideValidation nameWithEvidence(String... evidences) {
        ObjectNode out = emptyOutput();
        ObjectNode pn = out.putObject("program_name");
        ArrayNode ev = pn.putArray("evidence");
        for (String e : evidences) {
            ev.add(e);
        }
        pn.put("value", "청년 월세 지원");
        return validator.validate(out, raw());
    }

    GuideValidation amount(List<String> types, String evidence, long annual) {
        ObjectNode out = emptyOutput();
        ObjectNode b = out.putObject("benefit");
        b.putArray("evidence").add(evidence);
        ArrayNode t = b.putArray("types");
        types.forEach(t::add);
        b.put("summary", "월 20만원을 받아요");
        b.put("calc", "");
        b.put("annual_krw", annual);
        return validator.validate(out, raw());
    }

    Map<Long, Map<String, String>> raws() {
        Map<Long, Map<String, String>> m = new HashMap<>();
        for (Path p : List.of(GOLD_RAW, EXTRA_RAW)) {
            for (RawSnapshot.Row r : RawSnapshot.read(p, mapper)) {
                m.put(r.id(), r.columns());
            }
        }
        return m;
    }

    /** 정답 → AI 출력 모양(scripts/guide-validate.py as_output): unsure · memo · id · set 빼기, 문자열 근거 → 목록. */
    Map<Long, JsonNode> goldOutputs() throws IOException {
        Map<Long, JsonNode> outs = new HashMap<>();
        for (JsonNode g : mapper.readTree(Files.readString(GOLD)).get("policies").values()) {
            ObjectNode out = mapper.createObjectNode();
            for (String key : List.of("program_name", "apply_mode", "benefit")) {
                out.set(key, evidenceAsList((ObjectNode) g.get(key).deepCopy()));
            }
            for (GuideField f : GuideField.values()) {
                if (f.isList()) {
                    ArrayNode items = out.putArray(f.jsonKey());
                    g.get(f.jsonKey()).values().forEach(i -> items.add(evidenceAsList((ObjectNode) i.deepCopy())));
                }
            }
            outs.put(g.get("id").longValue(), out);
        }
        return outs;
    }

    private ObjectNode evidenceAsList(ObjectNode node) {
        JsonNode ev = node.get("evidence");
        if (ev != null && ev.isString()) {
            node.putArray("evidence").add(ev.stringValue());
        }
        return node;
    }
}
