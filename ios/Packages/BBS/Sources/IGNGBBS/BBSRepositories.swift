import Foundation
import IGNGCore
import Observation

// MARK: - Repositories

public struct BBSFeedRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func fetchBootstrap(force: Bool = false) async throws -> BBSBootstrapDTO {
        try await swrCache.fetch(
            key: BBSCacheKeys.bootstrap,
            scope: .sessionAware,
            policy: BBSCachePolicies.bootstrap,
            tags: [BBSCacheTags.bootstrap],
            force: force
        ) {
            try await http.get("/bbs/bootstrap")
        }
    }

    public func fetchHome(force: Bool = false) async throws -> BBSHomeDTO {
        try await swrCache.fetch(
            key: BBSCacheKeys.home,
            scope: .sessionAware,
            policy: BBSCachePolicies.standard,
            tags: [BBSCacheTags.home],
            force: force
        ) {
            try await http.get("/bbs/home")
        }
    }

    static func mergePosts(_ current: [BBSPostSummaryDTO], with next: [BBSPostSummaryDTO], category: String?) -> [BBSPostSummaryDTO] {
        var seen = Set(current.map(\.id))
        return current + next.filter { (category != nil || $0.series == nil) && seen.insert($0.id).inserted }
    }

    public func listPosts(
        page: Int = 1,
        pageSize: Int = 20,
        sort: String = "latest",
        category: String? = nil,
        tag: String? = nil,
        columnId: String? = nil,
        authorId: String? = nil,
        excludeSeries: Bool = false
    ) async throws -> BBSPaginatedResponseDTO<BBSPostSummaryDTO> {
        var baseQuery: [String: String?] = [
            "page": String(page),
            "page_size": String(pageSize),
            "sort_by": sort,
            "category_slug": category,
            "tag": tag,
            "column_id": columnId,
            "author_id": authorId
        ]
        var query = baseQuery
        if excludeSeries { query["exclude_series"] = "true" }
        do {
            return try await http.get("/bbs/posts", query: query)
        } catch let error as ApiError where excludeSeries && error.statusCode == 400 && error.errorCode == "validation.invalid_parameter" {
            // Rollout compatibility matching Android FeedRepository.listPosts
            baseQuery["exclude_series"] = nil
            let fallback: BBSPaginatedResponseDTO<BBSPostSummaryDTO> = try await http.get("/bbs/posts", query: baseQuery)
            return BBSPaginatedResponseDTO(
                data: fallback.data.filter { $0.series == nil },
                pagination: fallback.pagination
            )
        }
    }

    public func search(
        query: String,
        page: Int = 1,
        pageSize: Int = 20,
        category: String? = nil,
        tag: String? = nil
    ) async throws -> BBSSearchResponseDTO {
        try await http.get(
            "/bbs/search",
            query: [
                "q": query,
                "page": String(page),
                "page_size": String(pageSize),
                "category_id": category,
                "tag": tag
            ]
        )
    }

    public func listTags(limit: Int = 40, force: Bool = false) async throws -> BBSListWrapperDTO<BBSTagStatDTO> {
        try await swrCache.fetch(
            key: BBSCacheKeys.tags,
            scope: .public,
            policy: BBSCachePolicies.static,
            tags: [BBSCacheTags.tags],
            force: force
        ) {
            try await http.get("/bbs/tags", query: ["limit": String(limit)])
        }
    }

    public func fetchRules(force: Bool = false) async throws -> BBSRulesDTO {
        try await swrCache.fetch(
            key: BBSCacheKeys.rules,
            scope: .public,
            policy: BBSCachePolicies.rules,
            tags: [BBSCacheTags.rules],
            force: force
        ) {
            try await http.get("/bbs/rules")
        }
    }
}

