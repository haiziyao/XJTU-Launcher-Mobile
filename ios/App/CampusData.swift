import Combine
import Foundation

enum CampusService: String, CaseIterable, Identifiable {
    case grades = "成绩"
    case exams = "考试"
    case homework = "作业"
    case timetable = "课表"
    case library = "图书馆"
    case wallet = "校园卡"
    case rooms = "空闲教室"
    case selection = "选课"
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
        case .library: return "building.columns.fill"
        case .selection: return "checklist"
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
        case .library: return "3D 选座、扫码与我的预约"
        case .selection: return "学业进度、课程检索与志愿预排"
        case .notices: return "校内通知与原文"
        }
    }
}

struct CampusChoice: Identifiable, Decodable {
    let id, name: String
    var campus: String?
}

struct CampusOptions: Decodable {
    let campuses, buildings: [CampusChoice]
    func valid(_ campus: String, _ building: String) -> Bool {
        campuses.contains { $0.id == campus } &&
            buildings.contains { $0.id == building && ($0.campus == nil || $0.campus == campus) }
    }
    func preferred(_ saved: [String]?) -> (campus: String, building: String)? {
        if let saved {
            guard saved.count == 2, valid(saved[0], saved[1]) else { return nil }
            return (saved[0], saved[1])
        }
        guard let location = campuses.first(where: { ["兴庆校区", "兴庆"].contains($0.name) }),
            let building = buildings.first(where: {
                $0.name.replacingOccurrences(of: " ", with: "") == "主楼A" &&
                    ($0.campus == nil || $0.campus == location.id)
            }) else { return nil }
        return (location.id, building.id)
    }
}

struct WalletBalance {
    let amount, today, month: String
    let asOf: Date
    let hasLedger: Bool
    var warning: String {
        if !hasLedger { return "本月流水暂不可用，已保留其他可用数据。" }
        if amount == "暂不可用" { return "余额暂不可用，流水仍可查看。" }
        if today == "暂不可用" && month == "暂不可用" { return "支出汇总暂不可用。" }
        return today == "暂不可用" ? "暂时无法获取今日支出。" : "暂时无法获取本月支出。"
    }
}

struct LedgerItem {
    let day: Int?
    let clock, kind: String
    var time: String { day == nil ? clock : String(clock.prefix(5)) }
    let income, unknown: Bool
}

struct CampusRecord: Identifiable {
    let id = UUID()
    let title: String
    var detail = ""
    var value = ""
    var term: String?
    var fields: [(String, String)] = []
    var event: Reminder?
    var transaction: LedgerItem?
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

struct CampusOperation: Decodable, Identifiable {
    struct Field: Decodable, Identifiable {
        let key, label, initial: String
        let optional, numeric: Bool
        var id: String { key }
    }
    let kind, title, group, section: String
    let fields: [Field]
    let write: Bool?
    let source, prompt: String?
    var id: String { kind }
    var writes: Bool { write == true }
    var hint: String {
        switch kind {
        case "drive": return "思源学堂 · 文件夹与文件检索"
        case "courses": return "思源学堂 · 课程活动与作业"
        case "busLines": return "按日期查询校车班次"
        case "attendance": return "按日期查看课程出勤情况"
        case "venueProjects": return "场馆地点与可用时段"
        case "openMessage": return "打开后可能标记为已读"
        case "orderDetails": return "核对学校体育平台的订单凭证"
        default: return prompt ?? (writes ? "先核对信息，再确认办理" : "")
        }
    }
    var symbol: String {
        switch kind {
        case "drive", "driveUsage": return "icloud"
        case "busLines", "busBookings": return "bus"
        case "attendance", "punches": return "clock"
        case "messages", "history", "unread": return "envelope"
        case "venueProjects", "venueAvailability": return "mappin.and.ellipse"
        default: return writes ? "square.and.pencil" :
            ["体育":"figure.run","学堂":"book","教务":"graduationcap","办事":"tray"][group] ?? "doc.text"
        }
    }
    static func decode(_ response: [String: Any]) throws -> [Self] {
        guard let rows = response["data"] as? [[String: Any]] else { throw SessionError("Parse") }
        return try JSONDecoder().decode([Self].self, from: JSONSerialization.data(withJSONObject: rows))
    }
    // The original dictionary is local navigation context. Only parameters()
    // may construct a bridge request, and it forwards declared fields alone.
    func missingRecord(_ initial: [String: Any]) -> Bool {
        guard source != nil else { return false }
        return fields.contains { field in
            guard !field.optional, field.key != "file" else { return false }
            // The availability view supplies today's date. Bookings must
            // still carry the actual date of the selected inventory row.
            if kind == "venueAvailability", field.key == "date" { return false }
            let text = (initial[field.key] as? String) ?? (initial[field.key] as? NSNumber)?.stringValue ?? ""
            return text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                || (field.numeric && (UInt64(text) ?? 0) == 0)
        }
    }

