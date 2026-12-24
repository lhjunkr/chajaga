// 홈 화면에 추가: 서비스 워커 등록과 추가하는 방법 안내. 배경: docs/decisions.md D-069
//  - 안내는 진행 중 화면에서만 보이고, 닫으면 이 브라우저에서 다시 보이지 않는다.
//  - 이미 홈 화면이나 아이폰 앱에서 연 경우와 PC 에서는 보이지 않는다.
(function (global) {
  "use strict";

  const P = global.Parts, h = P && P.h;
  const CLOSED = "chajaga.install.closed";
  let ask = null;       // 안드로이드 크롬이 준 추가 창. 없으면 메뉴에서 찾는 방법을 글로 알린다
  let redraw = null;

  global.ChajagaInstall = { guide: guide, device: device };
  if (!P) return;   // 시험에서는 device 만 쓴다

  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("/sw.js").catch(function () { /* 없어도 화면은 그대로 쓸 수 있다 */ });
  }

  // 브라우저가 아무 화면에서나 띄우는 추가 안내를 막고, 진행 중 화면의 버튼으로만 연다
  global.addEventListener("beforeinstallprompt", function (event) {
    event.preventDefault();
    ask = event;
    if (redraw) redraw();
  });
  global.addEventListener("appinstalled", function () {
    ask = null;
    close();
  });

  // "ios" · "android" · "inapp"(다른 앱 안의 브라우저. 홈 화면에 추가할 수 없다) · null(PC, 이미 설치한 찾아가 앱)
  function device(agent, touchPoints) {
    if (/ChajagaApp/.test(agent)) return null;   // 아이폰 앱이 붙이는 이름(mobile/ios)
    const ios = /iPhone|iPad|iPod/.test(agent) || (/Macintosh/.test(agent) && touchPoints > 1);
    if (!ios && !/Android/.test(agent)) return null;
    if (/KAKAOTALK|NAVER\(inapp|Instagram|FBAN|FBAV|Line\//i.test(agent)) return "inapp";
    return ios ? "ios" : "android";
  }

  function standalone() {
    return global.matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;
  }

  function closed() {
    try { return global.localStorage.getItem(CLOSED) !== null; } catch (e) { return false; }
  }

  function close() {
    try { global.localStorage.setItem(CLOSED, "1"); } catch (e) { /* 저장공간을 쓸 수 없는 브라우저 */ }
    if (redraw) redraw();
  }

  function steps(items) {
    return h("ol", { class: "steps" }, items.map(function (t) { return h("li", null, h("div", null, h("p", null, t))); }));
  }

  // onlyHere: 진행 중인 신청이 이 브라우저에만 있는가. 아이폰은 홈 화면에서 연 앱의 저장공간이 사파리와 따로다
  function guide(onlyHere) {
    const kind = device(navigator.userAgent, navigator.maxTouchPoints);
    const box = h("div");
    redraw = function () {
      const done = closed() || standalone() || kind === null;
      box.hidden = done;
      if (done) { box.replaceChildren(); return; }
      const body = kind === "inapp"
        ? h("p", null, "지금 연 화면에서는 추가할 수 없어요. 사파리나 크롬에서 chajaga.com을 열어 주세요.")
        : kind === "ios"
          ? [steps(["사파리의 공유 버튼(네모에서 위로 나가는 화살표)을 누르세요.", "[홈 화면에 추가]를 누르세요."]),
            onlyHere && h("p", { class: "sub" }, "홈 화면에서 처음 열면 지금 진행 중인 신청이 보이지 않을 수 있어요. 카카오로 로그인하면 이어집니다.")]
          : ask
            ? P.button("홈 화면에 추가", async function () {
              const prompt = ask;
              ask = null;   // 한 번만 열 수 있다
              prompt.prompt();
              const choice = await prompt.userChoice;
              if (choice && choice.outcome === "accepted") close(); else redraw();
            }, "btn line")
            : steps(["브라우저의 메뉴 버튼(⋮ 또는 ≡)을 누르세요.", "[홈 화면에 추가]를 누르세요. 삼성 인터넷은 [현재 페이지 추가] 안에 있어요."]);
      box.replaceChildren(h("section", { class: "card install", "aria-labelledby": "install-title" },
        h("h2", { id: "install-title" }, "홈 화면에서 바로 열기"),
        h("p", { class: "sub" }, "앱처럼 아이콘을 눌러 이어서 신청할 수 있어요."),
        [body].flat().filter(Boolean),
        P.button("다시 보지 않기", close, "link quiet")));
    };
    redraw();
    return box;
  }

})(typeof window !== "undefined" ? window : globalThis);
