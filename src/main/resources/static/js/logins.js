// 로그인 회사의 버튼과, 이 기기에서 마지막에 쓴 로그인. 배경: docs/decisions.md D-085
// 어느 회사를 켰는지는 서버가 정한다(GET /api/v1/me 의 loginProviders). 이 표에 없는 회사는 버튼을 보이지 않는다.
(function (global) {
  "use strict";

  const LAST_KEY = "chajaga.lastLogin";
  const ALL = {
    kakao: { name: "카카오", logo: function () { return global.Parts.kakao(); } }
  };

  function known(ids) {
    return (Array.isArray(ids) ? ids : []).filter(function (id) { return Object.hasOwn(ALL, id); });
  }

  function name(id) { return Object.hasOwn(ALL, id) ? ALL[id].name : null; }

  function go(id) { location.assign("/oauth2/authorization/" + id); }

  // 시작 화면의 큰 버튼. onclick 은 돌아올 곳을 적은 뒤 go 를 부른다
  function startButton(id, onclick) {
    return global.Parts.h("button", { type: "button", class: "btn " + id + "-start", onclick: function () { onclick(id); } },
      ALL[id].logo(), ALL[id].name + "로 시작하기");
  }

  // 회사 이름만 적는다. 회원번호는 화면에 오지 않는다
  function remember(id) {
    if (!name(id)) return;
    try { localStorage.setItem(LAST_KEY, id); } catch (e) { /* 표시만 못 한다 */ }
  }
  function last() {
    try { return localStorage.getItem(LAST_KEY); } catch (e) { return null; }
  }
  function forget() {
    try { localStorage.removeItem(LAST_KEY); } catch (e) { /* 적은 것도 없다 */ }
  }

  // 탈퇴를 누를 때 묻는 말
  function withdrawQuestion(id) {
    const n = name(id);
    return "회원 탈퇴를 할까요?\n\n서버에 저장된 즐겨찾기 · 신청 여정 · 저장한 조건과 회원 정보(" + (n ? n + " " : "") + "회원번호)를 바로 지우고, "
      + (n ? n + " 계정" : "로그인한 계정") + "과의 연결도 끊습니다. 되돌릴 수 없습니다.";
  }

  global.ChajagaLogins = { known: known, name: name, go: go, startButton: startButton, remember: remember, last: last, forget: forget,
    withdrawQuestion: withdrawQuestion };
})(window);
