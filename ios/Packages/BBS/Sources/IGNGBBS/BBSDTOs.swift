import Foundation
import IGNGCore

// MARK: - Core Wrappers & Taxonomy

public struct BBSPaginationDTO: Codable, Equatable, Sendable {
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

    public var hasMore: Bool {
        page < totalPages
    }
}

public struct BBSPaginatedResponseDTO<T: Codable & Sendable>: Codable, Sendable {
    public let data: [T]
    public let pagination: BBSPaginationDTO

    public init(data: [T] = [], pagination: BBSPaginationDTO = BBSPaginationDTO()) {
        self.data = data
        self.pagination = pagination
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([T].self, forKey: .data) ?? []
        pagination = try c.decodeIfPresent(BBSPaginationDTO.self, forKey: .pagination) ?? BBSPaginationDTO()
    }
}

public struct BBSListWrapperDTO<T: Codable & Sendable>: Codable, Sendable {
    public let data: [T]

    public init(data: [T] = []) {
        self.data = data
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        data = try c.decodeIfPresent([T].self, forKey: .data) ?? []
    }
}

public struct BBSUserBriefDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let username: String
    public let nickname: String
    public let avatarUrl: String?
    public let bio: String?
    public let bioStatus: Int
    public let isFollowing: Bool
    public let createdAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case username, nickname
        case avatarUrl = "avatar_url"
        case bio
        case bioStatus = "bio_status"
        case isFollowing = "is_following"
        case createdAt = "created_at"
    }

    public init(
        id: String = "",
        numericId: Int = 0,
        username: String = "",
        nickname: String = "",
        avatarUrl: String? = nil,
        bio: String? = nil,
        bioStatus: Int = 0,
        isFollowing: Bool = false,
        createdAt: String? = nil
    ) {
        self.id = id
        self.numericId = numericId
        self.username = username
        self.nickname = nickname
        self.avatarUrl = avatarUrl
        self.bio = bio
        self.bioStatus = bioStatus
        self.isFollowing = isFollowing
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? ""
        avatarUrl = try c.decodeIfPresent(String.self, forKey: .avatarUrl)
        bio = try c.decodeIfPresent(String.self, forKey: .bio)
        bioStatus = try c.decodeIfPresent(Int.self, forKey: .bioStatus) ?? 0
        isFollowing = try c.decodeIfPresent(Bool.self, forKey: .isFollowing) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }

    public var displayName: String {
        let nick = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        if !nick.isEmpty { return nick }
        let user = username.trimmingCharacters(in: .whitespacesAndNewlines)
        return user.isEmpty ? "匿名用户" : user
    }
}

public struct BBSCategoryDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String
    public let description: String?
    public let postCount: Int?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug, description
        case postCount = "post_count"
    }

    public init(
        id: String = "",
        numericId: Int = 0,
        name: String = "",
        slug: String = "",
        description: String? = nil,
        postCount: Int? = nil
    ) {
        self.id = id
        self.numericId = numericId
        self.name = name
        self.slug = slug
        self.description = description
        self.postCount = postCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description)
        postCount = try c.decodeIfPresent(Int.self, forKey: .postCount)
    }
}

public struct BBSTagStatDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let name: String
    public let count: Int
    public var id: String { name }

    public init(name: String = "", count: Int = 0) {
        self.name = name
        self.count = count
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        count = try c.decodeIfPresent(Int.self, forKey: .count) ?? 0
    }
}

public struct BBSColumnBriefDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug
    }

    public init(id: String = "", numericId: Int = 0, name: String = "", slug: String = "") {
        self.id = id
        self.numericId = numericId
        self.name = name
        self.slug = slug
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
    }
}

public struct BBSSeriesBriefDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let name: String
    public let slug: String
    public let order: Int

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case name, slug, order
    }

    public init(id: String = "", numericId: Int = 0, name: String = "", slug: String = "", order: Int = 0) {
        self.id = id
        self.numericId = numericId
        self.name = name
        self.slug = slug
        self.order = order
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        slug = try c.decodeIfPresent(String.self, forKey: .slug) ?? ""
        order = try c.decodeIfPresent(Int.self, forKey: .order) ?? 0
    }
}

// MARK: - Reading State & Sync

public struct BBSReadingStateDTO: Codable, Equatable, Sendable {
    public let accountId: String
    public let epoch: Int
    public let revision: Int
    public let postVersion: Int
    public let paused: Bool

    enum CodingKeys: String, CodingKey {
        case accountId = "account_id"
        case epoch, revision
        case postVersion = "post_version"
        case paused
    }

