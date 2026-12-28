import Foundation
import IGNGCore

// MARK: - Collaborators, Series, Media, Post Detail

public struct BBSPostCollaboratorDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let roleTitle: String
    public let permission: String
    public let canPublish: Bool
    public let user: BBSUserBriefDTO?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case roleTitle = "role_title"
        case permission
        case canPublish = "can_publish"
        case user
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        roleTitle = try c.decodeIfPresent(String.self, forKey: .roleTitle) ?? "联合作者"
        permission = try c.decodeIfPresent(String.self, forKey: .permission) ?? "view_credit"
        canPublish = try c.decodeIfPresent(Bool.self, forKey: .canPublish) ?? true
        user = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .user)
    }
}

public struct BBSPostSeriesNavDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String
    public let description: String?
    public let currentIndex: Int
    public let totalChapters: Int
    public let prevPost: BBSSeriesChapterDTO?
    public let nextPost: BBSSeriesChapterDTO?
    public let chapters: [BBSSeriesChapterDTO]

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug, description
        case currentIndex = "current_index"
        case totalChapters = "total_chapters"
        case prevPost = "prev_post"
        case nextPost = "next_post"
        case chapters
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        currentIndex = try c.decodeIfPresent(Int.self, forKey: .currentIndex) ?? 0
        totalChapters = try c.decodeIfPresent(Int.self, forKey: .totalChapters) ?? 0
        prevPost = try c.decodeIfPresent(BBSSeriesChapterDTO.self, forKey: .prevPost)
        nextPost = try c.decodeIfPresent(BBSSeriesChapterDTO.self, forKey: .nextPost)
        chapters = try c.decodeIfPresent([BBSSeriesChapterDTO].self, forKey: .chapters) ?? []
    }
}

public struct BBSPostViewerStateDTO: Codable, Equatable, Sendable {
    public var isLiked: Bool
    public var isFavorited: Bool
    public var isFollowingAuthor: Bool
    public let isOwner: Bool
    public let canEdit: Bool
    public let canManage: Bool

    enum CodingKeys: String, CodingKey {
        case isLiked = "is_liked"
        case isFavorited = "is_favorited"
        case isFollowingAuthor = "is_following_author"
        case isOwner = "is_owner"
        case canEdit = "can_edit"
        case canManage = "can_manage"
    }

    public init(isLiked: Bool = false, isFavorited: Bool = false, isFollowingAuthor: Bool = false, isOwner: Bool = false, canEdit: Bool = false, canManage: Bool = false) {
        self.isLiked = isLiked; self.isFavorited = isFavorited; self.isFollowingAuthor = isFollowingAuthor
        self.isOwner = isOwner; self.canEdit = canEdit; self.canManage = canManage
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        isLiked = try c.decodeIfPresent(Bool.self, forKey: .isLiked) ?? false
        isFavorited = try c.decodeIfPresent(Bool.self, forKey: .isFavorited) ?? false
        isFollowingAuthor = try c.decodeIfPresent(Bool.self, forKey: .isFollowingAuthor) ?? false
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        canEdit = try c.decodeIfPresent(Bool.self, forKey: .canEdit) ?? false
        canManage = try c.decodeIfPresent(Bool.self, forKey: .canManage) ?? false
    }
}

public struct BBSMediaMetaDTO: Codable, Equatable, Sendable {
    public let width: Int
    public let height: Int
    public let mimeType: String?
    public let display: String?
    public let accessState: String?
    public let warningChallenge: String?
    public let warningMessage: String?
    public let restrictedWarning: Bool?

    enum CodingKeys: String, CodingKey {
        case width, height
        case mimeType = "mime_type"
        case display
        case accessState = "access_state"
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case restrictedWarning = "restricted_warning"
    }

    public init(upload: BBSCreatorMediaFileDTO) {
        width = upload.width
        height = upload.height
        mimeType = upload.mimeType
        display = upload.needsWarning ? "WARN_IMAGE" : upload.display
        accessState = upload.accessState
        warningChallenge = upload.warningChallenge
        warningMessage = upload.warningMessage
        restrictedWarning = upload.restrictedWarning
    }

    public init(width: Int = 0, height: Int = 0, mimeType: String? = nil) {
        self.width = width; self.height = height; self.mimeType = mimeType
        display = nil; accessState = nil; warningChallenge = nil
        warningMessage = nil; restrictedWarning = nil
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        width = try c.decodeIfPresent(Int.self, forKey: .width) ?? 0
        height = try c.decodeIfPresent(Int.self, forKey: .height) ?? 0
        mimeType = try c.decodeIfPresent(String.self, forKey: .mimeType)
        display = try c.decodeIfPresent(String.self, forKey: .display)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        restrictedWarning = try c.decodeIfPresent(Bool.self, forKey: .restrictedWarning)
    }

    public var aspectRatio: CGFloat? {
        guard width > 0, height > 0 else { return nil }
        return CGFloat(width) / CGFloat(height)
    }
}

