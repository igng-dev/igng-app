import Foundation

// MARK: - Chat Archive (/api/v1/chat/*)

public struct McChatLastMessageDTO: Codable, Equatable, Sendable {
    public let sender: String
    public let content: String
    public let createdAt: String?
    public let isSelf: Bool
    public let logicalSpeaker: String?
    public let messageSourceLabel: String?

    enum CodingKeys: String, CodingKey {
        case sender, content
        case createdAt = "created_at"
        case isSelf = "is_self"
        case logicalSpeaker = "logical_speaker"
        case messageSourceLabel = "message_source_label"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sender = try c.decodeIfPresent(String.self, forKey: .sender) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        isSelf = try c.decodeIfPresent(Bool.self, forKey: .isSelf) ?? false
        logicalSpeaker = try c.decodeIfPresent(String.self, forKey: .logicalSpeaker)
        messageSourceLabel = try c.decodeIfPresent(String.self, forKey: .messageSourceLabel)
    }
}

public struct McChatPersonaDTO: Codable, Equatable, Hashable, Sendable {
    public let id: String
    public let label: String
    public let description: String

    public init(id: String = "yunying", label: String = "云萤", description: String = "") {
        self.id = id
        self.label = label
        self.description = description
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? "yunying"
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? "云萤"
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
    }
}

public struct McChatYunyingModeDTO: Codable, Equatable, Sendable {
    public let key: String
    public let label: String
    public let active: Bool

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
    }
}

public struct McChatYunyingActivityDTO: Codable, Equatable, Sendable {
    public let wakeMode: String?
    public let wakeModeLabel: String?
    public let wakeProbability: Double?
    public let sleepUntil: String?
    public let lastIncomingAt: String?
    public let lastAiReplyAt: String?

    enum CodingKeys: String, CodingKey {
        case wakeMode = "wake_mode"
        case wakeModeLabel = "wake_mode_label"
        case wakeProbability = "wake_probability"
        case sleepUntil = "sleep_until"
        case lastIncomingAt = "last_incoming_at"
        case lastAiReplyAt = "last_ai_reply_at"
    }
}

public struct McChatYunyingMoodDimensionDTO: Codable, Equatable, Identifiable, Sendable {
    public let key: String
    public let label: String
    public let value: Int
    public let color: String?

    public var id: String { key.isEmpty ? label : key }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        value = try c.decodeIfPresent(Int.self, forKey: .value) ?? 0
        color = try c.decodeIfPresent(String.self, forKey: .color)
    }
}

public struct McChatYunyingMoodEventDTO: Codable, Equatable, Identifiable, Sendable {
    public let name: String
    public let label: String
    public let tone: String
    public let at: String?

    public var id: String { "\(name):\(at ?? "")" }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        tone = try c.decodeIfPresent(String.self, forKey: .tone) ?? "neutral"
        at = try c.decodeIfPresent(String.self, forKey: .at)
    }
}

public struct McChatYunyingMoodGrudgeDTO: Codable, Equatable, Identifiable, Sendable {
    public let name: String
    public let label: String
    public let remainingDays: Double?
    public let at: String?

    public var id: String { "\(name):\(at ?? "")" }

    enum CodingKeys: String, CodingKey {
        case name, label
        case remainingDays = "remaining_days"
        case at
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        remainingDays = try c.decodeIfPresent(Double.self, forKey: .remainingDays)
        at = try c.decodeIfPresent(String.self, forKey: .at)
    }
}

public struct McChatYunyingMoodDTO: Codable, Equatable, Sendable {
    public let profile: String
    public let modeKey: String
    public let modeLabel: String
    public let dominantSummary: String
    public let scene: String?
    public let isCoolingDown: Bool
    public let coolingDownUntil: String?
    public let isAftercare: Bool
    public let aftercareUntil: String?
    public let updatedAt: String?
    public let detailed: Bool
    public let dimensions: [McChatYunyingMoodDimensionDTO]
    public let recentEvents: [McChatYunyingMoodEventDTO]
    public let activeGrudges: [McChatYunyingMoodGrudgeDTO]

    enum CodingKeys: String, CodingKey {
        case profile
        case modeKey = "mode_key"
        case modeLabel = "mode_label"
        case dominantSummary = "dominant_summary"
        case scene
        case isCoolingDown = "is_cooling_down"
        case coolingDownUntil = "cooling_down_until"
        case isAftercare = "is_aftercare"
        case aftercareUntil = "aftercare_until"
        case updatedAt = "updated_at"
        case detailed, dimensions
        case recentEvents = "recent_events"
        case activeGrudges = "active_grudges"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        profile = try c.decodeIfPresent(String.self, forKey: .profile) ?? "calm"
        modeKey = try c.decodeIfPresent(String.self, forKey: .modeKey) ?? "idle"
        modeLabel = try c.decodeIfPresent(String.self, forKey: .modeLabel) ?? ""
        dominantSummary = try c.decodeIfPresent(String.self, forKey: .dominantSummary) ?? ""
        scene = try c.decodeIfPresent(String.self, forKey: .scene)
        isCoolingDown = try c.decodeIfPresent(Bool.self, forKey: .isCoolingDown) ?? false
        coolingDownUntil = try c.decodeIfPresent(String.self, forKey: .coolingDownUntil)
        isAftercare = try c.decodeIfPresent(Bool.self, forKey: .isAftercare) ?? false
        aftercareUntil = try c.decodeIfPresent(String.self, forKey: .aftercareUntil)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        detailed = try c.decodeIfPresent(Bool.self, forKey: .detailed) ?? false
        dimensions = try c.decodeIfPresent([McChatYunyingMoodDimensionDTO].self, forKey: .dimensions) ?? []
        recentEvents = try c.decodeIfPresent([McChatYunyingMoodEventDTO].self, forKey: .recentEvents) ?? []
        activeGrudges = try c.decodeIfPresent([McChatYunyingMoodGrudgeDTO].self, forKey: .activeGrudges) ?? []
    }
}

