package net.igng.ink.core.data

import android.content.Context
import android.net.Uri
import coil3.ImageLoader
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
import net.igng.core.auth.AuthUiState
import net.igng.core.auth.IgngSessionManager
import net.igng.core.auth.SecureSessionStore
import net.igng.core.data.IgngAccountRepository
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngImageLoaderFactory
import net.igng.core.data.IgngLocalJsonCache
import net.igng.core.data.IgngSwrCache
import net.igng.core.data.toKotlinResult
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
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkLocalProgressMergeEntry
import net.igng.ink.core.model.InkSiteEndpoints

class InkAppContainer(
    context: Context,
    val endpoints: InkSiteEndpoints = InkSiteEndpoints(),
    val appVersion: String = "3.14.0",
    val appVersionCode: Int = 31400,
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

    val imageLoader: ImageLoader = IgngImageLoaderFactory.create(
        context = appContext,
        mediaOkHttpClient = httpClient.mediaOkHttpClient,
    )

    val settingsRepository = InkSettingsRepository(appContext)
    val swrDiskCache = IgngLocalJsonCache(appContext, "igngink_swr_v1_cache", useCacheDir = true)
    val swrCache = IgngSwrCache(diskCache = swrDiskCache, cacheScope = appScope)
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
    val libraryRepository = InkLibraryRepository(httpClient, swrCache)
    val workRepository = InkWorkRepository(httpClient, swrCache)

    private val sessionStamp = combine(activeAccount, sessionEpoch, sessionAuthStatus) { account, epoch, status ->
        IgngSwrCache.buildSessionStamp(account?.userId, epoch, status.name)
    }

    private val cachedBootstrap = MutableStateFlow<Pair<String, InkBootstrapDto>?>(null)
    val bootstrap: StateFlow<InkBootstrapDto?> = combine(cachedBootstrap, sessionStamp) { cached, stamp ->
        cached?.takeIf { it.first == stamp }?.second
    }.stateIn(appScope, SharingStarted.Eagerly, null)

    private var mergedForUserId: Long? = null

    private fun publishBootstrap(stamp: String, data: InkBootstrapDto) {
        cachedBootstrap.update { current ->
            if (currentSessionStamp() == stamp) stamp to data else current
        }
    }

    init {
        syncSessionStampNow()
        sessionManager.bindFamilyHandoffIssuerWithOverride { req, tokenOverride ->
            accountRepository.requestFamilyHandoff(req, tokenOverride = tokenOverride)
        }
        sessionManager.bindFamilyAppsRegistryFetcher { accountRepository.listFamilyApps() }
        appScope.launch {
            sessionStamp.collect {
                syncSessionStampNow()
                maybeMergeGuestHistoryOnLogin()
            }
        }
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

    private suspend fun maybeMergeGuestHistoryOnLogin() {
        val uid = activeAccount.value?.userId ?: return
        if (sessionAuthStatus.value != SessionAuthStatus.ACTIVE) return
        if (mergedForUserId == uid) return
        val local = settingsRepository.snapshotLocalReadHistory()
        if (local.isEmpty()) {
            mergedForUserId = uid
            return
        }
        val payload = local.map {
            InkLocalProgressMergeEntry(
                workId = it.workId,
                nodeId = it.nodeId,
                blockId = it.blockId,
                offset = it.offset,
                seconds = it.seconds,
                updatedAt = it.updatedAtMs,
            )
        }
        if (libraryRepository.mergeLocalProgress(payload) is ApiResult.Success) {
            mergedForUserId = uid
        }
    }

    fun warmCoreDiskCaches() {
        appScope.launch {
            syncSessionStampNow()
            hydrateCachedBootstrap()
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.LIBRARY,
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf(InkCacheTags.LIBRARY),
                diskCodec = InkDiskCodecs.LIBRARY,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.works("MANUSCRIPT", "updated", null, null, false),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.EXPLORE),
                diskCodec = InkDiskCodecs.DEFAULT_NOVELS,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.works("GALLERY", "updated", null, null, false),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.EXPLORE),
                diskCodec = InkDiskCodecs.DEFAULT_COMICS,
            )
            swrCache.hydrateFromDisk(
                key = InkCacheKeys.TAGS,
                scope = IgngCacheScope.PUBLIC,
                tags = setOf(InkCacheTags.TAGS),
                diskCodec = InkDiskCodecs.TAGS,
            )
            appUpdateManager.cleanupObsoleteApks()
        }
    }

    suspend fun prefetchIdleTabs() {
        if (!swrCache.isPrefetchAllowed()) return
        coroutineScope {
            val novelsDeferred = async(Dispatchers.IO) {
                swrCache.fetch(
                    key = InkCacheKeys.works("MANUSCRIPT", "updated", null, null, false),
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = InkCachePolicies.Standard,
                    tags = setOf(InkCacheTags.EXPLORE),
                    force = false,
                    diskCodec = InkDiskCodecs.DEFAULT_NOVELS,
                ) {
                    discoverRepository.listWorks(type = "MANUSCRIPT", sortBy = "updated").toKotlinResult()
                }
            }
            val comicsDeferred = async(Dispatchers.IO) {
                swrCache.fetch(
                    key = InkCacheKeys.works("GALLERY", "updated", null, null, false),
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = InkCachePolicies.Standard,
                    tags = setOf(InkCacheTags.EXPLORE),
                    force = false,
                    diskCodec = InkDiskCodecs.DEFAULT_COMICS,
                ) {
                    discoverRepository.listWorks(type = "GALLERY", sortBy = "updated").toKotlinResult()
                }
            }
            val tagsDeferred = async(Dispatchers.IO) {
                swrCache.fetch(
                    key = InkCacheKeys.TAGS,
                    scope = IgngCacheScope.PUBLIC,
                    policy = InkCachePolicies.Static,
                    tags = setOf(InkCacheTags.TAGS),
                    force = false,
                    diskCodec = InkDiskCodecs.TAGS,
                ) {
                    discoverRepository.listTags().toKotlinResult()
                }
            }
            novelsDeferred.await()
            comicsDeferred.await()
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

    suspend fun refreshBootstrap(force: Boolean = true): ApiResult<InkBootstrapDto> {
        val userId = activeAccount.value?.userId
        val epoch = sessionEpoch.value
        val stamp = currentSessionStamp()
        swrCache.updateSessionStamp(stamp)
        val result = swrCache.fetch(
            key = InkCacheKeys.BOOTSTRAP,
            scope = IgngCacheScope.SESSION_AWARE,
            policy = InkCachePolicies.Bootstrap,
            tags = setOf(InkCacheTags.BOOTSTRAP),
            force = force,
            diskCodec = InkDiskCodecs.BOOTSTRAP,
        ) {
            if (currentSessionStamp() != stamp) return@fetch Result.failure(sessionChangedError())
            val response = discoverRepository.fetchBootstrap().toKotlinResult()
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
        sessionManager.switchAccount(userId) ?: return
        syncSessionStampNow()
        refreshBootstrap(force = true)
    }

    suspend fun logoutActive(expectedUserId: Long? = null): Boolean {
        val revoked = sessionManager.logoutActive(expectedUserId)
        syncSessionStampNow()
        swrCache.clearSessionDiskCache()
        swrCache.markStale(InkCacheTags.LIBRARY, InkCacheTags.STATS, InkCacheTags.AUTHORS, InkCacheTags.APPEALS, InkCacheTags.DEVICES)
        refreshBootstrap(force = true)
        return revoked
    }

    fun removeAccount(userId: Long) {
        sessionManager.removeAccount(userId)
        syncSessionStampNow()
    }

    fun clearAuthError() = sessionManager.clearAuthError()

    suspend fun cacheSizeBytes(): Long =
        settingsRepository.cacheSizeBytes() +
            swrCache.diskSizeBytes() +
            IgngImageLoaderFactory.diskCacheSizeBytes(appContext) +
            appUpdateManager.cacheSizeBytes()

    suspend fun clearAllCaches() {
        settingsRepository.clearLocalCache()
        swrCache.clearAll()
        IgngImageLoaderFactory.clearCaches(appContext, imageLoader)
        appUpdateManager.clearCachedApks()
    }

    private fun sessionChangedError() = ApiException(409, "client.session_changed", "账号状态已切换")
}
