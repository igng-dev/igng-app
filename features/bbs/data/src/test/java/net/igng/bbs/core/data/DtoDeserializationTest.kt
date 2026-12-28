package net.igng.bbs.core.data

import kotlinx.serialization.builtins.ListSerializer
import net.igng.bbs.core.model.ReadingPage
import net.igng.bbs.core.model.ReadingReceipt
import net.igng.bbs.core.model.AdminReviewItemDto
import net.igng.bbs.core.model.BbsBootstrapDto
import net.igng.bbs.core.model.BbsHomeDto
import net.igng.bbs.core.model.BbsRulesDto
import net.igng.bbs.core.model.ColumnDetailDto
import net.igng.bbs.core.model.CommentsListResponseDto
import net.igng.bbs.core.model.CreatorOverviewDto
import net.igng.bbs.core.model.CreatorMediaFileDto
import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.bbs.core.model.CreatorReviewsResponseDto
import net.igng.bbs.core.model.DailyLoginDto
import net.igng.bbs.core.model.DeviceSessionDto
import net.igng.bbs.core.model.InboxResponseDto
import net.igng.bbs.core.model.PaginatedResponseDto
import net.igng.bbs.core.model.PostDetailDto
import net.igng.bbs.core.model.PostSummaryDto
import net.igng.bbs.core.model.UserProfileDto
import net.igng.core.model.CoreFamilyHandoffResponse
import net.igng.core.network.ApiErrorEnvelopeDto
import net.igng.core.network.IgngJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract verification against the golden JSON fixtures exported from `igng-dev/igng-sites`.
 * Also enforces the strict non-Ink scope invariant across every fixture.
 */
class DtoDeserializationTest {

    private val json = IgngJson.instance

