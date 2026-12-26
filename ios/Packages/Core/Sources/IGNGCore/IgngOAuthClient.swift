import Foundation
#if os(iOS)
import AuthenticationServices
import UIKit
#endif

public struct OAuthClientConfig: Equatable, Sendable {
    public let clientID: String
    public let redirectURI: String
    public let callbackScheme: String
    public let scopes: String?
    public let deviceName: String
    public let endpoints: IgngEndpoints
    public let clientVersion: String
    public let userAgent: String

    public init(
        configuration: OAuthConfiguration,
        scopes: String? = nil,
        deviceName: String? = nil,
        endpoints: IgngEndpoints = .production,
        clientVersion: String? = nil,
        userAgent: String? = nil
    ) {
        self.clientID = configuration.clientID
        self.callbackScheme = configuration.scheme
        self.redirectURI = configuration.redirectURI
        self.scopes = scopes
        let resolvedVersion = clientVersion
            ?? (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
            ?? "1.0.0"
        self.clientVersion = resolvedVersion
        self.userAgent = userAgent ?? "IGNG-iOS/\(resolvedVersion) (\(configuration.clientID))"
        #if os(iOS)
        self.deviceName = deviceName ?? "iOS Device"
        #else
        self.deviceName = deviceName ?? "macOS"
        #endif
        self.endpoints = endpoints
    }
}

public struct OAuthTokenUserDTO: Codable, Equatable, Sendable {
    public let id: Int64
    public let username: String
    public let nickname: String?
    public let email: String?
    public let avatarURL: String?

    enum CodingKeys: String, CodingKey {
        case id, username, nickname, email
        case avatarURL = "avatar_url"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname)
        email = try c.decodeIfPresent(String.self, forKey: .email)
        avatarURL = try c.decodeIfPresent(String.self, forKey: .avatarURL)
    }
}

public struct OAuthTokenResponseDTO: Codable, Equatable, Sendable {
    public let accessToken: String
    public let tokenType: String?
    public let refreshToken: String?
    public let expiresIn: Int64
    public let refreshExpiresAt: String?
    public let sessionID: String
    public let scope: String
    public let user: OAuthTokenUserDTO?

    enum CodingKeys: String, CodingKey {
        case accessTokenKey = "access_token"
        case tokenType = "token_type"
        case refreshToken = "refresh_token"
        case expiresIn = "expires_in"
        case refreshExpiresAt = "refresh_expires_at"
        case sessionID = "session_id"
        case scope, user
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accessToken = try c.decodeIfPresent(String.self, forKey: .accessTokenKey) ?? ""
        tokenType = try c.decodeIfPresent(String.self, forKey: .tokenType)
        refreshToken = try c.decodeIfPresent(String.self, forKey: .refreshToken)
        expiresIn = try c.decodeIfPresent(Int64.self, forKey: .expiresIn) ?? 3600
        refreshExpiresAt = try c.decodeIfPresent(String.self, forKey: .refreshExpiresAt)
        sessionID = try c.decodeIfPresent(String.self, forKey: .sessionID) ?? ""
        scope = try c.decodeIfPresent(String.self, forKey: .scope) ?? ""
        user = try c.decodeIfPresent(OAuthTokenUserDTO.self, forKey: .user)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(accessToken, forKey: .accessTokenKey)
        try c.encodeIfPresent(tokenType, forKey: .tokenType)
        try c.encodeIfPresent(refreshToken, forKey: .refreshToken)
        try c.encode(expiresIn, forKey: .expiresIn)
        try c.encodeIfPresent(refreshExpiresAt, forKey: .refreshExpiresAt)
        try c.encode(sessionID, forKey: .sessionID)
        try c.encode(scope, forKey: .scope)
        try c.encodeIfPresent(user, forKey: .user)
    }
}

private struct OAuthExchangeBody: Encodable, Sendable {
    let grant_type: String
    let client_id: String
    let code: String?
    let redirect_uri: String?
    let code_verifier: String?
    let refresh_token: String?
}

private struct RefreshLogoutBody: Encodable, Sendable {
    let refresh_token: String
}

private struct OAuthTokenErrorDTO: Decodable, Sendable {
    let error: String?
    let error_description: String?
}

public enum OAuthCallbackResult: Equatable, Sendable {
    case success(SavedAccount)
    case error(String)
    case cancelled
    case ignored
}

/// First-party OAuth 2.1 Authorization Code + PKCE S256 client backed by `URLSession`
/// and `ASWebAuthenticationSession` on iOS.
public final class IgngOAuthClient: @unchecked Sendable {
    public let config: OAuthClientConfig
    public let sessionStore: KeychainSessionStore
    private let session: URLSession
    private let oauthConfig: OAuthConfiguration

