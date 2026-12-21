package kr.hojun.policymatch.recommend;

import static kr.hojun.policymatch.recommend.RecommendationOrderTest.p;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.guide.ApplySite;
import org.junit.jupiter.api.Test;

/** 신청 경로 3종과 버튼 이름 (D-039 · D-045). */
class ApplyRouteTest {

    static ApplySite site(ApplySite.Role role, boolean reviewed) {
        return new ApplySite("s", "사이트", role, null, null, null, reviewed);
    }

    static ApplyRoute route(RecommendationOrderTest.Builder b, ApplySite site) {
        return ApplyRoute.of(b.build(), host -> Optional.ofNullable(site), id -> "방문 접수");
    }

    @Test
    void 신청_주소가_있으면_버튼은_사이트_역할을_따른다() {
        for (ApplySite.Role role : ApplySite.Role.values()) {
            ApplyRoute r = route(p(7).urls("https://a.kr", "https://b.kr"), site(role, true));
            assertEquals(ApplyRoute.Kind.SITE, r.kind());
            assertEquals(role.buttonLabel(), r.buttonLabel());
            assertEquals("/go/7", r.url());
        }
    }

    @Test
    void 확인하지_않은_템플릿은_내보내지_않고_일반형으로_간다() {
        ApplyRoute r = route(p(7), site(ApplySite.Role.INFO, false));
        assertNull(r.site());
        assertEquals("신청 사이트 열기", r.buttonLabel());
    }

    @Test
    void 참고_주소만_있으면_기관_안내() {
        ApplyRoute r = route(p(7).urls("", "https://b.kr"), site(ApplySite.Role.APPLY, true));
        assertEquals(ApplyRoute.Kind.GUIDE, r.kind());
        assertEquals("기관 안내 열기", r.buttonLabel());
        assertEquals("/go/7?to=ref", r.url());
    }

    @Test
    void 주소가_없으면_신청_방법_원문() {
        ApplyRoute r = route(p(7).urls(null, "없음").modes(ApplyMode.OFFLINE), null);
        assertEquals(ApplyRoute.Kind.TEXT, r.kind());
        assertEquals("방문 접수", r.method());
        assertNull(r.url());
        assertFalse(r.noRoute());
    }

    @Test
    void 신청_없이_이용은_이용함_할_일_없음은_안내_보기() {
        assertEquals("이용함", route(p(7).modes(ApplyMode.USE_ONLY), null).done());
        assertEquals("제출함", route(p(7).modes(ApplyMode.USE_ONLY, ApplyMode.ONLINE), null).done());
        ApplyRoute none = route(p(7).modes(ApplyMode.NONE), site(ApplySite.Role.APPLY, true));
        assertEquals("안내 보기", none.buttonLabel());
        assertTrue(none.noRoute());
    }

    @Test
    void 호스트는_소문자로_밑줄_포트_사용자_정보도_읽는다() {
        assertEquals("my_site.go.kr", Links.host("HTTPS://My_Site.go.kr:8080/a?b=c").orElseThrow());
        assertEquals("real.kr", Links.host("https://bokjiro.go.kr@real.kr/").orElseThrow());
        assertTrue(Links.host("ftp://a.kr").isEmpty());
        assertTrue(Links.host(null).isEmpty());
    }
}
