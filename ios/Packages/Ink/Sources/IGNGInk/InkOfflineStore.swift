import Foundation
import CryptoKit
import ImageIO
import IGNGCore
import Network
import Observation

/// A replaceable cache, separate from explicit offline downloads. A current IMAGE
/// decision is required before this loader is attached to a cover view.
actor InkCoverCache {
    private let directory: URL
    private let isCurrent: @MainActor @Sendable () -> Bool
    private var writesBeforeTrim = 0
    private let limit = 64 * 1024 * 1024

    init(ownerID: Int64?, root: URL? = nil, isCurrent: @escaping @MainActor @Sendable () -> Bool = { true }) {
        let base = root ?? FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        directory = base.appendingPathComponent("IGNGInkCovers", isDirectory: true)
            .appendingPathComponent(ownerID.map(String.init) ?? "guest", isDirectory: true)
        self.isCurrent = isCurrent
    }

    static func allowsReuse(_ url: URL, workID: Int?, delivery: InkMediaDeliveryDTO?) -> Bool {
        guard let workID, delivery?.display == "IMAGE", delivery?.warningChallenge == nil,
              let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let items = components.queryItems,
              let mediaURL = InkSiteEndpoints.production.workMediaURL(workID: workID, mediaID: url.lastPathComponent),
              url.absoluteString.split(separator: "?").first.map(String.init) == mediaURL.absoluteString,
              !items.contains(where: { $0.name == "display" || $0.name == "offline" }) else { return false }
        if let raw = delivery?.url?.nilIfBlank,
           InkSiteEndpoints.production.resolveMediaURL(raw, workID: workID) != url { return false }
        return ["v", "g", "a"].allSatisfy { name in
            let matches = items.filter { $0.name == name }
            return matches.count == 1 && (Int64(matches[0].value ?? "") ?? -1) >= 0
        }
    }

    func load(url: URL, client: IgngHttpClient) async throws -> (data: Data, state: String?) {
        guard await isCurrent() else { throw CancellationError() }
        let file = directory.appendingPathComponent(InkOfflineMediaKeys.variant(url.absoluteString))
        if let data = try? Data(contentsOf: file, options: .mappedIfSafe), valid(data) {
            try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
            return (data, "IMAGE")
        }
        let result = try await client.mediaResponse(url: url)
        guard await isCurrent() else { throw CancellationError() }
        if result.state == "IMAGE", result.challenge == nil, result.data.count <= limit, valid(result.data) {
            try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try? result.data.write(to: file, options: .atomic)
            writesBeforeTrim -= 1
            if writesBeforeTrim <= 0 { trim(); writesBeforeTrim = 12 }
        }
        return (result.data, result.state)
    }

    private func valid(_ data: Data) -> Bool {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return false }
        return CGImageSourceGetCount(source) > 0 && CGImageSourceGetStatus(source) == .statusComplete
    }

    private func trim() {
        let files = (try? FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: [.contentModificationDateKey, .fileSizeKey]
        )) ?? []
        let entries = files.compactMap { file -> (URL, Date, Int)? in
            guard let info = try? file.resourceValues(forKeys: [.contentModificationDateKey, .fileSizeKey]) else { return nil }
            return (file, info.contentModificationDate ?? .distantPast, info.fileSize ?? 0)
        }
        var size = 0
        for (file, _, bytes) in entries.sorted(by: { $0.1 > $1.1 }) {
            size += bytes
            if size > limit { try? FileManager.default.removeItem(at: file) }
        }
    }
}

// MARK: - Offline Manifest & Queue Models

public struct InkOfflineNodeRecord: Codable, Equatable, Sendable {
    public var nodeID: String
    public var title: String
    public var editionVersion: Int
    public var mediaIDs: [String]
    public var byteSize: Int64
    public var downloadedAtMs: Int64
    public var complete: Bool

    public init(
        nodeID: String,
        title: String = "",
        editionVersion: Int = 1,
        mediaIDs: [String] = [],
        byteSize: Int64 = 0,
        downloadedAtMs: Int64 = 0,
        complete: Bool = false
    ) {
        self.nodeID = nodeID
        self.title = title
        self.editionVersion = editionVersion
        self.mediaIDs = mediaIDs
        self.byteSize = byteSize
        self.downloadedAtMs = downloadedAtMs
        self.complete = complete
    }
}

public struct InkOfflineWorkManifest: Codable, Equatable, Sendable {
    public var workID: Int
    public var type: String
    public var title: String
    public var authorName: String
    public var visibility: String
    public var downloadedByUserID: Int64?
    public var editionVersion: Int
    public var revisionID: Int
    public var coverURL: String?
    public var coverMediaID: String?
    public var supplementalMediaIDs: [String]
    public var totalReadableCount: Int
    public var latestKnownEditionVersion: Int
    public var latestKnownNodeCount: Int
    public var latestDownloadableNodeIDs: [String]?
    public var nodes: [String: InkOfflineNodeRecord]
    public var updatedAtMs: Int64

    public var isGallery: Bool { type == "GALLERY" }

    public func completedNodeIDs() -> Set<String> {
        Set(nodes.values.filter(\.complete).map(\.nodeID))
    }

    public func allReferencedMediaIDs() -> Set<String> {
        var ids = Set<String>()
        if let c = coverMediaID?.nilIfBlank { ids.insert(c) }
        for s in supplementalMediaIDs where !s.isEmpty { ids.insert(s) }
        for rec in nodes.values {
            for m in rec.mediaIDs where !m.isEmpty { ids.insert(m) }
        }
        return ids
    }

    public func hasAvailableUpdate() -> Bool {
        if let latestDownloadableNodeIDs {
            return latestDownloadableNodeIDs.contains { nodes[$0]?.complete != true }
        }
        let editionAdvanced = latestKnownEditionVersion > 0 && latestKnownEditionVersion > editionVersion
        let completedCount = completedNodeIDs().count
        let countAdvanced = latestKnownNodeCount > 0 &&
            (latestKnownNodeCount > totalReadableCount || latestKnownNodeCount > completedCount)
        return editionAdvanced || countAdvanced
    }

    public init(
        workID: Int,
        type: String = "MANUSCRIPT",
        title: String = "",
        authorName: String = "",
        visibility: String = "PUBLIC",
        downloadedByUserID: Int64? = nil,
        editionVersion: Int = 1,
        revisionID: Int = 1,
        coverURL: String? = nil,
        coverMediaID: String? = nil,
        supplementalMediaIDs: [String] = [],
        totalReadableCount: Int = 0,
        latestKnownEditionVersion: Int = 0,
        latestKnownNodeCount: Int = 0,
        nodes: [String: InkOfflineNodeRecord] = [:],
        updatedAtMs: Int64 = 0
    ) {
        self.workID = workID
        self.type = type
        self.title = title
        self.authorName = authorName
        self.visibility = visibility
        self.downloadedByUserID = downloadedByUserID
        self.editionVersion = editionVersion
        self.revisionID = revisionID
        self.coverURL = coverURL
        self.coverMediaID = coverMediaID
        self.supplementalMediaIDs = supplementalMediaIDs
        self.totalReadableCount = totalReadableCount
        self.latestKnownEditionVersion = latestKnownEditionVersion
        self.latestKnownNodeCount = latestKnownNodeCount
        self.nodes = nodes
        self.updatedAtMs = updatedAtMs
    }
}

public struct InkOfflineWorkSummary: Codable, Equatable, Identifiable, Sendable {
    public var workID: Int
    public var type: String
    public var title: String
    public var authorName: String
    public var visibility: String
    public var downloadedByUserID: Int64?
    public var coverURL: String?
    public var coverMediaID: String?
    public var editionVersion: Int
    public var downloadedNodeCount: Int
    public var totalReadableCount: Int
    public var totalBytes: Int64
    public var hasUpdate: Bool
    public var updatedAtMs: Int64

    public var id: Int { workID }
    public var isGallery: Bool { type == "GALLERY" }

    public init(
        workID: Int,
        type: String = "MANUSCRIPT",
        title: String = "",
        authorName: String = "",
        visibility: String = "PUBLIC",
        downloadedByUserID: Int64? = nil,
        coverURL: String? = nil,
        coverMediaID: String? = nil,
        editionVersion: Int = 1,
        downloadedNodeCount: Int = 0,
        totalReadableCount: Int = 0,
        totalBytes: Int64 = 0,
        hasUpdate: Bool = false,
        updatedAtMs: Int64 = 0
    ) {
        self.workID = workID
        self.type = type
        self.title = title
        self.authorName = authorName
        self.visibility = visibility
        self.downloadedByUserID = downloadedByUserID
        self.coverURL = coverURL
        self.coverMediaID = coverMediaID
        self.editionVersion = editionVersion
        self.downloadedNodeCount = downloadedNodeCount
        self.totalReadableCount = totalReadableCount
        self.totalBytes = totalBytes
        self.hasUpdate = hasUpdate
        self.updatedAtMs = updatedAtMs
    }
}

public struct InkOfflineCatalog: Codable, Equatable, Sendable {
    public var version: Int
    public var works: [Int: InkOfflineWorkSummary]

