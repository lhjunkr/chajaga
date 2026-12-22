package kr.hojun.policymatch.question;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import kr.hojun.policymatch.guide.GeminiException;
import kr.hojun.policymatch.guide.GeminiRequest;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideBusyException;
import kr.hojun.policymatch.guide.GuideModel;
import kr.hojun.policymatch.guide.GuideStore;
import kr.hojun.policymatch.question.QuestionCheck.Drafts;
import kr.hojun.policymatch.question.QuestionCheck.Rejected;
import kr.hojun.policymatch.region.SidoNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 자격 질문 배치. 구조는 정책 카드 배치(CardGenerator)와 같고, 정책마다 AI 를 두 번 부른다.
 *
 * 정책 1건: 원문을 문장으로 나눔 → 해시(같으면 건너뜀) → ① 질문 만들기 → 원문 확인(QuestionCheck) → ② 검사관(답을 모르는 채 다시 판단)
 *           → 어긋난 질문은 버리고, 질문이 없는 조건 문장은 '직접 확인하세요'로 → 저장
 *
 *  1. 관리 API 와 매일 자동 실행으로만 시작한다. 공개 원문만 보낸다. 사용자의 답은 서버에 오지 않는다.
 *  2. 버린 질문이나 빠진 자격 문장이 있으면 무엇이 문제였는지 알려 주고 한 번 더 만든다. 직접 확인할 문장이 적은 쪽을 쓴다.
 *  3. 매일 자동 실행은 이미 만든 정책의 원문이 바뀐 것만 본다(새 정책에 저절로 돈이 나가지 않는다).
 *
 * 배경: docs/decisions.md D-055
 */
@Service
public class QuestionGenerator {

