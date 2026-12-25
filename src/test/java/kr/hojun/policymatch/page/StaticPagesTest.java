package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    /** app.css 의 판 번호. 파일을 고치면 모든 화면에서 함께 올린다. 여기만 고치면 빠뜨린 화면을 시험이 알려 준다. */
    private static final String APP_CSS = "/css/app.css?v=12";
    private static final Pattern FONT = Pattern.compile("url\\(\"(/fonts/[\\w.-]+)\"\\)");
    private static final Pattern LOCAL_FILE = Pattern.compile("(?:href|src)=\"(/[\\w./-]+\\.(?:html|css|json|js))");

    /** 관리자 화면은 따로 바꾼다. start.html 은 옛 주소에서 첫 화면으로 옮겨 주기만 한다. */
    private static final List<String> NOT_STYLED = List.of("admin.html", "start.html");

    @Test
    void 모든_화면이_같은_디자인_파일을_쓴다() throws IOException {
        pages().forEach((name, html) -> {
            if (NOT_STYLED.contains(name)) {
                return;
            }
            assertTrue(html.contains(APP_CSS), name + " 이 app.css 를 쓴다");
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
    void 글꼴은_이_사이트에서_주고_라이선스를_함께_둔다() throws IOException {
        String css = Files.readString(STATIC.resolve("css/app.css"));
        assertFalse(css.contains("http://") || css.contains("https://") || css.contains("@import"), "바깥 주소를 부르지 않는다");
        Matcher m = FONT.matcher(css);
        int found = 0;
        while (m.find()) {
            assertTrue(Files.exists(STATIC.resolve(m.group(1).substring(1))), m.group(1));
            found++;
        }
        assertTrue(found == 2 && Files.exists(STATIC.resolve("fonts/LICENSE.txt")));
    }

    @Test
    void 첫_화면은_검색에_나오고_옛_주소는_첫_화면으로_옮긴다() throws IOException {
        Map<String, String> pages = pages();
        assertTrue(pages.get("index.html").contains("rel=\"canonical\" href=\"https://chajaga.com/\""));
        assertFalse(pages.get("index.html").contains("noindex"));
        assertTrue(pages.get("all.html").contains("rel=\"canonical\" href=\"https://chajaga.com/all.html\""));
        assertTrue(pages.get("start.html").contains("location.replace(\"/\" + location.hash)"));
    }

    @Test
    void 모든_화면에_앱_이름과_아이콘이_있다() throws IOException {
        pages().forEach((name, html) -> {
            if (NOT_STYLED.contains(name) || name.equals("parts.html") || name.equals("offline.html")) {
                return;
            }
            assertTrue(html.contains("rel=\"manifest\" href=\"/manifest.json\""), name + " 이 앱 정보를 가리킨다");
            assertTrue(html.contains("rel=\"apple-touch-icon\""), name + " 에 아이폰 아이콘이 있다");
        });
        Matcher m = Pattern.compile("\"(/icons/[\\w.-]+)\"").matcher(Files.readString(STATIC.resolve("manifest.json")));
        int icons = 0;
        while (m.find()) {
            assertTrue(Files.exists(STATIC.resolve(m.group(1).substring(1))), m.group(1));
            icons++;
        }
        assertTrue(icons == 3 && Files.exists(STATIC.resolve("icons/apple-touch-icon.png")));
    }

    @Test
    void 서비스_워커는_끊김_화면과_그_화면의_고정_파일만_저장한다() throws IOException {
        String sw = Files.readString(STATIC.resolve("sw.js"));
        Matcher list = Pattern.compile("const FILES = \\[(.*?)];", Pattern.DOTALL).matcher(sw);
        assertTrue(list.find());
        List<String> files = Stream.of(list.group(1).split(",")).map(f -> f.strip().replace("\"", "")).toList();
        assertEquals(List.of("OFFLINE", APP_CSS, "/fonts/Pretendard-Regular.subset.woff2", "/fonts/Pretendard-Bold.subset.woff2"), files);
        assertTrue(Files.exists(STATIC.resolve("offline.html")));
        // 받은 응답을 저장하는 코드가 없다 — 저장은 설치할 때의 FILES 한 곳뿐
        assertFalse(sw.contains(".put(") || sw.contains("cache.add("), "응답을 저장하지 않는다");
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
