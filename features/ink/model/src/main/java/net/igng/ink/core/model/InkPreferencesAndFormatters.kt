package net.igng.ink.core.model

import kotlinx.serialization.Serializable
import net.igng.core.model.MotionIntensity
import net.igng.core.model.ThemeMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@Serializable
enum class InkReaderThemeId(
    val id: String,
    val label: String,
    val isDark: Boolean,
    val bgHex: Long,
    val surfaceHex: Long,
    val inkHex: Long,
    val mutedHex: Long,
    val accentHex: Long,
) {
    SEPIA("sepia", "羊皮纸", false, 0xFFF4ECD8, 0xFFEAE0C8, 0xFF33291E, 0xFF786652, 0xFFA85D2C),
    PAPER("paper", "素白", false, 0xFFFAFAF8, 0xFFEFEFED, 0xFF222429, 0xFF6D727A, 0xFF2D5D9F),
    WARM("warm", "暖棕", false, 0xFFEADBC0, 0xFFDFCEAF, 0xFF3D2C1E, 0xFF785F47, 0xFF9A4B20),
    GREEN("green", "护眼绿", false, 0xFFC7EDCC, 0xFFB5DFBB, 0xFF213826, 0xFF4B6B51, 0xFF236B3B),
    MIST("mist", "青灰", false, 0xFFE6E9ED, 0xFFD8DDE3, 0xFF262B32, 0xFF616973, 0xFF355D8C),
    NIGHT("night", "深色", true, 0xFF121417, 0xFF1C2026, 0xFFC5CBD3, 0xFF7B838E, 0xFFD9935B),
}

@Serializable
enum class InkReaderThemeMode(val id: String, val label: String) {
    AUTO("auto", "自动"),
    DAY("day", "日间"),
    NIGHT("night", "夜间"),
}

@Serializable
enum class InkReaderFontId(val id: String, val label: String) {
    SERIF("serif", "宋体"),
    SANS("sans", "黑体"),
    KAI("kai", "楷体"),
    MONO("mono", "等宽"),
}

@Serializable
enum class InkNovelFlipMode(val id: String, val label: String, val hint: String) {
    COVER("cover", "覆盖", "纸张覆页"),
    SIMULATION("simulation", "仿真", "书页卷折"),
    SLIDE("slide", "平移", "左右滑动"),
    INSTANT("instant", "无动画", "即时切页"),
    SCROLL("scroll", "上下滚", "连续滚动"),
}

@Serializable
enum class InkComicReadMode(val id: String, val label: String) {
    SCROLL("scroll", "条漫下拉"),
    PAGE_LTR("page_ltr", "单页 · 左→右"),
    PAGE_RTL("page_rtl", "日漫 · 右→左"),
}

@Serializable
enum class InkViewMode(val id: String, val label: String) {
    GRID("grid", "网格"),
    LIST("list", "列表"),
}

@Serializable
data class InkAppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val motionIntensity: MotionIntensity = MotionIntensity.FULL,
    val hapticsEnabled: Boolean = true,
    val shelfViewMode: InkViewMode = InkViewMode.GRID,
    val exploreViewMode: InkViewMode = InkViewMode.GRID,
    val defaultExploreSort: String = "updated",
    val readerThemeMode: InkReaderThemeMode = InkReaderThemeMode.AUTO,
    val readerThemeId: InkReaderThemeId = InkReaderThemeId.SEPIA,
    val lastDayThemeId: InkReaderThemeId = InkReaderThemeId.SEPIA,
    val fontSizeSp: Float = 19f,
    val fontId: InkReaderFontId = InkReaderFontId.SERIF,
    val lineHeightMultiplier: Float = 1.85f,
    val paragraphGapDp: Float = 14f,
    val horizontalMarginDp: Float = 22f,
    val firstLineIndent: Boolean = true,
    val uniformTextColor: Boolean = false,
    val showParagraphComments: Boolean = true,
    val novelFlipMode: InkNovelFlipMode = InkNovelFlipMode.COVER,
    val comicReadMode: InkComicReadMode = InkComicReadMode.SCROLL,
    val volumeKeyTurn: Boolean = true,
    val leftHandTapMode: Boolean = false,
    val keepScreenAwake: Boolean = false,
    val hideStatusBarInReader: Boolean = false,
    val followSystemBrightness: Boolean = true,
    val customBrightness: Float = 0.55f,
    val downloadWifiOnly: Boolean = true,
) {
    fun resolveReaderTheme(systemDark: Boolean): InkReaderThemeId = when (readerThemeMode) {
        InkReaderThemeMode.NIGHT -> InkReaderThemeId.NIGHT
        InkReaderThemeMode.DAY -> if (readerThemeId.isDark) lastDayThemeId else readerThemeId
        InkReaderThemeMode.AUTO -> if (systemDark) InkReaderThemeId.NIGHT else lastDayThemeId
    }
}

