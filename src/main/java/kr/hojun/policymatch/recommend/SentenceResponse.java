package kr.hojun.policymatch.recommend;

import java.util.List;

/**
 * 문장으로 찾기 응답. 받은 문장은 돌려주지 않는다(화면이 이미 가지고 있음).
 *
 * @param mode       AI = 3단계까지 AI 가 골랐음 · TAGS = 태그 결과로 대체(시간 초과 · 실패 · AI 를 부르지 않음)
 * @param route      AI · SENSITIVE(민감한 낱말이라 AI 에 보내지 않음) · DISABLED(키 없음) · QUOTA(하루 한도 초과)
 * @param tagSource  AI · KEYWORD — 1단계 태그를 누가 뽑았는가
 * @param candidates 자격과 태그가 모두 맞는 정책 수
 */
public record SentenceResponse(String mode, String route, String tagSource, List<Tag> tags, int candidates,
                               List<Pick> items) {

    public record Tag(String code, String label) {
    }

    /** @param reason AI 가 쓴 고른 이유. 태그 결과로 대체했으면 null */
    public record Pick(RecommendationResponse.Item policy, String reason) {
    }
}
