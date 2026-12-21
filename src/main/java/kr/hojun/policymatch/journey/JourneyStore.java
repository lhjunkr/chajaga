package kr.hojun.policymatch.journey;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 여정의 저장과 상태 바꾸기.
 *
 *  - 상태 변경과 기록(journey_event)은 한 트랜잭션이다. 둘 중 하나만 남지 않는다.
 *  - 상태는 "지금 상태가 읽은 값 그대로일 때만" 바꾼다(UPDATE … WHERE state = 읽은 값). 버튼을 두 번 누르거나
 *    두 기기에서 동시에 눌러도 전이는 한 번만 일어나고 기록도 한 행만 남는다.
 *  - 모든 조회 · 변경에 member_id 를 함께 건다. 남의 여정 번호를 넣으면 없는 것과 같다.
 *  - 건강 관련 정책(policy.is_sensitive)은 새로 저장하지도, 이미 있는 여정을 진행시키지도 않는다. 화면은 브라우저에 저장한다.
 *
 * 배경: docs/decisions.md D-041 · D-047
 */
@Repository
public class JourneyStore {

    /** LOCAL_ONLY: 서버에 저장하지 않는 정책 → 브라우저에만. */
    public enum StartResult { STARTED, ALREADY, NO_POLICY, LOCAL_ONLY }

    /** SAME: 이미 그 상태(두 번 누름). CONFLICT: 읽고 쓰는 사이에 다른 요청이 먼저 바꿈. */
    public enum MoveResult { MOVED, SAME, NOT_ALLOWED, CONFLICT, NOT_FOUND, LOCAL_ONLY }

    private static final RowMapper<Journey> ROW = (rs, i) -> {
        String eligibility = rs.getString("eligibility");
        Timestamp submitted = rs.getTimestamp("submitted_at");
        return new Journey(rs.getLong("id"), rs.getLong("member_id"), rs.getLong("policy_id"),
                JourneyState.valueOf(rs.getString("state")),
                eligibility == null ? null : Eligibility.valueOf(eligibility),
                submitted == null ? null : submitted.toLocalDateTime());
    };

    private final JdbcTemplate jdbc;

    public JourneyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 정책을 골라 여정을 시작한다. 이미 있으면 그대로 둔다(그만둔 여정은 move 로 SELECTED 에 되돌린다). */
    @Transactional
    public StartResult start(long memberId, long policyId) {
        List<Boolean> sensitive = jdbc.queryForList(
                "SELECT is_sensitive FROM policy WHERE id = ? AND active = TRUE AND hidden = FALSE", Boolean.class, policyId);
        if (sensitive.isEmpty()) {
            return StartResult.NO_POLICY;
        }
        if (sensitive.get(0)) {
            return StartResult.LOCAL_ONLY;
        }
        // 동시에 두 번 눌러도 UNIQUE(member_id, policy_id) 가 한 행만 남긴다.
        // ON DUPLICATE KEY UPDATE 는 드라이버 기본 설정에서 이미 있던 행도 1 로 돌려주어 새로 넣었는지 구분할 수 없다
        try {
            jdbc.update("INSERT INTO journey (member_id, policy_id, state) VALUES (?, ?, 'SELECTED')", memberId, policyId);
        } catch (DuplicateKeyException e) {
            return StartResult.ALREADY;
        }
        long id = findByPolicy(memberId, policyId).orElseThrow().id();
        jdbc.update("INSERT INTO journey_event (journey_id, event_type, to_state) VALUES (?, 'START', 'SELECTED')", id);
        return StartResult.STARTED;
    }

    public Optional<Journey> find(long memberId, long journeyId) {
        return jdbc.query("SELECT * FROM journey WHERE id = ? AND member_id = ?", ROW, journeyId, memberId).stream().findFirst();
    }

    public Optional<Journey> findByPolicy(long memberId, long policyId) {
        return jdbc.query("SELECT * FROM journey WHERE policy_id = ? AND member_id = ?", ROW, policyId, memberId)
                .stream().findFirst();
    }

    /** 자격 확인을 마쳤다. 경고가 있어도 다음 단계로 갈 수 있다. */
    @Transactional
    public MoveResult check(long memberId, long journeyId, Eligibility eligibility) {
        return change(memberId, journeyId, JourneyState.CHECKED, eligibility);
    }

    /** 자격 확인을 뺀 나머지 전이. */
    @Transactional
    public MoveResult move(long memberId, long journeyId, JourneyState to) {
        if (to == JourneyState.CHECKED) {
            throw new IllegalArgumentException("자격 확인은 결과와 함께 check() 로 한다");
        }
        return change(memberId, journeyId, to, null);
    }

