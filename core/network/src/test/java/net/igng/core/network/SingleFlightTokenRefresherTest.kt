package net.igng.core.network

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.igng.core.model.IgngCoreEndpoints
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SingleFlightTokenRefresherTest {

    private val testEndpoints = object : IgngCoreEndpoints {
        override val apiRoot: String = "https://www.igng.net"
        override val ssoRoot: String = "https://sso.igng.net"
    }

    private fun testClient(
        tokenProvider: () -> String?,
        refresher: SingleFlightTokenRefresher,
        notifier: SessionExpiredNotifier,
        hasInvalidatedSession: () -> Boolean = { false },
        mockHandler: Interceptor,
    ): IgngHttpClient = IgngHttpClient(
        config = IgngClientConfig(
            clientId = "igng_test_android",
            clientVersion = "1.0.0",
            userAgent = "IGNGTest-Android/1.0.0",
            endpoints = testEndpoints,
        ),
        deviceIdProvider = { "dev_test12345678" },
        tokenProvider = tokenProvider,
        tokenRefresher = refresher,
        sessionExpiredNotifier = notifier,
        hasInvalidatedSession = hasInvalidatedSession,
        extraInterceptor = mockHandler,
    )

    @Test
    fun concurrent401sOnlyTriggerOneRefreshCall() = runTest {
        val storedToken = AtomicReference("tok-v1")
        val refreshCount = AtomicInteger(0)
        val refresher = SingleFlightTokenRefresher(
            currentTokenProvider = { storedToken.get() },
            refreshBlock = { failed ->
                refreshCount.incrementAndGet()
                assertEquals("tok-v1", failed)
                delay(50)
                storedToken.set("tok-v2")
                TokenRefreshResult.Refreshed("tok-v2")
            },
        )

        val results = (1..8).map {
            async { refresher.refreshIfNeeded("tok-v1") }
        }.awaitAll()

        assertEquals(1, refreshCount.get())
        assertEquals(List(8) { TokenRefreshResult.Refreshed("tok-v2") }, results)
    }

    @Test
    fun accountSwitchDoesNotRetryTheSameWriteWithAnotherAccount() = runTest {
        val current = AtomicReference(RequestSession(1, "tok-account-a"))
        val refreshCount = AtomicInteger(0)
        val authHeaders = mutableListOf<String?>()
        val refresher = SingleFlightTokenRefresher(
            currentTokenProvider = { current.get().accessToken },
            sessionProvider = { current.get() },
            refreshBlock = {
                refreshCount.incrementAndGet()
                TokenRefreshResult.Refreshed("unexpected")
            },
        )
        val client = testClient({ current.get().accessToken }, refresher, SessionExpiredNotifier()) { chain ->
            val request = chain.request()
            authHeaders += request.header("Authorization")
            current.set(RequestSession(2, "tok-account-b"))
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .body("""{"error":{"code":"auth.token_expired"}}""".toResponseBody())
                .build()
        }

        var failure: ApiException? = null
        try {
            client.postRaw("${testEndpoints.apiRoot}/api/v1/example", "{}")
        } catch (error: ApiException) {
            failure = error
        }

        assertEquals("client.session_changed", failure?.errorCode)
        assertEquals(listOf("Bearer tok-account-a"), authHeaders)
        assertEquals(0, refreshCount.get())
    }

    @Test
    fun returnsInvalidatedWhenNoRefreshTokenAndSkipsRepeatedCalls() = runTest {
        val invalidated = mutableSetOf<String>()
        val refreshCount = AtomicInteger(0)
        val refresher = SingleFlightTokenRefresher(
            currentTokenProvider = { "tok-stale".takeUnless { invalidated.contains(it) } },
            isTokenInvalidated = { invalidated.contains(it) },
            refreshBlock = { failed ->
                refreshCount.incrementAndGet()
                invalidated.add(failed)
                TokenRefreshResult.Invalidated
            },
        )

        val results = (1..4).map {
            async { refresher.refreshIfNeeded("tok-stale") }
        }.awaitAll()

        assertEquals(1, refreshCount.get())
        assertEquals(List(4) { TokenRefreshResult.Invalidated }, results)
    }

    @Test
    fun publicGetFallsBackToAnonymousWhenLegacyTokenInvalidated() = runTest {
        val invalidated = mutableSetOf<String>()
        val seenAuthHeaders = mutableListOf<String?>()
        val notifier = SessionExpiredNotifier()
        val refresher = SingleFlightTokenRefresher(
            currentTokenProvider = { "legacy-tok".takeUnless { invalidated.contains(it) } },
            isTokenInvalidated = { invalidated.contains(it) },
            refreshBlock = { failed ->
                invalidated.add(failed)
                TokenRefreshResult.Invalidated
            },
        )
        val client = testClient(
            tokenProvider = { "legacy-tok".takeUnless { invalidated.contains(it) } },
            refresher = refresher,
            notifier = notifier,
            hasInvalidatedSession = { invalidated.contains("legacy-tok") },
            mockHandler = Interceptor { chain ->
                val req = chain.request()
                val auth = req.header("Authorization")
                seenAuthHeaders.add(auth)
                assertNull(req.header(IgngHttpClient.SKIP_AUTH_HEADER))
                val (code, body) = if (auth != null) {
                    401 to """{"error":{"code":"auth.token_invalid","message":"token invalid"}}"""
                } else {
                    200 to """{"families":[]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Unauthorized")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            },
        )

        val firstBody = client.getRaw("${testEndpoints.apiRoot}/api/v1/mc/servers", allowAnonymousFallback = true)
        assertEquals("""{"families":[]}""", firstBody)
        assertEquals(listOf("Bearer legacy-tok", null), seenAuthHeaders)
        assertTrue(invalidated.contains("legacy-tok"))

        val secondBody = client.getRaw("${testEndpoints.apiRoot}/api/v1/mc/status", allowAnonymousFallback = true)
        assertEquals("""{"families":[]}""", secondBody)
        assertEquals(listOf("Bearer legacy-tok", null, null), seenAuthHeaders)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun business401DoesNotTriggerTokenRefreshOrSessionExpired() = runTest {
        val refreshCount = AtomicInteger(0)
        val notifier = SessionExpiredNotifier()
        val emitted = mutableListOf<SessionExpiredEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            notifier.events.collect { emitted.add(it) }
        }
        val refresher = SingleFlightTokenRefresher(
            currentTokenProvider = { "valid-access-tok" },
            refreshBlock = {
                refreshCount.incrementAndGet()
                TokenRefreshResult.Invalidated
            },
        )
        val client = testClient(
            tokenProvider = { "valid-access-tok" },
            refresher = refresher,
            notifier = notifier,
            mockHandler = Interceptor { chain ->
                val req = chain.request()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body(
                        """{"error":{"code":"mc.password_invalid","message":"当前游戏密码错误"}}"""
                            .toResponseBody("application/json".toMediaType()),
                    )
                    .build()
            },
        )

        var caught: ApiException? = null
        try {
            client.patchRaw("${testEndpoints.apiRoot}/api/v1/mc/accounts/Steve", """{"credential":{}}""")
        } catch (err: ApiException) {
            caught = err
        } finally {
            collectJob.cancel()
        }

        assertEquals(401, caught?.statusCode)
        assertEquals("mc.password_invalid", caught?.errorCode)
        assertEquals(false, caught?.isSessionAuthFailure)
        assertEquals(0, refreshCount.get())
        assertTrue(emitted.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun auth401TriggersRefreshAndNotifiesWhenInvalidated() = runTest {
        val refreshCount = AtomicInteger(0)
        val notifier = SessionExpiredNotifier()
        val emitted = mutableListOf<SessionExpiredEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            notifier.events.collect { emitted.add(it) }
        }
        val refresher = SingleFlightTokenRefresher(
            currentTokenProvider = { "expired-access-tok" },
            refreshBlock = {
                refreshCount.incrementAndGet()
                TokenRefreshResult.Invalidated
            },
        )
        val client = testClient(
            tokenProvider = { "expired-access-tok" },
            refresher = refresher,
            notifier = notifier,
            mockHandler = Interceptor { chain ->
                val req = chain.request()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body(
                        """{"error":{"code":"auth.token_expired","message":"访问令牌已过期"}}"""
                            .toResponseBody("application/json".toMediaType()),
                    )
                    .build()
            },
        )

        var caught: ApiException? = null
        try {
            client.getRaw("${testEndpoints.apiRoot}/api/v1/mc/accounts")
        } catch (err: ApiException) {
            caught = err
        } finally {
            collectJob.cancel()
        }

        assertEquals(401, caught?.statusCode)
        assertEquals("auth.token_expired", caught?.errorCode)
        assertTrue(caught?.isSessionAuthFailure == true)
        assertEquals(1, refreshCount.get())
        assertEquals(1, emitted.size)
    }

    @Test
    fun auth401IsRecognizedAsSessionAuthFailure() {
        val expired = ApiException(401, "auth.token_expired", "访问令牌已过期")
        val invalid = ApiException(401, "auth.token_invalid", "访问令牌无效")
        val revoked = ApiException(401, "auth.session_revoked", "会话已被吊销")
        val unknown = ApiException(401, null, "Unauthorized")
        val wrongMcPassword = ApiException(401, "mc.password_invalid", "密码错误")
        val wrongLoginCred = ApiException(401, "auth.credential_invalid", "账号或密码错误")

        assertTrue(expired.isSessionAuthFailure)
        assertTrue(invalid.isSessionAuthFailure)
        assertTrue(revoked.isSessionAuthFailure)
        assertTrue(unknown.isSessionAuthFailure)
        assertEquals(false, wrongMcPassword.isSessionAuthFailure)
        assertEquals(false, wrongLoginCred.isSessionAuthFailure)
    }
}
