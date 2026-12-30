package net.igng.core.designsystem

import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginOptionsTest {
    @Test
    fun promptDependsOnCurrentStateAfterRecoveryInsteadOfNetworkEvents() {
        for (status in SessionAuthStatus.entries) {
            assertEquals(status.requiresReauth, shouldOfferReauth(status, true, true, false, false))
            assertFalse(shouldOfferReauth(status, false, true, false, false))
            assertFalse(shouldOfferReauth(status, true, false, false, false))
            assertFalse(shouldOfferReauth(status, true, true, true, false))
            assertFalse(shouldOfferReauth(status, true, true, false, true))
        }
        assertTrue(loginSummary(SessionAuthStatus.EXPIRED, true).contains("恢复"))
    }

    @Test
    fun recoveryRequiresVerifiedSiblingWithSameIdentityAndNoRevocation() {
        val account = SavedAccount(userId = 12L, username = "fixture", accessToken = "")
        val other = FamilySharedAccountHint(userId = 13L, username = "unrelated")
        val own = FamilySharedAccountHint(userId = 12L, username = "fixture")
        assertNull(recoveryCandidate(null, listOf(own)))
        assertNull(recoveryCandidate(account, listOf(other)))
        assertNull(recoveryCandidate(account, listOf(own.copy(sourceCertVerified = false))))
        assertNull(recoveryCandidate(account.copy(sessionRevoked = true), listOf(own)))
        assertEquals(own, recoveryCandidate(account, listOf(other, own)))
    }
}
