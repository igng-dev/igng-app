package net.igng.ink.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkOfflineWorkSummary
import net.igng.ink.core.model.InkMediaDeliveryDto
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTextField
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngThumbnailImage
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkReportReasonDto
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkWorkSummaryDto

val LocalInkCoverContainer = staticCompositionLocalOf<InkAppContainer?> { null }

/** No challenge or confirmed URL is saved, shared with another account, or copied into list DTOs. */
@Composable
private fun InkCoverWarning(container: InkAppContainer, workId: Int, recheck: Boolean, onReveal: (InkMediaDeliveryDto) -> Unit) {
    val stamp by container.swrCache.sessionStamp.collectAsState()
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<InkMediaDeliveryDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load(silent: Boolean = false) {
        if (loading || stamp != container.swrCache.sessionStamp.value) return
        loading = true
        error = null
        scope.launch {
            val result = container.workRepository.getCover(workId)
            if (stamp != container.swrCache.sessionStamp.value) return@launch
            loading = false
            if (silent && (result !is ApiResult.Success || result.data.coverDelivery?.display != "IMAGE")) return@launch
            when (result) {
                is ApiResult.Failure -> error = result.error.message
                is ApiResult.Success -> {
                    val delivery = result.data.coverDelivery
                    val url = delivery?.url ?: result.data.coverUrl
                    when {
                        delivery?.display == "IMAGE" && !url.isNullOrBlank() -> onReveal(delivery.copy(url = url))
                        delivery?.display == "WARN_IMAGE" && !delivery.warningChallenge.isNullOrBlank() -> prompt = delivery
                        else -> error = "封面暂不可查看，请稍后重试"
                    }
                }
            }
        }
    }

    LaunchedEffect(stamp, workId) {
        if (recheck || container.workRepository.shouldRecheckCover(workId)) load(silent = true)
    }

    Text(
        text = if (loading) "加载中…" else "查看受限封面",
        color = Color.White,
        style = IgngTheme.type.meta,
        textAlign = TextAlign.Center,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xD011161E))
            .clickable(enabled = !loading) { load() }.padding(6.dp),
    )
    val current = prompt
    if (current != null || error != null) {
        AlertDialog(
            onDismissRequest = { prompt = null; error = null },
            title = { Text("封面限制查看") },
            text = { Text(error ?: current?.warningMessage ?: "封面可能包含敏感内容。确认后仅查看这张封面。") },
            confirmButton = {
                TextButton(onClick = {
                    prompt = null
                    if (stamp != container.swrCache.sessionStamp.value) return@TextButton
                    if (current == null || container.workRepository.confirmReading(workId, current.warningChallenge, "cover")) {
                        load()
                    } else error = "确认已失效，请重试"
                }) { Text(if (current == null) "重试" else "继续查看") }
            },
            dismissButton = {
                TextButton(onClick = { prompt = null; error = null }) { Text("取消") }
            },
        )
    }
}

/**
 * Strict Ink cover frame enforcing 2:3 ratio for novels (MANUSCRIPT) and 3:4 for comics (GALLERY).
 */
@Composable
fun InkCoverArt(
    coverUrl: String?,
    title: String,
    isGallery: Boolean,
    endpoints: InkSiteEndpoints,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    topStartBadge: String? = null,
    showUpdateDot: Boolean = false,
    lockedBadge: String? = null,
    workId: Int = 0,
    coverDelivery: InkMediaDeliveryDto? = null,
    limited: Boolean = false,
    downloaded: InkOfflineWorkSummary? = null,
    onViewCover: ((String) -> Unit)? = null,
) {
    val container = LocalInkCoverContainer.current
    val stamp = container?.swrCache?.sessionStamp?.collectAsState()?.value
    val revoked = container?.coverImages?.revocations?.collectAsState()?.value.orEmpty()
    val revokedHere = downloaded == null && container?.coverImages?.requiresRecheck(workId, revoked) == true
    val recheck = revokedHere && coverDelivery?.display == "IMAGE"
    key(stamp, workId, coverUrl, coverDelivery, lockedBadge, limited, revokedHere) {
        var revealed by remember { mutableStateOf<InkMediaDeliveryDto?>(null) }
        val warning = lockedBadge == null && (coverDelivery?.display == "WARN_IMAGE" || recheck) && revealed == null
        val delivery = revealed ?: coverDelivery
        val resolvedUrl = remember(delivery, warning) {
            when {
                lockedBadge != null || warning -> null
                delivery == null -> endpoints.resolveMediaUrl(coverUrl)
                delivery.display == "IMAGE" && delivery.warningChallenge == null ->
                    container?.coverImages?.model(workId, delivery, rechecked = revealed != null)
                        ?: endpoints.resolveMediaUrl(delivery.url ?: coverUrl)
                else -> null
            }
        }
        val localFile = downloaded?.takeIf { it.downloadedByUserId == container?.activeUserIdOrNull() }
            ?.let { item -> item.coverMediaId?.let { container?.offlineStorage?.mediaFile(item.workId, it) } }
        InkCoverFrame(
            if (downloaded == null) resolvedUrl else null, localFile,
            title, isGallery, modifier, cornerRadius, topStartBadge, showUpdateDot,
            lockedBadge, limited, onViewCover,
        ) {
            if (warning && container != null && workId > 0) {
                InkCoverWarning(container, workId, recheck) { revealed = it }
            } else if (coverDelivery?.display == "PENDING_PLACEHOLDER" && lockedBadge == null) {
                Text("封面审核中", style = IgngTheme.type.meta, color = Color.White,
                    modifier = Modifier.background(Color(0xD011161E)).padding(4.dp))
            }
        }
    }
}

