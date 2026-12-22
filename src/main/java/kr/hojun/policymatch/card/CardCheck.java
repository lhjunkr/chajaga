package kr.hojun.policymatch.card;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.hojun.policymatch.region.SidoNames;
import tools.jackson.databind.JsonNode;

/**
 * AI 가 낸 카드를 원문과 맞춰 본다. DB · 네트워크 없이 값만으로 정한다.
 *
 *  - 금액 · 기간 · 요약의 숫자는 원문에 같은 숫자 + 단위로 있어야 한다. 다르면 그 칸만 버린다(신청 대상까지 버리면 거를 수 없게 된다).
 *  - 대상의 근거는 원문에 글자 그대로 있어야 하고(띄어쓰기 · 기호 무시), 근거나 제목에 그 대상의 낱말이 있어야 한다.
 *    맞지 않으면 targetChecked = false — 정책을 숨기지 않고 '대상 확인 필요'로 보인다.
 *  - 사는 지역은 AI 가 적은 지역 이름이 원문에 있을 때만 쓴다. 온통청년만 본다 — 지역 정책이 전국으로 등록된 것이 섞여 있다.
 *    채용 공고 · 임대주택 공고는 근무지 · 주택 위치가 적혀 있을 뿐 사는 곳 조건이 아니다.
 *
 * 배경: docs/decisions.md D-054
 */
public final class CardCheck {

    static final String SUMMARY_NUMBER = "SUMMARY_NUMBER";
    static final int MAX_SUMMARY = 120;
    static final int MAX_TEXT = 100;
    private static final String RESIDENCE_SOURCE = "youth";

    /** 숫자 + 바로 뒤 단위 한 글자(만 · 원 · 개 · % …). 단위까지 봐야 '20만'과 '20명'을 구분한다. */
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?[가-힣%]?");

    /** 대상 글이 사람으로 끝난다: "기업 및 청년" · "강사 지원자". 이런 사업은 개인도 신청한다. */
    private static final Pattern PERSON = Pattern.compile("(청년|개인|지원자|구직자|대학생|재학생|시민|주민|도민|사람|강사)( 등)?$|청년 및 기업");
    /** 근거에 청년 몫이 따로 적혔거나("청년 : 3년 참여 시 …") 강사처럼 개인을 뽑는 글. */
    private static final Pattern PERSON_RECRUIT = Pattern.compile("^청년\\s*[:：]|(강사|위원|서포터즈|참여자|교육생|수강생)\\s*(공개)?\\s*모집");

    /** '그 밖의 특정 대상'이라기에는 넓은 말: 졸업(예정)자 · 전공자 · 외지 청년. 거르지 않고 확인이 필요하다고 보인다. */
    private static final Pattern BROAD = Pattern.compile("졸업|전공|외지|타지|진로|희망|일반|누구나|학사");

    private static final Pattern OUTSIDER = Pattern.compile("외 ?(거주|타 ?지역)|외지 ?청년|타 ?지역 ?(거주 ?)?청년|타 ?시 ?·? ?도 ?청년|관외 ?(거주 ?)?(청년|대학생)");

    private CardCheck() {
    }

    static Result check(CardTargetPolicy policy, JsonNode out, String source, SidoNames sido) {
        String title = policy.columns().get("title");
        String summary = line(out, "summary");
        if (summary.isEmpty() || summary.length() > MAX_SUMMARY) {
            return Result.fail("SUMMARY_LENGTH_" + summary.length());
        }
        Set<CardKind> kinds = EnumSet.noneOf(CardKind.class);
        for (String k : names(out, "kinds")) {
            CardKind.of(k).ifPresent(kinds::add);
        }
        if (kinds.isEmpty()) {
            return Result.fail("KINDS_EMPTY");
        }
        List<String> dropped = new ArrayList<>();
        if (!numbersIn(summary, source)) {
            dropped.add(SUMMARY_NUMBER);
            summary = null;
        }
        String amount = numeric(line(out, "amount"), source, "AMOUNT_NUMBER", dropped);
        String period = numeric(line(out, "period"), source, "PERIOD_NUMBER", dropped);

        Set<CardTarget> targets = EnumSet.noneOf(CardTarget.class);
        for (String t : names(out, "targets")) {
            CardTarget.of(t).ifPresent(targets::add);
        }
        if (targets.contains(CardTarget.ANYONE) || targets.isEmpty()) {
            targets = EnumSet.of(CardTarget.ANYONE);   // 누구나 되는 정책이면 나머지는 우대 대상일 뿐이다
        }
        String evidence = line(out, "targetEvidence");
        String text = line(out, "targetText");
        boolean checked = checked(targets, evidence, text, title, source);
        if (!checked) {
            dropped.add("TARGET_EVIDENCE");
        }
        if (!text.isEmpty() && (text.length() > MAX_TEXT || !numbersIn(text, source))) {
            dropped.add("TARGET_TEXT_NUMBER");
            text = "";
        }
        return Result.ok(new PolicyCard(policy.policyId(), summary, kinds, amount, period, targets, blankToNull(text),
                blankToNull(evidence), checked,
                RESIDENCE_SOURCE.equals(policy.source()) ? residence(out, source, sido, dropped) : null), dropped);
    }

