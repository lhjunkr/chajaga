import Foundation

/// 누른 주소를 어디에서 열지 정한다. 화면을 띄우는 일은 WebViewController 가 한다.
enum Links {
    static let home: URL = {
        #if DEBUG
        // 로그인 시험: 가짜 로그인 회사를 붙인 로컬 서버(./gradlew fakeLogin)를 연다
        if let local = ProcessInfo.processInfo.environment["CHAJAGA_HOME"].flatMap(URL.init(string:)) { return local }
        #endif
        return URL(string: "https://chajaga.com/")!
    }()

    enum Place: Equatable {
        case inside      // 앱 안에서 그대로
        case safari      // 앱 안의 사파리 화면
        case otherApp    // 전화 · 메일 · 카카오톡 · 캘린더 파일
        case blocked
    }

    /// 카카오 로그인 화면. 로그인이 끝나면 chajaga.com 으로 돌아와야 세션 쿠키가 앱에 남으므로 사파리 화면으로 보내지 않는다.
    private static let loginHosts: Set<String> = ["kauth.kakao.com", "accounts.kakao.com"]
    private static let appSchemes: Set<String> = ["tel", "mailto", "kakaotalk", "kakaokompassauth", "kakaolink"]

    static func place(of url: URL) -> Place {
        switch url.scheme?.lowercased() {
        case home.scheme where url.host == home.host:
            if url.path.hasPrefix("/go/") { return .safari }        // 신청 사이트로 넘기는 주소
            if url.pathExtension == "ics" { return .otherApp }      // 캘린더에 넣기는 사파리 앱만 한다(앱 안의 사파리 화면은 빈 화면)
            return .inside
        case "https" where loginHosts.contains(url.host ?? ""):
            return .inside
        case "http", "https":
            return .safari
        case "about":
            return .inside
        case let scheme? where appSchemes.contains(scheme):
            return .otherApp
        default:
            return .blocked
        }
    }

    /// 첫 화면 주소. 새 창에서 이 주소를 누르면 새 창을 닫고 원래 화면에서 연다.
    static func isHome(_ url: URL) -> Bool {
        url.host == home.host && (url.path.isEmpty || url.path == "/")
    }
}
