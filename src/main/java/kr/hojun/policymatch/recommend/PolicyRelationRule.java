package kr.hojun.policymatch.recommend;

import kr.hojun.policymatch.batch.PolicyDataChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 사람이 확인한 중복 불가 규칙(docs/guide-dictionary/conflicts.tsv)을 policy_relation 에 연결한다.
 *
 * 온통청년은 같은 사업도 해마다 새 정책 번호로 올린다. 번호를 고정하면 다음 해에 끊어지므로
 * 제목 · 주관 기관으로 찾고, 정규화가 끝날 때와 앱 기동 때 새로 생긴 쌍만 더한다.
 * 이미 있는 행은 건드리지 않아 관리자가 confirmed 를 꺼 두면 그대로 유지된다.
 *
 * 자치구 청년월세(seoul_rent_x_gu_rent)는 사업 이름이 제각각이라 자동으로 찾지 않는다. 사람이 정책 번호로 넣는다.
 *
 * 배경: docs/decisions.md D-046
 */
@Component
public class PolicyRelationRule {

    private static final Logger log = LoggerFactory.getLogger(PolicyRelationRule.class);

    private static final String SEOUL_RENT =
            "a.supervising_org LIKE '서울특별시%' AND a.title REGEXP '청년 ?월세'";

    private static final String LINK = """
            INSERT INTO policy_relation (policy_a, policy_b, relation, origin, evidence, confirmed)
            SELECT a.id, b.id, 'EXCLUSIVE', 'HUMAN', ?, TRUE
            FROM policy a JOIN policy b ON b.source = 'youth' AND b.id <> a.id AND (%s)
            WHERE a.source = 'youth' AND a.active = TRUE AND b.active = TRUE AND %s
              AND NOT EXISTS (SELECT 1 FROM policy_relation r
                              WHERE r.policy_a = a.id AND r.policy_b = b.id AND r.relation = 'EXCLUSIVE')
            """;

    private static final String EVIDENCE = "https://housing.seoul.go.kr/site/main/content/sh01_060513 — ";

    private final JdbcTemplate jdbc;

    public PolicyRelationRule(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 새로 연결한 쌍의 수. */
    public int link() {
        int molit = jdbc.update(LINK.formatted(
                        "b.supervising_org LIKE '국토교통부%' AND b.title REGEXP '청년 ?월세'", SEOUL_RENT),
                EVIDENCE + "국토교통부 청년월세 특별지원금을 수혜 중인 사람은 지원 불가");
        int allowance = jdbc.update(LINK.formatted(
                        "(b.supervising_org LIKE '서울특별시%' OR b.title LIKE '서울%') AND b.title LIKE '%청년수당%'", SEOUL_RENT),
                EVIDENCE + "서울시 청년수당을 받고 있는 사람은 지원 불가");
        return molit + allowance;
    }

    @EventListener
    public void onPolicyDataChanged(PolicyDataChangedEvent event) {
        log.info("중복 불가 규칙 연결(정규화 {}) — 새로 {}쌍", event.source().code(), link());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        log.info("중복 불가 규칙 연결(기동) — 새로 {}쌍", link());
    }
}
