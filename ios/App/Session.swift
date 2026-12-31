import Combine
import Foundation

struct SessionError: LocalizedError {
    enum VerificationPoint: String {
        case image = "图形验证码"
        case sms = "短信验证"
        case submitted = "提交二次验证"
    }
    let code: String
    let fault: Fault?
    let feedAccessDenied: Bool
    // Only fixed local hints survive error mapping. Neither enters a feedback payload.
    let httpStatus: Int?
    let verification: VerificationPoint?
    init(_ code: String, fault: Fault? = nil, feedAccessDenied: Bool = false, httpStatus: Int? = nil,
         verification: VerificationPoint? = nil) {
        self.code = code
        self.fault = fault
        self.feedAccessDenied = feedAccessDenied
        self.httpStatus = code == "Http" ? httpStatus.flatMap { (100...599).contains($0) ? $0 : nil } : nil
        self.verification = fault == .verification && code == "Http" ? verification : nil
    }
    var errorDescription: String? {
        if fault == .campus, let httpStatus {
            switch httpStatus {
            case 403: return "本次访问未获允许，请核对登录身份和服务权限。（\(Fault.campus.rawValue)）"
            case 500...599: return "校园服务暂时不可用，请稍后重试。（\(Fault.campus.rawValue)）"
            default: break
            }
        }
        if let fault { return fault.message }
        switch code {
        case "Business": return "学校服务未受理，请检查开放时间和办理条件"
        case "OutcomeUnknown": return "结果尚未确认，请先查业务记录，避免重复提交"
        case "DraftExpired": return "预览已失效，请重新核对"
        case "Unsupported": return "当前身份暂不支持此项查询"
        case "UnsupportedRoute": return "请切换登录线路后重试"
        case "EntryUnavailable": return "无法连接登录入口，请检查网络或切换登录线路"
        case "Network": return "网络连接失败，请检查网络或切换登录线路"
        case "WalletDate": return "账单日期与今天不符，请刷新后再试"
        case "NoSemester": return "所选日期不在已知学期内"
        case "Rejected": return "认证未通过，请核对账号、密码或验证码"
        case "Parse": return "无法识别学校响应，请稍后重试"
        case "SessionExpired", "CredentialsRequired": return "请重新登录校园账号"
        case "IdentityRequired", "IdentityConflict", "Unauthorized": return "请确认本研身份及教务访问权限"
        case "AttachmentSize": return "附件超过 6 MB，请在思源学堂下载"
        case "CaptchaRequired", "MfaRequired": return "需要再次验证，请重试"
        case "LibraryLogin": return "图书馆要求单独认证"
        case "LibraryDenied": return "图书馆座位系统暂未允许访问"
        case "LibraryUnknown": return "预约结果未知，请先查询预约记录"
        case "RoomOptions": return "暂无可用校区或教学楼"
        case "Storage": return "本机安全存储不可用，请检查设备空间和钥匙串权限"
        case "Superseded": return "请求已取消"
        default: return "请求未完成，请稍后重试"
        }
    }
}

struct SessionChallenge: Identifiable, Sendable {
    let id: UInt64
    let kind: String
    let hint: String?
    let image: String?
    let choices: [String]
}

// View-local only. SessionLogin is persisted solely after a successful, remembered login.
struct LoginDraft {
    var name = "" {
        didSet {
            if oldValue != name { password = ""; revealed = false; lastAttempt = nil }
        }
    }
    var password = ""
    var revealed = false
    var lastAttempt: String?
    var channel = "auto"
    var graduate = false
    var remember = true
    var account: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
    mutating func clear() {
        name = ""
        password = ""
        revealed = false
        lastAttempt = nil
    }
}

@MainActor final class SchoolSession: ObservableObject {
    let library = LibraryQueue()
    let feedback: Feedback?
    typealias Payload = [String: Any]
    typealias Transport = @Sendable (String) async throws -> String

    @Published private(set) var account: String?
    @Published private(set) var sessionID: UInt64?
    @Published private(set) var postgraduate = false
    @Published private(set) var policy = "auto"
    @Published private(set) var remember = true
    @Published private(set) var restoring = true
    @Published private(set) var clearingLogin = false
    @Published private(set) var cleanupPending = false
    @Published private(set) var loginResetID = 0
    var verifyingLogin: Bool { loginActive && challenge != nil }
    @Published private(set) var busy = false
    @Published private(set) var error: String?
    @Published private(set) var status: String?
    @Published private(set) var syncingMonday: Int?
    func savedAt(_ day: Int) -> Int64? {
        weeks.first { $0.monday == CampusDay.monday(day) }?.fetchedAt
    }
    @Published private(set) var challenge: SessionChallenge?
    @Published private(set) var lessons = [Int: [DemoLesson]]()
    @Published private(set) var terms: [ClosedRange<Int>] = []
    var isLoggedIn: Bool { sessionID != nil }
    var offline: Bool { account != nil && !isLoggedIn }
    var accountScope: String {
        guard let account else { return "demo" }
        return SessionLogin(name: account, password: "", policy: policy, postgraduate: postgraduate).scope
    }

