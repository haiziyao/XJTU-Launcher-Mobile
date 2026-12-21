import ImageIO
import SwiftUI

struct AccountLoginView: View {
    @EnvironmentObject private var session: SchoolSession
    @AppStorage("season") private var season = 0
    @State private var name = ""
    @State private var password = ""
    @State private var graduate = false
    @State private var channel = "auto"
    @State private var remember = true
    @FocusState private var focus: Field?
    private enum Field { case name, password }
    var demo: (() -> Void)? = nil

    private var account: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var waiting: Bool { session.busy || session.challenge != nil }
    private var canSubmit: Bool { !waiting && !account.isEmpty && !password.isEmpty }

    private func submit() {
        guard canSubmit else { return }
        focus = nil
        let value = password
        password = ""
        Task { [account, channel, graduate, remember] in
            await session.login(
                name: account, password: value, policy: channel,
                postgraduate: graduate, remember: remember)
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("校园登录").font(.largeTitle.bold())
                    Text("西安交通大学 · 统一身份认证").font(.subheadline).foregroundStyle(muted)
                }.padding(.horizontal, 5)
                VStack(alignment: .leading, spacing: 16) {
                    HStack {
                        Image(systemName: "person").foregroundStyle(rose)
                        TextField("统一身份认证账号", text: $name)
                            .textContentType(.username).textInputAutocapitalization(.never)
                            .autocorrectionDisabled().submitLabel(.next)
                            .focused($focus, equals: .name).onSubmit { focus = .password }
                    }.padding(14).glass(16)
                    HStack {
                        Image(systemName: "lock").foregroundStyle(rose)
                        SecureField("密码", text: $password).textContentType(.password)
                            .focused($focus, equals: .password).submitLabel(.go).onSubmit(submit)
                    }.padding(14).glass(16)
                    Text("教务身份").font(.subheadline).foregroundStyle(muted)
                    Picker("教务身份", selection: $graduate) {
                        Text("本科生").tag(false)
                        Text("研究生").tag(true)
                    }.pickerStyle(.segmented)
                    Text("访问通道").font(.subheadline).foregroundStyle(muted)
                    Picker("访问通道", selection: $channel) {
                        Text("自动").tag("auto")
                        Text("直连").tag("direct")
                        Text("WebVPN").tag("webvpn")
                    }.pickerStyle(.segmented)
                    Toggle("在本机记住账号和密码", isOn: $remember).font(.subheadline)
                    if !waiting, let error = session.error {
                        Text(error).font(.footnote).foregroundStyle(.red)
                    }
                }.padding(18).glass().disabled(waiting)
                Button(action: submit) {
                    HStack {
                        if waiting { ProgressView().tint(.white) }
                        Text(waiting ? "正在验证…" : "登录并同步课表").bold()
                    }.frame(maxWidth: .infinity, minHeight: 40)
                }.buttonStyle(.borderedProminent).disabled(!canSubmit)
                if waiting {
                    Button("取消登录") { session.cancel() }.frame(maxWidth: .infinity)
                } else if let demo {
                    Button("离线体验") {
                        password = ""
                        name = ""
                        demo()
                    }.frame(maxWidth: .infinity).padding(.vertical,12).glass(20)
                }
            }.padding(.horizontal, 16).padding(.vertical, 20).frame(maxWidth: 520)
        }
        .scrollDismissesKeyboard(.interactively)
        .background { ProfileBackdrop(season: season, week: false).ignoresSafeArea() }
        .tint(rose).foregroundStyle(ink)
        .onAppear {
            if let owner = session.account {
                name = owner
                graduate = session.postgraduate
                channel = session.policy
                remember = session.remember
            }
        }
        .onDisappear { password = "" }
    }
}

struct AccountChallengeView: View {
    let challenge: SessionChallenge
    @EnvironmentObject private var session: SchoolSession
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
            .textFieldStyle(.roundedBorder).onSubmit { answer(value) }
            .onChange(of: code) { raw in
                if sms { code = String(raw.filter { $0.isASCII && $0.isNumber }.prefix(16)) }
            }
        Button("继续验证") { answer(value) }.buttonStyle(.borderedProminent).disabled(value.isEmpty)
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                Text("身份验证").font(.title2.bold())
                switch challenge.kind {
                case "confirmSms":
                    Image(systemName: "message").font(.largeTitle).foregroundStyle(rose)
                    Text(phone)
                    Button("发送验证码") { answer("send") }.buttonStyle(.borderedProminent)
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
                Button("取消验证", role: .cancel) {
                    if session.challenge?.id == challenge.id { session.cancel() }
                }
            }.padding(24)
        }
        .tint(rose).onChange(of: challenge.id) { _ in code = "" }

    }
}
