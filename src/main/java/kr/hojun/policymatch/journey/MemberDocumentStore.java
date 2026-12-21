package kr.hojun.policymatch.journey;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 회원이 준비했다고 체크한 서류.
 * 발급 · 보관 서류는 journey_id 없이 한 행이라 한 여정에서 체크하면 모든 여정에 반영되고, 해제도 같다.
 * 작성 서식(WRITE)은 정책마다 달라 그 여정에만 남긴다.
 *
 * 배경: docs/decisions.md D-042 · D-047
 */
@Repository
public class MemberDocumentStore {

    /** LOCAL_ONLY: 건강이 드러나는 서류라 서버에 두지 않는다. */
    public enum Result { OK, NO_DOCUMENT, LOCAL_ONLY }

    /** 모든 여정이 함께 쓰는 서류를 담는 키. 여정 id 는 1 부터라 겹치지 않는다. */
    static final long SHARED = 0;

    private record Doc(boolean write, boolean sensitive) {
    }

    private final JdbcTemplate jdbc;

    public MemberDocumentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Result set(long memberId, long journeyId, String code, boolean prepared) {
        List<Doc> found = jdbc.query("SELECT doc_class, is_sensitive FROM document_master WHERE code = ?",
                (rs, i) -> new Doc("WRITE".equals(rs.getString(1)), rs.getBoolean(2)), code);
        if (found.isEmpty()) {
            return Result.NO_DOCUMENT;
        }
        if (found.get(0).sensitive()) {
            return Result.LOCAL_ONLY;
        }
        Long scope = found.get(0).write() ? journeyId : null;
        if (prepared) {
            jdbc.update("""
                    INSERT INTO member_document (member_id, document_code, journey_id, prepared_on) VALUES (?, ?, ?, CURDATE())
                    ON DUPLICATE KEY UPDATE prepared_on = CURDATE()""", memberId, code, scope);
        } else {
            jdbc.update("DELETE FROM member_document WHERE member_id = ? AND document_code = ? AND journey_key = ?",
                    memberId, code, scope == null ? SHARED : scope);
        }
        return Result.OK;
    }

    /** 여정 id → 서류 코드. 함께 쓰는 서류는 {@link #SHARED} 에 있다. */
    public Map<Long, List<String>> byJourney(long memberId) {
        Map<Long, List<String>> out = new HashMap<>();
        jdbc.query("SELECT journey_key, document_code FROM member_document WHERE member_id = ? ORDER BY document_code", rs -> {
            out.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getString(2));
        }, memberId);
        return out;
    }
}
