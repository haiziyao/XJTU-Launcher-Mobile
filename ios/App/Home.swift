import SwiftUI

struct Home: View {
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    @Binding var panel: Panel?
    @Binding var week: Bool
    var refresh: (() -> Void)? = nil
    @State private var section = 0
    @State private var bubble: Int?
    @State private var miniPeriod: Int?
    @State private var forward = true
    @Namespace private var tabs
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @EnvironmentObject private var campus: CampusStore
    @State private var editingWidgets = false
    @State private var editingDock = false
    @State private var courseSearch = false
    @AppStorage("home.widgets") private var widgets = 7
    @AppStorage("home.shortcuts") private var pins = HomeLink.catalog.prefix(7).map(\.id).joined(separator: "|")
    static let sections = [
        ("日历", "calendar"), ("微课表", "tablecells"), ("待办", "checkmark.square"), ("考试", "graduationcap"),
    ]
    private var enabled: [Int] {
        let ids = Self.sections.indices.filter { widgets & (1 << $0) != 0 }
        return ids.isEmpty ? [0] : ids
    }
    private var active: Int { enabled.contains(section) ? section : enabled[0] }
    var body: some View {
        Group {
            if window.landscape {
                landscape
            } else {
                portrait
            }
        }
        .onChange(of: window.landscape) { _ in bubble = nil }
        .onChange(of: model.today) { _ in bubble = nil }
        .sheet(isPresented: $editingWidgets) {
            HomeWidgets(initial: enabled) { selection in
                widgets = selection
                bubble = nil
                if !enabled.contains(section) { section = enabled[0] }
            }
        }
        .sheet(
            isPresented: $editingDock,
            onDismiss: {
                if courseSearch {
                    courseSearch = false
                    panel = .search
                }
            }
        ) {
            HomePicker(raw: $pins, courseSearch: $courseSearch)
        }
    }

    private var landscape: some View {
        VStack(spacing: 6) {
            HStack(spacing: 10) {
                Button { model.returnHome() } label: { Text("今天").font(.title2.bold()).foregroundStyle(look.heading) }
                    .accessibilityIdentifier("home.today")
                Text(Day.label(model.today) + "  星期" + Day.weekdays[model.today - Day.monday(model.today)])
                    .font(.subheadline).lineLimit(1).minimumScaleFactor(0.7).foregroundStyle(look.caption)
                if let n = model.weekNumber(model.today) {
                    Text("第 \(n) 周").font(.caption.bold()).foregroundStyle(look.accent)
                        .padding(.horizontal, 9).padding(.vertical, 5).glass(12)
                }
                Spacer(minLength: 0)
                if let refresh { SymbolButton(symbol: "arrow.clockwise", title: "刷新日程", action: refresh) }
                SymbolButton(symbol: "photo", title: "切换壁纸") { panel = .pending("外观与壁纸") }
            }
            SplitPanes(0.49) {
                GeometryReader { proxy in
                    let minimum = CGFloat(Day.grid(model.browsingMonth).count / 7) * 32 + 76
                    ScrollView {
                        MonthView(bubble: .constant(nil)).frame(height: max(proxy.size.height, minimum))
                    }
                }.launcherPanel(strong: true)
            } second: {
                VStack(spacing: 8) {
                    HomeDayDetail(panel: $panel, week: $week)
                    quickDock
                }
            }
        }
    }

