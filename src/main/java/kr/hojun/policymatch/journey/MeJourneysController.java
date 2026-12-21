package kr.hojun.policymatch.journey;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import kr.hojun.policymatch.journey.JourneyStore.MoveResult;
import kr.hojun.policymatch.member.CurrentMember;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 로그인한 사람의 신청 여정. 여정은 회원당 정책마다 하나라 주소에 정책 번호를 쓴다(브라우저 저장본과 같은 열쇠).
 *
 *  - GET    /api/v1/me/journeys                              목록
 *  - PUT    /{policyId}                                      시작(이미 있으면 그대로)
 *  - POST   /{policyId}/check   {result}                     자격 확인 결과: CLEAR · WARNED
 *  - POST   /{policyId}/state   {to}                         서류 준비 · 이동 · 제출함 · 결과 · 그만둠 · 다시 시작
 *  - POST   /{policyId}/block   {reason}                     막힘(단계는 그대로)
 *  - PUT · DELETE /{policyId}/documents/{code}               서류 체크 · 해제
 *  - DELETE /{policyId}                                      여정 삭제
 *  - POST   /merge              {journeys}                   로그인 직후 한 번: 브라우저 여정 합치기
 *
 * 404 없는 정책 · 여정, 409 허용하지 않는 전이 · 동시 변경, 422 건강 관련이라 서버에 저장하지 않음(브라우저에만).
 *
 * 배경: docs/decisions.md D-041 · D-047 · D-048
 */
@RestController
@RequestMapping("/api/v1/me/journeys")
public class MeJourneysController {

    static final int MERGE_LIMIT = 100;
    static final int DOCUMENT_LIMIT = 100;

    public record ListResponse(List<JourneyItem> items) {
    }

    public record CheckRequest(Eligibility result) {
    }

    public record StateRequest(JourneyState to) {
    }

    public record BlockRequest(BlockReason reason) {
    }

    public record MergeRequest(List<JourneyMerge.Local> journeys) {
    }

    public record MergeResponse(JourneyMerge.Result result, List<JourneyItem> items) {
    }

    private final CurrentMember current;
    private final JourneyStore journeys;
    private final MemberDocumentStore documents;
    private final JourneyMerge merge;

    public MeJourneysController(CurrentMember current, JourneyStore journeys, MemberDocumentStore documents, JourneyMerge merge) {
        this.current = current;
        this.journeys = journeys;
        this.documents = documents;
        this.merge = merge;
    }

    @GetMapping
    public ResponseEntity<ListResponse> list(HttpServletRequest http) {
        return ok(new ListResponse(items(current.require(http))));
    }

    @PutMapping("/{policyId}")
    public ResponseEntity<JourneyItem> start(@PathVariable long policyId, HttpServletRequest http) {
        long memberId = current.require(http);
        switch (journeys.start(memberId, policyId)) {
            case NO_POLICY -> throw error(HttpStatus.NOT_FOUND, "없는 정책입니다.");
            case LOCAL_ONLY -> throw localOnly("정책");
            default -> { }
        }
        return ok(item(memberId, policyId));
    }

    @PostMapping("/{policyId}/check")
    public ResponseEntity<JourneyItem> check(@PathVariable long policyId, @RequestBody CheckRequest body, HttpServletRequest http) {
        long memberId = current.require(http);
        require(body.result(), "result");
        return moved(memberId, policyId, journeys.check(memberId, journeyId(memberId, policyId), body.result()));
    }

    @PostMapping("/{policyId}/state")
    public ResponseEntity<JourneyItem> state(@PathVariable long policyId, @RequestBody StateRequest body, HttpServletRequest http) {
        long memberId = current.require(http);
        require(body.to(), "to");
        if (body.to() == JourneyState.CHECKED) {
            throw error(HttpStatus.BAD_REQUEST, "자격 확인은 /check 로 결과와 함께 보내야 합니다.");
        }
        return moved(memberId, policyId, journeys.move(memberId, journeyId(memberId, policyId), body.to()));
    }

    @PostMapping("/{policyId}/block")
    public ResponseEntity<Void> block(@PathVariable long policyId, @RequestBody BlockRequest body, HttpServletRequest http) {
        long memberId = current.require(http);
        require(body.reason(), "reason");
        if (!journeys.block(memberId, journeyId(memberId, policyId), body.reason())) {
            throw localOnly("정책");
        }
        return noContent();
    }

