package kr.hojun.policymatch.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import kr.hojun.policymatch.need.NeedTag;
import org.junit.jupiter.api.Test;

/** 문장에 적힌 대상(서버 낱말 규칙)과 '원하는 것 → 주는 것' 표 (D-054). */
class CardRuleTest {

    @Test
    void 특정_대상은_문장에_적혀_있을_때만_찾는다() {
        assertEquals(Set.of(), CardTarget.mentioned("취업 준비하는데 생활비가 부족해"));
        assertTrue(CardTarget.mentioned("느린 학습자인데 일자리를 찾아요").contains(CardTarget.BORDERLINE));
        assertTrue(CardTarget.mentioned("보육원에서 나와 혼자 살아요").contains(CardTarget.CARE_LEAVER));
        assertTrue(CardTarget.mentioned("혼자 아이를 키우고 있어요").contains(CardTarget.SINGLE_PARENT));
    }

    @Test
    void 부정한_말과_우연히_겹친_글자는_대상이_아니다() {
        assertFalse(CardTarget.mentioned("장애인은 아닌데 도움이 필요해요").contains(CardTarget.DISABLED));
        assertFalse(CardTarget.mentioned("비장애인이에요").contains(CardTarget.DISABLED));
        assertFalse(CardTarget.mentioned("제대로 된 일을 찾고 싶어요").contains(CardTarget.SOLDIER));
        assertFalse(CardTarget.mentioned("경북에서 살아요").contains(CardTarget.NORTH_KOREAN));
        assertFalse(CardTarget.mentioned("아이디어는 있는데 돈이 없어요").contains(CardTarget.FAMILY));
    }

    @Test
    void 필요_태그_15개_모두_표가_있다() {
        for (NeedTag t : NeedTag.values()) {
            assertNotNull(WantRule.allowed(t), t.name());
            assertFalse(WantRule.allowed(t).isEmpty(), t.name());
        }
    }

    @Test
    void 원하는_것과_주는_것이_다르면_맞지_않는다() {
        assertTrue(WantRule.fits(List.of(NeedTag.CASH), Set.of(CardKind.CASH, CardKind.COUNSEL), false));
        assertFalse(WantRule.fits(List.of(NeedTag.CASH), Set.of(CardKind.COST), false), "월세 이자 지원은 생활비가 아니다");
        assertFalse(WantRule.fits(List.of(NeedTag.RENT), Set.of(CardKind.COUNSEL), false), "계약 상담은 월세를 덜어 주지 않는다");
        assertTrue(WantRule.fits(List.of(NeedTag.RENT), Set.of(CardKind.COUNSEL), WantRule.asksCounsel("전세 사기가 걱정돼요")));
        assertFalse(WantRule.fits(List.of(NeedTag.JOB_OPENING), Set.of(CardKind.EDUCATION), false));
        assertTrue(WantRule.fits(List.of(NeedTag.CASH, NeedTag.SKILL), Set.of(CardKind.EDUCATION), false), "하나만 맞으면 된다");
    }
}
