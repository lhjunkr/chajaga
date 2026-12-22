package kr.hojun.policymatch.question;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** 답에 따라 다음 질문 · 결과 · 유형을 정하는 화면 규칙(check-rules.js). Node 가 없는 컴퓨터에서는 건너뛴다 (D-055). */
class CheckRulesTest {

    @Test
    void 화면_규칙이_시험을_통과한다() throws Exception {
        Process node;
        try {
            node = new ProcessBuilder("node", "src/test/js/check-rules.test.mjs").redirectErrorStream(true).start();
        } catch (IOException e) {
            assumeTrue(false, "node 가 없어 건너뜀");
            return;
        }
        String out = new String(node.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, node.waitFor(), out);
    }
}
