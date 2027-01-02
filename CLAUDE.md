# 찾아가(chajaga.com) — Claude Code 공용 지침

리포를 읽어서 알 수 있는 구조 · 파일 배치는 적지 않는다. 여기에는 코드만 봐서는 모르는 것만 둔다.
개인 설정은 각자 `CLAUDE.local.md`(gitignore)에 둔다.

## 확인 명령
- 전체 테스트: `docker compose up -d` 후 `./gradlew test` — `@SpringBootTest`가 로컬 MySQL을 쓴다. DB가 꺼져 있으면 수백 개가 연결 실패로 떨어진다(코드 문제 아님).
- 테스트 하나: `./gradlew test --tests '*ApplySiteMigrationTest'`
- 운영 상태: `curl -s https://chajaga.com/health` — 버전 = 배포된 머지 커밋.
- 작업이 끝났다고 할 때는 실행한 명령과 출력을 증거로 보여 준다.

## 작업 흐름
- 일 단위 = GitHub 이슈 1개. 브랜치 `feature/<이슈번호>-<짧은-이름>` (수정은 `fix/`, 문서는 `docs/`).
- 구현 순서: 이슈 읽기 → 계획(바꿀 파일 · 테스트) → 구현 → 테스트 통과 → diff 요약.
- 커밋 메시지: `feat|fix|docs|refactor|test|chore(범위): 한국어 요약` + 본문에 이유 · 수치, 마지막 줄 `Refs #이슈`. PR 본문에는 `Closes #이슈`(머지되면 이슈가 닫힘).
- PR은 `.github/pull_request_template.md` 형식. `main`은 PR + CI(`build`) 통과로만 머지한다.
- 언어: 이슈, PR 제목과 본문, 커밋 요약, 나에게 하는 답은 한국어로 쓴다. feat 같은 종류 이름, 코드, 파일 이름, 명령, 오류 메시지는 원문 그대로 둔다. Dependabot이 만든 제목은 고치지 않는다.

## 코드만 봐서는 모르는 규칙
- Flyway: 운영에 들어간 V 파일은 절대 고치지 않는다 → 새 V 파일. MySQL DDL은 롤백되지 않아 실패 행이 `flyway_schema_history`에 남으면 다음 실행을 막는다. 칸 이름에 MySQL 예약어 금지(12/14 `SENSITIVE` 사고).
- 신청 사이트 템플릿 원본은 `docs/guide-dictionary/apply-sites.tsv`. 바꾸면 `python3 scripts/apply-site-sql.py`로 새 V 파일을 만든다(V18 수정 금지). `ApplySiteMigrationTest`가 DB = TSV를 확인한다.
- AI(Gemini)는 관리 API 배치에서만 호출한다. 사용자 요청 처리 중 호출은 '문장으로 찾기'(`SentenceSearchService`) 한 곳만 예외 — 문장은 가린 뒤 보내고 저장 · 로그 금지, 5초 넘으면 서버 규칙 결과로 대체, 건강 낱말은 보내지 않음(D-052). 다른 곳에 새로 붙이지 않는다.
- `policy.is_sensitive` 정책은 여정 · 즐겨찾기를 서버에 저장하지 않는다(D-041 ④). 서비스 대상은 만 18세 이상(D-041 ①).
- 가이드 칸은 정답 세트 채점 기준(D-040 · D-044)으로만 화면에 켠다. 검증기 통과율이 높다는 이유로 켜지 않는다.
- 설계 결정은 `docs/decisions.md`에 표 한 행으로 남긴다(다음 번호 D-097). 운영에서 확인한 수치는 `docs/operations-log.md`(최신이 위), 가이드 파이프라인은 `docs/guide-pipeline.md`, AI 비용은 `docs/ai-cost.md`(유료 배치를 돌리면 한 줄 추가).
