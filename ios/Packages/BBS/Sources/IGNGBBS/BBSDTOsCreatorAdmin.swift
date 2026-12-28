import Foundation

// MARK: - Creator & Admin DTOs

public struct BBSDailyBudgetDTO: Codable, Equatable, Sendable {
    public let allowed: Bool
    public let used: Int
    public let limit: Int
    public let level: Int

    public init(allowed: Bool = true, used: Int = 0, limit: Int = 5, level: Int = 1) {
        self.allowed = allowed; self.used = used; self.limit = limit; self.level = level
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        allowed = try c.decodeIfPresent(Bool.self, forKey: .allowed) ?? true
        used = try c.decodeIfPresent(Int.self, forKey: .used) ?? 0
        limit = try c.decodeIfPresent(Int.self, forKey: .limit) ?? 5
        level = try c.decodeIfPresent(Int.self, forKey: .level) ?? 1
    }
}

public struct BBSDailyViewsPointDTO: Codable, Equatable, Identifiable, Sendable {
    public let date: String
    public let views: Int
    public let totalViews: Int
    public let internalRef: Int
    public let searchRef: Int
    public let externalRef: Int
    public var id: String { date }

    enum CodingKeys: String, CodingKey {
        case date, views
        case totalViews = "total_views"
        case internalRef = "internal_ref"
        case searchRef = "search_ref"
        case externalRef = "external_ref"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        date = try c.decodeIfPresent(String.self, forKey: .date) ?? ""
        views = try c.decodeIfPresent(Int.self, forKey: .views) ?? 0
        totalViews = try c.decodeIfPresent(Int.self, forKey: .totalViews) ?? 0
        internalRef = try c.decodeIfPresent(Int.self, forKey: .internalRef) ?? 0
        searchRef = try c.decodeIfPresent(Int.self, forKey: .searchRef) ?? 0
        externalRef = try c.decodeIfPresent(Int.self, forKey: .externalRef) ?? 0
    }
}

public struct BBSCreatorTotalsDTO: Codable, Equatable, Sendable {
    public let posts: Int
    public let published: Int
    public let drafts: Int
    public let pending: Int
    public let rejected: Int
    public let views: Int
    public let likes: Int
    public let comments: Int

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        posts = try c.decodeIfPresent(Int.self, forKey: .posts) ?? 0
        published = try c.decodeIfPresent(Int.self, forKey: .published) ?? 0
        drafts = try c.decodeIfPresent(Int.self, forKey: .drafts) ?? 0
        pending = try c.decodeIfPresent(Int.self, forKey: .pending) ?? 0
        rejected = try c.decodeIfPresent(Int.self, forKey: .rejected) ?? 0
        views = try c.decodeIfPresent(Int.self, forKey: .views) ?? 0
        likes = try c.decodeIfPresent(Int.self, forKey: .likes) ?? 0
        comments = try c.decodeIfPresent(Int.self, forKey: .comments) ?? 0
    }
    public init() { posts = 0; published = 0; drafts = 0; pending = 0; rejected = 0; views = 0; likes = 0; comments = 0 }
}

public struct BBSCreatorTodosDTO: Codable, Equatable, Sendable {
    public let pendingPostInvites: Int
    public let pendingColumnEvents: Int
    public let pendingSubscriptions: Int
    public let rejectedPosts: Int

    enum CodingKeys: String, CodingKey {
        case pendingPostInvites = "pending_post_invites"
        case pendingColumnEvents = "pending_column_events"
        case pendingSubscriptions = "pending_subscriptions"
        case rejectedPosts = "rejected_posts"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        pendingPostInvites = try c.decodeIfPresent(Int.self, forKey: .pendingPostInvites) ?? 0
        pendingColumnEvents = try c.decodeIfPresent(Int.self, forKey: .pendingColumnEvents) ?? 0
        pendingSubscriptions = try c.decodeIfPresent(Int.self, forKey: .pendingSubscriptions) ?? 0
        rejectedPosts = try c.decodeIfPresent(Int.self, forKey: .rejectedPosts) ?? 0
    }
    public init() { pendingPostInvites = 0; pendingColumnEvents = 0; pendingSubscriptions = 0; rejectedPosts = 0 }
}

