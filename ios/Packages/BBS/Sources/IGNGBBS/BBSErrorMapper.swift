import Foundation
import IGNGCore

/// Domain-specific error message mapping matching Android `BbsErrorMapper`.
public enum BBSErrorMapper {
    public static func map(status: Int, code: String, serverMessage: String) -> String {
        switch code {
        case "bbs.post_not_found":
            return serverMessage.isEmpty ? "文章不存在或已删除" : serverMessage
        case "bbs.post_forbidden":
            return serverMessage.isEmpty ? "你暂时无权查看或操作这篇文章" : serverMessage
        case "bbs.post_invalid_state":
            return serverMessage.isEmpty ? "内容当前状态不允许此操作" : serverMessage
        case "bbs.comment_not_found":
            return serverMessage.isEmpty ? "评论不存在或已删除" : serverMessage
        case "bbs.comment_blocked":
            return serverMessage.isEmpty ? "内容触发社区审核规则，请修改后重试" : serverMessage
        case "bbs.column_not_found":
            return serverMessage.isEmpty ? "专栏不存在" : serverMessage
        case "bbs.column_forbidden":
            return serverMessage.isEmpty ? "没有该专栏的操作权限" : serverMessage
        case "bbs.column_conflict":
            return serverMessage.isEmpty ? "专栏标识或状态冲突，请检查后重试" : serverMessage
        case "bbs.series_not_found":
            return serverMessage.isEmpty ? "系列不存在" : serverMessage
        case "bbs.series_forbidden":
            return serverMessage.isEmpty ? "没有该系列的管理权限" : serverMessage
        case "bbs.appeal_pending":
            return "该内容已有进行中的申诉，请等待复核结果"
        case "bbs.appeal_not_allowed":
            return serverMessage.isEmpty ? "当前处置暂不支持再次申诉" : serverMessage
        case "bbs.report_duplicate":
            return "你已举报过这条内容，请等待处理"
        case "bbs.daily_limit_exceeded":
            return serverMessage.isEmpty ? "今日操作次数已达上限，请稍后再试" : serverMessage
        default:
            return serverMessage
        }
    }

    public static func friendlyMessage(for error: Error) -> String {
        if let api = error as? ApiError {
            if let code = api.errorCode, !code.isEmpty {
                let mapped = map(status: api.statusCode, code: code, serverMessage: api.serverMessage)
                if !mapped.isEmpty { return mapped }
            }
            return api.message
        }
        return error.localizedDescription
    }
}

public enum BBSCacheTags {
    public static let bootstrap = "bbs_bootstrap"
    public static let home = "bbs_home"
    public static let feed = "bbs_feed"
    public static let posts = "bbs_posts"
    public static let postLists = "bbs_post_lists"
    public static let comments = "bbs_comments"
    public static let columns = "bbs_columns"
    public static let inbox = "bbs_inbox"
    public static let creator = "bbs_creator"
    public static let favorites = "bbs_favorites"
    public static let following = "bbs_following"
    public static let userProfiles = "bbs_user_profiles"
    public static let settings = "bbs_settings"
    public static let admin = "bbs_admin"
    public static let tags = "bbs_tags"
    public static let rules = "bbs_rules"
}

public enum BBSCacheKeys {
    public static let bootstrap = "bbs:bootstrap"
    public static let home = "bbs:home"
    public static let tags = "bbs:tags"
    public static let rules = "bbs:rules"

    public static func feed(categorySlug: String?, sort: String, excludeSeries: Bool = false) -> String {
        let scope = (categorySlug ?? "").isEmpty ? "all" : (categorySlug ?? "all")
        let suffix = excludeSeries ? ":noser" : ""
        return "bbs:feed:\(scope):\(sort)\(suffix)"
    }

    public static func tagFeed(tag: String, sort: String) -> String {
        "bbs:tag:\(tag.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()):\(sort)"
    }

    public static func columns(mine: Bool, categoryId: String?, query: String) -> String {
        "bbs:columns:\(mine ? "mine" : "all"):\(categoryId ?? ""):\(query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())"
    }

