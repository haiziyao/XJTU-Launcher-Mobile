import CryptoKit
import SwiftUI
import WebKit

struct CommunityWriterBridge {
    let cancelled: UUID
    let export: (Data) -> Void
    let confirm: (CommunityDraft) -> Bool

    // No in-page POST. Keep writer.js responsible for collecting and validating
    // Markdown metadata, but leave the authenticated request to the native alert.
    static let script = """
        // Prevent iPhone focus zoom from moving the preview controls off screen.
        document.addEventListener('DOMContentLoaded', () => {
            const style = document.createElement('style');
            style.textContent = '#source .cm-scroller,#fields input,#fields textarea{font-size:16px!important}';
            document.head.append(style);
        }, { once: true });
        window.fetch = async (url, request) => {
            if (url !== '/api/posts' || request?.method !== 'POST' ||
                prompt('ol.submit', request.body) !== 'ok') throw Error('cancelled');
            return new Promise(() => {});
        };
        """
}

/// The bundled writer and the packaged clients share the same authenticated loopback origin.
struct CommunityBrowser: UIViewRepresentable {
    let entry: URL
    let token: String
    let account: String
    let chat: Bool
    let back: () -> Void
    var write: (Int) -> Void = { _ in }
    var published: Int64?
    var writer: CommunityWriterBridge?
    @Binding var loading: Bool
    @Binding var error: String?

    nonisolated static func isArticle(_ id: String) -> Bool {
        (1...18).contains(id.utf8.count) && id.utf8.allSatisfy { (48...57).contains($0) }
    }

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.preferences.javaScriptCanOpenWindowsAutomatically = false
        let coordinator = context.coordinator
        config.userContentController.addUserScript(
            WKUserScript(
                source: writer == nil ? coordinator.preferences.script(chat: chat) : CommunityWriterBridge.script, injectionTime: .atDocumentStart,
                forMainFrameOnly: true)
        )
        let season = ProfileSeason.resolved(UserDefaults.standard.integer(forKey: "season"))
        let accents = ["#ad3e64", "#09735d", "#b64425", "#206899"]
        let accent = accents[min(3, max(0, season))]
        let theme = """
            for (const name of ['--accent', '--blue']) {
              document.documentElement.style.setProperty(name, '\(accent)');
            }
            """
        config.userContentController.addUserScript(
            WKUserScript(source: theme, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        let view = WKWebView(frame: .zero, configuration: config)
        view.navigationDelegate = coordinator
        view.uiDelegate = coordinator
        view.isOpaque = false
        view.backgroundColor = .clear
        view.scrollView.backgroundColor = .clear
        view.allowsBackForwardNavigationGestures = !chat && writer == nil
        coordinator.start(view)
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {
        if let writer {
            let previous = context.coordinator.parent.writer?.cancelled
            context.coordinator.parent = self
            if writer.cancelled != previous {
                view.evaluateJavaScript("""
                    document.querySelector('#fields [type=submit]').disabled = false;
                    document.querySelector('#details').close();
                    """)
            }
            return
        }
        guard !chat, let published, published != context.coordinator.lastArticle, let port = entry.port,
            let url = URL(string: "http://127.0.0.1:\(port)/article/\(published)")
        else { return }
        context.coordinator.lastArticle = published
        view.load(URLRequest(url: url))
    }

    static func dismantleUIView(_ view: WKWebView, coordinator: Coordinator) {
        coordinator.active = false
        coordinator.startup?.cancel()
        view.navigationDelegate = nil
        view.uiDelegate = nil
        view.stopLoading()
        view.configuration.userContentController.removeAllUserScripts()
    }

    @MainActor final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        var parent: CommunityBrowser
        let preferences: CommunityPreferences
        var active = true
        var lastArticle: Int64?
        var startup: Task<Void, Never>?
        init(parent: CommunityBrowser) {
            self.parent = parent
            preferences = CommunityPreferences(account: parent.account)
        }

        func start(_ view: WKWebView) {
            let value = "charon=" + parent.token
            let cookies = HTTPCookie.cookies(
                withResponseHeaderFields: ["Set-Cookie": value + "; HttpOnly; SameSite=Strict; Path=/"],
                for: parent.entry)
            startup = Task { [weak view] in
                guard let cookie = cookies.first, cookie.isHTTPOnly, let view else {
                    if active { parent.error = Fault.cookie.report() }
                    return
                }
                await view.configuration.websiteDataStore.httpCookieStore.setCookie(cookie)
                guard active && !Task.isCancelled else { return }
                view.load(
                    URLRequest(url: parent.entry, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 55))
            }
        }

        func sameOrigin(_ url: URL) -> Bool {
            url.scheme == "http" && url.host == "127.0.0.1" && url.port == parent.entry.port && url.user == nil
                && url.password == nil
        }

        func webView(
            _ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
            decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void
        ) {
            guard active, navigationAction.targetFrame?.isMainFrame == true,
                let url = navigationAction.request.url, sameOrigin(url),
                navigationAction.request.httpMethod == "GET"
            else {
                decisionHandler(.cancel)
                return
            }
            if parent.writer != nil {
                let writing = url.path == "/write" && url.query == parent.entry.query
                decisionHandler(writing ? .allow : .cancel)
                if url.path == "/" { parent.back() }
                return
            }
            if url.path == "/_community/back" {
                decisionHandler(.cancel)
                parent.back()
                return
            }
            if !parent.chat && url.path == "/write" {
                decisionHandler(.cancel)
                let kind = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first(where: {
                    $0.name == "kind"
                })?.value
                parent.write(kind == "0" ? 0 : 1)
                return
            }
            let article =
                url.path.hasPrefix("/article/") && CommunityBrowser.isArticle(String(url.path.dropFirst(9)))
            let allowed = parent.chat ? url == parent.entry : url.path == "/" || article
            decisionHandler(allowed ? .allow : .cancel)
        }

        func webView(
            _ webView: WKWebView, decidePolicyFor response: WKNavigationResponse,
            decisionHandler: @escaping @MainActor (WKNavigationResponsePolicy) -> Void
        ) {
            guard active, response.isForMainFrame, let url = response.response.url, sameOrigin(url),
                let http = response.response as? HTTPURLResponse, http.statusCode == 200,
                http.mimeType == "text/html"
            else {
                decisionHandler(.cancel)
                if active { parent.error = Fault.page.report() }
                return
            }
            decisionHandler(.allow)
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            guard active else { return }
            parent.loading = true
            startup?.cancel()
            startup = Task { [weak self] in
                do { try await Task.sleep(for: .seconds(60)) } catch { return }
                if let self, active, parent.loading { parent.error = Fault.page.report() }
            }
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            startup?.cancel()
            startup = Task { [weak webView] in
                for _ in 0..<100 {
                    guard active && !Task.isCancelled, let webView else { return }
                    // No page text, cookies or account data cross this boundary.
                    let script =
                        "Boolean(document.body && !document.body.hidden && document.body.innerText.trim())"
                    let ready = try? await webView.evaluateJavaScript(script)
                    guard active && !Task.isCancelled else { return }
                    if ready as? Bool == true {
                        let failed = try? await webView.evaluateJavaScript(
                            "document.body.innerText.trim() === '加载失败，请刷新重试'")
                        guard active && !Task.isCancelled else { return }
                        if failed as? Bool == true {
                            parent.error = Fault.resource.report()
                            return
                        }
                        parent.loading = false
                        return
                    }
                    try? await Task.sleep(for: .milliseconds(250))
                }
                if active && !Task.isCancelled { parent.error = Fault.page.report() }
            }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            if active && (error as NSError).code != NSURLErrorCancelled { parent.error = Fault.page.report() }
        }

        func webView(
            _ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error
        ) {
            self.webView(webView, didFail: navigation, withError: error)
        }

        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
            if active { parent.error = Fault.renderer.report() }
        }

        private func handleWriter(_ writer: CommunityWriterBridge, _ prompt: String, _ value: String) -> String? {
            let key = preferences.draftKey
            let defaults = UserDefaults.standard
            let bytes = Data(value.utf8)
            switch prompt {
            case "ol.read":
                guard let data = defaults.data(forKey: key),
                    var saved = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
                else { return "null" }
                // Preview 2 used string categories and title/body instead of raw Markdown.
                if let kind = saved["kind"] as? String {
                    saved["kind"] = kind == "人物访谈" ? 0 : 1
                }
                guard let json = try? JSONSerialization.data(withJSONObject: saved) else { return nil }
                return String(decoding: json, as: UTF8.self)
            case "ol.save":
                guard let data = try? JSONSerialization.jsonObject(with: bytes) as? [String: Any],
                    data["raw"] is String, let kind = data["kind"] as? Int, (0...1).contains(kind)
                else { return nil }
                defaults.set(bytes, forKey: key)
            case "ol.export":
                writer.export(bytes)
            case "ol.submit":
                guard let article = try? JSONDecoder().decode(CommunityDraft.self, from: bytes),
                    article.valid, writer.confirm(article) else { return nil }
            default:
                return nil
            }
            return "ok"
        }

        func webView(
            _ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
            initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping @MainActor (String?) -> Void
        ) {
            if active, let writer = parent.writer, frame.isMainFrame,
                let origin = frame.request.url, sameOrigin(origin), origin.path == "/write",
                let page = webView.url, sameOrigin(page), page.path == "/write",
                let value = defaultText, value.utf16.count <= 512000 {
                completionHandler(handleWriter(writer, prompt, value))
                return
            }
            guard active, parent.chat, frame.isMainFrame, frame.request.url == parent.entry,
                webView.url == parent.entry, prompt == "save-chat", let value = defaultText,
                preferences.save(value)
            else {
                completionHandler(nil)
                return
            }
            completionHandler("ok")
        }
    }
}

