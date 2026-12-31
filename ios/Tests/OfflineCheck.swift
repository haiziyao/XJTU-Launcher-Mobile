import Foundation

@main
struct OfflineCheck {
    private static func checkEdits() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        var edits = CourseEdits(scope: "sample", directory: root)
        let day = CampusDay.term
        let remote = CourseOccurrence(day: day, title: "课程", room: "A", start: 1, end: 2)
        let moved = CourseOccurrence(day: day + 1, title: "调整", room: "B", start: 3, end: 4)
        let source = [day: [remote.lesson]]
        precondition(edits.revise(nil, to: moved))
        precondition(!edits.revise(nil, to: moved) && !edits.revise(remote, to: moved))
        precondition(edits.revise(moved, to: nil))
        precondition(edits.merged(source) == source)
        precondition(edits.revise(remote, to: moved))
        var restored = CourseEdits(scope: "sample", directory: root)
        precondition(restored.merged(source) == [day + 1: [moved.lesson]])
        precondition(restored.revise(moved, to: remote) && restored.changes.isEmpty)
        precondition(restored.merged(source) == source)
        print("PASS local course collisions, deletion, restart and undo")
    }

    @MainActor static func main() async throws {
        try checkEdits()
        let monday: Int64 = 20703  // 2026-09-07
        let start = ContinuousClock.now
        let odd = try await OfflineTimetable.week(monday: monday)
        print("First Swift → Rust query: \(start.duration(to: .now))")
        precondition(odd.count == 11 && odd[2].title == "计算机网络")
        precondition(odd[2].date == "2026-09-08" && odd[2].room == "中二 3201")
        precondition(odd[2].start == 1 && odd[2].end == 2)
        let even = try await OfflineTimetable.week(monday: monday + 7)
        precondition(even.count == 12 && even[2].start == 3)
        let empty = try await OfflineTimetable.week(monday: monday + 140)
        precondition(empty.isEmpty)
        for invalid in [monday + 1, Int64.max] {
            do {
                _ = try await OfflineTimetable.week(monday: invalid)
                fatalError("Invalid Monday accepted")
            } catch WeekError.InvalidMonday {}
        }

        let request = WeekRequest()
        let pending = Task {
            try await OfflineTimetable.week(monday: monday, latencyMs: 5000, request: request)
        }
        let deadline = ContinuousClock.now + .seconds(2)
        while !request.isActive() {
            precondition(ContinuousClock.now < deadline)
            try await Task.sleep(for: .milliseconds(1))
        }
        pending.cancel()
        do {
            _ = try await pending.value
            fatalError("Cancelled query returned data")
        } catch is CancellationError {}
        precondition(!request.isActive() && ContinuousClock.now < deadline)
        let retry = try await OfflineTimetable.week(monday: monday)
        precondition(retry.count == odd.count)
        let model = CalendarModel()
        await model.load()
        precondition(!model.failed && !model.loading)
        precondition(model.lessons.values.flatMap { $0 }.count == 230)
        precondition(model.lessons[Int(monday) + 1]?.first?.title == "计算机网络")
        let jan = CampusDay.calendar.date(from: DateComponents(year: 2027, month: 1, day: 31))!
        model.selected = CampusDay.index(jan)
        precondition(CampusDay.week(model.selected) == 21)
        model.shiftMonth(1)
        precondition(CampusDay.part(model.browsingMonth, .month) == 2)
        precondition(model.selected == CampusDay.index(jan))
        model.shiftMonth(-1)
        precondition(model.selected == CampusDay.index(jan) && model.browsingMonth == CampusDay.month(model.selected))
        model.selected += 1
        precondition(model.browsingMonth == model.selected)
        model.returnHome()
        precondition(model.selected == model.today && model.browsingMonth == CampusDay.month(model.today))
        let originalToday = model.today
        let dec26 = CampusDay.index(CampusDay.calendar.date(from: DateComponents(year: 2026, month: 12, day: 26))!)
        model.updateToday(dec26, home: true)
        model.returnHome()
        model.selected = dec26 - 11
        precondition(model.marker(dec26) == .today && model.marker(dec26 - 11) == .inspecting)
        model.shiftMonth(1)
        precondition(model.highlightedDay == nil && model.marker(dec26 + 31) == .ordinary)
        precondition(model.selected == dec26 - 11)
        model.shiftMonth(-1)
        precondition(model.highlightedDay == dec26 && model.marker(dec26 - 11) == .ordinary)
        model.updateToday(dec26 + 1, home: true)
        precondition(model.selected == dec26 + 1 && model.marker(dec26) == .ordinary)
        model.updateToday(dec26 + 2, home: false)
        precondition(model.selected == dec26 + 2 && CampusDay.monday(model.selected) == dec26 + 2)
        model.selected = dec26 + 15
        model.updateToday(dec26 + 9, home: false)
        precondition(model.today == dec26 + 9 && model.selected == dec26 + 15)
        model.updateToday(originalToday, home: true)
        print("PASS Dec 26, Jan 26, inspected date, browsing, return and campus midnight across weeks")
        model.selected = CampusDay.index(jan) + 1
        let december = CampusDay.month(model.selected, -2)
        precondition(CampusDay.monday(december + 31) == december + 27)
        for offset in -24...24 {
            let first = CampusDay.month(december, offset)
            let grid = CampusDay.grid(first)
            precondition([28, 35, 42].contains(grid.count))
            precondition(grid.first == CampusDay.monday(first))
            precondition(grid.contains(CampusDay.month(first, 1) - 1))
        }
        print("PASS offline term, month grid, year boundary and February")
        print("PASS odd/even, empty, invalid, cancellation, cleanup and retry")
    }
}
