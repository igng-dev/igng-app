package net.igng.ink.core.data

import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngSwrCache
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngHttpClient
import net.igng.ink.core.model.InkAuthorPageDto
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkCommentItemDto
import net.igng.ink.core.model.InkCommentLikeRequest
import net.igng.ink.core.model.InkCommentLikeResponseDto
import net.igng.ink.core.model.InkCommentsResponseDto
import net.igng.ink.core.model.InkCreateAppealRequest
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
import net.igng.ink.core.model.InkReadingHeartbeatRequest
import net.igng.ink.core.model.InkReadingHeartbeatResponseDto
import net.igng.ink.core.model.InkReadingOpenDto
import net.igng.ink.core.model.InkRecommendResponseDto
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
        query = buildMap {
            if (!type.isNullOrBlank()) put("type", type)
            if (!q.isNullOrBlank()) put("q", q.trim())
            if (!tag.isNullOrBlank()) put("tag", tag.trim())
            if (authorId != null && authorId > 0) put("author_id", authorId.toString())
            put("sort_by", sortBy)
            if (includeAiFull) put("include_ai_full", "true")
            if (!cursor.isNullOrBlank()) put("cursor", cursor)
            put("limit", limit.toString())
        },
        requireAuth = false,
    )

    suspend fun listRecommended(type: String? = null): ApiResult<InkRecommendResponseDto> =
        http.get(
            path = "ink/recommend",
            query = if (!type.isNullOrBlank()) mapOf("type" to type) else emptyMap(),
            requireAuth = false,
        )

    suspend fun listTags(q: String? = null): ApiResult<InkTagsResponseDto> =
        http.get(
            path = "ink/tags",
            query = if (!q.isNullOrBlank()) mapOf("q" to q.trim()) else emptyMap(),
            requireAuth = false,
        )

    suspend fun getAuthorPage(
        authorId: Int,
        type: String? = null,
        sortBy: String = "updated",
        cursor: String? = null,
    ): ApiResult<InkAuthorPageDto> = http.get(
        path = "ink/authors/$authorId",
        query = buildMap {
            if (!type.isNullOrBlank()) put("type", type)
            put("sort_by", sortBy)
            if (!cursor.isNullOrBlank()) put("cursor", cursor)
        },
        requireAuth = false,
    )

    suspend fun toggleFollowAuthor(authorId: Int, follow: Boolean): ApiResult<InkFollowToggleResponseDto> {
        val res: ApiResult<InkFollowToggleResponseDto> = http.post(
            path = "ink/authors/$authorId/follow",
            body = InkFollowAuthorRequest(follow = follow),
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.markStale(InkCacheTags.AUTHORS, InkCacheTags.LIBRARY, InkCacheTags.BOOTSTRAP)
        }
        return res
    }

    suspend fun listFollowingAuthors(): ApiResult<InkFollowingAuthorsDto> =
        http.get("ink/me/following-authors", requireAuth = true)
}

class InkLibraryRepository(
    private val http: IgngHttpClient,
    private val swrCache: IgngSwrCache,
) {
    suspend fun getLibrary(): ApiResult<InkLibraryDto> =
        http.get("ink/library", requireAuth = true)

    suspend fun getReadingStats(days: Int = 30): ApiResult<InkLibraryStatsDto> =
        http.get("ink/library/stats", query = mapOf("days" to days.toString()), requireAuth = true)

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

    suspend fun removeHistoryItem(workId: Int): ApiResult<Unit> {
        val res = http.deleteNoContent(
            path = "ink/library/history",
            query = mapOf("work_id" to workId.toString()),
            requireAuth = true,
        )
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.LIBRARY)
        return res
    }

    suspend fun clearAllHistory(): ApiResult<Unit> {
        val res = http.deleteNoContent(path = "ink/library/history", requireAuth = true)
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.LIBRARY)
        return res
    }

    suspend fun setFavorite(workId: Int, favorite: Boolean): ApiResult<InkFavoriteResponseDto> {
        val res: ApiResult<InkFavoriteResponseDto> = http.post(
            path = "ink/works/$workId/favorite",
            body = InkFavoriteRequest(favorite = favorite),
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.WORKS, InkCacheTags.BOOTSTRAP)
        }
        return res
    }

    suspend fun markSeen(workId: Int): ApiResult<InkOkResponseDto> {
        val res: ApiResult<InkOkResponseDto> = http.postEmpty(
            path = "ink/works/$workId/seen",
            requireAuth = true,
        )
        if (res is ApiResult.Success) {
            swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.BOOTSTRAP)
        }
        return res
    }
}

