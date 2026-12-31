import Foundation

/// Ephemeral acknowledgements. The server checks every request against the current
/// content revision and account. Only an explicit confirmation may add a grant.
public final class ReviewSession: @unchecked Sendable {
    static let sessionHeader = "X-IGNG-Review-Session"
    static let ackHeader = "X-IGNG-Review-Ack"

    private struct Grant {
        let target: String
        let subject: String?
        let challenge: String
        let expires: TimeInterval
        var attachments: Set<String> = []
    }

    private let base: URL?
    private let generation: @Sendable () -> Int
    private let now: @Sendable () -> TimeInterval
    private let lock = NSLock()
    private var owner: Int
    private var sessionID = UUID().uuidString
    private var grants: [Grant] = []

    init(
        apiBase: String,
        generation: @escaping @Sendable () -> Int,
        now: @escaping @Sendable () -> TimeInterval = { ProcessInfo.processInfo.systemUptime }
    ) {
        self.base = URL(string: apiBase)
        self.generation = generation
        self.owner = generation()
        self.now = now
    }

    private func syncOwner() {
        let current = generation()
        if owner != current {
            owner = current
            sessionID = UUID().uuidString
            grants.removeAll()
        }
        let time = now()
        grants.removeAll { $0.expires <= time }
    }

    private func key(_ url: URL) -> String? {
        guard let base, url.scheme == "https", url.host == base.host, url.port == base.port,
              url.user == nil, url.password == nil,
              var components = URLComponents(url: url.standardized, resolvingAgainstBaseURL: false),
              components.percentEncodedPath.hasPrefix(base.path + "/") else { return nil }
        components.fragment = nil
        return components.string
    }

    /// Set subject for a resource hierarchy. The empty subject is the root's own warning.
    @discardableResult
    public func confirm(_ url: URL, challenge: String?, subject: String? = nil) -> Bool {
        guard let target = key(url), let challenge, !challenge.isEmpty,
              challenge.utf8.count <= 4096,
              challenge.utf8.allSatisfy({ (33...126).contains($0) }) else { return false }
        let parts = challenge.components(separatedBy: ",")
        guard parts.count <= 8, !parts.contains("") else { return false }
        lock.lock()
        defer { lock.unlock() }
        syncOwner()
        // A second challenge for the same work may cover an additional volume or node.
        grants.removeAll { $0.target == target && $0.subject == subject && (subject == nil || $0.challenge == challenge) }
        grants.append(Grant(target: target, subject: subject, challenge: challenge, expires: now() + 1800))
        if grants.count > 96 { grants.removeFirst() }
        return true
    }

    /// Drop earlier acknowledgments when the user revokes persistent consent.
    public func forget(_ url: URL) {
        guard let target = key(url) else { return }
        lock.lock()
        defer { lock.unlock() }
        syncOwner()
        grants.removeAll { $0.target == target }
    }

    /// A hint for revalidation only. A server response is still required before display.
    public func hasConfirmation(_ url: URL, subjects: Set<String>) -> Bool {
        guard let target = key(url) else { return false }
        lock.lock()
        defer { lock.unlock() }
        syncOwner()
        return grants.contains { grant in
            guard grant.target == target, let subject = grant.subject else { return false }
            return subjects.contains(subject)
        }
    }

    /// Only the precise, versioned URLs returned by an authorized GET inherit the confirmation.
    public func bindAttachments(_ url: URL, urls: [URL]) {
        guard let target = key(url) else { return }
        lock.lock()
        defer { lock.unlock() }
        syncOwner()
        if let index = grants.lastIndex(where: { $0.subject == nil && $0.target == target }) {
            grants[index].attachments = Set(urls.compactMap(key))
        }
    }

    func headers(for url: URL) -> [String: String] {
        guard let target = key(url) else { return [:] }
        lock.lock()
        defer { lock.unlock() }
        syncOwner()
        let matches = grants.reversed().filter { grant in
            target == grant.target || grant.attachments.contains(target) ||
                (grant.subject != nil && (target.hasPrefix(grant.target + "/") || target.hasPrefix(grant.target + "?")))
        }.sorted { $0.subject == "" && $1.subject != "" }
        var headers = [Self.sessionHeader: sessionID]
        var ack = ""
        var seen = Set<Substring>()
        for token in matches.lazy.flatMap({ $0.challenge.split(separator: ",") }) {
            if !seen.insert(token).inserted { continue }
            if seen.count > 8 || ack.utf8.count + token.utf8.count + 1 > 4096 { break }
            if !ack.isEmpty { ack.append(",") }
            ack += token
        }
        if !ack.isEmpty { headers[Self.ackHeader] = ack }
        return headers
    }
}
