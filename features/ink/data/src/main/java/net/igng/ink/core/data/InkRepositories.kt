package net.igng.ink.core.data

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngFreshnessPolicy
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
import net.igng.ink.core.model.InkCoverResponseDto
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
import net.igng.ink.core.model.InkLibraryFavoriteDto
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
    private val onLibraryPage: suspend (InkLibraryDto, String) -> Unit = { _, _ -> },
    private val onRemoved: suspend (Int, String) -> Unit = { _, _ -> },
) {
    suspend fun getLibrary(): ApiResult<InkLibraryDto> = when (val result = getLibraryConditional(null)) {
        is ApiResult.Failure -> result
        is ApiResult.Success -> when (val response = result.data) {
            is ConditionalJsonResponse.Modified -> ApiResult.Success(response.data)
            is ConditionalJsonResponse.NotModified -> ApiResult.Failure(ApiException(304, "client.unexpected_not_modified", "请刷新书架"))
        }
    }

    suspend fun getLibraryConditional(ifNoneMatch: String?): ApiResult<ConditionalJsonResponse<InkLibraryDto>> {
        val stamp = swrCache.sessionStamp.value
        val result = http.getConditional<InkLibraryDto>("ink/library", ifNoneMatch = ifNoneMatch, requireAuth = true)
        if (result !is ApiResult.Success) return result
        val response = result.data
        if (response !is ConditionalJsonResponse.Modified) return result
        val first = response.data
        if (stamp == swrCache.sessionStamp.value) onLibraryPage(first, stamp)
        var cursor = first.nextCursor?.takeIf { it.isNotBlank() } ?: return result
        val seen = mutableSetOf<String>()
        val revoked = mutableSetOf<Int>()
        fun recordDenials(page: InkLibraryDto) {
            page.favorites.forEach { if (!it.available) revoked.add(it.id) }
            page.personalWorks.forEach { if (!it.available) revoked.add(it.id) }
            page.progress.forEach { if (!it.work.available) revoked.add(it.work.id) }
        }
        recordDenials(first)
        val favorites = first.favorites.associateByTo(linkedMapOf()) { it.id }
        val progress = first.progress.associateByTo(linkedMapOf()) { it.work.id }
        val personal = first.personalWorks.associateByTo(linkedMapOf()) { it.id }
        while (true) {
            if (stamp != swrCache.sessionStamp.value || !seen.add(cursor)) {
                return ApiResult.Failure(ApiException(-1, "ink.library_changed", "书架已更新，请刷新"))
            }
            val page = when (val res = http.get<InkLibraryDto>(
                path = "ink/library", query = mapOf("cursor" to cursor), requireAuth = true,
            )) {
                is ApiResult.Success -> res.data
                is ApiResult.Failure -> return res
            }
            if (stamp != swrCache.sessionStamp.value) {
                return ApiResult.Failure(ApiException(-1, "ink.library_changed", "书架已更新，请刷新"))
            }
            recordDenials(page)
            onLibraryPage(page, stamp)
            page.favorites.associateByTo(favorites) { it.id }
            page.personalWorks.associateByTo(personal) { it.id }
            page.progress.associateByTo(progress) { it.work.id }
            cursor = page.nextCursor?.takeIf { it.isNotBlank() } ?: break
        }
        // Favorites, personal works and history advance independently. An access
        // loss in any one of them must replace stale metadata in the others.
        for (id in revoked) {
            val hidden = "该作品已不可访问"
            fun unavailable() = InkLibraryFavoriteDto(id = id, title = hidden, available = false, accessState = "UNAVAILABLE")
            if (favorites[id]?.available == true) favorites[id] = unavailable()
            if (personal[id]?.available == true) personal[id] = unavailable()
            if (progress[id]?.work?.available == true) {
                progress[id] = InkLibraryProgressDto(work = InkShelfWorkRefDto(
                    id = id, title = hidden, available = false, accessState = "UNAVAILABLE",
                ))
            }
        }
        // A first-page ETag cannot validate the rest of the shelf.
        val library = first.copy(
            favorites = favorites.values.toList(),
            progress = progress.values.toList(),
            personalWorks = personal.values.toList(),
            followingUpdates = first.followingUpdates.filterNot { it.id in revoked },
            nextCursor = null,
        )
        return ApiResult.Success(ConditionalJsonResponse.Modified(library))
    }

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

    suspend fun setFavorite(workId: Int, favorite: Boolean, confirmLimited: Boolean = false): ApiResult<InkFavoriteResponseDto> {
        val stamp = swrCache.sessionStamp.value
        val res: ApiResult<InkFavoriteResponseDto> = http.post(
            path = "ink/works/$workId/favorite",
            body = InkFavoriteRequest(favorite, confirmLimited = true.takeIf { favorite && confirmLimited }),
            requireAuth = true,
        )
        if (stamp != swrCache.sessionStamp.value) {
            return ApiResult.Failure(ApiException(-1, "ink.library_changed", "账号已切换，请刷新书架"))
        }
        if (res is ApiResult.Success) {
            http.reviewSession.forget(http.buildUrl("ink/works/$workId"))
            swrCache.evictByTag(InkCacheTags.work(workId))
            if (!res.data.favorite) {
                optimisticRemoveFavorite(workId)
                onRemoved(workId, stamp)
            }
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
                ?: lib.personalWorks.firstOrNull { it.id == workId }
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
                    coverDelivery = fav.coverDelivery,
                    limited = fav.limited,
                    recommendable = fav.recommendable,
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
            diskCodec = null,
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

val ApiException.revokesInkWork: Boolean
    get() = statusCode == 410 || (statusCode in setOf(403, 404) &&
        errorCode in setOf("ink.work_not_found", "ink.work_forbidden"))

class InkWorkRepository(
    private val http: IgngHttpClient,
    private val swrCache: IgngSwrCache,
    private val offlineStorage: InkOfflineStorage? = null,
) {
    private val chapterCache = Mutex()

    private fun verifiedText(work: InkWorkDetailDto, id: String, node: InkNodeDetailDto): Boolean =
        !work.isGallery && work.protectedOfflineUntil == null && work.reviews[id]?.level == "PASSED" &&
            work.canDownloadNode(id) &&
            node.node.id == id && node.editionVersion == work.editionVersion && node.permitsOffline &&
            node.review.level == "PASSED" && node.redirectNodeId == null &&
            node.mediaDelivery.isEmpty() && node.mediaUrls.isEmpty() && node.mediaMeta.isEmpty() &&
            node.pages.isEmpty() && node.node.blocks.none { it.mediaId != null || it.type == "image" }

    private suspend fun forgetText(workId: Int, id: String, stamp: String) {
        swrCache.removeSessionContent(InkDiskCodecs.chapterNode(workId, id, stamp).diskKey, stamp)
    }

    private suspend fun reconcileDenial(workId: Int, nodeIds: List<String>, error: ApiException) {
        if (error.statusCode !in setOf(403, 404, 410)) return
        val wholeWork = nodeIds.isEmpty() || error.revokesInkWork
        val stamp = swrCache.sessionStamp.value
        chapterCache.withLock {
            if (stamp != swrCache.sessionStamp.value) return
            if (wholeWork) {
                swrCache.evictByTag(InkCacheTags.work(workId))
                swrCache.removeSessionContent(InkDiskCodecs.chapterPrefix(workId), stamp, byPrefix = true)
            } else {
                nodeIds.forEach { id ->
                    swrCache.evict(InkCacheKeys.nodeDetail(workId, id))
                    forgetText(workId, id, stamp)
                }
            }
        }
    }

    private suspend fun reconcileWork(workId: Int, work: InkWorkDetailDto) {
        val stamp = swrCache.sessionStamp.value
        chapterCache.withLock {
            if (stamp != swrCache.sessionStamp.value) return
            // Do not lose a permitted sibling when refreshing a different chapter.
            swrCache.evictByTag(InkCacheTags.work(workId), InkCacheTags.WORKS, InkCacheTags.NODES) {
                work.id == workId && it is InkNodeDetailDto && verifiedText(work, it.node.id, it)
            }
            if (work.id != workId || !work.permitsOffline || work.permitsProtectedOffline || work.reviews.values.any {
                    it.level in setOf("HIDDEN", "BANNED", "LIMITED")
                }) {
                swrCache.removeSessionContent(InkDiskCodecs.chapterPrefix(workId), stamp, byPrefix = true)
            }
        }
    }

    suspend fun getWorkDetail(workId: Int, atNode: String? = null): ApiResult<InkWorkDetailDto> {
        val stamp = swrCache.sessionStamp.value
        return http.get<InkWorkDetailDto>(
            path = "ink/works/$workId",
            query = if (!atNode.isNullOrBlank()) mapOf("at_node" to atNode) else emptyMap(),
            requireAuth = false,
        ).also { result ->
            if (stamp != swrCache.sessionStamp.value) return@also
            when (result) {
                is ApiResult.Success -> reconcileWork(workId, result.data)
                is ApiResult.Failure -> reconcileDenial(workId, emptyList(), result.error)
            }
        }
    }

    private val speculativeNodeFetch = Semaphore(1)

    suspend fun readDownloadedNode(workId: Int, nodeId: String): InkNodeDetailDto? =
        offlineStorage?.readNode(workId, nodeId)

    fun isNodeOfflineAvailable(workId: Int, nodeId: String): Boolean =
        offlineStorage?.isNodeDownloaded(workId, nodeId) == true

    suspend fun readOfflineWorkDetail(workId: Int): InkWorkDetailDto? =
        offlineStorage?.readWorkDetail(workId)

    suspend fun readOfflineWorkDetailRaw(workId: Int): String? =
        offlineStorage?.readWorkDetailRaw(workId)

    /**
     * Only explicit downloads are eligible. A cover check carries the current viewer, edition,
     * shelf and access flags without transferring the directory or chapter bodies. It never
     * authorizes a new chapter, a new download, or a warning acknowledgement.
     */
    suspend fun openDownloadedWork(
        workId: Int,
        onLocal: (InkWorkDetailDto) -> Unit,
    ): ApiResult<InkWorkDetailDto>? {
        val storage = offlineStorage ?: return null
        val stamp = swrCache.sessionStamp.value
        val summary = storage.catalog.value[workId]?.takeIf { it.downloadedNodeCount > 0 } ?: return null
        val saved = storage.readWorkDetail(workId)?.takeIf {
            it.accessState == "ALLOW" && !it.requiresWarning && it.warningChallenge == null && it.editionVersion > 0 &&
                it.moderation.level !in setOf("HIDDEN", "BANNED")
        }?.copy(fromDownload = true) ?: return null
        if (stamp != swrCache.sessionStamp.value) return null

        val shelf = swrCache.peek<InkLibraryDto>(InkCacheKeys.LIBRARY, IgngCacheScope.USER_ONLY)
            ?.takeIf { !it.isFromDisk && it.isFresh(System.currentTimeMillis(), IgngFreshnessPolicy.Realtime) }
            ?.data
        val currentFavorite = shelf?.favorites?.firstOrNull { it.id == workId }
        val onShelf = saved.favorite && currentFavorite != null && currentFavorite.available &&
            currentFavorite.editionVersion == saved.editionVersion && currentFavorite.visibility == saved.visibility &&
            currentFavorite.limited == saved.limited && currentFavorite.coverDelivery?.display != "WARN_IMAGE"
        val ordinary = saved.permitsOnlinePreview && !saved.needsShelfConfirmation && saved.protectedOfflineUntil == null
        if ((ordinary || onShelf) && shelf?.allowsResume(workId) != false &&
            summary.editionVersion == saved.editionVersion && (currentFavorite == null || onShelf)
        ) onLocal(saved)

        val response = getCover(workId)
        if (stamp != swrCache.sessionStamp.value) {
            return ApiResult.Failure(ApiException(0, "ink.session_changed", "账号已切换"))
        }
        return when (response) {
            is ApiResult.Failure -> {
                if (response.error.isNetworkOrServer) ApiResult.Success(saved)
                else {
                    reconcileDenial(workId, emptyList(), response.error)
                    response
                }
            }
            is ApiResult.Success -> {
                val check = response.data
                if (check.viewerId != summary.downloadedByUserId ||
                    check.editionVersion != saved.editionVersion || check.visibility != saved.visibility ||
                    check.limited != saved.limited || check.favorite != saved.favorite ||
                    saved.needsShelfConfirmation ||
                    check.coverDelivery?.display == "WARN_IMAGE" || check.coverDelivery?.warningChallenge != null
                ) {
                    getWorkDetail(workId)
                } else {
                    // Never reuse a stale cover grant. The check can carry a new generation or
                    // an unavailable cover even when the work's published edition is unchanged.
                    val cover = check.coverDelivery
                    val coverId = saved.metadata.coverId
                    ApiResult.Success(saved.copy(
                        coverUrl = check.coverUrl,
                        coverDelivery = cover,
                        mediaDelivery = if (coverId == null) saved.mediaDelivery else saved.mediaDelivery - coverId,
                        mediaUrls = if (coverId == null) saved.mediaUrls else saved.mediaUrls - coverId,
                    ))
                }
            }
        }
    }

    fun shouldRecheckCover(workId: Int): Boolean =
        http.reviewSession.hasConfirmation(http.buildUrl("ink/works/$workId"), setOf("", "cover"))

    suspend fun getCover(workId: Int): ApiResult<InkCoverResponseDto> =
        http.get(path = "ink/works/$workId", query = mapOf("cover_only" to "true"), requireAuth = false)

    fun confirmReading(workId: Int, challenge: String?, subject: String = ""): Boolean =
        http.reviewSession.confirm(http.buildUrl("ink/works/$workId"), challenge, subject)

    /** A fresh bundle can warm this reading session, never a future visit or a different account. */
    suspend fun getReaderBundle(
        workId: Int,
        nodeId: String? = null,
        includeBookmarks: Boolean = false,
    ): ApiResult<InkReaderBundleDto> = withContext(Dispatchers.Default) {
        val query = buildMap {
            if (!nodeId.isNullOrBlank()) put("node_id", nodeId)
            put("include_bookmarks", includeBookmarks.toString())
        }
        val stamp = swrCache.sessionStamp.value
        val res: ApiResult<InkReaderBundleDto> = http.get(
            path = "ink/works/$workId/reader-bundle",
            query = query,
            requireAuth = false,
        )
        if (stamp != swrCache.sessionStamp.value) return@withContext res
        if (res is ApiResult.Failure) {
            reconcileDenial(workId, listOfNotNull(nodeId?.takeIf { it.isNotBlank() }), res.error)
        } else if (res is ApiResult.Success) {
            val bundle = res.data
            reconcileWork(workId, bundle.work)
            if (stamp != swrCache.sessionStamp.value || bundle.work.requiresWarning) return@withContext res
            swrCache.put(
                key = InkCacheKeys.workDetail(workId),
                scope = IgngCacheScope.SESSION_AWARE,
                data = bundle.work,
                tags = setOf(InkCacheTags.WORKS, InkCacheTags.work(workId)),
                diskCodec = null,
            )
            val bundleNode = bundle.node
            val actualNodeId = bundleNode?.node?.id?.takeIf { it.isNotBlank() } ?: bundle.resolvedNodeId
            if (bundleNode != null && !actualNodeId.isNullOrBlank()) {
                chapterCache.withLock {
                    if (stamp != swrCache.sessionStamp.value) return@withContext res
                    val persist = bundle.work.id == workId && verifiedText(bundle.work, actualNodeId, bundleNode)
                    if (!persist) forgetText(workId, actualNodeId, stamp)
                    if (stamp != swrCache.sessionStamp.value) return@withContext res
                    swrCache.put(
                        key = InkCacheKeys.nodeDetail(workId, actualNodeId),
                        scope = IgngCacheScope.SESSION_AWARE,
                        data = bundleNode,
                        tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
                        diskCodec = if (persist) InkDiskCodecs.chapterNode(workId, actualNodeId, stamp) else null,
                    )
                }
            }
            if (includeBookmarks && stamp == swrCache.sessionStamp.value) {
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
        )?.takeIf { !it.isFromDisk || it.isFresh(System.currentTimeMillis(), IgngFreshnessPolicy.Realtime) }?.data
    }

    fun peekRecentPublicText(workId: Int, nodeId: String, work: InkWorkDetailDto?): InkNodeDetailDto? {
        if (work == null || work.id != workId || !work.canPreviewNode(nodeId) || work.isGallery) return null
        val snapshot = swrCache.peek<InkNodeDetailDto>(InkCacheKeys.nodeDetail(workId, nodeId), IgngCacheScope.SESSION_AWARE)
            ?: return null
        if (!snapshot.isFresh(System.currentTimeMillis(), IgngFreshnessPolicy.Realtime)) return null
        // A local download is a fallback, not a fresh server decision. A disk hit
        // also needs an explicit, current directory verdict for this chapter.
        if (isNodeOfflineAvailable(workId, nodeId) || (snapshot.isFromDisk && (!work.offlineAllowed || work.reviews[nodeId]?.level != "PASSED"))) return null
        return snapshot.data.takeIf {
            it.node.id == nodeId && it.editionVersion == work.editionVersion && it.permitsOffline &&
                it.review.level == "PASSED" && it.redirectNodeId == null &&
                it.mediaDelivery.isEmpty() && it.mediaUrls.isEmpty() && it.mediaMeta.isEmpty() && it.pages.isEmpty() &&
                it.node.blocks.none { block -> block.mediaId != null || block.type == "image" }
        }
    }

    fun peekFreshNode(workId: Int, nodeId: String): InkNodeDetailDto? =
        swrCache.peek<InkNodeDetailDto>(InkCacheKeys.nodeDetail(workId, nodeId), IgngCacheScope.SESSION_AWARE)
            ?.takeIf { it.isFresh(System.currentTimeMillis(), IgngFreshnessPolicy.Realtime) }
            ?.data

    /** Cold text requires an explicit current directory verdict before it enters the observable slot. */
    suspend fun hydrateNode(
        workId: Int, nodeId: String, work: InkWorkDetailDto? = null,
    ): InkNodeDetailDto? = withContext(Dispatchers.Default) {
        if (nodeId.isBlank()) return@withContext null
        peekNode(workId, nodeId)?.takeIf { it.permitsOffline }?.let { return@withContext it }
        if (work?.id != workId || work.protectedOfflineUntil != null ||
            !work.canDownloadNode(nodeId) || work.reviews[nodeId]?.level != "PASSED") {
            return@withContext null
        }
        val stamp = swrCache.sessionStamp.value
        chapterCache.withLock {
            swrCache.hydrateVerifiedContent(
                InkCacheKeys.nodeDetail(workId, nodeId), setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
                InkDiskCodecs.chapterNode(workId, nodeId, stamp), stamp, IgngFreshnessPolicy.Realtime,
            ) { verifiedText(work, nodeId, it) }
            peekRecentPublicText(workId, nodeId, work)
        }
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
            diskCodec = null,
        )
    }

    suspend fun getWorkDetailConditional(
        workId: Int,
        atNode: String? = null,
        ifNoneMatch: String? = null,
    ): ApiResult<ConditionalJsonResponse<InkWorkDetailDto>> {
        val stamp = swrCache.sessionStamp.value
        return http.getConditional<InkWorkDetailDto>(
            path = "ink/works/$workId",
            query = if (!atNode.isNullOrBlank()) mapOf("at_node" to atNode) else emptyMap(),
            ifNoneMatch = ifNoneMatch,
            requireAuth = false,
        ).also { result ->
            if (stamp != swrCache.sessionStamp.value) return@also
            when (result) {
                is ApiResult.Success -> (result.data as? ConditionalJsonResponse.Modified)?.let { reconcileWork(workId, it.data) }
                is ApiResult.Failure -> reconcileDenial(workId, emptyList(), result.error)
            }
        }
    }

    suspend fun getWorkDetailCached(
        workId: Int,
        atNode: String? = null,
        forceRefresh: Boolean = false,
    ): ApiResult<InkWorkDetailDto> {
        val result = getWorkDetail(workId, atNode)
        if (result is ApiResult.Failure && atNode.isNullOrBlank() && !forceRefresh && result.error.isNetworkOrServer) {
            readOfflineWorkDetail(workId)?.let { return ApiResult.Success(it) }
        }
        return result
    }

    suspend fun getNode(
        workId: Int,
        nodeId: String,
        forceRefresh: Boolean = false,
        speculative: Boolean = false,
    ): ApiResult<InkNodeDetailDto> = withContext(Dispatchers.Default) {
        val stamp = swrCache.sessionStamp.value
        val key = InkCacheKeys.nodeDetail(workId, nodeId)
        val fetched = swrCache.fetchConditional(
            key = key,
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.Node,
            tags = setOf(InkCacheTags.NODES, InkCacheTags.work(workId)),
            force = true,
            diskCodec = null,
        ) { etag ->
            if (speculative && !speculativeNodeFetch.tryAcquire()) {
                return@fetchConditional Result.failure(ApiException(-1, "reader.prefetch_busy", "正在准备相邻章节"))
            }
            try {
                // Never downgrade a signed-in reader to the anonymous media preference here.
                val mayRevalidate = !forceRefresh && peekNode(workId, nodeId)?.permitsOffline == true
                http.getConditional<InkNodeDetailDto>(
                    path = "ink/works/$workId/nodes/$nodeId",
                    ifNoneMatch = if (mayRevalidate) etag else null,
                    requireAuth = false,
                ).toConditionalFetchResult()
            } finally {
                if (speculative) speculativeNodeFetch.release()
            }
        }
        val apiRes = fetched.toApiResult("章节加载失败")
        if (stamp != swrCache.sessionStamp.value) return@withContext apiRes
        when (apiRes) {
            is ApiResult.Success -> chapterCache.withLock {
                if (stamp == swrCache.sessionStamp.value) {
                    // A standalone network result supersedes the earlier bundle.
                    forgetText(workId, nodeId, stamp)
                }
            }
            is ApiResult.Failure -> reconcileDenial(workId, listOf(nodeId), apiRes.error)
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
        val stamp = swrCache.sessionStamp.value
        return http.get<InkNodesBatchDto>(
            path = "ink/works/$workId/nodes",
            query = mapOf("ids" to clean.joinToString(",")),
            requireAuth = false,
        ).also { result ->
            if (stamp != swrCache.sessionStamp.value) return@also
            when (result) {
                is ApiResult.Success -> clean.forEach { id ->
                    val node = result.data.nodes[id]
                    if (node == null || node.node.id != id || !node.permitsOffline) {
                        chapterCache.withLock {
                            if (stamp != swrCache.sessionStamp.value) return@also
                            swrCache.evict(InkCacheKeys.nodeDetail(workId, id))
                            forgetText(workId, id, stamp)
                        }
                    }
                }
                is ApiResult.Failure -> reconcileDenial(workId, clean, result.error)
            }
        }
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
                swrCache.isCachedAndFresh<InkNodeDetailDto>(
                    key = InkCacheKeys.nodeDetail(workId, nid),
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = InkCachePolicies.Node,
                    tags = tags,
                    diskCodec = null,
                )
        }
        if (targets.isEmpty()) return@withContext true
        val stamp = swrCache.sessionStamp.value
        val res = fetchNodesBatch(workId, targets)
        if (res is ApiResult.Success && stamp == swrCache.sessionStamp.value) {
            res.data.nodes.forEach { (nid, payload) ->
                if (nid in targets && nid == payload.node.id && payload.permitsOffline && payload.redirectNodeId == null &&
                    payload.editionVersion == res.data.editionVersion) {
                    // Never mix a sibling chapter's delivery or access context into this node.
                    seedInMemoryNode(workId, nid, payload)
                }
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