    public init(accountId: String = "", epoch: Int = 0, revision: Int = 0, postVersion: Int = 0, paused: Bool = false) {
        self.accountId = accountId
        self.epoch = epoch
        self.revision = revision
        self.postVersion = postVersion
        self.paused = paused
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountId = try c.decodeIfPresent(String.self, forKey: .accountId) ?? ""
        epoch = try c.decodeIfPresent(Int.self, forKey: .epoch) ?? 0
        revision = try c.decodeIfPresent(Int.self, forKey: .revision) ?? 0
        postVersion = try c.decodeIfPresent(Int.self, forKey: .postVersion) ?? 0
        paused = try c.decodeIfPresent(Bool.self, forKey: .paused) ?? false
    }
}

public struct BBSSeriesChapterDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let title: String
    public let order: Int

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case title, order
    }

    public init(id: String = "", numericId: Int = 0, title: String = "", order: Int = 0) {
        self.id = id
        self.numericId = numericId
        self.title = title
        self.order = order
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        order = try c.decodeIfPresent(Int.self, forKey: .order) ?? 0
    }
}

public struct BBSReadingProgressDTO: Codable, Equatable, Sendable {
    public let post: BBSPostSummaryDTO?
    public let nextPost: BBSSeriesChapterDTO?
    public let revision: Int
    public let postVersion: Int
    public let percent: Int
    public let maxPercent: Int
    public let anchor: String?
    public let readAt: String
    public let seconds: Int
    public let completed: Bool

    enum CodingKeys: String, CodingKey {
        case post
        case nextPost = "next_post"
        case revision
        case postVersion = "post_version"
        case percent = "last_percent"
        case maxPercent = "max_percent"
        case anchor = "last_anchor"
        case readAt = "last_read_at"
        case seconds = "total_seconds"
        case completed
    }

    public init(
        post: BBSPostSummaryDTO? = nil,
        nextPost: BBSSeriesChapterDTO? = nil,
        revision: Int = 0,
        postVersion: Int = 0,
        percent: Int = 0,
        maxPercent: Int = 0,
        anchor: String? = nil,
        readAt: String = "",
        seconds: Int = 0,
        completed: Bool = false
    ) {
        self.post = post
        self.nextPost = nextPost
        self.revision = revision
        self.postVersion = postVersion
        self.percent = percent
        self.maxPercent = maxPercent
        self.anchor = anchor
        self.readAt = readAt
        self.seconds = seconds
        self.completed = completed
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        post = try c.decodeIfPresent(BBSPostSummaryDTO.self, forKey: .post)
        nextPost = try c.decodeIfPresent(BBSSeriesChapterDTO.self, forKey: .nextPost)
        revision = try c.decodeIfPresent(Int.self, forKey: .revision) ?? 0
        postVersion = try c.decodeIfPresent(Int.self, forKey: .postVersion) ?? 0
        percent = try c.decodeIfPresent(Int.self, forKey: .percent) ?? 0
        maxPercent = try c.decodeIfPresent(Int.self, forKey: .maxPercent) ?? 0
        anchor = try c.decodeIfPresent(String.self, forKey: .anchor)
        readAt = try c.decodeIfPresent(String.self, forKey: .readAt) ?? ""
        seconds = try c.decodeIfPresent(Int.self, forKey: .seconds) ?? 0
        completed = try c.decodeIfPresent(Bool.self, forKey: .completed) ?? false
    }

    public func toLocalEntry() -> BBSLocalReadingEntry? {
        guard let post else { return nil }
        let ms = Int64((IgngFormatters.parseDate(readAt)?.timeIntervalSince1970 ?? 0) * 1000)
        return BBSLocalReadingEntry(
            postId: post.id,
            numericId: post.numericId,
            title: post.title,
            authorName: post.author?.displayName ?? "匿名用户",
            categoryName: post.category?.name,
            progressRatio: Float(max(0, min(100, percent))) / 100.0,
            scrollIndex: 0,
            visitedAtEpochMs: ms,
            anchor: anchor,
            revision: revision,
            postVersion: postVersion,
            completed: completed,
            maxPercent: maxPercent,
            series: post.series?.name,
            nextPost: nextPost
        )
    }
}

public struct BBSReadingDayDTO: Codable, Equatable, Identifiable, Sendable {
    public let date: String
    public let seconds: Int
    public let completed: Int
    public var id: String { date }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        date = try c.decodeIfPresent(String.self, forKey: .date) ?? ""
        seconds = try c.decodeIfPresent(Int.self, forKey: .seconds) ?? 0
        completed = try c.decodeIfPresent(Int.self, forKey: .completed) ?? 0
    }
}

