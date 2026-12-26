import Foundation

/// Unified multi-account OAuth 2.1 session model matching Android `SavedAccount`.
public struct SavedAccount: Codable, Equatable, Identifiable, Sendable {
    public let userID: Int64
    public var username: String
    public var nickname: String
    public var email: String?
    public var avatarURL: String?
    public var accessToken: String
    public var refreshToken: String?
    public var accessExpiresAtEpochSec: Int64
    public var refreshExpiresAtEpochSec: Int64
    public var sessionID: String
    public var grantedScope: String
    public var expiresAt: String?
    public var refreshExpiresAt: String?
    public var deviceName: String?
    public var adminRoleWire: String?

    public var id: Int64 { userID }
    public var publicUserID: String { "usr_\(userID)" }
    public var displayName: String {
        let trimmed = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? username : trimmed
    }

    public init(
        userID: Int64,
        username: String,
        nickname: String = "",
        email: String? = nil,
        avatarURL: String? = nil,
        accessToken: String,
        refreshToken: String? = nil,
        accessExpiresAtEpochSec: Int64 = 0,
        refreshExpiresAtEpochSec: Int64 = 0,
        sessionID: String = "",
        grantedScope: String = "",
        expiresAt: String? = nil,
        refreshExpiresAt: String? = nil,
        deviceName: String? = nil,
        adminRoleWire: String? = nil
    ) {
        self.userID = userID
        self.username = username
        self.nickname = nickname
        self.email = email
        self.avatarURL = avatarURL
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.accessExpiresAtEpochSec = accessExpiresAtEpochSec
        self.refreshExpiresAtEpochSec = refreshExpiresAtEpochSec
        self.sessionID = sessionID
        self.grantedScope = grantedScope
        self.expiresAt = expiresAt
        self.refreshExpiresAt = refreshExpiresAt
        self.deviceName = deviceName
        self.adminRoleWire = adminRoleWire
    }

    public func isAccessTokenExpiringSoon(nowEpochSec: Int64 = Int64(Date().timeIntervalSince1970), leewaySec: Int64 = 90) -> Bool {
        guard let exp = resolvedAccessExpiresAtEpochSec() else { return false }
        return exp <= nowEpochSec + leewaySec
    }

    public func isRefreshExpired(nowEpochSec: Int64 = Int64(Date().timeIntervalSince1970)) -> Bool {
        guard let exp = resolvedRefreshExpiresAtEpochSec() else { return false }
        return exp <= nowEpochSec
    }

    private func resolvedAccessExpiresAtEpochSec() -> Int64? {
        if accessExpiresAtEpochSec > 0 { return accessExpiresAtEpochSec }
        return IgngFormatters.parseDate(expiresAt).map { Int64($0.timeIntervalSince1970) }
    }

    private func resolvedRefreshExpiresAtEpochSec() -> Int64? {
        if refreshExpiresAtEpochSec > 0 { return refreshExpiresAtEpochSec }
        return IgngFormatters.parseDate(refreshExpiresAt).map { Int64($0.timeIntervalSince1970) }
    }
}

public enum SessionAuthStatus: String, Equatable, Sendable {
    case signedOut
    case active
    case expired
    case legacyUpgradeRequired

    public var requiresReauth: Bool {
        self == .expired || self == .legacyUpgradeRequired
    }
}

public struct OAuthPendingRequest: Codable, Equatable, Sendable {
    public let state: String
    public let codeVerifier: String
    public let createdAtEpochSec: Int64
    public let forceSwitchAccount: Bool

    public init(
        state: String,
        codeVerifier: String,
        createdAtEpochSec: Int64 = Int64(Date().timeIntervalSince1970),
        forceSwitchAccount: Bool = false
    ) {
        self.state = state
        self.codeVerifier = codeVerifier
        self.createdAtEpochSec = createdAtEpochSec
        self.forceSwitchAccount = forceSwitchAccount
    }

    public static let lifetime: Int64 = 300

    public func isExpired(nowEpochSec: Int64 = Int64(Date().timeIntervalSince1970), ttlSec: Int64 = Self.lifetime) -> Bool {
        let age = nowEpochSec.subtractingReportingOverflow(createdAtEpochSec)
        return age.overflow || age.partialValue < 0 || age.partialValue >= ttlSec
    }
}

