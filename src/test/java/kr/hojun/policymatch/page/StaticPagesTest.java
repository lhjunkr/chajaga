package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** 화면 파일끼리 어긋나지 않는다: 같은 디자인 파일 · 끊어진 링크 없음 · 첫 화면만 대표 주소 (D-051). */
class StaticPagesTest {

    private static final Path STATIC = Path.of("src/main/resources/static");
    private static final Pattern LOCAL_FILE = Pattern.compile("(?:href|src)=\"(/[\\w./-]+\\.(?:html|css|js))");

    /** 관리자 화면은 따로 바꾼다. start.html 은 옛 주소에서 첫 화면으로 옮겨 주기만 한다. */
    private static final List<String> NOT_STYLED = List.of("admin.html", "start.html");

    @Test
    void 모든_화면이_같은_디자인_파일을_쓴다() throws IOException {
        pages().forEach((name, html) -> {
            if (NOT_STYLED.contains(name)) {
                return;
            }
            assertTrue(html.contains("/css/app.css?v=3"), name + " 이 app.css 를 쓴다");
            assertFalse(html.contains("<style"), name + " 에 따로 적은 스타일이 없다");
        });
    }

    @Test
    void 화면이_가리키는_파일이_모두_있다() throws IOException {
        pages().forEach((name, html) -> {
            Matcher m = LOCAL_FILE.matcher(html);
            while (m.find()) {
                assertTrue(Files.exists(STATIC.resolve(m.group(1).substring(1))), name + " → " + m.group(1));
            }
        });
    }

    @Test
    void 첫_화면은_검색에_나오고_옛_주소는_첫_화면으로_옮긴다() throws IOException {
        Map<String, String> pages = pages();
        assertTrue(pages.get("index.html").contains("rel=\"canonical\" href=\"https://chajaga.com/\""));
        assertFalse(pages.get("index.html").contains("noindex"));
        assertTrue(pages.get("all.html").contains("rel=\"canonical\" href=\"https://chajaga.com/all.html\""));
        assertTrue(pages.get("start.html").contains("location.replace(\"/\" + location.hash)"));
    }

    private static Map<String, String> pages() throws IOException {
        Map<String, String> out = new TreeMap<>();
        for (Path dir : List.of(STATIC, Path.of("src/main/resources/templates"))) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.filter(f -> f.toString().endsWith(".html")).toList()) {
                    out.put(p.getFileName().toString(), Files.readString(p));
                }
            }
        }
        return out;
    }
}
