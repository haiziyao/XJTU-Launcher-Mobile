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

// Only the server's short-lived draft can lead to a mutation. Keep it in
// memory and bind it to the same login, including after reauthentication.
enum LibraryAction: Equatable {
    case current
    case prepare(floor: String, area: String, seat: String)
    case prepareCancel
    case confirm(token: UInt64, cancelling: Bool)

    var params: [String: Any] {
        switch self {
        case .current: return ["action": "current"]
        case .prepare(let floor, let area, let seat):
            return ["action": "prepare", "floor": floor, "area": area, "seat": seat]
        case .prepareCancel: return ["action": "prepareCancel"]
        case .confirm(let token, _): return ["action": "confirm", "token": token, "confirmed": true]
        }
    }

    var writes: Bool {
        if case .confirm = self { return true }
        return false
    }
}

struct LibraryReview: Identifiable {
    let id = UUID()
    let title, message: String
    var next: LibraryAction?
    var button = "关闭"
    static let unknown = "未能核实学校记录，请先查询我的预约，避免重复提交。"

    static func parse(_ data: [String: Any], for action: LibraryAction) -> Self {
        let invalid = Self(title: "图书馆", message: unknown)
        switch action {
        case .prepare, .prepareCancel:
            guard let token = data["token"] as? UInt64, token > 0,
                let cancel = data["cancel"] as? Bool, cancel == (action == .prepareCancel),
                let area = data["area"] as? String, let seat = data["seat"] as? String,
                !area.isEmpty, !seat.isEmpty
            else { return invalid }
            if case .prepare(_, _, let expected) = action, seat != expected { return invalid }
            return Self(
                title: cancel ? "确认取消预约？" : "现在预约这个座位？",
                message: "\(area) · \(seat)", next: .confirm(token: token, cancelling: cancel),
                button: cancel ? "确认取消" : "确认预约")
        case .confirm(_, true):
            guard data["result"] as? String == "cancelled" else { return invalid }
            return Self(title: "已取消预约", message: "学校系统已无当前预约。")
        case .current, .confirm(_, false):
            if action == .current && data["ticket"] is NSNull {
                return Self(title: "我的预约", message: "暂无预约")
            }
            guard action == .current || data["result"] as? String == "booked",
                let ticket = data["ticket"] as? [String: Any],
                let area = ticket["area"] as? String, let seat = ticket["seat"] as? String,
                !area.isEmpty, !seat.isEmpty
            else { return invalid }
            let canCancel = ticket["canCancel"] as? Bool == true
            return Self(
                title: action == .current ? "我的预约" : "预约成功",
                message: "\(area) · \(seat)\n" + (ticket["state"] as? String ?? ""),
                next: canCancel ? .prepareCancel : nil, button: canCancel ? "取消预约" : "关闭")
        }
    }

    static func reason(_ error: Error, writing: Bool = false) -> String {
        switch (error as? SessionError)?.code {
        case "LibraryUnknown": return unknown
        case "LibraryTaken": return "该座位已不可用，请刷新后重新选择。"
        case "LibraryArea": return "分区信息已变化，请刷新后重新选择。"
        case "LibraryExisting": return "已有预约，请先查看我的预约。"
        case "LibraryNoCancel", "LibraryChanged": return "当前记录已变化或不允许取消。"
        case "LibraryExpired": return "确认已失效，请重新查看。"
        case "LibraryBusy": return "正在处理上一次请求。"
        case "LibraryLogin": return "图书馆需要重新登录，请重新认证后重试。"
        case "LibraryDenied": return "图书馆拒绝了本次查询。"
        case "Parse": return writing ? unknown : "学校返回的座位信息暂时无法识别。"
        case "Rejected": return "该座位暂不支持即时预约。"
        default: return writing ? unknown : error.localizedDescription
        }
    }
}

private let seatPluginInstalled =
    Bundle.main.url(
        forResource: "index", withExtension: "html", subdirectory: "seat-plugin") != nil