public struct BBSColumnSummaryDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String
    public let description: String?
    public let rawDescription: String?
    public let bioStatus: Int
    public let joinMode: String
    public let visitorViewScope: String
    public let subscriptionMode: String
    public let parentId: String?
    public let creator: BBSUserBriefDTO?
    public let categories: [BBSCategoryDTO]
    public let memberCount: Int
    public let postCount: Int
    public let subscriberCount: Int
    public let childCount: Int
    public let myRole: String?
    public let createdAt: String?
    public let updatedAt: String?
    public let webUrl: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug, description
        case rawDescription = "raw_description"
        case bioStatus = "bio_status"
        case joinMode = "join_mode"
        case visitorViewScope = "visitor_view_scope"
        case subscriptionMode = "subscription_mode"
        case parentId = "parent_id"
        case creator, categories
        case memberCount = "member_count"
        case postCount = "post_count"
        case subscriberCount = "subscriber_count"
        case childCount = "child_count"
        case myRole = "my_role"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case webUrl = "web_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        rawDescription = try c.decodeIfPresent(String.self, forKey: .rawDescription)
        bioStatus = try c.decodeIfPresent(Int.self, forKey: .bioStatus) ?? 0
        joinMode = try c.decodeIfPresent(String.self, forKey: .joinMode) ?? "open"
        visitorViewScope = try c.decodeIfPresent(String.self, forKey: .visitorViewScope) ?? "all"
        subscriptionMode = try c.decodeIfPresent(String.self, forKey: .subscriptionMode) ?? "direct"
        parentId = try c.decodeIfPresent(String.self, forKey: .parentId)
        creator = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .creator)
        categories = try c.decodeIfPresent([BBSCategoryDTO].self, forKey: .categories) ?? []
        memberCount = try c.decodeIfPresent(Int.self, forKey: .memberCount) ?? 0
        postCount = try c.decodeIfPresent(Int.self, forKey: .postCount) ?? 0
        subscriberCount = try c.decodeIfPresent(Int.self, forKey: .subscriberCount) ?? 0
        childCount = try c.decodeIfPresent(Int.self, forKey: .childCount) ?? 0
        myRole = try c.decodeIfPresent(String.self, forKey: .myRole)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        webUrl = try c.decodeIfPresent(String.self, forKey: .webUrl)
    }
}

public struct BBSPostDetailDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let title: String
    public let excerpt: String
    public let summary: String?
    public let content: String
    public let format: String
    public let tags: [String]
    public var views: Int
    public var likeCount: Int
    public var commentCount: Int
    public let hotScore: Int
    public let status: Int
    public let banStatus: Int
    public let visibility: String
    public let lifecycle: String
    public let restriction: String
    public let wordCount: Int
    public let readingMinutes: Int
    public let restrictedWarning: Bool
    public let restrictedReason: String?
    public let accessState: String?
    public let warningChallenge: String?
    public let warningMessage: String?
    public var requiresWarning: Bool {
        accessState.map { $0 != "ALLOW" } ?? (restrictedWarning || banStatus == 4)
    }
    public let author: BBSUserBriefDTO?
    public let category: BBSCategoryDTO?
    public let collaborators: [BBSPostCollaboratorDTO]
    public let column: BBSColumnSummaryDTO?
    public let series: BBSPostSeriesNavDTO?
    public var viewerState: BBSPostViewerStateDTO
    public let mediaUrls: [String: String]
    public let mediaMeta: [String: BBSMediaMetaDTO]
    public let moderationStatus: String?
    public let rejectionReason: String?
    public let suggestion: String?
    public let readingState: BBSReadingStateDTO?
    public let readingProgress: BBSReadingProgressDTO?
    public let firstPublishedAt: String?
    public let commentsEnabled: Bool
    public let coverUrl: String?
    public let copyright: String?
    public let createdAt: String?
    public let updatedAt: String?
    public let webUrl: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case title, excerpt, summary, content, format, tags, views
        case likeCount = "like_count"
        case commentCount = "comment_count"
        case hotScore = "hot_score"
        case status
        case banStatus = "ban_status"
        case visibility, lifecycle, restriction
        case wordCount = "word_count"
        case readingMinutes = "reading_minutes"
        case restrictedWarning = "restricted_warning"
        case restrictedReason = "restricted_reason"
        case accessState = "access_state"
        case warningChallenge = "warning_challenge"
        case warningMessage = "warning_message"
        case author, category, collaborators, column, series
        case viewerState = "viewer_state"
        case mediaUrls = "media_urls"
        case mediaMeta = "media_meta"
        case moderationStatus = "moderation_status"
        case rejectionReason = "rejection_reason"
        case suggestion
        case readingState = "reading_state"
        case readingProgress = "reading_progress"
        case firstPublishedAt = "first_published_at"
        case commentsEnabled = "comments_enabled"
        case coverUrl = "cover_url"
        case copyright
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case webUrl = "web_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        format = try c.decodeIfPresent(String.self, forKey: .format) ?? "markdown"
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        views = try c.decodeIfPresent(Int.self, forKey: .views) ?? 0
        likeCount = try c.decodeIfPresent(Int.self, forKey: .likeCount) ?? 0
        commentCount = try c.decodeIfPresent(Int.self, forKey: .commentCount) ?? 0
        hotScore = try c.decodeIfPresent(Int.self, forKey: .hotScore) ?? 0
        status = try c.decodeIfPresent(Int.self, forKey: .status) ?? 0
        banStatus = try c.decodeIfPresent(Int.self, forKey: .banStatus) ?? 0
        visibility = try c.decodeIfPresent(String.self, forKey: .visibility) ?? "public"
        lifecycle = try c.decodeIfPresent(String.self, forKey: .lifecycle) ?? "published"
        restriction = try c.decodeIfPresent(String.self, forKey: .restriction) ?? "none"
        wordCount = try c.decodeIfPresent(Int.self, forKey: .wordCount) ?? 0
        readingMinutes = try c.decodeIfPresent(Int.self, forKey: .readingMinutes) ?? 1
        restrictedWarning = try c.decodeIfPresent(Bool.self, forKey: .restrictedWarning) ?? false
        restrictedReason = try c.decodeIfPresent(String.self, forKey: .restrictedReason)
        accessState = try c.decodeIfPresent(String.self, forKey: .accessState)
        warningChallenge = try c.decodeIfPresent(String.self, forKey: .warningChallenge)
        warningMessage = try c.decodeIfPresent(String.self, forKey: .warningMessage)
        author = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .author)
        category = try c.decodeIfPresent(BBSCategoryDTO.self, forKey: .category)
        collaborators = try c.decodeIfPresent([BBSPostCollaboratorDTO].self, forKey: .collaborators) ?? []
        column = try c.decodeIfPresent(BBSColumnSummaryDTO.self, forKey: .column)
        series = try c.decodeIfPresent(BBSPostSeriesNavDTO.self, forKey: .series)
        viewerState = try c.decodeIfPresent(BBSPostViewerStateDTO.self, forKey: .viewerState) ?? BBSPostViewerStateDTO()
        mediaUrls = try c.decodeIfPresent([String: String].self, forKey: .mediaUrls) ?? [:]
        mediaMeta = try c.decodeIfPresent([String: BBSMediaMetaDTO].self, forKey: .mediaMeta) ?? [:]
        moderationStatus = try c.decodeIfPresent(String.self, forKey: .moderationStatus)
        rejectionReason = try c.decodeIfPresent(String.self, forKey: .rejectionReason)
        suggestion = try c.decodeIfPresent(String.self, forKey: .suggestion)
        readingState = try c.decodeIfPresent(BBSReadingStateDTO.self, forKey: .readingState)
        readingProgress = try c.decodeIfPresent(BBSReadingProgressDTO.self, forKey: .readingProgress)
        firstPublishedAt = try c.decodeIfPresent(String.self, forKey: .firstPublishedAt)
        commentsEnabled = try c.decodeIfPresent(Bool.self, forKey: .commentsEnabled) ?? true
        coverUrl = try c.decodeIfPresent(String.self, forKey: .coverUrl)
        copyright = try c.decodeIfPresent(String.self, forKey: .copyright)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        webUrl = try c.decodeIfPresent(String.self, forKey: .webUrl)
    }
}