    public init(version: Int = 1, works: [Int: InkOfflineWorkSummary] = [:]) {
        self.version = version
        self.works = works
    }
}

public enum InkDownloadStatus: String, Codable, Equatable, Sendable {
    case queued = "QUEUED"
    case preparing = "PREPARING"
    case downloading = "DOWNLOADING"
    case paused = "PAUSED"
    case waitingWifi = "WAITING_WIFI"
    case completed = "COMPLETED"
    case partialFailed = "PARTIAL_FAILED"
    case canceled = "CANCELED"
}

public struct InkDownloadTaskState: Codable, Equatable, Identifiable, Sendable {
    public var workID: Int
    public var workTitle: String
    public var workType: String
    public var status: InkDownloadStatus
    public var targetNodeIDs: [String]
    public var completedNodeIDs: [String]
    public var failedNodeIDs: [String]
    public var skippedNodeIDs: [String]
    public var completedMediaCount: Int
    public var totalMediaCount: Int
    public var downloadedBytes: Int64
    public var allowMeteredOnce: Bool
    public var errorMessage: String?
    public var updatedAtMs: Int64

    public var id: Int { workID }

    public var isActive: Bool {
        status == .queued || status == .preparing || status == .downloading || status == .waitingWifi
    }

    public var isTerminal: Bool {
        status == .completed || status == .canceled
    }

    public var totalTargetCount: Int { targetNodeIDs.count }
    public var doneCount: Int { completedNodeIDs.count + skippedNodeIDs.count }

    public var progressFraction: Double {
        if status == .completed { return 1.0 }
        guard totalTargetCount > 0 else { return 0.0 }
        if totalMediaCount > 0 {
            let chWeight = Double(doneCount) / Double(totalTargetCount)
            let mediaWeight = Double(completedMediaCount) / Double(totalMediaCount)
            return min(1.0, max(0.0, chWeight * 0.4 + mediaWeight * 0.6))
        }
        return min(1.0, max(0.0, Double(doneCount) / Double(totalTargetCount)))
    }

    public init(
        workID: Int,
        workTitle: String = "",
        workType: String = "MANUSCRIPT",
        status: InkDownloadStatus = .queued,
        targetNodeIDs: [String] = [],
        completedNodeIDs: [String] = [],
        failedNodeIDs: [String] = [],
        skippedNodeIDs: [String] = [],
        completedMediaCount: Int = 0,
        totalMediaCount: Int = 0,
        downloadedBytes: Int64 = 0,
        allowMeteredOnce: Bool = false,
        errorMessage: String? = nil,
        updatedAtMs: Int64 = 0
    ) {
        self.workID = workID
        self.workTitle = workTitle
        self.workType = workType
        self.status = status
        self.targetNodeIDs = targetNodeIDs
        self.completedNodeIDs = completedNodeIDs
        self.failedNodeIDs = failedNodeIDs
        self.skippedNodeIDs = skippedNodeIDs
        self.completedMediaCount = completedMediaCount
        self.totalMediaCount = totalMediaCount
        self.downloadedBytes = downloadedBytes
        self.allowMeteredOnce = allowMeteredOnce
        self.errorMessage = errorMessage
        self.updatedAtMs = updatedAtMs
    }
}

public struct InkDownloadQueueSnapshot: Codable, Equatable, Sendable {
    public var version: Int
    public var tasks: [InkDownloadTaskState]

    public init(version: Int = 1, tasks: [InkDownloadTaskState] = []) {
        self.version = version
        self.tasks = tasks
    }
}

extension InkWorkDetailDTO {
    /// Gallery directory counters describe inline blocks, not the IMAGE children of a FOLDER.
    var comicPageCounts: [String: Int] {
        guard isGallery else { return [:] }
        var result = [String: Int]()
        for node in nodes where node.kind == "IMAGE" {
            result[node.parentID?.nilIfBlank ?? node.id, default: 0] += 1
        }
        for node in nodes where result[node.id] == nil && (node.imageCount ?? 0) > 0 {
            result[node.id] = node.imageCount
        }
        return result
    }

    func undownloadedNodeIDs(excluding completed: Set<String>) -> [String] {
        readableDirectoryNodes().map(\.id).filter { !completed.contains($0) && canDownload($0) }
    }
}

public struct InkOfflineDownloadEstimate: Equatable, Sendable {
    public let selectedCount: Int
    public let toDownloadCount: Int
    public let alreadyDownloadedCount: Int
    public let skippedBannedCount: Int
    public let estimatedImageCount: Int
    public let estimatedBytes: Int64

    public static func estimate(
        work: InkWorkDetailDTO,
        selectedNodeIDs: [String],
        alreadyDownloadedIDs: Set<String>,
        resolvedPages: [String: Int] = [:]
    ) -> InkOfflineDownloadEstimate {
        let pages = work.comicPageCounts.merging(resolvedPages) { _, exact in exact }
        let avgNovelBytes: Int64 = 18_000
        let avgComicPageBytes: Int64 = 280_000
        let nodeMap = Dictionary(work.nodes.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        var seen = Set<String>()
        var distinctIDs: [String] = []
        for nid in selectedNodeIDs where seen.insert(nid).inserted {
            distinctIDs.append(nid)
        }
        var toDownload = 0
        var alreadyDownloaded = 0
        var skippedBanned = 0
        var images = 0
        var bytes: Int64 = 0

        for nid in distinctIDs {
            guard let node = nodeMap[nid] else { continue }
            if !work.canDownload(nid) {
                skippedBanned += 1
                continue
            }
            if alreadyDownloadedIDs.contains(nid) {
                alreadyDownloaded += 1
                continue
            }
            toDownload += 1
            let imgCount = max(0, node.imageCount ?? 0)
            if work.isGallery {
                let effectivePages = pages[nid] ?? 0
                images += effectivePages
                bytes += Int64(effectivePages) * avgComicPageBytes
            } else {
                let chars = max(0, node.chars ?? 0)
                bytes += chars > 0 ? max(6_000, Int64(chars) * 3) : avgNovelBytes
                if imgCount > 0 {
                    images += imgCount
                    bytes += Int64(imgCount) * avgComicPageBytes
                }
            }
        }

        return InkOfflineDownloadEstimate(
            selectedCount: distinctIDs.count,
            toDownloadCount: toDownload,
            alreadyDownloadedCount: alreadyDownloaded,
            skippedBannedCount: skippedBanned,
            estimatedImageCount: images,
            estimatedBytes: bytes
        )
    }
}

// MARK: - Offline Media Keys, Validation & Synchronous File Index

public struct InkOfflineMediaTarget: Equatable, Sendable {
    public let mediaID: String
    public let primaryURL: String
    public let protectedUntil: Int64?

    public init(mediaID: String, primaryURL: String, protectedUntil: Int64? = nil) {
        self.mediaID = mediaID
        self.primaryURL = primaryURL
        self.protectedUntil = protectedUntil
    }

