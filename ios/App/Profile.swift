import SwiftUI

struct ProfileView: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    @AppStorage("season") private var season = -2
    @AppStorage("profile.glass") private var glass = false
    @AppStorage("profile.wall.custom") private var wallpaper = false
    @State private var route: String?
    @State private var confirming = false
    let demo: Bool
    let leaveDemo: () -> Void
    var initialService: String? = nil
    var closeShortcut: (() -> Void)? = nil
    @Environment(\.launcherWindow) private var window
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var owner: String {
        demo ? "offline" : session.accountScope
    }
    private var displayName: String {
        if demo { return "离线体验" }
        guard let name = session.account else { return "登录校园账号" }
        return name.count < 5 ? "校园账号" : "\(name.prefix(2))•••\(name.suffix(2))"
    }
    private var status: String {
        if demo { return "示例课表 · 返回登录" }
        if session.offline { return session.busy ? "正在恢复登录" : "离线 · 本机课表" }
        return session.isLoggedIn ? "已登录 · 管理账号" : "登录后同步课表"
    }
    private var theme: String {
        let id = ProfileSeason.resolved(season)
        let material = glass ? "玻璃镜面" : "默认"
        let name = wallpaper ? "自选壁纸" : (id < 0 ? "纯色" : ["春日樱花", "盛夏绿荫", "金秋梧桐", "冬日初雪"][id])
        return material + " · " + name
    }

    var body: some View {
        VStack(alignment: .leading, spacing: window.landscape ? 6 : 14) {
            if route != "校园登录" {
                header
            }
            if route == "校园登录" {
                AccountLoginView(close: { route = "账号管理" })
            } else if route == "关于与反馈" {
                AboutView()
            } else if route == nil && window.landscape {
                SplitPanes(0.42) {
                    GeometryReader { area in
                        ScrollView {
                            landscapeIdentity.frame(minHeight: area.size.height)
                        }.glass()
                    }
                } second: {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 8) { settings }
                    }
                }
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: route == nil ? Spacing.related : Spacing.page) {
                        switch route {
                        case "外观与壁纸": ProfileAppearance()
                        case "字体美化": ProfileFonts()
                        case "个人头像": ProfileAvatar(owner: owner, editing: true).id(owner)
                        case "账号管理": accountCard
                        case "检查更新": ProfileUpdates()
                        default: main
                        }
                    }.padding(.bottom, Spacing.page)
                }.scrollIndicators(.hidden)
            }
        }
        .preference(key: SecondaryRoute.self, value: route != nil)
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.22), value: route)
        .onAppear { route = initialService }
        .onChange(of: initialService) { route = $0 }
        .onChange(of: session.sessionID) { _ in
            if session.isLoggedIn && !session.offline { route = nil }
        }
        .alert("退出当前账号？", isPresented: $confirming) {
            Button("取消", role: .cancel) {}
            Button("确认退出", role: .destructive) { Task { await session.logout() } }
        } message: {
            Text("将清除保存的登录信息和课表缓存，保留本机头像和外观设置。")
        }
    }

    private var header: some View {
            HStack {
                if route != nil {
                    SymbolButton(symbol: "chevron.left", title: "返回") {
                        if let closeShortcut, initialService == route { closeShortcut() } else { route = nil }
                    }
                }
                if window.landscape {
                    Text(route ?? "我的").font(.title2.bold()).foregroundStyle(look.heading)
                        .frame(minHeight: 44)
                } else {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(route ?? "我的").profileTitle()
                        if route != "关于与反馈" {
                            Text(route == nil ? "XJTU Launcher" : theme).font(.footnote).foregroundStyle(look.caption)
                        }
                    }
                }
                Spacer()
            }.padding(.horizontal, 4)
    }

    @ViewBuilder private var main: some View {
        identity
        settings
        if demo {
            Button("返回校园登录", action: leaveDemo)
                .foregroundStyle(.white).buttonStyle(.borderedProminent).frame(maxWidth: .infinity)
        }
    }

    private var landscapeIdentity: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                ProfileAvatar(owner: owner, editing: false).id(owner)
                Spacer(minLength: 0)
                Button("更换头像") { route = "个人头像" }
                    .font(.subheadline).foregroundStyle(look.accent).frame(minHeight: 44)
            }
            VStack(alignment: .leading, spacing: 5) {
                Text(displayName).font(.headline).accessibilityIdentifier("profile.name")
                Text(status).font(.subheadline).foregroundStyle(muted)
                    .accessibilityIdentifier("profile.status")
            }.fixedSize(horizontal: false, vertical: true)
            Button {
                if demo { leaveDemo() }
                else { route = session.isLoggedIn ? "账号管理" : "校园登录" }
            } label: {
                Text(demo ? "返回校园登录" : session.isLoggedIn ? "管理账号" :
                        session.offline ? "重新登录" : "校园登录")
                    .font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 32)
            }.buttonStyle(.borderedProminent).foregroundStyle(.white).disabled(session.busy)
        }.padding(16).frame(maxWidth: .infinity, alignment: .leading)
    }

    private var identity: some View {
        HStack(spacing: 12) {
            Button {
                route = "账号管理"
            } label: {
                HStack(spacing: 12) {
                    ProfileAvatar(owner: owner, editing: false).id(owner)
                    VStack(alignment: .leading, spacing: 6) {
                        Text(displayName).font(.headline)
                        Text(status).font(.caption).foregroundStyle(muted)
                    }
                    Spacer(minLength: 0)
                }.contentShape(Rectangle())
            }
            Button("更换头像") { route = "个人头像" }.font(.subheadline).foregroundStyle(look.accent)
        }.padding(16).glass()
    }

    @ViewBuilder private var settings: some View {
        Text("个性化").font(.headline).foregroundStyle(look.heading).padding(.top, window.landscape ? 0 : Spacing.page)
        VStack(spacing: 0) {
            link("photo", "外观与壁纸", theme)
            Divider().padding(.leading, 58)
            link("textformat", "字体美化", "字体、字号与字重")
            Divider().padding(.leading, 58)
            link("person", "个人头像", "本地照片或文字头像")
        }.glass()
        Text("应用").font(.headline).foregroundStyle(look.heading).padding(.top, Spacing.page)
        VStack(spacing: 0) {
            link("person.crop.circle", "账号管理", "身份与登录方式")
            Divider().padding(.leading, 58)
            link("arrow.down.circle", "检查更新", "当前版本 \(ProfileUpdates.version)")
            Divider().padding(.leading, 58)
            link("info.circle", "关于与反馈", "版本、隐私与开源许可")
        }.glass()
    }

    private func link(_ icon: String, _ title: String, _ detail: String) -> some View {
        Button {
            route = title
        } label: {
            HStack(spacing: 12) {
                Image(systemName: icon).foregroundStyle(look.accent).frame(width: 32, height: 32).glass(12)
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.body.weight(.medium))
                    Text(detail).font(.caption).foregroundStyle(muted)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
            }.padding(.horizontal, 16).padding(.vertical, 13).contentShape(Rectangle())
        }.accessibilityIdentifier(title)
    }

    private var accountCard: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(displayName).font(.headline)
            if demo {
                Text("离线体验使用示例数据。")
                Button("返回校园登录", action: leaveDemo).foregroundStyle(.white).buttonStyle(.borderedProminent)
            } else {
                Text(session.offline ? (session.error ?? status) : status).foregroundStyle(muted)
                LabeledContent("教务身份", value: session.postgraduate ? "研究生" : "本科生")
                LabeledContent(
                    "访问通道", value: ["auto": "自动", "direct": "直连", "webvpn": "WebVPN"][session.policy] ?? "自动")
                LabeledContent("记住登录信息", value: session.remember ? "开启" : "关闭")
                if session.offline || !session.isLoggedIn {
                    Button("重新登录") { route = "校园登录" }.foregroundStyle(.white).buttonStyle(.borderedProminent).disabled(session.busy)
                }
                Button("退出当前账号", role: .destructive) { confirming = true }
                    .buttonStyle(.bordered).disabled(session.busy)
            }
        }.padding(18).frame(maxWidth: .infinity, alignment: .leading).glass()
    }
}

