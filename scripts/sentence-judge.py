#!/usr/bin/env python3
"""문장으로 찾기 2판: 사람이 적은 틀림 목록(judge2-*.json)으로 맞는 비율을 센다.

사용: python3 scripts/sentence-judge.py <run.json> <judge.json>
judge.json 은 틀린 것만 적는다: {"wrong": {"문장번호": {"정책 id": ["NEED"|"TARGET", "이유"]}}}. 적지 않은 추천은 맞음.
  NEED = 필요를 직접 채우지 않음 · TARGET = 이 사람이 신청할 수 없는 대상(특정 대상 · 다른 지역 · 기관 · 취업 상태)
"""
import json
import sys


def main():
    run, judge = (json.load(open(p, encoding="utf-8")) for p in sys.argv[1:3])
    wrong = judge["wrong"]
    total = ok = first = with_items = target = 0
    for r in run["results"]:
        w = wrong.get(str(r["no"]), {})
        unknown = set(w) - {str(i["policyId"]) for i in r["items"]}
        if unknown:
            sys.exit(f'{r["no"]}번: 결과에 없는 정책을 채점했다 {unknown}')
        for n, i in enumerate(r["items"]):
            total += 1
            miss = w.get(str(i["policyId"]))
            ok += miss is None
            target += bool(miss and miss[0] == "TARGET")
            if n == 0:
                with_items += 1
                first += miss is None
    must = [m["stage"] for r in run["results"] for m in r["must"]]
    ms = sorted(r["ms"] for r in run["results"])
    print(f'추천이 맞는 비율 {ok}/{total} = {ok / total:.1%} · 1순위 {first}/{with_items} = {first / with_items:.1%} · '
          f'꼭 나와야 할 정책 {must.count("나옴")}/{len(must)} = {must.count("나옴") / len(must):.1%} · '
          f'받을 수 없는 대상 {target}건 · 지연 중앙값 {(ms[len(ms) // 2] + ms[(len(ms) - 1) // 2]) // 2}ms')


if __name__ == "__main__":
    main()
