package kr.hojun.policymatch.coach;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.recommend.ApplyRoute;

/**
 * 고른 정책 하나의 신청 안내.
 *
 * 배경: docs/decisions.md D-040 · D-044 · D-050
 *
 * @param minAge    나이 조건. 제한이 없거나 모르면 null
 * @param localOnly 건강 관련 정책이라 여정을 서버에 저장하지 않는가
 * @param ai        칸 이름(GuideField.key) → AI 가 정리한 항목. 표시 기준을 넘은 칸만 들어 있고, 없는 칸은 original 을 보여 준다
 * @param documents 서류 칸의 표시가 꺼져 있거나 서류가 없으면 빈 목록 → original.documents 를 보여 준다
 */
public record CoachResponse(long policyId, String title, String source, String sourceLabel, String org,
                            LocalDate applyStartDate, LocalDate applyEndDate, boolean closed, boolean periodNeedsCheck,
                            String applyPeriodText, Integer minAge, Integer maxAge, String ageText, String incomeText,
                            boolean localOnly, ApplyRoute route, Map<String, List<Item>> ai, List<Document> documents,
                            Original original) {

    /**
     * @param evidence 근거가 된 원문 문장
     * @param pass     확인 질문에서 통과하는 답(예 · 아니오). 다른 칸은 null
     */
    public record Item(String value, List<String> evidence, String pass) {
    }

    /**
     * @param code       서류 사전 코드. 사전에 연결되지 않은 서류는 null 이라 체크를 저장하지 않는다
     * @param group      ISSUE 발급 · WRITE 작성 · KEEP 보관. 사전에 없으면 null
     * @param issueUrl   사람이 확인한 발급처 주소만
     * @param sharedSkip 행정정보 공동이용으로 생략할 수 있다고 원문에 적혀 있는가
     * @param localOnly  건강이 드러나는 서류라 체크를 서버에 저장하지 않는가
     */
    public record Document(String code, String name, String group, String issuer, String issueUrl, String options,
                           String condition, boolean sharedSkip, boolean localOnly) {
    }

    /** 원문 그대로. 없는 칸은 null. */
    public record Original(String support, String qualification, String method, String documents, String etc) {
    }
}
