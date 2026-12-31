import Foundation

/// The bridge returns both typed records and a complete display card. Sorting or
/// filtering previews must never change which card owns a link or an identifier.
struct ServiceBatch {
    typealias Object = [String: Any]
    struct Entry: Identifiable {
        let id: Int
        let title: String
        var subtitle: String = ""
        var detail: String = ""
        var group: String?
        var badge: String?
        var alert = false
        var day: String?
        var order = ""
    }

    let rows: [Entry]
    let groupTitle: String?
    let groups: [String]

    static func items(_ data: Any?) -> [Object]? {
        if let rows = data as? [Object] { return rows }
        guard let body = data as? Object else { return nil }
        for key in ["rows", "records", "items", "teacherData", "dataList"] {
            if let rows = body[key] as? [Object] { return rows }
        }
        return nil
    }

    static func more(kind: String, data: Any?, page: Int, count: Int) -> Bool {
        let limit = ["textbooks", "runningRecords"].contains(kind) ? 200 : 10000
        guard count > 0, (1..<limit).contains(page) else { return false }
        let body = data as? Object ?? [:]
        func number(_ key: String) -> Int? {
            let value = (body[key] as? Int) ?? (body[key] as? String).flatMap(Int.init)
            return value.flatMap { $0 >= 0 ? $0 : nil }
        }
        if let pages = number("pages") { return page < pages }
        let known = ["teachers": 20, "textbooks": 20, "drive": 30, "venueProjects": 8, "venueOrders": 20]
        guard let size = number("page_size") ?? known[kind], (1...10000).contains(size) else { return true }
        if let total = number(kind == "teachers" ? "totalnum" : "total") {
            return (page - 1) * size + count < total
        }
        return count >= size
    }

