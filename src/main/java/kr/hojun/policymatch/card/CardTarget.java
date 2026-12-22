package kr.hojun.policymatch.card;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 신청 대상 묶음(닫힌 목록).
 *
 *  - ANYONE  누구나(나이 · 지역 · 소득 · 취업 여부 같은 일반 조건만 있음 — 그 조건은 매칭이 이미 봤다)
 *  - SPECIAL 특정 대상만 신청할 수 있음. 추천에서 빼고, 문장에 그 대상이 적혀 있을 때만 넣는다
 *  - COMMON  흔한 대상. 빼지 않고 화면에 표시하며, 문장과 맞지 않으면 뒤로 보낸다
 *
 * words 는 두 곳에서 쓴다: ① 문장에 그 대상이 적혀 있는가(AI 가 아니라 이 낱말로만 판단) ② 배치가 붙인 대상의 원문 근거에
 * 그 대상의 낱말이 실제로 있는가. 띄어쓰기는 무시한다.
 *
 * 배경: docs/decisions.md D-054
 */
public enum CardTarget {

    ANYONE("누구나", Group.ANYONE, "아래에 해당하지 않는 모든 정책", List.of()),

    DISABLED("장애인", Group.SPECIAL, "장애인만", List.of("장애")),
    BORDERLINE("경계선지능", Group.SPECIAL, "경계선지능 · 느린학습자만", List.of("경계선", "느린학습")),
    CARE_LEAVER("자립준비청년", Group.SPECIAL, "보호종료 · 아동복지시설 · 위탁가정에서 나온 청년만",
            List.of("자립준비", "보호종료", "보호가종료", "보육원", "아동복지시설", "양육시설", "위탁가정", "가정위탁", "시설퇴소",
                    "시설에서퇴소", "쉼터", "그룹홈", "공동생활가정")),
    NORTH_KOREAN("북한이탈주민", Group.SPECIAL, "북한이탈주민만", List.of("북한이탈", "탈북", "새터민")),
    MULTICULTURAL("다문화 · 이주배경", Group.SPECIAL, "다문화가족 · 결혼이민자 · 외국인 · 재외동포만",
            List.of("다문화", "이주배경", "이민", "이주민", "외국인", "귀화", "유학생", "동포", "외국국적", "고려인")),
    VETERAN("보훈대상자", Group.SPECIAL, "국가유공자 · 보훈대상자 · 취업지원대상자만", List.of("보훈", "유공자", "취업지원대상자", "유가족")),
    SOLDIER("군인", Group.SPECIAL, "복무 중인 군인 · 전역(예정) 장병 · 병역의무 이행자만",
            List.of("군인", "군복무", "복무중", "현역", "장병", "입대", "입영", "전역", "병사", "사회복무", "공익근무", "제대군인", "제대하", "제대후", "제대했", "간부",
                    "부사관", "장교", "병역", "국군")),
    ISOLATED("고립 · 은둔", Group.SPECIAL, "고립 · 은둔 청년만",
            List.of("고립", "은둔", "집밖", "방에만", "집에만", "방에서안", "사람을안만")),
    CARER("가족돌봄", Group.SPECIAL, "아픈 가족을 돌보는 청년만",
            List.of("가족돌봄", "영케어러", "간병", "간호하", "아픈가족", "가족을돌", "부모님을돌", "엄마를돌", "아빠를돌", "할머니를돌", "할아버지를돌",
                    "동생을돌", "돌봄청년")),
    ILLNESS("특정 질환", Group.SPECIAL, "특정 병 · 정신질환이 있는 사람만",
            List.of("질환", "환자", "암에", "암을", "희귀", "난치", "중독", "조현", "당뇨", "결핵", "정신장애", "투병")),
    SINGLE_PARENT("한부모 · 청소년부모", Group.SPECIAL, "한부모 · 미혼모 · 미혼부 · 청소년부모만",
            List.of("한부모", "청소년부모", "미혼모", "미혼부", "미혼부모", "혼자아이", "혼자애", "혼자키우", "혼자서아이", "싱글맘", "싱글대디")),
    ORGANIZATION("기관 · 기업", Group.SPECIAL,
            "개인이 신청할 수 없음: 대학 · 지자체 · 연구기관 · 운영기관 · 직원을 고용한 기업이 신청하거나, 신청 자체가 없는 사업", List.of()),
    OTHER_SPECIAL("그 밖의 특정 대상", Group.SPECIAL,
            "위에 없는 좁은 집단만: 전세사기 · 범죄 피해자, 학교 밖 청소년, 특정 직업 · 자격 · 학교 · 선수 등", List.of()),

