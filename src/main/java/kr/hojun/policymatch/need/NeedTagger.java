package kr.hojun.policymatch.need;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 모든 대상 정책에 필요 태그(0~3개) + 한 줄 요약을 만든다. 구조는 가이드 배치(GuideGenerator)와 같다.
 *
 * 정책 1건: 원문 글(NeedInput) → 해시 → (같은 원문 · 같은 모델 · 같은 판의 READY 면 건너뜀) → Gemini → JSON 확인 → 저장
 *
 *  1. 관리 API 와 매일 자동 실행(DailyAiJob, 정책 갱신 뒤)으로만 시작한다. 공개 원문만 보낸다.
 *  2. 태그는 목록 밖 값 · 겹친 값을 버리고 앞에서 3개까지. 요약이 비었거나 120자를 넘으면 FAILED(다음 실행에서 다시).
 *  3. 재시도 · 멈춤 장치 · 이어 하기는 가이드 배치와 같다(429 · 5xx · 연결 실패만 재시도, API 실패가 연달아 N건이면 멈춤).
 *
 * 배경: docs/decisions.md D-052 · D-053
 */
@Service
public class NeedTagger {

    private static final Logger log = LoggerFactory.getLogger(NeedTagger.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final int SAVE_ATTEMPTS = 3;
    static final int MAX_SUMMARY = 120;
    static final int MAX_TAGS = 3;

    private final GuideModel model;
    private final NeedStore store;
    private final ObjectMapper mapper;
    private final NeedPrompts prompts = new NeedPrompts();
    private final String modelName;
    private final int threads;
    private final int stopAfterFailures;
    private final BigDecimal priceInput;
    private final BigDecimal priceOutput;
    private final long[] backoffMs;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public NeedTagger(GuideModel model, NeedStore store, ObjectMapper mapper,
                      @Value("${guide.batch.model:gemini-3.5-flash-lite}") String modelName,
                      @Value("${guide.batch.threads:6}") int threads,
                      @Value("${guide.batch.stop-after-failures:30}") int stopAfterFailures,
                      @Value("${guide.batch.price-input-per-mtok:0.30}") BigDecimal priceInput,
                      @Value("${guide.batch.price-output-per-mtok:2.50}") BigDecimal priceOutput,
                      @Value("${guide.batch.backoff-ms:5000,20000}") long[] backoffMs) {
        this.model = model;
        this.store = store;
        this.mapper = mapper;
        this.modelName = modelName;
        this.threads = Math.max(1, threads);
        this.stopAfterFailures = Math.max(1, stopAfterFailures);
        this.priceInput = priceInput;
        this.priceOutput = priceOutput;
        this.backoffMs = backoffMs;
    }

    /** 백그라운드로 시작하고 실행 번호를 돌려준다. 진행은 need_run 테이블 · 로그로 본다. */
    public Started start(int limit, boolean force) {
        Prepared p = prepare(limit, force);
        Thread t = new Thread(() -> {
            try {
                execute(p);
            } finally {
                running.set(false);
            }
        }, "need-batch-" + p.runId);
        t.start();
        return new Started(p.runId, p.targets.size(), modelName, NeedPrompts.VERSION);
    }

    /**
     * 아직 처리 안 된 대상 정책 수: 결과가 없거나, FAILED 이거나, 원문 · 모델 · 판이 바뀐 것.
     * 배치가 건너뛰는 조건(upToDate)과 같은 규칙으로 센다. READY 인데 태그가 0개인 정책은 처리된 것이다.
     */
    public int pending() {
        Map<Long, NeedStore.Existing> existing = store.existing();
        int n = 0;
        for (NeedTarget t : store.targets(0)) {
            if (!upToDate(existing.get(t.policyId()), sha256(NeedInput.build(t.columns())))) {
                n++;
            }
        }
        return n;
    }

    /** 같은 원문 · 같은 모델 · 같은 판의 READY 면 다시 부르지 않는다. */
    private boolean upToDate(NeedStore.Existing e, String hash) {
        return e != null && "READY".equals(e.status()) && hash.equals(e.sourceHash())
                && modelName.equals(e.model()) && NeedPrompts.VERSION.equals(e.promptVersion());
    }

    /** 같은 일을 지금 스레드에서 끝까지(테스트 · 매일 자동 실행). */
    public Summary runNow(int limit, boolean force) {
        Prepared p = prepare(limit, force);
        try {
            return execute(p);
        } finally {
            running.set(false);
        }
    }

    private Prepared prepare(int limit, boolean force) {
        if (!model.enabled()) {
            throw new IllegalStateException("Gemini 키(GEMINI_API_KEY)가 없어 태그를 만들 수 없습니다.");
        }
        if (!running.compareAndSet(false, true)) {
            throw new GuideBusyException("태그 배치가 이미 실행 중입니다.");
        }
        try {
            List<NeedTarget> targets = store.targets(limit);
            Map<Long, NeedStore.Existing> existing = store.existing();
            String note = "limit=" + limit + " · force=" + force + " · threads=" + threads;
            long runId = store.startRun(modelName, NeedPrompts.VERSION, targets.size(), note);
            log.info("태그 배치 #{} 시작 — 대상 {}건 · 모델 {} · 판 {} · {}", runId, targets.size(), modelName,
                    NeedPrompts.VERSION, note);
            return new Prepared(runId, targets, existing, force);
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
    }

    private Summary execute(Prepared p) {
        Progress pr = new Progress();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (NeedTarget t : p.targets) {
                pool.submit(() -> {
                    try {
                        one(p, t, pr);
                    } catch (RuntimeException e) {
                        pr.failed.incrementAndGet();
                        log.warn("태그 정책 {} 처리 실패: {}", t.policyId(), e.toString());
                    }
                    int doneNow = pr.done.incrementAndGet();
                    if (doneNow % 100 == 0) {
                        store.updateRun(p.runId, pr.counts());
                        log.info("태그 배치 #{} 진행 {}/{} — READY {} · 실패 {} · 건너뜀 {}", p.runId, doneNow,
                                p.targets.size(), pr.ready.get(), pr.failed.get(), pr.skipped.get());
                    }
                });
            }
        } finally {
            pool.shutdown();
        }
        try {
            while (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
                log.debug("태그 배치 #{} 기다리는 중", p.runId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }
        GuideStore.Counts c = pr.counts();
        BigDecimal cost = cost(c);
        String status = pr.stopped.get() ? "STOPPED" : "DONE";
        String note = pr.stopped.get() ? "API 실패가 연달아 " + stopAfterFailures + "건 — 남은 정책을 부르지 않음" : null;
        store.finishRun(p.runId, status, c, cost, note);
        log.info("태그 배치 #{} {} — READY {} · 실패 {} · 건너뜀 {} · 토큰 입력 {} · 출력 {} · 약 ${}", p.runId, status,
                c.ready(), c.failed(), c.skipped(), c.promptTokens(), c.outputTokens(), cost);
        return new Summary(p.runId, status, p.targets.size(), c, cost);
    }

    private void one(Prepared p, NeedTarget t, Progress pr) {
        String input = NeedInput.build(t.columns());
        String hash = sha256(input);
        if (!p.force && upToDate(p.existing.get(t.policyId()), hash)) {
            pr.skipped.incrementAndGet();
            return;
        }
        if (pr.stopped.get()) {
            return;
        }
        GeminiRequest req = new GeminiRequest(modelName, prompts.tag(), input, prompts.tagSchema(), null, 1024);
        GeminiResult result = null;
        String apiError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                result = model.generate(req);
                apiError = null;
                break;
            } catch (GeminiException ge) {
                apiError = "API_" + ge.status() + ": " + ge.getMessage();
                if (!ge.retryable() || attempt == MAX_ATTEMPTS || pr.stopped.get()) {
                    break;
                }
                sleep(backoffMs.length == 0 ? 0 : backoffMs[Math.min(attempt - 1, backoffMs.length - 1)]);
            }
        }
        if (result == null) {
            int streak = pr.apiFailStreak.incrementAndGet();
            if (streak >= stopAfterFailures && pr.stopped.compareAndSet(false, true)) {
                log.error("태그 배치 #{} 멈춤 — API 실패 연속 {}건, 마지막: {}", p.runId, streak, apiError);
            }
            save(failed(p, t, hash, apiError, null), pr);
            return;
        }
        pr.apiFailStreak.set(0);
        pr.promptTokens.addAndGet(result.promptTokens());
        pr.outputTokens.addAndGet(result.billedOutputTokens());
        if (!result.stopped()) {
            save(failed(p, t, hash, "FINISH_" + result.finishReason(), result), pr);
            return;
        }
        Parsed parsed;
        try {
            parsed = parse(mapper.readTree(result.text()));
        } catch (RuntimeException ex) {
            save(failed(p, t, hash, "FORMAT_JSON", result), pr);
            return;
        }
        if (parsed.summary().isEmpty() || parsed.summary().length() > MAX_SUMMARY) {
            save(failed(p, t, hash, "SUMMARY_LENGTH_" + parsed.summary().length(), result), pr);
            return;
        }
        save(new NeedRecord(t.policyId(), hash, "READY", null, parsed.summary(), parsed.tags(), modelName,
                NeedPrompts.VERSION, result.promptTokens(), result.billedOutputTokens(), p.runId, LocalDateTime.now()), pr);
    }

    /** 응답 JSON → 태그(목록 안 · 겹침 없음 · 3개까지) + 요약(앞뒤 공백 · 줄바꿈 제거). */
    static Parsed parse(JsonNode out) {
        List<NeedTag> tags = new ArrayList<>();
        JsonNode arr = out.get("tags");
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                NeedTag.of(n.isString() ? n.stringValue() : null).ifPresent(tag -> {
                    if (!tags.contains(tag) && tags.size() < MAX_TAGS) {
                        tags.add(tag);
                    }
                });
            }
        }
        JsonNode s = out.get("summary");
        String summary = s != null && s.isString() ? s.stringValue().replaceAll("\\s+", " ").strip() : "";
        return new Parsed(tags, summary);
    }

    private NeedRecord failed(Prepared p, NeedTarget t, String hash, String reason, GeminiResult r) {
        return new NeedRecord(t.policyId(), hash, "FAILED", reason, null, List.of(), modelName, NeedPrompts.VERSION,
                r == null ? 0 : r.promptTokens(), r == null ? 0 : r.billedOutputTokens(), p.runId, LocalDateTime.now());
    }

    private void save(NeedRecord r, Progress pr) {
        for (int attempt = 1; ; attempt++) {
            try {
                store.save(r);
                break;
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= SAVE_ATTEMPTS) {
                    throw e;
                }
                sleep(50L * attempt + (long) (Math.random() * 100));
            }
        }
        if ("READY".equals(r.status())) {
            pr.ready.incrementAndGet();
        } else {
            pr.failed.incrementAndGet();
        }
    }

    BigDecimal cost(GuideStore.Counts c) {
        BigDecimal million = BigDecimal.valueOf(1_000_000);
        return priceInput.multiply(BigDecimal.valueOf(c.promptTokens()))
                .add(priceOutput.multiply(BigDecimal.valueOf(c.outputTokens())))
                .divide(million, 4, RoundingMode.HALF_UP);
    }

    static String sha256(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        int n = store.stopLeftoverRuns();
        if (n > 0) {
            log.warn("태그 배치: 앱 재시작 전 실행 {}건을 STOPPED 로 표시", n);
        }
    }

    record Parsed(List<NeedTag> tags, String summary) {
    }

    private record Prepared(long runId, List<NeedTarget> targets, Map<Long, NeedStore.Existing> existing, boolean force) {
    }

    private static final class Progress {
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger skipped = new AtomicInteger();
        final AtomicInteger ready = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final AtomicInteger apiFailStreak = new AtomicInteger();
        final AtomicLong promptTokens = new AtomicLong();
        final AtomicLong outputTokens = new AtomicLong();
        final AtomicBoolean stopped = new AtomicBoolean(false);

        GuideStore.Counts counts() {
            return new GuideStore.Counts(skipped.get(), ready.get(), failed.get(), promptTokens.get(), outputTokens.get());
        }
    }

    public record Started(long runId, int targets, String model, String promptVersion) {
    }

    public record Summary(long runId, String status, int targets, GuideStore.Counts counts, BigDecimal costUsd) {
    }
}