struct LibraryView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var sampleSeat: String?
    @EnvironmentObject private var session: SchoolSession

    var body: some View {
        Group {
            if let id = session.sessionID {
                LibrarySeats(login: id).id(id)
            } else if seatPluginInstalled {
                VStack(spacing: 8) {
                    Text("示例空座 · 离线体验，不能预约").font(.subheadline.bold()).padding(10).glass()
                    SeatMapView(onSeat: { _, _, seat in sampleSeat = seat }, onClose: { dismiss() })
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
    @State private var campus = LibraryCampus.xingqing
    @State private var level = 2
    @State private var areas: [LibraryArea] = []
    @State private var area = ""
    @State private var seats: [String] = []
    @State private var requestID = UUID()
    @State private var loading = true
    @State private var problem: String?
    @State private var booking = false
    @State private var review: LibraryReview?
    @State private var operation: Task<Void, Never>?

    private var floor: String { "\(campus.rawValue)\(level)floor" }

    var body: some View {
        VStack(spacing: 12) {
            HStack {
                Button("我的预约") { perform(.current) }
                Spacer()
                if seatPluginInstalled {
                    Button(showMap ? "座位列表" : "座位地图") {
                        showMap.toggle()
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
            if showMap {
                if booking { ProgressView() }
                SeatMapView(
                    onSeat: { floor, area, seat in
                        guard showMap, review == nil else { return }
                        perform(.prepare(floor: floor, area: area, seat: seat))
                    }, onClose: { if !booking { dismiss() } }
                )
                .id(requestID)
                .allowsHitTesting(!booking)
            } else {
                filtersAndSeats
            }
        }
        .disabled(booking)
        .task(id: requestID) { if !showMap { await load(requestID) } }
        .onDisappear { operation?.cancel() }
        .alert(item: $review) { entry in
            guard let next = entry.next else {
                return Alert(
                    title: Text(entry.title), message: Text(entry.message),
                    dismissButton: .default(Text("关闭")))
            }
            return Alert(
                title: Text(entry.title), message: Text(entry.message),
                primaryButton: .default(Text(entry.button)) { perform(next) },
                secondaryButton: .cancel(Text("返回")))
        }
    }

    @ViewBuilder private var filtersAndSeats: some View {
        Picker(
            "校区",
            selection: Binding(
                get: { campus },
                set: {
                    campus = $0
                    level = $0.floors.lowerBound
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
                    level = $0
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
                        perform(.prepare(floor: floor, area: area, seat: seat))
                    } label: {
                        Text(seat).frame(maxWidth: .infinity, minHeight: 44).glass(12)
                    }
                }
            }
        }
    }

    private func refresh(clearAreas: Bool = false) {
        if clearAreas {
            area = ""
            areas = []
        }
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
                let response = try await session.campus("areas", params: ["floor": floor], interactive: true)
                guard id == requestID, session.sessionID == login, !Task.isCancelled else { return }
                guard let rows = response["data"] as? [[String: Any]] else { throw CocoaError(.coderReadCorrupt) }
                areas = try JSONDecoder().decode(
                    [LibraryArea].self, from: JSONSerialization.data(withJSONObject: rows))
                area = areas.first?.id ?? ""
            }
            guard !area.isEmpty else { return }
            let response = try await session.campus(
                "seats", params: ["floor": floor, "area": area], interactive: true)
            guard id == requestID, session.sessionID == login, !Task.isCancelled else { return }
            guard let rows = response["data"] as? [String] else { throw CocoaError(.coderReadCorrupt) }
            seats = rows.sorted()
        } catch {
            guard id == requestID, !Task.isCancelled else { return }
            problem = LibraryReview.reason(error)
        }
    }

    @MainActor private func perform(_ action: LibraryAction) {
        guard !booking, session.sessionID == login else { return }
        booking = true
        operation = Task { @MainActor in
            defer { booking = false }
            guard session.sessionID == login, !Task.isCancelled else { return }
            let result: LibraryReview
            do {
                let response = try await session.campus(
                    "libraryBooking", params: action.params,
                    interactive: !action.writes)
                result = LibraryReview.parse(response["data"] as? [String: Any] ?? [:], for: action)
            } catch {
                result = LibraryReview(title: "图书馆", message: LibraryReview.reason(error, writing: action.writes))
            }
            guard session.sessionID == login, !Task.isCancelled else { return }
            if action.writes { refresh() }
            review = result
        }
    }
}
