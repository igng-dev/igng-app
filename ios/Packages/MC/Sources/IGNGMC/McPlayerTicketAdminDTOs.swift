import Foundation
import IGNGCore

// MARK: - Bound Minecraft Accounts (/api/v1/mc/accounts, /mc/login-records)

public struct McBoundAccountDTO: Codable, Equatable, Identifiable, Sendable {
    public let accountID: String
    public let username: String
    public let uuid: String?
    public let uuidProvenance: String?
    public let verified: Bool
    public let isPublic: Bool
    public let boundAt: String?
    public let lastLoginAt: String?
    public let isBanned: Bool?
    public let isMuted: Bool?
    public let loginHistoryAvailable: Bool
    public let penaltyHistoryAvailable: Bool
    public let loginHistorySince: String?
    public let penaltyHistorySince: String?

    public var id: String { accountID.isEmpty ? username : accountID }

    enum CodingKeys: String, CodingKey {
        case accountID = "account_id"
        case username, uuid
        case uuidProvenance = "uuid_provenance"
        case verified
        case isPublic = "is_public"
        case boundAt = "bound_at"
        case lastLoginAt = "last_login_at"
        case isBanned = "is_banned"
        case isMuted = "is_muted"
        case loginHistoryAvailable = "login_history_available"
        case penaltyHistoryAvailable = "penalty_history_available"
        case loginHistorySince = "login_history_since"
        case penaltyHistorySince = "penalty_history_since"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountID = try c.decodeIfPresent(String.self, forKey: .accountID) ?? ""
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        uuidProvenance = try c.decodeIfPresent(String.self, forKey: .uuidProvenance)
        verified = try c.decodeIfPresent(Bool.self, forKey: .verified) ?? false
        isPublic = try c.decodeIfPresent(Bool.self, forKey: .isPublic) ?? false
        boundAt = try c.decodeIfPresent(String.self, forKey: .boundAt)
        lastLoginAt = try c.decodeIfPresent(String.self, forKey: .lastLoginAt)
        isBanned = try c.decodeIfPresent(Bool.self, forKey: .isBanned)
        isMuted = try c.decodeIfPresent(Bool.self, forKey: .isMuted)
        loginHistoryAvailable = try c.decodeIfPresent(Bool.self, forKey: .loginHistoryAvailable) ?? false
        penaltyHistoryAvailable = try c.decodeIfPresent(Bool.self, forKey: .penaltyHistoryAvailable) ?? false
        loginHistorySince = try c.decodeIfPresent(String.self, forKey: .loginHistorySince)
        penaltyHistorySince = try c.decodeIfPresent(String.self, forKey: .penaltyHistorySince)
    }
}

public struct McBoundAccountsResponse: Codable, Equatable, Sendable {
    public let data: [McBoundAccountDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McBoundAccountDTO].self, forKey: .data) ?? []
    }
}

public struct McBoundAccountDetailDTO: Codable, Equatable, Sendable {
    public let accountID: String
    public let username: String
    public let uuid: String?
    public let uuidProvenance: String?
    public let verified: Bool
    public let userID: String?
    public let isPublic: Bool
    public let boundAt: String?
    public let lastLoginAt: String?
    public let loginHistorySince: String?
    public let penaltyHistorySince: String?

    enum CodingKeys: String, CodingKey {
        case accountID = "account_id"
        case username, uuid
        case uuidProvenance = "uuid_provenance"
        case verified
        case userID = "user_id"
        case isPublic = "is_public"
        case boundAt = "bound_at"
        case lastLoginAt = "last_login_at"
        case loginHistorySince = "login_history_since"
        case penaltyHistorySince = "penalty_history_since"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountID = try c.decodeIfPresent(String.self, forKey: .accountID) ?? ""
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        uuidProvenance = try c.decodeIfPresent(String.self, forKey: .uuidProvenance)
        verified = try c.decodeIfPresent(Bool.self, forKey: .verified) ?? false
        userID = try c.decodeIfPresent(String.self, forKey: .userID)
        isPublic = try c.decodeIfPresent(Bool.self, forKey: .isPublic) ?? false
        boundAt = try c.decodeIfPresent(String.self, forKey: .boundAt)
        lastLoginAt = try c.decodeIfPresent(String.self, forKey: .lastLoginAt)
        loginHistorySince = try c.decodeIfPresent(String.self, forKey: .loginHistorySince)
        penaltyHistorySince = try c.decodeIfPresent(String.self, forKey: .penaltyHistorySince)
    }
}

public struct McPenaltyRecordDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: Int
    public let type: String?
    public let reason: String?
    public let adminName: String?
    public let startedAt: String?
    public let expiresAt: String?
    public let isActive: Bool
    public let serverScope: String?
    public let predatesRegistration: Bool

    enum CodingKeys: String, CodingKey {
        case id, type, reason
        case adminName = "admin_name"
        case startedAt = "started_at"
        case expiresAt = "expires_at"
        case isActive = "is_active"
        case serverScope = "server_scope"
        case predatesRegistration = "predates_registration"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type)
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        adminName = try c.decodeIfPresent(String.self, forKey: .adminName)
        startedAt = try c.decodeIfPresent(String.self, forKey: .startedAt)
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
        isActive = try c.decodeIfPresent(Bool.self, forKey: .isActive) ?? false
        serverScope = try c.decodeIfPresent(String.self, forKey: .serverScope)
        predatesRegistration = try c.decodeIfPresent(Bool.self, forKey: .predatesRegistration) ?? false
    }
}

public struct McActivePenaltyDTO: Codable, Equatable, Sendable {
    public let ban: McPenaltyRecordDTO?
    public let mute: McPenaltyRecordDTO?
}

public struct McPenaltyPageDTO: Codable, Equatable, Sendable {
    public let data: [McPenaltyRecordDTO]
    public let pagination: CorePaginationDTO

    public init(data: [McPenaltyRecordDTO] = [], pagination: CorePaginationDTO = CorePaginationDTO()) {
        self.data = data
        self.pagination = pagination
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McPenaltyRecordDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
    }
}

public struct McCharacterDetailsResponse: Codable, Equatable, Sendable {
    public let account: McBoundAccountDetailDTO?
    public let loginHistoryAvailable: Bool
    public let penaltyHistoryAvailable: Bool
    public let activePenalty: McActivePenaltyDTO?
    public let penalties: McPenaltyPageDTO

    enum CodingKeys: String, CodingKey {
        case account
        case loginHistoryAvailable = "login_history_available"
        case penaltyHistoryAvailable = "penalty_history_available"
        case activePenalty = "active_penalty"
        case penalties
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        account = try c.decodeIfPresent(McBoundAccountDetailDTO.self, forKey: .account)
        loginHistoryAvailable = try c.decodeIfPresent(Bool.self, forKey: .loginHistoryAvailable) ?? false
        penaltyHistoryAvailable = try c.decodeIfPresent(Bool.self, forKey: .penaltyHistoryAvailable) ?? false
        activePenalty = try c.decodeIfPresent(McActivePenaltyDTO.self, forKey: .activePenalty)
        penalties = try c.decodeIfPresent(McPenaltyPageDTO.self, forKey: .penalties) ?? McPenaltyPageDTO()
    }
}

public struct McLoginRecordDTO: Codable, Equatable, Identifiable, Sendable {
    public let recordID: String
    public let username: String
    public let uuid: String?
    public let serverIDRaw: String?
    public let serverName: String?
    public let isSuccess: Bool
    public let ipAddress: String?
    public let world: String?
    public let x: Double?
    public let y: Double?
    public let z: Double?
    public let recordedAt: String?

    public var id: String { recordID.isEmpty ? "\(username):\(recordedAt ?? "")" : recordID }
    public var serverID: Int { V1ID.parseNumeric(serverIDRaw) ?? 0 }

    enum CodingKeys: String, CodingKey {
        case recordID = "record_id"
        case username, uuid
        case serverIDRaw = "server_id"
        case serverName = "server_name"
        case isSuccess = "is_success"
        case ipAddress = "ip_address"
        case world, x, y, z
        case recordedAt = "recorded_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        recordID = try c.decodeIfPresent(String.self, forKey: .recordID) ?? ""
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw)
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        isSuccess = try c.decodeIfPresent(Bool.self, forKey: .isSuccess) ?? true
        ipAddress = try c.decodeIfPresent(String.self, forKey: .ipAddress)
        world = try c.decodeIfPresent(String.self, forKey: .world)
        x = try c.decodeIfPresent(Double.self, forKey: .x)
        y = try c.decodeIfPresent(Double.self, forKey: .y)
        z = try c.decodeIfPresent(Double.self, forKey: .z)
        recordedAt = try c.decodeIfPresent(String.self, forKey: .recordedAt)
    }
}

public struct McLoginRecordsFilterDTO: Codable, Equatable, Sendable {
    public let username: String?
    public let serverID: String?

    enum CodingKeys: String, CodingKey {
        case username
        case serverID = "server_id"
    }
}

public struct McLoginRecordsResponse: Codable, Equatable, Sendable {
    public let data: [McLoginRecordDTO]
    public let pagination: CorePaginationDTO
    public let filters: McLoginRecordsFilterDTO
    public let historySince: String?
    public let unverifiedAccounts: [String]

    enum CodingKeys: String, CodingKey {
        case data, pagination, filters
        case historySince = "history_since"
        case unverifiedAccounts = "unverified_accounts"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McLoginRecordDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
        filters = try c.decodeIfPresent(McLoginRecordsFilterDTO.self, forKey: .filters) ?? McLoginRecordsFilterDTO(username: nil, serverID: nil)
        historySince = try c.decodeIfPresent(String.self, forKey: .historySince)
        unverifiedAccounts = try c.decodeIfPresent([String].self, forKey: .unverifiedAccounts) ?? []
    }
}

public struct McActionResult: Codable, Equatable, Sendable {
    public let accountID: String?
    public let landID: String?
    public let username: String?
    public let isPublic: Bool?
    public let description: String?
    public let passwordUpdated: Bool?
    public let customName: String?
    public let isCustomized: Bool?
    public let message: String?

    enum CodingKeys: String, CodingKey {
        case accountID = "account_id"
        case landID = "land_id"
        case username
        case isPublic = "is_public"
        case description
        case passwordUpdated = "password_updated"
        case customName = "custom_name"
        case isCustomized = "is_customized"
        case message
    }
}

// MARK: - Lands, Teleports, Fake Players

