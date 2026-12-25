package kr.hojun.policymatch.auth;

import java.io.IOException;
import java.util.Map;
import kr.hojun.policymatch.PolicyMatchApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;

/**
 * 가짜 로그인 회사를 붙여 앱을 띄운다. 진짜 키 없이 브라우저 · 휴대폰 시뮬레이터에서 로그인을 눌러 보고 화면을 캡처할 때 쓴다(D-086).
 *
 *   ./gradlew fakeLogin                      모든 회사를 켬 → http://localhost:8091
 *   ./gradlew fakeLogin -Plogins=naver       네이버만 켬
 *   ./gradlew fakeLogin -Panswer=CANCEL      회사에서 취소한 것처럼 돌아옴 (FakeLoginServer.Answer)
 *
 * 테스트 소스에만 있어 운영 jar 에 들어가지 않는다. 로컬 DB 를 쓰므로 로그인하면 회원번호 9000000299 인 회원이 생긴다(탈퇴하면 지워진다).
 */
public final class FakeLoginApp {

    private FakeLoginApp() {
    }

    public static void main(String[] args) {
        FakeLoginServer company = new FakeLoginServer();
        company.memberNo = "9000000299";
        company.answer = FakeLoginServer.Answer.valueOf(System.getProperty("fake.answer", "AGREE"));
        String logins = System.getProperty("fake.logins", "kakao,naver,google,apple");

        SpringApplication app = new SpringApplication(PolicyMatchApplication.class);
        app.addInitializers(context -> {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fakeLogin", settings(company, logins)));
            context.getBeanFactory().registerSingleton("noTestConfiguration", new NoTestConfiguration());
            ((GenericApplicationContext) context).registerBean("fakeAddresses", LoginAddresses.class, company::addresses, bean -> bean.setPrimary(true));
        });
        app.run(args);
    }

    private static Map<String, Object> settings(FakeLoginServer company, String logins) {
        Map<String, Object> s = new java.util.HashMap<>(Map.of(
                "server.port", "8091", "batch.enabled", "false", "batch.ai.enabled", "false", "guide.gemini.api-key", "",
                "alert.webhook-url", "", "mail.resend.api-key", "", "usage.enabled", "false"));
        s.putAll(Map.of("feedback.purge-cron", "-", "subscribe.digest-cron", "-", "subscribe.purge-cron", "-"));
        s.put("kakao.login.admin-key", "fake");
        s.put("kakao.login.unlink-url", company.url("https://kapi.kakao.com/v1/user/unlink"));
        s.put("login.token-key", LoginTokenVaultTest.KEY);
        for (String id : java.util.List.of("kakao", "naver", "google")) {
            String key = java.util.List.of(logins.split(",")).contains(id) ? "fake" : "";
            s.put(id + ".login.client-id", key);
            s.put(id + ".login.client-secret", key);
        }
        boolean apple = java.util.List.of(logins.split(",")).contains("apple");
        s.put("apple.login.client-id", apple ? FakeLoginServer.APPLE_CLIENT_ID : "");
        s.put("apple.login.team-id", apple ? FakeLoginServer.APPLE_TEAM_ID : "");
        s.put("apple.login.key-id", apple ? FakeLoginServer.APPLE_KEY_ID : "");
        s.put("apple.login.private-key", apple ? FakeLoginServer.APPLE_P8 : "");
        return s;
    }

    /** 테스트 소스를 함께 읽으므로, 다른 테스트의 가짜 설정이 섞이지 않게 뺀다. */
    static final class NoTestConfiguration extends TypeExcludeFilter {
        @Override
        public boolean match(MetadataReader reader, MetadataReaderFactory factory) throws IOException {
            return reader.getAnnotationMetadata().hasAnnotation(TestConfiguration.class.getName());
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof NoTestConfiguration;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }
}
