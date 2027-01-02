# API

운영 주소는 `https://chajaga.com`입니다. 화면이 쓰는 공개 API와 로그인 · 관리용(ADMIN) API를 모두 적었습니다. [README로 돌아가기](../README.md)

| 메서드 | 경로 | 설명 |
|---|---|---|
| `GET` | `/health` | 상태 확인 · 실행 중인 버전(커밋 7자리) |
| `GET` | `/api/v1/regions/sido` | 시도 코드 · 이름 목록 |
| `GET` | `/api/v1/job-statuses` | 취업 상태 코드 · 이름 목록 |
| `GET` | `/api/v1/categories` | 분야 탭 · 세부 칩 목록 |
| `GET` | `/api/v1/data-status` | 정책 정보 기준 시각 (마지막으로 성공한 수집의 시작 시각) |
| `POST` | `/api/v1/policies/match` | 조건에 맞는 정책 매칭 (목록, 긴 글 제외). 같은 결과가 나오는 조건의 두 번째 검색부터는 DB 없이 응답(결과 캐시, 정규화가 끝나면 비움) |
| `GET` | `/api/v1/recommendations?age=&sido=&income=&job=&purpose=` | 추천 3개 `{candidates, items, excluded}` — 순위 · 확인할 것 · 마감 임박 · 신청 경로(SITE · GUIDE · TEXT) · 중복 주의. `age` · `sido` 필수, `purpose`는 탭 코드. 생략하면 전체 분야에서 고르되 채용 공고(분야가 모두 `recruit.`)는 빼고, 그래서 0건이면 넣는다(D-095). `items[].card` = 한 줄 요약 · 받는 것 · 금액 · 기간 · 대상 · `targetCheck`(대상 확인 필요), `excluded` = 신청 대상이 달라 뺀 정책 `{count, items}`(카드가 준비되기 전에는 둘 다 비어 있음). 횟수 제한은 검색과 합쳐서 셈 (D-046 · D-054) |
| `POST` | `/api/v1/recommendations/sentence` | 문장으로 찾기 `{age, sido, income?, job?, sentence}` → `{mode, route, tagSource, tags, candidates, items:[{policy, reason}], near, excluded:{count, items}}`. `near=true`면 딱 맞는 정책이 없어 가까운 정책을 고른 것이고, 그것도 없으면 `items`가 빈다(D-065 · D-070). 문장(2~200자)은 저장 · 로그하지 않고 가린 뒤 Gemini로 보냄. 5초 안에 AI가 끝나지 않으면 태그 결과(`mode=TAGS`). 건강 낱말은 AI로 보내지 않음(`route=SENSITIVE`). 하루 AI 500건이 넘으면 낱말 규칙(`route=QUOTA`). 횟수 제한은 검색과 합쳐서 셈 (D-052 · D-054) |
| `GET` | `/api/v1/policies/{id}` | 정책 하나의 지원 내용. 같은 IP에서 1분에 30번까지(넘으면 `429`) |
| `POST` | `/api/v1/feedback` | 의견 보내기 (`message` 필수, `email` · `consent` 선택) |
| `GET` | `/api/v1/subscriptions/available` | 알림 구독을 받을 수 있는가 `{available}` — 서버에 메일 발송 키가 없으면 `false`(화면은 '알림 받기'를 숨김) (D-032) |
| `POST` | `/api/v1/subscriptions` | 알림 구독 신청 `{email, age, sido, income?, job?, consent}` → `202`. 확인 메일만 보내고 아직 구독은 아님. 같은 IP 10분 3번 · 같은 주소 10분 1통 |
| `POST` | `/api/v1/subscriptions/confirm` | 확인 메일 링크의 토큰으로 구독 시작 `{token}` → `200` · 없음/이미 씀 `404` · 24시간 지남 `410` |
| `POST` | `/api/v1/subscriptions/unsubscribe?t=토큰` | 수신거부(1클릭) — 그 주소의 구독 · 신청을 모두 삭제 `200`(이미 해지돼도 `200`). 메일 앱의 '구독 취소' 버튼(RFC 8058 `List-Unsubscribe-Post`)과 수신거부 페이지가 부름 |
| `POST` | `/api/v1/usage/tab?code=housing` | 탭 · 칩을 누른 횟수에 1 더하기 (화면이 보냄, `204`). 화면에 있는 코드만 받음 |
| `GET` | `/api/v1/policies/{id}/coach` | 고른 정책의 신청 안내: 조건 · 신청 경로 · `ai`(표시 기준을 넘은 칸만) · `documents` · `original`(원문). `questions`(자격 질문 · 직접 확인할 문장, 없거나 원문이 바뀌었으면 `null`) · `medianIncome`. 질문의 답은 받지 않음(D-055). 원본에서 내려간 정책도 주고 `gone=true`로 알림, 숨긴 정책은 `404`(D-096). 상세 조회와 합쳐 1분 30번 (D-050) |
| `POST` | `/api/v1/usage/journey?step=MOVED` | 여정 단계 도달 · 막힘(`BLOCKED.LOGIN` 등) 횟수에 1 더하기(비회원 포함, `204`). 정책 번호는 받지 않음 (D-048) |
| `GET` | `/api/v1/me` | 로그인 상태 `{loginAvailable, loginProviders, loggedIn}` — `loginProviders`는 켜진 로그인 회사(지금은 `kakao`). 로그인했을 때만 로그인한 회사(`provider`)와 CSRF 토큰(`csrfHeader` · `csrfToken`)을 함께 줌. 비로그인에게는 세션 · 쿠키를 만들지 않음 (D-031) |
| `GET` | `/oauth2/authorization/{kakao · naver · google · apple}` | 로그인 시작(그 회사로 `302`). 켜지 않은 회사면 `/?login=error`. 같은 IP에서 1분에 10번까지. 로그인이 끝나면 `/`로 돌아옴. 아이폰 앱의 로그인 창은 `?app=<해시>`를 붙이고 `com.chajaga.app://login`으로 돌아감(D-088) |
| `POST` | `/api/v1/login/app` | 아이폰 앱의 웹 화면이 로그인을 마침 `{code, verifier}` → `204`. `code`는 1분 안에 한 번만, `verifier`를 아는 화면만 쓸 수 있고 아니면 `400`. JSON만 받음(D-088) |
| `POST` | `/api/v1/login/apple/notifications` | 애플이 보내는 알림 `{payload}`(애플이 서명한 JWT). 이용자가 애플에서 연결을 끊었으면 그 회원의 로그인을 끝내고 토큰을 지움. 회원 정보는 그대로. 서명이 틀리면 `400`, 애플 로그인이 꺼져 있으면 `404`(D-089) |
| `POST` | `/logout` | 로그아웃(`204`). `X-CSRF-TOKEN` 헤더 필수 — 값은 `GET /api/v1/me`에서 받음 |
| `GET` | `/api/v1/me/favorites` | (로그인) 서버에 저장된 즐겨찾기 — 지금의 제목 · 분류 · 마감일 `{items, max}` |
| `PUT` · `DELETE` | `/api/v1/me/favorites/{policyId}` | (로그인 · CSRF) 저장 · 해제 `204`. 없는 정책 `404`, 200개 넘으면 `409`, 건강 관련 정책은 저장하지 않고 `422`(브라우저에만, D-047) |
| `POST` | `/api/v1/me/favorites/merge` | (로그인 · CSRF) 로그인 직후 한 번: 브라우저 목록을 합치고 전체 목록을 돌려줌 `{items, max, added, localOnly}` — `localOnly`는 서버에 저장하지 않은 건강 관련 정책 번호 |
| `GET` | `/api/v1/me/journeys` | (로그인) 내 신청 여정 `{items}` — 상태 · `next`(갈 수 있는 상태) · 준비한 서류 (D-048) |
| `PUT` · `DELETE` | `/api/v1/me/journeys/{policyId}` | (로그인 · CSRF) 여정 시작(이미 있으면 그대로) · 삭제 |
| `POST` | `/api/v1/me/journeys/{policyId}/check` · `/state` · `/block` | (로그인 · CSRF) 자격 확인 결과 `{result}` · 상태 바꾸기 `{to}` · 막힘 `{reason}`. 허용하지 않는 전이 · 동시 변경은 `409`, 건강 관련 정책은 `422` |
| `PUT` · `DELETE` | `/api/v1/me/journeys/{policyId}/documents/{code}` | (로그인 · CSRF) 서류 체크 · 해제. 발급 · 보관 서류는 모든 여정이 함께 쓰고 작성 서식은 그 여정만 |
| `POST` | `/api/v1/me/journeys/merge` | (로그인 · CSRF) 로그인 직후 한 번: 브라우저 여정 합치기 `{journeys}`(100개까지) → `{result, items}` |
| `GET` · `PUT` · `DELETE` | `/api/v1/me/profile` | (로그인 · CSRF) 검색 조건 저장 `{age, sido, income?, job?}`. 저장한 적 없으면 `204` |
| `DELETE` | `/api/v1/me` | (로그인 · CSRF) 회원 탈퇴 `204` — 회원 · 즐겨찾기 삭제 → 카카오 연결 끊기 → 세션 삭제 |
| `GET` | `/p/{id}` | 정책 상세 페이지(HTML, 서버 렌더링 · OG 태그 · 출처별 `noindex`). 같은 IP 1분 30번(상세 API와 같은 카운터) (D-030) |
| `GET` | `/p/{id}/deadline.ics` | 마감일 캘린더 파일(`text/calendar`, 알림 2개). 상시 · 마감 지남 · 없는 정책은 `404` (D-035) |
| `GET` | `/go/{id}` | 신청처로 이동(`302`, DB에 저장된 그 정책의 주소. 원본에서 내려간 정책도 감) + 하루 합계에 1. `?to=ref`는 참고 링크 |
| `GET` | `/sitemap.xml` | 검색엔진 제출용 주소 목록 — 홈 + 색인을 허용한 상세 페이지 `/p/{id}`만(D-030 규칙 그대로 · 비활성/숨김 제외). `lastmod` = 원본이 바뀐 날, 1시간 캐시 (D-037) |
| `GET` | `/robots.txt` | 크롤러 규칙(정적 파일) — `/go/` · `/oauth2/` · `/login/`만 막고 sitemap 위치를 알림. 상세 페이지는 막지 않고 `noindex`로 거름 (D-037) |
| `POST` | `/api/v1/admin/refresh` | 수집 → 성공하면 정규화. 기본(`youth`)은 매일 자동 갱신과 같은 일, `?source=kstartup` · `?source=myhome` · `?source=alio` · `?source=cleaneye`로 출처를 고름 (ADMIN) |
| `POST` | `/api/v1/admin/collect` · `/normalize` | 수집 · 정규화를 따로 실행 (ADMIN). 둘 다 `?source=kstartup` · `?source=myhome` · `?source=alio` · `?source=cleaneye`로 출처를 고름(기본 `youth`). 정규화가 한 번에 끄는 정책이 상한을 넘으면 반영하지 않고 `409`, 원본을 확인한 뒤 `/normalize?force=true`로 반영 (D-019) |
| `GET` | `/api/v1/admin/sources` | 소스별 수집 현황 — 출처마다 보이는 정책 수 · 숨긴 수 · 마지막 성공 · 가장 최근 실행(실패 사유 포함), 실행 중인 작업, 최근 실행 20건 (ADMIN, D-036) |
| `GET` | `/api/v1/admin/logins` | 로그인 회사별 설정 상태 `[{id, name, state, problem}]` — `state`는 켜짐 · 꺼짐 · 설정 오류. 키의 값은 주지 않음(D-090) |
| `GET` | `/api/v1/admin/policies?q=` · `/policies/hidden` | 정책 찾기(번호 · 원본 번호 · 제목 일부, 30건) · 숨긴 정책 목록 (ADMIN, D-036) |
| `POST` | `/api/v1/admin/policies/{id}/hide` · `/unhide` | 정책 숨기기 `{reason}`(필수 1~200자) · 숨김 풀기. 숨기면 검색 · 상세 · 이동 · 즐겨찾기 · 주간 메일에서 빠지고 결과 캐시를 비움. 매일 갱신이 지나가도 유지 (ADMIN, D-036) |
| `GET` | `/api/v1/admin/feedback?status=NEW` | 받은 의견 목록, 최근 100건 (ADMIN) |
| `POST` | `/api/v1/admin/feedback/{id}/done` | 답장 · 처리 완료 표시, 이메일 삭제 (ADMIN) |
| `POST` | `/api/v1/admin/alert-test` | 디스코드로 시험 알림 한 건 (ADMIN) |
| `GET` | `/api/v1/admin/match-cache` | 매칭 결과 캐시 상태 — 세대(비운 횟수) · 결과 수 · 정책 수 · 적중 · 빗나감 (ADMIN) |
| `GET` | `/api/v1/admin/subscriptions` | 알림 구독 상태별 줄 수 `{active, pending}` — 주소는 보여 주지 않음 (ADMIN) |
| `POST` | `/api/v1/admin/subscriptions/digest` | 주간 요약을 지금 한 번 실행(예약과 같은 규칙: 마지막 처리 뒤 7일 지난 구독만). `?force=true`는 7일 조건 없이 — 시험용, 실제로 발송됨 (ADMIN) |
| `GET` | `/api/v1/admin/usage?days=7` | 사용 지표 날짜별 합계 — 검색(시도별) · 0건 검색 · 탭 · 신청처 이동(정책별) · 뺀 요청 (ADMIN) |
| `GET` | `/api/v1/admin/actuator/metrics` · `/metrics/{이름}` | 지표 이름 목록 · 지표 하나의 값. 읽는 법은 [아래](#지표-읽기) (ADMIN, D-094) |
| `GET` | `/api/v1/admin/journeys/summary` | 회원 여정의 단계별 도달 수(여정마다 한 번) · 막힌 단계와 이유 (ADMIN, D-048) |
| `POST` | `/api/v1/admin/guide/generate` | 신청 완주 가이드 AI 생성(유료 Gemini 호출) — 대상은 활성 · 숨김 아님 · 청소년 전용 제외. 바로 `202 {runId, targets}` 후 백그라운드 실행. `?limit=5` 시험 · `?source=youth` 출처 하나 · `?force=true` 같은 원문 · 같은 판이어도 다시. 같은 원문 · 모델 · 프롬프트 판의 READY 는 건너뜀(이어 하기). 실행 중이면 `409`, 키가 없으면 `503` (ADMIN, D-044) |
| `GET` | `/api/v1/admin/guide/runs/latest` · `/guide/summary` | 마지막 가이드 실행의 진행(100건마다 갱신) · 토큰 · 비용 추정 / 가이드 상태별 수 · 칸별 판정 수 (ADMIN) |
| `POST` | `/api/v1/admin/need/generate` | 필요 태그(15개 중 0~3개) + 한 줄 요약 생성(유료 Gemini 호출). 대상은 가이드와 같음. `?limit=30` 시험 · `?force=true`. 같은 원문 · 모델 · 판의 READY 는 건너뜀. 실행 중 `409` · 키 없음 `503` (ADMIN, D-052) |
| `GET` | `/api/v1/admin/need/runs/latest` · `/need/summary` | 마지막 태그 실행의 진행 · 토큰 · 비용 추정 / 상태별 · 태그별 정책 수 · 태그 없는 READY 수 (ADMIN) |
| `POST` | `/api/v1/admin/card/generate` | 정책 카드 생성(유료 Gemini 호출) — 한 줄 요약 · 주는 것 · 금액 · 기간 · 신청 대상 · 근거. 대상 · 건너뛰기 · 응답 코드는 태그 배치와 같음. `?limit=30` 시험(출처가 섞인 표본) · `?force=true` (ADMIN, D-054) |
| `GET` | `/api/v1/admin/card/runs/latest` · `/card/summary` | 마지막 카드 실행의 진행 · 토큰 · 비용 추정 / 상태별 · 주는 것별 · 대상별 정책 수 · 준비 비율(95%부터 카드 방식으로 바뀜) (ADMIN) |
| `POST` | `/api/v1/admin/question/generate?limit=30` | 자격 질문 생성(유료 Gemini 호출, 정책마다 2번 이상). 자주 나오는 정책 순위대로 `limit`건(필수). `?scope=KNOWN` 이미 만든 정책 중 원문이 바뀐 것 · `?scope=ALL` 전체 · `?force=true`. 실행 중이면 `409`, 키 없으면 `503` (ADMIN, D-055) |
| `GET` | `/api/v1/admin/question/runs/latest` · `/question/summary` · `/question/review?ids=1,2` | 마지막 실행의 진행 · 비용 / 정책 · 질문 · 직접 확인 문장 수 / 원문 문장과 질문을 나란히(검수용) (ADMIN) |
| `POST` | `/api/v1/admin/sentence/trace` | 정확도 측정용: 문장으로 찾기를 한 번 돌리고 단계별(자격 · 대상으로 뺌 · 후보 · AI에 보냄 · 점수) 정책 번호를 함께 줌. 문장은 저장하지 않음. 카드가 준비되지 않았으면 `409` (ADMIN, D-054) |

**ADMIN** = 스프링 시큐리티의 `ADMIN` 역할(D-036). 두 가지로 얻습니다. ① 관리자 화면: 카카오 로그인 + 회원번호가 `ADMIN_KAKAO_MEMBER_NOS`에 있음(`POST`는 `X-CSRF-TOKEN` 헤더 필요, 화면이 알아서 실음) ② 스크립트 · curl: `X-Admin-Token: <ADMIN_TOKEN 값>` 헤더 — 그 요청만 ADMIN이고 세션 · 쿠키를 만들지 않습니다. 비로그인 `401`, 일반 회원 `403`, 틀린 토큰 `401`.

매칭 요청 예시:

```bash
curl -X POST https://chajaga.com/api/v1/policies/match \
  -H "Content-Type: application/json" \
  -d '{"age": 25, "sido": "11", "job": "0013003", "income": 3000}'
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `age` | 필수 | 나이 (18~120, 만 18세 이상 — D-041). 18 미만이면 `400` "찾아가는 만 18세 이상 청년 대상 서비스입니다." |
| `sido` | 필수 | 시도 코드 2자리. 예: `"11"` 서울 |
| `job` | 선택 | 취업 상태 코드. 예: `"0013003"` 미취업자. 비우면 취업 상태로 거르지 않습니다 |
| `income` | 선택 | 연소득(만원). 비우면 금액 기준이 있는 정책은 `UNKNOWN`으로 나옵니다 |

응답 형태:

```json
{
  "count": 1,
  "policies": [
    {
      "id": 1,
      "title": "…",
      "categoryLarge": "…",
      "categoryMedium": "…",
      "applyPeriodText": "…",
      "applyUrl": "…",
      "refUrl": "…",
      "incomeStatus": "MET",
      "incomeNote": null,
      "needsCheck": true,
      "categories": ["housing.rent"],
      "source": "youth",
      "applyStartDate": "2026-11-25",
      "applyEndDate": "2026-12-20",
      "ageFree": false,
      "periodNeedsCheck": false,
      "org": "국토교통부"
    }
  ]
}
```

`org`는 기관 이름(없으면 `null`)입니다. `incomeStatus`는 `MET`(충족) / `NOT_MET`(미충족) / `UNKNOWN`(판단불가) 중 하나입니다. `categories`는 세부 칩 코드(`탭.칩`)이고, 이름은 `GET /api/v1/categories`에서 얻습니다. `source`는 출처(`youth` 온통청년 · `kstartup` K-Startup 창업지원 공고 · `myhome` 마이홈 공공주택 모집공고 · `alio` 잡알리오 공공기관 채용 · `cleaneye` 클린아이 지방공공기관 채용)이고, 온통청년이 아닌 공고는 원본에 소득 조건이 없어 `incomeStatus`가 늘 `UNKNOWN`입니다(화면은 소득 뱃지를 숨김). `applyStartDate` · `applyEndDate`는 접수 시작일 · 마감일(`YYYY-MM-DD`, 마감일이 `null`이면 상시)이고, `ageFree`는 나이 조건이 없는 정책입니다(원본에 나이 칸이 있는 온통청년 · K-Startup만 `true`가 될 수 있음). `periodNeedsCheck`는 마감일이 없는데 온통청년 원본의 신청기간 구분이 '마감'인 정책으로, 결과에서 빼지 않고 화면이 '상시' 대신 '신청기간 확인'으로 표시합니다. 결과는 인기순(원본 조회수 → 마감이 가까운 순)으로 오고, 화면이 마감 임박순으로 다시 줄 세울 수 있습니다(D-033). 입력이 잘못되면(나이 누락, 없는 시도 · 취업 상태 코드 등) `400`과 사유를 돌려줍니다.

지원 내용 같은 긴 글은 목록에 싣지 않습니다(응답의 54%였음, D-027). 화면에서 펼칠 때 `GET /api/v1/policies/{id}`로 하나씩 받습니다.

```json
{ "id": 240, "title": "…", "supportContent": "…" }
```

없거나 비활성인 정책은 `404`, id가 숫자가 아니면 `400`입니다. 상세 조회는 정책을 하나씩 내주는 입구라, id를 차례로 불러 전체를 통째로 가져가지 못하게 IP마다 요청 수를 제한합니다(D-023).

## 지표 읽기

`/api/v1/admin/actuator/metrics/{이름}`에 `?tag=이름:값`을 붙여 좁힙니다(여러 개면 `&tag=`로 잇습니다). 시간은 모두 초입니다.

| 보고 싶은 것 | 이름 | 태그 |
|---|---|---|
| 응답 시간: 횟수 · 합계 · 최댓값 | `http.server.requests` | `uri` · `method` · `status` |
| 응답 시간: p50 · p95 | `http.server.requests.percentile` | `phi:0.5` · `phi:0.95`에 `uri` · `method` · `status`를 함께 |
| DB 연결: 쓰는 중 · 쉬는 중 · 기다리는 요청 · 최대 | `hikaricp.connections.active` · `.idle` · `.pending` · `.max` | |
| Gemini 호출: 횟수 · 걸린 시간 | `gemini.calls` | `result:success` · `retryable`(429 · 5xx · 연결 실패) · `failure`, `model` |

```bash
curl -s -H "X-Admin-Token: $TOKEN" \
  "https://chajaga.com/api/v1/admin/actuator/metrics/http.server.requests.percentile?tag=uri:/api/v1/policies/match&tag=method:POST&tag=status:200&tag=phi:0.95"
```

- 앱을 다시 띄우면(배포 포함) 숫자는 0부터 시작합니다. 한 번도 없던 일의 지표는 `404`입니다(예: 재시작 뒤 Gemini를 아직 부르지 않음).
- p50 · p95는 `uri` · `method` · `status`를 모두 좁혀서 봅니다. 좁히지 않으면 주소마다의 값이 **더해져** 나와 뜻이 없습니다.
- p50 · p95는 둘 다 한 번씩 읽어야 다음에 새로 계산됩니다. `phi:0.5`와 `phi:0.95`를 차례로 읽고, 한 번 더 읽은 값을 씁니다. 최근 1시간의 요청만 담습니다.
