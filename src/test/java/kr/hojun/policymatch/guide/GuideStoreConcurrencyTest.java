package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 12/14 운영 시험에서 난 교착(새 가이드 동시 저장 → guide_field INSERT 에서 Deadlock)을 다시 만들어 고쳐졌는지 본다.
 *
 * 스레드마다 자기 연결 · 자기 트랜잭션이 필요해서 @Transactional(롤백)을 쓸 수 없다 → 커밋하고, 앞뒤로 직접 지운다.
 * 고치기 전(REPEATABLE READ)에는 이 시험에서 교착이 나야 하고, 고친 뒤(READ COMMITTED)에는 재시도 없이 모두 저장돼야 한다.
 */
@SpringBootTest
class GuideStoreConcurrencyTest {

    static final String PREFIX = "T-GC";
    static final int POLICIES = 60;
    static final int THREADS = 6;

    @Autowired JdbcTemplate jdbc;
    @Autowired GuideStore store;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbc.update("DELETE g FROM guide g JOIN policy p ON p.id = g.policy_id WHERE p.policy_no LIKE ?", PREFIX + "%");
        jdbc.update("DELETE FROM policy WHERE policy_no LIKE ?", PREFIX + "%");
    }

    @Test
    void 새_가이드를_여러_스레드가_동시에_저장해도_교착_없이_모두_저장된다() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < POLICIES; i++) {
            String no = PREFIX + i;
            jdbc.update("INSERT INTO policy (source, policy_no, title) VALUES ('youth', ?, ?)", no, "동시 저장 시험 " + i);
            ids.add(jdbc.queryForObject("SELECT id FROM policy WHERE source = 'youth' AND policy_no = ?", Long.class, no));
        }

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Future<?>> futures = new ArrayList<>();
        for (long id : ids) {
            futures.add(pool.submit(() -> store.save(GuideStoreTest.record(id, "READY", List.of(
                    new GuideRecord.DocumentRow(1, "resident_copy", "주민등록표 등본", null, null, null))))));
        }
        pool.shutdown();
        for (Future<?> f : futures) {
            f.get();   // 교착이면 여기서 CannotAcquireLockException 이 ExecutionException 으로 나온다
        }

        assertEquals(POLICIES, count("SELECT COUNT(*) FROM guide g JOIN policy p ON p.id = g.policy_id WHERE p.policy_no LIKE ?"));
        assertEquals(POLICIES * GuideField.values().length, count("""
                SELECT COUNT(*) FROM guide_field f JOIN guide g ON g.id = f.guide_id JOIN policy p ON p.id = g.policy_id
                WHERE p.policy_no LIKE ?"""));
    }

    private int count(String sql) {
        Integer n = jdbc.queryForObject(sql, Integer.class, PREFIX + "%");
        return n == null ? 0 : n;
    }
}
