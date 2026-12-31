import CryptoKit
import Foundation
import Security

/// Encrypted, device-local plans and one recent course list. No accounts, profiles
/// or school session tokens are stored in the web view.
actor SelectionStorage {
    enum Slot: String, Sendable {
        case roster, wishes
        var limit: Int { self == .roster ? 1_500_000 : 131_072 }
    }

    static let shared = SelectionStorage()
    private let root: URL
    private let key: @Sendable (String, Bool) throws -> SymmetricKey

    init(root: URL = URL.applicationSupportDirectory.appendingPathComponent("CourseSelection"),
         key: @escaping @Sendable (String, Bool) throws -> SymmetricKey = SelectionStorage.deviceKey) {
        self.root = root
        self.key = key
    }

    private static func deviceKey(owner: String, create: Bool) throws -> SymmetricKey {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: (Bundle.main.bundleIdentifier ?? "cn.xjtu.launcher") + ".selection.v1",
            kSecAttrAccount as String: owner,
            kSecUseDataProtectionKeychain as String: true,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecSuccess, let bytes = item as? Data, bytes.count == 32 {
            return SymmetricKey(data: bytes)
        }
        guard status == errSecItemNotFound, create else { throw SessionError("Storage") }
        query.removeValue(forKey: kSecReturnData as String)
        query.removeValue(forKey: kSecMatchLimit as String)
        let key = SymmetricKey(size: .bits256)
        query[kSecValueData as String] = key.withUnsafeBytes { Data($0) }
        query[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        guard SecItemAdd(query as CFDictionary, nil) == errSecSuccess else { throw SessionError("Storage") }
        return key
    }

    func access(_ slot: Slot, owner: String, save: String? = nil) throws -> String {
        guard owner.count == 64, owner.allSatisfy(\.isHexDigit) else { throw SessionError("Storage") }
        let file = root.appendingPathComponent("\(owner)-\(slot.rawValue)")
        let binding = Data(file.lastPathComponent.utf8)
        if let save {
            guard save.utf8.count <= slot.limit else { throw SessionError("Storage") }
            let box = try AES.GCM.seal(Data(save.utf8), using: key(owner, true), authenticating: binding)
            guard let bytes = box.combined else { throw SessionError("Storage") }
            var directory = root
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try directory.setResourceValues(values)
            try bytes.write(to: file, options: [.atomic, .completeFileProtection])
            return ""
        }
        // fileExists can also be false when the file is temporarily inaccessible.
        let size: Int?
        do {
            size = try file.resourceValues(forKeys: [.fileSizeKey]).fileSize
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile {
            return ""
        }
        guard let size, (28...(slot.limit + 28)).contains(size) else { throw SessionError("Storage") }
        let box = try AES.GCM.SealedBox(combined: Data(contentsOf: file))
        let data = try AES.GCM.open(box, using: key(owner, false), authenticating: binding)
        return String(decoding: data, as: UTF8.self)
    }
}
