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
    static let times =
        ["08:00", "09:00", "10:10", "11:10", "14:00", "15:00", "16:10", "17:10", "19:10", "20:10"]
        + (11...16).map { "第\($0)节" }
}

struct Reminder: Identifiable, Codable {
    var id = UUID()
    let title: String
    let day: Int
    let exam: Bool
    var done = false
    var time: String?
    var detail: String?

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
    private var storageKey: String { Self.key(accountScope) }
    private static func key(_ scope: String) -> String {
        scope == "demo" ? "launcher.offline.reminders.v1" : "launcher.reminders.v1." + scope
    }
    @Published var courseEdits: CourseEdits { didSet { lessons = courseEdits.merged(rawLessons) } }
    @Published var rawLessons = [Int: [DemoLesson]]() { didSet { lessons = courseEdits.merged(rawLessons) } }
    @Published var terms: [ClosedRange<Int>]
    @Published var schoolReminders: [Reminder] = []
    var agenda: [Reminder] { reminders + schoolReminders }
    func weekNumber(_ day: Int) -> Int? {
        guard let termStart = terms.filter({ $0.contains(day) }).map({ $0.lowerBound }).max() else { return nil }
        let n = (Day.monday(day) - Day.monday(termStart)) / 7 + 1
        return n
    }
    @Published var selected: Int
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
        courseEdits = CourseEdits(scope: scope)
        terms = scope == "demo" ? [Day.term...(Day.term + 139)] : []
        loading = scope == "demo"
        let now = Day.index(Date())
        selected = now
        today = now
        let sample = Day.term + 15 * 7
        reminders =
            (UserDefaults.standard.data(forKey: Self.key(scope)).flatMap {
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
        let next = Day.month(selected, delta)
        selected = min(next + Day.part(selected, .day) - 1, Day.month(next, 1) - 1)
    }
}
