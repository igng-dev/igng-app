import Foundation

public struct OAuthConfiguration: Sendable {
    public let clientID: String
    public let scheme: String

    public init(clientID: String, scheme: String) {
        self.clientID = clientID
        self.scheme = scheme
    }

    // Sideloading tools can rewrite the bundle ID. Read the registered scheme directly.
    public static var application: Self {
        guard let id = Bundle.main.object(forInfoDictionaryKey: "OAuthClientID") as? String,
              let types = Bundle.main.object(forInfoDictionaryKey: "CFBundleURLTypes") as? [[String: Any]],
              let schemes = types.first?["CFBundleURLSchemes"] as? [String],
              let scheme = schemes.first, !id.isEmpty, !scheme.isEmpty else {
            preconditionFailure("Missing OAuth client or callback scheme")
        }
        return Self(clientID: id, scheme: scheme)
    }

    public var redirectURI: String { "\(scheme)://auth/callback" }

    public enum Result: Equatable, Sendable {
        case authorized(code: String)
        case denied
    }

    public func parse(_ url: URL, expectedState: String) -> Result? {
        // Compare the entire encoded authority and path, including any port or userinfo.
        guard !expectedState.isEmpty,
              url.absoluteString.hasPrefix(redirectURI + "?"),
              let parts = URLComponents(url: url, resolvingAgainstBaseURL: false),
              parts.fragment == nil, let items = parts.queryItems else { return nil }

        var fields = [String: String]()
        for item in items where ["state", "code", "error"].contains(item.name) {
            guard fields[item.name] == nil, let value = item.value,
                  !value.isEmpty, !value.contains(where: \.isWhitespace) else { return nil }
            fields[item.name] = value
        }
        guard fields["state"] == expectedState else { return nil }
        switch (fields["code"], fields["error"]) {
        case (let code?, nil): return .authorized(code: code)
        case (nil, .some): return .denied
        default: return nil
        }
    }
}

/// A pending request belongs to one scene. No callback can create a session by itself.
public struct OAuthRequest {
    public let configuration: OAuthConfiguration
    public let state = UUID().uuidString
    private let started: Date
    private let expires: Date
    private var active = true

    public init(configuration: OAuthConfiguration, now: Date = Date()) {
        self.configuration = configuration
        started = now
        expires = now.addingTimeInterval(TimeInterval(OAuthPendingRequest.lifetime))
    }

    public mutating func cancel() { active = false }

    public mutating func consume(_ url: URL, now: Date = Date()) -> OAuthConfiguration.Result? {
        guard active, started <= now, now < expires,
              let result = configuration.parse(url, expectedState: state) else { return nil }
        active = false
        return result
    }
}
