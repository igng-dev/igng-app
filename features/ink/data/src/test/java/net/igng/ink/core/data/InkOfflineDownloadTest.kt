package net.igng.ink.core.data

import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngJson
import net.igng.ink.core.model.InkFavoriteRequest
import net.igng.ink.core.model.InkAuthorBriefDto
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkCharacterDto
import net.igng.ink.core.model.InkCharacterIllustrationDto
import net.igng.ink.core.model.InkComicPageDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkDownloadStatus
import net.igng.ink.core.model.InkLoreContentDto
import net.igng.ink.core.model.InkLoreEntryDto
import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkNodeReviewStatusDto
import net.igng.ink.core.model.InkNodesBatchDto
import net.igng.ink.core.model.InkOfflineDownloadEstimate
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkTextRunDto
import net.igng.ink.core.model.InkWorkDetailDto
import net.igng.ink.core.model.InkWorkMetadataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkOfflineDownloadTest {

    private val endpoints = InkSiteEndpoints()
    private val fakePngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    private fun tempRoot(): File = Files.createTempDirectory("ink_offline_test_").toFile()

    private fun variant(workId: Int, id: String, nodeId: String? = null): String =
        endpoints.workMediaUrl(workId, id)!! + "?v=2&g=1&a=3" + (nodeId?.let { "&nodeId=$it" } ?: "")

    private fun sampleComicWork(workId: Int = 101): InkWorkDetailDto = InkWorkDetailDto(
        id = workId,
        type = "GALLERY",
        visibility = "PUBLIC",
        accessState = "ALLOW",
        offlineAllowed = true,
        mediaDelivery = listOf("cov1111", "char_portrait_1", "char_ill_unlocked", "lore_ill_unlocked",
            "char_ill_locked", "lore_ill_locked").associateWith {
            InkMediaDeliveryDto(url = variant(workId, it), cacheable = true, display = "IMAGE")
        },
        editionVersion = 2,
        revisionId = 2,
        metadata = InkWorkMetadataDto(
            title = "测试漫画",
            coverId = "cov1111",
            characters = listOf(
                InkCharacterDto(
                    id = "c1",
                    name = "主角",
                    mediaId = "char_portrait_1",
                    illustrations = listOf(
                        InkCharacterIllustrationDto(id = "ci1", locked = false, mediaId = "char_ill_unlocked"),
                        InkCharacterIllustrationDto(id = "ci2", locked = true, mediaId = "char_ill_locked"),
                    ),
                ),
            ),
            lore = listOf(
                InkLoreEntryDto(
                    id = "l1",
                    locked = false,
                    name = "世界观",
                    contents = listOf(
                        InkLoreContentDto(
                            id = "lc1",
                            locked = false,
                            illustrations = listOf(
                                InkCharacterIllustrationDto(id = "li1", locked = false, mediaId = "lore_ill_unlocked"),
                                InkCharacterIllustrationDto(id = "li2", locked = true, mediaId = "lore_ill_locked"),
                            ),
                        ),
                    ),
                ),
            ),
        ),
        author = InkAuthorBriefDto(id = 7, nickname = "测试作者"),
        coverUrl = variant(workId, "cov1111"),
        nodes = listOf(
            InkDirectoryNodeDto(id = "ep1", kind = "FOLDER", name = "第一话", order = 1, imageCount = 2),
            InkDirectoryNodeDto(id = "ep2", kind = "FOLDER", name = "第二话", order = 2, imageCount = 2),
            InkDirectoryNodeDto(id = "ep3", kind = "FOLDER", name = "被封禁话", order = 3, imageCount = 1),
        ),
        readingSequence = listOf("ep1", "ep2", "ep3"),
        reviews = mapOf(
            "ep1" to InkNodeReviewStatusDto("PASSED"),
            "ep2" to InkNodeReviewStatusDto("PASSED"),
            "ep3" to InkNodeReviewStatusDto("BANNED", "违规"),
        ),
    )

    private fun sampleComicEpisode(epId: String, mediaIds: List<String>, edition: Int = 2): InkNodeDetailDto =
        InkNodeDetailDto(
            editionVersion = edition,
            accessState = "ALLOW",
            revisionId = edition,
            node = InkNodePayloadDto(id = epId, kind = "FOLDER", name = epId),
            pages = mediaIds.mapIndexed { idx, mid ->
                InkComicPageDto(
                    id = "${epId}_p$idx",
                    name = "P${idx + 1}",
                    mediaId = mid,
                    url = "https://cdn.example.com/i/$mid.webp",
                )
            },
            mediaDelivery = mediaIds.associateWith { mid ->
                InkMediaDeliveryDto(url = variant(202, mid, epId), cacheable = true, display = "IMAGE")
            },
        )

    @Test
    fun shelfConsentIsExplicitEvenWhenOnlyADescendantIsRestricted() {
        val json = IgngJson.instance
        val warning = json.decodeFromString(InkWorkDetailDto.serializer(), """
            {"id":202,"favorite":false,"shelf_warning":true,"access_state":"WARNING",
            "cover_delivery":{"display":"IMAGE","url":"/api/v1/ink/works/202/media/cover"}}
        """.trimIndent())
        assertTrue(warning.needsShelfConfirmation)
        assertEquals("IMAGE", warning.coverDelivery?.display)
        assertTrue(warning.copy(accessState = "ALLOW").needsShelfConfirmation)
        assertFalse(warning.copy(favorite = true).needsShelfConfirmation)
        assertFalse(warning.copy(accessState = "ALLOW", shelfWarning = false).needsShelfConfirmation)
        val confirmed = json.encodeToString(InkFavoriteRequest.serializer(), InkFavoriteRequest(true, true))
        assertTrue(confirmed.contains("\"confirm_limited\":true"))
        val plain = json.encodeToString(InkFavoriteRequest.serializer(), InkFavoriteRequest(true))
        assertFalse(plain.contains("confirm_limited"))
    }

    @Test
    fun protectedComicRequiresPermissionToDownloadButNeverExpiresAfterCompletion() = runTest {
        val root = tempRoot()
        try {
            val until = System.currentTimeMillis() / 1000L + 3600L
            val allowed = InkNodeReviewStatusDto("LIMITED", accessState = "ALLOW")
            val work = sampleComicWork(202).copy(
                favorite = true, visibility = "PRIVATE", limited = true, offlineAllowed = false,
                protectedOfflineUntil = until, shelfWarning = true, moderation = allowed,
                reviews = mapOf("ep1" to allowed, "ep2" to allowed.copy(accessState = "WARNING"),
                    "ep3" to InkNodeReviewStatusDto("BANNED")),
            )
            assertTrue(work.permitsOffline)
            assertTrue(work.canDownloadNode("ep1"))
            assertFalse(work.canDownloadNode("ep2"))
            assertFalse(work.canDownloadNode("ep3"))
            assertFalse(work.permitsOnlinePreview)
            assertFalse(work.canPreviewNode("ep1"))
            assertFalse(work.copy(protectedOfflineUntil = 1L).permitsOffline)
            assertFalse(work.copy(accessState = "WARNING").permitsOffline)

            val pageURL = variant(202, "page1", "ep1")
            val image = InkMediaDeliveryDto(url = pageURL, cacheable = false, display = "IMAGE")
            val episode = sampleComicEpisode("ep1", listOf("page1")).copy(
                limited = true, review = allowed, mediaDelivery = mapOf("page1" to image),
            )
            assertFalse(episode.permitsOffline)
            assertFalse(episode.copy(accessState = "WARNING").permitsDownload(true))
            assertFalse(episode.copy(review = InkNodeReviewStatusDto("BANNED")).permitsDownload(true))
            val target = InkOfflineMediaCollector.collectChapterMediaTargets(202, episode, endpoints, true).single()
            assertEquals("$pageURL&offline=1", target.downloadUrl)
            assertEquals(InkOfflineMediaKeys.variantKey(pageURL), target.mediaId)
            val hidden = episode.copy(mediaDelivery = mapOf("page1" to image.copy(display = "WARN_IMAGE")))
            assertTrue(InkOfflineMediaCollector.collectChapterMediaTargets(202, hidden, endpoints, true).isEmpty())

            val storage = InkOfflineStorage(rootDir = root)
            assertTrue(runCatching { storage.saveWorkDetailSnapshot(work, null, null, emptyList()) }.isFailure)
            storage.saveWorkDetailSnapshot(work, 42L, null, emptyList())
            storage.writeMediaFileAtomic(202, target.mediaId) { file ->
                file.writeBytes(fakePngBytes)
                fakePngBytes.size.toLong()
            }
            assertNull(storage.mediaIndex.resolve(pageURL))
            storage.saveCompleteNode(202, episode, "第一话", listOf(target.mediaId))
            assertNotNull(storage.mediaIndex.resolve(pageURL))
            assertNotNull(storage.readNode(202, "ep1"))
            // Simulate upgrading a v3.32.1 download after its original grant elapsed.
            val detail = File(storage.workDir(202), "work_detail.json")
            detail.writeText(IgngJson.instance.encodeToString(InkWorkDetailDto.serializer(), work.copy(protectedOfflineUntil = 1L)))
            val restarted = InkOfflineStorage(rootDir = root)
            restarted.hydrateSync()
            assertNull(restarted.mediaIndex.resolve(pageURL))
            assertNotNull(restarted.downloadedImage(pageURL))
            assertNull(restarted.downloadedImage("$pageURL&g=changed"))
            restarted.warmIndexesAndSweepTempFiles()
            assertFalse(restarted.readWorkDetail(202)!!.permitsOffline)
            assertEquals(listOf("ep1"), restarted.downloadedDirectory(202)?.readingSequence)
            assertEquals(episode, restarted.readNode(202, "ep1"))
            assertNotNull(restarted.mediaIndex.resolve(pageURL))
            restarted.deleteWork(202)
            assertNull(restarted.mediaIndex.resolve(pageURL))
        } finally {
            root.deleteRecursively()
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun imageCooldownKeepsLongestRetryAfterEvenBeyondThirtySeconds() = runTest {
        val cooldown = InkMediaCooldown { testScheduler.currentTime }
        cooldown.record(45)
        cooldown.record(2)
        cooldown.awaitReady()
        assertEquals(45_000L, testScheduler.currentTime)
    }

    @Test
    fun exactVariantOnlyAndNoFallbackAcrossAccountsOrChapters() {
        val dir = tempRoot()
        try {
            val file = File(dir, "page.img").apply { writeBytes(fakePngBytes) }
            val index = InkOfflineMediaIndex()
            val url = variant(10, "abcdef1234", "chapter1")
            index.registerMedia(10, InkOfflineMediaKeys.variantKey(url), file)
            assertEquals(file, index.resolve(url))
            assertNull(index.resolve(url.replace("chapter1", "chapter2")))
            assertNull(index.resolve(url.replace("g=1", "g=2")))
            assertNull(index.resolve(variant(11, "abcdef1234", "chapter1")))
            assertNull(index.resolve("https://media.igng.net/i/abcdef1234.webp"))
            assertNull(index.resolve(url.replace("www.igng.net", "other.invalid")))
            assertEquals(3, listOf(null, 1L, 2L).map { InkOfflineStorage.accountDirectory(dir, it) }.distinct().size)
            index.replaceWorkEntries(10, mapOf(InkOfflineMediaKeys.variantKey(url) to file))
            assertEquals(file, index.resolve(url))
            index.removeWork(10)
            assertNull(index.resolve(url))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun denyNewDownloadsWithoutPositiveAuthorization() = runTest {
        val root = tempRoot()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            val work = sampleComicWork(202)
            val node = sampleComicEpisode("ep1", listOf("page1"))
            val image = node.mediaDelivery.getValue("page1")
            for (denied in listOf(work.copy(offlineAllowed = false), work.copy(accessState = null), work.copy(visibility = "PRIVATE"),
                work.copy(limited = true), work.copy(accessState = "WARNING"))) {
                assertTrue(runCatching { storage.saveWorkDetailSnapshot(denied, 9L, null, emptyList()) }.isFailure)
            }
            fun targets(payload: InkNodeDetailDto) =
                InkOfflineMediaCollector.collectChapterMediaTargets(202, payload, endpoints)
            assertEquals(1, targets(node).size)
            assertTrue(targets(node.copy(limited = true)).isEmpty())
            assertTrue(targets(node.copy(mediaDelivery = emptyMap())).isEmpty())
            for (entry in listOf(image.copy(display = "PENDING_PLACEHOLDER"), image.copy(cacheable = false),
                image.copy(url = "https://other.invalid/i/page1"))) {
                assertTrue(targets(node.copy(mediaDelivery = mapOf("page1" to entry))).isEmpty())
            }
            storage.saveWorkDetailSnapshot(work, 9L, null, emptyList())
            assertTrue(runCatching { storage.saveWorkDetailSnapshot(work.copy(limited = true), 9L, null, emptyList()) }.isFailure)
            assertEquals(work, storage.readWorkDetail(202))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendNewEditionWithoutReplacingDeletedChaptersOrRevisedPages() = runTest {
        val root = tempRoot()
        try {
            val storage = InkOfflineStorage(rootDir = root)
            val work = sampleComicWork()
            val old = sampleComicEpisode("ep1", listOf("img"))
            storage.saveWorkDetailSnapshot(work, 99L, "old-cover", listOf("art"))
            storage.saveCompleteNode(101, old, "第一话", emptyList())
            val newer = work.copy(
                editionVersion = 3, revisionId = 3,
                nodes = work.nodes.drop(1), readingSequence = listOf("ep2", "ep3"),
                metadata = work.metadata.copy(title = "改名"),
            )
            val next = sampleComicEpisode("ep2", listOf("new"), 3)
            val restarted = InkOfflineStorage(rootDir = root)
            restarted.saveWorkDetailSnapshot(newer, 99L, "new-cover", emptyList())
            restarted.saveCompleteNode(101, next, "第二话", emptyList(), authorization = newer)
            val revised = newer.copy(nodes = work.nodes, readingSequence = work.readingSequence)
            restarted.saveWorkDetailSnapshot(revised, 99L, "new-cover", emptyList())
            restarted.saveCompleteNode(101, sampleComicEpisode("ep1", listOf("changed"), 3), "新第一话", emptyList(), authorization = revised)
            assertEquals(old, restarted.readNode(101, "ep1"))
            assertEquals(next, restarted.readNode(101, "ep2"))
            assertEquals(listOf("ep1", "ep2"), restarted.downloadedDirectory(101)?.readingSequence)
            assertEquals(work.title, restarted.readWorkDetail(101)?.title)
            assertEquals("old-cover", restarted.readManifest(101)?.coverMediaId)
            assertEquals(listOf("art"), restarted.readManifest(101)?.supplementalMediaIds)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun galleryAllSelectsWholeAllowedEpisodesAndCountsEachChildPageOnce() {
        val original = sampleComicWork()
        val pages = (1..26).map {
            InkDirectoryNodeDto(id = "page$it", kind = "IMAGE", parentId = if (it <= 21) "ep1" else "ep2")
        }
        val work = original.copy(
            protectedOfflineUntil = System.currentTimeMillis() / 1000L + 30,
            limited = true, visibility = "PRIVATE", offlineAllowed = false,
            nodes = original.nodes + pages,
            reviews = original.reviews + ("ep1" to InkNodeReviewStatusDto("LIMITED", accessState = "ALLOW")),
        )
        val ids = work.readableDirectoryNodes().map { it.id }.filter { work.canDownloadNode(it) }
        assertEquals(listOf("ep1", "ep2"), ids)
        assertEquals(26, InkOfflineDownloadEstimate.estimate(work, ids, emptySet()).estimatedImageCount)
        assertEquals(5, InkOfflineDownloadEstimate.estimate(work, ids, setOf("ep1")).estimatedImageCount)
    }

    @Test
    fun imagePayloadValidationRejectsHtmlAndJson() {
        val html = "<!DOCTYPE html><html><body>502</body></html>".toByteArray()
        val jsonErr = "{\"error\":\"forbidden\"}".toByteArray()
        val webp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x20, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
        )
        assertFalse(InkOfflineMediaCollector.isValidImagePayload("text/html; charset=utf-8", html, html.size))
        assertFalse(InkOfflineMediaCollector.isValidImagePayload("application/json", jsonErr, jsonErr.size))
        assertFalse(InkOfflineMediaCollector.isValidImagePayload("application/octet-stream", html, html.size))
        assertTrue(InkOfflineMediaCollector.isValidImagePayload("image/webp", fakePngBytes, fakePngBytes.size))
        assertTrue(InkOfflineMediaCollector.isValidImagePayload("application/octet-stream", fakePngBytes, fakePngBytes.size))
        assertTrue(InkOfflineMediaCollector.isValidImagePayload(null, webp, webp.size))
    }

    @Test
    fun storageAtomicPersistenceCrashSweepAndGc() = runTest {
        val root = tempRoot()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            assertTrue(File(root, ".nomedia").exists())

            val work = sampleComicWork(101)
            storage.writeMediaFileAtomic(101, InkOfflineMediaKeys.variantKey(variant(101, "cov1111"))) { tmp -> tmp.writeBytes(fakePngBytes); fakePngBytes.size.toLong() }
            storage.writeMediaFileAtomic(101, "shared_img") { tmp -> tmp.writeBytes(fakePngBytes); fakePngBytes.size.toLong() }
            storage.writeMediaFileAtomic(101, "ep1_only") { tmp -> tmp.writeBytes(fakePngBytes); fakePngBytes.size.toLong() }
            storage.writeMediaFileAtomic(101, "ep2_only") { tmp -> tmp.writeBytes(fakePngBytes); fakePngBytes.size.toLong() }

            storage.saveWorkDetailSnapshot(
                work = work,
                downloadedByUserId = 99L,
                coverMediaId = InkOfflineMediaKeys.variantKey(variant(101, "cov1111")),
                supplementalMediaIds = emptyList(),
            )

            // Attempting to mark complete when referenced media is missing must throw
            val missingCheck = runCatching {
                storage.saveCompleteNode(101, sampleComicEpisode("ep1", listOf("missing_img")), "第一话", listOf("missing_img"))
            }
            assertTrue(missingCheck.isFailure)

            storage.saveCompleteNode(101, sampleComicEpisode("ep1", listOf("shared_img", "ep1_only")), "第一话", listOf("shared_img", "ep1_only"))
            storage.saveCompleteNode(101, sampleComicEpisode("ep2", listOf("shared_img", "ep2_only")), "第二话", listOf("shared_img", "ep2_only"))

            assertEquals(setOf("ep1", "ep2"), storage.downloadedNodeIds(101))
            assertNotNull(storage.readNode(101, "ep1"))
            assertNotNull(storage.readWorkDetail(101))

            // Simulate leftover .tmp file and fresh process restart
            val leftoverTmp = File(storage.workDir(101), "media/crashed.img.tmp").apply { writeBytes(fakePngBytes) }
            val restarted = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            restarted.hydrateSync()
            restarted.warmIndexesAndSweepTempFiles()
            assertFalse(leftoverTmp.exists())
            assertEquals(2, restarted.catalog.value[101]?.downloadedNodeCount)
            assertNotNull(restarted.mediaIndex.resolve(variant(101, "cov1111")))

            // Delete ep1: ep1_only must be GC'd, shared_img & ep2_only & cover must remain!
            restarted.deleteNodes(101, listOf("ep1"))
            assertEquals(setOf("ep2"), restarted.downloadedNodeIds(101))
            assertNull(restarted.readNode(101, "ep1"))
            assertFalse(restarted.mediaFile(101, "ep1_only").exists())
            assertTrue(restarted.mediaFile(101, "shared_img").exists())
            assertTrue(restarted.mediaFile(101, "ep2_only").exists())
            assertTrue(restarted.mediaFile(101, InkOfflineMediaKeys.variantKey(variant(101, "cov1111"))).exists())

            // Remote version advance sets hasUpdate without wiping offline chapters
            restarted.recordObservedRemoteVersion(101, editionVersion = 3, nodeCount = 5)
            assertTrue(restarted.catalog.value[101]?.hasUpdate == true)
            assertNotNull(restarted.readNode(101, "ep2"))

            // Deleting last remaining chapter cleans entire work
            restarted.deleteNodes(101, listOf("ep2"))
            assertFalse(restarted.hasWork(101))
            assertFalse(restarted.workDir(101).exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun downloadManagerDownloadsSupplementalSkipsBannedAndResumesMissingMedia() = runTest {
        val root = tempRoot()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            val original = sampleComicWork(202)
            val work = original.copy(nodes = original.nodes.map { it.copy(imageCount = 0) })
            val ep1 = sampleComicEpisode("ep1", listOf("p1a", "p1b"))
            val ep2 = sampleComicEpisode("ep2", listOf("p2a", "p2b"))
            val failP2bOnce = AtomicInteger(0)
            val downloadCounts = HashMap<String, Int>()
            val batchChunksSeen = mutableListOf<List<String>>()

            val gateway = object : InkOfflineRemoteGateway {
                override suspend fun fetchWorkDetail(workId: Int) = ApiResult.Success(work)
                override suspend fun fetchNodesBatch(workId: Int, nodeIds: List<String>): ApiResult<InkNodesBatchDto> {
                    batchChunksSeen.add(nodeIds)
                    val map = buildMap {
                        if ("ep1" in nodeIds) put("ep1", ep1)
                        if ("ep2" in nodeIds) put("ep2", ep2)
                    }
                    return ApiResult.Success(InkNodesBatchDto(editionVersion = 2, nodes = map))
                }
                override suspend fun fetchSingleNode(workId: Int, nodeId: String) =
                    ApiResult.Success(if (nodeId == "ep1") ep1 else ep2)
                override suspend fun downloadImageToFile(url: String, destFile: File): Long {
                    synchronized(downloadCounts) {
                        downloadCounts[url] = (downloadCounts[url] ?: 0) + 1
                    }
                    if (url.contains("p2b") && failP2bOnce.getAndIncrement() < 3) {
                        throw InkOfflineHttpStatusException(500, "simulated transient error")
                    }
                    destFile.writeBytes(fakePngBytes)
                    return fakePngBytes.size.toLong()
                }
            }

            val manager = InkOfflineDownloadManager(
                storage = storage,
                endpoints = endpoints,
                remote = gateway,
                network = object : InkNetworkInspector {
                    override fun isConnected() = true
                    override fun isMetered() = false
                },
                wifiOnlyProvider = { true },
                activeUserIdProvider = { 42L },
                appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                minFreeDiskBytes = 1L,
                chapterChunkSize = 1,
                mediaConcurrency = 2,
            )

            manager.enqueueDownload(202, work.title, work.type, listOf("ep1", "ep2", "ep3"))
            val totals = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
            manager.runPendingQueue { if (it.status == InkDownloadStatus.DOWNLOADING) totals.add(it.totalMediaCount) }
            assertEquals(setOf(4), totals)

            val afterFirst = manager.tasks.value[202]
            assertNotNull(afterFirst)
            assertEquals(InkDownloadStatus.PARTIAL_FAILED, afterFirst!!.status)
            assertEquals(listOf("ep1"), afterFirst.completedNodeIds)
            assertEquals(listOf("ep3"), afterFirst.skippedNodeIds)
            assertEquals(listOf("ep2"), afterFirst.failedNodeIds)
            // Chunk size 1 split ep1 and ep2 cleanly
            assertEquals(listOf(listOf("ep1"), listOf("ep2")), batchChunksSeen)
            // Unlocked supplemental media downloaded; locked supplemental NOT downloaded
            assertTrue(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "cov1111"))))
            assertTrue(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "char_portrait_1"))))
            assertTrue(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "char_ill_unlocked"))))
            assertTrue(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "lore_ill_unlocked"))))
            assertFalse(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "char_ill_locked"))))
            assertFalse(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "lore_ill_locked"))))
            // p2a already persisted from partial ep2 so resume won't re-fetch it
            assertTrue(storage.hasValidMedia(202, InkOfflineMediaKeys.variantKey(variant(202, "p2a", "ep2"))))
            val p2aCountBeforeResume = downloadCounts[variant(202, "p2a", "ep2")] ?: 0
            assertEquals(1, p2aCountBeforeResume)

            // Resume completes ep2 without re-downloading p2a
            manager.resumeDownload(202)
            manager.runPendingQueue()

            val afterResume = manager.tasks.value[202]
            assertEquals(InkDownloadStatus.COMPLETED, afterResume?.status)
            assertEquals(4, afterResume?.totalMediaCount)
            assertEquals(4, afterResume?.completedMediaCount)
            assertEquals(3, afterResume?.doneCount)
            assertEquals(setOf("ep1", "ep2"), storage.downloadedNodeIds(202))
            assertEquals(1, downloadCounts[variant(202, "p2a", "ep2")])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun downloadManagerWifiOnlyDeferralAndMeteredOverride() = runTest {
        val root = tempRoot()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            val novelWork = InkWorkDetailDto(
                id = 303,
                type = "MANUSCRIPT",
                visibility = "PUBLIC",
                accessState = "ALLOW",
                offlineAllowed = true,
                editionVersion = 1,
                metadata = InkWorkMetadataDto(title = "离线小说"),
                nodes = listOf(InkDirectoryNodeDto(id = "ch1", kind = "CHAPTER", name = "第一章", chars = 2500)),
                readingSequence = listOf("ch1"),
            )
            val ch1 = InkNodeDetailDto(
                accessState = "ALLOW",
                editionVersion = 1,
                node = InkNodePayloadDto(
                    id = "ch1",
                    kind = "CHAPTER",
                    name = "第一章",
                    blocks = listOf(InkBodyBlockDto(id = "b1", type = "text", runs = listOf(InkTextRunDto("正文内容")))),
                ),
            )
            val scheduledUnmeteredFlags = mutableListOf<Boolean>()
            val manager = InkOfflineDownloadManager(
                storage = storage,
                endpoints = endpoints,
                remote = object : InkOfflineRemoteGateway {
                    override suspend fun fetchWorkDetail(workId: Int) = ApiResult.Success(novelWork)
                    override suspend fun fetchNodesBatch(workId: Int, nodeIds: List<String>) =
                        ApiResult.Success(InkNodesBatchDto(editionVersion = 1, nodes = mapOf("ch1" to ch1)))
                    override suspend fun fetchSingleNode(workId: Int, nodeId: String) = ApiResult.Success(ch1)
                    override suspend fun downloadImageToFile(url: String, destFile: File): Long = 0L
                },
                network = object : InkNetworkInspector {
                    override fun isConnected() = true
                    override fun isMetered() = true
                },
                wifiOnlyProvider = { true },
                activeUserIdProvider = { null },
                scheduleBackgroundWorker = { reqUnmetered -> scheduledUnmeteredFlags.add(reqUnmetered) },
                appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                minFreeDiskBytes = 1L,
            )

            // Default metered enqueue waits for Wi-Fi
            manager.enqueueDownload(303, "离线小说", "MANUSCRIPT", listOf("ch1"), allowMeteredOnce = false)
            val waiting = manager.runPendingQueue()
            assertTrue(waiting)
            assertEquals(InkDownloadStatus.WAITING_WIFI, manager.tasks.value[303]?.status)
            assertTrue(scheduledUnmeteredFlags.last())

            // One-time cellular override runs immediately and finishes
            manager.resumeDownload(303, allowMeteredOnce = true)
            val stillWaiting = manager.runPendingQueue()
            assertFalse(stillWaiting)
            assertEquals(InkDownloadStatus.COMPLETED, manager.tasks.value[303]?.status)
            assertNotNull(storage.readNode(303, "ch1"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun downloadManagerLowStoragePausesSafely() = runTest {
        val root = tempRoot()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = endpoints)
            val manager = InkOfflineDownloadManager(
                storage = storage,
                endpoints = endpoints,
                remote = object : InkOfflineRemoteGateway {
                    override suspend fun fetchWorkDetail(workId: Int) = error("Should not fetch when low storage")
                    override suspend fun fetchNodesBatch(workId: Int, nodeIds: List<String>) = error("unused")
                    override suspend fun fetchSingleNode(workId: Int, nodeId: String) = error("unused")
                    override suspend fun downloadImageToFile(url: String, destFile: File): Long = error("unused")
                },
                network = object : InkNetworkInspector {
                    override fun isConnected() = true
                    override fun isMetered() = false
                },
                wifiOnlyProvider = { false },
                activeUserIdProvider = { null },
                appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                minFreeDiskBytes = Long.MAX_VALUE,
            )
            manager.enqueueDownload(404, "大部头漫画", "GALLERY", listOf("ep1"))
            manager.runPendingQueue()
            val state = manager.tasks.value[404]
            assertEquals(InkDownloadStatus.PAUSED, state?.status)
            assertTrue(state?.errorMessage?.contains("存储空间不足") == true)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun estimateAndOfflineBookmarkMergeBehaveAccurately() {
        val work = sampleComicWork(505)
        val est = InkOfflineDownloadEstimate.estimate(
            work = work,
            selectedNodeIds = listOf("ep1", "ep2", "ep3"),
            alreadyDownloadedIds = setOf("ep1"),
        )
        assertEquals(3, est.selectedCount)
        assertEquals(1, est.toDownloadCount)
        assertEquals(1, est.alreadyDownloadedCount)
        assertEquals(1, est.skippedBannedCount)
        assertEquals(2, est.estimatedImageCount)

        val cloud = listOf(
            InkBookmarkDto(id = 10L, workId = 505, nodeId = "ep1", pageId = "p1"),
            InkBookmarkDto(id = 11L, workId = 505, nodeId = "ep2", pageId = "p2"),
        )
        val pendingLocal = listOf(
            InkBookmarkDto(id = -1L, workId = 505, nodeId = "ep1", pageId = "p1", localOnly = true), // duplicate of cloud 10
            InkBookmarkDto(id = -2L, workId = 505, nodeId = "ep2", pageId = "p5", localOnly = true), // new offline bookmark
        )
        val merged = InkOfflineBookmarkLogic.mergeBookmarks(
            cloud = cloud,
            pendingLocal = pendingLocal,
            pendingDeleteIds = setOf(11L),
        )
        assertEquals(listOf(-2L, 10L), merged.map { it.id })
    }
}
