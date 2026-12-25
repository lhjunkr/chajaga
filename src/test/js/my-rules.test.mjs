// my-rules.js 의 계산과 이 브라우저 저장을 Node 로 확인한다. MyRulesTest(JUnit)가 부른다. 직접: node src/test/js/my-rules.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
const store = new Map();
let broken = false;
Object.defineProperty(globalThis, "localStorage", { configurable: true, value: {
  getItem: (k) => { if (broken) throw new Error("막힘"); return store.has(k) ? store.get(k) : null; },
  setItem: (k, v) => { if (broken) throw new Error("막힘"); store.set(k, String(v)); },
  removeItem: (k) => { store.delete(k); }
} });
for (const file of ["condition-rules", "my-rules"]) {
  (0, eval)(readFileSync(new URL(`../../main/resources/static/js/${file}.js`, import.meta.url), "utf8"));
}
const M = globalThis.ChajagaMy;
const KEY = "chajaga.profile.v1";
const info = { age: "25", sido: "27", job: "0013003", income: "2400" };

// 저장 → 읽기 → 지우기
assert.equal(M.read(), null);
assert.equal(M.write(info, "2026-12-25"), true);
assert.deepEqual(M.read(), { ...info, updatedOn: "2026-12-25", declined: false });
assert.deepEqual([...store.keys()], [KEY]);
M.clear();
assert.equal(M.read(), null);
assert.equal(store.size, 0);

// 연소득은 비워도 된다
M.write({ ...info, income: "" }, "2026-12-25");
assert.equal(M.read().income, "");

// 저장된 값은 누구나 고칠 수 있다 → 쓸 수 없는 값이면 없는 것으로 본다
for (const bad of ["깨진 글", "null", "[]", "{}", JSON.stringify({ ...info, age: "17" }), JSON.stringify({ ...info, sido: "<b>" }), JSON.stringify({ ...info, sido: "" })]) {
  store.set(KEY, bad);
  assert.equal(M.read(), null, bad);
}
store.set(KEY, JSON.stringify({ age: 25, sido: "27", job: {}, income: "많음", updatedOn: "어제" }));
assert.deepEqual(M.read(), { age: "25", sido: "27", job: "", income: "", updatedOn: null, declined: false });

// 계정에 저장하지 않겠다고 답하면 다시 묻지 않는다. 새로 로그인하면 다시 묻는다
M.write(info, "2026-12-25");
M.decline(true);
assert.equal(M.read().declined, true);
assert.equal(M.read().age, "25");
M.decline(false);
assert.equal(M.read().declined, false);
M.clear();
M.decline(true);
assert.equal(store.size, 0, "저장한 정보가 없으면 답만 따로 남기지 않는다");

// 저장할 수 없는 브라우저
broken = true;
assert.equal(M.write(info, "2026-12-25"), false);
assert.equal(M.read(), null);
broken = false;

// 서버와 주고받는 모양
assert.deepEqual(M.body(info), { age: 25, sido: "27", job: "0013003", income: 2400 });
assert.deepEqual(M.body({ ...info, income: "", job: "" }), { age: 25, sido: "27" });
assert.deepEqual(M.body({ ...info, income: "0" }).income, 0);
assert.deepEqual(M.fromServer({ age: 25, sido: "27", income: 0, job: null, updatedOn: "2026-12-01" }),
  { age: "25", sido: "27", job: "", income: "0", updatedOn: "2026-12-01", declined: false });
assert.equal(M.fromServer(null), null);

// 내가 신청한 정책: 결과를 기다리는 것은 진행 중, 그만둔 것은 따로
const items = ["SELECTED", "CHECKED", "PREPARED", "MOVED", "SUBMITTED", "APPROVED", "REJECTED", "STOPPED"].map((state, i) => ({ policyId: i + 1, state }));
const g = M.groups(items);
assert.deepEqual(g.running.map((i) => i.state), ["SELECTED", "CHECKED", "PREPARED", "MOVED", "SUBMITTED"]);
assert.deepEqual(g.approved.map((i) => i.policyId), [6]);
assert.deepEqual(g.rejected.map((i) => i.policyId), [7]);
assert.deepEqual(g.stopped.map((i) => i.policyId), [8]);
assert.deepEqual(M.groups([]), { running: [], approved: [], rejected: [], stopped: [] });