    func acceptsNextPreview(old: UInt64, new: UInt64, secondStep: Bool, hasFile: Bool, hasCaptcha: Bool) -> Bool {
        guard !secondStep, new > 0, new != old else { return false }
        switch kind {
        case "saveWork", "submitWork": return hasFile && !hasCaptcha
        case "bookVenue": return hasCaptcha
        default: return false
        }
    }

    func parameters(_ values: [String: String], file: [String:String]? = nil) throws -> [String: Any] {
        var result = [String: Any]()
        for f in fields {
            if f.key == "file" {
                guard file != nil || f.optional else { throw SessionError("Rejected") }
                result[f.key] = file
                continue
            }
            let text = values[f.key, default: ""].trimmingCharacters(in: .whitespacesAndNewlines)
            if f.optional && text.isEmpty { continue }
            guard !text.isEmpty else { throw SessionError("Rejected") }
            if f.numeric {
                guard let n = UInt64(text), n > 0 else { throw SessionError("Rejected") }
                result[f.key] = n
            } else { result[f.key] = text }
        }
        return result
    }
}

struct RoomResult: Encodable {
    let name, building, category, capacity: String
}

struct CampusPage {
    var rooms: [RoomResult] = []
    struct InvalidResponse: LocalizedError {
        var errorDescription: String? { "校园服务返回的数据格式有误" }
    }
    var rows: [CampusRecord] = []
    var summary: String?
    var note: String?
    var options: CampusOptions?
    var partialWallet = false
    var wallet: WalletBalance?
    private static let noticeHosts: Set<String> = [
        "dean.xjtu.edu.cn", "gs.xjtu.edu.cn", "xsc.xjtu.edu.cn", "nic.xjtu.edu.cn",
    ]
    let saved = ContinuousClock.now
    var day = CampusDay.index(Date())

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
            let stamp = (data["asOfMs"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000) } ?? Date()
            day = CampusDay.index(stamp)
            wallet = WalletBalance(amount: money(data["balance"]), today: money(data["today"]),
                month: money(data["spent"]), asOf: stamp, hasLedger: data["transactions"] is [Object])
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
                rooms = try data.map { row in
                    guard let name = field(row, "name") else { throw InvalidResponse() }
                    return RoomResult(name: name, building: field(row, "building") ?? "",
                                      category: field(row, "category") ?? "", capacity: field(row, "capacity") ?? "")
                }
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
        // A statement usually contains many local timestamps for the same few days.
        var ledgerDays = [String: Int]()
        let ledgerClock = Self.formatter("HH:mm:ss.SSS")
        func ledgerTime(_ raw: String) -> (Int?, String) {
            let day = String(raw.prefix(10)).replacingOccurrences(of: "/", with: "-")
            var time = String(raw.dropFirst(10).drop { $0 == " " || $0 == "T" })
            if let zone = time.firstIndex(where: { "Zz+-".contains($0) }) {
                if time.distance(from: time.startIndex, to: zone) == 5 { time.insert(contentsOf: ":00", at: zone) }
                let value = day + "T" + time
                guard let stamp = iso.date(from: value) ?? fractional.date(from: value) else { return (nil, raw) }
                return (CampusDay.index(stamp), ledgerClock.string(from: stamp))
            }
            if let cached = ledgerDays[day] { return (cached, time) }
            guard let stamp = date.date(from: day), date.string(from: stamp) == day else { return (nil, raw) }
            let index = CampusDay.index(stamp)
            ledgerDays[day] = index
            return (index, time)
        }
        rows = try items.map { row in
            func text(_ key: String) -> String? { field(row, key) }
            func milliseconds(_ key: String) -> Int64? { (row[key] as? NSNumber)?.int64Value }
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
                                 time: time, detail: text("location"), startAtMs: milliseconds("startAtMs"),
                                 endAtMs: milliseconds("endAtMs"), seat: text("seat"))
                    })
            case .homework:
                let title = try required("title")
                let raw = text("endTime")
                let end = milliseconds("endAtMs")
                let timestamp = end.map { Date(timeIntervalSince1970: Double($0) / 1000) } ?? raw.flatMap { value in
                    let dayText = value.replacingOccurrences(of: "/", with: "-")
                    return iso.date(from: value) ?? fractional.date(from: value) ??
                        local.date(from: dayText) ?? date.date(from: dayText)
                }
                let hasTime = end != nil || raw?.contains(":") == true
                let deadline = timestamp.map { hasTime ? local.string(from: $0) : date.string(from: $0) } ?? raw
                return CampusRecord(
                    title: title, detail: join(text("course"), deadline.map { "\($0) 截止" }),
                    fields: [("课程", text("course") ?? "未提供"), ("截止时间", deadline ?? "未提供")],
                    event: timestamp.map {
                        Reminder(title: title, day: CampusDay.index($0), exam: false,
                                 time: hasTime ? clock.string(from: $0) : nil, detail: text("course"),
                                 endAtMs: end, dueSoonAtMs: milliseconds("dueSoonAtMs"), sourceID: text("id"))
                    })
            case .wallet:
                let (whenDay, hour) = ledgerTime((text("time") ?? "").trimmingCharacters(in: .whitespacesAndNewlines))
                let credit = (row["cents"] as? NSNumber)?.int64Value ?? 0
                let verified = (row["income"] as? Bool) == true && credit > 0
                let amount = (verified ? "+" : "") + money(row["cents"])
                let item = LedgerItem(day: whenDay, clock: hour, kind: text("kind") ?? "校园卡",
                                      income: verified, unknown: credit > 0 && !verified)
                return CampusRecord(
                    title: text("merchant") ?? item.kind, detail: join(text("time"), text("kind")),
                    value: amount,
                    fields: [
                        ("时间", text("time") ?? "—"), ("类型", item.kind), ("金额", amount),
                    ] + (item.unknown ? [("方向", "待核实")] : []), transaction: item)
            case .rooms:
                return CampusRecord(
                    title: try required("name"), detail: join(text("building"), text("category")),
                    value: text("capacity").map { "\($0) 座" } ?? "",
                    fields: [
                        ("楼宇", text("building") ?? "—"), ("类型", text("category") ?? "—"),
                        ("座位", text("capacity") ?? "—"),
                    ])
            case .notices:
                guard let address = text("url"), let url = URL(string: address),
                    url.scheme?.lowercased() == "https", let host = url.host?.lowercased(),
                    Self.noticeHosts.contains(host), url.user == nil, url.password == nil,
                    url.port == nil || url.port == 443
                else { return CampusRecord(title: try required("title"), detail: "无法打开公告原文") }
                return CampusRecord(title: try required("title"), url: url)
            case .roomOptions: throw InvalidResponse()
            }
        }
        if query == .wallet {
            rows.sort {
                let a = $0.transaction?.day ?? Int.min
                let b = $1.transaction?.day ?? Int.min
                if a != b { return a > b }
                return ($0.transaction?.clock ?? "") > ($1.transaction?.clock ?? "")
            }
        }
    }
}

