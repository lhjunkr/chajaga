package kr.hojun.policymatch.question;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import kr.hojun.policymatch.card.CardCheck;
import kr.hojun.policymatch.question.PolicyQuestions.Direct;
import kr.hojun.policymatch.question.PolicyQuestions.Outcome;
import kr.hojun.policymatch.question.PolicyQuestions.Question;
import kr.hojun.policymatch.question.PolicyQuestions.Topic;
import kr.hojun.policymatch.question.QuestionInput.Unit;
import kr.hojun.policymatch.region.SidoNames;
import tools.jackson.databind.JsonNode;

/**
 * AI 가 만든 질문을 원문과 맞춰 본다. DB · 네트워크 없이 값만으로 정한다.
 *
 *  1. 질문마다: 근거가 원문에 글자 그대로 있는가 · 숫자와 이상/이하/초과/미만이 근거와 같은가 · 적용 나이가 원문에 있는가. 하나라도 틀리면 그 질문을 버린다.
 *  2. 문장마다: 질문의 근거를 뺀 나머지에 조건이 남았는가. 남았으면 그 문장을 '직접 확인하세요'에 원문 그대로 둔다.
 *  그래서 AI 가 조건을 빠뜨리거나 틀리면 질문이 줄고 원문이 늘 뿐, 조건이 화면에서 사라지지 않는다.
 *  3. 원문에 예외("단, ~")가 있으면 AI 가 뭐라 했든 '신청하기 어려움'이 아니라 '물어보기'다.
 *
 * 배경: docs/decisions.md D-055
 */
final class QuestionCheck {

    static final int MAX_QUESTION = 100;
    private static final int MAX_SENTENCE = 1000;

    private static final Pattern EXCEPTION = Pattern.compile("(^|[\\s(※*])단[,，\\s]|다만|예외");
    private static final Pattern EXCEPTION_LINE = Pattern.compile("^[\\s(※*○ㅇ-]*(단[,，\\s]|다만|예외)");
    private static final Pattern NOTE_LINE = Pattern.compile("^\\s*[※*(]");
    /** 신청처가 따로 판단하는 조건. 본인이 답하기 어려우므로 '아니요'여도 단정하지 않는다. */
    private static final Pattern JUDGED = Pattern.compile("인정하는|인정되는|인정한|조례|필요성");
    /** 숫자를 숨긴 질문("요건을 충족하나요?")과 부정으로 묻는 질문("없나요?" — '네'의 뜻이 두 가지다). */
    private static final Pattern VAGUE = Pattern.compile("(요건|기준|조건) ?(\\([^)]*\\))?(을|를|에|이)? ?(모두 ?)?(충족|해당(?! ?(연도|년|월))|맞|부합)"
            + "|(지원|신청|참여)(할 수 있|이? ?가능한)(나요|가요)");
    private static final Pattern NEGATIVE = Pattern.compile("(없|않|못)[가-힣]{0,3}(나요|가요)[?(]|아닌가요[?(]");
    private static final Pattern ENDS = Pattern.compile("\\?( ?\\([^()]*\\))?$");
    /** 누구의 소득 · 집인가를 바꾸는 말. 근거에 없으면 AI 가 보탠 것이다. */
    private static final Pattern WHOSE = Pattern.compile("부부|합산|배우자|부모|부양가족|가족|세대주|세대원");
    /** "아래 기준에 해당하는 자"는 보기가 아니라 보기의 머리글이다. */
    private static final Pattern CHOICE_HEAD = Pattern.compile("(아래|다음)(의)? ?(중|각|기준|요건|항목|조건|어느)");
    private static final Pattern POINTS_TO_CHOICES = Pattern.compile("(아래|다음)(의|에)?[^?]{0,20}(중|하나|해당|있나요)");
    private static final Pattern AGE_NUMBER = Pattern.compile("(?<!\\d)(\\d{2})\\s*(세|~|∼|-)");
    /** 청년이 아니라 기업 · 기관이 갖출 조건의 첫 줄. */
    private static final Pattern COMPANY = Pattern.compile("^([^\\p{L}\\p{N}(]*)\\(?(참여|운영|채용) ?(기업|기관)\\)?");
    /** "(거주기준)" · "(소득)" 같은 갈래 이름. 조건이 아니다. */
    private static final Pattern CATEGORY = Pattern.compile("\\((거주|소득|재산|순?자산|주택가격|보증금|나이|연령|학력|기준|요건|자격|대상|[, ·/])+\\)");
    /** 나이만 묻는 질문("만 45세 이하인가요?"). 적용 나이를 두면 46세에게는 묻지 않고 넘어가 버린다. */
    private static final Pattern AGE_ONLY = Pattern.compile("^(현재 |신청일 (기준|현재) )?(나이가 )?만 ?\\d{2}세[^가-힣]*(이상|이하|미만|사이|~|만|세|\\d|\\s)*(인가요|이신가요)\\?$");
    /** 나이에 다른 조건이 함께 붙은 단서("만25세 미만 단독세대주"). 나이만으로 질문을 나누면 24세인 다른 사람의 조건이 사라진다. */
    private static final Pattern AGE_AND = Pattern.compile("\\d{2}\\s*세\\s*(미만|이하|이상)\\s*(인\\s*)?단독\\s?세대주");
    /** "(결혼예정 배우자 포함)"처럼 범위를 넓히는 괄호. 질문에 없으면 원문 글자로 붙인다. */
    private static final Pattern WIDENS = Pattern.compile("\\(([^()]{2,45}(포함|가능))\\)");
    private static final Pattern FREE_AGE = Pattern.compile("무관|제한 ?없|상관 ?없");
    private static final Pattern THIRD_PERSON = Pattern.compile("제\\s?3자");
    private static final Pattern LABEL = Pattern.compile("^[^\\p{L}\\p{N}]*[^:：\\d]{1,15}[:：]");

