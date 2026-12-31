import Foundation
import IGNGCore

// MARK: - Dynamic JSON Value (Creator Studio & Extensible Payloads)

public enum InkJSONValue: Codable, Equatable, Sendable {
    case null
    case bool(Bool)
    case int(Int64)
    case double(Double)
    case string(String)
    case array([InkJSONValue])
    case object([String: InkJSONValue])

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let b = try? container.decode(Bool.self) {
            self = .bool(b)
        } else if let i = try? container.decode(Int64.self) {
            self = .int(i)
        } else if let d = try? container.decode(Double.self) {
            self = .double(d)
        } else if let s = try? container.decode(String.self) {
            self = .string(s)
        } else if let arr = try? container.decode([InkJSONValue].self) {
            self = .array(arr)
        } else if let dict = try? container.decode([String: InkJSONValue].self) {
            self = .object(dict)
        } else {
            self = .null
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .null: try container.encodeNil()
        case .bool(let b): try container.encode(b)
        case .int(let i): try container.encode(i)
        case .double(let d): try container.encode(d)
        case .string(let s): try container.encode(s)
        case .array(let arr): try container.encode(arr)
        case .object(let dict): try container.encode(dict)
        }
    }

    public var objectValue: [String: InkJSONValue] {
        if case .object(let dict) = self { return dict }
        return [:]
    }

    public var arrayValue: [InkJSONValue] {
        if case .array(let arr) = self { return arr }
        return []
    }

    public var stringValue: String {
        switch self {
        case .string(let s): return s
        case .int(let i): return String(i)
        case .double(let d): return String(d)
        case .bool(let b): return b ? "true" : "false"
        default: return ""
        }
    }

    public var intValue: Int {
        switch self {
        case .int(let i): return Int(i)
        case .double(let d): return Int(exactly: d.rounded(.towardZero)) ?? 0
        case .string(let s): return Int(s) ?? 0
        default: return 0
        }
    }

    public var boolValue: Bool {
        switch self {
        case .bool(let b): return b
        case .string(let s): return s == "true" || s == "1"
        case .int(let i): return i != 0
        default: return false
        }
    }

    public subscript(key: String) -> InkJSONValue {
        get { objectValue[key] ?? .null }
        set {
            var dict = objectValue
            dict[key] = newValue
            self = .object(dict)
        }
    }
}

public typealias InkJSONObject = [String: InkJSONValue]

public extension Dictionary where Key == String, Value == InkJSONValue {
    func str(_ key: String) -> String { self[key]?.stringValue ?? "" }
    func num(_ key: String) -> Int { self[key]?.intValue ?? 0 }
    func flag(_ key: String) -> Bool { self[key]?.boolValue ?? false }
    func sub(_ key: String) -> InkJSONObject { self[key]?.objectValue ?? [:] }
    func rows(_ key: String) -> [InkJSONObject] {
        (self[key]?.arrayValue ?? []).compactMap { val in
            if case .object(let dict) = val { return dict }
            return nil
        }
    }
    func strings(_ key: String) -> [String] {
        (self[key]?.arrayValue ?? []).compactMap { val in
            let s = val.stringValue
            return s.isEmpty ? nil : s
        }
    }
    func changing(_ updates: [String: InkJSONValue]) -> InkJSONObject {
        var copy = self
        for (k, v) in updates { copy[k] = v }
        return copy
    }
}

// MARK: - Bootstrap & Common Metadata

public struct InkBootstrapURLsDTO: Codable, Equatable, Sendable {
    public var apiBaseURL: String
    public var ssoBaseURL: String
    public var inkWebURL: String
    public var bbsDashURL: String

    enum CodingKeys: String, CodingKey {
        case apiBaseURL = "api_base_url"
        case ssoBaseURL = "sso_base_url"
        case inkWebURL = "ink_web_url"
        case bbsDashURL = "bbs_dash_url"
    }

    public init(
        apiBaseURL: String = InkSiteEndpoints.defaultAPIBaseURL,
        ssoBaseURL: String = InkSiteEndpoints.defaultSSOBaseURL,
        inkWebURL: String = InkSiteEndpoints.defaultInkWebBaseURL,
        bbsDashURL: String = InkSiteEndpoints.defaultBBSDashBaseURL
    ) {
        self.apiBaseURL = apiBaseURL
        self.ssoBaseURL = ssoBaseURL
        self.inkWebURL = inkWebURL
        self.bbsDashURL = bbsDashURL
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiBaseURL = try c.decodeIfPresent(String.self, forKey: .apiBaseURL) ?? InkSiteEndpoints.defaultAPIBaseURL
        ssoBaseURL = try c.decodeIfPresent(String.self, forKey: .ssoBaseURL) ?? InkSiteEndpoints.defaultSSOBaseURL
        inkWebURL = try c.decodeIfPresent(String.self, forKey: .inkWebURL) ?? InkSiteEndpoints.defaultInkWebBaseURL
        bbsDashURL = try c.decodeIfPresent(String.self, forKey: .bbsDashURL) ?? InkSiteEndpoints.defaultBBSDashBaseURL
    }
}

public struct InkReportReasonDTO: Codable, Equatable, Identifiable, Sendable {
    public var code: String
    public var title: String
    public var description: String
    public var severity: Int

    public var id: String { code }

    public init(code: String = "", title: String = "", description: String = "", severity: Int = 0) {
        self.code = code
        self.title = title
        self.description = description
        self.severity = severity
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        severity = try c.decodeIfPresent(Int.self, forKey: .severity) ?? 0
    }
}

public struct InkAppealGroundDTO: Codable, Equatable, Identifiable, Sendable {
    public var code: String
    public var label: String

    public var id: String { code }

    public init(code: String = "", label: String = "") {
        self.code = code
        self.label = label
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
    }
}

public struct InkViewerUserDTO: Codable, Equatable, Sendable {
    public var id: String
    public var numericID: Int
    public var username: String
    public var nickname: String
    public var avatarURL: String?

    enum CodingKeys: String, CodingKey {
        case id, username, nickname
        case numericID = "numeric_id"
        case avatarURL = "avatar_url"
    }

    public var displayName: String {
        let n = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        if !n.isEmpty { return n }
        let u = username.trimmingCharacters(in: .whitespacesAndNewlines)
        return u.isEmpty ? "用户" : u
    }

    public init(id: String = "", numericID: Int = 0, username: String = "", nickname: String = "", avatarURL: String? = nil) {
        self.id = id
        self.numericID = numericID
        self.username = username
        self.nickname = nickname
        self.avatarURL = avatarURL
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericID = try c.decodeIfPresent(Int.self, forKey: .numericID) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? ""
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
    }
}

public struct InkBootstrapViewerDTO: Codable, Equatable, Sendable {
    public var authenticated: Bool
    public var user: InkViewerUserDTO?
    public var followingAuthorsCount: Int
    public var shelfUpdatesCount: Int

    enum CodingKeys: String, CodingKey {
        case authenticated, user
        case followingAuthorsCount = "following_authors_count"
        case shelfUpdatesCount = "shelf_updates_count"
    }

    public init(
        authenticated: Bool = false,
        user: InkViewerUserDTO? = nil,
        followingAuthorsCount: Int = 0,
        shelfUpdatesCount: Int = 0
    ) {
        self.authenticated = authenticated
        self.user = user
        self.followingAuthorsCount = followingAuthorsCount
        self.shelfUpdatesCount = shelfUpdatesCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authenticated = try c.decodeIfPresent(Bool.self, forKey: .authenticated) ?? false
        user = try c.decodeIfPresent(InkViewerUserDTO.self, forKey: .user)
        followingAuthorsCount = try c.decodeIfPresent(Int.self, forKey: .followingAuthorsCount) ?? 0
        shelfUpdatesCount = try c.decodeIfPresent(Int.self, forKey: .shelfUpdatesCount) ?? 0
    }
}

public struct InkBootstrapDTO: Codable, Equatable, Sendable {
    public var apiVersion: String
    public var contractVersion: String
    public var serverTime: String
    public var urls: InkBootstrapURLsDTO
    public var reportReasons: [InkReportReasonDTO]
    public var appealGrounds: [InkAppealGroundDTO]
    public var viewer: InkBootstrapViewerDTO

    enum CodingKeys: String, CodingKey {
        case urls, viewer
        case apiVersion = "api_version"
        case contractVersion = "contract_version"
        case serverTime = "server_time"
        case reportReasons = "report_reasons"
        case appealGrounds = "appeal_grounds"
    }

    public init(
        apiVersion: String = "1.28",
        contractVersion: String = "1.28.0",
        serverTime: String = "",
        urls: InkBootstrapURLsDTO = InkBootstrapURLsDTO(),
        reportReasons: [InkReportReasonDTO] = [],
        appealGrounds: [InkAppealGroundDTO] = [],
        viewer: InkBootstrapViewerDTO = InkBootstrapViewerDTO()
    ) {
        self.apiVersion = apiVersion
        self.contractVersion = contractVersion
        self.serverTime = serverTime
        self.urls = urls
        self.reportReasons = reportReasons
        self.appealGrounds = appealGrounds
        self.viewer = viewer
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiVersion = try c.decodeIfPresent(String.self, forKey: .apiVersion) ?? "1.28"
        contractVersion = try c.decodeIfPresent(String.self, forKey: .contractVersion) ?? "1.28.0"
        serverTime = try c.decodeIfPresent(String.self, forKey: .serverTime) ?? ""
        urls = try c.decodeIfPresent(InkBootstrapURLsDTO.self, forKey: .urls) ?? InkBootstrapURLsDTO()
        reportReasons = try c.decodeIfPresent([InkReportReasonDTO].self, forKey: .reportReasons) ?? []
        appealGrounds = try c.decodeIfPresent([InkAppealGroundDTO].self, forKey: .appealGrounds) ?? []
        viewer = try c.decodeIfPresent(InkBootstrapViewerDTO.self, forKey: .viewer) ?? InkBootstrapViewerDTO()
    }
}

public struct InkAuthorBriefDTO: Codable, Equatable, Sendable {
    public var id: Int
    public var username: String
    public var nickname: String
    public var avatarURL: String?

    enum CodingKeys: String, CodingKey {
        case id, username, nickname
        case avatarURL = "avatar_url"
    }

    public var displayName: String {
        let n = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        if !n.isEmpty { return n }
        let u = username.trimmingCharacters(in: .whitespacesAndNewlines)
        return u.isEmpty ? "匿名作者" : u
    }

    public init(id: Int = 0, username: String = "", nickname: String = "", avatarURL: String? = nil) {
        self.id = id
        self.username = username
        self.nickname = nickname
        self.avatarURL = avatarURL
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? ""
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
    }
}

public struct InkRatingSummaryDTO: Codable, Equatable, Sendable {
    public var average: Double?
    public var count: Int

    public init(average: Double? = nil, count: Int = 0) {
        self.average = average
        self.count = count
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        average = try c.decodeIfPresent(Double.self, forKey: .average)
        count = try c.decodeIfPresent(Int.self, forKey: .count) ?? 0
    }
}

public struct InkWorkStatsDTO: Codable, Equatable, Sendable {
    public var totalReaders: Int
    public var weeklyReaders: Int
    public var shelfCount: Int

    enum CodingKeys: String, CodingKey {
        case totalReaders = "total_readers"
        case weeklyReaders = "weekly_readers"
        case shelfCount = "shelf_count"
    }

    public init(totalReaders: Int = 0, weeklyReaders: Int = 0, shelfCount: Int = 0) {
        self.totalReaders = totalReaders
        self.weeklyReaders = weeklyReaders
        self.shelfCount = shelfCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        totalReaders = try c.decodeIfPresent(Int.self, forKey: .totalReaders) ?? 0
        weeklyReaders = try c.decodeIfPresent(Int.self, forKey: .weeklyReaders) ?? 0
        shelfCount = try c.decodeIfPresent(Int.self, forKey: .shelfCount) ?? 0
    }
}

public struct InkMediaMetaDTO: Codable, Equatable, Sendable {
    public var width: Int
    public var height: Int
    public var mimeType: String?

    enum CodingKeys: String, CodingKey {
        case width, height
        case mimeType = "mime_type"
    }

    public var aspectRatio: Double? {
        guard width > 0, height > 0 else { return nil }
        return min(5.0, max(0.2, Double(width) / Double(height)))
    }

    public init(width: Int = 0, height: Int = 0, mimeType: String? = nil) {
        self.width = width
        self.height = height
        self.mimeType = mimeType
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        width = try c.decodeIfPresent(Int.self, forKey: .width) ?? 0
        height = try c.decodeIfPresent(Int.self, forKey: .height) ?? 0
        mimeType = try c.decodeIfPresent(String.self, forKey: .mimeType)
    }
}

public struct InkMediaDeliveryDTO: Codable, Equatable, Sendable {
    public var mode: String
    public var url: String?
    public var cacheable: Bool
    public var transport: String?

    public var display: String?
    public var accessGeneration: Int64?
    public var warningChallenge: String?
    public var warningMessage: String?
    public var generation: Int64?
    public var permitsOffline: Bool { cacheable && display == "IMAGE" && url?.nilIfBlank != nil }

    enum CodingKeys: String, CodingKey {
        case mode, url, cacheable, transport, display, generation
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case accessGeneration = "access_generation"
    }

    public init(mode: String = "", url: String? = nil, cacheable: Bool = false, transport: String? = nil,
                display: String? = nil, accessGeneration: Int64? = nil) {
        self.display = display
        self.accessGeneration = accessGeneration
        self.mode = mode
        self.url = url
        self.cacheable = cacheable
        self.transport = transport
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        mode = try c.decodeIfPresent(String.self, forKey: .mode) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url)
        cacheable = try c.decodeIfPresent(Bool.self, forKey: .cacheable) ?? false
        transport = try c.decodeIfPresent(String.self, forKey: .transport)
        display = try c.decodeIfPresent(String.self, forKey: .display)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        generation = try c.decodeIfPresent(Int64.self, forKey: .generation)
        accessGeneration = try c.decodeIfPresent(Int64.self, forKey: .accessGeneration)
    }
}

// MARK: - Supplemental Characters & Lore

public struct InkCharacterIllustrationDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var locked: Bool
    public var mediaID: String?
    public var title: String?
    public var caption: String?
    public var width: Int?
    public var height: Int?

    enum CodingKeys: String, CodingKey {
        case id, locked, title, caption, width, height
        case mediaID = "media_id"
    }

    public init(
        id: String = "",
        locked: Bool = false,
        mediaID: String? = nil,
        title: String? = nil,
        caption: String? = nil,
        width: Int? = nil,
        height: Int? = nil
    ) {
        self.id = id
        self.locked = locked
        self.mediaID = mediaID
        self.title = title
        self.caption = caption
        self.width = width
        self.height = height
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        locked = try c.decodeIfPresent(Bool.self, forKey: .locked) ?? false
        mediaID = try c.decodeIfPresent(String.self, forKey: .mediaID)
        title = try c.decodeIfPresent(String.self, forKey: .title)
        caption = try c.decodeIfPresent(String.self, forKey: .caption)
        width = try c.decodeIfPresent(Int.self, forKey: .width)
        height = try c.decodeIfPresent(Int.self, forKey: .height)
    }
}

public struct InkHiddenEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var locked: Bool
    public var body: String?

    public init(id: String = "", locked: Bool = false, body: String? = nil) {
        self.id = id
        self.locked = locked
        self.body = body
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        locked = try c.decodeIfPresent(Bool.self, forKey: .locked) ?? false
        body = try c.decodeIfPresent(String.self, forKey: .body)
    }
}

public struct InkCharacterDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var name: String
    public var role: String
    public var aliases: [String]
    public var summary: String
    public var mediaID: String?
    public var coverWidth: Int?
    public var coverHeight: Int?
    public var illustrations: [InkCharacterIllustrationDTO]
    public var hiddenEntries: [InkHiddenEntryDTO]

    enum CodingKeys: String, CodingKey {
        case id, name, role, aliases, summary, illustrations
        case mediaID = "media_id"
        case coverWidth = "cover_width"
        case coverHeight = "cover_height"
        case hiddenEntries = "hidden_entries"
    }

    public init(
        id: String = "",
        name: String = "",
        role: String = "OTHER",
        aliases: [String] = [],
        summary: String = "",
        mediaID: String? = nil,
        coverWidth: Int? = nil,
        coverHeight: Int? = nil,
        illustrations: [InkCharacterIllustrationDTO] = [],
        hiddenEntries: [InkHiddenEntryDTO] = []
    ) {
        self.id = id
        self.name = name
        self.role = role
        self.aliases = aliases
        self.summary = summary
        self.mediaID = mediaID
        self.coverWidth = coverWidth
        self.coverHeight = coverHeight
        self.illustrations = illustrations
        self.hiddenEntries = hiddenEntries
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        role = try c.decodeIfPresent(String.self, forKey: .role) ?? "OTHER"
        aliases = try c.decodeIfPresent([String].self, forKey: .aliases) ?? []
        summary = try c.decodeIfPresent(String.self, forKey: .summary) ?? ""
        mediaID = try c.decodeIfPresent(String.self, forKey: .mediaID)
        coverWidth = try c.decodeIfPresent(Int.self, forKey: .coverWidth)
        coverHeight = try c.decodeIfPresent(Int.self, forKey: .coverHeight)
        illustrations = try c.decodeIfPresent([InkCharacterIllustrationDTO].self, forKey: .illustrations) ?? []
        hiddenEntries = try c.decodeIfPresent([InkHiddenEntryDTO].self, forKey: .hiddenEntries) ?? []
    }
}

public struct InkLoreContentDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var locked: Bool
    public var title: String?
    public var body: String?
    public var totalIllustrations: Int
    public var illustrations: [InkCharacterIllustrationDTO]

    enum CodingKeys: String, CodingKey {
        case id, locked, title, body, illustrations
        case totalIllustrations = "total_illustrations"
    }

    public init(
        id: String = "",
        locked: Bool = false,
        title: String? = nil,
        body: String? = nil,
        totalIllustrations: Int = 0,
        illustrations: [InkCharacterIllustrationDTO] = []
    ) {
        self.id = id
        self.locked = locked
        self.title = title
        self.body = body
        self.totalIllustrations = totalIllustrations
        self.illustrations = illustrations
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        locked = try c.decodeIfPresent(Bool.self, forKey: .locked) ?? false
        title = try c.decodeIfPresent(String.self, forKey: .title)
        body = try c.decodeIfPresent(String.self, forKey: .body)
        totalIllustrations = try c.decodeIfPresent(Int.self, forKey: .totalIllustrations) ?? 0
        illustrations = try c.decodeIfPresent([InkCharacterIllustrationDTO].self, forKey: .illustrations) ?? []
    }
}

