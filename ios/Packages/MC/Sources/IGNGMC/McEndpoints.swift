import Foundation
import IGNGCore

public struct McSiteEndpoints: Equatable, Sendable {
    public let apiBaseURL: String
    public let mcBaseURL: String
    public let dashBaseURL: String
    public let ssoBaseURL: String
    public let wikiBaseURL: String
    public let chatBaseURL: String

    public init(
        apiBaseURL: String = "https://www.igng.net",
        mcBaseURL: String = "https://mc.igng.net",
        dashBaseURL: String = "https://dash.igng.net",
        ssoBaseURL: String = "https://sso.igng.net",
        wikiBaseURL: String = "https://wiki.igng.net",
        chatBaseURL: String = "https://chat.igng.net"
    ) {
        self.apiBaseURL = apiBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.mcBaseURL = mcBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.dashBaseURL = dashBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.ssoBaseURL = ssoBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.wikiBaseURL = wikiBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.chatBaseURL = chatBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    public static let production = Self()

    public func mcAvatarURL(username: String, size: Int = 64) -> URL? {
        let trimmed = username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let encoded = trimmed.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) else {
            return nil
        }
        let clamped = min(256, max(16, size))
        return URL(string: "\(apiBaseURL)/api/v1/mc/avatars/\(encoded)?size=\(clamped)")
    }

    public func snapshotMapURLs(seasonSlug: String) -> [URL] {
        guard let encoded = seasonSlug.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) else {
            return []
        }
        return [
            URL(string: "\(mcBaseURL)/map-snapshots/\(encoded).webp"),
            URL(string: "\(mcBaseURL)/map-snapshots/\(encoded).png")
        ].compactMap { $0 }
    }

    public func liveMapWebURL(familySlug: String, seasonSlug: String? = nil) -> URL? {
        guard let fam = familySlug.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) else {
            return nil
        }
        if let seasonSlug, !seasonSlug.isEmpty,
           let sea = seasonSlug.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) {
            return URL(string: "\(mcBaseURL)/map/\(fam)/\(sea)")
        }
        return URL(string: "\(mcBaseURL)/map/\(fam)")
    }

    public var dashCharactersURL: URL? { URL(string: "\(dashBaseURL)/mc/characters") }
    public var dashAccountURL: URL? { URL(string: "\(dashBaseURL)/mc") }
}

public enum ServerThemeKey: String, CaseIterable, Sendable {
    case clear = "clear"
    case liteServer = "lite-server"
    case mods = "mods"
    case ban = "ban"
    case mcservers = "mcservers"

    public var displayName: String {
        switch self {
        case .clear: "纯净服"
        case .liteServer: "轻量玩法服"
        case .mods: "MOD周目服"
        case .ban: "作弊服"
        case .mcservers: "档案馆"
        }
    }

    public var badge: String {
        switch self {
        case .clear: "官方纯净"
        case .liteServer: "轻松养老"
        case .mods: "轮换周目"
        case .ban: "开放外挂"
        case .mcservers: "历史存档"
        }
    }

    public var accentHex: UInt32 {
        switch self {
        case .clear: 0xFF10B981
        case .liteServer: 0xFFF59E0B
        case .mods: 0xFF8B5CF6
        case .ban: 0xFFEF4444
        case .mcservers: 0xFF06B6D4
        }
    }

    public static func resolve(_ raw: String?) -> ServerThemeKey {
        let normalized = raw?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        if let direct = Self(rawValue: normalized) { return direct }
        if normalized.contains("mod") { return .mods }
        if normalized.contains("ban") || normalized.contains("cheat") { return .ban }
        if normalized.contains("lite") { return .liteServer }
        if normalized.contains("archive") || normalized.contains("mcserver") { return .mcservers }
        return .clear
    }
}

public enum McAdminRole: Int, Hashable, Sendable {
    case admin = 1
    case techAdmin = 2
    case superAdmin = 3

    case discipline = 4
    case chat = 5

    public var label: String {
        switch self {
        case .admin: "管理员"
        case .techAdmin: "技术管理员"
        case .superAdmin: "服主"
        case .chat: "社群管理"
        case .discipline: "裁决管理"
        }
    }

    public var isElevated: Bool { self == .techAdmin || self == .superAdmin }

    public static func fromWire(_ value: String?) -> McAdminRole? {
        switch value?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "ADMIN": .admin
        case "TECHADMIN", "TECH": .techAdmin
        case "DISCIPLINE": .discipline
        case "CHAT": .chat
        case "SUPERADMIN": .superAdmin
        default: nil
        }
    }
}

public enum McErrorMapper {
    public static func message(for error: Error) -> String {
        guard let apiError = error as? ApiError else {
            return error.localizedDescription
        }
        switch apiError.errorCode {
        case "mc.account_not_bound":
            return "请先前往网页端绑定并核验 Minecraft 游戏角色"
        case "mc.account_already_bound":
            return "该游戏角色已被其他 IGNG 账号绑定"
        case "mc.credential_invalid", "auth.credential_invalid":
            return "原游戏密码校验失败，请检查后重试"
        case "mc.crypto_expired":
            return "加密验证已过期，请重试修改"
        case "ticket.not_found":
            return "未找到该工单或暂无查看权限"
        case "ticket.already_closed":
            return "该工单已结单"
        case "ticket.already_open":
            return "该工单处于处理中"
        case "ticket.conflict", "conflict.etag_mismatch":
            return "工单信息已被更新，请刷新后再试"
        case "vault.unavailable":
            return "跨服仓库服务暂时不可用，请稍后重试"
        default:
            return apiError.message
        }
    }
}

public enum McFormatters {
    public static func decimal(_ value: Double?, digits: Int = 1, suffix: String = "") -> String {
        guard let value else { return "—" }
        return String(format: "%.\(digits)f", value) + suffix
    }

    public static func number(_ value: Int?) -> String {
        guard let value else { return "—" }
        return IgngFormatters.compactCount(value)
    }

    public static func number64(_ value: Int64?) -> String {
        guard let value else { return "—" }
        return IgngFormatters.compactNumber(value)
    }

    public static func playTime(seconds: Int64) -> String {
        guard seconds > 0 else { return "0 分钟" }
        let hours = seconds / 3600
        let minutes = (seconds % 3600) / 60
        if hours >= 24 {
            let days = hours / 24
            let remHours = hours % 24
            return remHours > 0 ? "\(days)天 \(remHours)小时" : "\(days)天"
        }
        if hours > 0 {
            return minutes > 0 ? "\(hours)小时 \(minutes)分" : "\(hours)小时"
        }
        return "\(max(1, minutes))分钟"
    }

    public static func seasonStateLabel(_ state: String) -> String {
        switch state.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "live": "当前周目"
        case "persistent": "常驻开放"
        case "archived": "历史归档"
        case "hibernating": "休眠"
        case "retired": "已关停"
        case "planned", "upcoming": "筹备中"
        case "ended": "已完结"
        default: state.isEmpty ? "开放中" : state
        }
    }

    public static func statusLabel(_ status: String) -> String {
        switch status.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "online", "good", "healthy", "ok": "在线"
        case "degraded", "warn", "warning", "stale": "波动"
        case "offline", "critical", "down", "unreachable", "error": "离线"
        default: "未知"
        }
    }

    public static func coordinates(x: Double?, y: Double?, z: Double?) -> String? {
        guard let x, let y, let z else { return nil }
        return "\(Int(x.rounded())), \(Int(y.rounded())), \(Int(z.rounded()))"
    }
}
