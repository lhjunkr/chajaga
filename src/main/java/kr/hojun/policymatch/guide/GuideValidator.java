package kr.hojun.policymatch.guide;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * 신청 완주 가이드 자동 검증기 (D-039 ② · D-041 ③ · D-042, 12/13).
 *
 * AI(Gemini)가 정책 1건에서 뽑은 JSON 을 13칸마다 검사해, AI 문구를 화면에 내도 되는지(PASS) 아니면
 * '원문 그대로'로 대신할지(FAIL_*) 정한다. 사람이 정책마다 검수하지 않는 대신 이 코드가 모든 정책의 모든 칸을 본다.
 *
 * 검사 (실패 사유 우선순위 = FieldStatus 순서)
 *  1. 형식      schema.json 과 같은 모양 · 허용 값(ApplyMode · BenefitType · 예/아니오). 틀리면 정책 전체 FAIL_FORMAT
 *  2. 빈 문장    목록 칸 항목의 value 가 비어 있음
 *  3. 금지어    화면 문구(값 · 한 줄 · 서류 옵션 · 조건)에 대행 · 대필 · 대신 신청 · 대리 신청 · 대신 작성 (공백 무시)
 *  4. 근거 일치  근거가 1개 이상이고 모두 원문 안에 있음(정규화 · 안내 문구 제거 · 공백 제거 후 포함). 근거 앞 '[칸 이름]' 은 뗀다
 *  5. 숫자 일치  화면 문구의 숫자가 근거에 모두 있음
 *  6. 1년 금액   금액 형태(현금 · 감면 · 적립)에만 · 0보다 큼 · 근거 금액 그대로이거나 월 금액 × 12. 혜택 근거가 틀리면 금액도 실패
 * 목록 칸은 항목 하나라도 실패하면 칸 전체 실패 — 일부만 보여 주면 빠진 제외 조건 · 서류를 '없음'으로 오해한다.
 *
 * 기준 구현: scripts/guide-validate.py validate(). 같은 판정인지 GuideValidatorTest 가 104건(정답 21 · 파일럿 60 · 고장 낸 출력 23)으로 확인한다.
 * 상태가 없고 스프링 의존이 없다 → 12/14 배치 · 12/27 재추출에서 그대로 쓴다.
 */
public final class GuideValidator {

    /** D-041 ③ 대행 · 대필 없음. 공백을 지운 화면 문구에서 찾는다. 근거(원문)는 보지 않는다. */
    public static final List<String> FORBIDDEN_WORDS = List.of("대행", "대필", "대신신청", "대리신청", "대신작성");

    private static final List<String> TOP_KEYS = List.of("program_name", "apply_mode", "benefit", "contact", "exclusion",
            "check_question", "documents", "form_tip", "attach_caution", "pre_submit", "result_announce", "conflict_hint");
    private static final Set<String> PASS_ANSWERS = Set.of("예", "아니오");

