#if os(iOS)
import IGNGCore
import SwiftUI
import UIKit
import CoreText

// MARK: - Full-Screen Modal Host (Preserves Reader State Across Pushed Subpages)

struct InkReaderModalHost: View {
    let context: InkAppContext
    let nav: InkNavigationCoordinator
    let presentation: InkReaderPresentation
    let onDismiss: () -> Void

    @State private var readerPath = NavigationPath()

    var body: some View {
        NavigationStack(path: $readerPath) {
            InkReaderView(
                context: context,
                nav: nav,
                workID: presentation.workID,
                initialNodeID: presentation.nodeID,
                explicitNode: presentation.explicitNode,
                localOnly: presentation.localOnly,
                initialTargetBlockID: presentation.targetBlockID,
                initialTargetCharOffset: presentation.targetCharOffset,
                initialTargetPageID: presentation.targetPageID,
                initialTargetPageIndex: presentation.targetPageIndex,
                onPushRoute: { route in
                    readerPath.append(route)
                },
                onCloseReader: onDismiss
            )
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: InkRoute.self) { route in
                InkRouteDestinationView(context: context, nav: nav, route: route)
                    .toolbar(.hidden, for: .navigationBar)
            }
        }
        .bentoToast(
            Binding(
                get: { nav.toast },
                set: { nav.toast = $0 }
            )
        )
    }
}

// MARK: - Unified Immersive Novel & Comic Reader View

@MainActor
private enum ReaderDeviceLease {
    private static var owners: [UUID: Bool] = [:]
    private static var battery = false
    private static var idle = false

    static func set(_ id: UUID, awake: Bool?) {
        if owners.isEmpty {
            guard awake != nil else { return }
            battery = UIDevice.current.isBatteryMonitoringEnabled
            idle = UIApplication.shared.isIdleTimerDisabled
        }
        owners[id] = awake
        UIDevice.current.isBatteryMonitoringEnabled = battery || !owners.isEmpty
        UIApplication.shared.isIdleTimerDisabled = idle || owners.values.contains(true)
    }
}

private struct ReaderViewport: PreferenceKey {
    struct Unit: Equatable {
        let id: String
        let index: Int
        let frame: CGRect
    }
    static var defaultValue: [Unit] { [] }
    static func reduce(value: inout [Unit], nextValue: () -> [Unit]) {
        value.append(contentsOf: nextValue())
    }
}

private extension View {
    func readerUnit(_ id: String, _ index: Int) -> some View {
        background {
            GeometryReader { proxy in
                let frame = proxy.frame(in: .scrollView)
                let height = proxy.bounds(of: .scrollView)?.height ?? 0
                if frame.minY < height && frame.maxY > 1 {
                    Color.clear.preference(key: ReaderViewport.self,
                        value: [.init(id: id, index: index, frame: frame)])
                }
            }
        }
    }
}

struct InkReaderView: View {
    @State private var leaseID = UUID()
    private struct ReportTarget: Identifiable {
        let id: String
        let title: String
    }

    private var visibleEpisode: InkNodeDetailDTO? {
        InkReaderEpisode.resolve(active: activeNodeID, episodes: scrollEpisodes, primary: currentChapter)
    }

    private func updateViewport(_ units: [ReaderViewport.Unit]) {
        guard let top = units.min(by: { $0.frame.minY < $1.frame.minY }),
              let episode = scrollEpisodes.first(where: { $0.node.id == top.id }) else { return }
        let index = top.index
        if isGallery, episode.pages.indices.contains(index) {
            guard activeNodeID != top.id || activeComicPageIndex != index else { return }
            recordComicProgress(episode: episode, page: episode.pages[index], pageIndex: index)
        } else if !isGallery, episode.node.blocks.indices.contains(index) {
            let bid = episode.node.blocks[index].id.nilIfBlank ?? "blk_\(index)"
            guard activeNodeID != top.id || activeBlockID != bid else { return }
            let count = episode.node.blocks.count
            recordNovelScrollProgress(episode: episode, blockID: bid, chapterRatio: Double(index + 1) / Double(count), atEnd: index == count - 1)
        }
    }

    private struct DiscussionTarget: Identifiable {
        let id = UUID()
        let targetType: String
        let title: String
        let subtitle: String?
        let nodeID: String?
        let blockID: String?
        let characterID: String?
    }

    private struct LightboxTarget: Identifiable {
        let id = UUID()
        let mediaID: String?
        let url: String
        let title: String
    }

    private struct ReaderUndoAnchor: Equatable {
        let nodeID: String
        let blockID: String?
        let charOffset: Int
        let comicPageID: String?
        let pageIndex: Int?
        let chapterProgress: Double
    }

    @Environment(\.colorScheme) private var systemColorScheme
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    @Environment(\.bentoHaptics) private var haptics

    let context: InkAppContext
    let nav: InkNavigationCoordinator
    let workID: Int
    let initialNodeID: String?
    let explicitNode: Bool
    let localOnly: Bool
    @State private var imageSession: BentoImageSession
    let initialTargetBlockID: String?
    let initialTargetCharOffset: Int
    let initialTargetPageID: String?
    let initialTargetPageIndex: Int?
    let onPushRoute: (InkRoute) -> Void
    let onCloseReader: () -> Void

    @ScaledMetric(relativeTo: .body) private var bodyPointSize: Double = 17
    @State private var tracker: InkReaderSessionTracker
    @State private var paginationCache = NovelPaginationCache(capacity: 6)

    @State private var work: InkWorkDetailDTO?
    @State private var validatedDownloadEdition: Int?
    @State private var currentChapter: InkNodeDetailDTO?
    @State private var workWarning: InkWorkDetailDTO?
    @State private var prevNeighborChapter: InkNodeDetailDTO?
    @State private var nextNeighborChapter: InkNodeDetailDTO?
    @State private var scrollEpisodes: [InkNodeDetailDTO] = []
    @State private var appendingNextScroll = false
    @State private var unexpectedScrollWarning: String?

    @State private var preparedCurrent: NovelPreparedChapter?
    @State private var preparedPrev: NovelPreparedChapter?
    @State private var preparedNext: NovelPreparedChapter?

    @State private var cloudBookmarks: [InkBookmarkDTO] = []
    @State private var workEssays: [InkEssaySummaryDTO] = []

    @State private var loadingInitial = true
    @State private var loadingTransition = false
    @State private var chapterRequest = 0
    @State private var neighborRequest = 0
    @State private var previewDeadline: ContinuousClock.Instant?
    @State private var primaryGeneration = 0
    @State private var fatalError: String?
    @State private var transitionError: String?

    // Canonical live reading coordinates (never lost across theme/font/motion/rotation changes!)
    @State private var activeNodeID: String?
    @State private var scrollJump = 0
    @State private var activeBlockID: String?
    @State private var activeCharOffset: Int = 0
    @State private var activeNovelPageIndex: Int = 0
    @State private var activeChapterProgress: Double = 0.0
    @State private var activeComicPageID: String?
    @State private var activeComicPageIndex: Int = 0
    @State private var startFromChapterEnd = false
    @State private var programmaticPageStep: (nonce: Int, delta: Int) = (0, 0)

    @State private var undoAnchor: ReaderUndoAnchor?
    @State private var hasManualNavigation = false

    // Chrome, banners & sheets
    @State private var chromeVisible = false
    @State private var bannerText: String?
    @State private var bannerIsError = false
    @State private var bannerNonce = 0
    @State private var statusClockText = Self.currentClockString()
    @State private var batteryLevel: Float = -1

    @State private var showTocSheet = false
    @State private var showSupplementalSheet = false
    @State private var showSettingsSheet = false
    @State private var showDownloadSheet = false
    @State private var reportTarget: ReportTarget?
    @State private var retryChapter: (id: String, end: Bool, preserve: Bool, target: InkResolvedReaderTarget?)?
    @State private var discussionTarget: DiscussionTarget?
    @State private var lightboxTarget: LightboxTarget?
    @State private var bookmarkBusy = false

    init(
        context: InkAppContext,
        nav: InkNavigationCoordinator,
        workID: Int,
        initialNodeID: String?,
        explicitNode: Bool,
        localOnly: Bool,
        initialTargetBlockID: String?,
        initialTargetCharOffset: Int,
        initialTargetPageID: String?,
        initialTargetPageIndex: Int?,
        onPushRoute: @escaping (InkRoute) -> Void,
        onCloseReader: @escaping () -> Void
    ) {
        self.context = context
        self.nav = nav
        self.workID = workID
        self.initialNodeID = initialNodeID
        self.explicitNode = explicitNode
        self.localOnly = localOnly
        _imageSession = State(initialValue: BentoImageSession(localOnly: localOnly))
        self.initialTargetBlockID = initialTargetBlockID
        self.initialTargetCharOffset = initialTargetCharOffset
        self.initialTargetPageID = initialTargetPageID
        self.initialTargetPageIndex = initialTargetPageIndex
        self.onPushRoute = onPushRoute
        self.onCloseReader = onCloseReader
        _tracker = State(initialValue: InkReaderSessionTracker(workID: workID, context: context))
    }

    private var prefs: InkReaderPreferences {
        var effective = context.localStore.preferences
        effective.fontSizePt = min(36, max(12, effective.fontSizePt * bodyPointSize / 17))
        return effective
    }

    private var resolvedTheme: InkReaderThemeID {
        prefs.resolveReaderTheme(systemDark: systemColorScheme == .dark)
    }

    private var isGallery: Bool {
        work?.isGallery == true || currentChapter?.pages.isEmpty == false || currentChapter?.node.kind == "FOLDER"
    }

    private var readableNodes: [InkDirectoryNodeDTO] {
        work?.readableDirectoryNodes() ?? []
    }

    private var currentChapterIndex: Int {
        guard let nid = activeNodeID ?? currentChapter?.node.id else { return 0 }
        return max(0, readableNodes.firstIndex(where: { $0.id == nid }) ?? 0)
    }

    private var bookProgressIndex: BookProgressIndex {
        BookProgressIndex.fromNodes(
            allNodes: work?.nodes ?? [],
            readableNodes: readableNodes,
            isGallery: isGallery
        )
    }

    private var essaysIndex: NovelWorkEssaysIndex {
        guard !isGallery else { return .empty }
        return NovelWorkEssaysIndex.build(
            work: work,
            readableNodes: readableNodes,
            essays: workEssays
        )
    }

    private var mergedBookmarks: [InkBookmarkDTO] {
        work?.visibleBookmarks(context.mergedBookmarks(workID: workID, cloud: cloudBookmarks)) ?? []
    }

    private var currentBookmarkSnapshot: InkCurrentBookmarkSnapshot? {
        guard let nid = activeNodeID ?? currentChapter?.node.id.nilIfBlank else { return nil }
        if isGallery {
            let pages = scrollEpisodes.first(where: { $0.node.id == nid })?.pages ?? currentChapter?.pages ?? []
            let idx = min(max(0, activeComicPageIndex), max(0, pages.count - 1))
            let pid = activeComicPageID ?? (pages.indices.contains(idx) ? pages[idx].id : nil)
            let ratio = pages.isEmpty ? 0.0 : Double(idx + 1) / Double(pages.count)
            return InkCurrentBookmarkSnapshot(
                nodeID: nid,
                blockID: nil,
                charOffset: 0,
                pageID: pid,
                pageIndex: idx,
                progressRatio: ratio,
                excerpt: "第 \(idx + 1) 页"
            )
        } else if prefs.novelFlipMode != .scroll, let prepared = preparedCurrent,
                  prepared.pages.indices.contains(activeNovelPageIndex) {
            let slice = prepared.pages[activeNovelPageIndex]
            return InkCurrentBookmarkSnapshot(
                nodeID: nid,
                blockID: activeBlockID ?? slice.anchorBlockID,
                charOffset: activeBlockID == nil ? slice.anchorCharOffset : activeCharOffset,
                pageID: nil,
                pageIndex: slice.pageIndex,
                progressRatio: slice.chapterProgress,
                excerpt: slice.excerpt
            )
        } else {
            return InkCurrentBookmarkSnapshot(
                nodeID: nid,
                blockID: activeBlockID,
                charOffset: activeCharOffset,
                progressRatio: activeChapterProgress,
                excerpt: visibleEpisode.map { InkFormatters.displayNodeTitle($0.node) } ?? ""
            )
        }
    }

    private var matchingCurrentBookmarks: [InkBookmarkDTO] {
        guard let snap = currentBookmarkSnapshot else { return [] }
        return mergedBookmarks.filter { bm in
            guard bm.nodeID == snap.nodeID else { return false }
            if isGallery {
                if let pid = snap.pageID, let bpid = bm.pageID, !pid.isEmpty, !bpid.isEmpty {
                    return pid == bpid
                }
                return bm.pageIndex == snap.pageIndex
            }
            if let bid = snap.blockID, let bbid = bm.blockID, !bid.isEmpty, !bbid.isEmpty {
                return bid == bbid && abs(bm.charOffset - snap.charOffset) < 180
            }
            return abs(bm.progressRatio - snap.progressRatio) < 0.04
        }
    }

    var body: some View {
        readerContent.environment(\.bentoImageSession, imageSession)
    }

