package kr.hojun.policymatch.recommend;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.guide.ApplySiteStore;
import kr.hojun.policymatch.match.IncomeStatus;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.match.PolicyMatchService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 추천 3개: 기존 매칭(캐시 포함) → 목적으로 거르기 → 순서 규칙 → 중복 제외 → 경로 판정.
 * AI 는 부르지 않는다. 배치가 저장해 둔 값만 읽는다.
 *
 * 배경: docs/decisions.md D-039 · D-046
 */
@Service
public class RecommendationService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final PolicyMatchService matching;
    private final RecommendationStore store;
    private final ApplySiteStore sites;
    private final CategoryCatalog catalog;

    RecommendationService(PolicyMatchService matching, RecommendationStore store, ApplySiteStore sites,
                          CategoryCatalog catalog) {
        this.matching = matching;
        this.store = store;
        this.sites = sites;
        this.catalog = catalog;
    }

    /** @param purpose 목적 = 열린 탭 코드(housing · welfare …). null 이면 모든 분야 */
    public RecommendationResponse recommend(MatchRequest request, String purpose) {
        if (purpose != null && catalog.openTabs().stream().noneMatch(t -> t.code().equals(purpose))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "존재하지 않는 목적입니다: " + purpose + ". 목록은 GET /api/v1/categories 의 탭 코드");
        }
        List<MatchedPolicy> matched = eligible(request).stream()
                .filter(p -> purpose == null || p.categories().stream().anyMatch(c -> c.startsWith(purpose + ".")))
                .toList();

        LocalDate today = today();
        List<Candidate> candidates = store.candidates(matched);
        List<Relation> relations = store.relations();
        List<Candidate> picked = RecommendationOrder.pick(RecommendationOrder.sort(candidates, today), relations);
        return new RecommendationResponse(candidates.size(), items(picked, candidates, relations, today));
    }

    /** 자격이 맞는 정책(매칭 · 캐시 포함). 소득 미충족은 추천에서 뺀다. */
    List<MatchedPolicy> eligible(MatchRequest request) {
        return matching.match(request).policies().stream()
                .filter(p -> p.incomeStatus() != IncomeStatus.NOT_MET)
                .toList();
    }

    /** 고른 후보 → 응답 항목(순위 · 경로 · 관계). 관계는 candidates 안에서만 알린다. */
    List<RecommendationResponse.Item> items(List<Candidate> picked, List<Candidate> candidates, List<Relation> relations,
                                            LocalDate today) {
        Map<Long, String> titles = candidates.stream()
                .collect(Collectors.toMap(c -> c.policy().id(), c -> c.policy().title(), (a, b) -> a));
        List<RecommendationResponse.Item> items = new ArrayList<>();
        for (Candidate c : picked) {
            items.add(item(items.size() + 1, c, today, related(c.policy().id(), relations, titles)));
        }
        return items;
    }

    static LocalDate today() {
        return LocalDate.now(SEOUL);
    }

    private RecommendationResponse.Item item(int rank, Candidate c, LocalDate today,
                                             List<RecommendationResponse.Related> related) {
        MatchedPolicy p = c.policy();
        Function<Long, String> method = store::applyMethod;
        return new RecommendationResponse.Item(rank, p.id(), p.title(), p.source(), c.org(),
                c.certain(), c.checks().stream().map(Enum::name).toList(),
                p.applyStartDate(), p.applyEndDate(), RecommendationOrder.soon(p.applyEndDate(), today),
                c.annualKrw(), ApplyRoute.of(c, sites::resolve, method), related);
    }

    /** 이 사용자의 후보 안에서만 알린다. REQUIRES 는 이 정책이 먼저 필요로 하는 쪽일 때만 뜻이 있다. */
    private static List<RecommendationResponse.Related> related(long id, List<Relation> relations, Map<Long, String> titles) {
        List<RecommendationResponse.Related> out = new ArrayList<>();
        for (Relation r : relations) {
            boolean mine = r.a() == id || (r.b() == id && r.type() != Relation.Type.REQUIRES);
            long other = r.a() == id ? r.b() : r.a();
            if (mine && titles.containsKey(other)) {
                out.add(new RecommendationResponse.Related(r.type().name(), other, titles.get(other)));
            }
        }
        return out;
    }
}
