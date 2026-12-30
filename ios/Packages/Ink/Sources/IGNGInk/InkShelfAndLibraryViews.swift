#if os(iOS)
import IGNGCore
import SwiftUI

// MARK: - Tab 0: Aggregated Bookshelf Screen

struct InkShelfTabView: View {
    private enum ShelfFilter: String, CaseIterable, Identifiable {
        case all = "我的收藏"
        case owned = "我的作品"
        case invited = "受邀作品"
        case downloaded = "已下载"
        case updated = "有更新"
        case novel = "小说"
        case comic = "漫画"

        var id: String { rawValue }
        var isPersonal: Bool { self == .owned || self == .invited }
    }

    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHaptics) private var haptics
    @Environment(BentoTabRouter.self) private var tabRouter
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var library: InkLibraryDTO?
    @State private var libraryRequest = 0
    @State private var loading = false
    @State private var errorMessage: String?
    @State private var filter: ShelfFilter = .all
    @State private var manageMode = false
    @State private var selectedIDs: Set<Int> = []
    @State private var batchBusy = false
    @State private var showUpdatesSheet = false
    @State private var actionBook: InkLibraryFavoriteDTO?
    @State private var downloadPickerWork: InkWorkDetailDTO?

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    private var localHistory: [InkLocalReadRecord] {
        context.localStore.localReadHistory(userID: context.activeUserID)
    }

    private var offlineWorks: [InkOfflineWorkSummary] {
        context.downloadManager.catalog.values.sorted { $0.updatedAtMs > $1.updatedAtMs }
    }

    var body: some View {
        let favorites = isAuthenticated ? (library?.favorites ?? []) : []
        let owned = isAuthenticated ? (library?.ownedWorks ?? []) : []
        let invited = isAuthenticated ? (library?.invitedWorks ?? []) : []
        let cloudProgress = isAuthenticated ? (library?.progress ?? []) : []
        let followingUpdates = isAuthenticated ? (library?.followingUpdates ?? []) : []
        let progressByWork = Dictionary(cloudProgress.map { ($0.work.id, $0) }, uniquingKeysWith: { a, _ in a })
        let localByWork = Dictionary(localHistory.map { ($0.workID, $0) }, uniquingKeysWith: { a, _ in a })
        let updatedCount = favorites.filter { $0.hasUpdate && $0.available }.count
        let viewMode = context.localStore.preferences.shelfViewMode
        let isOffline = !context.downloadManager.isNetworkConnected()

        let visibleBooks: [InkLibraryFavoriteDTO] = {
            switch filter {
            case .all:
                return favorites
            case .owned:
                return owned
            case .invited:
                return invited
            case .downloaded:
                return favorites.filter { context.downloadManager.catalog[$0.id] != nil }
            case .updated:
                return favorites.filter { $0.hasUpdate && $0.available }
            case .novel:
                return favorites.filter { !$0.isGallery }
            case .comic:
                return favorites.filter(\.isGallery)
            }
        }()

        VStack(spacing: 0) {
            shelfTopBar(favorites: visibleBooks, viewMode: viewMode)

            BentoListPage(
                "",
                onRefresh: { await refreshShelf(force: true) }
            ) {
                if isOffline {
                    BentoOfflineBanner {
                        Task { await refreshShelf(force: true) }
                    }
                }

                if context.session.activeAccount != nil && context.session.authStatus.requiresReauth {
                    BentoSessionBanner(
                        message: "登录会话已过期，重新授权后即可继续同步云端书架与阅读进度"
                    ) {
                        Task { await context.session.signIn() }
                    }
                } else if !context.session.isSignedIn {
                    BentoCard {
                        HStack(spacing: BentoSpacing.gap) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text("登录同步云端书架")
                                    .bentoType(.bodyMedium)
                                Text("跨设备保存追更红点、章节进度与 30 天阅读统计")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            Spacer(minLength: 4)
                            Button("登录") {
                                Task { await context.session.signIn() }
                            }
                            .buttonStyle(BentoButtonStyle(compact: true))
                        }
                    }
                }

                if !manageMode,
                   let hero = resolveContinueHero(localByWork: localByWork) {
                    continueReadingCard(hero)
                }

                if !manageMode, !followingUpdates.isEmpty {
                    Button {
                        showUpdatesSheet = true
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "sparkles")
                                .foregroundStyle(palette.accent.color)
                            Text("关注作者最近更新了 \(followingUpdates.count) 部作品")
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption)
                                .foregroundStyle(palette.accent.color)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

                if isAuthenticated {
                    shelfFilters(ownedCount: owned.count, invitedCount: invited.count,
                                 updatedCount: updatedCount, downloadedCount: offlineWorks.count)
                }
            } content: {
                if isAuthenticated {
                    if loading && library == nil {
                        BentoSkeletonCard(lines: 3)
                        BentoSkeletonCard(lines: 3)
                    } else if let errorMessage, library == nil && offlineWorks.isEmpty {
                        BentoErrorState(title: "书架加载失败", message: errorMessage) {
                            Task { await refreshShelf(force: true) }
                        }
                    } else if filter == .downloaded && visibleBooks.isEmpty && !offlineWorks.isEmpty {
                        offlineBooksSection(offlineWorks, localByWork: localByWork)
                    } else if visibleBooks.isEmpty {
                        emptyShelfCard(isFiltered: filter != .all)
                        if filter == .all && !offlineWorks.isEmpty {
                            offlineBooksSection(offlineWorks, localByWork: localByWork)
                        }
                    } else if viewMode == .grid {
                        let cols = Array(repeating: GridItem(.flexible(), spacing: BentoSpacing.gap, alignment: .top), count: 3)
                        LazyVGrid(columns: cols, spacing: BentoSpacing.inset) {
                            ForEach(visibleBooks) { fav in
                                shelfGridCell(
                                    fav,
                                    cloudProgress: progressByWork[fav.id],
                                    localRecord: localByWork[fav.id]
                                )
                            }
                        }
                    } else {
                        ForEach(visibleBooks) { fav in
                            shelfListRow(
                                fav,
                                cloudProgress: progressByWork[fav.id],
                                localRecord: localByWork[fav.id]
                            )
                        }
                    }
                } else {
                    if !offlineWorks.isEmpty {
                        offlineBooksSection(offlineWorks, localByWork: localByWork)
                    } else {
                        emptyShelfCard(isFiltered: false)
                    }
                }
            }

            if manageMode && !filter.isPersonal {
                batchManageBottomBar(favorites: visibleBooks)
            }
        }
        .task(id: context.activeUserID) {
            await refreshShelf(force: false)
        }
        .bentoForegroundPolling(interval: .seconds(90), enabled: isAuthenticated) {
            await refreshShelf(force: false)
        }
        .sheet(isPresented: $showUpdatesSheet) {
            NavigationStack {
                BentoListPage("关注作者最近更新") {
                    ForEach(followingUpdates) { upd in
                        NavigationLink(value: InkRoute.workDetail(upd.id)) {
                            BentoCard {
                                Text(upd.title).bentoType(.cardTitle)
                                HStack {
                                    Text(upd.author.displayName)
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                    Spacer()
                                    Text(InkFormatters.relativeTime(upd.updatedAt))
                                        .bentoType(.meta)
                                        .foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                        .buttonStyle(BentoCardButtonStyle())
                        .simultaneousGesture(TapGesture().onEnded { showUpdatesSheet = false })
                    }
                }
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭") { showUpdatesSheet = false }
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
        .confirmationDialog(
            actionBook?.title ?? "作品操作",
            isPresented: Binding(get: { actionBook != nil }, set: { if !$0 { actionBook = nil } }),
            titleVisibility: .visible
        ) {
            if let book = actionBook {
                if book.available {
                    Button("继续阅读") {
                        openFavoriteToRead(book, progressByWork: progressByWork, localByWork: localByWork)
                    }
                    NavigationLink("查看作品详情", value: InkRoute.workDetail(book.id))
                }
                if book.available && book.visibility == "PUBLIC" && !book.limited {
                    Button("离线缓存章节") {
                        Task {
                            if let detail = try? await context.workRepository.getWorkDetail(workID: book.id) {
                                if detail.permitsOffline {
                                    downloadPickerWork = detail
                                } else {
                                    nav.showToast("该作品仅支持在线阅读", kind: .warning)
                                }
                            } else {
                                nav.showToast("无法读取章节目录，请检查网络", kind: .warning)
                            }
                        }
                    }
                }
                if !filter.isPersonal && book.available && book.hasUpdate {
                    Button("消除更新红点") {
                        Task {
                            _ = try? await context.libraryRepository.markSeen(workID: book.id)
                            await refreshShelf(force: false)
                        }
                    }
                }
                if !filter.isPersonal && favorites.contains(where: { $0.id == book.id }) {
                    Button("移出书架", role: .destructive) {
                        Task {
                            do {
                                _ = try await context.libraryRepository.setFavorite(workID: book.id, favorite: false)
                                library?.favorites.removeAll { $0.id == book.id }
                                nav.showToast("已移出书架", kind: .success)
                            } catch {
                                nav.showToast(InkErrorMapper.describe(error), kind: .error)
                            }
                        }
                    }
                }
                Button("取消", role: .cancel) {}
            }
        } message: {
            if let reason = actionBook?.statusReason?.nilIfBlank, actionBook?.available == false {
                Text(reason)
            }
        }
        .sheet(item: $downloadPickerWork) { detail in
            InkOfflineDownloadSheet(
                context: context,
                work: detail,
                currentNodeID: detail.position?.nodeID,
                onOpenDownloads: nil,
                onShowToast: { nav.showToast($0, kind: .success) },
                onDismiss: { downloadPickerWork = nil }
            )
        }
    }

    private func shelfFilters(ownedCount: Int, invitedCount: Int, updatedCount: Int, downloadedCount: Int) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(ShelfFilter.allCases) { chip in
                    let label: String = {
                        switch chip {
                        case .owned:
                            return "\(chip.rawValue) (\(ownedCount))"
                        case .invited:
                            return "\(chip.rawValue) (\(invitedCount))"
                        case .updated where updatedCount > 0:
                            return "\(chip.rawValue) (\(updatedCount))"
                        case .downloaded where downloadedCount > 0:
                            return "\(chip.rawValue) (\(downloadedCount))"
                        default:
                            return chip.rawValue
                        }
                    }()
                    let selected = filter == chip
                    Button {
                        guard !batchBusy else { return }
                        manageMode = false
                        selectedIDs.removeAll()
                        actionBook = nil
                        filter = chip
                    } label: {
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
            }
        }
    }

    @ViewBuilder
    private func shelfTopBar(favorites: [InkLibraryFavoriteDTO], viewMode: InkViewMode) -> some View {
        HStack(spacing: 10) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text(manageMode ? "已选 \(selectedIDs.count) 本" : "书架")
                    .bentoType(.pageTitle)
                if !manageMode && !favorites.isEmpty {
                    Text("\(favorites.count)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textMuted.color)
                }
            }
            Spacer()
            if manageMode {
                Button("全选") {
                    if selectedIDs.count == favorites.count {
                        selectedIDs.removeAll()
                    } else {
                        selectedIDs = Set(favorites.map(\.id))
                    }
                }
                .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                Button("完成") {
                    manageMode = false
                    selectedIDs.removeAll()
                }
                .buttonStyle(BentoButtonStyle(compact: true))
            } else {
                NavigationLink(value: InkRoute.search()) {
                    topIcon("magnifyingglass")
                }
                .buttonStyle(.plain)
                .accessibilityLabel("搜索作品")

                NavigationLink(value: InkRoute.downloads) {
                    topIcon(
                        "arrow.down.circle",
                        highlighted: context.downloadManager.hasActiveDownloads
                    )
                }
                .buttonStyle(.plain)
                .accessibilityLabel("离线下载")

                NavigationLink(value: InkRoute.history) {
                    topIcon("clock.arrow.circlepath")
                }
                .buttonStyle(.plain)
                .accessibilityLabel("阅读历史")

                Button {
                    let next: InkViewMode = (viewMode == .grid) ? .list : .grid
                    context.localStore.updatePreferences { $0.shelfViewMode = next }
                } label: {
                    topIcon(viewMode == .grid ? "list.bullet" : "square.grid.2x2")
                }
                .buttonStyle(.plain)
                .accessibilityLabel("切换书架视图")

                if !filter.isPersonal && !favorites.isEmpty {
                    Button {
                        manageMode = true
                        selectedIDs.removeAll()
                    } label: {
                        topIcon("checklist")
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("批量管理书架")
                }
            }
        }
        .padding(.horizontal, BentoSpacing.inset)
        .padding(.top, 10)
        .padding(.bottom, 4)
    }

    private func topIcon(_ symbol: String, highlighted: Bool = false) -> some View {
        Image(systemName: symbol)
            .font(.system(size: 16, weight: .medium))
            .foregroundStyle((highlighted ? palette.accent : palette.textPrimary).color)
            .frame(width: 36, height: 36)
            .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                    .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
            )
    }

    private struct ContinueHeroModel {
        let workID: Int
        let title: String
        let coverURL: String?
        let isGallery: Bool
        let chapterLabel: String
        let targetNodeID: String?
        let progressRatio: Double?
        let seconds: Int
        var delivery: InkMediaDeliveryDTO? = nil
        var audience: String? = nil
    }

    private func resolveContinueHero(
        localByWork: [Int: InkLocalReadRecord]
    ) -> ContinueHeroModel? {
        if isAuthenticated {
            guard let library else { return nil }
            // Local sync may advance a position, never restore permission or metadata.
            if let cloud = library.continueReading(localHistory: localHistory) {
                let localPending = localByWork[cloud.work.id].flatMap { $0.pendingSync ? $0 : nil }
                return ContinueHeroModel(
                    workID: cloud.work.id,
                    title: cloud.work.title,
                    coverURL: cloud.work.coverURL,
                    isGallery: cloud.work.isGallery,
                    chapterLabel: cloud.nodeTitle?.nilIfBlank ?? "继续阅读",
                    targetNodeID: localPending?.nodeID?.nilIfBlank ?? cloud.targetNodeID,
                    progressRatio: cloud.progressRatio,
                    seconds: max(cloud.seconds, localPending?.seconds ?? 0),
                    delivery: cloud.work.coverDelivery,
                    audience: cloud.work.audienceLabel
                )
            }
            return nil
        }
        if context.activeUserID == nil, let guest = localHistory.first {
            let ratio: Double? = {
                if guest.bookProgress > 0 { return guest.bookProgress }
                if let idx = guest.nodeIndex, let tot = guest.nodeTotal, tot > 0 {
                    return min(1.0, max(0.0, Double(idx) / Double(tot)))
                }
                return nil
            }()
            return ContinueHeroModel(
                workID: guest.workID,
                title: guest.title,
                coverURL: guest.coverURL,
                isGallery: guest.type == "GALLERY",
                chapterLabel: guest.nodeTitle?.nilIfBlank ?? "本机续读",
                targetNodeID: guest.nodeID,
                progressRatio: ratio,
                seconds: guest.seconds
            )
        }
        return nil
    }

    private func continueReadingCard(_ hero: ContinueHeroModel) -> some View {
        BentoCard {
            HStack(spacing: BentoSpacing.gap) {
                NavigationLink(value: InkRoute.workDetail(hero.workID)) {
                    InkCoverView(
                        workID: hero.workID,
                        coverURL: hero.coverURL,
                        mediaID: nil,
                        title: hero.title,
                        isGallery: hero.isGallery,
                        endpoints: context.endpoints,
                        mediaIndex: hero.audience == nil ? context.offlineStorage.mediaIndex : nil,
                        delivery: hero.delivery
                    )
                    .frame(width: 58)
                }
                .buttonStyle(.plain)

                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        InkBadge(text: "最近阅读", tone: .accent)
                        if hero.seconds > 0 {
                            Text(InkFormatters.formatDuration(hero.seconds))
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                    }
                    if let label = hero.audience { InkBadge(text: label, tone: .warning) }
                    Text(hero.title)
                        .bentoType(.cardTitle)
                        .lineLimit(1)
                    Text(hero.chapterLabel)
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                        .lineLimit(1)
                    if let ratio = hero.progressRatio {
                        ProgressView(value: min(1.0, max(0.02, ratio)))
                            .tint(palette.accent.color)
                    }
                }
                Spacer(minLength: 4)
                Button("继续读") {
                    nav.openReader(workID: hero.workID, nodeID: hero.targetNodeID, explicitNode: false)
                }
                .buttonStyle(BentoButtonStyle(compact: true))
            }
        }
    }

    private func shelfGridCell(
        _ fav: InkLibraryFavoriteDTO,
        cloudProgress: InkLibraryProgressDTO?,
        localRecord: InkLocalReadRecord?
    ) -> some View {
        let isDownloaded = fav.available && fav.audienceLabel == nil && context.downloadManager.catalog[fav.id] != nil
        let selected = selectedIDs.contains(fav.id)
        let progressText = shelfSubtitle(fav: fav, cloudProgress: cloudProgress, localRecord: localRecord)

        return Button {
            if manageMode {
                if selected { selectedIDs.remove(fav.id) } else { selectedIDs.insert(fav.id) }
            } else {
                openFavoriteToRead(
                    fav,
                    progressByWork: cloudProgress.map { [fav.id: $0] } ?? [:],
                    localByWork: localRecord.map { [fav.id: $0] } ?? [:]
                )
            }
        } label: {
            VStack(alignment: .leading, spacing: 5) {
                ZStack(alignment: .bottomTrailing) {
                    InkCoverView(
                        workID: fav.id,
                        coverURL: fav.available && (!manageMode || fav.coverDelivery?.display != "WARN_IMAGE") ? fav.coverURL : nil,
                        mediaID: nil,
                        title: fav.title,
                        isGallery: fav.isGallery,
                        endpoints: context.endpoints,
                        mediaIndex: isDownloaded ? context.offlineStorage.mediaIndex : nil,
                        cornerRadius: BentoRadius.sm,
                        topBadge: !fav.available ? "不可用" : (isDownloaded ? "已离线" : nil),
                        hasUpdateDot: fav.hasUpdate && fav.available,
                        delivery: fav.available && !manageMode ? fav.coverDelivery : nil
                    )
                    if manageMode {
                        Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                            .font(.title3)
                            .foregroundStyle((selected ? palette.accent : palette.textMuted).color)
                            .padding(6)
                    }
                }
                if fav.available, let label = fav.audienceLabel { InkBadge(text: label, tone: .warning) }
                Text(fav.title)
                    .bentoType(.bodyMedium)
                    .foregroundStyle(palette.textPrimary.color)
                    .lineLimit(1)
                Text(progressText)
                    .bentoType(.meta)
                    .foregroundStyle(palette.textSecondary.color)
                    .lineLimit(1)
            }
        }
        .buttonStyle(.plain)
        .contextMenu {
            if fav.available {
                Button("继续阅读") {
                    openFavoriteToRead(
                        fav,
                        progressByWork: cloudProgress.map { [fav.id: $0] } ?? [:],
                        localByWork: localRecord.map { [fav.id: $0] } ?? [:]
                    )
                }
            }
            Button("更多操作…") {
                actionBook = fav
            }
        }
    }

    private func shelfListRow(
        _ fav: InkLibraryFavoriteDTO,
        cloudProgress: InkLibraryProgressDTO?,
        localRecord: InkLocalReadRecord?
    ) -> some View {
        let isDownloaded = fav.available && fav.audienceLabel == nil && context.downloadManager.catalog[fav.id] != nil
        let selected = selectedIDs.contains(fav.id)
        let progressText = shelfSubtitle(fav: fav, cloudProgress: cloudProgress, localRecord: localRecord)

        return Button {
            if manageMode {
                if selected { selectedIDs.remove(fav.id) } else { selectedIDs.insert(fav.id) }
            } else {
                openFavoriteToRead(
                    fav,
                    progressByWork: cloudProgress.map { [fav.id: $0] } ?? [:],
                    localByWork: localRecord.map { [fav.id: $0] } ?? [:]
                )
            }
        } label: {
            BentoCard {
                HStack(spacing: BentoSpacing.gap) {
                    if manageMode {
                        Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                            .foregroundStyle((selected ? palette.accent : palette.textMuted).color)
                    }
                    InkCoverView(
                        workID: fav.id,
                        coverURL: fav.available && (!manageMode || fav.coverDelivery?.display != "WARN_IMAGE") ? fav.coverURL : nil,
                        mediaID: nil,
                        title: fav.title,
                        isGallery: fav.isGallery,
                        endpoints: context.endpoints,
                        mediaIndex: isDownloaded ? context.offlineStorage.mediaIndex : nil,
                        hasUpdateDot: fav.hasUpdate && fav.available,
                        delivery: fav.available && !manageMode ? fav.coverDelivery : nil
                    )
                    .frame(width: 56)

                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(fav.title)
                                .bentoType(.cardTitle)
                                .lineLimit(1)
                            if fav.hasUpdate && fav.available {
                                InkBadge(text: "有更新", tone: .danger)
                            } else if isDownloaded {
                                InkBadge(text: "已离线", tone: .success)
                            }
                        }
                        if fav.available, let label = fav.audienceLabel { InkBadge(text: label, tone: .warning) }
                        Text(fav.author?.displayName ?? InkFormatters.workTypeLabel(fav.type))
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(1)
                        Text(progressText)
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                            .lineLimit(1)
                    }
                    Spacer()
                    if !manageMode {
                        Button {
                            actionBook = fav
                        } label: {
                            Image(systemName: "ellipsis")
                                .foregroundStyle(palette.textSecondary.color)
                                .frame(width: 34, height: 34)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("更多操作")
                    }
                }
            }
        }
        .buttonStyle(BentoCardButtonStyle())
    }

    @ViewBuilder
    private func offlineBooksSection(
        _ items: [InkOfflineWorkSummary],
        localByWork: [Int: InkLocalReadRecord]
    ) -> some View {
        VStack(alignment: .leading, spacing: BentoSpacing.small) {
            Text("本机离线作品 (\(items.count))")
                .bentoType(.sectionTitle)
            ForEach(items) { summary in
                let unit = InkFormatters.episodeUnitLabel(summary.type)
                BentoCard {
                    HStack(spacing: BentoSpacing.gap) {
                        InkCoverView(
                            workID: summary.workID,
                            coverURL: summary.coverURL,
                            mediaID: summary.coverMediaID,
                            title: summary.title,
                            isGallery: summary.isGallery,
                            endpoints: context.endpoints,
                            mediaIndex: context.offlineStorage.mediaIndex,
                            topBadge: "离线"
                        )
                        .frame(width: 54)

                        VStack(alignment: .leading, spacing: 4) {
                            Text(summary.title).bentoType(.cardTitle).lineLimit(1)
                            Text("\(summary.authorName.nilIfBlank ?? "作者") · 已缓存 \(summary.downloadedNodeCount) \(unit)")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                                .lineLimit(1)
                            Text(InkFormatters.formatStorageSize(summary.totalBytes))
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        Spacer()
                        Button("阅读") {
                            Task {
                                let targetNode = await resolveOfflineStartNode(
                                    workID: summary.workID,
                                    localRecord: localByWork[summary.workID]
                                )
                                nav.openReader(workID: summary.workID, nodeID: targetNode, explicitNode: false)
                            }
                        }
                        .buttonStyle(BentoButtonStyle(compact: true))
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func emptyShelfCard(isFiltered: Bool) -> some View {
        BentoCard(soft: true) {
            VStack(spacing: BentoSpacing.small) {
                Image(systemName: "books.vertical")
                    .font(.system(size: 28))
                    .foregroundStyle(palette.textMuted.color)
                Text(isFiltered ? "当前筛选下暂无作品" : "还没有收藏作品")
                    .bentoType(.cardTitle)
                Text(isFiltered ? "切换其他分类查看作品。" : "你可以收藏喜欢的作品，或切换到「我的作品」「受邀作品」。")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
                    .multilineTextAlignment(.center)
                if !isFiltered {
                    HStack(spacing: BentoSpacing.small) {
                        Button("去逛小说") { tabRouter.select(1) }
                            .buttonStyle(BentoButtonStyle(compact: true))
                        Button("去逛漫画") { tabRouter.select(2) }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    }
                    .padding(.top, 4)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, BentoSpacing.small)
        }
    }

    private func batchManageBottomBar(favorites: [InkLibraryFavoriteDTO]) -> some View {
        VStack(spacing: 0) {
            BentoDivider()
            HStack(spacing: BentoSpacing.small) {
                Button("批量离线缓存") {
                    Task {
                        batchBusy = true
                        var queuedWorks = 0
                        let eligible = favorites.filter { $0.available && !$0.limited && $0.visibility == "PUBLIC" }
                        for wid in selectedIDs.intersection(eligible.map(\.id)) {
                            if let count = try? await context.downloadManager.enqueueUpdateForWork(workID: wid), count > 0 {
                                queuedWorks += 1
                            }
                        }
                        batchBusy = false
                        manageMode = false
                        selectedIDs.removeAll()
                        nav.showToast(queuedWorks > 0 ? "已为 \(queuedWorks) 部作品加入离线队列" : "暂无可新增的离线章节", kind: .success)
                    }
                }
                .buttonStyle(BentoSecondaryButtonStyle())
                .disabled(batchBusy || selectedIDs.isEmpty)

                Button("移出书架 (\(selectedIDs.count))") {
                    Task {
                        batchBusy = true
                        guard !filter.isPersonal else { batchBusy = false; return }
                        let targets = selectedIDs.intersection(favorites.map(\.id))
                        for wid in targets {
                            _ = try? await context.libraryRepository.setFavorite(workID: wid, favorite: false)
                        }
                        library?.favorites.removeAll { targets.contains($0.id) }
                        selectedIDs.removeAll()
                        manageMode = false
                        batchBusy = false
                        nav.showToast("已移出 \(targets.count) 部作品", kind: .success)
                    }
                }
                .buttonStyle(BentoButtonStyle())
                .disabled(batchBusy || selectedIDs.isEmpty)
            }
            .padding(BentoSpacing.inset)
            .background(palette.tile.color)
        }
    }

    private func shelfSubtitle(
        fav: InkLibraryFavoriteDTO,
        cloudProgress: InkLibraryProgressDTO?,
        localRecord: InkLocalReadRecord?
    ) -> String {
        if !fav.available {
            return fav.statusReason?.nilIfBlank ?? "暂不可阅读"
        }
        if fav.audienceLabel == nil, let local = localRecord, local.pendingSync, let title = local.nodeTitle?.nilIfBlank {
            return "读至 \(title)"
        }
        if let cloud = cloudProgress {
            if cloud.isFinished { return "已读完" }
            if let title = cloud.nodeTitle?.nilIfBlank { return "读至 \(title)" }
        }
        let unit = InkFormatters.episodeUnitLabel(fav.type)
        return fav.nodeCount > 0 ? "尚未开读 · 共 \(fav.nodeCount) \(unit)" : "尚未开读"
    }

    private func openFavoriteToRead(
        _ item: InkLibraryFavoriteDTO,
        progressByWork: [Int: InkLibraryProgressDTO],
        localByWork: [Int: InkLocalReadRecord]
    ) {
        guard item.available else {
            actionBook = item
            return
        }
        // The reader marks updates seen only after the warning has been accepted.
        let pendingLocalNode = localByWork[item.id].flatMap { $0.pendingSync ? $0.nodeID?.nilIfBlank : nil }
        let cloudNode = progressByWork[item.id]?.targetNodeID?.nilIfBlank
        let targetNode = pendingLocalNode ?? cloudNode ?? item.progressNodeID ?? item.firstNodeID
        nav.openReader(workID: item.id, nodeID: targetNode, explicitNode: false)
    }

    private func resolveOfflineStartNode(workID: Int, localRecord: InkLocalReadRecord?) async -> String? {
        let localNode = localRecord?.nodeID?.nilIfBlank
        let completed = context.downloadManager.completedNodesByWork[workID] ?? []
        if let localNode, (completed.isEmpty || completed.contains(localNode) || context.downloadManager.isNetworkConnected()) {
            return localNode
        }
        if let detail = await context.offlineStorage.readWorkDetail(workID: workID),
           let firstOffline = detail.readableDirectoryNodes().first(where: { completed.contains($0.id) })?.id {
            return firstOffline
        }
        return completed.first ?? localNode
    }

    private func refreshShelf(force: Bool) async {
        guard isAuthenticated else {
            library = nil
            loading = false
            return
        }
        libraryRequest += 1
        let request = libraryRequest
        loading = library == nil
        errorMessage = nil
        if force {
            await context.syncPendingLocalProgress()
            await context.syncPendingLocalBookmarks()
        }
        do {
            let snapshot = try await context.loadLibrary()
            guard libraryRequest == request, context.isCurrentAccount else { return }
            library = snapshot
            if let selected = actionBook {
                let rows = filter.isPersonal ? snapshot.personalWorks : snapshot.favorites
                actionBook = rows.first { $0.id == selected.id }
            }
            selectedIDs.formIntersection(snapshot.favorites.map(\.id))
            if let current = downloadPickerWork, snapshot.offlineExclusions.contains(current.id) { downloadPickerWork = nil }
        } catch {
            guard libraryRequest == request, context.isCurrentAccount else { return }
            library = nil
            actionBook = nil
            downloadPickerWork = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}

// MARK: - Reading History Screen

struct InkReadingHistoryView: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var library: InkLibraryDTO?
    @State private var libraryRequest = 0
    @State private var loading = false
    @State private var errorMessage: String?
    @State private var query = ""
    @State private var confirmClearAll = false

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    private var localHistory: [InkLocalReadRecord] {
        context.localStore.localReadHistory(userID: context.activeUserID)
    }

    var body: some View {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let cloudRows = (library?.progress ?? []).filter { q.isEmpty || $0.work.title.lowercased().contains(q) }
        let guestRows = context.activeUserID != nil ? [] : localHistory.filter { q.isEmpty || $0.title.lowercased().contains(q) }
        let localByWork = Dictionary(localHistory.map { ($0.workID, $0) }, uniquingKeysWith: { a, _ in a })
        let hasAny = isAuthenticated ? !cloudRows.isEmpty : !guestRows.isEmpty

        VStack(spacing: 0) {
            InkSubpageHeader("阅读历史") {
                if hasAny {
                    Button {
                        confirmClearAll = true
                    } label: {
                        Image(systemName: "trash")
                            .foregroundStyle(palette.textSecondary.color)
                            .frame(width: 36, height: 36)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("清空全部阅读历史")
                }
            }

            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundStyle(palette.textMuted.color)
                TextField("搜索阅读历史…", text: $query)
                if !query.isEmpty {
                    Button {
                        query = ""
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
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.top, 10)

            BentoListPage("", onRefresh: { await reload(force: true) }) {
                if isAuthenticated && loading && library == nil {
                    BentoLoadingView("正在加载阅读历史…")
                } else if let errorMessage, isAuthenticated && library == nil {
                    BentoErrorState(title: "读取历史失败", message: errorMessage) {
                        Task { await reload(force: true) }
                    }
                } else if !hasAny {
                    BentoEmptyState(
                        symbol: "clock.arrow.circlepath",
                        title: "暂无阅读历史",
                        message: "读过的作品会按最近阅读时间自动记录在这里。"
                    )
                } else if isAuthenticated {
                    ForEach(cloudRows) { row in
                        BentoCard {
                            HStack(spacing: BentoSpacing.gap) {
                                Button {
                                    if row.work.available {
                                        let pending = localByWork[row.work.id].flatMap { $0.pendingSync ? $0.nodeID?.nilIfBlank : nil }
                                        nav.openReader(workID: row.work.id, nodeID: pending ?? row.targetNodeID, explicitNode: false)
                                    } else {
                                        nav.showToast(row.work.statusReason?.nilIfBlank ?? "该作品当前受限", kind: .warning)
                                    }
                                } label: {
                                    HStack(spacing: BentoSpacing.gap) {
                                        InkCoverView(
                                            workID: row.work.id,
                                            coverURL: row.work.available ? row.work.coverURL : nil,
                                            mediaID: nil,
                                            title: row.work.title,
                                            isGallery: row.work.isGallery,
                                            endpoints: context.endpoints,
                                            mediaIndex: row.work.available && row.work.audienceLabel == nil ? context.offlineStorage.mediaIndex : nil,
                                            topBadge: row.work.available ? nil : "不可用",
                                            delivery: row.work.available ? row.work.coverDelivery : nil
                                        )
                                        .frame(width: 50)

                                        VStack(alignment: .leading, spacing: 4) {
                                            Text(row.work.title)
                                                .bentoType(.bodyMedium)
                                                .lineLimit(1)
                                            if row.work.available, let label = row.work.audienceLabel { InkBadge(text: label, tone: .warning) }
                                            let dur = row.seconds > 0 ? " · \(InkFormatters.formatDuration(row.seconds))" : ""
                                            Text(row.work.available ? "\(row.nodeTitle?.nilIfBlank ?? "开始阅读")\(dur)" : (row.work.statusReason ?? "已不可用"))
                                                .bentoType(.caption)
                                                .foregroundStyle(palette.textSecondary.color)
                                                .lineLimit(1)
                                            if row.work.available, let ratio = row.progressRatio {
                                                ProgressView(value: min(1.0, max(0.02, ratio)))
                                                    .tint(palette.accent.color)
                                            }
                                        }
                                        Spacer(minLength: 4)
                                    }
                                }
                                .buttonStyle(.plain)

                                Button {
                                    Task {
                                        guard let uid = context.activeUserID else { return }
                                        do {
                                            try await context.libraryRepository.removeHistoryItem(workID: row.work.id)
                                        } catch {
                                            nav.showToast(InkErrorMapper.describe(error), kind: .error)
                                            return
                                        }
                                        guard context.activeUserID == uid else { return }
                                        context.localStore.removeLocalReadRecord(workID: row.work.id, userID: uid)
                                        library?.progress.removeAll { $0.work.id == row.work.id }
                                    }
                                } label: {
                                    Image(systemName: "trash")
                                        .font(.caption)
                                        .foregroundStyle(palette.textMuted.color)
                                        .frame(width: 32, height: 32)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("移除该条历史")
                            }
                        }
                    }
                } else {
                    ForEach(guestRows) { row in
                        BentoCard {
                            HStack(spacing: BentoSpacing.gap) {
                                Button {
                                    nav.openReader(workID: row.workID, nodeID: row.nodeID, explicitNode: false)
                                } label: {
                                    HStack(spacing: BentoSpacing.gap) {
                                        InkCoverView(
                                            workID: row.workID,
                                            coverURL: row.coverURL,
                                            mediaID: nil,
                                            title: row.title,
                                            isGallery: row.type == "GALLERY",
                                            endpoints: context.endpoints,
                                            mediaIndex: context.offlineStorage.mediaIndex
                                        )
                                        .frame(width: 50)

                                        VStack(alignment: .leading, spacing: 4) {
                                            Text(row.title).bentoType(.bodyMedium).lineLimit(1)
                                            Text(row.nodeTitle?.nilIfBlank ?? "本机阅读记录")
                                                .bentoType(.caption)
                                                .foregroundStyle(palette.textSecondary.color)
                                                .lineLimit(1)
                                        }
                                        Spacer(minLength: 4)
                                    }
                                }
                                .buttonStyle(.plain)

                                Button {
                                    context.localStore.removeLocalReadRecord(workID: row.workID, userID: nil)
                                } label: {
                                    Image(systemName: "trash")
                                        .font(.caption)
                                        .foregroundStyle(palette.textMuted.color)
                                        .frame(width: 32, height: 32)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reload(force: false) }
        .alert("清空全部阅读历史？", isPresented: $confirmClearAll) {
            Button("确认清空", role: .destructive) {
                Task {
                    if isAuthenticated {
                        guard let uid = context.activeUserID else { return }
                        do {
                            try await context.libraryRepository.clearAllHistory()
                        } catch {
                            nav.showToast(InkErrorMapper.describe(error), kind: .error)
                            return
                        }
                        guard context.activeUserID == uid else { return }
                        context.localStore.clearLocalReadHistory(userID: uid)
                        library?.progress = []
                    } else {
                        context.localStore.clearLocalReadHistory(userID: nil)
                    }
                    nav.showToast("已清空阅读历史", kind: .success)
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("清空后无法恢复历史列表，但不会移出你在书架中的收藏作品。")
        }
    }

    private func reload(force: Bool) async {
        guard isAuthenticated else { return }
        libraryRequest += 1
        let request = libraryRequest
        loading = library == nil
        errorMessage = nil
        do {
            let snapshot = try await context.loadLibrary()
            guard libraryRequest == request, context.isCurrentAccount else { return }
            library = snapshot
        } catch {
            guard libraryRequest == request, context.isCurrentAccount else { return }
            library = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}

// MARK: - Offline Downloads Manager Screen

struct InkDownloadsView: View {
    private enum DownloadsFilter: String, CaseIterable, Identifiable {
        case all = "我的收藏"
        case owned = "我的作品"
        case invited = "受邀作品"
        case novel = "小说"
        case comic = "漫画"
        case updatable = "可更新"

        var id: String { rawValue }
    }

    private enum PendingMeteredAction: Identifiable {
        case resumeTask(Int)
        case updateWork(Int)
        case updateAll([Int])

        var id: String {
            switch self {
            case .resumeTask(let id): return "resume_\(id)"
            case .updateWork(let id): return "upd_\(id)"
            case .updateAll: return "upd_all"
            }
        }
    }

    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var filter: DownloadsFilter = .all
    @State private var checkingAll = false
    @State private var availableDeviceBytes: Int64 = 0
    @State private var confirmClearAll = false
    @State private var confirmDeleteWork: InkOfflineWorkSummary?
    @State private var manageChaptersWork: InkOfflineWorkSummary?
    @State private var pickerWorkDetail: InkWorkDetailDTO?
    @State private var pendingMetered: PendingMeteredAction?

    var body: some View {
        let works = context.downloadManager.catalog.values.sorted { $0.updatedAtMs > $1.updatedAtMs }
        let tasks = context.downloadManager.tasks.values.sorted { $0.updatedAtMs > $1.updatedAtMs }
        let updatableCount = works.filter(\.hasUpdate).count
        let totalBytes = works.reduce(Int64(0)) { $0 + $1.totalBytes }
        let wifiOnly = context.localStore.preferences.downloadWifiOnly
        let localHistory = context.localStore.localReadHistory(userID: context.activeUserID)
        let localByWork = Dictionary(localHistory.map { ($0.workID, $0) }, uniquingKeysWith: { a, _ in a })

        let filteredWorks: [InkOfflineWorkSummary] = {
            switch filter {
            case .all: return works
            case .novel: return works.filter { !$0.isGallery }
            case .comic: return works.filter(\.isGallery)
            case .updatable: return works.filter(\.hasUpdate)
            }
        }()

        VStack(spacing: 0) {
            InkSubpageHeader(
                "离线下载",
                subtitle: works.isEmpty ? "本机持久化离线书库" : "\(works.count) 部作品 · \(InkFormatters.formatStorageSize(totalBytes))"
            ) {
                if !works.isEmpty {
                    HStack(spacing: 6) {
                        Button {
                            guard context.downloadManager.isNetworkConnected() else {
                                nav.showToast("当前无网络，无法检查更新", kind: .warning)
                                return
                            }
                            let ids = works.map(\.workID)
                            if wifiOnly && context.downloadManager.isMeteredNetwork() {
                                pendingMetered = .updateAll(ids)
                            } else {
                                Task { await runUpdateAll(ids: ids, allowMeteredOnce: false) }
                            }
                        } label: {
                            Image(systemName: "arrow.clockwise")
                                .frame(width: 36, height: 36)
                        }
                        .buttonStyle(.plain)
                        .disabled(checkingAll)
                        .accessibilityLabel("检查全部更新")

                        Button {
                            confirmClearAll = true
                        } label: {
                            Image(systemName: "trash")
                                .foregroundStyle(palette.textSecondary.color)
                                .frame(width: 36, height: 36)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("清空全部离线")
                    }
                }
            }

            BentoListPage("") {
                BentoCard {
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("离线占用 \(InkFormatters.formatStorageSize(totalBytes))")
                                .bentoType(.cardTitle)
                            let freeText = availableDeviceBytes > 0 ? " · 本机剩余 \(InkFormatters.formatStorageSize(availableDeviceBytes))" : ""
                            Text("已离线 \(works.count) 部作品\(freeText)")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                        Spacer()
                        InkBadge(text: wifiOnly ? "仅 Wi-Fi" : "不限网络", tone: .neutral)
                    }
                    Text("离线小说与漫画独立保存在本机私有空间，清除临时缓存或退出账号均不会删除。")
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)
                }

                if !tasks.isEmpty {
                    Text("下载队列 (\(tasks.count))")
                        .bentoType(.sectionTitle)
                    ForEach(tasks) { task in
                        downloadTaskCard(task, wifiOnly: wifiOnly)
                    }
                }

                if !works.isEmpty {
                    Text("已下载作品 (\(works.count))")
                        .bentoType(.sectionTitle)

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(DownloadsFilter.allCases) { tab in
                                if !(tab == .updatable && updatableCount == 0) {
                                    let selected = filter == tab
                                    let label = tab == .updatable ? "\(tab.rawValue) (\(updatableCount))" : tab.rawValue
                                    Button {
                                        filter = tab
                                    } label: {
                                        Text(label)
                                            .bentoType(.caption)
                                            .foregroundStyle((selected ? palette.onAccent : palette.textSecondary).color)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 6)
                                            .background(
                                                (selected ? palette.accent : palette.tile).color,
                                                in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous)
                                            )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }

                    if filteredWorks.isEmpty {
                        BentoEmptyState(
                            symbol: "arrow.down.circle",
                            title: "当前筛选下暂无离线作品",
                            message: "切换「全部」查看本机所有离线小说与漫画。"
                        )
                    } else {
                        ForEach(filteredWorks) { summary in
                            offlineWorkCard(summary, localRecord: localByWork[summary.workID], wifiOnly: wifiOnly)
                        }
                    }
                } else if tasks.isEmpty {
                    BentoEmptyState(
                        symbol: "arrow.down.doc",
                        title: "还没有离线下载的作品",
                        message: "在作品详情页、书架菜单或阅读器菜单点击「离线缓存」，即可无网阅读小说与漫画。"
                    )
                }
            }
        }
        .background(palette.canvas.color)
        .task {
            await context.downloadManager.refreshFromStorage()
            availableDeviceBytes = await context.offlineStorage.availableDeviceBytes()
        }
        .sheet(item: $manageChaptersWork) { summary in
            InkOfflineManageChaptersSheet(
                context: context,
                workID: summary.workID,
                workTitle: summary.title,
                onShowToast: { nav.showToast($0, kind: .success) },
                onDismiss: { manageChaptersWork = nil }
            )
        }
        .sheet(item: $pickerWorkDetail) { detail in
            InkOfflineDownloadSheet(
                context: context,
                work: detail,
                currentNodeID: detail.position?.nodeID,
                onOpenDownloads: nil,
                onShowToast: { nav.showToast($0, kind: .success) },
                onDismiss: { pickerWorkDetail = nil }
            )
        }
        .alert("当前使用移动网络", isPresented: Binding(get: { pendingMetered != nil }, set: { if !$0 { pendingMetered = nil } })) {
            Button("本次允许移动网络下载") {
                if let action = pendingMetered {
                    pendingMetered = nil
                    handleMeteredChoice(action, allowMeteredOnce: true)
                }
            }
            Button("等待 Wi-Fi 自动下载") {
                if let action = pendingMetered {
                    pendingMetered = nil
                    handleMeteredChoice(action, allowMeteredOnce: false)
                }
            }
            Button("取消", role: .cancel) { pendingMetered = nil }
        } message: {
            Text("当前开启了「仅 Wi-Fi 下载」，是否允许本次通过移动网络下载？")
        }
        .alert(
            "删除本机离线数据？",
            isPresented: Binding(get: { confirmDeleteWork != nil }, set: { if !$0 { confirmDeleteWork = nil } })
        ) {
            Button("确认删除", role: .destructive) {
                if let target = confirmDeleteWork {
                    confirmDeleteWork = nil
                    Task {
                        await context.downloadManager.deleteOfflineWork(workID: target.workID)
                        availableDeviceBytes = await context.offlineStorage.availableDeviceBytes()
                        nav.showToast("已删除离线数据", kind: .success)
                    }
                }
            }
            Button("取消", role: .cancel) { confirmDeleteWork = nil }
        } message: {
            if let target = confirmDeleteWork {
                Text("将删除「\(target.title)」的本机离线章节与图片（释放 \(InkFormatters.formatStorageSize(target.totalBytes))），不影响云端书架与阅读进度。")
            }
        }
        .alert("清空全部离线作品？", isPresented: $confirmClearAll) {
            Button("确认清空", role: .destructive) {
                Task {
                    for id in Array(context.downloadManager.tasks.keys) {
                        context.downloadManager.cancelDownload(workID: id)
                    }
                    await context.offlineStorage.deleteAllWorks()
                    await context.downloadManager.refreshFromStorage()
                    availableDeviceBytes = await context.offlineStorage.availableDeviceBytes()
                    nav.showToast("已清空全部离线作品", kind: .success)
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("将清空本机全部 \(works.count) 部离线小说与漫画（释放 \(InkFormatters.formatStorageSize(totalBytes))），不影响云端书架与阅读进度。")
        }
    }

    private func downloadTaskCard(_ task: InkDownloadTaskState, wifiOnly: Bool) -> some View {
        let statusLabel: String = {
            switch task.status {
            case .queued: return "排队中"
            case .preparing: return "正在准备目录…"
            case .downloading: return "下载中 \(task.doneCount)/\(task.totalTargetCount)"
            case .paused: return "已暂停"
            case .waitingWifi: return "等待 Wi-Fi"
            case .completed: return "已完成"
            case .partialFailed: return "部分失败（可重试）"
            case .canceled: return "已取消"
            }
        }()

        return BentoCard {
            HStack {
                Text(task.workTitle).bentoType(.cardTitle).lineLimit(1)
                Spacer()
                InkBadge(
                    text: statusLabel,
                    tone: task.status == .completed ? .success : (task.status == .partialFailed ? .danger : .accent)
                )
            }
            ProgressView(value: max(0.03, task.progressFraction))
                .tint(palette.accent.color)
            if let err = task.errorMessage?.nilIfBlank {
                Text(err)
                    .bentoType(.meta)
                    .foregroundStyle(palette.danger.color)
            }
            HStack(spacing: 12) {
                Text(InkFormatters.formatStorageSize(task.downloadedBytes))
                    .bentoType(.meta)
                    .foregroundStyle(palette.textMuted.color)
                Spacer()
                if task.status == .downloading || task.status == .preparing || task.status == .queued {
                    Button("暂停") {
                        context.downloadManager.pauseDownload(workID: task.workID)
                    }
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
                } else if task.status == .paused || task.status == .waitingWifi || task.status == .partialFailed {
                    Button("继续") {
                        if !context.downloadManager.isNetworkConnected() {
                            nav.showToast("当前无网络，联网后可继续下载", kind: .warning)
                        } else if wifiOnly && context.downloadManager.isMeteredNetwork() && !task.allowMeteredOnce {
                            pendingMetered = .resumeTask(task.workID)
                        } else {
                            context.downloadManager.resumeDownload(workID: task.workID)
                        }
                    }
                    .bentoType(.caption)
                    .foregroundStyle(palette.accent.color)
                }

                if task.isActive || task.status == .paused || task.status == .partialFailed {
                    Button("取消") {
                        context.downloadManager.cancelDownload(workID: task.workID)
                    }
                    .bentoType(.caption)
                    .foregroundStyle(palette.danger.color)
                } else {
                    Button("清除记录") {
                        context.downloadManager.dismissTask(workID: task.workID)
                    }
                    .bentoType(.caption)
                    .foregroundStyle(palette.textMuted.color)
                }
            }
        }
    }

    private func offlineWorkCard(
        _ summary: InkOfflineWorkSummary,
        localRecord: InkLocalReadRecord?,
        wifiOnly: Bool
    ) -> some View {
        let unit = InkFormatters.episodeUnitLabel(summary.type)
        return BentoCard {
            HStack(alignment: .top, spacing: BentoSpacing.gap) {
                InkCoverView(
                    workID: summary.workID,
                    coverURL: summary.coverURL,
                    mediaID: summary.coverMediaID,
                    title: summary.title,
                    isGallery: summary.isGallery,
                    endpoints: context.endpoints,
                    mediaIndex: context.offlineStorage.mediaIndex,
                    hasUpdateDot: summary.hasUpdate
                )
                .frame(width: 60)

                VStack(alignment: .leading, spacing: 5) {
                    HStack {
                        Text(summary.title).bentoType(.cardTitle).lineLimit(1)
                        if summary.hasUpdate {
                            InkBadge(text: "可更新", tone: .accent)
                        }
                    }
                    Text("\(summary.authorName.nilIfBlank ?? "作者") · 已下载 \(summary.downloadedNodeCount)/\(max(summary.downloadedNodeCount, summary.totalReadableCount)) \(unit)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                    Text("占用 \(InkFormatters.formatStorageSize(summary.totalBytes))")
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)

                    HStack(spacing: 10) {
                        Button("离线阅读") {
                            Task {
                                let completed = context.downloadManager.completedNodesByWork[summary.workID] ?? []
                                let localNode = localRecord?.nodeID?.nilIfBlank
                                let target: String?
                                if let localNode, (completed.isEmpty || completed.contains(localNode) || context.downloadManager.isNetworkConnected()) {
                                    target = localNode
                                } else if let detail = await context.offlineStorage.readWorkDetail(workID: summary.workID),
                                          let first = detail.readableDirectoryNodes().first(where: { completed.contains($0.id) })?.id {
                                    target = first
                                } else {
                                    target = completed.first ?? localNode
                                }
                                nav.openReader(workID: summary.workID, nodeID: target, explicitNode: false)
                            }
                        }
                        .buttonStyle(BentoButtonStyle(compact: true))

                        NavigationLink(value: InkRoute.workDetail(summary.workID)) {
                            Text("详情")
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                        }
                        .buttonStyle(.plain)

                        Button("管理章节") {
                            manageChaptersWork = summary
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)

                        Button(summary.hasUpdate ? "更新" : "补下") {
                            guard context.downloadManager.isNetworkConnected() else {
                                nav.showToast("当前无网络，联网后可补下或更新章节", kind: .warning)
                                return
                            }
                            if summary.hasUpdate {
                                if wifiOnly && context.downloadManager.isMeteredNetwork() {
                                    pendingMetered = .updateWork(summary.workID)
                                } else {
                                    Task { await runUpdateSingle(workID: summary.workID, allowMeteredOnce: false) }
                                }
                            } else {
                                Task {
                                    if let detail = try? await context.workRepository.getWorkDetail(workID: summary.workID) {
                                        pickerWorkDetail = detail
                                    } else {
                                        nav.showToast("读取章节目录失败", kind: .error)
                                    }
                                }
                            }
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)

                        Spacer()

                        Button {
                            confirmDeleteWork = summary
                        } label: {
                            Image(systemName: "trash")
                                .font(.caption)
                                .foregroundStyle(palette.danger.color)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("删除离线作品")
                    }
                    .padding(.top, 2)
                }
            }
        }
    }

    private func handleMeteredChoice(_ action: PendingMeteredAction, allowMeteredOnce: Bool) {
        switch action {
        case .resumeTask(let wid):
            context.downloadManager.resumeDownload(workID: wid, allowMeteredOnce: allowMeteredOnce)
        case .updateWork(let wid):
            Task { await runUpdateSingle(workID: wid, allowMeteredOnce: allowMeteredOnce) }
        case .updateAll(let ids):
            Task { await runUpdateAll(ids: ids, allowMeteredOnce: allowMeteredOnce) }
        }
    }

    private func runUpdateSingle(workID: Int, allowMeteredOnce: Bool) async {
        do {
            let count = try await context.downloadManager.enqueueUpdateForWork(workID: workID, allowMeteredOnce: allowMeteredOnce)
            nav.showToast(count > 0 ? "已加入下载队列（\(count) 个新增章节）" : "当前已是最新章节", kind: .success)
        } catch {
            nav.showToast(InkErrorMapper.describe(error), kind: .error)
        }
    }

    private func runUpdateAll(ids: [Int], allowMeteredOnce: Bool) async {
        checkingAll = true
        var queued = 0
        for wid in ids {
            if let c = try? await context.downloadManager.enqueueUpdateForWork(workID: wid, allowMeteredOnce: allowMeteredOnce) {
                queued += c
            }
        }
        checkingAll = false
        nav.showToast(queued > 0 ? "已发现并开始更新共 \(queued) 个新增章节" : "所有离线作品均为最新", kind: .success)
    }
}

// MARK: - 30-Day Reading Stats Screen

struct InkReadingStatsView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHaptics) private var haptics
    let context: InkAppContext

    @State private var stats: InkLibraryStatsDTO?
    @State private var loading = false
    @State private var errorMessage: String?
    @State private var selectedBarIndex: Int?

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader("阅读统计")

            BentoListPage("", onRefresh: { await reload(force: true) }) {
                if !isAuthenticated {
                    BentoEmptyState(
                        symbol: "chart.bar.xaxis",
                        title: "登录后查看个人阅读统计",
                        message: "统计你近 30 天在小说、漫画与社区文章上的每日阅读投入与连续阅读天数。",
                        actionTitle: "立即登录"
                    ) {
                        Task { await context.session.signIn() }
                    }
                } else if loading && stats == nil {
                    BentoLoadingView("正在加载阅读统计…")
                } else if let errorMessage, stats == nil {
                    BentoErrorState(title: "读取统计失败", message: errorMessage) {
                        Task { await reload(force: true) }
                    }
                } else {
                    let data = stats ?? InkLibraryStatsDTO()
                    HStack(spacing: BentoSpacing.gap) {
                        statCard(label: "今日阅读", value: InkFormatters.formatDuration(data.summary.todaySeconds))
                        statCard(label: "近 7 天", value: InkFormatters.formatDuration(data.summary.weekSeconds))
                    }
                    HStack(spacing: BentoSpacing.gap) {
                        statCard(label: "连续阅读", value: "\(data.summary.streakDays) 天")
                        statCard(
                            label: "累计 Ink 时长",
                            value: InkFormatters.formatDuration(data.summary.lifetimeInkSeconds),
                            hint: "读过 \(data.summary.worksReadCount) 部 · 完读 \(data.summary.completedChapters) 节"
                        )
                    }

                    dailyTrendCard(Array(data.daily.suffix(30)))
                    categoryBreakdownCard(data.breakdown)
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reload(force: false) }
        .sensoryFeedback(.selection, trigger: selectedBarIndex) { _, _ in haptics }
    }

    private func statCard(label: String, value: String, hint: String? = nil) -> some View {
        BentoCard {
            Text(label)
                .bentoType(.caption)
                .foregroundStyle(palette.textSecondary.color)
            Text(value)
                .bentoType(.sectionTitle)
                .foregroundStyle(palette.textPrimary.color)
            if let hint {
                Text(hint)
                    .bentoType(.meta)
                    .foregroundStyle(palette.textMuted.color)
                    .lineLimit(1)
            }
        }
    }

    private func dailyTrendCard(_ bars: [InkReadingDailyBarDTO]) -> some View {
        let maxSec = max(60, bars.map(\.totalSeconds).max() ?? 60)
        let activeIdx = selectedBarIndex.flatMap { bars.indices.contains($0) ? $0 : nil }

        return BentoCard {
            HStack {
                Text("近 30 天每日阅读趋势")
                    .bentoType(.sectionTitle)
                Spacer()
                if let idx = activeIdx {
                    let bar = bars[idx]
                    Text("\(bar.date) · \(InkFormatters.formatDuration(bar.totalSeconds))")
                        .bentoType(.meta)
                        .foregroundStyle(palette.accent.color)
                }
            }

            if bars.isEmpty {
                Text("暂无近期每日阅读数据")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textMuted.color)
                    .frame(height: 120)
            } else {
                GeometryReader { geo in
                    HStack(alignment: .bottom, spacing: 3) {
                        ForEach(Array(bars.enumerated()), id: \.element.id) { idx, bar in
                            let frac = bar.totalSeconds > 0
                                ? min(1.0, max(0.08, CGFloat(bar.totalSeconds) / CGFloat(maxSec)))
                                : 0.04
                            let isSelected = activeIdx == idx
                            RoundedRectangle(cornerRadius: 3, style: .continuous)
                                .fill(
                                    isSelected
                                        ? palette.accentHover.color
                                        : (bar.totalSeconds > 0 ? palette.accent.color : palette.line.color)
                                )
                                .frame(maxWidth: .infinity)
                                .frame(height: max(4, 120 * frac))
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                    .contentShape(Rectangle())
                    .gesture(
                        DragGesture(minimumDistance: 0)
                            .onChanged { drag in
                                guard !bars.isEmpty, geo.size.width > 0 else { return }
                                let ratio = min(0.999, max(0, drag.location.x / geo.size.width))
                                let next = Int(ratio * CGFloat(bars.count))
                                if next != selectedBarIndex {
                                    selectedBarIndex = next
                                }
                            }
                    )
                }
                .frame(height: 124)

                HStack {
                    Text(bars.first?.date ?? "")
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)
                    Spacer()
                    Text(bars.last?.date ?? "")
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)
                }
            }
        }
    }

    private func categoryBreakdownCard(_ breakdown: InkReadingStatsBreakdownDTO) -> some View {
        let total = max(1, breakdown.inkNovel + breakdown.inkGallery + breakdown.bbs)
        let rows: [(String, Int)] = [
            ("小说", breakdown.inkNovel),
            ("漫画", breakdown.inkGallery),
            ("社区文章", breakdown.bbs)
        ]
        return BentoCard {
            Text("内容分类分布").bentoType(.sectionTitle)
            ForEach(rows, id: \.0) { label, sec in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(label).bentoType(.bodyMedium)
                        Spacer()
                        Text(InkFormatters.formatDuration(sec))
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                    ProgressView(value: Double(sec) / Double(total))
                        .tint(palette.accent.color)
                }
            }
        }
    }

    private func reload(force: Bool) async {
        guard isAuthenticated else { return }
        loading = stats == nil
        errorMessage = nil
        do {
            stats = try await context.libraryRepository.getReadingStats(days: 30, force: force)
        } catch {
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}
#endif
