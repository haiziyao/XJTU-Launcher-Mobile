import CoreText
import ImageIO
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

private enum ImportedFace {
    static func path(_ title: Bool) -> URL {
        URL.applicationSupportDirectory.appendingPathComponent(
            title ? "appearance/title.font" : "appearance/body.font")
    }
    static let limit = 32 * 1024 * 1024

    static func read(_ data: Data) throws -> CGFont {
        guard data.count <= limit,
            [Data([0, 1, 0, 0]), Data("OTTO".utf8), Data("true".utf8)].contains(Data(data.prefix(4))),
            let provider = CGDataProvider(data: data as CFData),
            let face = CGFont(provider), face.postScriptName != nil
        else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return face
    }

    static func save(from source: URL, title: Bool) async throws {
        let url = path(title)
        let accessed = source.startAccessingSecurityScopedResource()
        defer { if accessed { source.stopAccessingSecurityScopedResource() } }
        let handle = try FileHandle(forReadingFrom: source)
        defer { try? handle.close() }
        guard let data = try handle.read(upToCount: limit + 1) else { throw CocoaError(.fileReadCorruptFile) }
        _ = try read(data)
        var dir = url.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var options = URLResourceValues()
        options.isExcludedFromBackup = true
        try dir.setResourceValues(options)
        try data.write(to: url, options: [.atomic, .completeFileProtection])
    }
}

enum ProfileSeason {
    static func resolved(_ season: Int, date: Date = Date()) -> Int {
        guard season == -2 else { return (0...3).contains(season) ? season : -1 }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Shanghai")!
        let starts: [Int]
        switch calendar.component(.year, from: date) {
        case 2025, 2029: starts = [203, 505, 807, 1107]
        case 2026, 2028, 2030, 2032: starts = [204, 505, 807, 1107]
        case 2027, 2031: starts = [204, 506, 808, 1107]
        default: return -1
        }
        let day = calendar.component(.month, from: date) * 100 + calendar.component(.day, from: date)
        return (starts.filter { $0 <= day }.count + 3) % 4
    }
}

private struct ProfileType: ViewModifier {
    let title: Bool
    let heading: Bool
    @AppStorage private var revision: Int
    @AppStorage private var points: Double
    @AppStorage private var weight: Double
    @AppStorage private var style: Int
    @Environment(\.launcherLook) private var look
    @State private var imported: CGFont?
    @ScaledMetric private var factor: CGFloat = 1
    init(title: Bool, heading: Bool = false) {
        self.title = title
        self.heading = heading
        let base = title ? "profile.heading" : "profile.body"
        _revision = AppStorage(wrappedValue: 0, title ? "profile.heading.revision" : "profile.fontRevision")
        _points = AppStorage(wrappedValue: title ? 27 : 15, base + ".size")
        _weight = AppStorage(wrappedValue: title ? 700 : 400, base + ".weight")
        _style = AppStorage(wrappedValue: 0, base + ".style")
    }
    func body(content: Content) -> some View {
        let size = factor * points
        let weights: [Font.Weight] = [
            .light, .light, .regular, .regular, .medium, .medium, .semibold, .semibold, .bold, .bold, .heavy,
        ]
        let tone = weights[min(10, max(0, Int((weight - 300) / 50)))]
        let font: Font = {
            if style == 3, let imported {
                return Font(CTFontCreateWithGraphicsFont(imported, size, nil, nil)).weight(tone)
            }
            if style == 2 {
                let family =
                    UIFont(name: "STKaitiSC-Regular", size: size) == nil
                    ? "ChalkboardSE-Regular" : "STKaitiSC-Regular"
                return Font.custom(family, fixedSize: size).weight(tone)
            }
            return .system(size: size, weight: tone, design: style == 1 ? .serif : .default)
        }()
        return content.font(font).foregroundColor(heading ? look.heading : nil)
            .shadow(color: heading && look.lightText ? .black.opacity(0.6) : .clear, radius: 2)
            .task(id: revision) {
                guard revision > 0 else { return }
                imported = try? ImportedFace.read(Data(contentsOf: ImportedFace.path(title)))
            }
    }
}