// MARK: - Comments & Interactions

public struct BBSCommentModerationDTO: Codable, Equatable, Sendable {
    public let action: String
    public let summary: String
    public let explanation: String
    public let suggestion: String
    public let appealable: Bool

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        action = try c.decodeIfPresent(String.self, forKey: .action) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary) ?? ""
        explanation = try c.decodeIfPresent(String.self, forKey: .explanation) ?? ""
        suggestion = try c.decodeIfPresent(String.self, forKey: .suggestion) ?? ""
        appealable = try c.decodeIfPresent(Bool.self, forKey: .appealable) ?? false
    }
}

public struct BBSCommentDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let postId: String?
    public let parentId: String?
    public let content: String
    public let status: Int
    public let folded: Bool
    public var likeCount: Int
    public var isLiked: Bool
    public let isOwner: Bool
    public let canDelete: Bool
    public let canReEdit: Bool
    public let moderation: BBSCommentModerationDTO?
    public let author: BBSUserBriefDTO?
    public let createdAt: String?
    public var replies: [BBSCommentDTO]

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case postId = "post_id"
        case parentId = "parent_id"
        case content, status, folded
        case likeCount = "like_count"
        case isLiked = "is_liked"
        case isOwner = "is_owner"
        case canDelete = "can_delete"
        case canReEdit = "can_re_edit"
        case moderation, author
        case createdAt = "created_at"
        case replies
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        postId = try c.decodeIfPresent(String.self, forKey: .postId)
        parentId = try c.decodeIfPresent(String.self, forKey: .parentId)
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        status = try c.decodeIfPresent(Int.self, forKey: .status) ?? 0
        folded = try c.decodeIfPresent(Bool.self, forKey: .folded) ?? false
        likeCount = try c.decodeIfPresent(Int.self, forKey: .likeCount) ?? 0
        isLiked = try c.decodeIfPresent(Bool.self, forKey: .isLiked) ?? false
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        canDelete = try c.decodeIfPresent(Bool.self, forKey: .canDelete) ?? false
        canReEdit = try c.decodeIfPresent(Bool.self, forKey: .canReEdit) ?? false
        moderation = try c.decodeIfPresent(BBSCommentModerationDTO.self, forKey: .moderation)
        author = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .author)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        replies = try c.decodeIfPresent([BBSCommentDTO].self, forKey: .replies) ?? []
    }
}

