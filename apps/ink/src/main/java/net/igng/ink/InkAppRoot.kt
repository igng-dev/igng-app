package net.igng.ink

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import net.igng.core.auth.AuthUiState
import net.igng.core.data.LaunchedAppForegroundResumeEffect
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngAuthOverlayHost
import net.igng.core.designsystem.IgngBrowserLauncher
import net.igng.core.designsystem.IgngDockHost
import net.igng.core.designsystem.IgngNavTabItem
import net.igng.core.designsystem.IgngPredictiveNavHost
import net.igng.core.designsystem.IgngPullRefreshStyle
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.LocalIgngDockBottomPadding
import net.igng.core.designsystem.LocalIgngPredictiveBackState
import net.igng.core.designsystem.LocalIgngPullRefreshStyle
import net.igng.core.designsystem.igngComposable
import net.igng.core.designsystem.rememberIgngDockBottomPadding
import net.igng.core.designsystem.rememberIgngPredictiveBackState
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SessionAuthStatus
import net.igng.ink.common.LocalInkCoverImageLoader
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.feature.explore.ExploreCollectionScreen
import net.igng.ink.feature.explore.InkAuthorScreen
import net.igng.ink.feature.explore.InkSearchScreen
import net.igng.ink.feature.profile.FollowedAuthorsScreen
import net.igng.ink.feature.profile.InkLoginDevicesScreen
import net.igng.ink.feature.profile.InkProfileCenterScreen
import net.igng.ink.feature.creator.InkCreatorScreen
import net.igng.ink.feature.profile.InkSettingsScreen
import net.igng.ink.feature.profile.MyAppealsScreen
import net.igng.ink.feature.reader.InkReaderScreen
import net.igng.ink.feature.reader.ReaderSettingsSheet
import net.igng.ink.feature.shelf.InkDownloadsScreen
import net.igng.ink.feature.shelf.ReadingHistoryScreen
import net.igng.ink.feature.shelf.ReadingStatsScreen
import net.igng.ink.feature.shelf.ShelfHomeScreen
import net.igng.ink.feature.work.WorkBackstageScreen
import net.igng.ink.feature.work.WorkDetailScreen
import net.igng.ink.feature.work.WorkEssayDetailScreen
import net.igng.ink.feature.work.WorkEssaysListScreen