    private static final Pattern LIMIT = Pattern.compile("(\\d+(?:\\.\\d+)?)([^\\d]{0,8}?)(이상|이하|초과|미만|이내)");
    private static final Pattern LIMIT_WORD = Pattern.compile("이상|이하|초과|미만|이내");
    private static final Pattern WORK = Pattern.compile("미취업|취업 ?중|재직|실업|실직|구직|근로자|직장인");
    private static final Pattern WORKING_NOW = Pattern.compile("^(현재 |지금 |신청일 현재 )?(취업 ?중인가요|재직 ?중인가요|일하고 있나요|취업한 상태인가요)\\?");
    private static final Pattern LOCAL = Pattern.compile("[가-힣]{1,5}(시|군|구)(?=$|[^가-힣]|에|내|의|민|로|청|관)");
    private static final Pattern NUMBERING = Pattern.compile("^\\s*\\(?\\d{1,2}[.)]|제?\\d ?(순위|유형|단계|차)");

    private final QuestionPolicy policy;
    private final QuestionInput input;
    private final SidoNames sido;

    QuestionCheck(QuestionPolicy policy, QuestionInput input, SidoNames sido) {
        this.policy = policy;
        this.input = input;
        this.sido = sido;
    }

    /** AI 출력을 읽어 원문과 맞는 질문만 남긴다. */
    Drafts read(JsonNode out) {
        String source = CardCheck.squash(input.text());
        List<String> types = new ArrayList<>();
        for (JsonNode t : out.path("types")) {
            String name = line(t.asString(""));
            if (CardCheck.squash(name).length() >= 1 && source.contains(CardCheck.squash(name)) && !types.contains(name)) {
                types.add(name);
            }
        }
        if (types.size() == 1) {
            types.clear();
        }
        List<Draft> kept = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>();
        for (JsonNode q : out.path("questions")) {
            Draft d = draft(q);
            String reason = problem(d, q, types);
            if (reason == null) {
                kept.add(d);
            } else {
                rejected.add(new Rejected(d, reason));
            }
        }
        Set<Integer> skip = new HashSet<>();
        for (JsonNode n : out.path("skip")) {
            skip.add(n.asInt(0));
        }
        return new Drafts(types, kept, rejected, skip);
    }

