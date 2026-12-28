import Foundation

// MARK: - Social & Interaction Requests

public struct BBSCreateCommentRequest: Codable, Equatable, Sendable {
    public let content: String
    public let parentId: String?
    public let reEditCommentId: String?
    public let mentionUserIds: [String]?

    enum CodingKeys: String, CodingKey {
        case content
        case parentId = "parent_id"
        case reEditCommentId = "re_edit_comment_id"
        case mentionUserIds = "mention_user_ids"
    }

    public init(content: String, parentId: String? = nil, reEditCommentId: String? = nil, mentionUserIds: [String]? = nil) {
        self.content = content; self.parentId = parentId
        self.reEditCommentId = reEditCommentId; self.mentionUserIds = mentionUserIds
    }
}

public struct BBSColumnMembershipRequest: Codable, Equatable, Sendable {
    public let message: String?
    public init(message: String? = nil) { self.message = message }
}

public struct BBSColumnSubscriptionRequest: Codable, Equatable, Sendable {
    public let verification: String?
    public let message: String?
    public init(verification: String? = nil, message: String? = nil) {
        self.verification = verification; self.message = message
    }
}

public struct BBSMarkInboxReadRequest: Codable, Equatable, Sendable {
    public let markAll: Bool
    public let scope: String?
    public let itemId: String?
    enum CodingKeys: String, CodingKey {
        case markAll = "mark_all"; case scope; case itemId = "item_id"
    }
    public init(markAll: Bool = false, scope: String? = nil, itemId: String? = nil) {
        self.markAll = markAll; self.scope = scope; self.itemId = itemId
    }
}

public struct BBSCreateReportRequest: Codable, Equatable, Sendable {
    public let targetType: String
    public let targetId: String
    public let reasonCode: String
    public let reason: String?
    enum CodingKeys: String, CodingKey {
        case targetType = "target_type"; case targetId = "target_id"
        case reasonCode = "reason_code"; case reason
    }
    public init(targetType: String, targetId: String, reasonCode: String, reason: String? = nil) {
        self.targetType = targetType; self.targetId = targetId
        self.reasonCode = reasonCode; self.reason = reason
    }
}

public struct BBSCreateAppealRequest: Codable, Equatable, Sendable {
    public let targetType: String
    public let targetId: String
    public let reason: String
    public let grounds: String
    enum CodingKeys: String, CodingKey {
        case targetType = "target_type"; case targetId = "target_id"; case reason; case grounds
    }
    public init(targetType: String, targetId: String, reason: String, grounds: String = "OTHER") {
        self.targetType = targetType; self.targetId = targetId; self.reason = reason; self.grounds = grounds
    }
}

public struct BBSUpdateUserPreferencesPatch: Codable, Equatable, Sendable {
    public let excludedCategoryIds: [String]?
    public let excludedTags: [String]?
    public let excludedUserIds: [String]?
    public let hideAi: Bool?
    enum CodingKeys: String, CodingKey {
        case excludedCategoryIds = "excluded_category_ids"
        case excludedTags = "excluded_tags"
        case excludedUserIds = "excluded_user_ids"
        case hideAi = "hide_ai"
    }
    public init(excludedCategoryIds: [String]? = nil, excludedTags: [String]? = nil, excludedUserIds: [String]? = nil, hideAi: Bool? = nil) {
        self.excludedCategoryIds = excludedCategoryIds; self.excludedTags = excludedTags
        self.excludedUserIds = excludedUserIds; self.hideAi = hideAi
    }
}

public struct BBSUpdateMySettingsRequest: Codable, Equatable, Sendable {
    public let bio: String?
    public let allowFollowersVisibility: Bool?
    public let allowFavoritesVisibility: Bool?
    public let preferences: BBSUpdateUserPreferencesPatch?
    enum CodingKeys: String, CodingKey {
        case bio
        case allowFollowersVisibility = "allow_followers_visibility"
        case allowFavoritesVisibility = "allow_favorites_visibility"
        case preferences
    }
    public init(bio: String? = nil, allowFollowersVisibility: Bool? = nil, allowFavoritesVisibility: Bool? = nil, preferences: BBSUpdateUserPreferencesPatch? = nil) {
        self.bio = bio; self.allowFollowersVisibility = allowFollowersVisibility
        self.allowFavoritesVisibility = allowFavoritesVisibility; self.preferences = preferences
    }
}

public struct BBSUpsertBlockRuleRequest: Codable, Equatable, Sendable {
    public let targetUserId: String
    public let blockFollow: Bool
    public let blockView: Bool
    enum CodingKeys: String, CodingKey {
        case targetUserId = "target_user_id"; case blockFollow = "block_follow"; case blockView = "block_view"
    }
    public init(targetUserId: String, blockFollow: Bool = false, blockView: Bool = false) {
        self.targetUserId = targetUserId; self.blockFollow = blockFollow; self.blockView = blockView
    }
}

