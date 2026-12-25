import Foundation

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

    public func currentSessionStamp() -> String { sessionStamp }

    public func updateSessionStamp(_ newStamp: String) {
        let normalized = newStamp.trimmingCharacters(in: .whitespacesAndNewlines)
        let target = normalized.isEmpty ? Self.defaultStamp : normalized
        guard sessionStamp != target else { return }
        sessionStamp = target
        entries = entries.filter { _, entry in entry.scope == .public }
    }

    public func peek<T: Sendable>(
        key: String,
        as type: T.Type = T.self,
        scope: IgngCacheScope = .sessionAware
    ) -> IgngCacheEntry<T>? {
        guard var entry = entries[key],
              isValid(entry, scope: scope, currentStamp: sessionStamp),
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
        key: String,
        data: T,
        scope: IgngCacheScope = .sessionAware,
        tags: Set<String> = [],
        fetchedAt: Date? = nil,
        etag: String? = nil
    ) {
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
        key: String,
        data: T,
        scope: IgngCacheScope = .sessionAware,
        tags: Set<String> = [],
        fetchedAt: Date? = nil,
        etag: String? = nil,
        diskKey: String? = nil,
        allowUserOnlyDisk: Bool = false
    ) async {
        let timestamp = fetchedAt ?? clock()
        put(key: key, data: data, scope: scope, tags: tags, fetchedAt: timestamp, etag: etag)
        if let diskKey, let diskCache, canUseDisk(scope: scope, allowUserOnlyDisk: allowUserOnlyDisk, stamp: sessionStamp) {
            await diskCache.write(key: scopedDiskKey(diskKey, scope: scope, stamp: sessionStamp), value: data, fetchedAt: timestamp, etag: etag)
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
        let stampAtStart = sessionStamp
        guard let diskCache, canUseDisk(scope: scope, allowUserOnlyDisk: allowUserOnlyDisk, stamp: stampAtStart) else {
            return nil
        }
        guard let loaded = await diskCache.read(key: scopedDiskKey(diskKey, scope: scope, stamp: stampAtStart), as: type) else {
            return nil
        }
        guard scope == .public || sessionStamp == stampAtStart else { return nil }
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

    public func fetch<T: Sendable>(
        key: String,
        scope: IgngCacheScope = .sessionAware,
        policy: IgngFreshnessPolicy = .standard,
        tags: Set<String> = [],
        force: Bool = false,
        fetcher: @escaping @Sendable () async throws -> T
    ) async throws -> T {
        try await fetchConditional(
            key: key,
            scope: scope,
            policy: policy,
            tags: tags,
            force: force
        ) { _ in
            let value = try await fetcher()
            return .modified(value, etag: nil)
        }
    }

    public func fetchConditional<T: Sendable>(
        key: String,
        scope: IgngCacheScope = .sessionAware,
        policy: IgngFreshnessPolicy = .standard,
        tags: Set<String> = [],
        force: Bool = false,
        fetcher: @escaping @Sendable (String?) async throws -> IgngConditionalFetchResult<T>
    ) async throws -> T {
        let stampAtStart = sessionStamp
        let existing = peek(key: key, as: T.self, scope: scope)
        if !force, let existing, existing.isFresh(now: clock(), policy: policy) {
            return existing.data
        }
        let flightKey = scope == .public ? "\(key)|public" : "\(key)|\(stampAtStart)"
        if let active = inFlight[flightKey] {
            let result = await active.value
            if scope != .public && sessionStamp != stampAtStart {
                throw ApiError(statusCode: 409, errorCode: "client.session_changed")
            }
            return try unwrap(result, as: T.self)
        }

        let etagToSend = existing?.etag
        let task = Task<Result<any Sendable, Error>, Never> {
            do {
                let outcome = try await fetcher(etagToSend)
                return .success(outcome)
            } catch {
                return .failure(error)
            }
        }
        inFlight[flightKey] = task
        let outcomeResult = await task.value
        inFlight.removeValue(forKey: flightKey)

        guard scope == .public || sessionStamp == stampAtStart else {
            throw ApiError(statusCode: 409, errorCode: "client.session_changed")
        }

        switch outcomeResult {
        case .failure(let error):
            if let apiError = error as? ApiError, apiError.isRateLimited {
                recordRateLimited()
            }
            throw error
        case .success(let boxed):
            guard let conditional = boxed as? IgngConditionalFetchResult<T> else {
                throw ApiError(statusCode: 500, errorCode: "client.cache_type_mismatch")
            }
            switch conditional {
            case .notModified(let newETag):
                guard let preserved = existing else {
                    // Retry once unconditionally when local base disappeared.
                    let fresh = try await fetcher(nil)
                    if case .modified(let value, let etag) = fresh {
                        put(key: key, data: value, scope: scope, tags: tags, fetchedAt: clock(), etag: etag)
                        return value
                    }
                    throw ApiError(statusCode: 304, errorCode: "client.cache_miss_on_304", serverMessage: "缓存已失效，请重试")
                }
                let effectiveETag = newETag ?? preserved.etag
                put(key: key, data: preserved.data, scope: scope, tags: tags.isEmpty ? preserved.tags : tags, fetchedAt: clock(), etag: effectiveETag)
                return preserved.data
            case .modified(let value, let newETag):
                put(key: key, data: value, scope: scope, tags: tags, fetchedAt: clock(), etag: newETag)
                return value
            }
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

    public func patch<T: Sendable>(key: String, as type: T.Type = T.self, transform: (T) -> T) {
        guard let entry = entries[key], let current = entry.value as? T else { return }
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
        if scope == .public || entry.scope == .public { return true }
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

    private func unwrap<T: Sendable>(_ result: Result<any Sendable, Error>, as type: T.Type) throws -> T {
        switch result {
        case .failure(let error):
            throw error
        case .success(let boxed):
            if let conditional = boxed as? IgngConditionalFetchResult<T> {
                switch conditional {
                case .modified(let value, _): return value
                case .notModified:
                    throw ApiError(statusCode: 304, errorCode: "client.cache_miss_on_304")
                }
            }
            guard let typed = boxed as? T else {
                throw ApiError(statusCode: 500, errorCode: "client.cache_type_mismatch")
            }
            return typed
        }
    }
}
