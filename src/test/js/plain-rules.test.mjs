// plain-rules.js 의 계산을 Node 로 확인한다. PlainRulesTest(JUnit)가 부른다. 직접: node src/test/js/plain-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/plain-rules.js", import.meta.url), "utf8"));
const P = globalThis.ChajagaPlain;
const count = (list, original, ages) => { const r = P.conditions(list, original, ages); return [r.show, r.hidden, r.skipped.length]; };

// 신청자의 조건이 아닌 문장. 모두 원문에 실제로 있는 글이다
for (const s of ["1. 대출실행 후 2년(24회차) 범위내에서 매월 약정일에 임대인 통장으로 지급",
  "2. 대출실행 후 매 1년마다 차주로부터 월세금 지급신청서를 제출받고 월세금을 연체한 경우에는 대출금지급을 중단하고 기한의 이익 상실(타목적물 전입하여 보증부 월세가 유지되는 경우 제외)",
  "※ 다만, 전회차 대출 실행 후 발생된 연체가 당회자 대출금 실행 전에 해소된 경우 당회차 월세금은 지급할 수 있음", "납입한도는 5만원 단위로 가능(납입한도 중도 변경 불가)",
  "- 사업대상 : 총 200명/년", "□ 구인업체, 취업 시기, 취업조건에 따라서 단계별 추진", "취약계층 우선선발(기초생활수급자, 차상위계층 등)", "- 취업지원 대상자 가점(5~10%)",
  "- 학력, 전공, 성별, 연령 제한 없음", "□ 지원대상", "해당사항 없음", "○ (구직활동확인) 고용24 구직등록확인증 또는 채용포털 구직활동확인서 제출"]) assert.equal(P.skippable(s), true, s);
// 비슷해 보이지만 조건이다 → 빼면 안 된다
for (const s of ["농수산계열 2년제 대학 이상 졸업자(영어농 증빙자료 제출)", "(모집공고일 기준 1985.5.2. ~ 2006.5.1. 사이의 출생자 / 사회배려청년 우대)", "중랑구 거주 또는 활동하는 19~39세 청년(중랑구 거주자 우선선발)",
  "ㅇ 학력·경력·연령제한 없음(단, 임용일 기준 60세(정년) 미만)", "필요 자격: 의사면허증 소지자, 인턴과정 수료자, 사직 전공의 우대", "- 주 소 : 2025.12.31.(이전)부터 지급일까지 계속 진주시에 주민등록을 둔 자",
  "고용보험에 가입된 단기근로자는 별도의 증빙자료(근로계약서 등) 제출 시만 사업참여 가능", "※팀장 포함 4~6인으로 구성된 팀으로 모집(개인신청 불가)", "주거급여수급자(우대형)인 경우 농협은행 및 기업은행 대출신청 불가",
  "신청일 기준 주민등록상 부산시 거주", "중복대출 금지"]) assert.equal(P.skippable(s), false, s);

assert.deepEqual(count(["- 신청일 기준 주민등록상 부산시 거주", "○ 연소득 7000만원 이하"]), [["신청일 기준 주민등록상 부산시 거주", "연소득 7000만원 이하"], 0, 0]);
assert.deepEqual(count(["신청자격: 무주택자", "실업급여 수급자 제외"]), [["무주택자", "실업급여 수급자가 아님"], 0, 0], "제외는 '네'로 답할 수 있는 글로 바꾼다");
assert.deepEqual(count(["농외소득 3천7백만원 이상인 자 제외"]), [["농외소득 3천7백만원 미만"], 0, 0]);
assert.deepEqual(count(["무주택자", "대한민국 국민", "연소득 7000만원 이하", "부산시 거주"]), [["무주택자", "대한민국 국민", "연소득 7000만원 이하"], 1, 0], "최대 3개, 넘으면 센다");
for (const s of ["○ 임차 전용면적 85㎡ (수도권을 제외한 도시지역이 아닌 읍 또는 면지역은 100㎡) 이하 주택(주거용 오피스텔은 85㎡이하 포함)", "□ 신용도 : 아래 요건을 모두 충족하는 자", "※ 단, 쉐어하우스는 면적 제한 없음",
  "주거급여수급자(우대형)인 경우 농협은행 및 기업은행 대출신청 불가", "간호사: 면허 소지자", "학점은행제 재학생 가능"]) assert.deepEqual(count([s]), [[], 1, 0], s);
