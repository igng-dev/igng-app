package net.igng.ink.core.data

import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runTest
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngLocalJsonCache
import net.igng.core.data.IgngSwrCache
import net.igng.core.network.ApiResult
import net.igng.core.network.ConditionalJsonResponse
import net.igng.core.network.IgngClientConfig
import net.igng.core.network.IgngHttpClient
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLibraryFavoriteDto
import net.igng.ink.core.model.InkLocalReadRecord
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkNodeReviewStatusDto
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkWorkDetailDto
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkCacheLogicTest {
    @Test
    fun previouslySavedExcerptsDoNotBypassAChangedAncestorOrSession() {
        val chapter = InkDirectoryNodeDto(id = "ch", parentId = "vol")
        val volume = InkDirectoryNodeDto(id = "vol", kind = "FOLDER")
        val bookmark = InkBookmarkDto(workId = 11, nodeId = "ch", charOffset = 88, excerpt = "stored text")
        val passed = InkNodeReviewStatusDto("PASSED")
        val work = InkWorkDetailDto(id = 11, nodes = listOf(volume, chapter), accessState = "ALLOW",
            reviews = mapOf("ch" to passed, "vol" to passed))
        val entries = listOf(bookmark, bookmark.copy(workId = 12), bookmark.copy(nodeId = "gone"))
        assertEquals(listOf(bookmark), work.visibleBookmarks(entries))
        assertTrue(work.copy(accessState = "WARNING").visibleBookmarks(entries).isEmpty())
        fun withVolume(review: InkNodeReviewStatusDto) = work.copy(reviews = work.reviews + ("vol" to review))
        for (blocked in listOf("BANNED", "HIDDEN", "LIMITED")) {
            assertTrue(withVolume(InkNodeReviewStatusDto(blocked)).visibleBookmarks(entries).isEmpty())
        }
        val allowed = withVolume(InkNodeReviewStatusDto("LIMITED", accessState = "ALLOW"))
        assertFalse(allowed.mayKeepExcerpt("ch"))
        assertEquals(listOf(bookmark.copy(excerpt = "")), allowed.visibleBookmarks(entries))
        assertEquals("", work.copy(visibility = "PRIVATE").visibleBookmarks(entries).single().excerpt)
    }


    private fun testHttpClient(handler: Interceptor): IgngHttpClient = IgngHttpClient(
        config = IgngClientConfig(
            clientId = InkSiteEndpoints.CLIENT_ID,
            clientVersion = "3.15.2",
            userAgent = "IGNGInk-Android/3.15.2",
            endpoints = InkSiteEndpoints(),
        ),
        deviceIdProvider = { "dev_ink_cache_test" },
        tokenProvider = { "test_token" },
        extraInterceptor = handler,
    )

    @Test
    fun completedDownloadOnlyChecksTheSmallProjectionAndNeverOverwritesSavedBytes() = runTest {
        val root = Files.createTempDirectory("ink_download_probe").toFile()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = InkSiteEndpoints())
            val requests = mutableListOf<String>()
            var edition = 2
            var denied = false
            var localShown = false
            val http = testHttpClient { chain ->
                val req = chain.request()
                val probe = req.url.queryParameter("cover_only") == "true"
                requests += if (probe) "probe" else "detail"
                val body = when {
                    denied -> """{"error":{"code":"ink.work_not_found","message":"gone"}}"""
                    probe -> """{"viewer_id":8,"edition_version":$edition,"visibility":"PUBLIC","favorite":false,"limited":false}"""
                    else -> """{"id":101,"edition_version":$edition,"access_state":"ALLOW"}"""
                }
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                    .code(if (denied) 404 else 200).message("Fixture")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }
            val repo = InkWorkRepository(http, IgngSwrCache(cacheScope = backgroundScope), storage)
            val work = InkWorkDetailDto(id = 101, editionVersion = 2, offlineAllowed = true, accessState = "ALLOW",
                nodes = listOf(InkDirectoryNodeDto(id = "ch")), readingSequence = listOf("ch"))
            storage.saveWorkDetailSnapshot(work, 8L, null, emptyList())
            assertEquals(null, repo.openDownloadedWork(101) { error("Incomplete download") })
            assertTrue(requests.isEmpty())
            val node = InkNodeDetailDto(editionVersion = 2, accessState = "ALLOW", node = InkNodePayloadDto(id = "ch"))
            storage.saveCompleteNode(101, node, "chapter", emptyList())
            val hit = repo.openDownloadedWork(101) {
                assertTrue(requests.isEmpty())
                localShown = it.fromDownload
            }
            assertTrue(localShown)
            assertTrue((hit as ApiResult.Success).data.fromDownload)
            assertEquals(listOf("probe"), requests)

            edition++
            val changed = repo.openDownloadedWork(101) {}
            assertEquals(3, (changed as ApiResult.Success).data.editionVersion)
            assertFalse(changed.data.fromDownload)
            assertEquals(listOf("probe", "probe", "detail"), requests)
            denied = true
            assertTrue(repo.openDownloadedWork(101) {} is ApiResult.Failure)
            assertEquals(node, storage.readNode(101, "ch"))
            assertEquals(work, storage.readWorkDetail(101))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun privateShelfDownloadChecksViewerAndShelfBeforeReusingRestrictedContent() = runTest {
        val root = Files.createTempDirectory("ink_protected_probe").toFile()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = InkSiteEndpoints())
            val work = InkWorkDetailDto(id = 101, visibility = "PRIVATE", accessState = "ALLOW",
                favorite = true, limited = true, protectedOfflineUntil = Long.MAX_VALUE,
                nodes = listOf(InkDirectoryNodeDto(id = "ch")), readingSequence = listOf("ch"))
            storage.saveWorkDetailSnapshot(work, 8L, null, emptyList())
            val node = InkNodeDetailDto(limited = true, accessState = "ALLOW", node = InkNodePayloadDto(id = "ch"))
            storage.saveCompleteNode(101, node, "chapter", emptyList())
            var viewer = 8
            var favorite = true
            var details = 0
            val http = testHttpClient { chain ->
                val req = chain.request()
                val body = if (req.url.queryParameter("cover_only") == "true") {
                    """{"viewer_id":$viewer,"edition_version":1,"visibility":"PRIVATE","favorite":$favorite,"limited":true}"""
                } else {
                    details++
                    """{"id":101,"access_state":"WARNING","limited":true}"""
                }
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }
            val repo = InkWorkRepository(http, IgngSwrCache(cacheScope = backgroundScope), storage)
            suspend fun open() = (repo.openDownloadedWork(101) { error("No known shelf entry") } as ApiResult.Success).data
            val stored = open()
            assertTrue(stored.fromDownload)
            assertTrue(stored.copy(protectedOfflineUntil = 1).canOpenDownloadSheet)
            assertFalse(stored.copy(protectedOfflineUntil = 1).canDownloadNode("ch"))
            assertEquals(0, details)
            favorite = false
            assertTrue(open().requiresWarning)
            favorite = true
            viewer = 9
            assertTrue(open().requiresWarning)
            assertEquals(2, details)
            assertEquals(node, storage.readNode(101, "ch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun signedInDiscoveryAndCoverRequestsCarryViewerAndOnlyExplicitAcknowledgement() = runTest {
        val swr = IgngSwrCache(cacheScope = backgroundScope)
        var calls = 0
        val http = testHttpClient { chain ->
            val req = chain.request()
            assertTrue(req.header("Authorization")?.startsWith("Bearer ") == true)
            val ack = req.header("X-IGNG-Review-Ack")
            val body = when (calls++) {
                0 -> {
                    assertEquals("next", req.url.queryParameter("cursor"))
                    """{"works":[]}"""
                }
                1 -> {
                    assertEquals("query", req.url.queryParameter("q"))
                    """{"works":[]}"""
                }
                2 -> {
                    assertEquals("true", req.url.queryParameter("cover_only"))
                    assertEquals(null, ack)
                    """{"cover_delivery":{"display":"WARN_IMAGE","warning_challenge":"challenge"}}"""
                }
                else -> {
                    assertEquals("true", req.url.queryParameter("cover_only"))
                    assertEquals("challenge", ack)
                    """{"cover_delivery":{"display":"IMAGE","url":"/api/v1/ink/works/11/media/avatar"}}"""
                }
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(body.toResponseBody("application/json".toMediaType())).build()
        }
        val discover = InkDiscoverRepository(http, swr)
        assertTrue(discover.listWorks(cursor = "next") is ApiResult.Success)
        assertTrue(discover.listWorksConditional(q = "query") is ApiResult.Success)
        val repo = InkWorkRepository(http, swr)
        val warning = (repo.getCover(11) as ApiResult.Success).data.coverDelivery
        assertFalse(repo.confirmReading(11, null, "cover"))
        assertFalse(repo.shouldRecheckCover(11))
        assertTrue(repo.confirmReading(11, warning?.warningChallenge, "cover"))
        assertEquals("IMAGE", (repo.getCover(11) as ApiResult.Success).data.coverDelivery?.display)
        assertTrue(repo.shouldRecheckCover(11))
        assertFalse(repo.shouldRecheckCover(12))
        assertEquals(4, calls)
    }

    @Test
    fun shelfMergesCursorsWithoutLosingRevocationsOrReusingFirstPageEtag() = runTest {
        val swr = IgngSwrCache(cacheScope = backgroundScope)
        val repo = InkLibraryRepository(testHttpClient { chain ->
            val req = chain.request()
            val body = when (req.url.queryParameter("cursor")) {
                null -> """{"favorites":[{"id":1},{"id":2,"visibility":"PRIVATE","limited":true,"available":true}],
                    "personal_works":[{"id":1,"title":"旧记录","is_owner":true},{"id":2,"is_owner":true,"limited":true},{"id":5,"is_owner":true}],
                    "progress":[{"work":{"id":1}}],"following_updates":[{"id":8},{"id":1}],"next_cursor":"more"}"""
                "more" -> """{"favorites":[{"id":1,"available":false},{"id":3}],
                    "personal_works":[{"id":5,"is_owner":true},{"id":6,"visibility":"PARTIAL"},{"id":7,"available":false}],
                    "progress":[{"work":{"id":1,"available":false}},{"work":{"id":3}}]}"""
                else -> error("Unexpected cursor")
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                .code(200).header("ETag", "page").message("Fixture").body(body.toResponseBody("application/json".toMediaType())).build()
        }, swr)
        val result = (repo.getLibraryConditional(null) as ApiResult.Success).data as ConditionalJsonResponse.Modified
        assertEquals(null, result.etag)
        assertEquals(listOf(1, 2, 3), result.data.favorites.map { it.id })
        assertEquals(listOf(1, 3), result.data.progress.map { it.work.id })
        assertEquals(8, result.data.followingUpdates.single().id)
        assertEquals(listOf(2, 5), result.data.personalBooks(owned = true).map { it.id })
        assertEquals(listOf(6), result.data.personalBooks(owned = false).map { it.id })
        assertEquals("该作品已不可访问", result.data.personalWorks.first { it.id == 1 }.title)
        assertFalse(result.data.allowsResume(7))
        assertFalse(result.data.allowsResume(1))
        assertTrue(result.data.allowsResume(2))
    }

    @Test
    fun shelfRejectsPaginationCyclesAndSessionChanges() = runTest {
        for (changeUser in listOf(false, true)) {
            val swr = IgngSwrCache(cacheScope = backgroundScope)
            var calls = 0
            val repo = InkLibraryRepository(testHttpClient { chain ->
                check(++calls <= 2)
                if (changeUser && calls == 2) swr.updateSessionStamp("different-user")
                val payload = if (changeUser && calls == 2) "{}" else """{"next_cursor":"same"}"""
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("Fixture").body(payload.toResponseBody("application/json".toMediaType())).build()
            }, swr)
            assertTrue(repo.getLibraryConditional(null) is ApiResult.Failure)
            assertEquals(2, calls)
        }
    }

    @Test
    fun readerBundleUsesBooleanSwitchForBothOrdinaryAndRestrictedBooks() = runTest {
        val swr = IgngSwrCache(cacheScope = backgroundScope)
        val repo = InkWorkRepository(testHttpClient { chain ->
            val request = chain.request()
            val node = request.url.queryParameter("node_id")
            assertEquals(if (node == "guest") "false" else "true", request.url.queryParameter("include_bookmarks"))
            val body = if (node == "limited") {
                """{"work":{"id":101,"access_state":"WARNING","warning_challenge":"confirm"},"bookmarks":[]}"""
            } else {
                """{"work":{"id":101,"access_state":"ALLOW"},"node":{"node":{"id":"$node"},"access_state":"ALLOW"},"bookmarks":[]}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(body.toResponseBody("application/json".toMediaType())).build()
        }, swr)
        val normal = (repo.getReaderBundle(101, "normal", includeBookmarks = true) as ApiResult.Success).data
        assertEquals("normal", normal.node?.node?.id)
        assertFalse(normal.work.requiresWarning)
        val limited = (repo.getReaderBundle(101, "limited", includeBookmarks = true) as ApiResult.Success).data
        assertTrue(limited.work.requiresWarning)
        assertTrue(repo.getReaderBundle(101, "guest") is ApiResult.Success)
    }

    @Test
    fun bundleChangesEvictPreviewsButKeepDownloadedCopiesAndUnrelatedWorks() = runTest {
        val root = Files.createTempDirectory("ink_bundle_access").toFile()
        try {
            val storage = InkOfflineStorage(rootDir = root, endpoints = InkSiteEndpoints())
            val swr = IgngSwrCache(cacheScope = backgroundScope)
            val ids = listOf("first", "second")
            val work = InkWorkDetailDto(id = 101, accessState = "ALLOW", offlineAllowed = true,
                nodes = ids.map { InkDirectoryNodeDto(id = it) })
            val nodes = ids.map { InkNodeDetailDto(node = InkNodePayloadDto(id = it), accessState = "ALLOW") }
            var status = 404
            var code = "ink.node_not_found"
            val repo = InkWorkRepository(testHttpClient { chain ->
                val payload = if (status == 200) {
                    """{"work":{"id":101,"access_state":"ALLOW","offline_allowed":true,"nodes":[{"id":"first"},{"id":"second"}]},"node":{"node":{"id":"first"},"access_state":"ALLOW","revision_id":2}}"""
                } else """{"error":{"code":"$code","message":"test denial"}}"""
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("Fixture").body(payload.toResponseBody("application/json".toMediaType())).build()
            }, swr, storage)
            suspend fun save() {
                storage.saveWorkDetailSnapshot(work, 8L, null, emptyList())
                for (node in nodes) {
                    storage.saveCompleteNode(101, node, node.node.id, emptyList())
                    repo.updateCachedNode(101, node.node.id, node)
                }
            }
            save()
            repo.updateCachedNode(102, "first", nodes.first())
            assertTrue(repo.getReaderBundle(101, "first") is ApiResult.Failure)
            assertEquals(ids.toSet(), storage.downloadedNodeIds(101))
            assertTrue(repo.peekNode(101, "first") == null)
            assertNotNull(repo.peekNode(101, "second"))
            save()
            status = 200
            assertTrue(repo.getReaderBundle(101, "first") is ApiResult.Success)
            assertEquals(ids.toSet(), storage.downloadedNodeIds(101))
            assertEquals(2, repo.peekNode(101, "first")?.revisionId)
            for ((denied, reason) in listOf(404 to "ink.work_not_found", 403 to "ink.work_forbidden", 410 to "gone")) {
                status = denied
                code = reason
                save()
                assertTrue(repo.getReaderBundle(101, "first") is ApiResult.Failure)
                assertTrue(repo.peekNode(101, "second") == null)
                assertTrue(repo.hydrateNode(101, "first") == null)
                assertNotNull(storage.readWorkDetail(101))
                assertEquals(nodes.last(), InkOfflineStorage(rootDir = root, endpoints = InkSiteEndpoints()).readNode(101, "second"))
                assertNotNull(repo.peekNode(102, "first"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun scrollPromptFollowsTheCurrentChapterAndEachAncestorWithoutGrantingDownloads() {
        val work = InkWorkDetailDto(id = 5, accessState = "ALLOW", offlineAllowed = true, nodes = listOf(
            InkDirectoryNodeDto(id = "vol"), InkDirectoryNodeDto(id = "ch", parentId = "vol")))
        val allowed = InkNodeReviewStatusDto("LIMITED", accessState = "ALLOW")
        val pending = InkNodeReviewStatusDto("LIMITED", accessState = "WARNING")
        val approved = work.copy(reviews = mapOf("vol" to allowed, "ch" to allowed))
        assertFalse(approved.needsChapterPrompt("ch"))
        assertFalse(approved.canDownloadNode("ch"))
        assertTrue(work.copy(reviews = mapOf("vol" to pending, "ch" to allowed)).needsChapterPrompt("ch"))
        assertTrue(work.copy(reviews = mapOf("vol" to allowed, "ch" to pending)).needsChapterPrompt("ch"))
        assertTrue(work.copy(reviews = mapOf("ch" to InkNodeReviewStatusDto("LIMITED"))).needsChapterPrompt("ch"))
    }

    @Test
    fun directoryRefreshRetainsOnlyTheSamePublicTextForOfflineFallback() = runTest {
        val swr = IgngSwrCache(cacheScope = backgroundScope)
        val plain = InkNodeDetailDto(accessState = "ALLOW", node = InkNodePayloadDto(id = "next"))
        val key = InkCacheKeys.nodeDetail(5, "next")
        var level = "PASSED"
        val repo = InkWorkRepository(testHttpClient { chain ->
            val json = """{"id":5,"access_state":"ALLOW","offline_allowed":true,"nodes":[{"id":"next"}],"reviews":{"next":{"level":"$level"}}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody("application/json".toMediaType())).build()
        }, swr)
        repo.updateCachedNode(5, "next", plain)
        swr.markKeyStale(key)
        assertTrue(repo.getWorkDetail(5) is ApiResult.Success)
        assertEquals(plain, repo.peekNode(5, "next"))
        assertEquals(null, repo.peekFreshNode(5, "next"))
        for (invalid in listOf(plain.copy(mediaUrls = mapOf("a" to "/media/a")), plain.copy(editionVersion = 2),
            plain.copy(limited = true), plain.copy(accessState = "WARNING"))) {
            repo.updateCachedNode(5, "next", invalid)
            assertTrue(repo.getWorkDetail(5) is ApiResult.Success)
            assertEquals(null, repo.peekNode(5, "next"))
        }
        level = "LIMITED"
        repo.updateCachedNode(5, "next", plain)
        assertTrue(repo.getWorkDetail(5) is ApiResult.Success)
        assertEquals(null, repo.peekNode(5, "next"))
    }

    @Test
    fun coldTextNeedsAnExplicitFreshVerdictInTheSameSession() = runTest {
        val root = Files.createTempDirectory("ink_cold_text").toFile()
        try {
            val disk = IgngLocalJsonCache(root)
            val stamp = "u43:e:7:ACTIVE"
            val volume = InkDirectoryNodeDto(id = "vol", kind = "FOLDER")
            val chapter = InkDirectoryNodeDto(id = "ch", parentId = "vol")
            val work = InkWorkDetailDto(id = 5, accessState = "ALLOW", offlineAllowed = true, nodes = listOf(volume, chapter),
                reviews = mapOf("ch" to InkNodeReviewStatusDto("PASSED")))
            val plain = InkNodeDetailDto(accessState = "ALLOW", node = InkNodePayloadDto(id = "ch"))
            val key = InkCacheKeys.nodeDetail(5, "ch")
            fun cache(session: String = stamp) = IgngSwrCache(contentDiskCache = disk, cacheScope = backgroundScope)
                .also { it.updateSessionStamp(session) }
            val client = testHttpClient { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(403).message("Denied")
                    .body("""{"error":{"code":"ink.work_forbidden","message":"denied"}}"""
                        .toResponseBody("application/json".toMediaType())).build()
            }
            suspend fun write(node: InkNodeDetailDto = plain, age: Long = 0L) {
                cache().put(key, node, fetchedAtMs = System.currentTimeMillis() - age,
                    diskCodec = InkDiskCodecs.chapterNode(5, "ch", stamp))
                backgroundScope.coroutineContext.job.children.toList().joinAll()
            }
            suspend fun refuse(directory: InkWorkDetailDto? = work, session: String = stamp) {
                val reader = InkWorkRepository(client, cache(session))
                assertEquals(null, reader.hydrateNode(5, "ch", directory))
                assertEquals(null, reader.peekNode(5, "ch"))
            }
            write()
            refuse(null)
            refuse(work.copy(visibility = "PRIVATE"))
            refuse(work.copy(reviews = emptyMap()))
            refuse(work.copy(reviews = work.reviews + ("vol" to InkNodeReviewStatusDto("LIMITED"))))
            refuse(work.copy(editionVersion = 2))
            refuse(session = "u43:e:8:ACTIVE")
            refuse(session = "u44:e:7:ACTIVE")
            val reader = InkWorkRepository(client, cache())
            assertEquals(plain, reader.hydrateNode(5, "ch", work))
            assertTrue(reader.getReaderBundle(5, "ch") is ApiResult.Failure)
            refuse()
            write(age = 16_000L)
            refuse()
            for (bad in listOf(plain.copy(limited = true), plain.copy(accessState = "WARNING"),
                plain.copy(mediaUrls = mapOf("x" to "/media/x")), plain.copy(redirectNodeId = "other"),
                plain.copy(node = InkNodePayloadDto(id = "other")))) {
                write(bad)
                refuse()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun reuseIsBoundToTheCurrentPublicEditionAndEveryParent() = runTest {
        val swr = IgngSwrCache(cacheScope = backgroundScope)
        val repo = InkWorkRepository(testHttpClient { error("no network expected") }, swr)
        val volume = InkDirectoryNodeDto(id = "vol", kind = "FOLDER")
        val chapter = InkDirectoryNodeDto(id = "ch", parentId = "vol")
        val work = InkWorkDetailDto(id = 5, accessState = "ALLOW", offlineAllowed = true, nodes = listOf(volume, chapter))
        val plain = InkNodeDetailDto(accessState = "ALLOW", node = InkNodePayloadDto(id = "ch"))
        fun reuse(w: InkWorkDetailDto = work) = repo.peekRecentPublicText(5, "ch", w)
        repo.updateCachedNode(5, "ch", plain)
        assertEquals(plain, reuse())
        val onlineOnly = work.copy(offlineAllowed = false)
        assertFalse(onlineOnly.canDownloadNode("ch"))
        assertTrue(onlineOnly.canPreviewNode("ch"))
        assertEquals(plain, reuse(onlineOnly))
        assertEquals(null, reuse(work.copy(editionVersion = 2)))
        assertEquals(null, reuse(work.copy(accessState = "WARNING")))
        assertEquals(null, reuse(work.copy(visibility = "PRIVATE")))
        assertEquals(null, reuse(work.copy(nodes = listOf(chapter))))
        assertEquals(null, reuse(work.copy(nodes = listOf(chapter, volume.copy(parentId = "ch")))))
        for (level in listOf("LIMITED", "BANNED", "HIDDEN")) {
            val parentRestricted = work.copy(reviews = mapOf("vol" to InkNodeReviewStatusDto(level)))
            assertFalse(parentRestricted.canDownloadNode("ch"))
            assertEquals(null, reuse(parentRestricted))
        }
        for (node in listOf(plain.copy(accessState = "WARNING"), plain.copy(limited = true),
            plain.copy(mediaUrls = mapOf("media" to "/attachment")))) {
            repo.updateCachedNode(5, "ch", node)
            assertEquals(null, reuse())
        }
        repo.updateCachedNode(5, "ch", plain)
        swr.markKeyStale(InkCacheKeys.nodeDetail(5, "ch"))
        assertEquals(null, reuse())
    }

    @Test
    fun cachePoliciesAndDiskBucketsMatchDesign() {
        assertEquals(300_000L, InkCachePolicies.Shelf.freshTtlMs)
        assertEquals(900_000L, InkCachePolicies.Bootstrap.freshTtlMs)
        assertEquals(900_000L, InkCachePolicies.Explore.freshTtlMs)
        assertEquals(1_800_000L, InkCachePolicies.Recommend.freshTtlMs)
        assertEquals(21_600_000L, InkCachePolicies.Tags.freshTtlMs)
        assertEquals(86_400_000L, InkCachePolicies.Node.freshTtlMs)

        // Core user-only buckets opt in to persistent filesDir storage
        assertTrue(InkDiskCodecs.LIBRARY.allowUserOnlyDisk)
        assertFalse(InkDiskCodecs.LIBRARY.useContentDisk)
        assertTrue(InkDiskCodecs.LIBRARY_STATS_30.allowUserOnlyDisk)
        assertTrue(InkDiskCodecs.FOLLOWING_AUTHORS.allowUserOnlyDisk)
        assertTrue(InkDiskCodecs.MODERATION.allowUserOnlyDisk)

        // Heavy content buckets route into bounded cacheDir LRU
        assertTrue(InkDiskCodecs.workDetail(101).useContentDisk)
        assertTrue(InkDiskCodecs.chapterNode(101, "ch_1", "guest:e:0").useContentDisk)
        assertTrue(InkDiskCodecs.authorPage(12).useContentDisk)
        assertTrue(InkDiskCodecs.essays(101).useContentDisk)
        assertTrue(InkDiskCodecs.essayDetail(101, 5).useContentDisk)
        assertTrue(InkDiskCodecs.materialRepoTree(101).useContentDisk)
        assertTrue(InkDiskCodecs.materialRepoFile(101, "docs/world/timeline.md").useContentDisk)
    }

    @Test
    fun libraryOptimisticMutationsUpdateMemoryAndPersistAcrossRestart() = runTest {
        val coreDir = Files.createTempDirectory("ink-lib-opt-test").toFile()
        try {
            val now = AtomicLong(2_000_000L)
            val disk = IgngLocalJsonCache(coreDir)
            val swr = IgngSwrCache(diskCache = disk, clockMs = { now.get() }, cacheScope = backgroundScope)
            swr.updateSessionStamp(IgngSwrCache.buildSessionStamp(42L, 1, "ACTIVE"))
            val http = testHttpClient { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{\"ok\":true}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            val repo = InkLibraryRepository(http, swr)

            val initial = InkLibraryDto(
                favorites = listOf(
                    InkLibraryFavoriteDto(
                        id = 101,
                        title = "星海残卷",
                        editionVersion = 5,
                        hasUpdate = true,
                        nodeCount = 24,
                        firstNodeId = "ch_1",
                    ),
                    InkLibraryFavoriteDto(
                        id = 102,
                        title = "雨季纸船",
                        type = "GALLERY",
                        editionVersion = 3,
                        hasUpdate = false,
                        nodeCount = 12,
                        firstNodeId = "ep_1",
                    ),
                ),
            )
            swr.put(
                key = InkCacheKeys.LIBRARY,
                data = initial,
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf(InkCacheTags.LIBRARY),
                diskCodec = InkDiskCodecs.LIBRARY,
                etag = "\"ink-lib-u42-initial\"",
            )
            swr.put(
                key = InkCacheKeys.workDetail(101),
                data = InkWorkDetailDto(id = 101, type = "MANUSCRIPT"),
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf(InkCacheTags.WORKS, InkCacheTags.work(101)),
                diskCodec = InkDiskCodecs.workDetail(101),
            )

            // 1. Optimistic reading progress bubbles work 101 to top, clears update dot & patches cached workDetail.position
            repo.optimisticUpdateReadingProgress(
                workId = 101,
                workTitle = "星海残卷",
                workType = "MANUSCRIPT",
                coverUrl = null,
                authorName = "星海记书人",
                nodeId = "ch_6",
                nodeTitle = "第 6 章 新航道",
                nodeIndex = 6,
                nodeTotal = 24,
                secondsDelta = 45,
                positionNodeId = "ch_6",
                blockId = "blk_4",
                offset = 0.35,
            )
            val afterRead = swr.peek<InkLibraryDto>(InkCacheKeys.LIBRARY, IgngCacheScope.USER_ONLY)?.data
            assertNotNull(afterRead)
            assertEquals("ch_6", afterRead!!.progress.first().nodeId)
            assertEquals("第 6 章 新航道", afterRead.progress.first().nodeTitle)
            assertEquals(45, afterRead.progress.first().seconds)
            assertNotNull(afterRead.progress.first().lastReadAt)
            assertNotNull(afterRead.progress.first().updatedAt)
            assertFalse(afterRead.favorites.first { it.id == 101 }.hasUpdate)
            assertEquals("ch_6", afterRead.favorites.first { it.id == 101 }.readNodeId)

            val patchedWork = swr.peek<InkWorkDetailDto>(InkCacheKeys.workDetail(101), IgngCacheScope.SESSION_AWARE)?.data
            assertNotNull(patchedWork?.position)
            assertEquals("ch_6", patchedWork!!.position!!.nodeId)
            assertEquals("blk_4", patchedWork.position!!.blockId)
            assertEquals(0.35, patchedWork.position!!.offset, 0.0001)

            // 2. Optimistic remove favorite removes 102 immediately
            repo.optimisticRemoveFavorite(102)
            val afterRemove = swr.peek<InkLibraryDto>(InkCacheKeys.LIBRARY, IgngCacheScope.USER_ONLY)?.data!!
            assertEquals(1, afterRemove.favorites.size)
            assertEquals(101, afterRemove.favorites.first().id)

            // Wait for background disk writes inside backgroundScope to complete on Dispatchers.IO
            backgroundScope.coroutineContext.job.children.toList().joinAll()

            // 3. Cold-start cache instance synchronously hydrates the patched shelf
            val coldSwr = IgngSwrCache(diskCache = disk, clockMs = { now.get() }, cacheScope = backgroundScope)
            coldSwr.updateSessionStamp(IgngSwrCache.buildSessionStamp(42L, 2, "ACTIVE"))
            val hydrated = coldSwr.hydrateFromDiskSync(
                key = InkCacheKeys.LIBRARY,
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf(InkCacheTags.LIBRARY),
                diskCodec = InkDiskCodecs.LIBRARY,
            )
            assertNotNull(hydrated)
            assertEquals(1, hydrated!!.data.favorites.size)
            assertEquals("ch_6", hydrated.data.progress.first().nodeId)
        } finally {
            coreDir.deleteRecursively()
        }
    }

    @Test
    fun workRepositoryDeduplicatesPrefetchAndRevalidatesChapterVia304() = runTest {
        val contentDir = Files.createTempDirectory("ink-node-cache-test").toFile()
        try {
            val now = AtomicLong(5_000_000L)
            val contentDisk = IgngLocalJsonCache(contentDir, maxBytes = 8L * 1024L * 1024L, maxFiles = 64)
            val swr = IgngSwrCache(contentDiskCache = contentDisk, clockMs = { now.get() }, cacheScope = backgroundScope)
            swr.updateSessionStamp(IgngSwrCache.buildSessionStamp(42L, 1, "ACTIVE"))

            val singleHits = AtomicInteger(0)
            val batchHits = AtomicInteger(0)
            val batchRequestedIds = mutableListOf<String>()
            val receivedIfNoneMatch = mutableListOf<String?>()

            val http = testHttpClient { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("/nodes/ch_1") -> {
                        singleHits.incrementAndGet()
                        val inm = req.header("If-None-Match")
                        receivedIfNoneMatch += inm
                        if (inm == "\"ink-node-101_ch_1-v1\"") {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(304)
                                .message("Not Modified")
                                .header("ETag", "\"ink-node-101_ch_1-v1\"")
                                .body("".toResponseBody(null))
                                .build()
                        } else {
                            val body = """{"access_state":"ALLOW","edition_version":5,"revision_id":10,"node":{"id":"ch_1","name":"第一章","format_version":2,"blocks":[]},"previous":null,"next":"ch_2"}"""
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .header("ETag", "\"ink-node-101_ch_1-v1\"")
                                .body(body.toResponseBody("application/json".toMediaType()))
                                .build()
                        }
                    }
                    url.contains("/nodes?ids=") -> {
                        batchHits.incrementAndGet()
                        val ids = req.url.queryParameter("ids").orEmpty()
                        batchRequestedIds += ids
                        val body = """{"edition_version":5,"revision_id":10,"total":1,"has_more":false,"nodes":{"ch_2":{"access_state":"ALLOW","edition_version":5,"revision_id":11,"node":{"id":"ch_2","name":"第二章","format_version":2,"blocks":[]},"previous":"ch_1","next":"ch_3"}}}"""
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> error("Unexpected URL in test: $url")
                }
            }

            val repo = InkWorkRepository(http, swr)

            // 1. Cold chapter fetch -> 200 with ETag
            val ch1 = repo.getNode(101, "ch_1")
            assertTrue(ch1 is ApiResult.Success)
            assertEquals("第一章", (ch1 as ApiResult.Success).data.node.name)
            assertEquals(1, singleHits.get())

            // 2. Prefetch [ch_1, ch_2] -> skips ch_1 (already fresh!), only requests ch_2
            repo.prefetchNodes(101, listOf("ch_1", "ch_2"))
            assertEquals(1, batchHits.get())
            assertEquals(listOf("ch_2"), batchRequestedIds)

            // 3. Repeat prefetch [ch_1, ch_2] -> 0 network requests!
            repo.prefetchNodes(101, listOf("ch_1", "ch_2"))
            assertEquals(1, batchHits.get())

            // 4. Advance past 24h TTL -> getNode sends If-None-Match and renews via 304
            now.addAndGet(90_000_000L)
            val ch1Revalidated = repo.getNode(101, "ch_1")
            assertTrue(ch1Revalidated is ApiResult.Success)
            assertEquals("第一章", (ch1Revalidated as ApiResult.Success).data.node.name)
            assertEquals(2, singleHits.get())
            assertEquals(listOf<String?>(null, "\"ink-node-101_ch_1-v1\""), receivedIfNoneMatch)
        } finally {
            contentDir.deleteRecursively()
        }
    }

    @Test
    fun localReadHistoryLogicIsolatesUsersPreventsCrossChapterBlockLeakAndTracksSync() {
        assertEquals("local_read_history_v1", InkLocalReadHistoryLogic.storageKeyName(null))
        assertEquals("local_read_history_u42_v1", InkLocalReadHistoryLogic.storageKeyName(42L))
        assertEquals("local_read_history_u99_v1", InkLocalReadHistoryLogic.storageKeyName(99L))

        val step1 = InkLocalReadHistoryLogic.mergeRecord(
            existing = emptyList(),
            record = InkLocalReadRecord(
                workId = 101,
                title = "星海残卷",
                nodeId = "ch_1",
                episodeNodeId = "ch_1",
                blockId = "blk_old",
                offset = 0.5,
                pendingSync = true,
            ),
            secondsDelta = 30,
            nowMs = 1_000L,
        )
        assertEquals(1, step1.size)
        assertEquals("blk_old", step1.first().blockId)
        assertTrue(step1.first().pendingSync)

        // Same chapter with null blockId keeps previous blockId
        val step2 = InkLocalReadHistoryLogic.mergeRecord(
            existing = step1,
            record = InkLocalReadRecord(
                workId = 101,
                title = "星海残卷",
                nodeId = "ch_1",
                episodeNodeId = "ch_1",
                blockId = null,
                offset = 0.6,
                pendingSync = true,
            ),
            secondsDelta = 15,
            nowMs = 2_000L,
        )
        assertEquals("blk_old", step2.first().blockId)
        assertEquals(45, step2.first().seconds)

        // Advancing to ch_2 with null blockId MUST NOT leak ch_1's old blockId
        val step3 = InkLocalReadHistoryLogic.mergeRecord(
            existing = step2,
            record = InkLocalReadRecord(
                workId = 101,
                title = "星海残卷",
                nodeId = "ch_2",
                episodeNodeId = "ch_2",
                blockId = null,
                offset = 0.0,
                pendingSync = true,
            ),
            secondsDelta = 10,
            nowMs = 3_000L,
        )
        assertEquals("ch_2", step3.first().nodeId)
        assertEquals(null, step3.first().blockId)

        // Older sync ack (2000ms < 3000ms) keeps pendingSync = true
        val afterStaleAck = InkLocalReadHistoryLogic.markSynced(step3, mapOf(101 to 2_000L))
        assertTrue(afterStaleAck.first().pendingSync)

        // Current sync ack (3000ms >= 3000ms) clears pendingSync
        val afterFreshAck = InkLocalReadHistoryLogic.markSynced(step3, mapOf(101 to 3_000L))
        assertFalse(afterFreshAck.first().pendingSync)
    }
    @Test
    fun olderProgressCanAddReadingTimeWithoutMovingTheCheckpoint() {
        val latest = InkLocalReadRecord(
            workId = 1,
            title = "Book",
            nodeId = "chapter_3",
            blockId = "paragraph_6",
            pendingSync = true,
        )
        val stored = InkLocalReadHistoryLogic.mergeRecord(emptyList(), latest, secondsDelta = 5, nowMs = 2_000)
        val older = latest.copy(nodeId = "chapter_2", blockId = null, pendingSync = false)
        val merged = InkLocalReadHistoryLogic.mergeRecord(stored, older, secondsDelta = 3, nowMs = 1_000)
        assertEquals(stored.single().copy(seconds = 8), merged.single())
        assertEquals(merged, InkLocalReadHistoryLogic.mergeRecord(merged, older, nowMs = 2_000))
    }

}