public struct BBSColumnRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func listColumns(
        page: Int = 1,
        pageSize: Int = 20,
        query: String? = nil,
        categoryId: String? = nil,
        mine: Bool = false
    ) async throws -> BBSPaginatedResponseDTO<BBSColumnSummaryDTO> {
        try await http.get(
            "/bbs/columns",
            query: [
                "page": String(page),
                "page_size": String(pageSize),
                "q": query,
                "category_id": categoryId,
                "mine": mine ? "true" : nil
            ]
        )
    }

    public func getColumnDetail(_ columnIdOrSlug: String, force: Bool = false) async throws -> BBSColumnDetailDTO {
        try await swrCache.fetch(
            key: BBSCacheKeys.columnDetail(columnIdOrSlug),
            scope: .sessionAware,
            policy: BBSCachePolicies.detail,
            tags: [BBSCacheTags.columns],
            force: force
        ) {
            try await http.get("/bbs/columns/\(columnIdOrSlug)")
        }
    }

    public func joinColumn(_ columnId: String, message: String? = nil) async throws -> BBSColumnMembershipResponseDTO {
        let res: BBSColumnMembershipResponseDTO = try await http.post(
            "/bbs/columns/\(columnId)/membership",
            body: BBSColumnMembershipRequest(message: message)
        )
        await swrCache.markStale(tags: BBSCacheTags.columns, BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.columnDetail(columnId))
        return res
    }

    public func leaveColumn(_ columnId: String) async throws {
        try await http.deleteNoContent("/bbs/columns/\(columnId)/membership")
        await swrCache.markStale(tags: BBSCacheTags.columns, BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.columnDetail(columnId))
    }

    public func subscribeColumn(
        _ columnId: String,
        verification: String? = nil,
        message: String? = nil
    ) async throws -> BBSColumnSubscriptionResponseDTO {
        let res: BBSColumnSubscriptionResponseDTO = try await http.post(
            "/bbs/columns/\(columnId)/subscription",
            body: BBSColumnSubscriptionRequest(verification: verification, message: message)
        )
        await swrCache.markStale(tags: BBSCacheTags.columns, BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.columnDetail(columnId))
        return res
    }

    public func unsubscribeColumn(_ columnId: String) async throws {
        try await http.deleteNoContent("/bbs/columns/\(columnId)/subscription")
        await swrCache.markStale(tags: BBSCacheTags.columns, BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.columnDetail(columnId))
    }
}

