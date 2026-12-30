package net.igng.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthTabLinksTest {
    private val redirect = "https://igng.net/oauth/android/sample"
    private val dedicated = "https://sample-auth.igng.net/oauth/android/sample"

    @Test
    fun derivesHostOnlyFromAnExactOfficialCallback() {
        assertEquals("sample-auth.igng.net", AuthTabLinks.dedicatedHost(redirect))
        assertNull(AuthTabLinks.dedicatedHost("https://example.net/oauth/android/sample"))
        assertNull(AuthTabLinks.dedicatedHost("$redirect/extra"))
        assertNull(AuthTabLinks.dedicatedHost("$redirect?q=x"))
        assertNull(AuthTabLinks.dedicatedHost("sample://auth/callback"))
    }

    @Test
    fun retryOnlyAcceptsUnparameterizedLinksForTheCurrentApp() {
        for (base in listOf(redirect, dedicated)) {
            assertTrue(AuthTabLinks.isRetry("$base/retry", redirect))
            for (suffix in listOf("", "/retry/", "/retry?code=x", "/retry#state=x", "/retry?", "/%72etry")) {
                assertFalse(AuthTabLinks.isRetry(base + suffix, redirect))
            }
            assertFalse(AuthTabLinks.isRetry("$base/retry", "$redirect-other"))
            assertFalse(AuthTabLinks.isRetry("$base/retry", redirect.replace("sample", "other")))
            assertFalse(AuthTabLinks.isRetry("$base/retry".replace("https:", "http:"), redirect))
        }
    }
}
