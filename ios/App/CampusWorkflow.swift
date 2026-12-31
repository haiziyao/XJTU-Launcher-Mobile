import SwiftUI

// The same routing is used by search, a service group and links from result cards.
// A new entry has no selected record. A drilled-in entry keeps the original IDs.
struct OperationView: View {
    let item: CampusOperation
    let menu: [CampusOperation]
    let initial: [String: Any]

    @ViewBuilder var body: some View {
        if item.kind == "courses" || item.kind == "activities" || item.kind == "courseWork"
            || (item.source == "courses" && item.missingRecord(initial)) {
            LearningBrowser(item: item, menu: menu, initial: initial)
        } else if item.kind == "teachers", initial["keyword"] == nil,
            let directory = menu.first(where: { $0.kind == "departments" && !$0.writes }) {
            OperationDetail(item: directory, menu: menu, initial: [:])
        } else if item.kind == "mobileGrades" || (item.source == "term" && item.missingRecord(initial)) {
            AcademicTermChoice(item: item, menu: menu, initial: initial)
        } else if item.kind == "venueProjects" || (item.source == "venueProjects" && item.missingRecord(initial)) {
            VenueDirectory(menu: menu)
        } else if item.missingRecord(initial) && item.kind != "cancelFitness" {
            if let source = menu.first(where: { $0.kind == item.source && !$0.writes && $0.source == nil }) {
                OperationDetail(item: source, menu: menu, initial: ["_prompt": item.prompt ?? source.title])
            } else {
                Text("暂时无法加载可选记录，请返回校园重试。").padding()
                    .toolbar(.visible, for: .navigationBar)
            }
        } else {
            OperationDetail(item: item, menu: menu, initial: initial)
        }
    }
}

private struct AcademicTermChoice: View {
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var store: CampusStore
    @Environment(\.launcherLook) private var look
    @AppStorage("season") private var season = -2
    let item: CampusOperation
    let menu: [CampusOperation]
    let initial: [String: Any]
    @State private var current: String?
    @State private var published: [String: String] = [:]
    @State private var loading = false
    @State private var problem: String?
    @State private var more = false
    @State private var custom = ""
    private var mobile: Bool { item.kind == "mobileGrades" }

    private var terms: [String] {
        var keys = Set(store.cached(.grades, session)?.rows.compactMap(\.term) ?? [])
        if let term = initial["term"] as? String { keys.insert(term) }
        if let current { keys.insert(current) }
        keys.formUnion(published.keys)
        return keys.filter { !$0.isEmpty }.sorted(by: >)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.page) {
                if mobile {
                    VStack(alignment: .leading, spacing: Spacing.related) {
                        Text("移动教务").font(.headline)
                        Text("此来源的成绩范围可能与教务系统不同。选择学期或点下方按钮后才会查询。")
                            .foregroundStyle(muted).font(.subheadline)
                        destination(nil, "查询移动教务成绩")
                    }.padding().glass()
                }
                Text("选择学期").font(.headline).foregroundStyle(look.heading)
                VStack(spacing: 0) {
                    ForEach(terms, id: \.self) { code in
                        destination(code, published[code] ?? code)
                        Divider()
                    }
                    if loading { ProgressView().frame(maxWidth: .infinity).padding() }
                    if let problem {
                        Text(problem).font(.footnote).foregroundStyle(muted).padding(.vertical, 6)
                    }
                    if !session.postgraduate && (published.isEmpty || problem != nil) {
                        Button(problem == nil ? "更多学期" : "重新读取学期") {
                            Task { await load(publishedTerms: true) }
                        }.frame(minHeight: 46).disabled(loading)
                    }
                    DisclosureGroup("补充未列出的学期", isExpanded: $more) {
                        TextField("例如 2026-2027-1", text: $custom).textFieldStyle(.roundedBorder)
                            .textInputAutocapitalization(.never)
                        if custom.range(of: "^[0-9]{4}-[0-9]{4}-[0-9]{1,2}$", options: .regularExpression) != nil {
                            destination(custom, "查看所选学期")
                        }
                    }.padding(.vertical, 12)
                }.padding(.horizontal).glass()
            }.padding()
        }.foregroundStyle(ink).tint(look.accent)
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .navigationTitle(item.title).navigationBarTitleDisplayMode(.inline).toolbar(.visible, for: .navigationBar)
        .task {
            if !session.postgraduate && current == nil && !mobile { await load(publishedTerms: false) }
        }
    }

    private func destination(_ code: String?, _ title: String) -> some View {
        NavigationLink {
            OperationDetail(item: item, menu: menu, initial: code.map { ["term": $0, "_context": title] } ?? [:])
        } label: {
            HStack {
                Text(title).fontWeight(.medium).multilineTextAlignment(.leading)
                Spacer()
                if code != nil && code == current { Text("本学期").font(.caption).foregroundStyle(muted) }
                Image(systemName: "chevron.right").font(.caption)
            }.frame(minHeight: 48).contentShape(Rectangle())
        }
    }

    @MainActor private func load(publishedTerms: Bool) async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        problem = nil
        do {
            if publishedTerms {
                let reply = try await session.campus("selection", params: ["action": "terms", "force": true])
                guard let data = reply["data"] as? [String: Any], let list = data["terms"] as? [[String: Any]]
                else { throw SessionError("Parse") }
                for entry in list {
                    if let key = entry["term"] as? String, let name = entry["name"] as? String { published[key] = name }
                }
            } else {
                let reply = try await session.campus("term", params: [:])
                current = reply["data"] as? String
            }
        } catch is CancellationError { return }
        catch { problem = error.localizedDescription }
    }
}

