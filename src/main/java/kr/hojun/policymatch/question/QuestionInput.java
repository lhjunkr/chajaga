package kr.hojun.policymatch.question;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 질문을 만들 정책 1건의 원문을 번호 붙인 문장으로 바꾼다. 공개 원문만 담는다. 사용자 입력이 들어갈 길이 없다.
 *
 * 배경: docs/decisions.md D-055
 */
final class QuestionInput {

    /** AI 에 보내는 글의 상한. 넘은 문장은 보내지 않고, 조건이면 '직접 확인하세요'로 간다. */
    static final int MAX_TEXT = 9000;

    private final List<Unit> units;
    private final String text;

    private QuestionInput(List<Unit> units, String text) {
        this.units = units;
        this.text = text;
    }

    static QuestionInput of(QuestionPolicy p) {
        List<Unit> units = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        add(units, seen, Field.QUALIFICATION, p.qualification());
        add(units, seen, Field.INCOME, p.incomeEtc());
        if (p.incomeLimit() != null) {
            add(units, seen, Field.INCOME, "연소득 " + p.incomeLimit() + "만원 이하");
        }
        add(units, seen, Field.DESCRIPTION, p.description());
        add(units, seen, Field.SUPPORT, p.support());
        add(units, seen, Field.ETC, p.etc());

        StringBuilder text = new StringBuilder("[제목] ").append(p.title()).append('\n');
        if (p.org() != null) {
            text.append("[주관 기관] ").append(p.org()).append('\n');
        }
        text.append("[정책 나이] ").append(age(p)).append("\n\n");
        for (Unit u : units) {
            String line = u.n() + " (" + u.field().label + ") " + u.text() + "\n";
            if (text.length() + line.length() > MAX_TEXT) {
                break;
            }
            text.append(line);
        }
        return new QuestionInput(units, text.toString());
    }

    /** 같은 문장이 여러 칸에 되풀이되면 앞 칸 하나만 둔다. */
    private static void add(List<Unit> units, Set<String> seen, Field field, String raw) {
        for (String s : ConditionText.split(raw)) {
            if (seen.add(s)) {
                units.add(new Unit(units.size() + 1, field, s));
            }
        }
    }

    private static String age(QuestionPolicy p) {
        if (p.minAge() == null && p.maxAge() == null) {
            return "제한 없음 또는 원문 참고";
        }
        return (p.minAge() == null ? "" : "만 " + p.minAge() + "세 이상 ") + (p.maxAge() == null ? "" : "만 " + p.maxAge() + "세 이하");
    }

    List<Unit> units() {
        return units;
    }

    /** AI 입력 글이자 해시 원본. */
    String text() {
        return text;
    }

    /** 자르기 전 문장까지 넣은 해시 원본. 보내지 않은 문장이 바뀌어도 다시 만든다. */
    String hashSource() {
        return text + "\n--\n" + units.stream().map(Unit::text).collect(Collectors.joining("\n"));
    }

    enum Field {
        QUALIFICATION("추가 자격"), INCOME("소득 조건"), DESCRIPTION("정책 설명"), SUPPORT("지원 내용"), ETC("기타 사항");

        final String label;

        Field(String label) {
            this.label = label;
        }

        /** 자격을 적는 칸인가. 이 칸의 문장은 제목줄이 아니면 모두 조건으로 본다. */
        boolean eligibility() {
            return this == QUALIFICATION || this == INCOME;
        }
    }

    record Unit(int n, Field field, String text) {
    }
}
