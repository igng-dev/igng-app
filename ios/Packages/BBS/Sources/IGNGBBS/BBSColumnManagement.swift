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

struct BBSSeriesDetail: Decodable, Sendable {
    struct Entry: Decodable, Sendable {
        let post: BBSPostSummaryDTO
        let order: Int
    }
    let posts: [Entry]
    var chapters: [BBSPostSummaryDTO] { posts.sorted { $0.order < $1.order }.map(\.post) }
}

struct BBSSeriesOrder: Encodable, Sendable {
    let postIDs: [String]
    enum CodingKeys: String, CodingKey { case postIDs = "post_ids" }

    // PATCH replaces the entire membership. Never send a partial or duplicated list.
    init?(original: [String], reordered: [String]) {
        guard !original.isEmpty, original.count <= 200, !original.contains(""),
              Set(original).count == original.count, reordered.count == original.count,
              Set(original) == Set(reordered) else { return nil }
        postIDs = reordered
    }
}

struct BBSCollaboratorPermission: Encodable, Sendable {
    let permission: String
}

extension BBSCreatorRepository {
    func changePermission(_ permission: String, on postID: String, collaboratorID: String) async throws {
        let _: BBSPostCollaboratorDTO = try await http.patch(
            "/bbs/creator/posts/\(postID)/collaborators/\(collaboratorID)",
            body: BBSCollaboratorPermission(permission: permission)
        )
        await swrCache.markStale(tags: BBSCacheTags.creator)
        await swrCache.markKeyStale(BBSCacheKeys.postDetail(postID))
    }

    func appeals(page: Int) async throws -> BBSPaginatedResponseDTO<BBSAppealDTO> {
        try await http.get("/bbs/appeals", query: ["page": String(page), "page_size": "25"], requireAuth: true)
    }

    func updateColumn(_ id: String, settings: BBSCreateCreatorColumnRequest) async throws -> BBSManagedColumn {
        let response: BBSManagedColumn = try await http.patch("/bbs/creator/columns/\(id)", body: settings)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.columns)
        return response
    }

    func seriesDetail(_ id: String) async throws -> BBSSeriesDetail {
        try await http.get("/bbs/creator/series/\(id)", requireAuth: true)
    }

    func reorderSeries(_ id: String, order: BBSSeriesOrder) async throws -> BBSSeriesDetail {
        let response: BBSSeriesDetail = try await http.patch("/bbs/creator/series/\(id)", body: order)
        await swrCache.markStale(tags: BBSCacheTags.creator, BBSCacheTags.postLists)
        return response
    }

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

struct BBSSeriesManager: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    let series: BBSSeriesSummaryDTO
    @State private var chapters: [BBSPostSummaryDTO] = []
    @State private var original: [String] = []
    @State private var busy = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            BentoListPage(series.name) {
                if let failure {
                    BentoErrorState(message: failure) { Task { await load() } }
                } else if busy {
                    ProgressView()
                } else if chapters.isEmpty {
                    Text("当前系列还没有章节").bentoType(.caption)
                }
            } content: {
                ForEach(Array(chapters.enumerated()), id: \.offset) { index, post in
                    BentoCard {
                        HStack {
                            Text("\(index + 1). \(post.title)")
                            Spacer()
                            Button("上移") { chapters.swapAt(index, index - 1) }.disabled(index == 0)
                            Button("下移") { chapters.swapAt(index, index + 1) }.disabled(index + 1 == chapters.count)
                        }
                    }
                }
            }
            .navigationTitle("系列管理")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存排序") { Task { await save() } }
                        .disabled(original == chapters.map(\.id) || busy)
                }
            }
            .disabled(busy)
            .interactiveDismissDisabled(busy)
            .task { await load() }
        }
    }

    private func load() async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            chapters = try await bbs.creator.seriesDetail(series.id).chapters
            original = chapters.map(\.id)
            failure = nil
        } catch { failure = BBSErrorMapper.friendlyMessage(for: error) }
    }

    private func save() async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let current = try await bbs.creator.seriesDetail(series.id).chapters
            guard current.map(\.id) == original,
                  let order = BBSSeriesOrder(original: original, reordered: chapters.map(\.id)) else {
                failure = "系列内容已变化或章节列表不完整，请重新加载。"
                return
            }
            let saved = try await bbs.creator.reorderSeries(series.id, order: order)
            guard saved.chapters.map(\.id) == order.postIDs else {
                failure = "服务器返回的章节顺序与提交内容不同，请刷新确认。"
                return
            }
            dismiss()
        } catch { failure = BBSErrorMapper.friendlyMessage(for: error) }
    }
}

struct BBSColumnApprovals: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    let column: BBSColumnSummaryDTO
    @State private var name = ""
    @State private var slug = ""
    @State private var bio = ""
    @State private var mode = "open"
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
                    if column.myRole == "creator" {
                        BentoCard {
                            Text("专栏设置").bentoType(.cardTitle)
                            TextField("名称", text: $name)
                            TextField("英文短链", text: $slug).textInputAutocapitalization(.never).autocorrectionDisabled()
                            TextField("简介", text: $bio, axis: .vertical).lineLimit(2...5)
                            Picker("加入方式", selection: $mode) {
                                Text("开放加入").tag("open")
                                Text("审核加入").tag("review")
                                Text("仅限邀请").tag("invite_only")
                            }
                            Button("保存设置") { Task { await saveSettings() } }
                                .buttonStyle(BentoButtonStyle())
                                .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                                          slug.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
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
            .task {
                name = column.name
                slug = column.slug
                bio = column.rawDescription ?? column.description ?? ""
                mode = column.joinMode
                await load()
            }
        }
    }

    private func saveSettings() async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let settings = BBSCreateCreatorColumnRequest(
                name: name.trimmingCharacters(in: .whitespacesAndNewlines),
                slug: slug.trimmingCharacters(in: .whitespacesAndNewlines),
                description: bio, joinMode: mode
            )
            detail = try await bbs.creator.updateColumn(column.id, settings: settings)
            dismiss()
        } catch { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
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