extension View {
    func profileTypography() -> some View { modifier(ProfileType(title: false)) }
    func profileBody() -> some View { modifier(ProfileType(title: false)) }
    func profileTitle() -> some View { modifier(ProfileType(title: true, heading: true)) }
}

struct ProfileFonts: View {
    @State private var title = true
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 8) {
                Text("日程预览 · 周三").font(.footnote).foregroundStyle(muted)
                Text("今天的课程").modifier(ProfileType(title: true))
                Text("数据结构　10:10 – 11:50\n东三 302 · 第 3–4 节").profileBody()
            }.frame(maxWidth: .infinity, alignment: .leading).padding(16).glass()
            Picker("字体分区", selection: $title) {
                Text("标题").tag(true)
                Text("正文").tag(false)
            }.pickerStyle(.segmented)
            ProfileFontOptions(title: title).id(title)
        }
    }
}

private struct ProfileFontOptions: View {
    @Environment(\.launcherLook) private var look
    let title: Bool
    @AppStorage private var revision: Int
    @AppStorage private var size: Double
    @AppStorage private var weight: Double
    @AppStorage private var style: Int
    @State private var picking = false
    @State private var loading = false
    @State private var failed = false
    init(title: Bool) {
        self.title = title
        let base = title ? "profile.heading" : "profile.body"
        _revision = AppStorage(wrappedValue: 0, title ? "profile.heading.revision" : "profile.fontRevision")
        _size = AppStorage(wrappedValue: title ? 27 : 15, base + ".size")
        _weight = AppStorage(wrappedValue: title ? 700 : 400, base + ".weight")
        _style = AppStorage(wrappedValue: 0, base + ".style")
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("字体")
            Picker("字体", selection: $style) {
                Text("系统").tag(0)
                Text("衬线").tag(1)
                Text("手写").tag(2)
                if revision > 0 { Text("本地").tag(3) }
            }.pickerStyle(.segmented)
            Button("导入本地字体") { picking = true }.foregroundStyle(look.accent).disabled(loading)
                .fileImporter(isPresented: $picking, allowedContentTypes: [.font]) { result in
                    guard case .success(let source) = result else { return }
                    Task {
                        loading = true
                        failed = false
                        defer { loading = false }
                        do {
                            try await ImportedFace.save(from: source, title: title)
                            revision += 1
                            style = 3
                        } catch { failed = true }
                    }
                }
            Text(failed ? "导入失败，请检查字体格式或文件大小。" : "支持 TTF、OTF，最大 32 MB。中文效果取决于设备和字体文件。")
                .font(.footnote).foregroundStyle(failed ? .red : muted)
            LabeledContent("字号", value: "\(Int(size)) pt")
            Slider(value: $size, in: title ? 22...32 : 13...20, step: 1)
            LabeledContent("字重", value: String(Int(weight)))
            Slider(value: $weight, in: 300...800, step: 50)
            Button("恢复系统字体") {
                for base in ["profile.heading", "profile.body"] {
                    for key in [".style", ".size", ".weight"] {
                        UserDefaults.standard.removeObject(forKey: base + key)
                    }
                }
            }.foregroundStyle(look.accent)
        }.padding(16).glass()
    }
}

private enum LocalPhoto {
    static func file(_ key: String) -> URL {
        URL.applicationSupportDirectory.appendingPathComponent("appearance", isDirectory: true)
            .appendingPathComponent(key + ".jpg")
    }
    static func thumbnail(_ data: Data, limit: Int) async throws -> CGImage {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
            let image = CGImageSourceCreateThumbnailAtIndex(
                source, 0,
                [
                    kCGImageSourceCreateThumbnailFromImageAlways: true,
                    kCGImageSourceThumbnailMaxPixelSize: limit,
                    kCGImageSourceCreateThumbnailWithTransform: true,
                ] as CFDictionary)
        else { throw CocoaError(.fileReadCorruptFile) }
        return image
    }

