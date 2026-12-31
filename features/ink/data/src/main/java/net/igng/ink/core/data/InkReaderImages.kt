package net.igng.ink.core.data

import coil3.intercept.Interceptor
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageResult
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private const val READER_SCHEME = "ink-reader:"

/**
 * The visit owns compressed bytes, not the recycled LazyColumn/Pager cells. Only the
 * working set of bitmaps lives in Coil's bounded LRU. URLs and permits stay in memory.
 */
class InkReaderImages internal constructor(
    directory: () -> File,
    private val active: () -> Boolean,
    private val localCopy: Boolean,
    private val offline: suspend (String) -> File?,
    private val fetch: suspend (String, File) -> Unit,
) {
    internal val id = UUID.randomUUID().toString()
    internal val prefix = "$READER_SCHEME$id:"
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)
    private val slots = Semaphore(4)
    private val files = ConcurrentHashMap<String, Deferred<File>>()
    private val folder = lazy { File(directory(), id) }

    // Preserve the entire delivery URL including edition, node, generation and warning variant.
    fun model(url: String): String = prefix + url

    internal fun checkActive() {
        if (!job.isActive || !active()) throw IOException("阅读会话已结束")
    }

    internal suspend fun resolve(url: String): File = withContext(Dispatchers.IO) {
        checkActive()
        offline(url)?.let { return@withContext it }
        if (localCopy) throw IOException("图片尚未下载到本机")
        val result = files.compute(url) { _, previous ->
            // Leaving composition cancels this cell's await, not a shared read in progress.
            previous?.takeUnless { it.isCancelled } ?: scope.async(start = CoroutineStart.LAZY) {
                slots.withPermit {
                    checkActive()
                    val root = folder.value
                    root.mkdirs()
                    val file = File.createTempFile("page-", ".img", root)
                    try {
                        fetch(url, file)
                        ensureActive()
                        checkActive()
                        file
                    } catch (failure: Throwable) {
                        file.delete()
                        throw failure
                    }
                }
            }
        }
        val file = checkNotNull(result).await()
        checkActive()
        if (!file.isFile || file.length() == 0L) {
            files.remove(url, result)
            throw IOException("临时图片已清除")
        }
        file
    }

    internal suspend fun invalidate(url: String, file: File) = withContext(Dispatchers.IO) {
        // Decode failures can invalidate a temporary file, never a user download.
        if (folder.isInitialized() && file.parentFile == folder.value) {
            files.remove(url)
            file.delete()
        }
    }

    internal fun stop() = job.cancel()

    internal suspend fun cleanup() {
        job.join()
        files.clear()
        if (folder.isInitialized()) folder.value.deleteRecursively()
    }
}

/** Only explicit reader models participate. Covers, feeds and new visits still reauthorize. */
class InkReaderImageInterceptor internal constructor(
    private val container: InkAppContainer,
    private val fetcher: InkMediaFileFetcher,
) : Interceptor {
    private val sessions = ConcurrentHashMap<String, InkReaderImages>()
    private val root by lazy {
        // First use in this process also clears unreferenced files from a process death.
        File(container.appContext.cacheDir, "ink_reader_visits").apply { deleteRecursively() }
    }

    fun create(localCopy: Boolean): InkReaderImages {
        val owner = container.activeUserIdOrNull()
        val epoch = container.sessionEpoch.value
        val storage = container.offlineStorage
        return InkReaderImages(
            directory = { root },
            active = { owner == container.activeUserIdOrNull() && epoch == container.sessionEpoch.value },
            localCopy = localCopy,
            offline = storage::downloadedImage,
            fetch = { url, file -> fetcher.fetch(url, file) },
        )
    }

    fun attach(images: InkReaderImages) {
        sessions[images.id] = images
    }

    fun detach(images: InkReaderImages) {
        sessions.remove(images.id)
        images.stop()
        container.appScope.launch {
            images.cleanup()
            container.imageLoader.memoryCache?.let { memory ->
                memory.keys.filter { it.key.startsWith(images.prefix) }.forEach { memory.remove(it) }
            }
        }
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val model = request.data as? String ?: return chain.proceed()
        if (!model.startsWith(READER_SCHEME)) return chain.proceed()
        val id = model.removePrefix(READER_SCHEME).substringBefore(':')
        val session = sessions[id] ?: throw IOException("阅读会话已结束")
        val url = model.removePrefix(session.prefix)
        val file = session.resolve(url)
        val local = request.newBuilder()
            .data(file)
            .memoryCacheKey(session.prefix + file.absolutePath)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = chain.withRequest(local).proceed()
        session.checkActive()
        if (result is ErrorResult) session.invalidate(url, file)
        return result
    }
}

internal class InkMediaFileFetcher(
    private val client: OkHttpClient,
    private val cooldown: InkMediaCooldown,
) {
    suspend fun fetch(url: String, target: File, cover: Boolean = false) {
        val request = Request.Builder().url(url).get().build()
        repeat(2) { attempt ->
            cooldown.awaitReady()
            // Cancelling a visit or thumbnail must also interrupt a blocked socket read.
            val retry = suspendCancellableCoroutine<Boolean> { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                continuation.resumeWith(runCatching {
                    call.execute().use { response ->
                        // The shared media client records Retry-After before we get a 429.
                        if (response.code == 429 && attempt == 0) true
                        else {
                            if (cover && (
                                    response.request.url != request.url ||
                                        response.header("X-IGNG-Image-State") != "IMAGE"
                                    )
                            ) {
                                throw IOException("封面暂不可查看")
                            }
                            response.copyImageTo(target)
                            false
                        }
                    }
                })
            }
            if (!retry) return
        }
    }

    private fun Response.copyImageTo(target: File) {
        if (!isSuccessful) throw IOException("图片加载失败 ($code)")
        val source = body ?: throw IOException("图片为空")
        val expected = source.contentLength()
        val head = peekBody(16L).bytes()
        if (!InkOfflineMediaCollector.isValidImagePayload(header("Content-Type"), head, head.size)) {
            throw IOException("图片格式无效")
        }
        val size = source.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        if (size <= 0 || (expected >= 0 && expected != size)) throw IOException("图片不完整")
    }
}
