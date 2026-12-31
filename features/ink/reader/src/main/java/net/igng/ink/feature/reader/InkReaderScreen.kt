package net.igng.ink.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.rememberScreenHolder
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngLocalBackHandler
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.model.SessionAuthStatus
import net.igng.core.data.IgngFreshnessPolicy
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkDiscussionSheet
import net.igng.ink.common.InkOfflineDownloadSheet
import net.igng.ink.common.InkReportSheet
import net.igng.ink.common.InkTocSheet
import net.igng.ink.common.InkAdditionalWarnings
import net.igng.ink.common.InkWorkWarning
import net.igng.ink.common.rememberInkReadingVisit
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkReaderImages
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.data.InkOfflineBookmarkLogic
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkBookmarksResponseDto
import net.igng.ink.core.model.InkCanonicalLocatorDto
import net.igng.ink.core.model.InkCharacterDto
import net.igng.ink.core.model.InkComicPageDto
import net.igng.ink.core.model.InkComicReadMode
import net.igng.ink.core.model.InkCreateBookmarkRequest
import net.igng.ink.core.model.InkCreateReportRequest
import net.igng.ink.core.model.InkEssaysResponseDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkReaderThemeMode
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkWorkDetailDto

/**
 * Hardware volume-key bridge provided by MainActivity so Reader can consume VolUp (-1) / VolDown (+1)
 * when `volumeKeyTurn` is enabled without leaking Activity references into feature modules.
 */
class InkVolumeKeyBridge {
    // Channel instead of MutableSharedFlow: SharedFlow.tryEmit silently drops events while the
    // reader's collector is being re-created (chapter switches), which made volume-key turns flaky.
    private val _events = Channel<Int>(capacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: Flow<Int> = _events.receiveAsFlow()

    @Volatile
    var interceptActive: Boolean = false

    fun dispatch(direction: Int): Boolean {
        if (!interceptActive) return false
        _events.trySend(direction)
        return true
    }
}

val LocalInkVolumeKeyBridge = compositionLocalOf<InkVolumeKeyBridge?> { null }

private data class DiscussionTarget(
    val targetType: String,
    val title: String,
    val subtitle: String? = null,
    val quoteExcerpt: String? = null,
    val nodeId: String? = null,
    val blockId: String? = null,
    val characterId: String? = null,
)

private data class LightboxPayload(
    val urls: List<String>,
    val initialIndex: Int = 0,
    val titles: List<String> = emptyList(),
)

private class NeighborPrefetchPosition {
    private var page: Int? = null
    private var count = 0
    private var direction = 0

    fun update(index: Int, pageCount: Int) {
        val previous = page
        if (previous != null && previous != index && count == pageCount) {
            direction = if (index > previous) 1 else -1
        }
        page = index
        count = pageCount
    }