    private fun readFixture(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/v1/$name")) {
            "Missing golden fixture: fixtures/v1/$name"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun creatorDraftKeepsItsOwnAudienceAndWarningWhenAnotherVersionIsLiveOrScheduled() {
        val value = json.decodeFromString(CreatorPostDetailDto.serializer(),
            """{"visibility":"public","author_limited":false,"draft":{"visibility":"private","author_limited":true}}""")
        assertEquals("private", value.draftVisibility)
        assertEquals(true, value.draftAuthorLimited)
        assertEquals(false, value.copy(draft = null).draftAuthorLimited)
    }

    @Test
    fun restrictionWarningsDoNotLeakBodyOrExposePrivateFiles() {
        val post = json.decodeFromString(PostDetailDto.serializer(), readFixture("post_warning.json"))
        assertTrue(post.requiresWarning)
        assertFalse(post.warningChallenge.isNullOrBlank())
        assertTrue(post.content.isEmpty() && post.mediaUrls.isEmpty() && post.mediaMeta.isEmpty())
        assertFalse(post.copy(accessState = "ALLOW").requiresWarning)
        assertTrue(post.copy(accessState = "UNAVAILABLE").requiresWarning)
        val media = json.decodeFromString(CreatorMediaFileDto.serializer(), readFixture("creator_media_limited.json"))
        assertTrue(media.isPrivate && media.needsWarning && media.authorLimited)
        assertEquals(5L, media.accessGeneration)
        assertEquals("PENDING", media.accessSyncStatus)
        assertTrue(media.accessSyncNotice.orEmpty().contains("同步"))
        assertTrue(media.copy(accessSyncStatus = "CACHE_EXPIRY").accessSyncNotice.orEmpty().contains("到期"))
        assertTrue(media.copy(accessSyncStatus = "SYNCED").accessSyncNotice == null)
        assertTrue(media.copy(accessSyncStatus = null).accessSyncNotice == null)
        assertTrue(media.url.contains("access_generation=5"))
    }

    @Test
    fun allGoldenFixturesDeserializeCleanlyWithoutInkLeakage() {
        val fixtureFiles = listOf(
            "reading_history.json",
            "reading_sync.json",
            "bootstrap.json",
            "home.json",
            "posts_list.json",
            "post_detail.json",
            "post_warning.json",
            "creator_media_limited.json",
            "comments_list.json",
            "column_detail.json",
            "user_profile.json",
            "inbox.json",
            "rules.json",
            "creator_overview.json",
            "creator_post_detail.json",
            "creator_reviews.json",
            "admin_reviews.json",
            "devices_list.json",
            "daily_login.json",
            "family_handoff.json",
            "error_envelope.json",
        )
        // Strict BBS-only boundary: none of the golden fixtures may contain Ink keys
        val forbiddenInkRegex = Regex("\"ink_[a-z_]+\"")
        fixtureFiles.forEach { file ->
            val raw = readFixture(file)
            assertFalse("Ink key leaked into $file", forbiddenInkRegex.containsMatchIn(raw))
        }

        val bootstrap = json.decodeFromString(BbsBootstrapDto.serializer(), readFixture("bootstrap.json"))
        assertFalse(bootstrap.articleSchedulingEnabled)
        assertFalse(json.decodeFromString(BbsBootstrapDto.serializer(), "{}").articleSchedulingEnabled)
        assertTrue(json.decodeFromString(BbsBootstrapDto.serializer(), """{"article_scheduling_enabled":true}""").articleSchedulingEnabled)
        assertTrue(bootstrap.categories.isNotEmpty())
        assertTrue(bootstrap.reportReasons.isNotEmpty())
        assertTrue(bootstrap.appealGrounds.isNotEmpty())
        assertEquals("1.30.0", bootstrap.contractVersion)

        val home = json.decodeFromString(BbsHomeDto.serializer(), readFixture("home.json"))
        assertTrue(home.recommendations.isNotEmpty())
        assertTrue(home.latestPosts.isNotEmpty())
        assertTrue(home.recommendations.all { it.post.series == null })
        assertTrue(home.latestPosts.all { it.series == null })

        val posts = json.decodeFromString(
            PaginatedResponseDto.serializer(PostSummaryDto.serializer()),
            readFixture("posts_list.json"),
        )
        assertTrue(posts.data.isNotEmpty())

        val postDetail = json.decodeFromString(PostDetailDto.serializer(), readFixture("post_detail.json"))
        assertEquals(42, postDetail.readingProgress?.percent)
        val history = json.decodeFromString(ReadingPage.serializer(), readFixture("reading_history.json"))
        val receipt = json.decodeFromString(ReadingReceipt.serializer(), readFixture("reading_sync.json"))
        assertEquals(history.epoch, postDetail.readingState?.epoch)
        assertEquals(42, receipt.items.single().progress?.percent)
        assertEquals("post_2048", history.items.single().local()?.postId)
        assertTrue(postDetail.title.isNotBlank())
        assertTrue(postDetail.content.isNotBlank())
        val sampleMeta = postDetail.mediaMeta["0123456789abcdef0123456789abcdef"]
        assertNotNull(sampleMeta)
        assertEquals(1600, sampleMeta!!.width)
        assertEquals(900, sampleMeta.height)
        assertEquals(1600f / 900f, sampleMeta.aspectRatio!!, 0.0001f)

        val comments = json.decodeFromString(CommentsListResponseDto.serializer(), readFixture("comments_list.json"))
        assertTrue(comments.data.isNotEmpty())

        val columnDetail = json.decodeFromString(ColumnDetailDto.serializer(), readFixture("column_detail.json"))
        assertTrue(columnDetail.name.isNotBlank())

        val profile = json.decodeFromString(UserProfileDto.serializer(), readFixture("user_profile.json"))
        assertTrue(profile.user.username.isNotBlank())

        val inbox = json.decodeFromString(InboxResponseDto.serializer(), readFixture("inbox.json"))
        assertTrue(inbox.data.isNotEmpty())

        val rules = json.decodeFromString(BbsRulesDto.serializer(), readFixture("rules.json"))
        assertTrue(rules.clauses.isNotEmpty())

        val overview = json.decodeFromString(CreatorOverviewDto.serializer(), readFixture("creator_overview.json"))
        assertNotNull(overview.dailyBudget)

        val creatorPost = json.decodeFromString(CreatorPostDetailDto.serializer(), readFixture("creator_post_detail.json"))
        assertTrue(creatorPost.title.isNotBlank())
        assertEquals(6, creatorPost.workspaceVersion)
        assertEquals("待发布版本", creatorPost.scheduled?.content)
        assertEquals(listOf("设计"), creatorPost.suggestedTags)
        assertEquals("ready", creatorPost.scheduleState)
        assertEquals(3, creatorPost.scheduleVersion)
        assertTrue(creatorPost.mediaUrls.containsKey("0123456789abcdef0123456789abcdef"))
        assertEquals(1600, creatorPost.mediaMeta["0123456789abcdef0123456789abcdef"]?.width)
        assertEquals(900, creatorPost.mediaMeta["0123456789abcdef0123456789abcdef"]?.height)

        val creatorReviews = json.decodeFromString(CreatorReviewsResponseDto.serializer(), readFixture("creator_reviews.json"))
        assertNotNull(creatorReviews.risk)

        val adminReviews = json.decodeFromString(
            PaginatedResponseDto.serializer(AdminReviewItemDto.serializer()),
            readFixture("admin_reviews.json"),
        )
        assertTrue(adminReviews.data.isNotEmpty())

        val devices = json.decodeFromString(
            PaginatedResponseDto.serializer(DeviceSessionDto.serializer()),
            readFixture("devices_list.json"),
        )
        assertTrue(devices.data.isNotEmpty())

        val daily = json.decodeFromString(DailyLoginDto.serializer(), readFixture("daily_login.json"))
        assertTrue(daily.period.isNotBlank())

        // Server OpenAPI defines multiplier as floating-point number (e.g. 1.25 / 1.5)
        val fractionalDaily = json.decodeFromString(
            DailyLoginDto.serializer(),
            """{"awarded":true,"exp":125,"base_exp":100,"multiplier":1.25,"level":3,"period":"2026-11-23"}""",
        )
        assertEquals(1.25, fractionalDaily.multiplier, 0.0001)

        val handoff = json.decodeFromString(CoreFamilyHandoffResponse.serializer(), readFixture("family_handoff.json"))
        assertTrue(handoff.code.isNotBlank())
        assertEquals(60, handoff.expiresIn)
        assertEquals("igng_bbs_android", handoff.targetClientId)
        assertEquals("igngbbs://auth/callback", handoff.redirectUri)
        assertTrue(handoff.expiresAt.isNotBlank())

        val err = json.decodeFromString(ApiErrorEnvelopeDto.serializer(), readFixture("error_envelope.json"))
        assertEquals("bbs.post_not_found", err.error.code)
        assertEquals("req_7f3c1a9e4b2d", err.requestId)
    }
}
