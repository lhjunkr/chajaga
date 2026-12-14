#!/usr/bin/env python3
"""정답 세트 채점 · D-040 표시 기준 적용 · D-043 모델 선택 (12/13).

입력: docs/guide-gold/gold-2026-12-11.json      정답 20개(예시 5210 제외)
      docs/guide-gold/raw-2026-12-11.jsonl      정답과 같은 원문
      docs/guide-pilot/{모델}.json              12/12 파일럿 추출 결과(정답 20 + 추가 10 중 정답 20만 채점)
출력: docs/guide-score/report-2026-12-13.md    칸별 정확도 · D-040 판정 · D-043 선택
      docs/guide-score/items-{모델}.tsv        AI 항목 · 정답 항목 1개씩 판정(사람이 표본 확인용)
      build/guide-score.txt                    화면 출력 그대로

채점 정의 (D-040, 12/13 채점 실행 전에 확정 — docs/decisions.md D-040)
  판정 단위 13칸은 scripts/guide-validate.py 와 같다. 정답이 '확인 필요'(unsure)인 칸은 채점에서 빼고 따로 센다.
  같은 항목인지: 두 항목의 근거가 원문에서 차지하는 글자 위치가 짧은 쪽의 절반 이상 겹치면 같은 원문 부분(overlaps).
  AI 항목 1개 판정
    정답    같은 칸의 정답 항목과 같은 원문 부분 + (확인 질문이면 통과 답이 같은 뜻) + 화면 문구의 숫자가 정답과 충돌하지 않음
    오답    같은 원문 부분인데 통과 답의 뜻이나 숫자가 다름 / 사업명 · 형태 · 금액 · 신청 방식이 다름
    (채점기 v2 — 12/13 결과 수동 확인 뒤 두 모델에 똑같이 고친 2가지: 부정 질문의 통과 답 · 개수 표기 숫자. 기준값은 그대로)
    부분    사업명이 한쪽에 포함 · 신청 방식 · 혜택 형태가 일부만 겹침 → 틀린 것으로 센다(D-040 ③)
    칸 다름  같은 칸의 정답에는 없지만 다른 칸의 정답 항목과 같은 원문 부분
    근거 밖  어느 칸의 정답과도 겹치지 않음
  정밀도 = 정답 / 화면에 나간 AI 항목       재현율 = AI 정답 항목이 덮은 정답 항목 / 정답 항목
  지어냄 = 정답이 '없음'인 칸에 AI 가 '근거 밖' 항목을 낸 정책 수(1년 금액은 정답이 없는데 금액을 낸 정책 수)
  '검증기 후'(D-040 기준) = 검증기를 통과(PASS)한 칸만 화면에 나간 것으로 본다. 실패 칸은 '원문 그대로'라 정밀도 · 재현율에서 빼고 '차단'으로 센다.
  '검증기 전' = 형식만 맞으면 전부 나간 것으로 본다(검증기가 얼마나 막아 주는지 비교용).

D-040 판정 (12/13 본인 결정: 위험도별 2단계 · 표본 부족은 원문 그대로 · 부분은 틀림)
  핵심 칸(신청 방식 · 혜택 · 1년 금액 · 제외 조건 · 확인 질문 · 서류): 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80%
  보조 칸(사업명 · 연락처 · 입력칸 · 첨부 주의 · 제출 전 확인 · 결과 발표 · 중복 불가): 지어냄 ≤ 1 · 정밀도 ≥ 80%
  정답 항목이 5개 미만인 칸, 화면에 나간 AI 항목이 0개인 칸 → '원문 그대로'(매주 표본 검수로 쌓이면 재판정)
D-043 선택 순서: 지어냄 합계 적은 쪽 → D-040 통과 칸 수 많은 쪽 → 전체 정밀도 높은 쪽 → 전체 1회 배치 비용 낮은 쪽

사용: python3 scripts/guide-score.py            (채점)
      python3 scripts/guide-score.py --pilot-dir docs/guide-pilot/v2-2026-12-14 --out docs/guide-score/v2-2026-12-14
                                                  (12/14 프롬프트 v2 재파일럿 — 같은 기준 · 같은 채점기, 결과만 다른 폴더)
      python3 scripts/guide-score.py --self-test (정답을 정답으로 채점하면 100% · 일부러 틀리게 한 경우가 잡히는지)
"""
import copy
import importlib.util
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT_DIR = ROOT / "docs/guide-score"
REPORT = OUT_DIR / "report-2026-12-13.md"
CONSOLE = ROOT / "build/guide-score.txt"

