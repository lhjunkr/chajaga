// condition-rules.js 의 계산을 Node 로 확인한다. ConditionRulesTest(JUnit)가 부른다. 직접: node src/test/js/condition-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/condition-rules.js", import.meta.url), "utf8"));
const C = globalThis.ChajagaConditions;

assert.deepEqual(C.age(" 25 "), { value: "25" });
assert.deepEqual(C.age("18"), { value: "18" });
assert.deepEqual(C.age("025"), { value: "25" });
for (const bad of ["", "17", "121", "25.5", "-3", "스물"]) assert.ok(C.age(bad).error, bad);

assert.deepEqual(C.income(""), { value: "" });
assert.deepEqual(C.income("2,400"), { value: "2400" });
assert.deepEqual(C.income("0"), { value: "0" });
for (const bad of ["-1", "2400만원", "1234567890"]) assert.ok(C.income(bad).error, bad);

assert.equal(C.next("age"), "sido");
assert.equal(C.next("income"), "need");
assert.equal(C.next("need"), null);

const full = { age: "25", sido: "27", job: "0013003" };
assert.equal(C.open("job", { age: "25" }), "sido");
assert.equal(C.open("need", { age: "25", sido: "27" }), "job");
assert.equal(C.open("need", full), "need");
assert.equal(C.open("age", full), "age");
assert.equal(C.open("모르는 질문", full), "age");
assert.equal(C.first({}), "age");
assert.equal(C.first({ age: "25" }), "age");
assert.equal(C.first(full), "need");

const names = (kind, code) => ({ 27: "대구", "0013003": "미취업자" })[code] || null;
assert.equal(C.summary(full, names), "만 25세 · 대구 · 미취업자");
assert.equal(C.summary({ ...full, income: "2400" }, names), "만 25세 · 대구 · 미취업자 · 연소득 2,400만원");
assert.equal(C.summary({ ...full, income: "0" }, names), "만 25세 · 대구 · 미취업자 · 연소득 0만원");
console.log("condition-rules OK");