    // Store under the exact online variant so a disconnected reader can find it.
    var downloadURL: URL? {
        guard let protectedUntil else { return URL(string: primaryURL) }
        guard protectedUntil > Int64(Date().timeIntervalSince1970),
              var parts = URLComponents(string: primaryURL),
              parts.queryItems?.contains(where: { $0.name == "offline" }) != true else { return nil }
        parts.queryItems = (parts.queryItems ?? []) + [URLQueryItem(name: "offline", value: "1")]
        return parts.url
    }
}

public enum InkOfflineMediaKeys {
    // Distinct work, node, revision, generation and variant cannot share an offline file.
    public static func variant(_ url: String) -> String {
        SHA256.hash(data: Data(url.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    public static func normalizeMediaID(_ raw: String?) -> String? {
        guard var clean = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !clean.isEmpty else {
            return nil
        }
        if clean.hasPrefix("med_") {
            clean = String(clean.dropFirst(4))
        }
        return clean.isEmpty ? nil : clean
    }

}

public enum InkOfflineMediaCollector {
    private static func approved(workID: Int, mediaID: String?, delivery: [String: InkMediaDeliveryDTO],
                                 endpoints: InkSiteEndpoints, protectedUntil: Int64?) -> InkOfflineMediaTarget? {
        guard let id = InkOfflineMediaKeys.normalizeMediaID(mediaID),
              let image = delivery[id] ?? delivery["med_" + id],
              image.display == "IMAGE", image.warningChallenge == nil,
              protectedUntil != nil || image.permitsOffline,
              let raw = image.url, let url = endpoints.resolveMediaURLString(raw, workID: workID),
              let path = endpoints.workMediaURLString(workID: workID, mediaID: id),
              url.split(separator: "?", maxSplits: 1).first.map(String.init) == path else { return nil }
        return InkOfflineMediaTarget(mediaID: InkOfflineMediaKeys.variant(url), primaryURL: url, protectedUntil: protectedUntil)
    }

    public static func collectChapterMediaTargets(
        workID: Int,
        payload: InkNodeDetailDTO,
        endpoints: InkSiteEndpoints,
        work: InkWorkDetailDTO? = nil
    ) -> [InkOfflineMediaTarget] {
        var seen = Set<String>()
        var out: [InkOfflineMediaTarget] = []

        if let work {
            guard work.id == workID, payload.permitsDownload(in: work) else { return [] }
        } else if !payload.permitsOffline { return [] }
        func addTarget(rawMediaID: String?) {
            if let target = approved(workID: workID, mediaID: rawMediaID, delivery: payload.mediaDelivery,
                                     endpoints: endpoints, protectedUntil: work?.protectedOfflineUntil), seen.insert(target.mediaID).inserted {
                out.append(target)
            }
        }
        for page in payload.pages { addTarget(rawMediaID: page.mediaID) }
        for block in payload.node.blocks where block.type == "image" {
            addTarget(rawMediaID: block.mediaID)
        }
        return out
    }

    public static func collectSupplementalMediaTargets(
        work: InkWorkDetailDTO,
        endpoints: InkSiteEndpoints
    ) -> [InkOfflineMediaTarget] {
        var seen = Set<String>()
        var out: [InkOfflineMediaTarget] = []

        guard work.permitsOffline else { return [] }
        func addMediaID(_ raw: String?) {
            if let target = approved(workID: work.id, mediaID: raw, delivery: work.mediaDelivery,
                                     endpoints: endpoints, protectedUntil: work.protectedOfflineUntil), seen.insert(target.mediaID).inserted {
                out.append(target)
            }
        }

        for character in work.metadata.characters {
            addMediaID(character.mediaID)
            for ill in character.illustrations where !ill.locked {
                addMediaID(ill.mediaID)
            }
        }
        for lore in work.metadata.lore where !lore.locked {
            for content in lore.contents where !content.locked {
                for ill in content.illustrations where !ill.locked {
                    addMediaID(ill.mediaID)
                }
            }
        }
        return out
    }

    public static func collectCoverTarget(
        work: InkWorkDetailDTO,
        endpoints: InkSiteEndpoints
    ) -> InkOfflineMediaTarget? {
        guard work.permitsOffline else { return nil }
        guard let id = InkOfflineMediaKeys.normalizeMediaID(work.metadata.coverID) else { return nil }
        var delivery = work.mediaDelivery
        if work.hasProtectedDownload, let cover = work.coverDelivery { delivery[id] = cover }
        return approved(workID: work.id, mediaID: id, delivery: delivery,
                        endpoints: endpoints, protectedUntil: work.protectedOfflineUntil)
    }

    public static func isValidImagePayload(contentType: String? = nil, data: Data) -> Bool {
        guard !data.isEmpty else { return false }
        if let ct = contentType?.split(separator: ";").first?.trimmingCharacters(in: .whitespaces).lowercased(), !ct.isEmpty {
            if ct.hasPrefix("text/") || ct.contains("json") || ct.contains("html") || ct.contains("xml") {
                return false
            }
            if ct.hasPrefix("image/") {
                return true
            }
        }
        return looksLikeImageMagic(data)
    }

    private static func looksLikeImageMagic(_ data: Data) -> Bool {
        let bytes = [UInt8](data.prefix(16))
        guard bytes.count >= 4 else { return false }
        // JPEG
        if bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF { return true }
        // PNG
        if bytes[0] == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47 { return true }
        // GIF
        if bytes[0] == 0x47 && bytes[1] == 0x49 && bytes[2] == 0x46 && bytes[3] == 0x38 { return true }
        // BMP
        if bytes[0] == 0x42 && bytes[1] == 0x4D { return true }
        // WebP: RIFF....WEBP
        if bytes.count >= 12 &&
            bytes[0] == 0x52 && bytes[1] == 0x49 && bytes[2] == 0x46 && bytes[3] == 0x46 &&
            bytes[8] == 0x57 && bytes[9] == 0x45 && bytes[10] == 0x42 && bytes[11] == 0x50 {
            return true
        }
        // AVIF / HEIF: ....ftyp
        if bytes.count >= 8 &&
            bytes[4] == 0x66 && bytes[5] == 0x74 && bytes[6] == 0x79 && bytes[7] == 0x70 {
            return true
        }
        return false
    }
}

public final class InkOfflineMediaIndex: @unchecked Sendable {
    private let lock = NSLock()
    private var byWorkMedia: [Int: [String: URL]] = [:]
    public init() {}

    public func replaceWorkEntries(workID: Int, mediaFiles: [String: URL]) {
        lock.withLock {
            byWorkMedia[workID] = mediaFiles
        }
    }

    public func removeWork(_ workID: Int) {
        lock.withLock {
            byWorkMedia[workID] = nil
        }
    }

    public func clearAll() {
        lock.withLock {
            byWorkMedia.removeAll()
        }
    }

    public func localFileURL(workID: Int? = nil, mediaID: String? = nil, remoteURL: String? = nil) -> URL? {
        guard let workID, let remoteURL else { return nil }
        let variant = InkOfflineMediaKeys.variant(remoteURL)
        return lock.withLock {
            return byWorkMedia[workID]?[variant]
        }
    }
}

// MARK: - Persistent Offline Storage Actor

public actor InkOfflineStorage {
    public nonisolated let rootDirectory: URL
    public nonisolated let mediaIndex: InkOfflineMediaIndex
    private let ownerID: Int64?
    private let endpoints: InkSiteEndpoints
    private let fileManager = FileManager.default

    private var catalogCache: [Int: InkOfflineWorkSummary] = [:]
    private var completedByWorkCache: [Int: Set<String>] = [:]

    public init(
        rootDirectory: URL? = nil,
        ownerID: Int64? = nil,
        endpoints: InkSiteEndpoints = .production,
        mediaIndex: InkOfflineMediaIndex = InkOfflineMediaIndex()
    ) {
        if let rootDirectory {
            self.rootDirectory = rootDirectory
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            self.rootDirectory = appSupport.appendingPathComponent("IGNGInkOfflineV2", isDirectory: true)
                .appendingPathComponent(ownerID.map(String.init) ?? "guest", isDirectory: true)
        }
        self.endpoints = endpoints
        self.mediaIndex = mediaIndex
        self.ownerID = ownerID
        Self.ensureRootDirectory(self.rootDirectory)
    }

    private static func ensureRootDirectory(_ url: URL) {
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        var mutable = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? mutable.setResourceValues(values)
    }

    private func catalogFile() -> URL { rootDirectory.appendingPathComponent("catalog.json") }
    private func queueFile() -> URL { rootDirectory.appendingPathComponent("queue.json") }
    private func worksDirectory() -> URL { rootDirectory.appendingPathComponent("works", isDirectory: true) }
    private func workDirectory(_ workID: Int) -> URL { worksDirectory().appendingPathComponent("\(workID)", isDirectory: true) }
    private func manifestFile(_ workID: Int) -> URL { workDirectory(workID).appendingPathComponent("manifest.json") }
    private func workDetailFile(_ workID: Int) -> URL { workDirectory(workID).appendingPathComponent("work_detail.json") }
    private func nodesDirectory(_ workID: Int) -> URL { workDirectory(workID).appendingPathComponent("nodes", isDirectory: true) }
    private func mediaDirectory(_ workID: Int) -> URL { workDirectory(workID).appendingPathComponent("media", isDirectory: true) }

    private func nodeFile(_ workID: Int, nodeID: String) -> URL {
        nodesDirectory(workID).appendingPathComponent("\(sanitizeSegment(nodeID)).json")
    }

    private func mediaFile(_ workID: Int, mediaID: String) -> URL {
        let clean = InkOfflineMediaKeys.normalizeMediaID(mediaID) ?? sanitizeSegment(mediaID)
        return mediaDirectory(workID).appendingPathComponent("\(sanitizeSegment(clean)).img")
    }

    public func hydrateAndSweep() -> (catalog: [Int: InkOfflineWorkSummary], completed: [Int: Set<String>]) {
        Self.ensureRootDirectory(rootDirectory)
        sweepTempFiles(in: rootDirectory)
        rebuildIndexes()
        return (catalogCache, completedByWorkCache)
    }

    public func snapshot() -> (catalog: [Int: InkOfflineWorkSummary], completed: [Int: Set<String>]) {
        (catalogCache, completedByWorkCache)
    }

    public func hasWork(_ workID: Int) -> Bool {
        catalogCache[workID] != nil
    }

    public func isNodeDownloaded(workID: Int, nodeID: String) -> Bool {
        completedByWorkCache[workID]?.contains(nodeID) == true
    }

    public func downloadedNodeIDs(workID: Int) -> Set<String> {
        completedByWorkCache[workID] ?? []
    }

    public func hasValidMedia(workID: Int, mediaID: String) -> Bool {
        let url = mediaFile(workID, mediaID: mediaID)
        guard let attrs = try? fileManager.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? NSNumber else {
            return false
        }
        return size.int64Value > 0
    }

    public func availableDeviceBytes() -> Int64 {
        let values = try? rootDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeAvailableCapacityKey])
        if let important = values?.volumeAvailableCapacityForImportantUsage, important > 0 {
            return important
        }
        if let std = values?.volumeAvailableCapacity {
            return Int64(std)
        }
        return 0
    }

    public func readManifest(workID: Int) -> InkOfflineWorkManifest? {
        decodeFile(InkOfflineWorkManifest.self, at: manifestFile(workID))
    }

    // The grant is checked on download only. An existing account-scoped copy
    // remains readable even when its original grant or server edition changes.
    public func readWorkDetail(workID: Int) -> InkWorkDetailDTO? {
        guard let work = decodeFile(InkWorkDetailDTO.self, at: workDetailFile(workID)), work.id == workID else { return nil }
        guard let manifest = readManifest(workID: workID), manifest.downloadedByUserID == ownerID,
              work.protectedOfflineUntil == nil || ownerID != nil else { return nil }
        return work
    }

    /// This is only an update comparison. It must never grant access to content
    /// outside this account's completed downloads or authorize a new download.
    func matchesDownload(_ status: InkCoverResponseDTO, work: InkWorkDetailDTO) -> Bool {
        guard status.viewerID == ownerID, status.editionVersion == work.editionVersion,
              work.editionVersion > 0, status.visibility == work.visibility,
              status.limited == work.limited, status.favorite == work.favorite,
              !work.needsShelfConfirmation || status.favorite == true,
              let manifest = readManifest(workID: work.id), manifest.downloadedByUserID == ownerID,
              !manifest.completedNodeIDs().isEmpty,
              manifest.nodes.values.allSatisfy({ !$0.complete || $0.editionVersion == work.editionVersion })
        else { return false }
        let oldCover = work.coverDelivery?.url ?? work.coverURL
        if oldCover == nil, status.coverDelivery?.display == "UNAVAILABLE" { return true }
        return status.coverDelivery?.display == work.coverDelivery?.display &&
            status.coverDelivery?.warningChallenge == nil &&
            endpoints.resolveMediaURL(status.imageURL, workID: work.id) == endpoints.resolveMediaURL(oldCover, workID: work.id)
    }

    /// Full saved directory for online navigation, unlike the downloads screen
    /// where only completed chapters are navigable.
    func downloadedDetail(workID: Int) -> InkWorkDetailDTO? {
        guard let manifest = readManifest(workID: workID), !manifest.completedNodeIDs().isEmpty,
              let work = readWorkDetail(workID: workID), !work.requiresWarning,
              !work.needsShelfConfirmation || work.favorite else { return nil }
        return work
    }

    func downloadedReaderBundle(workID: Int, nodeID: String?) -> InkReaderBundleDTO? {
        guard let work = downloadedDetail(workID: workID) else { return nil }
        let target = work.resolveEpisodeNodeID(nodeID) ?? work.readableDirectoryNodes().first?.id
        guard let target, let node = downloadedNode(in: work, nodeID: target) else { return nil }
        return InkReaderBundleDTO(work: work, node: node, resolvedNodeID: target, bookmarks: [])
    }

    func downloadedNode(in work: InkWorkDetailDTO, nodeID: String) -> InkNodeDetailDTO? {
        guard work.canUseDownloadedChapter(nodeID),
              work.readableDirectoryNodes().contains(where: { $0.id == nodeID }),
              let node = readNode(workID: work.id, nodeID: nodeID),
              node.editionVersion == work.editionVersion else { return nil }
        return node
    }

    public func localReaderBundle(workID: Int, nodeID: String?) -> InkReaderBundleDTO? {
        guard var work = readWorkDetail(workID: workID),
              let manifest = readManifest(workID: workID) else { return nil }
        let completed = manifest.completedNodeIDs()
        let ids = work.readableDirectoryNodes().map(\.id).filter { completed.contains($0) }
        guard let first = ids.first else { return nil }
        let requested = work.resolveEpisodeNodeID(nodeID)
        let target = requested.flatMap { ids.contains($0) ? $0 : nil } ?? first
        guard let node = readNode(workID: workID, nodeID: target) else { return nil }
        work.readingSequence = ids
        return InkReaderBundleDTO(work: work, node: node, resolvedNodeID: target, bookmarks: [])
    }

    public func readNode(workID: Int, nodeID: String) -> InkNodeDetailDTO? {
        guard !nodeID.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        if let known = completedByWorkCache[workID] {
            guard known.contains(nodeID) else { return nil }
        } else {
            guard let manifest = readManifest(workID: workID),
                  manifest.nodes[nodeID]?.complete == true else {
                return nil
            }
        }
        guard readWorkDetail(workID: workID) != nil,
              let node = decodeFile(InkNodeDetailDTO.self, at: nodeFile(workID, nodeID: nodeID)),
              node.node.id == nodeID && !node.requiresWarning else { return nil }
        return node
    }

    @discardableResult
    public func writeMediaDataAtomic(workID: Int, mediaID: String, data: Data) throws -> URL {
        guard let cleanID = InkOfflineMediaKeys.normalizeMediaID(mediaID) else {
            throw ApiError(statusCode: 400, errorCode: "offline.invalid_media_id", serverMessage: "无效的离线图片标识")
        }
        guard InkOfflineMediaCollector.isValidImagePayload(data: data) else {
            throw ApiError(statusCode: 422, errorCode: "offline.invalid_image", serverMessage: "返回内容不是有效图片")
        }
        let target = mediaFile(workID, mediaID: cleanID)
        if !hasValidMedia(workID: workID, mediaID: cleanID) { try writeDataAtomic(data, to: target) }
        // The index gains access only after a snapshot or completed node references the file.
        return target
    }

    @discardableResult
    public func saveWorkDetailSnapshot(
        work: InkWorkDetailDTO,
        downloadedByUserID: Int64?,
        coverMediaID: String?,
        supplementalMediaIDs: [String],
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> InkOfflineWorkManifest {
        guard work.permitsOffline, ownerID == downloadedByUserID,
              !work.hasProtectedDownload || ownerID != nil else {
            throw CocoaError(.fileWriteNoPermission)
        }
        let existing = readManifest(workID: work.id)
        var snapshot = work
        if let prior = existing, !prior.completedNodeIDs().isEmpty {
            guard let saved = readWorkDetail(workID: work.id), saved.type == work.type else {
                throw CocoaError(.fileReadNoPermission)
            }
            // Keep the original cover, metadata and directory entries for every saved
            // chapter (including removed ones). Append only newly available chapters.
            snapshot = saved
            let completed = prior.completedNodeIDs()
            let currentIDs = work.readableDirectoryNodes().map(\.id)
            let retained = completed.union(currentIDs)
            let oldIDs = saved.readableDirectoryNodes().map(\.id).filter { retained.contains($0) }
            let known = Set(oldIDs)
            snapshot.readingSequence = oldIDs + currentIDs.filter { !known.contains($0) }
            var savedIDs = completed
            let byID = Dictionary(saved.nodes.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            for id in completed {
                var cursor = id
                while let parent = byID[cursor]?.parentID, savedIDs.insert(parent).inserted { cursor = parent }
            }
            for entry in saved.nodes where entry.kind == "IMAGE" && completed.contains(entry.parentID ?? "") {
                savedIDs.insert(entry.id)
            }
            snapshot.nodes = saved.nodes.filter { savedIDs.contains($0.id) } +
                work.nodes.filter { !savedIDs.contains($0.id) && !completed.contains($0.parentID ?? "") }
            snapshot.reviews = work.reviews.filter { !savedIDs.contains($0.key) }
                .merging(saved.reviews.filter { savedIDs.contains($0.key) }) { _, old in old }
            snapshot.directorySequence = snapshot.nodes.map(\.id)
            snapshot.editionVersion = work.editionVersion
            snapshot.revisionID = work.revisionID
        }
        try writeDataAtomic(IgngJSON.makeEncoder().encode(snapshot), to: workDetailFile(work.id))

        let readableCount = snapshot.readableDirectoryNodes().count
        let cleanCoverID = InkOfflineMediaKeys.normalizeMediaID(coverMediaID)
        var suppSeen = Set<String>()
        var cleanSupp: [String] = []
        for raw in supplementalMediaIDs {
            if let clean = InkOfflineMediaKeys.normalizeMediaID(raw), suppSeen.insert(clean).inserted {
                cleanSupp.append(clean)
            }
        }

        var updated = existing ?? InkOfflineWorkManifest(workID: work.id)
        updated.type = work.type
        updated.title = snapshot.title
        updated.authorName = snapshot.author.displayName
        updated.visibility = snapshot.visibility
        updated.downloadedByUserID = downloadedByUserID ?? existing?.downloadedByUserID
        updated.editionVersion = max(1, work.editionVersion)
        updated.revisionID = max(1, work.revisionID)
        if updated.completedNodeIDs().isEmpty {
            updated.coverURL = InkOfflineMediaCollector.collectCoverTarget(work: work, endpoints: endpoints)?.primaryURL
            updated.coverMediaID = cleanCoverID
            updated.supplementalMediaIDs = cleanSupp
        }
        updated.totalReadableCount = readableCount
        updated.latestDownloadableNodeIDs = work.undownloadedNodeIDs(excluding: [])
        updated.latestKnownEditionVersion = max(existing?.latestKnownEditionVersion ?? 0, work.editionVersion)
        updated.latestKnownNodeCount = max(existing?.latestKnownNodeCount ?? 0, readableCount)
        updated.updatedAtMs = nowMs

        try persistManifestAndRefreshIndexes(updated)
        return updated
    }

    @discardableResult
    public func saveCompleteNode(
        workID: Int,
        node: InkNodeDetailDTO,
        nodeTitle: String,
        mediaIDs: [String],
        authorization: InkWorkDetailDTO? = nil,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> InkOfflineWorkManifest? {
        guard let work = authorization ?? readWorkDetail(workID: workID), work.id == workID,
              !work.hasProtectedDownload || ownerID != nil, node.permitsDownload(in: work) else {
            throw CocoaError(.fileWriteNoPermission)
        }
        guard var existing = readManifest(workID: workID) else { throw CocoaError(.fileReadNoSuchFile) }
        guard existing.nodes[node.node.id]?.complete != true else { return existing }
        var seen = Set<String>()
        var cleanMediaIDs: [String] = []
        for raw in mediaIDs {
            if let clean = InkOfflineMediaKeys.normalizeMediaID(raw), seen.insert(clean).inserted {
                cleanMediaIDs.append(clean)
            }
        }
        let missing = cleanMediaIDs.filter { !hasValidMedia(workID: workID, mediaID: $0) }
        if !missing.isEmpty {
            throw ApiError(
                statusCode: 500,
                errorCode: "offline.missing_media",
                serverMessage: "离线章节图片不完整（缺少 \(missing.count) 张图片）"
            )
        }

        let targetNodeFile = nodeFile(workID, nodeID: node.node.id)
        let encodedNode = try IgngJSON.makeEncoder().encode(node)
        try writeDataAtomic(encodedNode, to: targetNodeFile)

        let nodeBytes = fileSize(targetNodeFile)
        let mediaBytes = cleanMediaIDs.reduce(Int64(0)) { $0 + fileSize(mediaFile(workID, mediaID: $1)) }
        let record = InkOfflineNodeRecord(
            nodeID: node.node.id,
            title: nodeTitle,
            editionVersion: max(existing.editionVersion, node.editionVersion),
            mediaIDs: cleanMediaIDs,
            byteSize: nodeBytes + mediaBytes,
            downloadedAtMs: nowMs,
            complete: true
        )

        existing.editionVersion = max(existing.editionVersion, node.editionVersion)
        existing.nodes[record.nodeID] = record
        existing.updatedAtMs = nowMs
        try persistManifestAndRefreshIndexes(existing)
        return existing
    }

    public func recordObservedRemoteVersion(_ work: InkWorkDetailDTO) {
        guard hasWork(work.id), var existing = readManifest(workID: work.id) else { return }
        let available = work.undownloadedNodeIDs(excluding: [])
        guard existing.latestDownloadableNodeIDs != available else { return }
        existing.latestDownloadableNodeIDs = available
        try? persistManifestAndRefreshIndexes(existing)
    }

    public func deleteNodes(workID: Int, nodeIDs: [String]) {
        let targets = Set(nodeIDs.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        guard !targets.isEmpty, var existing = readManifest(workID: workID) else { return }
        guard targets.contains(where: { existing.nodes[$0] != nil }) else { return }
        for nid in targets {
            existing.nodes.removeValue(forKey: nid)
            try? fileManager.removeItem(at: nodeFile(workID, nodeID: nid))
        }
        if !existing.nodes.values.contains(where: \.complete) {
            deleteWork(workID)
            return
        }
        existing.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        let keepNames = Set(existing.allReferencedMediaIDs().map { mediaFile(workID, mediaID: $0).lastPathComponent })
        if let files = try? fileManager.contentsOfDirectory(at: mediaDirectory(workID), includingPropertiesForKeys: nil) {
            for file in files where !keepNames.contains(file.lastPathComponent) {
                try? fileManager.removeItem(at: file)
            }
        }
        try? persistManifestAndRefreshIndexes(existing)
    }

    public func deleteWork(_ workID: Int) {
        try? fileManager.removeItem(at: workDirectory(workID))
        mediaIndex.removeWork(workID)
        catalogCache.removeValue(forKey: workID)
        completedByWorkCache.removeValue(forKey: workID)
        persistCatalog()
    }

    public func deleteAllWorks() {
        try? fileManager.removeItem(at: worksDirectory())
        mediaIndex.clearAll()
        catalogCache.removeAll()
        completedByWorkCache.removeAll()
        persistCatalog()
    }

    public func readQueueSnapshot() -> [InkDownloadTaskState] {
        decodeFile(InkDownloadQueueSnapshot.self, at: queueFile())?.tasks ?? []
    }

    public func saveQueueSnapshot(_ tasks: [InkDownloadTaskState]) {
        if let data = try? IgngJSON.makeEncoder().encode(InkDownloadQueueSnapshot(tasks: tasks)) {
            try? writeDataAtomic(data, to: queueFile())
        }
    }

    // MARK: Internal Helpers

    private func rebuildIndexes() {
        var nextCatalog: [Int: InkOfflineWorkSummary] = [:]
        var nextCompleted: [Int: Set<String>] = [:]
        mediaIndex.clearAll()

        let dirs = (try? fileManager.contentsOfDirectory(at: worksDirectory(), includingPropertiesForKeys: [.isDirectoryKey])) ?? []
        for dir in dirs {
            guard let wid = Int(dir.lastPathComponent),
                  var manifest = decodeFile(InkOfflineWorkManifest.self, at: manifestFile(wid)),
                  manifest.downloadedByUserID == ownerID else {
                continue
            }
            let verifiedNodes = manifest.nodes.filter { _, rec in
                rec.complete && fileManager.fileExists(atPath: nodeFile(wid, nodeID: rec.nodeID).path)
            }
            if verifiedNodes.count != manifest.nodes.count {
                manifest.nodes = verifiedNodes
                if let encoded = try? IgngJSON.makeEncoder().encode(manifest) {
                    try? writeDataAtomic(encoded, to: manifestFile(wid))
                }
            }
            let completed = manifest.completedNodeIDs()
            guard !completed.isEmpty || fileManager.fileExists(atPath: workDetailFile(wid).path) else {
                continue
            }
            nextCompleted[wid] = completed
            nextCatalog[wid] = buildSummary(manifest)
            indexWorkMedia(manifest)
        }

        catalogCache = nextCatalog
        completedByWorkCache = nextCompleted
        persistCatalog()
    }

    private func persistManifestAndRefreshIndexes(_ manifest: InkOfflineWorkManifest) throws {
        let data = try IgngJSON.makeEncoder().encode(manifest)
        try writeDataAtomic(data, to: manifestFile(manifest.workID))
        indexWorkMedia(manifest)
        let summary = buildSummary(manifest)
        if summary.downloadedNodeCount > 0 || fileManager.fileExists(atPath: workDetailFile(manifest.workID).path) {
            catalogCache[manifest.workID] = summary
        } else {
            catalogCache.removeValue(forKey: manifest.workID)
        }
        completedByWorkCache[manifest.workID] = manifest.completedNodeIDs()
        persistCatalog()
    }

    private func indexWorkMedia(_ manifest: InkOfflineWorkManifest) {
        let wid = manifest.workID
        var mediaFiles: [String: URL] = [:]
        for mid in manifest.allReferencedMediaIDs() {
            let file = mediaFile(wid, mediaID: mid)
            if fileSize(file) > 0 {
                mediaFiles[mid] = file
            }
        }
        guard readWorkDetail(workID: wid) != nil else {
            mediaIndex.removeWork(wid)
            return
        }
        mediaIndex.replaceWorkEntries(workID: wid, mediaFiles: mediaFiles)
    }

    private func buildSummary(_ manifest: InkOfflineWorkManifest) -> InkOfflineWorkSummary {
        let totalBytes = directorySizeBytes(workDirectory(manifest.workID))
        return InkOfflineWorkSummary(
            workID: manifest.workID,
            type: manifest.type,
            title: manifest.title,
            authorName: manifest.authorName,
            visibility: manifest.visibility,
            downloadedByUserID: manifest.downloadedByUserID,
            coverURL: manifest.coverURL,
            coverMediaID: manifest.coverMediaID,
            editionVersion: manifest.editionVersion,
            downloadedNodeCount: manifest.completedNodeIDs().count,
            totalReadableCount: max(manifest.totalReadableCount, manifest.latestKnownNodeCount),
            totalBytes: totalBytes,
            hasUpdate: manifest.hasAvailableUpdate(),
            updatedAtMs: manifest.updatedAtMs
        )
    }

    private func persistCatalog() {
        if let data = try? IgngJSON.makeEncoder().encode(InkOfflineCatalog(works: catalogCache)) {
            try? writeDataAtomic(data, to: catalogFile())
        }
    }

    private func writeDataAtomic(_ data: Data, to target: URL) throws {
        let parent = target.deletingLastPathComponent()
        try fileManager.createDirectory(at: parent, withIntermediateDirectories: true)
        let temp = parent.appendingPathComponent(".\(target.lastPathComponent).\(UUID().uuidString).tmp")
        do {
            try data.write(to: temp, options: [.atomic])
            if fileManager.fileExists(atPath: target.path) {
                _ = try fileManager.replaceItemAt(target, withItemAt: temp)
            } else {
                try fileManager.moveItem(at: temp, to: target)
            }
        } catch {
            try? fileManager.removeItem(at: temp)
            throw error
        }
    }

    private func decodeFile<T: Decodable>(_ type: T.Type, at url: URL) -> T? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? IgngJSON.makeDecoder().decode(type, from: data)
    }

    private func fileSize(_ url: URL) -> Int64 {
        guard let attrs = try? fileManager.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? NSNumber else {
            return 0
        }
        return size.int64Value
    }

    private func directorySizeBytes(_ url: URL) -> Int64 {
        guard let enumerator = fileManager.enumerator(at: url, includingPropertiesForKeys: [.fileSizeKey, .isRegularFileKey]) else {
            return 0
        }
        var total: Int64 = 0
        for case let fileURL as URL in enumerator {
            if let values = try? fileURL.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey]),
               values.isRegularFile == true,
               let sz = values.fileSize {
                total += Int64(sz)
            }
        }
        return total
    }

    private func sweepTempFiles(in root: URL) {
        guard let enumerator = fileManager.enumerator(at: root, includingPropertiesForKeys: nil) else { return }
        for case let fileURL as URL in enumerator where fileURL.lastPathComponent.hasSuffix(".tmp") {
            try? fileManager.removeItem(at: fileURL)
        }
    }

    private func sanitizeSegment(_ raw: String) -> String {
        let allowed = raw.map { ch -> Character in
            (ch.isLetter || ch.isNumber || ch == "_" || ch == "-") ? ch : "_"
        }
        let cleaned = String(allowed.prefix(80)).trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? "item" : cleaned
    }
}

// MARK: - Network Connectivity Inspector

public protocol InkNetworkInspecting: Sendable {
    func isConnected() -> Bool
    func isMetered() -> Bool
    func observeChanges(_ callback: @escaping @Sendable () -> Void)
}

public extension InkNetworkInspecting {
    func observeChanges(_ callback: @escaping @Sendable () -> Void) {}
}

public final class SystemInkNetworkInspector: InkNetworkInspecting, @unchecked Sendable {
    private let lock = NSLock()
    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: "net.igng.ink.network-inspector")
    private var connected = false
    private var notify: (@Sendable () -> Void)?

    public func observeChanges(_ callback: @escaping @Sendable () -> Void) {
        lock.withLock { notify = callback }
    }
    private var metered = false

    public init() {
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            let isConn = path.status == .satisfied
            let isExpensive = path.isExpensive || path.isConstrained || path.usesInterfaceType(.cellular)
            let notify = self.lock.withLock {
                self.connected = isConn
                self.metered = isExpensive
                return self.notify
            }
            notify?()
        }
        monitor.start(queue: queue)
    }

