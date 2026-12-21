package kr.hojun.policymatch.recommend;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.hojun.policymatch.usage.RedirectTarget;

/**
 * 저장된 주소에서 호스트를 꺼낸다. /go/{id} 가 실제로 열 수 있는 주소(http · https)만 주소로 본다.
 * java.net.URI 는 밑줄이 든 호스트를 null 로 돌려주어 열리는 주소를 '없음'으로 만들기 때문에 쓰지 않는다.
 */
final class Links {

    private static final Pattern HOST = Pattern.compile("^https?://(?:[^/?#]*@)?([^/?#:]+)", Pattern.CASE_INSENSITIVE);

    private Links() {
    }

    static Optional<String> host(String stored) {
        return RedirectTarget.of(stored).map(HOST::matcher).filter(Matcher::find)
                .map(m -> m.group(1).toLowerCase(Locale.ROOT));
    }
}
