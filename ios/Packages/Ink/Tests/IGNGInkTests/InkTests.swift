import CoreGraphics
import CoreText
import Foundation
import IGNGCore
import Testing
@testable import IGNGInk

// MARK: - Thread-Safe URLProtocol Stub for Ink Repository Tests

private final class InkTestURLProtocol: URLProtocol, @unchecked Sendable {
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
        let testID = request.value(forHTTPHeaderField: "X-Ink-Test-ID") ?? ""
        let handler = Self.lock.withLock { Self.handlers[testID] }
        guard let handler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (response, data) = try handler(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            if !data.isEmpty {
                client?.urlProtocol(self, didLoad: data)
            }
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

private func makeTestHTTPClient(testID: String, authenticated: Bool = false) -> IgngHttpClient {
    let config = URLSessionConfiguration.ephemeral
    config.protocolClasses = [InkTestURLProtocol.self]
    config.httpAdditionalHeaders = ["X-Ink-Test-ID": testID]
    return IgngHttpClient(
        config: IgngClientConfig(
            clientID: InkSiteEndpoints.iosClientID,
            clientVersion: "3.27.0",
            userAgent: "IGNGInkTest/3.27.0 (iOS)"
        ),
        deviceIDProvider: { testID },
        tokenProvider: { authenticated ? testID : nil },
        errorMessageMapper: InkErrorMapper.map,
        apiSessionConfiguration: config,
        mediaSessionConfiguration: config
    )
}

// MARK: - 1. Client API v1 DTO Decoding & Endpoint Tests

@Test
func decodesGoldenV1WorkNovelComicAndLibraryPayloads() throws {
    let decoder = IgngJSON.makeDecoder()

    let workJSON = """
    {
      "id": 101,
      "type": "MANUSCRIPT",
      "visibility": "PUBLIC",
      "is_owner": false,
      "edition_version": 7,
      "revision_id": 7,
      "metadata": {
        "title": "星海残卷",
        "description": "在航道彻底崩塌之后的百年间，一名档案整理员发现了尚未熄灭的灯塔坐标。",
        "cover_id": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "ai_level": "HUMAN",
        "license": "BY-NC-ND",
        "material_repo": "https://github.com/igng-dev/sample-lore",
        "completion": "SERIAL",
        "tags": ["科幻", "群像"],
        "characters": [
          {
            "id": "char_lin",
            "name": "林深",
            "role": "PROTAGONIST",
            "aliases": ["档案员 07"],
            "summary": "守夜档案室的最后一位星图修复师。",
            "illustrations": [{"id": "ill_1", "locked": false, "media_id": "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"}],
            "hidden_entries": [{"id": "hid_1", "locked": false, "body": "幼年曾在旧港灯塔避难。"}, {"id": "hid_2", "locked": true}]
          }
        ]
      },
      "nodes": [
        {"id": "vol_1", "space": "BODY", "kind": "VOLUME", "order": 0, "name": "第一卷"},
        {"id": "ch_001", "space": "BODY", "kind": "CHAPTER", "parent_id": "vol_1", "order": 1, "name": "旧港星图", "chars": 3200},
        {"id": "ch_002", "space": "BODY", "kind": "CHAPTER", "parent_id": "vol_1", "order": 2, "name": "熄灭的信标", "chars": 4800}
      ],
      "reading_sequence": ["ch_001", "ch_002"],
      "author": {"id": 2048, "username": "star_scribe", "nickname": "星海记书人"},
      "rating": {"count": 18, "average": 4.7},
      "stats": {"total_readers": 520, "shelf_count": 132},
      "favorite": true,
      "cursor_seq": 12,
      "reading_epoch": 1,
      "active_locator": {
        "schema": 2,
        "kind": "novel",
        "node_id": "ch_002",
        "block_id": "blk_002",
        "char_offset": 42,
        "block_fraction": 0.35,
        "chapter_progress": 0.45,
        "book_progress": 0.62
      }
    }
    """
    let work = try decoder.decode(InkWorkDetailDTO.self, from: Data(workJSON.utf8))
    #expect(work.id == 101)
    #expect(!work.isGallery)
    #expect(work.title == "星海残卷")
    #expect(work.readableDirectoryNodes().map(\.id) == ["ch_001", "ch_002"])
    #expect(work.metadata.characters.first?.name == "林深")
    #expect(work.activeLocator?.charOffset == 42)
    #expect(InkFormatters.formatRating(work.rating) == "4.7")

    let novelNodeJSON = """
    {
      "edition_version": 7,
      "revision_id": 7,
      "node": {
        "id": "ch_002",
        "space": "BODY",
        "kind": "CHAPTER",
        "parent_id": "vol_1",
        "name": "熄灭的信标",
        "format_version": 2,
        "publication": {"category": "MAIN", "number": "第 2 章"},
        "blocks": [
          {"id": "blk_001", "type": "text", "style": "heading", "level": 2, "runs": [{"text": "一、静默频率"}]},
          {"id": "blk_002", "type": "text", "runs": [{"text": "监测仪已经七年没有响过，直到"}, {"text": "今夜零点", "marks": {"bold": true, "color": "#2563eb"}}, {"text": "。"}]},
          {"id": "blk_div", "type": "divider"}
        ]
      },
      "review": {"level": "PASSED"},
      "units": [{"id": "u_1", "block_id": "blk_001", "weight": 10}, {"id": "u_2", "block_id": "blk_002", "weight": 30}],
      "comment_counts": {"chapter": 8, "blocks": {"blk_002": 5}}
    }
    """
    let novelNode = try decoder.decode(InkNodeDetailDTO.self, from: Data(novelNodeJSON.utf8))
    #expect(novelNode.node.id == "ch_002")
    #expect(novelNode.node.blocks.count == 3)
    #expect(novelNode.node.blocks[1].plainText() == "监测仪已经七年没有响过，直到今夜零点。")
    #expect(novelNode.commentCounts.blocks["blk_002"] == 5)
    #expect(InkFormatters.displayNodeTitle(novelNode.node) == "第 2 章 熄灭的信标")

    let comicNodeJSON = """
    {
      "edition_version": 3,
      "revision_id": 3,
      "node": {"id": "ep_01", "space": "BODY", "kind": "FOLDER", "name": "屋檐下的纸船", "publication": {"category": "MAIN", "number": "第 1 话"}},
      "pages": [
        {"id": "pg_01", "name": "第 1 页", "media_id": "11111111111111111111111111111111", "width": 1080, "height": 1920},
        {"id": "pg_02", "name": "第 2 页", "media_id": "22222222222222222222222222222222", "width": 1080, "height": 1920}
      ],
      "units": [{"id": "u_p1", "node_id": "pg_01", "weight": 15}],
      "comment_counts": {"chapter": 4, "images": {"pg_01": 3}}
    }
    """
    let comicNode = try decoder.decode(InkNodeDetailDTO.self, from: Data(comicNodeJSON.utf8))
    #expect(comicNode.pages.count == 2)
    #expect(comicNode.commentCounts.images["pg_01"] == 3)

    let libraryJSON = """
    {
      "progress": [{"work": {"id": 101, "type": "MANUSCRIPT", "title": "星海残卷", "available": true, "node_count": 24, "first_node_id": "ch_001"}, "node_id": "ch_002", "read_node_id": "ch_002", "node_index": 6, "node_total": 24, "seconds": 1840}],
      "favorites": [{"id": 101, "type": "MANUSCRIPT", "title": "星海残卷", "available": true, "node_count": 24, "read_node_id": "ch_002", "has_progress": true, "has_update": true}],
      "following_updates": [{"id": 101, "title": "星海残卷", "author": {"id": 2048, "nickname": "星海记书人"}}]
    }
    """
    let library = try decoder.decode(InkLibraryDTO.self, from: Data(libraryJSON.utf8))
    #expect(library.favorites.count == 1)
    #expect(library.favorites[0].hasUpdate)
    #expect(library.progress[0].progressRatio == 0.25)
    #expect(library.followingUpdates.count == 1)
}

@Test
func resolvesMediaEndpointsAndDomainErrors() {
    let ep = InkSiteEndpoints.production
    #expect(
        ep.resolveMediaURLString("/api/ink/works/42/media/med_abcdef123456")
            == "https://www.igng.net/api/v1/ink/works/42/media/med_abcdef123456"
    )
    #expect(
        ep.resolveMediaURLString("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", workID: 42)
            == "https://www.igng.net/api/v1/ink/works/42/media/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    )
    #expect(
        ep.resolveMediaURLString("http://thirdqq.qlogo.cn/g?b=oidb&s=100")
            == "https://thirdqq.qlogo.cn/g?b=oidb&s=100"
    )

    let sessionErr = ApiError(statusCode: 409, errorCode: "ink.session_replaced", serverMessage: "")
    #expect(InkErrorMapper.isSessionReplaced(sessionErr))
    #expect(InkErrorMapper.wrap(sessionErr).message.contains("其他设备"))

    let editionErr = ApiError(statusCode: 409, errorCode: "ink.edition_changed", serverMessage: "")
    #expect(InkErrorMapper.isEditionChanged(editionErr))
    #expect(InkErrorMapper.wrap(editionErr).message.contains("新版本"))
}

// MARK: - 2. CoreText Pagination, Locator Preservation & Book Progress Tests

@Test
func paginationUsesCurrentImageAccessEvenWithoutChapterChanges() async {
    let spec = NovelPaginationSpec(viewportSize: CGSize(width: 390, height: 680), preferences: InkReaderPreferences())
    let cache = NovelPaginationCache()
    let image = "https://www.igng.net/api/v1/ink/works/42/media/img?v=2&g=7"
    let placeholder = image + "&display=LIMITED_PLACEHOLDER"
    func page(_ display: String, _ url: String?) async -> String? {
        let detail = InkNodeDetailDTO(
            editionVersion: 2, revisionID: 5,
            node: InkNodePayloadDTO(id: "chapter", kind: "CHAPTER", blocks: [
                InkBodyBlockDTO(id: "cover", type: "image", mediaID: "img")
            ]),
            mediaDelivery: ["img": InkMediaDeliveryDTO(url: url, display: display)]
        )
        let result = await cache.prepare(workID: 42, nodeDetail: detail, chapterTitle: "附图", spec: spec)
        for item in result.pages.flatMap(\.items) {
            if case .image(_, _, _, let resolved, _, _, _, _) = item { return resolved }
        }
        Issue.record("未找到章节插图")
        return nil
    }
    #expect(await page("WARN_IMAGE", image) == nil)
    #expect(await page("IMAGE", image) == image)
    #expect(await page("LIMITED_PLACEHOLDER", placeholder) == placeholder)
    #expect(await page("UNAVAILABLE", nil) == nil)
    #expect(await page("IMAGE", image) == image)
    #expect(await page("WARN_IMAGE", image) == nil)
}

