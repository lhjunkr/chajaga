// 화면 공통 부품. 부품 모음(/parts.html)과 첫 화면(/)이 같이 쓴다. 배경: docs/decisions.md D-050 · D-066 · D-067
// 서버 · 저장소에서 온 글은 모두 텍스트 노드로만 넣는다(innerHTML 을 쓰지 않는다).
(function (global) {
  "use strict";

  // h("p", {class: "sub", onclick: fn}, "글", 자식, null) — null · false 자식은 건너뛴다
  function h(tag, props) {
    const el = document.createElement(tag);
    Object.entries(props || {}).forEach(function (entry) {
      const name = entry[0], value = entry[1];
      if (value === null || value === undefined || value === false) return;
      if (name.slice(0, 2) === "on") el.addEventListener(name.slice(2), value);
      else el.setAttribute(name, value === true ? "" : value);
    });
    Array.prototype.slice.call(arguments, 2).flat(Infinity).forEach(function (child) {
      if (child !== null && child !== undefined && child !== false) el.append(child);
    });
    return el;
  }

  function button(label, onclick, kind) {
    return h("button", { type: "button", class: kind || "btn", onclick: onclick }, label);
  }

  const GRADES = {
    ai: ["AI 정리", "공개된 원문을 AI가 정리했습니다. 원문과 다르면 원문이 맞습니다."],
    original: ["원문 그대로", "출처가 공개한 글입니다."],
    person: ["사람이 확인", "찾아가가 신청 사이트를 직접 열어 확인한 안내입니다."],
    compare: ["조건 비교", "입력한 조건과 정책에 적힌 조건을 비교했습니다."]
  };

  // 표시 등급 라벨: 이 글이 어디서 왔는가
  function grade(code) {
    return h("span", { class: "grade " + code, title: GRADES[code][1] }, GRADES[code][0]);
  }

  // 선으로 그린 아이콘. 장식이라 화면 낭독기는 읽지 않는다
  const ICONS = {
    back: "M15 5l-7 7 7 7",
    next: "M9 5l7 7-7 7",
    more: "M12 5.5v.01M12 12v.01M12 18.5v.01",
    find: "M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM15.5 15.5L20 20",
    mine: "M12 11.5a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4.5 20.5c.8-3.6 3.8-5.8 7.5-5.8s6.7 2.2 7.5 5.8",
    all: "M4.5 6.5h15M4.5 12h15M4.5 17.5h15"
  };

  function icon(name) {
    const ns = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(ns, "svg"), path = document.createElementNS(ns, "path");
    Object.entries({ viewBox: "0 0 24 24", width: 24, height: 24, fill: "none", stroke: "currentColor", "stroke-width": name === "more" ? 3 : 2,
      "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": "true", focusable: "false" }).forEach(function (e) { svg.setAttribute(e[0], e[1]); });
    path.setAttribute("d", ICONS[name]);
    svg.append(path);
    return svg;
  }

  // 카카오 로그인 버튼의 말풍선 심볼. 모양 · 비율 · 색(#000)은 바꿀 수 없다: https://developers.kakao.com/docs/ko/kakaologin/design-guide
  function kakao() {
    const svg = icon("back");
    svg.setAttribute("width", 20);
    svg.setAttribute("height", 20);
    svg.setAttribute("fill", "#000");
    svg.setAttribute("stroke", "none");
    svg.firstChild.setAttribute("d", "M12 3C6.48 3 2 6.5 2 10.82c0 2.79 1.87 5.24 4.68 6.62l-.95 3.5c-.08.31.27.56.54.38l4.18-2.77c.51.05 1.02.08 1.55.08 5.52 0 10-3.5 10-7.81S17.52 3 12 3z");
    return svg;
  }

  // 하단 메뉴. now = "find" · "mine" · "all", count = 진행 중인 신청 수
  function tabs(now, count) {
    return [["find", "찾기", "/#"], ["mine", "내 정보", "/#my"], ["all", "전체", "/all.html"]].map(function (t) {
      return h("a", { href: t[2], "aria-current": t[0] === now ? "page" : null }, icon(t[0]), h("span", null, t[1] + (t[0] === "mine" && count > 0 ? " " + count : "")));
    });
  }

  // 고르는 답: 누르면 바로 다음으로 간다. options = [[값, 이름]]
  function answers(options, selected, onpick) {
    return h("div", { class: "answers" }, options.map(function (o) {
      return h("button", { type: "button", class: "answer", "aria-pressed": selected === undefined ? null : String(o[0] === selected), onclick: function () { onpick(o[0]); } }, o[1]);
    }));
  }

  function copyText(text) {
    if (navigator.clipboard && global.isSecureContext) {
      return navigator.clipboard.writeText(text).then(function () { return true; }, function () { return false; });
    }
    const area = h("textarea", { readonly: true, style: "position:fixed;opacity:0" });
    area.value = text;
    document.body.append(area);
    area.select();
    let ok = false;
    try { ok = document.execCommand("copy"); } catch (e) { ok = false; }
    area.remove();
    return Promise.resolve(ok);
  }

  // 복사할 글이 그대로 보이고, 누르면 "복사됨"으로 바뀐다
  function copy(text) {
    const b = button("복사", function () {
      copyText(text).then(function (ok) {
        b.textContent = ok ? "복사됨" : "길게 눌러 복사";
        setTimeout(function () { b.textContent = "복사"; }, 2500);
      });
    }, "copy-button");
    return h("div", { class: "copy" }, h("b", null, text), b);
  }

  // 의견을 적는 칸. 의견 보내기 API 로 보낸다. where = "정책 123", options = 이 화면에 보인 칸 이름들. 둘 이상이면 고르게 한다
  function reportForm(where, label, options) {
    const box = h("div", { class: "report" });
    const many = options && options.length > 1;
    const pick = many && h("select", null, h("option", { value: "" }, "고르세요"), options.map(function (o) { return h("option", { value: o }, o); }));
    const area = h("textarea", { rows: 3, maxlength: 500, "aria-label": "어떤 점이 다른지" });
    const status = h("p", { class: "sub", role: "status" }, "이름 · 전화번호 같은 개인정보는 적지 마세요.");
    const send = button("보내기", async function () {
      if (many && !pick.value) { status.textContent = "어느 부분이 틀렸는지 골라 주세요."; pick.focus(); return; }
      if (!area.value.trim()) { status.textContent = "무엇이 다른지 적어 주세요."; area.focus(); return; }
      const part = many ? pick.value : options && options[0];
      send.disabled = true;
      try {
        const response = await fetch("/api/v1/feedback", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ message: "[" + label + "] " + where + (part ? " · " + part : "") + "\n" + area.value.trim(), consent: false, website: "" })
        });
        const data = await response.json().catch(function () { return null; });
        if (!response.ok) throw new Error(data && data.message ? data.message : "보내지 못했습니다. 잠시 후 다시 눌러 주세요.");
        box.replaceChildren(h("p", { class: "sub", role: "status" }, "보냈습니다. 확인하고 고치겠습니다."));
      } catch (e) {
        status.textContent = e instanceof TypeError ? "서버에 연결할 수 없습니다." : e.message;
        send.disabled = false;
      }
    }, "btn line");
    box.append.apply(box, [many && field("어느 부분이 틀렸나요?", pick), area, status, send].filter(Boolean));
    return box;
  }

  // 누르면 그 자리에 의견 칸이 열리는 글자 버튼
  function report(where, label, options) {
    const name = label || "틀렸어요", box = h("div");
    box.append(button(name, function () {
      const form = reportForm(where, name, options);
      box.replaceChildren(form);
      form.querySelector("select, textarea").focus();
    }, "link quiet"));
    return box;
  }

  // 아래에서 올라오는 창. 바깥을 누르거나 Esc 로도 닫힌다
  function sheet(title, content) {
    const box = h("dialog", { class: "sheet", "aria-label": title, onclose: function () { box.remove(); }, onclick: function (event) { if (event.target === box) box.close(); } },
      h("div", { class: "sheet-in" }, h("h2", null, title), content, button("닫기", function () { box.close(); }, "link quiet")));
    document.body.append(box);
    box.showModal();
    return box;
  }

  // 오른쪽 위 더보기. items = 버튼들. 누르면 접힌다
  function more(items) {
    const id = "more-list";
    const list = h("div", { id: id, class: "more-list" }, items);
    const toggle = h("button", { type: "button", class: "more-button", "aria-label": "더보기", "aria-expanded": "false", "aria-controls": id, onclick: function () { open(list.hidden); } }, icon("more"));
    const outside = function (event) { if (!box.contains(event.target)) open(false); };
    const open = function (yes) {
      list.hidden = !yes;
      toggle.setAttribute("aria-expanded", String(yes));
      document[yes ? "addEventListener" : "removeEventListener"]("click", outside);
    };
    const box = h("div", { class: "more", onkeydown: function (event) { if (event.key === "Escape" && !list.hidden) { open(false); toggle.focus(); } } }, toggle, list);
    list.hidden = true;
    return box;
  }

  // 누르면 넘어가는 목록 줄: 이름 · 덧붙는 글 · 오른쪽 화살표. to 가 글이면 링크, 함수면 버튼
  function row(name, notes, to, blank) {
    const inside = [h("span", { class: "row-text" }, h("strong", null, name), [notes].flat(Infinity).filter(Boolean).map(function (n) { return typeof n === "string" ? h("span", { class: "sub" }, n) : n; })), icon("next")];
    return typeof to === "string" ? h("a", { class: "row-go", href: to, target: blank ? "_blank" : null, rel: blank ? "noopener" : null }, inside)
      : h("button", { type: "button", class: "row-go", onclick: to }, inside);
  }

  // 제목 + 표시 등급 + 원문. AI 정리가 없는 칸에만 쓴다
  function original(title, text) {
    if (!text) return null;
    return h("section", { class: "card" }, h("div", { class: "head" }, h("h3", null, title), grade("original")), lines(text));
  }

  const MARK = /^[\s"“”']*(?:([□■◆▣▶])|([ㅇ○◦●∘ο❍❏])|([-–·•∙‧⁃])|([*※☞]+)|([①-⑳]|\(?\d{1,2}[.)](?!\d)|[가-하][.)]))\s*/;
  // "13:00 점심"의 "점"은 단위가 아니다. 뒤에 조사나 이상 · 이하가 올 때만 단위로 본다
  const NUMBER = /((?:\d+\s?[억천]\s?(?=\d))?\d[\d,.]*\s?(?:[~∼-]\s?\d[\d,.]*\s?)?(?:%p?|퍼센트|천만\s?원|백만\s?원|만\s?원|천\s?원|억\s?원?|원|만|세|개월|주|년|일|시간|분|회|명|점(?![가-힣])|점(?=이상|이하|이내|미만|초과|만점|까지|부터|[을은이에으의과와도씩당대])|㎡|호|순위|배)?)/;

  // 숫자를 굵게. 숫자와 단위("4,500만원")는 줄이 바뀌어도 떨어지지 않는다
  function bold(text) {
    return text.split(new RegExp(NUMBER.source, "g")).map(function (part, i) { return i % 2 ? h("strong", { class: "nb" }, part) : part; });
  }

  // 굵게 하지 않고 숫자와 단위만 붙여 둔다
  function nums(text) {
    return text.split(new RegExp(NUMBER.source, "g")).map(function (part, i) { return i % 2 ? h("span", { class: "nb" }, part) : part; });
  }

  // 원문을 문장마다 한 줄로. 글머리표(ㅇ · - · * · □)는 들여쓰기로 바꾸고, 글자는 고치지 않는다
  function lines(text) {
    const out = [];
    text.split("\n").forEach(function (raw) {
      raw.split(/(?<=[가-힣)]\.)\s+(?=\S)|\s+(?=[①-⑳□■○◦●※▶])/).forEach(function (part) {
        const m = MARK.exec(part);
        const body = (m && !m[5] ? part.slice(m[0].length) : part).replace(/\s+/g, " ").trim();
        if (!/[\p{L}\p{N}]/u.test(body)) return;
        const head = (m && m[1]) || /^[^\d]{2,20}[:：]$/.test(body);
        out.push(h("li", { class: head ? "h" : m && m[3] ? "in" : m && m[4] ? "in note" : null }, bold(body)));
      });
    });
    return h("ul", { class: "lines" }, out);
  }

  // AI 정리 항목들. 'AI 정리' 표시와 [틀렸어요]는 화면 맨 아래에 한 번만 둔다
  function ai(title, items) {
    if (!items || items.length === 0) return null;
    return h("section", { class: "card" }, h("h3", null, title),
      h("ul", { class: "items" }, items.map(function (item) {
        return h("li", null, item.value, item.pass ? " (" + item.pass + "여야 합니다)" : null);
      })));
  }

  function field(label, control) {
    return h("label", { class: "field" }, label, control);
  }

  function chips(name, legend, options, selected) {
    return h("fieldset", null, h("legend", null, legend), h("div", { class: "chips" }, options.map(function (o) {
      return h("label", { class: "chip" },
        h("input", { type: "radio", name: name, value: o[0], checked: o[0] === selected }), h("span", null, o[1]));
    })));
  }

  global.Parts = { h: h, button: button, grade: grade, icon: icon, kakao: kakao, tabs: tabs, answers: answers, copy: copy, report: report, reportForm: reportForm, sheet: sheet, more: more, row: row, original: original, lines: lines, bold: bold, nums: nums, ai: ai, field: field, chips: chips };
})(window);
