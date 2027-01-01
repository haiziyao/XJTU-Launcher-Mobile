import ImageIO
import SwiftUI

struct AccountLoginView: View {
    @Environment(\.launcherLook) private var look
    @Environment(\.launcherWindow) private var window
    @Environment(\.scenePhase) private var phase
    @EnvironmentObject private var session: SchoolSession
    @AppStorage("season") private var season = -2
    @State private var draft = LoginDraft()
    @State private var initialized = false
    @State private var submitting = false
    @State private var confirmCancel = false
    @FocusState private var focus: Field?
    private enum Field { case name, password }
    var demo: (() -> Void)? = nil
    var close: (() -> Void)? = nil

    private var waiting: Bool { submitting || session.busy || session.challenge != nil }
    private var canSubmit: Bool { !waiting && !session.clearingLogin && !draft.account.isEmpty && !draft.password.isEmpty }
    private var retry: Bool { draft.lastAttempt != nil && session.error != nil }
    private var hint: String {
        switch draft.channel {
        case "direct": return "通过校园网直接访问校内服务。"
        case "webvpn": return "通过学校 WebVPN 访问校内服务，可能需要短信验证。"
        default: return "根据当前网络自动选择通道。"
        }
    }

    private func submit() {
        guard canSubmit else { return }
        focus = nil
        draft.revealed = false
        draft.lastAttempt = draft.channel
        submitting = true
        Task { [reset = session.loginResetID] in
            defer { submitting = false }
            guard session.loginResetID == reset, !draft.password.isEmpty else { return }
            await session.login(name: draft.account, password: draft.password, policy: draft.channel,
                                postgraduate: draft.graduate, remember: draft.remember)
            if session.isLoggedIn { draft.clear() }
        }
    }

