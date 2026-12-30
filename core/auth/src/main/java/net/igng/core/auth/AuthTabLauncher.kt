package net.igng.core.auth

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.browser.auth.AuthTabIntent

interface AuthTabHost {
    val authTab: AuthTabLauncher
}

/**
 * Register unconditionally during Activity construction. ActivityResultRegistry can then deliver
 * a pending browser result after recreation. Only the Activity owns its launcher.
 */
class AuthTabLauncher(
    activity: ComponentActivity,
    private val session: () -> IgngSessionManager,
) {
    private val launcher = AuthTabIntent.registerActivityResultLauncher(activity) { result ->
        when (result.resultCode) {
            AuthTabIntent.RESULT_OK -> {
                if (!session().handleIncomingOAuthCallback(result.resultUri)) {
                    session().reportBrowserFailure("登录回调地址不匹配，请重新登录。")
                }
            }
            // Custom Tabs fallback may already have delivered an App Link via onNewIntent.
            // Closing the tab then also reports CANCELED. Never invalidate that exchange here.
            AuthTabIntent.RESULT_CANCELED -> Unit
            AuthTabIntent.RESULT_VERIFICATION_FAILED ->
                session().reportBrowserFailure("浏览器未能验证登录链接，请在设置中检查登录链接后重试。")
            AuthTabIntent.RESULT_VERIFICATION_TIMED_OUT ->
                session().reportBrowserFailure("登录链接验证超时，请检查网络后重试。")
            else -> session().reportBrowserFailure("浏览器未完成登录，请重试。")
        }
    }

    /** The recovery link carries no authorization data and can only show a confirmation. */
    fun handleIntent(uri: Uri?): Boolean {
        if (uri == null) return false
        val manager = session()
        if (AuthTabLinks.isRetry(uri.toString(), manager.oauthConfig.redirectUri)) {
            manager.reportBrowserFailure("浏览器未能自动返回应用，请在这里重新发起登录。")
            return true
        }
        return manager.handleIncomingOAuthCallback(uri)
    }

    companion object {
        /** AndroidX falls back to Custom Tabs when the browser lacks Auth Tab support. */
        fun launch(context: Context, uri: Uri): Boolean {
            val host = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<AuthTabHost>()
                .firstOrNull() ?: return false
            val redirect = Uri.parse(uri.getQueryParameter("redirect_uri") ?: return false)
            if (redirect.scheme != "https") return false
            val domain = redirect.host ?: return false
            val path = redirect.encodedPath ?: return false
            return runCatching {
                AuthTabIntent.Builder().build().launch(host.authTab.launcher, uri, domain, path)
            }.isSuccess
        }
    }
}
