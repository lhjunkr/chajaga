// 자격 질문의 다음 질문과 결과를 정한다. 화면(DOM) · 서버와 상관없는 계산만 둔다. 배경: docs/decisions.md D-055
//
//   ChajagaCheck.run(set, me, answers) → { asked, next, result, types, reasons, rest }
//     set      서버가 준 질문 { types, questions, direct }
//     me       { age, job } — 넣은 조건. 모르면 null
//     answers  key(질문) → "yes" · "no" · "unknown". 이 브라우저에만 있다
//     asked    지금까지 답한 질문(답한 순서가 아니라 묻는 순서), next 다음에 물을 질문(없으면 null)
//     result   next 가 없을 때 "OK" · "HARD" · "ASK"
//     reasons  결과를 만든 질문들, rest 최대 개수를 넘어 묻지 않은 질문들
//
// 모든 유형에 걸리는 조건을 먼저 묻고, 그다음 유형을 원문 순서로 본다. 맞는 유형이 하나 나오면 나머지 유형은 묻지 않는다.
(function (global) {
  "use strict";

  const MAX = 5;
  const NOT_WORKING = "0013003", WORKING = "0013001";

  // 답을 적어 둘 이름. "아래 중 하나에 해당하나요?"는 글이 같아도 보기가 다르면 다른 질문이다
  function key(q) {
    return q.choices && q.choices.length > 0 ? q.question + "|" + q.choices.join("|") : q.question;
  }

  function run(set, me, answers) {
    const applies = set.questions.filter(function (q) {
      return !me.age || ((q.minAge === null || me.age >= q.minAge) && (q.maxAge === null || me.age <= q.maxAge));
    });
    const asked = [], auto = [], reasons = [], maybe = [];
    let next = null, rest = false;

    // 넣은 취업 상태로 이미 답한 질문은 묻지 않는다. 어긋나면 그대로 묻는다
    function known(q) {
      return (q.topic === "NOT_WORKING" && me.job === NOT_WORKING) || (q.topic === "WORKING" && me.job === WORKING) || ageMet(q);
    }

    // "만 34세 이하인가요?"처럼 나이만 묻는 질문은 넣은 나이로 답한다(나이 칸이 없는 채용 공고)
    function ageMet(q) {
      const m = /^(?:현재 )?만 ?(?:(\d{2})세? ?(?:~|이상) ?(?:만 ?)?)?(?:(\d{2})세(?: ?이하)?)?(?:인가요|이신가요)\?$/.exec(q.question.replace(/세 이상(?=인가요|이신가요)/, "세 이상 "));
      return !!me.age && q.yes === "OK" && !!m && (m[1] || m[2]) && (!m[1] || me.age >= Number(m[1])) && (!m[2] || me.age <= Number(m[2]));
    }

    // OK · HARD · ASK, 아직 답이 없으면 null
    function outcome(q) {
      if (known(q)) { if (auto.indexOf(q) < 0) auto.push(q); return "OK"; }
      const a = answers[key(q)];
      if (!a) {
        if (asked.length >= MAX) rest = true;
        else next = q;
        return null;
      }
      if (!asked.some(function (x) { return key(x) === key(q); })) asked.push(q);   // 유형이 달라도 같은 질문은 한 번만
      return a === "yes" ? q.yes : a === "no" ? q.no : q.unknown;
    }

    function done(result, types) {
      // 결과로 고른 유형과 모두에게 걸리는 조건만 남긴다. 다른 유형의 조건까지 보이면 헷갈린다
      const left = rest ? applies.filter(function (q) {
        return asked.indexOf(q) < 0 && auto.indexOf(q) < 0 && (q.types.length === 0 || !types || q.types.some(function (t) { return types.indexOf(t) >= 0; }));
      }) : [];
      return { asked: asked, auto: auto, next: next, result: next ? null : result, types: types || [], reasons: reasons, rest: left, max: Math.min(MAX, applies.length) };
    }

    let ask = false;
    for (const q of applies.filter(function (q) { return q.types.length === 0; })) {
      const o = outcome(q);
      if (o === null) return done(ask ? "ASK" : "OK");
      if (o === "HARD") { reasons.length = 0; reasons.push(q); return done("HARD"); }
      if (o === "ASK") { ask = true; reasons.push(q); }
    }
    if (set.types.length === 0) return done(ask ? "ASK" : "OK");

    // 질문으로 다 묻지 못한 유형은 '신청할 수 있어 보여요'라고 하지 않는다:
    // 그 유형의 조건이 '직접 확인하세요'에 남았거나, 질문이 다른 나이에만 걸리는데 내 나이는 조건이 없다는 말이 원문에 없을 때
    function partly(type) {
      const own = set.questions.filter(function (q) { return q.types.indexOf(type) >= 0; });
      return set.direct.some(function (d) { return d.types.indexOf(type) >= 0; })
        || (!own.some(function (q) { return applies.indexOf(q) >= 0; }) && !own.some(function (q) { return /무관|제한 ?없|상관 ?없/.test(q.evidence); }));
    }

    const blocked = [];
    for (const type of set.types) {
      let state = partly(type) ? "ASK" : "OK";
      const doubts = [];
      for (const q of applies.filter(function (q) { return q.types.indexOf(type) >= 0; })) {
        const o = outcome(q);
        if (o === null) {
          if (next) return done(null);
          return done(ask || maybe.length > 0 ? "ASK" : "OK", maybe.map(function (m) { return m.type; }).concat(type));
        }
        if (o === "HARD") { state = "HARD"; blocked.push(q); break; }
        if (o === "ASK") { state = "ASK"; doubts.push(q); }
      }
      if (state === "OK") return done(ask ? "ASK" : "OK", [type]);
      if (state === "ASK") maybe.push({ type: type, doubts: doubts });
    }
    if (maybe.length > 0) {
      maybe.forEach(function (m) { m.doubts.forEach(function (q) { if (reasons.indexOf(q) < 0) reasons.push(q); }); });
      return done("ASK", maybe.map(function (m) { return m.type; }));
    }
    reasons.length = 0;
    blocked.forEach(function (q) { if (reasons.indexOf(q) < 0) reasons.push(q); });
    return done("HARD");
  }

  // 이 사람에게 물을 질문이 하나라도 있는가. 없으면 화면은 원문을 보인다
  function any(set, age) {
    return set.questions.some(function (q) { return !age || ((q.minAge === null || age >= q.minAge) && (q.maxAge === null || age <= q.maxAge)); });
  }

  // 질문 · 근거에 적힌 중위소득 비율. "중위소득 60 초과 ~ 120% 이하" → [60, 120]
  function percents(text) {
    const out = [];
    (text.match(/중위\s?소득[^\n.]{0,40}/g) || []).forEach(function (part) {
      (part.match(/\d{2,3}(?=\s?(%|퍼센트|초과\s?[~∼-]))/g) || []).forEach(function (n) {
        if (out.indexOf(Number(n)) < 0) out.push(Number(n));
      });
    });
    return out.slice(0, 3);
  }

  global.ChajagaCheck = { run: run, key: key, any: any, percents: percents };
})(typeof window === "undefined" ? globalThis : window);
