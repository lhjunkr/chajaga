import XCTest

/// 시뮬레이터에서 운영 화면(chajaga.com)을 실제로 눌러 보고 캡처한다. CI 에서는 빌드만 하고 돌리지 않는다(운영 서버 · 그날의 정책에 기대기 때문).
/// 문장으로 찾기는 유료 AI 를 부르므로 비워 둔다. 로그인은 카카오 화면이 열리는 데까지만 본다.
final class AppFlowTests: XCTestCase {
    private var app: XCUIApplication!
    private var web: XCUIElement { app.webViews.firstMatch }

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchEnvironment["CHAJAGA_TEST"] = "1"
    }

    override func tearDown() {
        shot("99-마지막")
        print("TREE-BEGIN", app.debugDescription, "TREE-END")
    }

    func test조건부터_신청과_외부_사이트까지() {
        app.launch()
        recommend()
        shot("04-추천")
        begin.tap()
        answerUntil("신청하러 가기")
        shot("06-자격-결과")
        button("신청하러 가기").tap()
        let open = web.links.matching(NSPredicate(format: "label ENDSWITH ' 열기'")).firstMatch
        if !open.waitForExistence(timeout: 5) {
            shot("07-서류")
            button("다음").tap()
        }
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        shot("08-신청-순서")
        open.tap()
        let close = app.buttons["완료"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 15), "사파리 화면")
        sleep(6)
        shot("09-외부-사이트")
        close.tap()
        XCTAssertTrue(open.waitForExistence(timeout: 5), "보던 자리로 돌아온다")
        sleep(1)
        shot("10-돌아옴")
    }

    func test왼쪽_끝을_밀어_앞_질문으로() throws {
        app.launch()
        recommend("경기")
        // 12/25 에 질문이 4개이던 정책. 추천에서 빠지면 질문이 있는 다른 정책 이름으로 바꾼다
        let policy = web.buttons.matching(NSPredicate(format: "label CONTAINS '면접정장'")).firstMatch
        try XCTSkipUnless(policy.waitForExistence(timeout: 3), "추천에 질문이 있는 정책이 없다")
        web.swipeUp(velocity: .slow)   // 아래 메뉴에 가리지 않게
        sleep(1)
        policy.tap()
        button("네").tap()
        sleep(1)
        shot("20-자격-질문-2")
        let second = heading
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.4))
        edge.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.4)))
        sleep(2)
        shot("21-밀어서-질문-1")
        XCTAssertNotEqual(heading, second)
        XCTAssertTrue(web.switches["네"].firstMatch.exists, "앞 질문에 고른 답이 표시된다")
    }

    func test정책_원문은_새_창으로_열고_닫는다() {
        app.launch()
        recommend()
        begin.tap()
        XCTAssertTrue(web.buttons["더보기"].firstMatch.waitForExistence(timeout: 10))
        web.buttons["더보기"].firstMatch.tap()
        let original = web.descendants(matching: .any)["정책 원문 전체"].firstMatch
        XCTAssertTrue(original.waitForExistence(timeout: 5))
        original.tap()
        let close = app.navigationBars.buttons["닫기"]
        XCTAssertTrue(close.waitForExistence(timeout: 10))
        sleep(2)
        shot("50-정책-원문")
        let calendar = web.links["캘린더 파일 (.ics)"].firstMatch
        if calendar.exists {
            calendar.tap()
            sleep(4)
            shot("51-캘린더")
            app.activate()
        }
        let start = web.links.matching(NSPredicate(format: "label IN {'이 정책으로 시작', '내 조건으로 다른 정책 찾기'}")).firstMatch
        XCTAssertTrue(start.waitForExistence(timeout: 5))
        start.tap()
        XCTAssertTrue(close.waitForNonExistence(timeout: 10), "새 창이 닫히고 원래 화면에서 연다")
        sleep(2)
        shot("52-새-창에서-시작")
    }

    func test카카오_로그인_화면() {
        app.launch()
        browse()
        web.links.matching(NSPredicate(format: "label BEGINSWITH '내 정보'")).firstMatch.tap()
        XCTAssertTrue(button("카카오 로그인").exists)
        sleep(1)
        shot("30-진행-중")
        button("카카오 로그인").tap()
        XCTAssertTrue(web.textFields.firstMatch.waitForExistence(timeout: 15), "카카오 로그인 화면")
        sleep(1)
        shot("31-카카오-로그인")
    }

    /// 가짜 구글로 로그인 창을 열고 돌아온다. 먼저 `./gradlew fakeLogin` 을 켜 둔다. 꺼져 있으면 건너뛴다.
    func test구글_로그인_창() throws {
        let home = "http://localhost:8091/"
        try XCTSkipUnless((try? Data(contentsOf: URL(string: home + "health")!)) != nil, "./gradlew fakeLogin 이 꺼져 있다")
        app.launchEnvironment["CHAJAGA_HOME"] = home
        app.launch()
        button("Google로 계속하기").tap()
        let ask = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch
        XCTAssertTrue(ask.waitForExistence(timeout: 10), "시스템이 로그인 창을 열지 묻는다")
        shot("70-로그인-묻기")
        sleep(1)   // 뜨는 도중에 누르면 듣지 않는다
        ask.buttons["취소"].tap()
        XCTAssertTrue(web.staticTexts.matching(NSPredicate(format: "label CONTAINS '취소했어요'")).firstMatch.waitForExistence(timeout: 10), "그만두면 취소로 알린다")
        shot("71-취소")
        button("Google로 계속하기").tap()
        XCTAssertTrue(ask.waitForExistence(timeout: 10))
        sleep(1)
        ask.buttons["계속"].tap()
        XCTAssertTrue(web.textFields["만 나이"].waitForExistence(timeout: 20), "로그인하면 내 조건")
        web.links.matching(NSPredicate(format: "label BEGINSWITH '내 정보'")).firstMatch.tap()
        XCTAssertTrue(button("로그아웃").exists)
        shot("72-로그인됨")
        button("로그아웃").tap()
    }

    func test전체_보기와_메일_주소() {
        app.launch()
        browse()
        web.links["전체"].firstMatch.tap()
        XCTAssertTrue(web.links["이용약관"].firstMatch.waitForExistence(timeout: 10))
        sleep(2)
        shot("60-전체-보기")
        // 시뮬레이터에는 메일 앱이 없다 → 주소를 알려 준다
        web.links.matching(NSPredicate(format: "label BEGINSWITH '문의'")).firstMatch.tap()
        XCTAssertTrue(app.alerts["메일 앱을 열 수 없어요"].waitForExistence(timeout: 5))
        app.alerts.buttons["확인"].tap()
    }

    func test인터넷_끊김() throws {
        let off = "/tmp/chajaga-offline"
        app.launchEnvironment["CHAJAGA_PROXY"] = "1"
        FileManager.default.createFile(atPath: off, contents: nil)
        app.launch()
        let retry = app.buttons["다시 시도"]
        XCTAssertTrue(retry.waitForExistence(timeout: 20))
        shot("40-인터넷-끊김")
        retry.tap()
        sleep(3)
        XCTAssertTrue(retry.exists, "아직 끊겨 있다")
        try FileManager.default.removeItem(atPath: off)
        retry.tap()
        XCTAssertTrue(web.textFields["만 나이"].waitForExistence(timeout: 20), "offline-proxy.py 를 먼저 켠다")
        XCTAssertFalse(retry.exists)
        shot("41-다시-연결")
    }

    // MARK: -

    /// 1순위 정책의 버튼. 전에 시작한 정책이면 이름이 다르다.
    private var begin: XCUIElement {
        web.buttons.matching(NSPredicate(format: "label IN {'자격 확인하기', '이어서 하기'}")).firstMatch
    }

    private func recommend(_ place: String = "서울") {
        browse()
        let age = web.textFields["만 나이"]
        XCTAssertTrue(age.waitForExistence(timeout: 20))
        shot("01-조건")
        age.tap()
        age.typeText("25")
        sleep(1)
        shot("02-키보드")
        app.buttons["완료"].tap()
        choose("사는 곳", place)
        choose("취업 상태", "미취업자")
        shot("03-조건-입력")
        button("저장하고 다음").tap()
        button("정책 찾기").tap()
        XCTAssertTrue(begin.waitForExistence(timeout: 10))
        sleep(1)
    }

    /// 처음 여는 앱은 시작 화면이다. 둘러보기를 고른 적이 있으면 나오지 않는다.
    private func browse() {
        let skip = web.buttons["로그인 없이 둘러보기"].firstMatch
        if skip.waitForExistence(timeout: 15) { skip.tap() }
    }

    /// 화면 제목. 질문 화면에서는 질문이다.
    private var heading: String {
        web.otherElements.matching(NSPredicate(format: "label ENDSWITH '찾아가'")).firstMatch.label
    }

    private func choose(_ field: String, _ option: String) {
        web.otherElements.matching(NSPredicate(format: "label == %@ AND value != nil", field)).firstMatch.tap()
        let item = app.buttons[option].firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 5), option)
        item.tap()
        sleep(1)
    }

    private func answerUntil(_ goal: String) {
        for step in 0..<15 {
            if web.buttons[goal].firstMatch.waitForExistence(timeout: 2) { return }
            let yes = web.buttons["네"].firstMatch
            guard yes.exists else { break }
            if step == 0 { shot("05-자격-질문") }
            yes.tap()
            sleep(1)
        }
        XCTFail("\(goal) 버튼이 나오지 않음")
    }

    private func button(_ name: String) -> XCUIElement {
        let found = web.buttons[name].firstMatch
        XCTAssertTrue(found.waitForExistence(timeout: 10), name)
        return found
    }

    private func shot(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
