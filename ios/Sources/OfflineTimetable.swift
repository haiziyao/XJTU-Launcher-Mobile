/// Each request owns its cancellation token, including when switching weeks.
enum OfflineTimetable {
    static func week(monday: Int64, latencyMs: UInt32 = 0, request: WeekRequest = WeekRequest()) async throws -> [DemoLesson] {
        try await withTaskCancellationHandler {
            try Task.checkCancellation()
            do {
                let lessons = try await request.demoWeek(epochDay: monday, latencyMs: latencyMs)
                try Task.checkCancellation()
                return lessons
            } catch WeekError.Cancelled {
                throw CancellationError()
            }
        } onCancel: {
            request.cancel()
        }
    }
}