    STUDENT("재학생", Group.COMMON, "학교에 다니는 학생만(고등학생 · 대학생 · 대학원생)",
            List.of("재학", "휴학", "대학생", "대학원생", "고등학생", "학생", "등록금", "학교다니", "학교를다니")),
    WORKER("재직자", Group.COMMON, "회사에 다니는 근로자만", List.of("재직", "직장", "회사", "근로자", "출근", "퇴근", "월급", "야근")),
    FOUNDER("창업자 · 사업자", Group.COMMON, "예비창업자 · 창업기업 · 소상공인만",
            List.of("창업", "사업을", "사업자", "사업시작", "내사업", "사업하", "기업가", "가게", "스타트업", "자영업", "소상공", "프리랜서")),
    FAMILY("신혼 · 임신 · 양육", Group.COMMON, "신혼부부 · 임신 · 출산 · 아이를 키우는 가정만",
            List.of("신혼", "결혼", "임신", "출산", "육아", "양육", "아이를", "아이가", "아이와", "아이키", "아이낳", "아동", "신생아", "아기", "자녀", "배우자", "산모", "태어")),
    FARMER("농어업인", Group.COMMON, "농업 · 어업 · 임업인, 귀농 · 귀어(예정)자만",
            List.of("농업", "농사", "농민", "영농", "귀농", "귀촌", "어업", "귀어", "임업", "축산", "농부", "농어", "농지", "농촌", "어촌")),
    ARTIST("예술인", Group.COMMON, "예술인 · 예술 전공자만", List.of("예술", "작가", "화가", "연극", "음악", "무용", "작곡", "영화감독")),
    LOW_INCOME("기초수급 · 차상위", Group.COMMON, "기초생활수급자 · 차상위계층만", List.of("수급", "차상위", "기초생활", "저소득"));

    private final String label;
    private final Group group;
    private final String meaning;
    private final List<String> words;

    CardTarget(String label, Group group, String meaning, List<String> words) {
        this.label = label;
        this.group = group;
        this.meaning = meaning;
        this.words = words;
    }

    public String label() {
        return label;
    }

    public Group group() {
        return group;
    }

    public String meaning() {
        return meaning;
    }

    /** 원문 근거에 이 대상의 낱말이 있는가. 낱말 목록이 없는 대상(기관 · 그 밖)은 근거 자체가 있는지만 본다. */
    public boolean wordIn(String text) {
        if (words.isEmpty()) {
            return true;
        }
        String t = squash(text);
        return words.stream().anyMatch(t::contains);
    }

    /**
     * 문장에 적힌 대상. "장애인은 아닌데"처럼 낱말 바로 뒤에서 부정하면 뺀다.
     * 특정 대상을 추천에 넣을지는 이 결과만으로 정한다.
     */
    public static Set<CardTarget> mentioned(String sentence) {
        Set<CardTarget> out = EnumSet.noneOf(CardTarget.class);
        String t = squash(sentence);
        for (CardTarget target : values()) {
            if (target.words.stream().anyMatch(w -> affirmed(t, w))) {
                out.add(target);
            }
        }
        return out;
    }

    private static boolean affirmed(String text, String word) {
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
            boolean negatedBefore = at > 0 && text.charAt(at - 1) == '비' && "장애".equals(word);
            String after = text.substring(at + word.length(), Math.min(text.length(), at + word.length() + 6));
            if (!negatedBefore && !after.contains("아니") && !after.contains("아닌") && !after.contains("아닙") && !after.contains("말고")) {
                return true;
            }
        }
        return false;
    }

    public static Optional<CardTarget> of(String name) {
        for (CardTarget t : values()) {
            if (name != null && t.name().equals(name.strip())) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    static String squash(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "");
    }

    public enum Group { ANYONE, SPECIAL, COMMON }
}
