// apply-rules.js 의 계산을 Node 로 확인한다. ApplyRulesTest(JUnit)가 부른다. 직접: node src/test/js/apply-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/apply-rules.js", import.meta.url), "utf8"));
const A = globalThis.ChajagaApply;

// 원문에 실제로 있는 모양
const paths = [
  ["* 복지로 온라인신청 경로: 복지로 로그인 > 서비스 신청 > 복지서비스 신청 > 복지급여 신청 > 전국민 마음투자 지원사업", "복지로 로그인 > 서비스 신청 > 복지서비스 신청 > 복지급여 신청 > 전국민 마음투자 지원사업"],
  ["ㅇ (오프라인)  주소지 관할 고용센터 방문\nㅇ (온라인) 고용24홈페이지-취업지원-국민취업지원제도-취업지원신청", "고용24홈페이지 > 취업지원 > 국민취업지원제도 > 취업지원신청"],
  ["인터넷 접수(서귀포시 홈페이지 → 시민참여 → 아르바이트 모집)", "서귀포시 홈페이지 > 시민참여 > 아르바이트 모집"],
  ["□ (온라인) 고용24(work24.go.kr)에 로그인 후, \"취업지원 > 취업역량강화\" 메뉴로 이동하여 구직자취업역량 강화프로그램 클릭", "취업지원 > 취업역량강화"],
  ["정부24 홈페이지 접속  → 거제 청년 스펙-UP 지원사업 검색 → 신청서 등 작성(시스템 입력)", "정부24 홈페이지 접속 > 거제 청년 스펙-UP 지원사업 검색"],
];
for (const [text, want] of paths) assert.equal(A.menuPath(text), want);

// 절차 · 서식 내려받기는 메뉴가 아니다
for (const text of ["사업참여 신청‧심사 → 협약/인턴약정 → 지원금 신청(기업/인턴)", "신청(고용 24 또는 센터 방문) > 신청자 조건 확인", "1차 서류 검토 > 유선 사전 인터뷰",
  "○ 온라인 신청서 제출 → 내부심사 → 개별 통보", "○ 신청양식\n· 광주테크노파크 홈페이지(www.gjtp.or.kr) → [정보마당] → [지원사업공고]", "참여자 고용24 정보 등록 ▶ 프로그램 참여 및 이수",
  "2026-11-04 ~ 11-13 방문 접수", "<당근앱> 을 통한 신청", "", null]) assert.equal(A.menuPath(text), null, text);


const doc = (group, issuer, issueUrl = null) => A.docSource({ group, issuer, issueUrl });
assert.deepEqual(doc("ISSUE", "정부24", "u"), { link: "정부24에서 발급하기", line: null });
assert.deepEqual(doc("ISSUE", "국민건강보험공단(정부24에서도 발급)", "u"), { link: "국민건강보험공단에서 발급하기", line: "정부24에서도 받을 수 있어요." });
assert.deepEqual(doc("ISSUE", "고용24 · 근로복지공단(확인 필요)", "u"), { link: "고용24에서 발급하기", line: "근로복지공단에서도 받을 수 있어요." });
assert.deepEqual(doc("ISSUE", "소속 학교"), { link: null, line: "소속 학교에서 받아요." });
assert.deepEqual(doc("WRITE", "주민센터 · 복지로 서식", "u"), { link: "복지로에서 서식 받기", line: null });
assert.deepEqual(doc("WRITE", "정책마다 다름(공고 첨부 서식)"), { link: null, line: "공고문에 첨부된 서식에 적어요." });
assert.deepEqual(doc("WRITE", "정책마다 다름"), { link: null, line: null });
assert.deepEqual(doc("KEEP", "본인 보관"), { link: null, line: "내가 가지고 있는 서류예요." });
assert.deepEqual(doc(null, null), { link: null, line: null }, "발급처를 모르면 이름만");

