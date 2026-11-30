package net.igng.ink.core.data

import android.content.Context
import android.net.Uri
import net.igng.core.auth.IgngSessionManager
import net.igng.core.auth.OAuthCallbackResult
import net.igng.core.auth.OAuthClientConfig
import net.igng.core.auth.SecureSessionStore
import net.igng.core.auth.VaultStorageConfig
import net.igng.core.network.SingleFlightTokenRefresher
import net.igng.ink.core.model.InkSiteEndpoints

object InkErrorMapper {
    fun map(status: Int, code: String, serverMessage: String): String = when (code) {
        "ink.work_not_found" -> serverMessage.ifBlank { "作品不存在或暂不可访问" }
        "ink.work_forbidden" -> serverMessage.ifBlank { "你当前没有权限查看或操作这部作品" }
        "ink.node_not_found" -> serverMessage.ifBlank { "该章节或画页不存在" }
        "ink.author_not_found" -> serverMessage.ifBlank { "作者不存在" }
        "ink.comment_not_found" -> serverMessage.ifBlank { "评论不存在或已不可回复" }
        "ink.comment_forbidden" -> serverMessage.ifBlank { "暂无法发表此评论" }
        "ink.rating_ineligible" -> serverMessage.ifBlank { "需先达到有效阅读进度与时长门槛后再评分" }
        "ink.session_replaced" -> serverMessage.ifBlank { "当前作品已在其他设备继续阅读，正在同步最新会话" }
        "ink.edition_changed" -> serverMessage.ifBlank { "作品刚更新了新版本，请刷新后重试" }
        "ink.appeal_conflict" -> serverMessage.ifBlank { "当前记录不可申诉或已有进行中的申诉" }
        "ink.material_repo_unavailable" -> serverMessage.ifBlank { "外部素材仓库暂不可访问，请稍后再试" }
        else -> serverMessage
    }
}

class InkOAuthManager(
    val sessionManager: IgngSessionManager,
) {
    val sessionStore: SecureSessionStore get() = sessionManager.sessionStore
    val tokenRefresher: SingleFlightTokenRefresher get() = sessionManager.tokenRefresher

    fun launchLogin(context: Context, isDark: Boolean = false, forceSwitchAccount: Boolean = false) {
        sessionManager.launchLogin(context = context, isDark = isDark, forceSwitchAccount = forceSwitchAccount)
    }

    suspend fun handleCallbackUri(uri: Uri?): OAuthCallbackResult =
        sessionManager.handleCallbackUri(uri)

    suspend fun logoutActive() {
        sessionManager.logoutActive()
    }

    companion object {
        val VAULT_CONFIG = VaultStorageConfig(
            prefsName = "igngink_secure_vault",
            pendingPrefsName = "igngink_oauth_pending",
            keyAlias = "net.igng.ink.vault.aes256",
            deviceIdKey = "device_id",
            legacyPerFieldCompat = false,
        )

        fun oauthConfig(endpoints: InkSiteEndpoints, appVersion: String) = OAuthClientConfig(
            clientId = InkSiteEndpoints.CLIENT_ID,
            redirectUri = InkSiteEndpoints.OAUTH_REDIRECT_URI,
            callbackScheme = "igngink",
            callbackHost = "auth",
            callbackPath = "/callback",
            scopes = null,
            deviceName = "IGNG Ink Android",
            endpoints = endpoints,
            clientVersion = appVersion,
            userAgent = "IGNGInk-Android/$appVersion",
        )
    }
}