public struct BBSReadingPageDTO: Codable, Equatable, Sendable {
    public let accountId: String
    public let epoch: Int
    public let paused: Bool
    public let seconds: Int
    public let completed: Int
    public let cursor: String?
    public let daily: [BBSReadingDayDTO]
    public let items: [BBSReadingProgressDTO]

    enum CodingKeys: String, CodingKey {
        case accountId = "account_id"
        case epoch
        case paused = "pause_reading_history"
        case seconds = "weekly_reading_seconds"
        case completed = "weekly_completed_count"
        case cursor = "next_cursor"
        case daily, items
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accountId = try c.decodeIfPresent(String.self, forKey: .accountId) ?? ""
        epoch = try c.decodeIfPresent(Int.self, forKey: .epoch) ?? 0
        paused = try c.decodeIfPresent(Bool.self, forKey: .paused) ?? false
        seconds = try c.decodeIfPresent(Int.self, forKey: .seconds) ?? 0
        completed = try c.decodeIfPresent(Int.self, forKey: .completed) ?? 0
        cursor = try c.decodeIfPresent(String.self, forKey: .cursor)
        daily = try c.decodeIfPresent([BBSReadingDayDTO].self, forKey: .daily) ?? []
        items = try c.decodeIfPresent([BBSReadingProgressDTO].self, forKey: .items) ?? []
    }
}

public struct BBSReadingOp: Codable, Equatable, Sendable {
    public let action: String
    public let opId: String
    public let postId: String?
    public var revision: Int
    public let postVersion: Int
    public let readAt: String?
    public let percent: Int
    public let maxPercent: Int
    public let anchor: String?
    public let seconds: Int
    public let completed: Bool
    public let visit: Bool
    public let from: String?
    public let until: String?

    enum CodingKeys: String, CodingKey {
        case action
        case opId = "op_id"
        case postId = "post_id"
        case revision
        case postVersion = "post_version"
        case readAt = "read_at"
        case percent
        case maxPercent = "max_percent"
        case anchor
        case seconds = "active_seconds"
        case completed, visit, from, until
    }

    public init(
        action: String,
        opId: String = UUID().uuidString,
        postId: String? = nil,
        revision: Int = 0,
        postVersion: Int = 0,
        readAt: String? = nil,
        percent: Int = 0,
        maxPercent: Int = 0,
        anchor: String? = nil,
        seconds: Int = 0,
        completed: Bool = false,
        visit: Bool = false,
        from: String? = nil,
        until: String? = nil
    ) {
        self.action = action
        self.opId = opId
        self.postId = postId
        self.revision = revision
        self.postVersion = postVersion
        self.readAt = readAt
        self.percent = percent
        self.maxPercent = maxPercent
        self.anchor = anchor
        self.seconds = seconds
        self.completed = completed
        self.visit = visit
        self.from = from
        self.until = until
    }
}

public struct BBSReadingBatch: Codable, Equatable, Sendable {
    public let accountId: String
    public let epoch: Int
    public let items: [BBSReadingOp]

    enum CodingKeys: String, CodingKey {
        case accountId = "account_id"
        case epoch, items
    }

    public init(accountId: String, epoch: Int, items: [BBSReadingOp]) {
        self.accountId = accountId
        self.epoch = epoch
        self.items = items
    }
}

public struct BBSReadingResultDTO: Codable, Equatable, Sendable {
    public let opId: String
    public let status: String
    public let revision: Int
    public let progress: BBSReadingProgressDTO?

    enum CodingKeys: String, CodingKey {
        case opId = "op_id"
        case status, revision, progress
    }

    public init(opId: String = "", status: String = "", revision: Int = 0, progress: BBSReadingProgressDTO? = nil) {
        self.opId = opId
        self.status = status
        self.revision = revision
        self.progress = progress
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        opId = try c.decodeIfPresent(String.self, forKey: .opId) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? ""
        revision = try c.decodeIfPresent(Int.self, forKey: .revision) ?? 0
        progress = try c.decodeIfPresent(BBSReadingProgressDTO.self, forKey: .progress)
    }
}

public struct BBSReadingReceiptDTO: Codable, Equatable, Sendable {
    public let epoch: Int
    public let paused: Bool
    public let items: [BBSReadingResultDTO]

    public init(epoch: Int = 0, paused: Bool = false, items: [BBSReadingResultDTO] = []) {
        self.epoch = epoch
        self.paused = paused
        self.items = items
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        epoch = try c.decodeIfPresent(Int.self, forKey: .epoch) ?? 0
        paused = try c.decodeIfPresent(Bool.self, forKey: .paused) ?? false
        items = try c.decodeIfPresent([BBSReadingResultDTO].self, forKey: .items) ?? []
    }
}

