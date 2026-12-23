// 조건 질문의 순서 · 확인 · 한 줄 요약(화면과 무관한 계산). 테스트: src/test/js/condition-rules.test.mjs
// 배경: docs/decisions.md D-066
(function (global) {
  "use strict";

  const STEPS = ["age", "sido", "job", "income", "need"];
  const REQUIRED = ["age", "sido", "job"];

  // 적은 글 → { value } 또는 { error }
  function age(text) {
    const t = String(text).trim();
    const n = Number(t);
    if (!/^\d{1,3}$/.test(t)) return { error: "만 나이를 숫자로 적어 주세요." };
    if (n < 18) return { error: "만 18세부터 이용할 수 있어요." };
    if (n > 120) return { error: "나이를 다시 확인해 주세요." };
    return { value: String(n) };
  }

  // 연소득(만원). 비어 있으면 건너뛴 것과 같다
  function income(text) {
    const t = String(text).replace(/,/g, "").trim();
    if (!t) return { value: "" };
    return /^\d{1,9}$/.test(t) ? { value: String(Number(t)) } : { error: "만원 단위 숫자로 적어 주세요. 예: 2400" };
  }

  // 바로 다음 질문. 마지막이면 null
  function next(step) {
    return STEPS[STEPS.indexOf(step) + 1] || null;
  }

  // 이 질문을 열어도 되는가: 앞의 꼭 필요한 답이 있어야 한다. 없으면 먼저 답할 질문을 돌려준다
  function open(step, values) {
    const at = STEPS.indexOf(step);
    const missing = REQUIRED.find(function (name, i) { return i < at && !values[name]; });
    return missing || (at < 0 ? "age" : step);
  }

  // 처음 열 질문: 전에 넣은 조건이 다 있으면 바로 마지막 질문
  function first(values) {
    return open("need", values) === "need" ? "need" : "age";
  }

  // "만 25세 · 대구 · 미취업자". nameOf(종류, 코드) → 이름
  function summary(values, nameOf) {
    return [values.age && "만 " + values.age + "세", nameOf("sido", values.sido), nameOf("job", values.job),
      values.income && "연소득 " + Number(values.income).toLocaleString("ko-KR") + "만원"].filter(Boolean).join(" · ");
  }

  global.ChajagaConditions = { STEPS: STEPS, age: age, income: income, next: next, open: open, first: first, summary: summary };
})(typeof window === "undefined" ? globalThis : window);
