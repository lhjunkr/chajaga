package kr.hojun.policymatch.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideModel;
import kr.hojun.policymatch.region.SidoNames;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 카드 배치: 저장 · 건너뛰기 · 한 번 더 만들기 · 앞 카드 남기기. 가짜 모델이라 유료 호출이 없고, 정책 하나만 대상으로 돌린다 (D-054).
 */
@SpringBootTest
@Transactional
class CardGeneratorTest {

    static final String GOOD = """
            {"summary":"시험에 사는 청년에게 월세를 월 20만원 지원해요","kinds":["COST"],"amount":"월 20만원","period":"12개월",
             "targetEvidence":"무주택 청년","targets":["ANYONE"],"targetText":"무주택 청년","residence":"NONE","residencePlace":""}""";
    static final String WRONG_NUMBER = GOOD.replace("월 20만원 지원해요", "월 99만원 지원해요");
    static final String BROKEN = "카드가 아님";

    @Autowired JdbcTemplate jdbc;
    @Autowired CardStore store;
    @Autowired CardPrompts prompts;
    @Autowired SidoNames sido;
    @Autowired ObjectMapper mapper;

    final Deque<String> replies = new ArrayDeque<>();
    int calls;
    long id;
    CardGenerator generator;

    @BeforeEach
    void setUp() {
        jdbc.update("UPDATE policy SET active = FALSE");   // 롤백된다. 이 시험은 정책 하나만 본다
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, supervising_org, support_content, min_age, max_age, earn_cnd_se_cd, view_count)
                VALUES ('youth', 'T-CARD-GEN', '시험 월세 지원', '기관', '무주택 청년에게 월 20만원씩 12개월 지원', 19, 39, '0043001', 0)""");
        id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-CARD-GEN'", Long.class);
        GuideModel model = request -> {
            calls++;
            return new GeminiResult(replies.poll(), "STOP", 100, 10, 0, 110, "fake", 1);
        };
        // 스레드 1개여도 실행기가 따로 돌아 이 트랜잭션을 보지 못한다 → 부르는 스레드에서 바로 돈다
        generator = new CardGenerator(model, store, mapper, prompts, sido, "fake-model", 1, 30, BigDecimal.ONE, BigDecimal.ONE, new long[0]) {
            @Override
            java.util.concurrent.ExecutorService pool() {
                return new DirectExecutor();
            }
        };
    }

    @Test
    void 카드를_저장하고_같은_원문이면_다시_부르지_않는다() {
        replies.add(GOOD);
        assertEquals(1, generator.pending());
        CardGenerator.Summary s = generator.runNow(0, false);
        assertEquals("DONE", s.status());
        PolicyCard c = store.cards(List.of(id)).get(id);
        assertEquals("월 20만원", c.amount());
        assertEquals("12개월", c.period());
        assertEquals(1.0, store.coverage());
        assertEquals(0, generator.pending());

        generator.runNow(0, false);
        assertEquals(1, calls, "같은 원문 · 같은 판은 건너뛴다");
    }

    @Test
    void 숫자가_어긋나면_한_번_더_만든다() {
        replies.add(WRONG_NUMBER);
        replies.add(GOOD);
        generator.runNow(0, false);
        assertEquals(2, calls);
        assertTrue(store.cards(List.of(id)).containsKey(id));
    }

    @Test
    void 두_번_다_어긋나면_요약만_비우고_대상은_남긴다() {
        replies.addAll(List.of(WRONG_NUMBER, WRONG_NUMBER));
        generator.runNow(0, false);
        PolicyCard c = store.cards(List.of(id)).get(id);
        assertNull(c.summary());
        assertEquals("무주택 청년", c.targetText());
    }

    @Test
    void 형식이_틀리면_FAILED_원문이_그대로면_앞_카드를_남긴다() {
        replies.addAll(List.of(BROKEN, BROKEN));
        generator.runNow(0, false);
        assertEquals("FAILED", status());
        assertEquals("FORMAT_JSON", jdbc.queryForObject("SELECT fail_reason FROM policy_card WHERE policy_id = ?", String.class, id));
        assertEquals(1, generator.pending());

        replies.add(GOOD);
        generator.runNow(0, false);
        assertEquals("READY", status());

        replies.addAll(List.of(BROKEN, BROKEN));
        generator.runNow(0, true);
        assertEquals("READY", status(), "원문이 같으면 앞 카드가 아직 맞다");

        jdbc.update("UPDATE policy SET support_content = '월 50만원' WHERE id = ?", id);
        replies.addAll(List.of(BROKEN, BROKEN));
        generator.runNow(0, false);
        assertEquals("FAILED", status(), "원문이 바뀌었으면 앞 카드를 쓰지 않는다");
        assertEquals(Map.of(), store.cards(List.of(id)));
    }

    private String status() {
        return jdbc.queryForObject("SELECT status FROM policy_card WHERE policy_id = ?", String.class, id);
    }

    /** 넘긴 일을 그 자리에서 실행한다. */
    static final class DirectExecutor extends java.util.concurrent.AbstractExecutorService {
        private boolean down;

        @Override
        public void execute(Runnable command) {
            command.run();
        }

        @Override
        public void shutdown() {
            down = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            down = true;
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return down;
        }

        @Override
        public boolean isTerminated() {
            return down;
        }

        @Override
        public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) {
            return true;
        }
    }
}
