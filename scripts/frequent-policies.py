#!/usr/bin/env python3
"""문장 추천에 자주 나오는 정책 순위를 만든다 (자격 질문을 먼저 만들 정책 목록).

사용: python3 scripts/frequent-policies.py <out.tsv> [base-url]
 - 평가 문장 70개(gold · gold2)를 조건 6가지(원래 조건 + PROFILES)로 바꿔 관리 API(/api/v1/admin/sentence/trace)에 보낸다. 로컬 전용, 문장당 약 $0.0017.
 - 점수: 화면에 나옴 3 · AI 가 3점을 줌 1 · 2점을 줌 0.3 · AI 에 보낸 후보 0.02. 문장의 원래 조건은 2배로 센다.
 - 번호는 DB 마다 다르므로 출처 + 원본 번호로 적는다. 토큰은 .env 에서 읽고 출력하지 않는다.
"""
import collections
import concurrent.futures
import importlib.util
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
spec = importlib.util.spec_from_file_location("sentence_eval", os.path.join(ROOT, "scripts", "sentence-eval.py"))
ev = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ev)

PROFILES = [(25, "11", "0013003"), (30, "41", "0013001"), (22, "26", None), (33, "28", "0013003"), (27, "47", "0013001")]


def sentences():
    out = []
    for name in ("gold-2026-12-22.json", "gold2-dev.json", "gold2-test.json"):
        out += json.load(open(os.path.join(ROOT, "docs/sentence-score", name), encoding="utf-8"))["sentences"]
    return out


def main():
    base = sys.argv[2] if len(sys.argv) > 2 else "http://localhost:8080"
    tok = ev.token()
    jobs = []
    for s in sentences():
        jobs.append((s, 2))
        for age, sido, job in PROFILES:
            jobs.append(({"age": age, "sido": sido, "job": job, "sentence": s["sentence"]}, 1))
    score = collections.Counter()
    failed = 0
    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        for (s, weight), f in [(j, pool.submit(ev.trace, base, tok, j[0])) for j in jobs]:
            try:
                data = f.result()[0]
            except Exception as e:
                failed += 1
                print("실패:", type(e).__name__, e, file=sys.stderr)
                continue
            for i in data["response"]["items"]:
                score[i["policy"]["policyId"]] += 3 * weight
            for i in data["trace"].get("sent") or []:
                score[i] += 0.02 * weight
            for i, v in (data["trace"].get("scores") or {}).items():
                score[int(i)] += {3: 1, 2: 0.3}.get(v, 0) * weight
    ref = {v: k for k, v in ev.ids_by_ref().items()}
    titles = {r["i"]: r["t"] for r in ev.sql("SELECT JSON_OBJECT('i', id, 't', title) FROM policy")}
    ranked = [(i, v) for i, v in score.most_common() if v > 0 and i in ref]
    with open(sys.argv[1], "w", encoding="utf-8") as f:
        f.write("source\tpolicy_no\tscore\ttitle\n")
        for i, v in ranked:
            f.write("%s\t%s\t%.1f\t%s\n" % (*ref[i], v, titles[i].replace("\t", " ")))
    print("요청 %d건(실패 %d) · 정책 %d건" % (len(jobs), failed, len(ranked)))


if __name__ == "__main__":
    main()
