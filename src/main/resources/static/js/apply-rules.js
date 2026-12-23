// 신청 순서 화면이 원문에서 뽑아 쓰는 글. 화면(DOM) · 서버와 상관없는 계산만 둔다. 배경: docs/decisions.md D-060 · D-063 · D-067
//
//   ChajagaApply.menuPath(method)  원문에 적힌 메뉴 경로 "복지로 로그인 > 서비스 신청 > …". 확실하지 않으면 null
//   ChajagaApply.visitLine(method) 방문 · 우편 신청이 적힌 원문 한 줄. 없으면 null
//   ChajagaApply.docSource(doc)    서류를 어디서 받는가 → { link: 링크 글 | null, line: 한 줄 | null }
//   ChajagaApply.siteName(site)    화면에 부를 사이트 이름. 묶음 이름이면 null
//   ChajagaApply.object(name)      이름 뒤에 을 · 를을 붙인다
//   ChajagaApply.toSubmitted(state) '신청을 마쳤어요'를 눌렀을 때 차례로 옮길 상태. 옮길 수 없으면 []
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

  function visitLine(method) {
    const row = (method || "").split("\n").find(function (r) { return /방\s*문|우편/.test(r) && !/방문\s?(?:신청|접수)?\s?(?:은|는)?\s?불가/.test(r); });
    return row ? row.replace(BULLET, "").replace(/\s+/g, " ").trim() : null;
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

  global.ChajagaApply = { menuPath: menuPath, visitLine: visitLine, docSource: docSource, siteName: siteName, object: object, toSubmitted: toSubmitted };
})(typeof window === "undefined" ? globalThis : window);
