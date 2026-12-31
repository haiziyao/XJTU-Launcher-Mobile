import Combine
import Foundation

// Automatic reports only accept these fixed public codes. User-authored feedback is a separate, previewed flow.
enum Fault: String, Sendable {
    case route = "A01"
    case network = "A02"
    case redirect = "A03"
    case form = "A04"
    case verification = "A05"
    case authorization = "A06"
    case identity = "A07"
    case client = "A08"
    case login = "A09"
    case loginParse = "A10"
    case bridge = "A11"
    case response = "A12"
    case week = "T01"
    case weekParse = "T02"
    case campus = "C01"
    case campusParse = "C02"
    case recordPage = "L01"
    case recordFormat = "L02"
    case record = "L03"
    case seats = "L04"
    case booking = "L05"
    case controls = "L06"
    case draft = "L07"
    case map = "L08"
    case feed = "S01"
    case site = "S02"
    case page = "S03"
    case resource = "S04"
    case renderer = "S05"
    case cookie = "S06"
    case update = "U01"
    case storage = "D01"
    case profile = "D02"
    case portrait = "D03"
    case export = "D04"

    var message: String {
        let hint = switch self {
        case .network: "连接失败，请检查网络。"
        case .week: "课表未能刷新，请稍后重试。"
        case .weekParse: "无法识别课表内容，请稍后刷新。"
        case .feed: "社区刷新未完成。"
        default: "应用遇到了技术问题，请稍后重试或向管理员反映。"
        }
        return hint + "（\(rawValue)）"
    }
    @MainActor @discardableResult func report() -> String {
        Feedback.shared.record(self)
        return message
    }

    static func classify(_ code: String, operation: String, stage: String? = nil, detail: String? = nil) -> Self? {
        switch code {
        case "Network": return .network
        case "EntryUnavailable": return .route
        case "AuthProtocol", "AuthUnexpected", "Protocol", "Unexpected", "Http":
            if operation != "login" { return classify("Unavailable", operation: operation) }
            if detail?.contains("跳转") == true || detail?.contains("回调") == true { return .redirect }
            if detail?.contains("表单") == true { return .form }
            if detail?.contains("验证") == true { return .verification }
            return .authorization
        case "IdentityMissing": return .identity
        case "ContextInit", "AccountInit", "InvalidRequest": return .client
        case "Bridge": return .bridge
        case "BridgeResponse": return .response
        case "Storage": return .storage
        case "LibraryRecordPage": return .recordPage
        case "LibraryRecordFormat": return .recordFormat
        case "LibraryActionUnknown": return .controls
        case "Parse", "Unavailable", "HTTP", "Unknown":
            if operation == "week" || stage == "timetable" { return code == "Parse" ? .weekParse : .week }
            if operation == "login" { return code == "Parse" ? .loginParse : .login }
            if operation == "openSite" { return .site }
            if operation == "communityFeed" { return .feed }
            return code == "Parse" ? .campusParse : .campus
        default: return nil
        }
    }
}

struct ManualFeedback: Sendable {
    let issue, contact, version: String
    init(issue: String, contact: String) {
        self.issue = issue.trimmingCharacters(in: .whitespacesAndNewlines)
        self.contact = contact.trimmingCharacters(in: .whitespacesAndNewlines)
        let name = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "0"
        version = "iOS \(name) (\(build))"
    }
    var valid: Bool { (10...1800).contains(issue.unicodeScalars.count) && contact.unicodeScalars.count <= 100 }
    var payload: Data? {
        guard valid else { return nil }
        return try? JSONSerialization.data(withJSONObject: [
            "kind": "bug", "title": "iOS 端问题反馈",
            "body": "\(issue)\n\n应用版本　\(version)",
            "contact": contact, "steps": "", "website": "", "consent": true,
        ])
    }
    func submit() async -> Bool {
        guard let payload else { return false }
        return await FeedbackTransport.post(payload)
    }
}

private final class FeedbackTransport: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession, task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
        completionHandler: @escaping @Sendable (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }
    static func submit(_ event: Fault) async -> Bool {
        guard let payload = Feedback.body(event) else { return false }
        return await post(payload)
    }
    static func post(_ payload: Data) async -> Bool {
        #if LAUNCHER_UI_TESTS
        return false
        #else
        let endpoint = URL(string: "https://xjtu-launcher.cn/api/feedback")!
        var request = URLRequest(url: endpoint, timeoutInterval: 5)
        request.httpMethod = "POST"
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.setValue("XJTU-Launcher/iOS", forHTTPHeaderField: "User-Agent")
        request.httpBody = payload
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false
        config.urlCredentialStorage = nil
        let session = URLSession(configuration: config, delegate: FeedbackTransport(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        guard let (data, response) = try? await session.data(for: request),
            (response as? HTTPURLResponse)?.statusCode == 200, data.count <= 2048,
            let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else { return false }
        return object["ok"] as? Bool == true
        #endif
    }
}

@MainActor final class Feedback: ObservableObject {
    static let shared = Feedback()
    private static let key = "feedback_consent_v1"
    @Published private(set) var allowed: Bool?
    @Published var prompt = false
    private let defaults: UserDefaults
    private var pending: Fault?
    private var queue: [Fault] = []
    private var worker: Task<Void, Never>?
    private var attempts: [ContinuousClock.Instant] = []
    private var retryAt: [Fault: ContinuousClock.Instant] = [:]
    private let send: @Sendable (Fault) async -> Bool

    init(
        defaults: UserDefaults = .standard,
        send: @escaping @Sendable (Fault) async -> Bool = FeedbackTransport.submit
    ) {
        self.defaults = defaults
        self.send = send
        allowed = defaults.object(forKey: Self.key) as? Bool
    }

    nonisolated static func body(_ fault: Fault) -> Data? {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "0"
        return try? JSONSerialization.data(withJSONObject: [
            "kind": "bug", "title": "iOS 端自动上报",
            "body": "错误码 \(fault.rawValue) · 版本 \(version)-preview.\(build)",
            "contact": "", "steps": "", "website": "", "consent": true,
        ])
    }
    func decide(_ allow: Bool) {
        defaults.set(allow, forKey: Self.key)
        allowed = allow
        prompt = false
        if allow, let pending { record(pending) }
        pending = nil
        if !allow {
            queue.removeAll()
            worker?.cancel()
        }
    }
    func record(_ event: Fault) {
        guard let allowed else {
            if pending == nil {
                pending = event
                prompt = true
            }
            return
        }
        guard allowed, queue.count < 8, !queue.contains(event) else { return }
        queue.append(event)
        drain()
    }
    private func drain() {
        guard worker == nil, !queue.isEmpty else { return }
        worker = Task {
            defer {
                worker = nil
                drain()
            }
            while !queue.isEmpty && allowed == true && !Task.isCancelled {
                let event = queue.removeFirst()
                let now = ContinuousClock.now
                attempts.removeAll { $0.duration(to: now) >= .seconds(600) }
                guard attempts.count < 3, retryAt[event] ?? now <= now else { continue }
                attempts.append(now)
                let ok = await send(event)
                retryAt[event] = now.advanced(by: .seconds(ok ? 86400 : 600))
            }
        }
    }
}
