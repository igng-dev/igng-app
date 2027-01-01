package net.igng.mcstatus.core.model

import net.igng.core.model.MotionIntensity
import net.igng.core.model.ReaderTypographyPrefs
import net.igng.core.model.SavedAccount
import net.igng.core.model.ThemeMode
import net.igng.core.model.V1Id

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable



enum class ServerThemeKey(
    val key: String,
    val displayName: String,
    val badge: String,
    val accentHex: Long,
) {
    CLEAR("clear", "纯净服", "官方纯净", 0xFF10B981),
    LITE_SERVER("lite-server", "轻量玩法服", "轻松养老", 0xFFF59E0B),
    MODS("mods", "MOD周目服", "轮换周目", 0xFF8B5CF6),
    BAN("ban", "作弊服", "开放外挂", 0xFFEF4444),
    MCSERVERS("mcservers", "档案馆", "历史存档", 0xFF06B6D4),
    ;

    companion object {
        fun resolve(raw: String?): ServerThemeKey {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.key == normalized } ?: when {
                normalized.contains("mod") -> MODS
                normalized.contains("ban") || normalized.contains("cheat") -> BAN
                normalized.contains("lite") -> LITE_SERVER
                normalized.contains("archive") || normalized.contains("mcserver") -> MCSERVERS
                else -> CLEAR
            }
        }
    }
}

enum class McAdminRole(val label: String) {
    ADMIN("管理员"), TECHADMIN("技术管理"), SUPERADMIN("服主"), CHAT("社群管理"), DISCIPLINE("裁决管理");

    companion object {
        fun fromWire(value: String?): McAdminRole? =
            entries.firstOrNull { it.name == value?.trim()?.uppercase() }
    }
}

/** A supplied matrix is authoritative, including explicit denials for an otherwise valid role. */
data class McAccess(
    val roles: Set<McAdminRole>,
    val capabilities: Map<String, Boolean>?,
) {
    val label: String get() = roles.joinToString(" · ") { it.label }.ifBlank { "管理中心" }
    fun allows(capability: String): Boolean {
        capabilities?.let { return it[capability] == true }
        // Older gateways only served the four legacy sections.
        return when (capability) {
            "canAccessAdminConsole", "canAccessTickets", "canAccessPlayers",
            "canAccessPunishments", "canAccessHistorian", "canAccessHealth" -> roles.isNotEmpty()
            "canAccessOps" -> McAdminRole.TECHADMIN in roles || McAdminRole.SUPERADMIN in roles
            else -> false
        }
    }

    companion object {
        fun resolve(viewer: BootstrapViewerDto?, saved: McAdminRole?): McAccess {
            val roles = if (viewer == null) listOfNotNull(saved) else
                (viewer.adminRoles + listOfNotNull(viewer.adminRole)).mapNotNull(McAdminRole::fromWire)
            return McAccess(roles.toSet(), viewer?.capabilities)
        }
    }
}

@Serializable
data class BootstrapUrlsDto(
    @SerialName("api_base_url") val apiBaseUrl: String = "https://www.igng.net",
    @SerialName("sso_base_url") val ssoBaseUrl: String = "https://sso.igng.net",
    @SerialName("mc_web_url") val mcWebUrl: String = "https://mc.igng.net",
    @SerialName("dash_web_url") val dashWebUrl: String = "https://dash.igng.net",
    @SerialName("wiki_web_url") val wikiWebUrl: String = "https://wiki.igng.net",
    @SerialName("map_web_url") val mapWebUrl: String = "https://mc.igng.net/map",
)

@Serializable
data class FeatureAvailabilityDto(
    val available: Boolean = false,
    val reason: String? = null,
)

@Serializable
data class BootstrapFeaturesDto(
    @SerialName("login_history") val loginHistory: FeatureAvailabilityDto = FeatureAvailabilityDto(),
    @SerialName("penalty_history") val penaltyHistory: FeatureAvailabilityDto = FeatureAvailabilityDto(),
    @SerialName("mc_account_bind_web_only") val mcAccountBindWebOnly: Boolean = true,
    @SerialName("wiki_default_kb") val wikiDefaultKb: String = "IGNGmc",
)

@Serializable
data class BootstrapUserDto(
    val id: String = "",
    @SerialName("numeric_id") val numericId: Int = 0,
    val username: String = "",
    val nickname: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
) {
    val resolvedNumericId: Int
        get() = if (numericId > 0) numericId else (V1Id.parseNumeric(id) ?: 0)
}

@Serializable
data class BootstrapBoundAccountDto(
    @SerialName("account_id") val accountId: String = "",
    val username: String = "",
    val uuid: String? = null,
    @SerialName("uuid_provenance") val uuidProvenance: String? = null,
    val verified: Boolean = false,
    @SerialName("is_public") val isPublic: Boolean = false,
)

@Serializable
data class BootstrapViewerDto(
    val authenticated: Boolean = false,
    val user: BootstrapUserDto? = null,
    @SerialName("admin_role") val adminRole: String? = null,
    @SerialName("admin_roles") val adminRoles: List<String> = emptyList(),
    val capabilities: Map<String, Boolean>? = null,
    @SerialName("is_mc_admin") val isMcAdmin: Boolean = false,
    @SerialName("is_elevated_admin") val isElevatedAdmin: Boolean = false,
    @SerialName("bound_mc_accounts") val boundMcAccounts: List<BootstrapBoundAccountDto> = emptyList(),
)

@Serializable
data class BootstrapResponse(
    @SerialName("api_version") val apiVersion: String = "1.15",
    @SerialName("contract_version") val contractVersion: String = "1.15.0",
    @SerialName("server_time") val serverTime: String? = null,
    val urls: BootstrapUrlsDto = BootstrapUrlsDto(),
    val features: BootstrapFeaturesDto = BootstrapFeaturesDto(),
    val viewer: BootstrapViewerDto = BootstrapViewerDto(),
)

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val motionIntensity: MotionIntensity = MotionIntensity.FULL,
    val hapticsEnabled: Boolean = true,
    val reader: ReaderTypographyPrefs = ReaderTypographyPrefs(),
)

@Serializable
data class WikiReadingProgress(
    val pageId: Int = 0,
    val progressRatio: Float = 0f,
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
    val updatedAtMs: Long = 0L,
) {
    val progressPercent: Int
        get() = (progressRatio.coerceIn(0f, 1f) * 100f).toInt()
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Content<T>(val data: T, val refreshing: Boolean = false) : UiState<T>
    data class Error(val message: String, val code: String? = null) : UiState<Nothing>
}

val SavedAccount.adminRole: McAdminRole?
    get() = McAdminRole.fromWire(adminRoleWire)
