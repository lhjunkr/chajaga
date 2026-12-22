// check-rules.js 의 계산을 Node 로 확인한다. CheckRulesTest(JUnit)가 부른다. 직접: node src/test/js/check-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/check-rules.js", import.meta.url), "utf8"));
const C = globalThis.ChajagaCheck;
const q = (question, more = {}) => ({ question, yes: "OK", no: "HARD", unknown: "ASK", evidence: question, choices: [], types: [],
  minAge: null, maxAge: null, topic: "NONE", ...more });
const me = (age, job = null) => ({ age, job });
// 질문 글 → 답. 화면처럼 next 를 따라가며 답한다
function walk(set, who, reply) {
  const answers = {};
  for (let i = 0; i < 20; i++) {
    const s = C.run(set, who, answers);
    if (!s.next) return s;
    answers[C.key(s.next)] = reply(s.next.question);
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
assert.deepEqual([s.result, s.types], ["ASK", ["선발형"]], "질문으로 못 만든 유형은 신청할 수 있어 보인다고 하지 않는다");
s = walk(job, me(25), byText({ 실업급여: "unknown" }));
assert.equal(s.result, "ASK");

// 최대 5개, 나머지는 직접 확인으로
const many = { types: [], direct: [], questions: [1, 2, 3, 4, 5, 6, 7].map((n) => q("조건 " + n + "인가요?")) };
s = walk(many, me(25), yes);
assert.deepEqual([s.asked.length, s.rest.length], [5, 2]);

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
console.log("check-rules OK");
