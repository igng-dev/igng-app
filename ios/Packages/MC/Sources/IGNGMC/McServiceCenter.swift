import Foundation
import IGNGCore
import Observation

enum McCapability: String, Sendable {
    case adminConsole = "canAccessAdminConsole"
    case tickets = "canAccessTickets"
    case discipline = "canAccessDiscipline"
    case handleCases = "canManageDiscipline"
    case rules = "canManageDisciplineRules"
    case approve = "canApproveHighRiskVerdict"
    case players = "canAccessPlayers"
    case punishments = "canAccessPunishments"
    case historian = "canAccessHistorian"
    case health = "canAccessHealth"
    case ops = "canAccessOps"
    case lands = "canAccessLands"
    case stats = "canAccessStats"
    case permissions = "canViewLuckPerms"
    case editPermissions = "canEditLuckPerms"
    case wiki = "canManageMcWiki"
    case perfect = "canViewPerfect"
    case aiRelay = "canUseAiRelay"
}

extension McBootstrapViewerDTO {
    func allows(_ capability: McCapability) -> Bool {
        guard authenticated else { return false }
        if let capabilities { return capabilities[capability.rawValue] == true }
        // Older gateways advertise a primary role only. Never infer case mutation privileges.
        switch capability {
        case .adminConsole, .tickets, .players, .punishments, .historian, .health:
            return isMcAdmin || resolvedAdminRole != nil
        case .ops: return isElevatedAdmin || resolvedAdminRole?.isElevated == true
        default: return false
        }
    }

    var roleNames: String {
        let labels = adminRoles.compactMap(McAdminRole.fromWire).map(\.label)
        return labels.isEmpty ? resolvedAdminRole?.label ?? "管理人员" : labels.joined(separator: " · ")
    }
}

@Observable @MainActor
final class McMutationLog {
    var tickets = UUID()
    var discipline = UUID()
}

public struct McTrafficBucket: Codable, Equatable, Sendable {
    let bucket_at: String?
    let total_bytes: Int64
}

extension String {
    var mcTrimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var mcNonempty: String? { mcTrimmed.isEmpty ? nil : mcTrimmed }
}

public struct McTicketQuery: Hashable, Sendable {
    enum Scope: String, Sendable {
        case personal = "我的相关", eligible = "可参与", management = "管理队列", hall = "公开工单"
        var context: McTicketContext {
            switch self {
            case .personal, .eligible: .personal
            case .management: .admin
            case .hall: .hall
            }
        }
        var path: String {
            switch context {
            case .personal: "/tickets"
            case .hall: "/mc/hall/tickets"
            case .admin: "/mc/admin/tickets"
            }
        }
    }

    var scope: Scope = .personal
    var status = ""
    var relation = ""
    var search = ""
    var type = ""
    var server = ""
    var from = ""
    var to = ""
    var sort = ""
    var creator = ""
    var player = ""
    var creatorID = ""

    func params(page: Int) -> [String: String?] {
        var query: [String: String?] = [
            "page": String(max(1, page)), "page_size": "25", "q": search.mcNonempty
        ]
        if scope == .hall {
            query["include_closed"] = String(status != "open")
            return query
        }
        if scope == .management {
            query["include_closed"] = String(status != "open" && status != "pending")
            if status == "pending" { query["pending_reply"] = "true" }
            query["creator"] = creator.mcNonempty
            query["player"] = player.mcNonempty
            query["creator_id"] = creatorID.mcNonempty
        } else {
            query["relation"] = scope == .eligible ? "eligible" : relation.mcNonempty
        }
        query["ticket_status"] = status == "pending" ? "open" : status.mcNonempty
        query["server_id"] = server.mcNonempty
        query["ticket_type"] = type.mcNonempty
        query["created_from"] = from.mcNonempty
        query["created_to"] = to.mcNonempty
        query["sort"] = sort.mcNonempty
        return query
    }
}

struct McTicketPages {
    private(set) var rows: [McTicketSummaryDTO] = []
    private(set) var total = 0
    private(set) var page = 0
    private(set) var hasMore = true

    mutating func append(_ result: McTicketListResponse) {
        let meta = result.pagination
        var ids = Set(rows.map(\.v1ID))
        rows += result.data.filter { ids.insert($0.v1ID).inserted }
        total = max(meta.total, rows.count)
        hasMore = meta.page > page && !result.data.isEmpty && meta.page < meta.totalPages
        page = meta.page
    }
}

struct McTicketPlayerRank: Codable, Sendable {
    let name: String
    let ticket_count: Int
    let user_id: String?
    let mc_username: String?
}

struct McTicketRevisions: Decodable, Sendable {
    struct Revision: Decodable, Identifiable, Sendable {
        let id: Int
        let previous_content: String
        let created_at: String
    }
    let revisions: [Revision]
    let next_before: Int?
}

extension McTicketRepository {
    func page(_ query: McTicketQuery, page: Int) async throws -> McTicketListResponse {
        try await http.get(query.scope.path, query: query.params(page: page), requireAuth: query.scope != .hall)
    }

    func ranks(mode: String, page: Int) async throws -> CorePaginatedResponseDTO<McTicketPlayerRank> {
        try await http.get("/mc/admin/tickets/players", query: [
            "mode": mode, "page": String(page), "page_size": "25"
        ], requireAuth: true)
    }
}

extension McTicketOperations {
    private var path: String {
        let base = context == .admin ? "/mc/admin/tickets" : "/tickets"
        return "\(base)/\(V1ID.format(prefix: "tk", id: id))"
    }

    func update(etag: String, changes: McUpdateTicketPayload) async throws -> McTicketDetailDTO {
        guard context.canRespond else { throw ActionError.readOnly }
        let value: McTicketDetailDTO = try await personal.http.patch(path, body: changes, ifMatch: etag)
        await personal.swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
        return value
    }

    func history(page: Int) async throws -> CorePaginatedResponseDTO<McTicketMessageDTO> {
        guard context.canRespond else { throw ActionError.readOnly }
        return try await personal.http.get("\(path)/messages", query: [
            "page": String(page), "page_size": "50"
        ], requireAuth: true)
    }

    private func messagePath(_ message: McTicketMessageDTO) throws -> String {
        guard context.canRespond, let number = V1ID.parseNumeric(message.id) else { throw ActionError.readOnly }
        return "/tickets/tk_\(id)/messages/msg_\(number)"
    }

    func edit(_ message: McTicketMessageDTO, text: String) async throws {
        struct Edit: Encodable { let content: String; let edit_count: Int }
        try await personal.http.postNoContent("\(try messagePath(message))/edit",
            body: Edit(content: text, edit_count: message.editCount ?? 0))
        await personal.swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
    }

    func revisions(_ message: McTicketMessageDTO, before: Int?) async throws -> McTicketRevisions {
        try await personal.http.get("\(try messagePath(message))/revisions", query: [
            "before": before.map(String.init)
        ], requireAuth: true)
    }
}
