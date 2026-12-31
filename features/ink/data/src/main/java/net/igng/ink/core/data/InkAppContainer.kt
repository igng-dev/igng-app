package net.igng.ink.core.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size as CoilSize
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import net.igng.core.auth.AuthUiState
import net.igng.core.auth.IgngSessionManager
import net.igng.core.auth.SecureSessionStore
import net.igng.core.data.IgngAccountRepository
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngConditionalFetchResult
import net.igng.core.data.IgngImageLoaderFactory
import net.igng.core.data.IgngLocalJsonCache
import net.igng.core.data.IgngSwrCache
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.model.AppUpdateConfig
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngClientConfig
import net.igng.core.network.IgngHttpClient
import net.igng.core.network.SessionExpiredNotifier
import net.igng.core.updater.AppUpdateManager
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkChapterDeltaRequest
import net.igng.ink.core.model.InkCreateBookmarkRequest
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLocalProgressMergeEntry
import net.igng.ink.core.model.InkReadingSyncBatchItemRequest
import net.igng.ink.core.model.InkReadingSyncBatchRequest
import net.igng.ink.core.model.InkReadingSyncMetricsRequest
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkWorkSummaryDto

data class InkCacheBreakdown(
    val dataBytes: Long,
    val coverBytes: Long,
    val contentImageBytes: Long,
    val updateBytes: Long,
) {
    val totalBytes: Long get() = dataBytes + coverBytes + contentImageBytes + updateBytes
}