    /** 검사관(두 번째 AI 호출)의 판단이 만든 사람과 다르면 버린다. 답이 없는 질문도 버린다. */
    Drafts verify(Drafts drafts, JsonNode out) {
        Map<Integer, JsonNode> byNo = new HashMap<>();
        for (JsonNode r : out.path("results")) {
            byNo.put(r.path("q").asInt(0), r);
        }
        List<Draft> kept = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>(drafts.rejected());
        for (int i = 0; i < drafts.kept().size(); i++) {
            Draft d = drafts.kept().get(i);
            JsonNode r = byNo.get(i + 1);
            if (r == null || !r.path("same").asBoolean(false)) {
                rejected.add(new Rejected(d, "VERIFY_MEANING"));
            } else if (!(d.goodYes() ? "YES" : "NO").equals(r.path("satisfies").asString(""))) {
                rejected.add(new Rejected(d, "VERIFY_ANSWER"));
            } else {
                kept.add(d);
            }
        }
        return new Drafts(drafts.types(), kept, rejected, drafts.skip());
    }

    /** 남은 질문과, 질문에 연결되지 않은 조건 문장. */
    PolicyQuestions finish(Drafts d) {
        List<Draft> ordered = new ArrayList<>(d.kept());
        ordered.sort((a, b) -> Integer.compare(rank(a, d.types()), rank(b, d.types())));
        return new PolicyQuestions(d.types(), ordered.stream().map(this::question).toList(), direct(d));
    }

    // ---- 질문 하나 ----------------------------------------------------------------

    private Draft draft(JsonNode q) {
        List<Part> parts = new ArrayList<>();
        for (JsonNode p : q.path("parts")) {
            String quote = p.path("quote").asString("").strip();
            Unit unit = find(p.path("n").asInt(0), quote);
            if (unit != null) {
                parts.add(new Part(unit, quote));
            }
        }
        List<String> types = new ArrayList<>();
        for (JsonNode t : q.path("types")) {
            types.add(line(t.asString("")));
        }
        Integer min = bound(q.path("ageMin").asInt(0), policy.minAge());
        Integer max = bound(q.path("ageMax").asInt(0), policy.maxAge());
        String question = line(q.path("question").asString(""));
        if (AGE_ONLY.matcher(question).matches()) {
            min = null;
            max = null;
        }
        if (!q.path("anyOf").asBoolean(false)) {
            question = widen(question, quotes(parts));
        }
        boolean goodYes = "YES".equals(q.path("good").asString(""));
        boolean hard = "HARD".equals(q.path("otherwise").asString(""))
                && parts.stream().noneMatch(this::exception);
        boolean anyOf = q.path("anyOf").asBoolean(false) && parts.size() > 1;
        if (!anyOf && JUDGED.matcher(quotes(parts)).find()) {
            hard = false;
        }
        // 설명 글에서 짐작한 대상("근로자를 위한 상담")은 '신청하기 어려움'의 근거가 되지 못한다
        if (parts.stream().noneMatch(p -> p.unit().field().eligibility() || ConditionText.explicit(p.unit().text()) || p.quote().chars().anyMatch(Character::isDigit))) {
            hard = false;
        }
        return new Draft(question, goodYes, hard, parts, anyOf, types, min, max,
                topic(q.path("topic").asString("NONE"), question, goodYes, parts));
    }

    private static String widen(String question, String quotes) {
        Matcher m = WIDENS.matcher(quotes);
        if (question.contains("포함") || question.contains("가능") || !m.find()) {
            return question;
        }
        String note = line(m.group(1));
        return question.endsWith(")") ? question.substring(0, question.length() - 1) + ", " + note + ")" : question + " (" + note + ")";
    }

    /** 이 조건에 붙은 예외가 있는가: 근거 안 · 근거 바로 뒤 괄호 · 이어지는 "※ 다만 ~" 줄. 같은 줄의 다른 조건에 붙은 예외는 보지 않는다. */
    private boolean exception(Part p) {
        if (EXCEPTION.matcher(p.quote()).find()) {
            return true;
        }
        String rest = remove(p.unit().text(), p.quote());
        String after = rest.substring(rest.indexOf(" / ") < 0 ? rest.length() : rest.indexOf(" / ") + 3).strip();
        if (after.startsWith("(") && EXCEPTION.matcher(after.substring(0, after.indexOf(')') < 0 ? after.length() : after.indexOf(')'))).find()) {
            return true;
        }
        if (EXCEPTION_LINE.matcher(after).find()) {
            return true;
        }
        for (int i = p.unit().n(); i < input.units().size(); i++) {
            Unit next = input.units().get(i);
            if (next.field() != p.unit().field()) {
                return false;
            }
            if (EXCEPTION_LINE.matcher(next.text()).find()) {
                return true;
            }
            if (!NOTE_LINE.matcher(next.text()).find()) {
                return false;
            }
        }
        return false;
    }

