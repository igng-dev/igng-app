package net.igng.ink.feature.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngBarMetric
import net.igng.core.designsystem.IgngConfirmDialog
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHorizontalBarList
import net.igng.core.designsystem.IgngLoadingBlock
import net.igng.core.designsystem.IgngSearchField
import net.igng.core.designsystem.IgngStatTile
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.model.SessionAuthStatus
import net.igng.ink.common.InkCoverArt
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLibraryStatsDto

@Composable
fun ReadingHistoryScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onOpenReader: (workId: Int, nodeId: String?) -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val isAuthenticated = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE
    val scopedUserId = if (isAuthenticated) activeAccount?.userId else null
    val localHistory by androidx.compose.runtime.key(scopedUserId) {
        remember(scopedUserId) { container.settingsRepository.localReadHistoryFlow(scopedUserId) }
            .collectAsState(initial = emptyList())
    }
    val localByWorkId = remember(localHistory) { localHistory.associateBy { it.workId } }

    val (libState, libHandle) = rememberConditionalSwrResource<InkLibraryDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.LIBRARY,
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Shelf,
        tags = setOf(InkCacheTags.LIBRARY),
        diskCodec = InkDiskCodecs.LIBRARY,
        enabled = isAuthenticated,
        slotKey = "ink_history_library",
    ) { etag ->
        container.libraryRepository.getLibraryConditional(ifNoneMatch = etag).toConditionalFetchResult()
    }

    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val cloudRows = remember(libState.data?.progress, query) {
        val raw = libState.data?.progress.orEmpty()
        val q = query.trim().lowercase()
        if (q.isEmpty()) raw else raw.filter { it.work.title.lowercase().contains(q) }
    }
    val guestRows = remember(localHistory, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) localHistory else localHistory.filter { it.title.lowercase().contains(q) }
    }
    val hasAny = if (isAuthenticated) cloudRows.isNotEmpty() else guestRows.isNotEmpty()

    IgngAmbientCanvas {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            IgngTopBar(
                title = "阅读历史",
                onBack = onBack,
                actions = {
                    if (hasAny) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "清空历史", tint = colors.textSecondary)
                        }
                    }
                },
            )
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                IgngSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索阅读历史…",
                )
            }

            if (isAuthenticated && libState.isInitialLoading) {
                IgngLoadingBlock()
            } else if (!hasAny) {
                Box(modifier = Modifier.padding(16.dp)) {
                    IgngEmptyTile(title = "暂无阅读历史", subtitle = "读过的作品会按最近阅读时间自动记录在这里。")
                }
            } else if (isAuthenticated) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(cloudRows, key = { it.work.id }) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.tile)
                                .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
                                .clickable {
                                    if (row.work.available) {
                                        val pendingNode = localByWorkId[row.work.id]?.takeIf { it.pendingSync }?.nodeId
                                        onOpenReader(row.work.id, pendingNode ?: row.targetNodeId)
                                    } else {
                                        onOpenWorkDetail(row.work.id)
                                    }
                                }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            InkCoverArt(
                                coverUrl = row.work.coverUrl,
                                workId = row.work.id,
                                coverDelivery = row.work.coverDelivery,
                                limited = row.work.limited,
                                title = row.work.title,
                                isGallery = row.work.isGallery,
                                endpoints = container.endpoints,
                                cornerRadius = 6.dp,
                                lockedBadge = if (!row.work.available) "受限" else null,
                                modifier = Modifier.width(50.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(row.work.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = buildString {
                                        if (row.work.available) {
                                            InkFormatters.visibilityBadge(row.work.visibility)?.let { append("$it · ") }
                                            append(row.nodeTitle ?: "开始阅读")
                                        } else append(row.work.statusReason ?: "作品暂不可访问")
                                        if (row.seconds > 0) append(" · ").append(InkFormatters.formatDuration(row.seconds))
                                    },
                                    style = IgngTheme.type.caption,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                row.progressRatio?.let { ratio ->
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                        color = colors.accent,
                                        trackColor = colors.line,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        container.libraryRepository.removeHistoryItem(row.work.id)
                                        container.settingsRepository.removeLocalReadRecord(row.work.id, userId = scopedUserId)
                                        libHandle.silentRefresh()
                                    }
                                },
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "移出", tint = colors.textMuted)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(guestRows, key = { it.workId }) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.tile)
                                .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
                                .clickable { onOpenReader(row.workId, row.nodeId) }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            InkCoverArt(
                                coverUrl = row.coverUrl,
                                title = row.title,
                                isGallery = row.type == "GALLERY",
                                endpoints = container.endpoints,
                                cornerRadius = 6.dp,
                                modifier = Modifier.width(50.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(row.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = row.nodeTitle ?: "本机阅读记录",
                                    style = IgngTheme.type.caption,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch { container.settingsRepository.removeLocalReadRecord(row.workId, userId = null) }
                                },
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "移出", tint = colors.textMuted)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        IgngConfirmDialog(
            title = "清空全部阅读历史？",
            message = "清空后无法恢复历史列表，但不会移出你在书架中的收藏作品。",
            confirmLabel = "确认清空",
            danger = true,
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                scope.launch {
                    if (isAuthenticated) {
                        container.libraryRepository.clearAllHistory()
                        container.settingsRepository.clearLocalReadHistory(userId = scopedUserId)
                        libHandle.silentRefresh()
                    } else {
                        container.settingsRepository.clearLocalReadHistory(userId = null)
                    }
                }
            },
        )
    }
}

