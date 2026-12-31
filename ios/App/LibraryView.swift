import SwiftUI

private struct LibraryArea: Identifiable, Decodable {
    let id, name: String
}

private enum LibraryCampus: String, CaseIterable {
    case xingqing, inno, yanta

    var title: String {
        switch self {
        case .xingqing: return "兴庆"
        case .inno: return "创新港"
        case .yanta: return "雁塔"
        }
    }

    var floors: ClosedRange<Int> {
        switch self {
        case .xingqing: return 2...4
        case .inno: return 1...2
        case .yanta: return 1...4
        }
    }
}

private let seatPluginInstalled =
    Bundle.main.url(
        forResource: "index", withExtension: "html", subdirectory: "seat-plugin") != nil

struct LibraryView: View {
    @Binding var mapReady: Bool
    let closeShortcut: (() -> Void)?
    @Environment(\.launcherWindow) private var window
    @Environment(\.dismiss) private var dismiss
    @State private var sampleSeat: String?
    @State private var demoMenu: String?
    @State private var demoScanner = false
    @State private var previewScan: SeatCode?
    @EnvironmentObject private var session: SchoolSession

    var body: some View {
        Group {
            if let id = session.sessionID {
                LibrarySeats(login: id, mapReady: $mapReady, closeShortcut: closeShortcut).id(id)
            } else if seatPluginInstalled {
                VStack(spacing: 8) {
                    Text("示例空座 · 离线体验，不能预约").font(.subheadline.bold())
                        .padding(.horizontal, 12).padding(.vertical, window.landscape ? 3 : 10).glass()
                    SeatMapView(
                        mapReady: $mapReady,
                        onSeat: { _, _, seat in sampleSeat = seat },
                        onClose: { if let closeShortcut { closeShortcut() } else { dismiss() } },
                        scanned: previewScan,
                        onScan: { code, floor in
                            previewScan = nil
                            if floor != nil { sampleSeat = code.seat } else { demoMenu = "未找到该座位，请核对座号。" }
                        },
                        menu: { item in
                            if item == "scan" { demoScanner = true } else { demoMenu = "登录校园账号后可查看实时列表与我的预约。" }
                        }).ignoresSafeArea(.keyboard)
                }
                .sheet(isPresented: $demoScanner) {
                    SeatScanner { code in
                        previewScan = code
                        if code == nil { demoMenu = "无法识别座位，请在地图中输入座位号。" }
                    }
                }
                .alert("离线体验", isPresented: Binding(get: { demoMenu != nil }, set: { if !$0 { demoMenu = nil } }))
                {
                    Button("关闭", role: .cancel) {}
                } message: {
                    Text(demoMenu ?? "")
                }
                .alert(
                    "示例座位",
                    isPresented: Binding(
                        get: { sampleSeat != nil }, set: { if !$0 { sampleSeat = nil } })
                ) {
                    Button("关闭", role: .cancel) { sampleSeat = nil }
                } message: {
                    Text((sampleSeat ?? "") + " · 仅供体验，未提交预约。请登录后查看实时空座。")
                }
            } else {
                Text("请先登录校园账号").foregroundStyle(muted)
            }
        }.navigationTitle("图书馆")
    }
}

private struct LibrarySeats: View {
    @EnvironmentObject private var session: SchoolSession
    @Environment(\.dismiss) private var dismiss
    @State private var showMap = seatPluginInstalled
    let login: UInt64
    @Binding var mapReady: Bool
    let closeShortcut: (() -> Void)?
    @State private var campus = LibraryCampus.xingqing
    @State private var level = 2
    @State private var areas: [LibraryArea] = []
    @State private var area = ""
    @State private var seats: [String] = []
    @State private var requestID = UUID()
    @State private var loading = true
    @State private var problem: String?
    @State private var booking = false
    @State private var changing = false
    @State private var ticketSeat = ""
    @State private var canChange = false
    @State private var scanner = false
    @State private var scan: SeatCode?
    @State private var scannedPreview = false
    @State private var revision = 0
    @AppStorage("library.autoCheckin") private var automatic = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var review: LibraryReview?
    @State private var operation: Task<Void, Never>?

    private var floor: String { "\(campus.rawValue)\(level)floor" }

