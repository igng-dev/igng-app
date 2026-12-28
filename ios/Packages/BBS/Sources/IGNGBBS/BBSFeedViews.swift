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
    @Environment(\.bentoListWidth) private var listWidth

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
    @State private var recent: BBSLocalReadingEntry?
    @State private var homeRequest = UUID()

    private let sortOptions: [(id: String, label: String)] = [
        ("latest", "最新"),
        ("hot", "热门")
    ]

    var body: some View {
        let wide = listWidth != nil
        HStack(spacing: 0) {
            feedList(isTwoPane: wide)
                .frame(width: listWidth)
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
        .task(id: bbs.readingRevision) {
            let cache = await bbs.readingStore.loadCache(userID: bbs.currentUserID)
            recent = cache.entries.first { !$0.completed && $0.progressRatio > 0 }
        }
        .onChange(of: sort) { _, _ in
            Task { await loadPosts(reset: true) }
        }
        .onChange(of: selectedCategorySlug) { _, _ in
            Task { await loadPosts(reset: true) }
        }
    }

    private var categories: [BBSCategoryDTO] {
        if let items = home?.categories, !items.isEmpty { return items }
        return bbs.categories
    }

    private var toolbar: some View {
        HStack(spacing: BentoSpacing.small) {
            Text("IGNG BBS").bentoType(.pageTitle).accessibilityAddTraits(.isHeader)
            Spacer()
            NavigationLink(value: BBSFeedRoute.search) {
                Image(systemName: "magnifyingglass").frame(width: 44, height: 44)
            }
            .accessibilityLabel("搜索")
            NavigationLink { BBSInboxView() } label: {
                Image(systemName: "bell").frame(width: 44, height: 44)
                    .overlay(alignment: .topTrailing) {
                        if bbs.unreadCount > 0 {
                            Circle().fill(palette.danger.color).frame(width: 7, height: 7).padding(9)
                        }
                    }
            }
            .accessibilityLabel("消息收件箱")
            .accessibilityValue("\(bbs.unreadCount) 条未读")
        }
        .foregroundStyle(palette.textPrimary.color)
        .padding(.horizontal, BentoSpacing.inset)
    }

    private func categoryTab(_ label: String, slug: String?) -> some View {
        let selected = selectedCategorySlug == slug
        return Button { selectedCategorySlug = slug } label: {
            Text(label)
                .bentoType(.bodyMedium)
                .foregroundStyle(selected ? palette.accent.color : palette.textSecondary.color)
                .padding(.horizontal, 10)
                .frame(minHeight: 44)
                .overlay(alignment: .bottom) {
                    if selected { Capsule().fill(palette.accent.color).frame(width: 20, height: 3) }
                }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func feedList(isTwoPane: Bool) -> some View {
        VStack(spacing: 0) {
            toolbar
            if !categories.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 4) {
                        categoryTab("全部", slug: nil)
                        ForEach(categories) { category in
                            categoryTab(category.name, slug: category.slug)
                        }
                    }.padding(.horizontal, BentoSpacing.small)
                }
            }
            BentoListPage("", maxWidth: isTwoPane ? 420 : 760, spacing: 0,
                          onRefresh: { await loadAll(force: true) }) {
                if isOffline {
                    BentoOfflineBanner { Task { await loadAll(force: true) } }
                }
                if let recent { resumeCard(recent) }
                if selectedCategorySlug == nil, let home {
                    let slots = home.recommendations.filter { $0.post.series == nil }
                    if !slots.isEmpty { recommendations(slots, isTwoPane: isTwoPane) }
                }
                feedHeader
            } content: {
                feedContent(isTwoPane: isTwoPane)
            }
            .id([sort, selectedCategorySlug])
        }
        .background(palette.canvas.color)
    }

    private func resumeCard(_ entry: BBSLocalReadingEntry) -> some View {
        let progress = min(max(entry.progressRatio, 0), 1)
        return VStack(spacing: BentoSpacing.small) {
            HStack {
                Text("最近阅读").bentoType(.sectionLabel)
                Spacer()
                NavigationLink("全部记录") { BBSReadingHistoryView() }.bentoType(.caption)
            }
            NavigationLink { BBSPostDetailView(postId: entry.postId, resumeRatio: progress) } label: {
                BentoCard {
                    HStack {
                        Image(systemName: "bookmark").foregroundStyle(palette.accent.color)
                        VStack(alignment: .leading, spacing: 3) {
                            Text("继续阅读 · \(Int(progress * 100))%").bentoType(.meta).foregroundStyle(palette.accent.color)
                            Text(entry.title).bentoType(.bodyMedium).lineLimit(1)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").foregroundStyle(palette.textSecondary.color)
                    }
                    ProgressView(value: progress).tint(palette.accent.color)
                }
            }.buttonStyle(BentoCardButtonStyle())
        }.padding(.bottom, 12)
    }

    private func recommendations(_ slots: [BBSRecommendationSlotDTO], isTwoPane: Bool) -> some View {
        VStack(spacing: BentoSpacing.small) {
            HStack {
                Text("社区精选").bentoType(.sectionLabel)
                Spacer()
                NavigationLink("社区规范") { BBSRulesView() }.bentoType(.caption)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 10) {
                    ForEach(slots) { slot in
                        postLink(slot.post.id, isTwoPane: isTwoPane) {
                            BBSRecommendationCard(slot: slot, endpoints: bbs.endpoints)
                        }
                    }
                }
            }
        }.padding(.bottom, 14)
    }

    private var feedHeader: some View {
        HStack {
            let name = categories.first { $0.slug == selectedCategorySlug }?.name
            Text(name ?? (sort == "hot" ? "最热文章" : "最新发布")).bentoType(.sectionLabel)
            Spacer()
            Picker("排序", selection: $sort) {
                ForEach(sortOptions, id: \.id) { option in Text(option.label).tag(option.id) }
            }
            .pickerStyle(.segmented)
            .frame(maxWidth: 132)
        }.padding(.bottom, BentoSpacing.small)
    }

    @ViewBuilder private func feedContent(isTwoPane: Bool) -> some View {
        if isLoading && posts.isEmpty {
            ForEach(0..<4, id: \.self) { _ in BentoSkeletonCard(lines: 3) }
        } else if let errorMessage, posts.isEmpty {
            BentoErrorState(message: errorMessage) { Task { await loadAll(force: true) } }
        } else if posts.isEmpty && !hasMore {
            BentoEmptyState(symbol: "doc.text", title: "这里还没有文章",
                            message: "换个分类看看，或者去创作中心发布第一篇内容。", actionTitle: "刷新") {
                Task { await loadAll(force: true) }
            }
        } else {
            ForEach(posts) { post in
                postRow(post, isTwoPane: isTwoPane)
                    .onAppear {
                        if post.id == posts.last?.id && hasMore && !isLoadingMore {
                            Task { await loadPosts(reset: false) }
                        }
                    }
            }
            if isLoadingMore {
                BentoPaginationFooter(.loading)
            } else if let loadMoreError {
                BentoPaginationFooter(.error(loadMoreError)) { Task { await loadPosts(reset: false) } }
            } else if hasMore {
                Button("加载更多") { Task { await loadPosts(reset: false) } }
                    .buttonStyle(BentoSecondaryButtonStyle())
            } else {
                BentoPaginationFooter(.end("已显示全部内容"))
            }
        }
    }

    private func postRow(_ post: BBSPostSummaryDTO, isTwoPane: Bool) -> some View {
        let first = post.id == posts.first?.id
        let last = post.id == posts.last?.id
        let selected = isTwoPane && post.id == selectedPostID
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: first ? BentoRadius.card : 0, bottomLeadingRadius: last ? BentoRadius.card : 0,
            bottomTrailingRadius: last ? BentoRadius.card : 0, topTrailingRadius: first ? BentoRadius.card : 0)
        return VStack(alignment: .leading, spacing: 8) {
            postLink(post.id, isTwoPane: isTwoPane) {
                VStack(alignment: .leading, spacing: 4) {
                    if post.isPinned { BBSBadge(text: "置顶") }
                    Text(post.title).bentoType(.cardTitle).lineLimit(2).foregroundStyle(palette.textPrimary.color)
                    let snippet = post.summary?.isEmpty == false ? post.summary ?? "" : post.excerpt
                    if !snippet.isEmpty {
                        Text(snippet).bentoType(.body).lineLimit(2).foregroundStyle(palette.textSecondary.color)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            BBSPostMetadata(post: post, endpoints: bbs.endpoints, showCategory: selectedCategorySlug == nil)
        }
        .padding(.horizontal, BentoSpacing.inset)
        .padding(.vertical, 14)
        .background(selected ? palette.accentSoft.color : palette.tile.color, in: shape)
        .overlay(alignment: .bottom) {
            if !last { BentoDivider().padding(.horizontal, BentoSpacing.inset) }
        }
    }

    @ViewBuilder private func postLink<Label: View>(_ id: String, isTwoPane: Bool, @ViewBuilder label: () -> Label) -> some View {
        if isTwoPane {
            Button { selectedPostID = id } label: { label() }.buttonStyle(BentoCardButtonStyle())
        } else {
            NavigationLink(value: BBSFeedRoute.post(id), label: label).buttonStyle(BentoCardButtonStyle())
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
                posts = fetchedHome.latestPosts.filter { $0.series == nil }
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
        do {
            let res = try await bbs.feed.listPosts(
                page: targetPage,
                pageSize: 20,
                sort: sort,
                category: selectedCategorySlug,
                excludeSeries: selectedCategorySlug == nil
            )
            guard request == requestID, filter == [sort, selectedCategorySlug], !Task.isCancelled else { return }
            posts = BBSFeedRepository.mergePosts(reset ? [] : posts, with: res.data, category: selectedCategorySlug)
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
