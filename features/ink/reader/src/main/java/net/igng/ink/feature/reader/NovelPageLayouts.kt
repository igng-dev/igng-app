package net.igng.ink.feature.reader

import android.os.Trace
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReaderThemeId

internal data class PreparedNovelPages(
    val layout: NovelLayoutSpec,
    val slices: List<NovelPageSlice>,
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