// MARK: - Unified Client API v1 Pagination & Account DTOs

public struct CorePaginationDTO: Codable, Equatable, Sendable {
    public let page: Int
    public let pageSize: Int
    public let total: Int
    public let totalPages: Int

    enum CodingKeys: String, CodingKey {
        case page
        case pageSize = "page_size"
        case total
        case totalPages = "total_pages"
    }

    public init(page: Int = 1, pageSize: Int = 20, total: Int = 0, totalPages: Int = 1) {
        self.page = page
        self.pageSize = pageSize
        self.total = total
        self.totalPages = totalPages
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        page = try c.decodeIfPresent(Int.self, forKey: .page) ?? 1
        pageSize = try c.decodeIfPresent(Int.self, forKey: .pageSize) ?? 20
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
        totalPages = try c.decodeIfPresent(Int.self, forKey: .totalPages) ?? 1
    }
}

public struct CorePaginatedResponseDTO<T: Codable & Sendable>: Codable, Sendable {
    public let data: [T]
    public let pagination: CorePaginationDTO

    public init(data: [T] = [], pagination: CorePaginationDTO = CorePaginationDTO()) {
        self.data = data
        self.pagination = pagination
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([T].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(CorePaginationDTO.self, forKey: .pagination) ?? CorePaginationDTO()
    }
}

public struct CoreListWrapperDTO<T: Codable & Sendable>: Codable, Sendable {
    public let data: [T]

    public init(data: [T] = []) {
        self.data = data
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([T].self, forKey: .data) ?? []
    }
}

public struct CoreDailyLoginDTO: Codable, Equatable, Sendable {
    public let awarded: Bool
    public let exp: Int?
    public let baseExp: Int?
    public let multiplier: Double
    public let level: Int?
    public let period: String

    enum CodingKeys: String, CodingKey {
        case awarded, exp, multiplier, level, period
        case baseExp = "base_exp"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        awarded = try c.decodeIfPresent(Bool.self, forKey: .awarded) ?? false
        exp = try c.decodeIfPresent(Int.self, forKey: .exp)
        baseExp = try c.decodeIfPresent(Int.self, forKey: .baseExp)
        multiplier = try c.decodeIfPresent(Double.self, forKey: .multiplier) ?? 1.0
        level = try c.decodeIfPresent(Int.self, forKey: .level)
        period = try c.decodeIfPresent(String.self, forKey: .period) ?? ""
    }
}

public struct CoreUserMeDTO: Codable, Equatable, Sendable {
    public let id: String
    public let username: String
    public let nickname: String?
    public let email: String?
    public let status: String
    public let avatarMediaID: String?
    public let avatarURL: String?
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id, username, nickname, email, status
        case avatarMediaID = "avatar_media_id"
        case avatarURL = "avatar_url"
        case createdAt = "created_at"
    }

    public init(
        id: String = "",
        username: String = "",
        nickname: String? = nil,
        email: String? = nil,
        status: String = "normal",
        avatarMediaID: String? = nil,
        avatarURL: String? = nil,
        createdAt: String? = nil
    ) {
        self.id = id
        self.username = username
        self.nickname = nickname
        self.email = email
        self.status = status
        self.avatarMediaID = avatarMediaID
        self.avatarURL = avatarURL
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname)
        email = try c.decodeIfPresent(String.self, forKey: .email)
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "normal"
        avatarMediaID = try c.decodeIfPresent(String.self, forKey: .avatarMediaID)
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct CoreAvatarUploadResponseDTO: Codable, Equatable, Sendable {
    public let avatarMediaID: String
    public let avatarURL: String

    enum CodingKeys: String, CodingKey {
        case avatarMediaID = "avatar_media_id"
        case avatarURL = "avatar_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        avatarMediaID = try c.decodeIfPresent(String.self, forKey: .avatarMediaID) ?? ""
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL) ?? ""
    }
}