    /** 0 · 정책 나이와 같은 경계는 제한이 아니다. */
    private static Integer bound(int age, Integer policyAge) {
        return age <= 0 || (policyAge != null && policyAge == age) ? null : age;
    }

    /** 번호가 틀렸어도 글자가 원문에 있으면 그 문장으로 본다. */
    private Unit find(int n, String quote) {
        String q = CardCheck.squash(quote);
        if (q.length() < 2) {
            return null;
        }
        Unit named = n >= 1 && n <= input.units().size() ? input.units().get(n - 1) : null;
        if (named != null && CardCheck.squash(named.text()).contains(q)) {
            return named;
        }
        return input.units().stream().filter(u -> CardCheck.squash(u.text()).contains(q)).findFirst().orElse(null);
    }

    private static Topic topic(String name, String question, boolean goodYes, List<Part> parts) {
        String quotes = quotes(parts);
        if (question.chars().anyMatch(Character::isDigit) || question.contains("보험") || !WORK.matcher(quotes).find()) {
            return Topic.NONE;
        }
        if (!goodYes && WORKING_NOW.matcher(question).find()) {
            return Topic.NOT_WORKING;   // "지금 취업 중인가요?"가 못 받는 조건이면 넣은 취업 상태로 이미 답한 것이다
        }
        return switch (name) {
            case "NOT_WORKING" -> Topic.NOT_WORKING;
            case "WORKING" -> Topic.WORKING;
            default -> Topic.NONE;
        };
    }

    /** 문제가 없으면 null. */
    private String problem(Draft d, JsonNode raw, List<String> types) {
        if (d.question().length() < 5 || d.question().length() > MAX_QUESTION || !ENDS.matcher(d.question()).find()) {
            return "QUESTION_FORMAT";
        }
        if (d.parts().isEmpty() || d.parts().size() < raw.path("parts").size()) {
            return "QUOTE";
        }
        if (!d.anyOf() && POINTS_TO_CHOICES.matcher(d.question()).find()) {
            return "CHOICES";   // 보기가 없으면 무엇을 묻는지 알 수 없다
        }
        if (!d.anyOf() && VAGUE.matcher(d.question()).find()) {
            return "VAGUE";
        }
        if (NEGATIVE.matcher(d.question()).find()) {
            return "NEGATIVE";
        }
        if (!types.containsAll(d.types())) {
            return "TYPE";
        }
        String quotes = quotes(d.parts());
        if (!CardCheck.numbersIn(THIRD_PERSON.matcher(d.question()).replaceAll("다른 사람"), quotes)) {
            return "NUMBER";
        }
        if (!limits(d.question(), d.parts().stream().map(p -> p.unit().text()).collect(Collectors.joining("\n")))) {
            return "LIMIT";
        }
        Matcher whose = WHOSE.matcher(d.question());
        while (whose.find()) {
            if (!quotes.contains(whose.group())) {
                return "WHOSE";
            }
        }
        if (!ageInSource(d.minAge()) || !ageInSource(d.maxAge())
                || (d.minAge() != null && d.maxAge() != null && d.minAge() > d.maxAge())
                || ((d.minAge() != null || d.maxAge() != null) && splitsAgeAnd(d))) {
            return "AGE";
        }
        return null;
    }

    /** 질문의 '60% 이하'는 근거 문장에도 60 뒤에 '이하'로 있어야 한다. 낱말만 있는 '이상'도 근거에 있어야 한다. */
    private static boolean limits(String question, String quotes) {
        String q = question.replaceAll("[, \\t]", "");
        String s = quotes.replaceAll("[, \\t]", "");
        Matcher m = LIMIT.matcher(q);
        while (m.find()) {
            // "보증금 6.5천만원, 월세금 70만원 이하"처럼 한 줄에 이어 적은 숫자는 뒤에 처음 나오는 말을 함께 쓴다
            if (!Pattern.compile("(?<![\\d.])" + Pattern.quote(m.group(1)) + "(?:(?!이상|이하|초과|미만|이내)[^\\n]){0,24}" + m.group(3)).matcher(s).find()) {
                return false;
            }
        }
        m = LIMIT_WORD.matcher(q);
        while (m.find()) {
            if (!s.contains(m.group())) {
                return false;
            }
        }
        return true;
    }

