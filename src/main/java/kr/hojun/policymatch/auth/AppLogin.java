package kr.hojun.policymatch.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * 시스템 로그인 창에서 끝난 로그인을 아이폰 앱의 웹 화면으로 넘긴다.
 *
 * 구글은 앱 안의 웹 화면(WKWebView) 로그인을 막아서 앱이 시스템 로그인 창을 따로 연다. 두 곳은 쿠키를 나누지 않으므로 결과를 건네야 한다.
 *
 *  1. 앱의 웹 화면이 무작위 값(verifier)을 만들어 혼자 갖고, 그 SHA-256(challenge)만 로그인 창의 주소에 싣는다: /oauth2/authorization/google?app=…
 *  2. 로그인이 끝나면 여기서 한 번만 쓰는 값(code)을 만들어 앱의 주소로 돌려보낸다. 로그인 창에는 로그인을 남기지 않는다.
 *  3. 웹 화면이 code 와 verifier 를 함께 보내야 로그인된다(AppLoginController).
 *
 * 주소에 보이는 것은 challenge 와 code 뿐이다. 둘을 다 봐도 verifier 가 없으면 쓸 수 없다(PKCE 와 같은 원리, RFC 7636).
 * code 는 맞든 틀리든 한 번 내면 없어지고, 1분이 지나면 못 쓴다.
 * 1분짜리 값이라 DB 가 아니라 메모리에 둔다. 그 사이 서버가 다시 뜨면 로그인을 한 번 더 하면 된다(서버 한 대, D-026).
 *
 * 배경: docs/decisions.md D-088
 */
@Component
public class AppLogin {

    /** 앱(mobile/ios 의 LoginWindow)이 받는 주소. 앱 id 와 같다. */
    static final String RETURN_TO = "com.chajaga.app://login";
    static final Duration LIFE = Duration.ofMinutes(1);
    /** SHA-256 을 Base64URL 로 적은 모양. */
    private static final Pattern CHALLENGE = Pattern.compile("[A-Za-z0-9_-]{43}");

    private record Waiting(String challenge, OAuth2AuthenticationToken login, Instant until) {
    }

    private final Map<String, Waiting> waiting = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    @Autowired
    public AppLogin() {
        this(Clock.systemUTC());
    }

    AppLogin(Clock clock) {
        this.clock = clock;
    }

    static boolean isChallenge(String value) {
        return value != null && CHALLENGE.matcher(value).matches();
    }

    /** 로그인을 맡기고 한 번만 쓰는 값을 받는다. */
    String issue(String challenge, OAuth2AuthenticationToken login) {
        Instant now = clock.instant();
        waiting.values().removeIf(w -> !now.isBefore(w.until()));
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String code = base64(raw);
        // 새로 만들어 요청 정보(details: 로그인 창의 세션 번호 · IP)를 떼어 낸다
        waiting.put(code, new Waiting(challenge,
                new OAuth2AuthenticationToken(login.getPrincipal(), login.getAuthorities(), login.getAuthorizedClientRegistrationId()), now.plus(LIFE)));
        return code;
    }

    /** 맡긴 로그인을 찾는다. 꺼내는 순간 없어지므로 두 번째부터는, 그리고 한 번 틀린 뒤에는 맞는 값도 통하지 않는다. */
    Optional<OAuth2AuthenticationToken> redeem(String code, String verifier) {
        Waiting found = code == null ? null : waiting.remove(code);
        if (found == null || verifier == null || !clock.instant().isBefore(found.until())) {
            return Optional.empty();
        }
        return MessageDigest.isEqual(challengeOf(verifier).getBytes(StandardCharsets.US_ASCII), found.challenge().getBytes(StandardCharsets.US_ASCII))
                ? Optional.of(found.login()) : Optional.empty();
    }

    static String challengeOf(String verifier) {
        try {
            return base64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // 자바에 반드시 있는 알고리즘이다
        }
    }

    private static String base64(byte[] raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
}
