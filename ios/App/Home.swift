import SwiftUI

struct Home: View {
    @EnvironmentObject var model: CalendarModel
    @Binding var panel: Panel?
    @Binding var week: Bool
    var refresh: (() -> Void)? = nil
    @State private var section = 0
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
        GeometryReader { geo in
            let narrow = geo.size.height < 575
            VStack(spacing: 0) {
                HStack {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("今天").profileTitle()
                        HStack(spacing: 9) {
                            Text(Day.label(model.today))
                            Text("星期" + Day.weekdays[model.today - Day.monday(model.today)])
                            if let n = model.weekNumber(model.today) {
                                Text("第 \(n) 周")
                                    .font(.system(size: 13, weight: .semibold)).foregroundStyle(rose)
                                    .padding(.horizontal, 9).padding(.vertical, 4).glass(10)
                            }
                        }.font(.system(size: 15, weight: .semibold)).foregroundStyle(muted)
                            .lineLimit(1).minimumScaleFactor(0.72)
                    }
                    Spacer(minLength: 0)
                    SymbolButton(symbol: "photo", title: "切换壁纸") { panel = .pending("外观与壁纸") }
                    if let refresh {
                        SymbolButton(symbol: "arrow.clockwise", title: "刷新日程", action: refresh)
                    } else {
                        SymbolButton(symbol: "bell", title: "今日日程") { panel = .agenda(model.today) }
                    }
                }.padding(.horizontal, 4).padding(.bottom, narrow ? 8 : 18)
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        ForEach(enabled, id: \.self) { i in
                            let item = Self.sections[i]
                            Button {
                                withAnimation(.easeOut(duration: 0.2)) { section = i }
                            } label: {
                                HStack(spacing: 4) {
                                    Image(systemName: item.1)
                                    Text(item.0)
                                }
                                .font(.system(size: 14, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.7)
                                .frame(maxWidth: .infinity).frame(height: 46)
                                .foregroundStyle(active == i ? rose : muted)
                                .background(
                                    active == i ? Color.white.opacity(0.65) : .clear,
                                    in: RoundedRectangle(cornerRadius: 18))
                            }.accessibilityAddTraits(active == i ? .isSelected : [])
                        }
                        Button {
                            editingWidgets = true
                        } label: {
                            Image(systemName: "plus").frame(width: 40, height: 46)
                        }
                        .accessibilityLabel("选择首页组件").foregroundStyle(rose)
                    }.background(Color.pink.opacity(0.06))
                    Group {
                        switch active {
                        case 0: MonthView(panel: $panel)
                        case 1: HomeMiniWeek(panel: $panel, week: $week)
                        default: HomeEvents(exams: active == 3, panel: $panel)
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: max(214, min(370, geo.size.height - (narrow ? 192 : 243))))
                    .clipped()
                }.glass()
                HomeSeasonScene().padding(.horizontal, -16)
                GeometryReader { g in
                    HStack(spacing: 0) {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 0) {
                                ForEach(HomeLink.decode(pins)) { link in
                                    Button {
                                        if link.id == "课表" { week = true } else { panel = .pending(link.id) }
                                    } label: {
                                        HomeTile(link: link).frame(
                                            width: max(52, (g.size.width - 54) / 5), height: 46)
                                    }
                                }
                                if pins.isEmpty {
                                    Button("添加快捷入口") { editingDock = true }.font(.subheadline).padding(.horizontal)
                                }
                            }
                        }
                        SymbolButton(symbol: "magnifyingglass", title: "搜索与管理快捷入口") { editingDock = true }
                    }.padding(5).glass(19)
                }.frame(height: 56)
            }.frame(height: geo.size.height)
        }
        .sheet(isPresented: $editingWidgets) {
            NavigationStack {
                List {
                    ForEach(Self.sections.indices, id: \.self) { i in
                        Toggle(
                            isOn: Binding(
                                get: { enabled.contains(i) },
                                set: { on in
                                    if on { widgets |= 1 << i } else if enabled.count > 1 { widgets &= ~(1 << i) }
                                })
                        ) { Label(Self.sections[i].0, systemImage: Self.sections[i].1) }
                        .disabled(enabled.count == 1 && active == i)
                    }
                }.navigationTitle("选择首页组件").navigationBarTitleDisplayMode(.inline)
                    .toolbar { Button("完成") { editingWidgets = false } }
            }.tint(rose).presentationDetents([.medium, .large])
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
}

