package net.igng.ink.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkDownloadStatus
import net.igng.ink.core.model.InkDownloadTaskState
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkOfflineDownloadEstimate
import net.igng.ink.core.model.InkOfflineWorkManifest
import net.igng.ink.core.model.InkWorkDetailDto

private enum class DownloadPreset(val label: String) {
    ALL("全选"),
    UNREAD_REMAINING("从当前往后"),
    NEXT_50("后续 50"),
    UNDOWNLOADED("仅未下载"),
    CUSTOM("自定义"),
}

private sealed interface DownloadPickerRow {
    data class Volume(
        val volume: InkDirectoryNodeDto,
        val selectableChildIds: List<String>,
        val collapsed: Boolean,
    ) : DownloadPickerRow

    data class Chapter(
        val node: InkDirectoryNodeDto,
        val indented: Boolean,
    ) : DownloadPickerRow
}

/**
 * Reusable confirmation dialog shown when `downloadWifiOnly` is enabled and the user triggers a
 * download while on a metered mobile network.
 */
@Composable
fun InkMeteredDownloadConfirmDialog(
    estimatedBytes: Long,
    onAllowMeteredOnce: () -> Unit,
    onWaitForWifi: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val sizeHint = if (estimatedBytes > 0L) {
        "预计消耗约 ${InkFormatters.formatStorageSize(estimatedBytes)} 流量。"
    } else {
        "当前已开启「仅在 Wi-Fi 下下载」。"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.tile,
        title = {
            Text(
                text = "当前处于移动网络",
                style = IgngTheme.type.cardTitle,
                color = colors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "你已开启「仅在 Wi-Fi 下下载」。$sizeHint",
                    style = IgngTheme.type.body,
                    color = colors.textSecondary,
                )
                Text(
                    text = "可以选择仅本次使用流量下载，或加入队列待连接 Wi-Fi 后自动开始。",
                    style = IgngTheme.type.caption,
                    color = colors.textMuted,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAllowMeteredOnce) {
                Text(
                    text = "仅本次用流量下载",
                    style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) {
                    Text("取消", style = IgngTheme.type.bodyMedium, color = colors.textMuted)
                }
                TextButton(onClick = onWaitForWifi) {
                    Text("等 Wi-Fi 自动下", style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                }
            }
        },
    )
}

/**
 * Reusable chapter/volume/range offline download sheet shared by WorkDetailScreen and InkReaderScreen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InkOfflineDownloadSheet(
    container: InkAppContainer,
    work: InkWorkDetailDto,
    currentNodeId: String? = null,
    preferRemainingPreset: Boolean = false,
    onOpenDownloadsManager: (() -> Unit)? = null,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // A snapshot can outlive the grant that created it. Only renew on an explicit download action.
    val current = if (work.fromDownload) {
        val visit = rememberInkReadingVisit(container, "download:${work.id}") {
            container.workRepository.getWorkDetail(work.id)
        }
        val fresh = visit.data
        if (fresh?.permitsOffline != true) {
            if (visit.isInitialLoading) {
                IgngDetailSheet(onDismiss = onDismiss, title = "正在检查下载权限", subtitle = work.title) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else {
                LaunchedEffect(visit) {
                    onShowMessage(visit.error ?: "当前无法下载新章节，已下载内容仍可查看")
                    onDismiss()
                }
            }
            return
        }
        fresh
    } else work
    DownloadSelection(container, current, currentNodeId, preferRemainingPreset, onOpenDownloadsManager, onShowMessage, onDismiss)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadSelection(
    container: InkAppContainer,
    work: InkWorkDetailDto,
    currentNodeId: String?,
    preferRemainingPreset: Boolean,
    onOpenDownloadsManager: (() -> Unit)?,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val completedByWork by container.offlineStorage.completedNodesByWork.collectAsState()
    val catalog by container.offlineStorage.catalog.collectAsState()
    val tasks by container.offlineDownloadManager.tasks.collectAsState()

    val downloadedIds = completedByWork[work.id].orEmpty()
    val offlineSummary = catalog[work.id]
    val activeTask = tasks[work.id]
    val unitLabel = InkFormatters.episodeUnitLabel(work.type, work.metadata.galleryFormat)

    val readableNodes = remember(work.nodes, work.readingSequence, work.type) {
        work.readableDirectoryNodes()
    }
    val selectableNodes = remember(work, readableNodes) {
        readableNodes.filter { work.canDownloadNode(it.id) }
    }
    val currentReadableIndex = remember(readableNodes, currentNodeId) {
        if (currentNodeId.isNullOrBlank()) 0
        else readableNodes.indexOfFirst { it.id == currentNodeId }.coerceAtLeast(0)
    }

    fun idsForPreset(preset: DownloadPreset): Set<String> = when (preset) {
        DownloadPreset.ALL -> selectableNodes.map { it.id }.toSet()
        DownloadPreset.UNREAD_REMAINING -> readableNodes.drop(currentReadableIndex)
            .filter { work.canDownloadNode(it.id) }
            .map { it.id }
            .toSet()
        DownloadPreset.NEXT_50 -> readableNodes.drop(currentReadableIndex)
            .filter { work.canDownloadNode(it.id) }
            .take(50)
            .map { it.id }
            .toSet()
        DownloadPreset.UNDOWNLOADED -> selectableNodes
            .filter { it.id !in downloadedIds }
            .map { it.id }
            .toSet()
        DownloadPreset.CUSTOM -> emptySet()
    }

    val initialPreset = remember(work.id, preferRemainingPreset, downloadedIds.size) {
        when {
            preferRemainingPreset && !currentNodeId.isNullOrBlank() -> DownloadPreset.UNREAD_REMAINING
            downloadedIds.isNotEmpty() && selectableNodes.any { it.id !in downloadedIds } -> DownloadPreset.UNDOWNLOADED
            else -> DownloadPreset.ALL
        }
    }

    var preset by remember(work.id, selectableNodes) { mutableStateOf(initialPreset) }
    var selectedIds by remember(work.id, selectableNodes) { mutableStateOf(idsForPreset(initialPreset)) }
    var pageCounts by remember(work) { mutableStateOf(work.downloadPageCounts()) }
    LaunchedEffect(work) {
        if (!work.isGallery) return@LaunchedEffect
        val missing = selectableNodes.map { it.id }.filter { pageCounts[it] == 0 }
        for (chunk in missing.chunked(35)) {
            val result = container.workRepository.fetchNodesBatch(work.id, chunk)
            if (result is ApiResult.Success) {
                pageCounts += result.data.nodes.filter { (id, node) ->
                    id in chunk && id == node.node.id && node.editionVersion == work.editionVersion &&
                        node.permitsDownload(work.permitsProtectedOffline)
                }.mapValues { it.value.pages.size }
            }
        }
    }
    var showManageChapters by remember { mutableStateOf(false) }
    var pendingMeteredIds by remember { mutableStateOf<List<String>?>(null) }
    val collapsedVolumes = remember(work.id) { mutableStateMapOf<String, Boolean>() }

    val pickerRows = remember(work, readableNodes, collapsedVolumes.toMap()) {
        val volumes = work.nodes.filter { !work.isGallery && it.space == "BODY" && it.kind in setOf("VOLUME", "FOLDER") }
        val chapters = readableNodes.distinctBy { it.id }
        if (volumes.isEmpty()) {
            chapters.map { DownloadPickerRow.Chapter(it, indented = false) }
        } else {
            val byParent = chapters.groupBy { it.parentId }
            buildList<DownloadPickerRow> {
                val volumeIds = volumes.map { it.id }.toSet()
                chapters.filterNot { it.parentId in volumeIds }.forEach { add(DownloadPickerRow.Chapter(it, indented = false)) }
                volumes.forEach { vol ->
                    val kids = byParent[vol.id].orEmpty()
                    val selectableKids = kids.filter { work.canDownloadNode(it.id) }.map { it.id }
                    val collapsed = collapsedVolumes[vol.id] == true
                    add(DownloadPickerRow.Volume(vol, selectableKids, collapsed))
                    if (!collapsed) {
                        kids.forEach { add(DownloadPickerRow.Chapter(it, indented = true)) }
                    }
                }
            }
        }
    }

    val orderedSelectedIds = remember(readableNodes, selectedIds) {
        readableNodes.map { it.id }.filter { it in selectedIds }
    }
    val estimate = remember(work, orderedSelectedIds, downloadedIds, pageCounts) {
        InkOfflineDownloadEstimate.estimate(
            work = work,
            selectedNodeIds = orderedSelectedIds,
            alreadyDownloadedIds = downloadedIds,
            pageCounts = pageCounts,
        )
    }

    fun startEnqueue(targetIds: List<String>, allowMeteredOnce: Boolean) {
        container.offlineDownloadManager.enqueueDownload(
            workId = work.id,
            workTitle = work.title,
            workType = work.type,
            nodeIds = targetIds,
            allowMeteredOnce = allowMeteredOnce,
        )
        val msg = if (!allowMeteredOnce && prefs.downloadWifiOnly && container.isMeteredNetwork()) {
            "已加入队列，连接 Wi-Fi 后自动下载"
        } else {
            "已开始离线下载（${estimate.toDownloadCount} $unitLabel）"
        }
        onShowMessage(msg)
        onDismiss()
    }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "离线下载到本地",
        subtitle = buildString {
            append(work.title)
            if (downloadedIds.isNotEmpty()) {
                append(" · 已离线 ${downloadedIds.size}/${selectableNodes.size} $unitLabel")
                if (offlineSummary != null && offlineSummary.totalBytes > 0L) {
                    append(" (${InkFormatters.formatStorageSize(offlineSummary.totalBytes)})")
                }
            }
        },
        scrollable = false,
    ) {
        // Active / pending task card if already queued or downloading
        if (activeTask != null && activeTask.status != InkDownloadStatus.COMPLETED) {
            InlineDownloadTaskBanner(
                task = activeTask,
                unitLabel = unitLabel,
                onPause = { container.offlineDownloadManager.pauseDownload(work.id) },
                onResume = {
                    if (!container.isNetworkConnected()) {
                        onShowMessage("当前无网络连接，请联网后继续")
                    } else if (prefs.downloadWifiOnly && container.isMeteredNetwork() && !activeTask.allowMeteredOnce) {
                        pendingMeteredIds = activeTask.targetNodeIds
                    } else {
                        container.offlineDownloadManager.resumeDownload(work.id)
                    }
                },
                onCancel = { container.offlineDownloadManager.cancelDownload(work.id) },
                onOpenManager = onOpenDownloadsManager?.let { cb ->
                    {
                        onDismiss()
                        cb()
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
        }

        // Quick preset chips
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val presets = listOfNotNull(
                DownloadPreset.ALL,
                if (!currentNodeId.isNullOrBlank()) DownloadPreset.UNREAD_REMAINING else null,
                if (selectableNodes.size > 50) DownloadPreset.NEXT_50 else null,
                if (downloadedIds.isNotEmpty()) DownloadPreset.UNDOWNLOADED else null,
                DownloadPreset.CUSTOM,
            )
            presets.forEach { item ->
                val label = when (item) {
                    DownloadPreset.NEXT_50 -> "后续 50 $unitLabel"
                    else -> item.label
                }
                IgngTagChip(
                    text = label,
                    selected = preset == item,
                    tone = if (preset == item) IgngTone.ACCENT else IgngTone.NEUTRAL,
                    onClick = {
                        preset = item
                        if (item != DownloadPreset.CUSTOM) {
                            selectedIds = idsForPreset(item)
                        }
                    },
                )
            }
        }

        if (offlineSummary?.hasUpdate == true || downloadedIds.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "只补下未保存的内容，已有副本不会过期或被覆盖。",
                    modifier = Modifier.weight(1f),
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
                if (downloadedIds.isNotEmpty()) {
                    TextButton(onClick = { showManageChapters = true }) {
                        Text(
                            text = "管理已下载",
                            style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accent,
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "正文、封面与已解锁设定插图将保存在本机私有空间，无网络也能打开。",
                style = IgngTheme.type.meta,
                color = colors.textMuted,
            )
        }

        Spacer(Modifier.height(6.dp))
        IgngHairlineDivider()

        // Volume / chapter picker list
        if (pickerRows.isEmpty()) {
            Box(Modifier.padding(vertical = 20.dp)) {
                IgngEmptyTile(title = "暂无可下载章节", subtitle = "当前没有可离线的章节。")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 330.dp),
            ) {
                items(
                    items = pickerRows,
                    key = { row ->
                        when (row) {
                            is DownloadPickerRow.Volume -> "dl_vol_${row.volume.id}"
                            is DownloadPickerRow.Chapter -> "dl_ch_${row.node.id}"
                        }
                    },
                ) { row ->
                    when (row) {
                        is DownloadPickerRow.Volume -> {
                            val allSelected = row.selectableChildIds.isNotEmpty() &&
                                row.selectableChildIds.all { it in selectedIds }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.tileSoft.copy(alpha = 0.7f))
                                    .clickable {
                                        collapsedVolumes[row.volume.id] = !row.collapsed
                                    }
                                    .padding(horizontal = 8.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (row.collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = InkFormatters.displayNodeTitle(row.volume),
                                    style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            preset = DownloadPreset.CUSTOM
                                            selectedIds = if (allSelected) {
                                                selectedIds - row.selectableChildIds.toSet()
                                            } else {
                                                selectedIds + row.selectableChildIds.toSet()
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (allSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                        contentDescription = "全选分卷",
                                        tint = if (allSelected) colors.accent else colors.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = if (allSelected) "已全选" else "全选",
                                        style = IgngTheme.type.meta,
                                        color = if (allSelected) colors.accent else colors.textSecondary,
                                    )
                                }
                            }
                            IgngHairlineDivider()
                        }

                        is DownloadPickerRow.Chapter -> {
                            val nid = row.node.id
                            val isBanned = !work.canDownloadNode(nid)
                            val isDownloaded = nid in downloadedIds
                            val isChecked = nid in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isBanned) {
                                        preset = DownloadPreset.CUSTOM
                                        selectedIds = if (isChecked) selectedIds - nid else selectedIds + nid
                                    }
                                    .padding(
                                        start = if (row.indented) 22.dp else 8.dp,
                                        end = 8.dp,
                                        top = 10.dp,
                                        bottom = 10.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isBanned) {
                                    Icon(
                                        imageVector = Icons.Rounded.Block,
                                        contentDescription = null,
                                        tint = colors.danger,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isChecked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                        contentDescription = null,
                                        tint = if (isChecked) colors.accent else colors.textMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = InkFormatters.displayNodeTitle(row.node),
                                        style = IgngTheme.type.bodyMedium,
                                        color = if (isBanned) colors.textMuted else colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = when {
                                        isBanned -> "当前章节不支持离线保存"
                                        work.isGallery && (pageCounts[nid] ?: 0) > 0 -> "${pageCounts[nid]} 页"
                                        !work.isGallery && (row.node.chars ?: 0) > 0 -> "${InkFormatters.formatCount(row.node.chars ?: 0)} 字"
                                        else -> null
                                    }
                                    if (!meta.isNullOrBlank()) {
                                        Text(meta, style = IgngTheme.type.meta, color = colors.textMuted)
                                    }
                                }
                                if (isDownloaded) {
                                    Icon(
                                        imageVector = Icons.Rounded.DownloadDone,
                                        contentDescription = "已下载",
                                        tint = colors.success,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            IgngHairlineDivider()
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Estimate & Primary Download CTA
        val summaryLine = buildString {
            if (work.isGallery) {
                append("已选 ${orderedSelectedIds.size} $unitLabel")
                if (orderedSelectedIds.all { (pageCounts[it] ?: 0) > 0 }) {
                    append("（${orderedSelectedIds.sumOf { pageCounts[it] ?: 0 }} 页）")
                }
                append(" · ")
            }
            append("将下载 ${estimate.toDownloadCount} $unitLabel")
            if (work.isGallery && orderedSelectedIds.any { it !in downloadedIds && (pageCounts[it] ?: 0) == 0 }) {
                append(" · 页数待核实")
            } else if (estimate.estimatedImageCount > 0) {
                append(" · ${estimate.estimatedImageCount} 张图")
            }
            if (estimate.estimatedBytes > 0L) {
                append(" · 约 ${InkFormatters.formatStorageSize(estimate.estimatedBytes)}")
            }
            if (estimate.alreadyDownloadedCount > 0) {
                append("（跳过 ${estimate.alreadyDownloadedCount} 已离线）")
            }
        }
        Text(
            text = summaryLine,
            style = IgngTheme.type.caption,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onOpenDownloadsManager != null) {
                IgngButton(
                    text = "离线管理",
                    style = IgngButtonStyle.Secondary,
                    onClick = {
                        onDismiss()
                        onOpenDownloadsManager()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            IgngButton(
                text = if (estimate.toDownloadCount > 0) {
                    "开始下载 (${estimate.toDownloadCount})"
                } else {
                    "所选均已离线"
                },
                enabled = estimate.toDownloadCount > 0,
                onClick = {
                    if (!container.isNetworkConnected()) {
                        onShowMessage("当前无网络连接，请联网后下载")
                        return@IgngButton
                    }
                    haptic(IgngHapticKind.Confirm)
                    if (prefs.downloadWifiOnly && container.isMeteredNetwork()) {
                        pendingMeteredIds = orderedSelectedIds
                    } else {
                        startEnqueue(orderedSelectedIds, allowMeteredOnce = false)
                    }
                },
                modifier = Modifier.weight(1.4f),
            )
        }
    }

    pendingMeteredIds?.let { ids ->
        InkMeteredDownloadConfirmDialog(
            estimatedBytes = estimate.estimatedBytes,
            onAllowMeteredOnce = {
                pendingMeteredIds = null
                startEnqueue(ids, allowMeteredOnce = true)
            },
            onWaitForWifi = {
                pendingMeteredIds = null
                startEnqueue(ids, allowMeteredOnce = false)
            },
            onDismiss = { pendingMeteredIds = null },
        )
    }

    if (showManageChapters) {
        InkOfflineManageChaptersSheet(
            container = container,
            workId = work.id,
            workTitle = work.title,
            onShowMessage = onShowMessage,
            onDismiss = { showManageChapters = false },
        )
    }
}

@Composable
private fun InlineDownloadTaskBanner(
    task: InkDownloadTaskState,
    unitLabel: String,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onOpenManager: (() -> Unit)?,
) {
    val colors = IgngTheme.colors
    val statusLabel = when (task.status) {
        InkDownloadStatus.QUEUED -> "排队中"
        InkDownloadStatus.PREPARING -> "准备目录与封面…"
        InkDownloadStatus.DOWNLOADING -> "下载中 · ${(task.progressFraction * 100f).roundToInt()}%"
        InkDownloadStatus.PAUSED -> "已暂停"
        InkDownloadStatus.WAITING_WIFI -> "等待 Wi-Fi"
        InkDownloadStatus.PARTIAL_FAILED -> "部分章节失败"
        InkDownloadStatus.COMPLETED -> "已完成"
        InkDownloadStatus.CANCELED -> "已取消"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.tileSoft)
            .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = statusLabel,
                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                color = if (task.status == InkDownloadStatus.PARTIAL_FAILED) colors.danger else colors.accent,
            )
            Text(
                text = "${task.doneCount}/${task.totalTargetCount} $unitLabel",
                style = IgngTheme.type.mono,
                color = colors.textSecondary,
            )
        }
        LinearProgressIndicator(
            progress = { task.progressFraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = if (task.status == InkDownloadStatus.PARTIAL_FAILED) colors.danger else colors.accent,
            trackColor = colors.line,
        )
        if (!task.errorMessage.isNullOrBlank()) {
            Text(
                text = task.errorMessage!!,
                style = IgngTheme.type.meta,
                color = colors.danger,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (task.status == InkDownloadStatus.DOWNLOADING || task.status == InkDownloadStatus.PREPARING || task.status == InkDownloadStatus.QUEUED) {
                IgngButton(
                    text = "暂停",
                    icon = Icons.Rounded.Pause,
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = onPause,
                )
            } else {
                IgngButton(
                    text = if (task.status == InkDownloadStatus.PARTIAL_FAILED) "重试失败项" else "继续",
                    icon = if (task.status == InkDownloadStatus.PARTIAL_FAILED) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = onResume,
                )
            }
            IgngButton(
                text = "取消任务",
                style = IgngButtonStyle.Secondary,
                compact = true,
                onClick = onCancel,
            )
            if (onOpenManager != null) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenManager) {
                    Text("队列详情", style = IgngTheme.type.caption, color = colors.accent)
                }
            }
        }
    }
}

/**
 * Per-work downloaded chapter manager sheet: inspect storage usage per chapter, delete selected
 * chapters (reclaiming unreferenced images via GC), or delete the entire offline work.
 */
@Composable
fun InkOfflineManageChaptersSheet(
    container: InkAppContainer,
    workId: Int,
    workTitle: String,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    var manifest by remember(workId) { mutableStateOf<InkOfflineWorkManifest?>(null) }
    var selectedIds by remember(workId) { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(workId) {
        manifest = container.offlineStorage.readManifest(workId)
    }

    val completedRecords = remember(manifest) {
        manifest?.nodes?.values
            ?.filter { it.complete }
            ?.sortedBy { it.downloadedAtMs }
            .orEmpty()
    }
    val summary = container.offlineStorage.catalog.collectAsState().value[workId]

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "管理已下载章节",
        subtitle = buildString {
            append(workTitle)
            if (summary != null) {
                append(" · 共占用 ${InkFormatters.formatStorageSize(summary.totalBytes)}")
            }
        },
        scrollable = false,
    ) {
        if (completedRecords.isEmpty()) {
            Box(Modifier.padding(vertical = 20.dp)) {
                IgngEmptyTile(
                    title = "本机暂无已下载章节",
                    subtitle = "离线内容已清空或尚未完成下载。",
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "已选择 ${selectedIds.size}/${completedRecords.size}",
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                )
                Text(
                    text = if (selectedIds.size == completedRecords.size) "取消全选" else "全选",
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            selectedIds = if (selectedIds.size == completedRecords.size) {
                                emptySet()
                            } else {
                                completedRecords.map { it.nodeId }.toSet()
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            IgngHairlineDivider()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 340.dp),
            ) {
                items(completedRecords, key = { it.nodeId }) { rec ->
                    val checked = rec.nodeId in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIds = if (checked) selectedIds - rec.nodeId else selectedIds + rec.nodeId
                            }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = if (checked) colors.accent else colors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = rec.title.ifBlank { rec.nodeId },
                            style = IgngTheme.type.bodyMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = InkFormatters.formatStorageSize(rec.byteSize),
                            style = IgngTheme.type.mono,
                            color = colors.textMuted,
                        )
                    }
                    IgngHairlineDivider()
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IgngButton(
                    text = "删除整本离线",
                    icon = Icons.Outlined.DeleteOutline,
                    style = IgngButtonStyle.Danger,
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            container.offlineDownloadManager.deleteOfflineWork(workId)
                            busy = false
                            onShowMessage("已删除本机离线内容")
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                IgngButton(
                    text = if (busy) "清理中…" else "删除所选 (${selectedIds.size})",
                    style = IgngButtonStyle.Secondary,
                    enabled = selectedIds.isNotEmpty() && !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            val toRemove = selectedIds
                            container.offlineDownloadManager.deleteOfflineNodes(workId, toRemove)
                            selectedIds = emptySet()
                            manifest = container.offlineStorage.readManifest(workId)
                            busy = false
                            onShowMessage("已删除 ${toRemove.size} 个离线章节")
                            if (manifest == null) onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
