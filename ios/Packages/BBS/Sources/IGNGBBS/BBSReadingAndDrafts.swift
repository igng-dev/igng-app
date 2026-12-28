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
               prior.op.postVersion == op.postVersion,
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

protocol BBSHistoryTransport: Sendable {
    func history(status: String, query: String, cursor: String?) async throws -> BBSReadingPageDTO
    func syncHistory(_ batch: BBSReadingBatch) async throws -> BBSReadingReceiptDTO
}

extension IgngHttpClient: BBSHistoryTransport {
    func history(status: String, query: String, cursor: String?) async throws -> BBSReadingPageDTO {
        try await get(
            "/bbs/me/history",
            query: ["status": status, "q": query.isEmpty ? nil : query, "cursor": cursor],
            requireAuth: true
        )
    }

    func syncHistory(_ batch: BBSReadingBatch) async throws -> BBSReadingReceiptDTO {
        try await post("/bbs/me/history/sync", body: batch)
    }
}

public actor BBSReadingSyncStore {
    private let transport: any BBSHistoryTransport
    private let defaults: UserDefaults
    private var isSyncing = false
    private var controlGeneration = UUID()
    private var controlling = false

    public init(http: IgngHttpClient, defaults: UserDefaults = .standard) {
        self.init(transport: http, defaults: defaults)
    }

    init(transport: any BBSHistoryTransport, defaults: UserDefaults) {
        self.transport = transport
        self.defaults = defaults
    }

    private func storageKey(userID: Int64?) -> String {
        userID.map { "bbs.reading.sync.u\($0)" } ?? "bbs.reading.sync.guest.v2"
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
            let page = try await transport.history(status: status, query: query, cursor: cursor)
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
        // An optional-auth fallback is not a guest visit. Reject the reverse
        // mismatch too, so state captured before logout cannot enter guest history.
        guard state?.accountId == userID.map({ "usr_\($0)" }) else { return }
        var cache = loadCache(userID: userID)
        if let state {
            guard state.epoch >= cache.epoch else { return }
            if state.epoch > cache.epoch {
                // A clear on another device invalidates all older pending reads.
                cache = BBSReadingCache(epoch: state.epoch, paused: state.paused)
                saveCache(cache, userID: userID)
            }
        }
        if cache.paused || state?.paused == true { return }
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
        if let existing, existing.postVersion == entry.postVersion {
            if existing.progressRatio > saved.progressRatio ||
                (existing.progressRatio == saved.progressRatio && saved.anchor == nil) {
                saved.progressRatio = existing.progressRatio
                saved.anchor = existing.anchor
            }
            saved.maxPercent = max(existing.maxPercent, saved.maxPercent)
            saved.completed = existing.completed || saved.completed
        }
        cache.entries = Array(([saved] + cache.entries.filter { $0.postId != entry.postId }).prefix(100))

        if let state {
            cache.epoch = state.epoch
            let iso = ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: TimeInterval(entry.visitedAtEpochMs) / 1000))
            let op = BBSReadingOp(
                action: "read",
                postId: entry.postId,
                revision: saved.revision,
                postVersion: state.postVersion,
                readAt: iso,
                percent: Int((saved.progressRatio * 100).rounded()),
                maxPercent: saved.maxPercent,
                anchor: saved.anchor,
                seconds: seconds,
                completed: saved.completed,
                visit: visit
            )
            cache = cache.enqueue(BBSPendingRead(epoch: state.epoch, op: op))
        }
        saveCache(cache, userID: userID)
    }

    public func synchronize(userID: Int64) async -> BBSReadingCache {
        guard !isSyncing, !controlling else { return loadCache(userID: userID) }
        isSyncing = true
        defer { isSyncing = false }

        let generation = controlGeneration
        let drained = await drain(userID: userID, generation: generation)
        guard generation == controlGeneration else { return loadCache(userID: userID) }
        let page = drained ? await fetchRemotePage(userID: userID) : nil
        guard generation == controlGeneration else { return loadCache(userID: userID) }
        guard let page else {
            var offlineCache = loadCache(userID: userID)
            offlineCache.offline = true
            saveCache(offlineCache, userID: userID)
            return offlineCache
        }

        let fresh = page.items.compactMap { $0.toLocalEntry() }
        var current = loadCache(userID: userID)
        guard page.epoch >= current.epoch else { return current }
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
        guard let userID, !controlling else { return false }
        controlGeneration = UUID()
        controlling = true
        defer { controlling = false }
        var cache = loadCache(userID: userID)
        guard cache.epoch >= 0 else { return false }
        let op = BBSReadingOp(action: action)
        let receipt = await send(userID: userID, epoch: cache.epoch, ops: [op])
        cache = loadCache(userID: userID)
        if let receipt, receipt.epoch >= cache.epoch,
           receipt.items.contains(where: { $0.opId == op.opId && $0.status == "saved" }) {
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

    private func drain(userID: Int64, generation: UUID) async -> Bool {
        for _ in 0..<8 {
            guard generation == controlGeneration else { return false }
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
            cache = loadCache(userID: userID)
            guard generation == controlGeneration, receipt.epoch >= cache.epoch else { return false }
            cache = cache.acknowledge(batch: batch, result: receipt)
            saveCache(cache, userID: userID)
        }
        return true
    }

    private func send(userID: Int64, epoch: Int, ops: [BBSReadingOp]) async -> BBSReadingReceiptDTO? {
        do {
            let receipt = try await transport.syncHistory(
                BBSReadingBatch(accountId: "usr_\(userID)", epoch: epoch, items: ops)
            )
            let allAcked = ops.allSatisfy { op in receipt.items.contains { $0.opId == op.opId } }
            return allAcked ? receipt : nil
        } catch {
            return nil
        }
    }
}

/// Accumulate only time when Markdown intersects the foreground viewport.
/// The first layout alone never advances an existing locator.
struct BBSReadingVisit {
    private var started: TimeInterval?
    private var elapsed: TimeInterval = 0
    private var firstTop: CGFloat?
    private var furthest = 0
    private var reachedEnd = false
    private var endVisibleSince: TimeInterval?

    mutating func observe(frame: CGRect, height: CGFloat, active: Bool, now: TimeInterval) {
        if let started { elapsed += max(0, now - started) }
        // A temporary placeholder during layout can fit on screen for one frame.
        // Confirm that the end stayed visible before recording completion.
        if let endVisibleSince, now - endVisibleSince >= 0.5 {
            reachedEnd = true
            furthest = 100
        }
        started = nil
        guard active, height > 0, frame.height > 0, frame.minY < height, frame.maxY > 0 else {
            endVisibleSince = nil
            return
        }
        started = now
        if firstTop == nil { firstTop = frame.minY }
        if frame.maxY <= height {
            if endVisibleSince == nil { endVisibleSince = now }
            return
        }
        endVisibleSince = nil
        if frame.minY < (firstTop ?? frame.minY) - 1 {
            furthest = max(furthest, min(99, Int((height - frame.minY) / frame.height * 100)))
        }
    }

    mutating func finish(previous: BBSReadingProgressDTO?, now: TimeInterval) -> BBSReadingProgressDTO? {
        observe(frame: .zero, height: 0, active: false, now: now)
        defer { self = Self() }
        guard elapsed >= 1 else { return nil }
        let prior = previous?.percent ?? 0
        let percent = max(prior, furthest)
        return .init(percent: percent, maxPercent: max(percent, previous?.maxPercent ?? 0),
                     anchor: percent == prior ? previous?.anchor : nil,
                     seconds: min(Int(elapsed), 180), completed: reachedEnd || previous?.completed == true)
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
    public var authorLimited: Bool?
    public var limitedUploads: Bool?
    public var privateUploads: Bool?
    public var updatedAt: Date
    private(set) var editRevision: UUID?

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
        authorLimited: Bool? = nil,
        limitedUploads: Bool? = nil,
        privateUploads: Bool? = nil,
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
        self.authorLimited = authorLimited
        self.limitedUploads = limitedUploads
        self.privateUploads = privateUploads
        self.updatedAt = updatedAt
    }

    public var isEmpty: Bool {
        remotePostId == nil && summary.isEmpty && tags.isEmpty && coverMediaId == nil &&
        commentsEnabled && visibility == "public" && columnId == nil &&
        title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    func sameEdits(as other: Self) -> Bool {
        var copy = self
        copy.updatedAt = other.updatedAt
        copy.editRevision = other.editRevision
        copy.remotePostId = other.remotePostId
        copy.expectedVersion = other.expectedVersion
        return copy == other
    }

    mutating func markEdited() {
        editRevision = UUID()
        updatedAt = Date()
    }

    /// Creation does not support cover or comment settings. Persist the link
    /// before the versioned PATCH, so a retry never creates a second draft.
    @MainActor
    func saveRemote(
        create: (BBSCreateCreatorPostRequest) async throws -> BBSCreatorPostDetailDTO,
        update: (String, BBSUpdateCreatorPostRequest) async throws -> BBSCreatorPostDetailDTO,
        linked: (BBSCreatorPostDetailDTO) -> Void
    ) async throws -> BBSCreatorPostDetailDTO {
        guard let categoryId else { throw DraftError.missingCategory }
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        var target = remotePostId
        var version = expectedVersion
        if target == nil {
            let created = try await create(.init(
                categoryId: categoryId, title: trimmed, content: content,
                summary: summary.isEmpty ? nil : summary, tags: tags,
                visibility: visibility, columnId: columnId, saveAsDraft: true, authorLimited: authorLimited
            ))
            guard !created.id.isEmpty else { throw DraftError.invalidResponse }
            target = created.id
            version = created.workspaceVersion
            linked(created)
        }
        guard let target, let version else { throw DraftError.invalidResponse }
        let result = try await update(target, .init(
            expectedVersion: version, coverMediaId: coverMediaId, commentsEnabled: commentsEnabled,
            title: trimmed, content: content, summary: summary.isEmpty ? nil : summary,
            tags: tags, format: "markdown", categoryId: categoryId, columnId: columnId, visibility: visibility,
            authorLimited: authorLimited
        ))
        guard result.id == target, result.workspaceVersion >= version else { throw DraftError.invalidResponse }
        linked(result)
        guard result.commentsEnabled == commentsEnabled,
              coverMediaId == nil || (result.draft?.coverMediaId ?? result.coverMediaId) == coverMediaId
        else { throw DraftError.invalidResponse }
        return result
    }

    enum DraftError: Error { case missingCategory, invalidResponse }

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
        reload()
        var updated = draft
        let prior = self.draft(id: draft.id)
        if let prior, prior.sameEdits(as: draft) {
            updated = prior
            updated.remotePostId = draft.remotePostId
            updated.expectedVersion = draft.expectedVersion
        } else {
            updated.markEdited()
        }
        // A reopened editor can still hold the pre-create snapshot when
        // another instance receives the link or PATCH acknowledgement.
        if let prior, let post = prior.remotePostId {
            guard draft.remotePostId == nil || draft.remotePostId == post else { return }
            updated.remotePostId = post
            if let version = prior.expectedVersion, (updated.expectedVersion ?? -1) < version {
                updated.expectedVersion = version
            }
        }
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

    /// Re-read after the GET. A pending save or a second window may have
    /// updated this draft while the editor was loading.
    func localForReload(id: String, detail: BBSCreatorPostDetailDTO) -> BBSLocalDraft? {
        reload()
        if let local = draft(id: id), local.remotePostId == detail.id { return local }
        return draft(remotePostId: detail.id)
    }

    /// A late acknowledgement updates the remote base only. Never restore
    /// the submitted text over newer edits or resurrect a discarded draft.
    func link(_ detail: BBSCreatorPostDetailDTO, to id: String) {
        reload()
        guard let i = drafts.firstIndex(where: { $0.id == id }),
              drafts[i].remotePostId == nil || drafts[i].remotePostId == detail.id,
              (drafts[i].expectedVersion ?? 0) <= detail.workspaceVersion else { return }
        drafts[i].remotePostId = detail.id
        drafts[i].expectedVersion = detail.workspaceVersion
        persist()
    }

    func deleteSubmitted(_ revision: BBSLocalDraft) -> Bool {
        reload()
        guard let saved = draft(id: revision.id), saved.editRevision == revision.editRevision,
              saved.sameEdits(as: revision), saved.remotePostId == revision.remotePostId,
              saved.expectedVersion == revision.expectedVersion else { return false }
        delete(id: revision.id)
        return true
    }

    public func draft(id: String) -> BBSLocalDraft? {
        drafts.first { $0.id == id }
    }

    public func draft(remotePostId: String) -> BBSLocalDraft? {
        drafts.first { $0.remotePostId == remotePostId }
    }

    public func delete(id: String) {
        reload()
        drafts.removeAll { $0.id == id }
        persist()
    }

    private func persist() {
        if let data = try? JSONEncoder().encode(drafts) {
            defaults.set(data, forKey: storageKey)
        }
    }
}
