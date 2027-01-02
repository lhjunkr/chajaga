package kr.hojun.policymatch.coach;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.hojun.policymatch.member.MemberTestSupport;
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

/** 신청 안내 API: 꺼진 칸 · 검증 실패 칸의 AI 문구가 응답에 실리지 않는지를 주로 본다 (D-050). */
@SpringBootTest
@Transactional
class CoachApiTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    MockMvc mvc;
    long policy;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        policy = MemberTestSupport.insertPolicy(jdbc, "T-COACH", "T-COACH 월세", "2099-12-31");
        jdbc.update("""
                UPDATE policy SET extra_qualification = '무주택자', required_documents = '주민등록등본\\\\n통장 사본',
                       apply_method = '방문 접수', min_age = 19, max_age = 0 WHERE id = ?""", policy);
        jdbc.update("""
                INSERT INTO guide (policy_id, source_hash, status, model, prompt_version, generated_at)
                VALUES (?, ?, 'READY', 'm', 'v', NOW())""", policy, "a".repeat(64));
    }

    void field(String field, String status, String json) {
        jdbc.update("INSERT INTO guide_field (guide_id, field, status, value_json) SELECT id, ?, ?, ? FROM guide WHERE policy_id = ?",
                field, status, json, policy);
    }

    void turn(String scope, boolean on) {
        jdbc.update("UPDATE display_switch SET enabled = ? WHERE scope = ?", on, scope);
    }

    ResultActions coach() throws Exception {
        return mvc.perform(get("/api/v1/policies/{id}/coach", policy).with(MemberTestSupport.from("198.51.100.95")))
                .andExpect(status().isOk());
    }

    @Test
    void 켜진_칸만_AI_문구로_주고_꺼진_칸과_실패한_칸은_원문만_준다() throws Exception {
        turn("field:contact", true);
        turn("field:result_announce", true);
        turn("field:exclusion", false);
        field("contact", "PASS", "[{\"value\":\"02-120\",\"evidence\":[\"문의 02-120\"]}]");
        field("exclusion", "PASS", "[{\"value\":\"꺼진 칸 문구\",\"evidence\":[\"x\"]}]");
        field("result_announce", "FAIL_EVIDENCE", "[{\"value\":\"지어낸 문구\",\"evidence\":[]}]");

        coach().andExpect(jsonPath("$.ai.contact[0].value").value("02-120"))
                .andExpect(jsonPath("$.ai.contact[0].evidence", contains("문의 02-120")))
                .andExpect(jsonPath("$.ai.exclusion").doesNotExist())
                .andExpect(content().string(not(containsString("꺼진 칸 문구"))))
                .andExpect(content().string(not(containsString("지어낸 문구"))))
                .andExpect(jsonPath("$.original.qualification").value("무주택자"))
                .andExpect(jsonPath("$.original.documents").value("주민등록등본\n통장 사본"))
                .andExpect(jsonPath("$.minAge").value(19)).andExpect(jsonPath("$.maxAge").isEmpty())
                .andExpect(jsonPath("$.route.kind").value("TEXT")).andExpect(jsonPath("$.route.method").value("방문 접수"));
    }

    @Test
    void 출처_스위치를_끄면_모든_칸이_원문이다() throws Exception {
        turn("field:apply_mode", true);
        field("apply_mode", "PASS", "{\"values\":[\"USE_ONLY\"],\"evidence\":[\"상시 이용\"]}");
        coach().andExpect(jsonPath("$.ai.apply_mode[0].value").value("신청 없이 이용"))
                .andExpect(jsonPath("$.route.done").value("이용함"));

        turn("source:youth", false);
        coach().andExpect(jsonPath("$.ai").isEmpty()).andExpect(jsonPath("$.route.done").value("제출함"));
    }

    @Test
    void 서류_칸을_켜면_사전_분류와_저장_금지_표시를_함께_준다() throws Exception {
        field("documents", "PASS", "[]");
        jdbc.update("""
                INSERT INTO guide_document (guide_id, seq, document_code, raw_name, options)
                SELECT g.id, d.seq, d.code, d.name, '' FROM guide g JOIN (
                    SELECT 1 AS seq, 'resident_copy' AS code, '등본' AS name UNION ALL
                    SELECT 2, 'diagnosis', '진단서' UNION ALL SELECT 3, NULL, '사전에 없는 서류') d
                WHERE g.policy_id = ?""", policy);

        turn("field:documents", false);
        coach().andExpect(jsonPath("$.documents").isEmpty());
        turn("field:documents", true);
        coach().andExpect(jsonPath("$.documents[0].name").value("주민등록표 등본"))
                .andExpect(jsonPath("$.documents[0].group").value("ISSUE"))
                .andExpect(jsonPath("$.documents[1].localOnly").value(true))
                .andExpect(jsonPath("$.documents[2].code").isEmpty())
                .andExpect(jsonPath("$.documents[2].name").value("사전에 없는 서류"));
    }

    @Test
    void 서류_원문에_이름이_그대로_나오는_것만_발급처를_준다() throws Exception {
        coach().andExpect(jsonPath("$.documentLinks[*].name", contains("주민등록등본")))
                .andExpect(jsonPath("$.documentLinks[0].issuer").value("정부24"))
                .andExpect(jsonPath("$.documentLinks[0].issueUrl").value("https://www.gov.kr"));
        jdbc.update("UPDATE policy SET required_documents = '부모 서류 일체' WHERE id = ?", policy);
        coach().andExpect(jsonPath("$.documentLinks").isEmpty());
    }

    @Test
    void 예비_주소는_우리_이동_주소와_종류만_준다() throws Exception {
        coach().andExpect(jsonPath("$.backup").isEmpty());
        jdbc.update("UPDATE policy SET apply_url = 'https://a.go.kr/x' WHERE id = ?", policy);
        coach().andExpect(jsonPath("$.route.url").value("/go/" + policy)).andExpect(jsonPath("$.backup.kind").value("HOME"))
                .andExpect(jsonPath("$.backup.url").value("/go/" + policy + "?to=backup"));
        jdbc.update("UPDATE policy SET ref_url = 'https://b.go.kr/y' WHERE id = ?", policy);
        coach().andExpect(jsonPath("$.backup.kind").value("OTHER"))
                .andExpect(content().string(not(containsString("b.go.kr"))));
    }

    @Test
    void 내려간_정책도_신청_안내를_주고_gone으로_알린다() throws Exception {
        coach().andExpect(jsonPath("$.gone").value(false));

        jdbc.update("UPDATE policy SET active = FALSE WHERE id = ?", policy);
        coach().andExpect(jsonPath("$.gone").value(true))
                .andExpect(jsonPath("$.title").value("T-COACH 월세"))
                .andExpect(jsonPath("$.original.documents").value("주민등록등본\n통장 사본"))
                .andExpect(jsonPath("$.route.method").value("방문 접수"));

        // 원본에 다시 올라오면 표시가 없어진다
        jdbc.update("UPDATE policy SET active = TRUE WHERE id = ?", policy);
        coach().andExpect(jsonPath("$.gone").value(false));
    }

    @Test
    void 숨긴_정책은_내려갔어도_404() throws Exception {
        for (boolean active : new boolean[] {true, false}) {
            jdbc.update("UPDATE policy SET hidden = TRUE, active = ? WHERE id = ?", active, policy);
            mvc.perform(get("/api/v1/policies/{id}/coach", policy).with(MemberTestSupport.from("198.51.100.95")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("없는 정책입니다."));
        }
    }

    @Test
    void 없는_정책은_404() throws Exception {
        mvc.perform(get("/api/v1/policies/999999999/coach")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("없는 정책입니다."));
    }
}
