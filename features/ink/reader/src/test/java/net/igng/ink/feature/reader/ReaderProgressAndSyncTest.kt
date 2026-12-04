package net.igng.ink.feature.reader

import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkWorkDetailDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderProgressAndSyncTest {

    @Test
    fun dequeueBoundedVisibleRangesCapsAt20AndPreservesOverflow() {
        val queue = LinkedHashMap<String, Pair<Double, Double>>()
        for (i in 1..25) {
            queue["u_$i"] = 0.0 to 1.0
        }

        val firstBatch = ReadingHeartbeatProtocol.dequeueBoundedVisibleRanges(queue)
        assertEquals(20, firstBatch.size)
        assertEquals(5, queue.size)
        assertTrue(firstBatch.all { it.start >= 0.0 && it.end > it.start && it.end <= 1.0 })
        // Keeps the most recent 20 units first
        assertEquals("u_25", firstBatch.last().id)

        val secondBatch = ReadingHeartbeatProtocol.dequeueBoundedVisibleRanges(queue)
        assertEquals(5, secondBatch.size)
        assertTrue(queue.isEmpty())
    }

    @Test
    fun normalizeComicPositionUsesPageImageIdAndGuardsFolderWithoutPage() {
        val valid = ReadingHeartbeatProtocol.normalizeComicPosition(
            episodeNodeId = "ep_1",
            pageId = "pg_05",
            episodeKind = "FOLDER",
            offset = 0.0,
        )
        assertTrue(valid.canSendToServer)
        assertEquals("ep_1", valid.episodeNodeId)
        assertEquals("pg_05", valid.serverNodeId)
        assertNull(valid.blockId)
        assertEquals("pg_05", valid.toServerDto().nodeId)
        assertNull(valid.toServerDto().blockId)

        val folderWithoutPage = ReadingHeartbeatProtocol.normalizeComicPosition(
            episodeNodeId = "ep_1",
            pageId = null,
            episodeKind = "FOLDER",
        )
        assertFalse(folderWithoutPage.canSendToServer)

        val directImageNode = ReadingHeartbeatProtocol.normalizeComicPosition(
            episodeNodeId = "img_single",
            pageId = null,
            episodeKind = "IMAGE",
        )
        assertTrue(directImageNode.canSendToServer)
        assertEquals("img_single", directImageNode.serverNodeId)
    }

    @Test
    fun normalizeNovelPositionFiltersNonUnitBlockIds() {
        val validBlocks = setOf("blk_1", "blk_2")
        val valid = ReadingHeartbeatProtocol.normalizeNovelPosition(
            chapterNodeId = "ch_3",
            blockId = "blk_2",
            validUnitBlockIds = validBlocks,
            intraBlockOffset = 0.42,
        )
        assertTrue(valid.canSendToServer)
        assertEquals("ch_3", valid.serverNodeId)
        assertEquals("blk_2", valid.blockId)
        assertEquals(0.42, valid.offset, 0.0001)

        val invalidBlock = ReadingHeartbeatProtocol.normalizeNovelPosition(
            chapterNodeId = "ch_3",
            blockId = "blk_divider",
            validUnitBlockIds = validBlocks,
            intraBlockOffset = 0.5,
        )
        assertTrue(invalidBlock.canSendToServer)
        assertEquals("ch_3", invalidBlock.serverNodeId)
        assertNull(invalidBlock.blockId)
        assertEquals(0.0, invalidBlock.offset, 0.0001)
    }

    @Test
    fun remoteDivergenceDistinguishesIdleTimeoutFromCrossDeviceJump() {
        val ch3 = InkReadingPositionDto(nodeId = "ch_3", blockId = "blk_1", offset = 0.0)
        val ch4 = InkReadingPositionDto(nodeId = "ch_4", blockId = "blk_1", offset = 0.0)
        val ch9 = InkReadingPositionDto(nodeId = "ch_9", blockId = "blk_5", offset = 0.2)

        // Local session expired after 120s idle; server still holds our last confirmed ch_3 -> NOT divergent
        assertFalse(
            ReadingHeartbeatProtocol.isRemotePositionDivergent(
                serverPosition = ch3,
                lastConfirmedServerPos = ch3,
                attemptedPos = ch4,
            ),
        )

        // Another device jumped ahead to ch_9 -> DIVERGENT (must adopt cloud, never clobber)
        assertTrue(
            ReadingHeartbeatProtocol.isRemotePositionDivergent(
                serverPosition = ch9,
                lastConfirmedServerPos = ch3,
                attemptedPos = ch4,
            ),
        )

        // Same chapter, another device moved to a different paragraph -> DIVERGENT
        val ch3RemoteBlock = InkReadingPositionDto(nodeId = "ch_3", blockId = "blk_20", offset = 0.0)
        assertTrue(
            ReadingHeartbeatProtocol.isRemotePositionDivergent(
                serverPosition = ch3RemoteBlock,
                lastConfirmedServerPos = ch3,
                attemptedPos = InkReadingPositionDto(nodeId = "ch_3", blockId = "blk_2", offset = 0.0),
            ),
        )
    }

    @Test
    fun resumeResolverPrioritizesExplicitOfflineDirtyAndCloudCorrectly() {
        val comicWork = InkWorkDetailDto(
            id = 200,
            type = "GALLERY",
            nodes = listOf(
                InkDirectoryNodeDto(id = "ep_1", kind = "FOLDER", name = "第1话", order = 0),
                InkDirectoryNodeDto(id = "pg_11", kind = "IMAGE", parentId = "ep_1", name = "P1", order = 0),
                InkDirectoryNodeDto(id = "ep_2", kind = "FOLDER", name = "第2话", order = 1),
                InkDirectoryNodeDto(id = "pg_22", kind = "IMAGE", parentId = "ep_2", name = "P2", order = 1),
            ),
            readingSequence = listOf("ep_1", "ep_2"),
            position = InkReadingPositionDto(nodeId = "pg_22", blockId = null, offset = 0.0),
        )

        // 1. Explicit chapter pick from TOC overrides cloud resume
        val explicit = ReaderResumeResolver.resolveInitialTarget(
            explicitNode = true,
            routeNodeId = "ep_1",
            work = comicWork,
            localNodeId = "pg_22",
            localEpisodeNodeId = "ep_2",
            localBlockId = null,
            localOffset = 0.0,
            localPendingSync = true,
            authenticated = true,
            token = 1L,
        )
        assertEquals("ep_1", explicit.episodeNodeId)
        assertNull(explicit.restore)

        // 2. Online authenticated resume resolves comic server IMAGE page to episode + comicPageId
        val cloudResume = ReaderResumeResolver.resolveInitialTarget(
            explicitNode = false,
            routeNodeId = "ep_1",
            work = comicWork,
            localNodeId = "pg_11",
            localEpisodeNodeId = "ep_1",
            localBlockId = null,
            localOffset = 0.0,
            localPendingSync = false,
            authenticated = true,
            token = 2L,
        )
        assertEquals("ep_2", cloudResume.episodeNodeId)
        assertNotNull(cloudResume.restore)
        assertEquals("pg_22", cloudResume.restore!!.comicPageId)

        // 3. Unsynced offline local progress overrides stale work.position
        val offlineDirty = ReaderResumeResolver.resolveInitialTarget(
            explicitNode = false,
            routeNodeId = "ep_1",
            work = comicWork.copy(position = InkReadingPositionDto(nodeId = "pg_11")),
            localNodeId = "pg_22",
            localEpisodeNodeId = "ep_2",
            localBlockId = null,
            localOffset = 0.0,
            localPendingSync = true,
            authenticated = true,
            token = 3L,
        )
        assertEquals("ep_2", offlineDirty.episodeNodeId)
        assertEquals("pg_22", offlineDirty.restore?.comicPageId)

        // 4. Unread work defaults to first readable node
        val fresh = ReaderResumeResolver.resolveInitialTarget(
            explicitNode = false,
            routeNodeId = null,
            work = comicWork.copy(position = null),
            localNodeId = null,
            localEpisodeNodeId = null,
            localBlockId = null,
            localOffset = 0.0,
            localPendingSync = false,
            authenticated = true,
            token = 4L,
        )
        assertEquals("ep_1", fresh.episodeNodeId)
        assertNull(fresh.restore)
    }
}
