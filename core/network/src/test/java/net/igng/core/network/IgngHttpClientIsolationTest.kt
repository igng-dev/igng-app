package net.igng.core.network

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import net.igng.core.model.IgngCoreEndpoints
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IgngHttpClientIsolationTest {

    @Serializable
    private data class PingDto(val ok: Boolean = true)

    private val testEndpoints = object : IgngCoreEndpoints {
        override val apiRoot: String = "https://www.igng.net"
        override val ssoRoot: String = "https://sso.igng.net"
    }

    private fun buildClient(
        token: String? = "live-user-token",
        extraInterceptor: Interceptor? = null,
    ): IgngHttpClient = IgngHttpClient(
        config = IgngClientConfig(
            clientId = "igng_test_android",
            clientVersion = "3.14.0",
            userAgent = "IGNGTest-Android/3.14.0",
            endpoints = testEndpoints,
        ),
        deviceIdProvider = { "dev_isolation_test_01" },
        tokenProvider = { token },
        extraInterceptor = extraInterceptor,
    )

    @Test
    fun downloadStreamsToDestinationAndLeavesExistingFileAloneOnError() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("download").toFile()
        try {
            val file = java.io.File(dir, "book")
            val bytes = ByteArray(65537) { it.toByte() }
            var status = 200
            val client = buildClient { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("fixture").body(bytes.toResponseBody()).build()
            }
            val url = client.buildUrl("file")
            client.downloadToFile(url, file)
            assertTrue(file.readBytes().contentEquals(bytes))
            status = 404
            assertTrue(runCatching { client.downloadToFile(url, file) }.isFailure)
            assertTrue(file.readBytes().contentEquals(bytes))
            assertEquals(listOf("book"), dir.list()?.toList())
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun apiAndMediaClientsHaveIsolatedDispatchersAndConnectionPools() {
        val client = buildClient()
        assertNotSame(client.okHttpClient.dispatcher, client.mediaOkHttpClient.dispatcher)
        assertNotSame(client.okHttpClient.connectionPool, client.mediaOkHttpClient.connectionPool)
        assertEquals(8, client.okHttpClient.dispatcher.maxRequestsPerHost)
        assertEquals(12, client.mediaOkHttpClient.dispatcher.maxRequestsPerHost)
        assertEquals(32, client.okHttpClient.dispatcher.maxRequests)
        assertEquals(48, client.mediaOkHttpClient.dispatcher.maxRequests)
    }

    @Test
    fun anonymousPublicReadsOmitAuthorizationWhilePreservingIfNoneMatchAndGatewayHeaders() = runBlocking {
        val capturedAuth = AtomicReference<String?>("UNSET")
        val capturedIfNoneMatch = AtomicReference<String?>("UNSET")
        val capturedClientId = AtomicReference<String?>("UNSET")
        val capturedSkipHeader = AtomicReference<String?>("UNSET")

        val client = buildClient(token = "secret-access-token") { chain ->
            val req = chain.request()
            capturedAuth.set(req.header("Authorization"))
            capturedIfNoneMatch.set(req.header("If-None-Match"))
            capturedClientId.set(req.header("X-Client-Id"))
            capturedSkipHeader.set(req.header(IgngHttpClient.SKIP_AUTH_HEADER))
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(304)
                .message("Not Modified")
                .header("ETag", "\"pub-v1\"")
                .body("".toResponseBody())
                .build()
        }

        val res = client.getConditional<PingDto>(
            path = "ink/tags",
            ifNoneMatch = "\"pub-v1\"",
            requireAuth = false,
            anonymous = true,
        )
        assertTrue(res is ApiResult.Success)
        val conditional = (res as ApiResult.Success).data
        assertTrue(conditional is ConditionalJsonResponse.NotModified)
        assertNull("anonymous=true must not send Authorization header", capturedAuth.get())
        assertNull("internal SKIP_AUTH_HEADER must never leak onto the wire", capturedSkipHeader.get())
        assertEquals("\"pub-v1\"", capturedIfNoneMatch.get())
        assertEquals("igng_test_android", capturedClientId.get())
    }

    @Test
    fun cancellingCoroutineImmediatelyCancelsUnderlyingOkHttpCall() = runBlocking {
        val callStarted = CountDownLatch(1)
        val callCanceled = AtomicBoolean(false)

        val client = buildClient(token = null) { chain ->
            callStarted.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                try {
                    Thread.sleep(15)
                } catch (_: InterruptedException) {
                    break
                }
            }
            callCanceled.set(chain.call().isCanceled())
            throw IOException("canceled")
        }

        val caughtCancel = AtomicBoolean(false)
        val job = launch(Dispatchers.Default) {
            try {
                client.get<PingDto>(path = "ink/tags", anonymous = true)
            } catch (_: CancellationException) {
                caughtCancel.set(true)
            }
        }

        assertTrue("HTTP call should start promptly", callStarted.await(3, TimeUnit.SECONDS))
        job.cancel()
        job.join()

        // Wait briefly for the OkHttp worker thread to observe isCanceled()
        val pollDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (!callCanceled.get() && System.nanoTime() < pollDeadline) {
            Thread.sleep(10)
        }
        assertTrue("Coroutine cancellation should throw CancellationException", caughtCancel.get())
        assertTrue("Coroutine cancellation must cancel underlying OkHttp Call", callCanceled.get())
    }
}