public struct BBSCommentsListResponseDTO: Codable, Equatable, Sendable {
    public let data: [BBSCommentDTO]
    public let pagination: BBSPaginationDTO
    public let latestCommentId: String?

    enum CodingKeys: String, CodingKey {
        case data, pagination
        case latestCommentId = "latest_comment_id"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([BBSCommentDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(BBSPaginationDTO.self, forKey: .pagination) ?? BBSPaginationDTO()
        latestCommentId = try c.decodeIfPresent(String.self, forKey: .latestCommentId)
    }
}

public struct BBSCommentCreateResponseDTO: Codable, Equatable, Sendable {
    public let comment: BBSCommentDTO
    public let reviewPending: Bool

    enum CodingKeys: String, CodingKey {
        case comment
        case reviewPending = "review_pending"
    }
}

public struct BBSPostLikeResponseDTO: Codable, Equatable, Sendable {
    public let postId: String
    public let liked: Bool
    public let likeCount: Int

    enum CodingKeys: String, CodingKey {
        case postId = "post_id"
        case liked
        case likeCount = "like_count"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        postId = try c.decodeIfPresent(String.self, forKey: .postId) ?? ""
        liked = try c.decodeIfPresent(Bool.self, forKey: .liked) ?? false
        likeCount = try c.decodeIfPresent(Int.self, forKey: .likeCount) ?? 0
    }
}

public struct BBSCommentLikeResponseDTO: Codable, Equatable, Sendable {
    public let commentId: String
    public let liked: Bool
    public let likeCount: Int

    enum CodingKeys: String, CodingKey {
        case commentId = "comment_id"
        case liked
        case likeCount = "like_count"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        commentId = try c.decodeIfPresent(String.self, forKey: .commentId) ?? ""
        liked = try c.decodeIfPresent(Bool.self, forKey: .liked) ?? false
        likeCount = try c.decodeIfPresent(Int.self, forKey: .likeCount) ?? 0
    }
}

public struct BBSPostFavoriteResponseDTO: Codable, Equatable, Sendable {
    public let postId: String
    public let favorited: Bool

    enum CodingKeys: String, CodingKey {
        case postId = "post_id"
        case favorited
    }
}

public struct BBSPostViewResponseDTO: Codable, Equatable, Sendable {
    public let postId: String
    public let recorded: Bool
    public let views: Int

    enum CodingKeys: String, CodingKey {
        case postId = "post_id"
        case recorded, views
    }
}

public struct BBSSearchResponseDTO: Codable, Equatable, Sendable {
    public let data: [BBSPostSummaryDTO]
    public let pagination: BBSPaginationDTO
    public let query: String
    public let columns: [BBSColumnSummaryDTO]
    public let users: [BBSUserBriefDTO]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([BBSPostSummaryDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(BBSPaginationDTO.self, forKey: .pagination) ?? BBSPaginationDTO()
        query = try c.decodeIfPresent(String.self, forKey: .query) ?? ""
        columns = try c.decodeIfPresent([BBSColumnSummaryDTO].self, forKey: .columns) ?? []
        users = try c.decodeIfPresent([BBSUserBriefDTO].self, forKey: .users) ?? []
    }
}

// MARK: - Columns

public struct BBSColumnViewerStateDTO: Codable, Equatable, Sendable {
    public let isCreator: Bool
    public let isManager: Bool
    public let isMember: Bool
    public let isBlacklisted: Bool
    public let pendingApply: Bool
    public let subscriptionStatus: String?
    public let canPost: Bool
    public let canViewPosts: Bool

    enum CodingKeys: String, CodingKey {
        case isCreator = "is_creator"
        case isManager = "is_manager"
        case isMember = "is_member"
        case isBlacklisted = "is_blacklisted"
        case pendingApply = "pending_apply"
        case subscriptionStatus = "subscription_status"
        case canPost = "can_post"
        case canViewPosts = "can_view_posts"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        isCreator = try c.decodeIfPresent(Bool.self, forKey: .isCreator) ?? false
        isManager = try c.decodeIfPresent(Bool.self, forKey: .isManager) ?? false
        isMember = try c.decodeIfPresent(Bool.self, forKey: .isMember) ?? false
        isBlacklisted = try c.decodeIfPresent(Bool.self, forKey: .isBlacklisted) ?? false
        pendingApply = try c.decodeIfPresent(Bool.self, forKey: .pendingApply) ?? false
        subscriptionStatus = try c.decodeIfPresent(String.self, forKey: .subscriptionStatus)
        canPost = try c.decodeIfPresent(Bool.self, forKey: .canPost) ?? false
        canViewPosts = try c.decodeIfPresent(Bool.self, forKey: .canViewPosts) ?? true
    }