    /**
     * @param output  AI 응답 JSON(파싱한 것)
     * @param columns 정책 원문 칸(policy 테이블 칼럼 이름 → 값). GuideInput.FIELDS 의 칼럼을 쓴다
     */
    public GuideValidation validate(JsonNode output, Map<String, String> columns) {
        List<String> formatErrors = formatErrors(output);
        Map<GuideField, FieldStatus> fields = new EnumMap<>(GuideField.class);
        Map<GuideField, List<FieldStatus>> reasons = new EnumMap<>(GuideField.class);
        if (!formatErrors.isEmpty()) {
            for (GuideField f : GuideField.values()) {
                fields.put(f, FieldStatus.FAIL_FORMAT);
                reasons.put(f, List.of(FieldStatus.FAIL_FORMAT));
            }
            return new GuideValidation(formatErrors, fields, reasons);
        }
        String hay = GuideEvidence.haystack(columns);

        JsonNode pn = output.get("program_name");
        String name = pn.get("value").stringValue();
        boolean empty = GuideText.strip(name).isEmpty();
        put(fields, reasons, GuideField.PROGRAM_NAME,
                empty ? Set.of() : checkItem(strings(pn.get("evidence")), List.of(name), hay, true), empty);

        JsonNode am = output.get("apply_mode");
        empty = am.get("values").isEmpty();
        Set<FieldStatus> r = new LinkedHashSet<>();
        if (!empty && !GuideEvidence.evidenceOk(strings(am.get("evidence")), hay)) {
            r.add(FieldStatus.FAIL_EVIDENCE);
        }
        put(fields, reasons, GuideField.APPLY_MODE, r, empty);

        JsonNode b = output.get("benefit");
        List<String> types = strings(b.get("types"));
        String summary = b.get("summary").stringValue();
        boolean summaryBlank = GuideText.strip(summary).isEmpty();
        empty = types.isEmpty() && summaryBlank;
        List<String> benefitEvidence = strings(b.get("evidence"));
        // 형태만 있고 한 줄이 비어도 형태는 보여 줄 수 있다 → 빈 문장 검사는 안 하고 근거는 본다
        Set<FieldStatus> benefitReasons = empty ? Set.of()
                : checkItem(benefitEvidence, summaryBlank ? List.of() : List.of(summary), hay, false);
        put(fields, reasons, GuideField.BENEFIT, benefitReasons, empty);

        JsonNode annual = b.get("annual_krw");
        if (annual.isNull()) {
            put(fields, reasons, GuideField.BENEFIT_AMOUNT, Set.of(), true);
        } else {
            r = new LinkedHashSet<>();
            if (benefitReasons.contains(FieldStatus.FAIL_EVIDENCE)) {
                r.add(FieldStatus.FAIL_EVIDENCE);     // 금액의 근거는 혜택 근거 — 근거가 원문에 없으면 금액도 믿을 수 없다
            }
            if (!amountOk(annual.bigIntegerValue(), types, benefitEvidence)) {
                r.add(FieldStatus.FAIL_AMOUNT);
            }
            put(fields, reasons, GuideField.BENEFIT_AMOUNT, r, false);
        }

        for (GuideField f : GuideField.values()) {
            if (!f.isList()) {
                continue;
            }
            JsonNode items = output.get(f.jsonKey());
            r = new LinkedHashSet<>();
            for (JsonNode item : items.values()) {
                r.addAll(checkItem(strings(item.get("evidence")), displayTexts(f, item), hay, true));
            }
            put(fields, reasons, f, r, items.isEmpty());
        }
        return new GuideValidation(List.of(), fields, reasons);
    }

    /** 화면에 나가는 AI 문구(금지어 · 숫자 검사 대상). 첫 번째가 대표 문장(value). */
    private static List<String> displayTexts(GuideField f, JsonNode item) {
        List<String> texts = new ArrayList<>();
        texts.add(item.get("value").stringValue());
        if (f == GuideField.DOCUMENTS) {
            texts.add(item.get("options").stringValue());
            texts.add(item.get("condition").stringValue());
        }
        return texts;
    }

    /** 항목 1개의 빈 문장 · 금지어 · 근거 · 숫자 검사 → 걸린 사유(발견 순서). */
    private static Set<FieldStatus> checkItem(List<String> evidences, List<String> texts, String hay, boolean requireValue) {
        Set<FieldStatus> r = new LinkedHashSet<>();
        if (requireValue && (texts.isEmpty() || GuideText.strip(texts.get(0)).isEmpty())) {
            r.add(FieldStatus.FAIL_VALUE);
        }
        for (String t : texts) {
            String s = GuideEvidence.squeeze(t);
            if (FORBIDDEN_WORDS.stream().anyMatch(s::contains)) {
                r.add(FieldStatus.FAIL_FORBIDDEN);
                break;
            }
        }
        if (!GuideEvidence.evidenceOk(evidences, hay)) {
            r.add(FieldStatus.FAIL_EVIDENCE);
        }
        Set<String> evNumbers = new HashSet<>();
        for (String e : evidences) {
            evNumbers.addAll(GuideEvidence.numbers(GuideEvidence.stripLabels(e)));
        }
        for (String t : texts) {
            if (!t.isEmpty() && !evNumbers.containsAll(GuideEvidence.numbers(t))) {
                r.add(FieldStatus.FAIL_NUMBER);
                break;
            }
        }
        return r;
    }

