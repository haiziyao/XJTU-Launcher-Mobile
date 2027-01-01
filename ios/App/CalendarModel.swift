import Combine
import Foundation

// Integer days use the same civil-date convention as the Rust bridge.
enum CampusDay {
    static let calendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Shanghai")!
        c.firstWeekday = 2
        return c
    }()
    static let epoch = calendar.date(from: DateComponents(year: 1970, month: 1, day: 1))!
    static let term = 20703  // Rust demo starts Monday 2026-09-07
    static func date(_ day: Int) -> Date { calendar.date(byAdding: .day, value: day, to: epoch)! }
    static func index(_ date: Date) -> Int {
        calendar.dateComponents([.day], from: epoch, to: calendar.startOfDay(for: date)).day!
    }
    static func part(_ day: Int, _ component: Calendar.Component) -> Int {
        calendar.component(component, from: date(day))
    }
    static func monday(_ day: Int) -> Int { day - (part(day, .weekday) + 5) % 7 }
    static func week(_ day: Int) -> Int { (monday(day) - term) / 7 + 1 }
    static func month(_ day: Int, _ delta: Int = 0) -> Int {
        let first = date(day - part(day, .day) + 1)
        return index(calendar.date(byAdding: .month, value: delta, to: first)!)
    }
    static func grid(_ day: Int) -> [Int] {
        let start = monday(month(day))
        return Array(start..<(monday(month(day, 1) - 1) + 7))
    }
    static func label(_ day: Int) -> String { "\(part(day,.month))月\(part(day,.day))日" }
    static let weekdays = Array("一二三四五六日").map(String.init)
    static func iso(_ day: Int) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: date(day))
        return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
    }
    static func weekRange(_ day: Int) -> String {
        label(monday(day)) + "至" + label(monday(day) + 6)
    }
    static func milliseconds(_ time: Date = Date()) -> Int64 {
        Int64((time.timeIntervalSince1970 * 1000).rounded(.down))
    }
    static func delay(from now: Int64, boundaries: [Int64] = []) -> Duration {
        let tick = 60_000 - now % 60_000
        let next = boundaries.lazy.filter { $0 > now }.min().map { $0 - now } ?? tick
        return .milliseconds(max(1, min(next, tick)))
    }
}

struct TeachingRequest: Encodable, Equatable, Sendable {
    let op = "teachingDay"
    let date: String
    let courses: [[Int]]
    init(day: Int, lessons: [DemoLesson] = []) {
        date = CampusDay.iso(day)
        courses = lessons.map { [Int($0.start), Int($0.end)] }
    }
    func read() async throws -> TeachingDay {
        let json = String(decoding: try JSONEncoder().encode(self), as: UTF8.self)
        let raw = try await mobileRequest(json: json)
        try Task.checkCancellation()
        let reply = try JSONDecoder().decode(TeachingDay.self, from: Data(raw.utf8))
        guard reply.date == date, reply.status == "ok" else { throw WeekError.Unavailable }
        return reply
    }
}

struct TeachingDay: Decodable, Sendable {
    let status, date: String
    let periods: [[Int]]
    let active, next: [Int]
    let focusPeriod, roomStart: Int?
    let finished: Bool
    var current: Bool { !active.isEmpty }
    var label: String { current ? "上课中" : "下一节" }
    func startLabel(_ period: Int) -> String? {
        guard periods.indices.contains(period - 1), let m = periods[period - 1].first else { return nil }
        return String(format: "%02d:%02d", m / 60, m % 60)
    }
}

struct LiveCourses: Sendable {
    let day: Int
    let lessons: [DemoLesson]
    let bells: TeachingDay
    var focused: [DemoLesson] {
        (bells.current ? bells.active : bells.next).compactMap { lessons.indices.contains($0) ? lessons[$0] : nil }
    }
    func matches(_ items: [DemoLesson], first: Int = 1, last: Int = 16) -> Bool {
        guard let period = bells.focusPeriod, (first...last).contains(period) else { return false }
        return focused.contains { items.contains($0) }
    }
    var summary: String? {
        if bells.finished { return "今天的课已结束" }
        guard let first = focused.first, let period = bells.focusPeriod else { return nil }
        let title = first.title + (focused.count > 1 ? "等 \(focused.count) 门课" : "")
        let whenText = bells.current ? "第 \(period) 节" :
            (bells.startLabel(period) ?? "") + (period > Int(first.start) ? " 继续" : " 开始")
        return "\(title) · \(whenText)"
    }
}

