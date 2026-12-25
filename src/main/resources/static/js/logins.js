// 로그인 회사의 버튼과, 이 기기에서 마지막에 쓴 로그인. 배경: docs/decisions.md D-085 · D-086 · D-087 · D-088 · D-089
// 어느 회사를 켰는지는 서버가 정한다(GET /api/v1/me 의 loginProviders). 이 표에 없는 회사는 버튼을 보이지 않는다.
(function (global) {
  "use strict";

  const LAST_KEY = "chajaga.lastLogin";
  const ALL = {
    kakao: { name: "카카오", logo: function () { return global.Parts.kakao(); } },
    naver: { name: "네이버", logo: naver },
    google: { name: "구글", logo: google, start: "Google로 계속하기" },
    apple: { name: "애플", image: "/img/apple-continue.png", start: "Apple로 계속하기" }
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

  // G 로고. 네 가지 색과 비율을 바꿀 수 없고 흰 바탕에 둔다. 문구는 권장 문구 "Continue with Google"을 옮긴 것: https://developers.google.com/identity/branding-guidelines
  function google() {
    const svg = global.Parts.icon("back"), path = svg.firstChild;
    svg.setAttribute("viewBox", "0 0 48 48");
    svg.setAttribute("width", 20);
    svg.setAttribute("height", 20);
    svg.setAttribute("stroke", "none");
    svg.replaceChildren.apply(svg, [
      ["#EA4335", "M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"],
      ["#4285F4", "M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"],
      ["#FBBC05", "M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"],
      ["#34A853", "M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"]
    ].map(function (p) {
      const one = path.cloneNode();
      one.setAttribute("fill", p[0]);
      one.setAttribute("d", p[1]);
      return one;
    }));
    return svg;
  }

  // 구글은 앱 안의 웹 화면에서 로그인하는 것을 막는다. 애플은 막는다는 말이 없지만, 그 창에서는 휴대폰에 등록된 애플 계정을 쓸 수 있다.
  // 아이폰 앱에서는 두 회사 모두 앱이 여는 시스템 로그인 창(mobile/ios 의 LoginWindow)을 쓰고,
  // 그 창이 없는 옛 앱이면 버튼을 숨긴다
  const APP_WINDOW = ["google", "apple"];
  function appWindow() {
    const handlers = global.webkit && global.webkit.messageHandlers;
    return (handlers && handlers.chajagaLogin) || null;
  }
  function usable(id) {
    return Object.hasOwn(ALL, id) && !(APP_WINDOW.includes(id) && /ChajagaApp/.test(navigator.userAgent) && !appWindow());
  }

  function known(ids) {
    return (Array.isArray(ids) ? ids : []).filter(usable);
  }

  function name(id) { return Object.hasOwn(ALL, id) ? ALL[id].name : null; }

  function go(id) {
    if (APP_WINDOW.includes(id) && appWindow()) appLogin(id);
    else location.assign("/oauth2/authorization/" + id);
  }

  function base64(bytes) {
    return btoa(String.fromCharCode.apply(null, bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  // 앱의 로그인 창에서 로그인하고 결과를 이 화면으로 받는다. verifier 는 이 화면만 알고 밖으로는 해시만 나간다.
  // 그래서 돌아온 code 를 누가 보더라도 이 화면에서만 쓸 수 있다. 서버 쪽: AppLogin, 배경: D-088
  let busy = false;
  async function appLogin(id) {
    if (busy) return;
    busy = true;
    let failed = "error";
    try {
      const verifier = base64(crypto.getRandomValues(new Uint8Array(32)));
      const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier));
      const reply = await appWindow().postMessage({ provider: id, challenge: base64(new Uint8Array(hash)) });
      if (reply.login === "cancel") failed = "cancel";
      else if (reply.code) {
        const response = await fetch("/api/v1/login/app", { method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ code: reply.code, verifier: verifier }) });
        if (response.ok) failed = null;
      }
    } catch (e) { /* 실패로 알린다 */ }
    busy = false;
    location.assign(failed ? "/?login=" + failed : "/");
  }

  // 시작 화면의 큰 버튼. onclick 은 돌아올 곳을 적은 뒤 go 를 부른다
  function startButton(id, onclick) {
    const one = ALL[id], h = global.Parts.h;
    return h("button", { type: "button", class: "btn " + id + "-start", onclick: function () { onclick(id); } },
      // 애플은 로고와 글자를 그린 그림을 준다. 애플이 정한 비율이라 따로 만들지 않는다: https://developer.apple.com/documentation/signinwithapplerestapi
      one.image ? h("img", { src: one.image, alt: one.start, width: "200", height: "52" }) : one.logo(),
      one.image ? null : one.start || one.name + "로 시작하기");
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
