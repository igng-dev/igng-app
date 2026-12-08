package net.igng.ink.core.data

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngSwrCache
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.data.toKotlinResult
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.core.network.ConditionalJsonResponse
import net.igng.core.network.IgngHttpClient
import net.igng.ink.core.model.InkAuthorBriefDto
import net.igng.ink.core.model.InkAuthorPageDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkBookmarksResponseDto
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkCanonicalLocatorDto
import net.igng.ink.core.model.InkCommentItemDto
import net.igng.ink.core.model.InkCommentLikeRequest
import net.igng.ink.core.model.InkCommentLikeResponseDto
import net.igng.ink.core.model.InkCommentsResponseDto
import net.igng.ink.core.model.InkCreateAppealRequest
import net.igng.ink.core.model.InkCreateBookmarkRequest
import net.igng.ink.core.model.InkCreateBookmarkResponseDto
import net.igng.ink.core.model.InkCreateCommentRequest
import net.igng.ink.core.model.InkCreateReportRequest
import net.igng.ink.core.model.InkEssayDetailDto
import net.igng.ink.core.model.InkEssaysResponseDto
import net.igng.ink.core.model.InkFavoriteRequest
import net.igng.ink.core.model.InkFavoriteResponseDto
import net.igng.ink.core.model.InkFollowAuthorRequest
import net.igng.ink.core.model.InkFollowToggleResponseDto
import net.igng.ink.core.model.InkFollowingAuthorsDto
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLibraryProgressDto
import net.igng.ink.core.model.InkLibraryStatsDto
import net.igng.ink.core.model.InkLocalProgressMergeEntry
import net.igng.ink.core.model.InkMaterialRepoFileDto
import net.igng.ink.core.model.InkMaterialRepoTreeDto
import net.igng.ink.core.model.InkMergeLocalProgressRequest
import net.igng.ink.core.model.InkMyModerationDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodesBatchDto
import net.igng.ink.core.model.InkOkResponseDto
import net.igng.ink.core.model.InkRatingSubmitResponseDto
import net.igng.ink.core.model.InkReaderBundleDto
import net.igng.ink.core.model.InkReadingHeartbeatRequest
import net.igng.ink.core.model.InkReadingHeartbeatResponseDto
import net.igng.ink.core.model.InkReadingOpenDto
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkReadingResolveRequest
import net.igng.ink.core.model.InkReadingResolveResponseDto
import net.igng.ink.core.model.InkReadingStateDto
import net.igng.ink.core.model.InkReadingSyncBatchRequest
import net.igng.ink.core.model.InkReadingSyncBatchResponseDto
import net.igng.ink.core.model.InkReadingSyncRequest
import net.igng.ink.core.model.InkReadingSyncResponseDto
import net.igng.ink.core.model.InkRecommendResponseDto
import net.igng.ink.core.model.InkShelfWorkRefDto
import net.igng.ink.core.model.InkSubmitRatingRequest
import net.igng.ink.core.model.InkTagsResponseDto
import net.igng.ink.core.model.InkTelemetryBatchRequest
import net.igng.ink.core.model.InkWorkDetailDto
import net.igng.ink.core.model.InkWorksListDto

