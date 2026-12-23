import SwiftUI

struct CampusView: View {
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var store: CampusStore
    @Environment(\.dismiss) private var dismiss
    @AppStorage("season") private var season = 0
    @State private var searching: Bool
    @State private var search = ""
    private let initialService: String?
    private let openWeek: () -> Void

    init(initialService: String? = nil, openWeek: @escaping () -> Void = {}) {
        self.initialService = initialService
        self.openWeek = openWeek
        _searching = State(initialValue: initialService == "搜索")
    }

    var body: some View {
        NavigationStack {
            Group {
                if let name = initialService, let item = CampusService(rawValue: name == "思源学堂" ? "作业" : name) {
                    destination(item)
                } else {
                    catalog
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
    }

    private var catalog: some View {
        ScrollView {
            VStack(spacing: 16) {
                HStack {
                    if searching {
                        TextField("搜索成绩、教室、思源学堂…", text: $search)
                            .padding().glass(16)
                        Button("取消") {
                            search = ""
                            searching = false
                        }
                    } else {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("校园").profileTitle()
                            Text("学习与生活服务").font(.subheadline)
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
                    }.padding(.vertical, 15).glass()
                }
                let options = CampusService.allCases.filter { item in
                    searching
                        ? (search.isEmpty || (item.rawValue + item.hint).localizedCaseInsensitiveContains(search))
                        : !CampusService.allCases.prefix(4).contains(item)
                }
                Text(searching ? (options.isEmpty ? "未找到相关服务" : "搜索服务") : "常用工具")
                    .font(.headline).frame(maxWidth: .infinity, alignment: .leading)
                VStack(spacing: 0) {
                    ForEach(options) { item in
                        link(item, compact: false)
                        if item != options.last { Divider().padding(.leading, 60) }
                    }
                }.glass()
            }.padding(4)
        }
        .background { ProfileBackdrop(season: season, week: true).ignoresSafeArea() }
        .toolbar(initialService == nil ? .hidden : .visible, for: .navigationBar)
        .task(id: session.sessionID) {
            if initialService == nil {
                try? await Task.sleep(for: .milliseconds(450))
                await store.prefetch([.grades, .notices("dean")], session)
            }
        }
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
            NavigationLink {
                destination(item)
            } label: {
                label(item, compact: compact)
            }
        }
    }

    private func label(_ item: CampusService, compact: Bool) -> some View {
        let size: CGFloat = compact ? 46 : 36
        let icon = Image(systemName: item.symbol).foregroundStyle(rose).font(.title3)
            .frame(width: size, height: size).glass(14)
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
                case .library: LibraryView()
                case .rooms: CampusRooms()
                case .notices: CampusNotices()
                case .grades: CampusRows(query: .grades)
                case .exams: CampusRows(query: .exams)
                case .homework: CampusRows(query: .homework)
                case .wallet: CampusRows(query: .wallet)
                case .timetable: Button("查看周课表", action: openWeek)
                }
            }
        }.frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { ProfileBackdrop(season: season, week: true).ignoresSafeArea() }
            .navigationTitle(service.rawValue).navigationBarTitleDisplayMode(.inline)
            .toolbar(.visible, for: .navigationBar)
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
            }.pickerStyle(.segmented)
            CampusRows(query: .notices(channel)).id(channel)
        }.padding(.horizontal, 8)
    }
}

private struct CampusRooms: View {
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var store: CampusStore
    @State private var options: CampusOptions?
    @State private var error: String?
    @State private var reload = 0
    @State private var campus = ""
    @State private var building = ""
    @State private var start = 1
    @State private var day = CampusDay.index(Date())

    var body: some View {
        VStack {
            if let options {
                HStack {
                    Picker("日期", selection: $day) {
                        let today = CampusDay.index(Date())
                        ForEach(today..<(today + 7), id: \.self) { i in
                            Text(i == today ? "今天" : CampusDay.label(i)).tag(i)
                        }
                    }
                    Picker("节次", selection: $start) {
                        ForEach([1, 3, 5, 7, 9], id: \.self) { i in Text("第 \(i)–\(i+1) 节").tag(i) }
                    }
                }
                HStack {
                    Picker("校区", selection: $campus) {
                        ForEach(options.campuses) { Text($0.name).tag($0.id) }
                    }
                    Picker("楼宇", selection: $building) {
                        ForEach(options.buildings) { Text($0.name).tag($0.id) }
                    }
                }
                let date = CampusPage.formatter("yyyy-MM-dd").string(from: CampusDay.date(day))
                let query = CampusQuery.rooms(campus, building, date, start)
                CampusRows(query: query).id(query)
            } else if let error {
                Text(error)
                Button("重试") { reload += 1 }
            } else {
                ProgressView("正在获取教室选项")
            }
        }.task(id: reload) {
            error = nil
            do {
                let page = try await store.load(.roomOptions, session, force: reload > 0)
                guard let choices = page.options,
                    let location = choices.campuses.first(where: { ["兴庆校区", "兴庆"].contains($0.name) })
                        ?? choices.campuses.first,
                    let block = choices.buildings.first(where: { $0.name == "主楼A" }) ?? choices.buildings.first
                else {
                    error = "暂无教室选项"
                    return
                }
                if let saved = store.roomLocation,
                    choices.campuses.contains(where: { $0.id == saved.campus }),
                    choices.buildings.contains(where: { $0.id == saved.building })
                {
                    campus = saved.campus
                    building = saved.building
                } else {
                    campus = location.id
                    building = block.id
                }
                options = choices
            } catch {
                if !Task.isCancelled { self.error = error.localizedDescription }
            }
        }
    }
}

private struct CampusRows: View {
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var store: CampusStore
    let query: CampusQuery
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
                if let summary = page.summary {
                    Text(summary).font(.title2.bold())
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
                        if rows.isEmpty { Text("暂无记录").padding() }
                        ForEach(rows) { row in
                            if let url = row.url {
                                Link(destination: url) { label(row) }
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

    private func label(_ row: CampusRecord) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                Text(row.title).font(.headline)
                if !row.detail.isEmpty { Text(row.detail).font(.footnote).foregroundStyle(muted) }
            }
            Spacer()
            if !row.value.isEmpty { Text(row.value).bold().foregroundStyle(rose) }
            if !row.fields.isEmpty || row.url != nil {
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
            if let term, !result.rows.contains(where: { $0.term == term }) { self.term = nil }
            page = result
            if result.partialWallet { error = "部分校园卡数据暂不可用" }
        } catch {
            guard !Task.isCancelled else { return }
            if !session.isLoggedIn || page?.day != CampusDay.index(Date()) { page = nil }
            self.error = error.localizedDescription
        }
    }
}
