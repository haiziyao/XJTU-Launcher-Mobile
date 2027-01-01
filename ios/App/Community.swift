import SwiftUI
import UniformTypeIdentifiers

private enum CommunityRoute: Equatable {
    case chat(String)
    case life(String)

    var host: String {
        if case .chat = self { return "chat.hub.xjtu.cn" }
        return "openlife.hub.xjtu.cn"
    }

    var path: String {
        switch self {
        case .chat(let id): return "/?channel=" + id
        case .life("saved"): return "/?saved=1"
        case .life(""): return "/"
        case .life(let id): return "/article/" + id
        }
    }
}

private struct CommunityRow: Identifiable {
    let id, title, author, text, time: String
    init?(_ json: [String: Any], chat: Bool) {
        guard let key = json["id"] as? String, let name = json["title"] as? String,
            !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        else { return nil }
        if chat {
            guard ["lobby", "netlab", "life"].contains(key) else { return nil }
        } else {
            guard CommunityBrowser.isArticle(key) else { return nil }
        }
        id = key
        title = name
        if json["restricted"] as? Bool == true || json["available"] as? Bool == false {
            author = ""
            text = "暂时无法读取"
            time = ""
            return
        }
        author = ["kind", "author"].compactMap { json[$0] as? String }.filter { !$0.isEmpty }.joined(
            separator: " · ")
        let preview = json["text"] as? String ?? ""
        text = chat && preview.isEmpty ? "暂无消息" : preview
        time = json["time"] as? String ?? ""
    }
}

struct CommunityView: View {
    @EnvironmentObject private var session: SchoolSession
    let initialService: String?
    var closeShortcut: (() -> Void)?
    init(initialService: String? = nil, closeShortcut: (() -> Void)? = nil) {
        self.initialService = initialService
        self.closeShortcut = closeShortcut
    }

    var body: some View {
        CommunityScreen(initialService: initialService, closeShortcut: closeShortcut).id(session.sessionID)
    }
}

private struct CommunityScreen: View {
    @EnvironmentObject private var calendar: CalendarModel
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    @State private var route: CommunityRoute?
    @State private var refresh = 0

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let closeShortcut: (() -> Void)?
    init(initialService: String?, closeShortcut: (() -> Void)?) {
        self.closeShortcut = closeShortcut
        switch initialService {
        case "聊天室": _route = State(initialValue: .chat("lobby"))
        case "OpenLife": _route = State(initialValue: .life(""))
        case "我的收藏": _route = State(initialValue: .life("saved"))
        default: break
        }
    }

    var body: some View {
        ZStack {
            Group {
                if window.landscape {
                    VStack(spacing: 8) {
                        HStack {
                            Text("社区").font(.title2.bold()).foregroundStyle(look.heading)
                            Text(calendar.accountScope == "demo" ? "离线示例" : greeting + "，交大同学")
                                .foregroundStyle(look.caption).font(.subheadline)
                            Spacer()
                            SymbolButton(symbol: "arrow.clockwise", title: "刷新社区") { refresh += 1 }
                            SymbolButton(symbol: "bookmark", title: "我的收藏") { route = .life("saved") }
                        }
                        SplitPanes(0.5) {
                            channel(true)
                        } second: {
                            channel(false)
                        }
                    }
                } else { portrait }
            }.clipped().opacity(route == nil ? 1 : 0).allowsHitTesting(route == nil).accessibilityHidden(route != nil)

            if let route {
                CommunityPage(route: route) { if let closeShortcut { closeShortcut() } else { self.route = nil } }
                    .transition(reduceMotion ? .opacity : .offset(x: 72).combined(with: .opacity))
            }
        }.preference(key: SecondaryRoute.self, value: route != nil)
        .animation(reduceMotion ? nil : .easeOut(duration: 0.23), value: route)
    }

    @Environment(\.launcherWindow) private var window