    deinit {
        monitor.cancel()
    }

    public func isConnected() -> Bool {
        lock.withLock { connected }
    }

    public func isMetered() -> Bool {
        lock.withLock { metered }
    }
}

// MARK: - Offline Download Queue Manager

@MainActor
@Observable
public final class InkOfflineDownloadManager {
    public static let minFreeDiskBytes: Int64 = 120 * 1024 * 1024

    public let storage: InkOfflineStorage
    public let endpoints: InkSiteEndpoints
    private let http: IgngHttpClient
    private let network: any InkNetworkInspecting
    private let wifiOnlyProvider: @MainActor () -> Bool
    private let activeUserIDProvider: @MainActor () -> Int64?

    public private(set) var catalog: [Int: InkOfflineWorkSummary] = [:]
    public private(set) var completedNodesByWork: [Int: Set<String>] = [:]
    public private(set) var tasks: [Int: InkDownloadTaskState] = [:]

    private var revisions: [Int: Int] = [:]
    private var running = false
    private var queueWrite: Task<Void, Never>?
    private var pausedWorkIDs: Set<Int> = []
    private var canceledWorkIDs: Set<Int> = []
    private let ownerID: Int64?
    private var runnerTask: Task<Void, Never>?

    public init(
        storage: InkOfflineStorage,
        endpoints: InkSiteEndpoints = .production,
        http: IgngHttpClient,
        network: any InkNetworkInspecting = SystemInkNetworkInspector(),
        wifiOnlyProvider: @escaping @MainActor () -> Bool,
        activeUserIDProvider: @escaping @MainActor () -> Int64?
    ) {
        self.storage = storage
        self.endpoints = endpoints
        self.http = http
        self.network = network
        self.wifiOnlyProvider = wifiOnlyProvider
        self.activeUserIDProvider = activeUserIDProvider
        self.ownerID = activeUserIDProvider()
        network.observeChanges { [weak self] in
            Task { @MainActor in self?.networkPolicyChanged() }
        }
    }