public struct BBSCreatorOverviewDTO: Codable, Equatable, Sendable {
    public let totals: BBSCreatorTotalsDTO
    public let dailyBudget: BBSDailyBudgetDTO
    public let risk: BBSRiskSummaryDTO
    public let todos: BBSCreatorTodosDTO
    public let viewsTrend: [BBSDailyViewsPointDTO]
    public let continueWriting: [BBSPostSummaryDTO]

    enum CodingKeys: String, CodingKey {
        case totals
        case dailyBudget = "daily_budget"
        case risk, todos
        case viewsTrend = "views_trend"
        case continueWriting = "continue_writing"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        totals = try c.decodeIfPresent(BBSCreatorTotalsDTO.self, forKey: .totals) ?? BBSCreatorTotalsDTO()
        dailyBudget = try c.decodeIfPresent(BBSDailyBudgetDTO.self, forKey: .dailyBudget) ?? BBSDailyBudgetDTO()
        risk = try c.decodeIfPresent(BBSRiskSummaryDTO.self, forKey: .risk) ?? BBSRiskSummaryDTO()
        todos = try c.decodeIfPresent(BBSCreatorTodosDTO.self, forKey: .todos) ?? BBSCreatorTodosDTO()
        viewsTrend = try c.decodeIfPresent([BBSDailyViewsPointDTO].self, forKey: .viewsTrend) ?? []
        continueWriting = try c.decodeIfPresent([BBSPostSummaryDTO].self, forKey: .continueWriting) ?? []
    }
}

public struct BBSPostDraftDTO: Codable, Equatable, Sendable {
    public let visibility: String?
    public let authorLimited: Bool?
    public let categoryId: String?
    public let coverMediaId: String?
    public let copyright: String?
    public let title: String
    public let content: String
    public let summary: String?
    public let tags: [String]
    public let format: String
    public let updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case visibility
        case authorLimited = "author_limited"
        case categoryId = "category_id"
        case coverMediaId = "cover_media_id"
        case copyright, title, content, summary, tags, format
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility)
        authorLimited = try c.decodeIfPresent(Bool.self, forKey: .authorLimited)
        categoryId = try c.decodeIfPresent(String.self, forKey: .categoryId)
        coverMediaId = try c.decodeIfPresent(String.self, forKey: .coverMediaId)
        copyright = try c.decodeIfPresent(String.self, forKey: .copyright)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        format = try c.decodeIfPresent(String.self, forKey: .format) ?? "markdown"
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct BBSPendingInviteDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let direction: String
    public let postId: String
    public let postTitle: String
    public let roleTitle: String
    public let permission: String
    public let status: String
    public let message: String?
    public let targetUser: BBSUserBriefDTO?
    public let counterparty: BBSUserBriefDTO?
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case direction
        case postId = "post_id"
        case postTitle = "post_title"
        case roleTitle = "role_title"
        case permission, status, message
        case targetUser = "target_user"
        case counterparty
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        direction = try c.decodeIfPresent(String.self, forKey: .direction) ?? "received"
        postId = try c.decodeIfPresent(String.self, forKey: .postId) ?? ""
        postTitle = try c.decodeIfPresent(String.self, forKey: .postTitle) ?? ""
        roleTitle = try c.decodeIfPresent(String.self, forKey: .roleTitle) ?? ""
        permission = try c.decodeIfPresent(String.self, forKey: .permission) ?? "edit"
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "pending"
        message = try c.decodeIfPresent(String.self, forKey: .message)
        targetUser = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .targetUser)
        counterparty = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .counterparty)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSCreatorInvitesDTO: Codable, Equatable, Sendable {
    public let received: [BBSPendingInviteDTO]
    public let sent: [BBSPendingInviteDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        received = try c.decodeIfPresent([BBSPendingInviteDTO].self, forKey: .received) ?? []
        sent = try c.decodeIfPresent([BBSPendingInviteDTO].self, forKey: .sent) ?? []
    }
}

