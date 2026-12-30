import Foundation
import IGNGCore

// MARK: - Ink Site Endpoints

public struct InkSiteEndpoints: Equatable, Sendable {
    public static let defaultAPIBaseURL = "https://www.igng.net"
    public static let defaultSSOBaseURL = "https://sso.igng.net"
    public static let defaultInkWebBaseURL = "https://ink.igngbbs.net"
    public static let defaultBBSDashBaseURL = "https://dash.igngbbs.net"
    public static let iosClientID = "igng_ink_ios"
    public static let iosRedirectURI = "net.igng.ink://auth/callback"

    public let apiBaseURL: String
    public let ssoBaseURL: String
    public let inkWebBaseURL: String
    public let bbsDashBaseURL: String

    public init(
        apiBaseURL: String = Self.defaultAPIBaseURL,
        ssoBaseURL: String = Self.defaultSSOBaseURL,
        inkWebBaseURL: String = Self.defaultInkWebBaseURL,
        bbsDashBaseURL: String = Self.defaultBBSDashBaseURL
    ) {
        self.apiBaseURL = apiBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.ssoBaseURL = ssoBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.inkWebBaseURL = inkWebBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.bbsDashBaseURL = bbsDashBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    public static let production = Self()

    public var apiRoot: String { apiBaseURL }
    public var ssoRoot: String { ssoBaseURL }
    public var apiV1Base: String { "\(apiRoot)/api/v1" }
    public var inkWebRoot: String { inkWebBaseURL }
    public var bbsDashRoot: String { bbsDashBaseURL }

    public var coreEndpoints: IgngEndpoints {
        IgngEndpoints(apiRoot: apiRoot, ssoRoot: ssoRoot)
    }

    public func workMediaURLString(workID: Int, mediaID: String?) -> String? {
        guard let raw = mediaID?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let clean = raw.hasPrefix("med_") ? String(raw.dropFirst(4)) : raw
        guard !clean.isEmpty else { return nil }
        return "\(apiV1Base)/ink/works/\(workID)/media/\(clean)"
    }

    public func workMediaURL(workID: Int, mediaID: String?) -> URL? {
        workMediaURLString(workID: workID, mediaID: mediaID).flatMap(URL.init(string:))
    }

    public func materialRepoRawURLString(workID: Int, path: String) -> String {
        var allowed = CharacterSet.urlQueryAllowed
        allowed.remove(charactersIn: "&+=?")
        let encoded = path.addingPercentEncoding(withAllowedCharacters: allowed) ?? path
        return "\(apiV1Base)/ink/works/\(workID)/material-repo/raw?path=\(encoded)"
    }

    public func materialRepoRawURL(workID: Int, path: String) -> URL? {
        URL(string: materialRepoRawURLString(workID: workID, path: path))
    }

    public func resolveMediaURLString(_ rawURL: String?, workID: Int? = nil) -> String? {
        guard let value = rawURL?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else {
            return nil
        }
        if value.lowercased().hasPrefix("http://") {
            if let host = IgngEndpoints.extractHost(value), host == "qlogo.cn" || host.hasSuffix(".qlogo.cn") {
                return "https://" + value.dropFirst(7)
            }
            return value
        }
        if value.lowercased().hasPrefix("https://") {
            return value
        }
        if value.hasPrefix("/api/v1/") {
            return "\(apiRoot)\(value)"
        }
        if let legacy = Self.parseLegacyInkMediaPath(value) {
            return "\(apiV1Base)/ink/works/\(legacy.workID)/media/\(legacy.mediaID)"
        }
        if let workID, Self.isRawHexMediaID(value) {
            return workMediaURLString(workID: workID, mediaID: value)
        }
        if value.hasPrefix("/") {
            return "\(inkWebRoot)\(value)"
        }
        return value
    }

    public func resolveMediaURL(_ rawURL: String?, workID: Int? = nil) -> URL? {
        resolveMediaURLString(rawURL, workID: workID).flatMap(URL.init(string:))
    }

    public func workWebURL(workID: Int) -> URL? {
        URL(string: "\(inkWebRoot)/works/\(workID)")
    }

    public func chapterWebURL(workID: Int, nodeID: String) -> URL? {
        URL(string: "\(inkWebRoot)/works/\(workID)/read/\(nodeID)")
    }

    public func backstageWebURL(workID: Int? = nil) -> URL? {
        if let workID {
            return URL(string: "\(inkWebRoot)/backstage?work=\(workID)")
        }
        return URL(string: "\(inkWebRoot)/backstage")
    }

    public func rulesWebURL() -> URL? {
        URL(string: "\(inkWebRoot)/rules")
    }

    public func termsWebURL() -> URL? {
        URL(string: "\(inkWebRoot)/terms")
    }

    public func creatorStudioURL() -> URL? {
        URL(string: "\(bbsDashRoot)/ink")
    }

    private static func isRawHexMediaID(_ value: String) -> Bool {
        guard value.utf8.count == 32 else { return false }
        return value.utf8.allSatisfy { byte in
            (byte >= 48 && byte <= 57) || (byte >= 65 && byte <= 70) || (byte >= 97 && byte <= 102)
        }
    }

    private static func parseLegacyInkMediaPath(_ value: String) -> (workID: String, mediaID: String)? {
        let prefix = "/api/ink/works/"
        guard value.hasPrefix(prefix) else { return nil }
        let rest = value.dropFirst(prefix.count)
        let parts = rest.split(separator: "/", omittingEmptySubsequences: false)
        guard parts.count == 3,
              parts[1] == "media",
              !parts[0].isEmpty,
              parts[0].allSatisfy(\.isNumber),
              !parts[2].isEmpty else {
            return nil
        }
        let validMedia = parts[2].allSatisfy { ch in
            ch.isLetter || ch.isNumber || ch == "_" || ch == "-"
        }
        guard validMedia else { return nil }
        return (String(parts[0]), String(parts[2]))
    }
}

// MARK: - Ink Error Mapper

public enum InkErrorMapper {
    public static func map(status: Int, code: String, serverMessage: String) -> String {
        let trimmed = serverMessage.trimmingCharacters(in: .whitespacesAndNewlines)
        switch code {
        case "ink.work_not_found":
            return trimmed.isEmpty ? "作品不存在或暂不可访问" : trimmed
        case "ink.work_forbidden":
            return trimmed.isEmpty ? "你当前没有权限查看或操作这部作品" : trimmed
        case "ink.node_not_found":
            return trimmed.isEmpty ? "该章节或画页不存在" : trimmed
        case "ink.author_not_found":
            return trimmed.isEmpty ? "作者不存在" : trimmed
        case "ink.comment_not_found":
            return trimmed.isEmpty ? "评论不存在或已不可回复" : trimmed
        case "ink.comment_forbidden":
            return trimmed.isEmpty ? "暂无法发表此评论" : trimmed
        case "ink.rating_ineligible":
            return trimmed.isEmpty ? "需先达到有效阅读进度与时长门槛后再评分" : trimmed
        case "ink.session_replaced":
            return trimmed.isEmpty ? "当前作品已在其他设备继续阅读，正在同步最新会话" : trimmed
        case "ink.edition_changed":
            return trimmed.isEmpty ? "作品刚更新了新版本，请刷新后重试" : trimmed
        case "ink.appeal_conflict":
            return trimmed.isEmpty ? "当前记录不可申诉或已有进行中的申诉" : trimmed
        case "ink.material_repo_unavailable":
            return trimmed.isEmpty ? "外部素材仓库暂不可访问，请稍后再试" : trimmed
        default:
            return trimmed
        }
    }

