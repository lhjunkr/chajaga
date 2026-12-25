package kr.hojun.policymatch.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * 가짜 로그인 회사. 진짜 키 없이 로그인 · 취소 · 실패 · 탈퇴를 처음부터 끝까지 시험한다(D-085).
 *
 * 테스트 소스에만 있어 운영 jar 에 들어가지 않는다. 앱이 이 서버를 보게 하는 방법도 테스트에서 LoginAddresses 빈을 바꾸는 것뿐이다.
 * 공식 주소 https://kauth.kakao.com/oauth/token 은 http://127.0.0.1:{port}/kauth.kakao.com/oauth/token 이 된다.
 */
final class FakeLoginServer implements AutoCloseable {

    /** 다음 로그인에서 회사가 어떻게 답하는가. */
    enum Answer {
        AGREE, CANCEL, TOKEN_ERROR, USER_INFO_ERROR, NO_MEMBER_NO,
        /** id_token 이 잘못된 경우: 다른 키로 서명 · 다른 앱에 준 것 · 다른 곳이 만든 것 · 다른 로그인의 것(nonce) · 만료 */
        WRONG_KEY, WRONG_APP, WRONG_ISSUER, WRONG_NONCE, EXPIRED
    }

    /** OpenID Connect 로 로그인하는 회사. 주소는 https:// 뒤의 경로만 적는다. */
    private record Oidc(String name, String issuer, String authorize, String token, String keys, String revoke) {}

    private static final List<Oidc> OIDC = List.of(
            new Oidc("naver", "https://nid.naver.com", "nid.naver.com/oauth2/authorize", "nid.naver.com/oauth2/token",
                    "nid.naver.com/oauth2/jwks", "nid.naver.com/oauth2/revoke"),
            new Oidc("google", "https://accounts.google.com", "accounts.google.com/o/oauth2/v2/auth", "oauth2.googleapis.com/token",
                    "www.googleapis.com/oauth2/v3/certs", "oauth2.googleapis.com/revoke"),
            new Oidc("apple", "https://appleid.apple.com", "appleid.apple.com/auth/authorize", "appleid.apple.com/auth/token",
                    "appleid.apple.com/auth/keys", "appleid.apple.com/auth/revoke"));

    /** 시험할 때마다 새로 만드는 애플 비공개 키. 설정에 넣는 모양(한 줄)으로 준다. */
    private static final ECKey APPLE = ec();
    static final String APPLE_CLIENT_ID = "com.example.fake", APPLE_TEAM_ID = "FAKETEAM01", APPLE_KEY_ID = "FAKEKEY001";
    static final String APPLE_P8 = p8(APPLE);

    record Unlink(String company, String authorization, Map<String, String> form) {}

    private record Code(String company, Map<String, String> authorize) {}

    final List<Unlink> unlinks = new CopyOnWriteArrayList<>();
    volatile Answer answer = Answer.AGREE;
    volatile String memberNo = "9000000201";
    volatile int unlinkStatus = 200;
    volatile String unlinkBody = "{}";
    /** 구글에 이미 동의한 회원번호. 이 사람에게는 갱신 토큰을 다시 주지 않는다. */
    private final Set<String> agreed = ConcurrentHashMap.newKeySet();

    private final Map<String, Code> codes = new ConcurrentHashMap<>();
    private final Map<String, String> tokens = new ConcurrentHashMap<>();
    private final RSAKey key = rsa(), otherKey = rsa();
    private final HttpServer server;

    FakeLoginServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/kauth.kakao.com/oauth/authorize", ex -> authorize(ex, "kakao"));
        server.createContext("/kauth.kakao.com/oauth/token", ex -> token(ex, "kakao", null));
        server.createContext("/kapi.kakao.com/v2/user/me", ex -> userInfo(ex, "kakao", answer == Answer.NO_MEMBER_NO
                ? "{\"connected_at\":\"2026-12-25T00:00:00Z\"}"
                : "{\"id\":" + memberNo + ",\"properties\":{\"nickname\":\"홍길동\"},\"kakao_account\":{\"email\":\"someone@example.com\"}}"));
        server.createContext("/kapi.kakao.com/v1/user/unlink", ex -> unlink(ex, "kakao"));
        for (Oidc c : OIDC) {
            server.createContext("/" + c.authorize(), ex -> authorize(ex, c.name()));
            server.createContext("/" + c.token(), ex -> token(ex, c.name(), c));
            server.createContext("/" + c.keys(), ex -> json(ex, 200, new JWKSet(key.toPublicJWK()).toString()));
            server.createContext("/" + c.revoke(), ex -> unlink(ex, c.name()));
        }
        server.start();
    }

    String url(String official) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + official.substring("https://".length());
    }

    LoginAddresses addresses() {
        return new LoginAddresses() {
            @Override
            public String of(String official) {
                return url(official);
            }
        };
    }

    void reset() {
        answer = Answer.AGREE;
        unlinkStatus = 200;
        unlinkBody = "{}";
        agreed.clear();
        unlinks.clear();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /** 동의 화면. 사람이 누르는 대신 정해 둔 답으로 바로 돌려보낸다. */
    private void authorize(HttpExchange ex, String company) throws IOException {
        Map<String, String> q = form(ex.getRequestURI().getRawQuery());
        // 애플은 범위를 하나라도 요청하면 form_post 만 받는다
        if (company.equals("apple") && (q.containsKey("scope") || !"query".equals(q.get("response_mode")))) {
            json(ex, 400, "{\"error\":\"invalid_request\"}");
            return;
        }
        String back = q.get("redirect_uri") + "?state=" + URLEncoder.encode(q.get("state"), StandardCharsets.UTF_8);
        if (answer == Answer.CANCEL) {
            redirect(ex, company.equals("apple") ? back + "&error=user_cancelled_authorize" : back + "&error=access_denied&error_description=User+denied+access");
            return;
        }
        String code = UUID.randomUUID().toString();
        codes.put(code, new Code(company, q));
        redirect(ex, back + "&code=" + code);
    }

    /** 코드는 한 번만 받는다. 시작할 때와 앱 · 돌아갈 주소 · PKCE 가 다르면 거절한다. */
    private void token(HttpExchange ex, String company, Oidc oidc) throws IOException {
        Map<String, String> f = form(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        Code code = codes.remove(f.getOrDefault("code", ""));
        boolean ok = answer != Answer.TOKEN_ERROR && code != null && code.company().equals(company)
                && "authorization_code".equals(f.get("grant_type"))
                && code.authorize().get("client_id").equals(f.get("client_id")) && secret(company, f.getOrDefault("client_secret", ""))
                && code.authorize().get("redirect_uri").equals(f.get("redirect_uri")) && pkce(code.authorize(), f.get("code_verifier"));
        if (!ok) {
            json(ex, 400, "{\"error\":\"invalid_grant\"}");
            return;
        }
        String access = "fake-access-" + UUID.randomUUID();
        tokens.put(access, company);
        boolean refresh = !company.equals("google") || "offline".equals(code.authorize().get("access_type")) && agreed.add(memberNo);
        json(ex, 200, "{\"access_token\":\"" + access + "\"" + (refresh ? ",\"refresh_token\":\"fake-refresh-" + UUID.randomUUID() + "\"" : "")
                + ",\"token_type\":\"bearer\",\"expires_in\":\"3600\"" + (oidc == null ? "" : ",\"id_token\":\"" + idToken(oidc, code.authorize()) + "\"") + "}");
    }

    private void userInfo(HttpExchange ex, String company, String body) throws IOException {
        String bearer = String.valueOf(ex.getRequestHeaders().getFirst("Authorization")).replaceFirst("^Bearer ", "");
        boolean ok = answer != Answer.USER_INFO_ERROR && company.equals(tokens.get(bearer));
        json(ex, ok ? 200 : 401, ok ? body : "{\"code\":-401}");
    }

    private void unlink(HttpExchange ex, String company) throws IOException {
        unlinks.add(new Unlink(company, ex.getRequestHeaders().getFirst("Authorization"),
                form(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))));
        Unlink last = unlinks.get(unlinks.size() - 1);
        if (company.equals("apple") && !secret(company, last.form().getOrDefault("client_secret", ""))) {
            json(ex, 400, "{\"error\":\"invalid_client\"}");
            return;
        }
        if (unlinkStatus == 200 && company.equals("google")) {
            agreed.clear();
        }
        json(ex, unlinkStatus, unlinkBody);
    }

    /** 애플의 비밀값: ES256 으로 서명한 증명서. 문서대로 kid · iss · sub · aud · 만료(6개월 이내)를 본다. */
    private static boolean secret(String company, String value) {
        if (!company.equals("apple")) {
            return !value.isEmpty();
        }
        try {
            SignedJWT jwt = SignedJWT.parse(value);
            JWTClaimsSet c = jwt.getJWTClaimsSet();
            Instant exp = c.getExpirationTime().toInstant();
            return jwt.verify(new ECDSAVerifier(APPLE.toECPublicKey())) && APPLE_KEY_ID.equals(jwt.getHeader().getKeyID())
                    && APPLE_TEAM_ID.equals(c.getIssuer()) && APPLE_CLIENT_ID.equals(c.getSubject())
                    && List.of("https://appleid.apple.com").equals(c.getAudience())
                    && exp.isAfter(Instant.now()) && exp.isBefore(Instant.now().plusSeconds(15777000));
        } catch (java.text.ParseException | JOSEException | NullPointerException e) {
            return false;
        }
    }

    /** 애플이 보내는 알림. */
    String notification(String audience, Object events, boolean ours) {
        return sign(new JWTClaimsSet.Builder().issuer("https://appleid.apple.com").audience(audience).issueTime(new Date())
                .jwtID(UUID.randomUUID().toString()).claim("events", events).build(), ours ? key : otherKey);
    }

    private static boolean pkce(Map<String, String> authorize, String verifier) {
        String challenge = authorize.get("code_challenge");
        if (challenge == null) {
            return true;
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(String.valueOf(verifier).getBytes(StandardCharsets.US_ASCII));
            return challenge.equals(Base64.getUrlEncoder().withoutPadding().encodeToString(hash));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String idToken(Oidc oidc, Map<String, String> authorize) {
        Instant now = answer == Answer.EXPIRED ? Instant.now().minusSeconds(7200) : Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(answer == Answer.WRONG_ISSUER ? "https://evil.example.com" : oidc.issuer())
                .audience(answer == Answer.WRONG_APP ? "someone-elses-app" : authorize.get("client_id"))
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(1800)))
                .claim("nonce", answer == Answer.WRONG_NONCE ? "other" : authorize.get("nonce"))
                .claim("email", "someone@example.com").claim("name", "홍길동");
        if (answer != Answer.NO_MEMBER_NO) {
            claims.subject(memberNo);
        }
        return sign(claims.build(), answer == Answer.WRONG_KEY ? otherKey : key);
    }

    /** 공개 키 목록에는 key 만 있다. 다른 키로 서명해도 이름(kid)은 같게 적는다. */
    private String sign(JWTClaimsSet claims, RSAKey with) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(with));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ECKey ec() {
        try {
            return new ECKeyGenerator(Curve.P_256).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String p8(ECKey key) {
        try {
            return Base64.getEncoder().encodeToString(key.toECPrivateKey().getEncoded());
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey rsa() {
        try {
            return new RSAKeyGenerator(2048).keyID("fake-key").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, String> form(String raw) {
        Map<String, String> out = new TreeMap<>();
        for (String pair : raw == null ? new String[0] : raw.split("&")) {
            int i = pair.indexOf('=');
            if (i > 0) {
                out.put(URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private static void redirect(HttpExchange ex, String to) throws IOException {
        ex.getResponseHeaders().add("Location", to);
        ex.sendResponseHeaders(302, -1);
        ex.close();
    }

    private static void json(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
