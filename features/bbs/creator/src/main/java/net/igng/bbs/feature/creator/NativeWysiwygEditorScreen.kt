package net.igng.bbs.feature.creator

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.verticalScroll
import net.igng.bbs.core.data.ArticleAction
import net.igng.bbs.core.model.CreatorPostDetailDto
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.CreateCreatorPostRequest
import net.igng.bbs.core.data.LocalEditorDraft
import net.igng.bbs.core.data.SubmitCreatorPostRequest
import net.igng.bbs.core.data.UpdateCreatorPostRequest
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.ListWrapperDto
import net.igng.bbs.core.model.MediaMetaDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngContentImage
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.markdown.IgngMarkdownDocumentView
import net.igng.core.markdown.MarkdownParser
import net.igng.core.markdown.WysiwygBlock
import net.igng.core.markdown.WysiwygBlockType
import net.igng.core.markdown.WysiwygCodec
import net.igng.core.markdown.WysiwygHistory
import net.igng.core.markdown.WysiwygTaskItem
import net.igng.bbs.core.model.AppPreferences
import net.igng.bbs.core.model.ColumnSummaryDto
import net.igng.core.network.ApiResult

private enum class EditorMode(val label: String) {
    WYSIWYG("块级编辑"),
    SOURCE("源码"),
    PREVIEW("预览"),
}

