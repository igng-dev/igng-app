package net.igng.bbs.feature.post

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import net.igng.core.markdown.MarkdownBlock
import net.igng.core.markdown.MarkdownDocument
import net.igng.core.markdown.MarkdownParser
import kotlin.math.roundToInt

// v1:<block hash>:<occurrence>:<nearest heading hash>:<offset per mille>.
// Web and Android both count UTF-16 code units, excluding whitespace.
internal class ReadingIndex(document: MarkdownDocument) {
    private val keys = mutableListOf<String>()
    private val headings = mutableListOf<String>()
    private val offsets = mutableListOf(0)

    init {
        var heading = "-"
        val repeats = mutableMapOf<String, Int>()
        document.blocks.forEach { block ->
            val plain = when (block) {
                is MarkdownBlock.Paragraph -> MarkdownParser.extractPlainText(block.inlines)
                is MarkdownBlock.Heading -> block.plainText
                is MarkdownBlock.CodeBlock -> block.code
                is MarkdownBlock.Image -> "@image"
                is MarkdownBlock.VideoEmbed -> "@video"
                is MarkdownBlock.Divider -> "@divider"
                is MarkdownBlock.Blockquote -> block.lines.joinToString("") { MarkdownParser.extractPlainText(it) }
                is MarkdownBlock.OrderedList -> block.items.joinToString("") { MarkdownParser.extractPlainText(it) }
                is MarkdownBlock.BulletList -> block.items.joinToString("") { MarkdownParser.extractPlainText(it) }
                is MarkdownBlock.TaskList -> block.items.joinToString("") { MarkdownParser.extractPlainText(it.inlines) }
                is MarkdownBlock.Table -> (block.headers + block.rows.flatten()).joinToString("") { MarkdownParser.extractPlainText(it) }
            }.filterNot { it.isWhitespace() }
            val hash = plain.hashCode().toUInt().toString(36)
            val occurrence = repeats[hash] ?: 0
            repeats[hash] = occurrence + 1
            if (block is MarkdownBlock.Heading) heading = hash
            keys += "$hash:$occurrence"
            headings += heading
            val weight = if (block is MarkdownBlock.Image || block is MarkdownBlock.VideoEmbed) 240 else plain.length.coerceAtLeast(1)
            offsets += offsets.last() + weight
        }
    }

    fun sample(list: LazyListState, header: Int): ReadingPoint? {
        val info = list.layoutInfo
        val line = info.viewportEndOffset / 4
        val blocks = info.visibleItemsInfo.filter { it.index - header in keys.indices && it.offset < info.viewportEndOffset && it.offset + it.size > 0 }
        val last = blocks.lastOrNull() ?: return null
        val first = blocks.first()
        if (last.offset + last.size < line && first.offset < 0) return null
        val block = blocks.lastOrNull { it.offset <= line } ?: first
        val i = block.index - header
        val delta = ((line - block.offset).toFloat() / block.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val end = last.index == header + keys.lastIndex && last.offset + last.size <= info.viewportEndOffset
        val fraction = (offsets[i] + delta * (offsets[i + 1] - offsets[i])) / offsets.last()
        val pct = if (end) 100 else (fraction * 100).roundToInt().coerceIn(0, 99)
        return ReadingPoint(pct, "v1:${keys[i]}:${headings[i]}:${(delta * 1000).roundToInt()}", end)
    }

    suspend fun restore(list: LazyListState, header: Int, point: ReadingPoint) {
        if (keys.isEmpty()) return
        val parts = point.anchor?.split(':')?.takeIf { it.size == 5 && it[0] == "v1" }
        val exact = parts?.let { keys.indexOf(it[1] + ":" + it[2]) } ?: -1
        val heading = parts?.let { p -> keys.indexOfFirst { it.startsWith(p[3] + ":") } } ?: -1
        val position = point.percent.coerceIn(0, 100) * offsets.last() / 100f
        val i = when {
            exact >= 0 -> exact
            heading >= 0 -> heading
            else -> offsets.indexOfLast { it <= position }.coerceIn(keys.indices)
        }
        val delta = when {
            exact >= 0 -> (parts?.last()?.toIntOrNull() ?: 0).coerceIn(0, 1000) / 1000f
            heading >= 0 -> 0f
            else -> (position - offsets[i]) / (offsets[i + 1] - offsets[i])
        }
        list.scrollToItem(header + i)
        withFrameNanos { }
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == header + i } ?: return
        if (!list.isScrollInProgress) list.scrollToItem(header + i, (delta * item.size).roundToInt() - list.layoutInfo.viewportEndOffset / 4)
    }
}
