package net.igng.core.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import net.igng.core.model.IgngCoreEndpoints
import net.igng.core.model.OAuthPendingRequest
import net.igng.core.model.SavedAccount
import net.igng.core.network.ApiException
import net.igng.core.network.IgngJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class OAuthTokenUser(
    val id: Long = 0L,
    val username: String = "",
    val nickname: String? = null,
    val email: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 3600L,
    @SerialName("refresh_expires_at") val refreshExpiresAt: String? = null,
    @SerialName("session_id") val sessionId: String = "",
    val scope: String = "",
    @SerialName("android_session_limit") val androidSessionLimit: String? = null,
    val user: OAuthTokenUser? = null,
)

@Serializable
private data class OAuthExchangeBody(
    @SerialName("grant_type") val grantType: String,
    @SerialName("client_id") val clientId: String,
    val code: String? = null,
    @SerialName("rotation_id") val rotationId: String? = null,
    @SerialName("android_session") val androidSession: String? = null,
    @SerialName("redirect_uri") val redirectUri: String? = null,
    @SerialName("code_verifier") val codeVerifier: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
)

@Serializable
private data class RefreshLogoutBody(@SerialName("refresh_token") val refreshToken: String)

@Serializable
internal data class OAuthTokenError(
    val error: String,
    val reason: String? = null,
    @SerialName("error_description") val description: String? = null,
)

sealed interface OAuthCallbackResult {
    data class Success(val account: SavedAccount) : OAuthCallbackResult
    data class Error(val message: String) : OAuthCallbackResult
    data object Ignored : OAuthCallbackResult
}

data class OAuthClientConfig(
    val clientId: String,
    val redirectUri: String,
    val scopes: String? = null,
    val deviceName: String,
    val endpoints: IgngCoreEndpoints,
    val clientVersion: String,
    val userAgent: String,
)

object CustomTabsLauncher {
    private const val TOOLBAR_DARK = 0xFF0D1117.toInt()
    private const val TOOLBAR_LIGHT = 0xFFF5F6F8.toInt()
    private val PREFERRED_PACKAGES = listOf(
        "com.android.chrome",
        "com.microsoft.emmx",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
    )

    private fun resolveCustomTabsPackage(context: Context): String? = runCatching {
        CustomTabsClient.getPackageName(context, PREFERRED_PACKAGES, false)
            ?: CustomTabsClient.getPackageName(context, null)
    }.getOrNull()

    fun launchOAuth(context: Context, uri: Uri, isDark: Boolean = false) {
        val toolbarColor = if (isDark) TOOLBAR_DARK else TOOLBAR_LIGHT
        val params = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(toolbarColor)
            .build()
        val customTabs = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(params)
            .setShowTitle(true)
            .build()
        resolveCustomTabsPackage(context)?.let { pkg ->
            customTabs.intent.setPackage(pkg)
        }
        customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
        if (context !is Activity) {
            customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            customTabs.launchUrl(context, uri)
        }.onFailure {
            val fallback = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        }
    }

    fun openExternalUrl(context: Context, url: String, isDark: Boolean = false) {
        val uri = Uri.parse(url)
        val toolbarColor = if (isDark) TOOLBAR_DARK else TOOLBAR_LIGHT
        val params = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(toolbarColor)
            .build()
        val customTabs = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(params)
            .setShowTitle(true)
            .build()
        resolveCustomTabsPackage(context)?.let { pkg ->
            customTabs.intent.setPackage(pkg)
        }
        if (context !is Activity) {
            customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            customTabs.launchUrl(context, uri)
        }.onFailure {
            val fallback = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        }
    }
}

/**
 * Shared first-party OAuth 2.1 Authorization Code + PKCE S256 client for all IGNG Android apps.
 */