@Composable
fun ReadingStatsScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onLogin: () -> Unit,
) {
    val colors = IgngTheme.colors
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val isAuthenticated = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE

    val (statsState, statsHandle) = rememberConditionalSwrResource<InkLibraryStatsDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.libraryStats(30),
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Stats,
        tags = setOf(InkCacheTags.STATS),
        diskCodec = InkDiskCodecs.LIBRARY_STATS_30,
        enabled = isAuthenticated,
        slotKey = "ink_reading_stats",
    ) { etag ->
        container.libraryRepository.getReadingStatsConditional(days = 30, ifNoneMatch = etag).toConditionalFetchResult()
    }

    IgngAmbientCanvas {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            IgngTopBar(title = "阅读统计", onBack = onBack)

            when {
                !isAuthenticated -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        IgngEmptyTile(
                            title = "登录后查看个人阅读统计",
                            subtitle = "统计你近 30 天在小说、漫画与社区文章上的每日阅读投入与连续阅读天数。",
                        )
                    }
                }
                statsState.isInitialLoading -> IgngLoadingBlock()
                statsState.error != null && statsState.data == null -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        IgngErrorTile(
                            title = "读取统计失败",
                            message = statsState.error ?: "请稍后重试",
                            onRetry = { statsHandle.refresh() },
                        )
                    }
                }
                else -> {
                    val stats = statsState.data ?: InkLibraryStatsDto()
                    val maxDaily = (stats.daily.maxOfOrNull { it.totalSeconds } ?: 60).coerceAtLeast(60)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "kpi_row_1") {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                IgngStatTile(
                                    label = "今日阅读",
                                    value = InkFormatters.formatDuration(stats.summary.todaySeconds),
                                    modifier = Modifier.weight(1f),
                                )
                                IgngStatTile(
                                    label = "近 7 天",
                                    value = InkFormatters.formatDuration(stats.summary.weekSeconds),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        item(key = "kpi_row_2") {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                IgngStatTile(
                                    label = "连续阅读",
                                    value = "${stats.summary.streakDays} 天",
                                    modifier = Modifier.weight(1f),
                                )
                                IgngStatTile(
                                    label = "累计 Ink 时长",
                                    value = InkFormatters.formatDuration(stats.summary.lifetimeInkSeconds),
                                    hint = "读过 ${stats.summary.worksReadCount} 部 · 完读 ${stats.summary.completedChapters} 节",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        item(key = "daily_chart") {
                            IgngTile(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("近 30 天每日阅读趋势", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp),
                                        verticalAlignment = Alignment.Bottom,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        stats.daily.takeLast(30).forEach { bar ->
                                            val frac = if (bar.totalSeconds > 0) {
                                                (bar.totalSeconds.toFloat() / maxDaily.toFloat()).coerceIn(0.08f, 1f)
                                            } else 0.04f
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(frac)
                                                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                                    .background(if (bar.totalSeconds > 0) colors.accent else colors.line),
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(stats.daily.firstOrNull()?.date.orEmpty(), style = IgngTheme.type.meta, color = colors.textMuted)
                                        Text(stats.daily.lastOrNull()?.date.orEmpty(), style = IgngTheme.type.meta, color = colors.textMuted)
                                    }
                                }
                            }
                        }
                        item(key = "breakdown") {
                            IgngTile(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("内容分类分布", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    val totalSec = (stats.breakdown.inkNovel + stats.breakdown.inkGallery + stats.breakdown.bbs).coerceAtLeast(1).toFloat()
                                    IgngHorizontalBarList(
                                        items = listOf(
                                            IgngBarMetric("小说", InkFormatters.formatDuration(stats.breakdown.inkNovel), stats.breakdown.inkNovel / totalSec),
                                            IgngBarMetric("漫画", InkFormatters.formatDuration(stats.breakdown.inkGallery), stats.breakdown.inkGallery / totalSec),
                                            IgngBarMetric("社区文章", InkFormatters.formatDuration(stats.breakdown.bbs), stats.breakdown.bbs / totalSec),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
