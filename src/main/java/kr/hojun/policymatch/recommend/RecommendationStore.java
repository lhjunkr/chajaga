package kr.hojun.policymatch.recommend;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.match.MatchedPolicy;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 추천에 필요한 값 읽기. 가이드 값은 검증을 통과했고(PASS) 칸 · 출처 스위치가 둘 다 켜진 것만 쓴다.
 *
 * 배경: docs/decisions.md D-040 · D-041 · D-044
 */
@Repository
class RecommendationStore {

    /** 가이드가 없는 정책도 후보에 남도록 LEFT JOIN 한다. */
    private static final String DETAILS = """
            SELECT p.id, p.source, p.supervising_org,
                   COALESCE(TRIM(p.apply_method), '') <> '' AS has_method,
                   JSON_EXTRACT(m.value_json, '$.values') AS modes,
                   JSON_VALUE(b.value_json, '$.annual_krw' RETURNING SIGNED) AS annual_krw
            FROM policy p
            LEFT JOIN guide g ON g.policy_id = p.id AND g.status = 'READY'
            LEFT JOIN guide_field m ON m.guide_id = g.id AND m.field = 'apply_mode'
                 AND m.status = 'PASS' AND m.review_status <> 'REJECTED'
            LEFT JOIN guide_field b ON b.guide_id = g.id AND b.field = 'benefit_amount'
                 AND b.status = 'PASS' AND b.review_status <> 'REJECTED'
            WHERE p.id IN (:ids)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    RecommendationStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 매칭 결과에 가이드 값을 붙인다. 순서는 매칭 결과 그대로다. */
    List<Candidate> candidates(List<MatchedPolicy> policies) {
        if (policies.isEmpty()) {
            return List.of();
        }
        Set<String> on = new HashSet<>(jdbc.queryForList(
                "SELECT scope FROM display_switch WHERE enabled = TRUE", Map.of(), String.class));
        Map<Long, Detail> details = new HashMap<>();
        jdbc.query(DETAILS, new MapSqlParameterSource("ids", policies.stream().map(MatchedPolicy::id).toList()),
                (RowCallbackHandler) rs -> {
                    boolean source = on.contains("source:" + rs.getString("source"));
                    details.put(rs.getLong("id"), new Detail(
                            rs.getString("supervising_org"),
                            source && on.contains("field:apply_mode") ? modes(rs.getString("modes")) : Set.of(),
                            source && on.contains("field:benefit_amount") ? rs.getObject("annual_krw", Long.class) : null,
                            rs.getBoolean("has_method")));
                });
        // 캐시된 매칭 결과가 만들어진 뒤 지워진 정책이면 details 에 없다 → 뺀다
        return policies.stream().filter(p -> details.containsKey(p.id())).map(p -> {
            Detail d = details.get(p.id());
            return new Candidate(p, d.org(), d.modes(), d.annualKrw(), d.hasMethod());
        }).toList();
    }

    /** 사람이 확인한 관계 전부. 수십 행이라 후보로 거르지 않고 한 번에 읽는다. */
    List<Relation> relations() {
        return jdbc.query("SELECT policy_a, policy_b, relation FROM policy_relation WHERE confirmed = TRUE", (rs, i) ->
                new Relation(rs.getLong(1), rs.getLong(2), Relation.Type.valueOf(rs.getString(3))));
    }

    String applyMethod(long id) {
        return jdbc.queryForObject("SELECT apply_method FROM policy WHERE id = :id", Map.of("id", id), String.class);
    }

    /** ["ONLINE","OFFLINE"] → enum. 검증기를 통과한 값이라 enum 이름만 들어 있다. */
    static Set<ApplyMode> modes(String json) {
        Set<ApplyMode> modes = EnumSet.noneOf(ApplyMode.class);
        if (json != null) {
            for (ApplyMode m : ApplyMode.values()) {
                if (json.contains("\"" + m.name() + "\"")) {
                    modes.add(m);
                }
            }
        }
        return modes;
    }

    private record Detail(String org, Set<ApplyMode> modes, Long annualKrw, boolean hasMethod) {
    }

    /** 채용 공고의 고용형태. 정규화가 지원 내용에 "고용형태: 정규직"처럼 적어 둔 줄을 읽는다. 없으면 담지 않는다. */
    Map<Long, String> employment(List<Long> ids) {
        Map<Long, String> out = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.query("SELECT id, LEFT(support_content, 200) AS head FROM policy WHERE id IN (:ids) AND source IN ('alio', 'cleaneye')",
                    new MapSqlParameterSource("ids", ids), (RowCallbackHandler) rs -> {
                        String head = rs.getString("head");
                        Matcher m = EMPLOYMENT.matcher(head == null ? "" : head);
                        if (m.find()) {
                            out.put(rs.getLong("id"), m.group(1).strip());
                        }
                    });
        }
        return out;
    }

    private static final Pattern EMPLOYMENT = Pattern.compile("고용형태: ([^\\n|]{1,40})");
}
