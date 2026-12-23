package kr.hojun.policymatch.recommend;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import kr.hojun.policymatch.card.CardKind;
import kr.hojun.policymatch.card.CardPrompts;
import kr.hojun.policymatch.card.CardStore;
import kr.hojun.policymatch.card.CardTarget;
import kr.hojun.policymatch.card.PolicyCard;
import kr.hojun.policymatch.card.Situation;
import kr.hojun.policymatch.card.WantRule;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.job.JobStatus;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.need.NeedStore;
import kr.hojun.policymatch.need.NeedTag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 문장으로 찾기(카드 방식). 문장 → 원하는 것 · 상황 → 후보 → 점수 → 최대 3개.
 *
 *  ① AI: 문장 → 원하는 것(필수) · 상황(가산점). 매칭 SQL 과 동시에 부른다
 *  ② 서버: 자격이 맞는 정책 가운데
 *      - 신청 대상이 다르면 뺀다({@link Fit}). 특정 대상이 문장에 적혀 있는지는 AI 가 아니라 서버 낱말 규칙으로 본다
 *      - 카드의 '주는 것'이 원하는 것과 맞지 않으면 뺀다({@link WantRule} 의 표)
 *      - 남은 것을 관련도 순으로 세워 앞 {@code pool} 건의 카드를 AI 에 보낸다
 *  ③ AI: 후보마다 0~3점. 3점(필요를 직접 해결)만 추천한다. 없으면 빈 결과
 *  ④ 서버: 점수 → 대상 · 상황이 맞는 정책 먼저 → 대상이 다른 정책은 뒤로 → 추천 순서 규칙(동점일 때만)
 *
 * 대체: ①이 실패하면 낱말 규칙으로 읽고, ③이 실패하면 ②의 앞 3개를 쓴다(mode = TAGS). 대체 때도 ②의 두 규칙은 그대로 적용한다.
 *
 * 배경: docs/decisions.md D-046 · D-052 · D-054 · D-065
 */
@Component
class CardSentenceSearch {

    private static final Logger log = LoggerFactory.getLogger(CardSentenceSearch.class);
    static final int RECOMMEND_SCORE = 3;
    /** 3점이 없을 때 '가까운 정책'으로 보이는 점수 */
    private static final int NEAR_SCORE = 2;
    private static final int NEAR_OUTPUT_TOKENS = 384;
    private static final String LIST_HEAD = "\n\n[후보 — id | 제목 | 주는 것 | 금액 · 기간 | 대상 | 요약]\n";
    private static final int PICK_OUTPUT_TOKENS = 768;

    private final RecommendationService recommendations;
    private final RecommendationStore store;
    private final NeedStore needs;
    private final CardStore cardStore;
    private final CardPrompts prompts;
    private final int pool;

    CardSentenceSearch(RecommendationService recommendations, RecommendationStore store, NeedStore needs, CardStore cardStore,
                       CardPrompts prompts, @Value("${sentence.card-pool:120}") int pool) {
        this.recommendations = recommendations;
        this.store = store;
        this.needs = needs;
        this.cardStore = cardStore;
        this.prompts = prompts;
        this.pool = pool;
    }