// The flexible slot is bounded by the fixed widget and the shortcut dock.
private struct HomeSeasonScene: View {
    @AppStorage("season") private var season = 0
    @AppStorage("profile.wall.custom") private var custom = false
    @AppStorage("profile.wall.blur") private var blur = 0.0
    @EnvironmentObject private var model: CalendarModel

    var body: some View {
        GeometryReader { geometry in
            let mode = ProfileSeason.resolved(season, date: Day.date(model.today))
            if !custom, mode >= 0, geometry.size.height > 0,
                let url = Bundle.main.url(forResource: "scene_\(mode)", withExtension: "webp"),
                let image = UIImage(contentsOfFile: url.path)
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
                    .mask(LinearGradient(stops: [
                        .init(color: .clear, location: 0), .init(color: .black, location: 0.08),
                        .init(color: .black, location: 0.92), .init(color: .clear, location: 1),
                    ], startPoint: .top, endPoint: .bottom))
            }
        }.allowsHitTesting(false).accessibilityHidden(true)
    }
}

private struct HomeEvents: View {
    @EnvironmentObject var model: CalendarModel
    let exams: Bool
    @Binding var panel: Panel?
    var body: some View {
        let rows = model.agenda.filter { $0.exam == exams && !$0.done && (!exams || $0.day >= model.today) }
            .sorted(by: Reminder.earlier)
        VStack {
            HStack {
                Text(exams ? "近期考试" : "近期作业").font(.headline)
                Spacer()
                Button("添加") { panel = .add }.foregroundStyle(rose)
            }
            ScrollView {
                if rows.isEmpty { Text("暂无记录").foregroundStyle(muted).padding() }
                ForEach(rows) { row in
                    Button {
                        model.selected = row.day
                        panel = .agenda(row.day)
                    } label: {
                        HomeDeadline(row: row, today: model.today)
                    }
                    Divider()
                }
            }.frame(maxWidth: .infinity)
        }.padding(18)
    }
}

private struct HomeDeadline: View {
    let row: Reminder
    let today: Int

    private var tone: Color {
        switch row.day - today {
        case ...3: return Color(red: 201 / 255, green: 51 / 255, blue: 66 / 255)
        case ...7: return Color(red: 166 / 255, green: 108 / 255, blue: 0)
        default: return ink
        }
    }

    private var due: String {
        let days = row.day - today
        let label = days == 0 ? "今天" : days == 1 ? "明天" : Day.label(row.day)
        let time = row.exam ? (row.time ?? "") : String((row.time ?? "").prefix(5))
        return time.isEmpty ? label : label + " " + time
    }

    var body: some View {
        HStack(spacing: 6) {
            Text(row.title).font(.system(size: 14)).truncationMode(.tail)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(due).font(.system(size: 12, weight: .semibold)).foregroundStyle(tone).fixedSize()
        }
        .lineLimit(1).frame(minHeight: 42).contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityLabel([row.title, Day.label(row.day), row.subtitle].joined(separator: " "))
    }
}

