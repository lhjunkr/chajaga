package kr.hojun.policymatch.auth;

import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.member.MemberSessions;
import kr.hojun.policymatch.member.MemberStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 애플이 보내는 알림. 이용자가 애플 계정 설정에서 우리 앱과의 연결을 끊었거나(consent-revoked) 애플 계정을 없앴을 때(account-deleted) 온다.
 * 한국 개발자는 2026-01-01 부터 Services ID 를 등록할 때 이 주소를 내야 한다: https://developer.apple.com/news/?id=j9zukcr6
 *
 * 하는 일은 두 가지뿐이다: 그 회원의 로그인을 모든 기기에서 끝내고, 이제 쓸 수 없는 토큰을 지운다.
 * 회원 정보(즐겨찾기 · 신청 기록)는 지우지 않는다. 연결을 끊은 것은 탈퇴가 아니고, 다시 로그인하면 이어서 쓸 수 있다.
 *
 * 쿠키가 아니라 애플의 서명으로 확인한다. 로그인용 id_token 도 같은 키로 서명되지만 events 가 없어 여기서는 아무 일도 하지 않는다.
 *
 * 공식 문서: https://developer.apple.com/documentation/signinwithapple/processing-changes-for-sign-in-with-apple-accounts
 * 배경: docs/decisions.md D-089
 */
@RestController
public class AppleNotificationController {

    static final String PATH = "/api/v1/login/apple/notifications";
    private static final Logger log = LoggerFactory.getLogger(AppleNotificationController.class);

    record Notification(String payload) {
    }

    private final AppleLogin apple;
    private final MemberStore members;
    private final MemberSessions sessions;
    private final LoginTokenVault vault;
    private final ObjectMapper json;
    private final NimbusJwtDecoder decoder;

    public AppleNotificationController(AppleLogin apple, LoginAddresses addresses, MemberStore members, MemberSessions sessions,
                                       LoginTokenVault vault, ObjectMapper json) {
        this.apple = apple;
        this.members = members;
        this.sessions = sessions;
        this.vault = vault;
        this.json = json;
        this.decoder = NimbusJwtDecoder.withJwkSetUri(addresses.of(AppleLogin.KEYS)).jwsAlgorithm(SignatureAlgorithm.RS256).build();
        this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(), new JwtIssuerValidator(AppleLogin.ISSUER),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(apple.clientId()))));
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> receive(@RequestBody Notification notification) {
        if (!apple.enabled()) {
            return ResponseEntity.notFound().build();
        }
        Jwt jwt;
        JsonNode event;
        try {
            jwt = decoder.decode(notification.payload() == null ? "" : notification.payload());
            event = event(jwt.getClaims().get("events"));
        } catch (JwtException | JacksonException e) {
            log.warn("애플 알림을 확인하지 못해 버림: {}", e.getClass().getSimpleName());
            return ResponseEntity.badRequest().build();
        }
        String type = event.path("type").asString("");
        String sub = event.path("sub").asString("");
        if (type.equals("consent-revoked") || type.equals("account-deleted")) {
            int ended = sessions.deleteAll(AppleLogin.ID, sub);
            members.find(AppleLogin.ID, sub).ifPresent(vault::forget);
            log.info("애플 알림 {} — 세션 {}개 종료", type, ended);   // 회원번호는 적지 않는다
        }
        return ResponseEntity.ok().build();
    }

    /** 문서의 예는 객체인데 글자(JSON 문자열)로 오는 경우도 받는다. */
    private JsonNode event(Object events) {
        return events instanceof String text ? json.readTree(text) : json.valueToTree(events == null ? Map.of() : events);
    }
}
