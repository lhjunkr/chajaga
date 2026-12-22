package kr.hojun.policymatch.need;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 필요 태그: '이 정책은 무엇이 필요한 사람에게 맞는가'의 닫힌 목록. 배치가 정책에 붙이고, 문장으로 찾기가 문장에서 뽑는다.
 * AI 는 이 목록 밖의 값을 낼 수 없다(응답 스키마 enum) · 서버도 다시 확인한다({@link #of}).
 *
 * keywords 는 AI 를 못 쓸 때(3초 초과 · 하루 한도 · 키 없음) 문장에서 태그를 뽑는 대체 규칙이다. 포함 여부만 본다.
 *
 * 배경: docs/decisions.md D-052
 */
public enum NeedTag {

    RENT("월세 · 전세", "월세 지원, 전세 보증금 · 이자 지원, 주거급여",
            List.of("월세", "전세", "보증금", "임차", "집세", "방값", "주거비")),
    HOME("집 구하기", "공공임대 · 행복주택 · 분양 · 기숙사 · 주택 구입",
            List.of("임대주택", "공공임대", "행복주택", "분양", "청약", "기숙사", "집 구", "내 집", "집을", "이사")),
    CASH("생활비 · 수당", "현금으로 받는 수당 · 생활안정 지원금",
            List.of("생활비", "수당", "용돈", "지원금", "현금", "돈이 없", "돈이 부족", "생계")),
    SAVING("저축 · 목돈", "적금 · 자산형성 계좌 · 저축 매칭",
            List.of("저축", "적금", "목돈", "모으", "자산", "통장", "계좌")),
    LOAN("대출 · 빚 정리", "정책 대출 · 이자 지원 · 채무 조정 · 신용회복",
            List.of("대출", "빚", "이자", "채무", "신용", "갚")),
    JOB_SEEK("취업 준비", "구직 수당 · 취업 상담 · 면접 · 일경험 · 취업 프로그램",
            List.of("취업", "구직", "면접", "이력서", "자소서", "일경험", "취준")),
    JOB_OPENING("채용 · 인턴", "공공기관 채용 공고 · 청년인턴",
            List.of("채용", "인턴", "공채", "입사", "일자리", "정규직", "공공기관")),
    STARTUP("창업", "예비 · 초기 창업 지원, 사업화 자금, 창업 공간",
            List.of("창업", "사업을", "가게", "스타트업", "사업자")),
    WORKER("직장 생활", "재직자 지원 · 근로 권익(임금체불 · 노동 상담) · 중소기업 청년",
            List.of("직장", "회사", "재직", "근로", "월급", "임금", "야근", "퇴사", "중소기업")),
    TUITION("학비 · 장학금", "등록금 · 학자금 · 교육비 지원",
            List.of("학비", "등록금", "장학", "학자금", "교육비", "대학")),
    SKILL("배우기 · 자격증", "직업훈련 · 강좌 · 자격증 응시료 · 역량 교육",
            List.of("배우", "자격증", "공부", "훈련", "강의", "교육", "코딩", "기술")),
    HEALTH("건강 · 마음", "건강검진 · 심리상담 · 의료비",
            List.of("건강", "마음", "심리", "우울", "상담", "병원", "치료", "의료", "검진")),
    CULTURE("문화 · 여가", "문화 · 예술 · 체육 · 여행",
            List.of("문화", "공연", "전시", "예술", "운동", "여행", "취미", "여가")),
    TRANSPORT("교통 · 통신비", "교통비 · 대중교통 할인(K패스 등) · 통신비",
            List.of("교통", "버스", "지하철", "K패스", "케이패스", "통신비", "휴대폰 요금", "출퇴근")),
    FAMILY("결혼 · 출산 · 육아", "신혼 · 임신 · 난임 · 출산 · 육아",
            List.of("결혼", "신혼", "임신", "출산", "난임", "육아", "아이", "아기", "어린이집"));

    private final String label;
    private final String meaning;
    private final List<String> keywords;

    NeedTag(String label, String meaning, List<String> keywords) {
        this.label = label;
        this.meaning = meaning;
        this.keywords = keywords;
    }

    /** 화면에 보이는 이름. */
    public String label() {
        return label;
    }

    /** 프롬프트에 넣는 뜻풀이. */
    public String meaning() {
        return meaning;
    }

    /** 이름으로 찾는다. 목록 밖이면 빈 값(AI 출력을 서버에서 다시 거를 때 쓴다). */
    public static Optional<NeedTag> of(String name) {
        if (name == null) {
            return Optional.empty();
        }
        for (NeedTag t : values()) {
            if (t.name().equals(name.strip())) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    /** AI 없이 문장에서 태그를 뽑는다(대체 규칙). 공백 차이는 무시한다. */
    public static Set<NeedTag> fromKeywords(String sentence) {
        Set<NeedTag> tags = EnumSet.noneOf(NeedTag.class);
        if (sentence == null) {
            return tags;
        }
        String text = sentence.replaceAll("\\s+", "").toUpperCase();
        for (NeedTag t : values()) {
            for (String k : t.keywords) {
                if (text.contains(k.replaceAll("\\s+", "").toUpperCase())) {
                    tags.add(t);
                    break;
                }
            }
        }
        return tags;
    }
}