public struct CoreDeviceSessionDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let sessionID: String
    public let deviceName: String
    public let clientLabel: String?
    public let ipAddress: String?
    public let isCurrent: Bool
    public let createdAt: String?
    public let lastActiveAt: String?
    public let expiresAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case sessionID = "session_id"
        case deviceName = "device_name"
        case clientLabel = "client_label"
        case ipAddress = "ip_address"
        case isCurrent = "is_current"
        case createdAt = "created_at"
        case lastActiveAt = "last_active_at"
        case expiresAt = "expires_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        sessionID = try c.decodeIfPresent(String.self, forKey: .sessionID) ?? ""
        deviceName = try c.decodeIfPresent(String.self, forKey: .deviceName) ?? ""
        clientLabel = try c.decodeIfPresent(String.self, forKey: .clientLabel)
        ipAddress = try c.decodeIfPresent(String.self, forKey: .ipAddress)
        isCurrent = try c.decodeIfPresent(Bool.self, forKey: .isCurrent) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        lastActiveAt = try c.decodeIfPresent(String.self, forKey: .lastActiveAt)
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
    }
}

public struct CoreUpdateProfileMeRequest: Codable, Equatable, Sendable {
    public let username: String
    public init(username: String) { self.username = username }
}

public struct CoreRenameDeviceRequest: Codable, Equatable, Sendable {
    public let deviceName: String
    enum CodingKeys: String, CodingKey { case deviceName = "device_name" }
    public init(deviceName: String) { self.deviceName = deviceName }
}

public struct CryptoChallenge: Codable, Equatable, Sendable {
    public let nonce: String
    public let alg: String
    public let publicKey: String
    public let publicKeySnake: String
    public let serverTime: Int64?
    public let serverTimeISO: String?
    public let ttlMs: Int64?
    public let ttlMsSnake: Int64?
    public let expiresAt: String?

    enum CodingKeys: String, CodingKey {
        case nonce, alg, publicKey, serverTime, ttlMs
        case publicKeySnake = "public_key"
        case serverTimeISO = "server_time"
        case ttlMsSnake = "ttl_ms"
        case expiresAt = "expires_at"
    }

    public init(
        nonce: String,
        alg: String = "RSA-OAEP-256+A256GCM",
        publicKey: String = "",
        publicKeySnake: String = "",
        serverTime: Int64? = nil,
        serverTimeISO: String? = nil,
        ttlMs: Int64? = nil,
        ttlMsSnake: Int64? = nil,
        expiresAt: String? = nil
    ) {
        self.nonce = nonce
        self.alg = alg
        self.publicKey = publicKey
        self.publicKeySnake = publicKeySnake
        self.serverTime = serverTime
        self.serverTimeISO = serverTimeISO
        self.ttlMs = ttlMs
        self.ttlMsSnake = ttlMsSnake
        self.expiresAt = expiresAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        nonce = try c.decodeIfPresent(String.self, forKey: .nonce) ?? ""
        alg = try c.decodeIfPresent(String.self, forKey: .alg) ?? "RSA-OAEP-256+A256GCM"
        publicKey = try c.decodeIfPresent(String.self, forKey: .publicKey) ?? ""
        publicKeySnake = try c.decodeIfPresent(String.self, forKey: .publicKeySnake) ?? ""
        serverTime = try c.decodeIfPresent(Int64.self, forKey: .serverTime)
        serverTimeISO = try c.decodeIfPresent(String.self, forKey: .serverTimeISO)
        ttlMs = try c.decodeIfPresent(Int64.self, forKey: .ttlMs)
        ttlMsSnake = try c.decodeIfPresent(Int64.self, forKey: .ttlMsSnake)
        expiresAt = try c.decodeIfPresent(String.self, forKey: .expiresAt)
    }

    public var resolvedPublicKey: String {
        publicKey.isEmpty ? publicKeySnake : publicKey
    }

    public var resolvedServerTimeMs: Int64? {
        if let serverTime, serverTime > 0 { return serverTime }
        guard let raw = serverTimeISO?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        if let numeric = Int64(raw), numeric > 0 { return numeric }
        return IgngFormatters.parseDate(raw).map { Int64($0.timeIntervalSince1970 * 1000) }
    }
}

public struct SealedCredential: Codable, Equatable, Sendable {
    public let nonce: String
    public let ts: Int64
    public let ek: String
    public let iv: String
    public let ct: String

    public init(nonce: String, ts: Int64, ek: String, iv: String, ct: String) {
        self.nonce = nonce
        self.ts = ts
        self.ek = ek
        self.iv = iv
        self.ct = ct
    }
}

public struct EmptyResponse: Codable, Equatable, Sendable {
    public init() {}
}
