import SwiftUI

struct AboutView: View {
    @Environment(\.launcherLook) private var look
    @Environment(\.launcherWindow) private var window
    @ObservedObject private var feedback = Feedback.shared
    private enum Info: String, Identifiable {
        case privacy = "隐私说明", license = "开源许可", form = "反馈问题"
        var id: String { rawValue }
    }
    @State private var panel: Info?
    @State private var consent = false
    private let fields = "自动上报仅含技术错误码和应用版本，不含账号、密码、验证码或页面内容。"
    private var version: String {
        let name = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "–"
        let code = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "–"
        return "版本 \(name) (\(code))"
    }
    var body: some View {
        Group {
            if window.landscape {
                SplitPanes(0.48) {
                    ScrollView { details }
                } second: {
                    ScrollView { reporting }
                }
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        details
                        reporting
                    }
                }
            }
        }.sheet(item: $panel) { info in
            NavigationStack {
                if info == .form {
                    FeedbackForm()
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 18) {
                            if info == .privacy {
                                Text("选择记住登录信息后，登录成功的账号和密码将保存在本机钥匙串中。退出账号会清除登录凭据和本机课表缓存。")
                                Text("选课清单、收藏和预排志愿按账号加密保存在本机。退出登录后仍会保留，预排不会提交到学校。")
                                Text("自动上报需要你的同意。" + fields)
                                Text("手动反馈仅发送预览中的内容。反馈发送到 Launcher 官网，按当前策略保留 12 个月。关闭自动上报后不再发送新报告，已发出的报告无法撤回。")
                            } else { LicenseList() }
                        }.padding().frame(maxWidth: .infinity, alignment: .leading)
                    }.navigationTitle(info.rawValue).navigationBarTitleDisplayMode(.inline)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) { Button("完成") { panel = nil } }
                        }
                }
            }.tint(look.accent)
        }.alert("允许自动上报技术问题？", isPresented: $consent) {
            Button("不允许", role: .cancel) { feedback.decide(false) }
            Button("允许") { feedback.decide(true) }
        } message: { Text(fields + "反馈发送到 Launcher 官网，保留 12 个月，可随时关闭。") }
    }

    private var details: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 14) {
                Image(systemName: "graduationcap.fill").font(.title).foregroundStyle(.white)
                    .frame(width: 52, height: 52).background(look.accent.gradient, in: RoundedRectangle(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 4) {
                    Text("XJTU Launcher").font(.headline)
                    Text(version).font(.subheadline)
                    Text(UIDevice.current.systemName + " " + UIDevice.current.systemVersion)
                        .font(.footnote).foregroundStyle(muted)
                }
                Spacer(minLength: 0)
            }.padding(16).glass()
            VStack(spacing: 0) {
                entry(.privacy, "hand.raised", "账号、课表和反馈数据")
                Divider().padding(.leading, 46)
                entry(.license, "chevron.left.forwardslash.chevron.right", "组件版本和版权声明")
            }.glass()
        }
    }

    private var reporting: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("问题反馈").font(.headline).foregroundStyle(look.heading)
            VStack(alignment: .leading, spacing: 0) {
                entry(.form, "bubble.left.and.exclamationmark.bubble.right", "发送前核对反馈内容")
                Divider().padding(.horizontal, 16)
                Toggle("自动上报技术问题", isOn: Binding(get: { feedback.allowed == true }, set: { value in
                    if value { consent = true } else { feedback.decide(false) }
                })).padding(.horizontal, 16).padding(.vertical, 12).tint(look.accent)
                Text(fields).font(.footnote).foregroundStyle(muted).padding(.horizontal, 16).padding(.bottom, 16)
            }.glass()
        }
    }

    private func entry(_ item: Info, _ icon: String, _ note: String) -> some View {
        Button { panel = item } label: {
            HStack(spacing: 12) {
                Image(systemName: icon).frame(width: 24).foregroundStyle(look.accent)
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.rawValue).font(.headline)
                    Text(note).font(.footnote).foregroundStyle(muted)
                }.multilineTextAlignment(.leading)
                Spacer()
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(muted)
            }.padding(15).contentShape(Rectangle()).foregroundStyle(ink)
        }.accessibilityIdentifier("about." + item.rawValue)
    }
}

