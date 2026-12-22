package kr.hojun.policymatch.question;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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
import java.util.Set;
import kr.hojun.policymatch.guide.GuideStore;
import kr.hojun.policymatch.page.PolicyPageView;
import kr.hojun.policymatch.question.PolicyQuestions.Direct;
import kr.hojun.policymatch.question.PolicyQuestions.Outcome;
import kr.hojun.policymatch.question.PolicyQuestions.Question;
import kr.hojun.policymatch.question.PolicyQuestions.Topic;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 자격 질문의 DB 읽기 · 쓰기 (V24).
 *
 * 배경: docs/decisions.md D-055
 */
@Repository
public class QuestionStore {

    private static final String POLICY = """
            SELECT p.id, p.source, p.title, p.supervising_org, p.description, p.support_content, p.extra_qualification,
                   p.earn_etc_cn, p.earn_cnd_se_cd, p.earn_min_amt, p.earn_max_amt, p.etc_matters, p.min_age, p.max_age,
                   (SELECT GROUP_CONCAT(s.sido) FROM policy_sido s WHERE s.policy_id = p.id) AS sido
            FROM policy p WHERE\s""";
    /** 연소득 상한이 숫자 칸에만 적힌 정책. */
    private static final String INCOME_AMOUNT = "0043002";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    QuestionStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 순위 목록의 정책 가운데 지금 추천 대상인 것을 순위대로 limit 건. */
    List<QuestionPolicy> frequent(List<FrequentPolicies.Ref> refs, int limit) {
        Map<String, Long> ids = new HashMap<>();
        jdbc.query("SELECT p.source, p.policy_no, p.id FROM policy p WHERE " + GuideStore.TARGET_WHERE, rs -> {
            ids.put(rs.getString(1) + "\t" + rs.getString(2), rs.getLong(3));
        });
        List<QuestionPolicy> out = new ArrayList<>();
        for (FrequentPolicies.Ref ref : refs) {
            Long id = ids.get(ref.source() + "\t" + ref.policyNo());
            if (id != null && out.size() < limit) {
                find(id).ifPresent(out::add);
            }
        }
        return out;
    }

    /** 이미 질문을 만든 적이 있는 정책(매일 자동 실행이 원문이 바뀐 것만 다시 만든다). */
    List<QuestionPolicy> known() {
        return jdbc.query(POLICY + GuideStore.TARGET_WHERE + " AND p.id IN (SELECT policy_id FROM policy_question_set) ORDER BY p.id",
                (rs, i) -> policy(rs));
    }

    List<QuestionPolicy> all() {
        return jdbc.query(POLICY + GuideStore.TARGET_WHERE + " ORDER BY p.id", (rs, i) -> policy(rs));
    }

    Optional<QuestionPolicy> find(long id) {
        return jdbc.query(POLICY + "p.id = ?", (rs, i) -> policy(rs), id).stream().findFirst();
    }

    private static QuestionPolicy policy(ResultSet rs) throws SQLException {
        boolean ages = PolicyPageView.AGE_SOURCES.contains(rs.getString("source"));
        long max = rs.getLong("earn_max_amt");
        boolean maxOnly = INCOME_AMOUNT.equals(rs.getString("earn_cnd_se_cd")) && max > 0 && rs.getLong("earn_min_amt") == 0;
        String sido = rs.getString("sido");
        return new QuestionPolicy(rs.getLong("id"), rs.getString("title"), rs.getString("supervising_org"), rs.getString("description"),
                rs.getString("support_content"), rs.getString("extra_qualification"), rs.getString("earn_etc_cn"), maxOnly ? max : null,
                rs.getString("etc_matters"), ages ? age(rs.getInt("min_age")) : null, ages ? age(rs.getInt("max_age")) : null,
                sido == null ? Set.of() : Set.of(sido.split(",")));
    }

    private static Integer age(int value) {
        return value == 0 ? null : value;
    }