    init?(kind: String, data: Any?, cardCount: Int) {
        guard cardCount > 0, let records = Self.items(data), records.count == cardCount else { return nil }
        switch kind {
        case "attendance": groupTitle = "本页全部课程"
        case "punches": groupTitle = "本页全部地点"
        case "busLines": groupTitle = "全部方向"
        case "drive": groupTitle = "本页全部类型"
        case "teachers": groupTitle = "本页全部院系"
        case "textbooks": groupTitle = "本页全部出版社"
        case "departments": groupTitle = nil
        default: return nil
        }
        let dateFormat = CampusPage.formatter("yyyy-MM-dd")
        var projected: [Entry] = []
        for (index, record) in records.enumerated() {
            func text(_ keys: String...) -> String? {
                for key in keys {
                    let value = (record[key] as? String) ?? (record[key] as? NSNumber)?.stringValue
                    if let value = value?.trimmingCharacters(in: .whitespacesAndNewlines),
                        !value.isEmpty, value != "-", value.lowercased() != "null" { return value }
                }
                return nil
            }
            func line(_ values: String?...) -> String {
                values.compactMap { $0 }.joined(separator: " · ")
            }
            let item: Entry
            switch kind {
            case "attendance":
                guard let date = text("date") else { return nil }
                let parsed = dateFormat.date(from: date).map { dateFormat.string(from: $0) }
                let start = text("start"), end = text("end")
                var period: String?
                if let start, let end, start != end { period = "第 \(start)–\(end) 节" }
                else if let start { period = start == end ? "第 \(start) 节" : "从第 \(start) 节起" }
                else if let end { period = "至第 \(end) 节" }
                let status = text("status") ?? "状态未提供"
                item = Entry(id: index, title: text("course") ?? "课程名未提供",
                    subtitle: line(date, text("week").map { "第 \($0) 周" }, period),
                    detail: line(text("place"), text("teacher")), group: text("course"), badge: status,
                    alert: ["缺勤", "旷课", "缺课", "迟到", "早退", "异常", "无效"].contains(status),
                    day: date == parsed ? date : nil)
            case "punches":
                guard let time = text("time") else { return nil }
                let valid = record["valid"] as? Bool
                item = Entry(id: index, title: time, subtitle: text("place") ?? "地点未提供",
                    group: text("place"), badge: valid.map { $0 ? "有效" : "无效" } ?? "有效性未知",
                    alert: valid == false)
            case "busLines":
                let from = text("departureStation", "startStation", "from")
                let to = text("arrivalStation", "endStation", "to")
                let name = text("lineName", "routeName", "runPlanName")
                let direction = from.flatMap { a in to.map { a + " → " + $0 } } ?? name
                guard let direction else { return nil }
                let stops = (record["stations"] ?? record["wayStationTimes"]) as? [Object] ?? []
                func stopTime(_ stop: Object?, _ station: String?) -> String? {
                    guard let station, stop?["wayStation"] as? String == station else { return nil }
                    return (stop?["time"] ?? stop?["wayStationTime"]) as? String
                }
                let departure = text("runTime", "departureTime", "departTime", "busTime") ?? stopTime(stops.first, from)
                let arrival = text("arrivalTime") ?? stopTime(stops.last, to)
                let total = text("seatCount").flatMap(Int.init)
                let used = text("usedSeatCount").flatMap(Int.init)
                var left = text("remain").flatMap(Int.init).flatMap { $0 >= 0 ? $0 : nil }
                if left == nil, let total, let used, used >= 0, total >= used { left = total - used }
                let clock = departure.flatMap(Self.clock)
                item = Entry(id: index, title: direction,
                    subtitle: line((clock ?? departure).map { $0 + " 发车" },
                        arrival.map { (Self.clock($0) ?? $0) + " 到达" }),
                    detail: name == direction ? "" : (name ?? ""), group: direction,
                    badge: left.map { "余 \($0) 座" }, order: clock ?? "99:99")
            case "drive":
                guard let name = text("name"), let folder = record["is_folder"] as? Bool else { return nil }
                let size = text("size").flatMap(Int64.init).flatMap {
                    $0 >= 0 ? ByteCountFormatter.string(fromByteCount: $0, countStyle: .file) : nil
                }
                item = Entry(id: index, title: name, subtitle: folder ? "文件夹" : (size ?? "大小未提供"),
                    group: folder ? "文件夹" : "文件", order: folder ? "0" : "1")
            case "teachers":
                guard let name = text("name") else { return nil }
                item = Entry(id: index, title: name, subtitle: line(text("department"), text("professionalTitle")),
                    detail: line(text("office"), text("phone")), group: text("department"))
            case "departments":
                guard let name = text("name") else { return nil }
                item = Entry(id: index, title: name, subtitle: text("phone") ?? "电话未提供")
            case "textbooks":
                guard let name = text("title", "bookName", "name") else { return nil }
                item = Entry(id: index, title: name, subtitle: line(text("author"), text("publisher")),
                    detail: text("isbn").map { "ISBN  " + $0 } ?? "", group: text("publisher"))
            default: return nil
            }
            projected.append(item)
        }
        rows = projected.sorted { ($0.order, $0.id) < ($1.order, $1.id) }
        groups = Set(projected.compactMap(\.group)).sorted { $0.localizedStandardCompare($1) == .orderedAscending }
    }

    static func clock(_ time: String) -> String? {
        let parts = time.components(separatedBy: ":")
        guard parts.count == 2 || (parts.count == 3 && parts[2] == "00"),
            (1...2).contains(parts[0].count), parts[1].count == 2,
            let h = Int(parts[0]), let m = Int(parts[1]), (0..<24).contains(h), (0..<60).contains(m)
        else { return nil }
        return String(format: "%02d:%02d", h, m)
    }

    func filtered(group: String?, flagged: Bool, keyword: String) -> [Entry] {
        let keyword = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        return rows.filter { row in
            (group == nil || row.group == group) && (!flagged || row.alert)
                && (keyword.isEmpty || row.title.localizedCaseInsensitiveContains(keyword)
                    || row.subtitle.localizedCaseInsensitiveContains(keyword))
        }
    }
}