public struct InkLoreEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var locked: Bool
    public var name: String?
    public var category: String?
    public var totalContents: Int
    public var contents: [InkLoreContentDTO]

    enum CodingKeys: String, CodingKey {
        case id, locked, name, category, contents
        case totalContents = "total_contents"
    }

    public init(
        id: String = "",
        locked: Bool = false,
        name: String? = nil,
        category: String? = nil,
        totalContents: Int = 0,
        contents: [InkLoreContentDTO] = []
    ) {
        self.id = id
        self.locked = locked
        self.name = name
        self.category = category
        self.totalContents = totalContents
        self.contents = contents
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        locked = try c.decodeIfPresent(Bool.self, forKey: .locked) ?? false
        name = try c.decodeIfPresent(String.self, forKey: .name)
        category = try c.decodeIfPresent(String.self, forKey: .category)
        totalContents = try c.decodeIfPresent(Int.self, forKey: .totalContents) ?? 0
        contents = try c.decodeIfPresent([InkLoreContentDTO].self, forKey: .contents) ?? []
    }
}

// MARK: - Discovery: Works, Recommendations, Tags, Authors

public struct InkWorkMetadataDTO: Codable, Equatable, Sendable {
    public var title: String
    public var description: String
    public var coverID: String?
    public var aiLevel: String?
    public var aiOutlineMode: String?
    public var aiVisualMode: String?
    public var aiDeclaration: String
    public var license: String
    public var licenseNote: String
    public var materialRepo: String
    public var completion: String
    public var tags: [String]
    public var galleryFormat: String?
    public var characters: [InkCharacterDTO]
    public var lore: [InkLoreEntryDTO]

    enum CodingKeys: String, CodingKey {
        case title, description, license, completion, tags, characters, lore
        case coverID = "cover_id"
        case aiLevel = "ai_level"
        case aiOutlineMode = "ai_outline_mode"
        case aiVisualMode = "ai_visual_mode"
        case aiDeclaration = "ai_declaration"
        case licenseNote = "license_note"
        case materialRepo = "material_repo"
        case galleryFormat = "gallery_format"
    }

    public init(
        title: String = "",
        description: String = "",
        coverID: String? = nil,
        aiLevel: String? = nil,
        aiOutlineMode: String? = nil,
        aiVisualMode: String? = nil,
        aiDeclaration: String = "",
        license: String = "",
        licenseNote: String = "",
        materialRepo: String = "",
        completion: String = "SERIAL",
        tags: [String] = [],
        galleryFormat: String? = nil,
        characters: [InkCharacterDTO] = [],
        lore: [InkLoreEntryDTO] = []
    ) {
        self.title = title
        self.description = description
        self.coverID = coverID
        self.aiLevel = aiLevel
        self.aiOutlineMode = aiOutlineMode
        self.aiVisualMode = aiVisualMode
        self.aiDeclaration = aiDeclaration
        self.license = license
        self.licenseNote = licenseNote
        self.materialRepo = materialRepo
        self.completion = completion
        self.tags = tags
        self.galleryFormat = galleryFormat
        self.characters = characters
        self.lore = lore
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        coverID = try c.decodeIfPresent(String.self, forKey: .coverID)
        aiLevel = try c.decodeIfPresent(String.self, forKey: .aiLevel)
        aiOutlineMode = try c.decodeIfPresent(String.self, forKey: .aiOutlineMode)
        aiVisualMode = try c.decodeIfPresent(String.self, forKey: .aiVisualMode)
        aiDeclaration = try c.decodeIfPresent(String.self, forKey: .aiDeclaration) ?? ""
        license = try c.decodeIfPresent(String.self, forKey: .license) ?? ""
        licenseNote = try c.decodeIfPresent(String.self, forKey: .licenseNote) ?? ""
        materialRepo = try c.decodeIfPresent(String.self, forKey: .materialRepo) ?? ""
        completion = try c.decodeIfPresent(String.self, forKey: .completion) ?? "SERIAL"
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        galleryFormat = try c.decodeIfPresent(String.self, forKey: .galleryFormat)
        characters = try c.decodeIfPresent([InkCharacterDTO].self, forKey: .characters) ?? []
        lore = try c.decodeIfPresent([InkLoreEntryDTO].self, forKey: .lore) ?? []
    }
}

/// The cover-only endpoint never authorizes reading the work.
public struct InkCoverResponseDTO: Decodable, Sendable {
    public let viewerID: Int64?
    public let editionVersion: Int?
    public let visibility: String?
    public let limited: Bool?
    public let favorite: Bool?
    public let coverDelivery: InkMediaDeliveryDTO?
    public let coverURL: String?

    enum CodingKeys: String, CodingKey {
        case viewerID = "viewer_id"
        case editionVersion = "edition_version"
        case visibility, limited, favorite
        case coverDelivery = "cover_delivery"
        case coverURL = "cover_url"
    }

    public var imageURL: String? {
        guard coverDelivery?.display == "IMAGE" else { return nil }
        return coverDelivery?.url?.nilIfBlank ?? coverURL?.nilIfBlank
    }
}

public struct InkWorkSummaryDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var type: String
    public var visibility: String
    public var isOwner: Bool
    public var editionVersion: Int
    public var metadata: InkWorkMetadataDTO
    public var aiLevel: String?
    public var author: InkAuthorBriefDTO
    public var rating: InkRatingSummaryDTO
    public var stats: InkWorkStatsDTO
    public var updatedAt: String?
    public var nodeCount: Int
    public var coverURL: String?
    public var limited = false
    public var recommendable = false
    public var coverDelivery: InkMediaDeliveryDTO?
    public var mayRecommend: Bool {
        recommendable && visibility == "PUBLIC" && !limited &&
            (coverDelivery == nil || coverDelivery?.display == "IMAGE")
    }
    public var audienceLabel: String? {
        InkFormatters.audienceLabel(visibility: visibility, limited: limited)
    }

    enum CodingKeys: String, CodingKey {
        case id, type, visibility, metadata, author, rating, stats
        case isOwner = "is_owner"
        case editionVersion = "edition_version"
        case aiLevel = "ai_level"
        case updatedAt = "updated_at"
        case nodeCount = "node_count"
        case coverURL = "cover_url"
        case limited, recommendable
        case coverDelivery = "cover_delivery"
    }

    public var isGallery: Bool { type == "GALLERY" }
    public var title: String {
        let trimmed = metadata.title.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "未命名作品" : trimmed
    }

    public init(
        id: Int = 0,
        type: String = "MANUSCRIPT",
        visibility: String = "PUBLIC",
        isOwner: Bool = false,
        editionVersion: Int = 0,
        metadata: InkWorkMetadataDTO = InkWorkMetadataDTO(),
        aiLevel: String? = nil,
        author: InkAuthorBriefDTO = InkAuthorBriefDTO(),
        rating: InkRatingSummaryDTO = InkRatingSummaryDTO(),
        stats: InkWorkStatsDTO = InkWorkStatsDTO(),
        updatedAt: String? = nil,
        nodeCount: Int = 0,
        coverURL: String? = nil
    ) {
        self.id = id
        self.type = type
        self.visibility = visibility
        self.isOwner = isOwner
        self.editionVersion = editionVersion
        self.metadata = metadata
        self.aiLevel = aiLevel
        self.author = author
        self.rating = rating
        self.stats = stats
        self.updatedAt = updatedAt
        self.nodeCount = nodeCount
        self.coverURL = coverURL
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "MANUSCRIPT"
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "PUBLIC"
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 0
        metadata = try c.decodeIfPresent(InkWorkMetadataDTO.self, forKey: .metadata) ?? InkWorkMetadataDTO()
        aiLevel = try c.decodeIfPresent(String.self, forKey: .aiLevel)
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author) ?? InkAuthorBriefDTO()
        rating = try c.decodeIfPresent(InkRatingSummaryDTO.self, forKey: .rating) ?? InkRatingSummaryDTO()
        stats = try c.decodeIfPresent(InkWorkStatsDTO.self, forKey: .stats) ?? InkWorkStatsDTO()
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        nodeCount = try c.decodeIfPresent(Int.self, forKey: .nodeCount) ?? 0
        coverURL = try c.decodeIfPresent(String.self, forKey: .coverURL)
        coverDelivery = try c.decodeIfPresent(InkMediaDeliveryDTO.self, forKey: .coverDelivery)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        recommendable = try c.decodeIfPresent(Bool.self, forKey: .recommendable) ?? false
    }
}

public struct InkWorksListDTO: Codable, Equatable, Sendable {
    public var works: [InkWorkSummaryDTO]
    public var nextCursor: String?

    enum CodingKeys: String, CodingKey {
        case works
        case nextCursor = "next_cursor"
    }

    public init(works: [InkWorkSummaryDTO] = [], nextCursor: String? = nil) {
        self.works = works
        self.nextCursor = nextCursor
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        works = try c.decodeIfPresent([InkWorkSummaryDTO].self, forKey: .works) ?? []
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor)
    }
}

public struct InkRecommendEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var type: String
    public var title: String
    public var description: String
    public var coverURL: String?
    public var limited = false
    public var recommendable = false
    public var coverDelivery: InkMediaDeliveryDTO?
    public var visibility = "PUBLIC"
    public var mayRecommend: Bool {
        recommendable && visibility == "PUBLIC" && !limited &&
            (coverDelivery == nil || coverDelivery?.display == "IMAGE")
    }
    public var author: InkAuthorBriefDTO
    public var rating: InkRatingSummaryDTO
    public var completion: String
    public var tags: [String]
    public var reason: String?

    enum CodingKeys: String, CodingKey {
        case id, type, title, description, author, rating, completion, tags, reason
        case coverURL = "cover_url"
        case limited, recommendable
        case coverDelivery = "cover_delivery"
        case visibility
    }

    public var isGallery: Bool { type == "GALLERY" }

    public init(
        id: Int = 0,
        type: String = "MANUSCRIPT",
        title: String = "",
        description: String = "",
        coverURL: String? = nil,
        author: InkAuthorBriefDTO = InkAuthorBriefDTO(),
        rating: InkRatingSummaryDTO = InkRatingSummaryDTO(),
        completion: String = "SERIAL",
        tags: [String] = [],
        reason: String? = nil
    ) {
        self.id = id
        self.type = type
        self.title = title
        self.description = description
        self.coverURL = coverURL
        self.author = author
        self.rating = rating
        self.completion = completion
        self.tags = tags
        self.reason = reason
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "MANUSCRIPT"
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        coverURL = try c.decodeIfPresent(String.self, forKey: .coverURL)
        coverDelivery = try c.decodeIfPresent(InkMediaDeliveryDTO.self, forKey: .coverDelivery)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        recommendable = try c.decodeIfPresent(Bool.self, forKey: .recommendable) ?? true
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "PUBLIC"
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author) ?? InkAuthorBriefDTO()
        rating = try c.decodeIfPresent(InkRatingSummaryDTO.self, forKey: .rating) ?? InkRatingSummaryDTO()
        completion = try c.decodeIfPresent(String.self, forKey: .completion) ?? "SERIAL"
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
    }
}

public struct InkRecommendResponseDTO: Codable, Equatable, Sendable {
    public var entries: [InkRecommendEntryDTO]

    public init(entries: [InkRecommendEntryDTO] = []) {
        self.entries = entries
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        entries = try c.decodeIfPresent([InkRecommendEntryDTO].self, forKey: .entries) ?? []
    }
}

public struct InkTagItemDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var name: String
    public var normalized: String
    public var count: Int

    public init(id: Int = 0, name: String = "", normalized: String = "", count: Int = 0) {
        self.id = id
        self.name = name
        self.normalized = normalized
        self.count = count
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        normalized = try c.decodeIfPresent(String.self, forKey: .normalized) ?? ""
        count = try c.decodeIfPresent(Int.self, forKey: .count) ?? 0
    }
}

public struct InkTagsResponseDTO: Codable, Equatable, Sendable {
    public var tags: [InkTagItemDTO]

    public init(tags: [InkTagItemDTO] = []) {
        self.tags = tags
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        tags = try c.decodeIfPresent([InkTagItemDTO].self, forKey: .tags) ?? []
    }
}

public struct InkAuthorPageDTO: Codable, Equatable, Sendable {
    public var author: InkAuthorBriefDTO
    public var followers: Int
    public var following: Bool
    public var works: [InkWorkSummaryDTO]
    public var nextCursor: String?

    enum CodingKeys: String, CodingKey {
        case author, followers, following, works
        case nextCursor = "next_cursor"
    }

    public init(
        author: InkAuthorBriefDTO = InkAuthorBriefDTO(),
        followers: Int = 0,
        following: Bool = false,
        works: [InkWorkSummaryDTO] = [],
        nextCursor: String? = nil
    ) {
        self.author = author
        self.followers = followers
        self.following = following
        self.works = works
        self.nextCursor = nextCursor
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author) ?? InkAuthorBriefDTO()
        followers = try c.decodeIfPresent(Int.self, forKey: .followers) ?? 0
        following = try c.decodeIfPresent(Bool.self, forKey: .following) ?? false
        works = try c.decodeIfPresent([InkWorkSummaryDTO].self, forKey: .works) ?? []
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor)
    }
}

public struct InkFollowToggleResponseDTO: Codable, Equatable, Sendable {
    public var following: Bool

    public init(following: Bool = false) {
        self.following = following
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        following = try c.decodeIfPresent(Bool.self, forKey: .following) ?? false
    }
}

public struct InkFollowingAuthorLatestWorkDTO: Codable, Equatable, Sendable {
    public var id: Int
    public var type: String
    public var title: String
    public var updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case id, type, title
        case updatedAt = "updated_at"
    }

    public init(id: Int = 0, type: String = "MANUSCRIPT", title: String = "", updatedAt: String? = nil) {
        self.id = id
        self.type = type
        self.title = title
        self.updatedAt = updatedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "MANUSCRIPT"
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct InkFollowingAuthorItemDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var username: String
    public var nickname: String
    public var avatarURL: String?
    public var worksCount: Int
    public var followedAt: String?
    public var latestWork: InkFollowingAuthorLatestWorkDTO?

    enum CodingKeys: String, CodingKey {
        case id, username, nickname
        case avatarURL = "avatar_url"
        case worksCount = "works_count"
        case followedAt = "followed_at"
        case latestWork = "latest_work"
    }

    public var displayName: String {
        let n = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        if !n.isEmpty { return n }
        let u = username.trimmingCharacters(in: .whitespacesAndNewlines)
        return u.isEmpty ? "作者" : u
    }

    public init(
        id: Int = 0,
        username: String = "",
        nickname: String = "",
        avatarURL: String? = nil,
        worksCount: Int = 0,
        followedAt: String? = nil,
        latestWork: InkFollowingAuthorLatestWorkDTO? = nil
    ) {
        self.id = id
        self.username = username
        self.nickname = nickname
        self.avatarURL = avatarURL
        self.worksCount = worksCount
        self.followedAt = followedAt
        self.latestWork = latestWork
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? ""
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
        worksCount = try c.decodeIfPresent(Int.self, forKey: .worksCount) ?? 0
        followedAt = try c.decodeIfPresent(String.self, forKey: .followedAt)
        latestWork = try c.decodeIfPresent(InkFollowingAuthorLatestWorkDTO.self, forKey: .latestWork)
    }
}

public struct InkFollowingAuthorsDTO: Codable, Equatable, Sendable {
    public var authors: [InkFollowingAuthorItemDTO]

    public init(authors: [InkFollowingAuthorItemDTO] = []) {
        self.authors = authors
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authors = try c.decodeIfPresent([InkFollowingAuthorItemDTO].self, forKey: .authors) ?? []
    }
}

// MARK: - Reading Progress v2 (CanonicalLocator, Sync, Batch, Conflict & SSE)

public struct InkTextQuoteDTO: Codable, Equatable, Sendable {
    public var prefix: String
    public var exact: String

    public init(prefix: String = "", exact: String = "") {
        self.prefix = prefix
        self.exact = exact
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        prefix = try c.decodeIfPresent(String.self, forKey: .prefix) ?? ""
        exact = try c.decodeIfPresent(String.self, forKey: .exact) ?? ""
    }
}

public struct InkCanonicalLocatorDTO: Codable, Equatable, Sendable {
    public var schema: Int
    public var kind: String
    public var nodeID: String
    public var episodeID: String?
    public var pageID: String?
    public var pageIndex: Int?
    public var pageFraction: Double?
    public var spreadEndPageID: String?
    public var blockID: String?
    public var charOffset: Int?
    public var blockFraction: Double?
    public var textQuote: InkTextQuoteDTO?
    public var chapterProgress: Double
    public var bookProgress: Double

    enum CodingKeys: String, CodingKey {
        case schema, kind
        case nodeID = "node_id"
        case episodeID = "episode_id"
        case pageID = "page_id"
        case pageIndex = "page_index"
        case pageFraction = "page_fraction"
        case spreadEndPageID = "spread_end_page_id"
        case blockID = "block_id"
        case charOffset = "char_offset"
        case blockFraction = "block_fraction"
        case textQuote = "text_quote"
        case chapterProgress = "chapter_progress"
        case bookProgress = "book_progress"
    }

    public var effectiveEpisodeID: String {
        if kind == "comic", let ep = episodeID?.trimmingCharacters(in: .whitespacesAndNewlines), !ep.isEmpty {
            return ep
        }
        return nodeID
    }

    public var effectiveOffset: Double {
        let raw = kind == "comic" ? (pageFraction ?? 0.0) : (blockFraction ?? 0.0)
        return min(1.0, max(0.0, raw))
    }

    public func toLegacyPosition() -> InkReadingPositionDTO {
        let nid: String
        if kind == "comic", let pid = pageID, !pid.isEmpty {
            nid = pid
        } else {
            nid = nodeID
        }
        let bid = kind == "comic" ? nil : (blockID?.isEmpty == false ? blockID : nil)
        return InkReadingPositionDTO(nodeID: nid, blockID: bid, offset: effectiveOffset)
    }

    public init(
        schema: Int = 2,
        kind: String = "novel",
        nodeID: String = "",
        episodeID: String? = nil,
        pageID: String? = nil,
        pageIndex: Int? = nil,
        pageFraction: Double? = nil,
        spreadEndPageID: String? = nil,
        blockID: String? = nil,
        charOffset: Int? = nil,
        blockFraction: Double? = nil,
        textQuote: InkTextQuoteDTO? = nil,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0
    ) {
        self.schema = schema
        self.kind = kind
        self.nodeID = nodeID
        self.episodeID = episodeID
        self.pageID = pageID
        self.pageIndex = pageIndex
        self.pageFraction = pageFraction
        self.spreadEndPageID = spreadEndPageID
        self.blockID = blockID
        self.charOffset = charOffset
        self.blockFraction = blockFraction
        self.textQuote = textQuote
        self.chapterProgress = chapterProgress
        self.bookProgress = bookProgress
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schema = try c.decodeIfPresent(Int.self, forKey: .schema) ?? 2
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "novel"
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID) ?? ""
        episodeID = try c.decodeIfPresent(String.self, forKey: .episodeID)
        pageID = try c.decodeIfPresent(String.self, forKey: .pageID)
        pageIndex = try c.decodeIfPresent(Int.self, forKey: .pageIndex)
        pageFraction = try c.decodeIfPresent(Double.self, forKey: .pageFraction)
        spreadEndPageID = try c.decodeIfPresent(String.self, forKey: .spreadEndPageID)
        blockID = try c.decodeIfPresent(String.self, forKey: .blockID)
        charOffset = try c.decodeIfPresent(Int.self, forKey: .charOffset)
        blockFraction = try c.decodeIfPresent(Double.self, forKey: .blockFraction)
        textQuote = try c.decodeIfPresent(InkTextQuoteDTO.self, forKey: .textQuote)
        chapterProgress = try c.decodeIfPresent(Double.self, forKey: .chapterProgress) ?? 0.0
        bookProgress = try c.decodeIfPresent(Double.self, forKey: .bookProgress) ?? 0.0
    }
}