@Serializable
data class InkLocalChapterDelta(
    val nodeId: String,
    val maxCoverage: Int = 0,
    val activeSeconds: Int = 0,
    val completed: Boolean = false,
)

@Serializable
data class InkLocalReadRecord(
    val workId: Int,
    val title: String,
    val type: String = "MANUSCRIPT",
    val coverUrl: String? = null,
    val authorName: String? = null,
    val nodeId: String? = null,
    val episodeNodeId: String? = null,
    val nodeTitle: String? = null,
    val nodeIndex: Int? = null,
    val nodeTotal: Int? = null,
    val blockId: String? = null,
    val offset: Double = 0.0,
    val seconds: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val pendingSync: Boolean = false,
    // Progress v2 offline outbox & conflict metadata (backward-compatible defaults)
    val editionVersion: Int = 0,
    val readingEpoch: Int = 1,
    val baseCursorSeq: Long = 0L,
    val knownServerCursorSeq: Long = 0L,
    val mutationSeq: Long = 0L,
    val charOffset: Int = 0,
    val pageIndex: Int? = null,
    val textQuotePrefix: String? = null,
    val textQuoteExact: String? = null,
    val chapterProgress: Double = 0.0,
    val bookProgress: Double = 0.0,
    val baseLocator: InkCanonicalLocatorDto? = null,
    val furthestLocator: InkCanonicalLocatorDto? = null,
    val localChanged: Boolean = false,
    val localIntent: String = "LINEAR_READ",
    val localActiveMs: Long = 0L,
    val localPageTurns: Int = 0,
    val chapterDeltas: List<InkLocalChapterDelta> = emptyList(),
    val pendingOpId: String? = null,
    val conflictPending: Boolean = false,
    val pendingConflict: InkReadingConflictDto? = null,
) {
    val effectiveEpisodeNodeId: String?
        get() = episodeNodeId?.takeIf { it.isNotBlank() } ?: nodeId?.takeIf { it.isNotBlank() }

    fun toCanonicalLocator(): InkCanonicalLocatorDto? {
        val nid = nodeId?.takeIf { it.isNotBlank() } ?: return null
        val isComic = type == "GALLERY"
        val ep = effectiveEpisodeNodeId ?: nid
        return if (isComic) {
            InkCanonicalLocatorDto(
                schema = 2,
                kind = "comic",
                nodeId = nid,
                episodeId = ep,
                pageId = nid.takeIf { it != ep } ?: nid,
                pageIndex = pageIndex,
                pageFraction = offset.coerceIn(0.0, 1.0),
                chapterProgress = chapterProgress.coerceIn(0.0, 1.0),
                bookProgress = bookProgress.coerceIn(0.0, 1.0),
            )
        } else {
            val quote = if (!textQuotePrefix.isNullOrBlank() || !textQuoteExact.isNullOrBlank()) {
                InkTextQuoteDto(prefix = textQuotePrefix.orEmpty(), exact = textQuoteExact.orEmpty())
            } else null
            InkCanonicalLocatorDto(
                schema = 2,
                kind = "novel",
                nodeId = nid,
                blockId = blockId?.takeIf { it.isNotBlank() },
                charOffset = charOffset.coerceAtLeast(0),
                blockFraction = offset.coerceIn(0.0, 1.0),
                textQuote = quote,
                chapterProgress = chapterProgress.coerceIn(0.0, 1.0),
                bookProgress = bookProgress.coerceIn(0.0, 1.0),
            )
        }
    }
}

object InkFormatters {
    private val localZone = ZoneId.systemDefault()
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val shortDateFormatter = DateTimeFormatter.ofPattern("MM-dd")

    fun workTypeLabel(type: String?): String = if (type == "GALLERY") "漫画" else "小说"

    fun episodeUnitLabel(type: String?, galleryFormat: String? = null): String = when {
        type != "GALLERY" -> "章"
        galleryFormat == "COLLECTION" -> "组"
        else -> "话"
    }

    fun completionLabel(completion: String?, type: String? = "MANUSCRIPT"): String = when (completion) {
        "COMPLETED" -> "已完结"
        "DISCONTINUED" -> "已断更"
        else -> if (type == "GALLERY") "更新中" else "连载中"
    }

    fun categoryLabel(category: String?): String = when (category) {
        "EXTRA" -> "番外"
        "NOTICE" -> "公告"
        else -> "正文"
    }

    fun essayScopeLabel(
        scope: String?,
        workType: String? = "MANUSCRIPT",
        unitLabel: String? = null,
    ): String = when (scope?.trim()?.uppercase()) {
        "WORK" -> if (workType == "GALLERY") "整部作品随笔" else "全书随笔"
        "VOLUME" -> "卷随笔"
        "CHAPTER" -> {
            val unit = unitLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (workType == "GALLERY") "话" else "章"
            "${unit}随笔"
        }
        else -> "作者随笔"
    }

