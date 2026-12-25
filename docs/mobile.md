# 아이폰 앱 · 안드로이드 앱

두 앱 모두 화면을 새로 만들지 않고 chajaga.com을 그대로 연다. 그래서 **웹을 고쳐 배포하면 앱도 함께 바뀐다**(앱을 다시 설치하지 않는다).
설계 결정은 [`decisions.md`](decisions.md)의 D-074(아이폰) · D-075(안드로이드)에 있다. 2026-12-25 기준.

표시: **(공식)** 공식 문서에서 읽음 · **(실측)** 이 컴퓨터의 시뮬레이터 · 에뮬레이터 · 운영 서버에서 확인 · **(추측)** 확인하지 못함

## 1. 구조

| | 아이폰 `mobile/ios` | 안드로이드 `mobile/android` |
|---|---|---|
| 방식 | Swift + `WKWebView` | Trusted Web Activity(TWA): 휴대폰의 크롬이 주소창 없이 그린다 |
| 직접 쓴 코드 | Swift 파일 5개 | 없음(매니페스트 · 그림 · 구글 `androidbrowserhelper` 2.8.0) |
| 앱 이름 · id · 버전 | 찾아가 · `com.chajaga.app` · 1.0 (1) | 같음 |
| 지원 | iOS 16 이상, 아이폰, 세로 | 안드로이드 8.0(API 26) 이상, 세로 |
| 신청 사이트 | 앱 안의 사파리 화면(`SFSafariViewController`), [완료]로 닫기 | 크롬 화면, [X]로 닫기 |
| 정책 원문(새 창) | 겹쳐 띄우고 [닫기] | 새 화면, 뒤로 가기로 닫기 |
| 카카오 로그인 | 앱 안에서 카카오계정으로 | 크롬이 처리. [카카오톡으로 로그인] 버튼도 나옴 |
| 구글 · 애플 로그인 (키를 넣으면) | 시스템 로그인 창(`ASWebAuthenticationSession`)에서 하고 앱으로 돌아옴 | 크롬이 처리 |
| 인터넷 끊김 | 앱의 안내 화면(`OfflineView`) | 웹의 `offline.html`(서비스 워커, D-069) |

아이폰 앱의 파일: `Links.swift`(주소를 어디에서 열지) · `WebViewController.swift`(화면 · 새 창 · 확인 창) · `LoginWindow.swift`(구글의 로그인 창, D-088) · `OfflineView.swift`(끊김) · `AppDelegate.swift`(시작).

웹에서 앱을 위해 더한 것은 두 가지다.
- `js/install.js`: User-Agent에 `ChajagaApp`이 있으면 홈 화면 추가 안내를 숨긴다. 안드로이드 앱은 `display-mode: standalone`이라 전부터 숨는다. (실측)
- `/.well-known/assetlinks.json`: 안드로이드 앱 id와 서명 인증서의 지문. 이 파일이 맞아야 주소창이 사라진다. (공식 · 실측)

### 카카오 로그인

