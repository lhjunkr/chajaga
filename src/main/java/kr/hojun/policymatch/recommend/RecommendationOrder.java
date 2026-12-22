package kr.hojun.policymatch.recommend;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 추천 순서 규칙. DB · 시계 없이 값만으로 정하므로 같은 입력이면 항상 같은 순서다.
 *
 *  1. 자격 확실성: 직접 확인할 것이 없는 정책 먼저
 *  2. 신청 경로가 없는 정책은 같은 확실성 안에서 뒤로
 *  3. 마감이 오늘부터 7일 이내면 먼저(7일째 포함)
 *  4. 검증된 1년 금액이 큰 순(미상은 뒤)
 *  5. 마감 이른 순(상시는 뒤)
 *  6. 모두 같으면 매칭 결과 순서(인기순) — 안정 정렬이라 그대로 남는다
 *
 * 배경: docs/decisions.md D-039 · D-042 · D-046
 */
final class RecommendationOrder {

    static final int SIZE = 3;
    static final int SOON_DAYS = 7;

    private RecommendationOrder() {
    }

    static List<Candidate> sort(Collection<Candidate> candidates, LocalDate today) {
        return candidates.stream().sorted(comparator(today)).toList();
    }

    /** 1 ~ 5단계 비교 규칙. 문장으로 찾기가 '맞은 태그 수' 뒤에 이어 붙여 쓴다. */
    static Comparator<Candidate> comparator(LocalDate today) {
        return Comparator
                .comparing((Candidate c) -> !c.certain())
                .thenComparing(Candidate::noRoute)
                .thenComparing(c -> !soon(c.deadline(), today))
                .thenComparing(Candidate::annualKrw, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Candidate::deadline, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    static boolean soon(LocalDate deadline, LocalDate today) {
        return deadline != null && !deadline.isBefore(today) && !deadline.isAfter(today.plusDays(SOON_DAYS));
    }

    /** 정렬된 후보에서 위부터 3개. 이미 고른 것과 함께 받을 수 없거나 제목이 같은(앞에 붙은 연도는 빼고 비교) 정책은 건너뛴다. */
    static List<Candidate> pick(List<Candidate> sorted, List<Relation> relations) {
        List<Candidate> picked = new ArrayList<>();
        Set<String> titles = new HashSet<>();
        for (Candidate c : sorted) {
            if (picked.size() == SIZE) {
                break;
            }
            boolean exclusive = picked.stream().anyMatch(p -> relations.stream().anyMatch(r ->
                    r.type() == Relation.Type.EXCLUSIVE && r.connects(p.policy().id(), c.policy().id())));
            if (!exclusive && titles.add(c.policy().title().replaceAll("\\s+", "").replaceFirst("^\\[?20\\d\\d년?]?", ""))) {
                picked.add(c);
            }
        }
        return picked;
    }
}
