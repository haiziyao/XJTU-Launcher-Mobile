import SwiftUI

enum CourseSheet: Identifiable {
    case details([CourseOccurrence])
    case add(Int, Int)
    case history

    // A landscape cell can contain two consecutive single-period classes.
    static func hasConflict(_ items: [CourseOccurrence]) -> Bool {
        items.indices.contains { index in
            items.dropFirst(index + 1).contains(where: items[index].overlaps)
        }
    }

    var id: String {
        switch self {
        case .details: "details"
        case .add: "add"
        case .history: "history"
        }
    }
}

struct CoursePanel: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    @Environment(\.dismiss) private var dismiss
    let sheet: CourseSheet
    let scope: String
    @State private var deleting: CourseChange?

    private func revert(_ change: CourseChange) {
        if model.accountScope == scope, model.courseEdits.changes.contains(where: { $0.id == change.id }),
            model.courseEdits.undo(change.id), model.courseEdits.changes.isEmpty {
            dismiss()
        }
    }

    var body: some View {
        NavigationStack {
            Group {
                if model.accountScope != scope {
                    EmptyView()
                } else {
                    switch sheet {
                    case .details(let items):
                        List {
                            ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                                Section {
                                    Text(item.title).font(.headline)
                                    Label(
                                        "\(Day.label(item.day)) 星期\(Day.weekdays[item.day - Day.monday(item.day)]) · 第 \(item.start)–\(item.end) 节",
                                        systemImage: "calendar")
                                    Label(
                                        item.room.isEmpty ? "地点待定" : item.room, systemImage: "mappin.and.ellipse")
                                    if model.courseEdits.ready {
                                        NavigationLink("编辑这次课") {
                                            CourseForm(old: item, day: item.day, start: item.start, end: item.end)
                                            { dismiss() }
                                        }
                                        if let change = model.courseEdits.changes.first(where: {
                                            $0.original != nil && $0.replacement == item
                                        }) {
                                            Button("恢复教务安排") {
                                                if model.accountScope == scope, model.courseEdits.undo(change.id) {
                                                    dismiss()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if let message = model.courseEdits.error { Text(message).foregroundStyle(.red) }
                        }.navigationTitle(items.count < 2 ? "课程详情" :
                            CourseSheet.hasConflict(items) ? "冲突课程" : "本组课程")
                    case .add(let day, let start):
                        let busy =
                            model.lessons[day]?.contains { Int($0.start) <= start + 1 && Int($0.end) >= start + 1 }
                            == true
                        CourseForm(old: nil, day: day, start: start, end: busy ? start : min(16, start + 1)) {
                            dismiss()
                        }
                    case .history:
                        List {
                            ForEach(model.courseEdits.changes.reversed()) { change in
                                Section(change.original == nil ? "新增" : (change.replacement == nil ? "隐藏" : "修改"))
                                {
                                    if let from = change.original {
                                        Text(summary(from)).foregroundStyle(.secondary)
                                    }
                                    if let to = change.replacement { Text(summary(to)) }
                                    if change.original == nil {
                                        Button("删除这次安排", role: .destructive) { deleting = change }
                                    } else {
                                        Button("恢复教务安排") { revert(change) }
                                    }
                                }
                            }
                            if let message = model.courseEdits.error { Text(message).foregroundStyle(.red) }
                        }.navigationTitle("本地修改")
                            .alert("删除这次安排？", isPresented: Binding(
                                get: { deleting != nil }, set: { if !$0 { deleting = nil } }
                            ), presenting: deleting) { change in
                                Button("删除", role: .destructive) { revert(change) }
                                Button("取消", role: .cancel) {}
                            } message: { change in
                                if let course = change.replacement {
                                    Text(summary(course) + "\n仅删除本机这一次安排，删除后无法恢复。")
                                }
                            }
                    }
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } } }
        }.tint(look.accent)
    }

    private func summary(_ item: CourseOccurrence) -> String {
        "\(item.title) · \(String(Day.part(item.day, .year)))年\(Day.label(item.day)) 第 \(item.start)–\(item.end) 节 \(item.room)"
    }
}

private struct CourseForm: View {
    @EnvironmentObject var model: CalendarModel
    let old: CourseOccurrence?
    let close: () -> Void
    @State private var title: String
    @State private var room: String
    @State private var date: Date
    @State private var first: Int
    @State private var last: Int
    @State private var confirm = false

    init(old: CourseOccurrence?, day: Int, start: Int, end: Int, close: @escaping () -> Void) {
        self.old = old
        self.close = close
        _title = State(initialValue: old?.title ?? "")
        _room = State(initialValue: old?.room ?? "")
        _date = State(initialValue: Day.date(day))
        _first = State(initialValue: start)
        _last = State(initialValue: end)
    }

    var body: some View {
        let day = Day.index(date)
        let proposal = CourseOccurrence(day: day, title: title, room: room, start: first, end: last)
        let others = (model.lessons[day] ?? []).map { CourseOccurrence(day: day, lesson: $0) }.filter { $0 != old }
        let duplicate = others.contains(proposal)
        let added = model.courseEdits.changes.contains { $0.original == nil && $0.replacement == old }
        let action = added ? "删除自定义课" : "隐藏这次课"
        Form {
            Section {
                TextField("课程名称", text: $title)
                TextField("地点", text: $room)
                DatePicker(
                    "日期", selection: $date, in: Day.date(-25567)...Day.date(84370), displayedComponents: .date)
                Picker("开始节次", selection: $first) { ForEach(1...16, id: \.self) { Text("第 \($0) 节") } }
                    .onChange(of: first) { n in last = max(n, last) }
                Picker("结束节次", selection: $last) { ForEach(first...16, id: \.self) { Text("第 \($0) 节") } }
            } footer: {
                Text("仅修改本机这一次课程，刷新后保留。")
            }
            if duplicate {
                Text("已有完全相同的课程").foregroundStyle(.red)
            } else if others.contains(where: proposal.overlaps) {
                Text("与已有课程冲突，保存后可点开查看全部。")
            }
            if let message = model.courseEdits.error { Text(message).foregroundStyle(.red) }
            Button("保存到本机") {
                if model.courseEdits.revise(old, to: proposal) {
                    model.selected = day
                    close()
                }
            }.disabled(!proposal.valid || proposal == old || duplicate)
            if let old {
                Button(action, role: .destructive) { confirm = true }
                    .alert(action + "？", isPresented: $confirm) {
                        Button("确认", role: .destructive) {
                            if model.courseEdits.revise(old, to: nil) { close() }
                        }
                        Button("取消", role: .cancel) {}
                    } message: {
                        Text(added ? "删除后无法恢复。" : "教务数据不变，可在本地修改中恢复。")
                    }
            }
        }.environment(\.timeZone, Day.calendar.timeZone).navigationTitle(old == nil ? "添加课程" : "编辑这次课")
    }
}
