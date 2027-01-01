import CryptoKit
import Foundation

// Offline only: no credentials, network or Keychain access.
private actor MemoryProfile: SessionPersistence {
    var login: SessionLogin?
    var snapshot: SessionSnapshot?
    var blocked = false
    func blockCleanup(_ value: Bool) { blocked = value }
    func restore() throws -> (SessionLogin, SessionSnapshot?)? {
        if blocked { throw SessionError("CleanupPending") }
        return login.map { ($0, snapshot) }
    }
    func save(_ login: SessionLogin) { self.login = login }
    func saveWeeks(_ snapshot: SessionSnapshot) { self.snapshot = snapshot }
    func clear() throws {
        if blocked { throw SessionError("Storage") }
        login = nil
        snapshot = nil
    }
}

private actor Fixture {
    var weekRequests = 0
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
            weekRequests += 1
            if body["force"] as? Bool == true { return #"{"status":"error","code":"Network"}"# }
            let day = body["monday"] as! String
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            return
                #"{"status":"ok","terms":[["2026-09-09","2027-01-17"]],"courses":[{"title":"测试","date":"\#(day)","start":1,"end":2}],"fetchedAt":\#(now)}"#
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
    @MainActor private static func checkCleanupAndLoginFailures() async throws {
        let store = MemoryProfile()
        let owner = SessionLogin(name:"sample", password:"", policy:"auto", postgraduate:false)
        await store.save(owner)
        let session = SchoolSession(store: store) { _ in fatalError("No campus request during local cleanup") }
        await session.restore()
        precondition(session.offline)
        await store.blockCleanup(true)
        await session.logout()
        precondition(session.account == nil && session.cleanupPending && !session.clearingLogin)
        let relaunched = SchoolSession(store: store) { _ in fatalError("A signed-out session cannot resume") }
        await relaunched.restore()
        precondition(relaunched.cleanupPending && relaunched.account == nil)
        await store.blockCleanup(false)
        await relaunched.retryCleanup()
        let old = try await store.restore()
        precondition(old == nil && !relaunched.cleanupPending && relaunched.error == nil)
        for (payload, code) in [
            (#"{"status":"error","code":"EntryUnavailable"}"#, "A01"),
            (#"{"status":"error","code":"Http","detail":"二次验证","httpStatus":500}"#, "A05")
        ] {
            let model = SchoolSession(store: store) { _ in payload }
            await model.login(name:"sample", password:"fixture", policy:"auto", postgraduate:false)
            precondition(model.error?.contains(code) == true && !model.isLoggedIn)
        }
        for (policy, hint) in [("direct", "校外"), ("webvpn", "校内")] {
            let model = SchoolSession(store: store) { _ in #"{"status":"error","code":"EntryUnavailable"}"# }
            await model.login(name: "sample", password: "fixture", policy: policy, postgraduate: false)
            precondition(model.error?.contains(hint) == true && model.error?.contains("A01") == true)
        }
        for (step, hint) in [("图形验证码", "验证图片"), ("提交二次验证", "新收到"),
                             ("CAS 二次验证检查", "验证服务"), ("未知的二次验证消息", "验证服务")] {
            let model = SchoolSession(store: store) { _ in
                #"{"status":"error","code":"Http","detail":"\#(step)","httpStatus":500}"#
            }
            await model.login(name: "sample", password: "fixture", policy: "auto", postgraduate: false)
            let text = model.error ?? ""
            precondition(text.contains("A05") && text.contains(hint) && !text.contains(step) && !text.contains("500"))
        }
        for (kind, hint) in [("confirmSms", "请勿连续获取"), ("sms", "新收到")] {
            let model = SchoolSession(store: store) { input in
                let body = try JSONSerialization.jsonObject(with: Data(input.utf8)) as? [String: Any]
                if body?["op"] as? String == "login" {
                    return #"{"status":"challenge","kind":"\#(kind)","id":95}"#
                }
                precondition(body?["op"] as? String == "answer")
                return #"{"status":"error","code":"Http","detail":"短信验证","httpStatus":500}"#
            }
            let login = Task {
                await model.login(name: "sample", password: "fixture", policy: "webvpn", postgraduate: false)
            }
            for _ in 0..<1000 {
                if model.challenge?.kind == kind { break }
                try await Task.sleep(for: .milliseconds(1))
            }
            precondition(model.challenge?.kind == kind)
            model.answer(kind == "sms" ? "000000" : "send")
            await login.value
            let text = model.error ?? ""
            precondition(text.contains("A05") && text.contains(hint) && !text.contains("500"))
            precondition(!model.isLoggedIn && !model.busy && model.challenge == nil)
        }
        let denied = SessionError("Http", fault: .campus, httpStatus: 403)
        let busy = SessionError("Http", fault: .campus, httpStatus: 502)
        precondition(denied.localizedDescription.contains("服务权限") && denied.localizedDescription.contains("C01"))
        precondition(busy.localizedDescription.contains("暂时不可用") && busy.localizedDescription.contains("C01"))
        precondition(!busy.localizedDescription.contains("502") && !denied.localizedDescription.contains("403"))
        precondition(SessionError("Http", fault: .campus, httpStatus: 909).httpStatus == nil)
        precondition(SessionError("Unexpected", fault: .campus, httpStatus: 403).httpStatus == nil)
        print("PASS pending logout, safe A01/A05 guidance, denied vs unavailable C01")
    }

    private static func checkSelectionStorage() async throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let testKey = SymmetricKey(size: .bits256)
        let storage = SelectionStorage(root: root) { _, _ in testKey }
        let owner = String(repeating: "a", count: 64)
        let other = String(repeating: "b", count: 64)
        let marker = "sample-local-choice"
        _ = try await storage.access(.wishes, owner: owner, save: marker)
        let saved = try await storage.access(.wishes, owner: owner)
        let empty = try await storage.access(.wishes, owner: other)
        precondition(saved == marker && empty.isEmpty)
        let file = root.appendingPathComponent("\(owner)-wishes")
        let data = try Data(contentsOf: file)
        precondition(data.range(of: Data(marker.utf8)) == nil)
        try data.write(to: root.appendingPathComponent("\(other)-wishes"))
        try data.write(to: root.appendingPathComponent("\(owner)-roster"))
        let switched = try? await storage.access(.wishes, owner: other)
        let swapped = try? await storage.access(.roster, owner: owner)
        precondition(switched == nil && swapped == nil)
        let long = try? await storage.access(.wishes, owner: owner, save: String(repeating: "x", count: 131073))
        precondition(long == nil)
    }

    @MainActor private static func checkCalendarCorrections() async {
        let store = MemoryProfile()
        let session = SchoolSession(store: store) { input in
            let body = try JSONSerialization.jsonObject(with: Data(input.utf8)) as! [String: Any]
            if body["op"] as? String == "login" { return #"{"status":"ok","session":17}"# }
            let day = body["monday"] as! String
            if day == "2026-09-07" {
                return #"{"status":"ok","terms":[["2026-09-07","2027-01-17"]],"courses":[],"fetchedAt":100}"#
            }
            if day == "2026-09-14" {
                return #"{"status":"ok","terms":[["2026-09-14","2027-01-24"]],"courses":[],"fetchedAt":200}"#
            }
            return #"{"status":"ok","offline":true,"terms":[["2026-09-07","2027-01-17"]],"courses":[],"fetchedAt":1}"#
        }
        await session.login(name: "fixture", password: "synthetic", policy: "auto", postgraduate: false)
        let monday = CampusDay.term
        for i in 0..<9 { await session.syncWeek(monday + 7 * i) }
        let corrected = (monday + 7)...(monday + 139)
        precondition(session.savedAt(monday + 7) == nil && session.terms == [corrected],
                     "An older offline week must not revive an obsolete calendar")
        let restored = SchoolSession(store: store) { _ in #"{"status":"error","code":"Network"}"# }
        await restored.restore()
        precondition(restored.offline && restored.terms == [corrected])
        print("PASS corrected academic dates survive eviction, offline replies and restart")
    }

    static func serviceRecords() throws {
        let bus: [[String: Any]] = [
            ["departureStation":"甲站","arrivalStation":"乙站","runTime":"12:30","seatCount":12,"usedSeatCount":14],
            ["lineName":"校内循环线","runTime":"8:05:00","seatCount":30,"usedSeatCount":10],
            ["lineName":"另一线路","runTime":"待定","remain":0]
        ]
        let lines = ServiceBatch(kind: "busLines", data: bus, cardCount: 3)!
        precondition(lines.rows.map(\.id) == [1, 0, 2])
        precondition(lines.rows[0].badge == "余 20 座" && lines.rows[1].badge == nil)
        precondition(lines.filtered(group: "甲站 → 乙站", flagged: false, keyword: "").first?.id == 0)
        precondition(ServiceBatch(kind: "busLines", data: bus, cardCount: 4) == nil)
        let records = ["rows": [
            ["course": "光学", "status": "出勤", "date": "2026-12-30"],
            ["course": "力学", "status": "迟到", "date": "2026-02-30"],
            ["course": "力学", "date": "2026-12-29"]
        ]]
        let attend = ServiceBatch(kind: "attendance", data: records, cardCount: 3)!
        precondition(attend.rows.first?.day == "2026-12-30" && attend.rows[1].day == nil)
        precondition(attend.filtered(group: "力学", flagged: true, keyword: "").map(\.id) == [1])
        let drive: [[String: Any]] = [["name":"练习","is_folder":false],["name":"课件","is_folder":true]]
        let files = ServiceBatch(kind: "drive", data: ["items":drive], cardCount: 2)!
        precondition(files.rows.map(\.id) == [1, 0])
        precondition(files.filtered(group: "文件", flagged: false, keyword: "练").first?.id == 0)
        precondition(ServiceBatch.more(kind: "drive", data: ["total":31], page: 1, count: 30))
        precondition(!ServiceBatch.more(kind: "drive", data: ["total":31], page: 2, count: 1))
        precondition(!ServiceBatch.more(kind: "teachers", data: ["totalnum":"20"], page: 1, count: 20))
        precondition(!ServiceBatch.more(kind: "attendance", data: ["page_size":50, "total":2], page: 1, count: 2))
        precondition(ServiceBatch.more(kind: "textbooks", data: [], page: 1, count: 20))
        precondition(!ServiceBatch.more(kind: "textbooks", data: [], page: 200, count: 20))
        let notices = try CampusPage(query: .notices("dean"), response: ["data":[
            ["title": "有效公告", "url": "https://dean.xjtu.edu.cn/notice"],
            ["title": "过期链接", "url": "https://dean.xjtu.edu.cn.example.invalid/notice"],
            ["title": "缺少原文"]
        ]])
        precondition(notices.rows.count == 3 && notices.rows[0].url != nil)
        precondition(notices.rows[1].url == nil && notices.rows[2].url == nil)
        print("PASS service filters, ordered records, pagination boundaries and mixed notice links")
    }

    @MainActor static func main() async throws {
        try serviceRecords()
        await checkCalendarCorrections()
        try await checkSelectionStorage()
        try await checkCleanupAndLoginFailures()
        let raw = try await mobileRequest(json: #"{"op":"teachingDay","date":"2099-10-01","courses":[[1,2],[5,6]]}"#)
        let day = try JSONSerialization.jsonObject(with: Data(raw.utf8)) as? [String: Any]
        precondition(day?["status"] as? String == "ok")
        precondition((day?["periods"] as? [[Int]])?[4] == [840, 890])
        precondition(day?["roomStart"] as? Int == 1)
        precondition(day?["active"] as? [Int] == [] && day?["next"] as? [Int] == [])
        var ledger: [String: Any] = [
            "balance": 6280, "today": 1460, "spent": 2770,
            "transactions": [["kind": "二维码支付", "time": "2026-12-24 12:18", "cents": -1460]],
        ]
        let wallet = try CampusPage(query: .wallet, response: ["data": ledger])
        precondition(wallet.summary == "余额 ¥62.80" && wallet.rows.first?.value == "−¥14.60")
        precondition(wallet.note?.contains("今日支出 ¥14.60") == true && wallet.note?.contains("本月支出 ¥27.70") == true)
        ledger["today"] = NSNull()
        let partial = try CampusPage(query: .wallet, response: ["data": ledger])
        precondition(partial.partialWallet && partial.note?.contains("今日支出 暂不可用") == true)
        print("PASS offline teaching day, QR debit, partial wallet totals")
        // Exercise the production UniFFI catalog and iOS parser without a login or any service request.
        let catalog = try await SchoolSession(store: MemoryProfile()).campus("catalog")
        let items = try CampusOperation.decode(catalog)
        let queries = items.filter { !$0.writes }
        let operations = items.filter(\.writes)
        precondition(queries.count == 71 && operations.count == 16)
        precondition(Set(items.map(\.kind)).count == items.count)
        precondition(Set(items.map(\.group)) == ["教务","学堂","生活","体育","办事"])
        for item in items {
            precondition(!item.title.isEmpty && !item.section.isEmpty)
            precondition(Set(item.fields.map(\.key)).count == item.fields.count)
            if let kind = item.source {
                guard let source = items.first(where: { $0.kind == kind }) else { fatalError("Missing list") }
                precondition(!source.writes && source.source == nil && !source.missingRecord([:]))
                precondition(item.missingRecord([:]) && item.prompt?.isEmpty == false)
            }
        }
        let activities = items.first { $0.kind == "activities" }!
        precondition(activities.source == "courses" && activities.missingRecord(["id": 0]))
        precondition(!activities.missingRecord(["id": 11]))
        let onlyID = try activities.parameters(["id": "11", "_context": "大学物理", "_purpose": "submitWork"])
        precondition(onlyID.count == 1 && onlyID["id"] as? UInt64 == 11)
        let work = items.first { $0.kind == "submitWork" }!
        let venue = items.first { $0.kind == "bookVenue" }!
        let slots = items.first { $0.kind == "venueAvailability" }!
        precondition(!slots.missingRecord(["project": 91009]))
        precondition(slots.missingRecord(["date": "2026-12-30"]))
        precondition(venue.missingRecord(["project": 91009, "stock": 9100901]))
        precondition(work.acceptsNextPreview(old: 5, new: 7, secondStep: false, hasFile: true, hasCaptcha: false))
        precondition(!work.acceptsNextPreview(old: 5, new: 5, secondStep: false, hasFile: true, hasCaptcha: false))
        precondition(!work.acceptsNextPreview(old: 5, new: 6, secondStep: false, hasFile: false, hasCaptcha: false))
        precondition(!work.acceptsNextPreview(old: 5, new: 7, secondStep: true, hasFile: true, hasCaptcha: false))
        precondition(venue.acceptsNextPreview(old: 5, new: 7, secondStep: false, hasFile: false, hasCaptcha: true))
        precondition(!venue.acceptsNextPreview(old: 5, new: 7, secondStep: false, hasFile: false, hasCaptcha: false))
        print("PASS Rust → Swift campus catalog, 71 queries and 16 actions in five groups")
        try await parity()
        try await reviewScenarios()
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
        await model.syncWeek(20704)
        await model.syncWeek(20705)
        let recentRequests = await fixture.weekRequests
        precondition(recentRequests == 1)
        await model.syncWeek(20704, force: true)
        precondition(model.status?.contains("仍显示上次") == true && model.lessons[20703]?.first?.title == "测试")
        precondition(model.status?.contains("检查网络") == true && model.status?.contains("A02") == true)
        precondition(Fault.week.message.contains("课表") && Fault.week.message.contains("T01"))
        precondition(Fault.weekParse.message.contains("课表内容") && Fault.weekParse.message.contains("T02"))
        precondition(Fault.feed.message.contains("社区") && Fault.feed.message.contains("S01"))
        await model.syncWeek(20705)
        let retryRequests = await fixture.weekRequests
        precondition(retryRequests == 3 && model.status == nil, "Retry the failed refresh even inside the five-minute window")
        print("PASS recent week reused, failed refresh keeps lessons, next visit retries")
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
        let saved = try await store.restore()
        precondition(saved == nil && !model.isLoggedIn && model.account == nil && model.lessons.isEmpty)
        print("PASS login, chained SMS, six weeks, params, cancellation, offline restore and logout")
    }
}

private actor ParityFixture {
    private var replies: [String] = []
    private var actions: [String] = []
    func use(_ responses: [String]) {
        precondition(replies.isEmpty)
        replies = responses
        actions = []
    }
    func check(_ expected: [String]) { precondition(replies.isEmpty && actions == expected) }
    func call(_ input: String) -> String {
        let body = try! JSONSerialization.jsonObject(with: Data(input.utf8)) as! [String:Any]
        if body["op"] as? String == "login" { return #"{"status":"ok","session":35}"# }
        if body["op"] as? String == "logout" { return #"{"status":"ok"}"# }
        precondition(body["op"] as? String == "campus" && body["session"] as? Int == 35)
        let p = body["params"] as? [String:Any]
        let action = p?["action"] as? String ?? body["kind"] as! String
        if action == "confirm" {
            precondition(p?["confirmed"] as? Bool == true)
            actions.append(action + String(p!["token"] as! Int))
        } else { actions.append(action) }
        return replies.removeFirst()
    }
}

private actor FeedbackStub {
    var codes = [Fault]()
    func send(_ fault: Fault) -> Bool { codes.append(fault); return true }
    func check(_ expected: [Fault]) { precondition(codes == expected) }
}

extension SessionCheck {
    @MainActor static func parity() async throws {
        let fixture = ParityFixture()
        let session = SchoolSession(store:MemoryProfile(), transport: { await fixture.call($0) })
        await session.login(name:"synthetic", password:"fixture", policy:"auto", postgraduate:false)
        let january = CampusDay.index(CampusDay.calendar.date(from: DateComponents(year: 2027, month: 1, day: 1))!)
        let midnight = Int64(CampusDay.date(january).timeIntervalSince1970 * 1000)
        let stamps = ["2027-01-01 00:03:11", "2026-12-31 16:03:33Z", "2027-01-01T01:03:22+09:00",
                      "2027/01/01 00:03:02", "2026-12-31T15:59Z", "2027-02-30 09:30"]
        let mixed = stamps.enumerated().map { ["time": $0.element, "merchant": String($0.offset)] }
        let parsed = try CampusPage(query: .wallet, response: ["data": ["transactions": mixed]])
        precondition(parsed.rows.map(\.title) == ["1","2","0","3","4","5"])
        precondition(parsed.rows.prefix(4).allSatisfy { $0.transaction?.day == january && $0.transaction?.time == "00:03" })
        precondition(parsed.rows[4].transaction?.day == january - 1 && parsed.rows[5].transaction?.day == nil)
        print("PASS mixed ledger dates, time zones and same-minute ordering")
        let ledger = CampusStore(currentDay: { january })
        let december = #"{"status":"ok","data":{"balance":0,"today":2770,"spent":2770,"asOfMs":\#(midnight - 1),"transactions":[]}}"#
        let januaryLedger = #"{"status":"ok","data":{"balance":0,"today":0,"spent":0,"asOfMs":\#(midnight),"transactions":[]}}"#
        await fixture.use([december, januaryLedger])
        let balance = try await ledger.load(.wallet, session)
        precondition(balance.wallet?.month == "¥0.00" && balance.day == january)
        _ = try await ledger.load(.wallet, session)
        await fixture.check(["wallet", "wallet"])
        await fixture.use([december, december])
        do {
            _ = try await ledger.load(.wallet, session, force: true)
            fatalError("Do not display a previous month's ledger")
        } catch let error as SessionError { precondition(error.code == "WalletDate") }
        precondition(ledger.cached(.wallet, session) == nil)
        await fixture.check(["wallet", "wallet"])
        print("PASS wallet crossing Beijing New Year, retry bounded to one read")
        let store = CampusStore()
        let empty = #"{"status":"ok","items":[]}"#
        let failure = #"{"status":"error","code":"Network"}"#
        let assignment = #"{"status":"ok","items":[{"title":"测试作业","endTime":"2027-02-01T11:00:00+08:00"}]}"#
        await fixture.use([empty, failure])
        await store.start(session)
        precondition(store.agenda.isEmpty && store.agendaStatus?.hasPrefix("作业未同步") == true)
        await fixture.check(["exams","homework"])
        await fixture.use([empty, assignment, failure])
        _ = try await store.load(.homework,session)
        precondition(store.agendaStatus == nil && store.agenda.isEmpty)
        _ = try await store.load(.homework,session,force:true)
        _ = try? await store.load(.homework,session,force:true)
        precondition(store.agenda.count == 1 && store.agendaStatus?.contains("上次记录") == true)
        print("PASS empty vs missing, stale agenda, recovery")

        let uri = "https://rg.lib.xjtu.edu.cn:8086/qavail/?sp=ABC&seat=002"
        precondition(SeatCode(uri)?.seat == "002")
        for invalid in [uri+"#x",uri+"&seat=3",uri+"%20",uri+"=",uri.replacingOccurrences(of:"ABC", with:"a/b"),
                        uri.replacingOccurrences(of:"rg.lib", with:"other@rg.lib"),"https://invalid.example/"] {
            precondition(SeatCode(invalid) == nil)
        }
        let action = LibraryAction.prepare(floor:"xingqing2floor",area:"ABC",seat:"002")
        let ticket: [String:Any] = ["area":"A", "seat":"002", "canCancel":true,
                                    "canChange":true, "actions":["leave","leave","unknown"]]
        let current = LibraryReview.parse(["ticket":ticket], for: .current)
        precondition(current.offered == ["change","leave","cancel"])
        let disabled = LibraryReview.parse(["ticket":["area":"A", "seat":"002", "canCancel":false,
                                                        "actions":["cancel"]]], for: .current)
        precondition(!disabled.offered.contains("cancel"))
        let wrong = LibraryReview.parse(["operation":"leave", "seat":"002", "area":"A", "token":3],
                                        for:.manage("cancel"))
        precondition(wrong.next == nil && wrong.fault == .draft)
        let mismatch = LibraryReview.parse(["area":"A","seat":"111","token":1,"cancel":false], for:action)
        precondition(mismatch.next == nil && mismatch.fault == .draft)
        let corrupt = LibraryReview.parse(["result":"rejected", "reason":"<html>invalid</html>"],
                                          for:.confirm(token:1,operation:"book"))
        precondition(!corrupt.message.contains("html") && corrupt.next == .current)
        print("PASS available library actions, mismatched drafts and rejection text")
        let book = #"{"status":"ok","data":{"area":"A","seat":"002","token":1,"cancel":false}}"#
        let booked = #"{"status":"ok","data":{"result":"booked","ticket":{"area":"A","seat":"002","actions":["checkin"]}}}"#
        let ready = #"{"status":"ok","data":{"operation":"checkin","area":"A","seat":"002","token":2}}"#
        let done = #"{"status":"ok","data":{"operation":"checkin","result":"refreshed","ticket":{"area":"A","seat":"002"}}}"#
        let unknown = #"{"status":"error","code":"LibraryUnknown"}"#
        await fixture.use([unknown,book])
        let (preview,_) = try await session.library.perform(action,session:session)
        await fixture.check(["prepare","prepare"])
        guard let confirm = preview.next else { fatalError("missing preview") }
        await fixture.use([booked])
        let (only,_) = try await session.library.perform(confirm, session:session)
        precondition(only.title == "预约成功")
        await fixture.check(["confirm1"])
        await fixture.use([booked,ready,done])
        let (checked,_) = try await session.library.perform(confirm, session:session,arrived:true)
        precondition(checked.title == "预约成功，已签到")
        await fixture.check(["confirm1","prepareCheckin","confirm2"])
        await fixture.use([booked,ready.replacingOccurrences(of:"002", with:"003")])
        let (unverified,_) = try await session.library.perform(confirm,session:session,arrived:true)
        precondition(unverified.message.contains("签到结果未确认"))
        precondition(unverified.offered.isEmpty && unverified.next == .current)
        await fixture.check(["confirm1","prepareCheckin"])
        await fixture.use([booked,ready,unknown])
        let (lost,_) = try await session.library.perform(confirm,session:session,arrived:true)
        precondition(lost.title == "预约成功" && lost.message.contains("未确认"))
        precondition(lost.offered.isEmpty && lost.next == .current)
        await fixture.check(["confirm1","prepareCheckin","confirm2"])
        await fixture.use([unknown])
        do { _ = try await session.library.perform(confirm,session:session); fatalError() }
        catch let error as SessionError { precondition(error.fault == .booking) }
        await fixture.check(["confirm1"])
        await fixture.use([#"{"status":"error","code":"LibraryExisting"}"#,
            #"{"status":"ok","data":{"operation":"change","area":"A","seat":"002","from":{"area":"B","seat":"009"},"token":3}}"#])
        let (change,_) = try await session.library.perform(action,session:session)
        precondition(change.next == .confirm(token:3,operation:"change") && change.message.contains("009"))
        await fixture.check(["prepare","prepareChange"])
        await session.logout()
        await store.start(session)
        precondition(store.agenda.isEmpty && store.agendaStatus == nil)
        print("PASS QR parsing, preflight, change, optional check-in, mismatched seat, single submit and logout")

        let name = "launcher.test." + UUID().uuidString
        let defaults = UserDefaults(suiteName:name)!
        defer { defaults.removePersistentDomain(forName:name) }
        let sink = FeedbackStub()
        let gate = Feedback(defaults:defaults,send:{ await sink.send($0) })
        gate.record(.redirect)
        gate.record(.week)
        precondition(gate.prompt && gate.allowed == nil)
        gate.decide(false)
        gate.record(.site)
        precondition(!gate.prompt && gate.allowed == false)
        await sink.check([])
        gate.decide(true)
        for code in [Fault.campus,.campus,.record,.week,.network] { gate.record(code) }
        try await Task.sleep(for:.milliseconds(80))
        await sink.check([.campus,.record,.week])
        gate.decide(false)
        precondition(Feedback(defaults:defaults).allowed == false)
        precondition(Fault.classify("Rejected",operation:"login") == nil)
        precondition(Fault.classify("Http",operation:"login",detail:"认证跳转") == .redirect)
        let data = Feedback.body(.redirect)!
        let event = try JSONSerialization.jsonObject(with:data) as! [String:Any]
        precondition(Set(event.keys) == ["kind","title","body","contact","steps","website","consent"])
        precondition((event["body"] as? String)?.hasPrefix("错误码 A03 · 版本 ") == true)
        let invalid = SchoolSession(store: MemoryProfile(), feedback:gate, transport: { _ in "corrupt payload" })
        await invalid.login(name:"test", password:"synthetic", policy:"auto", postgraduate:false)
        precondition(invalid.error == Fault.response.message)
        let failed = SchoolSession(store: MemoryProfile(), feedback:gate, transport: { _ in throw CocoaError(.fileReadUnknown) })
        await failed.login(name:"test", password:"synthetic", policy:"auto", postgraduate:false)
        precondition(failed.error == Fault.bridge.message)
        await sink.check([.campus,.record,.week])
        print("PASS consent, deduplication, rate limit and feedback fields with in-memory transport")
    }
}

extension SessionCheck {
    @MainActor static func reviewScenarios() async throws {
        typealias Day = CampusDay
        typealias Row = [String: Any]
        let today = Day.term
        let base = Day.milliseconds(Day.date(today))
        let start = base + 9 * 3_600_000
        let end = start + 7_200_000
        let row: Row = ["date": Day.iso(today), "course": "数学", "time": "09:00–11:00",
                        "startAtMs": start, "endAtMs": end, "seat": "06"]
        let examPage = try CampusPage(query: .exams, response: ["items": [row]])
        let exam = examPage.rows[0].event!
        precondition(exam.phase(start-1, today) == .upcoming && exam.seat == "06")
        precondition(exam.phase(start, today) == .active && exam.phase(end, today) == .past)
        precondition(Reminder.ordered(exam, nil, now: start, today: today))
        precondition(Reminder.ordered(nil, exam, now: end, today: today))
        let deadline = end + 172_800_000
        let tasks: [Row] = [
            ["id":9,"title":"练习一", "course":"物理", "endAtMs":deadline+60_000, "dueSoonAtMs":end+60_000],
            ["id":7,"title":"练习一", "course":"数学", "endAtMs":deadline, "dueSoonAtMs":end],
            ["title":"练习二", "course":"口语", "endTime":"待定"],
        ]
        let homework = try CampusPage(query: .homework, response: ["items":tasks])
        let early = homework.rows[1].event!
        precondition(early.detail == "数学" && early.sourceID == "7" && homework.rows[2].event == nil)
        precondition(!early.urgent(end-1) && early.urgent(end) && !early.urgent(deadline))
        precondition(early.remaining(end,today) == "还剩 48 小时" && early.remaining(deadline,today+2) == "已过截止")
        precondition(Reminder.ordered(early, homework.rows[0].event, now: end, today: today))
        precondition(Day.delay(from: end-1, boundaries: early.transitions) == .milliseconds(1))
        let winter = try await TeachingRequest(day: Day.term+40).read()
        let summer = try await TeachingRequest(day: Day.term).read()
        precondition(winter.startLabel(5) == "14:00" && summer.startLabel(5) != winter.startLabel(5))
        precondition(winter.startLabel(11) == nil && winter.startLabel(0) == nil)
        print("PASS teaching seasons, active exam boundaries, same-title assignments and 48-hour urgency")

        let history: [Row] = [
            ["cents": -1460, "time":"2026-12-24 12:18", "kind":"二维码支付"],
            ["cents": 100, "income":true, "time":"2026-12-24 15:00","kind":"退款"],
            ["cents": 20, "income":false, "time":"2026-12-25 07:00", "kind":"未确定"],
        ]
        let now = Day.milliseconds()
        let ledger: Row = ["balance":0,"today":0,"spent":1460,"transactions":history,"asOfMs":now]
        let wallet = try CampusPage(query:.wallet, response:["data":ledger])
        precondition(wallet.wallet?.amount == "¥0.00" && wallet.wallet?.hasLedger == true && !wallet.partialWallet)
        precondition(wallet.rows.map(\.value) == ["¥0.20","+¥1.00","−¥14.60"])
        precondition(wallet.rows[0].transaction?.unknown == true && wallet.rows[1].transaction?.income == true)
        let missing = try CampusPage(query:.wallet, response:["data":["balance":0]])
        precondition(missing.partialWallet && missing.wallet?.hasLedger == false && missing.rows.isEmpty)
        let empty = try CampusPage(query:.wallet, response:["data":["transactions":[Row]()]])
        precondition(empty.wallet?.hasLedger == true && empty.wallet?.amount == "暂不可用")
        let pairs = CampusOptions(campuses: [.init(id:"x",name:"兴庆"), .init(id:"i",name:"创新港")],
            buildings: [.init(id:"a",name:"主楼 A",campus:"x"), .init(id:"b",name:"涵英楼",campus:"i")])
        precondition(pairs.preferred(nil)?.building == "a" && pairs.preferred(["i","b"])?.building == "b")
        precondition(pairs.preferred(["i","a"]) == nil && !pairs.valid("x","b") && pairs.preferred(["x"]) == nil)
        let query = CampusQuery.rooms("x", "a", "2026-12-28", 3)
        let rooms: [Row] = [["name":"主楼A 305","building":"主楼A","category":"多媒体教室","capacity":96],
                            ["name":"研讨室","capacity":NSNull()]]
        let free = try CampusPage(query:query, response:["data":rooms])
        precondition(free.rooms.map(\.name) == ["主楼A 305", "研讨室"])
        precondition(free.rooms[0].capacity == "96" && free.rooms[1].capacity.isEmpty)
        precondition(free.rows.count == free.rooms.count)
        let noRooms = try CampusPage(query:query, response:["data":[Row]()])
        precondition(noRooms.rooms.isEmpty && noRooms.summary == "0 间")
        do {
            _ = try CampusPage(query:query, response:["data":[["category":"教室"]]])
            preconditionFailure("Missing room name accepted")
        } catch is CampusPage.InvalidResponse {}
        print("PASS wallet directions, absent vs empty, campus/building validation")

        var draft = LoginDraft()
        draft.name = "sample"
        draft.password = "fixture"
        draft.revealed = true
        draft.channel = "webvpn"
        precondition(draft.password == "fixture")
        draft.name = "other"
        precondition(draft.password.isEmpty && !draft.revealed)
        draft.password = "new"
        draft.clear()
        precondition(draft.account.isEmpty && draft.password.isEmpty)
        let service = Fixture()
        let memory = MemoryProfile()
        let session = SchoolSession(store: memory, transport: { try await service.request($0) })
        let pending = Task { await session.login(name: "one", password: "fixture", policy: "direct", postgraduate: false) }
        for _ in 0..<1000 {
            if session.challenge != nil { break }
            try await Task.sleep(for: .milliseconds(1))
        }
        precondition(session.verifyingLogin)
        await session.login(name:"two", password:"fixture", policy:"direct", postgraduate:false)
        let count = await service.loginCount
        precondition(count == 1)
        session.cancel()
        await pending.value
        precondition(session.loginResetID == 1 && session.challenge == nil && !session.isLoggedIn)
        await session.login(name:"one", password:"fixture", policy:"webvpn", postgraduate:false)
        let saved = try await memory.restore()
        precondition(saved == nil && session.error?.contains("切换通道") == true)
        let report = ManualFeedback(issue: "  测试预览中填写的问题描述。  ", contact:"")
        let json = try JSONSerialization.jsonObject(with: report.payload!) as! Row
        precondition(Set(json.keys) == ["kind","title","body","steps","contact","website","consent"])
        precondition(json["body"] as? String == report.issue + "\n\n应用版本　" + report.version)
        precondition(json["contact"] as? String == "" && json["consent"] as? Bool == true)
        precondition(ManualFeedback(issue:"太短", contact:"").payload == nil)
        precondition(!ManualFeedback(issue:report.issue, contact:String(repeating:"1",count:101)).valid)
        print("PASS in-memory login draft, duplicate submit, cancelled verification and manual feedback preview")
    }
}
