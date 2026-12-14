package net.igng.bbs.core.data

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
import net.igng.bbs.core.model.BbsBootstrapDto
import net.igng.bbs.core.model.SiteEndpoints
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

class BbsAppContainer(
    context: Context,
    val endpoints: SiteEndpoints,
    val appVersion: String,
    val appVersionCode: Int = 0,
    val appPackageName: String = context.applicationContext.packageName,
) {
    val appContext: Context = context.applicationContext
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val sessionManager = IgngSessionManager(
        context = appContext,
        oauthConfig = BbsOAuthManager.oauthConfig(endpoints, appVersion),
        vaultConfig = BbsOAuthManager.VAULT_CONFIG,
        appScope = appScope,
        enrichAccount = { base -> enrichSignedInAccount(base) },
    )
    val sessionStore: SecureSessionStore get() = sessionManager.sessionStore
    val oauthManager = BbsOAuthManager(sessionManager)
    val sessionExpiredNotifier: SessionExpiredNotifier get() = sessionManager.sessionExpiredNotifier

    val activeAccount: StateFlow<SavedAccount?> get() = sessionManager.activeAccount
    val accounts: StateFlow<List<SavedAccount>> get() = sessionManager.accounts
    val sessionAuthStatus: StateFlow<SessionAuthStatus> get() = sessionManager.sessionAuthStatus
    val sessionEpoch: StateFlow<Int> get() = sessionManager.sessionEpoch
    val familyAccounts: StateFlow<List<FamilySharedAccountHint>> get() = sessionManager.familyAccounts
    val authUiState: StateFlow<AuthUiState> get() = sessionManager.authUiState
    val authEvents: SharedFlow<String> get() = sessionManager.authEvents
    val initialFamilySyncDone: StateFlow<Boolean> get() = sessionManager.initialFamilySyncDone

    val httpClient = IgngHttpClient(
        config = IgngClientConfig(
            clientId = SiteEndpoints.CLIENT_ID,
            clientVersion = appVersion,
            userAgent = "IGNGbbs-Android/$appVersion",
            endpoints = endpoints,
        ),
        deviceIdProvider = { sessionStore.getOrCreateDeviceId() },
        tokenProvider = { sessionManager.activeUsableToken() },
        tokenRefresher = sessionManager.tokenRefresher,
        sessionExpiredNotifier = sessionExpiredNotifier,
        hasInvalidatedSession = { sessionManager.isActiveSessionInvalidated() },
        errorMessageMapper = BbsErrorMapper::map,
    )

    val imageLoader: ImageLoader = IgngImageLoaderFactory.create(
        context = appContext,
        mediaOkHttpClient = httpClient.mediaOkHttpClient,
    )

    val settingsRepository = SettingsRepository(appContext)
    val reading = ReadingRepository(appContext, httpClient, activeAccount, settingsRepository, appScope)
    val swrDiskCache = IgngLocalJsonCache(appContext, "igngbbs_swr_v2_cache", useCacheDir = true)
    val swrCache = IgngSwrCache(diskCache = swrDiskCache, cacheScope = appScope)
    val accountRepository = IgngAccountRepository(httpClient)
    val appUpdateManager = AppUpdateManager(
        context = appContext,
        config = AppUpdateConfig(
            appKey = "bbs",
            appName = "IGNG BBS",
            packageName = appContext.packageName,
            currentVersionName = appVersion,
            currentVersionCode = appVersionCode,
            assetPrefix = "igng-bbs-v",
            userAgent = "IGNGbbs-Android/$appVersion",
        ),
        appScope = appScope,
    )

    val feedRepository = FeedRepository(httpClient, swrCache)
    val columnRepository = ColumnRepository(httpClient, swrCache)
    val postRepository = PostRepository(httpClient, swrCache)
    val inboxRepository = InboxRepository(httpClient, swrCache)
    val profileRepository = ProfileRepository(httpClient, swrCache)
    val creatorRepository = CreatorRepository(httpClient, swrCache)
    val adminRepository = AdminRepository(httpClient, swrCache)

    private val sessionStamp = combine(activeAccount, sessionEpoch, sessionAuthStatus) { account, epoch, status ->
        IgngSwrCache.buildSessionStamp(account?.userId, epoch, status.name)
    }

    private val cachedBootstrap = MutableStateFlow<Pair<String, BbsBootstrapDto>?>(null)
    val bootstrap: StateFlow<BbsBootstrapDto?> = combine(cachedBootstrap, sessionStamp) { cached, stamp ->
        cached?.takeIf { it.first == stamp }?.second
    }.stateIn(appScope, SharingStarted.Eagerly, null)

    private fun publishBootstrap(stamp: String, data: BbsBootstrapDto) {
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
            sessionStamp.collect { syncSessionStampNow() }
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

    /**
     * Hydrates top-level disk snapshots into memory at Application.onCreate so Frame 0 renders
     * immediately without waiting for any disk or network round-trip.
     */
    fun warmCoreDiskCaches() {
        appScope.launch {
            syncSessionStampNow()
            hydrateCachedBootstrap()
            swrCache.hydrateFromDisk(
                key = BbsCacheKeys.HOME,
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(BbsCacheTags.HOME),
                diskCodec = BbsDiskCodecs.HOME,
            )
            swrCache.hydrateFromDisk(
                key = BbsCacheKeys.feed(categorySlug = null, sort = "latest", excludeSeries = true),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(BbsCacheTags.FEED, BbsCacheTags.POST_LISTS),
                diskCodec = BbsDiskCodecs.DEFAULT_FEED,
            )
            swrCache.hydrateFromDisk(
                key = BbsCacheKeys.columns(mine = false, categoryId = null, query = ""),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(BbsCacheTags.COLUMNS),
                diskCodec = BbsDiskCodecs.DEFAULT_COLUMNS,
            )
            swrCache.hydrateFromDisk(
                key = BbsCacheKeys.TAGS,
                scope = IgngCacheScope.PUBLIC,
                tags = setOf(BbsCacheTags.TAGS),
                diskCodec = BbsDiskCodecs.TAGS,
            )
            swrCache.hydrateFromDisk(
                key = BbsCacheKeys.RULES,
                scope = IgngCacheScope.PUBLIC,
                tags = setOf(BbsCacheTags.RULES),
                diskCodec = BbsDiskCodecs.RULES,
            )
            appUpdateManager.cleanupObsoleteApks()
        }
    }

    /**
     * Idle cold-start prefetch for sibling top-level tabs after first frame settles.
     * Respects TTL, single-flight deduplication, and HTTP 429 backoff.
     */
    suspend fun prefetchIdleTabs() {
        if (!swrCache.isPrefetchAllowed()) return
        val authed = activeAccount.value != null && !sessionAuthStatus.value.requiresReauth
        coroutineScope {
            val colsDeferred = async(Dispatchers.IO) {
                swrCache.fetch(
                    key = BbsCacheKeys.columns(mine = false, categoryId = null, query = ""),
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = BbsCachePolicies.Standard,
                    tags = setOf(BbsCacheTags.COLUMNS),
                    force = false,
                    diskCodec = BbsDiskCodecs.DEFAULT_COLUMNS,
                ) {
                    columnRepository.listColumns().toKotlinResult()
                }
            }
            val tagsDeferred = async(Dispatchers.IO) {
                swrCache.fetch(
                    key = BbsCacheKeys.TAGS,
                    scope = IgngCacheScope.PUBLIC,
                    policy = BbsCachePolicies.Static,
                    tags = setOf(BbsCacheTags.TAGS),
                    force = false,
                    diskCodec = BbsDiskCodecs.TAGS,
                ) {
                    feedRepository.listTags(30).toKotlinResult()
                }
            }
            val creatorDeferred = if (authed) {
                async(Dispatchers.IO) {
                    swrCache.fetch(
                        key = BbsCacheKeys.CREATOR_OVERVIEW,
                        scope = IgngCacheScope.USER_ONLY,
                        policy = BbsCachePolicies.Standard,
                        tags = setOf(BbsCacheTags.CREATOR),
                        force = false,
                    ) {
                        creatorRepository.getOverview().toKotlinResult()
                    }
                }
            } else {
                null
            }
            colsDeferred.await()
            tagsDeferred.await()
            creatorDeferred?.await()
        }
    }

    fun trimMemory(aggressive: Boolean = false) {
        swrCache.trimMemory(aggressive)
    }

    suspend fun hydrateCachedBootstrap() {
        val stamp = currentSessionStamp()
        swrCache.updateSessionStamp(stamp)
        val cached = swrCache.hydrateFromDisk(
            key = BbsCacheKeys.BOOTSTRAP,
            scope = IgngCacheScope.SESSION_AWARE,
            tags = setOf(BbsCacheTags.BOOTSTRAP),
            diskCodec = BbsDiskCodecs.BOOTSTRAP,
        )
        if (cached?.sessionStamp == stamp) publishBootstrap(stamp, cached.data)
    }

    suspend fun refreshFamilyAccounts() {
        sessionManager.refreshFamilyAccounts()
    }

    fun syncFamilyAccountsAndAutoSignIn(forceRetry: Boolean = false) {
        sessionManager.syncFamilyAccountsAndAutoSignIn(forceRetry = forceRetry)
    }

    fun handleIncomingOAuthCallback(uri: Uri?): Boolean =
        sessionManager.handleIncomingOAuthCallback(uri)

    fun signInSmart(context: Context, isDark: Boolean = false, forceSwitchAccount: Boolean = false) {
        sessionManager.signInSmart(context = context, isDark = isDark, forceSwitchAccount = forceSwitchAccount)
    }

    fun signInWithFamilyAccount(context: Context, hint: FamilySharedAccountHint, isDark: Boolean = false) {
        sessionManager.signInWithFamilyAccount(context = context, hint = hint, isDark = isDark)
    }

    suspend fun refreshBootstrap(force: Boolean = true): ApiResult<BbsBootstrapDto> {
        val userId = activeAccount.value?.userId
        val epoch = sessionEpoch.value
        val stamp = currentSessionStamp()
        swrCache.updateSessionStamp(stamp)
        val result = swrCache.fetch(
            key = BbsCacheKeys.BOOTSTRAP,
            scope = IgngCacheScope.SESSION_AWARE,
            policy = BbsCachePolicies.Bootstrap,
            tags = setOf(BbsCacheTags.BOOTSTRAP),
            force = force,
            diskCodec = BbsDiskCodecs.BOOTSTRAP,
        ) {
            if (currentSessionStamp() != stamp) return@fetch Result.failure(bootstrapSessionChanged())
            val response = feedRepository.fetchBootstrap().toKotlinResult()
            if (currentSessionStamp() == stamp) response else Result.failure(bootstrapSessionChanged())
        }
        return result.fold(
            onSuccess = { data ->
                if (currentSessionStamp() != stamp) return@fold ApiResult.Failure(bootstrapSessionChanged())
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
                val apiErr = (err as? ApiException)
                    ?: ApiException(-1, "network_error", err.message ?: "无法连接到 IGNG 服务")
                ApiResult.Failure(apiErr)
            },
        )
    }

    private fun bootstrapSessionChanged() = ApiException(-1, "session_changed", "账号已切换")

    suspend fun refreshBootstrapIfStale(): ApiResult<BbsBootstrapDto> = refreshBootstrap(force = false)

    suspend fun switchAccount(userId: Long) {
        sessionManager.switchAccount(userId) ?: return
        syncSessionStampNow()
        refreshBootstrap(force = true)
    }

    fun removeAccount(userId: Long) {
        sessionManager.removeAccount(userId)
        syncSessionStampNow()
    }

    suspend fun logoutActiveAccount(expectedUserId: Long? = null): Boolean {
        val revoked = sessionManager.logoutActive(expectedUserId)
        syncSessionStampNow()
        swrCache.clearSessionDiskCache()
        refreshBootstrap(force = true)
        return revoked
    }

    suspend fun logoutActive(expectedUserId: Long? = null) = logoutActiveAccount(expectedUserId)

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
}
