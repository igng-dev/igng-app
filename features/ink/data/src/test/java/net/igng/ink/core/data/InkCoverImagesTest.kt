package net.igng.ink.core.data

import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkSiteEndpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkCoverImagesTest {
    private val endpoints = InkSiteEndpoints()
    private val url = endpoints.workMediaUrl(81, "cover") + "?v=7&g=2&a=4"
    private val image = InkMediaDeliveryDto(url = url, display = "IMAGE", cacheable = false)

    @Test
    fun cacheRequiresExplicitImageAndExactVersionedGatewayUrl() {
        assertEquals(url, approvedCoverUrl(endpoints, 81, image))
        assertNull(approvedCoverUrl(endpoints, 81, null))
        assertNull(approvedCoverUrl(endpoints, 82, image))
        assertNull(approvedCoverUrl(endpoints, 81, image.copy(warningChallenge = "temporary")))
        for (state in listOf("WARN_IMAGE", "UNAVAILABLE", "PENDING_PLACEHOLDER", "LIMITED_PLACEHOLDER", null)) {
            assertNull(approvedCoverUrl(endpoints, 81, image.copy(display = state)))
        }
        for (bad in listOf(
            url.substringBefore('?'), url.substringBefore("&a="), "$url&g=2", "$url&offline=1",
            "$url&nodeId=first", "$url&display=LIMITED_PLACEHOLDER", "$url#fragment",
            url.replace(endpoints.apiRoot, "https://example.org"),
        )) assertNull(approvedCoverUrl(endpoints, 81, image.copy(url = bad)))
    }

    @Test
    fun coverBytesArePartitionedByOwnerEditionGenerationAndAuditEpoch() {
        val key = coverKey(1L, url)
        assertEquals(key, coverKey(1L, url))
        assertNotEquals(key, coverKey(null, url))
        assertNotEquals(key, coverKey(2L, url))
        for (field in listOf("v", "g", "a")) {
            assertNotEquals(key, coverKey(1L, url.replace("$field=", "${field}=2")))
        }
        assertFalse(InkOfflineMediaKeys.hasReadingContext(url))
        assertTrue(InkOfflineMediaKeys.hasReadingContext("$url&nodeId=chapter"))
        assertTrue(InkOfflineMediaKeys.hasReadingContext("$url&atNode=chapter"))
    }
}