    var body: some View {
        GeometryReader { proxy in
            let wide = window.landscape
            let keyboard = wide && focus != nil && window.size.height - proxy.size.height > 85
            let layout = wide ? AnyLayout(HStackLayout(alignment: .top, spacing: keyboard ? 0 : 14))
                              : AnyLayout(VStackLayout(spacing: 12))
            let width = min(930, max(0, proxy.size.width - 24))
            ScrollView {
                VStack(spacing: wide ? 8 : 16) {
                    HStack {
                        if let close {
                            SymbolButton(symbol: "chevron.left", title: "返回") {
                                if waiting { confirmCancel = true }
                                else { draft.clear(); close() }
                            }
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            if wide { Text("校园登录").font(.title2.bold()).foregroundStyle(look.heading) }
                            else { Text("校园登录").profileTitle() }
                            if !wide { Text("西安交通大学 · 统一身份认证").font(.subheadline).foregroundStyle(look.caption) }
                        }
                        Spacer()
                        if let demo, !waiting {
                            Button("离线体验") { draft.clear(); demo() }
                                .font(.subheadline.bold()).padding(.horizontal, 15).frame(minHeight: 44).glass(22)
                        }
                    }.frame(height: keyboard ? 0 : nil).clipped().accessibilityHidden(keyboard)
                    if session.cleanupPending {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("上次登录信息尚未从本机清除，已暂停自动登录。请解锁设备后重试。（D01）")
                                .font(.subheadline).fixedSize(horizontal: false, vertical: true)
                            Button("重试清除") { Task { await session.retryCleanup() } }
                                .frame(minHeight: 44).disabled(session.clearingLogin || waiting)
                        }.padding().glass()
                    }
                    layout {
                        if wide && !keyboard {
                            choices.padding(16).glass().frame(width: width * 0.41).disabled(waiting)
                        }
                        form(wide, keyboard)
                    }
                }.frame(maxWidth: wide ? width : min(width, 510))
                    .padding(.vertical, keyboard ? 0 : wide ? 5 : 20)
                    .frame(maxWidth: .infinity, minHeight: max(0, proxy.size.height - 2), alignment: wide ? .center : .top)
            }.scrollDismissesKeyboard(.interactively)
        }
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .tint(look.accent).foregroundStyle(ink)
        .onAppear {
            guard !initialized else { return }
            initialized = true
            if let owner = session.account {
                draft.name = owner
                draft.graduate = session.postgraduate
                draft.channel = session.policy
                draft.remember = session.remember
            }
        }
        .onChange(of: phase) { if $0 != .active { draft.revealed = false } }
        .onChange(of: session.loginResetID) { _ in draft.clear(); focus = nil }
        .onDisappear { draft.clear() }
        .alert("取消本次登录？", isPresented: $confirmCancel) {
            Button("继续登录", role: .cancel) {}
            Button("退出登录页", role: .destructive) {
                draft.clear()
                session.cancel()
                close?()
            }
        } message: { Text("将停止本次登录，并清除这一页的临时输入。") }
    }

    private func form(_ wide: Bool, _ keyboard: Bool) -> some View {
        let layout = keyboard ? AnyLayout(HStackLayout(spacing: 8)) : AnyLayout(VStackLayout(spacing: 12))
        return layout {
            if keyboard {
                SymbolButton(symbol: "chevron.left", title: "收起键盘") { focus = nil }
            }
            VStack(alignment: .leading, spacing: keyboard ? 0 : 12) {
                field(.name, hidden: keyboard && focus != .name)
                field(.password, hidden: keyboard && focus != .password)
                if !wide { choices }
                if !keyboard {
                    Toggle("在本机记住账号和密码", isOn: $draft.remember).font(.subheadline)
                    if !waiting, let error = session.error, draft.lastAttempt != nil {
                        if draft.lastAttempt != draft.channel {
                            Text("已切换通道。").font(.footnote).foregroundStyle(look.accent)
                            Text("上次登录提示　" + error).font(.footnote).foregroundStyle(look.caption)
                        } else {
                            Text(error).font(.footnote).foregroundStyle(.red)
                        }
                    }
                }
            }.padding(keyboard ? 4 : wide ? 13 : 18).glass().disabled(waiting)
            let nextField = keyboard && focus == .name
            Button {
                if nextField { focus = .password } else { submit() }
            } label: {
                HStack(spacing: 6) {
                    if waiting { ProgressView().tint(.white) }
                    Text(nextField ? "下一步" : waiting ? "正在验证…" : retry ? "重试登录" : keyboard ? "登录" : "登录并同步课表")
                        .bold().lineLimit(1).minimumScaleFactor(0.85)
                }.frame(maxWidth: keyboard ? nil : .infinity, minHeight: 36)
            }.foregroundStyle(.white).buttonStyle(.borderedProminent).buttonBorderShape(.capsule)
                .disabled(nextField ? draft.account.isEmpty : !canSubmit).accessibilityIdentifier("account.submit")
            if waiting {
                Button("取消登录") { confirmCancel = true }.frame(maxWidth: .infinity, minHeight: 42)
            }
        }
    }

    private func field(_ kind: Field, hidden: Bool) -> some View {
        HStack(spacing: 9) {
            Image(systemName: kind == .name ? "person" : "lock").foregroundStyle(look.accent)
            if kind == .name {
                TextField("统一身份认证账号", text: $draft.name)
                    .textContentType(.username).textInputAutocapitalization(.never)
                    .autocorrectionDisabled().submitLabel(.next).accessibilityIdentifier("account.name")
                    .focused($focus, equals: .name).onSubmit { focus = .password }
                if !draft.name.isEmpty {
                    Button { draft.name = ""; focus = .name } label: {
                        Image(systemName: "xmark.circle").foregroundStyle(muted).frame(width: 40, height: 44)
                    }.accessibilityLabel("清除账号并更换")
                }
            } else {
                Group {
                    if draft.revealed { TextField("密码", text: $draft.password) }
                    else { SecureField("密码", text: $draft.password) }
                }.textContentType(.password).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .privacySensitive().accessibilityIdentifier("account.password")
                    .focused($focus, equals: .password).submitLabel(.go).onSubmit(submit)
                Button {
                    let refocus = focus == .password
                    draft.revealed.toggle()
                    if refocus { Task { @MainActor in focus = .password } }
                } label: {
                    Image(systemName: draft.revealed ? "eye.slash" : "eye").frame(width: 40, height: 44)
                }.accessibilityLabel(draft.revealed ? "隐藏密码" : "显示密码")
            }
        }.padding(.horizontal, 12).frame(minHeight: 48).launcherPanel(15, print: false)
            .overlay(RoundedRectangle(cornerRadius: 15).stroke(look.accent.opacity(focus == kind ? 0.7 : 0.22)))
            .frame(height: hidden ? 0 : nil).clipped().accessibilityHidden(hidden)
    }

    private var choices: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("教务身份").font(.subheadline).foregroundStyle(muted)
            Picker("教务身份", selection: $draft.graduate) {
                Text("本科生").tag(false)
                Text("研究生").tag(true)
            }.pickerStyle(.segmented)
            Text("访问通道").font(.subheadline).foregroundStyle(muted)
            Picker("访问通道", selection: $draft.channel) {
                Text("自动").tag("auto")
                Text("直连").tag("direct")
                Text("WebVPN").tag("webvpn")
            }.pickerStyle(.segmented)
            Text(hint).font(.footnote).foregroundStyle(muted).fixedSize(horizontal: false, vertical: true)
        }
    }
}


