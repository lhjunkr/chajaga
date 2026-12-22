package kr.hojun.policymatch.question;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideModel;
import kr.hojun.policymatch.question.QuestionGenerator.Scope;
import kr.hojun.policymatch.region.SidoNames;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 자격 질문 배치: 저장 · 건너뛰기 · 검사관이 거른 질문 · 원문이 바뀌면 화면에서 빼기. 가짜 모델이라 유료 호출이 없다 (D-055). */
@SpringBootTest
@Transactional
class QuestionGeneratorTest {

    static final String MADE = """
            {"types":[],"questions":[{"question":"지금 실업급여를 받고 있나요?","good":"NO","otherwise":"HARD",
             "parts":[{"n":1,"quote":"실업급여 수급 중인 자 제외"}],"anyOf":false,"types":[],"ageMin":0,"ageMax":0,"topic":"NONE"}],"skip":[]}""";
    static final String AGREE = "{\"results\":[{\"q\":1,\"satisfies\":\"NO\",\"same\":true}]}";
    static final String OPPOSITE = "{\"results\":[{\"q\":1,\"satisfies\":\"YES\",\"same\":true}]}";

    @Autowired JdbcTemplate jdbc;
    @Autowired QuestionStore store;
    @Autowired QuestionPrompts prompts;
    @Autowired FrequentPolicies frequent;
    @Autowired SidoNames sido;
    @Autowired ObjectMapper mapper;

    final Deque<String> replies = new ArrayDeque<>();
    int calls;
    long id;
    QuestionGenerator generator;

    @BeforeEach
    void setUp() {
        jdbc.update("UPDATE policy SET active = FALSE");   // 롤백된다. 이 시험은 정책 하나만 본다
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, extra_qualification, min_age, max_age, view_count)
                VALUES ('youth', 'T-QUESTION', '시험 정책', '실업급여 수급 중인 자 제외', 19, 39, 0)""");
        id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-QUESTION'", Long.class);
        GuideModel model = request -> {
            calls++;
            return new GeminiResult(replies.poll(), "STOP", 100, 10, 0, 110, "fake", 1);
        };
        generator = new QuestionGenerator(model, store, prompts, frequent, mapper, sido, "fake-model", null, 1, 30,
                BigDecimal.ONE, BigDecimal.ONE, new long[0]) {
            @Override
            ExecutorService pool() {
                return new Direct();   // 다른 스레드는 이 트랜잭션을 보지 못한다
            }
        };
    }

    @Test
    void 질문을_저장하고_같은_원문이면_다시_부르지_않는다() {
        replies.addAll(List.of(MADE, AGREE));
        assertEquals("DONE", generator.runNow(Scope.ALL, 0, false).status());
        PolicyQuestions shown = store.shown(id).orElseThrow();
        assertEquals("지금 실업급여를 받고 있나요?", shown.questions().get(0).question());
        assertTrue(shown.direct().isEmpty());

        generator.runNow(Scope.ALL, 0, false);
        assertEquals(2, calls, "만들기 1번 + 검사관 1번. 다시 돌려도 늘지 않는다");
        assertEquals(0, generator.pending());
    }

    @Test
    void 검사관의_판단이_다르면_질문을_버리고_원문을_남긴다() {
        replies.addAll(List.of(MADE, OPPOSITE, MADE, OPPOSITE));
        generator.runNow(Scope.ALL, 0, false);
        PolicyQuestions shown = store.shown(id).orElseThrow();
        assertTrue(shown.questions().isEmpty());
        assertEquals("실업급여 수급 중인 자 제외", shown.direct().get(0).sentence());
    }

    @Test
    void 원문이_바뀌면_다시_만들_때까지_옛_질문을_보이지_않는다() {
        replies.addAll(List.of(MADE, AGREE));
        generator.runNow(Scope.ALL, 0, false);
        jdbc.update("UPDATE policy SET extra_qualification = '무주택자' WHERE id = ?", id);
        assertFalse(store.shown(id).isPresent());
        assertEquals(1, generator.pending());
    }

    @Test
    void 질문_스위치나_출처_스위치를_끄면_보이지_않는다() {
        replies.addAll(List.of(MADE, AGREE));
        generator.runNow(Scope.ALL, 0, false);
        jdbc.update("UPDATE display_switch SET enabled = FALSE WHERE scope = 'screen:question'");
        assertFalse(store.shown(id).isPresent());
        jdbc.update("UPDATE display_switch SET enabled = TRUE WHERE scope = 'screen:question'");
        assertTrue(store.shown(id).isPresent());
        jdbc.update("UPDATE display_switch SET enabled = FALSE WHERE scope = 'source:youth'");
        assertFalse(store.shown(id).isPresent());
    }

    @Test
    void 매일_실행은_질문을_만든_적이_없는_정책에_돈을_쓰지_않는다() {
        assertEquals("DONE", generator.runNow(Scope.KNOWN, 0, false).status());
        assertEquals(0, calls);
        assertEquals(0, generator.pending());
    }

    static final class Direct extends AbstractExecutorService {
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
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }
}
