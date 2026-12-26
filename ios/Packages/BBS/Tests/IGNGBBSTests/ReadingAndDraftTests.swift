import Foundation
import IGNGCore
import Testing
@testable import IGNGBBS

@Test func optionalAuthFallbackAndLogoutCannotChangeGuestHistory() async {
    let suite = UUID().uuidString
    defer { UserDefaults(suiteName: suite)?.removePersistentDomain(forName: suite) }
    let http = IgngHttpClient(
        config: .init(clientID: "test", clientVersion: "test", userAgent: "test"),
        deviceIDProvider: { "test" }, tokenProvider: { nil }
    )
    let store = BBSReadingSyncStore(http: http, defaults: UserDefaults(suiteName: suite)!)
    func entry(_ id: String) -> BBSLocalReadingEntry {
        .init(postId: id, title: id, authorName: "test")
    }
    let owner = BBSReadingStateDTO(accountId: "usr_1", epoch: 1)
    await store.record(userID: nil, state: nil, entry: entry("guest"), seconds: 1, visit: true)
    await store.record(userID: 1, state: owner, entry: entry("private"), seconds: 1, visit: true)
    await store.record(userID: 1, state: nil, entry: entry("fallback"), seconds: 1, visit: true)
    await store.record(userID: 2, state: owner, entry: entry("mismatch"), seconds: 1, visit: true)
    await store.record(userID: nil, state: owner, entry: entry("logout"), seconds: 1, visit: true)
    let guest = await store.loadCache(userID: nil)
    let account = await store.loadCache(userID: 1)
    #expect(guest.entries.map(\.title) == ["guest"])
    #expect(guest.queue.isEmpty)
    #expect(account.entries.map(\.title) == ["private"])
    #expect(account.queue.map(\.op.postId) == ["private"])
    #expect(await store.loadCache(userID: 2).entries.isEmpty)
    #expect(await store.control(userID: 1, action: "clear") == false)
    #expect(await store.loadCache(userID: 1) == account)
}

private actor DelayedHistory: BBSHistoryTransport {
    let started: AsyncStream<Void>.Continuation
    private var page: CheckedContinuation<BBSReadingPageDTO, Never>?

    init(started: AsyncStream<Void>.Continuation) { self.started = started }

    func history(status: String, query: String, cursor: String?) async throws -> BBSReadingPageDTO {
        await withCheckedContinuation {
            page = $0
            started.yield()
        }
    }

    func complete() throws {
        let json = #"{"account_id":"usr_1","epoch":1,"items":[{"post":{"id":"old","title":"old"}}]}"#
        page?.resume(returning: try JSONDecoder().decode(BBSReadingPageDTO.self, from: Data(json.utf8)))
    }

    func syncHistory(_ batch: BBSReadingBatch) async throws -> BBSReadingReceiptDTO {
        .init(epoch: batch.items.first?.action == "clear" ? 2 : batch.epoch,
              items: batch.items.map { .init(opId: $0.opId, status: "saved") })
    }
}

@Test func clearDiscardsOlderSuspendedPage() async throws {
    let suite = UUID().uuidString
    defer { UserDefaults(suiteName: suite)?.removePersistentDomain(forName: suite) }
    let signal = AsyncStream<Void>.makeStream()
    let service = DelayedHistory(started: signal.continuation)
    let store = BBSReadingSyncStore(transport: service, defaults: UserDefaults(suiteName: suite)!)
    await store.record(userID: 1, state: .init(accountId: "usr_1", epoch: 1),
                       entry: .init(postId: "p", title: "p", authorName: "test"), seconds: 3, visit: true)
    async let sync = store.synchronize(userID: 1)
    for await _ in signal.stream { break }
    #expect(await store.control(userID: 1, action: "clear"))
    try await service.complete()
    let result = await sync
    #expect(result.epoch == 2)
    #expect(result.entries.isEmpty)
    #expect(await store.loadCache(userID: 1) == result)
}

@Test func viewBlockRetainsIndependentFollowBlock() throws {
    let incomplete = #"{"user":{"id":"usr_2"},"viewer_state":{"block_view":true}}"#
    #expect(throws: DecodingError.self) {
        try JSONDecoder().decode(BBSBlockState.self, from: Data(incomplete.utf8))
    }
    for follow in [true, false] {
        for view in [true, false] {
            let json = #"{"user":{"id":"usr_2"},"viewer_state":{"block_view":\#(view),"block_follow":\#(follow)}}"#
            let state = try JSONDecoder().decode(BBSBlockState.self, from: Data(json.utf8))
            let rule = state.settingViewBlock(!view)
            #expect((rule == nil) == (view && !follow))
            #expect((rule?.blockFollow ?? false) == follow)
            #expect((rule?.blockView ?? false) == !view)
        }
    }
}

@Test func readingRequiresVisibleDwellAndReachingEnd() throws {
    var visit = BBSReadingVisit()
    let prior = BBSReadingProgressDTO(percent: 42, maxPercent: 60, anchor: "old")
    let frame = CGRect(x: 0, y: 100, width: 350, height: 2000)
    #expect(visit.finish(previous: nil, now: 1) == nil)
    visit.observe(frame: frame, height: 500, active: true, now: 2)
    #expect(visit.finish(previous: prior, now: 2.1) == nil)
    visit.observe(frame: frame, height: 500, active: true, now: 3)
    visit.observe(frame: frame, height: 500, active: false, now: 7)
    let partial = visit.finish(previous: prior, now: 200)
    let resumed = try #require(partial)
    #expect(resumed.percent == 42 && resumed.maxPercent == 60 && resumed.anchor == "old")
    #expect(resumed.seconds == 4 && !resumed.completed)
    visit.observe(frame: frame, height: 500, active: true, now: 201)
    visit.observe(frame: frame.offsetBy(dx: 0, dy: -1650), height: 500, active: true, now: 205)
    let completed = visit.finish(previous: prior, now: 206)
    let end = try #require(completed)
    #expect(end.completed && end.percent == 100 && end.maxPercent == 100)
    #expect(end.anchor == nil)
}

