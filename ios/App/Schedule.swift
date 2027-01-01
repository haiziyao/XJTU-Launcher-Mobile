import SwiftUI

struct Schedule: View {
    @EnvironmentObject var model: CalendarModel
    @EnvironmentObject var session: SchoolSession
    @Environment(\.launcherLook) private var look
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var sheet: CourseSheet?
    @Environment(\.launcherWindow) private var window
    @State private var inspected: CourseOccurrence?
    @State private var anchor: Int?
    @State private var pickingWeek = false
    @ScaledMetric private var scale: CGFloat = 1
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
        let items = (0..<7).flatMap { rows[monday + $0] ?? [] }
        let saved = session.savedAt(monday)
        let loading = session.syncingMonday == monday
        let empty = model.accountScope != "demo" && items.isEmpty && saved != nil && !loading && session.status == nil
        let blocked = model.accountScope != "demo" && items.isEmpty && saved == nil
        VStack(spacing: window.landscape ? 5 : Spacing.content) {
            HStack(spacing: 5) {
                VStack(alignment: .leading, spacing: 6) {
                    if window.landscape {
                        HStack {
                            Text("课表").font(.title3.bold())
                            Text(Day.label(monday) + " – " + Day.label(monday + 6))
                                .font(.caption).lineLimit(1).minimumScaleFactor(0.7)
                        }.foregroundStyle(look.heading)
                    } else {
                        Text("课表").profileTitle()
                        Text(Day.label(monday) + " – " + Day.label(monday + 6))
                            .font(.system(size: 13, weight: .medium)).foregroundStyle(look.caption)
                            .lineLimit(1).minimumScaleFactor(0.65)
                    }
                }
                Spacer(minLength: 0)
                HStack(spacing: 0) {
                    Button {
                        move(-1)
                    } label: {
                        Image(systemName: "chevron.left").font(.subheadline).frame(width: 42, height: 44)
                    }.accessibilityLabel("上一周")
                    Button {
                        pickingWeek = true
                    } label: {
                        HStack(spacing: 4) {
                            Text(weekTitle(monday)).font(.subheadline.weight(.medium)).lineLimit(1)
                                .minimumScaleFactor(0.75)
                            Image(systemName: "chevron.down").font(.caption2)
                        }.frame(height: 44)
                    }.accessibilityIdentifier("schedule.week")
                    Button {
                        move(1)
                    } label: {
                        Image(systemName: "chevron.right").font(.subheadline).frame(width: 42, height: 44)
                    }.accessibilityLabel("下一周")
                }.background(.white.opacity(0.58), in: Capsule())
                if window.landscape { actions }
            }.padding(.horizontal, 6)
            if empty || blocked {
                weekState(monday, empty: empty, loading: loading)
            } else {
                if let text = session.status, model.accountScope != "demo" {
                    Text(text).font(.caption).foregroundStyle(look.caption).lineLimit(2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                } else if !window.landscape {
                    LiveSummary(live: model.live)
                }
                if window.landscape {
                    LandscapeWeek(monday: monday, sheet: $sheet, inspected: $inspected, panel: $panel)
                } else {
                    pager(monday: monday, weekendClass: weekendClass)
                }
            }
            if let error = model.courseEdits.error { Text(error).font(.caption).foregroundStyle(.red) }
            if !window.landscape {
                HStack(spacing: 0) {
                    actions
                    Spacer()
                    Text(loading ? "同步中" : blocked ? "未同步" : model.weekNumber(monday) == nil ? "按日期显示" :
                        (5...9).contains(Day.part(model.selected, .month)) ? "夏秋作息" : "冬春作息")
                        .font(.caption2).lineLimit(1).minimumScaleFactor(0.75)
                    Spacer()
                    Button(weekend ? "自动显示周末" : (weekendClass ? "周末有课 · 已展开" : "显示周末")) { weekend.toggle() }
                        .bold().disabled(weekendClass && !weekend)
                }.padding(.horizontal, 7).font(.footnote).foregroundStyle(look.caption)
            }
        }
        .sheet(isPresented: $pickingWeek) {
            weekPicker(monday)
        }
        .sheet(item: $sheet) { route in
            CoursePanel(sheet: route, scope: model.accountScope).verification(session).presentationDetents([
                .medium, .large,
            ])
        }.onChange(of: model.accountScope) { _ in sheet = nil }
    }

