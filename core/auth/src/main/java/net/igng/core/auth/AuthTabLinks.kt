package net.igng.core.auth

import android.content.Context
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build

object AuthTabLinks {
    private val callback = Regex("https://igng[.]net/oauth/android/([a-z0-9]+)")

    fun dedicatedHost(redirectUri: String): String? =
        callback.matchEntire(redirectUri)?.groupValues?.get(1)?.let { "$it-auth.igng.net" }

    internal fun isRetry(incoming: String, redirectUri: String): Boolean {
        val domain = dedicatedHost(redirectUri) ?: return false
        return incoming == "$redirectUri/retry" ||
            incoming == redirectUri.replace("igng.net", domain) + "/retry"
    }

    /** Local checks only. The text may be shared for support and must never contain account data. */
    fun describe(context: Context, manager: IgngSessionManager): String {
        val installed = IgngFamilyApps.loadSpecs(context).keys.count {
            IgngFamilySignatureVerifier.isTrustedSibling(context, it)
        }
        val host = android.net.Uri.parse(manager.oauthClient.browserRedirect(context)).host
        val dedicated = dedicatedHost(manager.oauthConfig.redirectUri)
        return buildString {
            append("本机其他已验证的 IGNG 应用 · $installed 个")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                append("\n当前系统不支持读取链接验证状态，请在应用信息中检查默认打开方式。")
            } else {
                for (domain in listOfNotNull(dedicated, "igng.net")) {
                    append("\n$domain · ")
                    append(when (state(context, domain)) {
                        LinkState.VERIFIED -> "已验证"
                        LinkState.USER_SELECTED -> "用户已选择"
                        LinkState.DISABLED -> "系统已禁止打开"
                        LinkState.UNVERIFIED -> "尚未验证"
                        LinkState.UNKNOWN -> "无法查询"
                    })
                    if (domain == host) append("（当前回调）")
                }
            }
        }
    }

    fun isVerified(context: Context, host: String): Boolean =
        state(context, host) == LinkState.VERIFIED

    enum class LinkState {
        VERIFIED, USER_SELECTED, DISABLED, UNVERIFIED, UNKNOWN
    }

    fun state(context: Context, host: String): LinkState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return LinkState.UNKNOWN
        return runCatching {
            val state = context.getSystemService(DomainVerificationManager::class.java)
                ?.getDomainVerificationUserState(context.packageName) ?: return LinkState.UNKNOWN
            if (!state.isLinkHandlingAllowed) return LinkState.DISABLED
            when (state.hostToStateMap[host]) {
                DomainVerificationUserState.DOMAIN_STATE_VERIFIED -> LinkState.VERIFIED
                DomainVerificationUserState.DOMAIN_STATE_SELECTED -> LinkState.USER_SELECTED
                DomainVerificationUserState.DOMAIN_STATE_NONE -> LinkState.UNVERIFIED
                else -> LinkState.UNKNOWN
            }
        }.getOrDefault(LinkState.UNKNOWN)
    }
}
