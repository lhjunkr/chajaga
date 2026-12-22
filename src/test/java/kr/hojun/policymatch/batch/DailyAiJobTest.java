package kr.hojun.policymatch.batch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import kr.hojun.policymatch.alert.FakeAlertSender;
import kr.hojun.policymatch.guide.GuideBusyException;
import org.junit.jupiter.api.Test;

/**
 * 매일 AI 배치의 순서와 알림 조건을 확인한다. 실제 Gemini · DB 대신 정해진 결과를 돌려주는 단계를 쓴다.
 *
 * 배경: docs/decisions.md D-053
 */
class DailyAiJobTest {

    private static final DailyAiJob.Outcome DONE = new DailyAiJob.Outcome("DONE", 12, 0, 4990, new BigDecimal("0.0051"));

    private final FakeAlertSender alert = new FakeAlertSender();
    private final List<String> order = new ArrayList<>();

    private DailyAiJob.Step step(String name, DailyAiJob.Outcome outcome, int pending) {
        return new DailyAiJob.Step(name, () -> {
            order.add(name);
            return outcome;
        }, () -> pending);
    }

    private DailyAiJob.Step failing(String name, RuntimeException e, int pending) {
        return new DailyAiJob.Step(name, () -> {
            order.add(name);
            throw e;
        }, () -> pending);
    }

    @Test
    void 태그_다음에_가이드를_돌리고_문제가_없으면_알리지_않는다() {
        DailyAiJob job = new DailyAiJob(List.of(step("필요 태그", DONE, 0), step("신청 가이드", DONE, 3)), alert, 100);

        assertNull(job.run());

        assertEquals(List.of("필요 태그", "신청 가이드"), order);
        assertTrue(alert.sent.isEmpty());
    }

    @Test
    void 태그_배치가_실패해도_가이드는_돌리고_실패를_알린다() {
        DailyAiJob job = new DailyAiJob(List.of(
                failing("필요 태그", new IllegalStateException("Gemini 키(GEMINI_API_KEY)가 없어 태그를 만들 수 없습니다."), 0),
                step("신청 가이드", DONE, 0)), alert, 100);

        job.run();

        assertEquals(List.of("필요 태그", "신청 가이드"), order);
        assertEquals(1, alert.sent.size(), "문제가 여러 개여도 알림은 한 번");
        assertTrue(alert.sent.get(0).contains("필요 태그 배치 실패: IllegalStateException"), alert.sent.get(0));
    }

    @Test
    void 멈춤_STOPPED_이나_이미_실행_중이면_실패로_알린다() {
        DailyAiJob.Outcome stopped = new DailyAiJob.Outcome("STOPPED", 3, 30, 0, BigDecimal.ZERO);
        DailyAiJob job = new DailyAiJob(List.of(step("필요 태그", stopped, 0),
                failing("신청 가이드", new GuideBusyException("가이드 배치가 이미 실행 중입니다."), 0)), alert, 100);

        String text = job.run();

        assertTrue(text.contains("필요 태그 배치 STOPPED"), text);
        assertTrue(text.contains("신청 가이드 배치 실패: GuideBusyException"), text);
    }

    @Test
    void 끝난_뒤_처리_안_된_정책이_기준을_넘을_때만_알린다() {
        new DailyAiJob(List.of(step("필요 태그", DONE, 100), step("신청 가이드", DONE, 100)), alert, 100).run();
        assertTrue(alert.sent.isEmpty(), "100건은 기준을 넘지 않는다");

        String text = new DailyAiJob(List.of(step("필요 태그", DONE, 0), step("신청 가이드", DONE, 101)), alert, 100).run();

        assertEquals(1, alert.sent.size());
        assertTrue(text.contains("신청 가이드 처리 안 된 활성 정책 101건(기준 100건)"), text);
        assertTrue(text.contains("POST /api/v1/admin/need/generate"), "다시 실행하는 방법을 적는다");
        assertTrue(text.contains("POST /api/v1/admin/question/generate?scope=KNOWN"), text);
    }

    @Test
    void 처리_안_된_정책은_배치가_끝난_뒤에_센다() {
        List<String> calls = new ArrayList<>();
        DailyAiJob.Step s = new DailyAiJob.Step("필요 태그", () -> {
            calls.add("run");
            return DONE;
        }, () -> {
            calls.add("pending");
            return 0;
        });

        new DailyAiJob(List.of(s), alert, 100).run();

        assertEquals(List.of("run", "pending"), calls);
    }

    @Test
    void 앞_실행이_끝나지_않았으면_다시_시작하지_않는다() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<String> runs = new ArrayList<>();
        DailyAiJob.Step slow = new DailyAiJob.Step("필요 태그", () -> {
            synchronized (runs) {
                runs.add("run");
            }
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return DONE;
        }, () -> 0);
        DailyAiJob job = new DailyAiJob(List.of(slow), alert, 100);

        job.trigger();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        job.trigger();
        release.countDown();
        Thread.sleep(200);

        synchronized (runs) {
            assertEquals(1, runs.size(), "겹친 두 번째 시작은 건너뛴다");
        }
    }
}
