// This file belongs to the generated UI-test project only. School calls and stored login credentials are replaced by fixtures.
#if LAUNCHER_UI_TESTS
import Foundation

private actor TestStore: SessionPersistence {
    func restore() -> (SessionLogin, SessionSnapshot?)? {
        guard ProcessInfo.processInfo.arguments.contains("-fixtureCampus") else { return nil }
        let owner = ProcessInfo.processInfo.arguments.contains("-selectionSample")
            ? ProcessInfo.processInfo.environment["DEMO_FIXTURE"] ?? "sample" : "demo_student"
        return (SessionLogin(name: owner, password: "fixture", policy: "auto", postgraduate: false), nil)
    }
    func save(_ login: SessionLogin) {}
    func saveWeeks(_ snapshot: SessionSnapshot) {}
    func clear() {}
}

extension SchoolSession {
    static func offlineUITests() -> SchoolSession {
        let service = TestCampus()
        return SchoolSession(store: TestStore(), transport: { try await service.reply($0) })
    }
}

private actor TestCampus {
    typealias Object = [String: Any]
    typealias Day = CampusDay
    let today = Day.index(Date())
    let now = Day.milliseconds()
    var attempts = 0
    var walletReads = 0
    private var chatReads = 0
    var venueToken = 0
    private let buildings = [
        ["id":"m", "name":"主楼A", "campus":"x"], ["id":"d", "name":"东二", "campus":"x"],
        ["id":"h", "name":"涵英楼", "campus":"i"], ["id":"j", "name":"教学一楼", "campus":"y"],
        ["id":"b", "name":"主楼B", "campus":"x"], ["id":"c", "name":"主楼C", "campus":"x"],
        ["id":"md", "name":"主楼D", "campus":"x"], ["id":"e", "name":"主楼E", "campus":"x"],
        ["id":"one", "name":"教一楼", "campus":"x"], ["id":"two", "name":"教二楼", "campus":"x"],
        ["id":"zh", "name":"中一楼", "campus":"x"]
    ]
    private var retriedFiles = false

    private func directory(_ kind: String, _ params: Object) throws -> Object {
        var rows: [Object] = []
        var cards: [Object] = []
        func add(_ row: Object, _ title: String, _ text: String, links: [Object] = []) {
            rows.append(row)
            cards.append(["title":title, "text":text, "links":links])
        }
        var data: Any
        switch kind {
        case "attendance", "punches":
            guard let from = params["from"] as? String, let to = params["to"] as? String,
                from <= to, params["page"] as? Int == 1, params.count == 3 else { throw SessionError("Rejected") }
            for i in [1, 2] {
                let day = Day.iso(today - i)
                guard from <= day && day <= to else { continue }
                let name = i == 1 ? "工程制图" : "数据结构"
                let room = i == 1 ? "中二 201" : "主楼 A102"
                let status = i == 1 ? "迟到" : "出勤"
                if kind == "attendance" {
                    add(["id":"A\(i)", "course":name, "date":day, "week":"15", "start":i == 1 ? 3 : 1,
                        "end":i == 1 ? 6 : 2, "status":status, "place":room], name, "日期  \(day)\n地点  \(room)\n状态  \(status)")
                } else {
                    let time = day + (i == 1 ? " 09:58:00" : " 07:54:00")
                    add(["id":"P\(i)", "time":time, "valid":true, "place":room], time, "地点  \(room)\n有效  是")
                }
            }
            data = ["page":1, "page_size":50, "total":rows.count, "rows":rows] as Object
        case "busLines":
            guard params["date"] is String, params.count == 1 else { throw SessionError("Rejected") }
            for (time, end, from, to, left) in [
                ("12:30", "13:30", "创新港", "兴庆校区", 0),
                ("08:05", "09:15", "兴庆校区", "创新港", 15),
                ("09:00", "10:05", "兴庆校区", "创新港", 3)
            ] {
                add(["departureStation":from, "arrivalStation":to, "runTime":time, "arrivalTime":end,
                     "seatCount":36, "usedSeatCount":36-left], from+" → "+to, "发车  \(time)\n到达  \(end)\n总座位数  36")
            }
            data = rows
        case "departments":
            guard params.isEmpty else { throw SessionError("Rejected") }
            add(["name":"物理学院", "phone":"000-0001"], "物理学院", "电话  000-0001")
            add(["name":"数学学院", "phone":"000-0002"], "数学学院", "电话  000-0002")
            add(["name":"教务中心"], "教务中心", "")
            data = rows
        case "teachers":
            guard params["page"] as? Int == 1, let name = params["keyword"] as? String, !name.isEmpty
                else { throw SessionError("Rejected") }
            for dept in ["物理学院", "数学学院"] {
                add(["name":"示例教师", "department":dept, "professionalTitle":"讲师"],
                    "示例教师", "院系  " + dept + "\n职称  讲师")
            }
            data = ["teacherData":rows, "totalnum":"2"] as Object
        case "textbooks":
            guard params["page"] as? Int == 1, let keyword = params["keyword"] as? String,
                !keyword.isEmpty, params.count == 2 else { throw SessionError("Rejected") }
            for publisher in ["示例甲社", "示例乙社"] {
                let title = keyword + (publisher == "示例甲社" ? " · 上册" : " · 下册")
                add(["title":title, "publisher":publisher, "author":"教材编写组"],
                    title, "出版社  " + publisher + "\n作者  教材编写组")
            }
            data = rows
        case "drive":
            let page = params["page"] as? Int
            if page == 2, !retriedFiles, ProcessInfo.processInfo.arguments.contains("-fixtureRetryFiles") {
                retriedFiles = true
                return ["status":"error","code":"Network"]
            }
            let folder = params["folder"] as? Int
            if let folder, folder != 16 { throw SessionError("Rejected") }
            if page == 1 && folder == nil {
                add(["name":"课程安排.pdf", "id":15, "size":345601, "is_folder":false],
                    "课程安排.pdf", "大小  345601 字节")
                add(["name":"物理实验", "id":16, "is_folder":true], "物理实验", "文件夹",
                    links:[["kind":"drive", "label":"打开文件夹", "params":["folder":16]]])
            } else {
                let title = folder != nil ? "误差分析.pdf" : "教学日历.pdf"
                add(["name":title, "id":17, "size":420001, "is_folder":false], title, "大小  420001 字节")
            }
            if let keyword = params["keyword"] as? String {
                let matches = rows.indices.filter { (rows[$0]["name"] as? String)?.contains(keyword) == true }
                rows = matches.map { rows[$0] }
                cards = matches.map { cards[$0] }
            }
            let total = (folder != nil || params["keyword"] != nil) ? rows.count : 31
            data = ["items":rows, "total":total] as Object
        default: throw SessionError("Rejected")
        }
        return ["status":"ok", "data":data, "cards":cards]
    }

    private func venue(_ kind: String, _ params: Object) throws -> Object {
        let projects = [
            ("羽毛球", "兴庆校区", "综合体育馆二层"), ("乒乓球", "兴庆校区", "综合体育馆一层"),
            ("网球", "创新港", "室外网球场"), ("篮球", "雁塔校区", "体育馆"),
            ("游泳", "兴庆校区", "游泳馆"), ("排球", "创新港", "综合场馆"),
            ("健身", "兴庆校区", "体育中心"), ("足球", "雁塔校区", "东操场"),
            ("羽毛球", "创新港", "西区体育馆"), ("网球", "兴庆校区", "东区网球场"),
        ]
        if kind == "venueProjects" {
            guard let page = params["page"] as? Int, (1...2).contains(page), params.count == 1 else {
                throw SessionError("Rejected")
            }
            let rows: [Object] = projects.enumerated().compactMap { index, value in
                guard index / 8 + 1 == page else { return nil }
                return ["id": 91001 + index, "name": value.0, "area": value.1, "address": value.1 + " · " + value.2]
            }
            return ["status": "ok", "data": rows, "cards": []]
        }
        if kind == "venueAvailability" {
            guard let id = params["project"] as? Int, projects.indices.contains(id - 91001),
                  let date = params["date"] as? String, params.count == 2 else { throw SessionError("Rejected") }
            let title = projects[id - 91001].0 + "馆 1 号区"
            let fields: Object = ["project": id, "date": date, "stock": id * 100 + 1]
            let link: Object = ["kind": "bookVenue", "label": "核对预约", "params": fields]
            let card: Object = ["title": title, "text": "时段  16:00–17:00\n余量  2", "links": [link]]
            var data: Object = ["available": [fields], "locked": []]
            if date == Day.iso(today+1) { data["locked"] = NSNull() }
            return ["status": "ok", "data": data, "cards": [card]]
        }
        // No operation in the fixture may complete an actual booking.
        switch params["action"] as? String {
        case "prepare":
            guard params["operation"] as? String == "bookVenue", let fields = params["fields"] as? Object,
                  fields.count == 3, fields["stock"] as? Int == 9100901,
                  fields["project"] as? Int == 91009, fields["date"] as? String == Day.iso(today)
            else { throw SessionError("Rejected") }
            venueToken = 73
        case "confirm":
            guard params["token"] as? Int == 73, venueToken == 73, params["confirmed"] as? Bool == true
            else { throw SessionError("Rejected") }
            venueToken = 74
        case "discard":
            guard params["token"] as? Int == venueToken else { throw SessionError("Rejected") }
            venueToken = 0
            return ["status":"ok", "data":[:], "cards":[]]
        default: throw SessionError("Rejected")
        }
        let card: Object = ["title":"西区体育馆", "text":"16:00–17:00", "links":[]]
        var data: Object = ["title":"预约场馆", "token":venueToken, "preview":card]
        if venueToken == 74 {
            data["captcha"] = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/aZkAAAAASUVORK5CYII="
        }
        return ["status":"ok", "data":data, "cards":[card]]
    }

    // The remaining directory entries are also browsable with no school login.
    // Only reads land here. The campusAction handler never commits an application.
    private func sampleList(_ kind: String, _ params: Object) -> Object? {
        var rows: [Object] = []
        var cards: [Object] = []
        func link(_ kind: String, _ label: String, _ params: Object) -> Object {
            ["kind": kind, "label": label, "params": params]
        }
        func add(_ title: String, _ text: String, _ links: [Object] = [], fields: Object = [:]) {
            rows.append(fields)
            cards.append(["title":title, "text":text, "links":links])
        }
        switch kind {
        case "runningTerms":
            for (term, name) in [("T1", "2026–2027 学年秋季"), ("T2", "2025–2026 学年春季")] {
                add(name, "", [link("runningScore", "查看成绩", ["term":term]),
                               link("runningRecords", "跑步记录", ["term":term])])
            }
        case "runningRecords":
            if params["term"] as? String == "T1" { add(Day.iso(today-3), "兴庆校区 · 2.4 公里") }
        case "runningScore": add("校园跑", "本学期成绩尚未公布")
        case "sportsGrades":
            add("羽毛球", "2026–2027 学年秋季", [link("sportsWork", "体育作业", ["course":"PE1"])])
            add("游泳", "2025–2026 学年春季", [link("sportsWork", "体育作业", ["course":"PE2"])])
        case "sportsWork":
            if params["course"] as? String == "PE1" { add("步法练习", "课后练习 · 记录完成情况") }
        case "sportsEvents", "myEvents":
            let id = ["match":"EV1"]
            let action = kind == "sportsEvents" ? link("registerEvent", "报名", id) : link("withdrawEvent", "撤销报名", id)
            add("校园接力赛", "兴庆校区 · " + Day.iso(today+8), [link("event", "赛事详情", id), action])
        case "event": add("校园接力赛", "兴庆校区 · " + Day.iso(today+8))
        case "fitnessYears":
            add("2026 年", "", [link("fitnessReport", "成绩报告", ["year":"2026"]), link("vision", "视力记录", ["year":"2026"])])
        case "fitnessReport": add("体测成绩", "待公布")
        case "fitnessPlans":
            add("兴庆校区田径场", "学生体测", [link("fitnessDates", "查可预约日期", ["plan":"P1", "location":"L1"])])
        case "fitnessDates":
            let day = Day.iso(today+3)
            add(day, "", [link("fitnessSlots", "查看场次", ["plan":"P1", "location":"L1", "date":day])])
        case "fitnessSlots":
            let slot = ["class":"S1", "time":"09:00", "location":"L1"]
            add("上午场", "09:00 · 兴庆校区田径场",
                [link("fitnessBooking", "查预约信息", slot), link("bookFitness", "核对场次", slot)])
        case "messages", "history":
            add("课程安排调整", "教务处 · " + Day.iso(today-1), [link("openMessage", "查看详情", ["message":"M1"])])
        case "tasks": add("核对课程信息", "教务处 · 待处理")
        case "agenda": add("课程讨论", Day.iso(today+1) + " 15:00")
        case "myServices":
            let term = params["keyword"] as? String ?? ""
            for name in ["在读证明", "场地预约"] where term.isEmpty || name.contains(term) { add(name, "办事大厅") }
        case "categories": add("教务服务", "课程与学籍")
        case "leavePreview": add("请假条件示例", "离线演示，请按学校要求核对证明。")
        case "leaveHistory":
            for (key, status) in [("K1", "待审批"), ("K2", "待销假")] {
                if let filter = params["status"] as? String, !filter.isEmpty, filter != status { continue }
                let dismiss = status == "待审批" ? link("withdrawLeave", "核对撤回申请", ["record":key])
                    : link("cancelLeave", "核对销假", ["record":key])
                add("事假 · " + status, Day.iso(today + (key == "K1" ? 1 : -2)) + " 08:00–12:00",
                    [dismiss], fields: ["leaveId":key, "leaveStatus":status])
            }
        case "credits": add("已修学分", "86 学分")
        case "termGrades": add("大学物理", "90 分 · 4 学分")
        case "enrollment", "identity": add("示例学院", "计算机科学与技术 · 2024 级")
        case "storage", "driveUsage": add("已使用", "24 MB")
        case "balance": add("校园卡余额", "¥62.80")
        case "taskCounts", "unread": add(kind == "unread" ? "未读消息" : "待办", "1 条")
        case "coupons", "busBookings", "reservations", "overdue", "evaluations", "leaveWindow",
             "fitnessNotices", "fitnessTips", "exemptionYears", "fitnessBooking", "vision", "sportsStudent",
             "facilities", "venueRestrictions", "venueOrders", "scanPermission": break
        default: return nil
        }
        let data: Object = ["records":rows, "current":1, "pages":1, "total":rows.count]
        return ["status":"ok", "cards":cards, "data":data]
    }

    func reply(_ input: String) async throws -> String {
        guard let request = try JSONSerialization.jsonObject(with: Data(input.utf8)) as? Object else {
            throw SessionError("Parse")
        }
        let kind = request["kind"] as? String
        let params = request["params"] as? Object
        var body: Object = ["status": "ok"]
        switch request["op"] as? String {
        case "login":
            if ProcessInfo.processInfo.arguments.contains("-fixtureVerificationFailure") {
                switch request["policy"] as? String {
                case "direct": return #"{"status":"error","code":"EntryUnavailable"}"#
                case "webvpn": return #"{"status":"challenge","kind":"sms","id":1041}"#
                default: throw SessionError("Rejected")
                }
            }
            if !ProcessInfo.processInfo.arguments.contains("-fixtureCampus") {
                attempts += 1
                if attempts == 1 { return #"{"status":"error","code":"Network"}"# }
                return #"{"status":"challenge","kind":"sms","id":1001}"#
            }
            body["session"] = 234
        case "answer":
            if ProcessInfo.processInfo.arguments.contains("-fixtureVerificationFailure") {
                guard request["id"] as? Int == 1041 else { throw SessionError("Rejected") }
                return #"{"status":"error","code":"Http","detail":"短信验证","httpStatus":500}"#
            }
            body["session"] = 234
        case "cancel", "logout": break
        case "communityFeed":
            guard request["session"] as? Int == 234 else { throw SessionError("Rejected") }
            if request["site"] as? String == "openlife" {
                body["items"] = [["id":"1", "title":"梧桐道上的四季", "kind":"个人自述", "author":"小南"]]
            } else {
                guard request["site"] as? String == "chat" else { throw SessionError("Rejected") }
                let exercisingFailure = ProcessInfo.processInfo.arguments.contains("-fixtureFeedFailure")
                if exercisingFailure { chatReads += 1 }
                if chatReads == 3 {
                    return #"{"status":"error","code":"Unavailable","feedStage":"access"}"#
                }
                let preview = chatReads >= 4 ? "周六晨跑集合" : "晚课在哪间教室"
                let second: Object = chatReads == 2
                    ? ["id":"netlab", "title":"计网与 Rust", "available":false, "text":"不应显示的旧摘要"]
                    : ["id":"netlab", "title":"计网与 Rust", "author":"小林", "text":"实验课资料整理好了"]
                let rows: [Object] = [
                    ["id":"lobby", "title":"综合大厅", "author":"小满", "text":preview],
                    second,
                    ["id":"life", "title":"交大生活", "author":"小北", "text":"周末一起打球吗"]
                ]
                body["items"] = rows
            }
        case "week":
            let monday = Day.monday(today)
            let base = (request["monday"] as? String).flatMap {
                CampusPage.formatter("yyyy-MM-dd").date(from: $0).map { Day.index($0) }
            } ?? monday
            if ProcessInfo.processInfo.arguments.contains("-fixtureWeekFailure") {
                if base > monday + 7 || (base == monday && request["force"] as? Bool == true) {
                    return #"{"status":"error","code":"Network"}"#
                }
                if base == monday + 7 { try await Task.sleep(for: .seconds(2)) }
            }
            let titles = ["大学物理", "高等数学", "线性代数", "数据结构", "程序设计", "英语听说", "体育"]
            let rooms = ["东二 301", "西二 102", "主楼 205", "主楼 302", "中二 105", "东一 201", "操场"]
            let courses: [Object] = (0..<7).map { i in
                let start = 1 + (i % 4) * 2
                return ["title": titles[i], "date": Day.iso(base+i), "room": rooms[i], "start": start, "end": start+1]
            }
            body["courses"] = base > monday ? [] : courses
            body["fetchedAt"] = now
            body["terms"] = [[Day.iso(monday - 105), Day.iso(monday + 35)]]
        case "campus":
            switch kind {
            case "catalog":
                // The operation catalog is built locally and doesn't require a school session.
                return try await mobileRequest(json: #"{"op":"campus","kind":"catalog"}"#)
            case "runningRules":
                guard params?.isEmpty == true else { throw SessionError("Rejected") }
                let row: Object = ["title": "校园跑规则示例", "text": "离线演示，请在学校平台核实申请范围。", "links": []]
                body["cards"] = [row]
                body["data"] = [row]
            case "campusAction" where params?["operation"] as? String == "runningExemption":
                guard params?["action"] as? String == "prepare", (params?["fields"] as? Object)?.isEmpty == true
                else { throw SessionError("Rejected") }
                let info = "本次免跑申请不指定学期，适用范围以学校公布的规则为准。"
                body["data"] = ["title":"申请校园跑免跑", "token":81, "preview":["info":info]] as Object
                body["cards"] = [["title":"", "text":"说明  " + info, "links":[]] as Object]
            case "campusAction" where params?["token"] as? Int == 81:
                guard params?["action"] as? String == "discard" else { throw SessionError("Rejected") }
                body["data"] = Object()
                body["cards"] = [Object]()
            case "venueProjects", "venueAvailability", "campusAction":
                guard let kind, let params else { throw SessionError("Rejected") }
                body = try venue(kind, params)
            case "attendance", "punches", "busLines", "drive", "teachers", "departments", "textbooks":
                guard let kind, let params else { throw SessionError("Rejected") }
                body = try directory(kind, params)
            case "courses":
                guard params?.isEmpty == true else { throw SessionError("Rejected") }
                body["data"] = [
                    ["id":11, "name":"大学物理", "course_code":"PHYS1102", "start_date":Day.iso(today-98), "end_date":Day.iso(today+21)],
                    ["id":12, "name":"数据结构", "course_code":"COMP2101", "start_date":Day.iso(today-98), "end_date":Day.iso(today+21)],
                    ["id":13, "name":"工程制图", "course_code":"MECH1201", "start_date":Day.iso(today-245), "end_date":Day.iso(today-119)],
                    ["id":14, "name":"大学英语", "course_code":"ENGL1401", "start_date":Day.iso(today+56), "end_date":Day.iso(today+182)],
                    ["id":15, "name":"线性代数", "course_code":"MATH1502"],
                ] as [Object]
            case "activities", "courseWork":
                guard let id = params?["id"] as? Int, params?.count == 1, (11...15).contains(id)
                else { throw SessionError("Rejected") }
                var records: [Object] = []
                if id == 11 {
                    records = [
                        ["id":101, "title":"第三次实验报告", "type":"homework", "is_closed":false,
                         "end_time":Day.iso(today+1)+"T20:00:00+08:00"],
                        ["id":102, "title":"实验误差与数据处理", "type":"lesson", "end_time":Day.iso(today-3)],
                        ["id":103, "title":"第二次实验报告", "type":"homework", "is_closed":true,
                         "end_time":Day.iso(today-5)+"T20:00:00+08:00"],
                    ]
                }
                body["data"] = kind == "activities" ? records : records.filter { $0["id"] as? Int == 101 }
            case "activity", "submissions":
                guard let id = params?["id"] as? Int, params?.count == 1, (101...103).contains(id)
                else { throw SessionError("Rejected") }
                var cards = [Object]()
                if kind == "activity" {
                    cards = [["title": ["第三次实验报告", "实验误差与数据处理", "第二次实验报告"][id - 101],
                              "text":"记录测量值、计算平均值，说明实验误差来源。", "links":[]]]
                } else if id == 103 {
                    cards = [["title":"实验报告", "text":"提交时间  " + Day.iso(today-5) + " 17:20", "links":[]]]
                }
                body["data"] = [] as [Object]
                body["cards"] = cards
            case "term", "termExams":
                let current = "2026-2027-1"
                if kind == "term" {
                    guard params?.isEmpty == true else { throw SessionError("Rejected") }
                    body["data"] = current
                    body["cards"] = [["title":current, "text":"本学期", "links":[]] as Object]
                } else {
                    guard let term = params?["term"] as? String, params?.count == 1, term == current
                    else { throw SessionError("Rejected") }
                    body["data"] = [["course":"大学物理", "date": Day.iso(today+5)]]
                    body["cards"] = [["title":"大学物理", "text":Day.iso(today+5)+" 14:30–16:30\n东二 301 · 座位 06", "links":[]] as Object]
                }
            case "exams":
                let start = Day.milliseconds(Day.date(today + 2)) + 32_400_000
                let rows: [Object] = [
                    ["course":"工程制图", "date":Day.iso(today-2), "time":"14:00–16:00"],
                    ["course":"大学物理", "date":Day.iso(today+5), "time":"14:30–16:30", "location":"东二 301", "seat":"06"],
                    ["course":"程序设计", "date":"待定", "location":"待通知"],
                    ["course":"高等数学", "date":Day.iso(today+2), "time":"09:00–11:00", "location":"西二 102", "seat":"18",
                     "startAtMs":start, "endAtMs":start + 7_200_000],
                ]
                body["items"] = rows
            case "homework":
                let rows: [Object] = [
                    ["title":"链表实验报告", "course":"数据结构", "endAtMs":now+350_000_000, "dueSoonAtMs":now+177_200_000],
                    ["title":"练习一", "course":"大学物理", "endAtMs":now+146_000_000, "dueSoonAtMs":now-26_800_000],
                    ["title":"练习一", "course":"高等数学", "endAtMs":now+34_020_000, "dueSoonAtMs":now-138_780_000],
                    ["title":"课堂作业", "course":"英语听说"],
                    ["title":"思考题", "course":"大学物理", "endAtMs":now-300_000],
                ]
                body["items"] = rows
            case "wallet", "transactions":
                let rows: [Object] = [
                    ["merchant":"梧桐苑","kind":"二维码支付","cents":-1460,"time":Day.iso(today)+" 12:18"],
                    ["merchant":"消费退款","kind":"退款","income":true,"cents":400,"time":Day.iso(today)+" 10:05"],
                    ["merchant":"校园卡充值","kind":"充值","income":true,"cents":2000,"time":Day.iso(today)+" 08:42"],
                    ["merchant":"其他交易","kind":"其他","income":false,"cents":10,"time":Day.iso(today)+" 07:59"],
                    ["merchant":"康桥苑","kind":"二维码支付","cents":-1200,"time":Day.iso(today-1)+" 10:00"],
                    ["merchant":"浴室消费","kind":"消费","cents":-110,"time":Day.iso(today-1)+" 19:00"],
                ]
                if kind == "transactions" {
                    guard let from = params?["from"] as? String, let to = params?["to"] as? String,
                        from <= to, params?.count == 2 else { throw SessionError("Rejected") }
                    let items = rows.filter { entry in
                        let day = String((entry["time"] as? String ?? "").prefix(10))
                        return from <= day && day <= to
                    }
                    body["data"] = items
                    body["cards"] = items.map { row in
                        ["title":row["merchant"] as? String ?? "", "text":row["kind"] as? String ?? "", "links":[]] as Object
                    }
                    break
                }
                walletReads += 1
                var data: Object = ["balance":6280, "today":1460, "spent":2770, "asOfMs":now, "transactions":rows]
                if walletReads == 2 { data.removeValue(forKey: "today") }
                body["data"] = data
            case "libraryBooking":
                guard let action = params?["action"] as? String, ["current", "snapshot"].contains(action) else {
                    throw SessionError("Rejected")
                }
                body["data"] = action == "current" ? [:] as Object : ["free": []] as Object
            case "selection":
                let term = "2026-2027-2", code = "DEMO401"
                let stamp = "2026-12-28T12:05:00+08:00"
                let rows: [Object] = (1...2).map { i in
                    ["id": "\(code)-\(i)", "code": code, "name": "计算机网络", "credit": 3, "hours": 48,
                     "dept": "计算机学院", "category": "专业核心课程", "nature": "必修", "no": "0\(i)",
                     "teacher": i == 1 ? "示例甲" : "示例乙", "cap": 80, "campus": "兴庆校区",
                     "times": [[i, 3, 4, "1-16周", "示例楼 101"] as [Any]]] as Object
                }
                switch params?["action"] as? String {
                case "terms":
                    body["data"] = ["terms": [["term": term, "name": "2026-2027学年 第二学期"]], "at": stamp] as Object
                case "window": body["data"] = ["term": term, "active": true] as Object
                case "progress":
                    let course: Object = ["code": code, "name": "计算机网络", "state": "pending", "credit": 3,
                                          "suggest": term, "nature": "必修"]
                    let group: Object = ["title": "专业核心课程", "category": "专业核心课程", "required": 12,
                                         "earned": 9, "taking": 0, "met": false, "courses": [course]]
                    body["data"] = ["groups": [group], "at": stamp] as Object
                case "recommended": body["data"] = ["ids": ["\(code)-1"]]
                case "timetable", "elective":
                    body["data"] = ["items": rows, "total": rows.count, "page": 1, "term": term, "at": stamp] as Object
                case "count":
                    try await Task.sleep(for: .seconds(3))
                    body["data"] = ["id": params?["id"] as? String ?? "", "values": [37, 0, 80, stamp] as [Any]] as Object
                case "detail":
                    body["data"] = ["record": [code, "计算机网络", "计算机学院", 3, 48, "Computer Networks",
                                               "汉语", "考试", "", NSNull(), "1", 1, "讲授"] as [Any],
                                    "body": ["一门示例课程"]] as Object
                default: throw SessionError("Rejected")
                }
            case "roomOptions":
                body["data"] = [
                    "campuses":[["id":"x", "name":"兴庆"], ["id":"i", "name":"创新港"], ["id":"y", "name":"雁塔"]],
                    "buildings":buildings]
            case "rooms":
                guard let index = buildings.firstIndex(where: { $0["id"] == params?["building"] as? String }),
                      buildings[index]["campus"] == params?["campus"] as? String,
                      let place = buildings[index]["name"] else { throw SessionError("Rejected") }
                let numbers = [101,203,305,302,205,301,104,304,202,201,106,307].prefix(10-index%7)
                let items: [Object] = numbers.map { n in
                    ["building":place, "category":"多媒体教室", "capacity":96, "name":"\(place) \(n)"]
                }
                body["data"] = items
            case "notices": body["data"] = []
            default:
                if let kind, let params, let page = sampleList(kind, params) { body = page }
                else { body["items"] = [] }
            }
        default: return #"{"status":"error","code":"Rejected"}"#
        }
        return String(decoding: try JSONSerialization.data(withJSONObject: body), as: UTF8.self)
    }
}
#endif