    public init() {
        isCreator = false; isManager = false; isMember = false; isBlacklisted = false
        pendingApply = false; subscriptionStatus = nil; canPost = false; canViewPosts = true
    }
}

public struct BBSColumnDetailDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String
    public let description: String?
    public let bioStatus: Int
    public let joinMode: String
    public let visitorViewScope: String
    public let subscriptionMode: String
    public let parentId: String?
    public let creator: BBSUserBriefDTO?
    public let categories: [BBSCategoryDTO]
    public let memberCount: Int
    public let postCount: Int
    public let subscriberCount: Int
    public let childCount: Int
    public let breadcrumbs: [BBSColumnBriefDTO]
    public let subColumns: [BBSColumnSummaryDTO]
    public let managers: [BBSUserBriefDTO]
    public let membersPreview: [BBSUserBriefDTO]
    public let pinnedPosts: [BBSPostSummaryDTO]
    public let posts: [BBSPostSummaryDTO]
    public let viewerState: BBSColumnViewerStateDTO
    public let createdAt: String?
    public let updatedAt: String?
    public let webUrl: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug, description
        case bioStatus = "bio_status"
        case joinMode = "join_mode"
        case visitorViewScope = "visitor_view_scope"
        case subscriptionMode = "subscription_mode"
        case parentId = "parent_id"
        case creator, categories
        case memberCount = "member_count"
        case postCount = "post_count"
        case subscriberCount = "subscriber_count"
        case childCount = "child_count"
        case breadcrumbs
        case subColumns = "sub_columns"
        case managers
        case membersPreview = "members_preview"
        case pinnedPosts = "pinned_posts"
        case posts
        case viewerState = "viewer_state"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case webUrl = "web_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        bioStatus = try c.decodeIfPresent(Int.self, forKey: .bioStatus) ?? 0
        joinMode = try c.decodeIfPresent(String.self, forKey: .joinMode) ?? "open"
        visitorViewScope = try c.decodeIfPresent(String.self, forKey: .visitorViewScope) ?? "all"
        subscriptionMode = try c.decodeIfPresent(String.self, forKey: .subscriptionMode) ?? "direct"
        parentId = try c.decodeIfPresent(String.self, forKey: .parentId)
        creator = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .creator)
        categories = try c.decodeIfPresent([BBSCategoryDTO].self, forKey: .categories) ?? []
        memberCount = try c.decodeIfPresent(Int.self, forKey: .memberCount) ?? 0
        postCount = try c.decodeIfPresent(Int.self, forKey: .postCount) ?? 0
        subscriberCount = try c.decodeIfPresent(Int.self, forKey: .subscriberCount) ?? 0
        childCount = try c.decodeIfPresent(Int.self, forKey: .childCount) ?? 0
        breadcrumbs = try c.decodeIfPresent([BBSColumnBriefDTO].self, forKey: .breadcrumbs) ?? []
        subColumns = try c.decodeIfPresent([BBSColumnSummaryDTO].self, forKey: .subColumns) ?? []
        managers = try c.decodeIfPresent([BBSUserBriefDTO].self, forKey: .managers) ?? []
        membersPreview = try c.decodeIfPresent([BBSUserBriefDTO].self, forKey: .membersPreview) ?? []
        pinnedPosts = try c.decodeIfPresent([BBSPostSummaryDTO].self, forKey: .pinnedPosts) ?? []
        posts = try c.decodeIfPresent([BBSPostSummaryDTO].self, forKey: .posts) ?? []
        viewerState = try c.decodeIfPresent(BBSColumnViewerStateDTO.self, forKey: .viewerState) ?? BBSColumnViewerStateDTO()
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        webUrl = try c.decodeIfPresent(String.self, forKey: .webUrl)
    }
}

public struct BBSColumnMembershipResponseDTO: Codable, Equatable, Sendable {
    public let columnId: String
    public let joined: Bool
    public let applied: Bool
    public let message: String

    enum CodingKeys: String, CodingKey {
        case columnId = "column_id"
        case joined, applied, message
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        columnId = try c.decodeIfPresent(String.self, forKey: .columnId) ?? ""
        joined = try c.decodeIfPresent(Bool.self, forKey: .joined) ?? false
        applied = try c.decodeIfPresent(Bool.self, forKey: .applied) ?? false
        message = try c.decodeIfPresent(String.self, forKey: .message) ?? ""
    }
}

public struct BBSColumnSubscriptionResponseDTO: Codable, Equatable, Sendable {
    public let columnId: String
    public let status: String

    enum CodingKeys: String, CodingKey {
        case columnId = "column_id"
        case status
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        columnId = try c.decodeIfPresent(String.self, forKey: .columnId) ?? ""
        status = try c.decode(String.self, forKey: .status)
    }
}

// MARK: - Profile, Inbox, Rules

public struct BBSUserProfileStatsDTO: Codable, Equatable, Sendable {
    public let posts: Int
    public var followers: Int
    public let following: Int
    public let totalLikes: Int
    public let totalViews: Int

    enum CodingKeys: String, CodingKey {
        case posts, followers, following
        case totalLikes = "total_likes"
        case totalViews = "total_views"
    }

