package kr.hojun.policymatch.coach;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.question.MedianIncomeStore.MedianIncome;
import kr.hojun.policymatch.question.PolicyQuestions;
import kr.hojun.policymatch.recommend.ApplyRoute;

/**
 * 고른 정책 하나의 신청 안내.
 *
 * 배경: docs/decisions.md D-040 · D-044 · D-050 · D-055 · D-096
 *
 * @param gone      원본에서 내려간 정책인가. 하던 신청은 이어서 하고, 새로 시작하지는 않게 한다
 * @param minAge    나이 조건. 제한이 없거나 모르면 null
 * @param localOnly 건강 관련 정책이라 여정을 서버에 저장하지 않는가
 * @param ai        칸 이름(GuideField.key) → AI 가 정리한 항목. 표시 기준을 넘은 칸만 들어 있고, 없는 칸은 original 을 보여 준다
 * @param card      한 줄 요약 · 받는 금액 · 기간. 카드가 없으면 null
 * @param sidoCodes 신청할 수 있는 시도. 화면이 넣은 조건과 맞춰 체크 표시를 한다
 * @param jobCodes  신청할 수 있는 취업 상태. 비어 있으면 제한 없음
 * @param questions 자격 질문. 만들지 않았거나 원문이 바뀌었으면 null → 원문을 보여 준다. 사용자의 답은 서버로 오지 않는다
 * @param medianIncome 원문이 중위소득 비율을 쓸 때만. 비율은 화면이 곱한다
 * @param documents 서류 칸의 표시가 꺼져 있거나 서류가 없으면 빈 목록 → original.documents 를 보여 준다
 * @param documentLinks original.documents 에 이름이 나오는 서류의 발급처. 화면이 이름이 똑같은 서류에만 링크를 붙인다 (D-072)
 * @param backup    route.url 이 열리지 않을 때 쓸 예비 주소. 없으면 null (D-082)
 */
public record CoachResponse(long policyId, boolean gone, String title, String source, String sourceLabel, String org,
                            LocalDate applyStartDate, LocalDate applyEndDate, boolean closed, boolean periodNeedsCheck,
                            String applyPeriodText, Integer minAge, Integer maxAge, String ageText, String incomeText,
                            boolean localOnly, ApplyRoute route, Map<String, List<Item>> ai, List<Document> documents,
                            Original original, Card card, List<String> sidoCodes, List<String> jobCodes,
                            PolicyQuestions questions, MedianIncome medianIncome, List<DocumentLink> documentLinks,
                            Backup backup) {

    /** @param url 앱의 이동 주소(/go/{id}?to=backup). 실제 주소는 서버가 정한다 */
    public record Backup(ApplyRoute.BackupKind kind, String url) {
    }

    public record Card(String summary, String amount, String period) {
    }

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

    /** @param name 서류 사전의 정식 이름 또는 다른 이름 */
    public record DocumentLink(String name, String group, String issuer, String issueUrl) {
    }

    /** 원문 그대로. 없는 칸은 null. */
    public record Original(String support, String qualification, String method, String documents, String etc) {
    }
}
