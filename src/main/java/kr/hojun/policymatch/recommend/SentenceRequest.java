package kr.hojun.policymatch.recommend;

/**
 * 문장으로 찾기 요청 본문. 문장은 주소(쿼리)가 아니라 본문으로 받는다 — 주소는 서버 · 프록시 접속 기록에 남는다.
 *
 * @param sentence 하고 싶은 일(2~200자). 저장하지 않는다
 */
public record SentenceRequest(Integer age, String sido, Long income, String job, String sentence) {

    /** 화면 출력용 문자열에 문장이 들어가지 않게 한다(예외 · 로그에 레코드가 통째로 찍히는 경우 대비). */
    @Override
    public String toString() {
        return "SentenceRequest[age=" + age + ", sido=" + sido + ", sentence=(" + (sentence == null ? 0 : sentence.length()) + "자)]";
    }
}