    @ViewBuilder private var actions: some View {
        if session.isLoggedIn || model.accountScope == "demo" {
            Button {
                Task {
                    if session.isLoggedIn {
                        await session.syncWeek(model.selected, force: true)
                    } else {
                        await model.load()
                    }
                }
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
    }

    private func weekState(_ monday: Int, empty: Bool, loading: Bool) -> some View {
        let range = Day.weekRange(monday)
        return VStack(spacing: 12) {
            if loading { ProgressView() }
            else {
                Image(systemName: empty ? "calendar" : "icloud.slash").font(.title2).foregroundStyle(look.accent)
            }
            Text(loading ? "正在同步课表" : empty ? "该周没有课程" : "该周课表未能加载").font(.headline)
            Text(loading ? range : empty ? "已同步" + range + "的课表。" : session.status ?? (range + "没有本地缓存"))
                .font(.subheadline).foregroundStyle(muted).multilineTextAlignment(.center)
            if !empty && !loading && session.isLoggedIn {
                Button("重试") { Task { await session.syncWeek(model.selected, force: true) } }
            }
        }.padding(16).frame(maxWidth: .infinity, maxHeight: .infinity).launcherPanel(21)
            .swipe { move($0) }
    }

    private func pager(monday: Int, weekendClass: Bool) -> some View {
        let base = anchor ?? monday
        return GeometryReader { bounds in
            if needsColumnScroll(bounds.size.width - 10, weekend || weekendClass) {
                weekGrid(monday).id(monday)
            } else {
                TabView(
                    selection: Binding(
                        get: { monday },
                        set: { target in
                            guard target != Day.monday(model.selected) else { return }
                            model.selected += target - Day.monday(model.selected)
                        })
                ) {
                    ForEach(-16...16, id: \.self) { offset in
                        let start = base + 7 * offset
                        weekGrid(start).tag(start)
                    }
                }.tabViewStyle(.page(indexDisplayMode: .never))
                    .onAppear { anchor = monday }
                    .onChange(of: monday) { value in
                        if abs(value - base) >= 7 * 12 { anchor = value }
                    }
            }
        }
    }

    private func weekPicker(_ monday: Int) -> some View {
        NavigationStack {
            GeometryReader { bounds in
                let offsets = -9...10
                let inset: CGFloat = 16
                let gap: CGFloat = 7
                let capacity = (bounds.size.width - 2 * inset + gap) / (72 * max(1, scale) + gap)
                let columns = min(5, max(1, Int(capacity)))
                let rows = (offsets.count + columns - 1) / columns
                ScrollView {
                    VStack(spacing: 8) {
                        WeekDateJump(selected: model.selected) { day in
                            pickingWeek = false
                            anchor = Day.monday(day)
                            model.selected = day
                        }
                        // Keep all twenty offsets accessible even when large type needs more rows.
                        ForEach(0..<rows, id: \.self) { row in
                            HStack(spacing: gap) {
                                ForEach(0..<columns, id: \.self) { column in
                                    let delta = offsets.lowerBound + row * columns + column
                                    if offsets.contains(delta) {
                                        weekChoice(monday + delta * 7, delta: delta)
                                    } else {
                                        Spacer(minLength: 0).frame(maxWidth: .infinity)
                                    }
                                }
                            }
                        }
                        Button {
                            pickingWeek = false
                            anchor = Day.monday(model.today)
                            model.returnHome()
                        } label: {
                            Text("回到本周").bold().foregroundStyle(look.accent)
                                .frame(maxWidth: .infinity, minHeight: 48).launcherPanel(18, print: false)
                        }
                    }.padding(.horizontal, inset).padding(.vertical, 8)
                }
                .buttonStyle(LauncherPress()).modifier(LauncherTouches())
            }.background(look.sky.opacity(0.65))
                .navigationTitle("选择周").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("取消") { pickingWeek = false } }
                }
        }.tint(look.accent).presentationDetents([.height(480), .large])
    }