public struct McChatYunyingStatusDTO: Codable, Equatable, Sendable {
    public let available: Bool
    public let base: McChatPersonaDTO?
    public let xingqingMode: Bool
    public let activeModes: [McChatYunyingModeDTO]
    public let summaryLabel: String
    public let chatModeEnabled: Bool?
    public let paused: Bool
    public let provisioningStatus: String?
    public let activity: McChatYunyingActivityDTO?
    public let mood: McChatYunyingMoodDTO?
    public let updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case available, base
        case xingqingMode = "xingqing_mode"
        case activeModes = "active_modes"
        case summaryLabel = "summary_label"
        case chatModeEnabled = "chat_mode_enabled"
        case paused
        case provisioningStatus = "provisioning_status"
        case activity, mood
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = try c.decodeIfPresent(Bool.self, forKey: .available) ?? false
        base = try c.decodeIfPresent(McChatPersonaDTO.self, forKey: .base)
        xingqingMode = try c.decodeIfPresent(Bool.self, forKey: .xingqingMode) ?? false
        activeModes = try c.decodeIfPresent([McChatYunyingModeDTO].self, forKey: .activeModes) ?? []
        summaryLabel = try c.decodeIfPresent(String.self, forKey: .summaryLabel) ?? ""
        chatModeEnabled = try c.decodeIfPresent(Bool.self, forKey: .chatModeEnabled)
        paused = try c.decodeIfPresent(Bool.self, forKey: .paused) ?? false
        provisioningStatus = try c.decodeIfPresent(String.self, forKey: .provisioningStatus)
        activity = try c.decodeIfPresent(McChatYunyingActivityDTO.self, forKey: .activity)
        mood = try c.decodeIfPresent(McChatYunyingMoodDTO.self, forKey: .mood)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McChatUsageScopeDTO: Codable, Equatable, Sendable {
    public let ok: Bool
    public let jobs: Int
    public let totalTokens: Int64
    public let unknownJobs: Int
    public let unknownAttempts: Int

    enum CodingKeys: String, CodingKey {
        case ok, jobs
        case totalTokens = "total_tokens"
        case unknownJobs = "unknown_jobs"
        case unknownAttempts = "unknown_attempts"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ok = try c.decodeIfPresent(Bool.self, forKey: .ok) ?? false
        jobs = try c.decodeIfPresent(Int.self, forKey: .jobs) ?? 0
        totalTokens = try c.decodeIfPresent(Int64.self, forKey: .totalTokens) ?? 0
        unknownJobs = try c.decodeIfPresent(Int.self, forKey: .unknownJobs) ?? 0
        unknownAttempts = try c.decodeIfPresent(Int.self, forKey: .unknownAttempts) ?? 0
    }
}

public struct McChatUsageBreakdownDTO: Codable, Equatable, Sendable {
    public let session: McChatUsageScopeDTO?
    public let total: McChatUsageScopeDTO?

    public init(session: McChatUsageScopeDTO? = nil, total: McChatUsageScopeDTO? = nil) {
        self.session = session
        self.total = total
    }
}

public struct McChatQuotaWindowDTO: Codable, Equatable, Sendable {
    public let remainingPercent: Double
    public let resetAt: String?
    public let resetText: String

    enum CodingKeys: String, CodingKey {
        case remainingPercent = "remaining_percent"
        case resetAt = "reset_at"
        case resetText = "reset_text"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        remainingPercent = try c.decodeIfPresent(Double.self, forKey: .remainingPercent) ?? 0
        resetAt = try c.decodeIfPresent(String.self, forKey: .resetAt)
        resetText = try c.decodeIfPresent(String.self, forKey: .resetText) ?? ""
    }
}

public struct McChatQuotaWindowStatusDTO: Codable, Equatable, Sendable {
    public let state: String
    public let reason: String
    public let window: McChatQuotaWindowDTO?