// Cache and coalesce reads only. Verification and writes belong to SchoolSession.
@MainActor final class CampusStore: ObservableObject {
    private let currentDay: () -> Int

    init(currentDay: @escaping () -> Int = { CampusDay.index(Date()) }) {
        self.currentDay = currentDay
    }

    @Published private(set) var agenda: [Reminder] = []
    @Published private(set) var agendaStatus: String?
    private func updateStatus() {
        let sources: [(CampusQuery, String)] = [(.exams, "考试"), (.homework, "作业")]
        let missing = sources.filter { failedAcademic.contains($0.0) }.map { $0.1 }
        if owner == nil {
            agendaStatus = nil
        } else if !missing.isEmpty {
            let stale = sources.contains { failedAcademic.contains($0.0) && pages[$0.0] != nil }
            agendaStatus = missing.joined(separator: "、") + (stale ? "未同步，已保留上次记录" : "未同步，请在「校园」中查看")
        } else {
            agendaStatus = sources.contains { pages[$0.0] == nil } ? "正在同步考试和作业…" : nil
        }
    }
    private var owner: UInt64?
    private var pages: [CampusQuery: CampusPage] = [:]
    private var failedAcademic = Set<CampusQuery>()
    func unknownCount(_ query: CampusQuery) -> Int {
        pages[query]?.rows.filter { $0.event == nil }.count ?? 0
    }

    func cached(_ query: CampusQuery, _ session: SchoolSession) -> CampusPage? {
        guard let owner, owner == session.sessionID, let cached = pages[query],
            cached.day == currentDay()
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
        agenda = []
        owner = id
        updateStatus()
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
            // A new day can join an in-flight wallet request for yesterday's ledger.
            // Retry that read once inside the shared task, including at a month boundary.
            for _ in 0..<2 {
                let reply = try await session.campus(kind, params: params, interactive: interactive)
                try Task.checkCancellation()
                guard session.sessionID == id else { throw CancellationError() }
                let page: CampusPage
                do { page = try CampusPage(query: query, response: reply) }
                catch {
                    session.feedback?.record(.campusParse)
                    throw SessionError("Parse", fault: .campusParse)
                }
                if query != .wallet || page.day == self.currentDay() { return page }
            }
            throw SessionError("WalletDate")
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
                case .exams, .homework, .grades:
                    failedAcademic.insert(query)
                    updateStatus()
                default: pages[query] = nil
                }
            }
            throw error
        }
        guard owner == id, session.sessionID == id else { throw CancellationError() }
        failedAcademic.remove(query)
        pages[query] = page.partialWallet ? nil : page
        if query == .exams || query == .homework {
            updateStatus()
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