    /** 적용 나이는 원문에 나이로 적힌 수이거나, 그 바로 옆 수(15~34세의 나머지 = 35세부터)여야 한다. */
    private boolean ageInSource(Integer age) {
        if (age == null) {
            return true;
        }
        for (Unit u : input.units()) {
            Matcher m = AGE_NUMBER.matcher(u.text());
            while (m.find()) {
                if (Math.abs(Integer.parseInt(m.group(1)) - age) <= 1) {
                    return true;
                }
            }
        }
        return false;
    }

    private Question question(Draft d) {
        Outcome bad = d.hard() ? Outcome.HARD : Outcome.ASK;
        LinkedHashSet<String> evidence = new LinkedHashSet<>();
        for (Part p : d.parts()) {
            // 일부 나이에만 묻는 질문은 나머지 나이가 "무관"이라는 말까지 근거로 남긴다. 화면이 그 유형을 어떻게 볼지 정할 때 쓴다
            boolean free = (d.minAge() != null || d.maxAge() != null) && FREE_AGE.matcher(p.unit().text()).find();
            evidence.add(line(free ? p.unit().text() : p.quote()));
        }
        return new Question(d.question(), d.goodYes() ? Outcome.OK : bad, d.goodYes() ? bad : Outcome.OK, Outcome.ASK,
                String.join("\n", evidence), d.anyOf() ? evidence.stream().filter(e -> !CHOICE_HEAD.matcher(e).find()).toList() : List.of(),
                d.types().size() == 0 ? List.of() : d.types(), d.minAge(), d.maxAge(), d.topic());
    }

    /** 모두에게 걸리는 '못 받는 조건'이 먼저, 그다음 물어볼 조건, 그다음 유형 순서. */
    private static int rank(Draft d, List<String> types) {
        if (d.types().isEmpty()) {
            return d.hard() ? 0 : 1;
        }
        return 2 + d.types().stream().mapToInt(types::indexOf).min().orElse(0);
    }

    // ---- 빠뜨린 조건 ----------------------------------------------------------------

    private List<Direct> direct(Drafts d) {
        Map<Integer, List<Draft>> linked = new HashMap<>();
        d.kept().forEach(q -> q.parts().forEach(p -> linked.computeIfAbsent(p.unit().n(), n -> new ArrayList<>()).add(q)));
        Map<Integer, Set<String>> dropped = new LinkedHashMap<>();
        d.rejected().forEach(r -> r.draft().parts().stream()
                .filter(p -> linked.getOrDefault(p.unit().n(), List.of()).stream().noneMatch(k -> covers(k, r.draft(), p)))
                .forEach(p -> dropped.computeIfAbsent(p.unit().n(), n -> new LinkedHashSet<>()).addAll(r.draft().types())));
        // 나이로 나눈 짝(24세까지 60㎡ · 25세부터 85㎡) 가운데 하나를 버렸으면, 남은 짝의 원문도 보인다. 그 나이에게는 남은 질문을 묻지 않기 때문이다
        d.rejected().stream().map(Rejected::draft).filter(r -> r.minAge() != null || r.maxAge() != null).forEach(r ->
                d.kept().stream().filter(k -> k.types().equals(r.types()) && apart(k, r)).flatMap(k -> k.parts().stream())
                        .forEach(p -> dropped.computeIfAbsent(p.unit().n(), n -> new LinkedHashSet<>()).addAll(r.types())));
        // 설명 · 지원 내용에서 누구를 위한 사업인지 이미 물었으면, 같은 말이 되풀이된 문장은 다시 보이지 않는다
        boolean groupAsked = d.kept().stream().flatMap(k -> k.parts().stream()).anyMatch(p -> ConditionText.group(p.quote() + " ") || ConditionText.explicit(p.unit().text()));
        List<Direct> out = new ArrayList<>();
        Set<Integer> company = companyLines(d.skip());
        for (Unit u : input.units()) {
            List<Draft> questions = linked.getOrDefault(u.n(), List.of());
            boolean lost = dropped.containsKey(u.n());
            if (company.contains(u.n()) || !needsDirect(u, questions, lost, d.skip().contains(u.n()), d.types(), groupAsked)) {
                continue;
            }
            List<String> types = lost ? d.types().stream().filter(dropped.get(u.n())::contains).toList() : typeOf(u.text(), d.types());
            out.add(new Direct(u.text().length() > MAX_SENTENCE ? u.text().substring(0, MAX_SENTENCE - 1) + "…" : u.text(),
                    lost ? "DROPPED" : questions.isEmpty() ? "NOT_LINKED" : "PARTLY", types));
        }
        return out;
    }

