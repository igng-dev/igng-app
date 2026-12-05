package net.igng.ink.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Dimension
import coil3.size.Size as CoilSize
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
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
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkDiscussionSheet
import net.igng.ink.common.InkReportSheet
import net.igng.ink.common.InkTocSheet
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkBookmarksResponseDto
import net.igng.ink.core.model.InkCharacterDto
import net.igng.ink.core.model.InkComicPageDto
import net.igng.ink.core.model.InkComicReadMode
import net.igng.ink.core.model.InkCreateBookmarkRequest
import net.igng.ink.core.model.InkCreateReportRequest
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkReaderThemeMode
import net.igng.ink.core.model.InkReadingPositionDto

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

private data class LongPressedComicTarget(
    val page: InkComicPageDto,
    val url: String,
    val episode: InkNodeDetailDto,
)

/** Delay before retrying a failed seamless-scroll chapter append (avoids request storms at the bottom). */
private const val SCROLL_APPEND_RETRY_COOLDOWN_MS = 5_000L

/**
 * Unified Full-Screen Immersive Reader for both Novels (MANUSCRIPT) and Comics (GALLERY).
 *
 * State is retained in [InkReaderSessionHolder] (ViewModel scoped to `NavBackStackEntry`) plus
 * `rememberSaveable` backups so opening child screens (Essays, WorkDetail, Backstage), rotating,
 * or switching apps never resets progress back to Chapter 1.
 */