    public static func wrap(_ error: Error) -> ApiError {
        if let apiError = error as? ApiError {
            let domainMessage = map(
                status: apiError.statusCode,
                code: apiError.errorCode ?? "",
                serverMessage: apiError.serverMessage
            )
            if !domainMessage.isEmpty && domainMessage != apiError.message {
                return ApiError(
                    statusCode: apiError.statusCode,
                    errorCode: apiError.errorCode,
                    serverMessage: apiError.serverMessage,
                    requestID: apiError.requestID,
                    retryAfterSeconds: apiError.retryAfterSeconds,
                    mappedMessage: domainMessage
                )
            }
            return apiError
        }
        return ApiError(statusCode: 0, errorCode: "network.offline", serverMessage: error.localizedDescription)
    }

    public static func describe(_ error: Error) -> String {
        wrap(error).message
    }

    public static func isSessionReplaced(_ error: Error) -> Bool {
        (error as? ApiError)?.errorCode == "ink.session_replaced"
    }

    public static func isEditionChanged(_ error: Error) -> Bool {
        (error as? ApiError)?.errorCode == "ink.edition_changed"
    }
}

// MARK: - Ink Formatters

public enum InkFormatters {
    public static func workTypeLabel(_ type: String?) -> String {
        type == "GALLERY" ? "漫画" : "小说"
    }

