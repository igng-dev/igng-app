import Foundation
import CryptoKit
import IGNGCore
import Network
import Observation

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
    public var forceUpdateExisting: Bool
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
        forceUpdateExisting: Bool = false,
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
        self.forceUpdateExisting = forceUpdateExisting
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
        forceRedownload: Bool = false
    ) -> InkOfflineDownloadEstimate {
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
            if !forceRedownload && alreadyDownloadedIDs.contains(nid) {
                alreadyDownloaded += 1
                continue
            }
            toDownload += 1
            let imgCount = max(0, node.imageCount ?? 0)
            if work.isGallery {
                let effectivePages = imgCount > 0 ? imgCount : 18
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
    private var expiry: [Int: Int64] = [:]
    public init() {}

    public func replaceWorkEntries(workID: Int, mediaFiles: [String: URL], protectedUntil: Int64? = nil) {
        lock.withLock {
            byWorkMedia[workID] = mediaFiles
            expiry[workID] = protectedUntil
        }
    }

    public func removeWork(_ workID: Int) {
        lock.withLock {
            byWorkMedia[workID] = nil
            expiry[workID] = nil
        }
    }

    public func clearAll() {
        lock.withLock {
            byWorkMedia.removeAll()
            expiry.removeAll()
        }
    }

    public func localFileURL(workID: Int? = nil, mediaID: String? = nil, remoteURL: String? = nil) -> URL? {
        guard let workID, let remoteURL else { return nil }
        let variant = InkOfflineMediaKeys.variant(remoteURL)
        return lock.withLock {
            if let until = expiry[workID], until <= Int64(Date().timeIntervalSince1970) { return nil }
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

    private func savedDetail(workID: Int) -> InkWorkDetailDTO? {
        guard let work = decodeFile(InkWorkDetailDTO.self, at: workDetailFile(workID)), work.id == workID else { return nil }
        if work.protectedOfflineUntil != nil {
            guard let ownerID, readManifest(workID: workID)?.downloadedByUserID == ownerID else { return nil }
        }
        return work
    }

    public func readWorkDetail(workID: Int) -> InkWorkDetailDTO? {
        guard let work = savedDetail(workID: workID), work.permitsOffline else { return nil }
        return work
    }

    public func reconcileDenial(_ error: ApiError, workID: Int, nodeIDs: [String] = []) {
        guard error.revokesInkAccess else { return }
        if nodeIDs.isEmpty || error.revokesEntireInkWork {
            deleteWork(workID)
        } else {
            deleteNodes(workID: workID, nodeIDs: nodeIDs)
        }
    }

    public func reconcileAccess(workID: Int, work: InkWorkDetailDTO) {
        // A matching fresh server grant can renew an expired copy without re-downloading it.
        let saved = savedDetail(workID: workID)
        guard saved != nil || hasWork(workID) else { return }
        guard let saved, work.id == workID, work.permitsOffline,
              saved.editionVersion == work.editionVersion, saved.revisionID == work.revisionID,
              (saved.protectedOfflineUntil != nil) == work.hasProtectedDownload, saved.visibility == work.visibility,
              saved.coverDelivery == work.coverDelivery,
              saved.coverURL == work.coverURL, saved.metadata.coverID == work.metadata.coverID,
              saved.mediaDelivery == work.mediaDelivery, saved.mediaURLs == work.mediaURLs else {
            deleteWork(workID)
            return
        }
        if saved.protectedOfflineUntil != work.protectedOfflineUntil, let manifest = readManifest(workID: workID) {
            do {
                var renewed = saved
                renewed.protectedOfflineUntil = work.protectedOfflineUntil
                renewed.favorite = work.favorite
                renewed.reviews = work.reviews
                try writeDataAtomic(IgngJSON.makeEncoder().encode(renewed), to: workDetailFile(workID))
                indexWorkMedia(manifest)
            } catch {
                deleteWork(workID)
                return
            }
        }
        let ids = readManifest(workID: workID).map { Set($0.nodes.keys) } ?? downloadedNodeIDs(workID: workID)
        let revoked = ids.filter { !work.canDownload($0) }
        if !revoked.isEmpty { deleteNodes(workID: workID, nodeIDs: Array(revoked)) }
    }

    public func reconcileNode(workID: Int, nodeID: String, node: InkNodeDetailDTO) {
        guard isNodeDownloaded(workID: workID, nodeID: nodeID) ||
                readManifest(workID: workID)?.nodes[nodeID]?.complete == true else { return }
        guard let saved = readNode(workID: workID, nodeID: nodeID), let work = readWorkDetail(workID: workID),
              node.permitsDownload(in: work), node.node.id == nodeID,
              saved.editionVersion == node.editionVersion, saved.revisionID == node.revisionID,
              saved.mediaDelivery == node.mediaDelivery, saved.mediaURLs == node.mediaURLs,
              saved.pages == node.pages else {
            deleteNodes(workID: workID, nodeIDs: [nodeID])
            return
        }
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
        guard let work = readWorkDetail(workID: workID), work.canDownload(nodeID),
              let node = decodeFile(InkNodeDetailDTO.self, at: nodeFile(workID, nodeID: nodeID)),
              node.node.id == nodeID && node.permitsDownload(in: work) else { return nil }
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
        try writeDataAtomic(data, to: target)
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
        guard work.permitsOffline,
              !work.hasProtectedDownload || (ownerID != nil && ownerID == downloadedByUserID) else {
            throw CocoaError(.fileWriteNoPermission)
        }
        let encodedWork = try IgngJSON.makeEncoder().encode(work)
        try writeDataAtomic(encodedWork, to: workDetailFile(work.id))

        let existing = readManifest(workID: work.id)
        let readableCount = work.readableDirectoryNodes().count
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
        updated.title = work.title
        updated.authorName = work.author.displayName
        updated.visibility = work.visibility
        updated.downloadedByUserID = downloadedByUserID ?? existing?.downloadedByUserID
        updated.editionVersion = max(1, work.editionVersion)
        updated.revisionID = max(1, work.revisionID)
        updated.coverURL = InkOfflineMediaCollector.collectCoverTarget(work: work, endpoints: endpoints)?.primaryURL
        updated.coverMediaID = cleanCoverID
        updated.supplementalMediaIDs = cleanSupp
        updated.totalReadableCount = readableCount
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
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> InkOfflineWorkManifest? {
        guard let work = readWorkDetail(workID: workID), node.permitsDownload(in: work) else {
            throw CocoaError(.fileWriteNoPermission)
        }
        guard var existing = readManifest(workID: workID) else { throw CocoaError(.fileReadNoSuchFile) }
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

    public func recordObservedRemoteVersion(workID: Int, editionVersion: Int, nodeCount: Int) {
        guard hasWork(workID), var existing = readManifest(workID: workID) else { return }
        let nextEdition = max(existing.latestKnownEditionVersion, editionVersion)
        let nextCount = max(existing.latestKnownNodeCount, nodeCount)
        guard nextEdition != existing.latestKnownEditionVersion || nextCount != existing.latestKnownNodeCount else {
            return
        }
        existing.latestKnownEditionVersion = nextEdition
        existing.latestKnownNodeCount = nextCount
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
                  var manifest = decodeFile(InkOfflineWorkManifest.self, at: manifestFile(wid)) else {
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
        guard let work = readWorkDetail(workID: wid) else {
            mediaIndex.removeWork(wid)
            return
        }
        mediaIndex.replaceWorkEntries(workID: wid, mediaFiles: mediaFiles, protectedUntil: work.protectedOfflineUntil)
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

    public func enqueueDownload(
        workID: Int,
        workTitle: String,
        workType: String,
        nodeIDs: [String],
        allowMeteredOnce: Bool = false,
        forceUpdateExisting: Bool = false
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

        let keepPrevProgress = prev != nil && prev?.isTerminal == false && !forceUpdateExisting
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
            totalMediaCount: keepPrevProgress ? (prev?.totalMediaCount ?? 0) : 0,
            downloadedBytes: keepPrevProgress ? (prev?.downloadedBytes ?? 0) : 0,
            allowMeteredOnce: allowMeteredOnce || (prev?.allowMeteredOnce == true && prev?.isTerminal == false),
            forceUpdateExisting: forceUpdateExisting,
            errorMessage: nil,
            updatedAtMs: now
        )
        tasks[workID] = next
        persistQueue()
        scheduleRunner()
    }

    public func enqueueUpdateForWork(
        workID: Int,
        allowMeteredOnce: Bool = false,
        includeRevisions: Bool = false
    ) async throws -> Int {
        let version = revisions[workID, default: 0]
        guard activeUserIDProvider() == ownerID else { throw CancellationError() }
        let detail: InkWorkDetailDTO
        do {
            detail = try await IgngHttpClient.$unmeteredOnly.withValue(wifiOnlyProvider() && !allowMeteredOnce) {
                try await http.get("ink/works/\(workID)", requireAuth: false)
            }
        } catch {
            await storage.reconcileDenial(InkErrorMapper.wrap(error), workID: workID)
            throw error
        }
        await storage.reconcileAccess(workID: workID, work: detail)
        guard detail.permitsOffline else {
            throw ApiError(statusCode: 403, errorCode: "ink.online_only", serverMessage: "本作品仅支持在线阅读")
        }
        let readable = detail.readableDirectoryNodes().filter { detail.canDownload($0.id) }
        let existingManifest = await storage.readManifest(workID: workID)
        guard revisions[workID, default: 0] == version, activeUserIDProvider() == ownerID else { throw CancellationError() }
        let existingNodes = existingManifest?.nodes ?? [:]
        let targets = readable.filter { node in
            guard let rec = existingNodes[node.id], rec.complete else { return true }
            return includeRevisions && detail.editionVersion > rec.editionVersion
        }.map(\.id)

        if targets.isEmpty {
            _ = try? await storage.saveWorkDetailSnapshot(
                work: detail,
                downloadedByUserID: ownerID,
                coverMediaID: InkOfflineMediaCollector.collectCoverTarget(work: detail, endpoints: endpoints)?.mediaID,
                supplementalMediaIDs: InkOfflineMediaCollector.collectSupplementalMediaTargets(work: detail, endpoints: endpoints).map(\.mediaID)
            )
            await refreshFromStorage()
            return 0
        }

        enqueueDownload(
            workID: detail.id,
            workTitle: detail.title,
            workType: detail.type,
            nodeIDs: targets,
            allowMeteredOnce: allowMeteredOnce,
            forceUpdateExisting: includeRevisions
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
            await storage.reconcileDenial(InkErrorMapper.wrap(error), workID: workID)
            guard !isStopped(workID, revision) else { return }
            task.status = .partialFailed
            task.failedNodeIDs = task.targetNodeIDs
            task.errorMessage = InkErrorMapper.describe(error)
            tasks[workID] = task
            persistQueue()
            return
        }

        guard !isStopped(workID, revision) else { return }
        await storage.reconcileAccess(workID: workID, work: workDetail)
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

        let coverTarget = InkOfflineMediaCollector.collectCoverTarget(work: workDetail, endpoints: endpoints)
        let suppTargets = InkOfflineMediaCollector.collectSupplementalMediaTargets(work: workDetail, endpoints: endpoints)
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
            if !workDetail.canDownload(nid) {
                completedSet.remove(nid)
                failedIDs.append(nid)
                continue
            }
            if let rec = existingNodes[nid], rec.complete,
               (!task.forceUpdateExisting || rec.editionVersion >= workDetail.editionVersion) {
                skippedSet.insert(nid)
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

        var completedMediaCount = 0
        var totalMediaCount = pendingIDs.reduce(0) { $0 + max(0, nodeDirMap[$1]?.imageCount ?? 0) }

        if var active = tasks[workID] {
            active.workTitle = workDetail.title
            active.workType = workDetail.type
            active.status = .downloading
            active.completedNodeIDs = Array(completedSet)
            active.skippedNodeIDs = Array(skippedSet)
            active.totalMediaCount = totalMediaCount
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
            do {
                let batch: InkNodesBatchDTO = try await http.get(
                    "ink/works/\(workID)/nodes",
                    query: ["ids": chunk.joined(separator: ",")],
                    requireAuth: false
                )
                fetchedNodes = batch.nodes
            } catch {
                let denial = InkErrorMapper.wrap(error)
                await storage.reconcileDenial(denial, workID: workID, nodeIDs: chunk)
                if denial.revokesInkAccess {
                    failedIDs.append(contentsOf: chunk)
                    lastError = InkErrorMapper.describe(error)
                    continue
                }
            }

            for nid in chunk {
                if isStopped(workID, revision) { return }
                let nodePayload: InkNodeDetailDTO
                if let batched = fetchedNodes[nid] {
                    nodePayload = batched
                } else {
                    do {
                        nodePayload = try await http.get("ink/works/\(workID)/nodes/\(nid)", requireAuth: false)
                    } catch {
                        await storage.reconcileDenial(InkErrorMapper.wrap(error), workID: workID, nodeIDs: [nid])
                        failedIDs.append(nid)
                        lastError = InkErrorMapper.describe(error)
                        continue
                    }
                }

                guard !isStopped(workID, revision) else { return }
                await storage.reconcileNode(workID: workID, nodeID: nid, node: nodePayload)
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
                if mediaTargets.count > max(0, nodeDirMap[nid]?.imageCount ?? 0) {
                    totalMediaCount += mediaTargets.count - max(0, nodeDirMap[nid]?.imageCount ?? 0)
                }

                var mediaFailed = false
                for target in mediaTargets {
                    if isStopped(workID, revision) { return }
                    do {
                        let bytes = try await fetchAndStoreMedia(workID: workID, revision: revision, target: target)
                        downloadedBytes += bytes
                        completedMediaCount += 1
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
                        mediaIDs: mediaTargets.map(\.mediaID)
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
