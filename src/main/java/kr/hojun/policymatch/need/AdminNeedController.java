package kr.hojun.policymatch.need;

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
 * 필요 태그 배치 관리 API. /api/v1/admin/** 라 ADMIN 만 부를 수 있다(유료 호출).
 *
 *  POST /api/v1/admin/need/generate?limit=30     시험 30건(비용 측정)
 *  POST /api/v1/admin/need/generate              전체. 바로 202, 백그라운드 실행. 원문이 같은 READY 는 건너뜀
 *  POST /api/v1/admin/need/generate?force=true   같은 원문 · 같은 판이어도 다시
 *  GET  /api/v1/admin/need/runs/latest           마지막 실행의 진행 · 결과(100건마다 갱신)
 *  GET  /api/v1/admin/need/summary               상태별 · 태그별 수
 *
 * 배경: docs/decisions.md D-052
 */
@RestController
@RequestMapping("/api/v1/admin/need")
public class AdminNeedController {

    private final NeedTagger tagger;
    private final NeedStore store;

    public AdminNeedController(NeedTagger tagger, NeedStore store) {
        this.tagger = tagger;
        this.store = store;
    }

    @PostMapping("/generate")
    public ResponseEntity<NeedTagger.Started> generate(@RequestParam(defaultValue = "0") int limit,
                                                       @RequestParam(defaultValue = "false") boolean force) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(tagger.start(Math.max(0, limit), force));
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
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "NEED_RUNNING", "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> disabled(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "NEED_DISABLED", "message", e.getMessage()));
    }
}