    /** 막힘을 남긴다. 단계는 그대로다. 그 회원의 여정이 아니거나 서버에 저장하지 않는 정책이면 false. */
    @Transactional
    public boolean block(long memberId, long journeyId, BlockReason reason) {
        return jdbc.update("""
                INSERT INTO journey_event (journey_id, event_type, from_state, to_state, block_reason)
                SELECT j.id, 'BLOCKED', j.state, j.state, ? FROM journey j JOIN policy p ON p.id = j.policy_id
                WHERE j.id = ? AND j.member_id = ? AND p.is_sensitive = FALSE""", reason.name(), journeyId, memberId) == 1;
    }

    /** 화면 목록. 숨긴 정책은 빼고, 내려간 정책은 결과를 적을 수 있게 남긴다. 최근에 움직인 순. */
    public List<JourneyItem> list(long memberId, Map<Long, List<String>> documents) {
        List<String> shared = documents.getOrDefault(MemberDocumentStore.SHARED, List.of());
        return jdbc.query("""
                SELECT j.*, p.title, p.apply_end_date, p.is_sensitive FROM journey j JOIN policy p ON p.id = j.policy_id
                WHERE j.member_id = ? AND p.hidden = FALSE ORDER BY j.updated_at DESC, j.id DESC""", (rs, i) -> {
            Journey j = ROW.mapRow(rs, i);
            List<String> codes = new ArrayList<>(shared);
            codes.addAll(documents.getOrDefault(j.id(), List.of()));
            return new JourneyItem(j.policyId(), rs.getString("title"), rs.getObject("apply_end_date", LocalDate.class),
                    j.state(), new TreeSet<>(j.state().next()), j.eligibility(), j.submittedAt(),
                    rs.getTimestamp("updated_at").toLocalDateTime(), codes, rs.getBoolean("is_sensitive"));
        }, memberId);
    }

    public void delete(long memberId, long policyId) {
        jdbc.update("DELETE FROM journey WHERE member_id = ? AND policy_id = ?", memberId, policyId);
    }

    public boolean localOnly(long policyId) {
        return !jdbc.queryForList("SELECT 1 FROM policy WHERE id = ? AND is_sensitive = TRUE", Integer.class, policyId).isEmpty();
    }

    /**
     * @param reached 단계 → 그 단계에 한 번이라도 간 여정 수. 되돌렸다가 다시 가도 한 번으로 센다
     * @param blocked "단계.이유" → 막힌 횟수
     */
    public record Summary(Map<JourneyState, Integer> reached, Map<String, Integer> blocked) {
    }

    /** 탈퇴한 회원의 기록은 함께 지워지므로 지금 남아 있는 회원 기준이다. */
    public Summary summary() {
        Map<JourneyState, Integer> reached = new EnumMap<>(JourneyState.class);
        for (JourneyState s : JourneyState.values()) {
            reached.put(s, 0);
        }
        jdbc.query("""
                SELECT to_state, COUNT(DISTINCT journey_id) FROM journey_event
                WHERE event_type IN ('START', 'MOVE') GROUP BY to_state""", rs -> {
            reached.put(JourneyState.valueOf(rs.getString(1)), rs.getInt(2));
        });
        Map<String, Integer> blocked = new LinkedHashMap<>();
        jdbc.query("""
                SELECT CONCAT(to_state, '.', block_reason) AS k, COUNT(*) AS n FROM journey_event
                WHERE event_type = 'BLOCKED' GROUP BY k ORDER BY n DESC, k""", rs -> {
            blocked.put(rs.getString(1), rs.getInt(2));
        });
        return new Summary(reached, blocked);
    }

    private MoveResult change(long memberId, long journeyId, JourneyState to, Eligibility eligibility) {
        Optional<Journey> found = find(memberId, journeyId);
        if (found.isEmpty()) {
            return MoveResult.NOT_FOUND;
        }
        Journey now = found.get();
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_sensitive FROM policy WHERE id = ?", Boolean.class, now.policyId()))) {
            return MoveResult.LOCAL_ONLY;
        }
        if (now.state() == to) {
            return MoveResult.SAME;
        }
        if (!now.state().canMoveTo(to)) {
            return MoveResult.NOT_ALLOWED;
        }
        // 다시 시작하면(SELECTED) 자격 확인부터 새로 한다. 제출 시각은 제출한 뒤에만 남는다
        int changed = jdbc.update("""
                UPDATE journey
                SET state = ?,
                    eligibility = CASE ? WHEN 'CHECKED' THEN ? WHEN 'SELECTED' THEN NULL ELSE eligibility END,
                    submitted_at = CASE WHEN ? = 'SUBMITTED' THEN NOW()
                                        WHEN ? IN ('APPROVED', 'REJECTED') THEN submitted_at END,
                    updated_at = NOW()
                WHERE id = ? AND state = ?""",
                to.name(), to.name(), eligibility == null ? null : eligibility.name(),
                to.name(), to.name(), journeyId, now.state().name());
        if (changed == 0) {
            return MoveResult.CONFLICT;
        }
        jdbc.update("INSERT INTO journey_event (journey_id, event_type, from_state, to_state) VALUES (?, 'MOVE', ?, ?)",
                journeyId, now.state().name(), to.name());
        return MoveResult.MOVED;
    }
}