    fun directions(entryDirection: Int): List<Int> =
        if ((page ?: 0) <= 1 && (direction.takeIf { it != 0 } ?: entryDirection) < 0) listOf(-1, 1)
        else listOf(1, -1)
}

internal val LocalReaderImages = staticCompositionLocalOf<InkReaderImages> { error("缺少阅读会话") }

private data class LongPressedComicTarget(
    val page: InkComicPageDto,
    val url: String,
    val episode: InkNodeDetailDto,
)

/** Delay before retrying a failed seamless-scroll chapter append (avoids request storms at the bottom). */
private const val READER_SCROLL_WINDOW_SIZE = 5
private const val SCROLL_APPEND_RETRY_COOLDOWN_MS = 5_000L

/**
 * Plain process-death backup holder backed by [Saver] so updating the latest reading coordinates
 * on every page turn does not mutate Compose snapshot state or recompose [InkReaderScreen].
 */
private class ReaderSavedPositionState(
    var nodeId: String? = null,
    var blockId: String? = null,
    var offset: Double = 0.0,
    var comicPageId: String? = null,
) {
    fun saver(scope: String): Saver<ReaderSavedPositionState, List<Any?>> = Saver(
        save = { listOf(scope, it.nodeId, it.blockId, it.offset, it.comicPageId) },
        restore = { saved ->
            if (saved.firstOrNull() != scope) return@Saver null
            // A surviving navigation entry may have a newer anchor than the saved bundle.
            if (nodeId == null) {
                nodeId = saved.getOrNull(1) as? String
                blockId = saved.getOrNull(2) as? String
                offset = (saved.getOrNull(3) as? Double) ?: 0.0
                comicPageId = saved.getOrNull(4) as? String
            }
            this
        },
    )
}

/**
 * Unified Full-Screen Immersive Reader for both Novels (MANUSCRIPT) and Comics (GALLERY).
 *
 * The navigation entry and SavedState retain only the reader's position. Content and warning
 * grants are revalidated on return from child screens, rotation or an account change.
 */
@Composable
fun InkReaderScreen(
    container: InkAppContainer,
    workId: Int,
    initialNodeId: String?,
    explicitNode: Boolean = false,
    localCopy: Boolean = false,
    initialTargetBlockId: String? = null,
    initialTargetCharOffset: Int = 0,
    initialTargetPageId: String? = null,
    initialTargetPageIndex: Int? = null,
    onBack: () -> Unit,
    onOpenWorkDetail: (Int) -> Unit,
    onOpenEssays: (Int) -> Unit,
    onOpenEssayDetail: (workId: Int, essayId: Int) -> Unit = { _, _ -> },
    onOpenDownloads: () -> Unit = {},
    onRequireLogin: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = rememberIgngHaptics()
    val volumeBridge = LocalInkVolumeKeyBridge.current

    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val authed = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE
    val scopedUserId = if (authed) activeAccount?.userId else null

    val systemDark = isSystemInDarkTheme()
    val readerTheme = remember(prefs, systemDark) { prefs.resolveReaderTheme(systemDark) }
    val safeInsets = rememberStableReaderInsets()

    // Keep navigation anchors, never previously authorized body/bitmap state, across visits.
    val epoch by container.sessionEpoch.collectAsState()
    val holder = remember(container, workId, scopedUserId, epoch, localCopy) {
        InkReaderSessionHolder(container = container, workId = workId)
    }
    val browser = androidx.compose.ui.platform.LocalUriHandler.current
    val positionKey = "ink_reader_position_${workId}_${scopedUserId ?: "guest"}"
    val retainedPosition = rememberScreenHolder(key = positionKey) { ReaderSavedPositionState() }
    val savedPosition = rememberSaveable(positionKey, saver = retainedPosition.saver(positionKey)) {
        retainedPosition
    }

    // Start with coordinates only. Reader data is loaded under the current session.
    remember(holder) {
        if (!holder.initialized) {
            holder.initialized = true
            val cachedWork = holder.work
            val hasInitialBookmarkTarget = !initialNodeId.isNullOrBlank() && (
                !initialTargetBlockId.isNullOrBlank() ||
                    !initialTargetPageId.isNullOrBlank() ||
                    initialTargetPageIndex != null
                )
            val savedNode = savedPosition.nodeId
            if (!savedNode.isNullOrBlank()) {
                val restoredEp = cachedWork?.resolveEpisodeNodeId(savedNode) ?: savedNode
                holder.requestChapter(
                    nodeId = restoredEp,
                    restore = PendingChapterRestore(
                        episodeNodeId = restoredEp,
                        blockId = savedPosition.blockId,
                        offset = savedPosition.offset,
                        comicPageId = savedPosition.comicPageId,
                        token = holder.nextRestoreToken(),
                    ),
                )
            } else if (hasInitialBookmarkTarget) {
                val targetEp = cachedWork?.resolveEpisodeNodeId(initialNodeId) ?: initialNodeId!!
                holder.markUserNavigation()
                holder.requestChapter(
                    nodeId = targetEp,
                    jump = ReaderJumpAnchor(
                        nodeId = targetEp,
                        blockId = initialTargetBlockId,
                        charOffset = initialTargetCharOffset,
                        pageId = initialTargetPageId,
                        pageIndex = initialTargetPageIndex,
                    ),
                )
            } else {
                val resolved = ReaderResumeResolver.resolveInitialTarget(
                    explicitNode = explicitNode,
                    routeNodeId = initialNodeId,
                    work = cachedWork,
                    localNodeId = null,
                    localEpisodeNodeId = null,
                    localBlockId = null,
                    localOffset = 0.0,
                    localPendingSync = false,
                    authenticated = authed,
                    token = holder.nextRestoreToken(),
                )
                holder.requestChapter(resolved.episodeNodeId, restore = resolved.restore)
            }
            if (!authed) {
                holder.initialCloudSyncReady = true
            }
        }
        true
    }

    val tracker = holder.tracker
    val frozenImageRegistry = holder.frozenImageRegistry
    val cacheSessionStamp by container.swrCache.sessionStamp.collectAsState()
    val chapterLoader = remember(holder, scope, cacheSessionStamp) {
        ReaderChapterLoader(
            workId = workId,
            repository = container.workRepository,
            scope = scope,
            mayPrefetch = container.swrCache::isPrefetchAllowed,
            isNetworkConnected = container::isNetworkConnected,
            currentWork = { holder.work },
            localCopy = localCopy,
        )
    }
    val completedByWork by container.offlineStorage.completedNodesByWork.collectAsState()
    val downloadedNodeIds = completedByWork[workId].orEmpty()
    SideEffect { holder.resetPreviewsForSession(cacheSessionStamp) }
    val images = remember(holder) { container.readerImages.create(localCopy) }
    DisposableEffect(images) {
        container.readerImages.attach(images)
        onDispose { container.readerImages.detach(images) }
    }
    val mediaPrefetch = remember(images) {
        ReaderMediaPrefetch(container.appContext, container.imageLoader, images)
    }
    val work = holder.work
    val workError = holder.workError
    val nodeDetail = holder.nodeDetail
    val activeNodeId = nodeDetail?.node?.id
    val transition = holder.transition
    val loading = transition as? ReaderChapterTransition.Loading
    val failure = transition as? ReaderChapterTransition.Failed
    val confirmation = transition as? ReaderChapterTransition.NeedsConfirmation
    val visibleEpoch = holder.visibleEpoch
    var novelLayout by remember(holder) { mutableStateOf<NovelLayoutSpec?>(null) }

    var chromeVisible by remember { mutableStateOf(false) }
    var appendJob by remember(holder) { mutableStateOf<Job?>(null) }
    val loadingNextScrollChapter = appendJob != null
    var appendError by remember(holder) { mutableStateOf<String?>(null) }
    // Cooldown for seamless-scroll auto-append retries. Without it every bottom-of-scroll snapshot
    // re-fired the request and a failure was silently swallowed, leaving the stream looking stuck.
    var scrollAppendRetryAtMs by remember(workId) { mutableStateOf(0L) }
    var bookmarkBusy by remember(workId) { mutableStateOf(false) }
    var matchedBookmarksAtPos by remember(workId) { mutableStateOf<List<InkBookmarkDto>>(emptyList()) }

    val (cloudBookmarksState, _) = rememberConditionalSwrResource<InkBookmarksResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.bookmarks(workId),
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Bookmarks,
        tags = setOf(InkCacheTags.BOOKMARKS, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.bookmarks(workId),
        enabled = authed && work != null,
        slotKey = "ink_reader_bookmarks_$workId",
    ) { etag ->
        container.libraryRepository.listBookmarksConditional(workId, ifNoneMatch = etag).toConditionalFetchResult()
    }
    val bookmarkScopeKey = remember(scopedUserId) { InkOfflineBookmarkLogic.scopeKeyForUser(scopedUserId) }
    val localScopedBookmarks by remember(bookmarkScopeKey, workId) {
        container.settingsRepository.localBookmarksFlow(scopeKey = bookmarkScopeKey, workId = workId)
    }.collectAsState(initial = emptyList())
    val pendingDeletedBookmarkIds by remember(bookmarkScopeKey, workId) {
        container.settingsRepository.pendingBookmarkDeletesFlow(scopeKey = bookmarkScopeKey, workId = workId)
    }.collectAsState(initial = emptySet())
    val mergedBookmarks = remember(authed, cloudBookmarksState.data?.bookmarks, localScopedBookmarks, pendingDeletedBookmarkIds) {
        if (authed) {
            InkOfflineBookmarkLogic.mergeBookmarks(
                cloud = cloudBookmarksState.data?.bookmarks.orEmpty(),
                pendingLocal = localScopedBookmarks,
                pendingDeleteIds = pendingDeletedBookmarkIds,
            )
        } else {
            localScopedBookmarks
        }
    }
    val bookmarks = remember(work, mergedBookmarks) { work?.visibleBookmarks(mergedBookmarks).orEmpty() }
    val bannerController = remember(workId) { ReaderBannerController() }
    var activeBanner by remember(workId) { mutableStateOf<ReaderBannerMessage?>(null) }

    fun showReaderBanner(msg: String, tone: ReaderBannerTone = ReaderBannerTone.NEUTRAL) {
        bannerController.createMessage(msg, tone)?.let { activeBanner = it }
    }

    LaunchedEffect(activeBanner?.id) {
        val current = activeBanner ?: return@LaunchedEffect
        delay(current.durationMs)
        if (activeBanner?.id == current.id) {
            activeBanner = null
        }
    }


    // Drawers & Sheets
    var showTocSheet by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }
    var showSupplementalSheet by remember { mutableStateOf(false) }
    var supplementalFocus by remember { mutableStateOf<MatchedSupplementalTarget?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var discussionTarget by remember { mutableStateOf<DiscussionTarget?>(null) }
    var longPressedComicPage by remember(images) { mutableStateOf<LongPressedComicTarget?>(null) }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var lightboxPayload by remember(images) { mutableStateOf<LightboxPayload?>(null) }

    val liveQualification by tracker.qualification.collectAsState()
    val remoteSyncEvent by tracker.remotePositionSync.collectAsState()
    val syncUiEvent by tracker.syncUiEvent.collectAsState()
    val syncStatusLabel by tracker.syncStatusLabel.collectAsState()
    val liveReadingEpoch by tracker.readingEpochState.collectAsState()
    var isReaderForegrounded by remember { mutableStateOf(true) }
    var handledAutoNavSeq by remember(workId) { mutableStateOf(0L) }
    // Page-turn intents (hardware volume keys) travel through a small channel so presses landing
    // while the reading stage is being re-created are not silently dropped.
    val pageTurnChannel = remember { Channel<Int>(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val pageTurnFlow = remember(pageTurnChannel) { pageTurnChannel.receiveAsFlow() }

    val readableNodes = remember(work?.nodes, work?.readingSequence, work?.type) {
        holder.currentReadableNodes()
    }
    val bookProgressIndex = remember(work?.nodes, readableNodes, work?.type) {
        BookProgressIndex.fromNodes(
            allNodes = work?.nodes.orEmpty(),
            readableNodes = readableNodes,
            isGallery = work?.isGallery == true,
        )
    }
    // Hoist clock/battery status above stage switching and chapter keys so neither mode/chapter
    // changes nor periodic ticks re-register BroadcastReceivers or recompose reading stages.
    val statusClockState = rememberReaderStatusClockState()
    val currentIndex = remember(readableNodes, activeNodeId) {
        readableNodes.indexOfFirst { it.id == activeNodeId }.coerceAtLeast(0)
    }
    val isGallery = work?.isGallery == true || nodeDetail?.pages?.isNotEmpty() == true || nodeDetail?.node?.kind == "FOLDER"
    val essaysState = rememberInkReadingVisit(container, "essays:$workId", enabled = work != null && !work.requiresWarning && !isGallery) {
        container.workRepository.listEssays(workId)
    }
    val essaysIndex = remember(work, readableNodes, essaysState.data?.essays, isGallery) {
        if (isGallery) {
            NovelWorkEssaysIndex.Empty
        } else {
            NovelWorkEssaysIndex.build(
                work = work,
                readableNodes = readableNodes,
                essays = essaysState.data?.essays.orEmpty(),
            )
        }
    }
    val hasPrevChapter = remember(nodeDetail, readableNodes, currentIndex) {
        nodeDetail?.previous != null || (readableNodes.isNotEmpty() && currentIndex > 0)
    }
    val hasNextChapter = remember(nodeDetail, readableNodes, currentIndex) {
        nodeDetail?.next != null || (readableNodes.isNotEmpty() && currentIndex < readableNodes.lastIndex)
    }

    val peekEnabled = !isGallery && prefs.novelFlipMode != InkNovelFlipMode.SCROLL
    val readableIds = remember(readableNodes) { readableNodes.map { it.id } }
    val peekNextId = resolveReaderNeighbor(nodeDetail, readableIds, 1)
    val peekPrevId = resolveReaderNeighbor(nodeDetail, readableIds, -1)
    var preparedTurn by remember(holder) { mutableStateOf<PreparedNovelChapterTurn?>(null) }
    var menuAfterTurn by remember(holder) { mutableStateOf<Long?>(null) }
    var queuedTurn by remember(holder) { mutableStateOf<Pair<Long, Int>?>(null) }
    var turnAfterCommit by remember(holder) { mutableStateOf<Pair<Long, Int>?>(null) }
    var entryDirection by remember(holder) { mutableIntStateOf(1) }
    val prefetchPosition = remember(holder, visibleEpoch) { NeighborPrefetchPosition() }

    fun canPreview(
        chapter: InkNodeDetailDto,
        confirmedLimited: Boolean = false,
        requireFresh: Boolean = true,
    ): Boolean {
        if (holder.previewSessionStamp != container.swrCache.sessionStamp.value) return false
        val current = holder.nodeDetail?.node?.id
        if (localCopy) return chapter.node.id in downloadedNodeIds && chapter.accessState == "ALLOW"
        if (chapter.fromDownload) return chapter.node.id != current && holder.work?.canReadDownloadedNode(chapter) == true
        if (!confirmedLimited && (holder.work?.canPreviewNode(chapter.node.id) != true ||
                holder.work?.editionVersion != chapter.editionVersion)) return false
        val knownLevel = holder.work?.reviews?.get(chapter.node.id)?.level
        val cached = if (requireFresh) container.workRepository.peekFreshNode(workId, chapter.node.id)
            else container.workRepository.peekNode(workId, chapter.node.id)
        return cached == chapter && isPreparedChapterPeekEligible(current, chapter, knownLevel, confirmedLimited)
    }

    fun neighborId(direction: Int): String? = resolveReaderNeighbor(
        holder.nodeDetail, holder.currentReadableNodes().map { it.id }, direction,
    )

    // Collect the entries so invalidation can remove a drawn preview even while the animation
    // only updates graphics layers and the screen would otherwise have no reason to recompose.
    @Composable
    fun observeNeighbor(nodeId: String?) = if (nodeId != null) {
        val entry = remember(container, workId, nodeId) {
            container.swrCache.observe<InkNodeDetailDto>(InkCacheKeys.nodeDetail(workId, nodeId))
        }.collectAsState().value
        LaunchedEffect(entry, nodeId) {
            if (entry == null) return@LaunchedEffect
            // Preview expiry follows the cache wall clock. It must not hide a foreground turn
            // or leave its completion signal waiting for an animation that cannot be drawn.
            val deadline = entry.fetchedAtMs + IgngFreshnessPolicy.Realtime.freshTtlMs
            withContext(Dispatchers.Default) { delay((deadline - System.currentTimeMillis()).coerceAtLeast(0L)) }
            if (container.workRepository.peekFreshNode(workId, nodeId) == null) {
                holder.retirePreview(nodeId)
            }
        }
        entry
    } else null

    val nextEntry = observeNeighbor(peekNextId)
    val prevEntry = observeNeighbor(peekPrevId)
    val pagedPeekNext = holder.pagedPeekNext?.takeIf {
        peekEnabled && nextEntry?.data == it.chapter && canPreview(it.chapter)
    }
    val pagedPeekPrev = holder.pagedPeekPrev?.takeIf {
        peekEnabled && prevEntry?.data == it.chapter && canPreview(it.chapter)
    }
    val pendingNovelTurn = loading?.request?.takeIf { it.turn != null }
    fun canDrawTurn(turn: PreparedNovelChapterTurn): Boolean =
        neighborId(turn.request.direction) == turn.target.chapter.node.id &&
            canPreview(turn.target.chapter, turn.confirmedLimited, turn.requireFresh)

    val visiblePreparedTurn = preparedTurn?.takeIf {
        val entry = if (it.request.direction < 0) prevEntry else nextEntry
        pendingNovelTurn?.token == it.request.token && entry?.data == it.target.chapter && canDrawTurn(it)
    }
    val invalidatedTurn = preparedTurn?.takeIf {
        pendingNovelTurn?.token == it.request.token && visiblePreparedTurn == null
    }
    LaunchedEffect(invalidatedTurn) {
        if (invalidatedTurn != null && !canDrawTurn(invalidatedTurn)) invalidatedTurn.finished.complete(false)
    }
    LaunchedEffect(visibleEpoch) {
        turnAfterCommit?.takeIf { it.first == visibleEpoch }?.let {
            turnAfterCommit = null
            pageTurnChannel.trySend(it.second)
        }
    }

    var showTurnWait by remember(pendingNovelTurn?.token) { mutableStateOf(false) }
    LaunchedEffect(pendingNovelTurn?.token, visiblePreparedTurn) {
        showTurnWait = false
        if (pendingNovelTurn != null && visiblePreparedTurn == null) {
            delay(180L)
            showTurnWait = true
        }
    }

    val latestAuthed by rememberUpdatedState(authed)
    val latestScopedUserId by rememberUpdatedState(scopedUserId)
    val latestPrefs by rememberUpdatedState(prefs)

    fun currentModeString(): String =
        if (holder.work?.isGallery == true) latestPrefs.comicReadMode.id else latestPrefs.novelFlipMode.id

    fun applyCloudLocator(
        locator: InkCanonicalLocatorDto,
        notifyToast: Boolean = false,
    ) {
        val resolved = holder.buildPositionFromLocator(locator) ?: return
        val (targetEp, restore) = resolved
        val previousEp = holder.nodeDetail?.node?.id
        val chapterChanged = !previousEp.isNullOrBlank() && previousEp != targetEp
        holder.requestChapter(targetEp, restore = restore)
        if (notifyToast) {
            val targetNodeTitle = holder.currentReadableNodes()
                .firstOrNull { it.id == targetEp }
                ?.let { InkFormatters.displayNodeTitle(it) }
            val msg = if (chapterChanged && !targetNodeTitle.isNullOrBlank()) {
                "已同步其他设备进度：$targetNodeTitle"
            } else {
                "已同步云端最新阅读位置"
            }
            showReaderBanner(msg, ReaderBannerTone.NEUTRAL)
        }
    }

    fun applyCloudPosition(
        serverPos: InkReadingPositionDto,
        notifyToast: Boolean,
        activeLocator: InkCanonicalLocatorDto? = null,
    ) {
        val resolved = holder.buildPositionFromServer(serverPos, activeLocator) ?: return
        val (targetEp, restore) = resolved
        val previousEp = holder.nodeDetail?.node?.id
        val chapterChanged = !previousEp.isNullOrBlank() && previousEp != targetEp
        holder.requestChapter(targetEp, restore = restore)

        if (notifyToast) {
            val targetNodeTitle = holder.currentReadableNodes()
                .firstOrNull { it.id == targetEp }
                ?.let { InkFormatters.displayNodeTitle(it) }
            val msg = if (chapterChanged && !targetNodeTitle.isNullOrBlank()) {
                "已同步其他设备进度：$targetNodeTitle"
            } else {
                "已同步云端最新阅读位置"
            }
            showReaderBanner(msg, ReaderBannerTone.NEUTRAL)
        }
    }

    // Bind hardware volume-key bridge while reader is open
    val canTurnVisiblePage = nodeDetail != null && confirmation == null
    DisposableEffect(volumeBridge, prefs.volumeKeyTurn, chromeVisible, showTocSheet, showSupplementalSheet, showSettingsSheet, discussionTarget, canTurnVisiblePage) {
        val shouldIntercept = canTurnVisiblePage && prefs.volumeKeyTurn &&
            !chromeVisible &&
            !showTocSheet &&
            !showSupplementalSheet &&
            !showSettingsSheet &&
            discussionTarget == null
        volumeBridge?.interceptActive = shouldIntercept
        onDispose { volumeBridge?.interceptActive = false }
    }
    LaunchedEffect(volumeBridge) {
        volumeBridge?.events?.collect { dir ->
            tracker.recordUserInteraction()
            pageTurnChannel.trySend(dir)
        }
    }

    // Only intercept back locally for the restricted-chapter confirmation overlay; when the
    // top/bottom reader chrome is open, edge-swipe back previews the bookshelf and exits directly.
    IgngLocalBackHandler(enabled = confirmation != null && nodeDetail != null) { holder.cancelTransition() }

    // System bars policy (Scheme 1A): layout-invariant safe area
    DisposableEffect(activity, chromeVisible, prefs.hideStatusBarInReader, readerTheme.isDark, isGallery) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val shouldHideStatusBar = prefs.hideStatusBarInReader && !chromeVisible
            controller.systemBarsBehavior = if (shouldHideStatusBar) {
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            }
            if (shouldHideStatusBar) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            } else {
                controller.show(WindowInsetsCompat.Type.statusBars())
            }
            // Immersive navigation can consume the first edge swipe to reveal the system bars.
            controller.show(WindowInsetsCompat.Type.navigationBars())
            val lightIcons = !(readerTheme.isDark || isGallery)
            controller.isAppearanceLightStatusBars = lightIcons
            controller.isAppearanceLightNavigationBars = lightIcons
        }
        onDispose {
            activity?.window?.let { w ->
                val c = WindowCompat.getInsetsController(w, w.decorView)
                c.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(activity, prefs.keepScreenAwake, prefs.followSystemBrightness, prefs.customBrightness) {
        val window = activity?.window
        if (window != null) {
            if (prefs.keepScreenAwake) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val lp = window.attributes
            lp.screenBrightness = if (prefs.followSystemBrightness) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                prefs.customBrightness.coerceIn(0.05f, 1f)
            }
            window.attributes = lp
        }
        onDispose {
            activity?.window?.let { w ->
                w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    // 1. Load work metadata + reconcile scoped local history & live cloud reading session
    LaunchedEffect(holder, holder.workLoadAttempt) {
        holder.workError = null
        val localRecord = container.settingsRepository
            .snapshotLocalReadHistory(userId = scopedUserId)
            .firstOrNull { it.workId == workId }
        tracker.seedFromWorkAndLocal(holder.work, localRecord)

        // If entering in resume mode and we have a local/offline record before work loads, seed it immediately
        if (!explicitNode && !holder.hasUserNavigatedManually && localRecord != null) {
            val shouldSeedLocal = holder.targetNodeId.isNullOrBlank() ||
                !authed ||
                localRecord.pendingSync ||
                (holder.pendingRestore == null &&
                    holder.getAnchor(holder.targetNodeId.orEmpty()) == null &&
                    (localRecord.effectiveEpisodeNodeId == holder.targetNodeId || localRecord.nodeId == holder.targetNodeId))
            if (shouldSeedLocal) {
                val target = ReaderResumeResolver.resolveInitialTarget(
                    explicitNode = false,
                    routeNodeId = holder.targetNodeId ?: initialNodeId,
                    work = holder.work,
                    localNodeId = localRecord.nodeId,
                    localEpisodeNodeId = localRecord.episodeNodeId,
                    localBlockId = localRecord.blockId,
                    localOffset = localRecord.offset,
                    localPendingSync = localRecord.pendingSync,
                    authenticated = authed,
                    token = holder.nextRestoreToken(),
                    localCharOffset = localRecord.charOffset,
                    localPageIndex = localRecord.pageIndex,
                    localTextQuotePrefix = localRecord.textQuotePrefix,
                    localTextQuoteExact = localRecord.textQuoteExact,
                    localChapterProgress = localRecord.chapterProgress,
                )
                if (!target.episodeNodeId.isNullOrBlank()) {
                    holder.requestChapter(target.episodeNodeId, restore = target.restore)
                }
            }
        }

        fun showDirectory(loadedWork: InkWorkDetailDto) {
            holder.work = loadedWork
            tracker.seedFromWorkAndLocal(loadedWork, localRecord)
            val curActive = holder.targetNodeId
            if (localCopy && loadedWork.resolveEpisodeNodeId(curActive) !in loadedWork.readingSequence) {
                holder.requestChapter(loadedWork.readingSequence.first())
            } else if (curActive.isNullOrBlank()) {
                val target = ReaderResumeResolver.resolveInitialTarget(
                    explicitNode = explicitNode,
                    routeNodeId = initialNodeId,
                    work = loadedWork,
                    localNodeId = localRecord?.nodeId,
                    localEpisodeNodeId = localRecord?.episodeNodeId,
                    localBlockId = localRecord?.blockId,
                    localOffset = localRecord?.offset ?: 0.0,
                    localPendingSync = localRecord?.pendingSync == true,
                    authenticated = authed,
                    token = holder.nextRestoreToken(),
                    localCharOffset = localRecord?.charOffset,
                    localPageIndex = localRecord?.pageIndex,
                    localTextQuotePrefix = localRecord?.textQuotePrefix,
                    localTextQuoteExact = localRecord?.textQuoteExact,
                    localChapterProgress = localRecord?.chapterProgress ?: 0.0,
                )
                holder.requestChapter(target.episodeNodeId, restore = target.restore)
            } else if (loadedWork.isGallery) {
                // Normalize comic page ID (`pg_...`) into `(episodeId, pendingRestore(comicPageId))`
                val resolvedEp = loadedWork.resolveEpisodeNodeId(curActive)
                val resolvedPage = loadedWork.resolveComicPageId(curActive)
                if (!resolvedEp.isNullOrBlank() && resolvedEp != curActive && holder.transition != null) {
                    val currentRequest = holder.transition?.request
                    holder.requestChapter(
                        resolvedEp,
                        restore = PendingChapterRestore(
                            episodeNodeId = resolvedEp,
                            comicPageId = resolvedPage ?: curActive,
                            token = holder.nextRestoreToken(),
                        ),
                        jump = currentRequest?.jump,
                    )
                }
            }
        }

        var provisional = false
        val detailRes: ApiResult<InkWorkDetailDto> = try {
            val offline = if (localCopy || !container.isNetworkConnected()) container.offlineStorage.downloadedDirectory(workId) else null
            if (offline != null) {
                ApiResult.Success(offline)
            } else if (localCopy) {
                ApiResult.Failure(ApiException(0, "reader.offline_not_downloaded", "本机没有已下载的章节"))
            } else {
                val repository = container.workRepository
                val downloaded = if (holder.workLoadAttempt != 0) null else repository.openDownloadedWork(workId) { saved ->
                    val target = saved.resolveEpisodeNodeId(holder.targetNodeId ?: initialNodeId ?: localRecord?.nodeId
                        ?: saved.position?.nodeId ?: saved.readingSequence.firstOrNull())
                    if (target != null && repository.isNodeOfflineAvailable(workId, target)) {
                        provisional = true
                        showDirectory(saved)
                    }
                }
                downloaded ?: when (val bundle = repository.getReaderBundle(
                    workId = workId, nodeId = holder.targetNodeId ?: initialNodeId, includeBookmarks = authed,
                )) {
                    is ApiResult.Success -> ApiResult.Success(bundle.data.work)
                    is ApiResult.Failure -> if (bundle.error.isNetworkOrServer ||
                        (bundle.error.statusCode == 404 && bundle.error.errorCode != "ink.work_not_found")
                    ) {
                        container.workRepository.getWorkDetailCached(workId)
                    } else ApiResult.Failure(bundle.error)
                }
            }
        } finally {
            holder.finishInitialBundle()
        }
        when (detailRes) {
            is ApiResult.Success -> {
                val loadedWork = detailRes.data
                if (loadedWork.requiresWarning) {
                    holder.blockVisibleWork(warning = loadedWork)
                    return@LaunchedEffect
                }
                if (provisional && !loadedWork.fromDownload) {
                    // The probe found a new edition or changed rights. Cancel any old in-flight turn.
                    val target = loadedWork.resolveEpisodeNodeId(holder.targetNodeId)
                    holder.blockVisibleWork()
                    val sequence = loadedWork.readableDirectoryNodes()
                    holder.requestChapter(target?.takeIf { id -> sequence.any { it.id == id } } ?: sequence.firstOrNull()?.id)
                }
                showDirectory(loadedWork)
            }
            is ApiResult.Failure -> {
                if (provisional || detailRes.error.statusCode in setOf(401, 403, 404, 410) || holder.nodeDetail == null) {
                    holder.blockVisibleWork(message = detailRes.error.message)
                }
                return@LaunchedEffect
            }
        }

        if (authed && !localCopy) {
            // Upload any dirty offline read & queued bookmarks for this work BEFORE opening session
            if (localRecord?.pendingSync == true) {
                container.syncPendingLocalProgress(workIdFilter = workId)
                // Re-read local record in case sync-batch produced a pending conflict for this work
                container.settingsRepository
                    .snapshotLocalReadHistory(userId = scopedUserId)
                    .firstOrNull { it.workId == workId }
                    ?.let { refreshedLocal -> tracker.seedFromWorkAndLocal(holder.work, refreshedLocal) }
            }
            container.syncPendingLocalBookmarks(workIdFilter = workId)
            val needFreshOpen = holder.lastSyncedUserId != scopedUserId || !holder.initialCloudSyncReady
            val authState = tracker.fetchAuthoritativeReadingState(authenticated = true)
            val outcome = tracker.openSession(authenticated = true, forceReopen = needFreshOpen)
            holder.lastSyncedUserId = scopedUserId

            val hasPendingConflict = tracker.syncUiEvent.value is ReaderSyncUiEvent.ConflictChoice
            val serverLocator = authState?.activeLocator ?: outcome?.activeLocator
            val serverPos = authState?.position ?: outcome?.serverPosition
            if (!hasPendingConflict && (serverLocator != null || (serverPos != null && !serverPos.nodeId.isNullOrBlank())) &&
                !explicitNode && !holder.hasUserNavigatedManually && needFreshOpen
            ) {
                val hasInMemoryAnchor = holder.targetNodeId?.let { holder.getAnchor(it) != null } == true
                val resolvedTarget = serverLocator?.let { holder.buildPositionFromLocator(it) }
                    ?: serverPos?.let { holder.buildPositionFromServer(it) }
                val chapterDiffers = resolvedTarget != null &&
                    !holder.targetNodeId.isNullOrBlank() &&
                    resolvedTarget.first != holder.targetNodeId
                if (chapterDiffers || !hasInMemoryAnchor) {
                    if (serverLocator != null) {
                        applyCloudLocator(serverLocator, notifyToast = chapterDiffers)
                    } else if (serverPos != null) {
                        applyCloudPosition(serverPos, notifyToast = chapterDiffers)
                    }
                }
            }
            holder.initialCloudSyncReady = true
            container.libraryRepository.markSeen(workId)
        } else {
            holder.initialCloudSyncReady = true
        }
    }

    fun hasFollowingChapter(chapter: InkNodeDetailDto): Boolean {
        val readable = holder.currentReadableNodes()
        val index = readable.indexOfFirst { it.id == chapter.node.id }
        return chapter.next != null || (index >= 0 && index < readable.lastIndex)
    }

    fun preparedKey(chapter: InkNodeDetailDto, spec: NovelLayoutSpec): NovelPageLayouts.Key {
        val hasNext = hasFollowingChapter(chapter)
        return NovelPageLayouts.key(
            payload = chapter,
            title = InkFormatters.displayNodeTitle(chapter.node),
            layout = spec,
            dimensions = frozenImageRegistry.freezeChapter(chapter),
            hasNext = hasNext,
            essays = essaysIndex.resolveForChapter(
                chapterNodeId = chapter.node.id,
                chapterParentId = chapter.node.parentId,
                hasNextChapter = hasNext,
            ),
        )
    }

    if (work?.requiresWarning == true) {
        InkWorkWarning(container, work, authed, onRequireLogin, onShowMessage, onBack, {
            holder.work = null
            holder.workLoadAttempt++
        })
        return
    }

    // A paged turn owns one target and its completion signal from preparation to commit.
    LaunchedEffect(holder, work?.id, loading?.request?.token, novelLayout, prefs.novelFlipMode, cacheSessionStamp) {
        if (work == null) return@LaunchedEffect
        val request = loading?.request ?: return@LaunchedEffect
        if (!holder.isLoading(request)) return@LaunchedEffect
        val turn = request.turn
        if (turn != null && (turn.layout != novelLayout || turn.mode != prefs.novelFlipMode ||
                turn.sourceEpoch != holder.visibleEpoch || neighborId(request.direction) != request.nodeId)
        ) {
            holder.cancelTransition(request.token)
            return@LaunchedEffect
        }

        try {
            var targetId = request.nodeId
            var restore = request.restore
            val visited = mutableSetOf<String>()
            while (visited.size < 8 && visited.add(targetId)) {
                val warm = if (turn != null && !request.forceRefresh && targetId == request.nodeId) {
                    val peek = if (request.direction < 0) holder.pagedPeekPrev else holder.pagedPeekNext
                    peek?.takeIf {
                        it.chapter.node.id == targetId && canPreview(it.chapter) &&
                            (it.chapter.fromDownload || container.workRepository.peekRecentPublicText(workId, targetId, holder.work) == it.chapter)
                    }
                } else null
                val payload = warm?.chapter ?: when (val result = withTimeoutOrNull(12_000L) {
                    chapterLoader.load(targetId, forceRefresh = request.forceRefresh)
                }) {
                    is ApiResult.Success -> result.data
                    is ApiResult.Failure -> {
                        holder.handleReadError(visibleEpoch, targetId, result.error, request)
                        return@LaunchedEffect
                    }
                    null -> {
                        holder.fail(request, "章节加载超时，请重试")
                        return@LaunchedEffect
                    }
                }
                if (!holder.isLoading(request)) return@LaunchedEffect
                val requireFresh = turn != null && container.workRepository.peekFreshNode(workId, payload.node.id) != null
                val redirect = payload.redirectNodeId?.takeIf { it.isNotBlank() }
                if (redirect != null) {
                    restore = PendingChapterRestore(
                        episodeNodeId = redirect,
                        comicPageId = payload.pageId?.takeIf { it.isNotBlank() } ?: restore?.comicPageId ?: targetId,
                        token = holder.nextRestoreToken(),
                    )
                    targetId = redirect
                    continue
                }

                fun cachedChapter() = if (localCopy || payload.fromDownload) payload else container.workRepository.peekNode(workId, payload.node.id)
                fun reviewLevel(): String? {
                    val chapterLevel = payload.review.level
                    val cachedLevel = cachedChapter()?.review?.level
                    val knownLevel = holder.work?.reviews?.get(payload.node.id)?.level
                    return when {
                        "BANNED" in listOf(chapterLevel, cachedLevel, knownLevel) -> "BANNED"
                        payload.requiresWarning || cachedChapter()?.requiresWarning == true ||
                            "LIMITED" in listOf(chapterLevel, cachedLevel, knownLevel) -> "LIMITED"
                        else -> null
                    }
                }

                val limitedConfirmed = payload.accessState == "ALLOW" && !payload.requiresWarning
                fun accessAllowed(): Boolean = when (reviewLevel()) {
                    "BANNED" -> {
                        holder.handleReadError(visibleEpoch, payload.node.id,
                            ApiException(403, "ink.node_not_found", "该章节当前禁止查看"), request)
                        false
                    }
                    "LIMITED" -> {
                        val mustConfirm = !limitedConfirmed || cachedChapter()?.requiresWarning == true
                        if (mustConfirm) holder.awaitConfirmation(request, cachedChapter()?.takeIf { it.requiresWarning } ?: payload)
                        !mustConfirm
                    }
                    else -> true
                }
                if (!holder.isLoading(request) || !accessAllowed()) return@LaunchedEffect

                val comic = holder.work?.isGallery == true || payload.pages.isNotEmpty() || payload.node.kind == "FOLDER"
                val prepared = if (!comic && prefs.novelFlipMode != InkNovelFlipMode.SCROLL) {
                    val spec = novelLayout ?: return@LaunchedEffect
                    val key = preparedKey(payload, spec)
                    warm?.pages?.takeIf { it.key == key }
                        ?: withTimeoutOrNull(12_000L) { holder.novelPageLayouts.get(payload, key) }
                        ?: run {
                            holder.fail(request, "章节排版超时，请重试")
                            return@LaunchedEffect
                        }
                } else null
                if (!holder.isLoading(request) || !accessAllowed()) return@LaunchedEffect

                if (turn != null && prepared != null && payload.node.id == request.nodeId) {
                    if (prepared.key != preparedKey(payload, turn.layout) ||
                        neighborId(request.direction) != request.nodeId
                    ) {
                        holder.cancelTransition(request.token)
                        return@LaunchedEffect
                    }
                    // This payload was accepted by the foreground loader, which can explicitly
                    // return the session's last cached copy when revalidation fails offline.
                    if (!canPreview(payload, limitedConfirmed, requireFresh)) {
                        holder.fail(request, "章节内容已更新，请重试")
                        return@LaunchedEffect
                    }
                }
                if (turn != null && turn.mode != InkNovelFlipMode.INSTANT && prepared != null &&
                    payload.node.id == request.nodeId
                ) {
                    val ready = PreparedNovelChapterTurn(request, NovelChapterPeek(payload, prepared), limitedConfirmed, requireFresh)
                    preparedTurn = ready
                    val finished = withTimeoutOrNull(8_000L) { ready.finished.await() }
                    if (!holder.isLoading(request) || !accessAllowed()) return@LaunchedEffect
                    if (finished != true || !canDrawTurn(ready) ||
                        prepared.key != preparedKey(payload, turn.layout)
                    ) {
                        if (finished == null) holder.fail(request, "翻页未完成，请重试")
                        else holder.cancelTransition(request.token)
                        return@LaunchedEffect
                    }
                }
                if (!holder.isLoading(request)) return@LaunchedEffect
                if (cacheSessionStamp != container.swrCache.sessionStamp.value || (turn != null &&
                        (turn.sourceEpoch != holder.visibleEpoch || turn.mode != latestPrefs.novelFlipMode ||
                            turn.layout != novelLayout || neighborId(request.direction) != request.nodeId))
                ) {
                    holder.cancelTransition(request.token)
                    return@LaunchedEffect
                }

                val changed = holder.nodeDetail?.node?.id != payload.node.id
                if (changed) {
                    tracker.flushAsync(
                        authenticated = latestAuthed,
                        userId = latestScopedUserId,
                        active = true,
                        readingMode = currentModeString(),
                        localMeta = holder.buildLocalMeta(),
                        allowServerWrite = holder.initialCloudSyncReady,
                    )
                    tracker.clearViewportPosition()
                }
                if (holder.commitChapter(request, payload, restore, prepared, comic)) {
                    if (changed) tracker.enqueueTelemetry(
                        type = "CHAPTER_OPEN",
                        targetId = payload.node.id,
                        label = InkFormatters.displayNodeTitle(payload.node),
                    )
                    if (changed && request.direction != 0) entryDirection = request.direction
                    if (menuAfterTurn == request.token) chromeVisible = true
                    queuedTurn?.takeIf { it.first == request.token }?.let { (_, direction) ->
                        if (menuAfterTurn != request.token) turnAfterCommit = holder.visibleEpoch to direction
                    }
                }
                return@LaunchedEffect
            }
            holder.fail(request, "章节链接无法解析")
        } catch (cancelled: CancellationException) {
            if (turn != null) holder.cancelTransition(request.token)
            throw cancelled
        } catch (_: Exception) {
            holder.fail(request, "章节准备失败，请重试")
        } finally {
            if (preparedTurn?.request?.token == request.token) preparedTurn = null
            if (menuAfterTurn == request.token) menuAfterTurn = null
            if (queuedTurn?.first == request.token) queuedTurn = null
        }
    }

    var firstNextPage by remember(holder, visibleEpoch, novelLayout, cacheSessionStamp) {
        mutableStateOf<NovelChapterFirstPage?>(null)
    }
    LaunchedEffect(holder, visibleEpoch, peekNextId, peekPrevId, novelLayout, peekEnabled, cacheSessionStamp, essaysIndex) {
        var neighborMedia = emptyList<String>()
        val current = nodeDetail ?: return@LaunchedEffect
        val spec = novelLayout ?: return@LaunchedEffect
        withFrameNanos { }
        for (direction in prefetchPosition.directions(entryDirection)) {
            val id = neighborId(direction) ?: continue
            if (id == current.node.id) continue
            val knownLevel = holder.work?.reviews?.get(id)?.level
            if (knownLevel == "LIMITED" || knownLevel == "BANNED" || holder.work?.canPreviewNode(id) != true) continue
            val existing = if (direction > 0) holder.pagedPeekNext else holder.pagedPeekPrev
            val candidate = existing?.chapter?.takeIf { it.node.id == id && canPreview(it) }
                ?: when (val result = withTimeoutOrNull(5_000L) { chapterLoader.load(id, speculative = true) }) {
                    is ApiResult.Success -> result.data
                    is ApiResult.Failure -> {
                        holder.handleReadError(visibleEpoch, id, result.error)
                        if (holder.visibleEpoch != visibleEpoch) return@LaunchedEffect
                        continue
                    }
                    null -> continue
                }
            if (!canPreview(candidate) || candidate.node.id != id) continue
            val comic = isGallery || candidate.pages.isNotEmpty() || candidate.node.kind == "FOLDER"
            if (!comic && peekEnabled) {
                val key = preparedKey(candidate, spec)
                if (existing?.pages?.key != key) {
                    try {
                        val layout = holder.novelPageLayouts.get(candidate, key) { first ->
                            if (direction > 0 && candidate.node.blocks.size > 384 &&
                                holder.visibleEpoch == visibleEpoch && novelLayout == spec &&
                                neighborId(direction) == id && canPreview(candidate)
                            ) firstNextPage = NovelChapterFirstPage(candidate, key, first)
                        }
                        if (holder.visibleEpoch == visibleEpoch && novelLayout == spec &&
                            neighborId(direction) == id && canPreview(candidate)
                        ) holder.rememberPagedPeek(direction, NovelChapterPeek(candidate, layout))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Only the foreground request surfaces a preparation error.
                    }
                }
            }
            if (direction > 0) {
                neighborMedia = if (comic) {
                    candidate.pages.take(2).mapNotNull { page ->
                        candidate.resolvePageUrl(workId, page, container.endpoints)
                    }
                } else {
                    candidate.node.blocks.asSequence().filter { it.type == "image" }.take(2)
                        .mapNotNull { block -> block.mediaId?.let { candidate.resolveMediaUrl(workId, it, container.endpoints) } }
                        .toList()
                }
            }
        }
        mediaPrefetch.warm(neighborMedia, spec.metrics.contentWidthPx)
    }

    // Revalidate the displayed chapter independently of cached neighbor preparation.
    LaunchedEffect(holder, visibleEpoch) {
        val current = nodeDetail ?: return@LaunchedEffect
        if (current.fromDownload) return@LaunchedEffect
        delay(300L)
        // The foreground load may have just joined the neighbor's request.
        // Do not immediately issue a second GET for the same public text.
        if (localCopy || !container.isNetworkConnected() ||
            container.workRepository.peekRecentPublicText(workId, current.node.id, holder.work) == current
        ) return@LaunchedEffect
        if (!container.swrCache.isPrefetchAllowed()) return@LaunchedEffect
        val recheck = withTimeoutOrNull(5_000L) {
            var result = container.workRepository.getNode(workId, current.node.id, speculative = true)
            while (result is ApiResult.Failure && result.error.errorCode == "reader.prefetch_busy") {
                delay(500L)
                if (!container.swrCache.isPrefetchAllowed()) break
                result = container.workRepository.getNode(workId, current.node.id, speculative = true)
            }
            result
        }
        when (recheck) {
            is ApiResult.Failure -> holder.handleReadError(visibleEpoch, current.node.id, recheck.error)
            is ApiResult.Success -> {
                val refreshed = recheck.data
                if (refreshed.review.level == "BANNED" || refreshed.requiresWarning) {
                    holder.updateVisibleRestriction(visibleEpoch, refreshed)
                }
            }
            null -> Unit
        }
    }

    // 3. Debounced position persistence (~2.0s after any page turn / chapter switch)
    LaunchedEffect(holder, authed, scopedUserId, holder.initialCloudSyncReady) {
        if (!holder.initialCloudSyncReady) return@LaunchedEffect
        holder.positionRevisionFlow.collectLatest { revision ->
            if (revision <= 0L) return@collectLatest
            delay(1_800L)
            delay(220L)
            if (tracker.hasPositionChangedSinceLastFlush()) {
                tracker.flushAsync(
                    authenticated = latestAuthed,
                    userId = latestScopedUserId,
                    active = true,
                    readingMode = currentModeString(),
                    localMeta = holder.buildLocalMeta(),
                    allowServerWrite = true,
                )
            }
        }
    }

    // 4. Periodic active-reading ticker (1s tick gated by 120s inactivity guard, 15s flush)
    LaunchedEffect(holder) {
        var counter = 0
        while (true) {
            delay(1000L)
            if (isReaderForegrounded &&
                !chromeVisible &&
                !showTocSheet &&
                !showSupplementalSheet &&
                !showSettingsSheet &&
                discussionTarget == null &&
                tracker.isUserRecentlyActive()
            ) {
                tracker.tickActive(1.0)
            }
            counter++
            if (counter >= 15) {
                counter = 0
                tracker.flush(
                    authenticated = latestAuthed,
                    userId = latestScopedUserId,
                    active = isReaderForegrounded && tracker.isUserRecentlyActive(),
                    readingMode = currentModeString(),
                    localMeta = holder.buildLocalMeta(),
                    allowServerWrite = holder.initialCloudSyncReady,
                )
            }
        }
    }

    // 4b. Lightweight real-time cross-device SSE subscription while reader is foregrounded
    LaunchedEffect(holder, workId, authed, scopedUserId, holder.initialCloudSyncReady, isReaderForegrounded) {
        if (!authed || !holder.initialCloudSyncReady || !isReaderForegrounded) return@LaunchedEffect
        container.readingEventStream.observeWork(
            workId = workId,
            deviceId = container.deviceId,
            sinceSeqProvider = tracker::currentKnownServerCursorSeq,
            onServerTime = container.clockCalibrator::recordServerTime,
        ).collect { ev ->
            tracker.handleSseEvent(ev, isGallery = holder.work?.isGallery == true)
        }
    }

    // 5. Lifecycle save (ON_PAUSE / ON_STOP / onDispose on appScope) + cross-device sync on ON_RESUME
    DisposableEffect(lifecycleOwner, holder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isReaderForegrounded = false
                    (holder.transition as? ReaderChapterTransition.Loading)?.request?.takeIf { it.turn != null }
                        ?.let { holder.cancelTransition(it.token) }
                    if (holder.lastPausedAtMs == 0L || event == Lifecycle.Event.ON_PAUSE) {
                        holder.lastPausedAtMs = System.currentTimeMillis()
                    }
                    tracker.flushAsync(
                        authenticated = latestAuthed,
                        userId = latestScopedUserId,
                        active = false,
                        readingMode = currentModeString(),
                        localMeta = holder.buildLocalMeta(),
                        allowServerWrite = holder.initialCloudSyncReady,
                    )
                }
                Lifecycle.Event.ON_RESUME -> {
                    isReaderForegrounded = true
                    tracker.recordUserInteraction()
                    val pausedAt = holder.lastPausedAtMs
                    val awayMs = if (pausedAt > 0L) System.currentTimeMillis() - pausedAt else 0L
                    holder.lastPausedAtMs = 0L
                    if (!localCopy && latestAuthed && awayMs >= 5_000L) {
                        val resumeRevision = holder.navigationRevision
                        val resumeUserId = latestScopedUserId
                        scope.launch {
                            container.syncPendingLocalProgress(workIdFilter = workId)
                            val authState = tracker.fetchAuthoritativeReadingState(authenticated = true)
                            val outcome = tracker.openSession(authenticated = true, forceReopen = true)
                            if (resumeRevision != holder.navigationRevision || resumeUserId != latestScopedUserId) return@launch
                            if (tracker.syncUiEvent.value is ReaderSyncUiEvent.ConflictChoice) return@launch
                            val remoteLocator = authState?.activeLocator ?: outcome?.activeLocator
                            val remotePos = authState?.position ?: outcome?.serverPosition ?: return@launch
                            val resolved = remoteLocator?.let { holder.buildPositionFromLocator(it) }
                                ?: holder.buildPositionFromServer(remotePos)
                                ?: return@launch
                            val (remoteEp, remoteRestore) = resolved
                            val curEp = holder.targetNodeId
                            val curAnchor = curEp?.let { holder.getAnchor(it) }
                            val remoteChanged = when {
                                remoteEp != curEp -> true
                                holder.work?.isGallery == true &&
                                    !remoteRestore.comicPageId.isNullOrBlank() &&
                                    remoteRestore.comicPageId != curAnchor?.comicPageId -> true
                                holder.work?.isGallery != true &&
                                    !remoteRestore.blockId.isNullOrBlank() &&
                                    remoteRestore.blockId != curAnchor?.blockId -> true
                                else -> false
                            }
                            if (remoteChanged) {
                                applyCloudPosition(remotePos, notifyToast = true, activeLocator = remoteLocator)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tracker.flushAsync(
                authenticated = latestAuthed,
                userId = latestScopedUserId,
                active = false,
                readingMode = currentModeString(),
                localMeta = holder.buildLocalMeta(),
                allowServerWrite = holder.initialCloudSyncReady,
            )
        }
    }

    // 6. Apply real cross-device divergence detected on legacy 409 or v2 FastForwardWithUndo
    LaunchedEffect(remoteSyncEvent?.eventSeq) {
        val event = remoteSyncEvent ?: return@LaunchedEffect
        if (event.navigationRevision == holder.navigationRevision) {
            applyCloudPosition(event.position, notifyToast = true)
        }
        tracker.clearRemoteSyncEvent(event.eventSeq)
    }

    LaunchedEffect(syncUiEvent?.eventSeq) {
        val ev = syncUiEvent ?: return@LaunchedEffect
        if (ev is ReaderSyncUiEvent.FastForwardWithUndo) {
            if (ev.shouldNavigate && handledAutoNavSeq != ev.eventSeq) {
                handledAutoNavSeq = ev.eventSeq
                applyCloudLocator(ev.targetLocator, notifyToast = false)
            }
            // Auto-dismiss undoable toast after 8s so it never clutters the reading canvas
            delay(8_000L)
            tracker.clearSyncUiEvent(ev.eventSeq)
        }
    }

    fun captureUndoAnchor(): ReaderJumpAnchor? {
        val nid = holder.nodeDetail?.node?.id ?: return null
        val snap = holder.currentBookmarkSnapshot?.takeIf { it.nodeId == nid }
        return ReaderJumpAnchor(
            nodeId = nid,
            blockId = snap?.blockId,
            charOffset = snap?.charOffset ?: 0,
            pageId = snap?.pageId,
            pageIndex = snap?.pageIndex,
            nonce = 0,
        )
    }

    fun navigateToNode(
        targetNodeId: String,
        recordUndo: Boolean = false,
        fromEnd: Boolean = false,
        targetAnchor: ReaderJumpAnchor? = null,
    ) {
        if (targetNodeId.isBlank()) return
        holder.markUserNavigation()
        tracker.markNavigationIntent(if (recordUndo) "EXPLICIT_JUMP" else "LINEAR_READ")
        if (recordUndo) captureUndoAnchor()?.let { holder.undoJumpAnchor = it }
        holder.requestChapter(targetNodeId, fromEnd = fromEnd, jump = targetAnchor)
    }

    fun requestNovelTurn(direction: Int, fromEnd: Boolean, gesture: NovelTurnGesture, expectedToken: Long? = null) {
        if (holder.visibleEpoch != visibleEpoch || showSettingsSheet) return
        val pending = (holder.transition as? ReaderChapterTransition.Loading)?.request?.takeIf { it.turn != null }
        if (pending?.token != expectedToken) return
        if (pending != null) {
            if (pending.direction != direction) {
                holder.cancelTransition(pending.token)
                queuedTurn = null
                if (neighborId(direction) == null) {
                    showReaderBanner(if (direction < 0) "已是第一章" else "已读到最新一章", ReaderBannerTone.BOUNDARY)
                }
            } else if (preparedTurn?.request?.token == pending.token) {
                queuedTurn = pending.token to direction
            }
            return
        }
        val targetId = neighborId(direction)
        if (targetId == null) {
            showReaderBanner(if (direction < 0) "已是第一章" else "已读到最新一章", ReaderBannerTone.BOUNDARY)
            return
        }
        val spec = novelLayout ?: return
        holder.markUserNavigation()
        val failed = holder.transition as? ReaderChapterTransition.Failed
        holder.requestChapter(
            nodeId = targetId,
            fromEnd = fromEnd,
            forceRefresh = failed?.request?.nodeId == targetId,
            direction = direction,
            turn = NovelChapterTurn(visibleEpoch, spec, latestPrefs.novelFlipMode, gesture),
        )
    }

    fun retryChapter(requested: ReaderChapterTransition, forceRefresh: Boolean = true) {
        val request = requested.request
        if (holder.transition?.request?.token != request.token) return
        val turn = request.turn
        if (turn == null) {
            holder.retry(requested, forceRefresh)
            return
        }
        val spec = novelLayout ?: return
        if (turn.sourceEpoch != holder.visibleEpoch || neighborId(request.direction) != request.nodeId) {
            holder.cancelTransition(request.token)
            return
        }
        holder.requestChapter(
            nodeId = request.nodeId,
            fromEnd = request.fromEnd,
            restore = request.restore,
            jump = request.jump,
            forceRefresh = forceRefresh,
            direction = request.direction,
            turn = turn.copy(layout = spec, mode = latestPrefs.novelFlipMode).takeIf { peekEnabled },
        )
    }

    var unexpectedScrollWarning by remember(holder, visibleEpoch) { mutableStateOf<String?>(null) }
    val scrollItems = if (isGallery) holder.scrollComicEpisodes else holder.scrollNovelChapters
    val scrollTail = scrollItems.lastOrNull()
    val scrollTarget = scrollTail?.let { resolveReaderNeighbor(it, readableIds, 1) }
    val scrollPrompt = scrollTarget?.takeIf { id ->
        scrollItems.none { it.node.id == id } &&
            (unexpectedScrollWarning == id || work?.needsChapterPrompt(id) == true)
    }
    val openScrollWarning: (() -> Unit)? = scrollPrompt?.let { id ->
        {
            if (holder.visibleEpoch == visibleEpoch && holder.transition == null) {
                holder.requestChapter(id, forceRefresh = true)
            }
        }
    }

    fun appendNextScrollNode(retry: Boolean = false) {
        if (appendJob != null || holder.transition != null) return
        if (!retry && scrollAppendRetryAtMs > System.currentTimeMillis()) return
        val currentList = if (isGallery) holder.scrollComicEpisodes else holder.scrollNovelChapters
        val tail = currentList.lastOrNull() ?: return
        val currentReadable = holder.currentReadableNodes()
        val tailIndex = currentReadable.indexOfFirst { it.id == tail.node.id }
        val nextId = tail.next ?: currentReadable.getOrNull(tailIndex + 1)?.id?.takeIf { tailIndex >= 0 } ?: return
        if (currentList.any { it.node.id == nextId }) return
        if (holder.work?.needsChapterPrompt(nextId) == true || unexpectedScrollWarning == nextId) return
        val trimCount = (currentList.size + 1 - READER_SCROLL_WINDOW_SIZE).coerceAtLeast(0)
        if (trimCount > currentList.indexOfFirst { it.node.id == holder.nodeDetail?.node?.id }) return

        val knownLevel = holder.work?.reviews?.get(nextId)?.level
        if (knownLevel == "BANNED") {
            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
            showReaderBanner("后续内容当前受限，请从目录打开", ReaderBannerTone.BOUNDARY)
            return
        }

        val epoch = holder.visibleEpoch
        appendError = null
        appendJob = scope.launch {
            try {
                val result = withTimeoutOrNull(12_000L) { chapterLoader.load(nextId, forceRefresh = retry) }
                if (holder.visibleEpoch != epoch || holder.transition != null) return@launch
                when (result) {
                    is ApiResult.Success -> {
                        val payload = result.data
                        if (payload.requiresWarning || (knownLevel == "LIMITED" && payload.accessState != "ALLOW")) {
                            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                            unexpectedScrollWarning = nextId
                        } else if (payload.review.level == "BANNED") {
                            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                            showReaderBanner("后续内容当前受限，请从目录打开", ReaderBannerTone.BOUNDARY)
                        } else if (payload.node.id == nextId && payload.redirectNodeId == null) {
                            val latest = if (isGallery) holder.scrollComicEpisodes else holder.scrollNovelChapters
                            if (latest.lastOrNull()?.node?.id == tail.node.id) {
                                appendReaderChapter(latest, holder.nodeDetail?.node?.id, payload, READER_SCROLL_WINDOW_SIZE)
                                    ?.let { retained ->
                                        if (isGallery) holder.scrollComicEpisodes = retained
                                        else holder.scrollNovelChapters = retained
                                        scrollAppendRetryAtMs = 0L
                                    }
                            }
                        } else {
                            appendError = "后续章节链接无法解析，请从目录打开"
                            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                        }
                    }
                    is ApiResult.Failure, null -> {
                        scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                        if (result is ApiResult.Failure) holder.handleReadError(epoch, nextId, result.error)
                        appendError = (result as? ApiResult.Failure)?.error?.message ?: "章节加载超时，请重试"
                    }
                }
            } finally {
                appendJob = null
            }
        }
    }

    LaunchedEffect(holder, visibleEpoch, transition?.request?.token, prefs.novelFlipMode, prefs.comicReadMode) {
        appendJob?.cancel()
        appendError = null
        scrollAppendRetryAtMs = 0L
    }

    fun removeBookmarks(targets: List<InkBookmarkDto>, toastMessage: String = "已移除书签") {
        if (targets.isEmpty() || bookmarkBusy) return
        haptic(IgngHapticKind.Confirm)
        scope.launch {
            bookmarkBusy = true
            var firstError: String? = null
            var anyQueuedOffline = false
            targets.forEach { bm ->
                when (val res = container.deleteBookmark(workId, bm)) {
                    is ApiResult.Success -> if (!res.data) anyQueuedOffline = true
                    is ApiResult.Failure -> if (firstError == null) firstError = res.error.message
                }
            }
            bookmarkBusy = false
            val err = firstError
            if (err != null) {
                showReaderBanner(err, ReaderBannerTone.ERROR)
            } else if (anyQueuedOffline) {
                showReaderBanner("已本地移除书签，联网后自动同步", ReaderBannerTone.NEUTRAL)
            } else {
                showReaderBanner(toastMessage, ReaderBannerTone.NEUTRAL)
            }
        }
    }

    val scrollAnchor = holder.getScrollAnchor()
    val stageBg = if (isGallery) Color(0xFF0E1013) else Color(readerTheme.bgHex)
    val chapterTitle = nodeDetail?.node?.let { InkFormatters.displayNodeTitle(it) }
        ?: readableNodes.getOrNull(currentIndex)?.let { InkFormatters.displayNodeTitle(it) }
        ?: ""

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val fontResolver = LocalFontFamilyResolver.current
    val captionStyle = IgngTheme.type.meta
    val essayTitleStyle = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
    val essayExcerptStyle = IgngTheme.type.caption
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(stageBg),
    ) {
        val spec = remember(
            maxWidth,
            maxHeight,
            safeInsets,
            prefs,
            readerTheme,
            density,
            layoutDirection,
            fontResolver,
            captionStyle,
            essayTitleStyle,
            essayExcerptStyle,
            cacheSessionStamp,
        ) {
            NovelLayoutSpec(
                metrics = computeReaderPageMetrics(maxWidth, maxHeight, safeInsets, prefs, density),
                density = density,
                layoutDirection = layoutDirection,
                fontResolver = fontResolver,
                preferences = prefs.novelLayoutPreferences(),
                theme = readerTheme,
                captionStyle = captionStyle,
                sessionStamp = cacheSessionStamp,
                essayTitleStyle = essayTitleStyle,
                essayExcerptStyle = essayExcerptStyle,
            )
        }
        SideEffect { novelLayout = spec }
        val currentDetail = nodeDetail

        when {
            workError != null && work == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                IgngErrorTile(
                    message = workError,
                    onRetry = { holder.workLoadAttempt++ },
                )
            }

            currentDetail == null && (loading != null || (work == null && confirmation == null && failure == null)) -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                IgngLoadingCenter(loading = true)
            }

            failure != null && currentDetail == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                IgngErrorTile(
                    message = failure.message,
                    onRetry = { retryChapter(failure) },
                )
            }

            currentDetail != null -> CompositionLocalProvider(LocalReaderImages provides images) {
                if (isGallery) {
                    ComicStage(
                        container = container,
                        workId = workId,
                        work = work,
                        nodeDetail = currentDetail,
                        scrollEpisodes = holder.scrollComicEpisodes,
                        loadingNextEpisode = loadingNextScrollChapter,
                        streamEpoch = visibleEpoch,
                        scrollAnchor = scrollAnchor,
                        mediaPrefetch = mediaPrefetch,
                        episodeIndex = currentIndex,
                        totalEpisodes = readableNodes.size,
                        bookProgressIndex = bookProgressIndex,
                        statusClockState = statusClockState,
                        initialStartFromEnd = holder.startFromEndNodeId == currentDetail.node.id,
                        pendingRestore = holder.pendingRestore,
                        savedAnchor = holder.getAnchor(currentDetail.node.id),
                        chromeVisible = chromeVisible,
                        jumpAnchor = holder.pendingJumpAnchor,
                        chapterBookmarks = bookmarks,
                        safeInsets = safeInsets,
                        prefs = prefs,
                        pageTurnEvents = pageTurnFlow,
                        onToggleChrome = { chromeVisible = !chromeVisible },
                        onCloseChrome = { chromeVisible = false },
                        onPrevEpisode = turn@{ fromEnd ->
                            if (holder.visibleEpoch != visibleEpoch) return@turn
                            val prevId = currentDetail.previous ?: readableNodes.getOrNull(currentIndex - 1)?.id
                            if (prevId != null) navigateToNode(prevId, fromEnd = fromEnd) else {
                                holder.markUserNavigation()
                                holder.cancelTransition()
                                showReaderBanner("已是第一话", ReaderBannerTone.BOUNDARY)
                            }
                        },
                        onNextEpisode = turn@{
                            if (holder.visibleEpoch != visibleEpoch) return@turn
                            val nextId = currentDetail.next ?: readableNodes.getOrNull(currentIndex + 1)?.id
                            if (nextId != null) navigateToNode(nextId, fromEnd = false) else {
                                holder.markUserNavigation()
                                holder.cancelTransition()
                                showReaderBanner("已读到最新一话", ReaderBannerTone.BOUNDARY)
                            }
                        },
                        onAppendNextScrollEpisode = { appendNextScrollNode() },
                        onOpenScrollWarning = openScrollWarning,
                        onActiveScrollEpisodeChanged = { ep ->
                            if (holder.visibleEpoch == visibleEpoch && holder.nodeDetail?.node?.id != ep.node.id) {
                                holder.markUserNavigation()
                                holder.cancelTransition()
                                tracker.flushAsync(
                                    authenticated = latestAuthed,
                                    userId = latestScopedUserId,
                                    active = true,
                                    readingMode = currentModeString(),
                                    localMeta = holder.buildLocalMeta(),
                                    allowServerWrite = holder.initialCloudSyncReady,
                                )
                                tracker.clearViewportPosition()
                                holder.updateVisibleChapter(ep)
                            }
                        },
                        onSaveScrollAnchor = { rowKey, offset ->
                            if (holder.visibleEpoch == visibleEpoch) holder.rememberScrollAnchor(rowKey, offset)
                        },
                        onConsumeRestore = { epId, token -> holder.consumeRestoreIfMatches(epId, token) },
                        onConsumeJumpAnchor = { nonce -> holder.consumeJumpAnchorIfMatches(nonce) },
                        onSaveMemoryAnchor = { epId, anchor ->
                            if (holder.visibleEpoch == visibleEpoch) holder.rememberAnchor(epId, anchor)
                        },
                        onOpenWorkDetail = {
                            chromeVisible = false
                            onOpenWorkDetail(workId)
                        },
                        onOpenEpisodeComments = { epId, epTitle ->
                            discussionTarget = DiscussionTarget(
                                targetType = "CHAPTER",
                                title = "本话讨论",
                                subtitle = epTitle,
                                nodeId = epId,
                            )
                        },
                        onOpenImageComments = { page, epTitle ->
                            discussionTarget = DiscussionTarget(
                                targetType = "IMAGE",
                                title = "图片评论",
                                subtitle = page.name.ifBlank { epTitle },
                                nodeId = page.id,
                            )
                        },
                        onLongPressPage = { page, url, ep ->
                            haptic(IgngHapticKind.Confirm)
                            longPressedComicPage = LongPressedComicTarget(page = page, url = url, episode = ep)
                        },
                        onVisibleProgress = progress@{ report ->
                            val epId = report.episodeNodeId
                            if (holder.visibleEpoch != visibleEpoch || holder.nodeDetail?.node?.id != epId) return@progress
                            val normalized = ReadingHeartbeatProtocol.normalizeComicPosition(
                                episodeNodeId = epId,
                                pageId = report.pageId,
                                episodeKind = report.episodeKind,
                                offset = report.offset,
                                pageIndex = report.pageIndex,
                                chapterProgress = report.chapterProgress,
                                bookProgress = report.bookProgress,
                            )
                            if (prefs.comicReadMode != InkComicReadMode.SCROLL) holder.clearScrollAnchor()
                            holder.recordVisiblePosition(normalized)
                            report.visibleUnitRanges.forEach { (uid, s, e) -> tracker.recordVisibleUnit(uid, s, e) }
                            savedPosition.nodeId = epId
                            savedPosition.blockId = null
                            savedPosition.offset = normalized.offset
                            savedPosition.comicPageId = report.pageId
                        },
                        onCurrentBookmarkState = { snapshot, matched ->
                            if (holder.visibleEpoch == visibleEpoch && holder.nodeDetail?.node?.id == snapshot.nodeId) {
                                holder.currentBookmarkSnapshot = snapshot
                                if (matchedBookmarksAtPos != matched) {
                                    matchedBookmarksAtPos = matched
                                }
                            }
                        },
                    )
                } else {
                    NovelStage(
                        workId = workId,
                        work = work,
                        nodeDetail = currentDetail,
                        hasPrevChapter = hasPrevChapter,
                        hasNextChapter = hasNextChapter,
                        preparedPages = holder.preparedNovelPages,
                        scrollChapters = holder.scrollNovelChapters,
                        loadingNextScrollChapter = loadingNextScrollChapter,
                        streamEpoch = visibleEpoch,
                        scrollAnchor = scrollAnchor,
                        mediaPrefetch = mediaPrefetch,
                        pageLayouts = holder.novelPageLayouts,
                        chapterIndex = currentIndex,
                        totalChapters = readableNodes.size,
                        bookProgressIndex = bookProgressIndex,
                        statusClockState = statusClockState,
                        initialStartFromEnd = holder.startFromEndNodeId == currentDetail.node.id,
                        pendingRestore = holder.pendingRestore,
                        savedAnchor = holder.getAnchor(currentDetail.node.id),
                        jumpAnchor = holder.pendingJumpAnchor,
                        chapterBookmarks = bookmarks,
                        chromeVisible = chromeVisible,
                        safeInsets = safeInsets,
                        frozenImageRegistry = frozenImageRegistry,
                        prefs = prefs,
                        readerTheme = readerTheme,
                        endpoints = container.endpoints,
                        pageTurnEvents = pageTurnFlow,
                        acceptsInput = !showSettingsSheet,
                        layoutSessionStamp = cacheSessionStamp,
                        onPageViewport = prefetchPosition::update,
                        firstNextPage = firstNextPage?.takeIf {
                            peekEnabled && nextEntry?.data == it.chapter && canPreview(it.chapter)
                        },
                        peekPrev = pagedPeekPrev,
                        peekNext = pagedPeekNext,
                        pendingChapterTurn = pendingNovelTurn,
                        preparedChapterTurn = visiblePreparedTurn,
                        onRequestChapterTurn = ::requestNovelTurn,
                        onChapterTurnMenu = { token ->
                            if (holder.transition?.request?.token == token) {
                                if (visiblePreparedTurn?.request?.token == token) {
                                    menuAfterTurn = token
                                } else {
                                    holder.cancelTransition(token)
                                    chromeVisible = true
                                }
                            }
                        },
                        onPreparedPages = { pages -> holder.rememberVisiblePages(visibleEpoch, currentDetail, pages) },
                        onToggleChrome = { chromeVisible = !chromeVisible },
                        onCloseChrome = { chromeVisible = false },
                        onAppendNextScrollChapter = { appendNextScrollNode() },
                        onOpenScrollWarning = openScrollWarning,
                        onActiveScrollChapterChanged = { ch ->
                            if (holder.visibleEpoch == visibleEpoch && holder.nodeDetail?.node?.id != ch.node.id) {
                                holder.markUserNavigation()
                                holder.cancelTransition()
                                tracker.flushAsync(
                                    authenticated = latestAuthed,
                                    userId = latestScopedUserId,
                                    active = true,
                                    readingMode = currentModeString(),
                                    localMeta = holder.buildLocalMeta(),
                                    allowServerWrite = holder.initialCloudSyncReady,
                                )
                                tracker.clearViewportPosition()
                                holder.updateVisibleChapter(ch)
                            }
                        },
                        onSaveScrollAnchor = { rowKey, offset ->
                            if (holder.visibleEpoch == visibleEpoch) holder.rememberScrollAnchor(rowKey, offset)
                        },
                        onConsumeRestore = { epId, token -> holder.consumeRestoreIfMatches(epId, token) },
                        onConsumeJumpAnchor = { nonce -> holder.consumeJumpAnchorIfMatches(nonce) },
                        onSaveMemoryAnchor = { epId, anchor ->
                            if (holder.visibleEpoch == visibleEpoch) holder.rememberAnchor(epId, anchor)
                        },
                        onOpenWorkDetail = {
                            chromeVisible = false
                            onOpenWorkDetail(workId)
                        },
                        onOpenEssay = { essayId ->
                            chromeVisible = false
                            onOpenEssayDetail(workId, essayId)
                        },
                        essaysIndex = essaysIndex,
                        onOpenChapterComments = { chId, chTitle ->
                            discussionTarget = DiscussionTarget(
                                targetType = "CHAPTER",
                                title = "本章讨论",
                                subtitle = chTitle,
                                nodeId = chId,
                            )
                        },
                        onOpenBlockComments = { chId, chTitle, block ->
                            discussionTarget = DiscussionTarget(
                                targetType = "BLOCK",
                                title = blockCommentTitle(block),
                                subtitle = chTitle,
                                quoteExcerpt = blockCommentQuote(block),
                                nodeId = chId,
                                blockId = block.id,
                            )
                        },
                        onOpenSupplementalMatch = { match ->
                            chromeVisible = false
                            supplementalFocus = match
                            showSupplementalSheet = true
                        },
                        onReportBlock = { chId, block ->
                            val targetId = "$chId:${block.id}"
                            if (!authed) onRequireLogin() else reportTarget = "BLOCK" to targetId
                        },
                        onOpenImageLightbox = { url, caption ->
                            lightboxPayload = LightboxPayload(
                                urls = listOf(url),
                                initialIndex = 0,
                                titles = listOf(caption ?: chapterTitle),
                            )
                        },
                        onVisibleProgress = progress@{ report ->
                            val chId = report.chapterNodeId
                            if (holder.visibleEpoch != visibleEpoch || holder.nodeDetail?.node?.id != chId) return@progress
                            val validBlockId = report.blockId
                            val normalized = ReadingHeartbeatProtocol.normalizeNovelPosition(
                                chapterNodeId = chId,
                                blockId = validBlockId,
                                validUnitBlockIds = validBlockId?.let(::setOf).orEmpty(),
                                intraBlockOffset = report.offset,
                                charOffset = report.charOffset,
                                textQuote = report.textQuote.takeIf {
                                    holder.work?.mayKeepExcerpt(chId) == true && holder.nodeDetail?.permitsOffline == true
                                },
                                chapterProgress = report.chapterProgress,
                                bookProgress = report.bookProgress,
                            )
                            if (prefs.novelFlipMode != InkNovelFlipMode.SCROLL) holder.clearScrollAnchor()
                            holder.recordVisiblePosition(normalized)
                            report.visibleUnitRanges.forEach { (uid, s, e) -> tracker.recordVisibleUnit(uid, s, e) }
                            savedPosition.nodeId = chId
                            savedPosition.blockId = normalized.blockId
                            savedPosition.offset = normalized.offset
                            savedPosition.comicPageId = null
                        },
                        onCurrentBookmarkState = { snapshot, matched ->
                            if (holder.visibleEpoch == visibleEpoch && holder.nodeDetail?.node?.id == snapshot.nodeId) {
                                holder.currentBookmarkSnapshot = snapshot
                                if (matchedBookmarksAtPos != matched) {
                                    matchedBookmarksAtPos = matched
                                }
                            }
                        },
                        onShowMessage = { msg -> showReaderBanner(msg, ReaderBannerTone.NEUTRAL) },
                    )
                }
            }
        }

        // Top Chrome
        ReaderTopChrome(
            visible = chromeVisible,
            safeInsets = safeInsets,
            workTitle = work?.title.orEmpty(),
            chapterTitle = chapterTitle,
            syncStatusLabel = if (authed) syncStatusLabel else "本机阅读",
            readingEpoch = liveReadingEpoch,
            isBookmarked = matchedBookmarksAtPos.isNotEmpty(),
            bookmarkBusy = bookmarkBusy,
            isNight = readerTheme.isDark || isGallery,
            isGallery = isGallery,
            chapterCommentCount = nodeDetail?.commentCounts?.chapter ?: 0,
            onBack = onBack,
            onToggleBookmark = {
                if (bookmarkBusy) return@ReaderTopChrome
                val matched = matchedBookmarksAtPos
                if (matched.isNotEmpty()) {
                    removeBookmarks(matched, toastMessage = "已移除当前位置书签")
                    return@ReaderTopChrome
                }
                val nid = activeNodeId?.takeIf { it.isNotBlank() } ?: return@ReaderTopChrome
                val snap = holder.currentBookmarkSnapshot?.takeIf { it.nodeId == nid }
                    ?: CurrentBookmarkSnapshot(nodeId = nid, excerpt = chapterTitle)
                if (snap.isSpecialPage) {
                    showReaderBanner("随笔页暂不支持添加书签", ReaderBannerTone.NEUTRAL)
                    return@ReaderTopChrome
                }
                haptic(IgngHapticKind.Confirm)
                scope.launch {
                    bookmarkBusy = true
                    val req = InkCreateBookmarkRequest(
                        nodeId = nid,
                        blockId = snap.blockId,
                        charOffset = snap.charOffset,
                        pageId = snap.pageId,
                        pageIndex = snap.pageIndex,
                        progressRatio = snap.progressRatio,
                        chapterTitle = chapterTitle,
                        excerpt = if (holder.work?.mayKeepExcerpt(nid) == true &&
                            holder.nodeDetail?.let { it.node.id == nid && it.permitsOffline } == true
                        ) snap.excerpt else "",
                    )
                    when (val res = container.createBookmark(workId, req)) {
                        is ApiResult.Success -> {
                            val msg = when {
                                res.data -> "已添加书签"
                                authed -> "已暂存本机书签，联网后自动同步"
                                else -> "已添加书签（本机）"
                            }
                            showReaderBanner(msg, ReaderBannerTone.NEUTRAL)
                        }
                        is ApiResult.Failure -> showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                    }
                    bookmarkBusy = false
                }
            },
            onOpenChapterComments = {
                val curId = nodeDetail?.node?.id ?: activeNodeId ?: return@ReaderTopChrome
                chromeVisible = false
                discussionTarget = DiscussionTarget(
                    targetType = "CHAPTER",
                    title = if (isGallery) "本话讨论" else "本章讨论",
                    subtitle = chapterTitle,
                    nodeId = curId,
                )
            },
            onOpenWorkDetail = {
                chromeVisible = false
                onOpenWorkDetail(workId)
            },
            onOpenEssays = {
                chromeVisible = false
                onOpenEssays(workId)
            },
            onOpenDownload = if (!localCopy && work?.canOpenDownloadSheet == true) ({
                chromeVisible = false
                showDownloadSheet = true
            }) else null,
            onRefreshChapter = {
                chromeVisible = false
                holder.requestChapter(activeNodeId, forceRefresh = true)
            },
            onResetReadingEpoch = {
                chromeVisible = false
                val firstId = readableNodes.firstOrNull()?.id ?: activeNodeId
                if (firstId.isNullOrBlank()) return@ReaderTopChrome
                scope.launch {
                    if (authed) {
                        val res = tracker.resetReadingEpoch(
                            authenticated = true,
                            userId = scopedUserId,
                            firstNodeId = firstId,
                            localMeta = holder.buildLocalMeta(nodeIdOverride = firstId),
                            isGallery = isGallery,
                        )
                        if (res != null) {
                            showReaderBanner("已开启第 ${res.readingEpoch} 周目重读", ReaderBannerTone.NEUTRAL)
                        } else {
                            showReaderBanner("已回到首章（联网后将同步新周目）", ReaderBannerTone.NEUTRAL)
                        }
                    } else {
                        showReaderBanner("已回到首章", ReaderBannerTone.NEUTRAL)
                    }
                    holder.markUserNavigation()
                    holder.requestChapter(firstId, restore = null)
                }
            },
            onReportChapter = {
                chromeVisible = false
                if (!authed) {
                    onRequireLogin()
                } else {
                    reportTarget = "CHAPTER" to (activeNodeId ?: workId.toString())
                }
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // Bottom Chrome
        ReaderBottomChrome(
            visible = chromeVisible,
            safeInsets = safeInsets,
            isGallery = isGallery,
            isNight = readerTheme.isDark || isGallery,
            readableNodes = readableNodes,
            currentIndex = currentIndex,
            bookProgressIndex = bookProgressIndex,
            canUndoJump = holder.undoJumpAnchor != null,
            onUndoJump = {
                val target = holder.undoJumpAnchor ?: return@ReaderBottomChrome
                holder.undoJumpAnchor = null
                navigateToNode(target.nodeId, recordUndo = false, targetAnchor = target)
            },
            onPrevChapter = {
                val prevId = nodeDetail?.previous ?: readableNodes.getOrNull(currentIndex - 1)?.id
                if (prevId != null) {
                    if (peekEnabled) {
                        chromeVisible = false
                        requestNovelTurn(-1, false, NovelTurnGesture.ChapterButton)
                    } else navigateToNode(prevId)
                } else {
                    showReaderBanner(if (isGallery) "已是第一话" else "已是第一章", ReaderBannerTone.BOUNDARY)
                }
            },
            onNextChapter = {
                val nextId = nodeDetail?.next ?: readableNodes.getOrNull(currentIndex + 1)?.id
                if (nextId != null) {
                    if (peekEnabled) {
                        chromeVisible = false
                        requestNovelTurn(1, false, NovelTurnGesture.ChapterButton)
                    } else navigateToNode(nextId)
                } else {
                    showReaderBanner(if (isGallery) "已读到最新一话" else "已读到最新一章", ReaderBannerTone.BOUNDARY)
                }
            },
            onJumpToIndex = { idx ->
                readableNodes.getOrNull(idx)?.let { node ->
                    navigateToNode(node.id, recordUndo = true)
                }
            },
            onOpenToc = {
                chromeVisible = false
                showTocSheet = true
            },
            onOpenSupplemental = {
                chromeVisible = false
                supplementalFocus = null
                showSupplementalSheet = true
            },
            onToggleNight = {
                scope.launch {
                    container.settingsRepository.updatePreferences { cur ->
                        if (readerTheme.isDark) {
                            cur.copy(
                                readerThemeMode = InkReaderThemeMode.DAY,
                                readerThemeId = cur.lastDayThemeId,
                            )
                        } else {
                            cur.copy(
                                readerThemeMode = InkReaderThemeMode.NIGHT,
                                readerThemeId = InkReaderThemeId.NIGHT,
                            )
                        }
                    }
                }
            },
            onOpenSettings = {
                pendingNovelTurn?.let { holder.cancelTransition(it.token) }
                chromeVisible = false
                showSettingsSheet = true
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // Non-modal floating sync pill (conflict choices, undoable auto-merge, return-to-mainline)
        ReaderSyncFloatingPill(
            event = syncUiEvent,
            safeInsets = safeInsets,
            chromeVisible = chromeVisible,
            isNight = readerTheme.isDark || isGallery,
            onAdoptRemote = { ev ->
                scope.launch {
                    val res = tracker.resolveConflictAction(
                        action = "ADOPT_REMOTE",
                        authenticated = latestAuthed,
                        userId = latestScopedUserId,
                        targetLocator = ev.remoteLocator,
                        ackCursorSeq = ev.ackCursorSeq,
                        localMeta = holder.buildLocalMeta(),
                        isGallery = isGallery,
                    )
                    val dest = res?.activeLocator ?: ev.remoteLocator
                    if (dest != null) {
                        applyCloudLocator(dest, notifyToast = false)
                        showReaderBanner("已同步至「${ev.remoteDeviceName ?: "另一设备"}」进度", ReaderBannerTone.NEUTRAL)
                    }
                }
            },
            onKeepLocal = { ev ->
                scope.launch {
                    val res = tracker.resolveConflictAction(
                        action = "KEEP_LOCAL",
                        authenticated = latestAuthed,
                        userId = latestScopedUserId,
                        targetLocator = ev.localLocator,
                        ackCursorSeq = ev.ackCursorSeq,
                        localMeta = holder.buildLocalMeta(),
                        isGallery = isGallery,
                    )
                    if (res != null) {
                        showReaderBanner("已保留本机阅读进度", ReaderBannerTone.NEUTRAL)
                    } else {
                        tracker.clearSyncUiEvent(ev.eventSeq)
                    }
                }
            },
            onUndoAutoMerge = { ev ->
                val undo = ev.undoLocator ?: return@ReaderSyncFloatingPill
                scope.launch {
                    tracker.resolveConflictAction(
                        action = "KEEP_LOCAL",
                        authenticated = latestAuthed,
                        userId = latestScopedUserId,
                        targetLocator = undo,
                        localMeta = holder.buildLocalMeta(),
                        isGallery = isGallery,
                    )
                    applyCloudLocator(undo, notifyToast = false)
                    showReaderBanner("已撤销同步，回到原位置", ReaderBannerTone.NEUTRAL)
                }
            },
            onReturnToMainline = { ev ->
                tracker.clearSyncUiEvent(ev.eventSeq)
                applyCloudLocator(ev.furthestLocator, notifyToast = false)
                showReaderBanner("已返回主线阅读进度", ReaderBannerTone.NEUTRAL)
            },
            onDismiss = { seq -> tracker.clearSyncUiEvent(seq) },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // Compact non-blocking top banner for reader boundary & action feedback
        ReaderTopBanner(
            message = activeBanner,
            safeInsets = safeInsets,
            chromeVisible = chromeVisible,
            isNight = readerTheme.isDark || isGallery,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if (currentDetail != null) {
            if (chromeVisible && !currentDetail.requiresWarning) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = 88.dp)) {
                    InkAdditionalWarnings(container, workId, currentDetail.mediaDelivery) {
                        holder.requestChapter(activeNodeId, forceRefresh = true)
                    }
                }
            }
            ReaderChapterStatusPill(
                loading = loading != null && (pendingNovelTurn == null || showTurnWait),
                errorMessage = failure?.message ?: appendError,
                safeInsets = safeInsets,
                chromeVisible = chromeVisible,
                isNight = readerTheme.isDark || isGallery,
                onRetry = { if (failure != null) retryChapter(failure) else appendNextScrollNode(retry = true) },
                onCancel = pendingNovelTurn?.let { request -> { holder.cancelTransition(request.token) } },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        if (confirmation != null) {
            RestrictedChapterOverlay(
                isBanned = false,
                reason = confirmation.chapter.warningMessage ?: confirmation.chapter.review.reason,
                hasNext = confirmation.chapter.next != null,
                onBack = { if (nodeDetail == null) onBack() else holder.cancelTransition(confirmation.request.token) },
                onContinue = {
                    val chapter = confirmation.chapter
                    if (container.workRepository.confirmReading(workId, chapter.warningChallenge, "node:" + chapter.node.id)) {
                        retryChapter(confirmation, forceRefresh = true)
                    } else {
                        browser.openUri(container.endpoints.chapterWebUrl(workId, chapter.node.id))
                    }
                },
                onNext = { confirmation.chapter.next?.let { navigateToNode(it) } },
            )
        }
    }

    // 1. TOC & Bookmarks Drawer
    if (showTocSheet && work != null) {
        InkTocSheet(
            work = work,
            currentNodeId = activeNodeId,
            bookmarks = bookmarks,
            showBookmarksTab = true,
            downloadedNodeIds = downloadedNodeIds,
            isOffline = localCopy || !container.isNetworkConnected(),
            onSelectChapter = { node ->
                showTocSheet = false
                navigateToNode(node.id, recordUndo = true)
            },
            onSelectBookmark = { bm ->
                showTocSheet = false
                navigateToNode(
                    targetNodeId = bm.nodeId,
                    recordUndo = true,
                    targetAnchor = ReaderJumpAnchor(
                        nodeId = bm.nodeId,
                        blockId = bm.blockId,
                        charOffset = bm.charOffset,
                        pageId = bm.pageId,
                        pageIndex = bm.pageIndex,
                    ),
                )
            },
            onDeleteBookmark = { bm ->
                removeBookmarks(listOf(bm), toastMessage = "已删除书签")
            },
            onOpenVolumeDiscussion = { vol ->
                showTocSheet = false
                discussionTarget = DiscussionTarget(
                    targetType = "VOLUME",
                    title = "分卷讨论",
                    subtitle = InkFormatters.displayNodeTitle(vol),
                    nodeId = vol.id,
                )
            },
            onDismiss = { showTocSheet = false },
        )
    }

    if (showDownloadSheet && work?.canOpenDownloadSheet == true) {
        InkOfflineDownloadSheet(
            container = container,
            work = work,
            currentNodeId = activeNodeId,
            preferRemainingPreset = true,
            onOpenDownloadsManager = onOpenDownloads,
            onShowMessage = { msg -> showReaderBanner(msg, ReaderBannerTone.NEUTRAL) },
            onDismiss = { showDownloadSheet = false },
        )
    }

    // 2. Spoiler-Projected Characters & Lore Drawer
    if (showSupplementalSheet && (!localCopy || work != null)) CompositionLocalProvider(LocalReaderImages provides images) {
        SupplementalDrawerSheet(
            downloadedWork = if (localCopy) work else null,
            container = container,
            workId = workId,
            currentNodeId = activeNodeId,
            currentNodeTitle = chapterTitle,
            initialFocus = supplementalFocus,
            onOpenCharacterDiscussion = { character: InkCharacterDto ->
                showSupplementalSheet = false
                supplementalFocus = null
                discussionTarget = DiscussionTarget(
                    targetType = "CHARACTER",
                    title = "角色讨论 · ${character.name}",
                    subtitle = work?.title,
                    characterId = character.id,
                )
            },
            onOpenImageLightbox = { urls, idx, titles ->
                lightboxPayload = LightboxPayload(urls = urls, initialIndex = idx, titles = titles)
            },
            onDismiss = {
                showSupplementalSheet = false
                supplementalFocus = null
            },
        )
    }

    // 3. Live-Preview Reader Settings Sheet
    if (showSettingsSheet) {
        ReaderSettingsSheet(
            prefs = prefs,
            isGallery = isGallery,
            onUpdate = { transform ->
                scope.launch { container.settingsRepository.updatePreferences(transform) }
            },
            onDismiss = { showSettingsSheet = false },
            sheetGesturesEnabled = isGallery,
        )
    }

    // 4. Comic Image Long-Press Quick Menu
    longPressedComicPage?.let { target ->
        val epTitle = InkFormatters.displayNodeTitle(target.episode.node)
        IgngDetailSheet(
            onDismiss = { longPressedComicPage = null },
            title = target.page.name.ifBlank { "漫画画页" },
            subtitle = epTitle,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IgngButton(
                    text = "查看高清原图",
                    icon = Icons.Outlined.ZoomIn,
                    style = IgngButtonStyle.Primary,
                    onClick = {
                        longPressedComicPage = null
                        val allUrls = target.episode.pages.mapNotNull { p ->
                            target.episode.resolvePageUrl(workId, p, container.endpoints)
                        }
                        val idx = allUrls.indexOf(target.url).coerceAtLeast(0)
                        lightboxPayload = LightboxPayload(
                            urls = allUrls.ifEmpty { listOf(target.url) },
                            initialIndex = idx,
                            titles = target.episode.pages.map { it.name.ifBlank { epTitle } },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                IgngButton(
                    text = "查看或发表图片评论",
                    icon = Icons.Outlined.ChatBubbleOutline,
                    style = IgngButtonStyle.Secondary,
                    onClick = {
                        longPressedComicPage = null
                        discussionTarget = DiscussionTarget(
                            targetType = "IMAGE",
                            title = "图片评论",
                            subtitle = target.page.name.ifBlank { epTitle },
                            nodeId = target.page.id,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                IgngButton(
                    text = "举报该画页",
                    icon = Icons.Outlined.Flag,
                    style = IgngButtonStyle.Ghost,
                    onClick = {
                        longPressedComicPage = null
                        if (!authed) onRequireLogin() else reportTarget = "IMAGE" to target.page.id
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // 6. Unified Discussion Sheet
    discussionTarget?.let { target ->
        InkDiscussionSheet(
            container = container,
            workId = workId,
            editionVersion = nodeDetail?.editionVersion ?: work?.editionVersion ?: 1,
            targetType = target.targetType,
            title = target.title,
            subtitle = target.subtitle,
            quoteExcerpt = target.quoteExcerpt,
            nodeId = target.nodeId,
            blockId = target.blockId,
            characterId = target.characterId,
            isWorkOwner = work?.isOwner == true,
            readingQualification = liveQualification ?: work?.reading,
            onRequireLogin = onRequireLogin,
            onDismiss = { discussionTarget = null },
            onCommentPosted = {
                val targetNodeForUpdate = when {
                    target.targetType == "IMAGE" -> holder.scrollComicEpisodes.firstOrNull { ep ->
                        ep.pages.any { it.id == target.nodeId }
                    } ?: holder.nodeDetail
                    !target.nodeId.isNullOrBlank() -> holder.scrollNovelChapters.firstOrNull { it.node.id == target.nodeId }
                        ?: holder.scrollComicEpisodes.firstOrNull { it.node.id == target.nodeId }
                        ?: holder.nodeDetail?.takeIf { it.node.id == target.nodeId }
                    else -> holder.nodeDetail
                }
                if (targetNodeForUpdate != null) {
                    val updatedCounts = when (target.targetType) {
                        "BLOCK" -> {
                            val bid = target.blockId
                            if (!bid.isNullOrBlank()) {
                                val nextMap = targetNodeForUpdate.commentCounts.blocks.toMutableMap()
                                nextMap[bid] = (nextMap[bid] ?: 0) + 1
                                targetNodeForUpdate.commentCounts.copy(blocks = nextMap)
                            } else {
                                targetNodeForUpdate.commentCounts
                            }
                        }
                        "CHAPTER" -> targetNodeForUpdate.commentCounts.copy(chapter = targetNodeForUpdate.commentCounts.chapter + 1)
                        "IMAGE" -> {
                            val pid = target.nodeId
                            if (!pid.isNullOrBlank()) {
                                val nextMap = targetNodeForUpdate.commentCounts.images.toMutableMap()
                                nextMap[pid] = (nextMap[pid] ?: 0) + 1
                                targetNodeForUpdate.commentCounts.copy(images = nextMap)
                            } else {
                                targetNodeForUpdate.commentCounts
                            }
                        }
                        else -> targetNodeForUpdate.commentCounts
                    }
                    val updated = targetNodeForUpdate.copy(commentCounts = updatedCounts)
                    if (holder.nodeDetail?.node?.id == updated.node.id) {
                        holder.updateVisibleChapter(updated)
                    }
                    holder.scrollNovelChapters = holder.scrollNovelChapters.map {
                        if (it.node.id == updated.node.id) updated else it
                    }
                    holder.scrollComicEpisodes = holder.scrollComicEpisodes.map {
                        if (it.node.id == updated.node.id) updated else it
                    }
                    container.workRepository.updateCachedNode(workId, updated.node.id, updated)
                }
            },
        )
    }

    // 7. Report Sheet
    reportTarget?.let { (type, targetId) ->
        InkReportSheet(
            title = "提交内容举报",
            reasons = bootstrap?.reportReasons.orEmpty(),
            onSubmit = { reasonCode, detail ->
                scope.launch {
                    when (
                        val res = container.workRepository.submitReport(
                            workId,
                            InkCreateReportRequest(
                                targetType = type,
                                targetId = targetId,
                                reason = detail,
                                reasonCode = reasonCode,
                            ),
                        )
                    ) {
                        is ApiResult.Success -> {
                            reportTarget = null
                            showReaderBanner("举报已提交", ReaderBannerTone.NEUTRAL)
                        }
                        is ApiResult.Failure -> showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                    }
                }
            },
            onDismiss = { reportTarget = null },
        )
    }

    // 8. Image Lightbox
    lightboxPayload?.let { payload ->
        IgngImageLightbox(
            imageUrls = remember(images, payload.urls) { payload.urls.map(images::model) },
            initialIndex = payload.initialIndex.coerceIn(0, (payload.urls.size - 1).coerceAtLeast(0)),
            titles = payload.titles,
            onDismiss = { lightboxPayload = null },
        )
    }
}

@Composable
private fun RestrictedChapterOverlay(
    isBanned: Boolean,
    reason: String?,
    hasNext: Boolean,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = IgngTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        IgngTile(modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = if (isBanned) Icons.Rounded.Block else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (isBanned) colors.danger else colors.warning,
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (isBanned) "本章节当前禁止查看" else "本章节限制查看",
                style = IgngTheme.type.sectionTitle,
                color = colors.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = reason?.takeIf { it.isNotBlank() } ?: if (isBanned) {
                    "因违反社区规范或作者权限设置，当前章节不可阅读。"
                } else {
                    "本章节仍处于受限状态，请确认是否继续阅读。"
                },
                style = IgngTheme.type.body,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(16.dp))
            if (!isBanned) {
                IgngButton(
                    text = "我已知晓，继续阅读",
                    style = IgngButtonStyle.Primary,
                    onClick = onContinue,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IgngButton(
                    text = "返回",
                    style = IgngButtonStyle.Secondary,
                    onClick = onBack,
                    modifier = Modifier.weight(1f),
                )
                if (hasNext) {
                    IgngButton(
                        text = "跳至下一章",
                        style = IgngButtonStyle.Secondary,
                        onClick = onNext,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
