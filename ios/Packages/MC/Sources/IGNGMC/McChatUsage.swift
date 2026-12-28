import Foundation
import IGNGCore

extension McChatYunyingStatusDTO {
    func headline(fallback: String?) -> String {
        if paused { return "已暂停" }
        if xingqingMode { return "性情模式" }
        return [base?.label, fallback].compactMap { $0 }.first { !$0.isEmpty } ?? "云萤"
    }
}

extension McChatUsageScopeDTO {
    var summary: String {
        guard ok else { return "不可用（用量账本查询失败）" }
        let known = "\(jobs) 轮，\(totalTokens) tokens"
        if unknownAttempts > 0 { return "\(known)（另有 \(unknownAttempts) 次请求未上报用量，未计入）" }
        if unknownJobs > 0 { return "\(known)（另有 \(unknownJobs) 轮未上报用量，未计入）" }
        return known
    }
}

private let quotaReasons = [
    "ok": "正常",
    "runtime_source_unconfigured": "未配置 Bot 运行时额度来源",
    "runtime_token_unconfigured": "未配置运行时只读令牌",
    "runtime_unauthorized": "运行时拒绝只读查询",
    "runtime_timeout": "运行时额度查询超时",
    "runtime_unreachable": "无法连接 Bot 运行时",
    "runtime_http_error": "运行时额度查询失败",
    "runtime_redirect": "运行时额度端点返回重定向",
    "invalid_runtime_response": "运行时额度响应无效",
    "runtime_response_stale": "运行时额度响应已过期",
    "provider_not_active": "当前 Bot 运行引擎未使用该 provider",
    "no_subscription_login": "当前登录方式不提供订阅额度（API key）",
    "login_required": "运行时未登录该 provider",
    "official_usage_unsupported": "当前官方 CLI 不支持只读额度查询",
    "upstream_error": "官方只读额度查询失败",
    "invalid_official_response": "官方只读响应无效",
    "invalid_usage_value": "官方只读额度值无效",
    "window_missing": "官方只读未提供该窗口",
    "window_duration_missing": "官方只读未标明窗口时长",
    "window_unsupported": "官方只读仅支持其他窗口",
    "reset_missing": "官方只读未提供有效重置时间",
    "reset_expired": "额度窗口重置时间已过",
    "reset_out_of_range": "额度窗口重置时间异常",
    "duplicate_window": "官方只读返回重复窗口",
    "gemini_group_missing": "官方只读未提供 Gemini 额度组",
    "gemini_group_ambiguous": "官方只读返回多个 Gemini 额度组",
]

extension McChatQuotaSourceDTO {
    var unavailableMessage: String {
        let fallback = state == "unconfigured" ? "runtime_source_unconfigured" : "upstream_error"
        return quotaReasons[reason.isEmpty ? fallback : reason] ?? "原因未知"
    }
}

extension McChatQuotaWindowStatusDTO {
    var summary: String {
        guard state == "ok", let window else { return "不可用（\(quotaReasons[reason] ?? "原因未知")）" }
        let reset: String
        if let date = IgngFormatters.parseDate(window.resetAt) {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US_POSIX")
            formatter.timeZone = TimeZone(identifier: "Asia/Shanghai")
            formatter.dateFormat = "MM-dd HH:mm"
            reset = formatter.string(from: date)
        } else {
            reset = window.resetText.isEmpty ? "未知" : window.resetText
        }
        let percent = window.remainingPercent.formatted(.number.precision(.fractionLength(0...2)))
        return "剩余 \(percent)%（重置 \(reset)）"
    }
}