    /** @param sentence 개인정보를 가린 문장 */
    Result search(MatchRequest request, String sentence, SentenceAi.Route route, SentenceAi.Call ai) {
        // ① 문장 → 원하는 것 · 상황 (매칭 SQL 과 동시에)
        Future<GeminiResult> parsing = route == SentenceAi.Route.AI
                ? ai.parse(prompts.parse(), "[문장]\n" + sentence, prompts.parseSchema()) : null;
        List<MatchedPolicy> eligible = recommendations.eligible(request);
        JsonNode parsed = ai.await(parsing);
        Query q = parsed != null ? Query.ofAi(parsed, sentence, request.job()) : Query.ofKeywords(sentence, request.job());

        // ② 자격 → 대상 · 원하는 것으로 거르기 → 관련도 순
        LocalDate today = RecommendationService.today();
        List<Long> ids = eligible.stream().map(MatchedPolicy::id).toList();
        Map<Long, PolicyCard> cards = cardStore.cards(ids);
        Map<Long, NeedStore.Tagged> tagged = needs.tagged(ids, q.wants());
        Set<Long> jobSeek = q.jobSeeking() ? needs.tagged(ids, Set.of(NeedTag.JOB_SEEK)).keySet() : Set.of();
        Map<Long, Fit> fits = recommendations.fits(eligible, cards, q.mentioned(), q.common(), sentence, request);
        List<String> words = SentenceSearchService.words(sentence);
        Map<Long, Integer> relevance = new HashMap<>();
        for (MatchedPolicy p : eligible) {
            int r = relevance(p, cards.get(p.id()), tagged.get(p.id()), fits.get(p.id()), q, words);
            if (r > 0) {
                relevance.put(p.id(), r);
            }
        }
        List<MatchedPolicy> related = eligible.stream().filter(p -> relevance.containsKey(p.id())).toList();
        Excluded excluded = Excluded.of(RecommendationService.excluded(related, fits));
        List<Candidate> candidates = store.candidates(related.stream().filter(p -> !fits.get(p.id()).excluded()).toList());
        List<Relation> relations = store.relations();
        Comparator<Candidate> byRule = Comparator
                .comparing((Candidate c) -> fits.get(c.policy().id()).mismatch())
                .thenComparing(c -> -bonus(c, fits, jobSeek))
                .thenComparing(RecommendationOrder.comparator(today));
        List<Candidate> ranked = candidates.stream()
                .sorted(Comparator.comparing((Candidate c) -> fits.get(c.policy().id()).mismatch())
                        .thenComparing(c -> -relevance.get(c.policy().id()) - bonus(c, fits, jobSeek))
                        .thenComparing(RecommendationOrder.comparator(today)))
                .toList();
        if (q.wants().isEmpty()) {
            ranked = mixed(ranked, cards);
        }
        List<Candidate> sent = ranked.subList(0, Math.min(pool, ranked.size()));

        // ③ 후보 → 점수
        String mode = "TAGS";
        List<Scored> scored = null;
        Map<Long, String> lines = new LinkedHashMap<>();
        if (route == SentenceAi.Route.AI && !sent.isEmpty() && ai.remaining() >= SentenceSearchService.MIN_PICK_MS) {
            Map<Long, String> employment = store.employment(idsOf(sent));
            sent.forEach(c -> lines.put(c.policy().id(), c.policy().id() + " | " + oneLine(c.policy().title()) + " | "
                    + CardView.line(cards.get(c.policy().id()), employment.get(c.policy().id()),
                            q.known() && fits.get(c.policy().id()).mismatch()) + " | " + summary(c, cards, tagged)));
            String list = String.join("\n", lines.values());
            JsonNode picked = ai.await(ai.pick(prompts.pick(), "[문장]\n" + sentence
                    + LIST_HEAD + list, prompts.pickSchema(), PICK_OUTPUT_TOKENS));
            if (picked != null) {
                scored = scored(picked, sent);
                mode = "AI";
            }
        } else if (parsed != null && sent.isEmpty()) {
            mode = "AI";   // AI 가 문장을 읽었고 맞는 후보가 없음 → 못 찾았어요
        }

        // ④ 3점만, 점수 → 대상 · 상황 → 추천 순서 규칙. 3점이 없으면 가까운 정책
        List<Candidate> top;
        boolean near = false;
        Map<Long, String> reasons = new HashMap<>();
        if (scored != null) {
            scored.stream().filter(s -> s.score() >= RECOMMEND_SCORE)
                    .forEach(s -> reasons.put(s.candidate().policy().id(), s.reason()));
            top = RecommendationOrder.pick(scored.stream().filter(s -> s.score() >= RECOMMEND_SCORE)
                    .map(Scored::candidate).sorted(byRule).toList(), relations);
            if (top.isEmpty() && !q.wants().isEmpty()) {
                List<Candidate> helpful = scored.stream().filter(s -> s.score() == NEAR_SCORE).map(Scored::candidate).toList();
                top = RecommendationOrder.pick(RecommendationOrder.sort(near(helpful, fits), today), relations);
                if (!top.isEmpty()) {
                    reasons.putAll(nearReasons(sentence, top, lines, ai));
                } else {
                    top = RecommendationOrder.pick(near(ranked, fits).stream()
                            .filter(c -> tagged.containsKey(c.policy().id()) && gives(cards.get(c.policy().id()), q)).toList(), relations);
                }
                near = !top.isEmpty();
            }
        } else {
            top = RecommendationOrder.pick(ranked, relations);
        }
        List<SentenceResponse.Pick> out = recommendations.items(top, candidates, relations, today, cards).stream()
                .map(i -> new SentenceResponse.Pick(i, reasons.get(i.policyId()))).toList();
        log.info("문장으로 찾기(카드) — 경로 {} · 원하는 것 {}({}) · 후보 {} · 대상으로 뺌 {} · 보냄 {} · 결과 {} · 방식 {} · {}ms · 토큰 입력 {} · 출력 {}",
                route, q.wants().size(), q.source(), candidates.size(), excluded.count(), sent.size(), out.size(), mode,
                ai.elapsed(), ai.promptTokens(), ai.outputTokens());
        SentenceResponse response = new SentenceResponse(mode, route.name(), q.source(),
                q.wants().stream().map(t -> new SentenceResponse.Tag(t.name(), t.label())).toList(),
                candidates.size(), out, near, excluded);
        return new Result(response, new Trace(ids, excludedIds(related, fits), idsOf(candidates), idsOf(sent),
                scored == null ? Map.of() : scores(scored), q.common().stream().map(Enum::name).toList(),
                q.mentioned().stream().map(Enum::name).toList()));
    }

