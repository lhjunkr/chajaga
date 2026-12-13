package kr.hojun.policymatch.guide;

/**
 * 가이드 판정 단위 13칸 (D-039 · D-040). 검증기 · 칸 스위치(V17 display_switch) · 채점이 모두 이 단위로 움직인다.
 *
 * 혜택은 '형태 · 한 줄'(BENEFIT)과 '1년 금액'(BENEFIT_AMOUNT)을 따로 판정한다 — 금액만 틀리면 금액만 '미상'으로 두고
 * 혜택 한 줄은 보여 줄 수 있게. JSON 키는 둘 다 benefit.
 *
 * tier: D-040 표시 기준의 위험도. 핵심(CORE)은 틀리면 신청 실패 · 헛걸음으로 이어지는 칸.
 * 기준 구현: scripts/guide-validate.py UNITS (순서 같음) · scripts/guide-score.py CORE
 */
public enum GuideField {

    PROGRAM_NAME("program_name", "program_name", "사업명", Tier.SUPPORT),
    APPLY_MODE("apply_mode", "apply_mode", "신청 방식", Tier.CORE),
    BENEFIT("benefit", "benefit", "혜택 형태 · 한 줄", Tier.CORE),
    BENEFIT_AMOUNT("benefit_amount", "benefit", "1년 금액", Tier.CORE),
    CONTACT("contact", "contact", "연락처 · 방문처", Tier.SUPPORT),
    EXCLUSION("exclusion", "exclusion", "제외 조건", Tier.CORE),
    CHECK_QUESTION("check_question", "check_question", "확인 질문", Tier.CORE),
    DOCUMENTS("documents", "documents", "제출 서류", Tier.CORE),
    FORM_TIP("form_tip", "form_tip", "입력칸 설명", Tier.SUPPORT),
    ATTACH_CAUTION("attach_caution", "attach_caution", "첨부 주의", Tier.SUPPORT),
    PRE_SUBMIT("pre_submit", "pre_submit", "제출 전 확인", Tier.SUPPORT),
    RESULT_ANNOUNCE("result_announce", "result_announce", "결과 발표", Tier.SUPPORT),
    CONFLICT_HINT("conflict_hint", "conflict_hint", "중복 불가", Tier.SUPPORT);

    /** 판정 단위 이름(채점 · 기대 결과 파일의 키). */
    private final String key;
    /** AI 응답 JSON 의 최상위 키. */
    private final String jsonKey;
    private final String label;
    private final Tier tier;

    GuideField(String key, String jsonKey, String label, Tier tier) {
        this.key = key;
        this.jsonKey = jsonKey;
        this.label = label;
        this.tier = tier;
    }

    public String key() {
        return key;
    }

    public String jsonKey() {
        return jsonKey;
    }

    public String label() {
        return label;
    }

    public Tier tier() {
        return tier;
    }

    /** 항목 목록 칸(contact ~ conflict_hint)인가. */
    public boolean isList() {
        return ordinal() >= CONTACT.ordinal();
    }

    public static GuideField ofKey(String key) {
        for (GuideField f : values()) {
            if (f.key.equals(key)) {
                return f;
            }
        }
        throw new IllegalArgumentException("모르는 가이드 칸: " + key);
    }

    /** D-040 위험도. */
    public enum Tier {
        CORE, SUPPORT
    }
}
