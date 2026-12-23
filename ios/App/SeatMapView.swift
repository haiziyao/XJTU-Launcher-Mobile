import SwiftUI
import WebKit

/// Local-only viewer. Only seat numbers cross into the document. Booking previews
/// and confirmations stay in LibraryView and the session-bound Rust service.
struct SeatMapView: UIViewRepresentable {
  @EnvironmentObject private var session: SchoolSession
  @AppStorage("season") private var season = 0
  @AppStorage("profile.glass") private var glass = true
  @AppStorage("profile.opacity") private var opacity = 0.72
  @AppStorage("profile.wall.custom") private var photo = false
  var onSeat: (String, String, String) -> Void
  var onClose: () -> Void

  func makeCoordinator() -> Coordinator { Coordinator(self) }
  func makeUIView(context: Context) -> WKWebView {
    let config = WKWebViewConfiguration()
    config.websiteDataStore = .nonPersistent()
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
      "season=\(ProfileSeason.resolved(season))&glass=\(glass)&opacity=\(Int(opacity * 100))&photo=\(photo)"
    if let page = url.url {
      context.coordinator.entry = file
      web.loadFileURL(page, allowingReadAccessTo: file.deletingLastPathComponent())
    }
    return web
  }
  func updateUIView(_ web: WKWebView, context: Context) { context.coordinator.owner = self }
  static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
    coordinator.pending.values.forEach { $0.cancel() }
    web.navigationDelegate = nil
    web.stopLoading()
  }

  @MainActor final class Coordinator: NSObject, WKNavigationDelegate {
    var owner: SeatMapView
    var entry: URL?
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
      if url.host == "back" {
        owner.onClose()
        return
      }
      let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems
      func get(_ key: String) -> String? { query?.first { $0.name == key }?.value }
      guard let floor = get("floor"), let area = get("area"),
        ["xingqing2floor", "xingqing3floor", "xingqing4floor"].contains(floor),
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
          do {
            let response = try await session.campus(
              "libraryBooking",
              params: [
                "action": "snapshot", "floor": floor, "area": area,
              ], interactive: true)
            if let data = response["data"] as? [String: Any], let seats = data["free"] as? [String]
            {
              free = seats
            }
          } catch { needsLogin = (error as? SessionError)?.code == "LibraryLogin" }
          guard !Task.isCancelled, session.sessionID == login else { return }
          web?.callAsyncJavaScript(
            "window.seatReply(id, codes, needsLogin)",
            arguments: ["id": id, "codes": free, "needsLogin": needsLogin], in: nil, in: .page,
            completionHandler: nil)
        }
      }
    }
  }
}
