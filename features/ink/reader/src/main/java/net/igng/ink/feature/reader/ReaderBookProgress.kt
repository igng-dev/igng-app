package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkWorkDetailDto
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Snapshot of linear book-wide reading progress at a specific position.
 *
 * Distinct from [net.igng.ink.core.model.InkReadingQualificationDto.percent], which tracks
 * historical cumulative unit coverage for review qualification rather than current linear position.
 */
@Immutable
internal data class BookProgressSnapshot(
    val percent: Double,
    val percentText: String,
    val inSequence: Boolean,
)

/**
 * Precomputed prefix-sum index over a work's readable sequence so book-wide percentage lookups
 * during page turns, simulation curls, and scrolling run in O(1) with zero allocations.
 *
 * Mirrors the web reader (`apps/ink/components/Reader.js`):
 * - Novels weight each chapter by published `chars` when available, falling back to equal weight.
 * - Comics weight each episode by `image_count` (or child `BODY/IMAGE` node counts), falling back
 *   to equal weight when counts are absent.
 */
@Immutable
internal class BookProgressIndex private constructor(
    val nodeCount: Int,
    private val indexByNodeId: Map<String, Int>,
    private val weights: LongArray,
    private val prefixWeights: LongArray,
) {
    val totalWeight: Long
        get() = prefixWeights.lastOrNull() ?: 0L

    fun resolveNodeIndex(nodeId: String?, fallbackIndex: Int = -1): Int {
        val byId = nodeId?.takeIf { it.isNotBlank() }?.let { indexByNodeId[it] }
        if (byId != null) return byId
        return fallbackIndex.takeIf { it in 0 until nodeCount } ?: -1
    }

    /**
     * Computes linear book-wide reading progress for [nodeId] / [chapterIndex] and intra-chapter
     * [chapterRatio] in `[0.0, 1.0]`.
     */
    fun compute(
        nodeId: String?,
        chapterIndex: Int,
        chapterRatio: Double,
        atEndOfChapter: Boolean,
        hasNextChapter: Boolean,
    ): BookProgressSnapshot {
        val safeRatio = if (chapterRatio.isFinite()) chapterRatio.coerceIn(0.0, 1.0) else 0.0
        val resolvedIdx = resolveNodeIndex(nodeId, chapterIndex)
        if (resolvedIdx in 0 until nodeCount && totalWeight > 0L) {
            val prevWeight = prefixWeights[resolvedIdx].toDouble()
            val curWeight = weights[resolvedIdx].toDouble()
            val rawPct = ((prevWeight + curWeight * safeRatio) / totalWeight.toDouble()) * 100.0
            val clamped = rawPct.coerceIn(0.0, 100.0)
            val atEndOfBook = !hasNextChapter && resolvedIdx == nodeCount - 1 && atEndOfChapter
            return BookProgressSnapshot(
                percent = if (atEndOfBook) 100.0 else clamped,
                percentText = formatBookPercent(clamped, atEndOfBook = atEndOfBook),
                inSequence = true,
            )
        }
        val clamped = (safeRatio * 100.0).coerceIn(0.0, 100.0)
        val atEndFallback = !hasNextChapter && atEndOfChapter && clamped >= 99.5
        return BookProgressSnapshot(
            percent = if (atEndFallback) 100.0 else clamped,
            percentText = formatBookPercent(clamped, atEndOfBook = atEndFallback),
            inSequence = false,
        )
    }

    /**
     * Computes progress for a paginated novel page. When [pageCount] is `null` (transient
     * cross-chapter first-page preview before full pagination completes), anchors cleanly at
     * the chapter start (`ratio = 0.0`) so progress never disappears or jumps backward.
     */
    fun computePagedNovel(
        nodeId: String?,
        chapterIndex: Int,
        pageIndex: Int,
        pageCount: Int?,
        hasNextChapter: Boolean,
    ): BookProgressSnapshot {
        val validCount = pageCount?.takeIf { it > 0 }
        val ratio = if (validCount != null) {
            val clampedPage = pageIndex.coerceIn(0, validCount - 1)
            (clampedPage + 1).toDouble() / validCount.toDouble()
        } else {
            0.0
        }
        val atEndOfChapter = validCount != null && pageIndex >= validCount - 1
        return compute(
            nodeId = nodeId,
            chapterIndex = chapterIndex,
            chapterRatio = ratio,
            atEndOfChapter = atEndOfChapter,
            hasNextChapter = hasNextChapter,
        )
    }

    /**
     * Computes progress for a comic page inside an episode (`pageIndex` in `0 until pageCount`).
     */
    fun computeComicPage(
        episodeNodeId: String?,
        episodeIndex: Int,
        pageIndex: Int,
        pageCount: Int,
        hasNextEpisode: Boolean,
    ): BookProgressSnapshot {
        val validCount = pageCount.coerceAtLeast(1)
        val clampedPage = pageIndex.coerceIn(0, validCount - 1)
        val ratio = (clampedPage + 1).toDouble() / validCount.toDouble()
        return compute(
            nodeId = episodeNodeId,
            chapterIndex = episodeIndex,
            chapterRatio = ratio,
            atEndOfChapter = clampedPage >= validCount - 1,
            hasNextChapter = hasNextEpisode,
        )
    }

    /**
     * Start-of-chapter book percentage shown when scrubbing the bottom chapter slider.
     */
    fun chapterStartPercentText(index: Int): String? {
        if (index !in 0 until nodeCount || totalWeight <= 0L) return null
        val pct = (prefixWeights[index].toDouble() / totalWeight.toDouble()) * 100.0
        return formatBookPercent(pct.coerceIn(0.0, 100.0), atEndOfBook = false)
    }

    companion object {
        val Empty = BookProgressIndex(
            nodeCount = 0,
            indexByNodeId = emptyMap(),
            weights = LongArray(0),
            prefixWeights = LongArray(1),
        )

        fun fromWork(work: InkWorkDetailDto?): BookProgressIndex {
            if (work == null) return Empty
            return fromNodes(
                allNodes = work.nodes,
                readableNodes = work.readableDirectoryNodes(),
                isGallery = work.isGallery,
            )
        }

        fun fromNodes(
            allNodes: List<InkDirectoryNodeDto>,
            readableNodes: List<InkDirectoryNodeDto>,
            isGallery: Boolean,
        ): BookProgressIndex {
            if (readableNodes.isEmpty()) return Empty
            val count = readableNodes.size
            val raw = IntArray(count)
            var hasPositiveWeight = false

            if (!isGallery) {
                for (i in 0 until count) {
                    val chars = (readableNodes[i].chars ?: 0).coerceAtLeast(0)
                    raw[i] = chars
                    if (chars > 0) hasPositiveWeight = true
                }
            } else {
                val childImageCounts = HashMap<String, Int>()
                for (node in allNodes) {
                    val parent = node.parentId
                    if (node.space == "BODY" && node.kind == "IMAGE" && !parent.isNullOrBlank()) {
                        childImageCounts[parent] = (childImageCounts[parent] ?: 0) + 1
                    }
                }
                for (i in 0 until count) {
                    val node = readableNodes[i]
                    val explicit = (node.imageCount ?: 0).coerceAtLeast(0)
                    val resolved = if (explicit > 0) explicit else (childImageCounts[node.id] ?: 0)
                    raw[i] = resolved
                    if (resolved > 0) hasPositiveWeight = true
                }
            }

            val weights = LongArray(count)
            val prefix = LongArray(count + 1)
            val indexById = HashMap<String, Int>(count)
            for (i in 0 until count) {
                val w = if (hasPositiveWeight) raw[i].coerceAtLeast(1).toLong() else 1L
                weights[i] = w
                prefix[i + 1] = prefix[i] + w
                val id = readableNodes[i].id
                if (id.isNotBlank() && !indexById.containsKey(id)) {
                    indexById[id] = i
                }
            }
            return BookProgressIndex(
                nodeCount = count,
                indexByNodeId = indexById,
                weights = weights,
                prefixWeights = prefix,
            )
        }
    }
}