enum EventPhase: Int { case active, upcoming, unknown, past }

struct Reminder: Identifiable, Codable {
    var id = UUID()
    let title: String
    let day: Int
    let exam: Bool
    var done = false
    var time: String?
    var detail: String?
    var startAtMs: Int64?
    var endAtMs: Int64?
    var dueSoonAtMs: Int64?
    var seat: String?
    var sourceID: String?

    var transitions: [Int64] { [startAtMs, endAtMs, dueSoonAtMs].compactMap { $0 } }

    func phase(_ now: Int64, _ today: Int) -> EventPhase {
        if day < today || endAtMs.map({ now >= $0 }) == true { return .past }
        if exam, let from = startAtMs, endAtMs != nil, now >= from { return .active }
        return .upcoming
    }

    func urgent(_ now: Int64) -> Bool {
        guard !exam, let start = dueSoonAtMs, let end = endAtMs else { return false }
        return now >= start && now < end
    }

    var whenLabel: String {
        CampusDay.label(day) + (time.map { "  " + $0 } ?? " · 时间待定")
    }

    func remaining(_ now: Int64, _ today: Int) -> String {
        switch phase(now, today) {
        case .active: return "进行中"
        case .past: return exam ? "已结束" : "已过截止"
        default: break
        }
        let days = day - today
        if exam { return days == 0 ? "今天" : days == 1 ? "明天" : "还有 \(days) 天" }
        guard let end = endAtMs else { return "时间待定" }
        let minutes = (end - now + 59_999) / 60_000
        let hours = minutes / 60
        let rest = minutes % 60
        if minutes > 48 * 60 { return "还剩 \(days) 天" }
        if hours == 0 { return "还剩 \(rest) 分钟" }
        return rest == 0 ? "还剩 \(hours) 小时" : "还剩 \(hours) 小时 \(rest) 分"
    }

    static func ordered(_ lhs: Reminder?, _ rhs: Reminder?, now: Int64, today: Int) -> Bool {
        let left = lhs?.phase(now, today) ?? .unknown
        let right = rhs?.phase(now, today) ?? .unknown
        if left != right { return left.rawValue < right.rawValue }
        guard let lhs, let rhs else { return false }
        if lhs.day != rhs.day { return left == .past ? lhs.day > rhs.day : lhs.day < rhs.day }
        if left == .past {
            return (lhs.endAtMs ?? lhs.startAtMs ?? Int64.min) > (rhs.endAtMs ?? rhs.startAtMs ?? Int64.min)
        }
        let a = (lhs.exam ? lhs.startAtMs : lhs.endAtMs) ?? Int64.max
        let b = (rhs.exam ? rhs.startAtMs : rhs.endAtMs) ?? Int64.max
        return a < b
    }

    var subtitle: String {
        [time, detail].compactMap { $0 }.joined(separator: " · ")
    }

    static func earlier(_ left: Reminder, _ right: Reminder) -> Bool {
        if left.day != right.day { return left.day < right.day }
        return (left.time ?? "").localizedStandardCompare(right.time ?? "") == .orderedAscending
    }
}

