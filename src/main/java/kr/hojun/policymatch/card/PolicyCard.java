package kr.hojun.policymatch.card;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 만들어진 카드 한 장(원문 확인을 마친 값). 추천이 읽는 모양이다.
 *
 * @param summary       한 줄 요약. 숫자가 원문과 다르면 null
 * @param amount        금액. 원문에 없거나 숫자가 원문과 다르면 null
 * @param period        받는 기간. 위와 같음
 * @param targets       신청 대상 묶음. 여러 개면 그중 하나에 해당하면 된다
 * @param targetText    화면에 보일 대상
 * @param targetChecked 대상의 근거가 원문에서 확인됐는가. false 면 거르지 않고 '대상 확인 필요'로 보인다
 * @param residence     이 시도에 살아야만 신청할 수 있으면 시도 코드, 아니면 null
 */
public record PolicyCard(long policyId, String summary, Set<CardKind> kinds, String amount, String period,
                         Set<CardTarget> targets, String targetText, String targetEvidence, boolean targetChecked,
                         String residence) {

    /** 특정 대상만 신청할 수 있는가(근거가 확인된 것만). 하나라도 흔한 대상 · 누구나가 섞여 있으면 아니다. */
    public boolean specialOnly() {
        return targetChecked && !targets.isEmpty()
                && targets.stream().allMatch(t -> t.group() == CardTarget.Group.SPECIAL);
    }

    /** 흔한 대상만 신청할 수 있는가. */
    public boolean commonOnly() {
        return targetChecked && !targets.isEmpty()
                && targets.stream().allMatch(t -> t.group() == CardTarget.Group.COMMON);
    }

    public String kindLabels() {
        return kinds.stream().map(CardKind::label).collect(Collectors.joining(" · "));
    }

    public List<String> targetLabels() {
        return targets.stream().map(CardTarget::label).toList();
    }
}
