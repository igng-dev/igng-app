import Foundation
import IGNGCore

struct BBSColumnEvent: Codable, Sendable, Identifiable {
    let id: String
    let type: String
    let canRespond: Bool
    let column: BBSColumnBriefDTO?
    let initiator: BBSUserBriefDTO?
    let message: String?
    enum CodingKeys: String, CodingKey {
        case id, type, column, initiator, message
        case canRespond = "can_respond"
    }
}

struct BBSManagedColumn: Decodable, Sendable {
    struct Subscription: Decodable, Identifiable, Sendable {
        let id: String
        let status: String
        let user: BBSUserBriefDTO
        let verification: String?
        enum CodingKeys: String, CodingKey {
            case id, status, user
            case verification = "verification_text"
        }
    }

    struct Block: Decodable, Identifiable, Sendable {
        var id: String { user.id }
        let user: BBSUserBriefDTO
        let reason: String?
    }

    let members: [BBSUserBriefDTO]
    let managers: [BBSUserBriefDTO]
    let subscriptions: [Subscription]
    let blacklist: [Block]
    var pending: [Subscription] { subscriptions.filter { $0.status == "pending" } }
}

struct BBSColumnAction: Encodable, Sendable {
    let action: String
    var targetUserID: String?
    var subscriptionID: String?
    var approved: Bool?
    enum CodingKeys: String, CodingKey {
        case action, approved
        case targetUserID = "target_user_id"
        case subscriptionID = "subscription_id"
    }
}

extension BBSCreatorRepository {
    func columnEvents() async throws -> [BBSColumnEvent] {
        let response: BBSListWrapperDTO<BBSColumnEvent> = try await http.get("/bbs/creator/column-events", requireAuth: true)
        return response.data.filter(\.canRespond)
    }

    func respond(to event: BBSColumnEvent, accept: Bool) async throws {
        let _: BBSRespondActionResultDTO = try await http.post(
            "/bbs/creator/column-events/\(event.id)/respond",
            body: BBSRespondInviteRequest(action: accept ? "accept" : "reject")
        )
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.columns)
    }

    func managedColumn(_ id: String) async throws -> BBSManagedColumn {
        try await http.get("/bbs/creator/columns/\(id)", requireAuth: true)
    }

    func manageColumn(_ id: String, action: BBSColumnAction) async throws {
        let _: BBSRespondActionResultDTO = try await http.post("/bbs/creator/columns/\(id)/actions", body: action)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.columns)
    }
}

#if os(iOS)
import SwiftUI

struct BBSColumnApprovals: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    let column: BBSColumnSummaryDTO
    @State private var detail: BBSManagedColumn?
    @State private var errorMessage: String?
    @State private var busy = false

    var body: some View {
        NavigationStack {
            BentoListPage(column.name, onRefresh: { await load() }) {
                if let errorMessage {
                    BentoErrorState(message: errorMessage) { Task { await load() } }
                } else if detail == nil {
                    BentoSkeletonCard(lines: 3)
                }
            } content: {
                if let detail {
                    Text("成员 \(detail.members.count) 人 · 管理员 \(detail.managers.count) 人 · 订阅记录 \(detail.subscriptions.count) 条")
                        .bentoType(.caption)
                    if !detail.pending.isEmpty {
                        Text("待审订阅（\(detail.pending.count)）").bentoType(.sectionLabel)
                        ForEach(detail.pending) { row in
                            BentoCard {
                                Text(row.user.displayName).bentoType(.bodyMedium)
                                if let text = row.verification { Text(text).bentoType(.caption) }
                                HStack {
                                    Button("拒绝", role: .destructive) {
                                        run(.init(action: "review_subscription", subscriptionID: row.id, approved: false))
                                    }
                                    Spacer()
                                    Button("通过") {
                                        run(.init(action: "review_subscription", subscriptionID: row.id, approved: true))
                                    }
                                }
                            }
                        }
                    }
                    if !detail.blacklist.isEmpty {
                        Text("专栏黑名单（\(detail.blacklist.count)）").bentoType(.sectionLabel)
                        ForEach(detail.blacklist) { row in
                            BentoCard {
                                Text(row.user.displayName).bentoType(.bodyMedium)
                                if let reason = row.reason { Text(reason).bentoType(.caption) }
                                Button("移出黑名单") {
                                    run(.init(action: "unblacklist", targetUserID: row.user.id))
                                }
                            }
                        }
                    }
                    if detail.pending.isEmpty && detail.blacklist.isEmpty {
                        BentoEmptyState(symbol: "tray", title: "暂无待办审批", message: "当前没有待审批订阅或黑名单记录。")
                    }
                }
            }
            .disabled(busy)
            .interactiveDismissDisabled(busy)
            .navigationTitle("专栏管理")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("完成") { dismiss() }.disabled(busy) }
            .task { await load() }
        }
    }

    private func run(_ action: BBSColumnAction) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                try await bbs.creator.manageColumn(column.id, action: action)
                detail = nil
                await load()
            } catch { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
        }
    }

    private func load() async {
        errorMessage = nil
        do { detail = try await bbs.creator.managedColumn(column.id) }
        catch { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
    }
}
#endif
