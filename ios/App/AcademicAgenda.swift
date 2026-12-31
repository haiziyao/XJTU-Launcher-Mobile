import SwiftUI

struct EventRow: View {
    @Environment(\.launcherLook) private var look
    let row: Reminder
    let now: Int64
    let today: Int
    let emphasized: Bool

    private var subject: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(row.title).font(.headline).fixedSize(horizontal: false, vertical: true)
            Text(row.detail ?? "课程未提供").font(.subheadline).foregroundStyle(muted)
        }
    }
    private var deadline: some View {
        VStack(alignment: .trailing, spacing: 4) {
            Text(row.whenLabel).font(.subheadline.weight(.medium))
            if row.endAtMs != nil || row.day < today {
                Text(row.remaining(now, today)).font(.caption.weight(.semibold))
                    .foregroundStyle(row.urgent(now) ? Color(rgb: 0xa34a08) : muted)
            }
        }
    }
    var body: some View {
        Group {
            if row.exam {
                VStack(alignment: .leading, spacing: 7) {
                    HStack(spacing: 8) {
                        Text(row.title).font(.headline).fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 0)
                        Text(row.remaining(now, today)).font(.caption.weight(.bold))
                            .padding(.horizontal, 9).padding(.vertical, 5)
                            .foregroundStyle(emphasized ? look.accent : muted)
                            .background((emphasized ? look.accent : muted).opacity(0.09), in: Capsule())
                            .fixedSize()
                    }
                    Label(row.whenLabel, systemImage: "calendar.badge.clock")
                        .font(.subheadline).foregroundStyle(muted)
                    Label([row.detail ?? "考场待定", row.seat.map { $0 + " 座" }].compactMap { $0 }.joined(separator: " · "),
                        systemImage: "mappin.and.ellipse").font(.subheadline).foregroundStyle(muted)
                }
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack {
                        subject
                        Spacer()
                        deadline
                    }
                    VStack(alignment: .leading, spacing: 6) {
                        subject
                        Text(row.whenLabel).font(.subheadline)
                        if row.endAtMs != nil || row.day < today {
                            Text(row.remaining(now, today)).font(.caption.weight(.semibold))
                                .foregroundStyle(row.urgent(now) ? Color(rgb: 0xa34a08) : muted)
                        }
                    }
                }
            }
        }.multilineTextAlignment(.leading).foregroundStyle(ink)
            .frame(maxWidth: .infinity, alignment: .leading).padding(13).contentShape(Rectangle())
    }
}

struct AcademicAgenda: View {
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    let exams: Bool
    let rows: [CampusRecord]
    let select: (CampusRecord) -> Void
    @State private var inspected: UUID?
    @State private var history = false

    private var unit: String { exams ? "场" : "项" }
    private var historyTitle: String { exams ? "已结束" : "已过截止" }

    var body: some View {
        AgendaClock(transitions: rows.flatMap { $0.event?.transitions ?? [] }) { now in
            let today = Day.index(Date(timeIntervalSince1970: Double(now) / 1000))
            let sorted = rows.sorted { Reminder.ordered($0.event, $1.event, now: now, today: today) }
            let groups = Dictionary(grouping: sorted) { $0.event?.phase(now, today) ?? .unknown }
            let active = groups[.active] ?? []
            let coming = active + (groups[.upcoming] ?? [])
            let later = groups[.unknown] ?? []
            let past = groups[.past] ?? []
            let available = coming + later + (history ? past : [])
            let chosen = available.first { $0.id == inspected } ?? available.first
            let list = ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    let title = exams ? (active.isEmpty ? "待考" : "进行中与待考") : "即将截止"
                    heading(title, coming.count)
                    section(coming, today, now, chosen?.id)
                    if !later.isEmpty {
                        heading("时间待定", later.count)
                        section(later, today, now, chosen?.id)
                    }
                    if !past.isEmpty {
                        Button { history.toggle() } label: {
                            HStack {
                                Text(historyTitle).font(.headline)
                                Spacer()
                                Text("\(past.count) \(unit)").font(.subheadline)
                                Image(systemName: history ? "chevron.up" : "chevron.down").font(.caption)
                            }.foregroundStyle(ink).padding(15).launcherPanel(18)
                        }
                        if history { section(past, today, now, chosen?.id) }
                    }
                    if !exams {
                        Text("时间以思源学堂为准。提交结果请在课程内确认。").font(.caption).foregroundStyle(look.caption)
                    }
                }.padding(.vertical, 6)
            }
            if window.landscape {
                SplitPanes(0.53) { list } second: {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 14) {
                            if let chosen {
                                Text(chosen.title).font(.title3.bold())
                                if let event = chosen.event {
                                    Text(event.remaining(now, today)).font(.subheadline.bold()).foregroundStyle(look.accent)
                                }
                                ForEach(chosen.fields.indices, id: \.self) { index in
                                    let field = chosen.fields[index]
                                    HStack(alignment: .top, spacing: 14) {
                                        Text(field.0).foregroundStyle(muted)
                                        Text(field.1)
                                    }.font(.subheadline)
                                }
                            } else {
                                Text("展开历史记录查看详情").foregroundStyle(muted)
                            }
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(18)
                    }.launcherPanel(strong: true)
                }
            } else { list }
        }
    }

    private func heading(_ title: String, _ count: Int) -> some View {
        HStack {
            Text(title).font(.headline)
            Spacer()
            Text("\(count) \(unit)").font(.subheadline)
        }.padding(.horizontal, 7).foregroundStyle(look.heading)
    }

    @ViewBuilder private func section(_ items: [CampusRecord], _ today: Int, _ now: Int64, _ selected: UUID?) -> some View {
        if !items.isEmpty {
            VStack(spacing: 0) {
                ForEach(items) { row in
                    Button {
                        if window.landscape { inspected = row.id } else { select(row) }
                    } label: {
                        Group {
                            if let event = row.event {
                                EventRow(row: event, now: now, today: today,
                                    emphasized: event.phase(now, today) == .active ||
                                        (row.id == items.first?.id && event.phase(now, today) == .upcoming))
                            } else {
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(row.title).font(.headline).foregroundStyle(ink)
                                    Text(row.detail.isEmpty ? "时间待定" : row.detail).font(.subheadline).foregroundStyle(muted)
                                }.frame(maxWidth: .infinity, alignment: .leading).padding(14)
                            }
                        }.background(window.landscape && row.id == selected ? look.accent.opacity(0.1) : .clear,
                                     in: RoundedRectangle(cornerRadius: 15))
                    }
                    if row.id != items.last?.id { Divider().padding(.horizontal, 13) }
                }
            }.launcherPanel(18, strong: true, print: false)
        }
    }
}