private struct CommunityChatSettings: Codable {
    let nick: String
    let mine: [Int64]
}

struct CommunityPreferences {
    private let key: String
    init(account: String) {
        key = "community." + SHA256.hash(data: Data(account.utf8)).map { String(format: "%02x", $0) }.joined()
    }
    var draftKey: String { key + ".draft" }

    func save(_ raw: String) -> Bool {
        guard raw.utf8.count <= 8192,
            let settings = try? JSONDecoder().decode(CommunityChatSettings.self, from: Data(raw.utf8)),
            settings.nick.utf16.count <= 64, settings.mine.count <= 200, settings.mine.allSatisfy({ $0 > 0 }),
            let data = try? JSONEncoder().encode(settings)
        else { return false }
        UserDefaults.standard.set(data, forKey: key + ".chat")
        return true
    }

    func script(chat: Bool) -> String {
        if chat {
            let data = UserDefaults.standard.data(forKey: key + ".chat") ?? Data("{}".utf8)
            return
                "window.chatPrefs = JSON.parse(new TextDecoder().decode(Uint8Array.from(atob('\(data.base64EncodedString())'),c=>c.charCodeAt(0))));"
        }
        let reader =
            UserDefaults.standard.string(forKey: key + ".reader").flatMap(UUID.init(uuidString:)) ?? UUID()
        UserDefaults.standard.set(reader.uuidString, forKey: key + ".reader")
        let id = reader.uuidString.lowercased().replacingOccurrences(of: "-", with: "")
        return "localStorage.setItem('openlife.reader',JSON.stringify('\(id)'));"
    }
}