// MARK: - Personal Library, Reading Progress & 30-Day Reading Stats

public struct InkShelfWorkRefDTO: Codable, Equatable, Sendable {
    public var id: Int
    public var type: String
    public var title: String
    public var status: String
    public var visibility: String
    public var editionVersion: Int
    public var available: Bool
    public var accessState: String
    public var statusReason: String?
    public var coverURL: String?
    public var limited = false
    public var recommendable = false
    public var coverDelivery: InkMediaDeliveryDTO?
    public var audienceLabel: String? {
        InkFormatters.audienceLabel(visibility: visibility, limited: limited)
    }
    public var author: InkAuthorBriefDTO?
    public var nodeCount: Int
    public var firstNodeID: String?

    enum CodingKeys: String, CodingKey {
        case id, type, title, status, visibility, available, author
        case editionVersion = "edition_version"
        case accessState = "access_state"
        case statusReason = "status_reason"
        case coverURL = "cover_url"
        case limited, recommendable
        case coverDelivery = "cover_delivery"
        case nodeCount = "node_count"
        case firstNodeID = "first_node_id"
    }

    public var isGallery: Bool { type == "GALLERY" }

    public init(
        id: Int = 0,
        type: String = "MANUSCRIPT",
        title: String = "",
        status: String = "PUBLISHED",
        visibility: String = "PUBLIC",
        editionVersion: Int = 0,
        available: Bool = true,
        accessState: String = "AVAILABLE",
        statusReason: String? = nil,
        coverURL: String? = nil,
        author: InkAuthorBriefDTO? = nil,
        nodeCount: Int = 0,
        firstNodeID: String? = nil
    ) {
        self.id = id
        self.type = type
        self.title = title
        self.status = status
        self.visibility = visibility
        self.editionVersion = editionVersion
        self.available = available
        self.accessState = accessState
        self.statusReason = statusReason
        self.coverURL = coverURL
        self.author = author
        self.nodeCount = nodeCount
        self.firstNodeID = firstNodeID
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "MANUSCRIPT"
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "PUBLISHED"
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "PUBLIC"
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 0
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? false
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState) ?? "AVAILABLE"
        statusReason = try c.decodeIfPresent(String.self, forKey: .statusReason)
        coverURL = try c.decodeIfPresent(String.self, forKey: .coverURL)
        coverDelivery = try c.decodeIfPresent(InkMediaDeliveryDTO.self, forKey: .coverDelivery)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        recommendable = try c.decodeIfPresent(Bool.self, forKey: .recommendable) ?? false
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author)
        nodeCount = try c.decodeIfPresent(Int.self, forKey: .nodeCount) ?? 0
        firstNodeID = try c.decodeIfPresent(String.self, forKey: .firstNodeID)
    }
}

public struct InkLibraryProgressDTO: Codable, Equatable, Identifiable, Sendable {
    public var work: InkShelfWorkRefDTO
    public var nodeID: String?
    public var readNodeID: String?
    public var nodeTitle: String?
    public var nodeIndex: Int?
    public var nodeTotal: Int?
    public var seconds: Int
    public var completedNodeCount: Int
    public var isFinished: Bool
    public var isCaughtUp: Bool
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var lastReadAt: String?
    public var updatedAt: String?

    public var id: Int { work.id }

    enum CodingKeys: String, CodingKey {
        case work, seconds
        case nodeID = "node_id"
        case readNodeID = "read_node_id"
        case nodeTitle = "node_title"
        case nodeIndex = "node_index"
        case nodeTotal = "node_total"
        case completedNodeCount = "completed_node_count"
        case isFinished = "is_finished"
        case isCaughtUp = "is_caught_up"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
        case lastReadAt = "last_read_at"
        case updatedAt = "updated_at"
    }

    public var targetNodeID: String? {
        if let r = readNodeID, !r.isEmpty { return r }
        if let n = nodeID, !n.isEmpty { return n }
        return work.firstNodeID
    }

    public var progressRatio: Double? {
        if let idx = nodeIndex, let total = nodeTotal, total > 0 {
            return min(1.0, max(0.0, Double(idx) / Double(total)))
        }
        return activeLocator?.bookProgress
    }

    public init(
        work: InkShelfWorkRefDTO = InkShelfWorkRefDTO(),
        nodeID: String? = nil,
        readNodeID: String? = nil,
        nodeTitle: String? = nil,
        nodeIndex: Int? = nil,
        nodeTotal: Int? = nil,
        seconds: Int = 0,
        completedNodeCount: Int = 0,
        isFinished: Bool = false,
        isCaughtUp: Bool = false,
        cursorSeq: Int64 = 0,
        readingEpoch: Int = 1,
        activeLocator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil,
        lastReadAt: String? = nil,
        updatedAt: String? = nil
    ) {
        self.work = work
        self.nodeID = nodeID
        self.readNodeID = readNodeID
        self.nodeTitle = nodeTitle
        self.nodeIndex = nodeIndex
        self.nodeTotal = nodeTotal
        self.seconds = seconds
        self.completedNodeCount = completedNodeCount
        self.isFinished = isFinished
        self.isCaughtUp = isCaughtUp
        self.cursorSeq = cursorSeq
        self.readingEpoch = readingEpoch
        self.activeLocator = activeLocator
        self.furthestLocator = furthestLocator
        self.lastReadAt = lastReadAt
        self.updatedAt = updatedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        work = try c.decodeIfPresent(InkShelfWorkRefDTO.self, forKey: .work) ?? InkShelfWorkRefDTO()
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID)
        readNodeID = try c.decodeIfPresent(String.self, forKey: .readNodeID)
        nodeTitle = try c.decodeIfPresent(String.self, forKey: .nodeTitle)
        nodeIndex = try c.decodeIfPresent(Int.self, forKey: .nodeIndex)
        nodeTotal = try c.decodeIfPresent(Int.self, forKey: .nodeTotal)
        seconds = try c.decodeIfPresent(Int.self, forKey: .seconds) ?? 0
        completedNodeCount = try c.decodeIfPresent(Int.self, forKey: .completedNodeCount) ?? 0
        isFinished = try c.decodeIfPresent(Bool.self, forKey: .isFinished) ?? false
        isCaughtUp = try c.decodeIfPresent(Bool.self, forKey: .isCaughtUp) ?? false
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        lastReadAt = try c.decodeIfPresent(String.self, forKey: .lastReadAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct InkLibraryFavoriteDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var type: String
    public var title: String
    public var status: String
    public var visibility: String
    public var editionVersion: Int
    public var available: Bool
    public var accessState: String
    public var statusReason: String?
    public var coverURL: String?
    public var isOwner = false
    public var limited = false
    public var recommendable = false
    public var coverDelivery: InkMediaDeliveryDTO?
    public var audienceLabel: String? {
        InkFormatters.audienceLabel(visibility: visibility, limited: limited)
    }
    public var author: InkAuthorBriefDTO?
    public var nodeCount: Int
    public var firstNodeID: String?
    public var readNodeID: String?
    public var hasProgress: Bool
    public var createdAt: String?
    public var seenAt: String?
    public var updatedAt: String?
    public var hasUpdate: Bool

    enum CodingKeys: String, CodingKey {
        case id, type, title, status, visibility, available, author
        case editionVersion = "edition_version"
        case accessState = "access_state"
        case statusReason = "status_reason"
        case coverURL = "cover_url"
        case isOwner = "is_owner"
        case limited, recommendable
        case coverDelivery = "cover_delivery"
        case nodeCount = "node_count"
        case firstNodeID = "first_node_id"
        case readNodeID = "read_node_id"
        case hasProgress = "has_progress"
        case createdAt = "created_at"
        case seenAt = "seen_at"
        case updatedAt = "updated_at"
        case hasUpdate = "has_update"
    }

    public var isGallery: Bool { type == "GALLERY" }
    public var targetNodeID: String? {
        if let r = readNodeID, !r.isEmpty { return r }
        return firstNodeID
    }
    public var progressNodeID: String? {
        guard hasProgress, let r = readNodeID, !r.isEmpty else { return nil }
        return r
    }

    public init(
        id: Int = 0,
        type: String = "MANUSCRIPT",
        title: String = "",
        status: String = "PUBLISHED",
        visibility: String = "PUBLIC",
        editionVersion: Int = 0,
        available: Bool = true,
        accessState: String = "AVAILABLE",
        statusReason: String? = nil,
        coverURL: String? = nil,
        author: InkAuthorBriefDTO? = nil,
        nodeCount: Int = 0,
        firstNodeID: String? = nil,
        readNodeID: String? = nil,
        hasProgress: Bool = false,
        createdAt: String? = nil,
        seenAt: String? = nil,
        updatedAt: String? = nil,
        hasUpdate: Bool = false
    ) {
        self.id = id
        self.type = type
        self.title = title
        self.status = status
        self.visibility = visibility
        self.editionVersion = editionVersion
        self.available = available
        self.accessState = accessState
        self.statusReason = statusReason
        self.coverURL = coverURL
        self.author = author
        self.nodeCount = nodeCount
        self.firstNodeID = firstNodeID
        self.readNodeID = readNodeID
        self.hasProgress = hasProgress
        self.createdAt = createdAt
        self.seenAt = seenAt
        self.updatedAt = updatedAt
        self.hasUpdate = hasUpdate
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "MANUSCRIPT"
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "PUBLISHED"
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "PUBLIC"
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 0
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? false
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState) ?? "AVAILABLE"
        statusReason = try c.decodeIfPresent(String.self, forKey: .statusReason)
        coverURL = try c.decodeIfPresent(String.self, forKey: .coverURL)
        coverDelivery = try c.decodeIfPresent(InkMediaDeliveryDTO.self, forKey: .coverDelivery)
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        recommendable = try c.decodeIfPresent(Bool.self, forKey: .recommendable) ?? false
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author)
        nodeCount = try c.decodeIfPresent(Int.self, forKey: .nodeCount) ?? 0
        firstNodeID = try c.decodeIfPresent(String.self, forKey: .firstNodeID)
        readNodeID = try c.decodeIfPresent(String.self, forKey: .readNodeID)
        hasProgress = try c.decodeIfPresent(Bool.self, forKey: .hasProgress) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        seenAt = try c.decodeIfPresent(String.self, forKey: .seenAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        hasUpdate = try c.decodeIfPresent(Bool.self, forKey: .hasUpdate) ?? false
    }
}

public struct InkFollowingUpdateDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var title: String
    public var visibility: String
    public var updatedAt: String?
    public var author: InkAuthorBriefDTO

    enum CodingKeys: String, CodingKey {
        case id, title, visibility, author
        case updatedAt = "updated_at"
    }

    public init(
        id: Int = 0,
        title: String = "",
        visibility: String = "PUBLIC",
        updatedAt: String? = nil,
        author: InkAuthorBriefDTO = InkAuthorBriefDTO()
    ) {
        self.id = id
        self.title = title
        self.visibility = visibility
        self.updatedAt = updatedAt
        self.author = author
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "PUBLIC"
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author) ?? InkAuthorBriefDTO()
    }
}

public struct InkLibraryDTO: Codable, Equatable, Sendable {
    public var progress: [InkLibraryProgressDTO]
    public var favorites: [InkLibraryFavoriteDTO]
    public var followingUpdates: [InkFollowingUpdateDTO]
    public var personalWorks: [InkLibraryFavoriteDTO]
    public var ownedWorks: [InkLibraryFavoriteDTO] { personalWorks.filter(\.isOwner) }
    public var invitedWorks: [InkLibraryFavoriteDTO] { personalWorks.filter { !$0.isOwner } }

    public var nextCursor: String?

    func continueReading(localHistory: [InkLocalReadRecord]) -> InkLibraryProgressDTO? {
        let denied = Set((favorites + personalWorks).filter { !$0.available }.map(\.id))
        let readable = progress.filter { $0.work.available && !denied.contains($0.id) }
        guard let latest = readable.first else { return nil }
        let lastRead = latest.lastReadAt.flatMap(IgngFormatters.parseDate)
            .map { Int64($0.timeIntervalSince1970 * 1000) } ?? 0
        for pending in localHistory where pending.pendingSync && pending.updatedAtMs > lastRead {
            if let row = readable.first(where: { $0.id == pending.workID }) { return row }
        }
        return latest
    }

    var offlineExclusions: Set<Int> {
        Set((favorites + personalWorks).filter { !$0.available }.map(\.id))
            .union(progress.filter { !$0.work.available }.map(\.id))
    }

    var offlineRechecks: Set<Int> {
        Set((favorites + personalWorks).filter { $0.visibility != "PUBLIC" || $0.limited }.map(\.id))
            .union(progress.filter { $0.work.visibility != "PUBLIC" || $0.work.limited }.map(\.id))
            .subtracting(offlineExclusions)
    }

    /// A work may appear in favorites, history and personal works independently.
    /// Keep the first page’s following updates and deduplicate within each list.
    mutating func appendPage(_ page: InkLibraryDTO) {
        var personal = Set(personalWorks.map(\.id))
        var books = Set(favorites.map(\.id))
        var history = Set(progress.map(\.id))
        personalWorks.append(contentsOf: page.personalWorks.filter { personal.insert($0.id).inserted })
        favorites.append(contentsOf: page.favorites.filter { books.insert($0.id).inserted })
        progress.append(contentsOf: page.progress.filter { history.insert($0.id).inserted })
        nextCursor = page.nextCursor
        // Even a duplicate in a later page may signal an access change. Replace
        // stale rows across all feeds before publishing or caching this result.
        var revoked = Set((page.favorites + page.personalWorks).filter { !$0.available }.map(\.id))
        revoked.formUnion(page.progress.filter { !$0.work.available }.map(\.id))
        revoked.formUnion(favorites.filter { !$0.available }.map(\.id))
        revoked.formUnion(progress.filter { !$0.work.available }.map(\.id))
        guard !revoked.isEmpty else { return }
        let hidden = "该作品已不可访问"
        personalWorks.removeAll { revoked.contains($0.id) }
        followingUpdates.removeAll { revoked.contains($0.id) }
        for index in favorites.indices where favorites[index].available && revoked.contains(favorites[index].id) {
            favorites[index] = InkLibraryFavoriteDTO(id: favorites[index].id, title: hidden,
                                                      available: false, accessState: "UNAVAILABLE")
        }
        for index in progress.indices where progress[index].work.available && revoked.contains(progress[index].id) {
            let work = InkShelfWorkRefDTO(id: progress[index].id, title: hidden, available: false, accessState: "UNAVAILABLE")
            progress[index] = InkLibraryProgressDTO(work: work)
        }
    }

    enum CodingKeys: String, CodingKey {
        case progress, favorites
        case personalWorks = "personal_works"
        case nextCursor = "next_cursor"
        case followingUpdates = "following_updates"
    }

    public init(
        progress: [InkLibraryProgressDTO] = [],
        favorites: [InkLibraryFavoriteDTO] = [],
        followingUpdates: [InkFollowingUpdateDTO] = [],
        personalWorks: [InkLibraryFavoriteDTO] = []
    ) {
        self.personalWorks = personalWorks
        self.progress = progress
        self.favorites = favorites
        self.followingUpdates = followingUpdates
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor)
        personalWorks = try c.decodeIfPresent([InkLibraryFavoriteDTO].self, forKey: .personalWorks) ?? []
        progress = try c.decodeIfPresent([InkLibraryProgressDTO].self, forKey: .progress) ?? []
        favorites = try c.decodeIfPresent([InkLibraryFavoriteDTO].self, forKey: .favorites) ?? []
        followingUpdates = try c.decodeIfPresent([InkFollowingUpdateDTO].self, forKey: .followingUpdates) ?? []
    }
}

public struct InkReadingStatsSummaryDTO: Codable, Equatable, Sendable {
    public var todaySeconds: Int
    public var weekSeconds: Int
    public var streakDays: Int
    public var lifetimeInkSeconds: Int
    public var worksReadCount: Int
    public var completedChapters: Int

    enum CodingKeys: String, CodingKey {
        case todaySeconds = "today_seconds"
        case weekSeconds = "week_seconds"
        case streakDays = "streak_days"
        case lifetimeInkSeconds = "lifetime_ink_seconds"
        case worksReadCount = "works_read_count"
        case completedChapters = "completed_chapters"
    }

    public init(
        todaySeconds: Int = 0,
        weekSeconds: Int = 0,
        streakDays: Int = 0,
        lifetimeInkSeconds: Int = 0,
        worksReadCount: Int = 0,
        completedChapters: Int = 0
    ) {
        self.todaySeconds = todaySeconds
        self.weekSeconds = weekSeconds
        self.streakDays = streakDays
        self.lifetimeInkSeconds = lifetimeInkSeconds
        self.worksReadCount = worksReadCount
        self.completedChapters = completedChapters
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        todaySeconds = try c.decodeIfPresent(Int.self, forKey: .todaySeconds) ?? 0
        weekSeconds = try c.decodeIfPresent(Int.self, forKey: .weekSeconds) ?? 0
        streakDays = try c.decodeIfPresent(Int.self, forKey: .streakDays) ?? 0
        lifetimeInkSeconds = try c.decodeIfPresent(Int.self, forKey: .lifetimeInkSeconds) ?? 0
        worksReadCount = try c.decodeIfPresent(Int.self, forKey: .worksReadCount) ?? 0
        completedChapters = try c.decodeIfPresent(Int.self, forKey: .completedChapters) ?? 0
    }
}

public struct InkReadingStatsBreakdownDTO: Codable, Equatable, Sendable {
    public var inkNovel: Int
    public var inkGallery: Int
    public var bbs: Int

    enum CodingKeys: String, CodingKey {
        case inkNovel = "ink_novel"
        case inkGallery = "ink_gallery"
        case bbs
    }

    public init(inkNovel: Int = 0, inkGallery: Int = 0, bbs: Int = 0) {
        self.inkNovel = inkNovel
        self.inkGallery = inkGallery
        self.bbs = bbs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        inkNovel = try c.decodeIfPresent(Int.self, forKey: .inkNovel) ?? 0
        inkGallery = try c.decodeIfPresent(Int.self, forKey: .inkGallery) ?? 0
        bbs = try c.decodeIfPresent(Int.self, forKey: .bbs) ?? 0
    }
}

public struct InkReadingDailyBarDTO: Codable, Equatable, Identifiable, Sendable {
    public var date: String
    public var totalSeconds: Int
    public var inkNovel: Int
    public var inkGallery: Int
    public var bbs: Int

    public var id: String { date }

    enum CodingKeys: String, CodingKey {
        case date, bbs
        case totalSeconds = "total_seconds"
        case inkNovel = "ink_novel"
        case inkGallery = "ink_gallery"
    }

