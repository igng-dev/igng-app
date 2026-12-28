package net.igng.bbs.feature.creator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.CreatorMediaFileDto
import net.igng.bbs.core.model.SiteEndpoints
import net.igng.bbs.core.model.MediaMetaDto
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngThumbnailImage
import net.igng.core.designsystem.IgngTile
import net.igng.core.network.ApiResult

/**
 * Single source of truth for article visibility labels shared between
 * Article Settings (`ArticleActions`) and the WYSIWYG Editor publish sheet.
 */
internal val BBS_VISIBILITY_OPTIONS: List<Pair<String, String>> = listOf(
    "public" to "公开",
    "followers" to "仅粉丝",
    "following" to "仅关注",
    "private" to "仅自己",
)

internal fun CreatorMediaFileDto.previewMeta(): MediaMetaDto = MediaMetaDto(
    display = if (needsWarning) "WARN_IMAGE" else display,
    accessState = accessState,
    warningChallenge = warningChallenge,
    warningMessage = warningMessage,
    restrictedWarning = restrictedWarning,
    width = width,
    height = height,
    mimeType = mimeType ?: contentType,
)

internal fun MediaMetaDto.needsConfirmation(): Boolean = display == "WARN_IMAGE" || accessState == "WARNING"

internal fun SiteEndpoints.resolveMediaIdPreviewUrl(
    mediaId: String?,
    postId: String? = null,
    mediaUrls: Map<String, String> = emptyMap(),
): String? {
    val clean = mediaId?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val id = clean.removePrefix("med_")
    // A creator's personal URL is already scoped. The edited post may not contain this upload yet.
    val supplied = mediaUrls[id] ?: mediaUrls[clean]
    if (supplied != null) return resolveMediaUrl(supplied)
    if (clean.startsWith("http://") || clean.startsWith("https://") || clean.startsWith("/")) {
        return resolveMediaUrl(clean, postId)
    }
    val prefixed = if (clean.startsWith("med_")) clean else "med_$clean"
    val query = if (!postId.isNullOrBlank()) "?post_id=$postId" else ""
    return "$apiV1Base/media/$prefixed/content$query"
}

/**
 * Quiet Craft form group wrapper establishing clear Gestalt proximity:
 * 6dp eyebrow-to-panel gap, 14dp soft tile padding, 12dp intra-group field spacing.
 */
