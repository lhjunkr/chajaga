package kr.hojun.policymatch.coach;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import kr.hojun.policymatch.card.CardStore;
import kr.hojun.policymatch.coach.CoachResponse.Item;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.guide.ApplySiteStore;
import kr.hojun.policymatch.guide.GuideField;
import kr.hojun.policymatch.match.PolicyDetailRateLimiter;
import kr.hojun.policymatch.page.PolicyPageRepository;
import kr.hojun.policymatch.page.PolicyPageRow;
import kr.hojun.policymatch.page.PolicyPageView;
import kr.hojun.policymatch.question.MedianIncomeStore;
import kr.hojun.policymatch.question.PolicyQuestions;
import kr.hojun.policymatch.question.QuestionStore;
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
 * 원본에서 내려간 정책도 준다. 비회원의 신청은 브라우저에만 있어 서버가 가릴 수 없으므로 gone 으로 알리고 화면이 나눈다.
 *
 * 배경: docs/decisions.md D-039 · D-041 · D-050 · D-055 · D-096
 */
@RestController
public class CoachController {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 여기서 따로 다루는 칸: 금액은 추천 카드, 서류는 documents 목록이 보여 준다. */
    private static final Set<GuideField> SEPARATE = Set.of(GuideField.BENEFIT_AMOUNT, GuideField.DOCUMENTS);

    private static final Pattern MEDIAN = Pattern.compile("중위 ?소득");

    private final CoachStore store;
    private final PolicyPageRepository policies;
    private final ApplySiteStore sites;
    private final PolicyDetailRateLimiter limiter;

    private final CardStore cards;
    private final QuestionStore questions;
    private final MedianIncomeStore incomes;

    CoachController(CoachStore store, PolicyPageRepository policies, ApplySiteStore sites, PolicyDetailRateLimiter limiter,
                    CardStore cards, QuestionStore questions, MedianIncomeStore incomes) {
        this.store = store;
        this.policies = policies;
        this.sites = sites;
        this.limiter = limiter;
        this.cards = cards;
        this.questions = questions;
        this.incomes = incomes;
    }

    @GetMapping("/api/v1/policies/{id}/coach")
    public CoachResponse coach(@PathVariable long id, HttpServletRequest http) {
        if (!limiter.tryAcquire(http.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 시도해 주세요. 정책 상세와 신청 안내는 합쳐서 1분에 "
                    + PolicyDetailRateLimiter.MAX_PER_WINDOW + "번까지 볼 수 있습니다.");
        }
        PolicyPageRepository.Found found = policies.findEvenIfGone(id).orElseThrow(CoachController::notFound);
        PolicyPageRow p = found.policy();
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

        CoachResponse.Original original = new CoachResponse.Original(PolicyPageView.display(p.supportContent()),
                PolicyPageView.display(p.extraQualification()), method,
                PolicyPageView.display(extra.requiredDocuments()), PolicyPageView.display(extra.etcMatters()));
        String incomeText = PolicyPageView.incomeText(p);
        PolicyQuestions asked = questions.shown(id).orElse(null);
        CoachResponse.Card card = Optional.ofNullable(cards.cards(List.of(id)).get(id))
                .map(c -> new CoachResponse.Card(c.summary(), c.amount(), c.period())).orElse(null);
        boolean median = Stream.of(original.qualification(), original.support(), original.etc(), incomeText)
                .anyMatch(t -> t != null && MEDIAN.matcher(t).find());

        boolean knownAge = PolicyPageView.AGE_SOURCES.contains(p.source());
        LocalDate end = p.applyEndDate();
        return new CoachResponse(id, found.gone(), PolicyPageView.display(p.title()), p.source(), PolicyPageView.sourceLabel(p.source()),
                PolicyPageView.display(p.supervisingOrg()), p.applyStartDate(), end,
                end != null && end.isBefore(LocalDate.now(SEOUL)),
                end == null && PolicyPageView.PERIOD_CLOSED_CODE.equals(p.applyPeriodCd()),
                PolicyPageView.display(p.applyPeriodText()),
                knownAge ? limit(p.minAge()) : null, knownAge ? limit(p.maxAge()) : null,
                PolicyPageView.ageText(p), incomeText, extra.sensitive(), route, ai,
                shown.containsKey(GuideField.DOCUMENTS) ? store.documents(id) : List.of(),
                original, card, store.sidoCodes(id), store.jobCodes(id), asked, median ? incomes.current().orElse(null) : null,
                store.documentLinks(original.documents()),
                ApplyRoute.backup(p.applyUrl(), p.refUrl())
                        .map(b -> new CoachResponse.Backup(b.kind(), "/go/" + id + "?to=backup")).orElse(null));
    }

    /** 원본의 0 은 '제한 없음'이다. */
    private static Integer limit(Integer age) {
        return age == null || age == 0 ? null : age;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 정책입니다.");
    }
}
