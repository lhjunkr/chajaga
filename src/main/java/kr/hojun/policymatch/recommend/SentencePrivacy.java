package kr.hojun.policymatch.recommend;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 문장으로 찾기의 개인정보 규칙. 문장은 저장하지 않고, AI 로 보내기 전에 여기서 거른다.
 *
 *  1. 가리기: 이메일 → 주민등록번호 → 전화번호 순서(주민번호 13자리가 전화번호로 먼저 잡히지 않게). 화면(start.js)도 같은 규칙으로 먼저 가린다.
 *  2. 민감한 낱말(건강 · 심리 · 임신 등)이 있으면 AI 로 보내지 않는다. 건강 정보는 민감정보라 따로 동의를 받아야 하므로,
 *     동의 절차를 두는 대신 그 문장은 서버 안의 낱말 규칙으로만 찾는다.
 *
 * 배경: docs/decisions.md D-041 · D-052
 */
final class SentencePrivacy {

    static final int MAX_LENGTH = 200;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern RRN = Pattern.compile("(?<!\\d)\\d{6}\\s*[-–]?\\s*[1-8]\\d{6}(?!\\d)");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)(?:\\+?82[-.\\s]?0?|0)\\d{1,2}[-.\\s)]?\\d{3,4}[-.\\s]?\\d{4}(?!\\d)");

    private static final List<String> SENSITIVE = List.of(
            "건강", "질병", "질환", "병원", "치료", "의료", "진료", "수술", "입원", "약값",
            "우울", "불안", "공황", "심리", "정신", "마음이", "자살", "죽고", "트라우마", "중독",
            "장애", "경계선", "느린학습", "임신", "난임", "유산", "낙태", "성병", "에이즈");

    private SentencePrivacy() {
    }

    static String mask(String sentence) {
        String s = EMAIL.matcher(sentence).replaceAll("[이메일]");
        s = RRN.matcher(s).replaceAll("[주민번호]");
        return PHONE.matcher(s).replaceAll("[전화번호]");
    }

    /**
     * 두 글자 낱말은 띄어쓰기를 지우고 찾지 않는다. "혼자 살고"가 "자살"로 읽히는 것처럼 앞뒤 낱말이 붙어 다른 말이 되기 때문이다.
     */
    static boolean sensitive(String sentence) {
        String text = sentence.replaceAll("(혼자|각자)(?=살)", "$1 ");
        String squashed = text.replaceAll("\\s+", "");
        return SENSITIVE.stream().anyMatch(w -> (w.length() <= 2 ? text : squashed).contains(w));
    }
}
