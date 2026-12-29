package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.igng.core.network.ApiException
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkCanonicalLocatorDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkWorkDetailDto

@Immutable
internal data class PendingChapterRestore(
    val episodeNodeId: String,
    val blockId: String? = null,
    val offset: Double = 0.0,
    val comicPageId: String? = null,
    val charOffset: Int? = null,
    val pageIndex: Int? = null,
    val textQuotePrefix: String? = null,
    val textQuoteExact: String? = null,
    val chapterProgress: Double = 0.0,
    val token: Long = 0L,
)

@Immutable
internal data class InChapterMemoryAnchor(
    val pageIndex: Int = 0,
    val blockId: String? = null,
    val charOffset: Int = 0,
    val offset: Double = 0.0,
    val scrollItemIndex: Int = 0,
    val scrollItemOffsetPx: Int = 0,
    val comicPageId: String? = null,
    val specialPageKey: String? = null,
)

internal data class ReaderScrollAnchor(val rowKey: String, val offsetPx: Int)

/**
 * Pure helper to select initial chapter/page when opening the reader in resume vs explicit mode.
 */
internal object ReaderResumeResolver {
    data class InitialTarget(
        val episodeNodeId: String?,
        val restore: PendingChapterRestore?,
    )

    fun resolveInitialTarget(
        explicitNode: Boolean,
        routeNodeId: String?,
        work: InkWorkDetailDto?,
        localNodeId: String?,
        localEpisodeNodeId: String?,
        localBlockId: String?,
        localOffset: Double,
        localPendingSync: Boolean,
        authenticated: Boolean,
        token: Long,
        localCharOffset: Int? = null,
        localPageIndex: Int? = null,
        localTextQuotePrefix: String? = null,
        localTextQuoteExact: String? = null,
        localChapterProgress: Double = 0.0,
    ): InitialTarget {
        if (explicitNode && !routeNodeId.isNullOrBlank()) {
            val ep = work?.resolveEpisodeNodeId(routeNodeId) ?: routeNodeId
            val comicPage = work?.resolveComicPageId(routeNodeId)
                ?: if (ep != routeNodeId) routeNodeId else null
            val restore = comicPage?.let {
                PendingChapterRestore(
                    episodeNodeId = ep,
                    comicPageId = it,
                    token = token,
                )
            }
            return InitialTarget(episodeNodeId = ep, restore = restore)
        }

        // Offline dirty read or guest mode: local record is the freshest source
        if ((!authenticated || localPendingSync) && !localNodeId.isNullOrBlank()) {
            val ep = work?.resolveEpisodeNodeId(localEpisodeNodeId ?: localNodeId)
                ?: localEpisodeNodeId?.takeIf { it.isNotBlank() }
                ?: localNodeId
            val comicPage = work?.resolveComicPageId(localNodeId)
                ?: if (work?.isGallery == true && localNodeId != ep) localNodeId else null
            return InitialTarget(
                episodeNodeId = ep,
                restore = PendingChapterRestore(
                    episodeNodeId = ep,
                    blockId = if (work?.isGallery == true) null else localBlockId,
                    offset = localOffset.coerceIn(0.0, 1.0),
                    comicPageId = comicPage,
                    charOffset = if (work?.isGallery == true) null else localCharOffset,
                    pageIndex = if (work?.isGallery == true) localPageIndex else null,
                    textQuotePrefix = if (work?.isGallery == true) null else localTextQuotePrefix,
                    textQuoteExact = if (work?.isGallery == true) null else localTextQuoteExact,
                    chapterProgress = localChapterProgress.coerceIn(0.0, 1.0),
                    token = token,
                ),
            )
        }

        // Prefer v2 activeLocator when present on work detail
        val activeLoc = work?.activeLocator?.takeIf { !it.nodeId.isNullOrBlank() || !it.episodeId.isNullOrBlank() }
        if (activeLoc != null) {
            val rawId = activeLoc.pageId?.takeIf { it.isNotBlank() }
                ?: activeLoc.nodeId?.takeIf { it.isNotBlank() }
                ?: activeLoc.episodeId!!
            val ep = activeLoc.episodeId?.takeIf { it.isNotBlank() }
                ?: work.resolveEpisodeNodeId(rawId)
                ?: rawId
            val comicPage = activeLoc.pageId?.takeIf { it.isNotBlank() }
                ?: work.resolveComicPageId(rawId)
                ?: if (work.isGallery && rawId != ep) rawId else null
            val frac = (if (work.isGallery) activeLoc.pageFraction else activeLoc.blockFraction)
                ?: work.position?.offset
                ?: 0.0
            return InitialTarget(
                episodeNodeId = ep,
                restore = PendingChapterRestore(
                    episodeNodeId = ep,
                    blockId = if (work.isGallery) null else (activeLoc.blockId ?: work.position?.blockId),
                    offset = frac.coerceIn(0.0, 1.0),
                    comicPageId = comicPage,
                    charOffset = if (work.isGallery) null else activeLoc.charOffset,
                    pageIndex = if (work.isGallery) activeLoc.pageIndex else null,
                    textQuotePrefix = if (work.isGallery) null else activeLoc.textQuote?.prefix,
                    textQuoteExact = if (work.isGallery) null else activeLoc.textQuote?.exact,
                    chapterProgress = (activeLoc.chapterProgress ?: 0.0).coerceIn(0.0, 1.0),
                    token = token,
                ),
            )
        }

        // Prefer work.position when available, pairing with local blockId/offset if same chapter
        val workPos = work?.position?.takeIf { !it.nodeId.isNullOrBlank() }
        if (workPos != null) {
            val rawId = workPos.nodeId!!
            val ep = work.resolveEpisodeNodeId(rawId) ?: rawId
            val comicPage = work.resolveComicPageId(rawId)
                ?: if (work.isGallery && rawId != ep) rawId else null
            return InitialTarget(
                episodeNodeId = ep,
                restore = PendingChapterRestore(
                    episodeNodeId = ep,
                    blockId = if (work.isGallery) null else workPos.blockId,
                    offset = workPos.offset.coerceIn(0.0, 1.0),
                    comicPageId = comicPage,
                    token = token,
                ),
            )
        }

        // Fallback to route hint (e.g. from Shelf/History) paired with local intra-chapter anchor if matching
        if (!routeNodeId.isNullOrBlank()) {
            val ep = work?.resolveEpisodeNodeId(routeNodeId) ?: routeNodeId
            val comicPage = work?.resolveComicPageId(routeNodeId)
                ?: if (work?.isGallery == true && routeNodeId != ep) routeNodeId else null
            val matchesLocal = !localNodeId.isNullOrBlank() && (localNodeId == routeNodeId || localEpisodeNodeId == ep)
            val restore = when {
                comicPage != null -> PendingChapterRestore(
                    episodeNodeId = ep,
                    comicPageId = comicPage,
                    offset = if (matchesLocal) localOffset else 0.0,
                    pageIndex = if (matchesLocal) localPageIndex else null,
                    chapterProgress = if (matchesLocal) localChapterProgress else 0.0,
                    token = token,
                )
                matchesLocal && (!localBlockId.isNullOrBlank() || localOffset > 0.0 || !localTextQuoteExact.isNullOrBlank()) -> PendingChapterRestore(
                    episodeNodeId = ep,
                    blockId = if (work?.isGallery == true) null else localBlockId,
                    offset = localOffset.coerceIn(0.0, 1.0),
                    charOffset = if (work?.isGallery == true) null else localCharOffset,
                    textQuotePrefix = if (work?.isGallery == true) null else localTextQuotePrefix,
                    textQuoteExact = if (work?.isGallery == true) null else localTextQuoteExact,
                    chapterProgress = localChapterProgress.coerceIn(0.0, 1.0),
                    token = token,
                )
                else -> null
            }
            return InitialTarget(episodeNodeId = ep, restore = restore)
        }

        // Local history fallback
        if (!localNodeId.isNullOrBlank()) {
            val ep = work?.resolveEpisodeNodeId(localEpisodeNodeId ?: localNodeId)
                ?: localEpisodeNodeId?.takeIf { it.isNotBlank() }
                ?: localNodeId
            val comicPage = work?.resolveComicPageId(localNodeId)
                ?: if (work?.isGallery == true && localNodeId != ep) localNodeId else null
            return InitialTarget(
                episodeNodeId = ep,
                restore = PendingChapterRestore(
                    episodeNodeId = ep,
                    blockId = if (work?.isGallery == true) null else localBlockId,
                    offset = localOffset.coerceIn(0.0, 1.0),
                    comicPageId = comicPage,
                    charOffset = if (work?.isGallery == true) null else localCharOffset,
                    pageIndex = if (work?.isGallery == true) localPageIndex else null,
                    textQuotePrefix = if (work?.isGallery == true) null else localTextQuotePrefix,
                    textQuoteExact = if (work?.isGallery == true) null else localTextQuoteExact,
                    chapterProgress = localChapterProgress.coerceIn(0.0, 1.0),
                    token = token,
                ),
            )
        }

        // First readable chapter/episode
        val first = work?.readableDirectoryNodes()?.firstOrNull()?.id
        return InitialTarget(episodeNodeId = first, restore = null)
    }
}