assert.deepEqual(A.toSubmitted("PREPARED"), ["MOVED", "SUBMITTED"], "사이트를 열지 않았어도 MOVED 를 거친다");
assert.deepEqual(A.toSubmitted("MOVED"), ["SUBMITTED"]);
["SELECTED", "CHECKED", "SUBMITTED", "APPROVED", "REJECTED", "STOPPED"].forEach((s) => assert.deepEqual(A.toSubmitted(s), [], s));
assert.equal(A.siteName({ code: "alio", name: "잡알리오(공공기관 채용정보)" }), "잡알리오");
assert.equal(A.siteName({ code: "work24", name: "고용24" }), "고용24");
for (const code of ["local_gov", "forms", "youth_portal"]) assert.equal(A.siteName({ code, name: "여러 사이트" }), null);
assert.equal(A.siteName(null), null);
assert.deepEqual(["고용24", "마이홈", "복지로", "K-Startup", "ABC", "사이트 3"].map(A.object), ["고용24를", "마이홈을", "복지로를", "K-Startup을", "ABC을(를)", "사이트 3을"]);
// ---- 신청 방법을 단계로 (D-076). 원문은 모두 실제로 있는 글이다 ----
const cut = (t) => { const r = A.split(t); return r && [r.steps.map((x) => x.text), r.after]; };
assert.deepEqual(cut("① 국가문화예술지원시스템 접속(www.ncas.or.kr)\n    ② 회원가입(단체, 개인 구분 필수)\n    ③ 청년 예술가 지원사업 선택\n    ④ 지원신청서 작성\n    ⑤ 최종제출하기 클릭"),
  [["국가문화예술지원시스템 접속(www.ncas.or.kr)", "회원가입(단체, 개인 구분 필수)", "청년 예술가 지원사업 선택", "지원신청서 작성", "최종제출하기 클릭"], null]);
assert.deepEqual(cut("1. 고용24 접속 \n2. 사업검색\n3. 프로그램 선택 (지역 설정)\n4. 참여신청\n5. 상담 및 참여 안내\n6. 프로그램 참여"),
  [["고용24 접속", "사업검색", "프로그램 선택 (지역 설정)", "참여신청"], "상담 및 참여 안내\n프로그램 참여"], "기관이 하는 일부터는 번호를 붙이지 않는다");
assert.deepEqual(cut("➀ 부산청년플랫폼 접속 → ➁ [일자리] 클릭 → ➂ [취업연수생] 클릭 → ④ 청년부산잡스 취업연수생 바로가기 클릭 ⑤ 회원가입(로그인) → ⑥ 신청하기(온라인 신청서 작성 및 제출서류 스캔 파일 업로드)")[0],
  ["부산청년플랫폼 접속", "[일자리] 클릭", "[취업연수생] 클릭", "청년부산잡스 취업연수생 바로가기 클릭", "회원가입(로그인)", "신청하기(온라인 신청서 작성 및 제출서류 스캔 파일 업로드)"]);
assert.deepEqual(cut("장학금 신청→심사→장학생 선발 및 관리"), [["장학금 신청"], "심사\n장학생 선발 및 관리"]);
assert.deepEqual(cut("신청 → 심사 → 선정 → 지급"), [["신청"], "심사\n선정\n지급"]);
assert.deepEqual(cut("신청(신청자)→접수(읍면동)→조사(시군 조사팀)→지원결정(시군 사업팀)"), [["신청(신청자)"], "접수(읍면동)\n조사(시군 조사팀)\n지원결정(시군 사업팀)"], "신청 다음의 접수는 기관이 한다");
assert.deepEqual(cut("시험 응시 → 광주청년통합플랫폼 접수 → 제출 서류 확인 (자격심사 및 중복지원여부 조회) → 선정안내 및 만족도조사 → 지원금 지급"),
  [["시험 응시", "광주청년통합플랫폼 접수"], "제출 서류 확인 (자격심사 및 중복지원여부 조회)\n선정안내 및 만족도조사\n지원금 지급"]);
