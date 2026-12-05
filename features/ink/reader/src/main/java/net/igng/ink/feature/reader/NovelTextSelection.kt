package net.igng.ink.feature.reader

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngBrowserLauncher
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkWorkDetailDto
import java.net.URLEncoder
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.roundToInt

/**
 * A rendered text chunk registered on the active reader viewport so long-press and
 * handle-drag gestures can map stage coordinates to exact block/character offsets.
 */
internal data class SelectableChunkEntry(
    val key: String,
    val orderIndex: Int,
    val block: InkBodyBlockDto,
    val text: String,
    val indentPrefixLen: Int,
    val selectableEnd: Int,
    val layoutResult: TextLayoutResult,
    val coordinates: LayoutCoordinates,
)

@Immutable
internal data class TextSelectionPoint(
    val chunkKey: String,
    val orderIndex: Int,
    val offset: Int,
) : Comparable<TextSelectionPoint> {
    override fun compareTo(other: TextSelectionPoint): Int {
        val byOrder = orderIndex.compareTo(other.orderIndex)
        return if (byOrder != 0) byOrder else offset.compareTo(other.offset)
    }
}

@Immutable
internal data class TextSelectionRange(
    val anchor: TextSelectionPoint,
    val focus: TextSelectionPoint,
    /**
     * Chunk where the long-press selection started. Paragraph comments anchor to the paragraph
     * where the reader started selecting (matching the web reader), even when the selection is
     * later grown across paragraphs or dragged backwards.
     */
    val originChunkKey: String? = null,
) {
    val start: TextSelectionPoint get() = if (anchor <= focus) anchor else focus
    val end: TextSelectionPoint get() = if (anchor <= focus) focus else anchor
    val isEmpty: Boolean get() = start.chunkKey == end.chunkKey && start.offset >= end.offset
}

internal data class ResolvedNovelSelection(
    val range: TextSelectionRange,
    val selectedText: String,
    val targetBlock: InkBodyBlockDto,
    val highlightRects: List<Rect>,
    val startHandleAnchor: Offset,
    val startLineHeight: Float,
    val endHandleAnchor: Offset,
    val endLineHeight: Float,
    val selectionBounds: Rect,
)

@Immutable
internal data class MatchedSupplementalTarget(
    val kind: String, // "CHARACTER" | "LORE"
    val id: String,
    val displayName: String,
)

private fun isCjkIdeograph(ch: Char): Boolean =
    ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF'

private fun narrowUnsegmentedCjkSpan(
    plainText: String,
    start: Int,
    end: Int,
    anchorIdx: Int,
): IntRange {
    val safeStart = start.coerceIn(0, plainText.length)
    val safeEnd = end.coerceIn(safeStart, plainText.length)
    if (safeEnd <= safeStart) return 0 until 0
    val safeAnchor = anchorIdx.coerceIn(safeStart, safeEnd - 1)
    // Preserve dictionary-segmented CJK words (<= 6 chars) and full Latin/alphanumeric words intact.
    if (safeEnd - safeStart <= 6 || !isCjkIdeograph(plainText[safeAnchor])) {
        return safeStart until safeEnd
    }
    // Fallback for runtimes without a CJK dictionary segmenter: grab a clean 2-char span around finger.
    val spanStart = if (safeAnchor + 1 < safeEnd) safeAnchor else (safeAnchor - 1).coerceAtLeast(safeStart)
    val spanEnd = (spanStart + 2).coerceAtMost(safeEnd)
    return spanStart until spanEnd
}

/**
 * Pure helper: locates an intuitive Chinese/Latin word or clause range around [charIndex]
 * inside [plainText] (already stripped of leading indent / trailing inline placeholders).
 */
internal fun findInitialWordRange(plainText: String, charIndex: Int): IntRange {
    if (plainText.isEmpty()) return 0 until 0
    val safeIdx = charIndex.coerceIn(0, plainText.lastIndex)
    val iterator = BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE)
    iterator.setText(plainText)
    var end = iterator.following(safeIdx)
    if (end == BreakIterator.DONE) end = plainText.length
    var start = iterator.previous()
    if (start == BreakIterator.DONE) start = 0
    start = start.coerceIn(0, safeIdx)
    end = end.coerceIn(start + 1, plainText.length)

    // If the user long-pressed a single punctuation mark, prefer expanding to an adjacent word
    // if one exists immediately before or after so the initial grab feels natural.
    val slice = plainText.substring(start, end)
    if (slice.length == 1 && !Character.isLetterOrDigit(slice[0])) {
        if (start > 0) {
            val prevStart = iterator.preceding(start)
            if (prevStart != BreakIterator.DONE && prevStart < start) {
                val prevSlice = plainText.substring(prevStart, start)
                if (prevSlice.any { Character.isLetterOrDigit(it) }) {
                    return narrowUnsegmentedCjkSpan(plainText, prevStart, start, start - 1)
                }
            }
        }
        if (end < plainText.length) {
            val nextEnd = iterator.following(end)
            if (nextEnd != BreakIterator.DONE && nextEnd > end) {
                val nextSlice = plainText.substring(end, nextEnd)
                if (nextSlice.any { Character.isLetterOrDigit(it) }) {
                    return narrowUnsegmentedCjkSpan(plainText, end, nextEnd, end)
                }
            }
        }
    }
    return narrowUnsegmentedCjkSpan(plainText, start, end, safeIdx)
}

