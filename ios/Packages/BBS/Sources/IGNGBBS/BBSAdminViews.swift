#if os(iOS)
import IGNGCore
import SwiftUI

private enum AdminTab: String, CaseIterable {
    case posts = "帖子治理"
    case reviews = "人工审核"
    case reports = "举报队列"
    case risk = "双域风控"
    case users = "用户检索"
    case collections = "专栏与系列"

    var searchable: Bool { self == .posts || self == .users || self == .collections }
}

private struct AdminPage: Equatable {
    var tab: AdminTab = .reviews
    var query: String?
    var page = 1
}

private enum AdminResult {
    case posts(BBSPaginatedResponseDTO<BBSPostSummaryDTO>)
    case queue(BBSPaginatedResponseDTO<BBSAdminReviewItemDTO>, reports: Bool)
    case risk([BBSAdminRiskEntryDTO])
    case users(BBSPaginatedResponseDTO<BBSAdminUserDTO>)
    case collections(BBSPaginatedResponseDTO<BBSColumnSummaryDTO>, BBSPaginatedResponseDTO<BBSSeriesSummaryDTO>)

    var hasMore: Bool {
        switch self {
        case .posts(let posts): posts.pagination.hasMore
        case .queue(let items, _): items.pagination.hasMore
        case .risk: false
        case .users(let users): users.pagination.hasMore
        case .collections(let columns, let series): columns.pagination.hasMore || series.pagination.hasMore
        }
    }
}

private struct AdminConfirmation {
    let title: String
    let asksReason: Bool
    let perform: @MainActor (String?) async throws -> Void
}