    private var quickDock: some View {
        GeometryReader { g in
            HStack(spacing: 0) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 0) {
                        ForEach(HomeLink.decode(pins)) { link in
                            Button {
                                if link.id == "课表" { week = true } else { panel = .pending(link.id) }
                            } label: {
                                HomeTile(link: link).frame(
                                    width: max(56, (g.size.width - 54) / (g.size.width < 370 ? 4 : 5)),
                                    height: 50)
                            }.accessibilityIdentifier("home.shortcut." + link.id)
                        }
                        if pins.isEmpty {
                            Button("添加快捷入口") { editingDock = true }.font(.subheadline).padding(.horizontal)
                        }
                    }
                }
                SymbolButton(symbol: "magnifyingglass", title: "搜索与管理快捷入口") { editingDock = true }
            }.padding(5).launcherPanel(21, strong: true)
        }.frame(height: 60)
    }

    private var portrait: some View {
        GeometryReader { geo in
            let narrow = geo.size.height < 640 || geo.size.width < 324
            let rows = max(5, Day.grid(model.browsingMonth).count / 7)
            let desired = min(48, max(38, geo.size.height * 0.066)) * CGFloat(rows) + (narrow ? 114 : 134)
            let height = max(216, min(desired, geo.size.height - (narrow ? 202 : 232)))
            VStack(spacing: 0) {
                HStack {
                    VStack(alignment: .leading, spacing: 6) {
                        Button {
                            model.returnHome()
                            if enabled.contains(0) {
                                section = 0
                                bubble = model.today
                            } else { panel = .agenda(model.today) }
                        } label: { Text("今天").profileTitle() }
                        .accessibilityIdentifier("home.today")
                        HStack(spacing: 9) {
                            Text(Day.label(model.today))
                            Text("星期" + Day.weekdays[model.today - Day.monday(model.today)])
                            if let n = model.weekNumber(model.today) {
                                Text("第 \(n) 周")
                                    .font(.system(size: 13, weight: .semibold)).foregroundStyle(look.accent)
                                    .padding(.horizontal, 9).padding(.vertical, 4).glass(10)
                            }
                        }.font(.system(size: 15, weight: .semibold)).foregroundStyle(look.caption)
                            .lineLimit(1).minimumScaleFactor(0.72)
                    }
                    Spacer(minLength: 0)
                    if let refresh {
                        SymbolButton(symbol: "arrow.clockwise", title: "刷新日程", action: refresh)
                    } else {
                        SymbolButton(symbol: "bell", title: "今日日程") { panel = .agenda(model.today) }
                    }
                    SymbolButton(symbol: "photo", title: "切换壁纸") { panel = .pending("外观与壁纸") }
                }.padding(.horizontal, 4).padding(.bottom, narrow ? 8 : 16)
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        ForEach(enabled, id: \.self) { i in
                            let item = Self.sections[i]
                            Button {
                                if i == 0 && active != 0 { model.returnHome() }
                                forward = i > active
                                bubble = nil
                                withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.23)) { section = i }
                            } label: {
                                HStack(spacing: 4) {
                                    if enabled.count < 4 || geo.size.width > 338 { Image(systemName: item.1) }
                                    Text(item.0)
                                }
                                .font(.system(size: 14, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.7)
                                .frame(maxWidth: .infinity).frame(height: 46)
                                .foregroundStyle(active == i ? look.accent : muted)
                                .background {
                                    if active == i {
                                        RoundedRectangle(cornerRadius: 17).fill(.white.opacity(0.88))
                                            .matchedGeometryEffect(id: "tab", in: tabs)
                                            .animation(
                                                reduceMotion
                                                    ? nil : .interpolatingSpring(stiffness: 510, damping: 37),
                                                value: active)
                                    }
                                }
                            }.accessibilityIdentifier("home.widget.\(i)")
                                .accessibilityAddTraits(active == i ? .isSelected : [])
                        }
                        Button {
                            editingWidgets = true
                        } label: {
                            Image(systemName: "plus").frame(width: 40, height: 46)
                        }
                        .accessibilityLabel("选择首页组件").foregroundStyle(look.accent)
                    }.background(look.accent.opacity(0.045))
                    Group {
                        switch active {
                        case 0: MonthView(bubble: $bubble)
                        case 1: HomeMiniWeek(bubble: $bubble, period: $miniPeriod, week: $week)
                        default:
                            HomeEvents(exams: active == 3, panel: $panel) { day in
                                model.selected = day
                                if enabled.contains(0) {
                                    forward = false
                                    section = 0
                                    bubble = day
                                } else {
                                    panel = .agenda(day)
                                }
                            }
                        }
                    }
                    .frame(maxWidth: .infinity).frame(height: height)
                    .id(active)
                    .transition(
                        .asymmetric(
                            insertion: .move(edge: forward ? .trailing : .leading).combined(with: .opacity),
                            removal: .move(edge: forward ? .leading : .trailing).combined(with: .opacity)))
                    if let status = campus.agendaStatus, active == 0 {
                        Button(status) { refresh?() }.font(.caption).foregroundStyle(muted)
                            .lineLimit(2).padding(.horizontal, 6).padding(.bottom, 6)
                    }
                }.launcherPanel(strong: true)
                HomeSeasonScene().padding(.horizontal, -16).padding(.top, -72).padding(.bottom, -59).zIndex(-1)
                quickDock
            }.frame(height: geo.size.height)
                .overlayPreferenceValue(DayAnchor.self) { anchors in
                    if let day = bubble, let anchor = anchors[day] {
                        GeometryReader { g in
                            DayPopup(
                                day: day, period: active == 1 ? miniPeriod : nil,
                                rect: g[anchor], size: g.size, close: { bubble = nil },
                                open: {
                                    bubble = nil
                                    panel = .agenda(day)
                                },
                                showWeek: {
                                    bubble = nil
                                    model.selected = day
                                    week = true
                                })
                        }
                    }
                }
        }
    }
}

