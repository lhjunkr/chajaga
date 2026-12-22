package kr.hojun.policymatch.guide;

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
import java.util.stream.Collectors;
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
 * 모든 활성 정책에 신청 완주 가이드를 만든다 (D-039 · D-044, 12/14 전체 배치 · 12/27 변경분 재추출).
 *
 * 정책 1건: 원문 글(GuideInput) → 해시 → (같은 원문 · 같은 모델 · 같은 프롬프트 판의 READY 면 건너뜀)
 *          → Gemini(GuideModel) → JSON → 검증기(GuideValidator, 13칸 판정) → 서류 사전 연결 → 저장(GuideStore)
 *
 *  1. 동기 호출을 스레드 여러 개로 병렬(D-044 ③). Batch API 는 완료 목표가 24시간이라 오늘 안에 끝난다는 보장이 없다.
 *  2. 재시도: 429 · 5xx · 연결 실패만 2번 더(5초 · 20초 뒤). 400 · 403 은 다시 해도 같다(GeminiException.retryable).
 *  3. 멈춤 장치: API 실패가 연달아 N건(기본 30)이면 남은 정책을 부르지 않고 STOPPED — 키 · 결제 · 한도 문제를 돈과 시간으로 확인하지 않게.
 *  4. 이어 하기: 정책마다 바로 저장하므로 중간에 꺼져도 다시 실행하면 READY 는 건너뛴다(FAILED 만 다시).
 *  5. 화면에서는 부르지 않는다. 관리 API(AdminGuideController)와 매일 자동 실행(DailyAiJob, 정책 갱신 · 태그 배치 뒤)으로만
 *     시작한다(D-041 ② '배치로만' · D-053).
 *  6. 이중 추출은 하지 않는다(D-044 ④: 금액 · 제외 조건 스위치가 꺼져 있음). 켤 때 그 칸만 재추출.
 */
@Service
public class GuideGenerator {