_spec = importlib.util.spec_from_file_location("val", ROOT / "scripts/guide-validate.py")
val = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(val)
gold = val.gold

LABEL = {"program_name": "사업명", "apply_mode": "신청 방식", "benefit": "혜택 형태 · 한 줄", "benefit_amount": "1년 금액",
         "contact": "연락처 · 방문처", "exclusion": "제외 조건", "check_question": "확인 질문", "documents": "제출 서류",
         "form_tip": "입력칸 설명", "attach_caution": "첨부 주의", "pre_submit": "제출 전 확인",
         "result_announce": "결과 발표", "conflict_hint": "중복 불가"}
CORE = {"apply_mode", "benefit", "benefit_amount", "exclusion", "check_question", "documents"}
RULE = {True: {"fab_max": 0, "precision": 0.90, "recall": 0.80},     # 핵심 칸
        False: {"fab_max": 1, "precision": 0.80, "recall": None}}    # 보조 칸
MIN_SAMPLE = 5
BATCH_COST = {"gemini-3.1-flash-lite": 4.32, "gemini-3.5-flash-lite": 6.27}   # docs/guide-pilot/summary.txt 전체 1회 배치 추정


# ---------------------------------------------------------------- 항목 모양 통일

def items_of(out, unit, hay):
    """칸 → 비교용 항목 목록 [{'texts': [...], 'value': ..., 'pass': ..., 'region': set, 'numbers': set}]."""
    def mk(obj, texts, extra=None):
        evs = gold.as_list(obj.get("evidence"))
        it = {"texts": [t for t in texts if t], "region": val.region(evs, hay),
              "numbers": set().union(*[gold.numbers(t) for t in texts if t], *[gold.numbers(val.strip_labels(e)) for e in evs])}
        it.update(extra or {})
        return it

    if unit == "program_name":
        v = out["program_name"]["value"]
        return [mk(out["program_name"], [v], {"value": v})] if v.strip() else []
    if unit == "apply_mode":
        a = out["apply_mode"]
        return [mk(a, [], {"value": frozenset(a["values"])})] if a["values"] else []
    if unit == "benefit":
        b = out["benefit"]
        return [mk(b, [b["summary"]], {"value": frozenset(b["types"])})] if (b["types"] or b["summary"].strip()) else []
    if unit == "benefit_amount":
        b = out["benefit"]
        return [mk(b, [], {"value": b["annual_krw"]})] if b["annual_krw"] is not None else []
    res = []
    for i in out[unit]:
        texts = val._texts(unit, i)
        res.append(mk(i, texts, {"value": i["value"], "pass": i.get("pass")}))
    return res


def all_gold_regions(g_out, hay):
    """정답의 모든 칸 항목 위치(칸 다름 판단용) → [(칸, 위치 집합)]."""
    res = []
    for u in val.UNITS:
        for it in items_of(g_out, u, hay):
            if it["region"]:
                res.append((u, it["region"]))
    return res


# ---------------------------------------------------------------- 1칸 채점

def text_numbers(it):
    return set().union(*[gold.numbers(t) for t in it["texts"]]) if it["texts"] else set()


def numbers_conflict(a, g):
    """숫자가 '다르다' = 서로 상대에 없는 숫자가 양쪽 다 있음(예: '만 34세' ↔ '만 39세').
    한쪽이 숫자를 더 적거나(덜 자세함) 더 많이(더 자세함) 쓴 것은 충돌이 아니다 — 근거에 있는 숫자인지는 검증기가 이미 봤다.
    (채점기 v2, 12/13 수동 확인에서 '사본 1부'의 1 처럼 정답이 안 쓴 개수 표기를 오답으로 잡는 문제를 고침)"""
    x, y = text_numbers(a), text_numbers(g)
    return not (x <= y or y <= x)


