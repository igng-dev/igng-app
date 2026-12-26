#if os(iOS)
import IGNGCore
import SwiftUI

public struct McWikiCatalogView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var catalog: McWikiCatalogResponse?
    @State private var searchQuery = ""
    @State private var selectedGroupID: String?
    @State private var bookmarkedIDs: [Int] = []
    @State private var recentIDs: [Int] = []
    @State private var progressMap: [Int: McWikiReadingProgress] = [:]
    @State private var loading = true
    @State private var errorMessage: String?

    public init(services: McServices) {
        self.services = services
    }

    private var pagesByID: [Int: McWikiPageSummary] {
        Dictionary((catalog?.pages ?? []).map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
    }

    public var body: some View {
        let groups = catalog?.groups ?? []
        let trimmedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let searchMatches = trimmedQuery.isEmpty ? [] : (catalog?.pages ?? []).filter {
            $0.title.lowercased().contains(trimmedQuery) ||
            ($0.summary?.lowercased().contains(trimmedQuery) == true) ||
            $0.path.lowercased().contains(trimmedQuery)
        }
        let visibleGroups = selectedGroupID == nil ? groups : groups.filter { $0.id == selectedGroupID }
        let continuePage = recentIDs.compactMap { pagesByID[$0] }.first ?? catalog?.knowledgeBase?.rootPage

        BentoListPage(
            "",
            onRefresh: { await load(force: true) },
            header: {
                VStack(alignment: .leading, spacing: BentoSpacing.small) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(catalog?.knowledgeBase?.name.isEmpty == false ? (catalog?.knowledgeBase?.name ?? "IGNGmc 百科") : "IGNGmc 百科")
                                .bentoType(.pageTitle)
                                .accessibilityAddTraits(.isHeader)
                            let count = catalog?.pages.count ?? 0
                            Text(count > 0 ? "共 \(count) 篇官方教程与玩法指南" : "官方教程与玩法指南")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                        Spacer(minLength: 0)
                        if let root = catalog?.knowledgeBase?.rootPage {
                            NavigationLink(value: McRoute.wikiArticle(pageID: root.id, resumeProgress: false)) {
                                Text("新手起步")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textPrimary.color)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.sm, style: .continuous))
                                    .overlay(RoundedRectangle(cornerRadius: BentoRadius.sm, style: .continuous).strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    McSearchField($searchQuery, placeholder: "搜索教程、指令、领地或插件说明…")

                    if !groups.isEmpty && trimmedQuery.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: BentoSpacing.small) {
                                groupFilterChip("全部", id: nil)
                                ForEach(groups) { g in
                                    groupFilterChip(g.title, id: g.id)
                                }
                            }
                        }
                    }
                }
            }
        ) {
            if loading && catalog == nil {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, catalog == nil {
                BentoErrorState(title: "百科目录暂时不可用", message: errorMessage) {
                    Task { await load(force: true) }
                }
            } else if !trimmedQuery.isEmpty {
                if searchMatches.isEmpty {
                    BentoEmptyState(symbol: "doc.text.magnifyingglass", title: "没有找到相关教程", message: "试试搜索其他关键词。")
                } else {
                    ForEach(searchMatches) { page in
                        wikiPageRow(page)
                    }
                }
            } else {
                if let continuePage, selectedGroupID == nil {
                    let progress = progressMap[continuePage.id]
                    McRouteLink(route: .wikiArticle(pageID: continuePage.id, resumeProgress: progress != nil)) {
                        BentoCard {
                            HStack {
                                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                                    Text(recentIDs.contains(continuePage.id) ? "继续阅读" : "推荐入门")
                                        .bentoType(.badge)
                                        .foregroundStyle(palette.accent.color)
                                    Text(continuePage.title).bentoType(.cardTitle)
                                    if let progress {
                                        Text("上次阅读至 \(progress.progressPercent)%")
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                    }
                                }
                                Spacer(minLength: 0)
                                Image(systemName: "book.pages")
                                    .font(.title3)
                                    .foregroundStyle(palette.accent.color)
                            }
                        }
                    }
                }

                let bookmarkedPages = bookmarkedIDs.compactMap { pagesByID[$0] }
                if !bookmarkedPages.isEmpty && selectedGroupID == nil {
                    Text("我的收藏（\(bookmarkedPages.count)）").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(bookmarkedPages) { page in
                        wikiPageRow(page, bookmarked: true)
                    }
                }

                ForEach(visibleGroups) { group in
                    Text(group.title).bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(group.pages) { page in
                        wikiPageRow(page, bookmarked: bookmarkedIDs.contains(page.id))
                    }
                }
            }
        }
        .task {
            syncLocalState()
            await load(force: false)
        }
        .onAppear {
            syncLocalState()
        }
    }

    private func groupFilterChip(_ title: String, id: String?) -> some View {
        let active = selectedGroupID == id
        return Button(title) {
            selectedGroupID = id
        }
        .bentoType(.caption)
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .foregroundStyle(active ? palette.accent.color : palette.textSecondary.color)
        .background(active ? palette.accentSoft.color : palette.tile.color, in: Capsule())
        .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
    }

    private func wikiPageRow(_ page: McWikiPageSummary, bookmarked: Bool = false) -> some View {
        McRouteLink(route: .wikiArticle(pageID: page.id, resumeProgress: false)) {
            BentoCard {
                HStack {
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        HStack(spacing: BentoSpacing.tight) {
                            Text(page.title).bentoType(.cardTitle)
                            if bookmarked {
                                Image(systemName: "bookmark.fill")
                                    .font(.caption)
                                    .foregroundStyle(palette.accent.color)
                            }
                        }
                        if let summary = page.summary, !summary.isEmpty {
                            Text(summary).bentoType(.caption).foregroundStyle(palette.textSecondary.color).lineLimit(2)
                        } else if let updated = page.updatedAt {
                            Text("更新于 \(IgngFormatters.relativeTime(updated)) · v\(page.currentVersion)")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                }
            }
        }
    }

    private func syncLocalState() {
        bookmarkedIDs = services.localStore.bookmarkedWikiIDs()
        recentIDs = services.localStore.recentWikiIDs()
        progressMap = services.localStore.wikiProgressMap()
    }

    private func load(force: Bool) async {
        loading = catalog == nil
        errorMessage = nil
        do {
            let kb = services.bootstrapStore.bootstrap?.features.wikiDefaultKb ?? "IGNGmc"
            catalog = try await services.wiki.fetchCatalog(kb: kb, force: force)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McWikiArticleView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let pageID: Int

    @State private var activePageID: Int
    @State private var requestID = UUID()
    @State private var resumeProgress: Bool
    @State private var detail: McWikiPageDetail?
    @State private var catalog: McWikiCatalogResponse?
    @State private var isBookmarked = false
    @State private var showDirectorySheet = false
    @State private var showTocSheet = false
    @State private var loading = true
    @State private var errorMessage: String?

    public init(services: McServices, pageID: Int, resumeProgress: Bool = false) {
        _resumeProgress = State(initialValue: resumeProgress)
        self.services = services
        self.pageID = pageID
        _activePageID = State(initialValue: pageID)
    }

    private var headings: [(index: Int, text: String)] {
        guard let content = detail?.content else { return [] }
        return MarkdownParser.parse(content).enumerated().compactMap { idx, block in
            if case .heading(_, let text) = block { return (idx, text) }
            return nil
        }
    }

    public var body: some View {
        ScrollViewReader { proxy in
            article(proxy)
        }
    }

    private func article(_ proxy: ScrollViewProxy) -> some View {
        McSubpageScaffold(
            title: detail?.title ?? "百科文章",
            subtitle: detail?.updatedAt.map { "更新于 \(IgngFormatters.shortDateTime($0)) · v\(detail?.currentVersion ?? 1)" },
            onRefresh: { await load(force: true) },
            trailing: {
                HStack(spacing: BentoSpacing.tight) {
                    if !headings.isEmpty {
                        Button {
                            showTocSheet = true
                        } label: {
                            Image(systemName: "list.bullet")
                                .frame(width: 34, height: 34)
                                .background(palette.tile.color, in: Circle())
                        }
                        .accessibilityLabel("文章大纲")
                    }
                    Button {
                        showDirectorySheet = true
                    } label: {
                        Image(systemName: "book")
                            .frame(width: 34, height: 34)
                            .background(palette.tile.color, in: Circle())
                    }
                    .accessibilityLabel("百科目录")
                    Button {
                        let next = services.localStore.toggleWikiBookmark(activePageID)
                        isBookmarked = next.contains(activePageID)
                    } label: {
                        Image(systemName: isBookmarked ? "bookmark.fill" : "bookmark")
                            .foregroundStyle(isBookmarked ? palette.accent.color : palette.textPrimary.color)
                            .frame(width: 34, height: 34)
                            .background(palette.tile.color, in: Circle())
                    }
                    .disabled(detail?.id != activePageID)
                    .accessibilityLabel(isBookmarked ? "取消收藏" : "收藏文章")
                }
            }
        ) {
            if loading && detail == nil {
                BentoSkeletonCard(lines: 6)
            } else if let errorMessage, detail == nil {
                BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
            } else if let detail {
                BentoCard {
                    BentoMarkdownView(detail.content, endpoints: services.wiki.http.endpoints)
                }
                .id(detail.id)
                .onAppear {
                    guard resumeProgress, detail.id == pageID else { return }
                    let ratio = services.localStore.wikiProgressMap()[pageID]?.progressRatio ?? 0
                    proxy.scrollTo(pageID, anchor: UnitPoint(x: 0.5, y: ratio))
                    resumeProgress = false
                }
                .onGeometryChange(for: Int?.self) { geometry in
                    guard let viewport = geometry.bounds(of: .scrollView) else { return nil }
                    let extent = geometry.size.height - viewport.height
                    guard extent > 0 else { return nil }
                    return Int((100 * min(1, max(0, viewport.minY / extent))).rounded())
                } action: { percent in
                    if let percent, percent > 0, activePageID == detail.id {
                        services.localStore.saveWikiProgress(pageID: detail.id, ratio: Double(percent) / 100)
                    }
                }

                if let pages = catalog?.pages,
                   let idx = pages.firstIndex(where: { $0.id == activePageID }) {
                    HStack(spacing: BentoSpacing.small) {
                        if idx > 0 {
                            let prev = pages[idx - 1]
                            Button("← \(prev.title)") {
                                navigate(to: prev.id)
                            }
                            .buttonStyle(BentoSecondaryButtonStyle())
                        }
                        if idx + 1 < pages.count {
                            let next = pages[idx + 1]
                            Button("\(next.title) →") {
                                navigate(to: next.id)
                            }
                            .buttonStyle(BentoSecondaryButtonStyle())
                        }
                    }
                }
            }
        }
        .task(id: activePageID) {
            await load(force: false)
        }
        .sheet(isPresented: $showTocSheet) {
            NavigationStack {
                List(headings, id: \.index) { item in
                    Text(item.text).bentoType(.bodyMedium)
                }
                .navigationTitle("文章大纲")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭") { showTocSheet = false }
                    }
                }
            }
        }
        .sheet(isPresented: $showDirectorySheet) {
            NavigationStack {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: BentoSpacing.small) {
                        ForEach(catalog?.groups ?? []) { group in
                            Text(group.title).bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                            ForEach(group.pages) { page in
                                Button {
                                    navigate(to: page.id)
                                    showDirectorySheet = false
                                } label: {
                                    BentoCard(soft: page.id != activePageID) {
                                        HStack {
                                            Text(page.title).bentoType(.bodyMedium)
                                            Spacer()
                                            if page.id == activePageID {
                                                Image(systemName: "checkmark").foregroundStyle(palette.accent.color)
                                            }
                                        }
                                    }
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(BentoSpacing.inset)
                }
                .background(palette.canvas.color.ignoresSafeArea())
                .navigationTitle("切换教程")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭") { showDirectorySheet = false }
                    }
                }
            }
        }
    }

    private func navigate(to id: Int) {
        guard id != activePageID else { return }
        detail = nil
        isBookmarked = false
        resumeProgress = false
        errorMessage = nil
        loading = true
        requestID = UUID()
        activePageID = id
    }

    private func load(force: Bool) async {
        let id = activePageID
        let request = UUID()
        requestID = request
        loading = detail == nil
        errorMessage = nil
        defer { if request == requestID { loading = false } }
        do {
            let kb = services.bootstrapStore.bootstrap?.features.wikiDefaultKb ?? "IGNGmc"
            async let pageTask = services.wiki.fetchPage(pageID: id, kb: kb, force: force)
            async let catTask = services.wiki.fetchCatalog(kb: kb, force: false)
            let page = try await pageTask
            guard requestID == request, id == activePageID else { return }
            guard page.id == id else { throw URLError(.badServerResponse) }
            detail = page
            isBookmarked = services.localStore.bookmarkedWikiIDs().contains(id)
            services.localStore.recordWikiVisit(id)
            let nextCatalog = try? await catTask
            if requestID == request, let nextCatalog { catalog = nextCatalog }
        } catch {
            guard requestID == request, id == activePageID else { return }
            errorMessage = McErrorMapper.message(for: error)
        }
    }
}
#endif