    private func weekChoice(_ start: Int, delta: Int) -> some View {
        let selected = delta == 0
        let thisWeek = Day.monday(model.today)
        let date = Day.label(start)
        let year = String(Day.part(start, .year)) + "年"
        let numbered = model.weekNumber(start) != nil
        let title = numbered || abs(start - thisWeek) <= 7 ? weekTitle(start) : nil
        let spoken = [title, numbered && start == thisWeek ? "本周" : nil, year + date + "周一"]
            .compactMap { $0 }.joined(separator: "，")
        return Button {
            pickingWeek = false
            move(delta)
        } label: {
            VStack(spacing: 2) {
                Text(title ?? year).font(.subheadline.weight(.medium))
                    .foregroundStyle(selected ? .white : ink)
                Text(date).font(.caption).foregroundStyle(selected ? .white : muted)
            }.padding(.vertical, 4).frame(maxWidth: .infinity, minHeight: 48)
                .background {
                    if selected { RoundedRectangle(cornerRadius: 14).fill(look.accent) }
                    else { Color.clear.launcherPanel(14, pill: true) }
                }
                .overlay {
                    if start == thisWeek && !selected { RoundedRectangle(cornerRadius: 14).strokeBorder(look.accent, lineWidth: 1.5) }
                }.contentShape(Rectangle())
        }.accessibilityLabel(spoken)
            .accessibilityAddTraits(selected ? .isSelected : [])
            .accessibilityIdentifier("week.offset.\(delta)")
    }

    private struct WeekDateJump: View {
        @Environment(\.launcherLook) private var look
        // An outgoing DatePicker can still read its binding during dismissal.
        // Keep the value alive until the whole sheet disappears.
        @State private var draft = Date()
        @State private var choosingDate = false
        let selected: Int
        let choose: (Int) -> Void

        var body: some View {
            let range = Day.weekRange(choosingDate ? Day.index(draft) : selected)
            VStack(spacing: 4) {
                Button {
                    if !choosingDate { draft = Day.date(min(84370, max(-25567, selected))) }
                    choosingDate.toggle()
                } label: {
                    HStack {
                        Label("按日期查看", systemImage: "calendar").font(.subheadline.weight(.medium))
                        Spacer(minLength: 0)
                        ViewThatFits(in: .horizontal) {
                            Text(range).font(.caption).foregroundStyle(muted).fixedSize()
                            Color.clear.frame(width: 0, height: 0)
                        }
                        Image(systemName: !choosingDate ? "chevron.down" : "chevron.up").font(.caption)
                    }.foregroundStyle(look.accent).padding(.horizontal, 12)
                        .frame(minHeight: 44).contentShape(Rectangle())
                }.accessibilityLabel("按日期查看")
                    .accessibilityValue((!choosingDate ? "已收起，" : "已展开，") + range)
                    .accessibilityIdentifier("week.date.toggle")
                if choosingDate {
                    // Only confirmation changes the selected day or starts a week request.
                    DatePicker("日期", selection: $draft,
                        in: Day.date(-25567)...Day.date(84370), displayedComponents: .date)
                        .datePickerStyle(.compact).labelsHidden().buttonStyle(.automatic)
                        .environment(\.calendar, Day.calendar).environment(\.timeZone, Day.calendar.timeZone)
                        .accessibilityIdentifier("week.date.picker")
                    Button {
                        choose(Day.index(draft))
                    } label: {
                        Text("查看该周").font(.subheadline.bold()).foregroundStyle(look.accent)
                            .frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
                    }.accessibilityIdentifier("week.date.confirm")
                }
            }.launcherPanel(14, print: false)
        }
    }

    private func move(_ delta: Int) {
        let target = Day.monday(model.selected) + delta * 7
        if abs(target - (anchor ?? target)) > 16 * 7 { anchor = target }
        withAnimation(reduceMotion || abs(delta) > 1 ? nil : .easeInOut(duration: 0.25)) {
            model.selected += delta * 7
        }
    }

    private func needsColumnScroll(_ width: CGFloat, _ wide: Bool) -> Bool {
        width - 31 < CGFloat(wide ? 7 : 5) * 44 * max(1, scale)
    }