    /** 누구나면 근거가 필요 없다(대상을 좁히지 않으므로). 좁히는 대상은 모두 근거와 낱말이 맞아야 한다. */
    private static boolean checked(Set<CardTarget> targets, String evidence, String text, String title, String source) {
        if (targets.contains(CardTarget.ANYONE)) {
            return true;
        }
        if (targets.stream().allMatch(t -> t == CardTarget.ORGANIZATION)) {
            // 신청 절차가 없는 사업은 옮겨 적을 대상 문구가 없어 근거를 요구하지 않는다. 대신 대상이 사람으로 끝나면 믿지 않는다
            return !PERSON.matcher(text).find() && !PERSON_RECRUIT.matcher(evidence + " " + title).find();
        }
        if (targets.contains(CardTarget.OTHER_SPECIAL) && BROAD.matcher(text).find()) {
            return false;
        }
        if (squash(evidence).length() < 2 || !squash(source).contains(squash(evidence))) {
            return false;
        }
        return targets.stream().allMatch(t -> t.wordIn(evidence + " " + title));
    }

    private static String residence(JsonNode out, String source, SidoNames sido, List<String> dropped) {
        String name = line(out, "residence");
        if (name.isEmpty() || CardPrompts.NO_RESIDENCE.equals(name)) {
            return null;
        }
        Set<String> codes = sido.codesOf(name);
        if (OUTSIDER.matcher(line(out, "targetText") + " / " + line(out, "targetEvidence")).find()) {
            dropped.add("RESIDENCE_OUTSIDER");   // "대구 외 타지역 거주 청년": 그 지역 사람이 아니라 밖에 사는 사람을 부르는 사업
            return null;
        }
        String place = squash(line(out, "residencePlace"));
        if (codes.size() != 1 || place.length() < 2 || !squash(source).contains(place)) {
            dropped.add("RESIDENCE_PLACE");
            return null;
        }
        return codes.iterator().next();
    }

    private static String numeric(String text, String source, String reason, List<String> dropped) {
        if (text.chars().noneMatch(Character::isDigit)) {
            return null;   // "실비 지원"처럼 숫자가 없으면 원문과 맞춰 볼 값이 없다
        }
        if (text.length() > MAX_TEXT || !numbersIn(text, source)) {
            dropped.add(reason);
            return null;
        }
        return text;
    }

    /** 글 안의 모든 숫자(+ 단위 한 글자)가 원문에도 있는가. 쉼표 · 띄어쓰기는 무시하고, 더 큰 수의 일부는 다른 수로 본다. */
    public static boolean numbersIn(String text, String source) {
        String t = digits(text);
        String s = digits(source);
        Matcher m = NUMBER.matcher(t);
        while (m.find()) {
            if (!Pattern.compile("(?<![\\d.])" + Pattern.quote(m.group()) + (endsWithDigit(m.group()) ? "(?!\\d)" : ""))
                    .matcher(s).find()) {
                return false;
            }
        }
        return true;
    }

    private static boolean endsWithDigit(String s) {
        return Character.isDigit(s.charAt(s.length() - 1));
    }

    private static String digits(String s) {
        return s.replaceAll("(?<=\\d),(?=\\d)", "").replaceAll("\\s+", "");
    }

    /** 근거 비교용: 글자 · 숫자만 남긴다(글머리표 · 괄호 · 따옴표 차이를 무시). */
    public static String squash(String s) {
        return s == null ? "" : s.replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    private static String line(JsonNode out, String field) {
        JsonNode n = out.get(field);
        return n != null && n.isString() ? n.stringValue().replaceAll("\\s+", " ").strip() : "";
    }

    private static List<String> names(JsonNode out, String field) {
        List<String> list = new ArrayList<>();
        JsonNode arr = out.get(field);
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                if (n.isString()) {
                    list.add(n.stringValue());
                }
            }
        }
        return list;
    }

    private static String blankToNull(String s) {
        return s.isBlank() ? null : s;
    }

    /** @param card 성공하면 카드 · @param failReason 실패하면 이유 · @param dropped 버린 칸 */
    record Result(Optional<PolicyCard> card, String failReason, List<String> dropped) {

        static Result ok(PolicyCard card, List<String> dropped) {
            return new Result(Optional.of(card), null, dropped);
        }

        static Result fail(String reason) {
            return new Result(Optional.empty(), reason, List.of());
        }
    }
}
