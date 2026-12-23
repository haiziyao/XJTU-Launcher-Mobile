import SwiftUI

struct ReminderList: View {
    @EnvironmentObject var model: CalendarModel
    var day: Int?
    var body: some View {
        let dates = model.agenda.filter { day == nil || $0.day == day }.sorted(by: Reminder.earlier)
        List {
            if dates.isEmpty { Text("暂无待办").foregroundStyle(muted) }
            ForEach(dates) { item in
                Button {
                    if let i = model.reminders.firstIndex(where: { $0.id == item.id }) {
                        model.reminders[i].done.toggle()
                    }
                } label: {
                    HStack {
                        Image(systemName: item.done ? "checkmark.circle.fill" : (item.exam ? "square" : "circle"))
                            .foregroundStyle(rose)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(item.title).strikethrough(item.done)
                            if !item.subtitle.isEmpty {
                                Text(item.subtitle).font(.caption).foregroundStyle(muted)
                            }
                        }.multilineTextAlignment(.leading)
                        Spacer()
                        Text(Day.label(item.day)).font(.caption).foregroundStyle(muted)
                    }
                }
                .disabled(model.schoolReminders.contains { $0.id == item.id })
                .deleteDisabled(model.schoolReminders.contains { $0.id == item.id })
                .listRowBackground(Color.clear)
            }.onDelete { indices in
                let ids = indices.map { dates[$0].id }
                model.reminders.removeAll { ids.contains($0.id) }
            }
        }.listStyle(.plain).scrollContentBackground(.hidden)
    }
}

struct AgendaPanel: View {
    @EnvironmentObject var model: CalendarModel
    @Environment(\.dismiss) private var dismiss
    let route: Panel
    @Binding var week: Bool
    @State private var title = ""
    @State private var date = Date()
    @State private var exam = false

    var body: some View {
        NavigationStack {
            Group {
                switch route {
                case .agenda(let day):
                    VStack(alignment: .leading) {
                        if let lessons = model.lessons[day] {
                            ForEach(Array(lessons.enumerated()), id: \.offset) { _, item in
                                HStack {
                                    Text(Day.times[Int(item.start) - 1]).foregroundStyle(rose)
                                    Text(item.title).bold()
                                    Spacer()
                                    Text(item.room ?? "").foregroundStyle(muted)
                                }.padding(.horizontal).padding(.vertical, 5)
                            }
                        } else {
                            Text("当天无课程").padding(.horizontal)
                        }
                        Text("待办与考试").font(.headline).padding(.horizontal).padding(.top)
                        ReminderList(day: day)
                        Button("查看本周课表") {
                            model.selected = day
                            if day - Day.monday(day) > 4 { UserDefaults.standard.set(true, forKey: "showWeekend") }
                            week = true
                            dismiss()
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
                    List {
                        ForEach(model.lessons.keys.sorted(), id: \.self) { day in
                            ForEach(Array((model.lessons[day] ?? []).enumerated()), id: \.offset) { _, item in
                                if title.isEmpty || item.title.contains(title)
                                    || item.room?.contains(title) == true
                                {
                                    Button {
                                        model.selected = day
                                        if day - Day.monday(day) > 4 {
                                            UserDefaults.standard.set(true, forKey: "showWeekend")
                                        }
                                        week = true
                                        dismiss()
                                    } label: {
                                        VStack(alignment: .leading) {
                                            Text(item.title).bold()
                                            Text(
                                                "\(Day.label(day))  \(Day.times[Int(item.start)-1])  \(item.room ?? "")"
                                            ).font(.caption)
                                        }
                                    }
                                }
                            }
                        }
                    }.searchable(text: $title, prompt: "课程或教室").navigationTitle("搜索课程")
                case .pending: EmptyView()
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("关闭") { dismiss() } } }
        }.tint(rose)
    }
}
