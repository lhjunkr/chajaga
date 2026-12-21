package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V18 신청 사이트 템플릿 (12/14분 · 12/21, D-045). 실제 DB 로 두 가지를 본다.
 * ① DB 의 템플릿이 원본 TSV 와 같은지 — TSV 를 고치고 새 V 파일을 만들지 않으면 여기서 실패한다.
 * ② 사이트 찾기 규칙(12/15 경로 판정에서 쓸 SQL): 호스트가 domain 과 같거나 '.' + domain 으로 끝나면 맞고, 가장 긴 domain 이 이긴다.
 */
@SpringBootTest
class ApplySiteMigrationTest {

    static final Path TSV = Path.of("docs/guide-dictionary/apply-sites.tsv");

    static final String RESOLVE = """
            SELECT s.code FROM apply_site_domain d JOIN apply_site s ON s.id = d.site_id
            WHERE ? = d.domain OR ? LIKE CONCAT('%.', d.domain)
            ORDER BY CHAR_LENGTH(d.domain) DESC LIMIT 1""";

    @Autowired JdbcTemplate jdbc;

    record Site(String role, Set<String> domains, boolean reviewed) {
    }

    static Map<String, Site> fromTsv() throws IOException {
        List<String> lines = Files.readAllLines(TSV, StandardCharsets.UTF_8);
        List<String> header = List.of(lines.get(0).split("\t", -1));
        int code = header.indexOf("code");
        int role = header.indexOf("role");
        int domains = header.indexOf("domains");
        int checked = header.indexOf("checked");
        Map<String, Site> sites = new TreeMap<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) {
                continue;
            }
            String[] c = line.split("\t", -1);
            Set<String> ds = new TreeSet<>(List.of(c[domains].toLowerCase().split("\\|")));
            sites.put(c[code], new Site(c[role], ds, c[checked].matches(".*\\d{1,2}/\\d{1,2}.*")));
        }
        return sites;
    }

    Map<String, Site> fromDb() {
        Map<String, Site> sites = new TreeMap<>();
        jdbc.query("SELECT code, role, reviewed_at IS NOT NULL AS reviewed FROM apply_site", rs -> {
            sites.put(rs.getString("code"), new Site(rs.getString("role"), new TreeSet<>(), rs.getBoolean("reviewed")));
        });
        jdbc.query("SELECT s.code, d.domain FROM apply_site_domain d JOIN apply_site s ON s.id = d.site_id", rs -> {
            sites.get(rs.getString(1)).domains().add(rs.getString(2));
        });
        return sites;
    }

    @Test
    void DB_템플릿은_원본_TSV와_같다() throws IOException {
        Map<String, Site> expected = fromTsv();
        assertEquals(16, expected.size());
        assertEquals(expected, fromDb());
    }

    @Test
    void 가장_긴_도메인이_이긴다() {
        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("youth.seoul.go.kr", "youth_portal");   // go.kr(일반형)보다 긴 youth.seoul.go.kr
        cases.put("www.bokjiro.go.kr", "bokjiro");        // www. 가 붙어도 끝부분 일치
        cases.put("evilbokjiro.go.kr", "local_gov");      // 점 경계가 아니면 bokjiro.go.kr 가 아님
        cases.put("job.alio.go.kr", "alio");
        cases.put("www.molit.go.kr", "local_gov");        // 중앙 부처도 일반형이 받음
        cases.put("www.gov.kr", "gov24");
        cases.put("plus.gov.kr", "gov24");
        cases.put("apply.lh.or.kr", "lh");
        cases.forEach((host, site) -> assertEquals(site, jdbc.queryForObject(RESOLVE, String.class, host, host), host));
    }

    @Test
    void 맞는_사이트가_없으면_빈_결과() {
        assertTrue(jdbc.queryForList(RESOLVE, String.class, "example.com", "example.com").isEmpty());
        assertTrue(jdbc.queryForList(RESOLVE, String.class, "www.lh.or.kr", "www.lh.or.kr").isEmpty());
    }
}
