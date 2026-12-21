import SwiftUI

struct Schedule: View {
    @EnvironmentObject var model: CalendarModel
    @EnvironmentObject var session: SchoolSession
    @State private var sheet: CourseSheet?
    @Binding var panel: Panel?
    @AppStorage("showWeekend") private var weekend = false

    private func weekTitle(_ monday: Int) -> String {
        if let number = model.weekNumber(monday) {
            return "第 \(number) 周"
        }
        switch monday - Day.monday(model.today) {
        case -7: return "上周"
        case 0: return "本周"
        case 7: return "下周"
        default: return Day.label(monday)
        }
    }

    var body: some View {
        let monday = Day.monday(model.selected)
        let rows = model.lessons
        let weekendClass = (5...6).contains { !(rows[monday + $0] ?? []).isEmpty }
        let wide = weekend || weekendClass
        let periods = min(16, max(10, Int((0...6).flatMap { rows[monday + $0] ?? [] }.map(\.end).max() ?? 10)))
        VStack(spacing: 10) {
            HStack(spacing: 5) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("课表").profileTitle()
                    Text(String(Day.part(monday, .year)) + "年" + Day.label(monday) + " – " + Day.label(monday + 6))
                        .font(.system(size: 13, weight: .medium)).foregroundStyle(muted)
                        .lineLimit(1).minimumScaleFactor(0.65)
                }
                Spacer(minLength: 0)
                SymbolButton(symbol: "chevron.left", title: "上一周") { model.selected -= 7 }
                Menu {
                    Button("回到本周") { model.selected = model.today }
                    ForEach(-9...10, id: \.self) { delta in
                        let target = monday + 7 * delta
                        Button {
                            model.selected += 7 * delta
                        } label: {
                            if delta == 0 {
                                Label(weekTitle(target), systemImage: "checkmark")
                            } else {
                                Text(weekTitle(target))
                            }
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(weekTitle(monday)).font(.headline).lineLimit(1).minimumScaleFactor(0.75)
                        Image(systemName: "chevron.down").font(.caption2)
                    }.frame(height: 44)
                }
                SymbolButton(symbol: "chevron.right", title: "下一周") { model.selected += 7 }
            }.padding(.horizontal, 6)
            GeometryReader { geo in
                let unit = max(47, (geo.size.height - 58) / CGFloat(periods))
                ScrollView(.vertical, showsIndicators: false) {
                    HStack(spacing: 0) {
                        VStack(spacing: 0) {
                            Text("\(Day.part(monday,.month))月").font(.caption).frame(height: 58)
                            ForEach(0..<periods, id: \.self) { i in
                                VStack(spacing: 4) {
                                    Text("\(i+1)").font(.system(size: 13, weight: .semibold))
                                    if i < min(10, Day.times.count) { Text(Day.times[i]).font(.system(size: 10)) }
                                }.frame(height: unit)
                            }
                        }.foregroundStyle(muted).frame(width: 38)
                        ForEach(0..<(wide ? 7 : 5), id: \.self) { i in
                            let day = monday + i
                            VStack(spacing: 0) {
                                Button {
                                    model.selected = day
                                    panel = .agenda(day)
                                } label: {
                                    VStack(spacing: 1) {
                                        Text(Day.weekdays[i]).font(.caption).foregroundStyle(muted)
                                        DayBadge(day: day, active: day == model.selected).frame(height: 34)
                                    }.frame(height: 58)
                                }.accessibilityLabel(Day.label(day))
                                column(day, rows[day] ?? [], periods, unit, wide)
                            }
                        }
                    }
                }
            }.padding(6).glass().swipe { model.selected += 7 * $0 }
            if let error = model.courseEdits.error { Text(error).font(.caption).foregroundStyle(.red) }
            HStack(spacing: 0) {
                if session.isLoggedIn {
                    Button {
                        Task { await session.syncWeek(model.selected, force: true) }
                    } label: {
                        Image(systemName: "arrow.clockwise").frame(width: 44, height: 40)
                    }.accessibilityLabel("刷新课表")
                }
                if model.courseEdits.ready {
                    Button {
                        sheet = .add(model.selected, 1)
                    } label: {
                        Image(systemName: "plus").frame(width: 44, height: 40)
                    }.accessibilityLabel("添加课程")
                }
                if !model.courseEdits.changes.isEmpty {
                    Button {
                        sheet = .history
                    } label: {
                        Image(systemName: "clock.arrow.circlepath").frame(width: 44, height: 40)
                    }.accessibilityLabel("本地修改")
                }
                Spacer()
                Button(weekend ? "自动显示周末" : (weekendClass ? "周末有课 · 已展开" : "显示周末")) { weekend.toggle() }
                    .bold().disabled(weekendClass && !weekend)
            }.padding(.horizontal, 7).font(.footnote).foregroundStyle(muted)
        }
        .sheet(item: $sheet) { route in
            CoursePanel(sheet: route, scope: model.accountScope).verification(session).presentationDetents([
                .medium, .large,
            ])
        }.onChange(of: model.accountScope) { _ in sheet = nil }
    }

    private func column(_ day: Int, _ lessons: [DemoLesson], _ periods: Int, _ unit: CGFloat, _ wide: Bool)
        -> some View
    {
        let groups = CourseBlock.group(day: day, lessons: lessons)
        return ZStack(alignment: .top) {
            VStack(spacing: 0) {
                ForEach(1...periods, id: \.self) { n in
                    let occupied = groups.contains { $0.id <= n && n <= $0.end }
                    Button {
                        sheet = .add(day, n)
                    } label: {
                        Color.clear.frame(height: unit).contentShape(Rectangle())
                            .overlay(alignment: .top) { if !n.isMultiple(of: 2) { Divider() } }
                    }.disabled(occupied || !model.courseEdits.ready)
                        .accessibilityHidden(occupied || !model.courseEdits.ready)
                        .accessibilityLabel("\(Day.label(day))第\(n)节添加课程")
                }
            }
            ForEach(groups) { group in
                Button {
                    model.selected = day
                    sheet = .details(group.courses)
                } label: {
                    CourseTile(lesson: group.tile, compact: wide)
                        .accessibilityLabel(
                            "\(group.tile.title)，第\(group.id)至\(group.end)节，\(group.tile.room ?? "地点待定")")
                }.frame(height: unit * CGFloat(group.end - group.id + 1)).offset(y: unit * CGFloat(group.id - 1))
            }
        }
    }
}

