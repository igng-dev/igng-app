import Foundation
import Testing
@testable import IGNGCore

@Test func reviewConfirmationsFollowExactVersionedURLs() throws {
    let base = "https://example.test/api/v1"
    let session = ReviewSession(apiBase: base, generation: { 1 })
    let target = try #require(URL(string: "\(base)/resource/1"))
    let file = try #require(URL(string: "\(base)/files/7?context=1&version=42"))
    #expect(session.headers(for: target)[ReviewSession.ackHeader] == nil)
    #expect(session.confirm(target, challenge: "signed"))
    #expect(session.headers(for: file)[ReviewSession.ackHeader] == nil)
    session.bindAttachments(target, urls: [file])
    #expect(session.headers(for: file)[ReviewSession.ackHeader] == "signed")
    #expect(session.headers(for: file.deletingLastPathComponent())[ReviewSession.ackHeader] == nil)
    #expect(!session.confirm(target, challenge: "bad\r\nheader"))
    for path in ["https://external.test/api/v1/f", "http://example.test/api/v1/f",
                 "https://example.test:9000/api/v1/f", "https://example.test/api/v10/f"] {
        let url = try #require(URL(string: path))
        #expect(!session.confirm(url, challenge: "signed"))
        #expect(session.headers(for: url).isEmpty)
    }
}

@Test func scopedReviewSessionExpiresOnTimeAndAccountChange() throws {
    final class Clock: @unchecked Sendable { var time = 0.0; var user = 1 }
    let clock = Clock()
    let base = "https://example.test/api/v1"
    let root = try #require(URL(string: "\(base)/resource/1"))
    let session = ReviewSession(apiBase: base, generation: { clock.user }, now: { clock.time })
    let identifier = session.headers(for: root)[ReviewSession.sessionHeader]
    #expect(session.confirm(root, challenge: "root", subject: ""))
    #expect(session.confirm(root, challenge: "child", subject: "item2"))
    #expect(session.headers(for: root.appendingPathComponent("files"))[ReviewSession.ackHeader] == "root,child")
    #expect(session.confirm(root, challenge: "volume,chapter", subject: "item3"))
    #expect(session.headers(for: root.appendingPathComponent("files"))[ReviewSession.ackHeader] == "root,volume,chapter,child")
    #expect(!session.confirm(root, challenge: "a,,b", subject: "item3"))
    #expect(!session.confirm(root, challenge: "1,2,3,4,5,6,7,8,9", subject: "item4"))
    let other = try #require(URL(string: "\(base)/resource/10"))
    #expect(session.headers(for: other)[ReviewSession.ackHeader] == nil)
    #expect(session.hasConfirmation(root, subjects: ["", "cover"]))
    #expect(!session.hasConfirmation(root, subjects: ["cover"]))
    clock.time += 1800
    #expect(!session.hasConfirmation(root, subjects: ["", "cover"]))
    #expect(session.headers(for: root)[ReviewSession.ackHeader] == nil)
    #expect(session.confirm(root, challenge: "new"))
    #expect(session.confirm(root, challenge: "cover", subject: "cover"))
    clock.user += 1
    #expect(!session.hasConfirmation(root, subjects: ["", "cover"]))
    #expect(session.headers(for: root)[ReviewSession.sessionHeader] != identifier)
    #expect(session.headers(for: root)[ReviewSession.ackHeader] == nil)
}