    /**
     * 가까운 정책의 이유. 점수 프롬프트에 함께 묻지 않고 따로 묻는다(3점 고르기가 흔들리지 않게).
     * 남은 시간이 모자라거나 실패하면 이유 없이 보인다.
     */
    private Map<Long, String> nearReasons(String sentence, List<Candidate> top, Map<Long, String> lines, SentenceAi.Call ai) {
        Map<Long, String> out = new HashMap<>();
        if (ai.remaining() < SentenceSearchService.MIN_PICK_MS) {
            return out;
        }
        JsonNode node = ai.await(ai.pick(prompts.near(), "[문장]\n" + sentence + LIST_HEAD
                + top.stream().map(c -> lines.get(c.policy().id())).collect(Collectors.joining("\n")), prompts.nearSchema(), NEAR_OUTPUT_TOKENS));
        JsonNode arr = node == null ? null : node.get("reasons");
        if (arr != null && arr.isArray()) {
            List<Long> ids = idsOf(top);
            for (JsonNode n : arr) {
                JsonNode id = n.get("id");
                JsonNode reason = n.get("reason");
                if (id != null && id.isNumber() && ids.contains(id.longValue()) && reason != null && reason.isString()
                        && !reason.stringValue().isBlank()) {
                    out.put(id.longValue(), SentenceSearchService.cutReason(oneLine(reason.stringValue())));
                }
            }
        }
        return out;
    }

    /** 가까운 정책으로 보여도 되는 후보: 신청 대상이 이 사람과 다르다고 확인된 정책은 뺀다. */
    private static List<Candidate> near(List<Candidate> candidates, Map<Long, Fit> fits) {
        return candidates.stream().filter(c -> !fits.get(c.policy().id()).mismatch() && !fits.get(c.policy().id()).excluded()).toList();
    }

    /** 이 문장과 관련이 있는가. 0 이면 후보가 아니다. 원하는 것이 있으면 카드의 '주는 것'이 표와 맞아야 한다(필수). */
    private static int relevance(MatchedPolicy p, PolicyCard card, NeedStore.Tagged tag, Fit fit, Query q, List<String> words) {
        if (card != null && !WantRule.fits(q.wants(), card.kinds(), q.asksCounsel())) {
            return 0;
        }
        int hits = tag == null ? 0 : tag.hits();
        boolean primary = card != null && WantRule.primary(q.wants(), card.kinds());
        boolean mine = fit.match();    // 문장에 적힌 특정 대상 · 이 사람의 흔한 대상 전용 정책
        boolean near = !mine && card != null && q.namedIn(p.title() + " " + oneLine(card.targetText()));
        // 무엇을 원하는지 모르면 쓸 곳이 정해지지 않은 현금이 가장 널리 도움이 된다
        boolean cash = q.wants().isEmpty() && mine && card.kinds().contains(CardKind.CASH);
        int overlap = Math.min(3, SentenceSearchService.overlap(words, p.title() + " "
                + (card == null ? "" : oneLine(card.summary()) + " " + oneLine(card.targetText()))));
        if (hits == 0 && !primary && !mine && !near && overlap < 2) {
            return 0;
        }
        boolean special = mine && card.specialOnly();
        // 묶음 안에서도 이름 그대로인 정책이 먼저다. 예: 자립준비청년 > 청소년쉼터 퇴소 청소년
        boolean named = special && card.targetLabels().stream().anyMatch((p.title() + oneLine(card.targetText()))::contains);
        return (special ? 20 : 0) + (named ? 2 : 0) + 4 * hits + (primary ? 2 : 0) + 2 * overlap + (mine || near ? 2 : 0) + (cash ? 1 : 0) + 1;
    }