    public func bootstrap() async {
        let hydrated = await storage.hydrateAndSweep()
        catalog = hydrated.catalog
        completedNodesByWork = hydrated.completed

        let persisted = await storage.readQueueSnapshot()
        var restored = tasks
        // A user may enqueue, pause or cancel while the cold snapshot is loading.
        for var item in persisted where item.status != .canceled && revisions[item.workID] == nil {
            if item.status == .downloading || item.status == .preparing {
                item.status = .queued
            }
            restored[item.workID] = item
        }
        tasks = restored
        if !revisions.isEmpty { persistQueue() }
        if restored.values.contains(where: \.isActive) {
            scheduleRunner()
        }
    }

    public func refreshFromStorage() async {
        let snap = await storage.snapshot()
        catalog = snap.catalog
        completedNodesByWork = snap.completed
    }

    public func isNetworkConnected() -> Bool { network.isConnected() }
    public func isMeteredNetwork() -> Bool { network.isMetered() }

    public var hasActiveDownloads: Bool {
        tasks.values.contains(where: \.isActive)
    }

    // Legacy directories may omit IMAGE rows. Resolve only those chapters before
    // displaying a page total. Never transfer image data as part of this lookup.
    func missingComicPages(
        work: InkWorkDetailDTO, ids: [String], allowMetered: Bool = false
    ) async throws -> [String: InkNodeDetailDTO] {
        guard work.isGallery else { return [:] }
        let counts = work.comicPageCounts
        let missing = ids.filter { counts[$0] == nil && work.canDownload($0) }
        guard !missing.isEmpty else { return [:] }
        let limited = wifiOnlyProvider() && !allowMetered
        guard !limited || !network.isMetered() else { throw CancellationError() }
        return try await IgngHttpClient.$unmeteredOnly.withValue(limited) {
            var resolved = [String: InkNodeDetailDTO]()
            for start in stride(from: 0, to: missing.count, by: 20) {
                try Task.checkCancellation()
                let chunk = Array(missing.dropFirst(start).prefix(20))
                guard activeUserIDProvider() == ownerID else { throw CancellationError() }
                let batch: InkNodesBatchDTO = try await http.get(
                    "ink/works/\(work.id)/nodes", query: ["ids": chunk.joined(separator: ",")], requireAuth: false
                )
                for id in chunk {
                    guard let node = batch.nodes[id], node.node.id == id, node.permitsDownload(in: work),
                          !node.pages.isEmpty else { continue }
                    resolved[id] = node
                }
            }
            guard activeUserIDProvider() == ownerID else { throw CancellationError() }
            return resolved
        }
    }

