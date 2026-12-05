package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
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
)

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
                    token = token,
                )
                matchesLocal && (!localBlockId.isNullOrBlank() || localOffset > 0.0) -> PendingChapterRestore(
                    episodeNodeId = ep,
                    blockId = if (work?.isGallery == true) null else localBlockId,
                    offset = localOffset.coerceIn(0.0, 1.0),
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

    var work: InkWorkDetailDto? by mutableStateOf(
        container.swrCache.peek<InkWorkDetailDto>(InkCacheKeys.workDetail(workId))?.data,
    )
    var workError: String? by mutableStateOf(null)
    var activeNodeId: String? by mutableStateOf(null)
    var startFromEnd: Boolean by mutableStateOf(false)
    var startFromEndNodeId: String? by mutableStateOf(null)
    var undoJumpAnchor: ReaderJumpAnchor? by mutableStateOf(null)
    var pendingJumpAnchor: ReaderJumpAnchor? by mutableStateOf(null)
    private var jumpNonceSeq: Int = 1

    var nodeDetail: InkNodeDetailDto? by mutableStateOf(null)
    var prevNodeDetail: InkNodeDetailDto? by mutableStateOf(null)
    var nextNodeDetail: InkNodeDetailDto? by mutableStateOf(null)
    var nodeLoading: Boolean by mutableStateOf(true)
    var nodeError: String? by mutableStateOf(null)
    var forceReloadNonce: Int by mutableIntStateOf(0)
    /** Highest forceReloadNonce already consumed by the chapter loader (keeps normal loads cached). */
    var consumedForceReloadNonce: Int = 0

    var pendingRestore: PendingChapterRestore? by mutableStateOf(null)
    var lastPositionRevision: Long by mutableLongStateOf(0L)
    var initialCloudSyncReady: Boolean by mutableStateOf(false)
    var hasUserNavigatedManually: Boolean by mutableStateOf(false)

    // Continuous scroll streams retained across child navigation (Essays / WorkDetail)
    var scrollNovelChapters: List<InkNodeDetailDto> by mutableStateOf(emptyList())
    var scrollComicEpisodes: List<InkNodeDetailDto> by mutableStateOf(emptyList())

    private var restoreTokenSeq: Long = 0L
    private val chapterAnchors = LinkedHashMap<String, InChapterMemoryAnchor>()

    var initialized: Boolean = false
    var lastPausedAtMs: Long = 0L
    var lastSyncedUserId: Long? = null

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

    fun requestRestore(
        episodeNodeId: String,
        blockId: String? = null,
        offset: Double = 0.0,
        comicPageId: String? = null,
    ) {
        if (episodeNodeId.isBlank()) return
        pendingRestore = PendingChapterRestore(
            episodeNodeId = episodeNodeId,
            blockId = blockId?.takeIf { it.isNotBlank() },
            offset = offset.coerceIn(0.0, 1.0),
            comicPageId = comicPageId?.takeIf { it.isNotBlank() },
            token = nextRestoreToken(),
        )
    }

    fun consumeRestoreIfMatches(episodeNodeId: String, token: Long) {
        val cur = pendingRestore ?: return
        if (cur.episodeNodeId == episodeNodeId && cur.token == token) {
            pendingRestore = null
        }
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

    fun bumpPositionRevision() {
        lastPositionRevision += 1L
    }

    fun currentReadableNodes(): List<InkDirectoryNodeDto> = work?.readableDirectoryNodes().orEmpty()

    fun currentChapterIndex(nodeIdOverride: String? = activeNodeId): Int {
        val list = currentReadableNodes()
        if (list.isEmpty()) return 0
        val idx = list.indexOfFirst { it.id == nodeIdOverride }
        return if (idx >= 0) idx else 0
    }

    fun buildLocalMeta(
        nodeIdOverride: String? = activeNodeId,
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

    fun buildPositionFromServer(serverPos: InkReadingPositionDto): Pair<String, PendingChapterRestore>? {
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