/**
 * Pure helper: extracts clean selected prose from ordered chunks, excluding synthetic
 * first-line full-width indent spaces and inline comment badge placeholders.
 */
internal data class PureSelectableChunk(
    val key: String,
    val orderIndex: Int,
    val blockId: String,
    val text: String,
    val indentPrefixLen: Int,
    val selectableEnd: Int,
)

internal fun extractCleanSelectedText(
    chunks: List<PureSelectableChunk>,
    range: TextSelectionRange,
): String {
    if (range.isEmpty) return ""
    val start = range.start
    val end = range.end
    val ordered = chunks.sortedBy { it.orderIndex }
    val sb = StringBuilder()
    var lastBlockId: String? = null

    for (chunk in ordered) {
        if (chunk.orderIndex < start.orderIndex || chunk.orderIndex > end.orderIndex) continue
        val lo = if (chunk.orderIndex == start.orderIndex) {
            start.offset.coerceIn(chunk.indentPrefixLen, chunk.selectableEnd)
        } else {
            chunk.indentPrefixLen
        }
        val hi = if (chunk.orderIndex == end.orderIndex) {
            end.offset.coerceIn(chunk.indentPrefixLen, chunk.selectableEnd)
        } else {
            chunk.selectableEnd
        }
        if (hi <= lo) continue
        val piece = chunk.text.substring(lo, hi)
        if (piece.isEmpty()) continue
        if (lastBlockId != null && lastBlockId != chunk.blockId && sb.isNotEmpty()) {
            sb.append('\n')
        }
        sb.append(piece)
        lastBlockId = chunk.blockId
    }
    return sb.toString().trim()
}

/**
 * Resolves which paragraph (block) a paragraph comment belongs to, mirroring the web reader: the
 * paragraph where the selection started wins, falling back to the first paragraph touched by the
 * selection when the origin is unknown. The selected slice itself never defines the comment anchor.
 */
internal fun resolveBlockCommentBlockId(
    chunks: List<PureSelectableChunk>,
    range: TextSelectionRange,
): String? {
    if (range.isEmpty || chunks.isEmpty()) return null
    val startOrder = range.start.orderIndex
    val endOrder = range.end.orderIndex
    val inRange = chunks
        .sortedBy { it.orderIndex }
        .filter { it.orderIndex in startOrder..endOrder }
    if (inRange.isEmpty()) return null
    val originKey = range.originChunkKey
    return inRange.firstOrNull { it.key == originKey }?.blockId
        ?: inRange.firstOrNull { it.key == range.start.chunkKey }?.blockId
        ?: inRange.first().blockId
}

internal fun formatShareExcerpt(
    selectedText: String,
    workTitle: String,
    chapterTitle: String,
): String {
    val clean = selectedText.trim()
    val source = buildString {
        if (workTitle.isNotBlank()) append("《${workTitle.trim()}》")
        if (chapterTitle.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(chapterTitle.trim())
        }
    }
    return if (source.isNotEmpty()) "「$clean」\n—— $source" else "「$clean」"
}

/**
 * Matches a short selected term against unlocked character names/aliases or worldbuilding lore
 * entries so readers can jump directly to character/lore cards from the selection bar.
 */
internal fun findMatchingSupplemental(
    selectedText: String,
    work: InkWorkDetailDto?,
): MatchedSupplementalTarget? {
    val query = selectedText.trim()
    if (work == null || query.isEmpty() || query.length > 24 || query.contains('\n')) return null
    val normalized = query.lowercase(Locale.ROOT)

    for (character in work.metadata.characters) {
        val name = character.name.trim()
        if (name.isNotEmpty()) {
            val lowerName = name.lowercase(Locale.ROOT)
            if (lowerName == normalized || (lowerName.length >= 2 && normalized.contains(lowerName))) {
                return MatchedSupplementalTarget("CHARACTER", character.id, name)
            }
        }
        for (alias in character.aliases) {
            val cleanAlias = alias.trim()
            if (cleanAlias.isEmpty()) continue
            val lowerAlias = cleanAlias.lowercase(Locale.ROOT)
            if (lowerAlias == normalized || (lowerAlias.length >= 2 && normalized.contains(lowerAlias))) {
                return MatchedSupplementalTarget("CHARACTER", character.id, name.ifEmpty { cleanAlias })
            }
        }
    }

    for (lore in work.metadata.lore) {
        if (lore.locked) continue
        val name = lore.name?.trim().orEmpty()
        if (name.isEmpty()) continue
        val lowerName = name.lowercase(Locale.ROOT)
        if (lowerName == normalized || (lowerName.length >= 2 && normalized.contains(lowerName))) {
            return MatchedSupplementalTarget("LORE", lore.id, name)
        }
    }
    return null
}

