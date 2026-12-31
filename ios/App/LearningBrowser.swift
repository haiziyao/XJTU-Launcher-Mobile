import SwiftUI

// The course directory uses date ranges. Activities and course todos use end_time,
// which may be a date without a time. Never invent a deadline or a submission state.
private final class LearningDates {
    let day = CampusPage.formatter("yyyy-MM-dd")
    let minute = CampusPage.formatter("yyyy-MM-dd HH:mm")
    private let second = CampusPage.formatter("yyyy-MM-dd HH:mm:ss")
    private let localFraction = CampusPage.formatter("yyyy-MM-dd HH:mm:ss.SSS")
    private let iso = ISO8601DateFormatter()
    private let fractional: ISO8601DateFormatter = {
        let format = ISO8601DateFormatter()
        format.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return format
    }()
    // Most classes share the same opening and closing dates. Cache only within this read.
    private var parsed = [String: Date]()

    func parse(_ raw: String?) -> Date? {
        guard let raw else { return nil }
        if let value = parsed[raw] { return value }
        let stamp = timestamp(raw)
        parsed[raw] = stamp
        return stamp
    }

    private func timestamp(_ raw: String) -> Date? {
        let local = raw.replacingOccurrences(of: "/", with: "-")
        if local.count == 10 {
            guard let value = day.date(from: local), day.string(from: value) == local else { return nil }
            return value
        }
        if let stamp = iso.date(from: raw) ?? fractional.date(from: raw) { return stamp }
        let text = local.replacingOccurrences(of: "T", with: " ")
        return second.date(from: text) ?? minute.date(from: text) ?? localFraction.date(from: text)
    }
}

private struct LearningEntry: Identifiable {
    let id: UInt64
    let title: String
    let code: String?
    let detail: String
    let start: Int?
    let end: Int?
    let deadline: Int64?
    let category: String
    let closed: Bool

    static let courseGroups = ["开课中", "未开始", "日期待定", "已结束"]
    static let activityGroups = ["48 小时内结束", "接下来", "时间待定", "已结束"]
    static let categories = ["作业", "课堂", "其他"]
    static let soon: Int64 = 48 * 60 * 60 * 1000

    static func identifier(_ value: Any?) -> UInt64? {
        let raw: String?
        if let number = value as? NSNumber {
            guard CFGetTypeID(number) != CFBooleanGetTypeID() else { return nil }
            raw = number.stringValue
        } else { raw = value as? String }
        guard let raw, let id = UInt64(raw), id > 0, String(id) == raw else { return nil }
        return id
    }

    init(_ row: [String: Any], course: Bool, dates: LearningDates) throws {
        func text(_ key: String) -> String? {
            guard let value = row[key] as? String else { return nil }
            let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        guard let id = Self.identifier(row["id"]), let title = text(course ? "name" : "title")
        else { throw SessionError("Parse") }
        self.id = id
        self.title = title
        code = text("course_code")
        let from = dates.parse(text("start_date"))
        let rawEnd = course ? text("end_date") : (text("end_time") ?? text("endTime"))
        let to = dates.parse(rawEnd)
        start = from.map(Day.index)
        end = to.map(Day.index)
        closed = row["is_closed"] as? Bool == true
        switch text("type") ?? text("kind") {
        case "homework": category = "作业"
        case "lesson": category = "课堂"
        default: category = "其他"
        }
        let timed = !course && rawEnd?.contains(":") == true
        deadline = timed ? to.map { Day.milliseconds($0) } : nil
        if course {
            let period: String?
            switch (from, to) {
            case let (a?, b?): period = dates.day.string(from: a) + " 至 " + dates.day.string(from: b)
            case let (a?, nil): period = dates.day.string(from: a) + " 开始"
            case let (nil, b?): period = dates.day.string(from: b) + " 结束"
            default: period = nil
            }
            detail = [code, period].compactMap { $0 }.joined(separator: " · ")
        } else {
            let date = to.map { (timed ? dates.minute : dates.day).string(from: $0) }
            let suffix = category == "作业" ? " 截止" : " 结束"
            detail = [category == "其他" ? "活动" : category, closed ? "已关闭" : nil, date.map { $0 + suffix }]
                .compactMap { $0 }.joined(separator: " · ")
        }
    }

    func group(course: Bool, today: Int, now: Int64) -> String {
        if course {
            if let start, let end, start > end { return "日期待定" }
            if let end, end < today { return "已结束" }
            if let start, start > today { return "未开始" }
            return start != nil && end != nil ? "开课中" : "日期待定"
        }
        if closed { return "已结束" }
        if let deadline {
            if now >= deadline { return "已结束" }
            if deadline - now <= Self.soon { return "48 小时内结束" }
            return "接下来"
        }
        guard let end else { return "时间待定" }
        return end < today ? "已结束" : "接下来"
    }

    func precedes(_ other: Self, course: Bool, group: String) -> Bool {
        if course && group != "已结束" {
            if group == "未开始" { return (start ?? .max) < (other.start ?? .max) }
            return (start ?? .min) > (other.start ?? .min)
        }
        if group == "已结束" {
            if end != other.end { return (end ?? .min) > (other.end ?? .min) }
            return (deadline ?? .min) > (other.deadline ?? .min)
        }
        if end != other.end { return (end ?? .max) < (other.end ?? .max) }
        return (deadline ?? .max) < (other.deadline ?? .max)
    }
}

struct LearningBrowser: View {
    let item: CampusOperation
    let menu: [CampusOperation]
    let initial: [String: Any]
    @EnvironmentObject private var session: SchoolSession
    @Environment(\.launcherLook) private var look
    @Environment(\.launcherWindow) private var window
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.dismiss) private var dismiss
    @AppStorage("season") private var season = -2
    @State private var mode: String
    @State private var filter: String
    @State private var search = ""
    @State private var searching = false
    @FocusState private var focused: Bool
    @State private var expanded: UInt64?
    @State private var reload = 0
    @State private var result: ResultPage?

