package kr.hojun.policymatch.member;

import java.time.LocalDate;
import java.util.Optional;
import kr.hojun.policymatch.match.MatchRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 회원이 저장한 검색 조건(member_profile). 회원당 한 행이고 탈퇴하면 함께 지워진다 (D-048). */
@Repository
public class MemberProfileStore {

    /** @param updatedOn 마지막으로 저장한 날. 해가 바뀌었으면 화면이 나이를 다시 묻는다 */
    public record Profile(int age, String sido, Long income, String job, LocalDate updatedOn) {
    }

    private final JdbcTemplate jdbc;

    public MemberProfileStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Profile> find(long memberId) {
        return jdbc.query("SELECT age, sido, income, job, updated_at FROM member_profile WHERE member_id = ?", (rs, i) ->
                new Profile(rs.getInt("age"), rs.getString("sido"), rs.getObject("income", Long.class), rs.getString("job"),
                        rs.getTimestamp("updated_at").toLocalDateTime().toLocalDate()), memberId).stream().findFirst();
    }

    /** 통째로 바꾼다. 값이 그대로여도 updated_at 을 새로 적어 '다시 확인했음'을 남긴다. */
    public void save(long memberId, MatchRequest r) {
        jdbc.update("""
                INSERT INTO member_profile (member_id, age, sido, income, job) VALUES (?, ?, ?, ?, ?) AS n
                ON DUPLICATE KEY UPDATE age = n.age, sido = n.sido, income = n.income, job = n.job, updated_at = NOW()""",
                memberId, r.age(), r.sido(), r.income(), r.job());
    }

    public void delete(long memberId) {
        jdbc.update("DELETE FROM member_profile WHERE member_id = ?", memberId);
    }
}
