package kr.hojun.policymatch.question;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** 원문에서 읽을 수 있는 조건 · 금액 · 서류를 고르는 화면 규칙(plain-rules.js). Node 가 없는 컴퓨터에서는 건너뛴다 (D-072). */
class PlainRulesTest {

    @Test
    void 화면_규칙이_시험을_통과한다() throws Exception {
        Process node;
        try {
            node = new ProcessBuilder("node", "src/test/js/plain-rules.test.mjs").redirectErrorStream(true).start();
        } catch (IOException e) {
            assumeTrue(false, "node 가 없어 건너뜀");
            return;
        }
        String out = new String(node.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, node.waitFor(), out);
    }
}
