package kr.hojun.policymatch.recommend;

import jakarta.servlet.http.HttpServletRequest;
import kr.hojun.policymatch.match.MatchRateLimiter;
import kr.hojun.policymatch.match.MatchRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 문장으로 찾기. 매칭 SQL 을 쓰므로 검색 · 추천과 같은 IP 한도({@link MatchRateLimiter})를 함께 쓴다.
 * 읽기만 하고 아무것도 저장하지 않아 CSRF 검사에서 뺀다(SecurityConfig).
 *
 * 배경: docs/decisions.md D-052
 */
@RestController
public class SentenceSearchController {

    private final SentenceSearchService service;
    private final MatchRateLimiter limiter;

    SentenceSearchController(SentenceSearchService service, MatchRateLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    @PostMapping("/api/v1/recommendations/sentence")
    public SentenceResponse search(@RequestBody(required = false) SentenceRequest body, HttpServletRequest http) {
        if (!limiter.tryAcquire(http.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "잠시 후 다시 시도해 주세요. 검색과 추천은 합쳐서 1분에 " + limiter.maxPerWindow() + "번까지 할 수 있습니다.");
        }
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 본문이 비어 있습니다.");
        }
        return service.search(new MatchRequest(body.age(), body.sido(), body.income(), body.job()), body.sentence());
    }
}