internal fun formatBookPercent(percent: Double, atEndOfBook: Boolean): String {
    val safe = if (percent.isFinite()) percent.coerceIn(0.0, 100.0) else 0.0
    return when {
        atEndOfBook || safe >= 99.95 -> "100%"
        safe <= 0.0 -> "0.0%"
        safe < 0.1 -> "0.1%"
        else -> String.format(Locale.US, "%.1f%%", safe)
    }
}

internal fun formatNovelPagedFooterProgress(
    snapshot: BookProgressSnapshot,
    pageIndex: Int,
    pageCount: Int?,
): String {
    val validCount = pageCount?.takeIf { it > 0 }
    if (validCount == null) {
        return if (snapshot.inSequence) "全书 ${snapshot.percentText}" else ""
    }
    val displayPage = pageIndex.coerceIn(0, validCount - 1) + 1
    return if (snapshot.inSequence) {
        "全书 ${snapshot.percentText} · $displayPage/${validCount}页"
    } else {
        "$displayPage/${validCount}页"
    }
}

internal fun formatNovelEssayFooterProgress(
    snapshot: BookProgressSnapshot,
    label: String,
): String = if (snapshot.inSequence) {
    "全书 ${snapshot.percentText} · $label"
} else {
    label
}

internal fun formatNovelScrollFooterProgress(
    snapshot: BookProgressSnapshot,
    chapterIndex: Int,
    totalChapters: Int,
    chapterRatio: Double,
): String {
    if (snapshot.inSequence && totalChapters > 0) {
        val displayChapter = chapterIndex.coerceIn(0, totalChapters - 1) + 1
        return "全书 ${snapshot.percentText} · 第 $displayChapter/${totalChapters} 章"
    }
    val safePct = ((if (chapterRatio.isFinite()) chapterRatio else 0.0).coerceIn(0.0, 1.0) * 100.0).roundToInt()
    return "本章 $safePct%"
}

internal fun formatComicFooterProgress(
    snapshot: BookProgressSnapshot,
    pageIndex: Int,
    pageCount: Int,
    rtl: Boolean = false,
): String {
    val validCount = pageCount.coerceAtLeast(1)
    val displayPage = pageIndex.coerceIn(0, validCount - 1) + 1
    val rtlSuffix = if (rtl) " · 日漫" else ""
    return if (snapshot.inSequence) {
        "全书 ${snapshot.percentText} · $displayPage/$validCount$rtlSuffix"
    } else {
        "$displayPage / $validCount$rtlSuffix"
    }
}
