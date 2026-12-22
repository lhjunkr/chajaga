package kr.hojun.policymatch.need;

import java.time.LocalDateTime;
import java.util.List;

/** 정책 1건의 태그 결과(policy_need 1행 + policy_need_tag 여러 행). FAILED 면 tags 는 비고 summary 는 null. */
public record NeedRecord(long policyId, String sourceHash, String status, String failReason, String summary,
                         List<NeedTag> tags, String model, String promptVersion, int promptTokens, int outputTokens,
                         long runId, LocalDateTime generatedAt) {
}
