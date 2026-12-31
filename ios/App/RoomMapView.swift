import SwiftUI
import WebKit

private extension TeachingDay {
    func nextRoomClass(after minute: Int, courses: [[Int]]) -> Int? {
        // A break can end with the continuation of a lesson that already started.
        if !current, let period = focusPeriod, periods.indices.contains(period - 1),
           let next = periods[period - 1].first, next > minute {
            return next
        }
        return courses.compactMap { span -> Int? in
            guard let first = span.first, periods.indices.contains(first - 1) else { return nil }
            return periods[first - 1].first
        }.filter { $0 > minute }.min()
    }
}

/// The only data passed to the map is the directory, bell times and selected free-room fields.
struct RoomMapView: UIViewRepresentable {
    let file: URL
    let options: CampusOptions
    let session: SchoolSession
    let login: UInt64
    let store: CampusStore
    let now: Int64
    let timetable: TeachingRequest
    let preferenceKey: String
    let close: () -> Void
    let failed: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.preferences.javaScriptCanOpenWindowsAutomatically = false
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.scrollView.isScrollEnabled = false
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.loadFileURL(file, allowingReadAccessTo: file)
        context.coordinator.watch(web)
        return web
    }
    func updateUIView(_ web: WKWebView, context: Context) {
        context.coordinator.owner = self
        context.coordinator.sync(web)
    }
    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        coordinator.stop()
        web.navigationDelegate = nil
        web.stopLoading()
    }

    @MainActor final class Coordinator: NSObject, WKNavigationDelegate {
        var owner: RoomMapView
        private var clock, pending, watchdog: Task<Void, Never>?
        private var lastTick: Int64?
        private var lastTimetable: TeachingRequest?
        private var loaded = false
        private var started = false
        private var active: Bool { loaded && owner.session.sessionID == owner.login }
        init(_ owner: RoomMapView) { self.owner = owner }

        func stop() {
            loaded = false
            clock?.cancel()
            pending?.cancel()
            watchdog?.cancel()
        }
        func watch(_ web: WKWebView) {
            watchdog = Task { [weak self, weak web] in
                try? await Task.sleep(for: .seconds(12))
                guard !Task.isCancelled, let self, web != nil, !started else { return }
                owner.failed()
            }
        }
        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
            stop()
            owner.failed()
        }
        func webView(_ web: WKWebView, didFinish navigation: WKNavigation!) {
            guard web.url == owner.file else { return }
            loaded = true
            sync(web)
        }

        private var directory: [String: Any] {
            let options = owner.options
            let campuses = options.campuses
            var payload: [String: Any] = [
                "campuses": campuses.map(\.name),
                "buildings": options.buildings.map { b -> [String: Any] in
                    let index = b.campus.map { id in campuses.firstIndex { $0.id == id } ?? -2 } ?? -1
                    return ["name": b.name, "campus": index]
                }
            ]
            let saved = UserDefaults.standard.stringArray(forKey: owner.preferenceKey)
            if let saved, let p = options.preferred(saved), let c = campuses.firstIndex(where: { $0.id == p.campus }),
               let b = options.buildings.firstIndex(where: {
                   $0.id == p.building && ($0.campus == nil || $0.campus == p.campus)
               }) {
                payload["preferred"] = [c,b]
            }
            return payload
        }

        func sync(_ web: WKWebView) {
            guard active, owner.now != lastTick || owner.timetable != lastTimetable else { return }
            lastTimetable = owner.timetable
            lastTick = owner.now
            clock?.cancel()
            clock = Task { [weak self, weak web] in
                guard let self, let web else { return }
                let today = CampusDay.index(Date(timeIntervalSince1970: Double(owner.now) / 1000))
                let minute = Int((owner.now / 60_000 + 480) % 1440)
                var starts = [[Int]]()
                var todayPlan: TeachingDay?
                for day in today..<(today + 7) {
                    let request = day == today ? owner.timetable : TeachingRequest(day: day)
                    let plan = try? await request.read()
                    guard !Task.isCancelled, active else { return }
                    starts.append(plan?.periods.compactMap(\.first) ?? [])
                    if day == today { todayPlan = plan }
                }
                var data: [String: Any] = ["today": today, "minute": minute, "suggested": todayPlan?.roomStart ?? 0, "starts": starts]
                // Only the next start minute crosses into the viewer.
                data["nextClass"] = todayPlan?.nextRoomClass(after: minute, courses: owner.timetable.courses)
                if started {
                    web.callAsyncJavaScript("window.roomHost.tick(time)", arguments: ["time":data],
                                            in: nil, in: .page, completionHandler: nil)
                } else {
                    web.callAsyncJavaScript("return window.roomHost.start(options,time)",
                        arguments: ["options":directory, "time":data], in: nil, in: .page) { [weak self] result in
                        guard let self, active else { return }
                        guard case .success(let ok) = result, ok as? Bool == true else {
                            owner.failed()
                            return
                        }
                        started = true
                        watchdog?.cancel()
                    }
                }
            }
        }

        func webView(_ web: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void) {
            guard let url = action.request.url, action.targetFrame?.isMainFrame == true else {
                decisionHandler(.cancel)
                return
            }
            if url == owner.file && !loaded { decisionHandler(.allow); return }
            decisionHandler(.cancel)
            guard active, web.url == owner.file, action.sourceFrame.isMainFrame, url.scheme == "room-map" else { return }
            if url.host == "back" { owner.close(); return }
            guard url.host == "read" else { return }
            let parts = url.path.split(separator: "/")
            let p = parts.compactMap { Int($0) }
            let today = CampusDay.index(Date())
            let options = owner.options
            guard parts.count == 7, p.count == 7, p[0] > 0, options.campuses.indices.contains(p[1]),
                  options.buildings.indices.contains(p[2]), (today..<(today+7)).contains(p[3]),
                  (1...15).contains(p[4]), !p[4].isMultiple(of: 2),
                  (0...1).contains(p[5]), (0...1).contains(p[6]) else { return }
            let campus = options.campuses[p[1]].id, building = options.buildings[p[2]]
            guard building.campus == nil || building.campus == campus else { return }
            let query = CampusQuery.rooms(campus, building.id, CampusDay.iso(p[3]), p[4])
            pending?.cancel()
            pending = Task { [weak self, weak web] in
                guard let self, let web else { return }
                var args: [String: Any] = ["token": p[0], "items": [], "problem": ""]
                do {
                    let page = try await owner.store.load(query, owner.session, interactive: p[6] == 1, force: p[5] == 1)
                    guard active, !Task.isCancelled else { return }
                    if p[6] == 1 && (building.campus == campus || !page.rooms.isEmpty) {
                        UserDefaults.standard.set([campus, building.id], forKey: owner.preferenceKey)
                    }
                    args["items"] = try JSONSerialization.jsonObject(with: JSONEncoder().encode(page.rooms))
                } catch {
                    args["problem"] = (error as? SessionError)?.localizedDescription ?? Fault.campus.message
                }
                guard active, !Task.isCancelled else { return }
                web.callAsyncJavaScript("window.roomHost.reply(token,items,problem)", arguments: args,
                                        in: nil, in: .page, completionHandler: nil)
            }
        }
    }
}
