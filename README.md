# 찾아가

[![CI](https://github.com/lhjunkr/chajaga/actions/workflows/ci.yml/badge.svg)](https://github.com/lhjunkr/chajaga/actions/workflows/ci.yml)

**내 상황에 맞는 지원을 찾아, 실제로 받을 수 있게 신청 끝까지 돕는 서비스입니다.**

정책을 소개하는 데서 끝나지 않습니다. 받을 수 있는지 확인하고, 서류를 챙기고, 신청을 마칠 때까지 단계마다 안내합니다.

<p>
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-437291?logo=openjdk&logoColor=white">
  <img alt="Spring Boot 4.1.1" src="https://img.shields.io/badge/Spring_Boot-4.1.1-6DB33F?logo=springboot&logoColor=white">
  <img alt="MySQL 8.4" src="https://img.shields.io/badge/MySQL-8.4-4479A1?logo=mysql&logoColor=white">
  <img alt="Docker" src="https://img.shields.io/badge/Docker-2496ED?logo=docker&logoColor=white">
  <img alt="GitHub Actions" src="https://img.shields.io/badge/GitHub_Actions-2088FF?logo=githubactions&logoColor=white">
  <img alt="Google Gemini" src="https://img.shields.io/badge/Google_Gemini-8E75B2?logo=googlegemini&logoColor=white">
  <img alt="Oracle Cloud" src="https://img.shields.io/badge/Oracle_Cloud-C74634">
</p>

**https://chajaga.com** (2026-09-15 첫 공개, 운영 중)

| 1. 내 정보 입력 | 2. 추천 (최대 3개) | 3. 신청 방법 |
|:---:|:---:|:---:|
| <img src="docs/images/screen-info.webp" width="240" alt="만 나이, 사는 곳, 취업 상태, 연소득을 넣는 화면"> | <img src="docs/images/screen-recommend.webp" width="240" alt="조건에 맞는 정책을 카드로 추천하는 화면"> | <img src="docs/images/screen-apply.webp" width="240" alt="신청 순서를 번호로 안내하는 화면"> |

## 핵심 숫자

| 항목 | 값 | 측정한 날 · 출처 |
|---|---|---|
| 첫 방문 검색 응답 (중앙값) | 1.17초 → **0.35초** | 11/10 → 11/22 · [performance](docs/performance.md) |
| 동시 5명 처리량 | 초당 1.37건 → **10.5건** | 11/10 → 11/22 · [performance](docs/performance.md) |
| 추천 대상 정책 · 공고 | 공공 데이터 5곳, **5,009건** (화면에 보이는 정책 중 만 17세 이하 전용 제외) | 12/22 · [operations-log](docs/operations-log.md) |
| 자동 테스트 | **812개** 통과 (실제 MySQL) | 12/26 · [CI](https://github.com/lhjunkr/chajaga/actions/workflows/ci.yml) |

## 동작 과정

<a href="docs/images/flow.png?raw=true">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/flow-dark.png">
  <img src="docs/images/flow.png" alt="동작 과정. 1 수집·정리: 매일 새벽 공공 데이터 5곳에서 받아 원본을 저장하고 정규화합니다. 2 AI 정리·검증: 새로 들어오거나 바뀐 정책만 Gemini로 정리하고 코드로 검증해 저장하며, 통과하지 못하면 원문을 보여 줍니다. 3 추천·신청: 조건으로 거르고 최대 3개를 추천한 뒤 자격 질문, 서류와 신청 안내, 신청 기록까지 이어집니다.">
</picture>
</a>

- **원본을 따로 보관합니다.** 정리하는 규칙을 바꿔도 다시 수집하지 않고 정규화만 다시 돌리면 됩니다.
- **다시 돌려도 결과가 같습니다.** 같은 정책은 고유 키로 덮어쓰고, 원문이 그대로면 AI를 다시 부르지 않습니다.
- **AI 결과를 코드로 검증합니다.** AI는 없는 금액이나 조건을 지어낼 수 있어서, 원문의 근거 · 숫자와 맞지 않는 값은 버립니다.

## 문제 해결 사례

**1. 짐작한 병목은 실제 원인의 2%였습니다** ([측정 기록](docs/performance.md))
- 문제: 검색이 느렸습니다. 나이 · 마감일 조건을 의심했지만 재 보니 SQL 시간의 2%였고, 지역 확인이 93%였습니다.
- 결정: 세 가지 방법을 실험해 기준(100ms)을 통과한 "시도 단위 표"를 골랐습니다. 긴 글 분리와 응답 압축도 하나씩 적용하고 쟀습니다.
- 결과: 가장 느린 조건의 SQL이 1,179ms에서 83ms로, 응답 크기가 356KB에서 28KB로 줄었습니다.

**2. 주소 하나 때문에 검색 결과가 0건이 됐습니다** ([사건 기록](docs/quality-check.md))
- 문제: 542자짜리 주소 1건이 500자 칸을 넘어 3,763건 정규화가 통째로 실패했습니다.
- 결정: 이전 버전으로 되돌린 뒤, 주소 칸을 500자에서 2,048자로 늘리고 실패한 정책만 건너뛰게 했습니다. 실패가 10건이나 1%를 넘으면 전체를 되돌립니다.
- 결과: 같은 날(10/30) 3,763건을 실패 없이 모두 넣었습니다.

**3. 직접 써 보니 결과가 많아 무엇을 신청할지 몰랐습니다** ([결정 D-039](docs/decisions.md))
- 문제: 25세 · 서울의 검색 결과가 767건(12/7)이었고, 온통청년 정책 중 신청 주소가 있는 것은 29.7%뿐이었습니다.
- 결정: 검색 목록 대신 추천에서 신청까지 안내하는 서비스로 바꾸고, AI가 정리한 내용은 코드로 검증하게 했습니다.
- 결과: 12/22에 첫 화면을 바꿔 배포했습니다. 신청을 끝까지 마치는 비율은 아직 재지 않았습니다([#115](https://github.com/lhjunkr/chajaga/issues/115)).

## 주요 기능

1. **추천과 문장으로 찾기**: 나이 · 사는 곳 · 취업 상태 · 연소득(선택)으로 추천합니다. 필요한 도움을 한 문장으로 적어도 됩니다.
2. **자격 질문**: 자격 조건을 하나씩 묻고, 답에 따라 신청할 수 있어 보이는지와 더 확인할 것을 알려 줍니다.
3. **서류와 신청 안내**: 준비할 서류, 신청 사이트, 신청 순서를 번호로 보여 줍니다.
4. **내 정보와 신청 기록**: 로그인 없이 브라우저에 저장합니다. 카카오로 로그인하면 다른 기기에서도 이어서 합니다.
5. **전체 보기**: 분야 · 키워드 · 마감일로 직접 찾고, 즐겨찾기와 새 정책 알림 메일을 쓸 수 있습니다.
6. **앱**: 아이폰 · 안드로이드 앱을 빌드해 시뮬레이터에서 확인했습니다. 스토어에는 아직 내지 않았습니다([mobile](docs/mobile.md)).

자격을 확정하지 않습니다. 최종 자격은 각 정책의 신청처가 정합니다.

## 웹과 앱 구조

<a href="docs/images/clients.png?raw=true">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/clients-dark.png">
  <img src="docs/images/clients.png" alt="웹과 앱 구조. 웹 브라우저, 아이폰 앱, 안드로이드 앱이 모두 chajaga.com 하나를 엽니다. 아이폰 앱은 Swift와 WKWebView로 앱 안에서 웹 화면을 열고, 안드로이드 앱은 TWA로 크롬이 주소창 없이 엽니다. 세 곳이 같은 화면과 API를 쓰고, 추천과 로그인은 Spring Boot 서버가 처리하며, 정책과 회원, 신청 기록은 MySQL에 저장합니다. 웹을 한 번 배포하면 두 앱의 화면도 함께 바뀝니다.">
</picture>
</a>

웹을 먼저 만들고, 그 웹을 여는 아이폰 · 안드로이드 앱을 더했습니다. 혼자 운영하면서 같은 기능을 세 번 만들지 않으려고 화면을 한 벌로 유지했습니다.

| 선택 | 얻은 것 | 감수한 것 |
|---|---|---|
| **앱 화면을 따로 만들지 않고 웹을 그대로 사용** | 웹만 배포하면 두 앱의 화면도 함께 바뀝니다. | 인터넷이 없으면 정책을 볼 수 없습니다. 웹을 옮긴 수준의 앱은 앱스토어 심사에서 거절될 수 있습니다. |
| **아이폰: WKWebView** | 신청 사이트, 새 창, 인터넷 끊김을 앱에서 직접 제어합니다. | 그 처리를 Swift로 직접 만들어야 합니다. 카카오톡으로 로그인하는 버튼이 나오지 않아 카카오계정으로 로그인합니다. |
| **안드로이드: TWA** | 로그인, 새 창, 인터넷 끊김을 크롬이 처리해 직접 쓴 앱 코드가 없습니다. | TWA를 지원하는 브라우저가 없으면 주소창이 보입니다. |

두 앱은 시뮬레이터와 에뮬레이터에서 확인했고, 스토어에는 아직 내지 않았습니다. 자세한 내용은 [mobile](docs/mobile.md)과 [결정 D-074 · D-075](docs/decisions.md)에 있습니다.

## 실행 환경

<a href="docs/images/runtime.png?raw=true">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/runtime-dark.png">
  <img src="docs/images/runtime.png" alt="실행 환경. GitHub Actions가 테스트, 이미지 만들기, 배포를 차례로 합니다. Oracle Cloud의 앱 서버에서 Caddy와 Spring Boot가, 비공개 DB 서버에서 MySQL이 돕니다. 앱은 공공 API, Gemini, 카카오 로그인, Resend 메일, Discord 알림을 쓰고, DB 서버는 암호화한 사본을 외부 저장소에 백업합니다.">
</picture>
</a>

- **앱과 DB를 나눴습니다.** 메모리 1GB 서버 한 대에 함께 두면 한쪽 부하가 다른 쪽까지 멈춥니다.
- **밖에서는 Caddy로만 들어옵니다.** HTTPS를 한곳에서 처리하고, 앱 포트와 DB는 인터넷에 열지 않습니다.
- **서버에서 빌드하지 않습니다.** GitHub Actions가 테스트한 이미지를 서버는 내려받기만 하고, 이전 이미지로 되돌릴 수 있습니다.

## 기술 스택

| 구분 | 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot 4.1.1, Spring Security(OAuth2 로그인), Spring Session JDBC |
| 데이터 | MySQL 8.4, Flyway, JdbcTemplate, Caffeine(검색 결과 캐시) |
| AI | Gemini API |
| 화면 | HTML · CSS · JavaScript(프레임워크 없음), Thymeleaf(정책 상세 페이지) |
| 앱 | Swift(WKWebView), Android Trusted Web Activity |
| 인프라 | Docker Compose, Caddy, GitHub Actions, Oracle Cloud |
| 테스트 | JUnit 5, MockMvc |

## 개발 방식

- **내가 한 일**: 문제 정의, 요구사항과 수정 방향 결정, 직접 써 보며 문제 찾기([D-039](docs/decisions.md)), AI 문구를 보여 줄 기준 결정([D-040](docs/decisions.md)), 배포와 운영([12/7 기록](docs/operations-log.md))
- **AI 도구(Claude Code)가 한 일**: 코드 · 테스트 · 문서 초안 작성. 커밋에 `Co-Authored-By`로 표시했고, 표시가 없는 초기 커밋에도 AI가 쓴 코드가 있습니다([회고 4-1](docs/retrospective.md)).
- **배포 결정**: 머지는 대부분 내가 결정했고, 화면 개편과 로그인 작업은 조건을 정해 AI에 맡겼습니다.
- **검수 방법**: 자동 테스트와 CI, 실제 화면 확인([점검표](docs/release-checklist.md)), 결정 기록([decisions](docs/decisions.md))

## 로컬 실행

JDK 21과 Docker가 필요합니다. 3306 · 8080 포트가 비어 있어야 합니다.

```bash
git clone https://github.com/lhjunkr/chajaga.git
cd chajaga
cp .env.example .env
docker compose up -d --wait
./gradlew bootRun
```

http://localhost:8080 이 열립니다. 처음에는 정책이 없습니다. `.env`의 `YOUTH_API_KEY`에 [온통청년](https://www.youthcenter.go.kr) Open API 인증키를 넣고 앱을 다시 켠 뒤, 다른 터미널에서 한 번 받아 옵니다(약 1분).

```bash
curl -X POST http://localhost:8080/api/v1/admin/refresh -H "X-Admin-Token: change-me"
```

전체 테스트는 MySQL을 켜 둔 상태에서 `./gradlew test`로 돌립니다. 나머지 키와 배포 방법은 [deployment](docs/deployment.md)에 있습니다.

## 더 볼 문서

- [architecture](docs/architecture.md): 문제별 해결 방법, 구조, 한계
- [decisions](docs/decisions.md): 설계 결정 91건과 이유
- [performance](docs/performance.md): 성능 측정과 개선 전후
- [guide-pipeline](docs/guide-pipeline.md): AI 신청 안내의 측정과 검증
- [operations-log](docs/operations-log.md): 배포 · 장애 · 운영 기록

## 데이터 출처

온통청년(국무조정실 · 한국고용정보원), K-Startup(창업진흥원), 마이홈(국토교통부), 잡알리오(재정경제부), 클린아이 잡플러스(행정안전부)의 공개 API를 씁니다.
**찾아가는 정부 기관이 아니며**, 개인이 만든 비영리 서비스입니다.