    public init(
        config: OAuthClientConfig,
        sessionStore: KeychainSessionStore,
        sessionConfiguration: URLSessionConfiguration? = nil
    ) {
        self.config = config
        self.sessionStore = sessionStore
        self.oauthConfig = OAuthConfiguration(clientID: config.clientID, scheme: config.callbackScheme)
        let cfg = (sessionConfiguration?.copy() as? URLSessionConfiguration) ?? .ephemeral
        if sessionConfiguration == nil {
            cfg.timeoutIntervalForRequest = 15
            cfg.timeoutIntervalForResource = 25
            cfg.httpMaximumConnectionsPerHost = 4
        }
        self.session = URLSession(configuration: cfg)
    }

    deinit {
        session.invalidateAndCancel()
    }

    public func buildAuthorizeURL(pkce: PkcePair, forceSwitchAccount: Bool = false) -> URL? {
        guard var components = URLComponents(string: config.endpoints.oauthAuthorizeURL) else {
            return nil
        }
        var items = [
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "client_id", value: config.clientID),
            URLQueryItem(name: "redirect_uri", value: config.redirectURI),
            URLQueryItem(name: "state", value: pkce.state),
            URLQueryItem(name: "code_challenge", value: pkce.challenge),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
        ]
        if let scopes = config.scopes?.trimmingCharacters(in: .whitespacesAndNewlines), !scopes.isEmpty {
            items.append(URLQueryItem(name: "scope", value: scopes))
        }
        if forceSwitchAccount {
            items.append(URLQueryItem(name: "prompt", value: "login"))
        }
        components.queryItems = items
        return components.url
    }

    public func beginPendingRequest(forceSwitchAccount: Bool = false) -> (pkce: PkcePair, url: URL)? {
        let pkce = PkceGenerator.generate()
        guard let url = buildAuthorizeURL(pkce: pkce, forceSwitchAccount: forceSwitchAccount) else {
            return nil
        }
        guard sessionStore.savePendingOAuth(
            OAuthPendingRequest(
                state: pkce.state,
                codeVerifier: pkce.verifier,
                forceSwitchAccount: forceSwitchAccount
            )
        ) else { return nil }
        return (pkce, url)
    }

    public func isMatchingCallback(_ url: URL) -> Bool {
        url.absoluteString.hasPrefix(config.redirectURI + "?")
    }

    public func handleCallbackURL(_ url: URL) async -> OAuthCallbackResult {
        guard isMatchingCallback(url) else { return .ignored }
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              components.fragment == nil,
              let items = components.queryItems else {
            return .error("授权回调参数无效")
        }
        var fields: [String: String] = [:]
        for item in items where ["state", "code", "error"].contains(item.name) {
            guard fields[item.name] == nil, let value = item.value, !value.isEmpty,
                  !value.contains(where: \.isWhitespace) else {
                return .error("授权回调参数不完整")
            }
            fields[item.name] = value
        }
        guard let state = fields["state"] else {
            return .error("授权状态缺失，请重新发起登录")
        }
        guard let parsed = oauthConfig.parse(url, expectedState: state) else {
            return .error("授权回调参数无效")
        }
        switch parsed {
        case .denied:
            guard sessionStore.consumePendingOAuth(state: state) != nil else { return .ignored }
            return .cancelled
        case .authorized(let code):
            guard let pending = sessionStore.consumePendingOAuth(state: state) else {
                return .error("授权状态已过期或不匹配，请重新发起登录")
            }
            do {
                let account = try await exchangeAuthorizationCode(code: code, codeVerifier: pending.codeVerifier)
                return .success(account)
            } catch let apiError as ApiError {
                return .error(apiError.message)
            } catch is CancellationError {
                return .cancelled
            } catch {
                return .error("交换令牌失败，请稍后重试")
            }
        }
    }

    public func exchangeAuthorizationCode(
        code: String,
        codeVerifier: String,
        redirectURI: String? = nil
    ) async throws -> SavedAccount {
        let payload = OAuthExchangeBody(
            grant_type: "authorization_code",
            client_id: config.clientID,
            code: code,
            redirect_uri: redirectURI ?? config.redirectURI,
            code_verifier: codeVerifier,
            refresh_token: nil
        )
        let response = try await postTokenEndpoint(payload)
        guard !response.accessToken.isEmpty else {
            throw ApiError(statusCode: 500, errorCode: "oauth.invalid_response", serverMessage: "授权交换未返回有效访问令牌")
        }
        guard let user = response.user else {
            throw ApiError(statusCode: 500, errorCode: "oauth.invalid_response", serverMessage: "授权交换未返回用户信息")
        }
        let nowSec = Int64(Date().timeIntervalSince1970)
        let accessExpSec = nowSec + max(60, response.expiresIn)
        let accessExpISO = ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: TimeInterval(accessExpSec)))
        let refreshExpSec = IgngFormatters.parseDate(response.refreshExpiresAt).map { Int64($0.timeIntervalSince1970) }
            ?? (nowSec + 30 * 86_400)

        return SavedAccount(
            userID: user.id,
            username: user.username,
            nickname: user.nickname ?? "",
            email: user.email,
            avatarURL: user.avatarURL,
            accessToken: response.accessToken,
            refreshToken: response.refreshToken?.isEmpty == true ? nil : response.refreshToken,
            accessExpiresAtEpochSec: accessExpSec,
            refreshExpiresAtEpochSec: refreshExpSec,
            sessionID: response.sessionID,
            grantedScope: response.scope.isEmpty ? (config.scopes ?? "") : response.scope,
            expiresAt: accessExpISO,
            refreshExpiresAt: response.refreshExpiresAt,
            deviceName: config.deviceName
        )
    }

    public func refreshSession(_ account: SavedAccount) async throws -> SavedAccount? {
        guard let currentRefresh = account.refreshToken, !currentRefresh.isEmpty else {
            return nil
        }
        let payload = OAuthExchangeBody(
            grant_type: "refresh_token",
            client_id: config.clientID,
            code: nil,
            redirect_uri: nil,
            code_verifier: nil,
            refresh_token: currentRefresh
        )
        let response = try await postTokenEndpoint(payload)
        if let user = response.user, user.id != account.userID {
            throw ApiError(statusCode: 403, errorCode: "oauth.account_mismatch", serverMessage: "授权账户与当前会话不一致")
        }
        guard !response.accessToken.isEmpty,
              let newRefresh = response.refreshToken, !newRefresh.isEmpty else {
            return nil
        }
        let nowSec = Int64(Date().timeIntervalSince1970)
        let accessExpSec = nowSec + max(60, response.expiresIn)
        let accessExpISO = ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: TimeInterval(accessExpSec)))
        let refreshExpSec = IgngFormatters.parseDate(response.refreshExpiresAt).map { Int64($0.timeIntervalSince1970) }
            ?? account.refreshExpiresAtEpochSec

        var updated = account
        updated.accessToken = response.accessToken
        updated.refreshToken = newRefresh
        updated.accessExpiresAtEpochSec = accessExpSec
        updated.refreshExpiresAtEpochSec = refreshExpSec
        updated.expiresAt = accessExpISO
        updated.refreshExpiresAt = response.refreshExpiresAt ?? account.refreshExpiresAt
        if !response.sessionID.isEmpty { updated.sessionID = response.sessionID }
        if !response.scope.isEmpty { updated.grantedScope = response.scope }
        if let user = response.user {
            if !user.username.isEmpty { updated.username = user.username }
            if let nick = user.nickname, !nick.isEmpty { updated.nickname = nick }
            if let email = user.email { updated.email = email }
            if let avatar = user.avatarURL { updated.avatarURL = avatar }
        }
        return updated
    }

    @discardableResult
    public func logout(accessToken: String? = nil, refreshToken: String? = nil) async -> Bool {
        if let refreshToken, !refreshToken.isEmpty {
            if let body = try? JSONEncoder().encode(RefreshLogoutBody(refresh_token: refreshToken)) {
                let status = await postLogout(accessToken: nil, body: body)
                if status == 204 { return true }
                if let status, ![400, 401, 404, 405].contains(status) { return false }
            }
        }
        guard let access = accessToken ?? sessionStore.currentAccessToken(), !access.isEmpty else {
            return false
        }
        let status = await postLogout(accessToken: access, body: Data("{}".utf8))
        return status == 204
    }

    #if os(iOS)
    /// Launches `ASWebAuthenticationSession` using the shared system Safari cookie jar
    /// (`prefersEphemeralWebBrowserSession = false`) for seamless silent SSO reuse across apps.
    @MainActor
    public func authenticate(forceSwitchAccount: Bool = false) async -> OAuthCallbackResult {
        guard let pending = beginPendingRequest(forceSwitchAccount: forceSwitchAccount) else {
            return .error("无法构建登录授权地址")
        }
        let callbackScheme = config.callbackScheme
        let callbackURL: URL? = await withCheckedContinuation { continuation in
            let anchorProvider = PresentationAnchorProvider()
            let authSession = ASWebAuthenticationSession(
                url: pending.url,
                callbackURLScheme: callbackScheme
            ) { url, error in
                if let url {
                    continuation.resume(returning: url)
                } else if let asError = error as? ASWebAuthenticationSessionError,
                          asError.code == .canceledLogin {
                    continuation.resume(returning: nil)
                } else {
                    continuation.resume(returning: nil)
                }
            }
            authSession.presentationContextProvider = anchorProvider
            authSession.prefersEphemeralWebBrowserSession = false
            // Keep anchor alive for the duration of the session
            objc_setAssociatedObject(authSession, &PresentationAnchorProvider.associationKey, anchorProvider, .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
            if !authSession.start() {
                continuation.resume(returning: nil)
            }
        }
        guard let callbackURL else {
            guard sessionStore.consumePendingOAuth(state: pending.pkce.state) != nil else { return .ignored }
            return .cancelled
        }
        return await handleCallbackURL(callbackURL)
    }
    #endif

    private func postLogout(accessToken: String?, body: Data) async -> Int? {
        guard let url = URL(string: "\(config.endpoints.apiV1Base)/auth/logout") else { return nil }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = body
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(config.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(config.clientID, forHTTPHeaderField: "X-Client-Id")
        request.setValue(config.clientVersion, forHTTPHeaderField: "X-Client-Version")
        request.setValue(sessionStore.getOrCreateDeviceID(), forHTTPHeaderField: "X-Device-Id")
        request.setValue(UUID().uuidString, forHTTPHeaderField: "Idempotency-Key")
        if let accessToken {
            request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        }
        guard let (_, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse else {
            return nil
        }
        return http.statusCode
    }

    private func postTokenEndpoint(_ payload: OAuthExchangeBody) async throws -> OAuthTokenResponseDTO {
        guard let url = URL(string: config.endpoints.oauthTokenURL) else {
            throw ApiError(statusCode: 0, errorCode: "client.invalid_url", serverMessage: "无效的授权地址")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = try JSONEncoder().encode(payload)
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(config.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(config.clientID, forHTTPHeaderField: "X-Client-Id")
        request.setValue(config.clientVersion, forHTTPHeaderField: "X-Client-Version")
        request.setValue(sessionStore.getOrCreateDeviceID(), forHTTPHeaderField: "X-Device-Id")

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch let urlError as URLError {
            let code = urlError.code == .timedOut ? "network.timeout" : "network.offline"
            throw ApiError(statusCode: 0, errorCode: code)
        }
        guard let http = response as? HTTPURLResponse else {
            throw ApiError(statusCode: 0, errorCode: "network.offline")
        }
        if !(200...299).contains(http.statusCode) {
            let parsed = try? JSONDecoder().decode(OAuthTokenErrorDTO.self, from: data)
            let code = parsed?.error.flatMap { value -> String? in
                let isValid = !value.isEmpty && value.allSatisfy { $0.isLowercase || $0 == "_" }
                return isValid ? value : nil
            }
            let message: String
            if let desc = parsed?.error_description, !desc.isEmpty {
                message = desc
            } else if code == "invalid_grant" {
                message = "授权已失效，请重新登录"
            } else if http.statusCode == 429 {
                message = "授权请求过于频繁，请稍后重试"
            } else if http.statusCode == 503 {
                message = "授权服务暂时不可用，请稍后重试"
            } else {
                message = "授权服务返回错误（HTTP \(http.statusCode)）"
            }
            let retryAfter = http.value(forHTTPHeaderField: "Retry-After").flatMap { Int64($0) }
            throw ApiError(
                statusCode: http.statusCode,
                errorCode: code,
                serverMessage: message,
                requestID: http.value(forHTTPHeaderField: "X-Request-Id"),
                retryAfterSeconds: retryAfter
            )
        }
        return try JSONDecoder().decode(OAuthTokenResponseDTO.self, from: data)
    }
}

#if os(iOS)
private final class PresentationAnchorProvider: NSObject, ASWebAuthenticationPresentationContextProviding {
    nonisolated(unsafe) static var associationKey: UInt8 = 0

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let activeScene = scenes.first { $0.activationState == .foregroundActive } ?? scenes.first
        if let window = activeScene?.windows.first(where: \.isKeyWindow) ?? activeScene?.windows.first {
            return window
        }
        return ASPresentationAnchor()
    }
}
#endif