/**
 * ViewModel-retained state holder scoped to the Reader's `NavBackStackEntry`.
 * Survives pushing child destinations (Essays, WorkDetail, Backstage) and configuration changes
 * so returning to the reader never loses chapter or intra-chapter page/scroll position.
 */
internal class InkReaderSessionHolder(
    container: InkAppContainer,
    val workId: Int,
) {
    val tracker = ReadingHeartbeatTracker(container, workId)
    val frozenImageRegistry = ReaderFrozenImageRegistry()
    val novelPageLayouts = NovelPageLayouts(container.appScope)

    var work: InkWorkDetailDto? by mutableStateOf(null)
    var workError: String? by mutableStateOf(null)
    private val navigation = ReaderChapterNavigation()
    var transition: ReaderChapterTransition? by mutableStateOf(null)
        private set
    val targetNodeId: String?
        get() = transition?.request?.nodeId ?: nodeDetail?.node?.id

    var nodeDetail: InkNodeDetailDto? by mutableStateOf(null, referentialEqualityPolicy())
        private set
    var preparedNovelPages: PreparedNovelPages? by mutableStateOf(null, referentialEqualityPolicy())
        private set
    var visibleEpoch: Long by mutableLongStateOf(0L)
        private set

    // Prepared adjacent chapters for the paged cross-chapter turn. Kept only while prefetch owns
    // them; the reading stage validates their layout before rendering and otherwise falls back.
    var pagedPeekNext: NovelChapterPeek? by mutableStateOf(null, referentialEqualityPolicy())
        private set
    var pagedPeekPrev: NovelChapterPeek? by mutableStateOf(null, referentialEqualityPolicy())
        private set

    var startFromEndNodeId: String? by mutableStateOf(null)
        private set
    var undoJumpAnchor: ReaderJumpAnchor? by mutableStateOf(null)
    var pendingJumpAnchor: ReaderJumpAnchor? by mutableStateOf(null)
        private set
    private var jumpNonceSeq: Int = 1

    var workLoadAttempt by mutableIntStateOf(0)

    var pendingRestore: PendingChapterRestore? by mutableStateOf(null)
        private set
    private val _positionRevisionFlow = MutableStateFlow(0L)
    val positionRevisionFlow: StateFlow<Long> = _positionRevisionFlow.asStateFlow()

    /**
     * Latest bookmark snapshot at the visible page/block. Kept outside Compose snapshot state
     * because it is only read inside click/undo handlers (never during composition), preventing
     * full-screen recompositions on every page turn.
     */
    var currentBookmarkSnapshot: CurrentBookmarkSnapshot? = null
    var initialCloudSyncReady: Boolean by mutableStateOf(false)
    var hasUserNavigatedManually: Boolean by mutableStateOf(false)

    // Continuous scroll streams retained across child navigation (Essays / WorkDetail)
    var scrollNovelChapters: List<InkNodeDetailDto> by mutableStateOf(emptyList())
    var scrollComicEpisodes: List<InkNodeDetailDto> by mutableStateOf(emptyList())

    private var restoreTokenSeq: Long = 0L
    private var scrollAnchor: ReaderScrollAnchor? = null
    private val chapterAnchors = LinkedHashMap<String, InChapterMemoryAnchor>()

    var initialized: Boolean = false
    var lastPausedAtMs: Long = 0L
    var lastSyncedUserId: Long? = null

    /**
     * Active during cold reader open (`work == null`) while `GET /reader-bundle` is fetching
     * work metadata + initial chapter + bookmarks in one RTT, preventing duplicate `/nodes/{id}`
     * flights from racing on first composition.
     */
    @Volatile
    var initialBundleSignal: CompletableDeferred<Unit>? = if (work == null) CompletableDeferred() else null

    fun finishInitialBundle() {
        initialBundleSignal?.complete(Unit)
        initialBundleSignal = null
    }

    fun requestChapter(
        nodeId: String?,
        fromEnd: Boolean = false,
        restore: PendingChapterRestore? = null,
        jump: ReaderJumpAnchor? = null,
        forceRefresh: Boolean = false,
        direction: Int = 0,
        turn: NovelChapterTurn? = null,
    ) {
        if (nodeId.isNullOrBlank()) return
        val current = transition
        if (!forceRefresh && current is ReaderChapterTransition.Loading &&
            current.request.nodeId == nodeId && current.request.fromEnd == fromEnd &&
            current.request.restore == restore && current.request.jump == jump &&
            (current.request.turn == null) == (turn == null)
        ) return

        if (!forceRefresh && nodeDetail?.node?.id == nodeId) {
            transition = null
            pendingRestore = restore
            pendingJumpAnchor = null
            jump?.let { requestJumpAnchor(it.copy(nodeId = nodeId)) }
            return
        }

        transition = navigation.start(nodeId, fromEnd, restore, jump, forceRefresh, direction, turn)
    }

    /** Stores a prepared adjacent chapter for the paged cross-chapter turn preview. */
    var previewSessionStamp by mutableStateOf<String?>(null)
        private set

    fun resetPreviewsForSession(stamp: String) {
        if (previewSessionStamp == stamp) return
        previewSessionStamp = stamp
        pagedPeekPrev = null
        pagedPeekNext = null
    }

    fun retirePreview(nodeId: String) {
        if (pagedPeekPrev?.chapter?.node?.id == nodeId) pagedPeekPrev = null
        if (pagedPeekNext?.chapter?.node?.id == nodeId) pagedPeekNext = null
    }

    fun rememberPagedPeek(direction: Int, peek: NovelChapterPeek) {
        when {
            direction > 0 -> pagedPeekNext = peek
            direction < 0 -> pagedPeekPrev = peek
        }
    }

    fun retry(expected: ReaderChapterTransition, forceRefresh: Boolean = true) {
        if (transition?.request?.token == expected.request.token) {
            transition = navigation.retry(expected, forceRefresh)
        }
    }

    fun cancelTransition(token: Long? = null) {
        if (token == null || transition?.request?.token == token) transition = null
    }

    fun rememberVisiblePages(epoch: Long, chapter: InkNodeDetailDto, pages: PreparedNovelPages) {
        if (visibleEpoch == epoch && nodeDetail === chapter) preparedNovelPages = pages
    }

    fun isLoading(request: ReaderChapterRequest): Boolean = navigation.canPublish(transition, request)

    fun fail(request: ReaderChapterRequest, message: String) {
        if (isLoading(request)) transition = ReaderChapterTransition.Failed(request, message)
    }

    fun awaitConfirmation(request: ReaderChapterRequest, chapter: InkNodeDetailDto) {
        if (!isLoading(request)) return
        Snapshot.withMutableSnapshot {
            if (nodeDetail?.node?.id == chapter.node.id) clearDisplayedContent()
            transition = ReaderChapterTransition.NeedsConfirmation(request, chapter)
        }
    }

    fun blockVisibleWork(warning: InkWorkDetailDto? = null, message: String? = null) {
        Snapshot.withMutableSnapshot {
            clearDisplayedContent()
            transition = null
            work = warning
            workError = message
        }
    }

    /** Do not let a stale request clear a new page or a network failure erase the reader. */
    fun handleReadError(
        epoch: Long, nodeId: String, error: ApiException, request: ReaderChapterRequest? = null,
    ) {
        if (visibleEpoch != epoch || (request != null && !isLoading(request))) return
        val scope = readerRevocation(error, nodeId, nodeDetail?.node?.id)
        if (scope == ReaderRevocation.WORK) return blockVisibleWork(message = error.message)
        Snapshot.withMutableSnapshot {
            when (scope) {
                ReaderRevocation.VISIBLE_NODE -> {
                    clearDisplayedContent()
                    transition = ReaderChapterTransition.Failed(request ?: navigation.start(nodeId).request, error.message)
                }
                ReaderRevocation.OTHER_NODE -> {
                    retirePreview(nodeId)
                    scrollNovelChapters = scrollNovelChapters.filterNot { it.node.id == nodeId }
                    scrollComicEpisodes = scrollComicEpisodes.filterNot { it.node.id == nodeId }
                    if (request != null) fail(request, error.message)
                }
                ReaderRevocation.NONE, ReaderRevocation.WORK -> if (request != null) fail(request, error.message)
            }
        }
    }

    fun commitChapter(
        request: ReaderChapterRequest,
        chapter: InkNodeDetailDto,
        restore: PendingChapterRestore?,
        novelPages: PreparedNovelPages?,
        comic: Boolean,
    ): Boolean {
        if (!isLoading(request)) return false
        val outgoingDetail = nodeDetail
        val outgoingPages = preparedNovelPages
        Snapshot.withMutableSnapshot {
            val changed = outgoingDetail?.node?.id != chapter.node.id
            if (changed) {
                clearAnchor(chapter.node.id)
                scrollAnchor = null
            }
            // Installing the page model and every chapter-owned anchor is one snapshot.
            nodeDetail = chapter
            preparedNovelPages = novelPages
            visibleEpoch++
            pendingRestore = restore
            pendingJumpAnchor = null
            request.jump?.let { requestJumpAnchor(it.copy(nodeId = chapter.node.id)) }
            startFromEndNodeId = chapter.node.id.takeIf { request.fromEnd }
            if (comic) {
                val index = scrollComicEpisodes.indexOfFirst { it.node.id == chapter.node.id }
                scrollComicEpisodes = if (!changed && index >= 0) {
                    scrollComicEpisodes.toMutableList().apply { set(index, chapter) }
                } else listOf(chapter)
                scrollNovelChapters = emptyList()
            } else {
                val index = scrollNovelChapters.indexOfFirst { it.node.id == chapter.node.id }
                scrollNovelChapters = if (!changed && index >= 0) {
                    scrollNovelChapters.toMutableList().apply { set(index, chapter) }
                } else listOf(chapter)
                scrollComicEpisodes = emptyList()
            }
            if (changed) {
                val outgoingPeek = if (!comic && outgoingDetail != null && outgoingPages != null) {
                    NovelChapterPeek(outgoingDetail, outgoingPages)
                } else {
                    null
                }
                val (previousPeek, nextPeek) = rotatePagedChapterPeeks(outgoingPeek, request.direction.takeIf { chapter.node.id == request.nodeId } ?: 0)
                pagedPeekPrev = previousPeek
                pagedPeekNext = nextPeek
            }
            transition = null
        }
        return true
    }

    private fun clearDisplayedContent() {
        nodeDetail = null
        preparedNovelPages = null
        pagedPeekPrev = null
        pagedPeekNext = null
        visibleEpoch++
        scrollNovelChapters = emptyList()
        scrollComicEpisodes = emptyList()
        scrollAnchor = null
        tracker.clearViewportPosition()
    }

    fun updateVisibleRestriction(expectedEpoch: Long, chapter: InkNodeDetailDto) {
        if (visibleEpoch != expectedEpoch || nodeDetail?.node?.id != chapter.node.id) return
        val request = navigation.start(chapter.node.id).request
        Snapshot.withMutableSnapshot {
            clearDisplayedContent()
            transition = if (chapter.review.level == "BANNED") {
                ReaderChapterTransition.Failed(request, "该章节当前禁止查看")
            } else {
                ReaderChapterTransition.NeedsConfirmation(request, chapter)
            }
        }
    }

    fun updateVisibleChapter(chapter: InkNodeDetailDto) {
        if (nodeDetail !== chapter) {
            nodeDetail = chapter
            preparedNovelPages = null
        }
    }

    var navigationRevision = 0L
        private set
    private var lastPositionEpoch = -1L
    private var lastPosition: ReaderTrackedPosition? = null

    fun markUserNavigation() {
        hasUserNavigatedManually = true
        navigationRevision++
    }

    fun recordVisiblePosition(position: ReaderTrackedPosition) {
        val sameViewport = lastPositionEpoch == visibleEpoch
        if (sameViewport && lastPosition == position) return
        if (sameViewport) {
            markUserNavigation()
            cancelTransition()
        }
        lastPositionEpoch = visibleEpoch
        lastPosition = position
        tracker.updatePosition(position, navigationRevision)
        _positionRevisionFlow.value += 1L
    }

    fun nextRestoreToken(): Long {
        restoreTokenSeq += 1L
        return restoreTokenSeq
    }

    fun requestJumpAnchor(anchor: ReaderJumpAnchor) {
        jumpNonceSeq += 1
        pendingJumpAnchor = anchor.copy(nonce = jumpNonceSeq)
    }

    fun consumeJumpAnchorIfMatches(nonce: Int) {
        if (pendingJumpAnchor?.nonce == nonce) {
            pendingJumpAnchor = null
        }
    }

    fun consumeRestoreIfMatches(episodeNodeId: String, token: Long) {
        val cur = pendingRestore ?: return
        if (cur.episodeNodeId == episodeNodeId && cur.token == token) {
            pendingRestore = null
        }
    }

    fun rememberScrollAnchor(rowKey: String, offset: Int) {
        scrollAnchor = ReaderScrollAnchor(rowKey, offset)
    }

    fun getScrollAnchor(): ReaderScrollAnchor? = scrollAnchor

    fun clearScrollAnchor() {
        scrollAnchor = null
    }

    fun rememberAnchor(episodeNodeId: String, anchor: InChapterMemoryAnchor) {
        if (episodeNodeId.isBlank()) return
        chapterAnchors[episodeNodeId] = anchor
        while (chapterAnchors.size > 16) {
            val oldest = chapterAnchors.keys.firstOrNull() ?: break
            chapterAnchors.remove(oldest)
        }
    }

    fun getAnchor(episodeNodeId: String): InChapterMemoryAnchor? = chapterAnchors[episodeNodeId]

    fun clearAnchor(episodeNodeId: String) {
        chapterAnchors.remove(episodeNodeId)
    }

    private var indexedWork: InkWorkDetailDto? = null
    private var readableNodes: List<InkDirectoryNodeDto> = emptyList()

    fun currentReadableNodes(): List<InkDirectoryNodeDto> {
        val current = work
        if (indexedWork !== current) {
            indexedWork = current
            readableNodes = current?.readableDirectoryNodes().orEmpty()
        }
        return readableNodes
    }

    fun currentChapterIndex(nodeIdOverride: String? = nodeDetail?.node?.id): Int {
        val list = currentReadableNodes()
        if (list.isEmpty()) return 0
        val idx = list.indexOfFirst { it.id == nodeIdOverride }
        return if (idx >= 0) idx else 0
    }

    fun buildLocalMeta(
        nodeIdOverride: String? = nodeDetail?.node?.id,
        nodeDetailOverride: InkNodeDetailDto? = nodeDetail,
    ): ReadingHeartbeatTracker.LocalProgressMeta? {
        val w = work ?: return null
        val readable = w.readableDirectoryNodes()
        val idx = readable.indexOfFirst { it.id == nodeIdOverride }
        val resolvedIdx = if (idx >= 0) idx else 0
        val title = nodeDetailOverride?.takeIf { it.node.id == nodeIdOverride }
            ?.node?.let { InkFormatters.displayNodeTitle(it) }
            ?: readable.getOrNull(resolvedIdx)?.let { InkFormatters.displayNodeTitle(it) }
            ?: nodeDetailOverride?.node?.let { InkFormatters.displayNodeTitle(it) }
        return ReadingHeartbeatTracker.LocalProgressMeta(
            workTitle = w.title,
            workType = w.type,
            coverUrl = w.coverUrl,
            authorName = w.author.displayName,
            nodeTitle = title,
            nodeIndex = if (readable.isNotEmpty()) resolvedIdx + 1 else null,
            nodeTotal = readable.size.takeIf { it > 0 },
        )
    }

    fun buildPositionFromLocator(locator: InkCanonicalLocatorDto): Pair<String, PendingChapterRestore>? {
        val rawId = locator.pageId?.trim()?.takeIf { it.isNotEmpty() }
            ?: locator.nodeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: locator.episodeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val w = work
        val isGallery = w?.isGallery == true || locator.kind == "comic"
        val ep = locator.episodeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: w?.resolveEpisodeNodeId(rawId)
            ?: rawId
        val comicPage = if (isGallery) {
            locator.pageId?.trim()?.takeIf { it.isNotEmpty() }
                ?: w?.resolveComicPageId(rawId)
                ?: if (rawId != ep) rawId else null
        } else null
        val frac = (if (isGallery) locator.pageFraction else locator.blockFraction) ?: 0.0
        return ep to PendingChapterRestore(
            episodeNodeId = ep,
            blockId = if (isGallery) null else locator.blockId?.takeIf { it.isNotBlank() },
            offset = frac.coerceIn(0.0, 1.0),
            comicPageId = comicPage,
            charOffset = if (isGallery) null else locator.charOffset,
            pageIndex = if (isGallery) locator.pageIndex else null,
            textQuotePrefix = if (isGallery) null else locator.textQuote?.prefix,
            textQuoteExact = if (isGallery) null else locator.textQuote?.exact,
            chapterProgress = (locator.chapterProgress ?: 0.0).coerceIn(0.0, 1.0),
            token = nextRestoreToken(),
        )
    }

    fun buildPositionFromServer(
        serverPos: InkReadingPositionDto,
        activeLocator: InkCanonicalLocatorDto? = null,
    ): Pair<String, PendingChapterRestore>? {
        if (activeLocator != null) {
            buildPositionFromLocator(activeLocator)?.let { return it }
        }
        val rawId = serverPos.nodeId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val w = work
        val ep = w?.resolveEpisodeNodeId(rawId) ?: rawId
        val isGallery = w?.isGallery == true
        val comicPage = w?.resolveComicPageId(rawId)
            ?: if (isGallery && rawId != ep) rawId else null
        return ep to PendingChapterRestore(
            episodeNodeId = ep,
            blockId = if (isGallery) null else serverPos.blockId,
            offset = serverPos.offset.coerceIn(0.0, 1.0),
            comicPageId = comicPage,
            token = nextRestoreToken(),
        )
    }
}