    public init(date: String = "", totalSeconds: Int = 0, inkNovel: Int = 0, inkGallery: Int = 0, bbs: Int = 0) {
        self.date = date
        self.totalSeconds = totalSeconds
        self.inkNovel = inkNovel
        self.inkGallery = inkGallery
        self.bbs = bbs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        date = try c.decodeIfPresent(String.self, forKey: .date) ?? ""
        totalSeconds = try c.decodeIfPresent(Int.self, forKey: .totalSeconds) ?? 0
        inkNovel = try c.decodeIfPresent(Int.self, forKey: .inkNovel) ?? 0
        inkGallery = try c.decodeIfPresent(Int.self, forKey: .inkGallery) ?? 0
        bbs = try c.decodeIfPresent(Int.self, forKey: .bbs) ?? 0
    }
}

public struct InkLibraryStatsDTO: Codable, Equatable, Sendable {
    public var summary: InkReadingStatsSummaryDTO
    public var breakdown: InkReadingStatsBreakdownDTO
    public var daily: [InkReadingDailyBarDTO]

    public init(
        summary: InkReadingStatsSummaryDTO = InkReadingStatsSummaryDTO(),
        breakdown: InkReadingStatsBreakdownDTO = InkReadingStatsBreakdownDTO(),
        daily: [InkReadingDailyBarDTO] = []
    ) {
        self.summary = summary
        self.breakdown = breakdown
        self.daily = daily
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        summary = try c.decodeIfPresent(InkReadingStatsSummaryDTO.self, forKey: .summary) ?? InkReadingStatsSummaryDTO()
        breakdown = try c.decodeIfPresent(InkReadingStatsBreakdownDTO.self, forKey: .breakdown) ?? InkReadingStatsBreakdownDTO()
        daily = try c.decodeIfPresent([InkReadingDailyBarDTO].self, forKey: .daily) ?? []
    }
}

// MARK: - Work Detail & Directory

public struct InkNodePublicationDTO: Codable, Equatable, Sendable {
    public var category: String
    public var number: String?

    public init(category: String = "MAIN", number: String? = nil) {
        self.category = category
        self.number = number
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        category = try c.decodeIfPresent(String.self, forKey: .category) ?? "MAIN"
        number = try c.decodeIfPresent(String.self, forKey: .number)
    }
}

public struct InkDirectoryNodeDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var space: String
    public var kind: String
    public var parentID: String?
    public var name: String
    public var order: Int
    public var publication: InkNodePublicationDTO?
    public var chars: Int?
    public var imageCount: Int?

    enum CodingKeys: String, CodingKey {
        case id, space, kind, name, order, publication, chars
        case parentID = "parent_id"
        case imageCount = "image_count"
    }

    public init(
        id: String = "",
        space: String = "BODY",
        kind: String = "CHAPTER",
        parentID: String? = nil,
        name: String = "",
        order: Int = 0,
        publication: InkNodePublicationDTO? = nil,
        chars: Int? = nil,
        imageCount: Int? = nil
    ) {
        self.id = id
        self.space = space
        self.kind = kind
        self.parentID = parentID
        self.name = name
        self.order = order
        self.publication = publication
        self.chars = chars
        self.imageCount = imageCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        space = try c.decodeIfPresent(String.self, forKey: .space) ?? "BODY"
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "CHAPTER"
        parentID = try c.decodeIfPresent(String.self, forKey: .parentID)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        order = try c.decodeIfPresent(Int.self, forKey: .order) ?? 0
        publication = try c.decodeIfPresent(InkNodePublicationDTO.self, forKey: .publication)
        chars = try c.decodeIfPresent(Int.self, forKey: .chars)
        imageCount = try c.decodeIfPresent(Int.self, forKey: .imageCount)
    }
}

public struct InkNodeReviewStatusDTO: Codable, Equatable, Sendable {
    public var level: String
    public var reason: String?

    public var accessState: String?

    enum CodingKeys: String, CodingKey {
        case level, reason
        case accessState = "access_state"
    }

    public init(level: String = "PASSED", reason: String? = nil, accessState: String? = nil) {
        self.level = level
        self.reason = reason
        self.accessState = accessState
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        level = try c.decodeIfPresent(String.self, forKey: .level) ?? "PASSED"
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
    }
}

public struct InkChapterProgressDTO: Codable, Equatable, Sendable {
    public var maxCoverage: Int
    public var activeSeconds: Int
    public var completed: Bool
    public var lastReadAt: String?

    enum CodingKeys: String, CodingKey {
        case completed
        case maxCoverage = "max_coverage"
        case activeSeconds = "active_seconds"
        case lastReadAt = "last_read_at"
    }

    public init(maxCoverage: Int = 0, activeSeconds: Int = 0, completed: Bool = false, lastReadAt: String? = nil) {
        self.maxCoverage = maxCoverage
        self.activeSeconds = activeSeconds
        self.completed = completed
        self.lastReadAt = lastReadAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        maxCoverage = try c.decodeIfPresent(Int.self, forKey: .maxCoverage) ?? 0
        activeSeconds = try c.decodeIfPresent(Int.self, forKey: .activeSeconds) ?? 0
        completed = try c.decodeIfPresent(Bool.self, forKey: .completed) ?? false
        lastReadAt = try c.decodeIfPresent(String.self, forKey: .lastReadAt)
    }
}

public struct InkWorkRightsDTO: Codable, Equatable, Sendable {
    public var license: String
    public var note: String
    public var agreementVersion: String?
    public var acceptedAt: String?

    enum CodingKeys: String, CodingKey {
        case license, note
        case agreementVersion = "agreement_version"
        case acceptedAt = "accepted_at"
    }

    public init(license: String = "", note: String = "", agreementVersion: String? = nil, acceptedAt: String? = nil) {
        self.license = license
        self.note = note
        self.agreementVersion = agreementVersion
        self.acceptedAt = acceptedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        license = try c.decodeIfPresent(String.self, forKey: .license) ?? ""
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        agreementVersion = try c.decodeIfPresent(String.self, forKey: .agreementVersion)
        acceptedAt = try c.decodeIfPresent(String.self, forKey: .acceptedAt)
    }
}

public struct InkReadingPositionDTO: Codable, Equatable, Sendable {
    public var nodeID: String?
    public var blockID: String?
    public var offset: Double

    enum CodingKeys: String, CodingKey {
        case offset
        case nodeID = "node_id"
        case blockID = "block_id"
    }

    public init(nodeID: String? = nil, blockID: String? = nil, offset: Double = 0.0) {
        self.nodeID = nodeID
        self.blockID = blockID
        self.offset = offset
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID)
        blockID = try c.decodeIfPresent(String.self, forKey: .blockID)
        offset = try c.decodeIfPresent(Double.self, forKey: .offset) ?? 0.0
    }
}

public struct InkReadingQualificationDTO: Codable, Equatable, Sendable {
    public var qualified: Bool
    public var read: Double
    public var total: Double
    public var percent: Double
    public var requiredCoverage: Double
    public var requiredSeconds: Int
    public var seconds: Int
    public var onlineSeconds: Int
    public var offlineSeconds: Int
    public var creditedOfflineSeconds: Int
    public var minOnlineSeconds: Int

    enum CodingKeys: String, CodingKey {
        case qualified, read, total, percent, seconds
        case requiredCoverage = "required_coverage"
        case requiredSeconds = "required_seconds"
        case onlineSeconds = "online_seconds"
        case offlineSeconds = "offline_seconds"
        case creditedOfflineSeconds = "credited_offline_seconds"
        case minOnlineSeconds = "min_online_seconds"
    }

    public init(
        qualified: Bool = false,
        read: Double = 0,
        total: Double = 0,
        percent: Double = 0,
        requiredCoverage: Double = 0,
        requiredSeconds: Int = 30,
        seconds: Int = 0,
        onlineSeconds: Int = 0,
        offlineSeconds: Int = 0,
        creditedOfflineSeconds: Int = 0,
        minOnlineSeconds: Int = 0
    ) {
        self.qualified = qualified
        self.read = read
        self.total = total
        self.percent = percent
        self.requiredCoverage = requiredCoverage
        self.requiredSeconds = requiredSeconds
        self.seconds = seconds
        self.onlineSeconds = onlineSeconds
        self.offlineSeconds = offlineSeconds
        self.creditedOfflineSeconds = creditedOfflineSeconds
        self.minOnlineSeconds = minOnlineSeconds
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        qualified = try c.decodeIfPresent(Bool.self, forKey: .qualified) ?? false
        read = try c.decodeIfPresent(Double.self, forKey: .read) ?? 0
        total = try c.decodeIfPresent(Double.self, forKey: .total) ?? 0
        percent = try c.decodeIfPresent(Double.self, forKey: .percent) ?? 0
        requiredCoverage = try c.decodeIfPresent(Double.self, forKey: .requiredCoverage) ?? 0
        requiredSeconds = try c.decodeIfPresent(Int.self, forKey: .requiredSeconds) ?? 30
        seconds = try c.decodeIfPresent(Int.self, forKey: .seconds) ?? 0
        onlineSeconds = try c.decodeIfPresent(Int.self, forKey: .onlineSeconds) ?? 0
        offlineSeconds = try c.decodeIfPresent(Int.self, forKey: .offlineSeconds) ?? 0
        creditedOfflineSeconds = try c.decodeIfPresent(Int.self, forKey: .creditedOfflineSeconds) ?? 0
        minOnlineSeconds = try c.decodeIfPresent(Int.self, forKey: .minOnlineSeconds) ?? 0
    }
}

public struct InkSupplementalWarningDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var name: String?
    public var kind: String?
    public var warningChallenge: String?
    public var warningMessage: String?
    enum CodingKeys: String, CodingKey {
        case id, name, kind
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
    }
}

public struct InkWorkDetailDTO: Codable, Equatable, Identifiable, Sendable {
    public var supplementalWarnings: [InkSupplementalWarningDTO] = []
    public var supplementalLimited = false
    public var id: Int
    public var type: String
    public var visibility: String
    public var isOwner: Bool
    public var editionVersion: Int
    public var revisionID: Int
    public var metadata: InkWorkMetadataDTO
    public var mediaMeta: [String: InkMediaMetaDTO]
    public var mediaDelivery: [String: InkMediaDeliveryDTO]
    public var mediaURLs: [String: String]
    public var supplementalPosition: String?
    public var aiLevel: String?
    public var nodes: [InkDirectoryNodeDTO]
    public var reviews: [String: InkNodeReviewStatusDTO]
    public var moderation: InkNodeReviewStatusDTO
    public var readingSequence: [String]
    public var directorySequence: [String]
    public var rights: InkWorkRightsDTO
    public var submittedAt: String?
    public var author: InkAuthorBriefDTO
    public var rating: InkRatingSummaryDTO
    public var stats: InkWorkStatsDTO
    public var chapterProgress: [String: InkChapterProgressDTO]
    public var favorite: Bool
    public var coverURL: String?
    public var coverDelivery: InkMediaDeliveryDTO?
    public var position: InkReadingPositionDTO?
    public var reading: InkReadingQualificationDTO?
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var isCaughtUp: Bool

    public var accessState: String?
    public var warningChallenge: String?
    public var warningMessage: String?
    public var requiresWarning: Bool {
        if let accessState { return accessState != "ALLOW" }
        return limited || moderation.level == "LIMITED"
    }

    public var limited = false
    public var shelfWarning = false
    public var needsShelfConfirmation: Bool {
        shelfWarning || requiresWarning || limited || moderation.level == "LIMITED" || supplementalLimited ||
            coverDelivery?.display == "WARN_IMAGE" || reviews.values.contains { $0.level == "LIMITED" } ||
            mediaDelivery.values.contains { $0.display == "WARN_IMAGE" }
    }

    public var offlineAllowed = false
    public var protectedOfflineUntil: Int64?
    public var hasProtectedDownload: Bool {
        guard let until = protectedOfflineUntil, until > Int64(Date().timeIntervalSince1970) else { return false }
        return accessState == "ALLOW" && warningChallenge == nil &&
            supplementalWarnings.isEmpty && coverDelivery?.warningChallenge == nil &&
            !mediaDelivery.values.contains(where: { $0.warningChallenge != nil }) &&
            !["BANNED", "HIDDEN"].contains(moderation.level)
    }
    public var permitsOffline: Bool {
        protectedOfflineUntil == nil ? offlineAllowed && permitsOnlinePreview : hasProtectedDownload
    }
    // An elapsed grant can open the picker to ask for a new decision, but
    // must never authorize an individual node or media request.
    var canOpenDownloadMenu: Bool {
        permitsOffline || (protectedOfflineUntil != nil && !requiresWarning)
    }

    public var permitsOnlinePreview: Bool {
        visibility == "PUBLIC" && !supplementalLimited && supplementalWarnings.isEmpty &&
            accessState == "ALLOW" && !limited && warningChallenge == nil &&
            !mediaDelivery.values.contains(where: { $0.warningChallenge != nil }) &&
            !["LIMITED", "BANNED", "HIDDEN"].contains(moderation.level)
    }

    /// Only guides scroll navigation. An explicit open always obtains a current decision.
    public func needsChapterPrompt(_ nodeID: String) -> Bool {
        var current = nodeID
        var seen = Set<String>()
        while !current.isEmpty {
            guard seen.insert(current).inserted else { return true }
            let review = reviews[current]
            if review?.accessState == "WARNING" ||
                (review?.level == "LIMITED" && review?.accessState != "ALLOW") { return true }
            current = nodes.first(where: { $0.id == current })?.parentID ?? ""
        }
        return false
    }

    public func mayKeepExcerpt(_ nodeID: String) -> Bool {
        reviews[nodeID]?.level == "PASSED" && canPreview(nodeID)
    }

