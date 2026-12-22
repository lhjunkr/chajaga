package kr.hojun.policymatch.card;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.guide.GuideText;

/**
 * 카드 배치에 보낼 정책 글. 필요 태그 입력(NeedInput)보다 자격 쪽이 길다 — 누가 신청할 수 있는지는 추가 자격 · 유의사항에 적혀 있다.
 * 공개 원문만 담는다. 사용자 입력이 들어갈 길이 없다.
 *
 * 배경: docs/decisions.md D-054
 */
public final class CardInput {

    public static final List<Field> FIELDS = List.of(
            new Field("title", "제목", 200),
            new Field("supervising_org", "주관 기관", 100),
            new Field("category_medium", "분류", 100),
            new Field("description", "정책 설명", 700),
            new Field("support_content", "지원 내용", 1200),
            new Field("extra_qualification", "추가 자격", 800),
            new Field("earn_etc_cn", "소득 조건", 200),
            new Field("etc_matters", "기타 사항", 300));

    private CardInput() {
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
