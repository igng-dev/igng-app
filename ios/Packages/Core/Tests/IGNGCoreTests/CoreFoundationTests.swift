import Foundation
import Testing
@testable import IGNGCore

// MARK: - Mock URLProtocol

private final class MockURLProtocol: URLProtocol, @unchecked Sendable {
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
    config.protocolClasses = [MockURLProtocol.self]
    config.httpAdditionalHeaders = ["X-Mock-ID": mockID]
    return config
}

private final class CounterBox: @unchecked Sendable {
    private let lock = NSLock()
    private var value = 0
    func increment() -> Int {
        lock.withLock {
            value += 1
            return value
        }
    }
    func get() -> Int { lock.withLock { value } }
}

private final class ArrayBox<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var values: [T] = []
    func append(_ value: T) { lock.withLock { values.append(value) } }
    func get() -> [T] { lock.withLock { values } }
}

private final class ValueBox<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var value: T
    init(_ value: T) { self.value = value }
    func get() -> T { lock.withLock { value } }
    func set(_ next: T) { lock.withLock { value = next } }
}

// MARK: - Endpoints & Formatters

@Test func endpointsAndHostIsolation() {
    let endpoints = IgngEndpoints.production
    #expect(endpoints.apiV1Base == "https://www.igng.net/api/v1")
    #expect(endpoints.oauthAuthorizeURL == "https://sso.igng.net/oauth/authorize")
    #expect(endpoints.oauthTokenURL == "https://sso.igng.net/api/oauth/token")
    #expect(endpoints.isTrustedAuthHost("https://www.igng.net/api/v1/users/me"))
    #expect(endpoints.isTrustedAuthHost("https://sso.igng.net/api/oauth/token"))
    #expect(!endpoints.isTrustedAuthHost("https://cdn.example.com/image.png"))
    #expect(!endpoints.isTrustedAuthHost("https://api.github.com/repos/igng-dev/igng-app/releases"))
    #expect(endpoints.resolveMediaURL("/api/v1/media/med_1/content")?.absoluteString == "https://www.igng.net/api/v1/media/med_1/content")
    #expect(endpoints.resolveMediaURL("http://q.qlogo.cn/head?a=1")?.absoluteString == "https://q.qlogo.cn/head?a=1")
    #expect(endpoints.resolveMediaURL("  ") == nil)
    #expect(V1ID.user(42) == "usr_42")
    #expect(V1ID.parseNumeric("med_99") == 99)
}

@Test func formatters() {
    #expect(IgngFormatters.compactNumber(999) == "999")
    #expect(IgngFormatters.compactNumber(1_500) == "1.5k")
    #expect(IgngFormatters.compactNumber(12_300) == "1.2万")
    #expect(IgngFormatters.compactNumber(120_000) == "12万")
    #expect(IgngFormatters.formatBytes(512) == "512 B")
    #expect(IgngFormatters.formatBytes(2048) == "2 KB")
    let now = Date(timeIntervalSince1970: 1_700_000_000)
    let iso10sAgo = ISO8601DateFormatter().string(from: now.addingTimeInterval(-10))
    let iso2hAgo = ISO8601DateFormatter().string(from: now.addingTimeInterval(-7200))
    #expect(IgngFormatters.relativeTime(iso10sAgo, now: now) == "刚刚")
    #expect(IgngFormatters.relativeTime(iso2hAgo, now: now) == "2 小时前")
}

// MARK: - PKCE RFC 7636

@Test func pkceMatchesRFC7636Vector() {
    let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    let expected = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
    #expect(PkceGenerator.generateCodeChallenge(verifier) == expected)

    let a = PkceGenerator.generate()
    let b = PkceGenerator.generate()
    #expect((43...128).contains(a.verifier.count))
    #expect(a.state.count >= 20)
    #expect(a.verifier != b.verifier)
    #expect(a.state != b.state)
    #expect(PkceGenerator.generateCodeChallenge(a.verifier) == a.challenge)
}

// MARK: - ApiError Classification & Envelope