public struct BBSLocalReadingEntry: Codable, Equatable, Identifiable, Sendable {
    public let postId: String
    public let numericId: Int
    public let title: String
    public let authorName: String
    public let categoryName: String?
    public var progressRatio: Float
    public var scrollIndex: Int
    public var visitedAtEpochMs: Int64
    public var anchor: String?
    public var revision: Int
    public var postVersion: Int
    public var completed: Bool
    public var maxPercent: Int
    public var series: String?
    public var nextPost: BBSSeriesChapterDTO?

    public var id: String { postId }

    public init(
        postId: String,
        numericId: Int = 0,
        title: String,
        authorName: String,
        categoryName: String? = nil,
        progressRatio: Float = 0,
        scrollIndex: Int = 0,
        visitedAtEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        anchor: String? = nil,
        revision: Int = 0,
        postVersion: Int = 0,
        completed: Bool = false,
        maxPercent: Int = 0,
        series: String? = nil,
        nextPost: BBSSeriesChapterDTO? = nil
    ) {
        self.postId = postId
        self.numericId = numericId
        self.title = title
        self.authorName = authorName
        self.categoryName = categoryName
        self.progressRatio = progressRatio
        self.scrollIndex = scrollIndex
        self.visitedAtEpochMs = visitedAtEpochMs
        self.anchor = anchor
        self.revision = revision
        self.postVersion = postVersion
        self.completed = completed
        self.maxPercent = maxPercent
        self.series = series
        self.nextPost = nextPost
    }
}

// MARK: - Post Summary & Detail