public struct BBSCreatorPostDetailDTO: Codable, Equatable, Identifiable, Sendable {
    public var draftVisibility: String { draft?.visibility ?? visibility }
    public var draftAuthorLimited: Bool { draft?.authorLimited ?? authorLimited ?? false }
    public let authorLimited: Bool?
    public let reviewState: String?
    public let allowLateRelease: Bool?
    public let publicationState: String?
    public let id: String
    public let numericId: Int
    public let title: String
    public let content: String
    public let excerpt: String
    public let summary: String?
    public let format: String
    public let tags: [String]
    public let status: Int
    public let banStatus: Int
    public let visibility: String
    public let workspaceVersion: Int
    public let scheduleVersion: Int?
    public let scheduledAt: String?
    public let scheduleState: String?
    public let scheduled: BBSPostDraftDTO?
    public let coverMediaId: String?
    public let commentsEnabled: Bool
    public let copyright: String?
    public let canPublish: Bool
    public let category: BBSCategoryDTO?
    public let column: BBSColumnBriefDTO?
    public let draft: BBSPostDraftDTO?
    public let collaborators: [BBSPostCollaboratorDTO]
    public let pendingInvites: [BBSPendingInviteDTO]
    public let seriesIds: [String]
    public let versionsCount: Int
    public let dailyBudget: BBSDailyBudgetDTO
    public let isOwner: Bool
    public let canEdit: Bool
    public let moderationStatus: String?
    public let rejectionReason: String?
    public let suggestion: String?
    public let provisional: Bool
    public let riskAtSubmission: Bool
    public let mediaUrls: [String: String]
    public let mediaMeta: [String: BBSMediaMetaDTO]
    public let suggestedTags: [String]
    public let suggestedSummary: String?

    enum CodingKeys: String, CodingKey {
        case authorLimited = "author_limited"
        case reviewState = "review_state"
        case allowLateRelease = "allow_late_release"
        case publicationState = "publication_state"
        case id
        case numericId = "numeric_id"
        case title, content, excerpt, summary, format, tags, status
        case banStatus = "ban_status"
        case visibility
        case workspaceVersion = "workspace_version"
        case scheduleVersion = "schedule_version"
        case scheduledAt = "scheduled_at"
        case scheduleState = "schedule_state"
        case scheduled
        case coverMediaId = "cover_media_id"
        case commentsEnabled = "comments_enabled"
        case copyright
        case canPublish = "can_publish"
        case category, column, draft, collaborators
        case pendingInvites = "pending_invites"
        case seriesIds = "series_ids"
        case versionsCount = "versions_count"
        case dailyBudget = "daily_budget"
        case isOwner = "is_owner"
        case canEdit = "can_edit"
        case moderationStatus = "moderation_status"
        case rejectionReason = "rejection_reason"
        case suggestion, provisional
        case riskAtSubmission = "risk_at_submission"
        case mediaUrls = "media_urls"
        case mediaMeta = "media_meta"
        case suggestedTags = "suggested_tags"
        case suggestedSummary = "suggested_summary"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authorLimited = try c.decodeIfPresent(Bool.self, forKey: .authorLimited)
        reviewState = try c.decodeIfPresent(String.self, forKey: .reviewState)
        allowLateRelease = try c.decodeIfPresent(Bool.self, forKey: .allowLateRelease)
        publicationState = try c.decodeIfPresent(String.self, forKey: .publicationState)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        format = try c.decodeIfPresent(String.self, forKey: .format) ?? "markdown"
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        status = try c.decodeIfPresent(Int.self, forKey: .status) ?? 1
        banStatus = try c.decodeIfPresent(Int.self, forKey: .banStatus) ?? 0
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "public"
        workspaceVersion = try c.decodeIfPresent(Int.self, forKey: .workspaceVersion) ?? 0
        scheduleVersion = try c.decodeIfPresent(Int.self, forKey: .scheduleVersion)
        scheduledAt = try c.decodeIfPresent(String.self, forKey: .scheduledAt)
        scheduleState = try c.decodeIfPresent(String.self, forKey: .scheduleState)
        scheduled = try c.decodeIfPresent(BBSPostDraftDTO.self, forKey: .scheduled)
        coverMediaId = try c.decodeIfPresent(String.self, forKey: .coverMediaId)
        commentsEnabled = try c.decodeIfPresent(Bool.self, forKey: .commentsEnabled) ?? true
        copyright = try c.decodeIfPresent(String.self, forKey: .copyright)
        canPublish = try c.decodeIfPresent(Bool.self, forKey: .canPublish) ?? true
        category = try c.decodeIfPresent(BBSCategoryDTO.self, forKey: .category)
        column = try c.decodeIfPresent(BBSColumnBriefDTO.self, forKey: .column)
        draft = try c.decodeIfPresent(BBSPostDraftDTO.self, forKey: .draft)
        collaborators = try c.decodeIfPresent([BBSPostCollaboratorDTO].self, forKey: .collaborators) ?? []
        pendingInvites = try c.decodeIfPresent([BBSPendingInviteDTO].self, forKey: .pendingInvites) ?? []
        seriesIds = try c.decodeIfPresent([String].self, forKey: .seriesIds) ?? []
        versionsCount = try c.decodeIfPresent(Int.self, forKey: .versionsCount) ?? 0
        dailyBudget = try c.decodeIfPresent(BBSDailyBudgetDTO.self, forKey: .dailyBudget) ?? BBSDailyBudgetDTO()
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? true
        canEdit = try c.decodeIfPresent(Bool.self, forKey: .canEdit) ?? true
        moderationStatus = try c.decodeIfPresent(String.self, forKey: .moderationStatus)
        rejectionReason = try c.decodeIfPresent(String.self, forKey: .rejectionReason)
        suggestion = try c.decodeIfPresent(String.self, forKey: .suggestion)
        provisional = try c.decodeIfPresent(Bool.self, forKey: .provisional) ?? false
        riskAtSubmission = try c.decodeIfPresent(Bool.self, forKey: .riskAtSubmission) ?? false
        mediaUrls = try c.decodeIfPresent([String: String].self, forKey: .mediaUrls) ?? [:]
        mediaMeta = try c.decodeIfPresent([String: BBSMediaMetaDTO].self, forKey: .mediaMeta) ?? [:]
        suggestedTags = try c.decodeIfPresent([String].self, forKey: .suggestedTags) ?? []
        suggestedSummary = try c.decodeIfPresent(String.self, forKey: .suggestedSummary)
    }
}

