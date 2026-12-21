#!/usr/bin/env bash
# 12/14 전체 가이드 배치 결과 확인 (D-039 · D-044). 운영 DB 에서 읽기만 한다.
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/guide-batch-check-server.sh
#   결과는 화면과 build/guide-batch-check.txt 에 남는다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/guide-batch-check.txt
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
echo "== 가이드 배치 결과 ($(TZ=Asia/Seoul date '+%Y-%m-%d %H:%M'))" | tee "$OUT"
ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -t \"\$MYSQL_DATABASE\"'" \
    < scripts/guide-batch-check.sql 2>&1 | tee -a "$OUT"
echo "끝 — $OUT"
