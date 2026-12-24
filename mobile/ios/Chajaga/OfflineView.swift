import Network
import UIKit

/// 인터넷이 끊겨 화면을 열지 못했을 때. 글은 웹의 offline.html 과 같다(웹뷰에서는 서비스 워커가 돌지 않아 앱이 직접 보인다).
final class OfflineView: UIView {
    private let retry: () -> Void
    private var monitor: NWPathMonitor?

    init(retry: @escaping () -> Void) {
        self.retry = retry
        super.init(frame: .zero)
        backgroundColor = .white

        let title = label("인터넷에 연결되지 않았어요", .title2, UIColor(white: 0.1, alpha: 1))
        title.font = UIFontMetrics(forTextStyle: .title2).scaledFont(for: .boldSystemFont(ofSize: 24))
        title.accessibilityTraits = .header
        let text = label("와이파이나 모바일 데이터를 확인해 주세요. 진행 중인 신청은 지워지지 않았어요.", .body, UIColor(white: 0.35, alpha: 1))

        var style = UIButton.Configuration.filled()
        style.title = "다시 시도"
        style.baseBackgroundColor = UIColor(red: 0x6b / 255, green: 0x4e / 255, blue: 0xe6 / 255, alpha: 1)
        style.background.cornerRadius = 14
        let button = UIButton(configuration: style, primaryAction: UIAction { _ in retry() })
        button.heightAnchor.constraint(greaterThanOrEqualToConstant: 52).isActive = true

        let words = UIStackView(arrangedSubviews: [title, text])
        words.axis = .vertical
        words.spacing = 12
        for child in [words, button] {
            child.translatesAutoresizingMaskIntoConstraints = false
            addSubview(child)
            child.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 20).isActive = true
            child.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -20).isActive = true
        }
        NSLayoutConstraint.activate([
            words.topAnchor.constraint(equalTo: safeAreaLayoutGuide.topAnchor, constant: 56),
            button.bottomAnchor.constraint(equalTo: safeAreaLayoutGuide.bottomAnchor, constant: -16)
        ])
    }

    required init?(coder: NSCoder) { fatalError("스토리보드를 쓰지 않는다") }

    /// 보이는 동안 연결을 지켜보다가, 끊겼던 인터넷이 돌아오면 스스로 다시 연다.
    func watch(_ on: Bool) {
        guard on else {
            monitor?.cancel()
            monitor = nil
            return
        }
        guard monitor == nil else { return }
        let monitor = NWPathMonitor()
        var wasOff = false
        monitor.pathUpdateHandler = { [weak self] path in
            if path.status != .satisfied {
                wasOff = true
            } else if wasOff {
                wasOff = false
                self?.retry()
            }
        }
        monitor.start(queue: .main)
        self.monitor = monitor
    }

    private func label(_ text: String, _ style: UIFont.TextStyle, _ color: UIColor) -> UILabel {
        let label = UILabel()
        label.text = text
        label.font = .preferredFont(forTextStyle: style)
        label.adjustsFontForContentSizeCategory = true
        label.textColor = color
        label.numberOfLines = 0
        return label
    }
}