class InkAppContainer(
    context: Context,
    val endpoints: InkSiteEndpoints = InkSiteEndpoints(),
    val appVersion: String = "3.14.0",
    val appVersionCode: Int = 31400,
    val appPackageName: String = context.applicationContext.packageName,
    val networkInspector: InkNetworkInspector = AndroidInkNetworkInspector(context.applicationContext),
) {
    val appContext: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val sessionManager = IgngSessionManager(
        context = appContext,
        vaultConfig = InkOAuthManager.VAULT_CONFIG,
        oauthConfig = InkOAuthManager.oauthConfig(endpoints, appVersion),
        appScope = appScope,
        enrichAccount = { base -> enrichSignedInAccount(base) },
    )
    val sessionStore: SecureSessionStore get() = sessionManager.sessionStore
    val sessionExpiredNotifier: SessionExpiredNotifier get() = sessionManager.sessionExpiredNotifier
    val oauthManager = InkOAuthManager(sessionManager)

    val activeAccount: StateFlow<SavedAccount?> get() = sessionManager.activeAccount
    val accounts: StateFlow<List<SavedAccount>> get() = sessionManager.accounts
    val sessionEpoch: StateFlow<Int> get() = sessionManager.sessionEpoch
    val sessionAuthStatus: StateFlow<SessionAuthStatus> get() = sessionManager.sessionAuthStatus
    val familyAccounts: StateFlow<List<FamilySharedAccountHint>> get() = sessionManager.familyAccounts
    val authUiState: StateFlow<AuthUiState> get() = sessionManager.authUiState
    val authEvents: SharedFlow<String> get() = sessionManager.authEvents
    val initialFamilySyncDone: StateFlow<Boolean> get() = sessionManager.initialFamilySyncDone


    val httpClient = IgngHttpClient(
        config = IgngClientConfig(
            clientId = InkSiteEndpoints.CLIENT_ID,
            clientVersion = appVersion,
            userAgent = "IGNGInk-Android/$appVersion",
            endpoints = endpoints,
        ),
        deviceIdProvider = { sessionStore.getOrCreateDeviceId() },
        tokenProvider = { sessionManager.activeUsableToken() },
        tokenRefresher = sessionManager.tokenRefresher,
        sessionExpiredNotifier = sessionExpiredNotifier,
        hasInvalidatedSession = { sessionManager.isActiveSessionInvalidated() },
        errorMessageMapper = InkErrorMapper::map,
    )

    val clockCalibrator = InkClockCalibrator()
    val readingEventStream = InkReadingEventStream(httpClient)
    val deviceId: String get() = sessionStore.getOrCreateDeviceId()
    val deviceDisplayName: String = InkClockCalibrator.friendlyDeviceName()
    private val mediaCooldown = InkMediaCooldown()
    private val readingMediaClient = httpClient.mediaOkHttpClient.newBuilder().addInterceptor { chain ->
        val request = chain.request()
        chain.proceed(request).also { response ->
            if (response.code == 429 && InkOfflineMediaKeys.workId(request.url.toString()) != null) {
                mediaCooldown.record(response.header("Retry-After")?.trim()?.toLongOrNull())
            }
        }
    }.build()
    private val offlineMediaInterceptor = InkOfflineMediaInterceptor {
        if (networkInspector.isConnected()) null else offlineStorage.mediaIndex
    }

    /**
     * Dedicated 48 MB persistent cover cache stored in `filesDir` so heavy manga page reading never
     * LRU-evicts bookshelf & library covers, and OS cache trimming preserves cover thumbnails.
     * Intercepts locally downloaded covers before hitting Coil disk cache or network.
     */
    val coverImageLoader: ImageLoader = IgngImageLoaderFactory.create(
        context = appContext,
        mediaOkHttpClient = readingMediaClient,
        diskCacheDirName = COVER_CACHE_DIR,
        useFilesDir = true,
        maxDiskCacheBytes = COVER_CACHE_MAX_BYTES,
        memoryCachePercent = 0.08,
        extraComponents = {
            add(offlineMediaInterceptor)
            add(mediaCooldown)
        },
    )

    /**
     * 256 MB content/comic image loader registered as Coil's singleton for chapter illustrations,
     * manga panels, avatars, and character portraits.
     * Transparently serves downloaded offline files straight from `noBackupFilesDir`.
     */
    val imageLoader: ImageLoader = IgngImageLoaderFactory.create(
        context = appContext,
        mediaOkHttpClient = readingMediaClient,
        diskCacheDirName = IgngImageLoaderFactory.DEFAULT_DISK_CACHE_DIR_NAME,
        useFilesDir = false,
        maxDiskCacheBytes = CONTENT_IMAGE_CACHE_MAX_BYTES,
        memoryCachePercent = 0.22,
        extraComponents = {
            add(offlineMediaInterceptor)
            add(mediaCooldown)
        },
    )

    val settingsRepository = InkSettingsRepository(appContext)
    val persistentDiskCache = IgngLocalJsonCache(
        context = appContext,
        folderName = PERSISTENT_JSON_CACHE_DIR,
        useCacheDir = false,
    )
    val contentDiskCache = IgngLocalJsonCache(
        context = appContext,
        folderName = CONTENT_JSON_CACHE_DIR,
        useCacheDir = true,
        maxBytes = CONTENT_JSON_CACHE_MAX_BYTES,
        maxFiles = CONTENT_JSON_CACHE_MAX_FILES,
    )
    val swrCache = IgngSwrCache(
        diskCache = persistentDiskCache,
        contentDiskCache = contentDiskCache,
        maxEntries = 260,
        cacheScope = appScope,
    )
    val accountRepository = IgngAccountRepository(httpClient)
    val appUpdateManager = AppUpdateManager(
        context = appContext,
        config = AppUpdateConfig(
            appKey = "ink",
            appName = "IGNG Ink",
            packageName = appContext.packageName,
            currentVersionName = appVersion,
            currentVersionCode = appVersionCode,
            assetPrefix = "igng-ink-v",
            userAgent = "IGNGInk-Android/$appVersion",
        ),
        appScope = appScope,
    )

    val discoverRepository = InkDiscoverRepository(httpClient, swrCache)
    val libraryRepository = InkLibraryRepository(httpClient, swrCache, ::reconcileFreshLibraryPage) { id, stamp ->
        val downloads = offlineDownloadManager
        if (stamp == currentSessionStamp()) {
            val saved = downloads.storage.readWorkDetail(id)
            if (saved?.permitsProtectedOffline == true && saved.favorite && (saved.shelfWarning || saved.limited)) {
                downloads.deleteOfflineWork(id)
            } else if (saved == null && downloads.tasks.value[id]?.isActive == true) {
                // A task preparing its first snapshot must obtain a new decision before saving it.
                downloads.pauseDownload(id)
            }
        }
    }
    private class OfflineLibrary(
        val owner: Long?,
        val storage: InkOfflineStorage,
        val repository: InkWorkRepository,
        val downloads: InkOfflineDownloadManager,
    )

    private var library: OfflineLibrary? = null
    val offlineStorage: InkOfflineStorage get() = currentLibrary().storage
    val workRepository: InkWorkRepository get() = currentLibrary().repository
    val offlineDownloadManager: InkOfflineDownloadManager get() = currentLibrary().downloads

    @Synchronized
    private fun currentLibrary(): OfflineLibrary {
        val owner = activeUserIdOrNull()
        val old = library
        if (old != null && old.owner == owner) return old
        old?.downloads?.let { manager ->
            manager.tasks.value.values.filter { it.isActive }.forEach { manager.pauseDownload(it.workId) }
            manager.storage.mediaIndex.clearAll()
        }
        val storage = InkOfflineStorage(appContext, endpoints, owner)
        val repository = InkWorkRepository(httpClient, swrCache, storage)
        val manager = InkOfflineDownloadManager(
            storage = storage,
            endpoints = endpoints,
            remote = DefaultInkOfflineRemoteGateway(repository, httpClient.mediaOkHttpClient),
            network = networkInspector,
            wifiOnlyProvider = { settingsRepository.isDownloadWifiOnly() },
            activeUserIdProvider = { owner },
            activeOwner = { owner == activeUserIdOrNull() },
            onRateLimited = { swrCache.recordRateLimited() },
            scheduleBackgroundWorker = { requireUnmetered ->
                val running = InkOfflineDownloadManager.currentActiveInstance()?.isQueueRunningNow() == true
                InkOfflineDownloadWorker.enqueue(
                    context = appContext,
                    requireUnmetered = requireUnmetered,
                    replacePending = !running && !requireUnmetered,
                )
            },
            appScope = appScope,
        )
        InkOfflineDownloadManager.attachActiveInstance(manager)
        if (old != null) {
            storage.hydrateSync()
            appScope.launch { storage.warmIndexesAndSweepTempFiles() }
        }
        return OfflineLibrary(owner, storage, repository, manager).also { library = it }
    }

    private val sessionStamp = combine(activeAccount, sessionEpoch, sessionAuthStatus) { account, epoch, status ->
        IgngSwrCache.buildSessionStamp(account?.userId, epoch, status.name)
    }

    private val cachedBootstrap = MutableStateFlow<Pair<String, InkBootstrapDto>?>(null)
    val bootstrap: StateFlow<InkBootstrapDto?> = combine(cachedBootstrap, sessionStamp) { cached, stamp ->
        cached?.takeIf { it.first == stamp }?.second
    }.stateIn(appScope, SharingStarted.Eagerly, null)

    private var mergedForUserId: Long? = null
    private val knownWorkVersions = ConcurrentHashMap<Int, Pair<Int, Int>>() // workId -> (editionVersion, nodeCount)
    private val knownWorkCoverUrls = ConcurrentHashMap<Int, String>()
    private val prefetchedCoverAtMs = ConcurrentHashMap<String, Long>()
    private val restrictedCoverUrls: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private fun publishBootstrap(stamp: String, data: InkBootstrapDto) {
        cachedBootstrap.update { current ->
            if (currentSessionStamp() == stamp) stamp to data else current
        }
    }

    init {
        currentLibrary()
        InkProgressSyncWorker.bindContainer(this)
        syncSessionStampNow()
        sessionManager.bindFamilyHandoffIssuerWithOverride { req, tokenOverride ->
            accountRepository.requestFamilyHandoff(req, tokenOverride = tokenOverride)
        }
        sessionManager.bindFamilyAppsRegistryFetcher { accountRepository.listFamilyApps() }
        registerNetworkReconnectSync()
        appScope.launch {
            sessionStamp.collect {
                currentLibrary()
                syncSessionStampNow()
                maybeMergeGuestHistoryOnLogin()
            }
        }
    }

    private fun registerNetworkReconnectSync() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    appScope.launch {
                        if (activeUserIdOrNull() != null) {
                            syncPendingLocalProgress()
                            syncPendingLocalBookmarks()
                        }
                    }
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            appScope.coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }

    fun scheduleBackgroundProgressSync() {
        InkProgressSyncWorker.enqueue(appContext)
    }

    private suspend fun enrichSignedInAccount(base: SavedAccount): SavedAccount {
        val me = (accountRepository.getMe(tokenOverride = base.accessToken) as? ApiResult.Success)?.data
            ?: return base
        return base.copy(
            username = me.username.ifBlank { base.username },
            nickname = me.nickname?.ifBlank { null } ?: base.nickname,
            email = me.email ?: base.email,
            avatarUrl = me.avatarUrl?.ifBlank { null } ?: base.avatarUrl,
        )
    }

    private fun currentSessionStamp() = IgngSwrCache.buildSessionStamp(
        userId = activeAccount.value?.userId,
        sessionEpoch = sessionEpoch.value,
        authStatusName = sessionAuthStatus.value.name,
    )

    fun syncSessionStampNow() {
        swrCache.updateSessionStamp(currentSessionStamp())
    }

    fun activeUserIdOrNull(): Long? =
        activeAccount.value?.userId?.takeIf { sessionAuthStatus.value == SessionAuthStatus.ACTIVE }

    private suspend fun maybeMergeGuestHistoryOnLogin() {
        val uid = activeUserIdOrNull() ?: return
        if (mergedForUserId == uid) return
        val syncedProgress = syncPendingLocalProgress(includeGuestHistory = true)
        val syncedBookmarks = syncPendingLocalBookmarks()
        if (syncedProgress && syncedBookmarks) {
            mergedForUserId = uid
        }
    }

    /**
     * Uploads strictly un-synced offline local progress in chunks of 20 via the v2
     * arbitration endpoint (`/api/v1/ink/reading/sync-batch`, falling back to legacy
     * `/api/v1/ink/library/merge` on 404). Guest history is migrated once upon login.
     * Any failed sync schedules a WorkManager retry once network connectivity stabilizes.
     */
    suspend fun syncPendingLocalProgress(
        workIdFilter: Int? = null,
        includeGuestHistory: Boolean = false,
    ): Boolean {
        val uid = activeUserIdOrNull() ?: return false
        var allSucceeded = true

        if (includeGuestHistory) {
            val guestRecords = settingsRepository.snapshotLocalReadHistory(userId = null)
                .filter { !it.nodeId.isNullOrBlank() }
            if (guestRecords.isNotEmpty()) {
                var guestAllOk = true
                guestRecords.chunked(50).forEach { chunk ->
                    val guestPayload = chunk.map {
                        InkLocalProgressMergeEntry(
                            workId = it.workId,
                            nodeId = it.nodeId,
                            blockId = it.blockId,
                            offset = it.offset,
                            seconds = it.seconds,
                            updatedAt = it.updatedAtMs,
                        )
                    }
                    if (libraryRepository.mergeLocalProgress(guestPayload) !is ApiResult.Success) {
                        guestAllOk = false
                    }
                }
                if (guestAllOk) {
                    settingsRepository.clearLocalReadHistory(userId = null)
                } else {
                    allSucceeded = false
                }
            }
        }

        val dirtyRecords = settingsRepository.snapshotLocalReadHistory(userId = uid)
            .filter {
                it.pendingSync &&
                    !it.nodeId.isNullOrBlank() &&
                    (workIdFilter == null || it.workId == workIdFilter)
            }
        if (dirtyRecords.isNotEmpty()) {
            val devId = deviceId
            val devName = deviceDisplayName
            val timing = clockCalibrator.currentTiming()
            for (chunk in dirtyRecords.chunked(20)) {
                val chunkTimestamps = chunk.associate { it.workId to it.updatedAtMs }
                val batchItems = chunk.mapNotNull { rec ->
                    val loc = rec.toCanonicalLocator() ?: return@mapNotNull null
                    InkReadingSyncBatchItemRequest(
                        workId = rec.workId,
                        opId = rec.pendingOpId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                        deviceId = devId,
                        deviceName = devName,
                        platform = "android",
                        editionVersion = rec.editionVersion.coerceAtLeast(0),
                        readingEpoch = rec.readingEpoch.coerceAtLeast(1),
                        baseCursorSeq = rec.baseCursorSeq.coerceAtLeast(0L),
                        mutationSeq = rec.mutationSeq.coerceAtLeast(1L),
                        baseLocator = rec.baseLocator,
                        localChanged = rec.localChanged,
                        intent = rec.localIntent.ifBlank { "LINEAR_READ" },
                        locator = loc,
                        furthestLocator = rec.furthestLocator,
                        metrics = InkReadingSyncMetricsRequest(
                            activeMs = rec.localActiveMs.coerceAtLeast(0L),
                            pageTurns = rec.localPageTurns.coerceAtLeast(0),
                            offline = true,
                        ),
                        timing = timing,
                        chapterDeltas = rec.chapterDeltas.map { d ->
                            InkChapterDeltaRequest(
                                nodeId = d.nodeId,
                                maxCoverage = d.maxCoverage.coerceIn(0, 100),
                                activeSeconds = d.activeSeconds.coerceAtLeast(0),
                                completed = d.completed,
                            )
                        },
                    )
                }
                if (batchItems.isEmpty()) continue
                when (val res = libraryRepository.syncReadingProgressBatch(
                    InkReadingSyncBatchRequest(
                        deviceId = devId,
                        deviceName = devName,
                        platform = "android",
                        items = batchItems,
                    ),
                )) {
                    is ApiResult.Success -> {
                        clockCalibrator.recordServerTime(res.data.serverTimeMs)
                        res.data.results.forEach { itemRes ->
                            val wid = itemRes.workId
                            if (wid <= 0) return@forEach
                            val ts = chunkTimestamps[wid] ?: return@forEach
                            settingsRepository.applyServerSyncOutcome(
                                workId = wid,
                                syncedAtMs = ts,
                                response = itemRes,
                                userId = uid,
                            )
                        }
                    }
                    is ApiResult.Failure -> {
                        if (res.error.statusCode == 404) {
                            val legacyPayload = chunk.map {
                                InkLocalProgressMergeEntry(
                                    workId = it.workId,
                                    nodeId = it.nodeId,
                                    blockId = it.blockId,
                                    offset = it.offset,
                                    seconds = it.seconds,
                                    updatedAt = it.updatedAtMs,
                                )
                            }
                            if (libraryRepository.mergeLocalProgress(legacyPayload) is ApiResult.Success) {
                                settingsRepository.markLocalReadRecordsSynced(chunkTimestamps, userId = uid)
                            } else {
                                allSucceeded = false
                            }
                        } else {
                            allSucceeded = false
                        }
                    }
                }
            }
        }

        if (!allSucceeded) {
            scheduleBackgroundProgressSync()
        }

        return allSucceeded
    }

    /**
     * Offline-aware bookmark creation:
     * - Guest: persists directly to local guest store.
     * - Authenticated: attempts cloud creation; if offline or encountering a network/server
     *   failure, stores locally under `u<userId>` (`localOnly = true`) and syncs automatically
     *   once connectivity returns.
     *
     * @return `ApiResult.Success(true)` when saved to cloud, `ApiResult.Success(false)` when
     * queued locally for later sync, or `ApiResult.Failure` on non-network validation/auth errors.
     */
    suspend fun createBookmark(
        workId: Int,
        request: InkCreateBookmarkRequest,
    ): ApiResult<Boolean> {
        val uid = activeUserIdOrNull()
        if (uid == null) {
            settingsRepository.saveLocalBookmark(
                scopeKey = InkOfflineBookmarkLogic.scopeKeyForUser(null),
                bookmark = InkBookmarkDto(
                    workId = workId,
                    nodeId = request.nodeId,
                    blockId = request.blockId,
                    charOffset = request.charOffset,
                    pageId = request.pageId,
                    pageIndex = request.pageIndex,
                    progressRatio = request.progressRatio,
                    chapterTitle = request.chapterTitle,
                    excerpt = request.excerpt,
                    localOnly = true,
                ),
            )
            return ApiResult.Success(false)
        }
        val userScope = InkOfflineBookmarkLogic.scopeKeyForUser(uid)
        if (networkInspector.isConnected()) {
            when (val res = libraryRepository.createBookmark(workId, request)) {
                is ApiResult.Success -> return ApiResult.Success(true)
                is ApiResult.Failure -> {
                    if (!res.error.isNetworkOrServer) return res
                }
            }
        }
        settingsRepository.saveLocalBookmark(
            scopeKey = userScope,
            bookmark = InkBookmarkDto(
                workId = workId,
                nodeId = request.nodeId,
                blockId = request.blockId,
                charOffset = request.charOffset,
                pageId = request.pageId,
                pageIndex = request.pageIndex,
                progressRatio = request.progressRatio,
                chapterTitle = request.chapterTitle,
                excerpt = request.excerpt,
                localOnly = true,
            ),
        )
        return ApiResult.Success(false)
    }

    /**
     * Offline-aware bookmark removal: removes local pending bookmarks immediately; queues cloud
     * deletes locally when offline so they reconcile automatically on reconnect.
     */
    suspend fun deleteBookmark(
        workId: Int,
        bookmark: InkBookmarkDto,
    ): ApiResult<Boolean> {
        val uid = activeUserIdOrNull()
        val scopeKey = InkOfflineBookmarkLogic.scopeKeyForUser(uid)
        if (uid == null || bookmark.localOnly || bookmark.id <= 0L) {
            settingsRepository.removeLocalBookmark(scopeKey, workId, bookmark.id)
            if (uid != null && bookmark.localOnly) {
                settingsRepository.removeLocalBookmark("guest", workId, bookmark.id)
            }
            return ApiResult.Success(true)
        }
        if (networkInspector.isConnected()) {
            when (val res = libraryRepository.deleteBookmark(workId, bookmark.id)) {
                is ApiResult.Success -> return ApiResult.Success(true)
                is ApiResult.Failure -> {
                    if (!res.error.isNetworkOrServer) return res
                }
            }
        }
        settingsRepository.addPendingBookmarkDelete(scopeKey, workId, bookmark.id)
        return ApiResult.Success(false)
    }

    /**
     * Reconciles queued offline bookmark creations & deletions for the active account.
     */
    suspend fun syncPendingLocalBookmarks(workIdFilter: Int? = null): Boolean {
        val uid = activeUserIdOrNull() ?: return false
        if (!networkInspector.isConnected()) return false
        val scopeKey = InkOfflineBookmarkLogic.scopeKeyForUser(uid)
        var allSucceeded = true

        val pendingDeletes = settingsRepository.snapshotPendingBookmarkDeletes(scopeKey, workIdFilter)
        for (del in pendingDeletes) {
            when (val res = libraryRepository.deleteBookmark(del.workId, del.bookmarkId)) {
                is ApiResult.Success -> {
                    settingsRepository.removePendingBookmarkDelete(scopeKey, del.workId, del.bookmarkId)
                }
                is ApiResult.Failure -> {
                    if (res.error.statusCode == 404) {
                        settingsRepository.removePendingBookmarkDelete(scopeKey, del.workId, del.bookmarkId)
                    } else {
                        allSucceeded = false
                    }
                }
            }
        }

        val pendingCreates = settingsRepository.snapshotLocalBookmarksForScope(scopeKey, workIdFilter)
        for (bm in pendingCreates) {
            val req = InkCreateBookmarkRequest(
                nodeId = bm.nodeId,
                blockId = bm.blockId,
                charOffset = bm.charOffset,
                pageId = bm.pageId,
                pageIndex = bm.pageIndex,
                progressRatio = bm.progressRatio,
                chapterTitle = bm.chapterTitle,
                excerpt = bm.excerpt,
            )
            when (val res = libraryRepository.createBookmark(bm.workId, req)) {
                is ApiResult.Success -> {
                    settingsRepository.removeLocalBookmark(scopeKey, bm.workId, bm.id)
                }
                is ApiResult.Failure -> {
                    if (res.error.statusCode == 400 || res.error.statusCode == 404) {
                        // Chapter/work no longer valid; avoid infinite retry loop
                        settingsRepository.removeLocalBookmark(scopeKey, bm.workId, bm.id)
                    } else {
                        allSucceeded = false
                    }
                }
            }
        }

        return allSucceeded
    }

    /**
     * Synchronously hydrates small core snapshots (bootstrap + bookshelf) before Frame 0 renders,
     * then hydrates secondary tabs and pre-warms visible shelf covers on IO.
     */
    fun warmCoreDiskCaches() {
        syncSessionStampNow()
        offlineStorage.hydrateSync()
        val stamp = currentSessionStamp()
        val bootEntry = swrCache.hydrateFromDiskSync(
            key = InkCacheKeys.BOOTSTRAP,
            scope = IgngCacheScope.SESSION_AWARE,
            tags = setOf(InkCacheTags.BOOTSTRAP),
            diskCodec = InkDiskCodecs.BOOTSTRAP,
        )
        if (bootEntry?.sessionStamp == stamp) {
            publishBootstrap(stamp, bootEntry.data)
        }
        val shelfEntry = swrCache.hydrateFromDiskSync(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            tags = setOf(InkCacheTags.LIBRARY),
            diskCodec = InkDiskCodecs.LIBRARY,
        )
        appScope.launch {
            offlineStorage.warmIndexesAndSweepTempFiles()
            shelfEntry?.takeIf { stamp == currentSessionStamp() }?.data?.let { lib ->
                reconcileLibrarySnapshot(lib)
                prefetchShelfCovers(lib)
            }
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.works("MANUSCRIPT", "updated", null, null, false),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.EXPLORE),
                diskCodec = InkDiskCodecs.DEFAULT_NOVELS,
            )?.data?.works?.let { reconcileWorksSnapshot(it) }
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.works("GALLERY", "updated", null, null, false),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.EXPLORE),
                diskCodec = InkDiskCodecs.DEFAULT_COMICS,
            )?.data?.works?.let { reconcileWorksSnapshot(it) }
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.recommend("MANUSCRIPT"),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.RECOMMEND),
                diskCodec = InkDiskCodecs.RECOMMEND_NOVELS,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.recommend("GALLERY"),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.RECOMMEND),
                diskCodec = InkDiskCodecs.RECOMMEND_COMICS,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.TAGS,
                scope = IgngCacheScope.PUBLIC,
                tags = setOf(InkCacheTags.TAGS),
                diskCodec = InkDiskCodecs.TAGS,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.libraryStats(30),
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf(InkCacheTags.STATS),
                diskCodec = InkDiskCodecs.LIBRARY_STATS_30,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.FOLLOWING_AUTHORS,
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf(InkCacheTags.AUTHORS),
                diskCodec = InkDiskCodecs.FOLLOWING_AUTHORS,
            )
            // Clean up legacy pre-split SWR cache directory if present
            runCatching { File(appContext.cacheDir, LEGACY_SWR_CACHE_DIR).deleteRecursively() }
            appUpdateManager.cleanupObsoleteApks()
        }
    }

    /** Only current network observations may revoke a download, never an old disk snapshot. */
    private suspend fun reconcileFreshLibraryPage(page: InkLibraryDto, stamp: String) {
        val downloads = offlineDownloadManager
        val blocked = buildSet {
            (page.favorites + page.personalWorks).forEach {
                if (!it.available || it.limited || it.visibility != "PUBLIC" || it.coverDelivery?.display == "WARN_IMAGE") add(it.id)
            }
            page.progress.forEach {
                val work = it.work
                if (!work.available || work.limited || work.visibility != "PUBLIC" || work.coverDelivery?.display == "WARN_IMAGE") add(work.id)
            }
        }
        for (id in blocked) {
            if (stamp != currentSessionStamp() || stamp != swrCache.sessionStamp.value) return
            swrCache.evictByTag(InkCacheTags.work(id), InkCacheTags.WORKS, InkCacheTags.NODES)
            swrCache.removeSessionContent(InkDiskCodecs.chapterPrefix(id), stamp, byPrefix = true)
            if (downloads.storage.hasWork(id) || downloads.tasks.value[id]?.isActive == true) {
                if (!page.allowsResume(id)) {
                    downloads.deleteOfflineWork(id)
                } else if (downloads.storage.catalog.value[id]?.protectedOfflineUntil != null ||
                    downloads.tasks.value[id]?.isActive == true) {
                    // Summary visibility alone does not revoke a private grant. Only a fresh,
                    // account-scoped detail response can renew or invalidate the saved edition.
                    val snapshot = currentLibrary()
                    if (snapshot.downloads !== downloads) return
                    snapshot.repository.getWorkDetail(id)
                } else {
                    downloads.deleteOfflineWork(id)
                }
            }
        }
    }

    /**
     * Reconciles per-work `edition_version` & `node_count` from bookshelf refreshes:
     * - When a book has a newer `edition_version` (or chapter count), softly invalidates that book's
     *   cached detail & chapter nodes (`InkCacheTags.work(id)`) so the next open silently refreshes.
     * - Tracks non-public covers for logout cleanup and evicts cached covers if a work becomes unavailable.
     */
    fun reconcileLibrarySnapshot(library: InkLibraryDto) {
        (library.favorites + library.personalWorks).forEach { fav ->
            reconcileWorkMetadata(
                workId = fav.id,
                editionVersion = fav.editionVersion,
                nodeCount = fav.nodeCount,
                visibility = fav.visibility,
                limited = fav.limited || fav.coverDelivery?.display == "WARN_IMAGE",
                available = fav.available,
                coverUrl = fav.coverUrl,
            )
        }
        library.progress.forEach { prog ->
            reconcileWorkMetadata(
                workId = prog.work.id,
                editionVersion = prog.work.editionVersion,
                nodeCount = prog.work.nodeCount,
                visibility = prog.work.visibility,
                limited = prog.work.limited || prog.work.coverDelivery?.display == "WARN_IMAGE",
                available = prog.work.available,
                coverUrl = prog.work.coverUrl,
            )
        }
    }

    fun reconcileWorksSnapshot(works: List<InkWorkSummaryDto>) {
        works.forEach { w ->
            reconcileWorkMetadata(
                workId = w.id,
                editionVersion = w.editionVersion,
                nodeCount = w.nodeCount,
                visibility = w.visibility,
                limited = w.limited || w.coverDelivery?.display == "WARN_IMAGE",
                available = w.available,
                coverUrl = w.coverUrl,
            )
        }
    }

    private fun reconcileWorkMetadata(
        workId: Int,
        editionVersion: Int,
        nodeCount: Int,
        visibility: String,
        limited: Boolean,
        available: Boolean,
        coverUrl: String?,
    ) {
        if (workId <= 0) return
        val resolvedCover = endpoints.resolveMediaUrl(coverUrl)
        if (!available) {
            val prevCover = knownWorkCoverUrls.remove(workId)
            val toEvict = listOfNotNull(resolvedCover, prevCover).distinct()
            if (toEvict.isNotEmpty()) {
                appScope.launch {
                    toEvict.forEach { IgngImageLoaderFactory.evictUrl(coverImageLoader, it) }
                }
            }
            swrCache.markStale(InkCacheTags.work(workId))
            return
        }
        if (!resolvedCover.isNullOrBlank()) {
            knownWorkCoverUrls[workId] = resolvedCover
            if (visibility != "PUBLIC" || limited) {
                restrictedCoverUrls.add(resolvedCover)
            }
        }
        if (editionVersion > 0 || nodeCount > 0) {
            val prev = knownWorkVersions[workId]
            val current = editionVersion to nodeCount
            if (prev != null && (
                    (editionVersion > 0 && prev.first > 0 && editionVersion != prev.first) ||
                        (nodeCount > 0 && prev.second > 0 && nodeCount != prev.second)
                    )
            ) {
                swrCache.markStale(InkCacheTags.work(workId))
            }
            knownWorkVersions[workId] = current
            if (offlineStorage.hasWork(workId)) {
                appScope.launch {
                    offlineStorage.recordObservedRemoteVersion(
                        workId = workId,
                        editionVersion = editionVersion,
                        nodeCount = nodeCount,
                    )
                }
            }
        }
    }

    /**
     * Pre-warms up to 8 visible bookshelf covers into `coverImageLoader` memory/disk cache at
     * thumbnail decode width so shelf & continue-reading render instantly without flooding initial
     * startup bandwidth. Repeated calls within [COVER_PREFETCH_COOLDOWN_MS] are deduplicated.
     */
    fun prefetchShelfCovers(library: InkLibraryDto) {
        val now = System.currentTimeMillis()
        val urls = buildList {
            library.progress.firstOrNull {
                it.work.available && !it.work.limited && it.work.coverDelivery?.display != "WARN_IMAGE"
            }?.work?.coverUrl?.let { add(it) }
            library.favorites.asSequence()
                .filter { it.available && !it.limited && it.coverDelivery?.display != "WARN_IMAGE" && !it.coverUrl.isNullOrBlank() }
                .mapNotNull { it.coverUrl }
                .forEach { add(it) }
        }
            .mapNotNull { endpoints.resolveMediaUrl(it) }
            .filterNot { "/api/v1/" in it }
            .distinct()
            .take(COVER_PREFETCH_MAX_BURST)

        urls.forEach { url ->
            val lastEnqueued = prefetchedCoverAtMs[url]
            if (lastEnqueued != null && now - lastEnqueued < COVER_PREFETCH_COOLDOWN_MS) {
                return@forEach
            }
            prefetchedCoverAtMs[url] = now
            val req = ImageRequest.Builder(appContext)
                .data(url)
                .size(CoilSize(Dimension.Pixels(COVER_PREFETCH_WIDTH_PX), Dimension.Undefined))
                .precision(Precision.INEXACT)
                .build()
            coverImageLoader.enqueue(req)
        }
        if (prefetchedCoverAtMs.size > 128) {
            val cutoff = now - COVER_PREFETCH_COOLDOWN_MS
            prefetchedCoverAtMs.entries.removeIf { it.value < cutoff }
        }
    }

    /**
     * Performs a silent conditional revalidation of the bookshelf (used on foreground resume).
     * When [forceConditional] is true, bypasses the local 5-minute TTL and sends `If-None-Match`
     * so cross-device reading updates propagate immediately while unchanged shelves return 304.
     */
    suspend fun revalidateShelfSilentlyIfStale(forceConditional: Boolean = false) {
        val authed = activeAccount.value != null && sessionAuthStatus.value == SessionAuthStatus.ACTIVE
        if (!authed) return
        syncPendingLocalProgress()
        syncPendingLocalBookmarks()
        swrCache.fetchConditional(
            key = InkCacheKeys.LIBRARY,
            scope = IgngCacheScope.USER_ONLY,
            policy = InkCachePolicies.Shelf,
            tags = setOf(InkCacheTags.LIBRARY),
            force = forceConditional,
            diskCodec = InkDiskCodecs.LIBRARY,
        ) { etag ->
            libraryRepository.getLibraryConditional(ifNoneMatch = etag).toConditionalFetchResult()
        }.onSuccess { lib ->
            reconcileLibrarySnapshot(lib)
            prefetchShelfCovers(lib)
        }
    }

    suspend fun prefetchIdleTabs() {
        if (!swrCache.isPrefetchAllowed()) return
        val limiter = Semaphore(permits = 2)
        coroutineScope {
            val novelsDeferred = async(Dispatchers.IO) {
                limiter.withPermit {
                    swrCache.fetchConditional(
                        key = InkCacheKeys.works("MANUSCRIPT", "updated", null, null, false),
                        scope = IgngCacheScope.SESSION_AWARE,
                        policy = InkCachePolicies.Explore,
                        tags = setOf(InkCacheTags.EXPLORE),
                        force = false,
                        diskCodec = InkDiskCodecs.DEFAULT_NOVELS,
                    ) { etag ->
                        discoverRepository.listWorksConditional(
                            type = "MANUSCRIPT",
                            sortBy = "updated",
                            ifNoneMatch = etag,
                        ).toConditionalFetchResult()
                    }.onSuccess { reconcileWorksSnapshot(it.works) }
                }
            }
            val comicsDeferred = async(Dispatchers.IO) {
                limiter.withPermit {
                    swrCache.fetchConditional(
                        key = InkCacheKeys.works("GALLERY", "updated", null, null, false),
                        scope = IgngCacheScope.SESSION_AWARE,
                        policy = InkCachePolicies.Explore,
                        tags = setOf(InkCacheTags.EXPLORE),
                        force = false,
                        diskCodec = InkDiskCodecs.DEFAULT_COMICS,
                    ) { etag ->
                        discoverRepository.listWorksConditional(
                            type = "GALLERY",
                            sortBy = "updated",
                            ifNoneMatch = etag,
                        ).toConditionalFetchResult()
                    }.onSuccess { reconcileWorksSnapshot(it.works) }
                }
            }
            val recNovelsDeferred = async(Dispatchers.IO) {
                limiter.withPermit {
                    swrCache.fetchConditional(
                        key = InkCacheKeys.recommend("MANUSCRIPT"),
                        scope = IgngCacheScope.SESSION_AWARE,
                        policy = InkCachePolicies.Recommend,
                        tags = setOf(InkCacheTags.RECOMMEND),
                        force = false,
                        diskCodec = InkDiskCodecs.RECOMMEND_NOVELS,
                    ) { etag ->
                        discoverRepository.listRecommendedConditional(
                            type = "MANUSCRIPT",
                            ifNoneMatch = etag,
                        ).toConditionalFetchResult()
                    }
                }
            }
            val recComicsDeferred = async(Dispatchers.IO) {
                limiter.withPermit {
                    swrCache.fetchConditional(
                        key = InkCacheKeys.recommend("GALLERY"),
                        scope = IgngCacheScope.SESSION_AWARE,
                        policy = InkCachePolicies.Recommend,
                        tags = setOf(InkCacheTags.RECOMMEND),
                        force = false,
                        diskCodec = InkDiskCodecs.RECOMMEND_COMICS,
                    ) { etag ->
                        discoverRepository.listRecommendedConditional(
                            type = "GALLERY",
                            ifNoneMatch = etag,
                        ).toConditionalFetchResult()
                    }
                }
            }
            val tagsDeferred = async(Dispatchers.IO) {
                limiter.withPermit {
                    swrCache.fetchConditional(
                        key = InkCacheKeys.TAGS,
                        scope = IgngCacheScope.PUBLIC,
                        policy = InkCachePolicies.Tags,
                        tags = setOf(InkCacheTags.TAGS),
                        force = false,
                        diskCodec = InkDiskCodecs.TAGS,
                    ) { etag ->
                        discoverRepository.listTagsConditional(ifNoneMatch = etag).toConditionalFetchResult()
                    }
                }
            }
            novelsDeferred.await()
            comicsDeferred.await()
            recNovelsDeferred.await()
            recComicsDeferred.await()
            tagsDeferred.await()
        }
    }

    fun trimMemory(aggressive: Boolean = false) {
        swrCache.trimMemory(aggressive)
    }

    suspend fun hydrateCachedBootstrap() {
        val stamp = currentSessionStamp()
        swrCache.updateSessionStamp(stamp)
        val cached = swrCache.hydrateFromDisk(
            key = InkCacheKeys.BOOTSTRAP,
            scope = IgngCacheScope.SESSION_AWARE,
            tags = setOf(InkCacheTags.BOOTSTRAP),
            diskCodec = InkDiskCodecs.BOOTSTRAP,
        )
        if (cached?.sessionStamp == stamp) publishBootstrap(stamp, cached.data)
    }

    suspend fun refreshFamilyAccounts() = sessionManager.refreshFamilyAccounts()
    fun syncFamilyAccountsAndAutoSignIn(forceRetry: Boolean = false) =
        sessionManager.syncFamilyAccountsAndAutoSignIn(forceRetry = forceRetry)
    fun handleIncomingOAuthCallback(uri: Uri?): Boolean = sessionManager.handleIncomingOAuthCallback(uri)

    fun signInSmart(context: Context, isDark: Boolean = false, forceSwitchAccount: Boolean = false) {
        sessionManager.signInSmart(context = context, isDark = isDark, forceSwitchAccount = forceSwitchAccount)
    }

    fun signInWithFamilyAccount(context: Context, hint: FamilySharedAccountHint, isDark: Boolean = false) {
        sessionManager.signInWithFamilyAccount(context = context, hint = hint, isDark = isDark)
    }

    suspend fun refreshBootstrap(force: Boolean = false): ApiResult<InkBootstrapDto> {
        val userId = activeAccount.value?.userId
        val epoch = sessionEpoch.value
        val stamp = currentSessionStamp()
        swrCache.updateSessionStamp(stamp)
        val result = swrCache.fetchConditional(
            key = InkCacheKeys.BOOTSTRAP,
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.Bootstrap,
            tags = setOf(InkCacheTags.BOOTSTRAP),
            force = force,
            diskCodec = InkDiskCodecs.BOOTSTRAP,
        ) { etag ->
            if (currentSessionStamp() != stamp) return@fetchConditional Result.failure(sessionChangedError())
            val response = discoverRepository.fetchBootstrapConditional(ifNoneMatch = etag).toConditionalFetchResult()
            if (currentSessionStamp() == stamp) response else Result.failure(sessionChangedError())
        }
        return result.fold(
            onSuccess = { data ->
                if (currentSessionStamp() != stamp) return@fold ApiResult.Failure(sessionChangedError())
                publishBootstrap(stamp, data)
                data.viewer.user?.takeIf { userId != null }?.let { viewer ->
                    sessionManager.updateActiveProfile(
                        username = viewer.username.takeIf { it.isNotBlank() },
                        nickname = viewer.nickname.takeIf { it.isNotBlank() },
                        avatarUrl = viewer.avatarUrl,
                        expectedUserId = userId,
                        expectedSessionEpoch = epoch,
                    )
                }
                ApiResult.Success(data)
            },
            onFailure = { err ->
                ApiResult.Failure(err as? ApiException ?: ApiException(0, "network.error", err.message ?: "初始化失败"))
            },
        )
    }

    suspend fun refreshBootstrapIfStale(): ApiResult<InkBootstrapDto> = refreshBootstrap(force = false)

    suspend fun switchAccount(userId: Long) {
        evictRestrictedCovers()
        mergedForUserId = null
        sessionManager.switchAccount(userId) ?: return
        syncSessionStampNow()
        warmCoreDiskCaches()
        refreshBootstrap(force = true)
    }

    suspend fun logoutActive(expectedUserId: Long? = null): Boolean {
        val targetUserId = expectedUserId ?: activeAccount.value?.userId
        evictRestrictedCovers()
        mergedForUserId = null
        val revoked = sessionManager.logoutActive(expectedUserId)
        syncSessionStampNow()
        if (targetUserId != null) {
            swrCache.clearUserDiskCache(targetUserId)
        } else {
            swrCache.clearSessionDiskCache()
        }
        swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.STATS, InkCacheTags.AUTHORS, InkCacheTags.APPEALS, InkCacheTags.DEVICES)
        refreshBootstrap(force = true)
        return revoked
    }

    fun removeAccount(userId: Long) {
        sessionManager.removeAccount(userId)
        syncSessionStampNow()
        appScope.launch {
            evictRestrictedCovers()
            swrCache.clearUserDiskCache(userId)
        }
    }

    private suspend fun evictRestrictedCovers() {
        val toEvict = synchronized(restrictedCoverUrls) {
            val copy = restrictedCoverUrls.toList()
            restrictedCoverUrls.clear()
            copy
        }
        toEvict.forEach { url ->
            IgngImageLoaderFactory.evictUrl(coverImageLoader, url)
            IgngImageLoaderFactory.evictUrl(imageLoader, url)
        }
    }

    fun clearAuthError() = sessionManager.clearAuthError()

    suspend fun cacheBreakdown(): InkCacheBreakdown = InkCacheBreakdown(
        dataBytes = settingsRepository.cacheSizeBytes() + swrCache.diskSizeBytes(),
        coverBytes = IgngImageLoaderFactory.diskCacheSizeBytes(
            context = appContext,
            diskCacheDirName = COVER_CACHE_DIR,
            useFilesDir = true,
        ),
        contentImageBytes = IgngImageLoaderFactory.diskCacheSizeBytes(
            context = appContext,
            diskCacheDirName = IgngImageLoaderFactory.DEFAULT_DISK_CACHE_DIR_NAME,
            useFilesDir = false,
        ),
        updateBytes = appUpdateManager.cacheSizeBytes(),
    )

    suspend fun cacheSizeBytes(): Long = cacheBreakdown().totalBytes

    fun offlineStorageBytes(): Long = offlineStorage.totalStorageBytes()

    fun isNetworkConnected(): Boolean = networkInspector.isConnected()

    fun isMeteredNetwork(): Boolean = networkInspector.isMetered()

    suspend fun clearAllCaches() {
        settingsRepository.clearLocalCache()
        swrCache.clearAll()
        IgngImageLoaderFactory.clearCaches(
            context = appContext,
            imageLoader = coverImageLoader,
            diskCacheDirName = COVER_CACHE_DIR,
            useFilesDir = true,
        )
        IgngImageLoaderFactory.clearCaches(
            context = appContext,
            imageLoader = imageLoader,
            diskCacheDirName = IgngImageLoaderFactory.DEFAULT_DISK_CACHE_DIR_NAME,
            useFilesDir = false,
        )
        appUpdateManager.clearCachedApks()
    }

    private fun sessionChangedError() = ApiException(409, "client.session_changed", "账号状态已切换")

    companion object {
        const val PERSISTENT_JSON_CACHE_DIR = "igngink_persistent_cache"
        const val CONTENT_JSON_CACHE_DIR = "igngink_content_cache"
        const val COVER_CACHE_DIR = "igng_ink_cover_cache"
        private const val LEGACY_SWR_CACHE_DIR = "igngink_swr_v1_cache"

        const val CONTENT_JSON_CACHE_MAX_BYTES = 32L * 1024L * 1024L
        const val CONTENT_JSON_CACHE_MAX_FILES = 300
        const val COVER_CACHE_MAX_BYTES = 48L * 1024L * 1024L
        const val CONTENT_IMAGE_CACHE_MAX_BYTES = 256L * 1024L * 1024L
        const val COVER_PREFETCH_WIDTH_PX = 360
        const val COVER_PREFETCH_MAX_BURST = 8
        const val COVER_PREFETCH_COOLDOWN_MS = 60_000L
    }
}
