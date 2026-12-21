package kr.hojun.policymatch.recommend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.match.IncomeStatus;
import kr.hojun.policymatch.match.MatchedPolicy;
import org.junit.jupiter.api.Test;

/** 추천 순서 규칙과 중복 제외. DB 없이 경계값을 본다 (D-046). */
class RecommendationOrderTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 21);

    /** 기본값: 확실 · 온라인 신청 · 상시 · 금액 미상. */
    static class Builder {
        final long id;
        String title;
        String source = "youth";
        IncomeStatus income = IncomeStatus.MET;
        boolean needsCheck;
        boolean periodCheck;
        LocalDate end;
        String applyUrl = "https://www.bokjiro.go.kr/x";
        String refUrl;
        Set<ApplyMode> modes = Set.of(ApplyMode.ONLINE);
        Long krw;
        boolean hasMethod;

        Builder(long id) {
            this.id = id;
            this.title = "정책 " + id;
        }

        Builder end(LocalDate d) { end = d; return this; }
        Builder needsCheck() { needsCheck = true; return this; }
        Builder modes(ApplyMode... m) { modes = Set.of(m); return this; }
        Builder krw(long v) { krw = v; return this; }
        Builder urls(String apply, String ref) { applyUrl = apply; refUrl = ref; return this; }
        Builder method() { hasMethod = true; return this; }
        Builder title(String t) { title = t; return this; }
        Builder source(String s) { source = s; return this; }
        Builder income(IncomeStatus s) { income = s; return this; }
        Builder periodCheck() { periodCheck = true; return this; }

        Candidate build() {
            return new Candidate(new MatchedPolicy(id, title, null, null, null, applyUrl, refUrl, income, null, needsCheck,
                    List.of("housing.rent"), source, null, end, false, periodCheck, null), "기관", modes, krw, hasMethod);
        }
    }

    static Builder p(long id) {
        return new Builder(id);
    }

    static List<Long> order(Builder... builders) {
        return ids(RecommendationOrder.sort(java.util.Arrays.stream(builders).map(Builder::build).toList(), TODAY));
    }

    static List<Long> ids(List<Candidate> list) {
        return list.stream().map(c -> c.policy().id()).toList();
    }

    @Test
    void 확실성이_경로와_마감보다_먼저다() {
        assertEquals(List.of(2L, 1L), order(p(1).needsCheck().end(TODAY).krw(9_000_000), p(2).modes(ApplyMode.NONE)));
    }

    @Test
    void 확인할_것은_소득_자격_나이_기간_네_가지다() {
        assertEquals(List.of(), p(1).build().checks());
        assertEquals(List.of(Candidate.Check.values()), p(1).income(IncomeStatus.UNKNOWN).needsCheck()
                .source("alio").periodCheck().build().checks());
    }

    @Test
    void 경로_없음은_같은_확실성_안에서_마감_임박보다_뒤다() {
        assertEquals(List.of(2L, 1L, 3L), order(p(1).modes(ApplyMode.NONE).end(TODAY), p(2), p(3).needsCheck()));
    }

    @Test
    void 경로_없음_판정() {
        assertTrue(p(1).modes(ApplyMode.NONE).build().noRoute());
        assertFalse(p(1).modes(ApplyMode.NONE, ApplyMode.ONLINE).build().noRoute());
        assertFalse(p(1).modes(ApplyMode.USE_ONLY).urls(null, null).build().noRoute(), "신청 없이 이용은 경로가 있다");
        assertFalse(p(1).modes().build().noRoute(), "방식은 몰라도 신청 주소가 있다");
        assertFalse(p(1).modes().urls(null, null).method().build().noRoute(), "신청 방법 원문이 있다");
        assertTrue(p(1).modes().urls(" ", "https://a.go.kr").build().noRoute(), "참고 주소만으로는 방법 미상");
        assertTrue(p(1).modes().urls("javascript:alert(1)", null).build().noRoute(), "열 수 없는 주소");
    }

    @Test
    void 마감_7일째까지_앞으로_오고_8일째는_아니다() {
        assertTrue(RecommendationOrder.soon(TODAY, TODAY));
        assertTrue(RecommendationOrder.soon(TODAY.plusDays(7), TODAY));
        assertFalse(RecommendationOrder.soon(TODAY.plusDays(8), TODAY));
        assertFalse(RecommendationOrder.soon(TODAY.minusDays(1), TODAY));
        assertFalse(RecommendationOrder.soon(null, TODAY));

        assertEquals(List.of(2L, 1L), order(p(1).krw(9_000_000).end(TODAY.plusDays(8)), p(2).end(TODAY.plusDays(7))),
                "7일 이내는 금액보다 먼저");
    }

    @Test
    void 금액이_큰_순이고_미상은_뒤다() {
        assertEquals(List.of(3L, 2L, 1L), order(p(1).end(TODAY.plusDays(20)), p(2).krw(1_200_000), p(3).krw(2_400_000)));
    }

    @Test
    void 금액이_모두_미상이면_마감_이른_순이고_상시는_뒤다() {
        assertEquals(List.of(3L, 2L, 1L), order(p(1), p(2).end(TODAY.plusDays(30)), p(3).end(TODAY.plusDays(9))));
    }

    @Test
    void 모두_같으면_매칭_순서를_지킨다() {
        assertEquals(List.of(9L, 4L, 7L), order(p(9), p(4), p(7)));
    }

    @Test
    void 중복_불가는_방향과_상관없이_뒤의_것을_건너뛴다() {
        List<Candidate> sorted = List.of(p(1).build(), p(2).build(), p(3).build(), p(4).build(), p(5).build());
        assertEquals(List.of(1L, 3L, 4L), ids(RecommendationOrder.pick(sorted,
                List.of(new Relation(2, 1, Relation.Type.EXCLUSIVE)))));
        assertEquals(List.of(1L, 2L, 3L), ids(RecommendationOrder.pick(sorted,
                List.of(new Relation(1, 2, Relation.Type.DEDUCT), new Relation(2, 3, Relation.Type.REQUIRES)))));
        assertEquals(List.of(1L, 2L, 3L), ids(RecommendationOrder.pick(sorted,
                List.of(new Relation(1, 4, Relation.Type.EXCLUSIVE)))), "고르지 않은 것과의 관계는 영향이 없다");
    }

    @Test
    void 제목이_같은_정책은_한_번만_고르고_3개보다_적을_수_있다() {
        List<Candidate> sorted = List.of(p(1).title("청년 월세\t지원").build(), p(2).title("청년월세 지원").build(), p(3).build());
        assertEquals(List.of(1L, 3L), ids(RecommendationOrder.pick(sorted, List.of())));
        assertEquals(List.of(), RecommendationOrder.pick(List.of(), List.of()));
    }
}
