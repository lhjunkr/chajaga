package kr.hojun.policymatch.guide;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 근거 · 숫자 · 금액 비교 도구 (D-039 ②). 검증기 · 이중 추출이 같이 쓴다.
 *
 * 기준 구현: scripts/guide-gold-build.py 의 squeeze() · numbers() · money() 와
 *            scripts/guide-validate.py 의 haystack() · strip_labels() · clean_evidence() · evidence_ok() · region() · overlaps().
 * 정답 세트가 파이썬 함수로 검사를 통과했으므로 Java 도 한 글자도 다르지 않아야 한다 → GuideValidatorTest 가 104건으로 비교.
 *
 * 파이썬과 맞춘 점: 공백은 파이썬 str.isspace() 기준(GuideText.isPythonSpace) · 숫자는 유니코드 숫자(\p{Nd}) ·
 * 글자 수는 코드 포인트 · 금액 반올림은 파이썬 round()(짝수 쪽 반올림).
 */
public final class GuideEvidence {

    /** 파이썬 정규식 \s 와 같은 글자들(자바 \s 는 ASCII 6글자뿐이라 따로 적는다). */
    private static final String PY_SPACE = "[\\s\\x1C-\\x1F\\x85\\xA0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]";
    private static final Pattern THOUSANDS = Pattern.compile("(?<=\\p{Nd}),(?=\\p{Nd}{3})");
    private static final Pattern DIGITS = Pattern.compile("\\p{Nd}+");
    private static final Pattern MONEY = Pattern.compile("(\\p{Nd}+(?:\\.\\p{Nd}+)?)" + PY_SPACE + "*(만" + PY_SPACE + "*원|원)");
    /** 근거 줄 앞의 AI 입력 칸 이름 '[신청 방법]' — GuideInput.FIELDS 의 이름 그대로(한 곳에서 관리). */
    private static final Pattern LABEL_LINE = Pattern.compile("^" + PY_SPACE + "*\\[(?:"
            + GuideInput.FIELDS.stream().map(f -> Pattern.quote(f.label())).collect(Collectors.joining("|"))
            + ")\\]" + PY_SPACE + "*");

    /** 이보다 짧은 근거(공백 제거 후 글자 수)는 근거로 보지 않는다. */
    static final int MIN_EVIDENCE = 2;

    private GuideEvidence() {
    }

    /** 정규화 후 공백을 모두 지운 글. 근거 일치는 이 형태끼리 '포함'으로 본다. */
    public static String squeeze(String text) {
        String t = GuideText.normalize(text);
        StringBuilder out = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!GuideText.isPythonSpace(c)) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** 근거를 찾을 원문 = AI 입력 칸들(정규화 + 안내 문구 제거)을 공백 없이 이어 붙인 글. */
    public static String haystack(Map<String, String> columns) {
        StringBuilder sb = new StringBuilder();
        for (GuideInput.Field f : GuideInput.FIELDS) {
            sb.append(squeeze(GuideText.aiInput(columns.get(f.column()))));
        }
        return sb.toString();
    }

    /** 근거 각 줄 앞의 '[칸 이름]' 을 뗀다(12/12 파일럿: 모델이 입력의 칸 이름을 근거에 함께 복사). */
    static String stripLabels(String evidence) {
        String[] lines = GuideText.normalize(evidence).split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(LABEL_LINE.matcher(lines[i]).replaceFirst(""));
        }
        return sb.toString();
    }

    /** 비교용 근거 = 칸 이름 떼기 → 공백 제거. */
    static String clean(String evidence) {
        return squeeze(stripLabels(evidence));
    }

    /**
     * 근거 검사. 칸 이름만 있던 근거('[제목]' 한 줄)는 떼면 비므로 버린다.
     * 남은 근거가 1개 이상이고, 모두 MIN_EVIDENCE 글자 이상이며 원문 안에 있어야 통과.
     */
    static boolean evidenceOk(List<String> evidences, String haystack) {
        boolean any = false;
        for (String e : evidences) {
            String c = clean(e);
            if (c.isEmpty()) {
                continue;
            }
            any = true;
            if (GuideText.length(c) < MIN_EVIDENCE || !haystack.contains(c)) {
                return false;
            }
        }
        return any;
    }

    /** 글에 나온 숫자(천 단위 쉼표 무시 · 앞의 0 무시). '2027.03.31' 과 '2027년 3월 31일' 은 같은 숫자 집합. */
    public static Set<String> numbers(String text) {
        String t = THOUSANDS.matcher(GuideText.normalize(text)).replaceAll("");
        Set<String> out = new LinkedHashSet<>();
        Matcher m = DIGITS.matcher(t);
        while (m.find()) {
            out.add(new BigInteger(m.group()).toString());
        }
        return out;
    }

    /** 글에 나온 금액(원): '10만원' → 100000, '39,840원' → 39840. */
    public static Set<Long> money(String text) {
        String t = THOUSANDS.matcher(GuideText.normalize(text)).replaceAll("");
        Set<Long> out = new LinkedHashSet<>();
        Matcher m = MONEY.matcher(t);
        while (m.find()) {
            BigDecimal n = new BigDecimal(m.group(1));
            if (m.group(2).startsWith("만")) {
                n = n.multiply(BigDecimal.valueOf(10_000));
            }
            out.add(n.setScale(0, RoundingMode.HALF_EVEN).longValue());
        }
        return out;
    }

    /**
     * 근거들이 원문에서 차지하는 위치 — 같은 글이 원문에 여러 번 나오면 나오는 곳 전부. 이중 추출 · 채점의 '같은 원문 부분' 판단.
     * 같은 문장이 '지원 내용'과 '추가 자격'에 두 번 있으면(예: 5195) 두 번의 추출이 서로 다른 쪽을 근거로 들 수 있다.
     */
    static BitSet region(List<String> evidences, String haystack) {
        BitSet pos = new BitSet();
        for (String e : evidences) {
            String c = clean(e);
            if (GuideText.length(c) < MIN_EVIDENCE) {
                continue;
            }
            for (int i = haystack.indexOf(c); i >= 0; i = haystack.indexOf(c, i + 1)) {
                pos.set(i, i + c.length());
            }
        }
        return pos;
    }

    /** 두 위치 집합이 짧은 쪽의 절반 이상 겹치면 같은 원문 부분. */
    static boolean overlaps(BitSet a, BitSet b) {
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        BitSet both = (BitSet) a.clone();
        both.and(b);
        return both.cardinality() * 2 >= Math.min(a.cardinality(), b.cardinality());
    }
}
