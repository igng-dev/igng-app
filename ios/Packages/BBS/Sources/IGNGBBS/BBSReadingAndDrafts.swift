import Foundation
import IGNGCore
import Observation

// MARK: - Reading Sync Models & Logic (matching Android ReadingRepository.kt)

public struct BBSPendingRead: Codable, Equatable, Sendable {
    public let epoch: Int
    public var op: BBSReadingOp
    public var sent: Bool

    public init(epoch: Int, op: BBSReadingOp, sent: Bool = false) {
        self.epoch = epoch
        self.op = op
        self.sent = sent
    }
}

public struct BBSReadingConflict: Codable, Equatable, Identifiable, Sendable {
    public let local: BBSLocalReadingEntry
    public let remote: BBSReadingProgressDTO
    public var id: String { local.postId }

    public init(local: BBSLocalReadingEntry, remote: BBSReadingProgressDTO) {
        self.local = local
        self.remote = remote
    }
}

public struct BBSReadingCache: Codable, Equatable, Sendable {
    public var epoch: Int
    public var paused: Bool
    public var entries: [BBSLocalReadingEntry]
    public var queue: [BBSPendingRead]
    public var conflicts: [BBSReadingConflict]
    public var message: String?
    public var syncedAtMs: Int64
    public var offline: Bool
    public var acknowledged: [String: Int]

    public init(
        epoch: Int = -1,
        paused: Bool = false,
        entries: [BBSLocalReadingEntry] = [],
        queue: [BBSPendingRead] = [],
        conflicts: [BBSReadingConflict] = [],
        message: String? = nil,
        syncedAtMs: Int64 = 0,
        offline: Bool = false,
        acknowledged: [String: Int] = [:]
    ) {
        self.epoch = epoch; self.paused = paused; self.entries = entries
        self.queue = queue; self.conflicts = conflicts; self.message = message
        self.syncedAtMs = syncedAtMs; self.offline = offline; self.acknowledged = acknowledged
    }

    /// Merges un-sent `read` ops for the same post on the same day within 180s active reading cap.
    public func enqueue(_ item: BBSPendingRead) -> BBSReadingCache {
        var next = self
        let op = item.op
        if op.action == "read",
           let priorIndex = next.queue.lastIndex(where: { $0.op.postId == op.postId }) {
            let prior = next.queue[priorIndex]
            let sameDay = prior.op.readAt?.prefix(10) == op.readAt?.prefix(10)
            if prior.op.action == "read", !prior.sent, prior.epoch == item.epoch,
               prior.op.seconds + op.seconds <= 180, sameDay {
                let merged = BBSReadingOp(
                    action: op.action,
                    opId: op.opId,
                    postId: op.postId,
                    revision: op.revision,
                    postVersion: op.postVersion,
                    readAt: op.readAt,
                    percent: op.percent,
                    maxPercent: max(op.maxPercent, prior.op.maxPercent),
                    anchor: op.anchor,
                    seconds: prior.op.seconds + op.seconds,
                    completed: op.completed || prior.op.completed,
                    visit: op.visit || prior.op.visit
                )
                next.queue.remove(at: priorIndex)
                next.queue.append(BBSPendingRead(epoch: item.epoch, op: merged, sent: false))
                return next
            }
        }
        next.queue.append(item)
        return next
    }

    /// Returns up to 20 operations without mixing `remove` with writes so privacy deletes are never blocked.
    public func nextBatch() -> [BBSPendingRead] {
        guard let first = queue.first else { return [] }
        if first.op.postId == nil { return [first] }
        var seen = Set<String>()
        var ready: [BBSPendingRead] = []
        for item in queue {
            guard item.epoch == first.epoch, let postId = item.op.postId else { break }
            if seen.insert(postId).inserted {
                ready.append(item)
            }
        }
        let removals = ready.filter { $0.op.action == "remove" }
        return Array((removals.isEmpty ? ready : removals).prefix(20))
    }

