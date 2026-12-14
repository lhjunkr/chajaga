package kr.hojun.policymatch.normalize;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-041 규칙 4 민감 정책 계산 (12/14, V17 policy.is_sensitive). 끝나면 롤백된다.
 */
@SpringBootTest
@Transactional
class SensitivePolicyRuleTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired SensitivePolicyRule rule;

    long policy(String source, String no, String title) {
        jdbc.update("INSERT INTO policy (source, policy_no, title) VALUES (?, ?, ?)", source, no, title);
        return jdbc.queryForObject("SELECT id FROM policy WHERE source = ? AND policy_no = ?", Long.class, source, no);
    }

    boolean sensitive(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_sensitive FROM policy WHERE id = ?", Boolean.class, id));
    }

    @Test
    void 온통청년은_건강_칩이나_제목_키워드로_채용은_장애인만으로_정한다() {
        long mind = policy("youth", "T-SE1", "청년 마음건강 바우처");
        long chip = policy("youth", "T-SE2", "청년 생활 지원");
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, 'welfare.health')", chip);
        long plain = policy("youth", "T-SE3", "청년 월세 지원");
        long doctor = policy("alio", "T-SE4", "권역외상센터 진료전담교수 채용공고");
        long disabled = policy("cleaneye", "T-SE5", "2027년 제한경쟁_장애인 채용");

        rule.refresh();

        assertEquals(true, sensitive(mind));
        assertEquals(true, sensitive(chip));
        assertEquals(false, sensitive(plain));
        assertEquals(false, sensitive(doctor));     // 채용의 '진료'는 하는 일이지 지원자의 건강이 아님
        assertEquals(true, sensitive(disabled));    // 장애인 전형은 지원 사실만으로 장애 여부가 드러남
    }

    @Test
    void 제목이_바뀌어_키워드가_빠지면_다시_FALSE가_된다() {
        long id = policy("youth", "T-SE6", "청년 심리상담 지원");
        rule.refresh();
        assertEquals(true, sensitive(id));
        jdbc.update("UPDATE policy SET title = '청년 진로 상담 지원' WHERE id = ?", id);
        rule.refresh();
        assertEquals(false, sensitive(id));
    }
}