    /** 이 질문과 같은 조건의 원문(이어지는 단서 줄까지)에 "만 N세 미만 단독세대주"가 있는가. */
    private boolean splitsAgeAnd(Draft d) {
        return d.parts().stream().anyMatch(p -> {
            int next = p.unit().n();
            return AGE_AND.matcher(p.unit().text()).find()
                    || (next < input.units().size() && AGE_AND.matcher(input.units().get(next).text()).find());
        });
    }

    private static boolean apart(Draft a, Draft b) {
        return (a.minAge() != null && b.maxAge() != null && b.maxAge() < a.minAge())
                || (b.minAge() != null && a.maxAge() != null && a.maxAge() < b.minAge());
    }

    /** 문장에 가장 먼저 나오는 유형 이름. 그 유형의 조건을 다 묻지 못했으므로 화면은 그 유형을 '신청할 수 있어 보여요'라고 하지 않는다. */
    private static List<String> typeOf(String text, List<String> types) {
        String t = CardCheck.squash(text);
        return types.stream().filter(name -> t.contains(CardCheck.squash(name)))
                .min((a, b) -> Integer.compare(t.indexOf(CardCheck.squash(a)), t.indexOf(CardCheck.squash(b))))
                .map(List::of).orElse(List.of());
    }

    /** "(참여기업) ~"부터 같은 글머리표가 다시 나올 때까지. AI 도 조건이 아니라고 한 줄만 담는다. */
    private Set<Integer> companyLines(Set<Integer> skip) {
        Set<Integer> out = new HashSet<>();
        String mark = null;
        for (Unit u : input.units()) {
            Matcher m = COMPANY.matcher(u.text());
            if (m.find()) {
                mark = m.group(1).strip();
            } else if (mark != null && (mark.isEmpty() || !u.field().eligibility() || u.text().strip().startsWith(mark))) {
                mark = null;
            }
            if (mark != null && skip.contains(u.n())) {
                out.add(u.n());
            }
        }
        return out;
    }

    /** 남은 질문 k 가 버린 질문 r 의 근거 p 를 같은 유형 · 같은 나이까지 다루는가. 24세 이하에게만 묻는 질문은 25세 이상의 조건을 대신하지 못한다. */
    private static boolean covers(Draft k, Draft r, Part p) {
        boolean sameTypes = k.types().isEmpty() || (!r.types().isEmpty() && k.types().containsAll(r.types()));
        boolean sameAges = (k.minAge() == null || (r.minAge() != null && k.minAge() <= r.minAge()))
                && (k.maxAge() == null || (r.maxAge() != null && k.maxAge() >= r.maxAge()));
        String quote = CardCheck.squash(p.quote());
        return sameTypes && sameAges && k.parts().stream().anyMatch(x -> x.unit().n() == p.unit().n()
                && (CardCheck.squash(x.quote()).contains(quote) || !ConditionText.hasCondition(remove(p.quote(), x.quote()))));
    }

    private boolean needsDirect(Unit u, List<Draft> questions, boolean lost, boolean skipped, List<String> types, boolean groupAsked) {
        String rest = u.text();
        for (Draft q : questions) {
            for (Part p : q.parts()) {
                if (p.unit().n() == u.n()) {
                    rest = remove(rest, p.quote());
                }
            }
        }
        String unknown = withoutKnown(rest, types);
        if (skipped && questions.isEmpty() && !lost && ConditionText.procedure(u.text())) {
            return false;
        }
        if (!questions.isEmpty() && !lost) {
            unknown = CATEGORY.matcher(LABEL.matcher(unknown).replaceFirst(" ")).replaceAll(" ");
            if (ConditionText.letters(unknown) < 3) {
                return false;
            }
        }
        if (u.field() == QuestionInput.Field.DESCRIPTION && skipped && !lost && input.units().get(0).field().eligibility()) {
            return false;   // 자격 칸이 따로 있으면 설명은 취지를 되풀이할 뿐이다
        }
        if (lost) {
            return true;
        }
        if (!u.field().eligibility()) {
            boolean noEligibility = !input.units().get(0).field().eligibility();
            if (noEligibility && questions.isEmpty() && ConditionText.group(withoutKnown(u.text(), types)) && !groupAsked) {
                return true;
            }
            return ConditionText.strong(unknown) && ConditionText.hasCondition(unknown);
        }
        if (questions.isEmpty()) {
            if (ConditionText.heading(u.text())) {
                return false;
            }
            boolean known = !unknown.equals(rest);
            return ConditionText.hasCondition(unknown) || !(skipped || known);
        }
        return ConditionText.hasCondition(unknown);
    }