public struct McLandMemberDTO: Codable, Equatable, Sendable {
    public let uuid: String?
    public let name: String?
    public let groupName: String?

    enum CodingKeys: String, CodingKey {
        case uuid, name
        case groupName = "group_name"
    }
}

public struct McPlayerLandDTO: Codable, Equatable, Identifiable, Sendable {
    public let landID: String
    public let serverIDRaw: String
    public let serverName: String?
    public let landName: String?
    public let ownerName: String?
    public let ownerUUID: String?
    public let pluginType: String?
    public let world: String?
    public let x: Double?
    public let y: Double?
    public let z: Double?
    public let viewerRole: String?
    public let canEdit: Bool
    public let isPublic: Bool
    public let description: String
    public let members: [McLandMemberDTO]
    public let updatedAt: String?

    public var id: Int { V1ID.parseNumeric(landID) ?? 0 }
    public var serverID: Int { V1ID.parseNumeric(serverIDRaw) ?? 0 }

    enum CodingKeys: String, CodingKey {
        case landID = "land_id"
        case serverIDRaw = "server_id"
        case serverName = "server_name"
        case landName = "land_name"
        case ownerName = "owner_name"
        case ownerUUID = "owner_uuid"
        case pluginType = "plugin_type"
        case world, x, y, z
        case viewerRole = "viewer_role"
        case canEdit = "can_edit"
        case isPublic = "is_public"
        case description, members
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        landID = try c.decodeIfPresent(String.self, forKey: .landID) ?? ""
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw) ?? ""
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        landName = try c.decodeIfPresent(String.self, forKey: .landName)
        ownerName = try c.decodeIfPresent(String.self, forKey: .ownerName)
        ownerUUID = try c.decodeIfPresent(String.self, forKey: .ownerUUID)
        pluginType = try c.decodeIfPresent(String.self, forKey: .pluginType)
        world = try c.decodeIfPresent(String.self, forKey: .world)
        x = try c.decodeIfPresent(Double.self, forKey: .x)
        y = try c.decodeIfPresent(Double.self, forKey: .y)
        z = try c.decodeIfPresent(Double.self, forKey: .z)
        viewerRole = try c.decodeIfPresent(String.self, forKey: .viewerRole)
        canEdit = try c.decodeIfPresent(Bool.self, forKey: .canEdit) ?? false
        isPublic = try c.decodeIfPresent(Bool.self, forKey: .isPublic) ?? false
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        members = try c.decodeIfPresent([McLandMemberDTO].self, forKey: .members) ?? []
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McPlayerLandsResponse: Codable, Equatable, Sendable {
    public let data: [McPlayerLandDTO]
    public let pagination: CorePaginationDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McPlayerLandDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
    }
}

public struct McPlayerTeleportDTO: Codable, Equatable, Identifiable, Sendable {
    public let serverIDRaw: String
    public let serverName: String?
    public let ownerName: String?
    public let playerUUID: String?
    public let pointName: String?
    public let world: String?
    public let worldKey: String?
    public let x: Double?
    public let y: Double?
    public let z: Double?
    public let createdAt: String?
    public let updatedAt: String?

    public var serverID: Int { V1ID.parseNumeric(serverIDRaw) ?? 0 }
    public var id: String { "\(serverIDRaw):\(ownerName ?? ""):\(pointName ?? "")" }

    enum CodingKeys: String, CodingKey {
        case serverIDRaw = "server_id"
        case serverName = "server_name"
        case ownerName = "username"
        case playerUUID = "player_uuid"
        case pointName = "name"
        case world
        case worldKey = "world_key"
        case x, y, z
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw) ?? ""
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        ownerName = try c.decodeIfPresent(String.self, forKey: .ownerName)
        playerUUID = try c.decodeIfPresent(String.self, forKey: .playerUUID)
        pointName = try c.decodeIfPresent(String.self, forKey: .pointName)
        world = try c.decodeIfPresent(String.self, forKey: .world)
        worldKey = try c.decodeIfPresent(String.self, forKey: .worldKey)
        x = try c.decodeIfPresent(Double.self, forKey: .x)
        y = try c.decodeIfPresent(Double.self, forKey: .y)
        z = try c.decodeIfPresent(Double.self, forKey: .z)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McPlayerTeleportsResponse: Codable, Equatable, Sendable {
    public let data: [McPlayerTeleportDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McPlayerTeleportDTO].self, forKey: .data) ?? []
    }
}

public struct McPlayerFakePlayerDTO: Codable, Equatable, Identifiable, Sendable {
    public let creatorName: String?
    public let fakeName: String?
    public let serverIDRaw: String?
    public let serverName: String?
    public let world: String?
    public let x: Double?
    public let y: Double?
    public let z: Double?
    public let health: Double?
    public let hunger: Double?
    public let lastUpdatedAt: String?

    public var serverID: Int { V1ID.parseNumeric(serverIDRaw) ?? 0 }
    public var id: String { "\(serverIDRaw ?? ""):\(fakeName ?? "")" }

    enum CodingKeys: String, CodingKey {
        case creatorName = "creator_name"
        case fakeName = "fake_name"
        case serverIDRaw = "server_id"
        case serverName = "server_name"
        case world, x, y, z, health
        case hunger = "food_level"
        case lastUpdatedAt = "last_updated_at"
    }
}

public struct McPlayerFakePlayersResponse: Codable, Equatable, Sendable {
    public let data: [McPlayerFakePlayerDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McPlayerFakePlayerDTO].self, forKey: .data) ?? []
    }
}

// MARK: - OneWayVault (/api/v1/mc/vaults*)

public struct McVaultTotalsDTO: Codable, Equatable, Sendable {
    public let vaultCount: Int
    public let entryCount: Int
    public let itemAmount: Int64
    public let materialCount: Int

    enum CodingKeys: String, CodingKey {
        case vaultCount = "vault_count"
        case entryCount = "entry_count"
        case itemAmount = "item_amount"
        case materialCount = "material_count"
    }

    public init(vaultCount: Int = 0, entryCount: Int = 0, itemAmount: Int64 = 0, materialCount: Int = 0) {
        self.vaultCount = vaultCount
        self.entryCount = entryCount
        self.itemAmount = itemAmount
        self.materialCount = materialCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        vaultCount = try c.decodeIfPresent(Int.self, forKey: .vaultCount) ?? 0
        entryCount = try c.decodeIfPresent(Int.self, forKey: .entryCount) ?? 0
        itemAmount = try c.decodeIfPresent(Int64.self, forKey: .itemAmount) ?? 0
        materialCount = try c.decodeIfPresent(Int.self, forKey: .materialCount) ?? 0
    }
}

public struct McVaultBucketDTO: Codable, Equatable, Identifiable, Sendable {
    public let vaultID: String
    public let kind: String
    public let state: String
    public let entryCount: Int
    public let itemAmount: Int64
    public let materialCount: Int
    public let sourceServerCount: Int
    public let sourceSeasonCount: Int
    public let lastDepositAt: String?

    public var id: String { vaultID }

    enum CodingKeys: String, CodingKey {
        case vaultID = "vault_id"
        case kind, state
        case entryCount = "entry_count"
        case itemAmount = "item_amount"
        case materialCount = "material_count"
        case sourceServerCount = "source_server_count"
        case sourceSeasonCount = "source_season_count"
        case lastDepositAt = "last_deposit_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        vaultID = try c.decodeIfPresent(String.self, forKey: .vaultID) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "storage"
        state = try c.decodeIfPresent(String.self, forKey: .state) ?? "active"
        entryCount = try c.decodeIfPresent(Int.self, forKey: .entryCount) ?? 0
        itemAmount = try c.decodeIfPresent(Int64.self, forKey: .itemAmount) ?? 0
        materialCount = try c.decodeIfPresent(Int.self, forKey: .materialCount) ?? 0
        sourceServerCount = try c.decodeIfPresent(Int.self, forKey: .sourceServerCount) ?? 0
        sourceSeasonCount = try c.decodeIfPresent(Int.self, forKey: .sourceSeasonCount) ?? 0
        lastDepositAt = try c.decodeIfPresent(String.self, forKey: .lastDepositAt)
    }
}

public struct McVaultOverviewResponse: Codable, Equatable, Sendable {
    public let available: Bool
    public let schemaVersion: String?
    public let vaults: [McVaultBucketDTO]
    public let totals: McVaultTotalsDTO

    enum CodingKeys: String, CodingKey {
        case available
        case schemaVersion = "schema_version"
        case vaults, totals
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? false
        schemaVersion = try c.decodeIfPresent(String.self, forKey: .schemaVersion)
        vaults = try c.decodeIfPresent([McVaultBucketDTO].self, forKey: .vaults) ?? []
        totals = try c.decodeIfPresent(McVaultTotalsDTO.self, forKey: .totals) ?? McVaultTotalsDTO()
    }
}

public struct McVaultMetaDTO: Codable, Equatable, Sendable {
    public let available: Bool
    public let truncated: Bool
    public let scanned: Int

    public init(available: Bool = true, truncated: Bool = false, scanned: Int = 0) {
        self.available = available
        self.truncated = truncated
        self.scanned = scanned
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? true
        truncated = try c.decodeIfPresent(Bool.self, forKey: .truncated) ?? false
        scanned = try c.decodeIfPresent(Int.self, forKey: .scanned) ?? 0
    }
}

public struct McVaultItemGroupDTO: Codable, Equatable, Identifiable, Sendable {
    public let groupKey: String?
    public let material: String
    public let materialName: String
    public let displayName: String
    public let hasCustomName: Bool
    public let totalAmount: Int64
    public let entryCount: Int
    public let enchantmentLabels: [String]
    public let maxDamage: Int?
    public let remainingDurability: Int?
    public let earliestAt: String?
    public let latestAt: String?

    public var id: String { groupKey ?? "\(material):\(displayName)" }
    public var title: String {
        if !displayName.isEmpty { return displayName }
        if !materialName.isEmpty { return materialName }
        return material
    }

