#!/usr/bin/env bash
# 운영 AI 배치 비용을 실행 기록에서 뽑는다. 읽기만 한다. 결과를 docs/ai-cost.md 에 옮겨 적는다.
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/ai-cost-server.sh   (약 5초)
#   1. 달 · 배치별 합계  2. 최근 14일 실행. 금액은 토큰 × 표준 가격으로 계산한 추정이고 청구서가 아니다.
#   문장 검색 비용은 DB 에 없다(로그에 토큰 수만 남음).
set -euo pipefail
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
sql() { printf '%s\n' "$1" | ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -t \"\$MYSQL_DATABASE\"'"; }

COLS="started_at, status, ready_count, failed_count, prompt_tokens, output_tokens, cost_usd"
RUNS="(SELECT 'guide' AS batch, $COLS FROM guide_run UNION ALL SELECT 'need', $COLS FROM need_run
 UNION ALL SELECT 'card', $COLS FROM card_run UNION ALL SELECT 'question', $COLS FROM question_run) r"

echo "== 1. 달 · 배치별 합계"
sql "SELECT DATE_FORMAT(started_at, '%Y-%m') AS month, COALESCE(batch, '합계') AS batch, COUNT(*) AS runs, SUM(ready_count) AS made,
 SUM(failed_count) AS failed, SUM(cost_usd) AS usd FROM $RUNS GROUP BY DATE_FORMAT(started_at, '%Y-%m'), batch WITH ROLLUP;"
echo "== 2. 최근 14일"
sql "SELECT batch, $COLS FROM $RUNS WHERE started_at >= NOW() - INTERVAL 14 DAY ORDER BY started_at;"
