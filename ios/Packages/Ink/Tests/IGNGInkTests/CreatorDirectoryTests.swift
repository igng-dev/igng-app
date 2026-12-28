import Foundation
import IGNGCore
import Testing
@testable import IGNGInk

@Test func privacyAwareCommandsRequireExplicitGatewaySupport() throws {
    func payload(_ op: String) throws -> [String: Any] {
        let body = InkCreatorCommandBody(owner: "7", op: op, work: 42, id: nil, input: ["authorLimited": .bool(true)])
        return try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(body)) as? [String: Any])
    }
    for op in ["create", "submit", "visibility", "importCommit", "publishMedia", "rightsVerification", "essayShow"] {
        let body = try payload(op)
        #expect(body["review_policy"] as? Int == 1)
        #expect((body["input"] as? [String: Bool])?["authorLimited"] == true)
    }
    #expect(try payload("edit")["review_policy"] == nil)
}

@Test func creatorSelectionSurvivesFilteringAndRejectsInvalidMoves() throws {
    let chapter: InkJSONObject = ["id": .string("a"), "kind": .string("CHAPTER"), "order": .int(0)]
    let folder: InkJSONObject = ["id": .string("b"), "kind": .string("FOLDER"), "order": .int(1)]
    let child = chapter.changing(["id": .string("c"), "order": .int(8), "parentId": .string("b")])
    let rows = [chapter, folder]
    let book: InkJSONObject = [
        "id": .int(7), "version": .int(2), "nodes": .array((rows + [child]).map(InkJSONValue.object))
    ]
    let selection = try #require(InkManagedNode(id: "a", book: book, siblings: rows))
    #expect(selection.reorder(to: -1).isEmpty)
    #expect(selection.reorder(to: 2).isEmpty)
    #expect(selection.reorder(to: 1) == [
        ["id": .string("b"), "order": .int(0)],
        ["id": .string("a"), "order": .int(1)]
    ])
    #expect(selection.move(to: "b") == [["id": .string("a"), "parentId": .string("b"), "order": .int(9)]])
    #expect(selection.move(to: "missing").isEmpty)
    #expect(InkManagedNode(id: "missing", book: book, siblings: rows) == nil)
    #expect(InkManagedNode(id: "b", book: book, siblings: rows)?.canDelete == false)
    let nested = try #require(InkManagedNode(id: "c", book: book, siblings: [child]))
    #expect(nested.move(to: "").first?["parentId"] == .null)
    let gallery = book.changing(["type": .string("GALLERY")])
    let page = child.changing(["kind": .string("IMAGE")])
    #expect(InkManagedNode(id: "c", book: gallery, siblings: [page])?.destinations.isEmpty == true)
    #expect(InkManagedNode.nextOrder([["order": .int(.max)]]) == nil)
    #expect(InkJSONValue.double(1e40).intValue == 0)
}

@Test func creatorReceiptsRequireResultAndNestedMediaID() throws {
    let id = "0123456789abcdef0123456789abcdef"
    let envelope: InkJSONObject = ["result": .object(["media": .object(["id": .string(id)])])]
    let result = try InkCreatorRepository.result(envelope)
    #expect(try InkCreatorRepository.mediaID(result) == id)
    #expect(throws: ApiError.self) { try InkCreatorRepository.result(["result": .null]) }
    #expect(throws: ApiError.self) { try InkCreatorRepository.mediaID(["id": .string(id)]) }
}