    init(item: CampusOperation, menu: [CampusOperation], initial: [String: Any]) {
        self.item = item
        self.menu = menu
        self.initial = initial
        _mode = State(initialValue: item.kind == "courseWork" ? "courseWork" : "activities")
        _filter = State(initialValue: Self.defaultFilter(initial["_purpose"] as? String))
    }

    private struct Request: Equatable {
        let owner: UInt64?
        let course: UInt64?
        let kind: String
        let reload: Int
    }
    private struct ResultPage {
        let request: Request
        let entries: [LearningEntry]
        let error: String?
    }

    private static func defaultFilter(_ purpose: String?) -> String {
        switch purpose {
        case "saveWork", "submitWork", "submissions": return "作业"
        case "replay": return "课堂"
        default: return "全部"
        }
    }

    private var course: UInt64? {
        guard item.kind == "activities" || item.kind == "courseWork" else { return nil }
        return LearningEntry.identifier(initial["id"])
    }
    private var purpose: String {
        if course != nil && mode == "courseWork" { return mode }
        return initial["_purpose"] as? String ?? item.kind
    }
    private var context: String { initial["_context"] as? String ?? "当前课程" }
    private var request: Request {
        Request(owner: session.sessionID, course: course, kind: course == nil ? "courses" : mode, reload: reload)
    }
    private var page: ResultPage? { result?.request == request ? result : nil }
    private var split: Bool { window.landscape && !typeSize.isAccessibilitySize }
    private var term: String { search.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        let entries = page?.entries ?? []
        AgendaClock(transitions: entries.compactMap(\.deadline).flatMap { [$0, $0 - LearningEntry.soon] }) {
            list(entries, now: $0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .foregroundStyle(ink).tint(look.accent)
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .navigationTitle(course == nil ? item.title : "课程内容").navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                if page?.entries.isEmpty == false {
                    Button {
                        searching.toggle()
                        if !searching { search = "" }
                    } label: {
                        Image(systemName: searching ? "xmark" : "magnifyingglass")
                    }.accessibilityLabel(searching ? "关闭搜索" : (course == nil ? "搜索课名" : "搜索活动"))
                }
                Button { reload += 1 } label: { Image(systemName: "arrow.clockwise") }
                    .accessibilityLabel("刷新").disabled(page == nil)
            }
        }
        .task(id: request) { await load(request) }
        .onChange(of: searching) { focused = $0 }
    }

