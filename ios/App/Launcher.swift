import SwiftUI

typealias Day = CampusDay
let ink = Color(red: 0.09, green: 0.13, blue: 0.20)
let muted = Color(red: 0.33, green: 0.39, blue: 0.49)
let rose = Color(red: 0.70, green: 0.21, blue: 0.37)

extension View {
    func glass(_ radius: CGFloat = 23) -> some View {
        modifier(ProfileGlass(radius: radius))
    }
    func swipe(_ move: @escaping (Int) -> Void) -> some View {
        simultaneousGesture(
            DragGesture(minimumDistance: 24).onEnded { drag in
                let t = drag.translation
                if abs(t.width) > max(45, abs(t.height) * 1.5) { move(t.width < 0 ? 1 : -1) }
            })
    }
}

struct SymbolButton: View {
    let symbol: String
    let title: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: symbol).frame(width: 39, height: 39).glass(22)
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }.accessibilityLabel(title)
    }
}

@main
struct Launcher: App {
    var body: some Scene {
        WindowGroup {
            LauncherView().preferredColorScheme(.light).environment(\.locale, Locale(identifier: "zh_CN"))
        }
    }
}

enum Panel: Identifiable {
    case agenda(Int)
    case add, search
    case pending(String)
    var id: String { String(describing: self) }
}

struct LauncherView: View {
    @StateObject private var session = SchoolSession()
    @State private var demo = ProcessInfo.processInfo.arguments.contains("-demo")

    var body: some View {
        Group {
            if demo || session.isLoggedIn || session.offline {
                Dashboard(scope: demo ? "demo" : session.accountScope, demo: $demo)
                    .id(demo ? "demo" : session.accountScope)
            } else if session.restoring {
                ProgressView("正在恢复校园账号")
            } else {
                AccountLoginView(demo: { demo = true })
            }
        }
        .verification(session)
        .environmentObject(session)
        .profileTypography()
        .task { if !demo { await session.restore() } }
        .onChange(of: demo) { value in
            if !value && session.restoring { Task { await session.restore() } }
        }
    }
}

extension View {
    // Verification is also shown inside presented panels. It must not dismiss
    // a pending service request, or its Swift task would be cancelled.
    func verification(_ session: SchoolSession) -> some View {
        overlay {
            if let challenge = session.challenge {
                ZStack {
                    Color.black.opacity(0.28).ignoresSafeArea()
                    AccountChallengeView(challenge: challenge).environmentObject(session)
                        .frame(maxHeight: 420).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 24))
                        .padding(20).id(challenge.id)
                }.accessibilityAddTraits(.isModal)
            }
        }
    }
}

