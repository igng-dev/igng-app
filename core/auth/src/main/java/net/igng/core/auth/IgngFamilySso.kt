package net.igng.core.auth

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import net.igng.core.model.CoreFamilyAppSpecDto
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.network.IgngJson

@Serializable
internal data class PublicAccountDirectoryEntry(
    val userId: Long,
    val username: String,
    val nickname: String = "",
    val avatarUrl: String? = null,
    val isActive: Boolean = false,
    val sessionId: String = "",
)

/**
 * Authoritative mutation type recorded in [FamilyAuthStateSnapshot] for strong-sync Brokered SSO
 * reconciliation across all official IGNG Android apps on the same device.
 */
enum class FamilyAuthAction {
    NONE,
    SIGN_IN,
    SWITCH_ACCOUNT,
    SIGN_OUT_ALL,
}

/**
 * Token-free authoritative family account state snapshot persisted locally by each IGNG app
 * and exchanged over certificate-pinned ContentProvider IPC (`METHOD_GET_FAMILY_STATE`).
 *
 * Uses a strictly monotonic Lamport logical clock ([stateEpoch]) plus wall-clock tie-breaker
 * ([updatedAtMs]) and mutation UUID ([stateId]) so every app converges deterministically on
 * sign-in, account switch, and global single logout (SLO) without echo loops.
 */
@Serializable
internal data class FamilyAuthStateSnapshot(
    val version: Int = 2,
    val stateEpoch: Long = 0L,
    val updatedAtMs: Long = 0L,
    val action: String = FamilyAuthAction.NONE.name,
    val activeUserId: Long? = null,
    val signedOutUserId: Long? = null,
    val activeSessionId: String = "",
    val originPackage: String = "",
    val originAppName: String = "",
    val stateId: String = "",
    val accounts: List<PublicAccountDirectoryEntry> = emptyList(),
) {
    val parsedAction: FamilyAuthAction
        get() = FamilyAuthAction.entries.firstOrNull { it.name == action } ?: FamilyAuthAction.NONE
}

internal object FamilyStateOrdering {
    /**
     * Strict total order determining whether [candidate] represents an authoritative family
     * mutation strictly newer than [baseline].
     */
    fun isAuthoritativelyNewer(
        candidate: FamilyAuthStateSnapshot,
        baseline: FamilyAuthStateSnapshot,
    ): Boolean {
        if (candidate.parsedAction == FamilyAuthAction.NONE) return false
        if (candidate.stateId.isNotBlank() && candidate.stateId == baseline.stateId) return false
        if (baseline.parsedAction == FamilyAuthAction.NONE) return true
        if (candidate.stateEpoch != baseline.stateEpoch) {
            return candidate.stateEpoch > baseline.stateEpoch
        }
        if (candidate.updatedAtMs != baseline.updatedAtMs) {
            return candidate.updatedAtMs > baseline.updatedAtMs
        }
        return candidate.stateId > baseline.stateId
    }

    fun selectHighest(snapshots: List<FamilyAuthStateSnapshot>): FamilyAuthStateSnapshot? {
        var best: FamilyAuthStateSnapshot? = null
        for (snap in snapshots) {
            if (snap.parsedAction == FamilyAuthAction.NONE) continue
            if (best == null || isAuthoritativelyNewer(snap, best)) {
                best = snap
            }
        }
        return best
    }
}

/**
 * Metadata describing an official IGNG first-party Android package loaded from compiled-in XML
 * resources and merged with HTTPS-refreshed entries from `GET /api/v1/auth/family-apps`.
 */
data class FamilyAppSpec(
    val packageName: String,
    val displayName: String,
    val clientId: String = "",
    val redirectUri: String = "",
    val releaseCertSha256: String = "",
    val releaseCertSha256s: Set<String> = releaseCertSha256.takeIf { it.isNotBlank() }?.let(::setOf).orEmpty(),
) {
    val allTrustedReleaseSha256s: Set<String>
        get() = buildSet {
            if (releaseCertSha256.isNotBlank()) add(IgngFamilyApps.normalizeFingerprint(releaseCertSha256))
            releaseCertSha256s.forEach { raw ->
                val norm = IgngFamilyApps.normalizeFingerprint(raw)
                if (norm.isNotBlank()) add(norm)
            }
        }
}

/**
 * Result returned by the sibling app's in-process handoff delegate after requesting a
 * short-lived PKCE S256 handoff code from `POST /api/v1/auth/family-handoff`.
 */
sealed interface FamilyHandoffIssueResult {
    data class Issued(
        val code: String,
        val expiresAt: String,
        val userId: Long,
        val username: String,
    ) : FamilyHandoffIssueResult

    data class Failed(val reason: String) : FamilyHandoffIssueResult
}

fun interface IgngFamilyHandoffDelegate {
    suspend fun issueHandoffCode(
        targetClientId: String,
        redirectUri: String,
        codeChallenge: String,
        expectedUserId: Long?,
    ): FamilyHandoffIssueResult
}

/**
 * Process-local bridge connecting [IgngSessionManager] (initialized in `Application.onCreate`)
 * with [IgngFamilySsoProvider] so incoming verified sibling IPC calls can mint 60-second
 * PKCE S256 handoff codes using this app's live OAuth 2.1 transport (with single-flight 401 refresh).
 */