    private static final Logger log = LoggerFactory.getLogger(GuideGenerator.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final int SAVE_ATTEMPTS = 3;

    private final GuideModel model;
    private final GuideStore store;
    private final ObjectMapper mapper;
    private final GuidePrompts prompts = new GuidePrompts();
    private final GuideValidator validator = new GuideValidator();
    private final String modelName;
    private final int threads;
    private final int maxOutputTokens;
    private final int stopAfterFailures;
    private final BigDecimal priceInput;
    private final BigDecimal priceOutput;
    private final long[] backoffMs;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public GuideGenerator(GuideModel model, GuideStore store, ObjectMapper mapper,
                          @Value("${guide.batch.model:gemini-3.5-flash-lite}") String modelName,
                          @Value("${guide.batch.threads:6}") int threads,
                          @Value("${guide.batch.max-output-tokens:8192}") int maxOutputTokens,
                          @Value("${guide.batch.stop-after-failures:30}") int stopAfterFailures,
                          @Value("${guide.batch.price-input-per-mtok:0.30}") BigDecimal priceInput,
                          @Value("${guide.batch.price-output-per-mtok:2.50}") BigDecimal priceOutput,
                          @Value("${guide.batch.backoff-ms:5000,20000}") long[] backoffMs) {
        this.model = model;
        this.store = store;
        this.mapper = mapper;
        this.modelName = modelName;
        this.threads = Math.max(1, threads);
        this.maxOutputTokens = maxOutputTokens;
        this.stopAfterFailures = Math.max(1, stopAfterFailures);
        this.priceInput = priceInput;
        this.priceOutput = priceOutput;
        this.backoffMs = backoffMs;
    }

    public String modelName() {
        return modelName;
    }

    /** 백그라운드로 시작하고 실행 번호를 돌려준다(관리 API 는 바로 202). 진행은 guide_run 표 · 로그로 본다. */
    public Started start(String source, int limit, boolean force) {
        Prepared p = prepare(source, limit, force);
        Thread t = new Thread(() -> {
            try {
                execute(p);
            } finally {
                running.set(false);
            }
        }, "guide-batch-" + p.runId);
        t.start();
        return new Started(p.runId, p.targets.size(), modelName, GuidePrompts.VERSION);
    }

    /**
     * 아직 처리 안 된 대상 정책 수: 가이드가 없거나, FAILED · STALE 이거나, 원문 · 모델 · 프롬프트 판이 바뀐 것.
     * 배치가 건너뛰는 조건(upToDate)과 같은 규칙으로 센다.
     */
    public int pending() {
        Map<Long, GuideStore.Existing> existing = store.existing();
        int n = 0;
        for (GuideTarget t : store.targets(null, 0)) {
            if (!upToDate(existing.get(t.policyId()), sha256(GuideInput.build(t.columns())))) {
                n++;
            }
        }
        return n;
    }

    /** 같은 원문 · 같은 모델 · 같은 프롬프트 판의 READY 면 다시 부르지 않는다. */
    private boolean upToDate(GuideStore.Existing e, String hash) {
        return e != null && "READY".equals(e.status()) && hash.equals(e.sourceHash())
                && modelName.equals(e.model()) && GuidePrompts.VERSION.equals(e.promptVersion());
    }

    /** 같은 일을 지금 스레드에서 끝까지(테스트 · 매일 자동 실행). */
    public Summary runNow(String source, int limit, boolean force) {
        Prepared p = prepare(source, limit, force);
        try {
            return execute(p);
        } finally {
            running.set(false);
        }
    }

    private Prepared prepare(String source, int limit, boolean force) {
        if (!model.enabled()) {
            throw new IllegalStateException("Gemini 키(GEMINI_API_KEY)가 없어 가이드를 만들 수 없습니다.");
        }
        if (!running.compareAndSet(false, true)) {
            throw new GuideBusyException("가이드 배치가 이미 실행 중입니다.");
        }
        try {
            List<GuideTarget> targets = store.targets(source, limit);
            Map<Long, GuideStore.Existing> existing = store.existing();
            DocumentDictionary dictionary = new DocumentDictionary(store.dictionary());
            String note = "source=" + (source == null || source.isBlank() ? "all" : source) + " · limit=" + limit
                    + " · force=" + force + " · threads=" + threads;
            long runId = store.startRun(modelName, GuidePrompts.VERSION, targets.size(), note);
            log.info("가이드 배치 #{} 시작 — 대상 {}건 · 모델 {} · 프롬프트 {} · {}", runId, targets.size(), modelName,
                    GuidePrompts.VERSION, note);
            return new Prepared(runId, targets, existing, dictionary, force);
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
    }

    private Summary execute(Prepared p) {
        Progress pr = new Progress();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (GuideTarget t : p.targets) {
                pool.submit(() -> {
                    try {
                        one(p, t, pr);
                    } catch (RuntimeException e) {
                        // 저장 실패 등 예상 밖 오류도 정책 1건 실패로만 센다(나머지는 계속)
                        pr.failed.incrementAndGet();
                        log.warn("가이드 정책 {} 처리 실패: {}", t.policyId(), e.toString());
                    }
                    int doneNow = pr.done.incrementAndGet();
                    if (doneNow % 100 == 0) {
                        store.updateRun(p.runId, pr.counts());
                        log.info("가이드 배치 #{} 진행 {}/{} — READY {} · 실패 {} · 건너뜀 {}", p.runId, doneNow,
                                p.targets.size(), pr.ready.get(), pr.failed.get(), pr.skipped.get());
                    }
                });
            }
        } finally {
            pool.shutdown();
        }
        try {
            while (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
                log.debug("가이드 배치 #{} 기다리는 중", p.runId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }
        GuideStore.Counts c = pr.counts();
        BigDecimal cost = cost(c);
        String status = pr.stopped.get() ? "STOPPED" : "DONE";
        String note = pr.stopped.get() ? "API 실패가 연달아 " + stopAfterFailures + "건 — 남은 정책을 부르지 않음(키 · 결제 · 한도 확인)" : null;
        store.finishRun(p.runId, status, c, cost, note);
        log.info("가이드 배치 #{} {} — READY {} · 실패 {} · 건너뜀 {} · 저장 재시도 {} · 토큰 입력 {} · 출력 {} · 약 ${}", p.runId,
                status, c.ready(), c.failed(), c.skipped(), pr.saveRetries.get(), c.promptTokens(), c.outputTokens(), cost);
        return new Summary(p.runId, status, p.targets.size(), c, cost);
    }

    private void one(Prepared p, GuideTarget t, Progress pr) {
        String input = GuideInput.build(t.columns());
        String hash = sha256(input);
        if (!p.force && upToDate(p.existing.get(t.policyId()), hash)) {
            pr.skipped.incrementAndGet();
            return;
        }
        if (pr.stopped.get()) {
            return;   // 멈춘 뒤에는 부르지 않는다(이 정책은 다음 실행에서)
        }
        PromptKind kind = PromptKind.ofCode(t.source());
        GeminiRequest req = new GeminiRequest(modelName, prompts.systemInstruction(kind), input, prompts.schemaJson(),
                null, maxOutputTokens);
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
                log.error("가이드 배치 #{} 멈춤 — API 실패 연속 {}건, 마지막: {}", p.runId, streak, apiError);
            }
            save(failed(p, t, hash, apiError, null, null), pr);
            return;
        }
        pr.apiFailStreak.set(0);
        pr.promptTokens.addAndGet(result.promptTokens());
        pr.outputTokens.addAndGet(result.billedOutputTokens());
        if (!result.stopped()) {
            save(failed(p, t, hash, "FINISH_" + result.finishReason(), result, null), pr);
            return;
        }
        JsonNode out;
        try {
            out = mapper.readTree(result.text());
        } catch (RuntimeException ex) {
            save(failed(p, t, hash, "FORMAT_JSON", result, null), pr);
            return;
        }
        GuideValidation v = validator.validate(out, t.columns());
        if (!v.formatOk()) {
            save(failed(p, t, hash, "FORMAT: " + String.join(" · ", v.formatErrors()), result, result.text()), pr);
            return;
        }
        save(new GuideRecord(t.policyId(), hash, "READY", null, modelName, result.modelVersion(), GuidePrompts.VERSION,
                result.text(), result.promptTokens(), result.billedOutputTokens(), p.runId, LocalDateTime.now(),
                fieldRows(out, v), documentRows(out, p.dictionary)), pr);
    }

    private GuideRecord failed(Prepared p, GuideTarget t, String hash, String reason, GeminiResult r, String rawJson) {
        return new GuideRecord(t.policyId(), hash, "FAILED", reason, modelName, r == null ? null : r.modelVersion(),
                GuidePrompts.VERSION, rawJson, r == null ? 0 : r.promptTokens(), r == null ? 0 : r.billedOutputTokens(),
                p.runId, LocalDateTime.now(), List.of(), List.of());
    }

    /** 저장. DB 교착 · 잠금 대기 초과는 같은 내용으로 3번까지 다시 저장한다(이미 낸 AI 호출 비용을 버리지 않으려고). */
    private void save(GuideRecord r, Progress pr) {
        for (int attempt = 1; ; attempt++) {
            try {
                store.save(r);
                break;
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= SAVE_ATTEMPTS) {
                    throw e;
                }
                pr.saveRetries.incrementAndGet();
                sleep(50L * attempt + (long) (Math.random() * 100));
            }
        }
        if ("READY".equals(r.status())) {
            pr.ready.incrementAndGet();
        } else {
            pr.failed.incrementAndGet();
        }
    }