    public init(posts: Int = 0, followers: Int = 0, following: Int = 0, totalLikes: Int = 0, totalViews: Int = 0) {
        self.posts = posts; self.followers = followers; self.following = following
        self.totalLikes = totalLikes; self.totalViews = totalViews
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        posts = try c.decodeIfPresent(Int.self, forKey: .posts) ?? 0
        followers = try c.decodeIfPresent(Int.self, forKey: .followers) ?? 0
        following = try c.decodeIfPresent(Int.self, forKey: .following) ?? 0
        totalLikes = try c.decodeIfPresent(Int.self, forKey: .totalLikes) ?? 0
        totalViews = try c.decodeIfPresent(Int.self, forKey: .totalViews) ?? 0
    }
}

public struct BBSUserPrivacyDTO: Codable, Equatable, Sendable {
    public let allowFollowersVisibility: Bool
    public let allowFavoritesVisibility: Bool

    enum CodingKeys: String, CodingKey {
        case allowFollowersVisibility = "allow_followers_visibility"
        case allowFavoritesVisibility = "allow_favorites_visibility"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        allowFollowersVisibility = try c.decodeIfPresent(Bool.self, forKey: .allowFollowersVisibility) ?? true
        allowFavoritesVisibility = try c.decodeIfPresent(Bool.self, forKey: .allowFavoritesVisibility) ?? true
    }

    public init() { allowFollowersVisibility = true; allowFavoritesVisibility = true }
}

public struct BBSUserProfileViewerStateDTO: Codable, Equatable, Sendable {
    public let isSelf: Bool
    public var isFollowing: Bool
    public let blockFollow: Bool
    public let blockView: Bool

    enum CodingKeys: String, CodingKey {
        case isSelf = "is_self"
        case isFollowing = "is_following"
        case blockFollow = "block_follow"
        case blockView = "block_view"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        isSelf = try c.decodeIfPresent(Bool.self, forKey: .isSelf) ?? false
        isFollowing = try c.decodeIfPresent(Bool.self, forKey: .isFollowing) ?? false
        blockFollow = try c.decodeIfPresent(Bool.self, forKey: .blockFollow) ?? false
        blockView = try c.decodeIfPresent(Bool.self, forKey: .blockView) ?? false
    }

    public init() { isSelf = false; isFollowing = false; blockFollow = false; blockView = false }
}

public struct BBSCollaboratedPostDTO: Codable, Equatable, Identifiable, Sendable {
    public let roleTitle: String
    public let permission: String
    public let post: BBSPostSummaryDTO
    public var id: String { "\(post.id)_\(roleTitle)" }

    enum CodingKeys: String, CodingKey {
        case roleTitle = "role_title"
        case permission, post
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        roleTitle = try c.decodeIfPresent(String.self, forKey: .roleTitle) ?? ""
        permission = try c.decodeIfPresent(String.self, forKey: .permission) ?? "view_credit"
        post = try c.decodeIfPresent(BBSPostSummaryDTO.self, forKey: .post) ?? BBSPostSummaryDTO()
    }
}

public struct BBSUserActivityDTO: Codable, Equatable, Identifiable, Sendable {
    public let kind: String
    public let targetId: String?
    public let title: String
    public let excerpt: String?
    public let createdAt: String?
    public var id: String { "\(kind)_\(targetId ?? title)_\(createdAt ?? "")" }

    enum CodingKeys: String, CodingKey {
        case kind
        case targetId = "target_id"
        case title, excerpt
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "post"
        targetId = try c.decodeIfPresent(String.self, forKey: .targetId)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSUserProfileDTO: Codable, Equatable, Sendable {
    public let user: BBSUserBriefDTO
    public let exp: Int
    public let level: Int
    public var stats: BBSUserProfileStatsDTO
    public let privacy: BBSUserPrivacyDTO
    public var viewerState: BBSUserProfileViewerStateDTO
    public let posts: [BBSPostSummaryDTO]
    public let collaboratedPosts: [BBSCollaboratedPostDTO]
    public let recentActivities: [BBSUserActivityDTO]

    enum CodingKeys: String, CodingKey {
        case user, exp, level, stats, privacy
        case viewerState = "viewer_state"
        case posts
        case collaboratedPosts = "collaborated_posts"
        case recentActivities = "recent_activities"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        user = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .user) ?? BBSUserBriefDTO()
        exp = try c.decodeIfPresent(Int.self, forKey: .exp) ?? 0
        level = try c.decodeIfPresent(Int.self, forKey: .level) ?? 1
        stats = try c.decodeIfPresent(BBSUserProfileStatsDTO.self, forKey: .stats) ?? BBSUserProfileStatsDTO()
        privacy = try c.decodeIfPresent(BBSUserPrivacyDTO.self, forKey: .privacy) ?? BBSUserPrivacyDTO()
        viewerState = try c.decodeIfPresent(BBSUserProfileViewerStateDTO.self, forKey: .viewerState) ?? BBSUserProfileViewerStateDTO()
        posts = try c.decodeIfPresent([BBSPostSummaryDTO].self, forKey: .posts) ?? []
        collaboratedPosts = try c.decodeIfPresent([BBSCollaboratedPostDTO].self, forKey: .collaboratedPosts) ?? []
        recentActivities = try c.decodeIfPresent([BBSUserActivityDTO].self, forKey: .recentActivities) ?? []
    }
}

public struct BBSFollowResponseDTO: Codable, Equatable, Sendable {
    public let userId: String
    public let following: Bool
    public let followerCount: Int

