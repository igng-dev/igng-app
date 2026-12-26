#if os(iOS)
import IGNGCore
import SwiftUI

private enum BBSFeedRoute: Hashable {
    case post(String)
    case search
}

struct BBSFeedTab: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @Environment(\.horizontalSizeClass) private var sizeClass

    @State private var home: BBSHomeDTO?
    @State private var posts: [BBSPostSummaryDTO] = []
    @State private var page = 1
    @State private var hasMore = false
    @State private var sort = "latest"
    @State private var selectedCategorySlug: String? = nil
    @State private var isLoading = false
    @State private var isLoadingMore = false
    @State private var requestID = UUID()
    @State private var loadedFilter: [String?] = []
    @State private var errorMessage: String?
    @State private var isOffline = false
    @State private var loadMoreError: String?
    @State private var selectedPostID: String?
    @State private var didLoadInitial = false
    @State private var homeRequest = UUID()

    private let sortOptions: [(id: String, label: String)] = [
        ("latest", "最新"),
        ("hot", "热门"),
        ("recommended", "推荐")
    ]

    var body: some View {
        let wide = sizeClass == .regular
        HStack(spacing: 0) {
            feedList(isTwoPane: wide)
                .frame(width: wide ? 390 : nil)
            if wide {
                palette.line.color.frame(width: BentoStroke.hairline)
                if let selectedPostID {
                    BBSPostDetailView(postId: selectedPostID, embedded: true)
                        .id(selectedPostID)
                } else {
                    BentoEmptyState(
                        symbol: "doc.text",
                        title: "选择一篇文章开始阅读",
                        message: "从左侧列表中点击任意帖子即可在此处阅读与参与讨论。"
                    )
                    .padding(BentoSpacing.section)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(palette.canvas.color)
                }
            }
        }
        .navigationDestination(for: BBSFeedRoute.self) { route in
            switch route {
            case .post(let id): BBSPostDetailView(postId: id)
            case .search: BBSSearchView()
            }
        }
        .task {
            if !didLoadInitial {
                didLoadInitial = true
                await loadAll(force: false)
            }
        }
        .onChange(of: sort) { _, _ in
            Task { await loadPosts(reset: true) }
        }
        .onChange(of: selectedCategorySlug) { _, _ in
            Task { await loadPosts(reset: true) }
        }
    }

    private func feedList(isTwoPane: Bool) -> some View {
        BentoListPage(
            "IGNG BBS",
            maxWidth: isTwoPane ? 420 : 840,
            onRefresh: { await loadAll(force: true) }
        ) {
            // Top quick actions row
            HStack(spacing: BentoSpacing.small) {
                NavigationLink(value: BBSFeedRoute.search) {
                    HStack(spacing: BentoSpacing.small) {
                        Image(systemName: "magnifyingglass")
                            .foregroundStyle(palette.textMuted.color)
                        Text("搜索帖子、专栏、用户")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textMuted.color)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, BentoSpacing.gap)
                    .frame(minHeight: 40)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                            .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                    )
                }
                .buttonStyle(.plain)

                NavigationLink {
                    BBSRulesView()
                } label: {
                    Image(systemName: "shield.checkered")
                        .font(.body)
                        .foregroundStyle(palette.textSecondary.color)
                        .frame(width: 40, height: 40)
                        .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                                .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                        )
                }
                .accessibilityLabel("社区规则")

                NavigationLink {
                    BBSInboxView()
                } label: {
                    ZStack(alignment: .topTrailing) {
                        Image(systemName: "bell")
                            .font(.body)
                            .foregroundStyle(palette.textSecondary.color)
                            .frame(width: 40, height: 40)
                            .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                                    .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                            )
                        if bbs.unreadCount > 0 {
                            Circle()
                                .fill(palette.danger.color)
                                .frame(width: 9, height: 9)
                                .offset(x: -5, y: 5)
                        }
                    }
                }
                .accessibilityLabel("收件箱")
            }

            // Sort pills
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: BentoSpacing.small) {
                    ForEach(sortOptions, id: \.id) { option in
                        BBSFilterChip(title: option.label, selected: sort == option.id) {
                            sort = option.id
                        }
                    }
                }
            }

            // Category chips
            let categories = home?.categories.isEmpty == false ? (home?.categories ?? []) : bbs.categories
            if !categories.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: BentoSpacing.small) {
                        BBSFilterChip(title: "全部", selected: selectedCategorySlug == nil) {
                            selectedCategorySlug = nil
                        }
                        ForEach(categories) { category in
                            BBSFilterChip(title: category.name, selected: selectedCategorySlug == category.slug) {
                                selectedCategorySlug = selectedCategorySlug == category.slug ? nil : category.slug
                            }
                        }
                    }
                }
            }

            if isOffline {
                BentoOfflineBanner {
                    Task { await loadAll(force: true) }
                }
            }
        } content: {
            // Hot tags strip on default view
            if selectedCategorySlug == nil, let tags = home?.hotTags, !tags.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: BentoSpacing.small) {
                        ForEach(tags.prefix(12)) { tag in
                            NavigationLink {
                                BBSFilteredPostsView(title: "#\(tag.name)", categorySlug: nil, tag: tag.name)
                            } label: {
                                Text("#\(tag.name)")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textSecondary.color)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 5)
                                    .background(palette.tileSoft.color, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }

            // Recommendations when viewing "推荐" or default "最新"
            if selectedCategorySlug == nil && sort == "recommended", let recs = home?.recommendations, !recs.isEmpty {
                ForEach(recs) { slot in
                    postRow(slot.post, reasonBadge: slot.reason.isEmpty ? "编辑推荐" : slot.reason, isTwoPane: isTwoPane)
                }
            } else if isLoading && posts.isEmpty {
                ForEach(0..<4, id: \.self) { _ in
                    BentoSkeletonCard(lines: 3)
                }
            } else if let errorMessage, posts.isEmpty {
                BentoErrorState(message: errorMessage) {
                    Task { await loadAll(force: true) }
                }
            } else if posts.isEmpty {
                BentoEmptyState(
                    symbol: "text.page",
                    title: "暂无帖子",
                    message: selectedCategorySlug == nil ? "社区里还没有可显示的帖子，下拉刷新试试。" : "该分区下暂时没有帖子。",
                    actionTitle: "刷新"
                ) {
                    Task { await loadAll(force: true) }
                }
            } else {
                if selectedCategorySlug == nil && sort == "latest", let recs = home?.recommendations, !recs.isEmpty {
                    Text("精选推荐").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(recs.prefix(2)) { slot in
                        postRow(slot.post, reasonBadge: slot.reason.isEmpty ? "推荐" : slot.reason, isTwoPane: isTwoPane)
                    }
                    Text("最新讨论").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        .padding(.top, BentoSpacing.tight)
                }

                ForEach(posts) { post in
                    postRow(post, reasonBadge: nil, isTwoPane: isTwoPane)
                        .onAppear {
                            if post.id == posts.last?.id && hasMore && !isLoadingMore {
                                Task { await loadPosts(reset: false) }
                            }
                        }
                }

                if isLoadingMore {
                    BentoPaginationFooter(.loading)
                } else if let loadMoreError {
                    BentoPaginationFooter(.error(loadMoreError)) {
                        Task { await loadPosts(reset: false) }
                    }
                } else if !hasMore {
                    BentoPaginationFooter(.end("已显示全部内容"))
                }
            }
        }
    }

    @ViewBuilder
    private func postRow(_ post: BBSPostSummaryDTO, reasonBadge: String?, isTwoPane: Bool) -> some View {
        if isTwoPane {
            Button {
                selectedPostID = post.id
            } label: {
                BBSPostCard(post: post, endpoints: bbs.endpoints, reasonBadge: reasonBadge)
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.card, style: .continuous)
                            .strokeBorder(
                                selectedPostID == post.id ? palette.accent.color : Color.clear,
                                lineWidth: 1.5
                            )
                    )
            }
            .buttonStyle(BentoCardButtonStyle())
        } else {
            NavigationLink(value: BBSFeedRoute.post(post.id)) {
                BBSPostCard(post: post, endpoints: bbs.endpoints, reasonBadge: reasonBadge)
            }
            .buttonStyle(BentoCardButtonStyle())
        }
    }

    private func loadAll(force: Bool) async {
        let request = UUID()
        homeRequest = request
        isOffline = false
        async let bootstrapTask: Void = bbs.loadBootstrap(force: force)
        async let homeTask: BBSHomeDTO? = try? bbs.feed.fetchHome(force: force)
        let fetchedHome = await homeTask
        _ = await bootstrapTask
        guard request == homeRequest, !Task.isCancelled else { return }
        if let fetchedHome {
            home = fetchedHome
            if posts.isEmpty && selectedCategorySlug == nil && sort == "latest" {
                posts = fetchedHome.latestPosts
            }
        }
        await loadPosts(reset: true)
    }

    private func loadPosts(reset: Bool) async {
        let filter: [String?] = [sort, selectedCategorySlug]
        if reset {
            if loadedFilter != filter { posts = [] }
            loadedFilter = filter
            isLoadingMore = false
            hasMore = false
            isLoading = true
            errorMessage = nil
            loadMoreError = nil
            page = 1
        } else {
            guard !isLoading, !isLoadingMore, hasMore, filter == loadedFilter else { return }
            isLoadingMore = true
            loadMoreError = nil
        }
        let request = UUID()
        requestID = request
        defer {
            if requestID == request {
                isLoading = false
                isLoadingMore = false
            }
        }
        let targetPage = reset ? 1 : page + 1
        let apiSort = sort == "recommended" ? "hot" : sort
        do {
            let res = try await bbs.feed.listPosts(
                page: targetPage,
                pageSize: 20,
                sort: apiSort,
                category: selectedCategorySlug,
                excludeSeries: false
            )
            guard request == requestID, filter == [sort, selectedCategorySlug], !Task.isCancelled else { return }
            if reset {
                posts = res.data
            } else {
                let existing = Set(posts.map(\.id))
                posts.append(contentsOf: res.data.filter { !existing.contains($0.id) })
            }
            page = res.pagination.page
            hasMore = res.pagination.hasMore
            isOffline = false
        } catch {
            guard request == requestID, filter == [sort, selectedCategorySlug], !Task.isCancelled else { return }
            if let api = error as? ApiError, api.isOffline {
                isOffline = true
            }
            let message = BBSErrorMapper.friendlyMessage(for: error)
            if reset {
                if posts.isEmpty { errorMessage = message } else { bbs.showToast(message, kind: .warning) }
            } else {
                loadMoreError = message
            }
        }
    }
}