/**
 * Mutable viewport registry holding active text chunks & layout coordinates for hit-testing
 * and highlight geometry computation.
 */
internal class NovelSelectableRegistry {
    var stageCoordinates: LayoutCoordinates? = null
    /** Only bump Compose state [revision] while a selection range is active to avoid per-frame drag/scroll recompositions. */
    var trackRevision: Boolean = false
    private val entries = LinkedHashMap<String, SelectableChunkEntry>()
    private val layouts = HashMap<String, TextLayoutResult>()
    private val coords = HashMap<String, LayoutCoordinates>()
    var revision by mutableIntStateOf(0)
        private set

    fun clear() {
        entries.clear()
        layouts.clear()
        coords.clear()
    }

    fun pruneToKeys(activeKeys: Set<String>) {
        val removed = entries.keys.retainAll(activeKeys)
        layouts.keys.retainAll(activeKeys)
        coords.keys.retainAll(activeKeys)
        if (removed && trackRevision) revision++
    }

    fun registerLayout(
        key: String,
        orderIndex: Int,
        block: InkBodyBlockDto,
        text: String,
        indentPrefixLen: Int,
        selectableEnd: Int,
        layoutResult: TextLayoutResult,
    ) {
        layouts[key] = layoutResult
        val c = coords[key]
        if (c != null && c.isAttached) {
            entries[key] = SelectableChunkEntry(
                key = key,
                orderIndex = orderIndex,
                block = block,
                text = text,
                indentPrefixLen = indentPrefixLen,
                selectableEnd = selectableEnd,
                layoutResult = layoutResult,
                coordinates = c,
            )
            if (trackRevision) revision++
        }
    }

    fun registerCoordinates(
        key: String,
        orderIndex: Int,
        block: InkBodyBlockDto,
        text: String,
        indentPrefixLen: Int,
        selectableEnd: Int,
        coordinates: LayoutCoordinates,
    ) {
        if (!coordinates.isAttached) return
        coords[key] = coordinates
        val layout = layouts[key] ?: return
        entries[key] = SelectableChunkEntry(
            key = key,
            orderIndex = orderIndex,
            block = block,
            text = text,
            indentPrefixLen = indentPrefixLen,
            selectableEnd = selectableEnd,
            layoutResult = layout,
            coordinates = coordinates,
        )
        if (trackRevision) revision++
    }

    fun remove(key: String) {
        entries.remove(key)
        layouts.remove(key)
        coords.remove(key)
    }

    private fun attachedEntries(): List<SelectableChunkEntry> =
        entries.values
            .filter { it.coordinates.isAttached && it.selectableEnd > it.indentPrefixLen }
            .sortedBy { it.orderIndex }

    fun findInitialSelectionAt(stageOffset: Offset, verticalTolerancePx: Float): TextSelectionRange? {
        val stageCoords = stageCoordinates?.takeIf { it.isAttached } ?: return null
        val candidates = attachedEntries()
        if (candidates.isEmpty()) return null

        var hitEntry: SelectableChunkEntry? = null
        var bestDist = Float.MAX_VALUE

        for (entry in candidates) {
            val topLeft = stageCoords.localPositionOf(entry.coordinates, Offset.Zero)
            val size = entry.coordinates.size
            val rect = Rect(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height)
            if (stageOffset.x in (rect.left - 24f)..(rect.right + 24f) &&
                stageOffset.y in rect.top..rect.bottom
            ) {
                hitEntry = entry
                break
            }
            val dy = when {
                stageOffset.y < rect.top -> rect.top - stageOffset.y
                stageOffset.y > rect.bottom -> stageOffset.y - rect.bottom
                else -> 0f
            }
            if (dy <= verticalTolerancePx && dy < bestDist) {
                bestDist = dy
                hitEntry = entry
            }
        }

        val target = hitEntry ?: return null
        val localPos = target.coordinates.localPositionOf(stageCoords, stageOffset)
        val rawOffset = target.layoutResult.getOffsetForPosition(localPos)
        val plain = target.text.substring(target.indentPrefixLen, target.selectableEnd)
        if (plain.isEmpty()) return null
        val relIdx = (rawOffset - target.indentPrefixLen).coerceIn(0, plain.lastIndex)
        val wordRange = findInitialWordRange(plain, relIdx)
        val startOff = (target.indentPrefixLen + wordRange.first).coerceIn(target.indentPrefixLen, target.selectableEnd)
        val endOff = (target.indentPrefixLen + wordRange.last + 1).coerceIn(startOff + 1, target.selectableEnd)
        return TextSelectionRange(
            anchor = TextSelectionPoint(target.key, target.orderIndex, startOff),
            focus = TextSelectionPoint(target.key, target.orderIndex, endOff),
            originChunkKey = target.key,
        )
    }