    static func save(_ image: CGImage, key: String) async throws {
        guard let jpeg = UIImage(cgImage: image).jpegData(compressionQuality: 0.92)
        else {
            throw CocoaError(.fileReadCorruptFile)
        }
        let url = file(key)
        var dir = url.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var attributes = URLResourceValues()
        attributes.isExcludedFromBackup = true
        try dir.setResourceValues(attributes)
        try Task.checkCancellation()
        try jpeg.write(to: url, options: [.atomic, .completeFileProtection])
        if key == "wall",
            let context = CGContext(
                data: nil, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 1,
                space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue),
            let pixel = context.data
        {
            context.interpolationQuality = .high
            context.draw(image, in: CGRect(x: 0, y: 0, width: 1, height: 1))
            UserDefaults.standard.set(Double(pixel.load(as: UInt8.self)) / 255, forKey: "profile.wall.brightness")
        }
    }
}

private struct PickPhoto: View {
    @Environment(\.launcherLook) private var look
    let key: String
    let title: String
    let limit: Int
    @Binding var revision: Int
    @AppStorage("profile.wall.custom") private var custom = false
    @State private var selection: PhotosPickerItem?
    @State private var draft: CropDraft?
    @State private var failure = false
    @State private var loading = false
    var body: some View {
        VStack(spacing: 12) {
            PhotosPicker(selection: $selection, matching: .images) {
                Label("从相册选择", systemImage: "photo").frame(maxWidth: .infinity)
            }.foregroundStyle(.white).buttonStyle(.borderedProminent)
            if loading { ProgressView() }
            Button(title) {
                let url = LocalPhoto.file(key)
                do {
                    if FileManager.default.fileExists(atPath: url.path) {
                        try FileManager.default.removeItem(at: url)
                    }
                    failure = false
                    if key == "wall" { custom = false }
                    revision += 1
                } catch { failure = true }
            }.foregroundStyle(look.accent)
            if failure { Text("无法处理照片，请重试。").font(.footnote).foregroundStyle(.red) }
        }.disabled(loading).task(id: selection) {
            guard let selection else { return }
            loading = true
            failure = false
            defer {
                loading = false
                self.selection = nil
            }
            do {
                guard let data = try await selection.loadTransferable(type: Data.self) else {
                    throw CocoaError(.fileReadCorruptFile)
                }
                let thumbnail = try await LocalPhoto.thumbnail(data, limit: limit)
                try Task.checkCancellation()
                draft = CropDraft(image: thumbnail)
            } catch { if !Task.isCancelled { failure = true } }
        }.fullScreenCover(item: $draft) { item in
            PhotoCrop(image: item.image, avatar: key != "wall") { cropped in
                try await LocalPhoto.save(cropped, key: key)
                if key == "wall" { custom = true }
                revision += 1
            }
        }
    }
}

struct ProfileBackdrop: View {
    let season: Int
    let week: Bool
    var showScene = true
    @AppStorage("profile.wall.revision") private var revision = 0
    @AppStorage("profile.wall.blur") private var blur = 0.0
    @AppStorage("profile.wall.cover") private var cover = 0.4
    @AppStorage("profile.wall.custom") private var custom = false
    @State private var image: UIImage?
    @Environment(\.scenePhase) private var phase
    @State private var today = Date()
    var body: some View {
        GeometryReader { g in
            let resolved = ProfileSeason.resolved(season, date: today)
            Group {
                if let image, custom {
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(width: g.size.width, height: g.size.height).clipped()
                        .overlay(Color(red: 0.055, green: 0.10, blue: 0.19).opacity(cover))
                } else if resolved >= 0 {
                    SceneBackdrop(season: resolved, week: week, showScene: showScene)
                } else {
                    Color(red: 0.94, green: 0.96, blue: 0.98)
                }
            }.blur(radius: blur, opaque: true)
                .task(id: revision) { image = UIImage(contentsOfFile: LocalPhoto.file("wall").path) }
                .onChange(of: phase) { if $0 == .active { today = Date() } }
        }.allowsHitTesting(false)
    }
}

