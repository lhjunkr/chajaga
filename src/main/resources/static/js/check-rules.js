// 자격 질문의 다음 질문과 결과를 정한다. 화면(DOM) · 서버와 상관없는 계산만 둔다. 배경: docs/decisions.md D-055 · D-059 · D-064 · D-072
//
//   ChajagaCheck.run(set, me, answers, extra) → { asked, next, last, hidden, result, types, reasons }
//     set      서버가 준 질문 { types, questions, direct }. 질문이 없는 정책은 plain(원문 문장들)
//     me       { age, job } — 넣은 조건. 모르면 null
//     answers  key(질문) · last.key → "yes" · "no" · "unknown". 이 브라우저에만 있다
//     extra    { more: 넣은 조건과 맞춰 보지 못한 정책의 조건 [{ sentence, topic }], original: 자격 원문, ages: 이미 맞춰 본 나이들 }
//     asked    지금까지 답한 질문(답한 순서가 아니라 묻는 순서), next 다음에 물을 질문(없으면 null)
//     last     마지막 질문 "이 조건에 모두 해당하나요?" { key, sentences(최대 3), raws(원문), answer }. 보일 것이 없으면 null
//     hidden   조건이거나 조건일 수 있는데 보이지 못한 문장의 수
//     result   물을 것이 없을 때 "OK" · "NEAR"(걸리는 것은 없지만 hidden 이 남음) · "HARD" · "ASK". last 에 아직 답하지 않았으면 null
//     reasons  결과를 만든 질문들
//   ChajagaCheck.plain(문장들)      질문이 없는 정책의 set. 빠진 조건이 없는지 확인한 적이 없으므로 결과가 "OK" 로 나오지 않는다
//   ChajagaCheck.upgrade(run 의 결과, answers) → 옛 화면의 답을 새 답으로 바꿨는가
//   ChajagaCheck.explain(run 의 결과, answers) → { risky, items }
//     risky    걸리는 답을 했는가. 모르는 것만 남았으면 false
//     items    확인할 조건마다 질문과 답 또는 문장. 보여 줄 조건이 없으면 []
//   ChajagaCheck.phone(문의처 글들) → { name, number } 처음 나온 전화번호. 없으면 null
//
// 모든 유형에 걸리는 조건을 먼저 묻고, 그다음 유형을 원문 순서로 본다. 맞는 유형이 하나 나오면 나머지 유형은 묻지 않는다.
// 질문이 끝나면 묻지 못한 조건 가운데 읽을 수 있는 것을 한 번에 묻는다(고르는 규칙은 plain-rules.js, D-072). "네"라고 해야만 통과한다.
(function (global) {
  "use strict";

  const MAX = 5;
  const NOT_WORKING = "0013003", WORKING = "0013001";
  const TOPICS = { [NOT_WORKING]: "NOT_WORKING", [WORKING]: "WORKING" };   // 취업 상태 코드 → 같은 것을 묻는 질문의 주제

  // 답을 적어 둘 이름. "아래 중 하나에 해당하나요?"는 글이 같아도 보기가 다르면 다른 질문이다
  function key(q) {
    return q.choices && q.choices.length > 0 ? q.question + "|" + q.choices.join("|") : q.question;
  }

  function run(set, me, answers, extra) {
    const x = Object.assign({ more: [], original: "", ages: [] }, extra), Plain = global.ChajagaPlain;
    // 신청자의 조건이 아닌 문장(지급 · 상환 · 제출 안내)은 처음부터 없는 것으로 본다. 남겨 두면 그 유형이 '확인할 것이 남은 유형'이 된다
    const s = walk(Object.assign({}, set, { direct: set.direct.filter(function (d) { return !Plain.skippable(d.sentence); }) }), me, answers);
    const out = { asked: s.asked, next: s.next, last: null, hidden: 0, result: s.result, types: s.types, reasons: s.reasons };
    if (s.next || s.result === "HARD") return out;
    const picked = Plain.conditions(leftover(set, s, x.more), x.original, x.ages);
    out.hidden = picked.hidden + (set.unchecked ? 1 : 0);
    let answer = "yes";
    if (picked.show.length > 0) {
      const name = "all|" + picked.show.join("|");   // 앞의 답이 바뀌어 남은 조건이 달라지면 다시 묻는다
      answer = answers[name] || null;
      out.last = { key: name, sentences: picked.show, raws: picked.raws, answer: answer };
    }
    if (!answer) out.result = null;
    else if (answer !== "yes") out.result = "ASK";
    else if (s.clean) { out.result = out.hidden > 0 ? "NEAR" : "OK"; out.types = s.clean; out.reasons = []; }
    return out;
  }

  function plain(sentences) {
    return { types: [], questions: [], direct: sentences.map(function (t) { return { sentence: t, reason: "NOT_LINKED", types: [] }; }), unchecked: true };
  }

  // 옛 화면은 "해당하지 않는 조건이 있나요?"를 물어 답의 뜻이 반대였다. 그때 본 문장들이 지금 문장을 모두 담고 있을 때만
  // "없어요"(none)를 "네"로 옮긴다. "있어요"(some)는 어느 조건인지 알 수 없어 다시 묻는다. 옛 답은 모두 지운다
  function upgrade(s, answers) {
    const old = Object.keys(answers).filter(function (k) { return k.indexOf("last|") === 0; });
    if (s.next) return false;
    const same = s.last && !s.last.answer && old.some(function (k) {
      return answers[k] === "none" && s.last.raws.every(function (t) { return (k + "|").indexOf("|" + t + "|") >= 0; });
    });
    old.forEach(function (k) { delete answers[k]; });
    if (same) answers[s.last.key] = "yes";
    return old.length > 0;
  }

  function squash(text) {
    return text.replace(/[^\p{L}\p{N}]/gu, "");
  }

  // 질문으로 묻지 못한 조건. 이미 답한 것과 같다고 확실히 말할 수 있을 때만 뺀다:
  // 답한 질문의 근거와 글자가 같거나(서버가 질문을 버린 문장은 빼지 않는다), 답한 질문과 주제가 같을 때
  function leftover(set, s, more) {
    const answered = s.asked.concat(s.auto);
    const seen = new Set(answered.map(function (q) { return q.evidence.split("\n"); }).flat().map(squash));
    const out = [];
    const add = function (item) {
      if (!out.some(function (o) { return squash(o.text || o) === squash(item.text || item); })) out.push(item);
    };
    set.direct.forEach(function (d) {
      const mine = s.types.length === 0 || d.types.length === 0 || d.types.some(function (t) { return s.types.indexOf(t) >= 0; });
      if (mine && (d.reason === "DROPPED" || !seen.has(squash(d.sentence)))) add(d.sentence);
    });
    s.rest.forEach(function (q) {
      // 근거가 한 줄이고 "네"가 통과인 질문만 문장으로 보일 수 있다. 나머지는 뜻이 뒤집히거나 길어서 보이지 않고 센다
      add(q.yes === "OK" && q.choices.length === 0 && q.evidence.indexOf("\n") < 0 ? { text: q.evidence, keep: true } : { text: q.question + ":", keep: true });
    });
    more.forEach(function (m) {
      if (!m.topic || !answered.some(function (q) { return q.topic === m.topic; })) add({ text: m.sentence, own: true });
    });
    return out;
  }

  function walk(set, me, answers) {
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

    // clean: 묻지 못한 조건만 확인되면 통과할 수 있는 유형들(유형이 없는 정책은 []). 그래도 통과할 수 없으면 null
    function done(result, types, clean) {
      // 결과로 고른 유형과 모두에게 걸리는 조건만 남긴다. 다른 유형의 조건까지 보이면 헷갈린다
      const left = rest ? applies.filter(function (q) {
        return asked.indexOf(q) < 0 && auto.indexOf(q) < 0 && (q.types.length === 0 || !types || q.types.some(function (t) { return types.indexOf(t) >= 0; }));
      }) : [];
      return { asked: asked, auto: auto, next: next, result: next ? null : result, types: types || [], reasons: reasons, rest: left, clean: clean || null };
    }

    let ask = false;
    for (const q of applies.filter(function (q) { return q.types.length === 0; })) {
      const o = outcome(q);
      if (o === null) return done(ask ? "ASK" : "OK", [], ask ? null : []);
      if (o === "HARD") { reasons.length = 0; reasons.push(q); return done("HARD"); }
      if (o === "ASK") { ask = true; reasons.push(q); }
    }
    if (set.types.length === 0) return done(ask ? "ASK" : "OK", [], ask ? null : []);

    // 그 유형의 조건이 묻지 못한 문장에 남았는가
    function listed(type) {
      return set.direct.some(function (d) { return d.types.indexOf(type) >= 0; });
    }

    // 질문이 다른 나이에만 걸리는데, 내 나이는 조건이 없다는 말이 원문에 없는가. 보여 줄 문장도 없으므로 신청처에 물어야 한다
    function unclear(type) {
      const own = set.questions.filter(function (q) { return q.types.indexOf(type) >= 0; });
      return !own.some(function (q) { return applies.indexOf(q) >= 0; }) && !own.some(function (q) { return /무관|제한 ?없|상관 ?없/.test(q.evidence); });
    }

    function asking() {
      maybe.forEach(function (m) { m.doubts.forEach(function (q) { if (reasons.indexOf(q) < 0) reasons.push(q); }); });
      const clean = maybe.filter(function (m) { return m.doubts.length === 0 && !m.unclear; }).map(function (m) { return m.type; });
      return done("ASK", maybe.map(function (m) { return m.type; }), ask || clean.length === 0 ? null : clean);
    }

    const blocked = [];
    for (const type of set.types) {
      const now = { type: type, doubts: [], unclear: unclear(type) };
      let state = now.unclear || listed(type) ? "ASK" : "OK";
      for (const q of applies.filter(function (q) { return q.types.indexOf(type) >= 0; })) {
        const o = outcome(q);
        if (o === null) {
          if (next) return done(null);
          if (state === "OK" && !ask && maybe.length === 0) return done("OK", [type], [type]);
          maybe.push(now);
          return asking();
        }
        if (o === "HARD") { state = "HARD"; blocked.push(q); break; }
        if (o === "ASK") { state = "ASK"; now.doubts.push(q); }
      }
      if (state === "OK") return done(ask ? "ASK" : "OK", [type], ask ? null : [type]);
      if (state === "ASK") maybe.push(now);
    }
    if (maybe.length > 0) return asking();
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

  // 결과의 이유. 물어본 것은 그 질문과 답, 묻지 못한 조건은 원문 문장
  function explain(s, answers) {
    const last = s.last && s.last.answer;
    const items = s.reasons.map(function (q) { return { question: q.question, answer: answers[key(q)] }; });
    if (s.result === "ASK" && (last === "no" || last === "unknown")) {
      s.last.sentences.forEach(function (t) { items.push({ sentence: t }); });
    }
    const seen = new Set();
    return {
      risky: last === "no" || s.reasons.some(function (q) { return answers[key(q)] !== "unknown"; }),
      items: items.filter(function (item) {
        const id = squash(item.question || item.sentence);
        if (!id || seen.has(id)) return false;
        seen.add(id);
        return true;
      })
    };
  }

  // 네 자리 이하의 번호(1350 · 129)는 전화라는 말이 있거나 글 전체가 번호일 때만 전화번호로 본다
  const PHONE = /(?<!\d)(?:0\d{1,2}[-.)\s]\s?\d{3,4}[-.\s]\d{4}|1[5-9]\d{2}[-.\s]\d{4})(?!\d)/g;
  const SHORT = /(?:국번\s?없이|☎|전화|콜센터|고객센터|상담센터|^)[\s:：(]*(1\d{2,3})(?=$|[\s),·(번])/;

  function phone(values) {
    for (const value of values) {
      const long = Array.from(value.matchAll(PHONE)).find(function (m) { return !/(?:팩스|fax)[^\d]*$/i.test(value.slice(0, m.index)); });
      const short = long ? null : SHORT.exec(value);
      const number = long ? long[0] : short && short[1];
      if (!number) continue;
      const at = value.indexOf(number);
      const name = value.slice(0, at).replace(/(?:국번\s?없이|☎|전화(?:번호)?|문의처?|연락처|[\s:：(,·])+$/, "").replace(/^(?:문의처?|연락처)?[\s:：]+/, "").trim();
      return { name: name || null, number: number };
    }
    return null;
  }

  global.ChajagaCheck = { run: run, plain: plain, upgrade: upgrade, explain: explain, phone: phone, key: key, any: any, percents: percents, TOPICS: TOPICS, MAX: MAX };
})(typeof window === "undefined" ? globalThis : window);
