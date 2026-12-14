package kr.hojun.policymatch.guide;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 정책 1건의 가이드 저장 단위 (V17 guide + guide_field 13행 + guide_document N행).
 *
 * @param status     READY(검증까지 끝남, 칸별 판정은 fields) · FAILED(쓸 결과 없음 — 다음 실행에서 다시)
 * @param failReason FAILED 일 때 사유(API_429 · FINISH_MAX_TOKENS · FORMAT_JSON · FORMAT …)
 * @param rawOutput  AI 응답 JSON 글. JSON 이 아니면 null(검증기 · 채점기를 바꾸면 이것으로 다시 판정)
 */
public record GuideRecord(long policyId, String sourceHash, String status, String failReason, String model,
                          String modelVersion, String promptVersion, String rawOutput, int promptTokens,
                          int outputTokens, Long runId, LocalDateTime generatedAt, List<FieldRow> fields,
                          List<DocumentRow> documents) {

    public GuideRecord {
        fields = List.copyOf(fields);
        documents = List.copyOf(documents);
    }

    /** guide_field 1행. status = FieldStatus 이름, reasons = 걸린 사유 전부(쉼표), valueJson = 그 칸의 AI 출력. */
    public record FieldRow(String field, String status, String reasons, String valueJson) {
    }

    /** guide_document 1행. code = 서류 사전 연결 결과(없으면 null). */
    public record DocumentRow(int seq, String code, String rawName, String options, String condition, String evidence) {
    }
}
