package net.igng.ink.feature.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngInteractiveTile
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.markdown.IgngMarkdownDocumentView
import net.igng.core.markdown.MarkdownParser
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkEssayDetailDto
import net.igng.ink.core.model.InkEssaysResponseDto
import net.igng.ink.core.model.InkFormatters

@Composable
fun WorkEssaysListScreen(
    container: InkAppContainer,
    workId: Int,
    onBack: () -> Unit,
    onOpenEssay: (essayId: Int) -> Unit,
) {
    val colors = IgngTheme.colors
    val (state, handle) = rememberConditionalSwrResource<InkEssaysResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.essays(workId),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.Essays,
        tags = setOf(InkCacheTags.ESSAYS, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.essays(workId),
        slotKey = "ink_work_essays_$workId",
    ) { etag ->
        container.workRepository.listEssaysConditional(workId, ifNoneMatch = etag).toConditionalFetchResult()
    }

    val essays = state.data?.essays.orEmpty()

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = "作者随笔",
                subtitle = if (essays.isNotEmpty()) "共 ${essays.size} 篇创作札记" else null,
                onBack = onBack,
            )

            IgngPullToRefreshBox(
                isRefreshing = state.isUserRefreshing,
                isRevalidating = false,
                onRefresh = { handle.refresh() },
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.isInitialLoading && state.data == null -> IgngLoadingCenter(loading = true)
                    state.error != null && state.data == null -> Box(Modifier.padding(16.dp)) {
                        IgngErrorTile(message = state.error!!, onRetry = { handle.refresh() })
                    }
                    essays.isEmpty() -> Box(Modifier.padding(16.dp)) {
                        IgngEmptyTile(
                            title = "暂无作者随笔",
                            subtitle = "作者发布创作谈、番外说明或世界观札记后会显示在这里。",
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = rememberIgngPageContentPadding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(essays, key = { it.id }) { essay ->
                            val scopeCaption = InkFormatters.essayScopeCaption(
                                scope = essay.normalizedScope,
                                workType = state.data?.workType,
                                unitLabel = state.data?.unitLabel,
                                targetName = essay.targetName,
                            )
                            IgngInteractiveTile(
                                onClick = { onOpenEssay(essay.id) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = scopeCaption,
                                    style = IgngTheme.type.meta,
                                    color = colors.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (essay.pinned) {
                                        IgngBadge("置顶", tone = IgngBadgeTone.Accent)
                                    }
                                    Text(
                                        text = essay.title.ifBlank { "未命名随笔" },
                                        style = IgngTheme.type.cardTitle,
                                        color = colors.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                val essaySummary = essay.resolvedExcerpt
                                if (!essaySummary.isNullOrBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = essaySummary,
                                        style = IgngTheme.type.caption,
                                        color = colors.textSecondary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val timeText = InkFormatters.relativeTime(essay.publishedAt ?: essay.updatedAt)
                                if (timeText.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = timeText,
                                        style = IgngTheme.type.meta,
                                        color = colors.textMuted,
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

@Composable
fun WorkEssayDetailScreen(
    container: InkAppContainer,
    workId: Int,
    essayId: Int,
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val (state, handle) = rememberConditionalSwrResource<InkEssayDetailDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.essayDetail(workId, essayId),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.EssayDetail,
        tags = setOf(InkCacheTags.ESSAYS, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.essayDetail(workId, essayId),
        slotKey = "ink_essay_detail_${workId}_$essayId",
    ) { etag ->
        container.workRepository.getEssayConditional(workId, essayId, ifNoneMatch = etag).toConditionalFetchResult()
    }

    val essay = state.data
    val document = remember(essay?.resolvedBody) {
        essay?.let {
            MarkdownParser.parse(
                source = it.resolvedBody,
                resolveUrl = { raw -> container.endpoints.resolveMediaUrl(raw) ?: raw },
            )
        }
    }
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }
    var acknowledgedLimited by remember(workId, essayId) { mutableStateOf(false) }
    val pagePadding = rememberIgngPageContentPadding(top = 12.dp)

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = essay?.title?.ifBlank { "作者随笔" } ?: "作者随笔",
                subtitle = essay?.let { InkFormatters.relativeTime(it.publishedAt ?: it.updatedAt) }?.takeIf { it.isNotBlank() },
                onBack = onBack,
            )

            IgngPullToRefreshBox(
                isRefreshing = state.isUserRefreshing,
                isRevalidating = false,
                onRefresh = { handle.refresh() },
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.isInitialLoading && essay == null -> IgngLoadingCenter(loading = true)
                    state.error != null && essay == null -> Box(Modifier.padding(16.dp)) {
                        IgngErrorTile(message = state.error!!, onRetry = { handle.refresh() })
                    }
                    essay != null && essay.limited && !acknowledgedLimited -> Box(Modifier.padding(16.dp)) {
                        IgngTile(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "这篇随笔未通过公开审核",
                                style = IgngTheme.type.sectionTitle,
                                color = colors.textPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = essay.moderation?.reason?.takeIf { it.isNotBlank() }
                                    ?: "内容可能包含违规或不宜内容，已从列表与搜索中隐藏。",
                                style = IgngTheme.type.body,
                                color = colors.textSecondary,
                            )
                            Spacer(Modifier.height(14.dp))
                            IgngButton(
                                text = "我已知晓，继续阅读",
                                style = IgngButtonStyle.Primary,
                                onClick = { acknowledgedLimited = true },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    essay != null && document != null -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(pagePadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IgngBadge(
                            text = InkFormatters.essayScopeCaption(
                                scope = essay.normalizedScope,
                                workType = essay.workType,
                                unitLabel = essay.unitLabel,
                                targetName = essay.targetName,
                            ),
                            tone = IgngBadgeTone.Accent,
                        )
                        Text(
                            text = essay.title.ifBlank { "作者随笔" },
                            style = IgngTheme.type.pageTitle,
                            color = colors.textPrimary,
                        )
                        IgngMarkdownDocumentView(
                            document = document,
                            onImageClick = { url ->
                                val idx = document.imageUrls.indexOf(url).coerceAtLeast(0)
                                lightboxIndex = idx
                            },
                            onLinkClick = onOpenLink,
                        )
                    }
                }
            }
        }
    }

    if (lightboxIndex != null && document != null && document.imageUrls.isNotEmpty()) {
        IgngImageLightbox(
            imageUrls = document.imageUrls,
            initialIndex = lightboxIndex!!.coerceIn(0, document.imageUrls.lastIndex),
            onDismiss = { lightboxIndex = null },
        )
    }
}
