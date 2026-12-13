package kr.hojun.policymatch.guide;

import java.util.Optional;

/**
 * 혜택 형태 (schema.json benefit.types enum). 1년 금액(annual_krw)은 현금 · 감면 · 적립에만 쓸 수 있다(D-039 ③ 대출 제외).
 */
public enum BenefitType {

    CASH("현금", true),
    DISCOUNT("감면 · 환급", true),
    SAVINGS("적립", true),
    LOAN("대출 · 보증", false),
    SERVICE("서비스", false),
    HOUSING("주택", false),
    JOB("채용", false);

    private final String label;
    private final boolean hasAmount;

    BenefitType(String label, boolean hasAmount) {
        this.label = label;
        this.hasAmount = hasAmount;
    }

    public String label() {
        return label;
    }

    /** 1년 금액을 쓸 수 있는 형태인가. */
    public boolean hasAmount() {
        return hasAmount;
    }

    public static Optional<BenefitType> parse(String value) {
        for (BenefitType t : values()) {
            if (t.name().equals(value)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }
}
