import CoreGraphics
import Foundation
import IGNGCore
import Testing
@testable import IGNGMC

// MARK: - Mock URLProtocol for Anonymous Fallback & Repository Tests

private final class McMockURLProtocol: URLProtocol, @unchecked Sendable {
    typealias Handler = @Sendable (URLRequest) throws -> (HTTPURLResponse, Data)
    private static let lock = NSLock()
    nonisolated(unsafe) private static var handlers: [String: Handler] = [:]

    static func register(id: String, handler: @escaping Handler) {
        lock.withLock { handlers[id] = handler }
    }

    static func unregister(id: String) {
        lock.withLock { _ = handlers.removeValue(forKey: id) }
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let headerID = request.value(forHTTPHeaderField: "X-Mock-ID") ?? ""
        let handler = Self.lock.withLock { Self.handlers[headerID] }
        guard let handler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        do {
            let (response, data) = try handler(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

private func makeMockSessionConfig(mockID: String) -> URLSessionConfiguration {
    let config = URLSessionConfiguration.ephemeral
    config.protocolClasses = [McMockURLProtocol.self]
    config.httpAdditionalHeaders = ["X-Mock-ID": mockID]
    return config
}

private final class AuthHeaderSpy: @unchecked Sendable {
    private let lock = NSLock()
    private var headers: [String?] = []
    func append(_ authHeader: String?) { lock.withLock { headers.append(authHeader) } }
    func all() -> [String?] { lock.withLock { headers } }
}

// MARK: - DTO Decoding Tests (Client API v1 Schemas)

@Test func decodeBootstrapAndServersV1() throws {
    let bootstrapJSON = """
    {
      "api_version": "1.21",
      "contract_version": "1.21.0",
      "features": {
        "login_history": { "available": true, "reason": null },
        "penalty_history": { "available": true, "reason": null },
        "mc_account_bind_web_only": true,
        "wiki_default_kb": "IGNGmc"
      },
      "viewer": {
        "authenticated": true,
        "user": { "id": "usr_1024", "numeric_id": 1024, "username": "alice", "nickname": "Alice" },
        "admin_role": "SUPERADMIN",
        "is_mc_admin": true,
        "is_elevated_admin": true,
        "bound_mc_accounts": [
          { "account_id": "mca_128", "username": "Alice_CN", "verified": true, "is_public": true }
        ]
      }
    }
    """
    let boot = try IgngJSON.makeDecoder().decode(McBootstrapResponse.self, from: Data(bootstrapJSON.utf8))
    #expect(boot.viewer.authenticated)
    #expect(boot.viewer.resolvedAdminRole == .superAdmin)
    #expect(boot.viewer.isElevatedAdmin)
    #expect(boot.viewer.boundMcAccounts.first?.username == "Alice_CN")

    let serversJSON = """
    {
      "families": [
        {
          "slug": "survival",
          "name": "IGNG 生存服",
          "theme_key": "clear",
          "sort_order": 1,
          "primary_season": {
            "slug": "s6",
            "family_slug": "survival",
            "label": "第六周目",
            "state": "live",
            "is_primary": true,
            "map_mode": "conflux",
            "has_map": true,
            "server_id": "srv_3",
            "numeric_server_id": 3,
            "address": "mc.igng.net",
            "version": "1.21.4",
            "plugins": ["CoreProtect", { "label": "Residence", "href": "https://wiki.igng.net" }],
            "worlds": [["主世界", "world"], { "label": "下界", "world": "world_nether" }]
          }
        }
      ],
      "servers": [
        { "server_id": "srv_3", "numeric_id": 3, "server_name": "生存服 S6", "slug": "s6", "family_slug": "survival" }
      ]
    }
    """
    let home = try IgngJSON.makeDecoder().decode(McHomeServersResponse.self, from: Data(serversJSON.utf8))
    #expect(home.families.count == 1)
    let season = try #require(home.families.first?.primarySeason)
    #expect(season.serverID == 3)
    #expect(season.hasViewableMap)
    #expect(season.plugins.map(\.displayTitle) == ["CoreProtect", "Residence"])
    #expect(season.worlds.map(\.world) == ["world", "world_nether"])
}

@Test func decodeStatusHistoryChatWikiTicketsV1() throws {
    let statusJSON = """
    {
      "generated_at": "2026-11-22T12:00:00Z",
      "servers": [
        {
          "id": "srv_3",
          "numeric_id": 3,
          "name": "生存服 S6",
          "status": "online",
          "online": true,
          "online_players": 18,
          "max_players": 100,
          "tps": 19.95,
          "ping_ms": 24.5
        }
      ]
    }
    """
    let status = try IgngJSON.makeDecoder().decode(McPublicStatusResponse.self, from: Data(statusJSON.utf8))
    #expect(status.servers.first?.id == 3)
    #expect(status.servers.first?.tps == 19.95)

    let historyJSON = """
    {
      "bucket_minutes": 10,
      "servers": {
        "srv_3": {
          "server_id": "srv_3",
          "numeric_server_id": 3,
          "latencies": [{ "timestamp_at": "2026-11-22T11:50:00Z", "avg_latency_ms": 22.0, "packet_loss_pct": 0.0 }],
          "performance": [{ "recorded_at": "2026-11-22T11:50:00Z", "avg_tps": 19.9, "avg_mspt": 15.1, "online_players": 16 }],
          "status_grid": [{ "bucket_at": "2026-11-22T11:50:00Z", "status": "good" }]
        }
      }
    }
    """
    let history = try IgngJSON.makeDecoder().decode(McPublicStatusHistoryResponse.self, from: Data(historyJSON.utf8))
    #expect(history.series(for: 3)?.performance.first?.avgTps == 19.9)

    let ticketJSON = """
    {
      "id": "tk_2048",
      "title": "误封申诉",
      "ticket_type": "appeal",
      "ticket_status": "open",
      "server_scope": "specific",
      "server_id": "srv_3",
      "server_name": "生存服",
      "can_reply": true,
      "can_edit": true,
      "etag": "\\"tk-2048-977a98f2\\"",
      "messages": [
        { "id": "msg_9012", "author_type": "user", "kind": "initial", "content": "请帮忙核实", "attachments": [] }
      ]
    }
    """
    let ticket = try IgngJSON.makeDecoder().decode(McTicketDetailDTO.self, from: Data(ticketJSON.utf8))
    #expect(ticket.id == 2048)
    #expect(ticket.typeLabel == "申诉")
    #expect(ticket.statusLabel == "处理中")
    #expect(ticket.messages.first?.isInitial == true)

    let wikiCatalogJSON = """
    {
      "schema_version": 1,
      "knowledge_base": {
        "id": 1,
        "slug": "IGNGmc",
        "name": "IGNG Minecraft 百科",
        "root_page": { "id": 10, "slug": "", "title": "欢迎来到 IGNG", "current_version": 3 }
      },
      "nodes": [
        {
          "id": 2,
          "node_type": "page",
          "title": "新手入门",
          "page": { "id": 11, "slug": "getting-started", "title": "新手入门", "current_version": 2 }
        }
      ]
    }
    """
    let catalog = try IgngJSON.makeDecoder().decode(McWikiCatalogResponse.self, from: Data(wikiCatalogJSON.utf8))
    #expect(catalog.pages.map(\.id) == [10, 11])
}

// MARK: - Chart Math & Map Viewport Math Tests

@Test func chartDomainAndDragIndexClamping() {
    let domain = McChartMath.computeDomain(values: [18.5, 19.8, 20.0], referenceValue: 20.0, fixedMin: 0, fixedMax: 20.5)
    #expect(domain.minY == 0)
    #expect(domain.maxY == 20.5)
    #expect(domain.normalizedY(for: 20.5) == 0)
    #expect(domain.normalizedY(for: 0) == 1)

    let flatDomain = McChartMath.computeDomain(values: [25.0, 25.0])
    #expect(flatDomain.maxY > flatDomain.minY)

    #expect(McChartMath.selectedIndex(locationX: -50, width: 300, count: 12) == 0)
    #expect(McChartMath.selectedIndex(locationX: 999, width: 300, count: 12) == 11)
    #expect(McChartMath.selectedIndex(locationX: 150, width: 300, count: 11) == 5)
    #expect(McChartMath.selectedIndex(locationX: 100, width: 0, count: 5) == nil)
}

@Test func worldMapClampingAndFocalZoom() {
    let viewport = CGSize(width: 400, height: 400)
    #expect(McMapViewportMath.clampedOffset(CGSize(width: 500, height: -500), scale: 1.0, viewportSize: viewport) == .zero)

    let clampedAt2x = McMapViewportMath.clampedOffset(CGSize(width: 500, height: -500), scale: 2.0, viewportSize: viewport)
    #expect(clampedAt2x.width == 200)
    #expect(clampedAt2x.height == -200)

    // Zooming at the right edge should keep right edge anchored by shifting offset leftwards (clamped)
    let zoomed = McMapViewportMath.anchoredZoom(
        currentZoom: 1.0,
        currentOffset: .zero,
        pinchScale: 2.0,
        anchor: CGPoint(x: 300, y: 200),
        viewportSize: viewport
    )
    #expect(zoomed.zoom == 2.0)
    #expect(zoomed.offset.width < 0)
    #expect(zoomed.offset.height == 0)
}

// MARK: - Anonymous Fallback Logic Test

@Test func publicGetFallsBackToAnonymousOn401() async throws {
    let mockID = "mc-anon-fallback-\(UUID().uuidString)"
    let spy = AuthHeaderSpy()
    McMockURLProtocol.register(id: mockID) { request in
        let auth = request.value(forHTTPHeaderField: "Authorization")
        spy.append(auth)
        let url = try #require(request.url)
        if auth != nil {
            let errJSON = #"{"error":{"code":"auth.token_invalid","message":"expired"}}"#
            let resp = HTTPURLResponse(url: url, statusCode: 401, httpVersion: nil, headerFields: nil)!
            return (resp, Data(errJSON.utf8))
        }
        let okJSON = #"{"generated_at":"2026-11-22T12:00:00Z","servers":[]}"#
        let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (resp, Data(okJSON.utf8))
    }
    defer { McMockURLProtocol.unregister(id: mockID) }

    let testTokenValue = "tok_1"
    let config = IgngClientConfig(clientID: "igng_mc_ios", clientVersion: "3.27.0", userAgent: "IGNGMC/3.27.0")
    let sessionConfig = makeMockSessionConfig(mockID: mockID)
    let refresher = SingleFlightTokenRefresher(
        currentTokenProvider: { testTokenValue },
        isTokenInvalidated: { _ in false },
        sessionProvider: { RequestSession(generation: 1, accessToken: testTokenValue) },
        refreshBlock: { _ in .invalidated }
    )
    let http = IgngHttpClient(
        config: config,
        deviceIDProvider: { "dev_test" },
        tokenProvider: { testTokenValue },
        tokenRefresher: refresher,
        apiSessionConfiguration: sessionConfig,
        mediaSessionConfiguration: sessionConfig
    )
    let statusRepo = McStatusRepository(http: http, swrCache: IgngSwrCache(diskCache: nil))
    let resp = try await statusRepo.fetchPublicStatus(force: true)
    #expect(resp.servers.isEmpty)
    #expect(spy.all() == ["Bearer \(testTokenValue)", nil])
}

// MARK: - Draft & Wiki Local Persistence Tests

@Test func ticketDraftAndWikiProgressPersistence() {
    let suiteName = "mc-test-\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: suiteName)!
    defer { defaults.removePersistentDomain(forName: suiteName) }

    let store = McLocalStore(userID: 1, defaults: defaults)
    #expect(store.readTicketDraft() == nil)

    let draft = McTicketDraft(title: "领地权限异常", content: "无法添加成员", type: "feedback", serverScope: "specific", serverID: "srv_3", targets: ["Steve"])
    store.saveTicketDraft(draft)
    #expect(store.readTicketDraft() == draft)
    #expect(McLocalStore(userID: 2, defaults: defaults).readTicketDraft() == nil)
    #expect(McLocalStore(userID: nil, defaults: defaults).readTicketDraft() == nil)
    #expect(McLocalStore(userID: 1, defaults: defaults).readTicketDraft() == draft)
    var newer = draft
    newer.targets.append("Alex")
    newer.revision = UUID()
    store.saveTicketDraft(newer)
    #expect(!store.clearTicketDraft(ifMatching: draft))
    #expect(store.readTicketDraft() == newer)
    #expect(store.clearTicketDraft(ifMatching: newer))
    #expect(store.readTicketDraft() == nil)

    store.saveWikiProgress(pageID: 11, ratio: 0.75)
    #expect(store.wikiProgressMap()[11]?.progressPercent == 75)
    #expect(store.toggleWikiBookmark(11) == [11])
    #expect(store.toggleWikiBookmark(11).isEmpty)
}

@Test func errorMapperAndFormatters() {
    let err = ApiError(statusCode: 401, errorCode: "mc.credential_invalid", serverMessage: "invalid")
    #expect(McErrorMapper.message(for: err).contains("原游戏密码"))
    #expect(McFormatters.playTime(seconds: 3660) == "1小时 1分")
    #expect(McFormatters.coordinates(x: 10.2, y: 64.0, z: -25.7) == "10, 64, -26")
}

@Test func ticketAuthoritySelectsDetailAndActions() async throws {
    let mockID = UUID().uuidString
    let paths = AuthHeaderSpy()
    let auth = AuthHeaderSpy()
    McMockURLProtocol.register(id: mockID) { request in
        let url = try #require(request.url)
        if url.path.hasSuffix("/messages") {
            var data = request.httpBody ?? Data()
            if let stream = request.httpBodyStream {
                stream.open()
                defer { stream.close() }
                var buffer = [UInt8](repeating: 0, count: 512)
                while stream.hasBytesAvailable {
                    let count = stream.read(&buffer, maxLength: buffer.count)
                    guard count > 0 else { break }
                    data.append(contentsOf: buffer.prefix(count))
                }
            }
            let json = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
            #expect(json["attachment_ids"] as? [String] == ["med_1"])
            #expect(json["content"] as? String == "ok")
        }
        paths.append(url.path)
        auth.append(request.value(forHTTPHeaderField: "Authorization"))
        return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!,
                Data(#"{"id":"tk_42","can_reply":true,"can_edit":true}"#.utf8))
    }
    defer { McMockURLProtocol.unregister(id: mockID) }

    let contexts: [McTicketContext] = [.hall, .personal, .admin]
    #expect(Set(contexts.map { McCacheKeys.ticketDetail(42, context: $0) }).count == 3)
    #expect(contexts.map(\.canRespond) == [false, true, true])
    #expect(contexts.map(\.supportsAttachments) == [false, true, true])
    let cache = IgngSwrCache(diskCache: nil)
    for context in contexts {
        let http = IgngHttpClient(
            config: IgngClientConfig(clientID: "igng_mc_ios", clientVersion: "3.27.0", userAgent: "IGNGMC/3.27.0"),
            deviceIDProvider: { "dev_test" },
            tokenProvider: { context == .hall ? nil : "test" },
            apiSessionConfiguration: makeMockSessionConfig(mockID: mockID)
        )
        let personal = McTicketRepository(http: http, swrCache: cache, store: McLocalStore(userID: nil))
        let operations = McTicketOperations(
            id: 42, context: context, explore: McExploreRepository(http: http, swrCache: cache),
            personal: personal, admin: McAdminRepository(http: http, swrCache: cache)
        )
        let ticket = try await operations.detail()
        #expect(ticket.id == 42)
        if context == .hall {
            await #expect(throws: McTicketOperations.ActionError.readOnly) {
                try await operations.reply("blocked", attachments: [])
            }
            await #expect(throws: McTicketOperations.ActionError.readOnly) {
                try await operations.setClosed(true)
            }
        } else {
            try await operations.reply("ok", attachments: ["med_1"])
            _ = try await operations.setClosed(true)
            _ = try await operations.setClosed(false)
        }
    }
    let expected = ["/api/v1/mc/hall/tickets/tk_42"] + ["/api/v1/tickets", "/api/v1/mc/admin/tickets"].flatMap { base in
        ["", "/messages", "/close", "/reopen"].map { "\(base)/tk_42\($0)" }
    }
    #expect(paths.all() == expected)
    #expect(auth.all() == [nil] + Array(repeating: "Bearer test", count: 8))
}

@Test func ticketSelectionRetainedUntilMatchingUploadFinishes() throws {
    var upload = McTicketUpload<String>()
    #expect(upload.canSubmit)
    upload.select("photo")
    let first = try #require(upload.attempt)
    #expect(!upload.canSubmit)
    upload.fail(first, message: "cancelled")
    #expect(upload.error == "cancelled")
    #expect(upload.item == "photo")
    #expect(!upload.canSubmit)
    upload.select("photo")
    let retry = try #require(upload.attempt)
    #expect(first != retry)
    let stale = upload.finish(first)
    #expect(!stale)
    #expect(!upload.canSubmit)
    let completed = upload.finish(retry)
    #expect(completed)
    #expect(upload.canSubmit)
    upload.select("photo")
    #expect(upload.attempt != retry)
    #expect(!upload.canSubmit)
}

@Test func chatRefreshPreservesOlderCursorAndQualifiedSenders() throws {
    func decode(_ value: String) throws -> McChatLogsResponse {
        try IgngJSON.makeDecoder().decode(McChatLogsResponse.self, from: Data(value.utf8))
    }
    let first = try decode("""
        {"messages":[{"id":"b","source":"qq","platform":"qq","sender_id":"10001"}],
         "has_more":true,"sender_profiles":{"qq:10001":{"igng_id":1024},"wechat:10001":{"igng_id":2048}}}
        """)
    let old = try decode("""
        {"messages":[{"id":"a","source":"server","sender_name":"Alice_CN"}],
         "has_more":false,"sender_profiles":{"player:alice_cn":{"igng_id":123}}}
        """)
    let refreshed = try decode("""
        {"messages":[{"id":"b","source":"qq","platform":"qq","sender_id":"10001","is_recalled":true},
                     {"id":"c","platform":"wechat","sender_id":"10001"}],"has_more":true}
        """)
    var history = McChatHistory()
    history.merge(first, older: false)
    history.merge(old, older: true)
    history.merge(refreshed, older: false)
    #expect(history.messages.map(\.id) == ["a", "b", "c"])
    #expect(!history.hasMore)
    #expect(history.messages[1].isRecalled)
    #expect(history.messages.map { $0.profile(in: history.profiles)?.igngID } == [123, 1024, 2048])
}

@Test func fittedMapClampsPortraitLandscapeAndPanorama() {
    let offset = CGSize(width: 4000, height: 4000)
    let square = CGSize(width: 100, height: 100)
    let portrait = CGSize(width: 400, height: 800)
    let landscape = CGSize(width: 800, height: 400)
    #expect(McMapViewportMath.clampedOffset(offset, scale: 6, viewportSize: portrait, imageSize: square) == CGSize(width: 1000, height: 800))
    #expect(McMapViewportMath.clampedOffset(offset, scale: 6, viewportSize: landscape, imageSize: square) == CGSize(width: 800, height: 1000))
    #expect(McMapViewportMath.clampedOffset(offset, scale: 6, viewportSize: portrait, imageSize: CGSize(width: 1000, height: 100)).height == 0)
}

@Test func statusIndexRejectsMissingAndResolvesDuplicateIDs() throws {
    let json = #"{"servers":[{},{},{"id":"srv_3"},{"numeric_id":3,"name":"latest"}]}"#
    let status = try IgngJSON.makeDecoder().decode(McPublicStatusResponse.self, from: Data(json.utf8))
    #expect(status.byServerID.count == 1)
    #expect(status.byServerID[3]?.name == "latest")
}

@Test func companionTabsMatchAndroidAndRestorePreviousSelection() throws {
    func tabs(_ count: Int) throws -> [McCompanionTarget] {
        let seasons = (1...count).map { #"{"slug":"s\#($0)","label":"第\#($0)周目"}"# }.joined(separator: ",")
        let json = #"""
        {"families":[
          {"slug":"archive","kind":"archive","primary_season":{"slug":"lobby"}},
          {"slug":"old","primary_season":{"slug":"past","state":"retired"}},
          {"slug":"clear","name":"IGNG 纯净服","alive_seasons":[\#(seasons)]}
        ]}
        """#
        let response = try IgngJSON.makeDecoder().decode(McHomeServersResponse.self, from: Data(json.utf8))
        return McCompanionTarget.tabs(for: response.families)
    }
    let flat = try tabs(6)
    #expect(flat.count == 7)
    #expect(flat.first?.label == "纯净 · 1周目")
    #expect(flat.last?.label == "档案馆")
    #expect(McCompanionTarget.resolve(flat, selection: "srv:clear:s2")?.id == "clear:s2")
    #expect(McCompanionTarget.resolve(flat, selection: "archive_hub")?.id == "archive")
    let grouped = try tabs(7)
    #expect(grouped.map(\.id) == ["clear", "archive"])
    #expect(McCompanionTarget.resolve(grouped, selection: "clear:s3")?.id == "clear")
    #expect(McCompanionTarget.resolve(flat, selection: "clear")?.id == "clear:s1")
    #expect(McCompanionTarget.tabs(for: []).isEmpty)
}

@Test func chatDayFollowsLocalMidnightsAcrossDaylightSaving() throws {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = try #require(TimeZone(identifier: "America/New_York"))
    let date = try #require(calendar.date(from: DateComponents(year: 2026, month: 3, day: 8)))
    let range = try #require(McChatRepository.dayRange(date, calendar: calendar))
    #expect(range.start == "2026-03-08T05:00:00Z")
    #expect(range.end == "2026-03-09T03:59:59.999Z")
}

#if os(iOS)
import SwiftUI
import UIKit

@Test @MainActor func adminConsoleRendersAcrossPermissionChanges() async throws {
    let session = IgngSessionManager(
        configuration: .init(clientID: "test", scheme: "example"),
        sessionStore: KeychainSessionStore(backing: InMemorySessionBacking())
    )
    let services = McServices(session: session)
    let root = BentoRoot(session: session) {
        NavigationStack { McAdminConsoleView(services: services) }
    }
    let host = UIHostingController(rootView: root)
    for role in ["TECHADMIN", "ADMIN", ""] {
        let mockID = UUID().uuidString
        McMockURLProtocol.register(id: mockID) { request in
            let url = try #require(request.url)
            #expect(url.path == "/api/v1/mc/bootstrap")
            let viewer = #"{"viewer":{"authenticated":true,"admin_role":"\#(role)"}}"#
            return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!,
                    Data(viewer.utf8))
        }
        defer { McMockURLProtocol.unregister(id: mockID) }
        let http = IgngHttpClient(
            config: IgngClientConfig(clientID: "igng_mc_ios", clientVersion: "3.28.0", userAgent: "IGNGMC"),
            deviceIDProvider: { "dev_test" },
            tokenProvider: { nil },
            apiSessionConfiguration: makeMockSessionConfig(mockID: mockID)
        )
        await services.bootstrapStore.refresh(http: http)
        #expect(services.bootstrapStore.isMcAdmin == !role.isEmpty)
        #expect(services.bootstrapStore.isElevatedAdmin == (role == "TECHADMIN"))
        for width: CGFloat in [390, 1024] {
            let size = host.sizeThatFits(in: CGSize(width: width, height: 844))
            #expect(size.width > 0 && size.height > 0)
        }
    }
}
#endif

@Test func usageDistinguishesUnavailableFromZeroAndIgnoresLegacyModes() throws {
    let json = #"""
        {"usage":{"session":{"ok":true,"jobs":0,"unknown_attempts":2},"total":{"ok":false}},
         "codex":{"state":"ok","windows":{
            "five_hour":{"state":"ok","window":{"remaining_percent":80,"reset_at":"2026-12-01T17:00:00Z"}},
            "weekly":{"state":"unavailable","reason":"window_missing"}}}}
        """#
    let usage = try IgngJSON.makeDecoder().decode(McChatUsageResponse.self, from: Data(json.utf8))
    #expect(usage.usage.session?.summary.contains("另有 2 次请求") == true)
    #expect(usage.usage.total?.summary.contains("不可用") == true)
    #expect(usage.codex?.windows.fiveHour.summary == "剩余 80%（重置 12-02 01:00）")
    #expect(usage.codex?.windows.weekly.summary.contains("未提供该窗口") == true)
    let status = try IgngJSON.makeDecoder().decode(
        McChatYunyingStatusDTO.self, from: Data(#"{"summary_label":"旧模式","paused":true,"xingqing_mode":true}"#.utf8)
    )
    #expect(status.headline(fallback: nil) == "已暂停")
}

@Test func chatPaginationRetainsActiveMobileFilters() async throws {
    let mockID = UUID().uuidString
    McMockURLProtocol.register(id: mockID) { request in
        let url = try #require(request.url)
        #expect(url.path == "/api/v1/chat/messages")
        let items = try #require(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        func value(_ name: String) -> String? { items.first { $0.name == name }?.value }
        #expect(value("source") == "qq")
        #expect(value("group_id") == "42")
        #expect(value("sender_id") == "alice")
        #expect(value("before_id") == "qq-10")
        #expect(value("at_all") == "true")
        #expect(value("kind") == "media")
        #expect(value("start")?.hasSuffix("Z") == true)
        #expect(value("end")?.hasSuffix(".999Z") == true)
        return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!, Data("{}".utf8))
    }
    defer { McMockURLProtocol.unregister(id: mockID) }
    let http = IgngHttpClient(
        config: IgngClientConfig(clientID: "igng_mc_ios", clientVersion: "3.28.0", userAgent: "IGNGMC"),
        deviceIDProvider: { "dev_test" }, tokenProvider: { nil },
        apiSessionConfiguration: makeMockSessionConfig(mockID: mockID)
    )
    let chat = McChatRepository(http: http, swrCache: IgngSwrCache(diskCache: nil))
    _ = try await chat.fetchMessages(source: "qq", groupID: "42", senderID: " alice ", atAll: true,
                                     kind: "media", beforeID: "qq-10", day: Date())
}
