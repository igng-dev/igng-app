import Foundation
import IGNGCore

// MARK: - Bootstrap (/api/v1/mc/bootstrap)

public struct McBootstrapUrlsDTO: Codable, Equatable, Sendable {
    public let apiBaseURL: String
    public let ssoBaseURL: String
    public let mcWebURL: String
    public let dashWebURL: String
    public let wikiWebURL: String
    public let mapWebURL: String

    enum CodingKeys: String, CodingKey {
        case apiBaseURL = "api_base_url"
        case ssoBaseURL = "sso_base_url"
        case mcWebURL = "mc_web_url"
        case dashWebURL = "dash_web_url"
        case wikiWebURL = "wiki_web_url"
        case mapWebURL = "map_web_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiBaseURL = try c.decodeIfPresent(String.self, forKey: .apiBaseURL) ?? "https://www.igng.net"
        ssoBaseURL = try c.decodeIfPresent(String.self, forKey: .ssoBaseURL) ?? "https://sso.igng.net"
        mcWebURL = try c.decodeIfPresent(String.self, forKey: .mcWebURL) ?? "https://mc.igng.net"
        dashWebURL = try c.decodeIfPresent(String.self, forKey: .dashWebURL) ?? "https://dash.igng.net"
        wikiWebURL = try c.decodeIfPresent(String.self, forKey: .wikiWebURL) ?? "https://wiki.igng.net"
        mapWebURL = try c.decodeIfPresent(String.self, forKey: .mapWebURL) ?? "https://mc.igng.net/map"
    }
}

public struct McFeatureAvailabilityDTO: Codable, Equatable, Sendable {
    public let available: Bool
    public let reason: String?

    public init(available: Bool = false, reason: String? = nil) {
        self.available = available
        self.reason = reason
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? false
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
    }
}

public struct McBootstrapFeaturesDTO: Codable, Equatable, Sendable {
    public let loginHistory: McFeatureAvailabilityDTO
    public let penaltyHistory: McFeatureAvailabilityDTO
    public let mcAccountBindWebOnly: Bool
    public let wikiDefaultKb: String

    enum CodingKeys: String, CodingKey {
        case loginHistory = "login_history"
        case penaltyHistory = "penalty_history"
        case mcAccountBindWebOnly = "mc_account_bind_web_only"
        case wikiDefaultKb = "wiki_default_kb"
    }

    public init(
        loginHistory: McFeatureAvailabilityDTO = McFeatureAvailabilityDTO(),
        penaltyHistory: McFeatureAvailabilityDTO = McFeatureAvailabilityDTO(),
        mcAccountBindWebOnly: Bool = true,
        wikiDefaultKb: String = "IGNGmc"
    ) {
        self.loginHistory = loginHistory
        self.penaltyHistory = penaltyHistory
        self.mcAccountBindWebOnly = mcAccountBindWebOnly
        self.wikiDefaultKb = wikiDefaultKb
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        loginHistory = try c.decodeIfPresent(McFeatureAvailabilityDTO.self, forKey: .loginHistory) ?? McFeatureAvailabilityDTO()
        penaltyHistory = try c.decodeIfPresent(McFeatureAvailabilityDTO.self, forKey: .penaltyHistory) ?? McFeatureAvailabilityDTO()
        mcAccountBindWebOnly = try c.decodeIfPresent(Bool.self, forKey: .mcAccountBindWebOnly) ?? true
        wikiDefaultKb = try c.decodeIfPresent(String.self, forKey: .wikiDefaultKb) ?? "IGNGmc"
    }
}

public struct McBootstrapUserDTO: Codable, Equatable, Sendable {
    public let id: String
    public let numericID: Int
    public let username: String
    public let nickname: String?
    public let avatarURL: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericID = "numeric_id"
        case username, nickname
        case avatarURL = "avatar_url"
    }

    public var resolvedNumericID: Int {
        numericID > 0 ? numericID : (V1ID.parseNumeric(id) ?? 0)
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericID = try c.decodeIfPresent(Int.self, forKey: .numericID) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname)
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
    }
}

public struct McBootstrapBoundAccountDTO: Codable, Equatable, Sendable {
    public let accountID: String
    public let username: String
    public let uuid: String?
    public let uuidProvenance: String?
    public let verified: Bool
    public let isPublic: Bool

    enum CodingKeys: String, CodingKey {
        case accountID = "account_id"
        case username, uuid
        case uuidProvenance = "uuid_provenance"
        case verified
        case isPublic = "is_public"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountID = try c.decodeIfPresent(String.self, forKey: .accountID) ?? ""
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        uuidProvenance = try c.decodeIfPresent(String.self, forKey: .uuidProvenance)
        verified = try c.decodeIfPresent(Bool.self, forKey: .verified) ?? false
        isPublic = try c.decodeIfPresent(Bool.self, forKey: .isPublic) ?? false
    }
}

public struct McBootstrapViewerDTO: Codable, Equatable, Sendable {
    public let authenticated: Bool
    public let user: McBootstrapUserDTO?
    public let adminRole: String?
    public let adminRoles: [String]
    public let capabilities: [String: Bool]?
    public let isMcAdmin: Bool
    public let isElevatedAdmin: Bool
    public let boundMcAccounts: [McBootstrapBoundAccountDTO]

    enum CodingKeys: String, CodingKey {
        case authenticated, user
        case adminRole = "admin_role"
        case adminRoles = "admin_roles"
        case capabilities
        case isMcAdmin = "is_mc_admin"
        case isElevatedAdmin = "is_elevated_admin"
        case boundMcAccounts = "bound_mc_accounts"
    }

    public var resolvedAdminRole: McAdminRole? { McAdminRole.fromWire(adminRole) }

    public init(
        authenticated: Bool = false,
        user: McBootstrapUserDTO? = nil,
        adminRole: String? = nil,
        adminRoles: [String] = [],
        capabilities: [String: Bool]? = nil,
        isMcAdmin: Bool = false,
        isElevatedAdmin: Bool = false,
        boundMcAccounts: [McBootstrapBoundAccountDTO] = []
    ) {
        self.authenticated = authenticated
        self.user = user
        self.adminRole = adminRole
        self.adminRoles = adminRoles
        self.capabilities = capabilities
        self.isMcAdmin = isMcAdmin
        self.isElevatedAdmin = isElevatedAdmin
        self.boundMcAccounts = boundMcAccounts
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authenticated = try c.decodeIfPresent(Bool.self, forKey: .authenticated) ?? false
        user = try c.decodeIfPresent(McBootstrapUserDTO.self, forKey: .user)
        adminRole = try c.decodeIfPresent(String.self, forKey: .adminRole)
        adminRoles = try c.decodeIfPresent([String].self, forKey: .adminRoles) ?? []
        capabilities = try c.decodeIfPresent([String: Bool].self, forKey: .capabilities)
        isMcAdmin = try c.decodeIfPresent(Bool.self, forKey: .isMcAdmin) ?? false
        isElevatedAdmin = try c.decodeIfPresent(Bool.self, forKey: .isElevatedAdmin) ?? false
        boundMcAccounts = try c.decodeIfPresent([McBootstrapBoundAccountDTO].self, forKey: .boundMcAccounts) ?? []
    }
}

