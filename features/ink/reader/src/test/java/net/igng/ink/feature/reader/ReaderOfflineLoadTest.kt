package net.igng.ink.feature.reader

import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import net.igng.core.data.IgngSwrCache
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngClientConfig
import net.igng.core.network.IgngHttpClient
import net.igng.ink.core.data.InkOfflineStorage
import net.igng.ink.core.data.InkWorkRepository
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkTextRunDto
import net.igng.ink.core.model.InkWorkDetailDto
import net.igng.ink.core.model.InkWorkMetadataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderOfflineLoadTest {

    @Test
    fun overlappingComicWindowsNeverRequestUncacheableGatewayPages() {
        val api = InkSiteEndpoints()
        val pages = (1..24).map { api.workMediaUrl(7, "page$it")!! }
        assertTrue(pages.windowed(4).flatMap(::prefetchableReaderImages).isEmpty())
        val reusable = "https://images.example.org/cover.webp"
        assertEquals(listOf(reusable), prefetchableReaderImages(pages + listOf(reusable, reusable)))
    }

    @Test
    fun offlineDownloadedChapterLoadsWithoutNetworkAndMissingFailsFast() = runBlocking {
        val root = Files.createTempDirectory("ink_reader_offline_test_").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val endpoints = InkSiteEndpoints()
            val storage = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            val work = InkWorkDetailDto(
                id = 77,
                visibility = "PUBLIC",
                accessState = "ALLOW",
                offlineAllowed = true,
                type = "MANUSCRIPT",
                editionVersion = 1,
                metadata = InkWorkMetadataDto(title = "无网测试小说"),
                nodes = listOf(
                    InkDirectoryNodeDto(id = "ch1", kind = "CHAPTER", name = "第一章", order = 1),
                    InkDirectoryNodeDto(id = "ch2", kind = "CHAPTER", name = "第二章", order = 2),
                ),
                readingSequence = listOf("ch1", "ch2"),
            )
            val ch1 = InkNodeDetailDto(
                accessState = "ALLOW",
                editionVersion = 1,
                node = InkNodePayloadDto(
                    id = "ch1",
                    kind = "CHAPTER",
                    name = "第一章",
                    blocks = listOf(
                        InkBodyBlockDto(id = "b1", type = "text", runs = listOf(InkTextRunDto("离线正文"))),
                    ),
                ),
            )
            storage.saveWorkDetailSnapshot(work, downloadedByUserId = null, coverMediaId = null, supplementalMediaIds = emptyList())
            storage.saveCompleteNode(77, ch1, "第一章", emptyList())

            val http = IgngHttpClient(
                config = IgngClientConfig(
                    clientId = InkSiteEndpoints.CLIENT_ID,
                    clientVersion = "3.22.0",
                    userAgent = "Test",
                    endpoints = endpoints,
                ),
                deviceIdProvider = { "test-device" },
                tokenProvider = { null },
            )
            val swrCache = IgngSwrCache(cacheScope = scope)
            val repo = InkWorkRepository(http = http, swrCache = swrCache, offlineStorage = storage)
            val loader = ReaderChapterLoader(
                workId = 77,
                repository = repo,
                scope = scope,
                mayPrefetch = { true },
                isNetworkConnected = { false },
            )

            // Downloaded chapter loads cleanly offline
            val hit = loader.load("ch1")
            assertTrue("Expected offline downloaded chapter to succeed", hit is ApiResult.Success)
            assertEquals("离线正文", (hit as ApiResult.Success).data.node.blocks.first().plainText())

            val downloaded = ReaderChapterLoader(
                workId = 77, repository = repo, scope = scope, mayPrefetch = { true },
                isNetworkConnected = { true }, localCopy = true,
            )
            repo.updateCachedNode(77, "ch1", ch1.copy(revisionId = 999))
            assertEquals(ch1, (downloaded.load("ch1", forceRefresh = true) as ApiResult.Success).data)
            assertEquals("reader.offline_not_downloaded", (downloaded.load("ch2") as ApiResult.Failure).error.errorCode)

            // Normal online entry must use the complete local body even if a different
            // speculative SWR payload exists. No new download grant is required.
            val online = ReaderChapterLoader(
                workId = 77, repository = repo, scope = scope, mayPrefetch = { false },
                isNetworkConnected = { true }, currentWork = { work },
            )
            val local = (online.load("ch1", speculative = true) as ApiResult.Success).data
            assertEquals(ch1.copy(fromDownload = true), local)
            assertTrue(online.load("ch1", forceRefresh = true, speculative = true) is ApiResult.Failure)
            val expired = work.copy(favorite = true, limited = true, protectedOfflineUntil = 1)
            assertTrue(expired.canReadDownloadedNode(ch1.copy(limited = true)))
            assertTrue(!expired.copy(favorite = false).canReadDownloadedNode(ch1.copy(limited = true)))
            assertTrue(!work.copy(editionVersion = 2).canReadDownloadedNode(ch1))
            assertTrue(!work.copy(accessState = "WARNING").canReadDownloadedNode(ch1))

            // Non-downloaded chapter fails immediately with clear offline message
            val miss = loader.load("ch2")
            assertTrue("Expected non-downloaded chapter to fail offline", miss is ApiResult.Failure)
            assertEquals("reader.offline_not_downloaded", (miss as ApiResult.Failure).error.errorCode)
        } finally {
            root.deleteRecursively()
        }
    }
}