ADJUDICATION = OUT_DIR / "adjudication-2026-12-13.tsv"
EXTRA_ADJUDICATION = []   # --out 폴더의 adjudication.tsv (재파일럿에서 새로 나온 문구만, 같은 기준)
ADJ = {}    # (id, 칸, AI 문구(공백 제거), 정답 문구(공백 제거)) → '같은 뜻' | '같은 항목'


def load_adjudication():
    """사람(또는 Claude)이 원문을 읽고 판정을 바로잡은 항목 — 자동 판정의 알려진 한계 2가지만 다룬다. 다른 판정은 바꾸지 않는다.
      같은 뜻    확인 질문의 통과 답이 글자로는 반대지만 질문이 부정형이라 뜻이 같음
                 ('재직 중이 아니신가요? 예' = '다른 회사에 다니고 있나요? 아니오'). 부정어를 세는 자동 판정은
                 '무주택 · 미취업 · 불이행' 같은 접두어 부정 때문에 오히려 틀려서(12/13 시험: 새 오판 4건) 쓰지 않는다.
      같은 항목  같은 사실을 원문의 다른 문장에서 근거로 들었거나, 정답 근거가 값보다 좁아서 위치가 안 겹침.
    이유는 표에 적는다. 표는 docs/guide-score/adjudication-2026-12-13.tsv"""
    ADJ.clear()
    for path in [ADJUDICATION] + EXTRA_ADJUDICATION:
        if not path.exists():
            continue
        for line in path.read_text(encoding="utf-8").splitlines()[1:]:
            if line.strip():
                c = line.split("\t")
                ADJ[(int(c[0]), c[2], gold.squeeze(c[3]), gold.squeeze(c[4]))] = c[5]


def judge_single(unit, a, g):
    """단일 값 칸: a · g 는 항목(없으면 None). → AI 판정(정답/오답/부분)"""
    if unit == "program_name":
        x, y = gold.squeeze(a["value"]), gold.squeeze(g["value"])
        return "정답" if x == y else ("부분" if x in y or y in x else "오답")
    if unit in ("apply_mode", "benefit"):
        if a["value"] == g["value"]:
            if unit == "benefit" and numbers_conflict(a, g):
                return "오답"          # 형태는 같은데 한 줄의 숫자가 정답과 다름
            return "정답"
        return "부분" if a["value"] & g["value"] else "오답"
    return "정답" if a["value"] == g["value"] else "오답"     # benefit_amount


def same_item(unit, a, g):
    """목록 칸: 같은 원문 부분 + 통과 답 + 숫자."""
    kind = ADJ.get((a.get("pid"), unit, gold.squeeze(str(a["value"])), gold.squeeze(str(g["value"]))))
    if not val.overlaps(a["region"], g["region"]) and kind != "같은 항목":
        return None
    if numbers_conflict(a, g):
        return False
    if unit == "check_question" and a["pass"] != g["pass"]:
        return kind == "같은 뜻"
    return True