@MainActor final class CalendarModel: ObservableObject {
    typealias Day = CampusDay
    let accountScope: String
    private let storageKey: String
    static func currentDay(_ scope: String) -> Int {
        #if LAUNCHER_UI_TESTS
            if scope == "demo", ProcessInfo.processInfo.environment["DEMO_FIXTURE"] != nil {
                return Day.term + 15 * 7 + 5
            }
        #endif
        return Day.index(Date())
    }
    private static func key(_ scope: String) -> String {
        scope == "demo" ? "launcher.offline.reminders.v1" : "launcher.reminders.v1." + scope
    }
    @Published var courseEdits: CourseEdits { didSet { lessons = courseEdits.merged(rawLessons) } }
    @Published var rawLessons = [Int: [DemoLesson]]() { didSet { lessons = courseEdits.merged(rawLessons) } }
    @Published var terms: [ClosedRange<Int>]
    @Published var schoolReminders: [Reminder] = []
    @Published private var focus: LiveCourses?
    var live: LiveCourses? {
        guard let focus, focus.day == selected, focus.lessons == (lessons[selected] ?? []) else { return nil }
        return focus
    }
    func updateBells() async {
        let day = selected
        let items = lessons[day] ?? []
        let request = TeachingRequest(day: day, lessons: items)
        while !Task.isCancelled {
            let bells = try? await request.read()
            guard !Task.isCancelled, day == selected, items == (lessons[day] ?? []) else { return }
            focus = bells.map { LiveCourses(day: day, lessons: items, bells: $0) }
            do { try await Task.sleep(for: Day.delay(from: Day.milliseconds())) } catch { return }
        }
    }
    var agenda: [Reminder] { reminders + schoolReminders }
    func weekNumber(_ day: Int) -> Int? {
        guard let termStart = terms.filter({ $0.contains(day) }).map({ $0.lowerBound }).max() else { return nil }
        let n = (Day.monday(day) - Day.monday(termStart)) / 7 + 1
        return n
    }
    // Paging the calendar must not change the timetable request or its selected day.
    @Published private(set) var browsingMonth: Int
    @Published private(set) var browsing = false
    @Published var selected: Int {
        didSet {
            browsing = false
            browsingMonth = Day.month(selected)
        }
    }
    enum DayMarker: String {
        case today = "今天"
        case inspecting = "正在查看"
        case ordinary = ""
    }
    func marker(_ day: Int) -> DayMarker {
        guard Day.month(day) == browsingMonth else { return .ordinary }
        if day == today { return .today }
        return !browsing && day == selected ? .inspecting : .ordinary
    }
    var highlightedDay: Int? {
        if !browsing { return selected }
        return Day.month(today) == browsingMonth ? today : nil
    }
    func returnHome() { selected = today }
    func updateToday(_ now: Int, home: Bool) {
        guard now != today else { return }
        let follow = home || selected == today
        today = now
        if follow { returnHome() }
    }
    @Published var today: Int
    @Published private(set) var lessons = [Int: [DemoLesson]]()
    @Published var loading = true
    @Published var failed = false
    @Published var reminders: [Reminder] {
        didSet {
            if let data = try? JSONEncoder().encode(reminders) {
                UserDefaults.standard.set(data, forKey: storageKey)
            }
        }
    }
    init(scope: String = "demo") {
        accountScope = scope
        var local = scope
        #if LAUNCHER_UI_TESTS
            // Keep edits and reminders from different UI test runs separate.
            if scope == "demo", let fixture = ProcessInfo.processInfo.environment["DEMO_FIXTURE"] {
                local += "." + fixture
            }
        #endif
        storageKey = Self.key(local)
        courseEdits = CourseEdits(scope: local)
        terms = scope == "demo" ? [Day.term...(Day.term + 139)] : []
        loading = scope == "demo"
        let now = Self.currentDay(scope)
        browsingMonth = Day.month(now)
        selected = now
        today = now
        let sample = Day.term + 15 * 7
        reminders =
            (UserDefaults.standard.data(forKey: Self.key(local)).flatMap {
                try? JSONDecoder().decode([Reminder].self, from: $0)
            })
            ?? (scope == "demo"
                ? [
                    Reminder(title: "网络实验报告", day: sample + 1, exam: false),
                    Reminder(title: "高等数学 · 第六次作业", day: sample + 3, exam: false),
                    Reminder(title: "英语阅读练习", day: sample + 6, exam: false),
                    Reminder(title: "大学物理", day: sample + 4, exam: true),
                    Reminder(title: "线性代数", day: sample + 9, exam: true),
                ] : [])
    }
    func load() async {
        guard accountScope == "demo" else { return }
        loading = true
        failed = false
        defer { loading = false }
        var rows = [Int: [DemoLesson]]()
        let parser = DateFormatter()
        parser.locale = Locale(identifier: "en_US_POSIX")
        parser.timeZone = Day.calendar.timeZone
        parser.dateFormat = "yyyy-MM-dd"
        do {
            for offset in 0..<20 {
                let monday = Day.term + offset * 7
                for item in try await OfflineTimetable.week(monday: Int64(monday)) {
                    guard let date = parser.date(from: item.date) else { throw WeekError.Unavailable }
                    rows[Day.index(date), default: []].append(item)
                }
            }
            try Task.checkCancellation()
            rawLessons = rows
        } catch is CancellationError {
            return
        } catch {
            failed = true
        }
    }
    func has(_ day: Int, exam: Bool) -> Bool {
        agenda.contains { $0.day == day && $0.exam == exam && !$0.done }
    }
    func shiftMonth(_ delta: Int) {
        browsing = true
        browsingMonth = Day.month(browsingMonth, delta)
    }
}
