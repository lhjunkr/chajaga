package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** 조건 질문의 순서 · 입력 확인 · 요약(condition-rules.js). Node 가 없는 컴퓨터에서는 건너뛴다. */
class ConditionRulesTest {

    @Test
    void 조건_질문_규칙이_시험을_통과한다() throws Exception {
        Process node;
        try {
            node = new ProcessBuilder("node", "src/test/js/condition-rules.test.mjs").redirectErrorStream(true).start();
        } catch (IOException e) {
            assumeTrue(false, "node 가 없어 건너뜀");
            return;
        }
        String out = new String(node.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, node.waitFor(), out);
    }
}
