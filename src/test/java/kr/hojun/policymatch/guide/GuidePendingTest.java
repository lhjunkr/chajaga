package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가이드의 '처리 안 된 정책' 수가 배치의 건너뛰기 규칙(같은 원문 · 모델 · 프롬프트 판의 READY)과 같게 세는지 확인한다.
 *
 * 배경: docs/decisions.md D-053
 */
@SpringBootTest
@Transactional
class GuidePendingTest {

    @Autowired GuideGenerator generator;
    @Autowired GuideStore store;
    @Autowired JdbcTemplate jdbc;
    @Value("${guide.batch.model:gemini-3.5-flash-lite}") String modelName;

    @Test
    void 새_정책은_세고_같은_원문의_READY_가_생기면_빼고_STALE_이면_다시_센다() {
        int before = generator.pending();
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, supervising_org, min_age, max_age, earn_cnd_se_cd, view_count)
                VALUES ('youth', 'T-PENDING-G', '시험 취업 지원', '기관', 19, 39, '0043001', 0)""");
        long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-PENDING-G'", Long.class);
        assertEquals(before + 1, generator.pending(), "가이드가 없음");

        GuideTarget t = store.targets("youth", 0).stream().filter(x -> x.policyId() == id).findFirst().orElseThrow();
        jdbc.update("""
                INSERT INTO guide (policy_id, source_hash, status, model, prompt_version, generated_at)
                VALUES (?, ?, 'READY', ?, ?, NOW())""", id, GuideGenerator.sha256(GuideInput.build(t.columns())), modelName,
                GuidePrompts.VERSION);
        assertEquals(before, generator.pending(), "같은 원문의 READY");

        jdbc.update("UPDATE guide SET status = 'STALE' WHERE policy_id = ?", id);
        assertEquals(before + 1, generator.pending(), "STALE");
    }
}
