import CryptoKit
import Foundation
import IGNGCore
import Observation

// MARK: - Cache Tags, Keys & Freshness Policies

public enum InkCacheTags {
    public static let bootstrap = "ink_bootstrap"
    public static let library = "ink_library"
    public static let stats = "ink_stats"
    public static let explore = "ink_explore"
    public static let recommend = "ink_recommend"
    public static let tags = "ink_tags"
    public static let works = "ink_works"
    public static let nodes = "ink_nodes"
    public static let comments = "ink_comments"
    public static let authors = "ink_authors"
    public static let essays = "ink_essays"
    public static let materialRepo = "ink_material_repo"
    public static let search = "ink_search"
    public static let appeals = "ink_appeals"
    public static let bookmarks = "ink_bookmarks"

    public static func work(_ workID: Int) -> String { "ink_work_\(workID)" }
}

public enum InkCacheKeys {
    public static let bootstrap = "ink:bootstrap"
    public static let library = "ink:library"
    public static let followingAuthors = "ink:following_authors"
    public static let tags = "ink:tags"
    public static let moderation = "ink:moderation"

    public static func libraryStats(days: Int = 30) -> String { "ink:library:stats:\(days)" }
    public static func recommend(type: String?) -> String { "ink:recommend:\(type ?? "ALL")" }

    public static func works(
        type: String?,
        sortBy: String,
        tag: String?,
        query: String?,
        includeAiFull: Bool
    ) -> String {
        let t = (tag ?? "").lowercased()
        let q = (query ?? "").lowercased()
        return "ink:works:\(type ?? "ALL"):\(sortBy):\(t):\(q):\(includeAiFull)"
    }

    public static func search(type: String?, query: String) -> String {
        "ink:search:\(type ?? "ALL"):\(query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())"
    }

    public static func workDetail(_ workID: Int, atNode: String? = nil) -> String {
        if let atNode = atNode?.nilIfBlank {
            return "ink:work:\(workID):at:\(atNode)"
        }
        return "ink:work:\(workID)"
    }

    public static func nodeDetail(_ workID: Int, nodeID: String) -> String {
        "ink:node:\(workID):\(nodeID)"
    }

    public static func bookmarks(_ workID: Int) -> String {
        "ink:work:\(workID):bookmarks"
    }

    public static func authorPage(_ authorID: Int) -> String {
        "ink:author:\(authorID)"
    }

    public static func essays(_ workID: Int) -> String {
        "ink:essays:\(workID)"
    }

    public static func essayDetail(_ workID: Int, essayID: Int) -> String {
        "ink:essay:\(workID):\(essayID)"
    }

    public static func materialRepoTree(_ workID: Int) -> String {
        "ink:material_repo:tree:\(workID)"
    }

    public static func materialRepoFile(_ workID: Int, path: String) -> String {
        "ink:material_repo:file:\(workID):\(path.trimmingCharacters(in: .whitespacesAndNewlines))"
    }

    public static func comments(
        workID: Int,
        targetType: String,
        nodeID: String? = nil,
        blockID: String? = nil,
        characterID: String? = nil,
        includeSpoilers: Bool = false
    ) -> String {
        "ink:comments:\(workID):\(targetType):\(nodeID ?? ""):\(blockID ?? ""):\(characterID ?? ""):\(includeSpoilers)"
    }

    public static func diskKey(_ raw: String) -> String {
        let digest = SHA256.hash(data: Data(raw.utf8))
        let hex = digest.prefix(8).map { String(format: "%02x", $0) }.joined()
        let prefix = raw.map { ch -> Character in
            (ch.isLetter || ch.isNumber || ch == "_" || ch == "-") ? ch : "_"
        }
        return "\(String(prefix.prefix(40)))_\(hex)"
    }
}

public enum InkCachePolicies {
    public static let shelf = IgngFreshnessPolicy(freshTTL: 300)           // 5 min
    public static let bootstrap = IgngFreshnessPolicy(freshTTL: 900)       // 15 min
    public static let explore = IgngFreshnessPolicy(freshTTL: 900)         // 15 min
    public static let recommend = IgngFreshnessPolicy(freshTTL: 1_800)     // 30 min
    public static let tags = IgngFreshnessPolicy(freshTTL: 21_600)         // 6 hours
    public static let workDetail = IgngFreshnessPolicy(freshTTL: 900)      // 15 min
    public static let supplemental = IgngFreshnessPolicy(freshTTL: 1_800)  // 30 min
    public static let node = IgngFreshnessPolicy(freshTTL: 86_400)         // 24 hours
    public static let essays = IgngFreshnessPolicy(freshTTL: 1_800)        // 30 min
    public static let essayDetail = IgngFreshnessPolicy(freshTTL: 86_400)  // 24 hours
    public static let materialTree = IgngFreshnessPolicy(freshTTL: 1_800)  // 30 min
    public static let materialFile = IgngFreshnessPolicy(freshTTL: 3_600)  // 1 hour
    public static let author = IgngFreshnessPolicy(freshTTL: 900)          // 15 min
    public static let stats = IgngFreshnessPolicy(freshTTL: 600)           // 10 min
    public static let comments = IgngFreshnessPolicy(freshTTL: 120)        // 2 min
    public static let search = IgngFreshnessPolicy(freshTTL: 180)          // 3 min
    public static let moderation = IgngFreshnessPolicy(freshTTL: 120)      // 2 min
    public static let bookmarks = IgngFreshnessPolicy(freshTTL: 300)       // 5 min
}

// MARK: - Conditional SWR Helper

internal func inkSwrFetchConditional<T: Codable & Sendable>(
    cache: IgngSwrCache,
    key: String,
    scope: IgngCacheScope,
    policy: IgngFreshnessPolicy,
    tags: Set<String>,
    diskKey: String? = nil,
    allowUserOnlyDisk: Bool = false,
    force: Bool = false,
    fetcher: @escaping @Sendable (String?) async throws -> ConditionalJSONResponse<T>
) async throws -> T {
    if let diskKey {
        _ = await cache.hydrateFromDisk(
            key: key,
            as: T.self,
            scope: scope,
            tags: tags,
            diskKey: diskKey,
            allowUserOnlyDisk: allowUserOnlyDisk
        )
    }
    do {
        let value = try await cache.fetchConditional(
            key: key,
            scope: scope,
            policy: policy,
            tags: tags,
            force: force,
            diskKey: diskKey,
            allowUserOnlyDisk: allowUserOnlyDisk
        ) { etag in
            let response = try await fetcher(etag)
            switch response {
            case .modified(let payload, let newETag):
                return .modified(payload, etag: newETag)
            case .notModified(let newETag):
                return .notModified(etag: newETag)
            }
        }
        return value
    } catch {
        let mapped = InkErrorMapper.wrap(error)
        if mapped.isNetworkOrServer || mapped.errorCode == "client.cache_miss_on_304",
           let cached = await cache.peek(key: key, as: T.self, scope: scope) {
            return cached.data
        }
        throw mapped
    }
}

// MARK: - Discover Repository

public struct InkDiscoverRepository: Sendable {
    private let http: IgngHttpClient
    private let swrCache: IgngSwrCache
    private let clockCalibrator: InkClockCalibrator?

    public init(http: IgngHttpClient, swrCache: IgngSwrCache, clockCalibrator: InkClockCalibrator? = nil) {
        self.http = http
        self.swrCache = swrCache
        self.clockCalibrator = clockCalibrator
    }

    public func fetchBootstrap(force: Bool = false) async throws -> InkBootstrapDTO {
        let dto: InkBootstrapDTO = try await inkSwrFetchConditional(
            cache: swrCache,
            key: InkCacheKeys.bootstrap,
            scope: .sessionAware,
            policy: InkCachePolicies.bootstrap,
            tags: [InkCacheTags.bootstrap],
            diskKey: "ink_bootstrap_v1",
            force: force
        ) { etag in
            try await http.getConditional("ink/bootstrap", ifNoneMatch: etag, requireAuth: false)
        }
        clockCalibrator?.observe(serverISO: dto.serverTime)
        return dto
    }

