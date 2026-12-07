package net.igng.ink.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTone
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkChapterProgressDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkWorkDetailDto
import kotlin.math.roundToInt

private enum class TocDrawerTab {
    TOC,
    BOOKMARKS,
}

private enum class TocCategoryFilter(val label: String) {
    ALL("全部"),
    MAIN("正文"),
    EXTRA("番外"),
}

private sealed interface TocListItem {
    data class VolumeHeader(
        val volume: InkDirectoryNodeDto,
        val childCount: Int,
        val collapsed: Boolean,
    ) : TocListItem

    data class ChapterRow(
        val node: InkDirectoryNodeDto,
        val indented: Boolean,
    ) : TocListItem
}

/**
 * Mainstream web-novel/comic TOC drawer shared by WorkDetailScreen and InkReaderScreen.
 * Supports asc/desc toggle, All/Main/Extra filtering, collapsible volumes, per-volume discussion,
 * current-chapter auto-scroll & highlight, read coverage badges, and LIMITED/BANNED moderation states.
 */
@Composable
fun InkTocSheet(
    work: InkWorkDetailDto,
    currentNodeId: String? = null,
    bookmarks: List<InkBookmarkDto> = emptyList(),
    showBookmarksTab: Boolean = bookmarks.isNotEmpty(),
    downloadedNodeIds: Set<String> = emptySet(),
    isOffline: Boolean = false,
    onSelectChapter: (InkDirectoryNodeDto) -> Unit,
    onSelectBookmark: ((InkBookmarkDto) -> Unit)? = null,
    onDeleteBookmark: ((InkBookmarkDto) -> Unit)? = null,
    onOpenVolumeDiscussion: ((InkDirectoryNodeDto) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val unitLabel = InkFormatters.episodeUnitLabel(work.type, work.metadata.galleryFormat)
    var activeTab by remember { mutableStateOf(TocDrawerTab.TOC) }
    var descending by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(TocCategoryFilter.ALL) }
    val collapsedVolumes = remember { mutableStateMapOf<String, Boolean>() }

    val nodeById = remember(work.nodes) { work.nodes.associateBy { it.id } }

    // Ordered sequence of body nodes respecting server directorySequence when present
    val orderedNodes = remember(work.nodes, work.directorySequence) {
        val body = work.nodes.filter { it.space == "BODY" || it.space.isBlank() }
        if (work.directorySequence.isNotEmpty()) {
            val seq = work.directorySequence.mapNotNull { nodeById[it] }
            val seqIds = seq.map { it.id }.toSet()
            seq + body.filterNot { it.id in seqIds }
        } else {
            body.sortedBy { it.order }
        }
    }

    val totalReadableCount = remember(orderedNodes) {
        orderedNodes.count { it.kind != "VOLUME" }
    }

    val flatItems = remember(orderedNodes, descending, filter, collapsedVolumes.toMap()) {
        val volumes = orderedNodes.filter { it.kind == "VOLUME" }
        val chapters = orderedNodes.filter { it.kind != "VOLUME" }.filter { node ->
            val cat = node.publication?.category ?: "MAIN"
            when (filter) {
                TocCategoryFilter.ALL -> true
                TocCategoryFilter.MAIN -> cat == "MAIN" || cat == "NOTICE"
                TocCategoryFilter.EXTRA -> cat == "EXTRA"
            }
        }

        if (volumes.isEmpty()) {
            val sorted = if (descending) chapters.reversed() else chapters
            sorted.map { TocListItem.ChapterRow(it, indented = false) }
        } else {
            val byParent = chapters.groupBy { it.parentId }
            val result = mutableListOf<TocListItem>()
            val orphanChapters = byParent[null].orEmpty().let { if (descending) it.reversed() else it }
            if (!descending) {
                orphanChapters.forEach { result.add(TocListItem.ChapterRow(it, indented = false)) }
            }
            val orderedVolumes = if (descending) volumes.reversed() else volumes
            orderedVolumes.forEach { vol ->
                val kids = byParent[vol.id].orEmpty().let { if (descending) it.reversed() else it }
                if (kids.isEmpty() && filter != TocCategoryFilter.ALL) return@forEach
                val isCollapsed = collapsedVolumes[vol.id] == true
                result.add(TocListItem.VolumeHeader(vol, kids.size, isCollapsed))
                if (!isCollapsed) {
                    kids.forEach { result.add(TocListItem.ChapterRow(it, indented = true)) }
                }
            }
            if (descending) {
                orphanChapters.forEach { result.add(TocListItem.ChapterRow(it, indented = false)) }
            }
            result
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(currentNodeId, flatItems.size) {
        if (!currentNodeId.isNullOrBlank()) {
            val idx = flatItems.indexOfFirst { it is TocListItem.ChapterRow && it.node.id == currentNodeId }
            if (idx > 2) {
                listState.scrollToItem((idx - 2).coerceAtLeast(0))
            }
        }
    }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = if (activeTab == TocDrawerTab.BOOKMARKS) {
            "书签 · 共 ${bookmarks.size} 条"
        } else {
            "目录 · 共 $totalReadableCount $unitLabel"
        },
        subtitle = "${InkFormatters.completionLabel(work.metadata.completion, work.type)} · ${work.title}",
        scrollable = false,
    ) {
        if (showBookmarksTab) {
            IgngSegmentedTabs(
                items = TocDrawerTab.entries,
                selected = activeTab,
                labelOf = { tab ->
                    when (tab) {
                        TocDrawerTab.TOC -> "目录"
                        TocDrawerTab.BOOKMARKS -> if (bookmarks.isNotEmpty()) "书签 (${bookmarks.size})" else "书签"
                    }
                },
                onSelect = { activeTab = it },
            )
            Spacer(Modifier.height(10.dp))
        }

        if (activeTab == TocDrawerTab.BOOKMARKS) {
            IgngHairlineDivider()
            if (bookmarks.isEmpty()) {
                Box(Modifier.padding(vertical = 20.dp)) {
                    IgngEmptyTile(
                        title = "暂无书签",
                        subtitle = "阅读时点击右上角书签图标即可标记当前阅读位置。",
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 460.dp),
                ) {
                    items(
                        items = bookmarks,
                        key = { bm -> "bm_${bm.id}" },
                    ) { bm ->
                        val node = nodeById[bm.nodeId]
                        val review = work.reviews[bm.nodeId]
                        BookmarkTocRow(
                            bookmark = bm,
                            fallbackTitle = node?.let { InkFormatters.displayNodeTitle(it) } ?: "未知章节",
                            isCurrentChapter = bm.nodeId == currentNodeId,
                            isBanned = review?.level == "BANNED",
                            onClick = { onSelectBookmark?.invoke(bm) },
                            onDelete = onDeleteBookmark?.let { cb -> { cb(bm) } },
                        )
                        IgngHairlineDivider()
                    }
                }
            }
        } else {
        // Filter + Asc/Desc toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TocCategoryFilter.entries.forEach { item ->
                    IgngTagChip(
                        text = item.label,
                        selected = filter == item,
                        tone = if (filter == item) IgngTone.ACCENT else IgngTone.NEUTRAL,
                        onClick = { filter = item },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.tileSoft)
                    .clickable { descending = !descending }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (descending) "倒序" else "正序",
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        IgngHairlineDivider()

        if (flatItems.isEmpty()) {
            Box(Modifier.padding(vertical = 20.dp)) {
                IgngEmptyTile(
                    title = "当前筛选下暂无章节",
                    subtitle = "切换「全部」查看该作品完整目录。",
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 460.dp),
            ) {
                items(
                    items = flatItems,
                    key = { item ->
                        when (item) {
                            is TocListItem.VolumeHeader -> "vol_${item.volume.id}"
                            is TocListItem.ChapterRow -> "ch_${item.node.id}"
                        }
                    },
                ) { item ->
                    when (item) {
                        is TocListItem.VolumeHeader -> {
                            VolumeHeaderRow(
                                volume = item.volume,
                                childCount = item.childCount,
                                unitLabel = unitLabel,
                                collapsed = item.collapsed,
                                onToggleCollapse = {
                                    collapsedVolumes[item.volume.id] = !item.collapsed
                                },
                                onOpenDiscussion = onOpenVolumeDiscussion?.let { cb ->
                                    { cb(item.volume) }
                                },
                            )
                            IgngHairlineDivider()
                        }

                        is TocListItem.ChapterRow -> {
                            val review = work.reviews[item.node.id]
                            val progress = work.chapterProgress[item.node.id]
                            val isCurrent = item.node.id == currentNodeId
                            ChapterTocRow(
                                node = item.node,
                                indented = item.indented,
                                isCurrent = isCurrent,
                                isDownloaded = item.node.id in downloadedNodeIds,
                                isOffline = isOffline,
                                reviewLevel = review?.level,
                                restrictedLabel = InkFormatters.restrictedNodeLabel(review, item.node),
                                progress = progress,
                                onClick = { onSelectChapter(item.node) },
                            )
                            IgngHairlineDivider()
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun BookmarkTocRow(
    bookmark: InkBookmarkDto,
    fallbackTitle: String,
    isCurrentChapter: Boolean,
    isBanned: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = IgngTheme.colors
    val title = bookmark.chapterTitle.ifBlank { fallbackTitle }
    val pageIdx = bookmark.pageIndex
    val progressLabel = if (pageIdx != null) {
        "第 ${pageIdx + 1} 页"
    } else {
        "${(bookmark.progressRatio.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%"
    }
    val timeLabel = InkFormatters.relativeTime(bookmark.createdAt)
    val metaLine = buildList {
        add(progressLabel)
        if (timeLabel.isNotBlank()) add(timeLabel)
        if (bookmark.localOnly) add("本机")
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrentChapter) colors.accentSoft.copy(alpha = 0.55f) else colors.tile.copy(alpha = 0f))
            .clickable(enabled = !isBanned, onClick = onClick)
            .padding(start = 8.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (isBanned) Icons.Rounded.Block else Icons.Outlined.BookmarkBorder,
            contentDescription = null,
            tint = when {
                isBanned -> colors.danger
                isCurrentChapter -> colors.accent
                else -> colors.textMuted
            },
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = IgngTheme.type.bodyMedium.copy(
                    fontWeight = if (isCurrentChapter) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (isBanned) colors.textMuted else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (bookmark.excerpt.isNotBlank()) {
                Text(
                    text = bookmark.excerpt,
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (isBanned) "$metaLine · 该章节当前禁止查看" else metaLine,
                style = IgngTheme.type.meta,
                color = if (isBanned) colors.danger else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onDelete != null) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除书签",
                    tint = colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun VolumeHeaderRow(
    volume: InkDirectoryNodeDto,
    childCount: Int,
    unitLabel: String,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onOpenDiscussion: (() -> Unit)?,
) {
    val colors = IgngTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tileSoft.copy(alpha = 0.65f))
            .clickable(onClick = onToggleCollapse)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
            contentDescription = if (collapsed) "展开分卷" else "折叠分卷",
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = InkFormatters.displayNodeTitle(volume),
                style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "共 $childCount $unitLabel",
                style = IgngTheme.type.meta,
                color = colors.textMuted,
            )
        }
        if (onOpenDiscussion != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.tile)
                    .clickable(onClick = onOpenDiscussion)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = "本卷讨论",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "卷评",
                    style = IgngTheme.type.badge,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun ChapterTocRow(
    node: InkDirectoryNodeDto,
    indented: Boolean,
    isCurrent: Boolean,
    isDownloaded: Boolean = false,
    isOffline: Boolean = false,
    reviewLevel: String?,
    restrictedLabel: String?,
    progress: InkChapterProgressDto?,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    val isBanned = reviewLevel == "BANNED"
    val isLimited = reviewLevel == "LIMITED"
    val unavailableOffline = isOffline && !isDownloaded && !isCurrent
    val displayTitle = restrictedLabel ?: InkFormatters.displayNodeTitle(node)
    val category = node.publication?.category ?: "MAIN"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) colors.accentSoft else colors.tile.copy(alpha = 0f))
            .clickable(enabled = !isBanned, onClick = onClick)
            .padding(
                start = if (indented) 22.dp else 8.dp,
                end = 8.dp,
                top = 12.dp,
                bottom = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isBanned) {
            Icon(
                imageVector = Icons.Rounded.Block,
                contentDescription = null,
                tint = colors.danger,
                modifier = Modifier.size(16.dp),
            )
        } else if (isLimited) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.warning,
                modifier = Modifier.size(16.dp),
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (category == "EXTRA" || category == "NOTICE") {
                    IgngBadge(
                        text = InkFormatters.categoryLabel(category),
                        tone = IgngBadgeTone.Neutral,
                    )
                }
                Text(
                    text = displayTitle,
                    style = IgngTheme.type.bodyMedium.copy(
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = when {
                        isBanned || unavailableOffline -> colors.textMuted
                        isCurrent -> colors.accent
                        progress?.completed == true -> colors.textSecondary
                        else -> colors.textPrimary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isDownloaded && !isBanned) {
            Icon(
                imageVector = Icons.Rounded.DownloadDone,
                contentDescription = "已下载",
                tint = colors.success,
                modifier = Modifier.size(15.dp),
            )
        }

        when {
            isCurrent -> IgngBadge("在读", tone = IgngBadgeTone.Accent)
            isBanned -> IgngBadge("禁止查看", tone = IgngBadgeTone.Danger)
            isLimited -> IgngBadge("未过审", tone = IgngBadgeTone.Warning)
            progress?.completed == true -> Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "已读完",
                tint = colors.success,
                modifier = Modifier.size(16.dp),
            )
            progress != null && progress.maxCoverage > 0 -> Text(
                text = "${progress.maxCoverage.coerceIn(1, 99)}%",
                style = IgngTheme.type.mono,
                color = colors.textMuted,
            )
        }
    }
}
