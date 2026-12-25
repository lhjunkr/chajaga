package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

/**
 * 앱에서 시작한 로그인(?app=…)인지를 그 로그인 요청 하나에 묶어 둔다(AppLogin).
 *
 * 세션에 따로 적으면, 앱에서 시작했다가 그만둔 뒤 같은 브라우저에서 한 보통 로그인까지 앱 로그인으로 잘못 본다.
 * 그래서 스프링이 state 와 함께 보관하는 요청 정보에 넣고, 회사가 돌려보냈을 때 꺼내 요청 속성으로 넘긴다. 주소로는 바꿀 수 없다.
 *
 * 범위를 보내면 안 되는 회사(애플)의 범위도 여기서 뺀다.
 *
 * 배경: docs/decisions.md D-088 · D-089
 */
final class AppLoginRequests implements OAuth2AuthorizationRequestResolver, AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    static final String PARAM = "app";
    private static final String CHALLENGE = AppLoginRequests.class.getName() + ".challenge";

    private final OAuth2AuthorizationRequestResolver resolver;
    private final AuthorizationRequestRepository<OAuth2AuthorizationRequest> saved = new HttpSessionOAuth2AuthorizationRequestRepository();

    private final LoginProviders providers;

    AppLoginRequests(ClientRegistrationRepository registrations, LoginProviders providers) {
        this.providers = providers;
        this.resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
    }

    /** 앱에서 시작한 로그인이 돌아온 요청이면 그 challenge, 아니면 null. */
    static String challenge(HttpServletRequest request) {
        return (String) request.getAttribute(CHALLENGE);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        return withoutScope(withChallenge(request, resolver.resolve(request)));
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        return withoutScope(withChallenge(request, resolver.resolve(request, clientRegistrationId)));
    }

    /** 주소에서만 뺀다. 요청 정보에는 남아 있어야 스프링이 id_token 을 확인한다. 요청을 다시 만들면 되살아나므로 마지막에 한다. */
    private OAuth2AuthorizationRequest withoutScope(OAuth2AuthorizationRequest to) {
        return to == null || !providers.require(to.getAttribute(OAuth2ParameterNames.REGISTRATION_ID)).asksNoScope() ? to
                : OAuth2AuthorizationRequest.from(to).parameters(p -> p.remove(OAuth2ParameterNames.SCOPE)).build();
    }

    private static OAuth2AuthorizationRequest withChallenge(HttpServletRequest request, OAuth2AuthorizationRequest to) {
        String challenge = request.getParameter(PARAM);   // 모양은 LoginRateLimitFilter 가 먼저 확인한다
        return to == null || challenge == null ? to
                : OAuth2AuthorizationRequest.from(to).attributes(a -> a.put(CHALLENGE, challenge)).build();
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        return saved.loadAuthorizationRequest(request);
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest to, HttpServletRequest request, HttpServletResponse response) {
        saved.saveAuthorizationRequest(to, request, response);
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
        OAuth2AuthorizationRequest from = saved.removeAuthorizationRequest(request, response);
        if (from != null && from.getAttribute(CHALLENGE) != null) {
            request.setAttribute(CHALLENGE, from.getAttribute(CHALLENGE));
        }
        return from;
    }

    /**
     * 앱에서 시작한 로그인은 로그인 창의 세션에 남기지 않는다. 로그인 창은 사파리와 쿠키를 나누므로,
     * 남기면 사파리에서 하던 로그인이 다른 계정으로 바뀐다.
     */
    static ObjectPostProcessor<OAuth2LoginAuthenticationFilter> keepOutOfLoginWindow() {
        return new ObjectPostProcessor<>() {
            @Override
            public <O extends OAuth2LoginAuthenticationFilter> O postProcess(O filter) {
                filter.setSecurityContextRepository(new Contexts());
                return filter;
            }
        };
    }

    private static final class Contexts extends HttpSessionSecurityContextRepository {
        private final RequestAttributeSecurityContextRepository thisRequestOnly = new RequestAttributeSecurityContextRepository();

        @Override
        public void saveContext(SecurityContext context, HttpServletRequest request, HttpServletResponse response) {
            thisRequestOnly.saveContext(context, request, response);
            if (challenge(request) == null) {
                super.saveContext(context, request, response);
            }
        }
    }
}
