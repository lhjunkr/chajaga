package kr.hojun.policymatch.recommend;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import kr.hojun.policymatch.guide.GeminiException;
import kr.hojun.policymatch.guide.GeminiRequest;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideModel;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.match.PolicyMatchService;
import kr.hojun.policymatch.need.NeedPrompts;
import kr.hojun.policymatch.need.NeedStore;
import kr.hojun.policymatch.need.NeedTag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 문장으로 찾기: 하고 싶은 일을 적은 문장 → 자격이 맞는 정책 중 최대 3개 + 고른 이유.
 *
 *  ① AI: 문장 → 필요 태그(닫힌 목록). 매칭 SQL 과 동시에 부른다
 *  ② SQL: 자격(기존 매칭 · 소득 미충족 제외) ∩ 태그 → 후보. 맞은 태그 수 → 추천 순서 규칙으로 앞 POOL 개만 AI 에 보낸다
 *  ③ AI: 문장 + 후보(id · 제목 · 한 줄 요약) → 최대 3개 + 이유. 없으면 빈 배열. id 는 보낸 후보 안의 것만 받는다
 *  ④ 고른 정책을 추천 순서 규칙(확실성 → 경로 → 마감 …)으로 다시 세운다
 *
 * 대체: ①이 실패하면 낱말 규칙(NeedTag.fromKeywords)으로 태그를 뽑고, ③이 실패하면 ②의 앞 3개를 쓴다(mode = TAGS).
 * 전체 시간 한도(기본 3초)는 요청을 받은 때부터 잰다. 민감한 낱말 · 하루 한도 초과 · 키 없음이면 처음부터 AI 를 부르지 않는다.
 *
 * 문장은 어디에도 저장하지 않는다: DB 에 쓰지 않고, 로그 · 예외 메시지에 넣지 않는다(로그는 방식 · 시간 · 건수만).
 * AI 에는 DB 접근 권한이 없다. 서버가 고른 후보의 제목 · 요약만 글로 보낸다.
 *
 * 배경: docs/decisions.md D-046 · D-052
 */
@Service
public class SentenceSearchService {

    private static final Logger log = LoggerFactory.getLogger(SentenceSearchService.class);
    static final int MIN_LENGTH = 2;
    static final int MAX_REASON = 60;
    /** ③을 부를 만큼 시간이 남았는가. 이보다 적게 남으면 바로 태그 결과를 쓴다. */
    static final long MIN_PICK_MS = 500;

    private final RecommendationService recommendations;
    private final RecommendationStore store;
    private final PolicyMatchService matching;
    private final NeedStore needs;
    private final GuideModel model;
    private final ObjectMapper mapper;
    private final SentenceQuota quota;
    private final NeedPrompts prompts = new NeedPrompts();
    private final String modelName;
    private final long timeoutMs;
    private final int pool;
    private final ThreadPoolExecutor executor;