class IgngOAuthClient(
    val config: OAuthClientConfig,
    val sessionStore: SecureSessionStore,
    baseOkHttpClient: OkHttpClient? = null,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val oauthHttp: OkHttpClient = (baseOkHttpClient?.newBuilder() ?: OkHttpClient.Builder())
        .apply { interceptors().clear() }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private fun dedicatedRedirect(): Uri? {
        val host = AuthTabLinks.dedicatedHost(config.redirectUri) ?: return null
        return Uri.parse(config.redirectUri).buildUpon().authority(host).build()
    }

    fun browserRedirect(context: Context): String {
        val dedicated = dedicatedRedirect() ?: return config.redirectUri
        val announced = IgngFamilyApps.readCachedRemoteSpecs(context).any {
            it.packageName == context.packageName && it.clientId == config.clientId &&
                it.browserRedirectUri == dedicated.toString()
        }
        return if (announced && !IgngFamilyApps.isRemoteRegistryStale(context) &&
            AuthTabLinks.isVerified(context, checkNotNull(dedicated.host))
        ) dedicated.toString() else config.redirectUri
    }

    fun buildAuthorizeUri(
        pkce: PkcePair,
        forceSwitchAccount: Boolean = false,
        redirectUri: String = config.redirectUri,
        extendedSession: Boolean = false,
    ): Uri {
        val builder = Uri.parse(config.endpoints.oauthAuthorizeUrl).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", config.clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("state", pkce.state)
            .appendQueryParameter("code_challenge", pkce.challenge)
            .appendQueryParameter("code_challenge_method", "S256")
        if (!config.scopes.isNullOrBlank()) {
            builder.appendQueryParameter("scope", config.scopes)
        }
        if (extendedSession) builder.appendQueryParameter("android_session", "extended")
        if (forceSwitchAccount) {
            builder.appendQueryParameter("prompt", "login")
        }
        return builder.build()
    }

    fun launchLogin(
        context: Context,
        isDark: Boolean = false,
        forceSwitchAccount: Boolean = false,
        extendedSession: Boolean = false,
        expectedUserId: Long? = null,
    ) {
        val redirect = browserRedirect(context)
        val pkce = PkceGenerator.generate()
        sessionStore.savePendingOAuth(
            OAuthPendingRequest(
                state = pkce.state,
                codeVerifier = pkce.verifier,
                createdAtEpochSec = Instant.now().epochSecond,
                forceSwitchAccount = forceSwitchAccount,
                expectedUserId = expectedUserId,
                redirectUri = redirect,
            ),
        )
        val uri = buildAuthorizeUri(pkce, forceSwitchAccount, redirect, extendedSession)
        if (!AuthTabLauncher.launch(context, uri)) CustomTabsLauncher.launchOAuth(context, uri, isDark)
    }

    fun isMatchingCallback(uri: Uri?): Boolean {
        if (uri == null) return false
        val callback = Uri.parse(config.redirectUri)
        return uri.scheme == callback.scheme &&
            (uri.encodedAuthority == callback.encodedAuthority || uri.encodedAuthority == dedicatedRedirect()?.encodedAuthority) &&
            uri.encodedAuthority != null && uri.fragment == null &&
            uri.encodedPath == callback.encodedPath
    }

    suspend fun handleCallbackUri(uri: Uri?): OAuthCallbackResult {
        if (!isMatchingCallback(uri)) return OAuthCallbackResult.Ignored
        val nonNullUri = uri!!
        val state = nonNullUri.getQueryParameters("state").singleOrNull()
        if (state.isNullOrBlank()) return OAuthCallbackResult.Error("授权回调参数不完整")
        val redirect = nonNullUri.buildUpon().clearQuery().build().toString()
        val pending = sessionStore.consumePendingOAuth(state, redirect)
            ?: return OAuthCallbackResult.Error("授权状态已过期或不匹配，请重新发起登录")
        if (redirect != (pending.redirectUri ?: config.redirectUri)) return OAuthCallbackResult.Error("授权地址不匹配")
        if (nonNullUri.getQueryParameter("error") != null) return OAuthCallbackResult.Error("授权未完成")
        val code = nonNullUri.getQueryParameters("code").singleOrNull()
        if (code.isNullOrBlank()) return OAuthCallbackResult.Error("授权回调参数不完整")

        return try {
            val account = exchangeAuthorizationCode(code, pending.codeVerifier, redirect)
            if (pending.expectedUserId != null && account.userId != pending.expectedUserId) {
                logout(account.accessToken, account.refreshToken)
                OAuthCallbackResult.Error("授权账号与当前账号不同，请选择原账号或主动切换账号")
            } else {
                OAuthCallbackResult.Success(account)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            OAuthCallbackResult.Error(t.message ?: "交换令牌失败，请稍后重试")
        }
    }

    suspend fun exchangeAuthorizationCode(
        code: String,
        codeVerifier: String,
        redirectUri: String = config.redirectUri,
    ): SavedAccount =
        withContext(Dispatchers.IO) {
            val payload = OAuthExchangeBody(
                grantType = "authorization_code",
                androidSession = "extended",
                clientId = config.clientId,
                code = code,
                redirectUri = redirectUri,
                codeVerifier = codeVerifier,
            )
            val resp = postTokenEndpoint(payload)
            val access = resp.accessToken.takeIf { it.isNotBlank() }
                ?: throw ApiException(500, "oauth.invalid_response", "授权交换未返回有效访问令牌")
            val user = resp.user
                ?: throw ApiException(500, "oauth.invalid_response", "授权交换未返回用户信息")
            val nowSec = Instant.now().epochSecond
            val accessExpSec = nowSec + resp.expiresIn.coerceAtLeast(0L)
            val accessExpIso = Instant.ofEpochSecond(accessExpSec).toString()
            val refreshExpSec = resp.refreshExpiresAt?.let {
                runCatching { Instant.parse(it).epochSecond }.getOrNull()
            } ?: (nowSec + 30L * 86_400L)

            SavedAccount(
                userId = user.id,
                username = user.username,
                nickname = user.nickname.orEmpty(),
                email = user.email,
                avatarUrl = user.avatarUrl,
                accessToken = access,
                refreshToken = resp.refreshToken?.takeIf { it.isNotBlank() },
                accessExpiresAtEpochSec = accessExpSec,
                refreshExpiresAtEpochSec = refreshExpSec,
                expiresAt = accessExpIso,
                refreshExpiresAt = resp.refreshExpiresAt,
                sessionId = resp.sessionId,
                androidSessionLimit = resp.androidSessionLimit,
                grantedScope = resp.scope.ifBlank { config.scopes.orEmpty() },
                deviceName = config.deviceName,
            )
        }

    /**
     * Rotates the single-use OAuth 2.1 `refresh_token`.
     * Returns null when no refresh token is stored or server rejects the token.
     * Throws [ApiException] on HTTP errors so callers can distinguish terminal OAuth grant
     * invalidation from transient network/5xx errors.
     */
    suspend fun refreshSession(account: SavedAccount): SavedAccount? = withContext(Dispatchers.IO) {
        val currentRefresh = account.refreshToken?.takeIf { it.isNotBlank() } ?: return@withContext null
        val payload = OAuthExchangeBody(
            grantType = "refresh_token",
            clientId = config.clientId,
            refreshToken = currentRefresh,
            rotationId = sessionStore.prepareRotation(account),
        )
        val resp = postTokenEndpoint(payload)
        if (resp.user != null && resp.user.id != account.userId) {
            throw ApiException(403, "oauth.account_mismatch", "授权账户与当前会话不一致")
        }
        val newAccess = resp.accessToken.takeIf { it.isNotBlank() } ?: throw IOException("刷新响应不完整")
        val newRefresh = resp.refreshToken?.takeIf { it.isNotBlank() } ?: throw IOException("刷新响应不完整")
        val nowSec = Instant.now().epochSecond
        val accessExpSec = nowSec + resp.expiresIn.coerceAtLeast(0L)
        val accessExpIso = Instant.ofEpochSecond(accessExpSec).toString()
        val refreshExpSec = resp.refreshExpiresAt?.let {
            runCatching { Instant.parse(it).epochSecond }.getOrNull()
        } ?: account.refreshExpiresAtEpochSec

        account.copy(
            accessToken = newAccess,
            refreshToken = newRefresh,
            rotationId = null,
            androidSessionLimit = resp.androidSessionLimit ?: account.androidSessionLimit,
            accessExpiresAtEpochSec = accessExpSec,
            refreshExpiresAtEpochSec = refreshExpSec,
            expiresAt = accessExpIso,
            refreshExpiresAt = resp.refreshExpiresAt ?: account.refreshExpiresAt,
            sessionId = resp.sessionId.ifBlank { account.sessionId },
            grantedScope = resp.scope.ifBlank { account.grantedScope },
            username = resp.user?.username?.takeIf { it.isNotBlank() } ?: account.username,
            nickname = resp.user?.nickname?.takeIf { it.isNotBlank() } ?: account.nickname,
            email = resp.user?.email ?: account.email,
            avatarUrl = resp.user?.avatarUrl ?: account.avatarUrl,
        )
    }

    suspend fun logout(accessToken: String? = sessionStore.currentAccessToken(), refreshToken: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            fun postLogout(access: String?, body: String): Int {
                val request = Request.Builder()
                    .url("${config.endpoints.apiV1Base}/auth/logout")
                    .header("User-Agent", config.userAgent)
                    .header("X-Client-Id", config.clientId)
                    .header("X-Client-Version", config.clientVersion)
                    .header("X-Device-Id", sessionStore.getOrCreateDeviceId())
                    .header("Accept", "application/json")
                    .apply {
                        if (access != null) {
                            header("Authorization", "Bearer $access")
                            header("Idempotency-Key", UUID.randomUUID().toString().replace("-", ""))
                        }
                    }
                    .post(body.toRequestBody(jsonMediaType))
                    .build()
                return oauthHttp.newCall(request).execute().use { it.code }
            }

            try {
                if (!refreshToken.isNullOrBlank()) {
                    val body = IgngJson.instance.encodeToString(RefreshLogoutBody.serializer(), RefreshLogoutBody(refreshToken))
                    val status = postLogout(null, body)
                    if (status == 204) return@withContext true
                    // During rollout, an older gateway only accepts access-token logout.
                    if (status !in listOf(400, 401, 404, 405)) return@withContext false
                }
                if (accessToken.isNullOrBlank()) return@withContext false
                postLogout(accessToken, "{}") == 204
            } catch (_: IOException) {
                false
            }
        }

    private fun postTokenEndpoint(payload: OAuthExchangeBody): OAuthTokenResponse {
        val bodyJson = IgngJson.instance.encodeToString(OAuthExchangeBody.serializer(), payload)
        val request = Request.Builder()
            .url(config.endpoints.oauthTokenUrl)
            .header("User-Agent", config.userAgent)
            .header("X-Client-Id", config.clientId)
            .header("X-Client-Version", config.clientVersion)
            .header("X-Device-Id", sessionStore.getOrCreateDeviceId())
            .header("Accept", "application/json")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()
        oauthHttp.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val parsed = runCatching {
                    IgngJson.instance.decodeFromString(OAuthTokenError.serializer(), raw)
                }.getOrNull()
                val errorCode = parsed?.error?.takeIf { it.matches(Regex("[a-z_]+")) }
                val message = parsed?.description?.takeIf { it.isNotBlank() } ?: when {
                    errorCode == "invalid_grant" -> "授权已失效，请重新登录"
                    resp.code == 429 -> "授权请求过于频繁，请稍后重试"
                    resp.code == 503 -> "授权服务暂时不可用，请稍后重试"
                    else -> "授权服务返回错误（HTTP ${resp.code}）"
                }
                val classified = if (payload.grantType == "refresh_token" && errorCode == "invalid_grant") {
                    when (parsed?.reason) {
                        "session_revoked" -> "oauth.session_revoked"
                        "session_expired", "chain_replaced", "rotation_expired" -> "oauth.reauthorize"
                        else -> errorCode
                    }
                } else errorCode
                throw ApiException(resp.code, classified, message, resp.header("X-Request-Id"), resp.header("Retry-After")?.toLongOrNull())
            }
            return IgngJson.instance.decodeFromString(OAuthTokenResponse.serializer(), raw)
        }
    }
}