    private static final Logger log = LoggerFactory.getLogger(QuestionGenerator.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_OUTPUT = 16384;

    /** 배치 대상. FREQUENT 자주 나오는 정책 순위대로 · KNOWN 이미 만든 정책 · ALL 전체. */
    public enum Scope {
        FREQUENT, KNOWN, ALL
    }

    private final GuideModel model;
    private final QuestionStore store;
    private final QuestionPrompts prompts;
    private final FrequentPolicies frequent;
    private final ObjectMapper mapper;
    private final SidoNames sido;
    private final String modelName;
    private final String thinking;
    private final int threads;
    private final int stopAfterFailures;
    private final BigDecimal priceInput;
    private final BigDecimal priceOutput;
    private final long[] backoffMs;
    private final AtomicBoolean running = new AtomicBoolean(false);

    QuestionGenerator(GuideModel model, QuestionStore store, QuestionPrompts prompts, FrequentPolicies frequent, ObjectMapper mapper,
                      SidoNames sido, @Value("${question.model}") String modelName, @Value("${question.thinking:}") String thinking,
                      @Value("${guide.batch.threads:6}") int threads,
                      @Value("${guide.batch.stop-after-failures:30}") int stopAfterFailures,
                      @Value("${question.price-input-per-mtok}") BigDecimal priceInput,
                      @Value("${question.price-output-per-mtok}") BigDecimal priceOutput,
                      @Value("${guide.batch.backoff-ms:5000,20000}") long[] backoffMs) {
        this.model = model;
        this.store = store;
        this.prompts = prompts;
        this.frequent = frequent;
        this.mapper = mapper;
        this.sido = sido;
        this.modelName = modelName;
        this.thinking = thinking == null || thinking.isBlank() ? null : thinking;
        this.threads = Math.max(1, threads);
        this.stopAfterFailures = Math.max(1, stopAfterFailures);
        this.priceInput = priceInput;
        this.priceOutput = priceOutput;
        this.backoffMs = backoffMs;
    }

    /** 백그라운드로 시작하고 실행 번호를 돌려준다. */
    public Started start(Scope scope, int limit, boolean force) {
        Run run = prepare(scope, limit, force);
        new Thread(() -> {
            try {
                execute(run);
            } finally {
                running.set(false);
            }
        }, "question-batch-" + run.id).start();
        return new Started(run.id, run.targets.size(), modelName, QuestionPrompts.VERSION);
    }

    /** 같은 일을 지금 스레드에서 끝까지(테스트 · 매일 자동 실행). */
    public Summary runNow(Scope scope, int limit, boolean force) {
        Run run = prepare(scope, limit, force);
        try {
            return execute(run);
        } finally {
            running.set(false);
        }
    }

    /** 이미 만든 정책 가운데 다시 만들어야 하는 수(원문 · 모델 · 판이 바뀌었거나 실패). */
    public int pending() {
        Map<Long, QuestionStore.Existing> existing = store.existing();
        return (int) store.known().stream().filter(p -> !upToDate(existing.get(p.id()), hash(QuestionInput.of(p)))).count();
    }

    private boolean upToDate(QuestionStore.Existing e, String hash) {
        return e != null && "READY".equals(e.status()) && hash.equals(e.sourceHash()) && modelName.equals(e.model())
                && QuestionPrompts.VERSION.equals(e.promptVersion());
    }

    private Run prepare(Scope scope, int limit, boolean force) {
        if (!model.enabled()) {
            throw new IllegalStateException("Gemini 키(GEMINI_API_KEY)가 없어 자격 질문을 만들 수 없습니다.");
        }
        if (!running.compareAndSet(false, true)) {
            throw new GuideBusyException("자격 질문 배치가 이미 실행 중입니다.");
        }
        try {
            List<QuestionPolicy> targets = switch (scope) {
                case FREQUENT -> store.frequent(frequent.ranked(), limit);
                case KNOWN -> store.known();
                case ALL -> store.all();
            };
            if (limit > 0 && targets.size() > limit) {
                targets = targets.subList(0, limit);
            }
            String note = "scope=" + scope + " · limit=" + limit + " · force=" + force;
            long id = store.startRun(modelName, QuestionPrompts.VERSION, targets.size(), note);
            log.info("자격 질문 배치 #{} 시작 — 대상 {}건 · 모델 {} · 판 {} · {}", id, targets.size(), modelName, QuestionPrompts.VERSION, note);
            return new Run(id, targets, store.existing(), force);
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
    }

    /** 테스트가 트랜잭션 안에서 돌릴 수 있게 바꿔 끼운다. */
    ExecutorService pool() {
        return Executors.newFixedThreadPool(threads);
    }

    private Summary execute(Run run) {
        ExecutorService pool = pool();
        for (QuestionPolicy p : run.targets) {
            pool.submit(() -> {
                try {
                    one(run, p);
                } catch (RuntimeException e) {
                    run.failed.incrementAndGet();
                    log.warn("자격 질문 정책 {} 처리 실패: {}", p.id(), e.toString());
                }
                if (run.done.incrementAndGet() % 50 == 0) {
                    store.updateRun(run.id, "RUNNING", run.counts(), cost(run.counts()), null);
                }
            });
        }
        pool.shutdown();
        try {
            while (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
                log.debug("자격 질문 배치 #{} 기다리는 중", run.id);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }
        GuideStore.Counts c = run.counts();
        BigDecimal cost = cost(c);
        String status = run.stopped.get() ? "STOPPED" : "DONE";
        store.updateRun(run.id, status, c, cost, run.stopped.get() ? "API 실패가 연달아 " + stopAfterFailures + "건 — 남은 정책을 부르지 않음" : null);
        log.info("자격 질문 배치 #{} {} — READY {} · 실패 {} · 건너뜀 {} · 토큰 입력 {} · 출력 {} · 약 ${}", run.id, status, c.ready(),
                c.failed(), c.skipped(), c.promptTokens(), c.outputTokens(), cost);
        return new Summary(run.id, status, c, cost);
    }

    private void one(Run run, QuestionPolicy p) {
        QuestionInput input = QuestionInput.of(p);
        String hash = hash(input);
        QuestionStore.Existing old = run.existing.get(p.id());
        if (!run.force && upToDate(old, hash)) {
            run.skipped.incrementAndGet();
            return;
        }
        if (run.stopped.get()) {
            return;
        }
        QuestionCheck check = new QuestionCheck(p, input, sido);
        Usage usage = new Usage();
        PolicyQuestions best = null;
        List<String> dropped = List.of();
        String fail = null;
        String feedback = "";
        for (int attempt = 1; attempt <= 2; attempt++) {
            Drafts drafts;
            try {
                drafts = check.read(ask(run, usage, prompts.make, input.text() + feedback, prompts.makeSchema));
                if (!drafts.kept().isEmpty()) {
                    drafts = check.verify(drafts, ask(run, usage, prompts.verify, QuestionPrompts.verifyInput(input, drafts.kept()),
                            prompts.verifySchema));
                }
            } catch (Unusable e) {
                fail = e.getMessage();
                if (run.stopped.get()) {
                    break;
                }
                continue;
            }
            PolicyQuestions q = check.finish(drafts);
            if (best == null || q.direct().size() < best.direct().size()) {
                best = q;
                dropped = drafts.rejected().stream().map(r -> r.reason() + ": " + r.draft().question()).toList();
            }
            feedback = feedback(drafts, q);
            if (feedback.isEmpty()) {
                break;
            }
        }
        if (best == null && old != null && "READY".equals(old.status()) && old.sourceHash().equals(hash)) {
            run.failed.incrementAndGet();
            log.warn("자격 질문 정책 {} 다시 만들기 실패({}) — 앞 질문을 남김", p.id(), fail);
            return;
        }
        store.save(p.id(), hash, fail, best, dropped, modelName, QuestionPrompts.VERSION, usage.prompt, usage.output, run.id);
        (best == null ? run.failed : run.ready).incrementAndGet();
    }

    /** 다시 만들 때 알려 줄 문제. 없으면 빈 글. */
    private static String feedback(Drafts drafts, PolicyQuestions q) {
        List<String> lines = new ArrayList<>();
        for (Rejected r : drafts.rejected()) {
            lines.add("- \"" + r.draft().question() + "\": " + switch (r.reason()) {
                case "QUOTE" -> "quote 가 원문 글자와 다르다";
                case "NUMBER", "LIMIT" -> "숫자나 이상 · 이하 · 초과 · 미만이 quote 와 다르다";
                case "CHOICES" -> "'아래 중 하나'라고 물으려면 anyOf 를 true 로 하고 항목마다 parts 를 하나씩 적는다. 항목이 한 줄에 있으면 질문에 항목을 모두 쓴다";
                case "VAGUE" -> "'요건을 충족하나요 · 지원할 수 있나요'로 뭉뚱그리지 말고 원문의 숫자와 조건을 질문에 쓴다. 조건이 둘이면 질문도 둘로 나눈다";
                case "NEGATIVE" -> "'없나요 · 않나요'로 묻지 말고 '있나요 · 했나요'로 묻고 good 을 맞춘다";
                case "WHOSE" -> "원문에 없는 '부부 합산 · 배우자 · 가족' 같은 말을 보탰다. 원문 그대로 묻는다";
                case "AGE" -> "적용 나이가 원문에 없거나, 나이에 다른 조건(단독세대주 등)이 함께 붙어 나이로 나눌 수 없다. 이때는 질문 하나에 함께 쓴다";
                case "TYPE" -> "types 에 없는 유형을 적었다";
                case "VERIFY_ANSWER" -> "good 이 원문과 반대이거나 원문만으로 정할 수 없다";
                case "VERIFY_MEANING" -> "원문과 뜻이 다르거나, 걸리는 유형 · 나이가 다르다";
                default -> "형식이 틀렸다";
            });
        }
        q.direct().stream().filter(d -> !"DROPPED".equals(d.reason()))
                .forEach(d -> lines.add("- 질문에서 빠졌거나 일부만 다룬 문장: \"" + d.sentence() + "\""));
        return lines.isEmpty() ? "" : "\n\n[앞서 만든 답의 문제 — 고쳐서 처음부터 다시 만든다. 조건이 아닌 문장이면 skip 에 둔다]\n" + String.join("\n", lines);
    }

    /** AI 호출 1건. 다시 해 볼 만한 실패(429 · 5xx · 연결)만 되풀이한다. */
    private JsonNode ask(Run run, Usage usage, String system, String text, String schema) {
        GeminiRequest request = new GeminiRequest(modelName, system, text, schema, thinking, MAX_OUTPUT);
        String error = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                GeminiResult r = model.generate(request);
                run.apiFailStreak.set(0);
                usage.add(r);
                run.promptTokens.addAndGet(r.promptTokens());
                run.outputTokens.addAndGet(r.billedOutputTokens());
                if (!r.stopped()) {
                    throw new Unusable("FINISH_" + r.finishReason());
                }
                try {
                    return mapper.readTree(r.text());
                } catch (RuntimeException e) {
                    throw new Unusable("FORMAT_JSON");
                }
            } catch (GeminiException e) {
                error = "API_" + e.status() + ": " + e.getMessage();
                if (!e.retryable() || attempt == MAX_ATTEMPTS || run.stopped.get()) {
                    break;
                }
                sleep(backoffMs.length == 0 ? 0 : backoffMs[Math.min(attempt - 1, backoffMs.length - 1)]);
            }
        }
        if (run.apiFailStreak.incrementAndGet() >= stopAfterFailures && run.stopped.compareAndSet(false, true)) {
            log.error("자격 질문 배치 #{} 멈춤 — API 실패 연속 {}건, 마지막: {}", run.id, stopAfterFailures, error);
        }
        throw new Unusable(error);
    }

    private BigDecimal cost(GuideStore.Counts c) {
        return priceInput.multiply(BigDecimal.valueOf(c.promptTokens())).add(priceOutput.multiply(BigDecimal.valueOf(c.outputTokens())))
                .divide(BigDecimal.valueOf(1_000_000), 4, RoundingMode.HALF_UP);
    }

    static String hash(QuestionInput input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.hashSource().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(Math.max(0, ms));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        store.stopLeftoverRuns();
    }

    private static final class Unusable extends RuntimeException {
        Unusable(String message) {
            super(message);
        }
    }

    private static final class Usage {
        long prompt;
        long output;

        void add(GeminiResult r) {
            prompt += r.promptTokens();
            output += r.billedOutputTokens();
        }
    }

    private static final class Run {
        final long id;
        final List<QuestionPolicy> targets;
        final Map<Long, QuestionStore.Existing> existing;
        final boolean force;
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger skipped = new AtomicInteger();
        final AtomicInteger ready = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final AtomicInteger apiFailStreak = new AtomicInteger();
        final AtomicLong promptTokens = new AtomicLong();
        final AtomicLong outputTokens = new AtomicLong();
        final AtomicBoolean stopped = new AtomicBoolean();

        Run(long id, List<QuestionPolicy> targets, Map<Long, QuestionStore.Existing> existing, boolean force) {
            this.id = id;
            this.targets = targets;
            this.existing = existing;
            this.force = force;
        }

        GuideStore.Counts counts() {
            return new GuideStore.Counts(skipped.get(), ready.get(), failed.get(), promptTokens.get(), outputTokens.get());
        }
    }

    public record Started(long runId, int targets, String model, String promptVersion) {
    }

    public record Summary(long runId, String status, GuideStore.Counts counts, BigDecimal costUsd) {
    }
}
