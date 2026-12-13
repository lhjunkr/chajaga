package kr.hojun.policymatch.guide;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 정책 1건의 검증 결과 (D-039 ②). 12/14 배치가 guide_field 에 칸마다 status 를 저장하는 데 쓴다.
 *
 * @param formatErrors 형식 오류(비어 있지 않으면 13칸 모두 FAIL_FORMAT)
 * @param fields       칸 → 판정
 * @param reasons      칸 → 걸린 사유 전부(대표 판정 외에 다른 사유도 있으면 함께, 관리자 화면 · 프롬프트 개선용)
 */
public record GuideValidation(List<String> formatErrors, Map<GuideField, FieldStatus> fields,
                              Map<GuideField, List<FieldStatus>> reasons) {

    public GuideValidation {
        formatErrors = List.copyOf(formatErrors);
        Map<GuideField, FieldStatus> f = new EnumMap<>(GuideField.class);
        f.putAll(fields);
        Map<GuideField, List<FieldStatus>> r = new EnumMap<>(GuideField.class);
        reasons.forEach((k, v) -> r.put(k, List.copyOf(v)));
        fields = Collections.unmodifiableMap(f);
        reasons = Collections.unmodifiableMap(r);
    }

    public boolean formatOk() {
        return formatErrors.isEmpty();
    }

    public FieldStatus status(GuideField field) {
        return fields.get(field);
    }
}