/**
 * Custom native Jetpack Compose block-based WYSIWYG article editor for IGNG BBS.
 * Supports 14 block types, inline formatting toolbar, Photo Picker cloud media upload,
 * Undo/Redo history, lossless 1-tap toggle to Markdown/HTML source & live reader preview,
 * local auto-draft recovery, and full publish metadata sheet.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NativeWysiwygEditorScreen(
    container: BbsAppContainer,
    postId: String? = null,
    initialColumnId: String? = null,
    onBack: () -> Unit,
    onPublished: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = IgngTheme.colors
    val bootstrap by container.bootstrap.collectAsState()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = AppPreferences())

    val draftKey = postId ?: "new_post_${initialColumnId ?: "root"}"

    var currentPostId by remember(postId) { mutableStateOf(postId) }
    var title by remember { mutableStateOf("") }
    var format by remember { mutableStateOf("markdown") }
    var history by remember { mutableStateOf(WysiwygHistory()) }
    var rawSource by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(EditorMode.WYSIWYG) }
    var activeBlockId by remember { mutableStateOf<String?>(null) }

    // Metadata for publish sheet
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedColumnId by remember { mutableStateOf(initialColumnId) }
    var visibility by remember { mutableStateOf("public") }
    var summary by remember { mutableStateOf("") }
    var tagsInput by remember { mutableStateOf("") }
    var requestSummary by remember { mutableStateOf(false) }
    var suggestedTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var requestTags by remember { mutableStateOf(false) }
    val (myColumnsState, _) = rememberSwrResource<ListWrapperDto<ColumnSummaryDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.CREATOR_COLUMNS,
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR, BbsCacheTags.COLUMNS),
        slotKey = "bbs_editor_columns",
    ) {
        container.creatorRepository.listColumns().toKotlinResult()
    }
    val myColumns = myColumnsState.data?.data.orEmpty()

    var loading by remember { mutableStateOf(postId != null) }
    var busy by remember { mutableStateOf(false) }
    var uploadingImage by remember { mutableStateOf(false) }
    var uploadingImageUri by remember { mutableStateOf<Uri?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var recoverableDraft by remember { mutableStateOf<LocalEditorDraft?>(null) }
    var showAddBlockSheet by remember { mutableStateOf(false) }
    var convertTargetBlockId by remember { mutableStateOf<String?>(null) }
    var settingsOnly by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf<Int?>(null) }
    var owner by remember { mutableStateOf(postId == null) }
    var canPublish by remember { mutableStateOf(postId == null) }
    var planVersion by remember { mutableStateOf<Int?>(null) }
    var schedule by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(defaultTime()) }
    var commentsEnabled by remember { mutableStateOf(true) }
    var copyright by remember { mutableStateOf("") }
    var cover by remember { mutableStateOf("") }
    var selectingCover by remember { mutableStateOf(false) }
    var cloud by remember { mutableStateOf<CreatorPostDetailDto?>(null) }
    var showPublishSheet by remember { mutableStateOf(false) }
    var pendingImageBlockId by remember { mutableStateOf<String?>(null) }
    var mediaUrlsMap by remember(postId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var mediaMetaMap by remember(postId) { mutableStateOf<Map<String, MediaMetaDto>>(emptyMap()) }

    fun updateBlocks(next: List<WysiwygBlock>) {
        val safe = next.ifEmpty { listOf(WysiwygBlock(type = WysiwygBlockType.PARAGRAPH)) }
        history = history.commit(safe)
        rawSource = WysiwygCodec.toMarkdown(safe)
    }

    fun switchMode(target: EditorMode) {
        if (target == mode) return
        if (mode == EditorMode.SOURCE && target != EditorMode.SOURCE) {
            val parsed = WysiwygCodec.fromMarkdown(rawSource, format)
            history = history.commit(parsed)
        } else if (mode == EditorMode.WYSIWYG && target != EditorMode.WYSIWYG) {
            rawSource = WysiwygCodec.toMarkdown(history.present)
        }
        mode = target
    }

    // Native Android Photo Picker for image block insertion/upload
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val forCover = selectingCover
        selectingCover = false
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploadingImage = true
            uploadingImageUri = uri
            statusBanner = null
            val bytesAndMeta = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val ext = when {
                        mime.contains("png") -> "png"
                        mime.contains("webp") -> "webp"
                        mime.contains("gif") -> "gif"
                        else -> "jpg"
                    }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    if (bytes == null) null else Triple(bytes, mime, "bbs_${System.currentTimeMillis()}.$ext")
                }.getOrNull()
            }
            if (bytesAndMeta == null) {
                statusBanner = "无法读取所选图片，请重新选择"
                uploadingImage = false
                uploadingImageUri = null
                return@launch
            }
            val (bytes, mime, fileName) = bytesAndMeta
            when (val res = container.creatorRepository.uploadMedia(fileName, mime, bytes)) {
                is ApiResult.Success -> {
                    if (forCover) {
                        cover = res.data.id
                        uploadingImage = false
                        return@launch
                    }
                    val uploaded = res.data
                    val mdUrl = uploaded.markdownUrl.ifBlank { uploaded.url }
                    val hexId = uploaded.rawId.trim().lowercase().takeIf { it.length == 32 }
                        ?: net.igng.bbs.core.model.SiteEndpoints.extractMediaHexId(mdUrl)
                        ?: net.igng.bbs.core.model.SiteEndpoints.extractMediaHexId(uploaded.url)
                    if (hexId != null) {
                        if (uploaded.url.isNotBlank()) {
                            mediaUrlsMap = mediaUrlsMap + (hexId to (container.endpoints.resolveMediaUrl(uploaded.url, currentPostId) ?: uploaded.url))
                        }
                        if (uploaded.width > 0 && uploaded.height > 0) {
                            mediaMetaMap = mediaMetaMap + (hexId to MediaMetaDto(
                                width = uploaded.width,
                                height = uploaded.height,
                                mimeType = uploaded.mimeType ?: uploaded.contentType,
                            ))
                        }
                    }
                    val targetId = pendingImageBlockId
                    val blocks = history.present.toMutableList()
                    val existingIdx = targetId?.let { id -> blocks.indexOfFirst { it.id == id } } ?: -1
                    if (existingIdx >= 0) {
                        blocks[existingIdx] = blocks[existingIdx].copy(imageUrl = mdUrl)
                    } else {
                        val newImg = WysiwygBlock(type = WysiwygBlockType.IMAGE, imageUrl = mdUrl, caption = "")
                        val activeIdx = activeBlockId?.let { id -> blocks.indexOfFirst { it.id == id } } ?: blocks.lastIndex
                        blocks.add((activeIdx + 1).coerceIn(0, blocks.size), newImg)
                        activeBlockId = newImg.id
                    }
                    updateBlocks(blocks)
                    statusBanner = "图片已上传并插入正文"
                }
                is ApiResult.Failure -> statusBanner = res.error.message
            }
            pendingImageBlockId = null
            uploadingImage = false
            uploadingImageUri = null
        }
    }

    // Load initial post & check local auto-draft
    LaunchedEffect(postId) {
        if (selectedCategoryId == null) {
            selectedCategoryId = bootstrap?.categories?.firstOrNull()?.id
        }
        if (postId != null) {
            loading = true
            when (val res = container.creatorRepository.getPostDetail(postId)) {
                is ApiResult.Success -> {
                    val d = res.data
                    version = d.workspaceVersion
                    suggestedTags = d.suggestedTags
                    owner = d.isOwner
                    canPublish = d.canPublish
                    planVersion = d.scheduleVersion
                    schedule = d.scheduleVersion != null
                    time = parsePlan(d.scheduledAt) ?: defaultTime()
                    commentsEnabled = d.commentsEnabled
                    copyright = (if(d.draft?.categoryId != null) d.draft?.copyright else d.copyright).orEmpty()
                    cover = (if(d.draft?.categoryId != null) d.draft?.coverMediaId else d.coverMediaId).orEmpty()
                    val srcTitle = d.draft?.title ?: d.title
                    val srcContent = d.draft?.content ?: d.content
                    val srcFormat = d.draft?.format ?: d.format
                    title = srcTitle
                    format = srcFormat
                    summary = d.draft?.summary ?: d.summary.orEmpty()
                    tagsInput = (d.draft?.tags ?: d.tags).joinToString(", ")
                    selectedCategoryId = d.draft?.categoryId ?: d.category?.id ?: selectedCategoryId
                    selectedColumnId = d.column?.id ?: selectedColumnId
                    visibility = d.visibility
                    mediaUrlsMap = d.mediaUrls
                    mediaMetaMap = d.mediaMeta
                    rawSource = srcContent
                    history = WysiwygHistory(present = WysiwygCodec.fromMarkdown(srcContent, srcFormat))
                }
                is ApiResult.Failure -> statusBanner = res.error.message
            }
            loading = false
        }
        val local = container.settingsRepository.loadEditorDraft(draftKey)
        if (local != null && (local.title.isNotBlank() || local.content.isNotBlank())) {
            recoverableDraft = local
        }
    }

    // Local auto-save every 2.5s after edits
    LaunchedEffect(title, rawSource, summary, tagsInput, selectedCategoryId, selectedColumnId, visibility, cover, copyright, commentsEnabled) {
        if (loading) return@LaunchedEffect
        if (title.isBlank() && rawSource.isBlank()) return@LaunchedEffect
        delay(2500L)
        val finalContent = if (mode == EditorMode.WYSIWYG) WysiwygCodec.toMarkdown(history.present) else rawSource
        container.settingsRepository.saveEditorDraft(
            key = draftKey,
            draft = LocalEditorDraft(
                workspaceVersion = version, commentsEnabled = commentsEnabled,
                coverMediaId = cover, copyright = copyright,
                postId = currentPostId,
                title = title,
                content = finalContent,
                summary = summary,
                tags = parseTagsCsv(tagsInput),
                categoryId = selectedCategoryId,
                columnId = selectedColumnId,
                visibility = visibility,
                format = format,
            ),
        )
    }

    fun saveOrPublish(saveAsDraft: Boolean) {
        val cleanTitle = title.trim()
        val finalContent = if (mode == EditorMode.WYSIWYG) WysiwygCodec.toMarkdown(history.present) else rawSource
        if (cleanTitle.isEmpty()) {
            statusBanner = "请先填写文章标题"
            return
        }
        if (finalContent.trim().isEmpty()) {
            statusBanner = "正文内容不能为空"
            return
        }
        val catId = selectedCategoryId ?: bootstrap?.categories?.firstOrNull()?.id
        if (catId == null) {
            statusBanner = "请先选择一个文章分类"
            return
        }
        val tags = parseTagsCsv(tagsInput)
        if (tags.size > 32 || tags.any { it.codePointCount(0,it.length)>64 }) {
            statusBanner = "标签最多 32 个，每个不超过 64 个字符"
            return
        }
        if (busy || loading || uploadingImage || (currentPostId!=null && version==null)) return
        if (!saveAsDraft && schedule && bootstrap?.articleSchedulingEnabled != true) {
            statusBanner = "定时发布暂未开放，请先保存草稿"
            return
        }
        if (!saveAsDraft && schedule && time.atZone(beijing).toInstant() <= java.time.Instant.now()) {
            statusBanner = "请选择未来的北京时间"
            return
        }
        busy = true
        statusBanner = null
        scope.launch {
            try {
                if (currentPostId == null) {
                    when(val created = container.creatorRepository.createPost(CreateCreatorPostRequest(
                        categoryId=catId,title=cleanTitle,content=finalContent,summary=summary.trim().ifBlank{null},
                        tags=tags,format=format,visibility=visibility,columnId=selectedColumnId,saveAsDraft=true,
                    ))) {
                        is ApiResult.Success -> {
                            currentPostId=created.data.id
                            version=created.data.workspaceVersion
                        }
                        is ApiResult.Failure -> { statusBanner=created.error.message; return@launch }
                    }
                }
                val pid = currentPostId ?: return@launch
                when (val upd = container.creatorRepository.updatePost(pid, UpdateCreatorPostRequest(
                    expectedVersion=version, title=cleanTitle,content=finalContent,summary=summary.trim(),
                    tags=tags,format=format,categoryId=if(owner)catId else null,
                    columnId=if(owner)selectedColumnId.orEmpty() else null, visibility=if(owner)visibility else null,
                    coverMediaId=if(owner)cover else null, copyright=if(owner)copyright else null,
                    commentsEnabled=if(owner)commentsEnabled else null,
                ))) {
                    is ApiResult.Success -> version=upd.data.workspaceVersion
                    is ApiResult.Failure -> {
                        statusBanner=upd.error.message
                        if(upd.error.errorCode=="bbs.post_invalid_state" || upd.error.httpStatus==409){
                            showPublishSheet=false
                            val fresh=container.creatorRepository.getPostDetail(pid)
                            if(fresh is ApiResult.Success) cloud=fresh.data
                        }
                        return@launch
                    }
                }
                if (!saveAsDraft) {
                    val request=ArticleAction(if(schedule)"schedule" else "submit",version ?: return@launch,
                        replaceVersion=planVersion,scheduledAt=if(schedule)time.asUtc() else null,
                        requestSummary=requestSummary,requestTags=requestTags)
                    when(val sent=container.creatorRepository.articleAction(pid,request)){
                        is ApiResult.Success -> {
                            version=sent.data.workspaceVersion
                            planVersion=sent.data.scheduleVersion
                            statusBanner=if(schedule)"已安排定时发布 · "+planText(time.asUtc()) else "已提交审核"
                            if(!schedule && sent.data.provisional)onPublished(pid)
                        }
                        is ApiResult.Failure -> {statusBanner="已保存草稿，提交失败："+sent.error.message;return@launch}
                    }
                } else statusBanner=if(planVersion==null)"草稿已保存到云端" else "草稿已保存，定时版本未改变"
                container.settingsRepository.clearEditorDraft(draftKey)
                showPublishSheet=false
            } finally {busy=false}
        }
    }

    cloud?.let { latest ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest={cloud=null},
            title={Text("另一台设备已修改文章")},
            text={Column(Modifier.verticalScroll(rememberScrollState())){
                Text("云端 · "+(latest.draft?.title?:latest.title))
                Text(latest.draft?.content?:latest.content)
                Text("本地 · "+title)
                Text(rawSource)
            }},
            confirmButton={IgngTagChip("保留本地，合并后再保存",onClick={version=latest.workspaceVersion;planVersion=latest.scheduleVersion;cloud=null})},
            dismissButton={IgngTagChip("取消",onClick={cloud=null})},
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .imePadding(),
    ) {
        IgngTopBar(
            title = if (currentPostId == null) "新建文章" else "编辑文章",
            onBack = onBack,
            actions = {
                if (mode == EditorMode.WYSIWYG) {
                    IconButton(onClick = { history = history.undo(); rawSource = WysiwygCodec.toMarkdown(history.present) }, enabled = history.canUndo) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "撤销", tint = if (history.canUndo) colors.textPrimary else colors.textMuted)
                    }
                    IconButton(onClick = { history = history.redo(); rawSource = WysiwygCodec.toMarkdown(history.present) }, enabled = history.canRedo) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "重做", tint = if (history.canRedo) colors.textPrimary else colors.textMuted)
                    }
                }
                IgngTagChip("设置", onClick={settingsOnly=true;showPublishSheet=true})
                IconButton(onClick = { saveOrPublish(saveAsDraft = true) }, enabled = !busy) {
                    Icon(Icons.Rounded.Save, contentDescription = "保存草稿", tint = colors.textPrimary)
                }
                IgngTagChip(
                    text = if (busy) "提交中…" else "发布",
                    tone = IgngTone.ACCENT,
                    selected = true,
                    onClick = { if (!busy && canPublish) { settingsOnly=false;showPublishSheet = true } },
                )
                Spacer(Modifier.width(4.dp))
            },
        )

        // Mode switcher + quick actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorMode.entries.forEach { m ->
                IgngTagChip(text = m.label, selected = mode == m, onClick = { switchMode(m) })
            }
            Spacer(Modifier.weight(1f))
            if (uploadingImage) {
                IgngTagChip(text = "上传图片中…", tone = IgngTone.WARNING)
            }
        }

        if (loading) {
            IgngLoadingCenter(loading = true)
            return
        }

        recoverableDraft?.let { saved ->
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                IgngInfoBanner(
                    title = "发现未提交的本地草稿",
                    message = "标题：${saved.title.ifBlank { "（未命名）" }}",
                    tone = IgngTone.WARNING,
                    actionLabel = "恢复草稿",
                    onAction = {
                        saved.workspaceVersion?.let { version = it }
                        cover = saved.coverMediaId.orEmpty()
                        commentsEnabled = saved.commentsEnabled
                        copyright = saved.copyright
                        selectedCategoryId = saved.categoryId ?: selectedCategoryId
                        selectedColumnId = saved.columnId
                        visibility = saved.visibility
                        title = saved.title
                        rawSource = saved.content
                        summary = saved.summary
                        tagsInput = saved.tags.joinToString(", ")
                        format = saved.format
                        history = WysiwygHistory(present = WysiwygCodec.fromMarkdown(saved.content, saved.format))
                        recoverableDraft = null
                    },
                )
            }
        }

        statusBanner?.let { msg ->
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                IgngInfoBanner(title = "编辑提示", message = msg, tone = IgngTone.ACCENT)
            }
        }

        // Main Editor Body
        when (mode) {
            EditorMode.WYSIWYG -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Title field
                    item(key = "editor_title") {
                        IgngTile(padding = PaddingValues(16.dp)) {
                            BasicTextField(
                                value = title,
                                onValueChange = { title = it },
                                textStyle = IgngTheme.type.pageTitle.copy(
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                ),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (title.isEmpty()) {
                                        Text("输入吸引读者的文章标题…", style = IgngTheme.type.pageTitle, color = colors.textMuted)
                                    }
                                    inner()
                                },
                            )
                        }
                    }

                    // WYSIWYG Blocks Canvas
                    itemsIndexed(history.present, key = { _, b -> b.id }) { index, block ->
                        val isActive = activeBlockId == block.id
                        WysiwygBlockEditorCard(
                            block = block,
                            isActive = isActive,
                            canMoveUp = index > 0,
                            canMoveDown = index < history.present.lastIndex,
                            resolveImageUrl = { raw ->
                                container.endpoints.resolvePostMediaUrl(raw, currentPostId, mediaUrlsMap)
                            },
                            resolveImageAspectRatio = { raw ->
                                container.endpoints.resolvePostMediaAspectRatio(raw, mediaMetaMap)
                            },
                            uploadingPreviewUri = if (uploadingImage && pendingImageBlockId == block.id) uploadingImageUri else null,
                            onActivate = { activeBlockId = block.id },
                            onChange = { updated ->
                                val next = history.present.toMutableList()
                                next[index] = updated
                                updateBlocks(next)
                            },
                            onMoveUp = {
                                if (index > 0) {
                                    val next = history.present.toMutableList()
                                    val item = next.removeAt(index)
                                    next.add(index - 1, item)
                                    updateBlocks(next)
                                }
                            },
                            onMoveDown = {
                                if (index < history.present.lastIndex) {
                                    val next = history.present.toMutableList()
                                    val item = next.removeAt(index)
                                    next.add(index + 1, item)
                                    updateBlocks(next)
                                }
                            },
                            onConvertRequest = { convertTargetBlockId = block.id },
                            onDelete = {
                                val next = history.present.toMutableList()
                                next.removeAt(index)
                                updateBlocks(next)
                            },
                            onPickImage = {
                                pendingImageBlockId = block.id
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        )
                    }

                    // Inline uploading preview when inserting a brand-new image block
                    if (uploadingImage && pendingImageBlockId == null && uploadingImageUri != null) {
                        item(key = "uploading_new_image") {
                            IgngTile(padding = PaddingValues(14.dp)) {
                                Text(
                                    text = "正在上传图片",
                                    style = IgngTheme.type.meta,
                                    color = colors.accent,
                                )
                                Spacer(Modifier.height(8.dp))
                                IgngContentImage(
                                    model = uploadingImageUri,
                                    contentDescription = "正在上传的图片",
                                    shape = RoundedCornerShape(IgngRadius.control),
                                    maxPlaceholderHeight = 180.dp,
                                    maxKnownPlaceholderHeight = 220.dp,
                                    compactError = true,
                                    uploadingOverlay = true,
                                )
                            }
                        }
                    }

                    // Add Block Bar
                    item(key = "add_block_btn") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IgngSecondaryButton(
                                text = "添加内容块",
                                icon = Icons.Rounded.Add,
                                onClick = { showAddBlockSheet = true },
                                modifier = Modifier.weight(1f),
                            )
                            IgngSecondaryButton(
                                text = "插入图片",
                                icon = Icons.Rounded.Image,
                                onClick = {
                                    pendingImageBlockId = null
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Bottom quick inline formatting ribbon
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.tile)
                        .border(IgngStroke.hairline, colors.line)
                        .navigationBarsPadding()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    fun wrapActive(prefix: String, suffix: String = prefix, placeholder: String = "文字") {
                        val idx = activeBlockId?.let { id -> history.present.indexOfFirst { it.id == id } }
                            ?.takeIf { it >= 0 } ?: history.present.lastIndex
                        val target = history.present[idx]
                        val updated = target.copy(text = WysiwygCodec.applyInlineWrap(target.text, prefix, suffix, placeholder))
                        val next = history.present.toMutableList()
                        next[idx] = updated
                        updateBlocks(next)
                    }
                    IgngTagChip(text = "+ 块", tone = IgngTone.ACCENT, onClick = { showAddBlockSheet = true })
                    IgngTagChip(text = "加粗", onClick = { wrapActive("**", "**", "加粗文字") })
                    IgngTagChip(text = "斜体", onClick = { wrapActive("*", "*", "斜体文字") })
                    IgngTagChip(text = "行内代码", onClick = { wrapActive("`", "`", "code") })
                    IgngTagChip(text = "高亮", onClick = { wrapActive("==", "==", "重点") })
                    IgngTagChip(text = "删除线", onClick = { wrapActive("~~", "~~", "文本") })
                    IgngTagChip(text = "链接", onClick = { wrapActive("[", "](https://)", "链接文字") })
                }
            }

            EditorMode.SOURCE -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("文章标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = rawSource,
                        onValueChange = { rawSource = it },
                        label = { Text("Markdown / HTML 源码") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp),
                    )
                }
            }

            EditorMode.PREVIEW -> {
                val doc = remember(rawSource, format, mediaUrlsMap, mediaMetaMap) {
                    MarkdownParser.parse(
                        source = rawSource,
                        format = format,
                        resolveUrl = { raw ->
                            container.endpoints.resolvePostMediaUrl(raw, currentPostId, mediaUrlsMap)
                        },
                        resolveImageAspectRatio = { raw, resolved ->
                            container.endpoints.resolvePostMediaAspectRatio(raw, mediaMetaMap)
                                ?: container.endpoints.resolvePostMediaAspectRatio(resolved, mediaMetaMap)
                        },
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            text = title.ifBlank { "（未填写标题）" },
                            style = IgngTheme.type.pageTitle.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                        )
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = colors.line)
                    }
                    item {
                        IgngMarkdownDocumentView(
                            document = doc,
                            typography = prefs.reader,
                            onImageClick = {},
                            onLinkClick = {},
                        )
                    }
                }
            }
        }
    }

    // Add Block Palette Bottom Sheet
    if (showAddBlockSheet) {
        net.igng.core.designsystem.IgngDetailSheet(
            onDismiss = { showAddBlockSheet = false },
            title = "插入内容块",
            scrollable = true,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WysiwygBlockType.entries.forEach { type ->
                    IgngTagChip(
                        text = type.label,
                        tone = if (type == WysiwygBlockType.IMAGE) IgngTone.ACCENT else IgngTone.NEUTRAL,
                        onClick = {
                            showAddBlockSheet = false
                            if (type == WysiwygBlockType.IMAGE) {
                                pendingImageBlockId = null
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } else {
                                val newBlock = WysiwygBlock.emptyOf(type)
                                val next = history.present.toMutableList()
                                val idx = activeBlockId?.let { id -> next.indexOfFirst { it.id == id } } ?: next.lastIndex
                                next.add((idx + 1).coerceIn(0, next.size), newBlock)
                                activeBlockId = newBlock.id
                                updateBlocks(next)
                            }
                        },
                    )
                }
            }
        }
    }

    // Convert Block Type Sheet
    convertTargetBlockId?.let { targetId ->
        net.igng.core.designsystem.IgngDetailSheet(
            onDismiss = { convertTargetBlockId = null },
            title = "转换当前块类型",
            scrollable = true,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WysiwygBlockType.entries.filterNot { it == WysiwygBlockType.IMAGE || it == WysiwygBlockType.VIDEO }.forEach { t ->
                    IgngTagChip(
                        text = t.label,
                        onClick = {
                            val next = history.present.map { b ->
                                if (b.id == targetId) WysiwygCodec.convertBlockType(b, t) else b
                            }
                            updateBlocks(next)
                            convertTargetBlockId = null
                        },
                    )
                }
            }
        }
    }

    // Publish Settings Sheet
    if (showPublishSheet) {
        net.igng.core.designsystem.IgngDetailSheet(
            onDismiss = { showPublishSheet = false },
            title = "发布与文章设置",
            scrollable = true,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (settingsOnly) {
                if (owner) {
                Text("所属分区", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium), color = colors.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bootstrap?.categories.orEmpty().forEach { cat ->
                        IgngTagChip(
                            text = BbsFormatters.categoryDisplayName(cat),
                            selected = selectedCategoryId == cat.id,
                            onClick = { selectedCategoryId = cat.id },
                        )
                    }
                }

                if (myColumns.isNotEmpty()) {
                    Text("投稿到专栏（可选）", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium), color = colors.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IgngTagChip(text = "不投专栏", selected = selectedColumnId == null, onClick = { selectedColumnId = null })
                        myColumns.forEach { col ->
                            IgngTagChip(
                                text = col.name,
                                selected = selectedColumnId == col.id,
                                onClick = { selectedColumnId = col.id },
                            )
                        }
                    }
                }

                Text("可见范围", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium), color = colors.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("public" to "公开", "followers" to "仅粉丝", "following" to "仅关注", "private" to "私密").forEach { (k, label) ->
                        IgngTagChip(text = label, selected = visibility == k, onClick = { visibility = k })
                    }
                }

                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("允许评论",color=colors.textPrimary,modifier=Modifier.weight(1f))
                    Switch(checked=commentsEnabled,onCheckedChange={commentsEnabled=it})
                }
                OutlinedTextField(value=copyright,onValueChange={copyright=it.take(160)},label={Text("转载声明")},modifier=Modifier.fillMaxWidth())
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    IgngTagChip(if(cover.isEmpty())"上传封面" else "更换封面",onClick={
                        selectingCover=true
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                    if(cover.isNotEmpty())IgngTagChip("移除封面",onClick={cover=""})
                }
                Text("可见范围、评论和专栏在保存时立即生效。",color=colors.textSecondary)
                }
                OutlinedTextField(
                    value = tagsInput,
                    onValueChange = { tagsInput = it },
                    label = { Text("标签（逗号分隔，最多 32 个）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ArticleSuggestions(suggestedTags, tagsInput) { tagsInput = it }
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("文章摘要（建议可在文章设置中采用）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                if(canPublish)IgngTagChip("下一步 · 发布确认",onClick={settingsOnly=false})
                } else {
                Text(if(planVersion!=null)"替换定时版本" else "发布确认",style=IgngTheme.type.subpageTitle,color=colors.textPrimary)
                Text(title,color=colors.textPrimary)
                Text(listOfNotNull(bootstrap?.categories?.find{it.id==selectedCategoryId}?.name,tagsInput).joinToString(" · "),color=colors.textSecondary)
                IgngTagChip("文章设置",onClick={settingsOnly=true})
                if(owner && bootstrap?.articleSchedulingEnabled == true){
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        IgngTagChip("立即送审",selected=!schedule,onClick={schedule=false})
                        IgngTagChip("定时发布",selected=schedule,onClick={schedule=true})
                    }
                    if(schedule)PlanPicker(time){time=it}
                    if(planVersion!=null)Text("确认后会替换原计划，普通保存不影响定时版本。",color=colors.warning)
                }
                net.igng.core.designsystem.IgngSwitchRow(
                    title = "请求 AI 建议摘要",
                    checked = requestSummary,
                    onCheckedChange = { requestSummary = it },
                )
                net.igng.core.designsystem.IgngSwitchRow(
                    title = "发布时请求 AI 推荐标签",
                    checked = requestTags,
                    onCheckedChange = { requestTags = it },
                )

                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    IgngSecondaryButton(
                        text = "存为草稿",
                        icon = Icons.Rounded.Save,
                        enabled = !busy,
                        onClick = { saveOrPublish(saveAsDraft = true) },
                        modifier = Modifier.weight(1f),
                    )
                    if (!settingsOnly && canPublish) IgngPrimaryButton(
                        text = if (busy) "提交中…" else if (schedule) "确认定时" else "提交发布",
                        icon = Icons.Rounded.Publish,
                        enabled = !busy,
                        loading = busy,
                        onClick = { saveOrPublish(saveAsDraft = false) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun WysiwygBlockEditorCard(
    block: WysiwygBlock,
    isActive: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    resolveImageUrl: (String) -> String,
    resolveImageAspectRatio: (String) -> Float? = { null },
    uploadingPreviewUri: Uri? = null,
    onActivate: () -> Unit,
    onChange: (WysiwygBlock) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onConvertRequest: () -> Unit,
    onDelete: () -> Unit,
    onPickImage: () -> Unit,
) {
    val colors = IgngTheme.colors
    val borderColor = if (isActive) colors.accent else colors.line
    val shape = RoundedCornerShape(IgngRadius.card)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.tile)
            .border(if (isActive) IgngStroke.focus else IgngStroke.hairline, borderColor, shape)
            .clickable(onClick = onActivate)
            .padding(14.dp),
    ) {
        // Active Block Action Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = block.type.label,
                style = IgngTheme.type.meta,
                color = if (isActive) colors.accent else colors.textMuted,
            )
            val blkIntensity = IgngTheme.motionIntensity
            AnimatedVisibility(
                visible = isActive,
                enter = androidx.compose.animation.fadeIn(net.igng.core.designsystem.IgngMotion.microTween(blkIntensity)),
                exit = androidx.compose.animation.fadeOut(net.igng.core.designsystem.IgngMotion.microTween(blkIntensity)),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移", tint = if (canMoveUp) colors.textSecondary else colors.lineStrong, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移", tint = if (canMoveDown) colors.textSecondary else colors.lineStrong, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onConvertRequest, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = "转换类型", tint = colors.accent, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除块", tint = colors.danger, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))

        when (block.type) {
            WysiwygBlockType.HEADING_1,
            WysiwygBlockType.HEADING_2,
            WysiwygBlockType.HEADING_3,
            WysiwygBlockType.HEADING_4,
            WysiwygBlockType.PARAGRAPH,
            -> {
                val style = when (block.type) {
                    WysiwygBlockType.HEADING_1 -> IgngTheme.type.pageTitle.copy(fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    WysiwygBlockType.HEADING_2 -> IgngTheme.type.sectionTitle.copy(fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    WysiwygBlockType.HEADING_3 -> IgngTheme.type.cardTitle.copy(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    WysiwygBlockType.HEADING_4 -> IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    else -> IgngTheme.type.body.copy(color = colors.textPrimary)
                }
                BasicTextField(
                    value = block.text,
                    onValueChange = { onActivate(); onChange(block.copy(text = it)) },
                    textStyle = style,
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (block.text.isEmpty()) Text("在此输入${block.type.label}…", style = style.copy(color = colors.textMuted))
                        inner()
                    },
                )
            }

            WysiwygBlockType.BLOCKQUOTE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(IgngRadius.control))
                        .background(colors.tileSoft)
                        .padding(10.dp),
                ) {
                    Box(modifier = Modifier.width(3.dp).height(40.dp).background(colors.accent))
                    Spacer(Modifier.width(10.dp))
                    BasicTextField(
                        value = block.text,
                        onValueChange = { onActivate(); onChange(block.copy(text = it)) },
                        textStyle = IgngTheme.type.body.copy(color = colors.textSecondary),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (block.text.isEmpty()) Text("输入引用内容…", style = IgngTheme.type.body, color = colors.textMuted)
                            inner()
                        },
                    )
                }
            }

            WysiwygBlockType.CODE_BLOCK -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("kotlin", "java", "javascript", "python", "bash", "json", "sql").forEach { lang ->
                            IgngTagChip(
                                text = lang,
                                selected = block.language.equals(lang, ignoreCase = true),
                                onClick = { onActivate(); onChange(block.copy(language = lang)) },
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(IgngRadius.control))
                            .background(colors.codeBackground)
                            .padding(12.dp),
                    ) {
                        BasicTextField(
                            value = block.text,
                            onValueChange = { onActivate(); onChange(block.copy(text = it)) },
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = colors.textPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (block.text.isEmpty()) Text("// 输入代码片段…", style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = colors.textMuted))
                                inner()
                            },
                        )
                    }
                }
            }

            WysiwygBlockType.BULLET_LIST, WysiwygBlockType.ORDERED_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.listItems.forEachIndexed { idx, itemText ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (block.type == WysiwygBlockType.ORDERED_LIST) "${idx + 1}." else "•",
                                style = IgngTheme.type.bodyMedium,
                                color = colors.accent,
                            )
                            BasicTextField(
                                value = itemText,
                                onValueChange = { v ->
                                    onActivate()
                                    val next = block.listItems.toMutableList()
                                    next[idx] = v
                                    onChange(block.copy(listItems = next))
                                },
                                textStyle = IgngTheme.type.body.copy(color = colors.textPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    if (itemText.isEmpty()) Text("列表条目…", style = IgngTheme.type.body, color = colors.textMuted)
                                    inner()
                                },
                            )
                            if (block.listItems.size > 1) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "删除条目",
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(16.dp).clickable {
                                        val next = block.listItems.toMutableList().apply { removeAt(idx) }
                                        onChange(block.copy(listItems = next))
                                    },
                                )
                            }
                        }
                    }
                    IgngTagChip(text = "+ 添加一项", onClick = { onChange(block.copy(listItems = block.listItems + "")) })
                }
            }

            WysiwygBlockType.TASK_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.taskItems.forEachIndexed { idx, item ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = if (item.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                contentDescription = "切换勾选",
                                tint = if (item.checked) colors.success else colors.textMuted,
                                modifier = Modifier.size(20.dp).clickable {
                                    val next = block.taskItems.toMutableList()
                                    next[idx] = item.copy(checked = !item.checked)
                                    onChange(block.copy(taskItems = next))
                                },
                            )
                            BasicTextField(
                                value = item.text,
                                onValueChange = { v ->
                                    val next = block.taskItems.toMutableList()
                                    next[idx] = item.copy(text = v)
                                    onChange(block.copy(taskItems = next))
                                },
                                textStyle = IgngTheme.type.body.copy(color = colors.textPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    if (item.text.isEmpty()) Text("待办事项…", style = IgngTheme.type.body, color = colors.textMuted)
                                    inner()
                                },
                            )
                        }
                    }
                    IgngTagChip(text = "+ 添加待办", onClick = { onChange(block.copy(taskItems = block.taskItems + WysiwygTaskItem())) })
                }
            }

            WysiwygBlockType.TABLE -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        block.tableHeaders.forEachIndexed { cIdx, header ->
                            OutlinedTextField(
                                value = header,
                                onValueChange = { v ->
                                    val nextH = block.tableHeaders.toMutableList().apply { this[cIdx] = v }
                                    onChange(block.copy(tableHeaders = nextH))
                                },
                                singleLine = true,
                                label = { Text("表头 ${cIdx + 1}") },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    block.tableRows.forEachIndexed { rIdx, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            block.tableHeaders.indices.forEach { cIdx ->
                                OutlinedTextField(
                                    value = row.getOrElse(cIdx) { "" },
                                    onValueChange = { v ->
                                        val nextRows = block.tableRows.mapIndexed { ri, r ->
                                            if (ri != rIdx) r else List(block.tableHeaders.size) { ci -> if (ci == cIdx) v else r.getOrElse(ci) { "" } }
                                        }
                                        onChange(block.copy(tableRows = nextRows))
                                    },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IgngTagChip(text = "+ 加一行", onClick = {
                            onChange(block.copy(tableRows = block.tableRows + listOf(List(block.tableHeaders.size) { "" })))
                        })
                        if (block.tableHeaders.size < 4) {
                            IgngTagChip(text = "+ 加一列", onClick = {
                                onChange(
                                    block.copy(
                                        tableHeaders = block.tableHeaders + "列 ${block.tableHeaders.size + 1}",
                                        tableRows = block.tableRows.map { it + "" },
                                    ),
                                )
                            })
                        }
                    }
                }
            }

            WysiwygBlockType.DIVIDER -> {
                HorizontalDivider(color = colors.lineStrong, modifier = Modifier.padding(vertical = 8.dp))
            }

            WysiwygBlockType.IMAGE -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val previewModel: Any? = uploadingPreviewUri
                        ?: block.imageUrl.takeIf { it.isNotBlank() }?.let(resolveImageUrl)
                    if (previewModel != null) {
                        IgngContentImage(
                            model = previewModel,
                            contentDescription = block.caption.ifBlank { "插图预览" },
                            aspectRatioHint = if (uploadingPreviewUri != null) null else resolveImageAspectRatio(block.imageUrl),
                            shape = RoundedCornerShape(IgngRadius.control),
                            maxPlaceholderHeight = 180.dp,
                            maxKnownPlaceholderHeight = 240.dp,
                            compactError = true,
                            uploadingOverlay = uploadingPreviewUri != null,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IgngTagChip(text = if (block.imageUrl.isBlank()) "从相册选择并上传" else "更换图片", tone = IgngTone.ACCENT, onClick = onPickImage)
                    }
                    OutlinedTextField(
                        value = block.caption,
                        onValueChange = { onChange(block.copy(caption = it)) },
                        label = { Text("图注说明（选填）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            WysiwygBlockType.VIDEO -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = block.imageUrl,
                        onValueChange = { onChange(block.copy(imageUrl = it)) },
                        label = { Text("视频地址（https://...）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = block.caption,
                        onValueChange = { onChange(block.copy(caption = it)) },
                        label = { Text("视频标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun parseTagsCsv(raw: String): List<String> =
    raw.split(',', '，', '、')
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }
        .distinct()