public struct BBSPostSubmitResponseDTO: Codable, Equatable, Sendable {
    public let authorLimited: Bool?
    public let reviewState: String?
    public let allowLateRelease: Bool?
    public let publicationState: String?
    public let postId: String
    public let reviewId: String?
    public let provisional: Bool
    public let riskAtSubmission: Bool
    public let rejected: Bool
    public let moderationStatus: String

    enum CodingKeys: String, CodingKey {
        case authorLimited = "author_limited"
        case reviewState = "review_state"
        case allowLateRelease = "allow_late_release"
        case publicationState = "publication_state"
        case postId = "post_id"
        case reviewId = "review_id"
        case provisional
        case riskAtSubmission = "risk_at_submission"
        case rejected
        case moderationStatus = "moderation_status"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authorLimited = try c.decodeIfPresent(Bool.self, forKey: .authorLimited)
        reviewState = try c.decodeIfPresent(String.self, forKey: .reviewState)
        allowLateRelease = try c.decodeIfPresent(Bool.self, forKey: .allowLateRelease)
        publicationState = try c.decodeIfPresent(String.self, forKey: .publicationState)
        postId = try c.decodeIfPresent(String.self, forKey: .postId) ?? ""
        reviewId = try c.decodeIfPresent(String.self, forKey: .reviewId)
        provisional = try c.decodeIfPresent(Bool.self, forKey: .provisional) ?? false
        riskAtSubmission = try c.decodeIfPresent(Bool.self, forKey: .riskAtSubmission) ?? false
        rejected = try c.decodeIfPresent(Bool.self, forKey: .rejected) ?? false
        moderationStatus = try c.decodeIfPresent(String.self, forKey: .moderationStatus) ?? "pending"
    }
}

