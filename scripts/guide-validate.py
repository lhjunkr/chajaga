#!/usr/bin/env python3
"""신청 완주 가이드 자동 검증기 — 기준 구현 (D-039 ② · D-041 ③ · D-042, 12/13).

AI(Gemini)가 정책 1건에서 뽑은 JSON 을 칸마다 검사해, 화면에 AI 문구를 내보내도 되는지(PASS) 아니면
'원문 그대로'로 대신할지(FAIL_*) 정한다. Java GuideValidator 가 이 판정과 한 칸도 다르지 않아야 한다
(GuideValidatorTest 가 src/test/resources/guide/validate-expected-2026-12-13.jsonl 로 비교).

정규화 · 안내 문구 빼기 · 숫자 · 금액 함수는 scripts/guide-gold-build.py 를 그대로 쓴다(정답 검사와 같은 잣대).

판정 단위 13칸 (혜택은 '형태 · 한 줄'과 '1년 금액'을 따로 판정 — 금액만 틀리면 금액만 '미상'):
  program_name · apply_mode · benefit · benefit_amount · contact · exclusion · check_question · documents
  form_tip · attach_caution · pre_submit · result_announce · conflict_hint

칸 상태
  PASS            검사 통과 → AI 문구 표시 후보(D-040 칸 스위치가 켜져 있을 때만 실제 표시)
  EMPTY           AI 가 값을 내지 않음
  FAIL_FORMAT     JSON 모양 · 허용 값(enum)이 스키마와 다름 → 그 정책 13칸 전부 실패
  FAIL_VALUE      빈 문장 항목
  FAIL_FORBIDDEN  대행 · 대필 · 대신 신청 · 대리 신청 · 대신 작성 (D-041 ③)
  FAIL_EVIDENCE   근거가 없거나 원문에 없음 (근거 앞 '[칸 이름]' 은 떼고 비교 — 12/12 파일럿 불일치 원인)
  FAIL_NUMBER     화면 문구의 숫자가 근거에 없음
  FAIL_AMOUNT     1년 금액이 금액 형태가 아니거나, 근거 금액 그대로도 월 × 12 도 아님
  목록 칸은 항목 하나라도 실패하면 칸 전체 실패 — 일부만 보여 주면 빠진 제외 조건 · 서류를 '없음'으로 오해한다.

사용: python3 scripts/guide-validate.py
  → build/guide-validate.txt                                   모델별 · 칸별 상태 수
  → src/test/resources/guide/validate-expected-2026-12-13.jsonl Java 판정 비교용 기대 결과(정답 21 + 파일럿 60)
"""
import csv
import importlib.util
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
GOLD_RAW = ROOT / "docs/guide-gold/raw-2026-12-11.jsonl"
GOLD = ROOT / "docs/guide-gold/gold-2026-12-11.json"
EXTRA_RAW = ROOT / "docs/guide-pilot/raw-extra-2026-12-12.jsonl"
PILOT_DIR = ROOT / "docs/guide-pilot"
MODELS = ("gemini-3.1-flash-lite", "gemini-3.5-flash-lite")
DICT = ROOT / "docs/guide-dictionary/documents.tsv"
EXPECTED = ROOT / "src/test/resources/guide/validate-expected-2026-12-13.jsonl"
REPORT = ROOT / "build/guide-validate.txt"


def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


gold = _load("gold", ROOT / "scripts/guide-gold-build.py")
aiin = _load("aiin", ROOT / "scripts/guide-ai-input.py")

UNITS = ["program_name", "apply_mode", "benefit", "benefit_amount", "contact", "exclusion", "check_question", "documents",
         "form_tip", "attach_caution", "pre_submit", "result_announce", "conflict_hint"]
LIST_KEYS = ["contact", "exclusion", "check_question", "documents", "form_tip", "attach_caution", "pre_submit",
             "result_announce", "conflict_hint"]