    /**
     * AI 가 도움이 된다고 보지 않은 후보를 가까운 정책으로 보일 때의 조건. 주는 것이 원하는 것과 맞고,
     * 문장이 원하지 않은 상담이 아니며, 대상 글에 문장에 없는 특정 대상(중독 · 질환 등)이 없어야 한다.
     */
    private static boolean gives(PolicyCard card, Query q) {
        return card != null && WantRule.fits(q.wants(), card.kinds(), q.asksCounsel())
                && (q.asksCounsel() || !card.kinds().contains(CardKind.COUNSEL))
                && CardTarget.mentioned(oneLine(card.targetText())).stream()
                        .noneMatch(t -> t.group() == CardTarget.Group.SPECIAL && !q.mentioned().contains(t));
    }

    /** 상황 가산점: 신청 대상이 이 사람과 같거나, 구직 중인 사람에게 취업 준비 정책. */
    private static int bonus(Candidate c, Map<Long, Fit> fits, Set<Long> jobSeek) {
        long id = c.policy().id();
        return (fits.get(id).match() ? 1 : 0) + (jobSeek.contains(id) ? 1 : 0);
    }

    /** 무엇을 원하는지 모르면 주는 것이 서로 다른 정책을 앞에 세운다(현금 · 주거 · 상담 …). 비슷한 수당만 3개가 되지 않게. */
    static List<Candidate> mixed(List<Candidate> ranked, Map<Long, PolicyCard> cards) {
        Set<Set<CardKind>> seen = new HashSet<>();
        List<Candidate> first = new ArrayList<>();
        List<Candidate> rest = new ArrayList<>();
        for (Candidate c : ranked) {
            PolicyCard card = cards.get(c.policy().id());
            (card != null && seen.add(card.kinds()) ? first : rest).add(c);
        }
        first.addAll(rest);
        return first;
    }

    private static String summary(Candidate c, Map<Long, PolicyCard> cards, Map<Long, NeedStore.Tagged> tagged) {
        PolicyCard card = cards.get(c.policy().id());
        NeedStore.Tagged t = tagged.get(c.policy().id());
        return oneLine(card != null ? card.summary() : t != null ? t.summary() : "");
    }

    /** ③ 응답 → 보낸 후보 안의 id 만(겹침 제거). 이유는 한 줄 · 길이 제한. */
    static List<Scored> scored(JsonNode picked, List<Candidate> sent) {
        Map<Long, Candidate> byId = new HashMap<>();
        sent.forEach(c -> byId.put(c.policy().id(), c));
        List<Scored> out = new ArrayList<>();
        JsonNode arr = picked.get("scores");
        if (arr == null || !arr.isArray()) {
            return out;
        }
        for (JsonNode n : arr) {
            JsonNode id = n.get("id");
            JsonNode score = n.get("score");
            if (id == null || !id.isNumber() || score == null || !score.isNumber()) {
                continue;
            }
            Candidate c = byId.remove(id.longValue());
            if (c == null) {
                continue;
            }
            JsonNode reason = n.get("reason");
            String text = reason != null && reason.isString() ? oneLine(reason.stringValue()) : "";
            out.add(new Scored(c, Math.min(RECOMMEND_SCORE, score.intValue()), SentenceSearchService.cutReason(text)));
        }
        return out;
    }

    private static String oneLine(String s) {
        return SentenceSearchService.oneLine(s);
    }