assert.deepEqual(cut("① 신청사이트 공고문 확인\n② 신청자격 확인 및 신청서류 제출\n③ 신청서류 검토(심사)")[0], ["신청사이트 공고문 확인", "신청자격 확인 및 신청서류 제출"]);
assert.deepEqual(cut("읍‧면사무소 신청⇒보건의료원 서류확인⇒지급(분할)"), [["읍‧면사무소 신청"], "보건의료원 서류확인\n지급(분할)"]);
assert.deepEqual(cut("ㅇ (신청방법) 참가 지원서 작성 → 이메일 제출(a@naver.com)")[0], ["참가 지원서 작성", "이메일 제출(a@naver.com)"]);
const sub = A.split("1. 협력예매처 회원가입 및 본인인증 진행\n2. 공연, 전시 예매 및 관람\n* 관람일 기준 2025.12.31.까지 사용가능");
assert.deepEqual(sub.steps[1], { text: "공연, 전시 예매 및 관람", lines: "* 관람일 기준 2025.12.31.까지 사용가능" }, "딸린 줄은 그 단계에 둔다");
assert.deepEqual(A.split("신청서 접수(읍·면사무소) → 서류심사 → 지급\n※ 우편 불가").notes, "※ 우편 불가");

// 애매하면 나누지 않는다
for (const t of ["한국산업인력공단 Q-Net(https://www.q-net.or.kr) 원서접수 결제 단계에서, 34세 이하 청년인 경우 별도의 신청 절차 없이 50% 할인 자동 적용",
  "인천청년포털 온라인 신청\n1. 참여신청서<온라인>\n2. 주민등록표 초본", "1. 대학\n- [대학] 신청\n2. 한국장학재단 : 대학별 배정인원 안내", "① 서류심사\n② 대상자 발표",
  "[청년]\n1. 접속\n2. 입사지원\n[기업]\n1. 참여신청\n2. 채용", "1) 청년구직자 : 사진촬영 후 비용지원 신청\n2) 안성시 : 자격요건 확인 후 비용지원", "1. 사업 신청서 제출(신청자 -> 군)\n3. 신청자 선정",
  "사업공고 -> 사업신청 -> 심사", "□ 온라인 신청: 기금e든든 홈페이지\n□ 은행 방문 신청: 우리, 신한", "정부24 → “제주 3만원 주택”검색 후 신청", "① 대출 신청\n② 대출 실행\n③ 이자지원 신청",
  "참여신청서 제출(신규간호사 -> 의료원), 근속장려금 지급(의료원->신규간호사)",   "1. 신청방법: 보훈지청 방문\n2. 신청기간: 수강 종료일 후 12개월 이내\n3. 제출서류: 하단 참고", "1. 방문신청 : 행정복지센터 방문\n2. 전화신청 : 고객지원센터\n3. 온라인신청 : 홈페이지에서 신청",
  "① 시‧군 신청서 접수\n② 서류심사", "1.시구군 청년친화도시 신청서 제출\n2. 자체평가", "1) 온라인 사전예약\n2) 사전예약 여부와 관계없이 무료관람 가능", "① 신청대상자 안내 문자\n② 주거안정지원금 신청",
  "2026. 2. 3. ~ 2. 20. 방문 접수", "", null]) assert.equal(A.split(t), null, t);

assert.equal(A.readable("온라인 신청 \\r\n\\\"취업지원\\\" 시&bull;군 &apos;서구&apos;\r"), "온라인 신청\n\"취업지원\" 시·군 '서구'", "원문에 섞인 기호만 고친다");