KEYS = ["program_name", "apply_mode", "benefit"] + LIST_KEYS
APPLY_MODES = list(gold.APPLY_MODES)          # Java ApplyMode 와 같은 순서
BENEFIT_TYPES = list(gold.TYPES)              # Java BenefitType
AMOUNT_TYPES = gold.AMOUNT_TYPES              # 1년 금액을 쓸 수 있는 형태(현금 · 감면 · 적립)
PASS_ANSWERS = ("예", "아니오")
# D-041 ③ 대행 · 대필 없음. 공백을 지운 화면 문구에서 찾는다(값 · 한 줄 요약 · 서류 옵션 · 조건). 근거(원문)는 검사하지 않는다.
FORBIDDEN = ("대행", "대필", "대신신청", "대리신청", "대신작성")
MIN_EVIDENCE = 2                              # 공백을 지운 근거가 이보다 짧으면 근거로 보지 않음(빈 근거 · 한 글자)
# 근거 앞에 붙은 AI 입력의 칸 이름 줄 — Java 는 GuideInput.FIELDS 를 그대로 쓴다
LABELS = [name for _, name in aiin.FIELDS]
LABEL_LINE = re.compile(r"^\s*\[(?:" + "|".join(re.escape(n) for n in LABELS) + r")\]\s*")
STATUS_ORDER = ["FAIL_FORMAT", "FAIL_VALUE", "FAIL_FORBIDDEN", "FAIL_EVIDENCE", "FAIL_NUMBER", "FAIL_AMOUNT"]


# ---------------------------------------------------------------- 원문 · 근거

def haystack(raw):
    """근거를 찾을 원문 = AI 입력 칸들(정규화 + 안내 문구 제거)을 공백 없이 이어 붙인 글. 정답 검사와 같다."""
    return "".join(gold.squeeze(gold.ai_input(raw.get(col))) for col, _ in aiin.FIELDS)


def strip_labels(evidence):
    """근거 각 줄 앞의 '[신청 방법]' 같은 AI 입력 칸 이름을 뗀다(원문이 아니라 입력 글의 표지)."""
    return "\n".join(LABEL_LINE.sub("", line) for line in gold.normalize(evidence).split("\n"))


def clean_evidence(evidence):
    """비교에 쓰는 근거 = 칸 이름 떼기 → 공백 제거."""
    return gold.squeeze(strip_labels(evidence))


def evidence_ok(evidences, hay):
    """근거 검사. 칸 이름만 있던 근거('[제목]' 한 줄)는 떼면 비므로 버리고, 남은 근거가 1개 이상이며
    모두 MIN_EVIDENCE 글자 이상 · 원문 안에 있어야 통과(12/12 파일럿: 3.5 가 '[제목]' 을 근거 첫 줄로 따로 냄)."""
    cleaned = [c for c in (clean_evidence(e) for e in evidences) if c]
    return bool(cleaned) and all(len(c) >= MIN_EVIDENCE and c in hay for c in cleaned)


def region(evidences, hay):
    """근거들이 원문에서 차지하는 글자 위치 집합 — 같은 글이 원문에 여러 번 나오면 나오는 곳 전부.
    채점 · 이중 추출의 '같은 원문 부분' 판단에 쓴다. (12/13: 처음엔 첫 위치만 봤는데, 5195 처럼 같은 문장이
    '지원 내용'과 '추가 자격'에 두 번 있으면 AI 와 정답이 서로 다른 쪽을 근거로 들어 같은 항목을 못 알아봤다)"""
    pos = set()
    for e in evidences:
        c = clean_evidence(e)
        if len(c) < MIN_EVIDENCE:
            continue
        i = hay.find(c)
        while i >= 0:
            pos.update(range(i, i + len(c)))
            i = hay.find(c, i + 1)
    return pos


def overlaps(a, b):
    """두 위치 집합이 짧은 쪽의 절반 이상 겹치면 같은 원문 부분."""
    return bool(a) and bool(b) and len(a & b) * 2 >= min(len(a), len(b))


