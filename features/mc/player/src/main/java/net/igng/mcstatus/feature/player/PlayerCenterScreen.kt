package net.igng.mcstatus.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MilitaryTech
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.runSuspendCatching
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngFamilySsoBanner
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngProfileHeaderCard
import net.igng.core.designsystem.IgngProfileTopBar
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngSessionExpiredBanner
import net.igng.core.designsystem.IgngSignInHeroCard
import net.igng.core.designsystem.IgngTheme
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SavedAccount
import net.igng.core.model.SessionAuthStatus
import net.igng.mcstatus.core.data.BoundMcAccountDto
import net.igng.mcstatus.core.data.McCacheKeys
import net.igng.mcstatus.core.data.McCachePolicies
import net.igng.mcstatus.core.data.McCacheTags
import net.igng.mcstatus.core.data.PlayerRepository
import net.igng.mcstatus.core.data.TicketListResponse
import net.igng.mcstatus.core.data.TicketRepository
import net.igng.mcstatus.core.model.adminRole

enum class PlayerDestination {
    CHARACTERS,
    TICKETS,
    DISCIPLINE,
    CREATE_TICKET,
    VAULT,
    ACTIVITY,
    LANDS,
    TELEPORTS,
    FAKE_PLAYERS,
    STATS,
    MEDALS,
    PERFECT,
    PERMISSIONS,
    ADMIN_CONSOLE,
    SETTINGS,
}

