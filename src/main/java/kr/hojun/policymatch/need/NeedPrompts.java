package kr.hojun.policymatch.need;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 필요 태그 프롬프트 3개 · 응답 스키마 3개 읽기. 글은 src/main/resources/need/ 에 두고, 태그 목록은 {@link NeedTag} 에서 채운다
 * → 태그를 고치면 세 프롬프트 · 스키마가 함께 바뀐다.
 *
 *  - tag   배치: 정책 원문 → 태그 0~3개 + 한 줄 요약
 *  - parse 요청 ①: 사용자 문장 → 태그 0~3개
 *  - pick  요청 ③: 문장 + 후보(id · 제목 · 요약) → 최대 3개 + 이유
 *
 * 배경: docs/decisions.md D-052
 */
public final class NeedPrompts {

    /** 프롬프트 판 번호. 프롬프트 · 스키마 · 태그 목록을 고치면 올린다(배치가 다시 만든다). */
    public static final String VERSION = "need-2";

    private static final String DIR = "/need/";

    private final String tag;
    private final String parse;
    private final String pick;
    private final String tagSchema;
    private final String parseSchema;
    private final String pickSchema;

    public NeedPrompts() {
        String list = Arrays.stream(NeedTag.values())
                .map(t -> "- " + t.name() + ": " + t.label() + " — " + t.meaning())
                .collect(Collectors.joining("\n"));
        String enumJson = Arrays.stream(NeedTag.values()).map(t -> "\"" + t.name() + "\"")
                .collect(Collectors.joining(", ", "[", "]"));
        this.tag = read("prompt-tag.md").replace("{{TAGS}}", list).strip();
        this.parse = read("prompt-parse.md").replace("{{TAGS}}", list).strip();
        this.pick = read("prompt-pick.md").strip();
        this.tagSchema = read("schema-tag.json").replace("{{TAG_ENUM}}", enumJson);
        this.parseSchema = read("schema-parse.json").replace("{{TAG_ENUM}}", enumJson);
        this.pickSchema = read("schema-pick.json");
    }

    public String tag() {
        return tag;
    }

    public String parse() {
        return parse;
    }

    public String pick() {
        return pick;
    }

    public String tagSchema() {
        return tagSchema;
    }

    public String parseSchema() {
        return parseSchema;
    }

    public String pickSchema() {
        return pickSchema;
    }

    private static String read(String name) {
        try (InputStream in = NeedPrompts.class.getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IllegalStateException("프롬프트 파일이 없습니다: " + DIR + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