    private func weekGrid(_ monday: Int) -> some View {
        let rows = model.lessons
        let wide = weekend || (5...6).contains { !(rows[monday + $0] ?? []).isEmpty }
        let periods = min(16, max(10, Int((0...6).flatMap { rows[monday + $0] ?? [] }.map(\.end).max() ?? 10)))
        return
            GeometryReader { geo in
                let unit = max(47 * max(1, scale), (geo.size.height - 60) / CGFloat(periods))
                ScrollView(.vertical, showsIndicators: false) {
                    HStack(spacing: 0) {
                        VStack(spacing: 0) {
                            Text("\(Day.part(monday,.month))月").font(.caption).frame(height: 58)
                            ForEach(0..<periods, id: \.self) { i in
                                VStack(spacing: 4) {
                                    Text("\(i+1)").font(.system(size: 13, weight: .semibold))
                                }.frame(height: unit)
                            }
                        }.foregroundStyle(muted).frame(width: 31)
                        let scrollDays = needsColumnScroll(geo.size.width, wide)
                        let days = HStack(spacing: 0) {
                            ForEach(0..<(wide ? 7 : 5), id: \.self) { i in
                                let day = monday + i
                                VStack(spacing: 0) {
                                    Button {
                                        model.selected = day
                                        panel = .agenda(day)
                                    } label: {
                                        VStack(spacing: 1) {
                                            Text(Day.weekdays[i]).font(.caption).foregroundStyle(
                                                day == model.selected ? look.accent : muted)
                                            Text(String(Day.part(day, .day))).font(.system(size: 15, weight: .bold))
                                                .frame(width: wide ? 30 : 34, height: 34)
                                                .foregroundStyle(day == model.selected ? .white : ink)
                                                .background(
                                                    day == model.selected ? look.accent : .clear,
                                                    in: RoundedRectangle(cornerRadius: 11)
                                                )
                                                .overlay(alignment: .bottom) {
                                                    if rows[day]?.isEmpty == false {
                                                        Circle().fill(day == model.selected ? .white : look.accent)
                                                            .frame(width: 4, height: 4).padding(.bottom, 3)
                                                    }
                                                }
                                        }.frame(height: 58)
                                    }.accessibilityLabel(Day.label(day))
                                    column(day, rows[day] ?? [], periods, unit, wide)
                                }
                            }
                        }
                        if scrollDays {
                            ScrollView(.horizontal) {
                                days.frame(width: CGFloat(wide ? 7 : 5) * 44 * max(1, scale))
                            }
                        } else {
                            days
                        }
                    }
                }
            }.padding(5).launcherPanel(21, print: false)
    }

    private func liveFor(_ group: CourseBlock, day: Int) -> LiveCourses? {
        guard let live = model.live, live.day == day, live.matches(group.courses.map(\.lesson)) else { return nil }
        return live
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
                    CourseTile(
                        lesson: group.tile, compact: wide,
                        live: liveFor(group, day: day)
                    )
                    .accessibilityLabel(
                        "\(group.tile.title)，第\(group.id)至\(group.end)节，\(group.tile.room ?? "地点待定")")
                }.buttonStyle(LauncherPress(scale: 0.96, radius: 11)).frame(
                    height: unit * CGFloat(group.end - group.id + 1)
                ).offset(y: unit * CGFloat(group.id - 1))
            }
        }
    }
}

private struct CourseTile: View {
    @Environment(\.launcherLook) private var look
    let lesson: DemoLesson
    let compact: Bool
    let live: LiveCourses?

