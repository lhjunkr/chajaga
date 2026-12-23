#!/usr/bin/env python3
"""문장으로 찾기 평가 2판: 단계별로 '꼭 나와야 할 정책'이 어디서 빠졌는지까지 남긴다 (D-054).

사용: python3 scripts/sentence-eval.py <gold2-*.json> <out.json> [base-url] [--quiet]
 - 관리 API(/api/v1/admin/sentence/trace)를 쓴다. 토큰은 .env 의 ADMIN_TOKEN 을 읽는다(출력하지 않음).
 - 자격 = 매칭을 통과했는가 · 후보 = 원하는 것과 맞아 후보에 들었는가 · 보냄 = AI 에 보낸 목록에 있는가 · 결과 = 화면에 나왔는가
 - --quiet: 문장별 결과를 화면에 찍지 않는다(최종 시험용).
"""
import json
import os
import statistics
import subprocess
import sys
import time
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def token():
    for line in open(os.path.join(ROOT, ".env"), encoding="utf-8"):
        if line.startswith("ADMIN_TOKEN="):
            return line.split("=", 1)[1].strip()
    raise SystemExit(".env 에 ADMIN_TOKEN 이 없습니다")


def sql(query):
    out = subprocess.run(["docker", "exec", "-i", "policy-mysql", "sh", "-c",
                          'mysql --default-character-set=utf8mb4 -N -r -B -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null'],
                         input=query, capture_output=True, text=True, check=True).stdout
    return [json.loads(line) for line in out.splitlines() if line.strip()]


def ids_by_ref():
    return {(r["s"], r["n"]): r["i"] for r in sql("SELECT JSON_OBJECT('s',source,'n',policy_no,'i',id) FROM policy")}


def trace(base, tok, s):
    body = {"age": s["age"], "sido": s["sido"], "sentence": s["sentence"]}
    if s.get("job"):
        body["job"] = s["job"]
    req = urllib.request.Request(base + "/api/v1/admin/sentence/trace", data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", "X-Admin-Token": tok})
    started = time.time()
    with urllib.request.urlopen(req, timeout=30) as r:
        data = json.loads(r.read())
    return data, int((time.time() - started) * 1000)


def stage(group, t, ref):
    """묶음에서 가장 멀리 간 정책의 단계. 자격 → 후보 → 보냄 → 결과"""
    ids = {ref[(p["source"], p["no"])] for p in group["anyOf"] if (p["source"], p["no"]) in ref}
    for name in ("shown", "sent", "candidates", "excluded", "eligible"):
        if ids & set(t.get(name) or []):
            return {"shown": "나옴", "sent": "고르기에서 빠짐", "candidates": "보내기 전에 잘림", "excluded": "대상으로 빠짐",
                    "eligible": "후보에서 빠짐"}[name]
    return "자격에서 빠짐"


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    quiet = "--quiet" in sys.argv
    gold, out = args[0], args[1]
    base = args[2] if len(args) > 2 else "http://localhost:8080"
    tok, ref, results = token(), ids_by_ref(), []
    for s in json.load(open(gold, encoding="utf-8"))["sentences"]:
        data, ms = trace(base, tok, s)
        r, t = data["response"], data["trace"]
        items = [{"policyId": p["policy"]["policyId"], "title": p["policy"]["title"], "org": p["policy"]["org"],
                  "reason": p["reason"], "card": p["policy"].get("card")} for p in r["items"]]
        t = dict(t, shown=[i["policyId"] for i in items])
        must = [{"label": g["label"], "stage": stage(g, t, ref)} for g in s["must"]]
        results.append({"no": s["no"], "sentence": s["sentence"], "need": s["need"], "expectEmpty": s.get("expect_empty", False),
                        "mode": r["mode"], "near": r.get("near", False), "route": r["route"], "wants": r["tags"], "ms": ms, "eligible": len(t["eligible"]),
                        "candidates": len(t["candidates"]), "sent": len(t["sent"]), "excluded": (r.get("excluded") or {}).get("count", 0),
                        "scores": t.get("scores"), "situations": t.get("situations"), "mentioned": t.get("mentioned"), "items": items, "must": must})
        if not quiet:
            print(f'{s["no"]:>2} {ms:>5}ms {r["mode"]:<4} 후보 {len(t["candidates"]):>3} 보냄 {len(t["sent"]):>3} | {s["sentence"]}')
            for i in items:
                print("      ·", i["title"][:44], "|", i["reason"])
            for m in must:
                if m["stage"] != "나옴":
                    print("      ✗", m["label"][:44], "→", m["stage"])
    summary(results)
    json.dump({"gold": os.path.basename(gold), "results": results}, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


def summary(results):
    stages = [m["stage"] for r in results for m in r["must"]]
    total = len(stages)
    print("\n꼭 나와야 할 정책 %d묶음:" % total, " · ".join(f"{k} {stages.count(k)}" for k in
          ("나옴", "자격에서 빠짐", "대상으로 빠짐", "후보에서 빠짐", "보내기 전에 잘림", "고르기에서 빠짐")))
    near = [r for r in results if r["near"]]
    print("딱 맞는 추천 %d문장 %d건 · 가까운 정책 %d문장 %d건 · 0건 %d문장" % (
          sum(bool(r["items"]) and not r["near"] for r in results), sum(len(r["items"]) for r in results if not r["near"]),
          len(near), sum(len(r["items"]) for r in near), sum(not r["items"] for r in results)))
    ms = sorted(r["ms"] for r in results)
    print("추천 %d건 · 지연 중앙값 %dms · 최대 %dms · AI 대체 %d건" % (sum(len(r["items"]) for r in results), statistics.median(ms),
          ms[-1], sum(r["mode"] != "AI" for r in results)))


if __name__ == "__main__":
    main()
