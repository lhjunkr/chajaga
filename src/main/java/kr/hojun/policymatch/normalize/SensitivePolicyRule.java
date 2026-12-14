package kr.hojun.policymatch.normalize;

import kr.hojun.policymatch.batch.PolicyDataChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * D-041 규칙 4: 건강 · 심리 관련 정책(policy.is_sensitive)을 정한다. TRUE 인 정책은 여정 · 즐겨찾기를 서버에 저장하지 않는다(12/16).
 *
 * 기준(12/10 측정 · docs/guide-pipeline.md §4)
 *  - 온통청년 · 창업 · 주거: '건강' 칩(welfare.health) 또는 제목 키워드 16개
 *  - 채용(잡알리오 · 클린아이): 제목의 '장애인'만. '진료 · 심리 · 정신건강'은 채용 공고에서 지원자의 건강이 아니라
 *    하는 일(진료전담교수 · 정신건강복지센터 직원)이라 오탐. '장애인 전형'은 지원 사실만으로 장애 여부가 드러나므로 정탐.
 *  - 넓게 잡는다: 오탐의 대가는 그 정책의 진행 기록이 브라우저에만 남는 것뿐이다.
 *
 * 정규화기 5개를 고치지 않고 SQL 한 문장으로 계산한다: 칩은 정규화가 끝나야 policy_category 에 들어가므로
 * 정규화가 끝난 뒤(PolicyDataChangedEvent, 커밋 이후)와 앱 기동 때(V17 직후 첫 값) 다시 계산한다. 5천여 행 · 1초 안쪽.
 */
@Component
public class SensitivePolicyRule {

    private static final Logger log = LoggerFactory.getLogger(SensitivePolicyRule.class);

    static final String KEYWORDS = "심리|마음건강|마음투자|마음돌봄|정신건강|정신질환|우울|중독|자살|치료|의료비|의료급여|진료|건강검진|난임|장애인";
    static final String RECRUIT_KEYWORDS = "장애인";
    static final String HEALTH_CHIP = "welfare.health";

    private static final String UPDATE = """
            UPDATE policy p
            SET p.is_sensitive = COALESCE(CASE
                    WHEN p.source IN ('alio', 'cleaneye') THEN p.title REGEXP ?
                    ELSE p.title REGEXP ?
                         OR EXISTS (SELECT 1 FROM policy_category c
                                    WHERE c.policy_id = p.id AND c.category_code = ?)
                END, FALSE)
            """;

    private final JdbcTemplate jdbc;

    public SensitivePolicyRule(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 모든 정책의 is_sensitive 를 다시 계산하고 TRUE 인 활성 정책 수를 돌려준다. */
    public int refresh() {
        jdbc.update(UPDATE, RECRUIT_KEYWORDS, KEYWORDS, HEALTH_CHIP);
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM policy WHERE is_sensitive = TRUE AND active = TRUE", Integer.class);
        return n == null ? 0 : n;
    }

    @EventListener
    public void onPolicyDataChanged(PolicyDataChangedEvent event) {
        log.info("민감 정책 다시 계산(정규화 {}) — 활성 중 {}건", event.source().code(), refresh());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        log.info("민감 정책 계산(기동) — 활성 중 {}건", refresh());
    }
}
