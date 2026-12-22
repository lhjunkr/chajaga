package kr.hojun.policymatch.need;

import java.util.Map;

/** 태그를 만들 정책 1건: id · NeedInput.FIELDS 칼럼 이름 → 원문 값. */
public record NeedTarget(long policyId, Map<String, String> columns) {
}
