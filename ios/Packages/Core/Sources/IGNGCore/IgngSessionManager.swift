import Foundation
import Observation

public enum AuthUIState: Equatable, Sendable {
    case idle
    case busy(String)
    case error(String)
}

/// Thread-safe snapshot holder bridged into `IgngHttpClient` & `SingleFlightTokenRefresher`
/// without requiring `@MainActor` hops on background networking tasks.
final class SessionSnapshotBox: @unchecked Sendable {
    private let lock = NSLock()
    private var generation = 0
    private var accessToken: String?
    private var invalidatedTokens: Set<String> = []

    func snapshot() -> RequestSession {
        lock.withLock { RequestSession(generation: generation, accessToken: accessToken) }
    }

    func currentToken() -> String? {
        lock.withLock { accessToken }
    }

    func isInvalidated(_ token: String) -> Bool {
        lock.withLock { invalidatedTokens.contains(token) }
    }

    func hasInvalidated() -> Bool {
        lock.withLock {
            guard let token = accessToken else { return false }
            return invalidatedTokens.contains(token)
        }
    }

    func update(token: String?, bumpGeneration: Bool) {
        lock.withLock {
            if bumpGeneration { generation += 1 }
            accessToken = token
            if let token, invalidatedTokens.contains(token) {
                // Keep explicit invalidation marker until token changes.
            } else {
                invalidatedTokens.removeAll()
            }
        }
    }

    // Serialize credential writes with switchAccount and signOut. The old account
    // may still need its single-use refresh token replaced while inactive.
    @MainActor
    func commitRotation(_ rotated: SavedAccount, replacing old: SavedAccount, store: KeychainSessionStore) -> TokenRefreshResult {
        guard rotated.userID == old.userID,
              let saved = store.loadAccounts().first(where: { $0.userID == old.userID }),
              saved.accessToken == old.accessToken, saved.refreshToken == old.refreshToken else {
            return .transientFailure
        }
        store.saveOrUpdateAccount(rotated, makeActive: false)
        guard store.activeAccount()?.userID == old.userID, currentToken() == old.accessToken else {
            return .transientFailure
        }
        update(token: rotated.accessToken, bumpGeneration: false)
        return .refreshed(rotated.accessToken)
    }

    func markInvalidated(_ token: String) {
        _ = lock.withLock { invalidatedTokens.insert(token) }
    }

    func clearInvalidation() {
        lock.withLock { invalidatedTokens.removeAll() }
    }
}

private final class TaskBox: @unchecked Sendable {
    private let lock = NSLock()
    private var task: Task<Void, Never>?

    func set(_ next: Task<Void, Never>?) {
        let old = lock.withLock {
            let previous = task
            task = next
            return previous
        }
        old?.cancel()
    }

    func cancel() {
        set(nil)
    }
}

/// Shared OAuth 2.1 session manager, HTTP gateway, account repository, and SWR cache owner.
@MainActor
@Observable
public final class IgngSessionManager {
    public let configuration: OAuthConfiguration
    public let oauthConfig: OAuthClientConfig
    public let sessionStore: KeychainSessionStore
    public let oauthClient: IgngOAuthClient
    public let httpClient: IgngHttpClient
    public let accountRepository: IgngAccountRepository
    public let tokenRefresher: SingleFlightTokenRefresher
    public let sessionExpiredNotifier: SessionExpiredNotifier
    public let swrCache: IgngSwrCache

    public private(set) var accounts: [SavedAccount]
    public private(set) var activeAccount: SavedAccount?
    public private(set) var authStatus: SessionAuthStatus
    public private(set) var authState: AuthUIState = .idle

    private let snapshotBox = SessionSnapshotBox()
    private var enrichAccount: (@Sendable (SavedAccount) async -> SavedAccount)?
    private var onSessionInvalidated: (@MainActor () -> Void)?
    private let expirationTask = TaskBox()

    public var signedInUserID: Int64? { isSignedIn ? activeAccount?.userID : nil }

    public var isSignedIn: Bool {
        activeAccount != nil && authStatus == .active
    }

