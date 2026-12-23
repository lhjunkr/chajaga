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

assert.equal(A.visitLine("온라인 신청\n- (우편 또는 방문) 의령군 의령읍 충익로 63"), "(우편 또는 방문) 의령군 의령읍 충익로 63");
assert.equal(A.visitLine("온라인 신청만 가능(방문접수 불가)"), null);
assert.equal(A.visitLine(null), null);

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
console.log("apply-rules OK");
