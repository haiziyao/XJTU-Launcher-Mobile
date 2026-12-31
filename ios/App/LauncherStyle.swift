import SwiftUI

extension Color {
    init(rgb: Int) {
        self.init(
            red: Double(rgb >> 16 & 255) / 255, green: Double(rgb >> 8 & 255) / 255, blue: Double(rgb & 255) / 255)
    }
}

struct LauncherLook: Equatable {
    static let choices = [
        ("经典蓝", 0x1f6fe5), ("青碧", 0x0f8f86), ("松绿", 0x2c8653),
        ("紫罗兰", 0x7a5af8), ("琥珀", 0xc2740b), ("玫红", 0xc93a6b),
    ]
    let season: Int
    let photo: Bool
    let glass: Bool
    let opacity: Double
    let accent: Color
    let shortcut: Color
    let sky: Color
    let petal: Color
    var lightText = false
    var heading: Color { lightText ? .white : ink }
    var caption: Color { lightText ? .white.opacity(0.95) : muted }

    init(season: Int = -1, photo: Bool = false, glass: Bool = false, opacity: Double = 0.8, rgb: Int = -1) {
        self.season = photo || !(0...3).contains(season) ? -1 : season
        self.photo = photo
        self.glass = glass
        self.opacity = min(1, max(0.35, opacity))
        let index = self.season + 1
        sky = Color(rgb: [0xeff3f8, 0xffe1e9, 0xd6f4e6, 0xffe5cd, 0xdbeefe][index])
        let custom = (0...0xffffff).contains(rgb)
        let tone = custom ? Self.readable(rgb) : [0x1466da, 0xad3e64, 0x09735d, 0xb64425, 0x206899][index]
        accent = Color(rgb: tone)
        petal = custom ? accent.opacity(0.38) : Color(rgb: [0xbedaff, 0xff95b6, 0x6fd4b4, 0xffa269, 0x8fc8fb][index])
        func blend(_ base: Double, _ shift: Int) -> Double {
            base * 0.57 + Double((tone >> shift) & 255) / 255 * 0.43
        }
        shortcut = Color(red: blend(0.09, 16), green: blend(0.13, 8), blue: blend(0.20, 0))
    }

    static func readable(_ rgb: Int) -> Int {
        func linear(_ byte: Int) -> Double {
            let x = Double(byte) / 255
            return x <= 0.04045 ? x / 12.92 : pow((x + 0.055) / 1.055, 2.4)
        }
        var r = rgb >> 16 & 255
        var g = rgb >> 8 & 255
        var b = rgb & 255
        while linear(r) * 0.2126 + linear(g) * 0.7152 + linear(b) * 0.0722 > 0.183 {
            r = r * 94 / 100
            g = g * 94 / 100
            b = b * 94 / 100
        }
        return (r << 16) | (g << 8) | b
    }
}

private struct LookKey: EnvironmentKey { static let defaultValue = LauncherLook() }
extension EnvironmentValues {
    var launcherLook: LauncherLook {
        get { self[LookKey.self] }
        set { self[LookKey.self] = newValue }
    }
}

struct LauncherTheme: ViewModifier {
    @AppStorage("season") private var season = -2
    @AppStorage("profile.accent") private var rgb = -1
    @AppStorage("profile.wall.custom") private var photo = false
    @AppStorage("profile.glass") private var glass = false
    @AppStorage("profile.opacity") private var opacity = 0.8
    @AppStorage("profile.wall.ink") private var text = 0
    @AppStorage("profile.wall.cover") private var shade = 0.4
    @AppStorage("profile.wall.brightness") private var brightness = 0.7
    @Environment(\.scenePhase) private var phase
    @State private var date = Date()

    private var look: LauncherLook {
        var result = LauncherLook(
            season: ProfileSeason.resolved(season, date: date), photo: photo, glass: glass,
            opacity: opacity, rgb: rgb)
        result.lightText = photo && (text == 2 || (text == 0 && brightness * (1 - shade) < 0.58))
        return result
    }
    func body(content: Content) -> some View {
        let palette = look
        content.tint(palette.accent).environment(\.launcherLook, palette)
            .onChange(of: phase) { if $0 == .active { date = Date() } }
            .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in date = Date() }
    }
}

