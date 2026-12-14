package net.igng.bbs.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

@Serializable
data class ReadingState(
    @SerialName("account_id") val accountId: String,
    val epoch: Int,
    val revision: Int,
    @SerialName("post_version") val postVersion: Int,
    val paused: Boolean,
)

@Serializable
data class ReadingProgress(
    val post: PostSummaryDto? = null,
    @SerialName("next_post") val nextPost: SeriesChapterDto? = null,
    val revision: Int = 0,
    @SerialName("post_version") val postVersion: Int = 0,
    @SerialName("last_percent") val percent: Int = 0,
    @SerialName("max_percent") val maxPercent: Int = 0,
    @SerialName("last_anchor") val anchor: String? = null,
    @SerialName("last_read_at") val readAt: String = "",
    @SerialName("total_seconds") val seconds: Int = 0,
    val completed: Boolean = false,
) {
    fun local(): LocalReadingHistoryEntry? = post?.let {
        LocalReadingHistoryEntry(
            it.id, it.numericId, it.title, it.author?.displayName ?: "匿名用户", it.category?.name,
            percent / 100f, visitedAtEpochMs = runCatching { Instant.parse(readAt).toEpochMilli() }.getOrDefault(0),
            anchor = anchor, revision = revision, completed = completed, maxPercent = maxPercent,
            series = it.series?.name, postVersion = postVersion, nextPost = nextPost,
        )
    }
}

@Serializable
data class ReadingDay(val date: String, val seconds: Int, val completed: Int)

@Serializable
data class ReadingPage(
    @SerialName("account_id") val accountId: String,
    val epoch: Int,
    @SerialName("pause_reading_history") val paused: Boolean,
    @SerialName("weekly_reading_seconds") val seconds: Int = 0,
    @SerialName("weekly_completed_count") val completed: Int = 0,
    @SerialName("next_cursor") val cursor: String? = null,
    val daily: List<ReadingDay> = emptyList(),
    val items: List<ReadingProgress> = emptyList(),
)

@Serializable
data class ReadingOp(
    val action: String,
    @SerialName("op_id") val opId: String = UUID.randomUUID().toString(),
    @SerialName("post_id") val postId: String? = null,
    val revision: Int = 0,
    @SerialName("post_version") val postVersion: Int = 0,
    @SerialName("read_at") val readAt: String? = null,
    val percent: Int = 0,
    @SerialName("max_percent") val maxPercent: Int = 0,
    val anchor: String? = null,
    @SerialName("active_seconds") val seconds: Int = 0,
    val completed: Boolean = false,
    val visit: Boolean = false,
    val from: String? = null,
    val until: String? = null,
)

@Serializable
data class ReadingBatch(
    @SerialName("account_id") val accountId: String,
    val epoch: Int,
    val items: List<ReadingOp>,
)

@Serializable
data class ReadingResult(
    @SerialName("op_id") val opId: String,
    val status: String,
    val revision: Int = 0,
    val progress: ReadingProgress? = null,
)

@Serializable
data class ReadingReceipt(val epoch: Int, val paused: Boolean, val items: List<ReadingResult>)
