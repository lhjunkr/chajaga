package kr.hojun.policymatch.card;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 출처에 나이 · 거주지 칸이 비어 있을 때, 카드의 대상 근거(원문에 있는 글자로 확인된 것)에서 읽는 조건.
 * 예: K-Startup "경기도 거주하며, … 만 40세 이상 중장년인 자" → 40세 이상 · 경기도.
 *
 *  - '몇 세 이상'만 읽는다. '이하'는 자녀 나이 · 유형 하나의 조건 · 연장 예외가 섞여 있어 받을 수 있는 사람까지 뺀다(실측).
 *  - 30세 미만의 하한은 읽지 않는다. 19세 이상 같은 값은 공고의 일부 직무 조건인 경우가 있다(실측).
 *  - "또는 · 제한 없음 · 지원 불가"가 있으면 뜻이 달라질 수 있어 읽지 않는다.
 *
 * 배경: docs/decisions.md D-054
 */
public final class EvidenceLimit {

    private static final int LOWEST = 30;
    private static final Pattern FROM_AGE = Pattern.compile("(?<!\\d)(\\d{2})\\s*세\\s*이상");
    private static final Pattern LIVES_IN = Pattern.compile("([가-힣]{2,8}?)에?\\s*거주(?=하|자|\\s|$)");
    private static final Pattern UNCLEAR = Pattern.compile("또는|이거나|혹은|제한\\s*없|무관|불가|제외");

    private EvidenceLimit() {
    }

    /** 이 나이부터 신청할 수 있다. 읽을 수 없으면 null. */
    public static Integer minAge(PolicyCard card) {
        if (!readable(card)) {
            return null;
        }
        Integer min = null;
        Matcher m = FROM_AGE.matcher(card.targetEvidence());
        while (m.find()) {
            int age = Integer.parseInt(m.group(1));
            min = min == null ? age : Math.min(min, age);
        }
        return min == null || min < LOWEST ? null : min;
    }

    /** "경기도 거주"의 "경기도". 시도 이름인지는 부르는 쪽이 확인한다. */
    public static Optional<String> livesIn(PolicyCard card) {
        if (!readable(card)) {
            return Optional.empty();
        }
        Matcher m = LIVES_IN.matcher(card.targetEvidence());
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    private static boolean readable(PolicyCard card) {
        return card != null && card.targetChecked() && card.targetEvidence() != null
                && !UNCLEAR.matcher(card.targetEvidence()).find();
    }
}