    public func acknowledge(batch: [BBSPendingRead], result: BBSReadingReceiptDTO) -> BBSReadingCache {
        var next = self
        next.paused = result.paused
        next.epoch = result.epoch
        next.offline = false
        for request in batch {
            let op = request.op
            guard let reply = result.items.first(where: { $0.opId == op.opId }) else { continue }
            next.queue.removeAll { $0.op.opId == op.opId }
            if request.epoch != result.epoch {
                next.entries = []
                next.acknowledged = [:]
                next.conflicts = []
                next.queue = next.queue.filter { $0.epoch == result.epoch }
                continue
            }
            guard let postId = op.postId else { continue }
            if reply.status == "saved" || reply.status == "duplicate" {
                let pending = next.queue.contains { $0.op.postId == postId }
                if op.action == "read" {
                    next.acknowledged[postId] = reply.revision
                } else {
                    next.acknowledged.removeValue(forKey: postId)
                }
                next.entries = next.entries.map { entry in
                    guard entry.postId == postId else { return entry }
                    var updated = entry
                    updated.revision = reply.revision
                    if !pending, let remoteCompleted = reply.progress?.completed {
                        updated.completed = remoteCompleted
                    }
                    return updated
                }
                next.queue = next.queue.map { queued in
                    guard queued.op.postId == postId && !queued.sent else { return queued }
                    var copy = queued
                    copy.op.revision = reply.revision
                    return copy
                }
            } else {
                let local = next.entries.first { $0.postId == postId }
                let removing = op.action == "remove" || next.queue.contains { $0.op.postId == postId && $0.op.action == "remove" }
                next.entries.removeAll { $0.postId == postId }
                next.queue.removeAll { $0.op.postId == postId }
                next.conflicts.removeAll { $0.local.postId == postId }
                if reply.status == "conflict", op.action == "read", let local,
                   let remote = reply.progress, remote.postVersion == op.postVersion {
                    next.conflicts.append(BBSReadingConflict(local: local, remote: remote))
                }
                if removing {
                    next.message = "部分记录已变化，未移除，请刷新后重试"
                } else if reply.status == "invalid" {
                    next.message = "有记录未能同步，请刷新后重试"
                }
            }
        }
        return next
    }
}