    public init(state: String = "unavailable", reason: String = "upstream_error", window: McChatQuotaWindowDTO? = nil) {
        self.state = state
        self.reason = reason
        self.window = window
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        state = try c.decodeIfPresent(String.self, forKey: .state) ?? "unavailable"
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? "upstream_error"
        window = try c.decodeIfPresent(McChatQuotaWindowDTO.self, forKey: .window)
    }
}

public struct McChatQuotaWindowsDTO: Codable, Equatable, Sendable {
    public let fiveHour: McChatQuotaWindowStatusDTO
    public let weekly: McChatQuotaWindowStatusDTO

    enum CodingKeys: String, CodingKey {
        case fiveHour = "five_hour"
        case weekly
    }

    public init(
        fiveHour: McChatQuotaWindowStatusDTO = McChatQuotaWindowStatusDTO(),
        weekly: McChatQuotaWindowStatusDTO = McChatQuotaWindowStatusDTO()
    ) {
        self.fiveHour = fiveHour
        self.weekly = weekly
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        fiveHour = try c.decodeIfPresent(McChatQuotaWindowStatusDTO.self, forKey: .fiveHour) ?? McChatQuotaWindowStatusDTO()
        weekly = try c.decodeIfPresent(McChatQuotaWindowStatusDTO.self, forKey: .weekly) ?? McChatQuotaWindowStatusDTO()
    }
}

public struct McChatQuotaSourceDTO: Codable, Equatable, Sendable {
    public let provider: String
    public let state: String
    public let reason: String
    public let groupName: String
    public let generatedAt: String?
    public let windows: McChatQuotaWindowsDTO

    enum CodingKeys: String, CodingKey {
        case provider, state, reason
        case groupName = "group_name"
        case generatedAt = "generated_at"
        case windows
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        provider = try c.decodeIfPresent(String.self, forKey: .provider) ?? ""
        state = try c.decodeIfPresent(String.self, forKey: .state) ?? "unavailable"
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? "upstream_error"
        groupName = try c.decodeIfPresent(String.self, forKey: .groupName) ?? ""
        generatedAt = try c.decodeIfPresent(String.self, forKey: .generatedAt)
        windows = try c.decodeIfPresent(McChatQuotaWindowsDTO.self, forKey: .windows) ?? McChatQuotaWindowsDTO()
    }
}

public struct McChatUsageResponse: Codable, Equatable, Sendable {
    public let generatedAt: String?
    public let timezone: String
    public let day: String
    public let conversationType: String
    public let privileged: Bool
    public let usage: McChatUsageBreakdownDTO
    public let codex: McChatQuotaSourceDTO?
    public let agy: McChatQuotaSourceDTO?

    enum CodingKeys: String, CodingKey {
        case generatedAt = "generated_at"
        case timezone, day
        case conversationType = "conversation_type"
        case privileged, usage, codex, agy
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        generatedAt = try c.decodeIfPresent(String.self, forKey: .generatedAt)
        timezone = try c.decodeIfPresent(String.self, forKey: .timezone) ?? "Asia/Shanghai"
        day = try c.decodeIfPresent(String.self, forKey: .day) ?? ""
        conversationType = try c.decodeIfPresent(String.self, forKey: .conversationType) ?? "group"
        privileged = try c.decodeIfPresent(Bool.self, forKey: .privileged) ?? false
        usage = try c.decodeIfPresent(McChatUsageBreakdownDTO.self, forKey: .usage) ?? McChatUsageBreakdownDTO()
        codex = try c.decodeIfPresent(McChatQuotaSourceDTO.self, forKey: .codex)
        agy = try c.decodeIfPresent(McChatQuotaSourceDTO.self, forKey: .agy)
    }
}

public struct McChatServerSourceDTO: Codable, Equatable, Identifiable, Sendable {
    public let serverID: String
    public let numericServerID: Int
    public let name: String
    public let lastMessageAt: String?
    public let lastPreview: String?
    public let lastMessage: McChatLastMessageDTO?

    public var id: Int {
        if numericServerID > 0 { return numericServerID }
        return 0
    }

    enum CodingKeys: String, CodingKey {
        case serverID = "server_id"
        case numericServerID = "numeric_server_id"
        case name
        case lastMessageAt = "last_message_at"
        case lastPreview = "last_preview"
        case lastMessage = "last_message"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID) ?? ""
        numericServerID = try c.decodeIfPresent(Int.self, forKey: .numericServerID) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        lastMessageAt = try c.decodeIfPresent(String.self, forKey: .lastMessageAt)
        lastPreview = try c.decodeIfPresent(String.self, forKey: .lastPreview)
        lastMessage = try c.decodeIfPresent(McChatLastMessageDTO.self, forKey: .lastMessage)
    }
}

