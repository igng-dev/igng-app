package net.igng.ink.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngSwitchRow
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTone
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkComicReadMode
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkReaderFontId
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkReaderThemeMode
import kotlin.math.roundToInt

/**
 * Compact, non-blocking top floating notice pill for immersive reading feedback
 * (boundary hints such as "已是第一章", copy confirmations, lightweight errors).
 *
 * Intentionally avoids Material3 `Surface` / clickable modifiers so every touch event
 * passes straight through to the reading stage underneath.
 */
@Composable
internal fun ReaderTopBanner(
    message: ReaderBannerMessage?,
    safeInsets: ReaderSafeInsets,
    chromeVisible: Boolean,
    isNight: Boolean,
    modifier: Modifier = Modifier,
) {
    val targetTopPadding = safeInsets.top + if (chromeVisible) 62.dp else 10.dp
    val topPadding by animateDpAsState(
        targetValue = targetTopPadding,
        animationSpec = tween(durationMillis = 160),
        label = "readerTopBannerOffset",
    )

    // Latch last non-null payload so exit animation fades smoothly without text blanking out
    var lastMessage by remember { mutableStateOf<ReaderBannerMessage?>(null) }
    if (message != null) {
        lastMessage = message
    }
    val displayed = message ?: lastMessage
    val effectiveTone = displayed?.tone ?: ReaderBannerTone.NEUTRAL

    val bgColor = when {
        effectiveTone == ReaderBannerTone.ERROR -> if (isNight) Color(0xEB3B1D22) else Color(0xF2FEF2F2)
        isNight -> Color(0xE6222730)
        else -> Color(0xEB22252B)
    }
    val borderColor = when {
        effectiveTone == ReaderBannerTone.ERROR -> if (isNight) Color(0x66F87171) else Color(0x55DC2626)
        isNight -> Color(0x38FFFFFF)
        else -> Color(0x28FFFFFF)
    }
    val textColor = when {
        effectiveTone == ReaderBannerTone.ERROR -> if (isNight) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
        else -> Color(0xFFF4F6F9)
    }
    val dotColor = when (effectiveTone) {
        ReaderBannerTone.ERROR -> if (isNight) Color(0xFFF87171) else Color(0xFFDC2626)
        ReaderBannerTone.BOUNDARY -> IgngTheme.colors.accent
        ReaderBannerTone.NEUTRAL -> Color(0xFF9CA3AF)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topPadding, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = message != null,
            enter = slideInVertically(animationSpec = tween(160)) { -it / 2 } + fadeIn(animationSpec = tween(150)),
            exit = slideOutVertically(animationSpec = tween(140)) { -it / 2 } + fadeOut(animationSpec = tween(140)),
        ) {
            if (displayed != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bgColor)
                        .border(0.7.dp, borderColor, RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = displayed.text,
                        style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Persistent, non-blocking top pill for chapter transitions.
 *
 * Shows a lightweight progress label while the next chapter is loading and an inline retry action
 * when it failed, so a slow/failed cross-chapter turn never looks like a frozen reader.
 */
@Composable
internal fun ReaderChapterStatusPill(
    loading: Boolean,
    errorMessage: String?,
    safeInsets: ReaderSafeInsets,
    chromeVisible: Boolean,
    isNight: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
) {
    val hasError = !errorMessage.isNullOrBlank()
    if (!loading && !hasError) return

    val bgColor = if (isNight) Color(0xE6222730) else Color(0xF2FFFFFF)
    val borderColor = if (isNight) Color(0x38FFFFFF) else Color(0x1F000000)
    val textColor = if (isNight) Color(0xFFF4F6F9) else Color(0xFF1F2329)
    val mutedColor = if (isNight) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val errorColor = if (isNight) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    val accent = IgngTheme.colors.accent
    val topPadding = safeInsets.top + if (chromeVisible) 62.dp else 8.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topPadding, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(bgColor)
                .border(0.7.dp, borderColor, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.6.dp,
                    color = mutedColor,
                )
                Text("正在加载内容…", style = IgngTheme.type.meta, color = textColor)
                if (onCancel != null) {
                    Text(
                        "取消",
                        style = IgngTheme.type.badge,
                        color = accent,
                        modifier = Modifier.clickable(onClick = onCancel).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            } else {
                Text(
                    text = errorMessage ?: "章节加载失败",
                    style = IgngTheme.type.meta,
                    color = errorColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("重试", style = IgngTheme.type.badge, color = accent)
                }
            }
        }
    }
}

/**
 * Top immersive reader chrome (Fanqie/Qidian style).
 */
@Composable
internal fun ReaderTopChrome(
    visible: Boolean,
    safeInsets: ReaderSafeInsets,
    workTitle: String,
    chapterTitle: String,
    syncStatusLabel: String = "",
    readingEpoch: Int = 1,
    isBookmarked: Boolean,
    bookmarkBusy: Boolean = false,
    isNight: Boolean,
    isGallery: Boolean = false,
    chapterCommentCount: Int = 0,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenChapterComments: () -> Unit = {},
    onOpenWorkDetail: () -> Unit,
    onOpenEssays: () -> Unit,
    onOpenDownload: (() -> Unit)? = null,
    onRefreshChapter: () -> Unit,
    onResetReadingEpoch: (() -> Unit)? = null,
    onReportChapter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barBg = if (isNight) Color(0xF0171A1F) else Color(0xF5FCFAF5)
    val ink = if (isNight) Color(0xFFE3E7EE) else Color(0xFF1F2329)
    val muted = if (isNight) Color(0xFF939BA6) else Color(0xFF6B7280)
    val accent = IgngTheme.colors.accent
    var menuExpanded by remember { mutableStateOf(false) }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(barBg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(top = safeInsets.top),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = ink,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = workTitle.ifBlank { "阅读器" },
                        style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (chapterTitle.isNotBlank() || syncStatusLabel.isNotBlank()) {
                        val subtitle = buildString {
                            if (chapterTitle.isNotBlank()) append(chapterTitle)
                            if (readingEpoch > 1) {
                                if (isNotEmpty()) append(" · ")
                                append("第${readingEpoch}周目")
                            }
                            if (syncStatusLabel.isNotBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(syncStatusLabel)
                            }
                        }
                        Text(
                            text = subtitle,
                            style = IgngTheme.type.meta,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onOpenChapterComments, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = if (isGallery) "本话讨论" else "本章讨论",
                        tint = if (chapterCommentCount > 0) accent else ink,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onToggleBookmark,
                    enabled = !bookmarkBusy,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isBookmarked) "取消当前位置书签" else "添加当前位置书签",
                        tint = if (isBookmarked) accent else ink,
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = "更多选项",
                            tint = ink,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                val unitLabel = if (isGallery) "本话" else "本章"
                                val label = if (chapterCommentCount > 0) "${unitLabel}讨论（$chapterCommentCount）" else "${unitLabel}讨论"
                                Text(label, style = IgngTheme.type.bodyMedium)
                            },
                            onClick = { menuExpanded = false; onOpenChapterComments() },
                        )
                        DropdownMenuItem(
                            text = { Text("作品详情页", style = IgngTheme.type.bodyMedium) },
                            onClick = { menuExpanded = false; onOpenWorkDetail() },
                        )
                        if (isGallery) {
                            DropdownMenuItem(
                                text = { Text("作者随笔", style = IgngTheme.type.bodyMedium) },
                                onClick = { menuExpanded = false; onOpenEssays() },
                            )
                        }
                        if (onOpenDownload != null) {
                            DropdownMenuItem(
                                text = { Text("离线缓存章节", style = IgngTheme.type.bodyMedium) },
                                onClick = { menuExpanded = false; onOpenDownload() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("重新加载本章", style = IgngTheme.type.bodyMedium) },
                            onClick = { menuExpanded = false; onRefreshChapter() },
                        )
                        if (onResetReadingEpoch != null) {
                            DropdownMenuItem(
                                text = { Text("从头重读（开启新周目）", style = IgngTheme.type.bodyMedium) },
                                onClick = { menuExpanded = false; onResetReadingEpoch() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("举报本章内容", style = IgngTheme.type.bodyMedium) },
                            onClick = { menuExpanded = false; onReportChapter() },
                        )
                    }
                }
            }
            IgngHairlineDivider()
        }
    }
}

