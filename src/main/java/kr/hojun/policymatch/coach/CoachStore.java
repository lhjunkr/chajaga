package kr.hojun.policymatch.coach;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import kr.hojun.policymatch.coach.CoachResponse.Document;
import kr.hojun.policymatch.coach.CoachResponse.DocumentLink;
import kr.hojun.policymatch.coach.CoachResponse.Item;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.guide.GuideField;
import kr.hojun.policymatch.job.JobStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 신청 안내에 쓰는 가이드 값 읽기. 검증 통과(PASS) · 검수에서 거절되지 않음 · 칸 스위치 · 출처 스위치가 모두 맞는 칸만 읽는다.
 * 조건을 SQL 하나에 두어, 꺼진 칸의 AI 문구가 응답에 실릴 길을 없앤다.
 *
 * 배경: docs/decisions.md D-040 · D-041 · D-044
 */
@Repository
class CoachStore {

    private static final String SHOWN_FIELDS = """
            SELECT f.field, f.value_json
            FROM policy p
            JOIN guide g ON g.policy_id = p.id AND g.status = 'READY'
            JOIN guide_field f ON f.guide_id = g.id AND f.status = 'PASS' AND f.review_status <> 'REJECTED'
            JOIN display_switch fs ON fs.scope = CONCAT('field:', f.field) AND fs.enabled = TRUE
            JOIN display_switch ss ON ss.scope = CONCAT('source:', p.source) AND ss.enabled = TRUE
            WHERE p.id = ?
            """;

    private static final String DOCUMENTS = """
            SELECT d.document_code, d.raw_name, d.options, d.doc_condition, d.shared_use_skip,
                   m.canonical_name, m.doc_class, m.issuer, m.is_sensitive,
                   IF(m.reviewed_at IS NULL, NULL, m.issue_url) AS issue_url
            FROM guide g JOIN guide_document d ON d.guide_id = g.id
            LEFT JOIN document_master m ON m.code = d.document_code
            WHERE g.policy_id = ? ORDER BY d.seq
            """;

    /** 상세 페이지 조회(PolicyPageRow)에 없는 원문 칸. */
    record Extra(String requiredDocuments, String etcMatters, boolean sensitive) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    CoachStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Optional<Extra> extra(long policyId) {
        return jdbc.query("SELECT required_documents, etc_matters, is_sensitive FROM policy WHERE id = ?", (rs, i) ->
                new Extra(rs.getString(1), rs.getString(2), rs.getBoolean(3)), policyId).stream().findFirst();
    }

    List<String> sidoCodes(long policyId) {
        return jdbc.queryForList("SELECT sido FROM policy_sido WHERE policy_id = ? ORDER BY sido", String.class, policyId);
    }

    /** 신청할 수 있는 취업 상태. '제한없음'이 있거나 적히지 않았으면 빈 목록. */
    List<String> jobCodes(long policyId) {
        List<String> codes = jdbc.queryForList("SELECT job_code FROM policy_job WHERE policy_id = ? ORDER BY job_code", String.class, policyId);
        return codes.contains(JobStatus.UNLIMITED_CODE) ? List.of() : codes;
    }

    /** 보여 줄 수 있는 칸 → AI 출력. */
    Map<GuideField, JsonNode> shownFields(long policyId) {
        Map<GuideField, JsonNode> out = new LinkedHashMap<>();
        jdbc.query(SHOWN_FIELDS, rs -> {
            String value = rs.getString("value_json");
            if (value != null) {
                out.put(GuideField.ofKey(rs.getString("field")), json.readTree(value));
            }
        }, policyId);
        return out;
    }

    List<Document> documents(long policyId) {
        return jdbc.query(DOCUMENTS, (rs, i) -> {
            String name = rs.getString("canonical_name");
            return new Document(rs.getString("document_code"), name == null ? rs.getString("raw_name") : name,
                    rs.getString("doc_class"), rs.getString("issuer"), rs.getString("issue_url"),
                    blankToNull(rs.getString("options")), blankToNull(rs.getString("doc_condition")),
                    rs.getBoolean("shared_use_skip"), rs.getBoolean("is_sensitive"));
        }, policyId);
    }

    /** 서류 원문에 글자 그대로 나오는 사전 이름과 발급처. 사전에 주소가 없는 서류는 넣지 않는다. */
    List<DocumentLink> documentLinks(String documents) {
        if (documents == null) {
            return List.of();
        }
        String text = documents.replaceAll("\\s+", "");
        Set<String> seen = new HashSet<>();   // "주민등록등본"과 "주민등록 등본"은 같은 이름이다
        List<DocumentLink> out = new ArrayList<>();
        jdbc.query("SELECT canonical_name, aliases, doc_class, issuer, issue_url FROM document_master WHERE issue_url IS NOT NULL ORDER BY id", rs -> {
            String aliases = rs.getString("aliases");
            for (String name : (rs.getString("canonical_name") + (aliases == null ? "" : "|" + aliases)).split("\\|")) {
                String squeezed = name.replaceAll("\\s+", "");
                if (!squeezed.isEmpty() && text.contains(squeezed) && seen.add(squeezed)) {
                    out.add(new DocumentLink(name.strip(), rs.getString("doc_class"), rs.getString("issuer"), rs.getString("issue_url")));
                }
            }
        });
        return out;
    }

    static Set<ApplyMode> modes(JsonNode field) {
        return field == null ? Set.of() : strings(field.path("values")).stream()
                .flatMap(v -> ApplyMode.parse(v).stream()).collect(Collectors.toUnmodifiableSet());
    }

    /** 칸마다 다른 모양(하나 · 목록 · 혜택 한 줄)을 항목 목록 하나로 맞춘다. */
    static List<Item> items(GuideField field, JsonNode node) {
        List<Item> out = new ArrayList<>();
        for (JsonNode n : node.isArray() ? node : List.of(node)) {
            String value = switch (field) {
                case BENEFIT -> n.path("summary").asString("");
                case APPLY_MODE -> modes(n).stream().sorted().map(ApplyMode::label).collect(Collectors.joining(", "));
                default -> n.path("value").asString("");
            };
            if (!value.isBlank()) {
                out.add(new Item(value, strings(n.path("evidence")), blankToNull(n.path("pass").asString(""))));
            }
        }
        return out;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            out.add(n.asString(""));
        }
        return out;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