    private func channel(_ chat: Bool) -> some View {
        ScrollView {
            VStack(spacing: Spacing.related) {
                Button { route = chat ? .chat("lobby") : .life("") } label: {
                    HStack {
                        Label(chat ? "聊天室" : "OpenLife", systemImage: chat ? "bubble.left.and.bubble.right" : "book")
                            .font(.headline).foregroundStyle(chat ? look.accent : .teal)
                        Spacer()
                        Image(systemName: "arrow.up.right").foregroundStyle(muted)
                    }.padding(14).launcherPanel(17, strong: true)
                }
                CommunityFeed(chat: chat, demo: calendar.accountScope == "demo", refresh: refresh, visible: route == nil) { id in
                    route = chat ? .chat(id) : .life(id)
                }
            }
        }
    }

    private var portrait: some View {
        ScrollView {
            VStack(spacing: Spacing.page) {
                HStack {
                    VStack(alignment: .leading, spacing: 5) {
                        Text("社区").profileTitle()
                        Text(greeting + "，交大同学" + (calendar.accountScope == "demo" ? " · 离线示例" : ""))
                            .font(.subheadline).foregroundStyle(look.caption)
                    }
                    Spacer()
                    SymbolButton(symbol: "arrow.clockwise", title: "刷新社区") { refresh += 1 }
                    SymbolButton(symbol: "bookmark", title: "我的收藏") { route = .life("saved") }
                }
                HStack(spacing: Spacing.content) {
                    door("聊天室", "3 个频道", "bubble.left.and.bubble.right", look.accent) { route = .chat("lobby") }
                    door("OpenLife", "访谈与自述", "book", .teal) { route = .life("") }
                }
                ForEach([true, false], id: \.self) { chat in
                    CommunityFeed(chat: chat, demo: calendar.accountScope == "demo", refresh: refresh, visible: route == nil) { id in
                        route = chat ? .chat(id) : .life(id)
                    }.padding(.top, Spacing.related)
                }
            }.padding(.top, Spacing.caption)
        }
    }

    private var greeting: String {
        let hour = Calendar.current.component(.hour, from: Date())
        return hour < 12 ? "上午好" : hour < 18 ? "下午好" : "晚上好"
    }

    private func door(
        _ title: String, _ caption: String, _ icon: String, _ color: Color, action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 5) {
                HStack {
                    Image(systemName: icon).foregroundStyle(color).font(.title3)
                        .frame(width: 41, height: 41).background(
                            color.opacity(0.12), in: RoundedRectangle(cornerRadius: 13))
                    Spacer()
                    Image(systemName: "arrow.up.right").foregroundStyle(muted)
                }.padding(.bottom, 5)
                Text(title).font(.headline)
                Text(caption).font(.caption).foregroundStyle(muted)
            }.padding(16).launcherPanel(strong: true)
        }
    }
}

private enum FeedNotice {
    case failed, stale, access, verification, alternate, partial(Int)

    var message: String {
        switch self {
        case .failed: return Fault.feed.message
        case .stale: return Fault.feed.message + " 仍显示上次内容。"
        case .access: return Fault.feed.message + " 请检查登录状态和访问权限。"
        case .verification: return "需要验证身份，请先在「我的」确认登录状态。"
        case .alternate: return "完整目录暂不可用，仅显示访谈与自述。"
        case .partial(let count): return Fault.feed.message + " \(count) 个频道未更新。"
        }
    }
}

