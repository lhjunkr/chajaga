package kr.hojun.policymatch.need;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import kr.hojun.policymatch.guide.GuideStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 필요 태그의 DB 읽기 · 쓰기 (V22). 대상은 가이드 배치와 같다(활성 · 숨김 아님 · 청소년 전용 제외).
 *
 * 배경: docs/decisions.md D-052
 */
@Repository
public class NeedStore {

    private static final String COLUMNS = NeedInput.FIELDS.stream()
            .map(f -> "p." + f.column()).collect(Collectors.joining(", "));

    private static final String UPSERT = """
            INSERT INTO policy_need (policy_id, source_hash, status, fail_reason, summary, model, prompt_version,
                                     prompt_tokens, output_tokens, run_id, generated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS src
            ON DUPLICATE KEY UPDATE
                source_hash = src.source_hash, status = src.status, fail_reason = src.fail_reason, summary = src.summary,
                model = src.model, prompt_version = src.prompt_version, prompt_tokens = src.prompt_tokens,
                output_tokens = src.output_tokens, run_id = src.run_id, generated_at = src.generated_at
            """;

    /** 사용자 후보 중 태그가 하나라도 맞는 정책 · 맞은 태그 수 · 요약. 정책 id · 태그 이름만 넘어온다(문장은 오지 않음). */
    private static final String TAGGED = """
            SELECT t.policy_id, COUNT(*) AS hits, n.summary
            FROM policy_need_tag t
            JOIN policy_need n ON n.policy_id = t.policy_id AND n.status = 'READY'
            WHERE t.policy_id IN (:ids) AND t.need_tag IN (:tags)
            GROUP BY t.policy_id, n.summary
            """;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public NeedStore(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    /** @param limit 0 이면 전체(시험 실행은 30 등) */
    public List<NeedTarget> targets(int limit) {
        StringBuilder sql = new StringBuilder("SELECT p.id, ").append(COLUMNS)
                .append(" FROM policy p WHERE ").append(GuideStore.TARGET_WHERE).append(" ORDER BY p.id");
        List<Object> args = new ArrayList<>();
        if (limit > 0) {
            sql.append(" LIMIT ?");
            args.add(limit);
        }
        return jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, String> columns = new LinkedHashMap<>();
            for (NeedInput.Field f : NeedInput.FIELDS) {
                columns.put(f.column(), rs.getString(f.column()));
            }
            return new NeedTarget(rs.getLong("id"), columns);
        }, args.toArray());
    }

    /** 정책 id → 이미 만든 결과(해시 · 상태 · 모델 · 판). 같은 원문 · 같은 판의 READY 는 다시 부르지 않는다. */
    public Map<Long, Existing> existing() {
        Map<Long, Existing> map = new HashMap<>();
        jdbc.query("SELECT policy_id, source_hash, status, model, prompt_version FROM policy_need", rs -> {
            map.put(rs.getLong(1), new Existing(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
        });
        return map;
    }

    /** 정책 1건을 통째로 바꾼다. 격리 수준은 가이드 저장과 같은 이유(빈 구간 잠금 교착)로 READ COMMITTED. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(NeedRecord r) {
        jdbc.update(UPSERT, r.policyId(), r.sourceHash(), r.status(), cut(r.failReason(), 300), cut(r.summary(), 200),
                r.model(), r.promptVersion(), r.promptTokens(), r.outputTokens(), r.runId(),
                Timestamp.valueOf(r.generatedAt()));
        jdbc.update("DELETE FROM policy_need_tag WHERE policy_id = ?", r.policyId());
        if (!r.tags().isEmpty()) {
            jdbc.batchUpdate("INSERT INTO policy_need_tag (policy_id, need_tag) VALUES (?, ?)", r.tags(), r.tags().size(),
                    (ps, t) -> {
                        ps.setLong(1, r.policyId());
                        ps.setString(2, t.name());
                    });
        }
    }

    /** 문장으로 찾기 2단계: 자격이 맞는 정책(ids) 가운데 태그가 맞는 것. */
    public Map<Long, Tagged> tagged(Collection<Long> ids, Collection<NeedTag> tags) {
        Map<Long, Tagged> out = new HashMap<>();
        if (ids.isEmpty() || tags.isEmpty()) {
            return out;
        }
        MapSqlParameterSource params = new MapSqlParameterSource("ids", ids)
                .addValue("tags", tags.stream().map(Enum::name).toList());
        named.query(TAGGED, params, rs -> {
            out.put(rs.getLong(1), new Tagged(rs.getInt(2), rs.getString(3)));
        });
        return out;
    }

    public long startRun(String model, String promptVersion, int targetCount, String note) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO need_run (started_at, status, model, prompt_version, target_count, note) VALUES (?, 'RUNNING', ?, ?, ?, ?)",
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

    public void updateRun(long runId, GuideStore.Counts c) {
        jdbc.update("""
                UPDATE need_run SET skipped_count = ?, ready_count = ?, failed_count = ?, prompt_tokens = ?, output_tokens = ?
                WHERE id = ?""", c.skipped(), c.ready(), c.failed(), c.promptTokens(), c.outputTokens(), runId);
    }

    public void finishRun(long runId, String status, GuideStore.Counts c, BigDecimal costUsd, String note) {
        updateRun(runId, c);
        jdbc.update("UPDATE need_run SET status = ?, finished_at = ?, cost_usd = ?, note = COALESCE(?, note) WHERE id = ?",
                status, Timestamp.valueOf(LocalDateTime.now()), costUsd, cut(note, 300), runId);
    }

    public int stopLeftoverRuns() {
        return jdbc.update("UPDATE need_run SET status = 'STOPPED', finished_at = ?, note = '앱 재시작으로 중단' WHERE status = 'RUNNING'",
                Timestamp.valueOf(LocalDateTime.now()));
    }

    public Optional<Map<String, Object>> latestRun() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM need_run ORDER BY id DESC LIMIT 1");
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 확인용: 대상 수 · 상태별 수 · 태그별 정책 수 · 태그가 하나도 없는 READY 수. */
    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("targets", jdbc.queryForObject("SELECT COUNT(*) FROM policy p WHERE " + GuideStore.TARGET_WHERE, Integer.class));
        Map<String, Integer> status = new LinkedHashMap<>();
        jdbc.query("SELECT status, COUNT(*) FROM policy_need GROUP BY status ORDER BY status", rs -> {
            status.put(rs.getString(1), rs.getInt(2));
        });
        out.put("needs", status);
        Map<String, Integer> tags = new LinkedHashMap<>();
        jdbc.query("SELECT need_tag, COUNT(*) FROM policy_need_tag GROUP BY need_tag ORDER BY COUNT(*) DESC", rs -> {
            tags.put(rs.getString(1), rs.getInt(2));
        });
        out.put("tags", tags);
        out.put("readyWithoutTag", jdbc.queryForObject("""
                SELECT COUNT(*) FROM policy_need n WHERE n.status = 'READY'
                AND NOT EXISTS (SELECT 1 FROM policy_need_tag t WHERE t.policy_id = n.policy_id)""", Integer.class));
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

    /** @param hits 문장의 태그 중 이 정책에 붙은 수 · @param summary 한 줄 요약 */
    public record Tagged(int hits, String summary) {
    }
}
