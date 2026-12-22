package kr.hojun.policymatch.card;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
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
import kr.hojun.policymatch.region.SidoNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * 모든 대상 정책의 카드(한 줄 요약 · 주는 것 · 금액 · 기간 · 신청 대상)를 만든다. 구조는 필요 태그 배치(NeedTagger)와 같다.
 *
 * 정책 1건: 원문 글(CardInput) → 해시 → (같은 원문 · 같은 모델 · 같은 판의 READY 면 건너뜀) → Gemini → 원문 확인(CardCheck) → 저장
 *
 *  1. 관리 API 와 매일 자동 실행(DailyAiJob, 정책 갱신 뒤)으로만 시작한다. 공개 원문만 보낸다.
 *  2. 원문과 숫자가 다른 요약 · 금액 · 기간은 그 칸만 버린다(요약은 한 번 더 만들어 보고). 형식이 틀리면 FAILED(다음 실행에서 다시).
 *  3. 재시도 · 멈춤 장치 · 이어 하기는 필요 태그 배치와 같다(429 · 5xx · 연결 실패만 재시도, API 실패가 연달아 N건이면 멈춤).
 *  4. 원문은 그대로인데 프롬프트 판만 바뀌어 다시 만들다 실패하면 앞 카드를 남긴다. 추천이 카드를 잃지 않게 한다.
 *
 * 배경: docs/decisions.md D-054
 */
@Service
public class CardGenerator {

