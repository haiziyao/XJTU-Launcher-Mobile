import Foundation

// Offline only: no credentials, network or Keychain access.
private actor MemoryProfile: SessionPersistence {
    var login: SessionLogin?
    var snapshot: SessionSnapshot?
    func restore() -> (SessionLogin, SessionSnapshot?)? {
        login.map { ($0, snapshot) }
    }
    func save(_ login: SessionLogin) { self.login = login }
    func saveWeeks(_ snapshot: SessionSnapshot) { self.snapshot = snapshot }
    func clear() {
        login = nil
        snapshot = nil
    }
}

private actor Fixture {
    var cancellations = 0
    var loginCount = 0
    func request(_ input: String) async throws -> String {
        let body = try JSONSerialization.jsonObject(with: Data(input.utf8)) as! [String: Any]
        switch body["op"] as? String {
        case "login":
            loginCount += 1
            precondition(body["device"] as? String == "Launcher iOS")
            if loginCount == 2 { return #"{"status":"error","code":"Network"}"# }
            return #"{"status":"challenge","kind":"confirmSms","id":81}"#
        case "answer":
            if body["id"] as? Int == 81 {
                precondition(body["value"] as? String == "send")
                return #"{"status":"challenge","kind":"sms","id":82}"#
            }
            return #"{"status":"ok","session":42}"#
        case "cancel": cancellations += 1
        case "week":
            precondition(body["session"] as? Int == 42)
            let day = body["monday"] as! String
            return
                #"{"status":"ok","terms":[["2026-09-09","2027-01-17"]],"courses":[{"title":"测试","date":"\#(day)","start":1,"end":2}],"fetchedAt":1789000000000}"#
        case "campus":
            if body["kind"] as? String == "grades" {
                precondition(body["params"] == nil)
                return #"{"status":"challenge","id":85,"kind":"captcha"}"#
            }
            precondition(body["params"] is [String: Any])
        case "logout": break
        default: fatalError()
        }
        return #"{"status":"ok"}"#
    }
}

@main
struct SessionCheck {
    @MainActor static func main() async throws {
        let exams = try CampusPage(query: .exams, response: ["items": [
            ["course": "离线考试", "date": "2026/09/07 00:00:00",
             "time": "2026-09-07 09:00–11:00（第 1 场）", "location": "示例教室"],
            ["course": "待定", "date": "2026-02-30 08:00:00"],
        ]])
        precondition(exams.rows.first?.event?.day == CampusDay.term)
        precondition(exams.rows.first?.event?.time == "09:00–11:00")
        precondition(exams.rows.first?.event?.detail == "示例教室")
        precondition(exams.rows.last?.event == nil)
        print("PASS exam dates, repeated date in time range, location and invalid date")
        let fixture = Fixture()
        let store = MemoryProfile()
        let model = SchoolSession(store: store, transport: { try await fixture.request($0) })
        await model.restore()
        precondition(!model.restoring && !model.isLoggedIn && !model.offline)
        let login = Task {
            await model.login(name: "sample", password: "synthetic", policy: "auto", postgraduate: false)
        }
        for (step, answer) in [("confirmSms", "send"), ("sms", "000000")] {
            for _ in 0..<1000 {
                if model.challenge?.kind == step { break }
                try await Task.sleep(for: .milliseconds(1))
            }
            precondition(model.challenge?.kind == step && !model.busy)
            model.answer(answer)
        }
        await login.value
        precondition(model.isLoggedIn && !model.busy && model.account == "sample")
        for week in 0..<7 { await model.syncWeek(20704 + week * 7) }
        precondition(
            model.lessons.count == 6 && model.lessons[20703] == nil && model.lessons[20710]?.first?.title == "测试")
        _ = try await model.campus("roomOptions", params: [:])
        do {
            _ = try await model.campus("grades", interactive: false)
            fatalError()
        } catch let error as SessionError { precondition(error.code == "MfaRequired") }
        let pending = Task { @MainActor in _ = try await model.campus("grades") }
        for _ in 0..<1000 {
            if model.challenge != nil { break }
            try await Task.sleep(for: .milliseconds(1))
        }
        precondition(model.challenge?.kind == "captcha")
        pending.cancel()
        do {
            try await pending.value
            fatalError()
        } catch is CancellationError {}
        let cancels = await fixture.cancellations
        precondition(cancels == 2 && model.challenge == nil)
        let calendar = CalendarModel(scope: "fixture")
        calendar.terms = model.terms
        precondition(calendar.weekNumber(CampusDay.term) == 1)
        precondition(calendar.weekNumber(CampusDay.term - 1) == nil)
        precondition(calendar.weekNumber(CampusDay.term + 133) == nil)
        let recovered = SchoolSession(store: store, transport: { try await fixture.request($0) })
        await recovered.restore()
        precondition(recovered.terms == model.terms && recovered.offline && recovered.lessons == model.lessons && !recovered.isLoggedIn)
        await model.logout()
        let saved = await store.restore()
        precondition(saved == nil && !model.isLoggedIn && model.account == nil && model.lessons.isEmpty)
        print("PASS login, chained SMS, six weeks, params, cancellation, offline restore and logout")
    }
}