public struct McChatGroupSourceDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let name: String
    public let platform: String
    public let isPrivate: Bool
    public let avatarURL: String?
    public let isAdminGroup: Bool
    public let isTechGroup: Bool
    public let messageCount: Int
    public let lastMessageAt: String?
    public let lastPreview: String?
    public let lastMessage: McChatLastMessageDTO?
    public let persona: McChatPersonaDTO?
    public let nameObservedAt: String?

    enum CodingKeys: String, CodingKey {
        case id, name, platform
        case isPrivate = "is_private"
        case avatarURL = "avatar_url"
        case isAdminGroup = "is_admin_group"
        case isTechGroup = "is_tech_group"
        case messageCount = "message_count"
        case lastMessageAt = "last_message_at"
        case lastPreview = "last_preview"
        case lastMessage = "last_message"
        case persona
        case nameObservedAt = "name_observed_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        platform = try c.decodeIfPresent(String.self, forKey: .platform) ?? "qq"
        isPrivate = try c.decodeIfPresent(Bool.self, forKey: .isPrivate) ?? false
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
        isAdminGroup = try c.decodeIfPresent(Bool.self, forKey: .isAdminGroup) ?? false
        isTechGroup = try c.decodeIfPresent(Bool.self, forKey: .isTechGroup) ?? false
        messageCount = try c.decodeIfPresent(Int.self, forKey: .messageCount) ?? 0
        lastMessageAt = try c.decodeIfPresent(String.self, forKey: .lastMessageAt)
        lastPreview = try c.decodeIfPresent(String.self, forKey: .lastPreview)
        lastMessage = try c.decodeIfPresent(McChatLastMessageDTO.self, forKey: .lastMessage)
        persona = try c.decodeIfPresent(McChatPersonaDTO.self, forKey: .persona)
        nameObservedAt = try c.decodeIfPresent(String.self, forKey: .nameObservedAt)
    }
}

public struct McChatSourcesResponse: Codable, Equatable, Sendable {
    public let servers: [McChatServerSourceDTO]
    public let qqGroups: [McChatGroupSourceDTO]
    public let privateChats: [McChatGroupSourceDTO]
    public let authenticated: Bool
    public let canViewRecalled: Bool

    enum CodingKeys: String, CodingKey {
        case servers
        case qqGroups = "qq_groups"
        case privateChats = "private_chats"
        case authenticated
        case canViewRecalled = "can_view_recalled"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        servers = try c.decodeIfPresent([McChatServerSourceDTO].self, forKey: .servers) ?? []
        qqGroups = try c.decodeIfPresent([McChatGroupSourceDTO].self, forKey: .qqGroups) ?? []
        privateChats = try c.decodeIfPresent([McChatGroupSourceDTO].self, forKey: .privateChats) ?? []
        authenticated = try c.decodeIfPresent(Bool.self, forKey: .authenticated) ?? false
        canViewRecalled = try c.decodeIfPresent(Bool.self, forKey: .canViewRecalled) ?? false
    }
}

public struct McChatReplyPreviewDTO: Codable, Equatable, Sendable {
    public let id: String
    public let senderName: String
    public let preview: String

    enum CodingKeys: String, CodingKey {
        case id
        case senderName = "sender_name"
        case preview
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        senderName = try c.decodeIfPresent(String.self, forKey: .senderName) ?? ""
        preview = try c.decodeIfPresent(String.self, forKey: .preview) ?? ""
    }
}

public struct McChatAttachmentDTO: Codable, Equatable, Sendable {
    public let index: Int
    public let kind: String
    public let name: String?
    public let url: String?
    public let thumbURL: String?
    public let mimeType: String?
    public let sizeBytes: Int64?
    public let width: Int?
    public let height: Int?
    public let isAnimated: Bool
    public let ocrText: String?
    public let transcript: String?
    public let externalURL: String?

    public var previewURL: String? { thumbURL ?? url }

    enum CodingKeys: String, CodingKey {
        case index, kind, name, url
        case thumbURL = "thumb_url"
        case mimeType = "mime_type"
        case sizeBytes = "size_bytes"
        case width, height
        case isAnimated = "is_animated"
        case ocrText = "ocr_text"
        case transcript
        case externalURL = "external_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        index = try c.decodeIfPresent(Int.self, forKey: .index) ?? 0
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "file"
        name = try c.decodeIfPresent(String.self, forKey: .name)
        url = try c.decodeIfPresent(String.self, forKey: .url)
        thumbURL = try c.decodeIfPresent(String.self, forKey: .thumbURL)
        mimeType = try c.decodeIfPresent(String.self, forKey: .mimeType)
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes)
        width = try c.decodeIfPresent(Int.self, forKey: .width)
        height = try c.decodeIfPresent(Int.self, forKey: .height)
        isAnimated = try c.decodeIfPresent(Bool.self, forKey: .isAnimated) ?? false
        ocrText = try c.decodeIfPresent(String.self, forKey: .ocrText)
        transcript = try c.decodeIfPresent(String.self, forKey: .transcript)
        externalURL = try c.decodeIfPresent(String.self, forKey: .externalURL)
    }
}

public struct McChatForwardChildDTO: Codable, Equatable, Sendable {
    public let senderID: String?
    public let nickname: String
    public let content: String
    public let createdAt: String?
    public let attachments: [McChatAttachmentDTO]

    enum CodingKeys: String, CodingKey {
        case senderID = "sender_id"
        case nickname, content
        case createdAt = "created_at"
        case attachments
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        senderID = try c.decodeIfPresent(String.self, forKey: .senderID)
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        attachments = try c.decodeIfPresent([McChatAttachmentDTO].self, forKey: .attachments) ?? []
    }
}

