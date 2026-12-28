package net.igng.bbs.feature.creator

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.igng.core.designsystem.IgngColors

/**
 * Bidirectional Kotlin <-> Tiptap WebView controller.
 */
@Stable
internal class TiptapEditorController(
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    internal var webView: WebView? = null
    internal var pageLoaded: Boolean by mutableStateOf(false)
    internal var bridgeReady: Boolean by mutableStateOf(false)
    private var pendingInitJson: String? = null
    private val queuedCommands = ArrayDeque<String>()

    fun attachWebView(view: WebView) {
        webView = view
    }

    fun detachWebView() {
        webView = null
        pageLoaded = false
        bridgeReady = false
    }

    fun initializeDocument(payload: EditorInitPayload) {
        val json = EditorJson.encodeToString(EditorInitPayload.serializer(), payload)
        if (!pageLoaded || !bridgeReady) {
            pendingInitJson = json
            return
        }
        evaluateJs("window.IgngEditor && window.IgngEditor.init(${quoteJsArg(json)});")
    }

    internal fun onBridgeReadySignal() {
        mainHandler.post {
            bridgeReady = true
            flushPendingWork()
        }
    }

    internal fun onPageFinishedSignal() {
        mainHandler.post {
            pageLoaded = true
            flushPendingWork()
        }
    }

    private fun flushPendingWork() {
        if (!pageLoaded || !bridgeReady) return
        pendingInitJson?.let { initJson ->
            pendingInitJson = null
            evaluateJs("window.IgngEditor && window.IgngEditor.init(${quoteJsArg(initJson)});")
        }
        while (queuedCommands.isNotEmpty()) {
            val script = queuedCommands.removeFirst()
            evaluateJs(script)
        }
    }

    fun setDocument(payload: EditorSetDocPayload) {
        val json = EditorJson.encodeToString(EditorSetDocPayload.serializer(), payload)
        runOrQueue("window.IgngEditor && window.IgngEditor.setDocument(${quoteJsArg(json)});")
    }

    fun setMetaSummary(summary: String) {
        runOrQueue("window.IgngEditor && window.IgngEditor.setMetaSummary(${quoteJsArg(summary)});")
    }

    fun setTheme(colors: IgngColors) {
        val json = EditorJson.encodeToString(EditorThemePayload.serializer(), colors.toEditorThemePayload())
        runOrQueue("window.IgngEditor && window.IgngEditor.setTheme(${quoteJsArg(json)});")
    }

    fun exec(command: String, payload: JsonObject? = null) {
        val cmdArg = quoteJsArg(command)
        val script = if (payload != null) {
            "window.IgngEditor && window.IgngEditor.exec($cmdArg, ${quoteJsArg(payload.toString())});"
        } else {
            "window.IgngEditor && window.IgngEditor.exec($cmdArg);"
        }
        runOrQueue(script)
    }

    fun insertUploadingImage(uploadId: String, alt: String) {
        exec(
            "insertUploadingImage",
            buildJsonObject {
                put("uploadId", uploadId)
                put("alt", alt)
            },
        )
    }

    fun resolveImageUpload(uploadId: String, src: String, alt: String) {
        exec(
            "resolveImageUpload",
            buildJsonObject {
                put("uploadId", uploadId)
                put("src", src)
                put("alt", alt)
            },
        )
    }

    fun failImageUpload(uploadId: String) {
        exec("failImageUpload", buildJsonObject { put("uploadId", uploadId) })
    }

    fun retryImageUpload(uploadId: String) {
        exec("retryImageUpload", buildJsonObject { put("uploadId", uploadId) })
    }

    fun removeFailedUpload(uploadId: String) {
        exec("removeFailedUpload", buildJsonObject { put("uploadId", uploadId) })
    }

    fun updateImageAt(pos: Int, src: String? = null, alt: String? = null, align: String? = null) {
        exec(
            "updateImageAt",
            buildJsonObject {
                put("pos", pos)
                if (src != null) put("src", src)
                if (alt != null) put("alt", alt)
                if (align != null) put("align", align)
            },
        )
    }

    fun setLink(href: String, text: String) {
        exec(
            "setLink",
            buildJsonObject {
                put("href", href)
                put("text", text)
            },
        )
    }

    fun insertTable(rows: Int = 3, cols: Int = 3) {
        exec(
            "insertTable",
            buildJsonObject {
                put("rows", rows)
                put("cols", cols)
            },
        )
    }

    fun insertVideo(src: String, title: String) {
        exec(
            "insertVideo",
            buildJsonObject {
                put("src", src)
                put("title", title)
            },
        )
    }

    fun updateVideoAt(pos: Int, src: String, title: String) {
        exec(
            "updateVideoAt",
            buildJsonObject {
                put("pos", pos)
                put("src", src)
                put("title", title)
            },
        )
    }

    fun setCodeLanguageAt(pos: Int, language: String) {
        exec(
            "setCodeLanguageAt",
            buildJsonObject {
                put("pos", pos)
                put("language", language)
            },
        )
    }

    fun deleteNodeAt(pos: Int) {
        exec("deleteNodeAt", buildJsonObject { put("pos", pos) })
    }

    fun hideSoftKeyboard(context: Context) {
        val view = webView ?: return
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
        exec("blur")
        view.clearFocus()
    }

    fun showSoftKeyboard(context: Context) {
        val view = webView ?: return
        view.requestFocus()
        exec("focusBody")
        mainHandler.post {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun flushDocument(onResult: (EditorDocumentSnapshot?) -> Unit) {
        val view = webView
        if (view == null || !pageLoaded || !bridgeReady) {
            onResult(null)
            return
        }
        mainHandler.post {
            view.evaluateJavascript("window.IgngEditor ? window.IgngEditor.flush() : ''") { raw ->
                val decoded = runCatching {
                    val unwrapped = EditorJson.decodeFromString(JsonPrimitive.serializer(), raw).content
                    if (unwrapped.isBlank()) null
                    else EditorJson.decodeFromString(EditorDocumentSnapshot.serializer(), unwrapped)
                }.getOrNull()
                onResult(decoded)
            }
        }
    }

    /** Re-fetch the newly confirmed preview without replacing the document or its undo history. */
    fun retryImagePreview(mediaId: String) {
        val id = quoteJsArg(mediaId)
        runOrQueue("document.querySelectorAll('img').forEach(img => { if (img.src.includes($id)) img.src = img.src; });")
    }

    private fun runOrQueue(script: String) {
        if (!pageLoaded || !bridgeReady || webView == null) {
            queuedCommands.addLast(script)
            return
        }
        evaluateJs(script)
    }

    private fun evaluateJs(script: String) {
        mainHandler.post {
            webView?.evaluateJavascript(script, null)
        }
    }

    private fun quoteJsArg(value: String): String =
        EditorJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(value))
}

internal class TiptapEditorJsBridge(
    private val onReadyCallback: () -> Unit,
    private val onDocumentChangedCallback: (EditorDocumentSnapshot) -> Unit,
    private val onSelectionStateCallback: (EditorSelectionState) -> Unit,
    private val onMetaStripClickCallback: () -> Unit,
    private val onImageTapCallback: (TappedImagePayload) -> Unit,
    private val onVideoTapCallback: (TappedVideoPayload) -> Unit,
    private val onCodeLangTapCallback: (TappedCodeLangPayload) -> Unit,
    private val onCanvasTapCallback: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onReady() {
        onReadyCallback()
    }

    @JavascriptInterface
    fun onDocumentChanged(json: String) {
        val parsed = runCatching {
            EditorJson.decodeFromString(EditorDocumentSnapshot.serializer(), json)
        }.getOrNull() ?: return
        mainHandler.post { onDocumentChangedCallback(parsed) }
    }

    @JavascriptInterface
    fun onSelectionState(json: String) {
        val parsed = runCatching {
            EditorJson.decodeFromString(EditorSelectionState.serializer(), json)
        }.getOrNull() ?: return
        mainHandler.post { onSelectionStateCallback(parsed) }
    }

    @JavascriptInterface
    fun onMetaStripClick() {
        mainHandler.post { onMetaStripClickCallback() }
    }

    @JavascriptInterface
    fun onImageTap(json: String) {
        val parsed = runCatching {
            EditorJson.decodeFromString(TappedImagePayload.serializer(), json)
        }.getOrNull() ?: return
        mainHandler.post { onImageTapCallback(parsed) }
    }

    @JavascriptInterface
    fun onVideoTap(json: String) {
        val parsed = runCatching {
            EditorJson.decodeFromString(TappedVideoPayload.serializer(), json)
        }.getOrNull() ?: return
        mainHandler.post { onVideoTapCallback(parsed) }
    }

    @JavascriptInterface
    fun onCodeLangTap(json: String) {
        val parsed = runCatching {
            EditorJson.decodeFromString(TappedCodeLangPayload.serializer(), json)
        }.getOrNull() ?: return
        mainHandler.post { onCodeLangTapCallback(parsed) }
    }

    @JavascriptInterface
    fun onCanvasTap() {
        mainHandler.post { onCanvasTapCallback() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TiptapEditorWebCanvas(
    controller: TiptapEditorController,
    requestInterceptor: BbsEditorRequestInterceptor,
    colors: IgngColors,
    onReady: () -> Unit,
    onDocumentChanged: (EditorDocumentSnapshot) -> Unit,
    onSelectionState: (EditorSelectionState) -> Unit,
    onMetaStripClick: () -> Unit,
    onImageTap: (TappedImagePayload) -> Unit,
    onVideoTap: (TappedVideoPayload) -> Unit,
    onCodeLangTap: (TappedCodeLangPayload) -> Unit,
    onCanvasTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnReady by rememberUpdatedState(onReady)
    val latestOnDocChanged by rememberUpdatedState(onDocumentChanged)
    val latestOnSelection by rememberUpdatedState(onSelectionState)
    val latestOnMetaClick by rememberUpdatedState(onMetaStripClick)
    val latestOnImageTap by rememberUpdatedState(onImageTap)
    val latestOnVideoTap by rememberUpdatedState(onVideoTap)
    val latestOnCodeLangTap by rememberUpdatedState(onCodeLangTap)
    val latestOnCanvasTap by rememberUpdatedState(onCanvasTap)

    val bridge = remember(controller) {
        TiptapEditorJsBridge(
            onReadyCallback = {
                controller.onBridgeReadySignal()
                Handler(Looper.getMainLooper()).post { latestOnReady() }
            },
            onDocumentChangedCallback = { latestOnDocChanged(it) },
            onSelectionStateCallback = { latestOnSelection(it) },
            onMetaStripClickCallback = { latestOnMetaClick() },
            onImageTapCallback = { latestOnImageTap(it) },
            onVideoTapCallback = { latestOnVideoTap(it) },
            onCodeLangTapCallback = { latestOnCodeLangTap(it) },
            onCanvasTapCallback = { latestOnCanvasTap() },
        )
    }

    LaunchedEffect(colors, controller.pageLoaded, controller.bridgeReady) {
        if (controller.pageLoaded && controller.bridgeReady) {
            controller.setTheme(colors)
        }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.webView?.apply {
                stopLoading()
                removeJavascriptInterface("IgngEditorHost")
                destroy()
            }
            controller.detachWebView()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(colors.canvas.toArgb())
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                isFocusable = true
                isFocusableInTouchMode = true

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    textZoom = 100
                }

                addJavascriptInterface(bridge, "IgngEditorHost")

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? = requestInterceptor.intercept(request)

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        // Never navigate away from the offline editor shell on link taps.
                        return true
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        controller.onPageFinishedSignal()
                    }
                }

                controller.attachWebView(this)
                loadUrl(EDITOR_INDEX_URL)
            }
        },
        update = { view ->
            view.setBackgroundColor(colors.canvas.toArgb())
        },
    )
}
