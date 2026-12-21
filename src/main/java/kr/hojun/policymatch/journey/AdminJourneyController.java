package kr.hojun.policymatch.journey;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 회원 여정의 단계별 도달 · 막힘 (ADMIN). 비회원까지 더한 하루 횟수는 사용 지표(journey)에 있다 (D-048). */
@RestController
public class AdminJourneyController {

    private final JourneyStore journeys;

    public AdminJourneyController(JourneyStore journeys) {
        this.journeys = journeys;
    }

    @GetMapping("/api/v1/admin/journeys/summary")
    public JourneyStore.Summary summary() {
        return journeys.summary();
    }
}