def score_unit(unit, ai_items, gold_items, other_regions):
    """한 정책 한 칸. 반환: 집계용 dict + 항목별 판정 목록."""
    r = {"shown": len(ai_items), "correct": 0, "wrong": 0, "partial": 0, "misplaced": 0, "outside": 0,
         "gold": len(gold_items), "covered": 0, "fab": 0}
    rows = []
    if unit in ("program_name", "apply_mode", "benefit", "benefit_amount"):
        a = ai_items[0] if ai_items else None
        g = gold_items[0] if gold_items else None
        if a and g:
            j = judge_single(unit, a, g)
            r[{"정답": "correct", "오답": "wrong", "부분": "partial"}[j]] += 1
            r["covered"] += j == "정답"
            rows.append(("AI", j, a, g))
        elif a and not g:
            if unit != "benefit_amount" and any(val.overlaps(a["region"], reg) for _, reg in other_regions):
                r["misplaced"] += 1
                rows.append(("AI", "칸 다름", a, None))
            else:
                r["outside"] += 1
                r["fab"] = 1
                rows.append(("AI", "지어냄", a, None))
        elif g and not a:
            rows.append(("정답", "누락", None, g))
        return r, rows
    for a in ai_items:
        hits = [same_item(unit, a, g) for g in gold_items]
        if any(h is True for h in hits):
            r["correct"] += 1
            rows.append(("AI", "정답", a, gold_items[hits.index(True)]))
        elif any(h is False for h in hits):
            r["wrong"] += 1
            rows.append(("AI", "오답", a, gold_items[hits.index(False)]))
        elif any(val.overlaps(a["region"], reg) for u, reg in other_regions if u != unit):
            r["misplaced"] += 1
            rows.append(("AI", "칸 다름", a, None))
        else:
            r["outside"] += 1
            rows.append(("AI", "근거 밖" if gold_items else "지어냄", a, None))
    if not gold_items and r["outside"]:
        r["fab"] = 1
    # 재현율은 1:1 짝짓기(최대 매칭)로 센다 — 같은 근거 문장에서 나온 정답 항목 2개(예: 296 '수급 가구' · '미혼')를
    # AI 항목 1개가 둘 다 덮은 것으로 치지 않기 위해. 정밀도는 AI 항목이 정답 어느 하나와 맞으면 정답(여러 개가 1개에 붙어도 됨).
    edges = [[j for j, g in enumerate(gold_items) if same_item(unit, a, g) is True] for a in ai_items]
    match_of_gold = {}

    def augment(i, seen):
        for j in edges[i]:
            if j in seen:
                continue
            seen.add(j)
            if j not in match_of_gold or augment(match_of_gold[j], seen):
                match_of_gold[j] = i
                return True
        return False

    for i in range(len(ai_items)):
        augment(i, set())
    r["covered"] = len(match_of_gold)
    for j, g in enumerate(gold_items):
        if j not in match_of_gold:
            rows.append(("정답", "누락", None, g))
    return r, rows


def shown_text(it):
    """항목을 표에 쓸 글. 집합(신청 방식 · 혜택 형태)은 정렬해서 — 실행마다 순서가 바뀌면 같은 결과인데 파일이 달라진다."""
    if not it:
        return ""
    if it["texts"]:
        return it["texts"][0]
    v = it["value"]
    return " · ".join(sorted(v)) if isinstance(v, frozenset) else str(v)


# ---------------------------------------------------------------- 모델 1개 채점

KEYS = ["shown", "correct", "wrong", "partial", "misplaced", "outside", "gold", "covered", "fab"]


def score_model(outputs, golds, raws):
    """outputs: {id: AI 출력}. 반환: {'after': {칸: 집계}, 'before': {...}, 'rows': [...], 'unsure': {칸: n}, 'blocked': {칸: n}}"""
    agg = {view: {u: dict.fromkeys(KEYS, 0) for u in val.UNITS} for view in ("after", "before")}
    sample = {u: 0 for u in val.UNITS}
    unsure = {u: 0 for u in val.UNITS}
    blocked = {u: 0 for u in val.UNITS}
    rows = []
    for g in golds:
        pid = g["id"]
        raw = raws[pid]
        hay = val.haystack(raw)
        g_out = val.as_output(g)
        out = outputs[pid]
        v = val.validate(out, raw)
        others = all_gold_regions(g_out, hay)
        for u in val.UNITS:
            if u in g["unsure"] or (u == "benefit_amount" and "benefit" in g["unsure"]):
                unsure[u] += 1
                continue
            g_items = items_of(g_out, u, hay)
            sample[u] += len(g_items)
            st = v["fields"][u]
            if st == "FAIL_FORMAT":
                blocked[u] += 1
                continue
            ai_all = items_of(out, u, hay)
            for it in ai_all:
                it["pid"] = pid
            res, _ = score_unit(u, ai_all, g_items, others)
            for k in KEYS:
                agg["before"][u][k] += res[k]
            if st.startswith("FAIL"):
                blocked[u] += 1
                continue
            res, item_rows = score_unit(u, ai_all if st == "PASS" else [], g_items, others)
            for k in KEYS:
                agg["after"][u][k] += res[k]
            for who, verdict, a, gi in item_rows:
                rows.append((pid, u, verdict, shown_text(a), shown_text(gi)))
    return {"after": agg["after"], "before": agg["before"], "sample": sample, "unsure": unsure, "blocked": blocked, "rows": rows}


def ratio(a, b):
    return a / b if b else None


def pct(x):
    return "—" if x is None else f"{x * 100:.0f}%"


