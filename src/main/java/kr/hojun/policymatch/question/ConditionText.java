package kr.hojun.policymatch.question;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import kr.hojun.policymatch.guide.GuideText;

/**
 * 원문을 문장으로 나누고, 그 문장에 자격 조건이 적혀 있는지 낱말로 본다. DB · 네트워크 없이 값만으로 정한다.
 * AI 가 "조건이 아니다"라고 한 문장도 여기 낱말에 걸리면 화면의 '직접 확인하세요'로 보낸다 — 넓게 잡아 빠뜨리지 않는 쪽을 고른다.
 *
 * 배경: docs/decisions.md D-055
 */
final class ConditionText {

    /** 문장 끝(~다. ~함.) 뒤와, 줄 안에 이어 적은 글머리표 앞에서 나눈다. */
    private static final Pattern BREAK = Pattern.compile("(?<=[가-힣)]\\.)\\s+(?=\\S)|\\s+(?=[①-⑳□■○◦●※▶])");

    private static final Pattern FREE = Pattern.compile(
            "((소득|재산|나이|연령|학력|전공|경력|성별|지역|거주지|취업 ?여부|자격)[ ,·및/]*)+[^,.\\n]{0,14}?(무관|제한 ?없|기준 ?없|기준은 ?없|관계 ?없)[가-힣]*"
            + "|신청 ?대상 ?[:：][^\\n]*일반인[^\\n]*|[^,.\\n]*[도] (지원|신청|참여) ?가능[^,.\\n]*");

    private static final Pattern CONDITION = Pattern.compile("제외|불가|제한|한함|한하여|한정|할 수 없|거주|주민등록|주소|전입|무주택|주택 ?소유|유주택|세대주|세대원"
            + "|1인 ?가구|미취업|취업|구직단념|실업|실직|이직|재직|근로자|근무|재학|휴학|졸업|수료|대학생|학생|소득|재산|자산|차량|자동차|보증금|연체|신용|채무|가입|수급|차상위"
            + "|미혼|기혼|혼인|신혼|부부|임신|출산|자녀|한부모|장애|경계선|자립준비|보호종료|퇴소|북한|다문화|외국인|국적|군인|복무|병역|제대|창업|사업자|업력|농업|어업|영농|귀농"
            + "|예술인|면허|자격증|학력|학위|전공|경력|중복|동의|추천|해당하는|해당되는|인정하는|이력|피해");

    /** 자격 칸이 아닌 곳(설명 · 지원 내용 · 기타)에서 조건으로 보는 낱말. 받는 내용의 숫자까지 걸리지 않게 좁힌다. */
    private static final Pattern STRONG = Pattern.compile("(신청|지원|사업|참여|모집|이용|교육|가입) ?대상|대상 ?[:：)]|대상자|(지원|신청|참여|참가|응시|가입) ?자격|자격 ?(요건|조건|기준)|결격|업력 ?[:：]|제외|불가|한함|한하여|한정|할 수 없|거주|무주택|재직"
            + "|미취업|재학|소득[^\\n]{0,20}(이하|이내|미만)|중복"
            + "|이상[^\\n]{0,24}(이용|사용|참여|근무|거주|응시|납입)[^\\n]{0,6}(시|경우|해야|하는 자)|동의(해야|하여야|가 필요)|(청년|자|분|신청인)[은는][^\\n]{0,40}(해야|하여야)|\\d ?회 ?(지원|한도|까지|만 )");
    /** 자격 칸이 없는 정책에서, 누구를 위한 사업인지 드러내는 말. */
    private static final Pattern GROUP = Pattern.compile("(대학\\(?원?\\)?생|재학생|졸업생|근로자|직장인|구직자|신혼부부|농업인|어업인|예술인|창업자|창업기업|장애인|군인|장병|한부모|임산부|무주택자?|세대주)"
            + "(이|가|에게|의|을|를|은|는| ?등| ?대상|로|,|·|\\s)");
    /** 받는 내용 · 절차 · 문의처를 적은 줄. AI 도 조건이 아니라고 한 문장에만 쓴다. */
    private static final Pattern NOT_CONDITION = Pattern.compile("본인 ?부담|자부담|대출 ?(금리|한도|기간)|지원 ?(금액|한도)|상환|인센티브|연장 ?불가|감면|이자율|소진|우대|가점"
            + "|계좌|통장|영업점|입금|취급|지급 ?(함|가능|불가|신청)|접수|서류|문의|고객센터|콜센터|상담센터|고용센터 ?찾기|확인할 수 있|명칭|성공수당");
    /** 위 낱말이 있어도 신청을 막는 말이 있으면 조건이다. */
    private static final Pattern BLOCKS = Pattern.compile("제외(?!한|하고|된|하면)|\\d ?회|신청 ?불가|참여 ?불가|이용 ?불가|할 수 없|신청 ?대상|지원 ?대상");

    private static final Pattern HEADING = Pattern.compile("^[^\\p{L}\\p{N}]*([0-9]{1,2}[.)]\\s*)?((지원|신청|사업|참여|모집|이용|선정|제한|응시|입주|교육)?\\s*(대상|자격|요건|조건|기준|제외)(\\s*(및|·|,)?\\s*(대상|자격|요건|조건|기준|내용|방법))?(자)?)?[^\\p{L}\\p{N}]*$");

    private ConditionText() {
    }

    /** 원문 칸 하나 → 문장들. 글자는 바꾸지 않고 앞뒤 공백만 뗀다. */
    static List<String> split(String raw) {
        List<String> out = new ArrayList<>();
        for (String line : GuideText.aiInput(raw).split("\n")) {
            for (String part : BREAK.split(line.strip())) {
                String s = part.strip();
                if (letters(s) >= 2) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    /** 남은 글에 조건이 있는가. '소득 무관'처럼 조건이 없다는 말은 먼저 지운다. */
    static boolean hasCondition(String text) {
        String t = FREE.matcher(text).replaceAll(" ");
        return t.chars().anyMatch(Character::isDigit) || CONDITION.matcher(t).find();
    }

    static boolean strong(String text) {
        String t = FREE.matcher(text).replaceAll(" ");
        return STRONG.matcher(t).find() && !procedure(t);
    }

    /** 신청 대상이라고 적은 줄인가. 아니면 설명에서 짐작한 대상이다. */
    static boolean explicit(String text) {
        return STRONG.matcher(text).find();
    }

    static boolean group(String text) {
        return GROUP.matcher(text).find() && !procedure(text);
    }

    /** 받는 내용 · 절차 · 문의처인가(신청을 막는 말이 없을 때만). */
    static boolean procedure(String text) {
        return NOT_CONDITION.matcher(text).find() && !BLOCKS.matcher(text).find();
    }

    static boolean heading(String text) {
        return HEADING.matcher(text).matches();
    }

    static int letters(String s) {
        return (int) s.chars().filter(Character::isLetterOrDigit).count();
    }
}