    enum CodingKeys: String, CodingKey {
        case groupKey = "group_key"
        case material
        case materialName = "material_name"
        case displayName = "display_name"
        case hasCustomName = "has_custom_name"
        case totalAmount = "total_amount"
        case entryCount = "entry_count"
        case enchantmentLabels = "enchantment_labels"
        case maxDamage = "max_damage"
        case remainingDurability = "remaining_durability"
        case earliestAt = "earliest_at"
        case latestAt = "latest_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        groupKey = try c.decodeIfPresent(String.self, forKey: .groupKey)
        material = try c.decodeIfPresent(String.self, forKey: .material) ?? ""
        materialName = try c.decodeIfPresent(String.self, forKey: .materialName) ?? ""
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName) ?? ""
        hasCustomName = try c.decodeIfPresent(Bool.self, forKey: .hasCustomName) ?? false
        totalAmount = try c.decodeIfPresent(Int64.self, forKey: .totalAmount) ?? 0
        entryCount = try c.decodeIfPresent(Int.self, forKey: .entryCount) ?? 0
        enchantmentLabels = try c.decodeIfPresent([String].self, forKey: .enchantmentLabels) ?? []
        maxDamage = try c.decodeIfPresent(Int.self, forKey: .maxDamage)
        remainingDurability = try c.decodeIfPresent(Int.self, forKey: .remainingDurability)
        earliestAt = try c.decodeIfPresent(String.self, forKey: .earliestAt)
        latestAt = try c.decodeIfPresent(String.self, forKey: .latestAt)
    }
}

public struct McVaultItemsResponse: Codable, Equatable, Sendable {
    public let data: [McVaultItemGroupDTO]
    public let pagination: CorePaginationDTO
    public let meta: McVaultMetaDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McVaultItemGroupDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
        meta = try c.decodeIfPresent(McVaultMetaDTO.self, forKey: .meta) ?? McVaultMetaDTO()
    }
}

public struct McVaultOperationDTO: Codable, Equatable, Identifiable, Sendable {
    public let operationID: String
    public let vaultID: String
    public let kind: String
    public let state: String
    public let serverID: String?
    public let sourceServer: String?
    public let sourceSeason: String?
    public let material: String?
    public let amount: Int64?
    public let itemCount: Int?
    public let errorCode: String?
    public let errorDetail: String?
    public let createdAt: String?
    public let completedAt: String?

    public var id: String { operationID }

    enum CodingKeys: String, CodingKey {
        case operationID = "operation_id"
        case vaultID = "vault_id"
        case kind, state
        case serverID = "server_id"
        case sourceServer = "source_server"
        case sourceSeason = "source_season"
        case material, amount
        case itemCount = "item_count"
        case errorCode = "error_code"
        case errorDetail = "error_detail"
        case createdAt = "created_at"
        case completedAt = "completed_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        operationID = try c.decodeIfPresent(String.self, forKey: .operationID) ?? ""
        vaultID = try c.decodeIfPresent(String.self, forKey: .vaultID) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        state = try c.decodeIfPresent(String.self, forKey: .state) ?? ""
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        sourceServer = try c.decodeIfPresent(String.self, forKey: .sourceServer)
        sourceSeason = try c.decodeIfPresent(String.self, forKey: .sourceSeason)
        material = try c.decodeIfPresent(String.self, forKey: .material)
        amount = try c.decodeIfPresent(Int64.self, forKey: .amount)
        itemCount = try c.decodeIfPresent(Int.self, forKey: .itemCount)
        errorCode = try c.decodeIfPresent(String.self, forKey: .errorCode)
        errorDetail = try c.decodeIfPresent(String.self, forKey: .errorDetail)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        completedAt = try c.decodeIfPresent(String.self, forKey: .completedAt)
    }
}

public struct McVaultHistoryResponse: Codable, Equatable, Sendable {
    public let data: [McVaultOperationDTO]
    public let pagination: CorePaginationDTO
    public let meta: McVaultMetaDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McVaultOperationDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
        meta = try c.decodeIfPresent(McVaultMetaDTO.self, forKey: .meta) ?? McVaultMetaDTO()
    }
}

public struct McVaultTraceEventDTO: Codable, Equatable, Identifiable, Sendable {
    public let auditID: String?
    public let eventType: String?
    public let fromState: String?
    public let toState: String?
    public let detail: String?
    public let createdAt: String?

    public var id: String { auditID ?? "\(eventType ?? ""):\(createdAt ?? "")" }

    enum CodingKeys: String, CodingKey {
        case auditID = "audit_id"
        case eventType = "event_type"
        case fromState = "from_state"
        case toState = "to_state"
        case detail
        case createdAt = "created_at"
    }
}

public struct McVaultTraceResponse: Codable, Equatable, Sendable {
    public let available: Bool
    public let operationID: String
    public let events: [McVaultTraceEventDTO]

    enum CodingKeys: String, CodingKey {
        case available
        case operationID = "operation_id"
        case events
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? false
        operationID = try c.decodeIfPresent(String.self, forKey: .operationID) ?? ""
        events = try c.decodeIfPresent([McVaultTraceEventDTO].self, forKey: .events) ?? []
    }
}

// MARK: - Vanilla Stats, Medals, Perfect, Permissions

public struct McVanillaStatsOverviewDTO: Codable, Equatable, Sendable {
    public let playTimeSeconds: Int64
    public let playTimeFormatted: String
    public let blocksMined: Int64
    public let itemsCrafted: Int64
    public let mobKills: Int64
    public let playerKills: Int64
    public let deaths: Int64
    public let distanceCm: Int64
    public let distanceFormatted: String
    public let serverCount: Int
    public let lastSyncedAt: String?

    enum CodingKeys: String, CodingKey {
        case playTimeSeconds = "play_time_seconds"
        case playTimeFormatted = "play_time_formatted"
        case blocksMined = "blocks_mined"
        case itemsCrafted = "items_crafted"
        case mobKills = "mob_kills"
        case playerKills = "player_kills"
        case deaths
        case distanceCm = "distance_cm"
        case distanceFormatted = "distance_formatted"
        case serverCount = "server_count"
        case lastSyncedAt = "last_synced_at"
    }

    public init(
        playTimeSeconds: Int64 = 0,
        playTimeFormatted: String = "",
        blocksMined: Int64 = 0,
        itemsCrafted: Int64 = 0,
        mobKills: Int64 = 0,
        playerKills: Int64 = 0,
        deaths: Int64 = 0,
        distanceCm: Int64 = 0,
        distanceFormatted: String = "",
        serverCount: Int = 0,
        lastSyncedAt: String? = nil
    ) {
        self.playTimeSeconds = playTimeSeconds
        self.playTimeFormatted = playTimeFormatted
        self.blocksMined = blocksMined
        self.itemsCrafted = itemsCrafted
        self.mobKills = mobKills
        self.playerKills = playerKills
        self.deaths = deaths
        self.distanceCm = distanceCm
        self.distanceFormatted = distanceFormatted
        self.serverCount = serverCount
        self.lastSyncedAt = lastSyncedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        playTimeSeconds = try c.decodeIfPresent(Int64.self, forKey: .playTimeSeconds) ?? 0
        playTimeFormatted = try c.decodeIfPresent(String.self, forKey: .playTimeFormatted) ?? ""
        blocksMined = try c.decodeIfPresent(Int64.self, forKey: .blocksMined) ?? 0
        itemsCrafted = try c.decodeIfPresent(Int64.self, forKey: .itemsCrafted) ?? 0
        mobKills = try c.decodeIfPresent(Int64.self, forKey: .mobKills) ?? 0
        playerKills = try c.decodeIfPresent(Int64.self, forKey: .playerKills) ?? 0
        deaths = try c.decodeIfPresent(Int64.self, forKey: .deaths) ?? 0
        distanceCm = try c.decodeIfPresent(Int64.self, forKey: .distanceCm) ?? 0
        distanceFormatted = try c.decodeIfPresent(String.self, forKey: .distanceFormatted) ?? ""
        serverCount = try c.decodeIfPresent(Int.self, forKey: .serverCount) ?? 0
        lastSyncedAt = try c.decodeIfPresent(String.self, forKey: .lastSyncedAt)
    }
}

public struct McVanillaStatsServerDTO: Codable, Equatable, Identifiable, Sendable {
    public let serverIDRaw: String
    public let numericServerID: Int
    public let serverName: String
    public let playTimeSeconds: Int64
    public let playTimeFormatted: String
    public let blocksMined: Int64
    public let mobKills: Int64
    public let deaths: Int64
    public let lastSyncedAt: String?

    public var id: String { serverIDRaw.isEmpty ? serverName : serverIDRaw }
    public var serverID: Int { numericServerID > 0 ? numericServerID : (V1ID.parseNumeric(serverIDRaw) ?? 0) }

    enum CodingKeys: String, CodingKey {
        case serverIDRaw = "server_id"
        case numericServerID = "numeric_server_id"
        case serverName = "server_name"
        case playTimeSeconds = "play_time_seconds"
        case playTimeFormatted = "play_time_formatted"
        case blocksMined = "blocks_mined"
        case mobKills = "mob_kills"
        case deaths
        case lastSyncedAt = "last_synced_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw) ?? ""
        numericServerID = try c.decodeIfPresent(Int.self, forKey: .numericServerID) ?? 0
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName) ?? ""
        playTimeSeconds = try c.decodeIfPresent(Int64.self, forKey: .playTimeSeconds) ?? 0
        playTimeFormatted = try c.decodeIfPresent(String.self, forKey: .playTimeFormatted) ?? ""
        blocksMined = try c.decodeIfPresent(Int64.self, forKey: .blocksMined) ?? 0
        mobKills = try c.decodeIfPresent(Int64.self, forKey: .mobKills) ?? 0
        deaths = try c.decodeIfPresent(Int64.self, forKey: .deaths) ?? 0
        lastSyncedAt = try c.decodeIfPresent(String.self, forKey: .lastSyncedAt)
    }
}

public struct McVanillaStatEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public let category: String
    public let key: String
    public let label: String
    public let value: Int64
    public let formatted: String?

    public var id: String { "\(category):\(key)" }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        category = try c.decodeIfPresent(String.self, forKey: .category) ?? ""
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        value = try c.decodeIfPresent(Int64.self, forKey: .value) ?? 0
        formatted = try c.decodeIfPresent(String.self, forKey: .formatted)
    }
}

public struct McVanillaStatsCategoryDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let label: String
    public let total: Int64
    public let items: [McVanillaStatEntryDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        total = try c.decodeIfPresent(Int64.self, forKey: .total) ?? 0
        items = try c.decodeIfPresent([McVanillaStatEntryDTO].self, forKey: .items) ?? []
    }
}

public struct McVanillaStatsResponse: Codable, Equatable, Sendable {
    public let available: Bool
    public let accounts: [String]
    public let overview: McVanillaStatsOverviewDTO
    public let servers: [McVanillaStatsServerDTO]
    public let highlights: [McVanillaStatEntryDTO]
    public let categories: [McVanillaStatsCategoryDTO]

