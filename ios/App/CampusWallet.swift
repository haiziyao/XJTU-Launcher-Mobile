import SwiftUI

struct CampusWallet: View {
    @Environment(\.launcherWindow) private var window
    @Environment(\.launcherLook) private var look
    let balance: WalletBalance
    let rows: [CampusRecord]
    let select: (CampusRecord) -> Void

    var body: some View {
        if window.landscape {
            SplitPanes(0.41) {
                GeometryReader { proxy in
                    ScrollView {
                        VStack(spacing: 6) {
                            summary
                            explanation
                        }.frame(minHeight: max(0, proxy.size.height))
                    }
                }.launcherPanel(23, strong: true)
            } second: {
                ScrollView { ledger }
            }
        } else {
            ScrollView {
                VStack(spacing: 14) {
                    summary.launcherPanel(23, strong: true)
                    ledger
                    if balance.hasLedger { explanation }
                }
            }
        }
    }

    private var summary: some View {
        VStack(alignment: .leading, spacing: 14) {
            ViewThatFits(in: .horizontal) {
                HStack {
                    Label("校园卡余额", systemImage: "creditcard")
                    Spacer()
                    updated
                }
                VStack(alignment: .leading, spacing: 6) {
                    Label("校园卡余额", systemImage: "creditcard")
                    updated
                }
            }.font(.subheadline.weight(.medium)).foregroundStyle(muted)
            Text(balance.amount).font(.largeTitle.bold()).minimumScaleFactor(0.55).lineLimit(1)
            Divider()
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 14) {
                    metric("今日支出", balance.today)
                    metric("本月至今支出", balance.month)
                }
                VStack(alignment: .leading, spacing: 10) {
                    metric("今日支出", balance.today)
                    metric("本月至今支出", balance.month)
                }
            }
            let end = Day.index(balance.asOf)
            Text("\(Day.part(end, .month)) 月 1 日至 \(Day.part(end, .day)) 日")
                .font(.caption).foregroundStyle(muted)
        }.monospacedDigit().padding(window.landscape ? 15 : 19).frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(ink)
    }

    private var updated: some View {
        Text("已更新 " + CampusPage.formatter("HH:mm").string(from: balance.asOf))
            .font(.caption).padding(.horizontal, 9).padding(.vertical, 5)
            .foregroundStyle(look.accent).background(.white.opacity(0.8), in: Capsule())
    }

    private func metric(_ title: String, _ amount: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.caption).foregroundStyle(muted)
            Text(amount).font(amount == "暂不可用" ? .subheadline : .title3.bold())
        }.frame(maxWidth: .infinity, alignment: .leading)
    }

    private var explanation: some View {
        Text("支出仅累计付款，退款、充值和补助单独列出。")
            .font(.footnote).foregroundStyle(window.landscape ? muted : look.caption)
            .padding(.horizontal, 14).padding(.bottom, 12)
    }

    private var ledger: some View {
        CampusLedger(rows: rows, asOf: balance.asOf, monthAvailable: balance.hasLedger, select: select)
    }
}

struct CampusLedger: View {
    @Environment(\.launcherLook) private var look
    let rows: [CampusRecord]
    let asOf: Date
    let monthAvailable: Bool?
    let select: (CampusRecord) -> Void

    var body: some View {
        let days = Dictionary(grouping: rows) { $0.transaction?.day ?? Int.min }
        let today = Day.index(asOf)
        return LazyVStack(alignment: .leading, spacing: 12) {
            if rows.isEmpty, let monthAvailable {
                Text("本月流水").font(.headline).foregroundStyle(look.heading)
                Label(monthAvailable ? "本月暂无交易" : "暂未获取流水",
                      systemImage: monthAvailable ? "creditcard" : "icloud.slash")
                    .foregroundStyle(muted).padding(22).frame(maxWidth: .infinity).glass()
            }
            ForEach(days.keys.sorted(by: >), id: \.self) { day in
                let items = days[day] ?? []
                HStack {
                    Text(day == today ? "今天" : day == today - 1 ? "昨天" : day == Int.min ? "日期待核实" : Day.label(day))
                        .font(.headline)
                    Spacer()
                    if day == today || day == today - 1 { Text(Day.label(day)).font(.subheadline) }
                }.foregroundStyle(look.heading).padding(.horizontal, 6)
                VStack(spacing: 0) {
                    ForEach(items) { row in
                        Button { select(row) } label: { transaction(row) }
                        if row.id != items.last?.id { Divider().padding(.horizontal, 14) }
                    }
                }.launcherPanel(18, strong: true, print: false)
            }
        }
    }

    private func transaction(_ row: CampusRecord) -> some View {
        let entry = row.transaction
        let color = entry?.income == true ? Color(rgb: 0x087855) : look.accent
        let icon = entry?.unknown == true ? "questionmark.circle" :
            entry?.income == true ? "arrow.down.left" : entry?.kind.contains("二维码") == true ? "qrcode" : "creditcard"
        let note = entry?.unknown == true ? "收支方向待核实" : entry?.kind ?? ""
        let detail = [note, entry?.time ?? ""].filter { !$0.isEmpty }.joined(separator: " · ")
        return HStack(spacing: 10) {
            Image(systemName: icon).foregroundStyle(color).frame(width: 34, height: 34)
                .background(color.opacity(0.09), in: RoundedRectangle(cornerRadius: 11))
            VStack(alignment: .leading, spacing: 4) {
                Text(row.title).font(.headline)
                Text(detail).font(.footnote).foregroundStyle(muted)
            }.multilineTextAlignment(.leading)
            Spacer(minLength: 1)
            Text(row.value).font(.headline).monospacedDigit().lineLimit(1).minimumScaleFactor(0.65)
                .foregroundStyle(entry?.income == true ? color : ink).layoutPriority(1)
        }.padding(13).foregroundStyle(ink).contentShape(Rectangle())
    }
}

/// The history endpoint only returns entries. Reuse the account statement
/// presentation without treating a missing balance as a failed history read.
struct CampusHistoryLedger: View {
    @State private var kind = ""
    @State private var selected: CampusRecord?
    let rows: [CampusRecord]

    var body: some View {
        let types = Set(rows.compactMap { $0.transaction?.kind }).sorted()
        let filtered = kind.isEmpty ? rows : rows.filter { $0.transaction?.kind == kind }
        VStack(alignment: .leading, spacing: Spacing.related) {
            if types.count > 1 {
                HStack {
                    Menu {
                        Button("全部类型") { kind = "" }
                        ForEach(types, id: \.self) { type in
                            Button(type) { kind = type }
                        }
                    } label: {
                        Label(kind.isEmpty ? "全部类型" : kind, systemImage: "line.3.horizontal.decrease.circle")
                            .frame(minHeight: 44)
                    }
                    Spacer()
                    Text("\(filtered.count) 笔").font(.subheadline).foregroundStyle(muted)
                }.padding(.horizontal, 14).padding(.vertical, 3).glass()
            }
            CampusLedger(rows: filtered, asOf: Date(), monthAvailable: nil) { selected = $0 }
        }
        .alert(item: $selected) { row in
            Alert(title: Text(row.title),
                  message: Text(row.fields.map { "\($0.0)　\($0.1)" }.joined(separator: "\n")),
                  dismissButton: .default(Text("关闭")))
        }
    }
}
