package kr.hojun.policymatch.need;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 필요 태그 목록 · 낱말 대체 규칙 · 배치 응답 거르기 (D-052). */
class NeedTagTest {

    @Test
    void 태그는_15개이고_이름으로만_찾는다() {
        assertEquals(15, NeedTag.values().length);
        assertEquals(NeedTag.RENT, NeedTag.of(" RENT ").orElseThrow());
        assertTrue(NeedTag.of("PARTICIPATE").isEmpty());
        assertTrue(NeedTag.of(null).isEmpty());
    }

    @Test
    void 낱말_규칙은_공백을_무시하고_여러_태그를_뽑는다() {
        assertEquals(Set.of(NeedTag.RENT), NeedTag.fromKeywords("월 세가 너무 부담돼요"));
        assertEquals(Set.of(NeedTag.STARTUP, NeedTag.LOAN), NeedTag.fromKeywords("창업하려는데 대출이 필요해요"));
        assertEquals(Set.of(NeedTag.TRANSPORT), NeedTag.fromKeywords("k패스 환급"));
        assertTrue(NeedTag.fromKeywords("오늘 날씨 어때").isEmpty());
    }

    @Test
    void 배치_응답에서_목록_밖_겹친_값을_버리고_3개까지_받는다() {
        var json = JsonMapper.builder().build().readTree("""
                {"tags":["RENT","NOPE","RENT","HOME","LOAN","CASH"],"summary":"  청년에게\\n월세를 지원해요 "}""");
        NeedTagger.Parsed p = NeedTagger.parse(json);
        assertEquals(java.util.List.of(NeedTag.RENT, NeedTag.HOME, NeedTag.LOAN), p.tags());
        assertEquals("청년에게 월세를 지원해요", p.summary());
    }

    @Test
    void 입력은_칸마다_길이를_자르고_빈_칸은_뺀다() {
        String text = NeedInput.build(java.util.Map.of("title", "청년 월세", "description", "가".repeat(700), "support_content", " "));
        assertTrue(text.startsWith("[제목]\n청년 월세\n\n[정책 설명]\n"));
        assertTrue(text.endsWith("가".repeat(600) + "…"));
        assertTrue(!text.contains("[지원 내용]"));
    }

    @Test
    void 프롬프트에_태그_목록과_스키마_enum이_채워진다() {
        NeedPrompts p = new NeedPrompts();
        assertTrue(p.tag().contains("- FAMILY: 결혼 · 출산 · 육아"));
        assertTrue(p.parse().contains("- RENT: 월세 · 전세"));
        assertTrue(p.tagSchema().contains("\"JOB_OPENING\""));
        assertTrue(!p.parseSchema().contains("{{"));
        JsonMapper.builder().build().readTree(p.tagSchema());
        JsonMapper.builder().build().readTree(p.parseSchema());
        JsonMapper.builder().build().readTree(p.pickSchema());
    }
}