    SentenceSearchService(RecommendationService recommendations, RecommendationStore store, PolicyMatchService matching,
                          NeedStore needs, GuideModel model, ObjectMapper mapper, SentenceQuota quota,
                          @Value("${sentence.model:gemini-3.5-flash-lite}") String modelName,
                          @Value("${sentence.timeout-ms:3000}") long timeoutMs,
                          @Value("${sentence.pool:30}") int pool,
                          @Value("${sentence.threads:8}") int threads) {
        this.recommendations = recommendations;
        this.store = store;
        this.matching = matching;
        this.needs = needs;
        this.model = model;
        this.mapper = mapper;
        this.quota = quota;
        this.modelName = modelName;
        this.timeoutMs = timeoutMs;
        this.pool = pool;
        // 대기열을 짧게 둔다. 몰리면 기다리게 하지 않고 바로 태그 결과로 답한다(RejectedExecutionException → 대체)
        this.executor = new ThreadPoolExecutor(threads, threads, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(threads * 2),
                r -> {
                    Thread t = new Thread(r, "sentence-ai");
                    t.setDaemon(true);
                    return t;
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    public SentenceResponse search(MatchRequest request, String rawSentence) {
        long started = System.nanoTime();
        matching.validateConditions(request);
        String sentence = rawSentence == null ? "" : rawSentence.replaceAll("\\s+", " ").strip();
        if (sentence.length() < MIN_LENGTH || sentence.length() > SentencePrivacy.MAX_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "문장은 " + MIN_LENGTH + "~" + SentencePrivacy.MAX_LENGTH + "자로 적어 주세요.");
        }
        String masked = SentencePrivacy.mask(sentence);
        Route route = route(masked);

        // ① 문장 → 태그 (매칭 SQL 과 동시에)
        Future<GeminiResult> parsing = route == Route.AI
                ? submit(new GeminiRequest(modelName, prompts.parse(), "[문장]\n" + masked, prompts.parseSchema(), null, 256),
                        timeoutMs)
                : null;
        List<MatchedPolicy> eligible = recommendations.eligible(request);
        Set<NeedTag> tags = null;
        String tagSource = "KEYWORD";
        long[] tokens = new long[2];   // 입력 · 출력(생각 포함) 토큰 — 비용 확인용
        if (parsing != null) {
            JsonNode parsed = await(parsing, remaining(started), tokens);
            if (parsed != null) {
                tags = tagsOf(parsed);
                tagSource = "AI";
            }
        }
        if (tags == null) {
            tags = NeedTag.fromKeywords(masked);
        }

        // ② 자격 ∩ 태그
        LocalDate today = RecommendationService.today();
        Map<Long, NeedStore.Tagged> tagged = needs.tagged(eligible.stream().map(MatchedPolicy::id).toList(), tags);
        List<Candidate> candidates = store.candidates(eligible.stream().filter(p -> tagged.containsKey(p.id())).toList());
        List<Relation> relations = store.relations();
        List<String> words = words(masked);
        Map<Long, Integer> overlap = new HashMap<>();
        candidates.forEach(c -> overlap.put(c.policy().id(),
                overlap(words, c.policy().title() + " " + tagged.get(c.policy().id()).summary())));
        List<Candidate> ranked = candidates.stream()
                .sorted(Comparator.comparing((Candidate c) -> -tagged.get(c.policy().id()).hits())
                        .thenComparing(c -> -overlap.get(c.policy().id()))
                        .thenComparing(RecommendationOrder.comparator(today)))
                .toList();
        List<Candidate> sent = ranked.subList(0, Math.min(pool, ranked.size()));

        // ③ 후보 → 최대 3개 + 이유
        String mode = "TAGS";
        Map<Long, String> reasons = new LinkedHashMap<>();
        List<Candidate> chosen = null;
        if (route == Route.AI && !sent.isEmpty() && remaining(started) >= MIN_PICK_MS) {
            String list = sent.stream().map(c -> c.policy().id() + " | " + oneLine(c.policy().title()) + " | "
                    + oneLine(tagged.get(c.policy().id()).summary())).collect(Collectors.joining("\n"));
            GeminiRequest pick = new GeminiRequest(modelName, prompts.pick(),
                    "[문장]\n" + masked + "\n\n[후보 — id | 제목 | 요약]\n" + list, prompts.pickSchema(), null, 512);
            JsonNode picked = await(submit(pick, remaining(started)), remaining(started), tokens);
            if (picked != null) {
                chosen = chosen(picked, sent, reasons);
                mode = "AI";
            }
        } else if (route == Route.AI && "AI".equals(tagSource) && sent.isEmpty()) {
            mode = "AI";   // AI 가 문장을 읽었고 맞는 후보가 없음 → 못 찾았어요
        }
        List<Candidate> top;
        if (chosen != null) {
            top = RecommendationOrder.pick(RecommendationOrder.sort(chosen, today), relations);
        } else {
            // 태그 결과로 대체: 관련도 순서(맞은 태그 수 → 문장 낱말 일치 → 추천 순서)로 3개를 먼저 고른다
            reasons.clear();
            top = RecommendationOrder.pick(ranked, relations);
        }
        // ④ 고른 3개를 추천 순서 규칙으로 다시 세운다
        top = RecommendationOrder.sort(top, today);
        List<RecommendationResponse.Item> items = recommendations.items(top, candidates, relations, today);
        List<SentenceResponse.Pick> out = items.stream()
                .map(i -> new SentenceResponse.Pick(i, reasons.get(i.policyId()))).toList();
        long ms = (System.nanoTime() - started) / 1_000_000;
        log.info("문장으로 찾기 — 경로 {} · 태그 {}({}) · 후보 {} · 보냄 {} · 결과 {} · 방식 {} · {}ms · 토큰 입력 {} · 출력 {}",
                route, tags.size(), tagSource, candidates.size(), sent.size(), out.size(), mode, ms, tokens[0], tokens[1]);
        return new SentenceResponse(mode, route.name(), tagSource,
                tags.stream().map(t -> new SentenceResponse.Tag(t.name(), t.label())).toList(), candidates.size(), out);
    }

    /** AI 로 보낼지 먼저 정한다. 민감한 낱말 · 키 없음 · 하루 한도 초과면 낱말 규칙만 쓴다. */
    private Route route(String masked) {
        if (SentencePrivacy.sensitive(masked)) {
            return Route.SENSITIVE;
        }
        if (!model.enabled()) {
            return Route.DISABLED;
        }
        if (!quota.tryAcquire()) {
            return Route.QUOTA;
        }
        return Route.AI;
    }

    private Future<GeminiResult> submit(GeminiRequest request, long budgetMs) {
        Callable<GeminiResult> call = () -> model.generate(request, Duration.ofMillis(Math.max(1, budgetMs)));
        try {
            return executor.submit(call);
        } catch (RejectedExecutionException e) {
            log.warn("문장으로 찾기 — AI 호출 대기열이 가득 참, 태그 결과로 대체");
            return null;
        }
    }

    /** 시간 안에 온 정상 JSON 이면 그 노드, 아니면 null(대체). 실패 내용은 상태 코드만 남긴다(응답 글 · 문장은 남기지 않음). */
    private JsonNode await(Future<GeminiResult> future, long budgetMs, long[] tokens) {
        if (future == null) {
            return null;
        }
        try {
            GeminiResult r = future.get(Math.max(1, budgetMs), TimeUnit.MILLISECONDS);
            tokens[0] += r.promptTokens();
            tokens[1] += r.billedOutputTokens();
            if (!r.stopped()) {
                log.warn("문장으로 찾기 — AI 응답 종료 {}", r.finishReason());
                return null;
            }
            return mapper.readTree(r.text());
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("문장으로 찾기 — AI 시간 초과, 태그 결과로 대체");
        } catch (ExecutionException e) {
            int status = e.getCause() instanceof GeminiException ge ? ge.status() : -1;
            log.warn("문장으로 찾기 — AI 실패(상태 {}), 태그 결과로 대체", status);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("문장으로 찾기 — AI 응답 형식 오류, 태그 결과로 대체");
        }
        return null;
    }

    private long remaining(long started) {
        return timeoutMs - (System.nanoTime() - started) / 1_000_000;
    }

    static Set<NeedTag> tagsOf(JsonNode parsed) {
        Set<NeedTag> tags = EnumSet.noneOf(NeedTag.class);
        JsonNode arr = parsed.get("tags");
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                if (n.isString()) {
                    NeedTag.of(n.stringValue()).ifPresent(tags::add);
                }
            }
        }
        return tags;
    }