public struct BBSPostVersionDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let revisionNo: Int
    public let title: String
    public let excerpt: String
    public let content: String?
    public let format: String
    public let tags: [String]
    public let summary: String?
    public let publishedAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case revisionNo = "revision_no"
        case title, excerpt, content, format, tags, summary
        case publishedAt = "published_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        revisionNo = try c.decodeIfPresent(Int.self, forKey: .revisionNo) ?? 1
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content)
        format = try c.decodeIfPresent(String.self, forKey: .format) ?? "markdown"
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        publishedAt = try c.decodeIfPresent(String.self, forKey: .publishedAt)
    }
}

public struct BBSPostAnalyticsTotalsDTO: Codable, Equatable, Sendable {
    public let views: Int
    public let internalRef: Int
    public let searchRef: Int
    public let externalRef: Int
    enum CodingKeys: String, CodingKey {
        case views
        case internalRef = "internal_ref"
        case searchRef = "search_ref"
        case externalRef = "external_ref"
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        views = try c.decodeIfPresent(Int.self, forKey: .views) ?? 0
        internalRef = try c.decodeIfPresent(Int.self, forKey: .internalRef) ?? 0
        searchRef = try c.decodeIfPresent(Int.self, forKey: .searchRef) ?? 0
        externalRef = try c.decodeIfPresent(Int.self, forKey: .externalRef) ?? 0
    }
    public init() { views = 0; internalRef = 0; searchRef = 0; externalRef = 0 }
}

public struct BBSPostAnalyticsDTO: Codable, Equatable, Sendable {
    public let postId: String
    public let title: String
    public let lifetimeViews: Int
    public let likeCount: Int
    public let commentCount: Int
    public let windowDays: Int
    public let totals: BBSPostAnalyticsTotalsDTO
    public let daily: [BBSDailyViewsPointDTO]

    enum CodingKeys: String, CodingKey {
        case postId = "post_id"
        case title
        case lifetimeViews = "lifetime_views"
        case likeCount = "like_count"
        case commentCount = "comment_count"
        case windowDays = "window_days"
        case totals, daily
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        postId = try c.decodeIfPresent(String.self, forKey: .postId) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        lifetimeViews = try c.decodeIfPresent(Int.self, forKey: .lifetimeViews) ?? 0
        likeCount = try c.decodeIfPresent(Int.self, forKey: .likeCount) ?? 0
        commentCount = try c.decodeIfPresent(Int.self, forKey: .commentCount) ?? 0
        windowDays = try c.decodeIfPresent(Int.self, forKey: .windowDays) ?? 30
        totals = try c.decodeIfPresent(BBSPostAnalyticsTotalsDTO.self, forKey: .totals) ?? BBSPostAnalyticsTotalsDTO()
        daily = try c.decodeIfPresent([BBSDailyViewsPointDTO].self, forKey: .daily) ?? []
    }
}

public struct BBSSeriesSummaryDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String
    public let description: String?
    public let views: Int
    public let postCount: Int
    public let creator: BBSUserBriefDTO?
    public let createdAt: String?
    public let updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug, description, views
        case postCount = "post_count"
        case creator
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        views = try c.decodeIfPresent(Int.self, forKey: .views) ?? 0
        postCount = try c.decodeIfPresent(Int.self, forKey: .postCount) ?? 0
        creator = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .creator)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }
}

