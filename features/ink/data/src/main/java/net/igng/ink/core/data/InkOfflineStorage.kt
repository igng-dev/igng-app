package net.igng.ink.core.data

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.igng.core.network.IgngJson
import net.igng.ink.core.model.InkDownloadQueueSnapshot
import net.igng.ink.core.model.InkDownloadTaskState
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkOfflineCatalog
import net.igng.ink.core.model.InkOfflineNodeRecord
import net.igng.ink.core.model.InkOfflineWorkManifest
import net.igng.ink.core.model.InkOfflineWorkSummary
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkWorkDetailDto

/**
 * App-private persistent offline library store for IGNG Ink.
 *
 * Stored under `context.noBackupFilesDir/igngink_offline_v2/<owner>/` (immune to OS `cacheDir` eviction,
 * excluded from Android Auto Backup, hidden from system media scanners via `.nomedia`, and
 * completely isolated from Settings' "清除缓存" action and account logout).
 */
class InkOfflineStorage(
    val rootDir: File,
    private val endpoints: InkSiteEndpoints = InkSiteEndpoints(),
    val mediaIndex: InkOfflineMediaIndex = InkOfflineMediaIndex(),
) {
    constructor(
        context: Context,
        endpoints: InkSiteEndpoints,
        ownerId: Long?,
    ) : this(
        rootDir = accountDirectory(context.applicationContext.noBackupFilesDir, ownerId),
        endpoints = endpoints,
    )

    private val json = IgngJson.instance
    private val catalogLock = Any()
    private val queueLock = Any()
    private val workLocks = ConcurrentHashMap<Int, Mutex>()

    private val _catalog = MutableStateFlow<Map<Int, InkOfflineWorkSummary>>(emptyMap())
    val catalog: StateFlow<Map<Int, InkOfflineWorkSummary>> = _catalog.asStateFlow()

    private val _completedNodesByWork = MutableStateFlow<Map<Int, Set<String>>>(emptyMap())
    val completedNodesByWork: StateFlow<Map<Int, Set<String>>> = _completedNodesByWork.asStateFlow()

    init {
        ensureRootInitialized()
    }

    private fun workMutex(workId: Int): Mutex = workLocks.computeIfAbsent(workId) { Mutex() }

    private fun ensureRootInitialized() {
        runCatching {
            if (!rootDir.exists()) rootDir.mkdirs()
            val nomedia = File(rootDir, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
    }

    private fun catalogFile(): File = File(rootDir, "catalog.json")
    private fun queueFile(): File = File(rootDir, "queue.json")
    private fun worksDir(): File = File(rootDir, "works")
    fun workDir(workId: Int): File = File(worksDir(), workId.toString())
    private fun manifestFile(workId: Int): File = File(workDir(workId), "manifest.json")
    private fun workDetailFile(workId: Int): File = File(workDir(workId), "work_detail.json")
    private fun nodesDir(workId: Int): File = File(workDir(workId), "nodes")
    private fun mediaDir(workId: Int): File = File(workDir(workId), "media")

    private fun nodeFile(workId: Int, nodeId: String): File =
        File(nodesDir(workId), "${sanitizeSegment(nodeId)}.json")

    fun mediaFile(workId: Int, mediaId: String): File {
        val clean = InkOfflineMediaKeys.normalizeMediaId(mediaId) ?: sanitizeSegment(mediaId)
        return File(mediaDir(workId), "${sanitizeSegment(clean)}.img")
    }

    /**
     * Fast synchronous hydration for cold start (`InkApplication.onCreate`) so offline bookshelf
     * items render on Frame 0 even in airplane mode.
     */
    fun hydrateSync() {
        ensureRootInitialized()
        val parsed = readCatalogBlocking()
        if (parsed != null) {
            _catalog.value = parsed.works
        } else {
            rebuildIndexesBlocking(cleanTempFiles = false)
        }
    }

    /**
     * Background startup sweep: cleans crashed `.tmp` files, hydrates per-work completed node sets,
     * and populates [mediaIndex] for all offline works.
     */
    suspend fun warmIndexesAndSweepTempFiles() = withContext(Dispatchers.IO) {
        ensureRootInitialized()
        rebuildIndexesBlocking(cleanTempFiles = true)
    }

    fun isNodeDownloaded(workId: Int, nodeId: String): Boolean =
        _completedNodesByWork.value[workId]?.contains(nodeId) == true

    fun downloadedNodeIds(workId: Int): Set<String> =
        _completedNodesByWork.value[workId].orEmpty()

    fun hasWork(workId: Int): Boolean = _catalog.value.containsKey(workId)

    fun totalStorageBytes(): Long = _catalog.value.values.sumOf { it.totalBytes }

    fun availableDeviceBytes(): Long {
        ensureRootInitialized()
        return runCatching { rootDir.usableSpace }.getOrDefault(0L)
    }

    fun hasValidMedia(workId: Int, mediaId: String): Boolean {
        val file = mediaFile(workId, mediaId)
        return file.isFile && file.length() > 0L
    }

    suspend fun readManifest(workId: Int): InkOfflineWorkManifest? = withContext(Dispatchers.IO) {
        readManifestBlocking(workId)
    }

    suspend fun readWorkDetail(workId: Int): InkWorkDetailDto? = withContext(Dispatchers.IO) {
        val file = workDetailFile(workId)
        if (!file.isFile) return@withContext null
        runCatching {
            json.decodeFromString(InkWorkDetailDto.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()?.takeIf { it.id == workId && it.permitsOffline }
    }

    suspend fun readWorkDetailRaw(workId: Int): String? =
        readWorkDetail(workId)?.let { json.encodeToString(InkWorkDetailDto.serializer(), it) }

    /** A new server decision always wins over the previously downloaded copy. */
    suspend fun reconcileAccess(workId: Int, work: InkWorkDetailDto) {
        val saved = readWorkDetail(workId)
        if (saved == null && !hasWork(workId)) return
        if (saved == null || work.id != workId || !work.permitsOffline ||
            saved.permitsProtectedOffline != work.permitsProtectedOffline ||
            saved.coverDelivery != work.coverDelivery ||
            saved.editionVersion != work.editionVersion || saved.revisionId != work.revisionId ||
            saved.coverUrl != work.coverUrl || saved.metadata.coverId != work.metadata.coverId ||
            saved.mediaDelivery != work.mediaDelivery || saved.mediaUrls != work.mediaUrls
        ) {
            deleteWork(workId)
            return
        }
        val revoked = (readManifest(workId)?.nodes?.keys ?: downloadedNodeIds(workId)).filterNot { work.canDownloadNode(it) }
        if (revoked.isNotEmpty()) deleteNodes(workId, revoked)
        if (work.permitsProtectedOffline && saved.protectedOfflineUntil != work.protectedOfflineUntil) {
            workMutex(workId).withLock {
                withContext(Dispatchers.IO) {
                    val manifest = readManifestBlocking(workId) ?: return@withContext
                    if (manifest.protectedOfflineUntil != saved.protectedOfflineUntil ||
                        manifest.editionVersion != work.editionVersion || manifest.revisionId != work.revisionId) return@withContext
                    writeTextAtomic(workDetailFile(workId), json.encodeToString(InkWorkDetailDto.serializer(), work))
                    persistManifestAndRefreshIndexesLocked(manifest.copy(protectedOfflineUntil = work.protectedOfflineUntil))
                }
            }
        }
    }

    /** A chapter ID can survive a text edit or a change of media access generation. */
    suspend fun reconcileNode(workId: Int, nodeId: String, node: InkNodeDetailDto) {
        if (!isNodeDownloaded(workId, nodeId) && readManifest(workId)?.nodes?.get(nodeId)?.complete != true) return
        val saved = readNode(workId, nodeId)
        if (saved == null || !node.permitsDownload(readWorkDetail(workId)?.permitsProtectedOffline == true) ||
            node.node.id != nodeId || node.redirectNodeId != null ||
            saved.editionVersion != node.editionVersion || saved.revisionId != node.revisionId ||
            saved.mediaDelivery != node.mediaDelivery || saved.mediaUrls != node.mediaUrls ||
            saved.pages != node.pages
        ) deleteNodes(workId, listOf(nodeId))
    }

    /**
     * Reads a downloaded chapter only when it is recorded as complete in the work manifest
     * (meaning its JSON and all referenced media files passed verification).
     */
    suspend fun readNode(workId: Int, nodeId: String): InkNodeDetailDto? = withContext(Dispatchers.IO) {
        val work = readWorkDetail(workId) ?: return@withContext null
        if (!work.canDownloadNode(nodeId)) return@withContext null
        val knownComplete = _completedNodesByWork.value[workId]
        if (knownComplete != null && nodeId !in knownComplete) return@withContext null
        if (knownComplete == null) {
            val manifest = readManifestBlocking(workId) ?: return@withContext null
            if (manifest.nodes[nodeId]?.complete != true) return@withContext null
        }
        val file = nodeFile(workId, nodeId)
        if (!file.isFile) return@withContext null
        runCatching {
            json.decodeFromString(InkNodeDetailDto.serializer(), file.readText(Charsets.UTF_8))
                .takeIf { it.node.id == nodeId && it.permitsDownload(work.permitsProtectedOffline) && it.editionVersion == work.editionVersion && it.redirectNodeId == null }
        }.getOrNull()
    }

    /**
     * Atomically writes one verified media asset under `works/<workId>/media/<mediaId>.img` and
     * registers it in [mediaIndex] only when the manifest commits the access deadline.
     */
    suspend fun writeMediaFileAtomic(
        workId: Int,
        mediaId: String,
        writer: suspend (tempFile: File) -> Long,
    ): File = withContext(Dispatchers.IO) {
        val cleanId = InkOfflineMediaKeys.normalizeMediaId(mediaId)
            ?: throw IllegalArgumentException("Invalid mediaId")
        val dir = mediaDir(workId)
        if (!dir.exists()) dir.mkdirs()
        val target = mediaFile(workId, cleanId)
        val tmp = File(dir, "${target.name}.${System.nanoTime()}.tmp")
        try {
            val written = writer(tmp)
            if (written <= 0L || !tmp.isFile || tmp.length() <= 0L) {
                tmp.delete()
                throw IllegalStateException("Media write produced empty file for $cleanId")
            }
            moveAtomically(tmp, target)
            target
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    /**
     * Persists the latest [InkWorkDetailDto] snapshot + updates manifest metadata (cover &
     * supplemental illustrations) without overwriting already-downloaded chapters.
     */
    suspend fun saveWorkDetailSnapshot(
        work: InkWorkDetailDto,
        downloadedByUserId: Long?,
        coverMediaId: String?,
        supplementalMediaIds: List<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): InkOfflineWorkManifest = workMutex(work.id).withLock {
        withContext(Dispatchers.IO) {
            require(work.permitsOffline && (!work.permitsProtectedOffline || downloadedByUserId != null)) {
                "当前账号没有该作品的离线权限"
            }
            val dir = workDir(work.id)
            if (!dir.exists()) dir.mkdirs()
            writeTextAtomic(
                target = workDetailFile(work.id),
                content = json.encodeToString(InkWorkDetailDto.serializer(), work),
            )

            val existing = readManifestBlocking(work.id)
            val readableCount = work.readableDirectoryNodes().size
            val cleanCoverId = InkOfflineMediaKeys.normalizeMediaId(coverMediaId)
            val cleanSupp = supplementalMediaIds
                .mapNotNull { InkOfflineMediaKeys.normalizeMediaId(it) }
                .distinct()

            val updated = (existing ?: InkOfflineWorkManifest(workId = work.id)).copy(
                type = work.type,
                title = work.title,
                authorName = work.author.displayName,
                visibility = work.visibility,
                protectedOfflineUntil = work.protectedOfflineUntil,
                downloadedByUserId = downloadedByUserId ?: existing?.downloadedByUserId,
                editionVersion = work.editionVersion.coerceAtLeast(1),
                revisionId = work.revisionId.coerceAtLeast(1),
                coverUrl = InkOfflineMediaCollector.collectCoverTarget(work, endpoints)?.primaryUrl,
                coverMediaId = cleanCoverId,
                supplementalMediaIds = cleanSupp,
                totalReadableCount = readableCount,
                latestKnownEditionVersion = maxOf(existing?.latestKnownEditionVersion ?: 0, work.editionVersion),
                latestKnownNodeCount = maxOf(existing?.latestKnownNodeCount ?: 0, readableCount),
                updatedAtMs = nowMs,
            )

            persistManifestAndRefreshIndexesLocked(updated)
            updated
        }
    }

    /**
     * Atomically saves a chapter payload and marks it `complete = true` inside `manifest.json`.
     * Verifies every referenced mediaId exists on disk before marking complete.
     */
    suspend fun saveCompleteNode(
        workId: Int,
        node: InkNodeDetailDto,
        nodeTitle: String,
        mediaIds: List<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): InkOfflineWorkManifest? = workMutex(workId).withLock {
        withContext(Dispatchers.IO) {
            val existing = checkNotNull(readManifestBlocking(workId)) { "离线内容已失效，请刷新作品" }
            val work = readWorkDetail(workId)
            require(work != null && work.canDownloadNode(node.node.id) && node.permitsDownload(work.permitsProtectedOffline) &&
                node.redirectNodeId == null && work.editionVersion == node.editionVersion) { "该章节仅支持在线阅读" }
            val cleanMediaIds = mediaIds.mapNotNull { InkOfflineMediaKeys.normalizeMediaId(it) }.distinct()
            val missing = cleanMediaIds.filterNot { hasValidMedia(workId, it) }
            if (missing.isNotEmpty()) {
                throw IllegalStateException("Cannot mark chapter ${node.node.id} complete: missing ${missing.size} media files")
            }

            val dir = nodesDir(workId)
            if (!dir.exists()) dir.mkdirs()
            val encoded = json.encodeToString(InkNodeDetailDto.serializer(), node)
            val targetNodeFile = nodeFile(workId, node.node.id)
            writeTextAtomic(targetNodeFile, encoded)

            val chapterMediaBytes = cleanMediaIds.sumOf { mid -> mediaFile(workId, mid).length() }
            val record = InkOfflineNodeRecord(
                nodeId = node.node.id,
                title = nodeTitle,
                editionVersion = node.editionVersion.coerceAtLeast(existing.editionVersion),
                mediaIds = cleanMediaIds,
                byteSize = targetNodeFile.length() + chapterMediaBytes,
                downloadedAtMs = nowMs,
                complete = true,
            )

            val nextNodes = existing.nodes.toMutableMap().apply { put(record.nodeId, record) }
            val updated = existing.copy(
                editionVersion = maxOf(existing.editionVersion, node.editionVersion),
                nodes = nextNodes,
                updatedAtMs = nowMs,
            )
            persistManifestAndRefreshIndexesLocked(updated)
            updated
        }
    }

    /**
     * Records newly observed server `editionVersion` / `nodeCount` for a downloaded work
     * (e.g. from bookshelf revalidation) so UI surfaces an "有新章可更新" badge without
     * wiping or altering existing offline chapters.
     */
    suspend fun recordObservedRemoteVersion(
        workId: Int,
        editionVersion: Int,
        nodeCount: Int,
    ) {
        if (!hasWork(workId)) return
        workMutex(workId).withLock {
            withContext(Dispatchers.IO) {
                val existing = readManifestBlocking(workId) ?: return@withContext
                val nextEdition = maxOf(existing.latestKnownEditionVersion, editionVersion)
                val nextCount = maxOf(existing.latestKnownNodeCount, nodeCount)
                if (nextEdition == existing.latestKnownEditionVersion && nextCount == existing.latestKnownNodeCount) {
                    return@withContext
                }
                val updated = existing.copy(
                    latestKnownEditionVersion = nextEdition,
                    latestKnownNodeCount = nextCount,
                )
                persistManifestAndRefreshIndexesLocked(updated)
            }
        }
    }

    /**
     * Deletes specific chapters from a downloaded work and garbage-collects any media files
     * no longer referenced by remaining chapters, cover, or supplemental assets.
     * Removes the entire work directory if no completed chapters remain.
     */
    suspend fun deleteNodes(workId: Int, nodeIds: Collection<String>) {
        val targetSet = nodeIds.filter { it.isNotBlank() }.toSet()
        if (targetSet.isEmpty()) return
        var deleteWholeWork = false
        workMutex(workId).withLock {
            withContext(Dispatchers.IO) {
                val existing = readManifestBlocking(workId) ?: return@withContext
                if (targetSet.none { it in existing.nodes }) return@withContext
                val nextNodes = existing.nodes.filterKeys { it !in targetSet }
                targetSet.forEach { nid -> runCatching { nodeFile(workId, nid).delete() } }
                if (nextNodes.values.none { it.complete }) {
                    deleteWholeWork = true
                    return@withContext
                }
                val updated = existing.copy(
                    nodes = nextNodes,
                    updatedAtMs = System.currentTimeMillis(),
                )
                val keepMediaFileNames = updated.allReferencedMediaIds()
                    .map { mediaFile(workId, it).name }
                    .toSet()
                mediaDir(workId).listFiles()?.forEach { file ->
                    if (file.isFile && file.name !in keepMediaFileNames) {
                        runCatching { file.delete() }
                    }
                }
                persistManifestAndRefreshIndexesLocked(updated)
            }
        }
        if (deleteWholeWork) {
            deleteWork(workId)
        }
    }

    suspend fun deleteWork(workId: Int) = workMutex(workId).withLock {
        withContext(Dispatchers.IO) {
            runCatching { workDir(workId).deleteRecursively() }
            mediaIndex.removeWork(workId)
            synchronized(catalogLock) {
                val nextCatalog = _catalog.value.toMutableMap().apply { remove(workId) }
                _catalog.value = nextCatalog
                val nextCompleted = _completedNodesByWork.value.toMutableMap().apply { remove(workId) }
                _completedNodesByWork.value = nextCompleted
                persistCatalogLocked(nextCatalog)
            }
        }
    }

    suspend fun deleteAllWorks() {
        val ids = _catalog.value.keys.toList()
        ids.forEach { deleteWork(it) }
        withContext(Dispatchers.IO) {
            runCatching { worksDir().deleteRecursively() }
            mediaIndex.clearAll()
            synchronized(catalogLock) {
                _catalog.value = emptyMap()
                _completedNodesByWork.value = emptyMap()
                persistCatalogLocked(emptyMap())
            }
        }
    }

    fun readQueueSnapshotBlocking(): List<InkDownloadTaskState> = synchronized(queueLock) {
        val file = queueFile()
        if (!file.isFile) return@synchronized emptyList()
        runCatching {
            json.decodeFromString(InkDownloadQueueSnapshot.serializer(), file.readText(Charsets.UTF_8)).tasks
        }.getOrDefault(emptyList())
    }

    fun saveQueueSnapshotBlocking(tasks: List<InkDownloadTaskState>) = synchronized(queueLock) {
        ensureRootInitialized()
        val encoded = json.encodeToString(
            InkDownloadQueueSnapshot.serializer(),
            InkDownloadQueueSnapshot(tasks = tasks),
        )
        writeTextAtomic(queueFile(), encoded)
    }

    private fun readCatalogBlocking(): InkOfflineCatalog? = synchronized(catalogLock) {
        val file = catalogFile()
        if (!file.isFile) return@synchronized null
        runCatching {
            json.decodeFromString(InkOfflineCatalog.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun readManifestBlocking(workId: Int): InkOfflineWorkManifest? {
        val file = manifestFile(workId)
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString(InkOfflineWorkManifest.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun rebuildIndexesBlocking(cleanTempFiles: Boolean) {
        if (cleanTempFiles) {
            rootDir.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".tmp") }
                .forEach { runCatching { it.delete() } }
        }
        val nextCatalog = LinkedHashMap<Int, InkOfflineWorkSummary>()
        val nextCompleted = HashMap<Int, Set<String>>()
        mediaIndex.clearAll()

        val dirs = worksDir().listFiles()?.filter { it.isDirectory }.orEmpty()
        for (dir in dirs) {
            val wid = dir.name.toIntOrNull() ?: continue
            val manifest = readManifestBlocking(wid) ?: continue
            // Re-verify that completed node files still exist on disk
            val verifiedNodes = manifest.nodes.filterValues { rec ->
                rec.complete && nodeFile(wid, rec.nodeId).isFile
            }
            val effectiveManifest = if (verifiedNodes.size == manifest.nodes.size) {
                manifest
            } else {
                manifest.copy(nodes = verifiedNodes).also {
                    writeTextAtomic(
                        manifestFile(wid),
                        json.encodeToString(InkOfflineWorkManifest.serializer(), it),
                    )
                }
            }
            val completedIds = effectiveManifest.completedNodeIds()
            if (completedIds.isEmpty() && !workDetailFile(wid).isFile) continue
            nextCompleted[wid] = completedIds
            nextCatalog[wid] = buildSummary(effectiveManifest)
            indexWorkMedia(effectiveManifest)
        }

        synchronized(catalogLock) {
            _catalog.value = nextCatalog
            _completedNodesByWork.value = nextCompleted
            persistCatalogLocked(nextCatalog)
        }
    }

    private fun persistManifestAndRefreshIndexesLocked(manifest: InkOfflineWorkManifest) {
        writeTextAtomic(
            manifestFile(manifest.workId),
            json.encodeToString(InkOfflineWorkManifest.serializer(), manifest),
        )
        indexWorkMedia(manifest)
        val summary = buildSummary(manifest)
        synchronized(catalogLock) {
            val nextCatalog = _catalog.value.toMutableMap()
            if (summary.downloadedNodeCount > 0 || workDetailFile(manifest.workId).isFile) {
                nextCatalog[manifest.workId] = summary
            } else {
                nextCatalog.remove(manifest.workId)
            }
            _catalog.value = nextCatalog
            val nextCompleted = _completedNodesByWork.value.toMutableMap()
            nextCompleted[manifest.workId] = manifest.completedNodeIds()
            _completedNodesByWork.value = nextCompleted
            persistCatalogLocked(nextCatalog)
        }
    }

    private fun indexWorkMedia(manifest: InkOfflineWorkManifest) {
        val wid = manifest.workId
        val mediaMap = HashMap<String, File>()
        manifest.allReferencedMediaIds().forEach { mid ->
            val file = mediaFile(wid, mid)
            if (file.isFile && file.length() > 0L) {
                mediaMap[mid] = file
            }
        }
        mediaIndex.replaceWorkEntries(wid, mediaMap, manifest.protectedOfflineUntil)
    }

    private fun buildSummary(manifest: InkOfflineWorkManifest): InkOfflineWorkSummary {
        val totalBytes = directorySizeBytes(workDir(manifest.workId))
        return InkOfflineWorkSummary(
            workId = manifest.workId,
            type = manifest.type,
            title = manifest.title,
            authorName = manifest.authorName,
            visibility = manifest.visibility,
            protectedOfflineUntil = manifest.protectedOfflineUntil,
            downloadedByUserId = manifest.downloadedByUserId,
            coverUrl = manifest.coverUrl,
            coverMediaId = manifest.coverMediaId,
            editionVersion = manifest.editionVersion,
            downloadedNodeCount = manifest.completedNodeIds().size,
            totalReadableCount = maxOf(manifest.totalReadableCount, manifest.latestKnownNodeCount),
            totalBytes = totalBytes,
            hasUpdate = manifest.hasAvailableUpdate(),
            updatedAtMs = manifest.updatedAtMs,
        )
    }

    private fun persistCatalogLocked(map: Map<Int, InkOfflineWorkSummary>) {
        ensureRootInitialized()
        val encoded = json.encodeToString(
            InkOfflineCatalog.serializer(),
            InkOfflineCatalog(works = map),
        )
        writeTextAtomic(catalogFile(), encoded)
    }

    private fun writeTextAtomic(target: File, content: String) {
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        moveAtomically(tmp, target)
    }

    private fun moveAtomically(tmp: File, target: File) {
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    private fun directorySizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { "item" }

    companion object {
        // Do not hydrate pre-migration files. They had neither account isolation nor access evidence.
        fun accountDirectory(parent: File, ownerId: Long?): File =
            File(File(parent, "igngink_offline_v2"), ownerId?.let { "user_$it" } ?: "guest")
    }
}
