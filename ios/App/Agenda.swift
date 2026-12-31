import SwiftUI

extension CalendarModel {
    // Only a completed timetable and agenda read can establish an empty day.
    func dayScheduleStatus(_ day: Int, session: SchoolSession) -> String? {
        if accountScope == "demo" {
            if loading { return "正在加载课表…" }
            return failed ? "课表未能加载，请刷新日程" : nil
        }
        if let status = session.status { return status }
        return session.savedAt(day) == nil ? "本周课表尚未同步" : nil
    }

    func dayEventStatus(_ campus: CampusStore, session: SchoolSession) -> String? {
        guard accountScope != "demo" else { return nil }
        guard session.isLoggedIn else { return "考试和作业尚未同步，登录后可查看" }
        if let status = campus.agendaStatus { return status }
        guard campus.cached(.exams, session) != nil, campus.cached(.homework, session) != nil else {
            return "考试和作业尚未更新，请刷新日程"
        }
        return nil
    }
}

private struct DayAgenda: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    @EnvironmentObject private var session: SchoolSession
    @EnvironmentObject private var campus: CampusStore
    let day: Int
    var body: some View {
        let courses = (model.lessons[day] ?? []).sorted { $0.start < $1.start }
        let dates = model.agenda.filter { $0.day == day }.sorted(by: Reminder.earlier)
        List {
            Section("课程") {
                if let status = model.dayScheduleStatus(day, session: session) {
                    Text(status).font(.footnote).foregroundStyle(muted)
                } else if courses.isEmpty {
                    Text("当天无课程").foregroundStyle(muted)
                }
                ForEach(Array(courses.enumerated()), id: \.offset) { _, item in
                    HStack {
                        BellLabel(day: day, start: Int(item.start)).foregroundStyle(look.accent)
                        Text(item.title).bold()
                        Spacer()
                        Text(item.room ?? "").foregroundStyle(muted)
                    }
                }
            }
            Section("待办与考试") {
                if let status = model.dayEventStatus(campus, session: session) {
                    Text(status).font(.footnote).foregroundStyle(muted)
                } else if dates.isEmpty {
                    Text("暂无待办和考试").foregroundStyle(muted)
                }
                reminders(dates)
            }
        }.listStyle(.plain).scrollContentBackground(.hidden)
    }

    private func reminders(_ dates: [Reminder]) -> some View {
        ForEach(dates) { item in
            Button {
                if let i = model.reminders.firstIndex(where: { $0.id == item.id }) {
                    model.reminders[i].done.toggle()
                }
            } label: {
                HStack {
                    Image(systemName: item.done ? "checkmark.circle.fill" : (item.exam ? "square" : "circle"))
                        .foregroundStyle(look.accent)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(item.title).strikethrough(item.done)
                        if !item.subtitle.isEmpty {
                            Text(item.subtitle).font(.caption).foregroundStyle(muted)
                        }
                        if item.exam, let seat = item.seat {
                            Text("座位号 \(seat)").font(.caption.bold()).foregroundStyle(look.accent)
                        }
                    }.multilineTextAlignment(.leading)
                    Spacer()
                }
            }
            .disabled(model.schoolReminders.contains { $0.id == item.id })
            .deleteDisabled(model.schoolReminders.contains { $0.id == item.id })
            .listRowBackground(Color.clear)
        }.onDelete { indices in
            let ids = indices.map { dates[$0].id }
            model.reminders.removeAll { ids.contains($0.id) }
        }
    }
}