    fun resolveClosestPoint(stageOffset: Offset, isEndHandle: Boolean): TextSelectionPoint? {
        val stageCoords = stageCoordinates?.takeIf { it.isAttached } ?: return null
        val candidates = attachedEntries()
        if (candidates.isEmpty()) return null

        var bestEntry: SelectableChunkEntry = candidates.first()
        var bestDist = Float.MAX_VALUE

        for (entry in candidates) {
            val topLeft = stageCoords.localPositionOf(entry.coordinates, Offset.Zero)
            val size = entry.coordinates.size
            val top = topLeft.y
            val bottom = topLeft.y + size.height
            val dy = when {
                stageOffset.y < top -> top - stageOffset.y
                stageOffset.y > bottom -> stageOffset.y - bottom
                else -> 0f
            }
            if (dy < bestDist) {
                bestDist = dy
                bestEntry = entry
            }
        }

        val localPos = bestEntry.coordinates.localPositionOf(stageCoords, stageOffset)
        val clampedPos = Offset(
            x = localPos.x.coerceIn(0f, bestEntry.coordinates.size.width.toFloat().coerceAtLeast(1f)),
            y = localPos.y.coerceIn(0f, bestEntry.coordinates.size.height.toFloat().coerceAtLeast(1f)),
        )
        val rawOffset = bestEntry.layoutResult.getOffsetForPosition(clampedPos)
        val adjusted = if (isEndHandle) {
            // Allow dragging right up to the exclusive end of the last character on the line
            val line = bestEntry.layoutResult.getLineForVerticalPosition(clampedPos.y)
            val lineRight = bestEntry.layoutResult.getLineRight(line)
            if (clampedPos.x >= lineRight - 4f) {
                bestEntry.layoutResult.getLineEnd(line, visibleEnd = true)
            } else {
                rawOffset
            }
        } else {
            rawOffset
        }
        val clamped = adjusted.coerceIn(bestEntry.indentPrefixLen, bestEntry.selectableEnd)
        return TextSelectionPoint(bestEntry.key, bestEntry.orderIndex, clamped)
    }

    fun selectWholeParagraphRange(currentRange: TextSelectionRange): TextSelectionRange {
        val candidates = attachedEntries()
        if (candidates.isEmpty()) return currentRange
        val startEntry = candidates.firstOrNull { it.key == currentRange.start.chunkKey } ?: return currentRange
        val endEntry = candidates.firstOrNull { it.key == currentRange.end.chunkKey } ?: startEntry
        val targetBlockIds = setOf(startEntry.block.id, endEntry.block.id)
        val matching = candidates.filter { it.block.id in targetBlockIds }
        if (matching.isEmpty()) return currentRange
        val first = matching.first()
        val last = matching.last()
        return TextSelectionRange(
            anchor = TextSelectionPoint(first.key, first.orderIndex, first.indentPrefixLen),
            focus = TextSelectionPoint(last.key, last.orderIndex, last.selectableEnd),
            originChunkKey = currentRange.originChunkKey,
        )
    }