    /** 이미 확인한 나이 · 시도와 유형 이름 · 번호를 뺀 나머지. */
    private String withoutKnown(String text, List<String> types) {
        String t = text;
        for (String type : types) {
            t = t.replace(type, " ");
        }
        t = NUMBERING.matcher(t).replaceAll(" ");
        String min = policy.minAge() == null ? null : String.valueOf(policy.minAge());
        String max = policy.maxAge() == null ? null : String.valueOf(policy.maxAge());
        if (min != null && max != null) {
            t = t.replaceAll("만?\\s*" + min + "\\s*세?\\s*(이상)?\\s*(~|∼|-|–|부터|에서|,)?\\s*만?\\s*" + max + "\\s*세\\s*(이하|까지)?", " ");
        }
        if (min != null) {
            t = t.replaceAll("만?\\s*(?<!\\d)" + min + "\\s*세\\s*이상", " ");
        }
        if (max != null) {
            t = t.replaceAll("만?\\s*(?<!\\d)" + max + "\\s*세\\s*(이하|까지)", " ");
        }
        return withoutSido(t);
    }

    /** "서울에 거주하는"처럼 매칭이 이미 확인한 시도 조건만 뺀다. 시 · 군 · 구가 적혀 있으면 확인한 것이 아니다. */
    private String withoutSido(String text) {
        if (policy.sido().size() != 1) {
            return text;
        }
        String code = policy.sido().iterator().next();
        String full = sido.displayName(code).orElse("");
        String name = full.length() < 2 ? "" : full.substring(0, 2);
        if (name.isEmpty() || !text.contains(name)) {
            return text;
        }
        String place = Pattern.quote(name) + "(특별시|광역시|특별자치시|특별자치도|시|도)?";
        String without = text.replaceAll(place + "(민|에|내)?\\s*(주민등록(을|상)?\\s*(주소(지)?(를|가)?)?\\s*)?(에\\s*)?(실제\\s*)?(거주|주소를? 둔|주민등록(을)? 둔)?\\s*(하는|하고 있는|중인|인)?", " ");
        return LOCAL.matcher(without).find() ? text : without;
    }

    /** 띄어쓰기 · 기호 차이를 무시하고 근거를 한 번 뺀다. */
    static String remove(String text, String quote) {
        StringBuilder pattern = new StringBuilder();
        for (char c : CardCheck.squash(quote).toCharArray()) {
            if (!pattern.isEmpty()) {
                pattern.append("[^\\p{L}\\p{N}]*");
            }
            pattern.append(Pattern.quote(String.valueOf(c)));
        }
        return pattern.isEmpty() ? text : Pattern.compile(pattern.toString()).matcher(text).replaceFirst(" / ");
    }

    private static String quotes(List<Part> parts) {
        StringBuilder s = new StringBuilder();
        parts.forEach(p -> s.append(p.quote()).append('\n'));
        return s.toString();
    }

    private static String line(String s) {
        return s.replaceAll("\\s+", " ").strip();
    }

    record Part(Unit unit, String quote) {
    }

    /** @param goodYes '네'가 조건에 맞는 답인가 · @param hard 다른 답이면 신청하기 어려운가(아니면 물어보기) */
    record Draft(String question, boolean goodYes, boolean hard, List<Part> parts, boolean anyOf, List<String> types,
                 Integer minAge, Integer maxAge, Topic topic) {
    }

    record Rejected(Draft draft, String reason) {
    }

    record Drafts(List<String> types, List<Draft> kept, List<Rejected> rejected, Set<Integer> skip) {
    }
}