public struct McBootstrapResponse: Codable, Equatable, Sendable {
    public let apiVersion: String
    public let contractVersion: String
    public let serverTime: String?
    public let urls: McBootstrapUrlsDTO?
    public let features: McBootstrapFeaturesDTO
    public let viewer: McBootstrapViewerDTO

    enum CodingKeys: String, CodingKey {
        case apiVersion = "api_version"
        case contractVersion = "contract_version"
        case serverTime = "server_time"
        case urls, features, viewer
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiVersion = try c.decodeIfPresent(String.self, forKey: .apiVersion) ?? "1.15"
        contractVersion = try c.decodeIfPresent(String.self, forKey: .contractVersion) ?? "1.15.0"
        serverTime = try c.decodeIfPresent(String.self, forKey: .serverTime)
        urls = try c.decodeIfPresent(McBootstrapUrlsDTO.self, forKey: .urls)
        features = try c.decodeIfPresent(McBootstrapFeaturesDTO.self, forKey: .features) ?? McBootstrapFeaturesDTO()
        viewer = try c.decodeIfPresent(McBootstrapViewerDTO.self, forKey: .viewer) ?? McBootstrapViewerDTO()
    }
}

// MARK: - Polymorphic JSON Value

public enum McJSONValue: Codable, Equatable, Hashable, Sendable {
    case string(String)
    case number(Double)
    case bool(Bool)
    case null
    case array([McJSONValue])
    case object([String: McJSONValue])

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let b = try? container.decode(Bool.self) {
            self = .bool(b)
        } else if let n = try? container.decode(Double.self) {
            self = .number(n)
        } else if let s = try? container.decode(String.self) {
            self = .string(s)
        } else if let a = try? container.decode([McJSONValue].self) {
            self = .array(a)
        } else if let o = try? container.decode([String: McJSONValue].self) {
            self = .object(o)
        } else {
            self = .null
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .string(let s): try container.encode(s)
        case .number(let n): try container.encode(n)
        case .bool(let b): try container.encode(b)
        case .null: try container.encodeNil()
        case .array(let a): try container.encode(a)
        case .object(let o): try container.encode(o)
        }
    }

    public var stringValue: String? {
        switch self {
        case .string(let s): s
        case .number(let n): n.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(n)) : String(n)
        case .bool(let b): b ? "允许" : "禁止"
        default: nil
        }
    }

    public var boolValue: Bool? {
        switch self {
        case .bool(let b): return b
        case .string(let s):
            switch s.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
            case "true", "allow", "1", "yes": return true
            case "false", "deny", "0", "no": return false
            default: return nil
            }
        case .number(let n): return n != 0
        default: return nil
        }
    }
}

// MARK: - Server Catalog & MOTD (/api/v1/mc/servers, /motd)

public struct McServerPluginItemDTO: Codable, Equatable, Hashable, Sendable {
    public let label: String
    public let href: String?
    public let value: String?

    public var displayTitle: String { label.isEmpty ? (value ?? "") : label }

    public init(label: String = "", href: String? = nil, value: String? = nil) {
        self.label = label
        self.href = href
        self.value = value
    }

    enum CodingKeys: String, CodingKey {
        case label, name, title, href, url, value
    }

    public init(from decoder: Decoder) throws {
        if let single = try? decoder.singleValueContainer(), let text = try? single.decode(String.self) {
            self.init(label: text)
            return
        }
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let l = (try? c.decodeIfPresent(String.self, forKey: .label))
            ?? (try? c.decodeIfPresent(String.self, forKey: .name))
            ?? (try? c.decodeIfPresent(String.self, forKey: .title))
            ?? ""
        let h = (try? c.decodeIfPresent(String.self, forKey: .href))
            ?? (try? c.decodeIfPresent(String.self, forKey: .url))
        let v = try? c.decodeIfPresent(String.self, forKey: .value)
        self.init(label: l, href: h?.isEmpty == true ? nil : h, value: v?.isEmpty == true ? nil : v)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(label, forKey: .label)
        try c.encodeIfPresent(href, forKey: .href)
        try c.encodeIfPresent(value, forKey: .value)
    }
}

public struct McServerWorldEntryDTO: Codable, Equatable, Hashable, Sendable {
    public let label: String
    public let world: String

    public var displayLabel: String { label.isEmpty ? world : label }

    public init(label: String = "", world: String = "") {
        self.label = label
        self.world = world
    }

    enum CodingKeys: String, CodingKey {
        case label, name, world, key, id
    }

    public init(from decoder: Decoder) throws {
        if let single = try? decoder.singleValueContainer() {
            if let text = try? single.decode(String.self) {
                self.init(label: text, world: text)
                return
            }
            if let array = try? single.decode([String].self) {
                let first = array.first ?? ""
                let second = array.dropFirst().first ?? ""
                if !second.isEmpty {
                    self.init(label: first.isEmpty ? second : first, world: second)
                } else {
                    self.init(label: first, world: first)
                }
                return
            }
        }
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let l = (try? c.decodeIfPresent(String.self, forKey: .label))
            ?? (try? c.decodeIfPresent(String.self, forKey: .name))
            ?? ""
        let w = (try? c.decodeIfPresent(String.self, forKey: .world))
            ?? (try? c.decodeIfPresent(String.self, forKey: .key))
            ?? (try? c.decodeIfPresent(String.self, forKey: .id))
            ?? l
        self.init(label: l.isEmpty ? w : l, world: w)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(label, forKey: .label)
        try c.encode(world, forKey: .world)
    }
}

public struct McFlatServerDTO: Codable, Equatable, Identifiable, Sendable {
    public let serverID: String
    public let numericID: Int
    public let serverName: String
    public let slug: String
    public let familySlug: String
    public let address: String?
    public let version: String?
    public let isEnabled: Bool

    public var id: String { serverID.isEmpty ? String(numericID) : serverID }

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case numericID = "numeric_id"
        case serverName = "server_name"
        case slug
        case familySlug = "family_slug"
        case address, version
        case isEnabled = "is_enabled"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID) ?? ""
        numericID = try c.decodeIfPresent(Int.self, forKey: .numericID) ?? 0
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        familySlug = try c.decodeIfPresent(String.self, forKey: .familySlug) ?? ""
        address = try c.decodeIfPresent(String.self, forKey: .address)
        version = try c.decodeIfPresent(String.self, forKey: .version)
        isEnabled = try c.decodeIfPresent(Bool.self, forKey: .isEnabled) ?? true
    }
}