struct ProfileAppearance: View {
    @Environment(\.launcherLook) private var look
    @AppStorage("season") private var season = -2
    @AppStorage("profile.wall.revision") private var revision = 0
    @AppStorage("profile.wall.blur") private var blur = 0.0
    @AppStorage("profile.wall.cover") private var cover = 0.4
    @AppStorage("profile.wall.ink") private var text = 0
    @AppStorage("profile.wall.custom") private var custom = false
    @AppStorage("profile.opacity") private var opacity = 0.8
    @AppStorage("profile.glass") private var glass = false
    private let names = ["春", "夏", "秋", "冬"]
    private var seasonOptions: some View {
        VStack(spacing: 12) {
            let solar = ProfileSeason.resolved(-2)
            LabeledContent("四季交大", value: solar < 0 ? "节气表范围外" : "当前 · " + names[solar] + "季")
            HStack {
                ForEach([-1, -2], id: \.self) { id in
                    Button {
                        custom = false
                        season = id
                    } label: {
                        Text(id == -1 ? "关闭" : "跟随节气")
                            .frame(maxWidth: .infinity, minHeight: 42)
                            .background(
                                !custom && season == id ? Color.white : Color.clear,
                                in: RoundedRectangle(cornerRadius: 12)
                            )
                            .foregroundStyle(!custom && season == id ? look.accent : muted)
                    }
                }
            }.padding(3).background(.thinMaterial, in: RoundedRectangle(cornerRadius: 14))
            HStack(spacing: 8) {
                ForEach(0..<4) { id in
                    Button {
                        custom = false
                        season = id
                    } label: {
                        ZStack(alignment: .bottom) {
                            if let path = Bundle.main.path(forResource: "scene_" + String(id), ofType: "webp"),
                                let image = UIImage(contentsOfFile: path)
                            {
                                Color.clear.overlay { Image(uiImage: image).resizable().scaledToFill() }.clipped()
                            }
                            LinearGradient(
                                colors: [.clear, .black.opacity(0.66)], startPoint: .center, endPoint: .bottom)
                            Text(names[id]).bold().foregroundStyle(.white).padding(.bottom, 8)
                        }.frame(height: 88).clipShape(RoundedRectangle(cornerRadius: 12))
                            .overlay(
                                RoundedRectangle(cornerRadius: 12).stroke(
                                    !custom && season == id ? look.accent : .clear, lineWidth: 2))
                    }
                }
            }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("界面材质").font(.headline)
            Picker("界面材质", selection: $glass) {
                Text("默认").tag(false)
                Text("玻璃镜面").tag(true)
            }.pickerStyle(.segmented)
            seasonOptions
            LabeledContent("壁纸", value: "自选壁纸优先显示")
            PickPhoto(key: "wall", title: "恢复主题背景", limit: 2048, revision: $revision)
            if !custom && FileManager.default.fileExists(atPath: LocalPhoto.file("wall").path) {
                Button("使用上次选择的壁纸") { custom = true }.foregroundStyle(look.accent)
            }
            ThemeColorPicker()
            ProfileBackdrop(season: season, week: false).frame(height: 120)
                .overlay(alignment: .topLeading) { Text("日程预览").profileTitle().padding(10) }
                .clipShape(RoundedRectangle(cornerRadius: 18))
            LabeledContent("背景模糊", value: blur == 0 ? "清晰" : String(format: "%.1f pt", blur))
            Slider(value: $blur, in: 0...3, step: 0.1)
            if custom {
                LabeledContent("背景遮罩", value: "\(Int((cover*100).rounded()))%")
                Slider(value: $cover, in: 0...0.7, step: 0.01)
            }
            LabeledContent("面板不透明度", value: "\(Int((opacity*100).rounded()))%")
            Slider(value: $opacity, in: 0.35...1, step: 0.01)
            Text("背景上的文字")
            Picker("背景上的文字", selection: $text) {
                Text("自动").tag(0)
                Text("深色").tag(1)
                Text("浅色").tag(2)
            }.pickerStyle(.segmented)
        }.padding(16).glass()
    }
}

