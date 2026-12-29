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
    static func creatorStatus(_ post: BBSPostSummaryDTO) -> String {
        if post.status == 3 { return "已删除" }
        if post.banStatus == 2 { return "已禁止查看" }
        switch post.scheduleState {
        case "missed": return "已错过"
        case "failed": return "发布失败"
        case "rejected": return "计划已取消"
        case "waiting": return "到点待结论"
        case .some: return "定时发布"
        case nil: break
        }
        switch post.publicationState {
        case "SCHEDULED": return "定时发布"
        case "WAIT_REVIEW": return "等待结论"
        case "PRIVATE": return "仅自己可见"
        case "LIMITED": return "限制查看"
        case "LIVE": return "已发布"
        case "DRAFT": return "草稿"
        default: return postStatusLabel(post.status, lifecycle: post.lifecycle)
        }
    }

    static func planDate(_ iso: String?) -> Date? {
        guard let iso else { return nil }
        return (try? Date(iso, strategy: .iso8601.time(includingFractionalSeconds: true)))
            ?? (try? Date(iso, strategy: .iso8601))
    }

    static func creatorProgress(_ post: BBSPostSummaryDTO) -> String? {
        guard post.status != 3, post.banStatus != 2 else { return nil }
        var parts = [String]()
        if let version = post.readerVersion, version > 0 { parts.append("读者版 v\(version)") }
        if post.banStatus == 4 && post.publicationState != "LIMITED" { parts.append("当前版限制查看") }
        if post.scheduleState != nil, let date = planDate(post.scheduledAt) {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US_POSIX")
            formatter.timeZone = TimeZone(identifier: "Asia/Shanghai")
            formatter.dateFormat = "yyyy-MM-dd HH:mm"
            parts.append(formatter.string(from: date) + " 北京时间")
        }
        if ["missed", "failed", "rejected"].contains(post.scheduleState ?? "") {
            parts.append("不会自动补发，请核对后重新安排")
        } else if post.scheduleState == "waiting" {
            parts.append("原定时间后 15 分钟内有结论可发布")
        } else {
            switch post.reviewState {
            case "SKIPPED_SELF": parts.append("已标为限制查看，免内容审核")
            case "PRIVATE": parts.append("私密免审")
            case "PENDING": parts.append(post.publicationState == "LIVE" ? "后台审核中" : "审核中，未通过时限制查看")
            case "LIMITED": parts.append(post.scheduleState != nil ? "定时版将以限制查看方式发布" : "未通过审核，读者确认提示后可查看")
            default: break
            }
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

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
        // Normalize managed image aliases once. Never fall back to an independent original
        // when the server omitted a file from this version's authorized attachment set.
        let pattern = #"(?i)(?:igng://media/(?:med_)?|(?:https?://[^\s/]+)?/(?:i/|p/|api/media/posts/\d+/|api/media/files/|api/v1/media/med_))([a-z0-9_-]+)(?:\.(?:webp|png|jpe?g|gif|avif)|/content)?(?:[?#][^\s)'\x22<>]*)?"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return markdown }
        let ns = markdown as NSString
        var output = markdown
        for match in regex.matches(in: markdown, range: NSRange(location: 0, length: ns.length)).reversed() {
            let id = ns.substring(with: match.range(at: 1))
            let original = ns.substring(with: match.range)
            let raw = mediaUrls[original] ?? mediaUrls[id] ?? mediaUrls[id.lowercased()] ?? mediaUrls["med_\(id)"]
            let mapped = endpoints.resolveMediaURL(raw)?.absoluteString ?? "about:blank#unavailable"
            if let range = Range(match.range, in: output) { output.replaceSubrange(range, with: mapped) }
        }
        return output
    }
}
