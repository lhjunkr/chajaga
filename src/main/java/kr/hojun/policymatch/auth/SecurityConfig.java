package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import kr.hojun.policymatch.admin.AdminMembers;
import kr.hojun.policymatch.admin.AdminToken;
import kr.hojun.policymatch.admin.AdminTokenFilter;
import kr.hojun.policymatch.member.MemberStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 스프링 시큐리티 규칙. 요청은 아래 순서로 걸러진다.
 *
 * 1. CSRF: 세션 쿠키로 사용자를 알아보는 요청(로그아웃, 즐겨찾기 저장, 관리자 화면의 실행 버튼 등)만 토큰을 요구한다.
 *    CSRF_EXEMPT 에 적은 요청은 쿠키로 사용자를 알아보지 않으므로, 위조돼도 공격자가 직접 보내는 것과 다를 바 없어 검사하지 않는다.
 *    예외 목록을 하나하나 적는 방식이라, 새로 만드는 POST 는 목록에 넣지 않는 한 자동으로 검사를 받는다(빠뜨려도 안전한 쪽).
 *    토큰은 세션 안에 둔다. 쿠키에 두는 방식은 비로그인 사용자에게도 쿠키를 심어 '비로그인 쿠키 0개' 원칙(D-024)이 깨진다.
 *    관리 API 는 X-Admin-Token 헤더를 단 요청만 예외다(ADMIN_TOKEN_REQUEST). 관리자 화면은 세션 쿠키로 들어오므로 토큰을 싣는다.
 * 2. 인가: 로그인이 필요한 API 는 /api/v1/me/** 아래에만 둔다. 비로그인은 로그인 화면으로 보내지 않고 401 을 준다(화면 fetch 가 처리).
 *    관리 API(/api/v1/admin/**)와 관리자 화면(/admin.html)은 ADMIN 역할만 연다. 비로그인은 401, 로그인한 일반 회원은 403.
 *    ADMIN 은 두 길로 얻는다: 카카오로 로그인했고 회원번호가 관리자 목록에 있음(MemberOnlyUserService) · X-Admin-Token(AdminTokenFilter).
 *    나머지는 모두 공개다. 로그인은 선택 기능이라, 전체를 막고 공개 경로를 나열하면 빠뜨린 경로가 깨진다.
 * 3. 로그인: 키가 있는 회사만 켠다(LoginProviders). 로그인 시작은 IP 당 1분에 10번까지(LoginRateLimitFilter).
 *
 * 세션은 DB 에 둔다(Spring Session, V21). 배포해도 로그인이 유지된다. 세션 · 쿠키 설정은 application.properties 의 server.servlet.session.* 에 있다.
 *
 * 배경: docs/decisions.md D-031 · D-036 · D-049 · D-084 · D-085 · D-086 · D-088 · D-089 · D-090
 */