    public init(
        configuration: OAuthConfiguration,
        endpoints: IgngEndpoints = .production,
        scopes: String? = nil,
        sessionStore: KeychainSessionStore? = nil,
        swrCache: IgngSwrCache? = nil,
        errorMessageMapper: IgngHttpClient.ErrorMessageMapper? = nil,
        enrichAccount: (@Sendable (SavedAccount) async -> SavedAccount)? = nil,
        onSessionInvalidated: (@MainActor () -> Void)? = nil
    ) {
        self.configuration = configuration
        let oauthConfig = OAuthClientConfig(configuration: configuration, scopes: scopes, endpoints: endpoints)
        self.oauthConfig = oauthConfig
        let store = sessionStore ?? KeychainSessionStore()
        self.sessionStore = store
        let oauthClient = IgngOAuthClient(config: oauthConfig, sessionStore: store)
        self.oauthClient = oauthClient
        let notifier = SessionExpiredNotifier()
        self.sessionExpiredNotifier = notifier
        self.swrCache = swrCache ?? IgngSwrCache()
        self.enrichAccount = enrichAccount
        self.onSessionInvalidated = onSessionInvalidated

        let loadedAccounts = store.loadAccounts()
        let active = store.activeAccount()
        self.accounts = loadedAccounts
        self.activeAccount = active
        self.authStatus = Self.computeAuthStatus(for: active, invalidated: false)

        let box = self.snapshotBox
        box.update(token: active?.accessToken, bumpGeneration: false)

        let refresher = SingleFlightTokenRefresher(
            currentTokenProvider: { box.currentToken() },
            isTokenInvalidated: { box.isInvalidated($0) },
            sessionProvider: { box.snapshot() },
            refreshBlock: { failedAccessToken in
                guard let currentAccount = store.activeAccount(),
                      currentAccount.accessToken == failedAccessToken else {
                    return .transientFailure
                }
                guard let refreshToken = currentAccount.refreshToken, !refreshToken.isEmpty else {
                    box.markInvalidated(failedAccessToken)
                    return .invalidated
                }
                do {
                    guard let rotated = try await oauthClient.refreshSession(currentAccount) else {
                        box.markInvalidated(failedAccessToken)
                        return .invalidated
                    }
                    return await box.commitRotation(rotated, replacing: currentAccount, store: store)
                } catch let apiError as ApiError {
                    if apiError.isNetworkOrServer || apiError.isRateLimited {
                        return .transientFailure
                    }
                    if [400, 401, 403].contains(apiError.statusCode) {
                        box.markInvalidated(failedAccessToken)
                        return .invalidated
                    }
                    return .transientFailure
                } catch {
                    return .transientFailure
                }
            }
        )
        self.tokenRefresher = refresher

        let clientConfig = IgngClientConfig(
            clientID: oauthConfig.clientID,
            clientVersion: oauthConfig.clientVersion,
            userAgent: oauthConfig.userAgent,
            endpoints: endpoints
        )
        let http = IgngHttpClient(
            config: clientConfig,
            deviceIDProvider: { store.getOrCreateDeviceID() },
            tokenProvider: { box.currentToken() },
            tokenRefresher: refresher,
            sessionExpiredNotifier: notifier,
            hasInvalidatedSession: { box.hasInvalidated() },
            errorMessageMapper: errorMessageMapper
        )
        self.httpClient = http
        self.accountRepository = IgngAccountRepository(http: http)

        let cache = self.swrCache
        let stamp = Self.sessionStamp(account: active, status: self.authStatus)
        Task { await cache.updateSessionStamp(stamp) }
        listenForSessionExpiration()
    }

    deinit {
        expirationTask.cancel()
    }

    public func setAuthStateIdle() {
        authState = .idle
    }

    #if os(iOS)
    /// Starts interactive OAuth 2.1 PKCE login via `ASWebAuthenticationSession`.
    public func signIn(forceSwitchAccount: Bool = false) async {
        authState = .busy("正在打开安全登录…")
        let result = await oauthClient.authenticate(forceSwitchAccount: forceSwitchAccount)
        await applyCallbackResult(result)
    }
    #endif

    /// Handles external callback URLs delivered via `.onOpenURL`.
    public func handleCallbackURL(_ url: URL) async {
        guard oauthClient.isMatchingCallback(url) else { return }
        authState = .busy("正在完成安全授权…")
        let result = await oauthClient.handleCallbackURL(url)
        await applyCallbackResult(result)
    }

    public func switchAccount(userID: Int64) async {
        guard let next = sessionStore.setActiveUser(userID: userID) else { return }
        snapshotBox.clearInvalidation()
        snapshotBox.update(token: next.accessToken, bumpGeneration: true)
        accounts = sessionStore.loadAccounts()
        activeAccount = next
        authStatus = Self.computeAuthStatus(for: next, invalidated: false)
        authState = .idle
        await swrCache.updateSessionStamp(Self.sessionStamp(account: next, status: authStatus))
    }