struct AgendaPanel: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    @Environment(\.dismiss) private var dismiss
    let route: Panel
    @Binding var week: Bool
    @State private var title = ""
    @State private var date = Date()
    @State private var exam = false

    private func openWeek(_ day: Int) {
        model.selected = day
        if day - Day.monday(day) > 4 { UserDefaults.standard.set(true, forKey: "showWeekend") }
        week = true
        dismiss()
    }

    var body: some View {
        NavigationStack {
            Group {
                switch route {
                case .agenda(let day):
                    VStack(alignment: .leading) {
                        DayAgenda(day: day)
                        Button("查看本周课表") {
                            openWeek(day)
                        }.frame(maxWidth: .infinity).padding()
                    }.navigationTitle(Day.label(day))
                case .add:
                    Form {
                        TextField("名称", text: $title)
                        DatePicker("日期", selection: $date, displayedComponents: .date)
                        Toggle("考试", isOn: $exam)
                        Button("保存到本机") {
                            model.reminders.append(
                                Reminder(
                                    title: title.trimmingCharacters(in: .whitespacesAndNewlines),
                                    day: Day.index(date), exam: exam))
                            model.selected = Day.index(date)
                            dismiss()
                        }.disabled(title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }.environment(\.timeZone, Day.calendar.timeZone)
                        .onAppear { date = Day.date(model.selected) }.navigationTitle("添加待办")
                case .search:
                    LessonSearch(openWeek: openWeek).navigationTitle("搜索课程")
                case .pending: EmptyView()
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("关闭") { dismiss() } } }
        }.tint(look.accent)
    }
}

// Search the same merged lessons as the timetable, including local edits.
private struct LessonResults {
    enum Scope: Hashable { case recent, all, week(Int) }
    let availableWeeks: [Int]
    let groups: [(week: Int, days: [Int])]
    let matches: [Int: [DemoLesson]]

    init(lessons: [Int: [DemoLesson]], today: Int, scope: Scope, weekday: Int?, query: String) {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let days = lessons.keys.filter { lessons[$0]?.isEmpty == false }.sorted()
        availableWeeks = Set(days.map(Day.monday)).sorted()
        var found = [Int: [DemoLesson]]()
        for day in days {
            let monday = Day.monday(day)
            if case .week(let week) = scope, monday != week { continue }
            if let weekday, day - monday != weekday { continue }
            let items = (lessons[day] ?? []).filter {
                text.isEmpty || $0.title.localizedCaseInsensitiveContains(text)
                    || $0.room?.localizedCaseInsensitiveContains(text) == true
            }
            if !items.isEmpty { found[day] = items.sorted { $0.start < $1.start } }
        }
        let dates = found.keys.sorted()
        let byWeek = Dictionary(grouping: dates, by: Day.monday)
        // A weekend with no more classes should lead to the next available week.
        if scope == .recent, let nearest = dates.first(where: { $0 >= today }) ?? dates.last {
            let monday = Day.monday(nearest)
            let days = byWeek[monday] ?? []
            groups = [(monday, nearest >= today ? days.filter { $0 >= today } : Array(days.reversed()))]
        } else {
            groups = byWeek.keys.sorted().map { ($0, byWeek[$0] ?? []) }
        }
        matches = found
    }
}

