#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSColumnsTab: View {
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    @Environment(\.bentoListWidth) private var listWidth
    @State private var selectedColumn: String?
    @State private var mineOnly = false
    @State private var searchText = ""
    @State private var submittedQuery = ""
    @State private var columns: [BBSColumnSummaryDTO] = []
    @State private var page = 1
    @State private var hasMore = false
    @State private var isLoading = false
    @State private var isLoadingMore = false
    @State private var errorMessage: String?
    @State private var didLoadInitial = false

    var body: some View {
        HStack(spacing: 0) {
            columnList.frame(width: listWidth)
            if listWidth != nil {
                palette.line.color.frame(width: BentoStroke.hairline)
                if let selectedColumn {
                    BBSColumnDetailView(columnIdOrSlug: selectedColumn).id(selectedColumn)
                } else {
                    BentoEmptyState(
                        symbol: "folder",
                        title: "选择一个专栏",
                        message: "在这里阅读详情，列表会保留当前位置。"
                    )
                    .padding(BentoSpacing.section)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(palette.canvas.color)
                }
            }
        }
    }

    private var columnList: some View {
        BentoListPage("专栏", onRefresh: { await load(reset: true) }) {
            HStack(spacing: BentoSpacing.small) {
                BBSFilterChip(title: "全部专栏", selected: !mineOnly) {
                    mineOnly = false
                }
                if session.isSignedIn {
                    BBSFilterChip(title: "我的专栏", selected: mineOnly) {
                        mineOnly = true
                    }
                }
            }

            HStack(spacing: BentoSpacing.small) {
                TextField("搜索专栏名称…", text: $searchText)
                    .textFieldStyle(.plain)
                    .submitLabel(.search)
                    .onSubmit {
                        submittedQuery = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
                        Task { await load(reset: true) }
                    }
                    .padding(.horizontal, BentoSpacing.gap)
                    .frame(minHeight: 40)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                            .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                    )
                if !searchText.isEmpty {
                    Button {
                        searchText = ""
                        submittedQuery = ""
                        Task { await load(reset: true) }
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundStyle(palette.textMuted.color)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("清空搜索")
                }
            }
        } content: {
            if isLoading && columns.isEmpty {
                ForEach(0..<4, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
            } else if let errorMessage, columns.isEmpty {
                BentoErrorState(message: errorMessage) {
                    Task { await load(reset: true) }
                }
            } else if columns.isEmpty {
                BentoEmptyState(
                    symbol: "newspaper",
                    title: mineOnly ? "还没有加入专栏" : "暂无专栏",
                    message: mineOnly ? "浏览全部专栏并加入感兴趣的专题。" : "稍后下拉刷新试试。",
                    actionTitle: mineOnly ? "查看全部专栏" : "刷新"
                ) {
                    if mineOnly {
                        mineOnly = false
                    } else {
                        Task { await load(reset: true) }
                    }
                }
            } else {
                ForEach(columns) { column in
                    let key = column.slug.isEmpty ? column.id : column.slug
                    Group {
                        if listWidth != nil {
                            Button { selectedColumn = key } label: {
                                BBSColumnCard(column: column)
                                    .overlay {
                                        if selectedColumn == key {
                                            RoundedRectangle(cornerRadius: BentoRadius.card)
                                                .strokeBorder(palette.accent.color, lineWidth: BentoStroke.focus)
                                        }
                                    }
                            }
                            .accessibilityAddTraits(selectedColumn == key ? .isSelected : [])
                        } else {
                            NavigationLink {
                                BBSColumnDetailView(columnIdOrSlug: key)
                            } label: {
                                BBSColumnCard(column: column)
                            }
                        }
                    }
                    .buttonStyle(BentoCardButtonStyle())
                    .onAppear {
                        if column.id == columns.last?.id && hasMore && !isLoadingMore {
                            Task { await load(reset: false) }
                        }
                    }
                }

                if isLoadingMore {
                    BentoPaginationFooter(.loading)
                } else if !hasMore {
                    BentoPaginationFooter(.end("已显示全部专栏"))
                }
            }
        }
        .task {
            if !didLoadInitial {
                didLoadInitial = true
                await load(reset: true)
            }
        }
        .onChange(of: mineOnly) { _, _ in
            Task { await load(reset: true) }
        }
    }

    private func load(reset: Bool) async {
        if reset {
            isLoading = true
            errorMessage = nil
            page = 1
        } else {
            guard !isLoadingMore && hasMore else { return }
            isLoadingMore = true
        }
        defer {
            isLoading = false
            isLoadingMore = false
        }
        do {
            let res = try await bbs.columns.listColumns(
                page: reset ? 1 : page + 1,
                pageSize: 20,
                query: submittedQuery.isEmpty ? nil : submittedQuery,
                mine: mineOnly
            )
            if reset {
                columns = res.data
            } else {
                let ids = Set(columns.map(\.id))
                columns.append(contentsOf: res.data.filter { !ids.contains($0.id) })
            }
            page = res.pagination.page
            hasMore = res.pagination.hasMore
        } catch {
            let message = BBSErrorMapper.friendlyMessage(for: error)
            if reset && columns.isEmpty { errorMessage = message } else { bbs.showToast(message, kind: .warning) }
        }
    }
}

