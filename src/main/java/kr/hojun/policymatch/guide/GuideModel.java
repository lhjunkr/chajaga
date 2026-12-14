package kr.hojun.policymatch.guide;

/**
 * 가이드 추출 모델 호출 1건. 운영은 GeminiClient, 테스트는 가짜(유료 호출 없이 배치 · 저장 · 재시도를 확인).
 */
public interface GuideModel {

    GeminiResult generate(GeminiRequest request);

    /** 키가 없으면 false — 배치를 시작하지 않는다. */
    default boolean enabled() {
        return true;
    }
}