private struct LessonSearch: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var model: CalendarModel
    @EnvironmentObject private var session: SchoolSession
    @State private var selectedScope: LessonResults.Scope?
    @State private var weekday: Int?
    @State private var searching = false
    @State private var query = ""
    @FocusState private var focused: Bool
    let openWeek: (Int) -> Void

    // Search all saved weeks unless the user explicitly chose a week filter.
    private var scope: LessonResults.Scope {
        selectedScope ?? (query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? .recent : .all)
    }

    var body: some View {
        let results = LessonResults(lessons: model.lessons, today: model.today,
                                    scope: scope, weekday: weekday, query: query)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                filters(results.availableWeeks)
                Text("仅显示本机已同步的课程和本地修改。")
                    .font(.footnote).foregroundStyle(muted)
                if results.availableWeeks.isEmpty {
                    Text(model.dayScheduleStatus(model.today, session: session) ?? "本机还没有可查看的课程")
                        .foregroundStyle(muted)
                    Button("查看本周课表") { openWeek(model.today) }.frame(minHeight: 44)
                } else if results.groups.isEmpty {
                    Text("没有符合条件的课次").foregroundStyle(muted)
                    Button("清除筛选和搜索") {
                        selectedScope = nil
                        weekday = nil
                        query = ""
                        searching = false
                    }.frame(minHeight: 44)
                }
                ForEach(results.groups, id: \.week) { group in
                    Text(weekTitle(group.week)).font(.headline).foregroundStyle(ink)
                    ForEach(group.days, id: \.self) { day in
                        dayRows(day, results.matches[day] ?? [])
                    }
                }
            }.padding()
        }.scrollDismissesKeyboard(.interactively)
            .background(look.accent.opacity(0.06))
    }

    private func weekTitle(_ monday: Int) -> String {
        let delta = monday - Day.monday(model.today)
        let prefix = delta == 0 ? "本周" : delta == 7 ? "下周" : delta == -7 ? "上周" :
            String(Day.part(monday, .year)) + "年"
        return prefix + " · " + Day.weekRange(monday)
    }

    private func filters(_ weeks: [Int]) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Menu {
                    Picker("周次", selection: Binding(get: { scope }, set: { selectedScope = $0 })) {
                        Text("近期课程").tag(LessonResults.Scope.recent)
                        Text("全部周次").tag(LessonResults.Scope.all)
                        ForEach(weeks, id: \.self) { week in
                            Text(weekTitle(week)).tag(LessonResults.Scope.week(week))
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        switch scope {
                        case .recent: Text("近期课程")
                        case .all: Text("全部周次")
                        case .week(let day): Text(Day.label(day) + "起")
                        }
                        Image(systemName: "chevron.down").font(.caption)
                    }.frame(minHeight: 44)
                }.accessibilityIdentifier("lessonSearch.week")
                Spacer(minLength: 0)
                Menu {
                    Picker("星期", selection: $weekday) {
                        Text("全部星期").tag(nil as Int?)
                        ForEach(Day.weekdays.indices, id: \.self) { i in
                            Text("周" + Day.weekdays[i]).tag(Optional(i))
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(weekday.map { "周" + Day.weekdays[$0] } ?? "全部星期")
                        Image(systemName: "chevron.down").font(.caption)
                    }.frame(minHeight: 44)
                }.accessibilityIdentifier("lessonSearch.weekday")
                Spacer(minLength: 0)
                Button {
                    searching.toggle()
                    if !searching { query = "" }
                } label: {
                    Image(systemName: searching ? "xmark" : "magnifyingglass").frame(width: 44, height: 44)
                }.accessibilityLabel(searching ? "关闭搜索" : "搜索课程或教室")
            }.font(.subheadline.weight(.medium))
            if searching {
                Divider()
                TextField("课程或教室", text: $query)
                    .focused($focused).submitLabel(.search).frame(minHeight: 44)
                    .onAppear { focused = true }
            }
        }.padding(.leading, 14).padding(.trailing, 4).launcherPanel(16, strong: true, print: false)
    }

    private func dayRows(_ day: Int, _ items: [DemoLesson]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            let weekday = "周" + Day.weekdays[day - Day.monday(day)]
            Text(Day.label(day) + " " + weekday + (day == model.today ? " · 今天" : ""))
                .font(.subheadline.bold()).foregroundStyle(look.accent).padding(.vertical, 10)
            ForEach(Array(items.enumerated()), id: \.offset) { index, lesson in
                if index != 0 { Divider() }
                Button { openWeek(day) } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(lesson.title).font(.headline).foregroundStyle(ink)
                            Text("第 \(lesson.start)–\(lesson.end) 节 · \(lesson.room ?? "地点待定")")
                                .font(.subheadline).foregroundStyle(muted)
                        }.multilineTextAlignment(.leading)
                        Spacer(minLength: 4)
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
                    }.frame(minHeight: 44).padding(.vertical, 7).contentShape(Rectangle())
                }.accessibilityHint("查看当天所在周的课表")
            }
        }.padding(.horizontal, 14).padding(.bottom, 5).launcherPanel(18, strong: true, print: false)
    }
}

struct BellLabel: View {
    let day: Int
    let start: Int
    @State private var bells: TeachingDay?
    var body: some View {
        Text(bells?.date == Day.iso(day) ? bells?.startLabel(start) ?? "第 \(start) 节" : "第 \(start) 节")
            .task(id: day) { bells = try? await TeachingRequest(day: day).read() }
    }
}