// School requests and date labels use the same Asia/Shanghai calendar on every device.
struct OperationDates: View {
    let kind: String
    @Binding var values: [String: String]
    let submit: () -> Void
    @State private var expanded = false
    @State private var draft: [String: String] = [:]
    private var single: Bool { values["date"] != nil }
    private var today: Int { CampusDay.index(Date()) }
    private func choose(_ key: String) -> Binding<Date> {
        let format = CampusPage.formatter("yyyy-MM-dd")
        return Binding(get: { format.date(from: draft[key] ?? "") ?? Date() }, set: {
            draft[key] = format.string(from: $0)
        })
    }
    private func quick(_ name: String, _ from: Int, _ to: Int) -> some View {
        let selected = single ? values["date"] == CampusDay.iso(to)
            : values["from"] == CampusDay.iso(from) && values["to"] == CampusDay.iso(to)
        return Button {
            if single { values["date"] = CampusDay.iso(to) } else {
                values["from"] = CampusDay.iso(from)
                values["to"] = CampusDay.iso(to)
            }
            expanded = false
            submit()
        } label: {
            Text(name).font(.subheadline.weight(selected ? .semibold : .regular))
                .frame(minHeight: 44).padding(.horizontal, 8)
                .background(Color.accentColor.opacity(selected ? 0.14 : 0), in: Capsule())
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack {
                    quick("今天", today, today)
                    if single {
                        quick("明天", today + 1, today + 1)
                    } else {
                        quick("近 7 天", today - 6, today)
                        quick("近 30 天", today - 29, today)
                    }
                    Button {
                        if !expanded { draft = values }
                        expanded.toggle()
                    } label: { Label(expanded ? "收起" : "自选", systemImage: "calendar").frame(minHeight: 44) }
                }
            }
            if expanded {
                if single {
                    DatePicker("日期", selection: choose("date"), displayedComponents: .date)
                } else {
                    DatePicker("开始日期", selection: choose("from"), displayedComponents: .date)
                    DatePicker("结束日期", selection: choose("to"), displayedComponents: .date)
                }
                Button("查看所选日期") {
                    for key in single ? ["date"] : ["from", "to"] { values[key] = draft[key] }
                    expanded = false
                    submit()
                }.buttonStyle(.bordered)
                    .disabled(!single && (draft["from"] ?? "") > (draft["to"] ?? ""))
            }
            // The rows below still belong to the last committed interval while editing.
            let range = values["from"] == values["to"] ? (values["from"] ?? "") :
                [values["from"], values["to"]].compactMap { $0 }.joined(separator: " 至 ")
            Text((expanded ? "当前结果  " : "") + (values["date"] ?? range))
                .foregroundStyle(muted).font(.footnote).monospacedDigit()
        }.environment(\.timeZone, CampusDay.calendar.timeZone).environment(\.calendar, CampusDay.calendar)
    }
}