@Composable
internal fun CreatorFormGroupCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IgngTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 2.dp)) {
            Text(
                text = title,
                style = IgngTheme.type.sectionLabel,
                color = colors.textSecondary,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        IgngTile(
            modifier = Modifier.fillMaxWidth(),
            soft = true,
            padding = PaddingValues(14.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

/**
 * Field title + optional helper caption with consistent 6dp label-to-control spacing.
 */
@Composable
internal fun CreatorFieldBlock(
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IgngTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.textSecondary,
            )
            if (!hint.isNullOrBlank()) {
                Text(
                    text = hint,
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/**
 * Compact cover image preview & actions used in both Article Settings and Editor Settings.
 */
@Composable
internal fun CreatorCoverPickerField(
    coverMediaId: String,
    previewUrl: String?,
    onPickFromMediaLibrary: () -> Unit,
    onRemoveCover: () -> Unit,
    onUploadFromGallery: (() -> Unit)? = null,
    uploading: Boolean = false,
    onConfirmCover: (() -> Unit)? = null,
) {
    val colors = IgngTheme.colors
    var lightboxUrl by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onConfirmCover != null) {
            IgngSecondaryButton("封面已限制查看，确认显示", onClick = onConfirmCover)
        } else if (coverMediaId.isNotBlank() && !previewUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(RoundedCornerShape(IgngRadius.control))
                    .clickable { lightboxUrl = previewUrl },
            ) {
                IgngThumbnailImage(
                    model = previewUrl,
                    contentDescription = "文章封面预览",
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(IgngRadius.control),
                    decodeWidthPx = 720,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(IgngTheme.radii.pill)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomIn,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                        Text("点击预览", style = IgngTheme.type.badge, color = Color.White)
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(IgngRadius.control))
                    .background(colors.tile)
                    .border(IgngStroke.hairline, colors.lineStrong, RoundedCornerShape(IgngRadius.control))
                    .clickable(onClick = onPickFromMediaLibrary)
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Image,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("暂未设置封面图", style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                    Text("推荐 16:9 横图，将展示在文章详情顶部", style = IgngTheme.type.meta, color = colors.textMuted)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onUploadFromGallery != null) {
                IgngButton(
                    text = if (uploading) "上传中…" else "相册上传",
                    icon = Icons.Rounded.Upload,
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    enabled = !uploading,
                    loading = uploading,
                    onClick = onUploadFromGallery,
                    modifier = Modifier.weight(1f),
                )
            }
            IgngButton(
                text = if (coverMediaId.isBlank()) "从媒体库选择" else "更换封面",
                icon = Icons.Rounded.PhotoLibrary,
                style = IgngButtonStyle.Secondary,
                compact = true,
                enabled = !uploading,
                onClick = onPickFromMediaLibrary,
                modifier = Modifier.weight(1f),
            )
            if (coverMediaId.isNotBlank()) {
                IgngButton(
                    text = "移除",
                    icon = Icons.Rounded.DeleteOutline,
                    style = IgngButtonStyle.Danger,
                    compact = true,
                    enabled = !uploading,
                    onClick = onRemoveCover,
                )
            }
        }
    }

    lightboxUrl?.let { url ->
        IgngImageLightbox(
            imageUrl = url,
            title = "封面图预览",
            onDismiss = { lightboxUrl = null },
        )
    }
}

/**
 * 3-column gallery sheet for selecting a cover image from cloud media assets.
 */
@Composable
internal fun CreatorMediaPickerSheet(
    container: BbsAppContainer,
    selectedMediaId: String,
    onSelect: (CreatorMediaFileDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<CreatorMediaFileDto>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var totalPages by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picked by remember(selectedMediaId) { mutableStateOf<CreatorMediaFileDto?>(null) }
    var pickedId by remember(selectedMediaId) { mutableStateOf(selectedMediaId) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    var confirmed by remember { mutableStateOf(emptySet<String>()) }

    fun loadPage(targetPage: Int, reset: Boolean) {
        scope.launch {
            if (reset) {
                loading = true
                error = null
            } else {
                loadingMore = true
            }
            when (val r = container.creatorRepository.listMedia(page = targetPage, pageSize = 36)) {
                is ApiResult.Success -> {
                    page = targetPage
                    totalPages = r.data.pagination.totalPages.coerceAtLeast(1)
                    files = if (reset) {
                        r.data.data
                    } else {
                        val existing = files.mapTo(HashSet()) { it.id }
                        files + r.data.data.filter { existing.add(it.id) }
                    }
                    if (picked == null && pickedId.isNotBlank()) {
                        picked = files.firstOrNull { it.id == pickedId || it.rawId == pickedId }
                    }
                }
                is ApiResult.Failure -> error = r.error.message
            }
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(Unit) { loadPage(1, reset = true) }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "从媒体库选择封面",
        subtitle = "点击图片选中，点击右下角放大图标可预览原图",
        scrollable = false,
        sheetGesturesEnabled = false,
        footer = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IgngSecondaryButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                IgngPrimaryButton(
                    text = "使用所选封面",
                    enabled = picked != null,
                    onClick = { picked?.let(onSelect) },
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) {
        when {
            loading -> IgngLoadingCenter(loading = true)
            error != null && files.isEmpty() -> IgngErrorTile(
                message = error!!,
                onRetry = { loadPage(1, reset = true) },
            )
            files.isEmpty() -> IgngEmptyTile(
                title = "媒体库暂无图片",
                subtitle = "请先在「媒体资产」或编辑器中上传图片后再来选择封面。",
            )
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    itemsIndexed(files, key = { _, item -> item.id }) { idx, file ->
                        val isSelected = pickedId == file.id || pickedId == file.rawId
                        val hidden = file.needsWarning && file.url !in confirmed
                        val resolvedUrl = if (hidden) null else container.endpoints.resolveMediaUrl(file.url)
                        val shape = RoundedCornerShape(IgngRadius.control)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(shape)
                                .border(
                                    width = if (isSelected) 2.dp else IgngStroke.hairline,
                                    color = if (isSelected) colors.accent else colors.line,
                                    shape = shape,
                                )
                                .clickable {
                                    picked = file
                                    pickedId = file.id
                                },
                        ) {
                            IgngThumbnailImage(
                                model = resolvedUrl,
                                contentDescription = file.originalName ?: "媒体图片",
                                modifier = Modifier.fillMaxSize(),
                                shape = shape,
                                decodeWidthPx = 320,
                            )
                            if (hidden) {
                                IgngSecondaryButton(
                                    text = "限制查看，确认预览",
                                    modifier = Modifier.align(Alignment.Center),
                                    onClick = {
                                        val url = container.endpoints.resolveMediaUrl(file.url)
                                        if (url != null && container.httpClient.reviewSession.confirm(url, file.warningChallenge)) {
                                            confirmed += file.url
                                            previewIndex = idx
                                        } else loadPage(1, reset = true)
                                    },
                                )
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "已选中",
                                        tint = colors.onAccent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(5.dp)
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable(enabled = !hidden) { previewIndex = idx },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ZoomIn,
                                    contentDescription = "预览大图",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }

                    if (page < totalPages) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "picker_load_more") {
                            Spacer(Modifier.height(4.dp))
                            IgngSecondaryButton(
                                text = if (loadingMore) "加载更多中…" else "加载更多图片",
                                enabled = !loadingMore,
                                loading = loadingMore,
                                onClick = { loadPage(page + 1, reset = false) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    previewIndex?.let { idx ->
        val selected = files.getOrNull(idx) ?: return@let
        val visible = files.filter { !it.needsWarning || it.url in confirmed }
        val start = visible.indexOfFirst { it.id == selected.id }
        if (start < 0) return@let
        val urls = remember(visible) { visible.map { container.endpoints.resolveMediaUrl(it.url) ?: it.url } }
        val titles = remember(visible) {
            visible.map { f ->
                buildString {
                    append(f.originalName?.takeIf { it.isNotBlank() } ?: f.id)
                    if (f.width > 0 && f.height > 0) append(" · ${f.width}×${f.height}")
                    if (f.sizeBytes > 0L) append(" · ${BbsFormatters.formatBytes(f.sizeBytes)}")
                }
            }
        }
        IgngImageLightbox(
            imageUrls = urls,
            initialIndex = start,
            titles = titles,
            onDismiss = { previewIndex = null },
        )
    }
}