public struct BBSPostSummaryDTO: Codable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let numericId: Int
    public let title: String
    public let excerpt: String
    public let summary: String?
    public let format: String
    public let tags: [String]
    public let views: Int
    public var likeCount: Int
    public var commentCount: Int
    public let hotScore: Int
    public let status: Int
    public let banStatus: Int
    public let visibility: String
    public let lifecycle: String
    public let restriction: String
    public let author: BBSUserBriefDTO?
    public let category: BBSCategoryDTO?
    public let column: BBSColumnBriefDTO?
    public let series: BBSSeriesBriefDTO?
    public let isPinned: Bool
    public let hasDraft: Bool
    public let workspaceVersion: Int
    public let scheduleVersion: Int?
    public let scheduledAt: String?
    public let scheduleState: String?
    public let deletedAt: String?
    public let coverMediaId: String?
    public let coverUrl: String?
    public let commentsEnabled: Bool
    public let copyright: String?
    public let isOwner: Bool
    public let canEdit: Bool
    public let firstPublishedAt: String?
    public let createdAt: String?
    public let updatedAt: String?
    public let webUrl: String?
    public let publicationState: String?
    public let reviewState: String?
    public let readerVersion: Int?
    public let moderationStatus: String?
    public let moderationVersion: Int?
    public let publishedVersion: Int?
    public let rejectionReason: String?
    public let suggestion: String?

    enum CodingKeys: String, CodingKey {
        case id
        case numericId = "numeric_id"
        case title, excerpt, summary, format, tags, views
        case likeCount = "like_count"
        case commentCount = "comment_count"
        case hotScore = "hot_score"
        case status
        case banStatus = "ban_status"
        case visibility, lifecycle, restriction, author, category, column, series
        case isPinned = "is_pinned"
        case hasDraft = "has_draft"
        case workspaceVersion = "workspace_version"
        case scheduleVersion = "schedule_version"
        case scheduledAt = "scheduled_at"
        case scheduleState = "schedule_state"
        case deletedAt = "deleted_at"
        case coverMediaId = "cover_media_id"
        case coverUrl = "cover_url"
        case commentsEnabled = "comments_enabled"
        case copyright
        case isOwner = "is_owner"
        case canEdit = "can_edit"
        case firstPublishedAt = "first_published_at"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case webUrl = "web_url"
        case publicationState = "publication_state"
        case reviewState = "review_state"
        case readerVersion = "reader_version"
        case moderationStatus = "moderation_status"
        case moderationVersion = "moderation_version"
        case publishedVersion = "published_version"
        case rejectionReason = "rejection_reason"
        case suggestion
    }

    public init(
        id: String = "",
        numericId: Int = 0,
        title: String = "",
        excerpt: String = "",
        summary: String? = nil,
        format: String = "markdown",
        tags: [String] = [],
        views: Int = 0,
        likeCount: Int = 0,
        commentCount: Int = 0,
        hotScore: Int = 0,
        status: Int = 0,
        banStatus: Int = 0,
        visibility: String = "public",
        lifecycle: String = "published",
        restriction: String = "none",
        author: BBSUserBriefDTO? = nil,
        category: BBSCategoryDTO? = nil,
        column: BBSColumnBriefDTO? = nil,
        series: BBSSeriesBriefDTO? = nil,
        isPinned: Bool = false,
        hasDraft: Bool = false,
        workspaceVersion: Int = 0,
        scheduleVersion: Int? = nil,
        scheduledAt: String? = nil,
        scheduleState: String? = nil,
        deletedAt: String? = nil,
        coverMediaId: String? = nil,
        coverUrl: String? = nil,
        commentsEnabled: Bool = true,
        copyright: String? = nil,
        isOwner: Bool = false,
        canEdit: Bool = false,
        firstPublishedAt: String? = nil,
        createdAt: String? = nil,
        updatedAt: String? = nil,
        webUrl: String? = nil,
        publicationState: String? = nil,
        reviewState: String? = nil,
        readerVersion: Int? = nil,
        moderationStatus: String? = nil,
        moderationVersion: Int? = nil,
        publishedVersion: Int? = nil,
        rejectionReason: String? = nil,
        suggestion: String? = nil
    ) {
        self.id = id
        self.numericId = numericId
        self.title = title
        self.excerpt = excerpt
        self.summary = summary
        self.format = format
        self.tags = tags
        self.views = views
        self.likeCount = likeCount
        self.commentCount = commentCount
        self.hotScore = hotScore
        self.status = status
        self.banStatus = banStatus
        self.visibility = visibility
        self.lifecycle = lifecycle
        self.restriction = restriction
        self.author = author
        self.category = category
        self.column = column
        self.series = series
        self.isPinned = isPinned
        self.hasDraft = hasDraft
        self.workspaceVersion = workspaceVersion
        self.scheduleVersion = scheduleVersion
        self.scheduledAt = scheduledAt
        self.scheduleState = scheduleState
        self.deletedAt = deletedAt
        self.coverMediaId = coverMediaId
        self.coverUrl = coverUrl
        self.commentsEnabled = commentsEnabled
        self.copyright = copyright
        self.isOwner = isOwner
        self.canEdit = canEdit
        self.firstPublishedAt = firstPublishedAt
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.webUrl = webUrl
        self.publicationState = publicationState
        self.reviewState = reviewState
        self.readerVersion = readerVersion
        self.moderationStatus = moderationStatus
        self.moderationVersion = moderationVersion
        self.publishedVersion = publishedVersion
        self.rejectionReason = rejectionReason
        self.suggestion = suggestion
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        numericId = try c.decodeIfPresent(Int.self, forKey: .numericId) ?? 0
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        excerpt = try c.decodeIfPresent(String.self, forKey: .excerpt) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary)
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
        author = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .author)
        category = try c.decodeIfPresent(BBSCategoryDTO.self, forKey: .category)
        column = try c.decodeIfPresent(BBSColumnBriefDTO.self, forKey: .column)
        series = try c.decodeIfPresent(BBSSeriesBriefDTO.self, forKey: .series)
        isPinned = try c.decodeIfPresent(Bool.self, forKey: .isPinned) ?? false
        hasDraft = try c.decodeIfPresent(Bool.self, forKey: .hasDraft) ?? false
        workspaceVersion = try c.decodeIfPresent(Int.self, forKey: .workspaceVersion) ?? 0
        scheduleVersion = try c.decodeIfPresent(Int.self, forKey: .scheduleVersion)
        scheduledAt = try c.decodeIfPresent(String.self, forKey: .scheduledAt)
        scheduleState = try c.decodeIfPresent(String.self, forKey: .scheduleState)
        deletedAt = try c.decodeIfPresent(String.self, forKey: .deletedAt)
        coverMediaId = try c.decodeIfPresent(String.self, forKey: .coverMediaId)
        coverUrl = try c.decodeIfPresent(String.self, forKey: .coverUrl)
        commentsEnabled = try c.decodeIfPresent(Bool.self, forKey: .commentsEnabled) ?? true
        copyright = try c.decodeIfPresent(String.self, forKey: .copyright)
        isOwner = try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false
        canEdit = try c.decodeIfPresent(Bool.self, forKey: .canEdit) ?? false
        firstPublishedAt = try c.decodeIfPresent(String.self, forKey: .firstPublishedAt)
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        webUrl = try c.decodeIfPresent(String.self, forKey: .webUrl)
        publicationState = try c.decodeIfPresent(String.self, forKey: .publicationState)
        reviewState = try c.decodeIfPresent(String.self, forKey: .reviewState)
        readerVersion = try c.decodeIfPresent(Int.self, forKey: .readerVersion)
        moderationStatus = try c.decodeIfPresent(String.self, forKey: .moderationStatus)
        moderationVersion = try c.decodeIfPresent(Int.self, forKey: .moderationVersion)
        publishedVersion = try c.decodeIfPresent(Int.self, forKey: .publishedVersion)
        rejectionReason = try c.decodeIfPresent(String.self, forKey: .rejectionReason)
        suggestion = try c.decodeIfPresent(String.self, forKey: .suggestion)
    }
}

