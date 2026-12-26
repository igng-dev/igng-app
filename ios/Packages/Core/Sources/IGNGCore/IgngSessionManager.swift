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
    private var userID: Int64?
    private var accessToken: String?
    private var invalidatedTokens: Set<String> = []

    func snapshot() -> RequestSession {
        lock.withLock { RequestSession(generation: generation, accessToken: accessToken, userID: userID) }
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

    // A legacy or interrupted rotation has no durable refresh token. Never
    // authenticate guest-scoped requests with its leftover access token.
    func activate(_ account: SavedAccount?, bumpGeneration: Bool = true) {
        let usable = account?.refreshToken?.isEmpty == false ? account : nil
        update(token: usable?.accessToken, bumpGeneration: bumpGeneration, userID: usable?.userID)
    }

    func update(token: String?, bumpGeneration: Bool, userID: Int64? = nil) {
        lock.withLock {
            if bumpGeneration { generation += 1 }
            if bumpGeneration || userID != nil { self.userID = userID }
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
        // Selection and the verified write must use one vault snapshot. A second
        // Keychain read can fail independently after a successful rotation.
        let result = store.finishRotation(rotated, replacing: old)
        guard result.active, currentToken() == old.accessToken else {
            return .transientFailure
        }
        update(token: rotated.accessToken, bumpGeneration: false)
        return result.persisted ? .refreshed(rotated.accessToken) : .transientFailure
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

    public var sessionGeneration: Int { snapshotBox.snapshot().generation }
    public private(set) var expiration: SessionExpiredEvent?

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
        let box = self.snapshotBox
        let notifier = SessionExpiredNotifier { box.snapshot() }
        self.sessionExpiredNotifier = notifier
        self.swrCache = swrCache ?? IgngSwrCache()
        self.enrichAccount = enrichAccount
        self.onSessionInvalidated = onSessionInvalidated

        let stored = try? store.readAccounts()
        let active = stored?.active
        self.accounts = stored?.accounts ?? []
        self.activeAccount = active
        self.authStatus = Self.computeAuthStatus(for: active, invalidated: false)

        box.activate(active, bumpGeneration: false)
        self.swrCache.bind(to: box)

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
                guard store.beginRotation(currentAccount) else { return .transientFailure }
                do {
                    guard let rotated = try await oauthClient.refreshSession(currentAccount) else {
                        store.invalidateRotation(currentAccount)
                        box.markInvalidated(failedAccessToken)
                        return .invalidated
                    }
                    return await box.commitRotation(rotated, replacing: currentAccount, store: store)
                } catch let apiError as ApiError {
                    if [400, 401, 403].contains(apiError.statusCode) {
                        store.invalidateRotation(currentAccount)
                        box.markInvalidated(failedAccessToken)
                        return .invalidated
                    }
                    _ = store.finishRotation(currentAccount, replacing: currentAccount)
                    return .transientFailure
                } catch {
                    _ = store.finishRotation(currentAccount, replacing: currentAccount)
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

        if stored == nil { authState = .error("无法读取钥匙串，请解锁设备后重试") }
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
        guard let next = sessionStore.setActiveUser(userID: userID) else {
            authState = .error("无法从钥匙串切换账号，请重试")
            return
        }
        expiration = nil
        snapshotBox.clearInvalidation()
        snapshotBox.activate(next)
        accounts = sessionStore.loadAccounts()
        activeAccount = next
        authStatus = Self.computeAuthStatus(for: next, invalidated: false)
        authState = .idle
        await swrCache.updateSessionStamp(Self.sessionStamp(account: next, status: authStatus), generation: sessionGeneration)
    }

    public func signOut(removeFromVault: Bool = true) async {
        guard let current = sessionStore.activeAccount(), current.userID == activeAccount?.userID else {
            authState = .error("无法读取本机登录凭据，请重试")
            return
        }
        let oldAccess = current.accessToken
        let oldRefresh = current.refreshToken
        let nextAccount: SavedAccount?
        if removeFromVault {
            do { nextAccount = try sessionStore.removeVerified(userID: current.userID) }
            catch { authState = .error("无法从钥匙串移除账号，请重试"); return }
        } else {
            nextAccount = nil
        }
        expiration = nil
        snapshotBox.clearInvalidation()
        snapshotBox.activate(nextAccount)
        accounts = sessionStore.loadAccounts()
        activeAccount = nextAccount
        authStatus = Self.computeAuthStatus(for: nextAccount, invalidated: false)
        authState = .idle
        let generation = sessionGeneration
        await swrCache.endSession(next: Self.sessionStamp(account: nextAccount, status: authStatus),
                                  generation: generation, removing: current.userID)
        if !(await oauthClient.logout(accessToken: oldAccess, refreshToken: oldRefresh)), generation == sessionGeneration {
            authState = .error("已在本机退出，未能确认远端会话已撤销")
        }
    }

    public func signOutAll() async {
        guard let oldAccounts = try? sessionStore.readAccounts().accounts,
              sessionStore.clearAllAccounts() else {
            authState = .error("无法清空钥匙串，请重试")
            return
        }
        expiration = nil
        snapshotBox.clearInvalidation()
        snapshotBox.update(token: nil, bumpGeneration: true)
        accounts = []
        activeAccount = nil
        authStatus = .signedOut
        authState = .idle
        let generation = sessionGeneration
        await swrCache.endSession(next: "guest", generation: generation, removing: nil)
        for account in oldAccounts {
            if !(await oauthClient.logout(accessToken: account.accessToken, refreshToken: account.refreshToken)),
               generation == sessionGeneration {
                authState = .error("已在本机退出，未能确认所有远端会话已撤销")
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
        guard sessionStore.saveOrUpdateAccount(account, makeActive: false) else { return }
        accounts = sessionStore.loadAccounts()
        if activeAccount?.userID == account.userID {
            activeAccount = account
        }
    }

    /// Re-syncs observable state from `sessionStore` after a background token rotation.
    public func syncFromStore() {
        guard let stored = try? sessionStore.readAccounts() else {
            authState = .error("无法读取钥匙串，请解锁设备后重试")
            return
        }
        accounts = stored.accounts
        // A background rotation can update credentials, never select another
        // subject or reactivate a generation that already expired.
        guard stored.active?.userID == activeAccount?.userID, isSignedIn else { return }
        activeAccount = stored.active
    }

    private func applyCallbackResult(_ result: OAuthCallbackResult) async {
        switch result {
        case .success(var account):
            if let enrichAccount {
                account = await enrichAccount(account)
            }
            guard account.refreshToken?.isEmpty == false,
                  sessionStore.saveOrUpdateAccount(account, makeActive: true) else {
                authState = .error("无法安全保存登录凭据，请重试")
                return
            }
            expiration = nil
            snapshotBox.clearInvalidation()
            snapshotBox.activate(account)
            accounts = sessionStore.loadAccounts()
            activeAccount = account
            authStatus = .active
            authState = .idle
            await swrCache.updateSessionStamp(Self.sessionStamp(account: account, status: .active), generation: sessionGeneration)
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
            for await event in stream {
                guard let self else { break }
                guard let id = self.signedInUserID, event.userID == id,
                      event.generation == self.sessionGeneration else { continue }
                self.authStatus = .expired
                self.expiration = event
                self.snapshotBox.update(token: nil, bumpGeneration: true)
                let generation = self.sessionGeneration
                await self.swrCache.updateSessionStamp("guest", generation: generation)
                guard self.sessionGeneration == generation else { continue }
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
