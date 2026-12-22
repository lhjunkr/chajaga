package kr.hojun.policymatch.question;

import java.util.List;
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
 * 자격 질문 배치 관리 API. /api/v1/admin/** 라 ADMIN 만 부를 수 있다(유료 호출).
 *
 *  POST /api/v1/admin/question/generate?limit=30            자주 나오는 정책 순위대로 30건. limit 은 꼭 적는다
 *  POST /api/v1/admin/question/generate?scope=KNOWN         이미 만든 정책 가운데 원문이 바뀐 것
 *  POST /api/v1/admin/question/generate?scope=ALL           전체
 *  GET  /api/v1/admin/question/runs/latest · /summary       진행 · 결과
 *  GET  /api/v1/admin/question/review?ids=1,2               원문 문장과 질문을 나란히(검수용)
 *
 * 배경: docs/decisions.md D-055
 */
@RestController
@RequestMapping("/api/v1/admin/question")
public class AdminQuestionController {

    private final QuestionGenerator generator;
    private final QuestionStore store;

    public AdminQuestionController(QuestionGenerator generator, QuestionStore store) {
        this.generator = generator;
        this.store = store;
    }

    @PostMapping("/generate")
    public ResponseEntity<?> generate(@RequestParam(defaultValue = "FREQUENT") QuestionGenerator.Scope scope,
                                      @RequestParam(defaultValue = "0") int limit, @RequestParam(defaultValue = "false") boolean force) {
        if (scope == QuestionGenerator.Scope.FREQUENT && limit < 1) {
            return ResponseEntity.badRequest().body(Map.of("error", "LIMIT_REQUIRED", "message", "만들 건수(limit)를 적어 주세요. 예: limit=30"));
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(generator.start(scope, Math.max(0, limit), force));
    }

    @GetMapping("/runs/latest")
    public ResponseEntity<Map<String, Object>> latest() {
        return store.latestRun().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return store.summary();
    }

    @GetMapping("/review")
    public List<Map<String, Object>> review(@RequestParam List<Long> ids) {
        return store.review(ids);
    }

    @ExceptionHandler(GuideBusyException.class)
    public ResponseEntity<Map<String, String>> busy(GuideBusyException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "QUESTION_RUNNING", "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> disabled(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "QUESTION_DISABLED", "message", e.getMessage()));
    }
}