struct ProfileGlass: ViewModifier {
    @Environment(\.launcherLook) private var look
    let radius: CGFloat
    var strong = false
    var pill = false
    var print = true

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        let etched = print && look.season >= 0
        let frost = look.photo ? look.opacity : (look.glass ? 0.66 : 1)
        let end = strong || pill ? 0.76 : 0.31
        let glow = look.season < 0 ? look.accent.opacity(0.14) : look.petal
        let colors: [Color] =
            look.glass ? [.white.opacity(0.65), .clear, .white.opacity(0.35), .clear] : [.clear, .clear]
        return content.background {
            ZStack {
                Color.white
                LinearGradient(
                    stops: [
                        .init(color: .clear, location: 0),
                        .init(color: .clear, location: strong || pill ? 0.1 : 0.65),
                        .init(color: glow.opacity(end), location: 1),
                    ], startPoint: .topLeading, endPoint: .bottomTrailing)
                LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
                if etched {
                    GeometryReader { proxy in
                        let size = min(proxy.size.height * 1.2, pill ? 34.0 : 80.0)
                        if let stamp = UIImage(named: "etched_\(look.season).png") {
                            Image(uiImage: stamp).resizable().frame(width: size, height: size)
                                .position(
                                    x: proxy.size.width - size * 0.2,
                                    y: strong ? size * 0.26 : proxy.size.height - size * 0.18)
                            if strong {
                                Image(uiImage: stamp).resizable().frame(width: 38, height: 38)
                                    .position(x: proxy.size.width - 62, y: proxy.size.height - 8)
                            }
                        }
                    }
                }
            }.opacity(frost)
        }.clipShape(shape)
            .overlay(
                shape.strokeBorder(.white.opacity(look.glass ? 0.86 : 0.66), lineWidth: 1).allowsHitTesting(false))
    }
}

extension View {
    func launcherPanel(_ radius: CGFloat = 22, strong: Bool = false, pill: Bool = false, print: Bool = true)
        -> some View
    {
        modifier(ProfileGlass(radius: radius, strong: strong, pill: pill, print: print))
    }
}

// A single, non-published origin per surface. Gesture movement never invalidates
// the grid. Keyboard and accessibility activation fall back to the button centre.
@MainActor private final class PressOrigin {
    var point: CGPoint?
}

private struct OriginKey: EnvironmentKey {
    static let defaultValue: PressOrigin? = nil
}

extension EnvironmentValues {
    fileprivate var pressOrigin: PressOrigin? {
        get { self[OriginKey.self] }
        set { self[OriginKey.self] = newValue }
    }
}

struct LauncherTouches: ViewModifier {
    var enabled = true
    @State private var origin = PressOrigin()
    @GestureState private var touching = false

    func body(content: Content) -> some View {
        content.environment(\.pressOrigin, origin)
            .simultaneousGesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .global)
                    .updating($touching) { value, active, _ in
                        origin.point = value.startLocation
                        active = true
                    }, including: enabled ? .all : .subviews
            )
            .onChange(of: touching) { if !$0 { origin.point = nil } }
    }
}

// A press affects drawing only. Scrolling, drag/drop and VoiceOver keep their native hit areas.
struct LauncherPress: ButtonStyle {
    var scale: CGFloat = 0.98
    var radius: CGFloat = 14
    @Environment(\.launcherLook) private var look
    @Environment(\.accessibilityReduceMotion) private var reduce
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .overlay {
                PressWave(pressed: configuration.isPressed, color: look.accent, reduce: reduce)
                    .clipShape(RoundedRectangle(cornerRadius: radius)).allowsHitTesting(false)
            }
            .scaleEffect(configuration.isPressed && !reduce ? scale : 1)
            .animation(
                configuration.isPressed
                    ? .easeOut(duration: 0.09) : .interpolatingSpring(stiffness: 550, damping: 36.6),
                value: configuration.isPressed
            )
            .opacity(enabled ? 1 : 0.55)
    }
}

private struct PressWave: View {
    let pressed: Bool
    let color: Color
    let reduce: Bool
    @Environment(\.pressOrigin) private var origin
    @State private var center = UnitPoint.center
    @State private var expanded = false
    var body: some View {
        GeometryReader { proxy in
            let w = proxy.size.width
            let h = proxy.size.height
            let reach = hypot(w * max(center.x, 1 - center.x), h * max(center.y, 1 - center.y))
            RadialGradient(
                colors: [color.opacity(0.22), color.opacity(0.10), .clear],
                center: center, startRadius: 0, endRadius: max(1, reach * 1.24)
            )
            .scaleEffect(expanded || reduce ? 1 : 0.1, anchor: center)
            .opacity(pressed ? 1 : 0)
            .animation(.easeOut(duration: pressed ? 0.02 : 0.19), value: pressed)
            .onChange(of: pressed) { down in
                guard down else { return }
                let bounds = proxy.frame(in: .global)
                if let point = origin?.point, bounds.contains(point), bounds.width > 0, bounds.height > 0 {
                    center = UnitPoint(
                        x: (point.x - bounds.minX) / bounds.width,
                        y: (point.y - bounds.minY) / bounds.height)
                } else {
                    center = .center
                }
                expanded = false
                withAnimation(reduce ? nil : .easeOut(duration: 0.30)) { expanded = true }
            }
        }
    }
}

struct ThemeColorPicker: View {
    @AppStorage("profile.accent") private var choice = -1
    @State private var editing = false
    @State private var draft = 0
    private var name: String { LauncherLook.choices.first { $0.1 == choice }?.0 ?? (choice < 0 ? "跟随主题" : "自定义") }