private struct HomeWidgets: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.launcherLook) private var look
    @State private var draft: Set<Int>
    let save: (Int) -> Void

    init(initial: [Int], save: @escaping (Int) -> Void) {
        _draft = State(initialValue: Set(initial))
        self.save = save
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    Text("可多选，至少保留一项").font(.subheadline).foregroundStyle(muted)
                    ForEach(Home.sections.indices, id: \.self) { i in
                        let selected = draft.contains(i)
                        Button {
                            if selected { draft.remove(i) } else { draft.insert(i) }
                        } label: {
                            HStack {
                                Label(Home.sections[i].0, systemImage: Home.sections[i].1)
                                Spacer()
                                Image(systemName: selected ? "checkmark.square.fill" : "square")
                            }.padding(15).launcherPanel(16, print: false).contentShape(Rectangle())
                        }
                        .accessibilityIdentifier("widget.\(i)")
                        .accessibilityLabel(Home.sections[i].0)
                        .disabled(selected && draft.count == 1)
                        .accessibilityAddTraits(selected ? .isSelected : [])
                    }
                }.padding()
            }
            .background(look.accent.opacity(0.06)).foregroundStyle(look.accent)
            .navigationTitle("选择首页组件").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") {
                        save(draft.reduce(0) { $0 | (1 << $1) })
                        dismiss()
                    }
                }
            }
        }.tint(look.accent).presentationDetents([.medium, .large])
    }
}

// The flexible slot is bounded by the fixed widget and the shortcut dock.
private struct HomeSeasonScene: View {
    @AppStorage("season") private var season = -2
    @AppStorage("profile.wall.custom") private var custom = false
    @AppStorage("profile.wall.blur") private var blur = 0.0
    @EnvironmentObject private var model: CalendarModel

    var body: some View {
        GeometryReader { geometry in
            let mode = ProfileSeason.resolved(season, date: Day.date(model.today))
            if !custom, mode >= 0, geometry.size.height > 0,
                let image = UIImage(named: "scene_\(mode).webp")
            {
                let size = geometry.size
                let scale = max(size.width / image.size.width, size.height / image.size.height)
                let width = image.size.width * scale
                let height = image.size.height * scale
                let x = mode == 1 ? 0.65 : mode == 2 ? 0.15 : 0.5
                let y = mode == 1 ? 0.7 : mode == 2 ? 0.6 : 0.48
                Image(uiImage: image).resizable()
                    .frame(width: width, height: height)
                    .offset(x: (size.width - width) * x, y: (size.height - height) * y)
                    .blur(radius: blur)
                    .frame(width: size.width, height: size.height, alignment: .topLeading)
                    .clipped()
                    .mask(
                        LinearGradient(
                            stops: [
                                .init(color: .clear, location: 0), .init(color: .black, location: 0.36),
                                .init(color: .black, location: 0.64), .init(color: .clear, location: 1),
                            ], startPoint: .top, endPoint: .bottom))
            }
        }.allowsHitTesting(false).accessibilityHidden(true)
    }
}

private struct HomeDayDetail: View {
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var model: CalendarModel
    @EnvironmentObject private var campus: CampusStore
    @EnvironmentObject private var session: SchoolSession
    @Binding var panel: Panel?
    @Binding var week: Bool

    var body: some View {
        let day = model.selected
        let courses = model.lessons[day] ?? []
        let entries = model.agenda.filter { !$0.done }
        AgendaClock(transitions: entries.flatMap(\.transitions)) { now in
            let rows = entries.sorted { Reminder.ordered($0, $1, now: now, today: model.today) }
            let events = rows.filter { $0.day == day }
            let next = rows.filter { $0.day != day && $0.phase(now, model.today) != .past }
            ScrollView {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Button { panel = .agenda(day) } label: { Text(Day.label(day)).font(.headline).foregroundStyle(ink) }
                        Spacer()
                        Button("完整课表 ›") { week = true }.foregroundStyle(look.accent).font(.subheadline.bold())
                    }.frame(minHeight: 34)
                    if let status = campus.agendaStatus {
                        Text(status).font(.footnote).foregroundStyle(muted)
                    }
                    if courses.isEmpty && events.isEmpty && !model.loading && !model.failed &&
                        campus.agendaStatus == nil && session.status == nil && (model.accountScope == "demo" || session.savedAt(day) != nil) {
                        Text("当天暂无安排").font(.subheadline).foregroundStyle(muted).padding(.vertical, 14)
                    }
                    ForEach(Array(courses.enumerated()), id: \.offset) { _, course in
                        Button { week = true } label: {
                            HStack {
                                Image(systemName: "book").foregroundStyle(look.accent)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(course.title).font(.headline)
                                    Text("第 \(course.start)–\(course.end) 节 · " + (course.room ?? "地点待定"))
                                        .font(.footnote).foregroundStyle(muted)
                                }.multilineTextAlignment(.leading)
                                Spacer(minLength: 2)
                                if let live = model.live, live.focused.contains(course) {
                                    Text(live.bells.label).font(.caption.bold()).foregroundStyle(look.accent)
                                }
                            }.frame(minHeight: 50).contentShape(Rectangle())
                        }.accessibilityIdentifier("agenda.course.\(course.start)")
                    }
                    ForEach(events) { item in
                        Button { panel = .agenda(day) } label: {
                            EventRow(row: item, now: now, today: model.today, emphasized: true)
                        }
                    }
                    if window.tablet && !next.isEmpty {
                        Divider()
                        Text("近期安排").font(.headline).padding(.top, 8)
                        ForEach(next.prefix(4)) { item in
                            Button { model.selected = item.day } label: {
                                EventRow(row: item, now: now, today: model.today, emphasized: false)
                            }
                        }
                    }
                    HStack {
                        Button("查看日程") { panel = .agenda(day) }
                        Spacer()
                        Button("添加") { panel = .add }
                    }.font(.subheadline).foregroundStyle(look.accent).frame(minHeight: 38)
                }.padding(.horizontal, 14).padding(.vertical, 9)
            }.launcherPanel(19, strong: true).id(day)
        }
    }
}

