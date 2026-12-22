package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * V17 가이드 표 · GuideStore SQL 을 실제 DB 로 확인한다. 끝나면 롤백된다 (12/14, D-039 · D-044).
 */
@SpringBootTest
@Transactional
class GuideStoreTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired GuideStore store;

    long policy(String no, Integer maxAge, boolean hidden) {
        jdbc.update("INSERT INTO policy (source, policy_no, title, max_age, hidden, support_content) VALUES ('youth', ?, ?, ?, ?, ?)",
                no, "가이드 시험 " + no, maxAge, hidden, "월 20만원 지원");
        return jdbc.queryForObject("SELECT id FROM policy WHERE source = 'youth' AND policy_no = ?", Long.class, no);
    }

    static GuideRecord record(long policyId, String status, List<GuideRecord.DocumentRow> docs) {
        List<GuideRecord.FieldRow> fields = new ArrayList<>();
        for (GuideField f : GuideField.values()) {
            fields.add(new GuideRecord.FieldRow(f.key(), f == GuideField.APPLY_MODE ? "FAIL_EVIDENCE" : "PASS",
                    f == GuideField.APPLY_MODE ? "FAIL_EVIDENCE,FAIL_NUMBER" : null, "{\"evidence\":[],\"value\":\"x\"}"));
        }
        return new GuideRecord(policyId, "a".repeat(64), status, null, "gemini-3.5-flash-lite", "m-001", GuidePrompts.VERSION,
                "{\"program_name\":{}}", 3000, 600, null, LocalDateTime.of(2026, 12, 14, 18, 0), fields, docs);
    }

    @Test
    void 대상은_활성이고_숨기지_않았고_청소년만_받는_정책이_아닌_것() {
        long adult = policy("T-GS1", 39, false);
        long noAge = policy("T-GS2", null, false);
        long hidden = policy("T-GS3", 39, true);
        long teen = policy("T-GS4", 17, false);

        List<GuideTarget> targets = store.targets("youth", 0);
        Set<Long> ids = targets.stream().map(GuideTarget::policyId).collect(Collectors.toSet());
        assertTrue(ids.contains(adult));
        assertTrue(ids.contains(noAge));
        assertFalse(ids.contains(hidden));
        assertFalse(ids.contains(teen));
        GuideTarget t = targets.stream().filter(x -> x.policyId() == adult).findFirst().orElseThrow();
        assertEquals("월 20만원 지원", t.columns().get("support_content"));
        assertEquals(GuideInput.FIELDS.size(), t.columns().size());
    }

    @Test
    void 다시_저장하면_가이드는_한_행이고_칸과_서류는_새것으로_바뀐다() {
        long id = policy("T-GS5", 39, false);
        store.save(record(id, "READY", List.of(
                new GuideRecord.DocumentRow(1, "resident_copy", "주민등록표 등본", "세대원 전체 포함", null, "주민등록표 등본"),
                new GuideRecord.DocumentRow(2, null, "사전에 없는 서류", null, "해당자만", null))));

        long guideId = jdbc.queryForObject("SELECT id FROM guide WHERE policy_id = ?", Long.class, id);
        assertEquals(13, count("SELECT COUNT(*) FROM guide_field WHERE guide_id = ?", guideId));
        assertEquals(2, count("SELECT COUNT(*) FROM guide_document WHERE guide_id = ?", guideId));
        assertEquals("FAIL_EVIDENCE,FAIL_NUMBER", jdbc.queryForObject(
                "SELECT reasons FROM guide_field WHERE guide_id = ? AND field = 'apply_mode'", String.class, guideId));
        assertNull(jdbc.queryForObject(
                "SELECT document_code FROM guide_document WHERE guide_id = ? AND seq = 2", String.class, guideId));

        store.save(record(id, "READY", List.of(new GuideRecord.DocumentRow(1, "lease", "임대차계약서", "사본", null, null))));
        assertEquals(1, count("SELECT COUNT(*) FROM guide WHERE policy_id = ?", id));
        long again = jdbc.queryForObject("SELECT id FROM guide WHERE policy_id = ?", Long.class, id);
        assertEquals(guideId, again);
        assertEquals(1, count("SELECT COUNT(*) FROM guide_document WHERE guide_id = ?", guideId));
        assertEquals(13, count("SELECT COUNT(*) FROM guide_field WHERE guide_id = ?", guideId));

        GuideStore.Existing e = store.existing().get(id);
        assertEquals("READY", e.status());
        assertEquals(GuidePrompts.VERSION, e.promptVersion());
    }

    @Test
    void 실패한_가이드는_칸_없이_사유만_남는다() {
        long id = policy("T-GS6", 39, false);
        store.save(new GuideRecord(id, "b".repeat(64), "FAILED", "API_429: RESOURCE_EXHAUSTED", "gemini-3.5-flash-lite",
                null, GuidePrompts.VERSION, null, 0, 0, null, LocalDateTime.now(), List.of(), List.of()));
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM guide WHERE policy_id = ?", String.class, id));
        assertEquals(0, count("SELECT COUNT(*) FROM guide_field f JOIN guide g ON g.id = f.guide_id WHERE g.policy_id = ?", id));
    }

    @Test
    void V17_초기_데이터는_서류_사전_66개와_스위치_18개다() {
        assertEquals(66, store.dictionary().size());
        assertEquals(18, count("SELECT COUNT(*) FROM display_switch WHERE scope NOT LIKE 'screen:%'"));
        assertEquals(Set.of("field:apply_mode", "field:contact", "field:result_announce"),
                Set.copyOf(jdbc.queryForList("SELECT scope FROM display_switch WHERE scope LIKE 'field:%' AND enabled = TRUE", String.class)));
        assertEquals(5, count("SELECT COUNT(*) FROM display_switch WHERE scope LIKE 'source:%' AND enabled = TRUE"));
        assertEquals(3, count("SELECT COUNT(DISTINCT doc_class) FROM document_master"));
    }

    @Test
    void 실행_기록은_끝나면_DONE이고_앱이_다시_뜨면_남은_RUNNING은_STOPPED가_된다() {
        long run = store.startRun("gemini-3.5-flash-lite", GuidePrompts.VERSION, 10, "시험");
        assertTrue(run > 0);
        store.finishRun(run, "DONE", new GuideStore.Counts(1, 8, 1, 30000, 6000), new BigDecimal("0.0240"), null);
        Map<String, Object> latest = store.latestRun().orElseThrow();
        assertEquals("DONE", latest.get("status"));
        assertEquals(8, ((Number) latest.get("ready_count")).intValue());

        long left = store.startRun("gemini-3.5-flash-lite", GuidePrompts.VERSION, 10, "꺼짐");
        assertTrue(store.stopLeftoverRuns() >= 1);
        assertEquals("STOPPED", jdbc.queryForObject("SELECT status FROM guide_run WHERE id = ?", String.class, left));
    }

    @Test
    void 요약은_대상_수와_상태별_수를_준다() {
        long id = policy("T-GS7", 39, false);
        store.save(record(id, "READY", List.of()));
        Map<String, Object> s = store.summary();
        assertTrue(((Number) s.get("targets")).intValue() >= 1);
        assertTrue(s.containsKey("guides"));
        assertTrue(s.containsKey("fields"));
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
