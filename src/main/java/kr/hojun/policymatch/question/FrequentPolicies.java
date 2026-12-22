package kr.hojun.policymatch.question;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 문장 추천에 자주 나오는 정책 순위. 질문을 먼저 만들 정책을 고를 때 쓴다.
 * scripts/frequent-policies.py 가 만든다. 번호는 DB 마다 다르므로 출처 + 원본 번호로 적는다.
 *
 * 배경: docs/decisions.md D-055
 */
@Component
class FrequentPolicies {

    private final List<Ref> refs;

    FrequentPolicies() {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                FrequentPolicies.class.getResourceAsStream("/question/frequent.tsv"), StandardCharsets.UTF_8))) {
            this.refs = in.lines().skip(1).map(l -> l.split("\t")).map(c -> new Ref(c[0], c[1])).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    List<Ref> ranked() {
        return refs;
    }

    record Ref(String source, String policyNo) {
    }
}
