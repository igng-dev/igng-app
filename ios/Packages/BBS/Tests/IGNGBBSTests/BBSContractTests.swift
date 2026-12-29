import Foundation
import Testing
import IGNGCore
@testable import IGNGBBS

#if os(macOS)
// Use the checked-in Android fixtures directly so both platforms track the same API.
private func fixture<T: Decodable>(_ name: String, _ type: T.Type) throws -> T {
    let root = (0..<6).reduce(URL(fileURLWithPath: #filePath)) { url, _ in url.deletingLastPathComponent() }
    let file = root.appendingPathComponent("features/bbs/data/src/test/resources/fixtures/v1/\(name).json")
    return try IgngJSON.makeDecoder().decode(type, from: Data(contentsOf: file))
}

@Test func bbsWarningResponsesAreEmptyAndRequireConfirmation() throws {
    let post = try fixture("post_warning", BBSPostDetailDTO.self)
    #expect(post.requiresWarning && post.warningChallenge != nil)
    #expect(post.content.isEmpty && post.mediaUrls.isEmpty && post.mediaMeta.isEmpty)
    let file = try fixture("creator_media_limited", BBSCreatorMediaFileDTO.self)
    #expect(file.needsWarning && file.authorLimited == true && file.isPrivate)
    #expect(file.accessGeneration == 5 && file.url.contains("access_generation=5"))
    #expect(file.accessSyncStatus == "PENDING")
    #expect(file.accessSyncNotice?.contains("同步") == true)
    for status in ["SYNCED", "CACHE_EXPIRY", ""] {
        let data = try JSONSerialization.data(withJSONObject: status.isEmpty ? [:] : ["access_sync_status": status])
        let updated = try IgngJSON.makeDecoder().decode(BBSCreatorMediaFileDTO.self, from: data)
        if status == "CACHE_EXPIRY" {
            #expect(updated.accessSyncNotice?.contains("到期") == true)
        } else {
            #expect(updated.accessSyncNotice == nil)
        }
    }
}

@Test func bbsAccountAndErrorContracts() throws {
    let devices = try fixture("devices_list", CorePaginatedResponseDTO<CoreDeviceSessionDTO>.self)
    #expect(devices.data.first?.id.isEmpty == false)
    #expect(try fixture("daily_login", CoreDailyLoginDTO.self).multiplier == 2)
    #expect(try fixture("error_envelope", ApiErrorEnvelopeDTO.self).requestID != nil)
}

@Test func bbsMobileDiscoveryContracts() throws {
    let bootstrap = try fixture("bootstrap", BBSBootstrapDTO.self)
    #expect(bootstrap.viewer.admin.isBbsAdmin)
    #expect(bootstrap.viewer.admin.canManageUsers)
    #expect(!bootstrap.categories.isEmpty)
    #expect(!bootstrap.reportReasons.isEmpty)
    let home = try fixture("home", BBSHomeDTO.self)
    #expect(!home.recommendations.isEmpty)
    #expect(!home.latestPosts.isEmpty)
    #expect(try !fixture("posts_list", BBSPaginatedResponseDTO<BBSPostSummaryDTO>.self).data.isEmpty)
    #expect(try !fixture("column_detail", BBSColumnDetailDTO.self).name.isEmpty)
    #expect(try !fixture("rules", BBSRulesDTO.self).clauses.isEmpty)
}

@Test func bbsMobileReaderContracts() throws {
    let post = try fixture("post_detail", BBSPostDetailDTO.self)
    let history = try fixture("reading_history", BBSReadingPageDTO.self)
    let receipt = try fixture("reading_sync", BBSReadingReceiptDTO.self)
    #expect(post.readingState?.epoch == history.epoch)
    #expect(post.readingProgress?.percent == 42)
    #expect(receipt.items.first?.progress?.percent == 42)
    #expect(try !fixture("comments_list", BBSCommentsListResponseDTO.self).data.isEmpty)
    #expect(try !fixture("user_profile", BBSUserProfileDTO.self).user.username.isEmpty)
    #expect(try !fixture("inbox", BBSInboxResponseDTO.self).data.isEmpty)
}

@Test func bbsMobileCreatorAndModerationContracts() throws {
    let overview = try fixture("creator_overview", BBSCreatorOverviewDTO.self)
    #expect(overview.dailyBudget.limit == 50)
    let post = try fixture("creator_post_detail", BBSCreatorPostDetailDTO.self)
    #expect(post.workspaceVersion == 6)
    #expect(post.scheduleVersion == 3)
    #expect(post.scheduleState == "ready")
    #expect(post.scheduled?.content == "待发布版本")
    #expect(!post.mediaMeta.isEmpty)
    _ = try fixture("creator_reviews", BBSCreatorReviewsResponseDTO.self)
    let queue = try fixture("admin_reviews", BBSPaginatedResponseDTO<BBSAdminReviewItemDTO>.self)
    #expect(queue.data.first?.status == "needs_review")
    #expect(queue.data.first?.reviewType == "report")
    #expect(queue.data.first?.targetType == "comment")
}
#endif

@Test func bbsFeedExcludesSeriesOnlyOnAllAndDeduplicatesEveryPage() {
    let post = BBSPostSummaryDTO(id: "post_1")
    let series = BBSPostSummaryDTO(id: "post_2", series: BBSSeriesBriefDTO(id: "ser_1"))
    let next = BBSPostSummaryDTO(id: "post_3")
    let page = [post, series, next, next]
    #expect(BBSFeedRepository.mergePosts([post], with: page, category: nil) == [post, next])
    #expect(BBSFeedRepository.mergePosts([], with: page, category: "tech") == [post, series, next])
}

@Test func bbsModerationPayloadsUseMobileWireKeys() throws {
    func object(_ value: some Encodable) throws -> [String: Any] {
        let data = try IgngJSON.makeEncoder().encode(value)
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }
    #expect(try object(BBSAdminPostPatch(banStatus: 4))["ban_status"] as? Int == 4)
    #expect(try object(BBSAdminColumnPatch.inviteOnly)["join_mode"] as? String == "invite_only")
    #expect(try object(BBSAdminColumnPatch.restoreBio)["bio_status"] as? Int == 0)
    let risk = try object(BBSAdminManageRiskRequest(userId: "usr_42", scope: "article", action: "clear"))
    #expect(risk["user_id"] as? String == "usr_42")
    #expect(risk["days"] == nil)
}

private final class BBSQueueProtocol: URLProtocol, @unchecked Sendable {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        guard let url = request.url,
              request.httpMethod == "GET",
              request.value(forHTTPHeaderField: "Authorization") != nil,
              request.value(forHTTPHeaderField: "X-Client-Id") == "igng_bbs_ios",
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let body: String
        switch (url.path, url.query) {
        case ("/api/v1/bbs/admin/reviews", "page=1&page_size=25"),
             ("/api/v1/bbs/admin/reports", "page=1&page_size=25"):
            body = #"{"data":[{"id":"rev_2","status":"needs_review"}]}"#
        case ("/api/v1/bbs/admin/risk", nil):
            body = #"{"data":[{"user":{"id":"usr_1"},"scope":"article"}]}"#
        case ("/api/v1/bbs/admin/users", "page=1&page_size=25&q=test"):
            body = #"{"data":[{"id":"usr_1","username":"test","status":"normal","post_count":2,"comment_count":3}]}"#
        default:
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

@Test func bbsAdminQueuesKeepServerDefaultsAndRequireSession() async throws {
    let session = URLSessionConfiguration.ephemeral
    session.protocolClasses = [BBSQueueProtocol.self]
    let http = IgngHttpClient(
        config: IgngClientConfig(clientID: "igng_bbs_ios", clientVersion: "1.0.0", userAgent: "Test/1.0"),
        deviceIDProvider: { "dev_test" },
        tokenProvider: { UUID().uuidString },
        apiSessionConfiguration: session
    )
    let admin = BBSAdminRepository(http: http, swrCache: IgngSwrCache(diskCache: nil))
    let reviews = try await admin.listReviews()
    let reports = try await admin.listReports()
    let risk = try await admin.listRisk()
    let users = try await admin.listUsers(query: "test", page: 1)
    #expect(reviews.data.first?.status == "needs_review")
    #expect(reports.data.first?.id == "rev_2")
    #expect(risk.data.first?.id == "usr_1_article")
    #expect(users.data.first?.displayName == "test")
}

@Test func bbsInboxUsesMobileEnumsAndLocatesNestedReplies() throws {
    #expect(BBSInboxTab.allCases.map(\.rawValue) == ["all", "mention", "reply", "system", "column"])
    #expect(BBSCommentSort.allCases.map(\.rawValue) == ["oldest", "newest", "hot"])
    let json = #"{"data":[{"id":"cmt_1","replies":[{"id":"cmt_2"}]}]}"#
    let list = try IgngJSON.makeDecoder().decode(BBSCommentsListResponseDTO.self, from: Data(json.utf8))
    #expect(list.rootID(containing: "cmt_2") == "cmt_1")
    #expect(list.rootID(containing: "cmt_1") == "cmt_1")
    #expect(list.rootID(containing: "cmt_3") == nil)
}

@Test func bbsCreatorActionsUseVersionedPlansAndScopedPermissions() throws {
    func body(_ action: BBSArticleAction) throws -> [String: Any] {
        let data = try IgngJSON.makeEncoder().encode(action)
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }
    let plan = try body(.init(action: .schedule, expectedVersion: 6, replaceVersion: 3, scheduledAt: "2027-01-03T12:00:00Z"))
    #expect(plan["expected_version"] as? Int == 6)
    #expect(plan["replace_version"] as? Int == 3)
    #expect(plan["scheduled_at"] as? String == "2027-01-03T12:00:00Z")
    #expect(plan["can_publish"] == nil)
    let permission = try body(.init(action: .permission, expectedVersion: 7, collaboratorID: "collab_1", canPublish: false))
    #expect(permission["collaborator_id"] as? String == "collab_1")
    #expect(permission["can_publish"] as? Bool == false)
    #expect(permission["replace_version"] == nil)
    let trash = try body(.init(action: .trash, expectedVersion: 8))
    #expect(trash["action"] as? String == "trash")
}

@Test func bbsColumnApprovalsFilterOnlyPendingSubscriptions() throws {
    let json = """
    {
      "members": [], "managers": [], "blacklist": [],
      "subscriptions": [
        {"id":"s1","status":"pending","verification_text":"申请加入","user":{"id":"usr_1"}},
        {"id":"s2","status":"approved","user":{"id":"usr_2"}}
      ]
    }
    """
    let value = try IgngJSON.makeDecoder().decode(BBSManagedColumn.self, from: Data(json.utf8))
    #expect(value.pending.map(\.id) == ["s1"])
    #expect(value.pending.first?.verification == "申请加入")
    let action = BBSColumnAction(action: "review_subscription", subscriptionID: "s1", approved: false)
    let wire = try IgngJSON.makeEncoder().encode(action)
    let body = try #require(JSONSerialization.jsonObject(with: wire) as? [String: Any])
    #expect(body["subscription_id"] as? String == "s1")
    #expect(body["approved"] as? Bool == false)
    #expect(body["target_user_id"] == nil)
}

@Test func creatorPublicationAndScheduleAreSeparateFromReview() throws {
    let wire = #"{"status":0,"publication_state":"LIVE","review_state":"PENDING","reader_version":2}"#
    let live = try IgngJSON.makeDecoder().decode(BBSPostSummaryDTO.self, from: Data(wire.utf8))
    #expect(BBSFormatters.creatorStatus(live) == "已发布")
    #expect(BBSFormatters.creatorProgress(live) == "读者版 v2 · 后台审核中")
    let limited = BBSPostSummaryDTO(banStatus: 4, publicationState: "PRIVATE", reviewState: "SKIPPED_SELF")
    #expect(BBSFormatters.creatorStatus(limited) == "仅自己可见")
    #expect(BBSFormatters.creatorProgress(limited)?.contains("限制查看") == true)
    let iso = "2026-12-29T22:00:00.000Z"
    #expect(BBSFormatters.planDate(iso) != nil)
    #expect(BBSFormatters.planDate(iso) == BBSFormatters.planDate("2026-12-29T22:00:00Z"))
    let waiting = BBSPostSummaryDTO(scheduledAt: iso, scheduleState: "waiting", publicationState: "WAIT_REVIEW")
    #expect(BBSFormatters.creatorStatus(waiting) == "到点待结论")
    #expect(BBSFormatters.creatorProgress(waiting)?.contains("2026-12-30 06:00 北京时间") == true)
    #expect(BBSFormatters.creatorProgress(waiting)?.contains("15 分钟") == true)
    let planned = BBSPostSummaryDTO(scheduleState: "ready", publicationState: "SCHEDULED", reviewState: "LIMITED")
    #expect(BBSFormatters.creatorStatus(planned) == "定时发布")
    #expect(BBSFormatters.creatorProgress(planned)?.contains("限制查看") == true)
    let missed = BBSPostSummaryDTO(scheduleState: "missed", publicationState: "SCHEDULED")
    #expect(BBSFormatters.creatorStatus(missed) == "已错过")
    #expect(BBSFormatters.creatorProgress(missed)?.contains("重新安排") == true)
    #expect(BBSFormatters.creatorStatus(BBSPostSummaryDTO(status: 1, lifecycle: "draft")) == "草稿")
}

@Test func bbsSeriesOrderPreservesAllPostIDs() throws {
    let wire = #"{"posts":[{"order":2,"post":{"id":"post_2","title":"第二章"}},{"order":1,"post":{"id":"post_1","title":"第一章"}}]}"#
    let detail = try IgngJSON.makeDecoder().decode(BBSSeriesDetail.self, from: Data(wire.utf8))
    let ids = detail.chapters.map(\.id)
    #expect(ids == ["post_1", "post_2"])
    #expect(BBSSeriesOrder(original: ids, reordered: ["post_1"]) == nil)
    #expect(BBSSeriesOrder(original: ids, reordered: ["post_1", "post_1"]) == nil)
    #expect(BBSSeriesOrder(original: ids, reordered: ["post_3", "post_1"]) == nil)
    let patch = try #require(BBSSeriesOrder(original: ids, reordered: ids.reversed()))
    let encoded = try IgngJSON.makeEncoder().encode(patch)
    let body = try #require(JSONSerialization.jsonObject(with: encoded) as? [String: [String]])
    #expect(body == ["post_ids": ["post_2", "post_1"]])
}