/**
 * Non-modal floating sync pill anchored near the bottom of the reader for cross-device merge
 * feedback (undoable auto-merge), conflict choices, or returning to mainline after lookup.
 */
@Composable
internal fun ReaderSyncFloatingPill(
    event: ReaderSyncUiEvent?,
    safeInsets: ReaderSafeInsets,
    chromeVisible: Boolean,
    isNight: Boolean,
    onAdoptRemote: (ReaderSyncUiEvent.ConflictChoice) -> Unit,
    onKeepLocal: (ReaderSyncUiEvent.ConflictChoice) -> Unit,
    onUndoAutoMerge: (ReaderSyncUiEvent.FastForwardWithUndo) -> Unit,
    onReturnToMainline: (ReaderSyncUiEvent.MainlineHint) -> Unit,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bottomPadding by animateDpAsState(
        targetValue = safeInsets.bottom + if (chromeVisible) 136.dp else 20.dp,
        animationSpec = tween(durationMillis = 160),
        label = "readerSyncPillOffset",
    )
    val bgColor = if (isNight) Color(0xF01C212A) else Color(0xF7FFFFFF)
    val borderColor = if (isNight) Color(0x40FFFFFF) else Color(0x22000000)
    val textColor = if (isNight) Color(0xFFF3F6FA) else Color(0xFF1F2329)
    val mutedColor = if (isNight) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val accent = IgngTheme.colors.accent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomPadding, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = event != null,
            enter = slideInVertically(animationSpec = tween(180)) { it / 2 } + fadeIn(animationSpec = tween(150)),
            exit = slideOutVertically(animationSpec = tween(140)) { it / 2 } + fadeOut(animationSpec = tween(140)),
        ) {
            if (event != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(bgColor)
                        .border(0.8.dp, borderColor, RoundedCornerShape(14.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val headline = when (event) {
                        is ReaderSyncUiEvent.FastForwardWithUndo -> event.message
                        is ReaderSyncUiEvent.ConflictChoice -> event.message
                        is ReaderSyncUiEvent.MainlineHint -> event.message
                    }
                    Text(
                        text = headline,
                        style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium),
                        color = textColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when (event) {
                            is ReaderSyncUiEvent.ConflictChoice -> {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onKeepLocal(event) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text("以本机为准", style = IgngTheme.type.badge, color = mutedColor)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(accent.copy(alpha = 0.16f))
                                        .clickable { onAdoptRemote(event) }
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Text("跳转同步", style = IgngTheme.type.badge, color = accent)
                                }
                            }
                            is ReaderSyncUiEvent.FastForwardWithUndo -> {
                                if (event.undoLocator != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(accent.copy(alpha = 0.16f))
                                            .clickable { onUndoAutoMerge(event) }
                                            .padding(horizontal = 12.dp, vertical = 5.dp),
                                    ) {
                                        Text("撤销", style = IgngTheme.type.badge, color = accent)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onDismiss(event.eventSeq) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text("知道了", style = IgngTheme.type.badge, color = mutedColor)
                                }
                            }
                            is ReaderSyncUiEvent.MainlineHint -> {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onDismiss(event.eventSeq) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text("留在本章", style = IgngTheme.type.badge, color = mutedColor)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(accent.copy(alpha = 0.16f))
                                        .clickable { onReturnToMainline(event) }
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Text("返回主线", style = IgngTheme.type.badge, color = accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bottom immersive reader chrome: chapter progress scrubber with preview bubble & undo-jump,
 * plus 4 Fanqie/Qidian primary buttons (目录 / 角色与设定 / 日夜切换 / 设置 Aa).
 */
@Composable
internal fun ReaderBottomChrome(
    visible: Boolean,
    safeInsets: ReaderSafeInsets,
    isGallery: Boolean,
    isNight: Boolean,
    readableNodes: List<InkDirectoryNodeDto>,
    currentIndex: Int,
    bookProgressIndex: BookProgressIndex = BookProgressIndex.Empty,
    canUndoJump: Boolean,
    onUndoJump: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onOpenToc: () -> Unit,
    onOpenSupplemental: () -> Unit,
    onToggleNight: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barBg = if (isNight) Color(0xF0171A1F) else Color(0xF5FCFAF5)
    val ink = if (isNight) Color(0xFFE3E7EE) else Color(0xFF1F2329)
    val muted = if (isNight) Color(0xFF939BA6) else Color(0xFF6B7280)
    val accent = IgngTheme.colors.accent
    val navBottom = safeInsets.bottom

    val maxIdx = (readableNodes.size - 1).coerceAtLeast(0)
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember(currentIndex) { mutableFloatStateOf(currentIndex.coerceIn(0, maxIdx).toFloat()) }
    val previewIdx = scrubValue.roundToInt().coerceIn(0, maxIdx)
    val previewNode = readableNodes.getOrNull(previewIdx)
    val unit = if (isGallery) "话" else "章"

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Preview bubble when dragging progress slider
            if (scrubbing && previewNode != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(barBg)
                            .border(0.75.dp, muted.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = InkFormatters.displayNodeTitle(previewNode),
                            style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val previewBookPercent = bookProgressIndex.chapterStartPercentText(previewIdx)
                        Text(
                            text = if (previewBookPercent != null) {
                                "${previewIdx + 1} / ${readableNodes.size} · 全书 $previewBookPercent"
                            } else {
                                "${previewIdx + 1} / ${readableNodes.size}"
                            },
                            style = IgngTheme.type.mono,
                            color = accent,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(barBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(bottom = navBottom),
            ) {
                IgngHairlineDivider()

                // Undo-jump pill (when user jumped via slider or TOC)
                if (canUndoJump) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(accent.copy(alpha = 0.14f))
                                .clickable(onClick = onUndoJump)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "返回跳转前章节",
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "返回上一阅读位置",
                                style = IgngTheme.type.badge,
                                color = accent,
                            )
                        }
                    }
                }

                // Chapter progress scrubber row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "上一$unit",
                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                        color = if (currentIndex > 0) ink else muted.copy(alpha = 0.45f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = currentIndex > 0, onClick = onPrevChapter)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                    Slider(
                        value = if (scrubbing) scrubValue else currentIndex.coerceIn(0, maxIdx).toFloat(),
                        onValueChange = {
                            scrubbing = true
                            scrubValue = it
                        },
                        onValueChangeFinished = {
                            scrubbing = false
                            val target = scrubValue.roundToInt().coerceIn(0, maxIdx)
                            if (target != currentIndex) {
                                onJumpToIndex(target)
                            }
                        },
                        valueRange = 0f..maxIdx.toFloat().coerceAtLeast(1f),
                        enabled = readableNodes.size > 1,
                        colors = SliderDefaults.colors(
                            thumbColor = accent,
                            activeTrackColor = accent,
                            inactiveTrackColor = muted.copy(alpha = 0.28f),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "下一$unit",
                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                        color = if (currentIndex < maxIdx) ink else muted.copy(alpha = 0.45f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = currentIndex < maxIdx, onClick = onNextChapter)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                }

                // 4 Main Action Buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    ChromeActionButton(
                        icon = Icons.Rounded.FormatListBulleted,
                        label = "目录",
                        tint = ink,
                        onClick = onOpenToc,
                        modifier = Modifier.weight(1f),
                    )
                    ChromeActionButton(
                        icon = Icons.Outlined.PeopleOutline,
                        label = "角色与设定",
                        tint = ink,
                        onClick = onOpenSupplemental,
                        modifier = Modifier.weight(1f),
                    )
                    ChromeActionButton(
                        icon = if (isNight) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        label = if (isNight) "日间" else "夜间",
                        tint = ink,
                        onClick = onToggleNight,
                        modifier = Modifier.weight(1f),
                    )
                    ChromeActionButton(
                        icon = Icons.Rounded.TextFields,
                        label = "设置",
                        tint = ink,
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChromeActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = IgngTheme.type.badge,
            color = tint,
        )
    }
}

/**
 * Live-preview reader preferences bottom sheet (`Aa` settings).
 * Shared by both Novel/Comic readers and Profile "Default Reader Preferences".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderSettingsSheet(
    prefs: InkAppPreferences,
    isGallery: Boolean?,
    onUpdate: ((InkAppPreferences) -> InkAppPreferences) -> Unit,
    onDismiss: () -> Unit,
    sheetGesturesEnabled: Boolean = true,
) {
    val colors = IgngTheme.colors

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = when (isGallery) {
            true -> "漫画阅读设置"
            false -> "阅读排版与偏好"
            null -> "默认阅读偏好"
        },
        subtitle = "调整实时生效并自动保存",
        scrollable = true,
        sheetGesturesEnabled = sheetGesturesEnabled,
    ) {
        // 1. Brightness
        IgngSwitchRow(
            title = "亮度跟随系统",
            checked = prefs.followSystemBrightness,
            onCheckedChange = { follow -> onUpdate { it.copy(followSystemBrightness = follow) } },
        )
        if (!prefs.followSystemBrightness) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("亮度", style = IgngTheme.type.caption, color = colors.textSecondary)
                Slider(
                    value = prefs.customBrightness,
                    onValueChange = { v -> onUpdate { it.copy(customBrightness = v.coerceIn(0.05f, 1f)) } },
                    valueRange = 0.05f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.lineStrong,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text("${(prefs.customBrightness * 100).roundToInt()}%", style = IgngTheme.type.mono, color = colors.textMuted)
            }
        }

        Spacer(Modifier.height(10.dp))

        // 2. Reader Theme Mode & 6 Paper Swatches
        Text("阅读主题模式", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
        Spacer(Modifier.height(6.dp))
        IgngSegmentedTabs(
            items = InkReaderThemeMode.entries,
            selected = prefs.readerThemeMode,
            labelOf = { it.label },
            onSelect = { mode -> onUpdate { it.copy(readerThemeMode = mode) } },
        )

        Spacer(Modifier.height(10.dp))
        Text("纸张配色", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            InkReaderThemeId.entries.forEach { theme ->
                val selected = prefs.readerThemeId == theme
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onUpdate { cur ->
                                cur.copy(
                                    readerThemeId = theme,
                                    readerThemeMode = if (theme.isDark) InkReaderThemeMode.NIGHT else InkReaderThemeMode.DAY,
                                    lastDayThemeId = if (!theme.isDark) theme else cur.lastDayThemeId,
                                )
                            }
                        }
                        .padding(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(theme.bgHex))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) colors.accent else colors.lineStrong,
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = theme.label,
                        style = IgngTheme.type.badge,
                        color = if (selected) colors.accent else colors.textSecondary,
                    )
                }
            }
        }

        // 3. Novel typography & flip modes
        if (isGallery != true) {
            Spacer(Modifier.height(14.dp))
            Text("字号 · ${prefs.fontSizeSp.roundToInt()} sp", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IgngButton(
                    text = "A-",
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = { onUpdate { it.copy(fontSizeSp = (it.fontSizeSp - 1f).coerceAtLeast(14f)) } },
                )
                Slider(
                    value = prefs.fontSizeSp,
                    onValueChange = { v -> onUpdate { it.copy(fontSizeSp = v) } },
                    valueRange = 14f..28f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.lineStrong,
                    ),
                    modifier = Modifier.weight(1f),
                )
                IgngButton(
                    text = "A+",
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = { onUpdate { it.copy(fontSizeSp = (it.fontSizeSp + 1f).coerceAtMost(28f)) } },
                )
            }

            Spacer(Modifier.height(10.dp))
            Text("字体", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            IgngSegmentedTabs(
                items = InkReaderFontId.entries,
                selected = prefs.fontId,
                labelOf = { it.label },
                onSelect = { font -> onUpdate { it.copy(fontId = font) } },
            )

            Spacer(Modifier.height(12.dp))
            Text("翻页方式", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InkNovelFlipMode.entries.forEach { mode ->
                    IgngTagChip(
                        text = mode.label,
                        selected = prefs.novelFlipMode == mode,
                        tone = if (prefs.novelFlipMode == mode) IgngTone.ACCENT else IgngTone.NEUTRAL,
                        onClick = { onUpdate { it.copy(novelFlipMode = mode) } },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("行距 · ${String.format(java.util.Locale.US, "%.2f", prefs.lineHeightMultiplier)}x", style = IgngTheme.type.caption, color = colors.textSecondary)
            Slider(
                value = prefs.lineHeightMultiplier,
                onValueChange = { v -> onUpdate { it.copy(lineHeightMultiplier = v) } },
                valueRange = 1.4f..2.3f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.lineStrong),
            )

            Text("段距 · ${prefs.paragraphGapDp.roundToInt()} dp", style = IgngTheme.type.caption, color = colors.textSecondary)
            Slider(
                value = prefs.paragraphGapDp,
                onValueChange = { v -> onUpdate { it.copy(paragraphGapDp = v) } },
                valueRange = 6f..28f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.lineStrong),
            )

            Text("页边距 · ${prefs.horizontalMarginDp.roundToInt()} dp", style = IgngTheme.type.caption, color = colors.textSecondary)
            Slider(
                value = prefs.horizontalMarginDp,
                onValueChange = { v -> onUpdate { it.copy(horizontalMarginDp = v) } },
                valueRange = 12f..36f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.lineStrong),
            )

            IgngSwitchRow(
                title = "首行缩进两字符",
                checked = prefs.firstLineIndent,
                onCheckedChange = { v -> onUpdate { it.copy(firstLineIndent = v) } },
            )
            IgngSwitchRow(
                title = "统一正文文字颜色",
                subtitle = "开启后忽略作者自定义彩色高亮，保持纯粹排版",
                checked = prefs.uniformTextColor,
                onCheckedChange = { v -> onUpdate { it.copy(uniformTextColor = v) } },
            )
            IgngSwitchRow(
                title = "显示段评气泡",
                subtitle = "仅在已有评论的段落末尾显示轻量计数",
                checked = prefs.showParagraphComments,
                onCheckedChange = { v -> onUpdate { it.copy(showParagraphComments = v) } },
            )
        }

        // 4. Comic mode
        if (isGallery != false) {
            Spacer(Modifier.height(14.dp))
            Text("漫画阅读模式", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            IgngSegmentedTabs(
                items = InkComicReadMode.entries,
                selected = prefs.comicReadMode,
                labelOf = { it.label },
                onSelect = { mode -> onUpdate { it.copy(comicReadMode = mode) } },
            )
        }

        // 5. Common controls
        Spacer(Modifier.height(10.dp))
        IgngHairlineDivider()
        Spacer(Modifier.height(6.dp))
        IgngSwitchRow(
            title = "音量键翻页",
            subtitle = "按音量上/下键切换上一页或下一页",
            checked = prefs.volumeKeyTurn,
            onCheckedChange = { v -> onUpdate { it.copy(volumeKeyTurn = v) } },
        )
        IgngSwitchRow(
            title = "左手阅读点击区",
            subtitle = "左侧下半区点击也触发下一页，方便单手握持",
            checked = prefs.leftHandTapMode,
            onCheckedChange = { v -> onUpdate { it.copy(leftHandTapMode = v) } },
        )
        IgngSwitchRow(
            title = "全屏沉浸（隐藏状态栏）",
            subtitle = "开启后阅读时隐藏顶部状态栏，正文安全区位置仍保持固定",
            checked = prefs.hideStatusBarInReader,
            onCheckedChange = { v -> onUpdate { it.copy(hideStatusBarInReader = v) } },
        )
        IgngSwitchRow(
            title = "阅读时保持屏幕常亮",
            checked = prefs.keepScreenAwake,
            onCheckedChange = { v -> onUpdate { it.copy(keepScreenAwake = v) } },
        )
    }
}
