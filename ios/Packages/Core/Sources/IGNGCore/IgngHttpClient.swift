import Foundation

public struct IgngClientConfig: Equatable, Sendable {
    public let clientID: String
    public let clientVersion: String
    public let userAgent: String
    public let endpoints: IgngEndpoints

    public init(
        clientID: String,
        clientVersion: String,
        userAgent: String,
        endpoints: IgngEndpoints = .production
    ) {
        self.clientID = clientID
        self.clientVersion = clientVersion
        self.userAgent = userAgent
        self.endpoints = endpoints
    }
}

public struct MultipartPart: Sendable {
    public let fieldName: String
    public let fileName: String
    public let mimeType: String
    public let data: Data

    public init(fieldName: String, fileName: String, mimeType: String, data: Data) {
        self.fieldName = fieldName
        self.fileName = fileName
        self.mimeType = mimeType
        self.data = data
    }
}

public enum MultipartFormData {
    public static func encode(
        fields: [String: String] = [:],
        files: [MultipartPart],
        boundary: String = "IGNGBoundary-\(UUID().uuidString.replacingOccurrences(of: "-", with: ""))"
    ) -> (contentType: String, body: Data) {
        var body = Data()
        for (key, value) in fields.sorted(by: { $0.key < $1.key }) {
            body.appendUTF8("--\(boundary)\r\n")
            body.appendUTF8("Content-Disposition: form-data; name=\"\(escape(key))\"\r\n\r\n")
            body.appendUTF8("\(value)\r\n")
        }
        for file in files {
            body.appendUTF8("--\(boundary)\r\n")
            body.appendUTF8("Content-Disposition: form-data; name=\"\(escape(file.fieldName))\"; filename=\"\(escape(file.fileName))\"\r\n")
            body.appendUTF8("Content-Type: \(file.mimeType)\r\n\r\n")
            body.append(file.data)
            body.appendUTF8("\r\n")
        }
        body.appendUTF8("--\(boundary)--\r\n")
        return ("multipart/form-data; boundary=\(boundary)", body)
    }

    private static func escape(_ value: String) -> String {
        value.replacingOccurrences(of: "\"", with: "%22")
            .replacingOccurrences(of: "\r", with: "")
            .replacingOccurrences(of: "\n", with: "")
    }
}

private extension Data {
    mutating func appendUTF8(_ string: String) {
        if let encoded = string.data(using: .utf8) {
            append(encoded)
        }
    }
}

/// Strips `Authorization` and IGNG gateway identity headers whenever an HTTP redirect leaves
/// the configured trusted auth hosts.
private final class TrustedHostRedirectDelegate: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    private let endpoints: IgngEndpoints

    init(endpoints: IgngEndpoints) {
        self.endpoints = endpoints
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) {
        var request = request
        request.setValue(nil, forHTTPHeaderField: ReviewSession.sessionHeader)
        request.setValue(nil, forHTTPHeaderField: ReviewSession.ackHeader)
        guard let targetURL = request.url else {
            completionHandler(request)
            return
        }
        if endpoints.isTrustedAuthHost(targetURL), targetURL.scheme == response.url?.scheme,
           targetURL.host == response.url?.host, targetURL.port == response.url?.port {
            completionHandler(request)
        } else {
            var sanitized = request
            sanitized.setValue(nil, forHTTPHeaderField: "Authorization")
            sanitized.setValue(nil, forHTTPHeaderField: "X-Client-Id")
            sanitized.setValue(nil, forHTTPHeaderField: "X-Client-Version")
            sanitized.setValue(nil, forHTTPHeaderField: "X-Device-Id")
            completionHandler(sanitized)
        }
    }
}

/// Unified Client API v1 HTTP & media client backed by `URLSession`.
///
/// Guarantees:
/// - Injects `X-Client-Id`, `X-Client-Version`, `X-Device-Id`, and `User-Agent` on trusted hosts
/// - Strict trusted-host Bearer isolation (never attaches or redirects tokens to third-party hosts)
/// - Automatic `Idempotency-Key` on `/api/v1/` POST requests
/// - Optional `If-Match` optimistic locking and `If-None-Match` conditional 304 GETs
/// - Single-flight 401 refresh via `SingleFlightTokenRefresher` with session-generation safety
/// - Isolated `apiSession` and `mediaSession` pools so heavy image loads never starve API calls
public final class IgngHttpClient: @unchecked Sendable {
    @TaskLocal public static var unmeteredOnly = false

    public typealias ErrorMessageMapper = @Sendable (_ statusCode: Int, _ errorCode: String, _ serverMessage: String) -> String?