struct BBSAdminConsoleView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var page = AdminPage()
    @State private var search = ""
    @State private var result: AdminResult?
    @State private var loadedPage: AdminPage?
    @State private var requestID = UUID()
    @State private var errorMessage: String?
    @State private var busy = false
    @State private var confirmation: AdminConfirmation?
    @State private var reason = ""
    @State private var showRisk = false
    @State private var riskUser = ""

    private var access: BBSAdminAccessDTO { bbs.bootstrap?.viewer.admin ?? BBSAdminAccessDTO() }
    private var authorized: Bool { bbs.isAdmin && (page.tab != .users || access.canManageUsers) }

    var body: some View {
        BentoListPage("", onRefresh: { await load() }) {
            if bbs.isAdmin {
                controls
            } else {
                BentoErrorState(message: "当前账户无 BBS 管理权限") {
                    Task { await bbs.loadBootstrap(force: true) }
                }
            }
        } content: {
            if authorized {
                if loadedPage == page, let result {
                    rows(result)
                    pagination(result)
                } else if let errorMessage {
                    BentoErrorState(message: errorMessage) { Task { await load() } }
                } else {
                    ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
                }
            }
        }
        .disabled(busy)
        .navigationTitle("BBS 社区治理控制台")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: page) { await load() }
        .onChange(of: access) { _, _ in
            result = nil
            confirmation = nil
            showRisk = false
            if !authorized { page = AdminPage() }
            if bbs.isAdmin { Task { await load() } }
        }
        .alert(confirmation?.title ?? "", isPresented: Binding(
            get: { confirmation != nil },
            set: { if !$0 { confirmation = nil } }
        ), presenting: confirmation) { item in
            if item.asksReason {
                TextField("处置原因（将反馈给作者）", text: $reason)
            }
            Button("取消", role: .cancel) {}
            Button("确认", role: .destructive) {
                let text = reason.trimmingCharacters(in: .whitespacesAndNewlines)
                submit { try await item.perform(text.isEmpty ? nil : text) }
            }
        }
        .sheet(isPresented: $showRisk) {
            BBSRiskForm(user: riskUser) { request in
                submit { try await bbs.admin.manageRisk(request) }
            }
        }
    }

    private var controls: some View {
        VStack(alignment: .leading, spacing: BentoSpacing.small) {
            if !access.groups.isEmpty {
                Text(access.groups.joined(separator: " · ")).bentoType(.meta)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: BentoSpacing.small) {
                    ForEach(AdminTab.allCases.filter { $0 != .users || access.canManageUsers }, id: \.self) { tab in
                        BBSFilterChip(title: tab.rawValue, selected: page.tab == tab) {
                            page = AdminPage(tab: tab, query: page.query)
                        }
                    }
                }
            }
            if page.tab.searchable {
                HStack {
                    TextField("搜索关键词或编号", text: $search)
                        .textFieldStyle(.roundedBorder)
                        .submitLabel(.search)
                        .onSubmit(searchNow)
                    Button("查询", action: searchNow).buttonStyle(BentoSecondaryButtonStyle(compact: true))
                }
            }
        }
    }

    private func searchNow() {
        let term = search.trimmingCharacters(in: .whitespacesAndNewlines)
        let next = AdminPage(tab: page.tab, query: term.isEmpty ? nil : term)
        if next == page { Task { await load() } } else { page = next }
    }

    @ViewBuilder private func rows(_ result: AdminResult) -> some View {
        switch result {
        case .posts(let posts):
            if posts.data.isEmpty { empty("无匹配文章") }
            ForEach(posts.data) { post in postCard(post) }
        case .queue(let items, let reports):
            if items.data.isEmpty { empty(reports ? "举报队列为空" : "审核队列已清空") }
            ForEach(items.data) { item in reviewCard(item, report: reports) }
        case .risk(let entries):
            Button("手动设置用户风控") { presentRisk("") }.buttonStyle(BentoButtonStyle())
            if entries.isEmpty { empty("当前无活跃风控记录") }
            ForEach(entries) { entry in riskCard(entry) }
        case .users(let users):
            if users.data.isEmpty { empty("未检索到用户") }
            ForEach(users.data) { user in userCard(user) }
        case .collections(let columns, let series):
            Text("专栏列表（\(columns.pagination.total)）").bentoType(.sectionLabel)
            ForEach(columns.data) { column in columnCard(column) }
            Text("系列列表（\(series.pagination.total)）").bentoType(.sectionLabel)
            ForEach(series.data) { series in
                BentoCard {
                    Text(series.name).bentoType(.cardTitle)
                    Text("\(series.postCount) 篇 · 作者 \(series.creator?.displayName ?? "—")").bentoType(.meta)
                    Button("删除", role: .destructive) {
                        confirm("删除系列「\(series.name)」？") { _ in try await bbs.admin.deleteSeries(series.id) }
                    }
                }
            }
        }
    }

    private func empty(_ title: String) -> some View {
        BentoEmptyState(symbol: "tray", title: title, message: "下拉刷新可获取最新结果。")
    }

    private func postCard(_ post: BBSPostSummaryDTO) -> some View {
        BentoCard {
            Text("\(post.title)（\(post.id)）").bentoType(.cardTitle)
            Text("作者 \(post.author?.displayName ?? "—") · \(restrictionLabel(post.banStatus))").bentoType(.meta)
            HStack {
                NavigationLink("查看") { BBSPostDetailView(postId: post.id) }
                Spacer()
                Menu("治理操作") {
                    ForEach([0, 1, 4, 2], id: \.self) { status in
                        Button(restrictionLabel(status)) {
                            confirm("\(post.title) · \(restrictionLabel(status))？") { _ in
                                try await bbs.admin.updatePost(post.id, banStatus: status)
                            }
                        }
                    }
                    Button("软删除", role: .destructive) {
                        confirm("软删除「\(post.title)」？") { _ in try await bbs.admin.deletePost(post.id) }
                    }
                }
            }
        }
    }

    private func restrictionLabel(_ status: Int) -> String {
        switch status {
        case 0: "正常"
        case 1: "仅作者可见"
        case 4: "受限提示"
        case 2: "禁止查看"
        default: "状态 \(status)"
        }
    }

    private func reviewCard(_ item: BBSAdminReviewItemDTO, report: Bool) -> some View {
        BentoCard {
            HStack {
                Text("\(item.targetType) · \(item.targetId)").bentoType(.bodyMedium)
                Spacer()
                BBSBadge(text: report ? (item.reasonCode ?? "举报") : "优先级 \(item.priority)", tone: report ? .danger : .warning)
            }
            if let title = item.titleSnapshot { Text(title).bentoType(.cardTitle) }
            if let snapshot = item.contentSnapshot { Text(snapshot).bentoType(.caption).lineLimit(4) }
            if let reason = item.reason { Text(reason).bentoType(.meta).foregroundStyle(palette.textMuted.color) }
            HStack {
                Button(report ? "驳回举报" : "通过") {
                    submit {
                        if report { _ = try await bbs.admin.decideReport(item.id, action: "dismiss") }
                        else { _ = try await bbs.admin.decideReview(item.id, decision: "approve") }
                    }
                }.buttonStyle(BentoSecondaryButtonStyle(compact: true))
                Button(report ? "举报成立" : "驳回", role: .destructive) {
                    confirm(report ? "确认举报成立并处置" : "驳回该审核任务", asksReason: true) { reason in
                        if report { _ = try await bbs.admin.decideReport(item.id, action: "uphold", reason: reason) }
                        else { _ = try await bbs.admin.decideReview(item.id, decision: "reject", reason: reason) }
                    }
                }
            }
        }
    }

    private func userCard(_ user: BBSAdminUserDTO) -> some View {
        BentoCard {
            HStack {
                NavigationLink("\(user.displayName) (@\(user.username))") {
                    BBSUserProfileView(userIdOrUsername: user.id)
                }
                Spacer()
                BBSBadge(text: user.status, tone: user.status == "normal" ? .success : .danger)
            }
            Text("\(user.id) · \(user.postCount) 篇文章 · \(user.commentCount) 条评论").bentoType(.meta)
            Button("设置风控") { presentRisk(user.id) }
        }
    }

    private func riskCard(_ entry: BBSAdminRiskEntryDTO) -> some View {
        BentoCard {
            Text("\(entry.user.displayName) (\(entry.user.id))").bentoType(.cardTitle)
            Text("\(entry.scope) · \(entry.triggerKind) · 截止 \(entry.activeUntil ?? "—")").bentoType(.meta)
            if let reason = entry.reason { Text(reason).bentoType(.caption) }
            Button("解除") {
                confirm("解除 \(entry.user.displayName) 的 \(entry.scope) 风控？") { _ in
                    try await bbs.admin.manageRisk(.init(userId: entry.user.id, scope: entry.scope, action: "clear"))
                }
            }
        }
    }

    private func columnCard(_ column: BBSColumnSummaryDTO) -> some View {
        BentoCard {
            Text("\(column.name) (/\(column.slug))").bentoType(.cardTitle)
            Text("\(column.postCount) 篇 · \(column.memberCount) 成员 · \(BBSFormatters.joinModeLabel(column.joinMode))").bentoType(.meta)
            HStack {
                Button("恢复简介状态") {
                    confirm("恢复「\(column.name)」的简介状态？") { _ in
                        try await bbs.admin.updateColumn(column.id, patch: .restoreBio)
                    }
                }
                Spacer()
                Button("设为仅受邀") {
                    confirm("将「\(column.name)」设为仅受邀？") { _ in
                        try await bbs.admin.updateColumn(column.id, patch: .inviteOnly)
                    }
                }
            }
        }
    }

    @ViewBuilder private func pagination(_ result: AdminResult) -> some View {
        if page.page > 1 || result.hasMore {
            HStack {
                Button("上一页") { page.page -= 1 }.disabled(page.page == 1)
                Spacer()
                Text("第 \(page.page) 页").bentoType(.caption)
                Spacer()
                Button("下一页") { page.page += 1 }.disabled(!result.hasMore)
            }
        }
    }

    private func presentRisk(_ user: String) {
        riskUser = user
        showRisk = true
    }

    private func confirm(_ title: String, asksReason: Bool = false, perform: @escaping @MainActor (String?) async throws -> Void) {
        reason = ""
        confirmation = AdminConfirmation(title: title, asksReason: asksReason, perform: perform)
    }

    private func submit(_ operation: @escaping @MainActor () async throws -> Void) {
        guard authorized, !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                try await operation()
                bbs.showToast("已处理", kind: .success)
                result = nil
                await load()
            } catch { bbs.showError(error) }
        }
    }

    private func load() async {
        guard authorized else { return }
        let request = UUID()
        requestID = request
        let target = page
        errorMessage = nil
        do {
            let response: AdminResult
            let admin = bbs.admin
            switch target.tab {
            case .reviews: response = .queue(try await admin.listReviews(page: target.page), reports: false)
            case .reports: response = .queue(try await admin.listReports(page: target.page), reports: true)
            case .risk: response = .risk(try await admin.listRisk().data)
            case .posts: response = .posts(try await admin.listPosts(query: target.query, page: target.page))
            case .users: response = .users(try await admin.listUsers(query: target.query, page: target.page))
            case .collections:
                async let columns = admin.listColumns(query: target.query, page: target.page)
                async let series = admin.listSeries(query: target.query, page: target.page)
                response = try await .collections(columns, series)
            }
            guard !Task.isCancelled, requestID == request, target == page, authorized else { return }
            loadedPage = target
            result = response
        } catch {
            guard !Task.isCancelled, requestID == request, target == page else { return }
            result = nil
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

private struct BBSRiskForm: View {
    @Environment(\.dismiss) private var dismiss
    @State var user: String
    @State private var scope = "article"
    @State private var days = 30
    @State private var reason = ""
    let submit: (BBSAdminManageRiskRequest) -> Void

    var body: some View {
        NavigationStack {
            Form {
                TextField("目标账户编号（如 usr_12）", text: $user)
                    .autocorrectionDisabled().textInputAutocapitalization(.never)
                Picker("风控范围", selection: $scope) {
                    Text("文章域").tag("article")
                    Text("评论域").tag("comment")
                }.pickerStyle(.segmented)
                Stepper("持续 \(days) 天", value: $days, in: 1...365)
                TextField("原因说明", text: $reason, axis: .vertical)
            }
            .navigationTitle("手动设置用户风控")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("确认设置") {
                        let text = reason.trimmingCharacters(in: .whitespacesAndNewlines)
                        submit(.init(userId: user.trimmingCharacters(in: .whitespacesAndNewlines),
                                     scope: scope, action: "set", days: days, reason: text.isEmpty ? nil : text))
                        dismiss()
                    }.disabled(user.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
}
#endif