    private static final Logger log = LoggerFactory.getLogger(CardGenerator.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final int SAVE_ATTEMPTS = 3;
    private static final int CHECK_ATTEMPTS = 2;

    private final GuideModel model;
    private final CardStore store;
    private final ObjectMapper mapper;
    private final CardPrompts prompts;
    private final SidoNames sido;
    private final String modelName;
    private final int threads;
    private final int stopAfterFailures;
    private final BigDecimal priceInput;
    private final BigDecimal priceOutput;
    private final long[] backoffMs;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public CardGenerator(GuideModel model, CardStore store, ObjectMapper mapper, CardPrompts prompts, SidoNames sido,
                      @Value("${guide.batch.model:gemini-3.5-flash-lite}") String modelName,
                      @Value("${guide.batch.threads:6}") int threads,
                      @Value("${guide.batch.stop-after-failures:30}") int stopAfterFailures,
                      @Value("${guide.batch.price-input-per-mtok:0.30}") BigDecimal priceInput,
                      @Value("${guide.batch.price-output-per-mtok:2.50}") BigDecimal priceOutput,
                      @Value("${guide.batch.backoff-ms:5000,20000}") long[] backoffMs) {
        this.model = model;
        this.store = store;
        this.mapper = mapper;
        this.prompts = prompts;
        this.sido = sido;
        this.modelName = modelName;
        this.threads = Math.max(1, threads);
        this.stopAfterFailures = Math.max(1, stopAfterFailures);
        this.priceInput = priceInput;
        this.priceOutput = priceOutput;
        this.backoffMs = backoffMs;
    }

    /** 백그라운드로 시작하고 실행 번호를 돌려준다. 진행은 card_run 테이블 · 로그로 본다. */
    public Started start(int limit, boolean force) {
        Prepared p = prepare(limit, force);
        Thread t = new Thread(() -> {
            try {
                execute(p);
            } finally {
                running.set(false);
            }
        }, "card-batch-" + p.runId);
        t.start();
        return new Started(p.runId, p.targets.size(), modelName, CardPrompts.VERSION);
    }

    /**
     * 아직 처리 안 된 대상 정책 수: 결과가 없거나, FAILED 이거나, 원문 · 모델 · 판이 바뀐 것.
     * 배치가 건너뛰는 조건(upToDate)과 같은 규칙으로 센다. READY 인데 태그가 0개인 정책은 처리된 것이다.
     */
    public int pending() {
        Map<Long, CardStore.Existing> existing = store.existing();
        int n = 0;
        for (CardTargetPolicy t : store.targets(0)) {
            if (!upToDate(existing.get(t.policyId()), sha256(CardInput.build(t.columns())))) {
                n++;
            }
        }
        return n;
    }

    /** 같은 원문 · 같은 모델 · 같은 판의 READY 면 다시 부르지 않는다. */
    private boolean upToDate(CardStore.Existing e, String hash) {
        return e != null && "READY".equals(e.status()) && hash.equals(e.sourceHash())
                && modelName.equals(e.model()) && CardPrompts.VERSION.equals(e.promptVersion());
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
            throw new IllegalStateException("Gemini 키(GEMINI_API_KEY)가 없어 카드를 만들 수 없습니다.");
        }
        if (!running.compareAndSet(false, true)) {
            throw new GuideBusyException("카드 배치가 이미 실행 중입니다.");
        }
        try {
            List<CardTargetPolicy> targets = store.targets(limit);
            Map<Long, CardStore.Existing> existing = store.existing();
            String note = "limit=" + limit + " · force=" + force + " · threads=" + threads;
            long runId = store.startRun(modelName, CardPrompts.VERSION, targets.size(), note);
            log.info("카드 배치 #{} 시작 — 대상 {}건 · 모델 {} · 판 {} · {}", runId, targets.size(), modelName,
                    CardPrompts.VERSION, note);
            return new Prepared(runId, targets, existing, force);
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
    }

    /** 테스트가 트랜잭션 안에서 돌릴 수 있게 바꿔 끼운다. */
    ExecutorService pool() {
        return Executors.newFixedThreadPool(threads);
    }

    private Summary execute(Prepared p) {
        Progress pr = new Progress();
        ExecutorService pool = pool();
        try {
            for (CardTargetPolicy t : p.targets) {
                pool.submit(() -> {
                    try {
                        one(p, t, pr);
                    } catch (RuntimeException e) {
                        pr.failed.incrementAndGet();
                        log.warn("카드 정책 {} 처리 실패: {}", t.policyId(), e.toString());
                    }
                    int doneNow = pr.done.incrementAndGet();
                    if (doneNow % 100 == 0) {
                        store.updateRun(p.runId, pr.counts());
                        log.info("카드 배치 #{} 진행 {}/{} — READY {} · 실패 {} · 건너뜀 {}", p.runId, doneNow,
                                p.targets.size(), pr.ready.get(), pr.failed.get(), pr.skipped.get());
                    }
                });
            }
        } finally {
            pool.shutdown();
        }
        try {
            while (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
                log.debug("카드 배치 #{} 기다리는 중", p.runId);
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
        log.info("카드 배치 #{} {} — READY {} · 실패 {} · 건너뜀 {} · 토큰 입력 {} · 출력 {} · 약 ${}", p.runId, status,
                c.ready(), c.failed(), c.skipped(), c.promptTokens(), c.outputTokens(), cost);
        return new Summary(p.runId, status, p.targets.size(), c, cost);
    }

    private void one(Prepared p, CardTargetPolicy t, Progress pr) {
        String input = CardInput.build(t.columns());
        String hash = sha256(input);
        if (!p.force && upToDate(p.existing.get(t.policyId()), hash)) {
            pr.skipped.incrementAndGet();
            return;
        }
        if (pr.stopped.get()) {
            return;
        }
        GeminiRequest req = new GeminiRequest(modelName, prompts.card(), input, prompts.cardSchema(), null, 1024);
        // 원문 확인에서 떨어지면 한 번 더 만든다. 같은 입력이어도 숫자를 옮기다 틀리는 일이 드물게 있다
        for (int attempt = 1; attempt <= CHECK_ATTEMPTS; attempt++) {
            Reply reply = call(p, req, pr);
            if (reply.result() == null) {
                saveFailed(p, failed(p, t, hash, reply.apiError(), null), pr);
                return;
            }
            GeminiResult result = reply.result();
            CardCheck.Result checked = check(t, input, result);
            boolean last = attempt == CHECK_ATTEMPTS;
            if (checked.card().isPresent() && (last || !checked.dropped().contains(CardCheck.SUMMARY_NUMBER))) {
                save(new CardRecord(t.policyId(), hash, "READY", null, checked.card().get(), checked.dropped(), modelName,
                        CardPrompts.VERSION, result.promptTokens(), result.billedOutputTokens(), p.runId,
                        LocalDateTime.now()), pr);
                return;
            }
            if (last) {
                saveFailed(p, failed(p, t, hash, checked.failReason(), result), pr);
            }
        }
    }

    /** AI 호출 1건. 다시 해 볼 만한 실패(429 · 5xx · 연결)만 되풀이한다. 끝내 실패하면 result 가 null. */
    private Reply call(Prepared p, GeminiRequest req, Progress pr) {
        String apiError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                GeminiResult r = model.generate(req);
                pr.apiFailStreak.set(0);
                pr.promptTokens.addAndGet(r.promptTokens());
                pr.outputTokens.addAndGet(r.billedOutputTokens());
                return new Reply(r, null);
            } catch (GeminiException ge) {
                apiError = "API_" + ge.status() + ": " + ge.getMessage();
                if (!ge.retryable() || attempt == MAX_ATTEMPTS || pr.stopped.get()) {
                    break;
                }
                sleep(backoffMs.length == 0 ? 0 : backoffMs[Math.min(attempt - 1, backoffMs.length - 1)]);
            }
        }
        int streak = pr.apiFailStreak.incrementAndGet();
        if (streak >= stopAfterFailures && pr.stopped.compareAndSet(false, true)) {
            log.error("카드 배치 #{} 멈춤 — API 실패 연속 {}건, 마지막: {}", p.runId, streak, apiError);
        }
        return new Reply(null, apiError);
    }

    private CardCheck.Result check(CardTargetPolicy t, String input, GeminiResult result) {
        if (!result.stopped()) {
            return CardCheck.Result.fail("FINISH_" + result.finishReason());
        }
        try {
            return CardCheck.check(t, mapper.readTree(result.text()), input, sido);
        } catch (RuntimeException ex) {
            return CardCheck.Result.fail("FORMAT_JSON");
        }
    }

    private CardRecord failed(Prepared p, CardTargetPolicy t, String hash, String reason, GeminiResult r) {
        return new CardRecord(t.policyId(), hash, "FAILED", reason, null, List.of(), modelName, CardPrompts.VERSION,
                r == null ? 0 : r.promptTokens(), r == null ? 0 : r.billedOutputTokens(), p.runId, LocalDateTime.now());
    }

    /** 원문은 그대로인데 판 · 모델만 바뀌어 다시 만들다 실패했으면 앞 카드가 아직 맞다. 덮어쓰지 않는다. */
    private void saveFailed(Prepared p, CardRecord r, Progress pr) {
        CardStore.Existing old = p.existing.get(r.policyId());
        if (old != null && "READY".equals(old.status()) && old.sourceHash().equals(r.sourceHash())) {
            pr.failed.incrementAndGet();
            log.warn("카드 정책 {} 다시 만들기 실패({}) — 앞 카드를 남김", r.policyId(), r.failReason());
            return;
        }
        save(r, pr);
    }

    private void save(CardRecord r, Progress pr) {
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
            log.warn("카드 배치: 앱 재시작 전 실행 {}건을 STOPPED 로 표시", n);
        }
    }

    private record Reply(GeminiResult result, String apiError) {
    }

    private record Prepared(long runId, List<CardTargetPolicy> targets, Map<Long, CardStore.Existing> existing, boolean force) {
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
