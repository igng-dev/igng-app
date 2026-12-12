package net.igng.bbs.feature.creator

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArticleScheduleTest {
    @Test
    fun planUsesBeijingEvenWhenDeviceIsElsewhere() {
        val local = LocalDateTime.of(2027, 1, 1, 0, 15)
        assertEquals("2026-12-31T16:15:00Z", local.asUtc())
        assertEquals(local, parsePlan(local.asUtc()))
        assertEquals("2027-01-01 00:15 北京时间", planText(local.asUtc()))
    }

    @Test
    fun missingOrBrokenTimeIsNotDisplayedAsAPlan() {
        assertNull(parsePlan(null))
        assertEquals("", planText("bad"))
    }
}