@Test func apiErrorClassificationAndDecoding() throws {
    #expect(ApiError(statusCode: 401, errorCode: "auth.token_expired").isSessionAuthFailure)
    #expect(ApiError(statusCode: 401, errorCode: "auth.token_invalid").isSessionAuthFailure)
    #expect(ApiError(statusCode: 401, errorCode: "auth.session_revoked").isSessionAuthFailure)
    #expect(ApiError(statusCode: 401, errorCode: nil).isSessionAuthFailure)
    #expect(!ApiError(statusCode: 401, errorCode: "auth.credential_invalid").isSessionAuthFailure)
    #expect(!ApiError(statusCode: 401, errorCode: "domain.password_invalid").isSessionAuthFailure)
    #expect(ApiError(statusCode: 429, errorCode: "rate_limit.exceeded").isRateLimited)
    #expect(ApiError(statusCode: 400, errorCode: "feature.daily_limit_exceeded").isRateLimited)

    let raw = Data("""
    {"error":{"code":"media.too_large","message":"too big","details":[{"field":"file","issue":"size"}]},"request_id":"req_abc"}
    """.utf8)
    let env = try JSONDecoder().decode(ApiErrorEnvelopeDTO.self, from: raw)
    #expect(env.error.code == "media.too_large")
    #expect(env.requestID == "req_abc")
    #expect(env.error.details.first?.field == "file")
}

// MARK: - Keychain Session Store (In-Memory Backing)

@MainActor
@Test func lateRotationCannotSwitchAccountsOrRestoreRemovedAccount() {
    let store = KeychainSessionStore(backing: InMemorySessionBacking())
    let box = SessionSnapshotBox()
    let first = SavedAccount(userID: 1, username: "first", accessToken: UUID().uuidString, refreshToken: UUID().uuidString)
    let second = SavedAccount(userID: 2, username: "second", accessToken: UUID().uuidString, refreshToken: UUID().uuidString)
    var rotated = first
    rotated.accessToken = UUID().uuidString
    rotated.refreshToken = UUID().uuidString
    store.saveOrUpdateAccount(first)
    store.saveOrUpdateAccount(second)
    box.update(token: second.accessToken, bumpGeneration: true)
    #expect(box.commitRotation(rotated, replacing: first, store: store) == .transientFailure)
    #expect(store.activeAccount() == second)
    #expect(box.currentToken() == second.accessToken)
    #expect(store.loadAccounts().contains(rotated))
    _ = store.removeAccount(userID: first.userID)
    #expect(box.commitRotation(first, replacing: rotated, store: store) == .transientFailure)
    #expect(store.loadAccounts() == [second])
}

@Test func sessionStoreVaultLifecycle() {
    let store = KeychainSessionStore(backing: InMemorySessionBacking())
    let d1 = store.getOrCreateDeviceID()
    let d2 = store.getOrCreateDeviceID()
    #expect(d1 == d2)
    #expect(d1.hasPrefix("dev_"))

    let a1 = SavedAccount(userID: 1, username: "alice", accessToken: "tok1", refreshToken: "ref1")
    let a2 = SavedAccount(userID: 2, username: "bob", accessToken: "tok2", refreshToken: "ref2")
    store.saveOrUpdateAccount(a1, makeActive: true)
    store.saveOrUpdateAccount(a2, makeActive: true)
    #expect(store.loadAccounts().count == 2)
    #expect(store.activeAccount()?.userID == 2)
    #expect(store.setActiveUser(userID: 1)?.username == "alice")
    #expect(store.removeAccount(userID: 1)?.userID == 2)
    store.clearAllAccounts()
    #expect(store.loadAccounts().isEmpty)
    #expect(store.activeAccount() == nil)

    let pending = OAuthPendingRequest(state: "st_123", codeVerifier: "ver_456", createdAtEpochSec: 1000)
    store.savePendingOAuth(pending)
    #expect(store.consumePendingOAuth(state: "wrong", nowEpochSec: 1010) == nil)
    #expect(store.consumePendingOAuth(state: "st_123", nowEpochSec: 1010)?.codeVerifier == "ver_456")
    #expect(store.consumePendingOAuth(state: "st_123", nowEpochSec: 1010) == nil)

    store.savePendingOAuth(OAuthPendingRequest(state: "st_exp", codeVerifier: "v", createdAtEpochSec: 1000))
    #expect(store.consumePendingOAuth(state: "st_exp", nowEpochSec: 2000) == nil)
}

