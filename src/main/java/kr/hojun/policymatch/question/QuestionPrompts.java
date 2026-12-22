package kr.hojun.policymatch.question;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import kr.hojun.policymatch.question.QuestionCheck.Draft;
import kr.hojun.policymatch.question.QuestionCheck.Part;
import org.springframework.stereotype.Component;

/**
 * 자격 질문 프롬프트 · 응답 스키마. 글은 src/main/resources/question/ 에 둔다.
 *
 * 배경: docs/decisions.md D-055
 */
@Component
class QuestionPrompts {

    /** 판 번호. 프롬프트 · 스키마 · 서버 검사 규칙을 고치면 올린다(배치가 다시 만든다). */
    static final String VERSION = "question-1";

    final String make = read("prompt-make.md");
    final String makeSchema = read("schema-make.json");
    final String verify = read("prompt-verify.md");
    final String verifySchema = read("schema-verify.json");

    /** 검사관에게 보낼 글: 원문 + 질문 목록. 만든 사람이 고른 답은 알리지 않는다. */
    static String verifyInput(QuestionInput input, List<Draft> drafts) {
        StringBuilder s = new StringBuilder("# 원문\n").append(input.text()).append("\n# 질문\n");
        for (int i = 0; i < drafts.size(); i++) {
            Draft d = drafts.get(i);
            s.append(i + 1).append(". ").append(d.question());
            if (d.anyOf()) {
                s.append(" (아래 근거를 보기로 보여 주고, 하나라도 해당하면 '네')");
            }
            s.append("\n   걸리는 유형: ").append(d.types().isEmpty() ? "모두" : String.join(", ", d.types()));
            if (d.minAge() != null || d.maxAge() != null) {
                s.append(" · 묻는 나이: ").append(d.minAge() == null ? "" : d.minAge() + "세부터 ")
                        .append(d.maxAge() == null ? "" : d.maxAge() + "세까지");
            }
            for (Part p : d.parts()) {
                s.append("\n   근거(").append(p.unit().n()).append("): ").append(p.quote().replaceAll("\\s+", " "));
            }
            s.append('\n');
        }
        return s.toString();
    }

    private static String read(String name) {
        try (InputStream in = QuestionPrompts.class.getResourceAsStream("/question/" + name)) {
            if (in == null) {
                throw new IllegalStateException("프롬프트 파일이 없습니다: /question/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
