import SwiftUI

/// Page-scoped filters leave the server query unchanged. Keep the original
/// details and every server-supplied action alongside each compact summary.
struct CampusResults<Details: View, Links: View>: View {
    @Environment(\.launcherLook) private var look
    let kind: String
    let batch: ServiceBatch
    let menu: [CampusOperation]
    @Binding var direction: String?
    let details: (Int) -> Details
    let links: (Int) -> Links
    @State private var group: String?
    @State private var onlyAlerts = false
    @State private var searching = false
    @State private var keyword = ""
    @State private var opened: Set<Int> = []

    private var active: String? { kind == "busLines" ? direction : group }
    private func choose(_ choice: String?) {
        if kind == "busLines" { direction = choice } else { group = choice }
    }

    var body: some View {
        let records = batch.filtered(group: active, flagged: onlyAlerts, keyword: keyword)
        let count = batch.rows.filter(\.alert).count
        let showMenu = batch.groups.count > 1 || active != nil
        if showMenu || count > 0 || kind == "departments" {
            VStack(alignment: .leading, spacing: 4) {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 12) { filters(showMenu, count) }.fixedSize(horizontal: true, vertical: false)
                    VStack(alignment: .leading, spacing: 0) { filters(showMenu, count) }
                }
                if searching {
                    TextField("部门名称或电话", text: $keyword).textFieldStyle(.roundedBorder).padding(.bottom, 8)
                }
            }.padding(.horizontal, 14).padding(.vertical, 3).frame(maxWidth: .infinity, alignment: .leading).glass()
        }
        if records.isEmpty {
            VStack(alignment: .leading, spacing: 4) {
                Text(kind == "busLines" ? "当天没有该方向的班次" : "本页没有符合条件的记录")
                Button("清除筛选") {
                    choose(nil)
                    onlyAlerts = false
                    keyword = ""
                }.frame(minHeight: 44)
            }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
        }
        ForEach(records) { row in
            if kind == "departments" {
                VStack(alignment: .leading, spacing: 6) {
                    title(row)
                    Text(row.subtitle).font(.subheadline).foregroundStyle(muted).textSelection(.enabled)
                }.padding().frame(maxWidth: .infinity, alignment: .leading).glass()
            } else {
                record(row)
            }
        }
    }

    private func record(_ row: ServiceBatch.Entry) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Button {
                if !opened.insert(row.id).inserted { opened.remove(row.id) }
            } label: {
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 5) {
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: 8) {
                                title(row).fixedSize(horizontal: true, vertical: false)
                                Spacer(minLength: 0)
                                badge(row).fixedSize(horizontal: true, vertical: false)
                            }
                            VStack(alignment: .leading, spacing: 6) { title(row); badge(row) }
                        }
                        if !row.subtitle.isEmpty {
                            Text(row.subtitle).font(.subheadline).foregroundStyle(
                                kind == "busLines" ? look.accent : muted
                            ).monospacedDigit()
                        }
                        if !row.detail.isEmpty { Text(row.detail).font(.footnote).foregroundStyle(muted) }
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    Image(systemName: opened.contains(row.id) ? "chevron.up" : "chevron.down")
                        .font(.caption.weight(.semibold)).foregroundStyle(muted)
                }.frame(minHeight: 44).multilineTextAlignment(.leading).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityHint(opened.contains(row.id) ? "收起详情" : "查看完整记录")
            if opened.contains(row.id) {
                Divider().padding(.vertical, 5)
                details(row.id)
            }
            if let day = row.day, let next = menu.first(where: { $0.kind == "punches" }) {
                NavigationLink {
                    OperationView(item: next, menu: menu, initial: ["from": day, "to": day])
                } label: {
                    Label("查看当天打卡", systemImage: "clock").font(.subheadline).frame(minHeight: 44)
                }
            }
            links(row.id)
        }.padding(.horizontal).padding(.vertical, 12).frame(maxWidth: .infinity, alignment: .leading).glass()
    }

    @ViewBuilder private func filters(_ showMenu: Bool, _ count: Int) -> some View {
        if let label = batch.groupTitle, showMenu {
            Menu {
                Button(label) { choose(nil) }
                ForEach(batch.groups, id: \.self) { name in
                    Button { choose(name) } label: {
                        if active == name { Label(name, systemImage: "checkmark") } else { Text(name) }
                    }
                }
            } label: {
                Label(active ?? label, systemImage: "line.3.horizontal.decrease.circle")
                    .frame(minHeight: 44).multilineTextAlignment(.leading)
            }
        }
        if count > 0 {
            Button { onlyAlerts.toggle() } label: {
                Label("仅异常 \(count)", systemImage: onlyAlerts ? "checkmark.circle.fill" : "circle")
                    .frame(minHeight: 44)
            }.accessibilityAddTraits(onlyAlerts ? .isSelected : [])
        }
        if kind == "departments" {
            Button {
                searching.toggle()
                keyword = ""
            } label: {
                Label(searching ? "全部部门" : "筛选部门", systemImage: "magnifyingglass").frame(minHeight: 44)
            }
        }
    }

    private func title(_ row: ServiceBatch.Entry) -> some View {
        Text(row.title).font(.headline).foregroundStyle(ink)
    }

    @ViewBuilder private func badge(_ row: ServiceBatch.Entry) -> some View {
        if let status = row.badge {
            let tone = row.alert ? Color(rgb: 0x934207) : look.accent
            Text(status).font(.footnote.weight(.semibold)).foregroundStyle(tone)
                .padding(.horizontal, 9).padding(.vertical, 4).background(tone.opacity(0.10), in: Capsule())
        }
    }
}
