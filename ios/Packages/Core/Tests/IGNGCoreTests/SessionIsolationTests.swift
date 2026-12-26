import Foundation
import Testing
@testable import IGNGCore

private func account(_ id: Int64) -> SavedAccount {
    SavedAccount(userID: id, username: "test", accessToken: UUID().uuidString, refreshToken: UUID().uuidString)
}

@Test @MainActor func expirationFollowsOriginatingLoginOnly() async throws {
    let store = KeychainSessionStore(backing: InMemorySessionBacking())
    store.saveOrUpdateAccount(account(2))
    store.saveOrUpdateAccount(account(1))
    let manager = IgngSessionManager(configuration: .init(clientID: "test", scheme: "example"),
                                     sessionStore: store, swrCache: .init(diskCache: nil))
    let old = manager.tokenRefresher.snapshot()
    manager.sessionExpiredNotifier.notifyExpired()
    await manager.switchAccount(userID: 2)
    await Task.yield()
    #expect(manager.signedInUserID == 2)
    await manager.switchAccount(userID: 1)
    manager.sessionExpiredNotifier.notify(url: "", message: "late", session: old)
    await Task.yield()
    #expect(manager.signedInUserID == 1)
    #expect(manager.expiration == nil)
    manager.sessionExpiredNotifier.notifyExpired(reason: "current")
    for _ in 0..<100 where manager.expiration == nil { try await Task.sleep(for: .milliseconds(5)) }
    #expect(manager.expiration?.message == "current")
    #expect(manager.authStatus == .expired)
    #expect(await manager.swrCache.currentSessionStamp() == "guest")
}

private final class FaultyBacking: SessionStorageBacking, @unchecked Sendable {
    let storage = InMemorySessionBacking()
    var unavailable = false
    var drop = false

    func read(key: String) throws -> Data? {
        if unavailable { throw CocoaError(.fileReadNoPermission) }
        return storage.read(key: key)
    }

    func write(key: String, data: Data) {
        if !drop { storage.write(key: key, data: data) }
    }

    func remove(key: String) {
        if !drop { storage.remove(key: key) }
    }
}

@Test @MainActor func rotationSurvivesFailedUpdateWithoutReplayingSpentToken() {
    let backing = FaultyBacking()
    let store = KeychainSessionStore(backing: backing)
    let old = account(1)
    let rotated = account(1)
    let box = SessionSnapshotBox()
    box.update(token: old.accessToken, bumpGeneration: false)
    backing.drop = true
    #expect(!store.saveOrUpdateAccount(old))
    backing.drop = false
    #expect(store.saveOrUpdateAccount(old))
    backing.unavailable = true
    #expect(!store.saveOrUpdateAccount(account(2)))
    backing.unavailable = false
    #expect(store.beginRotation(old))
    backing.drop = true
    backing.unavailable = true
    #expect(box.commitRotation(rotated, replacing: old, store: store) == .transientFailure)
    #expect(box.currentToken() == rotated.accessToken)
    backing.unavailable = false
    #expect(store.activeAccount() == rotated)
    #expect(KeychainSessionStore(backing: backing).activeAccount()?.refreshToken == nil)
    backing.drop = false
    #expect(store.activeAccount() == rotated)
    #expect(KeychainSessionStore(backing: backing).activeAccount() == rotated)
    backing.drop = true
    #expect(!store.clearAllAccounts())
    #expect(store.activeAccount() == rotated)
    backing.drop = false
    #expect(store.clearAllAccounts())
    #expect(KeychainSessionStore(backing: backing).activeAccount() == nil)
}

@Test func lateCacheWritesCannotFollowSwitchLogoutOrRelogin() async throws {
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    defer { try? FileManager.default.removeItem(at: dir) }
    let disk = IgngSwrDiskCache(baseURL: dir)
    let cache = IgngSwrCache(diskCache: disk)
    await cache.updateSessionStamp("u1:active", generation: 1)
    let owner = await cache.owner()
    let _: String? = try? await cache.fetch(key: "sources", diskKey: "sources") {
        await cache.updateSessionStamp("u2:active", generation: 2)
        return "private"
    }
    #expect(await cache.peek(key: "sources", as: String.self) == nil)
    for stamp in ["u2:active", "guest", "u1:active"] {
        await cache.updateSessionStamp(stamp)
        await #expect(throws: ApiError.self) {
            try await cache.putCodable(owner: owner, key: "library", data: 1, scope: .userOnly,
                                       diskKey: "library", allowUserOnlyDisk: true)
        }
        let reopened = IgngSwrCache(diskCache: disk)
        await reopened.updateSessionStamp(stamp)
        #expect(await reopened.hydrateFromDisk(key: "library", as: Int.self, scope: .userOnly,
                                               diskKey: "library", allowUserOnlyDisk: true) == nil)
    }
    await cache.endSession(next: "guest", generation: 1, removing: 1)
    #expect(await cache.currentSessionStamp() == "u1:active")
}

