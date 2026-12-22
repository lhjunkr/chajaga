package kr.hojun.policymatch.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 카드 근거 문장에서 나이 하한 · 거주지를 읽는 규칙. 예문은 운영 원문에서 가져왔다. */
class EvidenceLimitTest {

    @Test
    void 나이_하한과_거주지를_읽는다() {
        PolicyCard c = card("공고일('26. 5. 22.) 기준 경기도 거주하며, 도내 창업을 희망하는 만 40세 이상 중장년인 자", true);
        assertEquals(40, EvidenceLimit.minAge(c));
        assertEquals(Optional.of("경기도"), EvidenceLimit.livesIn(c));
        assertEquals(50, EvidenceLimit.minAge(card("임용 예정일(’27. 1. 19.) 기준 만 50세 이상 퇴직자*", true)));
        assertEquals(Optional.of("충청남도"), EvidenceLimit.livesIn(card("충청남도에 거주하며 로컬창업에 관심 있는 청년", true)));
    }

    @Test
    void 뜻이_갈리는_글은_읽지_않는다() {
        assertNull(EvidenceLimit.minAge(card("연령 제한 없음. 단 만 70세 이상인 사람은 지원 불가", true)));
        assertNull(EvidenceLimit.minAge(card("②~④ 체험형 청년인턴 : 만 19세 이상 34세 이하인 자", true)));
        assertNull(EvidenceLimit.minAge(card("도내 2자녀 이상 가정으로 막내 자녀가 만 18세 이하인 경우", true)));
        assertNull(EvidenceLimit.minAge(card("만 40세 이상", false)), "원문에서 확인되지 않은 근거는 쓰지 않는다");
        assertNull(EvidenceLimit.minAge(null));
        assertEquals(Optional.empty(), EvidenceLimit.livesIn(card("경북권역 내 창업 희망자(거주지 제한 없음)", true)));
    }

    private static PolicyCard card(String evidence, boolean checked) {
        return new PolicyCard(1, null, Set.of(), null, null, Set.of(CardTarget.ANYONE), null, evidence, checked, null);
    }
}