private struct CommunityFeed: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    let chat: Bool
    let demo: Bool
    let refresh: Int
    let visible: Bool
    let open: (String) -> Void
    @State private var rows: [CommunityRow] = []
    @State private var busy = false
    @State private var notice: FeedNotice?
    @State private var fetched: ContinuousClock.Instant?

    var body: some View {
        VStack(spacing: Spacing.related) {
            HStack {
                Text(chat ? "正在聊" : "今日阅读").font(.headline).foregroundStyle(look.heading)
                Spacer()
                Button {
                    open(chat ? "lobby" : "")
                } label: {
                    Text(chat ? "进入聊天  ›" : "全部文章  ›").font(.subheadline).foregroundStyle(look.accent)
                }
            }.padding(.horizontal, 5).frame(minHeight: 34)
            VStack(spacing: 0) {
                if busy { ProgressView().padding() }
                ForEach(rows) { item in
                    Button {
                        open(item.id)
                    } label: {
                        HStack(spacing: 12) {
                            if chat {
                                Text(String((item.author.isEmpty ? item.title : item.author).prefix(1)))
                                    .font(.headline).foregroundStyle(look.accent).frame(width: 39, height: 39)
                                    .background(look.accent.opacity(0.12), in: Circle())
                            }
                            VStack(alignment: .leading, spacing: 4) {
                                if !chat && !item.author.isEmpty {
                                    Text(item.author).font(.caption).foregroundStyle(look.accent).lineLimit(1)
                                }
                                HStack {
                                    Text(item.title).font(.subheadline.bold()).lineLimit(chat ? 1 : 2)
                                    Spacer()
                                    if !item.time.isEmpty {
                                        Text(item.time).font(.caption2).foregroundStyle(muted)
                                    }
                                }
                                if !item.text.isEmpty {
                                    Text((chat && !item.author.isEmpty ? item.author + "：" : "") + item.text)
                                        .font(.footnote).foregroundStyle(muted).lineLimit(1)
                                }
                            }
                            if !chat { Image(systemName: "chevron.right").foregroundStyle(muted) }
                        }.padding(14).contentShape(Rectangle())
                    }
                    if item.id != rows.last?.id { Divider().padding(.horizontal, 14) }
                }
                if !busy {
                    if let notice {
                        if case .verification = notice {
                            Text(notice.message).padding()
                        } else {
                            Button(notice.message + " 点此重试。") {
                                Task { await load(force: true) }
                            }.padding()
                        }
                    } else if rows.isEmpty {
                        Text(session.isLoggedIn ? (chat ? "暂无聊天消息" : "暂无文章") : (chat ? "登录后查看频道消息" : "登录后查看文章"))
                            .padding()
                    }
                }
            }.frame(maxWidth: .infinity).font(.footnote).glass()
        }
        // A refresh while the first load is busy shares it. Changing task(id:)
        // used to cancel that load before the busy guard rejected its replacement.
        .task { if visible { await load(force: false) } }
        .onChange(of: refresh) { _ in if visible { Task { await load(force: true) } } }
        .onChange(of: visible) { show in if show { Task { await load(force: false) } } }
    }

    @MainActor private func load(force: Bool) async {
        if demo {
            let samples = chat ? [
                ["id": "lobby", "title": "综合大厅", "author": "小满", "text": "今晚去梧桐道散步吗？", "time": "17:30"],
                ["id": "netlab", "title": "计网与 Rust", "author": "长安", "text": "实验课的小组，还差一个人。", "time": "16:28"],
                ["id": "life", "title": "交大生活", "author": "桃花开啦", "text": "体育场见！", "time": "15:10"]
            ] : [
                ["id": "1", "title": "我把四年的声音，留在梧桐道", "kind": "个人自述", "author": "夏天", "text": "从行李箱的轮子，到毕业前最后一场雨。"],
                ["id": "2", "title": "在交大，我上了一千个台阶", "kind": "人物访谈", "author": "小南", "text": "聊聊第一节课和最后一次翻开笔记。"]
            ]
            rows = samples.compactMap { CommunityRow($0, chat: chat) }
            return
        }
        guard let sessionID = session.sessionID, session.isLoggedIn, !busy else { return }
        if !force, let fetched, fetched.duration(to: .now) < .seconds(notice == nil ? 15 : 3) { return }
        busy = true
        defer { busy = false }
        do {
            let result = try await session.request(
                [
                    "op": "communityFeed", "site": chat ? "chat" : "openlife", "refresh": force,
                ], interactive: false)
            guard session.sessionID == sessionID, !Task.isCancelled else { return }
            fetched = .now
            guard let data = result["items"] as? [[String: Any]] else {
                Fault.feed.report()
                rows = []
                notice = .failed
                return
            }
            rows = Array(data.compactMap { CommunityRow($0, chat: chat) }.prefix(chat ? 3 : 2))
            let missing = data.filter { $0["available"] as? Bool == false || $0["restricted"] as? Bool == true }.count
            if !data.isEmpty && rows.isEmpty {
                notice = .failed
            } else if result["stale"] as? Bool == true {
                notice = rows.isEmpty ? .failed : .stale
            } else if missing > 0 {
                notice = chat ? .partial(missing) : .failed
            } else {
                notice = !chat && result["alternate"] as? Bool == true ? .alternate : nil
                return
            }
            Fault.feed.report()
        } catch {
            guard !Task.isCancelled, !(error is CancellationError), session.sessionID == sessionID else { return }
            // Rust supplies safe stale summaries as successful reads. A rejected
            // request must never show rows from an earlier authorization.
            rows = []
            fetched = .now
            if let issue = error as? SessionError {
                if issue.feedAccessDenied { notice = .access }
                else if ["MfaRequired", "CaptchaRequired", "IdentityRequired"].contains(issue.code) {
                    notice = .verification
                } else { notice = .failed }
            } else {
                notice = .failed
                Fault.feed.report()
            }
        }
    }
}

