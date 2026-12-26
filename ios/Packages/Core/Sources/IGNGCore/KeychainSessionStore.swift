import Foundation
import Security

/// Abstract backing storage for `KeychainSessionStore` so tests run cleanly without entitlements.
public protocol SessionStorageBacking: Sendable {
    func read(key: String) throws -> Data?
    func write(key: String, data: Data) throws
    func remove(key: String) throws
}

public struct SessionStorageError: Error {
    public let status: OSStatus
}

/// Per-app Keychain storage using `SecItem*`.
/// Intentionally does NOT require Keychain Access Groups / App Groups so sideloaded or re-signed
/// IPAs (with rewritten bundle/team IDs) continue to persist sessions cleanly per app.
public final class SystemKeychainBacking: SessionStorageBacking, @unchecked Sendable {
    private let service: String

    public init(service: String) {
        self.service = service
    }

    public func read(key: String) throws -> Data? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: key,
            kSecReturnData: true,
            kSecMatchLimit: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw SessionStorageError(status: status) }
        guard let data = item as? Data else { throw SessionStorageError(status: errSecDecode) }
        return data
    }

    public func write(key: String, data: Data) throws {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: key,
        ]
        let attributes: [CFString: Any] = [
            kSecValueData: data,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var newItem = query
            for (k, v) in attributes { newItem[k] = v }
            status = SecItemAdd(newItem as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw SessionStorageError(status: status) }
    }

    public func remove(key: String) throws {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: key,
        ]
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw SessionStorageError(status: status)
        }
    }
}

/// Thread-safe in-memory storage backing for unit tests.
public final class InMemorySessionBacking: SessionStorageBacking, @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String: Data] = [:]

    public init() {}

    public func read(key: String) -> Data? {
        lock.withLock { values[key] }
    }

    public func write(key: String, data: Data) {
        lock.withLock { values[key] = data }
    }

    public func remove(key: String) {
        lock.withLock { _ = values.removeValue(forKey: key) }
    }
}

/// Persistent multi-account session vault, device ID store, and pending PKCE OAuth state store.
public final class KeychainSessionStore: @unchecked Sendable {
    private let lock = NSLock()
    private let backing: SessionStorageBacking
    private let accountsKey = "igng.vault.accounts.v1"
    private let activeUserKey = "igng.vault.active_user.v1"
    private let deviceIDKey = "igng.vault.device_id.v1"
    private let pendingOAuthKey = "igng.vault.pending_oauth.v1"
    private let decoder = JSONDecoder()
    private let encoder = JSONEncoder()

    public init(service: String = Bundle.main.bundleIdentifier ?? "net.igng.app") {
        self.backing = SystemKeychainBacking(service: "\(service).session")
    }

    public init(backing: SessionStorageBacking) {
        self.backing = backing
    }


    // Keep the selected subject and credentials in a single atomic Keychain item.
    private struct Vault: Codable {
        var accounts: [SavedAccount] = []
        var selected: Int64?
        var active: SavedAccount? {
            accounts.first { $0.userID == selected } ?? accounts.first
        }
    }

    private var pendingWrite: Vault?
    private var rotating: [Int64: SavedAccount] = [:]
    private var rotationSnapshot: Vault?
    private var deviceID: String?

    private func writeVerified(_ data: Data?, key: String) throws {
        if let data { try backing.write(key: key, data: data) }
        else { try backing.remove(key: key) }
        guard try backing.read(key: key) == data else { throw SessionStorageError(status: errSecIO) }
    }

    private func persist(_ vault: Vault) throws {
        var disk = vault
        // A crash after the server consumes the token must require reauthentication.
        for i in disk.accounts.indices where rotating[disk.accounts[i].userID] != nil {
            disk.accounts[i].refreshToken = nil
        }
        try writeVerified(disk.accounts.isEmpty ? nil : encoder.encode(disk), key: accountsKey)
        rotationSnapshot = rotating.isEmpty ? nil : vault
        pendingWrite = nil
    }

    private func load() throws -> Vault {
        if let pendingWrite {
            try? persist(pendingWrite)
            return pendingWrite
        }
        if let rotationSnapshot { return rotationSnapshot }
        guard let data = try backing.read(key: accountsKey) else { return Vault() }
        if let current = try? decoder.decode(Vault.self, from: data) { return current }
        let legacy = try decoder.decode([SavedAccount].self, from: data)
        let id = try backing.read(key: activeUserKey).flatMap { Int64(String(decoding: $0, as: UTF8.self)) }
        return Vault(accounts: legacy, selected: id)
    }