def d040(u, s, sample):
    """칸 1개 D-040 판정 → (켜기 여부, 이유)."""
    core = u in CORE
    rule = RULE[core]
    prec, rec = ratio(s["correct"], s["shown"]), ratio(s["covered"], s["gold"])
    if sample < MIN_SAMPLE:
        return False, f"표본 부족(정답 항목 {sample}개)"
    if s["shown"] == 0:
        return False, "화면에 나간 AI 항목 없음"
    fails = []
    if s["fab"] > rule["fab_max"]:
        fails.append(f"지어냄 {s['fab']}")
    if prec < rule["precision"]:
        fails.append(f"정밀도 {pct(prec)}")
    if rule["recall"] is not None and (rec is None or rec < rule["recall"]):
        fails.append(f"재현율 {pct(rec)}")
    return (not fails), ("통과" if not fails else " · ".join(fails))


# ---------------------------------------------------------------- 자체 시험

def self_test(golds, raws):
    """① 정답을 정답으로 채점 → 정밀도 · 재현율 100%, 지어냄 0 ② 일부러 틀린 출력이 각각 잡히는지."""
    perfect = {g["id"]: val.as_output(g) for g in golds}
    s = score_model(perfect, golds, raws)
    for u in val.UNITS:
        a = s["after"][u]
        assert a["correct"] == a["shown"] and a["covered"] == a["gold"] and a["fab"] == 0, (u, a)
    broken = copy.deepcopy(perfect)
    broken[296]["exclusion"] = broken[296]["exclusion"][1:]                  # 제외 조건 1개 빠뜨림 → 누락 1
    q = broken[296]["check_question"][0]
    q["pass"] = "아니오" if q["pass"] == "예" else "예"                       # 통과 답 뒤집기 → 오답 1
    broken[700]["benefit"]["annual_krw"] = 1200000                            # 정답 없는 1년 금액 → 검증기 FAIL_AMOUNT 로 차단, 검증기 전에는 지어냄
    s2 = score_model(broken, golds, raws)
    ex, cq = s2["after"]["exclusion"], s2["after"]["check_question"]
    assert ex["gold"] - ex["covered"] == 1, ex
    assert cq["wrong"] == 1, cq
    assert s2["blocked"]["benefit_amount"] == 1 and s2["before"]["benefit_amount"]["fab"] == 1, s2["before"]["benefit_amount"]
    # 지어냄: 정답이 '없음'인 칸에, 어느 칸에도 없는 원문 부분을 근거로 항목을 넣는다
    target = next(g for g in golds if not g["pre_submit"] and "pre_submit" not in g["unsure"])
    hay = val.haystack(raws[target["id"]])
    taken = set().union(*[reg for _, reg in all_gold_regions(val.as_output(target), hay)])
    raw_text = gold.ai_input(raws[target["id"]].get("support_content")) or gold.ai_input(raws[target["id"]].get("description"))
    piece = next(line.strip() for line in raw_text.split("\n")
                 if len(gold.squeeze(line)) >= 8 and not (val.region([line], hay) & taken))
    broken2 = copy.deepcopy(perfect)
    broken2[target["id"]]["pre_submit"] = [{"evidence": [piece], "value": "원문 문장을 옮겼어요."}]
    s3 = score_model(broken2, golds, raws)
    assert s3["after"]["pre_submit"]["fab"] == 1, s3["after"]["pre_submit"]
    print("자체 시험 통과: 정답=정답 100% · 누락 1 · 통과 답 뒤집기 오답 1 · 금액 지어냄 검증기 차단 · 근거 밖 항목 지어냄 1")


def list_pass_mismatch(golds, raws):
    """같은 원문 부분 · 숫자 충돌 없음인데 통과 답이 글자로 다른 확인 질문 → 사람이 뜻을 비교해 adjudication 표에 적는다."""
    for m in val.MODELS:
        outs = {pid: o for pid, _, o in val.pilot_outputs(m)}
        for g in golds:
            if "check_question" in g["unsure"]:
                continue
            hay = val.haystack(raws[g["id"]])
            gi = items_of(val.as_output(g), "check_question", hay)
            for a in items_of(outs[g["id"]], "check_question", hay):
                for x in gi:
                    if val.overlaps(a["region"], x["region"]) and not numbers_conflict(a, x) and a["pass"] != x["pass"]:
                        print(f"{g['id']}\t{m}\t{a['value']}\t{a['pass']}\t{x['value']}\t{x['pass']}")