    var body: some View {
        VStack(spacing: 8) {
            if changing {
                HStack {
                    Text("选择新座位，确认后才会换座")
                    Spacer()
                    Button("退出换座") { changing = false }
                }.font(.footnote).padding(12).glass()
            }
            if showMap {
                SeatMapView(
                    mapReady: $mapReady,
                    onSeat: { floor, area, seat in
                        choose(floor, area, seat)
                    }, onClose: {
                        guard !booking else { return }
                        if let closeShortcut { closeShortcut() } else { dismiss() }
                    },
                    ticketSeat: ticketSeat, canChange: canChange, scanned: scan,
                    onScan: { item, floor in
                        scan = nil
                        guard let floor else {
                            review = LibraryReview(title: "无法识别座位", message: "未找到对应分区与座号，请在地图中输入座位号。")
                            return
                        }
                        choose(floor, item.area, item.seat, scanned: true)
                    }, menu: menu
                )
                .ignoresSafeArea(.keyboard).id(requestID)
            } else {
                HStack {
                    Button("我的预约") { perform(.current) }
                    Spacer()
                    if seatPluginInstalled {
                        Button("座位地图") {
                            showMap = true
                            refresh(clearAreas: true)
                        }
                        Spacer()
                    }
                    Button {
                        refresh(clearAreas: true)
                    } label: {
                        Label("刷新", systemImage: "arrow.clockwise")
                    }
                }.padding().glass()
                filtersAndSeats
            }
        }
        .disabled(booking || review != nil)
        .accessibilityHidden(review != nil)
        .overlay {
            if booking {
                ProgressView("正在核对…").padding().background(
                    .regularMaterial, in: RoundedRectangle(cornerRadius: 16))
            }
        }
        .overlay {
            if let entry = review {
                BookingDialog(
                    entry: entry, automatic: automatic, scanned: scannedPreview,
                    scanAvailable: seatPluginInstalled && ticketSeat.isEmpty && entry.title == "我的预约",
                    close: { review = nil },
                    action: { next, arrived in
                        review = nil
                        perform(next, arrived: arrived)
                    },
                    option: { key in
                        review = nil
                        if key == "change" {
                            changing = true
                        } else if key == "scan" {
                            menu("scan")
                        } else {
                            perform(.manage(key))
                        }
                    }
                ).id(entry.id).transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: review?.id)
        .sheet(isPresented: $scanner) {
            SeatScanner { item in
                guard let item else {
                    review = LibraryReview(title: "无法识别座位", message: "请扫描图书馆的座位二维码，或在地图中输入座位号。")
                    return
                }
                showMap = true
                scan = item
            }
        }
        .task {
            let initial = revision
            if let reply = try? await session.library.run(
                session, params: ["action": "current"], interactive: false),
                initial == revision, !Task.isCancelled, session.sessionID == login
            {
                setTicket(reply["data"] as? SchoolSession.Payload)
            }
        }
        .task(id: requestID) { if !showMap { await load(requestID) } }
        .onDisappear { if !scanner { operation?.cancel() } }
    }

    private func menu(_ key: String) {
        guard !booking, review == nil else { return }
        switch key {
        case "mine": perform(.current)
        case "scan": scanner = true
        case "list":
            mapReady = false
            showMap = false
            refresh(clearAreas: true)
        default: break
        }
    }
    private func setTicket(_ data: SchoolSession.Payload?) {
        let ticket = data?["ticket"] as? SchoolSession.Payload
        ticketSeat = ticket?["seat"] as? String ?? ""
        canChange = data?["autoCheckin"] as? String != "unverified" && ticket?["canChange"] as? Bool == true
    }
    private func choose(_ floor: String, _ area: String, _ seat: String, scanned: Bool = false) {
        guard review == nil, !booking else { return }
        scannedPreview = scanned
        perform(.prepare(floor: floor, area: area, seat: seat, change: changing || canChange))
    }

    @ViewBuilder private var filtersAndSeats: some View {
        Picker(
            "校区",
            selection: Binding(
                get: { campus },
                set: {
                    guard $0 != campus else { return }
                    campus = $0
                    level = $0.floors.lowerBound
                    area = ""
                    refresh(clearAreas: true)
                })
        ) {
            ForEach(LibraryCampus.allCases, id: \.self) { Text($0.title).tag($0) }
        }.pickerStyle(.segmented)
        Picker(
            "楼层",
            selection: Binding(
                get: { level },
                set: {
                    guard $0 != level else { return }
                    level = $0
                    area = ""
                    refresh(clearAreas: true)
                })
        ) {
            ForEach(Array(campus.floors), id: \.self) { Text("\($0) 层").tag($0) }
        }.pickerStyle(.segmented)
        if !areas.isEmpty {
            Picker(
                "分区",
                selection: Binding(
                    get: { area },
                    set: {
                        area = $0
                        refresh()
                    })
            ) {
                ForEach(areas) { Text($0.name).tag($0.id) }
            }.pickerStyle(.menu).frame(maxWidth: .infinity).padding(6).glass()
        }
        if loading || booking { ProgressView() }
        if let problem {
            Text(problem).foregroundStyle(muted)
            Button("重试") { refresh() }
        } else if !loading {
            if areas.isEmpty { Text("该层暂无可查询区域") } else { seatList }
        }
        Spacer(minLength: 0)
    }

    private var seatList: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                Label("\(seats.count) 个空座", systemImage: "book").font(.title2.bold())
                Text("仅反映当前情况，不代表可预约座位。").font(.footnote).foregroundStyle(muted)
            }.frame(maxWidth: .infinity, alignment: .leading).padding().glass()
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 77))], spacing: 8) {
                ForEach(seats, id: \.self) { seat in
                    Button {
                        choose(floor, area, seat)
                    } label: {
                        Text(seat).frame(maxWidth: .infinity, minHeight: 44).glass(12)
                    }
                }
            }
        }
    }

    private func refresh(clearAreas: Bool = false) {
        // Clear the directory on refresh, keeping this floor's chosen ID until the new list arrives.
        if clearAreas { areas = [] }
        problem = nil
        loading = true
        seats = []
        requestID = UUID()
    }

    @MainActor private func load(_ id: UUID) async {
        guard session.sessionID == login, !Task.isCancelled else { return }
        defer { if id == requestID { loading = false } }
        do {
            if areas.isEmpty {
                let response = try await session.library.run(
                    session, kind: "areas", params: ["floor": floor], interactive: true)
                guard id == requestID, session.sessionID == login, !Task.isCancelled else { return }
                guard let rows = response["data"] as? [[String: Any]] else { throw CocoaError(.coderReadCorrupt) }
                areas = try JSONDecoder().decode(
                    [LibraryArea].self, from: JSONSerialization.data(withJSONObject: rows))
                if !areas.contains(where: { $0.id == area }) { area = areas.first?.id ?? "" }
            }
            guard !area.isEmpty else { return }
            let response = try await session.library.run(
                session, kind: "seats", params: ["floor": floor, "area": area], interactive: true)
            guard id == requestID, session.sessionID == login, !Task.isCancelled else { return }
            guard let rows = response["data"] as? [String] else { throw CocoaError(.coderReadCorrupt) }
            seats = rows.sorted()
        } catch {
            guard id == requestID, !Task.isCancelled else { return }
            problem = error is SessionError ? LibraryReview.reason(error) : Fault.seats.report()
        }
    }

    @MainActor private func perform(_ action: LibraryAction, arrived: Bool = false) {
        guard !booking, session.sessionID == login else { return }
        revision += 1
        booking = true
        operation = Task { @MainActor in
            defer { booking = false }
            guard session.sessionID == login, !Task.isCancelled else { return }
            do {
                let (result, data) = try await session.library.perform(
                    action, session: session, arrived: arrived && automatic)
                guard session.sessionID == login, !Task.isCancelled else { return }
                if action == .current || action.writes { setTicket(data) }
                review = result
            } catch {
                guard session.sessionID == login, !Task.isCancelled else { return }
                if action.writes { setTicket(nil) }
                let controlsUnknown = (error as? SessionError)?.fault == .controls
                review = LibraryReview(
                    title: "图书馆", message: LibraryReview.reason(error, writing: action.writes),
                    next: action.writes || controlsUnknown ? .current : nil, button: "查询我的预约")
            }
            if action.writes {
                changing = false
                refresh()
            }
        }
    }
}