private struct CommunityPage: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var session: SchoolSession
    let route: CommunityRoute
    let back: () -> Void
    @State private var attempt = UUID()
    @State private var origin: URL?
    @State private var error: String?
    @State private var loading = true
    @State private var writer: CommunityWriterRoute?
    @State private var published: Int64?

    var body: some View {
        ZStack {
            if let error {
                VStack(spacing: 16) {
                    Text(route.host.hasPrefix("chat.") ? "Chat" : "OpenLife").font(.headline)
                    Text(error).multilineTextAlignment(.center)
                    HStack(spacing: 28) {
                        Button("返回", action: back)
                        if session.isLoggedIn { Button("重试") { attempt = UUID() } }
                    }.foregroundStyle(look.accent)
                }.padding(24).glass()
            } else {
                if let origin, let account = session.account {
                    CommunityBrowser(
                        entry: origin, token: attempt.uuidString, account: account,
                        chat: route.host.hasPrefix("chat."),
                        back: back,
                        write: { writer = CommunityWriterRoute(kind: $0) },
                        published: published, loading: $loading, error: $error
                    ).id(attempt)
                }
                if loading {
                    VStack(spacing: 12) {
                        ProgressView("正在打开社区")
                        Button("返回", action: back)
                    }.padding(22).glass()
                }
            }
        }.frame(maxWidth: .infinity, maxHeight: .infinity)
            .sheet(item: $writer) { request in
                if let account = session.account, let port = origin?.port {
                    CommunityWriter(account: account, kind: request.kind, port: port, token: attempt) { article in
                        writer = nil
                        if let article { published = article }
                    }.interactiveDismissDisabled()
                }
            }
            .task(id: attempt) { await connect(attempt) }
            .onDisappear { close(attempt) }
            .onChange(of: error) { value in if value != nil { close(attempt) } }
    }

    private func close(_ id: UUID) {
        guard session.isLoggedIn else { return }
        Task { _ = try? await session.request(["op": "closeSite", "token": id.uuidString]) }
    }

    @MainActor private func connect(_ id: UUID) async {
        published = nil
        origin = nil
        error = nil
        loading = true
        guard session.isLoggedIn, let active = session.sessionID else {
            error = "请先登录校园账号"
            return
        }
        do {
            let response = try await session.request([
                "op": "openSite", "host": route.host, "token": id.uuidString,
            ])
            guard session.sessionID == active, !Task.isCancelled, id == attempt else {
                close(id)
                return
            }
            guard let port = response["port"] as? Int, (1...65535).contains(port),
                let url = URL(string: "http://127.0.0.1:\(port)" + route.path)
            else {
                error = Fault.site.report()
                return
            }
            origin = url
        } catch {
            if !Task.isCancelled && id == attempt { self.error = error.localizedDescription }
        }
    }
}

private struct CommunityMarkdown: FileDocument {
    static var type: UTType { UTType(filenameExtension: "md") ?? .plainText }
    static var readableContentTypes: [UTType] { [type] }
    let data: Data
    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws {
        guard let value = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        data = value
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

private struct CommunityWriterRoute: Identifiable {
    let id = UUID()
    let kind: Int
}

struct CommunityDraft: Codable {
    var kind: String
    var title: String
    var author: String
    var body: String
    var tag: String?
    var lead: String?
    var ps: String?

    var valid: Bool {
        ["人物访谈", "个人自述"].contains(kind) &&
        !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !body.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        title.utf16.count <= 80 && author.utf16.count <= 20 && body.utf16.count <= 30000
    }
}

private final class CommunityPostDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession, task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest
    ) async -> URLRequest? { nil }
}

