// 로그인 회사의 버튼과, 이 기기에서 마지막에 쓴 로그인. 배경: docs/decisions.md D-085 · D-086
// 어느 회사를 켰는지는 서버가 정한다(GET /api/v1/me 의 loginProviders). 이 표에 없는 회사는 버튼을 보이지 않는다.
(function (global) {
  "use strict";

  const LAST_KEY = "chajaga.lastLogin";
  const ALL = {
    kakao: { name: "카카오", logo: function () { return global.Parts.kakao(); } },
    naver: { name: "네이버", logo: naver }
  };

  // N 로고. 모양 · 색을 바꿀 수 없고 16px 이상, 글자보다 커야 한다: https://developers.naver.com/docs/login/bi/bi.md
  function naver() {
    const svg = global.Parts.icon("back");
    svg.setAttribute("width", 18);
    svg.setAttribute("height", 18);
    svg.setAttribute("fill", "#fff");
    svg.setAttribute("stroke", "none");
    svg.firstChild.setAttribute("d", "M16.273 12.845 7.376 0H0v24h7.726V11.156L16.624 24H24V0h-7.727z");
    return svg;
  }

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

  // 화면 위의 작은 버튼. 카카오만 켜져 있으면 바로 카카오로 가고, 그 밖에는 고르는 화면(/#login)을 연다. 바로 가면 true
  function dress(button, ids) {
    const kakaoOnly = ids.length === 1 && ids[0] === "kakao";
    button.className = kakaoOnly ? "kakao" : "link";
    button.textContent = kakaoOnly ? "카카오 로그인" : "로그인";
    return kakaoOnly;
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

  global.ChajagaLogins = { known: known, name: name, go: go, startButton: startButton, dress: dress, remember: remember, last: last, forget: forget,
    withdrawQuestion: withdrawQuestion };
})(window);