private struct HomeEvents: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    let exams: Bool
    @Binding var panel: Panel?
    @EnvironmentObject private var campus: CampusStore
    @EnvironmentObject private var session: SchoolSession
    let show: (Int) -> Void
    var body: some View {
        let all = model.agenda.filter { $0.exam == exams && !$0.done }
        let unknown = campus.unknownCount(exams ? .exams : .homework)
        AgendaClock(transitions: all.flatMap(\.transitions)) { now in
            let rows = all.filter { $0.phase(now, model.today) != .past }
                .sorted { Reminder.ordered($0, $1, now: now, today: model.today) }
            VStack(spacing: 2) {
                HStack {
                    Text(exams ? "近期考试" : "近期作业").font(.headline)
                    Spacer()
                    Button("添加") { panel = .add }.foregroundStyle(look.accent)
                    if model.accountScope != "demo" {
                        Button(exams ? "全部考试 ›" : "全部作业 ›") { panel = .pending(exams ? "考试" : "思源学堂") }
                            .foregroundStyle(look.accent).font(.subheadline)
                    }
                }.padding(.horizontal, 10).frame(minHeight: 38)
                ScrollView {
                    LazyVStack(spacing: 0) {
                        if let status = model.dayEventStatus(campus, session: session) {
                            Text(status).font(.footnote).foregroundStyle(muted).padding(6)
                        } else if rows.isEmpty && unknown == 0 {
                            Text(exams ? "暂无待考场次" : "暂无即将截止的作业").foregroundStyle(muted).padding()
                        }
                        ForEach(rows) { row in
                            Button { show(row.day) } label: {
                                EventRow(row: row, now: now, today: model.today, emphasized: rows.first?.id == row.id)
                            }
                            if row.id != rows.last?.id { Divider() }
                        }
                        if unknown > 0 {
                            Button("\(unknown) 项时间待定 ›") { panel = .pending(exams ? "考试" : "思源学堂") }
                                .font(.subheadline).foregroundStyle(look.accent).frame(minHeight: 44)
                        }
                    }
                }.frame(maxWidth: .infinity)
            }.padding(10)
        }
    }
}

private struct HomeMiniWeek: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    @EnvironmentObject private var session: SchoolSession
    @Binding var bubble: Int?
    @Binding var period: Int?
    @Binding var week: Bool
    var body: some View {
        let start = Day.monday(model.selected)
        let days = (0..<7).map { start + $0 }
        let courses = days.map { model.lessons[$0] ?? [] }
        let count = model.selected >= start + 5 || courses.suffix(2).contains(where: { !$0.isEmpty }) ? 7 : 5
        let rows = max(5, (Int(courses.flatMap { $0 }.map(\.end).max() ?? 0) + 1) / 2)
        VStack(spacing: 4) {
            HStack {
                Text(Day.label(start) + "起").font(.subheadline.bold())
                Spacer()
                Button("完整课表 ›") { week = true }.foregroundStyle(look.accent).font(.subheadline)
            }.frame(height: 36)
            if let status = session.status {
                Text(status).font(.caption).foregroundStyle(muted).lineLimit(2)
            }
            HStack(spacing: 0) {
                Color.clear.frame(width: 33, height: 1)
                ForEach(0..<count, id: \.self) { i in
                    Text(Day.weekdays[i] + " " + String(Day.part(days[i], .day))).font(.caption).foregroundStyle(
                        model.selected == days[i] ? look.accent : muted
                    ).frame(maxWidth: .infinity)
                }
            }
            ScrollView {
                VStack(spacing: 0) {
                    ForEach(0..<rows, id: \.self) { index in
                        let first = index * 2 + 1
                        HStack(spacing: 0) {
                            Text("\(first)–\(first+1)").frame(width: 33).font(.caption2).foregroundStyle(muted)
                            ForEach(0..<count, id: \.self) { i in
                                let items = courses[i].filter {
                                    Int($0.start) <= first + 1 && Int($0.end) >= first
                                }
                                let live = model.live
                                let highlighted = live?.day == days[i] && live?.matches(items, first: first, last: first + 1) == true
                                let selected = highlighted && live?.bells.current == true
                                Button {
                                    period = first
                                    bubble = days[i]
                                } label: {
                                    VStack(spacing: 1) {
                                        Text((live?.focused.first(where: { items.contains($0) }) ?? items.first)?.title ?? "")
                                            .lineLimit(2).minimumScaleFactor(0.7)
                                            .font(.system(size: 12, weight: .semibold)).multilineTextAlignment(.center)
                                        if items.count > 1 {
                                            Text("共 \(items.count) 门").font(.system(size: 10)).lineLimit(1)
                                        } else if highlighted, let live {
                                            Text(live.bells.label).font(.system(size: 10, weight: .semibold)).lineLimit(1)
                                        }
                                    }
                                    .padding(2).frame(maxWidth: .infinity).frame(height: 50)
                                    .foregroundStyle(selected ? Color.white : highlighted ? look.accent : ink)
                                    .background(items.isEmpty ? Color.clear : selected ? look.accent : look.accent.opacity(0.065),
                                                in: RoundedRectangle(cornerRadius: 10))
                                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(highlighted && !selected ? look.accent : .clear, lineWidth: 1.5))
                                }
                                .accessibilityIdentifier("mini.\(i).\(first)")
                                .anchorPreference(key: DayAnchor.self, value: .bounds) {
                                    period == first ? [days[i]: $0] : [:]
                                }
                                .padding(2).disabled(items.isEmpty)
                            }
                        }
                    }
                }
            }
            LiveSummary(live: model.live)
        }.padding(12).swipe {
            bubble = nil
            model.selected += 7 * $0
        }
    }
}

