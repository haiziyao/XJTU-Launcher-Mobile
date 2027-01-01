import SwiftUI
import Network

// One observer for the shared Rust runtime. An initial path is not a network switch.
private final class CampusNetwork: Sendable {
    private let monitor = NWPathMonitor()
    init() {
        monitor.pathUpdateHandler = { [weak self] path in
            Task { @MainActor in self?.observe(path) }
        }
        monitor.start(queue: DispatchQueue(label: "cn.xjtu.launcher.path"))
    }
    @MainActor private var previous: NWPath?
    @MainActor private func observe(_ path: NWPath) {
        defer { previous = path }
        guard let previous, previous != path else { return }
        Task { _ = try? await mobileRequest(json: #"{"op":"networkChanged"}"#) }
    }
    deinit { monitor.cancel() }
}

typealias Day = CampusDay
let ink = Color(red: 0.09, green: 0.13, blue: 0.20)
let muted = Color(red: 0.33, green: 0.39, blue: 0.49)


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
            Image(systemName: symbol).font(.system(size: 17, weight: .semibold)).frame(width: 44, height: 44).launcherPanel(22, pill: true)
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }.accessibilityLabel(title)
    }
}

@main
struct Launcher: App {
    private let network = CampusNetwork()
    var body: some Scene {
        WindowGroup {
            LauncherView().modifier(WindowReader()).modifier(LauncherTheme()).preferredColorScheme(.light).environment(\.locale, Locale(identifier: "zh_CN"))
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
    #if LAUNCHER_UI_TESTS
        @StateObject private var session = SchoolSession.offlineUITests()
    #else
        @StateObject private var session = SchoolSession(feedback: .shared)
    #endif
    @ObservedObject private var feedback = Feedback.shared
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
        .alert("允许自动上报技术问题？", isPresented: $feedback.prompt) {
            Button("不允许", role: .cancel) { feedback.decide(false) }
            Button("允许") { feedback.decide(true) }
        } message: {
            Text("仅向交大 Launcher 官网发送技术错误码和应用版本，不含账号、密码、验证码或页面内容。反馈保留 12 个月，可随时在「我的」关闭。")
        }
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
        allowsHitTesting(session.challenge == nil).accessibilityHidden(session.challenge != nil).overlay {
            if let challenge = session.challenge {
                ZStack {
                    Color.black.opacity(0.28).ignoresSafeArea()
                    AccountChallengeView(challenge: challenge).environmentObject(session)
                        .frame(maxWidth: .infinity).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 24))
                        .frame(maxWidth: 760, maxHeight: 420).padding(12).id(challenge.id)
                }.accessibilityAddTraits(.isModal)
            }
        }
    }
}