public struct BBSCreatorCommentDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let content: String
    public let status: Int
    public let folded: Bool
    public let likeCount: Int
    public let postId: String?
    public let postTitle: String
    public let author: BBSUserBriefDTO?
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case content, status, folded
        case likeCount = "like_count"
        case postId = "post_id"
        case postTitle = "post_title"
        case author
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        status = try c.decodeIfPresent(Int.self, forKey: .status) ?? 0
        folded = try c.decodeIfPresent(Bool.self, forKey: .folded) ?? false
        likeCount = try c.decodeIfPresent(Int.self, forKey: .likeCount) ?? 0
        postId = try c.decodeIfPresent(String.self, forKey: .postId)
        postTitle = try c.decodeIfPresent(String.self, forKey: .postTitle) ?? ""
        author = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .author)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSAppealDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let targetType: String
    public let targetId: String
    public let reason: String
    public let grounds: String?
    public let round: Int
    public let maxRounds: Int
    public let status: String
    public let decidedBy: String?
    public let reply: String?
    public let canAppealAgain: Bool
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case targetType = "target_type"
        case targetId = "target_id"
        case reason, grounds, round
        case maxRounds = "max_rounds"
        case status
        case decidedBy = "decided_by"
        case reply
        case canAppealAgain = "can_appeal_again"
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        targetType = try c.decodeIfPresent(String.self, forKey: .targetType) ?? "post"
        targetId = try c.decodeIfPresent(String.self, forKey: .targetId) ?? ""
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? ""
        grounds = try c.decodeIfPresent(String.self, forKey: .grounds)
        round = try c.decodeIfPresent(Int.self, forKey: .round) ?? 1
        maxRounds = try c.decodeIfPresent(Int.self, forKey: .maxRounds) ?? 3
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "pending"
        decidedBy = try c.decodeIfPresent(String.self, forKey: .decidedBy)
        reply = try c.decodeIfPresent(String.self, forKey: .reply)
        canAppealAgain = try c.decodeIfPresent(Bool.self, forKey: .canAppealAgain) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSCreatorReviewItemDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let targetType: String
    public let targetId: String
    public let targetTitle: String
    public let reviewType: String
    public let status: String
    public let outcome: String?
    public let rejectionReason: String?
    public let suggestion: String?
    public let hasPendingAppeal: Bool
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case targetType = "target_type"
        case targetId = "target_id"
        case targetTitle = "target_title"
        case reviewType = "review_type"
        case status, outcome
        case rejectionReason = "rejection_reason"
        case suggestion
        case hasPendingAppeal = "has_pending_appeal"
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        targetType = try c.decodeIfPresent(String.self, forKey: .targetType) ?? "post"
        targetId = try c.decodeIfPresent(String.self, forKey: .targetId) ?? ""
        targetTitle = try c.decodeIfPresent(String.self, forKey: .targetTitle) ?? ""
        reviewType = try c.decodeIfPresent(String.self, forKey: .reviewType) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? ""
        outcome = try c.decodeIfPresent(String.self, forKey: .outcome)
        rejectionReason = try c.decodeIfPresent(String.self, forKey: .rejectionReason)
        suggestion = try c.decodeIfPresent(String.self, forKey: .suggestion)
        hasPendingAppeal = try c.decodeIfPresent(Bool.self, forKey: .hasPendingAppeal) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSCreatorReviewsResponseDTO: Codable, Equatable, Sendable {
    public let risk: BBSRiskSummaryDTO
    public let reviews: [BBSCreatorReviewItemDTO]
    public let appeals: [BBSAppealDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        risk = try c.decodeIfPresent(BBSRiskSummaryDTO.self, forKey: .risk) ?? BBSRiskSummaryDTO()
        reviews = try c.decodeIfPresent([BBSCreatorReviewItemDTO].self, forKey: .reviews) ?? []
        appeals = try c.decodeIfPresent([BBSAppealDTO].self, forKey: .appeals) ?? []
    }
}

public struct BBSMediaQuotaDTO: Codable, Equatable, Sendable {
    public let usedBytes: Int64
    public let limitBytes: Int64

    enum CodingKeys: String, CodingKey {
        case usedBytes = "used_bytes"
        case limitBytes = "limit_bytes"
    }

    public init(usedBytes: Int64 = 0, limitBytes: Int64 = 104_857_600) {
        self.usedBytes = usedBytes; self.limitBytes = limitBytes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        usedBytes = try c.decodeIfPresent(Int64.self, forKey: .usedBytes) ?? 0
        limitBytes = try c.decodeIfPresent(Int64.self, forKey: .limitBytes) ?? 104_857_600
    }
}

