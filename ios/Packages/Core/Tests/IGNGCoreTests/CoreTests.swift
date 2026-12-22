import Foundation
import SwiftUI
import Testing
@testable import IGNGCore

@Test func androidPaletteContract() {
    #expect(BentoAppearance.system.palette(system: .light).canvas.value == 0xFFF5F6F8)
    #expect(BentoAppearance.system.palette(system: .dark).tile.value == 0xFF151B23)
    #expect(BentoAppearance.dark.palette(system: .light).accent.value == 0xFF58A6FF)
    #expect(BentoAppearance.light.palette(system: .dark).accent.value == 0xFF2563EB)
    #expect(BentoPalette.light.line.value == 0x120F172A)
    #expect(BentoPalette.dark.line.value == 0x14FFFFFF)
    #expect(BentoPalette.light.reader(.inkDark).canvas == BentoPalette.dark.canvas)
    #expect(BentoPalette.dark.reader(.warmPaper).tile.value == 0xFF211C16)
    #expect(BentoPalette.light.reader(.warmPaper).textPrimary.value == 0xFF2C261F)
}

@Test func typeAndGeometry() {
    #expect(BentoType.heroTitle.size == 24)
    #expect(BentoType.pageTitle.height == 28)
    #expect(BentoType.body.height >= 1.5 * BentoType.body.size)
    #expect(BentoType.metricLarge.tabular && BentoType.meta.tabular && BentoType.mono.mono)
    #expect(BentoStroke.hairline == 0.5)
    #expect(BentoRadius.card == BentoRadius.tile)
    #expect([BentoRadius.xs, BentoRadius.sm, BentoRadius.md, BentoRadius.lg, BentoRadius.xl] == [6, 10, 12, 14, 18])
    #expect(BentoSpacing.inset == 16)
}

@Test func motionPreferences() {
    #expect(BentoMotion.full.timing == .init(micro: 150, normal: 220, macro: 300, ambient: 450))
    #expect(BentoMotion.calm.timing == .init(micro: 120, normal: 180, macro: 220, ambient: 280))
    #expect(BentoMotion.full.staggerMilliseconds(index: 12) == 160)
    for preference in BentoMotion.allCases {
        let effective = preference.resolved(reduceMotion: true)
        #expect(effective == .reduced)
        #expect(effective.timing.ambient == 0)
        #expect(effective.staggerMilliseconds(index: 2) == 0)
        #expect(preference.resolved(reduceMotion: false) == preference)
    }
}

private let schemes = ["net.igng.bbs", "net.igng.mcstatus", "net.igng.ink"]

@Test(arguments: schemes)
func callbacks(scheme: String) throws {
    let config = OAuthConfiguration(clientID: "test", scheme: scheme)
    let redirect = "\(scheme)://auth/callback"
    #expect(config.redirectURI == redirect)
    let success = try #require(URL(string: redirect + "?code=a%2Bb&state=abc"))
    #expect(config.parse(success, expectedState: "abc") == .authorized(code: "a+b"))
    #expect(config.parse(success, expectedState: "wrong") == nil)
    let denial = try #require(URL(string: redirect + "?state=abc&error=access_denied"))
    #expect(config.parse(denial, expectedState: "abc") == .denied)
    for other in schemes where other != scheme {
        #expect(OAuthConfiguration(clientID: "test", scheme: other).parse(success, expectedState: "abc") == nil)
    }
    for path in ["user@auth/callback", "auth:443/callback", "auth:/callback", "auth.example/callback",
                 "auth/callback/", "auth/%63allback", "auth/callback/../callback"] {
        let url = try #require(URL(string: "\(scheme)://\(path)?code=x&state=abc"))
        #expect(config.parse(url, expectedState: "abc") == nil)
    }
    for query in ["code=a", "state=abc", "state=abc&code=", "state=abc&code=a#frag",
                  "state=abc&code=a&error=x", "state=abc&state=abc&code=a",
                  "state=abc&code=a&%63ode=b", "state=abc&error=&code=x"] {
        let url = try #require(URL(string: redirect + "?" + query))
        #expect(config.parse(url, expectedState: "abc") == nil)
    }
}

@Test func lifecycle() throws {
    let config = OAuthConfiguration(clientID: "test", scheme: "example")
    let now = Date()
    var request = OAuthRequest(configuration: config, now: now)
    func callback(_ state: String) throws -> URL {
        try #require(URL(string: config.redirectURI + "?state=\(state)&code=demo"))
    }
    let valid = try callback(request.state)
    let wrong = try callback("other")
    #expect(request.consume(wrong) == nil)
    #expect(request.consume(valid) == .authorized(code: "demo"))
    #expect(request.consume(valid) == nil)
    var next = OAuthRequest(configuration: config, now: now)
    let expired = try callback(next.state)
    #expect(next.consume(valid) == nil)
    #expect(next.consume(expired, now: now.addingTimeInterval(300)) == nil)
    next.cancel()
    #expect(next.consume(expired, now: now) == nil)
}
