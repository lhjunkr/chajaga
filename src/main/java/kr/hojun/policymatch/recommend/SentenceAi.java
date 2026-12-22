package kr.hojun.policymatch.recommend;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import kr.hojun.policymatch.guide.GeminiException;
import kr.hojun.policymatch.guide.GeminiRequest;
import kr.hojun.policymatch.guide.GeminiResult;
import kr.hojun.policymatch.guide.GuideModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 사용자 문장을 Gemini 로 보내는 유일한 통로. 보낼지 정하고({@link #route}), 정해진 시간 안에서만 기다린다.
 * 문장 · 응답 글은 로그에 남기지 않는다(상태 코드만).
 *
 * 배경: docs/decisions.md D-052 · D-054
 */
@Component
class SentenceAi {

    private static final Logger log = LoggerFactory.getLogger(SentenceAi.class);

    private final GuideModel model;
    private final ObjectMapper mapper;
    private final SentenceQuota quota;
    private final String parseModel;
    private final String pickModel;
    private final String pickThinking;
    private final long timeoutMs;
    private final ThreadPoolExecutor executor;

    SentenceAi(GuideModel model, ObjectMapper mapper, SentenceQuota quota,
               @Value("${sentence.model:gemini-3.5-flash-lite}") String parseModel,
               @Value("${sentence.pick-model:${sentence.model:gemini-3.5-flash-lite}}") String pickModel,
               @Value("${sentence.pick-thinking:}") String pickThinking,
               @Value("${sentence.timeout-ms:5000}") long timeoutMs,
               @Value("${sentence.threads:8}") int threads) {
        this.model = model;
        this.mapper = mapper;
        this.quota = quota;
        this.parseModel = parseModel;
        this.pickModel = pickModel;
        this.pickThinking = pickThinking;
        this.timeoutMs = timeoutMs;
        // 대기열을 짧게 둔다. 몰리면 기다리게 하지 않고 바로 태그 결과로 답한다(RejectedExecutionException → 대체)
        this.executor = new ThreadPoolExecutor(threads, threads, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(threads * 2),
                r -> {
                    Thread t = new Thread(r, "sentence-ai");
                    t.setDaemon(true);
                    return t;
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    enum Route { AI, SENSITIVE, DISABLED, QUOTA }

    /** AI 로 보낼지 먼저 정한다. 민감한 낱말 · 키 없음 · 하루 한도 초과면 낱말 규칙만 쓴다. */
    Route route(String masked) {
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

    Call start() {
        return new Call();
    }

    /** 요청 1건의 시간 한도와 토큰 합계. 한도는 요청을 받은 때부터 잰다. */
    final class Call {

        private final long started = System.nanoTime();
        private int promptTokens;
        private int outputTokens;

        long elapsed() {
            return (System.nanoTime() - started) / 1_000_000;
        }

        long remaining() {
            return timeoutMs - elapsed();
        }

        int promptTokens() {
            return promptTokens;
        }

        int outputTokens() {
            return outputTokens;
        }

        Future<GeminiResult> parse(String system, String user, String schema) {
            return submit(new GeminiRequest(parseModel, system, user, schema, null, 256));
        }

        Future<GeminiResult> pick(String system, String user, String schema, int maxOutputTokens) {
            return submit(new GeminiRequest(pickModel, system, user, schema, pickThinking, maxOutputTokens));
        }

        private Future<GeminiResult> submit(GeminiRequest request) {
            long budgetMs = Math.max(1, remaining());
            Callable<GeminiResult> call = () -> model.generate(request, Duration.ofMillis(budgetMs));
            try {
                return executor.submit(call);
            } catch (RejectedExecutionException e) {
                log.warn("문장으로 찾기 — AI 호출 대기열이 가득 참, 태그 결과로 대체");
                return null;
            }
        }

        /** 시간 안에 온 정상 JSON 이면 그 노드, 아니면 null(대체). */
        JsonNode await(Future<GeminiResult> future) {
            if (future == null) {
                return null;
            }
            try {
                GeminiResult r = future.get(Math.max(1, remaining()), TimeUnit.MILLISECONDS);
                promptTokens += r.promptTokens();
                outputTokens += r.billedOutputTokens();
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
    }
}