public struct BBSPostRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func confirmWarning(_ postId: String, challenge: String?) -> Bool {
        guard let url = try? http.buildURL(path: "/bbs/posts/\(postId)") else { return false }
        return http.reviewSession.confirm(url, challenge: challenge)
    }

    public func getPostDetail(_ postId: String, force: Bool = false) async throws -> BBSPostDetailDTO {
        // Always revalidate before rendering. Never restore a previously confirmed body from SWR.
        let path = "/bbs/posts/\(postId)"
        let detail: BBSPostDetailDTO = try await http.get(path)
        let urls = (Array(detail.mediaUrls.values) + [detail.coverUrl].compactMap { $0 })
            .compactMap { http.endpoints.resolveMediaURL($0) }
        http.reviewSession.bindAttachments(try http.buildURL(path: path), urls: detail.requiresWarning ? [] : urls)
        return detail
    }

    public func recordView(_ postId: String) async throws -> BBSPostViewResponseDTO {
        try await http.postEmpty("/bbs/posts/\(postId)/view", requireAuth: false)
    }

    public func toggleLike(_ postId: String) async throws -> BBSPostLikeResponseDTO {
        let cacheOwner = await swrCache.owner()
        let res: BBSPostLikeResponseDTO = try await http.postEmpty("/bbs/posts/\(postId)/like")
        await swrCache.patch(owner: cacheOwner, key: BBSCacheKeys.postDetail(postId), as: BBSPostDetailDTO.self) { cur in
            var copy = cur
            copy.likeCount = res.likeCount
            copy.viewerState.isLiked = res.liked
            return copy
        }
        await swrCache.markStale(tags: BBSCacheTags.home, BBSCacheTags.postLists)
        return res
    }

    public func toggleFavorite(_ postId: String) async throws -> BBSPostFavoriteResponseDTO {
        let cacheOwner = await swrCache.owner()
        let res: BBSPostFavoriteResponseDTO = try await http.postEmpty("/bbs/posts/\(postId)/favorite")
        await swrCache.patch(owner: cacheOwner, key: BBSCacheKeys.postDetail(postId), as: BBSPostDetailDTO.self) { cur in
            var copy = cur
            copy.viewerState.isFavorited = res.favorited
            return copy
        }
        await swrCache.markStale(tags: BBSCacheTags.favorites)
        return res
    }

    public func listComments(
        postId: String,
        page: Int = 1,
        pageSize: Int = 20,
        sortBy: String = "oldest",
        afterId: String? = nil,
        targetId: String? = nil
    ) async throws -> BBSCommentsListResponseDTO {
        try await http.get(
            "/bbs/posts/\(postId)/comments",
            query: [
                "page": String(page),
                "page_size": String(pageSize),
                "sort_by": sortBy,
                "after_id": afterId,
                "target_id": targetId
            ]
        )
    }

    public func createComment(postId: String, request: BBSCreateCommentRequest) async throws -> BBSCommentCreateResponseDTO {
        let cacheOwner = await swrCache.owner()
        let res: BBSCommentCreateResponseDTO = try await http.post("/bbs/posts/\(postId)/comments", body: request)
        if !res.reviewPending && request.reEditCommentId == nil {
            await swrCache.patch(owner: cacheOwner, key: BBSCacheKeys.postDetail(postId), as: BBSPostDetailDTO.self) { cur in
                var copy = cur
                copy.commentCount += 1
                return copy
            }
        }
        await swrCache.markStale(tags: BBSCacheTags.comments, BBSCacheTags.creator)
        return res
    }

    public func deleteComment(_ commentId: String) async throws {
        try await http.deleteNoContent("/bbs/comments/\(commentId)")
        await swrCache.markStale(tags: BBSCacheTags.comments, BBSCacheTags.creator)
    }

    public func toggleCommentLike(_ commentId: String) async throws -> BBSCommentLikeResponseDTO {
        let res: BBSCommentLikeResponseDTO = try await http.postEmpty("/bbs/comments/\(commentId)/like")
        await swrCache.markStale(tags: BBSCacheTags.comments)
        return res
    }

    public func searchUsers(query: String, limit: Int = 10) async throws -> BBSListWrapperDTO<BBSUserBriefDTO> {
        try await http.get("/bbs/users/search", query: ["q": query, "limit": String(limit)])
    }

    public func submitReport(_ request: BBSCreateReportRequest) async throws -> BBSReportSubmitResponseDTO {
        try await http.post("/bbs/reports", body: request)
    }
}

public struct BBSInboxRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func listInbox(
        tab: String = "all",
        page: Int = 1,
        pageSize: Int = 25,
        query: String? = nil,
        unreadOnly: Bool = false
    ) async throws -> BBSInboxResponseDTO {
        try await http.get(
            "/bbs/inbox",
            query: [
                "tab": tab,
                "page": String(page),
                "page_size": String(pageSize),
                "q": query,
                "unread_only": unreadOnly ? "true" : nil
            ],
            requireAuth: true
        )
    }

    public func markItemRead(_ itemId: String) async throws -> BBSMarkInboxReadResponseDTO {
        let res: BBSMarkInboxReadResponseDTO = try await http.post(
            "/bbs/inbox/read",
            body: BBSMarkInboxReadRequest(markAll: false, itemId: itemId)
        )
        await swrCache.markStale(tags: BBSCacheTags.inbox, BBSCacheTags.bootstrap)
        return res
    }

    public func markAllRead(scope: String = "all") async throws -> BBSMarkInboxReadResponseDTO {
        let res: BBSMarkInboxReadResponseDTO = try await http.post(
            "/bbs/inbox/read",
            body: BBSMarkInboxReadRequest(markAll: true, scope: scope)
        )
        await swrCache.markStale(tags: BBSCacheTags.inbox, BBSCacheTags.bootstrap)
        return res
    }
}