struct MonthView: View {
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    @AppStorage("calendar.mark") private var mark = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var forward = true
    @EnvironmentObject var model: CalendarModel
    @Binding var bubble: Int?
    private func page(_ delta: Int) {
        bubble = nil
        forward = delta > 0
        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) { model.shiftMonth(delta) }
    }
    var body: some View {
        let month = model.browsingMonth
        let selected = model.highlightedDay
        let days = Day.grid(month)
        VStack(spacing: 0) {
            HStack {
                Text("\(Day.part(month,.month))月").font(.title3.bold())
                Text(String(Day.part(month, .year))).font(.subheadline.bold()).foregroundStyle(muted)
                Spacer()
                if selected != model.today || model.selected != model.today {
                    Button("今天") {
                        model.returnHome()
                        bubble = model.today
                    }.font(.subheadline.bold()).foregroundStyle(look.accent)
                }
                ForEach([-1, 1], id: \.self) { delta in
                    Button {
                        page(delta)
                    } label: {
                        Image(systemName: delta < 0 ? "chevron.left" : "chevron.right").font(.caption).frame(
                            width: 38, height: 44)
                    }.accessibilityLabel(delta < 0 ? "上个月" : "下个月")
                }
            }.padding(.horizontal, 6).padding(.top, 5)
            HStack(spacing: 0) {
                ForEach(0..<7) { i in
                    Text(Day.weekdays[i]).font(.system(size: 13, weight: .medium)).frame(maxWidth: .infinity)
                        .foregroundStyle(selected.map { $0 - Day.monday($0) } == i ? look.accent : muted)
                }
            }.frame(height: 25)
            VStack(spacing: 0) {
                ForEach(0..<(days.count / 7), id: \.self) { row in
                    HStack(spacing: 0) {
                        ForEach(0..<7) { col in
                            let day = days[7 * row + col]
                            let marker = model.marker(day)
                            Button {
                                model.selected = day
                                bubble = day
                            } label: {
                                DayBadge(day: day, marker: marker, outside: Day.month(day) != month, mark: mark)
                                    .opacity(Day.month(day) == month ? 1 : 0.35)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(Rectangle())
                            }.accessibilityLabel(Day.label(day))
                                .accessibilityValue(marker.rawValue)
                                .accessibilityAddTraits(selected == day ? .isSelected : [])
                                .anchorPreference(key: DayAnchor.self, value: .bounds) { [day: $0] }
                        }
                    }
                }
            }.id(month).transition(
                .asymmetric(
                    insertion: .move(edge: forward ? .trailing : .leading),
                    removal: .move(edge: forward ? .leading : .trailing)))
            if !window.landscape {
                Divider()
                HStack(spacing: 7) {
                    if mark == 1 {
                        Text("当天日程数").foregroundStyle(muted)
                    } else {
                        Label("课程", systemImage: "circle.fill").foregroundStyle(look.accent)
                        Label("作业", systemImage: "diamond.fill").foregroundStyle(.orange)
                        Label("考试", systemImage: "square").foregroundStyle(.red)
                    }
                    Button {
                        mark = (mark + 1) % 3
                    } label: {
                        HStack(spacing: 4) {
                            if mark != 1 { Text(mark == 0 ? "微点" : "底纹") }
                            Image(systemName: "arrow.triangle.2.circlepath")
                        }.foregroundStyle(muted).frame(minHeight: 38)
                    }.accessibilityLabel("切换日历标注，当前" + ["微点", "角标", "底纹"][mark])
                    Spacer()
                    Button("今日日程  ›") {
                        model.selected = model.today
                        bubble = model.today
                    }.foregroundStyle(look.accent)
                }.font(.system(size: 12, weight: .medium)).lineLimit(1).minimumScaleFactor(0.8).frame(height: 42)
                    .padding(.horizontal, 5)
            }
        }.padding(.horizontal, 12).swipe(page)
    }
}

