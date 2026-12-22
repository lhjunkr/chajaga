package kr.hojun.policymatch.question;

import java.util.List;

/**
 * 정책 하나의 자격 질문.
 *
 * @param types     신청 유형(원문 순서). 나뉘지 않으면 빈 목록
 * @param questions 묻는 순서
 * @param direct    질문에 연결하지 못한 조건 문장(원문 그대로)
 *
 * 배경: docs/decisions.md D-055
 */
public record PolicyQuestions(List<String> types, List<Question> questions, List<Direct> direct) {

    public enum Outcome {
        OK, HARD, ASK
    }

    public enum Topic {
        NONE, NOT_WORKING, WORKING
    }

    /**
     * @param choices 하나만 해당하면 되는 조건의 보기. 아니면 빈 목록
     * @param types   이 질문이 걸리는 유형. 빈 목록이면 모든 유형
     * @param minAge  이 나이부터 적용. 제한이 없으면 null
     */
    public record Question(String question, Outcome yes, Outcome no, Outcome unknown, String evidence, List<String> choices,
                           List<String> types, Integer minAge, Integer maxAge, Topic topic) {

        boolean common() {
            return types.isEmpty();
        }

        boolean canBlock() {
            return yes == Outcome.HARD || no == Outcome.HARD;
        }
    }

    /** @param types 검사에서 떨어진 질문이 걸리던 유형. 그 유형은 이 문장까지 봐야 맞는지 안다 */
    public record Direct(String sentence, String reason, List<String> types) {
    }
}