@Composable
fun PlayerCenterScreen(
    activeAccount: SavedAccount?,
    access: net.igng.mcstatus.core.model.McAccess,
    ticketScope: String,
    sessionAuthStatus: SessionAuthStatus = if (activeAccount != null) SessionAuthStatus.ACTIVE else SessionAuthStatus.SIGNED_OUT,
    sessionEpoch: Int = 0,
    familyAccounts: List<FamilySharedAccountHint> = emptyList(),
    hasAppUpdate: Boolean = false,
    playerRepository: PlayerRepository,
    ticketRepository: TicketRepository,
    bottomPadding: PaddingValues,
    onSignIn: () -> Unit,
    onBrowserLogin: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onRefreshFamilySync: () -> Unit = {},
    onOpenPassport: (Int) -> Unit,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val colors = IgngTheme.colors
    val sessionExpired = activeAccount != null && sessionAuthStatus.requiresReauth
    val isActiveSession = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE

    val (ticketsState, ticketsHandle) = rememberSwrResource<TicketListResponse>(
        cache = ticketRepository.swrCache,
        cacheKey = McCacheKeys.ticketsList(relation = ticketScope, includeClosed = false, query = ""),
        scope = IgngCacheScope.USER_ONLY,
        policy = McCachePolicies.Standard,
        tags = setOf(McCacheTags.TICKETS),
        enabled = isActiveSession,
        slotKey = "player_center_tickets",
    ) {
        runSuspendCatching { ticketRepository.list(net.igng.mcstatus.core.data.TicketQuery(admin = ticketScope == "admin", relation = ticketScope, status = "open"), 1) }
    }

    val (accountsState, accountsHandle) = rememberSwrResource<List<BoundMcAccountDto>>(
        cache = playerRepository.swrCache,
        cacheKey = McCacheKeys.PLAYER_ACCOUNTS,
        scope = IgngCacheScope.USER_ONLY,
        policy = McCachePolicies.Standard,
        tags = setOf(McCacheTags.PLAYER_ACCOUNTS),
        enabled = isActiveSession,
        slotKey = "player_center_accounts",
    ) {
        runSuspendCatching { playerRepository.fetchBoundAccounts() }
    }

    val openTicketCount = ticketsState.data?.let { it.total.coerceAtLeast(it.resolvedTickets.size) } ?: 0
    val boundCount = accountsState.data?.size
    val refreshing = ticketsState.isUserRefreshing || accountsState.isUserRefreshing

    IgngAmbientCanvas {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            IgngProfileTopBar(
                sessionExpired = sessionExpired,
                hasAppUpdate = hasAppUpdate,
                onOpenSettings = { onNavigate(PlayerDestination.SETTINGS) },
            )

            IgngPullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    onRefreshFamilySync()
                    if (isActiveSession) {
                        ticketsHandle.refresh()
                        accountsHandle.refresh()
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = bottomPadding.calculateBottomPadding() + 20.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (activeAccount == null) {
                        if (familyAccounts.isNotEmpty()) {
                            item(key = "familySsoHero") {
                                IgngFamilySsoBanner(
                                    familyAccounts = familyAccounts,
                                    onContinueWithFamilyAccount = onSyncFamilyAccount,
                                )
                            }
                        }
                        item(key = "signedOutHero") {
                            IgngSignInHeroCard(
                                description = "通过官方 SSO 页面完成授权，客户端不接触明文密码。登录后可管理游戏角色、工单、跨服仓库与领地资产。",
                                hasFamilyAccounts = familyAccounts.isNotEmpty(),
                                onSignIn = onSignIn,
                            )
                        }
                        return@LazyColumn
                    }

                    if (sessionExpired) {
                        item(key = "sessionExpiredBanner") {
                            IgngSessionExpiredBanner(
                                sessionAuthStatus = sessionAuthStatus,
                                activeAccount = activeAccount,
                                familyAccounts = familyAccounts,
                                legacyDescription = "当前账户仍保留旧版登录凭证，可通过 IGNG SSO 重新授权或从本机其他 IGNG 应用一键同步，恢复角色管理、工单与跨服仓库等个人数据。",
                                expiredDescription = "当前仅展示本地缓存的账户标识与公开主页入口；角色管理、工单、仓库等个人数据需重新授权后同步。",
                                onSignIn = onSignIn,
                                onSignInWithBrowser = onBrowserLogin,
                                onSyncWithFamilyAccount = onSyncFamilyAccount,
                            )
                        }
                    }

                    // 1. Lightweight BBS-style Player Passport Header Card (tap → Public Passport)
                    item(key = "passport") {
                        val role = if (!sessionExpired) activeAccount.adminRole else null
                        IgngProfileHeaderCard(
                            account = activeAccount,
                            sessionExpired = sessionExpired,
                            onClick = { onOpenPassport(activeAccount.userIdInt) },
                            badges = if (role != null) {
                                { IgngBadge(role.label, tone = IgngBadgeTone.Accent) }
                            } else {
                                null
                            },
                        )
                    }

                    // 2. Core Service Group (single canonical ticket entry — zero duplication)
                    item(key = "coreGroup") {
                        IgngGroupedSection(
                            title = "角色与服务",
                            actionLabel = "+ 创建工单",
                            onAction = { onNavigate(PlayerDestination.CREATE_TICKET) },
                        ) {
                            IgngListRow(
                                title = "工单中心",
                                icon = Icons.Outlined.ConfirmationNumber,
                                trailing = if (!sessionExpired && openTicketCount > 0) {
                                    { IgngBadge("$openTicketCount 进行中", tone = IgngBadgeTone.Accent) }
                                } else {
                                    null
                                },
                                onClick = { onNavigate(PlayerDestination.TICKETS) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "我的处罚与申诉",
                                icon = Icons.Outlined.ConfirmationNumber,
                                onClick = { onNavigate(PlayerDestination.DISCIPLINE) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "我的角色",
                                value = if (!sessionExpired && boundCount != null) "$boundCount 个" else null,
                                icon = Icons.Outlined.Person,
                                onClick = { onNavigate(PlayerDestination.CHARACTERS) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "跨服仓库",
                                icon = Icons.Outlined.Inventory2,
                                onClick = { onNavigate(PlayerDestination.VAULT) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "登录与活动",
                                icon = Icons.Outlined.History,
                                onClick = { onNavigate(PlayerDestination.ACTIVITY) },
                                showDivider = false,
                            )
                        }
                    }

                    // 3. World & Building Group
                    item(key = "worldGroup") {
                        IgngGroupedSection(title = "世界与建造") {
                            IgngListRow(
                                title = "我的领地",
                                icon = Icons.Outlined.Map,
                                onClick = { onNavigate(PlayerDestination.LANDS) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "传送点",
                                icon = Icons.Outlined.Explore,
                                onClick = { onNavigate(PlayerDestination.TELEPORTS) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "我的假人",
                                icon = Icons.Outlined.SmartToy,
                                onClick = { onNavigate(PlayerDestination.FAKE_PLAYERS) },
                                showDivider = false,
                            )
                        }
                    }

                    // 4. Identity & Honors Group
                    item(key = "identityGroup") {
                        IgngGroupedSection(title = "身份与荣誉") {
                            IgngListRow(
                                title = "游戏统计",
                                icon = Icons.Outlined.BarChart,
                                onClick = { onNavigate(PlayerDestination.STATS) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "我的勋章",
                                icon = Icons.Outlined.MilitaryTech,
                                onClick = { onNavigate(PlayerDestination.MEDALS) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "完美之人",
                                icon = Icons.Outlined.WorkspacePremium,
                                onClick = { onNavigate(PlayerDestination.PERFECT) },
                                showDivider = true,
                            )
                            IgngListRow(
                                title = "游戏权限",
                                icon = Icons.Outlined.Key,
                                onClick = { onNavigate(PlayerDestination.PERMISSIONS) },
                                showDivider = false,
                            )
                        }
                    }

                    // 5. Role-Gated Admin Pocket Console
                    if (!sessionExpired && access.allows("canAccessAdminConsole")) {
                        item(key = "adminEntry") {
                            IgngGroupedSection(title = "站点管理") {
                                IgngListRow(
                                    title = "管理员面板",
                                    icon = Icons.Outlined.AdminPanelSettings,
                                    iconTint = colors.warning,
                                    trailing = { IgngBadge(access.label, tone = IgngBadgeTone.Warning) },
                                    onClick = { onNavigate(PlayerDestination.ADMIN_CONSOLE) },
                                    showDivider = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
