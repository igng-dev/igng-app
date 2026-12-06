package net.igng.core.designsystem

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.igng.core.model.AppUpdateUiSnapshot
import net.igng.core.model.CoreDeviceSessionDto
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.MotionIntensity
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import net.igng.core.model.ThemeMode

/**
 * Unified top bar for the "我的" (Profile / Player Center) tab across all IGNG official Android apps.
 * Keeps a calm single-line header (only surfacing a subtitle when the session requires re-auth)
 * and places the canonical Settings gear button with optional silent update indicator on the top-right.
 */
@Composable
fun IgngProfileTopBar(
    sessionExpired: Boolean,
    hasAppUpdate: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    IgngTopBar(
        title = "我的",
        subtitle = if (sessionExpired) "登录会话已失效 · 仅展示本地缓存" else null,
        modifier = modifier,
        actions = {
            Box {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "设置",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (hasAppUpdate) {
                    IgngUpdateDotBadge(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = (-6).dp, y = 6.dp),
                    )
                }
            }
        },
    )
}

/**
 * Unified BBS-style lightweight profile identity header card for the "我的" tab across all IGNG apps.
 * - 54dp circular avatar, 17sp SemiBold display name (`subpageTitle`), muted `@username · #userId` meta line.
 * - Remains visible with a warning badge when the session has expired (paired with [IgngSessionExpiredBanner]).
 * - Accepts an optional lightweight badge row slot (e.g., level/EXP, admin role, reading summary).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IgngProfileHeaderCard(
    account: SavedAccount,
    modifier: Modifier = Modifier,
    avatarUrlOverride: String? = null,
    sessionExpired: Boolean = false,
    onClick: (() -> Unit)? = null,
    badges: (@Composable FlowRowScope.() -> Unit)? = null,
) {
    val colors = IgngTheme.colors
    val resolvedAvatar = avatarUrlOverride ?: account.avatarUrl
    IgngTile(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IgngAvatar(
                name = account.displayName,
                avatarUrl = resolvedAvatar,
                size = 54.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = account.displayName,
                        style = IgngTheme.type.subpageTitle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (sessionExpired) {
                        IgngBadge("已失效", tone = IgngBadgeTone.Warning)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "@${account.username} · #${account.userId}",
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badges != null) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        content = badges,
                    )
                }
            }
        }
    }
}

/**
 * Unified App Settings screen scaffold shared identically by all IGNG official Android apps.
 * Locks in canonical ordering, shared cards, avatar picker, cache clearing, self-updater sheet,
 * and About card, while offering [appSpecificSections] for domain-specific preference cards.
 */