    enum CodingKeys: String, CodingKey {
        case available, accounts, overview
        case servers = "server_breakdown"
        case highlights, categories
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? true
        accounts = try c.decodeIfPresent([String].self, forKey: .accounts) ?? []
        overview = try c.decodeIfPresent(McVanillaStatsOverviewDTO.self, forKey: .overview) ?? McVanillaStatsOverviewDTO()
        servers = try c.decodeIfPresent([McVanillaStatsServerDTO].self, forKey: .servers) ?? []
        highlights = try c.decodeIfPresent([McVanillaStatEntryDTO].self, forKey: .highlights) ?? []
        categories = try c.decodeIfPresent([McVanillaStatsCategoryDTO].self, forKey: .categories) ?? []
    }
}

public struct McMedalEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let medalID: String
    public let name: String
    public let description: String?
    public let iconMaterial: String?
    public let sortOrder: Int
    public let scope: String
    public let serverID: String?
    public let serverName: String?
    public let account: String?
    public let grantedAt: String?
    public let issuer: String?
    public let publicReason: String?

    enum CodingKeys: String, CodingKey {
        case id = "assignment_id"
        case medalID = "medal_id"
        case name, description
        case iconMaterial = "icon_material"
        case sortOrder = "sort_order"
        case scope
        case serverID = "server_id"
        case serverName = "server_name"
        case account = "username"
        case grantedAt = "granted_at"
        case issuer
        case publicReason = "reason"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        medalID = try c.decodeIfPresent(String.self, forKey: .medalID) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        iconMaterial = try c.decodeIfPresent(String.self, forKey: .iconMaterial)
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        scope = try c.decodeIfPresent(String.self, forKey: .scope) ?? "global"
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        account = try c.decodeIfPresent(String.self, forKey: .account)
        grantedAt = try c.decodeIfPresent(String.self, forKey: .grantedAt)
        issuer = try c.decodeIfPresent(String.self, forKey: .issuer)
        publicReason = try c.decodeIfPresent(String.self, forKey: .publicReason)
    }
}

public struct McCustomMedalSlotDTO: Codable, Equatable, Identifiable, Sendable {
    public let ownerName: String
    public let nameKey: String
    public let customName: String?
    public let isCustomized: Bool
    public let updatedAt: String?

    public var id: String { "\(ownerName):\(nameKey)" }

    enum CodingKeys: String, CodingKey {
        case ownerName = "username"
        case nameKey = "name_key"
        case customName = "name"
        case isCustomized = "is_customized"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ownerName = try c.decodeIfPresent(String.self, forKey: .ownerName) ?? ""
        nameKey = try c.decodeIfPresent(String.self, forKey: .nameKey) ?? ""
        customName = try c.decodeIfPresent(String.self, forKey: .customName)
        isCustomized = try c.decodeIfPresent(Bool.self, forKey: .isCustomized) ?? false
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McMedalSummaryDTO: Codable, Equatable, Sendable {
    public let accountCount: Int
    public let medalCount: Int
    public let globalCount: Int
    public let serverMedalCount: Int
    public let serverCount: Int
    public let totalPlaytimeSeconds: Int64

    enum CodingKeys: String, CodingKey {
        case accountCount = "account_count"
        case medalCount = "medal_count"
        case globalCount = "global_count"
        case serverMedalCount = "server_medal_count"
        case serverCount = "server_count"
        case totalPlaytimeSeconds = "total_playtime_seconds"
    }

    public init(
        accountCount: Int = 0,
        medalCount: Int = 0,
        globalCount: Int = 0,
        serverMedalCount: Int = 0,
        serverCount: Int = 0,
        totalPlaytimeSeconds: Int64 = 0
    ) {
        self.accountCount = accountCount
        self.medalCount = medalCount
        self.globalCount = globalCount
        self.serverMedalCount = serverMedalCount
        self.serverCount = serverCount
        self.totalPlaytimeSeconds = totalPlaytimeSeconds
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountCount = try c.decodeIfPresent(Int.self, forKey: .accountCount) ?? 0
        medalCount = try c.decodeIfPresent(Int.self, forKey: .medalCount) ?? 0
        globalCount = try c.decodeIfPresent(Int.self, forKey: .globalCount) ?? 0
        serverMedalCount = try c.decodeIfPresent(Int.self, forKey: .serverMedalCount) ?? 0
        serverCount = try c.decodeIfPresent(Int.self, forKey: .serverCount) ?? 0
        totalPlaytimeSeconds = try c.decodeIfPresent(Int64.self, forKey: .totalPlaytimeSeconds) ?? 0
    }
}

public struct McMedalProfileDTO: Codable, Equatable, Sendable {
    public let available: Bool
    public let schemaVersion: String
    public let accounts: [String]
    public let medals: [McMedalEntryDTO]
    public let customMedals: [McCustomMedalSlotDTO]
    public let summary: McMedalSummaryDTO

    enum CodingKeys: String, CodingKey {
        case available
        case schemaVersion = "schema_version"
        case accounts, medals
        case customMedals = "custom_medals"
        case summary
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? true
        schemaVersion = try c.decodeIfPresent(String.self, forKey: .schemaVersion) ?? "003"
        accounts = try c.decodeIfPresent([String].self, forKey: .accounts) ?? []
        medals = try c.decodeIfPresent([McMedalEntryDTO].self, forKey: .medals) ?? []
        customMedals = try c.decodeIfPresent([McCustomMedalSlotDTO].self, forKey: .customMedals) ?? []
        summary = try c.decodeIfPresent(McMedalSummaryDTO.self, forKey: .summary) ?? McMedalSummaryDTO()
    }
}

public struct McPersonalPerfectHolderDTO: Codable, Equatable, Identifiable, Sendable {
    public let username: String
    public let uuid: String?
    public let isHolder: Bool
    public let inLuckPerms: Bool
    public let memberNoLabel: String?
    public let qualificationLabel: String?
    public let firstAddedAt: String?
    public let contexts: [String]

    public var id: String { username }

    enum CodingKeys: String, CodingKey {
        case username, uuid
        case isHolder = "is_holder"
        case inLuckPerms = "in_luckperms"
        case memberNoLabel = "member_no_label"
        case qualificationLabel = "qualification_label"
        case firstAddedAt = "first_added_at"
        case contexts
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        isHolder = try c.decodeIfPresent(Bool.self, forKey: .isHolder) ?? false
        inLuckPerms = try c.decodeIfPresent(Bool.self, forKey: .inLuckPerms) ?? false
        memberNoLabel = try c.decodeIfPresent(String.self, forKey: .memberNoLabel)
        qualificationLabel = try c.decodeIfPresent(String.self, forKey: .qualificationLabel)
        firstAddedAt = try c.decodeIfPresent(String.self, forKey: .firstAddedAt)
        contexts = try c.decodeIfPresent([String].self, forKey: .contexts) ?? []
    }
}

public struct McPersonalPerfectResponse: Codable, Equatable, Sendable {
    public let available: Bool
    public let hasPerfect: Bool
    public let group: String
    public let wikiURL: String?
    public let holders: [McPersonalPerfectHolderDTO]
    public let benefits: [McPerfectBenefitDTO]
    public let rules: [McPerfectRuleDTO]
    public let criteria: [McPerfectCriterionDTO]
    public let applySteps: [String]
    public let principles: [String]

    enum CodingKeys: String, CodingKey {
        case available
        case hasPerfect = "has_perfect"
        case group
        case wikiURL = "wiki_url"
        case holders, benefits, rules, criteria
        case applySteps = "apply_steps"
        case principles
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? true
        hasPerfect = try c.decodeIfPresent(Bool.self, forKey: .hasPerfect) ?? false
        group = try c.decodeIfPresent(String.self, forKey: .group) ?? "perfect"
        wikiURL = try c.decodeIfPresent(String.self, forKey: .wikiURL)
        holders = try c.decodeIfPresent([McPersonalPerfectHolderDTO].self, forKey: .holders) ?? []
        benefits = try c.decodeIfPresent([McPerfectBenefitDTO].self, forKey: .benefits) ?? []
        rules = try c.decodeIfPresent([McPerfectRuleDTO].self, forKey: .rules) ?? []
        criteria = try c.decodeIfPresent([McPerfectCriterionDTO].self, forKey: .criteria) ?? []
        applySteps = try c.decodeIfPresent([String].self, forKey: .applySteps) ?? []
        principles = try c.decodeIfPresent([String].self, forKey: .principles) ?? []
    }
}

public struct McPermissionNodeDTO: Codable, Equatable, Identifiable, Sendable {
    public let nodeKey: String
    public let effect: String
    public let contexts: [String]
    public let expiresAt: String?

    public var id: String { "\(nodeKey):\(effect):\(contexts.joined(separator: ","))" }
    public var value: Bool { effect.caseInsensitiveCompare("deny") != .orderedSame }

    enum CodingKeys: String, CodingKey {
        case nodeKey = "node_key"
        case effect, contexts
        case expiresAt = "expires_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        nodeKey = try c.decodeIfPresent(String.self, forKey: .nodeKey) ?? ""
        effect = try c.decodeIfPresent(String.self, forKey: .effect) ?? "allow"
        contexts = try c.decodeIfPresent([String].self, forKey: .contexts) ?? []
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
    }
}

public struct McPermissionGroupDTO: Codable, Equatable, Identifiable, Sendable {
    public let name: String
    public let displayName: String?
    public let prefix: String?
    public let weight: Int
    public let assignment: String
    public let inheritedFrom: [String]
    public let contexts: [String]
    public let permissions: [McPermissionNodeDTO]

    public var id: String { "\(name):\(assignment):\(contexts.joined(separator: ","))" }

    enum CodingKeys: String, CodingKey {
        case name
        case displayName = "display_name"
        case prefix, weight, assignment
        case inheritedFrom = "inherited_from"
        case contexts, permissions
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName)
        prefix = try c.decodeIfPresent(String.self, forKey: .prefix)
        weight = try c.decodeIfPresent(Int.self, forKey: .weight) ?? 0
        assignment = try c.decodeIfPresent(String.self, forKey: .assignment) ?? "direct"
        inheritedFrom = try c.decodeIfPresent([String].self, forKey: .inheritedFrom) ?? []
        contexts = try c.decodeIfPresent([String].self, forKey: .contexts) ?? []
        permissions = try c.decodeIfPresent([McPermissionNodeDTO].self, forKey: .permissions) ?? []
    }
}

public struct McPlayerPermissionAccountDTO: Codable, Equatable, Identifiable, Sendable {
    public let username: String
    public let uuid: String?
    public let serverID: String?
    public let serverName: String?
    public let found: Bool
    public let primaryGroup: String?
    public let prefix: String?
    public let suffix: String?
    public let snapshotPublishedAt: String?
    public let groups: [McPermissionGroupDTO]
    public let independentPermissions: [McPermissionNodeDTO]