/// A public profile may be anonymous, cached or missing viewer flags. Only a
/// fresh, authenticated response with both flags can authorize a rule change.
struct BBSBlockState: Decodable, Sendable {
    struct Flags: Decodable, Sendable {
        let blockFollow: Bool
        let blockView: Bool

        enum CodingKeys: String, CodingKey {
            case blockFollow = "block_follow"
            case blockView = "block_view"
        }
    }

    let user: BBSUserBriefDTO
    let flags: Flags

    enum CodingKeys: String, CodingKey {
        case user
        case flags = "viewer_state"
    }

    func settingViewBlock(_ enabled: Bool) -> BBSUpsertBlockRuleRequest? {
        guard flags.blockFollow || enabled else { return nil }
        return .init(targetUserId: user.id, blockFollow: flags.blockFollow, blockView: enabled)
    }
}

public struct BBSProfileRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    func blockState(_ userID: String) async throws -> BBSBlockState {
        try await http.get("/bbs/users/\(userID)/profile", requireAuth: true)
    }

    public func getUserProfile(_ userIdOrUsername: String, force: Bool = false) async throws -> BBSUserProfileDTO {
        try await swrCache.fetch(
            key: BBSCacheKeys.userProfile(userIdOrUsername),
            scope: .sessionAware,
            policy: BBSCachePolicies.detail,
            tags: [BBSCacheTags.userProfiles],
            force: force
        ) {
            try await http.get("/bbs/users/\(userIdOrUsername)/profile")
        }
    }

    public func toggleFollow(_ userId: String) async throws -> BBSFollowResponseDTO {
        let cacheOwner = await swrCache.owner()
        let res: BBSFollowResponseDTO = try await http.postEmpty("/bbs/users/\(userId)/follow")
        await swrCache.patch(owner: cacheOwner, key: BBSCacheKeys.userProfile(userId), as: BBSUserProfileDTO.self) { cur in
            var copy = cur
            copy.viewerState.isFollowing = res.following
            copy.stats.followers = res.followerCount
            return copy
        }
        await swrCache.markStale(tags: BBSCacheTags.following, BBSCacheTags.userProfiles)
        return res
    }

    public func listFavorites(page: Int = 1, pageSize: Int = 20) async throws -> BBSPaginatedResponseDTO<BBSFavoriteItemDTO> {
        try await http.get(
            "/bbs/me/favorites",
            query: ["page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func listFollowing(tab: String = "following", page: Int = 1, pageSize: Int = 25) async throws -> BBSPaginatedResponseDTO<BBSFollowingItemDTO> {
        try await http.get(
            "/bbs/me/following",
            query: ["tab": tab, "page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func getMySettings() async throws -> BBSUserSettingsDTO {
        try await http.get("/bbs/me/settings", requireAuth: true)
    }

    public func updateMySettings(_ request: BBSUpdateMySettingsRequest) async throws -> BBSUserSettingsDTO {
        let cacheOwner = await swrCache.owner()
        let res: BBSUserSettingsDTO = try await http.patch("/bbs/me/settings", body: request)
        await swrCache.put(owner: cacheOwner, key: BBSCacheKeys.mySettings, data: res, scope: .userOnly, tags: [BBSCacheTags.settings])
        await swrCache.markStale(tags: BBSCacheTags.feed, BBSCacheTags.home, BBSCacheTags.userProfiles)
        return res
    }

    public func upsertBlockRule(_ request: BBSUpsertBlockRuleRequest) async throws -> BBSBlockRuleDTO {
        let res: BBSBlockRuleDTO = try await http.post("/bbs/me/block-rules", body: request)
        await swrCache.markStale(tags: BBSCacheTags.settings, BBSCacheTags.userProfiles, BBSCacheTags.feed, BBSCacheTags.home)
        return res
    }

    public func deleteBlockRule(_ targetUserId: String) async throws {
        try await http.deleteNoContent("/bbs/me/block-rules/\(targetUserId)")
        await swrCache.markStale(tags: BBSCacheTags.settings, BBSCacheTags.userProfiles, BBSCacheTags.feed, BBSCacheTags.home)
    }
}

public struct BBSCreatorRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func getOverview(force: Bool = false) async throws -> BBSCreatorOverviewDTO {
        try await swrCache.fetch(
            key: BBSCacheKeys.creatorOverview,
            scope: .userOnly,
            policy: BBSCachePolicies.realtime,
            tags: [BBSCacheTags.creator],
            force: force
        ) {
            try await http.get("/bbs/creator/overview", requireAuth: true)
        }
    }

    public func listPosts(filter: String = "all", page: Int = 1, pageSize: Int = 20, query: String? = nil) async throws -> BBSPaginatedResponseDTO<BBSPostSummaryDTO> {
        try await http.get(
            "/bbs/creator/posts",
            query: ["filter": filter, "page": String(page), "page_size": String(pageSize), "q": query],
            requireAuth: true
        )
    }

    public func createPost(_ request: BBSCreateCreatorPostRequest) async throws -> BBSCreatorPostDetailDTO {
        let res: BBSCreatorPostDetailDTO = try await http.post("/bbs/creator/posts", body: request)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists)
        return res
    }

    public func getPostDetail(_ postId: String) async throws -> BBSCreatorPostDetailDTO {
        try await http.get("/bbs/creator/posts/\(postId)", requireAuth: true)
    }

    public func updatePost(_ postId: String, request: BBSUpdateCreatorPostRequest) async throws -> BBSCreatorPostDetailDTO {
        let ifMatch = request.expectedVersion.map(String.init)
        let res: BBSCreatorPostDetailDTO = try await http.patch("/bbs/creator/posts/\(postId)", body: request, ifMatch: ifMatch)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(postId))
        return res
    }

    public func deletePost(_ postId: String) async throws {
        try await http.deleteNoContent("/bbs/creator/posts/\(postId)")
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists, BBSCacheTags.favorites)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(postId))
    }

    public func submitPost(_ postId: String, request: BBSSubmitCreatorPostRequest = BBSSubmitCreatorPostRequest()) async throws -> BBSPostSubmitResponseDTO {
        let res: BBSPostSubmitResponseDTO = try await http.post("/bbs/creator/posts/\(postId)/submit", body: request)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(postId))
        return res
    }

    public func withdrawSubmission(_ postId: String) async throws {
        try await http.deleteNoContent("/bbs/creator/posts/\(postId)/submit")
        await swrCache.markStale(tags: BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(postId))
    }

    public func listVersions(_ postId: String) async throws -> BBSListWrapperDTO<BBSPostVersionDTO> {
        try await http.get("/bbs/creator/posts/\(postId)/versions", requireAuth: true)
    }

    public func restoreVersion(_ postId: String, revisionNo: Int, expectedVersion: Int? = nil) async throws -> BBSCreatorPostDetailDTO {
        let res: BBSCreatorPostDetailDTO = try await http.post(
            "/bbs/creator/posts/\(postId)/versions",
            body: BBSRestorePostVersionRequest(expectedVersion: expectedVersion, revisionNo: revisionNo)
        )
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return res
    }

    public func getPostAnalytics(_ postId: String, days: Int = 30) async throws -> BBSPostAnalyticsDTO {
        try await http.get("/bbs/creator/posts/\(postId)/analytics", query: ["days": String(days)], requireAuth: true)
    }

    public func listInvites() async throws -> BBSCreatorInvitesDTO {
        try await http.get("/bbs/creator/invites", requireAuth: true)
    }

    public func respondInvite(_ inviteId: String, action: String) async throws -> BBSRespondActionResultDTO {
        let res: BBSRespondActionResultDTO = try await http.post(
            "/bbs/creator/invites/\(inviteId)/respond",
            body: BBSRespondInviteRequest(action: action)
        )
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return res
    }

    public func listColumns() async throws -> BBSListWrapperDTO<BBSColumnSummaryDTO> {
        try await http.get("/bbs/creator/columns", requireAuth: true)
    }

    public func createColumn(_ request: BBSCreateCreatorColumnRequest) async throws -> BBSColumnSummaryDTO {
        let res: BBSColumnSummaryDTO = try await http.post("/bbs/creator/columns", body: request)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.columns)
        return res
    }

    public func deleteColumn(_ columnId: String) async throws {
        try await http.deleteNoContent("/bbs/creator/columns/\(columnId)")
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.columns)
    }

    public func listSeries() async throws -> BBSListWrapperDTO<BBSSeriesSummaryDTO> {
        try await http.get("/bbs/creator/series", requireAuth: true)
    }

    public func createSeries(_ request: BBSCreateSeriesRequest) async throws -> BBSSeriesSummaryDTO {
        let res: BBSSeriesSummaryDTO = try await http.post("/bbs/creator/series", body: request)
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return res
    }

    public func deleteSeries(_ seriesId: String) async throws {
        try await http.deleteNoContent("/bbs/creator/series/\(seriesId)")
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.feed, BBSCacheTags.posts)
    }

    public func listComments(postId: String? = nil, page: Int = 1, pageSize: Int = 25) async throws -> BBSPaginatedResponseDTO<BBSCreatorCommentDTO> {
        try await http.get(
            "/bbs/creator/comments",
            query: ["post_id": postId, "page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func listReviews(includePassed: Bool = false) async throws -> BBSCreatorReviewsResponseDTO {
        try await http.get(
            "/bbs/creator/reviews",
            query: ["include_passed": includePassed ? "true" : nil],
            requireAuth: true
        )
    }

    public func submitAppeal(_ request: BBSCreateAppealRequest) async throws -> BBSAppealSubmitResponseDTO {
        let res: BBSAppealSubmitResponseDTO = try await http.post("/bbs/appeals", body: request)
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return res
    }

    public func listMedia(page: Int = 1, pageSize: Int = 30) async throws -> BBSCreatorMediaListDTO {
        try await http.get(
            "/bbs/creator/media",
            query: ["page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func changeMediaAccess(
        _ mediaID: String, generation: Int64, privateFile: Bool, authorLimited: Bool
    ) async throws -> BBSCreatorMediaFileDTO {
        let result: BBSCreatorMediaFileDTO = try await http.patch(
            "/bbs/creator/media/\(mediaID)",
            body: BBSMediaAccessRequest(visibility: privateFile ? "PRIVATE" : "PUBLIC",
                                        authorLimited: authorLimited, expectedGeneration: generation)
        )
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return result
    }

    public func uploadMedia(
        fileName: String, mimeType: String, data: Data, privateFile: Bool = false, authorLimited: Bool = false
    ) async throws -> BBSCreatorMediaFileDTO {
        let res: BBSCreatorMediaFileDTO = try await http.uploadMultipart(
            "/bbs/creator/media",
            fieldName: "file",
            fileName: fileName,
            mimeType: mimeType,
            data: data,
            extraFields: ["visibility": privateFile ? "PRIVATE" : "PUBLIC", "author_limited": authorLimited ? "1" : "0"]
        )
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return res
    }

    public func appealMedia(_ mediaId: String, reason: String) async throws -> BBSRespondActionResultDTO {
        let res: BBSRespondActionResultDTO = try await http.post(
            "/media/\(mediaId)/appeal",
            body: BBSMediaAppealRequest(reason: reason)
        )
        await swrCache.markStale(tags: BBSCacheTags.creator)
        return res
    }
}

public struct BBSAdminRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func listPosts(query: String? = nil, page: Int = 1, pageSize: Int = 25) async throws -> BBSPaginatedResponseDTO<BBSPostSummaryDTO> {
        try await http.get(
            "/bbs/admin/posts",
            query: ["q": query, "page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func deletePost(_ postId: String) async throws {
        try await http.deleteNoContent("/bbs/admin/posts/\(postId)")
        await invalidatePost(postId)
    }

    func updatePost(_ id: String, banStatus: Int) async throws {
        let _: BBSPostSummaryDTO = try await http.patch("/bbs/admin/posts/\(id)", body: BBSAdminPostPatch(banStatus: banStatus))
        await invalidatePost(id)
    }

    private func invalidatePost(_ id: String) async {
        await swrCache.markStale(tags: BBSCacheTags.admin, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists, BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(id))
    }

    public func listReviews(status: String? = nil, page: Int = 1, pageSize: Int = 25) async throws -> BBSPaginatedResponseDTO<BBSAdminReviewItemDTO> {
        try await http.get(
            "/bbs/admin/reviews",
            query: ["status": status, "page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func decideReview(_ reviewId: String, decision: String, reason: String? = nil, suggestion: String? = nil) async throws -> BBSRespondActionResultDTO {
        let res: BBSRespondActionResultDTO = try await http.post(
            "/bbs/admin/reviews/\(reviewId)/decide",
            body: BBSAdminDecideReviewRequest(decision: decision, reason: reason, suggestion: suggestion)
        )
        await swrCache.markStale(tags: BBSCacheTags.admin, BBSCacheTags.creator, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists)
        return res
    }

    public func listReports(status: String? = nil, page: Int = 1, pageSize: Int = 25) async throws -> BBSPaginatedResponseDTO<BBSAdminReviewItemDTO> {
        try await http.get(
            "/bbs/admin/reports",
            query: ["status": status, "page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func decideReport(_ reviewId: String, action: String, reason: String? = nil) async throws -> BBSRespondActionResultDTO {
        let res: BBSRespondActionResultDTO = try await http.post(
            "/bbs/admin/reports/\(reviewId)/decide",
            body: BBSAdminDecideReportRequest(action: action, reason: reason)
        )
        await swrCache.markStale(tags: BBSCacheTags.admin, BBSCacheTags.home, BBSCacheTags.feed, BBSCacheTags.postLists)
        return res
    }

    public func listRisk(scope: String? = nil) async throws -> BBSListWrapperDTO<BBSAdminRiskEntryDTO> {
        try await http.get("/bbs/admin/risk", query: ["scope": scope], requireAuth: true)
    }

    func manageRisk(_ request: BBSAdminManageRiskRequest) async throws {
        let _: BBSRiskActionResponse = try await http.post("/bbs/admin/risk", body: request)
        await swrCache.markStale(tags: BBSCacheTags.admin)
    }

    func listUsers(query: String?, page: Int) async throws -> BBSPaginatedResponseDTO<BBSAdminUserDTO> {
        try await http.get("/bbs/admin/users", query: ["q": query, "page": String(page), "page_size": "25"], requireAuth: true)
    }

    func listColumns(query: String?, page: Int) async throws -> BBSPaginatedResponseDTO<BBSColumnSummaryDTO> {
        try await http.get("/bbs/admin/columns", query: ["q": query, "page": String(page), "page_size": "25"], requireAuth: true)
    }

    func listSeries(query: String?, page: Int) async throws -> BBSPaginatedResponseDTO<BBSSeriesSummaryDTO> {
        try await http.get("/bbs/admin/series", query: ["q": query, "page": String(page), "page_size": "25"], requireAuth: true)
    }

    func updateColumn(_ id: String, patch: BBSAdminColumnPatch) async throws {
        let _: BBSColumnSummaryDTO = try await http.patch("/bbs/admin/columns/\(id)", body: patch)
        await swrCache.markStale(tags: BBSCacheTags.admin, BBSCacheTags.columns)
    }

    func deleteSeries(_ id: String) async throws {
        try await http.deleteNoContent("/bbs/admin/series/\(id)")
        await swrCache.markStale(tags: BBSCacheTags.admin, BBSCacheTags.creator, BBSCacheTags.posts, BBSCacheTags.feed)
    }
}

// MARK: - Root BBS Service Facade

@MainActor
@Observable
public final class BBSService {
    public let session: IgngSessionManager
    public let feed: BBSFeedRepository
    public let columns: BBSColumnRepository
    public let posts: BBSPostRepository
    public let inbox: BBSInboxRepository
    public let profile: BBSProfileRepository
    public let creator: BBSCreatorRepository
    public let admin: BBSAdminRepository
    public let readingStore: BBSReadingSyncStore
    public let draftStore: BBSDraftStore

    public private(set) var bootstrap: BBSBootstrapDTO?
    public private(set) var unreadCount: Int = 0
    public private(set) var isBootstrapping = false
    var readingRevision = UUID()
    public var toast: BentoToastMessage?

    public var categories: [BBSCategoryDTO] { bootstrap?.categories ?? [] }
    public var reportReasons: [BBSReportReasonDTO] { bootstrap?.reportReasons ?? [] }
    public var appealGrounds: [BBSAppealGroundDTO] { bootstrap?.appealGrounds ?? [] }
    public var isAdmin: Bool { bootstrap?.viewer.admin.isBbsAdmin == true }
    public var endpoints: IgngEndpoints { session.httpClient.endpoints }
    public let currentUserID: Int64?

    public init(session: IgngSessionManager) {
        self.session = session
        let http = session.httpClient
        let cache = session.swrCache
        self.feed = BBSFeedRepository(http: http, swrCache: cache)
        self.columns = BBSColumnRepository(http: http, swrCache: cache)
        self.posts = BBSPostRepository(http: http, swrCache: cache)
        self.inbox = BBSInboxRepository(http: http, swrCache: cache)
        self.profile = BBSProfileRepository(http: http, swrCache: cache)
        self.creator = BBSCreatorRepository(http: http, swrCache: cache)
        self.admin = BBSAdminRepository(http: http, swrCache: cache)
        self.readingStore = BBSReadingSyncStore(http: http)
        self.currentUserID = session.signedInUserID
        self.draftStore = BBSDraftStore(userID: currentUserID)
    }

    public func loadBootstrap(force: Bool = false) async {
        guard !isBootstrapping else { return }
        isBootstrapping = true
        defer { isBootstrapping = false }
        do {
            let dto = try await feed.fetchBootstrap(force: force)
            bootstrap = dto
            unreadCount = session.isSignedIn ? dto.viewer.unread.total : 0
        } catch {
            // Leave existing bootstrap intact on transient failure.
        }
    }

    public func pollUnreadCount() async {
        guard session.isSignedIn else {
            unreadCount = 0
            return
        }
        do {
            let dto = try await inbox.listInbox(tab: "all", page: 1, pageSize: 1, unreadOnly: true)
            unreadCount = dto.unread.total
        } catch {
            // Quiet background poll.
        }
    }

    public func setUnreadCount(_ count: Int) {
        unreadCount = max(0, count)
    }

    public func showToast(_ text: String, kind: BentoToastMessage.Kind = .info) {
        toast = BentoToastMessage(text, kind: kind)
    }

    public func showError(_ error: Error) {
        showToast(BBSErrorMapper.friendlyMessage(for: error), kind: .error)
    }
}

extension BBSCreatorRepository {
    @discardableResult
    func articleAction(_ postID: String, _ request: BBSArticleAction) async throws -> BBSArticleActionResult {
        let result: BBSArticleActionResult = try await http.post("/bbs/creator/posts/\(postID)/actions", body: request)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.home, BBSCacheTags.feed,
                                 BBSCacheTags.postLists, BBSCacheTags.favorites)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(postID))
        return result
    }

    func invite(_ user: BBSUserBriefDTO, to postID: String, permission: String) async throws {
        let body = BBSInviteRequest(targetUserID: user.id, roleTitle: "联合作者", permission: permission)
        let _: BBSPendingInviteDTO = try await http.post("/bbs/creator/posts/\(postID)/collaborators", body: body)
        await swrCache.markStale(tags: BBSCacheTags.creator)
    }

    func removeCollaborator(_ collaborator: BBSPostCollaboratorDTO, from postID: String) async throws {
        try await http.deleteNoContent("/bbs/creator/posts/\(postID)/collaborators/\(collaborator.id)")
        await swrCache.markStale(tags: BBSCacheTags.creator)
    }
}
