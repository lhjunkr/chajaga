package kr.hojun.policymatch.batch;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import kr.hojun.policymatch.alert.AlertSender;
import kr.hojun.policymatch.card.CardGenerator;
import kr.hojun.policymatch.guide.GuideGenerator;
import kr.hojun.policymatch.guide.GuideStore;
import kr.hojun.policymatch.need.NeedTagger;
import kr.hojun.policymatch.question.QuestionGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 매일 정책 갱신이 모두 끝난 뒤 AI 배치를 차례로 돌린다: ① 정책 카드 → ② 필요 태그 · 요약 → ③ 신청 가이드 → ④ 자격 질문.
 *
 *  - 네 배치 모두 원문 해시 · 모델 · 프롬프트 판이 같은 READY 는 건너뛴다. 그래서 매일 돌려도 바뀐 정책만 AI 를 부른다.
 *  - SchedulingConfig 가 그날 마지막 출처의 갱신 뒤에 trigger() 를 부른다. 예약 스레드는 하나라
 *    AI 배치는 따로 스레드 하나에서 돌린다(가이드 판이 바뀌면 수천 건이 되어 몇 시간 걸릴 수 있다).
 *  - 앞 배치가 실패해도 다음 배치는 돌린다. 네 결과는 서로 쓰지 않는다.
 *  - 자격 질문은 이미 질문을 만든 정책의 원문이 바뀐 것만 다시 만든다. 새 정책까지 넓히는 일은 관리 API 로만 한다.
 *  - 필요 태그는 카드가 준비되기 전의 기존 방식과 카드 방식의 후보 찾기 양쪽에서 쓰므로 계속 만든다.
 *  - 알림(디스코드)은 사람이 할 일이 있을 때만: 배치가 실패했거나(멈춤 · 이미 실행 중 · 키 없음 · 예외),
 *    끝난 뒤에도 처리 안 된 활성 정책이 기준(기본 100건)을 넘을 때. 태그 0개로 처리된 정책은 처리된 것으로 센다.
 *    성공은 로그만 남긴다("매일 AI 배치"로 검색).
 *
 * 배경: docs/decisions.md D-053 · D-054 · D-055
 */
@Component
public class DailyAiJob {

    private static final Logger log = LoggerFactory.getLogger(DailyAiJob.class);
    private static final int REASON_MAX = 200;

    private final List<Step> steps;
    private final AlertSender alert;
    private final int pendingAlert;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "daily-ai-batch");
        t.setDaemon(true);
        return t;
    });

    @Autowired
    public DailyAiJob(CardGenerator card, NeedTagger need, GuideGenerator guide, QuestionGenerator question, AlertSender alert,
                      @Value("${batch.ai.pending-alert:100}") int pendingAlert) {
        this(List.of(
                new Step("정책 카드", () -> Outcome.of(card.runNow(0, false)), card::pending),
                new Step("필요 태그", () -> Outcome.of(need.runNow(0, false)), need::pending),
                new Step("신청 가이드", () -> Outcome.of(guide.runNow(null, 0, false)), guide::pending),
                new Step("자격 질문", () -> Outcome.of(question.runNow(QuestionGenerator.Scope.KNOWN, 0, false)), question::pending)),
                alert, pendingAlert);
    }

    DailyAiJob(List<Step> steps, AlertSender alert, int pendingAlert) {
        this.steps = steps;
        this.alert = alert;
        this.pendingAlert = pendingAlert;
    }

    /** 백그라운드로 시작한다. 이미 돌고 있으면 건너뛴다(앞 실행이 길어져 다음 날과 겹친 경우). */
    public void trigger() {
        if (!running.compareAndSet(false, true)) {
            log.warn("매일 AI 배치 건너뜀 — 앞 실행이 아직 끝나지 않음");
            return;
        }
        worker.submit(() -> {
            try {
                run();
            } catch (RuntimeException e) {
                log.error("매일 AI 배치 — 예상 밖 오류", e);
            } finally {
                running.set(false);
            }
        });
    }

    /** 지금 스레드에서 끝까지 돌리고 보낸 알림 글을 돌려준다(없으면 null). */
    String run() {
        List<String> problems = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        for (Step step : steps) {
            String result;
            try {
                Outcome o = step.run().get();
                result = o.status() + " · 새로 " + o.ready() + " · 실패 " + o.failed() + " · 건너뜀 " + o.skipped()
                        + " · 약 $" + o.costUsd();
                if (!"DONE".equals(o.status())) {
                    problems.add(step.name() + " 배치 " + o.status() + "(API 실패가 연달아 — 키 · 결제 · 한도 확인)");
                }
            } catch (RuntimeException e) {
                result = "실패 · " + reason(e);
                problems.add(step.name() + " 배치 실패: " + reason(e));
            }
            int pending = step.pending().getAsInt();
            if (pending > pendingAlert) {
                problems.add(step.name() + " 처리 안 된 활성 정책 " + pending + "건(기준 " + pendingAlert + "건)");
            }
            String line = step.name() + " — " + result + " · 남은 " + pending + "건";
            lines.add(line);
            log.info("매일 AI 배치 {}", line);
        }
        if (problems.isEmpty()) {
            return null;
        }
        String text = "[chajaga] 매일 AI 배치 확인 필요 — " + String.join(" / ", problems) + "\n"
                + String.join("\n", lines) + "\n"
                + "관리 API 로 다시 실행: POST /api/v1/admin/card/generate · POST /api/v1/admin/need/generate · POST /api/v1/admin/guide/generate"
                + " · POST /api/v1/admin/question/generate?scope=KNOWN";
        alert.send(text);
        return text;
    }

    /** 알림은 외부로 나가므로 원인 설명을 줄인다(전체는 서버 로그에). */
    private static String reason(RuntimeException e) {
        String text = e.getClass().getSimpleName() + ": " + e.getMessage();
        return text.length() <= REASON_MAX ? text : text.substring(0, REASON_MAX) + "…";
    }

    /** 배치 하나: 실행하고, 끝난 뒤 처리 안 된 정책 수를 센다. */
    record Step(String name, Supplier<Outcome> run, IntSupplier pending) {
    }

    /** 배치 한 번의 결과(네 배치의 Summary 를 같은 모양으로). */
    record Outcome(String status, int ready, int failed, int skipped, BigDecimal costUsd) {

        static Outcome of(CardGenerator.Summary s) {
            return of(s.status(), s.counts(), s.costUsd());
        }

        static Outcome of(NeedTagger.Summary s) {
            return of(s.status(), s.counts(), s.costUsd());
        }

        static Outcome of(GuideGenerator.Summary s) {
            return of(s.status(), s.counts(), s.costUsd());
        }

        static Outcome of(QuestionGenerator.Summary s) {
            return of(s.status(), s.counts(), s.costUsd());
        }

        private static Outcome of(String status, GuideStore.Counts c, BigDecimal cost) {
            return new Outcome(status, c.ready(), c.failed(), c.skipped(), cost);
        }
    }
}
