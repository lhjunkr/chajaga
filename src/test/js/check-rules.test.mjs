// check-rules.js 의 계산을 Node 로 확인한다. CheckRulesTest(JUnit)가 부른다. 직접: node src/test/js/check-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/check-rules.js", import.meta.url), "utf8"));
const C = globalThis.ChajagaCheck;
const q = (question, more = {}) => ({ question, yes: "OK", no: "HARD", unknown: "ASK", evidence: question, choices: [], types: [],
  minAge: null, maxAge: null, topic: "NONE", ...more });
const me = (age, job = null) => ({ age, job });
// 질문 글 → 답. 화면처럼 next 를 따라가며 답하고, 묻지 못한 조건이 남으면 last 로 답한다(null 이면 답하지 않는다)
function walk(set, who, reply, last = "none", more = []) {
  const answers = {};
  for (let i = 0; i < 20; i++) {
    const s = C.run(set, who, answers, more);
    if (s.next) answers[C.key(s.next)] = reply(s.next.question);
    else if (s.last && !s.last.answer && last) answers[s.last.key] = last;
    else return s;
  }
  assert.fail("끝나지 않음");
}
const yes = () => "yes";

// 국민취업지원제도와 같은 모양
const job = { types: ["요건심사형", "선발형", "II유형"], direct: [{ sentence: "선발형 원문", types: ["선발형"] }], questions: [
  q("지금 실업급여를 받고 있나요?", { yes: "HARD", no: "OK" }),
  q("중위소득 60% 이하인가요?", { types: ["요건심사형"] }),
  q("재산이 5억원 이하인가요?", { types: ["요건심사형"], maxAge: 34 }),
  q("재산이 4억원 이하인가요?", { types: ["요건심사형"], minAge: 35 }),
  q("중위소득 120% 이하인가요?", { types: ["선발형"], maxAge: 34 }),
  q("중위소득 100% 이하인가요?", { types: ["II유형"], minAge: 35, evidence: "중위소득 100% 이하(청년은 소득 무관)" }) ] };
const byText = (map) => (t) => map[Object.keys(map).find((k) => t.includes(k))] || "yes";

let s = walk(job, me(25), byText({ 실업급여: "yes" }));
assert.equal(s.result, "HARD"); assert.equal(s.asked.length, 1, "못 받는 조건에 걸리면 더 묻지 않는다");
s = walk(job, me(25), byText({ 실업급여: "no" }));
assert.deepEqual([s.result, s.types], ["OK", ["요건심사형"]]);
assert.ok(s.asked.every((x) => !x.question.includes("4억")), "나이에 안 맞는 조건은 묻지 않는다");
s = walk(job, me(25), byText({ 실업급여: "no", "60%": "no" }));
assert.deepEqual([s.result, s.types], ["OK", ["II유형"]], "청년은 소득 무관");
s = walk(job, me(40), byText({ 실업급여: "no", "60%": "no", "100%": "no" }));
assert.deepEqual([s.result, s.types, s.last.sentences], ["ASK", ["선발형"], ["선발형 원문"]], "내 나이의 조건이 원문에 없으면 없어요라고 해도 물어봐야 한다");
// 묻지 못한 조건이 남은 유형은 그 조건까지 "없어요"일 때만 통과한다
const listed = { types: ["가", "나"], direct: [{ sentence: "가 원문", types: ["가"] }], questions: [q("가 조건인가요?", { types: ["가"] }), q("나 조건인가요?", { types: ["나"] })] };
const onlyA = byText({ "나 조건": "no" });
assert.deepEqual([walk(listed, me(25), onlyA).result, walk(listed, me(25), onlyA).types], ["OK", ["가"]]);
assert.equal(walk(listed, me(25), onlyA, null).result, null, "묻지 못한 조건에 답하기 전에는 결과가 없다");
for (const a of ["some", "unknown"]) assert.equal(walk(listed, me(25), onlyA, a).result, "ASK", "없어요만 통과한다");
assert.deepEqual([walk(listed, me(25), yes).types, walk(listed, me(25), yes).last], [["나"], null], "통과한 유형에 남은 조건이 없으면 묻지 않는다");
s = walk(job, me(25), byText({ 실업급여: "unknown" }));
assert.equal(s.result, "ASK");

