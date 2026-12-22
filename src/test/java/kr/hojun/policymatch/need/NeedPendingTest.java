package kr.hojun.policymatch.need;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * '처리 안 된 정책' 수(매일 AI 배치 알림 기준)가 배치의 건너뛰기 규칙과 같게 세는지 확인한다.
 * 정책을 하나 넣고 결과 행을 바꿔 가며 수가 1 늘고 주는지 본다(로컬 DB 의 다른 정책 수와 무관).
 *
 * 배경: docs/decisions.md D-053
 */
@SpringBootTest
@Transactional
class NeedPendingTest {

    @Autowired NeedTagger tagger;
    @Autowired NeedStore store;
    @Autowired JdbcTemplate jdbc;
    @Value("${guide.batch.model:gemini-3.5-flash-lite}") String modelName;

    long id;
    int before;

    @BeforeEach
    void setUp() {
        before = tagger.pending();
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, supervising_org, min_age, max_age, earn_cnd_se_cd, view_count)
                VALUES ('youth', 'T-PENDING-1', '시험 월세 지원', '기관', 19, 39, '0043001', 0)""");
        id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-PENDING-1'", Long.class);
    }

    private String hash() {
        NeedTarget t = store.targets(0).stream().filter(x -> x.policyId() == id).findFirst().orElseThrow();
        return NeedTagger.sha256(NeedInput.build(t.columns()));
    }

    private void need(String status, String hash, String model, String version) {
        jdbc.update("""
                INSERT INTO policy_need (policy_id, source_hash, status, model, prompt_version, generated_at)
                VALUES (?, ?, ?, ?, ?, NOW())""", id, hash, status, model, version);
    }

    @Test
    void 결과가_없는_새_정책은_처리_안_된_것으로_센다() {
        assertEquals(before + 1, tagger.pending());
    }

    @Test
    void 태그가_0개여도_같은_원문의_READY_면_처리된_것이다() {
        need("READY", hash(), modelName, NeedPrompts.VERSION);

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM policy_need_tag WHERE policy_id = ?", Integer.class, id));
        assertEquals(before, tagger.pending());
    }

    @Test
    void FAILED_이거나_원문_판이_바뀌었으면_처리_안_된_것이다() {
        need("FAILED", hash(), modelName, NeedPrompts.VERSION);
        assertEquals(before + 1, tagger.pending(), "FAILED");

        jdbc.update("UPDATE policy_need SET status = 'READY', prompt_version = 'need-old' WHERE policy_id = ?", id);
        assertEquals(before + 1, tagger.pending(), "프롬프트 판이 바뀜");

        jdbc.update("UPDATE policy_need SET prompt_version = ? WHERE policy_id = ?", NeedPrompts.VERSION, id);
        assertEquals(before, tagger.pending(), "다시 최신");

        jdbc.update("UPDATE policy SET title = '시험 월세 지원 (변경)' WHERE id = ?", id);
        assertEquals(before + 1, tagger.pending(), "원문이 바뀜");
    }

    @Test
    void 대상이_아닌_정책은_세지_않는다() {
        jdbc.update("UPDATE policy SET active = FALSE WHERE id = ?", id);

        assertEquals(before, tagger.pending());
    }
}
