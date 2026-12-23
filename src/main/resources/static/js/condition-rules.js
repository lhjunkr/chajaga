// 조건 입력의 단계 · 칸 확인 · 한 줄 요약(화면과 무관한 계산). 테스트: src/test/js/condition-rules.test.mjs
// 배경: docs/decisions.md D-066 · D-071
(function (global) {
  "use strict";

  const STEPS = ["me", "need"];                       // 내 조건 → 필요한 도움
  const FIELDS = ["age", "sido", "job", "income"];    // 내 조건 화면의 칸 순서

  // 칸마다: 적은 글 → { value } 또는 { error }
  const READ = {
    age: function (text) {
      const t = String(text).trim();
      const n = Number(t);
      if (!/^\d{1,3}$/.test(t)) return { error: "만 나이를 숫자로 적어 주세요." };
      if (n < 18) return { error: "만 18세부터 이용할 수 있어요." };
      if (n > 120) return { error: "나이를 다시 확인해 주세요." };
      return { value: String(n) };
    },
    sido: function (code) { return code ? { value: code } : { error: "사는 곳을 골라 주세요." }; },
    job: function (code) { return code ? { value: code } : { error: "취업 상태를 골라 주세요." }; },
    // 연소득(만원). 비워도 된다
    income: function (text) {
      const t = String(text).replace(/,/g, "").trim();
      if (!t) return { value: "" };
      return /^\d{1,9}$/.test(t) ? { value: String(Number(t)) } : { error: "만원 단위 숫자로 적어 주세요. 예: 2400" };
    }
  };

  function read(field, text) {
    return READ[field](text);
  }

  // 열 단계. 꼭 필요한 조건이 비었거나 모르는 단계(옛 주소 age · sido · job · income)면 내 조건부터
  function open(step, values) {
    return step === "need" && values.age && values.sido && values.job ? "need" : "me";
  }

  // "만 25세 · 대구 · 미취업자". nameOf(종류, 코드) → 이름
  function summary(values, nameOf) {
    return [values.age && "만 " + values.age + "세", nameOf("sido", values.sido), nameOf("job", values.job),
      values.income && "연소득 " + Number(values.income).toLocaleString("ko-KR") + "만원"].filter(Boolean).join(" · ");
  }

  global.ChajagaConditions = { STEPS: STEPS, FIELDS: FIELDS, read: read, open: open, summary: summary };
})(typeof window === "undefined" ? globalThis : window);