// MARK: - Filtered Category / Tag Posts

struct BBSFilteredPostsView: View {
    @Environment(BBSService.self) private var bbs
    let title: String
    let categorySlug: String?
    let tag: String?

    @State private var sort = "latest"
    @State private var posts: [BBSPostSummaryDTO] = []
    @State private var page = 1
    @State private var hasMore = false
    @State private var isLoading = false
    @State private var isLoadingMore = false
    @State private var requestID = UUID()
    @State private var loadedFilter: [String?] = []
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage(title, onRefresh: { await load(reset: true) }) {
            HStack(spacing: BentoSpacing.small) {
                BBSFilterChip(title: "最新", selected: sort == "latest") { sort = "latest" }
                BBSFilterChip(title: "热门", selected: sort == "hot") { sort = "hot" }
            }
        } content: {
            if isLoading && posts.isEmpty {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
            } else if let errorMessage, posts.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load(reset: true) } }
            } else if posts.isEmpty {
                BentoEmptyState(symbol: "tag", title: "暂无相关帖子", message: "换个筛选条件试试。")
            } else {
                ForEach(posts) { post in
                    NavigationLink {
                        BBSPostDetailView(postId: post.id)
                    } label: {
                        BBSPostCard(post: post, endpoints: bbs.endpoints)
                    }
                    .buttonStyle(BentoCardButtonStyle())
                    .onAppear {
                        if post.id == posts.last?.id && hasMore && !isLoadingMore {
                            Task { await load(reset: false) }
                        }
                    }
                }
                if isLoadingMore {
                    BentoPaginationFooter(.loading)
                } else if !hasMore {
                    BentoPaginationFooter(.end("已显示全部帖子"))
                }
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: sort) { await load(reset: true) }
    }

    private func load(reset: Bool) async {
        let filter: [String?] = [sort, categorySlug, tag]
        if reset {
            if loadedFilter != filter { posts = [] }
            loadedFilter = filter
            isLoadingMore = false
            hasMore = false
            isLoading = true; errorMessage = nil; page = 1
        } else {
            guard !isLoading, !isLoadingMore, hasMore, filter == loadedFilter else { return }
            isLoadingMore = true
        }
        let request = UUID()
        requestID = request
        defer {
            if requestID == request {
                isLoading = false
                isLoadingMore = false
            }
        }
        do {
            let res = try await bbs.feed.listPosts(
                page: reset ? 1 : page + 1,
                pageSize: 20,
                sort: sort,
                category: categorySlug,
                tag: tag
            )
            guard request == requestID, filter == [sort, categorySlug, tag], !Task.isCancelled else { return }
            if reset { posts = res.data } else {
                let ids = Set(posts.map(\.id))
                posts.append(contentsOf: res.data.filter { !ids.contains($0.id) })
            }
            page = res.pagination.page
            hasMore = res.pagination.hasMore
        } catch {
            guard request == requestID, filter == [sort, categorySlug, tag], !Task.isCancelled else { return }
            if reset && posts.isEmpty { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
        }
    }
}

