-- 12/14 전체 가이드 배치 결과 확인 (D-039 · D-044). 운영 DB 에서 읽기만 한다.
-- 사용: bash scripts/guide-batch-check-server.sh (맥, 휴대폰 핫스팟)

-- 1. 실행 기록 (#1 시험 5건 · #2 전체)
SELECT id, status, started_at, finished_at, TIMESTAMPDIFF(MINUTE, started_at, finished_at) AS minutes,
       target_count, skipped_count, ready_count, failed_count, prompt_tokens, output_tokens, cost_usd
FROM guide_run ORDER BY id;

-- 2. 출처별 가이드 상태
SELECT p.source, g.status, COUNT(*) AS n
FROM guide g JOIN policy p ON p.id = g.policy_id
GROUP BY p.source, g.status ORDER BY p.source, g.status;

-- 3. 대상인데 가이드가 아직 없는 정책 (배치 이후 새로 들어온 정책 · 저장 실패)
SELECT p.source, COUNT(*) AS no_guide
FROM policy p LEFT JOIN guide g ON g.policy_id = p.id
WHERE p.active = TRUE AND p.hidden = FALSE AND COALESCE(p.max_age, 0) NOT BETWEEN 1 AND 17 AND g.id IS NULL
GROUP BY p.source;

-- 4. 실패 사유 상위
SELECT LEFT(fail_reason, 70) AS reason, COUNT(*) AS n FROM guide WHERE status = 'FAILED'
GROUP BY LEFT(fail_reason, 70) ORDER BY n DESC LIMIT 10;

-- 5. 칸별 판정 비율 (READY 가이드만)
SELECT f.field,
       ROUND(100 * AVG(f.status = 'PASS'), 1) AS pass_pct,
       ROUND(100 * AVG(f.status = 'EMPTY'), 1) AS empty_pct,
       ROUND(100 * AVG(f.status LIKE 'FAIL%'), 1) AS fail_pct
FROM guide_field f JOIN guide g ON g.id = f.guide_id
WHERE g.status = 'READY' GROUP BY f.field ORDER BY f.field;

-- 6. 실패 칸의 사유 상위 (프롬프트 · 검증기 개선 입력)
SELECT f.field, f.status, COUNT(*) AS n
FROM guide_field f JOIN guide g ON g.id = f.guide_id
WHERE g.status = 'READY' AND f.status LIKE 'FAIL%'
GROUP BY f.field, f.status ORDER BY n DESC LIMIT 15;

-- 7. 화면에 AI 문구로 나갈 칸 수 (PASS · 칸 스위치 켜짐 · 출처 스위치 켜짐)
SELECT f.field, COUNT(*) AS shown
FROM guide_field f
JOIN guide g ON g.id = f.guide_id
JOIN policy p ON p.id = g.policy_id
JOIN display_switch fs ON fs.scope = CONCAT('field:', f.field)
JOIN display_switch ss ON ss.scope = CONCAT('source:', p.source)
WHERE g.status = 'READY' AND f.status = 'PASS' AND fs.enabled = TRUE AND ss.enabled = TRUE
GROUP BY f.field;

-- 8. 서류 사전 연결률 (12/11 원문 기준 89.5%)
SELECT COUNT(*) AS documents, ROUND(100 * AVG(document_code IS NOT NULL), 1) AS linked_pct FROM guide_document;

-- 9. 민감 정책 · 기존 서버 즐겨찾기 (12/9: 12/14 측정 뒤 처리 방법 결정)
SELECT p.source, COUNT(*) AS sensitive_active FROM policy p WHERE p.is_sensitive = TRUE AND p.active = TRUE GROUP BY p.source;
SELECT COUNT(*) AS favorite_rows, COUNT(DISTINCT f.member_id) AS members
FROM member_favorite f JOIN policy p ON p.id = f.policy_id WHERE p.is_sensitive = TRUE;
