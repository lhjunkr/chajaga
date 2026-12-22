package kr.hojun.policymatch.need;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.guide.GuideText;

/**
 * 태그 배치에 보낼 정책 글. 가이드 입력(GuideInput)보다 칸이 적고 칸마다 길이를 자른다 —
 * 태그 · 한 줄 요약은 '무엇을 주는가'만 알면 되므로 서류 · 신청 방법은 보내지 않는다(입력 토큰 = 비용).
 *
 * 공개 원문만 담는다. 사용자 입력이 들어갈 길이 없다.
 *
 * 배경: docs/decisions.md D-052
 */
public final class NeedInput {

    /** 칸(policy 칼럼) · AI 가 보는 이름 · 최대 글자 수. */
    public static final List<Field> FIELDS = List.of(
            new Field("title", "제목", 200),
            new Field("supervising_org", "주관 기관", 100),
            new Field("category_medium", "분류", 100),
            new Field("description", "정책 설명", 600),
            new Field("support_content", "지원 내용", 800),
            new Field("extra_qualification", "추가 자격", 300));

    private NeedInput() {
    }

    public static String build(Map<String, String> columns) {
        List<String> blocks = new ArrayList<>();
        for (Field f : FIELDS) {
            String value = GuideText.aiInput(columns.get(f.column()));
            if (value == null || value.strip().length() < 2) {
                continue;
            }
            value = value.strip();
            if (value.length() > f.max()) {
                value = value.substring(0, f.max()) + "…";
            }
            blocks.add("[" + f.label() + "]\n" + value);
        }
        return String.join("\n\n", blocks);
    }

    public record Field(String column, String label, int max) {
    }
}