public struct BBSCreatorMediaFileDTO: Codable, Equatable, Identifiable, Sendable {
    public let authorLimited: Bool?
    public let reviewState: String?
    public let visibility: String?
    public let display: String?
    public let accessGeneration: Int64?
    public let accessSyncStatus: String?
    public let accessState: String?
    public let warningChallenge: String?
    public let warningMessage: String?
    public let restrictedWarning: Bool?
    public let id: String
    public let rawId: String
    public let url: String
    public let markdownUrl: String
    public let originalName: String?
    public let mimeType: String?
    public let sizeBytes: Int64
    public let width: Int
    public let height: Int
    public let status: String
    public let auditStatus: String
    public let auditReason: String?
    public let appealStatus: String
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case authorLimited = "author_limited"
        case reviewState = "review_state"
        case visibility
        case display
        case accessGeneration = "access_generation"
        case accessSyncStatus = "access_sync_status"
        case accessState = "access_state"
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case restrictedWarning = "restricted_warning"
        case id
        case rawId = "raw_id"
        case url
        case markdownUrl = "markdown_url"
        case originalName = "original_name"
        case mimeType = "mime_type"
        case sizeBytes = "size_bytes"
        case width, height, status
        case auditStatus = "audit_status"
        case auditReason = "audit_reason"
        case appealStatus = "appeal_status"
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authorLimited = try c.decodeIfPresent(Bool.self, forKey: .authorLimited)
        reviewState = try c.decodeIfPresent(String.self, forKey: .reviewState)
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility)
        display = try c.decodeIfPresent(String.self, forKey: .display)
        accessGeneration = try c.decodeIfPresent(Int64.self, forKey: .accessGeneration)
        accessSyncStatus = try c.decodeIfPresent(String.self, forKey: .accessSyncStatus)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        restrictedWarning = try c.decodeIfPresent(Bool.self, forKey: .restrictedWarning)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        rawId = try c.decodeIfPresent(String.self, forKey: .rawId) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
        markdownUrl = try c.decodeIfPresent(String.self, forKey: .markdownUrl) ?? ""
        originalName = try c.decodeIfPresent(String.self, forKey: .originalName)
        mimeType = try c.decodeIfPresent(String.self, forKey: .mimeType)
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes) ?? 0
        width = try c.decodeIfPresent(Int.self, forKey: .width) ?? 0
        height = try c.decodeIfPresent(Int.self, forKey: .height) ?? 0
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "active"
        auditStatus = try c.decodeIfPresent(String.self, forKey: .auditStatus) ?? "passed"
        auditReason = try c.decodeIfPresent(String.self, forKey: .auditReason)
        appealStatus = try c.decodeIfPresent(String.self, forKey: .appealStatus) ?? "none"
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }

    public var needsWarning: Bool {
        accessState == "WARNING" || display == "WARN_IMAGE" ||
            (accessState != "ALLOW" && (authorLimited == true || restrictedWarning == true || auditStatus == "rejected"))
    }

    public var isPrivate: Bool { visibility?.uppercased() == "PRIVATE" }

    public var accessSyncNotice: String? {
        switch accessSyncStatus {
        case "PENDING": "存储节点正在同步，此前公开的链接可能仍可访问。"
        case "CACHE_EXPIRY": "此前公开的链接可能仍可访问，缓存到期后将失效。"
        default: nil
        }
    }

    public var accessLabel: String {
        let prefix = isPrivate ? "仅自己" : "公开"
        if authorLimited == true { return prefix + " · 自标限制查看" }
        if needsWarning { return prefix + " · 限制查看" }
        if reviewState == "PENDING" || auditStatus == "pending" { return prefix + " · 待审核" }
        return prefix
    }

    public var resolvedMarkdownLink: String {
        if !markdownUrl.isEmpty { return markdownUrl }
        return url
    }
}