public struct BBSArticleRiskDTO: Codable, Equatable, Sendable {
    public let active: Bool
    public let until: String?
    public let reason: String?
    public let approved: Int
    public let rejected: Int
    public let total: Int
    public let rejectionRate: Double
    public let windowDays: Int

    enum CodingKeys: String, CodingKey {
        case active, until, reason, approved, rejected, total
        case rejectionRate = "rejection_rate"
        case windowDays = "window_days"
    }

    public init(active: Bool = false, until: String? = nil, reason: String? = nil, approved: Int = 0, rejected: Int = 0, total: Int = 0, rejectionRate: Double = 0, windowDays: Int = 30) {
        self.active = active; self.until = until; self.reason = reason; self.approved = approved
        self.rejected = rejected; self.total = total; self.rejectionRate = rejectionRate; self.windowDays = windowDays
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
        until = try c.decodeIfPresent(String.self, forKey: .until)
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        approved = try c.decodeIfPresent(Int.self, forKey: .approved) ?? 0
        rejected = try c.decodeIfPresent(Int.self, forKey: .rejected) ?? 0
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
        rejectionRate = try c.decodeIfPresent(Double.self, forKey: .rejectionRate) ?? 0
        windowDays = try c.decodeIfPresent(Int.self, forKey: .windowDays) ?? 30
    }
}

public struct BBSCommentRiskDTO: Codable, Equatable, Sendable {
    public let active: Bool
    public let until: String?
    public let reason: String?
    public let strikes: Int
    public let windowDays: Int

    enum CodingKeys: String, CodingKey {
        case active, until, reason, strikes
        case windowDays = "window_days"
    }

    public init(active: Bool = false, until: String? = nil, reason: String? = nil, strikes: Int = 0, windowDays: Int = 30) {
        self.active = active; self.until = until; self.reason = reason; self.strikes = strikes; self.windowDays = windowDays
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
        until = try c.decodeIfPresent(String.self, forKey: .until)
        reason = try c.decodeIfPresent(String.self, forKey: .reason)
        strikes = try c.decodeIfPresent(Int.self, forKey: .strikes) ?? 0
        windowDays = try c.decodeIfPresent(Int.self, forKey: .windowDays) ?? 30
    }
}

public struct BBSRiskSummaryDTO: Codable, Equatable, Sendable {
    public let article: BBSArticleRiskDTO
    public let comment: BBSCommentRiskDTO

    public init(article: BBSArticleRiskDTO = BBSArticleRiskDTO(), comment: BBSCommentRiskDTO = BBSCommentRiskDTO()) {
        self.article = article
        self.comment = comment
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        article = try c.decodeIfPresent(BBSArticleRiskDTO.self, forKey: .article) ?? BBSArticleRiskDTO()
        comment = try c.decodeIfPresent(BBSCommentRiskDTO.self, forKey: .comment) ?? BBSCommentRiskDTO()
    }
}

public struct BBSAdminAccessDTO: Codable, Equatable, Sendable {
    public let isBbsAdmin: Bool
    public let canManageContent: Bool
    public let canManageUsers: Bool
    public let isSuperAdmin: Bool
    public let groups: [String]

    enum CodingKeys: String, CodingKey {
        case isBbsAdmin = "is_bbs_admin"
        case canManageContent = "can_manage_content"
        case canManageUsers = "can_manage_users"
        case isSuperAdmin = "is_super_admin"
        case groups
    }

    public init(isBbsAdmin: Bool = false, canManageContent: Bool = false, canManageUsers: Bool = false, isSuperAdmin: Bool = false, groups: [String] = []) {
        self.isBbsAdmin = isBbsAdmin; self.canManageContent = canManageContent
        self.canManageUsers = canManageUsers; self.isSuperAdmin = isSuperAdmin; self.groups = groups
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        isBbsAdmin = try c.decodeIfPresent(Bool.self, forKey: .isBbsAdmin) ?? false
        canManageContent = try c.decodeIfPresent(Bool.self, forKey: .canManageContent) ?? false
        canManageUsers = try c.decodeIfPresent(Bool.self, forKey: .canManageUsers) ?? false
        isSuperAdmin = try c.decodeIfPresent(Bool.self, forKey: .isSuperAdmin) ?? false
        groups = try c.decodeIfPresent([String].self, forKey: .groups) ?? []
    }
}

