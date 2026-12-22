package kr.hojun.policymatch.recommend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 문장 가리기 · 민감한 낱말 (D-052). 화면(start.js mask)도 같은 규칙이다. */
class SentencePrivacyTest {

    @Test
    void 전화번호_이메일_주민번호를_가린다() {
        assertEquals("연락은 [전화번호] 로", SentencePrivacy.mask("연락은 010-1234-5678 로"));
        assertEquals("[전화번호] 이요", SentencePrivacy.mask("01012345678 이요"));
        assertEquals("[전화번호]", SentencePrivacy.mask("+82 10 1234 5678"));
        assertEquals("[전화번호]", SentencePrivacy.mask("02)123-4567"));
        assertEquals("메일 [이메일] 로", SentencePrivacy.mask("메일 a.b_c@x.co.kr 로"));
        assertEquals("번호 [주민번호]", SentencePrivacy.mask("번호 900101-1234567"));
        assertEquals("번호 [주민번호]", SentencePrivacy.mask("번호 9001011234567"));
    }

    @Test
    void 금액_연도_나이는_그대로_둔다() {
        String s = "2026년에 25살이고 월 20만원 월세, 보증금 1000만원";
        assertEquals(s, SentencePrivacy.mask(s));
    }

    @Test
    void 건강_마음_임신_낱말은_민감하다() {
        assertTrue(SentencePrivacy.sensitive("요즘 우울 해서 상담 받고 싶어요"));
        assertTrue(SentencePrivacy.sensitive("병원비가 걱정돼요"));
        assertTrue(SentencePrivacy.sensitive("임신 준비 중이에요"));
        assertFalse(SentencePrivacy.sensitive("취업 상담을 받고 싶어요"));
        assertFalse(SentencePrivacy.sensitive("월세가 부담돼요"));
    }

    @Test
    void 앞뒤_낱말이_붙어_생긴_글자는_민감한_낱말로_보지_않는다() {
        assertFalse(SentencePrivacy.sensitive("혼자 살고 있는데 월세가 부담돼요"));
        assertFalse(SentencePrivacy.sensitive("혼자살아요"));
        assertTrue(SentencePrivacy.sensitive("자살 생각이 들어요"));
        assertTrue(SentencePrivacy.sensitive("느린 학습자예요"));
    }
}