private struct Dashboard: View {
    @EnvironmentObject private var session: SchoolSession
    @StateObject private var campus = CampusStore()
    @StateObject private var model: CalendarModel
    @Binding var demo: Bool
    @State private var tab = 0
    @State private var service: String?
    @State private var panel: Panel?
    @AppStorage("season") private var season = 0
    @Environment(\.scenePhase) private var phase
    private static let tabs = [
        ("首页", "house"), ("课表", "calendar"), ("社区", "bubble.left.and.bubble.right"), ("校园", "square.grid.2x2"),
        ("我的", "person"),
    ]
    init(scope: String, demo: Binding<Bool>) {
        _model = StateObject(wrappedValue: CalendarModel(scope: scope))
        _demo = demo
        #if DEBUG
            let args = ProcessInfo.processInfo.arguments
            if let i = args.firstIndex(of: "-tab"), i + 1 < args.count, let n = Int(args[i + 1]),
                Self.tabs.indices.contains(n)
            {
                _tab = State(initialValue: n)
            } else if args.contains("-showWeek") {
                _tab = State(initialValue: 1)
            }
        #endif
    }
    private var week: Binding<Bool> {
        Binding(
            get: { tab == 1 },
            set: {
                tab = $0 ? 1 : 0
                service = nil
            })
    }
    private var routes: Binding<Panel?> {
        Binding(
            get: { panel },
            set: { route in
                if case .pending(let name) = route {
                    if ["社区", "聊天室", "OpenLife", "我的收藏"].contains(name) {
                        service = name
                        tab = 2
                        return
                    }
                    if ["外观与壁纸", "字体美化", "个人头像", "账号管理", "检查更新"].contains(name) {
                        service = name
                        tab = 4
                        return
                    }
                }
                panel = route
            })
    }
    private func refresh() {
        Task {
            if demo {
                await model.load()
                return
            }
            await session.syncWeek(model.selected, force: true)
            guard session.isLoggedIn else { return }
            for query in [CampusQuery.exams, .homework] {
                _ = try? await campus.load(query, session, interactive: false, force: true)
            }
        }
    }
    @ViewBuilder private var content: some View {
        switch tab {
        case 1: Schedule(panel: routes)
        case 2: CommunityView(initialService: service)
        case 3: CampusView { week.wrappedValue = true }
        case 4: ProfileView(demo: demo, leaveDemo: { demo = false }, initialService: service)
        default: Home(panel: routes, week: week, refresh: refresh)
        }
    }
    private var dock: some View {
        HStack(spacing: 0) {
            ForEach(Self.tabs.indices, id: \.self) { i in
                let active = tab == i
                let item = Self.tabs[i]
                Button {
                    if tab != i {
                        withAnimation(.easeOut(duration: 0.18)) {
                            service = nil
                            tab = i
                        }
                    }
                } label: {
                    VStack(spacing: 4) {
                        Image(systemName: item.1).font(.system(size: i == 2 ? 21 : 18))
                        Text(item.0).font(.system(size: 11, weight: .semibold))
                    }.foregroundStyle(active ? rose : ink)
                        .frame(maxWidth: .infinity).frame(height: 53)
                        .background(active ? Color.pink.opacity(0.16) : .clear, in: Capsule())
                        .contentShape(Rectangle())
                }.accessibilityAddTraits(active ? .isSelected : [])
            }
        }.padding(5).glass(33).buttonStyle(.plain).padding(.horizontal, 16)
    }
    var body: some View {
        VStack(spacing: 12) {
            content.padding(.horizontal, tab == 0 ? 16 : (tab == 1 ? 12 : 0))
                .overlay(alignment: .top) {
                    if model.failed {
                        Button("课表读取失败，点此重试", action: refresh).padding().glass()
                    } else if model.loading {
                        ProgressView()
                    } else if !demo && tab < 2, let status = session.status {
                        Button(status) {
                            if session.offline {
                                tab = 4
                                service = "账号管理"
                            } else {
                                refresh()
                            }
                        }.font(.caption).padding(8).glass()
                    }
                }
            dock
        }
        .padding(.bottom, 4)
        .background { ProfileBackdrop(season: season, week: tab == 1, showScene: tab != 0).ignoresSafeArea() }
        .foregroundStyle(ink).tint(rose)
        .sheet(item: $panel) { route in
            Group {
                if case .pending(let name) = route {
                    CampusView(initialService: name) {
                        panel = nil
                        week.wrappedValue = true
                    }
                } else {
                    AgendaPanel(route: route, week: week).presentationDetents([.medium, .large])
                }
            }.verification(session)
        }
        .environmentObject(model).environmentObject(campus)
        .task(id: session.sessionID) {
            if demo { await model.load() } else { await campus.start(session) }
        }
        .task(id: "\(session.sessionID ?? 0)-\(Day.monday(model.selected))") {
            if !demo && session.isLoggedIn { await session.syncWeek(model.selected) }
        }
        .onReceive(session.$lessons) { if !demo { model.rawLessons = $0 } }
        .onReceive(session.$terms) { if !demo { model.terms = $0 } }
        .onReceive(campus.$agenda) { if !demo { model.schoolReminders = $0 } }
        .onChange(of: phase) { value in
            if value == .active {
                let now = Day.index(Date())
                if model.selected == model.today { model.selected = now }
                model.today = now
            }
        }
    }
}

struct SceneBackdrop: View {
    let season: Int
    let week: Bool
    var showScene = true
    var body: some View {
        GeometryReader { g in
            let sky = [Color.pink, .mint, .orange, .blue][min(3, max(0, season))]
            ZStack(alignment: .bottom) {
                Color.white
                LinearGradient(
                    colors: [sky.opacity(0.12), sky.opacity(0.065), sky.opacity(0.16)], startPoint: .topTrailing,
                    endPoint: .bottomLeading)
                RadialGradient(
                    colors: [sky.opacity(0.23), .clear], center: .topTrailing, startRadius: 0,
                    endRadius: g.size.width)
                if showScene, let path = Bundle.main.path(forResource: "scene_\(season)", ofType: "webp"),
                    let image = UIImage(contentsOfFile: path)
                {
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(width: g.size.width, height: g.size.height * 0.24).clipped().blur(radius: 2.2)
                        .mask(
                            LinearGradient(
                                stops: [
                                    .init(color: .clear, location: 0), .init(color: .black, location: 0.2),
                                    .init(color: .black, location: 0.72), .init(color: .clear, location: 1),
                                ], startPoint: .top, endPoint: .bottom)
                        )
                        .opacity(week ? 0.36 : 0.94).padding(.bottom, g.size.height * 0.105)
                }
            }
        }
    }
}