struct ProfileAvatar: View {
    @Environment(\.launcherLook) private var look
    let owner: String
    let editing: Bool
    @AppStorage private var revision: Int
    @AppStorage private var letter: String
    @AppStorage private var tone: Int
    @AppStorage private var zoom: Double
    @AppStorage private var x: Double
    @AppStorage private var y: Double
    @GestureState private var drag = CGSize.zero
    @State private var image: UIImage?
    private let colors: [Color] = [.blue, .pink, .teal, .purple, .orange]

    init(owner: String, editing: Bool) {
        self.owner = owner
        self.editing = editing
        _revision = AppStorage(wrappedValue: 0, "portrait.\(owner).revision")
        _letter = AppStorage(wrappedValue: "交", "portrait.\(owner).letter")
        _zoom = AppStorage(wrappedValue: 1, "portrait.\(owner).zoom")
        _x = AppStorage(wrappedValue: 0, "portrait.\(owner).x")
        _y = AppStorage(wrappedValue: 0, "portrait.\(owner).y")
        _tone = AppStorage(wrappedValue: 0, "portrait.\(owner).tone")
    }
    private func bounded(_ value: Double, ratio: Double) -> Double {
        let limit = max(0, ratio * zoom - 1) / 2
        return min(limit, max(-limit, value))
    }
    private func photo(_ image: UIImage, side: CGFloat) -> some View {
        let ratioX = max(1, image.size.width / image.size.height)
        let ratioY = max(1, image.size.height / image.size.width)
        return Image(uiImage: image).resizable()
            .frame(width: side * ratioX * zoom, height: side * ratioY * zoom)
            .offset(
                x: side * bounded(x + drag.width / side, ratio: ratioX),
                y: side * bounded(y + drag.height / side, ratio: ratioY)
            )
            .frame(width: side, height: side).clipped().contentShape(Circle())
            .gesture(
                DragGesture().updating($drag) { value, state, _ in state = value.translation }
                    .onEnded { value in
                        x = bounded(x + value.translation.width / side, ratio: ratioX)
                        y = bounded(y + value.translation.height / side, ratio: ratioY)
                    }, including: editing ? .all : .none)
    }
    var body: some View {
        let side: CGFloat = editing ? 124 : 52
        let color = colors[min(4, max(0, tone))]
        VStack(spacing: 16) {
            Group {
                if let image {
                    photo(image, side: side)
                } else {
                    Text(letter.isEmpty ? "交" : String(letter.prefix(1)))
                        .font(.system(size: side * 0.4, weight: .bold)).foregroundStyle(color)
                }
            }.frame(width: side, height: side).background(color.opacity(0.14)).clipShape(Circle())
            if editing {
                VStack(spacing: 18) {
                    Text("头像仅在本机显示").font(.caption).foregroundStyle(muted)
                    PickPhoto(key: owner, title: "使用文字头像", limit: 720, revision: $revision)
                    if let image {
                        Text("拖动照片调整位置").font(.footnote)
                        Slider(value: $zoom, in: 1...3).accessibilityLabel("头像缩放")
                            .onChange(of: zoom) { _ in
                                x = bounded(x, ratio: max(1, image.size.width / image.size.height))
                                y = bounded(y, ratio: max(1, image.size.height / image.size.width))
                            }
                        Button("重置裁剪") {
                            zoom = 1
                            x = 0
                            y = 0
                        }.foregroundStyle(look.accent)
                    } else {
                        TextField("文字头像", text: $letter).textFieldStyle(.roundedBorder)
                            .onChange(of: letter) { value in letter = String(value.prefix(1)) }
                        HStack {
                            ForEach(colors.indices, id: \.self) { index in
                                Button {
                                    tone = index
                                } label: {
                                    Circle().fill(colors[index].opacity(0.35)).frame(width: 36, height: 36)
                                        .overlay { if tone == index { Image(systemName: "checkmark") } }
                                }.accessibilityLabel(["蓝色", "粉色", "绿色", "紫色", "橙色"][index])
                            }
                        }
                    }
                }.padding(16).glass()
            }
        }.task(id: revision) { image = UIImage(contentsOfFile: LocalPhoto.file(owner).path) }
            .onChange(of: revision) { _ in
                zoom = 1
                x = 0
                y = 0
            }
    }
}