// Public projects have a page size of eight. Search only the pages the user
// has explicitly loaded. Leaving for a date or a slot retains this directory.
private struct VenueDirectory: View {
    private struct Project: Identifiable {
        let id: UInt64
        let name, address, area: String
        var caption: String { [name, address].filter { !$0.isEmpty }.joined(separator: " · ") }

        init(_ value: [String: Any]) throws {
            guard let number = value["id"] as? NSNumber,
                CFGetTypeID(number) != CFBooleanGetTypeID(),
                let id = UInt64(number.stringValue), id > 0,
                let title = (value["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                !title.isEmpty else { throw SessionError("Parse") }
            self.id = id
            name = title
            address = (value["address"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            area = (value["area"] as? String) ?? ""
        }
    }

    let menu: [CampusOperation]
    @EnvironmentObject private var session: SchoolSession
    @Environment(\.launcherLook) private var look
    @AppStorage("season") private var season = -2
    @State private var area = ""
    @State private var search = ""
    @State private var searching = false
    @FocusState private var focused: Bool
    @State private var projects: [Project] = []
    @State private var page = 0
    @State private var failedPage = 1
    @State private var canLoad = true
    @State private var busy = false
    @State private var problem: String?

    private var areas: [String] {
        var seen = Set<String>()
        return projects.map(\.area).filter { seen.insert($0).inserted }
    }
    private var visible: [String: [Project]] {
        let text = search.trimmingCharacters(in: .whitespacesAndNewlines)
        let rows = projects.filter { project in
            (area.isEmpty || area == project.area) &&
                (text.isEmpty || project.caption.localizedCaseInsensitiveContains(text))
        }
        return Dictionary(grouping: rows, by: \.area)
    }
    private var filters: some View {
        let options = [""] + areas.filter { !$0.isEmpty }
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 2) {
                ForEach(options, id: \.self) { name in
                    Button { area = name } label: {
                        Text(name.isEmpty ? "全部" : name).fixedSize().font(.subheadline.weight(.medium))
                            .foregroundStyle(area == name ? look.accent : muted)
                            .padding(.horizontal, 8).frame(minWidth: 44, minHeight: 34)
                            .background(area == name ? look.accent.opacity(0.12) : .clear, in: Capsule())
                            .frame(minHeight: 44).contentShape(Rectangle())
                    }.accessibilityAddTraits(area == name ? .isSelected : [])
                }
            }.fixedSize(horizontal: true, vertical: false)
            Menu {
                ForEach(options, id: \.self) { name in
                    Button(name.isEmpty ? "全部" : name) { area = name }
                }
            } label: { Label(area.isEmpty ? "全部地点" : area, systemImage: "mappin.and.ellipse").frame(minHeight: 44) }
        }.padding(.horizontal, 8).frame(maxWidth: .infinity, alignment: .leading).launcherPanel(18, strong: true, print: false)
    }

    var body: some View {
        let grouped = visible
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Spacing.related) {
                if searching {
                    TextField("运动或场馆", text: $search).focused($focused).submitLabel(.search)
                        .padding(.horizontal).frame(minHeight: 48).glass(16)
                }
                if areas.count > 1 { filters }
                Text("选择项目查看可用时段").foregroundStyle(look.heading).font(.subheadline)
                if grouped.isEmpty && !busy && problem == nil {
                    VStack(spacing: 8) {
                        if projects.isEmpty { Text("暂无场馆项目") }
                        else {
                            Text(canLoad ? "已加载的项目中没有匹配项" : "没有符合条件的项目")
                            Button("清除筛选") { area = ""; search = ""; searching = false }.frame(minHeight: 44)
                        }
                    }.padding().frame(maxWidth: .infinity).glass()
                }
                if let target = menu.first(where: { $0.kind == "venueAvailability" }) {
                    ForEach(areas, id: \.self) { name in
                        if let rows = grouped[name] {
                            HStack {
                                Text(name.isEmpty ? (areas.count == 1 ? "运动项目" : "其他地点") : name)
                                    .font(.headline).accessibilityAddTraits(.isHeader)
                                Spacer()
                                Text("\(rows.count) 项").font(.footnote)
                            }.foregroundStyle(look.heading).padding(.top, 5)
                            ForEach(rows) { project in
                                NavigationLink {
                                    OperationView(item: target, menu: menu, initial: ["project": project.id, "_context": project.caption])
                                } label: { row(project) }.accessibilityHint("查看余量")
                            }
                        }
                    }
                } else { Text("场馆余量服务暂不可用，请返回校园重试。") }
                if busy { ProgressView().frame(maxWidth: .infinity).padding() }
                else if let problem {
                    VStack {
                        Text(problem)
                        if !projects.isEmpty { Text("已保留先前加载的项目").foregroundStyle(muted).font(.footnote) }
                        Button("重试") { Task { await load(failedPage) } }.frame(minHeight: 44)
                    }.padding().frame(maxWidth: .infinity).glass()
                } else if canLoad && page > 0 {
                    Button("加载更多项目 · 已加载 \(projects.count) 项") {
                        Task { await load(page + 1) }
                    }.frame(maxWidth: .infinity, minHeight: 48).glass()
                }
            }.padding(Spacing.page)
        }.scrollDismissesKeyboard(.interactively)
        .foregroundStyle(ink).tint(look.accent)
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .navigationTitle("场馆项目").navigationBarTitleDisplayMode(.inline).toolbar(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                Button {
                    searching.toggle()
                    if !searching { search = "" }
                } label: { Image(systemName: searching ? "xmark" : "magnifyingglass") }
                    .accessibilityLabel(searching ? "关闭搜索" : "搜索运动或场馆")
                Button { Task { await load(1) } } label: { Image(systemName: "arrow.clockwise") }
                    .accessibilityLabel("刷新").disabled(busy)
            }
        }
        .onChange(of: searching) { focused = $0 }
        .task { if page == 0 && problem == nil { await load(1) } }
    }

    private func row(_ project: Project) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                Text(project.name).font(.headline).foregroundStyle(ink)
                if !project.address.isEmpty { Text(project.address).font(.subheadline).foregroundStyle(muted) }
            }.multilineTextAlignment(.leading)
            Spacer()
            Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
        }.padding(Spacing.content).frame(minHeight: 52).contentShape(Rectangle())
            .launcherPanel(18, strong: true, print: false)
    }

    @MainActor private func load(_ next: Int) async {
        guard !busy, next == 1 || (canLoad && next == page + 1) else { return }
        busy = true
        defer { busy = false }
        problem = nil
        do {
            let response = try await session.campus("venueProjects", params: ["page": next])
            try Task.checkCancellation()
            guard let rows = response["data"] as? [[String: Any]] else { throw SessionError("Parse") }
            var old = next == 1 ? [] : projects
            var ids = Set(old.map(\.id))
            let added = try rows.map(Project.init).filter { ids.insert($0.id).inserted }
            old.append(contentsOf: added)
            projects = old
            if next == 1 && !areas.contains(area) { area = "" }
            page = next
            canLoad = !added.isEmpty && rows.count >= 8 && page < 10000
        } catch is CancellationError { return }
        catch {
            failedPage = next
            let issue = error as? SessionError
            problem = issue?.code == "Parse" && issue?.fault == nil ? Fault.campusParse.report() : error.localizedDescription
        }
    }
}
