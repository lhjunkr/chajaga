package kr.hojun.policymatch.question;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import kr.hojun.policymatch.question.MedianIncomeStore.MedianIncome;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 기준 중위소득: 그 해 값, 없으면 가장 최근 해. 연도와 출처가 함께 나간다 (D-055). */
@SpringBootTest
class MedianIncomeStoreTest {

    @Autowired MedianIncomeStore store;

    @Test
    void 해마다_다른_값을_쓰고_아직_없는_해는_가장_최근_값을_쓴다() {
        MedianIncome now = store.of(2026).orElseThrow();
        MedianIncome next = store.of(2027).orElseThrow();
        assertEquals(2026, now.year());
        assertEquals(7, now.monthly().size());
        assertTrue(next.monthly().get(0) > now.monthly().get(0));
        assertEquals(2027, store.of(2030).orElseThrow().year());
        assertTrue(store.of(2020).isEmpty(), "없는 옛 해를 지어내지 않는다");
        assertTrue(now.sourceUrl().startsWith("https://www.mohw.go.kr/"), now.sourceUrl());
    }
}
