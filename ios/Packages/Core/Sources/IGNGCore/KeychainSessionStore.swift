import Foundation
import Security

/// Abstract backing storage for `KeychainSessionStore` so tests run cleanly without entitlements.
public protocol SessionStorageBacking: Sendable {
    func read(key: String) -> Data?
    func write(key: String, data: Data)
    func remove(key: String)
}

/// Per-app Keychain storage using `SecItem*`.
/// Intentionally does NOT require Keychain Access Groups / App Groups so sideloaded or re-signed
/// IPAs (with rewritten bundle/team IDs) continue to persist sessions cleanly per app.
public final class SystemKeychainBacking: SessionStorageBacking, @unchecked Sendable {
    private let service: String

    public init(service: String) {
        self.service = service
    }

    public func read(key: String) -> Data? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: key,
            kSecReturnData: true,
            kSecMatchLimit: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess else { return nil }
        return item as? Data
    }

    public func write(key: String, data: Data) {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: key,
        ]
        let attributes: [CFString: Any] = [
            kSecValueData: data,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var newItem = query
            for (k, v) in attributes { newItem[k] = v }
            SecItemAdd(newItem as CFDictionary, nil)
        }
    }

    public func remove(key: String) {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: key,
        ]
        SecItemDelete(query as CFDictionary)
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

    public func getOrCreateDeviceID() -> String {
        lock.withLock {
            if let data = backing.read(key: deviceIDKey),
               let existing = String(data: data, encoding: .utf8),
               !existing.isEmpty {
                return existing
            }
            let raw = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(20)
            let created = "dev_\(raw)"
            if let data = created.data(using: .utf8) {
                backing.write(key: deviceIDKey, data: data)
            }
            return created
        }
    }

    public func loadAccounts() -> [SavedAccount] {
        lock.withLock {
            loadAccountsLocked()
        }
    }

    public func activeUserID() -> Int64? {
        lock.withLock {
            activeUserIDLocked()
        }
    }

    public func activeAccount() -> SavedAccount? {
        lock.withLock {
            let accounts = loadAccountsLocked()
            guard !accounts.isEmpty else { return nil }
            if let id = activeUserIDLocked(), let match = accounts.first(where: { $0.userID == id }) {
                return match
            }
            return accounts.first
        }
    }

    public func currentAccessToken() -> String? {
        activeAccount()?.accessToken
    }

    public func saveOrUpdateAccount(_ account: SavedAccount, makeActive: Bool = true) {
        lock.withLock {
            var accounts = loadAccountsLocked()
            if let idx = accounts.firstIndex(where: { $0.userID == account.userID }) {
                accounts[idx] = account
            } else {
                accounts.append(account)
            }
            saveAccountsLocked(accounts)
            if makeActive {
                saveActiveUserIDLocked(account.userID)
            }
        }
    }

    public func setActiveUser(userID: Int64) -> SavedAccount? {
        lock.withLock {
            let accounts = loadAccountsLocked()
            guard let match = accounts.first(where: { $0.userID == userID }) else { return nil }
            saveActiveUserIDLocked(userID)
            return match
        }
    }

    public func removeAccount(userID: Int64) -> SavedAccount? {
        lock.withLock {
            var accounts = loadAccountsLocked()
            accounts.removeAll { $0.userID == userID }
            saveAccountsLocked(accounts)
            if activeUserIDLocked() == userID {
                if let next = accounts.first {
                    saveActiveUserIDLocked(next.userID)
                    return next
                } else {
                    backing.remove(key: activeUserKey)
                    return nil
                }
            }
            return activeUserIDLocked().flatMap { id in accounts.first(where: { $0.userID == id }) } ?? accounts.first
        }
    }

    public func clearAllAccounts() {
        lock.withLock {
            backing.remove(key: accountsKey)
            backing.remove(key: activeUserKey)
            backing.remove(key: pendingOAuthKey)
        }
    }

    public func savePendingOAuth(_ request: OAuthPendingRequest) {
        lock.withLock {
            if let data = try? encoder.encode(request) {
                backing.write(key: pendingOAuthKey, data: data)
            }
        }
    }

    public func consumePendingOAuth(state: String, nowEpochSec: Int64 = Int64(Date().timeIntervalSince1970)) -> OAuthPendingRequest? {
        lock.withLock {
            guard let data = backing.read(key: pendingOAuthKey),
                  let pending = try? decoder.decode(OAuthPendingRequest.self, from: data) else {
                return nil
            }
            guard !pending.isExpired(nowEpochSec: nowEpochSec) else {
                backing.remove(key: pendingOAuthKey)
                return nil
            }
            guard pending.state == state else {
                return nil
            }
            backing.remove(key: pendingOAuthKey)
            return pending
        }
    }

    public func clearPendingOAuth() {
        lock.withLock {
            backing.remove(key: pendingOAuthKey)
        }
    }

    private func loadAccountsLocked() -> [SavedAccount] {
        guard let data = backing.read(key: accountsKey),
              let accounts = try? decoder.decode([SavedAccount].self, from: data) else {
            return []
        }
        return accounts
    }

    private func saveAccountsLocked(_ accounts: [SavedAccount]) {
        if accounts.isEmpty {
            backing.remove(key: accountsKey)
        } else if let data = try? encoder.encode(accounts) {
            backing.write(key: accountsKey, data: data)
        }
    }

    private func activeUserIDLocked() -> Int64? {
        guard let data = backing.read(key: activeUserKey),
              let raw = String(data: data, encoding: .utf8) else {
            return nil
        }
        return Int64(raw)
    }

    private func saveActiveUserIDLocked(_ userID: Int64) {
        if let data = String(userID).data(using: .utf8) {
            backing.write(key: activeUserKey, data: data)
        }
    }
}
