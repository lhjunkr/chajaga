package kr.hojun.policymatch.recommend;

import kr.hojun.policymatch.match.MatchRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 문장으로 찾기의 정확도 측정용 관리 API(ADMIN 만). 공개 API 와 같은 코드를 부르고, 단계마다 남은 정책 번호를 함께 돌려준다.
 * 꼭 나와야 할 정책이 자격 · 후보 · 고르기 중 어디서 빠졌는지 보는 데 쓴다(scripts/sentence-eval.py).
 *
 * 배경: docs/decisions.md D-054
 */
@RestController
public class AdminSentenceController {

    private final SentenceSearchService service;

    AdminSentenceController(SentenceSearchService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/admin/sentence/trace")
    public Object trace(@RequestBody SentenceRequest body) {
        return service.trace(new MatchRequest(body.age(), body.sido(), body.income(), body.job()), body.sentence());
    }
}