private struct HomeMiniWeek: View {
    @EnvironmentObject var model: CalendarModel
    @Binding var panel: Panel?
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
                Button("完整课表 ›") { week = true }.foregroundStyle(rose).font(.subheadline)
            }.frame(height: 36)
            HStack(spacing: 0) {
                Color.clear.frame(width: 33, height: 1)
                ForEach(0..<count, id: \.self) { i in
                    Text(Day.weekdays[i] + " " + String(Day.part(days[i], .day))).font(.caption).foregroundStyle(
                        model.selected == days[i] ? rose : muted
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
                                let selected = days[i] == model.selected && items.first == courses[i].first
                                Button {
                                    model.selected = days[i]
                                    panel = .agenda(days[i])
                                } label: {
                                    Text(items.first?.title ?? "").lineLimit(3).minimumScaleFactor(0.7)
                                        .font(.system(size: 12, weight: .semibold)).multilineTextAlignment(.center)
                                        .padding(2).frame(maxWidth: .infinity).frame(height: 54)
                                        .foregroundStyle(selected ? Color.white : ink)
                                        .background(
                                            items.isEmpty ? Color.clear : selected ? rose : .white.opacity(0.68),
                                            in: RoundedRectangle(cornerRadius: 10))
                                }.padding(2).disabled(items.isEmpty)
                            }
                        }
                    }
                }
            }
        }.padding(12).swipe { model.selected += 7 * $0 }
    }
}

struct MonthView: View {
    @State private var mark = 0
    @EnvironmentObject var model: CalendarModel
    @Binding var panel: Panel?
    var body: some View {
        let selected = model.selected
        let days = Day.grid(selected)
        VStack(spacing: 0) {
            HStack {
                Text("\(Day.part(selected,.month))月").font(.title3.bold())
                Text(String(Day.part(selected, .year))).font(.subheadline.bold()).foregroundStyle(muted)
                Spacer()
                ForEach([-1, 1], id: \.self) { delta in
                    Button {
                        model.shiftMonth(delta)
                    } label: {
                        Image(systemName: delta < 0 ? "chevron.left" : "chevron.right").font(.caption).frame(
                            width: 38, height: 44)
                    }.accessibilityLabel(delta < 0 ? "上个月" : "下个月")
                }
            }.padding(.horizontal, 6).padding(.top, 5)
            HStack(spacing: 0) {
                ForEach(0..<7) { i in
                    Text(Day.weekdays[i]).font(.system(size: 13, weight: .medium)).frame(maxWidth: .infinity)
                        .foregroundStyle(selected - Day.monday(selected) == i ? rose : muted)
                }
            }.frame(height: 25)
            ForEach(0..<(days.count / 7), id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(0..<7) { col in
                        let day = days[7 * row + col]
                        Button {
                            model.selected = day
                            panel = .agenda(day)
                        } label: {
                            DayBadge(day: day, active: day == selected, mark: mark)
                                .opacity(Day.month(day) == Day.month(selected) ? 1 : 0.35)
                                .frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(Rectangle())
                        }.accessibilityLabel(Day.label(day))
                    }
                }
            }
            Divider()
            HStack(spacing: 7) {
                if mark == 1 {
                    Text("当天日程数").foregroundStyle(muted)
                } else {
                    Label("课程", systemImage: "circle.fill").foregroundStyle(rose)
                    Label("作业", systemImage: "diamond.fill").foregroundStyle(.orange)
                    Label("考试", systemImage: "square").foregroundStyle(.red)
                }
                Button {
                    mark = (mark + 1) % 3
                } label: {
                    Image(systemName: "arrow.triangle.2.circlepath").foregroundStyle(muted).frame(
                        width: 26, height: 38)
                }.accessibilityLabel("切换日历标注，当前" + ["微点", "角标", "底纹"][mark])
                Spacer()
                Button("今日日程  ›") {
                    model.selected = model.today
                    panel = .agenda(model.today)
                }.foregroundStyle(rose)
            }.font(.system(size: 12, weight: .medium)).lineLimit(1).minimumScaleFactor(0.8).frame(height: 42)
                .padding(.horizontal, 5)
        }.padding(.horizontal, 12).swipe { model.shiftMonth($0) }
    }
}

