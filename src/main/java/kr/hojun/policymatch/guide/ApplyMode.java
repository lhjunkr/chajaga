package kr.hojun.policymatch.guide;

import java.util.Optional;

/**
 * 신청 방식 (D-039 ⑥ · 12/10 신청 경로 3종). AI 응답 스키마의 apply_mode.values 허용 값과 같다(schema.json enum).
 * 검증기는 이 enum 에 없는 값이 오면 정책 전체를 '원문 그대로'로 돌린다(형식 실패).
 *
 * 빈 목록 = 방법 미상 → 추천 순서에서 같은 확실성 단계의 뒤(D-039 ③ · 12/15).
 */
public enum ApplyMode {

    ONLINE("온라인 신청"),
    OFFLINE("방문 · 우편 · 이메일 신청"),
    WAIT_NOTICE("공고 대기"),
    USE_ONLY("신청 없이 이용"),
    NONE("할 일 없음");          // 기업 · 사업주 · 기관이 신청(D-042 ④) · 기관 운영 · 홍보 사업

    private final String label;

    ApplyMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** AI 가 쓴 글자 → enum. 대소문자 · 공백이 달라도 허용하지 않는다(스키마와 정확히 같아야 함). */
    public static Optional<ApplyMode> parse(String value) {
        for (ApplyMode m : values()) {
            if (m.name().equals(value)) {
                return Optional.of(m);
            }
        }
        return Optional.empty();
    }
}