// 하나만 맞으면 되는 목록은 '모두 해당하나요?'로 묻지 않는다
assert.deepEqual(count(["다음 중 하나에 해당하는 자", "무주택자", "대한민국 국민"]), [[], 3, 0]);
assert.deepEqual(count(["무주택자"], "대한민국 국민\n아래 중 하나\n- 무주택자\n- 세대주"), [[], 1, 0], "원문에서 그 말 뒤에 있던 문장");
assert.deepEqual(count(["1인 사업자", "그밖의 소득활동을 하는 여성"]), [[], 2, 0], "같은 것을 정하는 조건이 둘");
assert.deepEqual(count(["기준 중위소득 150% 이하", "기준 중위소득 100% 이하", "무주택자"]), [["무주택자"], 2, 0]);
assert.deepEqual(count([{ text: "취업 상태: 미취업자", own: true }]), [["취업 상태: 미취업자"], 0, 0]);
assert.deepEqual(count(["만 19 ~ 34세 이하인 자"], "", [19, 34]), [[], 0, 0], "이미 맞춰 본 나이");
assert.deepEqual(count(["만 34세 이하"], "", [19, 39])[0], ["만 34세 이하"], "나이가 다르면 묻는다");

const amounts = (t) => P.amounts(t);
assert.deepEqual(amounts("보증금 최대 4,500만원 이내, 월세금 최대 1,200만원"), ["보증금 최대 4,500만원", "월세 최대 1,200만원"]);
assert.deepEqual(amounts("개인 700만원(문학 500만원, 시 300만원) / 단체 2,000만원"), ["개인 700만원(문학 500만원, 시 300만원)", "단체 2,000만원"]);
assert.deepEqual(amounts("1회 15,000천원(1년차 10,000천원)"), ["1회 1,500만원(1년차 1,000만원)"]);
for (const t of ["연간 농지 임차료 최대 70%, 300만원 한도", "월 20만원, 최대 10개월", "월 지급한도 : 일반 디자인 15만원, 영상제작 20만원", "매월 10만원 저축 시 (차상위 이하) 30만원, (차상위 초과) 10만원",
  "서비스 1회당 1급 유형 8만원, 2급 유형 7만원", "면접 1회당 5만원, 최대 50만원"]) assert.deepEqual(amounts(t), [t], "나누면 뜻이 바뀐다");

const money = (title, summary, amount, period) => { const m = P.money({ summary, amount, period }, title); return [m.label, m.period]; };
assert.deepEqual(money("보증부 월세대출", "청년에게 낮은 이자로 월세 대출을 지원해요", "최대 1,200만원", "25개월 만기 일시상환(최장 10년 5개월 이용 가능)"), ["빌릴 수 있는 금액", "대출 기간: 25개월 뒤 한 번에 갚기(최장 10년 5개월까지)"]);
assert.deepEqual(money("전세자금 대출이자 지원", "신혼부부에게 대출이자를 지원해요", "연 100만원", "최대 2년"), [null, "지원 기간: 최대 2년"], "이자 지원은 빌리는 돈이 아니다");
assert.deepEqual(money("청년 월세 지원", "월세를 지원해요", "월 20만원", "12개월"), [null, "받는 기간: 12개월"]);

const docs = (t) => { const r = P.documents(t); return r && [r.items, r.more, r.elsewhere]; };
assert.deepEqual(docs("신분증, 주민등록등본, 소득확인서류, 확정일자부 임대차(전세)계약서 사본, 임차주택 건물 등기사항 전부 증명서\n기타 심사 시 필요한 서류 추가 징구 가능"),
  [["신분증", "주민등록등본", "소득확인서류", "확정일자부 임대차(전세)계약서 사본", "임차주택 건물 등기사항 전부 증명서"], "ask", false]);