// MARK: - Creator Requests

public struct BBSCreateCreatorPostRequest: Codable, Equatable, Sendable {
    public let authorLimited: Bool?
    public let allowLateRelease: Bool?
    public let categoryId: String
    public let title: String
    public let content: String
    public let summary: String?
    public let tags: [String]?
    public let format: String
    public let visibility: String
    public let columnId: String?
    public let saveAsDraft: Bool
    enum CodingKeys: String, CodingKey {
        case authorLimited = "author_limited"
        case allowLateRelease = "allow_late_release"
        case categoryId = "category_id"; case title, content, summary, tags, format, visibility
        case columnId = "column_id"; case saveAsDraft = "save_as_draft"
    }
    public init(
        categoryId: String, title: String, content: String, summary: String? = nil,
        tags: [String]? = nil, format: String = "markdown", visibility: String = "public",
        columnId: String? = nil, saveAsDraft: Bool = false,
        authorLimited: Bool? = nil, allowLateRelease: Bool? = nil
    ) {
        self.authorLimited = authorLimited
        self.allowLateRelease = allowLateRelease
        self.categoryId = categoryId; self.title = title; self.content = content
        self.summary = summary; self.tags = tags; self.format = format
        self.visibility = visibility; self.columnId = columnId; self.saveAsDraft = saveAsDraft
    }
}

public struct BBSUpdateCreatorPostRequest: Codable, Equatable, Sendable {
    public let authorLimited: Bool?
    public let allowLateRelease: Bool?
    public let expectedVersion: Int?
    public let coverMediaId: String?
    public let commentsEnabled: Bool?
    public let copyright: String?
    public let title: String?
    public let content: String?
    public let summary: String?
    public let tags: [String]?
    public let format: String?
    public let categoryId: String?
    public let columnId: String?
    public let visibility: String?
    enum CodingKeys: String, CodingKey {
        case authorLimited = "author_limited"
        case allowLateRelease = "allow_late_release"
        case expectedVersion = "expected_version"
        case coverMediaId = "cover_media_id"
        case commentsEnabled = "comments_enabled"
        case copyright, title, content, summary, tags, format
        case categoryId = "category_id"
        case columnId = "column_id"
        case visibility
    }
    public init(
        expectedVersion: Int? = nil, coverMediaId: String? = nil, commentsEnabled: Bool? = nil,
        copyright: String? = nil, title: String? = nil, content: String? = nil,
        summary: String? = nil, tags: [String]? = nil, format: String? = nil,
        categoryId: String? = nil, columnId: String? = nil, visibility: String? = nil,
        authorLimited: Bool? = nil, allowLateRelease: Bool? = nil
    ) {
        self.authorLimited = authorLimited
        self.allowLateRelease = allowLateRelease
        self.expectedVersion = expectedVersion; self.coverMediaId = coverMediaId
        self.commentsEnabled = commentsEnabled; self.copyright = copyright
        self.title = title; self.content = content; self.summary = summary
        self.tags = tags; self.format = format; self.categoryId = categoryId
        self.columnId = columnId; self.visibility = visibility
    }
}

public struct BBSSubmitCreatorPostRequest: Codable, Equatable, Sendable {
    public let authorLimited: Bool?
    public let allowLateRelease: Bool?
    public let title: String?
    public let content: String?
    public let summary: String?
    public let tags: [String]?
    public let format: String?
    enum CodingKeys: String, CodingKey {
        case authorLimited = "author_limited"
        case allowLateRelease = "allow_late_release"
        case title, content, summary, tags, format
    }
    public init(title: String? = nil, content: String? = nil, summary: String? = nil, tags: [String]? = nil, format: String? = nil,
        authorLimited: Bool? = nil, allowLateRelease: Bool? = nil
    ) {
        self.authorLimited = authorLimited
        self.allowLateRelease = allowLateRelease
        self.title = title; self.content = content; self.summary = summary; self.tags = tags; self.format = format
    }
}

public struct BBSRestorePostVersionRequest: Codable, Equatable, Sendable {
    public let expectedVersion: Int?
    public let revisionNo: Int
    enum CodingKeys: String, CodingKey {
        case expectedVersion = "expected_version"; case revisionNo = "revision_no"
    }
    public init(expectedVersion: Int? = nil, revisionNo: Int) {
        self.expectedVersion = expectedVersion; self.revisionNo = revisionNo
    }
}

public struct BBSRespondInviteRequest: Codable, Equatable, Sendable {
    public let action: String
    public init(action: String) { self.action = action }
}

public struct BBSCreateCreatorColumnRequest: Codable, Equatable, Sendable {
    public let name: String
    public let slug: String
    public let description: String?
    public let joinMode: String
    enum CodingKeys: String, CodingKey { case name, slug, description; case joinMode = "join_mode" }
    public init(name: String, slug: String, description: String? = nil, joinMode: String = "open") {
        self.name = name; self.slug = slug; self.description = description; self.joinMode = joinMode
    }
}