    public var id: String { "\(username):\(serverID ?? "global")" }

    enum CodingKeys: String, CodingKey {
        case username, uuid
        case serverID = "server_id"
        case serverName = "server_name"
        case found
        case primaryGroup = "primary_group"
        case prefix, suffix
        case snapshotPublishedAt = "snapshot_published_at"
        case groups
        case independentPermissions = "independent_permissions"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        found = try c.decodeIfPresent(Bool.self, forKey: .found) ?? false
        primaryGroup = try c.decodeIfPresent(String.self, forKey: .primaryGroup)
        prefix = try c.decodeIfPresent(String.self, forKey: .prefix)
        suffix = try c.decodeIfPresent(String.self, forKey: .suffix)
        snapshotPublishedAt = try c.decodeIfPresent(String.self, forKey: .snapshotPublishedAt)
        groups = try c.decodeIfPresent([McPermissionGroupDTO].self, forKey: .groups) ?? []
        independentPermissions = try c.decodeIfPresent([McPermissionNodeDTO].self, forKey: .independentPermissions) ?? []
    }
}

public struct McPermissionSummaryDTO: Codable, Equatable, Sendable {
    public let accountCount: Int
    public let identityCount: Int
    public let groupCount: Int
    public let directGroupCount: Int
    public let inheritedGroupCount: Int
    public let groupPermissionCount: Int
    public let independentPermissionCount: Int
    public let permissionNodeCount: Int

    enum CodingKeys: String, CodingKey {
        case accountCount = "account_count"
        case identityCount = "identity_count"
        case groupCount = "group_count"
        case directGroupCount = "direct_group_count"
        case inheritedGroupCount = "inherited_group_count"
        case groupPermissionCount = "group_permission_count"
        case independentPermissionCount = "independent_permission_count"
        case permissionNodeCount = "permission_node_count"
    }

    public init(
        accountCount: Int = 0,
        identityCount: Int = 0,
        groupCount: Int = 0,
        directGroupCount: Int = 0,
        inheritedGroupCount: Int = 0,
        groupPermissionCount: Int = 0,
        independentPermissionCount: Int = 0,
        permissionNodeCount: Int = 0
    ) {
        self.accountCount = accountCount
        self.identityCount = identityCount
        self.groupCount = groupCount
        self.directGroupCount = directGroupCount
        self.inheritedGroupCount = inheritedGroupCount
        self.groupPermissionCount = groupPermissionCount
        self.independentPermissionCount = independentPermissionCount
        self.permissionNodeCount = permissionNodeCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountCount = try c.decodeIfPresent(Int.self, forKey: .accountCount) ?? 0
        identityCount = try c.decodeIfPresent(Int.self, forKey: .identityCount) ?? 0
        groupCount = try c.decodeIfPresent(Int.self, forKey: .groupCount) ?? 0
        directGroupCount = try c.decodeIfPresent(Int.self, forKey: .directGroupCount) ?? 0
        inheritedGroupCount = try c.decodeIfPresent(Int.self, forKey: .inheritedGroupCount) ?? 0
        groupPermissionCount = try c.decodeIfPresent(Int.self, forKey: .groupPermissionCount) ?? 0
        independentPermissionCount = try c.decodeIfPresent(Int.self, forKey: .independentPermissionCount) ?? 0
        permissionNodeCount = try c.decodeIfPresent(Int.self, forKey: .permissionNodeCount) ?? 0
    }
}

public struct McPlayerPermissionsResponse: Codable, Equatable, Sendable {
    public let source: String
    public let accounts: [McPlayerPermissionAccountDTO]
    public let summary: McPermissionSummaryDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? "luck_perms"
        accounts = try c.decodeIfPresent([McPlayerPermissionAccountDTO].self, forKey: .accounts) ?? []
        summary = try c.decodeIfPresent(McPermissionSummaryDTO.self, forKey: .summary) ?? McPermissionSummaryDTO()
    }
}

public struct McExpiringPermissionDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: Int
    public let kind: String
    public let label: String
    public let displayName: String?
    public let contextLabel: String
    public let expiresAt: String?
    public let remainingSeconds: Int64

    enum CodingKeys: String, CodingKey {
        case id, kind, label
        case displayName = "display_name"
        case contextLabel = "context_label"
        case expiresAt = "expires_at"
        case remainingSeconds = "remaining_seconds"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "permission"
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName)
        contextLabel = try c.decodeIfPresent(String.self, forKey: .contextLabel) ?? "global"
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
        remainingSeconds = try c.decodeIfPresent(Int64.self, forKey: .remainingSeconds) ?? 0
    }
}

public struct McPermissionHistoryEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: Int
    public let type: String
    public let action: String
    public let recordedAt: String?

    enum CodingKeys: String, CodingKey {
        case id, type, action
        case recordedAt = "recorded_at"
    }
}

public struct McPermissionInsightAccountDTO: Codable, Equatable, Identifiable, Sendable {
    public let username: String
    public let uuid: String?
    public let expiring: [McExpiringPermissionDTO]
    public let history: [McPermissionHistoryEntryDTO]

    public var id: String { username }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        uuid = try c.decodeIfPresent(String.self, forKey: .uuid)
        expiring = try c.decodeIfPresent([McExpiringPermissionDTO].self, forKey: .expiring) ?? []
        history = try c.decodeIfPresent([McPermissionHistoryEntryDTO].self, forKey: .history) ?? []
    }
}

public struct McPermissionInsightsResponse: Codable, Equatable, Sendable {
    public let accounts: [McPermissionInsightAccountDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accounts = try c.decodeIfPresent([McPermissionInsightAccountDTO].self, forKey: .accounts) ?? []
    }
}

// MARK: - Tickets (/api/v1/tickets*, /ticket-options, /mc-players, /media)

public enum McTicketLabels {
    public static func typeLabel(_ raw: String) -> String {
        switch raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "report": "举报"
        case "appeal": "申诉"
        case "feedback": "反馈"
        default: raw.isEmpty ? "工单" : raw
        }
    }

    public static func relationLabel(_ raw: String?) -> String {
        switch raw?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "created": "我发起的"
        case "participated": "我参与的"
        case "viewed": "仅可查看"
        default: "工单"
        }
    }
}

public struct McTicketTargetDTO: Codable, Equatable, Sendable {
    public let mcUsername: String?
    public let mcUUID: String?

    enum CodingKeys: String, CodingKey {
        case mcUsername = "mc_username"
        case mcUUID = "mc_uuid"
    }
}

public struct McTicketActorDTO: Codable, Equatable, Sendable {
    public let id: String?
    public let displayName: String?

    enum CodingKeys: String, CodingKey {
        case id
        case displayName = "display_name"
    }
}

public struct McTicketAccessRule: Codable, Equatable, Sendable {
    public var groupCode: String
    public var scope: String?
    public var groupCodes: [String]?
    public var targetGroupEnabled: Bool

    enum CodingKeys: String, CodingKey {
        case groupCode = "group_code"
        case scope
        case groupCodes = "group_codes"
        case targetGroupEnabled = "target_group_enabled"
    }

    public init(groupCode: String = "mc.admin", targetGroupEnabled: Bool = true) {
        self.groupCode = groupCode
        self.targetGroupEnabled = targetGroupEnabled
    }
}

public struct McTicketAccessPolicy: Codable, Equatable, Sendable {
    public var view: McTicketAccessRule
    public var participate: McTicketAccessRule
    public var manage: McTicketAccessRule

    public init(
        view: McTicketAccessRule = McTicketAccessRule(groupCode: "mc.admin", targetGroupEnabled: true),
        participate: McTicketAccessRule = McTicketAccessRule(groupCode: "mc.admin", targetGroupEnabled: true),
        manage: McTicketAccessRule = McTicketAccessRule(groupCode: "mc.admin", targetGroupEnabled: false)
    ) {
        self.view = view
        self.participate = participate
        self.manage = manage
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        view = try c.decodeIfPresent(McTicketAccessRule.self, forKey: .view) ?? McTicketAccessRule(groupCode: "mc.admin", targetGroupEnabled: true)
        participate = try c.decodeIfPresent(McTicketAccessRule.self, forKey: .participate) ?? McTicketAccessRule(groupCode: "mc.admin", targetGroupEnabled: true)
        manage = try c.decodeIfPresent(McTicketAccessRule.self, forKey: .manage) ?? McTicketAccessRule(groupCode: "mc.admin", targetGroupEnabled: false)
    }
}

public struct McTicketSummaryDTO: Codable, Equatable, Identifiable, Sendable {
    public let v1ID: String
    public let title: String
    public let type: String
    public let status: String
    public let relation: String?
    public let serverScope: String
    public let serverIDRaw: String?
    public let serverName: String?
    public let targets: [McTicketTargetDTO]
    public let lastMessageAt: String?
    public let createdAt: String?
    public let updatedAt: String?
    public let canView: Bool
    public let canReply: Bool
    public let canManage: Bool
    public let etag: String

    public var id: Int { V1ID.parseNumeric(v1ID) ?? 0 }
    public var numericServerID: Int? { V1ID.parseNumeric(serverIDRaw) }
    public var isClosed: Bool { status.caseInsensitiveCompare("closed") == .orderedSame }
    public var statusLabel: String { isClosed ? "已结单" : "处理中" }
    public var typeLabel: String { McTicketLabels.typeLabel(type) }

    public let creator: McTicketActorDTO?
    public let pendingReply: Bool?
    public let lastMessagePreview: String?