// 최대 5개, 나머지는 직접 확인으로
const many = { types: [], direct: [], questions: [1, 2, 3, 4, 5, 6, 7].map((n) => q("조건 " + n + "인가요?")) };
s = walk(many, me(25), yes);
assert.deepEqual([s.asked.length, s.last.sentences, s.result], [5, ["조건 6인가요?", "조건 7인가요?"], "OK"]);
s = walk(many, me(25), (t) => (t.includes("3") ? "unknown" : "yes"));
assert.equal(s.result, "ASK", "모르는 조건이 있으면 마지막에 없어요라고 해도 물어봐야 한다");
s = walk(many, me(25), (t) => (t.includes("3") ? "no" : "yes"));
assert.deepEqual([s.result, s.last], ["HARD", null], "신청할 수 없으면 남은 조건은 묻지 않는다");
const bad = { types: [], direct: [], questions: [1, 2, 3, 4, 5, 6].map((n) => q("조건 " + n + "인가요?", n === 6 ? { yes: "HARD", no: "OK" } : {})) };
assert.deepEqual(walk(bad, me(25), yes).last.sentences, ["조건 6인가요? (해당하면 '있어요')"], "못 받는 조건은 답하는 법을 붙인다");

// 유형을 보다가 최대 개수에 닿아도, 모르겠다고 한 유형을 통과시키지 않는다
const long = { types: ["가"], direct: [], questions: [1, 2, 3, 4, 5, 6].map((n) => q("조건 " + n + "인가요?", { types: ["가"] })) };
assert.equal(walk(long, me(25), (t) => (t.includes("2") ? "unknown" : "yes")).result, "ASK");
assert.deepEqual([walk(long, me(25), yes).result, walk(long, me(25), yes).types], ["OK", ["가"]]);

// 이미 답한 조건은 빼고, 같은지 확실하지 않으면 남긴다
const d = (sentence, reason = "NOT_LINKED") => ({ sentence, reason, types: [] });
const left = (direct, more) => walk({ types: [], direct, questions: [q("무주택자인가요?", { evidence: "무주택 세대주인 청년" })] }, me(25), yes, "none", more).last;
assert.equal(left([d("○ 무주택 세대주인 청년")]), null, "답한 질문의 근거와 같은 문장");
assert.deepEqual(left([d("무주택 세대주인 청년", "DROPPED")]).sentences, ["무주택 세대주인 청년"], "질문을 버린 문장은 답한 것으로 보지 않는다");
assert.deepEqual(left([d("무주택 세대주인 청년으로 서울 거주"), d("- 무주택 세대주인 청년으로 서울 거주")]).sentences, ["무주택 세대주인 청년으로 서울 거주"]);
const jobOnly = { sentence: "취업 상태: 미취업자", topic: "NOT_WORKING" };
assert.deepEqual(left([], [jobOnly]).sentences, ["취업 상태: 미취업자"]);
const working = { types: [], direct: [], questions: [q("지금 일하고 있지 않나요?", { topic: "NOT_WORKING" })] };
assert.equal(walk(working, me(25, "0013001"), yes, "none", [jobOnly]).last, null, "같은 주제의 질문에 이미 답했다");

// 보기가 다르면 글이 같아도 다른 질문이다
const choice = { types: ["가", "나"], direct: [], questions: [
  q("아래 중 하나인가요?", { types: ["가"], choices: ["ㄱ", "ㄴ"] }), q("아래 중 하나인가요?", { types: ["나"], choices: ["ㄷ", "ㄹ"] })] };