    private let transport: Transport
    private let store: any SessionPersistence
    private var generation = 0
    private var requestNumber = 0
    private var weeks: [SessionWeek] = []
    private var fresh = Set<Int>()
    private var continuation: CheckedContinuation<String?, Never>?
    private var timeout: Task<Void, Never>?
    private var loginActive = false
    private(set) var verificationContext: String?
    private var loginChallengeKind: String?

    private func loginFailure(_ failure: Error, policy: String) -> String {
        if let issue = failure as? SessionError, issue.code == "Network" {
            return "连接失败，请检查网络或切换通道后重试。（\(Fault.network.rawValue)）"
        }
        if let issue = failure as? SessionError {
            if issue.fault == .route {
                let advice = switch policy {
                case "direct": "直连入口暂时不可用。请检查校园网，校外可试「自动」或 WebVPN。"
                case "webvpn": "WebVPN 入口暂时不可用。请检查网络，校内可试「自动」或「直连」。"
                default: "登录入口暂时不可用，请检查网络或切换通道后重试。"
                }
                return advice + "（\(Fault.route.rawValue)）"
            }
            if issue.fault == .verification, let status = issue.httpStatus, (500...599).contains(status) {
                let advice = switch (issue.verification, loginChallengeKind) {
                case (.image, _): "验证图片暂时无法加载，请稍后重新登录。"
                case (.sms, "confirmSms"): "无法确认短信是否发出。请勿连续获取，稍后重新登录。"
                case (.submitted, _), (.sms, "sms"): "验证结果尚未确认，请稍后重新登录。如需验证码，请使用新收到的验证码。"
                default: "学校验证服务暂时不可用，请稍后重新登录。"
                }
                return advice + "（\(Fault.verification.rawValue)）"
            }
        }
        guard (failure as? SessionError)?.code == "Rejected" else { return failure.localizedDescription }
        switch loginChallengeKind {
        case "confirmSms": return "学校未能发送验证码，请稍后重新登录"
        case "sms": return "短信验证未通过，请核对验证码后重新登录"
        case "captcha": return "图形验证未通过，请核对验证码和登录信息"
        case "identity": return "所选身份验证未通过，请重新选择"
        default: return "登录未通过，请检查账号和密码"
        }
    }

    init(
        store: any SessionPersistence = SessionStore(),
        feedback: Feedback? = nil,
        transport: @escaping Transport = { try await mobileRequest(json: $0) }
    ) {
        self.store = store
        self.feedback = feedback
        self.transport = transport
    }

    private func technical(_ fault: Fault, code: String = "Parse") -> SessionError {
        feedback?.record(fault)
        return SessionError(code, fault: fault)
    }

    private func call(_ payload: Payload) async throws -> Payload {
        guard JSONSerialization.isValidJSONObject(payload) else { throw SessionError("Parse") }
        let input = try JSONSerialization.data(withJSONObject: payload)
        let result: String
        do { result = try await transport(String(decoding: input, as: UTF8.self)) } catch {
            if error is CancellationError || Task.isCancelled { throw CancellationError() }
            throw SessionError("Unavailable", fault: .bridge)
        }
        guard let body = try? JSONSerialization.jsonObject(with: Data(result.utf8)) as? Payload else {
            throw SessionError("Parse")
        }
        return body
    }

    private func resume(_ value: String?, id: UInt64) {
        guard challenge?.id == id else { return }
        timeout?.cancel()
        timeout = nil
        let pending = continuation
        continuation = nil
        challenge = nil
        busy = loginActive
        pending?.resume(returning: value)
    }

    func answer(_ value: String) {
        if let id = challenge?.id { resume(value, id: id) }
    }
    func cancel() {
        if loginActive {
            loginResetID &+= 1
            verificationContext = nil
        }
        if let id = challenge?.id {
            resume(nil, id: id)
        } else if loginActive {
            generation += 1
            busy = false
            loginActive = false
            restoring = false
            if offline { status = "离线 · 请重新登录" }
        }
    }