private struct CropDraft: Identifiable {
    let id = UUID()
    let image: CGImage
}

/// The gesture preview and the final pixel crop share the same clamped transform.
private struct PhotoCrop: View {
    let image: CGImage
    let avatar: Bool
    let save: (CGImage) async throws -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var offset = CGSize.zero
    @State private var zoom: CGFloat = 1
    @State private var saving = false
    @State private var error: String?
    @GestureState private var pan = CGSize.zero
    @GestureState private var pinch: CGFloat = 1

    var body: some View {
        GeometryReader { g in
            let ratio = avatar ? 1 : g.size.width / max(1, g.size.height + g.safeAreaInsets.top + g.safeAreaInsets.bottom)
            let width = max(1, min(g.size.width - 32, (g.size.height - 193) * ratio))
            let crop = CGSize(width: width, height: width / ratio)
            let factor = max(1, min(5, zoom * pinch))
            let scale = max(width / CGFloat(image.width), crop.height / CGFloat(image.height)) * factor
            let size = CGSize(width: CGFloat(image.width) * scale, height: CGFloat(image.height) * scale)
            let position = clamp(CGSize(width: offset.width + pan.width, height: offset.height + pan.height), size, crop)
            VStack(spacing: 14) {
                HStack {
                    Button("取消") { dismiss() }
                    Spacer()
                    Text(avatar ? "裁剪头像" : "裁剪壁纸").font(.headline)
                    Spacer()
                    Button(saving ? "保存中" : "完成") { commit(crop, size, position, scale) }.bold()
                }.frame(height: 44)
                Spacer(minLength: 0)
                Image(decorative: image, scale: 1).resizable()
                    .frame(width: size.width, height: size.height)
                    .offset(position).frame(width: width, height: crop.height)
                    .clipShape(RoundedRectangle(cornerRadius: avatar ? width/2 : 22, style: .circular))
                    .contentShape(Rectangle())
                    .gesture(DragGesture().updating($pan) { value, state, _ in state = value.translation }
                        .onEnded { value in
                            offset = clamp(CGSize(width: offset.width + value.translation.width,
                                                  height: offset.height + value.translation.height), size, crop)
                        })
                    .simultaneousGesture(MagnificationGesture().updating($pinch) { value, state, _ in state = value }
                        .onEnded { value in zoom = min(5,max(1,zoom * value)) })
                Text(error ?? "拖动调整位置，双指缩放").font(.footnote).foregroundStyle(error == nil ? muted : .red)
                HStack {
                    Text("缩放")
                    Slider(value: $zoom, in: 1...5)
                    Button("重置") { zoom = 1; offset = .zero }
                }.frame(height: 44)
                Spacer(minLength: 0)
            }.frame(maxWidth: .infinity).padding(.horizontal,16)
                .onChange(of: zoom) { _ in offset = position }
                .disabled(saving)
        }.background(Color(rgb:0xeff3f8).ignoresSafeArea()).interactiveDismissDisabled(saving)
    }

    private func clamp(_ proposed: CGSize, _ size: CGSize, _ crop: CGSize) -> CGSize {
        let x = max(0, (size.width - crop.width)/2), y = max(0, (size.height - crop.height)/2)
        return CGSize(width:max(-x,min(x,proposed.width)),height:max(-y,min(y,proposed.height)))
    }

    private func commit(_ crop: CGSize, _ size: CGSize, _ position: CGSize, _ scale: CGFloat) {
        let rect = CGRect(x: ((size.width - crop.width)/2 - position.width)/scale,
                          y: ((size.height - crop.height)/2 - position.height)/scale,
                          width: crop.width/scale, height: crop.height/scale)
        guard !saving, let cropped = image.cropping(to: rect.integral) else { return }
        saving = true
        Task {
            do { try await save(cropped); dismiss() }
            catch { self.error = Fault.portrait.report(); saving = false }
        }
    }
}