object IgngFamilyHandoffHost {
    @Volatile
    private var delegate: IgngFamilyHandoffDelegate? = null

    fun register(delegate: IgngFamilyHandoffDelegate) {
        this.delegate = delegate
    }

    internal fun current(): IgngFamilyHandoffDelegate? = delegate
}

/**
 * Short-lived authorization code grant received from a verified sibling IGNG app.
 */
data class FamilyHandoffGrant(
    val code: String,
    val expiresAt: String,
    val userId: Long,
    val username: String,
)

/**
 * Aggregated result of probing all verified sibling IGNG apps on the current device.
 */
internal data class FamilyDiscoveryResult(
    val remoteSnapshots: List<FamilyAuthStateSnapshot>,
    val hintsByUserId: Map<Long, List<FamilySharedAccountHint>>,
    val orderedHints: List<FamilySharedAccountHint>,
    val legacyOnlyHints: List<FamilySharedAccountHint>,
    val maxObservedEpoch: Long,
)

/**
 * Registry of official first-party IGNG Android packages allowed to exchange token-free family
 * state snapshots and perform certificate-pinned PKCE handoff.
 *
 * Merges compiled-in Android XML resources (`R.array.igng_family_app_entries`) with optional
 * HTTPS-refreshed entries from `GET /api/v1/auth/family-apps` so `:core:auth` Kotlin sources stay
 * 100% domain-agnostic while allowing future official IGNG apps to join without forcing older
 * APKs to ship an update first.
 */
object IgngFamilyApps {
    private const val REGISTRY_PREFS = "igng_family_apps_registry_v1"
    private const val KEY_REMOTE_APPS_JSON = "remote_apps_json"
    private const val KEY_REMOTE_FETCHED_AT_MS = "remote_fetched_at_ms"
    private const val REMOTE_TTL_MS = 12L * 60L * 60L * 1000L
    private val SHA256_RE = Regex("^[0-9a-f]{64}$")

    internal fun parseEntry(raw: String): FamilyAppSpec? {
        val parts = raw.split('|')
        val pkg = parts.getOrNull(0)?.trim().orEmpty()
        if (pkg.isEmpty()) return null
        val label = parts.getOrNull(1)?.trim().orEmpty().ifEmpty { "IGNG 应用" }
        val clientId = parts.getOrNull(2)?.trim().orEmpty()
        val redirectUri = parts.getOrNull(3)?.trim().orEmpty()
        val digests = parts.getOrNull(4).orEmpty()
            .split(',', ';')
            .map(::normalizeFingerprint)
            .filter { it.isNotEmpty() }
            .toSet()
        val primary = digests.firstOrNull().orEmpty()
        return FamilyAppSpec(
            packageName = pkg,
            displayName = label,
            clientId = clientId,
            redirectUri = redirectUri,
            releaseCertSha256 = primary,
            releaseCertSha256s = digests,
        )
    }

    internal fun normalizeFingerprint(raw: String): String =
        raw.replace(":", "").replace(" ", "").trim().lowercase()

    internal fun mergeSpecs(
        staticSpecs: Map<String, FamilyAppSpec>,
        remoteDtos: List<CoreFamilyAppSpecDto>,
    ): Map<String, FamilyAppSpec> {
        val merged = linkedMapOf<String, FamilyAppSpec>()
        merged.putAll(staticSpecs)
        for (dto in remoteDtos) {
            val pkg = dto.packageName.trim()
            val clientId = dto.clientId.trim()
            val redirectUri = dto.redirectUri.trim()
            if (pkg.isEmpty() || clientId.isEmpty() || redirectUri.isEmpty()) continue
            val remoteDigests = buildSet {
                normalizeFingerprint(dto.releaseCertSha256).takeIf { SHA256_RE.matches(it) }?.let(::add)
                dto.releaseCertSha256s.forEach { item ->
                    normalizeFingerprint(item).takeIf { SHA256_RE.matches(it) }?.let(::add)
                }
            }
            if (remoteDigests.isEmpty()) continue
            val existing = merged[pkg]
            if (existing != null) {
                // Keep compiled-in pinned digest immutable while allowing additive key rotation digests.
                val combinedDigests = existing.allTrustedReleaseSha256s + remoteDigests
                merged[pkg] = existing.copy(
                    displayName = existing.displayName.ifBlank { dto.displayName.trim().ifEmpty { "IGNG 应用" } },
                    releaseCertSha256 = existing.releaseCertSha256.ifBlank { combinedDigests.first() },
                    releaseCertSha256s = combinedDigests,
                )
            } else {
                merged[pkg] = FamilyAppSpec(
                    packageName = pkg,
                    displayName = dto.displayName.trim().ifEmpty { "IGNG 应用" },
                    clientId = clientId,
                    redirectUri = redirectUri,
                    releaseCertSha256 = remoteDigests.first(),
                    releaseCertSha256s = remoteDigests,
                )
            }
        }
        return merged
    }

    fun isRemoteRegistryStale(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val fetchedAt = context.applicationContext
            .getSharedPreferences(REGISTRY_PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_REMOTE_FETCHED_AT_MS, 0L)
        return fetchedAt <= 0L || (nowMs - fetchedAt) >= REMOTE_TTL_MS
    }

