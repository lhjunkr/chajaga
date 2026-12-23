// condition-rules.js 의 계산을 Node 로 확인한다. ConditionRulesTest(JUnit)가 부른다. 직접: node src/test/js/condition-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/condition-rules.js", import.meta.url), "utf8"));
const C = globalThis.ChajagaConditions;

assert.deepEqual(C.STEPS, ["me", "need"]);
assert.deepEqual(C.FIELDS, ["age", "sido", "job", "income"]);

assert.deepEqual(C.read("age", " 25 "), { value: "25" });
assert.deepEqual(C.read("age", "18"), { value: "18" });
assert.deepEqual(C.read("age", "120"), { value: "120" });
assert.deepEqual(C.read("age", "025"), { value: "25" });
for (const bad of ["", "17", "121", "25.5", "-3", "스물"]) assert.ok(C.read("age", bad).error, bad);

for (const field of ["sido", "job"]) {
  assert.deepEqual(C.read(field, "27"), { value: "27" });
  assert.ok(C.read(field, "").error, field);
}
assert.notEqual(C.read("sido", "").error, C.read("job", "").error);

assert.deepEqual(C.read("income", ""), { value: "" });
assert.deepEqual(C.read("income", "2,400"), { value: "2400" });
assert.deepEqual(C.read("income", "0"), { value: "0" });
for (const bad of ["-1", "2400만원", "1234567890"]) assert.ok(C.read("income", bad).error, bad);

const full = { age: "25", sido: "27", job: "0013003", income: "" };
assert.equal(C.open("need", full), "need");
assert.equal(C.open("me", full), "me");
for (const key of ["age", "sido", "job"]) assert.equal(C.open("need", { ...full, [key]: "" }), "me", key);
for (const old of [...C.FIELDS, "모르는 단계", ""]) assert.equal(C.open(old, full), "me", old);

const names = (kind, code) => ({ 27: "대구", "0013003": "미취업자" })[code] || null;
assert.equal(C.summary(full, names), "만 25세 · 대구 · 미취업자");
assert.equal(C.summary({ ...full, income: "2400" }, names), "만 25세 · 대구 · 미취업자 · 연소득 2,400만원");
assert.equal(C.summary({ ...full, income: "0" }, names), "만 25세 · 대구 · 미취업자 · 연소득 0만원");
console.log("condition-rules OK");
