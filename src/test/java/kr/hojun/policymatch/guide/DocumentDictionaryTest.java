package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 서류 사전 연결 (D-042 ①, 12/13). 원문의 제각각인 서류 이름 → 정식 서류 code. 파이썬과 같은 결과인지는 GuideValidatorTest 가 104건으로 본다.
 */
class DocumentDictionaryTest {

    private final DocumentDictionary dictionary;

    DocumentDictionaryTest() throws IOException {
        dictionary = DocumentDictionary.fromTsv(Files.readAllLines(GuideValidatorTest.DICTIONARY, StandardCharsets.UTF_8));
    }

    @Test
    void 사전은_66개다() {
        assertEquals(66, dictionary.size());
    }

    @Test
    void 표기가_달라도_같은_서류로_잇는다() {
        assertEquals(Optional.of("resident_copy"), dictionary.link("주민등록등본 1부"));
        assertEquals(Optional.of("resident_copy"), dictionary.link("주민등록표 등·초본"));
        assertEquals(Optional.of("family_relation"), dictionary.link("가족관계증명서(상세)"));
        assertEquals(Optional.of("nhis_history"), dictionary.link("건강보험 자격득실확인서"));
        assertEquals(Optional.of("bankbook"), dictionary.link("통장 사본"));
    }

    @Test
    void 이름_중간_괄호를_빼고_한_번_더_찾는다() {
        assertEquals(Optional.of("enrollment_cert"), dictionary.link("재학(휴학)증명서"));
    }

    @Test
    void 겹치면_긴_이름이_이긴다() {
        // '신청서'(application_form)보다 긴 일치가 없으면 신청서 — 정책 고유 서식은 작성(WRITE) 서류로 간다
        assertEquals(Optional.of("application_form"), dictionary.link("육아기 근로시간 단축 급여 신청서"));
    }

    @Test
    void 서류_이름이_아니면_잇지_않는다() {
        assertTrue(dictionary.link("공고문 참조").isEmpty());
    }
}