# ---------------------------------------------------------------- 형식 (스키마)

def _is_str_list(v):
    return isinstance(v, list) and all(isinstance(x, str) for x in v)


def format_errors(out):
    """schema.json 과 같은 모양인지. 하나라도 틀리면 정책 전체가 '원문 그대로'(D-039 ②)."""
    if not isinstance(out, dict):
        return ["최상위가 객체가 아님"]
    errs = []
    missing = [k for k in KEYS if k not in out]
    extra = [k for k in out if k not in KEYS]
    if missing:
        errs.append(f"빠진 칸 {missing}")
    if extra:
        errs.append(f"모르는 칸 {extra}")
    pn = out.get("program_name")
    if "program_name" in out and not (isinstance(pn, dict) and _is_str_list(pn.get("evidence")) and isinstance(pn.get("value"), str)):
        errs.append("program_name 모양")
    am = out.get("apply_mode")
    if "apply_mode" in out:
        if not (isinstance(am, dict) and _is_str_list(am.get("evidence")) and _is_str_list(am.get("values"))):
            errs.append("apply_mode 모양")
        else:
            bad = [v for v in am["values"] if v not in APPLY_MODES]
            if bad:
                errs.append(f"apply_mode 허용 값 아님 {bad}")
    b = out.get("benefit")
    if "benefit" in out:
        ok = (isinstance(b, dict) and _is_str_list(b.get("evidence")) and _is_str_list(b.get("types"))
              and isinstance(b.get("summary"), str) and isinstance(b.get("calc"), str) and "annual_krw" in b
              and (b["annual_krw"] is None or (isinstance(b["annual_krw"], int) and not isinstance(b["annual_krw"], bool))))
        if not ok:
            errs.append("benefit 모양")
        else:
            bad = [t for t in b["types"] if t not in BENEFIT_TYPES]
            if bad:
                errs.append(f"benefit 허용 형태 아님 {bad}")
    for k in LIST_KEYS:
        if k not in out:
            continue
        items = out[k]
        if not isinstance(items, list):
            errs.append(f"{k} 모양")
            continue
        for item in items:
            ok = isinstance(item, dict) and _is_str_list(item.get("evidence")) and isinstance(item.get("value"), str)
            if ok and k == "check_question":
                ok = item.get("pass") in PASS_ANSWERS
            if ok and k == "documents":
                ok = isinstance(item.get("options"), str) and isinstance(item.get("condition"), str)
            if not ok:
                errs.append(f"{k} 항목 모양")
                break
    return errs


# ---------------------------------------------------------------- 칸 검사

def _texts(key, item):
    """화면에 나가는 AI 문구들(금지어 · 숫자 검사 대상)."""
    if key == "documents":
        return [item["value"], item.get("options", ""), item.get("condition", "")]
    return [item["value"]]


def _check_item(evidences, texts, hay, require_value=True):
    """근거 · 숫자 · 금지어 · 빈 문장 검사 → 실패 사유 코드 목록. texts[0] 은 대표 문장(값)."""
    reasons = []
    if require_value and (not texts or not texts[0].strip()):
        reasons.append("FAIL_VALUE")
    if any(w in gold.squeeze(t) for t in texts for w in FORBIDDEN):
        reasons.append("FAIL_FORBIDDEN")
    if not evidence_ok(evidences, hay):
        reasons.append("FAIL_EVIDENCE")
    ev_numbers = set().union(*[gold.numbers(strip_labels(e)) for e in evidences]) if evidences else set()
    if any(gold.numbers(t) - ev_numbers for t in texts if t):
        reasons.append("FAIL_NUMBER")
    return reasons


def _status(reasons, empty):
    for s in STATUS_ORDER:
        if s in reasons:
            return s
    return "EMPTY" if empty else "PASS"


