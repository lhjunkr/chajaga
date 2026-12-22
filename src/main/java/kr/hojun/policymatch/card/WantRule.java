package kr.hojun.policymatch.card;

import static kr.hojun.policymatch.card.CardKind.CASH;
import static kr.hojun.policymatch.card.CardKind.COST;
import static kr.hojun.policymatch.card.CardKind.COUNSEL;
import static kr.hojun.policymatch.card.CardKind.EDUCATION;
import static kr.hojun.policymatch.card.CardKind.ETC;
import static kr.hojun.policymatch.card.CardKind.HOUSING;
import static kr.hojun.policymatch.card.CardKind.JOB;
import static kr.hojun.policymatch.card.CardKind.LOAN;

import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.hojun.policymatch.need.NeedTag;

/**
 * 원하는 것(필요 태그 15개)마다 카드의 '주는 것'이 무엇이어야 맞는가. AI 가 고른 정책도 이 표에 맞지 않으면 추천하지 않는다.
 *
 * 예: 생활비가 필요하면 신청자가 현금을 받는 정책만 맞다. 취업 상담 · 월세 이자 지원은 생활비가 아니다.
 * 문장이 상담을 직접 원하면(ASK_COUNSEL) 어느 태그든 상담도 맞는 것으로 본다. 예: "전세 사기가 걱정돼요" → 계약 상담.
 *
 * 배경: docs/decisions.md D-054
 */
public final class WantRule {

    private static final Map<NeedTag, Set<CardKind>> ALLOWED = new EnumMap<>(NeedTag.class);

    static {
        ALLOWED.put(NeedTag.RENT, EnumSet.of(COST, CASH, LOAN));
        ALLOWED.put(NeedTag.HOME, EnumSet.of(HOUSING, LOAN, COST));
        ALLOWED.put(NeedTag.CASH, EnumSet.of(CASH));
        ALLOWED.put(NeedTag.SAVING, EnumSet.of(ETC, CASH));
        ALLOWED.put(NeedTag.LOAN, EnumSet.of(LOAN, COST, COUNSEL));
        ALLOWED.put(NeedTag.JOB_SEEK, EnumSet.of(COUNSEL, EDUCATION, COST, CASH, JOB));
        ALLOWED.put(NeedTag.JOB_OPENING, EnumSet.of(JOB));
        ALLOWED.put(NeedTag.STARTUP, EnumSet.of(CASH, COST, LOAN, EDUCATION, COUNSEL, ETC));
        ALLOWED.put(NeedTag.WORKER, EnumSet.of(CASH, COST, COUNSEL, EDUCATION, ETC));
        ALLOWED.put(NeedTag.TUITION, EnumSet.of(CASH, COST, LOAN, EDUCATION));
        ALLOWED.put(NeedTag.SKILL, EnumSet.of(EDUCATION, COST));
        ALLOWED.put(NeedTag.HEALTH, EnumSet.of(COUNSEL, COST));
        ALLOWED.put(NeedTag.CULTURE, EnumSet.of(COST, CASH, EDUCATION, ETC));
        ALLOWED.put(NeedTag.TRANSPORT, EnumSet.of(COST, CASH));
        ALLOWED.put(NeedTag.FAMILY, EnumSet.of(CASH, COST, LOAN, HOUSING, COUNSEL));
    }

    /** 태그가 붙지 않았어도 이것을 주면 후보에 넣는다. 종류만으로 뜻이 분명한 태그에만 둔다. */
    private static final Map<NeedTag, CardKind> PRIMARY = Map.of(
            NeedTag.CASH, CASH, NeedTag.LOAN, LOAN, NeedTag.HOME, HOUSING, NeedTag.JOB_OPENING, JOB, NeedTag.SKILL, EDUCATION);

    private static final List<String> COUNSEL_WORDS = List.of("상담", "사기", "법률", "조언", "신고", "억울", "부당", "물어볼", "이야기를", "이야기하");

    private WantRule() {
    }

    public static Set<CardKind> allowed(NeedTag want) {
        return ALLOWED.get(want);
    }

    /** 원하는 것 중 하나라도 이 정책이 주는 것과 맞는가. 원하는 것을 모르면(빈 목록) 확인할 기준이 없으므로 맞는 것으로 둔다. */
    public static boolean fits(Collection<NeedTag> wants, Set<CardKind> kinds, boolean asksCounsel) {
        if (wants.isEmpty() || (asksCounsel && kinds.contains(COUNSEL))) {
            return true;
        }
        return wants.stream().anyMatch(w -> ALLOWED.get(w).stream().anyMatch(kinds::contains));
    }

    public static boolean primary(Collection<NeedTag> wants, Set<CardKind> kinds) {
        return wants.stream().map(PRIMARY::get).anyMatch(k -> k != null && kinds.contains(k));
    }

    /** 문장이 상담을 직접 원하는가. */
    public static boolean asksCounsel(String sentence) {
        String t = CardTarget.squash(sentence);
        return COUNSEL_WORDS.stream().anyMatch(t::contains);
    }
}
