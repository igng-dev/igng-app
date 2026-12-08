package net.igng.ink.core.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import net.igng.core.network.IgngHttpClient
import net.igng.core.network.IgngJson
import net.igng.ink.core.model.InkReadingSseEventDto
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Lightweight OkHttp SSE subscriber for `/api/v1/ink/works/{work_id}/reading/events`.
 * Shares [IgngHttpClient.mediaOkHttpClient]'s trusted-host Bearer auth, headers, and 401 refresh
 * pipeline while disabling the read timeout so long-lived event streams stay open cleanly.
 */
class InkReadingEventStream(
    private val httpClient: IgngHttpClient,
    private val json: Json = IgngJson.instance,
) {
    private val sseOkHttpClient: OkHttpClient by lazy {
        httpClient.mediaOkHttpClient.newBuilder()
            .readTimeout(0L, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun observeWork(
        workId: Int,
        deviceId: String,
        sinceSeqProvider: () -> Long,
        onServerTime: (Long) -> Unit = {},
    ): Flow<InkReadingSseEventDto> = flow {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            val sinceSeq = sinceSeqProvider().coerceAtLeast(0L)
            val base = httpClient.endpoints.apiV1Base.trimEnd('/')
            val url = "$base/ink/works/$workId/reading/events?device_id=$deviceId&since_seq=$sinceSeq"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            var shouldReconnectQuickly = false
            val call = sseOkHttpClient.newCall(req)
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        // Stop retrying aggressively on auth/not-found errors
                        if (response.code == 401 || response.code == 403 || response.code == 404) {
                            delay(30_000L)
                        }
                        throw IOException("SSE HTTP ${response.code}")
                    }
                    attempt = 0
                    val source = response.body?.source() ?: throw IOException("Empty SSE body")
                    var eventName = ""
                    val dataLines = StringBuilder()

                    while (currentCoroutineContext().isActive) {
                        val line = source.readUtf8Line() ?: break
                        if (line.isEmpty()) {
                            if (dataLines.isNotEmpty()) {
                                val payload = dataLines.toString().trim()
                                dataLines.setLength(0)
                                when (eventName) {
                                    "reading_update" -> {
                                        runCatching {
                                            json.decodeFromString(InkReadingSseEventDto.serializer(), payload)
                                        }.getOrNull()?.let { ev ->
                                            if (ev.serverTimeMs > 0L) onServerTime(ev.serverTimeMs)
                                            emit(ev)
                                        }
                                    }
                                    "reconnect" -> {
                                        shouldReconnectQuickly = true
                                    }
                                }
                            }
                            eventName = ""
                            continue
                        }
                        if (line.startsWith(":")) continue
                        when {
                            line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> {
                                if (dataLines.isNotEmpty()) dataLines.append('\n')
                                dataLines.append(line.removePrefix("data:").trimStart())
                            }
                        }
                        if (shouldReconnectQuickly) break
                    }
                }
            } catch (_: Exception) {
                // Reconnect with bounded exponential backoff below
            } finally {
                call.cancel()
            }

            if (!currentCoroutineContext().isActive) break
            val backoffMs = if (shouldReconnectQuickly) {
                400L
            } else {
                val exp = (1000L shl attempt.coerceAtMost(5)).coerceAtMost(30_000L)
                attempt++
                exp
            }
            delay(backoffMs)
        }
    }.flowOn(Dispatchers.IO)
}