    fun resolveSelection(range: TextSelectionRange?): ResolvedNovelSelection? {
        if (range == null || range.isEmpty) return null
        val stageCoords = stageCoordinates?.takeIf { it.isAttached } ?: return null
        val candidates = attachedEntries()
        if (candidates.isEmpty()) return null

        val start = range.start
        val end = range.end
        val pureChunks = candidates.map {
            PureSelectableChunk(
                key = it.key,
                orderIndex = it.orderIndex,
                blockId = it.block.id,
                text = it.text,
                indentPrefixLen = it.indentPrefixLen,
                selectableEnd = it.selectableEnd,
            )
        }
        val cleanText = extractCleanSelectedText(pureChunks, range)
        if (cleanText.isEmpty()) return null
        val targetBlockId = resolveBlockCommentBlockId(pureChunks, range) ?: return null

        val rects = mutableListOf<Rect>()

        for (entry in candidates) {
            if (entry.orderIndex < start.orderIndex || entry.orderIndex > end.orderIndex) continue
            val lo = if (entry.orderIndex == start.orderIndex) {
                start.offset.coerceIn(entry.indentPrefixLen, entry.selectableEnd)
            } else {
                entry.indentPrefixLen
            }
            val hi = if (entry.orderIndex == end.orderIndex) {
                end.offset.coerceIn(entry.indentPrefixLen, entry.selectableEnd)
            } else {
                entry.selectableEnd
            }
            if (hi <= lo) continue

            val layout = entry.layoutResult
            val maxValidChar = (entry.text.length - 1).coerceAtLeast(0)
            val safeLo = lo.coerceIn(0, maxValidChar)
            val safeHiLast = (hi - 1).coerceIn(safeLo, maxValidChar)
            val startLine = layout.getLineForOffset(safeLo)
            val endLine = layout.getLineForOffset(safeHiLast)

            for (line in startLine..endLine) {
                val lineFirstOff = if (line == startLine) {
                    safeLo
                } else {
                    layout.getLineStart(line).coerceIn(0, maxValidChar)
                }
                val lineLastOff = if (line == endLine) {
                    safeHiLast
                } else {
                    (layout.getLineEnd(line, visibleEnd = true) - 1).coerceIn(lineFirstOff, maxValidChar)
                }
                if (lineLastOff < lineFirstOff) continue
                val firstBox = layout.getBoundingBox(lineFirstOff)
                val lastBox = layout.getBoundingBox(lineLastOff)
                val localLeft = minOf(firstBox.left, lastBox.left)
                val localRight = maxOf(firstBox.right, lastBox.right)
                val localTop = layout.getLineTop(line)
                val localBottom = layout.getLineBottom(line)
                if (localRight <= localLeft || localBottom <= localTop) continue

                val stageTopLeft = stageCoords.localPositionOf(entry.coordinates, Offset(localLeft, localTop))
                val stageBottomRight = stageCoords.localPositionOf(entry.coordinates, Offset(localRight, localBottom))
                rects.add(Rect(stageTopLeft.x, stageTopLeft.y, stageBottomRight.x, stageBottomRight.y))
            }
        }

        val block = candidates.firstOrNull { it.block.id == targetBlockId }?.block ?: return null
        if (rects.isEmpty()) return null

        val firstRect = rects.first()
        val lastRect = rects.last()
        var minL = Float.MAX_VALUE
        var minT = Float.MAX_VALUE
        var maxR = -Float.MAX_VALUE
        var maxB = -Float.MAX_VALUE
        for (r in rects) {
            if (r.left < minL) minL = r.left
            if (r.top < minT) minT = r.top
            if (r.right > maxR) maxR = r.right
            if (r.bottom > maxB) maxB = r.bottom
        }

        return ResolvedNovelSelection(
            range = range,
            selectedText = cleanText,
            targetBlock = block,
            highlightRects = rects,
            startHandleAnchor = Offset(firstRect.left, firstRect.bottom),
            startLineHeight = (firstRect.bottom - firstRect.top).coerceAtLeast(24f),
            endHandleAnchor = Offset(lastRect.right, lastRect.bottom),
            endLineHeight = (lastRect.bottom - lastRect.top).coerceAtLeast(24f),
            selectionBounds = Rect(minL, minT, maxR, maxB),
        )
    }
}

/**
 * Draws selection highlight rectangles, interactive start/end teardrop drag handles,
 * and the floating multi-action toolbar on top of the active novel stage.
 */
