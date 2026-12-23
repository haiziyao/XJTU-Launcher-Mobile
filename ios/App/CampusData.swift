import Combine
import Foundation

enum CampusService: String, CaseIterable, Identifiable {
    case grades = "成绩"
    case exams = "考试"
    case homework = "作业"
    case timetable = "课表"
    case wallet = "校园卡"
    case rooms = "空闲教室"
    case library = "图书馆"
    case notices = "校园公告"
    var id: String { rawValue }
    var symbol: String {
        switch self {
        case .grades: return "graduationcap"
        case .exams: return "calendar.badge.clock"
        case .homework: return "list.bullet.clipboard"
        case .timetable: return "calendar"
        case .wallet: return "wallet.pass"
        case .rooms: return "building.2"
        case .library: return "books.vertical"
        case .notices: return "megaphone"
        }
    }
    var hint: String {
        switch self {
        case .grades: return "各学期课程成绩"
        case .exams: return "本学期考试安排"
        case .homework: return "思源学堂待办"
        case .timetable: return "查看周课表"
        case .wallet: return "余额与本月流水"
        case .rooms: return "按校区、楼宇和节次筛选"
        case .library: return "查询各分区空座"
        case .notices: return "校内通知与原文"
        }
    }
}

struct CampusChoice: Identifiable, Decodable {
    let id, name: String
}

struct CampusOptions: Decodable {
    let campuses, buildings: [CampusChoice]
}

struct CampusRecord: Identifiable {
    let id = UUID()
    let title: String
    var detail = ""
    var value = ""
    var term: String?
    var fields: [(String, String)] = []
    var event: Reminder?
    var url: URL?
}

enum CampusQuery: Hashable {
    case grades, exams, homework, wallet, roomOptions
    case notices(String)
    case rooms(String, String, String, Int)

    var request: (String, [String: Any]?) {
        switch self {
        case .grades: return ("grades", nil)
        case .exams: return ("exams", nil)
        case .homework: return ("homework", nil)
        case .wallet: return ("wallet", [:])
        case .roomOptions: return ("roomOptions", [:])
        case .notices(let channel): return ("notices", ["channel": channel])
        case .rooms(let campus, let building, let date, let start):
            return ("rooms", ["campus": campus, "building": building, "date": date, "start": start])
        }
    }

    var lifetime: Duration {
        switch self {
        case .wallet, .rooms: return .seconds(60)
        default: return .seconds(300)
        }
    }
}

struct CampusPage {
    struct InvalidResponse: LocalizedError {
        var errorDescription: String? { "校园服务返回的数据格式有误" }
    }
    var rows: [CampusRecord] = []
    var summary: String?
    var note: String?
    var options: CampusOptions?
    var partialWallet = false
    private static let noticeHosts: Set<String> = [
        "dean.xjtu.edu.cn", "gs.xjtu.edu.cn", "xsc.xjtu.edu.cn", "nic.xjtu.edu.cn",
    ]
    let saved = ContinuousClock.now
    let day = CampusDay.index(Date())

    static func formatter(_ pattern: String) -> DateFormatter {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.calendar = CampusDay.calendar
        fmt.timeZone = CampusDay.calendar.timeZone
        fmt.dateFormat = pattern
        return fmt
    }