    @MainActor private func load(_ key: Request) async {
        guard key != result?.request else { return }
        expanded = nil
        do {
            // Rust routes a missing params object to the agenda API, not the service catalog.
            let params: [String: Any] = key.course.map { ["id": $0] } ?? [:]
            let response = try await session.campus(key.kind, params: params)
            guard !Task.isCancelled, key == request else { return }
            guard let rows = response["data"] as? [[String: Any]] else { throw SessionError("Parse") }
            let dates = LearningDates()
            var seen = Set<UInt64>()
            let entries = try rows.map { try LearningEntry($0, course: key.course == nil, dates: dates) }
                .filter { seen.insert($0.id).inserted }
            result = ResultPage(request: key, entries: entries, error: nil)
        } catch {
            guard !Task.isCancelled, key == request else { return }
            let message: String
            if error is CancellationError { message = "验证已取消" }
            else if (error as? SessionError)?.code == "Rejected", key.course != nil {
                message = "未能读取这门课，请返回课程列表刷新后重试。"
            } else if let issue = error as? SessionError {
                message = issue.code == "Parse" && issue.fault == nil ? Fault.campusParse.report() : issue.localizedDescription
            } else { message = Fault.campus.report() }
            result = ResultPage(request: key, entries: [], error: message)
        }
    }

    private func list(_ entries: [LearningEntry], now: Int64) -> some View {
        let today = Day.index(Date(timeIntervalSince1970: Double(now) / 1000))
        let directory = course == nil
        let order = directory ? LearningEntry.courseGroups : LearningEntry.activityGroups
        let groups = Dictionary(grouping: entries) { $0.group(course: directory, today: today, now: now) }
        let options = directory ? order.filter { groups[$0] != nil } :
            LearningEntry.categories.filter { category in entries.contains { $0.category == category } }
        let query = term
        let visible = groups.mapValues { rows in
            rows.filter { row in
                let matches = query.isEmpty || row.title.localizedCaseInsensitiveContains(query) ||
                    row.code?.localizedCaseInsensitiveContains(query) == true
                return matches && (filter == "全部" || directory || row.category == filter)
            }
        }
        let sections = order.filter {
            visible[$0]?.isEmpty == false && (!directory || filter == "全部" || filter == $0)
        }
        let showControls = item.kind != "courses" || options.count > 1 || (searching || filter != "全部") && !entries.isEmpty
        let header = controls(options, hasRows: !entries.isEmpty)
        let content = LazyVStack(alignment: .leading, spacing: Spacing.related) {
            if sections.isEmpty { empty(entries.isEmpty) }
            ForEach(sections, id: \.self) { label in
                let rows = (visible[label] ?? []).sorted { $0.precedes($1, course: directory, group: label) }
                HStack {
                    Text(label).font(.headline).accessibilityAddTraits(.isHeader)
                    Spacer()
                    Text("\(rows.count) " + (directory ? "门" : "项")).font(.footnote)
                }.foregroundStyle(look.heading).padding(.horizontal, 5).padding(.top, Spacing.related)
                ForEach(rows) { row in
                    if directory { courseRow(row) }
                    else { activityRow(row, urgent: label == "48 小时内结束") }
                }
            }
        }
        return Group {
            if split && showControls {
                SplitPanes(0.36) {
                    ScrollView { header }
                } second: {
                    ScrollView { content }
                }.padding(.horizontal, Spacing.page).padding(.vertical, Spacing.related)
            } else {
                ScrollView {
                    VStack(spacing: Spacing.related) {
                        if showControls { header }
                        content
                    }.padding(Spacing.page)
                }
            }
        }.scrollDismissesKeyboard(.interactively)
    }

    private var instruction: String? {
        switch purpose {
        case "saveWork", "submitWork": return "选择作业后填写正文或添加附件，核对后再确认。"
        case "attachment": return "打开活动详情，选择需要下载的附件。"
        case "replay": return "选择课堂，查看回放信息。"
        case "submissions": return "选择作业，核对个人或小组的提交记录。"
        default: return nil
        }
    }

