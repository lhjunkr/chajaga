package kr.hojun.policymatch.guide;

import java.time.Duration;

/**
 * 가이드 추출 모델 호출 1건. 운영은 GeminiClient, 테스트는 가짜(유료 호출 없이 배치 · 저장 · 재시도를 확인).
 */
public interface GuideModel {

    GeminiResult generate(GeminiRequest request);

    /** 사용자가 기다리는 호출: 응답이 timeout 안에 오지 않으면 GeminiException(0). 기본 구현은 시간 제한이 없다(테스트 가짜). */
    default GeminiResult generate(GeminiRequest request, Duration timeout) {
        return generate(request);
    }

    /** 키가 없으면 false — 배치를 시작하지 않는다. */
    default boolean enabled() {
        return true;
    }
}
