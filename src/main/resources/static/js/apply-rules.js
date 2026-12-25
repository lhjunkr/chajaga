// 신청 순서 화면이 원문에서 뽑아 쓰는 글. 화면(DOM) · 서버와 상관없는 계산만 둔다. 배경: docs/decisions.md D-060 · D-063 · D-067 · D-076
//
//   ChajagaApply.menuPath(method)  원문에 적힌 메뉴 경로 "복지로 로그인 > 서비스 신청 > …". 확실하지 않으면 null
//   ChajagaApply.docSource(doc)    서류를 어디서 받는가 → { link: 링크 글 | null, line: 한 줄 | null }
//   ChajagaApply.siteName(site)    화면에 부를 사이트 이름. 묶음 이름이면 null
//   ChajagaApply.object(name)      이름 뒤에 을 · 를을 붙인다
//   ChajagaApply.toSubmitted(state) '신청을 마쳤어요'를 눌렀을 때 차례로 옮길 상태. 옮길 수 없으면 []
//   ChajagaApply.readable(text)    원문에 섞인 \r · &bull; 같은 기호만 고친 글
//   ChajagaApply.split(method)     → { steps: [{ text, lines: 딸린 줄 | null }], after: 신청한 뒤 기관이 하는 일 | null, notes: 끝에 붙은 ※ 줄 | null }. 안전하게 나눌 수 없으면 null
//   ChajagaApply.guide(method, route, visit) → { kind: "steps" · "whole"(원문 통째) · "none"(원문 없음), items, after, notes }
//     items 신청 순서. 번호 하나에 행동 하나 { type, text, lines, hint: 로그인 방법, copy: 이름 복사를 붙이는가(한 화면에 한 번) }
//       type copy 이름 복사(링크가 있고 방문 · 우편 전용이 아니면 언제나 1번) · open 사이트 열기 · login · menu 원문의 메뉴 · search 사이트 공통 메뉴 안내 · method 원문의 한 단계 · whole 원문 전체 · unknown 방법을 모름
//     visit 방문 · 우편으로만 신청하는가 → 사이트 안내를 붙이지 않는다
//
// 원문의 화살표는 메뉴보다 "신청 → 심사 → 지급" 같은 절차에 더 자주 쓰인다. 잘못 고르면 없는 메뉴를 찾게 하므로 애매하면 버린다.
(function (global) {
  "use strict";

  const MARK = /\s*(?:->|→|▶|＞|>|〉|»)\s*/;
  const SITE = /홈페이지|누리집|포털|사이트|플랫폼|정보망|24|복지로|앱|\.(?:kr|com|net)/;
  // 메뉴가 아니라 신청하는 사람 · 기관이 하는 일. 사이트 이름으로 시작하지 않는 줄은 더 넓게 의심한다
  const STEP = /심사|선정|선발|(?<!복)지급|통보|발표|승인|협약|제출|작성|업로드|첨부|평가|결정/;
  const MAYBE_STEP = /모집|공고|수립|확정|면접|추진|조사|정산|발급|납부|인증|상담|방문/;
  const NOT_HEAD = /신청(?!예약)|등록|발급|검토|상실|오픈콜|설치|문의/;
  const FORM = /양식|서식|다운로드|내려받/;
  const BULLET = /^[\s\-–·•∙*※○ㅇ❍□■◦▪☞①-⑳➀-➓]+|^\s*(?:\d{1,2}[.)]|[가-하][.)])\s*/;
  const LONG = 35;

  function tidy(text) {
    return text.replace(/\\/g, "").replace(/\((?:https?:|www\.)?[^()\s]*\.[^()\s]*\)/g, "").replace(/https?:\/\/\S+/g, "").replace(/\s+/g, " ").trim();
  }

  function head(text) {
    let t = tidy(text).split(/[:：]\s*|["“”'‘’]|,\s|\.\s/).pop();
    if (t.lastIndexOf("(") > t.lastIndexOf(")")) t = t.slice(t.lastIndexOf("(") + 1);
    t = t.replace(BULLET, "").replace(/^\([^)]*\)\s*/, "").trim();
    return t.length > LONG ? t.split(" ").slice(-3).join(" ") : t;
  }

  function tail(text) {
    let t = tidy(text).replace(/^[①-⑳➀-➓]\s*/, "").split(/["“”'‘’]|※|\*|\s(?:또는\s)?(?=[①-⑳➀-➓])|,\s|\.(?:\s|$)|\s-\s|\s\/\s/)[0];
    if (t.lastIndexOf("(") > t.lastIndexOf(")")) t = t.slice(0, t.lastIndexOf("("));
    if (t.indexOf(")") >= 0 && t.indexOf("(") < 0) t = t.slice(0, t.indexOf(")"));
    return t.replace(/에서$/, "").trim();
  }

  function chain(raw) {
    const line = raw.replace(/<([^<>]{1,30})>/g, "$1");   // <고용24> 는 화살표가 아니다
    let parts = line.split(MARK), needsSite = !/>|＞|〉|»/.test(line.replace(/->/g, ""));
    if (parts.length < 2) {   // "고용24홈페이지-취업지원-국민취업지원제도-취업지원신청"
      parts = tidy(line).split(/\s?[-–]\s?(?=[가-힣A-Z\[])/).filter(function (p, i) { return i > 0 || p.replace(BULLET, "").trim(); });
      needsSite = true;
      if (parts.length < 3) return null;
    }
    const first = head(parts[0]);
    const site = SITE.test(first);
    const step = function (t) { return STEP.test(t) || (!site && MAYBE_STEP.test(t)); };
    if (first.length < 2 || first.length > LONG || step(first) || NOT_HEAD.test(first) || (needsSite && !site)) return null;
    const out = [first];
    for (const part of parts.slice(1)) {
      const t = tail(part);
      if (!t || t.length > LONG || step(t)) break;
      out.push(t);
      if (t !== tidy(part).replace(/^[①-⑳➀-➓]\s*/, "")) break;   // 뒤에 다른 글이 붙어 있으면 거기서 메뉴가 끝난 것이다
    }
    return out.length >= 2 ? out.join(" > ") : null;
  }

  function menuPath(method) {
    const rows = (method || "").split("\n");
    for (let i = 0; i < rows.length; i++) {
      if (FORM.test(rows[i]) || (i > 0 && FORM.test(rows[i - 1]))) continue;   // 신청서를 내려받는 곳이지 신청하는 곳이 아니다
      const found = chain(rows[i]);
      if (found) return found;
    }
    return null;
  }

  // 사전의 발급처 글을 이용자가 읽을 말로. "정부24(…에서도 발급)" · "정부24 · 복지로" · "공고 첨부 서식" 같은 모양이고, "(확인 필요)"는 우리끼리 적어 둔 말이다
  function docSource(doc) {
    const text = doc.issuer || "";
    const names = text.replace(/\([^)]*\)/g, "").split(/\s+또는\s+|\s+·\s+/).map(function (n) { return n.trim(); }).filter(Boolean);
    if (doc.group === "KEEP") return { link: null, line: "내가 가지고 있는 서류예요." };
    if (doc.group === "WRITE") {
      const site = names.find(function (n) { return n === "복지로 서식"; });
      if (doc.issueUrl && site) return { link: "복지로에서 서식 받기", line: null };
      if (/공고 첨부/.test(text)) return { link: null, line: "공고문에 첨부된 서식에 적어요." };
      if (text === "본인 작성") return { link: null, line: "직접 만들어요." };
      return { link: null, line: / 서식$/.test(text) ? text.replace(/ 서식$/, "") + "의 서식에 적어요." : null };
    }
    if (names.length === 0) return { link: null, line: null };
    if (!doc.issueUrl) return { link: null, line: names.join(", ") + "에서 받아요." };
    const also = /\(([^)]*)에서도/.exec(text);
    const others = also ? also[1] : names.slice(1).join(", ");
    return { link: names[0] + "에서 발급하기", line: others ? others + "에서도 받을 수 있어요." : null };
  }

  // 화면에 부를 사이트 이름. "잡알리오(공공기관 채용정보)" → "잡알리오". 여러 사이트를 묶어 부르는 이름은 쓰지 않는다
  function siteName(site) {
    if (!site || ["local_gov", "forms", "youth_portal"].indexOf(site.code) >= 0) return null;
    return site.name.replace(/\([^)]*\)/g, "").trim() || null;
  }

  // "고용24" → "고용24를", "정부24" → "정부24를", "마이홈" → "마이홈을". 받침을 알 수 없는 영어 이름은 "을(를)"
  function object(name) {
    if (name === "K-Startup") return name + "을";
    const c = name.charCodeAt(name.length - 1);
    if (c >= 0xac00 && c <= 0xd7a3) return name + ((c - 0xac00) % 28 ? "을" : "를");
    return /\d$/.test(name) ? name + (/[013678]$/.test(name) ? "을" : "를") : name + "을(를)";
  }

  // 사이트를 열지 않고 신청한 사람도 MOVED 를 거친다. MOVED 까지만 저장됐으면 다시 눌렀을 때 남은 것만 옮긴다
  function toSubmitted(state) {
    return { PREPARED: ["MOVED", "SUBMITTED"], MOVED: ["SUBMITTED"] }[state] || [];
  }

  // ---- 신청 순서 ---------------------------------------------------------------

  const ARROW = /\s*(?:-+>|→|⇒|➔|➡|➠|▶|＞|>)\s*/;
  const CIRCLE = /[①-⑳➀-➓]/;
  const NUMBERED = /^\s*(?:\(?(\d{1,2})[.)](?!\d)|([①-⑳➀-➓]))\s*/;
  const NOTE = /^\s*[※*☞]/;
  const DEPENDENT = /^(?:\s+\S|\s*[-–·•∙*※○ㅇ☞⇒])/;   // 앞 단계에 딸린 줄: 들여 썼거나 글머리표가 있다
  const TITLE = /^[\s□■○ㅇ❍◦●▪\[<【]*(?:온라인|이용|신청|접수|참여|지원|운영)? ?(?:신청|접수)? ?(?:방법|절차|순서|경로)[\]>】]?\s*[:：]?\s*$/;
  const LABEL = /^[\s□■○ㅇ❍◦●▪\-]*(?:(?:이용|신청|접수|참여) ?(?:방법|절차|순서|경로)\s*[:：]|\((?:이용|신청|접수|참여) ?(?:방법|절차|순서|경로)\)\s*[:：]?)\s*/;
  // 순서가 아니라 항목 이름이거나("신청기간: …") 여러 방법 가운데 하나("방문신청 : …")
  const TOPIC = /^\(?(?:신청|접수|모집|지원|제출|이용|구비)? ?(?:방법|기간|자격|대상|서류|기한|장소)\)?\s*(?:[:：]|$)|(?:관계없이|무료).*가능$|인정$/;
  const CHOICE = /^(?:방문|전화|온라인|오프라인|인터넷|우편|이메일|자동|팩스) ?(?:신청|접수)\s*[:：]/;
  // 신청한 뒤 기관이 하는 일
  const OFFICE = /심사|심의|선정|선발|검토|(?<!복)지급(?! ?신청)|통보|발표|승인|결정|확정|평가|추첨|교부|정산|사후 ?관리|배정|검증|면접(?! ?(?:정장|증빙|준비|사진|수당|확인|용))|추진|수립|협약|공고$|공고\(|모집$|안내(?:$|\()|조사(?:$|\()|(?:신청자|대상자?|자격|요건|서류) ?(?:조건|요건|적합)? ?(?:여부)? ?확인(?!.*(?:제출|신청|누르기)$)|담당자가|^소속 대학에서|게시$|안내 문자$/;
  // 신청하는 사람이 하는 일. 이 낱말이 없는 단계가 섞여 있으면 나누지 않는다
  const MINE = /접속|로그인|가입|인증|신청|접수|제출|작성|선택|클릭|누르|검색|조회|확인|예약|예매|방문|등록|발급|다운로드|내려받|업로드|첨부|이동|전화|문의|응시|결제|계약|상담|수령|설치|준비|지참|입력|동의|납부|구매/;
  const OTHERS = /(?:^|\n)\s*(?:\d[.)]|[①-⑳])?\s*(?:시 ?[·‧⋅･ㆍ]? ?군|시구군) (?:신청|청년)|\[(?:대학|기업|학생|청년|기관|사업주|시군|개인|단체)[^\]]*\]|(?:대학|기업|기관|사업주|시·?군|재단)(?:이|가|에서) (?:신청|추천)|\((?:제안기관|대학|기업|재단|시·?군|교육청)\)/;

  function readable(text) {
    return (text || "").replace(/\\+r|\r/g, "").replace(/\\+t|\t/g, " ").replace(/\\+(?=["'“”])/g, "").replace(/&(?:bull|middot);/g, "·").replace(/&(?:apos|#39);/g, "'").replace(/&quot;/g, "\"")
      .replace(/&nbsp;|[\u200b\ufeff]/g, " ").replace(/&amp;/g, "&").split("\n").map(function (r) { return r.trimEnd(); }).join("\n").replace(/\n{3,}/g, "\n\n").replace(/^\n+|\n+$/g, "");
  }

  function balanced(text) {
    let depth = 0;
    for (const c of text) {
      if ("([{「“".indexOf(c) >= 0) depth++;
      else if (")]}」”".indexOf(c) >= 0 && --depth < 0) return false;
    }
    return depth === 0 && (text.match(/"/g) || []).length % 2 === 0;
  }

  function numberOf(mark) {
    if (mark[1]) return Number(mark[1]);
    const c = mark[2].charCodeAt(0);
    return c >= 0x2780 ? c - 0x277f : c - 0x245f;
  }

  // 1. 2. 3. · ①②③. 1부터 하나씩 커지고, 그 앞에 다른 글이 없어야 한다
  function byNumber(rows) {
    const out = [];
    for (const row of rows) {
      const mark = NUMBERED.exec(row);
      if (mark) {
        if (numberOf(mark) !== out.length + 1) return null;
        out.push({ text: row.slice(mark[0].length).trim(), lines: [] });
      } else if (out.length > 0 && DEPENDENT.test(row)) out[out.length - 1].lines.push(row);
      else return null;
    }
    return { all: out, notes: [] };
  }

  // A → B → C 한 줄. 다른 줄은 끝에 붙은 ※ 뿐이어야 한다
  function byArrow(rows) {
    const notes = [];
    while (rows.length > 1 && NOTE.test(rows[rows.length - 1])) notes.unshift(rows.pop());
    const joined = rows.reduce(function (a, r) {
      const last = a[a.length - 1];
      if (last !== undefined && (new RegExp(ARROW.source + "$").test(last) || new RegExp("^" + ARROW.source).test(r))) a[a.length - 1] = last + " " + r.trim();
      else a.push(r);
      return a;
    }, []);
    if (joined.length !== 1 || /</.test(joined[0])) return null;   // "<온라인>"의 꺾쇠는 화살표가 아니다
    const parts = joined[0].replace(LABEL, "").replace(/^[\s□■○ㅇ❍◦●▪·\-]+/, "").split(new RegExp(ARROW.source));
    return { all: parts.map(function (p) { return { text: p.trim(), lines: [] }; }), notes: notes };
  }

  function split(method) {
    const rows = readable(method).split("\n").filter(function (r) { return r.trim(); });
    if (rows.length > 1 && TITLE.test(rows[0])) rows.shift();
    if (rows.length === 0) return null;
    // 동그라미 번호는 줄 가운데에 있어도 번호다. "1."은 날짜일 수 있어 줄 앞에서만 읽는다
    const lines = rows.flatMap(function (r) { return CIRCLE.test(r.trim()[0]) ? r.split(/\s*(?:->|→|⇒|▶)?\s*(?=[①-⑳➀-➓])/).filter(function (p) { return p.trim(); }) : [r]; });
    const found = NUMBERED.test(lines[0]) ? byNumber(lines) : byArrow(rows.slice());
    if (!found || found.all.length < 2) return null;
    const all = found.all;
    if (all.some(function (s) { return s.text.length < 2 || !balanced(s.text); }) || OTHERS.test(rows.join("\n"))) return null;
    if (all.some(function (s) { return TOPIC.test(s.text); }) || all.filter(function (s) { return CHOICE.test(s.text); }).length > 1) return null;
    let end = all.findIndex(function (s, i) {
      return OFFICE.test(s.text) || (i > 0 && /^(?:서류 ?)?접수(?:$|\()/.test(s.text) && /신청|제출/.test(all[i - 1].text));
    });
    if (end < 0) end = all.length;
    const mine = all.slice(0, end), rest = all.slice(end);
    const clear = mine.length > 0 && mine.every(function (s) {
      const label = /^([^:：(]{1,20})\s?[:：]/.exec(s.text);   // "안성시 : …"처럼 누가 하는지를 적은 글
      return MINE.test(label ? label[1] : s.text);
    });
    if (!clear) return null;
    return {
      steps: mine.map(function (s) { return { text: s.text, lines: s.lines.join("\n") || null }; }),
      after: rest.map(function (s) { return [s.text].concat(s.lines).join("\n"); }).join("\n") || null,
      notes: found.notes.join("\n") || null
    };
  }

  // 메뉴가 적힌 줄이 메뉴뿐인가. 그렇다면 그 줄을 뺀 나머지 글을, 뺐을 때 뜻이 달라질 수 있으면 null 을 준다(원문만 보인다)
  function withoutMenu(text, path) {
    const bare = function (t) { return tidy(t).replace(/\([^()]*\)/g, "").replace(/[^가-힣A-Za-z0-9]/g, ""); };
    const rows = text.split("\n"), want = bare(path);
    const at = rows.findIndex(function (r) { return chain(r) === path && [r, r.replace(/^[^:：]{1,25}[:：]/, "")].some(function (t) { return bare(t) === want; }); });
    if (at < 0) return null;
    const rest = rows.filter(function (r, i) { return i !== at && r.trim(); });
    // 스스로 '온라인'이라고 밝힌 줄만 다른 글에서 떼어 낸다. 바로 아래에 ※ 가 있으면 그 줄에 딸린 말이다
    const alone = /온라인|인터넷/.test(rows[at].split(/[:：)]/)[0]) && !NOTE.test(rows[at + 1] || "");
    return alone || rest.every(function (r) { return NOTE.test(r); }) ? rest.join("\n") : null;
  }

  function guide(method, route, visit) {
    const text = readable(method), site = route.site, path = menuPath(text), left = path ? withoutMenu(text, path) : null;
    let found = split(text);
    // "복지로 로그인 > 서비스 신청 > …"은 행동이 아니라 메뉴 이름이다
    if (found && left === "" && !found.steps.some(function (s) { return /접속|검색|클릭|선택|작성|제출|응시/.test(s.text); })) found = null;
    const nothing = route.modes.length === 1 && route.modes[0] === "NONE";   // 이용자가 신청하는 정책이 아니다
    const online = !visit && !nothing;
    const hint = online && site && /로그인/.test(site.loginHint || "") && !/로그인 없이/.test(site.loginHint) ? site.loginHint : null;
    const copy = route.url && !visit ? [{ type: "copy", copy: true }] : [];
    const open = online && route.url ? { type: "open" } : null;
    const login = open && hint ? { type: "login", text: hint } : null;
    const search = open && site && site.searchHint ? { type: "search", text: site.searchHint } : null;
    const out = { kind: found ? "steps" : text ? "whole" : "none", items: [], after: null, notes: null };

    if (found) {
      const steps = found.steps.map(function (s) { return { type: "method", text: s.text, lines: s.lines }; });
      const name = siteName(site);
      const first = steps[0].text;
      let ours = [open, login, !steps.some(function (s) { return /메뉴|검색|선택|클릭|조회|접속|→|>/.test(s.text); }) && search];
      if (open && name && !steps[0].lines && first.replace(/\([^)]*\)|\s|홈페이지|누리집|사이트|에?접속/g, "") === name.replace(/\s/g, "") && steps.length > 1) steps.shift();   // "고용24 접속"
      else if (steps.some(function (s) { return /접속/.test(s.text); })) ours[0] = null;
      const own = steps.find(function (s) { return /로그인/.test(s.text); });
      if (own || !ours[0] && login) {   // 로그인 방법은 원문의 로그인 · 접속 단계에 붙인다
        if (login) (own || steps.find(function (s) { return /접속/.test(s.text); })).hint = hint;
        ours[1] = null;
      }
      ours = ours.filter(Boolean);
      let at = steps.findIndex(function (s) { return /접속|로그인|가입|온라인|인터넷|홈페이지|누리집|플랫폼|포털|시스템|검색|클릭/.test(s.text) || (name && s.text.indexOf(name) >= 0); });
      if (at < 0) at = Math.max(0, steps.findIndex(function (s) { return /신청|접수|제출|작성/.test(s.text); }));
      out.items = copy.concat(steps.slice(0, at)).concat(ours, steps.slice(at));
      out.after = found.after;
      out.notes = found.notes;
      return out;
    }
    if (open && left !== null) {
      out.items = copy.concat([open, login, { type: "menu", text: path }, left && { type: "whole", text: left }].filter(Boolean));
      if (!left) out.kind = "steps";
      return out;
    }
    out.items = copy.concat([open, login, !path && search, text && { type: "whole", text: text }].filter(Boolean));
    if (!text && !login && !search && !nothing) out.items.push({ type: "unknown", copy: copy.length === 0 });
    return out;
  }

  global.ChajagaApply = { menuPath: menuPath, readable: readable, split: split, guide: guide, docSource: docSource, siteName: siteName, object: object, toSubmitted: toSubmitted };
})(typeof window === "undefined" ? globalThis : window);