public struct McServerSeasonDTO: Codable, Equatable, Hashable, Identifiable, Sendable {
    public let slug: String
    public let familySlug: String
    public let familyName: String
    public let label: String
    public let ordinal: Int?
    public let state: String
    public let kind: String
    public let primary: Bool
    public let startedAt: String?
    public let endedAt: String?
    public let archiveID: String?
    public let mapRelayKey: String?
    public let mapMode: String
    public let hasMap: Bool
    public let modpack: String?
    public let serverIDRaw: String?
    public let numericServerID: Int?
    public let address: String?
    public let version: String?
    public let core: String?
    public let platform: String?
    public let seed: String?
    public let statusText: String?
    public let notice: String?
    public let badge: String?
    public let eyebrow: String?
    public let description: String
    public let cardDescription: String
    public let backgroundKey: String?
    public let highlights: [String]
    public let rules: [String]
    public let plugins: [McServerPluginItemDTO]
    public let worlds: [McServerWorldEntryDTO]
    public let command: String?
    public let cpuModel: String?
    public let cpuSpec: String?
    public let memorySpec: String?
    public let diskSpec: String?
    public let updatedAt: String?

    public var id: String { "\(familySlug):\(slug)" }
    public var serverID: Int? { numericServerID ?? V1ID.parseNumeric(serverIDRaw) }
    public var normalizedMapMode: String { mapMode.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
    public var hasViewableMap: Bool { hasMap || (!normalizedMapMode.isEmpty && normalizedMapMode != "none") }
    public var isSnapshotMap: Bool { normalizedMapMode == "snapshot" }
    public var isArchivedMap: Bool { normalizedMapMode == "archived" }
    public var isAlive: Bool {
        let lower = state.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower == "live" || lower == "persistent"
    }

    enum CodingKeys: String, CodingKey {
        case slug
        case familySlug = "family_slug"
        case familyName = "family_name"
        case label, ordinal, state, kind
        case primary = "is_primary"
        case startedAt = "started_at"
        case endedAt = "ended_at"
        case archiveID = "archive_id"
        case mapRelayKey = "map_relay_key"
        case mapMode = "map_mode"
        case hasMap = "has_map"
        case modpack
        case serverIDRaw = "server_id"
        case numericServerID = "numeric_server_id"
        case address, version, core, platform, seed
        case statusText = "status_text"
        case notice, badge, eyebrow, description
        case cardDescription = "card_description"
        case backgroundKey = "background_key"
        case highlights, rules, plugins, worlds, command
        case cpuModel = "cpu_model"
        case cpuSpec = "cpu_spec"
        case memorySpec = "memory_spec"
        case diskSpec = "disk_spec"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        familySlug = try c.decodeIfPresent(String.self, forKey: .familySlug) ?? ""
        familyName = try c.decodeIfPresent(String.self, forKey: .familyName) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        ordinal = try c.decodeIfPresent(Int.self, forKey: .ordinal)
        state = try c.decodeIfPresent(String.self, forKey: .state) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        primary = try c.decodeIfPresent(Bool.self, forKey: .primary) ?? false
        startedAt = try c.decodeIfPresent(String.self, forKey: .startedAt)
        endedAt = try c.decodeIfPresent(String.self, forKey: .endedAt)
        archiveID = try c.decodeIfPresent(String.self, forKey: .archiveID)
        mapRelayKey = try c.decodeIfPresent(String.self, forKey: .mapRelayKey)
        mapMode = try c.decodeIfPresent(String.self, forKey: .mapMode) ?? "none"
        hasMap = try c.decodeIfPresent(Bool.self, forKey: .hasMap) ?? false
        modpack = try c.decodeIfPresent(String.self, forKey: .modpack)
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw)
        numericServerID = try c.decodeIfPresent(Int.self, forKey: .numericServerID)
        address = try c.decodeIfPresent(String.self, forKey: .address)
        version = try c.decodeIfPresent(String.self, forKey: .version)
        core = try c.decodeIfPresent(String.self, forKey: .core)
        platform = try c.decodeIfPresent(String.self, forKey: .platform)
        seed = try c.decodeIfPresent(String.self, forKey: .seed)
        statusText = try c.decodeIfPresent(String.self, forKey: .statusText)
        notice = try c.decodeIfPresent(String.self, forKey: .notice)
        badge = try c.decodeIfPresent(String.self, forKey: .badge)
        eyebrow = try c.decodeIfPresent(String.self, forKey: .eyebrow)
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        cardDescription = try c.decodeIfPresent(String.self, forKey: .cardDescription) ?? ""
        backgroundKey = try c.decodeIfPresent(String.self, forKey: .backgroundKey)
        highlights = try c.decodeIfPresent([String].self, forKey: .highlights) ?? []
        rules = try c.decodeIfPresent([String].self, forKey: .rules) ?? []
        plugins = try c.decodeIfPresent([McServerPluginItemDTO].self, forKey: .plugins) ?? []
        worlds = try c.decodeIfPresent([McServerWorldEntryDTO].self, forKey: .worlds) ?? []
        command = try c.decodeIfPresent(String.self, forKey: .command)
        cpuModel = try c.decodeIfPresent(String.self, forKey: .cpuModel)
        cpuSpec = try c.decodeIfPresent(String.self, forKey: .cpuSpec)
        memorySpec = try c.decodeIfPresent(String.self, forKey: .memorySpec)
        diskSpec = try c.decodeIfPresent(String.self, forKey: .diskSpec)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McServerFamilyDTO: Codable, Equatable, Hashable, Identifiable, Sendable {
    public let slug: String
    public let name: String
    public let label: String
    public let themeKey: String?
    public let tagline: String
    public let description: String
    public let kind: String
    public let sortOrder: Int
    public let homeFeatured: Bool
    public let primarySeason: McServerSeasonDTO?
    public let seasons: [McServerSeasonDTO]
    public let aliveSeasons: [McServerSeasonDTO]
    public let historicalSeasons: [McServerSeasonDTO]
    public let updatedAt: String?

    public var id: String { slug }

    public var allKnownSeasons: [McServerSeasonDTO] {
        var seen = Set<String>()
        var result: [McServerSeasonDTO] = []
        let candidates = (primarySeason.map { [$0] } ?? []) + aliveSeasons + seasons + historicalSeasons
        for season in candidates where seen.insert(season.slug).inserted {
            result.append(season)
        }
        return result
    }

    enum CodingKeys: String, CodingKey {
        case slug, name, label
        case themeKey = "theme_key"
        case tagline, description, kind
        case sortOrder = "sort_order"
        case homeFeatured = "home_featured"
        case primarySeason = "primary_season"
        case seasons
        case aliveSeasons = "alive_seasons"
        case historicalSeasons = "historical_seasons"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        themeKey = try c.decodeIfPresent(String.self, forKey: .themeKey)
        tagline = try c.decodeIfPresent(String.self, forKey: .tagline) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        homeFeatured = try c.decodeIfPresent(Bool.self, forKey: .homeFeatured) ?? false
        primarySeason = try c.decodeIfPresent(McServerSeasonDTO.self, forKey: .primarySeason)
        seasons = try c.decodeIfPresent([McServerSeasonDTO].self, forKey: .seasons) ?? []
        aliveSeasons = try c.decodeIfPresent([McServerSeasonDTO].self, forKey: .aliveSeasons) ?? []
        historicalSeasons = try c.decodeIfPresent([McServerSeasonDTO].self, forKey: .historicalSeasons) ?? []
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McHomeServersResponse: Codable, Equatable, Sendable {
    public let families: [McServerFamilyDTO]
    public let servers: [McFlatServerDTO]

    public init(families: [McServerFamilyDTO] = [], servers: [McFlatServerDTO] = []) {
        self.families = families
        self.servers = servers
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        families = try c.decodeIfPresent([McServerFamilyDTO].self, forKey: .families) ?? []
        servers = try c.decodeIfPresent([McFlatServerDTO].self, forKey: .servers) ?? []
    }
}

public struct McMotdPlayersDTO: Codable, Equatable, Sendable {
    public let online: Int
    public let max: Int

    public init(online: Int = 0, max: Int = 0) {
        self.online = online
        self.max = max
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        online = try c.decodeIfPresent(Int.self, forKey: .online) ?? 0
        max = try c.decodeIfPresent(Int.self, forKey: .max) ?? 0
    }
}

public struct McMotdResponse: Codable, Equatable, Sendable {
    public let serverID: String
    public let numericServerID: Int?
    public let online: Bool
    public let motd: String
    public let players: McMotdPlayersDTO?
    public let version: String
    public let pingMs: Double?
    public let error: String?

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case numericServerID = "numeric_server_id"
        case online, motd, players, version
        case pingMs = "ping_ms"
        case error
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID) ?? ""
        numericServerID = try c.decodeIfPresent(Int.self, forKey: .numericServerID)
        online = try c.decodeIfPresent(Bool.self, forKey: .online) ?? false
        motd = try c.decodeIfPresent(String.self, forKey: .motd) ?? ""
        players = try c.decodeIfPresent(McMotdPlayersDTO.self, forKey: .players)
        version = try c.decodeIfPresent(String.self, forKey: .version) ?? ""
        pingMs = try c.decodeIfPresent(Double.self, forKey: .pingMs)
        error = try c.decodeIfPresent(String.self, forKey: .error)
    }
}

// MARK: - Public Status & History (/api/v1/mc/status, /history)

public struct McCollectorStatusDTO: Codable, Equatable, Sendable {
    public let id: Int?
    public let name: String?
    public let label: String?
    public let lastSeenAt: String?
    public let ageSeconds: Double?
    public let freshness: String?
    public let version: String?

    enum CodingKeys: String, CodingKey {
        case id, name, label, freshness, version
        case lastSeenAt = "last_seen_at"
        case ageSeconds = "age_seconds"
    }
}

public struct McStatusComponentDTO: Codable, Equatable, Sendable {
    public let status: String
    public let lastCheckedAt: String?
    public let source: String?

    enum CodingKeys: String, CodingKey {
        case status, source
        case lastCheckedAt = "last_checked_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "unknown"
        lastCheckedAt = try c.decodeIfPresent(String.self, forKey: .lastCheckedAt)
        source = try c.decodeIfPresent(String.self, forKey: .source)
    }
}

public struct McPublicServerStatusDTO: Codable, Equatable, Identifiable, Sendable {
    public let v1ID: String
    public let serverIDRaw: String
    public let numericID: Int
    public let slug: String
    public let name: String
    public let familySlug: String?
    public let familyName: String?
    public let familyLabel: String?
    public let familyKind: String?
    public let themeKey: String?
    public let seasonLabel: String?
    public let seasonState: String?
    public let seasonOrdinal: Int?
    public let isPrimary: Bool
    public let description: String
    public let address: String?
    public let version: String?
    public let core: String?
    public let platform: String?
    public let status: String
    public let online: Bool
    public let onlinePlayers: Int?
    public let maxPlayers: Int?
    public let tps: Double?
    public let mspt: Double?
    public let cpuUsage: Double?
    public let memoryUsageMB: Double?
    public let pingMs: Double?
    public let packetLossPct: Double?
    public let pingStatus: String?
    public let pingFreshness: String?
    public let lastCheckedAt: String?
    public let components: [String: McStatusComponentDTO]

    public var id: Int {
        if numericID > 0 { return numericID }
        return V1ID.parseNumeric(v1ID.isEmpty ? serverIDRaw : v1ID) ?? 0
    }

    public var resolvedServerID: String {
        if !serverIDRaw.isEmpty { return serverIDRaw }
        if !v1ID.isEmpty { return v1ID }
        return V1ID.format(prefix: "srv", id: id)
    }

    enum CodingKeys: String, CodingKey {
        case v1ID = "id"
        case serverIDRaw = "server_id"
        case numericID = "numeric_id"
        case slug, name
        case familySlug = "family_slug"
        case familyName = "family_name"
        case familyLabel = "family_label"
        case familyKind = "family_kind"
        case themeKey = "theme_key"
        case seasonLabel = "season_label"
        case seasonState = "season_state"
        case seasonOrdinal = "season_ordinal"
        case isPrimary = "is_primary"
        case description, address, version, core, platform, status, online
        case onlinePlayers = "online_players"
        case maxPlayers = "max_players"
        case tps, mspt
        case cpuUsage = "cpu_usage"
        case memoryUsageMB = "memory_usage_mb"
        case pingMs = "ping_ms"
        case packetLossPct = "packet_loss_pct"
        case pingStatus = "ping_status"
        case pingFreshness = "ping_freshness"
        case lastCheckedAt = "last_checked_at"
        case components
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        v1ID = try c.decodeIfPresent(String.self, forKey: .v1ID) ?? ""
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw) ?? ""
        numericID = try c.decodeIfPresent(Int.self, forKey: .numericID) ?? 0
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        familySlug = try c.decodeIfPresent(String.self, forKey: .familySlug)
        familyName = try c.decodeIfPresent(String.self, forKey: .familyName)
        familyLabel = try c.decodeIfPresent(String.self, forKey: .familyLabel)
        familyKind = try c.decodeIfPresent(String.self, forKey: .familyKind)
        themeKey = try c.decodeIfPresent(String.self, forKey: .themeKey)
        seasonLabel = try c.decodeIfPresent(String.self, forKey: .seasonLabel)
        seasonState = try c.decodeIfPresent(String.self, forKey: .seasonState)
        seasonOrdinal = try c.decodeIfPresent(Int.self, forKey: .seasonOrdinal)
        isPrimary = try c.decodeIfPresent(Bool.self, forKey: .isPrimary) ?? false
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        address = try c.decodeIfPresent(String.self, forKey: .address)
        version = try c.decodeIfPresent(String.self, forKey: .version)
        core = try c.decodeIfPresent(String.self, forKey: .core)
        platform = try c.decodeIfPresent(String.self, forKey: .platform)
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "unknown"
        online = try c.decodeIfPresent(Bool.self, forKey: .online) ?? false
        onlinePlayers = try c.decodeIfPresent(Int.self, forKey: .onlinePlayers)
        maxPlayers = try c.decodeIfPresent(Int.self, forKey: .maxPlayers)
        tps = try c.decodeIfPresent(Double.self, forKey: .tps)
        mspt = try c.decodeIfPresent(Double.self, forKey: .mspt)
        cpuUsage = try c.decodeIfPresent(Double.self, forKey: .cpuUsage)
        memoryUsageMB = try c.decodeIfPresent(Double.self, forKey: .memoryUsageMB)
        pingMs = try c.decodeIfPresent(Double.self, forKey: .pingMs)
        packetLossPct = try c.decodeIfPresent(Double.self, forKey: .packetLossPct)
        pingStatus = try c.decodeIfPresent(String.self, forKey: .pingStatus)
        pingFreshness = try c.decodeIfPresent(String.self, forKey: .pingFreshness)
        lastCheckedAt = try c.decodeIfPresent(String.self, forKey: .lastCheckedAt)
        components = try c.decodeIfPresent([String: McStatusComponentDTO].self, forKey: .components) ?? [:]
    }
}

public struct McPublicStatusResponse: Codable, Equatable, Sendable {
    public let generatedAt: String?
    public let collector: McCollectorStatusDTO?
    public let servers: [McPublicServerStatusDTO]