@Test
func preservesExactReadingLocatorAcrossFontResizeThemeAndRotation() async {
    let blocks: [InkBodyBlockDTO] = (1...18).map { idx in
        let sentence = String(
            repeating: "第\(idx)段星海航道灯塔记录着远古潮汐与重力波的每一次细微脉动，守夜人在星图室核对坐标。",
            count: 3
        )
        return InkBodyBlockDTO(
            id: "blk_\(idx)",
            type: "text",
            runs: [InkTextRunDTO(text: sentence)]
        )
    }
    let detail = InkNodeDetailDTO(
        editionVersion: 2,
        revisionID: 5,
        node: InkNodePayloadDTO(
            id: "ch_locator",
            kind: "CHAPTER",
            name: "灯塔坐标",
            formatVersion: 2,
            blocks: blocks
        )
    )

    let cache = NovelPaginationCache(capacity: 4)
    let smallPrefs = InkReaderPreferences(readerThemeID: .sepia, fontSizePt: 17, lineHeightMultiplier: 1.75)
    let portraitSmallSpec = NovelPaginationSpec(viewportSize: CGSize(width: 390, height: 680), preferences: smallPrefs)

    let smallPrepared = await cache.prepare(
        workID: 101,
        nodeDetail: detail,
        chapterTitle: "第 3 章 灯塔坐标",
        spec: portraitSmallSpec
    )
    #expect(smallPrepared.pageCount >= 3)

    // Pick a middle page and record its exact canonical (blockID, charOffset) locator
    let midPageIdx = smallPrepared.pageCount / 2
    let midSlice = smallPrepared.pages[midPageIdx]
    let savedBlockID = midSlice.anchorBlockID
    let savedCharOffset = midSlice.anchorCharOffset
    #expect(savedBlockID != nil)

    // Now enlarge font to 26pt, switch theme to night, and rotate to landscape viewport
    let largeNightPrefs = InkReaderPreferences(
        readerThemeMode: .night,
        readerThemeID: .night,
        fontSizePt: 26,
        fontID: .kai,
        lineHeightMultiplier: 2.05,
        horizontalMarginPt: 30
    )
    let landscapeLargeSpec = NovelPaginationSpec(viewportSize: CGSize(width: 740, height: 340), preferences: largeNightPrefs)
    let largePrepared = await cache.prepare(
        workID: 101,
        nodeDetail: detail,
        chapterTitle: "第 3 章 灯塔坐标",
        spec: landscapeLargeSpec
    )
    #expect(largePrepared.pageCount > smallPrepared.pageCount)

    for chapter in [smallPrepared, largePrepared] {
        for page in chapter.pages where page.anchorBlockID != nil {
            let index = chapter.resolvePageIndex(blockID: page.anchorBlockID, charOffset: page.anchorCharOffset)
            #expect(index == page.pageIndex)
        }
    }

    let restoredIdx = largePrepared.resolvePageIndex(
        blockID: savedBlockID,
        charOffset: savedCharOffset,
        fallbackProgress: midSlice.chapterProgress
    )
    let restoredPage = largePrepared.pages[restoredIdx]

    let containsSavedLocator = restoredPage.items.contains { item in
        guard case .textFragment(_, let itemBlockID, _, _, _, _, let start, let end, _, _, _, _, _) = item else {
            return false
        }
        return itemBlockID == savedBlockID && savedCharOffset >= start && savedCharOffset <= end
    }
    #expect(containsSavedLocator)
}

@Test
func computesWeightedBookProgressAndInlineEssaysPlacement() throws {
    let nodes = [
        InkDirectoryNodeDTO(id: "vol_1", space: "BODY", kind: "VOLUME", name: "卷一", order: 0),
        InkDirectoryNodeDTO(id: "ch_1", space: "BODY", kind: "CHAPTER", parentID: "vol_1", name: "第一章", order: 1, chars: 2000),
        InkDirectoryNodeDTO(id: "ch_2", space: "BODY", kind: "CHAPTER", parentID: "vol_1", name: "第二章", order: 2, chars: 6000)
    ]
    let readable = Array(nodes.dropFirst())
    let progressIndex = BookProgressIndex.fromNodes(allNodes: nodes, readableNodes: readable, isGallery: false)

    let ch1End = progressIndex.computePagedNovel(nodeID: "ch_1", chapterIndex: 0, pageIndex: 3, pageCount: 4, hasNextChapter: true)
    #expect(ch1End.inSequence)
    #expect(ch1End.percentText == "25.0%")

    let bookEnd = progressIndex.computePagedNovel(nodeID: "ch_2", chapterIndex: 1, pageIndex: 9, pageCount: 10, hasNextChapter: false)
    #expect(bookEnd.percentText == "100%")

    let essaysJSON = """
    {
      "essays": [
        {"id": 1, "work_id": 101, "title": "章末札记", "scope": "CHAPTER", "node_id": "ch_1"},
        {"id": 2, "work_id": 101, "title": "卷一后记", "scope": "VOLUME", "node_id": "vol_1"},
        {"id": 3, "work_id": 101, "title": "完结感言", "scope": "WORK"}
      ]
    }
    """
    let essays = try IgngJSON.makeDecoder().decode(InkEssaysResponseDTO.self, from: Data(essaysJSON.utf8)).essays
    let essayIndex = NovelWorkEssaysIndex.build(work: nil, readableNodes: readable, essays: essays)
    #expect(essayIndex.resolveForChapter(chapterNodeID: "ch_1", hasNextChapter: true).map(\.id) == [1])
    #expect(essayIndex.resolveForChapter(chapterNodeID: "ch_2", hasNextChapter: false).map(\.id) == [2, 3])
}

// MARK: - 3. ETag 304 Conditional GET & Offline Storage Fallback Tests

@Test
func supportsConditionalETag304RenewalAndOfflineFallback() async throws {
    let testID = UUID().uuidString
    defer { InkTestURLProtocol.unregister(id: testID) }

    final class RequestCounter: @unchecked Sendable {
        let lock = NSLock()
        var count = 0
        var seenIfNoneMatch: [String?] = []
        var simulateOffline = false
    }
    let state = RequestCounter()

    InkTestURLProtocol.register(id: testID) { request in
        let (callIdx, offline) = state.lock.withLock { () -> (Int, Bool) in
            state.count += 1
            state.seenIfNoneMatch.append(request.value(forHTTPHeaderField: "If-None-Match"))
            return (state.count, state.simulateOffline)
        }
        if offline {
            throw URLError(.notConnectedToInternet)
        }
        let url = request.url!
        if callIdx == 1 {
            let body = #"{"tags":[{"name":"科幻","normalized":"科幻","count":12}]}"#
            let resp = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json", "ETag": "\"tags-v1\""]
            )!
            return (resp, Data(body.utf8))
        } else {
            let resp = HTTPURLResponse(
                url: url,
                statusCode: 304,
                httpVersion: "HTTP/1.1",
                headerFields: ["ETag": "\"tags-v1\""]
            )!
            return (resp, Data())
        }
    }

    let http = makeTestHTTPClient(testID: testID)
    let swr = IgngSwrCache(diskCache: nil)
    let discover = InkDiscoverRepository(http: http, swrCache: swr)

    // 1st call -> 200 OK + ETag cached
    let first = try await discover.listTags(force: false)
    #expect(first.tags.first?.name == "科幻")

    // 2nd forced call -> sends If-None-Match: "tags-v1" and renews on 304 Not Modified
    let second = try await discover.listTags(force: true)
    #expect(second.tags.first?.count == 12)
    let recordedETags = state.lock.withLock { state.seenIfNoneMatch }
    #expect(recordedETags.count == 2)
    #expect(recordedETags[0] == nil)
    #expect(recordedETags[1] == "\"tags-v1\"")

    // 3rd forced call while offline -> gracefully returns cached SWR entry
    state.lock.withLock { state.simulateOffline = true }
    let offlineFallback = try await discover.listTags(force: true)
    #expect(offlineFallback.tags.first?.name == "科幻")
}

@Test
func persistsAtomicOfflineWorkChapterAndMediaIndex() async throws {
    let tempRoot = FileManager.default.temporaryDirectory
        .appendingPathComponent("ink_offline_test_\(UUID().uuidString)", isDirectory: true)
    defer { try? FileManager.default.removeItem(at: tempRoot) }

    let storage = InkOfflineStorage(rootDirectory: tempRoot, ownerID: 77)
    var work = InkWorkDetailDTO(
        id: 202,
        type: "MANUSCRIPT",
        editionVersion: 3,
        revisionID: 3,
        metadata: InkWorkMetadataDTO(title: "潮汐档案", coverID: "cccccccccccccccccccccccccccccccc"),
        nodes: [
            InkDirectoryNodeDTO(id: "ch_1", space: "BODY", kind: "CHAPTER", name: "第一章", order: 1, chars: 1500),
            InkDirectoryNodeDTO(id: "ch_2", space: "BODY", kind: "CHAPTER", name: "第二章", order: 2, chars: 1800)
        ],
        readingSequence: ["ch_1", "ch_2"],
        coverURL: "/api/v1/ink/works/202/media/cccccccccccccccccccccccccccccccc"
    )

    work.accessState = "ALLOW"
    work.offlineAllowed = true
    work.visibility = "PUBLIC"
    let coverURL = "https://www.igng.net/api/v1/ink/works/202/media/cccccccccccccccccccccccccccccccc?v=3&g=2&a=1"
    let variant = InkOfflineMediaKeys.variant(coverURL)
    work.mediaDelivery["cccccccccccccccccccccccccccccccc"] = InkMediaDeliveryDTO(
        url: coverURL, cacheable: true, display: "IMAGE"
    )
    // Minimal valid 1x1 PNG header + IEND
    let validPNG = Data([
        0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    ])
    _ = try await storage.writeMediaDataAtomic(
        workID: 202,
        mediaID: variant,
        data: validPNG
    )
    _ = try await storage.saveWorkDetailSnapshot(
        work: work,
        downloadedByUserID: 77,
        coverMediaID: variant,
        supplementalMediaIDs: []
    )
    var node = InkNodeDetailDTO(
        editionVersion: 3,
        revisionID: 3,
        node: InkNodePayloadDTO(
            id: "ch_1",
            kind: "CHAPTER",
            name: "第一章",
            blocks: [InkBodyBlockDTO(id: "b1", type: "text", runs: [InkTextRunDTO(text: "离线正文内容")])]
        )
    )
    node.accessState = "ALLOW"
    _ = try await storage.saveCompleteNode(workID: 202, node: node, nodeTitle: "第一章", mediaIDs: [])

    #expect(await storage.isNodeDownloaded(workID: 202, nodeID: "ch_1"))
    #expect(!(await storage.isNodeDownloaded(workID: 202, nodeID: "ch_2")))
    #expect(await storage.readNode(workID: 202, nodeID: "ch_1")?.node.blocks.first?.plainText() == "离线正文内容")
    #expect(
        storage.mediaIndex.localFileURL(
            workID: 202,
            mediaID: "cccccccccccccccccccccccccccccccc",
            remoteURL: coverURL
        ) != nil
    )

    #expect(storage.mediaIndex.localFileURL(workID: 202, remoteURL: coverURL + "&nodeId=other") == nil)
    #expect(storage.mediaIndex.localFileURL(workID: 202, mediaID: variant, remoteURL: nil) == nil)
    #expect(storage.mediaIndex.localFileURL(workID: 203, remoteURL: coverURL) == nil)
    // Deleting last downloaded node cleans up work entry
    await storage.deleteNodes(workID: 202, nodeIDs: ["ch_1"])
    #expect(!(await storage.hasWork(202)))
}