// MARK: - Search View

struct BBSSearchView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var query = ""
    @State private var searchRequest = UUID()
    @State private var result: BBSSearchResponseDTO?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("搜索") {
            HStack(spacing: BentoSpacing.small) {
                TextField("输入关键词…", text: $query)
                    .textFieldStyle(.plain)
                    .submitLabel(.search)
                    .onSubmit { Task { await runSearch() } }
                    .padding(.horizontal, BentoSpacing.gap)
                    .frame(minHeight: 44)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                            .strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline)
                    )
                Button("搜索") {
                    Task { await runSearch() }
                }
                .buttonStyle(BentoButtonStyle(compact: true))
                .disabled(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        } content: {
            if isLoading {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
            } else if let errorMessage {
                BentoErrorState(message: errorMessage) { Task { await runSearch() } }
            } else if let result {
                let hasAny = !result.data.isEmpty || !result.columns.isEmpty || !result.users.isEmpty
                if !hasAny {
                    BentoEmptyState(symbol: "magnifyingglass", title: "没有找到相关内容", message: "试试更短的关键词。")
                } else {
                    if !result.columns.isEmpty {
                        Text("专栏").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        ForEach(result.columns) { column in
                            BentoLink(column.name, "\(column.postCount) 篇文章 · \(column.memberCount) 成员", symbol: "newspaper") {
                                BBSColumnDetailView(columnIdOrSlug: column.slug.isEmpty ? column.id : column.slug)
                            }
                        }
                    }
                    if !result.users.isEmpty {
                        Text("用户").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        ForEach(result.users) { user in
                            NavigationLink {
                                BBSUserProfileView(userIdOrUsername: user.id)
                            } label: {
                                BentoCard {
                                    HStack(spacing: BentoSpacing.gap) {
                                        BBSAvatar(user.avatarUrl, size: 36, endpoints: bbs.endpoints)
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(user.displayName).bentoType(.cardTitle)
                                            Text("@\(user.username)").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                                    }
                                }
                            }
                            .buttonStyle(BentoCardButtonStyle())
                        }
                    }
                    if !result.data.isEmpty {
                        Text("帖子").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        ForEach(result.data) { post in
                            NavigationLink {
                                BBSPostDetailView(postId: post.id)
                            } label: {
                                BBSPostCard(post: post, endpoints: bbs.endpoints)
                            }
                            .buttonStyle(BentoCardButtonStyle())
                        }
                    }
                }
            } else {
                BentoEmptyState(symbol: "magnifyingglass", title: "搜索社区内容", message: "可搜索帖子标题、专栏与用户。")
            }
        }
        .navigationTitle("搜索")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func runSearch() async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let request = UUID()
        searchRequest = request
        result = nil
        isLoading = true
        errorMessage = nil
        defer { if request == searchRequest { isLoading = false } }
        do {
            let response = try await bbs.feed.search(query: trimmed)
            guard request == searchRequest else { return }
            result = response
        } catch {
            guard request == searchRequest else { return }
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

// MARK: - Rules View

struct BBSRulesView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var rules: BBSRulesDTO?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("社区规则", onRefresh: { await load(force: true) }) {
            if isLoading && rules == nil {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 3) }
            } else if let errorMessage, rules == nil {
                BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
            } else if let rules {
                BentoCard(soft: true) {
                    Text("版本 \(rules.version)").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    if !rules.updatedAt.isEmpty {
                        Text("更新于 \(IgngFormatters.fullDateTime(rules.updatedAt))")
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                    }
                }

                if !rules.principles.isEmpty {
                    Text("基本原则").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(rules.principles) { item in
                        BentoCard {
                            Text(item.title).bentoType(.cardTitle)
                            Text(item.text).bentoType(.body).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }

                if !rules.clauses.isEmpty {
                    Text("规则条款").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(rules.clauses) { clause in
                        BentoCard {
                            HStack {
                                Text(clause.title).bentoType(.cardTitle)
                                Spacer()
                                if !clause.code.isEmpty {
                                    BBSBadge(text: clause.code, tone: .muted)
                                }
                            }
                            Text(clause.description).bentoType(.body).foregroundStyle(palette.textSecondary.color)
                            if !clause.examples.violate.isEmpty {
                                BentoDivider()
                                Text("违规示例").bentoType(.meta).foregroundStyle(palette.danger.color)
                                ForEach(clause.examples.violate, id: \.self) { ex in
                                    Text("• \(ex)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                                }
                            }
                            if !clause.examples.allow.isEmpty {
                                Text("允许示例").bentoType(.meta).foregroundStyle(palette.success.color)
                                ForEach(clause.examples.allow, id: \.self) { ex in
                                    Text("• \(ex)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                                }
                            }
                        }
                    }
                }

                if !rules.appeal.isEmpty {
                    Text("申诉说明").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(rules.appeal) { item in
                        BentoCard {
                            Text(item.title).bentoType(.cardTitle)
                            Text(item.text).bentoType(.body).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }
        .navigationTitle("社区规则")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load(force: false) }
    }

    private func load(force: Bool) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            rules = try await bbs.feed.fetchRules(force: force)
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}
#endif
