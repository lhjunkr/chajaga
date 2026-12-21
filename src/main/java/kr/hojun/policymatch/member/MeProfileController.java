package kr.hojun.policymatch.member;

import jakarta.servlet.http.HttpServletRequest;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.PolicyMatchService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인한 사람의 검색 조건 저장 · 조회 · 삭제. 저장한 적이 없으면 GET 은 204 다.
 * 검증은 검색과 같은 규칙(PolicyMatchService)을 쓴다 → 저장된 조건으로 검색하면 항상 통과한다.
 *
 * 배경: docs/decisions.md D-041 · D-048
 */
@RestController
@RequestMapping("/api/v1/me/profile")
public class MeProfileController {

    private final CurrentMember current;
    private final MemberProfileStore store;
    private final PolicyMatchService matching;

    public MeProfileController(CurrentMember current, MemberProfileStore store, PolicyMatchService matching) {
        this.current = current;
        this.store = store;
        this.matching = matching;
    }

    @GetMapping
    public ResponseEntity<MemberProfileStore.Profile> get(HttpServletRequest http) {
        return store.find(current.require(http))
                .map(p -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(p))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PutMapping
    public ResponseEntity<Void> save(@RequestBody MatchRequest body, HttpServletRequest http) {
        long memberId = current.require(http);
        matching.validateConditions(body);
        store.save(memberId, body);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(HttpServletRequest http) {
        store.delete(current.require(http));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
