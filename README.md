# 찾아가 — 청년 정책 · 지원 공고 찾기

[![CI](https://github.com/lhjunkr/chajaga/actions/workflows/ci.yml/badge.svg)](https://github.com/lhjunkr/chajaga/actions/workflows/ci.yml)

나이 · 사는 지역 · 취업 상태를 넣으면 청년 정책과 지원 공고 가운데 **나에게 해당될 수 있는 것**을 추천하고, 자격 확인부터 신청까지 한 단계씩 안내하는 서비스입니다.

**https://chajaga.com** (2026-09-15 공개 · 운영 중)

| 핵심 숫자 | 값 | 출처 |
|---|---|---|
| 처음 방문 응답 (p50) | 1.17초 → **0.35초** | [performance](docs/performance.md) (11/22) |
| 동시 5명 처리량 | 초당 1.37건 → **10.5건** (7.7배) | [performance](docs/performance.md) (11/22) |
| 처리하는 정책 · 공고 | 공공 출처 5곳 · 활성 **5,009건** · 매일 새벽 자동 갱신 | [operations-log](docs/operations-log.md) (12/22) |
| 자동 테스트 | **812개** 통과 (실제 MySQL) | [PR #220](https://github.com/lhjunkr/chajaga/pull/220) (12/25) · [CI](https://github.com/lhjunkr/chajaga/actions/workflows/ci.yml) |

> 자격을 판정하지 않습니다. 후보를 좁혀 줄 뿐이며, 최종 자격은 각 정책의 신청처에서 확인해야 합니다.

## 개발 방식

- **내가 한 일** — 문제 정의: 직접 써 보고 서비스의 중심을 검색에서 신청 안내로 바꿈([D-039](docs/decisions.md)) · 설계 선택: AI 문구를 화면에 켜는 기준을 채점 전에 정함(D-040), AI 배치 방식(D-044) · 운영: 서버 명령 실행, 휴대폰 · 로그인 · 메일 점검([12/7 기록](docs/operations-log.md))
- **AI 도구(Claude Code)가 한 일** — 코드 · 테스트 · 문서 초안 작성. 커밋의 `Co-Authored-By`와 PR에 표시했고, 표시가 없는 초기 커밋에도 AI가 쓴 코드가 있음([회고 4-1](docs/retrospective.md)). AI 결과의 정답 세트와 정확도 판정도 AI가 함([작성 경위](docs/guide-gold/README.md))
- **검수 방법** — PR마다 자동 테스트와 CI([ci.yml](.github/workflows/ci.yml), 9/21부터) · 실제 화면 확인([출시 전 점검표](docs/release-checklist.md)) · 결정마다 이유와 대가 기록([decisions](docs/decisions.md), 90건)
- **핵심 코드 검수** — 6곳을 정해 두고 직접 검수한 곳만 [code-review](docs/code-review.md)에 기록. 아직 검수한 곳 없음
- **[확인 필요]** 요구사항 작성과 배포(머지) 결정 — 이슈와 PR은 내 계정이지만 AI도 같은 계정을 써서 기록만으로는 구분되지 않음. 화면 개편은 머지까지 AI에 맡김([지시 기록](docs/design/handoff.md))

## 문제 해결 사례

**1. 짐작한 병목은 실제 원인의 2%였다** ([performance](docs/performance.md) · [D-027](docs/decisions.md))
- 문제 · 측정: 처음 방문한 사람의 검색이 1.17초. 실행 계획을 재니 병목으로 짐작한 나이 · 마감일 조건은 SQL의 2%, 지역 확인이 93%
- 선택지 → 결정: 쿼리 모양 변경 · 히스토그램 · 시도 단위 표를 조건 4개로 실험 → 기준(100ms)을 통과한 시도 단위 표를 채택하고, 긴 글 분리와 응답 압축을 하나씩 적용
- 결과: 0.35초, 동시 5명 처리량 7.7배. 고치기 전에 적은 예측과 실측을 나란히 기록

**2. URL 한 개 때문에 검색 결과가 0건이 됐다** ([사건 기록](docs/quality-check.md) · [D-019](docs/decisions.md))
- 문제 · 측정: 3,763건 정규화가 통째로 실패해 검색이 0건. 로그 저장과 롤백으로 복구한 뒤 재니 URL 1건(542자)이 칸(500자)을 넘음
- 선택지 → 결정: 한 건 때문에 전체를 버리기와 실패해도 계속 진행하기 사이에서, 실패한 정책만 건너뛰되 10건 또는 1%를 넘으면 전체를 되돌림
- 결과: 같은 날 3,763건 모두 적재, 실패 0. 뒤에 한 번에 많은 정책이 사라지면 멈추는 장치도 추가

**3. 직접 써 보니 결과가 많아 무엇을 신청할지 몰랐다** ([D-039](docs/decisions.md) · [guide-pipeline](docs/guide-pipeline.md))
- 문제 · 측정: 25세 · 서울 결과가 767건(12/7). 온통청년 4,000건 가운데 신청 주소가 있는 정책은 29.7%라 링크만으로는 신청까지 가지 못함
- 선택지 → 결정: 10 ~ 20건만 사람이 검수하기와 모든 정책에 AI 안내 붙이기 → 전체에 붙이고, 코드가 칸마다 근거 문장과 숫자를 검사해 통과하지 못하면 원문을 보임
- 결과: 추천에서 신청까지 단계로 안내하는 화면을 배포(12/22), 대상 5,042건 전부 안내 생성(12/21). 신청을 끝까지 마치는 비율은 아직 재지 않음([#115](https://github.com/lhjunkr/chajaga/issues/115))

## 문제와 해결

공공 데이터의 자격 조건은 바로 비교할 수 없는 모양입니다. 직접 수집해 잰 결과입니다.

- **지역** — 정책 하나에 시군구 코드가 콤마로 평균 55개
- **나이** — '제한 여부' 표시와 실제 값이 어긋남 (742건 중 172건)
- **소득** — 원 · 만원 단위가 섞이고, 35.7%는 기준이 글로만 적혀 있음
- **원본 API** — 정상 키로도 가끔 `400` · `403`

그래서 원본을 매일 수집해 비교할 수 있는 형태로 정규화하고, 나이 · 시도 · 취업 상태 · 소득으로 한 번에 좁힙니다. 원칙은 **판정하지 않고 좁힌다**입니다. 비교할 수 없는 조건은 빼지 않고 `판단불가` · '추가 자격 확인 필요'로 남깁니다. 받을 수 있는 정책을 잘못 빼는 것이 더 나쁘기 때문입니다.

→ 조건별 해결 방법: [설계 상세](docs/architecture.md#2-문제별-해결) · 측정 방법과 원문 대조: [quality-check](docs/quality-check.md)

## 주요 기능

- **조건 검색** — 나이 · 시도(필수), 취업 상태 · 연소득(선택). 소득은 `충족` / `미충족` / `판단불가`로 표시
- **좁혀 보기** — 분야 탭 · 세부 칩 · 결과 안 키워드 · 인기순 / 마감 임박순 · 마감 배지
- **주소로 공유** — 조건이 주소 `#` 뒤에 남아 새로고침 · 링크로 같은 결과 (서버로 보내지 않음)
- **정책 상세 페이지** `/p/{id}` — 카카오톡 미리보기 · 검색 노출(출처별)
- **즐겨찾기 · 마감일 캘린더**(.ics · Google 캘린더) — 로그인 없이 사용
- **카카오 로그인(선택)** — 회원번호만 받음 · 기기 사이 즐겨찾기 공유 · 탈퇴 즉시 삭제
- **주간 알림 메일** — 이중 확인 · 1클릭 수신거부
- **관리자 화면** — 수집 현황 · 수동 수집 · 의견 처리 · 정책 숨김

→ 기능별 동작: [설계 상세](docs/architecture.md#3-화면-기능) · API 전체: [api.md](docs/api.md)

## 아키텍처

```mermaid
flowchart LR
    user(["사용자"])
    apis["공공 API 5개<br/>온통청년 · 공공데이터포털 4개"]
    ext["카카오 로그인 · Resend 메일"]
    discord["디스코드 알림"]

    subgraph oci ["Oracle Cloud · VM 2대"]
        subgraph appvm ["앱 서버"]
            caddy["Caddy<br/>HTTPS"]
            app["Spring Boot<br/>화면 · API · 매일 갱신"]
        end
        subgraph dbvm ["DB 서버"]
            db[("MySQL 8.4")]
        end
    end

    gha["GitHub Actions<br/>테스트 → 이미지 → 배포"]
    b2[("외부 백업<br/>암호화 · 7일")]

    user -- "HTTPS" --> caddy --> app
    app -- "사설 IP" --> db
    app -- "수집" --> apis
    app --> ext
    app -- "실패 · 의견" --> discord
    db -- "매일 백업" --> b2
    gha -- "main 머지 시" --> app
```

- **앱 서버와 DB 서버를 분리** — 1GB 서버 한 대에 함께 올리면 한쪽 부하가 다른 쪽을 멈춤
- **외부 입구는 Caddy(80 · 443)뿐** — 앱 포트와 DB는 인터넷에 열지 않음
- **원본을 그대로 보관** — 규칙을 바꾸면 다시 수집하지 않고 정규화만 다시 돌림 (몇 번 돌려도 결과가 같음)

→ 구성 이유 · 데이터 흐름 · 전체 그림: [설계 상세](docs/architecture.md#4-아키텍처)

## 기술 스택

| 구분 | 기술 |
|---|---|
| 백엔드 | Java 21 · Spring Boot 4.1 · Spring Security 7(카카오 OAuth2) |
| 데이터 | MySQL 8.4 · Flyway(V1 ~ V26) · JdbcTemplate · Caffeine(결과 캐시) |
| 화면 | 정적 HTML + `fetch` · Thymeleaf(상세 페이지) |
| 외부 연동 | RestClient — 공공 API 5개 · Resend 메일 · 카카오 |
| 인프라 | Docker Compose · Caddy · Oracle Cloud VM 2대 · GitHub Actions(CI/CD) |
| 운영 | 디스코드 알림 · UptimeRobot · 매일 백업(두 서버 + 외부 저장소) |
| 테스트 | JUnit 5 · MockMvc · 실제 MySQL로 812개 |

## 측정으로 고친 것

**성능** — 사례 1의 단계별 수치입니다. ([performance](docs/performance.md))

| 항목 | Before | After |
|---|---|---|
| 처음 방문 응답 (p50) | 1.17초 | **0.35초** |
| 동시 5명 처리량 | 초당 1.37건 | **초당 10.5건** (7.7배) |
| 응답 크기 | 356KB | **28KB** |
| 같은 조건 재검색 (서버 안 p50) | 127ms | **4.5ms** (결과 캐시) |

**장애** — 로그 저장 → 되돌리기 → 원인 측정 → 수정 → 결정 기록 순서로 처리했습니다. ([사건 전체](docs/project-summary.md#4-사건과-대응))

- **10/30 정상 정책 30건 누락** — API 일시 오류로 끊긴 수집을 그대로 정규화 → '마지막으로 성공한 수집' 기준으로만 정규화 (D-017)
- **11/1 새벽 갱신 실패** — 일시적인 `403` → 화면은 전날 데이터로 계속 서비스 · 재시도 · 디스코드 알림 (D-022 · D-026)

## 핵심 설계 결정

| 결정 | 이유 | 기록 |
|---|---|---|
| 판정하지 않고 좁힌다 | 받을 수 있는 정책을 잘못 빼는 것이 더 나쁘다 | D-001 |
| 콤마 다중값을 연결 표로 | 콤마 문자열은 정확한 검색 · 집계 · 무결성 검사를 모두 잃는다 | [ADR-001](docs/adr/ADR-001.md) |
| 원본 보관 · 마지막 성공 수집 기준 정규화 | 다시 수집하지 않고 규칙만 바꿀 수 있고, 수집이 끊긴 날에도 정책이 빠지지 않는다 | D-008 · D-017 |
| 출처 5곳을 한 표에, 실패는 출처별로 | 화면 · 매칭은 한 표만 보고, 한 출처가 실패해도 다른 출처는 그대로다 | D-029 |
| 고치기 전에 재고, 예측을 먼저 적는다 | 짐작한 병목은 실제 원인의 2%였다 | D-027 |
| 필요한 정보만 받고, 쓰면 지운다 | 로그인은 회원번호만 · 비로그인 쿠키 0개 · 지운 데이터는 백업 포함 최대 7일 | D-031 · D-038 |

→ 결정 90건 전체와 근거: [decisions.md](docs/decisions.md) · 요약표: [설계 상세](docs/architecture.md#6-설계-결정-요약)

## 실행

준비물: JDK 21 · Docker · 온통청년 Open API 인증키

```bash
git clone https://github.com/lhjunkr/chajaga.git
cd chajaga
cp .env.example .env
docker compose up -d
./gradlew bootRun
```

`.env`에서 `change-me`로 된 값을 바꿉니다 — MySQL 비밀번호 2개 · `YOUTH_API_KEY`(온통청년 인증키) · `ADMIN_TOKEN`(아무 문자열) · `DATA_GO_KR_KEY`(나머지 4개 출처, 선택). 카카오 · 메일 키는 선택이며, 비우면 그 기능만 꺼집니다. 테스트는 `docker compose up -d` 상태에서 `./gradlew test`입니다.

→ 환경 변수 전체 · 첫 데이터 적재 · 배포 · 되돌리기: [deployment.md](docs/deployment.md)

## 한계와 다음 계획

- 학력 · 전공 등 특화 조건과 시군구 단위 매칭은 아직 하지 않음
- 앱이 한 대라 배포마다 40 ~ 50초 점검 화면이 나옴 → 사용자가 생기면 무중단 배포
- 동시 처리량이 초당 약 10.5건에서 DB 서버 CPU에 막힘 (같은 조건은 캐시로 초당 30건)
- '인기순'이 원본 조회수 기준이라, 조회수가 없는 공고형 4개 출처는 사실상 마감 임박순

→ 전체 목록과 다음 단계: [설계 상세](docs/architecture.md#7-현재-한계와-다음-계획)

## 문서

| 문서 | 내용 |
|---|---|
| [project-summary](docs/project-summary.md) | 한 장 요약 — 기능 · 수치 · 타임라인 · 사건 · 결정 |
| [architecture](docs/architecture.md) | 설계 상세 — 문제 · 기능 · 구조 · 결정 · 한계 |
| [decisions](docs/decisions.md) | 설계 결정 기록 D-001 ~ D-090 |
| [code-review](docs/code-review.md) | 핵심 코드 6곳의 직접 검수 기록 |
| [api](docs/api.md) | API 전체 · 요청 · 응답 예시 |
| [deployment](docs/deployment.md) | 로컬 실행 · 환경 변수 · 배포 |
| [mobile](docs/mobile.md) | 아이폰 · 안드로이드 앱 — 구조 · 빌드 · 설치 · 스토어 전에 남은 일 |
| [performance](docs/performance.md) | 성능 측정 · 원인 분석 · 개선 전후 |
| [quality-check](docs/quality-check.md) | 데이터 품질 측정 · 원문 대조 |
| [operations-log](docs/operations-log.md) | 운영 기록 · 출처별 데이터 규모 · 출시 전 점검 결과 |
| [ai-cost](docs/ai-cost.md) | AI 비용 기록 · 앞으로의 예상 비용 |
| [release-checklist](docs/release-checklist.md) | 출시 전 점검표 |
| [erd](docs/erd.md) · [ADR-001](docs/adr/ADR-001.md) | 테이블 설계 · 연결 표 근거 |
| [sources](docs/sources/) | 새 데이터원 필드 분포 측정 |
| [retrospective](docs/retrospective.md) | 회고 |
| [scripts](scripts/README.md) | 측정 · 점검 · 운영 스크립트 목록 |

## 데이터 출처

- 온통청년 청년정책 Open API (국무조정실 · 한국고용정보원)
- K-Startup 사업공고 조회서비스 (창업진흥원 · 공공데이터포털)
- 마이홈 공공주택 모집공고 조회 서비스 (국토교통부 · 공공데이터포털)
- 잡알리오 공공기관 채용정보 조회서비스 (재정경제부 · 공공데이터포털)
- 클린아이 잡플러스 지방공공기관 채용정보 조회서비스 (행정안전부 · 공공데이터포털)
