package kr.hojun.policymatch.guide;

import java.util.Map;
import kr.hojun.policymatch.collect.Source;
import kr.hojun.policymatch.collect.UnknownSourceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가이드 배치 관리 API (D-039 · D-044). /api/v1/admin/** 라 ADMIN(관리자 로그인 또는 X-Admin-Token)만 부를 수 있다(SecurityConfig).
 * 유료 호출이므로 열어 두면 누구나 Gemini 요금을 쓸 수 있다 → 관리 경로에만 둔다.
 *
 *  POST /api/v1/admin/guide/generate?limit=5            시험 5건(약 0.5센트)
 *  POST /api/v1/admin/guide/generate                    전체(활성 · 숨김 아님 · 청소년 전용 제외). 바로 202, 백그라운드 실행
 *  POST /api/v1/admin/guide/generate?source=youth       출처 하나만
 *  POST /api/v1/admin/guide/generate?force=true         같은 원문 · 같은 판이어도 다시(프롬프트를 같은 판 번호로 고쳤을 때만)
 *  GET  /api/v1/admin/guide/runs/latest                 마지막 실행의 진행 · 결과(100건마다 갱신)
 *  GET  /api/v1/admin/guide/summary                     가이드 상태별 수 · 칸별 판정 수
 */
@RestController
@RequestMapping("/api/v1/admin/guide")
public class AdminGuideController {

    private final GuideGenerator generator;
    private final GuideStore store;

    public AdminGuideController(GuideGenerator generator, GuideStore store) {
        this.generator = generator;
        this.store = store;
    }

    @PostMapping("/generate")
    public ResponseEntity<GuideGenerator.Started> generate(@RequestParam(required = false) String source,
                                                           @RequestParam(defaultValue = "0") int limit,
                                                           @RequestParam(defaultValue = "false") boolean force) {
        String code = source == null || source.isBlank() ? null : Source.fromCode(source).code();
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(generator.start(code, Math.max(0, limit), force));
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
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "GUIDE_RUNNING", "message", e.getMessage()));
    }

    @ExceptionHandler(UnknownSourceException.class)
    public ResponseEntity<Map<String, String>> unknownSource(UnknownSourceException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", "UNKNOWN_SOURCE", "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> disabled(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "GUIDE_DISABLED", "message", e.getMessage()));
    }
}
