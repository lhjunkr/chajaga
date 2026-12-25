#!/usr/bin/env bash
# 로그인 회사별 설정이 켜짐 · 꺼짐 · 설정 오류 중 무엇인지 본다. 읽기만 한다. 키의 값은 화면에 나오지 않는다.
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/login-check.sh   (약 5초)
#   '켜짐'은 값이 모두 있고 모양이 맞다는 뜻이다. 회사가 받아 주는 값인지는 로그인해 봐야 안다(docs/login-setup.md 6장).
set -euo pipefail

ssh -i "$HOME/.ssh/oracle-app.key" ubuntu@161.33.139.178 'bash -s' <<'APP' | python3 -c '
import json, sys
text = sys.stdin.read()
try:
    rows = json.loads(text)
    assert isinstance(rows, list)
except Exception:
    sys.exit("상태를 받지 못했습니다. 앱이 떴는지(https://chajaga.com/health) 확인하고 1분 뒤 다시 해 보세요.")
for r in rows:
    print(r["name"].ljust(5), r["state"], ("— " + r["problem"]) if r["problem"] else "")
'
curl -s --max-time 10 localhost:8080/api/v1/admin/logins -H "X-Admin-Token: $(grep '^ADMIN_TOKEN=' ~/policy/.env | cut -d= -f2-)"
APP