@Composable
internal fun NovelSelectionOverlay(
    selection: ResolvedNovelSelection,
    registry: NovelSelectableRegistry,
    stageSize: IntSize,
    safeInsets: ReaderSafeInsets,
    readerTheme: InkReaderThemeId,
    work: InkWorkDetailDto?,
    chapterTitle: String,
    targetBlockCommentCount: Int,
    onUpdateRange: (TextSelectionRange) -> Unit,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onCopyExcerptWithSource: (String) -> Unit,
    onShare: (String) -> Unit,
    onOpenBlockComments: (block: InkBodyBlockDto) -> Unit,
    onSelectWholeParagraph: () -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onLookupText: (String) -> Unit,
    onWebSearch: (String) -> Unit,
    onReportBlock: (InkBodyBlockDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = rememberIgngHaptics()
    val accentColor = Color(readerTheme.accentHex)
    val latestSelection by rememberUpdatedState(selection)
    val latestOnUpdate by rememberUpdatedState(onUpdateRange)

    var draggingHandle by remember { mutableStateOf(false) }

    val matchedSupplemental = remember(selection.selectedText, work) {
        findMatchingSupplemental(selection.selectedText, work)
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Translucent line-aligned highlight boxes + start/end carets
        Canvas(modifier = Modifier.fillMaxSize()) {
            val fill = accentColor.copy(alpha = if (readerTheme.isDark) 0.30f else 0.22f)
            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            selection.highlightRects.forEach { rect ->
                drawRoundRect(
                    color = fill,
                    topLeft = Offset(rect.left, rect.top),
                    size = Size(rect.width, rect.height),
                    cornerRadius = corner,
                )
            }
            // Crisp vertical edge bars at exact start & end boundaries
            val barW = 2.dp.toPx()
            val startTop = selection.startHandleAnchor.y - selection.startLineHeight
            drawRect(
                color = accentColor,
                topLeft = Offset(selection.startHandleAnchor.x - barW / 2f, startTop),
                size = Size(barW, selection.startLineHeight),
            )
            val endTop = selection.endHandleAnchor.y - selection.endLineHeight
            drawRect(
                color = accentColor,
                topLeft = Offset(selection.endHandleAnchor.x - barW / 2f, endTop),
                size = Size(barW, selection.endLineHeight),
            )
        }

        // 2. Start teardrop handle (bottom-left of first selected character)
        SelectionTeardropHandle(
            anchor = selection.startHandleAnchor,
            isStart = true,
            accentColor = accentColor,
            registry = registry,
            onDragStart = { draggingHandle = true },
            onDragEnd = { draggingHandle = false },
            onDragTo = { fingerStagePos ->
                val cur = latestSelection
                val probe = Offset(fingerStagePos.x, fingerStagePos.y - cur.startLineHeight * 0.55f)
                val newStart = registry.resolveClosestPoint(probe, isEndHandle = false) ?: return@SelectionTeardropHandle
                val fixedEnd = cur.range.end
                val candidate = TextSelectionRange(
                    anchor = fixedEnd,
                    focus = newStart,
                    originChunkKey = cur.range.originChunkKey,
                )
                if (!candidate.isEmpty && candidate != cur.range) {
                    haptic(IgngHapticKind.Tick)
                    latestOnUpdate(candidate)
                }
            },
        )

        // 3. End teardrop handle (bottom-right of last selected character)
        SelectionTeardropHandle(
            anchor = selection.endHandleAnchor,
            isStart = false,
            accentColor = accentColor,
            registry = registry,
            onDragStart = { draggingHandle = true },
            onDragEnd = { draggingHandle = false },
            onDragTo = { fingerStagePos ->
                val cur = latestSelection
                val probe = Offset(fingerStagePos.x, fingerStagePos.y - cur.endLineHeight * 0.55f)
                val newEnd = registry.resolveClosestPoint(probe, isEndHandle = true) ?: return@SelectionTeardropHandle
                val fixedStart = cur.range.start
                val candidate = TextSelectionRange(
                    anchor = fixedStart,
                    focus = newEnd,
                    originChunkKey = cur.range.originChunkKey,
                )
                if (!candidate.isEmpty && candidate != cur.range) {
                    haptic(IgngHapticKind.Tick)
                    latestOnUpdate(candidate)
                }
            },
        )

        // 4. Floating action toolbar (hidden while actively dragging a handle)
        if (!draggingHandle && stageSize.width > 0 && stageSize.height > 0) {
            var toolbarSize by remember { mutableStateOf(IntSize.Zero) }
            val padEdgePx = with(density) { 10.dp.toPx() }
            val safeTopPx = with(density) { (safeInsets.top + 8.dp).toPx() }
            val safeBottomPx = stageSize.height - with(density) { (safeInsets.bottom + 8.dp).toPx() }
            val gapAbovePx = with(density) { 12.dp.toPx() }
            val gapBelowHandlesPx = with(density) { 38.dp.toPx() }

            val centerX = (selection.selectionBounds.left + selection.selectionBounds.right) / 2f
            val xPx = if (toolbarSize.width > 0) {
                (centerX - toolbarSize.width / 2f)
                    .coerceIn(padEdgePx, (stageSize.width - toolbarSize.width - padEdgePx).coerceAtLeast(padEdgePx))
                    .roundToInt()
            } else {
                padEdgePx.roundToInt()
            }

            val yPx = if (toolbarSize.height > 0) {
                val aboveY = selection.selectionBounds.top - gapAbovePx - toolbarSize.height
                val belowY = selection.selectionBounds.bottom + gapBelowHandlesPx
                when {
                    aboveY >= safeTopPx -> aboveY.roundToInt()
                    belowY + toolbarSize.height <= safeBottomPx -> belowY.roundToInt()
                    else -> aboveY.coerceIn(safeTopPx, (safeBottomPx - toolbarSize.height).coerceAtLeast(safeTopPx)).roundToInt()
                }
            } else {
                safeTopPx.roundToInt()
            }

            NovelSelectionToolbar(
                readerTheme = readerTheme,
                selectedText = selection.selectedText,
                targetBlockCommentCount = targetBlockCommentCount,
                matchedSupplemental = matchedSupplemental,
                onCopy = {
                    onCopy(selection.selectedText)
                    onDismiss()
                },
                onOpenComment = {
                    val block = selection.targetBlock
                    onDismiss()
                    onOpenBlockComments(block)
                },
                onSelectWholeParagraph = {
                    haptic(IgngHapticKind.Tap)
                    onSelectWholeParagraph()
                },
                onShare = {
                    val formatted = formatShareExcerpt(
                        selectedText = selection.selectedText,
                        workTitle = work?.title.orEmpty(),
                        chapterTitle = chapterTitle,
                    )
                    onDismiss()
                    onShare(formatted)
                },
                onLookup = {
                    val query = selection.selectedText.take(64)
                    onDismiss()
                    onLookupText(query)
                },
                onCopyWithSource = {
                    val formatted = formatShareExcerpt(
                        selectedText = selection.selectedText,
                        workTitle = work?.title.orEmpty(),
                        chapterTitle = chapterTitle,
                    )
                    onCopyExcerptWithSource(formatted)
                    onDismiss()
                },
                onWebSearch = {
                    val query = selection.selectedText.take(64)
                    onDismiss()
                    onWebSearch(query)
                },
                onReport = {
                    val block = selection.targetBlock
                    onDismiss()
                    onReportBlock(block)
                },
                onOpenSupplemental = { match ->
                    onDismiss()
                    onOpenSupplementalMatch(match)
                },
                modifier = Modifier
                    .offset { IntOffset(xPx, yPx) }
                    .onSizeChanged { toolbarSize = it },
            )
        }
    }
}

@Composable
private fun SelectionTeardropHandle(
    anchor: Offset,
    isStart: Boolean,
    accentColor: Color,
    registry: NovelSelectableRegistry,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragTo: (Offset) -> Unit,
) {
    val density = LocalDensity.current
    val hitBoxDp = 44.dp
    val hitBoxPx = with(density) { hitBoxDp.toPx() }
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragTo by rememberUpdatedState(onDragTo)
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val offsetX = if (isStart) {
        (anchor.x - hitBoxPx * 0.72f).roundToInt()
    } else {
        (anchor.x - hitBoxPx * 0.28f).roundToInt()
    }
    val offsetY = (anchor.y - with(density) { 4.dp.toPx() }).roundToInt()

    Box(
        modifier = Modifier
            .offset { IntOffset(offsetX, offsetY) }
            .size(hitBoxDp)
            .onGloballyPositioned { handleCoords = it }
            .pointerInput(isStart, registry) {
                detectDragGestures(
                    onDragStart = { latestOnDragStart() },
                    onDragEnd = { latestOnDragEnd() },
                    onDragCancel = { latestOnDragEnd() },
                    onDrag = { change, _ ->
                        change.consume()
                        val stageCoords = registry.stageCoordinates?.takeIf { it.isAttached } ?: return@detectDragGestures
                        val myCoords = handleCoords?.takeIf { it.isAttached } ?: return@detectDragGestures
                        val fingerInStage = stageCoords.localPositionOf(myCoords, change.position)
                        latestOnDragTo(fingerInStage)
                    },
                )
            },
        contentAlignment = if (isStart) Alignment.TopEnd else Alignment.TopStart,
    ) {
        Canvas(
            modifier = Modifier
                .padding(top = 4.dp, start = if (isStart) 0.dp else 10.dp, end = if (isStart) 10.dp else 0.dp)
                .size(20.dp),
        ) {
            val r = size.width * 0.44f
            val cx = if (isStart) size.width - r else r
            val cy = size.height - r
            val tipX = if (isStart) size.width else 0f
            val tipY = 0f

            val path = Path().apply {
                moveTo(tipX, tipY)
                if (isStart) {
                    lineTo(cx, cy - r)
                    lineTo(cx + r, cy)
                } else {
                    lineTo(cx, cy - r)
                    lineTo(cx - r, cy)
                }
                close()
            }
            drawPath(path = path, color = accentColor)
            drawCircle(color = accentColor, radius = r, center = Offset(cx, cy))
            drawCircle(color = Color.White.copy(alpha = 0.88f), radius = r * 0.34f, center = Offset(cx, cy))
        }
    }
}

@Composable
private fun NovelSelectionToolbar(
    readerTheme: InkReaderThemeId,
    selectedText: String,
    targetBlockCommentCount: Int,
    matchedSupplemental: MatchedSupplementalTarget?,
    onCopy: () -> Unit,
    onOpenComment: () -> Unit,
    onSelectWholeParagraph: () -> Unit,
    onShare: () -> Unit,
    onLookup: () -> Unit,
    onCopyWithSource: () -> Unit,
    onWebSearch: () -> Unit,
    onReport: () -> Unit,
    onOpenSupplemental: (MatchedSupplementalTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (readerTheme.isDark) Color(0xF522272F) else Color(0xFAFFFFFF)
    val inkColor = if (readerTheme.isDark) Color(0xFFE7ECF2) else Color(0xFF1F2329)
    val accentColor = Color(readerTheme.accentHex)
    val borderColor = if (readerTheme.isDark) Color(0x38FFFFFF) else Color(0x24000000)
    var moreExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (matchedSupplemental != null) {
            val chipShape = RoundedCornerShape(999.dp)
            Row(
                modifier = Modifier
                    .shadow(6.dp, chipShape)
                    .clip(chipShape)
                    .background(bgColor)
                    .border(0.75.dp, accentColor.copy(alpha = 0.55f), chipShape)
                    .clickable { onOpenSupplemental(matchedSupplemental) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoStories,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "查看${if (matchedSupplemental.kind == "CHARACTER") "角色" else "设定"} · ${matchedSupplemental.displayName}",
                    style = IgngTheme.type.badge.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val barShape = RoundedCornerShape(14.dp)
        Row(
            modifier = Modifier
                .shadow(10.dp, barShape)
                .clip(barShape)
                .background(bgColor)
                .border(0.75.dp, borderColor, barShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SelectionActionItem(
                icon = Icons.Outlined.ContentCopy,
                label = "复制",
                tint = inkColor,
                onClick = onCopy,
            )
            SelectionActionItem(
                icon = Icons.Outlined.ChatBubbleOutline,
                label = if (targetBlockCommentCount > 0) "段评($targetBlockCommentCount)" else "写段评",
                tint = accentColor,
                onClick = onOpenComment,
            )
            SelectionActionItem(
                icon = Icons.Rounded.SelectAll,
                label = "全选段",
                tint = inkColor,
                onClick = onSelectWholeParagraph,
            )
            SelectionActionItem(
                icon = Icons.Outlined.Share,
                label = "分享",
                tint = inkColor,
                onClick = onShare,
            )
            SelectionActionItem(
                icon = Icons.Rounded.Search,
                label = "查词",
                tint = inkColor,
                onClick = onLookup,
            )
            Box {
                SelectionActionItem(
                    icon = Icons.Outlined.MoreVert,
                    label = "更多",
                    tint = inkColor,
                    onClick = { moreExpanded = true },
                )
                DropdownMenu(
                    expanded = moreExpanded,
                    onDismissRequest = { moreExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("复制摘录（含出处）", style = IgngTheme.type.bodyMedium) },
                        leadingIcon = {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            moreExpanded = false
                            onCopyWithSource()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("联网搜索「${selectedText.take(12)}」", style = IgngTheme.type.bodyMedium) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            moreExpanded = false
                            onWebSearch()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("举报本段内容", style = IgngTheme.type.bodyMedium) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            moreExpanded = false
                            onReport()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = IgngTheme.type.badge,
            color = tint,
            maxLines = 1,
        )
    }
}

/**
 * Invokes Android's native `ACTION_PROCESS_TEXT` (dictionary / translation apps installed on device),
 * falling back cleanly to web search in Custom Tabs if no system text-processor handles it.
 */
internal fun launchTextLookup(
    context: Context,
    query: String,
    isDark: Boolean,
) {
    val clean = query.trim()
    if (clean.isEmpty()) return
    val processIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_PROCESS_TEXT, clean)
        putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
    }
    val matches = context.packageManager.queryIntentActivities(processIntent, 0)
    if (matches.isNotEmpty()) {
        val chooser = Intent.createChooser(processIntent, "查词 / 翻译")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser); return }
    }
    launchWebSearch(context, clean, isDark)
}

internal fun launchWebSearch(
    context: Context,
    query: String,
    isDark: Boolean,
) {
    val clean = query.trim()
    if (clean.isEmpty()) return
    val encoded = URLEncoder.encode(clean, "UTF-8")
    IgngBrowserLauncher.openExternalUrl(context, "https://www.bing.com/search?q=$encoded", isDark)
}

internal fun launchTextShare(
    context: Context,
    formattedText: String,
) {
    val clean = formattedText.trim()
    if (clean.isEmpty()) return
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, clean)
    }
    val chooser = Intent.createChooser(sendIntent, "分享摘录")
    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }
}
