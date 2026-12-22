package kr.hojun.policymatch.guide;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가이드 배치의 DB 읽기 · 쓰기 (V17). PolicyStore 와 같이 JdbcTemplate 으로 SQL 을 그대로 쓴다.
 *
 * 대상 = 활성 · 숨김 아님 · 청소년만 받는 정책 제외(max_age 1~17, D-041 ① 만 18세 이상) — 12/12 파일럿 모집단과 같은 조건.
 */
@Repository
public class GuideStore {

    public static final String TARGET_WHERE = "p.active = TRUE AND p.hidden = FALSE AND COALESCE(p.max_age, 0) NOT BETWEEN 1 AND 17";

    private static final String COLUMNS = GuideInput.FIELDS.stream()
            .map(f -> "p." + f.column()).collect(Collectors.joining(", "));

    private static final String UPSERT_GUIDE = """
            INSERT INTO guide (policy_id, source_hash, status, fail_reason, model, model_version, prompt_version,
                               raw_output, prompt_tokens, output_tokens, run_id, generated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS src
            ON DUPLICATE KEY UPDATE
                source_hash = src.source_hash, status = src.status, fail_reason = src.fail_reason,
                model = src.model, model_version = src.model_version, prompt_version = src.prompt_version,
                raw_output = src.raw_output, prompt_tokens = src.prompt_tokens, output_tokens = src.output_tokens,
                run_id = src.run_id, generated_at = src.generated_at
            """;

    private final JdbcTemplate jdbc;