// 순서 만들기
const site = (over) => Object.assign({ code: "work24", name: "고용24", role: "APPLY", loginHint: "고용24는 로그인해야 신청할 수 있어요.", searchHint: "위쪽 검색창에 사업명을 넣어요.", commonCautions: null }, over);
const route = (over) => Object.assign({ kind: "SITE", url: "/go/1", site: null, modes: [], noRoute: false, done: "제출함" }, over);
const plan = (method, r, visit = false) => { const g = A.guide(method, route(r), visit); return [g.kind, g.items.map((i) => i.type + (i.copy ? "+copy" : ""))]; };
assert.deepEqual(plan("Q-Net 원서접수 결제 단계에서 50% 할인 자동 적용", {}), ["whole", ["copy+copy", "open", "whole"]], "이름 복사는 언제나 1번(D-077)");
assert.deepEqual(plan("온라인 신청", { site: site() }), ["whole", ["copy+copy", "open", "login", "search", "whole"]]);
assert.deepEqual(plan(null, { site: site() }), ["none", ["copy+copy", "open", "login", "search"]], "원문이 없으면 사이트 공통 안내");
assert.deepEqual(plan(null, {}), ["none", ["copy+copy", "open", "unknown"]]);
assert.deepEqual(plan(null, { kind: "TEXT", url: null }), ["none", ["unknown+copy"]]);
assert.deepEqual(plan("고용24 접속 → 사업검색 → 참여신청", { site: site() }), ["steps", ["copy+copy", "open", "login", "method", "method"]], "사이트 열기 · 메뉴 찾기가 겹치지 않는다");
assert.deepEqual(plan("부산청년플랫폼 접속 → 로그인 → 참여신청", { site: site() }), ["steps", ["copy+copy", "method", "method", "method"]], "원문의 접속 · 로그인이 있으면 우리 것을 뺀다");
assert.equal(A.guide("부산청년플랫폼 접속 → 로그인 → 참여신청", route({ site: site() }), false).items[2].hint, site().loginHint, "로그인 방법은 원문의 로그인 단계에 붙인다");
assert.deepEqual(plan("시험 응시 → 광주청년통합플랫폼 접수 → 심사", {}), ["steps", ["copy+copy", "method", "open", "method"]], "사이트를 열기 전에 할 일이 먼저다");
assert.deepEqual(plan("복지로 로그인 > 서비스 신청 > 복지급여 신청", { site: site() }), ["steps", ["copy+copy", "open", "login", "menu"]], "원문이 메뉴뿐이면 메뉴 단계 하나");
assert.deepEqual(plan("ㅇ (오프라인)  주소지 관할 고용센터 방문\nㅇ (온라인) 고용24홈페이지-취업지원-국민취업지원제도-취업지원신청", { site: site() }), ["whole", ["copy+copy", "open", "login", "menu", "whole"]]);
assert.equal(A.guide("ㅇ (오프라인)  고용센터 방문\nㅇ (온라인) 고용24홈페이지-취업지원-국민취업지원제도-취업지원신청", route({ site: site() }), false).items[4].text, "ㅇ (오프라인)  고용센터 방문", "메뉴로 보인 줄은 다시 보이지 않는다");
assert.deepEqual(plan("인터넷 접수(서귀포시 홈페이지 → 시민참여 → 아르바이트 모집)", { site: site() }), ["whole", ["copy+copy", "open", "login", "whole"]], "메뉴 말고 다른 글도 있으면 원문만");
for (const t of ["[ 신청 방법 ]\n▶ 만 34세 이하인 경우\n: 고용24 누리집 → 취업지원 → 청년도전지원사업\n▶ 만 35세 이상인 경우\n: 자체 신청폼", "- 방문: 원주시청 2층\n- 온라인: 원주시 청년지원센터 홈페이지 > 프로그램 신청\n※ 3. 27. 신청분까지 인정",
  "○ 원서교부(양식 첨부)\n- 센터 홈페이지 → 센터소식 → 공지사항\n○ 접수방법 : 메일접수"]) assert.deepEqual(plan(t, {}), ["whole", ["copy+copy", "open", "whole"]], "메뉴 줄을 빼면 뜻이 달라지는 글은 원문만: " + t);
assert.deepEqual(plan("진주시 홈페이지 → 교육정보 → 학자금대출이자 지원\n※ 분할 신청 가능", {}), ["whole", ["copy+copy", "open", "menu", "whole"]]);
assert.deepEqual(plan("읍면동 주민센터 방문 신청", { site: site() }, true), ["whole", ["whole"]], "방문 신청은 사이트 안내를 붙이지 않는다");
assert.deepEqual(plan("기업이 신청", { site: site(), modes: ["NONE"] }), ["whole", ["copy+copy", "whole"]]);
assert.deepEqual(plan(null, { site: site({ code: "alio", loginHint: "잡알리오에서는 로그인 없이 공고를 봐요.", searchHint: "공고 상세의 '공고 URL'에 적힌 홈페이지로 가요." }) }), ["none", ["copy+copy", "open", "search"]], "로그인이 필요 없으면 로그인 단계가 없다");
console.log("apply-rules OK");
