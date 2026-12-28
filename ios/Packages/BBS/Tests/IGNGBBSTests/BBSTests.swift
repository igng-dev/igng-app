import Foundation
import Testing
@testable import IGNGBBS
import IGNGCore

@Test func decodePostDetailV1Fixture() throws {
    let json = """
    {
      "reading_state": {
        "account_id": "usr_1024",
        "epoch": 2,
        "paused": false,
        "revision": 3,
        "post_version": 1
      },
      "reading_progress": {
        "last_percent": 42,
        "max_percent": 55,
        "revision": 3,
        "post_version": 1,
        "completed": false,
        "last_read_at": "2026-11-22T12:00:00Z"
      },
      "id": "post_2048",
      "numeric_id": 2048,
      "title": "IGNG Bento 2.0",
      "excerpt": "Summary excerpt",
      "summary": "Summary text",
      "format": "markdown",
      "tags": ["swift", "bento"],
      "views": 1280,
      "like_count": 86,
      "comment_count": 14,
      "hot_score": 420,
      "status": 0,
      "ban_status": 0,
      "visibility": "public",
      "lifecycle": "published",
      "restriction": "none",
      "author": {
        "id": "usr_1024",
        "numeric_id": 1024,
        "username": "tester",
        "nickname": "Tester",
        "avatar_url": "https://www.igng.net/api/v1/media/med_abc/content",
        "bio": "bio",
        "is_following": true
      },
      "category": {
        "id": "cat_1",
        "numeric_id": 1,
        "name": "Tech",
        "slug": "tech",
        "description": "Engineering"
      },
      "series": {
        "id": "ser_7",
        "numeric_id": 7,
        "name": "Series A",
        "slug": "series-a",
        "current_index": 0,
        "total_chapters": 2,
        "next_post": {
          "id": "post_2049",
          "numeric_id": 2049,
          "title": "Chapter 2",
          "order": 2
        },
        "chapters": []
      },
      "content": "# Hello",
      "word_count": 420,
      "reading_minutes": 2,
      "restricted_warning": false,
      "collaborators": [],
      "viewer_state": {
        "is_liked": true,
        "is_favorited": true,
        "is_following_author": true,
        "is_owner": true,
        "can_edit": true,
        "can_manage": true
      },
      "media_urls": {
        "abc123": "https://www.igng.net/api/v1/media/med_abc123/content?post_id=post_2048"
      },
      "media_meta": {
        "abc123": {
          "width": 1600,
          "height": 900,
          "mime_type": "image/webp"
        }
      }
    }
    """
    let dto = try IgngJSON.makeDecoder().decode(BBSPostDetailDTO.self, from: Data(json.utf8))
    #expect(dto.id == "post_2048")
    #expect(dto.numericId == 2048)
    #expect(dto.likeCount == 86)
    #expect(dto.viewerState.isLiked)
    #expect(dto.viewerState.isFavorited)
    #expect(dto.readingState?.epoch == 2)
    #expect(dto.readingProgress?.percent == 42)
    #expect(dto.series?.nextPost?.id == "post_2049")
    #expect(dto.mediaMeta["abc123"]?.width == 1600)
}

@Test func bbsPaginationHasMoreCalculation() {
    let more = BBSPaginationDTO(page: 1, pageSize: 20, total: 45, totalPages: 3)
    #expect(more.hasMore)
    let end = BBSPaginationDTO(page: 3, pageSize: 20, total: 45, totalPages: 3)
    #expect(!end.hasMore)
}

@Test func bbsErrorMapperMapsDomainCodes() {
    #expect(BBSErrorMapper.map(status: 404, code: "bbs.post_not_found", serverMessage: "") == "文章不存在或已删除")
    #expect(BBSErrorMapper.map(status: 409, code: "bbs.report_duplicate", serverMessage: "") == "你已举报过这条内容，请等待处理")
    #expect(BBSErrorMapper.map(status: 429, code: "bbs.daily_limit_exceeded", serverMessage: "已达上限") == "已达上限")
    #expect(BBSErrorMapper.map(status: 400, code: "unknown.code", serverMessage: "Server error") == "Server error")
}

@Test func bbsMediaResolverRewritesPlaceholders() {
    let input = "Look:\n![cover](igng://media/abc123)\n![other](igng://media/xyz789)"
    let resolved = BBSMediaResolver.resolveMarkdown(
        input,
        mediaUrls: ["abc123": "https://www.igng.net/api/v1/media/med_abc123/content?post_id=p1"],
        endpoints: .production
    )
    #expect(resolved.contains("https://www.igng.net/api/v1/media/med_abc123/content?post_id=p1"))
    #expect(resolved.contains("about:blank#unavailable"))
    #expect(!resolved.contains("med_xyz789/content"))
    #expect(!resolved.contains("igng://media/"))
}