    var body: some View {
        let themed = look.season >= 0
        let highlight = live != nil
        let strong = live?.bells.current == true
        // Match Kotlin's title.hashCode() modulo four, including non-BMP titles.
        let index = lesson.title.utf16.reduce(0) { ($0 * 31 + Int($1)) & 3 }
        let fill = Color(rgb: [0xeef4ff, 0xeaf8f5, 0xf5f1ff, 0xfff6eb][index])
        let stripe = Color(rgb: [0x3877dd, 0x349e8c, 0x8b76c7, 0xd49853][index])
        let chinese = lesson.title.count == 4 && lesson.title.allSatisfy { ("一"..."鿿").contains($0) }
        let name = chinese ? String(lesson.title.prefix(2)) + "\n" + lesson.title.suffix(2) : lesson.title
        VStack(spacing: 3) {
            if let live, lesson.end > lesson.start {
                Text(live.bells.label).font(.system(size: 10, weight: .bold))
                    .foregroundStyle(strong ? .white : look.accent).lineLimit(1)
            } else if !themed && lesson.end > lesson.start { Capsule().fill(stripe).frame(width: 16, height: 3) }
            Text(name).font(.system(size: compact ? 12 : 14, weight: .semibold)).lineLimit(2)
                .foregroundStyle(strong ? .white : highlight ? look.accent : ink)
            if lesson.end > lesson.start, let room = lesson.room {
                Text(room.replacingOccurrences(of: " ", with: "\n")).font(
                    .system(size: compact ? 11 : 12, weight: .medium)
                )
                .foregroundStyle(strong ? .white : muted).lineLimit(2)
            }
        }.minimumScaleFactor(0.65).multilineTextAlignment(.center)
            .padding(.horizontal, 2).frame(maxWidth: .infinity, maxHeight: .infinity)
            .background {
                if strong {
                    look.accent
                } else if look.glass {
                    Color.clear.launcherPanel(11, pill: true)
                } else if themed {
                    Color.clear.launcherPanel(11, pill: true)
                } else {
                    highlight ? look.accent.opacity(0.1) : fill
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 11))
            .overlay(
                RoundedRectangle(cornerRadius: 11).stroke(
                    highlight && !strong ? look.accent : .clear, lineWidth: 1.4)
            )
            .padding(.horizontal, compact ? 1 : 3).padding(.vertical, 3)
    }
}

struct LiveSummary: View {
    @Environment(\.launcherLook) private var look
    let live: LiveCourses?
    var body: some View {
        if let live, let summary = live.summary {
            HStack(spacing: 7) {
                if !live.bells.finished {
                    Image(systemName: live.bells.current ? "circle.fill" : "circle")
                        .font(.system(size: 9, weight: .bold))
                    Text(live.bells.label).bold().fixedSize()
                }
                Text(summary).foregroundStyle(ink).lineLimit(2)
            }.font(.footnote).foregroundStyle(look.accent)
                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 12).padding(.vertical, 8)
                .launcherPanel(14, print: false)
        }
    }
}

private struct LandscapeWeek: View {
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var model: CalendarModel
    @ScaledMetric private var scale: CGFloat = 1
    let monday: Int
    @Binding var sheet: CourseSheet?
    @Binding var inspected: CourseOccurrence?
    @Binding var panel: Panel?

    private var current: CourseOccurrence? {
        if let inspected, Day.monday(inspected.day) == monday,
           model.lessons[inspected.day]?.contains(inspected.lesson) == true { return inspected }
        if let live = model.live, let lesson = live.focused.first { return CourseOccurrence(day: live.day, lesson: lesson) }
        for day in [model.selected] + Array(monday...(monday + 6)) {
            if let first = model.lessons[day]?.first { return CourseOccurrence(day: day, lesson: first) }
        }
        return nil
    }

