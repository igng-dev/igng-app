import Foundation

public struct ApiErrorDetailDTO: Codable, Equatable, Sendable {
    public let field: String?
    public let issue: String?
    public let expected: String?

    public init(field: String? = nil, issue: String? = nil, expected: String? = nil) {
        self.field = field
        self.issue = issue
        self.expected = expected
    }
}

public struct ApiErrorBodyDTO: Codable, Equatable, Sendable {
    public let code: String
    public let message: String
    public let details: [ApiErrorDetailDTO]

    public init(
        code: String = "server.internal_error",
        message: String = "",
        details: [ApiErrorDetailDTO] = []
    ) {
        self.code = code
        self.message = message
        self.details = details
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? "server.internal_error"
        message = try c.decodeIfPresent(String.self, forKey: .message) ?? ""
        details = try c.decodeIfPresent([ApiErrorDetailDTO].self, forKey: .details) ?? []
    }
}

public struct ApiErrorEnvelopeDTO: Codable, Equatable, Sendable {
    public let error: ApiErrorBodyDTO
    public let requestID: String?
    public let timestamp: String?

    enum CodingKeys: String, CodingKey {
        case error
        case requestID = "request_id"
        case timestamp
    }

    public init(
        error: ApiErrorBodyDTO = ApiErrorBodyDTO(),
        requestID: String? = nil,
        timestamp: String? = nil
    ) {
        self.error = error
        self.requestID = requestID
        self.timestamp = timestamp
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        error = try c.decodeIfPresent(ApiErrorBodyDTO.self, forKey: .error) ?? ApiErrorBodyDTO()
        requestID = try c.decodeIfPresent(String.self, forKey: .requestID)
        timestamp = try c.decodeIfPresent(String.self, forKey: .timestamp)
    }
}

/// Unified Client API v1 error matching Android `ApiException`.
/// Distinguishes OAuth session failures (`isSessionAuthFailure`) from business-level HTTP 401
/// responses (such as `auth.credential_invalid` or domain credential checks).
public struct ApiError: Error, LocalizedError, Equatable, Sendable {
    public let statusCode: Int
    public let errorCode: String?
    public let serverMessage: String
    public let requestID: String?
    public let retryAfterSeconds: Int64?
    public let message: String

    public init(
        statusCode: Int,
        errorCode: String? = nil,
        serverMessage: String = "",
        requestID: String? = nil,
        retryAfterSeconds: Int64? = nil,
        mappedMessage: String? = nil
    ) {
        self.statusCode = statusCode
        self.errorCode = errorCode
        self.serverMessage = serverMessage
        self.requestID = requestID
        self.retryAfterSeconds = retryAfterSeconds
        if let mappedMessage, !mappedMessage.isEmpty {
            self.message = mappedMessage
        } else {
            self.message = Self.friendlyMessage(status: statusCode, code: errorCode ?? "", serverMessage: serverMessage)
        }
    }

    public var errorDescription: String? { message }
    public var isUnauthorized: Bool { statusCode == 401 }

    public var isSessionAuthFailure: Bool {
        guard statusCode == 401 else { return false }
        guard let code = errorCode?.trimmingCharacters(in: .whitespacesAndNewlines), !code.isEmpty else {
            return true
        }
        let lower = code.lowercased()
        return lower.hasPrefix("auth.") && lower != "auth.credential_invalid"
    }

    public var isForbidden: Bool { statusCode == 403 }
    public var isNotFound: Bool { statusCode == 404 }
    public var isConflict: Bool { statusCode == 409 }
    public var isRateLimited: Bool {
        statusCode == 429 ||
            errorCode == "rate_limit.exceeded" ||
            (errorCode?.lowercased().hasSuffix(".daily_limit_exceeded") == true)
    }
    public var isOffline: Bool { errorCode == "network.offline" }
    public var isTimeout: Bool { errorCode == "network.timeout" }
    public var isSessionChanged: Bool { errorCode == "client.session_changed" }
    public var isNetworkOrServer: Bool { statusCode == 0 || statusCode >= 500 }
    public var isServerTransient: Bool { (502...504).contains(statusCode) }
    public var isAuthDependencyUnavailable: Bool {
        statusCode == 503 && errorCode == "server.dependency_unavailable"
    }

    public static func friendlyMessage(status: Int, code: String, serverMessage: String) -> String {
        switch code {
        case "auth.token_missing", "auth.token_expired", "auth.token_invalid", "auth.session_revoked":
            return "登录状态已失效，请重新登录"
        case "auth.insufficient_scope", "auth.insufficient_role":
            return serverMessage.isEmpty ? "当前账户没有执行该操作的权限" : serverMessage
        case "rate_limit.exceeded":
            return "请求过于频繁，请稍后再试"
        case "media.too_large":
            return "图片体积超出上限，请压缩后再上传"
        case "media.invalid_format":
            return "不支持的图片格式，请换一张再试"
        case "media.quota_exceeded":
            return "云端媒体空间已满，请先清理无用图片"
        case "network.offline":
            return "网络连接失败，请检查网络后重试"
        case "network.timeout":
            return "请求超时，请稍后重试"
        case "client.session_changed":
            return "当前账号已切换，请重新操作"
        default:
            if !serverMessage.isEmpty { return serverMessage }
            if status == 0 { return "网络连接异常，请稍后重试" }
            if status >= 500 { return "服务暂时不可用，请稍后重试" }
            return "操作未能完成，请稍后重试"
        }
    }
}

public enum ConditionalJSONResponse<T: Sendable>: Sendable {
    case modified(T, etag: String?)
    case notModified(etag: String?)
}

public enum IgngJSON {
    public static func makeDecoder() -> JSONDecoder {
        JSONDecoder()
    }

    public static func makeEncoder() -> JSONEncoder {
        JSONEncoder()
    }
}
