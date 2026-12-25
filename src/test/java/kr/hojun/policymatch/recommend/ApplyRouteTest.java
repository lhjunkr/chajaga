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

    // ---- 예비 주소 (D-082) ----

    static void backup(ApplyRoute.BackupKind kind, String target, String applyUrl, String refUrl) {
        assertEquals(Optional.of(new ApplyRoute.Backup(kind, target)), ApplyRoute.backup(applyUrl, refUrl));
    }

    static void noBackup(String applyUrl, String refUrl) {
        assertEquals(Optional.empty(), ApplyRoute.backup(applyUrl, refUrl), applyUrl + " / " + refUrl);
    }

    @Test
    void 예비_주소는_버튼에_쓰지_않은_쪽이_먼저다() {
        backup(ApplyRoute.BackupKind.OTHER, "https://b.go.kr/notice?id=1", "https://a.go.kr/apply", "https://b.go.kr/notice?id=1");
        backup(ApplyRoute.BackupKind.OTHER, "https://b.go.kr/", "https://a.go.kr/apply", "https://b.go.kr/");
        // 버튼 주소가 첫 화면이거나 함께 쓰는 사이트여도 다른 주소가 있으면 그쪽을 쓴다
        backup(ApplyRoute.BackupKind.OTHER, "https://b.go.kr/n", "https://a.go.kr", "https://b.go.kr/n");
        backup(ApplyRoute.BackupKind.OTHER, "https://b.go.kr/n", "https://forms.gle/abc", "https://b.go.kr/n");
    }

    @Test
    void 다른_주소가_같은_사이트의_첫_화면이면_첫_화면이라고_알린다() {
        backup(ApplyRoute.BackupKind.HOME, "https://www.a.go.kr", "https://a.go.kr/apply", "https://www.a.go.kr");
    }

    @Test
    void 다른_주소가_없으면_같은_사이트의_첫_화면() {
        backup(ApplyRoute.BackupKind.HOME, "https://a.go.kr/", "https://a.go.kr/x/y.do?id=1#t", null);
        backup(ApplyRoute.BackupKind.HOME, "http://a.go.kr:1021/", "http://a.go.kr:1021/main.asp", "없음");
        backup(ApplyRoute.BackupKind.HOME, "https://b.go.kr/", "", "https://b.go.kr/notice");
        backup(ApplyRoute.BackupKind.HOME, "https://a.go.kr/", "https://a.go.kr?p=3", "javascript:alert(1)");
        backup(ApplyRoute.BackupKind.HOME, "https://a.go.kr/", "https://a.go.kr/#/notice/662", null);
        // 기관마다 따로 쓰는 채용 사이트는 그 기관의 첫 화면이 있다
        backup(ApplyRoute.BackupKind.HOME, "https://cnuh.recruiter.co.kr/", "https://cnuh.recruiter.co.kr/career/jobs/1", null);
        backup(ApplyRoute.BackupKind.HOME, "https://cndc.incruit.com/", "https://cndc.incruit.com/hire/viewhire.asp?projectid=103", null);
    }

    @Test
    void 프로토콜_www_끝_빗금만_다른_주소는_같은_주소다() {
        backup(ApplyRoute.BackupKind.HOME, "http://a.go.kr/", "http://a.go.kr/x.jsp", "https://a.go.kr/x.jsp");
        noBackup("https://a.go.kr", "https://www.a.go.kr/");
        // 경로의 대소문자가 다르면 다른 주소다
        backup(ApplyRoute.BackupKind.OTHER, "https://a.go.kr/X", "https://a.go.kr/x", "https://a.go.kr/X");
    }

    @Test
    void 이미_첫_화면이면_예비_주소가_없다() {
        for (String home : new String[] {"https://a.go.kr", "https://a.go.kr/", "https://a.go.kr/#anchor1", "https://a.go.kr/#/",
                "https://a.go.kr/?utm_source=chatgpt.com"}) {
            noBackup(home, null);
            noBackup(null, home);
        }
        noBackup(null, null);
        noBackup("ftp://a.go.kr/x", "");
    }

    @Test
    void 여러_사람이_함께_쓰는_사이트는_첫_화면으로_보내지_않는다() {
        for (String url : new String[] {"https://forms.gle/abc", "https://docs.google.com/forms/d/e/1/viewform",
                "https://form.naver.com/response/1", "https://m.blog.naver.com/a/1", "https://cafe.naver.com/a", "https://naver.me/a",
                "https://www.instagram.com/a/", "http://pf.kakao.com/_x", "https://a-b-1.notion.site/x", "https://bit.ly/a",
                "https://www.saramin.co.kr/zf_user/jobs/view", "https://WWW.Instagram.com/a"}) {
            noBackup(url, null);
        }
        // 이름이 비슷할 뿐인 사이트는 막지 않는다
        backup(ApplyRoute.BackupKind.HOME, "https://notnaver.com/", "https://notnaver.com/a", null);
        backup(ApplyRoute.BackupKind.HOME, "https://naver.com.example.kr/", "https://naver.com.example.kr/a", null);
    }
}
