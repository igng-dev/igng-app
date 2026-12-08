package net.igng.ink.feature.reader

import net.igng.ink.core.data.InkClockCalibrator
import net.igng.ink.core.data.InkLocalReadHistoryLogic
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkCanonicalLocatorDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkLocalChapterDelta
import net.igng.ink.core.model.InkLocalReadRecord
import net.igng.ink.core.model.InkReadingConflictDto
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkReadingSyncResponseDto
import net.igng.ink.core.model.InkTextRunDto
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

    @Test
    fun clockCalibratorUsesMonotonicOffsetImmuneToWallClockDrift() {
        var monoMs = 10_000L
        var wallMs = 1_700_000_000_000L
        val cal = InkClockCalibrator(monoClockMs = { monoMs }, wallClockMs = { wallMs })

        // Before server sample -> LOW confidence
        val initial = cal.currentTiming()
        assertEquals("LOW", initial.clockConfidence)
        assertEquals(wallMs, initial.calibratedAtMs)

        // Anchor to server time, then jump wall clock backward by 2 hours while advancing monotonic clock by 45s
        cal.recordServerTime(1_796_700_000_000L)
        monoMs += 45_000L
        wallMs -= 7_200_000L
        val calibrated = cal.currentTiming()
        assertEquals("HIGH", calibrated.clockConfidence)
        assertEquals(1_796_700_045_000L, calibrated.calibratedAtMs)
    }

    @Test
    fun textQuoteExtractionAndL2SelfHealingLocateMovedOrRenamedBlocks() {
        val sentence = "熄灭七年之后，第一次出现不属于任何人的回声，沿着航道缓缓扩散。"
        val quote = extractTextQuote(sentence, 7)
        assertNotNull(quote)
        assertTrue(quote!!.exact.startsWith("第一次出现"))
        assertTrue(quote.prefix.endsWith("熄灭七年之后，"))

        val prefixAdded = "前文补充——"
        val editedBlocks = listOf(
            InkBodyBlockDto(id = "blk_intro", type = "text", runs = listOf(InkTextRunDto("序章。"))),
            InkBodyBlockDto(id = "blk_renamed", type = "text", runs = listOf(InkTextRunDto("$prefixAdded$sentence"))),
        )
        val healed = findBlockCharOffsetByQuote(editedBlocks, quote.prefix, quote.exact)
        assertNotNull(healed)
        assertEquals("blk_renamed", healed!!.first)
        assertEquals(prefixAdded.length + 7, healed.second)
    }

    @Test
    fun idleInactivityGuardStopsActiveCountingAfter120Seconds() {
        assertTrue(ReadingHeartbeatProtocol.isUserActiveWithinWindow(100_000L, 160_000L))
        assertTrue(ReadingHeartbeatProtocol.isUserActiveWithinWindow(100_000L, 220_000L))
        assertFalse(ReadingHeartbeatProtocol.isUserActiveWithinWindow(100_000L, 220_001L))
    }

    @Test
    fun localReadHistoryLogicMergesChapterDeltasAndAppliesSyncOutcomes() {
        val base = InkLocalReadRecord(
            workId = 101,
            title = "星海残卷",
            nodeId = "ch_1",
            episodeNodeId = "ch_1",
            pendingSync = true,
            localActiveMs = 60_000L,
            localPageTurns = 4,
            chapterDeltas = listOf(InkLocalChapterDelta(nodeId = "ch_1", maxCoverage = 60, activeSeconds = 60, completed = false)),
            updatedAtMs = 1000L,
        )
        val merged = InkLocalReadHistoryLogic.mergeRecord(
            existing = listOf(base),
            record = base.copy(
                nodeId = "ch_1",
                localActiveMs = 30_000L,
                localPageTurns = 3,
                chapterDeltas = listOf(InkLocalChapterDelta(nodeId = "ch_1", maxCoverage = 92, activeSeconds = 30, completed = true)),
            ),
            secondsDelta = 30,
            nowMs = 2000L,
        )
        assertEquals(1, merged.size)
        val rec = merged[0]
        assertEquals(92, rec.chapterDeltas.first { it.nodeId == "ch_1" }.maxCoverage)
        assertTrue(rec.chapterDeltas.first { it.nodeId == "ch_1" }.completed)

        // CONFLICT marks conflictPending = true and stores pendingConflict
        val conflictRes = InkReadingSyncResponseDto(
            workId = 101,
            status = "CONFLICT",
            cursorSeq = 9L,
            readingEpoch = 1,
            conflict = InkReadingConflictDto(
                reason = "DIVERGENT_INTENT",
                remoteDeviceName = "Chrome",
                remoteCursorSeq = 9L,
            ),
        )
        val afterConflict = InkLocalReadHistoryLogic.applySyncOutcome(merged, 101, 2000L, conflictRes)
        assertTrue(afterConflict[0].conflictPending)
        assertEquals("Chrome", afterConflict[0].pendingConflict?.remoteDeviceName)

        // ACCEPTED clears pendingSync, conflictPending, and offline deltas
        val acceptedRes = InkReadingSyncResponseDto(
            workId = 101,
            status = "ACCEPTED",
            cursorSeq = 10L,
            readingEpoch = 1,
            activeLocator = InkCanonicalLocatorDto(schema = 2, kind = "novel", nodeId = "ch_1", blockId = "b1", charOffset = 10),
        )
        val afterAccept = InkLocalReadHistoryLogic.applySyncOutcome(afterConflict, 101, 2000L, acceptedRes)
        assertFalse(afterAccept[0].pendingSync)
        assertFalse(afterAccept[0].conflictPending)
        assertEquals(10L, afterAccept[0].knownServerCursorSeq)
        assertTrue(afterAccept[0].chapterDeltas.isEmpty())
    }
}
