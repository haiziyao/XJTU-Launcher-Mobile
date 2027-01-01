import CryptoKit
import Foundation

// Only single dated occurrences can be modified. Never write to a school service.
struct CourseOccurrence: Codable, Hashable {
    let day: Int
    let title: String
    let room: String
    let start: Int
    let end: Int

    init(day: Int, title: String, room: String, start: Int, end: Int) {
        self.day = day
        self.title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        self.room = room.trimmingCharacters(in: .whitespacesAndNewlines)
        self.start = start
        self.end = end
    }

    init(day: Int, lesson: DemoLesson) {
        self.init(
            day: day, title: lesson.title, room: lesson.room ?? "", start: Int(lesson.start), end: Int(lesson.end))
    }

    var valid: Bool {
        !title.isEmpty && (1...16).contains(start) && start <= end && end <= 16
            && (-25567...84370).contains(day)  // 1900-01-01 through 2200-12-31
    }

    var lesson: DemoLesson {
        DemoLesson(
            date: CampusDay.iso(day), title: title, room: room.isEmpty ? nil : room, start: UInt8(start), end: UInt8(end))
    }

    func overlaps(_ other: CourseOccurrence) -> Bool {
        day == other.day && start <= other.end && other.start <= end
    }
}

struct CourseChange: Codable, Identifiable {
    let id: UUID
    let original: CourseOccurrence?
    let replacement: CourseOccurrence?
}

struct CourseEdits {
    private(set) var changes: [CourseChange] = []
    private(set) var error: String?
    private(set) var ready = false
    private var file: URL?

    init(scope: String = "", directory: URL? = nil) {
        guard !scope.isEmpty else { return }
        do {
            let base =
                try directory
                ?? FileManager.default.url(
                    for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
            var folder = base.appendingPathComponent("CourseEdits", isDirectory: true)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            #if os(iOS)
                var flags = URLResourceValues()
                flags.isExcludedFromBackup = true
                try folder.setResourceValues(flags)
            #endif
            let key = SHA256.hash(data: Data(scope.utf8)).map { String(format: "%02x", $0) }.joined()
            let url = folder.appendingPathComponent(key + ".json")
            file = url
            if FileManager.default.fileExists(atPath: url.path) {
                let rows = try JSONDecoder().decode([CourseChange].self, from: Data(contentsOf: url))
                guard
                    rows.allSatisfy({ row in
                        row.original != row.replacement && row.original?.valid != false
                            && row.replacement?.valid != false
                    })
                else { throw CocoaError(.fileReadCorruptFile) }
                changes = rows
            }
            ready = true
        } catch {
            self.error = "无法读取本地修改，已保留原文件。"
        }
    }

    func merged(_ source: [Int: [DemoLesson]]) -> [Int: [DemoLesson]] {
        guard !changes.isEmpty else { return source }
        var rows = source
        for change in changes {
            if let old = change.original {
                rows[old.day]?.removeAll { CourseOccurrence(day: old.day, lesson: $0) == old }
                if rows[old.day]?.isEmpty == true { rows.removeValue(forKey: old.day) }
            }
        }
        for change in changes {
            if let new = change.replacement,
                rows[new.day]?.contains(where: { CourseOccurrence(day: new.day, lesson: $0) == new }) != true
            {
                rows[new.day, default: []].append(new.lesson)
                rows[new.day]?.sort { $0.start < $1.start }
            }
        }
        return rows
    }

    mutating func revise(_ old: CourseOccurrence?, to new: CourseOccurrence?) -> Bool {
        guard new?.valid != false, old != new else { return false }
        // Reject a second edit targeting an existing local occurrence. Otherwise
        // the merged list hides one change and a later delete can reveal it again.
        if let new, changes.contains(where: { $0.replacement == new }) { return false }
        var next = changes
        var original = old
        if let old, let i = next.firstIndex(where: { $0.replacement == old }) {
            original = next.remove(at: i).original
        }
        if original != new { next.append(CourseChange(id: UUID(), original: original, replacement: new)) }
        return commit(next)
    }

    mutating func undo(_ id: UUID) -> Bool {
        commit(changes.filter { $0.id != id })
    }

    private mutating func commit(_ next: [CourseChange]) -> Bool {
        guard ready, let file else { return false }
        do {
            let data = try JSONEncoder().encode(next)
            #if os(iOS)
                try data.write(to: file, options: [.atomic, .completeFileProtection])
            #else
                try data.write(to: file, options: .atomic)
            #endif
            changes = next
            error = nil
            return true
        } catch {
            self.error = "无法保存本地修改，请重试。"
            return false
        }
    }
}

struct CourseBlock: Identifiable {
    var id: Int { courses[0].start }
    var courses: [CourseOccurrence]
    var end: Int

    var tile: DemoLesson {
        let first = courses[0]
        guard courses.count > 1 else { return first.lesson }
        return CourseOccurrence(day: first.day, title: "\(courses.count)门冲突", room: "点开查看", start: id, end: end)
            .lesson
    }

    // A chain of overlapping lessons is one tap target, including overlaps through a third lesson.
    static func group(day: Int, lessons: [DemoLesson]) -> [CourseBlock] {
        var blocks: [CourseBlock] = []
        for lesson in lessons.sorted(by: { $0.start < $1.start }) {
            let item = CourseOccurrence(day: day, lesson: lesson)
            guard item.valid else { continue }
            if let last = blocks.indices.last, item.start <= blocks[last].end {
                blocks[last].courses.append(item)
                blocks[last].end = max(item.end, blocks[last].end)
            } else {
                blocks.append(CourseBlock(courses: [item], end: item.end))
            }
        }
        return blocks
    }
}
