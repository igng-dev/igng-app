package net.igng.bbs.feature.creator

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.core.designsystem.IgngColors
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URLConnection
import java.util.concurrent.ConcurrentHashMap

internal const val EDITOR_LOCAL_HOST = "bbs-editor.local"
internal const val EDITOR_INDEX_URL = "https://$EDITOR_LOCAL_HOST/index.html"
internal const val MAX_ARTICLE_TITLE_LENGTH = 500
internal const val MAX_ARTICLE_CONTENT_LENGTH = 100_000

internal val EditorJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class EditorSelectionState(
    val focusTarget: String = "none",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val headingLevel: Int = 0,
    val isParagraph: Boolean = true,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrike: Boolean = false,
    val isCode: Boolean = false,
    val isHighlight: Boolean = false,
    val isSubscript: Boolean = false,
    val isSuperscript: Boolean = false,
    val isLink: Boolean = false,
    val linkHref: String = "",
    val selectedText: String = "",
    val isBulletList: Boolean = false,
    val isOrderedList: Boolean = false,
    val isTaskList: Boolean = false,
    val isBlockquote: Boolean = false,
    val isCodeBlock: Boolean = false,
    val codeLanguage: String = "",
    val isTable: Boolean = false,
    val textAlign: String = "left",
)

@Serializable
data class EditorDocumentSnapshot(
    val title: String = "",
    val content: String = "",
    val contentLength: Int = 0,
    val plainLength: Int = 0,
    val seq: Long = 0L,
)

@Serializable
data class EditorThemePayload(
    val isDark: Boolean,
    val canvas: String,
    val tile: String,
    val tileSoft: String,
    val line: String,
    val lineStrong: String,
    val textPrimary: String,
    val textSecondary: String,
    val textMuted: String,
    val accent: String,
    val accentSoft: String,
    val codeBackground: String,
    val quoteBar: String,
    val danger: String,
)

@Serializable
data class EditorInitPayload(
    val format: String = "markdown",
    val title: String = "",
    val content: String = "",
    val readOnly: Boolean = false,
    val metaSummary: String = "",
    val theme: EditorThemePayload,
)

@Serializable
data class EditorSetDocPayload(
    val format: String = "markdown",
    val title: String = "",
    val content: String = "",
    val readOnly: Boolean = false,
)

@Serializable
data class TappedImagePayload(
    val pos: Int = -1,
    val src: String = "",
    val alt: String = "",
    val align: String = "center",
    val uploadId: String = "",
    val uploadFailed: Boolean = false,
)

@Serializable
data class TappedVideoPayload(
    val pos: Int = -1,
    val src: String = "",
    val title: String = "",
)

@Serializable
data class TappedCodeLangPayload(
    val pos: Int = -1,
    val language: String = "",
)

internal data class PendingImageUpload(
    val uploadId: String,
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray,
    val privateFile: Boolean,
    val authorLimited: Boolean,
    val failed: Boolean = false,
    val errorMessage: String? = null,
)

internal enum class CloudSaveStatus {
    CLEAN,
    LOCAL_DIRTY,
    LOCAL_SAVED,
    CLOUD_SAVING,
    CLOUD_SAVED,
    SAVE_ERROR,
    CONFLICT,
}

internal enum class EditorAccessoryPanel {
    NONE,
    STYLE,
    INSERT,
}

internal fun IgngColors.toEditorThemePayload(): EditorThemePayload = EditorThemePayload(
    isDark = isDark,
    canvas = canvas.toCssRgba(),
    tile = tile.toCssRgba(),
    tileSoft = tileSoft.toCssRgba(),
    line = line.toCssRgba(),
    lineStrong = lineStrong.toCssRgba(),
    textPrimary = textPrimary.toCssRgba(),
    textSecondary = textSecondary.toCssRgba(),
    textMuted = textMuted.toCssRgba(),
    accent = accent.toCssRgba(),
    accentSoft = accentSoft.toCssRgba(),
    codeBackground = codeBackground.toCssRgba(),
    quoteBar = quoteBar.toCssRgba(),
    danger = danger.toCssRgba(),
)

internal fun Color.toCssRgba(): String {
    val argb = toArgb()
    val a = ((argb ushr 24) and 0xFF) / 255.0
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    return if (a >= 0.999) {
        String.format(java.util.Locale.US, "#%02x%02x%02x", r, g, b)
    } else {
        String.format(java.util.Locale.US, "rgba(%d, %d, %d, %.3f)", r, g, b, a)
    }
}

/**
 * Normalizes a snapshot comparison key so trivial trailing whitespace/newline differences in
 * Markdown round-trips do not trigger spurious unsaved-exit prompts on unchanged existing articles.
 */
internal fun normalizeEditorCompareText(raw: String): String =
    raw.replace("\r\n", "\n").trimEnd()