// MARK: - SingleFlightTokenRefresher

@Test func singleFlightCoalescesConcurrent401s() async {
    let token = ValueBox("tok-v1")
    let calls = CounterBox()
    let refresher = SingleFlightTokenRefresher(
        currentTokenProvider: { token.get() },
        refreshBlock: { failed in
            _ = calls.increment()
            #expect(failed == "tok-v1")
            try? await Task.sleep(for: .milliseconds(40))
            token.set("tok-v2")
            return .refreshed("tok-v2")
        }
    )

    let results = await withTaskGroup(of: TokenRefreshResult.self) { group in
        for _ in 0..<8 {
            group.addTask { await refresher.refreshIfNeeded(failedAccessToken: "tok-v1") }
        }
        var collected: [TokenRefreshResult] = []
        for await item in group { collected.append(item) }
        return collected
    }
    #expect(calls.get() == 1)
    #expect(results.allSatisfy { $0 == .refreshed("tok-v2") })
}

@Test func singleFlightTransientCooldownAndRecovery() async {
    let token = ValueBox("tok-v1")
    let calls = CounterBox()
    let now = ValueBox(Date(timeIntervalSince1970: 1_000))
    let fail = ValueBox(true)
    let refresher = SingleFlightTokenRefresher(
        currentTokenProvider: { token.get() },
        transientFailureCooldown: 8,
        clock: { now.get() },
        refreshBlock: { _ in
            _ = calls.increment()
            if fail.get() { return .transientFailure }
            token.set("tok-v2")
            return .refreshed("tok-v2")
        }
    )

    #expect(await refresher.refreshIfNeeded(failedAccessToken: "tok-v1") == .transientFailure)
    #expect(calls.get() == 1)

    now.set(now.get().addingTimeInterval(4))
    #expect(await refresher.refreshIfNeeded(failedAccessToken: "tok-v1") == .transientFailure)
    #expect(calls.get() == 1)

    now.set(now.get().addingTimeInterval(5))
    fail.set(false)
    #expect(await refresher.refreshIfNeeded(failedAccessToken: "tok-v1") == .refreshed("tok-v2"))
    #expect(calls.get() == 2)
}

// MARK: - IgngHttpClient Isolation, Idempotency, 304, Refresh & Anonymous Fallback

@Test func httpClientIsolatesBearerHeadersAndAddsIdempotencyKey() async throws {
    let id = UUID().uuidString
    defer { MockURLProtocol.unregister(id: id) }

    let captured = ArrayBox<(String, String?, String?, String?)>()
    MockURLProtocol.register(id: id) { request in
        captured.append((
            request.url?.absoluteString ?? "",
            request.value(forHTTPHeaderField: "Authorization"),
            request.value(forHTTPHeaderField: "X-Client-Id"),
            request.value(forHTTPHeaderField: "Idempotency-Key")
        ))
        let resp = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (resp, Data("{}".utf8))
    }

    let config = IgngClientConfig(clientID: "igng_test_ios", clientVersion: "3.27.0", userAgent: "Test/3.27.0")
    let client = IgngHttpClient(
        config: config,
        deviceIDProvider: { "dev_unit" },
        tokenProvider: { "secret-token" },
        apiSessionConfiguration: makeMockSessionConfig(mockID: id),
        mediaSessionConfiguration: makeMockSessionConfig(mockID: id)
    )

    _ = try await client.postRaw("/sample", bodyJSON: "{}")
    _ = try await client.getRaw("https://third-party.example.com/public.png")

    let records = captured.get()
    #expect(records.count == 2)
    #expect(records[0].1 == "Bearer secret-token")
    #expect(records[0].2 == "igng_test_ios")
    #expect(records[0].3?.isEmpty == false)
    // Untrusted host must NEVER receive Bearer token or client headers.
    #expect(records[1].1 == nil)
    #expect(records[1].2 == nil)
    #expect(records[1].3 == nil)
}

