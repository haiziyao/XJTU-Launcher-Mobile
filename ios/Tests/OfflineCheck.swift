import Foundation

@main
struct OfflineCheck {
    @MainActor static func main() async throws {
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
        precondition(CampusDay.part(model.selected, .day) == 28)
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
