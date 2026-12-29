package net.igng.bbs.core.model

import java.time.Instant
import kotlinx.serialization.Serializable
import net.igng.core.model.IgngCoreFormatters
import net.igng.core.model.MotionIntensity
import net.igng.core.model.ReaderTypographyPrefs
import net.igng.core.model.ThemeMode

@Serializable
data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val motionIntensity: MotionIntensity = MotionIntensity.FULL,
    val hapticsEnabled: Boolean = true,
    val collapseSeriesInFeed: Boolean = true,
    val backgroundNotificationsEnabled: Boolean = true,
    val creatorMediaGalleryView: Boolean = true,
    val reader: ReaderTypographyPrefs = ReaderTypographyPrefs(),
)

object BbsFormatters {
    private const val ESSAY_CATEGORY_SLUG = "essay"
    private const val ESSAY_DISPLAY_LABEL = "Ink随笔"

    fun compactCount(value: Int): String = IgngCoreFormatters.compactCount(value)
    fun relativeTime(isoUtc: String?, now: Instant = Instant.now()): String =
        IgngCoreFormatters.relativeTime(isoUtc, now)
    fun fullDateTime(isoUtc: String?): String = IgngCoreFormatters.fullDateTime(isoUtc)
    fun formatBytes(bytes: Long): String = IgngCoreFormatters.formatBytes(bytes)
    fun readingMinutesLabel(minutes: Int): String = "约 ${minutes.coerceAtLeast(1)} 分钟阅读"

    fun isEssayCategory(category: CategoryDto?): Boolean {
        if (category == null) return false
        if (category.slug.equals(ESSAY_CATEGORY_SLUG, ignoreCase = true)) return true
        return isEssayLabel(category.name)
    }

    fun isEssayLabel(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val normalized = raw.trim().removePrefix("#").replace(Regex("\\s+"), "").lowercase()
        return normalized == "ink随笔"
    }

    fun categoryDisplayName(category: CategoryDto): String =
        if (isEssayCategory(category)) ESSAY_DISPLAY_LABEL else category.name

    fun categoryDisplayName(slug: String?, name: String?): String {
        if (slug.equals(ESSAY_CATEGORY_SLUG, ignoreCase = true) || isEssayLabel(name)) {
            return ESSAY_DISPLAY_LABEL
        }
        return name?.trim().orEmpty().ifBlank { slug.orEmpty() }
    }

    fun tagDisplayLabel(tag: String): String {
        val clean = tag.trim().removePrefix("#")
        return if (isEssayLabel(clean)) ESSAY_DISPLAY_LABEL else "#$clean"
    }

    fun visiblePostTags(tags: List<String>, category: CategoryDto?): List<String> =
        if (isEssayCategory(category)) tags.filterNot(::isEssayLabel) else tags

    fun creatorStatus(post: PostSummaryDto): String = when {
        post.status == 3 -> "已删除"
        post.banStatus == 2 -> "已禁止查看"
        post.scheduleState == "missed" -> "已错过"
        post.scheduleState == "failed" -> "发布失败"
        post.scheduleState == "rejected" -> "计划已取消"
        post.scheduleState == "waiting" -> "到点待结论"
        post.scheduleState != null || post.publicationState == "SCHEDULED" -> "定时发布"
        post.publicationState == "WAIT_REVIEW" -> "等待结论"
        post.publicationState == "PRIVATE" -> "仅自己可见"
        post.publicationState == "LIMITED" -> "限制查看"
        post.publicationState == "LIVE" -> "已发布"
        post.publicationState == "DRAFT" -> "草稿"
        else -> postStatusLabel(post.status, post.banStatus, post.moderationStatus)
    }

    fun creatorProgress(post: PostSummaryDto): String? {
        if (post.status == 3 || post.banStatus == 2) return null
        val stopped = post.scheduleState in listOf("missed", "failed", "rejected")
        return listOfNotNull(
            post.readerVersion?.takeIf { it > 0 }?.let { "读者版 v$it" },
            if (post.banStatus == 4 && post.publicationState != "LIMITED") "当前版限制查看" else null,
            when {
                stopped -> "不会自动补发，请核对后重新安排"
                post.scheduleState == "waiting" -> "原定时间后 15 分钟内有结论可发布"
                post.reviewState == "SKIPPED_SELF" -> "已标为限制查看，免内容审核"
                post.reviewState == "PRIVATE" -> "私密免审"
                post.reviewState == "PENDING" && post.publicationState == "LIVE" -> "后台审核中"
                post.reviewState == "PENDING" -> "审核中，未通过时限制查看"
                post.reviewState == "LIMITED" && post.scheduleState != null -> "定时版将以限制查看方式发布"
                post.reviewState == "LIMITED" -> "未通过审核，读者确认提示后可查看"
                else -> null
            },
        ).joinToString(" · ").ifEmpty { null }
    }

    fun postStatusLabel(status: Int, banStatus: Int, moderationStatus: String? = null): String = when {
        status == 3 -> "已删除"
        status == 1 -> "草稿"
        banStatus == 2 -> "已禁止查看"
        banStatus == 4 -> "受限制"
        moderationStatus == "pending" -> "审核中"
        moderationStatus == "rejected" -> "审核未通过"
        banStatus == 1 -> "仅作者可见"
        else -> "已发布"
    }

    fun visibilityLabel(visibility: String): String = when (visibility.lowercase()) {
        "public" -> "公开"
        "followers" -> "仅粉丝可见"
        "following" -> "仅关注可见"
        "private" -> "私密"
        else -> visibility
    }
}