    public GuideStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @param source 출처 코드(null 이면 전체) · @param limit 0 이면 전체(시험 실행은 5 · 20 등) */
    public List<GuideTarget> targets(String source, int limit) {
        StringBuilder sql = new StringBuilder("SELECT p.id, p.source, ").append(COLUMNS)
                .append(" FROM policy p WHERE ").append(TARGET_WHERE);
        List<Object> args = new ArrayList<>();
        if (source != null && !source.isBlank()) {
            sql.append(" AND p.source = ?");
            args.add(source);
        }
        sql.append(" ORDER BY p.id");
        if (limit > 0) {
            sql.append(" LIMIT ?");
            args.add(limit);
        }
        return jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, String> columns = new LinkedHashMap<>();
            for (GuideInput.Field f : GuideInput.FIELDS) {
                columns.put(f.column(), rs.getString(f.column()));
            }
            return new GuideTarget(rs.getLong("id"), rs.getString("source"), columns);
        }, args.toArray());
    }

    /** 이미 만든 가이드(정책 id → 해시 · 상태 · 모델 · 프롬프트 판). 같은 원문 · 같은 판의 READY 는 다시 부르지 않는다. */
    public Map<Long, Existing> existing() {
        Map<Long, Existing> map = new HashMap<>();
        jdbc.query("SELECT policy_id, source_hash, status, model, prompt_version FROM guide", rs -> {
            map.put(rs.getLong(1), new Existing(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
        });
        return map;
    }

    /** 서류 사전(V17 document_master). */
    public List<DocumentDictionary.Entry> dictionary() {
        return jdbc.query("SELECT code, pattern FROM document_master ORDER BY id", (rs, i) ->
                new DocumentDictionary.Entry(rs.getString(1), Pattern.compile(rs.getString(2), Pattern.UNICODE_CHARACTER_CLASS)));
    }

    /**
     * 정책 1건의 가이드를 통째로 바꾼다. 칸 · 서류 행은 지우고 다시 넣는다(새 추출이면 이전 검수 · 신고는 맞지 않음).
     *
     * 격리 수준 READ COMMITTED (12/14 운영 시험 5건 중 1건 교착 → 수정):
     * 기본값 REPEATABLE READ 에서는 없는 행을 지우는 DELETE 도 그 자리의 '빈 구간'을 잠근다(갭 락).
     * 새 가이드는 id 가 모두 맨 끝이라 스레드 여러 개가 같은 빈 구간을 잠근 채 서로의 INSERT 를 기다려 교착이 난다.
     * READ COMMITTED 는 갭 락을 쓰지 않는다. 이 트랜잭션은 자기가 쓴 행만 다시 읽으므로 읽기 일관성 차이는 영향이 없다.
     * 그래도 남는 드문 교착은 GuideGenerator 가 다시 시도한다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(GuideRecord r) {
        jdbc.update(UPSERT_GUIDE, r.policyId(), r.sourceHash(), r.status(), cut(r.failReason(), 200), r.model(),
                cut(r.modelVersion(), 80), r.promptVersion(), r.rawOutput(), r.promptTokens(), r.outputTokens(),
                r.runId(), Timestamp.valueOf(r.generatedAt()));
        Long guideId = jdbc.queryForObject("SELECT id FROM guide WHERE policy_id = ?", Long.class, r.policyId());
        jdbc.update("DELETE FROM guide_field WHERE guide_id = ?", guideId);
        jdbc.update("DELETE FROM guide_document WHERE guide_id = ?", guideId);
        if (!r.fields().isEmpty()) {
            jdbc.batchUpdate("INSERT INTO guide_field (guide_id, field, status, reasons, value_json) VALUES (?, ?, ?, ?, ?)",
                    r.fields(), r.fields().size(), (ps, f) -> {
                        ps.setLong(1, guideId);
                        ps.setString(2, f.field());
                        ps.setString(3, f.status());
                        ps.setString(4, cut(f.reasons(), 200));
                        ps.setString(5, f.valueJson());
                    });
        }
        if (!r.documents().isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO guide_document (guide_id, seq, document_code, raw_name, options, doc_condition, evidence)
                    VALUES (?, ?, ?, ?, ?, ?, ?)""", r.documents(), r.documents().size(), (ps, d) -> {
                ps.setLong(1, guideId);
                ps.setInt(2, d.seq());
                ps.setString(3, d.code());
                ps.setString(4, cut(d.rawName(), 300));
                ps.setString(5, cut(d.options(), 300));
                ps.setString(6, cut(d.condition(), 300));
                ps.setString(7, d.evidence());
            });
        }
    }

    public long startRun(String model, String promptVersion, int targetCount, String note) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO guide_run (started_at, status, model, prompt_version, target_count, note) VALUES (?, 'RUNNING', ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setString(2, model);
            ps.setString(3, promptVersion);
            ps.setInt(4, targetCount);
            ps.setString(5, cut(note, 300));
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    public void updateRun(long runId, Counts c) {
        jdbc.update("""
                UPDATE guide_run SET skipped_count = ?, ready_count = ?, failed_count = ?, prompt_tokens = ?, output_tokens = ?
                WHERE id = ?""", c.skipped(), c.ready(), c.failed(), c.promptTokens(), c.outputTokens(), runId);
    }

    public void finishRun(long runId, String status, Counts c, BigDecimal costUsd, String note) {
        updateRun(runId, c);
        jdbc.update("UPDATE guide_run SET status = ?, finished_at = ?, cost_usd = ?, note = COALESCE(?, note) WHERE id = ?",
                status, Timestamp.valueOf(LocalDateTime.now()), costUsd, cut(note, 300), runId);
    }

    /** 앱이 실행 중에 꺼지면(배포 등) RUNNING 이 남는다 → 기동 때 STOPPED 로. 다시 실행하면 READY 는 건너뛰고 이어서 한다. */
    public int stopLeftoverRuns() {
        return jdbc.update("UPDATE guide_run SET status = 'STOPPED', finished_at = ?, note = '앱 재시작으로 중단' WHERE status = 'RUNNING'",
                Timestamp.valueOf(LocalDateTime.now()));
    }

    public Optional<Map<String, Object>> latestRun() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM guide_run ORDER BY id DESC LIMIT 1");
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 확인용 요약: 가이드 상태별 수 · 칸별 판정 수(READY 가이드만) · 대상 수. */
    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("targets", jdbc.queryForObject("SELECT COUNT(*) FROM policy p WHERE " + TARGET_WHERE, Integer.class));
        Map<String, Integer> guides = new LinkedHashMap<>();
        jdbc.query("SELECT status, COUNT(*) FROM guide GROUP BY status ORDER BY status", rs -> {
            guides.put(rs.getString(1), rs.getInt(2));
        });
        out.put("guides", guides);
        Map<String, Map<String, Integer>> fields = new LinkedHashMap<>();
        jdbc.query("""
                SELECT f.field, f.status, COUNT(*) FROM guide_field f JOIN guide g ON g.id = f.guide_id
                WHERE g.status = 'READY' GROUP BY f.field, f.status ORDER BY f.field, f.status""", rs -> {
            fields.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put(rs.getString(2), rs.getInt(3));
        });
        out.put("fields", fields);
        return out;
    }

    static String cut(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max - 1) + "…";
    }

    public record Existing(String sourceHash, String status, String model, String promptVersion) {
    }

    public record Counts(int skipped, int ready, int failed, long promptTokens, long outputTokens) {
    }
}