@Test func conditionalWaitersShareRenewedValueAndRetryChecksOwner() async throws {
    let cache = IgngSwrCache(diskCache: nil)
    await cache.put(owner: cache.owner(), key: "feed", data: 5, etag: "a")
    @Sendable func fetch() async throws -> Int {
        try await cache.fetchConditional(key: "feed", force: true) { etag in
            #expect(etag == "a")
            try await Task.sleep(for: .milliseconds(60))
            return .notModified(etag: "b")
        }
    }
    async let a = fetch()
    async let b = fetch()
    let results = try await [a, b]
    #expect(results == [5, 5])
    #expect(await cache.peek(key: "feed", as: Int.self)?.etag == "b")
    actor Count {
        var calls = 0
        func first() -> Bool { calls += 1; return calls == 1 }
    }
    let count = Count()
    let result: Int? = try? await cache.fetchConditional(key: "retry") { _ in
        if await count.first() { return .notModified(etag: nil) }
        await cache.updateSessionStamp("u2:active")
        return .modified(8, etag: nil)
    }
    #expect(result == nil)
    #expect(await cache.peek(key: "retry", as: Int.self) == nil)
}

@Test func denialOnlyConsumesMatchingUnexpiredRequest() async throws {
    let store = KeychainSessionStore(backing: InMemorySessionBacking())
    let client = IgngOAuthClient(config: .init(configuration: .init(clientID: "test", scheme: "example")), sessionStore: store)
    let pending = try #require(client.beginPendingRequest())
    let stale = try #require(URL(string: "example://auth/callback?error=access_denied&state=stale"))
    #expect(await client.handleCallbackURL(stale) == .ignored)
    #expect(store.consumePendingOAuth(state: pending.pkce.state) != nil)
    for age: Int64 in [-1, 299, 300, 301, 899, 900, 901] {
        store.savePendingOAuth(.init(state: "current", codeVerifier: "test", createdAtEpochSec: 1000))
        let accepted = store.consumePendingOAuth(state: "current", nowEpochSec: 1000 + age) != nil
        #expect(accepted == (age == 299))
    }
}

@Test func cacheConsultsHTTPIdentityBeforeQueuedActorUpdate() async throws {
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    defer { try? FileManager.default.removeItem(at: dir) }
    let disk = IgngSwrDiskCache(baseURL: dir)
    let cache = IgngSwrCache(diskCache: disk)
    let box = SessionSnapshotBox()
    let a = account(1)
    box.activate(a, bumpGeneration: false)
    cache.bind(to: box)
    let owner = await cache.owner()
    #expect(await cache.currentSessionStamp() == "u1:active")
    try await cache.putCodable(owner: owner, key: "work", data: 1, diskKey: "work")
    // Switch after the first bundle write and before the matching actor message.
    box.activate(account(2))
    #expect(await cache.peek(key: "work", as: Int.self) == nil)
    await #expect(throws: ApiError.self) {
        try await cache.putCodable(owner: owner, key: "node", data: 1, diskKey: "node")
    }
    let b = await cache.owner()
    try await cache.putCodable(owner: b, key: "work", data: 2, diskKey: "work")
    box.activate(nil)
    #expect(await cache.currentSessionStamp() == "guest")
    await cache.endSession(next: "guest", generation: box.snapshot().generation, removing: 2)
    for id in [1, 2] {
        let reopened = IgngSwrCache(diskCache: disk)
        await reopened.updateSessionStamp("u\(id):active")
        let work = await reopened.hydrateFromDisk(key: "work", as: Int.self, diskKey: "work")
        #expect(work?.data == (id == 1 ? 1 : nil))
        #expect(await reopened.hydrateFromDisk(key: "node", as: Int.self, diskKey: "node") == nil)
    }
}

@Test @MainActor func interruptedRotationNeverAuthorizesGuestRequests() async {
    let backing = FaultyBacking()
    let store = KeychainSessionStore(backing: backing)
    let a = account(1)
    #expect(store.saveOrUpdateAccount(a))
    #expect(store.beginRotation(a))
    let manager = IgngSessionManager(configuration: .init(clientID: "test", scheme: "example"),
                                     sessionStore: KeychainSessionStore(backing: backing),
                                     swrCache: .init(diskCache: nil))
    #expect(manager.authStatus == .legacyUpgradeRequired)
    #expect(manager.tokenRefresher.snapshot().accessToken == nil)
    #expect(await manager.swrCache.currentSessionStamp() == "guest")
    await manager.switchAccount(userID: 1)
    #expect(manager.tokenRefresher.snapshot().accessToken == nil)
    backing.unavailable = true
    manager.syncFromStore()
    #expect(manager.activeAccount?.userID == 1)
    guard case .error = manager.authState else {
        Issue.record("Transient Keychain outage must be distinguished from an empty vault")
        return
    }
}

@Test @MainActor func failedRemovalPreservesActiveSessionAndDoesNotTriggerLogout() async {
    let backing = FaultyBacking()
    let store = KeychainSessionStore(backing: backing)
    let a = account(1)
    #expect(store.saveOrUpdateAccount(a))
    let manager = IgngSessionManager(configuration: .init(clientID: "test", scheme: "example"),
                                     sessionStore: store, swrCache: .init(diskCache: nil))
    backing.drop = true
    await manager.signOut()
    #expect(manager.signedInUserID == a.userID)
    #expect(await manager.swrCache.currentSessionStamp() == "u1:active")
    #expect(KeychainSessionStore(backing: backing).activeAccount() == a)
    guard case .error = manager.authState else {
        Issue.record("A dropped delete must surface a sign-out error")
        return
    }
}