@Composable
fun InkReaderScreen(
    container: InkAppContainer,
    workId: Int,
    initialNodeId: String?,
    explicitNode: Boolean = false,
    initialTargetBlockId: String? = null,
    initialTargetCharOffset: Int = 0,
    initialTargetPageId: String? = null,
    initialTargetPageIndex: Int? = null,
    onBack: () -> Unit,
    onOpenWorkDetail: (Int) -> Unit,
    onOpenEssays: (Int) -> Unit,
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

    // ViewModel-backed session holder: survives Essays / WorkDetail push-pop & configuration changes
    val holder = rememberScreenHolder(key = "ink_reader_$workId") { _ ->
        InkReaderSessionHolder(container = container, workId = workId)
    }
    // Process-death fallback via SavedState
    var savedNodeId by rememberSaveable(workId) { mutableStateOf<String?>(null) }
    var savedBlockId by rememberSaveable(workId) { mutableStateOf<String?>(null) }
    var savedOffset by rememberSaveable(workId) { mutableDoubleStateOf(0.0) }
    var savedComicPageId by rememberSaveable(workId) { mutableStateOf<String?>(null) }

    // One-time initialization of the retained holder on first creation (or after process death)
    remember(holder) {
        if (!holder.initialized) {
            holder.initialized = true
            val cachedWork = holder.work
            val hasInitialBookmarkTarget = !initialNodeId.isNullOrBlank() && (
                !initialTargetBlockId.isNullOrBlank() ||
                    !initialTargetPageId.isNullOrBlank() ||
                    initialTargetPageIndex != null
                )
            if (!savedNodeId.isNullOrBlank()) {
                val restoredEp = cachedWork?.resolveEpisodeNodeId(savedNodeId) ?: savedNodeId!!
                holder.activeNodeId = restoredEp
                holder.requestRestore(
                    episodeNodeId = restoredEp,
                    blockId = savedBlockId,
                    offset = savedOffset,
                    comicPageId = savedComicPageId,
                )
            } else if (hasInitialBookmarkTarget) {
                val targetEp = cachedWork?.resolveEpisodeNodeId(initialNodeId) ?: initialNodeId!!
                holder.activeNodeId = targetEp
                holder.pendingRestore = null
                holder.hasUserNavigatedManually = true
                holder.requestJumpAnchor(
                    ReaderJumpAnchor(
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
                holder.activeNodeId = resolved.episodeNodeId
                holder.pendingRestore = resolved.restore
            }
            holder.activeNodeId?.takeIf { it.isNotBlank() }?.let { nid ->
                val seed = container.workRepository.peekNode(workId, nid)
                if (seed != null && seed.redirectNodeId.isNullOrBlank()) {
                    holder.nodeDetail = seed
                    holder.nodeLoading = false
                }
            }
            if (!authed) {
                holder.initialCloudSyncReady = true
            }
        }
        true
    }

    val tracker = holder.tracker
    val frozenImageRegistry = holder.frozenImageRegistry
    val work = holder.work
    val workError = holder.workError
    val activeNodeId = holder.activeNodeId
    val nodeDetail = holder.nodeDetail
    val prevNodeDetail = holder.prevNodeDetail
    val nextNodeDetail = holder.nextNodeDetail
    val nodeLoading = holder.nodeLoading
    val nodeError = holder.nodeError

    var chromeVisible by remember { mutableStateOf(false) }
    var loadingNextScrollChapter by remember { mutableStateOf(false) }
    // Cooldown for seamless-scroll auto-append retries. Without it every bottom-of-scroll snapshot
    // re-fired the request and a failure was silently swallowed, leaving the stream looking stuck.
    var scrollAppendRetryAtMs by remember(workId) { mutableStateOf(0L) }
    var bookmarkBusy by remember(workId) { mutableStateOf(false) }
    var currentBookmarkSnapshot by remember(workId) { mutableStateOf<CurrentBookmarkSnapshot?>(null) }
    var matchedBookmarksAtPos by remember(workId) { mutableStateOf<List<InkBookmarkDto>>(emptyList()) }

    val (cloudBookmarksState, _) = rememberConditionalSwrResource<InkBookmarksResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.bookmarks(workId),
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Bookmarks,
        tags = setOf(InkCacheTags.BOOKMARKS, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.bookmarks(workId),
        enabled = authed,
        slotKey = "ink_reader_bookmarks_$workId",
    ) { etag ->
        container.libraryRepository.listBookmarksConditional(workId, ifNoneMatch = etag).toConditionalFetchResult()
    }
    val guestBookmarks by container.settingsRepository
        .localBookmarksFlow(scopeKey = "guest", workId = workId)
        .collectAsState(initial = emptyList())
    val bookmarks = if (authed) cloudBookmarksState.data?.bookmarks.orEmpty() else guestBookmarks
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
    var showSupplementalSheet by remember { mutableStateOf(false) }
    var supplementalFocus by remember { mutableStateOf<MatchedSupplementalTarget?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var discussionTarget by remember { mutableStateOf<DiscussionTarget?>(null) }
    var longPressedComicPage by remember { mutableStateOf<LongPressedComicTarget?>(null) }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var lightboxPayload by remember { mutableStateOf<LightboxPayload?>(null) }

    val liveQualification by tracker.qualification.collectAsState()
    val remoteSyncEvent by tracker.remotePositionSync.collectAsState()
    // Page-turn intents (hardware volume keys) travel through a small channel so presses landing
    // while the reading stage is being re-created are not silently dropped.
    val pageTurnChannel = remember { Channel<Int>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val pageTurnFlow = remember(pageTurnChannel) { pageTurnChannel.receiveAsFlow() }

    val readableNodes = remember(work?.nodes, work?.readingSequence, work?.type) {
        work?.readableDirectoryNodes().orEmpty()
    }
    // Use the *loaded* chapter for index/title/preview state: while a chapter transition is still
    // loading (or failed), activeNodeId already points at the target and would otherwise desync the
    // visible title, footer index and prev/next chapter labels from the content on screen.
    val loadedNodeId = nodeDetail?.node?.id ?: activeNodeId
    val currentIndex = remember(readableNodes, loadedNodeId) {
        readableNodes.indexOfFirst { it.id == loadedNodeId }.coerceAtLeast(0)
    }
    val chapterTransitioning = ReaderChapterNavigation.isTransitioning(activeNodeId, loadedNodeId)
    val isGallery = work?.isGallery == true
    val hasPrevChapter = remember(nodeDetail, readableNodes, currentIndex) {
        nodeDetail?.previous != null || (readableNodes.isNotEmpty() && currentIndex > 0)
    }
    val hasNextChapter = remember(nodeDetail, readableNodes, currentIndex) {
        nodeDetail?.next != null || (readableNodes.isNotEmpty() && currentIndex < readableNodes.lastIndex)
    }

    val latestAuthed by rememberUpdatedState(authed)
    val latestScopedUserId by rememberUpdatedState(scopedUserId)
    val latestPrefs by rememberUpdatedState(prefs)

    fun currentModeString(): String =
        if (holder.work?.isGallery == true) latestPrefs.comicReadMode.id else latestPrefs.novelFlipMode.id

    fun refreshAdjacentNodePreviews(currentPayload: InkNodeDetailDto) {
        val currentReadable = holder.currentReadableNodes()
        val idx = currentReadable.indexOfFirst { it.id == currentPayload.node.id }
        val prevId = currentPayload.previous ?: currentReadable.getOrNull(idx - 1)?.id
        val nextId = currentPayload.next ?: currentReadable.getOrNull(idx + 1)?.id
        val gallery = holder.work?.isGallery == true

        val prevMem = prevId?.let { container.workRepository.peekNode(workId, it) }
        val nextMem = nextId?.let { container.workRepository.peekNode(workId, it) }
        if (!gallery) {
            prevMem?.let { frozenImageRegistry.freezeChapter(it) }
            nextMem?.let { frozenImageRegistry.freezeChapter(it) }
        }
        holder.prevNodeDetail = prevMem
        holder.nextNodeDetail = nextMem

        // Hydrate cache-missed adjacent chapters from disk asynchronously so offline & cold-start turns animate smoothly
        if ((prevId != null && prevMem == null) || (nextId != null && nextMem == null)) {
            scope.launch {
                val hydratedPrev = if (prevId != null && prevMem == null) {
                    container.workRepository.hydrateNode(workId, prevId)
                } else {
                    prevMem
                }
                val hydratedNext = if (nextId != null && nextMem == null) {
                    container.workRepository.hydrateNode(workId, nextId)
                } else {
                    nextMem
                }
                if (holder.nodeDetail?.node?.id == currentPayload.node.id) {
                    if (!gallery) {
                        hydratedPrev?.let { frozenImageRegistry.freezeChapter(it) }
                        hydratedNext?.let { frozenImageRegistry.freezeChapter(it) }
                    }
                    if (hydratedPrev != null) holder.prevNodeDetail = hydratedPrev
                    if (hydratedNext != null) holder.nextNodeDetail = hydratedNext
                }
            }
        }
    }

    fun applyCloudPosition(
        serverPos: InkReadingPositionDto,
        notifyToast: Boolean,
    ) {
        val resolved = holder.buildPositionFromServer(serverPos) ?: return
        val (targetEp, restore) = resolved
        val previousEp = holder.activeNodeId
        val chapterChanged = !previousEp.isNullOrBlank() && previousEp != targetEp

        holder.clearAnchor(targetEp)
        holder.startFromEnd = false
        holder.startFromEndNodeId = null
        holder.pendingRestore = restore
        if (chapterChanged) {
            holder.scrollNovelChapters = emptyList()
            holder.scrollComicEpisodes = emptyList()
            holder.activeNodeId = targetEp
            val cached = container.workRepository.peekNode(workId, targetEp)
            if (cached != null && cached.redirectNodeId.isNullOrBlank()) {
                if (holder.work?.isGallery != true && cached.pages.isEmpty() && cached.node.kind != "FOLDER") {
                    frozenImageRegistry.freezeChapter(cached)
                }
                holder.nodeDetail = cached
                refreshAdjacentNodePreviews(cached)
                holder.nodeError = null
                holder.nodeLoading = false
            }
        } else if (holder.activeNodeId.isNullOrBlank()) {
            holder.activeNodeId = targetEp
        }
        savedNodeId = targetEp
        savedBlockId = restore.blockId
        savedOffset = restore.offset
        savedComicPageId = restore.comicPageId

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

    fun triggerPrefetchForNode(payload: InkNodeDetailDto) {
        val currentReadable = holder.currentReadableNodes()
        val idx = currentReadable.indexOfFirst { it.id == payload.node.id }
        val nextEpisodeId = payload.next ?: currentReadable.getOrNull(idx + 1)?.id
        val gallery = holder.work?.isGallery == true
        val prefetchIds = buildList {
            payload.next?.let { add(it) }
            payload.previous?.let { add(it) }
            if (idx >= 0) {
                currentReadable.getOrNull(idx + 1)?.id?.let { add(it) }
                currentReadable.getOrNull(idx + 2)?.id?.let { add(it) }
                currentReadable.getOrNull(idx - 1)?.id?.let { add(it) }
            }
        }.distinct().filterNot { it == payload.node.id }
        if (prefetchIds.isNotEmpty()) {
            scope.launch {
                // A failed batch prefetch used to be silent, so a later cold chapter turn had to
                // hit the network synchronously and could dead-end on failure. Retry once here.
                if (!container.workRepository.prefetchNodes(workId, prefetchIds)) {
                    delay(800L)
                    container.workRepository.prefetchNodes(workId, prefetchIds)
                }
                if (holder.nodeDetail?.node?.id == payload.node.id) {
                    refreshAdjacentNodePreviews(payload)
                }
                if ((gallery || payload.pages.isNotEmpty()) && !nextEpisodeId.isNullOrBlank()) {
                    container.prefetchComicEpisodeImages(workId, nextEpisodeId)
                }
            }
        }
    }

    // Bind hardware volume-key bridge while reader is open
    DisposableEffect(volumeBridge, prefs.volumeKeyTurn, chromeVisible, showTocSheet, showSupplementalSheet, showSettingsSheet, discussionTarget) {
        val shouldIntercept = prefs.volumeKeyTurn &&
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
            pageTurnChannel.trySend(dir)
        }
    }

    // System back while the reader chrome is open should dismiss the chrome, not leave the reader.
    BackHandler(enabled = chromeVisible) { chromeVisible = false }

    // System bars policy (Scheme 1A): layout-invariant safe area
    DisposableEffect(activity, chromeVisible, prefs.hideStatusBarInReader, readerTheme.isDark, isGallery) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            val shouldHideStatusBar = prefs.hideStatusBarInReader && !chromeVisible
            if (shouldHideStatusBar) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            } else {
                controller.show(WindowInsetsCompat.Type.statusBars())
            }
            if (chromeVisible) {
                controller.show(WindowInsetsCompat.Type.navigationBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.navigationBars())
            }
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
    LaunchedEffect(workId, authed, scopedUserId) {
        holder.workError = null
        val localRecord = container.settingsRepository
            .snapshotLocalReadHistory(userId = scopedUserId)
            .firstOrNull { it.workId == workId }

        // If entering in resume mode and we have a local/offline record before work loads, seed it immediately
        if (!explicitNode && !holder.hasUserNavigatedManually && localRecord != null) {
            val shouldSeedLocal = holder.activeNodeId.isNullOrBlank() ||
                !authed ||
                localRecord.pendingSync ||
                (holder.pendingRestore == null &&
                    holder.getAnchor(holder.activeNodeId.orEmpty()) == null &&
                    (localRecord.effectiveEpisodeNodeId == holder.activeNodeId || localRecord.nodeId == holder.activeNodeId))
            if (shouldSeedLocal) {
                val target = ReaderResumeResolver.resolveInitialTarget(
                    explicitNode = false,
                    routeNodeId = holder.activeNodeId ?: initialNodeId,
                    work = holder.work,
                    localNodeId = localRecord.nodeId,
                    localEpisodeNodeId = localRecord.episodeNodeId,
                    localBlockId = localRecord.blockId,
                    localOffset = localRecord.offset,
                    localPendingSync = localRecord.pendingSync,
                    authenticated = authed,
                    token = holder.nextRestoreToken(),
                )
                if (!target.episodeNodeId.isNullOrBlank()) {
                    holder.activeNodeId = target.episodeNodeId
                    if (target.restore != null) {
                        holder.pendingRestore = target.restore
                    }
                }
            }
        }

        when (val res = container.workRepository.getWorkDetailCached(workId)) {
            is ApiResult.Success -> {
                val loadedWork = res.data
                holder.work = loadedWork
                val curActive = holder.activeNodeId
                if (curActive.isNullOrBlank()) {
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
                    )
                    holder.activeNodeId = target.episodeNodeId
                    if (target.restore != null && holder.pendingRestore == null) {
                        holder.pendingRestore = target.restore
                    }
                } else if (loadedWork.isGallery) {
                    // Normalize comic page ID (`pg_...`) into `(episodeId, pendingRestore(comicPageId))`
                    val resolvedEp = loadedWork.resolveEpisodeNodeId(curActive)
                    val resolvedPage = loadedWork.resolveComicPageId(curActive)
                    if (!resolvedEp.isNullOrBlank() && resolvedEp != curActive) {
                        holder.requestRestore(
                            episodeNodeId = resolvedEp,
                            comicPageId = resolvedPage ?: curActive,
                        )
                        holder.activeNodeId = resolvedEp
                    }
                }
            }
            is ApiResult.Failure -> if (holder.work == null) holder.workError = res.error.message
        }

        if (authed) {
            // Upload any dirty offline read for this work BEFORE opening session so server LWW keeps newer offline read
            if (localRecord?.pendingSync == true) {
                container.syncPendingLocalProgress(workIdFilter = workId)
            }
            val needFreshOpen = holder.lastSyncedUserId != scopedUserId || !holder.initialCloudSyncReady
            val outcome = tracker.openSession(authenticated = true, forceReopen = needFreshOpen)
            holder.lastSyncedUserId = scopedUserId

            val serverPos = outcome?.serverPosition
            if (serverPos != null && !serverPos.nodeId.isNullOrBlank() && !explicitNode && !holder.hasUserNavigatedManually && needFreshOpen) {
                val hasInMemoryAnchor = holder.activeNodeId?.let { holder.getAnchor(it) != null } == true
                val resolvedTarget = holder.buildPositionFromServer(serverPos)
                val chapterDiffers = resolvedTarget != null &&
                    !holder.activeNodeId.isNullOrBlank() &&
                    resolvedTarget.first != holder.activeNodeId
                if (chapterDiffers || !hasInMemoryAnchor) {
                    applyCloudPosition(serverPos, notifyToast = chapterDiffers)
                }
            }
            holder.initialCloudSyncReady = true
            container.libraryRepository.markSeen(workId)
        } else {
            holder.initialCloudSyncReady = true
        }
    }

    // 2. Load active chapter (zero-flash cache hit + disk hydration + redirect page preservation + prefetch)
    LaunchedEffect(workId, activeNodeId, holder.forceReloadNonce) {
        val nid = activeNodeId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val isForced = holder.forceReloadNonce > holder.consumedForceReloadNonce
        // Consume the nonce immediately: a forced reload should only bypass the cache once. Leaving
        // it latched used to make every later chapter load force a network fetch forever.
        holder.consumedForceReloadNonce = holder.forceReloadNonce
        val gallery = holder.work?.isGallery == true

        // Skip redundant re-fetch when scrolling seamlessly across already-appended chapters
        val alreadyInScrollStream = !isForced &&
            holder.nodeDetail?.node?.id == nid &&
            if (gallery) {
                holder.scrollComicEpisodes.any { it.node.id == nid }
            } else {
                holder.scrollNovelChapters.any { it.node.id == nid }
            }
        if (alreadyInScrollStream) {
            val activePayload = holder.nodeDetail!!
            refreshAdjacentNodePreviews(activePayload)
            tracker.enqueueTelemetry(
                type = "CHAPTER_OPEN",
                targetId = activePayload.node.id,
                label = InkFormatters.displayNodeTitle(activePayload.node),
            )
            triggerPrefetchForNode(activePayload)
            return@LaunchedEffect
        }

        val peeked = if (!isForced) container.workRepository.hydrateNode(workId, nid) else null
        val peekedIsComic = gallery || (peeked != null && (peeked.pages.isNotEmpty() || peeked.node.kind == "FOLDER"))
        val peekedHasUnprobedImages = peeked != null && !peekedIsComic && peeked.node.blocks.any { block ->
            if (block.type != "image") {
                false
            } else {
                val mid = block.mediaId?.trim().orEmpty()
                mid.isNotEmpty() && frozenImageRegistry.resolveDimensions(peeked, mid) == null
            }
        }
        if (peeked != null && peeked.redirectNodeId.isNullOrBlank() && !peekedHasUnprobedImages) {
            if (!peekedIsComic) {
                frozenImageRegistry.freezeChapter(peeked)
            }
            holder.nodeDetail = peeked
            if (peekedIsComic) {
                if (holder.scrollComicEpisodes.none { it.node.id == peeked.node.id }) {
                    holder.scrollComicEpisodes = listOf(peeked)
                }
            } else {
                if (holder.scrollNovelChapters.none { it.node.id == peeked.node.id }) {
                    holder.scrollNovelChapters = listOf(peeked)
                }
            }
            refreshAdjacentNodePreviews(peeked)
            holder.nodeLoading = false
            holder.nodeError = null
        } else if (holder.nodeDetail?.node?.id != nid) {
            holder.nodeLoading = true
            holder.nodeError = null
        } else {
            holder.nodeError = null
        }

        val isInitialEntry = holder.nodeDetail == null
        when (val res = container.workRepository.getNode(workId, nid, forceRefresh = isForced)) {
            is ApiResult.Success -> {
                val payload = res.data
                val redirectTarget = payload.redirectNodeId?.takeIf { it.isNotBlank() }
                if (redirectTarget != null && redirectTarget != nid) {
                    val targetPageId = payload.pageId?.takeIf { it.isNotBlank() } ?: nid
                    holder.requestRestore(
                        episodeNodeId = redirectTarget,
                        comicPageId = targetPageId,
                    )
                    holder.activeNodeId = redirectTarget
                    return@LaunchedEffect
                }
                val payloadIsComic = holder.work?.isGallery == true ||
                    payload.pages.isNotEmpty() ||
                    payload.node.kind == "FOLDER"
                if (!payloadIsComic) {
                    probeMissingChapterImageDimensions(
                        context = context,
                        container = container,
                        workId = workId,
                        payload = payload,
                        registry = frozenImageRegistry,
                        timeoutMs = if (isInitialEntry) 2_500L else 1_500L,
                    )
                    frozenImageRegistry.freezeChapter(payload)
                }
                holder.nodeDetail = payload
                holder.nodeError = null
                holder.nodeLoading = false
                savedNodeId = payload.node.id
                if (payloadIsComic) {
                    val existingIdx = holder.scrollComicEpisodes.indexOfFirst { it.node.id == payload.node.id }
                    holder.scrollComicEpisodes = if (existingIdx >= 0) {
                        holder.scrollComicEpisodes.toMutableList().apply { set(existingIdx, payload) }
                    } else {
                        listOf(payload)
                    }
                    val firstPageId = payload.pages.firstOrNull()?.id
                    tracker.seedPositionIfChapterChanged(
                        ReadingHeartbeatProtocol.normalizeComicPosition(
                            episodeNodeId = payload.node.id,
                            pageId = firstPageId,
                            episodeKind = payload.node.kind,
                            offset = 0.0,
                        ),
                    )
                } else {
                    val existingIdx = holder.scrollNovelChapters.indexOfFirst { it.node.id == payload.node.id }
                    holder.scrollNovelChapters = if (existingIdx >= 0) {
                        holder.scrollNovelChapters.toMutableList().apply { set(existingIdx, payload) }
                    } else {
                        listOf(payload)
                    }
                    val validBlockIds = payload.units.mapNotNull { it.blockId }.toSet()
                    val firstValidBlockId = payload.node.blocks.firstOrNull { it.id in validBlockIds }?.id
                    tracker.seedPositionIfChapterChanged(
                        ReadingHeartbeatProtocol.normalizeNovelPosition(
                            chapterNodeId = payload.node.id,
                            blockId = firstValidBlockId,
                            validUnitBlockIds = validBlockIds,
                            intraBlockOffset = 0.0,
                        ),
                    )
                }
                refreshAdjacentNodePreviews(payload)
                tracker.enqueueTelemetry(
                    type = "CHAPTER_OPEN",
                    targetId = payload.node.id,
                    label = InkFormatters.displayNodeTitle(payload.node),
                )
                triggerPrefetchForNode(payload)
            }
            is ApiResult.Failure -> {
                val loadedId = holder.nodeDetail?.node?.id
                holder.nodeError = res.error.message
                if (loadedId != null && loadedId == nid) {
                    // A refresh of the chapter already on screen: keep the content and just toast.
                    showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                }
            }
        }
        holder.nodeLoading = false
    }

    // 3. Debounced position persistence (~1.8s after any page turn / chapter switch)
    LaunchedEffect(holder.lastPositionRevision, authed, scopedUserId, holder.initialCloudSyncReady) {
        if (holder.lastPositionRevision <= 0L || !holder.initialCloudSyncReady) return@LaunchedEffect
        delay(1_800L)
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

    // 4. Periodic active-reading ticker (1s tick, 15s server heartbeat) with live holder metadata
    LaunchedEffect(holder) {
        var counter = 0
        while (true) {
            delay(1000L)
            if (!chromeVisible && !showTocSheet && !showSupplementalSheet && !showSettingsSheet && discussionTarget == null) {
                tracker.tickActive(1.0)
            }
            counter++
            if (counter >= 15) {
                counter = 0
                tracker.flush(
                    authenticated = latestAuthed,
                    userId = latestScopedUserId,
                    active = true,
                    readingMode = currentModeString(),
                    localMeta = holder.buildLocalMeta(),
                    allowServerWrite = holder.initialCloudSyncReady,
                )
            }
        }
    }

    // 5. Lifecycle save (ON_PAUSE / ON_STOP / onDispose on appScope) + cross-device sync on ON_RESUME
    DisposableEffect(lifecycleOwner, holder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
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
                    val pausedAt = holder.lastPausedAtMs
                    val awayMs = if (pausedAt > 0L) System.currentTimeMillis() - pausedAt else 0L
                    holder.lastPausedAtMs = 0L
                    if (latestAuthed && awayMs >= 8_000L) {
                        scope.launch {
                            container.syncPendingLocalProgress(workIdFilter = workId)
                            val outcome = tracker.openSession(authenticated = true, forceReopen = true)
                            val remotePos = outcome?.serverPosition ?: return@launch
                            val resolved = holder.buildPositionFromServer(remotePos) ?: return@launch
                            val (remoteEp, remoteRestore) = resolved
                            val curEp = holder.activeNodeId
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
                                applyCloudPosition(remotePos, notifyToast = true)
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

    // 6. Apply real cross-device divergence detected on 409 session_replaced
    LaunchedEffect(remoteSyncEvent?.eventSeq) {
        val event = remoteSyncEvent ?: return@LaunchedEffect
        applyCloudPosition(event.position, notifyToast = true)
        tracker.clearRemoteSyncEvent(event.eventSeq)
    }

    fun captureUndoAnchor(): ReaderJumpAnchor? {
        val nid = holder.activeNodeId?.takeIf { it.isNotBlank() } ?: return null
        val snap = currentBookmarkSnapshot?.takeIf { it.nodeId == nid }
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
        // Unify review gating with the peek/preview path: work.reviews can lag behind a freshly
        // fetched adjacent preview, which previously let a BANNED target slip past this check (or
        // blocked a target the preview already knew was readable).
        val previewReview = when (targetNodeId) {
            holder.prevNodeDetail?.node?.id -> holder.prevNodeDetail?.review?.level
            holder.nextNodeDetail?.node?.id -> holder.nextNodeDetail?.review?.level
            else -> null
        }
        val reviewLevel = holder.work?.reviews?.get(targetNodeId)?.level ?: previewReview
        if (reviewLevel == "BANNED") {
            showReaderBanner("该章节当前禁止查看", ReaderBannerTone.ERROR)
            return
        }
        holder.hasUserNavigatedManually = true
        if (recordUndo) {
            captureUndoAnchor()?.let { holder.undoJumpAnchor = it }
        }
        if (targetAnchor != null) {
            holder.requestJumpAnchor(targetAnchor.copy(nodeId = targetNodeId))
        } else {
            holder.pendingJumpAnchor = null
        }
        if (targetNodeId == holder.activeNodeId) {
            val loadedId = holder.nodeDetail?.node?.id
            if (loadedId == targetNodeId) return
            if (!ReaderChapterNavigation.shouldForceReload(targetNodeId, loadedId, holder.nodeLoading)) return
            // activeNodeId already points at this target but its payload never arrived (a failed
            // request leaves exactly this state). Returning silently here permanently bricked page
            // turns at the chapter boundary, so force a reload instead.
            holder.nodeError = null
            holder.forceReloadNonce += 1
            return
        }
        // Synchronously snapshot & flush previous chapter BEFORE mutating activeNodeId
        tracker.flushAsync(
            authenticated = latestAuthed,
            userId = latestScopedUserId,
            active = true,
            readingMode = currentModeString(),
            localMeta = holder.buildLocalMeta(),
            allowServerWrite = holder.initialCloudSyncReady,
        )
        holder.clearAnchor(targetNodeId)
        holder.pendingRestore = null
        holder.startFromEnd = fromEnd
        holder.startFromEndNodeId = if (fromEnd) targetNodeId else null
        holder.scrollNovelChapters = emptyList()
        holder.scrollComicEpisodes = emptyList()
        holder.activeNodeId = targetNodeId
        savedNodeId = targetNodeId
        savedBlockId = null
        savedOffset = 0.0
        savedComicPageId = null

        val cached = container.workRepository.peekNode(workId, targetNodeId)
        if (cached != null && cached.redirectNodeId.isNullOrBlank()) {
            val gallery = holder.work?.isGallery == true
            if (!gallery) {
                frozenImageRegistry.freezeChapter(cached)
            }
            holder.nodeDetail = cached
            if (gallery) {
                holder.scrollComicEpisodes = listOf(cached)
            } else {
                holder.scrollNovelChapters = listOf(cached)
            }
            refreshAdjacentNodePreviews(cached)
            holder.nodeError = null
            holder.nodeLoading = false
        }
    }

    fun appendNextScrollNode() {
        if (loadingNextScrollChapter) return
        if (scrollAppendRetryAtMs > System.currentTimeMillis()) return
        val gallery = holder.work?.isGallery == true
        val currentList = if (gallery) holder.scrollComicEpisodes else holder.scrollNovelChapters
        val tail = currentList.lastOrNull() ?: holder.nodeDetail ?: return
        val currentReadable = holder.currentReadableNodes()
        val tailIdx = currentReadable.indexOfFirst { it.id == tail.node.id }
        val nextId = tail.next ?: currentReadable.getOrNull(tailIdx + 1)?.id ?: return
        if (currentList.any { it.node.id == nextId }) return

        // Do not auto-append restricted chapters silently; let user confirm or navigate explicitly
        val nextReview = holder.work?.reviews?.get(nextId)?.level
        if (nextReview == "BANNED" || nextReview == "LIMITED") {
            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
            showReaderBanner("后续内容当前受限，请从目录打开", ReaderBannerTone.BOUNDARY)
            return
        }
        val expectedTailId = tail.node.id

        loadingNextScrollChapter = true
        scope.launch {
            try {
                when (val res = container.workRepository.getNode(workId, nextId)) {
                    is ApiResult.Success -> {
                        val payload = res.data
                        if (payload.review.level == "BANNED" || payload.review.level == "LIMITED") {
                            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                            showReaderBanner("后续内容当前受限，请从目录打开", ReaderBannerTone.BOUNDARY)
                            return@launch
                        }
                        if (!payload.redirectNodeId.isNullOrBlank()) {
                            scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                            return@launch
                        }
                        scrollAppendRetryAtMs = 0L
                        if (!gallery) {
                            probeMissingChapterImageDimensions(
                                context = context,
                                container = container,
                                workId = workId,
                                payload = payload,
                                registry = frozenImageRegistry,
                                timeoutMs = 1_500L,
                            )
                            frozenImageRegistry.freezeChapter(payload)
                            if (holder.scrollNovelChapters.lastOrNull()?.node?.id == expectedTailId &&
                                holder.scrollNovelChapters.none { it.node.id == payload.node.id }
                            ) {
                                holder.scrollNovelChapters = holder.scrollNovelChapters + payload
                            }
                        } else {
                            if (holder.scrollComicEpisodes.lastOrNull()?.node?.id == expectedTailId &&
                                holder.scrollComicEpisodes.none { it.node.id == payload.node.id }
                            ) {
                                holder.scrollComicEpisodes = holder.scrollComicEpisodes + payload
                            }
                            payload.next?.let { afterNext ->
                                container.prefetchComicEpisodeImages(workId, afterNext)
                            }
                        }
                        triggerPrefetchForNode(payload)
                    }
                    is ApiResult.Failure -> {
                        scrollAppendRetryAtMs = System.currentTimeMillis() + SCROLL_APPEND_RETRY_COOLDOWN_MS
                        showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                    }
                }
            } finally {
                loadingNextScrollChapter = false
            }
        }
    }

    fun removeBookmarks(targets: List<InkBookmarkDto>, toastMessage: String = "已移除书签") {
        if (targets.isEmpty() || bookmarkBusy) return
        haptic(IgngHapticKind.Confirm)
        scope.launch {
            bookmarkBusy = true
            var firstError: String? = null
            targets.forEach { bm ->
                if (authed && !bm.localOnly) {
                    when (val res = container.libraryRepository.deleteBookmark(workId, bm.id)) {
                        is ApiResult.Success -> Unit
                        is ApiResult.Failure -> if (firstError == null) firstError = res.error.message
                    }
                } else {
                    container.settingsRepository.removeLocalBookmark("guest", workId, bm.id)
                }
            }
            bookmarkBusy = false
            val err = firstError
            if (err != null) {
                showReaderBanner(err, ReaderBannerTone.ERROR)
            } else {
                showReaderBanner(toastMessage, ReaderBannerTone.NEUTRAL)
            }
        }
    }

    val activeLimitedKey = activeNodeId.orEmpty()
    val confirmedLimited by remember(workId, activeLimitedKey) {
        if (activeLimitedKey.isNotBlank()) container.settingsRepository.isLimitedConfirmedFlow(workId, activeLimitedKey)
        else flowOf(false)
    }.collectAsState(initial = false)
    val prevPreviewId = prevNodeDetail?.node?.id.orEmpty()
    val nextPreviewId = nextNodeDetail?.node?.id.orEmpty()
    val confirmedLimitedPrev by remember(workId, prevPreviewId) {
        if (prevPreviewId.isNotBlank()) container.settingsRepository.isLimitedConfirmedFlow(workId, prevPreviewId)
        else flowOf(false)
    }.collectAsState(initial = false)
    val confirmedLimitedNext by remember(workId, nextPreviewId) {
        if (nextPreviewId.isNotBlank()) container.settingsRepository.isLimitedConfirmedFlow(workId, nextPreviewId)
        else flowOf(false)
    }.collectAsState(initial = false)

    val canPeekPrev = remember(prevNodeDetail, work?.reviews, confirmedLimitedPrev) {
        val lvl = prevNodeDetail?.review?.level ?: work?.reviews?.get(prevPreviewId)?.level
        lvl != "BANNED" && (lvl != "LIMITED" || confirmedLimitedPrev)
    }
    val canPeekNext = remember(nextNodeDetail, work?.reviews, confirmedLimitedNext) {
        val lvl = nextNodeDetail?.review?.level ?: work?.reviews?.get(nextPreviewId)?.level
        lvl != "BANNED" && (lvl != "LIMITED" || confirmedLimitedNext)
    }

    val stageBg = if (isGallery) Color(0xFF0E1013) else Color(readerTheme.bgHex)
    val chapterTitle = nodeDetail?.node?.let { InkFormatters.displayNodeTitle(it) }
        ?: readableNodes.getOrNull(currentIndex)?.let { InkFormatters.displayNodeTitle(it) }
        ?: ""

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(stageBg),
    ) {
        val currentDetail = nodeDetail
        val reviewLevel = currentDetail?.review?.level ?: work?.reviews?.get(activeNodeId)?.level

        when {
            workError != null && work == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                IgngErrorTile(
                    message = workError,
                    onRetry = { holder.forceReloadNonce++ },
                )
            }

            nodeLoading && currentDetail == null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                IgngLoadingCenter(loading = true)
            }

            nodeError != null && currentDetail == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                IgngErrorTile(
                    message = nodeError,
                    onRetry = { holder.forceReloadNonce++ },
                )
            }

            reviewLevel == "BANNED" -> RestrictedChapterOverlay(
                isBanned = true,
                reason = currentDetail?.review?.reason ?: work?.reviews?.get(activeNodeId)?.reason,
                hasNext = currentDetail?.next != null,
                onBack = onBack,
                onContinue = {},
                onNext = { currentDetail?.next?.let { navigateToNode(it) } },
            )

            reviewLevel == "LIMITED" && !confirmedLimited -> RestrictedChapterOverlay(
                isBanned = false,
                reason = currentDetail?.review?.reason ?: work?.reviews?.get(activeNodeId)?.reason,
                hasNext = currentDetail?.next != null,
                onBack = onBack,
                onContinue = {
                    val nid = activeNodeId ?: return@RestrictedChapterOverlay
                    scope.launch { container.settingsRepository.confirmLimitedChapter(workId, nid) }
                },
                onNext = { currentDetail?.next?.let { navigateToNode(it) } },
            )

            currentDetail != null -> {
                if (isGallery) {
                    ComicStage(
                        container = container,
                        workId = workId,
                        work = work,
                        nodeDetail = currentDetail,
                        scrollEpisodes = holder.scrollComicEpisodes,
                        loadingNextEpisode = loadingNextScrollChapter,
                        episodeIndex = currentIndex,
                        totalEpisodes = readableNodes.size,
                        initialStartFromEnd = holder.startFromEnd && holder.startFromEndNodeId == currentDetail.node.id,
                        pendingRestore = holder.pendingRestore,
                        savedAnchor = holder.getAnchor(
                            if (prefs.comicReadMode == InkComicReadMode.SCROLL) {
                                holder.scrollComicEpisodes.firstOrNull()?.node?.id ?: currentDetail.node.id
                            } else {
                                currentDetail.node.id
                            },
                        ),
                        chromeVisible = chromeVisible,
                        jumpAnchor = holder.pendingJumpAnchor,
                        chapterBookmarks = bookmarks,
                        safeInsets = safeInsets,
                        prefs = prefs,
                        pageTurnEvents = pageTurnFlow,
                        onToggleChrome = { chromeVisible = !chromeVisible },
                        onCloseChrome = { chromeVisible = false },
                        onPrevEpisode = { fromEnd ->
                            val prevId = currentDetail.previous ?: readableNodes.getOrNull(currentIndex - 1)?.id
                            if (prevId != null) navigateToNode(prevId, fromEnd = fromEnd) else showReaderBanner("已是第一话", ReaderBannerTone.BOUNDARY)
                        },
                        onNextEpisode = {
                            val nextId = currentDetail.next ?: readableNodes.getOrNull(currentIndex + 1)?.id
                            if (nextId != null) navigateToNode(nextId, fromEnd = false) else showReaderBanner("已读到最新一话", ReaderBannerTone.BOUNDARY)
                        },
                        onAppendNextScrollEpisode = { appendNextScrollNode() },
                        onActiveScrollEpisodeChanged = { ep ->
                            holder.hasUserNavigatedManually = true
                            if (holder.activeNodeId != ep.node.id) {
                                tracker.flushAsync(
                                    authenticated = latestAuthed,
                                    userId = latestScopedUserId,
                                    active = true,
                                    readingMode = currentModeString(),
                                    localMeta = holder.buildLocalMeta(),
                                    allowServerWrite = holder.initialCloudSyncReady,
                                )
                                holder.nodeDetail = ep
                                holder.activeNodeId = ep.node.id
                                savedNodeId = ep.node.id
                            }
                        },
                        onConsumeRestore = { epId, token -> holder.consumeRestoreIfMatches(epId, token) },
                        onConsumeJumpAnchor = { nonce -> holder.consumeJumpAnchorIfMatches(nonce) },
                        onSaveMemoryAnchor = { epId, anchor -> holder.rememberAnchor(epId, anchor) },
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
                        onVisibleProgress = { epId, epKind, pageId, offset, unitIds ->
                            val normalized = ReadingHeartbeatProtocol.normalizeComicPosition(
                                episodeNodeId = epId,
                                pageId = pageId,
                                episodeKind = epKind,
                                offset = offset,
                            )
                            tracker.updatePosition(normalized)
                            unitIds.forEach { tracker.recordVisibleUnit(it) }
                            savedNodeId = epId
                            savedBlockId = null
                            savedOffset = normalized.offset
                            savedComicPageId = pageId
                            holder.bumpPositionRevision()
                        },
                        onCurrentBookmarkState = { snapshot, matched ->
                            currentBookmarkSnapshot = snapshot
                            matchedBookmarksAtPos = matched
                        },
                    )
                } else {
                    NovelStage(
                        workId = workId,
                        work = work,
                        nodeDetail = currentDetail,
                        prevNodeDetail = prevNodeDetail,
                        nextNodeDetail = nextNodeDetail,
                        canPeekPrev = canPeekPrev,
                        canPeekNext = canPeekNext,
                        hasPrevChapter = hasPrevChapter,
                        hasNextChapter = hasNextChapter,
                        scrollChapters = holder.scrollNovelChapters,
                        loadingNextScrollChapter = loadingNextScrollChapter,
                        chapterIndex = currentIndex,
                        totalChapters = readableNodes.size,
                        initialStartFromEnd = holder.startFromEnd && holder.startFromEndNodeId == currentDetail.node.id,
                        pendingRestore = holder.pendingRestore,
                        savedAnchor = holder.getAnchor(
                            if (prefs.novelFlipMode == InkNovelFlipMode.SCROLL) {
                                holder.scrollNovelChapters.firstOrNull()?.node?.id ?: currentDetail.node.id
                            } else {
                                currentDetail.node.id
                            },
                        ),
                        jumpAnchor = holder.pendingJumpAnchor,
                        chapterBookmarks = bookmarks,
                        chromeVisible = chromeVisible,
                        safeInsets = safeInsets,
                        frozenImageRegistry = frozenImageRegistry,
                        prefs = prefs,
                        readerTheme = readerTheme,
                        endpoints = container.endpoints,
                        imageLoader = container.imageLoader,
                        pageTurnEvents = pageTurnFlow,
                        onToggleChrome = { chromeVisible = !chromeVisible },
                        onCloseChrome = { chromeVisible = false },
                        onPrevChapter = { fromEnd ->
                            val prevId = currentDetail.previous ?: readableNodes.getOrNull(currentIndex - 1)?.id
                            if (prevId != null) navigateToNode(prevId, fromEnd = fromEnd) else showReaderBanner("已是第一章", ReaderBannerTone.BOUNDARY)
                        },
                        onNextChapter = {
                            val nextId = currentDetail.next ?: readableNodes.getOrNull(currentIndex + 1)?.id
                            if (nextId != null) navigateToNode(nextId, fromEnd = false) else showReaderBanner("已读到最新一章", ReaderBannerTone.BOUNDARY)
                        },
                        onAppendNextScrollChapter = { appendNextScrollNode() },
                        onActiveScrollChapterChanged = { ch ->
                            holder.hasUserNavigatedManually = true
                            if (holder.activeNodeId != ch.node.id) {
                                tracker.flushAsync(
                                    authenticated = latestAuthed,
                                    userId = latestScopedUserId,
                                    active = true,
                                    readingMode = currentModeString(),
                                    localMeta = holder.buildLocalMeta(),
                                    allowServerWrite = holder.initialCloudSyncReady,
                                )
                                holder.nodeDetail = ch
                                holder.activeNodeId = ch.node.id
                                savedNodeId = ch.node.id
                            }
                        },
                        onConsumeRestore = { epId, token -> holder.consumeRestoreIfMatches(epId, token) },
                        onConsumeJumpAnchor = { nonce -> holder.consumeJumpAnchorIfMatches(nonce) },
                        onSaveMemoryAnchor = { epId, anchor -> holder.rememberAnchor(epId, anchor) },
                        onOpenWorkDetail = {
                            chromeVisible = false
                            onOpenWorkDetail(workId)
                        },
                        onOpenChapterComments = { chId, chTitle ->
                            discussionTarget = DiscussionTarget(
                                targetType = "CHAPTER",
                                title = "本章讨论",
                                subtitle = chTitle,
                                nodeId = chId,
                            )
                        },
                        onOpenBlockComments = { chId, chTitle, block, selectedQuote, isCrossParagraph ->
                            val quote = selectedQuote?.takeIf { it.isNotBlank() } ?: block.plainText().take(90)
                            discussionTarget = DiscussionTarget(
                                targetType = "BLOCK",
                                title = "本章说",
                                subtitle = if (isCrossParagraph) "$chTitle · 锚定起选段落" else chTitle,
                                quoteExcerpt = quote,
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
                        onVisibleProgress = { chId, validBlockId, intraOffset, unitIds ->
                            val chDetail = if (currentDetail.node.id == chId) {
                                currentDetail
                            } else {
                                holder.scrollNovelChapters.firstOrNull { it.node.id == chId } ?: currentDetail
                            }
                            val validBlockIds = chDetail.units.mapNotNull { it.blockId }.toSet()
                            val normalized = ReadingHeartbeatProtocol.normalizeNovelPosition(
                                chapterNodeId = chId,
                                blockId = validBlockId,
                                validUnitBlockIds = validBlockIds,
                                intraBlockOffset = intraOffset,
                            )
                            tracker.updatePosition(normalized)
                            unitIds.forEach { tracker.recordVisibleUnit(it) }
                            savedNodeId = chId
                            savedBlockId = normalized.blockId
                            savedOffset = normalized.offset
                            savedComicPageId = null
                            holder.bumpPositionRevision()
                        },
                        onCurrentBookmarkState = { snapshot, matched ->
                            currentBookmarkSnapshot = snapshot
                            matchedBookmarksAtPos = matched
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
                val snap = currentBookmarkSnapshot?.takeIf { it.nodeId == nid }
                    ?: CurrentBookmarkSnapshot(nodeId = nid, excerpt = chapterTitle)
                haptic(IgngHapticKind.Confirm)
                scope.launch {
                    bookmarkBusy = true
                    if (authed) {
                        val req = InkCreateBookmarkRequest(
                            nodeId = nid,
                            blockId = snap.blockId,
                            charOffset = snap.charOffset,
                            pageId = snap.pageId,
                            pageIndex = snap.pageIndex,
                            progressRatio = snap.progressRatio,
                            chapterTitle = chapterTitle,
                            excerpt = snap.excerpt,
                        )
                        when (val res = container.libraryRepository.createBookmark(workId, req)) {
                            is ApiResult.Success -> showReaderBanner("已添加书签", ReaderBannerTone.NEUTRAL)
                            is ApiResult.Failure -> showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                        }
                    } else {
                        container.settingsRepository.saveLocalBookmark(
                            scopeKey = "guest",
                            bookmark = InkBookmarkDto(
                                workId = workId,
                                nodeId = nid,
                                blockId = snap.blockId,
                                charOffset = snap.charOffset,
                                pageId = snap.pageId,
                                pageIndex = snap.pageIndex,
                                progressRatio = snap.progressRatio,
                                chapterTitle = chapterTitle,
                                excerpt = snap.excerpt,
                                localOnly = true,
                            ),
                        )
                        showReaderBanner("已添加书签（本机）", ReaderBannerTone.NEUTRAL)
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
            onRefreshChapter = {
                chromeVisible = false
                holder.forceReloadNonce++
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
            canUndoJump = holder.undoJumpAnchor != null,
            onUndoJump = {
                val target = holder.undoJumpAnchor ?: return@ReaderBottomChrome
                holder.undoJumpAnchor = null
                navigateToNode(target.nodeId, recordUndo = false, targetAnchor = target)
            },
            onPrevChapter = {
                val prevId = nodeDetail?.previous ?: readableNodes.getOrNull(currentIndex - 1)?.id
                if (prevId != null) {
                    navigateToNode(prevId)
                } else {
                    showReaderBanner(if (isGallery) "已是第一话" else "已是第一章", ReaderBannerTone.BOUNDARY)
                }
            },
            onNextChapter = {
                val nextId = nodeDetail?.next ?: readableNodes.getOrNull(currentIndex + 1)?.id
                if (nextId != null) {
                    navigateToNode(nextId)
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
                chromeVisible = false
                showSettingsSheet = true
            },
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

        // Chapter transition feedback: a slow or failed cross-chapter turn must never look frozen.
        ReaderChapterStatusPill(
            loading = chapterTransitioning && nodeError == null,
            errorMessage = nodeError.takeIf { chapterTransitioning },
            safeInsets = safeInsets,
            chromeVisible = chromeVisible,
            isNight = readerTheme.isDark || isGallery,
            onRetry = {
                holder.nodeError = null
                holder.forceReloadNonce += 1
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }

    // 1. TOC & Bookmarks Drawer
    if (showTocSheet && work != null) {
        InkTocSheet(
            work = work,
            currentNodeId = activeNodeId,
            bookmarks = bookmarks,
            showBookmarksTab = true,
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

    // 2. Spoiler-Projected Characters & Lore Drawer
    if (showSupplementalSheet) {
        SupplementalDrawerSheet(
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
                            p.url?.let { container.endpoints.resolveMediaUrl(it) }
                                ?: container.endpoints.workMediaUrl(workId, p.mediaId)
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
                        holder.nodeDetail = updated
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
            imageUrls = payload.urls,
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
                text = if (isBanned) "本章节当前禁止查看" else "本章节未通过公开审核",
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

private suspend fun probeMissingChapterImageDimensions(
    context: Context,
    container: InkAppContainer,
    workId: Int,
    payload: InkNodeDetailDto,
    registry: ReaderFrozenImageRegistry,
    timeoutMs: Long,
) {
    if (registry.isChapterFrozen(payload.node.id)) return
    val missing = payload.node.blocks.asSequence()
        .filter { it.type == "image" }
        .mapNotNull { it.mediaId?.trim()?.takeIf { id -> id.isNotEmpty() } }
        .distinct()
        .filter { mid ->
            val meta = payload.mediaMeta[mid]
            val hasMeta = meta != null && meta.width > 0 && meta.height > 0
            !hasMeta && registry.getProbedDimension(mid) == null
        }
        .take(6)
        .toList()
    if (missing.isEmpty()) return
    withTimeoutOrNull(timeoutMs) {
        coroutineScope {
            missing.map { mid ->
                async {
                    val url = payload.resolveMediaUrl(workId, mid, container.endpoints) ?: return@async
                    val req = ImageRequest.Builder(context)
                        .data(url)
                        .size(CoilSize(Dimension.Pixels(480), Dimension.Undefined))
                        .build()
                    val res = runCatching { container.imageLoader.execute(req) }.getOrNull()
                    if (res is SuccessResult) {
                        val img = res.image
                        if (img.width > 0 && img.height > 0) {
                            registry.recordProbedDimension(mid, img.width, img.height)
                        }
                    }
                }
            }.awaitAll()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