class InkWorkRepository(
    private val http: IgngHttpClient,
    private val swrCache: IgngSwrCache,
) {
    suspend fun getWorkDetail(workId: Int, atNode: String? = null): ApiResult<InkWorkDetailDto> =
        http.get(
            path = "ink/works/$workId",
            query = if (!atNode.isNullOrBlank()) mapOf("at_node" to atNode) else emptyMap(),
            requireAuth = false,
        )

    fun peekNode(workId: Int, nodeId: String): InkNodeDetailDto? {
        if (nodeId.isBlank()) return null
        return swrCache.peek<InkNodeDetailDto>(
            key = InkCacheKeys.nodeDetail(workId, nodeId),
            scope = IgngCacheScope.SESSION_AWARE,
        )?.data
    }

    fun updateCachedNode(workId: Int, nodeId: String, payload: InkNodeDetailDto) {
        if (nodeId.isBlank()) return
        swrCache.put(
            key = InkCacheKeys.nodeDetail(workId, nodeId),
            scope = IgngCacheScope.SESSION_AWARE,
            data = payload,
            tags = setOf(InkCacheTags.NODES),
            diskCodec = InkDiskCodecs.chapterNode(workId, nodeId),
        )
    }

    suspend fun getNode(workId: Int, nodeId: String, forceRefresh: Boolean = false): ApiResult<InkNodeDetailDto> {
        val key = InkCacheKeys.nodeDetail(workId, nodeId)
        val fetched = swrCache.fetch(
            key = key,
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.Node,
            tags = setOf(InkCacheTags.NODES),
            force = forceRefresh,
            diskCodec = InkDiskCodecs.chapterNode(workId, nodeId),
        ) {
            when (val res = http.get<InkNodeDetailDto>("ink/works/$workId/nodes/$nodeId", requireAuth = false)) {
                is ApiResult.Success -> Result.success(res.data)
                is ApiResult.Failure -> Result.failure(res.error)
            }
        }
        return fetched.fold(
            onSuccess = { ApiResult.Success(it) },
            onFailure = { err ->
                if (err is net.igng.core.network.ApiException) ApiResult.Failure(err)
                else ApiResult.Failure(net.igng.core.network.ApiException(0, "network.error", err.message ?: "章节加载失败"))
            },
        )
    }

    suspend fun prefetchNodes(workId: Int, nodeIds: List<String>) {
        val targets = nodeIds.filter { it.isNotBlank() }.distinct().take(12)
        if (targets.isEmpty()) return
        val res: ApiResult<InkNodesBatchDto> = http.get(
            path = "ink/works/$workId/nodes",
            query = mapOf("ids" to targets.joinToString(",")),
            requireAuth = false,
        )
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
                    tags = setOf(InkCacheTags.NODES),
                    diskCodec = InkDiskCodecs.chapterNode(workId, nid),
                )
            }
        }
    }

    suspend fun openReadingSession(workId: Int): ApiResult<InkReadingOpenDto> =
        http.postEmpty("ink/works/$workId/reading", requireAuth = true)

    suspend fun sendHeartbeat(workId: Int, request: InkReadingHeartbeatRequest): ApiResult<InkReadingHeartbeatResponseDto> =
        http.patch("ink/works/$workId/reading", body = request, requireAuth = true)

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
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.COMMENTS, InkCacheTags.NODES)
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
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.COMMENTS, InkCacheTags.WORKS)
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

    suspend fun getEssay(workId: Int, essayId: Int): ApiResult<InkEssayDetailDto> =
        http.get("ink/works/$workId/essays/$essayId", requireAuth = false)

    suspend fun getMaterialRepoTree(workId: Int, refresh: Boolean = false): ApiResult<InkMaterialRepoTreeDto> =
        http.get(
            path = "ink/works/$workId/material-repo",
            query = buildMap {
                put("action", "tree")
                if (refresh) put("refresh", "true")
            },
            requireAuth = false,
        )

    suspend fun getMaterialRepoFile(workId: Int, path: String): ApiResult<InkMaterialRepoFileDto> =
        http.get(
            path = "ink/works/$workId/material-repo",
            query = mapOf("action" to "file", "path" to path),
            requireAuth = false,
        )

    suspend fun getMyModeration(): ApiResult<InkMyModerationDto> =
        http.get("ink/me/moderation", requireAuth = true)

    suspend fun submitAppeal(request: InkCreateAppealRequest): ApiResult<InkOkResponseDto> {
        val res: ApiResult<InkOkResponseDto> = http.post("ink/appeals", body = request, requireAuth = true)
        if (res is ApiResult.Success) swrCache.markStale(InkCacheTags.APPEALS)
        return res
    }
}