private struct CourseTile: View {
    let lesson: DemoLesson
    let compact: Bool
    var body: some View {
        VStack(spacing: 3) {
            Capsule().fill([Color.blue, .teal, .purple][Int(lesson.start) % 3]).frame(width: 16, height: 3)
            Text(
                !compact && lesson.title.count == 4
                    ? String(lesson.title.prefix(2)) + "\n" + lesson.title.suffix(2) : lesson.title
            ).font(.system(size: compact ? 12 : 14, weight: .bold)).lineLimit(2)
            if lesson.end > lesson.start, let room = lesson.room {
                Text(room.replacingOccurrences(of: " ", with: "\n")).font(.system(size: 12, weight: .medium))
                    .foregroundStyle(muted).lineLimit(2)
            }
        }.minimumScaleFactor(0.65).multilineTextAlignment(.center)
            .padding(.horizontal, 2).frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(
                LinearGradient(
                    colors: [.white.opacity(0.85), Color.white.opacity(0.35), Color.pink.opacity(0.23)],
                    startPoint: .topLeading, endPoint: .bottomTrailing)
            )
            .clipShape(RoundedRectangle(cornerRadius: 11))
            .overlay(RoundedRectangle(cornerRadius: 11).stroke(.white.opacity(0.9)))
            .shadow(color: rose.opacity(0.09), radius: 4, y: 3)
            .padding(.horizontal, compact ? 1 : 3).padding(.vertical, 4)
    }
}