struct DayBadge: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject var model: CalendarModel
    let day: Int
    let marker: CalendarModel.DayMarker
    let outside: Bool
    var mark = 0
    private var count: Int {
        (model.lessons[day]?.count ?? 0) + model.agenda.filter { $0.day == day && !$0.done }.count
    }
    private var tint: Color {
        if marker == .today { return look.accent }
        if marker == .inspecting { return look.accent.opacity(0.15) }
        guard !outside, mark == 2 else { return .clear }
        if model.has(day, exam: true) { return Color.red.opacity(0.13) }
        if model.has(day, exam: false) { return Color.orange.opacity(0.19) }
        return model.lessons[day]?.isEmpty == false ? look.accent.opacity(0.12) : .clear
    }
    var body: some View {
        GeometryReader { proxy in
            let side = max(0, min(40, proxy.size.width - 2, proxy.size.height - 2))
            let exam = !outside && model.has(day, exam: true)
            let shape = RoundedRectangle(cornerRadius: side * 0.34)
            Text(String(Day.part(day, .day))).font(.system(size: min(16, side * 0.51), weight: .semibold))
                .foregroundStyle(marker == .today ? .white : marker == .inspecting ? look.accent : ink)
                .frame(width: side, height: side)
                .background(tint, in: shape)
                .overlay(shape.stroke(exam ? Color.red : .clear, lineWidth: 1.3))
                .overlay(alignment: .bottom) {
                    if !outside && mark == 0 && model.lessons[day]?.isEmpty == false {
                        Circle().fill(marker == .today ? .white : look.accent).frame(width: 4.5, height: 4.5).padding(
                            .bottom, 2)
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if !outside && mark == 1 && count > 0 {
                        Text(String(count)).font(.system(size: 9, weight: .bold)).foregroundStyle(.white)
                            .padding(2).background(look.accent, in: Capsule()).overlay(
                                Capsule().stroke(Color.white))
                    } else if !outside && mark == 0 && model.has(day, exam: false) {
                        Rectangle().fill(.orange).frame(width: 6, height: 6).rotationEffect(.degrees(45)).padding(
                            4)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

private struct HomeLink: Identifiable {
    let id: String
    let icon: String
    let keywords: String
    init(_ id: String, _ icon: String, _ keywords: String = "") {
        self.id = id
        self.icon = icon
        self.keywords = keywords
    }
    static let catalog: [HomeLink] = [
        .init("图书馆", "building.columns", "座位 预约 空座 选座 签到"),
        .init("校园卡", "creditcard", "余额 流水 消费 账单"),
        .init("成绩", "chart.bar", "学分 绩点"),
        .init("思源学堂", "book", "作业 待办"),
        .init("空闲教室", "door.left.hand.open", "自习 楼宇"),
        .init("校园公告", "megaphone", "通知"),
        .init("考试", "graduationcap", "考场"),
        .init("课表", "calendar", "课程"),
        .init("选课", "checklist", "学业进度 课程检索 志愿预排"),
        .init("社区", "person.3", "Welcome"),
        .init("聊天室", "bubble.left.and.bubble.right", "Chat"),
        .init("OpenLife", "text.book.closed", "文章 访谈 自述"),
        .init("我的收藏", "bookmark", "OpenLife"),
        .init("外观与壁纸", "photo", "背景 主题"),
        .init("字体美化", "textformat"),
        .init("个人头像", "person"),
        .init("账号管理", "person.crop.circle", "登录"),
        .init("检查更新", "arrow.down.circle"),
    ]
    static func decode(_ raw: String) -> [HomeLink] {
        var seen = Set<String>()
        return raw.split(separator: "|").compactMap { id in
            guard seen.insert(String(id)).inserted else { return nil }
            return catalog.first { $0.id == id }
        }
    }
}

private struct HomeTile: View {
    @Environment(\.launcherLook) private var look
    let link: HomeLink
    var body: some View {
        VStack(spacing: 4) {
            Image(systemName: link.icon).symbolVariant(.fill).font(.system(size: 19, weight: .medium))
            Text(link.id).font(.system(size: 11, weight: .medium)).lineLimit(1).minimumScaleFactor(0.72)
        }.foregroundStyle(look.shortcut).frame(maxWidth: .infinity).contentShape(Rectangle())
    }
}

private struct HomePicker: View {
    @Environment(\.launcherLook) private var look
    @Environment(\.dismiss) private var dismiss
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @Binding var raw: String
    @Binding var courseSearch: Bool
    @State private var query = ""
    @State private var reveal: String?
    @State private var removed: (id: String, index: Int)?
    private var pins: [HomeLink] { HomeLink.decode(raw) }
    private var ids: [String] { pins.map(\.id) }
    private var search: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }
    private func matches(_ link: HomeLink) -> Bool {
        search.isEmpty || (link.id + " " + link.keywords).localizedCaseInsensitiveContains(search)
    }
    private func move(_ id: String, to index: Int?) {
        guard HomeLink.catalog.contains(where: { $0.id == id }) else { return }
        var next = ids.filter { $0 != id }
        if let index {
            next.insert(id, at: min(next.count, max(0, index)))
            if removed?.id == id { removed = nil }
            reveal = id
        } else if let previous = ids.firstIndex(of: id) {
            removed = (id, previous)
            UIAccessibility.post(notification: .announcement, argument: "已移除\(id)，可以撤销")
        }
        withAnimation { raw = next.joined(separator: "|") }
    }
    private func tile(_ link: HomeLink, added: Bool) -> some View {
        Button {
            move(link.id, to: added ? nil : ids.count)
        } label: {
            HomeTile(link: link).frame(height: 55)
                .overlay(alignment: .topTrailing) {
                    Image(systemName: added ? "minus.circle.fill" : "plus.circle.fill")
                        .foregroundStyle(added ? .red : .green).background(.white, in: Circle()).font(.callout.bold())
                }
        }
        .accessibilityLabel((added ? "移除" : "添加") + link.id)
        .accessibilityHint(added ? "从首页移除，可撤销" : "添加到首页")
        .draggable(link.id)
    }
    private var choices: some View {
        let available = HomeLink.catalog.filter { !ids.contains($0.id) && matches($0) }
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("可添加  \(available.count)").font(.subheadline.bold())
                Spacer()
                if !available.isEmpty {
                    Text("轻点添加到首页").font(.caption).foregroundStyle(muted)
                }
            }
            ScrollView {
                if available.isEmpty {
                    VStack(spacing: 6) {
                        if search.isEmpty {
                            Text("全部入口都已添加")
                        } else {
                            Text(pins.contains(where: matches) ? "匹配的入口已添加到首页" : "没有匹配的快捷入口")
                            Button { query = "" } label: {
                                Text("查看全部入口").foregroundStyle(look.accent).frame(minHeight: 44)
                            }
                        }
                    }.font(.subheadline).frame(maxWidth: .infinity).padding(.vertical, 8)
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 58), spacing: 14)], spacing: 15) {
                        ForEach(available) { link in tile(link, added: false) }
                    }
                }
            }
            .scrollDismissesKeyboard(.immediately)
            .dropDestination(for: String.self) { names, _ in
                guard let name = names.first, ids.contains(name) else { return false }
                move(name, to: nil)
                return true
            }
        }
    }

    private var tray: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                if let removed, !ids.contains(removed.id) {
                    Text("已移除「\(removed.id)」").font(.subheadline.bold())
                    Spacer()
                    Button { move(removed.id, to: removed.index) } label: {
                        Text("撤销").foregroundStyle(look.accent).frame(minWidth: 44, minHeight: 44)
                    }
                } else {
                    Text("已添加  \(pins.count)").font(.subheadline.bold())
                    Spacer()
                    if !pins.isEmpty {
                        Text("轻点移除 · 长按拖动排序").font(.caption).foregroundStyle(muted)
                    }
                }
            }.frame(minHeight: 44)
            ScrollViewReader { scroll in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(pins) { link in
                            let index = ids.firstIndex(of: link.id) ?? 0
                            tile(link, added: true).frame(width: 58)
                                .opacity(matches(link) ? 1 : 0.4)
                                .accessibilityAction(named: "前移") { move(link.id, to: index - 1) }
                                .accessibilityAction(named: "后移") { move(link.id, to: index + 1) }
                                .dropDestination(for: String.self) { names, _ in
                                    guard let name = names.first,
                                        HomeLink.catalog.contains(where: { $0.id == name })
                                    else { return false }
                                    move(name, to: index)
                                    return true
                                }.id(link.id)
                        }
                    }.padding(8)
                }.frame(height: 78).glass(19)
                    .overlay {
                        if pins.isEmpty {
                            Text("点带加号的图标，或拖到这里").foregroundStyle(muted).font(.caption)
                                .frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(Rectangle())
                                .dropDestination(for: String.self) { names, _ in
                                    guard let name = names.first,
                                        HomeLink.catalog.contains(where: { $0.id == name })
                                    else { return false }
                                    move(name, to: 0)
                                    return true
                                }
                        }
                    }
                    .onChange(of: reveal) { id in
                        if let id {
                            withAnimation { scroll.scrollTo(id, anchor: .center) }
                            reveal = nil
                        }
                    }
                    .onChange(of: query) { _ in reveal = pins.first(where: matches)?.id }
            }
        }
    }

    var body: some View {
        NavigationStack {
            let compact = verticalSizeClass == .compact
            let layout = compact ? AnyLayout(HStackLayout(alignment: .top, spacing: 16))
                                 : AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            layout {
                choices.frame(maxWidth: .infinity)
                tray.frame(maxWidth: .infinity)
            }.padding(.horizontal).padding(.vertical, compact ? 4 : 12)
                .background(look.accent.opacity(0.07)).foregroundStyle(ink)
                .navigationTitle("管理快捷入口").navigationBarTitleDisplayMode(.inline)
                .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "搜索功能或站点")
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("搜索课程") {
                            courseSearch = true
                            dismiss()
                        }
                    }
                    ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } }
                }
        }.tint(look.accent)
    }
}