    enum CodingKeys: String, CodingKey {
        case creator
        case pendingReply = "pending_reply"
        case lastMessagePreview = "last_message_preview"
        case v1ID = "id"
        case title
        case type = "ticket_type"
        case status = "ticket_status"
        case relation
        case serverScope = "server_scope"
        case serverIDRaw = "server_id"
        case serverName = "server_name"
        case targets
        case lastMessageAt = "last_message_at"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case canView = "can_view"
        case canReply = "can_reply"
        case canManage = "can_manage"
        case etag
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        creator = try c.decodeIfPresent(McTicketActorDTO.self, forKey: .creator)
        pendingReply = try c.decodeIfPresent(Bool.self, forKey: .pendingReply)
        lastMessagePreview = try c.decodeIfPresent(String.self, forKey: .lastMessagePreview)
        v1ID = try c.decodeIfPresent(String.self, forKey: .v1ID) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? ""
        relation = try c.decodeIfPresent(String.self, forKey: .relation)
        serverScope = try c.decodeIfPresent(String.self, forKey: .serverScope) ?? "all"
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw)
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        targets = try c.decodeIfPresent([McTicketTargetDTO].self, forKey: .targets) ?? []
        lastMessageAt = try c.decodeIfPresent(String.self, forKey: .lastMessageAt)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        canView = try c.decodeIfPresent(Bool.self, forKey: .canView) ?? true
        canReply = try c.decodeIfPresent(Bool.self, forKey: .canReply) ?? false
        canManage = try c.decodeIfPresent(Bool.self, forKey: .canManage) ?? false
        etag = try c.decodeIfPresent(String.self, forKey: .etag) ?? ""
    }
}

public struct McTicketListResponse: Codable, Equatable, Sendable {
    public let data: [McTicketSummaryDTO]
    public let pagination: CorePaginationDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McTicketSummaryDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
    }
}

public struct McTicketAttachmentDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let url: String?
    public let sizeBytes: Int64
    public let contentType: String?
    public let auditStatus: String?
    public let appealStatus: String?

    enum CodingKeys: String, CodingKey {
        case id, url
        case sizeBytes = "size_bytes"
        case contentType = "content_type"
        case auditStatus = "audit_status"
        case appealStatus = "appeal_status"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url)
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes) ?? 0
        contentType = try c.decodeIfPresent(String.self, forKey: .contentType)
        auditStatus = try c.decodeIfPresent(String.self, forKey: .auditStatus)
        appealStatus = try c.decodeIfPresent(String.self, forKey: .appealStatus)
    }
}

public struct McTicketMessageDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let authorType: String
    public let author: McTicketActorDTO?
    public let kind: String
    public let content: String
    public let attachments: [McTicketAttachmentDTO]
    public let createdAt: String?

    public var authorName: String {
        if let name = author?.displayName, !name.isEmpty { return name }
        return isAdmin ? "管理员" : "用户"
    }
    public var isAdmin: Bool { authorType.caseInsensitiveCompare("admin") == .orderedSame }
    public var isInitial: Bool { kind.caseInsensitiveCompare("initial") == .orderedSame }

    public let isMine: Bool?
    public let authorRole: String?
    public let editCount: Int?
    public let editedAt: String?

    enum CodingKeys: String, CodingKey {
        case isMine = "is_mine"
        case authorRole = "author_role"
        case editCount = "edit_count"
        case editedAt = "edited_at"
        case id
        case authorType = "author_type"
        case author, kind, content, attachments
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        isMine = try c.decodeIfPresent(Bool.self, forKey: .isMine)
        authorRole = try c.decodeIfPresent(String.self, forKey: .authorRole)
        editCount = try c.decodeIfPresent(Int.self, forKey: .editCount)
        editedAt = try c.decodeIfPresent(String.self, forKey: .editedAt)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        authorType = try c.decodeIfPresent(String.self, forKey: .authorType) ?? "user"
        author = try c.decodeIfPresent(McTicketActorDTO.self, forKey: .author)
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "reply"
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        attachments = try c.decodeIfPresent([McTicketAttachmentDTO].self, forKey: .attachments) ?? []
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct McTicketDetailDTO: Codable, Equatable, Identifiable, Sendable {
    public let v1ID: String
    public let title: String
    public let type: String
    public let status: String
    public let relation: String?
    public let serverScope: String
    public let serverIDRaw: String?
    public let serverName: String?
    public let targets: [McTicketTargetDTO]
    public let accessPolicy: McTicketAccessPolicy
    public let canView: Bool
    public let canReply: Bool
    public let canEdit: Bool
    public let canManage: Bool
    public let canClose: Bool
    public let canReopen: Bool
    public let creator: McTicketActorDTO?
    public let closedBy: McTicketActorDTO?
    public let closedAt: String?
    public let messages: [McTicketMessageDTO]
    public let truncatedMessages: Bool
    public let createdAt: String?
    public let updatedAt: String?
    public let etag: String

    public var id: Int { V1ID.parseNumeric(v1ID) ?? 0 }
    public var numericServerID: Int? { V1ID.parseNumeric(serverIDRaw) }
    public var isClosed: Bool { status.caseInsensitiveCompare("closed") == .orderedSame }
    public var statusLabel: String { isClosed ? "已结单" : "处理中" }
    public var typeLabel: String { McTicketLabels.typeLabel(type) }

    public let canManagePolicy: Bool?
    public let canManageAdminPolicy: Bool?
    public let canCreateDisciplineCase: Bool?
    public let caseCode: String?

    enum CodingKeys: String, CodingKey {
        case canManagePolicy = "can_manage_policy"
        case canManageAdminPolicy = "can_manage_admin_policy"
        case canCreateDisciplineCase = "can_create_discipline_case"
        case caseCode = "case_code"
        case v1ID = "id"
        case title
        case type = "ticket_type"
        case status = "ticket_status"
        case relation
        case serverScope = "server_scope"
        case serverIDRaw = "server_id"
        case serverName = "server_name"
        case targets
        case accessPolicy = "access_policy"
        case canView = "can_view"
        case canReply = "can_reply"
        case canEdit = "can_edit"
        case canManage = "can_manage"
        case canClose = "can_close"
        case canReopen = "can_reopen"
        case creator
        case closedBy = "closed_by"
        case closedAt = "closed_at"
        case messages
        case truncatedMessages = "truncated_messages"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case etag
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        canManagePolicy = try c.decodeIfPresent(Bool.self, forKey: .canManagePolicy)
        canManageAdminPolicy = try c.decodeIfPresent(Bool.self, forKey: .canManageAdminPolicy)
        canCreateDisciplineCase = try c.decodeIfPresent(Bool.self, forKey: .canCreateDisciplineCase)
        caseCode = try c.decodeIfPresent(String.self, forKey: .caseCode)
        v1ID = try c.decodeIfPresent(String.self, forKey: .v1ID) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? ""
        relation = try c.decodeIfPresent(String.self, forKey: .relation)
        serverScope = try c.decodeIfPresent(String.self, forKey: .serverScope) ?? "all"
        serverIDRaw = try c.decodeIfPresent(String.self, forKey: .serverIDRaw)
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName)
        targets = try c.decodeIfPresent([McTicketTargetDTO].self, forKey: .targets) ?? []
        accessPolicy = try c.decodeIfPresent(McTicketAccessPolicy.self, forKey: .accessPolicy) ?? McTicketAccessPolicy()
        canView = try c.decodeIfPresent(Bool.self, forKey: .canView) ?? true
        canReply = try c.decodeIfPresent(Bool.self, forKey: .canReply) ?? false
        canEdit = try c.decodeIfPresent(Bool.self, forKey: .canEdit) ?? false
        canManage = try c.decodeIfPresent(Bool.self, forKey: .canManage) ?? false
        canClose = try c.decodeIfPresent(Bool.self, forKey: .canClose) ?? false
        canReopen = try c.decodeIfPresent(Bool.self, forKey: .canReopen) ?? false
        creator = try c.decodeIfPresent(McTicketActorDTO.self, forKey: .creator)
        closedBy = try c.decodeIfPresent(McTicketActorDTO.self, forKey: .closedBy)
        closedAt = try c.decodeIfPresent(String.self, forKey: .closedAt)
        messages = try c.decodeIfPresent([McTicketMessageDTO].self, forKey: .messages) ?? []
        truncatedMessages = try c.decodeIfPresent(Bool.self, forKey: .truncatedMessages) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        etag = try c.decodeIfPresent(String.self, forKey: .etag) ?? ""
    }
}

public struct McTicketServerOptionDTO: Codable, Equatable, Identifiable, Sendable {
    public let v1ID: String
    public let name: String
    public let sortOrder: Int

    public var id: Int { V1ID.parseNumeric(v1ID) ?? 0 }

    enum CodingKeys: String, CodingKey {
        case v1ID = "id"
        case name
        case sortOrder = "sort_order"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        v1ID = try c.decodeIfPresent(String.self, forKey: .v1ID) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
    }
}

public struct McTicketAccessGroupDTO: Codable, Equatable, Sendable {
    public let code: String
    public let name: String
}

public struct McTicketLimitsDTO: Codable, Equatable, Sendable {
    public let titleMaxLength: Int
    public let contentMaxLength: Int
    public let targetsMaxCount: Int
    public let playerQueryMaxLength: Int
    public let attachmentMaxBytes: Int64
    public let attachmentMaxCount: Int

    enum CodingKeys: String, CodingKey {
        case titleMaxLength = "title_max_length"
        case contentMaxLength = "content_max_length"
        case targetsMaxCount = "targets_max_count"
        case playerQueryMaxLength = "player_query_max_length"
        case attachmentMaxBytes = "attachment_max_bytes"
        case attachmentMaxCount = "attachment_max_count"
    }

    public init(
        titleMaxLength: Int = 120,
        contentMaxLength: Int = 10_000,
        targetsMaxCount: Int = 20,
        playerQueryMaxLength: Int = 32,
        attachmentMaxBytes: Int64 = 10_485_760,
        attachmentMaxCount: Int = 6
    ) {
        self.titleMaxLength = titleMaxLength
        self.contentMaxLength = contentMaxLength
        self.targetsMaxCount = targetsMaxCount
        self.playerQueryMaxLength = playerQueryMaxLength
        self.attachmentMaxBytes = attachmentMaxBytes
        self.attachmentMaxCount = attachmentMaxCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        titleMaxLength = try c.decodeIfPresent(Int.self, forKey: .titleMaxLength) ?? 120
        contentMaxLength = try c.decodeIfPresent(Int.self, forKey: .contentMaxLength) ?? 10_000
        targetsMaxCount = try c.decodeIfPresent(Int.self, forKey: .targetsMaxCount) ?? 20
        playerQueryMaxLength = try c.decodeIfPresent(Int.self, forKey: .playerQueryMaxLength) ?? 32
        attachmentMaxBytes = try c.decodeIfPresent(Int64.self, forKey: .attachmentMaxBytes) ?? 10_485_760
        attachmentMaxCount = try c.decodeIfPresent(Int.self, forKey: .attachmentMaxCount) ?? 6
    }
}

