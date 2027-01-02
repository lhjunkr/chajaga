package kr.hojun.policymatch.recommend;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import kr.hojun.policymatch.match.MatchRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** 추천 API 를 HTTP 부터 실제 DB 까지 확인한다. 끝나면 롤백된다 (D-046). 정책 카드가 준비되기 전의 기존 방식(기준 200% = 늘 닫힘). */
@SpringBootTest(properties = "card.min-coverage=2")
@Transactional
class RecommendationApiTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired PolicyRelationRule rule;
    @Autowired MatchRateLimiter limiter;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
    }

    long policy(String title, String org, String chip, LocalDate end, String applyUrl) {
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, supervising_org, min_age, max_age, earn_cnd_se_cd,
                                    apply_end_date, apply_url, view_count)
                VALUES ('youth', ?, ?, ?, 19, 39, '0043001', ?, ?, 0)""", "T-REC-" + title, title, org, end, applyUrl);
        long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, "T-REC-" + title);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) VALUES (?, '99')", id);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, ?)", id, chip);
        jdbc.update("INSERT INTO policy_job (policy_id, job_code) VALUES (?, '0013010')", id);
        return id;
    }

    void chip(long policyId, String chip) {
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, ?)", policyId, chip);
    }

    void guide(long policyId, String field, String fieldStatus, String json) {
        jdbc.update("""
                INSERT INTO guide (policy_id, source_hash, status, model, prompt_version, generated_at)
                VALUES (?, ?, 'READY', 'm', 'v', NOW()) ON DUPLICATE KEY UPDATE model = 'm'""", policyId, "a".repeat(64));
        jdbc.update("INSERT INTO guide_field (guide_id, field, status, value_json) SELECT id, ?, ?, ? FROM guide WHERE policy_id = ?",
                field, fieldStatus, json, policyId);
    }

    ResultActions call(String query, String ip) throws Exception {
        return mvc.perform(get("/api/v1/recommendations?" + query).with(r -> {
            r.setRemoteAddr(ip);
            return r;
        }));
    }

    ResultActions call(String query) throws Exception {
        return call(query, "203.0.113.91");
    }

    @Test
    void 목적으로_거르고_순서대로_3개와_경로를_준다() throws Exception {
        long always = policy("상시", "기관", "housing.rent", null, "https://www.bokjiro.go.kr/x");
        long late = policy("늦은 마감", "기관", "housing.rent", TODAY.plusDays(30), null);
        long soon = policy("곧 마감", "기관", "housing.house", TODAY.plusDays(7), "https://www.kosaf.go.kr/x");
        long none = policy("기업 신청", "기관", "housing.rent", TODAY, "https://www.bokjiro.go.kr/x");
        policy("다른 분야", "기관", "education.skills", TODAY, "https://www.bokjiro.go.kr/x");
        jdbc.update("UPDATE policy SET apply_method = '방문 접수' WHERE id = ?", late);
        guide(none, "apply_mode", "PASS", "{\"evidence\":[],\"values\":[\"NONE\"]}");

        call("age=25&sido=99&purpose=housing")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates").value(4))
                .andExpect(jsonPath("$.items[*].policyId", contains((int) soon, (int) late, (int) always)))
                .andExpect(jsonPath("$.items[0].rank").value(1))
                .andExpect(jsonPath("$.items[0].certain").value(true))
                .andExpect(jsonPath("$.items[0].deadlineSoon").value(true))
                .andExpect(jsonPath("$.items[0].applyEndDate").value(TODAY.plusDays(7).toString()))
                .andExpect(jsonPath("$.items[0].route.site").isEmpty())           // 한국장학재단: 미확인 템플릿
                .andExpect(jsonPath("$.items[1].route.kind").value("TEXT"))
                .andExpect(jsonPath("$.items[1].route.method").value("방문 접수"))
                .andExpect(jsonPath("$.items[2].route.site.code").value("bokjiro"))
                .andExpect(jsonPath("$.items[2].route.buttonLabel").value("신청 사이트 열기"));
    }

    @Test
    void 가이드_값은_검증을_통과하고_스위치가_켜졌을_때만_쓴다() throws Exception {
        long small = policy("가", "기관", "housing.rent", TODAY.plusDays(20), "https://a.kr");
        long big = policy("나", "기관", "housing.rent", TODAY.plusDays(30), "https://a.kr");
        guide(big, "benefit_amount", "PASS", "{\"annual_krw\":2400000}");
        guide(big, "apply_mode", "FAIL_EVIDENCE", "{\"values\":[\"NONE\"]}");
        guide(small, "benefit_amount", "PASS", "{\"annual_krw\":null}");

        call("age=25&sido=99").andExpect(jsonPath("$.items[*].policyId", contains((int) small, (int) big)))
                .andExpect(jsonPath("$.items[1].annualKrw").isEmpty())
                .andExpect(jsonPath("$.items[1].route.noRoute").value(false));

        jdbc.update("UPDATE display_switch SET enabled = TRUE WHERE scope = 'field:benefit_amount'");
        call("age=25&sido=99").andExpect(jsonPath("$.items[*].policyId", contains((int) big, (int) small)))
                .andExpect(jsonPath("$.items[0].annualKrw").value(2400000));

        jdbc.update("UPDATE display_switch SET enabled = FALSE WHERE scope = 'source:youth'");
        call("age=25&sido=99").andExpect(jsonPath("$.items[0].policyId").value((int) small));
    }

    @Test
    void 소득_미충족은_추천하지_않는다() throws Exception {
        long id = policy("소득 제한", "기관", "housing.rent", null, "https://a.kr");
        jdbc.update("UPDATE policy SET earn_cnd_se_cd = '0043002', earn_max_amt = 5000 WHERE id = ?", id);

        call("age=25&sido=99&income=5000").andExpect(jsonPath("$.candidates").value(1));
        call("age=25&sido=99&income=5001").andExpect(jsonPath("$.candidates").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
        call("age=25&sido=99").andExpect(jsonPath("$.items[0].checks", contains("INCOME")));
    }

    @Test
    void 중복_불가_규칙을_제목과_기관으로_연결하고_추천에서_하나만_낸다() throws Exception {
        long rent = policy("2099 청년 월세 지원", "서울특별시 주택실", "housing.rent", TODAY.plusDays(9), "https://a.kr");
        long molit = policy("(국토부) 99년 청년월세 지원사업", "국토교통부", "housing.rent", TODAY.plusDays(10), "https://a.kr");
        long allowance = policy("서울 청년수당", "청년사업담당관", "welfare.living", TODAY.plusDays(11), "https://a.kr");
        long loan = policy("청년전용 보증부 월세대출", "국토교통부", "housing.rent", TODAY.plusDays(12), "https://a.kr");

        rule.link();
        assertEquals(0, rule.link(), "다시 돌려도 늘지 않는다");
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM policy_relation WHERE policy_a = ? AND policy_b IN (?, ?, ?)
                AND origin = 'HUMAN' AND confirmed = TRUE""", Integer.class, rent, molit, allowance, loan));

        call("age=25&sido=99").andExpect(jsonPath("$.items[*].policyId", contains((int) rent, (int) loan)))
                .andExpect(jsonPath("$.items[0].relations.length()").value(2))
                .andExpect(jsonPath("$.items[0].relations[0].type").value("EXCLUSIVE"));

        jdbc.update("UPDATE policy_relation SET confirmed = FALSE WHERE policy_a = ?", rent);
        assertEquals(0, rule.link(), "사람이 끈 관계를 다시 켜지 않는다");
        call("age=25&sido=99").andExpect(jsonPath("$.items[*].policyId", contains((int) rent, (int) molit, (int) allowance)));
    }

    @Test
    void 분야를_고르지_않으면_채용만_있는_정책은_빠지고_다른_분야에도_있는_정책은_남는다() throws Exception {
        long recruitOnly = policy("채용 공고", "기관", "recruit.regular", TODAY, "https://a.kr");
        chip(recruitOnly, "recruit.entry");
        long alsoJobs = policy("채용 연계 일자리", "기관", "recruit.intern", TODAY.plusDays(1), "https://a.kr");
        chip(alsoJobs, "jobs.employment");
        long rent = policy("월세 지원", "기관", "housing.rent", null, "https://a.kr");

        call("age=25&sido=99").andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates").value(2))
                .andExpect(jsonPath("$.items[*].policyId", contains((int) alsoJobs, (int) rent)));
    }

    @Test
    void 채용_분야를_고르면_채용_공고가_나온다() throws Exception {
        long recruit = policy("채용 공고", "기관", "recruit.regular", TODAY, "https://a.kr");
        policy("월세 지원", "기관", "housing.rent", null, "https://a.kr");

        call("age=25&sido=99&purpose=recruit")
                .andExpect(jsonPath("$.candidates").value(1))
                .andExpect(jsonPath("$.items[*].policyId", contains((int) recruit)));
    }

    @Test
    void 채용_공고뿐이면_분야를_고르지_않아도_그대로_나온다() throws Exception {
        long late = policy("늦은 채용", "기관", "recruit.contract", TODAY.plusDays(3), "https://a.kr");
        long soon = policy("빠른 채용", "기관", "recruit.regular", TODAY, "https://a.kr");

        call("age=25&sido=99")
                .andExpect(jsonPath("$.candidates").value(2))
                .andExpect(jsonPath("$.items[*].policyId", contains((int) soon, (int) late)));
    }

    @Test
    void 잘못된_값은_400과_사유() throws Exception {
        call("sido=99").andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("age 는 필수입니다."));
        call("age=17&sido=99").andExpect(status().isBadRequest());
        call("age=abc&sido=99").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("age 는 숫자여야 합니다."));
        call("age=25&sido=99&purpose=money").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("존재하지 않는 목적")));
    }

    @Test
    void 검색과_같은_횟수_제한을_쓴다() throws Exception {
        for (int i = 0; i < limiter.maxPerWindow(); i++) {
            call("age=25&sido=99", "203.0.113.92").andExpect(status().isOk());
        }
        call("age=25&sido=99", "203.0.113.92").andExpect(status().isTooManyRequests());
    }
}
