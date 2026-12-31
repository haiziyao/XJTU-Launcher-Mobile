import SwiftUI
import UniformTypeIdentifiers

struct OperationLabel: View {
    @Environment(\.launcherLook) private var look
    let item: CampusOperation
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: item.symbol).font(.title3).foregroundStyle(look.accent).frame(width: 36, height: 36)
                .background(look.accent.opacity(0.09), in: RoundedRectangle(cornerRadius: 14))
            VStack(alignment: .leading, spacing: 4) {
                Text(item.title).font(.headline)
                if !item.hint.isEmpty { Text(item.hint).font(.footnote).foregroundStyle(muted) }
            }
            Spacer()
            Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
        }.padding(15).foregroundStyle(ink).contentShape(Rectangle())
    }
}

private struct CampusAttachment: FileDocument {
    static var readableContentTypes: [UTType] { [.data] }
    let bytes: Data
    init(_ bytes: Data) { self.bytes = bytes }
    init(configuration: ReadConfiguration) throws { bytes = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: bytes)
    }
}

struct OperationDetail: View {
    @Environment(\.launcherLook) private var look
    @State private var download: CampusAttachment?
    @State private var exporting = false
    private let suggestedName: String
    private let originalID: String?
    @EnvironmentObject private var session: SchoolSession
    @AppStorage("season") private var season = -2
    let item: CampusOperation
    let menu: [CampusOperation]
    @State private var values: [String: String]
    @State private var cards: [[String: Any]]?
    @State private var problem: String?
    @State private var token: UInt64?
    @State private var busy = false
    @State private var finished = false
    @State private var started = false
    @State private var choosing = false
    @State private var file: [String: String]?
    @State private var caption = ""
    @State private var captcha: UIImage?
    @State private var answer = ""
    @State private var secondStep = false
    @State private var searching = false
    @FocusState private var keywordFocused: Bool
    @State private var queryText = ""
    @State private var proofExpanded = false
    @State private var morePages = false
    @State private var page = 1
    @State private var pageNotice: String?
    @State private var failedPage: Int?
    @State private var batch: ServiceBatch?
    @State private var ledgerRows: [CampusRecord]?
    @State private var direction: String?
    @State private var partialSlots: String?
    @State private var statusOptions: [String] = []
    @State private var expanded = Set<Int>()
    @State private var showingReferences = Set<Int>()
    private let prompt: String?
    private let context: String?
    private let proof: String?
    private let leaveType: String

