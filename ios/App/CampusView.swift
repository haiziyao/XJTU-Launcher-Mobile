import SwiftUI

// The catalog includes both entry points and the steps that follow a selected record.
// Only the named read operation may be promoted to a task's main button.
private struct CampusTask {
    let root: String
    let hint: String
    let children: [String]

    init(_ root: String, _ hint: String, _ children: [String]) {
        self.root = root
        self.hint = hint
        self.children = children
    }

    static let frequent = ["drive", "attendance", "venueProjects", "busLines", "tasks"]
    static let groups: [Self] = [
        .init("enrollment", "查看学籍与个人信息", ["identity"]),
        .init("attendance", "按日期核对课程考勤和打卡记录", ["punches"]),
        .init("credits", "各学期成绩、考试和评教任务", ["term", "mobileGrades", "termGrades", "termExams", "evaluations"]),
        .init("courses", "按课程查看作业、资料和提交记录",
              ["courseWork", "activities", "activity", "attachment", "replay", "submissions", "saveWork", "submitWork"]),
        .init("drive", "查找文件和教材，查看已用空间", ["textbooks", "driveUsage", "storage"]),
        .init("busLines", "按日期查班次，核对乘车预约", ["busBookings"]),
        .init("teachers", "找老师、查院系和部门电话", ["departments"]),
        .init("transactions", "按日期查账单，查看余额与加餐券", ["balance", "coupons"]),
        .init("venueProjects", "查可用时段、预约场地和管理订单",
              ["venueOrders", "facilities", "venueRestrictions", "scanPermission", "venueAvailability",
               "orderDetails", "bookVenue", "cancelVenue", "sportsOrder"]),
        .init("fitnessPlans", "预约体测、查成绩和申请免测",
              ["fitnessYears", "fitnessNotices", "fitnessTips", "exemptionYears", "fitnessDates", "fitnessSlots",
               "fitnessClass", "fitnessBooking", "fitnessReport", "fitnessItem", "vision", "bookFitness",
               "cancelFitness", "fitnessExemption"]),
        .init("runningTerms", "按学期查成绩、核对跑步记录或申请免跑",
              ["runningRules", "runningScore", "runningRecords", "runningExemption"]),
        .init("sportsStudent", "查看体育课成绩和作业", ["sportsGrades", "sportsWork"]),
        .init("sportsEvents", "查看赛事、报名和管理我的报名", ["myEvents", "event", "registerEvent", "withdrawEvent"]),
        .init("tasks", "查看个人日程、待办统计与逾期提醒", ["agenda", "taskCounts", "overdue"]),
        .init("messages", "查看未读数和历史消息", ["unread", "history", "openMessage"]),
        .init("myServices", "按名称或分类找服务，查看预约记录", ["categories", "reservations"]),
        .init("leavePreview", "查看请假条件、提交申请和跟进记录",
              ["leaveHistory", "leaveWindow", "applyLeave", "uploadLeave", "withdrawLeave", "cancelLeave"]),
    ]

    private static let aliases: [String: String] = [
        "enrollment": "个人资料 学生信息", "attendance": "出勤 刷卡 签到", "punches": "打卡记录",
        "credits": "GPA 平均分 绩点查询", "evaluations": "教学评价 课程评价",
        "courses": "课程与作业 课程查询 查课 思源学堂 课程编号", "activities": "课程资料 活动与资料 课件",
        "courseWork": "课程待办 课程作业查询", "submissions": "已交作业 作业记录", "attachment": "下载附件",
        "drive": "学习资源 思源学堂 文件检索", "driveUsage": "网盘容量", "textbooks": "找书 教材查询",
        "transactions": "校园卡账单与餐券 消费记录 历史流水 收支", "coupons": "餐券 饭票",
        "busLines": "校车班次与预约 班车", "busBookings": "校车预约记录 校车订单",
        "teachers": "校园通讯录 老师 校园黄页 教师姓名", "departments": "院系 部门电话",
        "venueProjects": "场馆预约 场地预约", "venueOrders": "场馆订单", "fitnessPlans": "体质测试",
        "runningTerms": "校园跑 跑步", "sportsEvents": "体育比赛", "myEvents": "报名记录",
        "tasks": "日程与待办", "messages": "我的消息 收件箱", "history": "消息记录",
        "myServices": "办事大厅 找服务", "reservations": "查预约",
        "leavePreview": "请假与销假 病假 事假", "leaveHistory": "请假进度 审批进度",
        "applyLeave": "填写申请 提交请假", "withdrawLeave": "撤销请假",
    ]

