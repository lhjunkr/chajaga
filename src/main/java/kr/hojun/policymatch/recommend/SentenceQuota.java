package kr.hojun.policymatch.recommend;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 문장으로 찾기가 AI 를 부르는 하루(한국 날짜) 횟수 상한. 넘으면 그날은 낱말 규칙으로만 찾는다(요금 상한).
 * 서버가 한 대라 메모리에 센다. 앱을 다시 띄우면 0 부터 다시 센다.
 *
 * 배경: docs/decisions.md D-052
 */
@Component
public class SentenceQuota {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final int dailyLimit;
    private final Clock clock;
    private LocalDate day;
    private int used;

    @Autowired
    public SentenceQuota(@Value("${sentence.daily-ai-limit:2000}") int dailyLimit) {
        this(dailyLimit, Clock.systemUTC());
    }

    SentenceQuota(int dailyLimit, Clock clock) {
        this.dailyLimit = dailyLimit;
        this.clock = clock;
    }

    public synchronized boolean tryAcquire() {
        LocalDate today = LocalDate.now(clock.withZone(SEOUL));
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
        if (used >= dailyLimit) {
            return false;
        }
        used++;
        return true;
    }

    public synchronized int used() {
        return used;
    }
}
