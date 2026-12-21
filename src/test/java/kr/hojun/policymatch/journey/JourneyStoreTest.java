package kr.hojun.policymatch.journey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import kr.hojun.policymatch.journey.JourneyStore.MoveResult;
import kr.hojun.policymatch.journey.JourneyStore.StartResult;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** V19 여정 테이블과 저장 규칙을 실제 DB 로 확인한다. 끝나면 롤백된다 (D-041 · D-047). */
@SpringBootTest
@Transactional
class JourneyStoreTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JourneyStore store;
    @Autowired MemberStore members;

    long member;
    long policy;

    @BeforeEach
    void setUp() {
        member = members.ensure("kakao", "9000000071");
        policy = policy("T-JN1");
    }

    long policy(String no) {
        jdbc.update("INSERT INTO policy (policy_no, title) VALUES (?, ?)", no, no);
        return jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, no);
    }

    long started() {
        assertEquals(StartResult.STARTED, store.start(member, policy));
        return store.findByPolicy(member, policy).orElseThrow().id();
    }

    Journey journey(long id) {
        return store.find(member, id).orElseThrow();
    }

    List<String> events(long id) {
        return jdbc.queryForList("""
                SELECT CONCAT(event_type, ':', COALESCE(from_state, '-'), '>', to_state, COALESCE(CONCAT(':', block_reason), ''))
                FROM journey_event WHERE journey_id = ? ORDER BY id""", String.class, id);
    }

    int count(String table, long memberId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE member_id = ?", Integer.class, memberId);
    }

    @Test
    void 경고가_있어도_끝까지_갈_수_있고_전이마다_기록이_남는다() {
        long id = started();
        assertEquals(StartResult.ALREADY, store.start(member, policy));
        assertEquals(MoveResult.MOVED, store.check(member, id, Eligibility.WARNED));
        assertEquals(MoveResult.MOVED, store.move(member, id, JourneyState.PREPARED));
        assertEquals(MoveResult.MOVED, store.move(member, id, JourneyState.MOVED));
        assertEquals(MoveResult.SAME, store.move(member, id, JourneyState.MOVED));
        assertTrue(store.block(member, id, BlockReason.LOGIN));
        assertEquals(MoveResult.MOVED, store.move(member, id, JourneyState.SUBMITTED));
        assertNotNull(journey(id).submittedAt());
        assertEquals(MoveResult.MOVED, store.move(member, id, JourneyState.APPROVED));

        assertEquals(Eligibility.WARNED, journey(id).eligibility());
        assertNotNull(journey(id).submittedAt(), "결과를 적어도 제출 시각은 남는다");
        assertEquals(List.of("START:->SELECTED", "MOVE:SELECTED>CHECKED", "MOVE:CHECKED>PREPARED", "MOVE:PREPARED>MOVED",
                "BLOCKED:MOVED>MOVED:LOGIN", "MOVE:MOVED>SUBMITTED", "MOVE:SUBMITTED>APPROVED"), events(id));
    }

    @Test
    void 금지_전이는_상태도_기록도_바꾸지_않는다() {
        long id = started();
        assertEquals(MoveResult.NOT_ALLOWED, store.move(member, id, JourneyState.MOVED));
        assertEquals(MoveResult.NOT_ALLOWED, store.move(member, id, JourneyState.SUBMITTED));
        assertThrows(InvalidDataAccessApiUsageException.class, () -> store.move(member, id, JourneyState.CHECKED));
        assertEquals(JourneyState.SELECTED, journey(id).state());
        assertEquals(1, events(id).size());
    }

    @Test
    void 제출함을_되돌리면_제출_시각이_지워지고_다시_시작하면_자격_확인도_새로_한다() {
        long id = started();
        store.check(member, id, Eligibility.CLEAR);
        store.move(member, id, JourneyState.MOVED);
        store.move(member, id, JourneyState.SUBMITTED);
        assertEquals(MoveResult.MOVED, store.move(member, id, JourneyState.MOVED));
        assertNull(journey(id).submittedAt());

        store.move(member, id, JourneyState.STOPPED);
        assertEquals(MoveResult.MOVED, store.move(member, id, JourneyState.SELECTED));
        assertNull(journey(id).eligibility());
    }

    @Test
    void 건강_관련_정책은_시작도_진행도_저장하지_않는다() {
        long sensitive = policy("T-JN2");
        jdbc.update("UPDATE policy SET is_sensitive = TRUE WHERE id = ?", sensitive);
        assertEquals(StartResult.LOCAL_ONLY, store.start(member, sensitive));
        assertEquals(0, count("journey", member));

        long id = started();
        jdbc.update("UPDATE policy SET is_sensitive = TRUE WHERE id = ?", policy);
        assertEquals(MoveResult.LOCAL_ONLY, store.check(member, id, Eligibility.CLEAR));
        assertFalse(store.block(member, id, BlockReason.OTHER));
        assertEquals(1, events(id).size());
    }

    @Test
    void 없는_숨긴_정책은_시작할_수_없고_남의_여정은_없는_것과_같다() {
        assertEquals(StartResult.NO_POLICY, store.start(member, 0));
        long hidden = policy("T-JN3");
        jdbc.update("UPDATE policy SET hidden = TRUE WHERE id = ?", hidden);
        assertEquals(StartResult.NO_POLICY, store.start(member, hidden));

        long id = started();
        long other = members.ensure("kakao", "9000000072");
        assertEquals(MoveResult.NOT_FOUND, store.check(other, id, Eligibility.CLEAR));
        assertFalse(store.block(other, id, BlockReason.OTHER));
        assertTrue(store.find(other, id).isEmpty());
    }

    @Test
    void 건강이_드러나는_서류는_표시돼_있다() {
        assertEquals(List.of("diagnosis", "disability_cert"), jdbc.queryForList(
                "SELECT code FROM document_master WHERE is_sensitive = TRUE ORDER BY code", String.class));
    }

    @Test
    void 서류는_회원마다_한_번이고_작성_서식은_여정마다_따로다() {
        long id = started();
        String sql = "INSERT INTO member_document (member_id, document_code, journey_id, prepared_on) VALUES (?, ?, ?, CURDATE())";
        jdbc.update(sql, member, "resident_copy", null);
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(sql, member, "resident_copy", null));
        jdbc.update(sql, member, "application_form", id);
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(sql, member, "application_form", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql, member, "no_such_code", null));
        assertEquals(2, count("member_document", member));
    }

    @Test
    void 재호출은_하루에_채널마다_한_번이고_탈퇴하면_모두_지워진다() {
        long id = started();
        String nudge = "INSERT INTO nudge_log (member_id, journey_id, channel, nudge_type, sent_on) VALUES (?, ?, ?, 'DEADLINE', ?)";
        jdbc.update(nudge, member, id, "MAIL", "2026-12-26");
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(nudge, member, null, "MAIL", "2026-12-26"));
        jdbc.update(nudge, member, id, "SCREEN", "2026-12-26");
        jdbc.update(nudge, member, id, "MAIL", "2026-12-27");
        jdbc.update("INSERT INTO member_document (member_id, document_code, journey_id, prepared_on) VALUES (?, 'resume', ?, CURDATE())",
                member, id);

        members.delete(member);
        for (String table : List.of("journey", "member_document", "nudge_log")) {
            assertEquals(0, count(table, member), table);
        }
        assertEquals(0, events(id).size());
    }
}