let n = 0;
s = walk(choice, me(25), () => (n++ === 0 ? "no" : "yes"));
assert.deepEqual([s.result, s.types], ["OK", ["나"]]);

// 넣은 조건으로 이미 아는 것은 묻지 않는다
const known = { types: [], direct: [], questions: [q("지금 일하고 있지 않나요?", { topic: "NOT_WORKING" }), q("만 34세 이하인가요?"), q("무주택자인가요?")] };
assert.equal(C.run(known, me(25, "0013003"), {}).next.question, "무주택자인가요?");
assert.equal(C.run(known, me(40, "0013003"), {}).next.question, "만 34세 이하인가요?", "나이가 어긋나면 그대로 묻는다");

assert.equal(C.any({ questions: [q("보호자 동의를 받았나요?", { maxAge: 18 })] }, 25), false);
assert.deepEqual(C.percents("중위소득 60 초과 ~ 120% 이하"), [60, 120]);

// 결과의 이유: 걸리는 답과 모르는 답을 나누고, 물어본 것은 질문으로, 묻지 못한 것은 원문으로 보인다
const plain = { types: [], direct: [], questions: [q("소득 조건인가요?", { no: "ASK", evidence: "중위소득 60% 이하\nⅠ유형 중위소득60%이하" }), q("나이 조건인가요?", { evidence: "만 34세 이하" })] };
const why = (set, reply, last) => { const answers = {}; let s; for (let i = 0; i < 20; i++) { s = C.run(set, me(25), answers, []); if (s.next) answers[C.key(s.next)] = reply(s.next.question); else if (s.last && !s.last.answer) answers[s.last.key] = last; else break; } return { result: s.result, ...C.explain(s, answers) }; };
assert.deepEqual(why(plain, byText({ 소득: "no" })), { result: "ASK", risky: true, items: [{ question: "소득 조건인가요?", answer: "no" }] }, "걸리는 답");
assert.deepEqual(why(plain, () => "unknown"), { result: "ASK", risky: false, items: [{ question: "소득 조건인가요?", answer: "unknown" }, { question: "나이 조건인가요?", answer: "unknown" }] }, "모르는 것만 2가지");
assert.equal(why(plain, byText({ 소득: "no", 나이: "unknown" })).risky, true, "두 경우가 함께 있으면 걸리는 쪽");
assert.deepEqual(why(plain, byText({ 나이: "no" })), { result: "HARD", risky: true, items: [{ question: "나이 조건인가요?", answer: "no" }] });
const rest = { types: [], direct: [{ sentence: "무주택자", types: [] }, { sentence: "세대주", types: [] }], questions: [q("나이 조건인가요?")] };
assert.deepEqual(why(rest, yes, "unknown"), { result: "ASK", risky: false, items: [{ sentence: "무주택자" }, { sentence: "세대주" }] });
assert.equal(why(rest, yes, "some").risky, true);
assert.deepEqual(why(rest, yes, "none").result, "OK");

assert.deepEqual(C.phone(["K-패스 고객센터 031-427-4415"]), { name: "K-패스 고객센터", number: "031-427-4415" });
assert.deepEqual(C.phone(["고용노동부 고객상담센터(국번없이 1350)"]), { name: "고용노동부 고객상담센터", number: "1350" });
assert.deepEqual(C.phone(["1350"]), { name: null, number: "1350" });
assert.deepEqual(C.phone(["문의: 1577-0606"]), { name: null, number: "1577-0606" });
assert.deepEqual(C.phone(["팩스 02-123-4567, 전화 02-765-4321"]).number, "02-765-4321", "팩스 번호로 전화하게 하지 않는다");
assert.equal(C.phone(["청년센터 방문", "선착순 100명", "2026-12-31까지", "서울시 종로구 110"]), null);
assert.equal(C.phone([]), null);
console.log("check-rules OK");