    fun cacheRemoteSpecs(
        context: Context,
        remoteDtos: List<CoreFamilyAppSpecDto>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (remoteDtos.isEmpty()) return
        runCatching {
            val encoded = IgngJson.instance.encodeToString(
                ListSerializer(CoreFamilyAppSpecDto.serializer()),
                remoteDtos,
            )
            context.applicationContext
                .getSharedPreferences(REGISTRY_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_REMOTE_APPS_JSON, encoded)
                .putLong(KEY_REMOTE_FETCHED_AT_MS, nowMs)
                .apply()
        }
    }

    internal fun readCachedRemoteSpecs(context: Context): List<CoreFamilyAppSpecDto> {
        val raw = context.applicationContext
            .getSharedPreferences(REGISTRY_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_REMOTE_APPS_JSON, null)
            ?: return emptyList()
        return runCatching {
            IgngJson.instance.decodeFromString(
                ListSerializer(CoreFamilyAppSpecDto.serializer()),
                raw,
            )
        }.getOrDefault(emptyList())
    }

    fun loadSpecs(context: Context): Map<String, FamilyAppSpec> = runCatching {
        val appCtx = context.applicationContext
        val staticSpecs = appCtx.resources
            .getStringArray(R.array.igng_family_app_entries)
            .mapNotNull(::parseEntry)
            .associateBy { it.packageName }
        val remote = readCachedRemoteSpecs(appCtx)
        if (remote.isEmpty()) staticSpecs else mergeSpecs(staticSpecs, remote)
    }.getOrDefault(emptyMap())

    fun loadKnownPackages(context: Context): Map<String, String> =
        loadSpecs(context).mapValues { it.value.displayName }

    fun appNameFor(context: Context, packageName: String): String =
        loadSpecs(context)[packageName]?.displayName ?: "IGNG 应用"

    fun authorityFor(packageName: String): String = "$packageName.igng.family.sso"

    fun accountsUriFor(packageName: String): Uri =
        Uri.parse("content://${authorityFor(packageName)}/accounts")
}

/**
 * Bidirectional APK signing-certificate verifier for IGNG family cross-app IPC.
 *
 * Trust rule:
 * - Production builds: sibling package MUST match one of its pinned `releaseCertSha256s` from
 *   `igng_family_app_entries` or the HTTPS-fetched `GET /api/v1/auth/family-apps` registry.
 * - Local debug builds: when BOTH apps are marked `FLAG_DEBUGGABLE` and signed with the exact
 *   same debug certificate, cross-app IPC is also permitted for local testing.
 */
object IgngFamilySignatureVerifier {
    internal fun isCertDigestTrusted(
        expectedReleaseSha256: String,
        actualCerts: Set<String>,
        bothDebuggable: Boolean,
        selfCerts: Set<String>,
    ): Boolean = isCertDigestTrusted(
        expectedReleaseSha256s = expectedReleaseSha256.takeIf { it.isNotBlank() }?.let(::setOf).orEmpty(),
        actualCerts = actualCerts,
        bothDebuggable = bothDebuggable,
        selfCerts = selfCerts,
    )

    internal fun isCertDigestTrusted(
        expectedReleaseSha256s: Set<String>,
        actualCerts: Set<String>,
        bothDebuggable: Boolean,
        selfCerts: Set<String>,
    ): Boolean {
        if (actualCerts.isEmpty()) return false
        val normalizedExpected = expectedReleaseSha256s
            .map(IgngFamilyApps::normalizeFingerprint)
            .filter { it.isNotEmpty() }
            .toSet()
        if (normalizedExpected.isNotEmpty() && actualCerts.any { it in normalizedExpected }) {
            return true
        }
        if (bothDebuggable && selfCerts.isNotEmpty() && actualCerts.any { it in selfCerts }) {
            return true
        }
        return false
    }

    fun isTrustedSibling(context: Context, siblingPackage: String): Boolean {
        val appCtx = context.applicationContext
        val selfPkg = appCtx.packageName
        if (siblingPackage.isBlank() || siblingPackage == selfPkg) return false
        val spec = IgngFamilyApps.loadSpecs(appCtx)[siblingPackage] ?: return false
        val actualCerts = signingCertSha256s(appCtx, siblingPackage)
        if (actualCerts.isEmpty()) return false
        val bothDebuggable = isPackageDebuggable(appCtx, selfPkg) && isPackageDebuggable(appCtx, siblingPackage)
        val selfCerts = if (bothDebuggable) signingCertSha256s(appCtx, selfPkg) else emptySet()
        return isCertDigestTrusted(
            expectedReleaseSha256s = spec.allTrustedReleaseSha256s,
            actualCerts = actualCerts,
            bothDebuggable = bothDebuggable,
            selfCerts = selfCerts,
        )
    }

