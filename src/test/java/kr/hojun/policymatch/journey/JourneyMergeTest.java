package kr.hojun.policymatch.journey;

import static kr.hojun.policymatch.journey.JourneyState.APPROVED;
import static kr.hojun.policymatch.journey.JourneyState.CHECKED;
import static kr.hojun.policymatch.journey.JourneyState.MOVED;
import static kr.hojun.policymatch.journey.JourneyState.PREPARED;
import static kr.hojun.policymatch.journey.JourneyState.REJECTED;
import static kr.hojun.policymatch.journey.JourneyState.SELECTED;
import static kr.hojun.policymatch.journey.JourneyState.STOPPED;
import static kr.hojun.policymatch.journey.JourneyState.SUBMITTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 합칠 때 밟는 길은 허용 전이로만 이뤄진다 (D-048). */
class JourneyMergeTest {

    @Test
    void 가장_짧은_허용_경로를_찾는다() {
        assertEquals(List.of(CHECKED, MOVED, SUBMITTED), JourneyMerge.path(SELECTED, SUBMITTED));
        assertEquals(List.of(CHECKED, PREPARED), JourneyMerge.path(SELECTED, PREPARED));
        assertEquals(List.of(SELECTED, CHECKED), JourneyMerge.path(STOPPED, CHECKED));
        assertEquals(List.of(STOPPED), JourneyMerge.path(SELECTED, STOPPED));
        assertEquals(List.of(), JourneyMerge.path(SELECTED, SELECTED));
        assertEquals(List.of(), JourneyMerge.path(APPROVED, REJECTED), "끝난 여정에서는 나갈 수 없다");
    }

    @Test
    void 모든_경로의_걸음이_허용_전이다() {
        for (JourneyState from : JourneyState.values()) {
            for (JourneyState to : JourneyState.values()) {
                JourneyState at = from;
                for (JourneyState step : JourneyMerge.path(from, to)) {
                    assertTrue(at.canMoveTo(step), at + " → " + step);
                    at = step;
                }
            }
        }
    }
}
