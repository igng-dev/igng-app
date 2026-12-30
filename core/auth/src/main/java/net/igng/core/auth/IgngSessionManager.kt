package net.igng.core.auth

import android.content.Context
import android.net.Uri
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.igng.core.model.CoreFamilyAppsResponseDto
import net.igng.core.model.CoreFamilyHandoffRequest
import net.igng.core.model.CoreFamilyHandoffResponse
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.core.network.RequestSession
import net.igng.core.network.SessionExpiredNotifier
import net.igng.core.network.SingleFlightTokenRefresher
import net.igng.core.network.TokenRefreshResult
import okhttp3.OkHttpClient

/**
 * Shared UI state for app-scoped OAuth 2.1 callback exchange & native cross-app family handoff.
 */
sealed interface AuthUiState {
    data object Idle : AuthUiState
    data class Busy(val message: String = "正在完成安全授权…") : AuthUiState
    data class Error(val message: String) : AuthUiState
}

internal enum class FamilyHandoffReason {
    AUTO_SIGN_IN,
    AUTO_SWITCH_ACCOUNT,
    AUTO_REAUTH_UPGRADE,
}

internal sealed interface FamilyReconcileDecision {
    data object NoOp : FamilyReconcileDecision

    data class ApplyRemoteSignOut(
        val snapshot: FamilyAuthStateSnapshot,
    ) : FamilyReconcileDecision

    data class SwitchToLocalAccount(
        val targetUserId: Long,
        val snapshot: FamilyAuthStateSnapshot,
        val removeSignedOutUserId: Long? = null,
    ) : FamilyReconcileDecision

    data class HandoffAndActivate(
        val targetUserId: Long,
        val candidates: List<FamilySharedAccountHint>,
        val adoptedSnapshot: FamilyAuthStateSnapshot? = null,
        val removeSignedOutUserId: Long? = null,
        val reason: FamilyHandoffReason,
    ) : FamilyReconcileDecision
}

/**
 * Pure, deterministic strong-sync Brokered SSO reconciler.
 *
 * Converges all installed IGNG apps onto the single highest authoritative [FamilyAuthStateSnapshot]
 * (by Lamport clock + timestamp + stateId):
 * - Remote `SIGN_OUT_ALL` (newer) -> sign out locally (global SLO)
 * - Remote `SIGN_IN` / `SWITCH_ACCOUNT` (newer) -> switch locally if a live token exists, otherwise
 *   hand off from any verified sibling holding that account (falling back across multiple siblings)
 * - Local `LEGACY_UPGRADE_REQUIRED` / `EXPIRED` -> silently upgrade if a sibling holds the same userId
 * - Fresh `SIGNED_OUT` with only legacy v1 siblings -> silently hand off from legacy v1 sibling hints
 */
internal object IgngFamilyReconciler {
    fun decide(
        localState: FamilyAuthStateSnapshot,
        localActiveAccount: SavedAccount?,
        localAccounts: List<SavedAccount>,
        localStatus: SessionAuthStatus,
        localInvalidatedTokens: Set<String>,
        remoteSnapshots: List<FamilyAuthStateSnapshot>,
        hintsByUserId: Map<Long, List<FamilySharedAccountHint>>,
        legacyOnlyHints: List<FamilySharedAccountHint>,
        autoSyncSuppressedLegacy: Boolean,
    ): FamilyReconcileDecision {
        val highestRemote = FamilyStateOrdering.selectHighest(remoteSnapshots)
        val newer = highestRemote != null && FamilyStateOrdering.isAuthoritativelyNewer(highestRemote, localState)
        if (!newer && (localActiveAccount?.sessionRevoked == true ||
                localState.parsedAction == FamilyAuthAction.SIGN_OUT_ALL)
        ) return FamilyReconcileDecision.NoOp
        // Older versions copied the event id even when they retained a different local
        // session. Only the original publisher can disambiguate a tied event.
        val tiedOrigin = highestRemote?.takeIf {
            it.stateId.isNotBlank() && it.stateId == localState.stateId && it.activeUserId == localActiveAccount?.userId
        }?.let { event ->
            event.activeUserId?.let(hintsByUserId::get).orEmpty().firstOrNull {
                it.sourcePackage == event.originPackage && it.isActiveInSource && it.sessionId.isNotBlank() &&
                    it.sessionId != localActiveAccount?.sessionId && it.stateEpoch == event.stateEpoch
            }
        }

        if (highestRemote != null && (newer || tiedOrigin != null)) {
            when (highestRemote.parsedAction) {
                FamilyAuthAction.SIGN_OUT_ALL -> {
                    return FamilyReconcileDecision.ApplyRemoteSignOut(highestRemote)
                }

                FamilyAuthAction.SIGN_IN,
                FamilyAuthAction.SWITCH_ACCOUNT -> {
                    val targetUserId = highestRemote.activeUserId
                    val removeUserId = highestRemote.signedOutUserId?.takeIf { it > 0L && it != targetUserId }
                    if (targetUserId != null && targetUserId > 0L) {
                        val targetSession = tiedOrigin?.sessionId ?: highestRemote.activeSessionId
                        val localTarget = localAccounts.firstOrNull { acc ->
                            acc.userId == targetUserId &&
                                !acc.refreshToken.isNullOrBlank() &&
                                acc.accessToken.isNotBlank() &&
                                !acc.isRefreshExpired() && !acc.refreshRejected && !acc.sessionRevoked &&
                                (targetSession.isBlank() || acc.sessionId == targetSession) &&
                                acc.accessToken !in localInvalidatedTokens
                        }
                        if (localTarget != null) {
                            return FamilyReconcileDecision.SwitchToLocalAccount(
                                targetUserId = targetUserId,
                                snapshot = highestRemote,
                                removeSignedOutUserId = removeUserId,
                            )
                        }
                        val orderedCandidates = prioritizeCandidates(
                            candidates = hintsByUserId[targetUserId].orEmpty().filter {
                                targetSession.isBlank() || it.sessionId == targetSession
                            },
                            preferredOriginPackage = highestRemote.originPackage,
                        )
                        if (orderedCandidates.isNotEmpty()) {
                            val revoked = localAccounts.firstOrNull { it.userId == targetUserId && it.sessionRevoked }
                            if (revoked != null && (highestRemote.parsedAction != FamilyAuthAction.SIGN_IN ||
                                    targetSession.isBlank() || targetSession == revoked.sessionId)
                            ) return FamilyReconcileDecision.NoOp
                            val reason = when {
                                localStatus == SessionAuthStatus.SIGNED_OUT -> FamilyHandoffReason.AUTO_SIGN_IN
                                localActiveAccount?.userId == targetUserId && localStatus.requiresReauth -> FamilyHandoffReason.AUTO_REAUTH_UPGRADE
                                else -> FamilyHandoffReason.AUTO_SWITCH_ACCOUNT
                            }
                            return FamilyReconcileDecision.HandoffAndActivate(
                                targetUserId = targetUserId,
                                candidates = orderedCandidates,
                                adoptedSnapshot = highestRemote.copy(activeSessionId = targetSession),
                                removeSignedOutUserId = removeUserId,
                                reason = reason,
                            )
                        }
                    }
                }

                FamilyAuthAction.NONE -> Unit
            }
        }

        // Same-user self-healing when this app's local token is expired or legacy v1, even if clocks match
        if (newer || tiedOrigin != null) return FamilyReconcileDecision.NoOp
        if (localStatus.requiresReauth) {
            val uid = localActiveAccount?.userId
            if (uid != null && uid > 0L) {
                val candidates = prioritizeCandidates(
                    candidates = hintsByUserId[uid].orEmpty(),
                    preferredOriginPackage = highestRemote?.originPackage.orEmpty(),
                )
                if (candidates.isNotEmpty()) {
                    return FamilyReconcileDecision.HandoffAndActivate(
                        targetUserId = uid,
                        candidates = candidates,
                        adoptedSnapshot = highestRemote?.takeIf {
                            it.activeUserId == uid && FamilyStateOrdering.isAuthoritativelyNewer(it, localState)
                        },
                        reason = FamilyHandoffReason.AUTO_REAUTH_UPGRADE,
                    )
                }
            }
        }

        // Backward-compatible auto-sync when signed out with no v2 mutations yet and only v1 siblings exist
        if (
            localStatus == SessionAuthStatus.SIGNED_OUT &&
            localState.parsedAction == FamilyAuthAction.NONE &&
            !autoSyncSuppressedLegacy
        ) {
            val fallbackHint = legacyOnlyHints.firstOrNull()
                ?: hintsByUserId.values.flatten().firstOrNull()
            if (fallbackHint != null) {
                val candidates = prioritizeCandidates(
                    candidates = hintsByUserId[fallbackHint.userId].orEmpty().ifEmpty { listOf(fallbackHint) },
                    preferredOriginPackage = fallbackHint.sourcePackage,
                )
                return FamilyReconcileDecision.HandoffAndActivate(
                    targetUserId = fallbackHint.userId,
                    candidates = candidates,
                    adoptedSnapshot = null,
                    reason = FamilyHandoffReason.AUTO_SIGN_IN,
                )
            }
        }

        return FamilyReconcileDecision.NoOp
    }

