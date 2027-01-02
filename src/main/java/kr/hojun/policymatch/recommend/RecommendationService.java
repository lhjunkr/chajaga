package kr.hojun.policymatch.recommend;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.hojun.policymatch.card.CardStore;
import kr.hojun.policymatch.card.CardTarget;
import kr.hojun.policymatch.card.EvidenceLimit;
import kr.hojun.policymatch.card.PolicyCard;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.guide.ApplySiteStore;
import kr.hojun.policymatch.match.IncomeStatus;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.match.PolicyMatchService;
import kr.hojun.policymatch.region.SidoNames;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 추천 3개: 기존 매칭(캐시 포함) → 목적으로 거르기(없으면 채용 공고 빼기) → 신청 대상으로 거르기(카드) → 순서 규칙 → 중복 제외 → 경로 판정.
 * AI 는 부르지 않는다. 배치가 저장해 둔 값만 읽는다.
 *
 * 배경: docs/decisions.md D-039 · D-046 · D-054 · D-095
 */
@Service
public class RecommendationService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 공공기관 채용 탭의 칩 앞부분(application.yml 의 category.tabs) */
    private static final String RECRUIT = "recruit.";

    private final PolicyMatchService matching;
    private final RecommendationStore store;
    private final ApplySiteStore sites;
    private final CategoryCatalog catalog;
    private final CardStore cards;
    private final CardGate gate;
    private final SidoNames sido;

    RecommendationService(PolicyMatchService matching, RecommendationStore store, ApplySiteStore sites,
                          CategoryCatalog catalog, CardStore cards, CardGate gate, SidoNames sido) {
        this.matching = matching;
        this.store = store;
        this.sites = sites;
        this.catalog = catalog;
        this.cards = cards;
        this.gate = gate;
        this.sido = sido;
    }

    /**
     * @param purpose 목적 = 열린 탭 코드(housing · welfare …). null 이면 모든 분야. 이때 채용 공고는 빼고,
     *                그래서 후보가 0건이면 넣은 결과를 준다(D-095)
     */
    public RecommendationResponse recommend(MatchRequest request, String purpose) {
        if (purpose != null && catalog.openTabs().stream().noneMatch(t -> t.code().equals(purpose))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "존재하지 않는 목적입니다: " + purpose + ". 목록은 GET /api/v1/categories 의 탭 코드");
        }
        List<MatchedPolicy> eligible = eligible(request);
        if (purpose != null) {
            return recommend(request, eligible.stream()
                    .filter(p -> p.categories().stream().anyMatch(c -> c.startsWith(purpose + "."))).toList());
        }
        RecommendationResponse response = recommend(request, eligible.stream().filter(p -> !recruitOnly(p)).toList());
        return response.candidates() > 0 ? response : recommend(request, eligible);
    }

    /** 분야가 모두 채용인 정책(= 채용 공고). 분야가 없는 정책은 채용으로 보지 않는다. */
    private static boolean recruitOnly(MatchedPolicy p) {
        return !p.categories().isEmpty() && p.categories().stream().allMatch(c -> c.startsWith(RECRUIT));
    }

    private RecommendationResponse recommend(MatchRequest request, List<MatchedPolicy> matched) {
        LocalDate today = today();
        List<Relation> relations = store.relations();
        if (!gate.open()) {
            List<Candidate> candidates = store.candidates(matched);
            List<Candidate> picked = RecommendationOrder.pick(RecommendationOrder.sort(candidates, today), relations);
            return new RecommendationResponse(candidates.size(), items(picked, candidates, relations, today, null), null);
        }
        // 카드로 신청 대상을 본다: 특정 대상 전용은 빼고, 흔한 대상이 이 사람과 다르면 뒤로
        Map<Long, PolicyCard> cards = this.cards.cards(matched.stream().map(MatchedPolicy::id).toList());
        Map<Long, Fit> fits = fits(matched, cards, Set.of(), Fit.ofJob(request.job()), "", request);
        List<Candidate> candidates = store.candidates(matched.stream().filter(p -> !fits.get(p.id()).excluded()).toList());
        List<Candidate> sorted = candidates.stream()
                .sorted(Comparator.comparing((Candidate c) -> fits.get(c.policy().id()).mismatch())
                        .thenComparing(RecommendationOrder.comparator(today))).toList();
        return new RecommendationResponse(candidates.size(),
                items(RecommendationOrder.pick(sorted, relations), candidates, relations, today, cards),
                Excluded.of(excluded(matched, fits)));
    }

    /** 정책마다 신청 대상이 이 사람과 맞는지. */
    Map<Long, Fit> fits(List<MatchedPolicy> policies, Map<Long, PolicyCard> cards, Set<CardTarget> mentioned,
                        Set<CardTarget> situation, String sentence, MatchRequest request) {
        Map<Long, Fit> out = new HashMap<>();
        for (MatchedPolicy p : policies) {
            PolicyCard card = cards.get(p.id());
            Integer minAge = EvidenceLimit.minAge(card);
            if (minAge != null && request.age() != null && request.age() < minAge) {
                out.put(p.id(), new Fit(Fit.Level.EXCLUDED, "만 " + minAge + "세 이상"));
                continue;
            }
            String residence = residence(p, card);
            if (residence != null && request.sido() != null && !residence.equals(request.sido())) {
                out.put(p.id(), new Fit(Fit.Level.EXCLUDED, sido.displayName(residence).orElse("다른 지역") + " 거주자"));
                continue;
            }
            out.put(p.id(), Fit.of(card, mentioned, situation, sentence));
        }
        return out;
    }

    /** 이 시도에 살아야만 신청할 수 있으면 그 시도 코드. K-Startup 은 지역 칸이 사업 지역이라 근거 문장에서 읽는다. */
    private String residence(MatchedPolicy p, PolicyCard card) {
        if (card == null || card.residence() != null || !"kstartup".equals(p.source())) {
            return card == null ? null : card.residence();
        }
        return EvidenceLimit.livesIn(card).map(sido::codesOf).filter(codes -> codes.size() == 1)
                .map(codes -> codes.iterator().next()).orElse(null);
    }

    static List<Excluded.Item> excluded(List<MatchedPolicy> policies, Map<Long, Fit> fits) {
        return policies.stream().filter(p -> fits.get(p.id()).excluded())
                .map(p -> new Excluded.Item(p.id(), p.title(), fits.get(p.id()).reason())).toList();
    }

    /** 자격이 맞는 정책(매칭 · 캐시 포함). 소득 미충족은 추천에서 뺀다. */
    List<MatchedPolicy> eligible(MatchRequest request) {
        return matching.match(request).policies().stream()
                .filter(p -> p.incomeStatus() != IncomeStatus.NOT_MET)
                .toList();
    }

    /** 고른 후보 → 응답 항목(순위 · 경로 · 관계). 관계는 candidates 안에서만 알린다. cards 가 null 이면 카드 없이(기존 방식). */
    List<RecommendationResponse.Item> items(List<Candidate> picked, List<Candidate> candidates, List<Relation> relations,
                                            LocalDate today, Map<Long, PolicyCard> cards) {
        Map<Long, String> titles = candidates.stream()
                .collect(Collectors.toMap(c -> c.policy().id(), c -> c.policy().title(), (a, b) -> a));
        List<RecommendationResponse.Item> items = new ArrayList<>();
        for (Candidate c : picked) {
            items.add(item(items.size() + 1, c, today, related(c.policy().id(), relations, titles),
                    cards == null ? null : CardView.of(cards.get(c.policy().id()))));
        }
        return items;
    }

    static LocalDate today() {
        return LocalDate.now(SEOUL);
    }

    private RecommendationResponse.Item item(int rank, Candidate c, LocalDate today,
                                             List<RecommendationResponse.Related> related, CardView card) {
        MatchedPolicy p = c.policy();
        Function<Long, String> method = store::applyMethod;
        return new RecommendationResponse.Item(rank, p.id(), p.title(), p.source(), c.org(),
                c.certain(), c.checks().stream().map(Enum::name).toList(),
                p.applyStartDate(), p.applyEndDate(), RecommendationOrder.soon(p.applyEndDate(), today),
                c.annualKrw(), ApplyRoute.of(c, sites::resolve, method), related, card);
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
