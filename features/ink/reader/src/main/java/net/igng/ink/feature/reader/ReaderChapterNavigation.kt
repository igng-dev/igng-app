package net.igng.ink.feature.reader

import net.igng.ink.core.model.InkNodeDetailDto

internal data class ReaderChapterRequest(
    val token: Long,
    val nodeId: String,
    val fromEnd: Boolean = false,
    val restore: PendingChapterRestore? = null,
    val jump: ReaderJumpAnchor? = null,
    val forceRefresh: Boolean = false,
    /** +1 when the user moved to the immediately following chapter, -1 for the previous one, 0 otherwise. */
    val direction: Int = 0,
)

internal sealed interface ReaderChapterTransition {
    val request: ReaderChapterRequest

    data class Loading(override val request: ReaderChapterRequest) : ReaderChapterTransition

    data class Failed(
        override val request: ReaderChapterRequest,
        val message: String,
    ) : ReaderChapterTransition

    data class NeedsConfirmation(
        override val request: ReaderChapterRequest,
        val chapter: InkNodeDetailDto,
    ) : ReaderChapterTransition
}

/**
 * What the reader's chapter request is currently doing, surfaced to the paged reading stage so a
 * settled cross-chapter flip can keep holding its target page, roll back, or stay put.
 */
internal enum class ReaderChapterTurnState {
    IDLE,
    LOADING,
    FAILED,
}

/** A retained session accepts results only for the current chapter request. */
internal class ReaderChapterNavigation {

    private var nextToken = 0L

    fun start(
        nodeId: String,
        fromEnd: Boolean = false,
        restore: PendingChapterRestore? = null,
        jump: ReaderJumpAnchor? = null,
        forceRefresh: Boolean = false,
        direction: Int = 0,
    ): ReaderChapterTransition.Loading = ReaderChapterTransition.Loading(
        ReaderChapterRequest(++nextToken, nodeId, fromEnd, restore, jump, forceRefresh, direction),
    )

    fun retry(transition: ReaderChapterTransition, forceRefresh: Boolean): ReaderChapterTransition.Loading =
        ReaderChapterTransition.Loading(
            transition.request.copy(token = ++nextToken, forceRefresh = forceRefresh),
        )

    fun canPublish(transition: ReaderChapterTransition?, request: ReaderChapterRequest): Boolean =
        transition is ReaderChapterTransition.Loading && transition.request.token == request.token
}

internal fun appendReaderChapter(
    current: List<InkNodeDetailDto>,
    visibleId: String?,
    incoming: InkNodeDetailDto,
    capacity: Int,
): List<InkNodeDetailDto>? {
    if (current.any { it.node.id == incoming.node.id }) return null
    val trimCount = (current.size + 1 - capacity).coerceAtLeast(0)
    if (trimCount > current.indexOfFirst { it.node.id == visibleId }) return null
    return current.drop(trimCount) + incoming
}

/**
 * Resolves the neighbor-hop direction of a chapter navigation: +1 only when the target is
 * immediately after the currently visible chapter, -1 only when it is immediately before, 0 for
 * jumps (TOC, bookmarks, cloud sync) where keeping a neighbor peek would be wrong.
 */
internal fun resolveChapterHopDirection(
    readableIds: List<String>,
    fromNodeId: String?,
    targetNodeId: String,
): Int {
    if (fromNodeId.isNullOrBlank() || targetNodeId.isBlank()) return 0
    val fromIndex = readableIds.indexOf(fromNodeId)
    val targetIndex = readableIds.indexOf(targetNodeId)
    if (fromIndex < 0 || targetIndex < 0) return 0
    return when (targetIndex - fromIndex) {
        1 -> 1
        -1 -> -1
        else -> 0
    }
}

/**
 * Picks the neighbor frames that stay valid after a chapter commit.
 *
 * When the reader moved to an adjacent chapter, the chapter it just left becomes the peek for the
 * opposite direction (so immediately swiping back can still animate); the other side is unknown
 * until the bounded prefetch refreshes it. Non-adjacent jumps clear both sides.
 */
internal fun rotatePagedChapterPeeks(
    outgoing: NovelChapterPeek?,
    direction: Int,
): Pair<NovelChapterPeek?, NovelChapterPeek?> = when {
    outgoing == null || direction == 0 -> null to null
    direction > 0 -> outgoing to null
    else -> null to outgoing
}

/**
 * Pure guard deciding whether an already-prefetched adjacent chapter can be committed directly
 * without going through `ReaderChapterTransition.Loading` (used by `INSTANT` cross-chapter turns).
 */
internal fun isPreparedChapterPeekEligible(
    currentNodeId: String?,
    candidate: InkNodeDetailDto,
    workReviewLevel: String?,
): Boolean {
    if (candidate.redirectNodeId != null) return false
    if (candidate.review.level != "PASSED") return false
    if (workReviewLevel == "BANNED" || workReviewLevel == "LIMITED") return false
    return currentNodeId != candidate.node.id
}
