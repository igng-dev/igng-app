package net.igng.ink.feature.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkCoverArt
import net.igng.ink.common.InkMeteredDownloadConfirmDialog
import net.igng.ink.common.InkOfflineDownloadSheet
import net.igng.ink.common.InkOfflineManageChaptersSheet
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkDownloadStatus
import net.igng.ink.core.model.InkDownloadTaskState
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkOfflineWorkSummary
import net.igng.ink.core.model.InkWorkDetailDto

private enum class DownloadsFilter(val label: String) {
    ALL("全部"),
    NOVEL("小说"),
    COMIC("漫画"),
    UPDATABLE("可更新"),
}

private sealed interface PendingMeteredAction {
    data class ResumeTask(val workId: Int) : PendingMeteredAction
    data class UpdateWork(val workId: Int) : PendingMeteredAction
    data class UpdateAll(val workIds: List<Int>) : PendingMeteredAction
}

/**
 * Dedicated secondary screen for managing local offline books/comics, active download queue,
 * incremental updates, per-chapter storage cleanup, and device storage budget.
 * Works 100% offline with zero network calls required to open downloaded works.
 */
@Composable
fun InkDownloadsScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onOpenReader: (workId: Int, nodeId: String?) -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val isAuthenticated = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE
    val scopedUserId = if (isAuthenticated) activeAccount?.userId else null
    val localHistory by remember(scopedUserId) {
        container.settingsRepository.localReadHistoryFlow(scopedUserId)
    }.collectAsState(initial = emptyList())
    val localByWorkId = remember(localHistory) { localHistory.associateBy { it.workId } }

    val catalog by container.offlineStorage.catalog.collectAsState()
    val completedByWork by container.offlineStorage.completedNodesByWork.collectAsState()
    val tasksMap by container.offlineDownloadManager.tasks.collectAsState()

    val works = remember(catalog) {
        catalog.values.sortedByDescending { it.updatedAtMs }
    }
    val tasks = remember(tasksMap) {
        tasksMap.values.sortedByDescending { it.updatedAtMs }
    }
    val updatableCount = remember(works) { works.count { it.hasUpdate } }
    val totalOfflineBytes = remember(works) { works.sumOf { it.totalBytes } }
    val availableBytes = remember(totalOfflineBytes) { container.offlineStorage.availableDeviceBytes() }

    var filter by remember { mutableStateOf(DownloadsFilter.ALL) }
    var checkingAll by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmDeleteWork by remember { mutableStateOf<InkOfflineWorkSummary?>(null) }
    var manageTarget by remember { mutableStateOf<InkOfflineWorkSummary?>(null) }
    var pickerWorkDetail by remember { mutableStateOf<InkWorkDetailDto?>(null) }
    var pendingMetered by remember { mutableStateOf<PendingMeteredAction?>(null) }

    val filteredWorks = remember(works, filter) {
        when (filter) {
            DownloadsFilter.ALL -> works
            DownloadsFilter.NOVEL -> works.filter { !it.isGallery }
            DownloadsFilter.COMIC -> works.filter { it.isGallery }
            DownloadsFilter.UPDATABLE -> works.filter { it.hasUpdate }
        }
    }

    fun openOfflineWorkToRead(summary: InkOfflineWorkSummary) {
        scope.launch {
            val localNode = localByWorkId[summary.workId]?.nodeId?.takeIf { it.isNotBlank() }
            val completedIds = completedByWork[summary.workId].orEmpty()
            val detail = container.offlineStorage.readWorkDetail(summary.workId)
            val fallbackNode = detail?.readableDirectoryNodes()
                ?.firstOrNull { it.id in completedIds }
                ?.id
                ?: completedIds.firstOrNull()
            val targetNode = when {
                localNode != null && (completedIds.isEmpty() || localNode in completedIds) -> localNode
                else -> fallbackNode ?: localNode
            }
            onOpenReader(summary.workId, targetNode)
        }
    }

    fun runUpdateSingleWork(workId: Int, allowMeteredOnce: Boolean) {
        scope.launch {
            when (val res = container.offlineDownloadManager.enqueueUpdateForWork(workId, allowMeteredOnce = allowMeteredOnce)) {
                is ApiResult.Success -> {
                    val count = res.data
                    onShowMessage(if (count > 0) "已加入下载队列（$count 个新增章节）" else "当前已是最新章节")
                }
                is ApiResult.Failure -> onShowMessage(res.error.message)
            }
        }
    }

    fun runUpdateAllWorks(workIds: List<Int>, allowMeteredOnce: Boolean) {
        scope.launch {
            checkingAll = true
            var queuedTotal = 0
            for (wid in workIds) {
                val res = container.offlineDownloadManager.enqueueUpdateForWork(wid, allowMeteredOnce = allowMeteredOnce)
                if (res is ApiResult.Success) {
                    queuedTotal += res.data
                }
            }
            checkingAll = false
            onShowMessage(
                if (queuedTotal > 0) "已发现并开始更新共 $queuedTotal 个新增章节" else "所有离线作品均为最新",
            )
        }
    }

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = "离线下载",
                subtitle = if (works.isNotEmpty()) "${works.size} 部作品 · ${InkFormatters.formatStorageSize(totalOfflineBytes)}" else "本机持久化离线书库",
                onBack = onBack,
                actions = {
                    if (works.isNotEmpty()) {
                        IconButton(
                            enabled = !checkingAll,
                            onClick = {
                                if (!container.isNetworkConnected()) {
                                    onShowMessage("当前无网络，无法检查更新")
                                    return@IconButton
                                }
                                val ids = works.map { it.workId }
                                if (prefs.downloadWifiOnly && container.isMeteredNetwork()) {
                                    pendingMetered = PendingMeteredAction.UpdateAll(ids)
                                } else {
                                    runUpdateAllWorks(ids, allowMeteredOnce = false)
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "检查全部更新",
                                tint = colors.textPrimary,
                            )
                        }
                        IconButton(onClick = { confirmClearAll = true }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "清空全部离线",
                                tint = colors.textSecondary,
                            )
                        }
                    }
                },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = rememberIgngPageContentPadding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. Storage Summary Tile
                item(key = "storage_summary") {
                    IgngTile(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "离线占用 ${InkFormatters.formatStorageSize(totalOfflineBytes)}",
                                    style = IgngTheme.type.cardTitle,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = buildString {
                                        append("已离线 ${works.size} 部作品")
                                        if (availableBytes > 0L) {
                                            append(" · 本机剩余 ${InkFormatters.formatStorageSize(availableBytes)}")
                                        }
                                    },
                                    style = IgngTheme.type.caption,
                                    color = colors.textSecondary,
                                )
                            }
                            IgngBadge(
                                text = if (prefs.downloadWifiOnly) "仅 Wi-Fi" else "不限网络",
                                tone = IgngBadgeTone.Neutral,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "已下载内容在本机长期保留。作者修改、删除或停止授权不会影响已有副本，更新只补充缺少的章节。",
                            style = IgngTheme.type.meta,
                            color = colors.textMuted,
                        )
                    }
                }

                // 2. Active & Recent Download Queue
                if (tasks.isNotEmpty()) {
                    item(key = "queue_header") {
                        IgngSectionHeader(
                            title = "下载队列 (${tasks.size})",
                            subtitle = "切换应用或锁屏后将在后台继续下载",
                        )
                    }
                    items(tasks, key = { "task_${it.workId}" }) { task ->
                        DownloadQueueTaskCard(
                            task = task,
                            onPause = { container.offlineDownloadManager.pauseDownload(task.workId) },
                            onResume = {
                                if (!container.isNetworkConnected()) {
                                    onShowMessage("当前无网络，联网后可继续下载")
                                } else if (prefs.downloadWifiOnly && container.isMeteredNetwork() && !task.allowMeteredOnce) {
                                    pendingMetered = PendingMeteredAction.ResumeTask(task.workId)
                                } else {
                                    container.offlineDownloadManager.resumeDownload(task.workId)
                                }
                            },
                            onCancel = { container.offlineDownloadManager.cancelDownload(task.workId) },
                            onDismiss = { container.offlineDownloadManager.dismissTask(task.workId) },
                        )
                    }
                }

                // 3. Downloaded Library Header & Filters
                if (works.isNotEmpty()) {
                    item(key = "library_filters") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            IgngSectionHeader(title = "已下载作品 (${works.size})")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DownloadsFilter.entries.forEach { tab ->
                                    if (tab == DownloadsFilter.UPDATABLE && updatableCount == 0) return@forEach
                                    val selected = filter == tab
                                    val label = if (tab == DownloadsFilter.UPDATABLE) "${tab.label} ($updatableCount)" else tab.label
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) colors.accent else colors.tile)
                                            .border(0.75.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(8.dp))
                                            .clickable { filter = tab }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            style = IgngTheme.type.caption,
                                            color = if (selected) colors.onAccent else colors.textSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (filteredWorks.isEmpty()) {
                        item(key = "filtered_empty") {
                            IgngEmptyTile(
                                title = "当前筛选下暂无离线作品",
                                subtitle = "切换「全部」查看本机所有离线小说与漫画。",
                            )
                        }
                    } else {
                        items(filteredWorks, key = { "offline_${it.workId}" }) { summary ->
                            val activeTask = tasksMap[summary.workId]
                            val unit = InkFormatters.episodeUnitLabel(summary.type)
                            OfflineWorkCard(
                                summary = summary,
                                unitLabel = unit,
                                activeTask = activeTask,
                                container = container,
                                onOpenRead = { openOfflineWorkToRead(summary) },
                                onOpenDetail = { onOpenWorkDetail(summary.workId) },
                                onManageChapters = { manageTarget = summary },
                                onAddMoreOrUpdate = {
                                    if (!container.isNetworkConnected()) {
                                        onShowMessage("当前无网络，联网后可补下或更新章节")
                                        return@OfflineWorkCard
                                    }
                                    if (summary.hasUpdate) {
                                        if (prefs.downloadWifiOnly && container.isMeteredNetwork()) {
                                            pendingMetered = PendingMeteredAction.UpdateWork(summary.workId)
                                        } else {
                                            runUpdateSingleWork(summary.workId, allowMeteredOnce = false)
                                        }
                                    } else {
                                        scope.launch {
                                            when (val res = container.workRepository.getWorkDetailCached(summary.workId)) {
                                                is ApiResult.Success -> pickerWorkDetail = res.data
                                                is ApiResult.Failure -> onShowMessage(res.error.message)
                                            }
                                        }
                                    }
                                },
                                onDelete = { confirmDeleteWork = summary },
                            )
                        }
                    }
                } else if (tasks.isEmpty()) {
                    item(key = "downloads_empty") {
                        IgngEmptyTile(
                            title = "还没有离线下载的作品",
                            subtitle = "在作品详情页、书架长按菜单或阅读器右上角菜单中点击「离线下载」，即可无网阅读小说与漫画。",
                        )
                    }
                }
            }
        }
    }

    manageTarget?.let { target ->
        InkOfflineManageChaptersSheet(
            container = container,
            workId = target.workId,
            workTitle = target.title,
            onShowMessage = onShowMessage,
            onDismiss = { manageTarget = null },
        )
    }

    pickerWorkDetail?.let { detail ->
        InkOfflineDownloadSheet(
            container = container,
            work = detail,
            onShowMessage = onShowMessage,
            onDismiss = { pickerWorkDetail = null },
        )
    }

    pendingMetered?.let { action ->
        InkMeteredDownloadConfirmDialog(
            estimatedBytes = 0L,
            onAllowMeteredOnce = {
                pendingMetered = null
                when (action) {
                    is PendingMeteredAction.ResumeTask -> container.offlineDownloadManager.resumeDownload(action.workId, allowMeteredOnce = true)
                    is PendingMeteredAction.UpdateWork -> runUpdateSingleWork(action.workId, allowMeteredOnce = true)
                    is PendingMeteredAction.UpdateAll -> runUpdateAllWorks(action.workIds, allowMeteredOnce = true)
                }
            },
            onWaitForWifi = {
                pendingMetered = null
                when (action) {
                    is PendingMeteredAction.ResumeTask -> container.offlineDownloadManager.resumeDownload(action.workId, allowMeteredOnce = false)
                    is PendingMeteredAction.UpdateWork -> runUpdateSingleWork(action.workId, allowMeteredOnce = false)
                    is PendingMeteredAction.UpdateAll -> runUpdateAllWorks(action.workIds, allowMeteredOnce = false)
                }
            },
            onDismiss = { pendingMetered = null },
        )
    }

    confirmDeleteWork?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteWork = null },
            containerColor = colors.tile,
            title = { Text("删除本机离线数据？", style = IgngTheme.type.cardTitle, color = colors.textPrimary) },
            text = {
                Text(
                    text = "将删除「${target.title}」的本机离线章节与图片（释放 ${InkFormatters.formatStorageSize(target.totalBytes)}），不影响云端书架与阅读进度。",
                    style = IgngTheme.type.body,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val wid = target.workId
                        confirmDeleteWork = null
                        scope.launch {
                            container.offlineDownloadManager.deleteOfflineWork(wid)
                            onShowMessage("已删除离线数据")
                        }
                    },
                ) {
                    Text("确认删除", style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteWork = null }) {
                    Text("取消", style = IgngTheme.type.bodyMedium, color = colors.textMuted)
                }
            },
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            containerColor = colors.tile,
            title = { Text("清空全部离线作品？", style = IgngTheme.type.cardTitle, color = colors.textPrimary) },
            text = {
                Text(
                    text = "将清空本机全部 ${works.size} 部离线小说与漫画（释放 ${InkFormatters.formatStorageSize(totalOfflineBytes)}），不影响云端书架与阅读进度。",
                    style = IgngTheme.type.body,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        scope.launch {
                            tasks.forEach { container.offlineDownloadManager.cancelDownload(it.workId) }
                            container.offlineStorage.deleteAllWorks()
                            onShowMessage("已清空全部离线作品")
                        }
                    },
                ) {
                    Text("全部清空", style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text("取消", style = IgngTheme.type.bodyMedium, color = colors.textMuted)
                }
            },
        )
    }
}