public struct McChatStructurePartDTO: Codable, Equatable, Sendable {
    public let type: String
    public let partIndex: Int?
    public let id: String?
    public let cardType: String?
    public let title: String
    public let description: String
    public let summary: String
    public let url: String?
    public let nickname: String
    public let name: String
    public let text: String
    public let qq: String?
    public let content: String
    public let childCount: Int
    public let hasDetails: Bool
    public let attachments: [McChatAttachmentDTO]
    public let children: [McChatForwardChildDTO]

    enum CodingKeys: String, CodingKey {
        case type
        case partIndex = "part_index"
        case id
        case cardType = "card_type"
        case title, description, summary, url, nickname, name, text, qq, content
        case childCount = "child_count"
        case hasDetails = "has_details"
        case attachments, children
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "unknown"
        partIndex = try c.decodeIfPresent(Int.self, forKey: .partIndex)
        id = try c.decodeIfPresent(String.self, forKey: .id)
        cardType = try c.decodeIfPresent(String.self, forKey: .cardType)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url)
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        qq = try c.decodeIfPresent(String.self, forKey: .qq)
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        childCount = try c.decodeIfPresent(Int.self, forKey: .childCount) ?? 0
        hasDetails = try c.decodeIfPresent(Bool.self, forKey: .hasDetails) ?? false
        attachments = try c.decodeIfPresent([McChatAttachmentDTO].self, forKey: .attachments) ?? []
        children = try c.decodeIfPresent([McChatForwardChildDTO].self, forKey: .children) ?? []
    }
}

public struct McChatSenderBadgeDTO: Codable, Equatable, Sendable {
    public let key: String
    public let label: String
    public let tone: String

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        tone = try c.decodeIfPresent(String.self, forKey: .tone) ?? "default"
    }
}

public struct McChatRelationshipDTO: Codable, Equatable, Sendable {
    public let key: String
    public let label: String
}

public struct McChatSenderProfileDTO: Codable, Equatable, Sendable {
    public let bound: Bool
    public let igngID: Int?
    public let userID: String?
    public let igngNickname: String?
    public let igngUsername: String?
    public let platformNickname: String?
    public let displayName: String
    public let avatarURL: String?
    public let igngAvatarURL: String?
    public let badges: [McChatSenderBadgeDTO]
    public let relationship: McChatRelationshipDTO?
    public let lpGroups: [String]

    enum CodingKeys: String, CodingKey {
        case bound
        case igngID = "igng_id"
        case userID = "user_id"
        case igngNickname = "igng_nickname"
        case igngUsername = "igng_username"
        case platformNickname = "platform_nickname"
        case displayName = "display_name"
        case avatarURL = "avatar_url"
        case igngAvatarURL = "igng_avatar_url"
        case badges, relationship
        case lpGroups = "luckperms_groups"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bound = try c.decodeIfPresent(Bool.self, forKey: .bound) ?? false
        igngID = try c.decodeIfPresent(Int.self, forKey: .igngID)
        userID = try c.decodeIfPresent(String.self, forKey: .userID)
        igngNickname = try c.decodeIfPresent(String.self, forKey: .igngNickname)
        igngUsername = try c.decodeIfPresent(String.self, forKey: .igngUsername)
        platformNickname = try c.decodeIfPresent(String.self, forKey: .platformNickname)
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName) ?? ""
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
        igngAvatarURL = try c.decodeIfPresent(String.self, forKey: .igngAvatarURL)
        badges = try c.decodeIfPresent([McChatSenderBadgeDTO].self, forKey: .badges) ?? []
        relationship = try c.decodeIfPresent(McChatRelationshipDTO.self, forKey: .relationship)
        lpGroups = try c.decodeIfPresent([String].self, forKey: .lpGroups) ?? []
    }
}