    enum CodingKeys: String, CodingKey {
        case generatedAt = "generated_at"
        case collector, servers
    }

    public init(generatedAt: String? = nil, collector: McCollectorStatusDTO? = nil, servers: [McPublicServerStatusDTO] = []) {
        self.generatedAt = generatedAt
        self.collector = collector
        self.servers = servers
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        generatedAt = try c.decodeIfPresent(String.self, forKey: .generatedAt)
        collector = try c.decodeIfPresent(McCollectorStatusDTO.self, forKey: .collector)
        servers = try c.decodeIfPresent([McPublicServerStatusDTO].self, forKey: .servers) ?? []
    }
}

extension McPublicStatusResponse {
    var byServerID: [Int: McPublicServerStatusDTO] {
        servers.reduce(into: [:]) { index, server in
            if server.id > 0 { index[server.id] = server }
        }
    }
}

public enum McStatusRangePreset: String, CaseIterable, Identifiable, Sendable {
    case h1 = "1h"
    case h6 = "6h"
    case h24 = "24h"
    case d7 = "7d"

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .h1: "1小时"
        case .h6: "6小时"
        case .h24: "24小时"
        case .d7: "7天"
        }
    }

    public var hours: Int {
        switch self {
        case .h1: 1
        case .h6: 6
        case .h24: 24
        case .d7: 168
        }
    }
}