# ---------------------------------------------------------------- 보고서

def table(res, view):
    head = ["칸", "구분", "정답 항목(표본)", "AI 항목", "정답", "오답", "부분", "칸 다름", "근거 밖", "누락",
            "정밀도", "재현율", "지어냄", "차단", "확인 필요"]
    lines = ["| " + " | ".join(head) + " |", "|" + "---|" * len(head)]
    for u in val.UNITS:
        s = res[view][u]
        lines.append("| " + " | ".join(str(x) for x in [
            LABEL[u], "핵심" if u in CORE else "보조", res["sample"][u], s["shown"], s["correct"], s["wrong"], s["partial"],
            s["misplaced"], s["outside"], s["gold"] - s["covered"], pct(ratio(s["correct"], s["shown"])),
            pct(ratio(s["covered"], s["gold"])), s["fab"], res["blocked"][u] if view == "after" else "—", res["unsure"][u]]) + " |")
    return lines


def configure(argv):
    """--pilot-dir · --out 으로 입력 · 출력 폴더만 바꾼다. 채점 정의 · 기준값(RULE · MIN_SAMPLE)은 그대로."""
    global OUT_DIR, REPORT
    def opt(name):
        return argv[argv.index(name) + 1] if name in argv else None
    pilot_dir = opt("--pilot-dir")
    out = opt("--out")
    if pilot_dir:
        val.PILOT_DIR = ROOT / pilot_dir
    if out:
        OUT_DIR = ROOT / out
        REPORT = OUT_DIR / "report.md"
        EXTRA_ADJUDICATION.append(OUT_DIR / "adjudication.tsv")
    # 비용(4순위): 입력 폴더 summary.txt 의 '1회 표준 $x' — 12/14 결정으로 전체 배치는 동기 호출(표준 가격)
    summary = val.PILOT_DIR / "summary.txt"
    if pilot_dir and summary.exists():
        model = None
        for line in summary.read_text(encoding="utf-8").splitlines():
            m = re.match(r"== (\S+) ==", line)
            if m:
                model = m.group(1)
            m = re.search(r"1회 표준 \$([0-9.]+)", line)
            if m and model:
                BATCH_COST[model] = float(m.group(1))


def prompt_version():
    try:
        return json.loads((val.PILOT_DIR / f"{val.MODELS[0]}.json").read_text(encoding="utf-8")).get("prompt_version", "?")
    except FileNotFoundError:
        return "?"