private struct DayAnchor: PreferenceKey {
    static let defaultValue: [Int: Anchor<CGRect>] = [:]
    static func reduce(value: inout [Int: Anchor<CGRect>], nextValue: () -> [Int: Anchor<CGRect>]) {
        value.merge(nextValue()) { _, new in new }
    }
}

private struct DayPopup: View {
    @Environment(\.launcherLook) private var look
    @EnvironmentObject private var model: CalendarModel
    @EnvironmentObject private var campus: CampusStore
    @EnvironmentObject private var session: SchoolSession
    let day: Int
    let period: Int?
    let rect: CGRect
    let size: CGSize
    let close, open, showWeek: () -> Void
    @State private var measured: CGFloat = 168
    var body: some View {
        let width = max(1, min(252, size.width))
        let left = max(0, min(rect.midX - width / 2, size.width - width))
        let below = rect.minY - measured < 120 && size.height - rect.maxY > rect.minY
        let y = below ? rect.maxY + 10 : rect.minY - measured - 10
        let events =
            period == nil ? model.agenda.filter { $0.day == day && !$0.done }.sorted(by: Reminder.earlier) : []
        let courses = (model.lessons[day] ?? []).filter {
            guard let period else { return true }
            return Int($0.start) <= period + 1 && Int($0.end) >= period
        }
        ZStack(alignment: .topLeading) {
            Color.black.opacity(0.001).contentShape(Rectangle()).onTapGesture(perform: close)
            ViewThatFits(in: .vertical) {
                rows(courses, events)
                ScrollView { rows(courses, events) }
            }
            .frame(width: width).frame(maxHeight: min(310, size.height * 0.48), alignment: .top)
            .fixedSize(horizontal: false, vertical: true)
            .background(
                GeometryReader { g in
                    Color.clear.onAppear { measured = g.size.height }
                        .onChange(of: g.size.height) { measured = $0 }
                }
            )
            .background(.white, in: RoundedRectangle(cornerRadius: 18))
            .background(alignment: below ? .topLeading : .bottomLeading) {
                Rectangle().fill(.white).frame(width: 14, height: 14).rotationEffect(.degrees(45))
                    .offset(x: max(21, min(width - 21, rect.midX - left)) - 7, y: below ? -6 : 6)
            }
            .shadow(color: ink.opacity(0.18), radius: 10, y: 4)
            .offset(x: left, y: max(0, min(y, size.height - measured)))
            .accessibilityAddTraits(.isModal)
        }
    }
    private func rows(_ courses: [DemoLesson], _ events: [Reminder]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(Day.label(day) + " 星期" + Day.weekdays[day - Day.monday(day)]).bold()
                Spacer()
                Button(action: close) { Image(systemName: "xmark").frame(width: 28, height: 28) }
                    .accessibilityLabel("关闭日程")
            }
            if period == nil, let status = model.dayScheduleStatus(day, session: session) ?? model.dayEventStatus(campus, session: session) {
                Text(status).font(.caption).foregroundStyle(muted)
            } else if courses.isEmpty && events.isEmpty {
                Text("当天暂无安排").foregroundStyle(muted)
            }
            ForEach(Array(courses.enumerated()), id: \.offset) { _, course in
                Button(action: showWeek) {
                    HStack {
                        Text("\(course.start)–\(course.end) 节").font(.caption).foregroundStyle(muted)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(course.title).fontWeight(.semibold).foregroundStyle(look.accent)
                            Text(course.room.flatMap { $0.isEmpty ? nil : $0 } ?? "地点待定")
                                .font(.caption).foregroundStyle(muted)
                        }
                        Spacer(minLength: 0)
                    }.frame(minHeight: 36).contentShape(Rectangle())
                }.accessibilityIdentifier("agenda.course.\(course.start)")
            }
            ForEach(events) { event in
                Button(action: open) {
                    VStack(alignment: .leading, spacing: 2) {
                        Label(event.title, systemImage: event.exam ? "graduationcap" : "diamond").lineLimit(2)
                        if !event.subtitle.isEmpty { Text(event.subtitle).font(.caption).foregroundStyle(muted) }
                    }
                }
            }
            Button("查看当天日程", action: open).foregroundStyle(look.accent).frame(minHeight: 30)
        }.font(.subheadline).padding(14).frame(maxWidth: .infinity, alignment: .leading)
    }
}