    private fun isPackageDebuggable(context: Context, packageName: String): Boolean = runCatching {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        (info.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun signingCertSha256s(context: Context, packageName: String): Set<String> = runCatching {
        val pm = context.packageManager
        val rawCerts: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pkgInfo = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = pkgInfo.signingInfo ?: return@runCatching emptySet()
            val signers = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            signers?.map { it.toByteArray() }.orEmpty()
        } else {
            val pkgInfo = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            pkgInfo.signatures?.map { it.toByteArray() }.orEmpty()
        }
        val md = MessageDigest.getInstance("SHA-256")
        rawCerts.map { bytes ->
            md.reset()
            md.digest(bytes).joinToString("") { "%02x".format(it) }
        }.toSet()
    }.getOrDefault(emptySet())
}

/**
 * Token-free public account index & authoritative strong-sync family state store in private
 * SharedPreferences so [IgngFamilySsoProvider] can answer sibling queries instantaneously
 * without touching AndroidKeyStore or exposing any OAuth secrets.
 */
internal object IgngFamilyDirectoryStore {
    private const val PREFS_NAME = "igng_family_sso_directory"
    private const val KEY_ENTRIES = "public_accounts_v1"
    private const val KEY_STATE_V2 = "family_auth_state_v2"
    private val lock = Any()

    internal fun filterExportableAccounts(
        accounts: List<SavedAccount>,
        invalidatedTokens: Set<String> = emptySet(),
    ): List<SavedAccount> = accounts.filter { acc ->
        !acc.refreshToken.isNullOrBlank() &&
            acc.accessToken.isNotBlank() &&
            !acc.refreshRejected && !acc.sessionRevoked && !acc.isRefreshExpired() &&
            acc.accessToken !in invalidatedTokens
    }

    internal fun toPublicEntries(
        accounts: List<SavedAccount>,
        activeUserId: Long?,
        invalidatedTokens: Set<String> = emptySet(),
    ): List<PublicAccountDirectoryEntry> = filterExportableAccounts(accounts, invalidatedTokens).map { acc ->
        PublicAccountDirectoryEntry(
            userId = acc.userId,
            username = acc.username,
            nickname = acc.nickname,
            avatarUrl = acc.avatarUrl,
            isActive = acc.userId == activeUserId,
            sessionId = acc.sessionId,
        )
    }

    /**
     * Updates the exported public account directory (both v1 list and v2 snapshot's account list)
     * without bumping the authoritative Lamport [FamilyAuthStateSnapshot.stateEpoch].
     */
    fun write(
        context: Context,
        accounts: List<SavedAccount>,
        activeUserId: Long?,
        invalidatedTokens: Set<String> = emptySet(),
    ) = synchronized(lock) {
        val appCtx = context.applicationContext
        val entries = toPublicEntries(accounts, activeUserId, invalidatedTokens)
        val rawEntries = IgngJson.instance.encodeToString(
            ListSerializer(PublicAccountDirectoryEntry.serializer()),
            entries,
        )
        val currentState = readStateLocked(appCtx)
        val updatedState = if (currentState.parsedAction == FamilyAuthAction.NONE && activeUserId != null && entries.any { it.userId == activeUserId }) {
            // One-time bootstrap migration for already signed-in apps upgrading from v1:
            // epoch=1, updatedAtMs=1 so it beats freshly installed signed-out apps (epoch=0)
            // while still yielding to any genuine user action (updatedAtMs = real wall clock).
            val selfPkg = appCtx.packageName
            FamilyAuthStateSnapshot(
                version = 2,
                stateEpoch = 1L,
                updatedAtMs = 1L,
                action = FamilyAuthAction.SIGN_IN.name,
                activeUserId = activeUserId,
                signedOutUserId = null,
                activeSessionId = entries.firstOrNull { it.userId == activeUserId }?.sessionId.orEmpty(),
                originPackage = selfPkg,
                originAppName = IgngFamilyApps.appNameFor(appCtx, selfPkg),
                stateId = "bootstrap:$selfPkg:$activeUserId",
                accounts = entries,
            )
        } else {
            currentState.copy(
                accounts = entries,
                activeSessionId = entries.firstOrNull { it.userId == currentState.activeUserId }?.sessionId
                    ?.takeIf { it.isNotBlank() } ?: currentState.activeSessionId,
            )
        }
        val rawState = IgngJson.instance.encodeToString(FamilyAuthStateSnapshot.serializer(), updatedState)
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENTRIES, rawEntries)
            .putString(KEY_STATE_V2, rawState)
            .apply()
    }

    /**
     * Records a new local authoritative user mutation (sign-in, switch account, or global sign-out),
     * advancing the Lamport clock past both local and any observed remote epochs.
     */
    fun publishLocalMutation(
        context: Context,
        action: FamilyAuthAction,
        accounts: List<SavedAccount>,
        activeUserId: Long?,
        signedOutUserId: Long? = null,
        invalidatedTokens: Set<String> = emptySet(),
        observedMaxEpoch: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): FamilyAuthStateSnapshot = synchronized(lock) {
        val appCtx = context.applicationContext
        val current = readStateLocked(appCtx)
        val nextEpoch = maxOf(current.stateEpoch, observedMaxEpoch) + 1L
        val entries = toPublicEntries(accounts, activeUserId, invalidatedTokens)
        val selfPkg = appCtx.packageName
        val snapshot = FamilyAuthStateSnapshot(
            version = 2,
            stateEpoch = nextEpoch,
            updatedAtMs = nowMs.coerceAtLeast(current.updatedAtMs + 1L),
            action = action.name,
            activeUserId = activeUserId,
            signedOutUserId = signedOutUserId,
            activeSessionId = entries.firstOrNull { it.userId == activeUserId }?.sessionId.orEmpty(),
            originPackage = selfPkg,
            originAppName = IgngFamilyApps.appNameFor(appCtx, selfPkg),
            stateId = UUID.randomUUID().toString(),
            accounts = entries,
        )
        persistSnapshotLocked(appCtx, snapshot, entries)
        snapshot
    }