    private static List<Long> idsOf(List<Candidate> candidates) {
        return candidates.stream().map(c -> c.policy().id()).toList();
    }

    private static List<Long> excludedIds(List<MatchedPolicy> related, Map<Long, Fit> fits) {
        return related.stream().map(MatchedPolicy::id).filter(id -> fits.get(id).excluded()).toList();
    }

    private static Map<Long, Integer> scores(List<Scored> scored) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        scored.forEach(s -> out.put(s.candidate().policy().id(), s.score()));
        return out;
    }

    record Scored(Candidate candidate, int score, String reason) {
    }

    /** @param trace 단계별로 남은 정책(관리 API 의 정확도 측정에만 쓴다) */
    record Result(SentenceResponse response, Trace trace) {
    }

    /** 단계별 정책 id: 자격 → (대상으로 뺌) → 후보 → AI 에 보냄 → 점수. */
    record Trace(List<Long> eligible, List<Long> excluded, List<Long> candidates, List<Long> sent,
                 Map<Long, Integer> scores, List<String> situations, List<String> mentioned) {
    }

    /**
     * 문장에서 읽은 것.
     *
     * @param common    이 사람의 흔한 대상(문장의 상황 + 고른 취업 상태)
     * @param mentioned 문장에 적힌 대상(서버 낱말 규칙)
     */
    record Query(Set<NeedTag> wants, Set<CardTarget> common, Set<CardTarget> mentioned, boolean jobSeeking,
                 boolean asksCounsel, String source) {

        /**
         * 정책의 제목 · 대상 글에 이 사람의 처지가 적혀 있는가. 카드의 대상이 '누구나'여도 알아본다. 예: "만 40세 미만 귀농 희망 청년".
         * 직장인 · 학생은 너무 많은 정책에 적혀 있어 뺀다.
         */
        boolean namedIn(String text) {
            Set<CardTarget> mine = EnumSet.noneOf(CardTarget.class);
            mine.addAll(common);
            mine.addAll(mentioned);
            mine.removeAll(Set.of(CardTarget.WORKER, CardTarget.STUDENT));
            return !mine.isEmpty() && CardTarget.mentioned(text).stream().anyMatch(mine::contains);
        }

        /** 이 사람의 처지를 하나라도 아는가. 모르면 대상이 다르다고 말할 수 없다. */
        boolean known() {
            return !common.isEmpty() || jobSeeking;
        }

        static Query ofAi(JsonNode parsed, String sentence, String job) {
            Set<NeedTag> wants = EnumSet.noneOf(NeedTag.class);
            Set<Situation> situations = EnumSet.noneOf(Situation.class);
            names(parsed, "wants").forEach(n -> NeedTag.of(n).ifPresent(wants::add));
            names(parsed, "situations").forEach(n -> Situation.of(n).ifPresent(situations::add));
            Set<CardTarget> common = Fit.ofJob(job);
            situations.forEach(s -> s.target().ifPresent(common::add));
            return new Query(wants, unemployed(common, job), CardTarget.mentioned(sentence),
                    situations.contains(Situation.JOB_SEEKING), WantRule.asksCounsel(sentence), "AI");
        }

        static Query ofKeywords(String sentence, String job) {
            Set<CardTarget> mentioned = CardTarget.mentioned(sentence);
            Set<CardTarget> common = Fit.ofJob(job);
            mentioned.stream().filter(t -> t.group() == CardTarget.Group.COMMON).forEach(common::add);
            return new Query(NeedTag.fromKeywords(sentence), unemployed(common, job), mentioned, false,
                    WantRule.asksCounsel(sentence), "KEYWORD");
        }

        /** 미취업이라고 골랐으면 문장의 "회사 그만두고"를 재직자로 읽지 않는다. */
        private static Set<CardTarget> unemployed(Set<CardTarget> common, String job) {
            if (JobStatus.UNEMPLOYED.code().equals(job)) {
                common.remove(CardTarget.WORKER);
            }
            return common;
        }

        private static List<String> names(JsonNode node, String field) {
            List<String> out = new ArrayList<>();
            JsonNode arr = node.get(field);
            if (arr != null && arr.isArray()) {
                arr.forEach(n -> {
                    if (n.isString()) {
                        out.add(n.stringValue());
                    }
                });
            }
            return out;
        }
    }
}