public struct McChatMessageDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let source: String
    public let platform: String
    public let serverID: String?
    public let groupID: String?
    public let senderID: String?
    public let senderName: String
    public let senderAvatar: String?
    public let isBot: Bool
    public let isSelf: Bool
    public let logicalSpeaker: String?
    public let messageSource: String?
    public let messageSourceLabel: String?
    public let isAtAll: Bool
    public let isRecalled: Bool
    public let recalledAt: String?
    public let personaLabel: String?
    public let content: String
    public let replyTo: McChatReplyPreviewDTO?
    public let attachments: [McChatAttachmentDTO]
    public let messageStructure: [McChatStructurePartDTO]
    public let forwardSummary: String?
    public let hasForward: Bool
    public let createdAt: String?

    public var mentionsAll: Bool {
        isAtAll || content.contains("@全体成员") || content.contains("@所有人") || content.contains("@all")
    }

    enum CodingKeys: String, CodingKey {
        case id, source, platform
        case serverID = "server_id"
        case groupID = "group_id"
        case senderID = "sender_id"
        case senderName = "sender_name"
        case senderAvatar = "sender_avatar"
        case isBot = "is_bot"
        case isSelf = "is_self"
        case logicalSpeaker = "logical_speaker"
        case messageSource = "message_source"
        case messageSourceLabel = "message_source_label"
        case isAtAll = "is_at_all"
        case isRecalled = "is_recalled"
        case recalledAt = "recalled_at"
        case personaLabel = "persona_label"
        case content
        case replyTo = "reply_to"
        case attachments
        case messageStructure = "message_structure"
        case forwardSummary = "forward_summary"
        case hasForward = "has_forward"
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? ""
        platform = try c.decodeIfPresent(String.self, forKey: .platform) ?? ""
        serverID = try c.decodeIfPresent(String.self, forKey: .serverID)
        groupID = try c.decodeIfPresent(String.self, forKey: .groupID)
        senderID = try c.decodeIfPresent(String.self, forKey: .senderID)
        senderName = try c.decodeIfPresent(String.self, forKey: .senderName) ?? ""
        senderAvatar = try c.decodeIfPresent(String.self, forKey: .senderAvatar)
        isBot = try c.decodeIfPresent(Bool.self, forKey: .isBot) ?? false
        isSelf = try c.decodeIfPresent(Bool.self, forKey: .isSelf) ?? false
        logicalSpeaker = try c.decodeIfPresent(String.self, forKey: .logicalSpeaker)
        messageSource = try c.decodeIfPresent(String.self, forKey: .messageSource)
        messageSourceLabel = try c.decodeIfPresent(String.self, forKey: .messageSourceLabel)
        isAtAll = try c.decodeIfPresent(Bool.self, forKey: .isAtAll) ?? false
        isRecalled = try c.decodeIfPresent(Bool.self, forKey: .isRecalled) ?? false
        recalledAt = try c.decodeIfPresent(String.self, forKey: .recalledAt)
        personaLabel = try c.decodeIfPresent(String.self, forKey: .personaLabel)
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        replyTo = try c.decodeIfPresent(McChatReplyPreviewDTO.self, forKey: .replyTo)
        attachments = try c.decodeIfPresent([McChatAttachmentDTO].self, forKey: .attachments) ?? []
        messageStructure = try c.decodeIfPresent([McChatStructurePartDTO].self, forKey: .messageStructure) ?? []
        forwardSummary = try c.decodeIfPresent(String.self, forKey: .forwardSummary)
        hasForward = try c.decodeIfPresent(Bool.self, forKey: .hasForward) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct McChatLogsResponse: Codable, Equatable, Sendable {
    public let messages: [McChatMessageDTO]
    public let hasMore: Bool
    public let focusedID: String?
    public let senderProfiles: [String: McChatSenderProfileDTO]
    public let persona: McChatPersonaDTO?
    public let yunyingStatus: McChatYunyingStatusDTO?
    public let channelGroupID: String?

    enum CodingKeys: String, CodingKey {
        case messages
        case hasMore = "has_more"
        case focusedID = "focused_id"
        case senderProfiles = "sender_profiles"
        case persona
        case yunyingStatus = "yunying_status"
        case channelGroupID = "channel_group_id"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        messages = try c.decodeIfPresent([McChatMessageDTO].self, forKey: .messages) ?? []
        hasMore = try c.decodeIfPresent(Bool.self, forKey: .hasMore) ?? false
        focusedID = try c.decodeIfPresent(String.self, forKey: .focusedID)
        senderProfiles = try c.decodeIfPresent([String: McChatSenderProfileDTO].self, forKey: .senderProfiles) ?? [:]
        persona = try c.decodeIfPresent(McChatPersonaDTO.self, forKey: .persona)
        yunyingStatus = try c.decodeIfPresent(McChatYunyingStatusDTO.self, forKey: .yunyingStatus)
        channelGroupID = try c.decodeIfPresent(String.self, forKey: .channelGroupID)
    }
}

public struct McChatForwardNodeDTO: Codable, Equatable, Identifiable, Sendable {
    public let senderID: String?
    public let author: String
    public let content: String
    public let sentAt: String?

    public var id: String { "\(senderID ?? ""):\(author):\(sentAt ?? ""):\(content.prefix(24))" }

    enum CodingKeys: String, CodingKey {
        case senderID = "sender_id"
        case author = "sender_name"
        case content
        case sentAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        senderID = try c.decodeIfPresent(String.self, forKey: .senderID)
        author = try c.decodeIfPresent(String.self, forKey: .author) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        sentAt = try c.decodeIfPresent(String.self, forKey: .sentAt)
    }
}

public struct McChatForwardResponse: Codable, Equatable, Sendable {
    public let messageID: String
    public let title: String?
    public let summary: String?
    public let nodes: [McChatForwardNodeDTO]
    public let structure: [McChatStructurePartDTO]
    public let senderProfiles: [String: McChatSenderProfileDTO]

    enum CodingKeys: String, CodingKey {
        case messageID = "message_id"
        case title, summary, nodes, structure
        case senderProfiles = "sender_profiles"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        messageID = try c.decodeIfPresent(String.self, forKey: .messageID) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title)
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        nodes = try c.decodeIfPresent([McChatForwardNodeDTO].self, forKey: .nodes) ?? []
        structure = try c.decodeIfPresent([McChatStructurePartDTO].self, forKey: .structure) ?? []
        senderProfiles = try c.decodeIfPresent([String: McChatSenderProfileDTO].self, forKey: .senderProfiles) ?? [:]
    }
}