    /**
     * Adopts an authoritative remote sibling mutation after reconciling it locally, preserving its
     * exact [stateEpoch], [updatedAtMs], and [stateId] so reconciliation never causes echo loops.
     */
    fun adoptRemoteState(
        context: Context,
        remote: FamilyAuthStateSnapshot,
        localAccounts: List<SavedAccount>,
        localActiveUserId: Long?,
        invalidatedTokens: Set<String> = emptySet(),
    ): FamilyAuthStateSnapshot = synchronized(lock) {
        val appCtx = context.applicationContext
        val entries = toPublicEntries(localAccounts, localActiveUserId, invalidatedTokens)
        val adopted = remote.copy(
            version = 2,
            accounts = entries,
            activeSessionId = entries.firstOrNull { it.userId == localActiveUserId }?.sessionId
                ?.takeIf { it.isNotBlank() } ?: remote.activeSessionId,
        )
        persistSnapshotLocked(appCtx, adopted, entries)
        adopted
    }

    fun read(context: Context): List<PublicAccountDirectoryEntry> = synchronized(lock) {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, null)
            ?: return emptyList()
        runCatching {
            IgngJson.instance.decodeFromString(
                ListSerializer(PublicAccountDirectoryEntry.serializer()),
                raw,
            )
        }.getOrDefault(emptyList())
    }

    fun readState(context: Context): FamilyAuthStateSnapshot = synchronized(lock) {
        readStateLocked(context.applicationContext)
    }

    private fun readStateLocked(appCtx: Context): FamilyAuthStateSnapshot {
        val raw = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STATE_V2, null)
            ?: return FamilyAuthStateSnapshot()
        return runCatching {
            IgngJson.instance.decodeFromString(FamilyAuthStateSnapshot.serializer(), raw)
        }.getOrDefault(FamilyAuthStateSnapshot())
    }

    private fun persistSnapshotLocked(
        appCtx: Context,
        snapshot: FamilyAuthStateSnapshot,
        entries: List<PublicAccountDirectoryEntry>,
    ) {
        val rawEntries = IgngJson.instance.encodeToString(
            ListSerializer(PublicAccountDirectoryEntry.serializer()),
            entries,
        )
        val rawState = IgngJson.instance.encodeToString(FamilyAuthStateSnapshot.serializer(), snapshot)
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENTRIES, rawEntries)
            .putString(KEY_STATE_V2, rawState)
            .apply()
    }
}

/**
 * Exported ContentProvider that:
 * 1. Shares non-secret public IGNG account hints (`query`) with certificate-verified sibling IGNG apps.
 * 2. Shares the v2 authoritative strong-sync family state snapshot (`call(METHOD_GET_FAMILY_STATE)`).
 * 3. Performs browser-free PKCE S256 handoff (`call(METHOD_REQUEST_HANDOFF)`) via
 *    `POST /api/v1/auth/family-handoff`, returning ONLY a 60-second single-use authorization code
 *    bound to the caller's PKCE challenge and OAuth client_id.
 *
 * Security invariants:
 * - Strictly allowlists sibling package AND verifies APK signing certificate SHA-256 via [IgngFamilySignatureVerifier].
 * - Never exposes `access_token`, `refresh_token`, or raw secrets.
 * - Caller can only request handoff codes for its own registered `client_id` and `redirect_uri`.
 * - Insert / update / delete are permanently forbidden.
 */
class IgngFamilySsoProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context ?: return null
        val caller = callingPackage ?: return null
        if (!IgngFamilySignatureVerifier.isTrustedSibling(ctx, caller)) {
            return null
        }
        val specs = IgngFamilyApps.loadSpecs(ctx)
        val entries = IgngFamilyDirectoryStore.read(ctx)
        val cursor = MatrixCursor(COLUMNS, entries.size)
        val selfPkg = ctx.packageName
        val selfName = specs[selfPkg]?.displayName ?: "IGNG 应用"
        entries.forEach { entry ->
            cursor.addRow(
                arrayOf<Any?>(
                    entry.userId,
                    entry.username,
                    entry.nickname,
                    entry.avatarUrl ?: "",
                    if (entry.isActive) 1 else 0,
                    selfPkg,
                    selfName,
                ),
            )
        }
        return cursor
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return errorBundle("provider_unavailable")
        val caller = callingPackage ?: return errorBundle("caller_unknown")
        if (!IgngFamilySignatureVerifier.isTrustedSibling(ctx, caller)) {
            return errorBundle("caller_untrusted")
        }

        return when (method) {
            METHOD_GET_FAMILY_STATE -> handleGetFamilyState(ctx)
            METHOD_REQUEST_HANDOFF -> handleRequestHandoff(ctx, caller, extras)
            else -> null
        }
    }

    private fun handleGetFamilyState(ctx: Context): Bundle {
        val selfPkg = ctx.packageName
        val selfName = IgngFamilyApps.appNameFor(ctx, selfPkg)
        val state = IgngFamilyDirectoryStore.readState(ctx)
        val normalized = if (state.originPackage.isBlank()) {
            state.copy(originPackage = selfPkg, originAppName = selfName)
        } else {
            state
        }
        val json = IgngJson.instance.encodeToString(FamilyAuthStateSnapshot.serializer(), normalized)
        return Bundle().apply {
            putBoolean(EXTRA_OK, true)
            putInt(EXTRA_PROTOCOL_VERSION, 2)
            putString(EXTRA_STATE_JSON, json)
            putString(EXTRA_SOURCE_PACKAGE, selfPkg)
            putString(EXTRA_SOURCE_APP_NAME, selfName)
        }
    }

    private fun handleRequestHandoff(ctx: Context, caller: String, extras: Bundle?): Bundle {
        val callerSpec = IgngFamilyApps.loadSpecs(ctx)[caller]
            ?: return errorBundle("caller_unregistered")

        val targetClientId = extras?.getString(EXTRA_TARGET_CLIENT_ID)?.trim().orEmpty()
        val redirectUri = extras?.getString(EXTRA_REDIRECT_URI)?.trim().orEmpty()
        val codeChallenge = extras?.getString(EXTRA_CODE_CHALLENGE)?.trim().orEmpty()
        val codeChallengeMethod = extras?.getString(EXTRA_CODE_CHALLENGE_METHOD)?.trim().orEmpty()
        val expectedUserId = extras?.getLong(EXTRA_EXPECTED_USER_ID, 0L)?.takeIf { it > 0L }

        // Caller may only request handoff for its own registered OAuth client & callback URI
        if (callerSpec.clientId.isBlank() || targetClientId != callerSpec.clientId) {
            return errorBundle("client_id_mismatch")
        }
        if (callerSpec.redirectUri.isBlank() || redirectUri != callerSpec.redirectUri) {
            return errorBundle("redirect_uri_mismatch")
        }
        if (codeChallengeMethod != "S256" || !PKCE_CHALLENGE_RE.matches(codeChallenge)) {
            return errorBundle("invalid_pkce")
        }

        val delegate = IgngFamilyHandoffHost.current()
            ?: return errorBundle("host_not_ready")

        val outcome = runCatching {
            runBlocking(Dispatchers.IO) {
                withTimeout(12_000L) {
                    delegate.issueHandoffCode(
                        targetClientId = targetClientId,
                        redirectUri = redirectUri,
                        codeChallenge = codeChallenge,
                        expectedUserId = expectedUserId,
                    )
                }
            }
        }.getOrElse {
            FamilyHandoffIssueResult.Failed(it.message ?: "handoff_failed")
        }

        return when (outcome) {
            is FamilyHandoffIssueResult.Issued -> Bundle().apply {
                putBoolean(EXTRA_OK, true)
                putString(EXTRA_HANDOFF_CODE, outcome.code)
                putString(EXTRA_EXPIRES_AT, outcome.expiresAt)
                putLong(EXTRA_USER_ID, outcome.userId)
                putString(EXTRA_USERNAME, outcome.username)
            }
            is FamilyHandoffIssueResult.Failed -> errorBundle(outcome.reason)
        }
    }

    private fun errorBundle(reason: String): Bundle = Bundle().apply {
        putBoolean(EXTRA_OK, false)
        putString(EXTRA_ERROR, reason)
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.net.igng.family.accounts"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val COL_USER_ID = "user_id"
        const val COL_USERNAME = "username"
        const val COL_NICKNAME = "nickname"
        const val COL_AVATAR_URL = "avatar_url"
        const val COL_IS_ACTIVE = "is_active"
        const val COL_SOURCE_PACKAGE = "source_package"
        const val COL_SOURCE_APP_NAME = "source_app_name"

        const val METHOD_GET_FAMILY_STATE = "get_family_auth_state"
        const val METHOD_REQUEST_HANDOFF = "request_family_handoff"

        const val EXTRA_PROTOCOL_VERSION = "protocol_version"
        const val EXTRA_STATE_JSON = "state_json"
        const val EXTRA_SOURCE_PACKAGE = "source_package"
        const val EXTRA_SOURCE_APP_NAME = "source_app_name"

        const val EXTRA_TARGET_CLIENT_ID = "target_client_id"
        const val EXTRA_REDIRECT_URI = "redirect_uri"
        const val EXTRA_CODE_CHALLENGE = "code_challenge"
        const val EXTRA_CODE_CHALLENGE_METHOD = "code_challenge_method"
        const val EXTRA_EXPECTED_USER_ID = "expected_user_id"
        const val EXTRA_OK = "ok"
        const val EXTRA_ERROR = "error"
        const val EXTRA_HANDOFF_CODE = "handoff_code"
        const val EXTRA_EXPIRES_AT = "expires_at"
        const val EXTRA_USER_ID = "user_id"
        const val EXTRA_USERNAME = "username"

        private val PKCE_CHALLENGE_RE = Regex("^[A-Za-z0-9_-]{43,128}$")

        val COLUMNS = arrayOf(
            COL_USER_ID,
            COL_USERNAME,
            COL_NICKNAME,
            COL_AVATAR_URL,
            COL_IS_ACTIVE,
            COL_SOURCE_PACKAGE,
            COL_SOURCE_APP_NAME,
        )
    }
}

/**
 * Discovers authoritative family auth state snapshots and all sibling account sources across
 * certificate-verified IGNG apps installed on the same device (concurrently), and requests
 * browser-free PKCE S256 handoff codes from them.
 */