    public let config: IgngClientConfig
    public var endpoints: IgngEndpoints { config.endpoints }
    public let sessionExpiredNotifier: SessionExpiredNotifier?
    public let reviewSession: ReviewSession

    private let deviceIDProvider: @Sendable () -> String
    private let tokenProvider: @Sendable () -> String?
    private let tokenRefresher: SingleFlightTokenRefresher?
    private let hasInvalidatedSession: @Sendable () -> Bool
    private let errorMessageMapper: ErrorMessageMapper?
    private let apiSession: URLSession
    private let mediaSession: URLSession
    private let redirectDelegate: TrustedHostRedirectDelegate

    public init(
        config: IgngClientConfig,
        deviceIDProvider: @escaping @Sendable () -> String,
        tokenProvider: @escaping @Sendable () -> String?,
        tokenRefresher: SingleFlightTokenRefresher? = nil,
        sessionExpiredNotifier: SessionExpiredNotifier? = nil,
        hasInvalidatedSession: @escaping @Sendable () -> Bool = { false },
        errorMessageMapper: ErrorMessageMapper? = nil,
        apiSessionConfiguration: URLSessionConfiguration? = nil,
        mediaSessionConfiguration: URLSessionConfiguration? = nil
    ) {
        self.config = config
        self.deviceIDProvider = deviceIDProvider
        self.tokenProvider = tokenProvider
        self.tokenRefresher = tokenRefresher
        self.sessionExpiredNotifier = sessionExpiredNotifier
        self.reviewSession = ReviewSession(
            apiBase: config.endpoints.apiV1Base,
            generation: { tokenRefresher?.snapshot().generation ?? 0 }
        )
        self.hasInvalidatedSession = hasInvalidatedSession
        self.errorMessageMapper = errorMessageMapper
        self.redirectDelegate = TrustedHostRedirectDelegate(endpoints: config.endpoints)

        let apiConfig = (apiSessionConfiguration?.copy() as? URLSessionConfiguration) ?? .ephemeral
        if apiSessionConfiguration == nil {
            apiConfig.timeoutIntervalForRequest = 15
            apiConfig.timeoutIntervalForResource = 30
            apiConfig.httpMaximumConnectionsPerHost = 8
            apiConfig.waitsForConnectivity = false
        }
        self.apiSession = URLSession(configuration: apiConfig, delegate: redirectDelegate, delegateQueue: nil)

        let mediaConfig = (mediaSessionConfiguration?.copy() as? URLSessionConfiguration) ?? .default
        if mediaSessionConfiguration == nil {
            mediaConfig.timeoutIntervalForRequest = 20
            mediaConfig.timeoutIntervalForResource = 45
            mediaConfig.httpMaximumConnectionsPerHost = 12
            mediaConfig.urlCache = URLCache(
                memoryCapacity: 48 * 1024 * 1024,
                diskCapacity: 256 * 1024 * 1024,
                diskPath: "IGNGMediaCache"
            )
            mediaConfig.requestCachePolicy = .useProtocolCachePolicy
        }
        self.mediaSession = URLSession(configuration: mediaConfig, delegate: redirectDelegate, delegateQueue: nil)
    }

    deinit {
        apiSession.invalidateAndCancel()
        mediaSession.invalidateAndCancel()
    }

    public func buildURL(path: String, query: [String: String?] = [:]) throws -> URL {
        let raw: String
        if path.lowercased().hasPrefix("http://") || path.lowercased().hasPrefix("https://") {
            raw = path
        } else {
            let trimmed = path.drop { $0 == "/" }
            raw = "\(endpoints.apiV1Base)/\(trimmed)"
        }
        guard var components = URLComponents(string: raw) else {
            throw makeError(statusCode: 0, errorCode: "client.invalid_url", serverMessage: "无效的请求地址")
        }
        if !query.isEmpty {
            var items = components.queryItems ?? []
            for key in query.keys.sorted() {
                if let value = query[key] ?? nil, !value.isEmpty {
                    items.append(URLQueryItem(name: key, value: value))
                }
            }
            components.queryItems = items.isEmpty ? nil : items
        }
        guard let url = components.url else {
            throw makeError(statusCode: 0, errorCode: "client.invalid_url", serverMessage: "无效的请求地址")
        }
        return url
    }

    // MARK: - Typed Async API

    public func get<T: Decodable & Sendable>(
        _ path: String,
        query: [String: String?] = [:],
        requireAuth: Bool = false,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false,
        anonymous: Bool = false
    ) async throws -> T {
        try await requestJSON(
            method: "GET",
            path: path,
            query: query,
            bodyData: nil,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify,
            anonymous: anonymous
        )
    }