public struct McStatusHistoryRangeDTO: Codable, Equatable, Sendable {
    public let startAt: String?
    public let endAt: String?

    enum CodingKeys: String, CodingKey {
        case startAt = "start_at"
        case endAt = "end_at"
    }
}

public struct McHistoryLatencyPoint: Codable, Equatable, Sendable {
    public let timestampAt: String
    public let avgLatencyMs: Double?
    public let packetLossPct: Double?
    public let sampleCount: Int?

    enum CodingKeys: String, CodingKey {
        case timestampAt = "timestamp_at"
        case avgLatencyMs = "avg_latency_ms"
        case packetLossPct = "packet_loss_pct"
        case sampleCount = "sample_count"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        timestampAt = try c.decodeIfPresent(String.self, forKey: .timestampAt) ?? ""
        avgLatencyMs = try c.decodeIfPresent(Double.self, forKey: .avgLatencyMs)
        packetLossPct = try c.decodeIfPresent(Double.self, forKey: .packetLossPct)
        sampleCount = try c.decodeIfPresent(Int.self, forKey: .sampleCount)
    }
}

public struct McHistoryPerformancePoint: Codable, Equatable, Sendable {
    public let recordedAt: String
    public let avgTps: Double?
    public let avgMspt: Double?
    public let cpuUsage: Double?
    public let memoryUsageMB: Double?
    public let onlinePlayers: Int?
    public let metricsStatus: String?
    public let resourceStatus: String?

    enum CodingKeys: String, CodingKey {
        case recordedAt = "recorded_at"
        case avgTps = "avg_tps"
        case avgMspt = "avg_mspt"
        case cpuUsage = "cpu_usage"
        case memoryUsageMB = "memory_usage_mb"
        case onlinePlayers = "online_players"
        case metricsStatus = "metrics_status"
        case resourceStatus = "resource_status"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        recordedAt = try c.decodeIfPresent(String.self, forKey: .recordedAt) ?? ""
        avgTps = try c.decodeIfPresent(Double.self, forKey: .avgTps)
        avgMspt = try c.decodeIfPresent(Double.self, forKey: .avgMspt)
        cpuUsage = try c.decodeIfPresent(Double.self, forKey: .cpuUsage)
        memoryUsageMB = try c.decodeIfPresent(Double.self, forKey: .memoryUsageMB)
        onlinePlayers = try c.decodeIfPresent(Int.self, forKey: .onlinePlayers)
        metricsStatus = try c.decodeIfPresent(String.self, forKey: .metricsStatus)
        resourceStatus = try c.decodeIfPresent(String.self, forKey: .resourceStatus)
    }
}

public struct McStatusGridBucketDTO: Codable, Equatable, Sendable {
    public let bucketAt: String
    public let status: String
    public let avgLatencyMs: Double?
    public let packetLossPct: Double?

    enum CodingKeys: String, CodingKey {
        case bucketAt = "bucket_at"
        case status
        case avgLatencyMs = "avg_latency_ms"
        case packetLossPct = "packet_loss_pct"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bucketAt = try c.decodeIfPresent(String.self, forKey: .bucketAt) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "unknown"
        avgLatencyMs = try c.decodeIfPresent(Double.self, forKey: .avgLatencyMs)
        packetLossPct = try c.decodeIfPresent(Double.self, forKey: .packetLossPct)
    }
}

public struct McServerHistorySeriesDTO: Codable, Equatable, Sendable {
    public let serverID: String
    public let numericServerID: Int?
    public let latencies: [McHistoryLatencyPoint]
    public let performance: [McHistoryPerformancePoint]
    public let statusGrid: [McStatusGridBucketDTO]

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case numericServerID = "numeric_server_id"
        case latencies, performance
        case statusGrid = "status_grid"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID) ?? ""
        numericServerID = try c.decodeIfPresent(Int.self, forKey: .numericServerID)
        latencies = try c.decodeIfPresent([McHistoryLatencyPoint].self, forKey: .latencies) ?? []
        performance = try c.decodeIfPresent([McHistoryPerformancePoint].self, forKey: .performance) ?? []
        statusGrid = try c.decodeIfPresent([McStatusGridBucketDTO].self, forKey: .statusGrid) ?? []
    }
}