object IgngFamilyAccountDiscovery {
    private data class SiblingProbe(
        val snapshot: FamilyAuthStateSnapshot?,
        val hints: List<FamilySharedAccountHint>,
        val isLegacyOnly: Boolean,
    )

    internal suspend fun discoverFamilyState(context: Context): FamilyDiscoveryResult =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val selfPackage = appCtx.packageName
            val knownSpecs = IgngFamilyApps.loadSpecs(appCtx)

            val probes = coroutineScope {
                knownSpecs
                    .filterKeys { it != selfPackage }
                    .map { (pkg, spec) ->
                        async(Dispatchers.IO) {
                            probeSibling(appCtx, pkg, spec)
                        }
                    }
                    .awaitAll()
            }

            val remoteSnapshots = mutableListOf<FamilyAuthStateSnapshot>()
            val allHints = mutableListOf<FamilySharedAccountHint>()
            val legacyOnlyHints = mutableListOf<FamilySharedAccountHint>()
            var maxEpoch = 0L

            for (probe in probes) {
                if (probe.snapshot != null) {
                    remoteSnapshots += probe.snapshot
                    if (probe.snapshot.stateEpoch > maxEpoch) {
                        maxEpoch = probe.snapshot.stateEpoch
                    }
                }
                allHints += probe.hints
                if (probe.isLegacyOnly) {
                    legacyOnlyHints += probe.hints
                }
            }

            // Preserve ALL sibling sources per userId so handoff can automatically fall back
            // from sibling #1 to sibling #2 if one process is unreachable or fails.
            val sortedAll = allHints.sortedWith(
                compareByDescending<FamilySharedAccountHint> { it.stateEpoch }
                    .thenByDescending { it.updatedAtMs }
                    .thenByDescending { it.isActiveInSource },
            )
            val hintsByUserId = sortedAll.groupBy { it.userId }.mapValues { (_, list) ->
                list.distinctBy { it.sourcePackage }
            }
            val orderedUniqueHints = sortedAll.distinctBy { it.userId }
            val orderedLegacy = legacyOnlyHints
                .sortedByDescending { it.isActiveInSource }
                .distinctBy { it.userId }

