package kr.hojun.policymatch.journey;

import java.time.LocalDateTime;

/** 여정 한 건 (V19 journey). */
public record Journey(long id, long memberId, long policyId, JourneyState state, Eligibility eligibility,
                      LocalDateTime submittedAt) {
}
