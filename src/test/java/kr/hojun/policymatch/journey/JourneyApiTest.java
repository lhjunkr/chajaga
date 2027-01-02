package kr.hojun.policymatch.journey;

import static kr.hojun.policymatch.member.MemberTestSupport.count;
import static kr.hojun.policymatch.member.MemberTestSupport.from;
import static kr.hojun.policymatch.member.MemberTestSupport.insertPolicy;
import static kr.hojun.policymatch.member.MemberTestSupport.kakaoUser;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** 여정 · 회원 조건 API 를 보안 필터부터 DB 까지 확인한다. 끝나면 롤백된다 (D-048). */
@SpringBootTest
@Transactional
class JourneyApiTest {

    static final String NO = "9000000081";
    static final String BASE = "/api/v1/me/journeys/";

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;

    MockMvc mvc;
    long member;
    long p1;
    long p2;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        member = members.ensure("kakao", NO);
        p1 = insertPolicy(jdbc, "T-JA1", "T-JA 월세", "2099-12-31");
        p2 = insertPolicy(jdbc, "T-JA2", "T-JA 전세", "2099-12-31");
    }

    ResultActions call(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.81")));
    }

    ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return call(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    ResultActions to(long policyId, String state) throws Exception {
        return send(post(BASE + policyId + "/state"), "{\"to\":\"" + state + "\"}");
    }

    void sensitive(long policyId) {
        jdbc.update("UPDATE policy SET is_sensitive = TRUE WHERE id = ?", policyId);
    }

    @Test
    void 시작부터_결과까지_한_바퀴() throws Exception {
        call(put(BASE + p1)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.state").value("SELECTED"))
                .andExpect(jsonPath("$.next", contains("CHECKED", "STOPPED")));
        call(put(BASE + p1)).andExpect(status().isOk());
        to(p1, "SUBMITTED").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("지금 단계에서는 할 수 없습니다."));

        send(post(BASE + p1 + "/check"), "{\"result\":\"WARNED\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibility").value("WARNED"));
        call(put(BASE + p1 + "/documents/resident_copy")).andExpect(status().isNoContent());
        to(p1, "PREPARED").andExpect(status().isOk());
        to(p1, "MOVED").andExpect(status().isOk());
        send(post(BASE + p1 + "/block"), "{\"reason\":\"LOGIN\"}").andExpect(status().isNoContent());
        to(p1, "SUBMITTED").andExpect(jsonPath("$.submittedAt").isNotEmpty());
        to(p1, "APPROVED").andExpect(jsonPath("$.next").isEmpty());

        call(get("/api/v1/me/journeys")).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("T-JA 월세"))
                .andExpect(jsonPath("$.items[0].state").value("APPROVED"))
                .andExpect(jsonPath("$.items[0].documents", contains("resident_copy")));
        call(delete(BASE + p1)).andExpect(status().isNoContent());
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM journey WHERE member_id = ?", member));
    }

    @Test
    void 발급_서류는_모든_여정이_함께_쓰고_작성_서식은_그_여정에만_남는다() throws Exception {
        call(put(BASE + p1));
        call(put(BASE + p2));
        call(put(BASE + p1 + "/documents/resident_copy"));
        call(put(BASE + p1 + "/documents/resident_copy")).andExpect(status().isNoContent());
        call(put(BASE + p1 + "/documents/application_form"));
        call(get("/api/v1/me/journeys"))
                .andExpect(jsonPath("$.items[?(@.policyId == " + p1 + ")].documents[*]", containsInAnyOrder("resident_copy", "application_form")))
                .andExpect(jsonPath("$.items[?(@.policyId == " + p2 + ")].documents[*]", contains("resident_copy")));

        call(delete(BASE + p2 + "/documents/resident_copy")).andExpect(status().isNoContent());
        call(delete(BASE + p2 + "/documents/application_form")).andExpect(status().isNoContent());
        call(get("/api/v1/me/journeys"))
                .andExpect(jsonPath("$.items[?(@.policyId == " + p1 + ")].documents[*]", contains("application_form")));
        call(put(BASE + p1 + "/documents/no_such")).andExpect(status().isNotFound());
    }

    @Test
    void 건강_관련_정책과_서류는_422이고_DB에_남지_않는다() throws Exception {
        call(put(BASE + p1));
        call(put(BASE + p1 + "/documents/disability_cert")).andExpect(status().is(422));
        sensitive(p2);
        call(put(BASE + p2)).andExpect(status().is(422))
                .andExpect(jsonPath("$.message", containsString("이 브라우저에만")));

        // 진행 중에 건강 관련으로 분류되면 더 저장하지 않고, 목록에 표시해 화면이 옮겨 가게 한다
        sensitive(p1);
        send(post(BASE + p1 + "/check"), "{\"result\":\"CLEAR\"}").andExpect(status().is(422));
        send(post(BASE + p1 + "/block"), "{\"reason\":\"OTHER\"}").andExpect(status().is(422));
        call(put(BASE + p1 + "/documents/resident_copy")).andExpect(status().is(422));
        call(get("/api/v1/me/journeys")).andExpect(jsonPath("$.items[0].localOnly").value(true));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member_document WHERE member_id = ?", member));
    }

    @Test
    void 합치면_더_멀리_간_쪽이_남고_두_번_합쳐도_같다() throws Exception {
        long p3 = insertPolicy(jdbc, "T-JA3", "T-JA 건강", "2099-12-31");
        sensitive(p3);
        call(put(BASE + p2));
        send(post(BASE + p2 + "/check"), "{\"result\":\"CLEAR\"}");
        to(p2, "MOVED");

        String body = """
                {"journeys":[
                  {"policyId":%d,"state":"SUBMITTED","eligibility":"WARNED","documents":["resident_copy","diagnosis"]},
                  {"policyId":%d,"state":"CHECKED","eligibility":"WARNED"},
                  {"policyId":%d,"state":"SELECTED"},
                  {"policyId":999999999,"state":"SELECTED"}]}""".formatted(p1, p2, p3);
        for (int i = 0; i < 2; i++) {
            send(post(BASE + "merge"), body).andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.saved").value(2))
                    .andExpect(jsonPath("$.result.localOnly", contains((int) p3)))
                    .andExpect(jsonPath("$.result.localOnlyDocuments", contains("diagnosis")))
                    .andExpect(jsonPath("$.result.notFound", contains(999999999)))
                    .andExpect(jsonPath("$.items[?(@.policyId == " + p1 + ")].state", contains("SUBMITTED")))
                    .andExpect(jsonPath("$.items[?(@.policyId == " + p2 + ")].state", contains("MOVED")))
                    .andExpect(jsonPath("$.items[?(@.policyId == " + p2 + ")].eligibility", contains("CLEAR")));
        }
        assertEquals(4, count(jdbc, """
                SELECT COUNT(*) FROM journey_event e JOIN journey j ON j.id = e.journey_id
                WHERE j.member_id = ? AND j.policy_id = ?""", member, p1), "시작 · 자격 확인 · 이동 · 제출이 한 번씩");
    }

    @Test
    void 합칠_때_앞뒤가_안_맞는_값은_400() throws Exception {
        for (String bad : new String[] {
                "{\"policyId\":" + p1 + ",\"state\":\"SUBMITTED\"}",
                "{\"policyId\":" + p1 + "}",
                "{\"policyId\":" + p1 + ",\"state\":\"HACKED\"}",
                "null"}) {
            send(post(BASE + "merge"), "{\"journeys\":[" + bad + "]}").andExpect(status().isBadRequest());
        }
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM journey WHERE member_id = ?", member));
    }

    @Test
    void 내려간_정책은_하던_신청만_결과까지_적을_수_있고_새로_시작할_수_없다() throws Exception {
        call(put(BASE + p1)).andExpect(status().isOk());
        jdbc.update("UPDATE policy SET active = FALSE WHERE id IN (?, ?)", p1, p2);

        send(post(BASE + p1 + "/check"), "{\"result\":\"CLEAR\"}").andExpect(status().isOk());
        for (String state : new String[] {"PREPARED", "MOVED", "SUBMITTED", "APPROVED"}) {
            to(p1, state).andExpect(status().isOk()).andExpect(jsonPath("$.state").value(state));
        }

        call(put(BASE + p2)).andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("없는 정책입니다."));
        send(post(BASE + "merge"), "{\"journeys\":[{\"policyId\":" + p2 + ",\"state\":\"SELECTED\"}]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.notFound", contains((int) p2)));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM journey WHERE policy_id = ?", p2));
    }

    @Test
    void 잘못된_요청() throws Exception {
        call(put(BASE + "999999999")).andExpect(status().isNotFound());
        call(put(BASE + "abc")).andExpect(status().isBadRequest());
        to(p1, "STOPPED").andExpect(status().isNotFound());
        call(put(BASE + p1));
        to(p1, "CHECKED").andExpect(status().isBadRequest());
        send(post(BASE + p1 + "/check"), "{}").andExpect(status().isBadRequest());
        send(post(BASE + p1 + "/block"), "{\"reason\":\"내 이름은\"}").andExpect(status().isBadRequest());
        mvc.perform(put(BASE + p1).with(kakaoUser(NO)).with(from("198.51.100.82"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me/journeys").with(from("198.51.100.82"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me/profile").with(from("198.51.100.82"))).andExpect(status().isUnauthorized());
    }

    @Test
    void 조건은_검색과_같은_규칙으로_저장하고_탈퇴하면_지워진다() throws Exception {
        String url = "/api/v1/me/profile";
        call(get(url)).andExpect(status().isNoContent());
        send(put(url), "{\"age\":17,\"sido\":\"11\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("만 18세")));
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
        send(put(url), "{\"age\":18,\"sido\":\"99\",\"income\":3000,\"job\":\"0013003\"}").andExpect(status().isNoContent());
        send(put(url), "{\"age\":25,\"sido\":\"99\"}").andExpect(status().isNoContent());
        call(get(url)).andExpect(jsonPath("$.age").value(25)).andExpect(jsonPath("$.income").isEmpty())
                .andExpect(jsonPath("$.updatedOn").isNotEmpty());

        members.delete(member);
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member_profile WHERE member_id = ?", member));
    }

    @Test
    void 나이_18에서_120은_DB도_지킨다() {
        String sql = "INSERT INTO member_profile (member_id, age, sido) VALUES (?, ?, '11')";
        for (int bad : new int[] {17, 121}) {
            assertThrows(DataAccessException.class,
                    () -> jdbc.update(sql, member, bad));
        }
        for (int ok : new int[] {18, 120}) {
            assertEquals(1, jdbc.update(sql, member, ok));
            jdbc.update("DELETE FROM member_profile WHERE member_id = ?", member);
        }
    }

    @Test
    void 단계_도달은_되돌렸다_다시_가도_여정마다_한_번_센다() throws Exception {
        JourneyStore store = context.getBean(JourneyStore.class);
        int before = store.summary().reached().get(JourneyState.MOVED);
        int blocked = store.summary().blocked().getOrDefault("MOVED.FORM", 0);
        call(put(BASE + p1));
        send(post(BASE + p1 + "/check"), "{\"result\":\"CLEAR\"}");
        to(p1, "MOVED");
        to(p1, "PREPARED");
        to(p1, "MOVED");
        send(post(BASE + p1 + "/block"), "{\"reason\":\"FORM\"}");
        assertEquals(before + 1, store.summary().reached().get(JourneyState.MOVED));
        assertEquals(blocked + 1, store.summary().blocked().get("MOVED.FORM"));
        call(get("/api/v1/admin/journeys/summary")).andExpect(status().isForbidden());
    }

    @Test
    void 비회원의_단계는_정책_번호_없이_횟수만_센다() throws Exception {
        for (String step : new String[] {"SELECTED", "BLOCKED.LOGIN"}) {
            mvc.perform(post("/api/v1/usage/journey").param("step", step).with(from("198.51.100.83")))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(post("/api/v1/usage/journey").param("step", "BLOCKED").with(from("198.51.100.83")))
                .andExpect(status().isBadRequest());
    }
}
