package kr.hojun.policymatch.recommend;

import java.util.List;
import java.util.stream.Stream;
import kr.hojun.policymatch.card.CardKind;
import kr.hojun.policymatch.card.CardTarget;
import kr.hojun.policymatch.card.PolicyCard;

/**
 * 추천 카드에 보일 값: 한 줄 요약 · 받는 것 · 대상.
 *
 * @param kinds       주는 것 이름. 예: ["현금","상담"]
 * @param amount      금액. 원문에 있을 때만
 * @param period      받는 기간. 원문에 있을 때만
 * @param target      신청 대상. 없으면 null
 * @param targetCheck 대상을 아직 확인하지 못했는가 → 화면에 '대상 확인 필요'
 */
public record CardView(String summary, List<String> kinds, String amount, String period, String target,
                       boolean targetCheck) {

    static CardView of(PolicyCard c) {
        if (c == null) {
            return new CardView(null, List.of(), null, null, null, true);
        }
        return new CardView(c.summary(), c.kinds().stream().map(CardKind::label).toList(), c.amount(), c.period(),
                target(c), !c.targetChecked());
    }

    private static String target(PolicyCard c) {
        if (c.targetText() != null) {
            return c.targetText();
        }
        return c.targets().contains(CardTarget.ANYONE) ? CardTarget.ANYONE.label() : String.join(" · ", c.targetLabels());
    }

    /**
     * AI 에 보내는 후보 한 줄의 가운데 칸: 주는 것 | 금액 · 기간 | 대상
     *
     * @param employment 채용 공고의 고용형태(정규직 · 청년인턴 등). 채용 공고가 아니면 null
     * @param mismatch   대상이 이 사람의 처지와 다름. 빼지 않고 AI 가 점수로 판단하게 표시만 한다
     */
    static String line(PolicyCard c, String employment, boolean mismatch) {
        if (c == null) {
            return "확인 필요 | - | 확인 필요";
        }
        String money = Stream.of(c.amount(), c.period()).filter(v -> v != null).reduce((a, b) -> a + ", " + b).orElse("-");
        return c.kindLabels() + (employment == null ? "" : "(" + employment + ")") + " | " + money + " | "
                + (c.targetChecked() ? target(c) : "확인 필요") + (mismatch ? " (문장에 없는 대상)" : "");
    }
}