#if os(iOS)
@Test func creatorUsesProfileStackAndFourDestinations() throws {
    let profile = InkDeepLinkResolver.resolve(try #require(URL(string: "net.igng.ink://open/profile")))
    #expect(profile.tabIndex == 3)
    #expect(profile.route == nil)
    let creator = InkDeepLinkResolver.resolve(try #require(URL(string: "net.igng.ink://open/creator")))
    #expect(creator.tabIndex == profile.tabIndex)
    #expect(creator.route == .creator)
}
#endif

@Test func creatorChecksChapterFormatAndUsesServerAcknowledgement() {
    let snapshot = InkNodeDraft(owner: 7, generation: 1, work: 10, nodeID: "a", version: 4, node: [:])
    let node: InkJSONObject = ["id": .string("a"), "kind": .string("CHAPTER"), "blocks": .array([])]
    let response: InkJSONObject = ["bodyFormatVersion": .int(2), "version": .int(4), "node": .object(node)]
    #expect(InkNodeDraft.isCompatible(response, nodeID: "a"))
    #expect(!InkNodeDraft.isCompatible(response, nodeID: "b"))
    #expect(!InkNodeDraft.isCompatible(response.changing(["bodyFormatVersion": .int(3)]), nodeID: "a"))
    #expect(snapshot.acknowledgedVersion(in: ["version": .int(5)]) == nil)
    #expect(snapshot.acknowledgedVersion(in: ["node": .object(["id": .string("a"), "version": .int(8)])]) == 8)
    #expect(snapshot.acknowledgedVersion(in: ["node": .object(["id": .string("a"), "version": .int(3)])]) == nil)
}

@Test func creatorTransferValidatesChunksAndExportLength() async throws {
    let bytes = Data([1, 2, 3, 4])
    let local = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try bytes.write(to: local)
    defer { try? FileManager.default.removeItem(at: local) }
    let remainder = try await InkTransferFiles.chunk(url: local, offset: 2, size: 4)
    #expect(remainder == Data([3, 4]))
    await #expect(throws: InkTransferError.self) { try await InkTransferFiles.chunk(url: local, offset: -1, size: 4) }
    await #expect(throws: InkTransferError.self) { try await InkTransferFiles.chunk(url: local, offset: 1, size: 5) }
    try InkTransferFiles.verify(bytes, artifact: ["fileBytes": .int(4)])
    #expect(throws: InkTransferError.self) { try InkTransferFiles.verify(bytes, artifact: ["fileBytes": .int(5)]) }
    #expect(throws: InkTransferError.self) { try InkTransferFiles.verify(bytes, artifact: ["fileSha256": .string("invalid")]) }
}

#if os(iOS)
import SwiftUI
import UIKit

@MainActor @Test func signedInSettingsCanScrollPastTheProfileEditor() throws {
    let store = KeychainSessionStore(backing: InMemorySessionBacking())
    try #require(store.saveOrUpdateAccount(SavedAccount(
        userID: 7, username: "sample", accessToken: UUID().uuidString, refreshToken: UUID().uuidString
    )))
    let session = IgngSessionManager(configuration: .init(clientID: "test", scheme: "example"), sessionStore: store)
    let context = InkAppContext(session: session)
    let host = UIHostingController(rootView: BentoTheme {
        InkAppSettingsView(context: context, nav: InkNavigationCoordinator())
            .environment(session)
    })
    // SwiftUI constructs the underlying scroll view only after a window hosts the form.
    let bounds = CGRect(x: 0, y: 0, width: 390, height: 600)
    let window = UIWindow(frame: bounds)
    window.rootViewController = host
    window.isHidden = false
    defer {
        window.isHidden = true
        window.rootViewController = nil
    }
    window.layoutIfNeeded()
    host.view.layoutIfNeeded()

    func scrollingForm(_ view: UIView) -> UIScrollView? {
        if let scroll = view as? UIScrollView, scroll.contentSize.height > scroll.bounds.height {
            return scroll
        }
        for child in view.subviews {
            if let form = scrollingForm(child) { return form }
        }
        return nil
    }
    let form = try #require(scrollingForm(host.view))
    for fraction: CGFloat in [0.25, 0.5, 1, 0.5, 0] {
        form.setContentOffset(CGPoint(x: 0, y: (form.contentSize.height - form.bounds.height) * fraction), animated: false)
        host.view.layoutIfNeeded()
        #expect(form.contentSize.height.isFinite && form.contentSize.height > form.bounds.height)
    }
}

@MainActor @Test func creatorManagementSheetRendersForDirectoryAndChapter() throws {
    let session = IgngSessionManager(
        configuration: .init(clientID: "test", scheme: "example"),
        sessionStore: KeychainSessionStore(backing: InMemorySessionBacking())
    )
    let context = InkAppContext(session: session)
    let chapter: InkJSONObject = ["id": .string("a"), "name": .string("章节"), "kind": .string("CHAPTER")]
    let folder: InkJSONObject = ["id": .string("b"), "name": .string("分卷"), "kind": .string("FOLDER")]
    let rows = [chapter, folder]
    let book: InkJSONObject = ["id": .int(7), "version": .int(2), "nodes": .array(rows.map(InkJSONValue.object))]
    for row in rows {
        let node = try #require(InkManagedNode(id: row.str("id"), book: book, siblings: rows))
        let root = InkNodeManagementSheet(context: context, node: node, readOnly: false) { _ in
            Issue.record("Rendering a sheet must not trigger a mutation")
        }
        let host = UIHostingController(rootView: root)
        host.loadViewIfNeeded()
        host.view.frame = CGRect(x: 0, y: 0, width: 390, height: 422)
        host.view.layoutIfNeeded()
        let size = host.sizeThatFits(in: host.view.bounds.size)
        #expect(size.width > 0 && size.height > 0)
    }
}
#endif

@Test func comicQueueReconcilesAlreadySavedPagesAndRejectsPartialChanges() throws {
    let folder: InkJSONObject = ["id": .string("folder"), "kind": .string("FOLDER")]
    let existing: InkJSONObject = ["id": .string("old"), "parentId": .string("folder"), "order": .int(7)]
    var draft: InkJSONObject = [
        "id": .int(5), "bodyFormatVersion": .int(2), "version": .int(3),
        "nodes": .array([.object(folder), .object(existing)])
    ]
    let batch = InkComicBatch(id: UUID(), work: 5, folder: "folder", title: "测试", unmeteredOnly: false,
                              pages: [.init(id: UUID(), mediaID: "a"), .init(id: UUID(), mediaID: "b")])
    let changes = try batch.changes(in: draft)
    #expect(changes.map { $0.num("order") } == [8, 9])
    draft["nodes"] = .array([.object(folder), .object(changes[0])])
    #expect(throws: InkTransferError.self) { try batch.changes(in: draft) }
    draft["nodes"] = .array(([folder] + changes).map(InkJSONValue.object))
    #expect(try batch.changes(in: draft).isEmpty)
    draft["nodes"] = .array([])
    #expect(throws: InkTransferError.self) { try batch.changes(in: draft) }
}
