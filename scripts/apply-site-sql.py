#!/usr/bin/env python3
"""신청 사이트 템플릿 TSV → Flyway 초기 데이터 SQL (12/14분 · 12/21 실행, D-045).

원본은 docs/guide-dictionary/apply-sites.tsv 하나다. 템플릿을 고치면 TSV 를 고친 뒤 이 스크립트로
새 V 파일을 만든다(이미 운영에 들어간 V 파일은 Flyway 체크섬 때문에 고치지 않는다).

사용 (맥, 리포 맨 위):
  python3 scripts/apply-site-sql.py > /tmp/seed.sql            # 화면으로 확인
  python3 scripts/apply-site-sql.py --migration V18__apply_site.sql   # V18 처음 만들 때만

- checked 칸에 날짜(예: 12/14)가 있으면 reviewed_at = 2026-MM-DD, 비었으면 NULL(화면에 쓰지 않음).
- domains 는 '|' 로 여러 개 → apply_site_domain 한 행씩.
"""
import csv
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TSV = ROOT / "docs/guide-dictionary/apply-sites.tsv"
MIGRATION_DIR = ROOT / "src/main/resources/db/migration"
YEAR = 2026
LIMITS = {"code": 30, "name": 50, "login_hint": 300, "search_hint": 300, "common_cautions": 500}
ROLES = {"APPLY", "NOTICE_HUB", "INFO"}

HEADER = """-- V18: 신청 사이트 템플릿 — 도메인 자식 표 · 역할(role) · 초기 데이터 16개 (12/14분, 12/21 실행)
-- 결정: docs/decisions.md D-045. 원본: docs/guide-dictionary/apply-sites.tsv → scripts/apply-site-sql.py 로 생성.
--   이 파일을 손으로 고치지 않는다. 템플릿이 바뀌면 TSV 를 고치고 새 V 파일(UPDATE)을 만든다.
--
-- 1. 도메인을 자식 표로 옮긴다: 지역 청년포털은 도메인 10개(203자)라 V17 의 domain_pattern VARCHAR(100)에 안 들어간다.
--    '|' 로 이어 붙인 문자열 대신 1:N 표 — 도메인 하나가 한 사이트에만 속하는지(UNIQUE)를 DB 가 지킨다(9/4 콤마 문자열 실험과 같은 이유).
--    apply_site 는 V17 이후 비어 있고 domain_pattern 을 읽는 코드가 없어 DROP 이 안전하다.
-- 2. role: 화면 버튼 이름을 정한다. APPLY → '신청 사이트 열기' · NOTICE_HUB → '공고 보기' · INFO → '안내 보기'.
-- 3. 사이트 찾기 규칙(12/15 경로 판정에서 구현): 링크 호스트가 domain 과 같거나 '.' + domain 으로 끝나면 맞음,
--    여러 개가 맞으면 가장 긴 domain 이 이긴다(youth.seoul.go.kr > go.kr). 'evilbokjiro.go.kr' 는 bokjiro.go.kr 가 아님.

ALTER TABLE apply_site
    DROP COLUMN domain_pattern,
    ADD COLUMN role ENUM('APPLY','NOTICE_HUB','INFO') NOT NULL
        COMMENT 'APPLY: 그 사이트에서 신청 · NOTICE_HUB: 공고 모음(지원은 공고에 적힌 곳) · INFO: 안내만' AFTER name;

CREATE TABLE apply_site_domain (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    site_id BIGINT       NOT NULL,
    domain  VARCHAR(100) NOT NULL COMMENT '호스트 끝부분 일치(소문자, www 없이). 여러 사이트에 맞으면 가장 긴 domain 이 이김',
    PRIMARY KEY (id),
    UNIQUE KEY uk_apply_site_domain (domain),
    KEY idx_apply_site_domain_site (site_id),
    CONSTRAINT fk_apply_site_domain_site FOREIGN KEY (site_id) REFERENCES apply_site (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
"""


def q(value):
    if value is None or value == "":
        return "NULL"
    return "'" + value.replace("\\", "\\\\").replace("'", "''") + "'"


def reviewed(checked):
    m = re.search(r"(\d{1,2})/(\d{1,2})", checked or "")
    return f"'{YEAR}-{int(m.group(1)):02d}-{int(m.group(2)):02d}'" if m else "NULL"


def load():
    with open(TSV, encoding="utf-8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    seen = {}
    for r in rows:
        if r["role"] not in ROLES:
            sys.exit(f"{r['code']}: role '{r['role']}' 은 {sorted(ROLES)} 중 하나여야 함")
        for col, limit in LIMITS.items():
            if len(r[col] or "") > limit:
                sys.exit(f"{r['code']}: {col} {len(r[col])}자 > {limit}자")
        for d in r["domains"].split("|"):
            d = d.strip().lower()
            if not d or len(d) > 100 or d.startswith("www."):
                sys.exit(f"{r['code']}: 도메인 '{d}' 이 비었거나 100자 초과이거나 www. 로 시작")
            if d in seen:
                sys.exit(f"도메인 '{d}' 이 {seen[d]} · {r['code']} 둘에 있음")
            seen[d] = r["code"]
    return rows


def seed_sql(rows):
    out = ["INSERT INTO apply_site (code, name, role, login_hint, search_hint, common_cautions, reviewed_at) VALUES"]
    values = [f"    ({q(r['code'])}, {q(r['name'])}, {q(r['role'])}, {q(r['login_hint'])}, {q(r['search_hint'])}, "
              f"{q(r['common_cautions'])}, {reviewed(r['checked'])})" for r in rows]
    out.append(",\n".join(values) + ";")
    out.append("")
    out.append("INSERT INTO apply_site_domain (site_id, domain)")
    selects = []
    for r in rows:
        for d in r["domains"].split("|"):
            selects.append(f"    SELECT id, {q(d.strip().lower())} FROM apply_site WHERE code = {q(r['code'])}")
    out.append("\n    UNION ALL\n".join(selects) + ";")
    return "\n".join(out) + "\n"


def main():
    rows = load()
    body = seed_sql(rows)
    if len(sys.argv) == 3 and sys.argv[1] == "--migration":
        path = MIGRATION_DIR / sys.argv[2]
        path.write_text(HEADER + "\n-- 4. 초기 데이터 (TSV 순서 그대로)\n" + body, encoding="utf-8")
        reviewed_n = sum(1 for r in rows if reviewed(r["checked"]) != "NULL")
        domains_n = sum(len(r["domains"].split("|")) for r in rows)
        print(f"{path.relative_to(ROOT)}: 사이트 {len(rows)} · 도메인 {domains_n} · 확인됨 {reviewed_n}", file=sys.stderr)
    else:
        sys.stdout.write(body)


if __name__ == "__main__":
    main()