    public func listWorks(
        type: String? = nil,
        q: String? = nil,
        tag: String? = nil,
        authorID: Int? = nil,
        sortBy: String = "updated",
        includeAiFull: Bool = false,
        cursor: String? = nil,
        limit: Int = 24
    ) async throws -> InkWorksListDTO {
        do {
            return try await http.get(
                "ink/works",
                query: Self.buildWorksQuery(
                    type: type,
                    q: q,
                    tag: tag,
                    authorID: authorID,
                    sortBy: sortBy,
                    includeAiFull: includeAiFull,
                    cursor: cursor,
                    limit: limit
                ),
                requireAuth: false,
                anonymous: (authorID == nil || (authorID ?? 0) <= 0)
            )
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func listWorksCached(
        type: String? = nil,
        q: String? = nil,
        tag: String? = nil,
        sortBy: String = "updated",
        includeAiFull: Bool = false,
        limit: Int = 24,
        force: Bool = false
    ) async throws -> InkWorksListDTO {
        let cacheKey = InkCacheKeys.works(type: type, sortBy: sortBy, tag: tag, query: q, includeAiFull: includeAiFull)
        let isDefault = (tag?.nilIfBlank == nil) && (q?.nilIfBlank == nil) && !includeAiFull
        let diskKey = isDefault ? InkCacheKeys.diskKey(cacheKey) : nil
        let queryMap = Self.buildWorksQuery(
            type: type,
            q: q,
            tag: tag,
            authorID: nil,
            sortBy: sortBy,
            includeAiFull: includeAiFull,
            cursor: nil,
            limit: limit
        )
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: cacheKey,
            scope: .sessionAware,
            policy: (q?.nilIfBlank != nil) ? InkCachePolicies.search : InkCachePolicies.explore,
            tags: (q?.nilIfBlank != nil) ? [InkCacheTags.search] : [InkCacheTags.explore],
            diskKey: diskKey,
            force: force
        ) { etag in
            try await http.getConditional(
                "ink/works",
                query: queryMap,
                ifNoneMatch: etag,
                requireAuth: false,
                anonymous: true
            )
        }
    }

    public func listRecommended(type: String? = nil, force: Bool = false) async throws -> InkRecommendResponseDTO {
        let key = InkCacheKeys.recommend(type: type)
        let query: [String: String?] = (type?.nilIfBlank != nil) ? ["type": type] : [:]
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: key,
            scope: .sessionAware,
            policy: InkCachePolicies.recommend,
            tags: [InkCacheTags.recommend],
            diskKey: InkCacheKeys.diskKey(key),
            force: force
        ) { etag in
            try await http.getConditional(
                "ink/recommend",
                query: query,
                ifNoneMatch: etag,
                requireAuth: false,
                anonymous: true
            )
        }
    }

    public func listTags(q: String? = nil, force: Bool = false) async throws -> InkTagsResponseDTO {
        if let cleanQ = q?.nilIfBlank {
            do {
                return try await http.get(
                    "ink/tags",
                    query: ["q": cleanQ],
                    requireAuth: false,
                    anonymous: true
                )
            } catch {
                throw InkErrorMapper.wrap(error)
            }
        }
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: InkCacheKeys.tags,
            scope: .public,
            policy: InkCachePolicies.tags,
            tags: [InkCacheTags.tags],
            diskKey: "ink_tags_v1",
            force: force
        ) { etag in
            try await http.getConditional("ink/tags", ifNoneMatch: etag, requireAuth: false, anonymous: true)
        }
    }

    public func getAuthorPage(
        authorID: Int,
        type: String? = nil,
        sortBy: String = "updated",
        cursor: String? = nil,
        force: Bool = false
    ) async throws -> InkAuthorPageDTO {
        var queryVar: [String: String?] = ["sort_by": sortBy]
        if let t = type?.nilIfBlank { queryVar["type"] = t }
        if let c = cursor?.nilIfBlank {
            queryVar["cursor"] = c
            let query = queryVar
            do {
                return try await http.get("ink/authors/\(authorID)", query: query, requireAuth: false)
            } catch {
                throw InkErrorMapper.wrap(error)
            }
        }
        let key = InkCacheKeys.authorPage(authorID)
        let query = queryVar
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: key,
            scope: .sessionAware,
            policy: InkCachePolicies.author,
            tags: [InkCacheTags.authors],
            diskKey: InkCacheKeys.diskKey(key),
            force: force
        ) { etag in
            try await http.getConditional("ink/authors/\(authorID)", query: query, ifNoneMatch: etag, requireAuth: false)
        }
    }

    public func toggleFollowAuthor(authorID: Int, follow: Bool) async throws -> InkFollowToggleResponseDTO {
        let cacheOwner = await swrCache.owner()
        do {
            let res: InkFollowToggleResponseDTO = try await http.post(
                "ink/authors/\(authorID)/follow",
                body: InkFollowAuthorRequest(follow: follow),
                requireAuth: true
            )
            await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.authorPage(authorID), as: InkAuthorPageDTO.self) { current in
                var copy = current
                let delta = (current.following == res.following) ? 0 : (res.following ? 1 : -1)
                copy.following = res.following
                copy.followers = max(0, current.followers + delta)
                return copy
            }
            if !res.following {
                await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.followingAuthors, as: InkFollowingAuthorsDTO.self) { current in
                    var copy = current
                    copy.authors.removeAll { $0.id == authorID }
                    return copy
                }
            }
            await swrCache.markStale(tags: InkCacheTags.authors, InkCacheTags.library, InkCacheTags.bootstrap)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func listFollowingAuthors(force: Bool = false) async throws -> InkFollowingAuthorsDTO {
        try await inkSwrFetchConditional(
            cache: swrCache,
            key: InkCacheKeys.followingAuthors,
            scope: .userOnly,
            policy: InkCachePolicies.author,
            tags: [InkCacheTags.authors],
            diskKey: "ink_following_authors_v1",
            allowUserOnlyDisk: true,
            force: force
        ) { etag in
            try await http.getConditional("ink/me/following-authors", ifNoneMatch: etag, requireAuth: true)
        }
    }

    private static func buildWorksQuery(
        type: String?,
        q: String?,
        tag: String?,
        authorID: Int?,
        sortBy: String,
        includeAiFull: Bool,
        cursor: String?,
        limit: Int
    ) -> [String: String?] {
        var map: [String: String?] = [
            "sort_by": sortBy,
            "limit": "\(limit)"
        ]
        if let t = type?.nilIfBlank { map["type"] = t }
        if let qClean = q?.nilIfBlank { map["q"] = qClean }
        if let tagClean = tag?.nilIfBlank { map["tag"] = tagClean }
        if let authorID, authorID > 0 { map["author_id"] = "\(authorID)" }
        if includeAiFull { map["include_ai_full"] = "true" }
        if let c = cursor?.nilIfBlank { map["cursor"] = c }
        return map
    }
}

// MARK: - Library Repository

public struct InkLibraryRepository: Sendable {
    private let http: IgngHttpClient
    private let swrCache: IgngSwrCache
    private let clockCalibrator: InkClockCalibrator?

    public init(http: IgngHttpClient, swrCache: IgngSwrCache, clockCalibrator: InkClockCalibrator? = nil) {
        self.http = http
        self.swrCache = swrCache
        self.clockCalibrator = clockCalibrator
    }

    public func getLibrary(force: Bool = false) async throws -> InkLibraryDTO {
        try await inkSwrFetchConditional(
            cache: swrCache,
            key: InkCacheKeys.library,
            scope: .userOnly,
            policy: InkCachePolicies.shelf,
            tags: [InkCacheTags.library],
            diskKey: "ink_library_v1",
            allowUserOnlyDisk: true,
            force: force
        ) { etag in
            try await http.getConditional("ink/library", ifNoneMatch: etag, requireAuth: true)
        }
    }