    internal fun prioritizeCandidates(
        candidates: List<FamilySharedAccountHint>,
        preferredOriginPackage: String,
    ): List<FamilySharedAccountHint> = candidates
        .distinctBy { it.sourcePackage }
        .sortedWith(
            compareByDescending<FamilySharedAccountHint> {
                preferredOriginPackage.isNotBlank() && it.sourcePackage == preferredOriginPackage
            }
                .thenByDescending { it.isActiveInSource }
                .thenByDescending { it.stateEpoch }
                .thenByDescending { it.updatedAtMs },
        )
}

/**
 * Unified non-destructive OAuth 2.1 session manager & Microsoft-style Brokered SSO strong-sync
 * coordinator shared across all IGNG official Android apps.
 *
 * Key guarantees:
 * - Preserves each app's exact [VaultStorageConfig] prefs/Keystore alias for seamless in-place upgrades.
 * - Executes OAuth callback token exchange & native family handoff on [appScope] (Application lifetime),
 *   so Compose recomposition or Activity recreation can never cancel an in-flight token exchange.
 * - Strong-sync across the app family: sign-in, account switch, and global sign-out (SLO) propagate
 *   automatically across all verified sibling apps via Lamport-clocked [FamilyAuthStateSnapshot]
 *   reconciliation + FOCI shared server-side `token_family`.
 * - Multi-sibling fallback & bounded retry cooldown (never permanently locks out auto-sync after
 *   a transient error, and tries every sibling app holding the target account).
 * - Multi-account handoff issuer: can mint PKCE S256 handoff codes for any live saved account in
 *   the local vault, not just the currently active account.
 */
