package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 가이드 배치(GuideGenerator) 흐름 — 유료 호출 · DB 없이 가짜 모델 · 가짜 저장소로 확인한다 (12/14, D-044).
 * 저장 SQL 자체는 GuideStoreTest 가 실제 DB 로 본다.
 */
class GuideGeneratorTest {

    static final String OK_JSON = """
            {"program_name":{"evidence":["청년 월세 지원"],"value":"청년 월세 지원"},
             "apply_mode":{"evidence":["복지로 누리집에서 온라인 신청"],"values":["ONLINE"]},
             "contact":[],
             "benefit":{"evidence":["월 20만원을 최대 12개월 지원"],"types":["CASH"],"summary":"월 20만원을 최대 12개월 받아요","calc":"월 20만원 × 12","annual_krw":2400000},
             "exclusion":[],"check_question":[],
             "documents":[{"evidence":["주민등록표 등본"],"value":"주민등록표 등본","options":"","condition":""},
                          {"evidence":["임대차계약서 사본"],"value":"임대차계약서","options":"사본","condition":""}],
             "form_tip":[],"attach_caution":[],"pre_submit":[],"result_announce":[],"conflict_hint":[]}
            """;

    static final ObjectMapper MAPPER = JsonMapper.builder().build();
    static List<DocumentDictionary.Entry> dictionary;