    /** 13칸 판정 → guide_field 13행. 값은 그 칸의 JSON(혜택 · 1년 금액은 같은 benefit 덩어리). */
    List<GuideRecord.FieldRow> fieldRows(JsonNode out, GuideValidation v) {
        List<GuideRecord.FieldRow> rows = new ArrayList<>();
        for (GuideField f : GuideField.values()) {
            JsonNode node = out.get(f.jsonKey());
            String reasons = v.reasons().getOrDefault(f, List.of()).stream().map(Enum::name)
                    .collect(Collectors.joining(","));
            rows.add(new GuideRecord.FieldRow(f.key(), v.status(f).name(), reasons.isEmpty() ? null : reasons,
                    node == null ? null : mapper.writeValueAsString(node)));
        }
        return rows;
    }

    /** documents 칸 → 서류 행(사전 연결). 검증 판정과 관계없이 저장한다(화면은 DOCUMENTS 칸 판정 · 스위치로 고름). */
    List<GuideRecord.DocumentRow> documentRows(JsonNode out, DocumentDictionary dictionary) {
        List<GuideRecord.DocumentRow> rows = new ArrayList<>();
        JsonNode docs = out.get("documents");
        if (docs == null || !docs.isArray()) {
            return rows;
        }
        int seq = 0;
        for (JsonNode d : docs) {
            String name = text(d.get("value"));
            if (name.isBlank()) {
                continue;
            }
            List<String> evidence = new ArrayList<>();
            JsonNode ev = d.get("evidence");
            if (ev != null && ev.isArray()) {
                ev.forEach(x -> evidence.add(text(x)));
            }
            rows.add(new GuideRecord.DocumentRow(++seq, dictionary.link(name).orElse(null), name,
                    blankToNull(text(d.get("options"))), blankToNull(text(d.get("condition"))),
                    evidence.isEmpty() ? null : String.join("\n", evidence)));
        }
        return rows;
    }

    private String text(JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) {
            return "";
        }
        return n.isString() ? n.stringValue() : n.toString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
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
            log.warn("가이드 배치: 앱 재시작 전 실행 {}건을 STOPPED 로 표시 — 다시 실행하면 READY 는 건너뛰고 이어서 함", n);
        }
    }

    private record Prepared(long runId, List<GuideTarget> targets, Map<Long, GuideStore.Existing> existing,
                            DocumentDictionary dictionary, boolean force) {
    }

    private static final class Progress {
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger skipped = new AtomicInteger();
        final AtomicInteger ready = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final AtomicInteger apiFailStreak = new AtomicInteger();
        final AtomicInteger saveRetries = new AtomicInteger();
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
