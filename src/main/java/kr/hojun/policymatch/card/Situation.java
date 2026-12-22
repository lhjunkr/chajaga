package kr.hojun.policymatch.card;

import java.util.Optional;

/**
 * 문장에 드러난 처지. 후보를 거르지 않고 순서에만 더한다(가산점).
 * target 은 같은 뜻의 신청 대상 묶음이다. 구직 중은 대상 묶음이 아니라 필요 태그 '취업 준비'와 맞춘다.
 *
 * 배경: docs/decisions.md D-054
 */
public enum Situation {

    JOB_SEEKING("일자리를 찾거나 취업을 준비하는 중", null),
    STUDENT("학교에 다니는 중", CardTarget.STUDENT),
    WORKER("회사에 다니는 중", CardTarget.WORKER),
    FOUNDER("창업 준비 중이거나 사업을 하는 중", CardTarget.FOUNDER),
    FAMILY("결혼 · 임신 · 출산 · 육아 중", CardTarget.FAMILY),
    FARMER("농업 · 어업을 하거나 귀농하려는 중", CardTarget.FARMER),
    ARTIST("예술 활동을 하는 중", CardTarget.ARTIST),
    LOW_INCOME("기초생활수급자 · 차상위계층", CardTarget.LOW_INCOME);

    private final String meaning;
    private final CardTarget target;

    Situation(String meaning, CardTarget target) {
        this.meaning = meaning;
        this.target = target;
    }

    public String meaning() {
        return meaning;
    }

    public Optional<CardTarget> target() {
        return Optional.ofNullable(target);
    }

    public static Optional<Situation> of(String name) {
        for (Situation s : values()) {
            if (name != null && s.name().equals(name.strip())) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }
}