@Test
func remoteDenialsEvictOnlinePreviewsButPreserveExplicitDownloads() async throws {
    let root = FileManager.default.temporaryDirectory.appendingPathComponent("ink-access-\(UUID().uuidString)")
    defer { try? FileManager.default.removeItem(at: root) }
    let storage = InkOfflineStorage(rootDirectory: root, ownerID: 8)
    let swr = IgngSwrCache(diskCache: nil)
    let id = UUID().uuidString
    defer { InkTestURLProtocol.unregister(id: id) }
    let repo = InkWorkRepository(http: makeTestHTTPClient(testID: id), swrCache: swr, offlineStorage: storage)
    let directory = [InkDirectoryNodeDTO(id: "first"), InkDirectoryNodeDTO(id: "second")]
    var work = InkWorkDetailDTO(id: 101, nodes: directory)
    work.accessState = "ALLOW"
    work.offlineAllowed = true
    let key = InkCacheKeys.nodeDetail(101, nodeID: "second")
    func seed() async throws {
        try await storage.saveWorkDetailSnapshot(work: work, downloadedByUserID: 8, coverMediaID: nil, supplementalMediaIDs: [])
        for entry in directory {
            var node = InkNodeDetailDTO(node: InkNodePayloadDTO(id: entry.id))
            node.accessState = "ALLOW"
            _ = try await storage.saveCompleteNode(workID: 101, node: node, nodeTitle: entry.id, mediaIDs: [])
            await swr.put(owner: swr.owner(), key: InkCacheKeys.nodeDetail(101, nodeID: entry.id), data: node,
                          scope: .sessionAware, tags: [InkCacheTags.work(101)])
        }
    }
    try await seed()
    var changed = work
    changed.editionVersion += 1
    changed.nodes = [.init(id: "first", name: "replaced"), .init(id: "new")]
    try await storage.saveWorkDetailSnapshot(work: changed, downloadedByUserID: 8, coverMediaID: nil, supplementalMediaIDs: [])
    for id in ["first", "new"] {
        var node = InkNodeDetailDTO(editionVersion: changed.editionVersion, node: InkNodePayloadDTO(id: id))
        node.accessState = "ALLOW"
        try await storage.saveCompleteNode(workID: 101, node: node, nodeTitle: "replaced", mediaIDs: [], authorization: changed)
    }
    #expect(await storage.readNode(workID: 101, nodeID: "first")?.editionVersion == work.editionVersion)
    #expect(await storage.readNode(workID: 101, nodeID: "new")?.editionVersion == changed.editionVersion)
    let local = try #require(await storage.localReaderBundle(workID: 101, nodeID: "second"))
    #expect(local.work.readingSequence == ["first", "second", "new"])
    #expect(local.node?.node.id == "second")
    let other = InkOfflineStorage(rootDirectory: root, ownerID: 9)
    #expect(await other.localReaderBundle(workID: 101, nodeID: "second") == nil)
    changed.editionVersion += 1
    await storage.recordObservedRemoteVersion(changed)
    #expect(await storage.readManifest(workID: 101)?.hasAvailableUpdate() == false)
    changed.nodes.append(.init(id: "later"))
    await storage.recordObservedRemoteVersion(changed)
    #expect(await storage.readManifest(workID: 101)?.hasAvailableUpdate() == true)
    changed.offlineAllowed = false
    do {
        try await storage.saveWorkDetailSnapshot(work: changed, downloadedByUserID: 8, coverMediaID: nil, supplementalMediaIDs: [])
        Issue.record("a denied work must not be saved")
    } catch { #expect(error is CocoaError) }
    for (status, code) in [(404, "ink.node_not_found"), (404, "ink.work_not_found"), (403, "ink.work_forbidden"), (410, "gone")] {
        try await seed()
        InkTestURLProtocol.register(id: id) { request in
            let reply = try #require(HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil))
            return (reply, Data(#"{"error":{"code":"\#(code)","message":"denied"}}"#.utf8))
        }
        do {
            _ = try await repo.getReaderBundle(workID: 101, nodeID: "first")
            Issue.record("Revoked response cannot use a downloaded bundle")
        } catch {
            #expect(InkErrorMapper.wrap(error).statusCode == status)
        }
        #expect(await storage.readNode(workID: 101, nodeID: "first") != nil)
        let sibling = await swr.peek(key: key, as: InkNodeDetailDTO.self, scope: .sessionAware)
        #expect((sibling != nil) == (code == "ink.node_not_found"))
        let cold = InkOfflineStorage(rootDirectory: root, ownerID: 8)
        let saved = await cold.readNode(workID: 101, nodeID: "second")
        #expect(saved != nil)
    }
}

@Test
func continuousScrollStopsForOutstandingAncestorOrChapterPrompts() throws {
    var work = InkWorkDetailDTO(id: 101, nodes: [
        InkDirectoryNodeDTO(id: "vol", kind: "FOLDER"), InkDirectoryNodeDTO(id: "next", parentID: "vol"),
    ])
    work.accessState = "ALLOW"
    work.offlineAllowed = true
    let allowed = try JSONDecoder().decode(InkNodeReviewStatusDTO.self,
        from: Data(#"{"level":"LIMITED","access_state":"ALLOW"}"#.utf8))
    let pending = InkNodeReviewStatusDTO(level: "LIMITED", accessState: "WARNING")
    work.reviews = ["vol": allowed, "next": allowed]
    #expect(!work.needsChapterPrompt("next"))
    #expect(!work.canDownload("next"))
    work.reviews = ["vol": pending, "next": allowed]
    #expect(work.needsChapterPrompt("next"))
    work.reviews = ["vol": allowed, "next": pending]
    #expect(work.needsChapterPrompt("next"))
    work.reviews = ["next": InkNodeReviewStatusDTO(level: "LIMITED")]
    #expect(work.needsChapterPrompt("next"))
}

@Test
func neighborPreviewRequiresANewBatchGrantWithCurrentEditionAndAllowedParents() async throws {
    let id = UUID().uuidString
    defer { InkTestURLProtocol.unregister(id: id) }
    let swr = IgngSwrCache(diskCache: nil)
    let repo = InkWorkRepository(http: makeTestHTTPClient(testID: id), swrCache: swr)
    var work = InkWorkDetailDTO(id: 101, nodes: [
        InkDirectoryNodeDTO(id: "vol", kind: "FOLDER"), InkDirectoryNodeDTO(id: "next", parentID: "vol"),
    ])
    work.accessState = "ALLOW"
    work.offlineAllowed = true
    let key = InkCacheKeys.nodeDetail(101, nodeID: "next")
    var stale = InkNodeDetailDTO(node: InkNodePayloadDTO(id: "next"))
    stale.accessState = "ALLOW"
    let allowed = #"{"edition_version":1,"nodes":{"next":{"node":{"id":"next"},"access_state":"ALLOW","edition_version":1}}}"#
    for (body, readable) in [
        (allowed, true), (#"{"nodes":{}}"#, false), ("offline", false),
        (allowed.replacingOccurrences(of: "ALLOW", with: "WARNING"), false),
        (allowed.replacingOccurrences(of: #""edition_version":1"#, with: #""edition_version":2"#), false),
        (allowed.replacingOccurrences(of: #""id":"next""#, with: #""id":"different""#), false),
    ] {
        await swr.put(owner: swr.owner(), key: key, data: stale, scope: .sessionAware, tags: [InkCacheTags.work(101)])
        InkTestURLProtocol.register(id: id) { request in
            if body == "offline" { throw URLError(.notConnectedToInternet) }
            let reply = try #require(HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil))
            return (reply, Data(body.utf8))
        }
        let previews = try await repo.prefetchNodes(work: work, nodeIDs: ["next"])
        #expect((previews["next"] != nil) == readable)
    }
    InkTestURLProtocol.register(id: id) { request in
        let reply = try #require(HTTPURLResponse(url: request.url!, statusCode: 404, httpVersion: nil, headerFields: nil))
        return (reply, Data(#"{"error":{"code":"ink.work_not_found","message":"denied"}}"#.utf8))
    }
    do {
        _ = try await repo.prefetchNodes(work: work, nodeIDs: ["next"])
        Issue.record("整部撤权必须通知当前阅读页")
    } catch {
        #expect(InkErrorMapper.wrap(error).revokesEntireInkWork)
    }
    work.reviews["vol"] = InkNodeReviewStatusDTO(level: "LIMITED")
    InkTestURLProtocol.register(id: id) { _ in
        Issue.record("Do not prefetch chapters inside a restricted volume")
        throw URLError(.cancelled)
    }
    #expect(try await repo.prefetchNodes(work: work, nodeIDs: ["next"]).isEmpty)
}

// MARK: - 4. Reading Sync, Conflict Arbitration, Bookmarks & Heartbeat Normalization Tests

@Test
func reconcilesLocalReadOutboxConflictsBookmarksAndHeartbeatNormalization() {
    let initial = InkLocalReadRecord(
        workID: 101,
        title: "星海残卷",
        type: "MANUSCRIPT",
        nodeID: "ch_002",
        episodeNodeID: "ch_002",
        blockID: "blk_002",
        offset: 0.3,
        updatedAtMs: 1_000,
        pendingSync: true,
        baseCursorSeq: 10,
        mutationSeq: 1,
        charOffset: 24,
        chapterProgress: 0.4,
        bookProgress: 0.2,
        localChanged: true,
        chapterDeltas: [InkLocalChapterDelta(nodeID: "ch_002", maxCoverage: 40, activeSeconds: 25)]
    )

    let mergedList = InkLocalReadHistoryLogic.mergeRecord(
        existing: [initial],
        record: InkLocalReadRecord(
            workID: 101,
            title: "星海残卷",
            nodeID: "ch_002",
            blockID: "blk_003",
            offset: 0.6,
            pendingSync: true,
            mutationSeq: 2,
            charOffset: 56,
            chapterProgress: 0.75,
            bookProgress: 0.32,
            localChanged: true,
            chapterDeltas: [InkLocalChapterDelta(nodeID: "ch_002", maxCoverage: 75, activeSeconds: 30, completed: false)]
        ),
        secondsDelta: 30,
        nowMs: 2_000
    )
    #expect(mergedList.count == 1)
    #expect(mergedList[0].charOffset == 56)
    #expect(mergedList[0].chapterDeltas.first?.maxCoverage == 75)
    #expect(mergedList[0].chapterDeltas.first?.activeSeconds == 55)

    // Conflict response flags conflictPending and retains remote conflict locator
    let remoteLoc = InkCanonicalLocatorDTO(
        schema: 2,
        kind: "novel",
        nodeID: "ch_008",
        blockID: "blk_001",
        charOffset: 10,
        chapterProgress: 0.2,
        bookProgress: 0.65
    )
    let conflictResp = InkReadingSyncResponseDTO(
        workID: 101,
        editionVersion: 7,
        status: "CONFLICT",
        cursorSeq: 15,
        readingEpoch: 1,
        activeLocator: remoteLoc,
        conflict: InkReadingConflictDTO(
            reason: "DIVERGENT_INTENT",
            local: mergedList[0].toCanonicalLocator(),
            remote: remoteLoc,
            remoteDeviceName: "iPad Pro",
            remoteCursorSeq: 15,
            remoteEpoch: 1
        )
    )
    let afterConflict = InkLocalReadHistoryLogic.applySyncOutcome(
        existing: mergedList,
        workID: 101,
        syncedAtMs: 2_500,
        response: conflictResp
    )
    #expect(afterConflict[0].conflictPending)
    #expect(!afterConflict[0].pendingSync)
    #expect(afterConflict[0].pendingConflict?.remoteDeviceName == "iPad Pro")

    // Accepted response clears outbox when no newer write occurred
    let acceptedResp = InkReadingSyncResponseDTO(
        workID: 101,
        editionVersion: 7,
        status: "ACCEPTED",
        cursorSeq: 16,
        readingEpoch: 1,
        activeLocator: remoteLoc
    )
    let afterAccepted = InkLocalReadHistoryLogic.applySyncOutcome(
        existing: afterConflict,
        workID: 101,
        syncedAtMs: 3_000,
        response: acceptedResp
    )
    #expect(!afterAccepted[0].conflictPending)
    #expect(!afterAccepted[0].pendingSync)
    #expect(afterAccepted[0].nodeID == "ch_008")
    #expect(afterAccepted[0].baseCursorSeq == 16)

    // Bookmark merge deduplicates matching positions and hides pending deletes
    let cloudBMs = [
        InkBookmarkDTO(id: 11, workID: 101, nodeID: "ch_1", blockID: "b1", charOffset: 10),
        InkBookmarkDTO(id: 12, workID: 101, nodeID: "ch_2", blockID: "b2", charOffset: 20)
    ]
    let localBMs = [
        InkBookmarkDTO(id: -1, workID: 101, nodeID: "ch_2", blockID: "b2", charOffset: 20, localOnly: true),
        InkBookmarkDTO(id: -2, workID: 101, nodeID: "ch_3", blockID: "b5", charOffset: 0, localOnly: true)
    ]
    let mergedBMs = InkOfflineBookmarkLogic.mergeBookmarks(
        cloud: cloudBMs,
        pendingLocal: localBMs,
        pendingDeleteIDs: [11]
    )
    #expect(mergedBMs.map(\.nodeID) == ["ch_3", "ch_2"])

    // Heartbeat normalization strips invalid divider blockIDs and keeps comic blockID nil
    let novelPos = InkReadingHeartbeatProtocol.normalizeNovelPosition(
        chapterNodeID: "ch_1",
        blockID: "blk_divider",
        validUnitBlockIDs: ["blk_1", "blk_2"],
        intraBlockOffset: 0.5,
        charOffset: 18
    )
    #expect(novelPos.blockID == nil)
    #expect(novelPos.charOffset == 0)

    let comicPos = InkReadingHeartbeatProtocol.normalizeComicPosition(
        episodeNodeID: "ep_01",
        pageID: "pg_04",
        episodeKind: "FOLDER",
        pageIndex: 3
    )
    #expect(comicPos.serverNodeID == "pg_04")
    #expect(comicPos.episodeNodeID == "ep_01")
    #expect(comicPos.blockID == nil)
    #expect(comicPos.canSendToServer)
}

@Test
func preservesNewerParagraphStartWhenPreviousSyncReturns() {
    var previous = InkLocalReadRecord(workID: 1, title: "Test", nodeID: "one", blockID: "a", charOffset: 80)
    previous.updatedAtMs = 100
    let current = InkLocalReadRecord(
        workID: 1, title: "Test", nodeID: "one", blockID: "b", pendingSync: true, charOffset: 0
    )
    let history = InkLocalReadHistoryLogic.mergeRecord(
        existing: [previous], record: current, secondsDelta: 0, nowMs: 200
    )
    let acknowledged = InkLocalReadHistoryLogic.applySyncOutcome(
        existing: history, workID: 1, syncedAtMs: 100,
        response: InkReadingSyncResponseDTO(workID: 1, status: "ACCEPTED", cursorSeq: 2)
    )
    #expect(acknowledged.first?.charOffset == 0)
    #expect(acknowledged.first?.blockID == "b")
    #expect(acknowledged.first?.pendingSync == true)
    #expect(acknowledged.first?.baseCursorSeq == 2)
}

#if os(iOS)
import UIKit

@Test @MainActor
func preservesVisiblePageWhenThemeOrMotionChanges() async throws {
    let prefs = InkReaderPreferences()
    let chapter = NovelPaginator.paginate(
        workID: 7,
        nodeDetail: InkNodeDetailDTO(
            node: InkNodePayloadDTO(id: "chapter", kind: "CHAPTER", blocks: [
                InkBodyBlockDTO(id: "paragraph", type: "text", runs: [
                    InkTextRunDTO(text: String(repeating: "阅读位置测试。", count: 300))
                ])
            ])
        ),
        chapterTitle: "Chapter",
        spec: NovelPaginationSpec(viewportSize: CGSize(width: 320, height: 480), preferences: prefs)
    )
    try #require(chapter.pages.count > 1)
    var completedPage: Int?
    func pager(_ theme: InkReaderThemeID, _ mode: InkNovelFlipMode) -> NovelPagerRepresentable {
        NovelPagerRepresentable(
            workID: 7, prevChapter: nil, currentChapter: chapter, nextChapter: nil,
            activePageIndex: 1, theme: theme, preferences: prefs, effectiveFlipMode: mode,
            programmaticStep: (4, 1), mediaIndex: nil,
            onTapCenter: {}, onBoundaryReached: { _ in }, onPageChanged: { _, index, _ in completedPage = index },
            onTapBlockComments: { _, _, _ in }, onTapImage: { _, _, _ in }, onTapEssay: { _ in }
        )
    }

    let host = NovelPagerHostController()
    let coordinator = pager(.paper, .curl).makeCoordinator()
    coordinator.host = host
    coordinator.syncHostState(host: host)
    let original = try #require(host.pageViewController)
    let front = try #require(original.viewControllers?.first as? NovelSinglePageViewController)
    #expect(front.pageKey.pageIndex == 1)
    #expect(original.isDoubleSided)

    coordinator.parent = pager(.night, .curl)
    coordinator.syncHostState(host: host)
    #expect(host.pageViewController === original)
    #expect(original.viewControllers?.first === front)

    coordinator.pageViewController(original, willTransitionTo: [front])
    coordinator.parent = pager(.night, .instant)
    coordinator.syncHostState(host: host)
    coordinator.pageViewController(original, didFinishAnimating: true, previousViewControllers: [front], transitionCompleted: false)
    let replacement = try #require(host.pageViewController)
    #expect(replacement.transitionStyle == .scroll)
    let visible = try #require(replacement.viewControllers?.first as? NovelSinglePageViewController)
    #expect(visible.pageKey == front.pageKey)

    coordinator.pageViewController(replacement, willTransitionTo: [visible])
    coordinator.stepPage(delta: -1)
    coordinator.pageViewController(replacement, didFinishAnimating: false, previousViewControllers: [visible], transitionCompleted: false)
    #expect(completedPage == nil)
    #expect((replacement.viewControllers?.first as? NovelSinglePageViewController)?.pageKey == visible.pageKey)

    coordinator.parent = pager(.sepia, .curl)
    coordinator.syncHostState(host: host)
    coordinator.stepPage(delta: -1)
    for _ in 0..<100 {
        if completedPage != nil { break }
        try await Task.sleep(for: .milliseconds(50))
    }
    #expect(completedPage == 0)
    let turned = try #require(host.pageViewController?.viewControllers?.first as? NovelSinglePageViewController)
    #expect(turned.pageKey.pageIndex == 0)
}
#endif

@Test
func creatorSaveMatchesOnlyExactRevisionAndReportsDiskFailure() async throws {
    func snapshot(_ value: String, user: Int64 = 1, generation: Int = 1, id: String = "A") -> InkNodeDraft {
        InkNodeDraft(owner: user, generation: generation, work: 7, nodeID: id, version: 4, node: ["name": .string(value)])
    }
    let sent = snapshot("before")
    let typed = snapshot("after")
    #expect(sent.matchesEditor(typed))
    #expect(typed.backup(acknowledged: sent).flag("dirty"))
    #expect(!sent.backup(acknowledged: sent).flag("dirty"))
    #expect(!sent.matchesEditor(snapshot("before", generation: 3)))
    #expect(!sent.matchesEditor(snapshot("before", user: 2)))
    #expect(!sent.matchesEditor(snapshot("before", id: "B")))
    let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try Data().write(to: file)
    defer { try? FileManager.default.removeItem(at: file) }
    let shelf = InkCreatorDraftShelf(baseDirectory: file)
    await #expect(throws: (any Error).self) {
        try await shelf.put(ownerID: 1, key: "node", value: typed.backup())
    }
}

@Test
func editingRunsPreservesCreatorMarksAndEmoji() throws {
    let raw = #"[{"text":"海风吹过。","marks":{"bold":true}},{"text":"🌊","marks":{"font":"mono","custom":5}}]"#
    let runs = try IgngJSON.makeDecoder().decode([InkJSONObject].self, from: Data(raw.utf8))
    let single = InkNodeDraft.editing([runs[0]], text: "海风吹过。！")
    #expect(single.first?.sub("marks").flag("bold") == true)
    let changed = InkNodeDraft.editing(runs, text: "海风吹过。🌊！")
    let decoded = try IgngJSON.makeDecoder().decode([InkJSONObject].self, from: IgngJSON.makeEncoder().encode(changed))
    #expect(decoded.map { $0.str("text") }.joined() == "海风吹过。🌊！")
    #expect(decoded.map { $0.sub("marks") } == runs.map { $0.sub("marks") })
    let replaced = InkNodeDraft.editing(runs, text: "海👩🏽‍💻过。🌊")
    #expect(replaced.map { $0.str("text") } == ["海👩🏽‍💻过。", "🌊"])
    #expect(replaced.map { $0.sub("marks") } == runs.map { $0.sub("marks") })
    let splitEmoji: InkJSONObject = [
        "type": .string("text"),
        "runs": .array([.object(["text": .string("👩")]), .object(["text": .string("🏽")])])
    ]
    #expect(!InkNodeDraft.supportsEditing(splitEmoji))
}

@Test
func scrollActionsFollowVisibleEpisode() {
    for kind in ["CHAPTER", "FOLDER"] {
        let first = InkNodeDetailDTO(node: .init(id: "a", kind: kind), next: "b")
        let second = InkNodeDetailDTO(node: .init(id: "b", kind: kind, name: "B"), next: "c")
        let visible = InkReaderEpisode.resolve(active: "b", episodes: [first, second], primary: first)
        #expect(visible?.node.id == "b")
        #expect(visible?.node.name == "B")
        #expect(visible?.next == "c")
    }
}

@Test
func paginatedMixedRunsFitTheDrawingFrame() throws {
    let block = InkBodyBlockDTO(id: "p", style: "quote", runs: [
        .init(text: "开头 🌊 ", marks: .init(bold: true)),
        .init(text: String(repeating: "iiii ", count: 140), marks: .init(italic: true, font: "mono")),
        .init(text: "👩🏽‍💻 end", marks: .init(font: "serif"))
    ])
    let detail = InkNodeDetailDTO(node: .init(id: "n", blocks: [block]))
    for size in [CGSize(width: 270, height: 410), CGSize(width: 410, height: 270)] {
        var preferences = InkReaderPreferences()
        preferences.fontSizePt = 29
        let spec = NovelPaginationSpec(viewportSize: size, preferences: preferences)
        let chapter = NovelPaginator.paginate(workID: 2, nodeDetail: detail, chapterTitle: "Test", spec: spec)
        var offset = 0
        var rendered = ""
        for page in chapter.pages {
            for item in page.items {
                guard case let .textFragment(_, _, _, _, segments, text, start, end, _, _, _, _, height) = item else { continue }
                #expect(start == offset)
                #expect(height <= spec.contentHeight)
                let attr = NovelPaginator.attributedText(segments, size: spec.fontSize, font: spec.fontID,
                                                        lineSpacing: spec.lineSpacing, heading: false, quote: true)
                let frame = NovelPaginator.textFrame(attr, size: CGSize(width: spec.contentWidth - 14, height: height))
                #expect(CTFrameGetVisibleStringRange(frame).length == text.utf16.count)
                let lines = try #require(CTFrameGetLines(frame) as? [CTLine])
                let last = try #require(lines.last)
                var point = CGPoint.zero
                var descent: CGFloat = 0
                CTFrameGetLineOrigins(frame, CFRange(location: lines.count - 1, length: 1), &point)
                _ = CTLineGetTypographicBounds(last, nil, &descent, nil)
                #expect(point.y >= descent)
                rendered += attr.string
                offset = end
            }
        }
        #expect(rendered == block.plainText())
    }
}

@Test @MainActor
func acknowledgementRebasesDurableOutboxExactlyOnce() throws {
    let suite = UUID().uuidString
    let defaults = try #require(UserDefaults(suiteName: suite))
    defer { defaults.removePersistentDomain(forName: suite) }
    let store = InkLocalStore(defaults: defaults)
    let sent = InkLocalReadRecord(workID: 1, title: "test", nodeID: "one", updatedAtMs: 100, pendingSync: true,
                                  mutationSeq: 1, localActiveMs: 2000, localPageTurns: 1,
                                  chapterDeltas: [.init(nodeID: "one", activeSeconds: 2)], pendingOpID: "a")
    store.saveLocalReadProgress(sent, userID: 2, nowMs: 100)
    #expect(store.beginProgressSync(sent, userID: 2))
    let next = InkLocalReadRecord(workID: 1, title: "test", nodeID: "two", pendingSync: true, mutationSeq: 2,
                                  localActiveMs: 3000, localPageTurns: 1,
                                  chapterDeltas: [.init(nodeID: "two", activeSeconds: 3)], pendingOpID: "b")
    store.saveLocalReadProgress(next, userID: 2, nowMs: 200)
    for _ in 0..<2 {
        InkLocalStore(defaults: defaults).applyServerSyncOutcome(
            workID: 1, syncedAtMs: 100, response: .init(workID: 1, status: "ACCEPTED", cursorSeq: 2), userID: 2
        )
    }
    let reopened = try #require(InkLocalStore(defaults: defaults).localReadHistory(userID: 2).first)
    #expect(reopened.pendingOpID == "b")
    #expect(reopened.baseLocator?.nodeID == "one")
    #expect(reopened.localActiveMs == 3000)
    #expect(reopened.localPageTurns == 1)
    #expect(reopened.chapterDeltas == next.chapterDeltas)

    let resumed = InkLocalStore(defaults: defaults)
    #expect(resumed.beginProgressSync(reopened, userID: 2))
    #expect(!resumed.beginProgressSync(reopened, userID: 2))
    let newest = InkLocalReadRecord(workID: 1, title: "test", nodeID: "two", pendingSync: true, mutationSeq: 3,
                                    localActiveMs: 1000, localPageTurns: 1,
                                    chapterDeltas: [.init(nodeID: "two", activeSeconds: 1)], pendingOpID: "c")
    resumed.saveLocalReadProgress(newest, userID: 2, nowMs: 300)
    resumed.applyServerSyncOutcome(workID: 1, syncedAtMs: 100,
                                   response: .init(workID: 1, status: "ACCEPTED", cursorSeq: 2), userID: 2)
    let during = try #require(resumed.localReadHistory(userID: 2).first)
    #expect(during.sentProgress?.opID == "b")
    #expect(during.sentProgress?.mutation == 2)
    #expect(during.localActiveMs == 4000)
    resumed.applyServerSyncOutcome(workID: 1, syncedAtMs: 200,
                                   response: .init(workID: 1, status: "ACCEPTED", cursorSeq: 3), userID: 2)
    let final = try #require(InkLocalStore(defaults: defaults).localReadHistory(userID: 2).first)
    #expect(final.pendingOpID == "c")
    #expect(final.localActiveMs == 1000)
    #expect(final.localPageTurns == 1)
    #expect(final.chapterDeltas == newest.chapterDeltas)
}

private struct DownloadNetwork: InkNetworkInspecting {
    func isConnected() -> Bool { true }
    func isMetered() -> Bool { false }
}

@MainActor private final class QueueProbe {
    var reads = 0
    var paused = false
    func owner() -> Int64? {
        reads += 1
        return reads > 100 ? 2 : 1
    }
}

@Test @MainActor
func pausingCoverDownloadDoesNotReselectStoppedWork() async throws {
    let id = UUID().uuidString
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(id)
    let probe = QueueProbe()
    let manager = InkOfflineDownloadManager(
        storage: InkOfflineStorage(rootDirectory: dir, ownerID: 1), http: makeTestHTTPClient(testID: id),
        network: DownloadNetwork(), wifiOnlyProvider: { true }, activeUserIDProvider: { probe.owner() }
    )
    let cover = String(repeating: "c", count: 32)
    var work = InkWorkDetailDTO(
        id: 202, type: "MANUSCRIPT", editionVersion: 3, revisionID: 3,
        metadata: .init(title: "test", coverID: cover),
        nodes: [.init(id: "ch_1", space: "BODY", kind: "CHAPTER", name: "test", order: 1, chars: 500)],
        readingSequence: ["ch_1"], coverURL: "/api/v1/ink/works/202/media/\(cover)"
    )
    work.visibility = "PUBLIC"
    work.accessState = "ALLOW"
    work.offlineAllowed = true
    work.mediaDelivery[cover] = InkMediaDeliveryDTO(url: work.coverURL, cacheable: true, display: "IMAGE")
    let data = try JSONEncoder().encode(work)
    InkTestURLProtocol.register(id: id) { req in
        let url = try #require(req.url)
        let response = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil))
        if url.path.hasSuffix("/works/202") { return (response, data) }
        Task { @MainActor in
            probe.paused = true
            manager.pauseDownload(workID: 202)
        }
        Thread.sleep(forTimeInterval: 0.1)
        return (response, Data([1, 2, 3]))
    }
    defer {
        InkTestURLProtocol.unregister(id: id)
        try? FileManager.default.removeItem(at: dir)
    }
    manager.enqueueDownload(workID: 202, workTitle: "test", workType: "MANUSCRIPT", nodeIDs: ["ch_1"])
    for _ in 0..<100 where !probe.paused { try await Task.sleep(for: .milliseconds(25)) }
    try await Task.sleep(for: .milliseconds(250))
    #expect(probe.paused)
    #expect(probe.reads < 100)
    #expect(manager.tasks[202]?.status == .paused)

    manager.cancelDownload(workID: 202)
    manager.enqueueDownload(workID: 202, workTitle: "replacement", workType: "MANUSCRIPT", nodeIDs: ["ch_2"])
    manager.pauseDownload(workID: 202)
    await manager.runPendingQueue()
    #expect(manager.tasks[202]?.targetNodeIDs == ["ch_2"])
    #expect(manager.tasks[202]?.status == .paused)
    #expect(probe.reads < 100)
}

private final class ChangingNetwork: InkNetworkInspecting, @unchecked Sendable {
    private let lock = NSLock()
    private var metered = true
    private var notify: (@Sendable () -> Void)?
    func isConnected() -> Bool { true }
    func isMetered() -> Bool { lock.withLock { metered } }
    func observeChanges(_ callback: @escaping @Sendable () -> Void) {
        lock.withLock { notify = callback }
    }

    func switchToWiFi() {
        let callback = lock.withLock {
            metered = false
            return notify
        }
        callback?()
    }
}

@Test @MainActor
func wifiPolicyWakesOneWaitingWorkerAndRestrictsRequests() async throws {
    let id = UUID().uuidString
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(id)
    let network = ChangingNetwork()
    let manager = InkOfflineDownloadManager(
        storage: InkOfflineStorage(rootDirectory: dir, ownerID: 1), http: makeTestHTTPClient(testID: id),
        network: network, wifiOnlyProvider: { true }, activeUserIDProvider: { 1 }
    )
    InkTestURLProtocol.register(id: id) { request in
        #expect(!request.allowsCellularAccess)
        throw URLError(.cannotConnectToHost)
    }
    defer {
        InkTestURLProtocol.unregister(id: id)
        try? FileManager.default.removeItem(at: dir)
    }
    manager.enqueueDownload(workID: 1, workTitle: "test", workType: "MANUSCRIPT", nodeIDs: ["ch"])
    await manager.runPendingQueue()
    #expect(manager.tasks[1]?.status == .waitingWifi)
    network.switchToWiFi()
    for _ in 0..<100 where manager.tasks[1]?.status != .partialFailed {
        try await Task.sleep(for: .milliseconds(20))
    }
    #expect(manager.tasks[1]?.status == .partialFailed)
}

@Test @MainActor
func comicQueueRestoresOnlyIncompletePagesForItsAccount() async throws {
    let id = UUID().uuidString
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(id)
    let store = InkComicBatchStore(owner: 1, base: dir)
    let network = ChangingNetwork()
    let repository = InkCreatorRepository(http: makeTestHTTPClient(testID: id, authenticated: true))
    let unfinished = UUID()
    let job = InkComicBatch(id: UUID(), work: 42, folder: "folder", title: "批量上传", unmeteredOnly: true,
                            pages: [.init(id: UUID(), mediaID: "a"), .init(id: unfinished)], status: .uploading)
    try await store.stage(Data([1, 2, 3]), page: unfinished)
    try await store.write(job)
    #expect(try await InkComicBatchStore(owner: 2, base: dir).load().isEmpty)
    let queue = InkComicUploadQueue(owner: 1, repository: repository, network: network,
                                    store: store, accountMatches: { true })
    InkTestURLProtocol.register(id: id) { request in
        let url = try #require(request.url)
        let body: String
        if url.path.hasSuffix("/upload") {
            #expect(request.value(forHTTPHeaderField: "Idempotency-Key") == unfinished.uuidString.lowercased())
            body = #"{"result":{"media":{"id":"0123456789abcdef0123456789abcdef"}}}"#
        } else if request.httpMethod == "GET" {
            body = #"{"result":{"id":42,"version":1,"bodyFormatVersion":2,"nodes":[{"id":"folder","kind":"FOLDER"}]}}"#
        } else {
            body = #"{"result":{"version":2}}"#
        }
        return (try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)), Data(body.utf8))
    }
    defer {
        queue.suspend()
        InkTestURLProtocol.unregister(id: id)
        try? FileManager.default.removeItem(at: dir)
    }
    await queue.activate()
    #expect(queue.jobs.first?.status == .waiting)
    await queue.pause(job.id)
    #expect(try await store.load().first?.status == .paused)
    network.switchToWiFi()
    await queue.resume(job.id)
    for _ in 0..<100 where queue.jobs.first?.status != .completed {
        try await Task.sleep(for: .milliseconds(20))
    }
    #expect(queue.jobs.first?.status == .completed)
    #expect(try await store.load().first?.finished == 2)
    await queue.clear(job.id)
    #expect(try await store.load().isEmpty)
}

@Test
func restrictionDecisionsAndMediaVariantsAreRequiredForOffline() throws {
    let authorized = try JSONDecoder().decode(InkWorkDetailDTO.self,
        from: Data(#"{"id":42,"access_state":"ALLOW","offline_allowed":true}"#.utf8))
    #expect(authorized.permitsOffline)
    let warning = Data(#"{"id":42,"access_state":"WARNING","warning_challenge":"challenge","limited":true}"#.utf8)
    let dto = try JSONDecoder().decode(InkWorkDetailDTO.self, from: warning)
    #expect(dto.requiresWarning && !dto.permitsOffline && dto.warningChallenge == "challenge")
    var unlocked = dto
    unlocked.accessState = "ALLOW"
    unlocked.warningChallenge = nil
    #expect(!unlocked.requiresWarning && !unlocked.permitsOffline)
    unlocked.limited = false
    unlocked.visibility = "PRIVATE"
    #expect(!unlocked.permitsOffline)
    unlocked.visibility = "PUBLIC"
    #expect(!unlocked.permitsOffline && unlocked.permitsOnlinePreview)
    unlocked.offlineAllowed = true
    #expect(unlocked.permitsOffline)
    unlocked.nodes = [.init(id: "vol", kind: "FOLDER"), .init(id: "ch", parentID: "vol")]
    #expect(unlocked.canDownload("ch"))
    for level in ["HIDDEN", "LIMITED", "BANNED"] {
        unlocked.reviews["vol"] = .init(level: level)
        #expect(!unlocked.canDownload("ch"))
    }
    unlocked.reviews = [:]
    unlocked.nodes[0].parentID = "ch"
    #expect(!unlocked.canDownload("ch"))
    unlocked.nodes.removeFirst()
    #expect(!unlocked.canDownload("ch"))
    var node = try JSONDecoder().decode(InkNodeDetailDTO.self, from: warning)
    #expect(node.requiresWarning && !node.permitsOffline)
    let url = "https://www.igng.net/api/v1/ink/works/42/media/img?v=7&g=5&a=4&nodeId=ch1"
    node.pages = [.init(mediaID: "img", url: "https://other.invalid/i/img")]
    node.mediaDelivery["img"] = InkMediaDeliveryDTO(url: url, cacheable: true, display: "IMAGE")
    #expect(node.resolvePageURL(node.pages[0], workID: 42, endpoints: .production) == nil)
    node.accessState = "ALLOW"
    node.warningChallenge = nil
    #expect(node.resolvePageURL(node.pages[0], workID: 42, endpoints: .production) == url)
    #expect(InkOfflineMediaCollector.collectChapterMediaTargets(workID: 42, payload: node, endpoints: .production).isEmpty)
    node.limited = false
    #expect(InkOfflineMediaCollector.collectChapterMediaTargets(workID: 42, payload: node, endpoints: .production).count == 1)
    node.mediaDelivery["img"]?.display = "LIMITED_PLACEHOLDER"
    #expect(InkOfflineMediaCollector.collectChapterMediaTargets(workID: 42, payload: node, endpoints: .production).isEmpty)
    node.mediaDelivery["img"]?.display = "UNAVAILABLE"
    #expect(node.resolvePageURL(node.pages[0], workID: 42, endpoints: .production) == nil)
}

@Test
func creatorLabelsPreserveOmittedItemsOverrideBatchAndReadAccurateReceipts() throws {
    let labels = InkSubmissionOptions(limited: true, batch: .keep)
    #expect(labels.fields(selected: [], notes: []) == ["authorLimited": .bool(true)])
    let mixed = InkSubmissionOptions(limited: false, batch: .limited, nodes: ["n1": .remove, "n2": .limited],
                                     essays: ["7": .remove, "8": .keep])
    let fields = mixed.fields(selected: ["n1"], notes: [7, 8]).withIntent(["intentRevision": .int(3)])
    #expect(fields["intentRevision"] == .int(3))
    #expect(fields["authorLimited"] == .bool(false))
    #expect(fields["selectedAuthorLimited"] == .bool(true))
    #expect(fields.sub("nodeAuthorLimited") == ["n1": .bool(false)])
    #expect(fields.sub("essayAuthorLimited") == ["7": .bool(false)])
    #expect(InkImageOptions(privateOnly: true, limited: true).fields == ["visibility": "PRIVATE", "authorLimited": "1"])
    let live: InkJSONObject = ["publicationState": .string("LIVE"), "reviewState": .string("QUEUED")]
    #expect(live.releaseLabel == "已发布 · 审核进行中")
    #expect(live.changing(["publicationState": .string("WAIT_RIGHTS")]).releaseLabel.hasPrefix("需补充转载依据"))
    let page = InkComicBatch.Page(id: UUID(), imageOptions: InkImageOptions(privateOnly: true, limited: true))
    #expect(try JSONDecoder().decode(InkComicBatch.Page.self, from: JSONEncoder().encode(page)) == page)
}

@Test
func shelfConsentIsExplicitAndIndependentOfTheCover() throws {
    let warning = try JSONDecoder().decode(InkWorkDetailDTO.self, from: Data(
        #"{"id":42,"access_state":"WARNING","shelf_warning":true,"cover_delivery":{"display":"IMAGE","url":"/api/v1/ink/works/42/media/img"}}"#.utf8
    ))
    #expect(warning.requiresWarning && warning.needsShelfConfirmation && !warning.permitsOffline)
    #expect(warning.coverDelivery?.display == "IMAGE")
    var ordinary = InkWorkDetailDTO(id: 42)
    ordinary.accessState = "ALLOW"
    #expect(!ordinary.needsShelfConfirmation)
    ordinary.shelfWarning = true
    #expect(ordinary.needsShelfConfirmation && !ordinary.requiresWarning)
    func body(_ request: InkFavoriteRequest) throws -> [String: Bool] {
        try JSONDecoder().decode([String: Bool].self, from: IgngJSON.makeEncoder().encode(request))
    }
    #expect(try body(.init(favorite: true)) == ["favorite": true])
    #expect(try body(.init(favorite: false, confirmLimited: true)) == ["favorite": false])
    #expect(try body(.init(favorite: true, confirmLimited: true)) == ["favorite": true, "confirm_limited": true])
}

@Test
func gallerySelectionCountsEveryChildPageExactlyOnce() throws {
    var work = InkWorkDetailDTO(id: 42, type: "GALLERY", visibility: "PRIVATE")
    work.protectedOfflineUntil = Int64(Date().timeIntervalSince1970) + 300
    work.accessState = "ALLOW"
    work.limited = true
    for i in 0..<25 {
        let episode = "ep\(i)"
        work.nodes.append(.init(id: episode, kind: "FOLDER", imageCount: 0))
        work.readingSequence.append(episode)
        for page in 0..<9 {
            work.nodes.append(.init(id: "\(episode)-\(page)", kind: "IMAGE", parentID: episode))
        }
    }
    let selected = work.undownloadedNodeIDs(excluding: ["ep0"])
    #expect(selected.count == 24)
    let estimate = InkOfflineDownloadEstimate.estimate(
        work: work, selectedNodeIDs: selected + ["ep1"], alreadyDownloadedIDs: ["ep0"]
    )
    #expect(estimate.estimatedImageCount == 216)
    #expect(estimate.toDownloadCount == 24)
}

@Test
func readerSessionSharesCompletedImagesOnlyInsideOnePresentation() async throws {
    let id = UUID().uuidString
    defer { InkTestURLProtocol.unregister(id: id) }
    let client = makeTestHTTPClient(testID: id)
    let url = try #require(URL(string: "https://www.igng.net/api/v1/ink/works/42/media/img?v=1"))
    let bytes = Data(repeating: 42, count: 256 * 1024)
    InkTestURLProtocol.register(id: id) { request in
        let headers = ["X-IGNG-Image-State": "IMAGE", "X-IGNG-Cacheable": "0"]
        let reply = try #require(HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: headers))
        return (reply, bytes)
    }
    let session = BentoImageSession()
    let initial = try await session.image(url: url, client: client)
    #expect(initial.data == bytes)
    InkTestURLProtocol.register(id: id) { _ in throw URLError(.notConnectedToInternet) }
    let repeated = try await session.image(url: url, client: client)
    #expect(repeated.data == bytes)
    let next = BentoImageSession()
    let reloaded = try? await next.image(url: url, client: client)
    #expect(reloaded == nil)
}

@Test @MainActor
func protectedComicDownloadRequiresRealImagesButCompletedPagesNeverExpire() async throws {
    let remote = "https://www.igng.net/api/v1/ink/works/42/media/img?v=1&g=2&a=3&nodeId=ep"
    let until = Int64(Date().timeIntervalSince1970) + 600
    let workData = Data(#"{"id":42,"type":"GALLERY","visibility":"PRIVATE","favorite":true,"access_state":"ALLOW","limited":true,"protected_offline_until":\#(until),"nodes":[{"id":"ep","kind":"FOLDER"}],"reviews":{"ep":{"level":"LIMITED","access_state":"ALLOW"}}}"#.utf8)
    let batchData = Data(#"{"nodes":{"ep":{"access_state":"ALLOW","limited":true,"node":{"id":"ep","kind":"FOLDER"},"review":{"level":"LIMITED"},"pages":[{"id":"p1","media_id":"img"}],"media_delivery":{"img":{"display":"IMAGE","url":"\#(remote)","cacheable":false}}}}}"#.utf8)
    var work = try JSONDecoder().decode(InkWorkDetailDTO.self, from: workData)
    #expect(work.permitsOffline && work.canDownload("ep") && !work.canPreview("ep"))
    #expect(!work.mayKeepExcerpt("ep"))
    work.reviews["ep"]?.accessState = "WARNING"
    #expect(!work.canDownload("ep"))
    work.reviews["ep"]?.accessState = "ALLOW"
    work.reviews["ep"]?.level = "BANNED"
    #expect(!work.canDownload("ep"))

    for grant in [true, false] {
        let identity = UUID().uuidString
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(identity)
        defer {
            InkTestURLProtocol.unregister(id: identity)
            try? FileManager.default.removeItem(at: root)
        }
        let http = makeTestHTTPClient(testID: identity, authenticated: true)
        let storage = InkOfflineStorage(rootDirectory: root, ownerID: 7)
        let manager = InkOfflineDownloadManager(
            storage: storage, http: http, network: DownloadNetwork(),
            wifiOnlyProvider: { false }, activeUserIDProvider: { 7 }
        )
        InkTestURLProtocol.register(id: identity) { request in
            let url = try #require(request.url)
            let headers = [
                "X-IGNG-Image-State": "IMAGE", "X-IGNG-Cacheable": grant ? "0" : "1",
                "X-IGNG-Offline-Allowed": grant ? "1" : "0"
            ]
            let reply = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: headers))
            if url.path.hasSuffix("/works/42") { return (reply, workData) }
            if url.path.hasSuffix("/nodes") { return (reply, batchData) }
            #expect(url.absoluteString == remote + "&offline=1")
            #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(identity)")
            return (reply, Data([137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82]))
        }
        manager.enqueueDownload(workID: 42, workTitle: "example", workType: "GALLERY", nodeIDs: ["ep"])
        for _ in 0..<200 where manager.tasks[42]?.isActive == true {
            try await Task.sleep(for: .milliseconds(20))
        }
        let expected: InkDownloadStatus = grant ? .completed : .partialFailed
        #expect(manager.tasks[42]?.status == expected)
        let saved = await storage.readNode(workID: 42, nodeID: "ep")
        #expect((saved != nil) == grant)
        #expect((storage.mediaIndex.localFileURL(workID: 42, remoteURL: remote) != nil) == grant)
        let other = InkOfflineStorage(rootDirectory: root, ownerID: 8)
        #expect(await other.readWorkDetail(workID: 42) == nil)
        var expired = try #require(await storage.readWorkDetail(workID: 42))
        expired.protectedOfflineUntil = 1
        #expect(expired.canOpenDownloadMenu)
        #expect(!expired.permitsOffline)
        #expect(!expired.canDownload("ep"))
        // Simulate a cold start with a saved legacy grant that has elapsed.
        try JSONEncoder().encode(expired).write(to: root.appendingPathComponent("works/42/work_detail.json"))
        let cold = InkOfflineStorage(rootDirectory: root, ownerID: 7)
        _ = await cold.hydrateAndSweep()
        #expect((await cold.readNode(workID: 42, nodeID: "ep") != nil) == grant)
        #expect((cold.mediaIndex.localFileURL(workID: 42, remoteURL: remote) != nil) == grant)
        #expect((await cold.localReaderBundle(workID: 42, nodeID: "ep") != nil) == grant)
        #expect(manager.tasks[42]?.totalMediaCount == 1)
        #expect(manager.tasks[42]?.completedMediaCount == (grant ? 1 : 0))
        await cold.deleteWork(42)
        #expect(await cold.localReaderBundle(workID: 42, nodeID: "ep") == nil)
    }
}

@Test
func readingRequiresExplicitConfirmationAndCarriesScopeOnlyToSameWork() async throws {
    let identity = UUID().uuidString
    let http = makeTestHTTPClient(testID: identity, authenticated: true)
    let repo = InkWorkRepository(http: http, swrCache: IgngSwrCache(diskCache: nil))
    InkTestURLProtocol.register(id: identity) { request in
        let url = try #require(request.url)
        let session = request.value(forHTTPHeaderField: "X-IGNG-Review-Session")
        #expect((session?.count ?? 0) >= 16)
        let ack = request.value(forHTTPHeaderField: "X-IGNG-Review-Ack")
        if url.path.contains("/works/420/") { #expect(ack == nil) }
        let response = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil,
            headerFields: ["X-IGNG-Image-State": "IMAGE", "X-IGNG-Cacheable": "0"]))
        if url.path.contains("/media/") {
            if url.path.contains("/works/42/") { #expect(ack == "work,volume,chapter") }
            return (response, Data([1, 2, 3]))
        }
        let body: String
        if url.path.hasSuffix("/works/42") && ack == nil {
            body = #"{"id":42,"access_state":"WARNING","warning_challenge":"work","limited":true}"#
        } else if url.path.hasSuffix("/nodes/ch") && ack == "work" {
            body = #"{"node":{"id":"ch"},"access_state":"WARNING","warning_challenge":"volume,chapter","limited":true}"#
        } else {
            body = #"{"id":42,"node":{"id":"ch"},"access_state":"ALLOW","limited":true}"#
        }
        return (response, Data(body.utf8))
    }
    defer { InkTestURLProtocol.unregister(id: identity) }
    let work = try await repo.getWorkDetail(workID: 42)
    #expect(work.requiresWarning)
    #expect(repo.confirmReading(workID: 42, challenge: work.warningChallenge))
    #expect(!(try await repo.getWorkDetail(workID: 42, force: true)).requiresWarning)
    let node = try await repo.getNode(workID: 42, nodeID: "ch")
    #expect(node.requiresWarning)
    #expect(repo.confirmReading(workID: 42, challenge: node.warningChallenge, subject: "ch"))
    #expect(!(try await repo.getNode(workID: 42, nodeID: "ch", force: true)).requiresWarning)
    let url = try http.buildURL(path: "ink/works/42/media/img", query: ["nodeId": "ch"])
    let image = try await http.mediaResponse(url: url)
    #expect(!image.cacheable)
    _ = try await http.mediaData(url: http.buildURL(path: "ink/works/420/media/img"))
}

@Test func bookmarksRecheckTheCurrentWorkAndAncestorsBeforeShowingSnippets() {
    var work = InkWorkDetailDTO(id: 11, nodes: [.init(id: "vol", kind: "FOLDER"), .init(id: "ch", parentID: "vol")])
    work.accessState = "ALLOW"
    work.reviews = ["vol": .init(level: "PASSED"), "ch": .init(level: "PASSED")]
    let bookmark = InkBookmarkDTO(workID: 11, nodeID: "ch", charOffset: 88, excerpt: "stored text")
    let entries = [bookmark, InkBookmarkDTO(workID: 12, nodeID: "ch"), InkBookmarkDTO(workID: 11, nodeID: "gone")]
    #expect(work.visibleBookmarks(entries) == [bookmark])
    work.accessState = "WARNING"
    #expect(work.visibleBookmarks(entries).isEmpty)
    work.accessState = "ALLOW"
    for blocked in ["BANNED", "HIDDEN", "LIMITED"] {
        work.reviews["vol"] = .init(level: blocked)
        #expect(work.visibleBookmarks(entries).isEmpty)
    }
    work.reviews["vol"] = .init(level: "LIMITED", accessState: "ALLOW")
    #expect(!work.mayKeepExcerpt("ch"))
    var position = bookmark
    position.excerpt = ""
    #expect(work.visibleBookmarks(entries) == [position])
    work.reviews["vol"] = .init(level: "PASSED")
    work.visibility = "PRIVATE"
    #expect(work.visibleBookmarks(entries) == [position])
}

@Test func authenticatedDiscoveryKeepsLimitedRowsWithoutPromotingThem() async throws {
    let identity = UUID().uuidString
    let repo = InkDiscoverRepository(http: makeTestHTTPClient(testID: identity, authenticated: true),
                                     swrCache: IgngSwrCache(diskCache: nil))
    InkTestURLProtocol.register(id: identity) { request in
        let url = try #require(request.url)
        let response = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil))
        if url.path.hasSuffix("/recommend") {
            #expect(request.value(forHTTPHeaderField: "Authorization") == nil)
            return (response, Data(#"{"entries":[{"id":1,"limited":true},{"id":2,"visibility":"PRIVATE"},{"id":3,"recommendable":true},{"id":4,"recommendable":false}]}"#.utf8))
        }
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(identity)")
        let paged = url.query?.contains("cursor=next") == true
        let data = paged
            ? #"{"works":[{"id":2,"visibility":"PARTIAL","limited":false,"recommendable":true}]}"#
            : #"{"works":[{"id":1,"visibility":"PRIVATE","limited":true,"recommendable":false,"cover_delivery":{"display":"WARN_IMAGE"}}],"next_cursor":"next"}"#
        return (response, Data(data.utf8))
    }
    defer { InkTestURLProtocol.unregister(id: identity) }
    let first = try await repo.listWorks()
    let book = try #require(first.works.first)
    #expect(book.audienceLabel == "私密 · 限制查看")
    #expect(!book.mayRecommend)
    #expect(book.coverDelivery?.display == "WARN_IMAGE")
    let search = try await repo.listWorks(q: "小说", cursor: first.nextCursor)
    #expect(search.works.first?.audienceLabel == "部分可见")
    #expect(search.works.first?.mayRecommend == false)
    let recommended = try await repo.listRecommended()
    #expect(recommended.entries.map(\.id) == [3])
}

@Test func shelfCollectsIndependentPagesAndDoesNotResumeRevokedWork() async throws {
    let identity = UUID().uuidString
    let repo = InkLibraryRepository(http: makeTestHTTPClient(testID: identity, authenticated: true),
                                    swrCache: IgngSwrCache(diskCache: nil))
    InkTestURLProtocol.register(id: identity) { request in
        let url = try #require(request.url)
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(identity)")
        let response = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil))
        let body = url.query?.contains("cursor=next") == true
            ? #"{"favorites":[{"id":1,"available":true},{"id":2,"available":true,"visibility":"PARTIAL"}],"progress":[{"work":{"id":1,"available":true}},{"work":{"id":3,"available":false}}],"personal_works":[{"id":5,"available":true,"is_owner":false},{"id":6,"available":true,"is_owner":false}],"following_updates":[{"id":9}]}"#
            : #"{"favorites":[{"id":1,"available":true,"limited":true}],"progress":[{"work":{"id":1,"title":"可确认","available":true,"limited":true,"cover_delivery":{"display":"WARN_IMAGE"}}}],"personal_works":[{"id":1,"available":true,"is_owner":true},{"id":5,"available":true,"is_owner":true}],"following_updates":[{"id":7}],"next_cursor":"next"}"#
        return (response, Data(body.utf8))
    }
    defer { InkTestURLProtocol.unregister(id: identity) }
    let result = try await repo.getLibrary()
    #expect(result.favorites.map(\.id) == [1, 2])
    #expect(result.favorites.first?.available == true)
    #expect(result.favorites.first?.audienceLabel == "限制查看")
    #expect(result.progress.map(\.id) == [1, 3])
    #expect(result.progress.first?.work.coverDelivery?.display == "WARN_IMAGE")
    #expect(result.followingUpdates.map(\.id) == [7])
    #expect(result.ownedWorks.map(\.id) == [1, 5])
    #expect(result.invitedWorks.map(\.id) == [6])
    #expect(result.invitedWorks.first?.available == true)
    #expect(result.offlineExclusions == Set([3]))
    #expect(result.offlineRechecks == Set([1, 2]))
    let pending = [InkLocalReadRecord(workID: 3, title: "旧记录", nodeID: "n", pendingSync: true)]
    #expect(result.continueReading(localHistory: pending)?.work.title == "可确认")
}

@Test func laterPageDenialReplacesEarlierShelfMetadata() {
    let old = InkLibraryFavoriteDTO(id: 8, title: "旧标题", coverURL: "/private")
    let row = InkLibraryProgressDTO(work: InkShelfWorkRefDTO(id: 8, title: "旧标题"), nodeTitle: "旧章节")
    var shelf = InkLibraryDTO(progress: [row], favorites: [old], personalWorks: [old])
    shelf.appendPage(InkLibraryDTO(favorites: [InkLibraryFavoriteDTO(id: 8, available: false)]))
    #expect(shelf.personalWorks.isEmpty)
    #expect(shelf.favorites.first?.available == false)
    #expect(shelf.favorites.first?.coverURL == nil)
    #expect(shelf.progress.first?.work.available == false)
    #expect(shelf.progress.first?.nodeTitle == nil)
}

@Test func readerBundleUsesBooleanSwitchForOrdinaryAndRestrictedBooks() async throws {
    let identity = UUID().uuidString
    let repo = InkWorkRepository(http: makeTestHTTPClient(testID: identity, authenticated: true),
                                 swrCache: IgngSwrCache(diskCache: nil))
    InkTestURLProtocol.register(id: identity) { request in
        let url = try #require(request.url)
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems
        let node = try #require(items?.first { $0.name == "node_id" }?.value)
        let flag = items?.first { $0.name == "include_bookmarks" }?.value
        #expect(flag == (node == "guest" ? "false" : "true"))
        let response = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil))
        let body = node == "limited"
            ? #"{"work":{"id":101,"access_state":"WARNING","warning_challenge":"confirm"},"bookmarks":[]}"#
            : #"{"work":{"id":101,"access_state":"ALLOW"},"node":{"node":{"id":"\#(node)"},"access_state":"ALLOW"},"bookmarks":[]}"#
        return (response, Data(body.utf8))
    }
    defer { InkTestURLProtocol.unregister(id: identity) }
    let normal = try await repo.getReaderBundle(workID: 101, nodeID: "normal", includeBookmarks: true)
    #expect(normal.node?.node.id == "normal")
    #expect(!normal.work.requiresWarning)
    let limited = try await repo.getReaderBundle(workID: 101, nodeID: "limited", includeBookmarks: true)
    #expect(limited.work.requiresWarning)
    _ = try await repo.getReaderBundle(workID: 101, nodeID: "guest")
}

@Test func approvedCoverCacheSurvivesRestartAndIsScopedToAccountAndURL() async throws {
    let id = UUID().uuidString
    let root = FileManager.default.temporaryDirectory.appendingPathComponent(id)
    defer {
        InkTestURLProtocol.unregister(id: id)
        try? FileManager.default.removeItem(at: root)
    }
    let client = makeTestHTTPClient(testID: id, authenticated: true)
    let raw = "https://www.igng.net/api/v1/ink/works/42/media/cover?v=8&g=3&a=2"
    let url = try #require(URL(string: raw))
    let bytes = try #require(Data(base64Encoded:
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
    var delivery = InkMediaDeliveryDTO(url: raw, cacheable: false, display: "IMAGE")
    #expect(InkCoverCache.allowsReuse(url, workID: 42, delivery: delivery))
    #expect(!InkCoverCache.allowsReuse(url, workID: 41, delivery: delivery))
    #expect(!InkCoverCache.allowsReuse(URL(string: raw + "&display=LIMITED_PLACEHOLDER")!, workID: 42, delivery: delivery))
    #expect(!InkCoverCache.allowsReuse(URL(string: raw.components(separatedBy: "?")[0])!, workID: 42, delivery: delivery))
    for state in ["WARN_IMAGE", "PENDING_PLACEHOLDER", "UNAVAILABLE"] {
        delivery.display = state
        #expect(!InkCoverCache.allowsReuse(url, workID: 42, delivery: delivery))
    }

    let cache = InkCoverCache(ownerID: 7, root: root)
    let session = BentoImageSession { url, http in try await cache.load(url: url, client: http) }
    for state in ["LIMITED_PLACEHOLDER", "IMAGE"] {
        InkTestURLProtocol.register(id: id) { request in
            let headers = ["X-IGNG-Image-State": state, "X-IGNG-Cacheable": "0"]
            let reply = try #require(HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: headers))
            return (reply, bytes)
        }
        let result = try await session.image(url: url, client: client)
        #expect(result.state == state)
    }
    InkTestURLProtocol.register(id: id) { _ in throw URLError(.notConnectedToInternet) }
    let cold = InkCoverCache(ownerID: 7, root: root)
    let hit = try await cold.load(url: url, client: client)
    #expect(hit.data == bytes)
    for suffix in ["v=9&g=3&a=2", "v=8&g=4&a=2", "v=8&g=3&a=3"] {
        let changed = try #require(URL(string: raw.components(separatedBy: "?")[0] + "?" + suffix))
        let miss = try? await cold.load(url: changed, client: client)
        #expect(miss == nil)
    }
    let other = InkCoverCache(ownerID: 8, root: root)
    let miss = try? await other.load(url: url, client: client)
    #expect(miss == nil)
    let signedOut = InkCoverCache(ownerID: 7, root: root, isCurrent: { false })
    let denied = try? await signedOut.load(url: url, client: client)
    #expect(denied == nil)
}

@Test func downloadedChapterChecksOnlyCurrentViewerAndEditionBeforeReuse() async throws {
    let id = UUID().uuidString
    let root = FileManager.default.temporaryDirectory.appendingPathComponent(id)
    defer {
        InkTestURLProtocol.unregister(id: id)
        try? FileManager.default.removeItem(at: root)
    }
    let client = makeTestHTTPClient(testID: id, authenticated: true)
    let storage = InkOfflineStorage(rootDirectory: root, ownerID: 7)
    let repo = InkWorkRepository(http: client, swrCache: IgngSwrCache(diskCache: nil), offlineStorage: storage)
    var work = InkWorkDetailDTO(id: 42, visibility: "PRIVATE", editionVersion: 8, nodes: [
        .init(id: "one", order: 1), .init(id: "two", order: 2)
    ])
    work.favorite = true
    work.limited = true
    work.accessState = "ALLOW"
    work.protectedOfflineUntil = Int64(Date().timeIntervalSince1970) + 3600
    try await storage.saveWorkDetailSnapshot(work: work, downloadedByUserID: 7, coverMediaID: nil, supplementalMediaIDs: [])
    var node = InkNodeDetailDTO(editionVersion: 8, node: InkNodePayloadDTO(id: "one"))
    node.accessState = "ALLOW"
    try await storage.saveCompleteNode(workID: 42, node: node, nodeTitle: "one", mediaIDs: [])
    let cached = try #require(await storage.downloadedReaderBundle(workID: 42, nodeID: "one"))
    #expect(cached.work.readableDirectoryNodes().count == 2)
    #expect(await storage.downloadedReaderBundle(workID: 42, nodeID: "two") == nil)
    let status = #"{"viewer_id":7,"edition_version":8,"visibility":"PRIVATE","limited":true,"favorite":true,"cover_delivery":{"display":"UNAVAILABLE"}}"#
    let changes = [
        status, status.replacingOccurrences(of: ":8", with: ":9"),
        status.replacingOccurrences(of: ":7", with: ":2"),
        status.replacingOccurrences(of: "PRIVATE", with: "PUBLIC"),
        status.replacingOccurrences(of: "true", with: "false"), "{}"
    ]
    for body in changes {
        InkTestURLProtocol.register(id: id) { request in
            let url = try #require(request.url)
            #expect(url.path.hasSuffix("/works/42") && url.query == "cover_only=true")
            return (try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)), Data(body.utf8))
        }
        let matches = try await repo.downloadIsCurrent(cached.work)
        #expect(matches == (body == status))
    }
    var deniedChapter = work
    deniedChapter.nodes[0].parentID = "hidden"
    deniedChapter.nodes.append(.init(id: "hidden", kind: "VOLUME"))
    deniedChapter.reviews["hidden"] = .init(level: "BANNED")
    #expect(await storage.downloadedNode(in: deniedChapter, nodeID: "one") == nil)
    work.editionVersion = 9
    #expect(await storage.downloadedNode(in: work, nodeID: "one") == nil)
    InkTestURLProtocol.register(id: id) { request in
        let reply = try #require(HTTPURLResponse(url: request.url!, statusCode: 403, httpVersion: nil, headerFields: nil))
        return (reply, Data(#"{"error":{"code":"ink.work_forbidden","message":"denied"}}"#.utf8))
    }
    let denied = try? await repo.downloadIsCurrent(cached.work)
    #expect(denied == nil)
    #expect(await storage.localReaderBundle(workID: 42, nodeID: "one")?.node == node)
}

@Test func restrictedCoverRequiresItsOwnConfirmationAndDoesNotUnlockTheWork() async throws {
    let identity = UUID().uuidString
    let repo = InkWorkRepository(http: makeTestHTTPClient(testID: identity, authenticated: true),
                                 swrCache: IgngSwrCache(diskCache: nil))
    InkTestURLProtocol.register(id: identity) { request in
        let url = try #require(request.url)
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(identity)")
        let ack = request.value(forHTTPHeaderField: "X-IGNG-Review-Ack")
        let response = try #require(HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil))
        if url.query != "cover_only=true" {
            return (response, Data(#"{"id":42,"access_state":"WARNING","warning_challenge":"work"}"#.utf8))
        }
        let body = ack == "picture"
            ? #"{"cover_delivery":{"display":"IMAGE","url":"/api/v1/ink/works/42/media/image"}}"#
            : #"{"cover_delivery":{"display":"WARN_IMAGE","warning_challenge":"picture"},"cover_url":"placeholder"}"#
        return (response, Data(body.utf8))
    }
    defer { InkTestURLProtocol.unregister(id: identity) }
    let warning = try await repo.getCover(workID: 42)
    #expect(warning.imageURL == nil)
    #expect(!repo.confirmReading(workID: 42, challenge: nil, subject: "cover"))
    #expect(!repo.shouldRecheckCover(workID: 42))
    #expect(repo.confirmReading(workID: 42, challenge: warning.coverDelivery?.warningChallenge, subject: "cover"))
    #expect(repo.shouldRecheckCover(workID: 42))
    #expect(!repo.shouldRecheckCover(workID: 43))
    let confirmed = try await repo.getCover(workID: 42)
    #expect(confirmed.imageURL == "/api/v1/ink/works/42/media/image")
    let work = try await repo.getWorkDetail(workID: 42)
    #expect(work.requiresWarning)
}

@MainActor @Test func privateSearchTermsAreScopedToTheAccount() throws {
    let suite = UUID().uuidString
    let defaults = try #require(UserDefaults(suiteName: suite))
    defer { defaults.removePersistentDomain(forName: suite) }
    InkLocalStore(defaults: defaults, searchOwnerID: 1).recordSearchQuery("私密书")
    #expect(InkLocalStore(defaults: defaults, searchOwnerID: 1).searchHistory == ["私密书"])
    #expect(InkLocalStore(defaults: defaults, searchOwnerID: 2).searchHistory.isEmpty)
    #expect(InkLocalStore(defaults: defaults).searchHistory.isEmpty)
}