    public func getConditional<T: Decodable & Sendable>(
        _ path: String,
        query: [String: String?] = [:],
        ifNoneMatch: String? = nil,
        requireAuth: Bool = false,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false,
        anonymous: Bool = false
    ) async throws -> ConditionalJSONResponse<T> {
        let url = try buildURL(path: path, query: query)
        let forceAnonymous = anonymous && !requireAuth && (tokenOverride?.isEmpty ?? true)
        let session = (forceAnonymous || !(tokenOverride?.isEmpty ?? true)) ? nil : tokenRefresher?.snapshot()
        let maxAttempts = 2
        var lastError: ApiError?

        for attempt in 1...maxAttempts {
            let tokenBefore = forceAnonymous ? nil : (tokenOverride?.nilIfEmpty ?? tokenProvider()?.nilIfEmpty)
            if requireAuth && tokenBefore == nil {
                throw makeError(statusCode: 401, errorCode: "auth.token_missing", serverMessage: "请先登录 IGNG 账户")
            }

            let outcome = await executeWithSessionHandling(
                useMediaSession: false,
                allowAnonymousFallback: !requireAuth && (tokenOverride?.isEmpty ?? true),
                suppressAuthNotify: suppressAuthNotify || !(tokenOverride?.isEmpty ?? true) || forceAnonymous,
                allowRefresh: !forceAnonymous && (tokenOverride?.isEmpty ?? true),
                forceAnonymous: forceAnonymous,
                session: session
            ) { refreshedToken, skipAuth in
                let effectiveETag = (!forceAnonymous && skipAuth && tokenBefore != nil) ? nil : ifNoneMatch
                return self.makeRequest(
                    url: url,
                    method: "GET",
                    body: nil,
                    contentType: nil,
                    accept: "application/json",
                    idempotencyKey: nil,
                    ifMatch: nil,
                    ifNoneMatch: effectiveETag,
                    tokenOverride: skipAuth ? nil : (refreshedToken ?? tokenOverride),
                    skipAuth: skipAuth,
                    session: session
                )
            }

            switch outcome {
            case .notModified(let etag):
                return .notModified(etag: etag)
            case .success(let data, let etag, _):
                do {
                    let decoded = try IgngJSON.makeDecoder().decode(T.self, from: data)
                    return .modified(decoded, etag: etag)
                } catch {
                    throw makeError(statusCode: 200, errorCode: "client.parse_error", serverMessage: "响应解析失败")
                }
            case .failure(_, _, let error):
                lastError = error
                if error.isNetworkOrServer && attempt < maxAttempts && (tokenRefresher?.isCurrent(session) ?? true) {
                    try? await Task.sleep(for: .milliseconds(350 * attempt))
                    continue
                }
                throw error
            }
        }
        throw lastError ?? makeError(statusCode: 0, errorCode: "network.offline", serverMessage: "网络请求失败")
    }

    public func post<Req: Encodable & Sendable, Res: Decodable & Sendable>(
        _ path: String,
        body: Req,
        idempotencyKey: String? = nil,
        requireAuth: Bool = true,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false
    ) async throws -> Res {
        let data = try IgngJSON.makeEncoder().encode(body)
        return try await requestJSON(
            method: "POST",
            path: path,
            query: [:],
            bodyData: data,
            idempotencyKey: idempotencyKey,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify
        )
    }

    public func postEmpty<Res: Decodable & Sendable>(
        _ path: String,
        idempotencyKey: String? = nil,
        requireAuth: Bool = true
    ) async throws -> Res {
        try await requestJSON(
            method: "POST",
            path: path,
            query: [:],
            bodyData: Data("{}".utf8),
            idempotencyKey: idempotencyKey,
            requireAuth: requireAuth
        )
    }

    public func postNoContent<Req: Encodable & Sendable>(
        _ path: String,
        body: Req,
        idempotencyKey: String? = nil,
        requireAuth: Bool = true
    ) async throws {
        let data = try IgngJSON.makeEncoder().encode(body)
        try await requestNoContent(method: "POST", path: path, query: [:], bodyData: data, idempotencyKey: idempotencyKey, requireAuth: requireAuth)
    }

    public func postNoContent(
        _ path: String,
        bodyJSON: String = "{}",
        idempotencyKey: String? = nil,
        requireAuth: Bool = true
    ) async throws {
        try await requestNoContent(method: "POST", path: path, query: [:], bodyData: Data(bodyJSON.utf8), idempotencyKey: idempotencyKey, requireAuth: requireAuth)
    }

