// 첫 화면(신청 화면): 조건 → 추천 3개 → 자격 확인 → 신청(서류 안내 → 신청 순서) → 결과. 배경: docs/decisions.md D-039 · D-046 · D-050 · D-052 · D-055 · D-059 · D-060 · D-061 · D-063 · D-064 · D-066 · D-067 · D-071 · D-072 · D-076 · D-083 · D-084 · D-085 · D-086 · D-096
//
// 주소의 # 뒤가 화면을 정한다. # 뒤는 서버로 가지 않으므로 나이 · 연소득이 로그에 남지 않는다.
//   (없음)                          처음 화면. 저장한 내 정보가 있으면 필요한 도움부터. 로그인도 둘러보기도 고른 적이 없으면 시작 화면
//   #q=me · need                    내 조건 · 필요한 도움. 옛 주소(#q=age 등)는 내 조건을 연다. 답은 주소에 넣지 않고 이 탭의 sessionStorage 에 둔다
//   #login                          로그인 회사 고르기(회사가 둘 이상일 때 로그인 버튼이 연다)
//   #my                             내 정보: 기본 정보 · 내가 신청한 정책
//   #age=25&sido=11                 추천 3개 (열쇠 이름은 전체 보기 화면과 같다. 옛 주소의 &tab=housing 도 읽는다)
//   #age=25&sido=11&ask=1           문장으로 찾기 결과. 문장은 주소 · 저장소에 넣지 않고 이 화면의 변수에만 둔다
//   #p=123  ·  #p=123&step=docs     고른 정책. step 이 없으면 여정의 상태가 화면을 정한다
//   #p=123&step=check&n=2           자격 질문. n = 답한 질문 수. 뒤로 가면 그 질문부터 다시 묻는다
(function () {
  "use strict";

  const P = window.Parts, h = P.h, button = P.button;
  const journeys = window.ChajagaJourneys;
  const view = document.getElementById("view");
  const heading = document.getElementById("heading");
  const lead = document.getElementById("lead");
  const loginButton = document.getElementById("login");
  const logoutButton = document.getElementById("logout");
  const withdrawButton = document.getElementById("withdraw");
  const app = document.getElementById("app");
  const kicker = document.getElementById("kicker");
  const stage = document.getElementById("stage");
  const chip = document.getElementById("chip");
  const menu = document.getElementById("more");
  const meter = document.getElementById("meter");
  const dock = document.getElementById("dock");
  const tabs = document.getElementById("tabs");
  const account = document.getElementById("account");
  const backButton = document.getElementById("back");
  const logo = document.getElementById("logo");
  const Conditions = window.ChajagaConditions;
  const My = window.ChajagaMy;
  const Logins = window.ChajagaLogins;

  const PURPOSES = [["housing", "집 · 월세"], ["welfare", "생활비 · 돈 모으기"], ["jobs", "일자리"], ["education", "배우기"]];
  const SOURCES = { youth: "온통청년", kstartup: "K-Startup", myhome: "마이홈", alio: "잡알리오", cleaneye: "클린아이 잡플러스" };
  const CHECKS = { INCOME: "소득 기준", QUALIFICATION: "추가 자격", AGE: "나이 조건", PERIOD: "신청 기간" };
  const RELATIONS = { EXCLUSIVE: "와(과) 함께 받을 수 없어요.", DEDUCT: "을(를) 받으면 금액이 줄어요.", REQUIRES: "을(를) 먼저 받아야 해요." };
  const BLOCKS = [["PAGE_NOT_FOUND", "신청 화면을 못 찾겠어요"], ["LOGIN", "로그인 · 인증이 안 돼요"], ["DOCUMENT", "서류가 부족해요"],
    ["FORM", "무엇을 적을지 모르겠어요"], ["CLOSED", "마감됐어요"], ["NOT_ELIGIBLE", "자격이 안 된대요"], ["OTHER", "다른 이유"]];
  // 상태 → 이어서 할 화면 · 단계 번호 · 목록에 보일 말. 신청 단계에는 화면이 둘 있다(서류 안내 · 신청 순서)
  const STATES = {
    SELECTED: ["check", 2, "자격 확인할 차례"], CHECKED: ["docs", 3, "신청할 차례"], PREPARED: ["apply", 3, "신청할 차례"],
    MOVED: ["apply", 3, "신청하는 중"], SUBMITTED: ["result", 4, "결과 기다리는 중"],
    APPROVED: ["result", 4, "선정됨"], REJECTED: ["result", 4, "선정되지 않음"], STOPPED: ["stopped", 2, "그만둠"]
  };
  const STEP_NO = { check: 2, docs: 3, apply: 3, result: 4, stopped: 2 };
  const ORDER = ["check", "docs", "apply", "result"];
  const NOT_MINE = "이용자가 직접 신청하는 정책이 아니에요. 기관이나 기업이 신청합니다.";
  const GONE = "원본에서 내려간 정책이에요. 신청 기간이 끝났거나 새 공고로 바뀌었을 수 있으니, 기관에 확인하고 진행하세요.";
  const DONE = ["APPROVED", "REJECTED", "STOPPED"];
  const PICK_KEY = "chajaga.lastPick";
  const DRAFT_KEY = "chajaga.draft";   // 추천을 보기 전까지 답한 조건

  // 로그인이 끝나면 서버는 항상 이 화면(/)으로 보낸다. 전체 보기에서 로그인하러 갔으면 그 화면으로 돌려보낸다(주소는 정해진 하나만).
  // 전체 보기가 첫 화면이던 때의 공유 링크(/#age=…&tab=recruit&sort=deadline)도 그 화면이 연다.
  // 전체 보기에서 회사를 고르러 온 것이면(/#login) 돌려보내지 않고 기억했다가, 로그인하러 갈 때 다시 적는다.
  let returnPage = null, returnHash = "";
  const goingTo = (function () {
    const page = recall("chajaga.loginReturnPage");
    try { sessionStorage.removeItem("chajaga.loginReturnPage"); } catch (e) { /* 무시 */ }
    if (page === "/all.html" && location.hash === "#login") {
      returnPage = page;
      returnHash = recall("chajaga.loginReturnHash") || "";
      try { sessionStorage.removeItem("chajaga.loginReturnHash"); } catch (e) { /* 무시 */ }
      return null;
    }
    if (page === "/all.html") return page + location.search + (recall("chajaga.loginReturnHash") || "");
    const q = new URLSearchParams(location.hash.slice(1));
    const listOnly = ["chip", "sort", "q"].some(function (key) { return q.has(key); })
      || (q.has("tab") && !PURPOSES.some(function (p) { return p[0] === q.get("tab"); }));
    return q.has("age") && listOnly ? "/all.html" + location.hash : null;
  })();
  if (goingTo) {
    location.replace(goingTo);
    return;
  }

  let session = null;          // 로그인했을 때 { provider, csrfHeader, csrfToken }
  let profile = null;          // 서버에 저장한 내 정보
  let profileKnown = false;    // 서버에 저장한 것이 있는지 확인했는가. 모르면 묻지 않는다
  let tabOnly = false;         // 브라우저에 저장하지 못해 이 탭에서만 기억하는가
  let sidoList = [], jobList = [];
  let coach = null;            // 지금 보고 있는 정책의 신청 안내
  let loginFailed = null;      // 로그인하러 갔다가 로그인하지 못하고 돌아온 이유
  let logins = [];             // 켜진 로그인 회사(서버에 키가 있는 곳)
  let atDoor = false;          // 첫 주소(/)로 들어왔는가. 공유 링크 · 정책 · 내 정보로 바로 들어온 사람에게는 시작 화면을 보이지 않는다
  let browsing = false;        // "로그인 없이 둘러보기"를 이번에 골랐는가(저장할 수 없는 브라우저 몫)
  let seq = 0;                 // 늦게 온 응답이 새 화면을 덮지 않게
  let sentence = "";           // 문장으로 찾기의 문장(가린 뒤). 새로고침하면 사라진다
  let lastAsk = null;          // 같은 조건 · 같은 문장이면 다시 묻지 않는다 { key, data }
  let here = -1;               // 이 사이트 안에서 몇 번째 화면인가. 0 이면 돌아갈 화면이 없다
  let nowTab = null;           // 하단 메뉴에서 지금 칸
  let askFrom = null;          // 자격 질문을 시작한 화면의 순서(here)
  let skipOnce = false;        // 질문 화면들을 건너 되돌아가는 동안에는 그리지 않는다

  // ---- 공통 ------------------------------------------------------------------

  function remember(key, value) {
    try { sessionStorage.setItem(key, value); } catch (e) { /* 저장공간을 쓸 수 없는 브라우저 */ }
  }

  function recall(key) {
    try { return sessionStorage.getItem(key); } catch (e) { return null; }
  }

  function drop() {
    Array.from(arguments).forEach(function (key) { try { sessionStorage.removeItem(key); } catch (e) { /* 저장공간을 쓸 수 없는 브라우저 */ } });
  }

  async function getJson(url) {
    let response;
    try {
      response = await fetch(url, { cache: "no-store" });
    } catch (e) {
      throw new Error("서버에 연결할 수 없습니다. 인터넷 연결을 확인하고 다시 시도해 주세요.");
    }
    const data = response.status === 204 ? null : await response.json().catch(function () { return null; });
    if (!response.ok) throw new Error(data && data.message ? data.message : "불러오지 못했습니다. 잠시 후 다시 시도해 주세요.");
    return data;
  }

  // step: 0 조건 · 1 추천 · 2 ~ 4 고른 정책 · null 내 정보
  // more: { kicker 제목 위 작은 글, chip 제목 위 눌러서 고치는 글, dock 아래 고정 버튼, meter [지금, 전체, 읽을 글], white 흰 바탕,
  //         tab 하단 메뉴 칸, back 화살표, menu 더보기에 넣을 버튼,
  //         compact 낮은 화면에서 위쪽을 줄임 }
  function show(title, text, step, children, more) {
    const o = Object.assign({ white: step === 0, tab: step === null ? "mine" : step === 1 ? "find" : null, back: step !== null }, more);
    heading.replaceChildren.apply(heading, P.nums(title));
    lead.textContent = text || "";
    lead.hidden = !text;
    kicker.textContent = o.kicker || "";
    kicker.hidden = !o.kicker;
    document.title = title + " · 찾아가";
    document.body.classList.toggle("gray", !o.white);
    app.classList.toggle("compact", !!o.compact);
    meter.hidden = !o.meter;
    stage.textContent = o.meter ? o.meter[2] : "";
    chip.replaceChildren.apply(chip, o.chip ? [o.chip] : []);
    const items = (o.menu || []).filter(Boolean);
    menu.replaceChildren.apply(menu, items.length > 0 ? [P.more(items)] : []);
    if (o.meter) meter.firstElementChild.style.width = Math.round(o.meter[0] / (o.meter[1] + 1) * 100) + "%";
    backButton.hidden = !o.back;
    logo.hidden = o.back;
    account.hidden = step !== null;
    nowTab = o.tab;
    drawTabs();
    dock.replaceChildren.apply(dock, [o.dock].flat(Infinity).filter(Boolean));
    view.replaceChildren.apply(view, [children].flat(Infinity).filter(Boolean));
  }

  // 새 화면으로 갔을 때: 맨 위로 올리고, 화면 낭독기가 제목부터 읽게 한다
  function arrive() {
    window.scrollTo(0, 0);
    heading.focus({ preventScroll: true });
  }

  // 화면마다 순서를 적어 둔다. 화살표는 휴대폰의 뒤로 가기와 같고, 돌아갈 화면이 없을 때만 처음으로 간다
  function mark() {
    if (!history.state || typeof history.state.n !== "number") history.replaceState({ n: here + 1 }, "");
    here = history.state.n;
  }

  backButton.append(P.icon("back"));
  backButton.addEventListener("click", function () {
    if (here > 0) history.back();
    else go(/^#p=/.test(location.hash) ? recall(PICK_KEY) || "" : "");
  });

  function drawTabs() {
    tabs.hidden = !nowTab;
    app.classList.toggle("with-tabs", !!nowTab);
    tabs.replaceChildren.apply(tabs, P.tabs(nowTab, journeys.list().filter(function (i) { return !isDone(i); }).length));
  }

  // 아이폰은 키보드가 열려도 화면 높이가 그대로라, 가려진 만큼 아래 고정 버튼을 올린다
  if (window.visualViewport) {
    const lift = function () {
      const hidden = window.innerHeight - window.visualViewport.height - window.visualViewport.offsetTop;
      document.documentElement.style.setProperty("--keyboard", (window.visualViewport.scale > 1.01 || hidden < 80 ? 0 : Math.round(hidden)) + "px");
    };
    window.visualViewport.addEventListener("resize", function () {
      lift();
      const entry = document.activeElement && document.activeElement.closest(".entry");
      if (entry && window.visualViewport.scale <= 1.01) entry.scrollIntoView({ block: "nearest" });
    });
    window.visualViewport.addEventListener("scroll", lift);
  }

  function go(hash) {
    if (location.hash.replace(/^#/, "") === hash) { Promise.resolve(route()).then(arrive); return; }
    location.hash = hash;
  }

  function errorBox(message) {
    return h("p", { class: "msg error", role: "alert" }, message);
  }

  // 버튼을 누른 동안 막고, 실패하면 버튼 위에 이유를 보여 준다
  function act(label, work, kind) {
    const b = button(label, async function () {
      b.disabled = true;
      const result = await work();
      b.disabled = false;
      const old = b.previousElementSibling;
      if (old && old.getAttribute("role") === "alert") old.remove();
      if (result && result.ok === false) b.before(errorBox(result.message));
    }, kind || "btn");
    return b;
  }

  function todayKst() {
    return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" }).format(new Date());
  }

  function due(start, end, needsCheck) {
    const today = todayKst();
    const text = function (iso) { return Number(iso.slice(5, 7)) + "월 " + Number(iso.slice(8)) + "일"; };
    if (start && start > today) return h("p", { class: "due" }, text(start) + "부터 신청");
    if (!end) return h("p", { class: "due" }, needsCheck ? "신청 기간은 신청처에서 확인" : "상시 신청");
    const days = Math.round((Date.parse(end) - Date.parse(today)) / 86400000);
    if (days < 0) return h("p", { class: "due soon" }, "마감됨 (" + text(end) + ")");
    return h("p", { class: "due" + (days <= 7 ? " soon" : "") },
      (days === 0 ? "오늘 마감" : days <= 30 ? days + "일 뒤 마감" : (end.slice(0, 4) !== today.slice(0, 4) ? end.slice(0, 4) + "년 " : "") + text(end) + " 마감")
      + (days > 0 && days <= 30 ? " (" + text(end) + ")" : ""));
  }

  // ---- 1. 조건 -----------------------------------------------------------------

  function readQuery() {
    const q = new URLSearchParams(location.hash.slice(1));
    const age = Number(q.get("age"));
    if (!Number.isInteger(age) || age < 18 || age > 120 || !sidoList.some(function (s) { return s.code === q.get("sido"); })) return null;
    const out = new URLSearchParams({ age: String(age), sido: q.get("sido") });
    if (/^\d{1,9}$/.test(q.get("income") || "")) out.set("income", q.get("income"));
    if (jobList.some(function (j) { return j.code === q.get("job"); })) out.set("job", q.get("job"));
    if (PURPOSES.some(function (p) { return p[0] === q.get("tab"); })) out.set("tab", q.get("tab"));
    if (q.get("ask") === "1") out.set("ask", "1");
    return out;
  }

  // 저장한 내 정보. 로그인해서 서버에 있으면 그것, 아니면 이 브라우저의 것
  function saved() {
    return profile || My.read();
  }

  // 로그인했는데 계정에도 이 브라우저에도 저장한 내 정보가 없는가. 서버에서 불러오지 못했으면 없다고 보지 않는다(D-091)
  function noInfo() {
    return !!session && profileKnown && !saved();
  }

  // 내 조건 화면에 적힌 그대로 { age, sido, job, income }. 이 탭에서 적던 것 → 저장한 내 정보 → 마지막 추천
  // 저장한 정보가 없는 회원에게는 추천 주소에서 온 조건을 쓰지 않는다. 남이 보낸 주소일 수 있다
  function written() {
    const own = saved(), draft = recall(DRAFT_KEY);
    if (noInfo()) return fields(new URLSearchParams(/&from=pick$/.test(draft) ? "" : draft || ""));
    return fields(draft || !own ? new URLSearchParams(draft || recall(PICK_KEY) || "") : new URLSearchParams(own));
  }

  function fields(q) {
    const out = {};
    Conditions.FIELDS.forEach(function (key) { out[key] = q.get(key) || ""; });
    return out;
  }

  // 그중 쓸 수 있는 값만. 틀리게 적은 칸과 목록에 없는 코드는 빈칸으로 본다
  function values(from) {
    const out = from || written();
    Conditions.FIELDS.forEach(function (key) {
      const known = key === "sido" ? nameOf(sidoList, out[key]) : key === "job" ? nameOf(jobList, out[key]) : true;
      out[key] = known && Conditions.read(key, out[key]).value || "";
    });
    return out;
  }

  function put(changes) {
    const v = Object.assign(written(), changes);
    const q = new URLSearchParams();
    Object.keys(v).forEach(function (k) { if (v[k] !== "") q.set(k, v[k]); });
    remember(DRAFT_KEY, q.toString());
  }

  // ---- 0. 시작 화면 --------------------------------------------------------------
  // 로그인하지 않았고 둘러보기를 고른 적이 없는 사람이 첫 주소로 들어왔을 때만

  const BROWSE_KEY = "chajaga.browse";
  const LOGIN_MESSAGES = {
    cancel: "로그인을 취소했어요. 다시 하거나 로그인 없이 이용할 수 있어요.",
    error: "로그인하지 못했어요. 잠시 후 다시 시도해 주세요."
  };

  function needsStart() {
    if (!atDoor || session || !logins.length || browsing) return false;
    try { return localStorage.getItem(BROWSE_KEY) !== "1"; } catch (e) { return true; }
  }

  // choosing: 로그인 버튼을 눌러 연 것. 뒤로 갈 수 있다
  function start(choosing) {
    coach = null;
    show("받을 수 있는 정책,\n신청 끝까지 같이 가요", "로그인하면 다른 기기에서도 이어서 할 수 있어요.", 0, [
      h("p", { class: "sub" }, "처음 로그인하면 자동으로 가입돼요. 만 18세 이상만 이용할 수 있어요."),
      h("p", { class: "sub" }, h("a", { href: "/terms.html" }, "이용약관"), " · ", h("a", { href: "/privacy.html" }, "개인정보 처리방침")),
      notGov()
    ], { tab: null, back: choosing === true, dock: [
      logins.includes(Logins.last()) && h("p", { class: "last-login" }, "지난번에 " + Logins.name(Logins.last()) + "로 로그인했어요")
    ].concat(logins.map(function (id) { return Logins.startButton(id, goLogin); }), [
      button("로그인 없이 둘러보기", function () {
        browsing = true;
        try { localStorage.setItem(BROWSE_KEY, "1"); } catch (e) { /* 이번에만 기억한다 */ }
        if (choosing) { go(""); return; }
        route();
        arrive();
      }, "link")
    ]) });
  }

  // 처음 화면. 내 조건을 적던 자리로 돌아오거나 새로고침하면 다시 내 조건을 연다
  function home(message) {
    condition(message || history.state.step === "me" ? "me" : "need", message);
  }

  // 조건 두 화면 가운데 하나. 꼭 필요한 조건이 비어 있으면 내 조건을 연다
  function condition(want, message) {
    coach = null;
    if (want === "need" && saved()) drop(DRAFT_KEY);   // 저장하지 않고 고치다 만 값은 쓰지 않는다
    const v = values(), step = noInfo() ? "me" : Conditions.open(want, v), first = !new URLSearchParams(location.hash.slice(1)).has("q");
    const at = Conditions.STEPS.indexOf(step) + 1, total = Conditions.STEPS.length, screen = CONDITIONS[step](v);
    if (first && step === "me") history.replaceState({ n: here, step: "me" }, "");
    show(screen.title, screen.lead, 0, [message && step === want && errorBox(message), step === "need" && askSave(), screen.body, first && notGov()], {
      kicker: first && step === "me" && "받을 수 있는 정책, 신청 끝까지 같이 가요",
      meter: [at, total, total + "단계 중 " + at + "단계, " + screen.name],
      dock: screen.dock, tab: first ? "find" : null, back: !first, compact: step === "me"
    });
  }

  // 정부 기관이 아니라는 글과 출처. 360px 폭에서도 한 줄
  function notGov() {
    return h("p", { class: "sub not-gov" }, "정부 기관이 아니에요 · 출처: 온통청년 등 공공 자료");
  }

  // 내 조건의 칸 하나: 이름 · 입력칸 · (틀렸을 때만) 이유. 적는 대로 이 탭에 적어 두어 새로고침해도 남는다
  function entry(key, name, control, unit, optional) {
    const id = "me-" + key;
    const error = h("p", { class: "entry-error", id: id + "-error", hidden: true });
    const describe = function (wrong) {
      error.hidden = !wrong;
      if (wrong) control.setAttribute("aria-invalid", "true");
      else control.removeAttribute("aria-invalid");
      const by = [unit && id + "-unit", wrong && error.id].filter(Boolean).join(" ");
      if (by) control.setAttribute("aria-describedby", by);
      else control.removeAttribute("aria-describedby");
    };
    control.id = id;
    control.required = !optional;
    describe(false);
    control.addEventListener("input", function () {
      put({ [key]: control.value.trim() });
      if (!error.hidden && !Conditions.read(key, control.value).error) describe(false);
    });
    const row = h("div", { class: "entry" },
      h("label", { for: id }, name + (optional ? " (선택)" : "")),
      h("div", { class: "entry-box" + (unit ? "" : " pick") }, control, unit && h("span", { id: id + "-unit" }, unit)),
      error);
    return { key: key, row: row, control: control, check: function () {
      const read = Conditions.read(key, control.value);
      if (read.error) error.textContent = read.error;
      describe(!!read.error);
      return read;
    } };
  }

  function numberInput(value, example) {
    return h("input", { type: "text", inputmode: "numeric", autocomplete: "off", maxlength: 11, placeholder: example, value: value });
  }

  // 휴대폰 기본 선택창
  function select(list, value) {
    return h("select", null, h("option", { value: "", disabled: true, hidden: true, selected: !value }, "선택해 주세요"),
      list.map(function (o) { return h("option", { value: o.code, selected: o.code === value }, o.name); }));
  }

  const CONDITIONS = {
    me: function (v) {
      const typed = written();   // 틀리게 적은 숫자도 그대로 보인다
      const entries = [
        entry("age", "만 나이", numberInput(typed.age, "예: 25"), "세"),
        entry("sido", "사는 곳", select(sidoList, v.sido)),
        entry("job", "취업 상태", select(jobList, v.job)),
        entry("income", "연소득", numberInput(typed.income, "예: 2400 (비워도 돼요)"), "만원", true)
      ];
      const next = h("button", { type: "submit", class: "btn", form: "me" }, "저장하고 다음");
      const form = h("form", { id: "me", class: "entries", novalidate: true, onsubmit: async function (event) {
        event.preventDefault();
        const good = {};
        let wrong = null;
        entries.forEach(function (e) {
          const read = e.check();
          if (read.error) wrong = wrong || e;
          else good[e.key] = read.value;
        });
        if (wrong) {
          wrong.control.focus({ preventScroll: true });
          wrong.row.scrollIntoView({ block: "nearest" });
          return;
        }
        put(good);
        next.disabled = true;
        const result = await saveInfo(good);
        next.disabled = false;
        dock.querySelectorAll("[role=alert]").forEach(function (e) { e.remove(); });
        if (result.ok) go("q=need");
        else next.before(errorBox(result.message));
      } }, entries.map(function (e) { return e.row; }));
      return { name: "내 조건", title: "나에 대해 알려 주세요", lead: savedWhere(), body: form, dock: next };
    },
    need: function (v) {
      const ask = h("textarea", { class: "need", rows: 3, maxlength: 200, placeholder: "예: 취준 중인데 생활비가 부족해요", "aria-labelledby": "heading", "aria-describedby": "ask-note" });
      ask.value = sentence;
      const query = function () {
        const q = new URLSearchParams({ age: v.age, sido: v.sido });
        if (v.income) q.set("income", v.income);
        if (v.job) q.set("job", v.job);
        return q;
      };
      const find = function () {
        const q = query();
        sentence = mask(ask.value.replace(/\s+/g, " ").trim());
        if (sentence.length === 1) sentence = "";
        if (sentence) q.set("ask", "1");
        go(q.toString());
      };
      const own = saved(), old = own && own.updatedOn && own.updatedOn.slice(0, 4) !== todayKst().slice(0, 4);
      return { name: "필요한 도움", title: "어떤 도움이 필요하세요?", lead: "편하게 한 문장으로 적어 주세요. 비워 두면 조건만으로 골라요.", body: [
        h("button", { type: "button", class: "mine", onclick: function () { go("q=me"); } },
          h("span", null, Conditions.summary(v, function (kind, code) { return nameOf(kind === "sido" ? sidoList : jobList, code); })), h("b", null, "수정")),
        tabOnly && h("p", { class: "sub" }, "이 브라우저에는 저장할 수 없어, 이 탭을 닫으면 내 정보가 지워져요."),
        old && h("p", { class: "msg" }, "지난해에 저장한 나이입니다. 생일이 지났으면 고쳐 주세요."),
        ask,
        h("div", { class: "examples", role: "group", "aria-label": "예시. 누르면 위에 적혀요" }, ["생활비", "월세", "자격증", "일자리"].map(function (t) {
          return button(t, function () { ask.value = t; ask.focus(); }, "example");
        })),
        h("p", { id: "ask-note", class: "sub" }, "적은 문장은 저장하지 않아요. 정책을 고를 때만 AI(Google, 미국)로 보내요. 이름 · 연락처는 적지 마세요. ",
          h("a", { href: "/privacy.html#ai" }, "처리방침 보기"))
      ], dock: button("정책 찾기", find) };
    }
  };

  // 추천을 본 조건을 적어 둔다. 저장한 내 정보가 없으면 고치던 답(draft)도 같은 값으로 맞춘다.
  // 있으면 그대로 둔다 → 남이 보낸 추천 주소를 열어도 내 정보가 바뀌지 않는다
  function keep(query) {
    remember(PICK_KEY, query.toString());
    redraft(query);
  }

  function redraft(query) {
    if (!saved() && !noInfo()) remember(DRAFT_KEY, new URLSearchParams(Array.from(query).filter(function (e) { return e[0] !== "ask" && e[0] !== "tab"; })).toString() + "&from=pick");
  }

  // 서버의 SentencePrivacy 와 같은 규칙. 보내기 전에 브라우저에서 먼저 가린다
  function mask(text) {
    return text
      .replace(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g, "[이메일]")
      .replace(/(^|\D)\d{6}\s*[-–]?\s*[1-8]\d{6}(?!\d)/g, "$1[주민번호]")
      .replace(/(^|\D)(?:\+?82[-.\s]?0?|0)\d{1,2}[-.\s)]?\d{3,4}[-.\s]?\d{4}(?!\d)/g, "$1[전화번호]");
  }

  // ---- 1'. 내 정보 ---------------------------------------------------------------
  // 로그인하지 않아도 이 브라우저의 기록으로 보인다

  function isDone(item) {
    return DONE.indexOf(item.state) >= 0;
  }

  function my() {
    coach = null;
    const items = journeys.list(), g = My.groups(items), none = items.length === g.stopped.length;
    const group = function (name, list) {
      return [h("h3", null, name + " " + list.length), list.length > 0 && h("div", { class: "rows" }, list.map(journeyRow))];
    };
    show("내 정보", null, null, [
      askSave(),
      basics(),
      h("h2", null, "내가 신청한 정책"),
      none ? h("p", { class: "sub" }, "아직 신청한 정책이 없어요.") : [group("진행 중", g.running), group("선정", g.approved), group("미선정", g.rejected)],
      !session && items.length > 0 && h("p", { class: "sub" }, "진행 상황은 이 브라우저에만 저장돼 있습니다."
        + (loginButton.hidden ? "" : " 로그인하면 다른 기기에서도 이어서 할 수 있습니다.")),
      window.ChajagaInstall.guide(!session && g.running.length > 0),
      g.stopped.length > 0 && h("details", null, h("summary", null, "그만둔 신청 " + g.stopped.length), h("div", { class: "rows" }, g.stopped.map(journeyRow))),
      notGov()
    ], { dock: g.running.length === 0 && button("신청할 정책 찾기", function () { go(""); }) });
  }

  // 기본 정보 카드: 저장한 값 · 어디에 있는지 · 수정 · 지우기
  function basics() {
    const own = saved();
    if (!own) {
      return h("section", { class: "card" }, h("h2", null, "기본 정보"),
        h("p", { class: "sub" }, session && !profileKnown ? "저장한 정보를 불러오지 못했어요. 새로고침해 주세요." : "아직 저장한 정보가 없어요."),
        button("입력하기", function () { go("q=me"); }, "link"));
    }
    const line = function (name, value) { return [h("dt", null, name), h("dd", null, value || "적지 않음")]; };
    const error = h("div");
    return h("section", { class: "card" }, h("h2", null, "기본 정보"),
      h("dl", { class: "facts" }, line("만 나이", own.age + "세"), line("사는 곳", nameOf(sidoList, own.sido)), line("취업 상태", nameOf(jobList, own.job)),
        line("연소득", own.income && Number(own.income).toLocaleString("ko-KR") + "만원")),
      h("p", { class: "sub" }, profile ? "내 계정에 저장돼 있어요." : "이 브라우저에만 저장돼 있어요."),
      error,
      h("div", null, button("수정", function () { drop(DRAFT_KEY); go("q=me"); }, "link"),
        button("지우기", async function (event) {
          const b = event.currentTarget;
          b.disabled = true;
          const result = profile ? await sendInfo("DELETE") : { ok: true };
          b.disabled = false;
          if (!result.ok) { error.replaceChildren(errorBox(result.message)); return; }
          profile = null;
          forgetInfo();
          my();
          arrive();
        }, "link quiet")));
  }

  function journeyRow(item) {
    return P.row(h("span", { class: "two-lines" }, item.title),
      [STATES[item.state][2], !isDone(item) && item.state !== "SUBMITTED" && due(null, item.end, false)], function () { go("p=" + item.policyId); });
  }

  function savedWhere() {
    return session ? "내 계정에 저장돼요. 내 정보에서 지울 수 있어요." : "이 브라우저에만 저장돼요. 내 정보에서 지울 수 있어요.";
  }

  // 저장: 로그인했으면 서버에만, 아니면 이 브라우저에만(처리방침 1항)
  async function saveInfo(values) {
    if (!session) {
      tabOnly = !My.write(values, todayKst());
      if (tabOnly) My.clear();   // 옛 값이 남아 있으면 그 값이 쓰인다
      return { ok: true };
    }
    const result = await sendInfo("PUT", My.body(values));
    if (result.ok) {
      profile = My.fromServer(Object.assign({}, values, { updatedOn: todayKst() }));
      profileKnown = true;
      My.clear();
    }
    return result;
  }

  async function sendInfo(method, body) {
    const headers = { "Content-Type": "application/json" };
    headers[session.csrfHeader] = session.csrfToken;
    let response;
    try {
      response = await fetch("/api/v1/me/profile", { method: method, headers: headers, body: body && JSON.stringify(body) });
    } catch (e) {
      return { ok: false, message: "서버에 연결할 수 없습니다. 잠시 후 다시 눌러 주세요." };
    }
    if (response.ok) return { ok: true };
    if (response.status === 401 || response.status === 403) {
      await login();   // 로그인이 끝났거나 토큰이 낡았다
      return { ok: false, message: session ? "처리하지 못했습니다. 한 번 더 눌러 주세요."
        : method === "PUT" ? "로그인이 끝났어요. 다시 누르면 이 브라우저에만 저장해요." : "로그인이 끝났어요. 다시 로그인한 뒤 지워 주세요." };
    }
    const data = await response.json().catch(function () { return null; });
    return { ok: false, message: data && data.message ? data.message : "처리하지 못했습니다. 잠시 후 다시 눌러 주세요." };
  }

  // 로그인했는데 서버에는 없고 이 브라우저에만 있으면 계정에 저장할지 묻는다. 묻기 전에는 보내지 않는다
  function askSave() {
    const own = My.read();
    if (!session || !profileKnown || profile || !own || own.declined) return null;
    return h("section", { class: "card" }, h("h2", null, "이 브라우저의 내 정보를 계정에도 저장할까요?"),
      h("p", { class: "sub" }, "저장하면 다른 기기에서도 쓸 수 있어요."),
      act("저장하기", async function () {
        const result = await saveInfo(own);
        if (result.ok) route();
        return result;
      }, "btn line"),
      button("저장하지 않기", function () { My.decline(true); route(); }, "link quiet"));
  }

  // 이 브라우저에 남은 내 정보와 이 탭에 적어 둔 조건을 지운다
  function forgetInfo() {
    My.clear();
    drop(DRAFT_KEY, PICK_KEY);
    tabOnly = false;
  }

  // ---- 2. 추천 3개 -------------------------------------------------------------

  async function recommend(query) {
    coach = null;
    const mine = ++seq;
    keep(query);
    searching("조건에 맞는 정책을 고르고 있어요.", conditionChip());
    const params = new URLSearchParams(query);
    params.delete("tab");
    if (query.get("tab")) params.set("purpose", query.get("tab"));
    let data;
    try {
      data = await getJson("/api/v1/recommendations?" + params);
    } catch (e) {
      if (mine === seq) show("추천을 불러오지 못했어요", null, 1, errorBox(e.message), { chip: conditionChip(), dock: button("다시 시도", function () { recommend(query); }) });
      return;
    }
    if (mine !== seq) return;
    if (data.items.length === 0) {
      show("조건에 맞는 정책이 없어요", "사는 곳이나 취업 상태를 바꾸면 더 찾을 수 있어요.", 1, h("div", { class: "rows" }, allRow(query)),
        { chip: conditionChip(), dock: button("조건 바꾸기", function () { go("q=me"); }) });
      return;
    }
    show("이 정책부터\n신청해 보세요", null, 1, picks(data.items.map(function (item) { return [item, null]; }), false),
      { chip: conditionChip(), menu: reportMenu("추천", data.items.map(function (p) { return p.title + " (정책 " + p.policyId + ")"; })) });
  }

  function conditionChip() {
    return h("button", { type: "button", class: "mine", onclick: function () { go("q=me"); } }, h("span", null, summaryText()), h("b", null, "수정"));
  }

  function summaryText() {
    return Conditions.summary(values(fields(new URLSearchParams(recall(PICK_KEY) || ""))), function (kind, code) { return nameOf(kind === "sido" ? sidoList : jobList, code); });
  }

  // arrive()는 응답이 온 뒤에 실행된다. 기다리는 동안에도 제목이 보이게 바로 맨 위로 올린다
  function searching(text, asked) {
    show("정책을 찾는 중이에요", text, 1, waiting(), { chip: asked });
    window.scrollTo(0, 0);
  }

  function waiting() {
    return h("div", { class: "wait", "aria-hidden": "true" }, h("span"), h("span"));
  }

  function allRow(query) {
    return P.row("조건에 맞는 정책 전체 보기", null, "/all.html#" + new URLSearchParams(Array.from(query).filter(function (e) { return e[0] !== "ask"; })));
  }

  // 추천된 정책은 순위와 상관없이 모두 같은 카드. pairs = [[정책, 추천 이유]]
  function picks(pairs, byAi) {
    const ai = byAi || pairs.some(function (p) { return p[0].card || p[0].annualKrw; });
    return [pairs.map(function (p) { return bestCard(p[0], p[1]); }),
      ai && h("p", { class: "sub" }, P.grade("ai"), " 원문과 다르면 원문이 맞아요."),
      h("p", { class: "sub" }, "찾아가는 정부 기관이 아니에요. 최종 자격은 신청처에서 확인하세요.")];
  }

  async function findBySentence(query) {
    coach = null;
    const mine = ++seq;
    keep(query);
    const asked = h("button", { type: "button", class: "mine", onclick: function () { go("q=need"); } }, h("span", null, sentence), h("b", null, "수정"));
    const key = query.toString() + "\n" + sentence;
    let data = lastAsk && lastAsk.key === key ? lastAsk.data : null;
    if (!data) {
      searching("적어 주신 문장에 맞는 정책을 고르고 있어요. 5초쯤 걸릴 수 있어요.", asked);
      const body = { age: Number(query.get("age")), sido: query.get("sido"), sentence: sentence };
      if (query.has("income")) body.income = Number(query.get("income"));
      if (query.has("job")) body.job = query.get("job");
      try {
        const response = await fetch("/api/v1/recommendations/sentence", {
          method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), cache: "no-store"
        });
        data = await response.json().catch(function () { return null; });
        if (!response.ok) throw new Error(data && data.message ? data.message : "찾지 못했습니다. 잠시 후 다시 시도해 주세요.");
      } catch (e) {
        if (mine === seq) {
          show("찾지 못했어요", null, 1, errorBox(e instanceof TypeError ? "서버에 연결할 수 없습니다. 인터넷 연결을 확인하고 다시 시도해 주세요." : e.message),
            { chip: asked, dock: button("다시 시도", function () { findBySentence(query); }) });
        }
        return;
      }
      if (mine !== seq) return;
      lastAsk = { key: key, data: data };
    }
    const notes = [
      data.route === "SENSITIVE" && h("p", { class: "sub" }, "건강 · 마음에 관한 낱말이 있어 문장을 AI로 보내지 않고 낱말로만 찾았어요."),
      data.mode === "TAGS" && data.route !== "SENSITIVE" && data.tags.length > 0
        && h("p", { class: "sub" }, (data.route === "AI" ? "AI 응답이 늦어" : "지금은 AI를 쓸 수 없어") + " '" + data.tags.map(function (t) { return t.label; }).join("', '") + "' 관련 정책 가운데 골랐어요.")
    ];
    if (data.items.length === 0) {
      show("맞는 정책을 못 찾았어요", "넣은 조건 안에는 적어 주신 문장에 맞는 정책이 없어요.", 1, [notes, h("div", { class: "rows plain" },
        P.row("나이 · 사는 곳 바꾸기", null, function () { go("q=me"); }), allRow(query))],
        { chip: asked, dock: button("다르게 적어 보기", function () { go("q=need"); }) });
      return;
    }
    show(data.near ? "가장 가까운 정책 " + data.items.length + "개" : "이 정책부터\n신청해 보세요", data.near ? "딱 맞는 정책은 없지만, 도움이 될 수 있어요" : null, 1,
      [notes, picks(data.items.map(function (p) { return [p.policy, p.reason]; }), data.mode === "AI")],
      { chip: asked, menu: reportMenu("추천", data.items.map(function (p) { return p.policy.title + " (정책 " + p.policy.policyId + ")"; })) });
  }

  function reportMenu(where, options) {
    return [button("틀렸어요", function () { menu.querySelector(".more-button").click(); P.sheet("어디가 틀렸나요?", P.reportForm(where, "틀렸어요", options)); }, "item")];
  }

  // 금액. 여러 개면 한 줄에 하나씩, 짧은 것만 크게 보인다
  function money(lines) {
    const longest = Math.max.apply(null, lines.map(function (t) { return t.length; }));
    return h("div", { class: "money" + (longest > 17 ? " long" : "") }, lines.map(function (t) { return h("p", null, P.nums(t)); }));
  }

  // 카드의 금액과 기간. 빌리는 돈이면 그렇게 적는다
  function moneyBox(card, title) {
    const m = window.ChajagaPlain.money(card, title);
    return [m.label && h("p", { class: "sub" }, m.label), m.lines.length > 0 ? money(m.lines) : h("p", null, P.nums(card.summary || "")), m.period && h("p", { class: "sub" }, P.nums(m.period))];
  }

  // 시작하지 않았으면 여정을 만들고 연다
  async function begin(item) {
    const result = await journeys.start({ id: item.policyId, title: item.title, end: item.applyEndDate });
    if (result.ok) go("p=" + item.policyId);
    return result;
  }

  // 금액이 없어도 무엇을 받는지는 알 수 있게 한다
  function what(item) {
    const card = item.card;
    if (card && card.amount) return card.amount;
    if (item.annualKrw) return "1년에 " + Math.round(item.annualKrw / 10000).toLocaleString("ko-KR") + "만원";
    return null;
  }

  function cautions(item) {
    return [item.route.noRoute && "직접 신청하는 방법이 원문에 없어요."].concat(item.relations.map(function (r) { return "'" + r.title + "'" + RELATIONS[r.type]; })).filter(Boolean);
  }

  function bestCard(item, reason) {
    const card = item.card, checks = item.checks.map(function (c) { return CHECKS[c]; });
    return h("section", { class: "card best" },
      h("h2", { class: "two-lines" }, item.title),
      card && (card.amount || !item.annualKrw) ? moneyBox(card, item.title).filter(function (line) { return line && line.textContent; }) : what(item) && money([what(item)]),
      reason && h("p", null, reason),
      card && h("p", { class: "sub" }, [card.kinds.join(" · "), "대상: " + (card.target || "") + (card.targetCheck ? (card.target ? " (확인 필요)" : "확인 필요") : "")].filter(Boolean).join(", ")),
      h("p", { class: "sub" }, [item.org, "출처 " + (SOURCES[item.source] || item.source)].filter(Boolean).join(", ")),
      checks.length > 0 && h("p", { class: "sub" }, "직접 확인할 것: " + checks.join(", ")),
      due(item.applyStartDate, item.applyEndDate, item.checks.indexOf("PERIOD") >= 0),
      cautions(item).map(function (t) { return h("p", { class: "box" }, t); }),
      act(journeys.get(item.policyId) ? "이어서 하기" : "자격 확인하기", function () { return begin(item); }));
  }

  // ---- 3 ~ 6. 고른 정책 ----------------------------------------------------------

  async function journey(id, step) {
    const mine = ++seq;
    if (!coach || coach.policyId !== id) {
      coach = null;
      show("불러오는 중입니다", null, 2, waiting());
      try {
        const loaded = await getJson("/api/v1/policies/" + id + "/coach");
        if (mine !== seq) return;
        coach = loaded;
      } catch (e) {
        if (mine === seq) {
          show("신청 안내를 불러오지 못했어요", null, 2, [errorBox(e.message), button("처음으로", function () { go(""); }, "link")],
            { menu: [removeButton(id)], dock: button("다시 시도", function () { journey(id, step); }) });
        }
        return;
      }
    }
    const item = journeys.get(id);
    if (!item && coach.gone) {   // 새로 시작할 수 없는 정책
      show("원본에서 내려간\n정책이에요", coach.org, 2, h("p", null, "신청 기간이 끝났거나 새 공고로 바뀌었을 수 있어요."),
        { white: true, kicker: coach.title, dock: button("처음으로", function () { go(""); }) });
      return;
    }
    if (!item) {   // 주소만 받아서 연 사람: 눌러야 시작한다
      show("이 정책을\n신청해 볼까요?", coach.org, 2, [due(coach.applyStartDate, coach.applyEndDate, coach.periodNeedsCheck), benefit(), foot([benefitPart()].filter(Boolean))],
        { white: true, kicker: coach.title, dock: act("이 정책으로 시작", async function () {
          const result = await journeys.start({ id: id, title: coach.title, end: coach.applyEndDate });
          if (result.ok) route();
          return result;
        }) });
      return;
    }
    if (step === "back") step = "apply";   // 전에 있던 '신청을 마쳤나요?' 화면의 주소
    const current = STATES[item.state][0];
    // 아직 오지 않은 화면은 열지 않는다
    const allowed = step && VIEWS[step] && ORDER.indexOf(step) <= ORDER.indexOf(current);
    const name = item.state !== "STOPPED" && allowed ? step : current;
    const screen = VIEWS[name](item);
    const parts = (screen.parts || []).filter(Boolean);
    show(screen.title, screen.lead, STEP_NO[name], [
      coach.gone && !isDone(item) && h("p", { class: "box" }, GONE),
      !screen.only && item.localOnly && h("p", { class: "msg" }, "이 정책의 진행 상황은 서버에 저장하지 않고 이 브라우저에만 둡니다. 로그아웃하면 지워집니다."),
      screen.body, foot(parts)
    ], { white: true, kicker: screen.kicker === undefined ? coach.title : screen.kicker, dock: screen.dock, meter: screen.meter,
      menu: [screen.menu, !coach.gone && h("a", { href: "/p/" + id, target: "_blank", rel: "noopener" }, "정책 원문 전체"), parts.length > 0 && reportMenu("정책 " + id, parts.map(function (p) { return p[0]; })),
        item.state !== "STOPPED" && journeys.NEXT[item.state].indexOf("STOPPED") >= 0 && act("이 신청 그만두기", function () { return move("STOPPED"); }, "item"),
        removeButton(id), h("p", { class: "sub" }, "출처: " + coach.sourceLabel)].flat() });
  }

  // 화면 맨 아래: AI 정리 표시를 화면마다 한 번만. 출처와 원문 링크는 더보기에 있다. parts = 이 화면에 보인 칸 [[이름, AI 정리인가]]
  function foot(parts) {
    return parts.some(function (p) { return p[1]; }) && h("p", { class: "sub" }, P.grade("ai"), " 원문과 다르면 원문이 맞아요.");
  }

  function aiPart(key, title) {
    return coach.ai[key] && [title, true];
  }

  function removeButton(id) {
    return journeys.get(id) && act("여정 지우기", async function () {
      if (!window.confirm("이 정책의 진행 기록을 지울까요? 되돌릴 수 없습니다.")) return null;
      const result = await journeys.remove(id);
      if (result.ok) go("my");
      return result;
    }, "item");
  }

  // 상태만 바뀌고 새 화면으로 간 것이 아니므로 뒤로 가기 기록을 늘리지 않는다
  async function move(to) {
    const result = await journeys.move(coach.policyId, to);
    if (result.ok) {
      history.replaceState(history.state, "", "#p=" + coach.policyId);
      await route();
      arrive();
    }
    return result;
  }

  function open(step) {
    go("p=" + coach.policyId + "&step=" + step);
  }

  // 순서가 있는 안내: 번호 하나에 행동 하나
  function numbered(items) {
    return h("ol", { class: "steps" }, items.filter(Boolean).map(function (item) { return h("li", null, h("div", null, item)); }));
  }

  // 코드가 확실히 말할 수 있는 것만 '중단'이다. AI 가 찾은 제외 조건은 경고로만 보여 준다
  function stops() {
    const out = [];
    const age = me().age, sido = me().sido;
    const min = coach.minAge, max = coach.maxAge;
    if (coach.closed) out.push("신청이 마감됐어요.");
    if (age && !(min && max && min > max) && ((min && age < min) || (max && age > max))) {
      out.push("넣은 나이(만 " + age + "세)가 이 정책의 나이 조건(" + coach.ageText + ")에 맞지 않아요.");
    }
    if (sido && coach.sidoCodes.length > 0 && coach.sidoCodes.indexOf(sido) < 0) {
      out.push("넣은 지역(" + nameOf(sidoList, sido) + ")에서는 신청할 수 없는 정책이에요. 대상 지역: "
        + coach.sidoCodes.map(function (c) { return nameOf(sidoList, c); }).filter(Boolean).join(", "));
    }
    if (coach.route.modes.length === 1 && coach.route.modes[0] === "NONE") out.push(NOT_MINE);
    return out;
  }

  // ---- 3. 자격 질문 ---------------------------------------------------------------
  // 답은 이 탭의 sessionStorage 에만 둔다. 서버로는 사용자가 누른 '신청하러 가기'의 결과(걸림 · 안 걸림)만 간다

  const ANSWER_KEY = "chajaga.answers.";
  const ANSWERS = [["yes", "네"], ["no", "아니요"]];
  const SAID = { yes: "네", no: "아니요", unknown: "잘 모르겠어요" };
  const BULLET = /^[\sㅇ○◦□·∙•*-]+/;

  // 넣은 조건 { age, sido, job }. 모르면 null
  function me() {
    const pick = new URLSearchParams(recall(PICK_KEY) || "");
    const old = saved() || {};
    return { age: Number(pick.get("age")) || Number(old.age) || null, sido: pick.get("sido") || old.sido || null, job: pick.get("job") || old.job || null };
  }

  function nameOf(list, code) {
    const found = list.find(function (o) { return o.code === code; });
    return found ? found.name : null;
  }

  function check(result) {
    return async function () {
      const r = await journeys.check(coach.policyId, result);
      if (r.ok) {
        await rewind();
        open("docs");
      }
      return r;
    };
  }

  // 자격 확인이 끝나면 질문 화면들을 뒤로 가기 기록에서 걷어 낸다. 남겨 두면 신청 순서에서 뒤로 갈 때 같은 화면이 질문 수만큼 나온다
  async function rewind() {
    if (askFrom === null || askFrom >= here) return;
    const back = here - askFrom;
    skipOnce = true;
    await new Promise(function (done) {
      window.addEventListener("popstate", done, { once: true });
      history.go(-back);
    });
    here -= back;
  }

  // 넣은 조건과 맞춰 보지 못했거나 어긋난 정책의 조건. 어긋난 나이 · 지역은 stops() 가 먼저 막는다
  function unsure() {
    const mine = me(), out = [];
    const min = coach.minAge, max = coach.maxAge;
    const names = function (codes, list) { return codes.map(function (c) { return nameOf(list, c); }).filter(Boolean).join(", "); };
    if (coach.ageText && (min || max) && (!mine.age || (min && max && min > max))) out.push({ sentence: "나이: " + coach.ageText });
    if (!mine.sido && coach.sidoCodes.length > 0 && coach.sidoCodes.length < sidoList.length) out.push({ sentence: "사는 곳: " + names(coach.sidoCodes, sidoList) + (coach.sidoCodes.length > 1 ? " 중 하나" : "") });
    if (coach.jobCodes.length > 0 && coach.jobCodes.indexOf(mine.job) < 0) {
      out.push({ sentence: "취업 상태: " + names(coach.jobCodes, jobList) + (coach.jobCodes.length > 1 ? " 중 하나" : ""), topic: coach.jobCodes.length === 1 ? window.ChajagaCheck.TOPICS[coach.jobCodes[0]] : null });
    }
    return out;
  }

  // 물을 것. 만들어 둔 질문이 없으면 자격 원문에서 읽을 수 있는 조건만 마지막 질문으로 묻는다
  function questions() {
    const rules = window.ChajagaCheck, o = coach.original;
    if (coach.questions && rules.any(coach.questions, me().age)) return coach.questions;
    return rules.plain(window.ChajagaPlain.split([o.qualification, coach.incomeText].filter(Boolean).join("\n")));
  }

  // 받을 수 있는 혜택: 금액 · 기간. 금액이 없으면 한 줄 요약, 요약도 없으면 원문
  function benefit() {
    const c = coach.card;
    if (!c || !(c.amount || c.summary)) return P.original("지원 내용", coach.original.support);
    return h("section", { class: "card hero" }, moneyBox(c, coach.title));
  }

  function benefitPart() {
    return coach.card && (coach.card.amount || coach.card.summary) ? ["혜택", true] : coach.original.support && ["지원 내용", false];
  }

  function incomeTable(text) {
    const m = coach.medianIncome, rates = m ? window.ChajagaCheck.percents(text) : [];
    if (rates.length === 0) return null;
    return h("details", { class: "income" }, h("summary", null, "소득표 보기"), h("table", null,
      h("caption", null, m.year + "년 기준 한 달 가구 소득"),
      h("thead", null, h("tr", null, h("th", { scope: "col" }, "가구원"), rates.map(function (r) { return h("th", { scope: "col" }, r + "%"); }))),
      h("tbody", null, m.monthly.slice(0, 6).map(function (won, i) {
        return h("tr", null, h("th", { scope: "row" }, (i + 1) + "명"), rates.map(function (r) { return h("td", null, Math.round(won * r / 100).toLocaleString("ko-KR") + "원"); }));
      }))),
      h("p", { class: "sub" }, "출처: ", h("a", { href: m.sourceUrl, target: "_blank", rel: "noopener" }, m.sourceName),
        ". 소득을 세는 방법은 정책마다 달라요."));
  }

  function otherPolicy(kind) {
    return button("다른 정책 보기", function () { go(recall(PICK_KEY) || ""); }, kind);
  }

  function readAnswers() {
    try { return JSON.parse(recall(ANSWER_KEY + coach.policyId) || "{}"); } catch (e) { return {}; }   // 깨진 값은 버린다
  }

  // 질문 → 묻지 못한 조건 → 결과. 한 번에 하나만 보인다
  function askScreen() {
    const rules = window.ChajagaCheck, set = questions(), mine = me(), answers = readAnswers();
    const extra = { more: unsure(), original: coach.original.qualification, ages: mine.age ? [coach.minAge, coach.maxAge].filter(Boolean) : [] };
    const run = function () { return rules.run(set, mine, answers, extra); };
    const save = function () { remember(ANSWER_KEY + coach.policyId, JSON.stringify(answers)); };
    const answered = function (s) { return s.asked.map(rules.key).concat(s.last && s.last.answer ? [s.last.key] : []); };
    let s = run(), before;
    if (rules.upgrade(s, answers)) { save(); s = run(); }
    let keys = answered(s);

    // 주소의 n 이 답한 수보다 작으면 그 질문으로 돌아온 것이다. 그 뒤의 답은 앞의 답에 따라 달라지므로 함께 지운다
    const wanted = new URLSearchParams(location.hash.slice(1)).get("n");
    if (wanted === null) askFrom = here;
    if (/^\d{1,3}$/.test(wanted || "") && Number(wanted) < keys.length) {
      before = answers[keys[Number(wanted)]];
      keys.slice(Number(wanted)).forEach(function (k) { delete answers[k]; });
      save();
      s = run();
      keys = answered(s);
    }
    history.replaceState(history.state, "", "#p=" + coach.policyId + "&step=check&n=" + keys.length);

    const choose = function (name, list) {
      const pick = function (value) {
        answers[name] = value;
        save();
        go("p=" + coach.policyId + "&step=check&n=" + (keys.length + 1));
      };
      return [P.answers(list, before, pick), button(SAID.unknown, function () { pick("unknown"); }, "link quiet")];
    };
    const total = Math.max(Math.min(set.questions.length, rules.MAX), s.asked.length + 1) + (s.last ? 1 : 0);
    const ONLY_HERE = "답은 이 기기에만 남아요.";

    const q = s.next;
    if (q) {
      return { title: q.question, lead: ONLY_HERE, only: true, meter: [s.asked.length + 1, total, "자격 확인, " + (s.asked.length + 1) + "번째 질문"],
        parts: [["질문: " + q.question, true]], dock: choose(rules.key(q), ANSWERS), body: [
          !mine.age && (q.minAge || q.maxAge) && h("p", { class: "sub" }, "만 " + (q.minAge || "") + " ~ " + (q.maxAge || "") + "세에게만 해당하는 질문이에요."),
          q.choices.length > 0 && h("ul", { class: "choices" }, q.choices.map(function (c) { return h("li", null, P.bold(c.replace(BULLET, ""))); })),
          incomeTable(q.question + "\n" + q.evidence)] };
    }
    if (!s.result) {
      return { title: "이 조건에\n모두 해당하나요?", lead: ONLY_HERE, only: true, meter: [s.asked.length + 1, s.asked.length + 1, "자격 확인, 마지막 질문"],
        parts: [["마지막 질문의 조건", false]], dock: choose(s.last.key, ANSWERS), body: [
          h("ul", { class: "choices" }, s.last.sentences.map(function (t) { return h("li", null, P.bold(t)); }))] };
    }

    const again = keys.length > 0 && button("처음부터 다시 답하기", function () {
      askFrom = here + 1;
      go("p=" + coach.policyId + "&step=check&n=0");
    }, "item");
    const type = s.types.length > 0 && h("p", null, "해당하는 유형: " + s.types.join(", "));
    if (s.result === "OK") {
      return { title: "신청할 수 있어 보여요", lead: "최종 자격은 신청처가 확인해요", menu: again, parts: [["판정", false], benefitPart()],
        dock: act("신청하러 가기", check("CLEAR")), body: [type, benefit()] };
    }
    // 걸리는 것은 없지만 보이지 못한 조건이 남았다. 물어본 것이 없으면 맞는다고 말하지 않는다
    if (s.result === "NEAR") {
      const some = keys.length > 0;
      return { title: some ? "거의 다 맞아요" : "신청 자격을\n확인해 보세요", lead: (some ? "남은" : "신청") + " 조건은 공고문에서 확인하세요", menu: again,
        parts: [["판정", false], benefitPart(), aiPart("exclusion", "받을 수 없는 경우"), aiPart("check_question", "확인 질문"), aiPart("conflict_hint", "함께 받을 수 없는 것")],
        dock: [notice("btn line"), act("신청하러 가기", check("CLEAR"))], body: [type, benefit(), P.ai("이런 경우 받을 수 없어요", coach.ai.exclusion),
          P.ai("스스로 확인해 보세요", coach.ai.check_question), P.ai("함께 받을 수 없는 것", coach.ai.conflict_hint)] };
    }
    const why = rules.explain(s, answers);
    if (s.result === "HARD") {
      return { title: "지금은\n신청하기 어려워요", menu: again, parts: [["판정", false], ["조건", false]], dock: [otherPolicy(), anyway()], body: [
        reasons("이 답 때문이에요", why.items)] };
    }
    const n = why.items.length;
    const call = rules.phone((coach.ai.contact || []).map(function (c) { return c.value; }));
    return { menu: again, title: why.risky ? "신청이 안 될 수도 있어요" : n > 3 ? "확인할 것이\n" + n + "가지 있어요" : n > 1 ? n + "가지만 더\n확인하면 돼요" : "하나만 더\n확인하면 돼요",
      parts: [["판정", false], ["조건", false], call && ["전화번호", true]], dock: [askWhere(call), anyway()], body: [
        n > 0 ? reasons("이것을 확인해 보세요", why.items) : h("p", null, "원문만으로는 내 나이에 맞는 조건을 알 수 없어요."),
        s.hidden > 0 && h("p", null, "남은 조건은 공고문에서 확인하세요. ", call && !coach.gone && h("a", { href: "/p/" + coach.policyId, target: "_blank", rel: "noopener" }, "공고문 보기")),
        askWho(call), h("div", null, otherPolicy("link"))] };
  }

  // 이유: 물어본 것은 질문과 내 답, 묻지 못한 조건은 원문
  function reasons(title, items) {
    return items.length > 0 && h("section", null, h("h2", { class: "small" }, title), h("ul", { class: "why" }, items.map(function (item) {
      return item.question ? h("li", null, h("strong", null, item.question), h("span", { class: "sub" }, "내 답: " + SAID[item.answer]))
        : h("li", null, h("span", null, P.bold(item.sentence.replace(BULLET, ""))));
    })));
  }

  // 할 일: 전화번호가 있으면 전화, 없으면 공고문
  function askWho(call) {
    const org = (call && call.name) || coach.org;
    return (org || call) && h("p", null, "물어볼 곳: ", org && h("strong", null, org), org && call && " ", call && call.number);
  }

  function askWhere(call) {
    return call ? h("a", { class: "btn", href: "tel:" + call.number.replace(/\D/g, "") }, "전화로 물어보기") : notice("btn");
  }

  // 내려간 정책은 상세 페이지가 없다(404)
  function notice(kind) {
    return !coach.gone && h("a", { class: kind, href: "/p/" + coach.policyId, target: "_blank", rel: "noopener" }, "공고문 보기");
  }

  function anyway() {
    return act("그래도 신청하러 가기", check("WARNED"), "link quiet");
  }

  const VIEWS = {
    check: function (item) {
      const stop = stops()[0];
      const stopped = stop && reasons("이 조건 때문이에요", [{ sentence: stop }]);
      if (item.state !== "SELECTED") {
        const now = STATES[item.state][0], warned = item.eligibility === "WARNED";
        return { title: stop ? "지금은\n신청하기 어려워요" : warned ? "걸리는 조건이 있다고\n표시했어요" : "걸리는 조건이 없다고\n확인했어요",
          lead: !stop && warned ? "신청처에 먼저 물어보는 게 좋아요." : null, parts: [!stop && !warned && benefitPart()], body: stopped || (!warned && benefit()),
          dock: button(STEP_NO[now] < STEP_NO.result ? "신청하러 가기" : "이어서 하기", function () { open(now); }) };
      }
      if (stop) return { title: "지금은\n신청하기 어려워요", parts: [["판정", false]], body: stopped, dock: [otherPolicy(), anyway()] };
      return askScreen();
    },

    // 모든 정책이 이 화면을 거친다. 서류가 필요 없다고 단정하지 않는다
    docs: function (item) {
      const listed = coach.documents.length > 0, found = listed ? null : window.ChajagaPlain.documents(coach.original.documents);
      const some = listed || !found || found.items.length > 0;
      const elsewhere = !some && found.elsewhere, inMethod = !some && !elsewhere && window.ChajagaPlain.papersIn(coach.original.method);
      return { title: some ? "이런 서류가 필요해요" : elsewhere ? "서류 목록이\n공고문에만 있어요" : inMethod ? "서류는 신청 방법에\n함께 적혀 있어요" : "공고에 적힌\n서류가 없어요",
        lead: some ? null : elsewhere ? (coach.route.url ? "다음 화면에서 기관 홈페이지를 열어 공고문을 확인하세요." : "담당 기관에 필요한 서류를 물어보세요.") : inMethod ? "다음 화면에서 확인하세요." : "신청할 때 서류를 요청받을 수 있어요.",
        parts: [some && ["필요한 서류", listed], aiPart("attach_caution", "첨부할 때 주의")], body: [
          listed ? numbered(coach.documents.map(documentRow)) : found ? found.items.length > 0 && numbered(found.items.map(paperRow))
            : h("section", { class: "card" }, P.lines(window.ChajagaApply.readable(coach.original.documents))),
          P.ai("첨부할 때 주의", coach.ai.attach_caution),
          found && found.more && h("p", { class: "sub" }, found.more === "ask" ? "심사할 때 서류를 더 요구할 수 있어요." : "이 밖에 더 내는 서류가 있을 수 있어요.")
        ], dock: act("다음", async function () {
          const result = item.state === "CHECKED" ? await journeys.move(coach.policyId, "PREPARED") : null;
          if (!result || result.ok) open("apply");
          return result;
        }) };
    },

    // 신청 방법을 이 화면에서 끝까지 읽고 버튼을 누른다. 접거나 창으로 띄우지 않는다
    apply: function (item) {
      const route = coach.route, site = route.site, rules = window.ChajagaApply;
      const applying = item.state === "PREPARED" || item.state === "MOVED", canMove = item.state === "PREPARED";
      const finish = finishing();
      const using = route.done === "이용함", nobody = route.modes.length === 1 && route.modes[0] === "NONE";
      const applySite = site && site.role === "APPLY";
      const place = rules.siteName(site) || "기관 홈페이지";
      const contact = (coach.ai.contact || []).map(function (c) { return c.value; }).join(", ");
      const away = window.ChajagaPlain.offline(coach.original.method, route.modes);   // 방문 · 우편
      const guide = rules.guide(coach.original.method, route, away.only);
      const verb = using ? "이용하세요" : "신청하세요", lost = guide.items.some(function (i) { return i.type === "unknown"; });
      const title = nobody ? "직접 신청하는\n정책이 아니에요"
        : away.only && !using ? { "방문": "방문해서\n신청하세요", "우편": "우편으로\n신청하세요" }[away.label] || "방문하거나\n우편으로 신청하세요"
        : !route.url && lost ? "담당 기관에\n물어보세요" : lost ? "신청 방법을\n찾아보세요" : route.url && applySite ? place + "에서\n이렇게 " + verb : "이렇게 " + verb;
      const rows = {
        copy: function () { return h("h3", null, "정책 이름을 복사해요"); },
        open: function () { return h("h3", null, "아래 버튼으로 " + rules.object(place) + " 열어요"); },
        login: function (i) { return [h("h3", null, "로그인해요"), h("p", null, i.text)]; },
        menu: function (i) { return [h("h3", null, applySite && !using ? "메뉴에서 신청해요" : "메뉴에서 찾아요"), h("p", null, i.text)]; },
        search: function (i) { return [h("h3", null, "신청할 곳을 찾아요"), h("p", null, i.text)]; },
        method: function (i) { return [h(i.text.length <= 40 ? "h3" : "p", null, P.nums(i.text)), i.lines && P.lines(i.lines), i.hint && h("p", { class: "sub" }, i.hint)]; },
        whole: function (i) { return [h("h3", null, "공고에 적힌 대로 " + (using ? "이용해요" : "신청해요")), P.lines(i.text)]; },
        unknown: function () { return h("p", null, "공고에 신청 방법이 적혀 있지 않아요. " + (route.url ? "홈페이지에서 정책 이름으로 찾아보세요." : "담당 기관에 정책 이름을 말하고 물어보세요.")); }
      };
      return { title: title,
        parts: [["신청 링크", false], ["신청 방법", false], aiPart("form_tip", "입력칸 설명"), aiPart("pre_submit", "내기 전에 확인"), contact && ["문의할 곳", true]],
        menu: button("필요한 서류 다시 보기", function () { open("docs"); }, "item"),
        dock: [route.url && h("a", { class: "btn", href: route.url, target: "_blank", rel: "noopener noreferrer nofollow", onclick: canMove ? finish.opened : null }, place + " 열기"),
          coach.backup && h("a", { class: "btn line", href: coach.backup.url, target: "_blank", rel: "noopener noreferrer nofollow", onclick: canMove ? finish.opened : null },
            coach.backup.kind === "HOME" ? "안 열리면 홈페이지 첫 화면 열기" : "안 열리면 예비 링크 열기"),
          applying && finish.done(route.url ? "link" : "btn")], body: [
          nobody && h("p", { class: "box" }, NOT_MINE),
          guide.items.length > 0 && numbered(guide.items.map(function (i) { return [rows[i.type](i), i.copy && P.copy(coach.title)].flat().filter(Boolean); })),
          guide.notes && P.lines(guide.notes),
          guide.after && h("section", { class: "card" }, h("h3", null, "신청한 뒤"), P.lines(guide.after)),
          route.noRoute && !nobody && !lost && h("p", { class: "sub" }, "신청 방법이 없으면 담당 기관에 문의하세요."),
          route.url && !away.only && !nobody && site && site.commonCautions && h("p", { class: "sub" }, P.grade("person"), " " + site.commonCautions),
          P.ai("입력칸 설명", coach.ai.form_tip),
          P.ai("내기 전에 확인", coach.ai.pre_submit),
          !route.url && coach.org && h("p", null, h("strong", null, "담당 기관: "), coach.org),
          contact && h("p", null, h("strong", null, "문의할 곳: "), P.nums(contact)),
          applying && h("div", { class: "rows" }, finish.blocked)
        ] };
    },

    result: function (item) {
      const title = { SUBMITTED: coach.route.done === "이용함" ? "이용을 기록했어요" : "제출했어요. 이제 결과를 기다리세요",
        APPROVED: "축하해요, 선정됐어요", REJECTED: "이번에는 선정되지 않았어요" }[item.state] || "결과";
      return { title: title, parts: [aiPart("result_announce", "결과 발표"), aiPart("contact", "문의할 곳")], body: [
        P.ai("결과 발표", coach.ai.result_announce),
        P.ai("문의할 곳", coach.ai.contact),
        !coach.ai.result_announce && item.state === "SUBMITTED" && h("p", { class: "box" }, "원문에서 발표 날짜를 찾지 못했어요. 신청처의 '나의 신청 내역'이나 문자를 확인하세요."),
        item.state === "SUBMITTED" && h("h2", null, "결과가 나왔나요?")
      ], dock: item.state === "SUBMITTED" ? [h("div", { class: "answers" }, act("선정됐어요", function () { return move("APPROVED"); }, "answer"), act("선정되지 않았어요", function () { return move("REJECTED"); }, "answer")),
        act("아직 제출 전이에요", function () { return move("MOVED"); }, "link quiet")]
        : button(item.state === "REJECTED" ? "다음 정책 보기" : "다른 정책도 보기", function () { go(recall(PICK_KEY) || ""); }) };
    },

    stopped: function () {
      return { title: "그만둔 신청이에요", dock: [act("처음부터 다시 하기", function () { return move("SELECTED"); }), otherPolicy("link quiet")] };
    }
  };

  // 신청 순서 아래의 [신청을 마쳤어요]와 [신청하다 막혔어요]. 이 버튼을 눌러야만 SUBMITTED 로 넘어간다
  function finishing() {
    const id = coach.policyId;
    let saving = null;   // 사이트를 열 때 뒤에서 하는 MOVED 저장
    const done = function (kind) { return act(coach.route.done === "이용함" ? "이용했어요" : "신청을 마쳤어요", async function () {
      if (saving) await saving;
      const now = journeys.get(id);
      for (const to of now ? window.ChajagaApply.toSubmitted(now.state) : []) {
        const result = await journeys.move(id, to);
        if (!result.ok) return result;
      }
      open("result");
      return null;
    }, kind); };
    // 화면을 다시 그리지 않는다 → 돌아왔을 때 보던 자리가 그대로다. 저장하지 못했으면 done 이 다시 저장한다
    const opened = function () {
      const now = journeys.get(id);
      if (saving || !now || now.state !== "PREPARED") return;
      saving = journeys.move(id, "MOVED").then(function () { saving = null; });
    };
    const help = h("div");
    const blocked = h("details", null, h("summary", null, "신청하다 막혔어요"), h("div", { class: "stack" },
      h("fieldset", null, h("legend", null, "어디서 막혔나요?"), h("div", { class: "chips" }, BLOCKS.map(function (b) {
        return h("label", { class: "chip" }, h("input", { type: "radio", name: "block", value: b[0], onchange: function () {
          journeys.block(id, b[0]);
          help.replaceChildren(h("p", { role: "status" }, blockHelp(b[0])));
        } }), h("span", null, b[1]));
      }))), help));
    return { opened: opened, done: done, blocked: blocked };
  }

  function blockHelp(reason) {
    return {
      PAGE_NOT_FOUND: "사업명을 복사해 사이트 검색창에 넣어 보세요. 없으면 담당 기관에 전화로 물어보는 게 가장 빨라요.",
      LOGIN: "간편인증이 안 되면 다른 인증 방법을 고르거나 컴퓨터에서 다시 해 보세요.",
      DOCUMENT: "부족한 서류 이름을 적어 두고, 오른쪽 위 더보기(점 세 개)의 '필요한 서류 다시 보기'에서 확인하세요.",
      FORM: "모르는 칸은 비워 둔 채 임시 저장하고, 담당 기관에 물어보세요.",
      CLOSED: "공고문에서 다음 모집 시기를 확인하세요. 이 신청은 그만두고 다른 정책을 볼 수 있어요.",
      NOT_ELIGIBLE: "안내받은 이유를 확인하세요. 이 신청은 그만두고 다른 정책을 볼 수 있어요.",
      OTHER: "담당 기관에 사업명을 말하고 물어보세요."
    }[reason];
  }

  // 원문에서 나눈 서류 이름. 발급 링크는 서류 사전에 같은 이름이 있을 때만 붙인다
  function paperRow(name) {
    const d = window.ChajagaPlain.sameDocument(name, coach.documentLinks || []);
    const from = d && window.ChajagaApply.docSource(d);
    return [h("h3", null, name), from && from.link && h("a", { class: "issue", href: d.issueUrl, target: "_blank", rel: "noopener noreferrer" }, from.link)];
  }

  function documentRow(d) {
    const from = window.ChajagaApply.docSource(d);
    return [h("h3", null, d.name, d.options && " (" + d.options + ")"),
      d.condition && h("p", null, "내는 경우: " + d.condition),
      from.link && h("a", { class: "issue", href: d.issueUrl, target: "_blank", rel: "noopener noreferrer" }, from.link),
      from.line && h("p", { class: "sub" }, from.line),
      d.sharedSkip && h("p", { class: "sub" }, "행정정보 공동이용에 동의하면 생략할 수 있다고 원문에 적혀 있어요.")];
  }

  // ---- 주소 → 화면 -------------------------------------------------------------

  function route() {
    const q = new URLSearchParams(location.hash.slice(1));
    const id = Number(q.get("p"));
    let shown;
    mark();
    if (Number.isSafeInteger(id) && id > 0) {
      shown = journey(id, q.get("step"));
    } else if (q.has("login") && logins.length && !session) {
      seq++;
      start(true);
    } else if (q.has("my")) {
      seq++;
      my();
    } else if (q.has("age") || q.has("sido")) {
      const query = readQuery();
      if (query && query.has("ask")) {
        if (sentence) shown = findBySentence(query);
        else {
          seq++;
          redraft(query);
          condition("need", "새로고침하면 적은 문장은 지워집니다(저장하지 않아요). 다시 적어 주세요.");
        }
      } else if (query) shown = recommend(query);
      else { seq++; home("주소에 담긴 조건을 읽을 수 없습니다. 나이와 사는 곳을 다시 골라 주세요."); }
    } else {
      seq++;
      if (q.has("q")) condition(q.get("q"));
      else if (needsStart()) start();
      else home();
    }
    return shown;
  }

  // ---- 로그인 -----------------------------------------------------------------
  // 로그인하러 가기 전의 주소(# 뒤)를 이 탭에 적어 두었다가 돌아오면 되살린다

  function goLogin(id) {
    if (returnPage) remember("chajaga.loginReturnPage", returnPage);
    remember("chajaga.loginReturnHash", location.hash === "#login" ? returnHash : location.hash);
    Logins.go(id);
  }

  loginButton.addEventListener("click", function () {
    if (Logins.dress(loginButton, logins)) { goLogin("kakao"); return; }
    returnHash = location.hash;
    go("login");
  });

  logoutButton.addEventListener("click", async function () {
    const headers = {};
    headers[session.csrfHeader] = session.csrfToken;
    const response = await fetch("/logout", { method: "POST", headers: headers }).catch(function () { return null; });
    if (!response || (!response.ok && response.status !== 403)) {
      view.prepend(errorBox("로그아웃하지 못했습니다. 한 번 더 눌러 주세요."));
      return;
    }
    await login();
    if (session) {
      view.prepend(errorBox("로그아웃하지 못했습니다. 한 번 더 눌러 주세요."));
      return;
    }
    forget();
    atDoor = true;
    go("");
  });

  // 공용 컴퓨터에서 다음 사람이 보지 않게 이 브라우저의 사본을 지운다
  function forget() {
    journeys.clear();
    forgetInfo();
    if (window.ChajagaFavorites) window.ChajagaFavorites.disconnect(true);
    try {
      Object.keys(sessionStorage).filter(function (k) { return k.indexOf(ANSWER_KEY) === 0; })
        .forEach(function (k) { sessionStorage.removeItem(k); });
    } catch (e) { /* 무시 */ }
  }

  withdrawButton.addEventListener("click", async function () {
    if (!window.confirm(Logins.withdrawQuestion(session.provider))) return;
    withdrawButton.disabled = true;
    const headers = {};
    headers[session.csrfHeader] = session.csrfToken;
    const response = await fetch("/api/v1/me", { method: "DELETE", headers: headers }).catch(function () { return null; });
    const done = response !== null && response.status === 204;
    if (done) {
      forget();
      Logins.forget();
    }
    await login();
    withdrawButton.disabled = false;
    if (done) {
      history.replaceState(null, "", "/");
      atDoor = true;
      await route();
    }
    view.prepend(done ? h("p", { class: "msg", role: "status" }, "탈퇴했습니다. 회원 정보와 서버의 즐겨찾기 · 신청 여정 · 저장한 조건을 지웠습니다.")
      : errorBox("탈퇴하지 못했습니다. 새로고침한 뒤 다시 시도해 주세요."));
    arrive();
  });

  document.getElementById("opinion").append(P.report("첫 화면", "의견 보내기"));

  async function login() {
    let me = { loginAvailable: false, loggedIn: false };
    try { me = await getJson("/api/v1/me"); } catch (e) { /* 상태를 모르면 버튼을 숨긴다. 화면은 로그인 없이도 된다 */ }
    session = me.loggedIn ? { provider: me.provider, csrfHeader: me.csrfHeader, csrfToken: me.csrfToken } : null;
    if (session) Logins.remember(session.provider);
    profile = null;
    profileKnown = false;
    logins = Logins.known(me.loginProviders);
    Logins.dress(loginButton, logins);
    loginButton.hidden = !logins.length || me.loggedIn;
    logoutButton.hidden = !me.loggedIn;
    withdrawButton.hidden = !me.loggedIn;
    const savedReturnHash = recall("chajaga.loginReturnHash");
    const cameFromLogin = savedReturnHash !== null;
    try { sessionStorage.removeItem("chajaga.loginReturnHash"); } catch (e) { /* 무시 */ }
    const savedHash = cameFromLogin ? savedReturnHash : "";
    const result = new URLSearchParams(location.search).get("login");
    loginFailed = session ? null : result === "error" ? "error" : result === "cancel" || cameFromLogin ? "cancel" : null;
    if (location.search || savedHash) history.replaceState(null, "", "/" + (savedHash || location.hash));
    if (!session) return;
    await Promise.all([
      journeys.connect(session),
      getJson("/api/v1/me/profile").then(function (p) {
        profile = My.fromServer(p);
        profileKnown = true;
        if (profile) My.clear();
        else if (cameFromLogin) My.decline(false);
      }, function () { /* 모르면 이 브라우저의 것을 쓰고 묻지 않는다 */ }),
      cameFromLogin && window.ChajagaFavorites && window.ChajagaFavorites.available()
        ? window.ChajagaFavorites.connect({ csrfHeader: session.csrfHeader, csrfToken: session.csrfToken, merge: true }) : null
    ]);
    if (savedHash === "#my" && noInfo()) history.replaceState(null, "", "/");   // 내 정보에서 가입했으면 바로 내 조건을 적는다
  }

  journeys.onChange(drawTabs);

  async function init() {
    await Promise.all([
      getJson("/api/v1/regions/sido").then(function (list) { sidoList = list; }),
      getJson("/api/v1/job-statuses").then(function (list) { jobList = list; }),
      login()
    ]).then(async function () {
      atDoor = location.hash.length < 2;
      await route();
      if (loginFailed) view.prepend(errorBox(LOGIN_MESSAGES[loginFailed]));
    }, function (e) {
      show("화면을 열지 못했어요", null, 0, [errorBox(e.message), button("다시 시도", function () { location.reload(); })]);
    });
    window.addEventListener("hashchange", async function () {
      if (skipOnce) { skipOnce = false; return; }
      await route();
      arrive();
    });
  }

  init();
})();