    private func prompt(_ item: SessionChallenge) async -> String? {
        await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                self.continuation = continuation
                busy = false
                challenge = item
                timeout = Task { [weak self] in
                    do { try await Task.sleep(for: .seconds(178)) } catch { return }
                    self?.resume(nil, id: item.id)
                }
            }
        } onCancel: {
            Task { @MainActor [weak self] in self?.resume(nil, id: item.id) }
        }
    }

    // Login, week and campus calls all use Rust's one-shot prompt IDs.
    private func exchange(_ initial: Payload, interactive: Bool) async throws -> Payload {
        let ticket = generation
        var request = initial
        let operation = initial["op"] as? String
        // Map/list reads can recover once. Report only the final failure in LibraryQueue.
        let library = ["libraryBooking", "areas", "seats"].contains(initial["kind"] as? String ?? "")
        func failure(_ code: String, _ fault: Fault?, feedAccessDenied: Bool = false, httpStatus: Int? = nil,
                     verification: SessionError.VerificationPoint? = nil) -> SessionError {
            if let fault, !library { feedback?.record(fault) }
            return SessionError(code, fault: fault, feedAccessDenied: feedAccessDenied, httpStatus: httpStatus,
                                verification: verification)
        }
        try Task.checkCancellation()
        while true {
            let body: Payload
            do { body = try await call(request) }
            catch {
                guard generation == ticket, !Task.isCancelled, !(error is CancellationError)
                else { throw CancellationError() }
                let issue = error as? SessionError
                throw failure(issue?.code ?? "Parse", issue?.fault ?? .response)
            }
            let id = body["id"] as? UInt64
            if generation != ticket || Task.isCancelled {
                if let id { _ = try? await call(["op": "cancel", "id": id]) }
                if operation == "login", let active = body["session"] as? UInt64 {
                    _ = try? await call(["op": "logout", "session": active])
                }
                if operation == "openSite", let token = initial["token"] as? String,
                    let active = initial["session"] as? UInt64
                {
                    _ = try? await call(["op": "closeSite", "session": active, "token": token])
                }
                throw CancellationError()
            }
            switch body["status"] as? String {
            case "challenge":
                guard let id else { throw failure("Parse", .response) }
                guard interactive, challenge == nil, let kind = body["kind"] as? String else {
                    _ = try? await call(["op": "cancel", "id": id])
                    throw SessionError("MfaRequired")
                }
                if operation == "login" { loginChallengeKind = kind }
                let item = SessionChallenge(
                    id: id, kind: kind, hint: body["hint"] as? String,
                    image: body["image"] as? String, choices: body["choices"] as? [String] ?? [])
                guard let value = await prompt(item), generation == ticket, !Task.isCancelled else {
                    _ = try? await call(["op": "cancel", "id": id])
                    throw CancellationError()
                }
                request = ["op": "answer", "id": id, "value": value]
            case "error":
                let code = body["code"] as? String ?? "Unavailable"
                let fault = Fault.classify(code, operation: operation ?? "", stage: body["stage"] as? String,
                                           detail: body["detail"] as? String)
                // Only this fixed flag crosses into the feed UI, never the response text.
                let access = operation == "communityFeed" && body["feedStage"] as? String == "access"
                throw failure(code, fault, feedAccessDenied: access, httpStatus: body["httpStatus"] as? Int,
                              verification: SessionError.VerificationPoint(rawValue: body["detail"] as? String ?? ""))
            case "ok": return body
            default:
                throw failure("Parse", .response)
            }
        }
    }

    func request(_ body: Payload, interactive: Bool = true) async throws -> Payload {
        guard let active = sessionID else { throw SessionError("CredentialsRequired") }
        guard let op = body["op"] as? String,
            ["week", "campus", "openSite", "closeSite", "communityFeed"].contains(op)
        else { throw SessionError("Rejected") }
        if let supplied = body["session"] as? UInt64, supplied != active { throw CancellationError() }
        var payload = body
        payload["session"] = active
        do {
            let result = try await exchange(payload, interactive: interactive)
            guard active == sessionID else { throw CancellationError() }
            return result
        } catch let issue as SessionError {
            if active == sessionID && ["SessionExpired", "CredentialsRequired"].contains(issue.code) {
                generation += 1
                sessionID = nil
                cancel()
                status = issue.localizedDescription
                _ = try? await call(["op": "logout", "session": active])
            }
            throw issue
        }
    }

    func campus(_ kind: String, params: Payload? = nil, interactive: Bool = true) async throws -> Payload {
        var input: Payload = ["op": "campus", "kind": kind]
        if let params { input["params"] = params }
        if ["catalog","busLines","departments","teachers","textbooks","runningRules","venueProjects","venueAvailability","notices"].contains(kind) {
            return try await exchange(input, interactive: false)
        }
        return try await request(input, interactive: interactive)
    }

    func restore() async {
        guard restoring, !loginActive else { return }
        let ticket = generation
        defer { restoring = false }
        do {
            guard let (saved, snapshot) = try await store.restore(), generation == ticket else { return }
            account = saved.name
            postgraduate = saved.postgraduate
            policy = saved.policy
            if let snapshot, snapshot.scope == accountScope {
                weeks = Array(snapshot.weeks.suffix(6))
                // Older snapshots may carry different calendars on different weeks.
                let latest = weeks.sorted { $0.fetchedAt > $1.fetchedAt }.flatMap { $0.terms ?? [] }
                publishWeeks(calendar: latest)
            }
            restoring = false
            remember = !saved.password.isEmpty
            status = saved.password.isEmpty ? "离线 · 请重新登录" : "正在恢复登录"
            if !saved.password.isEmpty { await beginLogin(saved, remember: true, automatic: true) }
        } catch {
            guard generation == ticket else { return }
            if (error as? SessionError)?.code == "CleanupPending" {
                cleanupPending = true
                self.error = technical(.storage, code: "Storage").localizedDescription
            } else {
                self.error = technical(.profile, code: "Storage").localizedDescription
            }
        }
    }

    func login(name: String, password: String, policy: String, postgraduate: Bool, remember: Bool = true) async {
        let credential = SessionLogin(
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            password: password, policy: policy, postgraduate: postgraduate)
        await beginLogin(credential, remember: remember, automatic: false)
    }

    private func beginLogin(_ login: SessionLogin, remember: Bool, automatic: Bool) async {
        guard !isLoggedIn, !loginActive, !clearingLogin, challenge == nil else { return }
        generation += 1
        let ticket = generation
        loginActive = true
        let route = ["direct": "直连", "webvpn": "WebVPN"][login.policy] ?? "自动"
        verificationContext = (login.postgraduate ? "研究生" : "本科生") + " · " + route
        loginChallengeKind = nil
        busy = true
        error = nil
        defer {
            if ticket == generation {
                busy = false
                loginActive = false
                verificationContext = nil
                if offline { status = "离线 · 请重新登录" }
            }
        }
        do {
            let body = try await exchange(
                [
                    "op": "login", "username": login.name, "password": login.password,
                    "policy": login.policy, "postgraduate": login.postgraduate, "device": "Launcher iOS",
                ], interactive: true)
            guard let active = body["session"] as? UInt64 else { throw technical(.loginParse) }
            guard ticket == generation else {
                _ = try? await call(["op": "logout", "session": active])
                return
            }
            if login.scope != accountScope {
                weeks = []
                lessons = [:]
                terms = []
            }
            fresh.removeAll()
            self.remember = remember
            policy = login.policy
            postgraduate = login.postgraduate
            account = login.name
            sessionID = active
            status = nil
            do {
                if remember { try await store.save(login) } else { try await store.clear() }
                if ticket == generation { cleanupPending = false }
            } catch {
                if ticket == generation { status = technical(.storage, code: "Storage").localizedDescription }
            }
        } catch is CancellationError {
            return
        } catch {
            guard ticket == generation else { return }
            self.error = loginFailure(error, policy: login.policy)
            if automatic, loginChallengeKind == nil, (error as? SessionError)?.code == "Rejected" {
                self.remember = false
                var saved = login
                saved.password = ""
                try? await store.save(saved)
            }
        }
    }

    func logout() async {
        guard !clearingLogin else { return }
        let active = sessionID
        generation += 1
        let ticket = generation
        loginActive = false
        verificationContext = nil
        cancel()
        busy = false
        restoring = false
        sessionID = nil
        account = nil
        postgraduate = false
        policy = "auto"
        weeks = []
        fresh.removeAll()
        lessons = [:]
        terms = []
        error = nil
        status = nil
        await clearLogin(ticket)
        if let active { _ = try? await call(["op": "logout", "session": active]) }
    }

    func retryCleanup() async {
        guard cleanupPending, !clearingLogin, !loginActive, account == nil else { return }
        await clearLogin(generation)
    }

    private func clearLogin(_ ticket: Int) async {
        clearingLogin = true
        defer { clearingLogin = false }
        do {
            try await store.clear()
            if ticket == generation { cleanupPending = false; error = nil }
        } catch {
            if ticket == generation {
                cleanupPending = true
                self.error = technical(.storage, code: "Storage").localizedDescription
            }
        }
    }

    private func dayIndex(_ value: String) -> Int? {
        let parts = value.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3, let date = CampusDay.calendar.date(
            from: DateComponents(year: parts[0], month: parts[1], day: parts[2])) else { return nil }
        let result = CampusDay.index(date)
        return CampusDay.iso(result) == value ? result : nil
    }

    // Higher-priority ranges come first. A corrected term replaces any
    // overlapping legacy range, while adjacent semesters remain independent.
    private func publishWeeks(calendar: [ClosedRange<Int>]) {
        var bounds: [ClosedRange<Int>] = []
        for term in calendar where !bounds.contains(where: { $0.overlaps(term) }) {
            bounds.append(term)
            if bounds.count == 12 { break }
        }
        // Keep one account calendar in the existing snapshot format. Transfer
        // it to the last week on every update, even after an offline eviction.
        for index in weeks.indices { weeks[index].terms = index == weeks.count - 1 ? bounds : nil }
        var result: [Int: [DemoLesson]] = [:]
        for week in weeks {
            let dates = Dictionary(uniqueKeysWithValues: (week.monday..<(week.monday + 7)).map { (CampusDay.iso($0), $0) })
            for row in week.courses {
                guard let day = dates[row.date], row.start >= 1, row.end >= row.start, row.end <= 16 else {
                    continue
                }
                result[day, default: []].append(
                    DemoLesson(
                        date: row.date, title: row.title, room: row.room,
                        start: row.start, end: row.end))
            }
        }
        if terms != bounds { terms = bounds }
        lessons = result
    }

    func syncWeek(_ day: Int, force: Bool = false) async {
        guard let active = sessionID else { return }
        let monday = CampusDay.monday(day)
        requestNumber += 1
        let current = requestNumber
        syncingMonday = nil
        if !force, fresh.contains(monday), let week = weeks.first(where: { $0.monday == monday }),
            (0..<300).contains(Date().timeIntervalSince1970 - Double(week.fetchedAt) / 1000)
        {
            status = nil
            return
        }
        // Keep the visible snapshot, but only a successful response can make it fresh again.
        fresh.remove(monday)
        syncingMonday = monday
        let range = CampusDay.weekRange(day)
        status = "正在同步" + range + (savedAt(monday) == nil ? "…" : "，保留上次课表。")
        defer { if current == requestNumber { syncingMonday = nil } }
        do {
            let body = try await request(["op": "week", "monday": CampusDay.iso(monday), "force": force])
            guard current == requestNumber, active == sessionID else { return }
            guard let rows = body["courses"] as? [Payload], let fetched = body["fetchedAt"] as? Int64 else {
                throw SessionError("Parse")
            }
            let courses = try JSONDecoder().decode(
                [SessionWeek.Lesson].self, from: JSONSerialization.data(withJSONObject: rows))
            let dates = Set((monday..<(monday + 7)).map(CampusDay.iso))
            guard
                courses.allSatisfy({
                    dates.contains($0.date) && $0.start > 0 && $0.start <= $0.end && $0.end <= 16
                })
            else {
                throw SessionError("Parse")
            }
            weeks.removeAll { $0.monday == monday }
            let bounds = (body["terms"] as? [[String]] ?? []).compactMap { pair -> ClosedRange<Int>? in
                guard pair.count == 2, let first = dayIndex(pair[0]), let last = dayIndex(pair[1]),
                    first <= last else { return nil }
                return CampusDay.monday(first)...last
            }
            weeks.append(SessionWeek(monday: monday, fetchedAt: fetched, courses: courses, terms: nil))
            if weeks.count > 6 { fresh.remove(weeks.removeFirst().monday) }
            let offline = body["offline"] as? Bool == true
            if offline {
                fresh.remove(monday)
                status = "离线 · 正在显示缓存课表"
            } else {
                fresh.insert(monday)
                status = nil
            }
            publishWeeks(calendar: offline ? terms + bounds : bounds + terms)
            if remember {
                let snapshot = SessionSnapshot(scope: accountScope, weeks: weeks)
                do { try await store.saveWeeks(snapshot) } catch {
                    if active == sessionID && current == requestNumber { status = technical(.storage, code: "Storage").localizedDescription }
                }
            }
        } catch {
            if current == requestNumber, active == sessionID {
                if error is CancellationError { status = nil }
                else if let issue = error as? SessionError, issue.code != "Parse" || issue.fault != nil {
                    status = issue.localizedDescription
                } else { status = technical(.weekParse).localizedDescription }
                if let text = status {
                    status = text + (savedAt(day) == nil ? " · " + range + "没有本地缓存" : " · 仍显示上次同步的课表")
                }
            }
        }
    }
}
