package kr.hojun.policymatch.guide;

import java.util.Map;

/**
 * 가이드를 만들 정책 1건: id · 출처 · AI 에 보낼 원문 칸(GuideInput.FIELDS 칼럼 이름 → 값).
 */
public record GuideTarget(long policyId, String source, Map<String, String> columns) {
}
