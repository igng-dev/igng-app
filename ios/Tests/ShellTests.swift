import XCTest

final class ShellTests: XCTestCase {
    func testInstalledIdentityAndCallback() throws {
        let bundle = Bundle.main
        let name = try XCTUnwrap(bundle.object(forInfoDictionaryKey: "CFBundleName") as? String)
        let expected = try XCTUnwrap(["BBS": "net.igng.bbs", "MC": "net.igng.mcstatus", "Ink": "net.igng.ink"][name])
        XCTAssertEqual(bundle.bundleIdentifier, expected)
        XCTAssertEqual(bundle.object(forInfoDictionaryKey: "OAuthClientID") as? String, "igng_\(name.lowercased())_ios")
        let types = try XCTUnwrap(bundle.object(forInfoDictionaryKey: "CFBundleURLTypes") as? [[String: Any]])
        XCTAssertEqual(types.count, 1)
        XCTAssertEqual(types.first?["CFBundleURLSchemes"] as? [String], [expected])
        XCTAssertEqual(bundle.object(forInfoDictionaryKey: "UIDeviceFamily") as? [Int], [1, 2])
        XCTAssertEqual(bundle.object(forInfoDictionaryKey: "MinimumOSVersion") as? String, "17.4")
    }
}