    public static func episodeUnitLabel(_ type: String?, galleryFormat: String? = nil) -> String {
        if type != "GALLERY" { return "章" }
        return galleryFormat == "COLLECTION" ? "组" : "话"
    }

    public static func completionLabel(_ completion: String?, type: String? = "MANUSCRIPT") -> String {
        switch completion {
        case "COMPLETED":
            return "已完结"
        case "DISCONTINUED":
            return "已断更"
        default:
            return type == "GALLERY" ? "更新中" : "连载中"
        }
    }

    public static func categoryLabel(_ category: String?) -> String {
        switch category {
        case "EXTRA": return "番外"
        case "NOTICE": return "公告"
        default: return "正文"
        }
    }

    public static func essayScopeLabel(
        _ scope: String?,
        workType: String? = "MANUSCRIPT",
        unitLabel: String? = nil
    ) -> String {
        switch scope?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "WORK":
            return workType == "GALLERY" ? "整部作品随笔" : "全书随笔"
        case "VOLUME":
            return "卷随笔"
        case "CHAPTER":
            let cleanUnit = unitLabel?.trimmingCharacters(in: .whitespacesAndNewlines)
            let unit = (cleanUnit?.isEmpty == false) ? cleanUnit! : (workType == "GALLERY" ? "话" : "章")
            return "\(unit)随笔"
        default:
            return "作者随笔"
        }
    }

    public static func essayScopeCaption(
        scope: String?,
        workType: String? = "MANUSCRIPT",
        unitLabel: String? = nil,
        targetName: String? = nil
    ) -> String {
        let base = essayScopeLabel(scope, workType: workType, unitLabel: unitLabel)
        let target = targetName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let normalized = scope?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if !target.isEmpty && normalized != "WORK" {
            return "\(base) · \(target)"
        }
        return base
    }

    public static func displayNodeTitle(name: String, number: String? = nil) -> String {
        let num = number?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if num.isEmpty {
            return cleanName.isEmpty ? "未命名章节" : cleanName
        }
        if cleanName.isEmpty { return num }
        if cleanName.hasPrefix(num) { return cleanName }
        return "\(num) \(cleanName)"
    }

    public static func displayNodeTitle(_ node: InkDirectoryNodeDTO) -> String {
        displayNodeTitle(name: node.name, number: node.publication?.number)
    }

    public static func displayNodeTitle(_ node: InkNodePayloadDTO) -> String {
        displayNodeTitle(name: node.name, number: node.publication?.number)
    }

    public static func restrictedNodeLabel(review: InkNodeReviewStatusDTO?, node: InkDirectoryNodeDTO) -> String? {
        let num = node.publication?.number?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let prefix = num.isEmpty ? "" : "\(num) "
        switch review?.level {
        case "LIMITED": return "\(prefix)未过审"
        case "BANNED": return "\(prefix)禁止查看"
        default: return nil
        }
    }

