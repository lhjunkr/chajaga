package kr.hojun.policymatch.guide;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 서류 사전 연결 (D-042 ① · 4단계 서류 준비). AI 가 원문에서 옮긴 서류 이름('주민등록등본 1부')을 사전의 정식 서류 1개
 * (code = resident_copy)에 잇는다. 연결되면 발급처 · 발급 링크 · 분류(발급/작성/보관)를 붙이고, 안 되면 원문 이름 그대로 일반 카드.
 * 연결 실패는 검증 실패가 아니다 — 서류 칸을 숨기지 않는다.
 *
 * 연결 규칙(scripts/guide-docs-freq.py 와 같음, 12/11 연결률 89.5%):
 *  정규화 → 공백 제거 → 항목마다 정규식(pattern) 검색 → 가장 긴 일치, 길이가 같으면 표에서 위에 있는 항목.
 *  못 찾으면 이름 중간 괄호를 뺀 형태('재학(휴학)증명서' → '재학증명서')로 한 번 더.
 * 기준 구현: scripts/guide-validate.py link_document() — GuideValidatorTest 가 같은 code 인지 비교한다.
 *
 * 항목의 원본은 지금 docs/guide-dictionary/documents.tsv(66개), 12/14 부터는 V17 document_master(code · pattern) — 어디서 읽든
 * Entry 목록만 넘기면 된다.
 */
public final class DocumentDictionary {

    private static final Pattern INNER_PAREN = Pattern.compile("\\([^()]{1,8}\\)");

    private final List<Entry> entries;

    public DocumentDictionary(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    /** documents.tsv 내용(머리 줄 포함, 탭 구분: code · canonical_name · doc_class · issuer · issue_url · aliases · pattern · note). */
    public static DocumentDictionary fromTsv(List<String> lines) {
        List<String> head = List.of(lines.get(0).split("\t", -1));
        int code = head.indexOf("code");
        int pattern = head.indexOf("pattern");
        if (code < 0 || pattern < 0) {
            throw new IllegalArgumentException("서류 사전 머리 줄에 code · pattern 이 없습니다: " + head);
        }
        List<Entry> entries = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) {
                continue;
            }
            String[] cols = line.split("\t", -1);
            entries.add(new Entry(cols[code], Pattern.compile(cols[pattern], Pattern.UNICODE_CHARACTER_CLASS)));
        }
        return new DocumentDictionary(entries);
    }

    /** 서류 이름 → 사전 code. */
    public Optional<String> link(String name) {
        String t = GuideEvidence.squeeze(name);
        Optional<String> hit = best(t);
        return hit.isPresent() ? hit : best(INNER_PAREN.matcher(t).replaceAll(""));
    }

    private Optional<String> best(String text) {
        String bestCode = null;
        int bestLength = 0;
        for (Entry e : entries) {
            Matcher m = e.pattern().matcher(text);
            while (m.find()) {
                int length = m.end() - m.start();
                if (length > bestLength) {          // 같은 길이면 먼저 나온(표에서 위) 항목 유지
                    bestLength = length;
                    bestCode = e.code();
                }
            }
        }
        return Optional.ofNullable(bestCode);
    }

    public int size() {
        return entries.size();
    }

    public record Entry(String code, Pattern pattern) {
    }
}