private struct Dashboard: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    @StateObject private var campus = CampusStore()
    @StateObject private var model: CalendarModel
    @Binding var demo: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var tab = 0
    @State private var service: String?
    @State private var panel: Panel?
    @State private var tool: Panel?
    @State private var secondary = false
    @Environment(\.launcherWindow) private var window
    private struct BellKey: Equatable {
        let day: Int
        let lessons: [DemoLesson]
        let active: Bool
    }
    @AppStorage("season") private var season = -2
    @Environment(\.scenePhase) private var phase
    private static let tabs = [
        ("首页", "sun.max"), ("课表", "calendar"), ("社区", "bubble.left.and.bubble.right"), ("校园", "square.grid.2x2"),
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
                    if name == "社区" {
                        service = name
                        tab = 2
                        return
                    }
                    tool = route
                    return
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
        case 1:
            GeometryReader { bounds in
                Schedule(panel: routes)
                    .padding(.horizontal, bounds.size.width < 360 ? Spacing.related : Spacing.content)
            }
        case 2: CommunityView(initialService: service)
        case 3: CampusView { week.wrappedValue = true }
        case 4: ProfileView(demo: demo, leaveDemo: { demo = false }, initialService: service)
        default: Home(panel: routes, week: week, refresh: refresh)
        }
    }
    private var dock: some View {
        HStack(spacing: 0) {
            ForEach(Self.tabs.indices, id: \.self) { i in
                let item = Self.tabs[i]
                Button {
                    guard tab != i else { return }
                    service = nil
                    tab = i
                } label: {
                    VStack(spacing: 3) {
                        Image(systemName: item.1).font(.system(size: i == 2 ? 23 : 20, weight: .medium))
                            .frame(height: 25)
                        Text(item.0).font(.system(size: 12, weight: .medium))
                    }.foregroundStyle(tab == i ? look.accent : ink)
                        .frame(maxWidth: .infinity).frame(height: 56).contentShape(Capsule())
                }.accessibilityIdentifier("launcher.tab.\(i)").accessibilityAddTraits(tab == i ? .isSelected : [])
            }
        }.background {
            GeometryReader { g in
                let cell = g.size.width / CGFloat(Self.tabs.count)
                Color.clear.frame(width: cell, height: 56).launcherPanel(28, pill: true)
                    .offset(x: cell * CGFloat(tab))
                    .animation(reduceMotion ? nil : .interpolatingSpring(stiffness: 550, damping: 38.5), value: tab)
            }.allowsHitTesting(false)
        }.padding(5).launcherPanel(33, print: false).buttonStyle(LauncherPress(scale: 0.95, radius: 28))
            .padding(.horizontal, 15)
    }

    private var rail: some View {
        let expanded = window.tablet
        return ViewThatFits(in: .vertical) {
            railItems(expanded)
            ScrollView { railItems(expanded) }.scrollIndicators(.hidden)
        }.frame(width: expanded ? 134 : 55)
            .frame(maxHeight: expanded ? .infinity : nil, alignment: .top)
            .launcherPanel(26, print: false).padding(.leading, 8)
    }

    private func railItems(_ expanded: Bool) -> some View {
        VStack(spacing: expanded ? 9 : 3) {
            if expanded { Text("Launcher").font(.headline).padding(.vertical, 15) }
            ForEach(Self.tabs.indices, id: \.self) { i in
                let title = i == 0 ? "今天" : Self.tabs[i].0
                Button {
                    guard tab != i else { return }
                    service = nil
                    tab = i
                } label: {
                    let layout = expanded ? AnyLayout(HStackLayout(spacing: 12)) : AnyLayout(VStackLayout(spacing: 2))
                    layout {
                        Image(systemName: Self.tabs[i].1).font(.system(size: 19, weight: .medium)).frame(height: 22)
                        Text(title).font(.system(size: expanded ? 15 : 11, weight: .semibold)).lineLimit(1)
                    }.frame(maxWidth: .infinity).frame(minHeight: expanded ? 54 : 44)
                        .foregroundStyle(tab == i ? look.accent : ink)
                        .background(tab == i ? look.accent.opacity(0.14) : .clear, in: Capsule())
                        .contentShape(Capsule())
                }.accessibilityIdentifier("launcher.tab.\(i)").accessibilityAddTraits(tab == i ? .isSelected : [])
            }
        }.padding(expanded ? 10 : 4).buttonStyle(LauncherPress(scale: 0.95, radius: 22))
    }

    @ViewBuilder private func shortcut(_ name: String) -> some View {
        if ["外观与壁纸","字体美化","个人头像","账号管理","检查更新"].contains(name) {
            ProfileView(demo: demo, leaveDemo: { tool = nil; demo = false }, initialService: name,
                        closeShortcut: { tool = nil }).padding(.horizontal, 16).padding(.top, 12)
        } else if ["聊天室","OpenLife","我的收藏"].contains(name) {
            CommunityView(initialService: name, closeShortcut: { tool = nil })
        } else {
            CampusView(initialService: name) {
                tool = nil
                week.wrappedValue = true
            }
        }
    }

    var body: some View {
        HStack(spacing: 0) {
            if window.landscape && !secondary { rail }
            VStack(spacing: window.landscape ? 4 : 9) {
                if tab == 0 && !demo, let status = session.status {
                    Button(status) {
                        if session.offline {
                            tab = 4
                            service = "账号管理"
                        } else { refresh() }
                    }.font(.caption).padding(6).glass().lineLimit(2)
                }
                ZStack {
                    content.padding(.horizontal, tab == 1 || tab == 3 ? 0 : (window.landscape ? 12 : Spacing.page))
                        .padding(.top, tab == 3 ? 0 : window.landscape ? 4 : 10)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .id(tab).transition(.opacity)
                }
                .onPreferenceChange(SecondaryRoute.self) { secondary = $0 }
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.22), value: tab)
                .overlay(alignment: .top) {
                    if tab < 2 && model.failed {
                        Button("课表读取失败，点此重试", action: refresh).padding().glass()
                    } else if tab < 2 && model.loading { ProgressView() }
                }
                if !window.landscape && !secondary { dock }
            }
        }
        .padding(.bottom, 4)
        .background { ProfileBackdrop(season: season, week: tab == 1, showScene: tab != 0).ignoresSafeArea() }
        .foregroundStyle(ink).tint(look.accent).buttonStyle(LauncherPress()).modifier(LauncherTouches(enabled: !secondary))
        .onChange(of: tab) { if $0 == 0 { model.returnHome() } }
        .accessibilityHidden(tool != nil || panel != nil)
        .fullScreenCover(item: $tool, onDismiss: {
            if tab == 0 { model.returnHome() }
        }) { route in
            if case .pending(let name) = route {
                shortcut(name)
                    .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
                    .verification(session).tint(look.accent)
            }
        }
        .sheet(item: $panel) { route in
            AgendaPanel(route: route, week: week).presentationDetents([.medium, .large])
                .verification(session).tint(look.accent)
        }
        .task(id: BellKey(day: model.selected, lessons: model.lessons[model.selected] ?? [], active: phase == .active)) {
            if phase == .active { await model.updateBells() }
        }
        .environmentObject(model).environmentObject(campus)
        .task(id: session.sessionID) {
            if demo { await model.load() } else { await campus.start(session) }
        }
        .task(id: "\(session.sessionID ?? 0)-\(Day.monday(model.selected))") {
            if !demo && session.isLoggedIn { await session.syncWeek(model.selected) }
        }
        .onReceive(session.$lessons) { if !demo { model.rawLessons = $0 } }
        .task(id: model.today) {
            // The campus midnight can differ from the device's local midnight.
            let tomorrow = Day.date(Day.index(Date()) + 1)
            do { try await Task.sleep(for: .seconds(max(1, tomorrow.timeIntervalSinceNow))) }
            catch { return }
            model.updateToday(CalendarModel.currentDay(model.accountScope), home: tab == 0)
        }
        .onReceive(session.$terms) { if !demo { model.terms = $0 } }
        .onReceive(campus.$agenda) { if !demo { model.schoolReminders = $0 } }
        .onChange(of: phase) { value in
            if value == .active {
                model.updateToday(CalendarModel.currentDay(model.accountScope), home: tab == 0)
            }
        }
    }
}

struct SceneBackdrop: View {
    @Environment(\.launcherLook) private var palette
    let season: Int
    let week: Bool
    var showScene = true
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .bottom) {
                Color.white
                LinearGradient(colors: palette.glass
                    ? [palette.sky, palette.petal.opacity(0.65), palette.accent.opacity(0.08), palette.sky]
                    : [palette.sky, .white, palette.sky],
                    startPoint: .topLeading, endPoint: .bottomTrailing)
                if showScene, week, let image = UIImage(named: "scene_\(season).webp")
                {
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(width: g.size.width, height: g.size.height * 0.5).clipped()
                        .mask(
                            LinearGradient(
                                stops: [
                                    .init(color: .clear, location: 0), .init(color: .black, location: 0.2),
                                    .init(color: .black, location: 0.72), .init(color: .clear, location: 1),
                                ], startPoint: .top, endPoint: .bottom)
                        )
                        .opacity(0.52).padding(.bottom, g.size.height * 0.04)
                }
            }
        }
    }
}