    private func controls(_ options: [String], hasRows: Bool) -> some View {
        VStack(alignment: .leading, spacing: Spacing.related) {
            if course != nil {
                HStack {
                    Text(context).font(.title3.bold()).fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 6)
                    let change = Text("换课").fixedSize().frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
                    Group {
                        if initial["_fromCourses"] as? Bool == true {
                            Button { dismiss() } label: { change }
                        } else {
                            NavigationLink { OperationView(item: item, menu: menu, initial: [:]) } label: { change }
                        }
                    }.foregroundStyle(look.accent)
                }
                if let range = initial["_range"] as? String, !range.isEmpty {
                    Text(range).font(.footnote).foregroundStyle(muted)
                }
                if menu.contains(where: { $0.kind == "courseWork" }) && menu.contains(where: { $0.kind == "activities" }) {
                    HStack(spacing: 4) {
                        tab("activities", "活动与资料")
                        tab("courseWork", "课程待办")
                    }
                }
                if let instruction { Text(instruction).font(.footnote).foregroundStyle(muted) }
            } else if item.kind != "courses" {
                Text("选择课程").font(.headline)
            }
            if searching && hasRows {
                HStack {
                    Image(systemName: "magnifyingglass").foregroundStyle(muted)
                    TextField(course == nil ? "搜索课名" : "搜索活动名称", text: $search)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .focused($focused).submitLabel(.search).onSubmit { focused = false }
                    if !search.isEmpty {
                        Button { search = "" } label: {
                            Image(systemName: "xmark.circle.fill").frame(width: 44, height: 44)
                        }.accessibilityLabel("清空搜索")
                    }
                }.padding(.leading, Spacing.content).frame(minHeight: 44)
                    .background(look.accent.opacity(0.06), in: RoundedRectangle(cornerRadius: 14))
            }
            if hasRows && (options.count > 1 || filter != "全部") {
                filters(options)
            }
        }.frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Spacing.content)
        .padding(.vertical, course == nil && item.kind != "courses" ? Spacing.content : Spacing.caption)
        .launcherPanel(20, strong: true, print: false)
    }

    private func tab(_ kind: String, _ title: String) -> some View {
        Button {
            guard mode != kind else { return }
            search = ""
            searching = false
            mode = kind
            filter = kind == "courseWork" ? "全部" : Self.defaultFilter(initial["_purpose"] as? String)
        } label: {
            Text(title).font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(mode == kind ? .white : ink)
                .background(mode == kind ? look.accent : look.accent.opacity(0.06), in: Capsule())
        }.accessibilityAddTraits(mode == kind ? .isSelected : [])
    }

    private func filters(_ choices: [String]) -> some View {
        let options = ["全部"] + choices + (choices.contains(filter) || filter == "全部" ? [] : [filter])
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 2) {
                ForEach(options, id: \.self) { name in
                    Button { filter = name; expanded = nil } label: {
                        Text(name).font(.subheadline.weight(.medium)).fixedSize()
                            .foregroundStyle(filter == name ? look.accent : muted)
                            .padding(.horizontal, 7).frame(minWidth: 44, minHeight: 34)
                            .background(filter == name ? look.accent.opacity(0.12) : .clear, in: Capsule())
                            .frame(minHeight: 44).contentShape(Rectangle())
                    }.accessibilityAddTraits(filter == name ? .isSelected : [])
                }
            }.fixedSize(horizontal: true, vertical: false)
            Menu {
                ForEach(options, id: \.self) { name in
                    Button { filter = name; expanded = nil } label: {
                        if filter == name { Label(name, systemImage: "checkmark") }
                        else { Text(name) }
                    }
                }
            } label: {
                Label((course == nil ? "开课状态 · " : "活动类型 · ") + filter,
                      systemImage: "line.3.horizontal.decrease.circle")
                    .frame(minHeight: 44).contentShape(Rectangle())
            }
        }
    }

    private func empty(_ noRows: Bool) -> some View {
        VStack(spacing: Spacing.related) {
            if page == nil {
                ProgressView(course == nil ? "正在读取我的课程" : "正在读取课程内容")
            } else if let error = page?.error {
                Text(error)
                Button { reload += 1 } label: {
                    Text("重试").frame(minWidth: 64, minHeight: 44).contentShape(Rectangle())
                }.foregroundStyle(look.accent)
            } else if noRows {
                Text(course == nil ? "思源学堂暂无课程" : (mode == "courseWork" ? "这门课暂无待办" : "这门课暂无活动"))
                if course != nil && mode == "courseWork" {
                    Text("已交作业可从「活动与资料」查看提交记录。").font(.subheadline).foregroundStyle(muted)
                }
            } else {
                Text(course == nil ? "没有符合条件的课程" : "没有符合条件的活动")
                Button {
                    filter = "全部"
                    search = ""
                    searching = false
                } label: {
                    Text("清除筛选").frame(minHeight: 44).contentShape(Rectangle())
                }.foregroundStyle(look.accent)
            }
        }.padding().frame(maxWidth: .infinity).launcherPanel(18)
    }

    @ViewBuilder private func courseRow(_ row: LearningEntry) -> some View {
        let next = item.kind == "courseWork" ? "courseWork" : "activities"
        if let target = menu.first(where: { $0.kind == next }) {
            NavigationLink {
                OperationView(item: target, menu: menu, initial: [
                    "id": row.id, "_context": row.title, "_range": row.detail, "_purpose": purpose,
                    "_fromCourses": true,
                ])
            } label: {
                rowLabel(row).padding(.trailing, Spacing.page).launcherPanel(18, strong: true, print: false)
            }
        } else {
            unavailable(row)
        }
    }

    private func rowLabel(_ row: LearningEntry, symbol: String? = "chevron.right", urgent: Bool = false) -> some View {
        HStack(spacing: Spacing.related) {
            VStack(alignment: .leading, spacing: Spacing.caption) {
                Text(row.title).font(.headline).foregroundStyle(ink)
                if !row.detail.isEmpty {
                    Text(row.detail).font(.subheadline).foregroundStyle(urgent ? look.accent : muted)
                }
            }.multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            if let symbol { Image(systemName: symbol).font(.caption).foregroundStyle(muted) }
        }.padding(.leading, Spacing.page).padding(.vertical, Spacing.content)
            .frame(minHeight: 52).contentShape(Rectangle())
    }

    private func unavailable(_ row: LearningEntry) -> some View {
        VStack(alignment: .leading, spacing: Spacing.caption) {
            Text(row.title).font(.headline)
            Text("当前无法打开详情，请返回校园重新加载服务。").font(.footnote).foregroundStyle(muted)
        }.padding().frame(maxWidth: .infinity, alignment: .leading).launcherPanel(18)
    }

    private func activityRow(_ row: LearningEntry, urgent: Bool) -> some View {
        // A closed assignment can still allow resubmission. Only the server-side
        // preparation step knows this, so keep those actions behind the warning.
        let homework = row.category == "作业"
        let choosingAction = homework && (purpose == "saveWork" || purpose == "submitWork")
        let replay = purpose == "replay" && row.category == "课堂"
        let main = replay ? "replay" : (homework && purpose == "submissions" ? "submissions" : "activity")
        let actions = homework ? ["activity", "submissions", "saveWork", "submitWork"] : []
        let others = actions.filter { choosingAction || $0 != main }.compactMap { kind in menu.first { $0.kind == kind } }
        return VStack(spacing: 0) {
            HStack(spacing: 0) {
                if choosingAction && !others.isEmpty {
                    Button { expanded = expanded == row.id ? nil : row.id } label: {
                        rowLabel(row, symbol: expanded == row.id ? "chevron.up" : "chevron.down", urgent: urgent)
                            .padding(.trailing, Spacing.page)
                    }.accessibilityHint(expanded == row.id ? "收起作业操作" : "展开作业操作")
                } else if let target = menu.first(where: { $0.kind == main }) {
                    NavigationLink {
                        destination(target, row)
                    } label: {
                        rowLabel(row, symbol: others.isEmpty ? "chevron.right" : nil, urgent: urgent)
                            .padding(.trailing, others.isEmpty ? Spacing.page : Spacing.caption)
                    }
                } else { unavailable(row) }
                if !others.isEmpty && !choosingAction {
                    Button { expanded = expanded == row.id ? nil : row.id } label: {
                        Image(systemName: expanded == row.id ? "chevron.up.circle" : "ellipsis.circle")
                            .font(.title3).foregroundStyle(look.accent).frame(width: 44, height: 44)
                    }.accessibilityLabel("\(row.title) · " + (expanded == row.id ? "收起操作" : "更多操作"))
                        .padding(.trailing, Spacing.caption)
                }
            }
            if expanded == row.id {
                if row.closed {
                    Text("作业已关闭。如老师已开放补交，请先核对提交记录。")
                        .font(.footnote).foregroundStyle(muted).padding(.horizontal, Spacing.page).padding(.bottom, Spacing.related)
                }
                ForEach(others) { operation in
                    Divider().padding(.horizontal, Spacing.page)
                    NavigationLink {
                        destination(operation, row)
                    } label: {
                        HStack {
                            Text(operation.kind == "activity" ? "作业要求与附件" : operation.title)
                            Spacer()
                            Image(systemName: "chevron.right").font(.caption)
                        }.font(.subheadline.weight(.medium)).foregroundStyle(look.accent)
                            .padding(.horizontal, Spacing.page).frame(minHeight: 48).contentShape(Rectangle())
                    }
                }
            }
        }.launcherPanel(18, strong: true, print: false)
    }

    private func destination(_ target: CampusOperation, _ row: LearningEntry) -> some View {
        OperationView(item: target, menu: menu, initial: [
            target.writes ? "activity" : "id": row.id, "_context": context + " · " + row.title,
        ])
    }
}
