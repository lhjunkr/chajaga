import Network
import SafariServices
import UIKit
import WebKit

/// chajaga.com 을 여는 화면. 원래 화면 하나와, 웹이 새 창으로 여는 화면(정책 원문 등)이 같은 클래스를 쓴다.
/// 새 창은 위에 겹쳐 띄운다. 그래서 닫으면 보던 위치와 적던 글이 그대로 남는다.
final class WebViewController: UIViewController {
    private let start: URL?
    private let configuration: WKWebViewConfiguration
    private weak var opener: WebViewController?
    private(set) lazy var webView = WKWebView(frame: .zero, configuration: configuration)
    private lazy var offline = OfflineView { [weak self] in self?.retry() }
    private var failedURL: URL?

    init(start: URL) {
        self.start = start
        configuration = WKWebViewConfiguration()
        configuration.applicationNameForUserAgent = Self.agent
        configuration.userContentController.addScriptMessageHandler(LoginWindow(), contentWorld: .page, name: LoginWindow.name)
        #if DEBUG
        // 끊김 시험: 컴퓨터의 시험용 프록시(offline-proxy.py)를 거치게 해, 프록시를 끄면 앱만 인터넷이 끊긴다
        if #available(iOS 17, *), ProcessInfo.processInfo.environment["CHAJAGA_PROXY"] != nil {
            configuration.websiteDataStore.proxyConfigurations = [ProxyConfiguration(httpCONNECTProxy: .hostPort(host: "127.0.0.1", port: 18999))]
        }
        #endif
        super.init(nibName: nil, bundle: nil)
    }

    /// 웹이 연 새 창. configuration 은 웹킷이 준 것을 그대로 써야 한다.
    private init(popup configuration: WKWebViewConfiguration, opener: WebViewController) {
        start = nil
        self.configuration = configuration
        self.opener = opener
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("스토리보드를 쓰지 않는다") }

    /// 웹(js/install.js)이 "ChajagaApp" 을 보고 홈 화면 추가 안내를 숨긴다.
    private static var agent: String {
        let agent = "Mobile/15E148 ChajagaApp/1.0"
        #if DEBUG
        // 자동 시험이 운영 사용 지표에 섞이지 않게 한다(서버의 UserAgents 가 headless 를 뺀다)
        if ProcessInfo.processInfo.environment["CHAJAGA_TEST"] != nil { return agent + " headless" }
        #endif
        return agent
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .white
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsBackForwardNavigationGestures = true
        // 노치와 홈 표시줄을 피해 그 안쪽에만 그린다. 웹 화면 가운데 아래 여백(safe-area-inset)을 두지 않는 화면이 있어서다
        fill(webView, in: view.safeAreaLayoutGuide)
        fill(offline, in: view.safeAreaLayoutGuide)
        offline.isHidden = true
        if opener != nil {
            navigationItem.rightBarButtonItem = UIBarButtonItem(title: "닫기", style: .done, target: self, action: #selector(closePopup))
        }
        if let start { webView.load(URLRequest(url: start)) }
    }

    private func fill(_ child: UIView, in area: UILayoutGuide) {
        child.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(child)
        NSLayoutConstraint.activate([
            child.topAnchor.constraint(equalTo: area.topAnchor),
            child.bottomAnchor.constraint(equalTo: area.bottomAnchor),
            child.leadingAnchor.constraint(equalTo: area.leadingAnchor),
            child.trailingAnchor.constraint(equalTo: area.trailingAnchor)
        ])
    }

    @objc private func closePopup() {
        dismiss(animated: true)
    }

    private func retry() {
        webView.load(URLRequest(url: failedURL ?? webView.url ?? start ?? Links.home))
    }

    private func showOffline(_ show: Bool) {
        offline.isHidden = !show
        webView.isHidden = show
        offline.watch(show)
    }

    // MARK: - 앱 밖으로

    private func openSafari(_ url: URL) {
        present(SFSafariViewController(url: url), animated: true)
    }

    private func openOtherApp(_ url: URL) {
        UIApplication.shared.open(url, options: [:]) { [weak self] opened in
            guard !opened else { return }
            switch url.scheme?.lowercased() {
            case "tel":
                let number = String(url.absoluteString.dropFirst("tel:".count))
                self?.tell("전화를 걸 수 없는 기기예요", number)
            case "mailto":
                self?.tell("메일 앱을 열 수 없어요", String(url.absoluteString.dropFirst("mailto:".count)))
            default:
                self?.tell("카카오톡을 열 수 없어요", "이 화면에서 카카오계정(이메일 또는 전화번호)으로 로그인해 주세요.")
            }
        }
    }

    private func tell(_ title: String, _ message: String?, done: @escaping () -> Void = {}) {
        let alert = UIAlertController(title: title, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "확인", style: .default) { _ in done() })
        present(alert, or: done)
    }

    /// 웹의 alert · confirm 은 답을 받을 때까지 멈춘다. 창을 띄울 수 없으면 곧바로 답해야 한다.
    private func present(_ alert: UIAlertController, or skip: () -> Void) {
        guard view.window != nil, presentedViewController == nil else { return skip() }
        present(alert, animated: true)
    }
}

// MARK: - 주소 이동

extension WebViewController: WKNavigationDelegate {
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void) {
        // 새 창으로 여는 링크(targetFrame 없음)는 아래 createWebViewWith 가, 페이지 안의 작은 틀은 웹킷이 처리한다
        guard let url = action.request.url, let frame = action.targetFrame, frame.isMainFrame else {
            return decisionHandler(.allow)
        }
        if let opener, Links.isHome(url) {
            decisionHandler(.cancel)
            dismiss(animated: true) { opener.webView.load(URLRequest(url: url)) }
            return
        }
        switch Links.place(of: url) {
        case .inside:
            return decisionHandler(.allow)
        case .safari:
            openSafari(url)
        case .otherApp:
            openOtherApp(url)
        case .blocked:
            break
        }
        decisionHandler(.cancel)
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let error = error as NSError
        // 취소(다른 주소로 바로 이동)와 앱이 막은 이동은 끊김이 아니다
        guard error.domain == NSURLErrorDomain, error.code != NSURLErrorCancelled else { return }
        failedURL = error.userInfo[NSURLErrorFailingURLErrorKey] as? URL
        showOffline(true)
    }

    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        failedURL = nil
        showOffline(false)
    }

    /// 메모리가 모자라 웹 화면이 꺼지면 흰 화면으로 남는다. 다시 연다.
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        retry()
    }
}

// MARK: - 새 창 · 확인 창

extension WebViewController: WKUIDelegate {
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        guard let url = action.request.url else { return nil }
        switch Links.place(of: url) {
        case .inside:
            let popup = WebViewController(popup: configuration, opener: opener ?? self)
            let sheet = UINavigationController(rootViewController: popup)
            sheet.modalPresentationStyle = .fullScreen
            popup.loadViewIfNeeded()
            present(sheet, animated: true)
            return popup.webView
        case .safari:
            openSafari(url)
        case .otherApp:
            openOtherApp(url)
        case .blocked:
            break
        }
        return nil
    }

    func webViewDidClose(_ webView: WKWebView) {
        if opener != nil { closePopup() }
    }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping @MainActor () -> Void) {
        tell(message, nil, done: completionHandler)
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping @MainActor (Bool) -> Void) {
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "취소", style: .cancel) { _ in completionHandler(false) })
        alert.addAction(UIAlertAction(title: "확인", style: .default) { _ in completionHandler(true) })
        present(alert) { completionHandler(false) }
    }
}