@Test func httpClientBusiness401SkipsRefreshAndAuth401Refreshes() async throws {
    let id = UUID().uuidString
    defer { MockURLProtocol.unregister(id: id) }

    let token = ValueBox("access-v1")
    let refreshCount = CounterBox()
    let seenAuth = ArrayBox<String?>()

    MockURLProtocol.register(id: id) { request in
        let auth = request.value(forHTTPHeaderField: "Authorization")
        seenAuth.append(auth)
        let path = request.url?.path ?? ""
        if path.hasSuffix("/business") {
            let resp = HTTPURLResponse(url: request.url!, statusCode: 401, httpVersion: nil, headerFields: nil)!
            return (resp, Data(#"{"error":{"code":"auth.credential_invalid","message":"wrong credential"}}"#.utf8))
        }
        if auth == "Bearer access-v1" {
            let resp = HTTPURLResponse(url: request.url!, statusCode: 401, httpVersion: nil, headerFields: nil)!
            return (resp, Data(#"{"error":{"code":"auth.token_expired","message":"expired"}}"#.utf8))
        }
        let resp = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (resp, Data(#"{"code":"ok","message":"retried"}"#.utf8))
    }

    let refresher = SingleFlightTokenRefresher(
        currentTokenProvider: { token.get() },
        refreshBlock: { _ in
            _ = refreshCount.increment()
            token.set("access-v2")
            return .refreshed("access-v2")
        }
    )
    let client = IgngHttpClient(
        config: IgngClientConfig(clientID: "igng_test_ios", clientVersion: "3.27.0", userAgent: "Test/3.27.0"),
        deviceIDProvider: { "dev_unit" },
        tokenProvider: { token.get() },
        tokenRefresher: refresher,
        apiSessionConfiguration: makeMockSessionConfig(mockID: id),
        mediaSessionConfiguration: makeMockSessionConfig(mockID: id)
    )

    // Business 401 must NOT trigger refresh
    await #expect(throws: ApiError.self) {
        _ = try await client.getRaw("/business", requireAuth: true)
    }
    #expect(refreshCount.get() == 0)

    // Session 401 refreshes once and retries transparently
    let res: ApiErrorBodyDTO = try await client.get("/protected", requireAuth: true)
    #expect(res.message == "retried")
    #expect(refreshCount.get() == 1)
}

@Test func httpClientConditional304AndAnonymousFallbackOn503() async throws {
    let id = UUID().uuidString
    defer { MockURLProtocol.unregister(id: id) }

    MockURLProtocol.register(id: id) { request in
        let path = request.url?.path ?? ""
        if path.hasSuffix("/etag") {
            if request.value(forHTTPHeaderField: "If-None-Match") == "\"v1\"" {
                let resp = HTTPURLResponse(url: request.url!, statusCode: 304, httpVersion: nil, headerFields: ["ETag": "\"v1\""])!
                return (resp, Data())
            }
            let resp = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: ["ETag": "\"v1\""])!
            return (resp, Data(#"{"code":"ok","message":"fresh"}"#.utf8))
        }
        // Public endpoint returns 503 auth dependency unavailable when Bearer is sent
        if request.value(forHTTPHeaderField: "Authorization") != nil {
            let resp = HTTPURLResponse(url: request.url!, statusCode: 503, httpVersion: nil, headerFields: nil)!
            return (resp, Data(#"{"error":{"code":"server.dependency_unavailable"}}"#.utf8))
        }
        let resp = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (resp, Data(#"{"code":"ok","message":"anon"}"#.utf8))
    }

    let client = IgngHttpClient(
        config: IgngClientConfig(clientID: "igng_test_ios", clientVersion: "3.27.0", userAgent: "Test/3.27.0"),
        deviceIDProvider: { "dev_unit" },
        tokenProvider: { "tok" },
        apiSessionConfiguration: makeMockSessionConfig(mockID: id),
        mediaSessionConfiguration: makeMockSessionConfig(mockID: id)
    )

    let first: ConditionalJSONResponse<ApiErrorBodyDTO> = try await client.getConditional("/etag")
    guard case .modified(let body, let etag) = first else {
        Issue.record("Expected modified response")
        return
    }
    #expect(body.message == "fresh")
    #expect(etag == "\"v1\"")

    let second: ConditionalJSONResponse<ApiErrorBodyDTO> = try await client.getConditional("/etag", ifNoneMatch: etag)
    guard case .notModified(let sameETag) = second else {
        Issue.record("Expected 304 response")
        return
    }
    #expect(sameETag == "\"v1\"")

    let fallback: ApiErrorBodyDTO = try await client.get("/public", requireAuth: false)
    #expect(fallback.message == "anon")
}

// MARK: - IgngSwrCache

@Test func swrCacheTTLScopeInvalidationAnd304() async throws {
    let now = ValueBox(Date(timeIntervalSince1970: 10_000))
    let cache = IgngSwrCache(diskCache: nil, clock: { now.get() })
    let fetches = CounterBox()

    let v1 = try await cache.fetchConditional(key: "feed", scope: .sessionAware, policy: .standard, tags: ["home"]) { inm in
        _ = fetches.increment()
        #expect(inm == nil)
        return .modified("data-v1", etag: "\"e1\"")
    }
    #expect(v1 == "data-v1")
    #expect(fetches.get() == 1)

    // Within TTL -> zero network fetches
    let vCached = try await cache.fetch(key: "feed", scope: .sessionAware, policy: .standard) {
        _ = fetches.increment()
        return "unexpected"
    }
    #expect(vCached == "data-v1")
    #expect(fetches.get() == 1)

    // Soft tag invalidation -> sends ETag and renews on 304
    await cache.markStale(tags: "home")
    let vRenewed: String = try await cache.fetchConditional(key: "feed", scope: .sessionAware, policy: .standard, tags: ["home"]) { inm in
        _ = fetches.increment()
        #expect(inm == "\"e1\"")
        return .notModified(etag: "\"e1\"")
    }
    #expect(vRenewed == "data-v1")
    #expect(fetches.get() == 2)

    // Public entry survives session switch; session-aware entry is evicted
    await cache.put(owner: cache.owner(), key: "pub", data: "rules", scope: .public)
    await cache.updateSessionStamp("u42:active")
    #expect(await cache.peek(key: "feed", as: String.self, scope: .sessionAware) == nil)
    #expect(await cache.peek(key: "pub", as: String.self, scope: .public)?.data == "rules")
}

// MARK: - MarkdownParser

@Test func markdownParserBlocks() {
    let md = """
    # Heading 1

    Hello world

    > A quote

    - One
    - Two

    1. First
    2. Second

    ```swift
    let x = 1
    ```

    ![cover](/api/v1/media/med_1/content)

    ---
    """
    let blocks = MarkdownParser.parse(md)
    #expect(blocks == [
        .heading(level: 1, text: "Heading 1"),
        .paragraph("Hello world"),
        .quote("A quote"),
        .bulletList(["One", "Two"]),
        .orderedList(["First", "Second"]),
        .codeBlock(language: "swift", code: "let x = 1"),
        .image(alt: "cover", url: "/api/v1/media/med_1/content"),
        .divider,
    ])
}

@Test func logoutKeysBothAuthenticationPaths() async {
    let id = UUID().uuidString
    defer { MockURLProtocol.unregister(id: id) }
    let requests = ArrayBox<URLRequest>()
    MockURLProtocol.register(id: id) { request in
        requests.append(request)
        return (HTTPURLResponse(url: request.url!, statusCode: 204, httpVersion: nil, headerFields: nil)!, Data())
    }
    let client = IgngOAuthClient(
        config: .init(configuration: .init(clientID: "test", scheme: "example")),
        sessionStore: .init(backing: InMemorySessionBacking()),
        sessionConfiguration: makeMockSessionConfig(mockID: id)
    )
    #expect(await client.logout(refreshToken: UUID().uuidString))
    #expect(await client.logout(accessToken: UUID().uuidString))
    let calls = requests.get()
    #expect(calls.count == 2)
    #expect(calls.allSatisfy { $0.value(forHTTPHeaderField: "Idempotency-Key")?.isEmpty == false })
    #expect(calls.first?.value(forHTTPHeaderField: "Authorization") == nil)
    #expect(calls.last?.value(forHTTPHeaderField: "Authorization") != nil)
}