private struct BookingDialog: View {
    let entry: LibraryReview
    let automatic, scanned, scanAvailable: Bool
    let close: () -> Void
    let action: (LibraryAction, Bool) -> Void
    let option: (String) -> Void
    @State private var arrived = false

    private var booking: Bool {
        if case .confirm(_, "book") = entry.next { return true }
        return false
    }

    var body: some View {
        ZStack {
            Color.black.opacity(0.26).ignoresSafeArea().onTapGesture(perform: close)
            ViewThatFits(in: .vertical) {
                card
                ScrollView { card }
            }
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 26))
            .overlay(RoundedRectangle(cornerRadius: 26).stroke(.white, lineWidth: 1))
            .frame(maxWidth: 320).padding(Spacing.page)
        }.accessibilityAddTraits(.isModal)
    }
    private var card: some View {
        VStack(alignment: .leading, spacing: Spacing.related) {
            Text(booking && scanned ? "扫码确认" : entry.title).font(.title3.bold())
            Text(entry.message).font(.body).frame(maxWidth: .infinity, alignment: .leading)
                .padding(14).background(.white.opacity(0.7), in: RoundedRectangle(cornerRadius: 16)).padding(.top, Spacing.caption)
            if booking && automatic {
                Toggle("我已到馆，预约后自动签到", isOn: $arrived).font(.subheadline)
            }
            if scanAvailable { Button("扫码选座") { option("scan") } }
            ForEach(entry.offered, id: \.self) { value in
                Button(LibraryAction.labels[value] ?? value) { option(value) }
                    .buttonStyle(.bordered).buttonBorderShape(.capsule)
                    .padding(.top, value == "cancel" ? Spacing.related : 0)
            }
            HStack {
                Button("返回", action: close).frame(maxWidth: .infinity, minHeight: 44)
                    .background(.white.opacity(0.7), in: Capsule())
                if let next = entry.next {
                    Button {
                        action(next, booking && automatic && arrived)
                    } label: {
                        Text(booking && automatic && arrived ? "预约并签到" : entry.button)
                            .frame(maxWidth: .infinity, minHeight: 34)
                    }.foregroundStyle(.white).buttonStyle(.borderedProminent).buttonBorderShape(.capsule)
                }
            }.padding(.top, Spacing.related)
        }.padding(Spacing.action)
    }
}
