import Foundation

// Only the server's short-lived draft can lead to a mutation. Keep it in
// memory and bind it to the same login, including after reauthentication.
enum LibraryAction: Equatable {
    case current
    case prepare(floor: String, area: String, seat: String, change: Bool = false)
    case manage(String)
    case confirm(token: UInt64, operation: String)

    static let labels = [
        "book": "预约", "change": "换座", "cancel": "取消预约", "checkin": "入馆签到", "leave": "中途离开", "return": "中途返回",
    ]
    var params: [String: Any] {
        switch self {
        case .current: return ["action": "current"]
        case .prepare(let floor, let area, let seat, let change):
            return ["action": change ? "prepareChange" : "prepare", "floor": floor, "area": area, "seat": seat]
        case .manage(let key): return ["action": "prepare" + key.capitalized]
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
    var offered = [String]()
    var fault: Fault?
    static let unknown = "未能核实学校记录，请先查询我的预约，避免重复提交。"

    static func parse(_ data: [String: Any], for action: LibraryAction) -> Self {
        let invalid: Self
        switch action {
        case .current: invalid = Self(title: "我的预约", message: Fault.record.message, fault: .record)
        case .confirm:
            invalid = Self(
                title: "图书馆", message: unknown + "\n" + Fault.booking.message,
                next: .current, button: "查询记录", fault: .booking)
        case .prepare, .manage:
            invalid = Self(title: "无法确认操作", message: Fault.draft.message, fault: .draft)
        }
        func location(_ row: [String: Any]) -> String? {
            guard let area = row["area"] as? String, let seat = row["seat"] as? String,
                !area.isEmpty, !seat.isEmpty
            else { return nil }
            return "\(area) · \(seat)"
        }
        switch action {
        case .prepare, .manage:
            let expected: String
            switch action {
            case .prepare(_, _, let seat, let change):
                guard data["seat"] as? String == seat else { return invalid }
                expected = change ? "change" : "book"
            case .manage(let key): expected = key
            default: return invalid
            }
            // Core 0.3.0 uses cancel=false with no operation field for a new booking.
            let op =
                data["operation"] as? String
                ?? (data["operation"] == nil && data["cancel"] as? Bool == false ? "book" : "")
            guard let token = data["token"] as? UInt64, token > 0, op == expected,
                let label = LibraryAction.labels[op], var message = location(data)
            else { return invalid }
            if op == "change" {
                guard let from = data["from"] as? [String: Any], let old = location(from) else { return invalid }
                message = "原座位  " + old + "\n新座位  " + message + "\n将直接申请换座，无需先取消。"
            }
            if op == "cancel" { message += "\n确认后将释放当前座位。" }
            return Self(
                title: "确认" + label + "？", message: message,
                next: .confirm(token: token, operation: op), button: "确认" + label)
        case .current, .confirm:
            var title = "我的预约"
            if case .confirm(_, let op) = action {
                let result = data["result"] as? String
                if result == "rejected" {
                    let reason = (data["reason"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                    let safe =
                        (1...150).contains(reason.count)
                        && reason.rangeOfCharacter(from: .controlCharacters.union(.init(charactersIn: "<>")))
                            == nil
                    return Self(
                        title: "学校未受理", message: safe ? reason : "请查询我的预约",
                        next: .current, button: "查询记录")
                }
                switch (op, result) {
                case ("cancel", "cancelled"): return Self(title: "已取消预约", message: "学校系统已无当前预约。")
                case ("book", "booked"): title = "预约成功"
                case ("change", "changed"): title = "已换座"
                case (_, "refreshed") where data["operation"] as? String == op: title = "预约状态已更新"
                default: return invalid
                }
            } else if data["ticket"] is NSNull {
                return Self(title: title, message: "暂无预约")
            }
            guard let ticket = data["ticket"] as? [String: Any], let seat = location(ticket) else {
                return invalid
            }
            let offered = ticket["actions"] as? [String] ?? []
            var options = ["checkin", "leave", "return"].filter(offered.contains)
            if ticket["canCancel"] as? Bool == true { options.append("cancel") }
            if ticket["canChange"] as? Bool == true { options.insert("change", at: 0) }
            var message = seat + "\n" + (ticket["state"] as? String ?? "")
            let fault: Fault? = ticket["unrecognizedAction"] as? Bool == true ? .controls : nil
            switch data["autoCheckin"] as? String {
            case "verified": title = "预约成功，已签到"
            case "unavailable" where fault == nil: message += "\n学校未提供线上签到入口，请查看入馆要求。"
            case "unverified":
                // The ticket still describes the state before check-in. Its buttons are no longer reliable.
                return Self(title: title, message: seat + "\n签到结果未确认，请先重新查询预约状态。",
                            next: .current, button: "查询我的预约")
            case "rejected": message += "\n签到未成功，请查看入馆要求。"
            default: break
            }
            if let fault {
                return Self(title: title, message: message + "\n" + fault.message,
                            next: .current, button: "查询我的预约", offered: options, fault: fault)
            }
            if !options.contains("cancel") {
                message += "\n学校当前未提供取消入口。"
            }
            return Self(title: title, message: message, offered: options)
        }
    }

    static func reason(_ error: Error, writing: Bool = false) -> String {
        if let fault = (error as? SessionError)?.fault {
            return (writing ? unknown + "\n" : "") + fault.message
        }
        switch (error as? SessionError)?.code {
        case "LibraryUnknown": return unknown
        case "LibraryRecordPage", "LibraryRecordFormat": return "当前预约记录无法识别，请到学校系统核对。"
        case "LibraryNoAction", "LibraryActionUnknown": return "学校未提供可识别的操作，请重新查询。"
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

// Parse only a seat label in the school format. Never navigate to the scanned URL.
struct SeatCode: Equatable, Identifiable {
    let id = UUID()
    let area: String
    let seat: String

    init?(_ text: String) {
        guard text.utf8.count <= 256,
            let prefix = ["https", "http"].map({ $0 + "://rg.lib.xjtu.edu.cn:8086/qavail/?" })
                .first(where: { text.hasPrefix($0) })
        else { return nil }
        let fields = text.dropFirst(prefix.count).split(separator: "&", omittingEmptySubsequences: false)
        guard fields.count == 2, let sp = fields.first(where: { $0.hasPrefix("sp=") }),
            let number = fields.first(where: { $0.hasPrefix("seat=") })
        else { return nil }
        area = String(sp.dropFirst(3))
        seat = String(number.dropFirst(5))
        let valid = CharacterSet(charactersIn: "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ_-")
        guard (1...64).contains(area.utf8.count), (1...32).contains(seat.utf8.count),
            seat.contains(where: \.isNumber), (seat + area).unicodeScalars.allSatisfy(valid.contains)
        else { return nil }
    }
}

// The Rust booking desk has a single draft per session. Keep the queue across
// map/list switches and refuse a second mutation instead of delaying its submission.
@MainActor final class LibraryQueue {
    typealias Payload = SchoolSession.Payload
    private var occupied = false
    private var mutating = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    func run(
        _ session: SchoolSession, kind: String = "libraryBooking", params: Payload,
        arrived: Bool = false, interactive: Bool = true
    ) async throws -> Payload {
        guard let login = session.sessionID else { throw SessionError("CredentialsRequired") }
        let action = params["action"] as? String ?? ""
        let read = ["areas", "seats"].contains(kind) || ["current", "snapshot"].contains(action)
        if !read {
            guard !mutating else { throw SessionError("LibraryBusy") }
            mutating = true
        }
        if occupied { await withCheckedContinuation { waiting.append($0) } }
        occupied = true
        defer {
            if !read { mutating = false }
            if waiting.isEmpty { occupied = false } else { waiting.removeFirst().resume() }
        }
        func send(_ input: Payload, _ allowPrompt: Bool) async throws -> Payload {
            try Task.checkCancellation()
            guard login == session.sessionID else { throw CancellationError() }
            let reply = try await session.campus(kind, params: input, interactive: allowPrompt)
            guard reply["status"] as? String == "ok" else { throw SessionError("Parse") }
            return reply
        }
        let prompt = interactive && action != "confirm"
        func request() async throws -> Payload {
            do { return try await send(params, prompt) } catch let failure as SessionError {
                let transient = ["LibraryLogin", "LibraryBusy", "Unavailable", "Parse"].contains(failure.code)
                guard
                    (read && transient)
                        || (["current", "prepare"].contains(action) && failure.code == "LibraryUnknown")
                else { throw failure }
                try await Task.sleep(for: .milliseconds(600))
                return try await send(params, prompt)
            }
        }
        let response: Payload
        do { response = try await request() } catch let issue as SessionError {
            let fault: Fault?
            if ["LibraryUnknown", "Parse", "Network", "Unavailable", "Http", "Unexpected"].contains(issue.code) {
                switch action {
                case "confirm": fault = .booking
                case "prepare", "prepareChange": fault = issue.code == "LibraryUnknown" ? .record : .seats
                case "snapshot", "": fault = .seats
                default: fault = .record
                }
            } else { fault = issue.fault }
            if let fault, !Task.isCancelled {
                session.feedback?.record(fault)
                throw SessionError(issue.code, fault: fault)
            }
            throw issue
        }
        guard arrived, action == "confirm", params["confirmed"] as? Bool == true,
            var data = response["data"] as? Payload, data["result"] as? String == "booked",
            let ticket = data["ticket"] as? Payload
        else { return response }
        func matches(_ other: Payload) -> Bool {
            ["area", "seat"].allSatisfy {
                guard let item = ticket[$0] as? String, !item.isEmpty else { return false }
                return item == other[$0] as? String
            }
        }
        // Preserve the verified booking even when the independent check-in cannot be verified.
        var result = response
        data["autoCheckin"] = "unavailable"
        if (ticket["actions"] as? [String])?.contains("checkin") == true {
            data["autoCheckin"] = "unverified"
            if let draft = try? await send(["action": "prepareCheckin"], false)["data"] as? Payload,
                matches(draft), draft["operation"] as? String == "checkin",
                let token = draft["token"] as? UInt64, token > 0,
                let checked = try? await send(["action": "confirm", "confirmed": true, "token": token], false)[
                    "data"] as? Payload
            {
                if checked["result"] as? String == "rejected" {
                    data["autoCheckin"] = "rejected"
                } else if checked["operation"] as? String == "checkin",
                    checked["result"] as? String == "refreshed",
                    let updated = checked["ticket"] as? Payload, matches(updated)
                {
                    data["ticket"] = updated
                    data["autoCheckin"] = "verified"
                }
            }
        }
        result["data"] = data
        return result
    }

    func perform(_ action: LibraryAction, session: SchoolSession, arrived: Bool = false) async throws
        -> (LibraryReview, Payload)
    {
        let reply: Payload
        do {
            reply = try await run(session, params: action.params, arrived: arrived)
        } catch let failure as SessionError {
            guard case .prepare(let floor, let area, let seat, false) = action, failure.code == "LibraryExisting"
            else { throw failure }
            return try await perform(
                .prepare(floor: floor, area: area, seat: seat, change: true), session: session)
        }
        let data = reply["data"] as? Payload ?? [:]
        let review = LibraryReview.parse(data, for: action)
        if let fault = review.fault { session.feedback?.record(fault) }
        return (review, data)
    }
}