assert.deepEqual(docs("① 신청서(서식 1, 서식 2)\n② 통장사본 등"), [["신청서(서식 1, 서식 2)", "통장사본"], "etc", false]);
assert.deepEqual(docs("주민등록초본\n혼인관계증명서"), [["주민등록초본", "혼인관계증명서"], null, false]);
for (const t of ["공고문 참조", "☞ 자세한 내용은 붙임파일을 확인해주시기 바랍니다."]) assert.deepEqual(docs(t), [[], null, true]);
for (const t of ["해당없음", "-", "", null]) assert.deepEqual(docs(t), [[], null, false]);
for (const t of ["○ 공통서류 : 지원신청서\n - 재학증명서", "통장사본 또는 신분증 중 택 1부", "참여신청서, 완납증명서 6. 주민등록 초본 7. 과세표준증명", "(필수) 신청서, 졸업증명서, (선택) 증빙서류"]) assert.equal(P.documents(t), null, "나눌 수 없으면 원문: " + t);

for (const t of ["○ 방문 신청\n제출서류 : 지원금 신청서, 통장사본", "4. 구비서류\n - 신분증", "❍ 제출서류\\r\n ① 신청서"]) assert.equal(P.papersIn(t), true, t);
for (const t of ["온라인 신청서 작성 및 제출서류 업로드", "① 신청서류 접수(읍면동)", "구비서류 제출", null]) assert.equal(P.papersIn(t), false, t);

const dictionary = [{ name: "주민등록등본" }, { name: "가족관계증명서" }];
assert.equal(P.sameDocument("주민등록 등본 1부", dictionary), dictionary[0]);
assert.equal(P.sameDocument("가족관계증명서(상세)", dictionary), dictionary[1]);
for (const t of ["부모의 가족관계증명서", "주민등록등본 또는 초본"]) assert.equal(P.sameDocument(t, dictionary), null, "비슷한 이름에는 링크를 붙이지 않는다");

const off = (t, modes = []) => { const r = P.offline(t, modes); return [r.label, r.only]; };
assert.deepEqual(off("읍면동 행정복지센터 방문 신청"), ["방문", true]);
assert.deepEqual(off("직접 방문 또는 우편 제출"), ["방문 · 우편", true]);
assert.deepEqual(off("□ 온라인 신청: 기금e든든 홈페이지\n□ 은행 방문 신청", ["ONLINE", "OFFLINE"]), ["방문", false]);
assert.deepEqual(off("방문 또는 이메일 접수(a@korea.kr)"), ["방문", false]);
for (const t of ["온라인 신청만 가능(방문접수 불가)", "이메일, 우편, 방문접수 및 기타 방법을 통한 지원 불인정", "전자우편 제출", "온라인 신청 및 방문 이용", null]) assert.deepEqual(off(t), [null, false], t);
// parts.js 의 숫자 굵게. 화면 없이 굵은 글만 모은다
const page = {}, tag = () => ({ kids: [], setAttribute() {}, append(c) { this.kids.push(c); } });
new Function("window", "document", readFileSync(new URL("../../main/resources/static/js/parts.js", import.meta.url), "utf8"))(page, { createElement: tag });
const strong = (t) => page.Parts.bold(t).filter((p) => typeof p !== "string").map((p) => p.kids.join("").trim());
for (const [t, want] of [["12:00~13:00 점심시간 제외", ["12", "00~13", "00"]], ["3 점검", ["3"]], ["2점포", ["2"]], ["80점", ["80점"]], ["80점 이상", ["80점"]], ["80점을 넘으면", ["80점"]], ["80점이상", ["80점"]], ["4,500만원", ["4,500만원"]]]) assert.deepEqual(strong(t), want, t);
console.log("plain-rules OK");
