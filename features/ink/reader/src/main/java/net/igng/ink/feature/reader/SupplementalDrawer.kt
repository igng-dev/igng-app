package net.igng.ink.feature.reader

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngThumbnailImage
import net.igng.core.designsystem.IgngTile
import net.igng.ink.common.InkAdditionalWarnings
import net.igng.ink.common.InkReadingWarning
import net.igng.ink.common.rememberInkReadingVisit
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkCharacterDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkLoreEntryDto
import net.igng.ink.core.model.InkWorkDetailDto

private enum class SupplementalTab(val label: String) {
    ALL("全部"),
    CHARACTERS("角色"),
    LORE("设定"),
}

/**
 * Spoiler-projected supplemental drawer for Characters & Worldbuilding Lore.
 * Always queries `GET /api/v1/ink/works/{id}?at_node=<currentNodeId>` so returning
 * to earlier chapters re-masks later story disclosures accurately.
 */
@Composable
internal fun SupplementalDrawerSheet(
    container: InkAppContainer,
    workId: Int,
    currentNodeId: String?,
    currentNodeTitle: String?,
    initialFocus: MatchedSupplementalTarget? = null,
    downloadedWork: InkWorkDetailDto? = null,
    onOpenCharacterDiscussion: (InkCharacterDto) -> Unit,
    onOpenImageLightbox: (urls: List<String>, index: Int, titles: List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialTab = when (initialFocus?.kind) {
        "CHARACTER" -> SupplementalTab.CHARACTERS
        "LORE" -> SupplementalTab.LORE
        else -> SupplementalTab.ALL
    }
    var tab by remember(initialFocus) { mutableStateOf(initialTab) }

    val projectedState = rememberInkReadingVisit(
        container, "supplement:$workId:$currentNodeId", enabled = downloadedWork == null,
    ) {
        container.workRepository.getWorkDetail(workId, atNode = currentNodeId)
    }
    val projectedWork = downloadedWork ?: projectedState.data
    if (projectedWork?.requiresWarning == true) {
        InkReadingWarning(container, workId, projectedWork.warningChallenge, projectedWork.warningMessage,
            onDismiss, projectedState::refresh, subject = "supplement:$currentNodeId")
        return
    }
    val characters = remember(projectedWork, initialFocus) {
        val raw = projectedWork?.metadata?.characters.orEmpty()
        if (initialFocus?.kind == "CHARACTER") {
            val matched = raw.filter { it.id == initialFocus.id }
            val rest = raw.filterNot { it.id == initialFocus.id }
            matched + rest
        } else {
            raw
        }
    }
    val lore = remember(projectedWork, initialFocus) {
        val raw = projectedWork?.metadata?.lore.orEmpty()
        if (initialFocus?.kind == "LORE") {
            val matched = raw.filter { it.id == initialFocus.id }
            val rest = raw.filterNot { it.id == initialFocus.id }
            matched + rest
        } else {
            raw
        }
    }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "角色与世界设定",
        subtitle = buildString {
            append(if (downloadedWork != null) "已下载的资料" else "已按当前阅读进度自动防剧透")
            if (!currentNodeTitle.isNullOrBlank()) append(" · $currentNodeTitle")
        },
        scrollable = false,
    ) {
        if (characters.isNotEmpty() || lore.isNotEmpty()) {
            IgngSegmentedTabs(
                items = SupplementalTab.entries,
                selected = tab,
                labelOf = { t ->
                    when (t) {
                        SupplementalTab.ALL -> "全部 (${characters.size + lore.size})"
                        SupplementalTab.CHARACTERS -> "角色 (${characters.size})"
                        SupplementalTab.LORE -> "设定 (${lore.size})"
                    }
                },
                onSelect = { tab = it },
            )
            Spacer(Modifier.height(10.dp))
        }

        if (projectedWork != null) {
            InkAdditionalWarnings(container, workId, projectedWork.mediaDelivery, projectedWork.supplementalWarnings, projectedState::refresh)
        }
        when {
            projectedState.isInitialLoading && projectedWork == null -> Box(Modifier.fillMaxWidth().height(180.dp)) {
                IgngLoadingCenter(loading = true)
            }
            projectedState.error != null && projectedWork == null -> IgngErrorTile(
                message = projectedState.error!!,
                onRetry = { projectedState.refresh() },
            )
            characters.isEmpty() && lore.isEmpty() -> Box(Modifier.padding(vertical = 16.dp)) {
                IgngEmptyTile(
                    title = "当前进度暂无已解锁角色或设定",
                    subtitle = "随着阅读推进，作者设定的角色档案与世界观词条会自动解锁。",
                )
            }
            else -> {
                val showChars = (tab == SupplementalTab.ALL || tab == SupplementalTab.CHARACTERS) && characters.isNotEmpty()
                val showLore = (tab == SupplementalTab.ALL || tab == SupplementalTab.LORE) && lore.isNotEmpty()

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showChars) {
                        items(characters, key = { "char_${it.id}" }) { character ->
                            CharacterCard(
                                character = character,
                                work = projectedWork,
                                workId = workId,
                                container = container,
                                onOpenDiscussion = { onOpenCharacterDiscussion(character) },
                                onOpenImages = onOpenImageLightbox,
                            )
                        }
                    }

                    if (showLore) {
                        items(lore, key = { "lore_${it.id}" }) { entry ->
                            LoreCard(
                                entry = entry,
                                work = projectedWork,
                                workId = workId,
                                container = container,
                                onOpenImages = onOpenImageLightbox,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CharacterCard(
    character: InkCharacterDto,
    work: InkWorkDetailDto?,
    workId: Int,
    container: InkAppContainer,
    onOpenDiscussion: () -> Unit,
    onOpenImages: (List<String>, Int, List<String>) -> Unit,
) {
    val colors = IgngTheme.colors
    val portraitUrl = remember(character.mediaId, workId, work?.mediaDelivery, work?.mediaUrls) {
        character.mediaId?.takeIf { it.isNotBlank() }?.let { id ->
            work?.resolveMediaUrl(id, container.endpoints)
        }
    }
    val unlockedIllustrations = remember(character.illustrations) {
        character.illustrations.filter { !it.locked && !it.mediaId.isNullOrBlank() }
    }
    val lockedIllustrationsCount = character.illustrations.count { it.locked }
    val unlockedEntries = remember(character.hiddenEntries) {
        character.hiddenEntries.filter { !it.locked && !it.body.isNullOrBlank() }
    }
    val lockedEntriesCount = character.hiddenEntries.count { it.locked }

    IgngTile(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (portraitUrl != null) {
                IgngThumbnailImage(
                    model = LocalReaderImages.current.model(portraitUrl),
                    contentDescription = "${character.name}立绘",
                    shape = RoundedCornerShape(8.dp),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(72.dp)
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onOpenImages(listOf(portraitUrl), 0, listOf(character.name))
                        },
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = character.name.ifBlank { "未命名角色" },
                        style = IgngTheme.type.cardTitle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    IgngBadge(
                        text = InkFormatters.characterRoleLabel(character.role),
                        tone = if (character.role == "PROTAGONIST") IgngBadgeTone.Accent else IgngBadgeTone.Neutral,
                    )
                }
                if (character.aliases.isNotEmpty()) {
                    Text(
                        text = "别称：${character.aliases.joinToString(" / ")}",
                        style = IgngTheme.type.meta,
                        color = colors.textMuted,
                    )
                }
                if (character.summary.isNotBlank()) {
                    Text(
                        text = character.summary.trim(),
                        style = IgngTheme.type.body,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        if (unlockedIllustrations.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val urls = remember(unlockedIllustrations, work?.mediaDelivery, work?.mediaUrls) {
                unlockedIllustrations.mapNotNull {
                    it.mediaId?.let { id ->
                        work?.resolveMediaUrl(id, container.endpoints)
                    }
                }
            }
            val titles = remember(unlockedIllustrations) {
                unlockedIllustrations.map { it.title?.ifBlank { it.caption } ?: character.name }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(unlockedIllustrations.indices.toList()) { idx ->
                    val ill = unlockedIllustrations[idx]
                    val url = urls.getOrNull(idx) ?: return@items
                    IgngThumbnailImage(
                        model = LocalReaderImages.current.model(url),
                        contentDescription = ill.title ?: character.name,
                        shape = RoundedCornerShape(8.dp),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(74.dp)
                            .aspectRatio(3f / 4f)
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.75.dp, colors.line, RoundedCornerShape(8.dp))
                            .clickable { onOpenImages(urls, idx, titles) },
                    )
                }
            }
        }

        if (unlockedEntries.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                unlockedEntries.forEach { hidden ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.tileSoft)
                            .padding(10.dp),
                    ) {
                        Text(
                            text = hidden.body.orEmpty().trim(),
                            style = IgngTheme.type.caption,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }

        if (lockedEntriesCount > 0 || lockedIllustrationsCount > 0) {
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(14.dp),
                )
                val hints = buildList {
                    if (lockedEntriesCount > 0) add("$lockedEntriesCount 条未解锁档案")
                    if (lockedIllustrationsCount > 0) add("$lockedIllustrationsCount 张未解锁插画")
                }
                Text(
                    text = "还有 ${hints.joinToString(" · ")}，继续阅读解锁",
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        IgngHairlineDivider()
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenDiscussion)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "参与「${character.name}」角色讨论",
                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
            )
        }
    }
}

@Composable
private fun LoreCard(
    entry: InkLoreEntryDto,
    work: InkWorkDetailDto?,
    workId: Int,
    container: InkAppContainer,
    onOpenImages: (List<String>, Int, List<String>) -> Unit,
) {
    val colors = IgngTheme.colors
    var expanded by remember(entry.id) { mutableStateOf(!entry.locked) }

    IgngTile(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !entry.locked) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (entry.locked) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (entry.locked) "？？？" else (entry.name?.ifBlank { "世界设定" } ?: "世界设定"),
                        style = IgngTheme.type.cardTitle,
                        color = if (entry.locked) colors.textMuted else colors.textPrimary,
                    )
                    val entryCategory = entry.category
                    if (!entryCategory.isNullOrBlank()) {
                        IgngBadge(entryCategory, tone = IgngBadgeTone.Neutral)
                    }
                }
                if (entry.locked) {
                    Text(
                        text = "继续阅读以解锁该词条",
                        style = IgngTheme.type.meta,
                        color = colors.textMuted,
                    )
                }
            }
            if (!entry.locked) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (!entry.locked && expanded) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entry.contents.forEach { content ->
                    if (content.locked) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.tileSoft)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "未解锁内容（继续阅读后展示）",
                                style = IgngTheme.type.meta,
                                color = colors.textMuted,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.tileSoft)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val contentTitle = content.title
                            if (!contentTitle.isNullOrBlank()) {
                                Text(
                                    text = contentTitle,
                                    style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary,
                                )
                            }
                            val contentBody = content.body
                            if (!contentBody.isNullOrBlank()) {
                                Text(
                                    text = contentBody.trim(),
                                    style = IgngTheme.type.body,
                                    color = colors.textSecondary,
                                )
                            }
                            val unlockedIlls = content.illustrations.filter { !it.locked && !it.mediaId.isNullOrBlank() }
                            if (unlockedIlls.isNotEmpty()) {
                                val urls = unlockedIlls.mapNotNull {
                                    it.mediaId?.let { id ->
                                        work?.resolveMediaUrl(id, container.endpoints)
                                    }
                                }
                                val titles = unlockedIlls.map { it.title ?: entry.name.orEmpty() }
                                Spacer(Modifier.height(4.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(urls.indices.toList()) { idx ->
                                        IgngThumbnailImage(
                                            model = LocalReaderImages.current.model(urls[idx]),
                                            contentDescription = titles[idx],
                                            shape = RoundedCornerShape(6.dp),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .width(80.dp)
                                                .aspectRatio(4f / 3f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { onOpenImages(urls, idx, titles) },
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
