package kr.hojun.policymatch.journey;

/** 막힌 이유. 자유 글은 개인정보가 섞일 수 있어 받지 않고 이 코드만 저장한다 (D-047). */
public enum BlockReason {
    PAGE_NOT_FOUND,   // 신청 화면을 못 찾음
    LOGIN,            // 로그인 · 본인 인증에서 막힘
    DOCUMENT,         // 서류를 준비하지 못함
    FORM,             // 입력칸을 모르겠음
    CLOSED,           // 이미 마감됨
    NOT_ELIGIBLE,     // 자격이 안 됨
    OTHER
}