            FamilyDiscoveryResult(
                remoteSnapshots = remoteSnapshots,
                hintsByUserId = hintsByUserId,
                orderedHints = orderedUniqueHints,
                legacyOnlyHints = orderedLegacy,
                maxObservedEpoch = maxEpoch,
            )
        }

    private fun probeSibling(
        appCtx: Context,
        pkg: String,
        spec: FamilyAppSpec,
    ): SiblingProbe {
        if (!IgngFamilySignatureVerifier.isTrustedSibling(appCtx, pkg)) {
            return SiblingProbe(snapshot = null, hints = emptyList(), isLegacyOnly = false)
        }
        val authority = IgngFamilyApps.authorityFor(pkg)

        // 1) Prefer v2 authoritative state call (single IPC round-trip returning clock + accounts)
        val v2Bundle = runCatching {
            appCtx.contentResolver.call(
                Uri.parse("content://$authority"),
                IgngFamilySsoProvider.METHOD_GET_FAMILY_STATE,
                null,
                null,
            )
        }.getOrNull()

        if (v2Bundle != null && v2Bundle.getBoolean(IgngFamilySsoProvider.EXTRA_OK, false)) {
            val rawState = v2Bundle.getString(IgngFamilySsoProvider.EXTRA_STATE_JSON).orEmpty()
            val parsed = runCatching {
                IgngJson.instance.decodeFromString(FamilyAuthStateSnapshot.serializer(), rawState)
            }.getOrNull()
            if (parsed != null) {
                val sourceAppName = v2Bundle.getString(IgngFamilySsoProvider.EXTRA_SOURCE_APP_NAME)
                    ?.takeIf { it.isNotBlank() }
                    ?: spec.displayName
                val hints = parsed.accounts
                    .filter { it.userId > 0L && it.username.isNotBlank() }
                    .map { entry ->
                        FamilySharedAccountHint(
                            userId = entry.userId,
                            username = entry.username,
                            nickname = entry.nickname,
                            avatarUrl = entry.avatarUrl?.ifBlank { null },
                            sourcePackage = pkg,
                            sourceAppName = sourceAppName,
                            isActiveInSource = entry.isActive,
                            sourceCertVerified = true,
                            sessionId = entry.sessionId,
                            stateEpoch = parsed.stateEpoch,
                            updatedAtMs = parsed.updatedAtMs,
                        )
                    }
                return SiblingProbe(snapshot = parsed, hints = hints, isLegacyOnly = false)
            }
        }

        // 2) Graceful fallback for v1 sibling APKs that do not yet implement METHOD_GET_FAMILY_STATE
        val legacyHints = mutableListOf<FamilySharedAccountHint>()
        runCatching {
            val uri = IgngFamilyApps.accountsUriFor(pkg)
            appCtx.contentResolver.query(uri, IgngFamilySsoProvider.COLUMNS, null, null, null)?.use { c ->
                val idxUid = c.getColumnIndex(IgngFamilySsoProvider.COL_USER_ID)
                val idxUser = c.getColumnIndex(IgngFamilySsoProvider.COL_USERNAME)
                val idxNick = c.getColumnIndex(IgngFamilySsoProvider.COL_NICKNAME)
                val idxAvatar = c.getColumnIndex(IgngFamilySsoProvider.COL_AVATAR_URL)
                val idxActive = c.getColumnIndex(IgngFamilySsoProvider.COL_IS_ACTIVE)
                val idxSrcPkg = c.getColumnIndex(IgngFamilySsoProvider.COL_SOURCE_PACKAGE)
                val idxSrcName = c.getColumnIndex(IgngFamilySsoProvider.COL_SOURCE_APP_NAME)
                while (c.moveToNext()) {
                    val uid = if (idxUid >= 0) c.getLong(idxUid) else 0L
                    val username = if (idxUser >= 0) c.getString(idxUser).orEmpty() else ""
                    if (uid <= 0L || username.isBlank()) continue
                    legacyHints += FamilySharedAccountHint(
                        userId = uid,
                        username = username,
                        nickname = if (idxNick >= 0) c.getString(idxNick).orEmpty() else "",
                        avatarUrl = if (idxAvatar >= 0) c.getString(idxAvatar)?.ifBlank { null } else null,
                        sourcePackage = if (idxSrcPkg >= 0) c.getString(idxSrcPkg).orEmpty().ifBlank { pkg } else pkg,
                        sourceAppName = if (idxSrcName >= 0) {
                            c.getString(idxSrcName).orEmpty().ifBlank { spec.displayName }
                        } else {
                            spec.displayName
                        },
                        isActiveInSource = idxActive >= 0 && c.getInt(idxActive) != 0,
                        sourceCertVerified = true,
                    )
                }
            }
        }
        return SiblingProbe(snapshot = null, hints = legacyHints, isLegacyOnly = legacyHints.isNotEmpty())
    }

    suspend fun discoverSiblingAccounts(context: Context): List<FamilySharedAccountHint> =
        discoverFamilyState(context).orderedHints

    /**
     * Requests a 60-second single-use PKCE S256 handoff code from a verified sibling IGNG app.
     * Returns null if the sibling app does not support handoff yet, is not trusted, or fails.
     */
    suspend fun requestSiblingHandoff(
        context: Context,
        sourcePackage: String,
        targetClientId: String,
        redirectUri: String,
        codeChallenge: String,
        expectedUserId: Long? = null,
    ): FamilyHandoffGrant? = requestSiblingHandoffDetailed(
        context = context,
        sourcePackage = sourcePackage,
        targetClientId = targetClientId,
        redirectUri = redirectUri,
        codeChallenge = codeChallenge,
        expectedUserId = expectedUserId,
    ).grant

    internal data class DetailedHandoffResponse(
        val grant: FamilyHandoffGrant? = null,
        val errorReason: String? = null,
    )

    internal suspend fun requestSiblingHandoffDetailed(
        context: Context,
        sourcePackage: String,
        targetClientId: String,
        redirectUri: String,
        codeChallenge: String,
        expectedUserId: Long? = null,
    ): DetailedHandoffResponse = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (!IgngFamilySignatureVerifier.isTrustedSibling(appCtx, sourcePackage)) {
            return@withContext DetailedHandoffResponse(errorReason = "sibling_untrusted")
        }
        val extras = Bundle().apply {
            putString(IgngFamilySsoProvider.EXTRA_TARGET_CLIENT_ID, targetClientId)
            putString(IgngFamilySsoProvider.EXTRA_REDIRECT_URI, redirectUri)
            putString(IgngFamilySsoProvider.EXTRA_CODE_CHALLENGE, codeChallenge)
            putString(IgngFamilySsoProvider.EXTRA_CODE_CHALLENGE_METHOD, "S256")
            if (expectedUserId != null && expectedUserId > 0L) {
                putLong(IgngFamilySsoProvider.EXTRA_EXPECTED_USER_ID, expectedUserId)
            }
        }
        val authority = IgngFamilyApps.authorityFor(sourcePackage)
        val result = runCatching {
            appCtx.contentResolver.call(
                Uri.parse("content://$authority"),
                IgngFamilySsoProvider.METHOD_REQUEST_HANDOFF,
                null,
                extras,
            )
        }.getOrElse {
            return@withContext DetailedHandoffResponse(errorReason = "ipc_exception:${it.javaClass.simpleName}")
        } ?: return@withContext DetailedHandoffResponse(errorReason = "ipc_null_or_blocked")

        if (!result.getBoolean(IgngFamilySsoProvider.EXTRA_OK, false)) {
            val reason = result.getString(IgngFamilySsoProvider.EXTRA_ERROR).orEmpty().ifBlank { "sibling_rejected" }
            return@withContext DetailedHandoffResponse(errorReason = reason)
        }
        val code = result.getString(IgngFamilySsoProvider.EXTRA_HANDOFF_CODE)?.trim().orEmpty()
        if (code.isBlank()) return@withContext DetailedHandoffResponse(errorReason = "empty_code")
        DetailedHandoffResponse(
            grant = FamilyHandoffGrant(
                code = code,
                expiresAt = result.getString(IgngFamilySsoProvider.EXTRA_EXPIRES_AT).orEmpty(),
                userId = result.getLong(IgngFamilySsoProvider.EXTRA_USER_ID, 0L),
                username = result.getString(IgngFamilySsoProvider.EXTRA_USERNAME).orEmpty(),
            ),
        )
    }
}