    /// Cached and pending bookmarks may predate a withdrawal or a warning.
    public func visibleBookmarks(_ entries: [InkBookmarkDTO]) -> [InkBookmarkDTO] {
        guard !entries.isEmpty, accessState == "ALLOW", !requiresWarning else { return [] }
        let byID = Dictionary(nodes.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return entries.compactMap { entry in
            guard entry.workID == id, !entry.nodeID.isEmpty else { return nil }
            var current = entry.nodeID
            var seen = Set<String>()
            var keep = permitsOnlinePreview
            while !current.isEmpty {
                guard seen.insert(current).inserted, let node = byID[current] else { return nil }
                let review = reviews[current]
                guard !["BANNED", "HIDDEN"].contains(review?.level ?? ""),
                      review?.accessState != "WARNING",
                      review?.level != "LIMITED" || review?.accessState == "ALLOW" else { return nil }
                if review?.level != "PASSED" { keep = false }
                current = node.parentID ?? ""
            }
            var output = entry
            if !keep { output.excerpt = "" }
            return output
        }
    }

    public func canDownload(_ nodeID: String) -> Bool {
        permitsOffline && allowsPath(nodeID, allowConfirmed: hasProtectedDownload)
    }

    /// A saved chapter requires no new download grant. The online directory
    /// still controls which ancestors and warnings may be shown in this reader.
    func canUseDownloadedChapter(_ nodeID: String) -> Bool {
        accessState == "ALLOW" && warningChallenge == nil &&
            !["BANNED", "HIDDEN"].contains(moderation.level) &&
            (!needsShelfConfirmation || favorite) && allowsPath(nodeID, allowConfirmed: favorite)
    }

    public func canPreview(_ nodeID: String) -> Bool {
        permitsOnlinePreview && allowsPath(nodeID, allowConfirmed: false)
    }

    private func allowsPath(_ nodeID: String, allowConfirmed: Bool) -> Bool {
        guard !nodeID.isEmpty else { return false }
        var seen = Set<String>()
        var current = nodeID
        while !current.isEmpty {
            let review = reviews[current]
            guard seen.insert(current).inserted, review?.accessState != "WARNING",
                  !["BANNED", "HIDDEN"].contains(review?.level ?? ""),
                  review?.level != "LIMITED" || (allowConfirmed && review?.accessState == "ALLOW"),
                  let entry = nodes.first(where: { $0.id == current }) else { return false }
            current = entry.parentID ?? ""
        }
        return true
    }

    enum CodingKeys: String, CodingKey {
        case accessState = "access_state"
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case limited
        case supplementalWarnings = "supplemental_warnings"
        case supplementalLimited = "supplemental_limited"
        case offlineAllowed = "offline_allowed"
        case shelfWarning = "shelf_warning"
        case protectedOfflineUntil = "protected_offline_until"
        case id, type, visibility, metadata, nodes, reviews, moderation, rights, author, rating, stats, favorite, position, reading
        case isOwner = "is_owner"
        case editionVersion = "edition_version"
        case revisionID = "revision_id"
        case mediaMeta = "media_meta"
        case mediaDelivery = "media_delivery"
        case mediaURLs = "media_urls"
        case supplementalPosition = "supplemental_position"
        case aiLevel = "ai_level"
        case readingSequence = "reading_sequence"
        case directorySequence = "directory_sequence"
        case submittedAt = "submitted_at"
        case chapterProgress = "chapter_progress"
        case coverURL = "cover_url"
        case coverDelivery = "cover_delivery"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
        case isCaughtUp = "is_caught_up"
    }

    public var isGallery: Bool { type == "GALLERY" }
    public var title: String {
        let t = metadata.title.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.isEmpty ? "未命名作品" : t
    }

    public func readableDirectoryNodes() -> [InkDirectoryNodeDTO] {
        let byID = Dictionary(nodes.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        if !readingSequence.isEmpty {
            return readingSequence.compactMap { byID[$0] }.filter { $0.kind != "VOLUME" }
        }
        return nodes.filter { node in
            guard node.kind != "VOLUME" else { return false }
            if isGallery {
                let parentBlank = node.parentID?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true
                return node.kind == "FOLDER" || (node.kind == "IMAGE" && parentBlank)
            } else {
                return node.kind != "FOLDER"
            }
        }
        .sorted { $0.order < $1.order }
    }

    public func resolveEpisodeNodeID(_ rawNodeID: String?) -> String? {
        guard let clean = rawNodeID?.trimmingCharacters(in: .whitespacesAndNewlines), !clean.isEmpty else {
            return nil
        }
        let readable = readableDirectoryNodes()
        if readable.contains(where: { $0.id == clean }) { return clean }
        if let matched = nodes.first(where: { $0.id == clean }),
           let parent = matched.parentID, !parent.isEmpty,
           readable.contains(where: { $0.id == parent }) {
            return parent
        }
        return clean
    }

    public func resolveComicPageID(_ rawNodeID: String?) -> String? {
        guard isGallery,
              let clean = rawNodeID?.trimmingCharacters(in: .whitespacesAndNewlines),
              !clean.isEmpty,
              let matched = nodes.first(where: { $0.id == clean }) else {
            return nil
        }
        let hasParent = !(matched.parentID?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        return (matched.kind == "IMAGE" && hasParent) ? matched.id : nil
    }

    public func resolveMediaURLString(mediaID: String?, endpoints: InkSiteEndpoints) -> String? {
        guard let clean = mediaID?.trimmingCharacters(in: .whitespacesAndNewlines), !clean.isEmpty else {
            return nil
        }
        guard !requiresWarning else { return nil }
        let idKey = clean.hasPrefix("med_") ? String(clean.dropFirst(4)) : clean
        if let delivery = mediaDelivery[clean] ?? mediaDelivery[idKey] {
            if delivery.display == "WARN_IMAGE" { return nil }
            guard delivery.display != "UNAVAILABLE", let url = delivery.url else { return nil }
            return endpoints.resolveMediaURLString(url, workID: id)
        }
        guard let url = mediaURLs[clean] ?? mediaURLs[idKey] else { return nil }
        return endpoints.resolveMediaURLString(url, workID: id)
    }

    public init(
        id: Int = 0,
        type: String = "MANUSCRIPT",
        visibility: String = "PUBLIC",
        isOwner: Bool = false,
        editionVersion: Int = 1,
        revisionID: Int = 1,
        metadata: InkWorkMetadataDTO = InkWorkMetadataDTO(),
        mediaMeta: [String: InkMediaMetaDTO] = [:],
        mediaDelivery: [String: InkMediaDeliveryDTO] = [:],
        mediaURLs: [String: String] = [:],
        supplementalPosition: String? = nil,
        aiLevel: String? = nil,
        nodes: [InkDirectoryNodeDTO] = [],
        reviews: [String: InkNodeReviewStatusDTO] = [:],
        moderation: InkNodeReviewStatusDTO = InkNodeReviewStatusDTO(level: "NORMAL", reason: nil),
        readingSequence: [String] = [],
        directorySequence: [String] = [],
        rights: InkWorkRightsDTO = InkWorkRightsDTO(),
        submittedAt: String? = nil,
        author: InkAuthorBriefDTO = InkAuthorBriefDTO(),
        rating: InkRatingSummaryDTO = InkRatingSummaryDTO(),
        stats: InkWorkStatsDTO = InkWorkStatsDTO(),
        chapterProgress: [String: InkChapterProgressDTO] = [:],
        favorite: Bool = false,
        coverURL: String? = nil,
        position: InkReadingPositionDTO? = nil,
        reading: InkReadingQualificationDTO? = nil,
        cursorSeq: Int64 = 0,
        readingEpoch: Int = 1,
        activeLocator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil,
        isCaughtUp: Bool = false
    ) {
        self.id = id
        self.type = type
        self.visibility = visibility
        self.isOwner = isOwner
        self.editionVersion = editionVersion
        self.revisionID = revisionID
        self.metadata = metadata
        self.mediaMeta = mediaMeta
        self.mediaDelivery = mediaDelivery
        self.mediaURLs = mediaURLs
        self.supplementalPosition = supplementalPosition
        self.aiLevel = aiLevel
        self.nodes = nodes
        self.reviews = reviews
        self.moderation = moderation
        self.readingSequence = readingSequence
        self.directorySequence = directorySequence
        self.rights = rights
        self.submittedAt = submittedAt
        self.author = author
        self.rating = rating
        self.stats = stats
        self.chapterProgress = chapterProgress
        self.favorite = favorite
        self.coverURL = coverURL
        self.position = position
        self.reading = reading
        self.cursorSeq = cursorSeq
        self.readingEpoch = readingEpoch
        self.activeLocator = activeLocator
        self.furthestLocator = furthestLocator
        self.isCaughtUp = isCaughtUp
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        supplementalWarnings = try c.decodeIfPresent([InkSupplementalWarningDTO].self, forKey: .supplementalWarnings) ?? []
        supplementalLimited = try c.decodeIfPresent(Bool.self, forKey: .supplementalLimited) ?? false
        offlineAllowed = try c.decodeIfPresent(Bool.self, forKey: .offlineAllowed) ?? false
        shelfWarning = try c.decodeIfPresent(Bool.self, forKey: .shelfWarning) ?? false
        protectedOfflineUntil = try c.decodeIfPresent(Int64.self, forKey: .protectedOfflineUntil)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "MANUSCRIPT"
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "PUBLIC"
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 1
        revisionID = try c.decodeIfPresent(Int.self, forKey: .revisionID) ?? 1
        metadata = try c.decodeIfPresent(InkWorkMetadataDTO.self, forKey: .metadata) ?? InkWorkMetadataDTO()
        mediaMeta = try c.decodeIfPresent([String: InkMediaMetaDTO].self, forKey: .mediaMeta) ?? [:]
        mediaDelivery = try c.decodeIfPresent([String: InkMediaDeliveryDTO].self, forKey: .mediaDelivery) ?? [:]
        mediaURLs = try c.decodeIfPresent([String: String].self, forKey: .mediaURLs) ?? [:]
        supplementalPosition = try c.decodeIfPresent(String.self, forKey: .supplementalPosition)
        aiLevel = try c.decodeIfPresent(String.self, forKey: .aiLevel)
        nodes = try c.decodeIfPresent([InkDirectoryNodeDTO].self, forKey: .nodes) ?? []
        reviews = try c.decodeIfPresent([String: InkNodeReviewStatusDTO].self, forKey: .reviews) ?? [:]
        moderation = try c.decodeIfPresent(InkNodeReviewStatusDTO.self, forKey: .moderation) ?? InkNodeReviewStatusDTO(level: "NORMAL", reason: nil)
        readingSequence = try c.decodeIfPresent([String].self, forKey: .readingSequence) ?? []
        directorySequence = try c.decodeIfPresent([String].self, forKey: .directorySequence) ?? []
        rights = try c.decodeIfPresent(InkWorkRightsDTO.self, forKey: .rights) ?? InkWorkRightsDTO()
        submittedAt = try c.decodeIfPresent(String.self, forKey: .submittedAt)
        author = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .author) ?? InkAuthorBriefDTO()
        rating = try c.decodeIfPresent(InkRatingSummaryDTO.self, forKey: .rating) ?? InkRatingSummaryDTO()
        stats = try c.decodeIfPresent(InkWorkStatsDTO.self, forKey: .stats) ?? InkWorkStatsDTO()
        chapterProgress = try c.decodeIfPresent([String: InkChapterProgressDTO].self, forKey: .chapterProgress) ?? [:]
        favorite = try c.decodeIfPresent(Bool.self, forKey: .favorite) ?? false
        coverURL = try c.decodeIfPresent(String.self, forKey: .coverURL)
        coverDelivery = try c.decodeIfPresent(InkMediaDeliveryDTO.self, forKey: .coverDelivery)
        position = try c.decodeIfPresent(InkReadingPositionDTO.self, forKey: .position)
        reading = try c.decodeIfPresent(InkReadingQualificationDTO.self, forKey: .reading)
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        isCaughtUp = try c.decodeIfPresent(Bool.self, forKey: .isCaughtUp) ?? false
    }
}

// MARK: - Reader Node Content (Body Format v2 + Comic Pages + Heartbeat)

public struct InkTextMarksDTO: Codable, Equatable, Sendable {
    public var bold: Bool
    public var italic: Bool
    public var underline: Bool
    public var strike: Bool
    public var color: String?
    public var font: String?

    public init(
        bold: Bool = false,
        italic: Bool = false,
        underline: Bool = false,
        strike: Bool = false,
        color: String? = nil,
        font: String? = nil
    ) {
        self.bold = bold
        self.italic = italic
        self.underline = underline
        self.strike = strike
        self.color = color
        self.font = font
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bold = try c.decodeIfPresent(Bool.self, forKey: .bold) ?? false
        italic = try c.decodeIfPresent(Bool.self, forKey: .italic) ?? false
        underline = try c.decodeIfPresent(Bool.self, forKey: .underline) ?? false
        strike = try c.decodeIfPresent(Bool.self, forKey: .strike) ?? false
        color = try c.decodeIfPresent(String.self, forKey: .color)
        font = try c.decodeIfPresent(String.self, forKey: .font)
    }
}

public struct InkTextRunDTO: Codable, Equatable, Sendable {
    public var text: String
    public var marks: InkTextMarksDTO?

    public init(text: String = "", marks: InkTextMarksDTO? = nil) {
        self.text = text
        self.marks = marks
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        marks = try c.decodeIfPresent(InkTextMarksDTO.self, forKey: .marks)
    }
}

public struct InkBodyBlockDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var type: String // text | image | divider
    public var style: String? // nil | heading | quote
    public var level: Int? // 2 | 3
    public var runs: [InkTextRunDTO]
    public var mediaID: String?
    public var caption: String?
    public var alt: String?

    enum CodingKeys: String, CodingKey {
        case id, type, style, level, runs, caption, alt
        case mediaID = "media_id"
    }

    public func plainText() -> String {
        runs.map(\.text).joined()
    }

    public init(
        id: String = "",
        type: String = "text",
        style: String? = nil,
        level: Int? = nil,
        runs: [InkTextRunDTO] = [],
        mediaID: String? = nil,
        caption: String? = nil,
        alt: String? = nil
    ) {
        self.id = id
        self.type = type
        self.style = style
        self.level = level
        self.runs = runs
        self.mediaID = mediaID
        self.caption = caption
        self.alt = alt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "text"
        style = try c.decodeIfPresent(String.self, forKey: .style)
        level = try c.decodeIfPresent(Int.self, forKey: .level)
        runs = try c.decodeIfPresent([InkTextRunDTO].self, forKey: .runs) ?? []
        mediaID = try c.decodeIfPresent(String.self, forKey: .mediaID)
        caption = try c.decodeIfPresent(String.self, forKey: .caption)
        alt = try c.decodeIfPresent(String.self, forKey: .alt)
    }
}

public struct InkNodePayloadDTO: Codable, Equatable, Sendable {
    public var id: String
    public var space: String
    public var kind: String
    public var parentID: String?
    public var name: String
    public var formatVersion: Int
    public var publication: InkNodePublicationDTO?
    public var blocks: [InkBodyBlockDTO]

    enum CodingKeys: String, CodingKey {
        case id, space, kind, name, publication, blocks
        case parentID = "parent_id"
        case formatVersion = "format_version"
    }

    public init(
        id: String = "",
        space: String = "BODY",
        kind: String = "CHAPTER",
        parentID: String? = nil,
        name: String = "",
        formatVersion: Int = 2,
        publication: InkNodePublicationDTO? = nil,
        blocks: [InkBodyBlockDTO] = []
    ) {
        self.id = id
        self.space = space
        self.kind = kind
        self.parentID = parentID
        self.name = name
        self.formatVersion = formatVersion
        self.publication = publication
        self.blocks = blocks
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        space = try c.decodeIfPresent(String.self, forKey: .space) ?? "BODY"
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "CHAPTER"
        parentID = try c.decodeIfPresent(String.self, forKey: .parentID)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        formatVersion = try c.decodeIfPresent(Int.self, forKey: .formatVersion) ?? 1
        publication = try c.decodeIfPresent(InkNodePublicationDTO.self, forKey: .publication)
        blocks = try c.decodeIfPresent([InkBodyBlockDTO].self, forKey: .blocks) ?? []
    }
}

public struct InkComicPageDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var name: String
    public var mediaID: String
    public var caption: String?
    public var alt: String?
    public var width: Int?
    public var height: Int?
    public var url: String?

    enum CodingKeys: String, CodingKey {
        case id, name, caption, alt, width, height, url
        case mediaID = "media_id"
    }

    public init(
        id: String = "",
        name: String = "",
        mediaID: String = "",
        caption: String? = nil,
        alt: String? = nil,
        width: Int? = nil,
        height: Int? = nil,
        url: String? = nil
    ) {
        self.id = id
        self.name = name
        self.mediaID = mediaID
        self.caption = caption
        self.alt = alt
        self.width = width
        self.height = height
        self.url = url
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        mediaID = try c.decodeIfPresent(String.self, forKey: .mediaID) ?? ""
        caption = try c.decodeIfPresent(String.self, forKey: .caption)
        alt = try c.decodeIfPresent(String.self, forKey: .alt)
        width = try c.decodeIfPresent(Int.self, forKey: .width)
        height = try c.decodeIfPresent(Int.self, forKey: .height)
        url = try c.decodeIfPresent(String.self, forKey: .url)
    }
}

public struct InkReadingUnitDTO: Codable, Equatable, Sendable {
    public var id: String
    public var blockID: String?
    public var nodeID: String?
    public var weight: Double

    enum CodingKeys: String, CodingKey {
        case id, weight
        case blockID = "block_id"
        case nodeID = "node_id"
    }

    public init(id: String = "", blockID: String? = nil, nodeID: String? = nil, weight: Double = 1.0) {
        self.id = id
        self.blockID = blockID
        self.nodeID = nodeID
        self.weight = weight
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        blockID = try c.decodeIfPresent(String.self, forKey: .blockID)
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID)
        weight = try c.decodeIfPresent(Double.self, forKey: .weight) ?? 1.0
    }
}

public struct InkNodeCommentCountsDTO: Codable, Equatable, Sendable {
    public var chapter: Int
    public var blocks: [String: Int]
    public var images: [String: Int]

    public init(chapter: Int = 0, blocks: [String: Int] = [:], images: [String: Int] = [:]) {
        self.chapter = chapter
        self.blocks = blocks
        self.images = images
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        chapter = try c.decodeIfPresent(Int.self, forKey: .chapter) ?? 0
        blocks = try c.decodeIfPresent([String: Int].self, forKey: .blocks) ?? [:]
        images = try c.decodeIfPresent([String: Int].self, forKey: .images) ?? [:]
    }
}

public struct InkNodeDetailDTO: Codable, Equatable, Sendable {
    public var editionVersion: Int
    public var revisionID: Int
    public var redirectNodeID: String?
    public var pageID: String?
    public var node: InkNodePayloadDTO
    public var review: InkNodeReviewStatusDTO
    public var pages: [InkComicPageDTO]
    public var units: [InkReadingUnitDTO]
    public var commentCounts: InkNodeCommentCountsDTO
    public var mediaMeta: [String: InkMediaMetaDTO]
    public var mediaDelivery: [String: InkMediaDeliveryDTO]
    public var mediaURLs: [String: String]
    public var previous: String?
    public var next: String?

    public var accessState: String?
    public var warningChallenge: String?
    public var warningMessage: String?
    public var requiresWarning: Bool {
        if let accessState { return accessState != "ALLOW" }
        return limited || review.level == "LIMITED"
    }

    public var limited = false
    public var permitsOffline: Bool {
        accessState == "ALLOW" && !limited && warningChallenge == nil &&
            !mediaDelivery.values.contains(where: { $0.warningChallenge != nil }) &&
            !["LIMITED", "BANNED", "HIDDEN"].contains(review.level)
    }

    // Explicit downloads never grant permission to keep excerpts or prefetch neighbors.
    public func permitsDownload(in work: InkWorkDetailDTO) -> Bool {
        guard work.editionVersion == editionVersion, work.canDownload(node.id), redirectNodeID == nil else { return false }
        if !work.hasProtectedDownload { return permitsOffline }
        return accessState == "ALLOW" && warningChallenge == nil &&
            !mediaDelivery.values.contains(where: { $0.warningChallenge != nil }) &&
            !["BANNED", "HIDDEN"].contains(review.level) && review.accessState != "WARNING"
    }

    public func resolvePageURL(_ page: InkComicPageDTO, workID: Int, endpoints: InkSiteEndpoints) -> String? {
        guard !requiresWarning else { return nil }
        if mediaDelivery.isEmpty && mediaURLs.isEmpty, let raw = page.url,
           let url = endpoints.resolveMediaURLString(raw, workID: workID),
           url.hasPrefix(endpoints.apiV1Base + "/ink/works/\(workID)/media/") { return url }
        return resolveMediaURLString(workID: workID, mediaID: page.mediaID, endpoints: endpoints)
    }

    enum CodingKeys: String, CodingKey {
        case accessState = "access_state"
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case limited
        case node, review, pages, units, previous, next
        case editionVersion = "edition_version"
        case revisionID = "revision_id"
        case redirectNodeID = "redirect_node_id"
        case pageID = "page_id"
        case commentCounts = "comment_counts"
        case mediaMeta = "media_meta"
        case mediaDelivery = "media_delivery"
        case mediaURLs = "media_urls"
    }

    public func resolveMediaURLString(workID: Int, mediaID: String, endpoints: InkSiteEndpoints) -> String? {
        let clean = mediaID.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return nil }
        guard !requiresWarning else { return nil }
        let idKey = clean.hasPrefix("med_") ? String(clean.dropFirst(4)) : clean
        if let delivery = mediaDelivery[clean] ?? mediaDelivery[idKey] {
            if delivery.display == "WARN_IMAGE" { return nil }
            guard delivery.display != "UNAVAILABLE", let url = delivery.url else { return nil }
            return endpoints.resolveMediaURLString(url, workID: workID)
        }
        guard let url = mediaURLs[clean] ?? mediaURLs[idKey] else { return nil }
        return endpoints.resolveMediaURLString(url, workID: workID)
    }

    public init(
        editionVersion: Int = 1,
        revisionID: Int = 1,
        redirectNodeID: String? = nil,
        pageID: String? = nil,
        node: InkNodePayloadDTO = InkNodePayloadDTO(),
        review: InkNodeReviewStatusDTO = InkNodeReviewStatusDTO(),
        pages: [InkComicPageDTO] = [],
        units: [InkReadingUnitDTO] = [],
        commentCounts: InkNodeCommentCountsDTO = InkNodeCommentCountsDTO(),
        mediaMeta: [String: InkMediaMetaDTO] = [:],
        mediaDelivery: [String: InkMediaDeliveryDTO] = [:],
        mediaURLs: [String: String] = [:],
        previous: String? = nil,
        next: String? = nil
    ) {
        self.editionVersion = editionVersion
        self.revisionID = revisionID
        self.redirectNodeID = redirectNodeID
        self.pageID = pageID
        self.node = node
        self.review = review
        self.pages = pages
        self.units = units
        self.commentCounts = commentCounts
        self.mediaMeta = mediaMeta
        self.mediaDelivery = mediaDelivery
        self.mediaURLs = mediaURLs
        self.previous = previous
        self.next = next
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 1
        revisionID = try c.decodeIfPresent(Int.self, forKey: .revisionID) ?? 1
        redirectNodeID = try c.decodeIfPresent(String.self, forKey: .redirectNodeID)
        pageID = try c.decodeIfPresent(String.self, forKey: .pageID)
        node = try c.decodeIfPresent(InkNodePayloadDTO.self, forKey: .node) ?? InkNodePayloadDTO()
        review = try c.decodeIfPresent(InkNodeReviewStatusDTO.self, forKey: .review) ?? InkNodeReviewStatusDTO()
        pages = try c.decodeIfPresent([InkComicPageDTO].self, forKey: .pages) ?? []
        units = try c.decodeIfPresent([InkReadingUnitDTO].self, forKey: .units) ?? []
        commentCounts = try c.decodeIfPresent(InkNodeCommentCountsDTO.self, forKey: .commentCounts) ?? InkNodeCommentCountsDTO()
        mediaMeta = try c.decodeIfPresent([String: InkMediaMetaDTO].self, forKey: .mediaMeta) ?? [:]
        mediaDelivery = try c.decodeIfPresent([String: InkMediaDeliveryDTO].self, forKey: .mediaDelivery) ?? [:]
        mediaURLs = try c.decodeIfPresent([String: String].self, forKey: .mediaURLs) ?? [:]
        previous = try c.decodeIfPresent(String.self, forKey: .previous)
        next = try c.decodeIfPresent(String.self, forKey: .next)
    }
}

