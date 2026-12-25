package kr.hojun.policymatch.usage;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.journey.BlockReason;
import kr.hojun.policymatch.journey.JourneyState;
import kr.hojun.policymatch.match.PolicyLinks;
import kr.hojun.policymatch.match.PolicyMatchRepository;
import kr.hojun.policymatch.recommend.ApplyRoute;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 화면에서 일어나지만 서버를 거치지 않는 두 가지 동작을 세는 API.
 *
 *  - 탭 · 칩: 화면 안에서 걸러 보여 주기만 하므로 서버가 알 수 없다 → 누를 때 화면이 알려 준다.
 *  - 신청처 이동: 링크가 정부 사이트로 바로 가므로 서버가 알 수 없다 → /go/{id} 를 거쳐 가게 한다.
 * 검색은 원래 서버(POST /api/v1/policies/match)를 거치므로 그쪽 컨트롤러에서 센다.
 *
 * 배경: docs/decisions.md D-024
 */
@RestController
public class UsageController {

    static final String ALL_TAB = "all";

    /** SELECTED … STOPPED 와 BLOCKED.LOGIN 같은 막힘 이유. */
    static final Set<String> JOURNEY_STEPS = Stream.concat(
            Arrays.stream(JourneyState.values()).map(Enum::name),
            Arrays.stream(BlockReason.values()).map(r -> "BLOCKED." + r.name())).collect(Collectors.toUnmodifiableSet());

    private final UsageCounter counter;
    private final PolicyMatchRepository policies;
    private final Set<String> tabCodes;

    public UsageController(UsageCounter counter, PolicyMatchRepository policies, CategoryCatalog catalog) {
        this.counter = counter;
        this.policies = policies;
        Set<String> codes = new HashSet<>();
        codes.add(ALL_TAB);
        catalog.openTabs().forEach(tab -> codes.add(tab.code()));
        codes.addAll(catalog.openChipCodes());
        this.tabCodes = Set.copyOf(codes);
    }

    /**
     * 탭 · 칩 클릭을 센다. 화면에 있는 코드(all · 열린 탭 · 그 칩)만 받는다.
     * 아무 글자나 세면 집계 칸이 끝없이 늘어나고, 화면에 없는 값이 지표에 섞인다.
     */
    @PostMapping("/api/v1/usage/tab")
    public ResponseEntity<Void> tab(@RequestParam("code") String code,
                                    @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        if (!tabCodes.contains(code)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "없는 탭 · 칩 코드입니다: " + code);
        }
        counter.record(UsageMetric.TAB, code, userAgent);
        return ResponseEntity.noContent().build();
    }

    /**
     * 신청 여정의 단계 도달 · 막힘을 센다. 비회원의 여정은 서버에 없으므로 완주율은 이 횟수로 본다.
     * 정책 번호는 받지 않는다(건강 관련 정책도 같은 주소로 세므로 무엇을 신청하는지 남기지 않는다).
     */
    @PostMapping("/api/v1/usage/journey")
    public ResponseEntity<Void> journey(@RequestParam("step") String step,
                                        @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        if (!JOURNEY_STEPS.contains(step)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "없는 여정 단계입니다.");
        }
        counter.record(UsageMetric.JOURNEY, step, userAgent);
        return ResponseEntity.noContent().build();
    }

    /**
     * 신청처로 이동한다. 저장된 그 정책의 주소로 302 를 돌려주면서 횟수를 1 더한다.
     * to=apply(기본) → "신청하기" 주소, to=ref → "참고 링크" 주소, to=backup → 예비 주소(ApplyRoute.backup).
     *  - 주소는 DB 에서만 가져온다(RedirectTarget). 요청이 주소를 정할 수 없다.
     *  - 브라우저 · 중간 서버가 이 이동을 캐시하면 다음 클릭이 서버에 오지 않아 세지 못하므로 no-store 를 붙인다.
     *  - 검색엔진이 이 주소를 따라가거나 색인하지 않게 X-Robots-Tag 를 단다(화면 링크에도 rel=nofollow).
     */
    @GetMapping("/go/{id}")
    public ResponseEntity<Void> go(@PathVariable long id,
                                   @RequestParam(value = "to", defaultValue = "apply") String to,
                                   @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        UsageMetric metric = switch (to) {
            case "apply" -> UsageMetric.APPLY;
            case "ref" -> UsageMetric.REF;
            case "backup" -> UsageMetric.BACKUP;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "to 는 apply · ref · backup 가운데 하나여야 합니다.");
        };
        PolicyLinks links = policies.findLinks(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "정책을 찾을 수 없습니다: " + id));
        Optional<String> found = metric == UsageMetric.BACKUP
                ? ApplyRoute.backup(links.applyUrl(), links.refUrl()).map(ApplyRoute.Backup::target)
                : RedirectTarget.of(metric == UsageMetric.REF ? links.refUrl() : links.applyUrl());
        String target = found.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이동할 주소가 없는 정책입니다: " + id));
        counter.record(metric, Long.toString(id), userAgent);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, target)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Robots-Tag", "noindex, nofollow")
                .build();
    }
}