    struct Row: Identifiable {
        let id: String
        let title: String
        let hint: String
        let primary: CampusOperation?
        let details: [CampusOperation]
        let focused: Bool
        var standalone: [CampusOperation] { details.filter { !$0.writes && !$0.needsSelection } }
        var contextual: [CampusOperation] { details.filter { !$0.writes && $0.needsSelection } }
        var actions: [CampusOperation] { details.filter(\.writes) }

        var symbol: String {
            switch id {
            case "transactions": return "creditcard"
            case "fitnessPlans": return "heart.text.square"
            case "sportsStudent": return "sportscourt"
            case "sportsEvents": return "trophy"
            case "tasks": return "checklist"
            case "myServices": return "building.2"
            case "leavePreview": return "doc.text"
            default: return primary?.symbol ?? "folder"
            }
        }

        var contextTitle: String {
            switch id {
            case "credits", "runningTerms": return "按学期查看"
            case "venueProjects": return "按场馆或订单查看"
            case "fitnessPlans": return "按场次或年度查看"
            case "sportsStudent", "courses": return "按课程查看"
            case "sportsEvents": return "按赛事查看"
            default: return "按记录查看"
            }
        }
    }

    static func rows(_ menu: [CampusOperation], category: String, query: String) -> [Row] {
        let candidates = query.isEmpty ? menu.filter { $0.group == category } : menu
        var remaining = Dictionary(candidates.map { ($0.kind, $0) }, uniquingKeysWith: { first, _ in first })
        func matches(_ item: CampusOperation) -> Bool {
            item.title.localizedCaseInsensitiveContains(query) ||
                item.section.localizedCaseInsensitiveContains(query) ||
                aliases[item.kind]?.localizedCaseInsensitiveContains(query) == true
        }
        var result = [Row]()
        for task in groups {
            let items = ([task.root] + task.children).compactMap { remaining.removeValue(forKey: $0) }
            guard let first = items.first else { continue }
            let primary = items.first { $0.kind == task.root && !$0.writes }
            let others = items.filter { $0.kind != primary?.kind }
            let whole = query.isEmpty || first.group == query || first.section == query
            // A search for a specific step (e.g. 销假) wins over a partial match on its parent.
            let exact = whole ? [] : others.filter {
                $0.title == query || aliases[$0.kind]?.split(separator: " ").contains(Substring(query)) == true
            }
            let direct = whole || primary.map(matches) == true
            let matchesInGroup = direct || !exact.isEmpty ? exact : others.filter(matches)
            guard direct || !matchesInGroup.isEmpty || task.hint.localizedCaseInsensitiveContains(query) else { continue }
            let narrowed = !exact.isEmpty || (!direct && !matchesInGroup.isEmpty)
            let title = task.root == "teachers" ? "校园通讯录" : (primary?.title ?? first.section)
            result.append(Row(id: task.root, title: title, hint: task.hint,
                              primary: primary, details: narrowed ? matchesInGroup : others,
                              focused: primary != nil && narrowed && matchesInGroup.count == 1))
        }
        // Keep new catalog entries accessible without making an unknown action a one-tap shortcut.
        for item in candidates where remaining[item.kind] != nil {
            guard query.isEmpty || matches(item) || item.group == query else { continue }
            let guarded = item.writes || item.fields.contains { !$0.optional && $0.initial.isEmpty }
            result.append(Row(id: item.kind, title: guarded ? item.section : item.title, hint: "",
                              primary: guarded ? nil : item, details: guarded ? [item] : [], focused: false))
        }
        return result
    }
}

