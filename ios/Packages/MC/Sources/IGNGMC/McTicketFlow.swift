import Foundation

public enum McTicketContext: String, Hashable, Sendable {
    case personal, hall, admin

    var canRespond: Bool { self != .hall }
    var supportsAttachments: Bool { self == .personal }
}

struct McTicketOperations: Sendable {
    enum ActionError: Error { case readOnly, unsupportedAttachments }

    let id: Int
    let context: McTicketContext
    let explore: McExploreRepository
    let personal: McTicketRepository
    let admin: McAdminRepository

    func detail() async throws -> McTicketDetailDTO {
        switch context {
        case .hall: try await explore.fetchPublicTicketDetail(id: id)
        case .personal: try await personal.fetchDetail(id: id)
        case .admin: try await admin.fetchAdminTicketDetail(id: id)
        }
    }

    func reply(_ content: String, attachments: [String]) async throws {
        switch context {
        case .hall: throw ActionError.readOnly
        case .personal: try await personal.reply(id: id, content: content, attachmentMediaIDs: attachments)
        case .admin:
            guard attachments.isEmpty else { throw ActionError.unsupportedAttachments }
            try await admin.replyAdminTicket(id: id, content: content)
        }
    }

    func setClosed(_ closed: Bool) async throws -> McTicketDetailDTO {
        switch (context, closed) {
        case (.hall, _): throw ActionError.readOnly
        case (.personal, true): try await personal.close(id: id)
        case (.personal, false): try await personal.reopen(id: id)
        case (.admin, true): try await admin.closeAdminTicket(id: id)
        case (.admin, false): try await admin.reopenAdminTicket(id: id)
        }
    }
}

// One outstanding picker selection. Both failure and cancellation must be resolved
// explicitly before the form can submit the completed attachment IDs.
struct McTicketUpload<Item> {
    private(set) var item: Item?
    private(set) var attempt: UUID?
    private(set) var error: String?
    var canSubmit: Bool { item == nil }

    mutating func select(_ item: Item) {
        self.item = item
        attempt = UUID()
        error = nil
    }

    mutating func fail(_ id: UUID, message: String) {
        guard id == attempt else { return }
        attempt = nil
        error = message
    }

    mutating func finish(_ id: UUID) -> Bool {
        guard id == attempt else { return false }
        self = Self()
        return true
    }
}
