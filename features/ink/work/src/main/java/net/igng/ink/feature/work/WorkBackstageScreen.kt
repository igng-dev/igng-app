package net.igng.ink.feature.work

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngBrowserLauncher
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.markdown.IgngMarkdownDocumentView
import net.igng.core.markdown.MarkdownParser
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkMaterialRepoEntryDto
import net.igng.ink.core.model.InkMaterialRepoFileDto
import net.igng.ink.core.model.InkMaterialRepoTreeDto
import net.igng.ink.core.model.InkWorkDetailDto

/**
 * Work Colophon & Backstage screen:
 * - Complete factual AI creation disclosure (outline/visual breakdown + author declaration)
 * - License & copyright terms
 * - Interactive read-only viewer for the work's linked GitHub / Gitee material repository
 */
@Composable
fun WorkBackstageScreen(
    container: InkAppContainer,
    workId: Int,
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val (workState, workHandle) = rememberConditionalSwrResource<InkWorkDetailDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.workDetail(workId),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.WorkDetail,
        tags = setOf(InkCacheTags.WORKS, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.workDetail(workId),
        slotKey = "ink_backstage_work_$workId",
    ) { etag ->
        container.workRepository.getWorkDetailConditional(workId, ifNoneMatch = etag).toConditionalFetchResult()
    }

    val work = workState.data
    val hasMaterialRepo = !work?.metadata?.materialRepo.isNullOrBlank()

    val (repoState, _) = rememberSwrResource<InkMaterialRepoTreeDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.materialRepoTree(workId),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.MaterialTree,
        tags = setOf(InkCacheTags.MATERIAL_REPO, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.materialRepoTree(workId),
        enabled = hasMaterialRepo,
        slotKey = "ink_backstage_repo_$workId",
    ) {
        container.workRepository.getMaterialRepoTree(workId, refresh = false).toKotlinResult()
    }

    var repoRefreshing by remember(workId) { mutableStateOf(false) }
    var repoManualError by remember(workId) { mutableStateOf<String?>(null) }
    var currentDir by remember(workId) { mutableStateOf("") }

    var previewFile by remember { mutableStateOf<InkMaterialRepoFileDto?>(null) }
    var previewLoadingPath by remember { mutableStateOf<String?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var lightboxImage by remember { mutableStateOf<Pair<String, String>?>(null) }

    val repoTree = repoState.data
    val repoLoading = repoState.isInitialLoading || repoRefreshing
    val repoError = repoManualError ?: repoState.error

    fun loadRepoTree(refresh: Boolean = false) {
        scope.launch {
            repoRefreshing = true
            repoManualError = null
            when (val res = container.workRepository.getMaterialRepoTreeCached(workId, forceRefresh = refresh)) {
                is ApiResult.Success -> Unit
                is ApiResult.Failure -> repoManualError = res.error.message
            }
            repoRefreshing = false
        }
    }

    val visibleEntries = remember(repoTree, currentDir) {
        val all = repoTree?.entries.orEmpty()
        all.filter { entry ->
            val parent = entry.path.substringBeforeLast('/', "")
            parent == currentDir
        }.sortedWith(compareBy<InkMaterialRepoEntryDto> { it.type != "dir" }.thenBy { it.name.lowercase() })
    }

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = "创作声明与幕后资料",
                subtitle = work?.title,
                onBack = onBack,
            )

            when {
                workState.isInitialLoading && work == null -> IgngLoadingCenter(loading = true)
                workState.error != null && work == null -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = workState.error!!, onRetry = { workHandle.refresh() })
                }
                work != null -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = rememberIgngPageContentPadding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 1. Factual AI Disclosure
                    item(key = "ai_disclosure") {
                        IgngTile(modifier = Modifier.fillMaxWidth()) {
                            IgngSectionHeader(
                                title = "AI 参与声明",
                                subtitle = "披露创作事实，便于读者了解成稿方式",
                                prominent = true,
                            )
                            Spacer(Modifier.height(10.dp))
                            val aiBadge = InkFormatters.aiLevelBadge(work.aiLevel ?: work.metadata.aiLevel, work.type) ?: "未声明"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("创作方式", style = IgngTheme.type.caption, color = colors.textSecondary)
                                IgngBadge(aiBadge, tone = IgngBadgeTone.Accent)
                            }
                            if (work.isGallery && (!work.metadata.aiOutlineMode.isNullOrBlank() || !work.metadata.aiVisualMode.isNullOrBlank())) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "脚本/构思：${InkFormatters.aiSourceLabel(work.metadata.aiOutlineMode)} · 画面绘制：${InkFormatters.aiSourceLabel(work.metadata.aiVisualMode)}",
                                    style = IgngTheme.type.caption,
                                    color = colors.textSecondary,
                                )
                            }
                            if (work.metadata.aiDeclaration.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.tileSoft)
                                        .padding(12.dp),
                                ) {
                                    Text(
                                        text = work.metadata.aiDeclaration.trim(),
                                        style = IgngTheme.type.body,
                                        color = colors.textPrimary,
                                    )
                                }
                            }
                        }
                    }

                    // 2. Rights & License
                    item(key = "rights") {
                        IgngTile(modifier = Modifier.fillMaxWidth()) {
                            IgngSectionHeader(
                                title = "版权与许可协议",
                                prominent = true,
                            )
                            Spacer(Modifier.height(8.dp))
                            val license = InkFormatters.licenseLabel(work.rights.license.ifBlank { work.metadata.license })
                            Text(
                                text = license,
                                style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary,
                            )
                            val note = work.rights.note.ifBlank { work.metadata.licenseNote }
                            if (note.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = note.trim(),
                                    style = IgngTheme.type.body,
                                    color = colors.textSecondary,
                                )
                            }
                            if (!work.rights.agreementVersion.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "发布协议版本：${work.rights.agreementVersion}",
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                            }
                        }
                    }

                    // 3. External Material Repository Viewer (GitHub / Gitee)
                    if (hasMaterialRepo) {
                        item(key = "material_repo_header") {
                            IgngTile(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "公开素材仓库",
                                            style = IgngTheme.type.sectionTitle,
                                            color = colors.textPrimary,
                                        )
                                        val label = repoTree?.repo?.let {
                                            "${it.label.ifBlank { it.provider }} · ${it.owner}/${it.name} (${it.branch})"
                                        } ?: work.metadata.materialRepo
                                        Text(
                                            text = label,
                                            style = IgngTheme.type.mono,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { loadRepoTree(refresh = true) },
                                            enabled = !repoLoading,
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = "刷新仓库目录",
                                                tint = colors.textSecondary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        val externalUrl = repoTree?.repo?.url?.takeIf { it.isNotBlank() }
                                            ?: work.metadata.materialRepo.takeIf { it.startsWith("http") }
                                        if (externalUrl != null) {
                                            IconButton(
                                                onClick = { IgngBrowserLauncher.openExternalUrl(context, externalUrl, colors.isDark) },
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                    contentDescription = "浏览器打开仓库",
                                                    tint = colors.accent,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (currentDir.isNotBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.tileSoft)
                                            .clickable {
                                                currentDir = currentDir.substringBeforeLast('/', "")
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = "返回上一级",
                                            tint = colors.accent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "/$currentDir",
                                            style = IgngTheme.type.mono,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                when {
                                    repoLoading && repoTree == null -> IgngLoadingCenter(loading = true)
                                    repoError != null && repoTree == null -> IgngErrorTile(
                                        message = repoError!!,
                                        onRetry = { loadRepoTree(refresh = true) },
                                    )
                                    visibleEntries.isEmpty() -> Text(
                                        text = "当前目录下暂无可浏览文件。",
                                        style = IgngTheme.type.caption,
                                        color = colors.textMuted,
                                    )
                                    else -> Column {
                                        visibleEntries.forEachIndexed { idx, entry ->
                                            if (idx > 0) IgngHairlineDivider()
                                            MaterialRepoEntryRow(
                                                entry = entry,
                                                loading = previewLoadingPath == entry.path,
                                                onClick = {
                                                    when {
                                                        entry.type == "dir" -> currentDir = entry.path
                                                        entry.kind == "image" -> {
                                                            val rawUrl = container.endpoints.materialRepoRawUrl(workId, entry.path)
                                                            lightboxImage = rawUrl to entry.name
                                                        }
                                                        entry.previewable && !entry.tooLarge -> {
                                                            scope.launch {
                                                                previewLoadingPath = entry.path
                                                                previewError = null
                                                                when (val res = container.workRepository.getMaterialRepoFileCached(workId, entry.path)) {
                                                                    is ApiResult.Success -> previewFile = res.data
                                                                    is ApiResult.Failure -> previewError = res.error.message
                                                                }
                                                                previewLoadingPath = null
                                                            }
                                                        }
                                                        else -> {
                                                            val ext = entry.blobUrl ?: entry.rawExternalUrl
                                                            if (!ext.isNullOrBlank()) {
                                                                IgngBrowserLauncher.openExternalUrl(context, ext, colors.isDark)
                                                            }
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                        if (repoTree?.truncated == true) {
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = "仓库文件较多，仅展示前段条目；点击右上角可在原仓库浏览完整目录。",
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
    }

    previewFile?.let { file ->
        IgngDetailSheet(
            onDismiss = { previewFile = null },
            title = file.name.ifBlank { file.path },
            subtitle = "${file.path} · ${InkFormatters.formatFileSize(file.size)}",
            scrollable = true,
        ) {
            if (file.kind == "markdown") {
                val doc = remember(file.content) { MarkdownParser.parse(file.content) }
                IgngMarkdownDocumentView(
                    document = doc,
                    onLinkClick = onOpenLink,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.tileSoft)
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(
                        text = file.content,
                        style = IgngTheme.type.mono,
                        color = colors.textPrimary,
                    )
                }
            }
            val blobUrl = file.blobUrl
            if (!blobUrl.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                IgngButton(
                    text = "在原仓库查看完整文件",
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    style = IgngButtonStyle.Secondary,
                    onClick = { IgngBrowserLauncher.openExternalUrl(context, blobUrl, colors.isDark) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    previewError?.let { err ->
        IgngDetailSheet(
            onDismiss = { previewError = null },
            title = "文件加载失败",
        ) {
            Text(err, style = IgngTheme.type.body, color = colors.textSecondary)
        }
    }

    lightboxImage?.let { (url, name) ->
        IgngImageLightbox(
            imageUrls = listOf(url),
            initialIndex = 0,
            titles = listOf(name),
            onDismiss = { lightboxImage = null },
        )
    }
}

@Composable
private fun MaterialRepoEntryRow(
    entry: InkMaterialRepoEntryDto,
    loading: Boolean,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    val icon = when {
        entry.type == "dir" -> Icons.Outlined.Folder
        entry.kind == "image" -> Icons.Outlined.Image
        entry.kind == "markdown" || entry.kind == "text" -> Icons.Outlined.Description
        else -> Icons.Outlined.InsertDriveFile
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !loading, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (entry.type == "dir") colors.accent else colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.name,
                style = IgngTheme.type.bodyMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                if (entry.type == "dir") {
                    append("目录")
                } else {
                    append(entry.kindLabel ?: entry.kind)
                    val sz = InkFormatters.formatFileSize(entry.size)
                    if (sz.isNotBlank()) append(" · $sz")
                    if (entry.tooLarge) append(" · 过大（跳转原仓库）")
                }
            }
            Text(
                text = if (loading) "正在读取…" else meta,
                style = IgngTheme.type.meta,
                color = colors.textMuted,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}
