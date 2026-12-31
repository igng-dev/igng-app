package net.igng.ink.core.model

import kotlinx.serialization.Serializable

/**
 * Per-chapter offline download record persisted inside a work's `manifest.json`.
 * A chapter is only considered readable offline when [complete] is true (both chapter JSON
 * and every referenced image in [mediaIds] have been atomically persisted and verified).
 */
@Serializable
data class InkOfflineNodeRecord(
    val nodeId: String,
    val title: String = "",
    val editionVersion: Int = 1,
    val mediaIds: List<String> = emptyList(),
    val byteSize: Long = 0L,
    val downloadedAtMs: Long = 0L,
    val complete: Boolean = false,
)

/**
 * Full per-work offline manifest persisted at `works/<workId>/manifest.json`.
 */
@Serializable
data class InkOfflineWorkManifest(
    val workId: Int,
    val type: String = "MANUSCRIPT",
    val title: String = "",
    val authorName: String = "",
    val visibility: String = "PUBLIC",
    val downloadedByUserId: Long? = null,
    val protectedOfflineUntil: Long? = null,
    val editionVersion: Int = 1,
    val revisionId: Int = 1,
    val coverUrl: String? = null,
    val coverMediaId: String? = null,
    val supplementalMediaIds: List<String> = emptyList(),
    val totalReadableCount: Int = 0,
    val latestKnownEditionVersion: Int = 0,
    val latestKnownNodeCount: Int = 0,
    val nodes: Map<String, InkOfflineNodeRecord> = emptyMap(),
    val updatedAtMs: Long = 0L,
) {
    val isGallery: Boolean get() = type == "GALLERY"

    fun completedNodeIds(): Set<String> =
        nodes.values.asSequence().filter { it.complete }.map { it.nodeId }.toSet()

    fun allReferencedMediaIds(): Set<String> = buildSet {
        coverMediaId?.takeIf { it.isNotBlank() }?.let { add(it) }
        supplementalMediaIds.filter { it.isNotBlank() }.forEach { add(it) }
        nodes.values.forEach { rec ->
            rec.mediaIds.filter { it.isNotBlank() }.forEach { add(it) }
        }
    }

    fun hasAvailableUpdate(): Boolean {
        val editionAdvanced = latestKnownEditionVersion > 0 && latestKnownEditionVersion > editionVersion
        val countAdvanced = latestKnownNodeCount > 0 &&
            (latestKnownNodeCount > totalReadableCount || latestKnownNodeCount > completedNodeIds().size)
        return editionAdvanced || countAdvanced
    }
}

/**
 * Lightweight summary entry stored in `catalog.json` for fast synchronous startup hydration.
 */
@Serializable
data class InkOfflineWorkSummary(
    val workId: Int,
    val type: String = "MANUSCRIPT",
    val title: String = "",
    val authorName: String = "",
    val visibility: String = "PUBLIC",
    val downloadedByUserId: Long? = null,
    val protectedOfflineUntil: Long? = null,
    val coverUrl: String? = null,
    val coverMediaId: String? = null,
    val editionVersion: Int = 1,
    val downloadedNodeCount: Int = 0,
    val totalReadableCount: Int = 0,
    val totalBytes: Long = 0L,
    val hasUpdate: Boolean = false,
    val updatedAtMs: Long = 0L,
) {
    val isGallery: Boolean get() = type == "GALLERY"
}

@Serializable
data class InkOfflineCatalog(
    val version: Int = 1,
    val works: Map<Int, InkOfflineWorkSummary> = emptyMap(),
)

@Serializable
enum class InkDownloadStatus {
    QUEUED,
    PREPARING,
    DOWNLOADING,
    PAUSED,
    WAITING_WIFI,
    COMPLETED,
    PARTIAL_FAILED,
    CANCELED,
}

/**
 * Live progress & persistent queue snapshot for one work's offline download job.
 */