public struct BBSCreateSeriesRequest: Codable, Equatable, Sendable {
    public let name: String
    public let slug: String
    public let description: String?
    public init(name: String, slug: String, description: String? = nil) {
        self.name = name; self.slug = slug; self.description = description
    }
}

public struct BBSMediaAppealRequest: Codable, Equatable, Sendable {
    public let reason: String
    public init(reason: String) { self.reason = reason }
}

// MARK: - Admin Requests

public struct BBSAdminDecideReviewRequest: Codable, Equatable, Sendable {
    public let decision: String
    public let reason: String?
    public let suggestion: String?
    public init(decision: String, reason: String? = nil, suggestion: String? = nil) {
        self.decision = decision; self.reason = reason; self.suggestion = suggestion
    }
}

public struct BBSAdminDecideReportRequest: Codable, Equatable, Sendable {
    public let action: String
    public let reason: String?
    public let suggestion: String?
    public init(action: String, reason: String? = nil, suggestion: String? = nil) {
        self.action = action; self.reason = reason; self.suggestion = suggestion
    }
}

public struct BBSAdminManageRiskRequest: Codable, Equatable, Sendable {
    public let userId: String
    public let scope: String
    public let action: String
    public let days: Int?
    public let reason: String?
    enum CodingKeys: String, CodingKey {
        case userId = "user_id"; case scope, action, days, reason
    }
    public init(userId: String, scope: String, action: String, days: Int? = nil, reason: String? = nil) {
        self.userId = userId; self.scope = scope; self.action = action; self.days = days; self.reason = reason
    }
}

struct BBSAdminPostPatch: Encodable, Sendable {
    let banStatus: Int
    enum CodingKeys: String, CodingKey { case banStatus = "ban_status" }
}

enum BBSAdminColumnPatch: Encodable, Sendable {
    case restoreBio
    case inviteOnly

    enum CodingKeys: String, CodingKey {
        case bioStatus = "bio_status"
        case joinMode = "join_mode"
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .restoreBio: try c.encode(0, forKey: .bioStatus)
        case .inviteOnly: try c.encode("invite_only", forKey: .joinMode)
        }
    }
}

struct BBSArticleAction: Encodable, Sendable {
    enum Action: String, Encodable, Sendable {
        case trash, restore, copy, unpublish, cancel, schedule, reschedule, permission, submit
    }

    let action: Action
    let expectedVersion: Int
    var replaceVersion: Int?
    var scheduledAt: String?
    var authorLimited: Bool?
    var allowLateRelease: Bool?
    var collaboratorID: String?
    var canPublish: Bool?

    enum CodingKeys: String, CodingKey {
        case action
        case expectedVersion = "expected_version"
        case replaceVersion = "replace_version"
        case scheduledAt = "scheduled_at"
        case authorLimited = "author_limited"
        case allowLateRelease = "allow_late_release"
        case collaboratorID = "collaborator_id"
        case canPublish = "can_publish"
    }
}

struct BBSArticleActionResult: Decodable, Sendable {
    let postID: String
    let workspaceVersion: Int
    let copyID: String?
    let authorLimited: Bool?
    let allowLateRelease: Bool?
    let publicationState: String?
    let reviewState: String?
    let provisional: Bool?

    var publicationLabel: String {
        switch publicationState {
        case "LIVE": reviewState == "PENDING" ? "已发布，后台审核中" : "已发布"
        case "LIMITED": reviewState == "SKIPPED_SELF" ? "已按限制查看发布，跳过审核" : "已按限制查看发布"
        case "PRIVATE": authorLimited == true ? "仅自己可见，打开前会有提醒" : "仅自己可见"
        case "WAIT_REVIEW": "等待审核，当前版本尚未发布"
        case "SCHEDULED": "已安排定时发布"
        case "DRAFT": "已保存草稿"
        default: provisional == true ? "已发布，后台审核中" : "已提交，请在文章管理查看发布状态"
        }
    }
    enum CodingKeys: String, CodingKey {
        case postID = "post_id"
        case workspaceVersion = "workspace_version"
        case copyID = "copy_id"
        case authorLimited = "author_limited"
        case allowLateRelease = "allow_late_release"
        case publicationState = "publication_state"
        case reviewState = "review_state"
        case provisional
    }
}

struct BBSInviteRequest: Encodable, Sendable {
    let targetUserID: String
    let roleTitle: String
    let permission: String

    enum CodingKeys: String, CodingKey {
        case targetUserID = "target_user_id"
        case roleTitle = "role_title"
        case permission
    }
}

struct BBSMediaAccessRequest: Encodable, Sendable {
    let visibility: String
    let authorLimited: Bool
    let expectedGeneration: Int64

    enum CodingKeys: String, CodingKey {
        case visibility
        case authorLimited = "author_limited"
        case expectedGeneration = "expected_generation"
    }
}
