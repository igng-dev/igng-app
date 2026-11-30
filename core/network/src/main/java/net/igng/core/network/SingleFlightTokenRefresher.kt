package net.igng.core.network

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SessionExpiredEvent(
    val url: String,
    val message: String,
)

class SessionExpiredNotifier {
    private val _events = MutableSharedFlow<SessionExpiredEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SessionExpiredEvent> = _events.asSharedFlow()

    fun notify(url: String, message: String) {
        _events.tryEmit(SessionExpiredEvent(url = url, message = message))
    }

    fun notifyExpired(reason: String = "登录状态已失效，请重新登录") {
        _events.tryEmit(SessionExpiredEvent(url = "", message = reason))
    }
}

sealed interface TokenRefreshResult {
    data class Refreshed(val accessToken: String) : TokenRefreshResult
    data object Invalidated : TokenRefreshResult
    data object TransientFailure : TokenRefreshResult
}

data class RequestSession(val generation: Int, val accessToken: String?)

/**
 * Coordinates single-flight OAuth 2.1 refresh-token rotation across concurrent 401 responses.
 * Because `refresh_token` is single-use and replaying a rotated token revokes the entire token
 * family on IGNG SSO, only the first caller executes the refresh RPC while concurrent callers
 * reuse the freshly rotated `access_token`.
 */
class SingleFlightTokenRefresher(
    private val currentTokenProvider: () -> String?,
    private val isTokenInvalidated: (String) -> Boolean = { false },
    private val sessionProvider: (() -> RequestSession)? = null,
    private val refreshBlock: suspend (failedAccessToken: String) -> TokenRefreshResult,
) {
    private val mutex = Mutex()
    private var rotationGeneration: Int? = null
    private val rotatedTokens = LinkedHashSet<String>()

    fun snapshot(): RequestSession = sessionProvider?.invoke() ?: RequestSession(0, currentTokenProvider())

    fun isCurrent(session: RequestSession?): Boolean = session == null || snapshot().generation == session.generation

    suspend fun refreshIfNeeded(failedAccessToken: String, session: RequestSession = snapshot()): TokenRefreshResult = mutex.withLock {
        val current = snapshot()
        if (session.generation != current.generation) return@withLock TokenRefreshResult.TransientFailure
        if (rotationGeneration != current.generation) {
            rotationGeneration = current.generation
            rotatedTokens.clear()
        }
        if (isTokenInvalidated(failedAccessToken)) {
            return@withLock TokenRefreshResult.Invalidated
        }
        val latest = current.accessToken?.trim().orEmpty()
        if (latest != failedAccessToken) {
            return@withLock if (failedAccessToken in rotatedTokens && latest.isNotEmpty() && !isTokenInvalidated(latest)) {
                TokenRefreshResult.Refreshed(latest)
            } else {
                TokenRefreshResult.TransientFailure
            }
        }
        val result = refreshBlock(failedAccessToken)
        if (!isCurrent(session)) return@withLock TokenRefreshResult.TransientFailure
        if (result is TokenRefreshResult.Refreshed) {
            if (rotatedTokens.size >= 8) rotatedTokens.remove(rotatedTokens.first())
            rotatedTokens.add(failedAccessToken)
        }
        result
    }
}