@Composable
private fun InkCoverFrame(
    resolvedUrl: String?,
    localFile: java.io.File?,
    title: String,
    isGallery: Boolean,
    modifier: Modifier,
    cornerRadius: Dp,
    topStartBadge: String?,
    showUpdateDot: Boolean,
    lockedBadge: String?,
    limited: Boolean,
    onViewCover: ((String) -> Unit)?,
    overlay: @Composable () -> Unit,
) {
    val colors = IgngTheme.colors
    val coverLoader = LocalInkCoverContainer.current?.coverImageLoader
    val ratio = if (isGallery) 3f / 4f else 2f / 3f
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .aspectRatio(ratio)
            .clip(shape)
            .background(colors.tileSoft)
            .border(0.75.dp, colors.line, shape),
    ) {
        if ((localFile != null || !resolvedUrl.isNullOrBlank()) && lockedBadge == null) {
            IgngThumbnailImage(
                model = localFile ?: resolvedUrl,
                contentDescription = "${title}封面",
                shape = shape,
                contentScale = ContentScale.Crop,
                imageLoader = coverLoader,
                decodeWidthPx = 360,
                instantOnDiskCache = true,
                delayPlaceholderMs = 150L,
                modifier = if (onViewCover == null || resolvedUrl == null) Modifier.fillMaxSize()
                    else Modifier.fillMaxSize().clickable { onViewCover(resolvedUrl) },
            )
        } else {
            val gradientColors = if (isGallery) {
                listOf(Color(0xFF28374E), Color(0xFF1A2436))
            } else {
                listOf(Color(0xFF332A22), Color(0xFF1E1915))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(gradientColors))
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (lockedBadge != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = lockedBadge,
                            style = IgngTheme.type.meta,
                            color = Color.White.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                } else {
                    Text(
                        text = title.ifBlank { "Ink" }.take(10),
                        style = IgngTheme.type.bodyMedium,
                        color = Color(0xFFF5EFE6),
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(Modifier.align(Alignment.Center)) { overlay() }
        if (limited && lockedBadge == null) {
            Text(
                text = "限制查看",
                style = IgngTheme.type.meta,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).background(Color(0xCF783A11)).padding(3.dp),
            )
        }
        if (!topStartBadge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xB811161E))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = topStartBadge,
                    style = IgngTheme.type.meta,
                    color = Color.White,
                )
            }
        }

        if (showUpdateDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.danger)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "更新",
                    style = IgngTheme.type.meta,
                    color = Color.White,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InkWorkGridCard(
    work: InkWorkSummaryDto,
    endpoints: InkSiteEndpoints,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showTypeBadge: Boolean = false,
) {
    val colors = IgngTheme.colors
    val statusText = InkFormatters.completionLabel(work.metadata.completion, work.type)
    val unit = InkFormatters.episodeUnitLabel(work.type, work.metadata.galleryFormat)
    val ratingText = InkFormatters.formatRating(work.rating)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick)
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        InkCoverArt(
            coverUrl = work.coverUrl,
            workId = work.id,
            coverDelivery = work.coverDelivery,
            limited = work.limited,
            title = work.title,
            isGallery = work.isGallery,
            endpoints = endpoints,
            topStartBadge = when {
                work.visibility != "PUBLIC" -> InkFormatters.visibilityBadge(work.visibility)
                showTypeBadge -> InkFormatters.workTypeLabel(work.type)
                else -> statusText
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = work.title,
            style = IgngTheme.type.bodyMedium,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = work.author.displayName,
                style = IgngTheme.type.caption,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (work.rating.count > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = ratingText,
                        style = IgngTheme.type.caption,
                        color = colors.textSecondary,
                    )
                }
            } else if (work.nodeCount > 0) {
                Text(
                    text = "${work.nodeCount}$unit",
                    style = IgngTheme.type.caption,
                    color = colors.textMuted,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InkWorkRow(
    work: InkWorkSummaryDto,
    endpoints: InkSiteEndpoints,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
) {
    val colors = IgngTheme.colors
    val unit = InkFormatters.episodeUnitLabel(work.type, work.metadata.galleryFormat)
    val coverWidth = if (work.isGallery) 74.dp else 66.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            InkCoverArt(
                coverUrl = work.coverUrl,
                workId = work.id,
                coverDelivery = work.coverDelivery,
                limited = work.limited,
                title = work.title,
                isGallery = work.isGallery,
                endpoints = endpoints,
                cornerRadius = 6.dp,
                modifier = Modifier.width(coverWidth),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = work.title,
                        style = IgngTheme.type.sectionTitle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    InkFormatters.visibilityBadge(work.visibility)?.let { vis ->
                        IgngBadge(vis, tone = IgngBadgeTone.Warning)
                    }
                }
                val byline = buildString {
                    append(work.author.displayName)
                    val rel = InkFormatters.relativeTime(work.updatedAt)
                    if (rel.isNotEmpty()) append(" · ").append(rel)
                }
                Text(
                    text = byline,
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (work.metadata.description.isNotBlank()) {
                    Text(
                        text = work.metadata.description.trim(),
                        style = IgngTheme.type.caption,
                        color = colors.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = InkFormatters.completionLabel(work.metadata.completion, work.type),
                        style = IgngTheme.type.meta,
                        color = colors.accent,
                    )
                    if (work.rating.count > 0) {
                        Text(
                            text = "★ ${InkFormatters.formatRating(work.rating)}",
                            style = IgngTheme.type.meta,
                            color = colors.warning,
                        )
                    }
                    if (work.nodeCount > 0) {
                        Text(
                            text = "共 ${work.nodeCount} $unit",
                            style = IgngTheme.type.meta,
                            color = colors.textMuted,
                        )
                    }
                    if (work.stats.totalReaders > 0) {
                        Text(
                            text = "${InkFormatters.formatCount(work.stats.totalReaders)}人读过",
                            style = IgngTheme.type.meta,
                            color = colors.textMuted,
                        )
                    }
                }
                if (work.metadata.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        work.metadata.tags.take(3).forEach { tag ->
                            Text(
                                text = "#$tag",
                                style = IgngTheme.type.meta,
                                color = colors.textSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(colors.tileSoft)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
        if (showDivider) {
            Spacer(Modifier.height(12.dp))
            IgngHairlineDivider()
        }
    }
}

@Composable
fun InkReportSheet(
    title: String,
    reasons: List<InkReportReasonDto>,
    submitting: Boolean = false,
    errorMessage: String? = null,
    onDismiss: () -> Unit,
    onSubmit: (reasonCode: String?, detail: String) -> Unit,
) {
    val colors = IgngTheme.colors
    val effectiveReasons = remember(reasons) {
        if (reasons.isNotEmpty()) reasons else listOf(
            InkReportReasonDto("SPOILER", "未标注剧透", "未标注的关键情节剧透", 0),
            InkReportReasonDto("COPYRIGHT", "侵权搬运", "未经授权的搬运转载", 1),
            InkReportReasonDto("HARASSMENT", "辱骂攻击", "针对个人的攻击贬损", 1),
            InkReportReasonDto("OTHER", "其他问题", "其他违反社区规则的情形", 0),
        )
    }
    var selectedCode by remember { mutableStateOf(effectiveReasons.firstOrNull()?.code) }
    var detail by remember { mutableStateOf("") }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = title,
        subtitle = "举报记录会提交社区内容管理员核查处理。",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            effectiveReasons.forEach { item ->
                val selected = selectedCode == item.code
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) colors.accentSoft else colors.tileSoft)
                        .border(
                            width = 1.dp,
                            color = if (selected) colors.accent else colors.line,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { selectedCode = item.code }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (selected) colors.accent else Color.Transparent)
                            .border(1.5.dp, if (selected) colors.accent else colors.textMuted, CircleShape),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                        if (item.description.isNotBlank()) {
                            Text(item.description, style = IgngTheme.type.caption, color = colors.textSecondary)
                        }
                    }
                }
            }

            IgngTextField(
                value = detail,
                onValueChange = { detail = it },
                label = "补充说明（必填，便于审核定位）",
                singleLine = false,
                minLines = 3,
            )

            if (!errorMessage.isNullOrBlank()) {
                IgngBadge(errorMessage, tone = IgngBadgeTone.Danger)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IgngButton(
                    text = "取消",
                    style = IgngButtonStyle.Secondary,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                IgngButton(
                    text = if (submitting) "提交中…" else "提交举报",
                    enabled = !submitting && detail.trim().isNotEmpty(),
                    onClick = { onSubmit(selectedCode, detail.trim()) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