public struct BBSCreatorMediaListDTO: Codable, Equatable, Sendable {
    public let data: [BBSCreatorMediaFileDTO]
    public let pagination: BBSPaginationDTO
    public let quota: BBSMediaQuotaDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([BBSCreatorMediaFileDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(BBSPaginationDTO.self, forKey: .pagination) ?? BBSPaginationDTO()
        quota = try c.decodeIfPresent(BBSMediaQuotaDTO.self, forKey: .quota) ?? BBSMediaQuotaDTO()
    }
}

public struct BBSAdminReviewItemDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let targetType: String
    public let targetId: String
    public let reviewType: String
    public let status: String
    public let outcome: String?
    public let priority: Int
    public let titleSnapshot: String?
    public let contentSnapshot: String?
    public let reason: String?
    public let reasonCode: String?
    public let suggestion: String?
    public let reporter: BBSUserBriefDTO?
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case targetType = "target_type"
        case targetId = "target_id"
        case reviewType = "review_type"
        case status, outcome, priority
        case titleSnapshot = "title_snapshot"
        case contentSnapshot = "content_snapshot"
        case reason
        case reasonCode = "reason_code"
        case suggestion, reporter
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        targetType = try c.decodeIfPresent(String.self, forKey: .targetType) ?? "post"
        targetId = try c.decodeIfPresent(String.self, forKey: .targetId) ?? ""
        reviewType = try c.decodeIfPresent(String.self, forKey: .reviewType) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? ""
        outcome = try c.decodeIfPresent(String.self, forKey: .outcome)
        priority = try c.decodeIfPresent(Int.self, forKey: .priority) ?? 0
        titleSnapshot = try c.decodeIfPresent(String.self, forKey: .titleSnapshot)
        contentSnapshot = try c.decodeIfPresent(String.self, forKey: .contentSnapshot)
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        reasonCode = try c.decodeIfPresent(String.self, forKey: .reasonCode)
        suggestion = try c.decodeIfPresent(String.self, forKey: .suggestion)
        reporter = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .reporter)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSAdminRiskEntryDTO: Codable, Equatable, Identifiable, Sendable {
    public let user: BBSUserBriefDTO
    public let scope: String
    public let triggerKind: String
    public let reason: String?
    public let triggeredAt: String?
    public let activeUntil: String?
    public var id: String { "\(user.id)_\(scope)" }

    enum CodingKeys: String, CodingKey {
        case user, scope
        case triggerKind = "trigger_kind"
        case reason
        case triggeredAt = "triggered_at"
        case activeUntil = "active_until"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        user = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .user) ?? BBSUserBriefDTO()
        scope = try c.decodeIfPresent(String.self, forKey: .scope) ?? "article"
        triggerKind = try c.decodeIfPresent(String.self, forKey: .triggerKind) ?? "manual"
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        triggeredAt = try c.decodeIfPresent(String.self, forKey: .triggeredAt)
        activeUntil = try c.decodeIfPresent(String.self, forKey: .activeUntil)
    }
}

public struct BBSRespondActionResultDTO: Codable, Equatable, Sendable {
    public let id: String
    public let status: String
    public let message: String?

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? ""
        message = try c.decodeIfPresent(String.self, forKey: .message)
    }
}

public struct BBSReportSubmitResponseDTO: Codable, Equatable, Sendable {
    public let reviewId: String
    public let status: String
    enum CodingKeys: String, CodingKey { case reviewId = "review_id"; case status }
}

public struct BBSAppealSubmitResponseDTO: Codable, Equatable, Sendable {
    public let reviewId: String
    public let round: Int
    public let maxRounds: Int
    public let status: String
    enum CodingKeys: String, CodingKey {
        case reviewId = "review_id"; case round; case maxRounds = "max_rounds"; case status
    }
}

public struct BBSMarkInboxReadResponseDTO: Codable, Equatable, Sendable {
    public let markedAll: Bool
    public let itemId: String?
    public let isRead: Bool
    enum CodingKeys: String, CodingKey {
        case markedAll = "marked_all"; case itemId = "item_id"; case isRead = "is_read"
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        markedAll = try c.decodeIfPresent(Bool.self, forKey: .markedAll) ?? false
        itemId = try c.decodeIfPresent(String.self, forKey: .itemId)
        isRead = try c.decodeIfPresent(Bool.self, forKey: .isRead) ?? false
    }
}

struct BBSAdminUserDTO: Codable, Identifiable, Sendable {
    let id: String
    let username: String
    let nickname: String?
    let status: String
    let postCount: Int
    let commentCount: Int

    enum CodingKeys: String, CodingKey {
        case id, username, nickname, status
        case postCount = "post_count"
        case commentCount = "comment_count"
    }

    var displayName: String { nickname.flatMap { $0.isEmpty ? nil : $0 } ?? username }
}

struct BBSRiskActionResponse: Decodable, Sendable {
    let userId: String
    let scope: String
    let action: String

    enum CodingKeys: String, CodingKey {
        case userId = "user_id"
        case scope, action
    }
}