class InkDiscoverRepository(
    private val http: IgngHttpClient,
    private val swrCache: IgngSwrCache,
) {
    suspend fun fetchBootstrap(): ApiResult<InkBootstrapDto> =
        http.get("ink/bootstrap", requireAuth = false)

    suspend fun fetchBootstrapConditional(ifNoneMatch: String?): ApiResult<ConditionalJsonResponse<InkBootstrapDto>> =
        http.getConditional("ink/bootstrap", ifNoneMatch = ifNoneMatch, requireAuth = false)

    suspend fun listWorks(
        type: String? = null,
        q: String? = null,
        tag: String? = null,
        authorId: Int? = null,
        sortBy: String = "updated",
        includeAiFull: Boolean = false,
        cursor: String? = null,
        limit: Int = 24,
    ): ApiResult<InkWorksListDto> = http.get(
        path = "ink/works",
        query = buildWorksQuery(type, q, tag, authorId, sortBy, includeAiFull, cursor, limit),
        requireAuth = false,
        anonymous = authorId == null || authorId <= 0,
    )

    suspend fun listWorksConditional(
        type: String? = null,
        q: String? = null,
        tag: String? = null,
        authorId: Int? = null,
        sortBy: String = "updated",
        includeAiFull: Boolean = false,
        cursor: String? = null,
        limit: Int = 24,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkWorksListDto>> = http.getConditional(
        path = "ink/works",
        query = buildWorksQuery(type, q, tag, authorId, sortBy, includeAiFull, cursor, limit),
        ifNoneMatch = ifNoneMatch,
        requireAuth = false,
        anonymous = authorId == null || authorId <= 0,
    )

    suspend fun listRecommended(type: String? = null): ApiResult<InkRecommendResponseDto> =
        http.get(
            path = "ink/recommend",
            query = if (!type.isNullOrBlank()) mapOf("type" to type) else emptyMap(),
            requireAuth = false,
            anonymous = true,
        )

    suspend fun listRecommendedConditional(
        type: String? = null,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkRecommendResponseDto>> =
        http.getConditional(
            path = "ink/recommend",
            query = if (!type.isNullOrBlank()) mapOf("type" to type) else emptyMap(),
            ifNoneMatch = ifNoneMatch,
            requireAuth = false,
            anonymous = true,
        )

    suspend fun listTags(q: String? = null): ApiResult<InkTagsResponseDto> =
        http.get(
            path = "ink/tags",
            query = if (!q.isNullOrBlank()) mapOf("q" to q.trim()) else emptyMap(),
            requireAuth = false,
            anonymous = true,
        )

    suspend fun listTagsConditional(
        q: String? = null,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkTagsResponseDto>> =
        http.getConditional(
            path = "ink/tags",
            query = if (!q.isNullOrBlank()) mapOf("q" to q.trim()) else emptyMap(),
            ifNoneMatch = ifNoneMatch,
            requireAuth = false,
            anonymous = true,
        )

    suspend fun getAuthorPage(
        authorId: Int,
        type: String? = null,
        sortBy: String = "updated",
        cursor: String? = null,
    ): ApiResult<InkAuthorPageDto> = http.get(
        path = "ink/authors/$authorId",
        query = buildAuthorQuery(type, sortBy, cursor),
        requireAuth = false,
    )

    suspend fun getAuthorPageConditional(
        authorId: Int,
        type: String? = null,
        sortBy: String = "updated",
        cursor: String? = null,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkAuthorPageDto>> = http.getConditional(
        path = "ink/authors/$authorId",
        query = buildAuthorQuery(type, sortBy, cursor),
        ifNoneMatch = ifNoneMatch,
        requireAuth = false,
    )

    suspend fun toggleFollowAuthor(authorId: Int, follow: Boolean): ApiResult<InkFollowToggleResponseDto> {
        val res: ApiResult<InkFollowToggleResponseDto> = http.post(
            path = "ink/authors/$authorId/follow",
            body = InkFollowAuthorRequest(follow = follow),
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.patchAndPersist<InkAuthorPageDto>(
                key = InkCacheKeys.authorPage(authorId),
                scope = IgngCacheScope.SESSION_AWARE,
                diskCodec = InkDiskCodecs.authorPage(authorId),
            ) { current ->
                val delta = if (current.following == res.data.following) 0 else if (res.data.following) 1 else -1
                current.copy(
                    following = res.data.following,
                    followers = (current.followers + delta).coerceAtLeast(0),
                )
            }
            if (!res.data.following) {
                swrCache.patchAndPersist<InkFollowingAuthorsDto>(
                    key = InkCacheKeys.FOLLOWING_AUTHORS,
                    scope = IgngCacheScope.USER_ONLY,
                    diskCodec = InkDiskCodecs.FOLLOWING_AUTHORS,
                ) { current ->
                    current.copy(authors = current.authors.filterNot { it.id == authorId })
                }
            }
            swrCache.markStale(InkCacheTags.AUTHORS, InkCacheTags.LIBRARY, InkCacheTags.BOOTSTRAP)
        }
        return res
    }

    suspend fun listFollowingAuthors(): ApiResult<InkFollowingAuthorsDto> =
        http.get("ink/me/following-authors", requireAuth = true)

    suspend fun listFollowingAuthorsConditional(
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkFollowingAuthorsDto>> =
        http.getConditional("ink/me/following-authors", ifNoneMatch = ifNoneMatch, requireAuth = true)

    private fun buildWorksQuery(
        type: String?,
        q: String?,
        tag: String?,
        authorId: Int?,
        sortBy: String,
        includeAiFull: Boolean,
        cursor: String?,
        limit: Int,
    ): Map<String, String?> = buildMap {
        if (!type.isNullOrBlank()) put("type", type)
        if (!q.isNullOrBlank()) put("q", q.trim())
        if (!tag.isNullOrBlank()) put("tag", tag.trim())
        if (authorId != null && authorId > 0) put("author_id", authorId.toString())
        put("sort_by", sortBy)
        if (includeAiFull) put("include_ai_full", "true")
        if (!cursor.isNullOrBlank()) put("cursor", cursor)
        put("limit", limit.toString())
    }

    private fun buildAuthorQuery(
        type: String?,
        sortBy: String,
        cursor: String?,
    ): Map<String, String?> = buildMap {
        if (!type.isNullOrBlank()) put("type", type)
        put("sort_by", sortBy)
        if (!cursor.isNullOrBlank()) put("cursor", cursor)
    }
}

class InkLibraryRepository(
    private val http: IgngHttpClient,
    private val swrCache: IgngSwrCache,
) {
    suspend fun getLibrary(): ApiResult<InkLibraryDto> =
        http.get("ink/library", requireAuth = true)

    suspend fun getLibraryConditional(ifNoneMatch: String?): ApiResult<ConditionalJsonResponse<InkLibraryDto>> =
        http.getConditional("ink/library", ifNoneMatch = ifNoneMatch, requireAuth = true)

    suspend fun getReadingStats(days: Int = 30): ApiResult<InkLibraryStatsDto> =
        http.get("ink/library/stats", query = mapOf("days" to days.toString()), requireAuth = true)

    suspend fun getReadingStatsConditional(
        days: Int = 30,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkLibraryStatsDto>> =
        http.getConditional(
            path = "ink/library/stats",
            query = mapOf("days" to days.toString()),
            ifNoneMatch = ifNoneMatch,
            requireAuth = true,
        )

    suspend fun mergeLocalProgress(entries: List<InkLocalProgressMergeEntry>): ApiResult<InkOkResponseDto> {
        if (entries.isEmpty()) return ApiResult.Success(InkOkResponseDto(true))
        val res: ApiResult<InkOkResponseDto> = http.post(
            path = "ink/library/merge",
            body = InkMergeLocalProgressRequest(entries = entries),
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.STATS)
        }
        return res
    }

    suspend fun syncReadingProgressBatch(
        request: InkReadingSyncBatchRequest,
    ): ApiResult<InkReadingSyncBatchResponseDto> {
        if (request.items.isEmpty()) return ApiResult.Success(InkReadingSyncBatchResponseDto())
        val res: ApiResult<InkReadingSyncBatchResponseDto> = http.post(
            path = "ink/reading/sync-batch",
            body = request,
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.STATS)
        }
        return res
    }

    suspend fun removeHistoryItem(workId: Int): ApiResult<Unit> {
        val res = http.deleteNoContent(
            path = "ink/library/history",
            query = mapOf("work_id" to workId.toString()),
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            optimisticRemoveHistory(workId)
            swrCache.markStale(InkCacheTags.LIBRARY)
        }
        return res
    }

    suspend fun clearAllHistory(): ApiResult<Unit> {
        val res = http.deleteNoContent(path = "ink/library/history", requireAuth = true)
        if (res is ApiResult.Success) {
            optimisticClearHistory()
            swrCache.markStale(InkCacheTags.LIBRARY)
        }
        return res
    }

    suspend fun setFavorite(workId: Int, favorite: Boolean): ApiResult<InkFavoriteResponseDto> {
        val res: ApiResult<InkFavoriteResponseDto> = http.post(
            path = "ink/works/$workId/favorite",
            body = InkFavoriteRequest(favorite = favorite),
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            if (!res.data.favorite) {
                optimisticRemoveFavorite(workId)
            }
            swrCache.patchAndPersist<InkWorkDetailDto>(
                key = InkCacheKeys.workDetail(workId),
                scope = IgngCacheScope.SESSION_AWARE,
                diskCodec = InkDiskCodecs.workDetail(workId),
            ) { detail -> detail.copy(favorite = res.data.favorite) }
            swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.work(workId), InkCacheTags.BOOTSTRAP)
        }
        return res
    }

    suspend fun markSeen(workId: Int): ApiResult<InkOkResponseDto> {
        optimisticMarkSeen(workId)
        val res: ApiResult<InkOkResponseDto> = http.postEmpty(
            path = "ink/works/$workId/seen",
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.markStale(InkCacheTags.BOOTSTRAP)
        }
        return res
    }

    suspend fun listBookmarks(workId: Int): ApiResult<InkBookmarksResponseDto> =
        http.get("ink/works/$workId/bookmarks", requireAuth = true)

    suspend fun listBookmarksConditional(
        workId: Int,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkBookmarksResponseDto>> = http.getConditional(
        path = "ink/works/$workId/bookmarks",
        ifNoneMatch = ifNoneMatch,
        requireAuth = true,
    )

    suspend fun createBookmark(
        workId: Int,
        request: InkCreateBookmarkRequest,
    ): ApiResult<InkCreateBookmarkResponseDto> {
        val res: ApiResult<InkCreateBookmarkResponseDto> = http.post(
            path = "ink/works/$workId/bookmarks",
            body = request,
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            upsertCachedBookmark(workId, res.data.bookmark)
        }
        return res
    }

    suspend fun deleteBookmark(workId: Int, bookmarkId: Long): ApiResult<Unit> {
        val res = http.deleteNoContent(
            path = "ink/works/$workId/bookmarks/$bookmarkId",
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            removeCachedBookmark(workId, bookmarkId)
        }
        return res
    }

    private fun upsertCachedBookmark(workId: Int, bookmark: InkBookmarkDto) {
        val key = InkCacheKeys.bookmarks(workId)
        val codec = InkDiskCodecs.bookmarks(workId)
        val existing = swrCache.peek<InkBookmarksResponseDto>(key, scope = IgngCacheScope.USER_ONLY)
        if (existing == null) {
            swrCache.put(
                key = key,
                data = InkBookmarksResponseDto(bookmarks = listOf(bookmark)),
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf(InkCacheTags.BOOKMARKS, InkCacheTags.work(workId)),
                diskCodec = codec,
            )
        } else {
            swrCache.patchAndPersist<InkBookmarksResponseDto>(
                key = key,
                scope = IgngCacheScope.USER_ONLY,
                diskCodec = codec,
            ) { cur ->
                val next = listOf(bookmark) + cur.bookmarks.filterNot { it.id == bookmark.id }
                cur.copy(bookmarks = next.take(200))
            }
        }
        swrCache.markKeyStale(key)
    }

    private fun removeCachedBookmark(workId: Int, bookmarkId: Long) {
        val key = InkCacheKeys.bookmarks(workId)
        swrCache.patchAndPersist<InkBookmarksResponseDto>(
            key = key,
            scope = IgngCacheScope.USER_ONLY,
            diskCodec = InkDiskCodecs.bookmarks(workId),
        ) { cur ->
            cur.copy(bookmarks = cur.bookmarks.filterNot { it.id == bookmarkId })
        }
        swrCache.markKeyStale(key)
    }

    fun optimisticMarkSeen(workId: Int) {
        swrCache.patchAndPersist<InkLibraryDto>(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            diskCodec = InkDiskCodecs.LIBRARY,
        ) { lib ->
            if (lib.favorites.none { it.id == workId && it.hasUpdate }) {
                lib
            } else {
                lib.copy(
                    favorites = lib.favorites.map { fav ->
                        if (fav.id == workId) fav.copy(hasUpdate = false) else fav
                    },
                )
            }
        }
    }

    fun optimisticRemoveFavorite(workId: Int) {
        swrCache.patchAndPersist<InkLibraryDto>(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            diskCodec = InkDiskCodecs.LIBRARY,
        ) { lib ->
            val next = lib.favorites.filterNot { it.id == workId }
            if (next.size == lib.favorites.size) lib else lib.copy(favorites = next)
        }
    }

    fun optimisticRemoveHistory(workId: Int) {
        swrCache.patchAndPersist<InkLibraryDto>(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            diskCodec = InkDiskCodecs.LIBRARY,
        ) { lib ->
            val next = lib.progress.filterNot { it.work.id == workId }
            if (next.size == lib.progress.size) lib else lib.copy(progress = next)
        }
    }

    fun optimisticClearHistory() {
        swrCache.patchAndPersist<InkLibraryDto>(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            diskCodec = InkDiskCodecs.LIBRARY,
        ) { lib ->
            if (lib.progress.isEmpty()) lib else lib.copy(progress = emptyList())
        }
    }

    /**
     * Immediately reflects the latest reading position inside the cached bookshelf snapshot
     * AND work detail snapshot (and persists both to disk) so leaving the reader or opening
     * WorkDetail updates "继续阅读" and chapter progress on Frame 0 with zero loading bar.
     */
    fun optimisticUpdateReadingProgress(
        workId: Int,
        workTitle: String,
        workType: String,
        coverUrl: String?,
        authorName: String?,
        nodeId: String,
        nodeTitle: String?,
        nodeIndex: Int?,
        nodeTotal: Int?,
        secondsDelta: Int,
        positionNodeId: String = nodeId,
        blockId: String? = null,
        offset: Double = 0.0,
        cursorSeq: Long? = null,
        readingEpoch: Int? = null,
        activeLocator: InkCanonicalLocatorDto? = null,
        furthestLocator: InkCanonicalLocatorDto? = null,
        markWorkDetailStale: Boolean = true,
    ) {
        val canonicalPosNodeId = positionNodeId.ifBlank { nodeId }
        val nowIso = Instant.now().toString()
        swrCache.patchAndPersist<InkLibraryDto>(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            diskCodec = InkDiskCodecs.LIBRARY,
        ) { lib ->
            val existingProgress = lib.progress.firstOrNull { it.work.id == workId }
            val existingFav = lib.favorites.firstOrNull { it.id == workId }
            val baseWorkRef = existingProgress?.work ?: existingFav?.let { fav ->
                InkShelfWorkRefDto(
                    id = fav.id,
                    type = fav.type,
                    title = fav.title,
                    status = fav.status,
                    visibility = fav.visibility,
                    editionVersion = fav.editionVersion,
                    available = fav.available,
                    accessState = fav.accessState,
                    statusReason = fav.statusReason,
                    coverUrl = fav.coverUrl,
                    author = fav.author,
                    nodeCount = fav.nodeCount,
                    firstNodeId = fav.firstNodeId,
                )
            } ?: InkShelfWorkRefDto(
                id = workId,
                type = workType.ifBlank { "MANUSCRIPT" },
                title = workTitle.ifBlank { "作品 #$workId" },
                coverUrl = coverUrl,
                author = authorName?.takeIf { it.isNotBlank() }?.let { InkAuthorBriefDto(nickname = it) },
                nodeCount = nodeTotal ?: 0,
                firstNodeId = nodeId,
            )

            val updatedProgress = InkLibraryProgressDto(
                work = baseWorkRef,
                nodeId = canonicalPosNodeId,
                readNodeId = canonicalPosNodeId,
                nodeTitle = nodeTitle ?: existingProgress?.nodeTitle,
                nodeIndex = nodeIndex ?: existingProgress?.nodeIndex,
                nodeTotal = nodeTotal ?: existingProgress?.nodeTotal,
                seconds = (existingProgress?.seconds ?: 0) + secondsDelta.coerceAtLeast(0),
                completedNodeCount = existingProgress?.completedNodeCount ?: 0,
                isFinished = existingProgress?.isFinished ?: false,
                cursorSeq = maxOf(existingProgress?.cursorSeq ?: 0L, cursorSeq ?: 0L),
                readingEpoch = readingEpoch ?: existingProgress?.readingEpoch ?: 1,
                activeLocator = activeLocator ?: existingProgress?.activeLocator,
                furthestLocator = furthestLocator ?: existingProgress?.furthestLocator,
                lastReadAt = nowIso,
                updatedAt = nowIso,
            )

            val nextProgress = listOf(updatedProgress) + lib.progress.filterNot { it.work.id == workId }
            val nextFavorites = lib.favorites.map { fav ->
                if (fav.id == workId) {
                    fav.copy(readNodeId = canonicalPosNodeId, hasProgress = true, hasUpdate = false)
                } else {
                    fav
                }
            }
            lib.copy(progress = nextProgress, favorites = nextFavorites)
        }
        swrCache.patchAndPersist<InkWorkDetailDto>(
            key = InkCacheKeys.workDetail(workId),
            scope = IgngCacheScope.SESSION_AWARE,
            diskCodec = InkDiskCodecs.workDetail(workId),
        ) { detail ->
            val nextSeq = maxOf(detail.cursorSeq, cursorSeq ?: 0L)
            detail.copy(
                cursorSeq = nextSeq,
                readingEpoch = readingEpoch ?: detail.readingEpoch,
                activeLocator = activeLocator ?: detail.activeLocator,
                furthestLocator = furthestLocator ?: detail.furthestLocator,
                position = InkReadingPositionDto(
                    nodeId = canonicalPosNodeId,
                    blockId = blockId,
                    offset = offset.coerceIn(0.0, 1.0),
                ),
            )
        }
        if (markWorkDetailStale) {
            swrCache.markKeyStale(InkCacheKeys.workDetail(workId))
        }
        swrCache.markStale(InkCacheTags.STATS)
    }
}

class InkWorkRepository(
    private val http: IgngHttpClient,
    private val swrCache: IgngSwrCache,
    private val offlineStorage: InkOfflineStorage? = null,
) {
    suspend fun getWorkDetail(workId: Int, atNode: String? = null): ApiResult<InkWorkDetailDto> =
        http.get(
            path = "ink/works/$workId",
            query = if (!atNode.isNullOrBlank()) mapOf("at_node" to atNode) else emptyMap(),
            requireAuth = false,
        )

    private val speculativeNodeFetch = Semaphore(1)

    fun isNodeOfflineAvailable(workId: Int, nodeId: String): Boolean =
        offlineStorage?.isNodeDownloaded(workId, nodeId) == true

    suspend fun readOfflineWorkDetail(workId: Int): InkWorkDetailDto? =
        offlineStorage?.readWorkDetail(workId)

    suspend fun readOfflineWorkDetailRaw(workId: Int): String? =
        offlineStorage?.readWorkDetailRaw(workId)

    private fun canReadNodeAnonymously(workId: Int, nodeId: String? = null, targetIds: List<String> = emptyList()): Boolean {
        val cached = swrCache.peek<InkWorkDetailDto>(
            key = InkCacheKeys.workDetail(workId),
            scope = IgngCacheScope.SESSION_AWARE,
        )?.data ?: return false
        if (cached.visibility != "PUBLIC") return false
        if (cached.isOwner) return false
        if (cached.moderation.level != "NORMAL") return false
        if (!nodeId.isNullOrBlank() && cached.reviews[nodeId]?.level == "BANNED") return false
        if (targetIds.any { cached.reviews[it]?.level == "BANNED" }) return false
        return true
    }

    /**
     * Fetches work metadata + initial chapter + optional bookmarks in a single round-trip
     * (`GET /api/v1/ink/works/{work_id}/reader-bundle`) and seeds [swrCache] + disk caches
     * so downstream readers and bookmark observers hydrate in 0 ms without duplicate HTTP calls.
     */
    suspend fun getReaderBundle(
        workId: Int,
        nodeId: String? = null,
        includeBookmarks: Boolean = false,
    ): ApiResult<InkReaderBundleDto> = withContext(Dispatchers.Default) {
        val query = buildMap {
            if (!nodeId.isNullOrBlank()) put("node_id", nodeId)
            if (includeBookmarks) put("include_bookmarks", "1")
        }
        val res: ApiResult<InkReaderBundleDto> = http.get(
            path = "ink/works/$workId/reader-bundle",
            query = query,
            requireAuth = false,
        )
        if (res is ApiResult.Success) {
            val bundle = res.data
            swrCache.put(
                key = InkCacheKeys.workDetail(workId),
                scope = IgngCacheScope.SESSION_AWARE,
                data = bundle.work,
                tags = setOf(InkCacheTags.WORKS, InkCacheTags.work(workId)),
                diskCodec = InkDiskCodecs.workDetail(workId),
            )
            val bundleNode = bundle.node
            val actualNodeId = bundleNode?.node?.id?.takeIf { it.isNotBlank() } ?: bundle.resolvedNodeId
            if (bundleNode != null && !actualNodeId.isNullOrBlank()) {
                swrCache.put(
                    key = InkCacheKeys.nodeDetail(workId, actualNodeId),
                    scope = IgngCacheScope.SESSION_AWARE,
                    data = bundleNode,
                    tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
                    diskCodec = InkDiskCodecs.chapterNode(workId, actualNodeId),
                )
            }
            if (includeBookmarks) {
                swrCache.put(
                    key = InkCacheKeys.bookmarks(workId),
                    scope = IgngCacheScope.USER_ONLY,
                    data = InkBookmarksResponseDto(bookmarks = bundle.bookmarks),
                    tags = setOf(InkCacheTags.BOOKMARKS, InkCacheTags.work(workId)),
                    diskCodec = InkDiskCodecs.bookmarks(workId),
                )
            }
        }
        res
    }

    fun peekNode(workId: Int, nodeId: String): InkNodeDetailDto? {
        if (nodeId.isBlank()) return null
        return swrCache.peek<InkNodeDetailDto>(
            key = InkCacheKeys.nodeDetail(workId, nodeId),
            scope = IgngCacheScope.SESSION_AWARE,
        )?.data
    }

    fun peekFreshNode(workId: Int, nodeId: String): InkNodeDetailDto? =
        swrCache.peek<InkNodeDetailDto>(InkCacheKeys.nodeDetail(workId, nodeId), IgngCacheScope.SESSION_AWARE)
            ?.takeIf { it.isFresh(System.currentTimeMillis(), InkCachePolicies.Node) }
            ?.data

    /**
     * Returns cached chapter payload from memory, then persistent offline library storage,
     * falling back to bounded content disk cache so adjacent chapter previews and offline
     * cross-chapter page turns work seamlessly with zero network latency.
     */
    suspend fun hydrateNode(workId: Int, nodeId: String): InkNodeDetailDto? = withContext(Dispatchers.Default) {
        if (nodeId.isBlank()) return@withContext null
        peekNode(workId, nodeId)?.let { return@withContext it }
        offlineStorage?.readNode(workId, nodeId)?.let { offlineNode ->
            seedInMemoryNode(workId, nodeId, offlineNode)
            return@withContext offlineNode
        }
        swrCache.hydrateFromDisk(
            key = InkCacheKeys.nodeDetail(workId, nodeId),
            scope = IgngCacheScope.SESSION_AWARE,
            tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
            diskCodec = InkDiskCodecs.chapterNode(workId, nodeId),
        )?.data
    }

    private fun seedInMemoryNode(workId: Int, nodeId: String, payload: InkNodeDetailDto) {
        swrCache.put(
            key = InkCacheKeys.nodeDetail(workId, nodeId),
            scope = IgngCacheScope.SESSION_AWARE,
            data = payload,
            tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
            diskCodec = null,
        )
    }

    fun updateCachedNode(workId: Int, nodeId: String, payload: InkNodeDetailDto) {
        if (nodeId.isBlank()) return
        swrCache.put(
            key = InkCacheKeys.nodeDetail(workId, nodeId),
            scope = IgngCacheScope.SESSION_AWARE,
            data = payload,
            tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
            diskCodec = InkDiskCodecs.chapterNode(workId, nodeId),
        )
    }

    suspend fun getWorkDetailConditional(
        workId: Int,
        atNode: String? = null,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkWorkDetailDto>> =
        http.getConditional(
            path = "ink/works/$workId",
            query = if (!atNode.isNullOrBlank()) mapOf("at_node" to atNode) else emptyMap(),
            ifNoneMatch = ifNoneMatch,
            requireAuth = false,
        )

    suspend fun getWorkDetailCached(
        workId: Int,
        atNode: String? = null,
        forceRefresh: Boolean = false,
    ): ApiResult<InkWorkDetailDto> {
        val fetched = swrCache.fetchConditional(
            key = InkCacheKeys.workDetail(workId, atNode),
            scope = IgngCacheScope.SESSION_AWARE,
            policy = if (atNode.isNullOrBlank()) InkCachePolicies.WorkDetail else InkCachePolicies.Supplemental,
            tags = setOf(InkCacheTags.WORKS, InkCacheTags.work(workId)),
            force = forceRefresh,
            diskCodec = InkDiskCodecs.workDetail(workId, atNode),
            legacyRawProvider = if (atNode.isNullOrBlank()) {
                { offlineStorage?.readWorkDetailRaw(workId) }
            } else {
                null
            },
        ) { etag ->
            getWorkDetailConditional(workId, atNode = atNode, ifNoneMatch = etag).toConditionalFetchResult()
        }
        val apiRes = fetched.toApiResult("作品加载失败")
        if (apiRes is ApiResult.Failure && atNode.isNullOrBlank() && apiRes.error.isNetworkOrServer) {
            offlineStorage?.readWorkDetail(workId)?.let { offlineWork ->
                swrCache.put(
                    key = InkCacheKeys.workDetail(workId, null),
                    scope = IgngCacheScope.SESSION_AWARE,
                    data = offlineWork,
                    tags = setOf(InkCacheTags.WORKS, InkCacheTags.work(workId)),
                    diskCodec = null,
                )
                return ApiResult.Success(offlineWork)
            }
        }
        return apiRes
    }

    suspend fun getNode(
        workId: Int,
        nodeId: String,
        forceRefresh: Boolean = false,
        speculative: Boolean = false,
    ): ApiResult<InkNodeDetailDto> = withContext(Dispatchers.Default) {
        if (!forceRefresh) {
            offlineStorage?.readNode(workId, nodeId)?.let { offlineNode ->
                seedInMemoryNode(workId, nodeId, offlineNode)
                return@withContext ApiResult.Success(offlineNode)
            }
        }
        val key = InkCacheKeys.nodeDetail(workId, nodeId)
        val fetched = swrCache.fetchConditional(
            key = key,
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.Node,
            tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
            force = forceRefresh,
            diskCodec = InkDiskCodecs.chapterNode(workId, nodeId),
            awaitDiskWrite = false,
        ) { etag ->
            if (speculative && !speculativeNodeFetch.tryAcquire()) {
                return@fetchConditional Result.failure(ApiException(-1, "reader.prefetch_busy", "正在准备相邻章节"))
            }
            try {
                val preferAnonymous = canReadNodeAnonymously(workId, nodeId = nodeId)
                val first = http.getConditional<InkNodeDetailDto>(
                    path = "ink/works/$workId/nodes/$nodeId",
                    ifNoneMatch = etag,
                    requireAuth = false,
                    anonymous = preferAnonymous,
                )
                val finalResult = if (
                    preferAnonymous &&
                    first is ApiResult.Failure &&
                    first.error.statusCode in setOf(401, 403, 404)
                ) {
                    http.getConditional<InkNodeDetailDto>(
                        path = "ink/works/$workId/nodes/$nodeId",
                        ifNoneMatch = etag,
                        requireAuth = false,
                        anonymous = false,
                    )
                } else {
                    first
                }
                finalResult.toConditionalFetchResult()
            } finally {
                if (speculative) speculativeNodeFetch.release()
            }
        }
        val apiRes = fetched.toApiResult("章节加载失败")
        if (apiRes is ApiResult.Failure && apiRes.error.isNetworkOrServer) {
            offlineStorage?.readNode(workId, nodeId)?.let { offlineNode ->
                seedInMemoryNode(workId, nodeId, offlineNode)
                return@withContext ApiResult.Success(offlineNode)
            }
        }
        apiRes
    }

    /**
     * Fetches up to 35 chapter/episode payloads in a single Client API v1 batch request
     * (`GET /api/v1/ink/works/{work_id}/nodes?ids=...`). Used by the offline download engine.
     */
    suspend fun fetchNodesBatch(
        workId: Int,
        nodeIds: List<String>,
    ): ApiResult<InkNodesBatchDto> {
        val clean = nodeIds.filter { it.isNotBlank() }.distinct().take(35)
        if (clean.isEmpty()) return ApiResult.Success(InkNodesBatchDto())
        return http.get(
            path = "ink/works/$workId/nodes",
            query = mapOf("ids" to clean.joinToString(",")),
            requireAuth = false,
        )
    }

    /**
     * Batch-prefetches adjacent chapters while skipping any chapter already fresh in memory or disk
     * cache, eliminating redundant network requests during continuous reading.
     *
     * @return true when every requested candidate is fresh/cached or the batch request succeeded;
     * false when the batch request failed (callers may retry once).
     */
    suspend fun prefetchNodes(workId: Int, nodeIds: List<String>): Boolean = withContext(Dispatchers.Default) {
        if (!swrCache.isPrefetchAllowed()) return@withContext false
        val candidates = nodeIds.filter { it.isNotBlank() }.distinct().take(12)
        if (candidates.isEmpty()) return@withContext true
        val tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId))
        val targets = candidates.filterNot { nid ->
            offlineStorage?.isNodeDownloaded(workId, nid) == true ||
                swrCache.isCachedAndFresh(
                    key = InkCacheKeys.nodeDetail(workId, nid),
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = InkCachePolicies.Node,
                    tags = tags,
                    diskCodec = InkDiskCodecs.chapterNode(workId, nid),
                )
        }
        if (targets.isEmpty()) return@withContext true
        val preferAnonymous = canReadNodeAnonymously(workId, targetIds = targets)
        val firstRes: ApiResult<InkNodesBatchDto> = http.get(
            path = "ink/works/$workId/nodes",
            query = mapOf("ids" to targets.joinToString(",")),
            requireAuth = false,
            anonymous = preferAnonymous,
        )
        val res: ApiResult<InkNodesBatchDto> = if (
            preferAnonymous &&
            firstRes is ApiResult.Failure &&
            firstRes.error.statusCode in setOf(401, 403, 404)
        ) {
            http.get(
                path = "ink/works/$workId/nodes",
                query = mapOf("ids" to targets.joinToString(",")),
                requireAuth = false,
                anonymous = false,
            )
        } else {
            firstRes
        }
        if (res is ApiResult.Success) {
            val batchMeta = res.data.mediaMeta
            val batchDelivery = res.data.mediaDelivery
            val batchUrls = res.data.mediaUrls
            res.data.nodes.forEach { (nid, payload) ->
                val enriched = if (
                    (payload.mediaMeta.isEmpty() && batchMeta.isNotEmpty()) ||
                    (payload.mediaDelivery.isEmpty() && batchDelivery.isNotEmpty()) ||
                    (payload.mediaUrls.isEmpty() && batchUrls.isNotEmpty())
                ) {
                    payload.copy(
                        mediaMeta = if (payload.mediaMeta.isEmpty()) batchMeta else payload.mediaMeta,
                        mediaDelivery = if (payload.mediaDelivery.isEmpty()) batchDelivery else payload.mediaDelivery,
                        mediaUrls = if (payload.mediaUrls.isEmpty()) batchUrls else payload.mediaUrls,
                    )
                } else {
                    payload
                }
                swrCache.put(
                    key = InkCacheKeys.nodeDetail(workId, nid),
                    scope = IgngCacheScope.SESSION_AWARE,
                    data = enriched,
                    tags = tags,
                    diskCodec = InkDiskCodecs.chapterNode(workId, nid),
                )
            }
        }
        res is ApiResult.Success
    }

    suspend fun openReadingSession(workId: Int): ApiResult<InkReadingOpenDto> =
        http.postEmpty("ink/works/$workId/reading", requireAuth = true)

    suspend fun sendHeartbeat(workId: Int, request: InkReadingHeartbeatRequest): ApiResult<InkReadingHeartbeatResponseDto> =
        http.patch("ink/works/$workId/reading", body = request, requireAuth = true)

    suspend fun getReadingState(
        workId: Int,
        minSeq: Long = 0L,
        deviceId: String? = null,
    ): ApiResult<InkReadingStateDto> = http.get(
        path = "ink/works/$workId/reading/state",
        query = buildMap {
            if (minSeq > 0L) put("min_seq", minSeq.toString())
            if (!deviceId.isNullOrBlank()) put("device_id", deviceId)
        },
        requireAuth = true,
    )

    suspend fun syncReadingProgress(
        workId: Int,
        request: InkReadingSyncRequest,
    ): ApiResult<InkReadingSyncResponseDto> =
        http.post("ink/works/$workId/reading/sync", body = request, requireAuth = true)

    suspend fun resolveReadingConflict(
        workId: Int,
        request: InkReadingResolveRequest,
    ): ApiResult<InkReadingResolveResponseDto> =
        http.post("ink/works/$workId/reading/resolve", body = request, requireAuth = true)

    suspend fun sendTelemetry(workId: Int, request: InkTelemetryBatchRequest): ApiResult<InkOkResponseDto> =
        http.post("ink/works/$workId/telemetry", body = request, requireAuth = false)

    suspend fun listComments(
        workId: Int,
        targetType: String = "WORK",
        nodeId: String? = null,
        blockId: String? = null,
        characterId: String? = null,
        includeSpoilers: Boolean = false,
        cursor: String? = null,
    ): ApiResult<InkCommentsResponseDto> = http.get(
        path = "ink/works/$workId/comments",
        query = buildMap {
            put("target_type", targetType)
            if (!nodeId.isNullOrBlank()) put("node_id", nodeId)
            if (!blockId.isNullOrBlank()) put("block_id", blockId)
            if (!characterId.isNullOrBlank()) put("character_id", characterId)
            if (includeSpoilers) put("include_spoilers", "true")
            if (!cursor.isNullOrBlank()) put("cursor", cursor)
        },
        requireAuth = false,
    )

    suspend fun createComment(workId: Int, request: InkCreateCommentRequest): ApiResult<InkCommentItemDto> {
        val res: ApiResult<InkCommentItemDto> = http.post(
            path = "ink/works/$workId/comments",
            body = request,
            requireAuth = true,
        )
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.COMMENTS, InkCacheTags.NODES, InkCacheTags.work(workId))
        return res
    }

    suspend fun toggleCommentLike(workId: Int, commentId: Int, liked: Boolean): ApiResult<InkCommentLikeResponseDto> =
        http.post(
            path = "ink/works/$workId/comments/$commentId/like",
            body = InkCommentLikeRequest(liked = liked),
            requireAuth = true,
        )

    suspend fun markCommentSpoiler(workId: Int, commentId: Int): ApiResult<InkOkResponseDto> =
        http.postEmpty("ink/works/$workId/comments/$commentId/spoiler", requireAuth = true)

    suspend fun submitRating(workId: Int, request: InkSubmitRatingRequest): ApiResult<InkRatingSubmitResponseDto> {
        val res: ApiResult<InkRatingSubmitResponseDto> = http.post(
            path = "ink/works/$workId/ratings",
            body = request,
            requireAuth = true,
        )
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.COMMENTS, InkCacheTags.WORKS, InkCacheTags.work(workId))
        return res
    }

    suspend fun submitReport(workId: Int, request: InkCreateReportRequest): ApiResult<InkOkResponseDto> =
        http.post("ink/works/$workId/reports", body = request, requireAuth = true)

    suspend fun listEssays(workId: Int, scope: String? = null, nodeId: String? = null): ApiResult<InkEssaysResponseDto> =
        http.get(
            path = "ink/works/$workId/essays",
            query = buildMap {
                if (!scope.isNullOrBlank()) put("scope", scope)
                if (!nodeId.isNullOrBlank()) put("node_id", nodeId)
            },
            requireAuth = false,
        )

    suspend fun listEssaysConditional(
        workId: Int,
        scope: String? = null,
        nodeId: String? = null,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkEssaysResponseDto>> =
        http.getConditional(
            path = "ink/works/$workId/essays",
            query = buildMap {
                if (!scope.isNullOrBlank()) put("scope", scope)
                if (!nodeId.isNullOrBlank()) put("node_id", nodeId)
            },
            ifNoneMatch = ifNoneMatch,
            requireAuth = false,
        )

    suspend fun getEssay(workId: Int, essayId: Int): ApiResult<InkEssayDetailDto> =
        http.get("ink/works/$workId/essays/$essayId", requireAuth = false)

    suspend fun getEssayConditional(
        workId: Int,
        essayId: Int,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkEssayDetailDto>> =
        http.getConditional(
            path = "ink/works/$workId/essays/$essayId",
            ifNoneMatch = ifNoneMatch,
            requireAuth = false,
        )

    suspend fun getMaterialRepoTree(workId: Int, refresh: Boolean = false): ApiResult<InkMaterialRepoTreeDto> =
        http.get(
            path = "ink/works/$workId/material-repo",
            query = buildMap {
                put("action", "tree")
                if (refresh) put("refresh", "true")
            },
            requireAuth = false,
        )

    suspend fun getMaterialRepoTreeCached(workId: Int, forceRefresh: Boolean = false): ApiResult<InkMaterialRepoTreeDto> {
        val fetched = swrCache.fetch(
            key = InkCacheKeys.materialRepoTree(workId),
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.MaterialTree,
            tags = setOf(InkCacheTags.MATERIAL_REPO, InkCacheTags.work(workId)),
            force = forceRefresh,
            diskCodec = InkDiskCodecs.materialRepoTree(workId),
        ) {
            getMaterialRepoTree(workId, refresh = forceRefresh).toKotlinResult()
        }
        return fetched.toApiResult("素材仓库读取失败")
    }

    suspend fun getMaterialRepoFile(workId: Int, path: String): ApiResult<InkMaterialRepoFileDto> =
        http.get(
            path = "ink/works/$workId/material-repo",
            query = mapOf("action" to "file", "path" to path),
            requireAuth = false,
        )

    suspend fun getMaterialRepoFileCached(
        workId: Int,
        path: String,
        forceRefresh: Boolean = false,
    ): ApiResult<InkMaterialRepoFileDto> {
        val fetched = swrCache.fetch(
            key = InkCacheKeys.materialRepoFile(workId, path),
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.MaterialFile,
            tags = setOf(InkCacheTags.MATERIAL_REPO, InkCacheTags.work(workId)),
            force = forceRefresh,
            diskCodec = InkDiskCodecs.materialRepoFile(workId, path),
        ) {
            getMaterialRepoFile(workId, path).toKotlinResult()
        }
        return fetched.toApiResult("文件读取失败")
    }

    suspend fun getMyModeration(): ApiResult<InkMyModerationDto> =
        http.get("ink/me/moderation", requireAuth = true)

    suspend fun getMyModerationConditional(
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkMyModerationDto>> =
        http.getConditional("ink/me/moderation", ifNoneMatch = ifNoneMatch, requireAuth = true)

    suspend fun submitAppeal(request: InkCreateAppealRequest): ApiResult<InkOkResponseDto> {
        val res: ApiResult<InkOkResponseDto> = http.post("ink/appeals", body = request, requireAuth = true)
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.APPEALS)
        return res
    }

    private fun <T> Result<T>.toApiResult(fallbackMessage: String): ApiResult<T> = fold(
        onSuccess = { ApiResult.Success(it) },
        onFailure = { err ->
            if (err is ApiException) ApiResult.Failure(err)
            else ApiResult.Failure(ApiException(0, "network.error", err.message ?: fallbackMessage))
        },
    )
}