    Map<Long, Existing> existing() {
        Map<Long, Existing> map = new HashMap<>();
        jdbc.query("SELECT policy_id, source_hash, status, model, prompt_version FROM policy_question_set", rs -> {
            map.put(rs.getLong(1), new Existing(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
        });
        return map;
    }

    /** 정책 1건의 질문을 통째로 바꾼다. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(long policyId, String hash, String failReason, PolicyQuestions q, List<String> dropped, String model,
                     String version, long promptTokens, long outputTokens, long runId) {
        jdbc.update("DELETE FROM policy_question_set WHERE policy_id = ?", policyId);   // 질문 · 문장은 외래 키로 함께 지워진다
        jdbc.update("""
                INSERT INTO policy_question_set (policy_id, source_hash, status, fail_reason, type_names, dropped, model, prompt_version,
                                                 prompt_tokens, output_tokens, run_id, generated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", policyId, hash, q == null ? "FAILED" : "READY", cut(failReason, 300),
                q == null ? null : json.writeValueAsString(q.types()), dropped.isEmpty() ? null : cut(String.join("\n", dropped), 3000),
                model, version, promptTokens, outputTokens, runId, Timestamp.valueOf(LocalDateTime.now()));
        if (q == null) {
            return;
        }
        int seq = 0;
        for (Question x : q.questions()) {
            jdbc.update("""
                    INSERT INTO policy_question (policy_id, seq, question, yes_result, no_result, unknown_result, evidence, choices,
                                                 type_names, min_age, max_age, topic)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", policyId, ++seq, x.question(), x.yes().name(), x.no().name(),
                    x.unknown().name(), x.evidence(), x.choices().isEmpty() ? null : json.writeValueAsString(x.choices()),
                    json.writeValueAsString(x.types()), x.minAge(), x.maxAge(), x.topic().name());
        }
        seq = 0;
        for (Direct d : q.direct()) {
            jdbc.update("INSERT INTO policy_question_direct (policy_id, seq, sentence, reason, type_names) VALUES (?, ?, ?, ?, ?)",
                    policyId, ++seq, d.sentence(), d.reason(), json.writeValueAsString(d.types()));
        }
    }

    /**
     * 화면에 보일 질문. 원문이 바뀐 뒤 아직 다시 만들지 않았으면(해시가 다르면) 돌려주지 않는다 — 옛 조건으로 묻지 않게.
     * 출처 스위치 · 질문 스위치가 꺼져 있어도 비운다.
     */
    public Optional<PolicyQuestions> shown(long policyId) {
        List<String[]> set = jdbc.query("""
                SELECT s.source_hash, s.type_names FROM policy_question_set s JOIN policy p ON p.id = s.policy_id
                JOIN display_switch q ON q.scope = 'screen:question' AND q.enabled = TRUE
                JOIN display_switch o ON o.scope = CONCAT('source:', p.source) AND o.enabled = TRUE
                WHERE s.policy_id = ? AND s.status = 'READY'""", (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, policyId);
        if (set.isEmpty() || !find(policyId).map(p -> QuestionGenerator.hash(QuestionInput.of(p))).orElse("").equals(set.get(0)[0])) {
            return Optional.empty();
        }
        return Optional.of(new PolicyQuestions(strings(set.get(0)[1]), questions(policyId), direct(policyId)));
    }

    private List<Question> questions(long policyId) {
        return jdbc.query("SELECT * FROM policy_question WHERE policy_id = ? ORDER BY seq", (rs, i) -> new Question(
                rs.getString("question"), Outcome.valueOf(rs.getString("yes_result")), Outcome.valueOf(rs.getString("no_result")),
                Outcome.valueOf(rs.getString("unknown_result")), rs.getString("evidence"), strings(rs.getString("choices")),
                strings(rs.getString("type_names")), rs.getObject("min_age", Integer.class), rs.getObject("max_age", Integer.class),
                Topic.valueOf(rs.getString("topic"))), policyId);
    }

    private List<Direct> direct(long policyId) {
        return jdbc.query("SELECT sentence, reason, type_names FROM policy_question_direct WHERE policy_id = ? ORDER BY seq",
                (rs, i) -> new Direct(rs.getString(1), rs.getString(2), strings(rs.getString(3))), policyId);
    }

    private List<String> strings(String array) {
        List<String> out = new ArrayList<>();
        if (array != null) {
            for (JsonNode n : json.readTree(array)) {
                out.add(n.asString(""));
            }
        }
        return out;
    }

    long startRun(String model, String version, int targets, String note) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO question_run (started_at, status, model, prompt_version, target_count, note) VALUES (?, 'RUNNING', ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setString(2, model);
            ps.setString(3, version);
            ps.setInt(4, targets);
            ps.setString(5, cut(note, 300));
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    void updateRun(long runId, String status, GuideStore.Counts c, BigDecimal costUsd, String note) {
        jdbc.update("""
                UPDATE question_run SET status = ?, skipped_count = ?, ready_count = ?, failed_count = ?, prompt_tokens = ?,
                       output_tokens = ?, cost_usd = ?, note = COALESCE(?, note), finished_at = IF(? = 'RUNNING', NULL, ?)
                WHERE id = ?""", status, c.skipped(), c.ready(), c.failed(), c.promptTokens(), c.outputTokens(), costUsd, cut(note, 300),
                status, Timestamp.valueOf(LocalDateTime.now()), runId);
    }

    int stopLeftoverRuns() {
        return jdbc.update("UPDATE question_run SET status = 'STOPPED', finished_at = ?, note = '앱 재시작으로 중단' WHERE status = 'RUNNING'",
                Timestamp.valueOf(LocalDateTime.now()));
    }

    Optional<Map<String, Object>> latestRun() {
        return jdbc.queryForList("SELECT * FROM question_run ORDER BY id DESC LIMIT 1").stream().findFirst();
    }

    /** 확인용: 상태별 정책 수 · 질문 수 · 직접 확인할 문장 수 · 버린 이유. */
    Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("policies", counts("SELECT status, COUNT(*) FROM policy_question_set GROUP BY status"));
        out.put("questions", jdbc.queryForObject("SELECT COUNT(*) FROM policy_question", Integer.class));
        out.put("policiesWithQuestions", jdbc.queryForObject("SELECT COUNT(DISTINCT policy_id) FROM policy_question", Integer.class));
        out.put("direct", counts("SELECT reason, COUNT(*) FROM policy_question_direct GROUP BY reason"));
        out.put("policiesWithDropped", jdbc.queryForObject("SELECT COUNT(*) FROM policy_question_set WHERE dropped IS NOT NULL", Integer.class));
        out.put("failReasons", counts("SELECT fail_reason, COUNT(*) FROM policy_question_set WHERE status = 'FAILED' GROUP BY fail_reason"));
        return out;
    }

    /** 검수용: 정책마다 질문 · 직접 확인할 문장. 스위치와 상관없이 저장된 그대로. */
    List<Map<String, Object>> review(Collection<Long> ids) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Long id : ids) {
            jdbc.query("SELECT type_names, dropped, status FROM policy_question_set WHERE policy_id = ?", rs -> {
                Map<String, Object> row = new LinkedHashMap<>();
                QuestionPolicy p = find(id).orElseThrow();
                row.put("policyId", id);
                row.put("title", p.title());
                row.put("minAge", p.minAge());
                row.put("maxAge", p.maxAge());
                row.put("status", rs.getString("status"));
                row.put("types", strings(rs.getString("type_names")));
                row.put("dropped", rs.getString("dropped"));
                row.put("sentences", QuestionInput.of(p).units().stream().map(u -> u.n() + " (" + u.field().label + ") " + u.text()).toList());
                row.put("questions", questions(id));
                row.put("direct", direct(id));
                out.add(row);
            }, id);
        }
        return out;
    }

    private Map<String, Integer> counts(String sql) {
        Map<String, Integer> map = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            map.put(rs.getString(1), rs.getInt(2));
        });
        return map;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    record Existing(String sourceHash, String status, String model, String promptVersion) {
    }
}
