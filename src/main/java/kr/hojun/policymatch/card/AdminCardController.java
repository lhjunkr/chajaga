package kr.hojun.policymatch.card;

import java.util.Map;
import kr.hojun.policymatch.guide.GuideBusyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 정책 카드 배치 관리 API. /api/v1/admin/** 라 ADMIN 만 부를 수 있다(유료 호출).
 *
 *  POST /api/v1/admin/card/generate?limit=30     시험 30건(비용 측정)
 *  POST /api/v1/admin/card/generate              전체. 바로 202, 백그라운드 실행. 원문이 같은 READY 는 건너뜀
 *  POST /api/v1/admin/card/generate?force=true   같은 원문 · 같은 판이어도 다시
 *  GET  /api/v1/admin/card/runs/latest           마지막 실행의 진행 · 결과(100건마다 갱신)
 *  GET  /api/v1/admin/card/summary               상태별 · 종류별 · 대상별 수, 카드가 준비된 비율
 *
 * 배경: docs/decisions.md D-054
 */
@RestController
@RequestMapping("/api/v1/admin/card")
public class AdminCardController {

    private final CardGenerator generator;
    private final CardStore store;

    public AdminCardController(CardGenerator generator, CardStore store) {
        this.generator = generator;
        this.store = store;
    }

    @PostMapping("/generate")
    public ResponseEntity<CardGenerator.Started> generate(@RequestParam(defaultValue = "0") int limit,
                                                       @RequestParam(defaultValue = "false") boolean force) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(generator.start(Math.max(0, limit), force));
    }

    @GetMapping("/runs/latest")
    public ResponseEntity<Map<String, Object>> latest() {
        return store.latestRun().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return store.summary();
    }

    @ExceptionHandler(GuideBusyException.class)
    public ResponseEntity<Map<String, String>> busy(GuideBusyException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "CARD_RUNNING", "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> disabled(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "CARD_DISABLED", "message", e.getMessage()));
    }
}
