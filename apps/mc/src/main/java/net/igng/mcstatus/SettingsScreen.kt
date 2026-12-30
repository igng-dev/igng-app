package net.igng.mcstatus

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.auth.AuthTabLinks
import net.igng.core.data.rememberIgngDevicesResource
import net.igng.core.designsystem.IgngAppSettingsScaffold
import net.igng.core.designsystem.IgngDevicesSecurityScreen
import net.igng.core.designsystem.IgngReaderTypographySheet
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngSettingsActionRow
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.summaryLabel
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.mcstatus.core.data.IgngAppContainer
import net.igng.mcstatus.core.data.McCacheKeys
import net.igng.mcstatus.core.data.McCachePolicies
import net.igng.mcstatus.core.data.McCacheTags
import net.igng.mcstatus.core.model.AppPreferences

@Composable
fun SettingsScreen(
    container: IgngAppContainer,
    preferences: AppPreferences,
    activeAccount: SavedAccount?,
    sessionAuthStatus: SessionAuthStatus = if (activeAccount != null) SessionAuthStatus.ACTIVE else SessionAuthStatus.SIGNED_OUT,
    accounts: List<SavedAccount>,
    familyAccounts: List<FamilySharedAccountHint> = emptyList(),
    onBack: () -> Unit,
    onOpenLoginDevices: () -> Unit,
    onStartOAuthLogin: (forceLogin: Boolean) -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onSwitchAccount: (Long) -> Unit,
    onRemoveAccount: (Long) -> Unit,
    onRefreshBootstrap: suspend () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val bootstrap by container.bootstrap.collectAsState()
    val updateSnapshot by container.appUpdateManager.snapshot.collectAsState()

    var showReaderSheet by remember { mutableStateOf(false) }

    val canLoadDevices = activeAccount != null && !sessionAuthStatus.requiresReauth
    val devicesController = rememberIgngDevicesResource(
        cache = container.swrCache,
        accountRepository = container.accountRepository,
        cacheKey = McCacheKeys.CORE_DEVICES,
        policy = McCachePolicies.Standard,
        tags = setOf(McCacheTags.DEVICES),
        enabled = canLoadDevices,
        slotKey = "mc_settings_devices",
        onShowMessage = onShowMessage,
    )

    val syncDiagnostic by container.sessionManager.lastFamilySyncDiagnostic.collectAsState()
    val recoveringSession by container.sessionManager.recoveringSession.collectAsState()
    IgngAppSettingsScaffold(
        appName = "IGNG MC",
        packageName = BuildConfig.APPLICATION_ID,
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        activeAccount = activeAccount,
        accounts = accounts,
        sessionAuthStatus = sessionAuthStatus,
        familyAccounts = familyAccounts,
        avatarUrlOverride = bootstrap?.viewer?.user?.avatarUrl ?: activeAccount?.avatarUrl,
        devices = devicesController.devices,
        devicesTotalCount = devicesController.totalCount,
        devicesLoading = devicesController.isInitialLoading,
        devicesError = devicesController.error,
        themeMode = preferences.themeMode,
        motionIntensity = preferences.motionIntensity,
        hapticsEnabled = preferences.hapticsEnabled,
        cacheSubtitlePrefix = "百科文章、图片与更新包",
        updateSnapshot = updateSnapshot,
        onBack = onBack,
        onInitialSync = { container.syncFamilyAccountsAndAutoSignIn() },
        syncDiagnostic = syncDiagnostic,
        recoveringSession = recoveringSession,
        onRetrySync = { container.syncFamilyAccountsAndAutoSignIn(forceRetry = true) },
        readLoginStatus = { AuthTabLinks.describe(it, container.sessionManager) },
        onBrowserLogin = { context, dark, extended ->
            container.sessionManager.launchLogin(context, dark, extendedSession = extended)
        },
        onResumeUpdateHost = { container.appUpdateManager.onResumeHost() },
        onSignIn = { onStartOAuthLogin(false) },
        onAddAccount = { onStartOAuthLogin(true) },
        onSyncFamilyAccount = onSyncFamilyAccount,
        onSwitchAccount = { uid -> onSwitchAccount(uid) },
        onRemoveAccount = onRemoveAccount,
        onLogoutActive = { userId ->
            if (container.activeAccount.value?.userId != userId) {
                null
            } else {
                container.logoutActive(userId)
            }
        },
        onUploadAvatar = { fileName, mime, bytes ->
            when (val res = container.accountRepository.uploadAvatar(fileName, mime, bytes)) {
                is ApiResult.Success -> {
                    container.sessionManager.updateActiveProfile(avatarUrl = res.data.avatarUrl)
                    onRefreshBootstrap()
                    Result.success(Unit)
                }
                is ApiResult.Failure -> Result.failure(IllegalStateException(res.error.message))
            }
        },
        onSaveUsername = { next ->
            when (val res = container.accountRepository.updateUsername(next)) {
                is ApiResult.Success -> {
                    container.sessionManager.updateActiveProfile(username = res.data.username)
                    onRefreshBootstrap()
                    Result.success(Unit)
                }
                is ApiResult.Failure -> Result.failure(IllegalStateException(res.error.message))
            }
        },
        onOpenLoginDevices = onOpenLoginDevices,
        onThemeModeChange = { mode -> scope.launch { container.settingsRepository.setThemeMode(mode) } },
        onMotionIntensityChange = { level -> scope.launch { container.settingsRepository.setMotionIntensity(level) } },
        onHapticsEnabledChange = { enabled -> scope.launch { container.settingsRepository.setHapticsEnabled(enabled) } },
        loadCacheSizeBytes = { container.cacheSizeBytes() },
        onClearAllCaches = { container.clearAllCaches() },
        onCheckUpdateNow = { container.appUpdateManager.checkForUpdatesAsync(manual = true) },
        onStartUpdate = { container.appUpdateManager.startOneClickUpdate() },
        onCancelUpdateDownload = { container.appUpdateManager.cancelDownload() },
        onOpenInstallPermission = { container.appUpdateManager.openInstallPermissionSettings() },
        onTogglePrerelease = { enabled -> container.appUpdateManager.setIncludePrerelease(enabled) },
        onShowMessage = onShowMessage,
        appSpecificSections = {
            item(key = "mc_preferences") {
                IgngTile(modifier = Modifier.fillMaxWidth()) {
                    IgngSectionHeader(
                        title = "百科阅读偏好",
                        subtitle = "IGNG MC 百科文档阅读排版与护眼画布",
                        prominent = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    IgngSettingsActionRow(
                        title = "默认阅读排版与画布",
                        subtitle = preferences.reader.summaryLabel(),
                        onClick = { showReaderSheet = true },
                    )
                }
            }
        },
    )

    if (showReaderSheet) {
        IgngReaderTypographySheet(
            prefs = preferences.reader,
            onUpdate = { transform -> scope.launch { container.settingsRepository.updateReaderPrefs(transform) } },
            onDismiss = { showReaderSheet = false },
        )
    }
}

@Composable
fun LoginDevicesScreen(
    container: IgngAppContainer,
    activeAccount: SavedAccount?,
    sessionAuthStatus: SessionAuthStatus = if (activeAccount != null) SessionAuthStatus.ACTIVE else SessionAuthStatus.SIGNED_OUT,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit = {},
) {
    val canLoadDevices = activeAccount != null && !sessionAuthStatus.requiresReauth
    val devicesController = rememberIgngDevicesResource(
        cache = container.swrCache,
        accountRepository = container.accountRepository,
        cacheKey = McCacheKeys.CORE_DEVICES,
        policy = McCachePolicies.Standard,
        tags = setOf(McCacheTags.DEVICES),
        enabled = canLoadDevices,
        slotKey = "mc_login_devices",
        onShowMessage = onShowMessage,
    )

    IgngDevicesSecurityScreen(
        devices = devicesController.devices,
        totalCount = devicesController.totalCount,
        loading = devicesController.isInitialLoading,
        refreshing = devicesController.isUserRefreshing,
        revalidating = devicesController.isRevalidating,
        error = devicesController.error,
        authenticated = canLoadDevices,
        hasMore = devicesController.hasMore,
        loadingMore = devicesController.loadingMore,
        busyDeviceIds = devicesController.busyDeviceIds,
        onBack = onBack,
        onRefresh = { devicesController.refresh() },
        onLoadMore = { devicesController.loadMore() },
        onRenameDevice = { deviceId, newName -> devicesController.renameDevice(deviceId, newName) },
        onRevokeDevice = { deviceId -> devicesController.revokeDevice(deviceId) },
    )
}
