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
        author = ["kind", "author"].compactMap { json[$0] as? String }.filter { !$0.isEmpty }.joined(
            separator: " · ")
        let preview = json["text"] as? String ?? ""
        text = json["available"] as? Bool == false ? "暂时无法读取" : (chat && preview.isEmpty ? "暂无消息" : preview)
        time = json["time"] as? String ?? ""
    }
}

struct CommunityView: View {
    @EnvironmentObject private var session: SchoolSession
    let initialService: String?
    init(initialService: String? = nil) { self.initialService = initialService }

    var body: some View {
        CommunityScreen(initialService: initialService).id(session.sessionID)
    }
}

private struct CommunityScreen: View {
    @EnvironmentObject private var session: SchoolSession
    @State private var route: CommunityRoute?
    @State private var refresh = 0

    init(initialService: String?) {
        switch initialService {
        case "聊天室": _route = State(initialValue: .chat("lobby"))
        case "OpenLife": _route = State(initialValue: .life(""))
        case "我的收藏": _route = State(initialValue: .life("saved"))
        default: break
        }
    }

    var body: some View {
        ZStack {
            ScrollView {
                VStack(spacing: 14) {
                    HStack {
                        VStack(alignment: .leading, spacing: 5) {
                            Text("社区").profileTitle()
                            Text(greeting + "，交大同学").font(.subheadline).foregroundStyle(muted)
                        }
                        Spacer()
                        SymbolButton(symbol: "arrow.clockwise", title: "刷新社区") { refresh += 1 }
                        SymbolButton(symbol: "bookmark", title: "我的收藏") { route = .life("saved") }
                    }
                    HStack(spacing: 10) {
                        door("聊天室", "3 个频道", "bubble.left.and.bubble.right", rose) { route = .chat("lobby") }
                        door("OpenLife", "访谈与自述", "book", .teal) { route = .life("") }
                    }
                    ForEach([true, false], id: \.self) { chat in
                        CommunityFeed(chat: chat, refresh: refresh, visible: route == nil) { id in
                            route = chat ? .chat(id) : .life(id)
                        }
                    }
                }.padding(.horizontal, 3).padding(.top, 5)
            }.opacity(route == nil ? 1 : 0).allowsHitTesting(route == nil).accessibilityHidden(route != nil)

            if let route {
                CommunityPage(route: route) { self.route = nil }
                    .transition(.move(edge: .trailing).combined(with: .opacity))
            }
        }.animation(.easeOut(duration: 0.2), value: route)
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
            }.padding(16).glass()
        }
    }
}

private struct CommunityFeed: View {
    @EnvironmentObject private var session: SchoolSession
    let chat: Bool
    let refresh: Int
    let visible: Bool
    let open: (String) -> Void
    @State private var rows: [CommunityRow] = []
    @State private var busy = false
    @State private var failed = false
    @State private var fetched: ContinuousClock.Instant?
    @State private var lastRefresh = 0

    var body: some View {
        VStack(spacing: 6) {
            HStack {
                Text(chat ? "正在聊" : "今日阅读").font(.headline)
                Spacer()
                Button {
                    open(chat ? "lobby" : "")
                } label: {
                    Text(chat ? "进入聊天  ›" : "全部文章  ›").font(.subheadline).foregroundStyle(rose)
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
                                    .font(.headline).foregroundStyle(rose).frame(width: 39, height: 39)
                                    .background(rose.opacity(0.12), in: Circle())
                            }
                            VStack(alignment: .leading, spacing: 4) {
                                if !chat && !item.author.isEmpty {
                                    Text(item.author).font(.caption).foregroundStyle(rose).lineLimit(1)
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
                if !busy && (failed || rows.isEmpty) {
                    if failed {
                        Button(rows.isEmpty ? "暂时无法加载，点击重试" : "刷新失败，显示上次内容 · 点击重试") {
                            Task { await load(force: true) }
                        }.padding()
                    } else {
                        Text(session.isLoggedIn ? (chat ? "暂无聊天消息" : "暂无文章") : (chat ? "登录后查看频道消息" : "登录后查看文章"))
                            .padding()
                    }
                }
            }.frame(maxWidth: .infinity).font(.footnote).glass()
        }
        .task(id: refresh) { if visible { await load(force: lastRefresh != refresh) } }
        .onChange(of: visible) { show in if show { Task { await load(force: false) } } }
    }

    @MainActor private func load(force: Bool) async {
        guard let sessionID = session.sessionID, session.isLoggedIn, !busy else { return }
        if !force, let fetched, fetched.duration(to: .now) < .seconds(15) { return }
        lastRefresh = refresh
        busy = true
        defer { busy = false }
        do {
            let result = try await session.request(
                [
                    "op": "communityFeed", "site": chat ? "chat" : "openlife", "refresh": force,
                ], interactive: false)
            guard session.sessionID == sessionID, !Task.isCancelled else { return }
            guard let data = result["items"] as? [[String: Any]] else {
                failed = true
                return
            }
            let newRows = data.compactMap { CommunityRow($0, chat: chat) }
            failed = result["stale"] as? Bool == true || data.contains { $0["available"] as? Bool == false }
            if !newRows.isEmpty || !failed { rows = Array(newRows.prefix(chat ? 3 : 2)) }
            fetched = .now
        } catch {
            if !Task.isCancelled && session.sessionID == sessionID { failed = true }
        }
    }
}

private struct CommunityPage: View {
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
                    }.foregroundStyle(rose)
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
                error = "无法建立社区会话"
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