@Composable
fun InkAppRoot(
    container: InkAppContainer,
    incomingDeepLinks: Flow<InkRoute>,
) {
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val sessionEpoch by container.sessionEpoch.collectAsState()
    val familyAccounts by container.familyAccounts.collectAsState()
    val authUiState by container.authUiState.collectAsState()
    val initialFamilySyncDone by container.initialFamilySyncDone.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    IgngTheme(
        themeMode = prefs.themeMode,
        motionIntensity = prefs.motionIntensity,
        hapticsEnabled = prefs.hapticsEnabled,
    ) {
        val colors = IgngTheme.colors
        val navController = rememberNavController()
        val snackbarHostState = remember { SnackbarHostState() }

        var sessionExpiredReason by remember { mutableStateOf<String?>(null) }
        var promptedLegacyUserId by remember { mutableStateOf<Long?>(null) }
        var showDefaultReaderPrefs by remember { mutableStateOf(false) }

        fun showToast(msg: String) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(msg)
            }
        }

        fun launchSso(forceSwitchAccount: Boolean = false) {
            container.signInSmart(
                context = context,
                isDark = colors.isDark,
                forceSwitchAccount = forceSwitchAccount,
            )
        }

        fun launchBrowserSso(forceSwitchAccount: Boolean = false) {
            container.oauthManager.launchLogin(
                context = context,
                isDark = colors.isDark,
                forceSwitchAccount = forceSwitchAccount,
            )
        }

        fun syncWithFamilyAccount(hint: FamilySharedAccountHint) {
            container.signInWithFamilyAccount(
                context = context,
                hint = hint,
                isDark = colors.isDark,
            )
        }

        fun navigateTopLevel(target: InkRoute) {
            navController.navigate(target) {
                popUpTo(InkRoute.Shelf) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        // Cross-app family SSO discovery & strong-sync reconciliation on launch & resume
        LaunchedEffect(Unit) {
            container.syncFamilyAccountsAndAutoSignIn(forceRetry = false)
        }
        // Silent cold-start update check (24h cooldown)
        LaunchedEffect(Unit) {
            delay(2500L)
            container.appUpdateManager.checkForUpdatesIfDue()
        }
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    container.syncFamilyAccountsAndAutoSignIn(forceRetry = true)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        // Hydrate & refresh bootstrap on session transitions (respects 15m TTL on cold start;
        // only forces immediate network refresh when switching between accounts/sessions).
        var lastBootstrappedSession by remember { mutableStateOf<Pair<Long?, Int>?>(null) }
        LaunchedEffect(activeAccount?.userId, sessionEpoch) {
            val currentKey = activeAccount?.userId to sessionEpoch
            val isTransition = lastBootstrappedSession != null && lastBootstrappedSession != currentKey
            lastBootstrappedSession = currentKey
            container.syncSessionStampNow()
            container.hydrateCachedBootstrap()
            container.refreshBootstrap(force = isTransition)
        }

        // Cross-device reading progress sync on foreground resume (cheap ETag 304 when unchanged)
        LaunchedAppForegroundResumeEffect(minBackgroundMs = 20_000L) {
            container.revalidateShelfSilentlyIfStale(forceConditional = true)
        }

        // Foreground resume silent bootstrap refresh (after >= 2 min in background)
        LaunchedAppForegroundResumeEffect(minBackgroundMs = 120_000L) {
            container.refreshBootstrapIfStale()
        }

        // Cold-start idle prefetch for Novels, Comics & Tags tabs (delayed so shelf Frame 0 finishes first)
        LaunchedEffect(activeAccount?.userId, sessionEpoch) {
            delay(1_800L)
            container.prefetchIdleTabs()
        }

        // Legacy upgrade notice
        LaunchedEffect(activeAccount?.userId, sessionAuthStatus, initialFamilySyncDone) {
            if (sessionAuthStatus == SessionAuthStatus.ACTIVE) {
                sessionExpiredReason = null
                return@LaunchedEffect
            }
            val uid = activeAccount?.userId
            if (
                initialFamilySyncDone &&
                uid != null &&
                sessionAuthStatus == SessionAuthStatus.LEGACY_UPGRADE_REQUIRED &&
                promptedLegacyUserId != uid
            ) {
                promptedLegacyUserId = uid
                sessionExpiredReason = "本版本已升级至统一 OAuth 2.1 安全认证架构，请重新授权以同步云端书架与阅读进度。"
            }
        }

        // Global 401 session expired observer (non-destructive)
        LaunchedEffect(Unit) {
            container.sessionExpiredNotifier.events.collect { event ->
                if (container.activeAccount.value != null) {
                    sessionExpiredReason = event.message
                }
            }
        }

        // Auth event messages
        LaunchedEffect(Unit) {
            container.authEvents.collect { msg ->
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(msg)
            }
        }

        // Incoming App Links & Shortcuts
        LaunchedEffect(Unit) {
            incomingDeepLinks.collect { route ->
                navController.navigate(route) {
                    launchSingleTop = true
                }
            }
        }

        fun openUrlOrDeepLink(url: String) {
            val uri = runCatching { Uri.parse(url) }.getOrNull()
            val internal = AppRoutes.resolveDeepLink(uri)
            if (internal != null) {
                navController.navigate(internal)
            } else if (uri != null && (uri.scheme == "https" || uri.scheme == "http")) {
                IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark)
            }
        }

        fun NavDestination?.resolveTabId(): String? = when {
            this?.hasRoute<InkRoute.Shelf>() == true -> "shelf"
            this?.hasRoute<InkRoute.Novels>() == true -> "novels"
            this?.hasRoute<InkRoute.Comics>() == true -> "comics"
            this?.hasRoute<InkRoute.Profile>() == true -> "profile"
            else -> null
        }

        fun NavDestination?.isTopLevelTab(): Boolean = resolveTabId() != null

        val currentBackStack by navController.currentBackStackEntryAsState()
        val dest = currentBackStack?.destination
        val activeTabId = dest.resolveTabId()
        val showBottomBar = activeTabId != null
        val dockBottomPadding = rememberIgngDockBottomPadding(dockVisible = showBottomBar)
        val topLevelDockBottomPadding = rememberIgngDockBottomPadding(dockVisible = true)
        val topLevelBottomDp = topLevelDockBottomPadding.calculateBottomPadding()
        val predictiveBackState = rememberIgngPredictiveBackState()

        // 4-Tab Floating Bottom Dock: 书架(默认) / 小说 / 漫画 / 我的
        val tabs = remember {
            listOf(
                IgngNavTabItem("shelf", "书架", Icons.Rounded.CollectionsBookmark, Icons.Outlined.CollectionsBookmark),
                IgngNavTabItem("novels", "小说", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories),
                IgngNavTabItem("comics", "漫画", Icons.Rounded.PhotoLibrary, Icons.Outlined.PhotoLibrary),
                IgngNavTabItem("profile", "我的", Icons.Rounded.Person, Icons.Outlined.Person),
            )
        }

        CompositionLocalProvider(
            LocalIgngDockBottomPadding provides dockBottomPadding,
            LocalIgngPredictiveBackState provides predictiveBackState,
            LocalIgngPullRefreshStyle provides IgngPullRefreshStyle.TopBar,
            LocalInkCoverImageLoader provides container.coverImageLoader,
        ) {
            IgngAmbientCanvas(modifier = Modifier.fillMaxSize()) {
                IgngPredictiveNavHost(
                    navController = navController,
                    startDestination = InkRoute.Shelf,
                    isTopLevelTab = { it.isTopLevelTab() },
                    resolveTabId = { it.resolveTabId() },
                    predictiveBackState = predictiveBackState,
                ) {
                    // Tab 1: Aggregated Bookshelf (Default Start)
                    igngComposable<InkRoute.Shelf> {
                        ShelfHomeScreen(
                            container = container,
                            bottomPadding = topLevelBottomDp,
                            onOpenReader = { workId, nodeId ->
                                navController.navigate(InkRoute.Reader(workId, nodeId, explicitNode = false))
                            },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                            onOpenSearch = { navController.navigate(InkRoute.Search()) },
                            onOpenHistory = { navController.navigate(InkRoute.History) },
                            onOpenDownloads = { navController.navigate(InkRoute.Downloads) },
                            onOpenExploreNovels = { navigateTopLevel(InkRoute.Novels()) },
                            onOpenExploreComics = { navigateTopLevel(InkRoute.Comics()) },
                            onLogin = { launchSso() },
                            onSyncFamilyAccount = ::syncWithFamilyAccount,
                            onShowMessage = ::showToast,
                        )
                    }

                    // Tab 2: Novel Exploration (MANUSCRIPT)
                    igngComposable<InkRoute.Novels> { entry ->
                        val route = entry.toRoute<InkRoute.Novels>()
                        ExploreCollectionScreen(
                            container = container,
                            workType = "MANUSCRIPT",
                            bottomPadding = topLevelBottomDp,
                            initialTag = route.initialTag,
                            onOpenSearch = { type -> navController.navigate(InkRoute.Search(initialType = type)) },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                        )
                    }

                    // Tab 3: Comic Exploration (GALLERY)
                    igngComposable<InkRoute.Comics> { entry ->
                        val route = entry.toRoute<InkRoute.Comics>()
                        ExploreCollectionScreen(
                            container = container,
                            workType = "GALLERY",
                            bottomPadding = topLevelBottomDp,
                            initialTag = route.initialTag,
                            onOpenSearch = { type -> navController.navigate(InkRoute.Search(initialType = type)) },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                        )
                    }

                    // Tab 4: Profile & Account Management
                    igngComposable<InkRoute.Profile> {
                        InkProfileCenterScreen(
                            container = container,
                            bottomPadding = topLevelBottomDp,
                            onLogin = { launchSso() },
                            onSyncFamilyAccount = ::syncWithFamilyAccount,
                            onOpenStats = { navController.navigate(InkRoute.Stats) },
                            onOpenHistory = { navController.navigate(InkRoute.History) },
                            onOpenDownloads = { navController.navigate(InkRoute.Downloads) },
                            onOpenFollowedAuthors = { navController.navigate(InkRoute.FollowedAuthors) },
                            onOpenAppeals = { navController.navigate(InkRoute.Appeals) },
                            onOpenCreator = { navController.navigate(InkRoute.Creator) },
                            onOpenSettings = { navController.navigate(InkRoute.AppSettings) },
                        )
                    }

                    igngComposable<InkRoute.Creator> { InkCreatorScreen(container = container, onBack = { navController.popBackStack() }) }

                    // Search
                    igngComposable<InkRoute.Search> { entry ->
                        val route = entry.toRoute<InkRoute.Search>()
                        InkSearchScreen(
                            container = container,
                            initialType = route.initialType,
                            onBack = { navController.popBackStack() },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                        )
                    }

                    // Reading History
                    igngComposable<InkRoute.History> {
                        ReadingHistoryScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onOpenReader = { workId, nodeId ->
                                navController.navigate(InkRoute.Reader(workId, nodeId, explicitNode = false))
                            },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                        )
                    }

                    // Offline Downloads Manager
                    igngComposable<InkRoute.Downloads> {
                        InkDownloadsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onOpenReader = { workId, nodeId ->
                                navController.navigate(InkRoute.Reader(workId, nodeId, explicitNode = false))
                            },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                            onShowMessage = ::showToast,
                        )
                    }

                    // 30-Day Reading Stats
                    igngComposable<InkRoute.Stats> {
                        ReadingStatsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onLogin = { launchSso() },
                        )
                    }

                    // Followed Authors
                    igngComposable<InkRoute.FollowedAuthors> {
                        FollowedAuthorsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onOpenAuthor = { authorId -> navController.navigate(InkRoute.Author(authorId)) },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                            onLogin = { launchSso() },
                            onShowMessage = ::showToast,
                        )
                    }

                    // Author Page
                    igngComposable<InkRoute.Author> { entry ->
                        val route = entry.toRoute<InkRoute.Author>()
                        InkAuthorScreen(
                            container = container,
                            authorId = route.authorId,
                            onBack = { navController.popBackStack() },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                            onRequireLogin = { launchSso() },
                        )
                    }

                    // Work Detail
                    igngComposable<InkRoute.WorkDetail> { entry ->
                        val route = entry.toRoute<InkRoute.WorkDetail>()
                        WorkDetailScreen(
                            container = container,
                            workId = route.workId,
                            onBack = { navController.popBackStack() },
                            onOpenReader = { workId, nodeId, explicitNode ->
                                val prevEntry = navController.previousBackStackEntry
                                val prevReader = prevEntry
                                    ?.takeIf { it.destination.hasRoute<InkRoute.Reader>() }
                                    ?.let { runCatching { it.toRoute<InkRoute.Reader>() }.getOrNull() }
                                if (prevReader != null && prevReader.workId == workId) {
                                    if (!explicitNode) {
                                        navController.popBackStack()
                                    } else {
                                        navController.navigate(
                                            InkRoute.Reader(workId = workId, nodeId = nodeId, explicitNode = true),
                                        ) {
                                            popUpTo(prevReader) { inclusive = true }
                                        }
                                    }
                                } else {
                                    navController.navigate(
                                        InkRoute.Reader(workId = workId, nodeId = nodeId, explicitNode = explicitNode),
                                    )
                                }
                            },
                            onOpenBookmark = { workId, bm ->
                                val targetRoute = InkRoute.Reader(
                                    workId = workId,
                                    nodeId = bm.nodeId,
                                    explicitNode = true,
                                    targetBlockId = bm.blockId,
                                    targetCharOffset = bm.charOffset,
                                    targetPageId = bm.pageId,
                                    targetPageIndex = bm.pageIndex,
                                )
                                val prevEntry = navController.previousBackStackEntry
                                val prevReader = prevEntry
                                    ?.takeIf { it.destination.hasRoute<InkRoute.Reader>() }
                                    ?.let { runCatching { it.toRoute<InkRoute.Reader>() }.getOrNull() }
                                if (prevReader != null && prevReader.workId == workId) {
                                    navController.navigate(targetRoute) {
                                        popUpTo(prevReader) { inclusive = true }
                                    }
                                } else {
                                    navController.navigate(targetRoute)
                                }
                            },
                            onOpenAuthor = { authorId -> navController.navigate(InkRoute.Author(authorId)) },
                            onOpenTag = { type, tag ->
                                val target = if (type == "GALLERY") InkRoute.Comics(initialTag = tag) else InkRoute.Novels(initialTag = tag)
                                navController.navigate(target)
                            },
                            onOpenEssays = { workId -> navController.navigate(InkRoute.Essays(workId)) },
                            onOpenBackstage = { workId -> navController.navigate(InkRoute.Backstage(workId)) },
                            onOpenDownloads = { navController.navigate(InkRoute.Downloads) },
                            onRequireLogin = { launchSso() },
                            onShowMessage = ::showToast,
                        )
                    }

                    // Immersive Novel & Comic Reader
                    igngComposable<InkRoute.Reader> { entry ->
                        val route = entry.toRoute<InkRoute.Reader>()
                        InkReaderScreen(
                            container = container,
                            workId = route.workId,
                            initialNodeId = route.nodeId,
                            explicitNode = route.explicitNode,
                            initialTargetBlockId = route.targetBlockId,
                            initialTargetCharOffset = route.targetCharOffset,
                            initialTargetPageId = route.targetPageId,
                            initialTargetPageIndex = route.targetPageIndex,
                            onBack = { navController.popBackStack() },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                            onOpenEssays = { workId -> navController.navigate(InkRoute.Essays(workId)) },
                            onOpenEssayDetail = { workId, essayId ->
                                navController.navigate(InkRoute.EssayDetail(workId, essayId))
                            },
                            onOpenDownloads = { navController.navigate(InkRoute.Downloads) },
                            onRequireLogin = { launchSso() },
                            onShowMessage = ::showToast,
                        )
                    }

                    // Author Essays List & Detail
                    igngComposable<InkRoute.Essays> { entry ->
                        val route = entry.toRoute<InkRoute.Essays>()
                        WorkEssaysListScreen(
                            container = container,
                            workId = route.workId,
                            onBack = { navController.popBackStack() },
                            onOpenEssay = { essayId -> navController.navigate(InkRoute.EssayDetail(route.workId, essayId)) },
                        )
                    }

                    igngComposable<InkRoute.EssayDetail> { entry ->
                        val route = entry.toRoute<InkRoute.EssayDetail>()
                        WorkEssayDetailScreen(
                            container = container,
                            workId = route.workId,
                            essayId = route.essayId,
                            onBack = { navController.popBackStack() },
                            onOpenLink = ::openUrlOrDeepLink,
                        )
                    }

                    // Colophon & Backstage (AI Disclosure + Material Repo Viewer)
                    igngComposable<InkRoute.Backstage> { entry ->
                        val route = entry.toRoute<InkRoute.Backstage>()
                        WorkBackstageScreen(
                            container = container,
                            workId = route.workId,
                            onBack = { navController.popBackStack() },
                            onOpenLink = ::openUrlOrDeepLink,
                        )
                    }

                    // Moderation & Appeals
                    igngComposable<InkRoute.Appeals> {
                        MyAppealsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onOpenWorkDetail = { workId -> navController.navigate(InkRoute.WorkDetail(workId)) },
                            onLogin = { launchSso() },
                            onShowMessage = ::showToast,
                        )
                    }

                    // Settings
                    igngComposable<InkRoute.AppSettings> {
                        InkSettingsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onOpenLoginDevices = { navController.navigate(InkRoute.LoginDevices) },
                            onOpenDefaultReaderPrefs = { showDefaultReaderPrefs = true },
                            onOpenDownloads = { navController.navigate(InkRoute.Downloads) },
                            onSignIn = { launchSso(forceSwitchAccount = false) },
                            onAddAccount = { launchSso(forceSwitchAccount = true) },
                            onSyncFamilyAccount = ::syncWithFamilyAccount,
                            onShowMessage = ::showToast,
                        )
                    }

                    // Login Devices (Dedicated Secondary Screen)
                    igngComposable<InkRoute.LoginDevices> {
                        InkLoginDevicesScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onShowMessage = ::showToast,
                        )
                    }
                }

                // Unified Floating Compact Expanding-Pill Dock
                IgngDockHost(
                    visible = showBottomBar,
                    items = tabs,
                    selectedId = activeTabId,
                    onSelect = { target ->
                        if (target != activeTabId) {
                            val route: InkRoute = when (target) {
                                "novels" -> InkRoute.Novels()
                                "comics" -> InkRoute.Comics()
                                "profile" -> InkRoute.Profile
                                else -> InkRoute.Shelf
                            }
                            navigateTopLevel(route)
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = dockBottomPadding.calculateBottomPadding() + 8.dp),
                )

                // Default Reader Preferences Sheet (opened from Profile / Settings)
                if (showDefaultReaderPrefs) {
                    ReaderSettingsSheet(
                        prefs = prefs,
                        isGallery = null,
                        onUpdate = { transform ->
                            scope.launch { container.settingsRepository.updatePreferences(transform) }
                        },
                        onDismiss = { showDefaultReaderPrefs = false },
                    )
                }

                // Unified OAuth exchange veil, auth error & non-destructive session re-auth / family handoff overlay
                IgngAuthOverlayHost(
                    isExchanging = authUiState is AuthUiState.Busy,
                    authError = (authUiState as? AuthUiState.Error)?.message,
                    onDismissAuthError = { container.clearAuthError() },
                    showSessionReauthSheet = sessionExpiredReason != null,
                    sessionAuthStatus = sessionAuthStatus,
                    activeAccount = activeAccount,
                    familyAccounts = familyAccounts,
                    onDismissSessionReauth = { sessionExpiredReason = null },
                    onSignInWithBrowser = { launchBrowserSso(forceSwitchAccount = false) },
                    onSyncWithFamilyAccount = ::syncWithFamilyAccount,
                    sessionReauthReasonOverride = sessionExpiredReason,
                )
            }
        }
    }
}
