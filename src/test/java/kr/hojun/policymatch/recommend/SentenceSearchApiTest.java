package kr.hojun.policymatch.recommend;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import kr.hojun.policymatch.guide.GeminiRequest;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * 문장으로 찾기를 HTTP 부터 실제 DB 까지 확인한다. Gemini 대신 가짜 모델을 쓴다(유료 호출 없음). 끝나면 롤백된다 (D-052).
 * 정책 카드가 준비되기 전의 기존 방식을 본다(기준 200% = 늘 닫힘). 카드 방식은 CardSentenceApiTest.
 * 시간 한도는 0.8초로 줄여 대체 경로를 빨리 확인한다.
 */
@SpringBootTest(properties = {"sentence.timeout-ms=800", "sentence.daily-ai-limit=1000", "card.min-coverage=2"})
@Transactional
@Import(SentenceSearchApiTest.FakeModelConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class SentenceSearchApiTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));
    static final String SECRET = "고양이 집사 월세 문장-7f3a";

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeModel model;

    MockMvc mvc;

    @TestConfiguration
    static class FakeModelConfig {
        @Bean
        @Primary
        FakeModel fakeSentenceModel() {
            return new FakeModel();
        }
    }

    /** parse(① 문장 → 태그) · pick(③ 후보 → 3개) 응답을 테스트마다 정한다. 받은 요청을 모두 남긴다. */
    static class FakeModel implements GuideModel {
        final List<GeminiRequest> requests = new CopyOnWriteArrayList<>();
        volatile Function<GeminiRequest, String> parse = r -> "{\"tags\":[\"RENT\"]}";
        volatile Function<GeminiRequest, String> pick = r -> "{\"picks\":[]}";
        volatile long delayMs = 0;

        @Override
        public GeminiResult generate(GeminiRequest request) {
            requests.add(request);
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            boolean isPick = request.responseSchemaJson().contains("picks");
            String text = (isPick ? pick : parse).apply(request);
            return new GeminiResult(text, "STOP", 100, 10, 0, 110, "fake", 1);
        }

        void reset() {
            requests.clear();
            parse = r -> "{\"tags\":[\"RENT\"]}";
            pick = r -> "{\"picks\":[]}";
            delayMs = 0;
        }

        boolean sawPick() {
            return requests.stream().anyMatch(r -> r.responseSchemaJson().contains("picks"));
        }
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        model.reset();
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
    }

    long policy(String title, LocalDate end, String applyUrl, String summary, String... tags) {
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, supervising_org, min_age, max_age, earn_cnd_se_cd,
                                    apply_end_date, apply_url, view_count)
                VALUES ('youth', ?, ?, '기관', 19, 39, '0043001', ?, ?, 0)""", "T-SEN-" + title, title, end, applyUrl);
        long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, "T-SEN-" + title);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) VALUES (?, '99')", id);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, 'housing.rent')", id);
        jdbc.update("INSERT INTO policy_job (policy_id, job_code) VALUES (?, '0013010')", id);
        jdbc.update("""
                INSERT INTO policy_need (policy_id, source_hash, status, summary, model, prompt_version, generated_at)
                VALUES (?, ?, 'READY', ?, 'm', 'v', NOW())""", id, "a".repeat(64), summary);
        for (String t : tags) {
            jdbc.update("INSERT INTO policy_need_tag (policy_id, need_tag) VALUES (?, ?)", id, t);
        }
        return id;
    }

    ResultActions ask(String sentence) throws Exception {
        return ask(25, sentence);
    }

    ResultActions ask(int age, String sentence) throws Exception {
        String body = JsonMapper.builder().build().writeValueAsString(Map.of("age", age, "sido", "99", "sentence", sentence));
        return mvc.perform(post("/api/v1/recommendations/sentence").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(r -> {
                    r.setRemoteAddr("203.0.113.133");
                    return r;
                }));
    }

    @Test
    void AI가_고른_정책을_추천_순서로_세우고_후보_밖_id는_버린다() throws Exception {
        long late = policy("늦은 월세", TODAY.plusDays(30), "https://www.bokjiro.go.kr/x", "월세를 지원해요", "RENT");
        long soon = policy("곧 마감 월세", TODAY.plusDays(3), "https://www.bokjiro.go.kr/x", "월세를 곧 마감해요", "RENT");
        policy("창업 공간", null, "https://www.bokjiro.go.kr/x", "창업 공간을 빌려줘요", "STARTUP");
        model.pick = r -> "{\"picks\":[{\"id\":" + late + ",\"reason\":\"월세 지원이라서 골랐어요\"},"
                + "{\"id\":999999999,\"reason\":\"지어낸 정책\"},{\"id\":" + soon + ",\"reason\":\"마감이 가까워요\"}]}";

        ask("월세가 너무 부담돼요")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("AI"))
                .andExpect(jsonPath("$.tagSource").value("AI"))
                .andExpect(jsonPath("$.tags[0].code").value("RENT"))
                .andExpect(jsonPath("$.candidates").value(2))
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) soon, (int) late)))
                .andExpect(jsonPath("$.items[0].reason").value("마감이 가까워요"));

        // 3단계에는 태그가 맞는 후보만 id · 제목 · 요약으로 보낸다
        GeminiRequest pick = model.requests.stream().filter(r -> r.responseSchemaJson().contains("picks")).findFirst().orElseThrow();
        assertTrue(pick.userText().contains(late + " | 늦은 월세 | 월세를 지원해요"));
        assertFalse(pick.userText().contains("창업 공간"));
    }

    @Test
    void AI가_빈_배열을_내면_못_찾았어요() throws Exception {
        policy("월세", null, "https://www.bokjiro.go.kr/x", "월세를 지원해요", "RENT");
        ask("월세 말고 다른 거요").andExpect(jsonPath("$.mode").value("AI")).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void 시간이_넘으면_낱말_태그로_대체해_추천_순서대로_준다() throws Exception {
        long late = policy("늦은 월세", TODAY.plusDays(30), "https://www.bokjiro.go.kr/x", "월세", "RENT");
        long soon = policy("곧 마감 월세", TODAY.plusDays(3), "https://www.bokjiro.go.kr/x", "월세", "RENT");
        model.delayMs = 1500;

        long started = System.nanoTime();
        ask("월세가 부담돼요")
                .andExpect(jsonPath("$.mode").value("TAGS"))
                .andExpect(jsonPath("$.tagSource").value("KEYWORD"))
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) soon, (int) late)))
                .andExpect(jsonPath("$.items[0].reason").value(nullValue()));
        long ms = (System.nanoTime() - started) / 1_000_000;
        assertTrue(ms < 1400, "시간 한도 0.8초 + 여유 안에 답해야 한다: " + ms + "ms");
    }

    @Test
    void 개인정보는_가려서_보내고_민감한_문장은_보내지_않는다() throws Exception {
        policy("월세", null, "https://www.bokjiro.go.kr/x", "월세", "RENT");
        ask("월세 문의 010-1234-5678 a@b.com").andExpect(status().isOk());
        String sent = model.requests.get(0).userText();
        assertTrue(sent.contains("[전화번호]") && sent.contains("[이메일]"), sent);
        assertFalse(sent.contains("1234-5678") || sent.contains("a@b.com"), sent);

        model.requests.clear();
        ask("우울해서 병원비랑 월세가 걱정돼요")
                .andExpect(jsonPath("$.route").value("SENSITIVE"))
                .andExpect(jsonPath("$.mode").value("TAGS"))
                .andExpect(jsonPath("$.items", hasSize(1)));
        assertTrue(model.requests.isEmpty(), "민감한 문장은 AI 로 보내지 않는다");
    }

    @Test
    void 대체_경로는_관련도로_3개를_먼저_고르고_그_안에서_추천_순서로_세운다() throws Exception {
        // 마감이 가까운 '확실한' 정책 3개보다, 문장과 낱말이 겹치는 정책이 뽑혀야 한다
        policy("마약 예방 교육", TODAY.plusDays(1), "https://www.bokjiro.go.kr/x", "예방 교육을 해요", "HEALTH");
        policy("아침밥 지원", TODAY.plusDays(2), "https://www.bokjiro.go.kr/x", "아침밥을 1천원에 줘요", "HEALTH");
        policy("체력 검정", TODAY.plusDays(3), "https://www.bokjiro.go.kr/x", "체력을 재 줘요", "HEALTH");
        long counsel = policy("마음 상담 바우처", null, "https://www.bokjiro.go.kr/x", "심리 상담 바우처를 줘요", "HEALTH");

        ask("요즘 마음이 힘들어서 상담을 받고 싶어요")
                .andExpect(jsonPath("$.route").value("SENSITIVE"))
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[2].policy.policyId").value((int) counsel));   // 상시라 3개 안에서는 맨 뒤
    }

    @Test
    void 낱말은_앞_2글자로_자르고_흔한_말은_뺀다() {
        assertEquals(List.of("마음", "힘들", "상담"), SentenceSearchService.words("요즘 마음이 힘들어서 상담을 받고 싶어요"));
        assertEquals(2, SentenceSearchService.overlap(List.of("마음", "상담", "월세"), "전국민 마음투자 | 심리 상담 바우처"));
    }

    @Test
    void 문장은_DB와_로그_어디에도_남지_않는다(CapturedOutput output) throws Exception {
        policy("월세", null, "https://www.bokjiro.go.kr/x", "월세", "RENT");
        ask(SECRET).andExpect(status().isOk());
        model.delayMs = 1500;
        ask(SECRET).andExpect(jsonPath("$.mode").value("TAGS"));   // 대체 경로의 경고 로그에도 없어야 한다
        model.delayMs = 0;
        model.parse = r -> "형식이 아님";
        ask(SECRET).andExpect(status().isOk());

        assertFalse(output.getAll().contains(SECRET), "로그에 문장이 있다");
        assertFalse(output.getAll().contains("고양이 집사"), "로그에 문장 일부가 있다");
        // 같은 트랜잭션이라 이 요청이 쓴 행도 보인다. 모든 글자 칼럼을 뒤진다
        List<Map<String, Object>> columns = jdbc.queryForList("""
                SELECT table_name AS t, column_name AS c FROM information_schema.columns
                WHERE table_schema = DATABASE() AND data_type IN ('varchar','text','mediumtext','longtext','char','json')
                  AND table_name <> 'flyway_schema_history'""");
        for (Map<String, Object> col : columns) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM `" + col.get("t") + "` WHERE CAST(`" + col.get("c")
                    + "` AS CHAR) LIKE ?", Integer.class, "%고양이 집사%");
            assertEquals(0, n, col.get("t") + "." + col.get("c") + " 에 문장이 있다");
        }
    }

    @Test
    void 만_18세_미만과_길이를_넘는_문장은_400() throws Exception {
        ask(17, "월세가 부담돼요").andExpect(status().isBadRequest());
        ask("가".repeat(201)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("문장은 2~200자로 적어 주세요."));
        ask(" ").andExpect(status().isBadRequest());
        assertFalse(model.sawPick());
        assertTrue(model.requests.isEmpty(), "검증에 실패하면 AI 를 부르지 않는다");
    }
}