@Serializable
data class InkDownloadTaskState(
    val workId: Int,
    val workTitle: String = "",
    val workType: String = "MANUSCRIPT",
    val status: InkDownloadStatus = InkDownloadStatus.QUEUED,
    val targetNodeIds: List<String> = emptyList(),
    val completedNodeIds: List<String> = emptyList(),
    val failedNodeIds: List<String> = emptyList(),
    val skippedNodeIds: List<String> = emptyList(),
    val completedMediaCount: Int = 0,
    val totalMediaCount: Int = 0,
    val downloadedBytes: Long = 0L,
    val allowMeteredOnce: Boolean = false,
    val forceUpdateExisting: Boolean = false,
    val errorMessage: String? = null,
    val updatedAtMs: Long = 0L,
) {
    val isActive: Boolean
        get() = status == InkDownloadStatus.QUEUED ||
            status == InkDownloadStatus.PREPARING ||
            status == InkDownloadStatus.DOWNLOADING ||
            status == InkDownloadStatus.WAITING_WIFI

    val isTerminal: Boolean
        get() = status == InkDownloadStatus.COMPLETED ||
            status == InkDownloadStatus.CANCELED

    val totalTargetCount: Int get() = targetNodeIds.size
    val doneCount: Int get() = completedNodeIds.size + skippedNodeIds.size

    val progressFraction: Float
        get() = when {
            status == InkDownloadStatus.COMPLETED -> 1f
            totalTargetCount <= 0 -> 0f
            totalMediaCount > 0 -> {
                val chapterWeight = doneCount.toFloat() / totalTargetCount.toFloat()
                val mediaWeight = completedMediaCount.toFloat() / totalMediaCount.toFloat()
                ((chapterWeight * 0.4f) + (mediaWeight * 0.6f)).coerceIn(0f, 1f)
            }
            else -> (doneCount.toFloat() / totalTargetCount.toFloat()).coerceIn(0f, 1f)
        }
}

@Serializable
data class InkDownloadQueueSnapshot(
    val version: Int = 1,
    val tasks: List<InkDownloadTaskState> = emptyList(),
)

/**
 * Estimate displayed inside the chapter download picker sheet before enqueueing a task.
 */
data class InkOfflineDownloadEstimate(
    val selectedCount: Int,
    val toDownloadCount: Int,
    val alreadyDownloadedCount: Int,
    val skippedBannedCount: Int,
    val estimatedImageCount: Int,
    val estimatedBytes: Long,
) {
    companion object {
        private const val AVG_NOVEL_CHAPTER_BYTES = 18_000L
        private const val AVG_COMIC_PAGE_BYTES = 280_000L

        fun estimate(
            work: InkWorkDetailDto,
            selectedNodeIds: Collection<String>,
            alreadyDownloadedIds: Set<String>,
            forceRedownload: Boolean = false,
        ): InkOfflineDownloadEstimate {
            val nodeMap = work.nodes.associateBy { it.id }
            var toDownload = 0
            var alreadyDownloaded = 0
            var skippedBanned = 0
            var images = 0
            var bytes = 0L
            for (nid in selectedNodeIds.distinct()) {
                val node = nodeMap[nid] ?: continue
                if (work.reviews[nid]?.level == "BANNED") {
                    skippedBanned++
                    continue
                }
                if (!forceRedownload && nid in alreadyDownloadedIds) {
                    alreadyDownloaded++
                    continue
                }
                toDownload++
                val imgCount = (node.imageCount ?: 0).coerceAtLeast(0)
                if (work.isGallery) {
                    val effectivePages = if (imgCount > 0) imgCount else 18
                    images += effectivePages
                    bytes += effectivePages * AVG_COMIC_PAGE_BYTES
                } else {
                    val chars = (node.chars ?: 0).coerceAtLeast(0)
                    bytes += if (chars > 0) (chars * 3L).coerceAtLeast(6_000L) else AVG_NOVEL_CHAPTER_BYTES
                    if (imgCount > 0) {
                        images += imgCount
                        bytes += imgCount * AVG_COMIC_PAGE_BYTES
                    }
                }
            }
            return InkOfflineDownloadEstimate(
                selectedCount = selectedNodeIds.distinct().size,
                toDownloadCount = toDownload,
                alreadyDownloadedCount = alreadyDownloaded,
                skippedBannedCount = skippedBanned,
                estimatedImageCount = images,
                estimatedBytes = bytes,
            )
        }
    }
}

/**
 * Pending bookmark deletion queued while offline so cloud deletes reconcile on reconnect.
 */
@Serializable
data class InkPendingBookmarkDelete(
    val workId: Int,
    val bookmarkId: Long,
    val createdAtMs: Long = System.currentTimeMillis(),
)