    public func getReadingStats(days: Int = 30, force: Bool = false) async throws -> InkLibraryStatsDTO {
        let key = InkCacheKeys.libraryStats(days: days)
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: key,
            scope: .userOnly,
            policy: InkCachePolicies.stats,
            tags: [InkCacheTags.stats],
            diskKey: days == 30 ? "ink_stats_30_v1" : nil,
            allowUserOnlyDisk: true,
            force: force
        ) { etag in
            try await http.getConditional(
                "ink/library/stats",
                query: ["days": "\(days)"],
                ifNoneMatch: etag,
                requireAuth: true
            )
        }
    }

    @discardableResult
    public func mergeLocalProgress(entries: [InkLocalProgressMergeEntry]) async throws -> InkOkResponseDTO {
        guard !entries.isEmpty else { return InkOkResponseDTO(ok: true) }
        do {
            let res: InkOkResponseDTO = try await http.post(
                "ink/library/merge",
                body: InkMergeLocalProgressRequest(entries: entries),
                requireAuth: true
            )
            await swrCache.markStale(tags: InkCacheTags.library, InkCacheTags.stats)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func syncReadingProgressBatch(_ request: InkReadingSyncBatchRequest) async throws -> InkReadingSyncBatchResponseDTO {
        guard !request.items.isEmpty else { return InkReadingSyncBatchResponseDTO() }
        do {
            let res: InkReadingSyncBatchResponseDTO = try await http.post(
                "ink/reading/sync-batch",
                body: request,
                requireAuth: true
            )
            clockCalibrator?.observe(serverTimeMs: res.serverTimeMs)
            await swrCache.markStale(tags: InkCacheTags.library, InkCacheTags.stats)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func removeHistoryItem(workID: Int) async throws {
        let cacheOwner = await swrCache.owner()
        do {
            try await http.deleteNoContent(
                "ink/library/history",
                query: ["work_id": "\(workID)"],
                requireAuth: true
            )
            await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.library, as: InkLibraryDTO.self) { lib in
                var copy = lib
                copy.progress.removeAll { $0.work.id == workID }
                return copy
            }
            await swrCache.markStale(tags: InkCacheTags.library)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func clearAllHistory() async throws {
        let cacheOwner = await swrCache.owner()
        do {
            try await http.deleteNoContent("ink/library/history", requireAuth: true)
            await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.library, as: InkLibraryDTO.self) { lib in
                var copy = lib
                copy.progress = []
                return copy
            }
            await swrCache.markStale(tags: InkCacheTags.library)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func setFavorite(workID: Int, favorite: Bool) async throws -> InkFavoriteResponseDTO {
        let cacheOwner = await swrCache.owner()
        do {
            let res: InkFavoriteResponseDTO = try await http.post(
                "ink/works/\(workID)/favorite",
                body: InkFavoriteRequest(favorite: favorite),
                requireAuth: true
            )
            if !res.favorite {
                await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.library, as: InkLibraryDTO.self) { lib in
                    var copy = lib
                    copy.favorites.removeAll { $0.id == workID }
                    return copy
                }
            }
            await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.workDetail(workID), as: InkWorkDetailDTO.self) { detail in
                var copy = detail
                copy.favorite = res.favorite
                return copy
            }
            await swrCache.markStale(tags: InkCacheTags.library, InkCacheTags.work(workID), InkCacheTags.bootstrap)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    @discardableResult
    public func markSeen(workID: Int) async throws -> InkOkResponseDTO {
        let cacheOwner = await swrCache.owner()
        await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.library, as: InkLibraryDTO.self) { lib in
            var copy = lib
            copy.favorites = copy.favorites.map { fav in
                guard fav.id == workID else { return fav }
                var next = fav
                next.hasUpdate = false
                return next
            }
            return copy
        }
        do {
            let res: InkOkResponseDTO = try await http.postEmpty("ink/works/\(workID)/seen", requireAuth: true)
            await swrCache.markStale(tags: InkCacheTags.bootstrap)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func listBookmarks(workID: Int, force: Bool = false) async throws -> InkBookmarksResponseDTO {
        let key = InkCacheKeys.bookmarks(workID)
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: key,
            scope: .userOnly,
            policy: InkCachePolicies.bookmarks,
            tags: [InkCacheTags.bookmarks, InkCacheTags.work(workID)],
            diskKey: InkCacheKeys.diskKey(key),
            allowUserOnlyDisk: true,
            force: force
        ) { etag in
            try await http.getConditional("ink/works/\(workID)/bookmarks", ifNoneMatch: etag, requireAuth: true)
        }
    }

    public func createBookmark(workID: Int, request: InkCreateBookmarkRequest) async throws -> InkCreateBookmarkResponseDTO {
        let cacheOwner = await swrCache.owner()
        do {
            let res: InkCreateBookmarkResponseDTO = try await http.post(
                "ink/works/\(workID)/bookmarks",
                body: request,
                requireAuth: true
            )
            let key = InkCacheKeys.bookmarks(workID)
            if await swrCache.peek(key: key, as: InkBookmarksResponseDTO.self, scope: .userOnly) != nil {
                await swrCache.patch(owner: cacheOwner, key: key, as: InkBookmarksResponseDTO.self) { cur in
                    var copy = cur
                    copy.bookmarks = Array(([res.bookmark] + cur.bookmarks.filter { $0.id != res.bookmark.id }).prefix(200))
                    return copy
                }
            } else {
                await swrCache.put(
                    owner: cacheOwner,
                    key: key,
                    data: InkBookmarksResponseDTO(bookmarks: [res.bookmark]),
                    scope: .userOnly,
                    tags: [InkCacheTags.bookmarks, InkCacheTags.work(workID)]
                )
            }
            await swrCache.markKeyStale(key)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func deleteBookmark(workID: Int, bookmarkID: Int64) async throws {
        let cacheOwner = await swrCache.owner()
        do {
            try await http.deleteNoContent("ink/works/\(workID)/bookmarks/\(bookmarkID)", requireAuth: true)
            let key = InkCacheKeys.bookmarks(workID)
            await swrCache.patch(owner: cacheOwner, key: key, as: InkBookmarksResponseDTO.self) { cur in
                var copy = cur
                copy.bookmarks.removeAll { $0.id == bookmarkID }
                return copy
            }
            await swrCache.markKeyStale(key)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func optimisticUpdateReadingProgress(
        workID: Int,
        workTitle: String,
        workType: String,
        coverURL: String?,
        authorName: String?,
        nodeID: String,
        nodeTitle: String?,
        nodeIndex: Int?,
        nodeTotal: Int?,
        secondsDelta: Int,
        positionNodeID: String? = nil,
        blockID: String? = nil,
        offset: Double = 0.0,
        cursorSeq: Int64? = nil,
        readingEpoch: Int? = nil,
        activeLocator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil
    ) async {
        let cacheOwner = await swrCache.owner()
        let canonicalNodeID = positionNodeID?.nilIfBlank ?? nodeID
        let nowISO = ISO8601DateFormatter().string(from: Date())

        await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.library, as: InkLibraryDTO.self) { lib in
            var copy = lib
            let existingProgress = copy.progress.first { $0.work.id == workID }
            let existingFav = copy.favorites.first { $0.id == workID }
            let workRef: InkShelfWorkRefDTO
            if let existingWork = existingProgress?.work {
                workRef = existingWork
            } else if let fav = existingFav {
                workRef = InkShelfWorkRefDTO(
                    id: fav.id,
                    type: fav.type,
                    title: fav.title,
                    status: fav.status,
                    visibility: fav.visibility,
                    editionVersion: fav.editionVersion,
                    available: fav.available,
                    accessState: fav.accessState,
                    statusReason: fav.statusReason,
                    coverURL: fav.coverURL,
                    author: fav.author,
                    nodeCount: fav.nodeCount,
                    firstNodeID: fav.firstNodeID
                )
            } else {
                workRef = InkShelfWorkRefDTO(
                    id: workID,
                    type: workType.nilIfBlank ?? "MANUSCRIPT",
                    title: workTitle.nilIfBlank ?? "作品 #\(workID)",
                    coverURL: coverURL,
                    author: authorName?.nilIfBlank.map { InkAuthorBriefDTO(nickname: $0) },
                    nodeCount: nodeTotal ?? 0,
                    firstNodeID: nodeID
                )
            }

            let updated = InkLibraryProgressDTO(
                work: workRef,
                nodeID: canonicalNodeID,
                readNodeID: canonicalNodeID,
                nodeTitle: nodeTitle ?? existingProgress?.nodeTitle,
                nodeIndex: nodeIndex ?? existingProgress?.nodeIndex,
                nodeTotal: nodeTotal ?? existingProgress?.nodeTotal,
                seconds: (existingProgress?.seconds ?? 0) + max(0, secondsDelta),
                completedNodeCount: existingProgress?.completedNodeCount ?? 0,
                isFinished: existingProgress?.isFinished ?? false,
                cursorSeq: max(existingProgress?.cursorSeq ?? 0, cursorSeq ?? 0),
                readingEpoch: readingEpoch ?? existingProgress?.readingEpoch ?? 1,
                activeLocator: activeLocator ?? existingProgress?.activeLocator,
                furthestLocator: furthestLocator ?? existingProgress?.furthestLocator,
                lastReadAt: nowISO,
                updatedAt: nowISO
            )

            copy.progress = [updated] + copy.progress.filter { $0.work.id != workID }
            copy.favorites = copy.favorites.map { fav in
                guard fav.id == workID else { return fav }
                var next = fav
                next.readNodeID = canonicalNodeID
                next.hasProgress = true
                next.hasUpdate = false
                return next
            }
            return copy
        }

        await swrCache.patch(owner: cacheOwner, key: InkCacheKeys.workDetail(workID), as: InkWorkDetailDTO.self) { detail in
            var copy = detail
            copy.cursorSeq = max(detail.cursorSeq, cursorSeq ?? 0)
            if let readingEpoch { copy.readingEpoch = readingEpoch }
            if let activeLocator { copy.activeLocator = activeLocator }
            if let furthestLocator { copy.furthestLocator = furthestLocator }
            copy.position = InkReadingPositionDTO(
                nodeID: canonicalNodeID,
                blockID: blockID,
                offset: min(1.0, max(0.0, offset))
            )
            return copy
        }
        await swrCache.markKeyStale(InkCacheKeys.workDetail(workID))
        await swrCache.markStale(tags: InkCacheTags.stats)
    }
}

// MARK: - Work Repository

public struct InkWorkRepository: Sendable {
    private let http: IgngHttpClient
    private let swrCache: IgngSwrCache
    private let offlineStorage: InkOfflineStorage?
    private let clockCalibrator: InkClockCalibrator?

    public init(
        http: IgngHttpClient,
        swrCache: IgngSwrCache,
        offlineStorage: InkOfflineStorage? = nil,
        clockCalibrator: InkClockCalibrator? = nil
    ) {
        self.http = http
        self.swrCache = swrCache
        self.offlineStorage = offlineStorage
        self.clockCalibrator = clockCalibrator
    }

    public func getWorkDetail(
        workID: Int,
        atNode: String? = nil,
        force: Bool = false
    ) async throws -> InkWorkDetailDTO {
        let cacheOwner = await swrCache.owner()
        let key = InkCacheKeys.workDetail(workID, atNode: atNode)
        let query: [String: String?] = (atNode?.nilIfBlank != nil) ? ["at_node": atNode] : [:]
        do {
            let dto: InkWorkDetailDTO = try await inkSwrFetchConditional(
                cache: swrCache,
                key: key,
                scope: .sessionAware,
                policy: (atNode?.nilIfBlank == nil) ? InkCachePolicies.workDetail : InkCachePolicies.supplemental,
                tags: [InkCacheTags.works, InkCacheTags.work(workID)],
                diskKey: InkCacheKeys.diskKey(key),
                force: force
            ) { etag in
                try await http.getConditional("ink/works/\(workID)", query: query, ifNoneMatch: etag, requireAuth: false)
            }
            if atNode?.nilIfBlank == nil, let offlineStorage {
                await offlineStorage.recordObservedRemoteVersion(
                    workID: workID,
                    editionVersion: dto.editionVersion,
                    nodeCount: dto.readableDirectoryNodes().count
                )
            }
            return dto
        } catch {
            let mapped = InkErrorMapper.wrap(error)
            if atNode?.nilIfBlank == nil, mapped.isNetworkOrServer,
               let offlineWork = await offlineStorage?.readWorkDetail(workID: workID) {
                await swrCache.put(
                    owner: cacheOwner,
                    key: key,
                    data: offlineWork,
                    scope: .sessionAware,
                    tags: [InkCacheTags.works, InkCacheTags.work(workID)]
                )
                return offlineWork
            }
            throw mapped
        }
    }

    public func getReaderBundle(
        workID: Int,
        nodeID: String? = nil,
        includeBookmarks: Bool = false
    ) async throws -> InkReaderBundleDTO {
        let cacheOwner = await swrCache.owner()
        var query: [String: String?] = [:]
        if let nid = nodeID?.nilIfBlank { query["node_id"] = nid }
        if includeBookmarks { query["include_bookmarks"] = "1" }

        do {
            let bundle: InkReaderBundleDTO = try await http.get(
                "ink/works/\(workID)/reader-bundle",
                query: query,
                requireAuth: false
            )
            let workKey = InkCacheKeys.workDetail(workID)
            try await swrCache.putCodable(
                owner: cacheOwner,
                key: workKey,
                data: bundle.work,
                scope: .sessionAware,
                tags: [InkCacheTags.works, InkCacheTags.work(workID)],
                diskKey: InkCacheKeys.diskKey(workKey)
            )
            if let bundleNode = bundle.node {
                let actualNodeID = bundleNode.node.id.nilIfBlank ?? bundle.resolvedNodeID
                if let actualNodeID {
                    let nodeKey = InkCacheKeys.nodeDetail(workID, nodeID: actualNodeID)
                    try await swrCache.putCodable(
                        owner: cacheOwner,
                        key: nodeKey,
                        data: bundleNode,
                        scope: .sessionAware,
                        tags: [InkCacheTags.nodes, InkCacheTags.work(workID)],
                        diskKey: InkCacheKeys.diskKey(nodeKey)
                    )
                }
            }
            if includeBookmarks {
                let bmKey = InkCacheKeys.bookmarks(workID)
                try await swrCache.putCodable(
                    owner: cacheOwner,
                    key: bmKey,
                    data: InkBookmarksResponseDTO(bookmarks: bundle.bookmarks),
                    scope: .userOnly,
                    tags: [InkCacheTags.bookmarks, InkCacheTags.work(workID)],
                    diskKey: InkCacheKeys.diskKey(bmKey),
                    allowUserOnlyDisk: true
                )
            }
            return bundle
        } catch {
            let mapped = InkErrorMapper.wrap(error)
            if mapped.isNetworkOrServer,
               let offlineWork = await offlineStorage?.readWorkDetail(workID: workID) {
                let targetNodeID = nodeID?.nilIfBlank
                    ?? offlineWork.position?.nodeID?.nilIfBlank
                    ?? offlineWork.readableDirectoryNodes().first?.id
                let resolvedEpisodeID = offlineWork.resolveEpisodeNodeID(targetNodeID) ?? targetNodeID
                let offlineNode: InkNodeDetailDTO?
                if let resolvedEpisodeID {
                    offlineNode = await offlineStorage?.readNode(workID: workID, nodeID: resolvedEpisodeID)
                } else {
                    offlineNode = nil
                }
                return InkReaderBundleDTO(
                    work: offlineWork,
                    node: offlineNode,
                    resolvedNodeID: offlineNode?.node.id ?? resolvedEpisodeID,
                    bookmarks: []
                )
            }
            throw mapped
        }
    }

    public func hydrateNode(workID: Int, nodeID: String) async -> InkNodeDetailDTO? {
        let cacheOwner = await swrCache.owner()
        guard let cleanID = nodeID.nilIfBlank else { return nil }
        let key = InkCacheKeys.nodeDetail(workID, nodeID: cleanID)
        if let mem = await swrCache.peek(key: key, as: InkNodeDetailDTO.self, scope: .sessionAware) {
            return mem.data
        }
        if let offline = await offlineStorage?.readNode(workID: workID, nodeID: cleanID) {
            await swrCache.put(
                owner: cacheOwner,
                key: key,
                data: offline,
                scope: .sessionAware,
                tags: [InkCacheTags.nodes, InkCacheTags.work(workID)]
            )
            return offline
        }
        return await swrCache.hydrateFromDisk(
            key: key,
            as: InkNodeDetailDTO.self,
            scope: .sessionAware,
            tags: [InkCacheTags.nodes, InkCacheTags.work(workID)],
            diskKey: InkCacheKeys.diskKey(key)
        )?.data
    }

    public func getNode(workID: Int, nodeID: String, force: Bool = false) async throws -> InkNodeDetailDTO {
        let cacheOwner = await swrCache.owner()
        let cleanID = nodeID.trimmingCharacters(in: .whitespacesAndNewlines)
        let key = InkCacheKeys.nodeDetail(workID, nodeID: cleanID)
        if !force, let offlineNode = await offlineStorage?.readNode(workID: workID, nodeID: cleanID) {
            await swrCache.put(
                owner: cacheOwner,
                key: key,
                data: offlineNode,
                scope: .sessionAware,
                tags: [InkCacheTags.nodes, InkCacheTags.work(workID)]
            )
            return offlineNode
        }

        let preferAnonymous = await canReadNodeAnonymously(workID: workID, nodeID: cleanID)
        do {
            return try await inkSwrFetchConditional(
                cache: swrCache,
                key: key,
                scope: .sessionAware,
                policy: InkCachePolicies.node,
                tags: [InkCacheTags.nodes, InkCacheTags.work(workID)],
                diskKey: InkCacheKeys.diskKey(key),
                force: force
            ) { etag in
                do {
                    return try await http.getConditional(
                        "ink/works/\(workID)/nodes/\(cleanID)",
                        ifNoneMatch: etag,
                        requireAuth: false,
                        anonymous: preferAnonymous
                    )
                } catch let apiError as ApiError where preferAnonymous && [401, 403, 404].contains(apiError.statusCode) {
                    return try await http.getConditional(
                        "ink/works/\(workID)/nodes/\(cleanID)",
                        ifNoneMatch: etag,
                        requireAuth: false,
                        anonymous: false
                    )
                }
            }
        } catch {
            let mapped = InkErrorMapper.wrap(error)
            if mapped.isNetworkOrServer,
               let offlineNode = await offlineStorage?.readNode(workID: workID, nodeID: cleanID) {
                await swrCache.put(
                    owner: cacheOwner,
                    key: key,
                    data: offlineNode,
                    scope: .sessionAware,
                    tags: [InkCacheTags.nodes, InkCacheTags.work(workID)]
                )
                return offlineNode
            }
            throw mapped
        }
    }

    public func fetchNodesBatch(workID: Int, nodeIDs: [String]) async throws -> InkNodesBatchDTO {
        var seen = Set<String>()
        var clean: [String] = []
        for id in nodeIDs.compactMap(\.nilIfBlank) where seen.insert(id).inserted {
            clean.append(id)
            if clean.count >= 35 { break }
        }
        guard !clean.isEmpty else { return InkNodesBatchDTO() }
        do {
            return try await http.get(
                "ink/works/\(workID)/nodes",
                query: ["ids": clean.joined(separator: ",")],
                requireAuth: false
            )
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    @discardableResult
    public func prefetchNodes(workID: Int, nodeIDs: [String]) async -> Bool {
        let cacheOwner = await swrCache.owner()
        guard await swrCache.isPrefetchAllowed() else { return false }
        var seen = Set<String>()
        var candidates: [String] = []
        for id in nodeIDs.compactMap(\.nilIfBlank) where seen.insert(id).inserted {
            candidates.append(id)
            if candidates.count >= 12 { break }
        }
        guard !candidates.isEmpty else { return true }

        var targets: [String] = []
        for nid in candidates {
            if await offlineStorage?.isNodeDownloaded(workID: workID, nodeID: nid) == true {
                continue
            }
            let key = InkCacheKeys.nodeDetail(workID, nodeID: nid)
            if let entry = await swrCache.hydrateFromDisk(
                key: key,
                as: InkNodeDetailDTO.self,
                scope: .sessionAware,
                tags: [InkCacheTags.nodes, InkCacheTags.work(workID)],
                diskKey: InkCacheKeys.diskKey(key)
            ), entry.isFresh(policy: InkCachePolicies.node) {
                continue
            }
            targets.append(nid)
        }
        guard !targets.isEmpty else { return true }

        do {
            let batch = try await fetchNodesBatch(workID: workID, nodeIDs: targets)
            let tags: Set<String> = [InkCacheTags.nodes, InkCacheTags.work(workID)]
            for (nid, var payload) in batch.nodes {
                if payload.mediaMeta.isEmpty && !batch.mediaMeta.isEmpty { payload.mediaMeta = batch.mediaMeta }
                if payload.mediaDelivery.isEmpty && !batch.mediaDelivery.isEmpty { payload.mediaDelivery = batch.mediaDelivery }
                if payload.mediaURLs.isEmpty && !batch.mediaURLs.isEmpty { payload.mediaURLs = batch.mediaURLs }
                let key = InkCacheKeys.nodeDetail(workID, nodeID: nid)
                try await swrCache.putCodable(
                    owner: cacheOwner,
                    key: key,
                    data: payload,
                    scope: .sessionAware,
                    tags: tags,
                    diskKey: InkCacheKeys.diskKey(key)
                )
            }
            return true
        } catch {
            return false
        }
    }

    public func openReadingSession(workID: Int) async throws -> InkReadingOpenDTO {
        do {
            let res: InkReadingOpenDTO = try await http.postEmpty("ink/works/\(workID)/reading", requireAuth: true)
            clockCalibrator?.observe(serverTimeMs: res.serverTimeMs)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func sendHeartbeat(workID: Int, request: InkReadingHeartbeatRequest) async throws -> InkReadingHeartbeatResponseDTO {
        do {
            let res: InkReadingHeartbeatResponseDTO = try await http.patch(
                "ink/works/\(workID)/reading",
                body: request,
                requireAuth: true
            )
            clockCalibrator?.observe(serverTimeMs: res.serverTimeMs)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func getReadingState(workID: Int, minSeq: Int64 = 0, deviceID: String? = nil) async throws -> InkReadingStateDTO {
        var query: [String: String?] = [:]
        if minSeq > 0 { query["min_seq"] = "\(minSeq)" }
        if let did = deviceID?.nilIfBlank { query["device_id"] = did }
        do {
            let res: InkReadingStateDTO = try await http.get("ink/works/\(workID)/reading/state", query: query, requireAuth: true)
            clockCalibrator?.observe(serverTimeMs: res.serverTimeMs)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func syncReadingProgress(workID: Int, request: InkReadingSyncRequest) async throws -> InkReadingSyncResponseDTO {
        do {
            let res: InkReadingSyncResponseDTO = try await http.post(
                "ink/works/\(workID)/reading/sync",
                body: request,
                requireAuth: true
            )
            clockCalibrator?.observe(serverTimeMs: res.serverTimeMs)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func resolveReadingConflict(workID: Int, request: InkReadingResolveRequest) async throws -> InkReadingResolveResponseDTO {
        do {
            let res: InkReadingResolveResponseDTO = try await http.post(
                "ink/works/\(workID)/reading/resolve",
                body: request,
                requireAuth: true
            )
            clockCalibrator?.observe(serverTimeMs: res.serverTimeMs)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    @discardableResult
    public func sendTelemetry(workID: Int, request: InkTelemetryBatchRequest) async throws -> InkOkResponseDTO {
        do {
            return try await http.post("ink/works/\(workID)/telemetry", body: request, requireAuth: false)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func listComments(
        workID: Int,
        targetType: String = "WORK",
        nodeID: String? = nil,
        blockID: String? = nil,
        characterID: String? = nil,
        includeSpoilers: Bool = false,
        cursor: String? = nil
    ) async throws -> InkCommentsResponseDTO {
        var query: [String: String?] = ["target_type": targetType]
        if let n = nodeID?.nilIfBlank { query["node_id"] = n }
        if let b = blockID?.nilIfBlank { query["block_id"] = b }
        if let ch = characterID?.nilIfBlank { query["character_id"] = ch }
        if includeSpoilers { query["include_spoilers"] = "true" }
        if let c = cursor?.nilIfBlank { query["cursor"] = c }
        do {
            return try await http.get("ink/works/\(workID)/comments", query: query, requireAuth: false)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func createComment(workID: Int, request: InkCreateCommentRequest) async throws -> InkCommentItemDTO {
        do {
            let res: InkCommentItemDTO = try await http.post(
                "ink/works/\(workID)/comments",
                body: request,
                requireAuth: true
            )
            await swrCache.markStale(tags: InkCacheTags.comments, InkCacheTags.nodes, InkCacheTags.work(workID))
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func toggleCommentLike(workID: Int, commentID: Int, liked: Bool) async throws -> InkCommentLikeResponseDTO {
        do {
            return try await http.post(
                "ink/works/\(workID)/comments/\(commentID)/like",
                body: InkCommentLikeRequest(liked: liked),
                requireAuth: true
            )
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    @discardableResult
    public func markCommentSpoiler(workID: Int, commentID: Int) async throws -> InkOkResponseDTO {
        do {
            return try await http.postEmpty("ink/works/\(workID)/comments/\(commentID)/spoiler", requireAuth: true)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func submitRating(workID: Int, request: InkSubmitRatingRequest) async throws -> InkRatingSubmitResponseDTO {
        do {
            let res: InkRatingSubmitResponseDTO = try await http.post(
                "ink/works/\(workID)/ratings",
                body: request,
                requireAuth: true
            )
            await swrCache.markStale(tags: InkCacheTags.comments, InkCacheTags.works, InkCacheTags.work(workID))
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    @discardableResult
    public func submitReport(workID: Int, request: InkCreateReportRequest) async throws -> InkOkResponseDTO {
        do {
            return try await http.post("ink/works/\(workID)/reports", body: request, requireAuth: true)
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func listEssays(
        workID: Int,
        scope: String? = nil,
        nodeID: String? = nil,
        force: Bool = false
    ) async throws -> InkEssaysResponseDTO {
        var query: [String: String?] = [:]
        if let s = scope?.nilIfBlank { query["scope"] = s }
        if let n = nodeID?.nilIfBlank { query["node_id"] = n }
        if !query.isEmpty {
            do {
                return try await http.get("ink/works/\(workID)/essays", query: query, requireAuth: false)
            } catch {
                throw InkErrorMapper.wrap(error)
            }
        }
        let key = InkCacheKeys.essays(workID)
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: key,
            scope: .sessionAware,
            policy: InkCachePolicies.essays,
            tags: [InkCacheTags.essays, InkCacheTags.work(workID)],
            diskKey: InkCacheKeys.diskKey(key),
            force: force
        ) { etag in
            try await http.getConditional("ink/works/\(workID)/essays", ifNoneMatch: etag, requireAuth: false)
        }
    }

    public func getEssay(workID: Int, essayID: Int, force: Bool = false) async throws -> InkEssayDetailDTO {
        let key = InkCacheKeys.essayDetail(workID, essayID: essayID)
        return try await inkSwrFetchConditional(
            cache: swrCache,
            key: key,
            scope: .sessionAware,
            policy: InkCachePolicies.essayDetail,
            tags: [InkCacheTags.essays, InkCacheTags.work(workID)],
            diskKey: InkCacheKeys.diskKey(key),
            force: force
        ) { etag in
            try await http.getConditional("ink/works/\(workID)/essays/\(essayID)", ifNoneMatch: etag, requireAuth: false)
        }
    }

    public func getMaterialRepoTree(workID: Int, forceRefresh: Bool = false) async throws -> InkMaterialRepoTreeDTO {
        let key = InkCacheKeys.materialRepoTree(workID)
        if !forceRefresh {
            _ = await swrCache.hydrateFromDisk(
                key: key,
                as: InkMaterialRepoTreeDTO.self,
                scope: .sessionAware,
                tags: [InkCacheTags.materialRepo, InkCacheTags.work(workID)],
                diskKey: InkCacheKeys.diskKey(key)
            )
        }
        do {
            let tree: InkMaterialRepoTreeDTO = try await swrCache.fetch(
                key: key,
                scope: .sessionAware,
                policy: InkCachePolicies.materialTree,
                tags: [InkCacheTags.materialRepo, InkCacheTags.work(workID)],
                force: forceRefresh,
                diskKey: InkCacheKeys.diskKey(key)
            ) {
                var query: [String: String?] = ["action": "tree"]
                if forceRefresh { query["refresh"] = "true" }
                return try await http.get("ink/works/\(workID)/material-repo", query: query, requireAuth: false)
            }
            return tree
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func getMaterialRepoFile(workID: Int, path: String, forceRefresh: Bool = false) async throws -> InkMaterialRepoFileDTO {
        let key = InkCacheKeys.materialRepoFile(workID, path: path)
        if !forceRefresh {
            _ = await swrCache.hydrateFromDisk(
                key: key,
                as: InkMaterialRepoFileDTO.self,
                scope: .sessionAware,
                tags: [InkCacheTags.materialRepo, InkCacheTags.work(workID)],
                diskKey: InkCacheKeys.diskKey(key)
            )
        }
        do {
            let file: InkMaterialRepoFileDTO = try await swrCache.fetch(
                key: key,
                scope: .sessionAware,
                policy: InkCachePolicies.materialFile,
                tags: [InkCacheTags.materialRepo, InkCacheTags.work(workID)],
                force: forceRefresh,
                diskKey: InkCacheKeys.diskKey(key)
            ) {
                try await http.get(
                    "ink/works/\(workID)/material-repo",
                    query: ["action": "file", "path": path],
                    requireAuth: false
                )
            }
            return file
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    public func getMyModeration(force: Bool = false) async throws -> InkMyModerationDTO {
        try await inkSwrFetchConditional(
            cache: swrCache,
            key: InkCacheKeys.moderation,
            scope: .userOnly,
            policy: InkCachePolicies.moderation,
            tags: [InkCacheTags.appeals],
            diskKey: "ink_moderation_v1",
            allowUserOnlyDisk: true,
            force: force
        ) { etag in
            try await http.getConditional("ink/me/moderation", ifNoneMatch: etag, requireAuth: true)
        }
    }

    @discardableResult
    public func submitAppeal(_ request: InkCreateAppealRequest) async throws -> InkOkResponseDTO {
        do {
            let res: InkOkResponseDTO = try await http.post("ink/appeals", body: request, requireAuth: true)
            await swrCache.markStale(tags: InkCacheTags.appeals)
            return res
        } catch {
            throw InkErrorMapper.wrap(error)
        }
    }

    private func canReadNodeAnonymously(workID: Int, nodeID: String?) async -> Bool {
        guard let cached = await swrCache.peek(key: InkCacheKeys.workDetail(workID), as: InkWorkDetailDTO.self, scope: .sessionAware)?.data else {
            return false
        }
        guard cached.visibility == "PUBLIC",
              !cached.isOwner,
              cached.moderation.level == "NORMAL" else {
            return false
        }
        if let nid = nodeID?.nilIfBlank, cached.reviews[nid]?.level == "BANNED" {
            return false
        }
        return true
    }
}

// MARK: - Creator Repository & Atomic Local Draft Shelf

private struct InkCreatorCommandBody: Encodable, Sendable {
    let owner: String
    let op: String
    let work: Int?
    let id: String?
    let input: InkJSONObject
}

public struct InkCreatorRepository: Sendable {
    private let http: IgngHttpClient

    public init(http: IgngHttpClient) {
        self.http = http
    }

    public func query(
        ownerID: Int64,
        op: String,
        workID: Int? = nil,
        id: String? = nil,
        extra: [String: String?] = [:]
    ) async throws -> InkJSONObject {
        var params = extra
        params["owner"] = "\(ownerID)"
        params["op"] = op
        if let workID, workID > 0 { params["work"] = "\(workID)" }
        if let id = id?.nilIfBlank { params["id"] = id }
        do {
            let envelope: InkJSONObject = try await http.get("ink/creator", query: params, requireAuth: true)
            return try Self.result(envelope)
        } catch {
            throw Self.mapCreatorError(error)
        }
    }

    public func command(
        ownerID: Int64,
        op: String,
        workID: Int? = nil,
        id: String? = nil,
        input: InkJSONObject = [:]
    ) async throws -> InkJSONObject {
        let payload = InkCreatorCommandBody(
            owner: "\(ownerID)",
            op: op,
            work: (workID ?? 0) > 0 ? workID : nil,
            id: id?.nilIfBlank,
            input: input
        )
        do {
            let envelope: InkJSONObject = try await http.post("ink/creator", body: payload, requireAuth: true)
            return try Self.result(envelope)
        } catch {
            throw Self.mapCreatorError(error)
        }
    }

    public func saveNode(
        ownerID: Int64,
        workID: Int,
        nodeID: String,
        baseVersion: Int,
        node: InkJSONObject
    ) async throws -> InkJSONObject {
        try await command(
            ownerID: ownerID,
            op: "edit",
            workID: workID,
            id: nodeID,
            input: [
                "baseVersion": .int(Int64(baseVersion)),
                "bodyFormatVersion": .int(2),
                "node": .object(node)
            ]
        )
    }

    public func uploadImage(
        ownerID: Int64,
        fileName: String,
        mimeType: String,
        data: Data,
        fields: [String: String] = [:],
        idempotencyKey: String = UUID().uuidString
    ) async throws -> InkJSONObject {
        var merged = fields
        merged["owner"] = "\(ownerID)"
        do {
            let envelope: InkJSONObject = try await http.uploadMultipart(
                "ink/creator/upload",
                fieldName: "file",
                fileName: fileName,
                mimeType: mimeType,
                data: data,
                extraFields: merged,
                idempotencyKey: idempotencyKey,
                requireAuth: true
            )
            return try Self.result(envelope)
        } catch {
            throw Self.mapCreatorError(error)
        }
    }

    public func fetchFileData(ownerID: Int64, op: String, workID: Int, id: String) async throws -> Data {
        do {
            return try await http.getRaw(
                "ink/creator/file",
                query: [
                    "op": op,
                    "owner": "\(ownerID)",
                    "work": "\(workID)",
                    "id": id
                ],
                requireAuth: true
            )
        } catch {
            throw Self.mapCreatorError(error)
        }
    }

    static func result(_ envelope: InkJSONObject) throws -> InkJSONObject {
        guard case .object(let result)? = envelope["result"] else {
            throw ApiError(statusCode: 200, errorCode: "creator.incomplete_response", serverMessage: "服务返回的数据不完整，请刷新")
        }
        return result
    }

    static func mediaID(_ result: InkJSONObject) throws -> String {
        let id = result.sub("media").str("id")
        guard id.utf8.count == 32, id.utf8.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) }) else {
            throw ApiError(statusCode: 200, errorCode: "creator.missing_media", serverMessage: "未收到有效的图片编号，请重新上传")
        }
        return id
    }

    private static func mapCreatorError(_ error: Error) -> ApiError {
        let wrapped = InkErrorMapper.wrap(error)
        if wrapped.errorCode == "auth.insufficient_scope" {
            return ApiError(
                statusCode: wrapped.statusCode,
                errorCode: wrapped.errorCode,
                serverMessage: wrapped.serverMessage,
                requestID: wrapped.requestID,
                mappedMessage: "需要创作权限，请重新登录授权"
            )
        }
        return wrapped
    }
}

public actor InkCreatorDraftShelf {
    private let baseDirectory: URL
    private let fileManager = FileManager.default

    public init(baseDirectory: URL? = nil) {
        if let baseDirectory {
            self.baseDirectory = baseDirectory
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            self.baseDirectory = appSupport.appendingPathComponent("IGNGInkCreatorV1", isDirectory: true)
        }
        try? fileManager.createDirectory(at: self.baseDirectory, withIntermediateDirectories: true)
    }

    private func fileURL(ownerID: Int64, key: String) -> URL {
        let safe = key.map { ch -> Character in
            (ch.isLetter || ch.isNumber || ch == "_" || ch == "-") ? ch : "_"
        }
        return baseDirectory
            .appendingPathComponent("u\(ownerID)", isDirectory: true)
            .appendingPathComponent("\(String(safe)).json")
    }

    public func read(ownerID: Int64, key: String) -> InkJSONObject? {
        let url = fileURL(ownerID: ownerID, key: key)
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? IgngJSON.makeDecoder().decode(InkJSONObject.self, from: data)
    }

    public func put(ownerID: Int64, key: String, value: InkJSONObject) throws {
        let url = fileURL(ownerID: ownerID, key: key)
        try fileManager.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let data = try IgngJSON.makeEncoder().encode(value)
        try data.write(to: url, options: [.atomic])
    }

    public func delete(ownerID: Int64, key: String) {
        try? fileManager.removeItem(at: fileURL(ownerID: ownerID, key: key))
    }
}

// MARK: - Unified App Context

public struct InkCurrentBookmarkSnapshot: Equatable, Sendable {
    public var nodeID: String
    public var blockID: String?
    public var charOffset: Int
    public var pageID: String?
    public var pageIndex: Int?
    public var progressRatio: Double
    public var excerpt: String

    public init(
        nodeID: String,
        blockID: String? = nil,
        charOffset: Int = 0,
        pageID: String? = nil,
        pageIndex: Int? = nil,
        progressRatio: Double = 0.0,
        excerpt: String = ""
    ) {
        self.nodeID = nodeID
        self.blockID = blockID
        self.charOffset = charOffset
        self.pageID = pageID
        self.pageIndex = pageIndex
        self.progressRatio = progressRatio
        self.excerpt = excerpt
    }
}

@MainActor
@Observable
public final class InkAppContext {
    public let session: IgngSessionManager
    public let localStore: InkLocalStore
    public let offlineStorage: InkOfflineStorage
    public let downloadManager: InkOfflineDownloadManager
    public let clockCalibrator: InkClockCalibrator
    public let discoverRepository: InkDiscoverRepository
    public let libraryRepository: InkLibraryRepository
    public let workRepository: InkWorkRepository
    public let creatorRepository: InkCreatorRepository
    public let creatorDraftShelf: InkCreatorDraftShelf
    let uploadQueue: InkComicUploadQueue?

    public private(set) var bootstrap: InkBootstrapDTO?
    public private(set) var endpoints: InkSiteEndpoints = .production
    private let ownerID: Int64?
    private var mergingGuestProgress = false

    private let ownerGeneration: Int
    var isCurrentAccount: Bool { ownerID == activeUserID && ownerGeneration == session.sessionGeneration }

    public var activeUserID: Int64? {
        session.isSignedIn ? session.activeAccount?.userID : nil
    }

    public init(
        session: IgngSessionManager,
        localStore: InkLocalStore? = nil,
        offlineStorage: InkOfflineStorage? = nil,
        networkInspector: any InkNetworkInspecting = SystemInkNetworkInspector()
    ) {
        self.session = session
        let store = localStore ?? InkLocalStore()
        self.localStore = store
        ownerGeneration = session.sessionGeneration
        ownerID = session.isSignedIn ? session.activeAccount?.userID : nil
        let storage = offlineStorage ?? InkOfflineStorage(ownerID: ownerID)
        self.offlineStorage = storage
        let calibrator = InkClockCalibrator()
        self.clockCalibrator = calibrator

        self.discoverRepository = InkDiscoverRepository(
            http: session.httpClient,
            swrCache: session.swrCache,
            clockCalibrator: calibrator
        )
        self.libraryRepository = InkLibraryRepository(
            http: session.httpClient,
            swrCache: session.swrCache,
            clockCalibrator: calibrator
        )
        self.workRepository = InkWorkRepository(
            http: session.httpClient,
            swrCache: session.swrCache,
            offlineStorage: storage,
            clockCalibrator: calibrator
        )
        self.creatorRepository = InkCreatorRepository(http: session.httpClient)
        self.creatorDraftShelf = InkCreatorDraftShelf()
        if let ownerID {
            let generation = ownerGeneration
            self.uploadQueue = InkComicUploadQueue(owner: ownerID, repository: creatorRepository) { [weak session] in
                session?.signedInUserID == ownerID && session?.sessionGeneration == generation
            }
        } else {
            self.uploadQueue = nil
        }
        self.downloadManager = InkOfflineDownloadManager(
            storage: storage,
            endpoints: .production,
            http: session.httpClient,
            network: networkInspector,
            wifiOnlyProvider: { [weak store] in store?.preferences.downloadWifiOnly ?? true },
            activeUserIDProvider: { [weak session] in session?.isSignedIn == true ? session?.activeAccount?.userID : nil }
        )
    }

    public func start() async {
        await downloadManager.bootstrap()
        guard isCurrentAccount else { return }
        await refreshBootstrap(force: false)
        if session.isSignedIn {
            await mergeGuestProgressIfNeeded()
            await syncPendingLocalProgress()
            await syncPendingLocalBookmarks()
        }
    }

    public func refreshBootstrap(force: Bool) async {
        if let dto = try? await discoverRepository.fetchBootstrap(force: force) {
            bootstrap = dto
            endpoints = InkSiteEndpoints(
                apiBaseURL: dto.urls.apiBaseURL,
                ssoBaseURL: dto.urls.ssoBaseURL,
                inkWebBaseURL: dto.urls.inkWebURL,
                bbsDashBaseURL: dto.urls.bbsDashURL
            )
        }
    }

    public func mergeGuestProgressIfNeeded() async {
        guard isCurrentAccount, let uid = activeUserID, !mergingGuestProgress else { return }
        mergingGuestProgress = true
        defer { mergingGuestProgress = false }
        let guests = localStore.localReadHistory(userID: nil).filter { $0.nodeID?.nilIfBlank != nil }
        for start in stride(from: 0, to: guests.count, by: 50) {
            let batch = guests[start...].prefix(50)
            let entries = batch.map { rec in
                InkLocalProgressMergeEntry(
                    workID: rec.workID, nodeID: rec.nodeID, blockID: rec.blockID,
                    offset: rec.offset, seconds: rec.seconds, updatedAt: rec.updatedAtMs
                )
            }
            guard activeUserID == uid,
                  (try? await libraryRepository.mergeLocalProgress(entries: entries)) != nil,
                  activeUserID == uid else { return }
            // The server decides the winning position. Preserve any signed-in outbox writes.
            let remaining = localStore.localReadHistory(userID: nil)
            for record in batch where remaining.contains(where: {
                $0.workID == record.workID && $0.updatedAtMs == record.updatedAtMs
            }) {
                localStore.removeLocalReadRecord(workID: record.workID, userID: nil)
            }
        }
    }

    public func syncPendingLocalProgress(workIDFilter: Int? = nil) async {
        guard isCurrentAccount, let uid = activeUserID else { return }
        let records = localStore.localReadHistory(userID: uid).filter { rec in
            guard rec.pendingSync else { return false }
            if let workIDFilter { return rec.workID == workIDFilter }
            return true
        }
        guard !records.isEmpty else { return }
        let deviceID = session.sessionStore.getOrCreateDeviceID()
        let timing = clockCalibrator.timing()

        let items = records.map { rec in
            InkReadingSyncBatchItemRequest(
                workID: rec.workID,
                opID: rec.pendingOpID ?? UUID().uuidString,
                deviceID: deviceID,
                deviceName: "iOS",
                platform: "ios",
                mutationSeq: max(1, rec.mutationSeq),
                editionVersion: rec.editionVersion,
                readingEpoch: rec.readingEpoch,
                baseCursorSeq: rec.baseCursorSeq,
                baseLocator: rec.baseLocator,
                localChanged: rec.localChanged || rec.pendingSync,
                intent: rec.localIntent,
                locator: rec.toCanonicalLocator(),
                furthestLocator: rec.furthestLocator ?? rec.toCanonicalLocator(),
                metrics: InkReadingSyncMetricsRequest(
                    activeMs: rec.localActiveMs,
                    pageTurns: rec.localPageTurns,
                    offline: true
                ),
                timing: timing,
                chapterDeltas: rec.chapterDeltas.map {
                    InkChapterDeltaRequest(
                        nodeID: $0.nodeID,
                        maxCoverage: $0.maxCoverage,
                        activeSeconds: $0.activeSeconds,
                        completed: $0.completed
                    )
                }
            )
        }

        for start in stride(from: 0, to: items.count, by: 20) {
            let batch = items[start...].prefix(20).filter { item in
                guard let record = records.first(where: { $0.workID == item.workID }) else { return false }
                return localStore.beginProgressSync(record, userID: uid, opID: item.opID)
            }
            guard !batch.isEmpty else { continue }
            defer { for item in batch { localStore.finishProgressSync(workID: item.workID) } }
            guard isCurrentAccount, activeUserID == uid,
                  let response = try? await libraryRepository.syncReadingProgressBatch(
                      InkReadingSyncBatchRequest(deviceID: deviceID, deviceName: "iOS", platform: "ios", items: batch)
                  ), activeUserID == uid else { return }
            for result in response.results {
                guard batch.contains(where: { $0.workID == result.workID }),
                      let record = records.first(where: { $0.workID == result.workID }) else { continue }
                localStore.applyServerSyncOutcome(
                    workID: result.workID,
                    syncedAtMs: record.updatedAtMs,
                    response: result,
                    userID: uid
                )
            }
        }
    }

    public func syncPendingLocalBookmarks(workIDFilter: Int? = nil) async {
        guard isCurrentAccount, let uid = activeUserID else { return }
        let scope = InkOfflineBookmarkLogic.scopeKey(forUserID: uid)

        let pendingDeletes = localStore.snapshotPendingBookmarkDeletes(scopeKey: scope, workIDFilter: workIDFilter)
        for item in pendingDeletes {
            guard activeUserID == uid else { return }
            if (try? await libraryRepository.deleteBookmark(workID: item.workID, bookmarkID: item.bookmarkID)) != nil {
                guard activeUserID == uid else { return }
                localStore.removePendingBookmarkDelete(scopeKey: scope, workID: item.workID, bookmarkID: item.bookmarkID)
            }
        }

        let pendingAdds = localStore.snapshotLocalBookmarks(scopeKey: scope, workIDFilter: workIDFilter)
        for bm in pendingAdds where bm.localOnly {
            guard activeUserID == uid else { return }
            let req = InkCreateBookmarkRequest(
                nodeID: bm.nodeID,
                blockID: bm.blockID,
                charOffset: bm.charOffset,
                pageID: bm.pageID,
                pageIndex: bm.pageIndex,
                progressRatio: bm.progressRatio,
                chapterTitle: bm.chapterTitle,
                excerpt: bm.excerpt
            )
            if (try? await libraryRepository.createBookmark(workID: bm.workID, request: req)) != nil {
                guard activeUserID == uid else { return }
                localStore.removeLocalBookmark(scopeKey: scope, workID: bm.workID, bookmarkID: bm.id)
            }
        }
    }

    public func mergedBookmarks(workID: Int, cloud: [InkBookmarkDTO]) -> [InkBookmarkDTO] {
        let scope = InkOfflineBookmarkLogic.scopeKey(forUserID: activeUserID)
        let local = localStore.localBookmarks(scopeKey: scope, workID: workID)
        guard activeUserID != nil else { return local }
        let pendingDeletes = localStore.pendingBookmarkDeleteIDs(scopeKey: scope, workID: workID)
        return InkOfflineBookmarkLogic.mergeBookmarks(
            cloud: cloud,
            pendingLocal: local,
            pendingDeleteIDs: pendingDeletes
        )
    }

    public func createBookmark(
        workID: Int,
        snapshot: InkCurrentBookmarkSnapshot,
        chapterTitle: String
    ) async -> (bookmark: InkBookmarkDTO, syncedToCloud: Bool) {
        let scope = InkOfflineBookmarkLogic.scopeKey(forUserID: activeUserID)
        if activeUserID != nil {
            let req = InkCreateBookmarkRequest(
                nodeID: snapshot.nodeID,
                blockID: snapshot.blockID,
                charOffset: snapshot.charOffset,
                pageID: snapshot.pageID,
                pageIndex: snapshot.pageIndex,
                progressRatio: snapshot.progressRatio,
                chapterTitle: chapterTitle,
                excerpt: snapshot.excerpt
            )
            if let created = try? await libraryRepository.createBookmark(workID: workID, request: req) {
                return (created.bookmark, true)
            }
        }
        let saved = localStore.saveLocalBookmark(
            scopeKey: scope,
            bookmark: InkBookmarkDTO(
                workID: workID,
                nodeID: snapshot.nodeID,
                blockID: snapshot.blockID,
                charOffset: snapshot.charOffset,
                pageID: snapshot.pageID,
                pageIndex: snapshot.pageIndex,
                progressRatio: snapshot.progressRatio,
                chapterTitle: chapterTitle,
                excerpt: snapshot.excerpt,
                localOnly: true
            )
        )
        return (saved, false)
    }

    public func deleteBookmark(workID: Int, bookmark: InkBookmarkDTO) async -> Bool {
        let scope = InkOfflineBookmarkLogic.scopeKey(forUserID: activeUserID)
        if bookmark.localOnly || bookmark.id <= 0 || activeUserID == nil {
            localStore.removeLocalBookmark(scopeKey: scope, workID: workID, bookmarkID: bookmark.id)
            return true
        }
        do {
            try await libraryRepository.deleteBookmark(workID: workID, bookmarkID: bookmark.id)
            return true
        } catch {
            localStore.addPendingBookmarkDelete(scopeKey: scope, workID: workID, bookmarkID: bookmark.id)
            return false
        }
    }
}