struct DayBadge: View {
    @EnvironmentObject var model: CalendarModel
    let day: Int
    let active: Bool
    var mark = 0
    private var count: Int {
        (model.lessons[day]?.count ?? 0) + model.agenda.filter { $0.day == day && !$0.done }.count
    }
    private var tint: Color {
        if active { return rose }
        guard mark == 2 else { return .clear }
        if model.has(day, exam: true) { return Color.red.opacity(0.13) }
        if model.has(day, exam: false) { return Color.orange.opacity(0.19) }
        return model.lessons[day]?.isEmpty == false ? rose.opacity(0.12) : .clear
    }
    var body: some View {
        GeometryReader { proxy in
            let side = max(0, min(40, proxy.size.width - 2, proxy.size.height - 2))
            let exam = model.has(day, exam: true)
            let shape = RoundedRectangle(cornerRadius: side * 0.34)
            Text(String(Day.part(day, .day))).font(.system(size: min(16, side * 0.51), weight: .semibold))
                .foregroundStyle(active ? Color.white : (exam ? .red : ink))
                .frame(width: side, height: side)
                .background(tint, in: shape)
                .overlay(shape.stroke(exam ? Color.red : .clear, lineWidth: 1.3))
                .overlay(alignment: .bottom) {
                    if mark == 0 && model.lessons[day]?.isEmpty == false {
                        Circle().fill(active ? .white : rose).frame(width: 4.5, height: 4.5).padding(.bottom, 2)
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if mark == 1 && count > 0 {
                        Text(String(count)).font(.system(size: 9, weight: .bold)).foregroundStyle(.white)
                            .padding(2).background(rose, in: Capsule()).overlay(Capsule().stroke(Color.white))
                    } else if mark == 0 && model.has(day, exam: false) {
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
        .init("图书馆", "building.columns", "座位 预约 空座"),
        .init("校园卡", "creditcard", "余额 流水"),
        .init("成绩", "chart.bar", "学分 绩点"),
        .init("思源学堂", "book", "作业 待办"),
        .init("空闲教室", "door.left.hand.open", "自习 楼宇"),
        .init("校园公告", "megaphone", "通知"),
        .init("考试", "graduationcap", "考场"),
        .init("课表", "calendar", "课程"),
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
    let link: HomeLink
    var body: some View {
        VStack(spacing: 4) {
            Image(systemName: link.icon).font(.system(size: 17))
            Text(link.id).font(.system(size: 11, weight: .medium)).lineLimit(1).minimumScaleFactor(0.72)
        }.frame(maxWidth: .infinity).contentShape(Rectangle())
    }
}

private struct HomePicker: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var raw: String
    @Binding var courseSearch: Bool
    @State private var query = ""
    @State private var reveal: String?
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
            reveal = id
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
                        .foregroundStyle(added ? .red : .green).background(.white, in: Circle()).font(.caption)
                }
        }
        .accessibilityLabel((added ? "移除" : "添加") + link.id)
        .draggable(link.id)
    }
    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                let available = HomeLink.catalog.filter { !ids.contains($0.id) && matches($0) }
                Text("可添加  \(available.count)").font(.subheadline.bold())
                ScrollView {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 14), count: 4), spacing: 15)
                    {
                        ForEach(available) { link in tile(link, added: false) }
                    }
                }.dropDestination(for: String.self) { names, _ in
                    guard let name = names.first, ids.contains(name) else { return false }
                    move(name, to: nil)
                    return true
                }
                HStack {
                    Text("已添加  \(pins.count)").font(.subheadline.bold())
                    Spacer()
                    Text("长按拖动排序").font(.caption).foregroundStyle(muted)
                }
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
                            if pins.isEmpty { Text("点击上方入口添加").foregroundStyle(muted).font(.caption).padding() }
                        }.padding(8)
                    }.frame(height: 78).glass(19)
                        .onChange(of: reveal) { id in
                            if let id {
                                withAnimation { scroll.scrollTo(id, anchor: .center) }
                                reveal = nil
                            }
                        }
                        .onChange(of: query) { _ in reveal = pins.first(where: matches)?.id }
                }
            }.padding().background(rose.opacity(0.07)).foregroundStyle(ink)
                .navigationTitle("快捷入口").navigationBarTitleDisplayMode(.inline)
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
        }.tint(rose)
    }
}