@Test func bbsReadingCacheMergesSameDayReadsAndSeparatesRemovals() {
    var cache = BBSReadingCache(epoch: 1)
    let op1 = BBSReadingOp(
        action: "read",
        opId: "op1",
        postId: "post_1",
        revision: 1,
        postVersion: 1,
        readAt: "2026-12-26T01:00:00Z",
        percent: 30,
        maxPercent: 30,
        seconds: 40,
        completed: false,
        visit: true
    )
    let op2 = BBSReadingOp(
        action: "read",
        opId: "op2",
        postId: "post_1",
        revision: 1,
        postVersion: 1,
        readAt: "2026-12-26T01:05:00Z",
        percent: 80,
        maxPercent: 80,
        seconds: 50,
        completed: true,
        visit: false
    )
    cache = cache.enqueue(BBSPendingRead(epoch: 1, op: op1))
    cache = cache.enqueue(BBSPendingRead(epoch: 1, op: op2))
    #expect(cache.queue.count == 1)
    #expect(cache.queue[0].op.seconds == 90)
    #expect(cache.queue[0].op.maxPercent == 80)
    #expect(cache.queue[0].op.completed)
    #expect(cache.queue[0].op.visit)

    // Privacy removals must be isolated in their own batch
    let rem = BBSReadingOp(action: "remove", opId: "op3", postId: "post_2", revision: 1)
    cache = cache.enqueue(BBSPendingRead(epoch: 1, op: rem))
    let batch = cache.nextBatch()
    #expect(batch.count == 1)
    #expect(batch[0].op.action == "remove")
    #expect(batch[0].op.postId == "post_2")
}

@MainActor
@Test func bbsDraftStorePersistsAndDeletesDrafts() {
    let suite = "net.igng.bbs.tests.\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: suite)!
    defer { defaults.removePersistentDomain(forName: suite) }

    let store = BBSDraftStore(userID: 1, defaults: defaults)
    let draft = BBSLocalDraft(id: "d1", title: "Draft Title", content: "Body", tags: ["swift"])
    store.save(draft)
    #expect(store.drafts.count == 1)

    #expect(BBSDraftStore(userID: 2, defaults: defaults).drafts.isEmpty)
    #expect(BBSDraftStore(userID: nil, defaults: defaults).drafts.isEmpty)
    let reloaded = BBSDraftStore(userID: 1, defaults: defaults)
    #expect(reloaded.draft(id: "d1")?.title == "Draft Title")
    #expect(reloaded.draft(id: "d1")?.tags == ["swift"])

    reloaded.delete(id: "d1")
    #expect(reloaded.drafts.isEmpty)
}

@Test func bbsCoverAndCreatorPreviewKeepTheGatewayContext() throws {
    let cover = "https://www.igng.net/api/v1/media/med_abc/content?post_id=post_2&version=7"
    let summary = try JSONDecoder().decode(BBSPostSummaryDTO.self,
        from: Data(#"{"id":"post_2","cover_url":"\#(cover)"}"#.utf8))
    #expect(summary.coverUrl == cover)
    #expect(summary.coverMediaId == nil)
    let personal = "https://www.igng.net/api/v1/media/med_abc/content?access_generation=4"
    let upload = try JSONDecoder().decode(BBSCreatorMediaFileDTO.self, from: Data(
        #"{"id":"med_abc","raw_id":"abc","url":"\#(personal)","author_limited":true,"visibility":"PRIVATE","access_state":"WARNING","warning_challenge":"fixture-warning"}"#.utf8))
    let metadata = BBSMediaMetaDTO(upload: upload)
    #expect(metadata.display == "WARN_IMAGE")
    #expect(metadata.warningChallenge == "fixture-warning")
    let source = "![](/api/media/files/abc/content)"
    #expect(BBSMediaResolver.resolveMarkdown(source, mediaUrls: ["abc": upload.url], endpoints: IgngEndpoints()) == "![](\(personal))")
}

@Test func creatorDraftPreservesItsAudienceAndWarningSeparatelyFromPublishedContent() throws {
    let value = try JSONDecoder().decode(BBSCreatorPostDetailDTO.self, from: Data(
        #"{"visibility":"public","author_limited":false,"draft":{"visibility":"private","author_limited":true}}"#.utf8))
    #expect(value.draftVisibility == "private")
    #expect(value.draftAuthorLimited)
}