public struct McPublicStatusHistoryResponse: Codable, Equatable, Sendable {
    public let generatedAt: String?
    public let range: McStatusHistoryRangeDTO?
    public let bucketMinutes: Int
    public let collector: McCollectorStatusDTO?
    public let servers: [String: McServerHistorySeriesDTO]

    enum CodingKeys: String, CodingKey {
        case generatedAt = "generated_at"
        case range
        case bucketMinutes = "bucket_minutes"
        case collector, servers
    }

    public func series(for serverID: Int) -> McServerHistorySeriesDTO? {
        servers[V1ID.format(prefix: "srv", id: serverID)] ?? servers[String(serverID)]
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        generatedAt = try c.decodeIfPresent(String.self, forKey: .generatedAt)
        range = try c.decodeIfPresent(McStatusHistoryRangeDTO.self, forKey: .range)
        bucketMinutes = try c.decodeIfPresent(Int.self, forKey: .bucketMinutes) ?? 0
        collector = try c.decodeIfPresent(McCollectorStatusDTO.self, forKey: .collector)
        servers = try c.decodeIfPresent([String: McServerHistorySeriesDTO].self, forKey: .servers) ?? [:]
    }
}

// MARK: - Search, Passports, Character, Hall, Perfect

public struct McSearchSummaryDTO: Codable, Equatable, Sendable {
    public let playTimeSeconds: Int64
    public let blocksMined: Int64
    public let mobKills: Int64
    public let medalCount: Int

    enum CodingKeys: String, CodingKey {
        case playTimeSeconds = "play_time_seconds"
        case blocksMined = "blocks_mined"
        case mobKills = "mob_kills"
        case medalCount = "medal_count"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        playTimeSeconds = try c.decodeIfPresent(Int64.self, forKey: .playTimeSeconds) ?? 0
        blocksMined = try c.decodeIfPresent(Int64.self, forKey: .blocksMined) ?? 0
        mobKills = try c.decodeIfPresent(Int64.self, forKey: .mobKills) ?? 0
        medalCount = try c.decodeIfPresent(Int.self, forKey: .medalCount) ?? 0
    }
}

public struct McSearchResultItem: Codable, Equatable, Identifiable, Sendable {
    public let kind: String
    public let mcUsername: String?
    public let userID: String?
    public let numericUserID: Int?
    public let displayName: String?
    public let hasBoundMc: Bool
    public let summary: McSearchSummaryDTO?

    public var id: String { "\(kind):\(userID ?? ""):\(mcUsername ?? "")" }
    public var igngID: Int? { numericUserID ?? V1ID.parseNumeric(userID) }

    enum CodingKeys: String, CodingKey {
        case kind
        case mcUsername = "mc_username"
        case userID = "user_id"
        case numericUserID = "numeric_user_id"
        case displayName = "display_name"
        case hasBoundMc = "has_bound_mc"
        case summary
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        mcUsername = try c.decodeIfPresent(String.self, forKey: .mcUsername)
        userID = try c.decodeIfPresent(String.self, forKey: .userID)
        numericUserID = try c.decodeIfPresent(Int.self, forKey: .numericUserID)
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName)
        hasBoundMc = try c.decodeIfPresent(Bool.self, forKey: .hasBoundMc) ?? false
        summary = try c.decodeIfPresent(McSearchSummaryDTO.self, forKey: .summary)
    }
}

public struct McGlobalSearchResponse: Codable, Equatable, Sendable {
    public let found: Bool
    public let results: [McSearchResultItem]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        found = try c.decodeIfPresent(Bool.self, forKey: .found) ?? false
        results = try c.decodeIfPresent([McSearchResultItem].self, forKey: .results) ?? []
    }
}

public struct McPublicUserSummaryDTO: Codable, Equatable, Sendable {
    public let id: String
    public let numericID: Int
    public let username: String
    public let nickname: String?
    public let avatarURL: String?

    public var displayName: String {
        if let nickname, !nickname.isEmpty { return nickname }
        return username
    }

    enum CodingKeys: String, CodingKey {
        case id
        case numericID = "numeric_id"
        case username, nickname
        case avatarURL = "avatar_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericID = try c.decodeIfPresent(Int.self, forKey: .numericID) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname)
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
    }
}

public struct McPublicBoundAccountDTO: Codable, Equatable, Identifiable, Sendable {
    public let username: String
    public let accountID: String?
    public let uuid: String?
    public let isPublic: Bool?
    public let boundAt: String?

    public var id: String { accountID ?? username }

    enum CodingKeys: String, CodingKey {
        case username
        case accountID = "account_id"
        case uuid
        case isPublic = "is_public"
        case boundAt = "bound_at"
    }
}

public struct McPublicProfileLandDTO: Codable, Equatable, Identifiable, Sendable {
    public let landID: String
    public let serverID: String?
    public let landName: String
    public let ownerName: String
    public let world: String?
    public let description: String?

    public var id: String { landID.isEmpty ? landName : landID }

    enum CodingKeys: String, CodingKey {
        case landID = "land_id"
        case serverID = "server_id"
        case landName = "land_name"
        case ownerName = "owner_name"
        case world, description
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        landID = try c.decodeIfPresent(String.self, forKey: .landID) ?? ""
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        landName = try c.decodeIfPresent(String.self, forKey: .landName) ?? ""
        ownerName = try c.decodeIfPresent(String.self, forKey: .ownerName) ?? ""
        world = try c.decodeIfPresent(String.self, forKey: .world)
        description = try c.decodeIfPresent(String.self, forKey: .description)
    }
}

public struct McPublicProfileFakePlayerDTO: Codable, Equatable, Identifiable, Sendable {
    public let fakeName: String
    public let creatorName: String
    public let serverID: String?
    public let serverName: String?
    public let world: String?
    public let x: Double?
    public let y: Double?
    public let z: Double?
    public let health: Double?
    public let lastUpdatedAt: String?

    public var id: String { "\(serverID ?? ""):\(fakeName)" }

    enum CodingKeys: String, CodingKey {
        case fakeName = "fake_name"
        case creatorName = "creator_name"
        case serverID = "server_id"
        case serverName = "server_name"
        case world, x, y, z, health
        case lastUpdatedAt = "last_updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        fakeName = try c.decodeIfPresent(String.self, forKey: .fakeName) ?? ""
        creatorName = try c.decodeIfPresent(String.self, forKey: .creatorName) ?? ""
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        world = try c.decodeIfPresent(String.self, forKey: .world)
        x = try c.decodeIfPresent(Double.self, forKey: .x)
        y = try c.decodeIfPresent(Double.self, forKey: .y)
        z = try c.decodeIfPresent(Double.self, forKey: .z)
        health = try c.decodeIfPresent(Double.self, forKey: .health)
        lastUpdatedAt = try c.decodeIfPresent(String.self, forKey: .lastUpdatedAt)
    }
}