public struct McTicketOptionsResponse: Codable, Equatable, Sendable {
    public let servers: [McTicketServerOptionDTO]
    public let ticketTypes: [String]
    public let serverScopes: [String]
    public let accessGroups: [McTicketAccessGroupDTO]
    public let accessActions: [String]
    public let limits: McTicketLimitsDTO

    enum CodingKeys: String, CodingKey {
        case servers
        case ticketTypes = "ticket_types"
        case serverScopes = "server_scopes"
        case accessGroups = "access_groups"
        case accessActions = "access_actions"
        case limits
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        servers = try c.decodeIfPresent([McTicketServerOptionDTO].self, forKey: .servers) ?? []
        ticketTypes = try c.decodeIfPresent([String].self, forKey: .ticketTypes) ?? []
        serverScopes = try c.decodeIfPresent([String].self, forKey: .serverScopes) ?? []
        accessGroups = try c.decodeIfPresent([McTicketAccessGroupDTO].self, forKey: .accessGroups) ?? []
        accessActions = try c.decodeIfPresent([String].self, forKey: .accessActions) ?? []
        limits = try c.decodeIfPresent(McTicketLimitsDTO.self, forKey: .limits) ?? McTicketLimitsDTO()
    }
}

public struct McTicketPlayerOption: Codable, Equatable, Identifiable, Sendable {
    public let username: String
    public let uuid: String?

    public var id: String { username }

    enum CodingKeys: String, CodingKey {
        case username = "mc_username"
        case uuid = "mc_uuid"
    }
}

public struct McTicketPlayersResponse: Codable, Equatable, Sendable {
    public let data: [McTicketPlayerOption]
    public let pagination: CorePaginationDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McTicketPlayerOption].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
    }
}

public struct McUploadedMediaDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let url: String?
    public let sizeBytes: Int64
    public let contentType: String?
    public let expiresAt: String?

    enum CodingKeys: String, CodingKey {
        case id, url
        case sizeBytes = "size_bytes"
        case contentType = "content_type"
        case expiresAt = "expires_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url)
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes) ?? 0
        contentType = try c.decodeIfPresent(String.self, forKey: .contentType)
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
    }
}

public struct McCreateTicketPayload: Codable, Equatable, Sendable {
    public let title: String
    public let content: String
    public let ticketType: String
    public let serverScope: String
    public let serverID: String?
    public let targets: [String]
    public let attachmentIDs: [String]
    public let accessPolicy: McTicketAccessPolicy?

    enum CodingKeys: String, CodingKey {
        case title, content
        case ticketType = "ticket_type"
        case serverScope = "server_scope"
        case serverID = "server_id"
        case targets
        case attachmentIDs = "attachment_ids"
        case accessPolicy = "access_policy"
    }

    public init(
        title: String,
        content: String,
        ticketType: String,
        serverScope: String = "all",
        serverID: String? = nil,
        targets: [String] = [],
        attachmentIDs: [String] = [],
        accessPolicy: McTicketAccessPolicy? = nil
    ) {
        self.title = title
        self.content = content
        self.ticketType = ticketType
        self.serverScope = serverScope
        self.serverID = serverID
        self.targets = targets
        self.attachmentIDs = attachmentIDs
        self.accessPolicy = accessPolicy
    }
}

public struct McUpdateTicketPayload: Codable, Equatable, Sendable {
    public let title: String?
    public let ticketType: String?
    public let targets: [String]?
    public let accessPolicy: McTicketAccessPolicy?

    enum CodingKeys: String, CodingKey {
        case title
        case ticketType = "ticket_type"
        case targets
        case accessPolicy = "access_policy"
    }
}

public struct McTicketDraft: Codable, Equatable, Sendable {
    // Optional for drafts persisted before revisions and attachments were tracked.
    public var accessPolicy: McTicketAccessPolicy?
    public var draftID: UUID? = UUID()
    public var revision: UUID? = UUID()
    public var attachments: [McUploadedMediaDTO]?
    public var title: String
    public var content: String
    public var type: String
    public var serverScope: String
    public var serverID: String?
    public var targets: [String]
    public var savedAtMs: Int64

    public init(
        title: String = "",
        content: String = "",
        type: String = "feedback",
        serverScope: String = "all",
        serverID: String? = nil,
        targets: [String] = [],
        savedAtMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.title = title
        self.content = content
        self.type = type
        self.serverScope = serverScope
        self.serverID = serverID
        self.targets = targets
        self.savedAtMs = savedAtMs
    }
}

// MARK: - Admin Pocket Console (/api/v1/mc/admin/*)

public struct McAdminTicketOverviewByServerDTO: Codable, Equatable, Identifiable, Sendable {
    public let serverID: String?
    public let serverName: String
    public let openCount: Int
    public let totalCount: Int

    public var id: String { serverID ?? serverName }

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case serverName = "server_name"
        case openCount = "open_count"
        case totalCount = "total_count"
    }
}

public struct McAdminTicketOverviewResponse: Codable, Equatable, Sendable {
    public let role: String?
    public let openCount: Int
    public let closedCount: Int
    public let totalCount: Int
    public let unassignedCount: Int
    public let byType: [String: Int]
    public let byServer: [McAdminTicketOverviewByServerDTO]

    public let pendingReplyCount: Int?
    public let visibilityLabel: String?

    enum CodingKeys: String, CodingKey {
        case pendingReplyCount = "pending_reply_count"
        case visibilityLabel = "visibility_label"
        case role
        case openCount = "open_count"
        case closedCount = "closed_count"
        case totalCount = "total_count"
        case unassignedCount = "unassigned_count"
        case byType = "by_type"
        case byServer = "by_server"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        pendingReplyCount = try c.decodeIfPresent(Int.self, forKey: .pendingReplyCount)
        visibilityLabel = try c.decodeIfPresent(String.self, forKey: .visibilityLabel)
        role = try c.decodeIfPresent(String.self, forKey: .role)
        openCount = try c.decodeIfPresent(Int.self, forKey: .openCount) ?? 0
        closedCount = try c.decodeIfPresent(Int.self, forKey: .closedCount) ?? 0
        totalCount = try c.decodeIfPresent(Int.self, forKey: .totalCount) ?? 0
        unassignedCount = try c.decodeIfPresent(Int.self, forKey: .unassignedCount) ?? 0
        byType = try c.decodeIfPresent([String: Int].self, forKey: .byType) ?? [:]
        byServer = try c.decodeIfPresent([McAdminTicketOverviewByServerDTO].self, forKey: .byServer) ?? []
    }
}

public struct McAdminPlayerResultDTO: Codable, Equatable, Identifiable, Sendable {
    public let kind: String
    public let mcUsername: String?
    public let mcUUID: String?
    public let userID: String?
    public let igngID: Int?
    public let displayName: String?
    public let isPublic: Bool?
    public let hasBoundMc: Bool
    public let lastLoginAt: String?
    public let medalCount: Int
    public let playTimeSeconds: Int64
    public let playTimeFormatted: String
    public let blocksMined: Int64
    public let mobKills: Int64

    public var id: String { "\(kind):\(userID ?? ""):\(mcUsername ?? "")" }

    enum CodingKeys: String, CodingKey {
        case kind
        case mcUsername = "mc_username"
        case mcUUID = "mc_uuid"
        case userID = "user_id"
        case igngID = "numeric_user_id"
        case displayName = "display_name"
        case isPublic = "is_public"
        case hasBoundMc = "has_bound_mc"
        case lastLoginAt = "last_login_at"
        case medalCount = "medal_count"
        case playTimeSeconds = "play_time_seconds"
        case playTimeFormatted = "play_time_formatted"
        case blocksMined = "blocks_mined"
        case mobKills = "mob_kills"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        mcUsername = try c.decodeIfPresent(String.self, forKey: .mcUsername)
        mcUUID = try c.decodeIfPresent(String.self, forKey: .mcUUID)
        userID = try c.decodeIfPresent(String.self, forKey: .userID)
        igngID = try c.decodeIfPresent(Int.self, forKey: .igngID)
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName)
        isPublic = try c.decodeIfPresent(Bool.self, forKey: .isPublic)
        hasBoundMc = try c.decodeIfPresent(Bool.self, forKey: .hasBoundMc) ?? false
        lastLoginAt = try c.decodeIfPresent(String.self, forKey: .lastLoginAt)
        medalCount = try c.decodeIfPresent(Int.self, forKey: .medalCount) ?? 0
        playTimeSeconds = try c.decodeIfPresent(Int64.self, forKey: .playTimeSeconds) ?? 0
        playTimeFormatted = try c.decodeIfPresent(String.self, forKey: .playTimeFormatted) ?? ""
        blocksMined = try c.decodeIfPresent(Int64.self, forKey: .blocksMined) ?? 0
        mobKills = try c.decodeIfPresent(Int64.self, forKey: .mobKills) ?? 0
    }
}

public struct McAdminPlayerSearchResponse: Codable, Equatable, Sendable {
    public let role: String?
    public let total: Int
    public let results: [McAdminPlayerResultDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        role = try c.decodeIfPresent(String.self, forKey: .role)
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
        results = try c.decodeIfPresent([McAdminPlayerResultDTO].self, forKey: .results) ?? []
    }
}

public struct McAdminPunishmentDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: Int
    public let type: String?
    public let playerName: String?
    public let playerUUID: String?
    public let adminName: String?
    public let reason: String?
    public let isActive: Bool
    public let isPermanent: Bool
    public let serverOrigin: String?
    public let startedAt: String?
    public let expiresAt: String?

    public let removedBy: String?
    public let removedAt: String?
    public let durationLabel: String?

    enum CodingKeys: String, CodingKey {
        case removedBy = "removed_by"
        case removedAt = "removed_at"
        case durationLabel = "duration_label"
        case id, type
        case playerName = "player_name"
        case playerUUID = "player_uuid"
        case adminName = "admin_name"
        case reason
        case isActive = "is_active"
        case isPermanent = "is_permanent"
        case serverOrigin = "server_origin"
        case startedAt = "started_at"
        case expiresAt = "expires_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        removedBy = try c.decodeIfPresent(String.self, forKey: .removedBy)
        removedAt = try c.decodeIfPresent(String.self, forKey: .removedAt)
        durationLabel = try c.decodeIfPresent(String.self, forKey: .durationLabel)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type)
        playerName = try c.decodeIfPresent(String.self, forKey: .playerName)
        playerUUID = try c.decodeIfPresent(String.self, forKey: .playerUUID)
        adminName = try c.decodeIfPresent(String.self, forKey: .adminName)
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        isActive = try c.decodeIfPresent(Bool.self, forKey: .isActive) ?? false
        isPermanent = try c.decodeIfPresent(Bool.self, forKey: .isPermanent) ?? false
        serverOrigin = try c.decodeIfPresent(String.self, forKey: .serverOrigin)
        startedAt = try c.decodeIfPresent(String.self, forKey: .startedAt)
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
    }
}