@Configuration
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    /** CSRF 검사를 하지 않는 요청: 쿠키를 쓰지 않는 공개 API(알림 구독 포함). 관리 API 는 아래 ADMIN_TOKEN_REQUEST 로 따로 정한다. */
    static final String[] CSRF_EXEMPT = {
            "/api/v1/policies/match",            // 검색(공개)
            "/api/v1/recommendations/sentence",  // 문장으로 찾기(공개, 읽기만 · IP 요청 제한 · 하루 AI 한도)
            "/api/v1/feedback",                  // 의견 보내기(공개, IP 요청 제한)
            "/api/v1/usage/tab",                 // 탭 클릭 지표(공개)
            "/api/v1/usage/journey",             // 여정 단계 지표(공개)
            "/api/v1/login/app",                 // 아이폰 앱의 로그인 마치기: 쿠키가 아니라 한 번만 쓰는 값이 열쇠다. JSON 만 받는다(AppLoginController)
            AppleNotificationController.PATH,    // 애플이 보내는 알림: 쿠키가 아니라 애플의 서명으로 확인한다
            "/api/v1/subscriptions",             // 알림 구독 신청(공개, IP 요청 제한 · 확인 메일)
            "/api/v1/subscriptions/confirm",     // 구독 확인: 쿠키가 아니라 메일 속 토큰이 열쇠다. 위조 요청은 토큰을 모른다
            "/api/v1/subscriptions/unsubscribe"  // 수신거부: 메일 앱 서버가 쿠키 없이 POST 한다(RFC 8058). 열쇠는 쿼리의 토큰
    };

    /** 이용자가 취소했을 때 회사가 보내는 이름. 뒤의 것은 애플이 쓴다. */
    private static final Set<String> CANCELLED = Set.of(OAuth2ErrorCodes.ACCESS_DENIED, "user_cancelled_authorize");

    /** ADMIN 역할만 여는 경로: 관리 API 와 관리자 화면(static/admin.html). */
    static final String ADMIN_API = "/api/v1/admin/**";
    static final String ADMIN_PAGE = "/admin.html";

    /** 관리 경로 전체. AdminTokenFilter 가 이 응답들에 Cache-Control: no-store 를 붙인다. */
    static final RequestMatcher ADMIN_REQUESTS = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(ADMIN_API),
            PathPatternRequestMatcher.withDefaults().matcher(ADMIN_PAGE));

    /**
     * X-Admin-Token 헤더를 단 관리 API 요청. 쿠키가 아니라 헤더로 인증하므로 CSRF 검사에서 뺀다.
     * 다른 사이트의 화면(폼 · fetch)은 이 헤더를 실어 보낼 수 없다(직접 정한 헤더는 CORS 사전 확인이 필요한데 우리는 허용하지 않는다).
     * 헤더 값이 틀리면 AdminTokenFilter 가 401 로 끝내므로, '아무 값이나 넣어 CSRF 를 피하는' 길도 없다.
     * 헤더 없이 세션 쿠키로 오는 관리 요청(관리자 화면)은 일반 요청처럼 CSRF 토큰을 검사한다.
     */
    static final RequestMatcher ADMIN_TOKEN_REQUEST = new AndRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(ADMIN_API),
            new RequestHeaderRequestMatcher(AdminTokenFilter.HEADER));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, LoginProviders providers, LoginKeeper keeper, LoginRateLimiter loginLimiter,
                                            MemberStore members, LoginTokenVault vault, AppLogin appLogin,
                                            AdminToken adminToken, AdminMembers adminMembers)
            throws Exception {
        http
                // 토큰은 세션이 이미 있을 때만 저장한다. 비로그인 POST 가 403 을 받으면서 세션까지 만들지 않게 하려는 것이다
                .csrf(csrf -> csrf
                        .csrfTokenRepository(new SessionOnlyCsrfTokenRepository())
                        .ignoringRequestMatchers(CSRF_EXEMPT)
                        .ignoringRequestMatchers(ADMIN_TOKEN_REQUEST))
                .authorizeHttpRequests(auth -> auth
                        // "/api/v1/me/**" 는 "/api/v1/me" 자신도 포함하므로 로그인 상태 조회(GET)를 먼저 연다.
                        // 같은 주소의 DELETE(회원 탈퇴)는 아래 줄에 걸려 로그인이 필요하다
                        .requestMatchers(HttpMethod.GET, "/api/v1/me").permitAll()
                        .requestMatchers("/api/v1/me/**").authenticated()
                        // 관리: 비로그인은 401(아래 entryPoint), 로그인했지만 ADMIN 이 아니면 403
                        .requestMatchers(ADMIN_API, ADMIN_PAGE).access(admin(adminMembers))
                        .anyRequest().permitAll())
                // X-Admin-Token 을 확인해 그 요청에만 ADMIN 을 준다. 익명 사용자로 정해지기 전에 끼운다
                .addFilterBefore(new AdminTokenFilter(adminToken, ADMIN_REQUESTS, ADMIN_TOKEN_REQUEST),
                        AnonymousAuthenticationFilter.class)
                // 로그인이 필요한데 안 했으면 302(로그인 화면 이동) 대신 401. 화면은 fetch 결과를 보고 "로그인이 필요합니다"를 띄운다
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                // 로그인 전에 가려던 요청을 세션에 저장하는 기능을 끈다. 켜 두면 401 이 날 때마다 비로그인 사용자에게 세션(쿠키)이 생긴다
                .requestCache(RequestCacheConfigurer::disable)
                // 스프링 시큐리티는 모든 응답에 "Cache-Control: no-cache, no-store" 를 붙인다. 공개 화면 · 정적 파일의
                // 캐시 동작을 바꾸지 않으려고 이 기능을 끄고, 사람마다 다른 응답(/api/v1/me)에만 컨트롤러가 no-store 를 붙인다.
                // 관리 경로(API · 관리자 화면)는 AdminTokenFilter 가 no-store 를 붙인다.
                // 나머지 보안 헤더(nosniff · X-Frame-Options 등)는 Caddy 가 같은 값으로 덮어쓰므로 그대로 둔다.
                .headers(h -> h.cacheControl(HeadersConfigurer.CacheControlConfig::disable))
                // POST /logout + CSRF 토큰 → 세션 · 쿠키 삭제 → 204. 화면은 새로고침 없이 버튼만 바꾼다.
                // 로그인 회사의 계정에서까지 로그아웃시키지는 않는다(이 서비스에서만 로그아웃).
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                        .deleteCookies("JSESSIONID"));

        if (!providers.enabled().isEmpty()) {
            var registrations = new InMemoryClientRegistrationRepository(providers.enabled().stream().map(LoginProvider::registration).toList());
            var requests = new AppLoginRequests(registrations, providers);
            var tokens = new RestClientAuthorizationCodeTokenResponseClient();
            http
                    .addFilterBefore(new LoginRateLimitFilter(loginLimiter, providers.enabledIds()), OAuth2AuthorizationRequestRedirectFilter.class)
                    .oauth2Login(oauth -> oauth
                            // 스프링 기본 로그인 화면(/login)은 쓰지 않는다. 로그인 버튼은 첫 화면에 있다
                            .loginPage("/")
                            .clientRegistrationRepository(registrations)
                            .authorizationEndpoint(start -> start.authorizationRequestResolver(requests).authorizationRequestRepository(requests))
                            // 토큰을 받을 때마다 비밀값을 새로 받아 쓴다. 애플의 비밀값은 5분이면 만료된다(AppleLogin)
                            .tokenEndpoint(token -> token.accessTokenResponseClient(from -> tokens.getTokenResponse(new OAuth2AuthorizationCodeGrantRequest(
                                    providers.require(from.getClientRegistration().getRegistrationId()).registration(), from.getAuthorizationExchange()))))
                            // 설정으로 주면 스프링이 마지막에 기본값으로 덮어쓴다. 만들어진 필터에 직접 넣는다
                            .withObjectPostProcessor(AppLoginRequests.keepOutOfLoginWindow())
                            .authorizedClientRepository(new LoginTokenRepository(providers))
                            .userInfoEndpoint(user -> user
                                    .userService(new MemberOnlyUserService(providers, adminMembers))
                                    .oidcUserService(new MemberOnlyOidcUserService(providers, adminMembers)))
                            .successHandler(new LoginSuccessHandler(keeper, members, vault, appLogin))
                            .failureHandler(SecurityConfig::loginFailed));
        }
        return http.build();
    }

    /**
     * 로그인하지 못하고 돌아왔을 때 → 첫 화면에서 이유를 알린다. 이용자가 동의 화면에서 취소한 것(CANCELLED)과 그 밖의 실패만 나눈다.
     * 주소에는 정해진 두 낱말만 넣고, 실패 사유를 세션에 적지 않아 세션을 새로 만들지 않는다.
     */
    private static void loginFailed(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        boolean cancelled = e instanceof OAuth2AuthenticationException o
                && CANCELLED.contains(o.getError().getErrorCode());
        if (!cancelled) {
            // 키를 잘못 넣었을 때 이유(invalid_client 등)를 찾는 데 쓴다. 이름은 주소로도 들어오므로 정해진 모양만 적는다
            String reason = e instanceof OAuth2AuthenticationException o ? String.valueOf(o.getError().getErrorCode()) : e.getClass().getSimpleName();
            log.warn("로그인 실패 {}: {}", request.getRequestURI().replaceAll("^.*/|[^a-z]", ""), reason.matches("[A-Za-z_]{1,50}") ? reason : "알 수 없음");
        }
        String to = AppLoginRequests.challenge(request) == null ? "/" : AppLogin.RETURN_TO;
        response.sendRedirect(to + (cancelled ? "?login=cancel" : "?login=error"));
    }

    /**
     * ADMIN 역할이 있고, 로그인한 사람이면 카카오 회원이면서 지금도 관리자 목록에 있어야 한다.
     * 역할은 로그인할 때 세션에 적히고 세션은 재시작 뒤에도 남으므로, 역할만 보면 목록에서 뺀 사람이 계속 관리자다.
     */
    static AuthorizationManager<RequestAuthorizationContext> admin(AdminMembers members) {
        return AuthorizationManagers.allOf(
                AuthorityAuthorizationManager.hasRole("ADMIN"),
                (authentication, context) -> new AuthorizationDecision(
                        !(authentication.get() instanceof OAuth2AuthenticationToken token) || members.contains(token.getAuthorizedClientRegistrationId(), token.getName())));
    }

    /**
     * 아이디 · 비밀번호로 로그인하는 사용자는 없다(비밀번호를 저장하지 않는다).
     * 이 빈이 없으면 스프링 부트가 임시 비밀번호를 가진 사용자 "user" 를 만들고 로그에 비밀번호를 찍는다.
     */
    @Bean
    UserDetailsService noPasswordUsers() {
        return new InMemoryUserDetailsManager();
    }
}
