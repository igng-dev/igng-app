package net.igng.bbs.feature.creator

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.igng.bbs.core.data.ArticleAction
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.CreateCreatorPostRequest
import net.igng.bbs.core.data.LocalEditorDraft
import net.igng.bbs.core.data.UpdateCreatorPostRequest
import net.igng.bbs.core.model.AppPreferences
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.ColumnSummaryDto
import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.bbs.core.model.CreatorMediaFileDto
import net.igng.bbs.core.model.ListWrapperDto
import net.igng.bbs.core.model.MediaMetaDto
import net.igng.bbs.core.model.publicationLabel
import net.igng.bbs.core.model.PostVersionDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngContentWidths
import net.igng.core.designsystem.LocalIgngWindow
import net.igng.core.designsystem.igngContentWidth
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.copyTextToClipboard
import net.igng.core.markdown.IgngMarkdownDocumentView
import net.igng.core.markdown.MarkdownParser
import net.igng.core.network.ApiResult

private enum class EditorSurfaceMode {
    WYSIWYG,
    SOURCE,
    PREVIEW,
}

private val AUTO_SAVED_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

// Scoped to this navigation entry. Keep the latest bridge snapshot across Activity recreation,
// without putting the document, WebView, upload bytes or pending commands into a saved-state Bundle.
private class EditorSession(postId: String?, initialColumnId: String?) : ViewModel() {
    var loaded = false
    val previewOpen = mutableStateOf(false)
    val currentPostId = mutableStateOf(postId)
    val title = mutableStateOf("")
    val content = mutableStateOf("")
    val plainLength = mutableStateOf(0)
    val format = mutableStateOf("markdown")
    val surfaceMode = mutableStateOf(EditorSurfaceMode.WYSIWYG)
    val selectedCategoryId = mutableStateOf<String?>(null)
    val selectedColumnId = mutableStateOf(initialColumnId)
    val visibility = mutableStateOf("public")
    val authorLimited = mutableStateOf(false)
    val privateUploads = mutableStateOf(false)
    val limitedUploads = mutableStateOf(false)
    val allowLateRelease = mutableStateOf(false)
    val summary = mutableStateOf("")
    val tagsInput = mutableStateOf("")
    val requestSummary = mutableStateOf(false)
    val suggestedTags = mutableStateOf<List<String>>(emptyList())
    val requestTags = mutableStateOf(false)
    val commentsEnabled = mutableStateOf(true)
    val copyright = mutableStateOf("")
    val cover = mutableStateOf("")
    val version = mutableStateOf<Int?>(null)
    val owner = mutableStateOf(postId == null)
    val canPublish = mutableStateOf(postId == null)
    val planVersion = mutableStateOf<Int?>(null)
    val schedule = mutableStateOf(false)
    val time = mutableStateOf(defaultTime())
    val mediaUrlsMap = mutableStateOf<Map<String, String>>(emptyMap())
    val mediaMetaMap = mutableStateOf<Map<String, MediaMetaDto>>(emptyMap())
    val loading = mutableStateOf(postId != null)
    val recoverableDraft = mutableStateOf<LocalEditorDraft?>(null)
    val lastCloudSavedLabel = mutableStateOf<String?>(null)
    val baselineSignature = mutableStateOf("")
    val cloudBaselineSignature = mutableStateOf("")
    val autoSavePaused = mutableStateOf(false)
}

