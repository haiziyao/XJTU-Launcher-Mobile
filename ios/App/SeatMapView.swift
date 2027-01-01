import SwiftUI
import WebKit

/// Local-only viewer. Booking previews and confirmations stay in LibraryView
/// and the session-bound Rust service.
struct SeatMapView: UIViewRepresentable {
  @EnvironmentObject private var session: SchoolSession
  @AppStorage("season") private var season = -2
  @AppStorage("profile.glass") private var glass = false
  @AppStorage("profile.opacity") private var opacity = 0.8
  @AppStorage("profile.wall.custom") private var photo = false
  @Binding var mapReady: Bool
  var onSeat: (String, String, String) -> Void
  var onClose: () -> Void
  var ticketSeat = ""
  var canChange = false
  var scanned: SeatCode?
  var onScan: (SeatCode, String?) -> Void = { _, _ in }
  var menu: (String) -> Void = { _ in }
  @AppStorage("library.autoCheckin") private var autoCheckin = false

  func makeCoordinator() -> Coordinator { Coordinator(self) }
  func makeUIView(context: Context) -> WKWebView {
    let config = WKWebViewConfiguration()
    config.websiteDataStore = .nonPersistent()
    context.coordinator.restorePreferences(in: config.userContentController)
    config.preferences.javaScriptCanOpenWindowsAutomatically = false
    let web = WKWebView(frame: .zero, configuration: config)
    web.isOpaque = false
    web.backgroundColor = .clear
    web.scrollView.isScrollEnabled = false
    web.navigationDelegate = context.coordinator
    guard
      let file = Bundle.main.url(
        forResource: "index", withExtension: "html", subdirectory: "seat-plugin"),
      var url = URLComponents(url: file, resolvingAgainstBaseURL: false)
    else { return web }
    url.query =
      "checkin=\(autoCheckin)&season=\(photo ? -1 : ProfileSeason.resolved(season))&glass=\(glass)&opacity=\(Int(opacity * 100))&photo=\(photo)"
    if let page = url.url {
      context.coordinator.entry = file
      web.loadFileURL(page, allowingReadAccessTo: file.deletingLastPathComponent())
    }
    return web
  }
  func updateUIView(_ web: WKWebView, context: Context) {
    context.coordinator.owner = self
    context.coordinator.sync(web)
  }
  static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
    coordinator.ready = false
    coordinator.pending.values.forEach { $0.cancel() }
    web.configuration.userContentController.removeScriptMessageHandler(forName: "seatPreferences")
    web.navigationDelegate = nil
    web.stopLoading()
  }

  @MainActor final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
    var owner: SeatMapView
    var entry: URL?
    var ready = false
    private var lastTicket: String?
    private var lastScan: UUID?

    // Retain just these two choices across ephemeral web views. Ignore any
    // additional fields, including seat identifiers and current search results.
    private static let key = "library.quick.v1"
    private static func preference(_ raw: Any?) -> [String: Any]? {
      guard let object = raw as? [String: Any], let size = object["size"] as? Int,
        [1, 2].contains(size), let mode = object["mode"] as? String,
        ["quiet", "balanced", "near"].contains(mode)
      else { return nil }
      return ["size": size, "mode": mode]
    }

    func restorePreferences(in controller: WKUserContentController) {
      var initial = "null"
      if let value = Self.preference(UserDefaults.standard.dictionary(forKey: Self.key)),
        let data = try? JSONSerialization.data(withJSONObject: value)
      {
        initial = String(decoding: data, as: UTF8.self)
      }
      let source = """
        (() => {
          const key = 'xjtu.map.quick.v1';
          const value = \(initial);
          if (value) localStorage.setItem(key, JSON.stringify(value));
          let previous = localStorage.getItem(key);
          const sync = () => {
            const next = localStorage.getItem(key);
            if (next && next !== previous) {
              previous = next;
              window.webkit.messageHandlers.seatPreferences.postMessage(JSON.parse(next));
            }
          };
          for (const event of ['submit', 'click']) {
            document.addEventListener(event, () => setTimeout(sync, 0), true);
          }
        })()
        """
      controller.add(self, name: "seatPreferences")
      controller.addUserScript(
        WKUserScript(source: source, injectionTime: .atDocumentStart, forMainFrameOnly: true))
    }

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
      guard message.frameInfo.isMainFrame, message.webView?.url?.isFileURL == true,
        message.webView?.url?.path == entry?.path, let value = Self.preference(message.body)
      else { return }
      UserDefaults.standard.set(value, forKey: Self.key)
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
      guard webView.url?.isFileURL == true, webView.url?.path == entry?.path else { return }
      ready = true
      // The local map has its own back control. Keep the native bar available until it loads.
      owner.mapReady = true
      lastTicket = nil
      sync(webView)
    }
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
      ready = false
      owner.mapReady = false
      pending.values.forEach { $0.cancel() }
    }

    func sync(_ web: WKWebView) {
      guard ready else { return }
      let ticket = "\(owner.ticketSeat)-\(owner.canChange)"
      if lastTicket != ticket {
        lastTicket = ticket
        web.callAsyncJavaScript(
          "window.displayTicket(code, change)",
          arguments: ["code": owner.ticketSeat, "change": owner.canChange], in: nil, in: .page,
          completionHandler: nil)
      }
      if let item = owner.scanned, lastScan != item.id {
        lastScan = item.id
        web.callAsyncJavaScript(
          "return window.scanFloor(area, seat)",
          arguments: ["area": item.area, "seat": item.seat], in: nil, in: .page
        ) { [weak self] result in
          guard let self, ready, owner.scanned?.id == item.id else { return }
          let floor = try? result.get() as? String
          owner.onScan(item, Self.floors.contains(floor ?? "") ? floor : nil)
        }
      }
    }
    private static let floors = ["xingqing2floor", "xingqing3floor", "xingqing4floor"]

    var pending: [Int: Task<Void, Never>] = [:]
    init(_ owner: SeatMapView) { self.owner = owner }

    func webView(
      _ web: WKWebView, decidePolicyFor action: WKNavigationAction,
      decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void
    ) {
      guard let url = action.request.url, action.targetFrame?.isMainFrame == true else {
        decisionHandler(.cancel)
        return
      }
      if url.isFileURL && url.path == entry?.path {
        decisionHandler(.allow)
        return
      }
      decisionHandler(.cancel)
      guard web.url?.isFileURL == true, web.url?.path == entry?.path,
        url.scheme == "seat-plugin", action.sourceFrame.isMainFrame
      else { return }
      if let host = url.host, ["scan", "list", "mine"].contains(host) {
        owner.menu(host)
        return
      }
      if url.host == "back" {
        owner.onClose()
        return
      }
      let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems
      func get(_ key: String) -> String? { query?.first { $0.name == key }?.value }
      if url.host == "checkin-pref", let value = get("enabled").flatMap(Bool.init) {
        owner.autoCheckin = value
        return
      }
      guard let floor = get("floor"), let area = get("area"),
        Self.floors.contains(floor),
        !area.isEmpty, area.count <= 100
      else { return }
      if url.host == "pick", let seat = get("seat"), !seat.isEmpty, seat.count <= 32 {
        owner.onSeat(floor, area, seat)
      } else if url.host == "read", let number = get("id"), let id = Int(number), id > 0 {
        let session = owner.session
        guard let login = session.sessionID else {
          web.callAsyncJavaScript(
            """
            const L = window.Library3D;
            const samples = L.seats.filter(s => {
                const [c,f,a] = L.rooms[s.room].area.split('/');
                return c+f+'floor' === floor && a === area;
            }).filter((_,i) => i%4 !== 3).map(s => s.code);
            window.seatReply(id, samples, false);
            """, arguments: ["id": id, "floor": floor, "area": area], in: nil, in: .page,
            completionHandler: nil)
          return
        }
        // Each page request owns a separate reply, including across floor changes.
        guard pending[id] == nil else { return }
        pending[id] = Task { @MainActor [weak web, weak self] in
          defer { self?.pending[id] = nil }
          var free: Any = NSNull()
          var needsLogin = false
          var denied = false
          do {
            let response = try await session.library.run(
              session,
              params: [
                "action": "snapshot", "floor": floor, "area": area,
              ], interactive: true)
            if let data = response["data"] as? [String: Any], let seats = data["free"] as? [String] {
              free = seats
            }
          } catch {
            let code = (error as? SessionError)?.code ?? ""
            needsLogin = ["LibraryLogin", "CredentialsRequired", "SessionExpired"].contains(code)
            denied = code == "LibraryDenied"
          }
          guard !Task.isCancelled, session.sessionID == login else { return }
          web?.callAsyncJavaScript(
            "window.seatReply(id, codes, needsLogin, denied)",
            arguments: ["id": id, "codes": free, "needsLogin": needsLogin, "denied": denied], in: nil,
            in: .page,
            completionHandler: nil)
        }
      }
    }
  }
}
