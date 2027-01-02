package kr.hojun.policymatch.recommend;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import kr.hojun.policymatch.guide.GeminiRequest;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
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
 * 정책 카드 방식의 추천을 HTTP 부터 실제 DB 까지 확인한다(기준 0% = 늘 열림). Gemini 대신 가짜 모델을 쓴다. 끝나면 롤백된다 (D-054).
 */
@SpringBootTest(properties = {"sentence.timeout-ms=800", "sentence.daily-ai-limit=1000", "card.min-coverage=0"})
@Transactional
@Import(CardSentenceApiTest.FakeModelConfig.class)
class CardSentenceApiTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeModel model;

    MockMvc mvc;

    @TestConfiguration
    static class FakeModelConfig {
        @Bean
        @Primary
        FakeModel fakeCardModel() {
            return new FakeModel();
        }
    }

    /** ① parse 와 ③ 점수 응답을 테스트마다 정한다. pick 이 null 이면 시간 초과를 흉내 낸다. */
    static class FakeModel implements GuideModel {
        final List<GeminiRequest> requests = new CopyOnWriteArrayList<>();
        volatile String parse;
        volatile String pick;
        volatile String near;

        @Override
        public GeminiResult generate(GeminiRequest request) {
            requests.add(request);
            if (request.responseSchemaJson().contains("reasons")) {
                return new GeminiResult(near, "STOP", 100, 10, 0, 110, "fake", 1);
            }
            boolean isPick = request.responseSchemaJson().contains("scores");
            if (isPick && pick == null) {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return new GeminiResult(isPick ? pick : parse, "STOP", 100, 10, 0, 110, "fake", 1);
        }

        String sentList() {
            return requests.stream().filter(r -> r.responseSchemaJson().contains("scores")).findFirst().orElseThrow().userText();
        }
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        model.requests.clear();
        model.parse = "{\"wants\":[\"CASH\"],\"situations\":[\"JOB_SEEKING\"]}";
        model.pick = "{\"scores\":[]}";
        model.near = "{\"reasons\":[]}";
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
    }

    long policy(String title, LocalDate end, String... tags) {
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, supervising_org, min_age, max_age, earn_cnd_se_cd,
                                    apply_end_date, apply_url, view_count)
                VALUES ('youth', ?, ?, '기관', 19, 39, '0043001', ?, 'https://www.bokjiro.go.kr/x', 0)""", "T-CARD-" + title, title, end);
        long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, "T-CARD-" + title);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) VALUES (?, '99')", id);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, 'welfare.living')", id);
        jdbc.update("INSERT INTO policy_job (policy_id, job_code) VALUES (?, '0013010')", id);
        jdbc.update("""
                INSERT INTO policy_need (policy_id, source_hash, status, summary, model, prompt_version, generated_at)
                VALUES (?, ?, 'READY', ?, 'm', 'v', NOW())""", id, "a".repeat(64), title + " 요약");
        for (String t : tags) {
            jdbc.update("INSERT INTO policy_need_tag (policy_id, need_tag) VALUES (?, ?)", id, t);
        }
        return id;
    }

    long card(long id, String kinds, String targets, String targetText, boolean checked, String residence) {
        jdbc.update("""
                INSERT INTO policy_card (policy_id, source_hash, status, summary, kinds, amount_text, targets, target_text,
                                         target_checked, residence_sido, model, prompt_version, generated_at)
                VALUES (?, ?, 'READY', '돈을 줘요', ?, '월 50만원', ?, ?, ?, ?, 'm', 'v', NOW())""", id, "a".repeat(64), json(kinds),
                json(targets), targetText, checked, residence);
        return id;
    }

    static String json(String names) {
        return List.of(names.split(",")).stream().map(n -> "\"" + n + "\"").collect(Collectors.joining(",", "[", "]"));
    }

    static String scores(Object... idScore) {
        StringBuilder out = new StringBuilder("{\"scores\":[");
        for (int i = 0; i < idScore.length; i += 2) {
            out.append(i == 0 ? "" : ",").append("{\"id\":").append(idScore[i]).append(",\"score\":").append(idScore[i + 1])
                    .append(",\"reason\":\"이유\"}");
        }
        return out.append("]}").toString();
    }

    ResultActions ask(String sentence) throws Exception {
        String body = JsonMapper.builder().build().writeValueAsString(Map.of("age", 25, "sido", "99", "sentence", sentence));
        return mvc.perform(post("/api/v1/recommendations/sentence").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(r -> {
                    r.setRemoteAddr("203.0.113.154");
                    return r;
                })).andExpect(status().isOk());
    }

    ResultActions byConditions() throws Exception {
        return mvc.perform(get("/api/v1/recommendations?age=25&sido=99").with(r -> {
            r.setRemoteAddr("203.0.113.155");
            return r;
        })).andExpect(status().isOk());
    }

    @Test
    void 분야를_고르지_않은_추천은_채용_공고를_빼고_남은_정책이_모두_대상이_아니면_다시_넣는다() throws Exception {
        long recruit = card(policy("채용 공고", TODAY), "JOB", "ANYONE", null, true, null);
        jdbc.update("UPDATE policy_category SET category_code = 'recruit.regular' WHERE policy_id = ?", recruit);
        long open = card(policy("생활비", null), "CASH", "ANYONE", null, true, null);

        byConditions().andExpect(jsonPath("$.candidates").value(1))
                .andExpect(jsonPath("$.items[*].policyId", contains((int) open)));

        // 채용 아닌 정책이 있어도 신청 대상이 달라 모두 빠지면 0건이다
        jdbc.update("UPDATE policy_card SET targets = '[\"BORDERLINE\"]', target_text = '경계선지능 청년' WHERE policy_id = ?", open);
        byConditions().andExpect(jsonPath("$.candidates").value(1))
                .andExpect(jsonPath("$.items[*].policyId", contains((int) recruit)))
                .andExpect(jsonPath("$.excluded.count").value(1));
    }

    @Test
    void 특정_대상_정책은_빼고_건수와_목록을_알린다() throws Exception {
        long open = card(policy("구직 수당", null, "CASH"), "CASH", "ANYONE", null, true, null);
        long slow = card(policy("경계선 수당", null, "CASH"), "CASH", "BORDERLINE", "경계선지능 청년", true, null);
        model.pick = scores(open, 3, slow, 3);

        ask("취업 준비하는데 생활비가 부족해")
                .andExpect(jsonPath("$.mode").value("AI"))
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) open)))
                .andExpect(jsonPath("$.items[0].policy.card.kinds", contains("현금")))
                .andExpect(jsonPath("$.items[0].policy.card.amount").value("월 50만원"))
                .andExpect(jsonPath("$.items[0].policy.card.target").value("누구나"))
                .andExpect(jsonPath("$.excluded.count").value(1))
                .andExpect(jsonPath("$.excluded.items[0].policyId").value((int) slow))
                .andExpect(jsonPath("$.excluded.items[0].target").value("경계선지능"));
        assertFalse(model.sentList().contains("경계선"), "뺀 정책은 AI 에 보내지 않는다");
    }

    @Test
    void 문장에_대상이_적혀_있으면_넣고_민감한_낱말이면_AI_없이_찾는다() throws Exception {
        card(policy("구직 수당", TODAY.plusDays(2), "CASH"), "CASH", "ANYONE", null, true, null);
        long slow = card(policy("경계선 수당", null, "CASH"), "CASH", "BORDERLINE", "경계선지능 청년", true, null);

        ask("느린 학습자인데 생활비가 부족해요")
                .andExpect(jsonPath("$.route").value("SENSITIVE"))
                .andExpect(jsonPath("$.items[0].policy.policyId").value((int) slow))
                .andExpect(jsonPath("$.excluded.count").value(0));
        assertTrue(model.requests.isEmpty());
    }

    @Test
    void 원하는_것과_주는_것이_다르면_AI가_골라도_나오지_않는다() throws Exception {
        long cash = card(policy("구직 수당", null, "CASH"), "CASH", "ANYONE", null, true, null);
        long counsel = card(policy("구직 상담", null, "CASH"), "COUNSEL", "ANYONE", null, true, null);
        model.pick = scores(counsel, 3, cash, 3);

        ask("취업 준비하는데 생활비가 부족해").andExpect(jsonPath("$.items[*].policy.policyId", contains((int) cash)));
    }

    @Test
    void 점수가_3점이_있으면_3점만_추천한다() throws Exception {
        long a = card(policy("수당 가", null, "CASH"), "CASH", "ANYONE", null, true, null);
        long b = card(policy("수당 나", TODAY.plusDays(2), "CASH"), "CASH", "ANYONE", null, true, null);
        model.pick = scores(a, 3, b, 2);
        ask("생활비가 부족해").andExpect(jsonPath("$.near").value(false))
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) a)));
    }

    @Test
    void 점수가_3점이_없으면_2점을_추천_순서대로_최대_3개_이유와_함께_보인다() throws Exception {
        long late = card(policy("학생 수당", TODAY.plusDays(60), "CASH"), "CASH", "STUDENT", "대학생", true, null);
        long soon = card(policy("마감 수당", TODAY.plusDays(2), "CASH"), "CASH", "ANYONE", null, true, null);
        long mid = card(policy("중간 수당", TODAY.plusDays(20), "CASH"), "CASH", "ANYONE", null, true, null);
        long open = card(policy("상시 수당", null, "CASH"), "CASH", "ANYONE", null, true, null);
        model.parse = "{\"wants\":[\"CASH\"],\"situations\":[\"STUDENT\"]}";
        model.pick = scores(open, 2, late, 2, mid, 2, soon, 2);
        model.near = "{\"reasons\":[{\"id\":" + soon + ",\"reason\":\"생활비에 도움이 될 수 있어요\"},{\"id\":" + open + ",\"reason\":\"보이지 않는 정책\"}]}";

        ask("대학교 다니는데 생활비가 부족해").andExpect(jsonPath("$.mode").value("AI")).andExpect(jsonPath("$.near").value(true))
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) soon, (int) mid, (int) late)))
                .andExpect(jsonPath("$.items[0].reason").value("생활비에 도움이 될 수 있어요"))
                .andExpect(jsonPath("$.items[1].reason").value(nullValue()));
    }

    @Test
    void 가까운_정책에는_신청_대상이_다른_정책을_넣지_않는다() throws Exception {
        long artist = card(policy("예술인 수당", TODAY.plusDays(1), "CASH"), "CASH", "ARTIST", "예술인", true, null);
        card(policy("장애 수당", TODAY.plusDays(1), "CASH"), "CASH", "DISABLED", "장애인", true, null);
        model.pick = scores(artist, 2);

        ask("취업 준비하는데 생활비가 부족해").andExpect(jsonPath("$.near").value(false)).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void 점수가_2점도_없으면_아무것도_보이지_않는다() throws Exception {
        long cash = card(policy("구직 수당", null, "CASH"), "CASH", "ANYONE", null, true, null);
        card(policy("생활비 수당", null, "CASH"), "CASH", "ANYONE", null, true, null);
        model.pick = scores(cash, 1);

        ask("생활비가 부족해").andExpect(jsonPath("$.mode").value("AI")).andExpect(jsonPath("$.near").value(false))
                .andExpect(jsonPath("$.items", hasSize(0)));
        assertTrue(model.requests.stream().noneMatch(r -> r.responseSchemaJson().contains("reasons")), "보일 것이 없으면 이유를 묻지 않는다");
    }

    @Test
    void 원하는_것을_읽지_못하면_가까운_정책을_보이지_않는다() throws Exception {
        long cash = card(policy("자립준비청년 수당", null, "CASH"), "CASH", "CARE_LEAVER", "자립준비청년", true, null);
        model.parse = "{\"wants\":[],\"situations\":[]}";
        model.pick = scores(cash, 2);

        ask("보육원에서 나왔어요").andExpect(jsonPath("$.mode").value("AI"))
                .andExpect(jsonPath("$.near").value(false)).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void 대학생이_적은_문장에는_대학원생_전용_정책을_뺀다() throws Exception {
        long grad = card(policy("대학원 수당", null, "CASH"), "CASH", "STUDENT", "이공계 대학원생", true, null);
        long both = card(policy("학생 수당", null, "CASH"), "CASH", "STUDENT", "이공계 대학(원)생", true, null);
        model.parse = "{\"wants\":[\"CASH\"],\"situations\":[\"STUDENT\"]}";
        model.pick = scores(grad, 3, both, 3);

        ask("대학교 4학년이고 생활비가 부족해")
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) both)))
                .andExpect(jsonPath("$.excluded.items[0].target").value("대학원생"));
        ask("대학교 졸업하고 대학원 다니는데 생활비가 부족해").andExpect(jsonPath("$.items", hasSize(2)));
    }

    @Test
    void 상황이_맞는_정책이_먼저고_흔한_대상이_다르면_뒤로_간다() throws Exception {
        long student = card(policy("학생 수당", TODAY.plusDays(1), "CASH"), "CASH", "STUDENT", "대학생", true, null);
        long soon = card(policy("마감 수당", TODAY.plusDays(2), "CASH"), "CASH", "ANYONE", null, true, null);
        long seek = card(policy("구직 수당", null, "CASH", "JOB_SEEK"), "CASH", "ANYONE", null, true, null);
        model.pick = scores(student, 3, soon, 3, seek, 3);

        ask("취업 준비하는데 생활비가 부족해")
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) seek, (int) soon, (int) student)));
    }

    @Test
    void 카드가_없거나_근거가_없으면_빼지_않고_대상_확인_필요로_보인다() throws Exception {
        long none = policy("카드 없음", TODAY.plusDays(1), "CASH");
        long unchecked = card(policy("근거 없음", null, "CASH"), "CASH", "DISABLED", "장애인", false, null);
        model.pick = scores(none, 3, unchecked, 3);

        ask("생활비가 부족해")
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) none, (int) unchecked)))
                .andExpect(jsonPath("$.items[0].policy.card.targetCheck").value(true))
                .andExpect(jsonPath("$.items[1].policy.card.targetCheck").value(true))
                .andExpect(jsonPath("$.excluded.count").value(0));
    }

    @Test
    void 고르기가_늦으면_같은_규칙으로_거른_앞_3개로_대체한다() throws Exception {
        long cash = card(policy("구직 수당", null, "CASH"), "CASH", "ANYONE", null, true, null);
        card(policy("구직 상담", TODAY.plusDays(1), "CASH"), "COUNSEL", "ANYONE", null, true, null);
        card(policy("장애 수당", TODAY.plusDays(1), "CASH"), "CASH", "DISABLED", "장애인", true, null);
        model.pick = null;

        ask("생활비가 부족해").andExpect(jsonPath("$.mode").value("TAGS"))
                .andExpect(jsonPath("$.items[*].policy.policyId", contains((int) cash)));
    }

    @Test
    void 조건_추천도_특정_대상과_다른_지역_정책을_뺀다() throws Exception {
        long open = card(policy("누구나", null), "COST", "ANYONE", null, true, null);
        long student = card(policy("학생", TODAY.plusDays(1)), "COST", "STUDENT", "대학생", true, null);
        card(policy("경계선", TODAY.plusDays(1)), "COUNSEL", "BORDERLINE", "경계선지능 청년", true, null);
        card(policy("다른 지역", TODAY.plusDays(1)), "COST", "ANYONE", null, true, "11");

        byConditions()
                .andExpect(jsonPath("$.items[*].policyId", contains((int) open, (int) student)))
                .andExpect(jsonPath("$.items[0].card.summary").value("돈을 줘요"))
                .andExpect(jsonPath("$.excluded.count").value(2));
    }

    @Test
    void 출처에_나이와_거주지_칸이_비어도_근거_문장으로_뺀다() throws Exception {
        long open = card(policy("누구나", null), "COST", "ANYONE", null, true, null);
        startup(card(policy("중장년", null), "COST", "ANYONE", null, true, null), "창업을 희망하는 만 40세 이상 중장년인 자");
        startup(card(policy("경기 창업", null), "COST", "ANYONE", null, true, null), "공고일 기준 경기도 거주하는 예비창업자");
        long either = startup(card(policy("둘 중 하나", null), "COST", "ANYONE", null, true, null), "만 40세 이상 또는 청년");
        long unchecked = startup(card(policy("근거 미확인", null), "COST", "ANYONE", null, false, null), "만 40세 이상");

        byConditions()
                .andExpect(jsonPath("$.items[*].policyId", containsInAnyOrder((int) open, (int) either, (int) unchecked)))
                .andExpect(jsonPath("$.excluded.items[*].target", containsInAnyOrder("만 40세 이상", "경기 거주자")));
    }

    /** K-Startup 공고처럼 나이 칸을 비우고 카드 근거만 남긴다. */
    long startup(long id, String evidence) {
        jdbc.update("UPDATE policy SET source = 'kstartup', min_age = NULL, max_age = NULL WHERE id = ?", id);
        jdbc.update("UPDATE policy_card SET target_evidence = ? WHERE policy_id = ?", evidence, id);
        return id;
    }

    @Test
    void 원하는_것을_모르면_주는_것이_다른_정책을_섞는다() throws Exception {
        long cash1 = card(policy("자립준비청년 수당", TODAY.plusDays(1)), "CASH", "CARE_LEAVER", "자립준비청년", true, null);
        card(policy("자립준비청년 정착금", TODAY.plusDays(2)), "CASH", "CARE_LEAVER", "자립준비청년", true, null);
        long home = card(policy("자립준비청년 주거", null), "HOUSING", "CARE_LEAVER", "자립준비청년", true, null);
        model.parse = "{\"wants\":[],\"situations\":[]}";
        model.pick = null;

        ask("보육원에서 나왔는데 도움받을 게 있을까요")
                .andExpect(jsonPath("$.items[0].policy.policyId").value((int) cash1))
                .andExpect(jsonPath("$.items[1].policy.policyId").value((int) home));
    }

    @Test
    void AI에는_고용형태와_문장에_없는_대상을_함께_보낸다() throws Exception {
        long job = card(policy("공단 직원 채용", null, "CASH"), "CASH", "ANYONE", null, true, null);
        jdbc.update("UPDATE policy SET source = 'alio', support_content = '고용형태: 정규직\\n채용 구분: 신입' WHERE id = ?", job);
        card(policy("예술인 수당", null, "CASH"), "CASH", "ARTIST", "예술인", true, null);

        ask("취업 준비하는데 생활비가 부족해").andExpect(status().isOk());
        assertTrue(model.sentList().contains("현금(정규직)"), model.sentList());
        assertTrue(model.sentList().contains("예술인 (문장에 없는 대상)"), model.sentList());
    }

    @Test
    void 보육원에서_나온_사람에게_쉼터_퇴소자_정책은_빼고_쉼터를_말하면_넣는다() throws Exception {
        long care = card(policy("자립수당", null, "CASH"), "CASH", "CARE_LEAVER", "자립준비청년", true, null);
        long shelter = card(policy("자립지원수당", null, "CASH"), "CASH", "CARE_LEAVER", "시설 퇴소 및 사례관리 청소년", true, null);
        model.pick = null;

        ask("보육원에서 나와 혼자 살고 있어요").andExpect(jsonPath("$.items[*].policy.policyId", contains((int) care)));
        ask("청소년 쉼터에서 나왔는데 생활비가 부족해요")
                .andExpect(jsonPath("$.items[?(@.policy.policyId == " + shelter + ")]", hasSize(1)));
    }
}