def validate(out, raw):
    """정책 1건 검증. 반환: {'format_errors': [...], 'fields': {칸: 상태}, 'reasons': {칸: [사유 설명]}}"""
    ferr = format_errors(out)
    if ferr:
        return {"format_errors": ferr, "fields": {u: "FAIL_FORMAT" for u in UNITS}, "reasons": {u: ferr for u in UNITS}}
    hay = haystack(raw)
    fields, why = {}, {}

    pn = out["program_name"]
    empty = not pn["value"].strip()
    r = [] if empty else _check_item(pn["evidence"], [pn["value"]], hay)
    fields["program_name"], why["program_name"] = _status(r, empty), r

    am = out["apply_mode"]
    empty = not am["values"]
    r = []
    if not empty and not evidence_ok(am["evidence"], hay):
        r.append("FAIL_EVIDENCE")
    fields["apply_mode"], why["apply_mode"] = _status(r, empty), r

    b = out["benefit"]
    empty = not b["types"] and not b["summary"].strip()
    # 형태만 있고 한 줄이 비어도 형태는 보여 줄 수 있다 → 빈 문장 검사 안 함, 근거는 필요
    texts = [b["summary"]] if b["summary"].strip() else []
    r = [] if empty else _check_item(b["evidence"], texts, hay, require_value=False)
    fields["benefit"], why["benefit"] = _status(r, empty), r

    a = b["annual_krw"]
    if a is None:
        fields["benefit_amount"], why["benefit_amount"] = "EMPTY", []
    else:
        # 금액의 근거는 혜택 근거 — 근거가 원문에 없으면 금액도 믿을 수 없다
        r = ["FAIL_EVIDENCE"] if "FAIL_EVIDENCE" in why["benefit"] else []
        amounts = set().union(*[gold.money(strip_labels(e)) for e in b["evidence"]]) if b["evidence"] else set()
        if (a <= 0 or not set(b["types"]) & AMOUNT_TYPES
                or (a not in amounts and (a % 12 or a // 12 not in amounts))):
            r.append("FAIL_AMOUNT")
        fields["benefit_amount"], why["benefit_amount"] = _status(r, False), r

    for k in LIST_KEYS:
        items = out[k]
        r = []
        for item in items:
            for x in _check_item(item["evidence"], _texts(k, item), hay):
                if x not in r:
                    r.append(x)
        fields[k], why[k] = _status(r, not items), r
    return {"format_errors": [], "fields": fields, "reasons": why}


# ---------------------------------------------------------------- 서류 사전 연결 (D-042 ①)

def load_dictionary(path=DICT):
    with path.open(encoding="utf-8") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    return [(r["code"], re.compile(r["pattern"])) for r in rows]


_INNER_PAREN = re.compile(r"\([^()]{1,8}\)")


def _best(text, entries):
    """가장 긴 일치(길이가 같으면 표 순서)의 code."""
    best = None
    for order, (code, pat) in enumerate(entries):
        for m in pat.finditer(text):
            if m.end() > m.start():
                key = (-(m.end() - m.start()), order)
                if best is None or key < best[0]:
                    best = (key, code)
    return best[1] if best else None


def link_document(name, entries):
    """AI 서류 이름 → 사전 code (없으면 None → 화면은 원문 이름 · 일반 카드). scripts/guide-docs-freq.py 와 같은 연결 규칙."""
    t = gold.squeeze(name)
    return _best(t, entries) or _best(_INNER_PAREN.sub("", t), entries)


# ---------------------------------------------------------------- 이중 추출 (금액 · 제외 조건)

def compare_double(out_a, out_b, raw):
    """같은 정책을 두 번 뽑은 결과 비교. 금액이 다르면 '금액 미상', 제외 조건이 다르면 '확인 필요'(D-039 ②).
    반환: {'benefit_amount': 'AGREE'|'DISAGREE', 'exclusion': 'AGREE'|'DISAGREE'} (둘 중 하나라도 형식 실패면 DISAGREE)"""
    va, vb = validate(out_a, raw), validate(out_b, raw)
    if va["format_errors"] or vb["format_errors"]:
        return {"benefit_amount": "DISAGREE", "exclusion": "DISAGREE"}
    amt = "AGREE" if out_a["benefit"]["annual_krw"] == out_b["benefit"]["annual_krw"] else "DISAGREE"
    hay = haystack(raw)
    ra = [region(i["evidence"], hay) for i in out_a["exclusion"]]
    rb = [region(i["evidence"], hay) for i in out_b["exclusion"]]
    same = all(any(overlaps(x, y) for y in rb) for x in ra) and all(any(overlaps(y, x) for x in ra) for y in rb)
    return {"benefit_amount": amt, "exclusion": "AGREE" if same else "DISAGREE"}


# ---------------------------------------------------------------- 실행

def read_raws():
    rows = {}
    for path in (GOLD_RAW, EXTRA_RAW):
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.strip():
                d = json.loads(line)
                rows[d["id"]] = d
    return rows


def as_output(g):
    """정답 1건을 AI 출력(schema.json)과 같은 모양으로: unsure · memo · id · set 빼기, 문자열 근거 → 목록."""
    def ev(obj):
        obj = dict(obj)
        obj["evidence"] = gold.as_list(obj["evidence"])
        return obj
    out = {"program_name": ev(g["program_name"]), "apply_mode": ev(g["apply_mode"]), "benefit": ev(g["benefit"])}
    for k in LIST_KEYS:
        out[k] = [ev(i) for i in g[k]]
    return out


def gold_outputs():
    data = json.loads(GOLD.read_text(encoding="utf-8"))
    return [(g["id"], g["set"], as_output(g)) for g in data["policies"]]


def pilot_outputs(model):
    data = json.loads((PILOT_DIR / f"{model}.json").read_text(encoding="utf-8"))
    return [(p["id"], p["set"], p["output"]) for p in data["policies"]]


def synthetic_outputs():
    """일부러 고장 낸 출력 — 실제 데이터에 안 나온 실패 유형도 Java 와 판정이 같은지 보려고(기대 결과에 출력까지 넣는다).
    바탕: 정답 296(청년주거급여분리지급) · 5015(어학 응시료, 1년 금액 100,000원)."""
    base = {g[0]: g[2] for g in gold_outputs()}
    cases = []

    def case(name, pid, change):
        out = json.loads(json.dumps(base[pid], ensure_ascii=False))
        change(out)
        cases.append((f"synthetic:{name}", pid, out))

    ev296 = base[296]["program_name"]["evidence"][0]
    case("금지어_대리신청", 296, lambda o: o["exclusion"][0].update(value=o["exclusion"][0]["value"] + " 대리 신청도 돼요"))
    case("금지어_띄어쓴_대행", 296, lambda o: o["check_question"][0].update(value="대 행 기관에 맡기나요?"))
    case("금지어_서류_조건", 296, lambda o: o["documents"].append({"evidence": [ev296], "value": "위임장", "options": "", "condition": "대신 작성할 때"}))
    case("금지어_대필", 296, lambda o: o["form_tip"].append({"evidence": [ev296], "value": "신청서는 대필로 써도 돼요"}))
    case("숫자_불일치", 296, lambda o: o["exclusion"][0].update(value="만 39세가 넘으면 대상이 아니에요"))
    case("근거_원문에_없음", 296, lambda o: o["contact"].append({"evidence": ["원문에 없는 문장입니다"], "value": "주민센터에 물어보세요"}))
    case("근거_칸이름_따로", 296, lambda o: o["program_name"].update(evidence=["[제목]", ev296]))
    case("근거_칸이름_앞줄", 296, lambda o: o["program_name"].update(evidence=["[정책 설명]\n" + ev296]))
    case("근거_칸이름만", 296, lambda o: o["program_name"].update(evidence=["[제목]"]))
    case("근거_한글자", 296, lambda o: o["program_name"].update(evidence=["청"]))
    case("빈_문장_항목", 296, lambda o: o["exclusion"].append({"evidence": o["exclusion"][0]["evidence"], "value": "  "}))
    case("금액_월x12", 5015, lambda o: o["benefit"].update(annual_krw=1200000))
    case("금액_근거에_없음", 5015, lambda o: o["benefit"].update(annual_krw=123456))
    case("금액_대출형", 5015, lambda o: o["benefit"].update(types=["LOAN"]))
    case("금액_0원", 5015, lambda o: o["benefit"].update(annual_krw=0))
    case("혜택_형태만", 5015, lambda o: o["benefit"].update(summary=""))
    case("형식_칸_빠짐", 296, lambda o: o.pop("conflict_hint"))
    case("형식_모르는_칸", 296, lambda o: o.update(extra=[]))
    case("형식_신청방식_허용값", 296, lambda o: o["apply_mode"].update(values=["EMAIL"]))
    case("형식_통과답", 296, lambda o: o["check_question"][0].update({"pass": "모름"}))
    case("형식_금액_소수", 5015, lambda o: o["benefit"].update(annual_krw=100000.5))
    case("형식_근거_문자열", 296, lambda o: o["program_name"].update(evidence=ev296))
    case("모두_빈칸", 296, lambda o: o.update({"program_name": {"evidence": [], "value": ""},
                                            "apply_mode": {"evidence": [], "values": []},
                                            "benefit": {"evidence": [], "types": [], "summary": "", "calc": "", "annual_krw": None},
                                            **{k: [] for k in LIST_KEYS}}))
    return cases


def main():
    raws = read_raws()
    entries = load_dictionary()
    runs = [("gold", [(p, s, o) for p, s, o in gold_outputs()])] + [(m, pilot_outputs(m)) for m in MODELS]
    lines, expected, gold_fail = [], [], []
    for name, outs in runs:
        counts = {u: {} for u in UNITS}
        for pid, pset, out in outs:
            v = validate(out, raws[pid])
            docs = [link_document(i["value"], entries) for i in out["documents"]] if not v["format_errors"] else []
            expected.append({"run": name, "id": pid, "format_ok": not v["format_errors"], "fields": v["fields"],
                             "documents": docs})
            for u, s in v["fields"].items():
                counts[u][s] = counts[u].get(s, 0) + 1
                if name == "gold" and s.startswith("FAIL"):
                    gold_fail.append(f"{pid} {u} {s} {v['reasons'][u]}")
        lines.append(f"== {name} ({len(outs)}건)")
        for u in UNITS:
            lines.append(f"  {u:16} " + " · ".join(f"{s} {n}" for s, n in sorted(counts[u].items())))
    lines.append("== 일부러 고장 낸 출력 (Java 판정 비교용)")
    for name, pid, out in synthetic_outputs():
        v = validate(out, raws[pid])
        docs = [link_document(i["value"], entries) for i in out["documents"]] if not v["format_errors"] else []
        expected.append({"run": name, "id": pid, "format_ok": not v["format_errors"], "fields": v["fields"],
                         "documents": docs, "output": out})
        fails = [f"{u}={s}" for u, s in v["fields"].items() if s.startswith("FAIL")]
        lines.append(f"  {name:28} {pid:>5} " + ("형식 실패 → 13칸 모두 FAIL_FORMAT" if v["format_errors"] else (", ".join(fails) or "실패 없음")))
    lines.append(f"정답 세트 검증 실패 {len(gold_fail)}칸" + ("" if not gold_fail else ":"))
    lines += [f"  {x}" for x in gold_fail]
    REPORT.parent.mkdir(exist_ok=True)
    REPORT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    EXPECTED.parent.mkdir(parents=True, exist_ok=True)
    with EXPECTED.open("w", encoding="utf-8") as f:
        for e in expected:
            f.write(json.dumps(e, ensure_ascii=False) + "\n")
    print("\n".join(lines))
    print(f"기대 결과 {len(expected)}줄 → {EXPECTED.relative_to(ROOT)}")
    sys.exit(1 if gold_fail else 0)


if __name__ == "__main__":
    main()
