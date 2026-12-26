import Foundation

public struct SessionExpiredEvent: Equatable, Sendable {
    public let url: String
    public let message: String

    public let generation: Int?
    public let userID: Int64?

    public init(url: String, message: String, session: RequestSession? = nil) {
        generation = session?.generation
        userID = session?.userID
        self.url = url
        self.message = message
    }
}

/// Broadcasts unrecoverable session expiration events to the UI layer.
public final class SessionExpiredNotifier: @unchecked Sendable {
    private let lock = NSLock()
    private var continuations: [UUID: AsyncStream<SessionExpiredEvent>.Continuation] = [:]

    private let current: @Sendable () -> RequestSession?

    public init(current: @escaping @Sendable () -> RequestSession? = { nil }) {
        self.current = current
    }

    public func events() -> AsyncStream<SessionExpiredEvent> {
        let id = UUID()
        return AsyncStream(bufferingPolicy: .bufferingNewest(4)) { continuation in
            lock.withLock {
                continuations[id] = continuation
            }
            continuation.onTermination = { [weak self] _ in
                self?.lock.withLock {
                    _ = self?.continuations.removeValue(forKey: id)
                }
            }
        }
    }

    public func notify(url: String, message: String, session: RequestSession? = nil) {
        let event = SessionExpiredEvent(url: url, message: message, session: session ?? current())
        let active = lock.withLock { Array(continuations.values) }
        for continuation in active {
            continuation.yield(event)
        }
    }

    public func notifyExpired(reason: String = "登录状态已失效，请重新登录") {
        notify(url: "", message: reason)
    }
}

public enum TokenRefreshResult: Equatable, Sendable {
    case refreshed(String)
    case invalidated
    case transientFailure
}

public struct RequestSession: Equatable, Sendable {
    public let generation: Int
    public let accessToken: String?

    public let userID: Int64?

    public init(generation: Int, accessToken: String?, userID: Int64? = nil) {
        self.userID = userID
        self.generation = generation
        self.accessToken = accessToken
    }
}

/// Coordinates single-flight OAuth 2.1 refresh-token rotation across concurrent 401 responses.
/// Because `refresh_token` is single-use on IGNG SSO, only the first caller executes the refresh
/// while concurrent callers reuse the newly rotated `access_token`.
/// Transient failures trigger a bounded cooldown (default 8s) to prevent refresh storms.
public actor SingleFlightTokenRefresher {
    public static let defaultTransientFailureCooldownSeconds: TimeInterval = 8.0

    private let currentTokenProvider: @Sendable () -> String?
    private let isTokenInvalidated: @Sendable (String) -> Bool
    private let sessionProvider: @Sendable () -> RequestSession
    private let transientFailureCooldown: TimeInterval
    private let clock: @Sendable () -> Date
    private let refreshBlock: @Sendable (String) async -> TokenRefreshResult

    private var rotationGeneration: Int?
    private var rotatedTokens: [String] = []
    private var lastTransientFailedToken: String?
    private var transientFailureCooldownUntil: Date = .distantPast
    private var inFlightTask: Task<TokenRefreshResult, Never>?
    private var inFlightToken: String?
    private var inFlightGeneration: Int?

    public init(
        currentTokenProvider: @escaping @Sendable () -> String?,
        isTokenInvalidated: @escaping @Sendable (String) -> Bool = { _ in false },
        sessionProvider: (@Sendable () -> RequestSession)? = nil,
        transientFailureCooldown: TimeInterval = SingleFlightTokenRefresher.defaultTransientFailureCooldownSeconds,
        clock: @escaping @Sendable () -> Date = { Date() },
        refreshBlock: @escaping @Sendable (String) async -> TokenRefreshResult
    ) {
        self.currentTokenProvider = currentTokenProvider
        self.isTokenInvalidated = isTokenInvalidated
        self.sessionProvider = sessionProvider ?? { RequestSession(generation: 0, accessToken: currentTokenProvider()) }
        self.transientFailureCooldown = transientFailureCooldown
        self.clock = clock
        self.refreshBlock = refreshBlock
    }

    public nonisolated func snapshot() -> RequestSession {
        sessionProvider()
    }

    public nonisolated func isCurrent(_ session: RequestSession?) -> Bool {
        guard let session else { return true }
        return snapshot().generation == session.generation
    }

    public func refreshIfNeeded(
        failedAccessToken: String,
        session: RequestSession? = nil
    ) async -> TokenRefreshResult {
        let requestSession = session ?? snapshot()
        let current = snapshot()
        guard requestSession.generation == current.generation else {
            return .transientFailure
        }

        // Wait on an existing in-flight refresh for the same token and generation.
        if let existing = inFlightTask,
           inFlightToken == failedAccessToken,
           inFlightGeneration == requestSession.generation {
            return await existing.value
        }

        // Serialize behind any other active refresh before inspecting updated state.
        if let existing = inFlightTask {
            _ = await existing.value
            return await refreshIfNeeded(failedAccessToken: failedAccessToken, session: requestSession)
        }

        let refreshedCurrent = snapshot()
        guard requestSession.generation == refreshedCurrent.generation else {
            return .transientFailure
        }

        if rotationGeneration != refreshedCurrent.generation {
            rotationGeneration = refreshedCurrent.generation
            rotatedTokens.removeAll()
            lastTransientFailedToken = nil
            transientFailureCooldownUntil = .distantPast
        }

        if isTokenInvalidated(failedAccessToken) {
            lastTransientFailedToken = nil
            transientFailureCooldownUntil = .distantPast
            return .invalidated
        }

        let latest = refreshedCurrent.accessToken?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if latest != failedAccessToken {
            if rotatedTokens.contains(failedAccessToken), !latest.isEmpty, !isTokenInvalidated(latest) {
                return .refreshed(latest)
            }
            return .transientFailure
        }

        if transientFailureCooldown > 0,
           lastTransientFailedToken == failedAccessToken,
           clock() < transientFailureCooldownUntil {
            return .transientFailure
        }

        let block = refreshBlock
        let task = Task<TokenRefreshResult, Never> {
            await block(failedAccessToken)
        }
        inFlightTask = task
        inFlightToken = failedAccessToken
        inFlightGeneration = requestSession.generation

        let outcome = await task.value

        inFlightTask = nil
        inFlightToken = nil
        inFlightGeneration = nil

        guard isCurrent(requestSession) else {
            return .transientFailure
        }

        switch outcome {
        case .refreshed:
            if rotatedTokens.count >= 8 { rotatedTokens.removeFirst() }
            rotatedTokens.append(failedAccessToken)
            lastTransientFailedToken = nil
            transientFailureCooldownUntil = .distantPast
        case .invalidated:
            lastTransientFailedToken = nil
            transientFailureCooldownUntil = .distantPast
        case .transientFailure:
            if transientFailureCooldown > 0 {
                lastTransientFailedToken = failedAccessToken
                transientFailureCooldownUntil = clock().addingTimeInterval(transientFailureCooldown)
            }
        }
        return outcome
    }
}
