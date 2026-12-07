package net.igng.ink.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngTheme
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkEssaySummaryDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkWorkDetailDto

/**
 * Essays attached to a single novel chapter's ending boundary:
 * - [chapterEssays]: `CHAPTER`-scoped essays bound to this chapter (shown at chapter end).
 * - [volumeEssays]: `VOLUME`-scoped essays shown as a dedicated page when this chapter ends its volume.
 * - [bookEssays]: `WORK`-scoped essays shown as a dedicated final page when this chapter ends the book.
 */
@Immutable
internal data class NovelChapterEssaysBundle(
    val chapterEssays: List<InkEssaySummaryDto> = emptyList(),
    val volumeId: String? = null,
    val volumeTitle: String? = null,
    val volumeEssays: List<InkEssaySummaryDto> = emptyList(),
    val bookEssays: List<InkEssaySummaryDto> = emptyList(),
) {
    val hasChapterEssays: Boolean get() = chapterEssays.isNotEmpty()
    val hasVolumeEssays: Boolean get() = volumeEssays.isNotEmpty()
    val hasBookEssays: Boolean get() = bookEssays.isNotEmpty()
    val hasTrailingEssayPages: Boolean get() = hasVolumeEssays || hasBookEssays

    companion object {
        val Empty = NovelChapterEssaysBundle()
    }
}

/**
 * Precomputed index mapping a novel's public essays onto chapter endings, volume endings, and book end.
 *
 * Mirrors `packages/ink/publication.js` & `packages/ink/essays.js`:
 * - Novel volumes are top-level `BODY` `FOLDER` nodes (defensively accepting `VOLUME`).
 * - `readableNodes` preserves volume reading order, so the last readable chapter belonging to a
 *   volume is the exact boundary where that volume's essays appear.
 * - `WORK`-scoped essays appear strictly at the end of the final readable chapter of the book.
 */
