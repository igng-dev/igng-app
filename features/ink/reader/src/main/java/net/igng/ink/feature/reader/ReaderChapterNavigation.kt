package net.igng.ink.feature.reader

import kotlinx.coroutines.CompletableDeferred
import net.igng.core.network.ApiException
import net.igng.ink.core.data.revokesInkWork
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNovelFlipMode

internal enum class ReaderRevocation { NONE, WORK, VISIBLE_NODE, OTHER_NODE }

internal fun readerRevocation(error: ApiException, requestedId: String, visibleId: String?): ReaderRevocation =
    when {
        error.revokesInkWork -> ReaderRevocation.WORK
        error.statusCode !in setOf(403, 404) -> ReaderRevocation.NONE
        requestedId == visibleId -> ReaderRevocation.VISIBLE_NODE
        else -> ReaderRevocation.OTHER_NODE
    }

internal sealed interface NovelTurnGesture {
    data class Tap(val yFraction: Float) : NovelTurnGesture
    data class Drag(val velocityX: Float, val velocityY: Float) : NovelTurnGesture
    data object VolumeKey : NovelTurnGesture
    data object ChapterButton : NovelTurnGesture
}

internal data class NovelChapterTurn(
    val sourceEpoch: Long,
    val layout: NovelLayoutSpec,
    val mode: InkNovelFlipMode,
    val gesture: NovelTurnGesture,
)

internal class PreparedNovelChapterTurn(
    val request: ReaderChapterRequest,
    val target: NovelChapterPeek,
    val confirmedLimited: Boolean,
    val requireFresh: Boolean,
) {
    val finished = CompletableDeferred<Boolean>()
}

internal data class ReaderChapterRequest(
    val token: Long,
    val nodeId: String,
    val fromEnd: Boolean = false,
    val restore: PendingChapterRestore? = null,
    val jump: ReaderJumpAnchor? = null,
    val forceRefresh: Boolean = false,
    /** +1 when the user moved to the immediately following chapter, -1 for the previous one, 0 otherwise. */
    val direction: Int = 0,
    val turn: NovelChapterTurn? = null,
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
        turn: NovelChapterTurn? = null,
    ): ReaderChapterTransition.Loading = ReaderChapterTransition.Loading(
        ReaderChapterRequest(++nextToken, nodeId, fromEnd, restore, jump, forceRefresh, direction, turn),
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

/** Prefer the chapter payload's neighbor; the directory provides a fallback. */
internal fun resolveReaderNeighbor(
    chapter: InkNodeDetailDto?,
    readableIds: List<String>,
    direction: Int,
): String? {
    if (chapter == null || direction == 0) return null
    val explicit = if (direction < 0) chapter.previous else chapter.next
    if (!explicit.isNullOrBlank() && explicit != chapter.node.id) return explicit
    val index = readableIds.indexOf(chapter.node.id)
    return if (index >= 0) readableIds.getOrNull(index + direction) else null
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
 * Guard shared by speculative drawing and direct reuse of a prepared chapter.
 */
internal fun isPreparedChapterPeekEligible(
    currentNodeId: String?,
    candidate: InkNodeDetailDto,
    workReviewLevel: String?,
    confirmedLimited: Boolean = false,
): Boolean {
    if (candidate.redirectNodeId != null || candidate.requiresWarning) return false
    if (candidate.limited && !confirmedLimited) return false
    if (candidate.review.level != "PASSED" &&
        !(candidate.review.level == "LIMITED" && confirmedLimited)
    ) return false
    if (workReviewLevel == "BANNED" || (workReviewLevel == "LIMITED" && !confirmedLimited)) return false
    return currentNodeId != candidate.node.id
}