    init(item: CampusOperation, menu: [CampusOperation], initial: [String: Any]) {
        self.item = item
        self.menu = menu
        var values = [String: String]()
        for f in item.fields {
            values[f.key] = (initial[f.key] as? String) ?? (initial[f.key] as? NSNumber)?.stringValue ?? f.initial
        }
        context = initial["_context"] as? String
        prompt = initial["_prompt"] as? String
        leaveType = initial["_leaveType"] as? String == "sick" ? "sick" : "personal"
        switch item.kind {
        case "orderDetails":
            proof = "使用学校体育平台的订单凭证。场馆预约单不能用于体育订单。"
        case "sportsOrder" where ["order", "detail"].contains(where: { values[$0]?.isEmpty != false }):
            proof = "先核对体育平台的订单明细。若学校未返回明细编号，请从同一笔学校凭证核对。"
        case "fitnessExemption":
            proof = "先在学校体育平台确认免测年度、项目及证明材料引用。"
        case "cancelFitness" where item.missingRecord(initial):
            proof = "请从学校体测预约凭证核对场次、时间和地点。可预约不代表已经预约。"
        default: proof = nil
        }
        let now = CampusDay.index(Date())
        for key in ["from", "to", "date"] where values[key] != nil && initial[key] == nil {
            values[key] = CampusDay.iso(key == "from" ? now - 6 : now)
        }
        _queryText = State(initialValue: values["keyword"] ?? "")
        _searching = State(initialValue: item.kind == "teachers" && values["keyword"]?.isEmpty == true)
        _page = State(initialValue: Int(values["page"] ?? "") ?? 1)
        if item.kind == "applyLeave" {
            let format = CampusPage.formatter("yyyy-MM-dd HH:mm")
            let now = Date()
            values["start"] = format.string(from: now)
            values["end"] = format.string(from: now.addingTimeInterval(3600))
        }
        originalID = values["id"]
        suggestedName = (initial["filename"] as? String ?? "").components(
            separatedBy: CharacterSet(charactersIn: "/\\:").union(.controlCharacters)
        ).joined()
        _values = State(initialValue: values)
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Spacing.page) {
                if let title = context ?? prompt, !title.isEmpty {
                    Text(title).font(.headline).foregroundStyle(look.heading)
                }
                if token == nil && !finished {
                    if let proof, !proofExpanded {
                        proofPanel(proof)
                    } else {
                        controls
                    }
                }
                if busy { ProgressView().frame(maxWidth: .infinity) }
                if let problem {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(problem)
                        if !item.writes && canRead {
                            Button("重试") { Task { await run() } }.disabled(busy)
                        }
                    }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
                }
                if token != nil { Text("请确认 · " + caption).font(.headline) }
                if download != nil {
                    Button("保存到文件") { exporting = true }.foregroundStyle(.white).buttonStyle(.borderedProminent)
                }
                if let cards {
                    if let partialSlots {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(partialSlots)
                            Button("重新读取时段") { Task { await run() } }.disabled(busy).frame(minHeight: 44)
                        }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
                    }
                    if cards.isEmpty && !item.writes && partialSlots == nil {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(emptyMessage)
                            if page == 1 && values["keyword"]?.isEmpty != false {
                                emptyAlternative
                            }
                        }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
                    }
                    if let ledgerRows, !ledgerRows.isEmpty {
                        CampusHistoryLedger(rows: ledgerRows)
                    } else if let batch, batch.rows.count == cards.count {
                        CampusResults(kind: item.kind, batch: batch, menu: menu, direction: $direction) { index in
                            cardText(cards[index], index: index, compact: false)
                        } links: { index in
                            cardLinks(cards[index])
                        }
                    } else {
                        ForEach(cards.indices, id: \.self) { index in
                            VStack(alignment: .leading, spacing: 7) {
                                cardText(cards[index], index: index, compact: true)
                                cardLinks(cards[index])
                            }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
                        }
                    }
                    if !item.writes && (page > 1 || morePages || pageNotice != nil) { pager }
                }
                if token != nil {
                    VStack(spacing: Spacing.related) {
                        Text("预览 60 秒内有效。提交后如未能确认结果，请先查询记录。").font(.footnote).foregroundStyle(muted)
                        if let captcha {
                            Image(uiImage: captcha)
                            TextField("验证码", text: $answer).textFieldStyle(.roundedBorder)
                        }
                        Button("确认" + caption) { Task { await run(confirm: true) } }.foregroundStyle(.white).buttonStyle(
                            .borderedProminent
                        )
                        .disabled(captcha != nil && answer.isEmpty).padding(.top, Spacing.related)
                        Button("放弃此次操作") {
                            if let id = token {
                                Task {
                                    _ = try? await session.campus(
                                        "campusAction", params: ["action": "discard", "token": id],
                                        interactive: false)
                                }
                            }
                            token = nil
                            cards = nil
                            if secondStep {
                                finished = true
                                problem = "已放弃本次确认，请先核对上一步结果。"
                            }
                        }
                    }.padding().frame(maxWidth: .infinity).glass()
                }
            }.padding(16)
        }
        .id(page)
        .foregroundStyle(ink).tint(look.accent)
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .navigationTitle(item.kind == "departments" ? "校园通讯录" : item.title).navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            if !item.writes && canRead {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        Task { await run() }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }.disabled(busy).accessibilityLabel("刷新")
                }
            }
        }
        .fileExporter(
            isPresented: $exporting, document: download, contentType: .data,
            defaultFilename: originalID == values["id"] && !suggestedName.isEmpty ? suggestedName : "课程附件"
        ) { result in
            if case .failure = result { problem = Fault.export.report() }
        }
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.data]) { result in
            guard case .success(let url) = result else { return }
            busy = true
            file = nil
            problem = nil
            Task {
                file = await Task.detached {
                    guard url.startAccessingSecurityScopedResource() else { return nil as [String: String]? }
                    defer { url.stopAccessingSecurityScopedResource() }
                    let limit = 6 * 1024 * 1024
                    guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
                    defer { try? handle.close() }
                    guard let bytes = try? handle.read(upToCount: limit + 1), !bytes.isEmpty, bytes.count <= limit
                    else { return nil }
                    return [
                        "name": url.lastPathComponent,
                        "mime": UTType(filenameExtension: url.pathExtension)?.preferredMIMEType
                            ?? "application/octet-stream", "bytes": bytes.base64EncodedString(),
                    ]
                }.value
                if file == nil { problem = "文件无法读取，请选择不超过 6 MB 的非空文件" }
                busy = false
            }
        }
        .task {
            guard !started else { return }
            started = true
            if canRead {
                await run()
            }
        }
    }

    private var canRead: Bool {
        !item.writes && (proof == nil || proofExpanded) && item.fields.allSatisfy {
            $0.optional || values[$0.key]?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
        }
    }

    private var emptyMessage: String {
        if values["keyword"]?.isEmpty == false { return "没有匹配的记录，试试其他关键词" }
        if page > 1 { return "本页没有记录，请返回上一页。" }
        switch item.kind {
        case "departments": return "暂无院系与部门电话，可以按姓名找老师。"
        case "messages": return "收件箱暂无消息"
        case "unread": return "学校未返回未读消息数"
        case "taskCounts": return "学校未返回待办统计"
        case "submissions": return "暂未查到提交记录"
        case "activity": return "这项活动暂无详情"
        case "balance": return "暂未读取到校园卡余额"
        case "coupons": return "暂未查到加餐券"
        case "busBookings": return "暂无待乘车预约"
        case "reservations": return "暂未查到办事预约"
        case "leaveWindow": return "学校暂未提供请假开放时间"
        case "leaveHistory": return "暂未查到请假记录"
        case "overdue": return "暂未查到逾期提醒设置"
        case "sportsStudent": return "暂未查到体育课信息"
        case "sportsWork": return "这门体育课暂无作业"
        case "sportsGrades": return "暂未查到体育课成绩"
        case "myEvents": return "暂未查到赛事报名记录"
        case "fitnessPlans": return "暂未查到可选的体测计划"
        case "fitnessYears": return "暂未查到可选的体测年度"
        case "exemptionYears": return "暂未查到可选的免测年度"
        case "fitnessTips": return "学校暂未提供体测预约须知"
        case "fitnessBooking": return "暂未查到这个场次的体测预约"
        case "runningTerms": return "暂未查到可选的校园跑学期"
        case "runningRecords": return "这个学期暂未查到跑步记录"
        case "runningScore": return "这个学期暂未查到校园跑成绩"
        case "scanPermission": return "暂未获取扫码权限信息"
        case "venueRestrictions": return "学校暂未提供场馆限制信息"
        case "venueOrders": return "暂未查到场馆订单"
        case "evaluations": return "这个学期暂无评教任务"
        case "termGrades": return "这个学期暂未查到成绩"
        case "termExams": return "这个学期暂未查到考试安排"
        case "venueAvailability": return "这一天没有场地记录，可换个日期查看。"
        case "attendance", "punches", "busLines", "transactions": return "所选日期没有记录，可换个日期查看。"
        default: return "暂未查到" + item.title
        }
    }

    @ViewBuilder private var emptyAlternative: some View {
        switch item.kind {
        case "busBookings": related("busLines", "查看校车班次")
        case "coupons": related("balance", "查看校园卡余额")
        case "reservations": related("myServices", "浏览办事服务")
        case "leaveWindow", "leaveHistory": related("leavePreview", "查看请假条件")
        case "venueOrders", "facilities", "venueRestrictions": related("venueProjects", "浏览场馆项目")
        case "sportsStudent": related("sportsGrades", "查看体育课成绩与作业")
        case "myEvents": related("sportsEvents", "查看体育赛事")
        case "runningTerms": related("runningRules", "查看校园跑规则")
        case "fitnessNotices", "fitnessTips": related("fitnessPlans", "查看体测计划")
        default: EmptyView()
        }
    }

    private func proofPanel(_ note: String) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("核对学校凭证").font(.headline)
            Text(note).font(.subheadline).foregroundStyle(muted)
            if item.kind == "cancelFitness" { related("fitnessPlans", "按地点和日期查场次") }
            if item.kind == "sportsOrder" { related("orderDetails", "查看体育订单详情") }
            if item.kind == "fitnessExemption" { related("exemptionYears", "查看免测年度") }
            Button("我有学校凭证，继续核对") { proofExpanded = true }.frame(minHeight: 44)
        }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
    }

    private var editable: [CampusOperation.Field] {
        item.fields.filter { field in
            if proof != nil { return true }
            if item.source != nil || item.kind == "sportsOrder" { return ["comment", "file"].contains(field.key) }
            return item.writes && field.key != "evidence"
        }
    }

    @ViewBuilder private func related(_ kind: String, _ title: String, _ params: [String: Any] = [:]) -> some View {
        if let next = menu.first(where: { $0.kind == kind }) {
            NavigationLink { OperationView(item: next, menu: menu, initial: params) } label: {
                HStack {
                    Text(title).multilineTextAlignment(.leading)
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption)
                }.frame(minHeight: 44).contentShape(Rectangle())
            }
        }
    }

    private func resetQuery() {
        page = 1
        if values["page"] != nil { values["page"] = "1" }
        cards = nil
        pageNotice = nil
        problem = nil
        morePages = false
        Task { await run() }
    }

    @ViewBuilder private var controls: some View {
        if !item.writes && item.kind != "fitnessSlots" && (values["from"] != nil || values["date"] != nil) {
            OperationDates(kind: item.kind, values: $values, submit: resetQuery)
                .padding(12).glass().disabled(busy)
        }
        if item.kind == "punches" {
            Text("打卡记录仅供核对，出勤结果以课程考勤为准。").font(.footnote).foregroundStyle(look.caption)
        }
        if item.kind == "departments", let next = menu.first(where: { $0.kind == "teachers" && !$0.writes }) {
            NavigationLink {
                OperationDetail(item: next, menu: menu, initial: [:])
            } label: {
                HStack {
                    Label("按姓名找老师", systemImage: "person.crop.circle")
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption)
                }.padding(.horizontal).frame(minHeight: 52).contentShape(Rectangle()).glass()
            }
            Text("院系与部门电话").font(.headline).foregroundStyle(look.heading).padding(.horizontal, 4)
        }
        if let keyword = item.fields.first(where: { $0.key == "keyword" }) { keywordFilter(keyword) }
        if item.kind == "leaveHistory" && !statusOptions.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack {
                    ForEach([""] + statusOptions, id: \.self) { state in
                        Button(state.isEmpty ? "全部" : state) {
                            values["status"] = state
                            resetQuery()
                        }.buttonStyle(.bordered)
                        .tint(state == values["status"] ? look.accent : muted)
                    }
                }
            }.disabled(busy)
        }
        if item.kind == "leavePreview" {
            VStack(alignment: .leading, spacing: 8) {
                Picker("请假类型", selection: Binding(get: { values["type"] ?? "personal" }, set: {
                    values["type"] = $0
                    resetQuery()
                })) {
                    Text("事假").tag("personal")
                    Text("病假").tag("sick")
                }.pickerStyle(.segmented)
                related("uploadLeave", "上传证明后填写", ["_leaveType": values["type"] ?? "personal"])
                related("applyLeave", "填写请假申请", ["type": values["type"] ?? "personal"])
            }.padding().glass().disabled(busy)
        }
        if item.writes || !editable.isEmpty { form }
    }

    private func search(_ field: CampusOperation.Field, using selected: String? = nil) {
        let term = (selected ?? queryText).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !busy, field.optional || !term.isEmpty else { return }
        keywordFocused = false
        searching = false
        queryText = term
        values["keyword"] = term
        resetQuery()
    }

    private func editKeyword() {
        queryText = values["keyword"] ?? ""
        searching = true
        keywordFocused = true
    }

    // Only names already present in school weeks are candidates. Local edits,
    // rooms, course numbers and student data never become catalog queries.
    private var subjects: [String] {
        var seen = Set<String>()
        return session.lessons.keys.sorted(by: >).flatMap { session.lessons[$0] ?? [] }
            .map { $0.title.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && $0.count <= 128 && seen.insert($0).inserted }
    }

    private func clearBooks() {
        cards = nil
        batch = nil
        problem = nil
        failedPage = nil
        values["keyword"] = ""
        values["page"] = "1"
        queryText = ""
        searching = false
        page = 1
    }

    @ViewBuilder private func keywordFilter(_ field: CampusOperation.Field) -> some View {
        let books = item.kind == "textbooks"
        let used = values["keyword"] ?? ""
        if books && used.isEmpty && !searching {
            let names = subjects
            VStack(alignment: .leading, spacing: 0) {
                Button { editKeyword() } label: {
                    Label("按书名检索", systemImage: "magnifyingglass").frame(minHeight: 48)
                }
                Divider()
                related("drive", "查看思源网盘里的课程文件")
            }.padding(.horizontal).padding(.vertical, 6).frame(maxWidth: .infinity, alignment: .leading).glass()
            if !names.isEmpty {
                VStack(alignment: .leading, spacing: 5) {
                    Text("按课表找教材").font(.headline).foregroundStyle(look.heading)
                    Text("点课程名查找同名书籍。指定教材请向任课老师核实。")
                        .font(.footnote).foregroundStyle(look.caption)
                }.padding(.horizontal, 4)
                VStack(spacing: 0) {
                    ForEach(names, id: \.self) { name in
                        Button { search(field, using: name) } label: {
                            HStack {
                                Text(name).foregroundStyle(ink).multilineTextAlignment(.leading)
                                Spacer()
                                Image(systemName: "magnifyingglass").font(.subheadline)
                            }.padding(.vertical, 6).frame(minHeight: 52).contentShape(Rectangle())
                        }.accessibilityLabel("用课名找书 · " + name)
                        if name != names.last { Divider() }
                    }
                }.padding(.horizontal).glass().disabled(busy)
            } else {
                Text("课表同步后可从课程名找书。现在可按书名检索或浏览课程文件。")
                    .font(.subheadline).foregroundStyle(look.caption)
            }
        } else {
            VStack(alignment: .leading, spacing: 4) {
                if !searching {
                    HStack {
                        Text(!used.isEmpty ? used : (item.kind == "drive" ? (context ?? "全部文件") : "全部服务"))
                            .font(.headline)
                        Spacer()
                        Button { editKeyword() } label: {
                            Image(systemName: "magnifyingglass").frame(width: 44, height: 44)
                        }.accessibilityLabel(field.optional ? "按名称筛选" : "重新搜索")
                    }
                    if books {
                        Button("换一本书或课程") { clearBooks() }.frame(minHeight: 44)
                    } else if field.optional && !used.isEmpty {
                        Button("清除筛选") { search(field, using: "") }.frame(minHeight: 44)
                    }
                } else {
                    if !field.optional {
                        Text(books ? "按书名找教材" : "按姓名找老师").font(.headline)
                    }
                    HStack {
                        TextField(field.label, text: $queryText).submitLabel(.search).textFieldStyle(.roundedBorder)
                            .focused($keywordFocused).onSubmit { search(field) }
                        Button("搜索") { search(field) }.frame(minWidth: 44, minHeight: 44)
                            .disabled(!field.optional && queryText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        if field.optional || !used.isEmpty || books {
                            Button("取消") {
                                queryText = used
                                keywordFocused = false
                                searching = false
                            }.frame(minWidth: 44, minHeight: 44)
                        }
                    }
                    if !used.isEmpty {
                        Text("当前结果  " + used).font(.footnote).foregroundStyle(muted)
                    } else if !field.optional {
                        Text(books ? "输入部分书名即可。可在结果里按出版社筛选。" : "同名老师可按院系和职称区分。")
                            .foregroundStyle(muted).font(.footnote)
                    }
                }
            }.padding(.horizontal).padding(.vertical, 10).glass().disabled(busy)
        }
    }

    private var pager: some View {
        VStack(spacing: 4) {
            HStack {
                Button("上一页") { Task { await run(requestedPage: page - 1) } }.disabled(page <= 1)
                Spacer()
                Text("第 \(page) 页").font(.subheadline).foregroundStyle(muted)
                Spacer()
                Button("下一页") { Task { await run(requestedPage: page + 1) } }.disabled(!morePages)
            }.frame(minHeight: 44)
            if let pageNotice { Text(pageNotice).font(.footnote).foregroundStyle(muted) }
            if let failedPage {
                Button("重试第 \(failedPage) 页") {
                    Task { await run(requestedPage: failedPage) }
                }.frame(minHeight: 44)
            }
        }.padding(.horizontal).padding(.bottom, 6).glass().disabled(busy)
    }

    private func dateBinding(_ key: String) -> Binding<Date> {
        let format = CampusPage.formatter("yyyy-MM-dd HH:mm")
        return Binding(get: { format.date(from: values[key] ?? "") ?? Date() }, set: {
            values[key] = format.string(from: $0)
        })
    }

    private var reviewLabel: String {
        switch item.kind {
        case "runningExemption": return "核对免跑申请"
        case "uploadLeave": return "核对证明文件"
        default: return item.writes ? "核对信息" : "查询"
        }
    }

    private var form: some View {
        VStack(alignment: .leading, spacing: Spacing.page) {
            if item.kind == "runningExemption" {
                Text("申请范围").font(.headline)
                Text("免跑申请不指定学期。查看过的成绩和跑步记录不会改变申请范围。").foregroundStyle(muted)
                related("runningRules", "查看校园跑规则")
            }
            if item.kind == "uploadLeave" {
                Text(leaveType == "sick" ? "病假证明" : "请假证明").font(.headline)
                Text("先核对文件名和大小。确认上传后，从回执继续填写申请。").foregroundStyle(muted)
            }
            if item.kind == "applyLeave" {
                if values["evidence"]?.isEmpty != false {
                    related("uploadLeave", "先上传请假证明", ["_leaveType": values["type"] ?? "personal"])
                } else { Text("已附上本次上传的证明").font(.footnote).foregroundStyle(muted) }
            }
            ForEach(editable) { f in
                if f.key == "file" {
                    Button(file?["name"] ?? f.label) { choosing = true }
                    if file != nil { Button("移除文件") { file = nil } }
                } else if f.key == "start" || f.key == "end" {
                    DatePicker(f.key == "start" ? "开始" : "结束", selection: dateBinding(f.key))
                        .environment(\.timeZone, CampusDay.calendar.timeZone).environment(\.calendar, CampusDay.calendar)
                } else if f.key == "type" {
                    Picker(
                        "请假类型",
                        selection: Binding(get: { values[f.key] ?? "personal" }, set: { values[f.key] = $0 })
                    ) {
                        Text("事假").tag("personal")
                        Text("病假").tag("sick")
                    }.pickerStyle(.segmented)
                } else {
                    VStack(alignment: .leading, spacing: Spacing.caption) {
                        Text(f.label + (f.optional ? "（选填）" : "")).font(.footnote).foregroundStyle(muted)
                        TextField(
                            f.label, text: Binding(get: { values[f.key] ?? "" }, set: { values[f.key] = $0 }),
                            axis: .vertical
                        )
                        .keyboardType(f.numeric ? .numberPad : .default)
                        .textFieldStyle(.roundedBorder).autocorrectionDisabled()
                    }
                }
            }
            Button {
                Task { await run() }
            } label: {
                Text(reviewLabel).frame(maxWidth: .infinity).frame(minHeight: 36)
            }.foregroundStyle(.white).buttonStyle(.borderedProminent).buttonBorderShape(.capsule).padding(.top, Spacing.caption)
            .disabled(item.kind == "uploadLeave" && file == nil)
            .disabled(item.kind == "applyLeave" && (values["start"] ?? "") >= (values["end"] ?? ""))
        }.disabled(busy).padding(Spacing.page).glass()
            .onChange(of: values) { _ in
                cards = nil
                download = nil
                problem = nil
            }
    }

    private func linkFields(_ link: [String: Any], _ row: [String: Any]) -> [String: Any] {
        var params = link["params"] as? [String: Any] ?? [:]
        if item.kind == "orderDetails", link["kind"] as? String == "sportsOrder" {
            params["_context"] = [row["title"], row["text"]].compactMap { $0 as? String }
                .filter { !$0.isEmpty }.joined(separator: "\n")
        } else if item.kind == "uploadLeave", link["kind"] as? String == "applyLeave" {
            params["type"] = leaveType
        } else {
            let name = (row["title"] as? String).flatMap { $0.isEmpty ? nil : $0 }
            let fallback = (row["text"] as? String)?.split(separator: "\n").first.map(String.init)
            let caption = [context, name ?? fallback].compactMap { $0 }.joined(separator: " · ")
            if !caption.isEmpty { params["_context"] = caption }
        }
        return params
    }

    @ViewBuilder private func cardText(_ row: [String: Any], index: Int, compact: Bool) -> some View {
        if let name = row["title"] as? String, !name.isEmpty { Text(name).font(compact ? .headline : .subheadline) }
        if let body = row["text"] as? String, !body.isEmpty {
            let long = compact && (cards?.count ?? 0) > 1 && token == nil && body.split(separator: "\n").count > 4
            Text(body).font(.subheadline).foregroundStyle(muted)
                .lineLimit(long && !expanded.contains(index) ? 3 : nil)
            if long {
                Button(expanded.contains(index) ? "收起" : "查看全部") {
                    if !expanded.insert(index).inserted { expanded.remove(index) }
                }.frame(minHeight: 44)
            }
        }
        if let reference = row["reference"] as? String, !reference.isEmpty {
            Button(showingReferences.contains(index) ? "收起编号" : "记录编号") {
                if !showingReferences.insert(index).inserted { showingReferences.remove(index) }
            }.frame(minHeight: 44)
            if showingReferences.contains(index) {
                Text(reference).font(.footnote).foregroundStyle(muted).textSelection(.enabled)
            }
        }
    }

    @ViewBuilder private func cardLinks(_ row: [String: Any]) -> some View {
        let links = row["links"] as? [[String: Any]] ?? []
        ForEach(links.indices, id: \.self) { index in
            let link = links[index]
            if let next = menu.first(where: { $0.kind == link["kind"] as? String }) {
                NavigationLink(link["label"] as? String ?? next.title) {
                    OperationView(item: next, menu: menu, initial: linkFields(link, row))
                }.buttonStyle(.bordered).frame(minHeight: 44)
            }
        }
    }

    @MainActor private func run(confirm: Bool = false, requestedPage: Int? = nil) async {
        guard !busy, !finished, !confirm || token != nil, item.writes || canRead else { return }
        let previousToken = token
        var expiredBeforeWrite = false
        busy = true
        defer {
            busy = false
            finished = confirm && token == nil && !expiredBeforeWrite
        }
        if requestedPage == nil {
            cards = nil
            batch = nil
            ledgerRows = nil
        }
        failedPage = nil
        partialSlots = nil
        pageNotice = nil
        download = nil
        problem = nil
        do {
            var params: [String: Any]
            if confirm {
                guard let id = token else { return }
                token = nil
                params = ["action": "confirm", "confirmed": true, "token": id, "captcha": answer]
            } else {
                var inputs = values
                if let requestedPage { inputs["page"] = String(requestedPage) }
                params = try item.parameters(inputs, file: file)
                if item.writes { params = ["action": "prepare", "operation": item.kind, "fields": params] }
            }
            let reply = try await session.campus(
                item.writes ? "campusAction" : item.kind, params: params, interactive: !confirm)
            guard let rows = reply["cards"] as? [[String: Any]] else { throw SessionError("Parse") }
            if item.kind == "venueAvailability" {
                let data = reply["data"] as? [String: Any]
                let available = data?["available"] is [Any]
                let locked = data?["locked"] is [Any]
                guard available || locked else { throw SessionError("Parse") }
                if !available { partialSlots = "可预约时段未能读取，当前仅显示锁定记录。" }
                if !locked { partialSlots = "锁定记录未能读取，当前仅显示可用时段。" }
            }
            let action = reply["data"] as? [String: Any]
            if item.writes && !confirm && action?["preview"] == nil { throw SessionError("Parse") }
            if item.writes, let data = action, data["preview"] != nil {
                guard !rows.isEmpty, let id = data["token"] as? UInt64, id > 0,
                    let name = data["title"] as? String, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                else { throw SessionError("Parse") }
                caption = name
                answer = ""
                captcha = nil
                if let raw = data["captcha"] as? String {
                    guard let bytes = Data(base64Encoded: raw), let image = UIImage(data: bytes) else {
                        throw SessionError("Parse")
                    }
                    captcha = image
                }
                if confirm {
                    guard let previousToken, item.acceptsNextPreview(
                        old: previousToken, new: id, secondStep: secondStep, hasFile: file != nil, hasCaptcha: captcha != nil
                    ) else { throw SessionError("Parse") }
                    secondStep = true
                }
                token = id
            }
            if item.kind == "attachment" {
                guard let raw = (reply["data"] as? [String: Any])?["download"] as? String,
                    let bytes = Data(base64Encoded: raw)
                else { throw SessionError("Parse") }
                download = CampusAttachment(bytes)
            }
            if values["page"] != nil {
                let records = ServiceBatch.items(reply["data"])
                let count = records?.count ?? rows.count
                if let next = requestedPage, next > page,
                    count == 0 || (cards.map { NSArray(array: $0).isEqual(to: rows) } ?? false) {
                    morePages = false
                    pageNotice = "已到最后一页"
                    return
                }
                if let requestedPage {
                    page = requestedPage
                    values["page"] = String(requestedPage)
                }
                morePages = ServiceBatch.more(kind: item.kind, data: reply["data"], page: page, count: count)
                if item.kind == "leaveHistory" {
                    for row in records ?? [] {
                        if let value = row["leaveStatus"] as? String, !value.isEmpty, !statusOptions.contains(value) {
                            statusOptions.append(value)
                        }
                    }
                }
            }
            expanded.removeAll()
            showingReferences.removeAll()
            if item.kind == "transactions" {
                guard let entries = reply["data"] as? [[String: Any]], entries.count == rows.count else {
                    throw SessionError("Parse")
                }
                ledgerRows = try CampusPage(query: .wallet, response: ["data": ["transactions": entries]]).rows
            }
            batch = ServiceBatch(kind: item.kind, data: reply["data"], cardCount: rows.count)
            cards = rows
        } catch {
            let code = (error as? SessionError)?.code ?? ""
            expiredBeforeWrite = confirm && code == "DraftExpired" && !secondStep
            if confirm && secondStep && code == "DraftExpired" {
                problem = "再次确认已过期，请先核对上一步结果，避免重复办理。"
            } else if confirm && !["DraftExpired", "Business", "IdentityConflict"].contains(code) {
                problem = SessionError("OutcomeUnknown").localizedDescription
            } else {
                if code == "Rejected" {
                    problem = item.kind == "enrollment" ? "暂时无法读取学籍。请核对登录身份后重试。"
                        : "请核对所选记录、日期和填写内容"
                } else if code == "Parse", (error as? SessionError)?.fault == nil {
                    problem = Fault.campusParse.report()
                } else {
                    problem = error.localizedDescription
                }
            }
            if let requestedPage, cards != nil {
                failedPage = requestedPage
                pageNotice = problem
                problem = nil
            }
        }
    }
}