public struct McAdminPunishmentsResponse: Codable, Equatable, Sendable {
    public let data: [McAdminPunishmentDTO]
    public let pagination: CorePaginationDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([McAdminPunishmentDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
    }
}

public struct McHistorianServerRefDTO: Codable, Equatable, Sendable {
    public let serverID: String
    public let serverName: String

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case serverName = "server_name"
    }
}

public struct McHistorianItemDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let serverID: String
    public let periodKind: String
    public let periodStart: String
    public let title: String?
    public let status: String?
    public let latestRunID: String?
    public let error: String?
    public let latestCreatedAt: String?

    enum CodingKeys: String, CodingKey {
        case id = "report_id"
        case serverID = "server_id"
        case periodKind = "period_type"
        case periodStart = "period_start"
        case title, status
        case latestRunID = "latest_run_id"
        case error
        case latestCreatedAt = "latest_created_at"
    }
}

public struct McHistorianListResponse: Codable, Equatable, Sendable {
    public let role: String?
    public let servers: [McHistorianServerRefDTO]
    public let items: [McHistorianItemDTO]
    public let nextCursor: String?

    enum CodingKeys: String, CodingKey {
        case role, servers, items
        case nextCursor = "next_cursor"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        role = try c.decodeIfPresent(String.self, forKey: .role)
        servers = try c.decodeIfPresent([McHistorianServerRefDTO].self, forKey: .servers) ?? []
        items = try c.decodeIfPresent([McHistorianItemDTO].self, forKey: .items) ?? []
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor)
    }
}

public struct McHistorianObservationDTO: Codable, Equatable, Identifiable, Sendable {
    public let title: String?
    public let category: String?
    public let detail: String?
    public let summary: String?

    public var id: String { "\(category ?? ""):\(title ?? ""):\(summary ?? "")" }
}

public struct McHistorianRunDTO: Codable, Equatable, Sendable {
    public let runID: String
    public let status: String?
    public let phase: String?
    public let markdown: String?
    public let summary: String?
    public let observations: [McHistorianObservationDTO]
    public let error: String?
    public let createdAt: String?
    public let endedAt: String?

    enum CodingKeys: String, CodingKey {
        case runID = "run_id"
        case status, phase, markdown, summary, observations, error
        case createdAt = "created_at"
        case endedAt = "ended_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        runID = try c.decodeIfPresent(String.self, forKey: .runID) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status)
        phase = try c.decodeIfPresent(String.self, forKey: .phase)
        markdown = try c.decodeIfPresent(String.self, forKey: .markdown)
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        observations = try c.decodeIfPresent([McHistorianObservationDTO].self, forKey: .observations) ?? []
        error = try c.decodeIfPresent(String.self, forKey: .error)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        endedAt = try c.decodeIfPresent(String.self, forKey: .endedAt)
    }
}

public struct McHistorianReportMetaDTO: Codable, Equatable, Sendable {
    public let id: String
    public let serverID: String
    public let periodKind: String
    public let periodStart: String
    public let title: String?
    public let currentRunID: String?

    enum CodingKeys: String, CodingKey {
        case id = "report_id"
        case serverID = "server_id"
        case periodKind = "period_type"
        case periodStart = "period_start"
        case title
        case currentRunID = "current_run_id"
    }
}

public struct McHistorianDetailResponse: Codable, Equatable, Sendable {
    public let report: McHistorianReportMetaDTO?
    public let run: McHistorianRunDTO?
    public let runs: [McHistorianRunDTO]?
}

public struct McAdminNodeStatusBlockDTO: Codable, Equatable, Sendable {
    public let overall: String
    public let liveness: String
    public let performance: String
    public let network: String

    public init(overall: String = "unknown", liveness: String = "unknown", performance: String = "unknown", network: String = "unknown") {
        self.overall = overall
        self.liveness = liveness
        self.performance = performance
        self.network = network
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        overall = try c.decodeIfPresent(String.self, forKey: .overall) ?? "unknown"
        liveness = try c.decodeIfPresent(String.self, forKey: .liveness) ?? "unknown"
        performance = try c.decodeIfPresent(String.self, forKey: .performance) ?? "unknown"
        network = try c.decodeIfPresent(String.self, forKey: .network) ?? "unknown"
    }
}

public struct McAdminNodePerformanceDTO: Codable, Equatable, Sendable {
    public let tps: Double?
    public let mspt: Double?
    public let cpuUsage: Double?
    public let memoryUsageMB: Double?
    public let onlinePlayers: Int?
    public let recordedAt: String?

    enum CodingKeys: String, CodingKey {
        case tps, mspt
        case cpuUsage = "cpu_usage"
        case memoryUsageMB = "memory_usage_mb"
        case onlinePlayers = "online_players"
        case recordedAt = "recorded_at"
    }
}

public struct McAdminNodeLatencyDTO: Codable, Equatable, Sendable {
    public let avgLatencyMs: Double?
    public let packetLossPct: Double?
    public let status: String?
    public let freshness: String?
    public let timestampAt: String?

    enum CodingKeys: String, CodingKey {
        case avgLatencyMs = "avg_latency_ms"
        case packetLossPct = "packet_loss_pct"
        case status, freshness
        case timestampAt = "timestamp_at"
    }
}

public struct McAdminNodeServerDTO: Codable, Equatable, Identifiable, Sendable {
    public let serverID: String
    public let numericServerID: Int
    public let serverName: String
    public let address: String?
    public let status: McAdminNodeStatusBlockDTO
    public let performance: McAdminNodePerformanceDTO?
    public let latency: McAdminNodeLatencyDTO?

    public var id: String { serverID.isEmpty ? String(numericServerID) : serverID }

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case numericServerID = "numeric_server_id"
        case serverName = "server_name"
        case address, status, performance, latency
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID) ?? ""
        numericServerID = try c.decodeIfPresent(Int.self, forKey: .numericServerID) ?? 0
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName) ?? ""
        address = try c.decodeIfPresent(String.self, forKey: .address)
        status = try c.decodeIfPresent(McAdminNodeStatusBlockDTO.self, forKey: .status) ?? McAdminNodeStatusBlockDTO()
        performance = try c.decodeIfPresent(McAdminNodePerformanceDTO.self, forKey: .performance)
        latency = try c.decodeIfPresent(McAdminNodeLatencyDTO.self, forKey: .latency)
    }
}

public struct McAdminCurrentNodesResponse: Codable, Equatable, Sendable {
    public let role: String?
    public let generatedAt: String?
    public let collector: McCollectorStatusDTO?
    public let servers: [McAdminNodeServerDTO]

    enum CodingKeys: String, CodingKey {
        case role
        case generatedAt = "generated_at"
        case collector, servers
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        role = try c.decodeIfPresent(String.self, forKey: .role)
        generatedAt = try c.decodeIfPresent(String.self, forKey: .generatedAt)
        collector = try c.decodeIfPresent(McCollectorStatusDTO.self, forKey: .collector)
        servers = try c.decodeIfPresent([McAdminNodeServerDTO].self, forKey: .servers) ?? []
    }
}

public struct McTrafficTotalsDTO: Codable, Equatable, Sendable {
    public let tx: Int64
    public let rx: Int64
    public let total: Int64

    enum CodingKeys: String, CodingKey {
        case tx = "tx_bytes"
        case rx = "rx_bytes"
        case total = "total_bytes"
    }

    public init(tx: Int64 = 0, rx: Int64 = 0, total: Int64 = 0) {
        self.tx = tx
        self.rx = rx
        self.total = total
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        tx = try c.decodeIfPresent(Int64.self, forKey: .tx) ?? 0
        rx = try c.decodeIfPresent(Int64.self, forKey: .rx) ?? 0
        total = try c.decodeIfPresent(Int64.self, forKey: .total) ?? 0
    }
}

public struct McTrafficIpDTO: Codable, Equatable, Identifiable, Sendable {
    public let ip: String
    public let tx: Int64
    public let rx: Int64
    public let total: Int64

    public var id: String { ip }

    enum CodingKeys: String, CodingKey {
        case ip
        case tx = "tx_bytes"
        case rx = "rx_bytes"
        case total = "total_bytes"
    }
}

public struct McTrafficAdminResponse: Codable, Equatable, Sendable {
    public let role: String?
    public let bucketSeconds: Int
    public let startAt: String?
    public let endAt: String?
    public let source: String
    public let sourceLabel: String?
    public let totals: McTrafficTotalsDTO
    public let topIPs: [McTrafficIpDTO]

    public let series: [String: [McTrafficBucket]]?
    public let searched: McTrafficIpDTO?

    enum CodingKeys: String, CodingKey {
        case series
        case searched
        case role
        case bucketSeconds = "bucket_seconds"
        case startAt = "start_at"
        case endAt = "end_at"
        case source
        case sourceLabel = "source_label"
        case totals
        case topIPs = "top_ips"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        series = try c.decodeIfPresent([String: [McTrafficBucket]].self, forKey: .series)
        searched = try c.decodeIfPresent(McTrafficIpDTO.self, forKey: .searched)
        role = try c.decodeIfPresent(String.self, forKey: .role)
        bucketSeconds = try c.decodeIfPresent(Int.self, forKey: .bucketSeconds) ?? 0
        startAt = try c.decodeIfPresent(String.self, forKey: .startAt)
        endAt = try c.decodeIfPresent(String.self, forKey: .endAt)
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? "backend"
        sourceLabel = try c.decodeIfPresent(String.self, forKey: .sourceLabel)
        totals = try c.decodeIfPresent(McTrafficTotalsDTO.self, forKey: .totals) ?? McTrafficTotalsDTO()
        topIPs = try c.decodeIfPresent([McTrafficIpDTO].self, forKey: .topIPs) ?? []
    }
}