    public static func columnDetail(_ columnIdOrSlug: String) -> String { "bbs:column:\(columnIdOrSlug)" }
    public static func postDetail(_ postId: String) -> String { "bbs:post:\(postId)" }
    public static func postComments(_ postId: String, sortBy: String) -> String { "bbs:post:\(postId):comments:\(sortBy)" }
    public static func inbox(tab: String, unreadOnly: Bool, query: String) -> String {
        "bbs:inbox:\(tab):\(unreadOnly):\(query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())"
    }
    public static let creatorOverview = "bbs:creator:overview"
    public static func creatorPosts(filter: String) -> String { "bbs:creator:posts:\(filter)" }
    public static let creatorInvites = "bbs:creator:invites"
    public static let creatorColumns = "bbs:creator:columns"
    public static let creatorSeries = "bbs:creator:series"
    public static let creatorMedia = "bbs:creator:media"
    public static func userProfile(_ userIdOrUsername: String) -> String { "bbs:user:\(userIdOrUsername)" }
    public static let favorites = "bbs:favorites"
    public static func following(tab: String) -> String { "bbs:following:\(tab)" }
    public static let mySettings = "bbs:my_settings"
}

public enum BBSCachePolicies {
    public static let realtime = IgngFreshnessPolicy(freshTTL: 20)
    public static let bootstrap = IgngFreshnessPolicy(freshTTL: 45)
    public static let standard = IgngFreshnessPolicy(freshTTL: 60)
    public static let settings = IgngFreshnessPolicy(freshTTL: 90)
    public static let detail = IgngFreshnessPolicy(freshTTL: 180)
    public static let `static` = IgngFreshnessPolicy(freshTTL: 900)
    public static let rules = IgngFreshnessPolicy(freshTTL: 1800)
}

public enum BBSFormatters {
    public static func postStatusLabel(_ status: Int, lifecycle: String = "") -> String {
        if !lifecycle.isEmpty {
            switch lifecycle {
            case "published": return "已发布"
            case "draft": return "草稿"
            case "pending": return "审核中"
            case "rejected": return "未通过"
            case "deleted": return "已删除"
            case "scheduled": return "定时发布"
            default: break
            }
        }
        switch status {
        case 0: return "已发布"
        case 1: return "草稿"
        case 2: return "审核中"
        case 3: return "未通过"
        default: return "未知"
        }
    }

    public static func moderationLabel(_ status: String?) -> String? {
        switch status {
        case "pending": return "审核中"
        case "rejected": return "未通过"
        case "approved": return "已通过"
        case "provisional": return "临时展示"
        default: return nil
        }
    }

    public static func joinModeLabel(_ mode: String) -> String {
        switch mode {
        case "open": return "自由加入"
        case "approval", "apply": return "需要申请"
        case "invite": return "仅限邀请"
        case "closed": return "暂不开放"
        default: return mode
        }
    }

    public static func inviteStatusLabel(_ status: String) -> String {
        switch status {
        case "pending": return "待处理"
        case "accepted": return "已接受"
        case "declined", "rejected": return "已拒绝"
        case "cancelled": return "已取消"
        default: return status
        }
    }
}

/// Resolves `igng://media/<id>` placeholders and `media_urls` maps inside post markdown
/// into absolute URLs renderable by `BentoMarkdownView`.
public enum BBSMediaResolver {
    public static func resolveMarkdown(
        _ markdown: String,
        mediaUrls: [String: String],
        endpoints: IgngEndpoints = .production
    ) -> String {
        guard !markdown.isEmpty else { return markdown }
        var output = markdown
        for (mediaId, rawURL) in mediaUrls {
            let resolved = endpoints.resolveMediaURL(rawURL)?.absoluteString ?? rawURL
            output = output.replacingOccurrences(of: "igng://media/\(mediaId)", with: resolved)
            output = output.replacingOccurrences(of: "igng://media/med_\(mediaId)", with: resolved)
            if mediaId.hasPrefix("med_") {
                let raw = String(mediaId.dropFirst(4))
                output = output.replacingOccurrences(of: "igng://media/\(raw)", with: resolved)
            }
        }
        // Fallback for any unresolved igng://media/<id> tokens
        if let regex = try? NSRegularExpression(pattern: #"igng://media/([A-Za-z0-9_-]+)"#) {
            let ns = output as NSString
            let matches = regex.matches(in: output, range: NSRange(location: 0, length: ns.length))
            for match in matches.reversed() {
                let id = ns.substring(with: match.range(at: 1))
                let normalized = id.hasPrefix("med_") ? id : "med_\(id)"
                let url = endpoints.mediaContentURL(mediaID: normalized)
                if let range = Range(match.range, in: output) {
                    output.replaceSubrange(range, with: url)
                }
            }
        }
        return output
    }
}