@Composable
private fun DownloadQueueTaskCard(
    task: InkDownloadTaskState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val unit = InkFormatters.episodeUnitLabel(task.workType)
    val tone = when (task.status) {
        InkDownloadStatus.COMPLETED -> IgngBadgeTone.Success
        InkDownloadStatus.PARTIAL_FAILED -> IgngBadgeTone.Danger
        InkDownloadStatus.WAITING_WIFI, InkDownloadStatus.PAUSED -> IgngBadgeTone.Warning
        else -> IgngBadgeTone.Accent
    }
    val statusText = when (task.status) {
        InkDownloadStatus.QUEUED -> "排队中"
        InkDownloadStatus.PREPARING -> "准备目录中"
        InkDownloadStatus.DOWNLOADING -> "下载中 ${(task.progressFraction * 100f).roundToInt()}%"
        InkDownloadStatus.PAUSED -> "已暂停"
        InkDownloadStatus.WAITING_WIFI -> "等待 Wi-Fi"
        InkDownloadStatus.COMPLETED -> "下载完成"
        InkDownloadStatus.PARTIAL_FAILED -> "部分失败"
        InkDownloadStatus.CANCELED -> "已取消"
    }

    IgngTile(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = task.workTitle.ifBlank { "作品 #${task.workId}" },
                    style = IgngTheme.type.cardTitle,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val progressDetail = buildString {
                    append("${task.doneCount}/${task.totalTargetCount} $unit")
                    if (task.totalMediaCount > 0) {
                        append(" · 图片 ${task.completedMediaCount}/${task.totalMediaCount}")
                    }
                    if (task.downloadedBytes > 0L) {
                        append(" · ${InkFormatters.formatStorageSize(task.downloadedBytes)}")
                    }
                }
                Text(progressDetail, style = IgngTheme.type.caption, color = colors.textSecondary)
            }
            IgngBadge(text = statusText, tone = tone)
        }

        if (!task.isTerminal) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { task.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (task.status == InkDownloadStatus.PARTIAL_FAILED) colors.danger else colors.accent,
                trackColor = colors.line,
            )
        }

        if (!task.errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = task.errorMessage!!,
                style = IgngTheme.type.meta,
                color = if (task.status == InkDownloadStatus.PARTIAL_FAILED) colors.danger else colors.warning,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (task.status) {
                InkDownloadStatus.DOWNLOADING, InkDownloadStatus.PREPARING, InkDownloadStatus.QUEUED -> {
                    IgngButton(
                        text = "暂停",
                        icon = Icons.Rounded.Pause,
                        style = IgngButtonStyle.Secondary,
                        compact = true,
                        onClick = onPause,
                    )
                    IgngButton(
                        text = "取消",
                        icon = Icons.Rounded.Close,
                        style = IgngButtonStyle.Secondary,
                        compact = true,
                        onClick = onCancel,
                    )
                }
                InkDownloadStatus.PAUSED, InkDownloadStatus.WAITING_WIFI -> {
                    IgngButton(
                        text = if (task.status == InkDownloadStatus.WAITING_WIFI) "立即继续" else "继续",
                        icon = Icons.Rounded.PlayArrow,
                        style = IgngButtonStyle.Primary,
                        compact = true,
                        onClick = onResume,
                    )
                    IgngButton(
                        text = "取消",
                        icon = Icons.Rounded.Close,
                        style = IgngButtonStyle.Secondary,
                        compact = true,
                        onClick = onCancel,
                    )
                }
                InkDownloadStatus.PARTIAL_FAILED -> {
                    IgngButton(
                        text = "重试失败项 (${task.failedNodeIds.size})",
                        icon = Icons.Rounded.Refresh,
                        style = IgngButtonStyle.Primary,
                        compact = true,
                        onClick = onResume,
                    )
                    IgngButton(
                        text = "移除记录",
                        style = IgngButtonStyle.Secondary,
                        compact = true,
                        onClick = onCancel,
                    )
                }
                InkDownloadStatus.COMPLETED, InkDownloadStatus.CANCELED -> {
                    IgngButton(
                        text = "清除记录",
                        style = IgngButtonStyle.Secondary,
                        compact = true,
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineWorkCard(
    summary: InkOfflineWorkSummary,
    unitLabel: String,
    activeTask: InkDownloadTaskState?,
    container: InkAppContainer,
    onOpenRead: () -> Unit,
    onOpenDetail: () -> Unit,
    onManageChapters: () -> Unit,
    onAddMoreOrUpdate: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = IgngTheme.colors
    IgngTile(
        contentPadding = PaddingValues(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenRead),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InkCoverArt(
                coverUrl = summary.coverUrl,
                downloaded = summary,
                title = summary.title,
                isGallery = summary.isGallery,
                endpoints = container.endpoints,
                cornerRadius = 6.dp,
                topStartBadge = if (summary.isGallery) "漫" else null,
                modifier = Modifier.width(56.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summary.title.ifBlank { "作品 #${summary.workId}" },
                        style = IgngTheme.type.cardTitle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (summary.hasUpdate) {
                        IgngBadge(text = "有新章", tone = IgngBadgeTone.Accent)
                    }
                }
                if (summary.authorName.isNotBlank()) {
                    Text(
                        text = "${InkFormatters.workTypeLabel(summary.type)} · ${summary.authorName}",
                        style = IgngTheme.type.caption,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(14.dp),
                    )
                    val totalHint = if (summary.totalReadableCount > 0) "/${summary.totalReadableCount}" else ""
                    Text(
                        text = "已离线 ${summary.downloadedNodeCount}$totalHint $unitLabel · ${InkFormatters.formatStorageSize(summary.totalBytes)}",
                        style = IgngTheme.type.meta,
                        color = colors.textMuted,
                    )
                }
            }
            IgngButton(
                text = "阅读",
                style = IgngButtonStyle.Primary,
                compact = true,
                onClick = onOpenRead,
            )
        }

        if (activeTask != null && activeTask.isActive) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { activeTask.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = colors.accent,
                trackColor = colors.line,
            )
        }

        Spacer(Modifier.height(10.dp))
        IgngHairlineDivider()
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactWorkActionPill(
                label = if (summary.hasUpdate) "更新新章" else "补下章节",
                icon = if (summary.hasUpdate) Icons.Rounded.SystemUpdateAlt else Icons.Outlined.DownloadForOffline,
                accent = summary.hasUpdate,
                onClick = onAddMoreOrUpdate,
            )
            CompactWorkActionPill(
                label = "管理章节",
                icon = Icons.Outlined.FolderOpen,
                onClick = onManageChapters,
            )
            CompactWorkActionPill(
                label = "详情",
                icon = Icons.Outlined.Info,
                onClick = onOpenDetail,
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除离线数据",
                    tint = colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun CompactWorkActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (accent) colors.accentSoft else colors.tileSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) colors.accent else colors.textSecondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium),
            color = if (accent) colors.accent else colors.textSecondary,
        )
    }
}