    public func patch<Req: Encodable & Sendable, Res: Decodable & Sendable>(
        _ path: String,
        body: Req,
        ifMatch: String? = nil,
        requireAuth: Bool = true
    ) async throws -> Res {
        let data = try IgngJSON.makeEncoder().encode(body)
        return try await requestJSON(
            method: "PATCH",
            path: path,
            query: [:],
            bodyData: data,
            ifMatch: ifMatch,
            requireAuth: requireAuth
        )
    }

    public func put<Req: Encodable & Sendable, Res: Decodable & Sendable>(
        _ path: String,
        body: Req,
        requireAuth: Bool = true
    ) async throws -> Res {
        let data = try IgngJSON.makeEncoder().encode(body)
        return try await requestJSON(
            method: "PUT",
            path: path,
            query: [:],
            bodyData: data,
            requireAuth: requireAuth
        )
    }

    public func delete<Res: Decodable & Sendable>(
        _ path: String,
        query: [String: String?] = [:],
        requireAuth: Bool = true
    ) async throws -> Res {
        try await requestJSON(
            method: "DELETE",
            path: path,
            query: query,
            bodyData: nil,
            requireAuth: requireAuth
        )
    }

    public func deleteNoContent(
        _ path: String,
        query: [String: String?] = [:],
        requireAuth: Bool = true
    ) async throws {
        try await requestNoContent(method: "DELETE", path: path, query: query, bodyData: nil, idempotencyKey: nil, requireAuth: requireAuth)
    }

    public func uploadMultipart<T: Decodable & Sendable>(
        _ path: String,
        fieldName: String,
        fileName: String,
        mimeType: String,
        data: Data,
        extraFields: [String: String] = [:],
        idempotencyKey: String? = nil,
        requireAuth: Bool = true
    ) async throws -> T {
        let raw = try await uploadMultipartRaw(
            path: path,
            fieldName: fieldName,
            fileName: fileName,
            mimeType: mimeType,
            data: data,
            extraFields: extraFields,
            idempotencyKey: idempotencyKey,
            requireAuth: requireAuth
        )
        do {
            return try IgngJSON.makeDecoder().decode(T.self, from: raw)
        } catch {
            throw makeError(statusCode: 200, errorCode: "client.parse_error", serverMessage: "响应解析失败")
        }
    }

    public func uploadMultipartRaw(
        path: String,
        fieldName: String,
        fileName: String,
        mimeType: String,
        data: Data,
        extraFields: [String: String] = [:],
        idempotencyKey: String? = nil,
        requireAuth: Bool = true
    ) async throws -> Data {
        let url = try buildURL(path: path)
        if requireAuth && (tokenProvider()?.nilIfEmpty == nil) {
            throw makeError(statusCode: 401, errorCode: "auth.token_missing", serverMessage: "请先登录 IGNG 账户")
        }
        let encoded = MultipartFormData.encode(
            fields: extraFields,
            files: [MultipartPart(fieldName: fieldName, fileName: fileName, mimeType: mimeType, data: data)]
        )
        let key = idempotencyKey ?? autoIdempotencyKey(method: "POST", url: url)
        let session = tokenRefresher?.snapshot()
        let outcome = await executeWithSessionHandling(
            useMediaSession: false,
            allowAnonymousFallback: false,
            suppressAuthNotify: false,
            allowRefresh: true,
            forceAnonymous: false,
            session: session
        ) { refreshedToken, skipAuth in
            self.makeRequest(
                url: url,
                method: "POST",
                body: encoded.body,
                contentType: encoded.contentType,
                accept: "application/json",
                idempotencyKey: key,
                ifMatch: nil,
                ifNoneMatch: nil,
                tokenOverride: skipAuth ? nil : refreshedToken,
                skipAuth: skipAuth,
                session: session
            )
        }
        switch outcome {
        case .success(let body, _, _): return body
        case .notModified: return Data()
        case .failure(_, _, let error): throw error
        }
    }

    // MARK: - Raw JSON & Binary / Media API

    public func getRaw(
        _ pathOrURL: String,
        query: [String: String?] = [:],
        requireAuth: Bool = false,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false,
        allowAnonymousFallback: Bool = false
    ) async throws -> Data {
        try await requestRaw(
            method: "GET",
            path: pathOrURL,
            query: query,
            bodyData: nil,
            idempotencyKey: nil,
            ifMatch: nil,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify,
            allowAnonymousFallback: allowAnonymousFallback
        )
    }