    public func signOut(removeFromVault: Bool = true) async {
        guard let current = sessionStore.activeAccount(), current.userID == activeAccount?.userID else { return }
        let oldAccess = current.accessToken
        let oldRefresh = current.refreshToken
        let nextAccount: SavedAccount?
        if removeFromVault {
            nextAccount = sessionStore.removeAccount(userID: current.userID)
        } else {
            nextAccount = nil
        }
        snapshotBox.clearInvalidation()
        snapshotBox.update(token: nextAccount?.accessToken, bumpGeneration: true)
        accounts = sessionStore.loadAccounts()
        activeAccount = nextAccount
        authStatus = Self.computeAuthStatus(for: nextAccount, invalidated: false)
        authState = .idle
        await swrCache.clearUserDiskCache(userID: current.userID)
        await swrCache.updateSessionStamp(Self.sessionStamp(account: nextAccount, status: authStatus))
        Task.detached(priority: .utility) { [oauthClient] in
            await oauthClient.logout(accessToken: oldAccess, refreshToken: oldRefresh)
        }
    }

    public func signOutAll() async {
        let oldAccounts = sessionStore.loadAccounts()
        sessionStore.clearAllAccounts()
        snapshotBox.clearInvalidation()
        snapshotBox.update(token: nil, bumpGeneration: true)
        accounts = []
        activeAccount = nil
        authStatus = .signedOut
        authState = .idle
        await swrCache.clearSessionDiskCache()
        await swrCache.updateSessionStamp(Self.sessionStamp(account: nil, status: .signedOut))
        Task.detached(priority: .utility) { [oauthClient] in
            for account in oldAccounts {
                await oauthClient.logout(accessToken: account.accessToken, refreshToken: account.refreshToken)
            }
        }
    }

    public func refreshProfile() async {
        guard let userID = signedInUserID else { return }
        let generation = snapshotBox.snapshot().generation
        do {
            let me = try await accountRepository.getMe()
            // getMe may have rotated credentials or outlived the original session.
            guard generation == snapshotBox.snapshot().generation, signedInUserID == userID,
                  var current = sessionStore.activeAccount(), current.userID == userID else { return }
            current.username = me.username.isEmpty ? current.username : me.username
            if let nick = me.nickname { current.nickname = nick }
            if let email = me.email { current.email = email }
            if let avatar = me.avatarURL { current.avatarURL = avatar }
            updateCachedAccount(current)
        } catch {
            // Preserve existing profile snapshot on transient failure.
        }
    }

    public func updateCachedAccount(_ account: SavedAccount) {
        sessionStore.saveOrUpdateAccount(account, makeActive: activeAccount?.userID == account.userID)
        accounts = sessionStore.loadAccounts()
        if activeAccount?.userID == account.userID {
            activeAccount = account
            snapshotBox.update(token: account.accessToken, bumpGeneration: false)
            authStatus = Self.computeAuthStatus(for: account, invalidated: snapshotBox.hasInvalidated())
        }
    }

    /// Re-syncs observable state from `sessionStore` after a background token rotation.
    public func syncFromStore() {
        accounts = sessionStore.loadAccounts()
        activeAccount = sessionStore.activeAccount()
        authStatus = Self.computeAuthStatus(for: activeAccount, invalidated: snapshotBox.hasInvalidated())
    }

    private func applyCallbackResult(_ result: OAuthCallbackResult) async {
        switch result {
        case .success(var account):
            if let enrichAccount {
                account = await enrichAccount(account)
            }
            sessionStore.saveOrUpdateAccount(account, makeActive: true)
            snapshotBox.clearInvalidation()
            snapshotBox.update(token: account.accessToken, bumpGeneration: true)
            accounts = sessionStore.loadAccounts()
            activeAccount = account
            authStatus = .active
            authState = .idle
            await swrCache.updateSessionStamp(Self.sessionStamp(account: account, status: .active))
        case .cancelled:
            authState = .idle
        case .error(let message):
            authState = .error(message)
        case .ignored:
            if case .busy = authState { authState = .idle }
        }
    }

    private func listenForSessionExpiration() {
        let stream = sessionExpiredNotifier.events()
        expirationTask.set(Task { [weak self] in
            for await _ in stream {
                guard let self else { break }
                self.syncFromStore()
                self.authStatus = .expired
                await self.swrCache.updateSessionStamp(Self.sessionStamp(account: self.activeAccount, status: .expired))
                self.onSessionInvalidated?()
            }
        })
    }

    private static func computeAuthStatus(for account: SavedAccount?, invalidated: Bool) -> SessionAuthStatus {
        guard let account else { return .signedOut }
        if invalidated { return .expired }
        guard let refresh = account.refreshToken, !refresh.isEmpty else {
            return .legacyUpgradeRequired
        }
        return .active
    }

    private static func sessionStamp(account: SavedAccount?, status: SessionAuthStatus) -> String {
        guard let account, status == .active else { return "guest" }
        return "u\(account.userID):\(status.rawValue)"
    }
}
