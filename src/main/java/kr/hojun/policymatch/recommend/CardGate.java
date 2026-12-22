package kr.hojun.policymatch.recommend;

import kr.hojun.policymatch.card.CardStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 카드로 추천할 준비가 됐는가. 대상 정책의 카드가 충분히(기본 95%) 만들어지기 전에는 닫혀 있고, 그동안 추천은 기존 방식으로 동작한다.
 *
 * 배포와 배치 사이에 빈 시간이 있어도 결과가 0건이 되지 않게 하는 장치다. 배치가 끝나면 저절로 열린다(재시작 필요 없음).
 *
 * 배경: docs/decisions.md D-054
 */
@Component
class CardGate {

    private static final Logger log = LoggerFactory.getLogger(CardGate.class);
    private static final long TTL_NANOS = 60_000_000_000L;

    private final CardStore store;
    private final double minCoverage;
    private volatile State state;

    CardGate(CardStore store, @Value("${card.min-coverage:0.95}") double minCoverage) {
        this.store = store;
        this.minCoverage = minCoverage;
    }

    boolean open() {
        State s = state;
        long now = System.nanoTime();
        if (s == null || now - s.at() > TTL_NANOS) {
            double coverage = store.coverage();
            boolean open = coverage >= minCoverage;
            if (s == null || s.open() != open) {
                log.info("정책 카드 추천 {} — 카드 준비 {}% (기준 {}%)", open ? "켜짐" : "꺼짐(기존 방식)",
                        Math.round(coverage * 1000) / 10.0, Math.round(minCoverage * 1000) / 10.0);
            }
            s = new State(open, now);
            state = s;
        }
        return s.open();
    }

    private record State(boolean open, long at) {
    }
}