    /** ③ 응답 → 보낸 후보 안의 id 만(겹침 제거 · 3개까지). 이유는 한 줄 · 길이 제한. */
    static List<Candidate> chosen(JsonNode picked, List<Candidate> sent, Map<Long, String> reasons) {
        Map<Long, Candidate> byId = new HashMap<>();
        sent.forEach(c -> byId.put(c.policy().id(), c));
        List<Candidate> out = new ArrayList<>();
        JsonNode arr = picked.get("picks");
        if (arr == null || !arr.isArray()) {
            return out;
        }
        for (JsonNode n : arr) {
            JsonNode idNode = n.get("id");
            if (idNode == null || !idNode.isNumber()) {
                continue;
            }
            Candidate c = byId.get(idNode.longValue());
            if (c == null || reasons.containsKey(c.policy().id()) || out.size() == RecommendationOrder.SIZE) {
                continue;
            }
            JsonNode reason = n.get("reason");
            String text = reason != null && reason.isString() ? oneLine(reason.stringValue()) : "";
            reasons.put(c.policy().id(), text.length() > MAX_REASON ? text.substring(0, MAX_REASON) + "…" : text);
            out.add(c);
        }
        return out;
    }

    /** 낱말 일치용 말뭉치: 2글자 이상 덩어리의 앞 2글자(조사 · 어미를 떼는 대신). 흔한 말은 뺀다. */
    static List<String> words(String sentence) {
        List<String> out = new ArrayList<>();
        for (String token : sentence.split("[^\\p{L}\\p{N}]+")) {
            if (token.length() < 2) {
                continue;
            }
            String stem = token.substring(0, 2);
            if (!COMMON.contains(stem) && !out.contains(stem)) {
                out.add(stem);
            }
        }
        return out;
    }

    static int overlap(List<String> words, String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", "");
        return (int) words.stream().filter(t::contains).count();
    }

    private static final Set<String> COMMON = Set.of("싶어", "싶은", "받고", "받을", "있나", "있는", "있어", "없어", "없나", "요즘",
            "너무", "하고", "해서", "하는", "같은", "어떤", "무엇", "뭐가", "지금", "제가", "저는", "나는", "그냥", "좀더", "이번", "많이",
            "정말", "진짜", "어요", "해요", "돼요", "되는", "되나", "하나", "알려", "주세", "필요", "지원", "청년");

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("[\\s|]+", " ").strip();
    }

    enum Route { AI, SENSITIVE, DISABLED, QUOTA }
}