    /** 1년 금액: 금액 형태 · 0보다 큼 · 근거 금액 그대로이거나 월 금액 × 12 (D-042 ③). */
    private static boolean amountOk(BigInteger annual, List<String> types, List<String> evidences) {
        boolean amountType = types.stream().map(BenefitType::parse)
                .anyMatch(t -> t.isPresent() && t.get().hasAmount());
        if (annual.signum() <= 0 || !amountType) {
            return false;
        }
        Set<BigInteger> amounts = new HashSet<>();
        for (String e : evidences) {
            GuideEvidence.money(GuideEvidence.stripLabels(e)).forEach(v -> amounts.add(BigInteger.valueOf(v)));
        }
        if (amounts.contains(annual)) {
            return true;
        }
        BigInteger[] qr = annual.divideAndRemainder(BigInteger.valueOf(12));
        return qr[1].signum() == 0 && amounts.contains(qr[0]);
    }

    private static void put(Map<GuideField, FieldStatus> fields, Map<GuideField, List<FieldStatus>> reasons,
                            GuideField f, Set<FieldStatus> r, boolean empty) {
        FieldStatus status = empty ? FieldStatus.EMPTY : FieldStatus.PASS;
        for (FieldStatus s : FieldStatus.values()) {
            if (r.contains(s)) {
                status = s;
                break;
            }
        }
        fields.put(f, status);
        reasons.put(f, List.copyOf(r));
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array.values()) {
            out.add(n.stringValue());
        }
        return out;
    }

    // ------------------------------------------------------------------ 형식 (schema.json)

    /** 스키마와 다른 곳 목록. 비어 있으면 형식 통과. */
    static List<String> formatErrors(JsonNode out) {
        List<String> errs = new ArrayList<>();
        if (out == null || !out.isObject()) {
            errs.add("최상위가 객체가 아님");
            return errs;
        }
        List<String> missing = TOP_KEYS.stream().filter(k -> !out.has(k)).toList();
        List<String> extra = out.propertyNames().stream().filter(k -> !TOP_KEYS.contains(k)).toList();
        if (!missing.isEmpty()) {
            errs.add("빠진 칸 " + missing);
        }
        if (!extra.isEmpty()) {
            errs.add("모르는 칸 " + extra);
        }
        JsonNode pn = out.get("program_name");
        if (pn != null && !(pn.isObject() && strList(pn.get("evidence")) && str(pn.get("value")))) {
            errs.add("program_name 모양");
        }
        JsonNode am = out.get("apply_mode");
        if (am != null) {
            if (!(am.isObject() && strList(am.get("evidence")) && strList(am.get("values")))) {
                errs.add("apply_mode 모양");
            } else if (strings(am.get("values")).stream().anyMatch(v -> ApplyMode.parse(v).isEmpty())) {
                errs.add("apply_mode 허용 값 아님");
            }
        }
        JsonNode b = out.get("benefit");
        if (b != null) {
            boolean ok = b.isObject() && strList(b.get("evidence")) && strList(b.get("types")) && str(b.get("summary"))
                    && str(b.get("calc")) && b.has("annual_krw")
                    && (b.get("annual_krw").isNull() || b.get("annual_krw").isIntegralNumber());
            if (!ok) {
                errs.add("benefit 모양");
            } else if (strings(b.get("types")).stream().anyMatch(t -> BenefitType.parse(t).isEmpty())) {
                errs.add("benefit 허용 형태 아님");
            }
        }
        for (GuideField f : GuideField.values()) {
            if (!f.isList() || !out.has(f.jsonKey())) {
                continue;
            }
            JsonNode items = out.get(f.jsonKey());
            if (!items.isArray()) {
                errs.add(f.jsonKey() + " 모양");
                continue;
            }
            for (JsonNode item : items.values()) {
                boolean ok = item.isObject() && strList(item.get("evidence")) && str(item.get("value"));
                if (ok && f == GuideField.CHECK_QUESTION) {
                    ok = str(item.get("pass")) && PASS_ANSWERS.contains(item.get("pass").stringValue());
                }
                if (ok && f == GuideField.DOCUMENTS) {
                    ok = str(item.get("options")) && str(item.get("condition"));
                }
                if (!ok) {
                    errs.add(f.jsonKey() + " 항목 모양");
                    break;
                }
            }
        }
        return errs;
    }

    private static boolean str(JsonNode n) {
        return n != null && n.isString();
    }

    private static boolean strList(JsonNode n) {
        if (n == null || !n.isArray()) {
            return false;
        }
        for (JsonNode x : n.values()) {
            if (!x.isString()) {
                return false;
            }
        }
        return true;
    }
}
