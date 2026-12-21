package kr.hojun.policymatch.journey;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.hojun.policymatch.journey.JourneyStore.MoveResult;
import kr.hojun.policymatch.journey.JourneyStore.StartResult;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** 같은 버튼을 동시에 8번 눌러도 한 번만 반영되는지 본다. 스레드마다 트랜잭션이 달라 롤백 대신 직접 지운다 (D-047). */
@SpringBootTest
class JourneyStoreConcurrencyTest {

    static final int THREADS = 8;
    static final String NO = "9000000073";

    @Autowired JdbcTemplate jdbc;
    @Autowired JourneyStore store;
    @Autowired MemberStore members;

    long member;
    long policy;

    @BeforeEach
    void setUp() {
        clean();
        member = members.ensure("kakao", NO);
        jdbc.update("INSERT INTO policy (policy_no, title) VALUES ('T-JNC', 'T-JNC')");
        policy = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-JNC'", Long.class);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM member WHERE provider = 'kakao' AND provider_user_id = ?", NO);
        jdbc.update("DELETE FROM policy WHERE policy_no = 'T-JNC'");
    }

    <T> List<T> atOnce(Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CyclicBarrier barrier = new CyclicBarrier(THREADS);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            List<T> out = new ArrayList<>();
            for (Future<T> f : futures) {
                out.add(f.get(20, TimeUnit.SECONDS));
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 동시에_눌러도_시작과_전이는_한_번이다() throws Exception {
        List<StartResult> starts = atOnce(() -> store.start(member, policy));
        assertEquals(1, starts.stream().filter(StartResult.STARTED::equals).count(), starts.toString());
        assertEquals(THREADS - 1, starts.stream().filter(StartResult.ALREADY::equals).count(), starts.toString());

        long id = store.findByPolicy(member, policy).orElseThrow().id();
        List<MoveResult> moves = atOnce(() -> store.check(member, id, Eligibility.CLEAR));
        assertEquals(1, moves.stream().filter(MoveResult.MOVED::equals).count(), moves.toString());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM journey_event WHERE journey_id = ?", Integer.class, id));
    }
}
