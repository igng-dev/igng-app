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
import net.igng.ink.common.InkReadingWarning
import net.igng.ink.common.rememberInkReadingVisit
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
    val state = rememberInkReadingVisit(container, "essays:$workId") {
        container.workRepository.listEssays(workId)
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
                onRefresh = { state.refresh() },
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.isInitialLoading && state.data == null -> IgngLoadingCenter(loading = true)
                    state.error != null && state.data == null -> Box(Modifier.padding(16.dp)) {
                        IgngErrorTile(message = state.error!!, onRetry = { state.refresh() })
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
                                val essaySummary = if (essay.limited) "限制查看，打开后确认" else essay.resolvedExcerpt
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
    val state = rememberInkReadingVisit(container, "essay:$workId:$essayId") {
        container.workRepository.getEssay(workId, essayId)
    }

    val essay = state.data
    val document = remember(essay) {
        essay?.takeUnless { it.requiresWarning }?.let {
            MarkdownParser.parse(
                source = it.resolvedBody,
                resolveUrl = { raw -> it.resolveAttachment(raw, container.endpoints) },
            )
        }
    }
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }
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
                onRefresh = { state.refresh() },
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.isInitialLoading && essay == null -> IgngLoadingCenter(loading = true)
                    state.error != null && essay == null -> Box(Modifier.padding(16.dp)) {
                        IgngErrorTile(message = state.error!!, onRetry = { state.refresh() })
                    }
                    essay != null && essay.requiresWarning -> InkReadingWarning(
                        container, workId, essay.warningChallenge, essay.warningMessage,
                        onBack, state::refresh, subject = "essay:$essayId",
                        webURL = container.endpoints.workWebUrl(workId) + "/essays/$essayId",
                    )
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