public struct InkNodesBatchDTO: Codable, Equatable, Sendable {
    public var editionVersion: Int
    public var revisionID: Int
    public var total: Int
    public var hasMore: Bool
    public var nextOffset: Int?
    public var nodes: [String: InkNodeDetailDTO]
    public var mediaMeta: [String: InkMediaMetaDTO]
    public var mediaDelivery: [String: InkMediaDeliveryDTO]
    public var mediaURLs: [String: String]

    enum CodingKeys: String, CodingKey {
        case total, nodes
        case editionVersion = "edition_version"
        case revisionID = "revision_id"
        case hasMore = "has_more"
        case nextOffset = "next_offset"
        case mediaMeta = "media_meta"
        case mediaDelivery = "media_delivery"
        case mediaURLs = "media_urls"
    }

    public init(
        editionVersion: Int = 1,
        revisionID: Int = 1,
        total: Int = 0,
        hasMore: Bool = false,
        nextOffset: Int? = nil,
        nodes: [String: InkNodeDetailDTO] = [:],
        mediaMeta: [String: InkMediaMetaDTO] = [:],
        mediaDelivery: [String: InkMediaDeliveryDTO] = [:],
        mediaURLs: [String: String] = [:]
    ) {
        self.editionVersion = editionVersion
        self.revisionID = revisionID
        self.total = total
        self.hasMore = hasMore
        self.nextOffset = nextOffset
        self.nodes = nodes
        self.mediaMeta = mediaMeta
        self.mediaDelivery = mediaDelivery
        self.mediaURLs = mediaURLs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 1
        revisionID = try c.decodeIfPresent(Int.self, forKey: .revisionID) ?? 1
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
        hasMore = try c.decodeIfPresent(Bool.self, forKey: .hasMore) ?? false
        nextOffset = try c.decodeIfPresent(Int.self, forKey: .nextOffset)
        nodes = try c.decodeIfPresent([String: InkNodeDetailDTO].self, forKey: .nodes) ?? [:]
        mediaMeta = try c.decodeIfPresent([String: InkMediaMetaDTO].self, forKey: .mediaMeta) ?? [:]
        mediaDelivery = try c.decodeIfPresent([String: InkMediaDeliveryDTO].self, forKey: .mediaDelivery) ?? [:]
        mediaURLs = try c.decodeIfPresent([String: String].self, forKey: .mediaURLs) ?? [:]
    }
}

public struct InkBookmarkDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int64
    public var workID: Int
    public var nodeID: String
    public var blockID: String?
    public var charOffset: Int
    public var pageID: String?
    public var pageIndex: Int?
    public var progressRatio: Double
    public var chapterTitle: String
    public var excerpt: String
    public var createdAt: String?
    public var updatedAt: String?
    public var localOnly: Bool

    enum CodingKeys: String, CodingKey {
        case id, excerpt, localOnly
        case workID = "work_id"
        case nodeID = "node_id"
        case blockID = "block_id"
        case charOffset = "char_offset"
        case pageID = "page_id"
        case pageIndex = "page_index"
        case progressRatio = "progress_ratio"
        case chapterTitle = "chapter_title"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    public init(
        id: Int64 = 0,
        workID: Int = 0,
        nodeID: String = "",
        blockID: String? = nil,
        charOffset: Int = 0,
        pageID: String? = nil,
        pageIndex: Int? = nil,
        progressRatio: Double = 0.0,
        chapterTitle: String = "",
        excerpt: String = "",
        createdAt: String? = nil,
        updatedAt: String? = nil,
        localOnly: Bool = false
    ) {
        self.id = id
        self.workID = workID
        self.nodeID = nodeID
        self.blockID = blockID
        self.charOffset = charOffset
        self.pageID = pageID
        self.pageIndex = pageIndex
        self.progressRatio = progressRatio
        self.chapterTitle = chapterTitle
        self.excerpt = excerpt
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.localOnly = localOnly
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID) ?? ""
        blockID = try c.decodeIfPresent(String.self, forKey: .blockID)
        charOffset = try c.decodeIfPresent(Int.self, forKey: .charOffset) ?? 0
        pageID = try c.decodeIfPresent(String.self, forKey: .pageID)
        pageIndex = try c.decodeIfPresent(Int.self, forKey: .pageIndex)
        progressRatio = try c.decodeIfPresent(Double.self, forKey: .progressRatio) ?? 0.0
        chapterTitle = try c.decodeIfPresent(String.self, forKey: .chapterTitle) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt) ?? ""
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        localOnly = try c.decodeIfPresent(Bool.self, forKey: .localOnly) ?? false
    }
}

public struct InkBookmarksResponseDTO: Codable, Equatable, Sendable {
    public var bookmarks: [InkBookmarkDTO]

    public init(bookmarks: [InkBookmarkDTO] = []) {
        self.bookmarks = bookmarks
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bookmarks = try c.decodeIfPresent([InkBookmarkDTO].self, forKey: .bookmarks) ?? []
    }
}

public struct InkCreateBookmarkRequest: Codable, Equatable, Sendable {
    public var nodeID: String
    public var blockID: String?
    public var charOffset: Int
    public var pageID: String?
    public var pageIndex: Int?
    public var progressRatio: Double
    public var chapterTitle: String
    public var excerpt: String

    enum CodingKeys: String, CodingKey {
        case excerpt
        case nodeID = "node_id"
        case blockID = "block_id"
        case charOffset = "char_offset"
        case pageID = "page_id"
        case pageIndex = "page_index"
        case progressRatio = "progress_ratio"
        case chapterTitle = "chapter_title"
    }

    public init(
        nodeID: String,
        blockID: String? = nil,
        charOffset: Int = 0,
        pageID: String? = nil,
        pageIndex: Int? = nil,
        progressRatio: Double = 0.0,
        chapterTitle: String = "",
        excerpt: String = ""
    ) {
        self.nodeID = nodeID
        self.blockID = blockID
        self.charOffset = charOffset
        self.pageID = pageID
        self.pageIndex = pageIndex
        self.progressRatio = progressRatio
        self.chapterTitle = chapterTitle
        self.excerpt = excerpt
    }
}

public struct InkCreateBookmarkResponseDTO: Codable, Equatable, Sendable {
    public var bookmark: InkBookmarkDTO
    public var created: Bool

    public init(bookmark: InkBookmarkDTO = InkBookmarkDTO(), created: Bool = true) {
        self.bookmark = bookmark
        self.created = created
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bookmark = try c.decodeIfPresent(InkBookmarkDTO.self, forKey: .bookmark) ?? InkBookmarkDTO()
        created = try c.decodeIfPresent(Bool.self, forKey: .created) ?? true
    }
}

public struct InkReaderBundleDTO: Codable, Equatable, Sendable {
    public var work: InkWorkDetailDTO
    public var node: InkNodeDetailDTO?
    public var resolvedNodeID: String?
    public var bookmarks: [InkBookmarkDTO]

    enum CodingKeys: String, CodingKey {
        case work, node, bookmarks
        case resolvedNodeID = "resolved_node_id"
    }

    public init(
        work: InkWorkDetailDTO = InkWorkDetailDTO(),
        node: InkNodeDetailDTO? = nil,
        resolvedNodeID: String? = nil,
        bookmarks: [InkBookmarkDTO] = []
    ) {
        self.work = work
        self.node = node
        self.resolvedNodeID = resolvedNodeID
        self.bookmarks = bookmarks
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        work = try c.decodeIfPresent(InkWorkDetailDTO.self, forKey: .work) ?? InkWorkDetailDTO()
        node = try c.decodeIfPresent(InkNodeDetailDTO.self, forKey: .node)
        resolvedNodeID = try c.decodeIfPresent(String.self, forKey: .resolvedNodeID)
        bookmarks = try c.decodeIfPresent([InkBookmarkDTO].self, forKey: .bookmarks) ?? []
    }
}

// MARK: - Reading Session, Sync & Conflict DTOs

public struct InkReadingOpenDTO: Codable, Equatable, Sendable {
    public var id: String
    public var sessionID: String?
    public var editionVersion: Int?
    public var revisionID: Int?
    public var sequence: Int
    public var serverTimeMs: Int64?
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var position: InkReadingPositionDTO?
    public var reading: InkReadingQualificationDTO?

    enum CodingKeys: String, CodingKey {
        case id, sequence, position, reading
        case sessionID = "session_id"
        case editionVersion = "edition_version"
        case revisionID = "revision_id"
        case serverTimeMs = "server_time_ms"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
    }

    public var resolvedSessionID: String {
        if let s = sessionID, !s.isEmpty { return s }
        return id
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        sessionID = try c.decodeIfPresent(String.self, forKey: .sessionID)
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion)
        revisionID = try c.decodeIfPresent(Int.self, forKey: .revisionID)
        sequence = try c.decodeIfPresent(Int.self, forKey: .sequence) ?? 0
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs)
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        position = try c.decodeIfPresent(InkReadingPositionDTO.self, forKey: .position)
        reading = try c.decodeIfPresent(InkReadingQualificationDTO.self, forKey: .reading)
    }
}

public struct InkReadingHeartbeatResponseDTO: Codable, Equatable, Sendable {
    public var ok: Bool
    public var duplicate: Bool
    public var sequence: Int
    public var serverTimeMs: Int64?
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var reading: InkReadingQualificationDTO?

    enum CodingKeys: String, CodingKey {
        case ok, duplicate, sequence, reading
        case serverTimeMs = "server_time_ms"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ok = try c.decodeIfPresent(Bool.self, forKey: .ok) ?? true
        duplicate = try c.decodeIfPresent(Bool.self, forKey: .duplicate) ?? false
        sequence = try c.decodeIfPresent(Int.self, forKey: .sequence) ?? 0
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs)
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        reading = try c.decodeIfPresent(InkReadingQualificationDTO.self, forKey: .reading)
    }
}

public struct InkDeviceSummaryDTO: Codable, Equatable, Sendable {
    public var deviceID: String
    public var deviceName: String
    public var platform: String

    enum CodingKeys: String, CodingKey {
        case platform
        case deviceID = "device_id"
        case deviceName = "device_name"
    }

    public init(deviceID: String = "", deviceName: String = "", platform: String = "unknown") {
        self.deviceID = deviceID
        self.deviceName = deviceName
        self.platform = platform
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        deviceID = try c.decodeIfPresent(String.self, forKey: .deviceID) ?? ""
        deviceName = try c.decodeIfPresent(String.self, forKey: .deviceName) ?? ""
        platform = try c.decodeIfPresent(String.self, forKey: .platform) ?? "unknown"
    }
}

public struct InkOtherActiveDeviceDTO: Codable, Equatable, Sendable {
    public var deviceID: String
    public var deviceName: String
    public var platform: String
    public var readingEpoch: Int
    public var intent: String
    public var locator: InkCanonicalLocatorDTO?
    public var calibratedAt: String?
    public var updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case platform, intent, locator
        case deviceID = "device_id"
        case deviceName = "device_name"
        case readingEpoch = "reading_epoch"
        case calibratedAt = "calibrated_at"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        deviceID = try c.decodeIfPresent(String.self, forKey: .deviceID) ?? ""
        deviceName = try c.decodeIfPresent(String.self, forKey: .deviceName) ?? ""
        platform = try c.decodeIfPresent(String.self, forKey: .platform) ?? "unknown"
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        intent = try c.decodeIfPresent(String.self, forKey: .intent) ?? "LINEAR_READ"
        locator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .locator)
        calibratedAt = try c.decodeIfPresent(String.self, forKey: .calibratedAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct InkReadingConflictDTO: Codable, Equatable, Sendable {
    public var reason: String
    public var local: InkCanonicalLocatorDTO?
    public var remote: InkCanonicalLocatorDTO?
    public var remoteDeviceID: String?
    public var remoteDeviceName: String
    public var remoteCursorSeq: Int64
    public var remoteEpoch: Int
    public var remoteUpdatedAt: String?

    enum CodingKeys: String, CodingKey {
        case reason, local, remote
        case remoteDeviceID = "remote_device_id"
        case remoteDeviceName = "remote_device_name"
        case remoteCursorSeq = "remote_cursor_seq"
        case remoteEpoch = "remote_epoch"
        case remoteUpdatedAt = "remote_updated_at"
    }

    public init(
        reason: String = "DIVERGENT_INTENT",
        local: InkCanonicalLocatorDTO? = nil,
        remote: InkCanonicalLocatorDTO? = nil,
        remoteDeviceID: String? = nil,
        remoteDeviceName: String = "",
        remoteCursorSeq: Int64 = 0,
        remoteEpoch: Int = 1,
        remoteUpdatedAt: String? = nil
    ) {
        self.reason = reason
        self.local = local
        self.remote = remote
        self.remoteDeviceID = remoteDeviceID
        self.remoteDeviceName = remoteDeviceName
        self.remoteCursorSeq = remoteCursorSeq
        self.remoteEpoch = remoteEpoch
        self.remoteUpdatedAt = remoteUpdatedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? "DIVERGENT_INTENT"
        local = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .local)
        remote = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .remote)
        remoteDeviceID = try c.decodeIfPresent(String.self, forKey: .remoteDeviceID)
        remoteDeviceName = try c.decodeIfPresent(String.self, forKey: .remoteDeviceName) ?? ""
        remoteCursorSeq = try c.decodeIfPresent(Int64.self, forKey: .remoteCursorSeq) ?? 0
        remoteEpoch = try c.decodeIfPresent(Int.self, forKey: .remoteEpoch) ?? 1
        remoteUpdatedAt = try c.decodeIfPresent(String.self, forKey: .remoteUpdatedAt)
    }
}

public struct InkReadingStateDTO: Codable, Equatable, Sendable {
    public var workID: Int
    public var editionVersion: Int
    public var serverTimeMs: Int64
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var position: InkReadingPositionDTO?
    public var lastDevice: InkDeviceSummaryDTO?
    public var lastIntent: String
    public var lastReadAt: String?
    public var historyClearedAt: String?
    public var hiddenFromHistory: Bool
    public var otherActiveDevices: [InkOtherActiveDeviceDTO]
    public var reading: InkReadingQualificationDTO?

    enum CodingKeys: String, CodingKey {
        case position, reading
        case workID = "work_id"
        case editionVersion = "edition_version"
        case serverTimeMs = "server_time_ms"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
        case lastDevice = "last_device"
        case lastIntent = "last_intent"
        case lastReadAt = "last_read_at"
        case historyClearedAt = "history_cleared_at"
        case hiddenFromHistory = "hidden_from_history"
        case otherActiveDevices = "other_active_devices"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 0
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs) ?? 0
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        position = try c.decodeIfPresent(InkReadingPositionDTO.self, forKey: .position)
        lastDevice = try c.decodeIfPresent(InkDeviceSummaryDTO.self, forKey: .lastDevice)
        lastIntent = try c.decodeIfPresent(String.self, forKey: .lastIntent) ?? "LINEAR_READ"
        lastReadAt = try c.decodeIfPresent(String.self, forKey: .lastReadAt)
        historyClearedAt = try c.decodeIfPresent(String.self, forKey: .historyClearedAt)
        hiddenFromHistory = try c.decodeIfPresent(Bool.self, forKey: .hiddenFromHistory) ?? false
        otherActiveDevices = try c.decodeIfPresent([InkOtherActiveDeviceDTO].self, forKey: .otherActiveDevices) ?? []
        reading = try c.decodeIfPresent(InkReadingQualificationDTO.self, forKey: .reading)
    }
}

public struct InkChapterDeltaRequest: Codable, Equatable, Sendable {
    public var nodeID: String
    public var maxCoverage: Int
    public var activeSeconds: Int
    public var completed: Bool

    enum CodingKeys: String, CodingKey {
        case completed
        case nodeID = "node_id"
        case maxCoverage = "max_coverage"
        case activeSeconds = "active_seconds"
    }

    public init(nodeID: String, maxCoverage: Int = 0, activeSeconds: Int = 0, completed: Bool = false) {
        self.nodeID = nodeID
        self.maxCoverage = maxCoverage
        self.activeSeconds = activeSeconds
        self.completed = completed
    }
}

public struct InkReadingSyncMetricsRequest: Codable, Equatable, Sendable {
    public var activeMs: Int64
    public var pageTurns: Int
    public var offline: Bool

    enum CodingKeys: String, CodingKey {
        case offline
        case activeMs = "active_ms"
        case pageTurns = "page_turns"
    }

    public init(activeMs: Int64 = 0, pageTurns: Int = 0, offline: Bool = false) {
        self.activeMs = activeMs
        self.pageTurns = pageTurns
        self.offline = offline
    }
}

public struct InkReadingSyncTimingRequest: Codable, Equatable, Sendable {
    public var calibratedAtMs: Int64
    public var clockConfidence: String

    enum CodingKeys: String, CodingKey {
        case calibratedAtMs = "calibrated_at_ms"
        case clockConfidence = "clock_confidence"
    }

    public init(calibratedAtMs: Int64, clockConfidence: String = "HIGH") {
        self.calibratedAtMs = calibratedAtMs
        self.clockConfidence = clockConfidence
    }
}

public struct InkReadingSyncRequest: Codable, Equatable, Sendable {
    public var opID: String?
    public var deviceID: String?
    public var deviceName: String?
    public var platform: String
    public var mutationSeq: Int64
    public var editionVersion: Int
    public var readingEpoch: Int
    public var baseCursorSeq: Int64
    public var baseLocator: InkCanonicalLocatorDTO?
    public var localChanged: Bool
    public var intent: String
    public var locator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var metrics: InkReadingSyncMetricsRequest
    public var timing: InkReadingSyncTimingRequest?
    public var chapterDeltas: [InkChapterDeltaRequest]

    enum CodingKeys: String, CodingKey {
        case platform, intent, locator, metrics, timing
        case opID = "op_id"
        case deviceID = "device_id"
        case deviceName = "device_name"
        case mutationSeq = "mutation_seq"
        case editionVersion = "edition_version"
        case readingEpoch = "reading_epoch"
        case baseCursorSeq = "base_cursor_seq"
        case baseLocator = "base_locator"
        case localChanged = "local_changed"
        case furthestLocator = "furthest_locator"
        case chapterDeltas = "chapter_deltas"
    }

    public init(
        opID: String? = nil,
        deviceID: String? = nil,
        deviceName: String? = "iOS",
        platform: String = "ios",
        mutationSeq: Int64 = 0,
        editionVersion: Int = 0,
        readingEpoch: Int = 1,
        baseCursorSeq: Int64 = 0,
        baseLocator: InkCanonicalLocatorDTO? = nil,
        localChanged: Bool = true,
        intent: String = "LINEAR_READ",
        locator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil,
        metrics: InkReadingSyncMetricsRequest = InkReadingSyncMetricsRequest(),
        timing: InkReadingSyncTimingRequest? = nil,
        chapterDeltas: [InkChapterDeltaRequest] = []
    ) {
        self.opID = opID
        self.deviceID = deviceID
        self.deviceName = deviceName
        self.platform = platform
        self.mutationSeq = mutationSeq
        self.editionVersion = editionVersion
        self.readingEpoch = readingEpoch
        self.baseCursorSeq = baseCursorSeq
        self.baseLocator = baseLocator
        self.localChanged = localChanged
        self.intent = intent
        self.locator = locator
        self.furthestLocator = furthestLocator
        self.metrics = metrics
        self.timing = timing
        self.chapterDeltas = chapterDeltas
    }
}