private struct LicenseList: View {
    private struct Notice: Identifiable {
        let id: String
        let text: String
    }
    @State private var notices: [Notice]?
    @State private var expanded: String?
    var body: some View {
        Group {
            if let notices {
                if notices.isEmpty { Text("未能加载随应用提供的许可文件。") }
                ForEach(notices) { item in
                    DisclosureGroup(item.id, isExpanded: Binding(
                        get: { expanded == item.id }, set: { expanded = $0 ? item.id : nil })
                    ) {
                        Text(verbatim: item.text).font(.footnote).textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 10)
                    }
                }
            } else { ProgressView("正在读取许可") }
        }.task {
            notices = await Task.detached(priority: .userInitiated) {
                let paths = [("组件清单", "OpenSource.txt"), ("OpenLife", "NOTICE.txt"),
                    ("地图 · Three.js", "seat-plugin/vendor/three/LICENSE"),
                    ("地图 · Lucide", "seat-plugin/vendor/lucide/LICENSE")]
                return paths.compactMap { (label, file) -> Notice? in
                    guard let url = Bundle.main.resourceURL?.appendingPathComponent(file),
                        let text = try? String(contentsOf: url, encoding: .utf8) else { return nil }
                    return Notice(id: label, text: text)
                }
            }.value
        }
    }
}

struct FeedbackForm: View {
    @Environment(\.dismiss) private var dismiss
    @State private var issue = ""
    @State private var contact = ""
    @State private var preview: ManualFeedback?
    @State private var sending = false
    @State private var outcome: Bool?
    var send: (ManualFeedback) async -> Bool = { await $0.submit() }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if let preview {
                    if outcome == true {
                        Label("反馈已发送，谢谢你的帮助。", systemImage: "checkmark.circle.fill")
                    } else {
                        Text(verbatim: preview.issue).textSelection(.enabled)
                        LabeledContent("应用版本", value: preview.version)
                        LabeledContent("联系方式", value: preview.contact.isEmpty ? "未填写" : preview.contact)
                        Text("确认后将以上内容发送至 Launcher 官网，保留 12 个月。手动反馈不会更改自动上报设置。")
                            .font(.footnote).foregroundStyle(muted)
                        if outcome == false { Text("未能确认发送结果。请稍后再试，避免重复发送。").foregroundStyle(.red) }
                        Button {
                            guard !sending, outcome == nil else { return }
                            sending = true
                            Task {
                                outcome = await send(preview)
                                sending = false
                            }
                        } label: {
                            Text(sending ? "正在发送…" : "确认发送").frame(maxWidth: .infinity, minHeight: 36)
                        }.foregroundStyle(sending || outcome != nil ? Color.secondary : .white)
                            .buttonStyle(.borderedProminent).disabled(sending || outcome != nil)
                        Button("返回修改") { self.preview = nil; outcome = nil }.disabled(sending)
                    }
                } else {
                    let draft = ManualFeedback(issue: issue, contact: contact)
                    let issueCount = draft.issue.unicodeScalars.count
                    TextField("遇到的问题", text: $issue, axis: .vertical)
                        .lineLimit(3...8).textFieldStyle(.roundedBorder).accessibilityIdentifier("feedback.issue")
                    if issueCount > 1800 {
                        Text("超出 \(issueCount - 1800) 个字，请精简后再预览").font(.footnote).foregroundStyle(.red)
                    } else {
                        Text("请填写 10 至 1800 个字").font(.footnote).foregroundStyle(muted)
                    }
                    TextField("联系方式（选填）", text: $contact).textFieldStyle(.roundedBorder)
                        .autocorrectionDisabled().textInputAutocapitalization(.never)
                    if draft.contact.unicodeScalars.count > 100 { Text("联系方式最多 100 个字").font(.footnote).foregroundStyle(.red) }
                    Text("请勿填写账号、密码、验证码或其他敏感信息。").font(.footnote).foregroundStyle(muted)
                    Button { preview = draft } label: {
                        Text("预览反馈").frame(maxWidth: .infinity, minHeight: 36)
                    }.foregroundStyle(draft.valid ? Color.white : .secondary)
                        .buttonStyle(.borderedProminent).disabled(!draft.valid)
                }
            }.padding().frame(maxWidth: .infinity, alignment: .leading)
        }.navigationTitle(preview == nil ? "反馈问题" : "反馈预览").navigationBarTitleDisplayMode(.inline)
            .scrollDismissesKeyboard(.interactively).interactiveDismissDisabled(sending)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() }.disabled(sending) }
            }
    }
}
