package net.igng.core.designsystem

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.igng.core.model.IgngCoreFormatters
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus

internal fun loginSummary(status: SessionAuthStatus, recovering: Boolean): String = when {
    recovering -> "正在从本机其他应用恢复登录…"
    status == SessionAuthStatus.ACTIVE -> "本机已登录"
    status == SessionAuthStatus.LEGACY_UPGRADE_REQUIRED -> "需要更新登录授权"
    status == SessionAuthStatus.EXPIRED -> "需要重新授权"
    else -> "本机尚未登录"
}

@Composable
internal fun LoginOptionsCard(
    account: SavedAccount?,
    status: SessionAuthStatus,
    diagnostic: String?,
    recovering: Boolean,
    onRetrySync: () -> Unit,
    readLoginStatus: (Context) -> String,
    onRequestExtended: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = IgngTheme.colors
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    val limit = account?.androidSessionLimit?.takeIf { status == SessionAuthStatus.ACTIVE }
    val summary = loginSummary(status, recovering)
    IgngTile(modifier = Modifier.fillMaxWidth()) {
        IgngSectionHeader(title = "登录与同步", subtitle = summary, prominent = true)
        IgngSettingsActionRow(
            title = "检查同步与登录链接",
            subtitle = diagnostic ?: "查看本机应用和浏览器回跳状态",
            onClick = { showDiagnostics = true },
        )
        IgngHairlineDivider()
        IgngSettingsActionRow(
            title = if (limit == null) "允许长期登录" else "续订长期登录",
            subtitle = if (limit == null) {
                "仅在个人设备上开启。通过浏览器验证并确认后，每次续期 90 天，最多 365 天。"
            } else {
                "最晚于 ${IgngCoreFormatters.fullDateTime(limit)} 重新验证。退出可撤销授权。"
            },
            enabled = !recovering,
            onClick = onRequestExtended,
        )
    }

    if (showDiagnostics) {
        var deviceInfo by remember { mutableStateOf("正在检查登录链接…") }
        var revision by remember { mutableStateOf(0) }
        LifecycleResumeEffect(Unit) {
            revision++
            onPauseOrDispose { }
        }
        LaunchedEffect(revision) {
            deviceInfo = withContext(Dispatchers.IO) {
                runCatching { readLoginStatus(context.applicationContext) }
                    .getOrDefault("无法查询系统状态，请检查默认打开方式。")
            }
        }
        IgngDetailSheet(
            title = "同步与登录链接",
            subtitle = summary,
            scrollable = true,
            onDismiss = { showDiagnostics = false },
        ) {
            if (diagnostic != null) {
                Text(diagnostic, style = IgngTheme.type.body, color = colors.textPrimary)
                Spacer(Modifier.height(12.dp))
            }
            Text(deviceInfo, style = IgngTheme.type.body, color = colors.textPrimary)
            Spacer(Modifier.height(12.dp))
            Text(
                "若登录后停在网页，请在系统设置里允许此应用打开支持的链接，返回后重新登录。",
                style = IgngTheme.type.caption,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(14.dp))
            IgngButton(
                text = "重新检查同步",
                onClick = {
                    revision++
                    onRetrySync()
                },
                enabled = !recovering,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            IgngButton(
                text = "打开系统链接设置",
                onClick = {
                    if (!openLinkSettings(context)) onShowMessage("请在系统设置中找到本应用的默认打开方式")
                },
                style = IgngButtonStyle.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun openLinkSettings(context: Context): Boolean {
    val app = Uri.fromParts("package", context.packageName, null)
    fun open(action: String) = runCatching {
        context.startActivity(Intent(action, app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    return (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && open(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS)) ||
        open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
}
