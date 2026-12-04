package net.igng.ink.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkDiscussionSheet
import net.igng.ink.common.InkReportSheet
import net.igng.ink.common.InkTocSheet
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkCharacterDto
import net.igng.ink.core.model.InkComicPageDto
import net.igng.ink.core.model.InkCreateReportRequest
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkReaderThemeMode
import net.igng.ink.core.model.InkWorkDetailDto

/**
 * Hardware volume-key bridge provided by MainActivity so Reader can consume VolUp (-1) / VolDown (+1)
 * when `volumeKeyTurn` is enabled without leaking Activity references into feature modules.
 */
class InkVolumeKeyBridge {
    private val _events = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val events: SharedFlow<Int> = _events

    @Volatile
    var interceptActive: Boolean = false

    fun dispatch(direction: Int): Boolean {
        if (!interceptActive) return false
        _events.tryEmit(direction)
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

/**
 * Unified Full-Screen Immersive Reader for both Novels (MANUSCRIPT) and Comics (GALLERY).
 */
@Composable
fun InkReaderScreen(
    container: InkAppContainer,
    workId: Int,
    initialNodeId: String?,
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
    val authed = activeAccount != null && !sessionAuthStatus.requiresReauth

    val systemDark = isSystemInDarkTheme()
    val readerTheme = remember(prefs, systemDark) { prefs.resolveReaderTheme(systemDark) }
    val safeInsets = rememberStableReaderInsets()
    val frozenImageRegistry = remember(workId) { ReaderFrozenImageRegistry() }

    var work by remember(workId) {
        mutableStateOf<InkWorkDetailDto?>(
            container.swrCache.peek<InkWorkDetailDto>(InkCacheKeys.workDetail(workId))?.data,
        )
    }
    var workError by remember(workId) { mutableStateOf<String?>(null) }
    var activeNodeId by remember(workId, initialNodeId) { mutableStateOf(initialNodeId) }
    var startFromEnd by remember { mutableStateOf(false) }
    var startFromEndNodeId by remember(workId) { mutableStateOf<String?>(null) }
    var undoJumpNodeId by remember(workId) { mutableStateOf<String?>(null) }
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

    var nodeDetail by remember(workId) {
        val seed = initialNodeId?.takeIf { it.isNotBlank() }?.let { nid ->
            container.workRepository.peekNode(workId, nid)
        }
        mutableStateOf<InkNodeDetailDto?>(seed)
    }
    var prevNodeDetail by remember(workId) { mutableStateOf<InkNodeDetailDto?>(null) }
    var nextNodeDetail by remember(workId) { mutableStateOf<InkNodeDetailDto?>(null) }
    var nodeLoading by remember(workId) { mutableStateOf(nodeDetail == null) }
    var nodeError by remember(workId) { mutableStateOf<String?>(null) }
    var forceReloadNonce by remember { mutableIntStateOf(0) }

    var favoriteOverride by remember(workId) { mutableStateOf<Boolean?>(null) }
    var chromeVisible by remember { mutableStateOf(false) }

    // Drawers & Sheets
    var showTocSheet by remember { mutableStateOf(false) }
    var showSupplementalSheet by remember { mutableStateOf(false) }
    var supplementalFocus by remember { mutableStateOf<MatchedSupplementalTarget?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var discussionTarget by remember { mutableStateOf<DiscussionTarget?>(null) }
    var longPressedComicPage by remember { mutableStateOf<Pair<InkComicPageDto, String>?>(null) }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // targetType to targetId
    var lightboxPayload by remember { mutableStateOf<LightboxPayload?>(null) }

    val tracker = remember(workId) { ReadingHeartbeatTracker(container, workId, scope) }
    val liveQualification by tracker.qualification.collectAsState()
    val sessionReplaced by tracker.sessionReplaced.collectAsState()
    val pageTurnFlow = remember { MutableSharedFlow<Int>(extraBufferCapacity = 4) }

    val readableNodes = remember(work?.nodes, work?.readingSequence) {
        val w = work ?: return@remember emptyList()
        val map = w.nodes.associateBy { it.id }
        if (w.readingSequence.isNotEmpty()) {
            w.readingSequence.mapNotNull { map[it] }.filter { it.kind != "VOLUME" }
        } else {
            w.nodes.filter { it.kind != "VOLUME" }.sortedBy { it.order }
        }
    }
    val currentIndex = remember(readableNodes, activeNodeId) {
        readableNodes.indexOfFirst { it.id == activeNodeId }.coerceAtLeast(0)
    }
    val isFavorited = favoriteOverride ?: work?.favorite ?: false
    val isGallery = work?.isGallery == true

    fun currentLocalMeta(): ReadingHeartbeatTracker.LocalProgressMeta? {
        val w = work ?: return null
        val title = nodeDetail?.node?.let { InkFormatters.displayNodeTitle(it) }
            ?: readableNodes.getOrNull(currentIndex)?.let { InkFormatters.displayNodeTitle(it) }
        return ReadingHeartbeatTracker.LocalProgressMeta(
            workTitle = w.title,
            workType = w.type,
            coverUrl = w.coverUrl,
            authorName = w.author.displayName,
            nodeTitle = title,
            nodeIndex = currentIndex + 1,
            nodeTotal = readableNodes.size.takeIf { it > 0 },
        )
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
            pageTurnFlow.tryEmit(dir)
        }
    }

    // System bars policy (Scheme 1A): keep status bar visible by default unless user explicitly
    // enables full-screen hide-status-bar mode; body canvas uses layout-invariant ReaderSafeInsets
    // so text position never shifts regardless of bar or chrome visibility.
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

    // 1. Load work metadata via SWR (0ms instant reuse from Shelf/Detail + conditional ETag check)
    LaunchedEffect(workId, authed) {
        workError = null
        when (val res = container.workRepository.getWorkDetailCached(workId)) {
            is ApiResult.Success -> {
                work = res.data
                if (activeNodeId.isNullOrBlank()) {
                    val map = res.data.nodes.associateBy { it.id }
                    val firstId = res.data.position?.nodeId
                        ?: res.data.readingSequence.firstOrNull { map[it]?.kind != "VOLUME" }
                        ?: res.data.nodes.firstOrNull { it.kind != "VOLUME" }?.id
                    activeNodeId = firstId
                }
            }
            is ApiResult.Failure -> if (work == null) workError = res.error.message
        }
        if (authed) {
            tracker.openSession(authenticated = true)
            container.libraryRepository.markSeen(workId)
        }
    }

    fun refreshAdjacentNodePreviews(currentPayload: InkNodeDetailDto) {
        val idx = readableNodes.indexOfFirst { it.id == currentPayload.node.id }
        val prevId = currentPayload.previous ?: readableNodes.getOrNull(idx - 1)?.id
        val nextId = currentPayload.next ?: readableNodes.getOrNull(idx + 1)?.id
        val prevCached = prevId?.let { container.workRepository.peekNode(workId, it) }
        val nextCached = nextId?.let { container.workRepository.peekNode(workId, it) }
        if (!isGallery) {
            prevCached?.let { frozenImageRegistry.freezeChapter(it) }
            nextCached?.let { frozenImageRegistry.freezeChapter(it) }
        }
        prevNodeDetail = prevCached
        nextNodeDetail = nextCached
    }

    // 2. Load active chapter (zero-flash instant swap on cache hit + missing-dimension probe & layout freeze) + deduplicated prefetch
    LaunchedEffect(workId, activeNodeId, forceReloadNonce) {
        val nid = activeNodeId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val isForced = forceReloadNonce > 0
        val peeked = if (!isForced) container.workRepository.peekNode(workId, nid) else null
        val peekedHasUnprobedImages = peeked != null && !isGallery && peeked.node.blocks.any { block ->
            if (block.type != "image") {
                false
            } else {
                val mid = block.mediaId?.trim().orEmpty()
                mid.isNotEmpty() && frozenImageRegistry.resolveDimensions(peeked, mid) == null
            }
        }
        if (peeked != null && peeked.redirectNodeId.isNullOrBlank() && !peekedHasUnprobedImages) {
            if (!isGallery) {
                frozenImageRegistry.freezeChapter(peeked)
            }
            nodeDetail = peeked
            refreshAdjacentNodePreviews(peeked)
            nodeLoading = false
            nodeError = null
        } else if (nodeDetail?.node?.id != nid) {
            nodeLoading = true
            nodeError = null
        } else {
            nodeError = null
        }
        val isInitialEntry = nodeDetail == null
        when (val res = container.workRepository.getNode(workId, nid, forceRefresh = isForced)) {
            is ApiResult.Success -> {
                val payload = res.data
                if (!payload.redirectNodeId.isNullOrBlank() && payload.redirectNodeId != nid) {
                    activeNodeId = payload.redirectNodeId
                    return@LaunchedEffect
                }
                if (!isGallery) {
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
                nodeDetail = payload
                refreshAdjacentNodePreviews(payload)
                tracker.updatePosition(nodeId = payload.node.id)
                tracker.enqueueTelemetry(
                    type = "CHAPTER_OPEN",
                    targetId = payload.node.id,
                    label = InkFormatters.displayNodeTitle(payload.node),
                )
                // Deduplicated background prefetch for adjacent chapters (+1, +2, -1)
                val idx = readableNodes.indexOfFirst { it.id == payload.node.id }
                val nextEpisodeId = payload.next ?: readableNodes.getOrNull(idx + 1)?.id
                val prefetchIds = buildList {
                    payload.next?.let { add(it) }
                    payload.previous?.let { add(it) }
                    if (idx >= 0) {
                        readableNodes.getOrNull(idx + 1)?.id?.let { add(it) }
                        readableNodes.getOrNull(idx + 2)?.id?.let { add(it) }
                        readableNodes.getOrNull(idx - 1)?.id?.let { add(it) }
                    }
                }.distinct().filterNot { it == payload.node.id }
                if (prefetchIds.isNotEmpty()) {
                    scope.launch {
                        container.workRepository.prefetchNodes(workId, prefetchIds)
                        if (nodeDetail?.node?.id == payload.node.id) {
                            refreshAdjacentNodePreviews(payload)
                        }
                        if ((isGallery || payload.pages.isNotEmpty()) && !nextEpisodeId.isNullOrBlank()) {
                            container.prefetchComicEpisodeImages(workId, nextEpisodeId)
                        }
                    }
                }
            }
            is ApiResult.Failure -> {
                if (nodeDetail == null || nodeDetail?.node?.id != nid) {
                    nodeError = res.error.message
                } else {
                    showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                }
            }
        }
        nodeLoading = false
    }

    // 3. Periodic active-reading ticker (1s tick, 15s server heartbeat)
    LaunchedEffect(workId, authed, isGallery, prefs.novelFlipMode, prefs.comicReadMode) {
        var counter = 0
        while (true) {
            delay(1000L)
            if (!chromeVisible && !showTocSheet && !showSupplementalSheet && !showSettingsSheet && discussionTarget == null) {
                tracker.tickActive(1.0)
            }
            counter++
            if (counter >= 15) {
                counter = 0
                val modeStr = if (isGallery) prefs.comicReadMode.id else prefs.novelFlipMode.id
                tracker.flush(
                    authenticated = authed,
                    active = true,
                    readingMode = modeStr,
                    localMeta = currentLocalMeta(),
                )
            }
        }
    }

    // 4. Flush reading heartbeat on app background & screen exit
    DisposableEffect(lifecycleOwner, authed) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val modeStr = if (isGallery) prefs.comicReadMode.id else prefs.novelFlipMode.id
                tracker.flushAsync(
                    authenticated = authed,
                    active = false,
                    readingMode = modeStr,
                    localMeta = currentLocalMeta(),
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val modeStr = if (isGallery) prefs.comicReadMode.id else prefs.novelFlipMode.id
            tracker.flushAsync(
                authenticated = authed,
                active = false,
                readingMode = modeStr,
                localMeta = currentLocalMeta(),
            )
        }
    }

    LaunchedEffect(sessionReplaced) {
        if (sessionReplaced) {
            showReaderBanner("已在其他设备继续阅读，本设备将重新同步进度", ReaderBannerTone.NEUTRAL)
            tracker.openSession(authenticated = authed)
        }
    }

    fun navigateToNode(targetNodeId: String, recordUndo: Boolean = false, fromEnd: Boolean = false) {
        if (targetNodeId.isBlank() || targetNodeId == activeNodeId) return
        val review = work?.reviews?.get(targetNodeId)
        if (review?.level == "BANNED") {
            showReaderBanner("该章节当前禁止查看", ReaderBannerTone.ERROR)
            return
        }
        if (recordUndo && !activeNodeId.isNullOrBlank()) {
            undoJumpNodeId = activeNodeId
        }
        val modeStr = if (isGallery) prefs.comicReadMode.id else prefs.novelFlipMode.id
        tracker.flushAsync(
            authenticated = authed,
            active = true,
            readingMode = modeStr,
            localMeta = currentLocalMeta(),
        )
        val cached = container.workRepository.peekNode(workId, targetNodeId)
        startFromEnd = fromEnd
        startFromEndNodeId = if (fromEnd) targetNodeId else null
        activeNodeId = targetNodeId
        if (cached != null && cached.redirectNodeId.isNullOrBlank()) {
            if (!isGallery) {
                frozenImageRegistry.freezeChapter(cached)
            }
            nodeDetail = cached
            refreshAdjacentNodePreviews(cached)
            nodeError = null
            nodeLoading = false
        }
    }

    val confirmedLimited by container.settingsRepository
        .isLimitedConfirmedFlow(workId, activeNodeId.orEmpty())
        .collectAsState(initial = false)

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
                    message = workError!!,
                    onRetry = { forceReloadNonce++ },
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
                    message = nodeError!!,
                    onRetry = { forceReloadNonce++ },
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
                        nodeDetail = currentDetail,
                        episodeIndex = currentIndex,
                        totalEpisodes = readableNodes.size,
                        chromeVisible = chromeVisible,
                        safeInsets = safeInsets,
                        prefs = prefs,
                        pageTurnEvents = pageTurnFlow,
                        onToggleChrome = { chromeVisible = !chromeVisible },
                        onCloseChrome = { chromeVisible = false },
                        onPrevEpisode = {
                            val prevId = currentDetail.previous ?: readableNodes.getOrNull(currentIndex - 1)?.id
                            if (prevId != null) navigateToNode(prevId) else showReaderBanner("已是第一话", ReaderBannerTone.BOUNDARY)
                        },
                        onNextEpisode = {
                            val nextId = currentDetail.next ?: readableNodes.getOrNull(currentIndex + 1)?.id
                            if (nextId != null) navigateToNode(nextId) else showReaderBanner("已读到最新一话", ReaderBannerTone.BOUNDARY)
                        },
                        onOpenEpisodeComments = {
                            discussionTarget = DiscussionTarget(
                                targetType = "CHAPTER",
                                title = "本话讨论",
                                subtitle = chapterTitle,
                                nodeId = currentDetail.node.id,
                            )
                        },
                        onOpenImageComments = { page ->
                            discussionTarget = DiscussionTarget(
                                targetType = "IMAGE",
                                title = "图片评论",
                                subtitle = page.name.ifBlank { chapterTitle },
                                nodeId = page.id,
                            )
                        },
                        onLongPressPage = { page, url ->
                            haptic(IgngHapticKind.Confirm)
                            longPressedComicPage = page to url
                        },
                        onVisibleProgress = { pageId, offset, unitIds ->
                            tracker.updatePosition(currentDetail.node.id, pageId, offset)
                            unitIds.forEach { tracker.recordVisibleUnit(it) }
                        },
                    )
                } else {
                    val hasPrevChapter = currentDetail.previous != null || readableNodes.getOrNull(currentIndex - 1) != null
                    val hasNextChapter = currentDetail.next != null || readableNodes.getOrNull(currentIndex + 1) != null
                    NovelStage(
                        workId = workId,
                        work = work,
                        nodeDetail = currentDetail,
                        prevNodeDetail = prevNodeDetail,
                        nextNodeDetail = nextNodeDetail,
                        chapterIndex = currentIndex,
                        totalChapters = readableNodes.size,
                        hasPrevChapter = hasPrevChapter,
                        hasNextChapter = hasNextChapter,
                        initialStartFromEnd = startFromEnd && startFromEndNodeId == currentDetail.node.id,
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
                        onOpenChapterComments = {
                            discussionTarget = DiscussionTarget(
                                targetType = "CHAPTER",
                                title = "本章讨论",
                                subtitle = chapterTitle,
                                nodeId = currentDetail.node.id,
                            )
                        },
                        onOpenBlockComments = { block, selectedQuote, isCrossParagraph ->
                            val quote = selectedQuote?.takeIf { it.isNotBlank() } ?: block.plainText().take(90)
                            discussionTarget = DiscussionTarget(
                                targetType = "BLOCK",
                                title = "本章说",
                                subtitle = if (isCrossParagraph) "$chapterTitle · 锚定起选段落" else chapterTitle,
                                quoteExcerpt = quote,
                                nodeId = currentDetail.node.id,
                                blockId = block.id,
                            )
                        },
                        onOpenSupplementalMatch = { match ->
                            chromeVisible = false
                            supplementalFocus = match
                            showSupplementalSheet = true
                        },
                        onReportBlock = { block ->
                            val targetId = "${currentDetail.node.id}:${block.id}"
                            if (!authed) onRequireLogin() else reportTarget = "BLOCK" to targetId
                        },
                        onOpenImageLightbox = { url, caption ->
                            lightboxPayload = LightboxPayload(
                                urls = listOf(url),
                                initialIndex = 0,
                                titles = listOf(caption ?: chapterTitle),
                            )
                        },
                        onVisibleProgress = { blockId, offset, unitIds ->
                            tracker.updatePosition(currentDetail.node.id, blockId, offset)
                            unitIds.forEach { tracker.recordVisibleUnit(it) }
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
            isFavorited = isFavorited,
            isNight = readerTheme.isDark || isGallery,
            onBack = onBack,
            onToggleFavorite = {
                if (!authed) {
                    onRequireLogin()
                    return@ReaderTopChrome
                }
                val target = !isFavorited
                scope.launch {
                    favoriteOverride = target
                    when (val res = container.libraryRepository.setFavorite(workId, target)) {
                        is ApiResult.Success -> {
                            favoriteOverride = res.data.favorite
                            showReaderBanner(if (res.data.favorite) "已加入书架" else "已移出书架", ReaderBannerTone.NEUTRAL)
                        }
                        is ApiResult.Failure -> {
                            favoriteOverride = null
                            showReaderBanner(res.error.message, ReaderBannerTone.ERROR)
                        }
                    }
                }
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
                forceReloadNonce++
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
            canUndoJump = undoJumpNodeId != null,
            onUndoJump = {
                val target = undoJumpNodeId ?: return@ReaderBottomChrome
                undoJumpNodeId = null
                navigateToNode(target, recordUndo = false)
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
    }

    // 1. TOC Drawer
    if (showTocSheet && work != null) {
        InkTocSheet(
            work = work!!,
            currentNodeId = activeNodeId,
            onSelectChapter = { node ->
                showTocSheet = false
                navigateToNode(node.id, recordUndo = true)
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

    // 4. Comic Image Long-Press Quick Menu (Lightbox / Image Comments / Report)
    longPressedComicPage?.let { (page, url) ->
        IgngDetailSheet(
            onDismiss = { longPressedComicPage = null },
            title = page.name.ifBlank { "漫画画页" },
            subtitle = chapterTitle,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IgngButton(
                    text = "查看高清原图",
                    icon = Icons.Outlined.ZoomIn,
                    style = IgngButtonStyle.Primary,
                    onClick = {
                        longPressedComicPage = null
                        val allUrls = nodeDetail?.pages.orEmpty().mapNotNull { p ->
                            p.url?.let { container.endpoints.resolveMediaUrl(it) }
                                ?: container.endpoints.workMediaUrl(workId, p.mediaId)
                        }
                        val idx = allUrls.indexOf(url).coerceAtLeast(0)
                        lightboxPayload = LightboxPayload(
                            urls = allUrls.ifEmpty { listOf(url) },
                            initialIndex = idx,
                            titles = nodeDetail?.pages.orEmpty().map { it.name.ifBlank { chapterTitle } },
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
                            subtitle = page.name.ifBlank { chapterTitle },
                            nodeId = page.id,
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
                        if (!authed) onRequireLogin() else reportTarget = "IMAGE" to page.id
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // 6. Unified Discussion Sheet (CHAPTER / BLOCK / IMAGE / CHARACTER / VOLUME)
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
                val cur = nodeDetail
                if (cur != null && (target.nodeId == null || target.nodeId == cur.node.id || target.targetType == "IMAGE")) {
                    val updatedCounts = when (target.targetType) {
                        "BLOCK" -> {
                            val bid = target.blockId
                            if (!bid.isNullOrBlank()) {
                                val nextMap = cur.commentCounts.blocks.toMutableMap()
                                nextMap[bid] = (nextMap[bid] ?: 0) + 1
                                cur.commentCounts.copy(blocks = nextMap)
                            } else {
                                cur.commentCounts
                            }
                        }
                        "CHAPTER" -> cur.commentCounts.copy(chapter = cur.commentCounts.chapter + 1)
                        "IMAGE" -> {
                            val pid = target.nodeId
                            if (!pid.isNullOrBlank()) {
                                val nextMap = cur.commentCounts.images.toMutableMap()
                                nextMap[pid] = (nextMap[pid] ?: 0) + 1
                                cur.commentCounts.copy(images = nextMap)
                            } else {
                                cur.commentCounts
                            }
                        }
                        else -> cur.commentCounts
                    }
                    val updated = cur.copy(commentCounts = updatedCounts)
                    nodeDetail = updated
                    container.workRepository.updateCachedNode(workId, cur.node.id, updated)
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
