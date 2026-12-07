package net.igng.ink.feature.reader

import android.os.Trace
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReaderThemeId

internal data class PreparedNovelPages(
    val key: NovelPageLayouts.Key,
    val slices: List<NovelPageSlice>,
) {
    val layout: NovelLayoutSpec get() = key.presentation
    val hasNext: Boolean get() = key.hasNext
    val hasTrailingEssayPages: Boolean get() = key.essays.hasTrailingEssayPages
    val prosePageCount: Int get() = slices.count { !it.isSpecialEssayPage }.coerceAtLeast(1)
}

internal data class NovelChapterFirstPage(
    val chapter: InkNodeDetailDto,
    val key: NovelPageLayouts.Key,
    val slice: NovelPageSlice,
)

/**
 * A fully prepared adjacent chapter kept only for the paged reader's cross-chapter page turn.
 *
 * The chapter payload and its paginated slices are produced off the main thread by the bounded
 * neighbor prefetch, so the reading stage can render the neighbor's first/last page 1:1 under the
 * user's finger without ever paginating during composition (the reason #41 removed the old peek).
 */
@Immutable
internal data class NovelChapterPeek(
    val chapter: InkNodeDetailDto,
    val pages: PreparedNovelPages,
)

internal data class NovelLayoutSpec(
    val metrics: ReaderPageMetrics,
    val density: Density,
    val layoutDirection: LayoutDirection,
    val fontResolver: FontFamily.Resolver,
    val preferences: InkAppPreferences,
    val theme: InkReaderThemeId,
    val captionStyle: TextStyle,
    val sessionStamp: String,
    val essayTitleStyle: TextStyle = captionStyle,
    val essayExcerptStyle: TextStyle = captionStyle,
) {
    suspend fun paginate(
        payload: InkNodeDetailDto,
        title: String,
        imageDimensions: Map<String, Pair<Int, Int>?>,
        hasNext: Boolean,
        essays: NovelChapterEssaysBundle = NovelChapterEssaysBundle.Empty,
        onFirstPage: (NovelPageSlice) -> Unit,
    ): List<NovelPageSlice> = withContext(Dispatchers.Default) {
        Trace.beginSection("Ink:paginateNovel")
        try {
            paginateNovelBlocks(
                nodeDetail = payload,
                chapterTitle = title,
                prefs = preferences,
                readerTheme = theme,
                inkColor = Color(theme.inkHex),
                mutedColor = Color(theme.mutedHex),
                accentColor = Color(theme.accentHex),
                metrics = metrics,
                // TextMeasurer owns a mutable cache. Each calculation gets its own instance.
                textMeasurer = TextMeasurer(fontResolver, density, layoutDirection),
                captionTextStyle = captionStyle,
                frozenImageDims = imageDimensions,
                hasNextChapter = hasNext,
                essays = essays,
                essayTitleStyle = essayTitleStyle,
                essayExcerptStyle = essayExcerptStyle,
                checkCancelled = { ensureActive() },
                onFirstPage = onFirstPage,
            )
        } finally {
            Trace.endSection()
        }
    }
}

/** A small session cache of immutable layouts. Only the active viewport pins its model. */
internal class NovelPageLayouts(private val scope: CoroutineScope) {
    data class Key(
        val nodeId: String,
        val editionVersion: Int,
        val revisionId: Int,
        val presentation: NovelLayoutSpec,
        val hasNext: Boolean,
        val title: String,
        val commentCounts: Map<String, Int>,
        val dimensions: Map<String, Pair<Int, Int>?>,
        val essays: NovelChapterEssaysBundle = NovelChapterEssaysBundle.Empty,
    )

    private class Layout(
        val firstPage: CompletableDeferred<NovelPageSlice>,
        val result: Deferred<PreparedNovelPages>,
    ) {
        var readers = 0
    }

    private val gate = Mutex()
    private val pages = LinkedHashMap<Key, PreparedNovelPages>(4, 0.75f, true)
    private val pending = mutableMapOf<Key, Layout>()

    suspend fun get(
        payload: InkNodeDetailDto,
        key: Key,
        onFirstPage: ((NovelPageSlice) -> Unit)? = null,
    ): PreparedNovelPages {
        val cached: PreparedNovelPages?
        val layout: Layout?
        gate.withLock {
            cached = pages[key]
            layout = if (cached == null) pending.getOrPut(key) {
                val firstPage = CompletableDeferred<NovelPageSlice>()
                val result = scope.async(start = CoroutineStart.LAZY) {
                    val slices = key.presentation.paginate(
                        payload = payload,
                        title = key.title,
                        imageDimensions = key.dimensions,
                        hasNext = key.hasNext,
                        essays = key.essays,
                    ) {
                        firstPage.complete(it)
                    }
                    PreparedNovelPages(key, slices)
                }
                result.invokeOnCompletion { failure ->
                    if (failure != null) firstPage.completeExceptionally(failure)
                }
                Layout(firstPage, result)
            }.also { it.readers++ } else null
        }
        if (cached != null) {
            onFirstPage?.invoke(cached.slices.first())
            return cached
        }
        checkNotNull(layout)
        try {
            layout.result.start()
            if (onFirstPage != null) onFirstPage(layout.firstPage.await())
            val result = layout.result.await()
            gate.withLock {
                // Very large layouts are retained by their active viewport or explicit preview.
                if (result.slices.size <= 240) {
                    pages[key] = result
                    if (pages.size > 3) pages.remove(pages.entries.first().key)
                }
            }
            return result
        } finally {
            withContext(NonCancellable) {
                gate.withLock {
                    if (--layout.readers == 0) {
                        pending.remove(key, layout)
                        layout.result.cancel()
                    }
                }
            }
        }
    }

    companion object {
        fun key(
            payload: InkNodeDetailDto,
            title: String,
            layout: NovelLayoutSpec,
            dimensions: Map<String, Pair<Int, Int>?>,
            hasNext: Boolean,
            essays: NovelChapterEssaysBundle = NovelChapterEssaysBundle.Empty,
        ): Key = Key(
            nodeId = payload.node.id,
            editionVersion = payload.editionVersion,
            revisionId = payload.revisionId,
            presentation = layout,
            hasNext = hasNext,
            title = title,
            commentCounts = if (layout.preferences.showParagraphComments) payload.commentCounts.blocks else emptyMap(),
            dimensions = dimensions,
            essays = essays,
        )
    }
}

internal fun InkAppPreferences.novelLayoutPreferences(): InkAppPreferences = InkAppPreferences(
    fontSizeSp = fontSizeSp,
    fontId = fontId,
    lineHeightMultiplier = lineHeightMultiplier,
    paragraphGapDp = paragraphGapDp,
    horizontalMarginDp = horizontalMarginDp,
    firstLineIndent = firstLineIndent,
    uniformTextColor = uniformTextColor,
    showParagraphComments = showParagraphComments,
)
