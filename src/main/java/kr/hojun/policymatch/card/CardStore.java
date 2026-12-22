package kr.hojun.policymatch.card;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
 * 정책 카드의 DB 읽기 · 쓰기 (V23). 대상은 가이드 배치와 같다(활성 · 숨김 아님 · 청소년 전용 제외).
 *
 * 배경: docs/decisions.md D-054
 */
@Repository
public class CardStore {

    private static final String COLUMNS = CardInput.FIELDS.stream()
            .map(f -> "p." + f.column()).collect(Collectors.joining(", "));

    private static final String UPSERT = """
            INSERT INTO policy_card (policy_id, source_hash, status, fail_reason, summary, kinds, amount_text, period_text,
                                     targets, target_text, target_evidence, target_checked, residence_sido, dropped,
                                     model, prompt_version, prompt_tokens, output_tokens, run_id, generated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS src
            ON DUPLICATE KEY UPDATE
                source_hash = src.source_hash, status = src.status, fail_reason = src.fail_reason, summary = src.summary,
                kinds = src.kinds, amount_text = src.amount_text, period_text = src.period_text, targets = src.targets,
                target_text = src.target_text, target_evidence = src.target_evidence, target_checked = src.target_checked,
                residence_sido = src.residence_sido, dropped = src.dropped, model = src.model,
                prompt_version = src.prompt_version, prompt_tokens = src.prompt_tokens, output_tokens = src.output_tokens,
                run_id = src.run_id, generated_at = src.generated_at
            """;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public CardStore(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    /**
     * @param limit 0 이면 전체. 시험 실행(30 · 100)은 출처 · 시기가 섞이도록 번호를 흩어서 고른다
     *              (번호순으로 앞을 자르면 한 출처만 나와 비용 · 품질 표본이 되지 못한다). 같은 limit 은 늘 같은 정책이다.
     */
    public List<CardTargetPolicy> targets(int limit) {
        String sql = "SELECT p.id, p.source, " + COLUMNS + " FROM policy p WHERE " + GuideStore.TARGET_WHERE
                + (limit > 0 ? " ORDER BY CRC32(p.id) LIMIT ?" : " ORDER BY p.id");
        Object[] args = limit > 0 ? new Object[] {limit} : new Object[0];
        return jdbc.query(sql, (rs, i) -> {
            Map<String, String> columns = new LinkedHashMap<>();
            for (CardInput.Field f : CardInput.FIELDS) {
                columns.put(f.column(), rs.getString(f.column()));
            }
            return new CardTargetPolicy(rs.getLong("id"), rs.getString("source"), columns);
        }, args);
    }

    /** 정책 id → 이미 만든 결과(해시 · 상태 · 모델 · 판). 같은 원문 · 같은 판의 READY 는 다시 부르지 않는다. */
    public Map<Long, Existing> existing() {
        Map<Long, Existing> map = new HashMap<>();
        jdbc.query("SELECT policy_id, source_hash, status, model, prompt_version FROM policy_card", rs -> {
            map.put(rs.getLong(1), new Existing(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
        });
        return map;
    }

    /** 정책 1건을 통째로 바꾼다. 격리 수준은 가이드 저장과 같은 이유(빈 구간 잠금 교착)로 READ COMMITTED. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(CardRecord r) {
        PolicyCard c = r.card();
        jdbc.update(UPSERT, r.policyId(), r.sourceHash(), r.status(), cut(r.failReason(), 300),
                c == null ? null : cut(c.summary(), 200), c == null ? null : json(c.kinds()),
                c == null ? null : cut(c.amount(), 200), c == null ? null : cut(c.period(), 200),
                c == null ? null : json(c.targets()), c == null ? null : cut(c.targetText(), 200),
                c == null ? null : cut(c.targetEvidence(), 600), c != null && c.targetChecked(),
                c == null ? null : c.residence(), r.dropped().isEmpty() ? null : cut(String.join(",", r.dropped()), 200),
                r.model(), r.promptVersion(), r.promptTokens(), r.outputTokens(), r.runId(),
                Timestamp.valueOf(r.generatedAt()));
    }

    /** 추천 후보의 카드. 아직 없거나 실패한 정책은 결과에 없다('대상 확인 필요'로 보인다). */
    public Map<Long, PolicyCard> cards(Collection<Long> ids) {
        Map<Long, PolicyCard> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        named.query("""
                SELECT policy_id, summary, kinds, amount_text, period_text, targets, target_text, target_evidence,
                       target_checked, residence_sido
                FROM policy_card WHERE status = 'READY' AND policy_id IN (:ids)""",
                new MapSqlParameterSource("ids", ids), rs -> {
                    out.put(rs.getLong("policy_id"), card(rs));
                });
        return out;
    }

    private static PolicyCard card(ResultSet rs) throws SQLException {
        return new PolicyCard(rs.getLong("policy_id"), rs.getString("summary"), read(CardKind.class, rs.getString("kinds")),
                rs.getString("amount_text"), rs.getString("period_text"), read(CardTarget.class, rs.getString("targets")),
                rs.getString("target_text"), rs.getString("target_evidence"), rs.getBoolean("target_checked"),
                rs.getString("residence_sido"));
    }

    /** 대상 정책 가운데 카드가 준비된 비율(0~1). 대상이 없으면 0. */
    public double coverage() {
        Double v = jdbc.queryForObject("""
                SELECT COALESCE(SUM(c.status = 'READY'), 0) / GREATEST(COUNT(*), 1)
                FROM policy p LEFT JOIN policy_card c ON c.policy_id = p.id WHERE\s""" + GuideStore.TARGET_WHERE, Double.class);
        return v == null ? 0 : v;
    }

    public long startRun(String model, String promptVersion, int targetCount, String note) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO card_run (started_at, status, model, prompt_version, target_count, note) VALUES (?, 'RUNNING', ?, ?, ?, ?)",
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
                UPDATE card_run SET skipped_count = ?, ready_count = ?, failed_count = ?, prompt_tokens = ?, output_tokens = ?
                WHERE id = ?""", c.skipped(), c.ready(), c.failed(), c.promptTokens(), c.outputTokens(), runId);
    }

    public void finishRun(long runId, String status, GuideStore.Counts c, BigDecimal costUsd, String note) {
        updateRun(runId, c);
        jdbc.update("UPDATE card_run SET status = ?, finished_at = ?, cost_usd = ?, note = COALESCE(?, note) WHERE id = ?",
                status, Timestamp.valueOf(LocalDateTime.now()), costUsd, cut(note, 300), runId);
    }

    public int stopLeftoverRuns() {
        return jdbc.update("UPDATE card_run SET status = 'STOPPED', finished_at = ?, note = '앱 재시작으로 중단' WHERE status = 'RUNNING'",
                Timestamp.valueOf(LocalDateTime.now()));
    }

    public Optional<Map<String, Object>> latestRun() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM card_run ORDER BY id DESC LIMIT 1");
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 확인용: 대상 수 · 준비된 비율 · 상태별 · 주는 것별 · 신청 대상별 수 · 원문 확인에서 버린 칸별 수. */
    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("targets", jdbc.queryForObject("SELECT COUNT(*) FROM policy p WHERE " + GuideStore.TARGET_WHERE, Integer.class));
        out.put("coverage", coverage());
        out.put("cards", counts("SELECT status, COUNT(*) FROM policy_card GROUP BY status ORDER BY status"));
        out.put("kinds", counts(exploded("kinds")));
        out.put("whoCanApply", counts(exploded("targets")));
        out.put("targetUnchecked", jdbc.queryForObject(
                "SELECT COUNT(*) FROM policy_card WHERE status = 'READY' AND target_checked = FALSE", Integer.class));
        out.put("residence", counts("SELECT residence_sido, COUNT(*) FROM policy_card WHERE residence_sido IS NOT NULL"
                + " GROUP BY residence_sido ORDER BY COUNT(*) DESC"));
        out.put("dropped", counts("SELECT dropped, COUNT(*) FROM policy_card WHERE dropped IS NOT NULL GROUP BY dropped"
                + " ORDER BY COUNT(*) DESC"));
        out.put("failReasons", counts("SELECT fail_reason, COUNT(*) FROM policy_card WHERE status = 'FAILED'"
                + " GROUP BY fail_reason ORDER BY COUNT(*) DESC"));
        return out;
    }

    /** JSON 배열 칼럼을 값마다 한 행으로 펴서 센다. */
    private static String exploded(String column) {
        return "SELECT j.v, COUNT(*) FROM policy_card c, JSON_TABLE(c." + column
                + ", '$[*]' COLUMNS (v VARCHAR(30) PATH '$')) j WHERE c.status = 'READY' GROUP BY j.v ORDER BY COUNT(*) DESC";
    }

    private Map<String, Integer> counts(String sql) {
        Map<String, Integer> map = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            map.put(rs.getString(1), rs.getInt(2));
        });
        return map;
    }

    /** 닫힌 목록의 이름만 들어가므로 따옴표 처리가 필요 없다. */
    private static String json(Collection<? extends Enum<?>> values) {
        return values.stream().map(v -> "\"" + v.name() + "\"").collect(Collectors.joining(",", "[", "]"));
    }

    private static <E extends Enum<E>> Set<E> read(Class<E> type, String json) {
        Set<E> out = EnumSet.noneOf(type);
        if (json != null) {
            for (E v : type.getEnumConstants()) {
                if (json.contains("\"" + v.name() + "\"")) {
                    out.add(v);
                }
            }
        }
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
}
