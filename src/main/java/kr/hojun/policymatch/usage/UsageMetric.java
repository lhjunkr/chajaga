package kr.hojun.policymatch.usage;

/**
 * 사용 지표 이름. usage_daily.metric 에 이 code 값이 들어간다.
 *
 * 배경: docs/decisions.md D-024
 */
public enum UsageMetric {
    /** 검색 성공. 세부 = 시도 코드 */
    SEARCH("search"),
    /** 결과가 0건이었던 검색. 세부 = 시도 코드 */
    SEARCH_EMPTY("search_empty"),
    /** 탭 · 칩 클릭. 세부 = 탭 · 칩 코드(all · housing · housing.rent …) */
    TAB("tab"),
    /** "신청하기"로 이동(/go/{id}). 세부 = 정책 id */
    APPLY("apply"),
    /** "참고 링크"로 이동(/go/{id}?to=ref). 세부 = 정책 id */
    REF("ref"),
    /** 예비 주소로 이동(/go/{id}?to=backup). 세부 = 정책 id. 많으면 버튼 주소가 없어졌다는 신호로 읽을 수 있다 */
    BACKUP("backup"),
    /** 정책 상세 페이지 열기(/p/{id}). 세부 = 정책 id. 미리보기 봇이 연 것은 excluded/page 로 센다 */
    PAGE("page"),
    /** 마감일 캘린더 파일 받기(/p/{id}/deadline.ics). 세부 = 정책 id. (즐겨찾기는 서버를 거치지 않아 세지 않는다) */
    CALENDAR("ics"),
    /** 신청 여정의 단계 도달 · 막힘(비회원 포함). 세부 = 단계 이름 또는 BLOCKED.이유. 어떤 정책인지는 남기지 않는다 */
    JOURNEY("journey"),
    /** 사람이 아닌 요청이라 뺀 횟수. 세부 = 원래 지표 이름 */
    EXCLUDED("excluded");

    private final String code;

    UsageMetric(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