    public func postRaw(
        _ pathOrURL: String,
        bodyJSON: String = "{}",
        idempotencyKey: String? = nil,
        requireAuth: Bool = true,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false
    ) async throws -> Data {
        try await requestRaw(
            method: "POST",
            path: pathOrURL,
            query: [:],
            bodyData: Data(bodyJSON.utf8),
            idempotencyKey: idempotencyKey,
            ifMatch: nil,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify,
            allowAnonymousFallback: false
        )
    }

    public func patchRaw(
        _ pathOrURL: String,
        bodyJSON: String = "{}",
        ifMatch: String? = nil,
        requireAuth: Bool = true,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false
    ) async throws -> Data {
        try await requestRaw(
            method: "PATCH",
            path: pathOrURL,
            query: [:],
            bodyData: Data(bodyJSON.utf8),
            idempotencyKey: nil,
            ifMatch: ifMatch,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify,
            allowAnonymousFallback: false
        )
    }

    public func deleteRaw(
        _ pathOrURL: String,
        bodyJSON: String? = nil,
        requireAuth: Bool = true,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false
    ) async throws -> Data {
        try await requestRaw(
            method: "DELETE",
            path: pathOrURL,
            query: [:],
            bodyData: bodyJSON.map { Data($0.utf8) },
            idempotencyKey: nil,
            ifMatch: nil,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify,
            allowAnonymousFallback: false
        )
    }

    /// Fetches image or binary media via the isolated `mediaSession` with trusted-host Bearer
    /// isolation and safe anonymous fallback for public assets.
    public func mediaData(
        url: URL,
        allowAnonymousFallback: Bool = true
    ) async throws -> Data {
        try await mediaResponse(url: url, allowAnonymousFallback: allowAnonymousFallback).data
    }

    /// Header evidence is from the exact requested URL. A redirect never grants access or caching.
    public func mediaResponse(url: URL, allowAnonymousFallback: Bool = false) async throws
        -> (data: Data, state: String?, challenge: String?, cacheable: Bool, offlineAllowed: Bool) {
        let session = tokenRefresher?.snapshot()
        let outcome = await executeWithSessionHandling(
            useMediaSession: true,
            allowAnonymousFallback: allowAnonymousFallback,
            suppressAuthNotify: false,
            allowRefresh: true,
            forceAnonymous: false,
            session: session
        ) { refreshedToken, skipAuth in
            self.makeRequest(
                url: url,
                method: "GET",
                body: nil,
                contentType: nil,
                accept: "image/webp,image/avif,image/*,*/*;q=0.8",
                idempotencyKey: nil,
                ifMatch: nil,
                ifNoneMatch: nil,
                tokenOverride: skipAuth ? nil : refreshedToken,
                skipAuth: skipAuth,
                session: session
            )
        }
        switch outcome {
        case .success(let data, _, let response):
            guard response.url == url else { return (data, nil, nil, false, false) }
            let state = response.value(forHTTPHeaderField: "X-IGNG-Image-State")
            return (data, state, response.value(forHTTPHeaderField: "X-IGNG-Review-Challenge"),
                    state == "IMAGE" && response.value(forHTTPHeaderField: "X-IGNG-Cacheable") == "1",
                    state == "IMAGE" && response.value(forHTTPHeaderField: "X-IGNG-Offline-Allowed") == "1")
        case .notModified: return (Data(), nil, nil, false, false)
        case .failure(_, _, let error): throw error
        }
    }

