// 내 정보(만 나이 · 사는 곳 · 취업 상태 · 연소득)의 이 브라우저 저장본과, 내가 신청한 정책 나누기. 배경: docs/decisions.md D-083
//
//  - 로그인하지 않은 사람의 정보는 여기에만 둔다. 이 파일은 서버로 아무것도 보내지 않는다.
//  - 로그인하면 서버(/api/v1/me/profile)가 기준이다. 서버에 있으면 화면(start.js)이 이 저장본을 지운다.
//  - 저장된 값은 누구나 고칠 수 있다 → 읽을 때마다 확인하고, 쓸 수 없으면 없는 것으로 본다.
// 테스트: src/test/js/my-rules.test.mjs
(function (global) {
  "use strict";

  const KEY = "chajaga.profile.v1";   // 전체 보기(all.html)도 로그아웃할 때 이 열쇠를 지운다

  function clean(raw) {
    if (!raw || typeof raw !== "object") return null;
    const text = function (value) { return typeof value === "string" || typeof value === "number" ? String(value) : ""; };
    const code = function (value) { return /^\w{1,20}$/.test(text(value)) ? text(value) : ""; };
    const age = global.ChajagaConditions.read("age", text(raw.age)).value, sido = code(raw.sido);
    if (!age || !sido) return null;
    return {
      age: age, sido: sido, job: code(raw.job),
      income: global.ChajagaConditions.read("income", text(raw.income)).value || "",
      updatedOn: /^\d{4}-\d{2}-\d{2}$/.test(raw.updatedOn) ? raw.updatedOn : null,
      declined: raw.declined === true   // "계정에 저장하지 않기"를 골랐는가
    };
  }

  function read() {
    try {
      return clean(JSON.parse(global.localStorage.getItem(KEY)));
    } catch (e) {
      return null;
    }
  }

  function save(info) {
    try {
      global.localStorage.setItem(KEY, JSON.stringify(info));
      return true;
    } catch (e) {
      return false;
    }
  }

  global.ChajagaMy = {
    read: read,

    // 저장하지 못하면 false (사생활 보호 모드 등)
    write: function (values, today) {
      return save({ age: values.age, sido: values.sido, job: values.job, income: values.income, updatedOn: today });
    },

    decline: function (yes) {
      const info = read();
      if (info && info.declined !== yes) save(Object.assign(info, { declined: yes }));
    },

    clear: function () {
      try { global.localStorage.removeItem(KEY); } catch (e) { /* 저장공간을 쓸 수 없는 브라우저 */ }
    },

    // 서버로 보낼 모양. 비운 칸은 넣지 않는다
    body: function (values) {
      const out = { age: Number(values.age), sido: values.sido };
      if (values.job) out.job = values.job;
      if (values.income !== "") out.income = Number(values.income);
      return out;
    },

    fromServer: clean,

    // 결과를 기다리는 신청(SUBMITTED)은 진행 중이다
    groups: function (items) {
      const of = function (state) { return items.filter(function (i) { return i.state === state; }); };
      return {
        running: items.filter(function (i) { return ["APPROVED", "REJECTED", "STOPPED"].indexOf(i.state) < 0; }),
        approved: of("APPROVED"), rejected: of("REJECTED"), stopped: of("STOPPED")
      };
    }
  };
})(typeof window === "undefined" ? globalThis : window);
