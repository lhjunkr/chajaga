package kr.hojun.policymatch.card;

import java.time.LocalDateTime;
import java.util.List;

/** 정책 1건의 카드 결과(policy_card 1행). FAILED 면 card 는 null. dropped = 원문 확인에서 버린 칸. */
public record CardRecord(long policyId, String sourceHash, String status, String failReason, PolicyCard card,
                         List<String> dropped, String model, String promptVersion, int promptTokens, int outputTokens,
                         long runId, LocalDateTime generatedAt) {
}
