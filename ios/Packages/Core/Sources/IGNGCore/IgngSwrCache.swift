import Foundation
import os

public enum IgngCacheScope: String, Sendable {
    case `public`
    case sessionAware
    case userOnly
}

public struct IgngFreshnessPolicy: Equatable, Sendable {
    public let freshTTL: TimeInterval

    public init(freshTTL: TimeInterval) {
        self.freshTTL = freshTTL
    }

    /// T1: live metrics, server status, chat streams, inbox, comments.
    public static let realtime = Self(freshTTL: 15)
    /// T2: feeds, columns, creator dashboards, tickets, player resources.
    public static let standard = Self(freshTTL: 60)
    /// T3: article details, profiles, passports, stats, medals.
    public static let detail = Self(freshTTL: 180)
    /// T4: wiki catalogs, rules, server directory, hot tags.
    public static let `static` = Self(freshTTL: 900)
}

public struct IgngCacheEntry<T: Sendable>: Sendable {
    public let data: T
    public let fetchedAt: Date
    public let scope: IgngCacheScope
    public let sessionStamp: String
    public let tags: Set<String>
    public let isFromDisk: Bool
    public let isDirty: Bool
    public let etag: String?

    public init(
        data: T,
        fetchedAt: Date,
        scope: IgngCacheScope,
        sessionStamp: String,
        tags: Set<String> = [],
        isFromDisk: Bool = false,
        isDirty: Bool = false,
        etag: String? = nil
    ) {
        self.data = data
        self.fetchedAt = fetchedAt
        self.scope = scope
        self.sessionStamp = sessionStamp
        self.tags = tags
        self.isFromDisk = isFromDisk
        self.isDirty = isDirty
        self.etag = etag
    }

    public func isFresh(now: Date = Date(), policy: IgngFreshnessPolicy) -> Bool {
        guard !isDirty, fetchedAt <= now else { return false }
        return now.timeIntervalSince(fetchedAt) < policy.freshTTL
    }
}

public enum IgngConditionalFetchResult<T: Sendable>: Sendable {
    case modified(T, etag: String?)
    case notModified(etag: String?)
}

private struct DiskCacheEnvelope: Codable, Sendable {
    let fetchedAtMs: Int64
    let etag: String?
    let payload: Data
}

/// Atomic disk JSON cache used by `IgngSwrCache` inside app `Caches/IGNGSwrCache`.
public actor IgngSwrDiskCache {
    private let rootDirectory: URL
    private let fileManager = FileManager.default

    public init(directoryName: String = "IGNGSwrCache", baseURL: URL? = nil) {
        let base = baseURL ?? FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        self.rootDirectory = base.appendingPathComponent(directoryName, isDirectory: true)
        try? fileManager.createDirectory(at: rootDirectory, withIntermediateDirectories: true)
    }

    private func fileURL(for key: String) -> URL {
        let safe = key.map { char -> Character in
            char.isLetter || char.isNumber || char == "_" || char == "-" || char == "." ? char : "_"
        }
        return rootDirectory.appendingPathComponent(String(safe) + ".json")
    }

    public func write<T: Encodable & Sendable>(key: String, value: T, fetchedAt: Date, etag: String?) {
        guard let payload = try? JSONEncoder().encode(value) else { return }
        let envelope = DiskCacheEnvelope(
            fetchedAtMs: Int64(fetchedAt.timeIntervalSince1970 * 1000),
            etag: etag,
            payload: payload
        )
        guard let data = try? JSONEncoder().encode(envelope) else { return }
        try? fileManager.createDirectory(at: rootDirectory, withIntermediateDirectories: true)
        try? data.write(to: fileURL(for: key), options: [.atomic])
    }

    public func read<T: Decodable & Sendable>(key: String, as type: T.Type) -> (value: T, fetchedAt: Date, etag: String?)? {
        guard let data = try? Data(contentsOf: fileURL(for: key)),
              let envelope = try? JSONDecoder().decode(DiskCacheEnvelope.self, from: data),
              let value = try? JSONDecoder().decode(T.self, from: envelope.payload) else {
            return nil
        }
        return (value, Date(timeIntervalSince1970: TimeInterval(envelope.fetchedAtMs) / 1000), envelope.etag)
    }

    public func touch(key: String, fetchedAt: Date, etag: String?) {
        let url = fileURL(for: key)
        guard let data = try? Data(contentsOf: url),
              let existing = try? JSONDecoder().decode(DiskCacheEnvelope.self, from: data) else {
            return
        }
        let updated = DiskCacheEnvelope(
            fetchedAtMs: Int64(fetchedAt.timeIntervalSince1970 * 1000),
            etag: etag ?? existing.etag,
            payload: existing.payload
        )
        if let encoded = try? JSONEncoder().encode(updated) {
            try? encoded.write(to: url, options: [.atomic])
        }
    }

    public func delete(key: String) {
        try? fileManager.removeItem(at: fileURL(for: key))
    }

    public func deleteByPrefix(_ prefix: String) {
        guard let items = try? fileManager.contentsOfDirectory(at: rootDirectory, includingPropertiesForKeys: nil) else {
            return
        }
        for url in items where url.lastPathComponent.hasPrefix(prefix) {
            try? fileManager.removeItem(at: url)
        }
    }

    public func clearAll() {
        guard let items = try? fileManager.contentsOfDirectory(at: rootDirectory, includingPropertiesForKeys: nil) else {
            return
        }
        for url in items {
            try? fileManager.removeItem(at: url)
        }
    }

    public func sizeBytes() -> Int64 {
        guard let items = try? fileManager.contentsOfDirectory(
            at: rootDirectory,
            includingPropertiesForKeys: [.fileSizeKey]
        ) else {
            return 0
        }
        return items.reduce(0) { sum, url in
            let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            return sum + Int64(size)
        }
    }
}