    @BeforeAll
    static void loadDictionary() throws Exception {
        List<String> lines = Files.readAllLines(GuideValidatorTest.DICTIONARY, StandardCharsets.UTF_8);
        List<String> head = List.of(lines.get(0).split("\t", -1));
        dictionary = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split("\t", -1);
            dictionary.add(new DocumentDictionary.Entry(c[head.indexOf("code")],
                    Pattern.compile(c[head.indexOf("pattern")], Pattern.UNICODE_CHARACTER_CLASS)));
        }
    }

    static Map<String, String> columns() {
        Map<String, String> c = new LinkedHashMap<>();
        c.put("title", "청년 월세 지원");
        c.put("support_content", "월 20만원을 최대 12개월 지원");
        c.put("apply_method", "복지로 누리집에서 온라인 신청");
        c.put("required_documents", "주민등록표 등본, 임대차계약서 사본");
        return c;
    }

    static List<GuideTarget> targets(int n) {
        List<GuideTarget> list = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            list.add(new GuideTarget(i, "youth", columns()));
        }
        return list;
    }

    static GeminiResult ok(String text) {
        return new GeminiResult(text, "STOP", 3000, 600, 0, 3600, "gemini-3.5-flash-lite", 10);
    }

    static GuideGenerator generator(GuideModel model, GuideStore store, int threads, int stopAfter) {
        return new GuideGenerator(model, store, MAPPER, "gemini-3.5-flash-lite", threads, 8192, stopAfter,
                new BigDecimal("0.30"), new BigDecimal("2.50"), new long[] {0, 0});
    }

    @Test
    void 정상_응답은_READY_13칸_판정과_서류_사전_연결로_저장한다() {
        FakeStore store = new FakeStore(targets(1), Map.of());
        GuideGenerator.Summary s = generator(req -> ok(OK_JSON), store, 2, 30).runNow(null, 0, false);

        assertEquals("DONE", s.status());
        assertEquals(1, s.counts().ready());
        GuideRecord g = store.saved.get(0);
        assertEquals("READY", g.status());
        assertEquals(GuidePrompts.VERSION, g.promptVersion());
        assertEquals(64, g.sourceHash().length());
        assertEquals(13, g.fields().size());
        Map<String, String> status = new LinkedHashMap<>();
        g.fields().forEach(f -> status.put(f.field(), f.status()));
        assertEquals("PASS", status.get("program_name"));
        assertEquals("PASS", status.get("apply_mode"));
        assertEquals("PASS", status.get("documents"));
        assertEquals("EMPTY", status.get("exclusion"));
        assertEquals(2, g.documents().size());
        assertEquals("resident_copy", g.documents().get(0).code());
        assertEquals("사본", g.documents().get(1).options());
        assertNull(g.documents().get(0).options());
        // 3000 × 0.30 + 600 × 2.50 = 2,400 / 100만 달러
        assertEquals(new BigDecimal("0.0024"), s.costUsd());
    }

    @Test
    void 같은_원문_같은_모델_같은_판의_READY는_다시_부르지_않는다() {
        FakeStore first = new FakeStore(targets(1), Map.of());
        generator(req -> ok(OK_JSON), first, 1, 30).runNow(null, 0, false);
        String hash = first.saved.get(0).sourceHash();

        AtomicInteger calls = new AtomicInteger();
        GuideModel counting = req -> {
            calls.incrementAndGet();
            return ok(OK_JSON);
        };
        FakeStore same = new FakeStore(targets(1),
                Map.of(1L, new GuideStore.Existing(hash, "READY", "gemini-3.5-flash-lite", GuidePrompts.VERSION)));
        assertEquals(1, generator(counting, same, 1, 30).runNow(null, 0, false).counts().skipped());
        assertEquals(0, calls.get());

        generator(counting, same, 1, 30).runNow(null, 0, true);   // force
        assertEquals(1, calls.get());

        FakeStore oldPrompt = new FakeStore(targets(1),
                Map.of(1L, new GuideStore.Existing(hash, "READY", "gemini-3.5-flash-lite", "2026-12-12.1")));
        generator(counting, oldPrompt, 1, 30).runNow(null, 0, false);
        assertEquals(2, calls.get());

        FakeStore failedBefore = new FakeStore(targets(1),
                Map.of(1L, new GuideStore.Existing(hash, "FAILED", "gemini-3.5-flash-lite", GuidePrompts.VERSION)));
        generator(counting, failedBefore, 1, 30).runNow(null, 0, false);
        assertEquals(3, calls.get());
    }

    @Test
    void 요청_한도_429는_다시_시도한다() {
        AtomicInteger calls = new AtomicInteger();
        FakeStore store = new FakeStore(targets(1), Map.of());
        generator(req -> {
            if (calls.incrementAndGet() == 1) {
                throw new GeminiException(429, "RESOURCE_EXHAUSTED");
            }
            return ok(OK_JSON);
        }, store, 1, 30).runNow(null, 0, false);

        assertEquals(2, calls.get());
        assertEquals("READY", store.saved.get(0).status());
    }

    @Test
    void API_실패가_연달아_이어지면_남은_정책을_부르지_않고_멈춘다() {
        AtomicInteger calls = new AtomicInteger();
        FakeStore store = new FakeStore(targets(20), Map.of());
        GuideGenerator.Summary s = generator(req -> {
            calls.incrementAndGet();
            throw new GeminiException(403, "PERMISSION_DENIED");
        }, store, 1, 5).runNow(null, 0, false);

        assertEquals("STOPPED", s.status());
        assertEquals(5, calls.get());   // 403 은 다시 해도 같으므로 재시도 없음
        assertTrue(store.saved.stream().allMatch(r -> "FAILED".equals(r.status()) && r.failReason().startsWith("API_403")));
    }

    @Test
    void 끝까지_못_쓴_응답_JSON_아님_형식_오류는_FAILED로_남겨_다음_실행에서_다시_한다() {
        AtomicInteger calls = new AtomicInteger();
        FakeStore store = new FakeStore(targets(3), Map.of());
        generator(req -> switch (calls.incrementAndGet()) {
            case 1 -> new GeminiResult("{", "MAX_TOKENS", 3000, 8192, 0, 11192, "", 1);
            case 2 -> ok("JSON 이 아님");
            default -> ok("{\"program_name\":{\"evidence\":[],\"value\":\"x\"}}");
        }, store, 1, 30).runNow(null, 0, false);

        List<GuideRecord> saved = new ArrayList<>(store.saved);
        saved.sort(Comparator.comparingLong(GuideRecord::policyId));
        assertEquals("FINISH_MAX_TOKENS", saved.get(0).failReason());
        assertEquals("FORMAT_JSON", saved.get(1).failReason());
        assertNull(saved.get(1).rawOutput());
        assertTrue(saved.get(2).failReason().startsWith("FORMAT:"));
        assertTrue(saved.get(2).rawOutput() != null, "형식 오류도 JSON 이면 원본을 남긴다(나중에 다시 판정)");
        assertTrue(saved.stream().allMatch(r -> "FAILED".equals(r.status()) && r.fields().isEmpty()));
    }

    @Test
    void 저장이_DB_교착으로_실패하면_다시_저장하고_AI는_다시_부르지_않는다() {
        AtomicInteger calls = new AtomicInteger();
        FakeStore store = new FakeStore(targets(1), Map.of());
        store.failSaves = 2;   // 12/14 운영 시험에서 난 'Deadlock found when trying to get lock' 과 같은 예외
        GuideGenerator.Summary s = generator(req -> {
            calls.incrementAndGet();
            return ok(OK_JSON);
        }, store, 1, 30).runNow(null, 0, false);

        assertEquals(1, s.counts().ready());
        assertEquals(0, s.counts().failed());
        assertEquals(1, calls.get());
        assertEquals(1, store.saved.size());
    }

    @Test
    void 키가_없으면_시작하지_않는다() {
        GuideModel off = new GuideModel() {
            @Override
            public GeminiResult generate(GeminiRequest request) {
                return ok(OK_JSON);
            }

            @Override
            public boolean enabled() {
                return false;
            }
        };
        assertThrows(IllegalStateException.class,
                () -> generator(off, new FakeStore(targets(1), Map.of()), 1, 30).runNow(null, 0, false));
    }

    /** DB 없는 가짜 저장소. 저장한 가이드를 목록에 모은다. */
    static final class FakeStore extends GuideStore {
        final List<GuideRecord> saved = Collections.synchronizedList(new ArrayList<>());
        int failSaves;
        private final List<GuideTarget> targets;
        private final Map<Long, Existing> existing;

        FakeStore(List<GuideTarget> targets, Map<Long, Existing> existing) {
            super(null);
            this.targets = targets;
            this.existing = existing;
        }

        @Override
        public List<GuideTarget> targets(String source, int limit) {
            return targets;
        }

        @Override
        public Map<Long, Existing> existing() {
            return existing;
        }

        @Override
        public List<DocumentDictionary.Entry> dictionary() {
            return dictionary;
        }

        @Override
        public synchronized void save(GuideRecord r) {
            if (failSaves > 0) {
                failSaves--;
                throw new CannotAcquireLockException("Deadlock found when trying to get lock; try restarting transaction");
            }
            saved.add(r);
        }

        @Override
        public long startRun(String model, String promptVersion, int targetCount, String note) {
            return 1;
        }

        @Override
        public void updateRun(long runId, Counts c) {
        }

        @Override
        public void finishRun(long runId, String status, Counts c, BigDecimal costUsd, String note) {
        }
    }
}