// MARK: - Wiki (/api/v1/wiki/catalog, /pages/{id})

public struct McWikiPageSummary: Codable, Equatable, Hashable, Identifiable, Sendable {
    public let id: Int
    public let slug: String
    public let title: String
    public let format: String
    public let currentVersion: Int
    public let updatedAt: String?
    public let path: String
    public let summary: String?
    public var groupTitle: String?

    enum CodingKeys: String, CodingKey {
        case id, slug, title, format
        case currentVersion = "current_version"
        case updatedAt = "updated_at"
        case path, summary, groupTitle
    }

    public init(
        id: Int = 0,
        slug: String = "",
        title: String = "",
        format: String = "markdown",
        currentVersion: Int = 1,
        updatedAt: String? = nil,
        path: String = "",
        summary: String? = nil,
        groupTitle: String? = nil
    ) {
        self.id = id
        self.slug = slug
        self.title = title
        self.format = format
        self.currentVersion = currentVersion
        self.updatedAt = updatedAt
        self.path = path
        self.summary = summary
        self.groupTitle = groupTitle
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        format = try c.decodeIfPresent(String.self, forKey: .format) ?? "markdown"
        currentVersion = try c.decodeIfPresent(Int.self, forKey: .currentVersion) ?? 1
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        groupTitle = try c.decodeIfPresent(String.self, forKey: .groupTitle)
    }
}

public struct McWikiKnowledgeBaseDTO: Codable, Equatable, Sendable {
    public let id: Int
    public let slug: String
    public let name: String
    public let description: String?
    public let rootPage: McWikiPageSummary?

    enum CodingKeys: String, CodingKey {
        case id, slug, name, description
        case rootPage = "root_page"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        rootPage = try c.decodeIfPresent(McWikiPageSummary.self, forKey: .rootPage)
    }
}

public struct McWikiNavNodeDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: Int
    public let parentID: Int?
    public let nodeType: String
    public let slug: String
    public let title: String
    public let sortOrder: Int
    public let updatedAt: String?
    public let path: String
    public let page: McWikiPageSummary?
    public let children: [McWikiNavNodeDTO]

    enum CodingKeys: String, CodingKey {
        case id
        case parentID = "parent_id"
        case nodeType = "node_type"
        case slug, title
        case sortOrder = "sort_order"
        case updatedAt = "updated_at"
        case path, page, children
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        parentID = try c.decodeIfPresent(Int.self, forKey: .parentID)
        nodeType = try c.decodeIfPresent(String.self, forKey: .nodeType) ?? "page"
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        page = try c.decodeIfPresent(McWikiPageSummary.self, forKey: .page)
        children = try c.decodeIfPresent([McWikiNavNodeDTO].self, forKey: .children) ?? []
    }
}

public struct McWikiCatalogGroup: Equatable, Identifiable, Sendable {
    public let id: String
    public let title: String
    public let pages: [McWikiPageSummary]
}

public struct McWikiCatalogResponse: Codable, Equatable, Sendable {
    public let schemaVersion: Int
    public let generatedAt: String?
    public let knowledgeBase: McWikiKnowledgeBaseDTO?
    public let nodes: [McWikiNavNodeDTO]

    enum CodingKeys: String, CodingKey {
        case schemaVersion = "schema_version"
        case generatedAt = "generated_at"
        case knowledgeBase = "knowledge_base"
        case nodes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schemaVersion = try c.decodeIfPresent(Int.self, forKey: .schemaVersion) ?? 1
        generatedAt = try c.decodeIfPresent(String.self, forKey: .generatedAt)
        knowledgeBase = try c.decodeIfPresent(McWikiKnowledgeBaseDTO.self, forKey: .knowledgeBase)
        nodes = try c.decodeIfPresent([McWikiNavNodeDTO].self, forKey: .nodes) ?? []
    }

    private func collectPages(from node: McWikiNavNodeDTO, groupTitle: String?) -> [McWikiPageSummary] {
        var result: [McWikiPageSummary] = []
        if var p = node.page {
            if p.title.isEmpty { p = McWikiPageSummary(id: p.id, slug: p.slug, title: node.title, format: p.format, currentVersion: p.currentVersion, updatedAt: p.updatedAt, path: p.path, summary: p.summary, groupTitle: groupTitle) }
            else { p.groupTitle = groupTitle }
            result.append(p)
        }
        for child in node.children {
            result.append(contentsOf: collectPages(from: child, groupTitle: groupTitle ?? node.title))
        }
        return result
    }