/// Thread-safe Stale-While-Revalidate memory + optional disk cache with TTL tiers,
/// scope isolation, ETag `304 Not Modified` renewal, soft tag invalidation, and single-flight
/// deduplication.
public actor IgngSwrCache {
    private static let publicStamp = "__public__"
    private static let defaultStamp = "guest"

    private struct StoredEntry: Sendable {
        let value: any Sendable
        var fetchedAt: Date
        let scope: IgngCacheScope
        let sessionStamp: String
        var tags: Set<String>
        var isFromDisk: Bool
        var isDirty: Bool
        var etag: String?
        var lastAccessOrder: UInt64
    }

    private let diskCache: IgngSwrDiskCache?
    private let maxEntries: Int
    private let clock: @Sendable () -> Date

    private var entries: [String: StoredEntry] = [:]
    private var accessCounter: UInt64 = 0
    private var sessionStamp: String = IgngSwrCache.defaultStamp
    public struct Owner: Equatable, Sendable {
        fileprivate let stamp: String
        fileprivate let generation: UInt64
    }

    private var generation: UInt64 = 0
    private var managerGeneration = -1
    private var lastEndedGeneration = -1
    private nonisolated let session = OSAllocatedUnfairLock<SessionSnapshotBox?>(initialState: nil)

    nonisolated func bind(to box: SessionSnapshotBox) {
        session.withLock { $0 = box }
    }

    // The main actor can change credentials before its cache message runs. Consult
    // the same snapshot used by HTTP at every scoped read and commit, even at launch.
    public func owner() -> Owner {
        if let snapshot = session.withLock({ $0?.snapshot() }), snapshot.generation > managerGeneration {
            let stamp = snapshot.userID.map { "u\($0):active" } ?? Self.defaultStamp
            updateSessionStamp(stamp, generation: snapshot.generation)
        }
        return Owner(stamp: sessionStamp, generation: generation)
    }

    private var inFlight: [String: Task<Result<any Sendable, Error>, Never>] = [:]
    private var tagInvalidatedAt: [String: Date] = [:]
    private var rateLimitBackoffUntil: Date = .distantPast

    public init(
        diskCache: IgngSwrDiskCache? = IgngSwrDiskCache(),
        maxEntries: Int = 200,
        clock: @escaping @Sendable () -> Date = { Date() }
    ) {
        self.diskCache = diskCache
        self.maxEntries = max(16, maxEntries)
        self.clock = clock
    }

    public func currentSessionStamp() -> String { owner().stamp }

    public func updateSessionStamp(_ newStamp: String, generation newGeneration: Int? = nil) {
        if let newGeneration {
            guard newGeneration > managerGeneration else { return }
            managerGeneration = newGeneration
        }
        let normalized = newStamp.trimmingCharacters(in: .whitespacesAndNewlines)
        let target = normalized.isEmpty ? Self.defaultStamp : normalized
        guard newGeneration != nil || sessionStamp != target else { return }
        generation &+= 1
        sessionStamp = target
        entries = entries.filter { _, entry in entry.scope == .public }
    }

    public func peek<T: Sendable>(
        key: String,
        as type: T.Type = T.self,
        scope: IgngCacheScope = .sessionAware
    ) -> IgngCacheEntry<T>? {
        let current = owner()
        guard var entry = entries[key],
              isValid(entry, scope: scope, currentStamp: current.stamp),
              let typed = entry.value as? T else {
            return nil
        }
        accessCounter += 1
        entry.lastAccessOrder = accessCounter
        entries[key] = entry
        return IgngCacheEntry(
            data: typed,
            fetchedAt: entry.fetchedAt,
            scope: entry.scope,
            sessionStamp: entry.sessionStamp,
            tags: entry.tags,
            isFromDisk: entry.isFromDisk,
            isDirty: entry.isDirty,
            etag: entry.etag
        )
    }

    public func put<T: Sendable>(
        owner expected: Owner,
        key: String,
        data: T,
        scope: IgngCacheScope = .sessionAware,
        tags: Set<String> = [],
        fetchedAt: Date? = nil,
        etag: String? = nil
    ) {
        guard scope == .public || expected == owner() else { return }
        let timestamp = fetchedAt ?? clock()
        let stamp = scope == .public ? Self.publicStamp : sessionStamp
        accessCounter += 1
        entries[key] = StoredEntry(
            value: data,
            fetchedAt: timestamp,
            scope: scope,
            sessionStamp: stamp,
            tags: tags,
            isFromDisk: false,
            isDirty: false,
            etag: etag,
            lastAccessOrder: accessCounter
        )
        evictOverflowIfNeeded()
    }

    public func putCodable<T: Codable & Sendable>(
        owner expected: Owner,
        key: String,
        data: T,
        scope: IgngCacheScope = .sessionAware,
        tags: Set<String> = [],
        fetchedAt: Date? = nil,
        etag: String? = nil,
        diskKey: String? = nil,
        allowUserOnlyDisk: Bool = false
    ) async throws {
        try validate(expected, scope: scope)
        let timestamp = fetchedAt ?? clock()
        put(owner: expected, key: key, data: data, scope: scope, tags: tags, fetchedAt: timestamp, etag: etag)
        if let diskKey, let diskCache, canUseDisk(scope: scope, allowUserOnlyDisk: allowUserOnlyDisk, stamp: expected.stamp) {
            await diskCache.write(key: scopedDiskKey(diskKey, scope: scope, stamp: expected.stamp), value: data, fetchedAt: timestamp, etag: etag)
            try validate(expected, scope: scope)
        }
    }

    public func hydrateFromDisk<T: Codable & Sendable>(
        key: String,
        as type: T.Type = T.self,
        scope: IgngCacheScope = .sessionAware,
        tags: Set<String> = [],
        diskKey: String,
        allowUserOnlyDisk: Bool = false
    ) async -> IgngCacheEntry<T>? {
        if let mem = peek(key: key, as: type, scope: scope) {
            return mem
        }
        let expected = owner()
        let stampAtStart = expected.stamp
        guard let diskCache, canUseDisk(scope: scope, allowUserOnlyDisk: allowUserOnlyDisk, stamp: stampAtStart) else {
            return nil
        }
        guard let loaded = await diskCache.read(key: scopedDiskKey(diskKey, scope: scope, stamp: stampAtStart), as: type) else {
            return nil
        }
        guard scope == .public || owner() == expected else { return nil }
        if let current = peek(key: key, as: type, scope: scope) { return current }
        let dirtyByTag = tags.contains { tag in
            guard let invalidated = tagInvalidatedAt[tag] else { return false }
            return invalidated >= loaded.fetchedAt
        }
        accessCounter += 1
        let effectiveStamp = scope == .public ? Self.publicStamp : stampAtStart
        entries[key] = StoredEntry(
            value: loaded.value,
            fetchedAt: loaded.fetchedAt,
            scope: scope,
            sessionStamp: effectiveStamp,
            tags: tags,
            isFromDisk: true,
            isDirty: dirtyByTag,
            etag: loaded.etag,
            lastAccessOrder: accessCounter
        )
        evictOverflowIfNeeded()
        return IgngCacheEntry(
            data: loaded.value,
            fetchedAt: loaded.fetchedAt,
            scope: scope,
            sessionStamp: effectiveStamp,
            tags: tags,
            isFromDisk: true,
            isDirty: dirtyByTag,
            etag: loaded.etag
        )
    }

    public func fetch<T: Codable & Sendable>(
        key: String,
        scope: IgngCacheScope = .sessionAware,
        policy: IgngFreshnessPolicy = .standard,
        tags: Set<String> = [],
        force: Bool = false,
        diskKey: String? = nil,
        allowUserOnlyDisk: Bool = false,
        fetcher: @escaping @Sendable () async throws -> T
    ) async throws -> T {
        try await fetchConditional(
            key: key,
            scope: scope,
            policy: policy,
            tags: tags,
            force: force,
            diskKey: diskKey,
            allowUserOnlyDisk: allowUserOnlyDisk
        ) { _ in
            let value = try await fetcher()
            return .modified(value, etag: nil)
        }
    }

    public func fetchConditional<T: Codable & Sendable>(
        key: String,
        scope: IgngCacheScope = .sessionAware,
        policy: IgngFreshnessPolicy = .standard,
        tags: Set<String> = [],
        force: Bool = false,
        diskKey: String? = nil,
        allowUserOnlyDisk: Bool = false,
        fetcher: @escaping @Sendable (String?) async throws -> IgngConditionalFetchResult<T>
    ) async throws -> T {
        let expected = owner()
        let existing = peek(key: key, as: T.self, scope: scope)
        if !force, let existing, existing.isFresh(now: clock(), policy: policy) {
            return existing.data
        }
        // Share the resolved body, including an unconditional retry and the commit.
        let flightKey = "\(key)|\(scope.rawValue)|\(scope == .public ? 0 : expected.generation)"
        let task: Task<Result<any Sendable, Error>, Never>
        if let active = inFlight[flightKey] {
            task = active
        } else {
            task = Task {
                defer { inFlight.removeValue(forKey: flightKey) }
                do {
                    var result = try await fetcher(existing?.etag)
                    try validate(expected, scope: scope)
                    if case .notModified = result, existing == nil {
                        result = try await fetcher(nil)
                    }
                    let value: T
                    let etag: String?
                    switch result {
                    case .modified(let body, let tag):
                        (value, etag) = (body, tag)
                    case .notModified(let tag):
                        guard let existing else {
                            throw ApiError(statusCode: 304, errorCode: "client.cache_miss_on_304")
                        }
                        (value, etag) = (existing.data, tag ?? existing.etag)
                    }
                    try await putCodable(
                        owner: expected, key: key, data: value, scope: scope,
                        tags: tags.isEmpty ? existing?.tags ?? [] : tags, etag: etag,
                        diskKey: diskKey, allowUserOnlyDisk: allowUserOnlyDisk
                    )
                    return .success(value)
                } catch {
                    if (error as? ApiError)?.isRateLimited == true { recordRateLimited() }
                    return .failure(error)
                }
            }
            inFlight[flightKey] = task
        }
        let result = await task.value
        try validate(expected, scope: scope)
        guard let value = try result.get() as? T else {
            throw ApiError(statusCode: 500, errorCode: "client.cache_type_mismatch")
        }
        return value
    }

    private func validate(_ expected: Owner, scope: IgngCacheScope) throws {
        guard scope == .public || owner() == expected else {
            throw ApiError(statusCode: 409, errorCode: "client.session_changed")
        }
    }

    public func markStale(tags: String...) {
        guard !tags.isEmpty else { return }
        let now = clock()
        let tagSet = Set(tags)
        for tag in tagSet { tagInvalidatedAt[tag] = now }
        for (key, var entry) in entries where !entry.isDirty && !entry.tags.isDisjoint(with: tagSet) {
            entry.isDirty = true
            entries[key] = entry
        }
    }

    public func markKeyStale(_ key: String) {
        guard var entry = entries[key] else { return }
        entry.isDirty = true
        entries[key] = entry
    }

    public func patch<T: Sendable>(owner expected: Owner, key: String, as type: T.Type = T.self, transform: (T) -> T) {
        guard expected == owner(), let entry = entries[key], let current = entry.value as? T else { return }
        let updated = transform(current)
        entries[key] = StoredEntry(
            value: updated,
            fetchedAt: entry.fetchedAt,
            scope: entry.scope,
            sessionStamp: entry.sessionStamp,
            tags: entry.tags,
            isFromDisk: entry.isFromDisk,
            isDirty: entry.isDirty,
            etag: nil,
            lastAccessOrder: entry.lastAccessOrder
        )
    }

    public func evict(key: String) {
        entries.removeValue(forKey: key)
    }

    /// Remove the values themselves on access revocation. Dirty entries are still readable.
    public func evict(tag: String, matching: Set<String> = []) {
        entries = entries.filter { entry in
            !entry.value.tags.contains(tag) || (!matching.isEmpty && entry.value.tags.isDisjoint(with: matching))
        }
    }

    public func recordRateLimited(backoffSeconds: TimeInterval = 60) {
        rateLimitBackoffUntil = max(rateLimitBackoffUntil, clock().addingTimeInterval(backoffSeconds))
    }

    public func isPrefetchAllowed() -> Bool {
        clock() >= rateLimitBackoffUntil
    }

    public func clearAll() async {
        entries.removeAll()
        tagInvalidatedAt.removeAll()
        await diskCache?.clearAll()
    }

    func endSession(next: String, generation: Int, removing userID: Int64?) async {
        // A read may already have observed this generation through the binding.
        _ = owner()
        guard generation >= managerGeneration, generation > lastEndedGeneration else { return }
        lastEndedGeneration = generation
        updateSessionStamp(next, generation: generation)
        let prefix = userID.map { "s_u\($0)_" } ?? "s_"
        await diskCache?.deleteByPrefix(prefix)
    }

    public func clearSessionDiskCache() async {
        await diskCache?.deleteByPrefix("s_")
    }

    public func clearUserDiskCache(userID: Int64) async {
        await diskCache?.deleteByPrefix("s_u\(userID)_")
    }

    public func diskSizeBytes() async -> Int64 {
        await diskCache?.sizeBytes() ?? 0
    }

    private func isValid(_ entry: StoredEntry, scope: IgngCacheScope, currentStamp: String) -> Bool {
        guard scope == entry.scope else { return false }
        if scope == .public { return true }
        return entry.sessionStamp == currentStamp
    }

    private func canUseDisk(scope: IgngCacheScope, allowUserOnlyDisk: Bool, stamp: String) -> Bool {
        switch scope {
        case .public: return true
        case .sessionAware: return true
        case .userOnly: return allowUserOnlyDisk && stamp != Self.defaultStamp
        }
    }

    private func scopedDiskKey(_ key: String, scope: IgngCacheScope, stamp: String) -> String {
        switch scope {
        case .public:
            return "p_\(key)"
        case .sessionAware, .userOnly:
            let bucket = stamp.split(separator: ":").first.map(String.init) ?? Self.defaultStamp
            return "s_\(bucket)_\(key)"
        }
    }

    private func evictOverflowIfNeeded() {
        guard entries.count > maxEntries else { return }
        let overflow = entries.count - maxEntries
        let victimKeys = entries.sorted { $0.value.lastAccessOrder < $1.value.lastAccessOrder }
            .prefix(overflow)
            .map(\.key)
        for key in victimKeys {
            entries.removeValue(forKey: key)
        }
    }
}
