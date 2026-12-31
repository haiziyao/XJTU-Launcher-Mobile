import SwiftUI
import WebKit

struct CourseSelectionView: View {
    let session: SchoolSession
    let close: () -> Void
    @State private var failed = false

    var body: some View {
        if !failed, let login = session.sessionID,
           let file = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "selection") {
            SelectionPage(file: file, session: session, login: login, owner: session.accountScope,
                          close: close, failed: { failed = true })
                .id(login)
        } else {
            VStack(spacing: 12) {
                Text("选课页面暂时无法显示，请重新进入。")
                Button("返回", action: close)
            }
        }
    }
}

private struct SelectionPage: UIViewRepresentable {
    let file: URL
    let session: SchoolSession
    let login: UInt64
    let owner: String
    let close: () -> Void
    let failed: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.preferences.javaScriptCanOpenWindowsAutomatically = false
        config.userContentController.add(context.coordinator, name: "selection")
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.scrollView.bounces = false
        web.loadFileURL(file, allowingReadAccessTo: file.deletingLastPathComponent())
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {
        context.coordinator.page = self
    }

    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        coordinator.stop()
        web.configuration.userContentController.removeScriptMessageHandler(forName: "selection")
        web.navigationDelegate = nil
        web.stopLoading()
    }

    @MainActor final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        private static let reads: Set<String> = [
            "terms", "window", "progress", "recommended", "timetable", "elective",
            "count", "directory", "detail", "history"
        ]
        var page: SelectionPage
        private var loaded = false
        private var requests = [Int: Task<Void, Never>]()
        private var active: Bool {
            loaded && page.session.sessionID == page.login && page.session.accountScope == page.owner
        }
        init(_ page: SelectionPage) { self.page = page }

        func stop() {
            loaded = false
            for job in requests.values { job.cancel() }
            requests.removeAll()
        }

        func webView(_ web: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void) {
            let allow = !loaded && action.targetFrame?.isMainFrame == true && action.request.url == page.file
            decisionHandler(allow ? .allow : .cancel)
        }

        func webView(_ web: WKWebView, didFinish navigation: WKNavigation!) {
            guard !loaded, web.url == page.file, page.login == page.session.sessionID else { return }
            loaded = true
            web.callAsyncJavaScript("return await window.selectionHost.start({postgraduate: graduate})",
                                    arguments: ["graduate": page.session.postgraduate], in: nil, in: .page) { [weak self] result in
                guard let self, self.active else { return }
                guard case .success(let value) = result, value as? Bool == true else {
                    self.page.failed()
                    return
                }
            }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { page.failed() }
        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!,
                     withError error: Error) { page.failed() }
        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { page.failed() }

        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            guard active, let web = message.webView, web.url == page.file, message.frameInfo.isMainFrame,
                  message.name == "selection", let wire = message.body as? String, wire.utf8.count <= 1_501_024,
                  var args = try? JSONSerialization.jsonObject(with: Data(wire.utf8)) as? SchoolSession.Payload,
                  let serial = args.removeValue(forKey: "serial") as? Int, serial > 0, requests[serial] == nil,
                  let action = args["action"] as? String else { return }
            if action == "exit" { page.close(); return }
            let local = action == "save" || action == "read"
            guard local || (Self.reads.contains(action) && wire.utf8.count <= 2048) else { return }
            let owner = page.owner
            requests[serial] = Task { [weak web, weak self] in
                guard let self else { return }
                defer { self.requests[serial] = nil }
                let reply: SchoolSession.Payload
                do {
                    if local {
                        guard let name = args["key"] as? String, let slot = SelectionStorage.Slot(rawValue: name),
                              action == "read" || args["value"] is String else { throw SessionError("Storage") }
                        let value = try await SelectionStorage.shared.access(
                            slot, owner: owner, save: action == "save" ? args["value"] as? String : nil)
                        reply = ["status": "ok", "data": ["value": value]]
                    } else {
                        guard self.active, !Task.isCancelled else { return }
                        reply = try await self.page.session.campus("selection", params: args, interactive: action == "terms")
                    }
                } catch {
                    reply = ["status": "error", "code": (error as? SessionError)?.code ?? "Unavailable"]
                }
                guard let web, self.active, !Task.isCancelled, web.url == self.page.file else { return }
                web.callAsyncJavaScript("window.selectionHost.accept(serial, reply)",
                                        arguments: ["serial": serial, "reply": reply],
                                        in: nil, in: .page, completionHandler: nil)
            }
        }
    }
}