struct AccountChallengeView: View {
    @Environment(\.launcherLook) private var look
    let challenge: SessionChallenge
    @EnvironmentObject private var session: SchoolSession
    @Environment(\.launcherWindow) private var window
    @State private var confirmCancel = false
    @State private var code = ""
    private var sms: Bool { challenge.kind == "sms" }

    private var phone: String {
        let suffix = (challenge.hint ?? "").trimmingCharacters(in: .whitespacesAndNewlines).suffix(4)
        return suffix.count == 4 && suffix.allSatisfy({ $0.isASCII && $0.isNumber })
            ? "向尾号为 \(suffix) 的手机发送验证码？" : "向绑定的手机发送验证码？"
    }

    private var captcha: UIImage? {
        guard let encoded = challenge.image, encoded.utf8.count <= 4_194_304,
            let data = Data(base64Encoded: encoded),
            let source = CGImageSourceCreateWithData(data as CFData, nil),
            let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
            let w = properties[kCGImagePropertyPixelWidth] as? Int, (1...2048).contains(w),
            let h = properties[kCGImagePropertyPixelHeight] as? Int, (1...1024).contains(h),
            let bitmap = CGImageSourceCreateImageAtIndex(source, 0, nil)
        else { return nil }
        return UIImage(cgImage: bitmap)
    }

    private func answer(_ value: String) {
        guard session.challenge?.id == challenge.id, !value.isEmpty else { return }
        code = ""
        session.answer(value)
    }

    @ViewBuilder private var entry: some View {
        let value = code.trimmingCharacters(in: .whitespacesAndNewlines)
        TextField(sms ? "短信验证码" : "图形验证码", text: $code)
            .textContentType(sms ? .oneTimeCode : nil)
            .keyboardType(sms ? .numberPad : .asciiCapable)
            .textInputAutocapitalization(.never).autocorrectionDisabled()
            .textFieldStyle(.roundedBorder).accessibilityIdentifier("verification.code")
            .onSubmit { answer(value) }
            .onChange(of: code) { raw in
                if sms { code = String(raw.filter { $0.isASCII && $0.isNumber }.prefix(16)) }
            }
        Button {
            answer(value)
        } label: {
            Text("继续验证").fixedSize()
                .foregroundStyle(value.isEmpty ? Color.secondary : Color.white)
                .padding(.horizontal, Spacing.content).frame(minHeight: 44)
                .background(value.isEmpty ? Color.secondary.opacity(0.12) : look.accent, in: Capsule())
                .contentShape(Capsule())
        }.buttonStyle(.plain).disabled(value.isEmpty)
    }