    @PutMapping("/{policyId}/documents/{code}")
    public ResponseEntity<Void> prepare(@PathVariable long policyId, @PathVariable String code, HttpServletRequest http) {
        return document(policyId, code, true, http);
    }

    @DeleteMapping("/{policyId}/documents/{code}")
    public ResponseEntity<Void> unprepare(@PathVariable long policyId, @PathVariable String code, HttpServletRequest http) {
        return document(policyId, code, false, http);
    }

    /** 없어도 204. 함께 쓰는 서류 체크는 다른 여정이 쓰므로 남는다. */
    @DeleteMapping("/{policyId}")
    public ResponseEntity<Void> delete(@PathVariable long policyId, HttpServletRequest http) {
        journeys.delete(current.require(http), policyId);
        return noContent();
    }

    @PostMapping("/merge")
    public ResponseEntity<MergeResponse> merge(@RequestBody MergeRequest body, HttpServletRequest http) {
        long memberId = current.require(http);
        List<JourneyMerge.Local> locals = body.journeys() == null ? List.of() : body.journeys();
        if (locals.size() > MERGE_LIMIT) {
            throw error(HttpStatus.BAD_REQUEST, "한 번에 합칠 수 있는 여정은 " + MERGE_LIMIT + "개까지입니다.");
        }
        for (JourneyMerge.Local l : locals) {
            if (l == null || l.policyId() == null || l.state() == null) {
                throw error(HttpStatus.BAD_REQUEST, "여정마다 policyId 와 state 가 있어야 합니다.");
            }
            if (l.eligibility() == null && l.state() != JourneyState.SELECTED && l.state() != JourneyState.STOPPED) {
                throw error(HttpStatus.BAD_REQUEST, "자격 확인을 지난 여정에는 eligibility 가 있어야 합니다.");
            }
            if (l.documents() != null && l.documents().size() > DOCUMENT_LIMIT) {
                throw error(HttpStatus.BAD_REQUEST, "여정 하나의 서류는 " + DOCUMENT_LIMIT + "개까지입니다.");
            }
        }
        JourneyMerge.Result result = merge.merge(memberId, locals);
        return ok(new MergeResponse(result, items(memberId)));
    }

    private ResponseEntity<Void> document(long policyId, String code, boolean prepared, HttpServletRequest http) {
        long memberId = current.require(http);
        long journeyId = journeyId(memberId, policyId);
        if (journeys.localOnly(policyId)) {
            throw localOnly("정책");
        }
        switch (documents.set(memberId, journeyId, code, prepared)) {
            case NO_DOCUMENT -> throw error(HttpStatus.NOT_FOUND, "없는 서류입니다.");
            case LOCAL_ONLY -> throw localOnly("서류");
            default -> { }
        }
        return noContent();
    }

    private ResponseEntity<JourneyItem> moved(long memberId, long policyId, MoveResult result) {
        switch (result) {
            case NOT_FOUND -> throw error(HttpStatus.NOT_FOUND, "시작하지 않은 여정입니다.");
            case LOCAL_ONLY -> throw localOnly("정책");
            case NOT_ALLOWED -> throw error(HttpStatus.CONFLICT, "지금 단계에서는 할 수 없습니다.");
            case CONFLICT -> throw error(HttpStatus.CONFLICT, "다른 기기에서 먼저 바꿨습니다. 새로고침해 주세요.");
            default -> { }
        }
        return ok(item(memberId, policyId));
    }

    private long journeyId(long memberId, long policyId) {
        return journeys.findByPolicy(memberId, policyId)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "시작하지 않은 여정입니다.")).id();
    }

    private List<JourneyItem> items(long memberId) {
        return journeys.list(memberId, documents.byJourney(memberId));
    }

    private JourneyItem item(long memberId, long policyId) {
        return items(memberId).stream().filter(i -> i.policyId() == policyId).findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "없는 정책입니다."));
    }

    private static void require(Object value, String name) {
        if (value == null) {
            throw error(HttpStatus.BAD_REQUEST, name + " 값이 필요합니다.");
        }
    }

    private static ResponseStatusException localOnly(String what) {
        return error(HttpStatus.valueOf(422), "건강 관련 " + what + "은(는) 서버에 저장하지 않습니다. 이 브라우저에만 저장됩니다.");
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