public actor BBSReadingSyncStore {
    private let http: IgngHttpClient
    private let defaults: UserDefaults
    private var isSyncing = false

    public init(http: IgngHttpClient, defaults: UserDefaults = .standard) {
        self.http = http
        self.defaults = defaults
    }

    private func storageKey(userID: Int64?) -> String {
        userID.map { "bbs.reading.sync.u\($0)" } ?? "bbs.reading.sync.guest"
    }

    public func loadCache(userID: Int64?) -> BBSReadingCache {
        guard let data = defaults.data(forKey: storageKey(userID: userID)),
              let decoded = try? JSONDecoder().decode(BBSReadingCache.self, from: data) else {
            return BBSReadingCache()
        }
        return decoded
    }

    private func saveCache(_ cache: BBSReadingCache, userID: Int64?) {
        if let data = try? JSONEncoder().encode(cache) {
            defaults.set(data, forKey: storageKey(userID: userID))
        }
    }

    public func fetchRemotePage(userID: Int64, status: String = "all", query: String = "", cursor: String? = nil) async -> BBSReadingPageDTO? {
        do {
            let page: BBSReadingPageDTO = try await http.get(
                "/bbs/me/history",
                query: ["status": status, "q": query.isEmpty ? nil : query, "cursor": cursor],
                requireAuth: true
            )
            return page.accountId == "usr_\(userID)" ? page : nil
        } catch {
            return nil
        }
    }

    public func record(
        userID: Int64?,
        state: BBSReadingStateDTO?,
        entry: BBSLocalReadingEntry,
        seconds: Int,
        visit: Bool
    ) {
        if let userID, let state, state.accountId != "usr_\(userID)" { return }
        var cache = loadCache(userID: userID)
        if cache.paused || state?.paused == true { return }
        if let state, cache.epoch > state.epoch { return }
        if cache.conflicts.contains(where: { $0.local.postId == entry.postId }) { return }
        if cache.queue.contains(where: { $0.op.action == "remove" && $0.op.postId == entry.postId }) { return }

        let existing = cache.entries.first { $0.postId == entry.postId }
        let trustedRevision: Int
        if let existing, existing.postVersion == entry.postVersion, existing.revision == cache.acknowledged[entry.postId] {
            trustedRevision = existing.revision
        } else {
            trustedRevision = 0
        }
        var saved = entry
        saved.revision = max(trustedRevision, entry.revision)
        cache.entries = Array(([saved] + cache.entries.filter { $0.postId != entry.postId }).prefix(100))

        if let userID, let state {
            cache.epoch = state.epoch
            let iso = ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: TimeInterval(entry.visitedAtEpochMs) / 1000))
            let op = BBSReadingOp(
                action: "read",
                postId: entry.postId,
                revision: saved.revision,
                postVersion: state.postVersion,
                readAt: iso,
                percent: Int((entry.progressRatio * 100).rounded()),
                maxPercent: entry.maxPercent,
                anchor: entry.anchor,
                seconds: seconds,
                completed: entry.completed,
                visit: visit
            )
            cache = cache.enqueue(BBSPendingRead(epoch: state.epoch, op: op))
            saveCache(cache, userID: userID)
        } else {
            saveCache(cache, userID: nil)
        }
    }

    public func synchronize(userID: Int64) async -> BBSReadingCache {
        guard !isSyncing else { return loadCache(userID: userID) }
        isSyncing = true
        defer { isSyncing = false }

        let drained = await drain(userID: userID)
        guard drained, let page = await fetchRemotePage(userID: userID) else {
            var offlineCache = loadCache(userID: userID)
            offlineCache.offline = true
            saveCache(offlineCache, userID: userID)
            return offlineCache
        }

        let fresh = page.items.compactMap { $0.toLocalEntry() }
        var current = loadCache(userID: userID)
        let pending = current.queue.filter { $0.epoch == page.epoch }
        let pendingIds = Set(pending.compactMap { $0.op.postId })
        let keptLocal = current.entries.filter { pendingIds.contains($0.postId) }
        var mergedEntries: [BBSLocalReadingEntry] = []
        var seen = Set<String>()
        for item in keptLocal + fresh.filter({ !pendingIds.contains($0.postId) }) {
            if seen.insert(item.postId).inserted {
                mergedEntries.append(item)
            }
        }
        current.epoch = page.epoch
        current.paused = page.paused || pending.contains { $0.op.action == "pause" }
        current.acknowledged = current.acknowledged.filter { id, revision in
            mergedEntries.contains { $0.postId == id && $0.revision == revision }
        }
        current.queue = pending
        current.entries = mergedEntries
        current.offline = false
        current.syncedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        current.conflicts = current.conflicts.filter { conflict in
            fresh.contains { $0.postId == conflict.local.postId && $0.revision == conflict.remote.revision }
        }
        saveCache(current, userID: userID)
        return current
    }

    public func remove(userID: Int64?, entry: BBSLocalReadingEntry) -> BBSReadingCache {
        var cache = loadCache(userID: userID)
        cache.entries.removeAll { $0.postId == entry.postId }
        cache.conflicts.removeAll { $0.local.postId == entry.postId }
        cache.queue.removeAll { $0.op.postId == entry.postId && !$0.sent }
        if userID != nil {
            cache.queue.append(BBSPendingRead(
                epoch: cache.epoch,
                op: BBSReadingOp(action: "remove", postId: entry.postId, revision: entry.revision)
            ))
        }
        cache.message = nil
        saveCache(cache, userID: userID)
        return cache
    }

    public func control(userID: Int64?, action: String) async -> Bool {
        if userID == nil {
            var cache = loadCache(userID: nil)
            if action == "pause" { cache.paused = true }
            if action == "resume" { cache.paused = false }
            if action == "clear" { cache.entries = [] }
            saveCache(cache, userID: nil)
            return true
        }
        guard let userID else { return false }
        var cache = loadCache(userID: userID)
        guard cache.epoch >= 0 else { return false }
        let op = BBSReadingOp(action: action)
        if let receipt = await send(userID: userID, epoch: cache.epoch, ops: [op]),
           receipt.items.first?.status == "saved" {
            cache.epoch = receipt.epoch
            cache.paused = receipt.paused
            cache.queue = []
            cache.entries = []
            cache.acknowledged = [:]
            cache.conflicts = []
            cache.message = nil
            saveCache(cache, userID: userID)
            return true
        }
        if action == "pause" {
            cache.paused = true
            cache.queue = [BBSPendingRead(epoch: cache.epoch, op: op)]
            cache.offline = true
            saveCache(cache, userID: userID)
            return true
        }
        return false
    }

    public func resolve(userID: Int64, conflict: BBSReadingConflict, keepLocal: Bool) {
        var cache = loadCache(userID: userID)
        cache.conflicts.removeAll { $0.local.postId == conflict.local.postId }
        if keepLocal {
            let row = conflict.local
            cache = cache.enqueue(BBSPendingRead(
                epoch: cache.epoch,
                op: BBSReadingOp(
                    action: "read",
                    postId: row.postId,
                    revision: conflict.remote.revision,
                    postVersion: row.postVersion,
                    readAt: ISO8601DateFormatter().string(from: Date()),
                    percent: Int((row.progressRatio * 100).rounded()),
                    maxPercent: row.maxPercent,
                    anchor: row.anchor
                )
            ))
        }
        saveCache(cache, userID: userID)
    }

    private func drain(userID: Int64) async -> Bool {
        for _ in 0..<8 {
            var cache = loadCache(userID: userID)
            let batch = cache.nextBatch()
            if batch.isEmpty { return true }
            let batchIDs = Set(batch.map { $0.op.opId })
            cache.queue = cache.queue.map { item in
                guard batchIDs.contains(item.op.opId) else { return item }
                var copy = item
                copy.sent = true
                return copy
            }
            saveCache(cache, userID: userID)
            guard let receipt = await send(userID: userID, epoch: batch[0].epoch, ops: batch.map(\.op)) else {
                return false
            }
            cache = loadCache(userID: userID).acknowledge(batch: batch, result: receipt)
            saveCache(cache, userID: userID)
        }
        return true
    }

    private func send(userID: Int64, epoch: Int, ops: [BBSReadingOp]) async -> BBSReadingReceiptDTO? {
        do {
            let receipt: BBSReadingReceiptDTO = try await http.post(
                "/bbs/me/history/sync",
                body: BBSReadingBatch(accountId: "usr_\(userID)", epoch: epoch, items: ops)
            )
            let allAcked = ops.allSatisfy { op in receipt.items.contains { $0.opId == op.opId } }
            return allAcked ? receipt : nil
        } catch {
            return nil
        }
    }
}