@MainActor
@Test func firstPublicationPatchesSettingsAndRetainsNewerEdits() async throws {
    let suite = UUID().uuidString
    let defaults = UserDefaults(suiteName: suite)!
    defer { defaults.removePersistentDomain(forName: suite) }
    let store = BBSDraftStore(userID: 1, defaults: defaults)
    let draft = BBSLocalDraft(id: "d", title: "article", content: "offline", categoryId: "category",
                              coverMediaId: "cover", commentsEnabled: false)
    store.save(draft)
    let created = try JSONDecoder().decode(BBSCreatorPostDetailDTO.self, from: Data(
        #"{"id":"post","workspace_version":7,"content":"stale"}"#.utf8
    ))
    let patched = try JSONDecoder().decode(BBSCreatorPostDetailDTO.self, from: Data(
        #"{"id":"post","workspace_version":8,"content":"offline","comments_enabled":false,"cover_media_id":"cover"}"#.utf8
    ))
    var calls: [String] = []
    do {
        _ = try await draft.saveRemote(create: { request in
            #expect(request.saveAsDraft)
            calls.append("create")
            return created
        }, update: { id, request in
            calls.append("patch")
            #expect(id == "post" && request.expectedVersion == 7)
            #expect(request.coverMediaId == "cover" && request.commentsEnabled == false)
            throw URLError(.notConnectedToInternet)
        }, linked: { store.link($0, to: draft.id) })
        Issue.record("PATCH failure must stop submission")
    } catch is URLError {}
    let retry = try #require(store.draft(remotePostId: "post"))
    #expect(retry.content == "offline" && retry.expectedVersion == 7)
    _ = try await retry.saveRemote(create: { _ in
        Issue.record("duplicate creation")
        return created
    }, update: { _, request in
        calls.append("retry")
        var newer = retry
        newer.content = "typed during PATCH"
        store.save(newer)
        #expect(request.content == "offline")
        return patched
    }, linked: { store.link($0, to: retry.id) })
    #expect(calls == ["create", "patch", "retry"])
    let submitted = try #require(store.draft(id: retry.id))
    #expect(submitted.content == "typed during PATCH" && submitted.expectedVersion == 8)
    #expect(submitted.editRevision != retry.editRevision)
    var edited = submitted
    edited.commentsEnabled = true
    store.save(edited)
    #expect(!store.deleteSubmitted(submitted))
    let retained = try #require(store.draft(id: edited.id))
    #expect(retained.commentsEnabled)
    #expect(store.deleteSubmitted(retained))
}


@Test func newerEpochInvalidatesPriorHistoryAndPendingReads() async {
    let suite = UUID().uuidString
    defer { UserDefaults(suiteName: suite)?.removePersistentDomain(forName: suite) }
    let signal = AsyncStream<Void>.makeStream()
    let store = BBSReadingSyncStore(transport: DelayedHistory(started: signal.continuation),
                                    defaults: UserDefaults(suiteName: suite)!)
    for epoch in [1, 2, 1] {
        let post = "post_\(epoch)"
        await store.record(userID: 1, state: .init(accountId: "usr_1", epoch: epoch),
                           entry: .init(postId: post, title: post, authorName: "test"), seconds: 2, visit: true)
    }
    let cache = await store.loadCache(userID: 1)
    #expect(cache.entries.map(\.postId) == ["post_2"])
    #expect(cache.queue.map(\.epoch) == [2])
}

@Test func transientLayoutCannotCompleteAnUnreadArticle() throws {
    var visit = BBSReadingVisit()
    visit.observe(frame: CGRect(x: 0, y: 0, width: 350, height: 20), height: 500, active: true, now: 0)
    visit.observe(frame: CGRect(x: 0, y: 0, width: 350, height: 2000), height: 500, active: true, now: 0.1)
    let progress = visit.finish(previous: nil, now: 4)
    #expect(progress?.completed == false)
    #expect(progress?.percent == 0)
}

@MainActor
@Test func staleEditorCannotDropRemoteLinkOrReplaceOfflineContent() async throws {
    let suite = UUID().uuidString
    let defaults = UserDefaults(suiteName: suite)!
    defer { defaults.removePersistentDomain(forName: suite) }
    let store = BBSDraftStore(userID: 1, defaults: defaults)
    var draft = BBSLocalDraft(id: "d", title: "title", content: "offline", categoryId: "c",
                              coverMediaId: "cover", commentsEnabled: false)
    store.save(draft)
    let second = BBSDraftStore(userID: 1, defaults: defaults)
    let remote = try JSONDecoder().decode(BBSCreatorPostDetailDTO.self, from: Data(
        #"{"id":"post","workspace_version":7,"content":"stale"}"#.utf8
    ))
    store.link(remote, to: draft.id)
    draft.content = "edited before link arrived"
    second.save(draft)
    let latest = try #require(store.localForReload(id: draft.id, detail: remote))
    #expect(latest.remotePostId == "post" && latest.expectedVersion == 7)
    #expect(latest.content == draft.content)
    do {
        _ = try await latest.saveRemote(create: { _ in
            Issue.record("duplicate creation")
            return remote
        }, update: { _, _ in remote }, linked: { _ in })
        Issue.record("Ignoring the requested cover and comment setting must stop publication")
    } catch BBSLocalDraft.DraftError.invalidResponse {}
}
