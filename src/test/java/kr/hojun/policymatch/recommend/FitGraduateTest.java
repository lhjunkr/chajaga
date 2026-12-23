package kr.hojun.policymatch.recommend;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 대학원생 전용 정책과 대학생이 적은 문장을 가르는 규칙. */
class FitGraduateTest {

    @ParameterizedTest
    @ValueSource(strings = {"이공계 전일제 대학원생", "참여 대학원생", "반도체 분야 석·박사 과정 학생", "석·박사생", "교통대 석·박사",
            "석사 또는 박사 학위 소지 청년", "지원 대학원 소속 재학생"})
    void 대학원생만_받는_대상(String target) {
        assertTrue(Fit.graduateOnly(target));
    }

    @ParameterizedTest
    @ValueSource(strings = {"이공계 대학(원)생", "AI 대학원생 및 학부생", "국내외 대학생(3-4학년) 또는 대학원생", "대학생과 대학원생, 졸업생",
            "대학원생 및 취업준비생 등 청년", "대학원생 등 학생", "석사 이상 혹은 준조사원 자격 보유자", "석사과정 입학 예정자", "대학생", "청년", "학사학위 취득예정자"})
    void 대학생도_되는_대상(String target) {
        assertFalse(Fit.graduateOnly(target));
    }

    @ParameterizedTest
    @ValueSource(strings = {"대학교 4학년이에요", "대학생인데 돈이 부족해요", "3학년이에요"})
    void 대학생이_적은_문장(String sentence) {
        assertTrue(Fit.undergraduate(sentence));
    }

    @ParameterizedTest
    @ValueSource(strings = {"대학원 1학년이에요", "대학교 졸업하고 석사 과정이에요", "생활비가 부족해요", ""})
    void 대학생이라고_볼_수_없는_문장(String sentence) {
        assertFalse(Fit.undergraduate(sentence));
    }
}