    public func enqueueDownload(
        workID: Int,
        workTitle: String,
        workType: String,
        nodeIDs: [String],
        allowMeteredOnce: Bool = false,
        pageCount: Int = 0
    ) {
        var seen = Set<String>()
        var cleanIDs: [String] = []
        for nid in nodeIDs.map({ $0.trimmingCharacters(in: .whitespacesAndNewlines) }) where !nid.isEmpty {
            if seen.insert(nid).inserted { cleanIDs.append(nid) }
        }
        guard workID > 0, !cleanIDs.isEmpty else { return }

        revisions[workID, default: 0] += 1
        pausedWorkIDs.remove(workID)
        canceledWorkIDs.remove(workID)

        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let prev = tasks[workID]
        var mergedTargets: [String] = []
        var targetSeen = Set<String>()
        let rawTargets = (prev != nil && prev?.isTerminal == false) ? ((prev?.targetNodeIDs ?? []) + cleanIDs) : cleanIDs
        for id in rawTargets where targetSeen.insert(id).inserted {
            mergedTargets.append(id)
        }

        let keepPrevProgress = prev != nil && prev?.isTerminal == false
        let next = InkDownloadTaskState(
            workID: workID,
            workTitle: workTitle.nilIfBlank ?? prev?.workTitle ?? "作品 #\(workID)",
            workType: workType.nilIfBlank ?? prev?.workType ?? "MANUSCRIPT",
            status: .queued,
            targetNodeIDs: mergedTargets,
            completedNodeIDs: keepPrevProgress ? (prev?.completedNodeIDs ?? []) : [],
            failedNodeIDs: [],
            skippedNodeIDs: keepPrevProgress ? (prev?.skippedNodeIDs ?? []) : [],
            completedMediaCount: keepPrevProgress ? (prev?.completedMediaCount ?? 0) : 0,
            totalMediaCount: keepPrevProgress ? (prev?.totalMediaCount ?? 0) : pageCount,
            downloadedBytes: keepPrevProgress ? (prev?.downloadedBytes ?? 0) : 0,
            allowMeteredOnce: allowMeteredOnce || (prev?.allowMeteredOnce == true && prev?.isTerminal == false),
            errorMessage: nil,
            updatedAtMs: now
        )
        tasks[workID] = next
        persistQueue()
        scheduleRunner()
    }