    init(query: CampusQuery, response: [String: Any]) throws {
        typealias Object = [String: Any]
        func field(_ row: Object, _ key: String) -> String? {
            if let value = row[key] as? NSNumber { return value.stringValue }
            guard let string = row[key] as? String, !string.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            else { return nil }
            return string
        }
        func join(_ fields: String?...) -> String {
            fields.compactMap { $0 }.joined(separator: " · ")
        }
        func money(_ value: Any?) -> String {
            guard let n = value as? NSNumber else { return "暂不可用" }
            let cents = n.int64Value
            return (cents < 0 ? "−¥" : "¥") + String(cents.magnitude / 100)
                + String(format: ".%02d", Int(cents.magnitude % 100))
        }
        let items: [Object]
        switch query {
        case .roomOptions:
            guard let data = response["data"] as? Object else { throw InvalidResponse() }
            options = try JSONDecoder().decode(
                CampusOptions.self, from: JSONSerialization.data(withJSONObject: data))
            return
        case .wallet:
            guard let data = response["data"] as? Object else { throw InvalidResponse() }
            partialWallet = ["balance", "today", "spent"].contains { !(data[$0] is NSNumber) }
            summary = "余额 " + money(data["balance"])
            note = "今日支出 " + money(data["today"]) + "　 本月支出 " + money(data["spent"])
            guard let transactions = data["transactions"] as? [Object] else {
                partialWallet = true
                note = (note ?? "") + "\n本月流水暂不可用"
                return
            }
            items = transactions
        case .rooms, .notices:
            guard let data = response["data"] as? [Object] else { throw InvalidResponse() }
            items = data
            if case .rooms = query {
                summary = "\(items.count) 间"
                note = "仅按排课判断，请以现场使用情况为准"
            }
        default:
            guard let records = response["items"] as? [Object] else { throw InvalidResponse() }
            items = records
        }
        let date = Self.formatter("yyyy-MM-dd")
        let local = Self.formatter("yyyy-MM-dd HH:mm")
        let clock = Self.formatter("HH:mm")
        let iso = ISO8601DateFormatter()
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        rows = try items.map { row in
            func text(_ key: String) -> String? { field(row, key) }
            func required(_ key: String) throws -> String {
                guard let value = text(key) else { throw InvalidResponse() }
                return value
            }
            switch query {
            case .grades:
                let term = try required("term")
                let score = text("score") ?? "待公布"
                let passed = (row["passed"] as? Bool).map { $0 ? "通过" : "未通过" }
                return CampusRecord(
                    title: try required("course"),
                    detail: join(term, text("credits").map { "\($0) 学分" }, text("gpa").map { "绩点 \($0)" }),
                    value: score, term: term,
                    fields: [
                        ("学期", term), ("课程代码", text("code") ?? "—"),
                        ("成绩", score), ("学分", text("credits") ?? "—"), ("绩点", text("gpa") ?? "—"),
                        ("结果", passed ?? "—"),
                    ])
            case .exams:
                let title = try required("course")
                let rawDay = try required("date").trimmingCharacters(in: .whitespacesAndNewlines)
                let prefix = String(rawDay.prefix(10)).replacingOccurrences(of: "/", with: "-")
                let parsed = date.date(from: prefix).flatMap { date.string(from: $0) == prefix ? $0 : nil }
                let day = parsed == nil ? rawDay : prefix
                let time = text("time").flatMap { raw -> String? in
                    guard parsed != nil else { return raw }
                    var value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                    if value.prefix(10).replacingOccurrences(of: "/", with: "-") == day {
                        value.removeFirst(10)
                    }
                    let range = value.prefix { $0 != "(" && $0 != "（" }.trimmingCharacters(in: .whitespacesAndNewlines)
                    return range.isEmpty ? nil : range
                }
                return CampusRecord(
                    title: title, detail: join(day, time, text("location")),
                    fields: [
                        ("日期", day), ("时间", time ?? "待定"), ("考场", text("location") ?? "待定"),
                        ("座位", text("seat") ?? "未提供"),
                    ],
                    event: parsed.map {
                        Reminder(title: title, day: CampusDay.index($0), exam: true,
                                 time: time, detail: text("location"))
                    })
            case .homework:
                let title = try required("title")
                let raw = text("endTime")
                let timestamp = raw.flatMap {
                    iso.date(from: $0) ?? fractional.date(from: $0) ?? local.date(from: $0) ?? date.date(from: $0)
                }
                let hasTime = raw?.contains(":") == true
                let deadline = timestamp.map { hasTime ? local.string(from: $0) : date.string(from: $0) } ?? raw
                return CampusRecord(
                    title: title, detail: join(text("course"), deadline.map { "\($0) 截止" }),
                    fields: [("课程", text("course") ?? "未提供"), ("截止时间", deadline ?? "未提供")],
                    event: timestamp.map {
                        Reminder(title: title, day: CampusDay.index($0), exam: false,
                                 time: hasTime ? clock.string(from: $0) : nil, detail: text("course"))
                    })
            case .wallet:
                return CampusRecord(
                    title: text("merchant") ?? text("kind") ?? "校园卡", detail: join(text("time"), text("kind")),
                    value: money(row["cents"]),
                    fields: [
                        ("时间", text("time") ?? "—"), ("类型", text("kind") ?? "—"), ("金额", money(row["cents"])),
                    ])
            case .rooms:
                return CampusRecord(
                    title: try required("name"), detail: join(text("building"), text("category")),
                    value: text("capacity").map { "\($0) 座" } ?? "",
                    fields: [
                        ("楼宇", text("building") ?? "—"), ("类型", text("category") ?? "—"),
                        ("座位", text("capacity") ?? "—"),
                    ])
            case .notices:
                guard let url = URL(string: try required("url")),
                    url.scheme?.lowercased() == "https", let host = url.host?.lowercased(),
                    Self.noticeHosts.contains(host), url.user == nil, url.password == nil,
                    url.port == nil || url.port == 443
                else { return CampusRecord(title: try required("title"), detail: "无法打开公告原文") }
                return CampusRecord(title: try required("title"), url: url)
            case .roomOptions: throw InvalidResponse()
            }
        }
        if query == .wallet { rows.sort { $0.detail > $1.detail } }
    }
}