internal fun computeArticleMetaLine(
    categoryName: String?,
    columnName: String?,
    visibility: String,
    format: String,
): String {
    val visLabel = when (visibility) {
        "followers" -> "仅粉丝"
        "following" -> "仅关注"
        "private" -> "私密"
        else -> "公开"
    }
    val fmtLabel = if (format.equals("html", ignoreCase = true)) "HTML" else "Markdown"
    return buildList {
        categoryName?.takeIf { it.isNotBlank() }?.let { add(it) }
        add(visLabel)
        columnName?.takeIf { it.isNotBlank() }?.let { add("专栏: $it") }
        add(fmtLabel)
    }.joinToString(" · ")
}

internal fun sanitizeHttpUrlOrNull(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val parsed = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    if (parsed.host.isNullOrBlank()) return null
    return trimmed
}

internal fun extractFirstHttpUrlFromText(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    return sanitizeHttpUrlOrNull(trimmed)
}

/**
 * Offline local asset & authenticated media proxy for the WebView editor.
 * Ensures the WebView origin (`https://bbs-editor.local`) only serves bundled assets, local
 * upload previews, and remote images proxied safely through `container.httpClient.mediaOkHttpClient`
 * (never exposing Bearer tokens or cookies to WebView JS or arbitrary third-party hosts).
 */
internal class BbsEditorRequestInterceptor(
    private val context: Context,
    private val container: BbsAppContainer,
    private val postIdProvider: () -> String?,
    private val mediaUrlsProvider: () -> Map<String, String>,
) {
    private val localPreviewUploads = ConcurrentHashMap<String, Pair<String, ByteArray>>()

    fun registerLocalPreview(uploadId: String, mimeType: String, bytes: ByteArray) {
        localPreviewUploads[uploadId] = mimeType to bytes
    }

    fun unregisterLocalPreview(uploadId: String) {
        localPreviewUploads.remove(uploadId)
    }

    fun intercept(request: WebResourceRequest?): WebResourceResponse? {
        val uri = request?.url ?: return emptyResponse(404)
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            !uri.host.equals(EDITOR_LOCAL_HOST, ignoreCase = true)
        ) {
            // Strictly block all direct network requests initiated by the WebView page.
            return emptyResponse(403)
        }

        val path = uri.path.orEmpty()
        return when {
            path == "/" || path == "/index.html" -> serveAsset("bbs_editor/index.html", "text/html")
            path == "/editor.css" -> serveAsset("bbs_editor/editor.css", "text/css")
            path == "/editor.js" -> serveAsset("bbs_editor/editor.js", "application/javascript")
            path.startsWith("/local-preview/") -> {
                val id = path.removePrefix("/local-preview/").substringBefore('/')
                val entry = localPreviewUploads[id] ?: return emptyResponse(404)
                WebResourceResponse(
                    entry.first,
                    null,
                    200,
                    "OK",
                    mapOf("Cache-Control" to "no-store"),
                    ByteArrayInputStream(entry.second),
                )
            }
            path == "/media" -> {
                val rawSrc = uri.getQueryParameter("src")?.trim().orEmpty()
                if (rawSrc.isEmpty()) return emptyResponse(400)
                proxyMedia(rawSrc)
            }
            else -> emptyResponse(404)
        }
    }

    private fun serveAsset(assetPath: String, mime: String): WebResourceResponse {
        val stream: InputStream = runCatching { context.assets.open(assetPath) }.getOrNull()
            ?: return emptyResponse(404)
        return WebResourceResponse(
            mime,
            "UTF-8",
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            stream,
        )
    }

    private fun proxyMedia(rawSrc: String): WebResourceResponse {
        val resolved = container.endpoints.resolvePostMediaUrl(
            rawUrl = rawSrc,
            postId = postIdProvider(),
            mediaUrls = mediaUrlsProvider(),
        )
        if (!resolved.startsWith("https://", ignoreCase = true) &&
            !resolved.startsWith("http://", ignoreCase = true)
        ) {
            return emptyResponse(400)
        }

        return runCatching {
            val req = Request.Builder().url(resolved).get().build()
            val response = container.httpClient.mediaOkHttpClient.newCall(req).execute()
            val code = response.code
            if (!response.isSuccessful) {
                response.close()
                return emptyResponse(code.coerceIn(400, 599))
            }
            val body = response.body
            if (body == null) {
                response.close()
                return emptyResponse(502)
            }
            val contentType = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: URLConnection.guessContentTypeFromName(resolved)
                ?: "image/jpeg"
            val bytes = body.bytes()
            response.close()
            WebResourceResponse(
                contentType,
                null,
                200,
                "OK",
                mapOf("Cache-Control" to "private, no-store"),
                ByteArrayInputStream(bytes),
            )
        }.getOrElse {
            emptyResponse(502)
        }
    }

    private fun emptyResponse(code: Int): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        code,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )
}

internal fun parseTagsCsv(raw: String): List<String> =
    raw.split(',', '，', '、')
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }
        .distinct()

internal fun CreatorPostDetailDto.effectiveCopyright(): String =
    (if (draft?.categoryId != null) draft?.copyright else copyright).orEmpty()

internal fun CreatorPostDetailDto.effectiveCoverMediaId(): String =
    (if (draft?.categoryId != null) draft?.coverMediaId else coverMediaId).orEmpty()