public struct BBSUnreadCountsDTO: Codable, Equatable, Sendable {
    public let notifications: Int
    public let mentions: Int
    public let postInvites: Int
    public let columnEvents: Int
    public var total: Int

    enum CodingKeys: String, CodingKey {
        case notifications, mentions
        case postInvites = "post_invites"
        case columnEvents = "column_events"
        case total
    }

    public init(notifications: Int = 0, mentions: Int = 0, postInvites: Int = 0, columnEvents: Int = 0, total: Int = 0) {
        self.notifications = notifications; self.mentions = mentions
        self.postInvites = postInvites; self.columnEvents = columnEvents; self.total = total
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        notifications = try c.decodeIfPresent(Int.self, forKey: .notifications) ?? 0
        mentions = try c.decodeIfPresent(Int.self, forKey: .mentions) ?? 0
        postInvites = try c.decodeIfPresent(Int.self, forKey: .postInvites) ?? 0
        columnEvents = try c.decodeIfPresent(Int.self, forKey: .columnEvents) ?? 0
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
    }
}

public struct BBSReportReasonDTO: Codable, Equatable, Identifiable, Sendable {
    public let code: String
    public let title: String
    public let description: String
    public let severity: Int
    public var id: String { code }

    public init(code: String = "", title: String = "", description: String = "", severity: Int = 0) {
        self.code = code; self.title = title; self.description = description; self.severity = severity
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        severity = try c.decodeIfPresent(Int.self, forKey: .severity) ?? 0
    }
}

public struct BBSAppealGroundDTO: Codable, Equatable, Identifiable, Sendable {
    public let code: String
    public let label: String
    public var id: String { code }

    public init(code: String = "", label: String = "") {
        self.code = code; self.label = label
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? ""
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
    }
}

public struct BBSBootstrapURLsDTO: Codable, Equatable, Sendable {
    public let apiBaseUrl: String
    public let ssoBaseUrl: String
    public let bbsWebUrl: String
    public let bbsDashUrl: String

    enum CodingKeys: String, CodingKey {
        case apiBaseUrl = "api_base_url"
        case ssoBaseUrl = "sso_base_url"
        case bbsWebUrl = "bbs_web_url"
        case bbsDashUrl = "bbs_dash_url"
    }

    public init(
        apiBaseUrl: String = "https://www.igng.net",
        ssoBaseUrl: String = "https://sso.igng.net",
        bbsWebUrl: String = "https://www.igngbbs.net",
        bbsDashUrl: String = "https://dash.igngbbs.net"
    ) {
        self.apiBaseUrl = apiBaseUrl; self.ssoBaseUrl = ssoBaseUrl
        self.bbsWebUrl = bbsWebUrl; self.bbsDashUrl = bbsDashUrl
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiBaseUrl = try c.decodeIfPresent(String.self, forKey: .apiBaseUrl) ?? "https://www.igng.net"
        ssoBaseUrl = try c.decodeIfPresent(String.self, forKey: .ssoBaseUrl) ?? "https://sso.igng.net"
        bbsWebUrl = try c.decodeIfPresent(String.self, forKey: .bbsWebUrl) ?? "https://www.igngbbs.net"
        bbsDashUrl = try c.decodeIfPresent(String.self, forKey: .bbsDashUrl) ?? "https://dash.igngbbs.net"
    }
}

public struct BBSBootstrapViewerDTO: Codable, Equatable, Sendable {
    public let authenticated: Bool
    public let user: BBSUserBriefDTO?
    public let exp: Int?
    public let baseExp: Int?
    public let multiplier: Double
    public let level: Int?
    public var unread: BBSUnreadCountsDTO
    public let risk: BBSRiskSummaryDTO
    public let admin: BBSAdminAccessDTO

    enum CodingKeys: String, CodingKey {
        case authenticated, user, exp
        case baseExp = "base_exp"
        case multiplier, level, unread, risk, admin
    }