def main():
    configure(sys.argv)
    data = json.loads(val.GOLD.read_text(encoding="utf-8"))
    golds = [g for g in data["policies"] if g["set"] == "gold"]
    raws = val.read_raws()
    if "--self-test" in sys.argv:
        self_test(golds, raws)
        return
    load_adjudication()
    if "--pass-mismatch" in sys.argv:
        list_pass_mismatch(golds, raws)
        return
    results, summary = {}, []
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for m in val.MODELS:
        outs = {pid: o for pid, pset, o in val.pilot_outputs(m)}
        res = score_model(outs, golds, raws)
        results[m] = res
        on = {u: d040(u, res["after"][u], res["sample"][u]) for u in val.UNITS}
        res["d040"] = on
        tot_shown = sum(res["after"][u]["shown"] for u in val.UNITS)
        tot_ok = sum(res["after"][u]["correct"] for u in val.UNITS)
        fab = sum(res["after"][u]["fab"] for u in val.UNITS)
        n_on = sum(1 for u in val.UNITS if on[u][0])
        summary.append((m, fab, n_on, ratio(tot_ok, tot_shown), BATCH_COST[m], tot_ok, tot_shown))
        with (OUT_DIR / f"items-{m}.tsv").open("w", encoding="utf-8") as f:
            f.write("id\t칸\t판정\tAI 문구\t정답 문구\n")
            for row in res["rows"]:
                f.write("\t".join(str(x).replace("\t", " ").replace("\n", " ") for x in row) + "\n")
    ranked = sorted(summary, key=lambda x: (x[1], -x[2], -(x[3] or 0), x[4]))
    pick = ranked[0][0]

    pv = prompt_version()
    L = [f"# 정답 세트 채점 — 칸별 정확도 · D-040 표시 기준 · D-043 모델 선택 (프롬프트 판 `{pv}`)", "",
         "> 자동 생성 파일 — `python3 scripts/guide-score.py`. 채점 정의 · 기준은 [`README.md`](README.md) · `docs/decisions.md` D-040.", "",
         f"- 입력: 정답 {len(golds)}개(`docs/guide-gold/gold-2026-12-11.json`) · 파일럿 추출(`{val.PILOT_DIR.relative_to(ROOT)}/{{모델}}.json`, 프롬프트 판 `{pv}`)",
         "- '검증기 후' 표가 D-040 판정의 기준이다(검증기를 통과한 칸만 화면에 나간다고 본다).", "",
         "## D-043 모델 선택", "",
         "| 모델 | 지어냄 합계 | D-040 통과 칸 | 전체 정밀도 | 전체 1회 비용 |", "|---|---|---|---|---|"]
    for m, fab, n_on, prec, cost, ok, shown in summary:
        L.append(f"| `{m}` | {fab} | {n_on}/13 | {pct(prec)} ({ok}/{shown}) | ${cost:.2f} |")
    L += ["", f"→ **선택: `{pick}`** (순서: 지어냄 합계 → 통과 칸 수 → 전체 정밀도 → 비용)", ""]
    L += ["## D-040 칸별 판정 (선택 모델 기준이 운영 스위치)", "",
          "| 칸 | 구분 | 기준 | " + " | ".join(f"`{m}`" for m in val.MODELS) + " |", "|---|---|---|" + "---|" * len(val.MODELS)]
    for u in val.UNITS:
        rule = RULE[u in CORE]
        crit = f"지어냄 ≤ {rule['fab_max']} · 정밀도 ≥ {rule['precision']:.0%}" + (f" · 재현율 ≥ {rule['recall']:.0%}" if rule["recall"] else "")
        cells = [("**AI 정리**" if results[m]["d040"][u][0] else "원문 그대로") + f" ({results[m]['d040'][u][1]})" for m in val.MODELS]
        L.append(f"| {LABEL[u]} | {'핵심' if u in CORE else '보조'} | {crit} | " + " | ".join(cells) + " |")
    for m in val.MODELS:
        L += ["", f"## `{m}` — 검증기 후 (D-040 기준)", ""] + table(results[m], "after")
        L += ["", f"### `{m}` — 검증기 전 (참고: 검증기 없이 다 보여 줬다면)", ""] + table(results[m], "before")
    L += ["", "## 읽는 법", "",
          "- 정답 항목(표본): 확인 필요 칸을 뺀 정답 항목 수. 5개 미만이면 표본 부족으로 '원문 그대로'.",
          "- 정밀도 = 정답 / AI 항목. 오답 · 부분 · 칸 다름 · 근거 밖은 모두 틀린 것으로 센다.",
          "- 재현율 = (정답 항목 − 누락) / 정답 항목. 차단된 칸의 정답 항목은 '원문 그대로'로 다 보이므로 분모에서 뺀다.",
          "- 지어냄 = 정답이 '없음'인 칸에 어느 칸의 정답과도 겹치지 않는 항목을 낸 정책 수.",
          "- 항목별 판정: `items-{모델}.tsv` (검증기 후 기준, 정답 · 오답 · 누락 · 칸 다름 · 근거 밖 · 지어냄)."]
    REPORT.write_text("\n".join(L) + "\n", encoding="utf-8")
    console = [f"{m}: 지어냄 {fab} · D-040 통과 {n_on}/13 · 전체 정밀도 {pct(prec)} ({ok}/{shown}) · 비용 ${cost:.2f}"
               for m, fab, n_on, prec, cost, ok, shown in summary]
    console.append(f"D-043 선택: {pick}")
    for m in val.MODELS:
        console.append(f"[{m}] " + " · ".join(f"{LABEL[u]} {'ON' if results[m]['d040'][u][0] else 'off'}" for u in val.UNITS))
    CONSOLE.parent.mkdir(exist_ok=True)
    CONSOLE.write_text("\n".join(console) + "\n", encoding="utf-8")
    print("\n".join(console))
    print(f"→ {REPORT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
