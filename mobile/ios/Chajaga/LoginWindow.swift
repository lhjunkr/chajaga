import AuthenticationServices
import WebKit

/// 시스템 로그인 창. 구글은 앱 안의 웹 화면(WKWebView)에서 로그인하는 것을 막는다.
///
/// 웹(js/logins.js)이 { provider, challenge } 를 보내면 창을 열고, 끝나면 { code } 또는 { login: "cancel" | "error" } 를 돌려준다.
/// 이 앱은 로그인 결과를 갖지 않는다. code 는 웹 화면만 아는 값이 있어야 쓸 수 있다(서버의 AppLogin, docs/decisions.md D-088).
final class LoginWindow: NSObject, WKScriptMessageHandlerWithReply, ASWebAuthenticationPresentationContextProviding {
    static let name = "chajagaLogin"
    /// 로그인 창이 앱으로 돌아오는 주소. 이 창만 받으므로 Info.plist 에 등록하지 않는다.
    private static let scheme = "com.chajaga.app"

    private var session: ASWebAuthenticationSession?
    private weak var window: UIWindow?

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage,
                               replyHandler: @escaping @MainActor (Any?, String?) -> Void) {
        // 웹 화면에는 카카오 로그인 화면도 열린다. 찾아가 화면이 부른 것만 받는다
        let from = message.frameInfo.securityOrigin
        guard message.frameInfo.isMainFrame, from.protocol == Links.home.scheme, from.host == Links.home.host,
              session == nil, let window = message.webView?.window,
              let body = message.body as? [String: String], let url = Self.address(body) else {
            return replyHandler(["login": "error"], nil)
        }
        self.window = window
        let session = ASWebAuthenticationSession(url: url, callbackURLScheme: Self.scheme) { [weak self] back, error in
            DispatchQueue.main.async {
                self?.session = nil
                replyHandler(Self.result(back, error), nil)
            }
        }
        session.presentationContextProvider = self
        self.session = session
        if !session.start() {
            self.session = nil
            replyHandler(["login": "error"], nil)
        }
    }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        window ?? ASPresentationAnchor()
    }

    private static func address(_ body: [String: String]) -> URL? {
        guard let provider = body["provider"], provider.range(of: "^[a-z]+$", options: .regularExpression) != nil,
              let challenge = body["challenge"], challenge.range(of: "^[A-Za-z0-9_-]{43}$", options: .regularExpression) != nil else { return nil }
        return URL(string: "/oauth2/authorization/\(provider)?app=\(challenge)", relativeTo: Links.home)?.absoluteURL
    }

    private static func result(_ back: URL?, _ error: Error?) -> [String: String] {
        if let error { return ["login": (error as? ASWebAuthenticationSessionError)?.code == .canceledLogin ? "cancel" : "error"] }
        let items = back.flatMap { URLComponents(url: $0, resolvingAgainstBaseURL: false)?.queryItems } ?? []
        if let code = items.first(where: { $0.name == "code" })?.value { return ["code": code] }
        return ["login": items.first(where: { $0.name == "login" })?.value == "cancel" ? "cancel" : "error"]
    }
}