    enum CodingKeys: String, CodingKey {
        case userId = "user_id"
        case following
        case followerCount = "follower_count"
    }
}

public struct BBSFavoriteItemDTO: Codable, Equatable, Identifiable, Sendable {
    public let favoritedAt: String?
    public let post: BBSPostSummaryDTO
    public var id: String { post.id }

    enum CodingKeys: String, CodingKey {
        case favoritedAt = "favorited_at"
        case post
    }
}

public struct BBSFollowingItemDTO: Codable, Equatable, Identifiable, Sendable {
    public let user: BBSUserBriefDTO
    public let isFollowing: Bool
    public let followedAt: String?
    public var id: String { user.id }

    enum CodingKeys: String, CodingKey {
        case user
        case isFollowing = "is_following"
        case followedAt = "followed_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        user = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .user) ?? BBSUserBriefDTO()
        isFollowing = try c.decodeIfPresent(Bool.self, forKey: .isFollowing) ?? true
        followedAt = try c.decodeIfPresent(String.self, forKey: .followedAt)
    }
}

public struct BBSUserPreferencesDTO: Codable, Equatable, Sendable {
    public var excludedCategoryIds: [String]
    public var excludedTags: [String]
    public var excludedUserIds: [String]
    public var hideAi: Bool

    enum CodingKeys: String, CodingKey {
        case excludedCategoryIds = "excluded_category_ids"
        case excludedTags = "excluded_tags"
        case excludedUserIds = "excluded_user_ids"
        case hideAi = "hide_ai"
    }

    public init(excludedCategoryIds: [String] = [], excludedTags: [String] = [], excludedUserIds: [String] = [], hideAi: Bool = false) {
        self.excludedCategoryIds = excludedCategoryIds; self.excludedTags = excludedTags
        self.excludedUserIds = excludedUserIds; self.hideAi = hideAi
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        excludedCategoryIds = try c.decodeIfPresent([String].self, forKey: .excludedCategoryIds) ?? []
        excludedTags = try c.decodeIfPresent([String].self, forKey: .excludedTags) ?? []
        excludedUserIds = try c.decodeIfPresent([String].self, forKey: .excludedUserIds) ?? []
        hideAi = try c.decodeIfPresent(Bool.self, forKey: .hideAi) ?? false
    }
}

public struct BBSBlockRuleDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let targetUser: BBSUserBriefDTO
    public let blockFollow: Bool
    public let blockView: Bool
    public let updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case targetUser = "target_user"
        case blockFollow = "block_follow"
        case blockView = "block_view"
        case updatedAt = "updated_at"
    }
}

public struct BBSUserSettingsDTO: Codable, Equatable, Sendable {
    public var bio: String
    public let bioStatus: Int
    public let bioUpdatedAt: String?
    public var allowFollowersVisibility: Bool
    public var allowFavoritesVisibility: Bool
    public var preferences: BBSUserPreferencesDTO
    public let blockRules: [BBSBlockRuleDTO]

    enum CodingKeys: String, CodingKey {
        case bio
        case bioStatus = "bio_status"
        case bioUpdatedAt = "bio_updated_at"
        case allowFollowersVisibility = "allow_followers_visibility"
        case allowFavoritesVisibility = "allow_favorites_visibility"
        case preferences
        case blockRules = "block_rules"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bio = try c.decodeIfPresent(String.self, forKey: .bio) ?? ""
        bioStatus = try c.decodeIfPresent(Int.self, forKey: .bioStatus) ?? 0
        bioUpdatedAt = try c.decodeIfPresent(String.self, forKey: .bioUpdatedAt)
        allowFollowersVisibility = try c.decodeIfPresent(Bool.self, forKey: .allowFollowersVisibility) ?? true
        allowFavoritesVisibility = try c.decodeIfPresent(Bool.self, forKey: .allowFavoritesVisibility) ?? true
        preferences = try c.decodeIfPresent(BBSUserPreferencesDTO.self, forKey: .preferences) ?? BBSUserPreferencesDTO()
        blockRules = try c.decodeIfPresent([BBSBlockRuleDTO].self, forKey: .blockRules) ?? []
    }
}

public struct BBSInboxItemDTO: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let kind: String
    public let source: String
    public let title: String
    public let content: String
    public var isRead: Bool
    public let sender: BBSUserBriefDTO?
    public let postId: String?
    public let commentId: String?
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id, kind, source, title, content
        case isRead = "is_read"
        case sender
        case postId = "post_id"
        case commentId = "comment_id"
        case createdAt = "created_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? "system"
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? "notification"
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        isRead = try c.decodeIfPresent(Bool.self, forKey: .isRead) ?? false
        sender = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .sender)
        postId = try c.decodeIfPresent(String.self, forKey: .postId)
        commentId = try c.decodeIfPresent(String.self, forKey: .commentId)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

