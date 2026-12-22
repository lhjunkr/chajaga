package kr.hojun.policymatch.recommend;

import java.util.List;

/**
 * 신청 대상이 달라 추천에서 뺀 정책. 화면은 건수와 '보기'를 보인다.
 *
 * @param count 뺀 정책 수
 * @param items 앞에서 {@link #MAX_ITEMS}건
 */
public record Excluded(int count, List<Item> items) {

    static final int MAX_ITEMS = 50;

    static Excluded of(List<Item> all) {
        return new Excluded(all.size(), all.stream().limit(MAX_ITEMS).toList());
    }

    /** @param target 누구만 신청할 수 있는가. 예: "장애인", "충남 거주자" */
    public record Item(long policyId, String title, String target) {
    }
}