    public func getOrCreateDeviceID() -> String {
        lock.withLock {
            if let deviceID { return deviceID }
            do {
                if let data = try backing.read(key: deviceIDKey), let id = String(data: data, encoding: .utf8), !id.isEmpty {
                    deviceID = id
                    return id
                }
                let raw = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(20)
                let created = "dev_\(raw)"
                try writeVerified(Data(created.utf8), key: deviceIDKey)
                deviceID = created
                return created
            } catch { return "" }
        }
    }

    func readAccounts() throws -> (accounts: [SavedAccount], active: SavedAccount?) {
        try lock.withLock {
            let vault = try load()
            return (vault.accounts, vault.active)
        }
    }

    public func loadAccounts() -> [SavedAccount] { lock.withLock { (try? load().accounts) ?? [] } }
    public func activeUserID() -> Int64? { activeAccount()?.userID }
    public func activeAccount() -> SavedAccount? { lock.withLock { try? load().active } }
    public func currentAccessToken() -> String? { activeAccount()?.accessToken }

    @discardableResult
    public func saveOrUpdateAccount(_ account: SavedAccount, makeActive: Bool = true) -> Bool {
        lock.withLock {
            do {
                var vault = try load()
                if let i = vault.accounts.firstIndex(where: { $0.userID == account.userID }) {
                    if !makeActive && (vault.accounts[i].accessToken != account.accessToken ||
                                       vault.accounts[i].refreshToken != account.refreshToken) { return false }
                    vault.accounts[i] = account
                } else {
                    vault.accounts.append(account)
                }
                if makeActive { vault.selected = account.userID }
                let rotation = rotating[account.userID]
                if rotation?.accessToken != account.accessToken { rotating[account.userID] = nil }
                do { try persist(vault) }
                catch { rotating[account.userID] = rotation; throw error }
                return true
            } catch { return false }
        }
    }

    // Remove the single-use secret durably before handing it to the network.
    func beginRotation(_ old: SavedAccount) -> Bool {
        lock.withLock {
            guard rotating[old.userID] == nil, let vault = try? load(), vault.active == old else { return false }
            rotating[old.userID] = old
            do { try persist(vault); return true }
            catch { rotating[old.userID] = nil; return false }
        }
    }

    func invalidateRotation(_ old: SavedAccount) {
        var expired = old
        expired.refreshToken = nil
        _ = finishRotation(expired, replacing: old)
    }

    func finishRotation(_ account: SavedAccount, replacing old: SavedAccount) -> (active: Bool, persisted: Bool) {
        lock.withLock {
            guard account.userID == old.userID, var vault = try? load(),
                  let i = vault.accounts.firstIndex(where: { $0.userID == old.userID }),
                  vault.accounts[i].accessToken == old.accessToken,
                  vault.accounts[i].refreshToken == old.refreshToken else { return (false, false) }
            rotating[old.userID] = nil
            vault.accounts[i] = account
            let active = vault.active?.userID == account.userID
            do { try persist(vault); return (active, true) }
            catch {
                pendingWrite = vault
                return (active, false)
            }
        }
    }

    public func setActiveUser(userID: Int64) -> SavedAccount? {
        lock.withLock {
            guard var vault = try? load(), let account = vault.accounts.first(where: { $0.userID == userID }) else { return nil }
            vault.selected = userID
            do { try persist(vault); return account } catch { return nil }
        }
    }

    func removeVerified(userID: Int64) throws -> SavedAccount? {
        try lock.withLock {
            var vault = try load()
            vault.accounts.removeAll { $0.userID == userID }
            vault.selected = vault.active?.userID
            try persist(vault)
            rotating[userID] = nil
            if rotating.isEmpty { rotationSnapshot = nil }
            return vault.active
        }
    }

    public func removeAccount(userID: Int64) -> SavedAccount? {
        try? removeVerified(userID: userID)
    }

    @discardableResult
    public func clearAllAccounts() -> Bool {
        lock.withLock {
            do {
                try writeVerified(nil, key: pendingOAuthKey)
                try writeVerified(nil, key: activeUserKey)
                try persist(Vault())
                rotating.removeAll()
                rotationSnapshot = nil
                return true
            } catch { return false }
        }
    }

    @discardableResult
    public func savePendingOAuth(_ request: OAuthPendingRequest) -> Bool {
        lock.withLock {
            do { try writeVerified(encoder.encode(request), key: pendingOAuthKey); return true }
            catch { return false }
        }
    }

    public func consumePendingOAuth(state: String, nowEpochSec: Int64 = Int64(Date().timeIntervalSince1970)) -> OAuthPendingRequest? {
        lock.withLock {
            guard let data = try? backing.read(key: pendingOAuthKey),
                  let pending = try? decoder.decode(OAuthPendingRequest.self, from: data),
                  pending.state == state else { return nil }
            do { try writeVerified(nil, key: pendingOAuthKey) } catch { return nil }
            return pending.isExpired(nowEpochSec: nowEpochSec) ? nil : pending
        }
    }
}