    /// Exposed for `IgngOAuthClient` or callers that need the same redirect-safe ephemeral session
    /// without automatic auth headers.
    public func sendUnauthenticatedRequest(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let (data, response) = try await apiSession.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw makeError(statusCode: 0, errorCode: "network.offline", serverMessage: "无效的响应")
        }
        return (data, http)
    }

    // MARK: - Internal Engine

    private func requestJSON<T: Decodable & Sendable>(
        method: String,
        path: String,
        query: [String: String?],
        bodyData: Data?,
        idempotencyKey: String? = nil,
        ifMatch: String? = nil,
        requireAuth: Bool = false,
        tokenOverride: String? = nil,
        suppressAuthNotify: Bool = false,
        anonymous: Bool = false
    ) async throws -> T {
        let data = try await requestRaw(
            method: method,
            path: path,
            query: query,
            bodyData: bodyData,
            idempotencyKey: idempotencyKey,
            ifMatch: ifMatch,
            requireAuth: requireAuth,
            tokenOverride: tokenOverride,
            suppressAuthNotify: suppressAuthNotify,
            allowAnonymousFallback: !requireAuth && method == "GET" && (tokenOverride?.isEmpty ?? true),
            forceAnonymous: anonymous && !requireAuth && (tokenOverride?.isEmpty ?? true)
        )
        if T.self == EmptyResponse.self, data.isEmpty {
            return EmptyResponse() as! T
        }
        do {
            return try IgngJSON.makeDecoder().decode(T.self, from: data)
        } catch {
            throw makeError(statusCode: 200, errorCode: "client.parse_error", serverMessage: "响应解析失败")
        }
    }

    private func requestNoContent(
        method: String,
        path: String,
        query: [String: String?],
        bodyData: Data?,
        idempotencyKey: String?,
        requireAuth: Bool
    ) async throws {
        _ = try await requestRaw(
            method: method,
            path: path,
            query: query,
            bodyData: bodyData,
            idempotencyKey: idempotencyKey,
            ifMatch: nil,
            requireAuth: requireAuth,
            tokenOverride: nil,
            suppressAuthNotify: false,
            allowAnonymousFallback: false
        )
    }

    private func requestRaw(
        method: String,
        path: String,
        query: [String: String?],
        bodyData: Data?,
        idempotencyKey: String?,
        ifMatch: String?,
        requireAuth: Bool,
        tokenOverride: String?,
        suppressAuthNotify: Bool,
        allowAnonymousFallback: Bool,
        forceAnonymous: Bool = false
    ) async throws -> Data {
        let url = try buildURL(path: path, query: query)
        let session = (forceAnonymous || !(tokenOverride?.isEmpty ?? true)) ? nil : tokenRefresher?.snapshot()
        let maxAttempts = method == "GET" ? 2 : 1
        var lastError: ApiError?

        for attempt in 1...maxAttempts {
            let tokenBefore = forceAnonymous ? nil : (tokenOverride?.nilIfEmpty ?? tokenProvider()?.nilIfEmpty)
            if requireAuth && tokenBefore == nil {
                throw makeError(statusCode: 401, errorCode: "auth.token_missing", serverMessage: "请先登录 IGNG 账户")
            }
            let effectiveIdem = idempotencyKey ?? autoIdempotencyKey(method: method, url: url)
            let outcome = await executeWithSessionHandling(
                useMediaSession: false,
                allowAnonymousFallback: allowAnonymousFallback && (tokenOverride?.isEmpty ?? true),
                suppressAuthNotify: suppressAuthNotify || !(tokenOverride?.isEmpty ?? true) || forceAnonymous,
                allowRefresh: !forceAnonymous && (tokenOverride?.isEmpty ?? true),
                forceAnonymous: forceAnonymous,
                session: session
            ) { refreshedToken, skipAuth in
                self.makeRequest(
                    url: url,
                    method: method,
                    body: bodyData,
                    contentType: bodyData == nil ? nil : "application/json; charset=utf-8",
                    accept: "application/json",
                    idempotencyKey: effectiveIdem,
                    ifMatch: ifMatch,
                    ifNoneMatch: nil,
                    tokenOverride: skipAuth ? nil : (refreshedToken ?? tokenOverride),
                    skipAuth: skipAuth,
                    session: session
                )
            }

            switch outcome {
            case .success(let body, _, _):
                return body
            case .notModified:
                throw makeError(statusCode: 304, errorCode: "client.unexpected_not_modified", serverMessage: "收到未预期的 304 响应")
            case .failure(_, _, let error):
                lastError = error
                if method == "GET" && error.isNetworkOrServer && attempt < maxAttempts && (tokenRefresher?.isCurrent(session) ?? true) {
                    try? await Task.sleep(for: .milliseconds(350 * attempt))
                    continue
                }
                throw error
            }
        }
        throw lastError ?? makeError(statusCode: 0, errorCode: "network.offline", serverMessage: "网络请求失败")
    }

    private enum CallOutcome: Sendable {
        case success(Data, etag: String?, response: HTTPURLResponse)
        case notModified(etag: String?)
        case failure(url: String, sentBearerToken: String?, error: ApiError)
    }

    private func executeWithSessionHandling(
        useMediaSession: Bool,
        allowAnonymousFallback: Bool,
        suppressAuthNotify: Bool,
        allowRefresh: Bool,
        forceAnonymous: Bool,
        session: RequestSession?,
        build: (String?, Bool) -> URLRequest
    ) async -> CallOutcome {
        let initialSkipAuth = forceAnonymous || (allowAnonymousFallback && hasInvalidatedSession())
        let first = await executeCall(build(nil, initialSkipAuth), useMediaSession: useMediaSession, session: session, skipAuth: initialSkipAuth)
        guard case .failure(let url, let sentBearer, let firstError) = first else {
            return first
        }
        if forceAnonymous {
            return first
        }
        if let tokenRefresher, !tokenRefresher.isCurrent(session) {
            return first
        }

        var sessionInvalidated = false
        var refreshTransientFailure = false
        let isSessionAuthError = firstError.isSessionAuthFailure

        if isSessionAuthError,
           allowRefresh,
           let sentBearer, !sentBearer.isEmpty,
           let tokenRefresher,
           let session {
            let outcome = await tokenRefresher.refreshIfNeeded(failedAccessToken: sentBearer, session: session)
            switch outcome {
            case .refreshed(let newAccessToken):
                let retry = await executeCall(build(newAccessToken, false), useMediaSession: useMediaSession, session: session, skipAuth: false)
                guard case .failure(let retryURL, _, let retryError) = retry else {
                    return retry
                }
                if retryError.isSessionAuthFailure && !suppressAuthNotify && tokenRefresher.isCurrent(session) {
                    sessionExpiredNotifier?.notify(url: retryURL, message: retryError.message, session: session)
                }
                if allowAnonymousFallback && retryError.isAuthDependencyUnavailable {
                    return await executeCall(build(nil, true), useMediaSession: useMediaSession, session: nil, skipAuth: true)
                }
                return retry
            case .invalidated:
                sessionInvalidated = true
            case .transientFailure:
                refreshTransientFailure = true
            }
        }

        if let tokenRefresher, !tokenRefresher.isCurrent(session) {
            return first
        }

        if isSessionAuthError && !refreshTransientFailure && !suppressAuthNotify &&
            (!(sentBearer?.isEmpty ?? true) || hasInvalidatedSession()) {
            sessionExpiredNotifier?.notify(url: url, message: firstError.message, session: session)
        }

        if allowAnonymousFallback,
           !(sentBearer?.isEmpty ?? true),
           ((isSessionAuthError && (sessionInvalidated || hasInvalidatedSession() || refreshTransientFailure))
            || firstError.isAuthDependencyUnavailable) {
            return await executeCall(build(nil, true), useMediaSession: useMediaSession, session: nil, skipAuth: true)
        }

        return first
    }

    private func makeRequest(
        url: URL,
        method: String,
        body: Data?,
        contentType: String?,
        accept: String,
        idempotencyKey: String?,
        ifMatch: String?,
        ifNoneMatch: String?,
        tokenOverride: String?,
        skipAuth: Bool,
        session: RequestSession?
    ) -> URLRequest {
        var request = URLRequest(url: url)
        if Self.unmeteredOnly {
            request.allowsCellularAccess = false
            request.allowsExpensiveNetworkAccess = false
            request.allowsConstrainedNetworkAccess = false
        }
        request.httpMethod = method
        request.httpBody = body
        if url.path.hasPrefix("/api/v1/") {
            request.cachePolicy = .reloadIgnoringLocalCacheData
            request.setValue("no-store", forHTTPHeaderField: "Cache-Control")
            if !skipAuth {
                for (name, value) in reviewSession.headers(for: url) where name == ReviewSession.sessionHeader || method == "GET" {
                    request.setValue(value, forHTTPHeaderField: name)
                }
            }
        }
        request.setValue(config.userAgent, forHTTPHeaderField: "User-Agent")
        if let contentType {
            request.setValue(contentType, forHTTPHeaderField: "Content-Type")
        }
        if endpoints.isTrustedAuthHost(url) {
            request.setValue(config.clientID, forHTTPHeaderField: "X-Client-Id")
            request.setValue(config.clientVersion, forHTTPHeaderField: "X-Client-Version")
            request.setValue(deviceIDProvider(), forHTTPHeaderField: "X-Device-Id")
            request.setValue(accept, forHTTPHeaderField: "Accept")
            if let idempotencyKey, !idempotencyKey.isEmpty {
                request.setValue(idempotencyKey, forHTTPHeaderField: "Idempotency-Key")
            }
            if let ifMatch, !ifMatch.isEmpty {
                request.setValue(ifMatch, forHTTPHeaderField: "If-Match")
            }
            if let ifNoneMatch, !ifNoneMatch.isEmpty {
                request.setValue(ifNoneMatch, forHTTPHeaderField: "If-None-Match")
            }
            if !skipAuth {
                let token = tokenOverride?.nilIfEmpty ?? session?.accessToken?.nilIfEmpty ?? tokenProvider()?.nilIfEmpty
                if let token {
                    request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
                }
            }
        }
        return request
    }

    private func executeCall(
        _ request: URLRequest,
        useMediaSession: Bool,
        session: RequestSession?,
        skipAuth: Bool
    ) async -> CallOutcome {
        let urlString = request.url?.absoluteString ?? ""
        let isTrusted = request.url.map { endpoints.isTrustedAuthHost($0) } ?? false
        if isTrusted && !skipAuth && (tokenRefresher?.isCurrent(session) == false) {
            return .failure(
                url: urlString,
                sentBearerToken: nil,
                error: makeError(statusCode: 409, errorCode: "client.session_changed", serverMessage: "当前账号已切换，请重新操作")
            )
        }
        let sentBearer = Self.extractBearer(request.value(forHTTPHeaderField: "Authorization"))
        let transport = useMediaSession ? mediaSession : apiSession
        do {
            let (data, response) = try await transport.data(for: request)
            if isTrusted && !skipAuth && (tokenRefresher?.isCurrent(session) == false) {
                return .failure(
                    url: urlString,
                    sentBearerToken: nil,
                    error: makeError(statusCode: 409, errorCode: "client.session_changed", serverMessage: "当前账号已切换，请重新操作")
                )
            }
            guard let http = response as? HTTPURLResponse else {
                return .failure(
                    url: urlString,
                    sentBearerToken: sentBearer,
                    error: makeError(statusCode: 0, errorCode: "network.offline", serverMessage: "网络连接失败，请检查网络后重试")
                )
            }
            let etag = http.value(forHTTPHeaderField: "ETag")?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
            if http.statusCode == 304 {
                return .notModified(etag: etag)
            }
            if (200...299).contains(http.statusCode) {
                return .success(data, etag: etag, response: http)
            }
            return .failure(
                url: urlString,
                sentBearerToken: sentBearer,
                error: parseError(response: http, data: data)
            )
        } catch let urlError as URLError {
            let code = urlError.code == .timedOut ? "network.timeout" : "network.offline"
            let message = urlError.code == .timedOut ? "请求超时，请稍后重试" : "网络连接失败，请检查网络后重试"
            return .failure(url: urlString, sentBearerToken: nil, error: makeError(statusCode: 0, errorCode: code, serverMessage: message))
        } catch is CancellationError {
            return .failure(url: urlString, sentBearerToken: nil, error: makeError(statusCode: 0, errorCode: "network.cancelled", serverMessage: "请求已取消"))
        } catch {
            return .failure(url: urlString, sentBearerToken: nil, error: makeError(statusCode: 0, errorCode: "network.offline", serverMessage: "网络连接失败，请检查网络后重试"))
        }
    }

    private func parseError(response: HTTPURLResponse, data: Data) -> ApiError {
        var errorCode: String?
        var rawMessage = ""
        var requestID = response.value(forHTTPHeaderField: "X-Request-Id")

        if let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            if let errorDict = json["error"] as? [String: Any] {
                errorCode = (errorDict["code"] as? String)?.nilIfEmpty
                rawMessage = (errorDict["message"] as? String) ?? ""
            } else if let errorStr = json["error"] as? String {
                errorCode = errorStr.nilIfEmpty
            }
            if rawMessage.isEmpty, let msg = json["message"] as? String {
                rawMessage = msg
            }
            if errorCode == nil, let code = json["code"] as? String {
                errorCode = code.nilIfEmpty
            }
            if let rid = json["request_id"] as? String, !rid.isEmpty {
                requestID = rid
            }
        }

        let retryAfter = response.value(forHTTPHeaderField: "Retry-After").flatMap { Int64($0.trimmingCharacters(in: .whitespaces)) }
        return makeError(
            statusCode: response.statusCode,
            errorCode: errorCode,
            serverMessage: rawMessage,
            requestID: requestID,
            retryAfterSeconds: retryAfter
        )
    }

    private func makeError(
        statusCode: Int,
        errorCode: String?,
        serverMessage: String,
        requestID: String? = nil,
        retryAfterSeconds: Int64? = nil
    ) -> ApiError {
        let mapped = errorMessageMapper?(statusCode, errorCode ?? "", serverMessage)?.nilIfEmpty
        return ApiError(
            statusCode: statusCode,
            errorCode: errorCode,
            serverMessage: serverMessage,
            requestID: requestID,
            retryAfterSeconds: retryAfterSeconds,
            mappedMessage: mapped
        )
    }

    private func autoIdempotencyKey(method: String, url: URL) -> String? {
        guard method == "POST", url.absoluteString.contains("/api/v1/") else { return nil }
        return UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
    }

    private static func extractBearer(_ header: String?) -> String? {
        guard let header, header.lowercased().hasPrefix("bearer ") else { return nil }
        return String(header.dropFirst(7)).trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
    }
}

private extension String {
    var nilIfEmpty: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}
