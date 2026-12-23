// 첫 화면(신청 화면): 조건 → 추천 3개 → 자격 확인 → 신청(서류 안내 → 신청 순서) → 결과. 배경: docs/decisions.md D-039 · D-046 · D-050 · D-052 · D-055 · D-059 · D-060 · D-061 · D-063 · D-064 · D-066
//
// 주소의 # 뒤가 화면을 정한다. # 뒤는 서버로 가지 않으므로 나이 · 연소득이 로그에 남지 않는다.
//   (없음)                          처음 화면. 전에 넣은 조건이 있으면 마지막 질문부터
//   #q=age · sido · job · income · need   조건을 한 화면에 하나씩. 답은 주소에 넣지 않고 이 탭의 sessionStorage 에 둔다
//   #my                             진행 중인 신청 · 끝난 신청
//   #age=25&sido=11                 추천 3개 (열쇠 이름은 전체 보기 화면과 같다. 옛 주소의 &tab=housing 도 읽는다)
//   #age=25&sido=11&ask=1           문장으로 찾기 결과. 문장은 주소 · 저장소에 넣지 않고 이 화면의 변수에만 둔다
//   #p=123  ·  #p=123&step=docs     고른 정책. step 이 없으면 여정의 상태가 화면을 정한다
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
  const meter = document.getElementById("meter");
  const dock = document.getElementById("dock");
  const tabs = document.getElementById("tabs");
  const account = document.getElementById("account");
  const backButton = document.getElementById("back");
  const logo = document.getElementById("logo");
  const Conditions = window.ChajagaConditions;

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
  const DONE = ["APPROVED", "REJECTED", "STOPPED"];
  const PICK_KEY = "chajaga.lastPick";
  const DRAFT_KEY = "chajaga.draft";   // 추천을 보기 전까지 답한 조건

  // 로그인이 끝나면 서버는 항상 이 화면(/)으로 보낸다. 전체 보기에서 로그인하러 갔으면 그 화면으로 돌려보낸다(주소는 정해진 하나만).
  // 전체 보기가 첫 화면이던 때의 공유 링크(/#age=…&tab=recruit&sort=deadline)도 그 화면이 연다.
  const goingTo = (function () {
    const page = recall("chajaga.loginReturnPage");
    try { sessionStorage.removeItem("chajaga.loginReturnPage"); } catch (e) { /* 무시 */ }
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

  let session = null;          // 로그인했을 때 { csrfHeader, csrfToken }
  let profile = null;          // 서버에 저장한 조건
  let sidoList = [], jobList = [];
  let coach = null;            // 지금 보고 있는 정책의 신청 안내
  let loginFailed = false;     // 로그인하러 갔다가 로그인하지 못하고 돌아왔는가
  let seq = 0;                 // 늦게 온 응답이 새 화면을 덮지 않게
  let sentence = "";           // 문장으로 찾기의 문장(가린 뒤). 새로고침하면 사라진다
  let lastAsk = null;          // 같은 조건 · 같은 문장이면 다시 묻지 않는다 { key, data }
  let here = -1;               // 이 사이트 안에서 몇 번째 화면인가. 0 이면 돌아갈 화면이 없다
  let nowTab = null;           // 하단 메뉴에서 지금 칸

  // ---- 공통 ------------------------------------------------------------------

  function remember(key, value) {
    try { sessionStorage.setItem(key, value); } catch (e) { /* 저장공간을 쓸 수 없는 브라우저 */ }
  }

  function recall(key) {
    try { return sessionStorage.getItem(key); } catch (e) { return null; }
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

  // step: 0 조건 · 1 추천 · 2 ~ 4 고른 정책 · null 진행 중인 신청
  // more: { kicker 제목 위 작은 글, dock 아래 고정 버튼, meter [지금, 전체, 이름], white 흰 바탕, tab 하단 메뉴 칸, back 화살표 }
  function show(title, text, step, children, more) {
    const o = Object.assign({ white: step === 0, tab: step === null ? "mine" : null, back: step !== null }, more);
    heading.textContent = title;
    lead.textContent = text || "";
    lead.hidden = !text;
    kicker.textContent = o.kicker || "";
    kicker.hidden = !o.kicker;
    document.title = title + " · 찾아가";
    document.body.classList.toggle("gray", !o.white);
    meter.hidden = !o.meter;
    stage.textContent = o.meter ? o.meter[1] + "단계 중 " + o.meter[0] + "단계, " + o.meter[2] : "";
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
    window.visualViewport.addEventListener("resize", lift);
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

  // 지금까지 넣은 조건 { age, sido, job, income }. 이 탭에서 답한 것 → 마지막 추천 → 서버에 저장한 것
  function values() {
    const from = [recall(DRAFT_KEY), recall(PICK_KEY)].find(Boolean);
    const q = new URLSearchParams(from || ""), old = from ? {} : profile || {}, out = {};
    ["age", "sido", "job", "income"].forEach(function (key) {
      const v = q.get(key) || (old[key] === null || old[key] === undefined ? "" : String(old[key]));
      const known = key === "sido" ? nameOf(sidoList, v) : key === "job" ? nameOf(jobList, v) : !Conditions[key](v).error;
      out[key] = v && known ? v : "";
    });
    return out;
  }

  function put(key, value) {
    const v = values();
    v[key] = value;
    const q = new URLSearchParams();
    Object.keys(v).forEach(function (k) { if (v[k] !== "") q.set(k, v[k]); });
    remember(DRAFT_KEY, q.toString());
  }

  function home(message) {
    coach = null;
    condition(message ? "age" : Conditions.first(values()), message);
  }

  // 조건 질문 하나. 앞의 답이 비어 있으면 그 질문부터 묻는다
  function condition(want, message) {
    coach = null;
    const v = values(), step = Conditions.open(want, v), first = !new URLSearchParams(location.hash.slice(1)).has("q");
    const forward = function (value) { put(step, value); go("q=" + Conditions.next(step)); };
    const screen = CONDITIONS[step](v, forward);
    show(screen.title, screen.lead, 0, [message && errorBox(message), screen.body], {
      kicker: first && step === "age" && "받을 수 있는 정책, 신청 끝까지 같이 가요",
      meter: [Conditions.STEPS.indexOf(step) + 1, Conditions.STEPS.length, screen.name],
      dock: screen.dock, tab: first ? "find" : null, back: !first
    });
  }

  // 숫자 하나를 적는 화면. Enter 와 [다음]이 같다
  function numberScreen(key, unit, example, value, forward) {
    const id = "number-" + key;
    const input = h("input", { id: id, type: "text", inputmode: "numeric", autocomplete: "off", maxlength: 11, placeholder: example, "aria-labelledby": "heading", value: value });
    const error = h("p", { class: "msg error", role: "alert", id: id + "-error" });
    error.hidden = true;
    const form = h("form", { id: id + "-form", novalidate: true, onsubmit: function (event) {
      event.preventDefault();
      const read = Conditions[key](input.value);
      if (!read.error) { forward(read.value); return; }
      error.textContent = read.error;
      error.hidden = false;
      input.setAttribute("aria-invalid", "true");
      input.setAttribute("aria-describedby", error.id);
      input.focus();
    } }, h("label", { class: "number" }, input, h("span", null, unit)));
    return { body: [form, error], next: h("button", { type: "submit", class: "btn", form: form.id }, "다음") };
  }

  const CONDITIONS = {
    age: function (v, forward) {
      const n = numberScreen("age", "세", "예: 25", v.age, forward);
      return { name: "나이", title: "만 나이가 어떻게 되세요?", body: n.body, dock: n.next };
    },
    sido: function (v, forward) {
      return { name: "사는 곳", title: "어디에 사세요?", lead: "지역마다 받을 수 있는 정책이 달라요.",
        body: P.answers(sidoList.map(function (s) { return [s.code, s.name]; }), v.sido, forward, "grid") };
    },
    job: function (v, forward) {
      return { name: "취업 상태", title: "지금 어떤 상태세요?", lead: "가장 가까운 것 하나를 골라 주세요.",
        body: P.answers(jobList.map(function (j) { return [j.code, j.name]; }), v.job, forward) };
    },
    income: function (v, forward) {
      const n = numberScreen("income", "만원", "예: 2400", v.income, forward);
      return { name: "연소득", title: "1년에 얼마를 버세요?", lead: "소득 기준이 있는 정책을 맞춰 볼 때만 써요. 몰라도 괜찮아요.", body: n.body,
        dock: [n.next, button("건너뛰기", function () { forward(""); }, "link quiet")] };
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
      const old = profile && profile.updatedOn && profile.updatedOn.slice(0, 4) !== todayKst().slice(0, 4);
      return { name: "필요한 도움", title: "어떤 도움이 필요하세요?", lead: "편하게 한 문장으로 적어 주세요. 비워 두면 조건만으로 골라요.", body: [
        h("button", { type: "button", class: "mine", onclick: function () { go("q=age"); } },
          h("span", null, Conditions.summary(v, function (kind, code) { return nameOf(kind === "sido" ? sidoList : jobList, code); })), h("b", null, "수정")),
        old && h("p", { class: "msg" }, "지난해에 저장한 나이입니다. 생일이 지났으면 고쳐 주세요."),
        ask,
        h("div", { class: "examples", role: "group", "aria-label": "예시. 누르면 위에 적혀요" }, ["생활비", "월세", "자격증", "일자리"].map(function (t) {
          return button(t, function () { ask.value = t; ask.focus(); }, "example");
        })),
        session && profileButtons(query)
      ], dock: [h("p", { id: "ask-note", class: "sub" }, "적은 문장은 저장하지 않아요. 정책을 고를 때만 AI(Google, 미국)로 보내요. 이름 · 연락처는 적지 마세요. ",
        h("a", { href: "/privacy.html#ai" }, "처리방침")), button("정책 찾기", find)] };
    }
  };

  // 추천을 본 조건을 적어 둔다. 고치던 답(draft)도 같은 값으로 맞춘다
  function keep(query) {
    remember(PICK_KEY, query.toString());
    remember(DRAFT_KEY, new URLSearchParams(Array.from(query).filter(function (e) { return e[0] !== "ask" && e[0] !== "tab"; })).toString());
  }

  // 서버의 SentencePrivacy 와 같은 규칙. 보내기 전에 브라우저에서 먼저 가린다
  function mask(text) {
    return text
      .replace(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g, "[이메일]")
      .replace(/(^|\D)\d{6}\s*[-–]?\s*[1-8]\d{6}(?!\d)/g, "$1[주민번호]")
      .replace(/(^|\D)(?:\+?82[-.\s]?0?|0)\d{1,2}[-.\s)]?\d{3,4}[-.\s]?\d{4}(?!\d)/g, "$1[전화번호]");
  }

  // ---- 1'. 진행 중인 신청 --------------------------------------------------------
  // 로그인하지 않아도 이 브라우저의 기록으로 보인다

  function isDone(item) {
    return DONE.indexOf(item.state) >= 0;
  }

  function progress() {
    coach = null;
    const items = journeys.list();
    const running = items.filter(function (i) { return !isDone(i); }), done = items.filter(isDone);
    show("진행 중인 신청", running.length > 0 ? "이어서 할 신청을 고르세요." : "진행 중인 신청이 없어요.", null, [
      running.map(journeyCard),
      done.length > 0 && h("details", null, h("summary", null, "끝난 신청 " + done.length + "개"), done.map(journeyCard)),
      running.length === 0 && button("신청할 정책 찾기", function () { go(""); }),
      !session && items.length > 0 && h("p", { class: "sub" }, "진행 상황은 이 브라우저에만 저장돼 있습니다."
        + (loginButton.hidden ? "" : " 로그인하면 다른 기기에서도 이어서 할 수 있습니다."))
    ]);
  }

  function journeyCard(item) {
    return h("section", { class: "card" }, h("h3", null, item.title), h("p", { class: "sub" }, STATES[item.state][2]),
      !isDone(item) && item.state !== "SUBMITTED" && due(null, item.end, false),
      button(isDone(item) ? "다시 보기" : "이어서 하기", function () { go("p=" + item.policyId); }, "btn line"));
  }

  // 조건은 누른 경우에만 서버에 저장한다(처리방침 1항)
  function profileButtons(query) {
    const save = async function (method, body) {
      const headers = { "Content-Type": "application/json" };
      headers[session.csrfHeader] = session.csrfToken;
      try {
        const response = await fetch("/api/v1/me/profile", { method: method, headers: headers, body: body && JSON.stringify(body) });
        if (response.ok) return { ok: true };
        const data = await response.json().catch(function () { return null; });
        return { ok: false, message: data && data.message ? data.message : "저장하지 못했습니다. 다시 로그인해 주세요." };
      } catch (e) {
        return { ok: false, message: "서버에 연결할 수 없습니다. 잠시 후 다시 눌러 주세요." };
      }
    };
    const box = h("div");
    const status = h("p", { class: "sub", role: "status" });
    box.append(status, act("내 조건 저장", async function () {
      const q = query();
      if (!q) return null;
      const body = { age: Number(q.get("age")), sido: q.get("sido") };
      if (q.has("income")) body.income = Number(q.get("income"));
      if (q.has("job")) body.job = q.get("job");
      const result = await save("PUT", body);
      if (result.ok) {
        profile = Object.assign({ updatedOn: todayKst() }, body);
        status.textContent = "저장했습니다. 다음에 로그인하면 채워 드립니다.";
      }
      return result;
    }, "link"));
    if (profile) {
      box.append(" ", act("저장한 조건 지우기", async function () {
        const result = await save("DELETE");
        if (result.ok) { profile = null; home(); }
        return result;
      }, "link quiet"));
    }
    return box;
  }

  // ---- 2. 추천 3개 -------------------------------------------------------------

  async function recommend(query) {
    coach = null;
    const mine = ++seq;
    keep(query);
    show("먼저 신청할 정책", "고르는 중입니다.", 1, []);
    const params = new URLSearchParams(query);
    params.delete("tab");
    if (query.get("tab")) params.set("purpose", query.get("tab"));
    let data;
    try {
      data = await getJson("/api/v1/recommendations?" + params);
    } catch (e) {
      if (mine === seq) show("추천을 불러오지 못했어요", null, 1, [errorBox(e.message), button("다시 시도", function () { recommend(query); })]);
      return;
    }
    if (mine !== seq) return;
    const all = h("a", { class: "btn line", href: "/all.html#" + query }, "조건에 맞는 정책 전체 보기");
    if (data.items.length === 0) {
      show("조건에 맞는 정책이 없어요", "필요한 것을 '모두'로 바꾸면 더 넓게 찾습니다.", 1,
        [button("조건 바꾸기", function () { go("q=age"); }), all]);
      return;
    }
    show("먼저 신청할 정책 " + data.items.length + "개", "맞는 정책 " + data.candidates
      + "개 가운데 직접 확인할 조건이 적고 마감이 가까운 순서로 골랐어요. 하나를 골라 시작하세요.", 1,
      [data.items.map(function (item) { return pickCard(item); }), excludedBox(data.excluded), all, pickFoot(data.items)]);
  }

  // ---- 2'. 문장으로 찾기 ---------------------------------------------------------

  async function findBySentence(query) {
    coach = null;
    const mine = ++seq;
    keep(query);
    const all = h("a", { class: "btn line", href: "/all.html#" + new URLSearchParams(Array.from(query).filter(function (e) { return e[0] !== "ask"; })) },
      "조건에 맞는 정책 전체 보기");
    const key = query.toString() + "\n" + sentence;
    let data = lastAsk && lastAsk.key === key ? lastAsk.data : null;
    if (!data) {
      show("고르고 있어요", "적어 주신 문장에 맞는 정책을 찾고 있어요. 5초쯤 걸릴 수 있어요.", 1, []);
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
          show("찾지 못했어요", null, 1, [errorBox(e instanceof TypeError ? "서버에 연결할 수 없습니다. 인터넷 연결을 확인하고 다시 시도해 주세요." : e.message),
            button("다시 시도", function () { findBySentence(query); }), button("조건 바꾸기", function () { go("q=need"); }, "btn line")]);
        }
        return;
      }
      if (mine !== seq) return;
      lastAsk = { key: key, data: data };
    }
    const asked = h("p", { class: "box" }, "적은 문장: " + sentence);
    const notes = [
      data.route === "SENSITIVE" && h("p", { class: "sub" }, "건강 · 마음에 관한 낱말이 있어 문장을 AI로 보내지 않고 낱말로만 찾았어요."),
      data.mode === "TAGS" && data.route !== "SENSITIVE" && data.tags.length > 0
        && h("p", { class: "sub" }, (data.route === "AI" ? "AI 응답이 늦어" : "지금은 AI를 쓸 수 없어") + " '" + data.tags.map(function (t) { return t.label; }).join("', '") + "' 관련 정책 가운데 골랐어요.")
    ];
    if (data.items.length === 0) {
      show("못 찾았어요", "적어 주신 문장에 맞는 정책을 넣은 조건 안에서 찾지 못했어요.", 1, [asked, notes,
        button("다르게 적어 보기", function () { go("q=need"); }),
        button("조건 바꾸기", function () { go("q=age"); }, "btn line"), excludedBox(data.excluded), all]);
      return;
    }
    show((data.near ? "가장 가까운 정책 " : "먼저 신청할 정책 ") + data.items.length + "개",
      data.near ? "딱 맞는 정책은 없지만, 도움이 될 수 있어요"
        : (data.mode === "AI" ? "적어 주신 필요를 바로 해결하는 정책을 AI가 골랐어요. " : "적어 주신 문장에 맞는 정책을 골랐어요. ")
          + "자격은 다음 화면에서 확인해요.", 1,
      [asked, notes, data.items.map(function (p) { return pickCard(p.policy, p.reason); }), excludedBox(data.excluded),
        button("다르게 적어 보기", function () { go("q=need"); }, "link"), all, pickFoot(data.items.map(function (p) { return p.policy; }), data.mode === "AI")]);
  }

  // 받는 것 · 대상. 대상을 아직 확인하지 못한 정책은 숨기지 않고 그렇다고 알린다
  function gives(card) {
    const what = card.kinds.join(" · ") + [card.amount, card.period].filter(Boolean).map(function (v) { return ", " + v; }).join("");
    return h("dl", { class: "gives" },
      what && h("dt", null, "받는 것"), what && h("dd", null, what),
      h("dt", null, "대상"), h("dd", null, card.targetCheck ? (card.target ? card.target + " (대상 확인 필요)" : "대상 확인 필요") : card.target));
  }

  // 신청 대상이 달라 뺀 정책. 잘못 뺀 것을 사용자가 찾을 수 있게 목록을 열어 볼 수 있다
  function excludedBox(excluded) {
    if (!excluded || excluded.count === 0) return null;
    return h("details", { class: "excluded" },
      h("summary", null, "신청 대상이 달라 뺀 정책 " + excluded.count + "건 보기"),
      h("ul", null, excluded.items.map(function (e) {
        return h("li", null, h("a", { href: "/p/" + e.policyId, target: "_blank", rel: "noopener" }, e.title), h("span", { class: "sub" }, " " + e.target + "만"));
      })),
      excluded.count > excluded.items.length && h("p", { class: "sub" }, "앞의 " + excluded.items.length + "건만 보여요."));
  }

  // 추천 화면의 AI 정리 표시 · 신고. 카드마다 두지 않고 맨 아래에 한 번만 둔다
  function pickFoot(items, byAi) {
    const ai = byAi || items.some(function (p) { return p.card || p.annualKrw; });
    return h("div", { class: "stack" }, ai && h("p", { class: "sub" }, P.grade("ai"), " 원문과 다르면 원문이 맞아요."),
      P.report("추천", null, items.map(function (p) { return p.title + " (정책 " + p.policyId + ")"; })));
  }

  function pickCard(item, reason) {
    const checks = item.checks.map(function (c) { return CHECKS[c]; });
    return h("section", { class: "card ranked" },
      h("span", { class: "rank", "aria-label": item.rank + "순위" }, String(item.rank)),
      h("div", null,
        h("h2", null, item.title),
        item.card && item.card.summary && h("p", null, item.card.summary),
        item.card && gives(item.card),
        reason && h("p", null, "추천 이유: " + reason),
        h("p", { class: "sub" }, [item.org, "출처 " + (SOURCES[item.source] || item.source)].filter(Boolean).join(", ")),
        item.annualKrw && h("p", null, "1년에 " + Math.round(item.annualKrw / 10000).toLocaleString("ko-KR") + "만원"),
        due(item.applyStartDate, item.applyEndDate, item.checks.indexOf("PERIOD") >= 0),
        h("p", null, checks.length === 0 ? "넣은 조건에서 걸리는 것이 없어요." : "직접 확인할 것: " + checks.join(", ")),
        item.route.noRoute && h("p", { class: "box" }, "직접 신청하는 방법이 원문에 없어요."),
        item.relations.map(function (r) { return h("p", { class: "box" }, "'" + r.title + "'" + RELATIONS[r.type]); }),
        act(journeys.get(item.policyId) ? "이어서 하기" : "이 정책으로 시작", async function () {
          const result = await journeys.start({ id: item.policyId, title: item.title, end: item.applyEndDate });
          if (result.ok) go("p=" + item.policyId);
          return result;
        }, item.rank === 1 ? "btn" : "btn line")));
  }

  // ---- 3 ~ 6. 고른 정책 ----------------------------------------------------------

  async function journey(id, step) {
    const mine = ++seq;
    if (!coach || coach.policyId !== id) {
      coach = null;
      show("불러오는 중입니다", null, 2, []);
      try {
        const loaded = await getJson("/api/v1/policies/" + id + "/coach");
        if (mine !== seq) return;
        coach = loaded;
      } catch (e) {
        if (mine === seq) {
          show("신청 안내를 불러오지 못했어요", null, 2,
            [errorBox(e.message), button("다시 시도", function () { journey(id, step); }), button("처음으로", function () { go(""); }, "btn line"), removeButton(id)]);
        }
        return;
      }
    }
    let item = journeys.get(id);
    if (!item) {   // 주소만 받아서 연 사람: 눌러야 시작한다
      show(coach.title, coach.org, 2, [due(coach.applyStartDate, coach.applyEndDate, coach.periodNeedsCheck), P.original("지원 내용", coach.original.support),
        act("이 정책으로 시작", async function () {
          const result = await journeys.start({ id: id, title: coach.title, end: coach.applyEndDate });
          if (result.ok) route();
          return result;
        })]);
      return;
    }
    // 보여 줄 서류 안내가 없으면 서류 화면을 건너뛴다. 상태는 순서대로 PREPARED 를 거친다
    if (item.state === "CHECKED" && step !== "check" && !hasDocs()) {
      const moved = await journeys.move(id, "PREPARED");
      if (mine !== seq) return;
      if (!moved.ok) {
        show("신청 순서를 열지 못했어요", coach.title, 3, [errorBox(moved.message), button("다시 시도", function () { journey(id, step); })]);
        return;
      }
      item = moved.item;
    }
    if (step === "back") step = "apply";   // 전에 있던 '신청을 마쳤나요?' 화면의 주소
    const current = STATES[item.state][0];
    // 아직 오지 않은 화면은 열지 않는다
    const allowed = step && VIEWS[step] && ORDER.indexOf(step) <= ORDER.indexOf(current) && (step !== "docs" || hasDocs());
    const name = item.state !== "STOPPED" && allowed ? step : current;
    const screen = VIEWS[name](item);
    show(screen.title, screen.lead || coach.title, STEP_NO[name], [
      !screen.only && item.localOnly && h("p", { class: "msg" }, "이 정책의 진행 상황은 서버에 저장하지 않고 이 브라우저에만 둡니다. 로그아웃하면 지워집니다."),
      screen.body,
      foot(id, screen.parts.filter(Boolean), !screen.only && [
        item.state !== "STOPPED" && journeys.NEXT[item.state].indexOf("STOPPED") >= 0 && act("이 신청 그만두기", function () { return move("STOPPED"); }, "link quiet"),
        " ", removeButton(id)])
    ]);
  }

  // 화면 맨 아래: AI 정리 표시 · 신고 · 원문 링크를 화면마다 한 번만. parts = 이 화면에 보인 칸 [[이름, AI 정리인가]]
  function foot(id, parts, extra) {
    return h("div", { class: "stack" },
      parts.some(function (p) { return p[1]; }) && h("p", { class: "sub" }, P.grade("ai"), " 원문과 다르면 원문이 맞아요."),
      parts.length > 0 && P.report("정책 " + id, null, parts.map(function (p) { return p[0]; })),
      extra && h("div", null, extra),
      h("p", { class: "sub" }, "출처: " + coach.sourceLabel + ", 정부 기관 아님. ",
        h("a", { href: "/p/" + id, target: "_blank", rel: "noopener" }, "정책 원문 전체")));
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
    }, "link quiet");
  }

  async function move(to) {
    const result = await journeys.move(coach.policyId, to);
    if (result.ok) go("p=" + coach.policyId);
    return result;
  }

  function next(label, step) {
    return button(label, function () { go("p=" + coach.policyId + "&step=" + step); }, "link");
  }

  function hasDocs() {
    return coach.documents.length > 0 || !!coach.original.documents;
  }

  // 순서가 있는 안내: 번호 하나에 행동 하나
  function numbered(items) {
    return h("ol", { class: "card steps" }, items.filter(Boolean).map(function (item) { return h("li", null, h("div", null, item)); }));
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
  const ANSWERS = [["yes", "네"], ["no", "아니요"], ["unknown", "모르겠어요"]];
  const BULLET = /^[\sㅇ○◦□·∙•*-]+/;
  const LAST_ANSWERS = [["none", "없어요"], ["some", "있어요"], ["unknown", "모르겠어요"]];

  // 넣은 조건 { age, sido, job }. 모르면 null
  function me() {
    const pick = new URLSearchParams(recall(PICK_KEY) || "");
    const old = profile || {};
    return { age: Number(pick.get("age")) || old.age || null, sido: pick.get("sido") || old.sido || null, job: pick.get("job") || old.job || null };
  }

  function nameOf(list, code) {
    const found = list.find(function (o) { return o.code === code; });
    return found ? found.name : null;
  }

  function check(result) {
    return async function () {
      const r = await journeys.check(coach.policyId, result);
      if (r.ok) go("p=" + coach.policyId);
      return r;
    };
  }

  // 넣은 조건과 맞춰 보지 못했거나 어긋난 정책의 조건. 어긋난 나이 · 지역은 stops() 가 먼저 막는다
  function unsure() {
    const mine = me(), out = [];
    const min = coach.minAge, max = coach.maxAge;
    const names = function (codes, list) { return codes.map(function (c) { return nameOf(list, c); }).filter(Boolean).join(", "); };
    if (coach.ageText && (min || max) && (!mine.age || (min && max && min > max))) out.push({ sentence: "나이: " + coach.ageText });
    if (!mine.sido && coach.sidoCodes.length > 0 && coach.sidoCodes.length < sidoList.length) out.push({ sentence: "지역: " + names(coach.sidoCodes, sidoList) });
    if (coach.jobCodes.length > 0 && coach.jobCodes.indexOf(mine.job) < 0) {
      out.push({ sentence: "취업 상태: " + names(coach.jobCodes, jobList), topic: coach.jobCodes.length === 1 ? window.ChajagaCheck.TOPICS[coach.jobCodes[0]] : null });
    }
    return out;
  }

  // 질문이 없는 정책: 원문의 조건을 문장마다 줄을 나눠 보인다
  function conditions() {
    const o = coach.original;
    const parts = [["추가 자격", o.qualification], ["소득", coach.incomeText], ["넣은 조건과 비교하지 못했어요", unsure().map(function (u) { return u.sentence; }).join("\n")],
      ["그 밖의 안내", o.etc], ["신청 기간", coach.applyPeriodText && coach.applyPeriodText.replace(/\b(20\d\d)(\d\d)(\d\d)\b/g, "$1.$2.$3")]]
      .filter(function (p) { return p[1]; }).map(function (p) { return [h("h4", null, p[0]), P.lines(p[1])]; });
    return h("section", { class: "card" }, h("div", { class: "head" }, h("h3", null, "자격 조건"), P.grade("original")),
      !o.qualification && h("p", null, "원문에 추가 자격이 적혀 있지 않아요. 신청처 공고문에서 한 번 더 확인하세요."), parts);
  }

  // 받을 수 있는 혜택: 금액 · 기간. 금액이 없으면 한 줄 요약, 요약도 없으면 원문
  function benefit() {
    const c = coach.card;
    if (!c || !(c.amount || c.summary)) return P.original("지원 내용", coach.original.support);
    return h("section", { class: "card hero" }, c.amount ? h("p", { class: "money" }, c.amount) : h("p", null, c.summary),
      c.period && h("p", { class: "sub" }, "받는 기간: " + c.period));
  }

  function benefitPart() {
    return coach.card && (coach.card.amount || coach.card.summary) ? ["혜택", true] : coach.original.support && ["지원 내용", false];
  }

  function incomeTable(text) {
    const m = coach.medianIncome, rates = m ? window.ChajagaCheck.percents(text) : [];
    if (rates.length === 0) return null;
    return h("div", { class: "income" }, h("table", null,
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

  // 질문 → 묻지 못한 조건 → 결과. 한 번에 하나만 보인다
  function askScreen() {
    const rules = window.ChajagaCheck, set = coach.questions, key = ANSWER_KEY + coach.policyId, mine = me();
    let answers = {};
    try { answers = JSON.parse(recall(key) || "{}"); } catch (e) { /* 깨진 값은 버린다 */ }
    const s = rules.run(set, mine, answers, unsure());
    const answer = function (name, value) {
      if (value) answers[name] = value;
      else delete answers[name];
      remember(key, JSON.stringify(answers));
      Promise.resolve(route()).then(function () {
        window.scrollTo(0, 0);
        const target = view.querySelector(".ask h2, .result h2");
        if (target) target.focus({ preventScroll: true });
      });
    };
    const choose = function (name, list) {
      return h("div", { class: "three" }, list.map(function (a) { return button(a[1], function () { answer(name, a[0]); }, "btn line"); }));
    };
    const answeredLast = s.last && s.last.answer;
    const back = (answeredLast || s.asked.length > 0) && button("이전 질문", function () {
      answer(answeredLast ? s.last.key : rules.key(s.asked[s.asked.length - 1]), null);
    }, "link");

    const q = s.next;
    if (q) {
      return { title: coach.title, lead: "신청 자격이 되는지 확인해요", only: true, parts: [["질문: " + q.question, true]], body: h("section", { class: "card ask" },
        h("p", { class: "sub" }, "질문 " + (s.asked.length + 1)),
        h("h2", { tabindex: "-1" }, q.question),
        !mine.age && (q.minAge || q.maxAge) && h("p", { class: "sub" }, "만 " + (q.minAge || "") + " ~ " + (q.maxAge || "") + "세에게만 해당하는 질문이에요."),
        q.choices.length > 0 && h("ul", { class: "choices" }, q.choices.map(function (c) { return h("li", null, P.bold(c.replace(BULLET, ""))); })),
        incomeTable(q.question + "\n" + q.evidence),
        choose(rules.key(q), ANSWERS),
        s.asked.length === 0 && h("p", { class: "sub" }, "답은 이 브라우저에만 두고 서버로 보내지 않아요."),
        back) };
    }
    if (!s.result) {
      const except = s.last.sentences.some(function (t) { return /제외|불가|제한|금지|중단|안 ?[됨돼되]/.test(t); });
      return { title: coach.title, lead: "신청 자격이 되는지 확인해요", only: true, parts: [["묻지 못한 조건", false]], body: h("section", { class: "card ask" },
        h("p", { class: "sub" }, "마지막 질문"),
        h("h2", { tabindex: "-1" }, "이 중 해당하지 않는 조건이 있나요?"),
        P.lines(s.last.sentences.join("\n")),
        except && h("p", { class: "sub" }, "'제외'나 '불가'처럼 받을 수 없는 경우에 내가 들어가면 '있어요'를 고르세요."),
        choose(s.last.key, LAST_ANSWERS),
        back) };
    }

    const types = s.types.length > 0 && h("p", { class: "types" }, "해당하는 유형: " + s.types.join(", "));
    const verdict = function (title, children) {
      return h("section", { class: "result " + s.result.toLowerCase(), role: "status" }, h("h2", { tabindex: "-1" }, title), children);
    };
    if (s.result === "OK") {
      return { title: coach.title, lead: "자격 확인 결과예요", parts: [["판정", false], benefitPart()], body: [
        verdict("신청할 수 있어 보여요", types), benefit(), h("div", null, act("신청하러 가기", check("CLEAR"))), back] };
    }
    const why = rules.explain(s, answers);
    if (s.result === "HARD") {
      return { title: coach.title, lead: "자격 확인 결과예요", parts: [["판정", false], ["조건", false]], body: [
        verdict("지금은 신청하기 어려워요", reasons("이 조건 때문이에요", why.items)),
        h("div", null, otherPolicy()), h("div", null, anyway()), back] };
    }
    const n = why.items.length;
    const title = why.risky ? "신청이 안 될 수도 있어요" : n > 1 ? n + "가지만 더 확인하면 돼요" : "하나만 더 확인하면 돼요";
    const call = rules.phone((coach.ai.contact || []).map(function (c) { return c.value; }));
    return { title: coach.title, lead: "자격 확인 결과예요", parts: [["판정", false], ["조건", false], call && ["전화번호", true]], body: [
      verdict(title, n > 0 ? reasons("이 조건을 확인해 보세요", why.items) : h("p", null, "원문만으로는 내 나이에 맞는 조건을 알 수 없어요.")),
      askWhere(call), h("div", null, otherPolicy("link"), " ", anyway()), back] };
  }

  // 걸린 조건을 원문 그대로. 첫 줄은 크게, 덧붙은 줄은 작게
  function reasons(title, items) {
    return items.length > 0 && [h("p", { class: "sub" }, h("strong", null, title)), h("ul", { class: "lines" }, items.map(function (rows) {
      return h("li", null, P.bold(rows[0].replace(BULLET, "")), rows.slice(1).map(function (r) { return h("p", { class: "sub" }, r.replace(BULLET, "")); }));
    }))];
  }

  // 할 일: 전화번호가 있으면 전화, 없으면 공고문
  function askWhere(call) {
    const org = (call && call.name) || coach.org;
    return h("div", { class: "stack" }, h("p", null, org && [h("strong", null, org), call && " "], call && call.number),
      call ? h("a", { class: "btn", href: "tel:" + call.number.replace(/\D/g, "") }, "전화로 물어보기")
        : h("a", { class: "btn", href: "/p/" + coach.policyId, target: "_blank", rel: "noopener" }, "공고문 보기"));
  }

  function anyway() {
    return act("그래도 신청하러 가기", check("WARNED"), "link quiet");
  }

  const VIEWS = {
    check: function (item) {
      const stop = stops()[0];
      const stopBox = stop && h("div", { class: "box stop" }, h("strong", null, "지금은 신청하기 어려워요"), h("p", { class: "sub" }, h("strong", null, "이 조건 때문이에요")), h("p", null, stop));
      if (item.state !== "SELECTED") {
        const going = STEP_NO[STATES[item.state][0]] < STEP_NO.result;
        return { title: coach.title, lead: "자격 확인 결과예요", parts: [benefitPart()], body: [
          stopBox || h("p", { class: "box" }, item.eligibility === "WARNED" ? "걸리는 조건이 있다고 표시했어요. 신청처에 먼저 물어보는 게 좋아요." : "걸리는 조건이 없다고 확인했어요."),
          !stop && item.eligibility !== "WARNED" && benefit(),
          h("div", null, button(going ? "신청하러 가기" : "이어서 하기", function () { go("p=" + coach.policyId); }))] };
      }
      if (stop) {
        return { title: coach.title, lead: "자격 확인 결과예요", parts: [["판정", false]], body: [stopBox,
          h("div", null, otherPolicy()), h("div", null, anyway())] };
      }
      if (coach.questions && window.ChajagaCheck.any(coach.questions, me().age)) return askScreen();
      return { title: coach.title, lead: "원문의 조건을 보고 직접 확인해요",
        parts: [benefitPart(), ["자격 조건", false], aiPart("exclusion", "받을 수 없는 경우"), aiPart("check_question", "확인 질문"), aiPart("conflict_hint", "함께 받을 수 없는 것")],
        body: [benefit(), P.ai("이런 경우 받을 수 없어요", coach.ai.exclusion), P.ai("스스로 확인해 보세요", coach.ai.check_question),
          P.ai("함께 받을 수 없는 것", coach.ai.conflict_hint), conditions(),
          h("p", null, "걸리는 조건이 없으면 신청하러 가세요."),
          h("div", null, act("신청하러 가기", check("CLEAR")), act("걸리는 게 있지만 신청하러 가기", check("WARNED"), "link quiet"))] };
    },

    docs: function (item) {
      const listed = coach.documents.length > 0;
      return { title: "이런 서류가 필요해요", parts: [["제출 서류", listed], aiPart("attach_caution", "첨부할 때 주의")], body: [
        listed ? numbered(coach.documents.map(documentRow)) : P.original("제출 서류", coach.original.documents),
        P.ai("첨부할 때 주의", coach.ai.attach_caution),
        h("div", null, item.state === "CHECKED" ? act("다음", function () { return move("PREPARED"); })
          : button("다음", function () { go("p=" + coach.policyId + "&step=apply"); }))
      ] };
    },

    apply: function (item) {
      const route = coach.route, site = route.site, method = coach.original.method, rules = window.ChajagaApply;
      const applying = item.state === "PREPARED" || item.state === "MOVED", canMove = item.state === "PREPARED";
      const finish = finishing();
      const name = [h("h3", null, "이름 복사"), P.copy(coach.title), coach.org && h("p", { class: "sub" }, "담당: " + coach.org)];
      const path = rules.menuPath(method);   // 정책 원문의 메뉴가 사이트 공통 예시보다 먼저다
      const menu = path || (site && site.searchHint);
      const contact = (coach.ai.contact || []).map(function (c) { return c.value; }).join(", ");
      // 원문은 번호 목록이 대신하지 못할 때만: 열 사이트가 없거나, 메뉴도 신청 방식 정리도 없을 때
      const showMethod = method && (!route.url || (!path && !coach.ai.apply_mode));
      const visit = !showMethod && rules.visitLine(method);
      const mode = !visit && route.modes.indexOf("OFFLINE") >= 0 && coach.ai.apply_mode;
      return { title: route.done === "이용함" ? "이용하러 가세요" : "신청하러 가세요",
        parts: [["신청 링크", false], site && ["로그인 · 메뉴 안내", false], method && ["신청 방법", false], mode && ["신청 방식", true],
          aiPart("form_tip", "입력칸 설명"), aiPart("pre_submit", "내기 전에 확인"), contact && ["문의할 곳", true]], body: [
        !route.url ? h("section", { class: "card" }, name) : numbered([name,
          [h("h3", null, "사이트 열기"),
            route.kind === "GUIDE" && h("p", null, "신청 화면이 아니라 기관 안내로 연결돼요. 복사한 이름으로 찾아보세요."),
            h("a", { class: "btn", href: route.url, target: "_blank", rel: "noopener noreferrer nofollow", onclick: canMove ? finish.opened : null }, route.buttonLabel)],
          site && site.loginHint && [h("h3", null, "로그인"), h("p", null, site.loginHint)],
          menu && [h("h3", null, "메뉴 찾기"), path && h("p", { class: "sub" }, "정책 원문에 적힌 메뉴예요."), h("p", null, menu)]]),
        route.url && applying && finish.box,
        route.url && site && (site.loginHint || site.searchHint) && h("p", { class: "sub" }, P.grade("person"), " " + site.name + " 안내예요. " + (site.commonCautions || "")),
        route.noRoute && h("p", { class: "box" }, route.modes.indexOf("NONE") >= 0 ? NOT_MINE : "신청 방법이 원문에 없어요. 담당 기관에 사업명으로 문의하세요."),
        showMethod && P.original("신청 방법", method),
        visit && h("p", { class: "box" }, "방문 · 우편: " + (visit.length <= 90 ? visit : "신청할 수 있어요. 자세한 방법은 아래 '정책 원문 전체'에서 확인하세요.")),
        mode && h("p", { class: "box" }, "신청 방식: " + mode[0].value),
        !route.url && applying && finish.box,
        P.ai("입력칸 설명", coach.ai.form_tip),
        P.ai("내기 전에 확인", coach.ai.pre_submit),
        contact && h("p", null, h("strong", null, "문의할 곳: "), contact),
        !hasDocs() && h("p", { class: "sub" }, "원문에 서류 안내가 없어요. 신청처에서 확인하세요."),
        hasDocs() && h("div", null, next("필요한 서류 다시 보기", "docs"))
      ] };
    },

    result: function (item) {
      const title = { SUBMITTED: coach.route.done === "이용함" ? "이용을 기록했어요" : "제출했어요. 이제 결과를 기다리세요",
        APPROVED: "축하해요, 선정됐어요", REJECTED: "이번에는 선정되지 않았어요" }[item.state] || "결과";
      return { title: title, parts: [aiPart("result_announce", "결과 발표"), aiPart("contact", "문의할 곳")], body: [
        P.ai("결과 발표", coach.ai.result_announce),
        P.ai("문의할 곳", coach.ai.contact),
        !coach.ai.result_announce && item.state === "SUBMITTED" && h("p", { class: "box" }, "원문에서 발표 날짜를 찾지 못했어요. 신청처의 '나의 신청 내역'이나 문자를 확인하세요."),
        item.state === "SUBMITTED" && h("section", { class: "card" }, h("h3", null, "결과가 나왔나요?"),
          act("선정됐어요", function () { return move("APPROVED"); }), act("선정되지 않았어요", function () { return move("REJECTED"); }, "btn line"),
          act("아직 제출 전이에요", function () { return move("MOVED"); }, "link quiet")),
        item.state !== "SUBMITTED" && button(item.state === "REJECTED" ? "다음 정책 보기" : "다른 정책도 보기", function () { go(recall(PICK_KEY) || ""); })
      ] };
    },

    stopped: function () {
      return { title: "그만둔 신청이에요", parts: [], body: [
        act("처음부터 다시 하기", function () { return move("SELECTED"); }),
        otherPolicy("btn line")
      ] };
    }
  };

  // 신청 순서 아래의 [신청을 마쳤어요]와 [신청하다 막혔어요]. 이 버튼을 눌러야만 SUBMITTED 로 넘어간다
  function finishing() {
    const id = coach.policyId;
    let saving = null;   // 사이트를 열 때 뒤에서 하는 MOVED 저장
    const done = act(coach.route.done === "이용함" ? "이용했어요" : "신청을 마쳤어요", async function () {
      if (saving) await saving;
      const now = journeys.get(id);
      for (const to of now ? window.ChajagaApply.toSubmitted(now.state) : []) {
        const result = await journeys.move(id, to);
        if (!result.ok) return result;
      }
      go("p=" + id);
      return null;
    }, coach.route.url ? "btn line" : "btn");
    // 화면을 다시 그리지 않는다 → 돌아왔을 때 보던 자리가 그대로다. 저장하지 못했으면 done 이 다시 저장한다
    const opened = function () {
      const now = journeys.get(id);
      if (saving || !now || now.state !== "PREPARED") return;
      saving = journeys.move(id, "MOVED").then(function () { saving = null; });
    };
    const help = h("div");
    const blocked = h("details", null, h("summary", null, "신청하다 막혔어요"), h("section", { class: "card" },
      h("fieldset", null, h("legend", null, "어디서 막혔나요?"), h("div", { class: "chips" }, BLOCKS.map(function (b) {
        return h("label", { class: "chip" }, h("input", { type: "radio", name: "block", value: b[0], onchange: function () {
          journeys.block(id, b[0]);
          help.replaceChildren(h("p", { role: "status" }, blockHelp(b[0])));
        } }), h("span", null, b[1]));
      }))), help));
    return { opened: opened, box: h("div", { class: "stack" }, h("div", null, done), blocked) };
  }

  function blockHelp(reason) {
    return {
      PAGE_NOT_FOUND: "사업명을 복사해 사이트 검색창에 넣어 보세요. 없으면 담당 기관에 전화로 물어보는 게 가장 빨라요.",
      LOGIN: "간편인증이 안 되면 다른 인증 방법을 고르거나 컴퓨터에서 다시 해 보세요.",
      DOCUMENT: "부족한 서류 이름을 적어 두고 신청 순서의 '필요한 서류 다시 보기'에서 확인하세요.",
      FORM: "모르는 칸은 비워 둔 채 임시 저장하고, 담당 기관에 물어보세요.",
      CLOSED: "공고문에서 다음 모집 시기를 확인하세요. 이 신청은 그만두고 다른 정책을 볼 수 있어요.",
      NOT_ELIGIBLE: "안내받은 이유를 확인하세요. 이 신청은 그만두고 다른 정책을 볼 수 있어요.",
      OTHER: "담당 기관에 사업명을 말하고 물어보세요."
    }[reason];
  }

  function documentRow(d) {
    const from = window.ChajagaApply.docSource(d);
    return [h("h3", null, d.name, d.options && " (" + d.options + ")"),
      d.condition && h("p", null, "내는 경우: " + d.condition),
      from.link && h("p", null, h("a", { href: d.issueUrl, target: "_blank", rel: "noopener noreferrer" }, from.link)),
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
    } else if (q.has("my")) {
      seq++;
      progress();
    } else if (q.has("age") || q.has("sido")) {
      const query = readQuery();
      if (query && query.has("ask")) {
        if (sentence) shown = findBySentence(query);
        else {
          seq++;
          remember(DRAFT_KEY, new URLSearchParams(Array.from(query).filter(function (e) { return e[0] !== "ask" && e[0] !== "tab"; })).toString());
          condition("need", "새로고침하면 적은 문장은 지워집니다(저장하지 않아요). 다시 적어 주세요.");
        }
      } else if (query) shown = recommend(query);
      else { seq++; home("주소에 담긴 조건을 읽을 수 없습니다. 나이와 사는 곳을 다시 골라 주세요."); }
    } else {
      seq++;
      if (q.has("q")) condition(q.get("q"));
      else home();
    }
    return shown;
  }

  // ---- 로그인 -----------------------------------------------------------------
  // 로그인하러 가기 전의 주소(# 뒤)를 이 탭에 적어 두었다가 돌아오면 되살린다

  loginButton.addEventListener("click", function () {
    remember("chajaga.loginReturnHash", location.hash);
    location.assign("/oauth2/authorization/kakao");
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
    go("");
  });

  // 공용 컴퓨터에서 다음 사람이 보지 않게 이 브라우저의 사본을 지운다
  function forget() {
    journeys.clear();
    if (window.ChajagaFavorites) window.ChajagaFavorites.disconnect(true);
    try {
      Object.keys(sessionStorage).filter(function (k) { return k === PICK_KEY || k === DRAFT_KEY || k.indexOf(ANSWER_KEY) === 0; })
        .forEach(function (k) { sessionStorage.removeItem(k); });
    } catch (e) { /* 무시 */ }
  }

  withdrawButton.addEventListener("click", async function () {
    if (!window.confirm("회원 탈퇴를 할까요?\n\n서버에 저장된 즐겨찾기 · 신청 여정 · 저장한 조건과 회원 정보(카카오 회원번호)를 바로 지우고, "
      + "카카오 계정과의 연결도 끊습니다. 되돌릴 수 없습니다.")) return;
    withdrawButton.disabled = true;
    const headers = {};
    headers[session.csrfHeader] = session.csrfToken;
    const response = await fetch("/api/v1/me", { method: "DELETE", headers: headers }).catch(function () { return null; });
    const done = response !== null && response.status === 204;
    if (done) forget();
    await login();
    withdrawButton.disabled = false;
    if (done) {
      history.replaceState(null, "", "/");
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
    session = me.loggedIn ? { csrfHeader: me.csrfHeader, csrfToken: me.csrfToken } : null;
    profile = null;
    loginButton.hidden = !me.loginAvailable || me.loggedIn;
    logoutButton.hidden = !me.loggedIn;
    withdrawButton.hidden = !me.loggedIn;
    const savedReturnHash = recall("chajaga.loginReturnHash");
    const cameFromLogin = savedReturnHash !== null;
    try { sessionStorage.removeItem("chajaga.loginReturnHash"); } catch (e) { /* 무시 */ }
    const savedHash = cameFromLogin ? savedReturnHash : "";
    loginFailed = !session && (cameFromLogin || new URLSearchParams(location.search).get("login") === "error");
    if (location.search || savedHash) history.replaceState(null, "", "/" + (savedHash || location.hash));
    if (!session) return;
    await Promise.all([
      journeys.connect(session),
      getJson("/api/v1/me/profile").then(function (p) { profile = p; }, function () {}),
      cameFromLogin && window.ChajagaFavorites && window.ChajagaFavorites.available()
        ? window.ChajagaFavorites.connect({ csrfHeader: session.csrfHeader, csrfToken: session.csrfToken, merge: true }) : null
    ]);
  }

  journeys.onChange(drawTabs);

  async function init() {
    await Promise.all([
      getJson("/api/v1/regions/sido").then(function (list) { sidoList = list; }),
      getJson("/api/v1/job-statuses").then(function (list) { jobList = list; }),
      login()
    ]).then(async function () {
      await route();
      if (loginFailed) view.prepend(errorBox("카카오 로그인이 취소되었거나 실패했습니다. 다시 시도해 주세요."));
    }, function (e) {
      show("화면을 열지 못했어요", null, 0, [errorBox(e.message), button("다시 시도", function () { location.reload(); })]);
    });
    window.addEventListener("hashchange", async function () { await route(); arrive(); });
  }

  init();
})();