    public init(
        authenticated: Bool = false,
        user: BBSUserBriefDTO? = nil,
        exp: Int? = nil,
        baseExp: Int? = nil,
        multiplier: Double = 1.0,
        level: Int? = nil,
        unread: BBSUnreadCountsDTO = BBSUnreadCountsDTO(),
        risk: BBSRiskSummaryDTO = BBSRiskSummaryDTO(),
        admin: BBSAdminAccessDTO = BBSAdminAccessDTO()
    ) {
        self.authenticated = authenticated; self.user = user; self.exp = exp; self.baseExp = baseExp
        self.multiplier = multiplier; self.level = level; self.unread = unread; self.risk = risk; self.admin = admin
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        authenticated = try c.decodeIfPresent(Bool.self, forKey: .authenticated) ?? false
        user = try c.decodeIfPresent(BBSUserBriefDTO.self, forKey: .user)
        exp = try c.decodeIfPresent(Int.self, forKey: .exp)
        baseExp = try c.decodeIfPresent(Int.self, forKey: .baseExp)
        multiplier = try c.decodeIfPresent(Double.self, forKey: .multiplier) ?? 1.0
        level = try c.decodeIfPresent(Int.self, forKey: .level)
        unread = try c.decodeIfPresent(BBSUnreadCountsDTO.self, forKey: .unread) ?? BBSUnreadCountsDTO()
        risk = try c.decodeIfPresent(BBSRiskSummaryDTO.self, forKey: .risk) ?? BBSRiskSummaryDTO()
        admin = try c.decodeIfPresent(BBSAdminAccessDTO.self, forKey: .admin) ?? BBSAdminAccessDTO()
    }
}

public struct BBSBootstrapDTO: Codable, Equatable, Sendable {
    public let apiVersion: String
    public let contractVersion: String
    public let serverTime: String
    public let urls: BBSBootstrapURLsDTO
    public let categories: [BBSCategoryDTO]
    public let reportReasons: [BBSReportReasonDTO]
    public let appealGrounds: [BBSAppealGroundDTO]
    public var viewer: BBSBootstrapViewerDTO
    public let articleSchedulingEnabled: Bool

    enum CodingKeys: String, CodingKey {
        case apiVersion = "api_version"
        case contractVersion = "contract_version"
        case serverTime = "server_time"
        case urls, categories
        case reportReasons = "report_reasons"
        case appealGrounds = "appeal_grounds"
        case viewer
        case articleSchedulingEnabled = "article_scheduling_enabled"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiVersion = try c.decodeIfPresent(String.self, forKey: .apiVersion) ?? ""
        contractVersion = try c.decodeIfPresent(String.self, forKey: .contractVersion) ?? ""
        serverTime = try c.decodeIfPresent(String.self, forKey: .serverTime) ?? ""
        urls = try c.decodeIfPresent(BBSBootstrapURLsDTO.self, forKey: .urls) ?? BBSBootstrapURLsDTO()
        categories = try c.decodeIfPresent([BBSCategoryDTO].self, forKey: .categories) ?? []
        reportReasons = try c.decodeIfPresent([BBSReportReasonDTO].self, forKey: .reportReasons) ?? []
        appealGrounds = try c.decodeIfPresent([BBSAppealGroundDTO].self, forKey: .appealGrounds) ?? []
        viewer = try c.decodeIfPresent(BBSBootstrapViewerDTO.self, forKey: .viewer) ?? BBSBootstrapViewerDTO()
        articleSchedulingEnabled = try c.decodeIfPresent(Bool.self, forKey: .articleSchedulingEnabled) ?? false
    }
}

public struct BBSRecommendationSlotDTO: Codable, Equatable, Identifiable, Sendable {
    public let type: String
    public let reason: String
    public var post: BBSPostSummaryDTO
    public var id: String { "\(type)_\(post.id)" }

    public init(type: String = "hot", reason: String = "", post: BBSPostSummaryDTO = BBSPostSummaryDTO()) {
        self.type = type; self.reason = reason; self.post = post
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "hot"
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? ""
        post = try c.decodeIfPresent(BBSPostSummaryDTO.self, forKey: .post) ?? BBSPostSummaryDTO()
    }
}

public struct BBSHomeDTO: Codable, Equatable, Sendable {
    public var recommendations: [BBSRecommendationSlotDTO]
    public let categories: [BBSCategoryDTO]
    public let hotTags: [BBSTagStatDTO]
    public var latestPosts: [BBSPostSummaryDTO]

    enum CodingKeys: String, CodingKey {
        case recommendations, categories
        case hotTags = "hot_tags"
        case latestPosts = "latest_posts"
    }

    public init(recommendations: [BBSRecommendationSlotDTO] = [], categories: [BBSCategoryDTO] = [], hotTags: [BBSTagStatDTO] = [], latestPosts: [BBSPostSummaryDTO] = []) {
        self.recommendations = recommendations; self.categories = categories
        self.hotTags = hotTags; self.latestPosts = latestPosts
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        recommendations = try c.decodeIfPresent([BBSRecommendationSlotDTO].self, forKey: .recommendations) ?? []
        categories = try c.decodeIfPresent([BBSCategoryDTO].self, forKey: .categories) ?? []
        hotTags = try c.decodeIfPresent([BBSTagStatDTO].self, forKey: .hotTags) ?? []
        latestPosts = try c.decodeIfPresent([BBSPostSummaryDTO].self, forKey: .latestPosts) ?? []
    }
}
