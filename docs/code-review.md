# 핵심 코드 검수 기록

백엔드 핵심 코드 6곳을 직접 읽고 이해한 것을 적는 문서입니다. 위치와 질문은 AI(Claude)가 골랐고, **빈칸은 본인이 직접 채웁니다.** 빈칸이 남아 있으면 아직 검수하지 않은 곳입니다.

- 위에서부터 읽는 순서대로 읽고, 질문에 코드를 보지 않고 답해 본 뒤 빈칸을 채운다.
- 빈칸 세 개를 모두 채운 곳만 [README](../README.md)의 "개발 방식"에 "직접 검수함"으로 적는다.
- 줄 번호는 2026-12-25 기준이다. 어긋나면 함수 이름으로 찾는다.

## 1. 매칭 SQL

조건에 맞는 정책을 한 번의 조회로 고르는 곳.

**읽는 순서**

1. [`PolicyMatchService.java`](../src/main/java/kr/hojun/policymatch/match/PolicyMatchService.java) — `match()`: 입력 검증부터 조회까지
2. [`PolicyMatchRepository.java:67`](../src/main/java/kr/hojun/policymatch/match/PolicyMatchRepository.java#L67) — `MATCH_SQL`: 나이 → 마감일 → 지역 → 분류 → 취업 상태 → 정렬
3. [`PolicyMatchRepository.java:152`](../src/main/java/kr/hojun/policymatch/match/PolicyMatchRepository.java#L152) — `match()`: 값 넘기기와 두 번째 조회(`CATEGORIES_SQL`)
4. [`V9__policy_sido.sql`](../src/main/resources/db/migration/V9__policy_sido.sql) — 지역 확인에 쓰는 표
5. [`PolicyMatchRepositoryTest.java`](../src/test/java/kr/hojun/policymatch/match/PolicyMatchRepositoryTest.java)

**확인할 질문**

1. 지역 · 분류 · 취업 상태를 `JOIN`이 아니라 `EXISTS`로 확인하는 이유는 무엇이고, `JOIN`으로 바꾸면 결과가 어떻게 달라지는가?
2. `policy_region`이 있는데 `policy_sido`를 따로 둔 이유와 그 대가는 무엇인가?
3. 소득 상태(`MET` · `NOT_MET` · `UNKNOWN`)는 어떤 순서로 정해지고, `CASE`의 순서를 바꾸면 무엇이 달라지는가?

| 항목 | 직접 적기 |
|---|---|
| 내가 이해한 동작 | |
| 찾은 문제나 의문 | |
| 검수 날짜 | |

## 2. 수집 배치의 잠금과 재시도

외부 API를 부르는 매일 갱신이 겹치거나 끊겼을 때를 다루는 곳.

**읽는 순서**

1. [`PolicyBatch.java:130`](../src/main/java/kr/hojun/policymatch/batch/PolicyBatch.java#L130) — `refresh()`: 수집 → 정규화
2. [`PolicyBatch.java:178`](../src/main/java/kr/hojun/policymatch/batch/PolicyBatch.java#L178) — `exclusive()`: 잠금
3. [`PolicyCollector.java:54`](../src/main/java/kr/hojun/policymatch/collect/PolicyCollector.java#L54) — `collectAll()`: 페이지 순회와 성공 판정
4. [`YouthApiClient.java:106`](../src/main/java/kr/hojun/policymatch/collect/YouthApiClient.java#L106) — `getWithRetry()`: 재시도
5. [`CollectRunStore.java`](../src/main/java/kr/hojun/policymatch/collect/CollectRunStore.java) — 실행 기록
6. [`PolicyBatchTest.java`](../src/test/java/kr/hojun/policymatch/batch/PolicyBatchTest.java) · [`YouthApiClientTest.java`](../src/test/java/kr/hojun/policymatch/collect/YouthApiClientTest.java)

**확인할 질문**

1. 두 요청이 동시에 갱신을 시작하면 각각 무엇을 받는가? 작업 중 예외가 나면 잠금은 어떻게 되는가?
2. 어떤 오류는 다시 시도하고 어떤 오류는 바로 포기하는가? 그렇게 나눈 근거는 무엇인가?
3. 앱 서버가 두 대가 되면 이 잠금에 어떤 문제가 생기고, 무엇으로 바꿀 것인가?

| 항목 | 직접 적기 |
|---|---|
| 내가 이해한 동작 | |
| 찾은 문제나 의문 | |
| 검수 날짜 | |

## 3. 정규화와 멱등성

원본 JSON을 검색용 표로 옮기고, 다시 돌려도 같은 결과를 만드는 곳.

**읽는 순서**

1. [`PolicyRawStore.java`](../src/main/java/kr/hojun/policymatch/collect/PolicyRawStore.java) — 원본 저장
2. [`PolicyNormalizer.java:159`](../src/main/java/kr/hojun/policymatch/normalize/PolicyNormalizer.java#L159) — `run()`: 전체 흐름과 멈추는 조건
3. [`PolicyNormalizer.java:267`](../src/main/java/kr/hojun/policymatch/normalize/PolicyNormalizer.java#L267) — `selectCandidates()`: 대상 고르기
4. [`PolicyNormalizer.java:374`](../src/main/java/kr/hojun/policymatch/normalize/PolicyNormalizer.java#L374) — `syncLinks()`: 연결 표 맞추기
5. [`MassDeactivationGuard.java:45`](../src/main/java/kr/hojun/policymatch/normalize/MassDeactivationGuard.java#L45) — `check()`: 대량 비활성 감지
6. [`V10__source.sql`](../src/main/resources/db/migration/V10__source.sql) — 유니크 키
7. [`PolicyNormalizerTest.java`](../src/test/java/kr/hojun/policymatch/normalize/PolicyNormalizerTest.java)

**확인할 질문**

1. 같은 원본으로 정규화를 두 번 돌려도 결과가 같다는 것은 코드와 표의 어느 부분이 보장하는가?
2. 정책 하나가 저장에 실패하면 그 정책과 나머지 정책, 트랜잭션은 각각 어떻게 되는가?
3. 원본에서 사라진 정책은 어떻게 처리되고, 정상 정책이 한꺼번에 사라지는 사고는 어디에서 막는가?

| 항목 | 직접 적기 |
|---|---|
| 내가 이해한 동작 | |
| 찾은 문제나 의문 | |
| 검수 날짜 | |

## 4. 캐시

같은 조건의 검색을 DB 없이 돌려주는 곳.

**읽는 순서**

1. [`MatchResultCache.java:59`](../src/main/java/kr/hojun/policymatch/match/MatchResultCache.java#L59) — `Key`: 캐시 키
2. [`MatchResultCache.java:99`](../src/main/java/kr/hojun/policymatch/match/MatchResultCache.java#L99) — `get()`
3. [`MatchResultCache.java:113`](../src/main/java/kr/hojun/policymatch/match/MatchResultCache.java#L113) — `incomeBucket()`: 소득 구간
4. [`MatchResultCache.java:132`](../src/main/java/kr/hojun/policymatch/match/MatchResultCache.java#L132) — `onPolicyDataChanged()` · `clear()`
5. [`PolicyBatch.java`](../src/main/java/kr/hojun/policymatch/batch/PolicyBatch.java) — `changed()`: 이벤트를 내는 시점
6. [`MatchResultCacheTest.java`](../src/test/java/kr/hojun/policymatch/match/MatchResultCacheTest.java)

**확인할 질문**

1. 캐시 키에는 무엇이 들어가고, 하나라도 빠지면 어떤 틀린 결과가 나오는가?
2. 데이터가 바뀌면 캐시는 언제 비워지는가? 비우는 순간 이미 DB를 읽고 있던 요청은 어떻게 되는가?
3. 이 캐시로 빨라지는 요청과 빨라지지 않는 요청은 무엇이고, 측정값으로 어떻게 설명할 것인가?

| 항목 | 직접 적기 |
|---|---|
| 내가 이해한 동작 | |
| 찾은 문제나 의문 | |
| 검수 날짜 | |

## 5. 로그인과 세션

외부 회사 로그인으로 회원을 알아보고 로그인을 유지하는 곳.

**읽는 순서**

1. [`SecurityConfig.java:105`](../src/main/java/kr/hojun/policymatch/auth/SecurityConfig.java#L105) — `securityFilterChain()`: 전체 규칙
2. [`SecurityConfig.java:69`](../src/main/java/kr/hojun/policymatch/auth/SecurityConfig.java#L69) — `CSRF_EXEMPT`: CSRF 검사 예외
3. [`LoginSuccessHandler.java:52`](../src/main/java/kr/hojun/policymatch/auth/LoginSuccessHandler.java#L52) — `onAuthenticationSuccess()`: 회원 등록
4. [`LoginKeeper.java`](../src/main/java/kr/hojun/policymatch/auth/LoginKeeper.java) — 유지 기간
5. [`V21__login_session.sql`](../src/main/resources/db/migration/V21__login_session.sql) · [`MemberSessions.java:23`](../src/main/java/kr/hojun/policymatch/member/MemberSessions.java#L23) — 세션 저장과 탈퇴
6. [`LoginFlowTest.java`](../src/test/java/kr/hojun/policymatch/auth/LoginFlowTest.java) · [`SessionStoreTest.java`](../src/test/java/kr/hojun/policymatch/auth/SessionStoreTest.java)

**확인할 질문**

1. 로그인 버튼을 누른 뒤 세션이 만들어질 때까지 브라우저 · 우리 서버 · 로그인 회사 사이에 무엇이 오가는가?
2. CSRF 검사를 하는 요청과 하지 않는 요청은 무엇으로 나뉘는가? 예외로 둔 요청이 안전하다고 보는 근거는 무엇인가?
3. 세션을 앱 메모리에서 DB로 옮겨 얻은 것과 잃은 것은 무엇인가? 탈퇴하면 다른 기기의 로그인은 어떻게 되는가?

| 항목 | 직접 적기 |
|---|---|
| 내가 이해한 동작 | |
| 찾은 문제나 의문 | |
| 검수 날짜 | |

## 6. AI 결과 검증기

AI가 만든 안내를 화면에 내보내도 되는지 코드로 판단하는 곳.

**읽는 순서**

1. [`GuideValidator.java:44`](../src/main/java/kr/hojun/policymatch/guide/GuideValidator.java#L44) — `validate()`: 칸별 판정
2. [`GuideValidator.java:122`](../src/main/java/kr/hojun/policymatch/guide/GuideValidator.java#L122) — `checkItem()`: 항목 하나의 검사
3. [`GuideEvidence.java:87`](../src/main/java/kr/hojun/policymatch/guide/GuideEvidence.java#L87) — `evidenceOk()`: 근거 비교
4. [`GuideValidator.java:151`](../src/main/java/kr/hojun/policymatch/guide/GuideValidator.java#L151) — `amountOk()`: 금액 검사
5. [`GuideGenerator.java`](../src/main/java/kr/hojun/policymatch/guide/GuideGenerator.java) — 검증 결과를 저장하는 곳
6. [`GuideValidatorTest.java`](../src/test/java/kr/hojun/policymatch/guide/GuideValidatorTest.java)

**확인할 질문**

1. AI가 원문에 없는 내용을 지어내면 어느 검사에서 걸리는가? 걸리지 않는 경우를 하나 들 수 있는가?
2. 목록 칸에서 항목 하나만 실패해도 칸 전체를 실패로 보는 이유는 무엇인가?
3. 검증을 통과한 칸을 바로 화면에 켜지 않고 표시 기준(D-040)을 따로 두는 이유는 무엇인가?

| 항목 | 직접 적기 |
|---|---|
| 내가 이해한 동작 | |
| 찾은 문제나 의문 | |
| 검수 날짜 | |