private struct ProfileUpdates: View {
    @Environment(\.launcherLook) private var look
    private struct Release: Decodable {
        let versionName: String
        let versionCode: Int
        let notes: String
        let infoURL: URL?
    }
    static var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "–"
    }
    private var build: Int {
        Int(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0
    }
    @State private var release: Release?
    @State private var failed = false
    @State private var reload = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("当前版本 \(Self.version) (\(build))").font(.headline)
            if let release {
                Text(release.versionCode > build ? "发现新版本 \(release.versionName)" : "已是最新版本")
                Text(verbatim: release.notes).font(.subheadline).foregroundStyle(muted)
            } else if failed {
                Text(Fault.update.message)
                Button("重试") { reload += 1 }.buttonStyle(.bordered)
            } else {
                ProgressView("正在检查更新…")
            }
            if let url = release?.infoURL, url.scheme == "https", url.host == "xjtu-launcher.cn",
                url.path == "/ios/" || url.path == "/ios"
            {
                Link("查看官网安装说明", destination: url).foregroundStyle(look.accent)
            } else {
                Link("查看官网安装说明", destination: URL(string: "https://xjtu-launcher.cn/ios/")!)
                Text("此测试包需自行签名，不能直接安装或覆盖升级。").font(.footnote).foregroundStyle(muted)
            }
        }.padding(18).frame(maxWidth: .infinity, alignment: .leading).glass()
            .task(id: reload) {
                failed = false
                do {
                    let url = URL(string: "https://xjtu-launcher.cn/mobile/ios/preview/latest.json")!
                    let (data, response) = try await URLSession.shared.data(
                        for: URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12))
                    guard let http = response as? HTTPURLResponse, http.statusCode == 200,
                        http.url?.host == url.host,
                        http.url?.scheme == "https", data.count < 131072
                    else { throw URLError(.badServerResponse) }
                    let manifest = try JSONDecoder().decode(Release.self, from: data)
                    try Task.checkCancellation()
                    release = manifest
                } catch {
                    if !Task.isCancelled { failed = true; Fault.update.report() }
                }
            }
    }
}
