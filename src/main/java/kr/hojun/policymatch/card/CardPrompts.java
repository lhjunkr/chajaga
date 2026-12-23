package kr.hojun.policymatch.card;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kr.hojun.policymatch.need.NeedTag;
import kr.hojun.policymatch.region.SidoNames;
import org.springframework.stereotype.Component;

/**
 * 카드 프롬프트 · 응답 스키마 읽기. 글은 src/main/resources/card/ 에 두고, 목록은 코드의 닫힌 목록에서 채운다.
 *
 *  - card  배치: 정책 원문 → 카드
 *  - parse 요청 ①: 문장 → 원하는 것(필요 태그) · 상황
 *  - pick  요청 ③: 문장 + 후보 카드 → 0~3점
 *  - near  3점이 없을 때만: 문장 + 가까운 정책 → 도움이 되는 이유
 *
 * 배경: docs/decisions.md D-054
 */
@Component
public class CardPrompts {

    /** 배치 프롬프트 판 번호. card 프롬프트 · 스키마 · 목록을 고치면 올린다(배치가 다시 만든다). parse · pick · near 와는 무관하다. */
    public static final String VERSION = "card-1";
    static final String NO_RESIDENCE = "NONE";

    private static final String DIR = "/card/";

    private final String card;
    private final String cardSchema;
    private final String parse;
    private final String parseSchema;
    private final String pick;
    private final String pickSchema;
    private final String near;
    private final String nearSchema;

    public CardPrompts(SidoNames sido) {
        this.card = read("prompt-card.md")
                .replace("{{KINDS}}", list(CardKind.values(), k -> k.name() + ": " + k.meaning()))
                .replace("{{TARGETS}}", list(CardTarget.values(), t -> t.name() + ": " + t.meaning())).strip();
        this.cardSchema = read("schema-card.json")
                .replace("{{KIND_ENUM}}", enumJson(names(CardKind.values())))
                .replace("{{TARGET_ENUM}}", enumJson(names(CardTarget.values())))
                .replace("{{SIDO_ENUM}}", enumJson(Stream.concat(Stream.of(NO_RESIDENCE),
                        sido.allCodes().stream().map(c -> sido.displayName(c).orElseThrow())).toList()));
        this.parse = read("prompt-parse.md")
                .replace("{{TAGS}}", list(NeedTag.values(), t -> t.name() + ": " + t.label() + " — " + t.meaning()))
                .replace("{{SITUATIONS}}", list(Situation.values(), s -> s.name() + ": " + s.meaning())).strip();
        this.parseSchema = read("schema-parse.json")
                .replace("{{TAG_ENUM}}", enumJson(names(NeedTag.values())))
                .replace("{{SITUATION_ENUM}}", enumJson(names(Situation.values())));
        this.pick = read("prompt-pick.md").strip();
        this.pickSchema = read("schema-pick.json");
        this.near = read("prompt-near.md").strip();
        this.nearSchema = read("schema-near.json");
    }

    public String card() {
        return card;
    }

    public String cardSchema() {
        return cardSchema;
    }

    public String parse() {
        return parse;
    }

    public String parseSchema() {
        return parseSchema;
    }

    public String pick() {
        return pick;
    }

    public String pickSchema() {
        return pickSchema;
    }

    public String near() {
        return near;
    }

    public String nearSchema() {
        return nearSchema;
    }

    private static <T> String list(T[] values, Function<T, String> line) {
        return Arrays.stream(values).map(v -> "- " + line.apply(v)).collect(Collectors.joining("\n"));
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private static String enumJson(List<String> names) {
        return names.stream().map(n -> "\"" + n + "\"").collect(Collectors.joining(", ", "[", "]"));
    }

    private static String read(String name) {
        try (InputStream in = CardPrompts.class.getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IllegalStateException("프롬프트 파일이 없습니다: " + DIR + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