// MARK: - Local Draft Persistence

public struct BBSLocalDraft: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public var remotePostId: String?
    public var expectedVersion: Int?
    public var title: String
    public var content: String
    public var summary: String
    public var tags: [String]
    public var categoryId: String?
    public var columnId: String?
    public var coverMediaId: String?
    public var commentsEnabled: Bool
    public var visibility: String
    public var updatedAt: Date

    public init(
        id: String = UUID().uuidString,
        remotePostId: String? = nil,
        expectedVersion: Int? = nil,
        title: String = "",
        content: String = "",
        summary: String = "",
        tags: [String] = [],
        categoryId: String? = nil,
        columnId: String? = nil,
        coverMediaId: String? = nil,
        commentsEnabled: Bool = true,
        visibility: String = "public",
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.remotePostId = remotePostId
        self.expectedVersion = expectedVersion
        self.title = title
        self.content = content
        self.summary = summary
        self.tags = tags
        self.categoryId = categoryId
        self.columnId = columnId
        self.coverMediaId = coverMediaId
        self.commentsEnabled = commentsEnabled
        self.visibility = visibility
        self.updatedAt = updatedAt
    }

    public var isEmpty: Bool {
        title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

@MainActor
@Observable
public final class BBSDraftStore {
    private let defaults: UserDefaults
    private let storageKey: String
    public private(set) var drafts: [BBSLocalDraft] = []

    public init(userID: Int64?, defaults: UserDefaults = .standard) {
        storageKey = "bbs.local.drafts.v1." + (userID.map(String.init) ?? "guest")
        self.defaults = defaults
        reload()
    }

    public func reload() {
        guard let data = defaults.data(forKey: storageKey),
              let decoded = try? JSONDecoder().decode([BBSLocalDraft].self, from: data) else {
            drafts = []
            return
        }
        drafts = decoded.sorted { $0.updatedAt > $1.updatedAt }
    }

    public func save(_ draft: BBSLocalDraft) {
        var updated = draft
        updated.updatedAt = Date()
        if updated.isEmpty {
            delete(id: updated.id)
            return
        }
        if let idx = drafts.firstIndex(where: { $0.id == updated.id }) {
            drafts[idx] = updated
        } else {
            drafts.insert(updated, at: 0)
        }
        drafts.sort { $0.updatedAt > $1.updatedAt }
        persist()
    }

    public func draft(id: String) -> BBSLocalDraft? {
        drafts.first { $0.id == id }
    }

    public func draft(remotePostId: String) -> BBSLocalDraft? {
        drafts.first { $0.remotePostId == remotePostId }
    }

    public func delete(id: String) {
        drafts.removeAll { $0.id == id }
        persist()
    }

    private func persist() {
        if let data = try? JSONEncoder().encode(drafts) {
            defaults.set(data, forKey: storageKey)
        }
    }
}
