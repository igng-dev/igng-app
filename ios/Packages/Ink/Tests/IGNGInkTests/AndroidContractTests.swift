#if os(macOS)
import Foundation
import IGNGCore
import Testing
@testable import IGNGInk

// Decode the same v1 responses Android ships in the repository. The simulator
// cannot access source files on the host, so run this in the SwiftPM test leg.
@Test func inkAndroidContractFixtures() throws {
    let root = (0..<6).reduce(URL(fileURLWithPath: #filePath)) { url, _ in url.deletingLastPathComponent() }
    let fixtures = root.appendingPathComponent("features/ink/data/src/test/resources/fixtures/v1")
    let decoder = IgngJSON.makeDecoder()

    func check<T: Decodable>(_ name: String, _ type: T.Type) throws {
        let data = try Data(contentsOf: fixtures.appendingPathComponent(name + ".json"))
        do { _ = try decoder.decode(type, from: data) }
        catch { Issue.record("\(name) cannot decode as \(type) — \(error)") }
    }

    let work = try decoder.decode(InkWorkDetailDTO.self, from: Data(contentsOf: fixtures.appendingPathComponent("work_warning.json")))
    #expect(work.requiresWarning && !work.permitsOffline && work.nodes.isEmpty && work.mediaURLs.isEmpty)
    let node = try decoder.decode(InkNodeDetailDTO.self, from: Data(contentsOf: fixtures.appendingPathComponent("node_warning.json")))
    #expect(node.requiresWarning && !node.permitsOffline && node.node.blocks.isEmpty && node.pages.isEmpty)

    try check("bootstrap", InkBootstrapDTO.self)
    try check("author_page", InkAuthorPageDTO.self)
    try check("bookmarks", InkBookmarksResponseDTO.self)
    try check("comic_node", InkNodeDetailDTO.self)
    try check("comments", InkCommentsResponseDTO.self)
    try check("creator_node", InkJSONObject.self)
    try check("essays", InkEssaysResponseDTO.self)
    try check("following_authors", InkFollowingAuthorsDTO.self)
    try check("library", InkLibraryDTO.self)
    try check("library_stats", InkLibraryStatsDTO.self)
    try check("material_repo_tree", InkMaterialRepoTreeDTO.self)
    try check("moderation_appeals", InkMyModerationDTO.self)
    try check("novel_node", InkNodeDetailDTO.self)
    try check("reader_bundle", InkReaderBundleDTO.self)
    try check("reading_resolve", InkReadingResolveResponseDTO.self)
    try check("reading_state", InkReadingStateDTO.self)
    try check("reading_sync", InkReadingSyncResponseDTO.self)
    try check("reading_sync_batch", InkReadingSyncBatchResponseDTO.self)
    try check("recommend", InkRecommendResponseDTO.self)
    try check("tags", InkTagsResponseDTO.self)
    try check("work_detail", InkWorkDetailDTO.self)
    try check("works_list", InkWorksListDTO.self)
}
#endif
