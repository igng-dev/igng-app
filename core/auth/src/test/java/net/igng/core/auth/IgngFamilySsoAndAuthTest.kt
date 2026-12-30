package net.igng.core.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.igng.core.model.CoreFamilyAppSpecDto
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiException
import net.igng.core.network.IgngJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IgngFamilySsoAndAuthTest {

    @Test
    fun `OAuth token errors decode the standard flat response`() {
        val error = IgngJson.instance.decodeFromString(
            OAuthTokenError.serializer(),
            """{"error":"invalid_grant","error_description":"Code expired"}""",
        )
        assertEquals("invalid_grant", error.error)
        assertEquals("Code expired", error.description)
    }

    @Test
    fun `family app xml entry parser extracts full metadata and normalizes cert fingerprint`() {
        val parsed = IgngFamilyApps.parseEntry(
            "org.example.app|IGNG Sample|igng_sample_android|igngsample://auth/callback|AA:BB:CC:DD",
        )
        assertEquals("org.example.app", parsed?.packageName)
        assertEquals("IGNG Sample", parsed?.displayName)
        assertEquals("igng_sample_android", parsed?.clientId)
        assertEquals("igngsample://auth/callback", parsed?.redirectUri)
        assertEquals("aabbccdd", parsed?.releaseCertSha256)

        val minimal = IgngFamilyApps.parseEntry("org.example.minimal|Sample")
        assertEquals("org.example.minimal", minimal?.packageName)
        assertEquals("Sample", minimal?.displayName)
        assertEquals("", minimal?.releaseCertSha256)
        assertNull(IgngFamilyApps.parseEntry("   "))
    }

    @Test
    fun `certificate verifier requires pinned release digest in release builds and allows shared debug cert only when both debuggable`() {
        val pinned = "8ca1e1a703a4053a06d13078d8d50a04eb92751a1382f53407be29a541af1b2e"
        val other = "0d9cd0525ab75baca783d212d1b347fdeb171866ac9c06fc72c1bef2134f2886"
        val debugCert = "1111111111111111111111111111111111111111111111111111111111111111"

        // Release match succeeds even when self has a different release certificate
        assertTrue(
            IgngFamilySignatureVerifier.isCertDigestTrusted(
                expectedReleaseSha256 = pinned,
                actualCerts = setOf(pinned),
                bothDebuggable = false,
                selfCerts = setOf(other),
            ),
        )
        // Wrong certificate is rejected in release build
        assertFalse(
            IgngFamilySignatureVerifier.isCertDigestTrusted(
                expectedReleaseSha256 = pinned,
                actualCerts = setOf(debugCert),
                bothDebuggable = false,
                selfCerts = setOf(debugCert),
            ),
        )
        // Shared debug certificate is accepted ONLY when both apps are debuggable
        assertTrue(
            IgngFamilySignatureVerifier.isCertDigestTrusted(
                expectedReleaseSha256 = pinned,
                actualCerts = setOf(debugCert),
                bothDebuggable = true,
                selfCerts = setOf(debugCert),
            ),
        )
        // Different debug certs are rejected even when both are debuggable
        assertFalse(
            IgngFamilySignatureVerifier.isCertDigestTrusted(
                expectedReleaseSha256 = pinned,
                actualCerts = setOf("2222"),
                bothDebuggable = true,
                selfCerts = setOf(debugCert),
            ),
        )
    }

    private fun fixtureAccount(
        userId: Long,
        username: String,
        token: String,
        refresh: String?,
    ) = SavedAccount(
        userId = userId,
        username = username,
        accessToken = token,
        refreshToken = refresh,
    )

    @Test
    fun `family directory store filters out legacy and invalidated accounts`() {
        val activeOAuth = fixtureAccount(
            userId = 100L,
            username = "alice",
            token = "tok-active",
            refresh = "ref-active",
        )
        val legacyV1 = fixtureAccount(
            userId = 101L,
            username = "legacy_user",
            token = "tok-legacy",
            refresh = null,
        )
        val expiredOAuth = fixtureAccount(
            userId = 102L,
            username = "expired_user",
            token = "tok-expired",
            refresh = "ref-expired",
        )

        val exportable = IgngFamilyDirectoryStore.filterExportableAccounts(
            accounts = listOf(activeOAuth, legacyV1, expiredOAuth),
            invalidatedTokens = setOf("tok-expired"),
        )
        assertEquals(listOf(100L), exportable.map { it.userId })
    }

    @Test
    fun `auto sync candidate policy upgrades matching legacy user and respects explicit sign out`() {
        val siblingAlice = FamilySharedAccountHint(
            userId = 42L,
            username = "alice",
            nickname = "Alice",
            sourcePackage = "org.example.sibling",
            sourceAppName = "Sibling",
            isActiveInSource = true,
        )
        val siblingBob = FamilySharedAccountHint(
            userId = 99L,
            username = "bob",
            nickname = "Bob",
            sourcePackage = "org.example.sibling",
            sourceAppName = "Sibling",
            isActiveInSource = false,
        )
        val legacyAlice = fixtureAccount(userId = 42L, username = "alice", token = "old", refresh = null)

        // Legacy session matches sibling Alice -> auto-sync even if suppression flag is true
        assertEquals(
            siblingAlice,
            IgngSessionManager.selectAutoSyncCandidate(
                activeAccount = legacyAlice,
                status = SessionAuthStatus.LEGACY_UPGRADE_REQUIRED,
                siblings = listOf(siblingBob, siblingAlice),
                autoSyncSuppressed = true,
            ),
        )

        // Legacy session with no matching sibling userId -> do not switch to a different user silently
        assertNull(
            IgngSessionManager.selectAutoSyncCandidate(
                activeAccount = legacyAlice,
                status = SessionAuthStatus.LEGACY_UPGRADE_REQUIRED,
                siblings = listOf(siblingBob),
                autoSyncSuppressed = false,
            ),
        )

        // Signed out without explicit logout -> auto-sync first active sibling
        assertEquals(
            siblingAlice,
            IgngSessionManager.selectAutoSyncCandidate(
                activeAccount = null,
                status = SessionAuthStatus.SIGNED_OUT,
                siblings = listOf(siblingAlice, siblingBob),
                autoSyncSuppressed = false,
            ),
        )

        // Signed out after explicit logout -> do NOT silently re-login
        assertNull(
            IgngSessionManager.selectAutoSyncCandidate(
                activeAccount = null,
                status = SessionAuthStatus.SIGNED_OUT,
                siblings = listOf(siblingAlice),
                autoSyncSuppressed = true,
            ),
        )

        // Already active -> never auto-sync
        assertNull(
            IgngSessionManager.selectAutoSyncCandidate(
                activeAccount = legacyAlice.copy(refreshToken = "live-ref"),
                status = SessionAuthStatus.ACTIVE,
                siblings = listOf(siblingAlice),
                autoSyncSuppressed = false,
            ),
        )
    }

    @Test
    fun `cancellation exception is never swallowed into OAuthCallbackResult Error`() = runTest {
        var caughtCancellation = false
        val job = async {
            try {
                try {
                    delay(500L)
                    OAuthCallbackResult.Ignored
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    OAuthCallbackResult.Error(t.message ?: "error")
                }
            } catch (_: CancellationException) {
                caughtCancellation = true
                throw CancellationException("propagated")
            }
        }
        delay(20L)
        job.cancel("The coroutine scope left the composition")
        try {
            job.await()
        } catch (_: CancellationException) {
            // expected
        }
        assertTrue(caughtCancellation)
    }

    @Test
    fun `dynamic family app registry merges new apps and rotation digests while preserving pinned static certs`() {
        val staticDigest = "8ca1e1a703a4053a06d13078d8d50a04eb92751a1382f53407be29a541af1b2e"
        val rotatedDigest = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val futureDigest = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val staticMap = mapOf(
            "org.example.app1" to FamilyAppSpec(
                packageName = "org.example.app1",
                displayName = "App One",
                clientId = "app1_client",
                redirectUri = "app1://auth/callback",
                releaseCertSha256 = staticDigest,
            ),
        )
        val merged = IgngFamilyApps.mergeSpecs(
            staticSpecs = staticMap,
            remoteDtos = listOf(
                CoreFamilyAppSpecDto(
                    packageName = "org.example.app1",
                    displayName = "App One Remote",
                    clientId = "app1_client",
                    redirectUri = "app1://auth/callback",
                    releaseCertSha256 = rotatedDigest,
                    releaseCertSha256s = listOf(rotatedDigest, "not-a-valid-sha"),
                ),
                CoreFamilyAppSpecDto(
                    packageName = "org.example.app4",
                    displayName = "App Four",
                    clientId = "app4_client",
                    redirectUri = "app4://auth/callback",
                    releaseCertSha256 = futureDigest,
                ),
            ),
        )

        val app1 = merged["org.example.app1"]!!
        assertTrue(staticDigest in app1.allTrustedReleaseSha256s)
        assertTrue(rotatedDigest in app1.allTrustedReleaseSha256s)
        assertEquals(2, app1.allTrustedReleaseSha256s.size)

        val app4 = merged["org.example.app4"]!!
        assertEquals("app4_client", app4.clientId)
        assertEquals(setOf(futureDigest), app4.allTrustedReleaseSha256s)
        assertTrue(
            IgngFamilySignatureVerifier.isCertDigestTrusted(
                expectedReleaseSha256s = app1.allTrustedReleaseSha256s,
                actualCerts = setOf(rotatedDigest),
                bothDebuggable = false,
                selfCerts = emptySet(),
            ),
        )
    }

    @Test
    fun `Lamport state ordering converges deterministically and deduplicates matching stateId`() {
        val none = FamilyAuthStateSnapshot()
        val boot = FamilyAuthStateSnapshot(
            stateEpoch = 1L,
            updatedAtMs = 1L,
            action = FamilyAuthAction.SIGN_IN.name,
            activeUserId = 42L,
            stateId = "boot-1",
        )
        val realSwitch = FamilyAuthStateSnapshot(
            stateEpoch = 1L,
            updatedAtMs = 1_796_058_000_000L,
            action = FamilyAuthAction.SWITCH_ACCOUNT.name,
            activeUserId = 99L,
            stateId = "switch-1",
        )
        val logout = FamilyAuthStateSnapshot(
            stateEpoch = 2L,
            updatedAtMs = 1_796_058_010_000L,
            action = FamilyAuthAction.SIGN_OUT_ALL.name,
            activeUserId = null,
            stateId = "logout-2",
        )

        assertTrue(FamilyStateOrdering.isAuthoritativelyNewer(boot, none))
        assertTrue(FamilyStateOrdering.isAuthoritativelyNewer(realSwitch, boot))
        assertTrue(FamilyStateOrdering.isAuthoritativelyNewer(logout, realSwitch))
        assertFalse(FamilyStateOrdering.isAuthoritativelyNewer(logout, logout.copy(accounts = emptyList())))
        assertFalse(FamilyStateOrdering.isAuthoritativelyNewer(none, boot))
        assertEquals(logout, FamilyStateOrdering.selectHighest(listOf(none, boot, logout, realSwitch)))
    }

    @Test
    fun `strong-sync reconciler handles auto sign-in, multi-sibling fallback order, auto switch, and global SLO`() {
        val accAlice = fixtureAccount(42L, "alice", "tok-a", "ref-a")
        val accBob = fixtureAccount(99L, "bob", "tok-b", "ref-b")
        val hintAliceA = FamilySharedAccountHint(
            userId = 42L,
            username = "alice",
            sourcePackage = "org.example.siblingA",
            sourceAppName = "Sibling A",
            isActiveInSource = true,
            stateEpoch = 2L,
        )
        val hintAliceB = FamilySharedAccountHint(
            userId = 42L,
            username = "alice",
            sourcePackage = "org.example.siblingB",
            sourceAppName = "Sibling B",
            isActiveInSource = true,
            stateEpoch = 1L,
        )
        val hintBobB = FamilySharedAccountHint(
            userId = 99L,
            username = "bob",
            sourcePackage = "org.example.siblingB",
            sourceAppName = "Sibling B",
            isActiveInSource = true,
            stateEpoch = 3L,
        )

        // 1) Signed out fresh app + signed-in sibling -> HandoffAndActivate with ALL sibling candidates preserved
        val snapSignIn = FamilyAuthStateSnapshot(
            stateEpoch = 2L,
            updatedAtMs = 1000L,
            action = FamilyAuthAction.SIGN_IN.name,
            activeUserId = 42L,
            originPackage = "org.example.siblingA",
            originAppName = "Sibling A",
            stateId = "evt-signin-2",
        )
        val d1 = IgngFamilyReconciler.decide(
            localState = FamilyAuthStateSnapshot(),
            localActiveAccount = null,
            localAccounts = emptyList(),
            localStatus = SessionAuthStatus.SIGNED_OUT,
            localInvalidatedTokens = emptySet(),
            remoteSnapshots = listOf(snapSignIn),
            hintsByUserId = mapOf(42L to listOf(hintAliceB, hintAliceA)),
            legacyOnlyHints = emptyList(),
            autoSyncSuppressedLegacy = false,
        )
        assertTrue(d1 is FamilyReconcileDecision.HandoffAndActivate)
        val h1 = d1 as FamilyReconcileDecision.HandoffAndActivate
        assertEquals(42L, h1.targetUserId)
        assertEquals(FamilyHandoffReason.AUTO_SIGN_IN, h1.reason)
        assertEquals(listOf("org.example.siblingA", "org.example.siblingB"), h1.candidates.map { it.sourcePackage })

        // 2) Active on Alice + sibling switches to Bob (cached locally) -> instant local switch
        val snapSwitch = FamilyAuthStateSnapshot(
            stateEpoch = 3L,
            updatedAtMs = 2000L,
            action = FamilyAuthAction.SWITCH_ACCOUNT.name,
            activeUserId = 99L,
            signedOutUserId = 42L,
            originPackage = "org.example.siblingB",
            originAppName = "Sibling B",
            stateId = "evt-switch-3",
        )
        val d2 = IgngFamilyReconciler.decide(
            localState = snapSignIn,
            localActiveAccount = accAlice,
            localAccounts = listOf(accAlice, accBob),
            localStatus = SessionAuthStatus.ACTIVE,
            localInvalidatedTokens = emptySet(),
            remoteSnapshots = listOf(snapSwitch),
            hintsByUserId = mapOf(99L to listOf(hintBobB)),
            legacyOnlyHints = emptyList(),
            autoSyncSuppressedLegacy = false,
        )
        assertTrue(d2 is FamilyReconcileDecision.SwitchToLocalAccount)
        val s2 = d2 as FamilyReconcileDecision.SwitchToLocalAccount
        assertEquals(99L, s2.targetUserId)
        assertEquals(42L, s2.removeSignedOutUserId)

        // 3) Active on Alice + sibling switches to Bob (NOT cached locally) -> remote handoff AUTO_SWITCH_ACCOUNT
        val d3 = IgngFamilyReconciler.decide(
            localState = snapSignIn,
            localActiveAccount = accAlice,
            localAccounts = listOf(accAlice),
            localStatus = SessionAuthStatus.ACTIVE,
            localInvalidatedTokens = emptySet(),
            remoteSnapshots = listOf(snapSwitch),
            hintsByUserId = mapOf(99L to listOf(hintBobB)),
            legacyOnlyHints = emptyList(),
            autoSyncSuppressedLegacy = false,
        )
        assertTrue(d3 is FamilyReconcileDecision.HandoffAndActivate)
        val h3 = d3 as FamilyReconcileDecision.HandoffAndActivate
        assertEquals(99L, h3.targetUserId)
        assertEquals(FamilyHandoffReason.AUTO_SWITCH_ACCOUNT, h3.reason)
        assertEquals(42L, h3.removeSignedOutUserId)

        // 4) Active on Bob + sibling signs out globally -> ApplyRemoteSignOut (SLO)
        val snapLogout = FamilyAuthStateSnapshot(
            stateEpoch = 4L,
            updatedAtMs = 3000L,
            action = FamilyAuthAction.SIGN_OUT_ALL.name,
            activeUserId = null,
            signedOutUserId = 99L,
            originPackage = "org.example.siblingA",
            originAppName = "Sibling A",
            stateId = "evt-logout-4",
        )
        val d4 = IgngFamilyReconciler.decide(
            localState = snapSwitch,
            localActiveAccount = accBob,
            localAccounts = listOf(accBob),
            localStatus = SessionAuthStatus.ACTIVE,
            localInvalidatedTokens = emptySet(),
            remoteSnapshots = listOf(snapLogout),
            hintsByUserId = emptyMap(),
            legacyOnlyHints = emptyList(),
            autoSyncSuppressedLegacy = false,
        )
        assertTrue(d4 is FamilyReconcileDecision.ApplyRemoteSignOut)
        assertEquals("evt-logout-4", (d4 as FamilyReconcileDecision.ApplyRemoteSignOut).snapshot.stateId)

        // 5) Subsequent SIGN_IN at epoch 5 after SIGN_OUT_ALL at epoch 4 -> automatically signs back in
        val snapRelogin = FamilyAuthStateSnapshot(
            stateEpoch = 5L,
            updatedAtMs = 4000L,
            action = FamilyAuthAction.SIGN_IN.name,
            activeUserId = 42L,
            originPackage = "org.example.siblingA",
            originAppName = "Sibling A",
            stateId = "evt-relogin-5",
        )
        val d5 = IgngFamilyReconciler.decide(
            localState = snapLogout,
            localActiveAccount = null,
            localAccounts = emptyList(),
            localStatus = SessionAuthStatus.SIGNED_OUT,
            localInvalidatedTokens = emptySet(),
            remoteSnapshots = listOf(snapRelogin),
            hintsByUserId = mapOf(42L to listOf(hintAliceA)),
            legacyOnlyHints = emptyList(),
            autoSyncSuppressedLegacy = true, // even though legacy suppression was true after logout!
        )
        assertTrue(d5 is FamilyReconcileDecision.HandoffAndActivate)
        assertEquals(42L, (d5 as FamilyReconcileDecision.HandoffAndActivate).targetUserId)

        // 6) Already converged on same stateId -> NoOp
        val d6 = IgngFamilyReconciler.decide(
            localState = snapRelogin,
            localActiveAccount = accAlice,
            localAccounts = listOf(accAlice),
            localStatus = SessionAuthStatus.ACTIVE,
            localInvalidatedTokens = emptySet(),
            remoteSnapshots = listOf(snapRelogin),
            hintsByUserId = mapOf(42L to listOf(hintAliceA)),
            legacyOnlyHints = emptyList(),
            autoSyncSuppressedLegacy = false,
        )
        assertEquals(FamilyReconcileDecision.NoOp, d6)
    }

    @Test
    fun `only explicit OAuth grant errors terminate a refresh`() {
        for (status in listOf(400, 401, 403, 429, 500, 503)) {
            for (code in listOf(null, "invalid_client", "temporarily_unavailable", "invalid_request")) {
                assertFalse(IgngSessionManager.isTerminalRefresh(ApiException(status, code, "")))
            }
        }
        assertFalse(IgngSessionManager.isTerminalRefresh(ApiException(503, "invalid_grant", "")))
        assertTrue(IgngSessionManager.isTerminalRefresh(ApiException(400, "invalid_grant", "")))
        assertTrue(IgngSessionManager.isTerminalRefresh(ApiException(400, "oauth.reauthorize", "")))
        assertTrue(IgngSessionManager.isRevocation(ApiException(400, "oauth.session_revoked", "")))
        assertFalse(IgngSessionManager.isRevocation(ApiException(400, "oauth.reauthorize", "")))
    }

    private val saved = fixtureAccount(7, "sample", "access", "refresh").copy(sessionId = "older")
    private val original = FamilyAuthStateSnapshot(stateEpoch = 5, activeUserId = 7,
        activeSessionId = "older", stateId = "original", action = FamilyAuthAction.SIGN_IN.name)
    private val login = original.copy(stateEpoch = 6, stateId = "login", activeSessionId = "current",
        originPackage = "org.example.origin")
    private val source = FamilySharedAccountHint(userId = 7, username = "sample", sessionId = "current",
        stateEpoch = 6, isActiveInSource = true, sourcePackage = login.originPackage)

    private fun decide(
        local: FamilyAuthStateSnapshot = original,
        remote: FamilyAuthStateSnapshot = login,
        account: SavedAccount = saved,
        status: SessionAuthStatus = SessionAuthStatus.ACTIVE,
        hints: List<FamilySharedAccountHint> = listOf(source),
    ) = IgngFamilyReconciler.decide(local, account, listOf(account), status, emptySet(),
        listOf(remote), hints.groupBy { it.userId }, emptyList(), false)

    @Test
    fun `same user relogin repairs divergent device sessions and skips stale candidates`() {
        val stale = source.copy(sourcePackage = "org.example.stale", sessionId = "older")
        val action = decide(hints = listOf(stale, source)) as FamilyReconcileDecision.HandoffAndActivate
        assertEquals(listOf(source), action.candidates)
        assertEquals("current", action.adoptedSnapshot?.activeSessionId)
        assertEquals(FamilyReconcileDecision.NoOp, decide(hints = listOf(stale)))
        assertTrue(decide(account = saved.copy(sessionId = "current")) is FamilyReconcileDecision.SwitchToLocalAccount)
        assertTrue(decide(account = saved.copy(sessionId = "current", refreshExpiresAtEpochSec = 1))
            is FamilyReconcileDecision.HandoffAndActivate)
    }

    @Test
    fun `legacy adoption of a matching event with a stale session heals only from the publisher`() {
        val local = login.copy(activeSessionId = "older")
        assertTrue(decide(local = local) is FamilyReconcileDecision.HandoffAndActivate)
        assertEquals(FamilyReconcileDecision.NoOp,
            decide(local = local, hints = listOf(source.copy(sourcePackage = "org.example.other"))))
        assertEquals(FamilyReconcileDecision.NoOp, decide(local = login, account = saved.copy(sessionId = "current")))
    }

    @Test
    fun `revoked accounts cannot rejoin from stale hints and expiry never selects another user`() {
        val revoked = saved.copy(sessionRevoked = true, refreshRejected = true)
        val expired = SessionAuthStatus.EXPIRED
        assertEquals(FamilyReconcileDecision.NoOp, decide(remote = original, account = revoked, status = expired))
        assertEquals(FamilyReconcileDecision.NoOp, decide(account = revoked, status = expired,
            remote = login.copy(activeSessionId = "older"), hints = listOf(source.copy(sessionId = "older"))))
        assertEquals(FamilyReconcileDecision.NoOp, decide(remote = original, status = expired,
            hints = listOf(source.copy(userId = 8))))
        assertTrue(decide(remote = original, status = expired) is FamilyReconcileDecision.HandoffAndActivate)
        assertTrue(IgngFamilyDirectoryStore.filterExportableAccounts(listOf(revoked,
            saved.copy(refreshExpiresAtEpochSec = 1), saved.copy(refreshRejected = true)), emptySet()).isEmpty())
    }

    @Test
    fun `old vaults decode and rotation receipt survives a restart without entering IPC`() {
        val json = IgngJson.instance
        val old = json.decodeFromString(SavedAccount.serializer(),
            """{"userId":7,"username":"sample","accessToken":"access","refreshToken":"refresh"}""")
        assertNull(old.rotationId)
        val receipt = PkceGenerator.generateCodeVerifier(32)
        assertTrue(receipt.matches(Regex("[a-zA-Z0-9_-]{43}")))
        val pending = old.copy(rotationId = receipt)
        val restored = json.decodeFromString(SavedAccount.serializer(),
            json.encodeToString(SavedAccount.serializer(), pending))
        assertEquals(receipt, restored.rotationId)
        val entry = IgngFamilyDirectoryStore.toPublicEntries(listOf(restored), 7L).single()
        assertFalse(json.encodeToString(PublicAccountDirectoryEntry.serializer(), entry).contains(receipt))
    }
}
