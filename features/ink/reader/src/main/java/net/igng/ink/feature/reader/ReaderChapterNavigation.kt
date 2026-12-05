package net.igng.ink.feature.reader

import net.igng.ink.core.model.InkNodeDetailDto

internal data class ReaderChapterRequest(
    val token: Long,
    val nodeId: String,
    val fromEnd: Boolean = false,
    val restore: PendingChapterRestore? = null,
    val jump: ReaderJumpAnchor? = null,
    val forceRefresh: Boolean = false,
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
    ): ReaderChapterTransition.Loading = ReaderChapterTransition.Loading(
        ReaderChapterRequest(++nextToken, nodeId, fromEnd, restore, jump, forceRefresh),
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