public struct McPublicPlayerProfileResponse: Codable, Equatable, Sendable {
    public let user: McPublicUserSummaryDTO?
    public let accounts: [McPublicBoundAccountDTO]
    public let lands: [McPublicProfileLandDTO]
    public let fakePlayers: [McPublicProfileFakePlayerDTO]

    enum CodingKeys: String, CodingKey {
        case user, accounts, lands
        case fakePlayers = "fake_players"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        user = try c.decodeIfPresent(McPublicUserSummaryDTO.self, forKey: .user)
        accounts = try c.decodeIfPresent([McPublicBoundAccountDTO].self, forKey: .accounts) ?? []
        lands = try c.decodeIfPresent([McPublicProfileLandDTO].self, forKey: .lands) ?? []
        fakePlayers = try c.decodeIfPresent([McPublicProfileFakePlayerDTO].self, forKey: .fakePlayers) ?? []
    }
}

public struct McCharacterIdentityDTO: Codable, Equatable, Sendable {
    public let username: String
    public let nameKey: String
    public let inAuthme: Bool
    public let lastLoginAt: String?
    public let registeredAt: String?

    enum CodingKeys: String, CodingKey {
        case username
        case nameKey = "name_key"
        case inAuthme = "in_authme"
        case lastLoginAt = "last_login_at"
        case registeredAt = "registered_at"
    }

    public init(
        username: String = "",
        nameKey: String = "",
        inAuthme: Bool = false,
        lastLoginAt: String? = nil,
        registeredAt: String? = nil
    ) {
        self.username = username
        self.nameKey = nameKey
        self.inAuthme = inAuthme
        self.lastLoginAt = lastLoginAt
        self.registeredAt = registeredAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nameKey = try c.decodeIfPresent(String.self, forKey: .nameKey) ?? ""
        inAuthme = try c.decodeIfPresent(Bool.self, forKey: .inAuthme) ?? false
        lastLoginAt = try c.decodeIfPresent(String.self, forKey: .lastLoginAt)
        registeredAt = try c.decodeIfPresent(String.self, forKey: .registeredAt)
    }
}

public struct McCharacterBindingDTO: Codable, Equatable, Sendable {
    public let userID: String?
    public let numericUserID: Int?
    public let username: String
    public let nickname: String?
    public let avatarURL: String?

    public var igngID: Int? { numericUserID ?? V1ID.parseNumeric(userID) }

    enum CodingKeys: String, CodingKey {
        case userID = "user_id"
        case numericUserID = "numeric_user_id"
        case username, nickname
        case avatarURL = "avatar_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        userID = try c.decodeIfPresent(String.self, forKey: .userID)
        numericUserID = try c.decodeIfPresent(Int.self, forKey: .numericUserID)
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname)
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
    }
}

public struct McCharacterProfileResponse: Codable, Equatable, Sendable {
    public let character: McCharacterIdentityDTO
    public let publicBinding: McCharacterBindingDTO?
    public let medalProfile: McMedalProfileDTO?
    public let stats: McVanillaStatsResponse?

    enum CodingKeys: String, CodingKey {
        case character
        case publicBinding = "public_binding"
        case medalProfile = "medal_profile"
        case stats
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        character = try c.decodeIfPresent(McCharacterIdentityDTO.self, forKey: .character) ?? McCharacterIdentityDTO()
        publicBinding = try c.decodeIfPresent(McCharacterBindingDTO.self, forKey: .publicBinding)
        medalProfile = try c.decodeIfPresent(McMedalProfileDTO.self, forKey: .medalProfile)
        stats = try c.decodeIfPresent(McVanillaStatsResponse.self, forKey: .stats)
    }
}

public struct McCoordinateDTO: Codable, Equatable, Sendable {
    public let x: Double?
    public let y: Double?
    public let z: Double?
}

public struct McHallLandDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let serverID: String
    public let serverName: String
    public let name: String
    public let ownerName: String
    public let world: String
    public let center: McCoordinateDTO
    public let playerPermissions: [String: McJSONValue]
    public let environmentFlags: [String: McJSONValue]
    public let description: String
    public let updatedAt: String?

    public var numericServerID: Int? { V1ID.parseNumeric(serverID) }

    enum CodingKeys: String, CodingKey {
        case id = "land_id"
        case serverID = "server_id"
        case serverName = "server_name"
        case name = "land_name"
        case ownerName = "owner_name"
        case world, center
        case playerPermissions = "guest_flags"
        case environmentFlags = "environment_flags"
        case description
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID) ?? ""
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        ownerName = try c.decodeIfPresent(String.self, forKey: .ownerName) ?? ""
        world = try c.decodeIfPresent(String.self, forKey: .world) ?? ""
        center = try c.decodeIfPresent(McCoordinateDTO.self, forKey: .center) ?? McCoordinateDTO(x: nil, y: nil, z: nil)
        playerPermissions = try c.decodeIfPresent([String: McJSONValue].self, forKey: .playerPermissions) ?? [:]
        environmentFlags = try c.decodeIfPresent([String: McJSONValue].self, forKey: .environmentFlags) ?? [:]
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McHallLandsResponse: Codable, Equatable, Sendable {
    public let data: [McHallLandDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McHallLandDTO].self, forKey: .data) ?? []
    }
}

public struct McHallFakePlayerDTO: Codable, Equatable, Identifiable, Sendable {
    public let name: String
    public let ownerName: String
    public let serverID: String?
    public let serverNameRaw: String?
    public let world: String?
    public let x: Double?
    public let y: Double?
    public let z: Double?
    public let health: Double?
    public let foodLevel: Double?
    public let onlineSeconds: Int64
    public let lastUpdatedAt: String?

    public var id: String { "\(serverID ?? ""):\(name)" }
    public var serverName: String { serverNameRaw ?? serverID ?? "服务器" }
    public var numericServerID: Int? { V1ID.parseNumeric(serverID) }

    enum CodingKeys: String, CodingKey {
        case name = "fake_name"
        case ownerName = "creator_name"
        case serverID = "server_id"
        case serverNameRaw = "server_name"
        case world, x, y, z, health
        case foodLevel = "food_level"
        case onlineSeconds = "online_seconds"
        case lastUpdatedAt = "last_updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        ownerName = try c.decodeIfPresent(String.self, forKey: .ownerName) ?? ""
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        serverNameRaw = try c.decodeIfPresent(String.self, forKey: .serverNameRaw)
        world = try c.decodeIfPresent(String.self, forKey: .world)
        x = try c.decodeIfPresent(Double.self, forKey: .x)
        y = try c.decodeIfPresent(Double.self, forKey: .y)
        z = try c.decodeIfPresent(Double.self, forKey: .z)
        health = try c.decodeIfPresent(Double.self, forKey: .health)
        foodLevel = try c.decodeIfPresent(Double.self, forKey: .foodLevel)
        onlineSeconds = try c.decodeIfPresent(Int64.self, forKey: .onlineSeconds) ?? 0
        lastUpdatedAt = try c.decodeIfPresent(String.self, forKey: .lastUpdatedAt)
    }
}

