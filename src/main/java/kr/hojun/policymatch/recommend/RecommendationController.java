package kr.hojun.policymatch.recommend;

import jakarta.servlet.http.HttpServletRequest;
import kr.hojun.policymatch.match.MatchRateLimiter;
import kr.hojun.policymatch.match.MatchRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 추천 3개. 매칭 SQL 을 쓰므로 검색과 같은 IP 한도({@link MatchRateLimiter})를 함께 쓴다. */
@RestController
public class RecommendationController {

    private final RecommendationService service;
    private final MatchRateLimiter limiter;

    RecommendationController(RecommendationService service, MatchRateLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    /** 값 검증은 매칭과 같은 규칙(PolicyMatchService)이 하므로 여기서는 모두 선택으로 받는다. */
    @GetMapping("/api/v1/recommendations")
    public RecommendationResponse recommend(@RequestParam(required = false) Integer age,
                                            @RequestParam(required = false) String sido,
                                            @RequestParam(required = false) Long income,
                                            @RequestParam(required = false) String job,
                                            @RequestParam(required = false) String purpose,
                                            HttpServletRequest http) {
        if (!limiter.tryAcquire(http.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "잠시 후 다시 시도해 주세요. 검색과 추천은 합쳐서 1분에 " + limiter.maxPerWindow() + "번까지 할 수 있습니다.");
        }
        return service.recommend(new MatchRequest(age, sido, income, job), purpose);
    }
}