struct CommunityWriter: View {
    let account: String
    let kind: Int
    let port: Int
    let token: UUID
    let close: (Int64?) -> Void
    @State private var draft: CommunityDraft?
    @State private var confirming = false
    @State private var busy = false
    @State private var failed = false
    @State private var loading = true
    @State private var error: String?
    @State private var exporting = false
    @State private var markdown = Data()
    @State private var exportError = false
    @State private var revision = UUID()
    @State private var cancelled = UUID()

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if failed {
                    Text("未确认发布结果，已保留草稿。请先检查文章列表，避免重复发布。").foregroundStyle(.red)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, Spacing.page).padding(.vertical, Spacing.content)
                }
                if let error {
                    Text(error)
                    Button("重试") { self.error = nil; loading = true; revision = UUID() }
                } else if let url = URL(string: "http://127.0.0.1:\(port)/write?kind=\(kind == 0 ? 0 : 1)") {
                    CommunityBrowser(
                        entry: url, token: token.uuidString, account: account, chat: false,
                        back: { if !busy { close(nil) } },
                        writer: CommunityWriterBridge(
                            cancelled: cancelled,
                            export: { data in markdown = data; exporting = true },
                            confirm: { article in
                                guard !busy, !failed, !confirming else { return false }
                                draft = article
                                confirming = true
                                return true
                            }),
                        loading: $loading, error: $error
                    ).id(revision).overlay {
                        if loading || busy { ProgressView(busy ? "发布中" : "正在打开编辑器").padding().glass() }
                    }
                }
                if exportError { Text("导出失败，草稿已保留。").font(.caption).foregroundStyle(.red) }
            }
            .disabled(busy)
            .navigationTitle("写一篇").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("返回") { close(nil) }.disabled(busy)
                }
            }
            .alert("公开发布这篇文章？", isPresented: $confirming, presenting: draft) { article in
                Button("继续编辑", role: .cancel) { cancelled = UUID() }
                Button("确认发布") {
                    guard !busy && !failed else { return }
                    busy = true
                    Task { await publish(article) }
                }
            } message: { article in
                Text("《\(article.title)》将以“\(article.author.isEmpty ? "游客" : article.author)”的署名出现在 OpenLife。")
            }
            .fileExporter(
                isPresented: $exporting, document: CommunityMarkdown(data: markdown),
                contentType: CommunityMarkdown.type, defaultFilename: "OpenLife.md"
            ) { result in
                if case .failure = result { exportError = true } else { exportError = false }
            }
        }
    }

    @MainActor private func publish(_ article: CommunityDraft) async {
        struct Receipt: Decodable { let id: Int64 }
        do {
            let origin = "http://127.0.0.1:\(port)"
            guard (1...65535).contains(port), let url = URL(string: origin + "/api/posts") else {
                throw URLError(.badURL)
            }
            var request = URLRequest(url: url, timeoutInterval: 30)
            request.httpMethod = "POST"
            request.httpBody = try JSONEncoder().encode(article)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue(origin, forHTTPHeaderField: "Origin")
            request.setValue("charon=" + token.uuidString, forHTTPHeaderField: "Cookie")
            let config = URLSessionConfiguration.ephemeral
            config.httpCookieStorage = nil
            config.httpShouldSetCookies = false
            config.urlCredentialStorage = nil
            config.urlCache = nil
            config.timeoutIntervalForResource = 30
            let client = URLSession(configuration: config)
            defer { client.invalidateAndCancel() }
            let (data, response) = try await client.data(for: request, delegate: CommunityPostDelegate())
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
                http.url == url
            else { throw URLError(.badServerResponse) }
            let id = try JSONDecoder().decode(Receipt.self, from: data).id
            guard id > 0, id <= Int64.max - 5 else { throw URLError(.cannotParseResponse) }
            UserDefaults.standard.removeObject(forKey: CommunityPreferences(account: account).draftKey)
            // OpenLife reserves the first five reader URLs for built-in articles.
            close(id + 5)
        } catch {
            failed = true
            busy = false
        }
    }
}
