#!/usr/bin/env python3
"""문장으로 찾기 정밀도 측정: 정답 문장을 로컬 서버에 보내고 결과를 JSON 으로 남긴다 (D-052).

사용: python3 scripts/sentence-score.py <gold.json> <out.json> [base-url]
 - 검색 · 추천과 같은 IP 한도(1분 20번)에 걸리지 않게 3.1초 간격으로 보낸다.
 - 판정에 쓰도록 정책마다 한 줄 요약 · 지원 내용 앞부분을 로컬 DB(docker policy-mysql)에서 함께 읽는다.
"""
import json
import subprocess
import sys
import time
import urllib.request


def post(base, body):
    req = urllib.request.Request(base + "/api/v1/recommendations/sentence", data=json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json"}, method="POST")
    started = time.time()
    with urllib.request.urlopen(req, timeout=30) as r:
        data = json.loads(r.read())
    return data, int((time.time() - started) * 1000)


def details(ids):
    if not ids:
        return {}
    sql = ("SELECT p.id, IFNULL(n.summary,''), REPLACE(REPLACE(LEFT(IFNULL(p.support_content,''),200),'\\n',' '),'\\t',' '), "
           "IFNULL((SELECT GROUP_CONCAT(need_tag) FROM policy_need_tag t WHERE t.policy_id=p.id),'') "
           "FROM policy p LEFT JOIN policy_need n ON n.policy_id=p.id WHERE p.id IN (%s)" % ",".join(str(int(i)) for i in ids))
    out = subprocess.run(["docker", "exec", "-i", "policy-mysql", "sh", "-c",
                          'mysql --default-character-set=utf8mb4 -N -B -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null'],
                         input=sql, capture_output=True, text=True, check=True).stdout
    rows = {}
    for line in out.splitlines():
        c = line.split("\t")
        rows[int(c[0])] = {"summary": c[1], "support": c[2], "policyTags": c[3]}
    return rows


def main():
    gold, out = sys.argv[1], sys.argv[2]
    base = sys.argv[3] if len(sys.argv) > 3 else "http://localhost:8080"
    results = []
    for i, s in enumerate(json.load(open(gold, encoding="utf-8"))["sentences"]):
        if i > 0:
            time.sleep(3.1)
        body = {"age": s["age"], "sido": s["sido"], "sentence": s["sentence"]}
        if s.get("job"):
            body["job"] = s["job"]
        data, ms = post(base, body)
        extra = details([p["policy"]["policyId"] for p in data["items"]])
        items = [{"policyId": p["policy"]["policyId"], "title": p["policy"]["title"], "reason": p["reason"],
                  **extra.get(p["policy"]["policyId"], {})} for p in data["items"]]
        results.append({"no": s["no"], "sentence": s["sentence"], "need": s["need"], "expectEmpty": s.get("expect_empty", False),
                        "mode": data["mode"], "route": data["route"], "tagSource": data["tagSource"],
                        "tags": [t["code"] for t in data["tags"]], "candidates": data["candidates"], "ms": ms, "items": items})
        print(f'{s["no"]:>2} {data["mode"]:<4} {data["route"]:<9} {ms:>5}ms 후보 {data["candidates"]:>3} 결과 {len(items)} 태그 {",".join(t["code"] for t in data["tags"])}')
    json.dump({"gold": gold, "base": base, "results": results}, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