class IgngSessionManager(
    context: Context,
    val oauthConfig: OAuthClientConfig,
    vaultConfig: VaultStorageConfig,
    baseOkHttpClient: OkHttpClient? = null,
    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val enrichAccount: (suspend (SavedAccount) -> SavedAccount)? = null,
    private val onSessionInvalidated: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    val sessionStore = SecureSessionStore(appContext, vaultConfig)
    val oauthClient = IgngOAuthClient(oauthConfig, sessionStore, baseOkHttpClient)
    val sessionExpiredNotifier = SessionExpiredNotifier()

    private val invalidatedTokens: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val handledCallbackKeys: MutableSet<String> = Collections.synchronizedSet(linkedSetOf())
    private val autoSyncCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val observedMaxEpoch = AtomicLong(0L)
    private val familySyncMutex = Mutex()
    // Never hold the token writer while calling a sibling: its provider can itself need a refresh.
    private val tokenWriter = Mutex()
    private val syncRequests = Channel<Unit>(Channel.CONFLATED)
    private val _recoveringSession = MutableStateFlow(false)
    val recoveringSession: StateFlow<Boolean> = _recoveringSession.asStateFlow()
    private val sessionStateLock = Any()

    @Volatile
    private var familyAppsFetcher: (suspend () -> ApiResult<CoreFamilyAppsResponseDto>)? = null

    val activeAccount: StateFlow<SavedAccount?> get() = sessionStore.activeAccount
    val accounts: StateFlow<List<SavedAccount>> get() = sessionStore.accounts

    private val _sessionAuthStatus = MutableStateFlow(computeStatus(sessionStore.activeAccountSnapshot()))
    val sessionAuthStatus: StateFlow<SessionAuthStatus> = _sessionAuthStatus.asStateFlow()

    private val _sessionEpoch = MutableStateFlow(0)
    val sessionEpoch: StateFlow<Int> = _sessionEpoch.asStateFlow()

    private val _familyAccounts = MutableStateFlow<List<FamilySharedAccountHint>>(emptyList())
    val familyAccounts: StateFlow<List<FamilySharedAccountHint>> = _familyAccounts.asStateFlow()

    private val _authUiState = MutableStateFlow<AuthUiState>(AuthUiState.Idle)
    val authUiState: StateFlow<AuthUiState> = _authUiState.asStateFlow()

    private val _authEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val authEvents: SharedFlow<String> = _authEvents.asSharedFlow()

    private val _initialFamilySyncDone = MutableStateFlow(false)
    val initialFamilySyncDone: StateFlow<Boolean> = _initialFamilySyncDone.asStateFlow()

    private val _lastFamilySyncDiagnostic = MutableStateFlow<String?>(null)
    val lastFamilySyncDiagnostic: StateFlow<String?> = _lastFamilySyncDiagnostic.asStateFlow()

    init {
        val currentEpoch = IgngFamilyDirectoryStore.readState(appContext).stateEpoch
        observedMaxEpoch.set(currentEpoch)
        if (!sessionStore.vaultUnavailable) syncFamilyDirectory()
        appScope.launch {
            for (request in syncRequests) {
                try {
                    reconcileFamily()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _lastFamilySyncDiagnostic.value = "账号同步暂时不可用，请稍后重试"
                } finally {
                    _initialFamilySyncDone.value = true
                }
            }
        }
        // Activity roots no longer schedule this themselves; recover before the UI decides
        // whether to show a re-auth prompt, including after process recreation while resumed.
        syncRequests.trySend(Unit)
    }

    fun computeStatus(account: SavedAccount?): SessionAuthStatus = when {
        account == null -> SessionAuthStatus.SIGNED_OUT
        account.refreshToken.isNullOrBlank() -> SessionAuthStatus.LEGACY_UPGRADE_REQUIRED
        account.refreshRejected || account.sessionRevoked || account.isRefreshExpired() ||
            account.accessToken in invalidatedTokens -> SessionAuthStatus.EXPIRED
        else -> SessionAuthStatus.ACTIVE
    }

    private fun syncStatus() {
        _sessionAuthStatus.value = computeStatus(sessionStore.activeAccountSnapshot())
        syncFamilyDirectory()
    }

    private fun syncFamilyDirectory() {
        if (sessionStore.vaultUnavailable) return
        val snapshotInvalidated = synchronized(invalidatedTokens) { invalidatedTokens.toSet() }
        runCatching {
            IgngFamilyDirectoryStore.write(
                context = appContext,
                accounts = sessionStore.accountsSnapshot(),
                activeUserId = sessionStore.activeAccountSnapshot()?.userId,
                invalidatedTokens = snapshotInvalidated,
            )
        }
    }

    private fun recordObservedEpoch(epoch: Long) {
        while (true) {
            val prev = observedMaxEpoch.get()
            if (epoch <= prev) return
            if (observedMaxEpoch.compareAndSet(prev, epoch)) return
        }
    }

    private fun publishLocalFamilyAction(
        action: FamilyAuthAction,
        signedOutUserId: Long? = null,
    ) {
        val snapshotInvalidated = synchronized(invalidatedTokens) { invalidatedTokens.toSet() }
        runCatching {
            val snap = IgngFamilyDirectoryStore.publishLocalMutation(
                context = appContext,
                action = action,
                accounts = sessionStore.accountsSnapshot(),
                activeUserId = sessionStore.activeAccountSnapshot()?.userId,
                signedOutUserId = signedOutUserId,
                invalidatedTokens = snapshotInvalidated,
                observedMaxEpoch = observedMaxEpoch.get(),
            )
            recordObservedEpoch(snap.stateEpoch)
        }
    }

    private fun adoptRemoteFamilySnapshot(remote: FamilyAuthStateSnapshot) {
        val snapshotInvalidated = synchronized(invalidatedTokens) { invalidatedTokens.toSet() }
        runCatching {
            val adopted = IgngFamilyDirectoryStore.adoptRemoteState(
                context = appContext,
                remote = remote,
                localAccounts = sessionStore.accountsSnapshot(),
                localActiveUserId = sessionStore.activeAccountSnapshot()?.userId,
                invalidatedTokens = snapshotInvalidated,
            )
            recordObservedEpoch(adopted.stateEpoch)
        }
    }

    fun isActiveSessionInvalidated(): Boolean = _sessionAuthStatus.value.requiresReauth

    fun activeUsableToken(): String? {
        val account = sessionStore.activeAccountSnapshot() ?: return null
        return account.accessToken.takeIf { !computeStatus(account).requiresReauth }
    }

    fun clearAuthError() {
        if (_authUiState.value is AuthUiState.Error) {
            _authUiState.value = AuthUiState.Idle
        }
    }

    /**
     * Binds the anonymous HTTPS fetcher for `GET /api/v1/auth/family-apps` so this app can
     * incrementally refresh first-party family certificate digests without requiring a client update.
     */
    fun bindFamilyAppsRegistryFetcher(
        fetcher: suspend () -> ApiResult<CoreFamilyAppsResponseDto>,
    ) {
        familyAppsFetcher = fetcher
        appScope.launch {
            refreshRemoteFamilyAppsIfStale()
        }
    }

    private suspend fun refreshRemoteFamilyAppsIfStale() {
        val fetcher = familyAppsFetcher ?: return
        if (!IgngFamilyApps.isRemoteRegistryStale(appContext)) return
        runCatching {
            val res = fetcher()
            if (res is ApiResult.Success && res.data.apps.isNotEmpty()) {
                IgngFamilyApps.cacheRemoteSpecs(appContext, res.data.apps)
            }
        }
    }

    /**
     * Binds this app's authenticated Client API v1 transport so [IgngFamilySsoProvider] can serve
     * incoming certificate-verified sibling requests for 60-second PKCE S256 handoff codes.
     *
     * Backward-compatible overload delegating to the multi-account token-override variant.
     */
    fun bindFamilyHandoffIssuer(
        issuer: suspend (CoreFamilyHandoffRequest) -> ApiResult<CoreFamilyHandoffResponse>,
    ) = bindFamilyHandoffIssuerWithOverride { req, _ -> issuer(req) }

    /**
     * Multi-account handoff issuer supporting both the active account (via normal single-flight
     * transport) and any secondary saved account in the local vault (via [tokenOverride] + on-demand
     * refresh rotation if expired).
     */
    fun bindFamilyHandoffIssuerWithOverride(
        issuer: suspend (CoreFamilyHandoffRequest, tokenOverride: String?) -> ApiResult<CoreFamilyHandoffResponse>,
    ) {
        IgngFamilyHandoffHost.register { targetClientId, redirectUri, codeChallenge, expectedUserId ->
            val activeSession = requestSession()
            val active = sessionStore.activeAccountSnapshot()
            val req = CoreFamilyHandoffRequest(
                targetClientId = targetClientId,
                redirectUri = redirectUri,
                codeChallenge = codeChallenge,
                codeChallengeMethod = "S256",
            )

            // Fast path: active account matches requested userId (or no userId specified)
            if (active != null && (expectedUserId == null || expectedUserId <= 0L || active.userId == expectedUserId)) {
                if (active.accessToken != activeSession.accessToken || computeStatus(active) != SessionAuthStatus.ACTIVE) {
                    return@register FamilyHandoffIssueResult.Failed("session_not_active")
                }
                return@register when (val res = issuer(req, null)) {
                    is ApiResult.Success -> {
                        if (!tokenRefresher.isCurrent(activeSession)) {
                            return@register FamilyHandoffIssueResult.Failed("account_changed")
                        }
                        val code = res.data.code.trim()
                        if (code.isBlank()) {
                            FamilyHandoffIssueResult.Failed("empty_handoff_code")
                        } else {
                            FamilyHandoffIssueResult.Issued(
                                code = code,
                                expiresAt = res.data.expiresAt,
                                userId = active.userId,
                                username = active.username,
                            )
                        }
                    }
                    is ApiResult.Failure -> FamilyHandoffIssueResult.Failed(res.error.errorCode ?: "handoff_rejected")
                }
            }

            // Multi-account path: issue handoff for a non-active saved account in the vault
            val targetUid = expectedUserId?.takeIf { it > 0L }
                ?: return@register FamilyHandoffIssueResult.Failed("no_active_account")
            val secondary = sessionStore.accountsSnapshot().firstOrNull { acc ->
                acc.userId == targetUid && computeStatus(acc) == SessionAuthStatus.ACTIVE
            } ?: return@register FamilyHandoffIssueResult.Failed("account_mismatch")

            issueSecondaryAccountHandoff(secondary, req, issuer)
        }
    }

    private sealed interface SecondaryRefreshOutcome {
        data class Ready(val account: SavedAccount) : SecondaryRefreshOutcome
        data object Invalidated : SecondaryRefreshOutcome
        data object TransientFailure : SecondaryRefreshOutcome
    }

    private suspend fun refreshSecondaryAccountLocked(
        account: SavedAccount,
        onlyIfExpiringSoon: Boolean,
    ): SecondaryRefreshOutcome = tokenWriter.withLock {
        val current = sessionStore.accountsSnapshot().firstOrNull { it.userId == account.userId }
            ?: return@withLock SecondaryRefreshOutcome.Invalidated
        if (computeStatus(current) != SessionAuthStatus.ACTIVE) {
            return@withLock SecondaryRefreshOutcome.Invalidated
        }
        // Another concurrent handoff already rotated this secondary account's token.
        if (current.accessToken != account.accessToken) {
            return@withLock SecondaryRefreshOutcome.Ready(current)
        }
        if (onlyIfExpiringSoon && !current.isAccessTokenExpiringSoon()) {
            return@withLock SecondaryRefreshOutcome.Ready(current)
        }
        try {
            val rotated = oauthClient.refreshSession(current)
            if (rotated == null) {
                invalidateRefresh(current)
                return@withLock SecondaryRefreshOutcome.Invalidated
            }
            if (sessionStore.replaceAccountTokens(current, rotated)) {
                synchronized(sessionStateLock) { syncStatus() }
                SecondaryRefreshOutcome.Ready(rotated)
            } else {
                SecondaryRefreshOutcome.TransientFailure
            }
        } catch (error: ApiException) {
            if (isTerminalRefresh(error)) {
                invalidateRefresh(current, revoked = isRevocation(error))
                SecondaryRefreshOutcome.Invalidated
            } else {
                SecondaryRefreshOutcome.TransientFailure
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            SecondaryRefreshOutcome.TransientFailure
        }
    }

    private suspend fun issueSecondaryAccountHandoff(
        account: SavedAccount,
        req: CoreFamilyHandoffRequest,
        issuer: suspend (CoreFamilyHandoffRequest, tokenOverride: String?) -> ApiResult<CoreFamilyHandoffResponse>,
    ): FamilyHandoffIssueResult {
        var effectiveAccount = account
        if (effectiveAccount.isAccessTokenExpiringSoon()) {
            when (val preRefresh = refreshSecondaryAccountLocked(effectiveAccount, onlyIfExpiringSoon = true)) {
                is SecondaryRefreshOutcome.Ready -> effectiveAccount = preRefresh.account
                SecondaryRefreshOutcome.Invalidated -> return FamilyHandoffIssueResult.Failed("session_not_active")
                SecondaryRefreshOutcome.TransientFailure -> {
                    // Proceed with current token attempt or fail transiently without invalidating saved session.
                }
            }
        }
        val firstRes = issuer(req, effectiveAccount.accessToken)
        if (firstRes is ApiResult.Success) {
            val code = firstRes.data.code.trim()
            return if (code.isBlank()) {
                FamilyHandoffIssueResult.Failed("empty_handoff_code")
            } else {
                FamilyHandoffIssueResult.Issued(
                    code = code,
                    expiresAt = firstRes.data.expiresAt,
                    userId = effectiveAccount.userId,
                    username = effectiveAccount.username,
                )
            }
        }
        val firstErr = (firstRes as ApiResult.Failure).error
        if (firstErr.isSessionAuthFailure) {
            when (val refreshOutcome = refreshSecondaryAccountLocked(effectiveAccount, onlyIfExpiringSoon = false)) {
                is SecondaryRefreshOutcome.Ready -> {
                    val rotated = refreshOutcome.account
                    return when (val retry = issuer(req, rotated.accessToken)) {
                        is ApiResult.Success -> {
                            val code = retry.data.code.trim()
                            if (code.isBlank()) {
                                FamilyHandoffIssueResult.Failed("empty_handoff_code")
                            } else {
                                FamilyHandoffIssueResult.Issued(
                                    code = code,
                                    expiresAt = retry.data.expiresAt,
                                    userId = rotated.userId,
                                    username = rotated.username,
                                )
                            }
                        }
                        is ApiResult.Failure -> FamilyHandoffIssueResult.Failed(retry.error.errorCode ?: "handoff_rejected")
                    }
                }
                SecondaryRefreshOutcome.Invalidated -> {
                    return FamilyHandoffIssueResult.Failed(firstErr.errorCode ?: "session_revoked")
                }
                SecondaryRefreshOutcome.TransientFailure -> {
                    return FamilyHandoffIssueResult.Failed("refresh_transient_failure")
                }
            }
        }
        return FamilyHandoffIssueResult.Failed(firstErr.errorCode ?: "handoff_rejected")
    }

    private fun requestSession(): RequestSession = synchronized(sessionStateLock) {
        RequestSession(_sessionEpoch.value, activeUsableToken())
    }

    val tokenRefresher = SingleFlightTokenRefresher(
        currentTokenProvider = ::activeUsableToken,
        sessionProvider = ::requestSession,
        isTokenInvalidated = { invalidatedTokens.contains(it) },
        refreshBlock = { failedAccessToken ->
            tokenWriter.withLock {
                val current = sessionStore.activeAccountSnapshot()?.takeIf { it.accessToken == failedAccessToken }
                    ?: return@withLock TokenRefreshResult.TransientFailure
                try {
                    val rotated = oauthClient.refreshSession(current)
                        ?: return@withLock invalidateRefresh(current)
                    synchronized(sessionStateLock) {
                        if (!sessionStore.replaceAccountTokens(current, rotated)) {
                            return@synchronized TokenRefreshResult.TransientFailure
                        }
                        invalidatedTokens.remove(current.accessToken)
                        syncStatus()
                        TokenRefreshResult.Refreshed(rotated.accessToken)
                    }
                } catch (error: ApiException) {
                    if (isTerminalRefresh(error)) invalidateRefresh(current, revoked = isRevocation(error))
                    else TokenRefreshResult.TransientFailure
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    TokenRefreshResult.TransientFailure
                }
            }
        },
    )

    private fun invalidateRefresh(account: SavedAccount, revoked: Boolean = false): TokenRefreshResult = synchronized(sessionStateLock) {
        if (sessionStore.accountsSnapshot().none { it.userId == account.userId && it.accessToken == account.accessToken }) {
            return@synchronized TokenRefreshResult.TransientFailure
        }
        val isActive = sessionStore.activeAccountSnapshot()?.accessToken == account.accessToken
        if (isActive) _recoveringSession.value = !revoked
        invalidatedTokens.add(account.accessToken)
        val latest = sessionStore.accountsSnapshot().first { it.userId == account.userId }
        try {
            sessionStore.upsertAccount(latest.copy(refreshRejected = true, sessionRevoked = revoked), makeActive = false)
        } catch (_: Exception) {
            _lastFamilySyncDiagnostic.value = "设备凭据保存失败，请检查存储"
            if (isActive) _recoveringSession.value = false
            syncStatus()
            return@synchronized TokenRefreshResult.Invalidated
        }
        syncStatus()
        if (isActive) {
            onSessionInvalidated()
            if (revoked) {
                _lastFamilySyncDiagnostic.value = "设备授权已撤销，请重新验证身份"
                sessionStore.clearPendingOAuth()
            } else {
                syncFamilyAccountsAndAutoSignIn()
            }
        }
        TokenRefreshResult.Invalidated
    }

    fun reportBrowserFailure(message: String) {
        _authUiState.value = AuthUiState.Error(message)
        _lastFamilySyncDiagnostic.value = "浏览器未完成授权，请检查支持的链接设置"
    }

    fun launchLogin(
        context: Context,
        isDark: Boolean = false,
        forceSwitchAccount: Boolean = false,
        extendedSession: Boolean = false,
    ) {
        clearAuthError()
        val account = sessionStore.activeAccountSnapshot()
        try {
            oauthClient.launchLogin(
                context, isDark, forceSwitchAccount || account?.sessionRevoked == true,
                extendedSession, account?.userId?.takeUnless { forceSwitchAccount },
            )
        } catch (_: Exception) {
            reportBrowserFailure("暂时无法发起登录，请检查浏览器与设备解锁状态")
        }
    }

    fun signInSmart(
        context: Context,
        isDark: Boolean = false,
        forceSwitchAccount: Boolean = false,
    ) {
        if (forceSwitchAccount) return launchLogin(context, isDark, true)
        interactiveLogin(context, isDark, null)
    }

    private fun interactiveLogin(context: Context, isDark: Boolean, selected: FamilySharedAccountHint?) {
        val generation = _sessionEpoch.value
        clearAuthError()
        appScope.launch {
            familySyncMutex.withLock {
                if (_sessionEpoch.value != generation || _authUiState.value is AuthUiState.Busy) return@withLock
                if (!sessionStore.retryLoad()) {
                    _authUiState.value = AuthUiState.Error("设备凭据暂时不可用，请解锁设备后重试")
                    return@withLock
                }
                _authUiState.value = AuthUiState.Busy("正在检查设备上的账号…")
                try {
                    val discovery = IgngFamilyAccountDiscovery.discoverFamilyState(appContext)
                    recordObservedEpoch(discovery.maxObservedEpoch)
                    _familyAccounts.value = discovery.orderedHints
                    val local = IgngFamilyDirectoryStore.readState(appContext)
                    val event = FamilyStateOrdering.selectHighest(discovery.remoteSnapshots + local)
                    val active = sessionStore.activeAccountSnapshot()
                    val uid = selected?.userId ?: active?.userId ?: event?.activeUserId
                        ?: discovery.orderedHints.firstOrNull { it.isActiveInSource }?.userId
                    val target = sessionStore.accountsSnapshot().firstOrNull { it.userId == uid }
                    val blocked = target?.sessionRevoked == true || event?.parsedAction == FamilyAuthAction.SIGN_OUT_ALL
                    if (!blocked && uid != null && uid > 0) {
                        val candidates = IgngFamilyReconciler.prioritizeCandidates(
                            discovery.hintsByUserId[uid].orEmpty(),
                            selected?.sourcePackage ?: event?.originPackage.orEmpty(),
                        )
                        val adopt = event?.takeIf {
                            it.activeUserId == uid && FamilyStateOrdering.isAuthoritativelyNewer(it, local)
                        }
                        if (_sessionEpoch.value != generation) return@withLock
                        when (val result = executeNativeFamilyHandoffAcrossCandidates(uid, candidates, adopt)) {
                            is NativeHandoffOutcome.SignedIn -> {
                                _lastFamilySyncDiagnostic.value = "已通过本机官方应用完成授权"
                                _authEvents.tryEmit("已从 ${result.sourceAppName} 同步登录")
                                return@withLock
                            }
                            is NativeHandoffOutcome.ExchangeFailed -> {
                                _authUiState.value = AuthUiState.Error("同步授权未完成，请重试或选择浏览器登录")
                                return@withLock
                            }
                            is NativeHandoffOutcome.Unavailable -> Unit
                        }
                    }
                    if (_sessionEpoch.value != generation) return@withLock
                    withContext(Dispatchers.Main) {
                        if (_sessionEpoch.value == generation) {
                            oauthClient.launchLogin(context, isDark, blocked, expectedUserId = uid)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    reportBrowserFailure("暂时无法发起登录，请检查网络及浏览器")
                } finally {
                    if (_authUiState.value is AuthUiState.Busy) _authUiState.value = AuthUiState.Idle
                }
            }
        }
    }

    fun isMatchingCallback(uri: Uri?): Boolean = oauthClient.isMatchingCallback(uri)

    /**
     * Unified entry point for both `MainActivity.onCreate` and `MainActivity.onNewIntent`.
     * Runs PKCE token exchange on [appScope] so UI recomposition or Activity recreation can never
     * cancel the exchange, and deduplicates duplicate deliveries of the same callback URI.
     */
    fun handleIncomingOAuthCallback(uri: Uri?): Boolean {
        if (!isMatchingCallback(uri)) return false
        val nonNullUri = uri ?: return false
        val dedupeKey = buildCallbackDedupeKey(nonNullUri)
        if (dedupeKey != null) {
            val added = synchronized(handledCallbackKeys) {
                if (handledCallbackKeys.contains(dedupeKey)) {
                    false
                } else {
                    if (handledCallbackKeys.size >= 32) {
                        handledCallbackKeys.iterator().let { it.next(); it.remove() }
                    }
                    handledCallbackKeys.add(dedupeKey)
                }
            }
            if (!added) return true
        }

        appScope.launch {
            _authUiState.value = AuthUiState.Busy("正在完成安全授权…")
            val result = try {
                handleCallbackUri(nonNullUri, enrichAccount)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                OAuthCallbackResult.Error("无法保存授权，请检查设备存储与解锁状态")
            }
            when (result) {
                is OAuthCallbackResult.Success -> {
                    _authUiState.value = AuthUiState.Idle
                    _authEvents.tryEmit("欢迎回来，${result.account.displayName}")
                }
                is OAuthCallbackResult.Error -> {
                    _authUiState.value = AuthUiState.Error(result.message)
                }
                OAuthCallbackResult.Ignored -> {
                    _authUiState.value = AuthUiState.Idle
                }
            }
        }
        return true
    }

    suspend fun handleCallbackUri(
        uri: Uri?,
        enrichAccount: (suspend (SavedAccount) -> SavedAccount)? = this.enrichAccount,
    ): OAuthCallbackResult {
        val generation = _sessionEpoch.value
        return familySyncMutex.withLock {
            tokenWriter.withLock exchange@{
                val result = oauthClient.handleCallbackUri(uri)
                if (result is OAuthCallbackResult.Success) {
                    synchronized(sessionStateLock) {
                        if (_sessionEpoch.value != generation) return@synchronized
                        saveAndActivateAccount(result.account)
                        enrichAfterCommit(result.account, enrichAccount)
                    }
                    if (sessionStore.currentAccessToken() != result.account.accessToken) {
                        return@exchange OAuthCallbackResult.Error("当前会话已切换，请重新登录")
                    }
                }
                result
            }
        }
    }

    /**
     * Explicit user-initiated 1-tap family sync: tries browser-free native PKCE handoff across all
     * verified sibling apps holding [hint.userId] first, and falls back to silent Custom Tabs OAuth
     * if no sibling could complete handoff.
     */
    fun signInWithFamilyAccount(
        context: Context,
        hint: FamilySharedAccountHint,
        isDark: Boolean = false,
    ) {
        interactiveLogin(context, isDark, hint)
    }

    /**
     * Probes all verified sibling IGNG apps concurrently and reconciles local session state against
     * the highest authoritative [FamilyAuthStateSnapshot]:
     * - Auto sign-in when a sibling signed in
     * - Auto switch account when a sibling switched accounts
     * - Auto global sign-out (SLO) when a sibling logged out
     * - Auto self-heal when local session is expired or legacy v1
     *
     * @param forceRetry clears the cooldown for a deliberate user retry.
     */
    fun syncFamilyAccountsAndAutoSignIn(forceRetry: Boolean = false) {
        if (forceRetry) {
            autoSyncCooldownUntilMs.clear()
        }
        syncRequests.trySend(Unit)
    }

    private suspend fun reconcileFamily() {
        familySyncMutex.withLock {
            try {
                if (!sessionStore.retryLoad()) {
                    _lastFamilySyncDiagnostic.value = "设备凭据暂时不可用，请解锁设备后重试"
                    return@withLock
                }
                synchronized(sessionStateLock) { syncStatus() }
                val discovery = IgngFamilyAccountDiscovery.discoverFamilyState(appContext)
                recordObservedEpoch(discovery.maxObservedEpoch)
                _familyAccounts.value = discovery.orderedHints

                if (_authUiState.value is AuthUiState.Busy) return@withLock

                val localState = IgngFamilyDirectoryStore.readState(appContext)
                val active = sessionStore.activeAccountSnapshot()
                val allLocal = sessionStore.accountsSnapshot()
                val status = computeStatus(active)
                val snapshotInvalidated = synchronized(invalidatedTokens) { invalidatedTokens.toSet() }

                val decision = IgngFamilyReconciler.decide(
                    localState = localState,
                    localActiveAccount = active,
                    localAccounts = allLocal,
                    localStatus = status,
                    localInvalidatedTokens = snapshotInvalidated,
                    remoteSnapshots = discovery.remoteSnapshots,
                    hintsByUserId = discovery.hintsByUserId,
                    legacyOnlyHints = discovery.legacyOnlyHints,
                    autoSyncSuppressedLegacy = sessionStore.isAutoFamilySsoSuppressed(),
                )

                when (decision) {
                    FamilyReconcileDecision.NoOp -> {
                        _lastFamilySyncDiagnostic.value = when {
                            active?.sessionRevoked == true -> "设备授权已撤销，请重新验证身份"
                            status.requiresReauth -> "未找到同账号的有效授权"
                            active == null -> "本机未登录"
                            else -> "本机已登录，已检查其他官方应用"
                        }
                    }

                    is FamilyReconcileDecision.ApplyRemoteSignOut -> {
                        val changed = applyRemoteSignOutLocally(decision.snapshot)
                        _lastFamilySyncDiagnostic.value = null
                        if (changed) {
                            val srcName = decision.snapshot.originAppName.ifBlank { "IGNG 家族应用" }
                            _authEvents.tryEmit("已随 $srcName 同步退出登录")
                        }
                    }

                    is FamilyReconcileDecision.SwitchToLocalAccount -> {
                        val switched = applyRemoteSwitchLocally(
                            targetUserId = decision.targetUserId,
                            snapshot = decision.snapshot,
                            removeSignedOutUserId = decision.removeSignedOutUserId,
                        )
                        _lastFamilySyncDiagnostic.value = null
                        if (switched != null) {
                            val srcName = decision.snapshot.originAppName.ifBlank { "IGNG 家族应用" }
                            _authEvents.tryEmit("已随 $srcName 自动切换账号：${switched.displayName}")
                        }
                    }

                    is FamilyReconcileDecision.HandoffAndActivate -> {
                        // If remote sibling explicitly signed out our current user before switching,
                        // drop the revoked account immediately so we don't keep sending dead tokens.
                        decision.removeSignedOutUserId?.let { signedOutUid ->
                            removeAccountSilentlyIfPresent(signedOutUid)
                        }

                        val cooldownKey = buildAutoSyncCooldownKey(decision)
                        val nowMs = System.currentTimeMillis()
                        if (isInCooldown(cooldownKey, nowMs)) {
                            return@withLock
                        }

                        when (
                            val outcome = executeNativeFamilyHandoffAcrossCandidates(
                                targetUserId = decision.targetUserId,
                                candidates = decision.candidates,
                                adoptedSnapshot = decision.adoptedSnapshot,
                            )
                        ) {
                            is NativeHandoffOutcome.SignedIn -> {
                                autoSyncCooldownUntilMs.remove(cooldownKey)
                                _lastFamilySyncDiagnostic.value = null
                                val actionLabel = when (decision.reason) {
                                    FamilyHandoffReason.AUTO_REAUTH_UPGRADE -> "同步更新授权"
                                    FamilyHandoffReason.AUTO_SWITCH_ACCOUNT -> "自动切换账号"
                                    FamilyHandoffReason.AUTO_SIGN_IN -> "自动同步登录"
                                }
                                _authEvents.tryEmit("已随 ${outcome.sourceAppName} $actionLabel：${outcome.account.displayName}")
                            }
                            is NativeHandoffOutcome.Unavailable -> {
                                autoSyncCooldownUntilMs[cooldownKey] = nowMs + AUTO_SYNC_RETRY_COOLDOWN_MS
                                _lastFamilySyncDiagnostic.value = "其他应用暂时无法提供授权"
                            }
                            is NativeHandoffOutcome.ExchangeFailed -> {
                                autoSyncCooldownUntilMs[cooldownKey] = nowMs + AUTO_SYNC_RETRY_COOLDOWN_MS
                                _lastFamilySyncDiagnostic.value = "授权交换未完成，请稍后重试"
                            }
                        }
                    }
                }
            } finally {
                _recoveringSession.value = false
            }
        }
    }

    private fun buildAutoSyncCooldownKey(decision: FamilyReconcileDecision.HandoffAndActivate): String =
        "${decision.adoptedSnapshot?.stateId.orEmpty()}|${decision.targetUserId}|${decision.reason.name}"

    private fun isInCooldown(key: String, nowMs: Long): Boolean {
        val until = autoSyncCooldownUntilMs[key] ?: return false
        return nowMs < until
    }

    private fun applyRemoteSignOutLocally(snapshot: FamilyAuthStateSnapshot): Boolean = synchronized(sessionStateLock) {
        sessionStore.clearPendingOAuth()
        val hadActive = sessionStore.activeAccountSnapshot() != null
        val signedOutUid = snapshot.signedOutUserId
        if (signedOutUid != null && signedOutUid > 0L) {
            sessionStore.accountsSnapshot()
                .firstOrNull { it.userId == signedOutUid }
                ?.accessToken
                ?.let { invalidatedTokens.remove(it) }
            sessionStore.removeAccount(signedOutUid)
            // Strong sync SIGN_OUT_ALL guarantees active session is cleared even if secondary stale records existed
            if (sessionStore.activeAccountSnapshot() != null) {
                sessionStore.clearAllAccounts()
            }
        } else {
            sessionStore.accountsSnapshot().forEach { invalidatedTokens.remove(it.accessToken) }
            sessionStore.clearAllAccounts()
        }
        autoSyncCooldownUntilMs.clear()
        sessionStore.setAutoFamilySsoSuppressed(true)
        _sessionAuthStatus.value = computeStatus(sessionStore.activeAccountSnapshot())
        adoptRemoteFamilySnapshot(snapshot)
        if (hadActive) {
            _sessionEpoch.value += 1
        }
        hadActive
    }

    private fun applyRemoteSwitchLocally(
        targetUserId: Long,
        snapshot: FamilyAuthStateSnapshot,
        removeSignedOutUserId: Long?,
    ): SavedAccount? = synchronized(sessionStateLock) {
        if (removeSignedOutUserId != null && removeSignedOutUserId != targetUserId) {
            sessionStore.accountsSnapshot()
                .firstOrNull { it.userId == removeSignedOutUserId }
                ?.accessToken
                ?.let { invalidatedTokens.remove(it) }
            sessionStore.removeAccount(removeSignedOutUserId)
        }
        val previousActiveUid = sessionStore.activeAccountSnapshot()?.userId
        val target = sessionStore.switchAccount(targetUserId) ?: return null
        invalidatedTokens.remove(target.accessToken)
        autoSyncCooldownUntilMs.clear()
        sessionStore.setAutoFamilySsoSuppressed(false)
        _sessionAuthStatus.value = computeStatus(sessionStore.activeAccountSnapshot())
        adoptRemoteFamilySnapshot(snapshot)
        if (previousActiveUid != target.userId) {
            _sessionEpoch.value += 1
            target
        } else {
            null
        }
    }

    private fun removeAccountSilentlyIfPresent(userId: Long): Unit = synchronized(sessionStateLock) {
        val existing = sessionStore.accountsSnapshot().firstOrNull { it.userId == userId } ?: return
        invalidatedTokens.remove(existing.accessToken)
        val wasActive = sessionStore.activeAccountSnapshot()?.userId == userId
        sessionStore.removeAccount(userId)
        syncStatus()
        if (wasActive) {
            _sessionEpoch.value += 1
        }
    }

    private sealed interface NativeHandoffOutcome {
        data class SignedIn(
            val account: SavedAccount,
            val sourceAppName: String,
        ) : NativeHandoffOutcome

        data class Unavailable(val reason: String) : NativeHandoffOutcome
        data class ExchangeFailed(val message: String) : NativeHandoffOutcome
    }

    private suspend fun executeNativeFamilyHandoffAcrossCandidates(
        targetUserId: Long,
        candidates: List<FamilySharedAccountHint>,
        adoptedSnapshot: FamilyAuthStateSnapshot?,
    ): NativeHandoffOutcome {
        if (candidates.isEmpty()) return NativeHandoffOutcome.Unavailable("no_sibling_candidates")
        val generation = _sessionEpoch.value
        val reasons = mutableListOf<String>()
        var lastExchangeError: String? = null

        for (hint in candidates) {
            if (_sessionEpoch.value != generation) return NativeHandoffOutcome.ExchangeFailed("账号已切换")
            when (val res = executeSingleSiblingHandoff(targetUserId, hint, adoptedSnapshot)) {
                is NativeHandoffOutcome.SignedIn -> return res
                is NativeHandoffOutcome.Unavailable -> reasons += "${hint.sourcePackage}:${res.reason}"
                is NativeHandoffOutcome.ExchangeFailed -> {
                    lastExchangeError = res.message
                    reasons += "${hint.sourcePackage}:exchange_failed"
                }
            }
        }
        return if (lastExchangeError != null) {
            NativeHandoffOutcome.ExchangeFailed(lastExchangeError)
        } else {
            NativeHandoffOutcome.Unavailable(reasons.joinToString(","))
        }
    }

    private suspend fun executeSingleSiblingHandoff(
        targetUserId: Long,
        hint: FamilySharedAccountHint,
        adoptedSnapshot: FamilyAuthStateSnapshot?,
    ): NativeHandoffOutcome {
        // The verified sibling IPC exchanges its code directly. Continue to
        // use the compiled family audience understood by installed siblings.
        val familyRedirectUri = IgngFamilyApps.loadSpecs(appContext)[appContext.packageName]
            ?.takeIf { it.clientId == oauthConfig.clientId }
            ?.redirectUri?.takeIf { it.isNotBlank() }
            ?: return NativeHandoffOutcome.Unavailable("target_registry_unavailable")
        val session = requestSession()
        val pkce = PkceGenerator.generate()
        val detailed = IgngFamilyAccountDiscovery.requestSiblingHandoffDetailed(
            context = appContext,
            sourcePackage = hint.sourcePackage,
            targetClientId = oauthConfig.clientId,
            redirectUri = familyRedirectUri,
            codeChallenge = pkce.challenge,
            expectedUserId = targetUserId,
        )
        val grant = detailed.grant
            ?: return NativeHandoffOutcome.Unavailable(detailed.errorReason ?: "handoff_unavailable")

        return try {
            tokenWriter.withLock {
                if (!tokenRefresher.isCurrent(session)) {
                    return@withLock NativeHandoffOutcome.ExchangeFailed("账号已切换")
                }
                val account = oauthClient.exchangeAuthorizationCode(
                    code = grant.code,
                    codeVerifier = pkce.verifier,
                    redirectUri = familyRedirectUri,
                )
                if (account.userId != targetUserId ||
                    (hint.sessionId.isNotBlank() && account.sessionId != hint.sessionId)
                ) {
                    return@withLock NativeHandoffOutcome.ExchangeFailed("跨应用授权会话不一致")
                }
                synchronized(sessionStateLock) {
                    if (!tokenRefresher.isCurrent(session)) {
                        return@synchronized NativeHandoffOutcome.ExchangeFailed("当前账号已切换，请重新操作")
                    }
                    saveAndActivateAccount(account, publishFamilyMutation = adoptedSnapshot == null)
                    if (adoptedSnapshot != null) adoptRemoteFamilySnapshot(adoptedSnapshot)
                    enrichAfterCommit(account, enrichAccount)
                    NativeHandoffOutcome.SignedIn(account, hint.sourceAppName)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            NativeHandoffOutcome.ExchangeFailed(t.message ?: "跨应用授权交换失败，请稍后重试")
        }
    }

    // Fetching a profile must never delay persistence of a newly issued token chain or
    // recursively enter the writer lock through an authenticated HTTP request.
    private fun enrichAfterCommit(
        base: SavedAccount,
        enrich: (suspend (SavedAccount) -> SavedAccount)?,
    ) {
        if (enrich == null) return
        val epoch = _sessionEpoch.value
        appScope.launch {
            try {
                val profile = enrich(base)
                if (profile.userId == base.userId) {
                    updateActiveProfile(profile.username, profile.nickname, profile.avatarUrl,
                        profile.adminRoleWire, base.userId, epoch)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Optional profile hydration. The issued account is already usable.
            }
        }
    }

    fun saveAndActivateAccount(
        account: SavedAccount,
        bumpEpoch: Boolean = true,
        publishFamilyMutation: Boolean = bumpEpoch,
    ): Unit = synchronized(sessionStateLock) {
        if (!bumpEpoch) {
            if (sessionStore.activeAccountSnapshot()?.userId == account.userId) {
                updateActiveProfile(account.username, account.nickname, account.avatarUrl, account.adminRoleWire)
            }
            return@synchronized
        }
        invalidatedTokens.remove(account.accessToken)
        autoSyncCooldownUntilMs.clear()
        sessionStore.upsertAccount(account, makeActive = true)
        sessionStore.clearPendingOAuth()
        sessionStore.setAutoFamilySsoSuppressed(false)
        syncStatus()
        if (publishFamilyMutation) {
            publishLocalFamilyAction(FamilyAuthAction.SIGN_IN)
        }
        _sessionEpoch.value += 1
    }

    fun updateActiveProfile(
        username: String? = null,
        nickname: String? = null,
        avatarUrl: String? = null,
        adminRoleWire: String? = null,
        expectedUserId: Long? = null,
        expectedSessionEpoch: Int? = null,
    ): Unit = synchronized(sessionStateLock) {
        val current = sessionStore.activeAccountSnapshot() ?: return
        if (expectedUserId != null && current.userId != expectedUserId) return
        if (expectedSessionEpoch != null && _sessionEpoch.value != expectedSessionEpoch) return
        val updated = current.copy(
            username = username?.takeIf { it.isNotBlank() } ?: current.username,
            nickname = nickname?.takeIf { it.isNotBlank() } ?: current.nickname,
            avatarUrl = avatarUrl ?: current.avatarUrl,
            adminRoleWire = adminRoleWire ?: current.adminRoleWire,
        )
        if (updated != current) {
            sessionStore.upsertAccount(updated, makeActive = true)
            syncStatus()
        }
    }

    fun switchAccount(userId: Long): SavedAccount? = synchronized(sessionStateLock) {
        val target = sessionStore.switchAccount(userId) ?: return null
        sessionStore.clearPendingOAuth()
        autoSyncCooldownUntilMs.clear()
        sessionStore.setAutoFamilySsoSuppressed(false)
        syncStatus()
        publishLocalFamilyAction(FamilyAuthAction.SWITCH_ACCOUNT)
        _sessionEpoch.value += 1
        return target
    }

    fun removeAccount(userId: Long): Unit = synchronized(sessionStateLock) {
        sessionStore.accountsSnapshot()
            .firstOrNull { it.userId == userId }
            ?.accessToken
            ?.let { invalidatedTokens.remove(it) }
        val wasActive = sessionStore.activeAccountSnapshot()?.userId == userId
        sessionStore.removeAccount(userId)
        autoSyncCooldownUntilMs.clear()
        syncStatus()
        if (wasActive) {
            val nextActive = sessionStore.activeAccountSnapshot()
            publishLocalFamilyAction(
                action = if (nextActive == null) FamilyAuthAction.SIGN_OUT_ALL else FamilyAuthAction.SWITCH_ACCOUNT,
                signedOutUserId = userId,
            )
            _sessionEpoch.value += 1
        }
    }

    /**
     * Strong-sync global sign-out (SLO):
     * 1. Revokes the FOCI shared server device session (`POST /api/v1/auth/logout`), which
     *    atomically revokes all first-party sibling tokens attached to the same `token_family`.
     * 2. Publishes SIGN_OUT_ALL without selecting a secondary account on this device.
     */
    suspend fun logoutActive(expectedUserId: Long? = null): Boolean {
        val account = synchronized(sessionStateLock) {
            val signedOut = sessionStore.activeAccountSnapshot() ?: return true
            if (expectedUserId != null && signedOut.userId != expectedUserId) return true
            invalidatedTokens.remove(signedOut.accessToken)
            sessionStore.clearPendingOAuth()
            sessionStore.clearAllAccounts()
            autoSyncCooldownUntilMs.clear()
            sessionStore.setAutoFamilySsoSuppressed(true)
            syncStatus()
            publishLocalFamilyAction(FamilyAuthAction.SIGN_OUT_ALL, signedOut.userId)
            _sessionEpoch.value += 1
            signedOut
        }
        return oauthClient.logout(account.accessToken, account.refreshToken)
    }

    /**
     * Queries verified sibling IGNG apps on this device for signed-in accounts.
     */
    suspend fun refreshFamilyAccounts() {
        val discovery = IgngFamilyAccountDiscovery.discoverFamilyState(appContext)
        recordObservedEpoch(discovery.maxObservedEpoch)
        _familyAccounts.value = discovery.orderedHints
    }

    companion object {
        internal const val AUTO_SYNC_RETRY_COOLDOWN_MS = 15_000L

        internal fun isTerminalRefresh(error: ApiException): Boolean =
            error.statusCode in setOf(400, 401, 403) &&
                error.errorCode in setOf("invalid_grant", "oauth.reauthorize", "oauth.session_revoked", "oauth.account_mismatch")

        internal fun isRevocation(error: ApiException): Boolean =
            error.errorCode == "oauth.session_revoked" || error.errorCode == "oauth.account_mismatch"

        internal fun buildCallbackDedupeKey(uri: Uri): String? {
            val state = uri.getQueryParameter("state").orEmpty()
            val code = uri.getQueryParameter("code").orEmpty()
            val error = uri.getQueryParameter("error").orEmpty()
            if (state.isBlank() && code.isBlank() && error.isBlank()) return null
            return "$state|$code|$error"
        }

        /**
         * Legacy pure selection policy preserved for unit-test & v1 fallback compatibility.
         */
        internal fun selectAutoSyncCandidate(
            activeAccount: SavedAccount?,
            status: SessionAuthStatus,
            siblings: List<FamilySharedAccountHint>,
            autoSyncSuppressed: Boolean,
        ): FamilySharedAccountHint? {
            if (siblings.isEmpty()) return null
            return when (status) {
                SessionAuthStatus.ACTIVE -> null
                SessionAuthStatus.LEGACY_UPGRADE_REQUIRED,
                SessionAuthStatus.EXPIRED -> {
                    val uid = activeAccount?.userId ?: return null
                    siblings.firstOrNull { it.userId == uid }
                }
                SessionAuthStatus.SIGNED_OUT -> {
                    if (autoSyncSuppressed) null else siblings.firstOrNull()
                }
            }
        }
    }
}
