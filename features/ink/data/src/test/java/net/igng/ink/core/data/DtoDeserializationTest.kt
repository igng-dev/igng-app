package net.igng.ink.core.data

import kotlinx.serialization.json.*
import net.igng.core.model.CoreFamilyAppsResponseDto
import net.igng.core.model.CoreFamilyHandoffResponse
import net.igng.core.network.IgngJson
import net.igng.ink.core.model.InkAuthorPageDto
import net.igng.ink.core.model.InkBookmarksResponseDto
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkCommentsResponseDto
import net.igng.ink.core.model.InkEssaysResponseDto
import net.igng.ink.core.model.InkFollowingAuthorsDto
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLibraryStatsDto
import net.igng.ink.core.model.InkMaterialRepoTreeDto
import net.igng.ink.core.model.InkMyModerationDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReaderBundleDto
import net.igng.ink.core.model.InkReadingResolveResponseDto
import net.igng.ink.core.model.InkReadingSseEventDto
import net.igng.ink.core.model.InkReadingStateDto
import net.igng.ink.core.model.InkReadingSyncBatchResponseDto
import net.igng.ink.core.model.InkReadingSyncResponseDto
import net.igng.ink.core.model.InkRecommendResponseDto
import net.igng.ink.core.model.InkTagsResponseDto
import net.igng.ink.core.model.InkWorkDetailDto
import net.igng.ink.core.model.InkWorksListDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtoDeserializationTest {
    @Test
    fun privacyAwareCommandsRequireExplicitGatewaySupport() {
        val input = buildJsonObject { put("authorLimited", true) }
        for (op in listOf("create", "submit", "visibility", "importCommit", "publishMedia", "rightsVerification", "essayShow")) {
            val body = creatorCommandBody("7", op, 42, null, input)
            assertEquals(JsonPrimitive(1), body["review_policy"])
            assertEquals(input, body["input"])
        }
        assertFalse("review_policy" in creatorCommandBody("7", "edit", 42, "chapter", input))
    }

    @Test
    fun creatorChapterHasIndependentVersionAndRichText() {
        val response = json.parseToJsonElement(loadFixture("creator_node.json")).jsonObject.getValue("result").jsonObject
        assertEquals(4, response.getValue("version").jsonPrimitive.int)
        assertEquals(2, response.getValue("bodyFormatVersion").jsonPrimitive.int)
        val block = response.getValue("node").jsonObject.getValue("blocks").jsonArray.single().jsonObject
        val run = block.getValue("runs").jsonArray.single().jsonObject
        assertEquals("海风吹过。", run.getValue("text").jsonPrimitive.content)
        assertTrue(run.getValue("marks").jsonObject.getValue("bold").jsonPrimitive.boolean)
    }

    private val json = IgngJson.instance

    private fun loadFixture(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/v1/$name")) {
            "Missing golden fixture fixtures/v1/$name"
        }
        return stream.bufferedReader().use { it.readText() }
    }

    @Test
    fun deserializesBootstrapWorksRecommendTagsAndAuthors() {
        val bootstrap = json.decodeFromString(InkBootstrapDto.serializer(), loadFixture("bootstrap.json"))
        assertEquals("1.28", bootstrap.apiVersion)
        assertEquals("1.28.0", bootstrap.contractVersion)
        assertTrue(bootstrap.viewer.authenticated)
        assertEquals(3, bootstrap.viewer.followingAuthorsCount)
        assertEquals(2, bootstrap.viewer.shelfUpdatesCount)

        val works = json.decodeFromString(InkWorksListDto.serializer(), loadFixture("works_list.json"))
        assertEquals(2, works.works.size)
        assertFalse(works.works[0].isGallery)
        assertTrue(works.works[1].isGallery)
        assertTrue(works.works[0].canRecommend)
        assertFalse(works.works[0].copy(visibility = "PARTIAL").canRecommend)
        assertFalse(works.works[0].copy(limited = true).canRecommend)
        assertTrue(works.works[1].limited)
        assertFalse(works.works[1].canRecommend)
        assertEquals("WARN_IMAGE", works.works[1].coverDelivery?.display)
        assertEquals(null, works.works[1].coverDelivery?.warningChallenge)
        assertEquals(24, works.works[0].nodeCount)
        assertEquals(5, works.works[0].editionVersion)
        assertEquals(3, works.works[1].editionVersion)

        val rec = json.decodeFromString(InkRecommendResponseDto.serializer(), loadFixture("recommend.json"))
        assertEquals(1, rec.entries.size)
        assertEquals("口碑精选", rec.entries[0].reason)

        val tags = json.decodeFromString(InkTagsResponseDto.serializer(), loadFixture("tags.json"))
        assertEquals(3, tags.tags.size)

        val following = json.decodeFromString(InkFollowingAuthorsDto.serializer(), loadFixture("following_authors.json"))
        assertEquals(1, following.authors.size)
        assertEquals("星海残卷", following.authors[0].latestWork?.title)

        val authorPage = json.decodeFromString(InkAuthorPageDto.serializer(), loadFixture("author_page.json"))
        assertEquals(42, authorPage.followers)
        assertTrue(authorPage.following)
    }

    @Test
    fun readingIsIndependentOfExplicitEditionDownloadPermission() {
        for (flag in listOf("", ""","offline_allowed":false""", ""","offline_allowed":true""")) {
            val work = json.decodeFromString(InkWorkDetailDto.serializer(),
                """{"id":10,"access_state":"ALLOW","nodes":[{"id":"ch"}]$flag}""")
            assertTrue(work.canPreviewNode("ch"))
            assertEquals(flag.endsWith("true"), work.canDownloadNode("ch"))
            assertTrue(!work.copy(limited = true).permitsOffline)
        }
    }

    @Test
    fun warningsExcludeReaderDataAndCannotSeedOffline() {
        val work = json.decodeFromString(InkWorkDetailDto.serializer(), loadFixture("work_warning.json"))
        assertTrue(work.requiresWarning && !work.permitsOffline)
        assertTrue(work.needsShelfConfirmation && !work.favorite)
        assertEquals("IMAGE", work.coverDelivery?.display)
        assertEquals(work.coverUrl, work.coverDelivery?.url)
        assertTrue(work.nodes.isEmpty() && work.mediaUrls.isEmpty() && !work.warningChallenge.isNullOrBlank())
        val node = json.decodeFromString(InkNodeDetailDto.serializer(), loadFixture("node_warning.json"))
        assertTrue(node.requiresWarning && !node.permitsOffline)
        assertTrue(node.node.blocks.isEmpty() && node.pages.isEmpty() && !node.warningChallenge.isNullOrBlank())
        assertTrue(!node.copy(accessState = "ALLOW").requiresWarning)
        assertTrue(!node.copy(accessState = "ALLOW").permitsOffline)
    }

    @Test
    fun deserializesLibraryStatsWorkDetailAndNodes() {
        val lib = json.decodeFromString(InkLibraryDto.serializer(), loadFixture("library.json"))
        assertEquals(1, lib.favorites.size)
        assertEquals("IMAGE", lib.favorites.single().coverDelivery?.display)
        assertEquals("IMAGE", lib.progress.single().work.coverDelivery?.display)
        val privateBook = lib.personalBooks(owned = true).single()
        assertTrue(privateBook.available && privateBook.limited)
        assertEquals("PRIVATE", privateBook.visibility)
        assertTrue(lib.favorites.none { it.id == privateBook.id })
        assertTrue(lib.favorites[0].hasUpdate)
        assertEquals(5, lib.favorites[0].editionVersion)
        assertEquals(1, lib.progress.size)
        assertEquals(5, lib.progress[0].work.editionVersion)
        assertEquals(12L, lib.progress[0].cursorSeq)
        assertEquals(1, lib.progress[0].readingEpoch)
        assertEquals("blk_002", lib.progress[0].activeLocator?.blockId)
        assertEquals(42, lib.progress[0].activeLocator?.charOffset)
        assertEquals(1, lib.followingUpdates.size)

        val stats = json.decodeFromString(InkLibraryStatsDto.serializer(), loadFixture("library_stats.json"))
        assertEquals(6, stats.summary.streakDays)
        assertEquals(2, stats.daily.size)

        val detail = json.decodeFromString(InkWorkDetailDto.serializer(), loadFixture("work_detail.json"))
        assertEquals(101, detail.id)
        assertTrue(detail.offlineAllowed && detail.canDownloadNode("ch_00000005"))
        assertEquals(1, detail.metadata.characters.size)
        assertEquals(2, detail.metadata.characters[0].illustrations.size)
        assertTrue(detail.metadata.characters[0].illustrations[1].locked)
        assertEquals(1, detail.metadata.lore.size)
        assertTrue(detail.metadata.lore[0].contents[1].locked)
        assertEquals("PASSED", detail.reviews["ch_00000005"]?.level)
        assertEquals(45, detail.chapterProgress["ch_00000005"]?.maxCoverage)
        assertEquals(12L, detail.cursorSeq)
        assertEquals(1, detail.readingEpoch)
        assertEquals(42, detail.activeLocator?.charOffset)
        assertEquals(1660, detail.reading?.onlineSeconds)
        assertEquals(180, detail.reading?.offlineSeconds)
        assertEquals(90, detail.reading?.minOnlineSeconds)
        assertEquals(null, detail.nodes.first { it.id == "ch_00000001" }.chars)
        val endpoints = net.igng.ink.core.model.InkSiteEndpoints()
        assertEquals(
            "https://img.igng.net/i/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.webp",
            detail.resolveMediaUrl("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", endpoints),
        )
        assertEquals(
            null,
            detail.resolveMediaUrl("ffffffffffffffffffffffffffffffff", endpoints),
        )

        val bundle = json.decodeFromString(InkReaderBundleDto.serializer(), loadFixture("reader_bundle.json"))
        assertEquals(101, bundle.work.id)
        assertEquals(detail.offlineAllowed, bundle.work.offlineAllowed)
        assertTrue(bundle.node?.permitsOffline == true)
        assertEquals("ch_00000005", bundle.resolvedNodeId)
        assertEquals("ch_00000005", bundle.node?.node?.id)
        assertEquals(2, bundle.node?.node?.blocks?.size)
        assertEquals(1, bundle.bookmarks.size)
        assertEquals(9001L, bundle.bookmarks[0].id)

        // Verify optional chars & image_count fields emitted by Ink v1 work detail API
        val enrichedNode = json.decodeFromString(
            net.igng.ink.core.model.InkDirectoryNodeDto.serializer(),
            """{"id":"ch_00000001","space":"BODY","kind":"CHAPTER","name":"尘封星图","order":0,"chars":3280,"image_count":2}""",
        )
        assertEquals(3280, enrichedNode.chars)
        assertEquals(2, enrichedNode.imageCount)

        val novel = json.decodeFromString(InkNodeDetailDto.serializer(), loadFixture("novel_node.json"))
        assertTrue(novel.permitsOffline)
        assertEquals(2, novel.node.formatVersion)
        assertEquals(5, novel.node.blocks.size)
        assertEquals(5, novel.commentCounts.blocks["blk_002"])
        assertEquals(8, novel.commentCounts.chapter)
        assertTrue(novel.mediaDelivery.isEmpty())

        // Old explicitly supplied delivery URLs still resolve. Missing URLs must never be synthesized.
        val withCdn = novel.copy(
            mediaDelivery = mapOf(
                "ffffffffffffffffffffffffffffffff" to net.igng.ink.core.model.InkMediaDeliveryDto(
                    mode = "direct",
                    url = "https://cdn.igng.net/ink/media/sample.webp",
                    cacheable = true,
                ),
            ),
        )
        assertEquals(
            "https://cdn.igng.net/ink/media/sample.webp",
            withCdn.resolveMediaUrl(101, "ffffffffffffffffffffffffffffffff", endpoints),
        )
        assertEquals(
            null,
            novel.resolveMediaUrl(101, "ffffffffffffffffffffffffffffffff", endpoints),
        )

        val comic = json.decodeFromString(InkNodeDetailDto.serializer(), loadFixture("comic_node.json"))
        assertTrue(comic.permitsOffline)
        assertEquals(2, comic.pages.size)
        assertEquals(1080, comic.pages[0].width)
        assertEquals(3, comic.commentCounts.images["pg_00000001"])

        val redirect = json.decodeFromString(
            InkNodeDetailDto.serializer(),
            """{"redirect_node_id":"ep_00000001","page_id":"pg_00000002"}""",
        )
        assertEquals("ep_00000001", redirect.redirectNodeId)
        assertEquals("pg_00000002", redirect.pageId)
    }

    @Test
    fun deserializesCommentsEssaysMaterialRepoAndModeration() {
        val comments = json.decodeFromString(InkCommentsResponseDto.serializer(), loadFixture("comments.json"))
        assertEquals(2, comments.comments.size)
        assertTrue(comments.comments[0].isAuthor)
        assertEquals(1, comments.comments[0].replies.size)
        assertEquals(1, comments.hiddenSpoilerCount)
        assertNotNull(comments.mine)

        // Paragraph comments stay bound to a stable block id and carry the frozen original context
        // when the anchored paragraph has been edited since the comment was written.
        val blockComment = comments.comments[1]
        assertEquals("BLOCK", blockComment.targetType)
        assertEquals("ch_00000005", blockComment.nodeId)
        assertEquals("blk_002", blockComment.blockId)
        assertTrue(blockComment.originalChanged)
        assertEquals("旧版原文：信标熄灭七年之后，第一次出现不属于任何人的回声。", blockComment.context)

        val essays = json.decodeFromString(InkEssaysResponseDto.serializer(), loadFixture("essays.json"))
        assertEquals(1, essays.essays.size)
        assertTrue(essays.essays[0].pinned)
        assertEquals("聊聊开篇视角选择与星图意象的由来。", essays.essays[0].resolvedExcerpt)

        val liveEssaysPayload = """
            {
              "work_type": "MANUSCRIPT",
              "unit_label": "章",
              "essays": [
                {
                  "id": 401,
                  "work_id": 101,
                  "title": "全书创作谈",
                  "excerpt": "记录全书的结构推演与人物弧线。",
                  "scope": "WORK",
                  "node_id": null,
                  "target_name": null,
                  "position": 0,
                  "limited": false,
                  "published_at": "2026-12-01T08:00:00Z"
                },
                {
                  "id": 402,
                  "work_id": 101,
                  "title": "第一卷后记",
                  "excerpt": "第一卷收束的一些想法。",
                  "scope": "VOLUME",
                  "node_id": "vol_00000001",
                  "target_name": "第一卷 沉船纪",
                  "position": 1,
                  "limited": false,
                  "published_at": "2026-12-02T08:00:00Z"
                }
              ]
            }
        """.trimIndent()
        val liveEssays = json.decodeFromString(InkEssaysResponseDto.serializer(), liveEssaysPayload)
        assertEquals("MANUSCRIPT", liveEssays.workType)
        assertEquals("章", liveEssays.unitLabel)
        assertEquals(2, liveEssays.essays.size)
        assertEquals("记录全书的结构推演与人物弧线。", liveEssays.essays[0].resolvedExcerpt)
        assertEquals("第一卷 沉船纪", liveEssays.essays[1].targetName)
        assertEquals(1, liveEssays.essays[1].position)

        val repo = json.decodeFromString(InkMaterialRepoTreeDto.serializer(), loadFixture("material_repo_tree.json"))
        assertEquals("github", repo.repo.provider)
        assertEquals(3, repo.entries.size)

        val mod = json.decodeFromString(InkMyModerationDto.serializer(), loadFixture("moderation_appeals.json"))
        assertEquals(1, mod.comments.size)
        assertTrue(mod.comments[0].canAppeal)

        val bookmarks = json.decodeFromString(InkBookmarksResponseDto.serializer(), loadFixture("bookmarks.json"))
        assertEquals(2, bookmarks.bookmarks.size)
        assertEquals(9001L, bookmarks.bookmarks[0].id)
        assertEquals("blk_002", bookmarks.bookmarks[0].blockId)
        assertEquals(18, bookmarks.bookmarks[0].charOffset)
        assertEquals("page_005", bookmarks.bookmarks[1].pageId)
        assertEquals(4, bookmarks.bookmarks[1].pageIndex)
    }

    @Test
    fun deserializesFamilySsoHandoffAndRegistryFixtures() {
        val handoff = json.decodeFromString(CoreFamilyHandoffResponse.serializer(), loadFixture("family_handoff.json"))
        assertEquals("fixture_family_handoff_code", handoff.code)
        assertEquals("igng_ink_android", handoff.targetClientId)
        assertEquals("igngink://auth/callback", handoff.redirectUri)
        assertEquals(60, handoff.expiresIn)

        val familyApps = json.decodeFromString(CoreFamilyAppsResponseDto.serializer(), loadFixture("family_apps.json"))
        assertEquals(3, familyApps.apps.size)
        val ink = familyApps.apps.first { it.clientId == "igng_ink_android" }
        assertEquals("net.igng.ink", ink.packageName)
        assertEquals("https://ink-auth.igng.net/oauth/android/ink", ink.browserRedirectUri)
        assertEquals("igngink://auth/callback", ink.redirectUri)
        assertEquals(64, ink.releaseCertSha256.length)
    }

    @Test
    fun errorMapperMapsInkCodes() {
        assertTrue(InkErrorMapper.map(409, "ink.session_replaced", "").contains("其他设备"))
        assertTrue(InkErrorMapper.map(403, "ink.rating_ineligible", "").contains("门槛"))
        assertEquals("自定义消息", InkErrorMapper.map(404, "ink.work_not_found", "自定义消息"))
    }

    @Test
    fun deserializesReadingProgressV2FixturesAndSseEvent() {
        val state = json.decodeFromString(InkReadingStateDto.serializer(), loadFixture("reading_state.json"))
        assertEquals(101, state.workId)
        assertEquals(12L, state.cursorSeq)
        assertEquals(1, state.readingEpoch)
        assertEquals("blk_002", state.activeLocator?.blockId)
        assertEquals(42, state.activeLocator?.charOffset)
        assertEquals("第一次出现不属于任何人的回声。", state.activeLocator?.textQuote?.exact)
        assertEquals("Pixel 9", state.lastDevice?.deviceName)
        assertEquals(1, state.otherActiveDevices.size)
        assertEquals(180, state.reading?.offlineSeconds)

        val sync = json.decodeFromString(InkReadingSyncResponseDto.serializer(), loadFixture("reading_sync.json"))
        assertEquals("AUTO_MERGED", sync.status)
        assertEquals("REMOTE", sync.winner)
        assertEquals(13L, sync.cursorSeq)
        assertEquals("ch_00000005", sync.undoLocator?.nodeId)
        assertEquals(120, sync.auditedOfflineSeconds)
        assertEquals(listOf("char_lin"), sync.unlockedCharacters)

        val batch = json.decodeFromString(InkReadingSyncBatchResponseDto.serializer(), loadFixture("reading_sync_batch.json"))
        assertEquals(2, batch.results.size)
        assertEquals("ACCEPTED", batch.results[0].status)
        assertEquals("CONFLICT", batch.results[1].status)
        assertEquals("DIVERGENT_INTENT", batch.results[1].conflict?.reason)
        assertEquals("pg_00000009", batch.results[1].conflict?.remote?.pageId)

        val resolved = json.decodeFromString(InkReadingResolveResponseDto.serializer(), loadFixture("reading_resolve.json"))
        assertEquals("RESET_EPOCH", resolved.action)
        assertEquals(2, resolved.readingEpoch)
        assertEquals(15L, resolved.cursorSeq)

        val sseJson = """{"type":"cursor_updated","work_id":101,"cursor_seq":16,"reading_epoch":2,"device_id":"dev_web","device_name":"Chrome","platform":"web","intent":"LINEAR_READ","active_locator":{"schema":2,"kind":"novel","node_id":"ch_00000002","block_id":"blk_001","char_offset":10,"block_fraction":0.05,"chapter_progress":0.1,"book_progress":0.15},"server_time_ms":1796700200000}"""
        val sse = json.decodeFromString(InkReadingSseEventDto.serializer(), sseJson)
        assertEquals(16L, sse.cursorSeq)
        assertEquals(2, sse.readingEpoch)
        assertEquals("Chrome", sse.deviceName)
        assertEquals("ch_00000002", sse.activeLocator?.nodeId)
    }
}