    public func enqueueUpdateForWork(
        workID: Int,
        allowMeteredOnce: Bool = false
    ) async throws -> Int {
        let version = revisions[workID, default: 0]
        guard activeUserIDProvider() == ownerID else { throw CancellationError() }
        let detail: InkWorkDetailDTO = try await IgngHttpClient.$unmeteredOnly.withValue(wifiOnlyProvider() && !allowMeteredOnce) {
            try await http.get("ink/works/\(workID)", requireAuth: false)
        }
        guard detail.permitsOffline else {
            throw ApiError(statusCode: 403, errorCode: "ink.online_only", serverMessage: "本作品仅支持在线阅读")
        }
        let readable = detail.readableDirectoryNodes().filter { detail.canDownload($0.id) }
        let existingManifest = await storage.readManifest(workID: workID)
        guard revisions[workID, default: 0] == version, activeUserIDProvider() == ownerID else { throw CancellationError() }
        let existingNodes = existingManifest?.nodes ?? [:]
        let targets = readable.filter { existingNodes[$0.id]?.complete != true }.map(\.id)
        guard !targets.isEmpty else {
            await storage.recordObservedRemoteVersion(detail)
            await refreshFromStorage()
            return 0
        }

        enqueueDownload(
            workID: detail.id,
            workTitle: detail.title,
            workType: detail.type,
            nodeIDs: targets,
            allowMeteredOnce: allowMeteredOnce
        )
        return targets.count
    }

    public func pauseDownload(workID: Int) {
        revisions[workID, default: 0] += 1
        pausedWorkIDs.insert(workID)
        if var cur = tasks[workID], !cur.isTerminal {
            cur.status = .paused
            cur.errorMessage = nil
            cur.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
            tasks[workID] = cur
            persistQueue()
        }
    }

    public func resumeDownload(workID: Int, allowMeteredOnce: Bool = false) {
        guard var cur = tasks[workID] else { return }
        revisions[workID, default: 0] += 1
        pausedWorkIDs.remove(workID)
        canceledWorkIDs.remove(workID)
        cur.status = .queued
        cur.failedNodeIDs = []
        cur.allowMeteredOnce = allowMeteredOnce || cur.allowMeteredOnce
        cur.errorMessage = nil
        cur.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        tasks[workID] = cur
        persistQueue()
        scheduleRunner()
    }

    public func cancelDownload(workID: Int) {
        revisions[workID, default: 0] += 1
        canceledWorkIDs.insert(workID)
        pausedWorkIDs.remove(workID)
        tasks.removeValue(forKey: workID)
        persistQueue()
    }

    public func dismissTask(workID: Int) {
        guard let cur = tasks[workID], !cur.isActive else { return }
        tasks.removeValue(forKey: workID)
        persistQueue()
    }

    public func deleteOfflineWork(workID: Int) async {
        cancelDownload(workID: workID)
        await storage.deleteWork(workID)
        await refreshFromStorage()
    }

    public func deleteOfflineNodes(workID: Int, nodeIDs: [String]) async {
        guard !nodeIDs.isEmpty else { return }
        await storage.deleteNodes(workID: workID, nodeIDs: nodeIDs)
        await refreshFromStorage()
    }

    public func networkPolicyChanged() {
        if hasActiveDownloads { scheduleRunner() }
    }

    public func runPendingQueue() async {
        guard !running else { return }
        running = true
        defer { running = false }
        while !Task.isCancelled && activeUserIDProvider() == ownerID {
            let candidates = tasks.values
                .filter { $0.isActive && !pausedWorkIDs.contains($0.workID) && !canceledWorkIDs.contains($0.workID) }
                .sorted { $0.updatedAtMs < $1.updatedAtMs }
            guard let next = candidates.first(where: canTransfer) else {
                for var waiting in candidates {
                    waiting.status = .waitingWifi
                    waiting.errorMessage = network.isConnected() ? "等待连接 Wi-Fi 后继续下载" : "等待网络连接"
                    tasks[waiting.workID] = waiting
                }
                persistQueue()
                break
            }
            let version = revisions[next.workID, default: 0]
            let limited = wifiOnlyProvider() && !next.allowMeteredOnce
            await IgngHttpClient.$unmeteredOnly.withValue(limited) {
                await executeWorkTask(workID: next.workID, revision: version)
            }
            if revisions[next.workID, default: 0] == version,
               tasks[next.workID] == next, canTransfer(next) { break }
        }
    }

    private func canTransfer(_ task: InkDownloadTaskState) -> Bool {
        network.isConnected() && (!wifiOnlyProvider() || task.allowMeteredOnce || !network.isMetered())
    }

    private func scheduleRunner() {
        guard runnerTask == nil else { return }
        runnerTask = Task { [weak self] in
            guard let self else { return }
            await self.runPendingQueue()
            self.runnerTask = nil
        }
    }

    private func persistQueue() {
        let list = Array(tasks.values)
        let previous = queueWrite
        queueWrite = Task { [storage] in
            await previous?.value
            await storage.saveQueueSnapshot(list)
        }
    }

    private func executeWorkTask(workID: Int, revision: Int) async {
        guard !pausedWorkIDs.contains(workID), !canceledWorkIDs.contains(workID),
              var task = tasks[workID] else {
            return
        }
        let avail = await storage.availableDeviceBytes()
        guard !isStopped(workID, revision) else { return }
        if avail > 0 && avail < Self.minFreeDiskBytes {
            task.status = .paused
            task.errorMessage = "设备剩余存储空间不足（需预留 \(InkFormatters.formatStorageSize(Self.minFreeDiskBytes))）"
            task.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
            tasks[workID] = task
            persistQueue()
            return
        }

        task.status = .preparing
        task.errorMessage = nil
        task.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        tasks[workID] = task

        let workDetail: InkWorkDetailDTO
        do {
            workDetail = try await http.get("ink/works/\(workID)", requireAuth: false)
        } catch {
            guard !isStopped(workID, revision) else { return }
            task.status = .partialFailed
            task.failedNodeIDs = task.targetNodeIDs
            task.errorMessage = InkErrorMapper.describe(error)
            tasks[workID] = task
            persistQueue()
            return
        }

        guard !isStopped(workID, revision) else { return }
        guard workDetail.permitsOffline, workDetail.id == workID,
              !workDetail.hasProtectedDownload || ownerID != nil else {
            task.status = .partialFailed
            task.failedNodeIDs = task.targetNodeIDs
            task.errorMessage = "本作品仅支持在线阅读"
            tasks[workID] = task
            persistQueue()
            return
        }

        let hasSnapshot = !(await storage.downloadedNodeIDs(workID: workID)).isEmpty
        let coverTarget = hasSnapshot ? nil : InkOfflineMediaCollector.collectCoverTarget(work: workDetail, endpoints: endpoints)
        let suppTargets = hasSnapshot ? [] : InkOfflineMediaCollector.collectSupplementalMediaTargets(work: workDetail, endpoints: endpoints)
        var downloadedBytes = task.downloadedBytes

        do {
            for target in ([coverTarget].compactMap { $0 } + suppTargets) {
                if isStopped(workID, revision) { return }
                downloadedBytes += try await fetchAndStoreMedia(workID: workID, revision: revision, target: target)
            }
            guard !isStopped(workID, revision) else { return }
            try await storage.saveWorkDetailSnapshot(
                work: workDetail,
                downloadedByUserID: ownerID,
                coverMediaID: coverTarget?.mediaID,
                supplementalMediaIDs: suppTargets.map(\.mediaID)
            )
        } catch {
            guard !isStopped(workID, revision) else { return }
            task.status = .partialFailed
            task.failedNodeIDs = task.targetNodeIDs
            task.errorMessage = InkErrorMapper.describe(error)
            tasks[workID] = task
            persistQueue()
            return
        }
        await refreshFromStorage()

        let existingManifest = await storage.readManifest(workID: workID)
        guard !isStopped(workID, revision) else { return }
        let existingNodes = existingManifest?.nodes ?? [:]
        let nodeDirMap = Dictionary(workDetail.nodes.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })

        var completedSet = Set(task.completedNodeIDs)
        var skippedSet = Set<String>()
        var failedIDs: [String] = []
        var pendingIDs: [String] = []

        for nid in task.targetNodeIDs {
            if existingNodes[nid]?.complete == true {
                if !completedSet.contains(nid) { skippedSet.insert(nid) }
                continue
            }
            completedSet.remove(nid)
            if !workDetail.canDownload(nid) {
                failedIDs.append(nid)
                continue
            }
            pendingIDs.append(nid)
        }