/**
 * Quiet Craft Tiptap WYSIWYG article editor for IGNG BBS.
 * Combines a native Compose shell, keyboard-docked accessory bar & panels, multi-image upload,
 * dual local/cloud auto-save, and an offline Tiptap 3 + ProseMirror canvas schema-aligned with the web editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    val session = viewModel { EditorSession(postId, initialColumnId) }
    var currentPostId by session.currentPostId
    var title by session.title
    var content by session.content
    var plainLength by session.plainLength
    var format by session.format
    var surfaceMode by session.surfaceMode
    var accessoryPanel by remember { mutableStateOf(EditorAccessoryPanel.NONE) }
    var selectionState by remember { mutableStateOf(EditorSelectionState()) }

    // Metadata for settings & publish
    var selectedCategoryId by session.selectedCategoryId
    var selectedColumnId by session.selectedColumnId
    var visibility by session.visibility
    var authorLimited by session.authorLimited
    var privateUploads by session.privateUploads
    var limitedUploads by session.limitedUploads
    var allowLateRelease by session.allowLateRelease
    var summary by session.summary
    var tagsInput by session.tagsInput
    var requestSummary by session.requestSummary
    var suggestedTags by session.suggestedTags
    var requestTags by session.requestTags
    var commentsEnabled by session.commentsEnabled
    var copyright by session.copyright
    var cover by session.cover

    var version by session.version
    var owner by session.owner
    var canPublish by session.canPublish
    var planVersion by session.planVersion
    var schedule by session.schedule
    var time by session.time

    var mediaUrlsMap by session.mediaUrlsMap
    var mediaMetaMap by session.mediaMetaMap

    // Status & Safety State
    var loading by session.loading
    var busy by remember { mutableStateOf(false) }
    var uploadingCover by remember { mutableStateOf(false) }
    var pendingUploads by remember { mutableStateOf<Map<String, PendingImageUpload>>(emptyMap()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var statusBannerTone by remember { mutableStateOf(IgngTone.ACCENT) }
    var recoverableDraft by session.recoverableDraft
    var saveStatus by remember { mutableStateOf(CloudSaveStatus.CLEAN) }
    var lastCloudSavedLabel by session.lastCloudSavedLabel
    var baselineSignature by session.baselineSignature
    var cloudBaselineSignature by session.cloudBaselineSignature
    var autoSavePaused by session.autoSavePaused
    var editorInitialized by remember { mutableStateOf(surfaceMode != EditorSurfaceMode.WYSIWYG) }
    var webReady by remember { mutableStateOf(false) }

    // Modals & Sheets
    var showMoreSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showCoverLibraryPicker by remember { mutableStateOf(false) }
    var showPublishSheet by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showTableDialog by remember { mutableStateOf(false) }
    var showVideoDialog by remember { mutableStateOf(false) }
    var editingVideo by remember { mutableStateOf<TappedVideoPayload?>(null) }
    var tappedImage by remember { mutableStateOf<TappedImagePayload?>(null) }
    var replacingImagePos by remember { mutableStateOf<Int?>(null) }
    var tappedCodeLang by remember { mutableStateOf<TappedCodeLangPayload?>(null) }
    var cloudConflict by remember { mutableStateOf<CreatorPostDetailDto?>(null) }

    // Version history sheet state
    var showVersionsSheet by remember { mutableStateOf(false) }
    var versionsLoading by remember { mutableStateOf(false) }
    var versionsError by remember { mutableStateOf<String?>(null) }
    var versionsList by remember { mutableStateOf<List<PostVersionDto>>(emptyList()) }
    var restoringVersion by remember { mutableStateOf(false) }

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

    val controller = remember { TiptapEditorController() }
    val requestInterceptor = remember(container) {
        BbsEditorRequestInterceptor(
            context = context.applicationContext,
            container = container,
            postIdProvider = { currentPostId },
            mediaUrlsProvider = {
                mediaUrlsMap.filterKeys { mediaMetaMap[it]?.needsConfirmation() != true }
            },
        )
    }

    fun currentDocSignature(
        t: String = title,
        c: String = content,
        s: String = summary,
        tags: String = tagsInput,
        cat: String? = selectedCategoryId,
        col: String? = selectedColumnId,
        vis: String = visibility,
        cov: String = cover,
        copy: String = copyright,
        comm: Boolean = commentsEnabled,
    ): String = listOf(
        t.trim(),
        normalizeEditorCompareText(c),
        s.trim(),
        parseTagsCsv(tags).joinToString(","),
        cat.orEmpty(),
        col.orEmpty(),
        vis,
        cov,
        copy.trim(),
        comm.toString(),
        authorLimited.toString(),
        privateUploads.toString(),
        limitedUploads.toString(),
        allowLateRelease.toString(),
    ).joinToString("\u001F")

    val currentSignature = currentDocSignature()
    val hasDirtyChanges = !loading && currentSignature != baselineSignature &&
        (currentPostId != null || title.isNotBlank() || content.isNotBlank())
    val hasCloudUnsavedChanges = !loading && currentSignature != cloudBaselineSignature &&
        (currentPostId != null || title.isNotBlank() || content.isNotBlank())

    val categoryDisplayName = remember(bootstrap, selectedCategoryId) {
        bootstrap?.categories?.find { it.id == selectedCategoryId }?.let { BbsFormatters.categoryDisplayName(it) }.orEmpty()
    }
    val columnDisplayName = remember(myColumns, selectedColumnId) {
        myColumns.find { it.id == selectedColumnId }?.name
    }
    val metaStripText = remember(categoryDisplayName, columnDisplayName, visibility, format) {
        computeArticleMetaLine(
            categoryName = categoryDisplayName.ifBlank { null },
            columnName = columnDisplayName,
            visibility = visibility,
            format = format,
        )
    }

    LaunchedEffect(metaStripText, editorInitialized) {
        if (editorInitialized) {
            controller.setMetaSummary(metaStripText)
        }
    }

    fun registerUpload(file: CreatorMediaFileDto) {
        val id = file.rawId.ifBlank { file.id.removePrefix("med_") }.lowercase()
        if (id.isBlank()) return
        container.endpoints.resolveMediaUrl(file.url)?.let { url ->
            mediaUrlsMap = mediaUrlsMap + (id to url)
        }
        mediaMetaMap = mediaMetaMap + (id to file.previewMeta())
    }

    fun confirmPreview(id: String) {
        val url = container.endpoints.resolveMediaUrl(mediaUrlsMap[id])
        val metadata = mediaMetaMap[id] ?: return
        if (url != null && container.httpClient.reviewSession.confirm(url, metadata.warningChallenge)) {
            mediaMetaMap = mediaMetaMap + (id to metadata.copy(display = "IMAGE", accessState = "ALLOW", warningChallenge = null))
            controller.retryImagePreview(id)
        } else {
            statusBanner = "图片确认已失效，请保存草稿并重新打开。"
            statusBannerTone = IgngTone.WARNING
        }
    }

    fun uploadMediaToImageNode(upload: PendingImageUpload) {
        scope.launch {
            pendingUploads = pendingUploads + (upload.uploadId to upload.copy(failed = false, errorMessage = null))
            controller.retryImageUpload(upload.uploadId)
            when (val res = container.creatorRepository.uploadMedia(
                upload.fileName, upload.mimeType, upload.bytes, upload.privateFile, upload.authorLimited,
            )) {
                is ApiResult.Success -> {
                    val uploaded = res.data
                    val mdUrl = uploaded.markdownUrl.ifBlank { uploaded.url }
                    registerUpload(uploaded)
                    controller.resolveImageUpload(
                        uploadId = upload.uploadId,
                        src = mdUrl,
                        alt = uploaded.originalName?.takeIf { it.isNotBlank() } ?: "",
                    )
                    requestInterceptor.unregisterLocalPreview(upload.uploadId)
                    pendingUploads = pendingUploads - upload.uploadId
                    statusBanner = null
                }
                is ApiResult.Failure -> {
                    pendingUploads = pendingUploads + (
                        upload.uploadId to upload.copy(failed = true, errorMessage = res.error.message)
                    )
                    controller.failImageUpload(upload.uploadId)
                    statusBanner = "图片上传失败：${res.error.message}"
                    statusBannerTone = IgngTone.DANGER
                }
            }
        }
    }

    suspend fun readUriForUpload(uri: Uri): Triple<ByteArray, String, String>? = withContext(Dispatchers.IO) {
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

    // Cover image picker
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploadingCover = true
            val payload = readUriForUpload(uri)
            if (payload == null) {
                statusBanner = "无法读取所选封面图片"
                statusBannerTone = IgngTone.DANGER
                uploadingCover = false
                return@launch
            }
            val (bytes, mime, fileName) = payload
            when (val res = container.creatorRepository.uploadMedia(fileName, mime, bytes, privateUploads, limitedUploads)) {
                is ApiResult.Success -> {
                    registerUpload(res.data)
                    cover = res.data.id
                    statusBanner = "封面已更新"
                    statusBannerTone = IgngTone.ACCENT
                }
                is ApiResult.Failure -> {
                    statusBanner = res.error.message
                    statusBannerTone = IgngTone.DANGER
                }
            }
            uploadingCover = false
        }
    }

    // Replace existing image node picker
    val replaceImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val pos = replacingImagePos
        replacingImagePos = null
        if (uri == null || pos == null) return@rememberLauncherForActivityResult
        scope.launch {
            val payload = readUriForUpload(uri)
            if (payload == null) {
                statusBanner = "无法读取所选图片"
                statusBannerTone = IgngTone.DANGER
                return@launch
            }
            val (bytes, mime, fileName) = payload
            when (val res = container.creatorRepository.uploadMedia(fileName, mime, bytes, privateUploads, limitedUploads)) {
                is ApiResult.Success -> {
                    val uploaded = res.data
                    val mdUrl = uploaded.markdownUrl.ifBlank { uploaded.url }
                    registerUpload(uploaded)
                    controller.updateImageAt(pos = pos, src = mdUrl)
                    statusBanner = "图片已替换"
                    statusBannerTone = IgngTone.ACCENT
                }
                is ApiResult.Failure -> {
                    statusBanner = res.error.message
                    statusBannerTone = IgngTone.DANGER
                }
            }
        }
    }

    // Multi-image picker for inline insertion
    val multiImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            for (uri in uris) {
                val payload = readUriForUpload(uri)
                if (payload == null) {
                    statusBanner = "部分图片无法读取"
                    statusBannerTone = IgngTone.DANGER
                    continue
                }
                val (bytes, mime, fileName) = payload
                val uploadId = "up_${UUID.randomUUID().toString().replace("-", "").take(10)}"
                requestInterceptor.registerLocalPreview(uploadId, mime, bytes)
                val pending = PendingImageUpload(
                    uploadId = uploadId,
                    uri = uri,
                    fileName = fileName,
                    mimeType = mime,
                    bytes = bytes,
                    privateFile = privateUploads,
                    authorLimited = limitedUploads,
                )
                controller.insertUploadingImage(uploadId = uploadId, alt = "")
                uploadMediaToImageNode(pending)
            }
        }
    }

    // Load initial post & check recoverable local draft
    LaunchedEffect(postId) {
        if (session.loaded) return@LaunchedEffect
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
                    copyright = d.effectiveCopyright()
                    cover = d.effectiveCoverMediaId()
                    title = d.draft?.title ?: d.title
                    content = d.draft?.content ?: d.content
                    plainLength = content.length
                    format = d.draft?.format ?: d.format
                    summary = d.draft?.summary ?: d.summary.orEmpty()
                    tagsInput = (d.draft?.tags ?: d.tags).joinToString(", ")
                    selectedCategoryId = d.draft?.categoryId ?: d.category?.id ?: selectedCategoryId
                    selectedColumnId = d.column?.id ?: selectedColumnId
                    visibility = d.draftVisibility
                    authorLimited = d.draftAuthorLimited
                    allowLateRelease = d.allowLateRelease
                    mediaUrlsMap = d.mediaUrls
                    mediaMetaMap = d.mediaMeta
                    val sig = currentDocSignature(
                        t = title,
                        c = content,
                        s = summary,
                        tags = tagsInput,
                        cat = selectedCategoryId,
                        col = selectedColumnId,
                        vis = visibility,
                        cov = cover,
                        copy = copyright,
                        comm = commentsEnabled,
                    )
                    baselineSignature = sig
                    cloudBaselineSignature = sig
                }
                is ApiResult.Failure -> {
                    statusBanner = res.error.message
                    statusBannerTone = IgngTone.DANGER
                }
            }
            loading = false
        } else {
            val sig = currentDocSignature()
            baselineSignature = sig
            cloudBaselineSignature = sig
        }

        session.loaded = true
        val local = container.settingsRepository.loadEditorDraft(draftKey)
        if (local != null && (local.title.isNotBlank() || local.content.isNotBlank())) {
            val localNorm = normalizeEditorCompareText(local.content)
            val remoteNorm = normalizeEditorCompareText(content)
            if (local.title.trim() != title.trim() || localNorm != remoteNorm ||
                local.visibility != visibility || local.authorLimited?.let { it != authorLimited } == true ||
                local.privateUploads || local.limitedUploads || local.allowLateRelease?.let { it != allowLateRelease } == true
            ) {
                recoverableDraft = local
            } else {
                container.settingsRepository.clearEditorDraft(draftKey)
            }
        }
    }

    // Initialize Tiptap document once both WebView bridge and initial data are ready
    LaunchedEffect(loading, webReady) {
        if (!loading && webReady && !editorInitialized) {
            editorInitialized = true
            controller.initializeDocument(
                EditorInitPayload(
                    format = format,
                    title = title,
                    content = content,
                    readOnly = false,
                    metaSummary = metaStripText,
                    theme = colors.toEditorThemePayload(),
                ),
            )
        }
    }

    fun applyCloudLatest(latest: CreatorPostDetailDto) {
        version = latest.workspaceVersion
        planVersion = latest.scheduleVersion
        schedule = latest.scheduleVersion != null
        time = parsePlan(latest.scheduledAt) ?: defaultTime()
        suggestedTags = latest.suggestedTags
        commentsEnabled = latest.commentsEnabled
        copyright = latest.effectiveCopyright()
        cover = latest.effectiveCoverMediaId()
        title = latest.draft?.title ?: latest.title
        content = latest.draft?.content ?: latest.content
        format = latest.draft?.format ?: latest.format
        summary = latest.draft?.summary ?: latest.summary.orEmpty()
        tagsInput = (latest.draft?.tags ?: latest.tags).joinToString(", ")
        selectedCategoryId = latest.draft?.categoryId ?: latest.category?.id ?: selectedCategoryId
        selectedColumnId = latest.column?.id ?: selectedColumnId
        visibility = latest.draftVisibility
        authorLimited = latest.draftAuthorLimited
        allowLateRelease = latest.allowLateRelease
        mediaUrlsMap = latest.mediaUrls
        mediaMetaMap = latest.mediaMeta
        controller.setDocument(
            EditorSetDocPayload(
                format = format,
                title = title,
                content = content,
                readOnly = false,
            ),
        )
        val sig = currentDocSignature()
        baselineSignature = sig
        cloudBaselineSignature = sig
        saveStatus = CloudSaveStatus.CLOUD_SAVED
        autoSavePaused = false
    }

    fun executeCloudSaveOrPublish(
        saveAsDraft: Boolean,
        silent: Boolean = false,
        exitAfterSave: Boolean = false,
        overrideTitle: String = title,
        overrideContent: String = content,
    ) {
        val cleanTitle = overrideTitle.trim()
        val finalContent = overrideContent
        if (!silent) {
            if (cleanTitle.isEmpty()) {
                statusBanner = "请先填写文章标题"
                statusBannerTone = IgngTone.WARNING
                return
            }
            if (finalContent.trim().isEmpty()) {
                statusBanner = "正文内容不能为空"
                statusBannerTone = IgngTone.WARNING
                return
            }
            if (cleanTitle.length > MAX_ARTICLE_TITLE_LENGTH) {
                statusBanner = "标题超过 $MAX_ARTICLE_TITLE_LENGTH 字符上限"
                statusBannerTone = IgngTone.DANGER
                return
            }
            if (finalContent.length > MAX_ARTICLE_CONTENT_LENGTH) {
                statusBanner = "正文源码超过 $MAX_ARTICLE_CONTENT_LENGTH 字符上限"
                statusBannerTone = IgngTone.DANGER
                return
            }
        } else {
            if (cleanTitle.isEmpty() || finalContent.trim().isEmpty()) return
            if (cleanTitle.length > MAX_ARTICLE_TITLE_LENGTH || finalContent.length > MAX_ARTICLE_CONTENT_LENGTH) return
        }

        val catId = selectedCategoryId ?: bootstrap?.categories?.firstOrNull()?.id
        if (catId == null) {
            if (!silent) {
                statusBanner = "请先选择一个文章分类"
                statusBannerTone = IgngTone.WARNING
            }
            return
        }
        val tags = parseTagsCsv(tagsInput)
        if (tags.size > 32 || tags.any { it.codePointCount(0, it.length) > 64 }) {
            if (!silent) {
                statusBanner = "标签最多 32 个，每个不超过 64 个字符"
                statusBannerTone = IgngTone.WARNING
            }
            return
        }
        if (busy || loading || pendingUploads.isNotEmpty() || (currentPostId != null && version == null)) {
            if (!silent && pendingUploads.isNotEmpty()) {
                statusBanner = "仍有 ${pendingUploads.size} 张图片正在上传或待处理"
                statusBannerTone = IgngTone.WARNING
            }
            return
        }
        if (!saveAsDraft && schedule && bootstrap?.articleSchedulingEnabled != true) {
            statusBanner = "定时发布暂未开放，请先保存草稿"
            statusBannerTone = IgngTone.WARNING
            return
        }
        if (!saveAsDraft && schedule && time.atZone(beijing).toInstant() <= Instant.now()) {
            statusBanner = "请选择未来的北京时间"
            statusBannerTone = IgngTone.WARNING
            return
        }

        busy = true
        saveStatus = CloudSaveStatus.CLOUD_SAVING
        if (!silent) statusBanner = null
        scope.launch {
            try {
                if (currentPostId == null) {
                    when (
                        val created = container.creatorRepository.createPost(
                            CreateCreatorPostRequest(
                                categoryId = catId,
                                title = cleanTitle,
                                content = finalContent,
                                summary = summary.trim().ifBlank { null },
                                tags = tags,
                                format = format,
                                visibility = visibility,
                                authorLimited = authorLimited,
                                columnId = selectedColumnId,
                                saveAsDraft = true,
                            ),
                        )
                    ) {
                        is ApiResult.Success -> {
                            currentPostId = created.data.id
                            version = created.data.workspaceVersion
                        }
                        is ApiResult.Failure -> {
                            saveStatus = CloudSaveStatus.SAVE_ERROR
                            if (!silent) {
                                statusBanner = created.error.message
                                statusBannerTone = IgngTone.DANGER
                            }
                            return@launch
                        }
                    }
                }
                val pid = currentPostId ?: return@launch
                when (
                    val upd = container.creatorRepository.updatePost(
                        pid,
                        UpdateCreatorPostRequest(
                            expectedVersion = version,
                            title = cleanTitle,
                            content = finalContent,
                            summary = summary.trim(),
                            tags = tags,
                            format = format,
                            categoryId = if (owner) catId else null,
                            columnId = if (owner) selectedColumnId.orEmpty() else null,
                            visibility = if (owner) visibility else null,
                            authorLimited = if (owner) authorLimited else null,
                            coverMediaId = if (owner) cover else null,
                            copyright = if (owner) copyright else null,
                            commentsEnabled = if (owner) commentsEnabled else null,
                        ),
                    )
                ) {
                    is ApiResult.Success -> {
                        version = upd.data.workspaceVersion
                    }
                    is ApiResult.Failure -> {
                        if (upd.error.errorCode == "bbs.post_invalid_state" || upd.error.httpStatus == 409) {
                            autoSavePaused = true
                            saveStatus = CloudSaveStatus.CONFLICT
                            showPublishSheet = false
                            val fresh = container.creatorRepository.getPostDetail(pid)
                            if (fresh is ApiResult.Success) {
                                cloudConflict = fresh.data
                            } else {
                                statusBanner = upd.error.message
                                statusBannerTone = IgngTone.DANGER
                            }
                        } else {
                            saveStatus = CloudSaveStatus.SAVE_ERROR
                            if (!silent) {
                                statusBanner = upd.error.message
                                statusBannerTone = IgngTone.DANGER
                            }
                        }
                        return@launch
                    }
                }

                if (!saveAsDraft) {
                    val request = ArticleAction(
                        action = if (schedule) "schedule" else "submit",
                        expectedVersion = version ?: return@launch,
                        replaceVersion = planVersion,
                        scheduledAt = if (schedule) time.asUtc() else null,
                        authorLimited = if (owner) authorLimited else null,
                        allowLateRelease = if (schedule) allowLateRelease else null,
                        requestSummary = requestSummary && !authorLimited && visibility != "private",
                        requestTags = requestTags && !authorLimited && visibility != "private",
                    )
                    when (val sent = container.creatorRepository.articleAction(pid, request)) {
                        is ApiResult.Success -> {
                            version = sent.data.workspaceVersion
                            planVersion = sent.data.scheduleVersion
                            val sig = currentDocSignature(t = cleanTitle, c = finalContent)
                            baselineSignature = sig
                            cloudBaselineSignature = sig
                            saveStatus = CloudSaveStatus.CLOUD_SAVED
                            lastCloudSavedLabel = LocalTime.now().format(AUTO_SAVED_FMT)
                            container.settingsRepository.clearEditorDraft(draftKey)
                            showPublishSheet = false
                            statusBanner = if (schedule) {
                                "已安排定时发布 · ${planText(time.asUtc())}"
                            } else {
                                sent.data.publicationLabel
                            }
                            statusBannerTone = IgngTone.SUCCESS
                            if (!schedule && (sent.data.publicationState in setOf("LIVE", "LIMITED") || sent.data.provisional)) {
                                onPublished(pid)
                            }
                        }
                        is ApiResult.Failure -> {
                            saveStatus = CloudSaveStatus.SAVE_ERROR
                            statusBanner = "已保存草稿，提交失败：${sent.error.message}"
                            statusBannerTone = IgngTone.DANGER
                            return@launch
                        }
                    }
                } else {
                    val sig = currentDocSignature(t = cleanTitle, c = finalContent)
                    baselineSignature = sig
                    cloudBaselineSignature = sig
                    saveStatus = CloudSaveStatus.CLOUD_SAVED
                    lastCloudSavedLabel = LocalTime.now().format(AUTO_SAVED_FMT)
                    container.settingsRepository.clearEditorDraft(draftKey)
                    showPublishSheet = false
                    if (!silent) {
                        statusBanner = if (planVersion == null) "草稿已保存到云端" else "草稿已保存，定时版本未改变"
                        statusBannerTone = IgngTone.ACCENT
                    }
                    if (exitAfterSave) {
                        onBack()
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    fun flushAndRun(action: (String, String) -> Unit) {
        if (surfaceMode == EditorSurfaceMode.WYSIWYG && editorInitialized) {
            controller.flushDocument { snap ->
                if (snap != null) {
                    title = snap.title
                    content = snap.content
                    plainLength = snap.plainLength
                    action(snap.title, snap.content)
                } else {
                    action(title, content)
                }
            }
        } else {
            action(title, content)
        }
    }

    // Local draft auto-save (2s debounce)
    LaunchedEffect(currentSignature, loading) {
        if (loading || !editorInitialized) return@LaunchedEffect
        if (currentSignature == baselineSignature) return@LaunchedEffect
        saveStatus = CloudSaveStatus.LOCAL_DIRTY
        delay(2000L)
        container.settingsRepository.saveEditorDraft(
            key = draftKey,
            draft = LocalEditorDraft(
                workspaceVersion = version,
                commentsEnabled = commentsEnabled,
                coverMediaId = cover,
                copyright = copyright,
                postId = currentPostId,
                title = title,
                content = content,
                summary = summary,
                tags = parseTagsCsv(tagsInput),
                categoryId = selectedCategoryId,
                columnId = selectedColumnId,
                visibility = visibility,
                authorLimited = authorLimited,
                privateUploads = privateUploads,
                limitedUploads = limitedUploads,
                allowLateRelease = allowLateRelease,
                format = format,
            ),
        )
        if (saveStatus == CloudSaveStatus.LOCAL_DIRTY) {
            saveStatus = CloudSaveStatus.LOCAL_SAVED
        }
    }

    // Cloud auto-save for existing articles (15s quiet window, paused on conflict)
    LaunchedEffect(currentSignature, currentPostId, autoSavePaused, loading, pendingUploads.size) {
        if (loading || !editorInitialized || autoSavePaused) return@LaunchedEffect
        if (currentPostId == null) return@LaunchedEffect
        if (pendingUploads.isNotEmpty()) return@LaunchedEffect
        if (!hasCloudUnsavedChanges) return@LaunchedEffect
        if (title.isBlank() || content.isBlank()) return@LaunchedEffect
        delay(15_000L)
        if (!busy && !autoSavePaused && pendingUploads.isEmpty()) {
            flushAndRun { t, c ->
                executeCloudSaveOrPublish(
                    saveAsDraft = true,
                    silent = true,
                    overrideTitle = t,
                    overrideContent = c,
                )
            }
        }
    }

    fun requestLeaveEditor() {
        if (accessoryPanel != EditorAccessoryPanel.NONE) {
            accessoryPanel = EditorAccessoryPanel.NONE
            return
        }
        flushAndRun { t, c ->
            val sig = currentDocSignature(t = t, c = c)
            val dirty = !loading && sig != baselineSignature &&
                (currentPostId != null || t.isNotBlank() || c.isNotBlank())
            if (dirty) {
                showExitConfirm = true
            } else {
                onBack()
            }
        }
    }

    BackHandler(enabled = !showPublishSheet && !showSettingsSheet && !showMoreSheet && !showVersionsSheet) {
        requestLeaveEditor()
    }

    fun switchSurfaceMode(target: EditorSurfaceMode) {
        if (target == surfaceMode) return
        accessoryPanel = EditorAccessoryPanel.NONE
        if (surfaceMode == EditorSurfaceMode.WYSIWYG) {
            flushAndRun { _, c ->
                controller.hideSoftKeyboard(context)
                content = c
                surfaceMode = target
            }
        } else {
            if (target == EditorSurfaceMode.WYSIWYG) {
                // A new WebView needs its own ready signal and init, even for the same document.
                webReady = false
                editorInitialized = false
            }
            surfaceMode = target
        }
    }

    fun openVersionsSheet() {
        val pid = currentPostId ?: return
        showVersionsSheet = true
        versionsLoading = true
        versionsError = null
        scope.launch {
            when (val r = container.creatorRepository.listVersions(pid)) {
                is ApiResult.Success -> versionsList = r.data.data
                is ApiResult.Failure -> versionsError = r.error.message
            }
            versionsLoading = false
        }
    }

    // Subtitle reflecting save/upload state
    val topBarSubtitle = when {
        pendingUploads.values.any { !it.failed } -> "图片上传中 (${pendingUploads.values.count { !it.failed }})…"
        pendingUploads.values.any { it.failed } -> "有图片上传失败"
        saveStatus == CloudSaveStatus.CLOUD_SAVING -> "正在保存到云端…"
        saveStatus == CloudSaveStatus.CONFLICT -> "存在云端版本冲突"
        saveStatus == CloudSaveStatus.SAVE_ERROR -> "云端保存失败 · 已本地暂存"
        saveStatus == CloudSaveStatus.CLOUD_SAVED && lastCloudSavedLabel != null -> "已保存 $lastCloudSavedLabel"
        saveStatus == CloudSaveStatus.LOCAL_SAVED -> "已本地暂存"
        hasDirtyChanges -> "编辑中（未同步云端）"
        currentPostId == null -> "新草稿"
        else -> "草稿"
    }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    val window = LocalIgngWindow.current
    val canPreview = window.height >= 480.dp && window.contentWidth >= 520.dp + window.gap + 440.dp &&
        window.fontScale < 2f && surfaceMode != EditorSurfaceMode.PREVIEW
    var previewOpen by session.previewOpen
    val split = canPreview && previewOpen
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        var previewText by remember { mutableStateOf(content) }
        LaunchedEffect(content) {
            delay(300L)
            previewText = content
        }
        val doc = remember(previewText, format, currentPostId, mediaUrlsMap, mediaMetaMap) {
            val visibleMedia = mediaUrlsMap.filterKeys { mediaMetaMap[it]?.needsConfirmation() != true }
            MarkdownParser.parse(
                source = previewText,
                format = format,
                resolveUrl = { raw ->
                    container.endpoints.resolvePostMediaUrl(raw, currentPostId, visibleMedia)
                },
                resolveImageAspectRatio = { raw, resolved ->
                    container.endpoints.resolvePostMediaAspectRatio(raw, mediaMetaMap)
                        ?: container.endpoints.resolvePostMediaAspectRatio(resolved, mediaMetaMap)
                },
            )
        }
        LazyColumn(
            modifier = modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = title.ifBlank { "（未填写标题）" },
                    style = IgngTheme.type.pageTitle.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = metaStripText,
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
                Spacer(Modifier.height(10.dp))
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

    EditorPanes(split, preview) {
        // Slim Quiet Craft TopBar (52dp feel, no second mode-switcher row)
        IgngTopBar(
            title = if (currentPostId == null) "写文章" else "编辑文章",
            subtitle = topBarSubtitle,
            onBack = ::requestLeaveEditor,
            actions = {
                when (surfaceMode) {
                    EditorSurfaceMode.WYSIWYG -> {
                        IconButton(
                            onClick = {
                                if (canPreview) previewOpen = !previewOpen
                                else switchSurfaceMode(EditorSurfaceMode.PREVIEW)
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = if (split) "关闭预览" else "阅读预览",
                                tint = colors.textPrimary,
                            )
                        }
                    }
                    EditorSurfaceMode.SOURCE -> {
                        IgngTagChip(
                            text = "返回画布",
                            tone = IgngTone.ACCENT,
                            onClick = { switchSurfaceMode(EditorSurfaceMode.WYSIWYG) },
                        )
                    }
                    EditorSurfaceMode.PREVIEW -> {
                        IgngButton(
                            text = "继续编辑",
                            icon = Icons.Rounded.Edit,
                            style = IgngButtonStyle.Secondary,
                            compact = true,
                            onClick = { switchSurfaceMode(EditorSurfaceMode.WYSIWYG) },
                        )
                    }
                }
                IconButton(onClick = { showMoreSheet = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "更多选项",
                        tint = colors.textPrimary,
                    )
                }
                IgngButton(
                    text = when {
                        busy -> "提交中"
                        planVersion != null -> "更新定时"
                        else -> "发布"
                    },
                    compact = true,
                    enabled = !busy && canPublish && !loading,
                    onClick = {
                        flushAndRun { _, _ ->
                            showPublishSheet = true
                        }
                    },
                )
                Spacer(Modifier.width(4.dp))
            },
        )

        HorizontalDivider(thickness = IgngStroke.hairline, color = colors.line)

        if (loading) {
            IgngLoadingCenter(loading = true)
            return@EditorPanes
        }

        recoverableDraft?.let { saved ->
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                IgngInfoBanner(
                    title = "发现未同步的本机草稿",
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
                        saved.authorLimited?.let { authorLimited = it }
                        privateUploads = saved.privateUploads
                        limitedUploads = saved.limitedUploads
                        saved.allowLateRelease?.let { allowLateRelease = it }
                        title = saved.title
                        content = saved.content
                        plainLength = saved.content.length
                        summary = saved.summary
                        tagsInput = saved.tags.joinToString(", ")
                        format = saved.format
                        controller.setDocument(
                            EditorSetDocPayload(
                                format = format,
                                title = title,
                                content = content,
                                readOnly = false,
                            ),
                        )
                        recoverableDraft = null
                    },
                )
            }
        }

        val warnings = remember(content, mediaMetaMap) {
            mediaMetaMap.filter { (id, info) -> info.needsConfirmation() && content.contains(id) }
        }
        if (warnings.isNotEmpty()) {
            var showImageWarnings by remember { mutableStateOf(false) }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                IgngSecondaryButton(text = "部分插图限制查看", onClick = { showImageWarnings = true })
                DropdownMenu(expanded = showImageWarnings, onDismissRequest = { showImageWarnings = false }) {
                    warnings.keys.forEach { id ->
                        DropdownMenuItem(
                            text = { Text("确认查看受限图片 · " + id.takeLast(6)) },
                            onClick = { showImageWarnings = false; confirmPreview(id) },
                        )
                    }
                }
            }
        }

        statusBanner?.let { msg ->
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                IgngInfoBanner(
                    title = "提示",
                    message = msg,
                    tone = statusBannerTone,
                    actionLabel = if (saveStatus == CloudSaveStatus.SAVE_ERROR) "重试保存" else "知道了",
                    onAction = {
                        if (saveStatus == CloudSaveStatus.SAVE_ERROR) {
                            flushAndRun { t, c ->
                                executeCloudSaveOrPublish(saveAsDraft = true, overrideTitle = t, overrideContent = c)
                            }
                        } else {
                            statusBanner = null
                        }
                    },
                )
            }
        }

        when (surfaceMode) {
            EditorSurfaceMode.WYSIWYG -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    TiptapEditorWebCanvas(
                        controller = controller,
                        requestInterceptor = requestInterceptor,
                        colors = colors,
                        onReady = { webReady = true },
                        onDocumentChanged = { snap ->
                            title = snap.title
                            content = snap.content
                            plainLength = snap.plainLength
                        },
                        onSelectionState = { next ->
                            selectionState = next
                            if (next.focusTarget == "body" || next.focusTarget == "title") {
                                if (imeVisible) accessoryPanel = EditorAccessoryPanel.NONE
                            }
                        },
                        onMetaStripClick = {
                            controller.hideSoftKeyboard(context)
                            accessoryPanel = EditorAccessoryPanel.NONE
                            showSettingsSheet = true
                        },
                        onImageTap = { payload ->
                            controller.hideSoftKeyboard(context)
                            accessoryPanel = EditorAccessoryPanel.NONE
                            tappedImage = payload
                        },
                        onVideoTap = { payload ->
                            controller.hideSoftKeyboard(context)
                            accessoryPanel = EditorAccessoryPanel.NONE
                            editingVideo = payload
                            showVideoDialog = true
                        },
                        onCodeLangTap = { payload ->
                            controller.hideSoftKeyboard(context)
                            accessoryPanel = EditorAccessoryPanel.NONE
                            tappedCodeLang = payload
                        },
                        onCanvasTap = {
                            if (accessoryPanel != EditorAccessoryPanel.NONE) {
                                accessoryPanel = EditorAccessoryPanel.NONE
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                EditorAccessoryDock(
                    selection = selectionState,
                    activePanel = accessoryPanel,
                    uploadingCount = pendingUploads.values.count { !it.failed },
                    onTogglePanel = { next ->
                        if (next != EditorAccessoryPanel.NONE) {
                            controller.hideSoftKeyboard(context)
                        } else {
                            controller.showSoftKeyboard(context)
                        }
                        accessoryPanel = next
                    },
                    onPickImages = {
                        accessoryPanel = EditorAccessoryPanel.NONE
                        multiImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onExec = { cmd -> controller.exec(cmd) },
                    onOpenLinkDialog = {
                        accessoryPanel = EditorAccessoryPanel.NONE
                        showLinkDialog = true
                    },
                    onOpenTablePrompt = {
                        accessoryPanel = EditorAccessoryPanel.NONE
                        showTableDialog = true
                    },
                    onOpenVideoDialog = {
                        accessoryPanel = EditorAccessoryPanel.NONE
                        editingVideo = null
                        showVideoDialog = true
                    },
                    onHideKeyboard = {
                        accessoryPanel = EditorAccessoryPanel.NONE
                        controller.hideSoftKeyboard(context)
                    },
                )
            }

            EditorSurfaceMode.SOURCE -> {
                val undoStack = remember { mutableStateListOf<String>() }
                val redoStack = remember { mutableStateListOf<String>() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (format.equals("html", ignoreCase = true)) "HTML 源码模式" else "Markdown 源码模式",
                            style = IgngTheme.type.sectionLabel,
                            color = colors.textSecondary,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = undoStack.isNotEmpty(),
                                onClick = {
                                    if (undoStack.isNotEmpty()) {
                                        redoStack.add(content)
                                        content = undoStack.removeAt(undoStack.lastIndex)
                                        plainLength = content.length
                                    }
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "撤销源码修改", tint = colors.textPrimary)
                            }
                            IconButton(
                                enabled = redoStack.isNotEmpty(),
                                onClick = {
                                    if (redoStack.isNotEmpty()) {
                                        undoStack.add(content)
                                        content = redoStack.removeAt(redoStack.lastIndex)
                                        plainLength = content.length
                                    }
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "重做源码修改", tint = colors.textPrimary)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.replace("\n", " ") },
                        label = { Text("文章标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { next ->
                            if (next != content) {
                                if (undoStack.size >= 40) undoStack.removeAt(0)
                                undoStack.add(content)
                                redoStack.clear()
                                content = next
                                plainLength = next.length
                            }
                        },
                        label = { Text(if (format.equals("html", ignoreCase = true)) "HTML 源码" else "Markdown 源码") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp),
                    )
                }
            }

            EditorSurfaceMode.PREVIEW -> {
                preview(Modifier.weight(1f))
            }
        }
    }

    // ---- Dialogs & Sheets ----

    if (showLinkDialog) {
        val clipboardUrl = remember {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                extractFirstHttpUrlFromText(clip)
            }.getOrNull()
        }
        LinkEditorDialog(
            initialText = selectionState.selectedText,
            initialHref = selectionState.linkHref,
            clipboardUrl = clipboardUrl,
            isExistingLink = selectionState.isLink,
            onConfirm = { href, text ->
                controller.setLink(href = href, text = text)
                showLinkDialog = false
            },
            onRemoveLink = {
                controller.exec("unsetLink")
                showLinkDialog = false
            },
            onDismiss = { showLinkDialog = false },
        )
    }

    if (showTableDialog) {
        TableSizeDialog(
            onConfirm = { r, c ->
                controller.insertTable(rows = r, cols = c)
                showTableDialog = false
            },
            onDismiss = { showTableDialog = false },
        )
    }

    if (showVideoDialog) {
        val editing = editingVideo
        VideoEmbedDialog(
            initialSrc = editing?.src.orEmpty(),
            initialTitle = editing?.title.orEmpty(),
            isEditing = editing != null,
            onConfirm = { src, vidTitle ->
                if (editing != null && editing.pos >= 0) {
                    controller.updateVideoAt(pos = editing.pos, src = src, title = vidTitle)
                } else {
                    controller.insertVideo(src = src, title = vidTitle)
                }
                editingVideo = null
                showVideoDialog = false
            },
            onDelete = if (editing != null && editing.pos >= 0) {
                {
                    controller.deleteNodeAt(editing.pos)
                    editingVideo = null
                    showVideoDialog = false
                }
            } else null,
            onDismiss = {
                editingVideo = null
                showVideoDialog = false
            },
        )
    }

    tappedImage?.let { imgPayload ->
        val pending = imgPayload.uploadId.takeIf { it.isNotBlank() }?.let { pendingUploads[it] }
        ImageNodeSheet(
            payload = imgPayload,
            pendingUpload = pending,
            onSaveMeta = { alt, align ->
                if (imgPayload.pos >= 0) {
                    controller.updateImageAt(pos = imgPayload.pos, alt = alt, align = align)
                }
                tappedImage = null
            },
            onReplaceImage = {
                val pos = imgPayload.pos
                tappedImage = null
                if (pos >= 0) {
                    replacingImagePos = pos
                    replaceImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            },
            onRetryUpload = {
                tappedImage = null
                if (pending != null) {
                    uploadMediaToImageNode(pending)
                }
            },
            onDelete = {
                if (imgPayload.uploadId.isNotBlank()) {
                    controller.removeFailedUpload(imgPayload.uploadId)
                    requestInterceptor.unregisterLocalPreview(imgPayload.uploadId)
                    pendingUploads = pendingUploads - imgPayload.uploadId
                } else if (imgPayload.pos >= 0) {
                    controller.deleteNodeAt(imgPayload.pos)
                }
                tappedImage = null
            },
            onDismiss = { tappedImage = null },
        )
    }

    tappedCodeLang?.let { codePayload ->
        CodeLanguageSheet(
            initialLanguage = codePayload.language,
            onSelect = { lang ->
                controller.setCodeLanguageAt(pos = codePayload.pos, language = lang)
                tappedCodeLang = null
            },
            onDeleteBlock = {
                if (codePayload.pos >= 0) {
                    controller.deleteNodeAt(codePayload.pos)
                }
                tappedCodeLang = null
            },
            onDismiss = { tappedCodeLang = null },
        )
    }

    if (showMoreSheet) {
        EditorMoreMenuSheet(
            format = format,
            titleLength = title.length,
            contentLength = content.length,
            plainLength = plainLength,
            hasExistingPost = currentPostId != null,
            isSourceMode = surfaceMode == EditorSurfaceMode.SOURCE,
            onSaveCloudDraft = {
                flushAndRun { t, c ->
                    executeCloudSaveOrPublish(saveAsDraft = true, overrideTitle = t, overrideContent = c)
                }
            },
            onOpenSettings = { showSettingsSheet = true },
            onToggleSourceMode = {
                switchSurfaceMode(
                    if (surfaceMode == EditorSurfaceMode.SOURCE) EditorSurfaceMode.WYSIWYG
                    else EditorSurfaceMode.SOURCE,
                )
            },
            onOpenVersions = ::openVersionsSheet,
            onDismiss = { showMoreSheet = false },
        )
    }

    if (showSettingsSheet) {
        ArticleSettingsSheet(
            isOwner = owner,
            format = format,
            isExistingPost = currentPostId != null,
            bootstrap = bootstrap,
            myColumns = myColumns,
            selectedCategoryId = selectedCategoryId,
            onSelectCategory = { selectedCategoryId = it },
            selectedColumnId = selectedColumnId,
            onSelectColumn = { selectedColumnId = it },
            visibility = visibility,
            onSelectVisibility = { visibility = it },
            authorLimited = authorLimited,
            onAuthorLimitedChange = { authorLimited = it },
            privateUploads = privateUploads,
            onPrivateUploadsChange = { privateUploads = it },
            limitedUploads = limitedUploads,
            onLimitedUploadsChange = { limitedUploads = it },
            commentsEnabled = commentsEnabled,
            onCommentsEnabledChange = { commentsEnabled = it },
            copyright = copyright,
            onCopyrightChange = { copyright = it },
            coverMediaId = cover,
            coverPreviewUrl = container.endpoints.resolveMediaIdPreviewUrl(cover, mediaUrls = mediaUrlsMap),
            onConfirmCover = cover.removePrefix("med_").takeIf { mediaMetaMap[it]?.needsConfirmation() == true }
                ?.let { id -> { confirmPreview(id) } },
            uploadingCover = uploadingCover,
            onPickCover = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onPickCoverFromLibrary = { showCoverLibraryPicker = true },
            onRemoveCover = { cover = "" },
            tagsInput = tagsInput,
            onTagsInputChange = { tagsInput = it },
            suggestedTags = suggestedTags,
            summary = summary,
            onSummaryChange = { summary = it },
            canPublish = canPublish,
            busy = busy,
            onSaveDraft = {
                showSettingsSheet = false
                flushAndRun { t, c ->
                    executeCloudSaveOrPublish(saveAsDraft = true, overrideTitle = t, overrideContent = c)
                }
            },
            onProceedToPublish = {
                showSettingsSheet = false
                flushAndRun { _, _ ->
                    showPublishSheet = true
                }
            },
            onDismiss = { showSettingsSheet = false },
        )
    }

    if (showPublishSheet) {
        ArticlePublishSheet(
            title = title,
            categoryName = categoryDisplayName,
            tagsInput = tagsInput,
            contentLength = content.length,
            plainLength = plainLength,
            isOwner = owner,
            schedulingEnabled = bootstrap?.articleSchedulingEnabled == true,
            authorLimited = authorLimited,
            onAuthorLimitedChange = { authorLimited = it },
            privateArticle = visibility == "private",
            allowLateRelease = allowLateRelease,
            onAllowLateReleaseChange = { allowLateRelease = it },
            schedule = schedule,
            onScheduleChange = { schedule = it },
            planVersion = planVersion,
            scheduleTime = time,
            onScheduleTimeChange = { time = it },
            requestSummary = requestSummary,
            onRequestSummaryChange = { requestSummary = it },
            requestTags = requestTags,
            onRequestTagsChange = { requestTags = it },
            busy = busy,
            onOpenSettings = {
                showPublishSheet = false
                showSettingsSheet = true
            },
            onSaveDraft = {
                flushAndRun { t, c ->
                    executeCloudSaveOrPublish(saveAsDraft = true, overrideTitle = t, overrideContent = c)
                }
            },
            onSubmitPublish = {
                flushAndRun { t, c ->
                    executeCloudSaveOrPublish(saveAsDraft = false, overrideTitle = t, overrideContent = c)
                }
            },
            onDismiss = { showPublishSheet = false },
        )
    }

    if (showVersionsSheet) {
        EditorVersionsSheet(
            loading = versionsLoading,
            error = versionsError,
            versions = versionsList,
            restoring = restoringVersion,
            onRestore = { rev ->
                val pid = currentPostId ?: return@EditorVersionsSheet
                restoringVersion = true
                scope.launch {
                    when (val r = container.creatorRepository.restoreVersion(pid, rev.revisionNo, version)) {
                        is ApiResult.Success -> {
                            applyCloudLatest(r.data)
                            showVersionsSheet = false
                            statusBanner = "已恢复版本 v${rev.revisionNo} 到当前草稿"
                            statusBannerTone = IgngTone.ACCENT
                        }
                        is ApiResult.Failure -> {
                            versionsError = r.error.message
                        }
                    }
                    restoringVersion = false
                }
            },
            onDismiss = { showVersionsSheet = false },
        )
    }

    cloudConflict?.let { latest ->
        EditorConflictDialog(
            cloud = latest,
            localTitle = title,
            localContent = content,
            onCopyLocal = {
                copyTextToClipboard(context, title.ifBlank { "文章备份" }, "$title\n\n$content")
                statusBanner = "已复制本机标题与正文到剪贴板"
                statusBannerTone = IgngTone.ACCENT
            },
            onUseCloud = {
                applyCloudLatest(latest)
                cloudConflict = null
                statusBanner = "已采用云端最新版本"
                statusBannerTone = IgngTone.ACCENT
            },
            onKeepLocalOverwrite = {
                version = latest.workspaceVersion
                planVersion = latest.scheduleVersion
                cloudConflict = null
                autoSavePaused = false
                flushAndRun { t, c ->
                    executeCloudSaveOrPublish(saveAsDraft = true, overrideTitle = t, overrideContent = c)
                }
            },
            onDismiss = { cloudConflict = null },
        )
    }

    if (showCoverLibraryPicker) {
        CreatorMediaPickerSheet(
            container = container,
            selectedMediaId = cover,
            onSelect = { file ->
                registerUpload(file)
                cover = file.id
                showCoverLibraryPicker = false
                statusBanner = "已从媒体库选定封面"
                statusBannerTone = IgngTone.ACCENT
            },
            onDismiss = { showCoverLibraryPicker = false },
        )
    }

    if (showExitConfirm) {
        IgngDetailSheet(
            onDismiss = { showExitConfirm = false },
            title = "有尚未保存到云端的改动",
            subtitle = "可先保存草稿到云端再离开，或仅在本机暂存后返回",
            scrollable = false,
            footer = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IgngPrimaryButton(
                        text = "保存云端草稿并离开",
                        icon = Icons.Rounded.Save,
                        enabled = !busy,
                        loading = busy,
                        onClick = {
                            showExitConfirm = false
                            flushAndRun { t, c ->
                                executeCloudSaveOrPublish(
                                    saveAsDraft = true,
                                    exitAfterSave = true,
                                    overrideTitle = t,
                                    overrideContent = c,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IgngSecondaryButton(
                            text = "继续编辑",
                            onClick = { showExitConfirm = false },
                            modifier = Modifier.weight(1f),
                        )
                        IgngButton(
                            text = "直接离开",
                            style = IgngButtonStyle.Danger,
                            onClick = {
                                showExitConfirm = false
                                onBack()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            },
        ) {}
    }
}

@Composable
private fun EditorPanes(
    split: Boolean,
    preview: @Composable (Modifier) -> Unit,
    editor: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val window = LocalIgngWindow.current
    val spacing = if (split) window.gap else 0.dp
    val maxWidth = IgngContentWidths.Editor + if (split) spacing + IgngContentWidths.Reading else 0.dp
    Row(
        modifier = Modifier.fillMaxSize().background(IgngTheme.colors.canvas)
            .padding(horizontal = if (split) window.margin else 0.dp)
            .igngContentWidth(maxWidth).statusBarsPadding().imePadding(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        // Keep the editable surface at the same composition site when the preview disappears.
        Column(modifier = Modifier.weight(1f).fillMaxSize(), content = editor)
        if (split) {
            val width = ((window.contentWidth - spacing) * 0.46f).coerceIn(440.dp, IgngContentWidths.Reading)
            preview(Modifier.width(width).fillMaxSize())
        }
    }
}