- 카카오 문서: 모바일 웹의 간편로그인(카카오톡으로 로그인)은 JavaScript SDK의 기능이고, 카카오톡이 없으면 카카오계정으로 로그인한다. (공식: [JavaScript](https://developers.kakao.com/docs/ko/kakaologin/js) · [REST API](https://developers.kakao.com/docs/ko/kakaologin/rest-api)) 찾아가는 REST API 방식이다.
- 카카오 로그인 화면은 브라우저 이름을 보고 버튼을 정한다. 사파리 · 크롬에는 [카카오톡으로 로그인]을 주고(`showWebTalkLogin: true`), 웹뷰나 이름에 다른 글자가 붙은 경우에는 주지 않는다. (실측) 이유는 문서에서 찾지 못했다.
- 그래서 아이폰 앱에서는 **카카오톡이 있든 없든 카카오계정(이메일 · 전화번호)과 비밀번호**로 로그인한다. 사파리인 척하면 버튼이 나오지만 쓰지 않았다(D-074 ③).
- 카카오가 `kakaotalk:` 같은 앱 주소를 부르면 카카오톡을 열고, 없으면 "카카오톡을 열 수 없어요"라고 알린다. 안내는 임시 화면으로 확인했다. (실측)
- 안드로이드에서 카카오톡이 없을 때 [카카오톡으로 로그인]을 누르면 아무 일도 일어나지 않고 로그인 화면에 남았다. 계정으로 로그인하면 된다. (실측, 한 번)
- **실제 로그인은 두 앱 모두 확인하지 않았다.**

### 네이버 · 구글 · 애플 로그인 (키를 넣기 전, 가짜 로그인 회사로 확인)

- **네이버는 지금 아이폰 앱에서 로그인되지 않는다.** 로그인 화면이 앱 안의 사파리 화면으로 열리는데 앱과 쿠키를 나누지 않아, 끝나도 앱은 로그인되지 않은 상태다. (실측, #215) 네이버 키를 넣기 전에 정해야 한다.
- 구글과 애플은 시스템 로그인 창에서 로그인 · 취소한 뒤 앱으로 돌아왔다. (실측) 창을 열기 전에 iOS가 "'Chajaga'이(가) 'chajaga.com'을(를) 사용하여 로그인하려고 합니다"라고 묻는다. 창이 없는 옛 앱에서는 구글 · 애플 버튼이 보이지 않으므로 **앱을 다시 설치해야 한다.**
- 직접 해 보기: `./gradlew fakeLogin`을 켜 두고 아래 UI 시험의 `test구글_로그인_창`을 돌린다.

## 2. 빌드

### 아이폰

Xcode 27.3에서 추가 다운로드 없이 빌드된다. (실측) 서명 없이 빌드만 확인할 때:

```
xcodebuild build -project mobile/ios/Chajaga.xcodeproj -scheme Chajaga -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO
```

UI 시험은 시뮬레이터에서 운영 화면을 실제로 누른다. 먼저 끊김 시험용 프록시를 켜 둔다.

```
python3 mobile/ios/offline-proxy.py
```

다른 터미널에서(시뮬레이터 이름은 `xcrun simctl list devices`로 확인):

```
xcodebuild test -project mobile/ios/Chajaga.xcodeproj -scheme Chajaga -destination 'platform=iOS Simulator,name=Chajaga-iPhone16'
```

- 시험은 User-Agent에 `headless`를 붙여 사용 지표에서 빠진다. 문장으로 찾기(유료 AI)는 부르지 않는다. 다만 [○○ 열기]는 사파리가 여는 것이라 신청 링크 클릭이 한 번 세어진다.
- 그날의 추천 정책에 기대는 시험이 있다. 배포 중(약 1분)에 돌리면 실패한다. (실측)

### 안드로이드

JDK 21과 Android SDK 36이 필요하다. `mobile/android/local.properties`에 `sdk.dir=<SDK 위치>`를 적거나 `ANDROID_HOME`을 둔다.

```
cd mobile/android
./gradlew assembleRelease bundleRelease
```

- 설치용: `app/build/outputs/apk/release/app-release.apk`
- 스토어용: `app/build/outputs/bundle/release/app-release.aab`
- 서명 키는 저장소 밖 `~/chajaga-keys`의 `chajaga-release.p12`와 `password.txt`(권한 600)다. 없으면 서명하지 않은 파일이 만들어진다(CI가 그렇다).
- **키를 잃거나 바꾸면 이미 설치한 앱을 갱신할 수 없다. 두 파일을 다른 곳에도 백업한다.** 저장소 · 메신저 · 화면에 올리지 않는다.
- 웹이 아니라 앱을 고쳐 다시 줄 때는 `app/build.gradle`의 `versionCode`를 1씩 올린다.

### CI

`.github/workflows/mobile.yml`이 `mobile/` 아래가 바뀐 PR에서만 두 앱을 빌드한다. 서명 키를 쓰지 않고, 서버 배포(`ci.yml`)와 관계없다.

## 3. 내 휴대폰에 설치

### 아이폰 (무료 애플 계정)

1. 아이폰을 케이블로 맥에 연결하고, 아이폰에서 "이 컴퓨터를 신뢰"를 누른다.
2. `mobile/ios/Chajaga.xcodeproj`를 Xcode로 연다. Xcode > Settings > Accounts에 애플 계정이 없으면 넣는다.
3. 왼쪽에서 Chajaga 프로젝트 > TARGETS의 Chajaga > Signing & Capabilities > Team에서 내 이름(Personal Team)을 고른다. 시험용 `ChajagaUITests`는 고르지 않아도 된다.
4. 아이폰에서 설정 > 개인정보 보호 및 보안 > 개발자 모드를 켜고 다시 시작한다. 이 메뉴는 맥과 연결한 적이 있어야 보인다. (공식: [개발자 모드](https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device))
5. Xcode 위쪽에서 내 아이폰을 고르고 ▶를 누른다.
6. "신뢰하지 않는 개발자"라고 나오면 설정 > 일반 > VPN 및 기기 관리에서 내 계정을 신뢰한다. (애플 개발자 포럼의 이용자 글)

- 무료 계정으로 설치한 앱은 **7일 뒤 열리지 않는다.** 5번을 다시 하면 된다. 앱 id 10개, 기기 3대, 기기마다 앱 3개까지. (공식: [계정 비교](https://developer.apple.com/support/compare-memberships/))
- 3번에서 고른 팀 번호가 `project.pbxproj`에 적힌다. 커밋하지 않는다.
- `com.chajaga.app`을 쓸 수 없다고 나오면(다른 계정이 먼저 등록) Bundle Identifier 끝에 글자를 붙여 시험한다. (추측)

### 안드로이드

APK를 휴대폰으로 옮겨 누르고, "출처를 알 수 없는 앱 설치"를 허용한다. 또는 USB 디버깅을 켜고:

```
~/Library/Android/sdk/platform-tools/adb install ~/Desktop/찾아가앱/찾아가-1.0.apk
```

처음 한 번은 크롬이 "Chrome에서 실행 중"이라고 알린다. (실측: 영어 화면의 "Running in Chrome")

### 설치한 뒤 직접 볼 것

- [ ] 카카오 로그인 → 앱으로 돌아오고 [로그아웃]이 보임 (아이폰 · 안드로이드, 안드로이드는 카카오톡으로도)
- [ ] 앱을 완전히 닫았다 열기 → 로그인이 풀렸으면 다시 로그인했을 때 진행 중인 신청이 나옴
- [ ] [전화로 물어보기] → 전화 앱
- [ ] 비행기 모드로 열기 → 안내 화면 → 비행기 모드를 끄면 다시 열림
- [ ] 안드로이드: 주소창이 없음. 있으면 크롬을 최신으로 올리고 앱을 지웠다 다시 설치

## 4. 확인한 것 (2026-12-25)

| 무엇 | 아이폰 16 시뮬레이터(iOS 18.1) | 에뮬레이터(안드로이드 16, 크롬 134) |
|---|---|---|
| 조건 → 추천 → 자격 → 신청 순서 | 됨 | 됨, 주소창 없음 |
| 외부 사이트 열고 돌아오기 | 보던 자리 그대로 | 보던 자리 그대로 |
| 뒤로 가기 | 왼쪽 끝 밀기: 질문 2 → 질문 1, 고른 답 유지 | 뒤로 버튼: 신청 → 자격 → 추천 |
| 키보드 | 입력칸과 [다음]이 보임 | 입력칸과 [다음]이 보임 |
| 인터넷 끊김 → 다시 시도 → 연결 | 됨 | 됨 |
| 카카오 | 로그인 화면까지 | 로그인 화면까지 |
| 홈 화면 추가 안내 | 숨음 | 숨음 |

- 구글의 확인 서버도 assetlinks.json을 읽고 `com.chajaga.app`과의 연결을 돌려준다. (실측)
- 에뮬레이터의 크롬은 첫 실행 때 구글 약관 동의를 요구한다. 동의하지 않으려고 자동 시험용 옵션 `--disable-fre`로 그 화면을 띄우지 않고 시험했다.
- **실제 휴대폰, 실제 로그인, 전화 걸기는 확인하지 않았다.**

알려진 한계
- 아이폰: 앱의 저장공간은 사파리와 따로다. 사파리에서 시작한 신청은 로그인해야 이어진다.
- 아이폰: 앱을 완전히 닫으면 로그인이 풀릴 수 있다. 로그인 쿠키에 기한이 없어서다. (추측)
- 안드로이드: 설치한 뒤 **한 번도 열지 않고** 인터넷 없이 처음 열면 크롬의 "오프라인 상태입니다" 화면이 주소창과 함께 나온다. 연결되면 저절로 열리고, 주소창은 다음에 열 때 사라진다. (앞은 실측, 뒤는 추측)
- 두 앱 모두 카카오톡 등에서 누른 chajaga.com 링크는 앱이 아니라 브라우저로 열린다.

## 5. 스토어에 내기 전에 남은 일

| 할 일 | 근거 |
|---|---|
| **애플 개발자 프로그램 가입(유료)** · **구글 플레이 개발자 등록(유료)** | 가격은 가입 화면에서 확인한다 |
| 아이폰: 웹사이트를 옮긴 것 이상의 기능이 필요하다. 지금 앱은 거절될 수 있다 | (공식: [심사 지침](https://developer.apple.com/app-store/review/guidelines/) 4.2) 거절된다는 것은 추측 |
| 아이폰: 소셜 로그인을 쓰면 조건에 맞는 다른 로그인도 함께 제공해야 한다(예: Apple로 로그인) | (공식: 지침 4.8) 찾아가는 로그인이 선택이라 해당하는지는 심사로만 안다(추측) |
| 앱 안에서 회원 탈퇴 — 이미 있음 | (공식: 지침 5.1.1) |
| 아이폰: 개인정보 매니페스트 · 개인정보 라벨, 스크린숏, 심사용 설명 | (추측) 필요한지와 내용은 제출할 때 확인 |
| 안드로이드: 2023-11-13 뒤에 만든 개인 계정은 시험 참가자 12명이 14일 연속 참여해야 출시를 신청할 수 있다 | (공식: [시험 요건](https://support.google.com/googleplay/android-developer/answer/14151465)) |
| 안드로이드: 플레이가 다시 서명하므로 Play Console의 앱 서명 인증서 SHA-256을 `assetlinks.json`에 **더한다**(지금 지문은 남긴다). 안 하면 스토어에서 받은 앱에 주소창이 생긴다 | (공식: [크롬 문서](https://developer.chrome.com/docs/android/trusted-web-activity/android-for-web-devs)) |
| 안드로이드: 새 앱은 API 36 이상 — 지금 36 | (공식: [대상 API](https://developer.android.com/google/play/requirements/target-sdk)) |
| 처리방침 · 약관에 앱을 적을지 검토 | 이번에는 고치지 않았다 |
| 정부 앱으로 오해하지 않게 스토어 설명에 "정부 기관이 아닙니다"와 자료 출처를 적기 | (추측) 요건은 제출할 때 확인 |
| 아이폰에서 카카오톡으로 로그인: 카카오 네이티브 SDK와 카카오 개발자 설정이 필요 | (공식: [iOS](https://developers.kakao.com/docs/ko/kakaologin/ios)) 이번에는 하지 않았다 |