    public var groups: [McWikiCatalogGroup] {
        var out: [McWikiCatalogGroup] = []
        var topLoose: [McWikiPageSummary] = []
        if var root = knowledgeBase?.rootPage {
            root.groupTitle = knowledgeBase?.name.isEmpty == false ? knowledgeBase?.name : "首页"
            topLoose.append(root)
        }
        for node in nodes {
            if !node.children.isEmpty || node.nodeType.caseInsensitiveCompare("folder") == .orderedSame {
                let items = collectPages(from: node, groupTitle: node.title)
                if !items.isEmpty {
                    out.append(McWikiCatalogGroup(id: "node_\(node.id)", title: node.title, pages: items))
                }
            } else if var p = node.page {
                if p.title.isEmpty {
                    p = McWikiPageSummary(id: p.id, slug: p.slug, title: node.title, format: p.format, currentVersion: p.currentVersion, updatedAt: p.updatedAt, path: p.path, summary: p.summary, groupTitle: "基础指南")
                } else {
                    p.groupTitle = "基础指南"
                }
                topLoose.append(p)
            }
        }
        if !topLoose.isEmpty {
            let rootTitle = (knowledgeBase?.name.isEmpty == false ? knowledgeBase?.name : nil) ?? "文档导航"
            out.insert(McWikiCatalogGroup(id: "root_docs", title: rootTitle, pages: topLoose), at: 0)
        }
        return out
    }

    public var pages: [McWikiPageSummary] {
        var seen = Set<Int>()
        var result: [McWikiPageSummary] = []
        for group in groups {
            for page in group.pages where seen.insert(page.id).inserted {
                result.append(page)
            }
        }
        return result
    }
}

public struct McWikiPageDetail: Codable, Equatable, Sendable {
    public let id: Int
    public let slug: String
    public let title: String
    public let content: String
    public let format: String
    public let currentVersion: Int
    public let path: String
    public let createdAt: String?
    public let updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case id, slug, title, content, format
        case currentVersion = "current_version"
        case path
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    public init(
        id: Int = 0,
        slug: String = "",
        title: String = "",
        content: String = "",
        format: String = "markdown",
        currentVersion: Int = 1,
        path: String = "",
        createdAt: String? = nil,
        updatedAt: String? = nil
    ) {
        self.id = id
        self.slug = slug
        self.title = title
        self.content = content
        self.format = format
        self.currentVersion = currentVersion
        self.path = path
        self.createdAt = createdAt
        self.updatedAt = updatedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int.self, forKey: .id) ?? 0
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        format = try c.decodeIfPresent(String.self, forKey: .format) ?? "markdown"
        currentVersion = try c.decodeIfPresent(Int.self, forKey: .currentVersion) ?? 1
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct McWikiPageResponse: Codable, Equatable, Sendable {
    public let schemaVersion: Int
    public let knowledgeBase: McWikiKnowledgeBaseDTO?
    public let page: McWikiPageDetail

    enum CodingKeys: String, CodingKey {
        case schemaVersion = "schema_version"
        case knowledgeBase = "knowledge_base"
        case page
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schemaVersion = try c.decodeIfPresent(Int.self, forKey: .schemaVersion) ?? 1
        knowledgeBase = try c.decodeIfPresent(McWikiKnowledgeBaseDTO.self, forKey: .knowledgeBase)
        page = try c.decodeIfPresent(McWikiPageDetail.self, forKey: .page) ?? McWikiPageDetail()
    }
}

public struct McWikiReadingProgress: Codable, Equatable, Sendable {
    public let pageID: Int
    public let progressRatio: Double
    public let updatedAtMs: Int64

    public var progressPercent: Int {
        Int((min(1, max(0, progressRatio)) * 100).rounded())
    }

    public init(pageID: Int, progressRatio: Double, updatedAtMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) {
        self.pageID = pageID
        self.progressRatio = min(1, max(0, progressRatio))
        self.updatedAtMs = updatedAtMs
    }
}

extension McChatMessageDTO {
    func profile(in profiles: [String: McChatSenderProfileDTO]) -> McChatSenderProfileDTO? {
        let provider = (platform.isEmpty ? source : platform).lowercased()
        if source == "server" {
            return profiles["player:\(senderName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())"]
        }
        guard let senderID, !senderID.isEmpty else { return nil }
        return profiles["\(provider):\(senderID)"] ?? profiles[senderID]
    }
}

struct McChatHistory {
    private(set) var messages: [McChatMessageDTO] = []
    private(set) var profiles: [String: McChatSenderProfileDTO] = [:]
    private(set) var hasMore = false
    private var paginated = false

    mutating func merge(_ response: McChatLogsResponse, older: Bool) {
        var seen = Set(messages.map(\.id))
        let additions = response.messages.filter { seen.insert($0.id).inserted }
        if older {
            messages.insert(contentsOf: additions, at: 0)
            profiles.merge(response.senderProfiles) { existing, _ in existing }
            paginated = true
        } else {
            let latest = Dictionary(response.messages.map { ($0.id, $0) }, uniquingKeysWith: { _, new in new })
            messages = messages.map { latest[$0.id] ?? $0 } + additions
            profiles.merge(response.senderProfiles) { _, new in new }
        }
        if older || !paginated { hasMore = response.hasMore }
    }
}
