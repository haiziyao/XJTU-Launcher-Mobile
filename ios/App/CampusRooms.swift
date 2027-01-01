import SwiftUI

struct CampusRooms: View {
    @Binding var mapReady: Bool
    let closeShortcut: (() -> Void)?
    @Environment(\.dismiss) private var dismiss
    @State private var mapFailed = false
    private var viewer: URL? {
        mapFailed ? nil : Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "room-plugin")
    }
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var calendar: CalendarModel
    @EnvironmentObject private var store: CampusStore
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    @ScaledMetric(relativeTo: .footnote) private var hintHeight: CGFloat = 20
    @State private var options: CampusOptions?
    @State private var error: String?
    @State private var reload = 0
    @State private var campus = ""
    @State private var building = ""
    @State private var manual: Int?
    @State private var day = Day.index(Date())
    @State private var plan: TeachingDay?
    @State private var unavailable = false

    private var key: String { "room-locations." + session.accountScope }
    private var start: Int? { manual ?? (plan?.date == Day.iso(day) ? plan?.roomStart : nil) }
    private var ended: Bool {
        day == Day.index(Date()) && plan?.date == Day.iso(day) && plan?.periods.isEmpty == false && start == nil
    }
    private var hint: String {
        if manual != nil { return "已手动选择节次。" }
        if unavailable { return "作息暂不可用，请选择节次。" }
        if ended { return "今日常规课时已结束。" }
        guard let start else { return plan == nil ? "正在读取作息…" : "请选择节次。" }
        if day != Day.index(Date()) { return "未来日期从第 1–2 节开始。" }
        return "按当前作息推荐第 \(start)–\(start + 1) 节。"
    }

    var body: some View {
        Group {
            if let options, let viewer, let login = session.sessionID {
                AgendaClock(transitions: []) { now in
                    let today = Day.index(Date(timeIntervalSince1970: Double(now) / 1000))
                    let lessons = calendar.accountScope == session.accountScope ? calendar.lessons[today] ?? [] : []
                    let timetable = TeachingRequest(day: today, lessons: lessons.filter {
                        $0.start > 0 && $0.start <= $0.end && $0.end <= 16
                    })
                    RoomMapView(file: viewer, options: options, session: session, login: login, store: store,
                                now: now, timetable: timetable, preferenceKey: key, close: {
                        if let closeShortcut { closeShortcut() } else { dismiss() }
                    }, failed: { mapReady = false; mapFailed = true })
                    .onAppear { mapReady = true }
                }
            } else if let options {
                AgendaClock(transitions: []) { now in
                    let today = Day.index(Date(timeIntervalSince1970: Double(now) / 1000))
                    Group {
                        if window.landscape {
                            SplitPanes(0.46) {
                                filters(options, today)
                            } second: {
                                results(options)
                            }
                        } else {
                            GeometryReader { proxy in
                                VStack(spacing: 8) {
                                    filters(options, today)
                                        .frame(height: min(232 + (ended ? max(36, hintHeight) : hintHeight),
                                                           proxy.size.height * 0.6))
                                    results(options).frame(maxHeight: .infinity, alignment: .top)
                                }
                            }
                        }
                    }.task(id: [day, Int(now / 60_000)]) {
                        if day < today || day >= today + 7 { selectDay(today); return }
                        do {
                            let next = try await TeachingRequest(day: day).read()
                            guard !Task.isCancelled, next.date == Day.iso(day) else { return }
                            plan = next
                            unavailable = false
                        } catch {
                            if !Task.isCancelled { plan = nil; unavailable = true }
                        }
                    }
                }
            } else if let error {
                VStack {
                    Text(error)
                    Button("重试") { reload += 1 }
                }
            } else {
                ProgressView("正在获取教室选项")
            }
        }.padding(viewer != nil && options != nil ? 0 : 10).task(id: reload) { await loadOptions() }
    }

    private func selectDay(_ next: Int) {
        guard day != next else { return }
        day = next
        manual = nil
        plan = nil
        unavailable = false
    }

    private func filters(_ options: CampusOptions, _ today: Int) -> some View {
        let dates = (0..<7).map { index in
            let prefix = index == 0 ? "今天 " : index == 1 ? "明天 " : ""
            return CampusChoice(id: String(today + index), name: prefix + Day.label(today + index))
        }
        let pairs = stride(from: 1, through: 15, by: 2).map { CampusChoice(id: String($0), name: "\($0)–\($0+1)") }
        let buildings = options.buildings.filter { $0.campus == nil || $0.campus == campus }
        return ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                chips("日期", dates, String(day)) { if let index = Int($0) { selectDay(index) } }
                chips("节次", pairs, start.map(String.init) ?? "") { manual = Int($0) }
                HStack {
                    Text(hint).font(.footnote).foregroundStyle(muted)
                    if ended { Button("查明天") { selectDay(today + 1) }.font(.subheadline.weight(.medium)) }
                }.padding(.horizontal, 3)
                chips("校区", options.campuses, campus) {
                    if $0 != campus { campus = $0; building = "" }
                }
                if buildings.isEmpty { Text("该校区暂无可用楼宇").font(.footnote).foregroundStyle(muted) }
                else { chips("楼宇", buildings, building) { building = $0 } }
            }.padding(12)
        }.launcherPanel(20, strong: true, print: false)
    }

    private func chips(_ title: String, _ choices: [CampusChoice], _ id: String,
                       select: @escaping (String) -> Void) -> some View {
        HStack(spacing: 7) {
            Text(title).font(.subheadline.weight(.medium)).fixedSize()
            ScrollViewReader { scroll in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 5) {
                        ForEach(choices) { choice in
                            Button { select(choice.id) } label: {
                                Text(choice.name).font(.subheadline.weight(.medium)).fixedSize()
                                    .padding(.horizontal, 12).frame(minHeight: 36)
                                    .foregroundStyle(choice.id == id ? .white : ink)
                                    .background(choice.id == id ? look.accent : look.accent.opacity(0.06), in: Capsule())
                                    .frame(minHeight: 44).contentShape(Rectangle())
                            }.id(choice.id).accessibilityAddTraits(choice.id == id ? .isSelected : [])
                        }
                    }
                }.onAppear { scroll.scrollTo(id, anchor: .center) }
                    .onChange(of: id) { scroll.scrollTo($0, anchor: .center) }
            }
        }
    }

    @ViewBuilder private func results(_ options: CampusOptions) -> some View {
        if let start, options.valid(campus, building),
            let location = options.buildings.first(where: { $0.id == building && ($0.campus == nil || $0.campus == campus) }) {
            let request = CampusQuery.rooms(campus, building, Day.iso(day), start)
            let pair = [campus, building]
            let scope = key
            CampusRows(query: request, roomTitle: "\(location.name) · 第 \(start)–\(start+1) 节") { page in
                guard key == scope, session.account != nil, session.isLoggedIn,
                      pair == [campus, building], location.campus == pair[0] || !page.rows.isEmpty else { return }
                UserDefaults.standard.set(pair, forKey: scope)
            }.id(request)
        } else {
            Text(ended ? "今天的课时已结束，也可以手动选择其他节次。" : building.isEmpty ? "请选择楼宇" : hint)
                .foregroundStyle(muted).padding(18).frame(maxWidth: .infinity).glass()
        }
    }

    private func loadOptions() async {
        error = nil
        do {
            let page = try await store.load(.roomOptions, session, force: reload > 0)
            guard !Task.isCancelled else { return }
            guard let choices = page.options, let first = choices.campuses.first, !choices.buildings.isEmpty else {
                error = "暂无教室选项"
                return
            }
            let saved = UserDefaults.standard.stringArray(forKey: key)
            let pair = choices.preferred(saved)
            if saved != nil && pair == nil { UserDefaults.standard.removeObject(forKey: key) }
            campus = pair?.campus ?? first.id
            building = pair?.building ?? ""
            options = choices
        } catch {
            if !Task.isCancelled { self.error = error.localizedDescription }
        }
    }
}