@Composable
fun IgngAppSettingsScaffold(
    appName: String,
    packageName: String,
    versionName: String,
    versionCode: Int,
    activeAccount: SavedAccount?,
    accounts: List<SavedAccount>,
    sessionAuthStatus: SessionAuthStatus,
    familyAccounts: List<FamilySharedAccountHint>,
    avatarUrlOverride: String? = null,
    devices: List<CoreDeviceSessionDto>,
    devicesTotalCount: Int,
    devicesLoading: Boolean,
    devicesError: String?,
    themeMode: ThemeMode,
    motionIntensity: MotionIntensity,
    hapticsEnabled: Boolean,
    cacheSubtitlePrefix: String,
    updateSnapshot: AppUpdateUiSnapshot,
    onBack: () -> Unit,
    onInitialSync: () -> Unit = {},
    onResumeUpdateHost: () -> Unit = {},
    onSignIn: () -> Unit,
    onAddAccount: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onSwitchAccount: suspend (Long) -> Unit,
    onRemoveAccount: (Long) -> Unit,
    onLogoutActive: suspend (expectedUserId: Long) -> Boolean?,
    onUploadAvatar: suspend (fileName: String, mimeType: String, bytes: ByteArray) -> Result<Unit>,
    onSaveUsername: suspend (String) -> Result<Unit>,
    onOpenLoginDevices: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onMotionIntensityChange: (MotionIntensity) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    loadCacheSizeBytes: suspend () -> Long,
    onClearAllCaches: suspend () -> Unit,
    onCheckUpdateNow: () -> Unit,
    onStartUpdate: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onOpenInstallPermission: () -> Result<Unit>,
    onTogglePrerelease: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit = {},
    appSpecificSections: (LazyListScope.() -> Unit)? = null,
) {
    val context = LocalContext.current
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var clearingCache by remember { mutableStateOf(false) }
    var showUpdateSheet by remember { mutableStateOf(false) }

    var usernameInput by remember(activeAccount?.username) { mutableStateOf(activeAccount?.username.orEmpty()) }
    var uploadingAvatar by remember { mutableStateOf(false) }
    var savingUsername by remember { mutableStateOf(false) }

    val authed = activeAccount != null && !sessionAuthStatus.requiresReauth

    LaunchedEffect(Unit) {
        cacheBytes = loadCacheSizeBytes()
        onInitialSync()
    }

    LifecycleResumeEffect(Unit) {
        onResumeUpdateHost()
        onPauseOrDispose { }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploadingAvatar = true
            val payload = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                    Triple(bytes, mime, "avatar_${System.currentTimeMillis()}.jpg")
                }.getOrNull()
            }
            if (payload != null) {
                onUploadAvatar(payload.third, payload.second, payload.first)
                    .onSuccess { onShowMessage("头像已更新并同步") }
                    .onFailure { err ->
                        onShowMessage(err.message?.takeIf { it.isNotBlank() } ?: "头像上传失败")
                    }
            } else {
                onShowMessage("无法读取所选图片")
            }
            uploadingAvatar = false
        }
    }

    val openInstallPermission: () -> Unit = {
        onOpenInstallPermission().onFailure {
            onShowMessage("无法打开系统安装权限设置，请在系统应用设置中手动开启")
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(title = "设置", onBack = onBack)
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 24.dp + navBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Unified Multi-Account Vault + Cross-App Family SSO
                item(key = "accounts") {
                    IgngAccountVaultCard(
                        activeAccount = activeAccount,
                        accounts = accounts,
                        sessionAuthStatus = sessionAuthStatus,
                        familyAccounts = familyAccounts,
                        onSignIn = onSignIn,
                        onAddAccount = onAddAccount,
                        onSyncFamilyAccount = onSyncFamilyAccount,
                        onSwitchAccount = { uid ->
                            scope.launch {
                                onSwitchAccount(uid)
                                onShowMessage("已切换当前账户")
                            }
                        },
                        onRemoveAccount = { uid ->
                            onRemoveAccount(uid)
                            onShowMessage("已移除该账户记录")
                        },
                        onLogoutActive = {
                            activeAccount?.userId?.let { userId ->
                                scope.launch {
                                    val revoked = onLogoutActive(userId) ?: return@launch
                                    onShowMessage(
                                        if (revoked) {
                                            "已退出当前账户"
                                        } else {
                                            "已在本机退出，请稍后在登录设备中确认"
                                        },
                                    )
                                }
                            }
                        },
                    )
                }

                // 2. Unified Profile Identity & Login Devices Security (shared Client API v1)
                if (authed) {
                    item(key = "profile_identity") {
                        IgngProfileIdentityCard(
                            activeAccount = activeAccount!!,
                            avatarUrlOverride = avatarUrlOverride ?: activeAccount.avatarUrl,
                            usernameInput = usernameInput,
                            onUsernameChange = { usernameInput = it },
                            uploadingAvatar = uploadingAvatar,
                            savingUsername = savingUsername,
                            onPickAvatar = {
                                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onSaveUsername = {
                                val next = usernameInput.trim()
                                if (next.isEmpty()) return@IgngProfileIdentityCard
                                scope.launch {
                                    savingUsername = true
                                    onSaveUsername(next)
                                        .onSuccess { onShowMessage("用户名已更新") }
                                        .onFailure { err ->
                                            onShowMessage(err.message?.takeIf { it.isNotBlank() } ?: "用户名更新失败")
                                        }
                                    savingUsername = false
                                }
                            },
                        )
                    }

                    item(key = "devices") {
                        IgngDevicesSecurityEntryCard(
                            devices = devices,
                            totalCount = devicesTotalCount,
                            loading = devicesLoading,
                            error = devicesError,
                            onClick = onOpenLoginDevices,
                        )
                    }
                }

                // 3. Unified Appearance, 3-Tier Motion & Haptics (identical across all IGNG apps)
                item(key = "appearance") {
                    IgngAppearanceMotionSettingsCard(
                        themeMode = themeMode,
                        motionIntensity = motionIntensity,
                        hapticsEnabled = hapticsEnabled,
                        onThemeModeChange = onThemeModeChange,
                        onMotionIntensityChange = onMotionIntensityChange,
                        onHapticsEnabledChange = onHapticsEnabledChange,
                    )
                }

                // 4. App-Specific Preferences Slot (standardized IgngTile + IgngSectionHeader)
                appSpecificSections?.invoke(this)

                // 5. Unified Local Cache, Self-Update & About
                item(key = "cache") {
                    IgngCacheCard(
                        cacheBytes = cacheBytes,
                        subtitlePrefix = cacheSubtitlePrefix,
                        clearing = clearingCache,
                        onClearCache = {
                            scope.launch {
                                clearingCache = true
                                onClearAllCaches()
                                cacheBytes = loadCacheSizeBytes()
                                clearingCache = false
                                onShowMessage("本地缓存已清理")
                            }
                        },
                    )
                }

                item(key = "app_update") {
                    IgngAppUpdateCard(
                        snapshot = updateSnapshot,
                        onCheckNow = onCheckUpdateNow,
                        onStartUpdate = onStartUpdate,
                        onCancelDownload = onCancelUpdateDownload,
                        onOpenInstallPermission = openInstallPermission,
                        onTogglePrerelease = onTogglePrerelease,
                        onOpenReleasePage = { url -> IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark) },
                        onOpenDetails = { showUpdateSheet = true },
                    )
                }

                item(key = "about") {
                    IgngAboutAppCard(
                        appName = appName,
                        packageName = packageName,
                        versionName = versionName,
                        versionCode = versionCode,
                    )
                }
            }
        }
    }

    if (showUpdateSheet) {
        updateSnapshot.activeRelease?.let { release ->
            IgngAppUpdateSheet(
                snapshot = updateSnapshot,
                release = release,
                onDismiss = { showUpdateSheet = false },
                onStartUpdate = onStartUpdate,
                onCancelDownload = onCancelUpdateDownload,
                onOpenInstallPermission = openInstallPermission,
                onOpenReleasePage = { url -> IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark) },
            )
        }
    }
}