    var body: some View {
        Group {
            if window.landscape && (sms || challenge.kind == "captcha" && captcha != nil) {
                landscapeVerification
            } else {
                ViewThatFits(in: .vertical) {
                    challengeBody.fixedSize(horizontal: false, vertical: true)
                    ScrollView { challengeBody }
                }
            }
        }.tint(look.accent).onChange(of: challenge.id) { _ in code = ""; confirmCancel = false }
            .alert("退出本次验证？", isPresented: $confirmCancel) {
                Button("继续验证", role: .cancel) {}
                Button("退出验证", role: .destructive) {
                    guard session.challenge?.id == challenge.id else { return }
                    code = ""
                    session.cancel()
                }
            } message: {
                Text(session.verifyingLogin ? "退出会取消本次登录，并清除这一页的临时输入。" : "退出将取消本次验证。")
            }
    }

    private var landscapeVerification: some View {
        GeometryReader { proxy in
            let compact = proxy.size.height < 190
            let layout = compact ? AnyLayout(HStackLayout(spacing: 10)) : AnyLayout(VStackLayout(spacing: 14))
            ScrollView {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: compact ? 2 : 10) {
                        if !compact {
                            Label("确认校园身份", systemImage: "person.badge.shield.checkmark").font(.headline)
                            if let identity = session.verificationContext {
                                Text(identity).font(.subheadline).foregroundStyle(muted)
                                Text("退出本次验证将清除登录页上的临时输入。").font(.footnote).foregroundStyle(muted)
                            }
                        }
                        if !sms, let image = captcha {
                            Image(uiImage: image).resizable().scaledToFit().frame(maxHeight: compact ? 40 : 60)
                                .accessibilityLabel("图形验证码")
                        }
                        cancel
                    }.padding(compact ? 2 : 16)
                        .frame(width: compact ? 110 : max(1, proxy.size.width * 0.41))
                        .frame(minHeight: max(0, proxy.size.height - 20), alignment: .center)
                        .launcherPanel(18, print: false)
                    VStack(alignment: .leading, spacing: 12) {
                        if !compact { Text(sms ? "短信验证" : "图形验证").font(.headline) }
                        layout { entry }
                    }.padding(compact ? 6 : 16)
                        .frame(maxWidth: .infinity, minHeight: max(0, proxy.size.height - 20))
                        .launcherPanel(18, print: false)
                }.padding(10)
            }
        }
    }

    private var cancel: some View {
        Button("取消验证") { confirmCancel = true }.frame(minHeight: 40)
    }

    private var challengeBody: some View {
        VStack(spacing: Spacing.related) {
            VStack(spacing: Spacing.page) {
                Text("身份验证").font(.title2.bold())
                switch challenge.kind {
                case "confirmSms":
                    Image(systemName: "message").font(.largeTitle).foregroundStyle(look.accent)
                    Text(phone)
                    Button("发送验证码") { answer("send") }.foregroundStyle(.white).buttonStyle(.borderedProminent)
                case "identity":
                    Text("请选择本次登录的身份")
                    ForEach(challenge.choices.indices, id: \.self) { index in
                        let label = challenge.choices[index]
                        Button(label.isEmpty ? "身份 \(index+1)" : label) { answer(String(index)) }
                            .buttonStyle(.bordered)
                    }
                case "captcha":
                    if let image = captcha {
                        Image(uiImage: image).resizable().scaledToFit().frame(height: 84)
                            .accessibilityLabel("图形验证码")
                        entry
                    } else {
                        Text("无法显示图形验证码，请取消后重试。")
                    }
                case "sms":
                    entry
                default:
                    Text("暂不支持该验证方式，请取消后重试。")
                }
            }
            cancel
        }.padding(Spacing.section)
    }
}