private extension CampusOperation {
    var needsSelection: Bool {
        fields.contains { !$0.optional && $0.initial.isEmpty && $0.key != "keyword" }
    }
}

private extension CampusService {
    func matchesSearch(_ query: String) -> Bool {
        let aliases: String
        switch self {
        case .grades: aliases = "教务 成绩与考试 成绩查询"
        case .exams: aliases = "教务 成绩与考试 考场 考试查询"
        case .homework: aliases = "学堂 待交作业 近期作业"
        case .timetable: aliases = "教务 课程表 周次"
        case .selection: aliases = "教务 全校课程 课程查询 课程库 预选 预排课表"
        case .rooms: aliases = "教务 空教室 自习室 空闲教室查询"
        case .library: aliases = "生活 图书馆预约 换座 签到 座位预约 自习座位"
        case .wallet: aliases = "生活 账单 消费记录 校园卡余额 收支 流水"
        case .notices: aliases = "生活 校内公告 学校通知"
        }
        return rawValue.localizedCaseInsensitiveContains(query) || hint.localizedCaseInsensitiveContains(query) ||
            aliases.localizedCaseInsensitiveContains(query)
    }
}

struct CampusView: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var store: CampusStore
    @Environment(\.dismiss) private var dismiss
    @AppStorage("season") private var season = -2
    @Environment(\.launcherWindow) private var window
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var searching: Bool
    @State private var search = ""
    private enum Destination: Hashable {
        case service(CampusService)
        case operation(String, sickLeave: Bool)
    }
    @State private var path: [Destination] = []
    @State private var mapReady = false
    @State private var category = "常用"
    @State private var menu = [CampusOperation]()
    @State private var menuError = false
    @State private var expanded: String?
    @ScaledMetric(relativeTo: .subheadline) private var tabWidth: CGFloat = 46
    @FocusState private var searchFocused: Bool
    private static let categories = ["常用", "教务", "学堂", "生活", "体育", "办事"]
    private static let headings = [
        "常用": "常用服务", "教务": "教务查询", "学堂": "课程与资源", "生活": "生活查询",
        "体育": "运动与场馆", "办事": "办事与记录",
    ]
    private let initialService: String?
    private let openWeek: () -> Void

    init(initialService: String? = nil, openWeek: @escaping () -> Void = {}) {
        self.initialService = initialService
        self.openWeek = openWeek
        _searching = State(initialValue: initialService == "搜索")
    }

    private var query: String {
        guard searching else { return "" }
        let term = search.trimmingCharacters(in: .whitespacesAndNewlines)
        if let name = Self.categories.first(where: { Self.headings[$0] == term || $0 + "服务" == term || $0 == term }) {
            return name == "常用" ? "" : name
        }
        return term
    }

    private func operationRoute(_ item: CampusOperation) -> Destination {
        let leave = item.kind == "leavePreview" || item.kind == "applyLeave"
        return .operation(item.kind, sickLeave: leave && query == "病假")
    }

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if let name = initialService, let item = CampusService(rawValue: name == "思源学堂" ? "作业" : name) {
                    destination(item)
                } else {
                    ScrollViewReader { scroll in
                        catalog.onChange(of: expanded) { id in
                            guard let id else { return }
                            // Scroll only on expansion. Returning from a detail must keep
                            // the user's position, including in a long services group.
                            Task { @MainActor in
                                await Task.yield()
                                guard expanded == id else { return }
                                let rows = CampusTask.rows(menu, category: category, query: query)
                                guard let group = rows.first(where: { $0.id == id }) else { return }
                                let large = group.details.count > 4 || window.landscape
                                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.19)) {
                                    scroll.scrollTo("campus.group." + id, anchor: large ? .top : nil)
                                }
                            }
                        }
                    }
                }
            }
            .navigationDestination(for: Destination.self) { target in
                switch target {
                case .service(let item): destination(item)
                case .operation(let kind, let sickLeave):
                    if let item = menu.first(where: { $0.kind == kind }) {
                        OperationView(item: item, menu: menu, initial: sickLeave ? ["type": "sick"] : [:])
                    }
                }
            }
            .toolbar {
                if initialService != nil {
                    ToolbarItem(placement: .navigationBarLeading) {
                        Button("关闭") { dismiss() }
                    }
                }
            }
        }.id(session.sessionID)
        .onChange(of: path) { destinations in
            if !destinations.isEmpty { searchFocused = false }
        }
        .preference(key: SecondaryRoute.self, value: searching || !path.isEmpty || initialService != nil)
    }

    private var catalog: some View {
        Group {
            if window.landscape && !searching {
                VStack(spacing: 6) {
                    HStack {
                        Text("校园").font(.title2.bold()).foregroundStyle(look.heading)
                        Spacer()
                        SymbolButton(symbol: "magnifyingglass", title: "搜索服务") { searching = true }
                    }
                    SplitPanes(0.29) {
                        ScrollView {
                            VStack(spacing: 2) {
                                ForEach(Self.categories, id: \.self) { name in
                                    Button { category = name } label: {
                                        HStack {
                                            Text(name).font(.headline)
                                            Spacer()
                                            if category == name { Image(systemName: "chevron.right").font(.caption) }
                                        }.padding(.horizontal, 12).frame(minHeight: 46).contentShape(Rectangle())
                                            .foregroundStyle(category == name ? look.accent : ink)
                                            .background(category == name ? look.accent.opacity(0.12) : .clear,
                                                        in: RoundedRectangle(cornerRadius: 13))
                                    }
                                }
                            }.padding(6)
                        }.launcherPanel(18, strong: true, print: false)
                    } second: {
                        ScrollView {
                            VStack(spacing: Spacing.related) { services(split: true) }
                        }.id(category)
                    }
                }.padding(.horizontal, 12).padding(.vertical, 6)
            } else { portraitCatalog }
        }
        .clipped()
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .toolbar(initialService == nil ? .hidden : .visible, for: .navigationBar)
        .onChange(of: category) { _ in expanded = nil }
        .onChange(of: search) { _ in expanded = nil }
        .onChange(of: searching) { searchFocused = $0 }
        .task { if menu.isEmpty { await loadMenu() } }
        .task(id: session.sessionID) {
            if initialService == nil {
                try? await Task.sleep(for: .milliseconds(450))
                await store.prefetch([.grades, .notices("dean")], session)
            }
        }
    }

    private var portraitCatalog: some View {
        ScrollView {
            VStack(spacing: Spacing.related) {
                HStack {
                    if searching {
                        TextField("搜索成绩、教室、思源学堂…", text: $search)
                            .focused($searchFocused).submitLabel(.search)
                            .onSubmit { searchFocused = false }
                            .padding().glass(16)
                        Button("取消") {
                            search = ""
                            searching = false
                        }.frame(minWidth: 44, minHeight: 44)
                    } else {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("校园").profileTitle()
                            Text("学习与生活服务").font(.subheadline).foregroundStyle(look.caption)
                        }
                        Spacer()
                        SymbolButton(symbol: "magnifyingglass", title: "搜索服务") { searching = true }
                    }
                }
                if !searching {
                    HStack(spacing: 0) {
                        ForEach(Array(CampusService.allCases.prefix(4))) { item in
                            link(item, compact: true)
                        }
                    }.padding(.vertical, 15).launcherPanel(strong:true)
                }
                if !searching {
                    categoryTabs
                }
                services(split: false)
            }.padding(.horizontal, 16).padding(.vertical, 8)
        }.scrollDismissesKeyboard(.interactively)
    }

    private var categoryTabs: some View {
        let width = window.size.width - 2 * Spacing.page - 8
        let cell = max(44, tabWidth) + 2
        let columns = width >= 6 * cell ? 6 : width >= 3 * cell ? 3 : 2
        return VStack(spacing: 2) {
            ForEach(0..<(Self.categories.count / columns), id: \.self) { row in
                HStack(spacing: 2) {
                    ForEach(Self.categories[(row * columns)..<((row + 1) * columns)], id: \.self) { name in
                        Button {
                            withAnimation(reduceMotion ? nil : .easeOut(duration: 0.19)) { category = name }
                        } label: {
                            Text(name).font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(category == name ? look.accent : .clear, in: Capsule())
                                .foregroundStyle(category == name ? .white : ink).contentShape(Rectangle())
                        }.accessibilityAddTraits(category == name ? .isSelected : [])
                    }
                }
            }
        }.padding(4).launcherPanel(26, strong: true, print: false).padding(.vertical, Spacing.related)
    }

    @ViewBuilder private func services(split: Bool) -> some View {
        let frequent = query.isEmpty && (searching || category == "常用")
        let options = CampusService.allCases.filter { item in
            if searching { return frequent || item.matchesSearch(query) }
            if split {
                if category == "常用" { return true }
                if category == "教务" { return [.grades, .exams, .timetable, .selection, .rooms].contains(item) }
                if category == "学堂" { return item == .homework }
            }
            if category == "教务" { return item == .rooms || item == .selection }
            if category == "生活" { return [.library,.wallet,.notices].contains(item) }
            return category == "常用" && !CampusService.allCases.prefix(4).contains(item)
        }
        let common: [CampusOperation] = frequent ? CampusTask.frequent.compactMap { kind in
            menu.first { $0.kind == kind && !$0.writes }
        } : []
        let tasks = frequent ? [] : CampusTask.rows(menu, category: category, query: query)
        if !options.isEmpty || !common.isEmpty {
            sectionHeading(frequent ? "常用服务" : searching ? "相关服务" : category + "服务")
            VStack(spacing: 0) {
                ForEach(options) { item in
                    link(item, compact: false)
                    if item != options.last || !common.isEmpty { Divider().padding(.leading, 60) }
                }
                ForEach(common) { item in
                    NavigationLink(value: operationRoute(item)) { OperationLabel(item: item) }
                    if item.id != common.last?.id { Divider().padding(.leading, 60) }
                }
            }.glass()
        }
        if !tasks.isEmpty {
            sectionHeading(searching ? "相关任务" : Self.headings[category] ?? category)
                .padding(.top, options.isEmpty ? 0 : Spacing.content)
            VStack(spacing: 0) {
                ForEach(tasks) { task in
                    VStack(spacing: 0) { taskRow(task) }.id("campus.group." + task.id)
                    if task.id != tasks.last?.id { Divider().padding(.leading, 60) }
                }
            }.glass()
        }
        if menuError {
            Button("重新加载服务目录") { Task { await loadMenu() } }.padding().glass()
        } else if menu.isEmpty {
            ProgressView("正在加载服务目录").padding().glass()
        } else if options.isEmpty && tasks.isEmpty && common.isEmpty {
            VStack(spacing: Spacing.related) {
                Text(searching ? "未找到相关服务" : "这个分类暂无服务").foregroundStyle(ink)
                if searching {
                    Button("查看常用服务") { search = ""; searchFocused = false }.frame(minHeight: 44)
                }
            }.padding().frame(maxWidth: .infinity).glass()
        }
    }

    private func sectionHeading(_ title: String) -> some View {
        Text(title).font(.headline).foregroundStyle(look.heading).frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder private func taskRow(_ task: CampusTask.Row) -> some View {
        let open = expanded == task.id || task.focused
        let expandable = !task.details.isEmpty && !task.focused
        HStack(spacing: 0) {
            if let item = task.primary {
                NavigationLink(value: operationRoute(item)) {
                    taskLabel(task)
                }.accessibilityLabel(task.title).accessibilityHint(task.hint)
                if expandable {
                    Button { toggle(task.id) } label: {
                        Image(systemName: open ? "chevron.up" : "chevron.down")
                            .font(.subheadline.bold()).frame(width: 48, height: 48).contentShape(Rectangle())
                    }.accessibilityLabel((open ? "收起" : "展开") + task.title)
                }
            } else {
                Button { toggle(task.id) } label: {
                    HStack(spacing: 0) {
                        taskLabel(task)
                        Image(systemName: open ? "chevron.up" : "chevron.down").padding(.trailing)
                    }
                }
            }
        }
        if open {
            let standalone = task.standalone
            let contextual = task.contextual
            let actions = task.actions
            VStack(alignment: .leading, spacing: 0) {
                taskLinks(standalone)
                if !contextual.isEmpty {
                    if !standalone.isEmpty {
                        Text(task.contextTitle).font(.footnote).foregroundStyle(muted)
                            .padding(.horizontal, Spacing.content).padding(.top, Spacing.related)
                    }
                    taskLinks(contextual)
                }
                if !actions.isEmpty {
                    Text("办理前需确认").font(.footnote).foregroundStyle(muted)
                        .padding(.horizontal, Spacing.content).padding(.top, Spacing.related)
                    taskLinks(actions)
                }
            }.padding(.vertical, 4)
                .background(look.accent.opacity(0.06), in: RoundedRectangle(cornerRadius: 14))
                .padding(.horizontal, Spacing.page).padding(.bottom, Spacing.content)
        }
    }

    private func toggle(_ id: String) {
        searchFocused = false
        expanded = expanded == id ? nil : id
    }

    private func taskLabel(_ task: CampusTask.Row) -> some View {
        HStack(spacing: Spacing.content) {
            Image(systemName: task.symbol).font(.title3).foregroundStyle(look.accent).frame(width: 36, height: 36)
                .background(look.accent.opacity(0.09), in: RoundedRectangle(cornerRadius: 14))
            VStack(alignment: .leading, spacing: Spacing.caption) {
                Text(task.title).font(.headline)
                if !task.hint.isEmpty { Text(task.hint).font(.footnote).foregroundStyle(muted) }
            }
            Spacer(minLength: 0)
            if task.details.isEmpty || task.focused {
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted).padding(.trailing)
            }
        }.padding(.leading, 15).padding(.vertical, 15)
            .foregroundStyle(ink).multilineTextAlignment(.leading).contentShape(Rectangle())
    }

    @ViewBuilder private func taskLinks(_ items: [CampusOperation]) -> some View {
        ForEach(items) { item in
            NavigationLink(value: operationRoute(item)) {
                HStack {
                    Text(item.title).font(.subheadline).foregroundStyle(ink)
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
                }.padding(.horizontal, Spacing.content).frame(minHeight: 44).contentShape(Rectangle())
            }
            if item.id != items.last?.id { Divider().padding(.horizontal, Spacing.content) }
        }
    }

    private func loadMenu() async {
        menuError = false
        do {
            let response = try await session.campus("catalog")
            guard !Task.isCancelled else { return }
            menu = try CampusOperation.decode(response).filter { $0.kind != "notices" }
            menuError = menu.isEmpty
        } catch { if !Task.isCancelled { menuError = true } }
    }

    @ViewBuilder private func link(_ item: CampusService, compact: Bool) -> some View {
        if item == .timetable {
            Button {
                if initialService != nil { dismiss() }
                openWeek()
            } label: {
                label(item, compact: compact)
            }
        } else {
            NavigationLink(value: Destination.service(item)) {
                label(item, compact: compact)
            }.accessibilityIdentifier("campus." + item.rawValue)
        }
    }

    private func label(_ item: CampusService, compact: Bool) -> some View {
        let size: CGFloat = compact ? 46 : 36
        let icon = Image(systemName: item.symbol).symbolVariant(.fill).foregroundStyle(look.accent).font(.title3)
            .frame(width: size, height: size).background(look.accent.opacity(0.09),in: RoundedRectangle(cornerRadius: 14))
        return Group {
            if compact {
                VStack(spacing: 9) {
                    icon
                    Text(item.rawValue).font(.subheadline.weight(.medium))
                }.frame(maxWidth: .infinity)
            } else {
                HStack(spacing: 12) {
                    icon
                    VStack(alignment: .leading, spacing: 4) {
                        Text(item.rawValue).font(.headline)
                        Text(item.hint).font(.footnote).foregroundStyle(muted)
                    }
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
                }.padding(15)
            }
        }.foregroundStyle(ink).contentShape(Rectangle())
    }

    @ViewBuilder private func destination(_ service: CampusService) -> some View {
        Group {
            if !session.isLoggedIn && service != .library {
                Text("请先在「我的」中登录校园账号").foregroundStyle(muted)
            } else {
                switch service {
                case .library:
                    LibraryView(mapReady: $mapReady, closeShortcut: initialService == service.rawValue ? { dismiss() } : nil)
                        .onDisappear { mapReady = false }
                case .rooms:
                    CampusRooms(mapReady: $mapReady, closeShortcut: initialService == service.rawValue ? { dismiss() } : nil)
                        .onDisappear { mapReady = false }
                case .selection:
                    CourseSelectionView(session: session) {
                        if !path.isEmpty { path.removeLast() }
                        else if initialService != nil { dismiss() }
                    }
                case .notices: CampusNotices()
                case .grades: CampusRows(query: .grades)
                case .exams: CampusRows(query: .exams)
                case .homework: CampusRows(query: .homework)
                case .wallet:
                    AgendaClock(transitions: []) { now in
                        CampusRows(query: .wallet).id(Day.index(Date(timeIntervalSince1970: Double(now) / 1000)))
                    }
                case .timetable: Button("查看周课表", action: openWeek)
                }
            }
        }.frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
            .navigationTitle(service.rawValue).navigationBarTitleDisplayMode(.inline)
            .toolbar(((service == .library || service == .rooms) && mapReady) ||
                     (service == .selection && session.isLoggedIn) ? .hidden : .visible, for: .navigationBar)
    }
}