    fun essayScopeCaption(
        scope: String?,
        workType: String? = "MANUSCRIPT",
        unitLabel: String? = null,
        targetName: String? = null,
    ): String {
        val base = essayScopeLabel(scope, workType, unitLabel)
        val target = targetName?.trim().orEmpty()
        return if (target.isNotEmpty() && scope?.trim()?.uppercase() != "WORK") {
            "$base · $target"
        } else {
            base
        }
    }

    fun displayNodeTitle(name: String, number: String? = null): String {
        val num = number?.trim().orEmpty()
        val cleanName = name.trim()
        return when {
            num.isEmpty() -> cleanName.ifEmpty { "未命名章节" }
            cleanName.isEmpty() -> num
            cleanName.startsWith(num) -> cleanName
            else -> "$num $cleanName"
        }
    }

    fun displayNodeTitle(node: InkDirectoryNodeDto): String =
        displayNodeTitle(node.name, node.publication?.number)

    fun displayNodeTitle(node: InkNodePayloadDto): String =
        displayNodeTitle(node.name, node.publication?.number)

    fun restrictedNodeLabel(review: InkNodeReviewStatusDto?, node: InkDirectoryNodeDto): String? {
        val prefix = node.publication?.number?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it " }.orEmpty()
        return when (review?.level) {
            "LIMITED" -> "${prefix}未过审"
            "BANNED" -> "${prefix}禁止查看"
            else -> null
        }
    }

    fun aiLevelBadge(aiLevel: String?, type: String? = "MANUSCRIPT"): String? = when (aiLevel) {
        "HUMAN" -> "人工创作"
        "AI_WRITING" -> if (type == "GALLERY") "人工构思 · AI 作画" else "人工构思 · AI 执笔"
        "AI_FULL" -> "AI 主力创作"
        else -> null
    }

    fun aiSourceLabel(source: String?): String = when (source) {
        "HUMAN" -> "人工构思"
        "AI_WISH" -> "AI 许愿生成"
        else -> "未声明"
    }

    fun licenseLabel(license: String?): String = when (license) {
        "RESERVED" -> "保留权利，其他用途另行授权"
        "BY-NC-ND" -> "CC BY-NC-ND 4.0"
        "BY-NC-SA" -> "CC BY-NC-SA 4.0"
        "BY-SA" -> "CC BY-SA 4.0"
        "BY" -> "CC BY 4.0"
        else -> "未声明"
    }

    fun characterRoleLabel(role: String?): String = when (role) {
        "PROTAGONIST" -> "主角"
        "MAIN" -> "主要角色"
        "SUPPORTING" -> "配角"
        "ANTAGONIST" -> "反派"
        else -> "角色"
    }

    fun visibilityBadge(visibility: String?): String? = when (visibility) {
        "PRIVATE" -> "仅自己可见"
        "PARTIAL" -> "部分可见"
        else -> null
    }

    fun formatDuration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        if (s < 60) return "$s 秒"
        val minutes = (s + 30) / 60
        if (minutes < 60) return "$minutes 分钟"
        val hours = minutes / 60
        val rem = minutes % 60
        return if (rem == 0) "$hours 小时" else "$hours 小时 $rem 分钟"
    }

    fun formatCount(value: Int): String = when {
        value >= 10000 -> String.format(java.util.Locale.US, "%.1f万", value / 10000.0)
        else -> value.toString()
    }

    fun formatRating(rating: InkRatingSummaryDto?): String =
        if (rating != null && rating.count > 0 && rating.average != null) {
            String.format(java.util.Locale.US, "%.1f", rating.average)
        } else {
            "—"
        }

    fun relativeTime(isoString: String?, nowMs: Long = System.currentTimeMillis()): String {
        if (isoString.isNullOrBlank()) return ""
        val instant = runCatching { Instant.parse(isoString) }.getOrNull() ?: return isoString.take(10)
        val diffSec = abs(nowMs - instant.toEpochMilli()) / 1000L
        return when {
            diffSec < 60L -> "刚刚"
            diffSec < 3600L -> "${diffSec / 60L} 分钟前"
            diffSec < 86400L -> "${diffSec / 3600L} 小时前"
            diffSec < 86400L * 7L -> "${diffSec / 86400L} 天前"
            diffSec < 86400L * 180L -> shortDateFormatter.format(instant.atZone(localZone))
            else -> dateFormatter.format(instant.atZone(localZone))
        }
    }

    fun formatFileSize(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KiB", bytes / 1024.0)
        else -> String.format(java.util.Locale.US, "%.2f MiB", bytes / (1024.0 * 1024.0))
    }

    fun formatStorageSize(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