@Immutable
internal class NovelWorkEssaysIndex private constructor(
    private val chapterEssaysByNodeId: Map<String, List<InkEssaySummaryDto>>,
    private val volumeEssaysByVolumeId: Map<String, List<InkEssaySummaryDto>>,
    private val workEssays: List<InkEssaySummaryDto>,
    private val volumeNodeById: Map<String, InkDirectoryNodeDto>,
    private val chapterParentByNodeId: Map<String, String>,
    private val volumeIdByLastChapterId: Map<String, String>,
) {
    fun resolveForChapter(
        chapterNodeId: String,
        chapterParentId: String? = null,
        hasNextChapter: Boolean,
    ): NovelChapterEssaysBundle {
        if (chapterNodeId.isBlank()) return NovelChapterEssaysBundle.Empty
        val chEssays = chapterEssaysByNodeId[chapterNodeId].orEmpty()

        val endedVolumeId = volumeIdByLastChapterId[chapterNodeId]
            ?: if (!hasNextChapter) {
                val fallbackParent = chapterParentId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: chapterParentByNodeId[chapterNodeId]
                fallbackParent?.takeIf { it in volumeEssaysByVolumeId }
            } else {
                null
            }
        val volEssays = endedVolumeId?.let { volumeEssaysByVolumeId[it] }.orEmpty()
        val volTitle = if (volEssays.isNotEmpty() && endedVolumeId != null) {
            volumeNodeById[endedVolumeId]?.let { InkFormatters.displayNodeTitle(it) }
                ?: volEssays.firstOrNull()?.targetName?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

        val bEssays = if (!hasNextChapter) workEssays else emptyList()

        if (chEssays.isEmpty() && volEssays.isEmpty() && bEssays.isEmpty()) {
            return NovelChapterEssaysBundle.Empty
        }
        return NovelChapterEssaysBundle(
            chapterEssays = chEssays,
            volumeId = endedVolumeId?.takeIf { volEssays.isNotEmpty() },
            volumeTitle = volTitle,
            volumeEssays = volEssays,
            bookEssays = bEssays,
        )
    }

    companion object {
        val Empty = NovelWorkEssaysIndex(
            chapterEssaysByNodeId = emptyMap(),
            volumeEssaysByVolumeId = emptyMap(),
            workEssays = emptyList(),
            volumeNodeById = emptyMap(),
            chapterParentByNodeId = emptyMap(),
            volumeIdByLastChapterId = emptyMap(),
        )

        fun build(
            work: InkWorkDetailDto?,
            readableNodes: List<InkDirectoryNodeDto>,
            essays: List<InkEssaySummaryDto>,
        ): NovelWorkEssaysIndex {
            if (work == null || work.isGallery || essays.isEmpty()) return Empty
            val validEssays = essays.filter { it.id > 0 }
            if (validEssays.isEmpty()) return Empty

            val workEssays = mutableListOf<InkEssaySummaryDto>()
            val volumeEssaysMap = LinkedHashMap<String, MutableList<InkEssaySummaryDto>>()
            val chapterEssaysMap = LinkedHashMap<String, MutableList<InkEssaySummaryDto>>()

            for (essay in validEssays) {
                when (essay.normalizedScope) {
                    "WORK" -> if (essay.nodeId.isNullOrBlank()) workEssays.add(essay)
                    "VOLUME" -> {
                        val targetId = essay.nodeId?.trim()?.takeIf { it.isNotEmpty() }
                        if (targetId != null) {
                            volumeEssaysMap.getOrPut(targetId) { mutableListOf() }.add(essay)
                        }
                    }
                    "CHAPTER" -> {
                        val targetId = essay.nodeId?.trim()?.takeIf { it.isNotEmpty() }
                        if (targetId != null) {
                            chapterEssaysMap.getOrPut(targetId) { mutableListOf() }.add(essay)
                        }
                    }
                }
            }

            if (workEssays.isEmpty() && volumeEssaysMap.isEmpty() && chapterEssaysMap.isEmpty()) {
                return Empty
            }

            val volumeNodeById = LinkedHashMap<String, InkDirectoryNodeDto>()
            val chapterParentByNodeId = LinkedHashMap<String, String>()
            for (node in work.nodes) {
                val isBody = node.space == "BODY" || node.space.isBlank()
                if (!isBody || node.id.isBlank()) continue
                if (node.kind == "FOLDER" || node.kind == "VOLUME") {
                    volumeNodeById[node.id] = node
                } else {
                    val parent = node.parentId?.trim()?.takeIf { it.isNotEmpty() }
                    if (parent != null) {
                        chapterParentByNodeId[node.id] = parent
                    }
                }
            }

            // Record the final readable chapter of each volume in reading order.
            val lastChapterByVolumeId = LinkedHashMap<String, String>()
            for (node in readableNodes) {
                val volId = node.parentId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: chapterParentByNodeId[node.id]
                if (volId != null && (volId in volumeNodeById || volId in volumeEssaysMap)) {
                    lastChapterByVolumeId[volId] = node.id
                }
            }
            val volumeIdByLastChapterId = LinkedHashMap<String, String>(lastChapterByVolumeId.size)
            for ((volId, chId) in lastChapterByVolumeId) {
                volumeIdByLastChapterId[chId] = volId
            }

            return NovelWorkEssaysIndex(
                chapterEssaysByNodeId = chapterEssaysMap,
                volumeEssaysByVolumeId = volumeEssaysMap,
                workEssays = workEssays,
                volumeNodeById = volumeNodeById,
                chapterParentByNodeId = chapterParentByNodeId,
                volumeIdByLastChapterId = volumeIdByLastChapterId,
            )
        }
    }
}

/**
 * Estimates the vertical height (in pixels) needed to render [essays] inline at the end of a chapter's
 * final prose page. Intentionally includes a conservative safety cushion so cards never clip at the
 * bottom edge of a paginated page; overflowing lists cleanly promote to [NovelPageKind.ChapterEssays].
 */
internal fun measureInlineChapterEssaysHeightPx(
    essays: List<InkEssaySummaryDto>,
    metrics: ReaderPageMetrics,
    textMeasurer: TextMeasurer,
    titleStyle: TextStyle,
    excerptStyle: TextStyle,
    metaStyle: TextStyle,
): Int {
    if (essays.isEmpty()) return 0
    val d = metrics.density
    val cardInnerWidthPx = (metrics.contentWidthPx - (46f * d).toInt()).coerceAtLeast(80)
    val headerHeightPx = (34f * d).toInt()
    val cardGapPx = (8f * d).toInt()
    val cardVerticalPaddingPx = (24f * d).toInt()
    val safetyCushionPx = (14f * d).toInt()

    var total = headerHeightPx + safetyCushionPx
    essays.forEachIndexed { idx, essay ->
        if (idx > 0) total += cardGapPx
        val titleText = essay.title.ifBlank { "未命名随笔" }
        val titleH = textMeasurer.measure(
            text = AnnotatedString(titleText),
            style = titleStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = cardInnerWidthPx),
        ).size.height

        val excerpt = essay.resolvedExcerpt
        val excerptH = if (!excerpt.isNullOrBlank()) {
            (4f * d).toInt() + textMeasurer.measure(
                text = AnnotatedString(excerpt),
                style = excerptStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = cardInnerWidthPx),
            ).size.height
        } else {
            0
        }

        val timeText = InkFormatters.relativeTime(essay.publishedAt ?: essay.updatedAt)
        val timeH = if (timeText.isNotBlank()) {
            (4f * d).toInt() + textMeasurer.measure(
                text = AnnotatedString(timeText),
                style = metaStyle,
                maxLines = 1,
                constraints = Constraints(maxWidth = cardInnerWidthPx),
            ).size.height
        } else {
            0
        }

        total += cardVerticalPaddingPx + titleH + excerptH + timeH
    }
    return total
}

