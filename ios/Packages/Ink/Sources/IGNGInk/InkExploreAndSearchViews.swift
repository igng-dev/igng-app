#if os(iOS)
import IGNGCore
import SwiftUI

// MARK: - Explore Collection Screen (Tab 1: Novels / Tab 2: Comics / Tag Subroute)

struct InkExploreTabView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.scenePhase) private var phase
    let context: InkAppContext
    let workType: String // MANUSCRIPT | GALLERY
    var initialTag: String? = nil
    var isPushedSubpage: Bool = false

    @State private var sortBy: String = "updated"
    @State private var selectedTag: String = ""
    @State private var includeAiFull = false
    @State private var showFilterSheet = false
    @State private var showAllTagsSheet = false

    @State private var works: [InkWorkSummaryDTO] = []
    @State private var nextCursor: String?
    @State private var recommendations: [InkRecommendEntryDTO] = []
    @State private var tags: [InkTagItemDTO] = []
    @State private var loading = true
    @State private var loadingMore = false
    @State private var errorMessage: String?
    @State private var isOfflineBanner = false
    @State private var initialized = false
    @State private var generation = 0
    @State private var loadedQuery: [String] = []
    private var query: [String] { [workType, selectedTag, sortBy, String(includeAiFull)] }

    private var isGallery: Bool { workType == "GALLERY" }
    private var titleText: String { isGallery ? "漫画" : "小说" }
    private var gridColumnCount: Int { isGallery ? 2 : 3 }

    var body: some View {
        let filtered = !selectedTag.isEmpty || includeAiFull
        let viewMode = context.localStore.preferences.exploreViewMode

        VStack(spacing: 0) {
            if isPushedSubpage {
                InkSubpageHeader(
                    selectedTag.isEmpty ? titleText : "\(titleText) · #\(selectedTag)"
                ) {
                    headerTrailingButtons(viewMode: viewMode)
                }
            }

            BentoListPage(
                isPushedSubpage ? "" : titleText,
                onRefresh: { await reloadAll(force: true) }
            ) {
                if !isPushedSubpage {
                    HStack {
                        NavigationLink(value: InkRoute.search(initialType: workType)) {
                            HStack(spacing: 8) {
                                Image(systemName: "magnifyingglass")
                                    .foregroundStyle(palette.textMuted.color)
                                Text(isGallery ? "搜索漫画名称、简介或题材…" : "搜索小说名称、简介或题材…")
                                    .bentoType(.body)
                                    .foregroundStyle(palette.textMuted.color)
                                    .lineLimit(1)
                                Spacer()
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 10)
                            .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                                    .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                            )
                        }
                        .buttonStyle(.plain)

                        headerTrailingButtons(viewMode: viewMode)
                    }
                }

                if isOfflineBanner {
                    BentoOfflineBanner {
                        Task { await reloadAll(force: true) }
                    }
                }

                // Tag filter strip
                if !tags.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            filterChip(label: "全部题材", selected: selectedTag.isEmpty) {
                                selectedTag = ""
                            }
                            ForEach(Array(tags.prefix(10))) { tag in
                                let key = tag.normalized.nilIfBlank ?? tag.name
                                let isSelected = selectedTag.caseInsensitiveCompare(key) == .orderedSame || selectedTag == tag.name
                                filterChip(label: tag.name, selected: isSelected) {
                                    selectedTag = isSelected ? "" : key
                                }
                            }
                            if tags.count > 10 {
                                filterChip(label: "更多标签 ▾", selected: false) {
                                    showAllTagsSheet = true
                                }
                            }
                        }
                    }
                }

                // Sort bar
                HStack(spacing: 16) {
                    sortButton(label: "最近更新", code: "updated")
                    sortButton(label: "最新上架", code: "new")
                    Spacer()
                    if filtered {
                        Button("重置筛选") {
                            selectedTag = ""
                            includeAiFull = false
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)
                    }
                }
            } content: {
                // Recommendations carousel or featured hero
                if !filtered {
                    if recommendations.count >= 3 {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("推荐阅读").bentoType(.sectionTitle)
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: BentoSpacing.gap) {
                                    ForEach(recommendations) { rec in
                                        NavigationLink(value: InkRoute.workDetail(rec.id)) {
                                            recommendCard(rec)
                                        }
                                        .buttonStyle(BentoCardButtonStyle())
                                    }
                                }
                            }
                        }
                    } else if let hero = featuredHeroWork {
                        NavigationLink(value: InkRoute.workDetail(hero.id)) {
                            featuredHeroCard(hero)
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }

                // Main works list or grid
                if loading && works.isEmpty {
                    BentoSkeletonCard(lines: 3)
                    BentoSkeletonCard(lines: 3)
                } else if let errorMessage, works.isEmpty {
                    BentoErrorState(title: "\(titleText)列表加载失败", message: errorMessage) {
                        Task { await reloadAll(force: true) }
                    }
                } else if works.isEmpty {
                    BentoEmptyState(
                        symbol: isGallery ? "photo.on.rectangle" : "book",
                        title: filtered ? "没有符合条件的\(titleText)" : "暂无可见\(titleText)",
                        message: filtered ? "可以尝试清除标签筛选或切换排序方式。" : "作者发布作品后会第一时间出现在这里。"
                    )
                } else if viewMode == .grid {
                    let columns = Array(repeating: GridItem(.flexible(), spacing: BentoSpacing.gap, alignment: .top), count: gridColumnCount)
                    LazyVGrid(columns: columns, spacing: BentoSpacing.inset) {
                        ForEach(works) { work in
                            NavigationLink(value: InkRoute.workDetail(work.id)) {
                                InkWorkGridCard(
                                    work: work,
                                    endpoints: context.endpoints,
                                    mediaIndex: context.offlineStorage.mediaIndex
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                } else {
                    ForEach(works) { work in
                        NavigationLink(value: InkRoute.workDetail(work.id)) {
                            InkWorkListRow(
                                work: work,
                                endpoints: context.endpoints,
                                mediaIndex: context.offlineStorage.mediaIndex
                            )
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }

                if let cursor = nextCursor, !cursor.isEmpty {
                    if loadingMore {
                        BentoPaginationFooter(.loading)
                    } else {
                        Button("加载更多") {
                            Task { await loadMore(cursor: cursor) }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle())
                    }
                }
            }
        }
        .task {
            if !initialized {
                initialized = true
                sortBy = context.localStore.preferences.defaultExploreSort.nilIfBlank ?? "updated"
                if let initialTag = initialTag?.nilIfBlank {
                    selectedTag = initialTag
                }
            }
            await reloadAll(force: false)
        }
        .onChange(of: phase) { _, phase in
            if phase == .active && !loading { Task { await reloadAll(force: true) } }
        }
        .onChange(of: sortBy) { _, _ in
            Task { await reloadWorksOnly() }
        }
        .onChange(of: selectedTag) { _, _ in
            Task { await reloadWorksOnly() }
        }
        .onChange(of: includeAiFull) { _, _ in
            Task { await reloadWorksOnly() }
        }
        .sheet(isPresented: $showFilterSheet) {
            NavigationStack {
                BentoPage("探索筛选") {
                    BentoCard {
                        Toggle(isOn: $includeAiFull) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("显示 AI 主力构思与创作作品").bentoType(.bodyMedium)
                                Text("默认仅展示人工主导与人工构思大纲的作品")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                    }
                    Button("完成") { showFilterSheet = false }
                        .buttonStyle(BentoButtonStyle())
                }
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭") { showFilterSheet = false }
                    }
                }
            }
            .presentationDetents([.medium])
        }
        .sheet(isPresented: $showAllTagsSheet) {
            NavigationStack {
                ScrollView {
                    let cols = [GridItem(.adaptive(minimum: 96), spacing: 8)]
                    LazyVGrid(columns: cols, alignment: .leading, spacing: 8) {
                        ForEach(tags) { tag in
                            let key = tag.normalized.nilIfBlank ?? tag.name
                            let selected = selectedTag.caseInsensitiveCompare(key) == .orderedSame
                            filterChip(label: "\(tag.name) (\(tag.count))", selected: selected) {
                                selectedTag = selected ? "" : key
                                showAllTagsSheet = false
                            }
                        }
                    }
                    .padding(BentoSpacing.inset)
                }
                .background(palette.canvas.color)
                .navigationTitle("全部题材标签")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭") { showAllTagsSheet = false }
                    }
                }
            }
        }
    }

    private var featuredHeroWork: InkWorkSummaryDTO? {
        guard recommendations.count < 3 else { return nil }
        return works
            .filter(\.mayRecommend)
            .max { ($0.rating.average ?? 0) < ($1.rating.average ?? 0) }
    }

    @ViewBuilder
    private func headerTrailingButtons(viewMode: InkViewMode) -> some View {
        HStack(spacing: 6) {
            Button {
                let next: InkViewMode = (viewMode == .grid) ? .list : .grid
                context.localStore.updatePreferences { $0.exploreViewMode = next }
            } label: {
                Image(systemName: viewMode == .grid ? "list.bullet" : "square.grid.2x2")
                    .frame(width: 36, height: 36)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("切换视图")

            Button {
                showFilterSheet = true
            } label: {
                Image(systemName: "line.3.horizontal.decrease.circle")
                    .foregroundStyle((includeAiFull ? palette.accent : palette.textPrimary).color)
                    .frame(width: 36, height: 36)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("筛选")
        }
    }

    private func filterChip(label: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .bentoType(.caption)
                .foregroundStyle((selected ? palette.onAccent : palette.textSecondary).color)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(
                    (selected ? palette.accent : palette.tile).color,
                    in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous)
                        .strokeBorder((selected ? palette.accent : palette.line).color, lineWidth: BentoStroke.hairline)
                )
        }
        .buttonStyle(.plain)
    }

    private func sortButton(label: String, code: String) -> some View {
        let selected = sortBy == code
        return Button {
            sortBy = code
        } label: {
            Text(label)
                .bentoType(selected ? .bodyMedium : .body)
                .foregroundStyle((selected ? palette.accent : palette.textMuted).color)
        }
        .buttonStyle(.plain)
    }

    private func recommendCard(_ entry: InkRecommendEntryDTO) -> some View {
        BentoCard {
            HStack(spacing: 10) {
                InkCoverView(
                    workID: entry.id,
                    coverURL: entry.coverURL,
                    mediaID: nil,
                    title: entry.title,
                    isGallery: entry.isGallery,
                    endpoints: context.endpoints,
                    mediaIndex: context.offlineStorage.mediaIndex,
                    delivery: entry.coverDelivery
                )
                .frame(width: 60)

                VStack(alignment: .leading, spacing: 4) {
                    if let reason = entry.reason?.nilIfBlank {
                        InkBadge(text: reason, tone: .accent)
                    }
                    Text(entry.title)
                        .bentoType(.bodyMedium)
                        .lineLimit(1)
                    Text(entry.author.displayName)
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                        .lineLimit(1)
                    if !entry.description.isEmpty {
                        Text(entry.description.trimmingCharacters(in: .whitespacesAndNewlines))
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                            .lineLimit(2)
                    }
                }
            }
            .frame(width: 248, alignment: .leading)
        }
    }

    private func featuredHeroCard(_ work: InkWorkSummaryDTO) -> some View {
        BentoCard {
            HStack(spacing: BentoSpacing.gap) {
                InkCoverView(
                    workID: work.id,
                    coverURL: work.coverURL,
                    mediaID: work.metadata.coverID,
                    title: work.title,
                    isGallery: work.isGallery,
                    endpoints: context.endpoints,
                    mediaIndex: context.offlineStorage.mediaIndex,
                    delivery: work.coverDelivery
                )
                .frame(width: 80)

                VStack(alignment: .leading, spacing: 5) {
                    InkBadge(text: "推荐阅读", tone: .accent)
                    Text(work.title)
                        .bentoType(.sectionTitle)
                        .lineLimit(1)
                    HStack(spacing: 6) {
                        Text(work.author.displayName)
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                        if work.rating.count > 0 {
                            Image(systemName: "star.fill")
                                .font(.system(size: 11))
                                .foregroundStyle(palette.warning.color)
                            Text(InkFormatters.formatRating(work.rating))
                                .bentoType(.caption)
                                .foregroundStyle(palette.warning.color)
                        }
                    }
                    if !work.metadata.description.isEmpty {
                        Text(work.metadata.description.trimmingCharacters(in: .whitespacesAndNewlines))
                            .bentoType(.caption)
                            .foregroundStyle(palette.textMuted.color)
                            .lineLimit(3)
                    }
                }
            }
        }
    }

    private func reloadAll(force: Bool) async {
        let disc = context.discoverRepository
        let wType = workType
        async let recTask = try? disc.listRecommended(type: wType)
        async let tagsTask = try? disc.listTags(force: force)
        await reloadWorksOnly()
        recommendations = await recTask?.entries ?? []
        if let loadedTags = await tagsTask {
            tags = loadedTags.tags
        }
    }

    private func reloadWorksOnly() async {
        generation += 1
        let request = generation
        let filters = query
        loadingMore = false
        nextCursor = nil
        if loadedQuery != filters { works = [] }
        loading = works.isEmpty
        errorMessage = nil
        isOfflineBanner = !context.downloadManager.isNetworkConnected()
        do {
            let res = try await context.discoverRepository.listWorks(
                type: workType,
                tag: selectedTag.nilIfBlank,
                sortBy: sortBy,
                includeAiFull: includeAiFull
            )
            guard request == generation, filters == query else { return }
            loadedQuery = filters
            works = res.works
            nextCursor = res.nextCursor
            await context.reconcileAudience(res.works)
        } catch {
            guard request == generation, filters == query else { return }
            works = []
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func loadMore(cursor: String) async {
        guard !loadingMore, loadedQuery == query, cursor == nextCursor else { return }
        let request = generation
        defer { if request == generation { loadingMore = false } }
        loadingMore = true
        if let res = try? await context.discoverRepository.listWorks(
            type: workType,
            tag: selectedTag.nilIfBlank,
            sortBy: sortBy,
            includeAiFull: includeAiFull,
            cursor: cursor
        ) {
            guard request == generation, loadedQuery == query, cursor == nextCursor else { return }
            var existingIDs = Set(works.map(\.id))
            let appended = res.works.filter { existingIDs.insert($0.id).inserted }
            works.append(contentsOf: appended)
            nextCursor = res.nextCursor
            await context.reconcileAudience(res.works)
        }
    }
}

// MARK: - Search Screen

struct InkSearchView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.scenePhase) private var phase
    let context: InkAppContext
    let initialType: String?

    @State private var queryText = ""
    @State private var searchGeneration = 0
    @State private var submittedQuery = ""
    @State private var typeScope = "ALL"
    @State private var results: [InkWorkSummaryDTO] = []
    @State private var nextCursor: String?
    @State private var hotTags: [InkTagItemDTO] = []
    @State private var loading = false
    @State private var loadingMore = false
    @State private var errorMessage: String?

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader("搜索作品")

            VStack(spacing: 10) {
                HStack(spacing: 8) {
                    HStack(spacing: 6) {
                        Image(systemName: "magnifyingglass")
                            .foregroundStyle(palette.textMuted.color)
                        TextField("书名、简介或题材标签…", text: $queryText)
                            .submitLabel(.search)
                            .onSubmit {
                                Task { await executeSearch(queryText, scope: typeScope) }
                            }
                        if !queryText.isEmpty {
                            Button {
                                queryText = ""
                                searchGeneration += 1
                                submittedQuery = ""
                                results = []
                            } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundStyle(palette.textMuted.color)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                            .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                    )

                    Button("搜索") {
                        Task { await executeSearch(queryText, scope: typeScope) }
                    }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(queryText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                Picker("作品类型", selection: $typeScope) {
                    Text("全部").tag("ALL")
                    Text("小说").tag("MANUSCRIPT")
                    Text("漫画").tag("GALLERY")
                }
                .pickerStyle(.segmented)
            }
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.vertical, 10)

            if submittedQuery.isEmpty {
                BentoListPage("") {
                    let history = context.localStore.searchHistory
                    if !history.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text("最近搜索").bentoType(.sectionTitle)
                                Spacer()
                                Button("清空") {
                                    context.localStore.clearSearchHistory()
                                }
                                .bentoType(.caption)
                                .foregroundStyle(palette.textMuted.color)
                            }
                            let cols = [GridItem(.adaptive(minimum: 84), spacing: 8)]
                            LazyVGrid(columns: cols, alignment: .leading, spacing: 8) {
                                ForEach(history, id: \.self) { term in
                                    Button {
                                        queryText = term
                                        Task { await executeSearch(term, scope: typeScope) }
                                    } label: {
                                        Text(term)
                                            .bentoType(.caption)
                                            .lineLimit(1)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 6)
                                            .frame(maxWidth: .infinity)
                                            .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }

                    if !hotTags.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("热门题材").bentoType(.sectionTitle)
                            let cols = [GridItem(.adaptive(minimum: 88), spacing: 8)]
                            LazyVGrid(columns: cols, alignment: .leading, spacing: 8) {
                                ForEach(Array(hotTags.prefix(16))) { tag in
                                    Button {
                                        queryText = tag.name
                                        Task { await executeSearch(tag.name, scope: typeScope) }
                                    } label: {
                                        Text("#\(tag.name)")
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.accent.color)
                                            .lineLimit(1)
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 6)
                                            .frame(maxWidth: .infinity)
                                            .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }
                }
            } else {
                BentoListPage("", onRefresh: {
                    await executeSearch(submittedQuery, scope: typeScope)
                }) {
                    if loading {
                        BentoLoadingView("正在搜索…")
                    } else if let errorMessage, results.isEmpty {
                        BentoErrorState(title: "搜索失败", message: errorMessage) {
                            Task { await executeSearch(submittedQuery, scope: typeScope) }
                        }
                    } else if results.isEmpty {
                        BentoEmptyState(
                            symbol: "magnifyingglass",
                            title: "未找到「\(submittedQuery)」相关作品",
                            message: "换个关键词或切换「全部」分类试试。"
                        )
                    } else {
                        if let errorMessage {
                            Text(errorMessage).foregroundStyle(palette.danger.color)
                        }
                        ForEach(results) { work in
                            NavigationLink(value: InkRoute.workDetail(work.id)) {
                                InkWorkListRow(
                                    work: work,
                                    endpoints: context.endpoints,
                                    mediaIndex: context.offlineStorage.mediaIndex
                                )
                            }
                            .buttonStyle(BentoCardButtonStyle())
                        }
                        if let cursor = nextCursor, !cursor.isEmpty {
                            if loadingMore {
                                BentoPaginationFooter(.loading)
                            } else {
                                Button("加载更多") {
                                    Task { await loadMore(cursor: cursor) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle())
                            }
                        }
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task {
            if let initialType = initialType?.nilIfBlank {
                typeScope = initialType
            }
            if let loaded = try? await context.discoverRepository.listTags() {
                hotTags = loaded.tags
            }
        }
        .onChange(of: phase) { _, phase in
            if phase == .active && !submittedQuery.isEmpty {
                Task { await executeSearch(submittedQuery, scope: typeScope) }
            }
        }
        .onChange(of: typeScope) { _, next in
            if !submittedQuery.isEmpty {
                Task { await executeSearch(submittedQuery, scope: next) }
            }
        }
    }

    private func executeSearch(_ rawTerm: String, scope: String) async {
        guard let clean = rawTerm.nilIfBlank else { return }
        searchGeneration += 1
        let generation = searchGeneration
        results = []
        nextCursor = nil
        loadingMore = false
        submittedQuery = clean
        context.localStore.recordSearchQuery(clean)
        loading = true
        errorMessage = nil
        let effectiveType = (scope == "ALL") ? nil : scope
        do {
            let res = try await context.discoverRepository.listWorks(
                type: effectiveType,
                q: clean,
                sortBy: "updated"
            )
            guard generation == searchGeneration else { return }
            results = res.works
            nextCursor = res.nextCursor
            await context.reconcileAudience(res.works)
        } catch {
            guard generation == searchGeneration else { return }
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func loadMore(cursor: String) async {
        guard !loadingMore, !loading, cursor == nextCursor else { return }
        let generation = searchGeneration
        errorMessage = nil
        loadingMore = true
        let effectiveType = (typeScope == "ALL") ? nil : typeScope
        do {
            let res = try await context.discoverRepository.listWorks(
                type: effectiveType, q: submittedQuery, sortBy: "updated", cursor: cursor
            )
            guard generation == searchGeneration else { return }
            var existing = Set(results.map(\.id))
            results.append(contentsOf: res.works.filter { existing.insert($0.id).inserted })
            nextCursor = res.nextCursor
            await context.reconcileAudience(res.works)
        } catch {
            guard generation == searchGeneration else { return }
            errorMessage = InkErrorMapper.describe(error)
        }
        loadingMore = false
    }
}

// MARK: - Author Page Screen

struct InkAuthorView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.scenePhase) private var phase
    let context: InkAppContext
    let authorID: Int

    @State private var page: InkAuthorPageDTO?
    @State private var loading = true
    @State private var loadingMore = false
    @State private var errorMessage: String?
    @State private var followBusy = false

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader(page?.author.displayName ?? "作者主页")

            BentoListPage("", onRefresh: { await loadAuthor() }) {
                if loading && page == nil {
                    BentoLoadingView("正在加载作者信息…")
                } else if let errorMessage, page == nil {
                    BentoErrorState(title: "作者信息加载失败", message: errorMessage) {
                        Task { await loadAuthor() }
                    }
                } else if let page {
                    BentoCard {
                        HStack(spacing: BentoSpacing.gap) {
                            BentoAsyncImage(
                                url: context.endpoints.resolveMediaURL(page.author.avatarURL),
                                fallbackSymbol: "person.fill"
                            )
                            .frame(width: 52, height: 52)
                            .clipShape(Circle())

                            VStack(alignment: .leading, spacing: 3) {
                                Text(page.author.displayName)
                                    .bentoType(.sectionTitle)
                                Text("\(page.works.count) 部公开作品 · \(page.followers) 人关注")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            Spacer()
                            if context.activeUserID != Int64(authorID) {
                                if page.following {
                                    Button("已关注") {
                                        Task { await toggleFollow() }
                                    }
                                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                                    .disabled(followBusy)
                                } else {
                                    Button("关注") {
                                        Task { await toggleFollow() }
                                    }
                                    .buttonStyle(BentoButtonStyle(compact: true))
                                    .disabled(followBusy)
                                }
                            }
                        }
                    }

                    if page.works.isEmpty {
                        BentoEmptyState(
                            symbol: "book.closed",
                            title: "暂无可见作品",
                            message: "该作者尚未公开发布作品。"
                        )
                    } else {
                        ForEach(page.works) { work in
                            NavigationLink(value: InkRoute.workDetail(work.id)) {
                                InkWorkListRow(
                                    work: work,
                                    endpoints: context.endpoints,
                                    mediaIndex: context.offlineStorage.mediaIndex
                                )
                            }
                            .buttonStyle(BentoCardButtonStyle())
                        }
                        if let cursor = page.nextCursor, !cursor.isEmpty {
                            if loadingMore {
                                BentoPaginationFooter(.loading)
                            } else {
                                Button("加载更多") {
                                    Task { await loadMore(cursor: cursor) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle())
                            }
                        }
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await loadAuthor() }
        .onChange(of: phase) { _, phase in
            if phase == .active && !loading { Task { await loadAuthor() } }
        }
    }

    private func loadAuthor() async {
        loading = page == nil
        errorMessage = nil
        do {
            page = try await context.discoverRepository.getAuthorPage(authorID: authorID)
            await context.reconcileAudience(page?.works ?? [])
        } catch {
            page = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func loadMore(cursor: String) async {
        guard !loadingMore, !loading, page?.nextCursor == cursor else { return }
        loadingMore = true
        if let more = try? await context.discoverRepository.getAuthorPage(authorID: authorID, cursor: cursor),
           var cur = page, cur.nextCursor == cursor {
            var existing = Set(cur.works.map(\.id))
            cur.works.append(contentsOf: more.works.filter { existing.insert($0.id).inserted })
            cur.nextCursor = more.nextCursor
            page = cur
            await context.reconcileAudience(more.works)
        }
        loadingMore = false
    }

    private func toggleFollow() async {
        guard context.session.isSignedIn else {
            await context.session.signIn()
            return
        }
        guard let cur = page else { return }
        followBusy = true
        let next = !cur.following
        if let res = try? await context.discoverRepository.toggleFollowAuthor(authorID: authorID, follow: next) {
            var updated = cur
            let delta = (cur.following == res.following) ? 0 : (res.following ? 1 : -1)
            updated.following = res.following
            updated.followers = max(0, cur.followers + delta)
            page = updated
        }
        followBusy = false
    }
}
#endif
