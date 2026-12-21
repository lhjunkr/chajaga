package kr.hojun.policymatch.journey;

/** 자격 확인 결과. '탈락'은 일부러 두지 않는다: AI 가 뽑은 제외 조건은 틀릴 수 있어 경고까지만 하고, 그만둘지는 사용자가 정한다 (D-039). */
public enum Eligibility {
    CLEAR,
    WARNED
}
