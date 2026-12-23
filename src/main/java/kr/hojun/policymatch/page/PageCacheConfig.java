package kr.hojun.policymatch.page;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.WebContentInterceptor;

/**
 * 공개 화면 · CSS · JS 에 Cache-Control: no-cache 를 붙인다(쓰기 전에 바뀌었는지 묻고, 그대로면 304).
 * 헤더가 없으면 브라우저가 임의로 옛 화면을 몇 시간 쓸 수 있어, 배포한 뒤에도 옛 화면이 남는다.
 * 관리자 화면은 넣지 않는다. AdminTokenFilter 의 no-store 를 덮어쓰면 안 된다.
 *
 * 배경: docs/decisions.md D-069
 */
@Configuration
class PageCacheConfig implements WebMvcConfigurer {

    static final String ADMIN_PAGE = "/admin.html";

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        WebContentInterceptor noCache = new WebContentInterceptor();
        noCache.addCacheMapping(CacheControl.noCache(), "/**");
        registry.addInterceptor(noCache)
                .addPathPatterns("/", "/*.html", "/css/**", "/js/**", "/sw.js", "/manifest.json")
                .excludePathPatterns(ADMIN_PAGE);
    }
}
