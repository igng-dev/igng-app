package net.igng.ink.feature.reader

import android.os.Trace
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReaderThemeId

internal data class PreparedNovelPages(
    val layout: NovelLayoutSpec,
    val slices: List<NovelPageSlice>,
    val hasNext: Boolean,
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
) {
    suspend fun paginate(
        payload: InkNodeDetailDto,
        title: String,
        imageDimensions: Map<String, Pair<Int, Int>?>,
        hasNext: Boolean,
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
                checkCancelled = { ensureActive() },
            )
        } finally {
            Trace.endSection()
        }
    }
}

/** A small session cache of immutable layouts. Only the active viewport pins its model. */
internal class NovelPageLayouts {
    private data class Key(
        val nodeId: String,
        val editionVersion: Int,
        val revisionId: Int,
        val presentation: NovelLayoutSpec,
        val hasNext: Boolean,
        val stamp: NovelLayoutStamp,
    )

    private data class NovelLayoutStamp(
        val title: String,
        val commentCounts: Map<String, Int>,
        val dimensions: Map<String, Pair<Int, Int>?>,
    )

    private val gate = Mutex()
    private val pages = LinkedHashMap<Key, PreparedNovelPages>(4, 0.75f, true)

    suspend fun get(
        payload: InkNodeDetailDto,
        title: String,
        layout: NovelLayoutSpec,
        dimensions: Map<String, Pair<Int, Int>?>,
        hasNext: Boolean,
    ): PreparedNovelPages {
        val key = Key(
            nodeId = payload.node.id,
            editionVersion = payload.editionVersion,
            revisionId = payload.revisionId,
            presentation = layout,
            hasNext = hasNext,
            stamp = NovelLayoutStamp(
                title,
                if (layout.preferences.showParagraphComments) payload.commentCounts.blocks else emptyMap(),
                dimensions,
            ),
        )
        return gate.withLock {
            pages[key]?.let { return@withLock it }
            val slices = layout.paginate(payload, title, dimensions, hasNext)
            PreparedNovelPages(layout, slices, hasNext).also { prepared ->
                // Very large chapters need only their active viewport's copy.
                if (slices.size <= 240) {
                    pages[key] = prepared
                    if (pages.size > 3) pages.remove(pages.entries.first().key)
                }
            }
        }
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