    var body: some View {
        VStack(spacing: 12) {
            LabeledContent("主题色", value: name)
            HStack(spacing: 3) {
                ForEach(LauncherLook.choices, id: \.1) { label, rgb in
                    Button {
                        choice = rgb
                    } label: {
                        Circle().fill(Color(rgb: rgb)).frame(width: 29, height: 29)
                            .overlay {
                                if choice == rgb { Image(systemName: "checkmark").bold().foregroundStyle(.white) }
                            }
                            .frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
                    }.accessibilityLabel(label).accessibilityAddTraits(choice == rgb ? .isSelected : [])
                }
                Button {
                    draft = choice < 0 ? 0x1466da : choice
                    editing = true
                } label: {
                    Image(systemName: name == "自定义" ? "checkmark" : "plus")
                        .frame(width: 29, height: 29)
                        .foregroundStyle(name == "自定义" ? Color.white : ink)
                        .background(
                            name == "自定义" ? Color(rgb: LauncherLook.readable(choice)) : Color.gray.opacity(0.15),
                            in: Circle()
                        )
                        .frame(maxWidth: .infinity, minHeight: 44)
                }.accessibilityLabel("自定义主题色")
            }
            Button("跟随主题") { choice = -1 }.disabled(choice < 0)
        }.sheet(isPresented: $editing) {
            NavigationStack {
                VStack(spacing: 20) {
                    HStack {
                        Circle().fill(Color(rgb: draft)).frame(width: 38, height: 38)
                        Text(String(format: "#%06X", draft)).monospaced()
                    }
                    ForEach([16, 8, 0], id: \.self) { shift in
                        let label = shift == 16 ? "红" : shift == 8 ? "绿" : "蓝"
                        HStack {
                            Text(label)
                            Slider(
                                value: Binding(
                                    get: { Double(draft >> shift & 255) },
                                    set: { draft = (draft & ~(255 << shift)) | (Int($0) << shift) }), in: 0...255,
                                step: 1
                            )
                            .accessibilityLabel(label)
                            Text(String(draft >> shift & 255)).monospacedDigit().frame(width: 36)
                        }
                    }
                    if LauncherLook.readable(draft) != draft {
                        Text("为保证文字清晰，界面会使用稍深的颜色。").font(.footnote).foregroundStyle(muted)
                    }
                }.padding(24).navigationTitle("自定义主题色").navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) { Button("取消") { editing = false } }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("确定") {
                                choice = draft
                                editing = false
                            }
                        }
                    }
            }.presentationDetents([.medium, .large])
        }
    }
}

enum Spacing {
    static let caption: CGFloat = 4
    static let related: CGFloat = 8
    static let content: CGFloat = 12
    static let page: CGFloat = 16
    static let action: CGFloat = 20
    static let section: CGFloat = 24
    static let region: CGFloat = 32
}

struct LauncherWindow: Equatable {
    var size: CGSize = .zero
    var landscape: Bool { size.width >= 500 && size.width > size.height }
    var tablet: Bool { landscape && size.width >= 960 && size.height >= 540 }
}

private enum LauncherWindowKey: EnvironmentKey {
    static let defaultValue = LauncherWindow()
}

extension EnvironmentValues {
    var launcherWindow: LauncherWindow {
        get { self[LauncherWindowKey.self] }
        set { self[LauncherWindowKey.self] = newValue }
    }
}

// Measure the window behind the keyboard so a portrait input field cannot trigger rotation.
struct WindowReader: ViewModifier {
    @State private var window = LauncherWindow()
    func body(content: Content) -> some View {
        content.environment(\.launcherWindow, window)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background {
                GeometryReader { proxy in
                    Color.clear.onAppear { window.size = proxy.size }
                        .onChange(of: proxy.size) { window.size = $0 }
                }.ignoresSafeArea(.keyboard)
            }
    }
}

struct SecondaryRoute: PreferenceKey {
    static let defaultValue = false
    static func reduce(value: inout Bool, nextValue: () -> Bool) { value = value || nextValue() }
}

struct SplitPanes<First: View, Second: View>: View {
    let fraction: CGFloat
    let first: First
    let second: Second
    init(_ fraction: CGFloat = 0.46, @ViewBuilder first: () -> First, @ViewBuilder second: () -> Second) {
        self.fraction = fraction
        self.first = first()
        self.second = second()
    }
    var body: some View {
        GeometryReader { g in
            HStack(alignment: .top, spacing: 12) {
                first.frame(width: max(0, g.size.width - 12) * fraction, height: g.size.height, alignment: .top)
                second.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            }
        }
    }
}

// Both home and service lists reclassify cached entries at starts, ends and the 48-hour boundary.
struct AgendaClock<Content: View>: View {
    @Environment(\.scenePhase) private var phase
    @State private var now = CampusDay.milliseconds()
    let transitions: [Int64]
    @ViewBuilder let content: (Int64) -> Content
    var body: some View {
        content(now).task(id: transitions + [phase == .active ? 1 : 0]) {
            guard phase == .active else { return }
            while !Task.isCancelled {
                let time = CampusDay.milliseconds()
                now = time
                do { try await Task.sleep(for: CampusDay.delay(from: time, boundaries: transitions)) }
                catch { return }
            }
        }
    }
}
