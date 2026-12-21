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

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 상태 8개 × 8개 = 64칸을 모두 본다. 표에 없는 전이는 전부 금지다 (D-047). */
class JourneyStateTest {

    static final Map<JourneyState, Set<JourneyState>> ALLOWED = Map.of(
            SELECTED, Set.of(CHECKED, STOPPED),
            CHECKED, Set.of(PREPARED, MOVED, STOPPED),
            PREPARED, Set.of(MOVED, STOPPED),
            MOVED, Set.of(PREPARED, SUBMITTED, STOPPED),
            SUBMITTED, Set.of(MOVED, APPROVED, REJECTED),
            APPROVED, Set.of(),
            REJECTED, Set.of(),
            STOPPED, Set.of(SELECTED));

    @Test
    void 허용_전이_14개만_되고_나머지_50개는_막는다() {
        int allowed = 0;
        for (JourneyState from : JourneyState.values()) {
            for (JourneyState to : JourneyState.values()) {
                boolean expected = ALLOWED.get(from).contains(to);
                assertEquals(expected, from.canMoveTo(to), from + " → " + to);
                allowed += expected ? 1 : 0;
            }
        }
        assertEquals(14, allowed);
    }
}