        if pendingIDs.isEmpty {
            var done = tasks[workID] ?? task
            done.workTitle = workDetail.title
            done.workType = workDetail.type
            done.status = failedIDs.isEmpty ? .completed : .partialFailed
            done.completedNodeIDs = Array(completedSet)
            done.skippedNodeIDs = Array(skippedSet)
            done.failedNodeIDs = failedIDs
            done.downloadedBytes = downloadedBytes
            done.errorMessage = failedIDs.isEmpty ? nil : "部分章节已不可离线，请重新查看作品"
            done.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
            tasks[workID] = done
            persistQueue()
            return
        }

        let resolved = (try? await missingComicPages(
            work: workDetail, ids: pendingIDs, allowMetered: task.allowMeteredOnce
        )) ?? [:]
        guard !isStopped(workID, revision) else { return }
        let pages = workDetail.comicPageCounts.merging(resolved.mapValues { $0.pages.count }) { _, exact in exact }
        var completedMediaCount = completedSet.reduce(0) { $0 + (pages[$1] ?? existingNodes[$1]?.mediaIDs.count ?? 0) }
        let hasUnknownPages = workDetail.isGallery && pendingIDs.contains { pages[$0] == nil }
        let totalMediaCount = hasUnknownPages ? 0 : pendingIDs.reduce(completedMediaCount) { count, id in
            count + (workDetail.isGallery ? pages[id] ?? 0 : max(0, nodeDirMap[id]?.imageCount ?? 0))
        }

        if var active = tasks[workID] {
            active.workTitle = workDetail.title
            active.workType = workDetail.type
            active.status = .downloading
            active.completedNodeIDs = Array(completedSet)
            active.skippedNodeIDs = Array(skippedSet)
            active.totalMediaCount = totalMediaCount
            active.completedMediaCount = completedMediaCount
            active.downloadedBytes = downloadedBytes
            active.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
            tasks[workID] = active
        }

        let chunkSize = 20
        var lastError: String?
        var idx = 0
        while idx < pendingIDs.count {
            if isStopped(workID, revision) { return }
            let end = min(pendingIDs.count, idx + chunkSize)
            let chunk = Array(pendingIDs[idx..<end])
            idx = end

            var fetchedNodes: [String: InkNodeDetailDTO] = [:]
            let remaining = chunk.filter { resolved[$0] == nil }
            do {
                if !remaining.isEmpty {
                    let batch: InkNodesBatchDTO = try await http.get(
                        "ink/works/\(workID)/nodes",
                        query: ["ids": remaining.joined(separator: ",")],
                        requireAuth: false
                    )
                    fetchedNodes = batch.nodes
                }
            } catch {
                let denial = InkErrorMapper.wrap(error)
                if denial.revokesInkAccess {
                    failedIDs.append(contentsOf: chunk)
                    lastError = InkErrorMapper.describe(error)
                    continue
                }
            }

            for nid in chunk {
                if isStopped(workID, revision) { return }
                let nodePayload: InkNodeDetailDTO
                if let batched = resolved[nid] ?? fetchedNodes[nid] {
                    nodePayload = batched
                } else {
                    do {
                        nodePayload = try await http.get("ink/works/\(workID)/nodes/\(nid)", requireAuth: false)
                    } catch {
                        failedIDs.append(nid)
                        lastError = InkErrorMapper.describe(error)
                        continue
                    }
                }

                guard !isStopped(workID, revision) else { return }
                guard nodePayload.node.id == nid, nodePayload.permitsDownload(in: workDetail) else {
                    failedIDs.append(nid)
                    lastError = "章节已更新或授权已变更，请重新查看作品"
                    continue
                }
                let mediaTargets = InkOfflineMediaCollector.collectChapterMediaTargets(
                    workID: workID,
                    payload: nodePayload,
                    endpoints: endpoints,
                    work: workDetail
                )
                let expected = Set(nodePayload.pages.compactMap { InkOfflineMediaKeys.normalizeMediaID($0.mediaID) })
                guard !workDetail.isGallery || (!expected.isEmpty && expected.count == mediaTargets.count &&
                    nodePayload.pages.allSatisfy({ InkOfflineMediaKeys.normalizeMediaID($0.mediaID) != nil })) else {
                    failedIDs.append(nid)
                    lastError = "漫画页面缺失或未获离线授权"
                    continue
                }
                let pageCounts = Dictionary(grouping: nodePayload.pages, by: {
                    InkOfflineMediaKeys.normalizeMediaID($0.mediaID) ?? ""
                }).mapValues(\.count)
                var multiplicity = [String: Int]()
                for (id, count) in pageCounts where count > 1 {
                    if let raw = (nodePayload.mediaDelivery[id] ?? nodePayload.mediaDelivery["med_" + id])?.url,
                       let url = endpoints.resolveMediaURLString(raw, workID: workID) {
                        multiplicity[InkOfflineMediaKeys.variant(url)] = count
                    }
                }
                var mediaFailed = false
                for target in mediaTargets {
                    if isStopped(workID, revision) { return }
                    do {
                        let bytes = try await fetchAndStoreMedia(workID: workID, revision: revision, target: target)
                        downloadedBytes += bytes
                        completedMediaCount += multiplicity[target.mediaID] ?? 1
                        if var progress = tasks[workID], !isStopped(workID, revision) {
                            progress.completedMediaCount = completedMediaCount
                            progress.downloadedBytes = downloadedBytes
                            tasks[workID] = progress
                        }
                    } catch {
                        mediaFailed = true
                        lastError = InkErrorMapper.describe(error)
                        break
                    }
                }

                if mediaFailed {
                    failedIDs.append(nid)
                    continue
                }

                guard !isStopped(workID, revision) else { return }
                let title = nodeDirMap[nid].map(InkFormatters.displayNodeTitle)
                    ?? InkFormatters.displayNodeTitle(nodePayload.node)
                do {
                    _ = try await storage.saveCompleteNode(
                        workID: workID,
                        node: nodePayload,
                        nodeTitle: title,
                        mediaIDs: mediaTargets.map(\.mediaID),
                        authorization: workDetail
                    )
                    completedSet.insert(nid)
                } catch {
                    failedIDs.append(nid)
                    lastError = InkErrorMapper.describe(error)
                }

                guard !isStopped(workID, revision) else { return }
                if var prog = tasks[workID] {
                    prog.completedNodeIDs = Array(completedSet)
                    prog.skippedNodeIDs = Array(skippedSet)
                    prog.failedNodeIDs = failedIDs
                    prog.completedMediaCount = completedMediaCount
                    prog.totalMediaCount = totalMediaCount
                    prog.downloadedBytes = downloadedBytes
                    prog.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
                    tasks[workID] = prog
                }
            }
            guard !isStopped(workID, revision) else { return }
            await refreshFromStorage()
        }

        guard !isStopped(workID, revision), var finalTask = tasks[workID] else { return }
        finalTask.completedNodeIDs = Array(completedSet)
        finalTask.skippedNodeIDs = Array(skippedSet)
        finalTask.failedNodeIDs = failedIDs
        finalTask.completedMediaCount = completedMediaCount
        finalTask.totalMediaCount = totalMediaCount
        finalTask.downloadedBytes = downloadedBytes
        finalTask.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        if failedIDs.isEmpty {
            finalTask.status = .completed
            finalTask.errorMessage = nil
        } else {
            finalTask.status = .partialFailed
            finalTask.errorMessage = lastError ?? "有 \(failedIDs.count) 个章节下载未完成，可点击重试"
        }
        tasks[workID] = finalTask
        persistQueue()
        await refreshFromStorage()
    }

    private func fetchAndStoreMedia(workID: Int, revision: Int, target: InkOfflineMediaTarget) async throws -> Int64 {
        if target.protectedUntil == nil, await storage.hasValidMedia(workID: workID, mediaID: target.mediaID) {
            return 0
        }
        var retries = 0
        while let url = target.downloadURL, !isStopped(workID, revision) {
            do {
                let result = try await http.mediaResponse(url: url)
                guard !isStopped(workID, revision), target.downloadURL != nil else { throw CancellationError() }
                guard target.protectedUntil == nil ? result.cacheable : result.offlineAllowed else {
                    throw ApiError(statusCode: 403, errorCode: "ink.online_only", serverMessage: "该图片仅支持在线查看")
                }
                _ = try await storage.writeMediaDataAtomic(workID: workID, mediaID: target.mediaID, data: result.data)
                return Int64(result.data.count)
            } catch let error as ApiError where error.isRateLimited && retries < 2 {
                retries += 1
                try await Task.sleep(for: .seconds(max(1, error.retryAfterSeconds ?? 60)))
            }
        }
        throw CancellationError()
    }

    private func isStopped(_ workID: Int, _ revision: Int) -> Bool {
        guard let task = tasks[workID], task.isActive, revisions[workID, default: 0] == revision else { return true }
        return activeUserIDProvider() != ownerID || Task.isCancelled || !canTransfer(task)
            || (wifiOnlyProvider() && !task.allowMeteredOnce && !IgngHttpClient.unmeteredOnly)
    }
}
