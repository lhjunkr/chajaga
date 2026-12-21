package kr.hojun.policymatch.journey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** 비회원 화면(journey-store.js)이 쓰는 전이 표가 서버의 JourneyState 와 같다 (D-050). */
class JourneyScriptTest {

    @Test
    void 화면의_전이_표는_서버와_같다() throws Exception {
        String script = Files.readString(Path.of("src/main/resources/static/js/journey-store.js"));
        Matcher table = Pattern.compile("const NEXT = \\{(.*?)};", Pattern.DOTALL).matcher(script);
        assertTrue(table.find());

        Map<String, Set<String>> screen = new HashMap<>();
        Matcher row = Pattern.compile("\"(\\w+)\": \\[(.*?)]").matcher(table.group(1));
        while (row.find()) {
            Set<String> next = new TreeSet<>();
            Pattern.compile("\\w+").matcher(row.group(2)).results().forEach(m -> next.add(m.group()));
            screen.put(row.group(1), next);
        }

        Map<String, Set<String>> server = new HashMap<>();
        for (JourneyState state : JourneyState.values()) {
            Set<String> next = new TreeSet<>();
            state.next().forEach(s -> next.add(s.name()));
            server.put(state.name(), next);
        }
        assertEquals(server, screen);
    }
}
