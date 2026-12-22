package kr.hojun.policymatch.question;

import java.util.Set;

/**
 * 질문을 만들 정책 1건.
 *
 * @param minAge      원본 나이 칸. 0(제한 없음) · 나이 칸이 없는 출처는 null
 * @param incomeLimit 원본의 연소득 상한(만원). 상한만 적힌 정책에만 있고 나머지는 null
 * @param sido        연결된 시도 코드. 매칭이 이미 확인하는 값
 */
record QuestionPolicy(long id, String title, String org, String description, String support, String qualification,
                      String incomeEtc, Long incomeLimit, String etc, Integer minAge, Integer maxAge, Set<String> sido) {
}