    @ViewBuilder
    private var readerContent: some View {
        let theme = resolvedTheme
        let stageBg = isGallery ? ARGB(0xFF0E1013).color : ARGB(theme.bgHex).color
        let isNight = isGallery || theme.isDark

        GeometryReader { outerGeo in
            ZStack {
                stageBg.ignoresSafeArea()

                if let warning = workWarning {
                    ScrollView {
                        InkWorkWarningView(context: context, work: warning) { await bootstrapReader(force: true) }
                        Button("返回上一页") { closeAndFlush() }.buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    }
                } else if loadingInitial && currentChapter == nil {
                    VStack(spacing: 12) {
                        ProgressView()
                            .tint(ARGB(theme.accentHex).color)
                        Text("正在打开章节…")
                            .bentoType(.caption)
                            .foregroundStyle(ARGB(theme.mutedHex).color)
                    }
                } else if let fatalError, currentChapter == nil {
                    VStack(spacing: 14) {
                        BentoErrorState(title: "无法打开阅读器", message: fatalError) {
                            Task { await bootstrapReader(force: true) }
                        }
                        Button("返回上一页") {
                            closeAndFlush()
                        }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    }
                    .padding(BentoSpacing.inset)
                } else if let chapter = currentChapter {
                    let reviewLevel = work?.reviews[chapter.node.id]?.level ?? chapter.review.level
                    if reviewLevel == "BANNED" {
                        bannedChapterOverlay(
                            reason: work?.reviews[chapter.node.id]?.reason ?? chapter.review.reason
                        )
                    } else if chapter.requiresWarning || (chapter.accessState == nil && reviewLevel == "LIMITED") {
                        let target = chapter.node.id.nilIfBlank ?? activeNodeID ?? initialNodeID ?? ""
                        InkRestrictionPrompt(context: context, workID: workID, challenge: chapter.warningChallenge,
                            message: chapter.warningMessage ?? chapter.review.reason, subject: target,
                            webURL: context.endpoints.chapterWebURL(workID: workID, nodeID: target)) {
                            if target.isEmpty {
                                await bootstrapReader(force: true)
                            } else {
                                await loadChapter(nodeID: target, startFromEnd: false, forceNetwork: true, preserveAnchors: true)
                            }
                        }
                    } else if isGallery {
                        comicStage(chapter: chapter, viewportSize: outerGeo.size)
                    } else {
                        novelStage(chapter: chapter, viewportSize: outerGeo.size, theme: theme)
                    }
                }

                // Custom brightness dimming veil when not following system brightness
                if !prefs.followSystemBrightness && prefs.customBrightness < 0.98 {
                    Color.black
                        .opacity((1.0 - prefs.customBrightness) * 0.65)
                        .ignoresSafeArea()
                        .allowsHitTesting(false)
                }

                // Non-blocking transition / notice pills
                VStack(spacing: 8) {
                    if chromeVisible, workWarning == nil, let chapter = visibleEpisode, !chapter.requiresWarning {
                        InkAdditionalWarnings(context: context, workID: workID, media: chapter.mediaDelivery) {
                            await loadChapter(nodeID: chapter.node.id, startFromEnd: false, forceNetwork: true, preserveAnchors: true)
                        }
                    }
                    if loadingTransition || transitionError != nil {
                        chapterTransitionPill(isNight: isNight)
                    }
                    if let bannerText {
                        floatingTopBanner(text: bannerText, isError: bannerIsError, isNight: isNight)
                    }
                    Spacer()
                    if let syncEvent = tracker.syncUIEvent {
                        syncFloatingPill(event: syncEvent, isNight: isNight)
                    }
                }
                .padding(.top, chromeVisible ? 64 : 10)
                .padding(.bottom, chromeVisible ? 152 : 24)
                .padding(.horizontal, 16)

                // Top & Bottom Immersive Chrome
                VStack(spacing: 0) {
                    if chromeVisible && workWarning == nil {
                        readerTopChrome(isNight: isNight)
                            .transition(motion == .reduced ? .opacity : .move(edge: .top).combined(with: .opacity))
                    }
                    Spacer(minLength: 0)
                    if chromeVisible && workWarning == nil {
                        readerBottomChrome(isNight: isNight)
                            .transition(motion == .reduced ? .opacity : .move(edge: .bottom).combined(with: .opacity))
                    }
                }
                .animation(motion.microAnimation, value: chromeVisible)
            }
        }
        .statusBarHidden(prefs.hideStatusBarInReader && !chromeVisible)
        .preferredColorScheme(isNight ? .dark : .light)
        .task {
            ReaderDeviceLease.set(leaseID, awake: prefs.keepScreenAwake)
            batteryLevel = UIDevice.current.batteryLevel
            await bootstrapReader(force: false)
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(15))
                guard !Task.isCancelled else { break }
                statusClockText = Self.currentClockString()
                batteryLevel = UIDevice.current.batteryLevel
                if !localOnly, scenePhase == .active {
                    let modeStr = isGallery ? prefs.comicReadMode.rawValue : prefs.novelFlipMode.rawValue
                    await tracker.periodicTick(isGallery: isGallery, readingMode: modeStr)
                }
            }
        }
        .task(id: previewDeadline) {
            guard let deadline = previewDeadline else { return }
            do { try await ContinuousClock().sleep(until: deadline) } catch { return }
            if previewDeadline == deadline { clearNeighborPreviews() }
        }
        .task(id: tracker.mutationSeq) {
            guard !localOnly, tracker.mutationSeq > 0 else { return }
            do { try await Task.sleep(for: .seconds(2)) } catch { return }
            let mode = isGallery ? prefs.comicReadMode.rawValue : prefs.novelFlipMode.rawValue
            // A later turn may cancel the debounce, but must not interrupt a submitted request.
            Task { await tracker.flushSync(isGallery: isGallery, readingMode: mode) }
        }
        .task(id: tracker.syncUIEvent?.eventSeq) {
            guard case .fastForwardWithUndo(let seq, let locator, _, _, _) = tracker.syncUIEvent,
                  let target = InkReaderResumeResolver.targetFromLocator(locator, work: work) else { return }
            await jumpToTarget(target)
            do { try await Task.sleep(for: .seconds(8)) } catch { return }
            tracker.dismissSyncEvent(seq)
        }
        .onChange(of: prefs.novelFlipMode) { oldMode, _ in
            if oldMode == .scroll && !isGallery { restoreVisibleEpisode() }
        }
        .onChange(of: prefs.comicReadMode) { oldMode, _ in
            if oldMode == .scroll && isGallery { restoreVisibleEpisode() }
        }
        .onChange(of: prefs.keepScreenAwake) { _, awake in
            ReaderDeviceLease.set(leaseID, awake: awake)
        }
        .onChange(of: scenePhase) { _, phase in
            if !localOnly && phase != .active {
                clearNeighborPreviews()
                let modeStr = isGallery ? prefs.comicReadMode.rawValue : prefs.novelFlipMode.rawValue
                Task { await tracker.flushAllOnExit(isGallery: isGallery, readingMode: modeStr) }
            }
        }
        .onDisappear {
            ReaderDeviceLease.set(leaseID, awake: nil)
        }
        .sheet(isPresented: $showTocSheet) {
            if let work {
                InkTocAndBookmarksSheet(
                    work: work,
                    currentNodeID: visibleEpisode?.node.id ?? activeNodeID,
                    bookmarks: mergedBookmarks,
                    downloadedNodeIDs: context.downloadManager.completedNodesByWork[workID] ?? [],
                    onSelectNode: { node in
                        showTocSheet = false
                        chromeVisible = false
                        saveUndoSnapshot()
                        hasManualNavigation = true
                        tracker.markNavigationIntent("EXPLICIT_JUMP")
                        Task { await loadChapter(nodeID: node.id, startFromEnd: false) }
                    },
                    onSelectBookmark: { bm in
                        showTocSheet = false
                        chromeVisible = false
                        saveUndoSnapshot()
                        hasManualNavigation = true
                        tracker.markNavigationIntent("EXPLICIT_JUMP")
                        Task {
                            await jumpToTarget(
                                InkResolvedReaderTarget(
                                    episodeNodeID: bm.nodeID,
                                    blockID: bm.blockID,
                                    charOffset: bm.charOffset,
                                    comicPageID: bm.pageID,
                                    pageIndex: bm.pageIndex,
                                    chapterProgress: bm.progressRatio
                                )
                            )
                        }
                    },
                    onDeleteBookmark: { bm in
                        Task {
                            let synced = await context.deleteBookmark(workID: workID, bookmark: bm)
                            cloudBookmarks.removeAll { $0.id == bm.id }
                            showBanner(synced ? "已删除书签" : "已在本地移除，联网后同步")
                        }
                    },
                    onDismiss: { showTocSheet = false }
                )
            }
        }
        .sheet(isPresented: $showSupplementalSheet) {
            InkSupplementalDrawerSheet(
                context: context,
                workID: workID,
                currentNodeID: visibleEpisode?.node.id ?? activeNodeID,
                currentNodeTitle: visibleEpisode.map { InkFormatters.displayNodeTitle($0.node) },
                onOpenCharacterDiscussion: { ch in
                    showSupplementalSheet = false
                    discussionTarget = DiscussionTarget(
                        targetType: "CHARACTER",
                        title: "角色讨论 · \(ch.name)",
                        subtitle: work?.title,
                        nodeID: visibleEpisode?.node.id,
                        blockID: nil,
                        characterID: ch.id
                    )
                },
                onDismiss: { showSupplementalSheet = false }
            )
        }
        .sheet(isPresented: $showSettingsSheet) {
            InkReaderSettingsSheet(
                localStore: context.localStore,
                isGallery: isGallery,
                onDismiss: { showSettingsSheet = false }
            )
        }
        .sheet(isPresented: $showDownloadSheet) {
            if let work {
                InkDownloadAccessSheet(
                    context: context,
                    workID: work.id,
                    currentNodeID: visibleEpisode?.node.id ?? activeNodeID,
                    onOpenDownloads: {
                        chromeVisible = false
                        onPushRoute(.downloads)
                    },
                    onShowToast: { showBanner($0) },
                    onDismiss: { showDownloadSheet = false }
                )
            }
        }
        .sheet(item: $discussionTarget) { target in
            InkDiscussionSheet(
                context: context,
                workID: workID,
                editionVersion: scrollEpisodes.first(where: { $0.node.id == target.nodeID })?.editionVersion ?? work?.editionVersion ?? 1,
                targetType: target.targetType,
                title: target.title,
                subtitle: target.subtitle,
                nodeID: target.nodeID,
                blockID: target.blockID,
                characterID: target.characterID,
                qualification: tracker.qualification ?? work?.reading,
                isWorkOwner: work?.isOwner ?? false,
                onRequireLogin: {
                    discussionTarget = nil
                    Task { await context.session.signIn() }
                },
                onPosted: {
                    if !localOnly, let nid = target.nodeID {
                        Task {
                            if let refreshed = try? await context.workRepository.getNode(workID: workID, nodeID: nid, force: true) {
                                if currentChapter?.node.id == nid { currentChapter = refreshed }
                                if let i = scrollEpisodes.firstIndex(where: { $0.node.id == nid }) {
                                    scrollEpisodes[i] = refreshed
                                }
                            }
                        }
                    }
                },
                onDismiss: { discussionTarget = nil }
            )
        }
        .sheet(item: $reportTarget) { target in
            InkReportSheet(
                title: "举报章节「\(target.title)」",
                reasons: context.bootstrap?.reportReasons ?? [],
                onSubmit: { code, detail in
                    _ = try await context.workRepository.submitReport(
                        workID: workID,
                        request: InkCreateReportRequest(
                            targetType: "NODE", targetID: target.id, reason: detail, reasonCode: code
                        )
                    )
                    showBanner("举报已提交，感谢你的反馈")
                },
                onDismiss: { reportTarget = nil }
            )
        }
        .fullScreenCover(item: $lightboxTarget) { item in
            InkImageLightbox(
                workID: workID,
                mediaID: item.mediaID,
                imageURLString: item.url,
                title: item.title,
                mediaIndex: context.offlineStorage.mediaIndex,
                onDismiss: { lightboxTarget = nil }
            )
        }
    }

    // MARK: - Novel Stage (Exact Paginated UIPageViewController + Continuous Scroll)

    @ViewBuilder
    private func novelStage(
        chapter: InkNodeDetailDTO,
        viewportSize: CGSize,
        theme: InkReaderThemeID
    ) -> some View {
        let headerReserve: CGFloat = 34
        let footerReserve: CGFloat = 36
        let pageBodySize = CGSize(
            width: max(180, viewportSize.width),
            height: max(140, viewportSize.height - headerReserve - footerReserve)
        )
        let spec = NovelPaginationSpec(viewportSize: pageBodySize, preferences: prefs)

        if prefs.novelFlipMode == .scroll {
            novelContinuousScrollStage(chapter: chapter, theme: theme)
        } else {
            VStack(spacing: 0) {
                // Top quiet header (never shifts layout when chrome toggles)
                HStack {
                    Text(preparedCurrent?.chapterTitle ?? InkFormatters.displayNodeTitle(chapter.node))
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(ARGB(theme.mutedHex).color)
                        .lineLimit(1)
                    Spacer()
                }
                .padding(.horizontal, spec.horizontalMargin)
                .frame(height: headerReserve)

                // Exact-viewport UIPageViewController (NO .id(...) destruction on theme/motion/font!)
                if let prepared = preparedCurrent, prepared.nodeID == chapter.node.id {
                    let effectiveFlip: InkNovelFlipMode = (motion == .reduced && prefs.novelFlipMode == .curl)
                        ? .instant
                        : prefs.novelFlipMode

                    NovelPagerRepresentable(
                        workID: workID,
                        prevChapter: preparedPrev,
                        currentChapter: prepared,
                        nextChapter: preparedNext,
                        activePageIndex: activeNovelPageIndex,
                        theme: theme,
                        preferences: prefs,
                        effectiveFlipMode: effectiveFlip,
                        programmaticStep: programmaticPageStep,
                        mediaIndex: context.offlineStorage.mediaIndex,
                        onTapCenter: {
                            tracker.recordUserInteraction()
                            chromeVisible.toggle()
                        },
                        onBoundaryReached: { isStart in
                            if isStart {
                                Task { await stepNeighborChapter(direction: -1, startFromEnd: true) }
                            } else {
                                Task { await stepNeighborChapter(direction: 1, startFromEnd: false) }
                            }
                        },
                        onPageChanged: { nodeID, pageIndex, slice in
                            if chromeVisible { chromeVisible = false }
                            handleNovelPageCommit(nodeID: nodeID, pageIndex: pageIndex, slice: slice)
                        },
                        onTapBlockComments: { nodeID, blockID, excerpt in
                            discussionTarget = DiscussionTarget(
                                targetType: "BLOCK",
                                title: "段落吐槽",
                                subtitle: excerpt,
                                nodeID: nodeID,
                                blockID: blockID,
                                characterID: nil
                            )
                        },
                        onTapImage: { mediaID, url, caption in
                            lightboxTarget = LightboxTarget(
                                mediaID: mediaID,
                                url: url,
                                title: caption ?? work?.title ?? "插图"
                            )
                        },
                        onTapEssay: { essay in
                            chromeVisible = false
                            onPushRoute(.essayDetail(workID: workID, essayID: essay.id))
                        }
                    )
                    .frame(width: pageBodySize.width, height: pageBodySize.height)
                } else {
                    Color.clear
                        .frame(width: pageBodySize.width, height: pageBodySize.height)
                        .overlay {
                            ProgressView().tint(ARGB(theme.accentHex).color)
                        }
                }

                // Bottom quiet progress + clock/battery footer
                let hasNext = resolveNeighborID(from: chapter, direction: 1) != nil
                let bookSnap = bookProgressIndex.computePagedNovel(
                    nodeID: chapter.node.id,
                    chapterIndex: currentChapterIndex,
                    pageIndex: activeNovelPageIndex,
                    pageCount: preparedCurrent?.pageCount,
                    hasNextChapter: hasNext
                )
                let footerLeft = BookProgressIndex.formatNovelPagedFooter(
                    snapshot: bookSnap,
                    pageIndex: activeNovelPageIndex,
                    pageCount: preparedCurrent?.pageCount
                )

                HStack {
                    Text(footerLeft)
                        .font(.system(size: 11.5, weight: .regular).monospacedDigit())
                        .foregroundStyle(ARGB(theme.mutedHex).color)
                    Spacer()
                    readerStatusClockBatteryView(color: ARGB(theme.mutedHex).color)
                }
                .padding(.horizontal, spec.horizontalMargin)
                .frame(height: footerReserve)
            }
            .task(id: NovelPrepareTaskTrigger(
                primaryGeneration: primaryGeneration,
                nodeID: chapter.node.id,
                editionVersion: chapter.editionVersion,
                revisionID: chapter.revisionID,
                spec: spec,
                essaysCount: workEssays.count,
                prevID: prevNeighborChapter?.node.id,
                nextID: nextNeighborChapter?.node.id
            )) {
                await repaginateNovelChapters(chapter: chapter, spec: spec)
            }
        }
    }

    private struct NovelPrepareTaskTrigger: Equatable {
        let primaryGeneration: Int
        let nodeID: String
        let editionVersion: Int
        let revisionID: Int
        let spec: NovelPaginationSpec
        let essaysCount: Int
        let prevID: String?
        let nextID: String?
    }

    private func novelContinuousScrollStage(chapter: InkNodeDetailDTO, theme: InkReaderThemeID) -> some View {
        let episodes = scrollEpisodes.isEmpty ? [chapter] : scrollEpisodes
        let inkColor = ARGB(theme.inkHex).color
        let mutedColor = ARGB(theme.mutedHex).color
        let accentColor = ARGB(theme.accentHex).color
        let hasNext = episodes.last.flatMap { resolveNeighborID(from: $0, direction: 1) } != nil

        return VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: CGFloat(prefs.paragraphGapPt)) {
                        ForEach(episodes, id: \.node.id) { ep in
                            let epTitle = InkFormatters.displayNodeTitle(ep.node)
                            let epHasNext = resolveNeighborID(from: ep, direction: 1) != nil
                            let trailing = essaysIndex.resolveForChapter(
                                chapterNodeID: ep.node.id,
                                hasNextChapter: epHasNext
                            )

                            Text(epTitle)
                                .font(novelSwiftUIFont(size: prefs.fontSizePt * 1.28, bold: true))
                                .foregroundStyle(inkColor)
                                .padding(.top, 18)
                                .padding(.bottom, 6)
                                .id("ch_top_\(ep.node.id)")

                            ForEach(Array(ep.node.blocks.enumerated()), id: \.offset) { idx, block in
                                let bid = block.id.nilIfBlank ?? "blk_\(idx)"
                                novelScrollBlockView(
                                    ep: ep,
                                    block: block,
                                    blockID: bid,
                                    theme: theme
                                )
                                .id("blk_\(ep.node.id)_\(bid)")
                                .readerUnit(ep.node.id, idx)
                            }

                            ForEach(trailing) { essay in
                                Button {
                                    chromeVisible = false
                                    onPushRoute(.essayDetail(workID: workID, essayID: essay.id))
                                } label: {
                                    novelEssayCardView(essay: essay, theme: theme)
                                }
                                .buttonStyle(.plain)
                            }

                            HStack {
                                Text("本章完")
                                    .font(.caption)
                                    .foregroundStyle(mutedColor)
                                Spacer()
                                Button {
                                    discussionTarget = DiscussionTarget(
                                        targetType: "CHAPTER",
                                        title: "本章讨论 · \(epTitle)",
                                        subtitle: work?.title,
                                        nodeID: ep.node.id,
                                        blockID: nil,
                                        characterID: nil
                                    )
                                } label: {
                                    let c = ep.commentCounts.chapter
                                    Text(c > 0 ? "本章讨论 (\(c))" : "本章讨论")
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(accentColor)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(.vertical, 16)
                            .onAppear {
                                if ep.node.id == episodes.last?.node.id {
                                    Task { await appendNextScrollEpisodeIfPossible() }
                                }
                            }
                        }

                        if let target = scrollPromptNodeID {
                            Button("查看下一章的阅读提示") { openScrollWarning(target) }
                                .buttonStyle(.bordered)
                                .tint(accentColor)
                                .disabled(loadingTransition)
                                .padding(.vertical, 16)
                        } else if appendingNextScroll {
                            HStack {
                                Spacer()
                                ProgressView().tint(accentColor)
                                Text("正在载入下一章…")
                                    .font(.caption)
                                    .foregroundStyle(mutedColor)
                                Spacer()
                            }
                            .padding(.vertical, 16)
                        } else if !hasNext {
                            Text("已读至最新章节")
                                .font(.caption)
                                .foregroundStyle(mutedColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 20)
                        }
                    }
                    .padding(.horizontal, CGFloat(prefs.horizontalMarginPt))
                    .padding(.bottom, 32)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        tracker.recordUserInteraction()
                        chromeVisible.toggle()
                    }
                }
                .onPreferenceChange(ReaderViewport.self) { units in
                    updateViewport(units)
                }
                .onChange(of: scrollJump, initial: true) { _, _ in
                    if let bid = activeBlockID?.nilIfBlank {
                        proxy.scrollTo("blk_\(chapter.node.id)_\(bid)", anchor: .top)
                    }
                }
            }

            let bookSnap = bookProgressIndex.compute(
                nodeID: activeNodeID ?? chapter.node.id,
                chapterIndex: currentChapterIndex,
                chapterRatio: activeChapterProgress,
                atEndOfChapter: activeChapterProgress >= 0.98,
                hasNextChapter: hasNext
            )
            HStack {
                Text(
                    BookProgressIndex.formatNovelScrollFooter(
                        snapshot: bookSnap,
                        chapterIndex: currentChapterIndex,
                        totalChapters: readableNodes.count,
                        chapterRatio: activeChapterProgress
                    )
                )
                .font(.system(size: 11.5).monospacedDigit())
                .foregroundStyle(mutedColor)
                Spacer()
                readerStatusClockBatteryView(color: mutedColor)
            }
            .padding(.horizontal, CGFloat(prefs.horizontalMarginPt))
            .frame(height: 32)
        }
    }

    @ViewBuilder
    private func novelScrollBlockView(
        ep: InkNodeDetailDTO,
        block: InkBodyBlockDTO,
        blockID: String,
        theme: InkReaderThemeID
    ) -> some View {
        let mutedColor = ARGB(theme.mutedHex).color
        let accentColor = ARGB(theme.accentHex).color

        switch block.type {
        case "divider":
            Rectangle()
                .fill(mutedColor.opacity(0.28))
                .frame(height: 1)
                .padding(.vertical, 10)

        case "image":
            let mid = block.mediaID?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let ratio = CGFloat(ep.mediaMeta[mid]?.aspectRatio ?? 1.35)
            let url = mid.isEmpty ? nil : ep.resolveMediaURLString(workID: workID, mediaID: mid, endpoints: context.endpoints)
            VStack(spacing: 4) {
                Button {
                    if let url {
                        lightboxTarget = LightboxTarget(mediaID: mid, url: url, title: block.caption ?? work?.title ?? "插图")
                    }
                } label: {
                    Color.clear
                        .aspectRatio(max(0.35, ratio), contentMode: .fit)
                        .overlay {
                            InkMediaImageView(
                                workID: workID,
                                mediaID: mid,
                                remoteURLString: url,
                                contentMode: .fit,
                                mediaIndex: context.offlineStorage.mediaIndex
                            )
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                .buttonStyle(.plain)

                if let cap = block.caption?.nilIfBlank {
                    Text(cap)
                        .font(.caption)
                        .foregroundStyle(mutedColor)
                }
            }

        default:
            let plain = block.plainText()
            if !plain.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let isHeading = block.style == "heading"
                let isQuote = block.style == "quote"
                let indent = (prefs.firstLineIndent && !isHeading && !isQuote && !plain.hasPrefix("　") && !plain.hasPrefix(" ")) ? "　　" : ""
                let segs = ([NovelStyledSegment(text: indent)] + block.runs.map { NovelStyledSegment(text: $0.text, marks: $0.marks) })
                    .filter { !$0.text.isEmpty }
                let commentCount = prefs.showParagraphComments ? (ep.commentCounts.blocks[blockID] ?? 0) : 0

                VStack(alignment: .leading, spacing: 4) {
                    NovelStyledTextView(
                        segments: segs,
                        fontSize: prefs.fontSizePt * (isHeading ? 1.18 : 1.0),
                        fontID: prefs.fontID,
                        lineSpacing: max(2, prefs.fontSizePt * (prefs.lineHeightMultiplier - 1.15)),
                        isHeading: isHeading,
                        isQuote: isQuote,
                        uniformTextColor: prefs.uniformTextColor,
                        theme: theme
                    )

                    if commentCount > 0 {
                        HStack {
                            Spacer()
                            Button {
                                discussionTarget = DiscussionTarget(
                                    targetType: "BLOCK",
                                    title: "段落吐槽 (\(commentCount))",
                                    subtitle: String(plain.prefix(40)),
                                    nodeID: ep.node.id,
                                    blockID: blockID,
                                    characterID: nil
                                )
                            } label: {
                                HStack(spacing: 3) {
                                    Image(systemName: "bubble.right")
                                    Text("\(commentCount)")
                                }
                                .font(.system(size: 11, weight: .medium))
                                .foregroundStyle(accentColor)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 2)
                                .background(ARGB(theme.surfaceHex).color, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(.leading, isQuote ? 14 : 0)
                .overlay(alignment: .leading) {
                    if isQuote {
                        RoundedRectangle(cornerRadius: 1.5)
                            .fill(accentColor.opacity(0.65))
                            .frame(width: 3)
                    }
                }
            }
        }
    }

    // MARK: - Comic Reader Stage (Webtoon Strip Scroll + Paged LTR / Manga RTL + Lightbox)

    @ViewBuilder
    private func comicStage(chapter: InkNodeDetailDTO, viewportSize: CGSize) -> some View {
        let mode = prefs.comicReadMode
        if mode == .scroll {
            comicStripScrollStage(chapter: chapter, viewportSize: viewportSize)
        } else {
            comicSinglePageStage(chapter: chapter, viewportSize: viewportSize, rtl: mode == .pageRTL)
        }
    }

    private func comicStripScrollStage(chapter: InkNodeDetailDTO, viewportSize: CGSize) -> some View {
        let episodes = scrollEpisodes.isEmpty ? [chapter] : scrollEpisodes
        let hasNext = episodes.last.flatMap { resolveNeighborID(from: $0, direction: 1) } != nil
        let pagesCount = max(1, visibleEpisode?.pages.count ?? chapter.pages.count)
        let bookSnap = bookProgressIndex.computeComicPage(
            episodeNodeID: activeNodeID ?? chapter.node.id,
            episodeIndex: currentChapterIndex,
            pageIndex: activeComicPageIndex,
            pageCount: pagesCount,
            hasNextEpisode: hasNext
        )

        return VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(episodes, id: \.node.id) { ep in
                            let epTitle = InkFormatters.displayNodeTitle(ep.node)
                            ForEach(Array(ep.pages.enumerated()), id: \.offset) { pIdx, page in
                                let url = ep.resolvePageURL(page, workID: workID, endpoints: context.endpoints)
                                let ratio: CGFloat = {
                                    if let w = page.width, let h = page.height, w > 0, h > 0 {
                                        return CGFloat(w) / CGFloat(h)
                                    }
                                    if let metaRatio = ep.mediaMeta[page.mediaID]?.aspectRatio, metaRatio > 0 {
                                        return CGFloat(metaRatio)
                                    }
                                    return 0.70
                                }()
                                let imgComments = ep.commentCounts.images[page.id] ?? 0

                                ZStack(alignment: .bottomTrailing) {
                                    Color.clear
                                        .aspectRatio(max(0.25, ratio), contentMode: .fit)
                                        .overlay {
                                            InkMediaImageView(
                                                workID: workID,
                                                mediaID: page.mediaID,
                                                remoteURLString: url,
                                                contentMode: .fit,
                                                mediaIndex: context.offlineStorage.mediaIndex
                                            )
                                        }
                                        .contentShape(Rectangle())
                                        .onTapGesture(count: 2) {
                                            if let url {
                                                lightboxTarget = LightboxTarget(
                                                    mediaID: page.mediaID,
                                                    url: url,
                                                    title: "\(epTitle) · 第 \(pIdx + 1) 页"
                                                )
                                            }
                                        }
                                        .onTapGesture {
                                            tracker.recordUserInteraction()
                                            chromeVisible.toggle()
                                        }

                                    HStack(spacing: 8) {
                                        if imgComments > 0 {
                                            Button {
                                                discussionTarget = DiscussionTarget(
                                                    targetType: "IMAGE",
                                                    title: "画页讨论 (\(imgComments))",
                                                    subtitle: "\(epTitle) · 第 \(pIdx + 1) 页",
                                                    nodeID: page.id,
                                                    blockID: nil,
                                                    characterID: nil
                                                )
                                            } label: {
                                                Label("\(imgComments)", systemImage: "bubble.right.fill")
                                                    .font(.caption2.weight(.semibold))
                                                    .foregroundStyle(.white)
                                                    .padding(.horizontal, 8)
                                                    .padding(.vertical, 4)
                                                    .background(Color.black.opacity(0.62), in: Capsule())
                                            }
                                            .buttonStyle(.plain)
                                        }
                                        if let url {
                                            Button {
                                                lightboxTarget = LightboxTarget(
                                                    mediaID: page.mediaID,
                                                    url: url,
                                                    title: "\(epTitle) · 第 \(pIdx + 1) 页"
                                                )
                                            } label: {
                                                Image(systemName: "arrow.up.left.and.arrow.down.right")
                                                    .font(.caption2.weight(.semibold))
                                                    .foregroundStyle(.white)
                                                    .padding(6)
                                                    .background(Color.black.opacity(0.55), in: Circle())
                                            }
                                            .buttonStyle(.plain)
                                            .accessibilityLabel("放大查看画页")
                                        }
                                    }
                                    .padding(10)
                                }
                                .id("comic_pg_\(ep.node.id)_\(page.id.nilIfBlank ?? "\(pIdx)")")
                                .readerUnit(ep.node.id, pIdx)
                            }

                            HStack {
                                Text("\(epTitle) · 完")
                                    .font(.caption)
                                    .foregroundStyle(Color.white.opacity(0.6))
                                Spacer()
                                Button {
                                    discussionTarget = DiscussionTarget(
                                        targetType: "CHAPTER",
                                        title: "本话讨论 · \(epTitle)",
                                        subtitle: work?.title,
                                        nodeID: ep.node.id,
                                        blockID: nil,
                                        characterID: nil
                                    )
                                } label: {
                                    let c = ep.commentCounts.chapter
                                    Text(c > 0 ? "本话讨论 (\(c))" : "本话讨论")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(palette.accent.color)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 18)
                            .background(Color.white.opacity(0.05))
                            .onAppear {
                                if ep.node.id == episodes.last?.node.id {
                                    Task { await appendNextScrollEpisodeIfPossible() }
                                }
                            }
                        }

                        if let target = scrollPromptNodeID {
                            Button("查看下一话的阅读提示") { openScrollWarning(target) }
                                .buttonStyle(.bordered)
                                .tint(.white)
                                .disabled(loadingTransition)
                                .padding(.vertical, 16)
                        } else if appendingNextScroll {
                            ProgressView()
                                .tint(.white)
                                .padding(.vertical, 20)
                        }
                    }
                }
                .onPreferenceChange(ReaderViewport.self) { units in
                    updateViewport(units)
                }
                .onChange(of: scrollJump, initial: true) { _, _ in
                    if let targetPID = activeComicPageID?.nilIfBlank {
                        proxy.scrollTo("comic_pg_\(chapter.node.id)_\(targetPID)", anchor: .top)
                    } else if activeComicPageIndex > 0, chapter.pages.indices.contains(activeComicPageIndex) {
                        let p = chapter.pages[activeComicPageIndex]
                        proxy.scrollTo("comic_pg_\(chapter.node.id)_\(p.id.nilIfBlank ?? "\(activeComicPageIndex)")", anchor: .top)
                    }
                }
            }

            HStack {
                Text(BookProgressIndex.formatComicFooter(snapshot: bookSnap, pageIndex: activeComicPageIndex, pageCount: pagesCount))
                    .font(.system(size: 11.5).monospacedDigit())
                    .foregroundStyle(Color.white.opacity(0.65))
                Spacer()
                readerStatusClockBatteryView(color: Color.white.opacity(0.65))
            }
            .padding(.horizontal, 16)
            .frame(height: 30)
        }
    }

    private func comicSinglePageStage(chapter: InkNodeDetailDTO, viewportSize: CGSize, rtl: Bool) -> some View {
        let pages = chapter.pages
        let total = max(1, pages.count)
        let hasNext = resolveNeighborID(from: chapter, direction: 1) != nil
        let bookSnap = bookProgressIndex.computeComicPage(
            episodeNodeID: chapter.node.id,
            episodeIndex: currentChapterIndex,
            pageIndex: activeComicPageIndex,
            pageCount: total,
            hasNextEpisode: hasNext
        )

        let tabSelection = Binding<Int>(
            get: {
                let clamped = min(total - 1, max(0, activeComicPageIndex))
                return rtl ? (total - 1 - clamped) : clamped
            },
            set: { visualIdx in
                let logical = rtl ? (total - 1 - visualIdx) : visualIdx
                let clamped = min(total - 1, max(0, logical))
                if clamped != activeComicPageIndex, pages.indices.contains(clamped) {
                    if chromeVisible { chromeVisible = false }
                    recordComicProgress(episode: chapter, page: pages[clamped], pageIndex: clamped)
                }
            }
        )

        return VStack(spacing: 0) {
            if pages.isEmpty {
                Spacer()
                Text("本话暂无画页")
                    .bentoType(.body)
                    .foregroundStyle(Color.white.opacity(0.7))
                Spacer()
            } else {
                TabView(selection: tabSelection) {
                    ForEach(0..<total, id: \.self) { visualIdx in
                        let logicalIdx = rtl ? (total - 1 - visualIdx) : visualIdx
                        let page = pages[logicalIdx]
                        let url = chapter.resolvePageURL(page, workID: workID, endpoints: context.endpoints)

                        ZStack {
                            InkMediaImageView(
                                workID: workID,
                                mediaID: page.mediaID,
                                remoteURLString: url,
                                contentMode: .fit,
                                mediaIndex: context.offlineStorage.mediaIndex
                            )
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .contentShape(Rectangle())
                            .onTapGesture(count: 2) {
                                if let url {
                                    lightboxTarget = LightboxTarget(
                                        mediaID: page.mediaID,
                                        url: url,
                                        title: "\(InkFormatters.displayNodeTitle(chapter.node)) · 第 \(logicalIdx + 1) 页"
                                    )
                                }
                            }
                            .gesture(
                                SpatialTapGesture()
                                    .onEnded { event in
                                        handleComicSinglePageTap(
                                            location: event.location,
                                            width: viewportSize.width,
                                            chapter: chapter,
                                            rtl: rtl
                                        )
                                    }
                            )
                        }
                        .tag(visualIdx)
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
            }

            HStack {
                Text(
                    BookProgressIndex.formatComicFooter(
                        snapshot: bookSnap,
                        pageIndex: activeComicPageIndex,
                        pageCount: total,
                        rtl: rtl
                    )
                )
                .font(.system(size: 11.5).monospacedDigit())
                .foregroundStyle(Color.white.opacity(0.65))
                Spacer()
                readerStatusClockBatteryView(color: Color.white.opacity(0.65))
            }
            .padding(.horizontal, 16)
            .frame(height: 30)
        }
    }

    // MARK: - Top & Bottom Chrome + Floating Banners

    private func readerTopChrome(isNight: Bool) -> some View {
        let barBg = isNight ? Color(red: 0.09, green: 0.10, blue: 0.12).opacity(0.96) : Color(red: 0.99, green: 0.98, blue: 0.96).opacity(0.96)
        let ink = isNight ? Color(white: 0.92) : Color(white: 0.13)
        let muted = isNight ? Color(white: 0.60) : Color(white: 0.43)
        let chapterTitle = visibleEpisode.map { InkFormatters.displayNodeTitle($0.node) } ?? ""
        let isBookmarked = !matchingCurrentBookmarks.isEmpty
        let chapterComments = visibleEpisode?.commentCounts.chapter ?? 0

        return VStack(spacing: 0) {
            HStack(spacing: 6) {
                Button {
                    closeAndFlush()
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(ink)
                        .frame(width: 40, height: 40)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("退出阅读器")

                VStack(alignment: .leading, spacing: 1) {
                    Text(work?.title ?? "阅读器")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(ink)
                        .lineLimit(1)

                    let epochPart = tracker.readingEpoch > 1 ? " · 第\(tracker.readingEpoch)周目" : ""
                    let syncPart = tracker.syncStatusLabel.isEmpty ? "" : " · \(tracker.syncStatusLabel)"
                    Text("\(chapterTitle)\(epochPart)\(syncPart)")
                        .font(.system(size: 11.5))
                        .foregroundStyle(muted)
                        .lineLimit(1)
                }
                Spacer(minLength: 4)

                Button {
                    if let ch = visibleEpisode {
                        discussionTarget = DiscussionTarget(
                            targetType: "CHAPTER",
                            title: "\(isGallery ? "本话" : "本章")讨论 · \(chapterTitle)",
                            subtitle: work?.title,
                            nodeID: ch.node.id,
                            blockID: nil,
                            characterID: nil
                        )
                    }
                } label: {
                    Image(systemName: "bubble.left")
                        .foregroundStyle(chapterComments > 0 ? palette.accent.color : ink)
                        .frame(width: 38, height: 38)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isGallery ? "本话讨论" : "本章讨论")

                Button {
                    Task { await toggleCurrentBookmark() }
                } label: {
                    Image(systemName: isBookmarked ? "bookmark.fill" : "bookmark")
                        .foregroundStyle(isBookmarked ? palette.accent.color : ink)
                        .frame(width: 38, height: 38)
                }
                .buttonStyle(.plain)
                .disabled(bookmarkBusy)
                .accessibilityLabel(isBookmarked ? "移除书签" : "添加书签")

                Menu {
                    Button(chapterComments > 0 ? "\(isGallery ? "本话" : "本章")讨论（\(chapterComments)）" : "\(isGallery ? "本话" : "本章")讨论") {
                        if let ch = visibleEpisode {
                            discussionTarget = DiscussionTarget(
                                targetType: "CHAPTER",
                                title: "\(isGallery ? "本话" : "本章")讨论 · \(chapterTitle)",
                                subtitle: work?.title,
                                nodeID: ch.node.id,
                                blockID: nil,
                                characterID: nil
                            )
                        }
                    }
                    Button("作品详情页") {
                        chromeVisible = false
                        onPushRoute(.workDetail(workID))
                    }
                    if !workEssays.isEmpty || isGallery {
                        Button("作者随笔") {
                            chromeVisible = false
                            onPushRoute(.essays(workID))
                        }
                    }
                    if !localOnly, work?.canOpenDownloadMenu == true {
                        Button("离线缓存章节") { showDownloadSheet = true }
                    }
                    Button("重新加载本章") {
                        if let nid = visibleEpisode?.node.id {
                            Task { await loadChapter(nodeID: nid, startFromEnd: false, forceNetwork: true) }
                        }
                    }
                    Button("从头重读（开启新周目）") {
                        if let first = readableNodes.first {
                            saveUndoSnapshot()
                            tracker.startNewReadingEpoch()
                            Task { await loadChapter(nodeID: first.id, startFromEnd: false) }
                        }
                    }
                    Button("举报本章内容", role: .destructive) {
                        if context.session.isSignedIn {
                            if let episode = visibleEpisode {
                                reportTarget = ReportTarget(id: episode.node.id, title: chapterTitle)
                            }
                        } else {
                            Task { await context.session.signIn() }
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .foregroundStyle(ink)
                        .frame(width: 38, height: 38)
                }
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 6)
            Divider()
        }
        .background(barBg)
    }

    private func readerBottomChrome(isNight: Bool) -> some View {
        let barBg = isNight ? Color(red: 0.09, green: 0.10, blue: 0.12).opacity(0.96) : Color(red: 0.99, green: 0.98, blue: 0.96).opacity(0.96)
        let ink = isNight ? Color(white: 0.92) : Color(white: 0.13)
        let muted = isNight ? Color(white: 0.60) : Color(white: 0.43)
        let unit = isGallery ? "话" : "章"
        let maxIdx = max(0, readableNodes.count - 1)

        return VStack(spacing: 0) {
            Divider()

            if let undo = undoAnchor {
                HStack {
                    Spacer()
                    Button {
                        undoAnchor = nil
                        Task {
                            await jumpToTarget(
                                InkResolvedReaderTarget(
                                    episodeNodeID: undo.nodeID,
                                    blockID: undo.blockID,
                                    charOffset: undo.charOffset,
                                    comicPageID: undo.comicPageID,
                                    pageIndex: undo.pageIndex,
                                    chapterProgress: undo.chapterProgress
                                )
                            )
                        }
                    } label: {
                        Label("返回上一阅读位置", systemImage: "arrow.uturn.backward")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(palette.accent.color)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 5)
                            .background(palette.accentSoft.color, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
            }

            // Chapter Slider & Prev/Next Chapter Buttons
            HStack(spacing: 10) {
                Button("上一\(unit)") {
                    Task { await stepNeighborChapter(direction: -1, startFromEnd: false) }
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(currentChapterIndex > 0 ? ink : muted.opacity(0.45))
                .disabled(currentChapterIndex <= 0)

                if readableNodes.count > 1 {
                    Slider(
                        value: Binding(
                            get: { Double(min(maxIdx, max(0, currentChapterIndex))) },
                            set: { newVal in
                                let idx = min(maxIdx, max(0, Int(newVal.rounded())))
                                if idx != currentChapterIndex, readableNodes.indices.contains(idx) {
                                    saveUndoSnapshot()
                                    hasManualNavigation = true
                                    tracker.markNavigationIntent("EXPLICIT_JUMP")
                                    let targetID = readableNodes[idx].id
                                    Task { await loadChapter(nodeID: targetID, startFromEnd: false) }
                                }
                            }
                        ),
                        in: 0...Double(max(1, maxIdx)),
                        step: 1
                    )
                    .tint(palette.accent.color)
                } else {
                    Spacer()
                }

                Button("下一\(unit)") {
                    Task { await stepNeighborChapter(direction: 1, startFromEnd: false) }
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(currentChapterIndex < maxIdx ? ink : muted.opacity(0.45))
                .disabled(currentChapterIndex >= maxIdx)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)

            // 4 Main Action Buttons (目录 / 角色与设定 / 夜间|日间 / 设置)
            HStack(spacing: 0) {
                chromeBottomButton(icon: "list.bullet", label: "目录", ink: ink) {
                    showTocSheet = true
                }
                chromeBottomButton(icon: "person.2", label: "角色与设定", ink: ink) {
                    showSupplementalSheet = true
                }
                chromeBottomButton(
                    icon: resolvedTheme.isDark ? "sun.max" : "moon",
                    label: resolvedTheme.isDark ? "日间" : "夜间",
                    ink: ink
                ) {
                    context.localStore.updatePreferences { p in
                        if resolvedTheme.isDark {
                            p.readerThemeMode = .day
                            p.readerThemeID = p.lastDayThemeID
                        } else {
                            p.lastDayThemeID = resolvedTheme
                            p.readerThemeMode = .night
                            p.readerThemeID = .night
                        }
                    }
                }
                chromeBottomButton(icon: "textformat.size", label: "设置", ink: ink) {
                    showSettingsSheet = true
                }
            }
            .padding(.horizontal, 8)
            .padding(.bottom, 8)
        }
        .background(barBg)
    }

    private func chromeBottomButton(icon: String, label: String, ink: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 19, weight: .medium))
                Text(label)
                    .font(.system(size: 11, weight: .medium))
            }
            .foregroundStyle(ink)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 6)
        }
        .buttonStyle(.plain)
    }

    private func chapterTransitionPill(isNight: Bool) -> some View {
        let bg = isNight ? Color(white: 0.14).opacity(0.94) : Color.white.opacity(0.95)
        let fg = isNight ? Color.white : Color.black

        return HStack(spacing: 8) {
            if loadingTransition {
                ProgressView().scaleEffect(0.75)
                Text("正在载入章节…")
                    .font(.caption)
                    .foregroundStyle(fg)
            } else if let err = transitionError {
                Text(err)
                    .font(.caption)
                    .foregroundStyle(palette.danger.color)
                    .lineLimit(1)
                Button("重试") {
                    if let retry = retryChapter {
                        Task { await loadChapter(nodeID: retry.id, startFromEnd: retry.end, forceNetwork: true,
                                                 preserveAnchors: retry.preserve, target: retry.target) }
                    }
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(palette.accent.color)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 7)
        .background(bg, in: Capsule())
    }

    private func floatingTopBanner(text: String, isError: Bool, isNight: Bool) -> some View {
        HStack(spacing: 6) {
            Circle()
                .fill(isError ? palette.danger.color : palette.accent.color)
                .frame(width: 6, height: 6)
            Text(text)
                .font(.caption.weight(.medium))
                .foregroundStyle(.white)
                .lineLimit(1)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 7)
        .background(Color.black.opacity(0.82), in: Capsule())
        .allowsHitTesting(false)
    }

    private func syncFloatingPill(event: InkReaderSyncUIEvent, isNight: Bool) -> some View {
        let bg = isNight ? Color(red: 0.12, green: 0.14, blue: 0.18).opacity(0.96) : Color.white.opacity(0.97)
        let fg = isNight ? Color.white : Color.black

        return VStack(alignment: .leading, spacing: 8) {
            Text(event.message)
                .font(.caption.weight(.medium))
                .foregroundStyle(fg)
                .lineLimit(2)

            HStack(spacing: 10) {
                Spacer()
                switch event {
                case .conflictChoice(_, _, let localLoc, let remoteLoc, _, let ackSeq, _):
                    Button("以本机为准") {
                        Task {
                            _ = await tracker.resolveConflict(
                                adoptRemote: false,
                                ackCursorSeq: ackSeq,
                                localLocator: localLoc,
                                remoteLocator: remoteLoc
                            )
                        }
                    }
                    .font(.caption.weight(.medium))
                    .foregroundStyle(fg.opacity(0.7))

                    Button("跳转同步") {
                        Task {
                            if let target = await tracker.resolveConflict(
                                adoptRemote: true,
                                ackCursorSeq: ackSeq,
                                localLocator: localLoc,
                                remoteLocator: remoteLoc
                            ), let resolved = InkReaderResumeResolver.targetFromLocator(target, work: work) {
                                saveUndoSnapshot()
                                await jumpToTarget(resolved)
                            }
                        }
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.accent.color)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(palette.accentSoft.color, in: Capsule())

                case .fastForwardWithUndo(let seq, _, let undoLoc, _, _):
                    if let undoLoc {
                        Button("撤销") {
                            Task {
                                if let chosen = await tracker.resolveConflict(
                                    adoptRemote: false, ackCursorSeq: tracker.knownServerCursorSeq,
                                    localLocator: undoLoc, remoteLocator: nil
                                ), let resolved = InkReaderResumeResolver.targetFromLocator(chosen, work: work) {
                                    await jumpToTarget(resolved)
                                }
                            }
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.accent.color)
                    }
                    Button("知道了") {
                        tracker.dismissSyncEvent(seq)
                    }
                    .font(.caption)
                    .foregroundStyle(fg.opacity(0.7))

                case .editionChanged(let seq, _):
                    Button("稍后") {
                        tracker.dismissSyncEvent(seq)
                    }
                    .font(.caption)
                    .foregroundStyle(fg.opacity(0.7))

                    Button("立即刷新") {
                        tracker.dismissSyncEvent(seq)
                        Task {
                            await paginationCache.clear()
                            await bootstrapReader(force: true)
                        }
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.accent.color)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(palette.accentSoft.color, in: Capsule())
                }
            }
        }
        .padding(12)
        .background(bg, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .shadow(color: Color.black.opacity(0.18), radius: 10, y: 3)
    }

    private func bannedChapterOverlay(reason: String?) -> some View {
        BentoCard {
            Label("该章节当前禁止查看", systemImage: "nosign").bentoType(.sectionTitle)
            Text(reason?.nilIfBlank ?? "根据社区规范，该内容已被禁止访问。").bentoType(.body)
            Button("打开目录") { showTocSheet = true }.buttonStyle(BentoSecondaryButtonStyle())
        }
        .padding(BentoSpacing.inset)
    }

    private func readerStatusClockBatteryView(color: Color) -> some View {
        HStack(spacing: 6) {
            Text(statusClockText)
                .font(.system(size: 11.5).monospacedDigit())
            if batteryLevel >= 0 {
                let pct = Int((batteryLevel * 100).rounded())
                Text("\(pct)%")
                    .font(.system(size: 11).monospacedDigit())
            }
        }
        .foregroundStyle(color)
    }

    // MARK: - Reader Lifecycle, Loading, Pagination & Navigation Logic

    private func bootstrapReader(force: Bool) async {
        loadingInitial = currentChapter == nil
        fatalError = nil

        let uid = context.activeUserID
        let authed = uid != nil && !context.session.authStatus.requiresReauth
        let localRecord = context.localStore.localReadHistory(userID: uid).first { $0.workID == workID }

        validatedDownloadEdition = nil
        let requested = activeNodeID ?? initialNodeID ?? localRecord?.effectiveEpisodeNodeID ?? localRecord?.nodeID
        let downloaded: InkReaderBundleDTO?
        if localOnly {
            downloaded = await context.offlineStorage.localReaderBundle(workID: workID, nodeID: requested)
        } else if !force {
            downloaded = await context.offlineStorage.downloadedReaderBundle(workID: workID, nodeID: requested)
        } else {
            downloaded = nil
        }
        guard context.isCurrentAccount, !Task.isCancelled else { return }
        if let downloaded, let chapter = downloaded.node {
            work = downloaded.work
            workWarning = nil
            tracker.seed(work: downloaded.work, localRecord: localRecord)
            let resume = InkReaderResumeResolver.resolveInitialTarget(
                explicitNode: explicitNode, routeNodeID: requested,
                targetBlockID: initialTargetBlockID, targetCharOffset: initialTargetCharOffset,
                targetPageID: initialTargetPageID, targetPageIndex: initialTargetPageIndex,
                work: downloaded.work, localRecord: localRecord, authenticated: false
            )
            if resume.episodeNodeID == chapter.node.id {
                activeBlockID = resume.blockID
                activeCharOffset = resume.charOffset
                activeComicPageID = resume.comicPageID
                activeComicPageIndex = resume.pageIndex ?? 0
                activeChapterProgress = resume.chapterProgress
            }
            applyLoadedPrimaryChapter(chapter)
            loadingInitial = false
            if localOnly { return }

            // Display only a completed local chapter while the small status request runs.
            // Never use the response to authorize a new chapter or download.
            let request = chapterRequest
            do {
                let current = try await context.workRepository.downloadIsCurrent(downloaded.work)
                guard context.isCurrentAccount, !Task.isCancelled, request == chapterRequest else { return }
                if current {
                    validatedDownloadEdition = downloaded.work.editionVersion
                    await loadReaderExtras(authed: authed, force: false, pendingSync: localRecord?.pendingSync == true)
                    return
                }
            } catch {
                guard context.isCurrentAccount, !Task.isCancelled else { return }
                if InkErrorMapper.wrap(error).revokesInkAccess {
                    revokeReaderContent(error)
                    return
                }
                guard request == chapterRequest else { return }
            }
            currentChapter = nil
            preparedCurrent = nil
            scrollEpisodes = []
            work = nil
            loadingInitial = true
        } else if localOnly {
            loadingInitial = false
            fatalError = "本机尚无完整的离线章节"
            return
        }

        if authed, localRecord?.pendingSync == true {
            await context.syncPendingLocalProgress(workIDFilter: workID)
        }
        if authed {
            await context.syncPendingLocalBookmarks(workIDFilter: workID)
        }

        let refreshedLocal = context.localStore.localReadHistory(userID: uid).first { $0.workID == workID }

        func acceptWork(_ detail: InkWorkDetailDTO) -> Bool {
            clearNeighborPreviews()
            workWarning = detail.requiresWarning ? detail : nil
            if !detail.requiresWarning {
                work = detail
                if !force, context.downloadManager.catalog[workID]?.editionVersion == detail.editionVersion {
                    validatedDownloadEdition = detail.editionVersion
                }
                return true
            }
            chapterRequest += 1
            work = nil
            currentChapter = nil
            preparedCurrent = nil
            workEssays = []
            scrollEpisodes = []
            loadingInitial = false
            return false
        }

        do {
            let bundle = try await context.workRepository.getReaderBundle(
                workID: workID,
                nodeID: activeNodeID ?? initialNodeID,
                includeBookmarks: authed
            )
            guard acceptWork(bundle.work) else { return }
            if authed && !bundle.bookmarks.isEmpty {
                cloudBookmarks = bundle.bookmarks
            }

            tracker.seed(work: bundle.work, localRecord: refreshedLocal)

            let target = InkReaderResumeResolver.resolveInitialTarget(
                explicitNode: explicitNode,
                routeNodeID: activeNodeID ?? initialNodeID,
                targetBlockID: initialTargetBlockID,
                targetCharOffset: initialTargetCharOffset,
                targetPageID: initialTargetPageID,
                targetPageIndex: initialTargetPageIndex,
                work: bundle.work,
                localRecord: refreshedLocal,
                authenticated: authed
            )

            guard let targetEpisodeID = target.episodeNodeID?.nilIfBlank
                    ?? bundle.resolvedNodeID?.nilIfBlank
                    ?? bundle.work.readableDirectoryNodes().first?.id else {
                fatalError = "该作品尚未发布可读章节"
                loadingInitial = false
                return
            }

            activeNodeID = targetEpisodeID
            activeBlockID = target.blockID
            activeCharOffset = target.charOffset
            activeComicPageID = target.comicPageID
            activeComicPageIndex = target.pageIndex ?? 0
            activeChapterProgress = target.chapterProgress

            if let bundleNode = bundle.node, bundleNode.node.id == targetEpisodeID {
                applyLoadedPrimaryChapter(bundleNode)
                Task { await prefetchNeighbors(around: bundleNode) }
            } else {
                await loadChapter(nodeID: targetEpisodeID, startFromEnd: false, forceNetwork: force, preserveAnchors: true)
            }
        } catch {
            if InkErrorMapper.wrap(error).revokesEntireInkWork {
                revokeReaderContent(error)
                return
            }
            do {
                let loadedWork = try await context.workRepository.getWorkDetail(workID: workID, force: force)
                guard acceptWork(loadedWork) else { return }
                tracker.seed(work: loadedWork, localRecord: refreshedLocal)
                let target = InkReaderResumeResolver.resolveInitialTarget(
                    explicitNode: explicitNode,
                    routeNodeID: activeNodeID ?? initialNodeID,
                    targetBlockID: initialTargetBlockID,
                    targetCharOffset: initialTargetCharOffset,
                    targetPageID: initialTargetPageID,
                    targetPageIndex: initialTargetPageIndex,
                    work: loadedWork,
                    localRecord: refreshedLocal,
                    authenticated: authed
                )
                if let epID = target.episodeNodeID?.nilIfBlank ?? loadedWork.readableDirectoryNodes().first?.id {
                    activeNodeID = epID
                    activeBlockID = target.blockID
                    activeCharOffset = target.charOffset
                    activeComicPageID = target.comicPageID
                    activeComicPageIndex = target.pageIndex ?? 0
                    activeChapterProgress = target.chapterProgress
                    await loadChapter(nodeID: epID, startFromEnd: false, forceNetwork: force, preserveAnchors: true)
                } else {
                    fatalError = "该作品暂无可读章节"
                }
            } catch {
                if InkErrorMapper.wrap(error).revokesInkAccess {
                    revokeReaderContent(error)
                    return
                }
                fatalError = InkErrorMapper.describe(error)
            }
        }

        loadingInitial = false

        await loadReaderExtras(authed: authed, force: force, pendingSync: refreshedLocal?.pendingSync == true)
    }

    private func loadReaderExtras(authed: Bool, force: Bool, pendingSync: Bool) async {
        // Secondary non-blocking fetches: essays, bookmarks, live reading session, mark seen
        if let loadedWork = work, currentChapter?.requiresWarning != true {
            if !loadedWork.isGallery,
               let ess = try? await context.workRepository.listEssays(workID: workID, force: force) {
                workEssays = ess.essays
            }
            if authed {
                if cloudBookmarks.isEmpty,
                   let bms = try? await context.libraryRepository.listBookmarks(workID: workID, force: force) {
                    cloudBookmarks = bms.bookmarks
                }
                _ = try? await context.libraryRepository.markSeen(workID: workID)
                if let remoteLoc = await tracker.openOnlineSessionIfAuthenticated(),
                   !explicitNode,
                   !hasManualNavigation,
                   !pendingSync,
                   let remoteTarget = InkReaderResumeResolver.targetFromLocator(remoteLoc, work: loadedWork),
                   let remoteEp = remoteTarget.episodeNodeID,
                   remoteEp != activeNodeID {
                    await jumpToTarget(remoteTarget)
                    showBanner("已同步云端最新阅读位置")
                }
            }
        }
    }

    private func readerNode(_ id: String, force: Bool = false) async throws -> InkNodeDetailDTO {
        if !localOnly {
            if !force, let work, validatedDownloadEdition == work.editionVersion,
               let saved = await context.offlineStorage.downloadedNode(in: work, nodeID: id),
               context.isCurrentAccount { return saved }
            let fresh = try await context.workRepository.getNode(workID: workID, nodeID: id, force: force)
            if force || fresh.requiresWarning || fresh.editionVersion != validatedDownloadEdition {
                validatedDownloadEdition = nil
            }
            return fresh
        }
        guard let node = await context.offlineStorage.readNode(workID: workID, nodeID: id),
              context.isCurrentAccount else {
            throw ApiError(statusCode: 0, errorCode: "offline.missing_node", serverMessage: "本章尚未下载")
        }
        return node
    }

    private func loadChapter(
        nodeID: String,
        startFromEnd: Bool,
        forceNetwork: Bool = false,
        preserveAnchors: Bool = false,
        target: InkResolvedReaderTarget? = nil
    ) async {
        guard let cleanID = nodeID.nilIfBlank else { return }
        chapterRequest += 1
        let request = chapterRequest
        loadingTransition = true
        transitionError = nil
        retryChapter = nil

        func commit(_ chapter: InkNodeDetailDTO) {
            startFromChapterEnd = startFromEnd
            if let target {
                activeBlockID = target.blockID
                activeCharOffset = target.charOffset
                activeComicPageID = target.comicPageID
                activeComicPageIndex = target.pageIndex ?? 0
                activeChapterProgress = target.chapterProgress
            } else if !preserveAnchors {
                activeBlockID = nil
                activeCharOffset = 0
                activeComicPageID = nil
                activeComicPageIndex = 0
                activeChapterProgress = startFromEnd ? 1.0 : 0.0
            }
            applyLoadedPrimaryChapter(chapter)
        }

        do {
            let loaded = try await readerNode(cleanID, force: forceNetwork)
            guard chapterRequest == request else { return }
            if let redirect = loaded.redirectNodeID?.nilIfBlank, redirect != cleanID {
                let redirected = try await readerNode(redirect, force: forceNetwork)
                guard chapterRequest == request else { return }
                commit(redirected)
                loadingTransition = false
                await prefetchNeighbors(around: redirected)
                return
            }
            commit(loaded)
            loadingTransition = false
            await prefetchNeighbors(around: loaded)
        } catch {
            guard chapterRequest == request else { return }
            loadingTransition = false
            let denied = InkErrorMapper.wrap(error)
            if denied.revokesEntireInkWork || (denied.revokesInkAccess && visibleEpisode?.node.id == cleanID) {
                revokeReaderContent(error)
                return
            }
            if denied.revokesInkAccess { clearNeighborPreviews() }
            retryChapter = (cleanID, startFromEnd, preserveAnchors, target)
            let msg = InkErrorMapper.describe(error)
            if currentChapter == nil {
                fatalError = msg
            } else {
                transitionError = msg
            }
        }
    }

    private func clearNeighborPreviews() {
        neighborRequest += 1
        previewDeadline = nil
        prevNeighborChapter = nil
        nextNeighborChapter = nil
        preparedPrev = nil
        preparedNext = nil
    }

    private func revokeReaderContent(_ error: Error) {
        validatedDownloadEdition = nil
        clearNeighborPreviews()
        chapterRequest += 1
        currentChapter = nil
        preparedCurrent = nil
        scrollEpisodes = []
        work = nil
        workEssays = []
        workWarning = nil
        loadingInitial = false
        fatalError = InkErrorMapper.describe(error)
    }

    private func applyLoadedPrimaryChapter(_ chapter: InkNodeDetailDTO) {
        clearNeighborPreviews()
        if currentChapter != chapter {
            preparedCurrent = nil
            primaryGeneration += 1
        }
        currentChapter = chapter
        activeNodeID = chapter.node.id.nilIfBlank ?? activeNodeID
        scrollEpisodes = [chapter]
        unexpectedScrollWarning = nil
        if chapter.requiresWarning {
            preparedCurrent = nil
            preparedPrev = nil
            preparedNext = nil
            prevNeighborChapter = nil
            nextNeighborChapter = nil
            return
        }
        scrollJump += 1

        if isGallery {
            let pages = chapter.pages
            if let targetPID = activeComicPageID?.nilIfBlank,
               let idx = pages.firstIndex(where: { $0.id == targetPID }) {
                activeComicPageIndex = idx
            } else if startFromChapterEnd && !pages.isEmpty {
                activeComicPageIndex = pages.count - 1
            } else {
                activeComicPageIndex = min(max(0, activeComicPageIndex), max(0, pages.count - 1))
            }
            if pages.indices.contains(activeComicPageIndex) {
                recordComicProgress(episode: chapter, page: pages[activeComicPageIndex], pageIndex: activeComicPageIndex)
            }
        }
    }

    private func restoreVisibleEpisode() {
        guard let episode = scrollEpisodes.first(where: { $0.node.id == activeNodeID }) else { return }
        applyLoadedPrimaryChapter(episode)
        Task { await prefetchNeighbors(around: episode) }
    }

    private func prefetchNeighbors(around chapter: InkNodeDetailDTO) async {
        guard currentChapter == chapter else { return }
        clearNeighborPreviews()
        let request = neighborRequest
        guard !localOnly, validatedDownloadEdition == nil, let directory = work, chapter.permitsOffline, directory.canPreview(chapter.node.id),
              chapter.editionVersion == directory.editionVersion else { return }
        let prevID = resolveNeighborID(from: chapter, direction: -1)
        let nextID = resolveNeighborID(from: chapter, direction: 1)

        let batchIDs = [prevID, nextID].compactMap { $0 }
        let nodes: [String: InkNodeDetailDTO]
        do {
            nodes = try await context.workRepository.prefetchNodes(work: directory, nodeIDs: batchIDs)
        } catch {
            if request == neighborRequest, !Task.isCancelled, InkErrorMapper.wrap(error).revokesEntireInkWork {
                revokeReaderContent(error)
            }
            return
        }
        guard !Task.isCancelled, request == neighborRequest, currentChapter == chapter,
              work?.editionVersion == directory.editionVersion else { return }
        if let prevID, work?.canPreview(prevID) == true { prevNeighborChapter = nodes[prevID] }
        if let nextID, work?.canPreview(nextID) == true { nextNeighborChapter = nodes[nextID] }
        // Keep a short-lived neighbor preview, never a permanent grant to turn into a stale chapter.
        if prevNeighborChapter != nil || nextNeighborChapter != nil {
            previewDeadline = .now.advanced(by: .seconds(15))
        }
    }

    private func repaginateNovelChapters(chapter: InkNodeDetailDTO, spec: NovelPaginationSpec) async {
        let hasNext = resolveNeighborID(from: chapter, direction: 1) != nil
        let curTitle = readableNodes.first(where: { $0.id == chapter.node.id }).map(InkFormatters.displayNodeTitle)
            ?? InkFormatters.displayNodeTitle(chapter.node)
        let curEssays = essaysIndex.resolveForChapter(chapterNodeID: chapter.node.id, hasNextChapter: hasNext)

        let prepared = await paginationCache.prepare(
            workID: workID,
            nodeDetail: chapter,
            chapterTitle: curTitle,
            spec: spec,
            endpoints: context.endpoints,
            trailingEssays: curEssays
        )

        guard !Task.isCancelled, currentChapter == chapter else { return }
        let targetIdx: Int
        if startFromChapterEnd && activeBlockID == nil {
            targetIdx = max(0, prepared.pageCount - 1)
        } else {
            targetIdx = prepared.resolvePageIndex(
                blockID: activeBlockID,
                charOffset: activeCharOffset,
                fallbackProgress: activeChapterProgress
            )
        }

        preparedCurrent = prepared
        activeNovelPageIndex = targetIdx
        startFromChapterEnd = false
        if prepared.pages.indices.contains(targetIdx) {
            let slice = prepared.pages[targetIdx]
            // A reflow can put the saved character halfway down a page. Do not
            // advance or rewind the locator every time layout or prefetch changes.
            if activeBlockID == nil {
                activeBlockID = slice.anchorBlockID
                activeCharOffset = slice.anchorCharOffset
            }
            activeChapterProgress = slice.chapterProgress
            recordNovelSliceProgress(chapter: chapter, slice: slice, countedTurn: false)
        }

        if let prev = prevNeighborChapter {
            let pTitle = readableNodes.first(where: { $0.id == prev.node.id }).map(InkFormatters.displayNodeTitle)
                ?? InkFormatters.displayNodeTitle(prev.node)
            let pEssays = essaysIndex.resolveForChapter(chapterNodeID: prev.node.id, hasNextChapter: true)
            let prior = await paginationCache.prepare(
                workID: workID,
                nodeDetail: prev,
                chapterTitle: pTitle,
                spec: spec,
                endpoints: context.endpoints,
                trailingEssays: pEssays
            )
            guard !Task.isCancelled, prevNeighborChapter == prev, work?.canPreview(prev.node.id) == true else { return }
            preparedPrev = prior
        } else {
            preparedPrev = nil
        }

        if let next = nextNeighborChapter {
            let nHasNext = resolveNeighborID(from: next, direction: 1) != nil
            let nTitle = readableNodes.first(where: { $0.id == next.node.id }).map(InkFormatters.displayNodeTitle)
                ?? InkFormatters.displayNodeTitle(next.node)
            let nEssays = essaysIndex.resolveForChapter(chapterNodeID: next.node.id, hasNextChapter: nHasNext)
            let following = await paginationCache.prepare(
                workID: workID,
                nodeDetail: next,
                chapterTitle: nTitle,
                spec: spec,
                endpoints: context.endpoints,
                trailingEssays: nEssays
            )
            guard !Task.isCancelled, nextNeighborChapter == next, work?.canPreview(next.node.id) == true else { return }
            preparedNext = following
        } else {
            preparedNext = nil
        }
    }

    private func handleNovelPageCommit(nodeID: String, pageIndex: Int, slice: NovelPageSlice) {
        if nodeID == currentChapter?.node.id {
            activeNovelPageIndex = pageIndex
            activeBlockID = slice.anchorBlockID
            activeCharOffset = slice.anchorCharOffset
            activeChapterProgress = slice.chapterProgress
            if let ch = currentChapter {
                recordNovelSliceProgress(chapter: ch, slice: slice, countedTurn: true)
            }
        } else if let next = nextNeighborChapter, nodeID == next.node.id, let prepNext = preparedNext,
                  let deadline = previewDeadline, ContinuousClock.now < deadline,
                  work?.canPreview(nodeID) == true, work?.editionVersion == next.editionVersion {
            // Seamless cross-chapter turn forward!
            clearNeighborPreviews()
            currentChapter = next
            scrollEpisodes = [next]
            preparedCurrent = prepNext
            nextNeighborChapter = nil
            preparedNext = nil
            activeNodeID = next.node.id
            activeNovelPageIndex = pageIndex
            activeBlockID = slice.anchorBlockID
            activeCharOffset = slice.anchorCharOffset
            activeChapterProgress = slice.chapterProgress
            recordNovelSliceProgress(chapter: next, slice: slice, countedTurn: true)
            Task { await prefetchNeighbors(around: next) }
        } else if let prev = prevNeighborChapter, nodeID == prev.node.id, let prepPrev = preparedPrev,
                  let deadline = previewDeadline, ContinuousClock.now < deadline,
                  work?.canPreview(nodeID) == true, work?.editionVersion == prev.editionVersion {
            // Seamless cross-chapter turn backward!
            clearNeighborPreviews()
            currentChapter = prev
            scrollEpisodes = [prev]
            preparedCurrent = prepPrev
            prevNeighborChapter = nil
            preparedPrev = nil
            activeNodeID = prev.node.id
            activeNovelPageIndex = pageIndex
            activeBlockID = slice.anchorBlockID
            activeCharOffset = slice.anchorCharOffset
            activeChapterProgress = slice.chapterProgress
            recordNovelSliceProgress(chapter: prev, slice: slice, countedTurn: true)
            Task { await prefetchNeighbors(around: prev) }
        }
    }

    private func stepNeighborChapter(direction: Int, startFromEnd: Bool) async {
        guard let cur = visibleEpisode else { return }
        guard let neighborID = resolveNeighborID(from: cur, direction: direction) else {
            let unit = isGallery ? "话" : "章"
            showBanner(direction < 0 ? "已经是第一\(unit)" : "已读至最新一\(unit)")
            return
        }
        hasManualNavigation = true
        await loadChapter(nodeID: neighborID, startFromEnd: startFromEnd)
    }

    private var scrollPromptNodeID: String? {
        guard let tail = scrollEpisodes.last ?? currentChapter,
              let id = resolveNeighborID(from: tail, direction: 1),
              !scrollEpisodes.contains(where: { $0.node.id == id }),
              work?.needsChapterPrompt(id) == true || unexpectedScrollWarning == id else { return nil }
        return id
    }

    private func openScrollWarning(_ nodeID: String) {
        guard !loadingTransition, scrollPromptNodeID == nodeID else { return }
        tracker.recordUserInteraction()
        Task { await loadChapter(nodeID: nodeID, startFromEnd: false, forceNetwork: true) }
    }

    private func appendNextScrollEpisodeIfPossible() async {
        guard !appendingNextScroll, scrollPromptNodeID == nil else { return }
        let tail = scrollEpisodes.last ?? currentChapter
        guard let tail,
              let nextID = resolveNeighborID(from: tail, direction: 1),
              !scrollEpisodes.contains(where: { $0.node.id == nextID }),
              work?.reviews[nextID]?.level != "BANNED" else {
            return
        }
        appendingNextScroll = true
        defer { appendingNextScroll = false }
        let request = chapterRequest
        do {
            let nextNode = try await readerNode(nextID)
            guard request == chapterRequest, !Task.isCancelled,
                  (scrollEpisodes.last ?? currentChapter)?.node.id == tail.node.id,
                  nextNode.node.id == nextID, nextNode.redirectNodeID?.nilIfBlank == nil,
                  !["BANNED", "HIDDEN"].contains(nextNode.review.level) else { return }
            if nextNode.requiresWarning || nextNode.accessState != "ALLOW" {
                unexpectedScrollWarning = nextID
                return
            }
            var updated = scrollEpisodes.isEmpty ? [tail] : scrollEpisodes
            updated.append(nextNode)
            // The oldest chapter can still be visible when several short chapters fit.
            while updated.count > 5, updated.first?.node.id != activeNodeID {
                updated.removeFirst()
            }
            scrollEpisodes = updated
        } catch {
            if request == chapterRequest, !Task.isCancelled, InkErrorMapper.wrap(error).revokesEntireInkWork {
                revokeReaderContent(error)
            }
        }
    }

    private func jumpToTarget(_ target: InkResolvedReaderTarget) async {
        guard let epID = target.episodeNodeID?.nilIfBlank else { return }
        guard currentChapter?.node.id == epID, scrollEpisodes.contains(where: { $0.node.id == epID }) else {
            await loadChapter(nodeID: epID, startFromEnd: false, preserveAnchors: true, target: target)
            return
        }
        activeNodeID = epID
        activeBlockID = target.blockID
        activeCharOffset = target.charOffset
        activeComicPageID = target.comicPageID
        activeComicPageIndex = target.pageIndex ?? 0
        activeChapterProgress = target.chapterProgress

        if currentChapter?.node.id == epID {
            if isGallery, let ch = currentChapter {
                if let pid = target.comicPageID,
                   let idx = ch.pages.firstIndex(where: { $0.id == pid }) {
                    activeComicPageIndex = idx
                } else if let idx = target.pageIndex {
                    activeComicPageIndex = min(max(0, idx), max(0, ch.pages.count - 1))
                }
                if ch.pages.indices.contains(activeComicPageIndex) {
                    recordComicProgress(episode: ch, page: ch.pages[activeComicPageIndex], pageIndex: activeComicPageIndex)
                }
            } else if prefs.novelFlipMode != .scroll, let prepared = preparedCurrent, let chapter = currentChapter {
                activeNovelPageIndex = prepared.resolvePageIndex(
                    blockID: target.blockID,
                    charOffset: target.charOffset,
                    fallbackProgress: target.chapterProgress
                )
                if prepared.pages.indices.contains(activeNovelPageIndex) {
                    recordNovelSliceProgress(chapter: chapter, slice: prepared.pages[activeNovelPageIndex], countedTurn: false)
                }
            }
            scrollJump += 1
        }
    }

    private func resolveNeighborID(from chapter: InkNodeDetailDTO, direction: Int) -> String? {
        let explicit = direction < 0 ? chapter.previous?.nilIfBlank : chapter.next?.nilIfBlank
        if !localOnly, let explicit { return explicit }
        let ids = readableNodes.map(\.id)
        guard let idx = ids.firstIndex(of: chapter.node.id) else { return nil }
        let nextIdx = idx + direction
        return ids.indices.contains(nextIdx) ? ids[nextIdx] : nil
    }

    private func handleComicSinglePageTap(
        location: CGPoint,
        width: CGFloat,
        chapter: InkNodeDetailDTO,
        rtl: Bool
    ) {
        tracker.recordUserInteraction()
        if chromeVisible {
            chromeVisible = false
            return
        }
        guard width > 0 else { return }
        let ratio = location.x / width
        let total = max(1, chapter.pages.count)

        if ratio < 0.28 {
            let delta = rtl ? 1 : -1
            stepComicSinglePage(delta: delta, chapter: chapter, total: total)
        } else if ratio > 0.72 {
            let delta = rtl ? -1 : 1
            stepComicSinglePage(delta: delta, chapter: chapter, total: total)
        } else {
            chromeVisible.toggle()
        }
    }

    private func stepComicSinglePage(delta: Int, chapter: InkNodeDetailDTO, total: Int) {
        let nextIdx = activeComicPageIndex + delta
        if (0..<total).contains(nextIdx), chapter.pages.indices.contains(nextIdx) {
            activeComicPageIndex = nextIdx
            recordComicProgress(episode: chapter, page: chapter.pages[nextIdx], pageIndex: nextIdx)
        } else if nextIdx < 0 {
            Task { await stepNeighborChapter(direction: -1, startFromEnd: true) }
        } else {
            Task { await stepNeighborChapter(direction: 1, startFromEnd: false) }
        }
    }

    private func recordNovelSliceProgress(chapter: InkNodeDetailDTO, slice: NovelPageSlice, countedTurn: Bool) {
        let validUnitBlocks = Set(chapter.units.compactMap { $0.blockID?.nilIfBlank })
        let unitByBlock = Dictionary(
            chapter.units.compactMap { u -> (String, String)? in
                guard let bid = u.blockID?.nilIfBlank else { return nil }
                return (bid, u.id)
            },
            uniquingKeysWith: { a, _ in a }
        )
        let hasNext = resolveNeighborID(from: chapter, direction: 1) != nil
        let chIdx = readableNodes.firstIndex(where: { $0.id == chapter.node.id }) ?? currentChapterIndex
        let bookSnap = bookProgressIndex.computePagedNovel(
            nodeID: chapter.node.id,
            chapterIndex: chIdx,
            pageIndex: slice.pageIndex,
            pageCount: slice.totalPages,
            hasNextChapter: hasNext
        )
        let pos = InkReadingHeartbeatProtocol.normalizeNovelPosition(
            chapterNodeID: chapter.node.id,
            blockID: activeBlockID ?? slice.anchorBlockID,
            validUnitBlockIDs: validUnitBlocks,
            intraBlockOffset: activeBlockID == slice.anchorBlockID ? slice.blockFraction : 0,
            charOffset: activeBlockID == nil ? slice.anchorCharOffset : activeCharOffset,
            pageIndex: slice.pageIndex,
            textQuote: work?.mayKeepExcerpt(chapter.node.id) == true && chapter.permitsOffline &&
                activeBlockID == slice.anchorBlockID && activeCharOffset == slice.anchorCharOffset ? slice.textQuote : nil,
            chapterProgress: slice.chapterProgress,
            bookProgress: bookSnap.percent / 100.0
        )
        var visibleUnits: [String] = []
        for item in slice.items {
            if case .textFragment(_, let bid, _, _, _, _, _, _, _, _, _, _, _) = item,
               let uid = unitByBlock[bid] {
                visibleUnits.append(uid)
            }
        }
        let chTitle = readableNodes.indices.contains(chIdx)
            ? InkFormatters.displayNodeTitle(readableNodes[chIdx])
            : InkFormatters.displayNodeTitle(chapter.node)
        tracker.recordPositionChange(
            work: work,
            position: pos,
            chapterTitle: chTitle,
            chapterIndex: chIdx,
            totalChapters: readableNodes.count,
            visibleUnitIDs: visibleUnits,
            countedPageTurn: countedTurn
        )
    }

    private func recordNovelScrollProgress(
        episode: InkNodeDetailDTO,
        blockID: String,
        chapterRatio: Double,
        atEnd: Bool
    ) {
        activeNodeID = episode.node.id
        activeBlockID = blockID
        activeCharOffset = 0
        activeChapterProgress = chapterRatio
        let validUnitBlocks = Set(episode.units.compactMap { $0.blockID?.nilIfBlank })
        let unitID = episode.units.first(where: { $0.blockID == blockID })?.id
        let chIdx = readableNodes.firstIndex(where: { $0.id == episode.node.id }) ?? currentChapterIndex
        let hasNext = resolveNeighborID(from: episode, direction: 1) != nil
        let bookSnap = bookProgressIndex.compute(
            nodeID: episode.node.id,
            chapterIndex: chIdx,
            chapterRatio: chapterRatio,
            atEndOfChapter: atEnd,
            hasNextChapter: hasNext
        )
        let pos = InkReadingHeartbeatProtocol.normalizeNovelPosition(
            chapterNodeID: episode.node.id,
            blockID: blockID,
            validUnitBlockIDs: validUnitBlocks,
            intraBlockOffset: 0.0,
            charOffset: 0,
            chapterProgress: chapterRatio,
            bookProgress: bookSnap.percent / 100.0
        )
        tracker.recordPositionChange(
            work: work,
            position: pos,
            chapterTitle: InkFormatters.displayNodeTitle(episode.node),
            chapterIndex: chIdx,
            totalChapters: readableNodes.count,
            visibleUnitIDs: [unitID].compactMap { $0 },
            countedPageTurn: false
        )
    }

    private func recordComicProgress(episode: InkNodeDetailDTO, page: InkComicPageDTO, pageIndex: Int) {
        activeNodeID = episode.node.id
        activeComicPageID = page.id
        activeComicPageIndex = pageIndex
        let total = max(1, episode.pages.count)
        let chRatio = Double(pageIndex + 1) / Double(total)
        activeChapterProgress = chRatio
        let epIdx = readableNodes.firstIndex(where: { $0.id == episode.node.id }) ?? currentChapterIndex
        let hasNext = resolveNeighborID(from: episode, direction: 1) != nil
        let bookSnap = bookProgressIndex.computeComicPage(
            episodeNodeID: episode.node.id,
            episodeIndex: epIdx,
            pageIndex: pageIndex,
            pageCount: total,
            hasNextEpisode: hasNext
        )
        let pos = InkReadingHeartbeatProtocol.normalizeComicPosition(
            episodeNodeID: episode.node.id,
            pageID: page.id,
            episodeKind: episode.node.kind,
            offset: 0.0,
            pageIndex: pageIndex,
            chapterProgress: chRatio,
            bookProgress: bookSnap.percent / 100.0
        )
        let unitID = episode.units.first(where: { $0.nodeID == page.id })?.id
        tracker.recordPositionChange(
            work: work,
            position: pos,
            chapterTitle: InkFormatters.displayNodeTitle(episode.node),
            chapterIndex: epIdx,
            totalChapters: readableNodes.count,
            visibleUnitIDs: [unitID].compactMap { $0 },
            countedPageTurn: true
        )
    }

    private func toggleCurrentBookmark() async {
        guard var snap = currentBookmarkSnapshot else { return }
        if work?.mayKeepExcerpt(snap.nodeID) != true || visibleEpisode?.node.id != snap.nodeID ||
            visibleEpisode?.permitsOffline != true {
            snap.excerpt = ""
        }
        bookmarkBusy = true
        let matches = matchingCurrentBookmarks
        if !matches.isEmpty {
            for bm in matches {
                _ = await context.deleteBookmark(workID: workID, bookmark: bm)
                cloudBookmarks.removeAll { $0.id == bm.id }
            }
            showBanner("已移除当前位置书签")
        } else {
            let chTitle = visibleEpisode.map { InkFormatters.displayNodeTitle($0.node) } ?? ""
            let result = await context.createBookmark(
                workID: workID,
                snapshot: snap,
                chapterTitle: chTitle
            )
            if result.syncedToCloud {
                cloudBookmarks = [result.bookmark] + cloudBookmarks.filter { $0.id != result.bookmark.id }
                showBanner("已添加书签")
            } else {
                showBanner("书签已保存在本机")
            }
        }
        bookmarkBusy = false
    }

    private func saveUndoSnapshot() {
        guard let nid = visibleEpisode?.node.id ?? activeNodeID else { return }
        undoAnchor = ReaderUndoAnchor(
            nodeID: nid,
            blockID: activeBlockID,
            charOffset: activeCharOffset,
            comicPageID: activeComicPageID,
            pageIndex: isGallery ? activeComicPageIndex : activeNovelPageIndex,
            chapterProgress: activeChapterProgress
        )
    }

    private func showBanner(_ text: String, isError: Bool = false) {
        bannerNonce += 1
        let currentNonce = bannerNonce
        bannerText = text
        bannerIsError = isError
        Task {
            try? await Task.sleep(for: .seconds(2.4))
            if bannerNonce == currentNonce {
                bannerText = nil
            }
        }
    }

    private func closeAndFlush() {
        let gallery = isGallery
        let mode = gallery ? prefs.comicReadMode.rawValue : prefs.novelFlipMode.rawValue
        let sessionTracker = tracker
        Task {
            await sessionTracker.flushAllOnExit(isGallery: gallery, readingMode: mode)
        }
        onCloseReader()
    }

    private func novelSwiftUIFont(size: Double, bold: Bool) -> Font {
        let weight: Font.Weight = bold ? .bold : .regular
        switch prefs.fontID {
        case .serif:
            return .system(size: size, weight: weight, design: .serif)
        case .mono:
            return .system(size: size, weight: weight, design: .monospaced)
        case .kai:
            return Font.custom(NovelPaginator.kaiFontName, size: size).weight(weight)
        case .sans:
            return .system(size: size, weight: weight, design: .default)
        }
    }

    private static func currentClockString() -> String {
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm"
        return formatter.string(from: Date())
    }
}

// MARK: - Novel Page Item Rendering Views (Zero Inner ScrollView)

struct NovelStyledTextView: View {
    let segments: [NovelStyledSegment]
    let fontSize: Double
    let fontID: InkReaderFontID
    let lineSpacing: CGFloat
    let isHeading: Bool
    let isQuote: Bool
    let uniformTextColor: Bool
    let theme: InkReaderThemeID

    var body: some View {
        let baseColor = isQuote ? ARGB(theme.mutedHex).color : ARGB(theme.inkHex).color
        let composed = segments.reduce(Text("")) { acc, seg in
            acc + styledChunk(seg, baseColor: baseColor)
        }
        composed
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func styledChunk(_ seg: NovelStyledSegment, baseColor: Color) -> Text {
        let marks = seg.marks
        let bold = isHeading || (marks?.bold == true)
        let italic = isQuote || (marks?.italic == true)
        let effectiveFontID: InkReaderFontID = {
            switch marks?.font {
            case "serif": return .serif
            case "mono": return .mono
            default: return fontID
            }
        }()

        var chunk = Text(seg.text)
            .font(resolveFont(fontID: effectiveFontID, size: fontSize, bold: bold))
        if italic { chunk = chunk.italic() }
        if marks?.underline == true { chunk = chunk.underline() }
        if marks?.strike == true { chunk = chunk.strikethrough() }

        if !uniformTextColor,
           let hexColor = marks?.color,
           let parsed = Self.parseHexColor(hexColor) {
            chunk = chunk.foregroundColor(parsed)
        } else {
            chunk = chunk.foregroundColor(baseColor)
        }
        return chunk
    }

    private func resolveFont(fontID: InkReaderFontID, size: Double, bold: Bool) -> Font {
        let weight: Font.Weight = bold ? .bold : .regular
        switch fontID {
        case .serif:
            return .system(size: size, weight: weight, design: .serif)
        case .mono:
            return .system(size: size, weight: weight, design: .monospaced)
        case .kai:
            return Font.custom(NovelPaginator.kaiFontName, size: size).weight(weight)
        case .sans:
            return .system(size: size, weight: weight, design: .default)
        }
    }

    private static func parseHexColor(_ raw: String) -> Color? {
        var clean = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.hasPrefix("#") { clean.removeFirst() }
        guard clean.count == 6, let rgb = UInt32(clean, radix: 16) else { return nil }
        return ARGB(0xFF00_0000 | rgb).color
    }
}

func novelEssayCardView(essay: InkEssaySummaryDTO, theme: InkReaderThemeID) -> some View {
    let surface = ARGB(theme.surfaceHex).color
    let ink = ARGB(theme.inkHex).color
    let muted = ARGB(theme.mutedHex).color
    let accent = ARGB(theme.accentHex).color

    return VStack(alignment: .leading, spacing: 6) {
        HStack {
            Text(InkFormatters.essayScopeLabel(essay.normalizedScope))
                .font(.caption2.weight(.semibold))
                .foregroundStyle(accent)
            Spacer()
            Text("阅读随笔 ▸")
                .font(.caption2)
                .foregroundStyle(accent)
        }
        Text(essay.title.nilIfBlank ?? "作者随笔")
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(ink)
            .lineLimit(1)
        if let excerpt = essay.resolvedExcerpt {
            Text(excerpt)
                .font(.caption)
                .foregroundStyle(muted)
                .lineLimit(2)
        }
    }
    .padding(12)
    .frame(maxWidth: .infinity, alignment: .leading)
    .background(surface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
}

struct NovelPageCanvasView: View {
    let imageSession: BentoImageSession?
    let httpClient: IgngHttpClient?
    let workID: Int
    let slice: NovelPageSlice
    let spec: NovelPaginationSpec
    let theme: InkReaderThemeID
    let uniformTextColor: Bool
    let mediaIndex: InkOfflineMediaIndex?
    let onTapBackground: (CGPoint, CGSize) -> Void
    let onTapBlockComments: (String, String, String) -> Void
    let onTapImage: (String, String, String?) -> Void
    let onTapEssay: (InkEssaySummaryDTO) -> Void

    var body: some View {
        let bg = ARGB(theme.bgHex).color
        let ink = ARGB(theme.inkHex).color
        let muted = ARGB(theme.mutedHex).color
        let accent = ARGB(theme.accentHex).color

        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                bg
                    .contentShape(Rectangle())
                    .gesture(
                        SpatialTapGesture()
                            .onEnded { value in
                                onTapBackground(value.location, geo.size)
                            }
                    )

                VStack(alignment: .leading, spacing: spec.paragraphGap) {
                    ForEach(slice.items) { item in
                        switch item {
                        case .chapterTitle(let title):
                            Text(title)
                                .font(titleFont)
                                .foregroundStyle(ink)
                                .padding(.top, 4)
                                .padding(.bottom, 6)
                                .frame(height: NovelPaginator.titleHeight(title, spec: spec))
                                .allowsHitTesting(false)

                        case .divider:
                            Rectangle()
                                .fill(muted.opacity(0.28))
                                .frame(height: 1)
                                .padding(.vertical, 8)
                                .allowsHitTesting(false)

                        case .image(_, _, let mediaID, let resolvedURL, let caption, _, _, let displayHeight):
                            VStack(spacing: 4) {
                                Button {
                                    if let resolvedURL {
                                        onTapImage(mediaID, resolvedURL, caption)
                                    }
                                } label: {
                                    InkMediaImageView(
                                        workID: workID,
                                        mediaID: mediaID,
                                        remoteURLString: resolvedURL,
                                        contentMode: .fit,
                                        mediaIndex: mediaIndex
                                    )
                                    .environment(\.bentoImageSession, imageSession)
                                    .environment(\.bentoHttpClient, httpClient)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: displayHeight)
                                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                                }
                                .buttonStyle(.plain)

                                if let caption {
                                    Text(caption)
                                        .font(.caption)
                                        .foregroundStyle(muted)
                                        .lineLimit(1)
                                        .frame(height: 22)
                                }
                            }

                        case .essayCard(let essay):
                            Button {
                                onTapEssay(essay)
                            } label: {
                                novelEssayCardView(essay: essay, theme: theme)
                            }
                            .buttonStyle(.plain)

                        case .textFragment(_, let blockID, let style, let level, let segments, let plainText, _, _, _, _, _, let commentCount, let measuredHeight):
                            let isHeading = style == "heading"
                            let isQuote = style == "quote"
                            let scale: Double = isHeading ? ((level ?? 2) <= 2 ? 1.20 : 1.10) : 1.0

                            VStack(alignment: .leading, spacing: 3) {
                                Canvas { context, size in
                                    let color = NovelSinglePageViewController.uiColor(from: isQuote ? theme.mutedHex : theme.inkHex)
                                    let text = NovelPaginator.attributedText(
                                        segments, size: spec.fontSize * scale, font: spec.fontID,
                                        lineSpacing: spec.lineSpacing, heading: isHeading, quote: isQuote,
                                        foreground: color.cgColor, uniform: uniformTextColor)
                                    context.withCGContext { cg in
                                        cg.textMatrix = .identity
                                        cg.translateBy(x: 0, y: size.height)
                                        cg.scaleBy(x: 1, y: -1)
                                        CTFrameDraw(NovelPaginator.textFrame(text, size: size), cg)
                                    }
                                }
                                .frame(width: spec.contentWidth - (isQuote ? 14 : 0),
                                       height: measuredHeight - (commentCount > 0 ? 24 : 0))
                                .accessibilityElement(children: .ignore)
                                .accessibilityLabel(plainText)
                                .allowsHitTesting(false)

                                if commentCount > 0 {
                                    HStack {
                                        Spacer()
                                        Button {
                                            onTapBlockComments(
                                                slice.nodeID,
                                                blockID,
                                                String(plainText.trimmingCharacters(in: .whitespacesAndNewlines).prefix(36))
                                            )
                                        } label: {
                                            HStack(spacing: 3) {
                                                Image(systemName: "bubble.right")
                                                Text("\(commentCount)")
                                            }
                                            .font(.system(size: 11, weight: .medium))
                                            .foregroundStyle(accent)
                                            .padding(.horizontal, 8)
                                            .padding(.vertical, 2)
                                            .background(ARGB(theme.surfaceHex).color, in: Capsule())
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                            .padding(.leading, isQuote ? 14 : 0)
                            .overlay(alignment: .leading) {
                                if isQuote {
                                    RoundedRectangle(cornerRadius: 1.5)
                                        .fill(accent.opacity(0.65))
                                        .frame(width: 3)
                                }
                            }
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, spec.horizontalMargin)
                .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
                .clipped()
            }
        }
    }

    private var titleFont: Font {
        let size = Double(spec.fontSize) * 1.28
        switch spec.fontID {
        case .serif: return .system(size: size, weight: .bold, design: .serif)
        case .mono: return .system(size: size, weight: .bold, design: .monospaced)
        case .kai: return Font.custom(NovelPaginator.kaiFontName, size: size).weight(.bold)
        case .sans: return .system(size: size, weight: .bold, design: .default)
        }
    }
}

// MARK: - Lazy UIPageViewController Bridge (Fixes I1, I2, I3)

struct NovelVirtualPageKey: Hashable, Sendable {
    let nodeID: String
    let pageIndex: Int
}

@MainActor
final class NovelSinglePageViewController: UIHostingController<NovelPageCanvasView> {
    var pageKey: NovelVirtualPageKey

    init(pageKey: NovelVirtualPageKey, rootView: NovelPageCanvasView, bgHex: UInt32) {
        self.pageKey = pageKey
        super.init(rootView: rootView)
        view.backgroundColor = Self.uiColor(from: bgHex)
    }

    @available(*, unavailable)
    required dynamic init?(coder aDecoder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func updateContent(_ newRoot: NovelPageCanvasView, pageKey: NovelVirtualPageKey, bgHex: UInt32) {
        self.pageKey = pageKey
        self.rootView = newRoot
        view.backgroundColor = Self.uiColor(from: bgHex)
    }

    static func uiColor(from argb: UInt32) -> UIColor {
        let r = CGFloat((argb >> 16) & 0xFF) / 255.0
        let g = CGFloat((argb >> 8) & 0xFF) / 255.0
        let b = CGFloat(argb & 0xFF) / 255.0
        let a = CGFloat((argb >> 24) & 0xFF) / 255.0
        return UIColor(red: r, green: g, blue: b, alpha: a)
    }
}

/// Styled backside controller for double-sided `.pageCurl` so dark/sepia modes never flash white.
@MainActor
final class NovelCurlBacksideViewController: UIViewController {
    let beforeKey: NovelVirtualPageKey

    init(beforeKey: NovelVirtualPageKey, theme: InkReaderThemeID) {
        self.beforeKey = beforeKey
        super.init(nibName: nil, bundle: nil)
        applyTheme(theme)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func applyTheme(_ theme: InkReaderThemeID) {
        view.backgroundColor = NovelSinglePageViewController.uiColor(from: theme.surfaceHex)
    }
}

/// Stable outer UIViewController that preserves current reading page in-place across theme,
/// typography, and transitionStyle (`pageCurl` <-> `scroll`) updates without SwiftUI `.id` teardown.
@MainActor
final class NovelPagerHostController: UIViewController {
    private(set) var pageViewController: UIPageViewController?
    private(set) var activeTransitionStyle: UIPageViewController.TransitionStyle?

    func ensurePageViewController(
        style: UIPageViewController.TransitionStyle,
        coordinator: NovelPagerRepresentable.Coordinator,
        theme: InkReaderThemeID
    ) -> (pvc: UIPageViewController, recreated: Bool) {
        view.backgroundColor = NovelSinglePageViewController.uiColor(from: theme.bgHex)

        if let existing = pageViewController, activeTransitionStyle == style {
            existing.view.backgroundColor = NovelSinglePageViewController.uiColor(from: theme.bgHex)
            return (existing, false)
        }

        if let old = pageViewController {
            old.delegate = nil
            old.dataSource = nil
            old.willMove(toParent: nil)
            old.view.removeFromSuperview()
            old.removeFromParent()
        }

        let options: [UIPageViewController.OptionsKey: Any] = style == .pageCurl
            ? [.spineLocation: UIPageViewController.SpineLocation.min.rawValue]
            : [.interPageSpacing: 12.0]
        let pvc = UIPageViewController(
            transitionStyle: style,
            navigationOrientation: .horizontal,
            options: options
        )
        pvc.isDoubleSided = (style == .pageCurl)
        pvc.dataSource = coordinator
        pvc.delegate = coordinator
        pvc.view.backgroundColor = NovelSinglePageViewController.uiColor(from: theme.bgHex)

        addChild(pvc)
        pvc.view.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(pvc.view)
        NSLayoutConstraint.activate([
            pvc.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            pvc.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            pvc.view.topAnchor.constraint(equalTo: view.topAnchor),
            pvc.view.bottomAnchor.constraint(equalTo: view.bottomAnchor)
        ])
        pvc.didMove(toParent: self)

        pageViewController = pvc
        activeTransitionStyle = style
        return (pvc, true)
    }
}

struct NovelPagerRepresentable: UIViewControllerRepresentable {
    // The pager creates separate SwiftUI hosting roots for each page.
    @Environment(\.bentoImageSession) private var imageSession
    @Environment(\.bentoHttpClient) private var httpClient
    let workID: Int
    let prevChapter: NovelPreparedChapter?
    let currentChapter: NovelPreparedChapter
    let nextChapter: NovelPreparedChapter?
    let activePageIndex: Int
    let theme: InkReaderThemeID
    let preferences: InkReaderPreferences
    let effectiveFlipMode: InkNovelFlipMode
    let programmaticStep: (nonce: Int, delta: Int)
    let mediaIndex: InkOfflineMediaIndex?
    let onTapCenter: () -> Void
    let onBoundaryReached: (Bool) -> Void
    let onPageChanged: (String, Int, NovelPageSlice) -> Void
    let onTapBlockComments: (String, String, String) -> Void
    let onTapImage: (String, String, String?) -> Void
    let onTapEssay: (InkEssaySummaryDTO) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIViewController(context: Context) -> NovelPagerHostController {
        let host = NovelPagerHostController()
        context.coordinator.host = host
        context.coordinator.syncHostState(host: host)
        return host
    }

    func updateUIViewController(_ host: NovelPagerHostController, context: Context) {
        context.coordinator.parent = self
        context.coordinator.host = host
        context.coordinator.syncHostState(host: host)
    }

    @MainActor
    final class Coordinator: NSObject, UIPageViewControllerDataSource, UIPageViewControllerDelegate {
        var parent: NovelPagerRepresentable
        weak var host: NovelPagerHostController?

        // Bounded LRU pool of at most 6 page controllers (Fixes I2: no eager per-page allocation!)
        private var controllerCache: [NovelVirtualPageKey: NovelSinglePageViewController] = [:]
        private var cacheOrder: [NovelVirtualPageKey] = []
        private let maxCachedControllers = 6

        private var displayedKey: NovelVirtualPageKey?
        private var isAnimatingTransition = false
        private var lastHandledStepNonce = 0
        private var swipeOrigin: (key: NovelVirtualPageKey, spec: NovelPaginationSpec)?

        init(parent: NovelPagerRepresentable) {
            self.parent = parent
            self.lastHandledStepNonce = parent.programmaticStep.nonce
        }

        private var desiredTransitionStyle: UIPageViewController.TransitionStyle {
            parent.effectiveFlipMode == .curl ? .pageCurl : .scroll
        }

        func syncHostState(host: NovelPagerHostController) {
            let style = desiredTransitionStyle
            let (pvc, recreated) = host.ensurePageViewController(
                style: style,
                coordinator: self,
                theme: parent.theme
            )

            if recreated {
                isAnimatingTransition = false
                displayedKey = nil
                swipeOrigin = nil
                controllerCache.removeAll()
                cacheOrder.removeAll()
            }
            // Update all cached controllers in place (instant theme / uniformColor / slice refresh)
            var staleKeys: [NovelVirtualPageKey] = []
            for (key, vc) in controllerCache {
                if let resolved = resolveSlice(for: key) {
                    vc.updateContent(
                        makeCanvasView(slice: resolved.slice, spec: resolved.spec),
                        pageKey: key,
                        bgHex: parent.theme.bgHex
                    )
                } else {
                    staleKeys.append(key)
                }
            }
            for key in staleKeys where key != displayedKey {
                controllerCache.removeValue(forKey: key)
                cacheOrder.removeAll { $0 == key }
            }
            if let backVC = pvc.viewControllers?.compactMap({ $0 as? NovelCurlBacksideViewController }).first {
                backVC.applyTheme(parent.theme)
            }

            let clampedIdx = min(max(0, parent.activePageIndex), max(0, parent.currentChapter.pages.count - 1))
            let targetKey = NovelVirtualPageKey(nodeID: parent.currentChapter.nodeID, pageIndex: clampedIdx)

            if recreated || displayedKey != targetKey || pvc.viewControllers?.isEmpty != false {
                if !isAnimatingTransition, let targetVC = controller(for: targetKey) {
                    displayedKey = targetKey
                    // A nonanimated minimum-spine update accepts only the visible front.
                    pvc.setViewControllers([targetVC], direction: .forward, animated: false)
                }
            }

            if parent.programmaticStep.nonce != lastHandledStepNonce {
                lastHandledStepNonce = parent.programmaticStep.nonce
                stepPage(delta: parent.programmaticStep.delta)
            }
        }

        func stepPage(delta: Int) {
            guard !isAnimatingTransition,
                  let pvc = host?.pageViewController,
                  let curKey = displayedKey else {
                return
            }
            let nextTarget = delta < 0 ? previousKey(before: curKey) : nextKey(after: curKey)
            guard let nextTarget,
                  let nextVC = controller(for: nextTarget) else {
                parent.onBoundaryReached(delta < 0)
                return
            }

            // UIKit cancels animated curls before the host is attached to a window.
            let animated = parent.effectiveFlipMode != .instant && pvc.viewIfLoaded?.window != nil
            let dir: UIPageViewController.NavigationDirection = delta < 0 ? .reverse : .forward
            if !animated {
                pvc.setViewControllers([nextVC], direction: dir, animated: false)
                guard pvc.viewControllers?.first === nextVC, let latest = resolveSlice(for: nextTarget) else {
                    displayedKey = nil
                    if let host { syncHostState(host: host) }
                    return
                }
                displayedKey = nextTarget
                parent.onPageChanged(nextTarget.nodeID, nextTarget.pageIndex, latest.slice)
                return
            }
            let startingChapter = parent.currentChapter.nodeID
            let startingSpec = parent.currentChapter.spec
            let startingPage = parent.activePageIndex
            isAnimatingTransition = true
            var faces: [UIViewController] = [nextVC]
            if pvc.isDoubleSided {
                let before = delta < 0 ? nextTarget : curKey
                faces.append(NovelCurlBacksideViewController(beforeKey: before, theme: parent.theme))
            }
            pvc.setViewControllers(faces, direction: dir, animated: true) { [weak self, weak pvc] finished in
                guard let self, let host = self.host, let pvc, pvc === host.pageViewController else { return }
                self.isAnimatingTransition = false
                guard finished, self.parent.currentChapter.spec == startingSpec,
                      self.parent.currentChapter.nodeID == startingChapter, self.parent.activePageIndex == startingPage,
                      let latest = self.resolveSlice(for: nextTarget) else {
                    self.displayedKey = nil
                    self.syncHostState(host: host)
                    return
                }
                self.displayedKey = nextTarget
                self.parent.onPageChanged(nextTarget.nodeID, nextTarget.pageIndex, latest.slice)
            }
        }

        // MARK: UIPageViewControllerDataSource

        func pageViewController(
            _ pageViewController: UIPageViewController,
            viewControllerBefore viewController: UIViewController
        ) -> UIViewController? {
            if let backVC = viewController as? NovelCurlBacksideViewController {
                return controller(for: backVC.beforeKey)
            }
            guard let pageVC = viewController as? NovelSinglePageViewController,
                  let prev = previousKey(before: pageVC.pageKey) else {
                return nil
            }
            if pageViewController.transitionStyle == .pageCurl && pageViewController.isDoubleSided {
                return NovelCurlBacksideViewController(
                    beforeKey: prev,
                    theme: parent.theme
                )
            }
            return controller(for: prev)
        }

        func pageViewController(
            _ pageViewController: UIPageViewController,
            viewControllerAfter viewController: UIViewController
        ) -> UIViewController? {
            if let backVC = viewController as? NovelCurlBacksideViewController {
                return nextKey(after: backVC.beforeKey).flatMap { controller(for: $0) }
            }
            guard let pageVC = viewController as? NovelSinglePageViewController,
                  let next = nextKey(after: pageVC.pageKey) else {
                return nil
            }
            if pageViewController.transitionStyle == .pageCurl && pageViewController.isDoubleSided {
                return NovelCurlBacksideViewController(
                    beforeKey: pageVC.pageKey,
                    theme: parent.theme
                )
            }
            return controller(for: next)
        }

        // MARK: UIPageViewControllerDelegate

        func pageViewController(
            _ pageViewController: UIPageViewController,
            willTransitionTo pendingViewControllers: [UIViewController]
        ) {
            guard pageViewController === host?.pageViewController, !isAnimatingTransition, let displayedKey else { return }
            swipeOrigin = (displayedKey, parent.currentChapter.spec)
            isAnimatingTransition = true
        }

        func pageViewController(
            _ pageViewController: UIPageViewController,
            didFinishAnimating finished: Bool,
            previousViewControllers: [UIViewController],
            transitionCompleted completed: Bool
        ) {
            guard let host, pageViewController === host.pageViewController, let origin = swipeOrigin else { return }
            swipeOrigin = nil
            isAnimatingTransition = false
            guard finished, completed, origin.spec == parent.currentChapter.spec,
                  origin.key.nodeID == parent.currentChapter.nodeID, origin.key.pageIndex == parent.activePageIndex,
                  let visible = pageViewController.viewControllers?.first as? NovelSinglePageViewController,
                  let resolved = resolveSlice(for: visible.pageKey) else {
                displayedKey = nil
                syncHostState(host: host)
                return
            }
            displayedKey = visible.pageKey
            parent.onPageChanged(visible.pageKey.nodeID, visible.pageKey.pageIndex, resolved.slice)
        }

        // MARK: Lazy Controller & Key Helpers

        private func previousKey(before key: NovelVirtualPageKey) -> NovelVirtualPageKey? {
            if key.pageIndex > 0 {
                return NovelVirtualPageKey(nodeID: key.nodeID, pageIndex: key.pageIndex - 1)
            }
            if key.nodeID == parent.currentChapter.nodeID,
               let prev = parent.prevChapter,
               !prev.pages.isEmpty {
                return NovelVirtualPageKey(nodeID: prev.nodeID, pageIndex: prev.pages.count - 1)
            }
            if key.nodeID == parent.nextChapter?.nodeID,
               !parent.currentChapter.pages.isEmpty {
                return NovelVirtualPageKey(
                    nodeID: parent.currentChapter.nodeID,
                    pageIndex: parent.currentChapter.pages.count - 1
                )
            }
            return nil
        }

        private func nextKey(after key: NovelVirtualPageKey) -> NovelVirtualPageKey? {
            guard let chapter = chapterModel(for: key.nodeID) else { return nil }
            if key.pageIndex + 1 < chapter.pages.count {
                return NovelVirtualPageKey(nodeID: key.nodeID, pageIndex: key.pageIndex + 1)
            }
            if key.nodeID == parent.currentChapter.nodeID,
               let next = parent.nextChapter,
               !next.pages.isEmpty {
                return NovelVirtualPageKey(nodeID: next.nodeID, pageIndex: 0)
            }
            if key.nodeID == parent.prevChapter?.nodeID,
               !parent.currentChapter.pages.isEmpty {
                return NovelVirtualPageKey(nodeID: parent.currentChapter.nodeID, pageIndex: 0)
            }
            return nil
        }

        private func chapterModel(for nodeID: String) -> NovelPreparedChapter? {
            if nodeID == parent.currentChapter.nodeID { return parent.currentChapter }
            if nodeID == parent.nextChapter?.nodeID { return parent.nextChapter }
            if nodeID == parent.prevChapter?.nodeID { return parent.prevChapter }
            return nil
        }

        private func resolveSlice(for key: NovelVirtualPageKey) -> (slice: NovelPageSlice, spec: NovelPaginationSpec)? {
            guard let ch = chapterModel(for: key.nodeID),
                  ch.pages.indices.contains(key.pageIndex) else {
                return nil
            }
            return (ch.pages[key.pageIndex], ch.spec)
        }

        private func controller(for key: NovelVirtualPageKey) -> NovelSinglePageViewController? {
            guard let resolved = resolveSlice(for: key) else { return nil }
            let canvas = makeCanvasView(slice: resolved.slice, spec: resolved.spec)
            if let cached = controllerCache[key] {
                cached.updateContent(canvas, pageKey: key, bgHex: parent.theme.bgHex)
                cacheOrder.removeAll { $0 == key }
                cacheOrder.append(key)
                return cached
            }
            let created = NovelSinglePageViewController(
                pageKey: key,
                rootView: canvas,
                bgHex: parent.theme.bgHex
            )
            controllerCache[key] = created
            cacheOrder.append(key)
            while cacheOrder.count > maxCachedControllers {
                if let evictIdx = cacheOrder.firstIndex(where: { $0 != displayedKey && $0 != key }) {
                    let evictedKey = cacheOrder.remove(at: evictIdx)
                    controllerCache.removeValue(forKey: evictedKey)
                } else {
                    break
                }
            }
            return created
        }

        private func makeCanvasView(slice: NovelPageSlice, spec: NovelPaginationSpec) -> NovelPageCanvasView {
            NovelPageCanvasView(
                imageSession: parent.imageSession,
                httpClient: parent.httpClient,
                workID: parent.workID,
                slice: slice,
                spec: spec,
                theme: parent.theme,
                uniformTextColor: parent.preferences.uniformTextColor,
                mediaIndex: parent.mediaIndex,
                onTapBackground: { [weak self] point, size in
                    self?.handleTapZone(point: point, size: size)
                },
                onTapBlockComments: parent.onTapBlockComments,
                onTapImage: parent.onTapImage,
                onTapEssay: parent.onTapEssay
            )
        }

        private func handleTapZone(point: CGPoint, size: CGSize) {
            guard size.width > 0, size.height > 0 else { return }
            let xRatio = point.x / size.width
            let yRatio = point.y / size.height

            if xRatio < 0.28 {
                if parent.preferences.leftHandTapMode && yRatio > 0.50 {
                    stepPage(delta: 1)
                } else {
                    stepPage(delta: -1)
                }
            } else if xRatio > 0.72 {
                stepPage(delta: 1)
            } else {
                parent.onTapCenter()
            }
        }
    }
}

// MARK: - Live-Preview Reader Preferences Sheet (Novel / Comic / Default Settings)

struct InkReaderSettingsSheet: View {
    @Environment(\.bentoPalette) private var palette
    @Bindable var localStore: InkLocalStore
    let isGallery: Bool?
    let onDismiss: () -> Void

    var body: some View {
        let prefs = localStore.preferences
        let sheetTitle: String = switch isGallery {
        case true: "漫画阅读设置"
        case false: "阅读排版与偏好"
        case nil: "默认阅读偏好"
        }

        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    // 1. Brightness
                    BentoCard {
                        Toggle(
                            "亮度跟随系统",
                            isOn: Binding(
                                get: { prefs.followSystemBrightness },
                                set: { v in localStore.updatePreferences { $0.followSystemBrightness = v } }
                            )
                        )
                        if !prefs.followSystemBrightness {
                            HStack(spacing: 10) {
                                Image(systemName: "sun.min")
                                    .foregroundStyle(palette.textMuted.color)
                                Slider(
                                    value: Binding(
                                        get: { prefs.customBrightness },
                                        set: { v in localStore.updatePreferences { $0.customBrightness = v } }
                                    ),
                                    in: 0.15...1.0
                                )
                                Image(systemName: "sun.max.fill")
                                    .foregroundStyle(palette.accent.color)
                                Text("\(Int((prefs.customBrightness * 100).rounded()))%")
                                    .bentoType(.mono)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }

                    // 2. Theme Mode & 6 Paper Swatches
                    BentoCard {
                        Text("阅读主题模式").bentoType(.cardTitle)
                        Picker(
                            "主题模式",
                            selection: Binding(
                                get: { prefs.readerThemeMode },
                                set: { mode in localStore.updatePreferences { $0.readerThemeMode = mode } }
                            )
                        ) {
                            ForEach(InkReaderThemeMode.allCases) { mode in
                                Text(mode.label).tag(mode)
                            }
                        }
                        .pickerStyle(.segmented)

                        Text("纸张配色")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                        HStack(spacing: 0) {
                            ForEach(InkReaderThemeID.allCases) { swatch in
                                let selected = prefs.readerThemeID == swatch
                                Button {
                                    localStore.updatePreferences { cur in
                                        cur.readerThemeID = swatch
                                        cur.readerThemeMode = swatch.isDark ? .night : .day
                                        if !swatch.isDark {
                                            cur.lastDayThemeID = swatch
                                        }
                                    }
                                } label: {
                                    VStack(spacing: 4) {
                                        Circle()
                                            .fill(ARGB(swatch.bgHex).color)
                                            .frame(width: 34, height: 34)
                                            .overlay(
                                                Circle()
                                                    .strokeBorder(
                                                        selected ? palette.accent.color : palette.lineStrong.color,
                                                        lineWidth: selected ? 2.2 : 1
                                                    )
                                            )
                                        Text(swatch.label)
                                            .bentoType(.badge)
                                            .foregroundStyle((selected ? palette.accent : palette.textSecondary).color)
                                    }
                                    .frame(maxWidth: .infinity)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    // 3. Novel Typography & Flip Mode
                    if isGallery != true {
                        BentoCard {
                            Text("字号 · \(Int(prefs.fontSizePt.rounded())) pt")
                                .bentoType(.cardTitle)
                            HStack(spacing: 10) {
                                Button("A-") {
                                    localStore.updatePreferences { $0.fontSizePt = max(14, $0.fontSizePt - 1) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                                Slider(
                                    value: Binding(
                                        get: { prefs.fontSizePt },
                                        set: { v in localStore.updatePreferences { $0.fontSizePt = v } }
                                    ),
                                    in: 14...30,
                                    step: 1
                                )

                                Button("A+") {
                                    localStore.updatePreferences { $0.fontSizePt = min(30, $0.fontSizePt + 1) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }

                            Text("字体").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            Picker(
                                "字体",
                                selection: Binding(
                                    get: { prefs.fontID },
                                    set: { f in localStore.updatePreferences { $0.fontID = f } }
                                )
                            ) {
                                ForEach(InkReaderFontID.allCases) { f in
                                    Text(f.label).tag(f)
                                }
                            }
                            .pickerStyle(.segmented)

                            Text("翻页方式").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            Picker(
                                "翻页方式",
                                selection: Binding(
                                    get: { prefs.novelFlipMode },
                                    set: { m in localStore.updatePreferences { $0.novelFlipMode = m } }
                                )
                            ) {
                                ForEach(InkNovelFlipMode.allCases) { m in
                                    Text(m.label).tag(m)
                                }
                            }
                            .pickerStyle(.segmented)

                            BentoDivider()

                            Text(String(format: "行距 · %.2fx", prefs.lineHeightMultiplier))
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                            Slider(
                                value: Binding(
                                    get: { prefs.lineHeightMultiplier },
                                    set: { v in localStore.updatePreferences { $0.lineHeightMultiplier = v } }
                                ),
                                in: 1.40...2.30,
                                step: 0.05
                            )

                            Text("段距 · \(Int(prefs.paragraphGapPt.rounded())) pt")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                            Slider(
                                value: Binding(
                                    get: { prefs.paragraphGapPt },
                                    set: { v in localStore.updatePreferences { $0.paragraphGapPt = v } }
                                ),
                                in: 6...28,
                                step: 1
                            )

                            Text("页边距 · \(Int(prefs.horizontalMarginPt.rounded())) pt")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                            Slider(
                                value: Binding(
                                    get: { prefs.horizontalMarginPt },
                                    set: { v in localStore.updatePreferences { $0.horizontalMarginPt = v } }
                                ),
                                in: 12...40,
                                step: 1
                            )

                            BentoDivider()

                            Toggle(
                                "首行缩进两字符",
                                isOn: Binding(
                                    get: { prefs.firstLineIndent },
                                    set: { v in localStore.updatePreferences { $0.firstLineIndent = v } }
                                )
                            )
                            Toggle(
                                "统一正文文字颜色",
                                isOn: Binding(
                                    get: { prefs.uniformTextColor },
                                    set: { v in localStore.updatePreferences { $0.uniformTextColor = v } }
                                )
                            )
                            Toggle(
                                "显示段评气泡",
                                isOn: Binding(
                                    get: { prefs.showParagraphComments },
                                    set: { v in localStore.updatePreferences { $0.showParagraphComments = v } }
                                )
                            )
                        }
                    }

                    // 4. Comic Read Mode
                    if isGallery != false {
                        BentoCard {
                            Text("漫画阅读模式").bentoType(.cardTitle)
                            Picker(
                                "漫画模式",
                                selection: Binding(
                                    get: { prefs.comicReadMode },
                                    set: { m in localStore.updatePreferences { $0.comicReadMode = m } }
                                )
                            ) {
                                ForEach(InkComicReadMode.allCases) { m in
                                    Text(m.label).tag(m)
                                }
                            }
                            .pickerStyle(.segmented)
                        }
                    }

                    // 5. Common Controls
                    BentoCard {
                        Toggle(
                            "左手阅读点击区（左下半屏翻下一页）",
                            isOn: Binding(
                                get: { prefs.leftHandTapMode },
                                set: { v in localStore.updatePreferences { $0.leftHandTapMode = v } }
                            )
                        )
                        Toggle(
                            "全屏沉浸（隐藏顶部状态栏）",
                            isOn: Binding(
                                get: { prefs.hideStatusBarInReader },
                                set: { v in localStore.updatePreferences { $0.hideStatusBarInReader = v } }
                            )
                        )
                        Toggle(
                            "阅读时保持屏幕常亮",
                            isOn: Binding(
                                get: { prefs.keepScreenAwake },
                                set: { v in localStore.updatePreferences { $0.keepScreenAwake = v } }
                            )
                        )
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color)
            .navigationTitle(sheetTitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成", action: onDismiss)
                }
            }
        }
    }
}
#endif
