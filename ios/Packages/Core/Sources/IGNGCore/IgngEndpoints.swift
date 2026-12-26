import Foundation

/// Shared Client API v1 endpoint configuration.
public struct IgngEndpoints: Equatable, Sendable {
    public let apiRoot: String
    public let ssoRoot: String

    public init(apiRoot: String = "https://www.igng.net", ssoRoot: String = "https://sso.igng.net") {
        self.apiRoot = apiRoot.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.ssoRoot = ssoRoot.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    public static let production = Self()

    public var apiV1Base: String { "\(apiRoot)/api/v1" }
    public var oauthAuthorizeURL: String { "\(ssoRoot)/oauth/authorize" }
    public var oauthTokenURL: String { "\(ssoRoot)/api/oauth/token" }

    public var trustedAuthHosts: Set<String> {
        var hosts = Set<String>()
        if let apiHost = Self.extractHost(apiRoot) { hosts.insert(apiHost) }
        if let ssoHost = Self.extractHost(ssoRoot) { hosts.insert(ssoHost) }
        return hosts
    }

    public func isTrustedAuthHost(_ url: URL) -> Bool {
        guard let host = url.host?.lowercased() else { return false }
        return trustedAuthHosts.contains(host)
    }

    public func isTrustedAuthHost(_ urlString: String) -> Bool {
        guard let url = URL(string: urlString) else { return false }
        return isTrustedAuthHost(url)
    }

    public func mediaContentURL(mediaID: String) -> String {
        let trimmed = mediaID.trimmingCharacters(in: .whitespacesAndNewlines)
        return "\(apiRoot)/api/v1/media/\(trimmed)/content"
    }

    /// Resolves relative `/api/v1/...` paths against `apiRoot` and upgrades known cleartext
    /// avatar CDN hosts (`qlogo.cn`) to HTTPS.
    public func resolveMediaURL(_ pathOrURL: String?) -> URL? {
        guard let raw = pathOrURL?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        if raw.lowercased().hasPrefix("http://") {
            if let host = Self.extractHost(raw), host == "qlogo.cn" || host.hasSuffix(".qlogo.cn") {
                return URL(string: "https://" + raw.dropFirst(7))
            }
            return URL(string: raw)
        }
        if raw.lowercased().hasPrefix("https://") {
            return URL(string: raw)
        }
        let cleaned = raw.drop { $0 == "/" }
        return URL(string: "\(apiRoot)/\(cleaned)")
    }

    public static func extractHost(_ urlString: String) -> String? {
        guard let url = URL(string: urlString), let host = url.host, !host.isEmpty else {
            return nil
        }
        return host.lowercased()
    }
}

/// Helper for opaque Client API v1 prefixed identifiers (`usr_42`, `med_9`, etc.).
public enum V1ID {
    public static func format(prefix: String, id: Int) -> String { "\(prefix)_\(id)" }
    public static func format(prefix: String, id: Int64) -> String { "\(prefix)_\(id)" }
    public static func user(_ id: Int64) -> String { "usr_\(id)" }
    public static func user(_ id: Int) -> String { "usr_\(id)" }
    public static func media(_ id: Int) -> String { "med_\(id)" }

    public static func parseNumeric(_ raw: String?) -> Int? {
        guard let value = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else {
            return nil
        }
        let tail = value.split(separator: "_", maxSplits: 1).last.map(String.init) ?? value
        return Int(tail)
    }
}

/// Shared domain-agnostic formatters aligned with Android `IgngCoreFormatters`.
public enum IgngFormatters {
    private static let chinaLocale = Locale(identifier: "zh_CN")

    public static func compactCount(_ value: Int) -> String {
        compactNumber(Int64(value))
    }

    public static func compactNumber(_ value: Int64) -> String {
        switch value {
        case 100_000_000...:
            return String(format: "%.1f亿", Double(value) / 100_000_000.0)
        case 100_000...:
            return "\(value / 10_000)万"
        case 10_000...:
            return String(format: "%.1f万", Double(value) / 10_000.0)
        case 1_000...:
            return String(format: "%.1fk", Double(value) / 1_000.0)
        default:
            return String(value)
        }
    }

    public static func formatBytes(_ bytes: Int64) -> String {
        guard bytes >= 0 else { return "—" }
        let gb: Double = 1024 * 1024 * 1024
        let mb: Double = 1024 * 1024
        let kb: Double = 1024
        let d = Double(bytes)
        if d >= gb { return String(format: "%.2f GB", d / gb) }
        if d >= mb { return String(format: "%.1f MB", d / mb) }
        if d >= kb { return String(format: "%.0f KB", d / kb) }
        return "\(bytes) B"
    }

    public static func parseDate(_ raw: String?) -> Date? {
        guard let text = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else {
            return nil
        }
        let isoFrac = ISO8601DateFormatter()
        isoFrac.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = isoFrac.date(from: text) { return date }
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime]
        if let date = iso.date(from: text) { return date }
        if let numeric = Double(text) {
            return numeric > 1_000_000_000_000 ? Date(timeIntervalSince1970: numeric / 1000) : Date(timeIntervalSince1970: numeric)
        }
        return nil
    }

    public static func relativeTime(_ isoUTC: String?, now: Date = Date(), emptyFallback: String = "") -> String {
        guard let isoUTC, !isoUTC.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return emptyFallback
        }
        guard let date = parseDate(isoUTC) else { return isoUTC }
        let seconds = Int(now.timeIntervalSince(date))
        if seconds < 45 { return "刚刚" }
        if seconds < 3600 { return "\(seconds / 60) 分钟前" }
        if seconds < 86_400 { return "\(seconds / 3600) 小时前" }
        if seconds < 86_400 * 7 { return "\(seconds / 86_400) 天前" }
        let formatter = DateFormatter()
        formatter.locale = chinaLocale
        formatter.dateFormat = seconds < 86_400 * 300 ? "M月d日" : "yyyy-MM-dd"
        return formatter.string(from: date)
    }

    public static func fullDateTime(_ isoUTC: String?, emptyFallback: String = "") -> String {
        guard let isoUTC, !isoUTC.isEmpty else { return emptyFallback }
        guard let date = parseDate(isoUTC) else { return String(isoUTC.prefix(16)).replacingOccurrences(of: "T", with: " ") }
        let formatter = DateFormatter()
        formatter.locale = chinaLocale
        formatter.dateFormat = "yyyy-MM-dd HH:mm"
        return formatter.string(from: date)
    }

    public static func shortDateTime(_ isoUTC: String?, emptyFallback: String = "") -> String {
        guard let isoUTC, !isoUTC.isEmpty else { return emptyFallback }
        guard let date = parseDate(isoUTC) else { return String(isoUTC.prefix(16)).replacingOccurrences(of: "T", with: " ") }
        let formatter = DateFormatter()
        formatter.locale = chinaLocale
        formatter.dateFormat = "MM-dd HH:mm"
        return formatter.string(from: date)
    }

    public static func timeOnly(_ isoUTC: String?) -> String {
        guard let isoUTC, !isoUTC.isEmpty else { return "—" }
        guard let date = parseDate(isoUTC) else { return isoUTC }
        let formatter = DateFormatter()
        formatter.locale = chinaLocale
        formatter.dateFormat = "HH:mm"
        return formatter.string(from: date)
    }
}
