package kr.hojun.policymatch.coach;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.hojun.policymatch.coach.CoachResponse.Item;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.guide.ApplySiteStore;
import kr.hojun.policymatch.guide.GuideField;
import kr.hojun.policymatch.match.PolicyDetailRateLimiter;
import kr.hojun.policymatch.page.PolicyPageRepository;
import kr.hojun.policymatch.page.PolicyPageRow;
import kr.hojun.policymatch.page.PolicyPageView;
import kr.hojun.policymatch.recommend.ApplyRoute;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/**
 * 고른 정책의 신청 안내: 확인할 조건 · 서류 · 신청하는 곳. AI 는 부르지 않고 배치가 저장한 값만 읽는다.
 * 정책을 하나씩 내주는 입구라 상세 조회와 같은 IP 한도를 함께 쓴다.
 *
 * 배경: docs/decisions.md D-039 · D-041 · D-050
 */
@RestController
public class CoachController {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 여기서 따로 다루는 칸: 금액은 추천 카드, 서류는 documents 목록이 보여 준다. */
    private static final Set<GuideField> SEPARATE = Set.of(GuideField.BENEFIT_AMOUNT, GuideField.DOCUMENTS);

    private final CoachStore store;
    private final PolicyPageRepository policies;
    private final ApplySiteStore sites;
    private final PolicyDetailRateLimiter limiter;

    CoachController(CoachStore store, PolicyPageRepository policies, ApplySiteStore sites, PolicyDetailRateLimiter limiter) {
        this.store = store;
        this.policies = policies;
        this.sites = sites;
        this.limiter = limiter;
    }

    @GetMapping("/api/v1/policies/{id}/coach")
    public CoachResponse coach(@PathVariable long id, HttpServletRequest http) {
        if (!limiter.tryAcquire(http.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 시도해 주세요. 정책 상세와 신청 안내는 합쳐서 1분에 "
                    + PolicyDetailRateLimiter.MAX_PER_WINDOW + "번까지 볼 수 있습니다.");
        }
        PolicyPageRow p = policies.find(id).orElseThrow(CoachController::notFound);
        CoachStore.Extra extra = store.extra(id).orElseThrow(CoachController::notFound);
        Map<GuideField, JsonNode> shown = store.shownFields(id);

        Map<String, List<Item>> ai = new LinkedHashMap<>();
        shown.forEach((field, node) -> {
            List<Item> items = SEPARATE.contains(field) ? List.of() : CoachStore.items(field, node);
            if (!items.isEmpty()) {
                ai.put(field.key(), items);
            }
        });

        String method = PolicyPageView.display(p.applyMethod());
        Set<ApplyMode> modes = CoachStore.modes(shown.get(GuideField.APPLY_MODE));
        ApplyRoute route = ApplyRoute.of(id, p.applyUrl(), p.refUrl(), modes,
                ApplyRoute.noRoute(modes, p.applyUrl(), method != null), sites::resolve, () -> method);

        boolean knownAge = PolicyPageView.AGE_SOURCES.contains(p.source());
        LocalDate end = p.applyEndDate();
        return new CoachResponse(id, PolicyPageView.display(p.title()), p.source(), PolicyPageView.sourceLabel(p.source()),
                PolicyPageView.display(p.supervisingOrg()), p.applyStartDate(), end,
                end != null && end.isBefore(LocalDate.now(SEOUL)),
                end == null && PolicyPageView.PERIOD_CLOSED_CODE.equals(p.applyPeriodCd()),
                PolicyPageView.display(p.applyPeriodText()),
                knownAge ? limit(p.minAge()) : null, knownAge ? limit(p.maxAge()) : null,
                PolicyPageView.ageText(p), PolicyPageView.incomeText(p), extra.sensitive(), route, ai,
                shown.containsKey(GuideField.DOCUMENTS) ? store.documents(id) : List.of(),
                new CoachResponse.Original(PolicyPageView.display(p.supportContent()),
                        PolicyPageView.display(p.extraQualification()), method,
                        PolicyPageView.display(extra.requiredDocuments()), PolicyPageView.display(extra.etcMatters())));
    }

    /** 원본의 0 은 '제한 없음'이다. */
    private static Integer limit(Integer age) {
        return age == null || age == 0 ? null : age;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 정책입니다.");
    }
}