public struct InkReadingSyncBatchItemRequest: Codable, Equatable, Sendable {
    public var workID: Int
    public var opID: String?
    public var deviceID: String?
    public var deviceName: String?
    public var platform: String
    public var mutationSeq: Int64
    public var editionVersion: Int
    public var readingEpoch: Int
    public var baseCursorSeq: Int64
    public var baseLocator: InkCanonicalLocatorDTO?
    public var localChanged: Bool
    public var intent: String
    public var locator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var metrics: InkReadingSyncMetricsRequest
    public var timing: InkReadingSyncTimingRequest?
    public var chapterDeltas: [InkChapterDeltaRequest]

    enum CodingKeys: String, CodingKey {
        case platform, intent, locator, metrics, timing
        case workID = "work_id"
        case opID = "op_id"
        case deviceID = "device_id"
        case deviceName = "device_name"
        case mutationSeq = "mutation_seq"
        case editionVersion = "edition_version"
        case readingEpoch = "reading_epoch"
        case baseCursorSeq = "base_cursor_seq"
        case baseLocator = "base_locator"
        case localChanged = "local_changed"
        case furthestLocator = "furthest_locator"
        case chapterDeltas = "chapter_deltas"
    }

    public init(
        workID: Int,
        opID: String? = nil,
        deviceID: String? = nil,
        deviceName: String? = "iOS",
        platform: String = "ios",
        mutationSeq: Int64 = 0,
        editionVersion: Int = 0,
        readingEpoch: Int = 1,
        baseCursorSeq: Int64 = 0,
        baseLocator: InkCanonicalLocatorDTO? = nil,
        localChanged: Bool = true,
        intent: String = "LINEAR_READ",
        locator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil,
        metrics: InkReadingSyncMetricsRequest = InkReadingSyncMetricsRequest(),
        timing: InkReadingSyncTimingRequest? = nil,
        chapterDeltas: [InkChapterDeltaRequest] = []
    ) {
        self.workID = workID
        self.opID = opID
        self.deviceID = deviceID
        self.deviceName = deviceName
        self.platform = platform
        self.mutationSeq = mutationSeq
        self.editionVersion = editionVersion
        self.readingEpoch = readingEpoch
        self.baseCursorSeq = baseCursorSeq
        self.baseLocator = baseLocator
        self.localChanged = localChanged
        self.intent = intent
        self.locator = locator
        self.furthestLocator = furthestLocator
        self.metrics = metrics
        self.timing = timing
        self.chapterDeltas = chapterDeltas
    }
}

public struct InkReadingSyncBatchRequest: Codable, Equatable, Sendable {
    public var deviceID: String?
    public var deviceName: String?
    public var platform: String
    public var items: [InkReadingSyncBatchItemRequest]

    enum CodingKeys: String, CodingKey {
        case platform, items
        case deviceID = "device_id"
        case deviceName = "device_name"
    }

    public init(
        deviceID: String? = nil,
        deviceName: String? = "iOS",
        platform: String = "ios",
        items: [InkReadingSyncBatchItemRequest] = []
    ) {
        self.deviceID = deviceID
        self.deviceName = deviceName
        self.platform = platform
        self.items = items
    }
}

public struct InkReadingSyncResponseDTO: Codable, Equatable, Sendable {
    public var workID: Int
    public var editionVersion: Int
    public var serverTimeMs: Int64
    public var status: String
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var position: InkReadingPositionDTO?
    public var lastDevice: InkDeviceSummaryDTO?
    public var winner: String?
    public var silent: Bool
    public var keepLocalView: Bool
    public var undoLocator: InkCanonicalLocatorDTO?
    public var conflict: InkReadingConflictDTO?
    public var auditedOfflineSeconds: Int
    public var unlockedCharacters: [String]
    public var reading: InkReadingQualificationDTO?
    public var replayed: Bool
    public var error: String?

    enum CodingKeys: String, CodingKey {
        case status, position, winner, silent, conflict, reading, replayed, error
        case workID = "work_id"
        case editionVersion = "edition_version"
        case serverTimeMs = "server_time_ms"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
        case lastDevice = "last_device"
        case keepLocalView = "keep_local_view"
        case undoLocator = "undo_locator"
        case auditedOfflineSeconds = "audited_offline_seconds"
        case unlockedCharacters = "unlocked_characters"
    }

    public init(
        workID: Int = 0,
        editionVersion: Int = 0,
        serverTimeMs: Int64 = 0,
        status: String = "ACCEPTED",
        cursorSeq: Int64 = 0,
        readingEpoch: Int = 1,
        activeLocator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil,
        position: InkReadingPositionDTO? = nil,
        lastDevice: InkDeviceSummaryDTO? = nil,
        winner: String? = nil,
        silent: Bool = true,
        keepLocalView: Bool = false,
        undoLocator: InkCanonicalLocatorDTO? = nil,
        conflict: InkReadingConflictDTO? = nil,
        auditedOfflineSeconds: Int = 0,
        unlockedCharacters: [String] = [],
        reading: InkReadingQualificationDTO? = nil,
        replayed: Bool = false,
        error: String? = nil
    ) {
        self.workID = workID
        self.editionVersion = editionVersion
        self.serverTimeMs = serverTimeMs
        self.status = status
        self.cursorSeq = cursorSeq
        self.readingEpoch = readingEpoch
        self.activeLocator = activeLocator
        self.furthestLocator = furthestLocator
        self.position = position
        self.lastDevice = lastDevice
        self.winner = winner
        self.silent = silent
        self.keepLocalView = keepLocalView
        self.undoLocator = undoLocator
        self.conflict = conflict
        self.auditedOfflineSeconds = auditedOfflineSeconds
        self.unlockedCharacters = unlockedCharacters
        self.reading = reading
        self.replayed = replayed
        self.error = error
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        editionVersion = try c.decodeIfPresent(Int.self, forKey: .editionVersion) ?? 0
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs) ?? 0
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "ACCEPTED"
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        position = try c.decodeIfPresent(InkReadingPositionDTO.self, forKey: .position)
        lastDevice = try c.decodeIfPresent(InkDeviceSummaryDTO.self, forKey: .lastDevice)
        winner = try c.decodeIfPresent(String.self, forKey: .winner)
        silent = try c.decodeIfPresent(Bool.self, forKey: .silent) ?? true
        keepLocalView = try c.decodeIfPresent(Bool.self, forKey: .keepLocalView) ?? false
        undoLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .undoLocator)
        conflict = try c.decodeIfPresent(InkReadingConflictDTO.self, forKey: .conflict)
        auditedOfflineSeconds = try c.decodeIfPresent(Int.self, forKey: .auditedOfflineSeconds) ?? 0
        unlockedCharacters = try c.decodeIfPresent([String].self, forKey: .unlockedCharacters) ?? []
        reading = try c.decodeIfPresent(InkReadingQualificationDTO.self, forKey: .reading)
        replayed = try c.decodeIfPresent(Bool.self, forKey: .replayed) ?? false
        error = try c.decodeIfPresent(String.self, forKey: .error)
    }
}

public struct InkReadingSyncBatchResponseDTO: Codable, Equatable, Sendable {
    public var serverTimeMs: Int64
    public var results: [InkReadingSyncResponseDTO]

    enum CodingKeys: String, CodingKey {
        case results
        case serverTimeMs = "server_time_ms"
    }

    public init(serverTimeMs: Int64 = 0, results: [InkReadingSyncResponseDTO] = []) {
        self.serverTimeMs = serverTimeMs
        self.results = results
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs) ?? 0
        results = try c.decodeIfPresent([InkReadingSyncResponseDTO].self, forKey: .results) ?? []
    }
}

public struct InkReadingResolveRequest: Codable, Equatable, Sendable {
    public var action: String
    public var deviceID: String?
    public var deviceName: String?
    public var platform: String
    public var ackCursorSeq: Int64?
    public var locator: InkCanonicalLocatorDTO?

    enum CodingKeys: String, CodingKey {
        case action, platform, locator
        case deviceID = "device_id"
        case deviceName = "device_name"
        case ackCursorSeq = "ack_cursor_seq"
    }

    public init(
        action: String,
        deviceID: String? = nil,
        deviceName: String? = "iOS",
        platform: String = "ios",
        ackCursorSeq: Int64? = nil,
        locator: InkCanonicalLocatorDTO? = nil
    ) {
        self.action = action
        self.deviceID = deviceID
        self.deviceName = deviceName
        self.platform = platform
        self.ackCursorSeq = ackCursorSeq
        self.locator = locator
    }
}

public struct InkReadingResolveResponseDTO: Codable, Equatable, Sendable {
    public var workID: Int
    public var action: String
    public var serverTimeMs: Int64
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var position: InkReadingPositionDTO?

    enum CodingKeys: String, CodingKey {
        case action, position
        case workID = "work_id"
        case serverTimeMs = "server_time_ms"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        action = try c.decodeIfPresent(String.self, forKey: .action) ?? ""
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs) ?? 0
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        position = try c.decodeIfPresent(InkReadingPositionDTO.self, forKey: .position)
    }
}

public struct InkReadingSseEventDTO: Codable, Equatable, Sendable {
    public var type: String
    public var workID: Int
    public var cursorSeq: Int64
    public var readingEpoch: Int
    public var deviceID: String?
    public var deviceName: String
    public var platform: String
    public var intent: String
    public var activeLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var serverTimeMs: Int64

    enum CodingKeys: String, CodingKey {
        case type, platform, intent
        case workID = "work_id"
        case cursorSeq = "cursor_seq"
        case readingEpoch = "reading_epoch"
        case deviceID = "device_id"
        case deviceName = "device_name"
        case activeLocator = "active_locator"
        case furthestLocator = "furthest_locator"
        case serverTimeMs = "server_time_ms"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "cursor_updated"
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        cursorSeq = try c.decodeIfPresent(Int64.self, forKey: .cursorSeq) ?? 0
        readingEpoch = try c.decodeIfPresent(Int.self, forKey: .readingEpoch) ?? 1
        deviceID = try c.decodeIfPresent(String.self, forKey: .deviceID)
        deviceName = try c.decodeIfPresent(String.self, forKey: .deviceName) ?? ""
        platform = try c.decodeIfPresent(String.self, forKey: .platform) ?? "unknown"
        intent = try c.decodeIfPresent(String.self, forKey: .intent) ?? "LINEAR_READ"
        activeLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .activeLocator)
        furthestLocator = try c.decodeIfPresent(InkCanonicalLocatorDTO.self, forKey: .furthestLocator)
        serverTimeMs = try c.decodeIfPresent(Int64.self, forKey: .serverTimeMs) ?? 0
    }
}

public struct InkFavoriteResponseDTO: Codable, Equatable, Sendable {
    public var favorite: Bool

    public init(favorite: Bool = false) {
        self.favorite = favorite
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        favorite = try c.decodeIfPresent(Bool.self, forKey: .favorite) ?? false
    }
}

public struct InkOkResponseDTO: Codable, Equatable, Sendable {
    public var ok: Bool

    public init(ok: Bool = true) {
        self.ok = ok
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ok = try c.decodeIfPresent(Bool.self, forKey: .ok) ?? true
    }
}

// MARK: - Comments, Ratings, Essays, Material Repo & Appeals

public struct InkCommentCountsDTO: Codable, Equatable, Sendable {
    public var likes: Int

    public init(likes: Int = 0) {
        self.likes = likes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        likes = try c.decodeIfPresent(Int.self, forKey: .likes) ?? 0
    }
}

public struct InkCommentMediaDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var url: String

    public init(id: String = "", url: String = "") {
        self.id = id
        self.url = url
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
    }
}

public struct InkOwnRatingDTO: Codable, Equatable, Sendable {
    public var id: Int?
    public var score: Int?
    public var text: String?
    public var spoiler: Bool
    public var spoilerSource: String
    public var spoilerStatus: String
    public var status: String?
    public var reason: String?

    enum CodingKeys: String, CodingKey {
        case id, score, text, spoiler, status, reason
        case spoilerSource = "spoiler_source"
        case spoilerStatus = "spoiler_status"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id)
        score = try c.decodeIfPresent(Int.self, forKey: .score)
        text = try c.decodeIfPresent(String.self, forKey: .text)
        spoiler = try c.decodeIfPresent(Bool.self, forKey: .spoiler) ?? false
        spoilerSource = try c.decodeIfPresent(String.self, forKey: .spoilerSource) ?? "NONE"
        spoilerStatus = try c.decodeIfPresent(String.self, forKey: .spoilerStatus) ?? "NONE"
        status = try c.decodeIfPresent(String.self, forKey: .status)
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
    }
}

public struct InkCommentItemDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var workID: Int
    public var targetType: String
    public var nodeID: String?
    public var blockID: String?
    public var parentID: Int?
    public var rootID: Int?
    public var createdAt: String?
    public var status: String
    public var text: String?
    public var spoiler: Bool
    public var spoilerSource: String
    public var spoilerStatus: String
    public var isOwn: Bool
    public var isAuthor: Bool
    public var ratingID: Int?
    public var score: Int?
    public var redacted: Bool
    public var redactedReason: String?
    public var inheritedSpoiler: Bool
    public var folded: Bool
    public var user: InkAuthorBriefDTO?
    public var media: [InkCommentMediaDTO]
    public var counts: InkCommentCountsDTO
    public var liked: Bool
    public var originalChanged: Bool
    public var context: String?
    public var replies: [InkCommentItemDTO]
    public var hiddenReplyCount: Int

    enum CodingKeys: String, CodingKey {
        case id, status, text, spoiler, score, redacted, folded, user, media, counts, liked, context, replies
        case workID = "work_id"
        case targetType = "target_type"
        case nodeID = "node_id"
        case blockID = "block_id"
        case parentID = "parent_id"
        case rootID = "root_id"
        case createdAt = "created_at"
        case spoilerSource = "spoiler_source"
        case spoilerStatus = "spoiler_status"
        case isOwn = "is_own"
        case isAuthor = "is_author"
        case ratingID = "rating_id"
        case redactedReason = "redacted_reason"
        case inheritedSpoiler = "inherited_spoiler"
        case originalChanged = "original_changed"
        case hiddenReplyCount = "hidden_reply_count"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        targetType = try c.decodeIfPresent(String.self, forKey: .targetType) ?? "WORK"
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID)
        blockID = try c.decodeIfPresent(String.self, forKey: .blockID)
        parentID = try c.decodeIfPresent(Int.self, forKey: .parentID)
        rootID = try c.decodeIfPresent(Int.self, forKey: .rootID)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "APPROVED"
        text = try c.decodeIfPresent(String.self, forKey: .text)
        spoiler = try c.decodeIfPresent(Bool.self, forKey: .spoiler) ?? false
        spoilerSource = try c.decodeIfPresent(String.self, forKey: .spoilerSource) ?? "NONE"
        spoilerStatus = try c.decodeIfPresent(String.self, forKey: .spoilerStatus) ?? "NONE"
        isOwn = try c.decodeIfPresent(Bool.self, forKey: .isOwn) ?? false
        isAuthor = try c.decodeIfPresent(Bool.self, forKey: .isAuthor) ?? false
        ratingID = try c.decodeIfPresent(Int.self, forKey: .ratingID)
        score = try c.decodeIfPresent(Int.self, forKey: .score)
        redacted = try c.decodeIfPresent(Bool.self, forKey: .redacted) ?? false
        redactedReason = try c.decodeIfPresent(String.self, forKey: .redactedReason)
        inheritedSpoiler = try c.decodeIfPresent(Bool.self, forKey: .inheritedSpoiler) ?? false
        folded = try c.decodeIfPresent(Bool.self, forKey: .folded) ?? false
        user = try c.decodeIfPresent(InkAuthorBriefDTO.self, forKey: .user)
        media = try c.decodeIfPresent([InkCommentMediaDTO].self, forKey: .media) ?? []
        counts = try c.decodeIfPresent(InkCommentCountsDTO.self, forKey: .counts) ?? InkCommentCountsDTO()
        liked = try c.decodeIfPresent(Bool.self, forKey: .liked) ?? false
        originalChanged = try c.decodeIfPresent(Bool.self, forKey: .originalChanged) ?? false
        context = try c.decodeIfPresent(String.self, forKey: .context)
        replies = try c.decodeIfPresent([InkCommentItemDTO].self, forKey: .replies) ?? []
        hiddenReplyCount = try c.decodeIfPresent(Int.self, forKey: .hiddenReplyCount) ?? 0
    }
}

public struct InkCommentsResponseDTO: Codable, Equatable, Sendable {
    public var comments: [InkCommentItemDTO]
    public var nextCursor: String?
    public var hiddenSpoilerCount: Int
    public var includeSpoilers: Bool
    public var isWorkOwner: Bool
    public var mine: InkOwnRatingDTO?

    enum CodingKeys: String, CodingKey {
        case comments, mine
        case nextCursor = "next_cursor"
        case hiddenSpoilerCount = "hidden_spoiler_count"
        case includeSpoilers = "include_spoilers"
        case isWorkOwner = "is_work_owner"
    }

    public init(
        comments: [InkCommentItemDTO] = [],
        nextCursor: String? = nil,
        hiddenSpoilerCount: Int = 0,
        includeSpoilers: Bool = false,
        isWorkOwner: Bool = false,
        mine: InkOwnRatingDTO? = nil
    ) {
        self.comments = comments
        self.nextCursor = nextCursor
        self.hiddenSpoilerCount = hiddenSpoilerCount
        self.includeSpoilers = includeSpoilers
        self.isWorkOwner = isWorkOwner
        self.mine = mine
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        comments = try c.decodeIfPresent([InkCommentItemDTO].self, forKey: .comments) ?? []
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor)
        hiddenSpoilerCount = try c.decodeIfPresent(Int.self, forKey: .hiddenSpoilerCount) ?? 0
        includeSpoilers = try c.decodeIfPresent(Bool.self, forKey: .includeSpoilers) ?? false
        isWorkOwner = try c.decodeIfPresent(Bool.self, forKey: .isWorkOwner) ?? false
        mine = try c.decodeIfPresent(InkOwnRatingDTO.self, forKey: .mine)
    }
}

public struct InkCommentLikeResponseDTO: Codable, Equatable, Sendable {
    public var liked: Bool
    public var likes: Int?

    public init(liked: Bool = false, likes: Int? = nil) {
        self.liked = liked
        self.likes = likes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        liked = try c.decodeIfPresent(Bool.self, forKey: .liked) ?? false
        likes = try c.decodeIfPresent(Int.self, forKey: .likes)
    }
}

public struct InkRatingSubmitResponseDTO: Codable, Equatable, Sendable {
    public var id: Int
    public var status: String
    public var spoiler: Bool

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "PENDING"
        spoiler = try c.decodeIfPresent(Bool.self, forKey: .spoiler) ?? false
    }
}

