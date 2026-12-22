package kr.hojun.policymatch.card;

import java.util.Optional;

/**
 * 정책이 신청자에게 주는 것의 종류(닫힌 목록). AI 는 이 목록 밖의 값을 낼 수 없고 서버도 다시 확인한다.
 * 문장에서 원하는 것과 맞는지는 {@link WantRule} 의 표로 본다.
 *
 * 배경: docs/decisions.md D-054
 */
public enum CardKind {

    CASH("현금", "신청자 통장으로 들어오는 돈: 수당 · 급여 · 생활안정 지원금 · 장려금 · 장학금 · 정착금. 쓸 곳이 정해져 있지 않다"),
    COST("비용 지원", "정해진 곳에 쓰는 비용을 내 주거나 깎아 줌: 월세 · 이자 · 응시료 · 등록금 · 교통비 · 이용권(바우처) · 할인 · 감면"),
    LOAN("대출", "돈을 빌려줌 · 보증 · 채무 조정 · 상환 유예"),
    EDUCATION("교육", "강의 · 훈련 · 캠프 · 학위 과정"),
    COUNSEL("상담", "상담 · 컨설팅 · 멘토링 · 취업 알선 · 법률 지원 · 검사"),
    HOUSING("주거", "사람이 살 집: 공공임대 · 기숙사 · 분양 · 쉼터"),
    JOB("일자리", "채용 공고 · 인턴 · 일경험처럼 일할 자리를 줌"),
    ETC("기타", "위에 없는 것: 저축 · 적금 · 통장 · 공제, 사무실 · 창업 공간 · 농지, 물품 대여, 행사, 신청해서 받는 것이 없는 사업");

    private final String label;
    private final String meaning;

    CardKind(String label, String meaning) {
        this.label = label;
        this.meaning = meaning;
    }

    public String label() {
        return label;
    }

    public String meaning() {
        return meaning;
    }

    public static Optional<CardKind> of(String name) {
        for (CardKind k : values()) {
            if (name != null && k.name().equals(name.strip())) {
                return Optional.of(k);
            }
        }
        return Optional.empty();
    }
}
