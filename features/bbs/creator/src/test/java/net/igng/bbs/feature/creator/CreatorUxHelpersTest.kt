package net.igng.bbs.feature.creator

import net.igng.bbs.core.model.SiteEndpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CreatorUxHelpersTest {

    @Test
    fun moveItemInListMovesForwardBackwardAndIgnoresOutOfBounds() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), moveItemInList(items, 0, 2))
        assertEquals(listOf("c", "a", "b", "d"), moveItemInList(items, 2, 0))
        assertEquals(items, moveItemInList(items, 1, 1))
        assertEquals(items, moveItemInList(items, -1, 2))
        assertEquals(items, moveItemInList(items, 1, 9))
    }

    @Test
    fun resolveMediaIdPreviewUrlHandlesBareHexPrefixedAndRelativeUrls() {
        val endpoints = SiteEndpoints(apiBaseUrl = "https://www.igng.net")
        assertNull(endpoints.resolveMediaIdPreviewUrl(""))
        assertNull(endpoints.resolveMediaIdPreviewUrl("   "))
        assertEquals(
            "https://www.igng.net/api/v1/media/med_abc/content",
            endpoints.resolveMediaIdPreviewUrl("abc"),
        )
        assertEquals(
            "https://www.igng.net/api/v1/media/med_abc/content?post_id=post_7",
            endpoints.resolveMediaIdPreviewUrl("med_abc", "post_7"),
        )
        assertEquals(
            "https://www.igng.net/api/v1/media/med_0123456789abcdef0123456789abcdef/content?post_id=post_7",
            endpoints.resolveMediaIdPreviewUrl("/api/media/files/0123456789abcdef0123456789abcdef/content", "post_7"),
        )
    }
}