private struct CampusNotices: View {
    @State private var channel = "dean"
    var body: some View {
        VStack {
            Picker("公告频道", selection: $channel) {
                Text("教务处").tag("dean")
                Text("学生处").tag("student")
                Text("研究生院").tag("graduate")
                Text("网信中心").tag("network")
                Text("教务考试").tag("exam")
                Text("教学通知").tag("course")
                Text("竞赛").tag("competition")
            }.pickerStyle(.menu)
            CampusRows(query: .notices(channel)).id(channel)
        }.padding(.horizontal, 8)
    }
}

struct CampusRows: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var store: CampusStore
    let query: CampusQuery
    var roomTitle: String?
    var loaded: ((CampusPage) -> Void)?
    @State private var page: CampusPage?
    @State private var term: String?
    @State private var selected: CampusRecord?
    @State private var error: String?
    @State private var loading = false
    @State private var reload = 0

    var body: some View {
        VStack(spacing: 10) {
            if loading { ProgressView() }
            if let error {
                HStack {
                    Text(error + (page == nil || page?.partialWallet == true ? "" : "，仍显示上次结果")).font(.footnote)
                    Button("重试") { reload += 1 }
                }.padding().glass(16)
            }
            if let page {
                if let balance = page.wallet {
                    CampusWallet(balance: balance, rows: page.rows) { selected = $0 }
                } else if (query == .exams || query == .homework) && !page.rows.isEmpty {
                    AcademicAgenda(exams: query == .exams, rows: page.rows) { selected = $0 }
                } else {
                    records(page)
                }
            } else {
                Spacer()
            }
        }.padding(10)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        reload += 1
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                    .disabled(loading).accessibilityLabel("刷新")
                }
            }
            .task(id: reload) { await load(force: reload > 0) }
            .alert(item: $selected) { row in
                Alert(
                    title: Text(row.title),
                    message: Text(row.fields.map { "\($0.0)　\($0.1)" }.joined(separator: "\n")),
                    dismissButton: .default(Text("关闭")))
            }
    }

    private var emptyMessage: String {
        switch query {
        case .notices: return "这个栏目暂无公告，可以切换栏目查看。"
        case .grades: return term == nil ? "暂未查到成绩" : "所选学期暂无成绩"
        case .exams: return "暂未查到考试安排"
        case .homework: return "暂未查到待交作业"
        case .wallet: return "暂未查到校园卡流水"
        case .rooms: return "该时段未查到空闲教室"
        case .roomOptions: return "暂未查到可选的教学楼"
        }
    }

    @ViewBuilder private func records(_ page: CampusPage) -> some View {
        if let summary = page.summary {
            HStack {
                if let roomTitle { Text(roomTitle).font(.headline); Spacer() }
                Text(summary).font(.headline)
            }.foregroundStyle(look.heading)
            Text(page.note ?? "").font(.footnote).foregroundStyle(muted)
        }
        if query == .grades {
            Picker("学期", selection: $term) {
                Text("全部学期").tag(nil as String?)
                ForEach(Array(Set(page.rows.compactMap(\.term))).sorted(by: >), id: \.self) { t in
                    Text(t).tag(Optional(t))
                }
            }
        }
        let rows = page.rows.filter { term == nil || $0.term == term }
        ScrollView {
            LazyVStack(spacing: 0) {
                if rows.isEmpty {
                    Text(emptyMessage).padding()
                    if query == .grades && term != nil {
                        Button("查看全部学期") { term = nil }.frame(minHeight: 44)
                    }
                }
                ForEach(rows) { row in
                    if let url = row.url {
                        Link(destination: url) { label(row) }
                            .accessibilityHint("在浏览器中查看公告原文")
                    } else if row.fields.isEmpty {
                        label(row)
                    } else {
                        Button {
                            selected = row
                        } label: {
                            label(row)
                        }
                    }
                    if row.id != rows.last?.id { Divider().padding(.horizontal) }
                }
            }.glass()
        }.refreshable { await load(force: true) }
    }

    private func label(_ row: CampusRecord) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                Text(row.title).font(.headline)
                if !row.detail.isEmpty { Text(row.detail).font(.footnote).foregroundStyle(muted) }
            }
            Spacer()
            if !row.value.isEmpty { Text(row.value).bold().foregroundStyle(look.accent) }
            if row.url != nil {
                Image(systemName: "arrow.up.right.square").foregroundStyle(look.accent)
                    .accessibilityHidden(true)
            } else if !row.fields.isEmpty {
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
            }
        }.padding(15).foregroundStyle(ink).contentShape(Rectangle())
    }

    private func load(force: Bool) async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        error = nil
        if page?.day != CampusDay.index(Date()) { page = store.cached(query, session) }
        do {
            let result = try await store.load(query, session, force: force)
            guard !Task.isCancelled else { return }
            if let term, !result.rows.contains(where: { $0.term == term }) { self.term = nil }
            page = result
            loaded?(result)
            if result.partialWallet { error = result.wallet?.warning ?? "部分校园卡数据暂不可用" }
        } catch {
            guard !Task.isCancelled else { return }
            if !session.isLoggedIn || page?.day != CampusDay.index(Date()) { page = nil }
            self.error = error.localizedDescription
        }
    }
}