    var body: some View {
        HStack(spacing: 10) {
            GeometryReader { g in
                let factor = max(1, scale)
                let width = max(446 * factor, g.size.width)
                let height = max(36 * factor, (g.size.height - 28 * factor) / 5)
                let maxEnd = (0..<7).flatMap { model.lessons[monday + $0] ?? [] }.map { Int($0.end) }.max() ?? 0
                let count = max(5, (maxEnd + 1) / 2)
                ScrollView([.horizontal, .vertical], showsIndicators: false) {
                    HStack(alignment: .top, spacing: 2) {
                        VStack(spacing: 0) {
                            Text("节").frame(height: 28 * factor)
                            ForEach(0..<count, id: \.self) { row in
                                Text("\(row * 2 + 1)–\(row * 2 + 2)").frame(height: height)
                            }
                        }.frame(width: 36 * factor).font(.caption2).foregroundStyle(muted)
                        ForEach(0..<7, id: \.self) { index in
                            let day = monday + index
                            VStack(spacing: 0) {
                                Button {
                                    model.selected = day
                                    panel = .agenda(day)
                                } label: {
                                    Text(Day.weekdays[index] + " " + String(Day.part(day, .day)))
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(day == model.selected ? look.accent : muted)
                                        .frame(maxWidth: .infinity).frame(height: 28 * factor)
                                        .contentShape(Rectangle())
                                }.accessibilityLabel(Day.label(day))
                                ForEach(0..<count, id: \.self) { row in
                                    cell(day: day, period: row * 2 + 1, height: height)
                                }
                            }.frame(maxWidth: .infinity)
                        }
                    }.frame(width: width)
                }.id(monday)
            }.padding(6).launcherPanel(20, print: false)
            if window.tablet, let item = current {
                ScrollView {
                    VStack(alignment: .leading, spacing: 15) {
                        Text(item.title).font(.title2.bold())
                        if let live = model.live, live.focused.contains(item.lesson) { LiveSummary(live: live) }
                        Label(Day.label(item.day) + " 星期" + Day.weekdays[item.day - monday], systemImage: "calendar")
                        HStack {
                            BellLabel(day: item.day, start: item.start)
                            Text("· 第 \(item.start)–\(item.end) 节")
                        }
                        Label(item.room.isEmpty ? "地点待定" : item.room, systemImage: "mappin.and.ellipse")
                        Button("查看课程详情") { sheet = .details([item]) }
                            .foregroundStyle(.white).buttonStyle(.borderedProminent)
                    }.frame(maxWidth: .infinity, alignment: .leading).padding(18)
                }.frame(width: min(310, window.size.width * 0.24)).launcherPanel()
            }
        }.padding(.bottom, 4)
    }

    private func cell(day: Int, period: Int, height: CGFloat) -> some View {
        let rows = (model.lessons[day] ?? []).filter { Int($0.start) <= period + 1 && Int($0.end) >= period }
        let items = rows.map { CourseOccurrence(day: day, lesson: $0) }
        let live = model.live
        let highlighted = live?.day == day && live?.matches(rows, first: period, last: period + 1) == true
        let active = highlighted && live?.bells.current == true
        let item = live?.focused.first(where: { rows.contains($0) }) ?? rows.first
        let room = item?.room?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let status = highlighted ? live?.bells.label ?? "" : ""
        let group = items.count < 2 ? "" : CourseSheet.hasConflict(items) ? "冲突×\(items.count)" : "共 \(items.count) 门"
        return Button {
            if rows.isEmpty {
                sheet = .add(day, period)
            } else {
                inspected = items.first
                if !window.tablet || rows.count > 1 { sheet = .details(items) }
            }
        } label: {
            VStack(spacing: 2) {
                Text(item?.title ?? "").font(.system(size: window.tablet ? 15 : 12, weight: .semibold))
                    .minimumScaleFactor(0.75).lineLimit(height > 58 ? 2 : 1)
                Group {
                    if !group.isEmpty {
                        Text(group)
                    } else if !status.isEmpty && !room.isEmpty {
                        ViewThatFits(in: .horizontal) {
                            Text("\(status) · \(room)").fixedSize(horizontal: true, vertical: false)
                            Text(room).truncationMode(.middle)
                        }
                    } else if !status.isEmpty {
                        Text(status)
                    } else if height >= 48 && !room.isEmpty {
                        Text(room)
                    }
                }.font(.system(size: window.tablet ? 13 : 10)).lineLimit(1)
            }.padding(.horizontal, 2).frame(maxWidth: .infinity).frame(height: max(1, height - 3))
                .foregroundStyle(active ? Color.white : highlighted ? look.accent : ink)
                .background(rows.isEmpty ? .clear : active ? look.accent : look.accent.opacity(0.08),
                            in: RoundedRectangle(cornerRadius: 11))
                .overlay(RoundedRectangle(cornerRadius: 11).stroke(highlighted && !active ? look.accent : .clear, lineWidth: 1.5))
                .contentShape(Rectangle())
        }.frame(height: height)
            .disabled(rows.isEmpty && !model.courseEdits.ready)
            .accessibilityLabel(item?.title ?? "\(Day.label(day))第\(period)节添加课程")
            .accessibilityValue([group, status, room].filter { !$0.isEmpty }.joined(separator: "，"))
    }
}
