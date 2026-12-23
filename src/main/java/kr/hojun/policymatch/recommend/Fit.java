package kr.hojun.policymatch.recommend;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import kr.hojun.policymatch.card.CardTarget;
import kr.hojun.policymatch.card.PolicyCard;

/**
 * 정책 한 건의 신청 대상이 이 사람과 맞는가. 값만으로 정한다.
 *
 *  - 특정 대상 전용: 문장에 그 대상이 적혀 있으면 MATCH, 아니면 추천에서 뺀다(EXCLUDED)
 *  - 다른 시도 주민 전용 · 나이가 모자람: 뺀다(RecommendationService 가 먼저 본다)
 *  - 대학원생 전용: 문장이 대학생의 말이면 뺀다(EXCLUDED)
 *  - 흔한 대상 전용: 맞으면 MATCH, 아니면 빼지 않고 뒤로(MISMATCH)
 *  - 카드가 없거나 대상 근거가 확인되지 않음: 빼지 않는다(UNKNOWN — 화면에 '대상 확인 필요')
 *
 * @param reason 뺀 이유로 화면에 보일 대상 이름. EXCLUDED 일 때만 있다
 *
 * 배경: docs/decisions.md D-054 · D-065
 */
record Fit(Level level, String reason) {

    enum Level { MATCH, OPEN, UNKNOWN, MISMATCH, EXCLUDED }

    /**
     * @param mentioned 문장에 적힌 대상(서버 낱말 규칙). 조건 추천이면 빈 집합
     * @param situation 이 사람의 흔한 대상(문장의 상황 · 고른 취업 상태)
     * @param sentence  문장. 조건 추천이면 빈 글
     */
    static Fit of(PolicyCard card, Set<CardTarget> mentioned, Set<CardTarget> situation, String sentence) {
        if (card == null) {
            return new Fit(Level.UNKNOWN, null);
        }
        if (card.targetChecked() && undergraduate(sentence) && graduateOnly(card.targetText())) {
            return new Fit(Level.EXCLUDED, "대학원생");
        }
        if (card.specialOnly()) {
            boolean match = card.targets().stream().anyMatch(t -> (mentioned.contains(t)
                    && !(t == CardTarget.CARE_LEAVER && shelterOnly(card.targetText()) && !sentence.contains("쉼터")))
                    || (t == CardTarget.OTHER_SPECIAL && says(sentence, card.targetText())));
            return match ? new Fit(Level.MATCH, null)
                    : new Fit(Level.EXCLUDED, String.join(" · ", card.targetLabels()));
        }
        if (card.commonOnly()) {
            boolean match = card.targets().stream().anyMatch(t -> situation.contains(t) || mentioned.contains(t));
            return new Fit(match ? Level.MATCH : Level.MISMATCH, null);
        }
        return new Fit(card.targetChecked() ? Level.OPEN : Level.UNKNOWN, null);
    }

    /**
     * 청소년쉼터(청소년복지시설) 퇴소자만 받는 정책인가. 카드에서는 보육원 등 아동복지시설에서 나온 자립준비청년과 한 묶음이지만
     * 서로 다른 제도라, 쉼터를 말하지 않은 사람은 받을 수 없다.
     */
    private static boolean shelterOnly(String targetText) {
        if (targetText == null) {
            return false;
        }
        String t = targetText.replaceAll("\\s+", "");
        return t.contains("쉼터") || t.contains("청소년복지시설")
                || (t.matches(".*퇴소.*청소년.*") && !t.contains("자립준비") && !t.contains("보호종료") && !t.contains("아동"));
    }

    /** 대학생이 적은 문장인가. 대학원 이야기가 있으면 아니다. */
    static boolean undergraduate(String sentence) {
        return UNDERGRADUATE.matcher(sentence).find() && !GRADUATE.matcher(sentence).find();
    }

    /**
     * 대학원생만 받는 정책인가. 대상 글을 '및 · 또는 · 쉼표'로 나눠 모두 대학원 이야기일 때만 그렇다.
     * "대학(원)생", "대학원생 및 학부생", "석사과정 입학 예정자"는 대학생도 되므로 아니다.
     */
    static boolean graduateOnly(String targetText) {
        if (targetText == null || targetText.contains("예정") || targetText.contains("진학") || targetText.contains("희망")) {
            return false;
        }
        List<String> parts = Stream.of(targetText.replaceAll("석\\s*[·ㆍ・,/]\\s*박사", "석박사")
                        .split("[,/·ㆍ・()]|\\s(및|또는|혹은|등|이나)(\\s|$)|(와|과)\\s"))
                .map(String::strip).filter(t -> !t.isEmpty()).toList();
        return !parts.isEmpty() && parts.stream().allMatch(t -> GRADUATE.matcher(t).find() && !t.contains("학부") && !t.contains("대학생"));
    }

    private static final Pattern UNDERGRADUATE = Pattern.compile("대학생|대학교|학년");
    private static final Pattern GRADUATE = Pattern.compile("대학원|석사|박사");

    boolean excluded() {
        return level == Level.EXCLUDED;
    }

    boolean mismatch() {
        return level == Level.MISMATCH;
    }

    boolean match() {
        return level == Level.MATCH;
    }

    /** '그 밖의 특정 대상'은 낱말 목록이 없으므로 카드의 대상 글에 있는 낱말이 모두 문장에 나와야 한다. 예: "전세사기 피해자" */
    private static boolean says(String sentence, String targetText) {
        if (sentence.isEmpty() || targetText == null) {
            return false;
        }
        String s = sentence.replaceAll("\\s+", "");
        List<String> words = List.of(targetText.split("[^\\p{L}\\p{N}]+")).stream()
                .filter(w -> w.length() >= 2 && !GENERIC.contains(w)).map(w -> w.length() > 3 ? w.substring(0, 3) : w).toList();
        return !words.isEmpty() && words.stream().allMatch(s::contains);
    }

    private static final Set<String> GENERIC = Set.of("청년", "대상", "대상자", "거주", "거주자", "해당", "이상", "이하", "미만", "소지자",
            "지원자", "사람", "피해자", "예정자", "가구", "가구원", "본인", "국민", "채용", "응시자");

    /** 고른 취업 상태 → 흔한 대상. */
    static Set<CardTarget> ofJob(String job) {
        Set<CardTarget> out = EnumSet.noneOf(CardTarget.class);
        if (job != null) {
            switch (job) {
                case "0013001", "0013007", "0013005" -> out.add(CardTarget.WORKER);
                case "0013002", "0013004", "0013006" -> out.add(CardTarget.FOUNDER);
                case "0013008" -> out.add(CardTarget.FARMER);
                default -> { }
            }
        }
        return out;
    }
}
