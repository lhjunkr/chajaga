package kr.hojun.policymatch.recommend;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.hojun.policymatch.usage.RedirectTarget;

/**
 * 저장된 주소에서 호스트를 꺼낸다. /go/{id} 가 실제로 열 수 있는 주소(http · https)만 주소로 본다.
 * java.net.URI 는 밑줄이 든 호스트를 null 로 돌려주어 열리는 주소를 '없음'으로 만들기 때문에 쓰지 않는다.
 */
final class Links {

    private static final Pattern HOST = Pattern.compile("^https?://(?:[^/?#]*@)?([^/?#:]+)", Pattern.CASE_INSENSITIVE);

    private static final Pattern SITE = Pattern.compile("^(https?)://(?:[^/?#]*@)?([^/?#]+)(.*)$", Pattern.CASE_INSENSITIVE);

    /** 경로 없음. 추적용 utm_ 값과 화면 안 위치(#anchor)만 붙은 것도 첫 화면이다. '#/notice/1'은 화면 주소라 아니다. */
    private static final Pattern FRONT = Pattern.compile("/?(?:\\?utm_[^&#]*(?:&utm_[^&#]*)*)?(?:#/?|#[^/!].*)?");

    /**
     * 여러 사람이 함께 쓰는 사이트. 첫 화면에 그 기관의 안내가 없다. 하위 도메인까지 포함한다.
     * 로컬 활성 정책의 주소(2026-12-25)에 나온 것만 적었다. 순서: 폼 · 블로그 · 카페 · SNS · 문서 · 짧은 주소.
     */
    private static final Set<String> SHARED = Set.of(
            "naver.com", "naver.me", "daum.net", "kakao.com", "google.com", "forms.gle", "moaform.com", "tally.so", "airtable.com",
            "spsurvey.co.kr", "instagram.com", "facebook.com", "youtube.com", "notion.site", "luma.com",
            "bit.ly", "link24.kr", "buly.kr", "bs2.kr", "apply.do");

    /** 채용 포털 · 언론 · 소식 모음. 하위 도메인은 기관이 따로 쓰는 채용 사이트일 수 있어 이 이름만 본다. */
    private static final Set<String> SHARED_EXACT = Set.of(
            "www.saramin.co.kr", "www.jobkorea.co.kr", "recruit.incruit.com", "matchingbank.career.co.kr",
            "www.welfarehello.com", "thevc.kr", "www.newsro.kr", "www.imaeil.com", "www.kukinews.com", "www.dailydgnews.com",
            "news.mtn.co.kr", "www.newsprime.co.kr", "www.e-news25.co.kr", "www.sanhaknews.kr");

    private Links() {
    }

    static Optional<String> host(String stored) {
        return RedirectTarget.of(stored).map(HOST::matcher).filter(Matcher::find)
                .map(m -> m.group(1).toLowerCase(Locale.ROOT));
    }

    /** 같은 사이트의 첫 화면(http · https와 호스트 · 포트는 그대로). 이미 첫 화면이거나 함께 쓰는 사이트면 없음. */
    static Optional<String> front(String stored) {
        if (isFront(stored) || host(stored).filter(Links::shared).isPresent()) {
            return Optional.empty();
        }
        return RedirectTarget.of(stored).map(SITE::matcher).filter(Matcher::find).map(m -> m.group(1) + "://" + m.group(2) + "/");
    }

    static boolean isFront(String stored) {
        return RedirectTarget.of(stored).map(SITE::matcher).filter(Matcher::find)
                .filter(m -> FRONT.matcher(m.group(3)).matches()).isPresent();
    }

    /** 프로토콜 · www · 끝의 빗금만 다르면 같은 주소로 본다. 한쪽이 없어졌으면 다른 쪽도 없다. */
    static boolean same(String a, String b) {
        return key(a).isPresent() && key(a).equals(key(b));
    }

    static boolean sameSite(String a, String b) {
        return host(a).isPresent() && host(a).map(Links::bare).equals(host(b).map(Links::bare));
    }

    private static Optional<String> key(String stored) {
        return RedirectTarget.of(stored).map(SITE::matcher).filter(Matcher::find)
                .map(m -> bare(m.group(2).toLowerCase(Locale.ROOT)) + m.group(3).replaceFirst("/+$", ""));
    }

    private static String bare(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static boolean shared(String host) {
        return SHARED_EXACT.contains(host) || SHARED.stream().anyMatch(s -> host.equals(s) || host.endsWith("." + s));
    }
}