@Composable
internal fun ChapterEssaysInlineSection(
    essays: List<InkEssaySummaryDto>,
    prefs: InkAppPreferences,
    isDark: Boolean,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    accentColor: Color,
    interactive: Boolean,
    onOpenEssay: (essayId: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (essays.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Article,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "本章随笔",
                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                color = accentColor,
            )
            Text(
                text = "· 共 ${essays.size} 篇",
                style = IgngTheme.type.meta,
                color = mutedColor.copy(alpha = 0.85f),
            )
        }
        essays.forEach { essay ->
            NovelEssayItemCard(
                essay = essay,
                prefs = prefs,
                isDark = isDark,
                inkColor = inkColor,
                mutedColor = mutedColor,
                surfaceColor = surfaceColor,
                interactive = interactive,
                onClick = { onOpenEssay(essay.id) },
            )
        }
    }
}

@Composable
internal fun NovelStandaloneEssayPage(
    kind: NovelPageKind,
    chapterTitle: String,
    chapterCommentCount: Int,
    isCompleted: Boolean,
    hasNextChapter: Boolean,
    prefs: InkAppPreferences,
    isDark: Boolean,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    accentColor: Color,
    interactive: Boolean,
    onOpenEssay: (essayId: Int) -> Unit,
    onOpenChapterComments: () -> Unit,
    onOpenWorkDetail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val essays = when (kind) {
        is NovelPageKind.ChapterEssays -> kind.essays
        is NovelPageKind.VolumeEssays -> kind.essays
        is NovelPageKind.BookEssays -> kind.essays
        NovelPageKind.Prose -> emptyList()
    }
    val scrollModifier = if (interactive) {
        Modifier.verticalScroll(rememberScrollState())
    } else {
        Modifier
    }

    val eyebrow = when (kind) {
        is NovelPageKind.ChapterEssays -> "本章完 · 本章随笔"
        is NovelPageKind.VolumeEssays -> "卷末随笔"
        is NovelPageKind.BookEssays -> if (isCompleted) "全书完 · 全书随笔" else "已读到最新一章 · 全书随笔"
        NovelPageKind.Prose -> ""
    }
    val heading = when (kind) {
        is NovelPageKind.ChapterEssays -> "本章随笔"
        is NovelPageKind.VolumeEssays -> kind.volumeTitle?.takeIf { it.isNotBlank() } ?: "本卷随笔"
        is NovelPageKind.BookEssays -> "全书随笔"
        NovelPageKind.Prose -> ""
    }
    val subtitle = when (kind) {
        is NovelPageKind.ChapterEssays -> buildString {
            if (chapterTitle.isNotBlank()) append("$chapterTitle · ")
            append("共 ${essays.size} 篇，点击阅读全文")
        }
        is NovelPageKind.VolumeEssays -> "本卷正文已结束 · 共 ${essays.size} 篇随笔，点击阅读全文"
        is NovelPageKind.BookEssays -> if (isCompleted) {
            "感谢阅读完本作品 · 共 ${essays.size} 篇全书随笔，点击阅读全文"
        } else {
            "已读到公开内容结尾 · 共 ${essays.size} 篇全书随笔，点击阅读全文"
        }
        NovelPageKind.Prose -> ""
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(scrollModifier)
            .padding(top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Literary page header
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Article,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = eyebrow,
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                )
            }
            Text(
                text = heading,
                style = chapterHeadingStyle(prefs, inkColor),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = IgngTheme.type.meta,
                color = mutedColor,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.8.dp)
                .background(mutedColor.copy(alpha = 0.22f)),
        )

        // All essays for this scope
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            essays.forEach { essay ->
                NovelEssayItemCard(
                    essay = essay,
                    prefs = prefs,
                    isDark = isDark,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    surfaceColor = surfaceColor,
                    interactive = interactive,
                    onClick = { onOpenEssay(essay.id) },
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        // Trailing footer contextual to page kind
        when (kind) {
            is NovelPageKind.ChapterEssays -> {
                if (!hasNextChapter && kind.showBookEndFooter) {
                    NovelBookEndCompactCard(
                        isCompleted = isCompleted,
                        chapterCommentCount = chapterCommentCount,
                        showChapterDiscussion = true,
                        inkColor = inkColor,
                        mutedColor = mutedColor,
                        surfaceColor = surfaceColor,
                        interactive = interactive,
                        onOpenChapterComments = onOpenChapterComments,
                        onOpenWorkDetail = onOpenWorkDetail,
                    )
                } else {
                    ChapterDiscussionQuietPill(
                        chapterCommentCount = chapterCommentCount,
                        mutedColor = mutedColor,
                        interactive = interactive,
                        onOpenChapterComments = onOpenChapterComments,
                    )
                }
            }
            is NovelPageKind.VolumeEssays -> {
                if (kind.showBookEndActions) {
                    NovelBookEndCompactCard(
                        isCompleted = isCompleted,
                        chapterCommentCount = chapterCommentCount,
                        showChapterDiscussion = false,
                        inkColor = inkColor,
                        mutedColor = mutedColor,
                        surfaceColor = surfaceColor,
                        interactive = interactive,
                        onOpenChapterComments = onOpenChapterComments,
                        onOpenWorkDetail = onOpenWorkDetail,
                    )
                } else {
                    NovelQuietPageEndHint(
                        text = "继续翻页进入下一卷",
                        mutedColor = mutedColor,
                    )
                }
            }
            is NovelPageKind.BookEssays -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IgngButton(
                        text = "作品详情",
                        style = IgngButtonStyle.Secondary,
                        enabled = interactive,
                        compact = true,
                        onClick = onOpenWorkDetail,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            NovelPageKind.Prose -> Unit
        }
    }
}

/**
 * Standalone-feel interlude section rendered in continuous scroll mode for volume essays and book essays.
 */
@Composable
internal fun NovelScrollEssayInterlude(
    eyebrow: String,
    heading: String,
    subtitle: String,
    essays: List<InkEssaySummaryDto>,
    prefs: InkAppPreferences,
    isDark: Boolean,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    accentColor: Color,
    showBookEndWorkDetail: Boolean,
    isCompleted: Boolean,
    onOpenEssay: (essayId: Int) -> Unit,
    onOpenWorkDetail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp)
            .clip(shape)
            .background(surfaceColor.copy(alpha = if (isDark) 0.48f else 0.56f))
            .border(0.8.dp, mutedColor.copy(alpha = 0.22f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Article,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = eyebrow,
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                )
            }
            Text(
                text = heading,
                style = IgngTheme.type.sectionTitle.copy(
                    fontFamily = resolveReaderFontFamily(prefs.fontId),
                ),
                color = inkColor,
            )
            Text(
                text = subtitle,
                style = IgngTheme.type.meta,
                color = mutedColor,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            essays.forEach { essay ->
                NovelEssayItemCard(
                    essay = essay,
                    prefs = prefs,
                    isDark = isDark,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    surfaceColor = surfaceColor,
                    interactive = true,
                    onClick = { onOpenEssay(essay.id) },
                )
            }
        }

        if (showBookEndWorkDetail) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (isCompleted) "感谢阅读完本作品，欢迎前往作品详情分享你的书评。" else "已读到公开内容结尾，作者更新后会第一时间提醒。",
                style = IgngTheme.type.meta,
                color = mutedColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            IgngButton(
                text = "作品详情",
                style = IgngButtonStyle.Secondary,
                compact = true,
                onClick = onOpenWorkDetail,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun NovelEssayItemCard(
    essay: InkEssaySummaryDto,
    prefs: InkAppPreferences,
    isDark: Boolean,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    interactive: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val cardBg = surfaceColor.copy(alpha = if (isDark) 0.78f else 0.82f)
    val borderColor = mutedColor.copy(alpha = if (isDark) 0.24f else 0.20f)
    val fontFamily = resolveReaderFontFamily(prefs.fontId)
    val excerpt = essay.resolvedExcerpt
    val timeText = InkFormatters.relativeTime(essay.publishedAt ?: essay.updatedAt)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg)
            .border(0.75.dp, borderColor, shape)
            .then(if (interactive) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = essay.title.ifBlank { "未命名随笔" },
                style = IgngTheme.type.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = fontFamily,
                ),
                color = inkColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!excerpt.isNullOrBlank()) {
                Text(
                    text = excerpt,
                    style = IgngTheme.type.caption,
                    color = mutedColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (timeText.isNotBlank()) {
                Text(
                    text = timeText,
                    style = IgngTheme.type.meta,
                    color = mutedColor.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "查看随笔",
            tint = mutedColor.copy(alpha = 0.78f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ChapterDiscussionQuietPill(
    chapterCommentCount: Int,
    mutedColor: Color,
    interactive: Boolean,
    onOpenChapterComments: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .then(if (interactive) Modifier.clickable(onClick = onOpenChapterComments) else Modifier)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                tint = mutedColor.copy(alpha = 0.85f),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = if (chapterCommentCount > 0) "本章讨论（$chapterCommentCount）" else "发表本章感想",
                style = IgngTheme.type.meta,
                color = mutedColor.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun NovelBookEndCompactCard(
    isCompleted: Boolean,
    chapterCommentCount: Int,
    showChapterDiscussion: Boolean,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    interactive: Boolean,
    onOpenChapterComments: () -> Unit,
    onOpenWorkDetail: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(surfaceColor.copy(alpha = 0.65f))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (isCompleted) "全书完" else "已读到最新一章",
            style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = inkColor,
        )
        Text(
            text = if (isCompleted) "感谢阅读完本作品，欢迎分享你的书评与感想。" else "已读到公开内容的结尾，作者更新后会第一时间提醒。",
            style = IgngTheme.type.meta,
            color = mutedColor,
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showChapterDiscussion) {
                IgngButton(
                    text = if (chapterCommentCount > 0) "本章讨论 ($chapterCommentCount)" else "本章讨论",
                    icon = Icons.Outlined.ChatBubbleOutline,
                    style = IgngButtonStyle.Secondary,
                    enabled = interactive,
                    compact = true,
                    onClick = onOpenChapterComments,
                    modifier = Modifier.weight(1f),
                )
            }
            IgngButton(
                text = "作品详情",
                style = IgngButtonStyle.Primary,
                enabled = interactive,
                compact = true,
                onClick = onOpenWorkDetail,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NovelQuietPageEndHint(
    text: String,
    mutedColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(0.75.dp)
                .background(mutedColor.copy(alpha = 0.28f)),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = IgngTheme.type.meta,
            color = mutedColor.copy(alpha = 0.72f),
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(0.75.dp)
                .background(mutedColor.copy(alpha = 0.28f)),
        )
    }
}