    public static func aiLevelBadge(_ aiLevel: String?, type: String? = "MANUSCRIPT") -> String? {
        switch aiLevel {
        case "HUMAN", "LOW_OR_NONE":
            return "人工创作"
        case "AI_WRITING":
            return type == "GALLERY" ? "人工构思 · AI 作画" : "人工构思 · AI 执笔"
        case "AI_FULL":
            return "AI 主力创作"
        default:
            return nil
        }
    }

    public static func aiSourceLabel(_ source: String?) -> String {
        switch source {
        case "HUMAN": return "人工构思"
        case "AI_WISH": return "AI 许愿生成"
        default: return "未声明"
        }
    }

    public static func licenseLabel(_ license: String?) -> String {
        switch license {
        case "RESERVED": return "保留权利，其他用途另行授权"
        case "BY-NC-ND": return "CC BY-NC-ND 4.0"
        case "BY-NC-SA": return "CC BY-NC-SA 4.0"
        case "BY-SA": return "CC BY-SA 4.0"
        case "BY": return "CC BY 4.0"
        default: return "未声明"
        }
    }

    public static func characterRoleLabel(_ role: String?) -> String {
        switch role {
        case "PROTAGONIST": return "主角"
        case "MAIN": return "主要角色"
        case "SUPPORTING": return "配角"
        case "ANTAGONIST": return "反派"
        default: return "角色"
        }
    }

    public static func audienceLabel(visibility: String, limited: Bool) -> String? {
        let scope = visibilityBadge(visibility)
        guard limited else { return scope }
        return scope.map { $0 + " · 限制查看" } ?? "限制查看"
    }

    public static func visibilityBadge(_ visibility: String?) -> String? {
        switch visibility {
        case "PRIVATE": return "私密"
        case "PARTIAL": return "部分可见"
        default: return nil
        }
    }

    public static func formatDuration(_ seconds: Int) -> String {
        let s = max(0, seconds)
        if s < 60 { return "\(s) 秒" }
        let minutes = (s + 30) / 60
        if minutes < 60 { return "\(minutes) 分钟" }
        let hours = minutes / 60
        let rem = minutes % 60
        return rem == 0 ? "\(hours) 小时" : "\(hours) 小时 \(rem) 分钟"
    }

    public static func formatCount(_ value: Int) -> String {
        if value >= 10_000 {
            return String(format: "%.1f万", Double(value) / 10_000.0)
        }
        return "\(value)"
    }

    public static func formatRating(_ rating: InkRatingSummaryDTO?) -> String {
        guard let rating, rating.count > 0, let avg = rating.average else {
            return "—"
        }
        return String(format: "%.1f", avg)
    }

    public static func relativeTime(_ isoString: String?, now: Date = Date()) -> String {
        IgngFormatters.relativeTime(isoString, now: now, emptyFallback: "")
    }

    public static func formatFileSize(_ bytes: Int64) -> String {
        guard bytes > 0 else { return "" }
        if bytes < 1024 { return "\(bytes) B" }
        if bytes < 1024 * 1024 {
            return String(format: "%.1f KiB", Double(bytes) / 1024.0)
        }
        return String(format: "%.2f MiB", Double(bytes) / (1024.0 * 1024.0))
    }

    public static func formatStorageSize(_ bytes: Int64) -> String {
        guard bytes > 0 else { return "0 B" }
        if bytes < 1024 { return "\(bytes) B" }
        if bytes < 1024 * 1024 {
            return String(format: "%.1f KB", Double(bytes) / 1024.0)
        }
        if bytes < 1024 * 1024 * 1024 {
            return String(format: "%.1f MB", Double(bytes) / (1024.0 * 1024.0))
        }
        return String(format: "%.2f GB", Double(bytes) / (1024.0 * 1024.0 * 1024.0))
    }
}