public struct InkEssaySummaryDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var workID: Int
    public var title: String
    public var excerpt: String?
    public var summary: String?
    public var scope: String
    public var nodeID: String?
    public var targetName: String?
    public var position: Int?
    public var limited: Bool
    public var moderation: InkNodeReviewStatusDTO?
    public var pinned: Bool
    public var publishedAt: String?
    public var updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case id, title, excerpt, summary, scope, position, limited, moderation, pinned
        case workID = "work_id"
        case nodeID = "node_id"
        case targetName = "target_name"
        case publishedAt = "published_at"
        case updatedAt = "updated_at"
    }

    public var normalizedScope: String { scope.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
    public var resolvedExcerpt: String? {
        excerpt?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfBlank
            ?? summary?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfBlank
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt)
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        scope = try c.decodeIfPresent(String.self, forKey: .scope) ?? "WORK"
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID)
        targetName = try c.decodeIfPresent(String.self, forKey: .targetName)
        position = try c.decodeIfPresent(Int.self, forKey: .position)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        moderation = try c.decodeIfPresent(InkNodeReviewStatusDTO.self, forKey: .moderation)
        pinned = try c.decodeIfPresent(Bool.self, forKey: .pinned) ?? false
        publishedAt = try c.decodeIfPresent(String.self, forKey: .publishedAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct InkEssaysResponseDTO: Codable, Equatable, Sendable {
    public var essays: [InkEssaySummaryDTO]
    public var workType: String?
    public var unitLabel: String?
    public var nextCursor: String?

    enum CodingKeys: String, CodingKey {
        case essays
        case workType = "work_type"
        case unitLabel = "unit_label"
        case nextCursor = "next_cursor"
    }

    public init(
        essays: [InkEssaySummaryDTO] = [],
        workType: String? = nil,
        unitLabel: String? = nil,
        nextCursor: String? = nil
    ) {
        self.essays = essays
        self.workType = workType
        self.unitLabel = unitLabel
        self.nextCursor = nextCursor
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        essays = try c.decodeIfPresent([InkEssaySummaryDTO].self, forKey: .essays) ?? []
        workType = try c.decodeIfPresent(String.self, forKey: .workType)
        unitLabel = try c.decodeIfPresent(String.self, forKey: .unitLabel)
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor)
    }
}

public struct InkEssayDetailDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var workID: Int
    public var title: String
    public var markdown: String
    public var content: String?
    public var excerpt: String?
    public var scope: String
    public var nodeID: String?
    public var targetName: String?
    public var workType: String?
    public var unitLabel: String?
    public var limited: Bool
    public var moderation: InkNodeReviewStatusDTO?
    public var pinned: Bool
    public var publishedAt: String?
    public var updatedAt: String?

    public var accessState: String?
    public var warningChallenge: String?
    public var warningMessage: String?
    public var requiresWarning: Bool {
        if let accessState { return accessState != "ALLOW" }
        return limited || moderation?.level == "LIMITED"
    }

    enum CodingKeys: String, CodingKey {
        case accessState = "access_state"
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case id, title, markdown, content, excerpt, scope, limited, moderation, pinned
        case workID = "work_id"
        case nodeID = "node_id"
        case targetName = "target_name"
        case workType = "work_type"
        case unitLabel = "unit_label"
        case publishedAt = "published_at"
        case updatedAt = "updated_at"
    }

    public var normalizedScope: String { scope.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
    public var resolvedBody: String {
        let trimmed = markdown.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? (content ?? "") : markdown
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        markdown = try c.decodeIfPresent(String.self, forKey: .markdown) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content)
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt)
        scope = try c.decodeIfPresent(String.self, forKey: .scope) ?? "WORK"
        nodeID = try c.decodeIfPresent(String.self, forKey: .nodeID)
        targetName = try c.decodeIfPresent(String.self, forKey: .targetName)
        workType = try c.decodeIfPresent(String.self, forKey: .workType)
        unitLabel = try c.decodeIfPresent(String.self, forKey: .unitLabel)
        limited = try c.decodeIfPresent(Bool.self, forKey: .limited) ?? false
        moderation = try c.decodeIfPresent(InkNodeReviewStatusDTO.self, forKey: .moderation)
        pinned = try c.decodeIfPresent(Bool.self, forKey: .pinned) ?? false
        publishedAt = try c.decodeIfPresent(String.self, forKey: .publishedAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct InkMaterialRepoInfoDTO: Codable, Equatable, Sendable {
    public var provider: String
    public var owner: String
    public var name: String
    public var branch: String
    public var label: String
    public var url: String

    public init(
        provider: String = "",
        owner: String = "",
        name: String = "",
        branch: String = "main",
        label: String = "",
        url: String = ""
    ) {
        self.provider = provider
        self.owner = owner
        self.name = name
        self.branch = branch
        self.label = label
        self.url = url
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        provider = try c.decodeIfPresent(String.self, forKey: .provider) ?? ""
        owner = try c.decodeIfPresent(String.self, forKey: .owner) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        branch = try c.decodeIfPresent(String.self, forKey: .branch) ?? "main"
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
    }
}

public struct InkMaterialRepoEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public var path: String
    public var name: String
    public var type: String // dir | file
    public var kind: String // markdown | image | text | other | dir
    public var kindLabel: String?
    public var size: Int64
    public var previewable: Bool
    public var tooLarge: Bool
    public var blobURL: String?
    public var rawExternalURL: String?

    public var id: String { path }

    enum CodingKeys: String, CodingKey {
        case path, name, type, kind, size, previewable
        case kindLabel = "kind_label"
        case tooLarge = "too_large"
        case blobURL = "blob_url"
        case rawExternalURL = "raw_external_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "file"
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "other"
        kindLabel = try c.decodeIfPresent(String.self, forKey: .kindLabel)
        size = try c.decodeIfPresent(Int64.self, forKey: .size) ?? 0
        previewable = try c.decodeIfPresent(Bool.self, forKey: .previewable) ?? false
        tooLarge = try c.decodeIfPresent(Bool.self, forKey: .tooLarge) ?? false
        blobURL = try c.decodeIfPresent(String.self, forKey: .blobURL)
        rawExternalURL = try c.decodeIfPresent(String.self, forKey: .rawExternalURL)
    }
}

public struct InkMaterialRepoTreeDTO: Codable, Equatable, Sendable {
    public var repo: InkMaterialRepoInfoDTO
    public var entries: [InkMaterialRepoEntryDTO]
    public var truncated: Bool

    public init(repo: InkMaterialRepoInfoDTO = InkMaterialRepoInfoDTO(), entries: [InkMaterialRepoEntryDTO] = [], truncated: Bool = false) {
        self.repo = repo
        self.entries = entries
        self.truncated = truncated
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        repo = try c.decodeIfPresent(InkMaterialRepoInfoDTO.self, forKey: .repo) ?? InkMaterialRepoInfoDTO()
        entries = try c.decodeIfPresent([InkMaterialRepoEntryDTO].self, forKey: .entries) ?? []
        truncated = try c.decodeIfPresent(Bool.self, forKey: .truncated) ?? false
    }
}

public struct InkMaterialRepoFileDTO: Codable, Equatable, Sendable {
    public var path: String
    public var name: String
    public var kind: String
    public var content: String
    public var size: Int64
    public var blobURL: String?

    enum CodingKeys: String, CodingKey {
        case path, name, kind, content, size
        case blobURL = "blob_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "text"
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        size = try c.decodeIfPresent(Int64.self, forKey: .size) ?? 0
        blobURL = try c.decodeIfPresent(String.self, forKey: .blobURL)
    }
}

public struct InkAppealRecordDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var status: String
    public var reason: String
    public var decision: String?
    public var decisionReason: String?
    public var createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id, status, reason, decision
        case decisionReason = "decision_reason"
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "PENDING"
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? ""
        decision = try c.decodeIfPresent(String.self, forKey: .decision)
        decisionReason = try c.decodeIfPresent(String.self, forKey: .decisionReason)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct InkModeratedItemDTO: Codable, Equatable, Identifiable, Sendable {
    public var id: Int
    public var workID: Int
    public var workTitle: String
    public var text: String
    public var score: Int?
    public var status: String
    public var folded: Bool
    public var reason: String?
    public var clause: String?
    public var createdAt: String?
    public var appeals: [InkAppealRecordDTO]
    public var canAppeal: Bool

    enum CodingKeys: String, CodingKey {
        case id, text, score, status, folded, reason, clause, appeals
        case workID = "work_id"
        case workTitle = "work_title"
        case createdAt = "created_at"
        case canAppeal = "can_appeal"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        workID = try c.decodeIfPresent(Int.self, forKey: .workID) ?? 0
        workTitle = try c.decodeIfPresent(String.self, forKey: .workTitle) ?? ""
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        score = try c.decodeIfPresent(Int.self, forKey: .score)
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "REJECTED"
        folded = try c.decodeIfPresent(Bool.self, forKey: .folded) ?? false
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        clause = try c.decodeIfPresent(String.self, forKey: .clause)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        appeals = try c.decodeIfPresent([InkAppealRecordDTO].self, forKey: .appeals) ?? []
        canAppeal = try c.decodeIfPresent(Bool.self, forKey: .canAppeal) ?? false
    }
}

public struct InkMyModerationDTO: Codable, Equatable, Sendable {
    public var comments: [InkModeratedItemDTO]
    public var ratings: [InkModeratedItemDTO]

    public init(comments: [InkModeratedItemDTO] = [], ratings: [InkModeratedItemDTO] = []) {
        self.comments = comments
        self.ratings = ratings
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        comments = try c.decodeIfPresent([InkModeratedItemDTO].self, forKey: .comments) ?? []
        ratings = try c.decodeIfPresent([InkModeratedItemDTO].self, forKey: .ratings) ?? []
    }
}

// MARK: - Request DTOs

public struct InkFavoriteRequest: Codable, Equatable, Sendable {
    public let favorite: Bool
    public let confirmLimited: Bool?

    enum CodingKeys: String, CodingKey {
        case favorite
        case confirmLimited = "confirm_limited"
    }

    public init(favorite: Bool, confirmLimited: Bool = false) {
        self.favorite = favorite
        self.confirmLimited = favorite && confirmLimited ? true : nil
    }
}

public struct InkFollowAuthorRequest: Codable, Equatable, Sendable {
    public let follow: Bool
    public init(follow: Bool) { self.follow = follow }
}

public struct InkVisibleRangeRequest: Codable, Equatable, Sendable {
    public let id: String
    public let start: Double
    public let end: Double

    public init(id: String, start: Double, end: Double) {
        self.id = id
        self.start = start
        self.end = end
    }
}

public struct InkReadingHeartbeatRequest: Codable, Equatable, Sendable {
    public var sessionID: String
    public var editionVersion: Int?
    public var sequence: Int
    public var active: Bool
    public var activeSeconds: Double
    public var leaseOnly: Bool?
    public var deviceID: String?
    public var deviceName: String?
    public var platform: String?
    public var visible: [InkVisibleRangeRequest]
    public var position: InkReadingPositionDTO?
    public var locator: InkCanonicalLocatorDTO?

    enum CodingKeys: String, CodingKey {
        case sequence, active, platform, visible, position, locator
        case sessionID = "session_id"
        case editionVersion = "edition_version"
        case activeSeconds = "active_seconds"
        case leaseOnly = "lease_only"
        case deviceID = "device_id"
        case deviceName = "device_name"
    }

    public init(
        sessionID: String,
        editionVersion: Int? = nil,
        sequence: Int,
        active: Bool = true,
        activeSeconds: Double,
        leaseOnly: Bool? = nil,
        deviceID: String? = nil,
        deviceName: String? = "iOS",
        platform: String? = "ios",
        visible: [InkVisibleRangeRequest] = [],
        position: InkReadingPositionDTO? = nil,
        locator: InkCanonicalLocatorDTO? = nil
    ) {
        self.sessionID = sessionID
        self.editionVersion = editionVersion
        self.sequence = sequence
        self.active = active
        self.activeSeconds = activeSeconds
        self.leaseOnly = leaseOnly
        self.deviceID = deviceID
        self.deviceName = deviceName
        self.platform = platform
        self.visible = visible
        self.position = position
        self.locator = locator
    }
}

public struct InkLocalProgressMergeEntry: Codable, Equatable, Sendable {
    public var workID: Int
    public var nodeID: String?
    public var blockID: String?
    public var offset: Double
    public var seconds: Int
    public var updatedAt: Int64

    enum CodingKeys: String, CodingKey {
        case offset, seconds
        case workID = "work_id"
        case nodeID = "node_id"
        case blockID = "block_id"
        case updatedAt = "updated_at"
    }

    public init(
        workID: Int,
        nodeID: String? = nil,
        blockID: String? = nil,
        offset: Double = 0.0,
        seconds: Int = 0,
        updatedAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.workID = workID
        self.nodeID = nodeID
        self.blockID = blockID
        self.offset = offset
        self.seconds = seconds
        self.updatedAt = updatedAt
    }
}

public struct InkMergeLocalProgressRequest: Codable, Equatable, Sendable {
    public let entries: [InkLocalProgressMergeEntry]
    public init(entries: [InkLocalProgressMergeEntry]) { self.entries = entries }
}

public struct InkCreateCommentRequest: Codable, Equatable, Sendable {
    public var targetType: String
    public var nodeID: String?
    public var blockID: String?
    public var characterID: String?
    public var parentID: Int?
    public var editionVersion: Int?
    public var text: String
    public var spoiler: Bool

    enum CodingKeys: String, CodingKey {
        case text, spoiler
        case targetType = "target_type"
        case nodeID = "node_id"
        case blockID = "block_id"
        case characterID = "character_id"
        case parentID = "parent_id"
        case editionVersion = "edition_version"
    }

    public init(
        targetType: String,
        nodeID: String? = nil,
        blockID: String? = nil,
        characterID: String? = nil,
        parentID: Int? = nil,
        editionVersion: Int? = nil,
        text: String,
        spoiler: Bool = false
    ) {
        self.targetType = targetType
        self.nodeID = nodeID
        self.blockID = blockID
        self.characterID = characterID
        self.parentID = parentID
        self.editionVersion = editionVersion
        self.text = text
        self.spoiler = spoiler
    }
}

public struct InkCommentLikeRequest: Codable, Equatable, Sendable {
    public let liked: Bool
    public init(liked: Bool) { self.liked = liked }
}

public struct InkSubmitRatingRequest: Codable, Equatable, Sendable {
    public let score: Int
    public let text: String
    public let spoiler: Bool

    public init(score: Int, text: String, spoiler: Bool = false) {
        self.score = score
        self.text = text
        self.spoiler = spoiler
    }
}

public struct InkCreateReportRequest: Codable, Equatable, Sendable {
    public var targetType: String
    public var targetID: String
    public var reason: String
    public var reasonCode: String?

    enum CodingKeys: String, CodingKey {
        case reason
        case targetType = "target_type"
        case targetID = "target_id"
        case reasonCode = "reason_code"
    }

    public init(targetType: String, targetID: String, reason: String, reasonCode: String? = nil) {
        self.targetType = targetType
        self.targetID = targetID
        self.reason = reason
        self.reasonCode = reasonCode
    }
}

public struct InkCreateAppealRequest: Codable, Equatable, Sendable {
    public var targetType: String
    public var targetID: Int
    public var grounds: [String]
    public var reason: String

    enum CodingKeys: String, CodingKey {
        case grounds, reason
        case targetType = "target_type"
        case targetID = "target_id"
    }

    public init(targetType: String, targetID: Int, grounds: [String] = [], reason: String) {
        self.targetType = targetType
        self.targetID = targetID
        self.grounds = grounds
        self.reason = reason
    }
}

public struct InkTelemetryEventRequest: Codable, Equatable, Sendable {
    public var type: String
    public var targetID: String?
    public var label: String?
    public var seconds: Int?

    enum CodingKeys: String, CodingKey {
        case type, label, seconds
        case targetID = "target_id"
    }

    public init(type: String, targetID: String? = nil, label: String? = nil, seconds: Int? = nil) {
        self.type = type
        self.targetID = targetID
        self.label = label
        self.seconds = seconds
    }
}

public struct InkTelemetryBatchRequest: Codable, Equatable, Sendable {
    public var events: [InkTelemetryEventRequest]
    public var readingMode: String?

    enum CodingKeys: String, CodingKey {
        case events
        case readingMode = "reading_mode"
    }

    public init(events: [InkTelemetryEventRequest], readingMode: String? = nil) {
        self.events = events
        self.readingMode = readingMode
    }
}

// MARK: - String Helpers

internal extension String {
    var nilIfBlank: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}

/// A node's content is its revision. Compare the entire snapshot so metadata edits also count.
struct InkNodeDraft: Equatable {
    let owner: Int64
    let generation: Int
    let work: Int
    let nodeID: String
    let version: Int
    let node: InkJSONObject

    func matchesEditor(_ other: Self) -> Bool {
        owner == other.owner && generation == other.generation && work == other.work && nodeID == other.nodeID
    }

    func backup(acknowledged: Self? = nil) -> InkJSONObject {
        ["dirty": .bool(self != acknowledged), "baseVersion": .int(Int64(version)), "node": .object(node)]
    }

    func acknowledgedVersion(in result: InkJSONObject) -> Int? {
        let saved = result.sub("node")
        guard saved.str("id") == nodeID, saved.num("version") >= version else { return nil }
        return saved.num("version")
    }

    static func isCompatible(_ response: InkJSONObject, nodeID: String) -> Bool {
        let node = response.sub("node")
        guard response.num("version") > 0, response.num("bodyFormatVersion") == 2,
              node.str("id") == nodeID, !nodeID.isEmpty else { return false }
        if node.str("kind") != "CHAPTER" { return true }
        guard case .array(let blocks)? = node["blocks"] else { return false }
        return blocks.allSatisfy { ["text", "divider", "image"].contains($0.objectValue.str("type")) }
    }

    static func supportsEditing(_ block: InkJSONObject) -> Bool {
        guard block.str("type") == "text", case let .array(raw) = block["runs"] else { return false }
        var characterCount = 0
        var text = ""
        for run in raw {
            guard case let .string(chunk) = run.objectValue["text"] else { return false }
            characterCount += chunk.count
            text += chunk
        }
        return text.count == characterCount
    }

    /// Keep the common prefix and suffix in their original runs. Inserted graphemes
    /// inherit the attributes at the edit point, including unknown server fields.
    static func editing(_ runs: [InkJSONObject], text: String) -> [InkJSONObject] {
        let old = runs.map { $0.str("text") }.joined()
        guard old != text else { return runs }
        guard !runs.isEmpty else { return [["text": .string(text)]] }
        let prefix = zip(old, text).prefix(while: ==).count
        let suffix = zip(old.dropFirst(prefix).reversed(), text.dropFirst(prefix).reversed()).prefix(while: ==).count
        let insertion = text.dropFirst(prefix).dropLast(suffix)
        let end = old.count - suffix
        var offset = 0
        var inserted = false
        return runs.compactMap { run in
            let original = run.str("text")
            let start = offset
            offset += original.count
            var value = String(original.prefix(max(0, prefix - start)))
            if !inserted && (offset > prefix || offset == old.count) {
                value += insertion
                inserted = true
            }
            value += original.dropFirst(max(0, end - start))
            guard !value.isEmpty || text.isEmpty else { return nil }
            return run.changing(["text": .string(value)])
        }
    }
}

enum InkReaderEpisode {
    static func resolve(active: String?, episodes: [InkNodeDetailDTO], primary: InkNodeDetailDTO?) -> InkNodeDetailDTO? {
        episodes.first { $0.node.id == active } ?? primary
    }
}
