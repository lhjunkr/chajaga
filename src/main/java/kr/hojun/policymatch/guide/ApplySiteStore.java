package kr.hojun.policymatch.guide;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 링크 호스트로 신청 사이트 템플릿을 찾는다.
 *
 * 호스트가 domain 과 같거나 '.' + domain 으로 끝나면 맞고, 여러 개가 맞으면 가장 긴 domain 이 이긴다.
 * 예) youth.seoul.go.kr 은 go.kr(일반형)보다 긴 youth.seoul.go.kr 에 맞는다.
 *
 * 배경: docs/decisions.md D-045
 */
@Repository
public class ApplySiteStore {

    static final String RESOLVE = """
            SELECT s.code, s.name, s.role, s.login_hint, s.search_hint, s.common_cautions,
                   s.reviewed_at IS NOT NULL AS reviewed
            FROM apply_site_domain d JOIN apply_site s ON s.id = d.site_id
            WHERE ? = d.domain OR ? LIKE CONCAT('%.', d.domain)
            ORDER BY CHAR_LENGTH(d.domain) DESC LIMIT 1""";

    private final JdbcTemplate jdbc;

    public ApplySiteStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 가장 길게 맞은 사이트. 사람이 확인하지 않은 템플릿도 돌려주므로 화면에 쓰기 전에 reviewed 를 본다. */
    public Optional<ApplySite> resolve(String host) {
        return jdbc.query(RESOLVE, (rs, i) -> new ApplySite(
                rs.getString("code"), rs.getString("name"), ApplySite.Role.valueOf(rs.getString("role")),
                rs.getString("login_hint"), rs.getString("search_hint"), rs.getString("common_cautions"),
                rs.getBoolean("reviewed")), host, host).stream().findFirst();
    }
}