// Cache and coalesce reads only. Verification and writes belong to SchoolSession.
@MainActor final class CampusStore: ObservableObject {
    @Published private(set) var agenda: [Reminder] = []
    private var owner: UInt64?
    private var pages: [CampusQuery: CampusPage] = [:]
    private var failedAcademic = Set<CampusQuery>()
    private(set) var roomLocation: (campus: String, building: String)?

    func cached(_ query: CampusQuery, _ session: SchoolSession) -> CampusPage? {
        guard let owner, owner == session.sessionID, let cached = pages[query],
            cached.day == CampusDay.index(Date())
        else { return nil }
        return cached
    }
    private struct Pending {
        let id: UUID
        let interactive: Bool
        let task: Task<CampusPage, Error>
    }
    private var pending: [CampusQuery: Pending] = [:]

    private func updateOwner(_ id: UInt64?) {
        guard id != owner else { return }
        for entry in pending.values { entry.task.cancel() }
        pending.removeAll()
        pages.removeAll()
        failedAcademic.removeAll()
        roomLocation = nil
        agenda = []
        owner = id
    }

    func start(_ session: SchoolSession) async {
        updateOwner(session.sessionID)
        guard session.isLoggedIn else { return }
        await prefetch([.exams, .homework], session)
    }

    func prefetch(_ queries: [CampusQuery], _ session: SchoolSession) async {
        let id = session.sessionID
        for query in queries {
            guard !Task.isCancelled, id == session.sessionID, session.isLoggedIn else { return }
            _ = try? await load(query, session, interactive: false)
        }
    }

    func load(_ query: CampusQuery, _ session: SchoolSession, interactive: Bool = true, force: Bool = false)
        async throws -> CampusPage
    {
        try Task.checkCancellation()
        updateOwner(session.sessionID)
        guard let id = owner, session.isLoggedIn else { throw CancellationError() }
        if case .rooms(let campus, let building, _, _) = query { roomLocation = (campus, building) }
        if !force, !failedAcademic.contains(query), let cached = cached(query, session),
            cached.saved.duration(to: .now) < query.lifetime
        {
            return cached
        }
        if let active = pending[query] {
            do {
                let page = try await active.task.value
                try Task.checkCancellation()
                guard session.sessionID == id else { throw CancellationError() }
                return page
            } catch {
                // A silent prefetch cannot ask for verification. Let a user retry interactively.
                guard interactive, !active.interactive, session.sessionID == id, !Task.isCancelled else {
                    throw error
                }
                if pending[query]?.id == active.id { pending[query] = nil }
                return try await load(query, session, interactive: true, force: force)
            }
        }
        let token = UUID()
        let task = Task<CampusPage, Error> { @MainActor in
            guard session.sessionID == id, !Task.isCancelled else { throw CancellationError() }
            let (kind, params) = query.request
            let reply = try await session.campus(kind, params: params, interactive: interactive)
            try Task.checkCancellation()
            guard session.sessionID == id else { throw CancellationError() }
            return try CampusPage(query: query, response: reply)
        }
        pending[query] = Pending(id: token, interactive: interactive, task: task)
        defer { if pending[query]?.id == token { pending[query] = nil } }
        let page: CampusPage
        do {
            page = try await task.value
        } catch {
            // Keep the last visible result on screen, but force a real retry on reopening.
            if pending[query]?.id == token {
                switch query {
                case .exams, .homework, .grades: failedAcademic.insert(query)
                default: pages[query] = nil
                }
            }
            throw error
        }
        guard owner == id, session.sessionID == id else { throw CancellationError() }
        failedAcademic.remove(query)
        pages[query] = page.partialWallet ? nil : page
        if query == .exams || query == .homework {
            agenda = [CampusQuery.exams, .homework].flatMap { pages[$0]?.rows.compactMap(\.event) ?? [] }
        }
        if pages.count > 32,
            let oldest = pages.filter({ $0.key != .exams && $0.key != .homework }).min(by: {
                $0.value.saved < $1.value.saved
            })
        {
            pages[oldest.key] = nil
        }
        try Task.checkCancellation()
        return page
    }
}
