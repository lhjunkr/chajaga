package kr.hojun.policymatch.question;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 기준 중위소득(V24). 원문의 "중위소득 60%"를 가구원 수별 월 금액으로 보여 주는 데 쓴다.
 * 오늘의 연도를 쓰고, 그 해 값이 아직 없으면 가장 최근 해를 쓴다. 화면이 연도 · 출처를 함께 보인다.
 *
 * 배경: docs/decisions.md D-055
 */
@Repository
public class MedianIncomeStore {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcTemplate jdbc;

    MedianIncomeStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<MedianIncome> current() {
        return of(LocalDate.now(SEOUL).getYear());
    }

    Optional<MedianIncome> of(int year) {
        List<MedianIncome> rows = jdbc.query("""
                SELECT income_year, monthly_krw, source_name, source_url FROM median_income
                WHERE income_year = (SELECT MAX(income_year) FROM median_income WHERE income_year <= ?) ORDER BY household_size""",
                (rs, i) -> new MedianIncome(rs.getInt(1), List.of(rs.getInt(2)), rs.getString(3), rs.getString(4)), year);
        return rows.isEmpty() ? Optional.empty() : Optional.of(new MedianIncome(rows.get(0).year(),
                rows.stream().map(r -> r.monthly().get(0)).toList(), rows.get(0).sourceName(), rows.get(0).sourceUrl()));
    }

    /** @param monthly 1인 가구부터 차례로 월 금액(원) */
    public record MedianIncome(int year, List<Integer> monthly, String sourceName, String sourceUrl) {
    }
}