public struct McHallFakePlayersResponse: Codable, Equatable, Sendable {
    public let data: [McHallFakePlayerDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McHallFakePlayerDTO].self, forKey: .data) ?? []
    }
}

public struct McPerfectBenefitServerDTO: Codable, Equatable, Sendable {
    public let serverID: String?
    public let serverName: String?

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case serverName = "server_name"
    }
}

public struct McPerfectRuleDTO: Codable, Equatable, Sendable {
    public let benefit: String?
    public let text: String

    enum CodingKeys: String, CodingKey {
        case benefit, text, description, title
    }

    public init(benefit: String? = nil, text: String = "") {
        self.benefit = benefit
        self.text = text
    }

    public init(from decoder: Decoder) throws {
        if let single = try? decoder.singleValueContainer(), let s = try? single.decode(String.self) {
            self.init(text: s)
            return
        }
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let b = try? c.decodeIfPresent(String.self, forKey: .benefit)
        let t = (try? c.decodeIfPresent(String.self, forKey: .text))
            ?? (try? c.decodeIfPresent(String.self, forKey: .description))
            ?? (try? c.decodeIfPresent(String.self, forKey: .title))
            ?? ""
        self.init(benefit: b, text: t)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encodeIfPresent(benefit, forKey: .benefit)
        try c.encode(text, forKey: .text)
    }
}

public struct McPerfectCriterionDTO: Codable, Equatable, Sendable {
    public let key: String?
    public let title: String
    public let text: String

    public var displayLine: String {
        if !title.isEmpty && !text.isEmpty { return "\(title)：\(text)" }
        return !title.isEmpty ? title : text
    }

    enum CodingKeys: String, CodingKey {
        case key, title, text, description
    }

    public init(key: String? = nil, title: String = "", text: String = "") {
        self.key = key
        self.title = title
        self.text = text
    }

    public init(from decoder: Decoder) throws {
        if let single = try? decoder.singleValueContainer(), let s = try? single.decode(String.self) {
            self.init(text: s)
            return
        }
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let k = try? c.decodeIfPresent(String.self, forKey: .key)
        let ti = (try? c.decodeIfPresent(String.self, forKey: .title)) ?? ""
        let tx = (try? c.decodeIfPresent(String.self, forKey: .text))
            ?? (try? c.decodeIfPresent(String.self, forKey: .description))
            ?? ""
        self.init(key: k, title: ti, text: tx)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encodeIfPresent(key, forKey: .key)
        try c.encode(title, forKey: .title)
        try c.encode(text, forKey: .text)
    }
}

public struct McPerfectBenefitDTO: Codable, Equatable, Identifiable, Sendable {
    public let key: String
    public let title: String
    public let description: String
    public let summaryRaw: String
    public let limits: [String]
    public let serverLabel: String?
    public let used: Int?
    public let limit: Int?
    public let servers: [McPerfectBenefitServerDTO]

    public var id: String { key.isEmpty ? title : key }
    public var summary: String { summaryRaw.isEmpty ? description : summaryRaw }

    enum CodingKeys: String, CodingKey {
        case key, title, description
        case summaryRaw = "summary"
        case limits
        case serverLabel = "server_label"
        case used, limit, servers
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        summaryRaw = try c.decodeIfPresent(String.self, forKey: .summaryRaw) ?? ""
        limits = try c.decodeIfPresent([String].self, forKey: .limits) ?? []
        serverLabel = try c.decodeIfPresent(String.self, forKey: .serverLabel)
        used = try c.decodeIfPresent(Int.self, forKey: .used)
        limit = try c.decodeIfPresent(Int.self, forKey: .limit)
        servers = try c.decodeIfPresent([McPerfectBenefitServerDTO].self, forKey: .servers) ?? []
    }
}

public struct McPublicPerfectMemberDTO: Codable, Equatable, Identifiable, Sendable {
    public let username: String
    public let userID: String?
    public let numericUserID: Int?
    public let memberNo: Int?
    public let memberNoLabel: String?
    public let qualificationLabel: String?
    public let sinceRaw: String?
    public let joinedAt: String?

    public var id: String { "\(username):\(memberNo ?? 0)" }
    public var igngID: Int? { numericUserID ?? V1ID.parseNumeric(userID) }
    public var since: String? {
        if let sinceRaw, !sinceRaw.isEmpty { return sinceRaw }
        if let joinedAt, !joinedAt.isEmpty { return String(joinedAt.prefix(10)) }
        return nil
    }

    enum CodingKeys: String, CodingKey {
        case username
        case userID = "user_id"
        case numericUserID = "numeric_user_id"
        case memberNo = "member_no"
        case memberNoLabel = "member_no_label"
        case qualificationLabel = "qualification_label"
        case sinceRaw = "since"
        case joinedAt = "joined_at"
    }
}

public struct McPublicPerfectRosterResponse: Codable, Equatable, Sendable {
    public let available: Bool
    public let group: String
    public let wikiURL: String?
    public let total: Int
    public let publicCount: Int
    public let hiddenCount: Int
    public let benefits: [McPerfectBenefitDTO]
    public let rules: [McPerfectRuleDTO]
    public let criteria: [McPerfectCriterionDTO]
    public let applySteps: [String]
    public let principles: [String]
    public let members: [McPublicPerfectMemberDTO]

    public var resolvedTotal: Int { max(total, publicCount, members.count) }

    enum CodingKeys: String, CodingKey {
        case available, group
        case wikiURL = "wiki_url"
        case total = "total_count"
        case publicCount = "public_count"
        case hiddenCount = "hidden_count"
        case benefits, rules, criteria
        case applySteps = "apply_steps"
        case principles
        case members = "public_members"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? true
        group = try c.decodeIfPresent(String.self, forKey: .group) ?? "perfect"
        wikiURL = try c.decodeIfPresent(String.self, forKey: .wikiURL)
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
        publicCount = try c.decodeIfPresent(Int.self, forKey: .publicCount) ?? 0
        hiddenCount = try c.decodeIfPresent(Int.self, forKey: .hiddenCount) ?? 0
        benefits = try c.decodeIfPresent([McPerfectBenefitDTO].self, forKey: .benefits) ?? []
        rules = try c.decodeIfPresent([McPerfectRuleDTO].self, forKey: .rules) ?? []
        criteria = try c.decodeIfPresent([McPerfectCriterionDTO].self, forKey: .criteria) ?? []
        applySteps = try c.decodeIfPresent([String].self, forKey: .applySteps) ?? []
        principles = try c.decodeIfPresent([String].self, forKey: .principles) ?? []
        members = try c.decodeIfPresent([McPublicPerfectMemberDTO].self, forKey: .members) ?? []
    }
}
