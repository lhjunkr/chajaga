package kr.hojun.policymatch.guide;

/**
 * 검증기가 칸 하나에 내린 판정 (D-039 ②). 순서 = 여러 사유가 겹칠 때 대표로 고르는 우선순위(FAIL_FORMAT 가 가장 앞).
 *
 * 화면 표시: PASS 이고 D-040 칸 스위치가 켜져 있을 때만 AI 문구. 그 밖에는 '원문 그대로'.
 * 기준 구현: scripts/guide-validate.py STATUS_ORDER
 */
public enum FieldStatus {

    /** JSON 모양 · 허용 값이 스키마와 다름 → 그 정책 13칸 전부. */
    FAIL_FORMAT,
    /** 빈 문장 항목. */
    FAIL_VALUE,
    /** 대행 · 대필 · 대신 신청 · 대리 신청 · 대신 작성 (D-041 ③). */
    FAIL_FORBIDDEN,
    /** 근거가 없거나 원문에 없음. */
    FAIL_EVIDENCE,
    /** 화면 문구의 숫자가 근거에 없음. */
    FAIL_NUMBER,
    /** 1년 금액이 금액 형태가 아니거나 근거 금액 그대로도 월 × 12 도 아님. */
    FAIL_AMOUNT,
    /** AI 가 값을 내지 않음. */
    EMPTY,
    /** 검사 통과. */
    PASS;

    public boolean failed() {
        return ordinal() <= FAIL_AMOUNT.ordinal();
    }
}
