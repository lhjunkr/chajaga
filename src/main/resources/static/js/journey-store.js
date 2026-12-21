// 신청 여정 저장소. 배경: docs/decisions.md D-047 · D-048 · D-050
//
//  - 로그인하지 않으면 이 브라우저의 localStorage 에만 저장한다.
//  - 로그인하면 서버가 기준이다. 바꾸는 일은 서버에 먼저 보내고, 서버가 받아들인 결과를 이 저장본에 적는다.
//  - synced: 서버에 있는 여정의 사본. false 인 것(로그인 전에 쌓은 것)은 connect 때 합친다
//    → 어느 화면에서 로그인했든 잃지 않고, 다른 기기에서 지운 것(synced)이 되살아나지도 않는다.
//  - localOnly: 서버가 저장하지 않는 여정(건강 관련 · 없어진 정책). 로그인해도 이 브라우저에만 둔다.
//  - localDocs: 건강이 드러나는 서류의 체크. 서버로 보내지 않는다.
//  - 저장된 값은 누구나 고칠 수 있다 → 읽을 때마다 모양을 확인하고, 화면은 textContent 로만 넣는다.
(function (global) {
  "use strict";

  const KEY = "chajaga.journeys.v1";
  const MAX = 100;
  const API = "/api/v1/me/journeys";

  // 서버 JourneyState.next() 와 같은 표. 비회원은 서버에 묻지 않으므로 여기에도 필요하다(JourneyScriptTest 가 두 표를 비교)
  const NEXT = {
    "SELECTED": ["CHECKED", "STOPPED"],
    "CHECKED": ["PREPARED", "MOVED", "STOPPED"],
    "PREPARED": ["MOVED", "STOPPED"],
    "MOVED": ["PREPARED", "SUBMITTED", "STOPPED"],
    "SUBMITTED": ["MOVED", "APPROVED", "REJECTED"],
    "APPROVED": [],
    "REJECTED": [],
    "STOPPED": ["SELECTED"]
  };

  let server = null;          // 로그인했을 때 { header, token }
  const listeners = [];

  function codes(value) {
    return Array.isArray(value)
      ? Array.from(new Set(value.filter(function (c) { return typeof c === "string" && /^[a-z0-9_]{1,40}$/.test(c); }))).slice(0, 100)
      : [];
  }

  function clean(raw) {
    if (!raw || typeof raw !== "object") return null;
    const id = Number(raw.policyId);
    if (!Number.isSafeInteger(id) || id <= 0 || !Object.prototype.hasOwnProperty.call(NEXT, raw.state)) return null;
    const checked = raw.eligibility === "CLEAR" || raw.eligibility === "WARNED";
    // 자격 확인을 지난 상태인데 결과가 없으면 처음부터 다시 확인하게 한다
    const state = checked || raw.state === "STOPPED" ? raw.state : "SELECTED";
    return {
      policyId: id,
      title: typeof raw.title === "string" && raw.title.trim() ? raw.title.trim().slice(0, 300) : "(제목 없음)",
      end: /^\d{4}-\d{2}-\d{2}$/.test(raw.end || raw.applyEndDate || "") ? raw.end || raw.applyEndDate : null,
      state: state,
      eligibility: checked ? raw.eligibility : null,
      documents: codes(raw.documents),
      localDocs: codes(raw.localDocs),
      synced: raw.synced === true,
      localOnly: raw.localOnly === true
    };
  }

  function read() {
    try {
      const data = JSON.parse(global.localStorage.getItem(KEY) || "{}");
      const seen = new Set();
      return (Array.isArray(data.items) ? data.items : []).map(clean).filter(function (item) {
        if (!item || seen.has(item.policyId)) return false;
        seen.add(item.policyId);
        return true;
      }).slice(0, MAX);
    } catch (e) {
      return [];
    }
  }

  function write(items) {
    let ok = true;
    try {
      global.localStorage.setItem(KEY, JSON.stringify({ v: 1, items: items.slice(0, MAX) }));
    } catch (e) {
      ok = false;
    }
    listeners.forEach(function (fn) { fn(); });
    return ok;
  }

  function get(id) {
    return read().find(function (item) { return item.policyId === Number(id); }) || null;
  }

  // 바뀐 여정을 맨 앞에 둔다(서버 목록도 최근에 움직인 순)
  function put(item) {
    const c = clean(item);
    const ok = write([c].concat(read().filter(function (i) { return i.policyId !== c.policyId; })));
    return ok ? { ok: true, item: c } : fail("이 브라우저에 저장할 수 없습니다. 사생활 보호 모드인지 확인해 주세요.");
  }

  function fail(message) {
    return { ok: false, message: message };
  }

  // 여정 단계 횟수. 정책 번호는 보내지 않는다
  function count(step) {
    try {
      global.fetch("/api/v1/usage/journey?step=" + encodeURIComponent(step), { method: "POST", keepalive: true }).catch(function () {});
    } catch (e) { /* 지표는 부가 기능 */ }
  }

  async function request(method, path, body) {
    const headers = {};
    headers[server.header] = server.token;
    if (body !== undefined) headers["Content-Type"] = "application/json";
    const response = await global.fetch(API + path, {
      method: method, headers: headers, cache: "no-store", body: body === undefined ? undefined : JSON.stringify(body)
    });
    const data = response.status === 204 ? null : await response.json().catch(function () { return null; });
    return { status: response.status, ok: response.ok, data: data };
  }

  /**
   * 여정 하나를 바꾼다. local(item) 은 바뀐 여정을 돌려준다.
   * 서버: 받아들이면 그 결과를 적는다. 422(저장하지 않는 여정)면 이 브라우저에만 적는다. 401 이면 로그인이 끝난 것이다.
   */
  async function change(id, method, path, body, local) {
    const before = get(id);
    if (!server || (before && before.localOnly)) {
      return put(Object.assign(local(before), { synced: false }));   // 서버를 거치지 않은 변경이라 다음 connect 때 합친다
    }
    let result;
    try {
      result = await request(method, "/" + id + path, body);
    } catch (e) {
      return fail("서버에 연결할 수 없습니다. 잠시 후 다시 눌러 주세요.");
    }
    if (result.ok) {
      const next = local(before);
      next.synced = true;
      if (result.data) {
        next.state = result.data.state;
        next.eligibility = result.data.eligibility;
        next.documents = codes(result.data.documents);
      }
      return put(next);
    }
    if (result.status === 422) {
      if (before && before.synced) request("DELETE", "/" + id).catch(function () { /* 다음에 열 때 다시 */ });
      const next = local(before);
      next.localOnly = true;
      next.synced = false;
      return put(next);
    }
    if (result.status === 401) {
      signedOut();
      return fail("로그인이 끝났습니다. 다시 로그인하면 이어서 할 수 있습니다.");
    }
    return fail(result.data && result.data.message ? result.data.message : "저장하지 못했습니다. 잠시 후 다시 눌러 주세요.");
  }

  // 서버 여정의 사본은 지우고, 이 브라우저에만 있던 것은 남긴다
  function signedOut() {
    server = null;
    write(read().filter(function (item) { return !item.synced; }));
  }

  // 서버 목록으로 맞춘다. keep: 서버가 저장하지 않겠다고 한 정책 번호
  function replaceAll(items, keep) {
    const old = new Map(read().map(function (item) { return [item.policyId, item]; }));
    const out = [];
    const moved = [];
    for (const raw of Array.isArray(items) ? items : []) {
      const c = clean(raw);
      if (!c) continue;
      const before = old.get(c.policyId);
      c.localDocs = before ? before.localDocs : [];
      c.synced = !c.localOnly;
      if (c.localOnly) moved.push(c.policyId);
      out.push(c);
      old.delete(c.policyId);
    }
    old.forEach(function (item) {
      if (!item.localOnly && keep.indexOf(item.policyId) < 0) return;
      item.localOnly = true;
      item.synced = false;
      out.push(item);
    });
    // 저장한 뒤 건강 관련으로 바뀐 여정: 여기에 옮겨 적은 다음에만 서버에서 지운다
    if (write(out)) {
      moved.forEach(function (id) { request("DELETE", "/" + id).catch(function () { /* 다음에 열 때 다시 */ }); });
    }
  }

  global.ChajagaJourneys = {
    NEXT: NEXT,
    list: read,
    get: get,
    onChange: function (fn) { listeners.push(fn); },

    // policy = {id, title, end}. 이미 있으면 그대로 돌려준다
    start: async function (policy) {
      const existing = get(policy.id);
      if (existing) return { ok: true, item: existing };
      if (read().length >= MAX) return fail("진행하는 신청은 " + MAX + "개까지입니다. 끝난 신청을 지워 주세요.");
      const result = await change(policy.id, "PUT", "", undefined, function () {
        return { policyId: policy.id, title: policy.title, end: policy.end, state: "SELECTED", documents: [], localDocs: [] };
      });
      if (result.ok && result.item.state === "SELECTED") count("SELECTED");
      return result;
    },

    check: async function (id, eligibility) {
      const result = await change(id, "POST", "/check", { result: eligibility }, function (item) {
        return Object.assign({}, item, { state: "CHECKED", eligibility: eligibility });
      });
      if (result.ok) count("CHECKED");
      return result;
    },

    move: async function (id, to) {
      const item = get(id);
      if (!item || NEXT[item.state].indexOf(to) < 0) return fail("지금 단계에서는 할 수 없습니다.");
      const result = await change(id, "POST", "/state", { to: to }, function (i) { return Object.assign({}, i, { state: to }); });
      if (result.ok) count(to);
      return result;
    },

    block: async function (id, reason) {
      const item = get(id);
      if (server && item && item.synced) {
        await request("POST", "/" + id + "/block", { reason: reason }).catch(function () { /* 기록만 빠진다 */ });
      }
      count("BLOCKED." + reason);
    },

    // doc = {code, group, localOnly}. 발급 · 보관 서류는 모든 여정이 함께 쓴다
    prepare: async function (id, doc, on) {
      const apply = function (list) {
        const rest = list.filter(function (c) { return c !== doc.code; });
        return on ? rest.concat(doc.code) : rest;
      };
      if (doc.localOnly) {
        const item = get(id);
        return put(Object.assign({}, item, { localDocs: apply(item.localDocs) }));
      }
      const result = await change(id, on ? "PUT" : "DELETE", "/documents/" + doc.code, undefined, function (item) {
        return Object.assign({}, item, { documents: apply(item.documents) });
      });
      if (result.ok && doc.group !== "WRITE") {
        write(read().map(function (item) {
          return item.policyId === Number(id) ? item : Object.assign(item, { documents: apply(item.documents) });
        }));
      }
      return result;
    },

    remove: async function (id) {
      const item = get(id);
      if (server && item && item.synced) {
        try {
          const result = await request("DELETE", "/" + id);
          if (result.status === 401) signedOut();
          else if (!result.ok) return fail("지우지 못했습니다. 잠시 후 다시 눌러 주세요.");
        } catch (e) {
          return fail("서버에 연결할 수 없습니다. 잠시 후 다시 눌러 주세요.");
        }
      }
      write(read().filter(function (i) { return i.policyId !== Number(id); }));
      return { ok: true };
    },

    // 로그인했으면 부른다. 로그인 전에 쌓은 것이 있으면 합치고, 없으면 서버 목록을 받는다
    connect: async function (session) {
      server = { header: session.csrfHeader, token: session.csrfToken };
      const mine = read().filter(function (item) { return !item.synced && !item.localOnly; });
      try {
        const result = mine.length > 0
          ? await request("POST", "/merge", { journeys: mine.map(function (item) {
            return { policyId: item.policyId, state: item.state, eligibility: item.eligibility, documents: item.documents };
          }) })
          : await request("GET", "");
        if (result.status === 401) {
          signedOut();
          return false;
        }
        if (!result.ok) throw new Error("status " + result.status);
        const merged = result.data.result || { localOnly: [], notFound: [] };
        replaceAll(result.data.items, merged.localOnly.concat(merged.notFound));
        return true;
      } catch (e) {
        server = null;   // 이번에는 이 브라우저에만 적는다. synced 가 아니므로 다음에 합쳐진다
        return false;
      }
    },

    // 로그아웃 · 탈퇴. 공용 컴퓨터에서 다음 사람이 보지 않게 모두 지운다
    clear: function () {
      server = null;
      write([]);
    }
  };

  global.addEventListener("storage", function (event) {
    if (event.key === KEY || event.key === null) listeners.forEach(function (fn) { fn(); });
  });
})(window);