private struct BBSColumnCard: View {
    @Environment(\.bentoPalette) private var palette
    let column: BBSColumnSummaryDTO

    var body: some View {
        BentoCard {
            HStack(alignment: .top, spacing: BentoSpacing.gap) {
                Image(systemName: "newspaper")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(palette.accent.color)
                    .frame(width: 40, height: 40)
                    .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                    HStack(spacing: BentoSpacing.small) {
                        Text(column.name).bentoType(.cardTitle).lineLimit(1)
                        Spacer(minLength: 0)
                        BBSBadge(text: BBSFormatters.joinModeLabel(column.joinMode), tone: .muted)
                    }
                    if let desc = column.description, !desc.isEmpty {
                        Text(desc)
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(2)
                    }
                    HStack(spacing: BentoSpacing.gap) {
                        Text("\(column.postCount) 篇文章").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                        Text("\(column.memberCount) 成员").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                        if column.subscriberCount > 0 {
                            Text("\(column.subscriberCount) 订阅").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                        }
                        if let myRole = column.myRole, !myRole.isEmpty {
                            BBSBadge(text: myRole == "creator" ? "创建者" : (myRole == "manager" ? "管理员" : "成员"), tone: .accent)
                        }
                    }
                }
            }
        }
    }
}

struct BBSColumnDetailView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    let columnIdOrSlug: String

    @State private var detail: BBSColumnDetailDTO?
    @State private var subscriptionInput = ""
    @State private var isLoading = false
    @State private var isUpdating = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("", onRefresh: { await load(force: true) }) {
            if isLoading && detail == nil {
                BentoSkeletonCard(lines: 4)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, detail == nil {
                BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
            } else if let detail {
                headerCard(detail)
                if !detail.subColumns.isEmpty {
                    Text("子专栏").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(detail.subColumns) { sub in
                        NavigationLink {
                            BBSColumnDetailView(columnIdOrSlug: sub.slug.isEmpty ? sub.id : sub.slug)
                        } label: {
                            BBSColumnCard(column: sub)
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }
                if !detail.pinnedPosts.isEmpty {
                    Text("置顶文章").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(detail.pinnedPosts) { post in
                        NavigationLink {
                            BBSPostDetailView(postId: post.id)
                        } label: {
                            BBSPostCard(post: post, endpoints: bbs.endpoints)
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }
            }
        } content: {
            if let detail {
                Text("专栏文章").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                if !detail.viewerState.canViewPosts {
                    BentoEmptyState(
                        symbol: "lock",
                        title: "仅成员可见",
                        message: "加入或订阅此专栏后即可阅读全部文章。"
                    )
                } else if detail.posts.isEmpty {
                    BentoEmptyState(symbol: "doc.text", title: "暂无文章", message: "这个专栏还没有发布文章。")
                } else {
                    ForEach(detail.posts) { post in
                        NavigationLink {
                            BBSPostDetailView(postId: post.id)
                        } label: {
                            BBSPostCard(post: post, endpoints: bbs.endpoints)
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }
            }
        }
        .navigationTitle(detail?.name ?? "专栏详情")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: columnIdOrSlug) { await load(force: false) }
    }

    @ViewBuilder
    private func headerCard(_ detail: BBSColumnDetailDTO) -> some View {
        BentoCard {
            Text(detail.name).bentoType(.pageTitle).accessibilityAddTraits(.isHeader)
            if let desc = detail.description, !desc.isEmpty {
                Text(desc).bentoType(.body).foregroundStyle(palette.textSecondary.color)
            }
            HStack(spacing: BentoSpacing.gap) {
                BBSStatCell(label: "文章", value: IgngFormatters.compactCount(detail.postCount))
                BBSStatCell(label: "成员", value: IgngFormatters.compactCount(detail.memberCount))
                BBSStatCell(label: "订阅", value: IgngFormatters.compactCount(detail.subscriberCount))
            }
            if let creator = detail.creator {
                BentoDivider()
                NavigationLink {
                    BBSUserProfileView(userIdOrUsername: creator.id)
                } label: {
                    HStack(spacing: BentoSpacing.small) {
                        BBSAvatar(creator.avatarUrl, size: 28, endpoints: bbs.endpoints)
                        Text("创建者 · \(creator.displayName)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption2).foregroundStyle(palette.textMuted.color)
                    }
                }
                .buttonStyle(.plain)
            }
            BentoDivider()
            HStack(spacing: BentoSpacing.small) {
                membershipButton(detail)
                subscriptionButton(detail)
            }
            if detail.viewerState.canPost {
                NavigationLink {
                    Editor(initialColumnId: detail.id)
                } label: {
                    Label("在此专栏写文章", systemImage: "square.and.pencil")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
            }
        }
    }

    @ViewBuilder
    private func membershipButton(_ detail: BBSColumnDetailDTO) -> some View {
        let vs = detail.viewerState
        if vs.isCreator {
            BBSBadge(text: "创建者", tone: .accent)
        } else if vs.isMember {
            Button(isUpdating ? "处理中…" : "退出专栏") {
                Task { await toggleMembership(detail) }
            }
            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
            .disabled(isUpdating)
        } else if vs.pendingApply {
            BBSBadge(text: "申请审核中", tone: .warning)
        } else if detail.joinMode != "closed" && detail.joinMode != "invite" {
            Button(isUpdating ? "处理中…" : (detail.joinMode == "open" ? "加入专栏" : "申请加入")) {
                Task { await toggleMembership(detail) }
            }
            .buttonStyle(BentoButtonStyle(compact: true))
            .disabled(isUpdating)
        }
    }

    @ViewBuilder
    private func subscriptionButton(_ detail: BBSColumnDetailDTO) -> some View {
        let subStatus = detail.viewerState.subscriptionStatus
        if subStatus == "active" || subStatus == "approved" {
            Button("已订阅") {
                Task { await toggleSubscription(detail, active: true) }
            }
            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
            .disabled(isUpdating)
        } else if subStatus == "pending" {
            BBSBadge(text: "订阅审核中", tone: .warning)
        } else if detail.subscriptionMode != "closed" {
            VStack {
                if detail.subscriptionMode == "verification" {
                    SecureField("验证口令", text: $subscriptionInput)
                } else if !["direct", "open"].contains(detail.subscriptionMode) {
                    TextField("订阅附言", text: $subscriptionInput)
                }
                Button("订阅更新") {
                    Task { await toggleSubscription(detail, active: false) }
                }
                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                .disabled(isUpdating || (detail.subscriptionMode == "verification" &&
                    subscriptionInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
            }
        }
    }

    private func load(force: Bool) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            detail = try await bbs.columns.getColumnDetail(columnIdOrSlug, force: force)
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func toggleMembership(_ detail: BBSColumnDetailDTO) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isUpdating = true
        defer { isUpdating = false }
        do {
            if detail.viewerState.isMember {
                try await bbs.columns.leaveColumn(detail.id)
                bbs.showToast("已退出专栏", kind: .success)
            } else {
                let res = try await bbs.columns.joinColumn(detail.id)
                bbs.showToast(res.message.isEmpty ? (res.applied ? "已提交加入申请" : "已加入专栏") : res.message, kind: .success)
            }
            await load(force: true)
        } catch {
            bbs.showError(error)
        }
    }

    private func toggleSubscription(_ detail: BBSColumnDetailDTO, active: Bool) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isUpdating = true
        defer { isUpdating = false }
        do {
            if active {
                try await bbs.columns.unsubscribeColumn(detail.id)
                bbs.showToast("已取消订阅", kind: .success)
            } else {
                let input = subscriptionInput.trimmingCharacters(in: .whitespacesAndNewlines)
                let response = try await bbs.columns.subscribeColumn(
                    detail.id,
                    verification: detail.subscriptionMode == "verification" ? input : nil,
                    message: ["verification", "direct", "open"].contains(detail.subscriptionMode) ? nil : input
                )
                subscriptionInput = ""
                switch response.status {
                case "active", "approved": bbs.showToast("已订阅专栏", kind: .success)
                case "pending": bbs.showToast("订阅申请已提交，等待审核")
                case "rejected": bbs.showToast("订阅申请未通过", kind: .warning)
                default: bbs.showToast("订阅状态未确认，请刷新后重试", kind: .warning)
                }
            }
            await load(force: true)
        } catch {
            bbs.showError(error)
        }
    }
}
#endif
