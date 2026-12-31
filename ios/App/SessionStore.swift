import CryptoKit
import Foundation
import Security

struct SessionLogin: Codable, Sendable {
    let name: String
    var password: String
    let policy: String
    let postgraduate: Bool

    var scope: String {
        let key = (postgraduate ? "graduate:" : "undergraduate:") + name
        return SHA256.hash(data: Data(key.utf8)).map { String(format: "%02x", $0) }.joined()
    }
}

struct SessionWeek: Codable, Sendable {
    struct Lesson: Codable, Sendable {
        let date: String
        let title: String
        let room: String?
        let start: UInt8
        let end: UInt8
    }

    let monday: Int
    let fetchedAt: Int64
    let courses: [Lesson]
    var terms: [ClosedRange<Int>]?
}

struct SessionSnapshot: Codable, Sendable {
    var scope: String
    var weeks: [SessionWeek]
}

protocol SessionPersistence: Actor {
    func restore() throws -> (SessionLogin, SessionSnapshot?)?
    func save(_ login: SessionLogin) throws
    func saveWeeks(_ snapshot: SessionSnapshot) throws
    func clear() throws
}

// Only the credential and a per-login random key go in the Keychain.
// Course snapshots can exceed the size of a single keychain item.
actor SessionStore: SessionPersistence {
    // A failed deletion must not silently restore a signed-out account on
    // the next launch. This flag contains neither an account nor a credential.
    private let pendingDeletion = "school.pendingCredentialDeletion"
    private struct Credential: Codable {
        let login: SessionLogin
        let key: Data
    }

    private var query: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: (Bundle.main.bundleIdentifier ?? "cn.xjtu.launcher") + ".school.v1",
            kSecAttrAccount as String: "active",
            kSecUseDataProtectionKeychain as String: true,
        ]
    }

    private func cacheURL() throws -> URL {
        let root = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask,
            appropriateFor: nil, create: true)
        var directory = root.appendingPathComponent("School", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var settings = URLResourceValues()
        settings.isExcludedFromBackup = true
        try directory.setResourceValues(settings)
        return directory.appendingPathComponent("schedule.v1")
    }

    private func read() throws -> Credential? {
        var item = query
        item[kSecReturnData as String] = true
        item[kSecMatchLimit as String] = kSecMatchLimitOne
        var output: CFTypeRef?
        let status = SecItemCopyMatching(item as CFDictionary, &output)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = output as? Data else { throw SessionError("Storage") }
        return try JSONDecoder().decode(Credential.self, from: data)
    }

    func restore() throws -> (SessionLogin, SessionSnapshot?)? {
        if UserDefaults.standard.bool(forKey: pendingDeletion) {
            do { try clear() } catch { throw SessionError("CleanupPending") }
            return nil
        }
        guard let item = try read() else { return nil }
        guard let data = try? Data(contentsOf: cacheURL()),
            let box = try? AES.GCM.SealedBox(combined: data),
            let plain = try? AES.GCM.open(box, using: SymmetricKey(data: item.key)),
            let cache = try? JSONDecoder().decode(SessionSnapshot.self, from: plain),
            cache.scope == item.login.scope
        else { return (item.login, nil) }
        return (item.login, cache)
    }

    func save(_ login: SessionLogin) throws {
        if UserDefaults.standard.bool(forKey: pendingDeletion) { try clear() }
        let previous = try read()
        let sameOwner = previous?.login.scope == login.scope
        let key = (sameOwner ? previous?.key : nil) ?? SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
        let data = try JSONEncoder().encode(Credential(login: login, key: key))
        let attrs: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
        ]
        let status =
            previous == nil
            ? SecItemAdd(query.merging(attrs) { _, value in value } as CFDictionary, nil)
            : SecItemUpdate(query as CFDictionary, attrs as CFDictionary)
        guard status == errSecSuccess else { throw SessionError("Storage") }
        if !sameOwner { try? FileManager.default.removeItem(at: cacheURL()) }
    }

    func saveWeeks(_ snapshot: SessionSnapshot) throws {
        guard !UserDefaults.standard.bool(forKey: pendingDeletion) else { return }
        guard let item = try read(), item.login.scope == snapshot.scope else { return }
        let box = try AES.GCM.seal(JSONEncoder().encode(snapshot), using: SymmetricKey(data: item.key))
        guard let data = box.combined else { throw SessionError("Storage") }
        try data.write(to: cacheURL(), options: [.atomic, .completeFileProtection])
    }

    func clear() throws {
        UserDefaults.standard.set(true, forKey: pendingDeletion)
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw SessionError("Storage") }
        try? FileManager.default.removeItem(at: cacheURL())
        UserDefaults.standard.removeObject(forKey: pendingDeletion)
    }
}