public struct BBSInboxResponseDTO: Codable, Equatable, Sendable {
    public var data: [BBSInboxItemDTO]
    public let pagination: BBSPaginationDTO
    public var unread: BBSUnreadCountsDTO

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([BBSInboxItemDTO].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(BBSPaginationDTO.self, forKey: .pagination) ?? BBSPaginationDTO()
        unread = try c.decodeIfPresent(BBSUnreadCountsDTO.self, forKey: .unread) ?? BBSUnreadCountsDTO()
    }
}

// MARK: - Rules

public struct BBSRuleTitleTextDTO: Codable, Equatable, Identifiable, Sendable {
    public let title: String
    public let text: String
    public var id: String { title }
}

public struct BBSRuleExamplesDTO: Codable, Equatable, Sendable {
    public let violate: [String]
    public let allow: [String]
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        violate = try c.decodeIfPresent([String].self, forKey: .violate) ?? []
        allow = try c.decodeIfPresent([String].self, forKey: .allow) ?? []
    }
    public init() { violate = []; allow = [] }
}

public struct BBSRuleClauseDTO: Codable, Equatable, Identifiable, Sendable {
    public let code: String
    public let anchor: String
    public let title: String
    public let severity: Int
    public let description: String
    public let humanOnly: Bool
    public let elements: [String]
    public let excludes: [String]
    public let examples: BBSRuleExamplesDTO
    public var id: String { code.isEmpty ? title : code }

    enum CodingKeys: String, CodingKey {
        case code, anchor, title, severity, description
        case humanOnly = "human_only"
        case elements, excludes, examples
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? ""
        anchor = try c.decodeIfPresent(String.self, forKey: .anchor) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        severity = try c.decodeIfPresent(Int.self, forKey: .severity) ?? 0
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        humanOnly = try c.decodeIfPresent(Bool.self, forKey: .humanOnly) ?? false
        elements = try c.decodeIfPresent([String].self, forKey: .elements) ?? []
        excludes = try c.decodeIfPresent([String].self, forKey: .excludes) ?? []
        examples = try c.decodeIfPresent(BBSRuleExamplesDTO.self, forKey: .examples) ?? BBSRuleExamplesDTO()
    }
}

public struct BBSRuleSeverityDTO: Codable, Equatable, Identifiable, Sendable {
    public let level: Int
    public let text: String
    public var id: Int { level }
}

public struct BBSRuleActionDTO: Codable, Equatable, Identifiable, Sendable {
    public let code: String
    public let title: String
    public let text: String
    public var id: String { code }
}

public struct BBSRuleChangelogDTO: Codable, Equatable, Identifiable, Sendable {
    public let version: String
    public let date: String
    public let text: String
    public var id: String { "\(version)_\(date)" }
}

public struct BBSRulesDTO: Codable, Equatable, Sendable {
    public let version: String
    public let digest: String
    public let updatedAt: String
    public let principles: [BBSRuleTitleTextDTO]
    public let clauses: [BBSRuleClauseDTO]
    public let generalExcludes: [String]
    public let severities: [BBSRuleSeverityDTO]
    public let actions: [BBSRuleActionDTO]
    public let flow: [BBSRuleTitleTextDTO]
    public let appeal: [BBSRuleTitleTextDTO]
    public let changelog: [BBSRuleChangelogDTO]

    enum CodingKeys: String, CodingKey {
        case version, digest
        case updatedAt = "updated_at"
        case principles, clauses
        case generalExcludes = "general_excludes"
        case severities, actions, flow, appeal, changelog
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        version = try c.decodeIfPresent(String.self, forKey: .version) ?? ""
        digest = try c.decodeIfPresent(String.self, forKey: .digest) ?? ""
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt) ?? ""
        principles = try c.decodeIfPresent([BBSRuleTitleTextDTO].self, forKey: .principles) ?? []
        clauses = try c.decodeIfPresent([BBSRuleClauseDTO].self, forKey: .clauses) ?? []
        generalExcludes = try c.decodeIfPresent([String].self, forKey: .generalExcludes) ?? []
        severities = try c.decodeIfPresent([BBSRuleSeverityDTO].self, forKey: .severities) ?? []
        actions = try c.decodeIfPresent([BBSRuleActionDTO].self, forKey: .actions) ?? []
        flow = try c.decodeIfPresent([BBSRuleTitleTextDTO].self, forKey: .flow) ?? []
        appeal = try c.decodeIfPresent([BBSRuleTitleTextDTO].self, forKey: .appeal) ?? []
        changelog = try c.decodeIfPresent([BBSRuleChangelogDTO].self, forKey: .changelog) ?? []
    }
}

enum BBSInboxTab: String, CaseIterable {
    case all, mention, reply, system, column

    var label: String {
        switch self {
        case .all: "全部"
        case .mention: "提及"
        case .reply: "回复"
        case .system: "系统"
        case .column: "专栏"
        }
    }
}

enum BBSCommentSort: String, CaseIterable {
    case oldest, newest, hot

    var label: String {
        switch self {
        case .oldest: "最早"
        case .newest: "最新"
        case .hot: "最热"
        }
    }
}

extension BBSCommentsListResponseDTO {
    func rootID(containing id: String) -> String? {
        data.first { comment in
            comment.id == id || comment.replies.contains { $0.id == id }
        }?.id
    }
}
