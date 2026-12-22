package kr.hojun.policymatch.card;

import java.util.Map;

/** 카드를 만들 정책 1건: id · 출처 · CardInput.FIELDS 칼럼 이름 → 원문 값. */
public record CardTargetPolicy(long policyId, String source, Map<String, String> columns) {
}
