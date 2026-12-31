#if os(iOS)
import IGNGCore
import SwiftUI

struct InkShelfButton: View {
    @Environment(\.bentoHaptics) private var haptics
    let context: InkAppContext
    let work: InkWorkDetailDTO
    let reload: @MainActor () async -> Void
    @State private var confirming = false
    @State private var busy = false
    @State private var failure: String?
    @State private var feedback = 0

    var body: some View {
        Button(work.favorite ? "移出书架" : "加入书架") {
            guard context.session.isSignedIn else {
                Task { await context.session.signIn() }
                return
            }
            if !work.favorite && work.needsShelfConfirmation {
                confirming = true
            } else {
                submit(confirmed: false)
            }
        }
        .buttonStyle(BentoSecondaryButtonStyle())
        .disabled(busy)
        .sensoryFeedback(.impact(weight: .light), trigger: feedback) { _, _ in haptics }
        .confirmationDialog("加入《\(work.title)》到书架？", isPresented: $confirming, titleVisibility: .visible) {
            Button("确认加入书架") { submit(confirmed: true) }
            Button("取消", role: .cancel) {}
        } message: {
            Text("这部作品含限制查看内容。加入后，作品及后续更新中的受限章节、封面和插图将直接显示。允许下载时也可保存离线副本。移出书架后恢复提示，已导出的文件无法撤回。")
        }
        .alert("书架操作失败", isPresented: Binding(
            get: { failure != nil }, set: { if !$0 { failure = nil } }
        )) {
            Button("关闭", role: .cancel) {}
        } message: { Text(failure ?? "") }
    }

    private func submit(confirmed: Bool) {
        guard !busy, context.isCurrentAccount else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                _ = try await context.changeShelf(workID: work.id, favorite: !work.favorite, confirmed: confirmed)
                feedback += 1
                await reload()
            } catch {
                failure = InkErrorMapper.describe(error)
            }
        }
    }
}

struct InkWorkWarningView: View {
    let context: InkAppContext
    let work: InkWorkDetailDTO
    let reload: @MainActor () async -> Void

    var body: some View {
        VStack {
            InkCoverView(workID: work.id, coverURL: work.coverURL, mediaID: work.metadata.coverID,
                         title: work.title, isGallery: work.isGallery, endpoints: context.endpoints,
                         mediaIndex: nil, delivery: work.coverDelivery)
                .frame(width: 104)
            Text(work.title).bentoType(.sectionTitle)
            InkRestrictionPrompt(context: context, workID: work.id, challenge: work.warningChallenge,
                                 message: work.warningMessage, reload: reload)
            InkShelfButton(context: context, work: work, reload: reload)
                .padding(.horizontal, BentoSpacing.inset)
        }
    }
}

/// A warning contains no readable payload. The action always reruns the original request.
struct InkRestrictionPrompt: View {
    let context: InkAppContext
    let workID: Int
    let challenge: String?
    let message: String?
    var subject: String = ""
    var webURL: URL? = nil
    let reload: @MainActor () async -> Void
    @State private var waiting = false
    @State private var unusable = false

    var body: some View {
        BentoCard {
            Label("限制查看", systemImage: "exclamationmark.triangle.fill").bentoType(.sectionTitle)
            Text(message?.nilIfBlank ?? "内容可能不适合所有读者。确认后可继续阅读，也可选择返回。").bentoType(.body)
            if let challenge = challenge?.nilIfBlank, !unusable {
                Button(waiting ? "正在重新加载…" : "我已知晓，继续阅读") {
                    guard context.workRepository.confirmReading(workID: workID, challenge: challenge, subject: subject) else {
                        unusable = true
                        return
                    }
                    waiting = true
                    Task {
                        await reload()
                        waiting = false
                    }
                }
                .buttonStyle(BentoButtonStyle())
                .disabled(waiting)
            } else if let url = webURL ?? context.endpoints.workWebURL(workID: workID) {
                Link("在网页中查看", destination: url)
            }
        }
        .padding(BentoSpacing.inset)
    }
}

/// Optional cards and pictures do not block access to the rest of the page.
struct InkAdditionalWarnings: View {
    let context: InkAppContext
    let workID: Int
    let media: [String: InkMediaDeliveryDTO]
    var supplemental: [InkSupplementalWarningDTO] = []
    let reload: @MainActor () async -> Void
    @Environment(\.openURL) private var openURL

    var body: some View {
        let pictures = media.keys.filter { media[$0]?.display == "WARN_IMAGE" }.sorted()
        if !pictures.isEmpty || !supplemental.isEmpty {
            Menu {
                ForEach(supplemental) { entry in
                    Button("确认查看受限资料 · " + (entry.name ?? entry.kind ?? "角色与设定")) {
                        confirm(entry.warningChallenge, subject: "supplement:" + entry.id)
                    }
                }
                ForEach(Array(pictures.enumerated()), id: \.element) { index, id in
                    Button("确认查看受限图片 \(index + 1)") {
                        confirm(media[id]?.warningChallenge, subject: "picture:" + id)
                    }
                }
            } label: {
                Label(supplemental.isEmpty ? "图片限制查看" : "部分资料限制查看", systemImage: "exclamationmark.triangle")
            }
            .buttonStyle(.bordered)
            .background(.regularMaterial, in: Capsule())
        }
    }

    private func confirm(_ challenge: String?, subject: String) {
        if context.workRepository.confirmReading(workID: workID, challenge: challenge, subject: subject) {
            Task { await reload() }
        } else if let url = context.endpoints.workWebURL(workID: workID) {
            openURL(url)
        }
    }
}

// MARK: - Work Detail Screen

struct InkWorkDetailView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.openURL) private var openURL
    let context: InkAppContext
    let nav: InkNavigationCoordinator
    let workID: Int

    @State private var work: InkWorkDetailDTO?
    @State private var warning: InkWorkDetailDTO?
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var cloudBookmarks: [InkBookmarkDTO] = []
    @State private var essays: [InkEssaySummaryDTO] = []
    @State private var commentsPreview: [InkCommentItemDTO] = []
    @State private var totalCommentsCount = 0

    @State private var synopsisExpanded = false

    @State private var showTocSheet = false
    @State private var showDownloadSheet = false
    @State private var showReviewsSheet = false
    @State private var showReportSheet = false
    @State private var coverLightboxURL: String?
    @State private var reloadGeneration = 0
    @State private var comparingDownload = false

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    var body: some View {
        let localRecord = context.localStore.localReadHistory(userID: context.activeUserID)
            .first { $0.workID == workID }
        let readableNodes = work?.readableDirectoryNodes() ?? []
        let offlineSummary = context.downloadManager.catalog[workID]
        let downloadedNodeIDs = context.downloadManager.completedNodesByWork[workID] ?? []
        let activeDownloadTask = context.downloadManager.tasks[workID]
        let mergedBookmarks = work?.visibleBookmarks(context.mergedBookmarks(workID: workID, cloud: cloudBookmarks)) ?? []

        let resolvedTarget = InkReaderResumeResolver.resolveInitialTarget(
            explicitNode: false,
            routeNodeID: nil,
            work: work,
            localRecord: localRecord,
            authenticated: isAuthenticated
        )
        let resumeEpisodeID = resolvedTarget.episodeNodeID
        let resumeNode = readableNodes.first { $0.id == resumeEpisodeID }
        let hasStartedReading = (isAuthenticated && (work?.position?.nodeID?.nilIfBlank != nil || work?.activeLocator != nil))
            || (localRecord?.nodeID?.nilIfBlank != nil)

        VStack(spacing: 0) {
            InkSubpageHeader(
                work?.title ?? "作品详情",
                subtitle: work.map { InkFormatters.workTypeLabel($0.type) }
            ) {
                if let work {
                    HStack(spacing: 6) {
                        Button {
                            showDownloadSheet = true
                        } label: {
                            Group {
                                if let activeDownloadTask, activeDownloadTask.isActive {
                                    ProgressView()
                                        .scaleEffect(0.8)
                                } else if offlineSummary?.hasUpdate == true {
                                    Image(systemName: "arrow.down.circle.dotted")
                                        .foregroundStyle(palette.accent.color)
                                } else if !downloadedNodeIDs.isEmpty {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundStyle(palette.success.color)
                                } else {
                                    Image(systemName: "arrow.down.circle")
                                }
                            }
                            .frame(width: 36, height: 36)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("离线缓存")
                        .disabled(!work.canOpenDownloadMenu)

                        if let shareURL = context.endpoints.workWebURL(workID: work.id) {
                            ShareLink(
                                item: shareURL,
                                message: Text("「\(work.title)」- \(work.author.displayName) | IGNG Ink")
                            ) {
                                Image(systemName: "square.and.arrow.up")
                                    .frame(width: 36, height: 36)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("分享作品")
                        }

                        Button {
                            if context.session.isSignedIn {
                                showReportSheet = true
                            } else {
                                Task { await context.session.signIn() }
                            }
                        } label: {
                            Image(systemName: "flag")
                                .foregroundStyle(palette.textSecondary.color)
                                .frame(width: 36, height: 36)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("举报作品")
                    }
                }
            }

            BentoListPage("", onRefresh: { await reloadAll(force: true) }) {
                if let warning {
                    InkWorkWarningView(context: context, work: warning) { await reloadAll(force: true) }
                } else if loading && work == nil {
                    BentoLoadingView("正在加载作品详情…")
                } else if let errorMessage, work == nil {
                    BentoErrorState(title: "作品详情加载失败", message: errorMessage) {
                        Task { await reloadAll(force: true) }
                    }
                } else if let work {
                    InkAdditionalWarnings(context: context, workID: workID, media: work.mediaDelivery,
                        supplemental: work.supplementalWarnings) { await reloadAll(force: true) }
                    workHeroCard(work)
                    metricsStrip(work, chapterCount: readableNodes.count)
                    synopsisAndTagsCard(work)
                    directoryEntryCard(
                        work: work,
                        readableNodes: readableNodes,
                        resumeNode: hasStartedReading ? resumeNode : nil,
                        offlineSummary: offlineSummary
                    )
                    reviewsEntryCard(work)
                    if !essays.isEmpty {
                        NavigationLink(value: InkRoute.essays(work.id)) {
                            BentoCard {
                                HStack(spacing: BentoSpacing.gap) {
                                    Image(systemName: "doc.richtext")
                                        .foregroundStyle(palette.accent.color)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("作者随笔与创作札记（\(essays.count)）")
                                            .bentoType(.cardTitle)
                                        Text(essays[0].title)
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                            .lineLimit(1)
                                    }
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                        .foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                    colophonFooter(work)
                }
            }

            if let work {
                bottomActionBar(
                    work: work,
                    hasStartedReading: hasStartedReading,
                    resumeLabel: resumeNode.map(InkFormatters.displayNodeTitle),
                    canStart: !readableNodes.isEmpty,
                    resumeTarget: resolvedTarget
                )
            }
        }
        .background(palette.canvas.color)
        .task(id: workID) {
            await reloadAll(force: false)
        }
        .sheet(isPresented: $showTocSheet) {
            if let work {
                InkTocAndBookmarksSheet(
                    work: work,
                    currentNodeID: hasStartedReading ? resumeEpisodeID : nil,
                    bookmarks: mergedBookmarks,
                    downloadedNodeIDs: downloadedNodeIDs,
                    onSelectNode: { node in
                        showTocSheet = false
                        nav.openReader(workID: work.id, nodeID: node.id, explicitNode: true)
                    },
                    onSelectBookmark: { bm in
                        if work.reviews[bm.nodeID]?.level == "BANNED" {
                            nav.showToast("该章节当前禁止查看", kind: .warning)
                        } else {
                            showTocSheet = false
                            nav.openReader(
                                workID: work.id,
                                nodeID: bm.nodeID,
                                explicitNode: true,
                                targetBlockID: bm.blockID,
                                targetCharOffset: bm.charOffset,
                                targetPageID: bm.pageID,
                                targetPageIndex: bm.pageIndex
                            )
                        }
                    },
                    onDeleteBookmark: { bm in
                        Task {
                            let synced = await context.deleteBookmark(workID: work.id, bookmark: bm)
                            cloudBookmarks.removeAll { $0.id == bm.id }
                            nav.showToast(synced ? "已删除书签" : "已在本地移除，联网后同步", kind: .success)
                        }
                    },
                    onDismiss: { showTocSheet = false }
                )
            }
        }
        .sheet(isPresented: $showDownloadSheet) {
            if let work {
                InkDownloadAccessSheet(
                    context: context,
                    workID: work.id,
                    currentNodeID: hasStartedReading ? resumeEpisodeID : nil,
                    onOpenDownloads: nil,
                    onShowToast: { nav.showToast($0, kind: .success) },
                    onDismiss: { showDownloadSheet = false }
                )
            }
        }
        .sheet(isPresented: $showReviewsSheet) {
            if let work {
                InkDiscussionSheet(
                    context: context,
                    workID: work.id,
                    editionVersion: work.editionVersion,
                    targetType: "WORK",
                    title: "书评与评分",
                    subtitle: work.title,
                    qualification: work.reading,
                    isWorkOwner: work.isOwner,
                    onRequireLogin: {
                        showReviewsSheet = false
                        Task { await context.session.signIn() }
                    },
                    onPosted: {
                        Task { await reloadAll(force: true) }
                    },
                    onDismiss: { showReviewsSheet = false }
                )
            }
        }
        .sheet(isPresented: $showReportSheet) {
            if let work {
                InkReportSheet(
                    title: "举报作品「\(work.title)」",
                    reasons: context.bootstrap?.reportReasons ?? [],
                    onSubmit: { code, detail in
                        _ = try await context.workRepository.submitReport(
                            workID: work.id,
                            request: InkCreateReportRequest(
                                targetType: "WORK",
                                targetID: "\(work.id)",
                                reason: detail,
                                reasonCode: code
                            )
                        )
                        nav.showToast("举报已提交，感谢你的反馈", kind: .success)
                    },
                    onDismiss: { showReportSheet = false }
                )
            }
        }
        .fullScreenCover(
            isPresented: Binding(get: { coverLightboxURL != nil }, set: { if !$0 { coverLightboxURL = nil } })
        ) {
            if let url = coverLightboxURL {
                InkImageLightbox(
                    workID: workID,
                    mediaID: work?.metadata.coverID,
                    imageURLString: url,
                    title: work?.title ?? "作品封面",
                    mediaIndex: context.offlineStorage.mediaIndex,
                    onDismiss: { coverLightboxURL = nil }
                )
                .environment(\.bentoImageSession, URL(string: url).map {
                    InkCoverCache.allowsReuse($0, workID: workID, delivery: work?.coverDelivery)
                } == true ? context.coverImages : nil)
            }
        }
    }

    private func workHeroCard(_ work: InkWorkDetailDTO) -> some View {
        let aiBadge = InkFormatters.aiLevelBadge(work.aiLevel ?? work.metadata.aiLevel, type: work.type)
        let visBadge = InkFormatters.audienceLabel(visibility: work.visibility, limited: work.limited)
        let cover = work.coverDelivery ?? work.metadata.coverID.flatMap { work.mediaDelivery[$0] }

        return BentoCard {
            HStack(alignment: .top, spacing: BentoSpacing.inset) {
                Button {
                    if cover == nil || cover?.display == "IMAGE",
                       let url = context.endpoints.resolveMediaURLString(cover?.url ?? work.coverURL, workID: work.id) {
                        coverLightboxURL = url
                    }
                } label: {
                    InkCoverView(
                        workID: work.id,
                        coverURL: work.coverURL,
                        mediaID: work.metadata.coverID,
                        title: work.title,
                        isGallery: work.isGallery,
                        endpoints: context.endpoints,
                        mediaIndex: context.offlineStorage.mediaIndex,
                        preferOffline: comparingDownload,
                        cornerRadius: BentoRadius.sm,
                        delivery: cover
                    )
                    .frame(width: work.isGallery ? 104 : 98)
                }
                .buttonStyle(.plain)

                VStack(alignment: .leading, spacing: 8) {
                    Text(work.title)
                        .bentoType(.sectionTitle)
                        .lineLimit(3)

                    if work.author.id > 0 {
                        NavigationLink(value: InkRoute.author(work.author.id)) {
                            HStack(spacing: 6) {
                                BentoAsyncImage(
                                    url: context.endpoints.resolveMediaURL(work.author.avatarURL),
                                    fallbackSymbol: "person.fill"
                                )
                                .frame(width: 22, height: 22)
                                .clipShape(Circle())

                                Text(work.author.displayName)
                                    .bentoType(.bodyMedium)
                                    .foregroundStyle(palette.textSecondary.color)
                                    .lineLimit(1)

                                Image(systemName: "chevron.right")
                                    .font(.caption2)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                        .buttonStyle(.plain)
                    } else {
                        Text(work.author.displayName)
                            .bentoType(.bodyMedium)
                            .foregroundStyle(palette.textSecondary.color)
                    }

                    HStack(spacing: 6) {
                        InkBadge(
                            text: InkFormatters.completionLabel(work.metadata.completion, type: work.type),
                            tone: work.metadata.completion == "COMPLETED" ? .success : .accent
                        )
                        if let visBadge {
                            InkBadge(text: visBadge, tone: .warning)
                        }
                        if let aiBadge {
                            InkBadge(text: aiBadge, tone: .neutral)
                        }
                    }
                }
            }
        }
    }

    private func metricsStrip(_ work: InkWorkDetailDTO, chapterCount: Int) -> some View {
        let unit = InkFormatters.episodeUnitLabel(work.type, galleryFormat: work.metadata.galleryFormat)
        return BentoCard {
            HStack(spacing: 0) {
                Button { showReviewsSheet = true } label: {
                    metricCell(
                        value: work.rating.count > 0 ? "\(InkFormatters.formatRating(work.rating)) 分" : "暂无",
                        label: work.rating.count > 0 ? "\(work.rating.count) 人评分" : "等待评分",
                        accent: work.rating.count > 0
                    )
                }
                .buttonStyle(.plain)

                Button { showTocSheet = true } label: {
                    metricCell(value: "\(chapterCount) \(unit)", label: "全部目录")
                }
                .buttonStyle(.plain)

                metricCell(value: InkFormatters.formatCount(work.stats.totalReaders), label: "累计读者")
                metricCell(value: InkFormatters.formatCount(work.stats.shelfCount), label: "在读/书架")
            }
        }
    }

    private func metricCell(value: String, label: String, accent: Bool = false) -> some View {
        VStack(spacing: 3) {
            Text(value)
                .bentoType(.cardTitle)
                .foregroundStyle((accent ? palette.accent : palette.textPrimary).color)
                .lineLimit(1)
            Text(label)
                .bentoType(.meta)
                .foregroundStyle(palette.textMuted.color)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func synopsisAndTagsCard(_ work: InkWorkDetailDTO) -> some View {
        let desc = work.metadata.description.trimmingCharacters(in: .whitespacesAndNewlines)
        if !desc.isEmpty || !work.metadata.tags.isEmpty {
            BentoCard {
                if !desc.isEmpty {
                    Text("作品简介").bentoType(.sectionTitle)
                    Text(desc)
                        .bentoType(.body)
                        .foregroundStyle(palette.textSecondary.color)
                        .lineLimit(synopsisExpanded ? nil : 5)
                    if desc.count > 120 || desc.filter({ $0 == "\n" }).count >= 4 {
                        Button(synopsisExpanded ? "收起简介" : "展开全部") {
                            synopsisExpanded.toggle()
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)
                    }
                }
                if !work.metadata.tags.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(work.metadata.tags, id: \.self) { tag in
                                NavigationLink(value: InkRoute.exploreTag(workType: work.type, tag: tag)) {
                                    Text("# \(tag)")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.accent.color)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
            }
        }
    }

    private func directoryEntryCard(
        work: InkWorkDetailDTO,
        readableNodes: [InkDirectoryNodeDTO],
        resumeNode: InkDirectoryNodeDTO?,
        offlineSummary: InkOfflineWorkSummary?
    ) -> some View {
        let unit = InkFormatters.episodeUnitLabel(work.type, galleryFormat: work.metadata.galleryFormat)
        let latestNode = readableNodes.last

        return BentoCard {
            HStack {
                Text("目录").bentoType(.sectionTitle)
                Text("共 \(readableNodes.count) \(unit)")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
                Spacer()
                if let offlineSummary, offlineSummary.downloadedNodeCount > 0 {
                    InkBadge(text: "已离线 \(offlineSummary.downloadedNodeCount) \(unit)", tone: .success)
                }
                Button("全部目录 ▸") {
                    showTocSheet = true
                }
                .bentoType(.caption)
                .foregroundStyle(palette.accent.color)
            }

            if let resumeNode {
                Button {
                    nav.openReader(workID: work.id, nodeID: resumeNode.id, explicitNode: false)
                } label: {
                    HStack {
                        InkBadge(text: "上次读至", tone: .accent)
                        Text(InkFormatters.displayNodeTitle(resumeNode))
                            .bentoType(.body)
                            .lineLimit(1)
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted.color)
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.plain)
            }

            if let latestNode {
                Button {
                    if work.reviews[latestNode.id]?.level == "BANNED" {
                        nav.showToast("该章节当前禁止查看", kind: .warning)
                    } else {
                        nav.openReader(workID: work.id, nodeID: latestNode.id, explicitNode: true)
                    }
                } label: {
                    HStack {
                        InkBadge(text: "最新更新", tone: .neutral)
                        Text(InkFormatters.displayNodeTitle(latestNode))
                            .bentoType(.body)
                            .lineLimit(1)
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.caption)
                            .foregroundStyle(palette.textMuted.color)
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.plain)
            }

            if work.isGallery && readableNodes.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(Array(readableNodes.suffix(4))) { ep in
                            Button {
                                if work.reviews[ep.id]?.level == "BANNED" {
                                    nav.showToast("该话当前禁止查看", kind: .warning)
                                } else {
                                    nav.openReader(workID: work.id, nodeID: ep.id, explicitNode: true)
                                }
                            } label: {
                                Text(InkFormatters.displayNodeTitle(ep))
                                    .bentoType(.caption)
                                    .lineLimit(1)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    private func reviewsEntryCard(_ work: InkWorkDetailDTO) -> some View {
        let countHint = max(work.rating.count, totalCommentsCount)
        return BentoCard {
            HStack {
                Text("书评与评分").bentoType(.sectionTitle)
                if countHint > 0 {
                    Text("(\(countHint))")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }
                Spacer()
                Button("写书评 / 评分 ▸") {
                    showReviewsSheet = true
                }
                .bentoType(.caption)
                .foregroundStyle(palette.accent.color)
            }

            if commentsPreview.isEmpty {
                Text("还没有公开书评，读完后欢迎留下你的第一条评价。")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textMuted.color)
            } else {
                ForEach(commentsPreview) { item in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(item.user?.displayName ?? "读者")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                            if let score = item.score, score > 0 {
                                InkBadge(text: "\(score)★", tone: .warning)
                            }
                            Spacer()
                            Text(InkFormatters.relativeTime(item.createdAt))
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        if let text = item.text?.nilIfBlank {
                            Text(text)
                                .bentoType(.body)
                                .lineLimit(2)
                        }
                    }
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                }
            }
        }
    }

    private func colophonFooter(_ work: InkWorkDetailDTO) -> some View {
        let license = InkFormatters.licenseLabel(work.rights.license.nilIfBlank ?? work.metadata.license)
        return NavigationLink(value: InkRoute.backstage(work.id)) {
            BentoCard(soft: true) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("创作声明与幕后资料")
                            .bentoType(.bodyMedium)
                        Text(license)
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                            .lineLimit(1)
                    }
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(palette.textMuted.color)
                }
            }
        }
        .buttonStyle(BentoCardButtonStyle())
    }

    private func bottomActionBar(
        work: InkWorkDetailDTO,
        hasStartedReading: Bool,
        resumeLabel: String?,
        canStart: Bool,
        resumeTarget: InkResolvedReaderTarget
    ) -> some View {
        VStack(spacing: 0) {
            BentoDivider()
            HStack(spacing: BentoSpacing.small) {
                InkShelfButton(context: context, work: work) { await reloadAll(force: true) }
                    .frame(width: 118)

                let readTitle: String = {
                    if !canStart { return "暂无可读章节" }
                    if hasStartedReading {
                        if let resumeLabel {
                            return "继续 · \(String(resumeLabel.prefix(12)))"
                        }
                        return "继续阅读"
                    }
                    return "开始阅读"
                }()

                Button(readTitle) {
                    nav.openReader(
                        workID: work.id,
                        nodeID: resumeTarget.episodeNodeID,
                        explicitNode: false,
                        targetBlockID: resumeTarget.blockID,
                        targetCharOffset: resumeTarget.charOffset,
                        targetPageID: resumeTarget.comicPageID,
                        targetPageIndex: resumeTarget.pageIndex
                    )
                }
                .buttonStyle(BentoButtonStyle())
                .disabled(!canStart)
            }
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.vertical, 10)
            .background(palette.tile.color)
        }
    }

    private func reloadAll(force: Bool) async {
        reloadGeneration += 1
        let generation = reloadGeneration
        loading = work == nil
        errorMessage = nil
        comparingDownload = false
        let saved = !force ? await context.offlineStorage.downloadedDetail(workID: workID) : nil
        guard generation == reloadGeneration, !Task.isCancelled, context.isCurrentAccount else { return }
        if let saved, !saved.requiresWarning {
            comparingDownload = true
            warning = nil
            work = saved
            loading = false
        }
        do {
            let loaded: InkWorkDetailDTO
            if let saved, comparingDownload, try await context.workRepository.downloadIsCurrent(saved) {
                loaded = saved
            } else {
                loaded = try await context.workRepository.getWorkDetail(workID: workID, force: force)
            }
            guard generation == reloadGeneration, !Task.isCancelled, context.isCurrentAccount else { return }
            warning = loaded.requiresWarning ? loaded : nil
            work = loaded.requiresWarning ? nil : loaded
        } catch {
            guard generation == reloadGeneration, !Task.isCancelled, context.isCurrentAccount else { return }
            warning = nil
            work = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        comparingDownload = false
        loading = false
        if isAuthenticated, work != nil {
            await context.syncPendingLocalProgress(workIDFilter: workID)
            await context.syncPendingLocalBookmarks(workIDFilter: workID)
        }
        guard generation == reloadGeneration, !Task.isCancelled, context.isCurrentAccount, let loaded = work else { return }
        let repo = context.workRepository
        let libRepo = context.libraryRepository
        let wid = loaded.id
        let authed = isAuthenticated

        async let bmTask: InkBookmarksResponseDTO? = authed ? (try? libRepo.listBookmarks(workID: wid, force: force)) : nil
        async let essaysTask: InkEssaysResponseDTO? = try? repo.listEssays(workID: wid, force: force)
        async let commentsTask: InkCommentsResponseDTO? = try? repo.listComments(workID: wid, targetType: "WORK", includeSpoilers: false)

        if let bms = await bmTask {
            cloudBookmarks = bms.bookmarks
        }
        if let ess = await essaysTask {
            essays = ess.essays
        }
        if let com = await commentsTask {
            totalCommentsCount = com.comments.count
            commentsPreview = Array(
                com.comments
                    .filter { !$0.spoiler && !$0.redacted && ($0.text?.nilIfBlank != nil) }
                    .sorted { lhs, rhs in
                        if lhs.isAuthor != rhs.isAuthor { return lhs.isAuthor }
                        return lhs.counts.likes > rhs.counts.likes
                    }
                    .prefix(3)
            )
        }
    }
}

// MARK: - Author Essays List & Detail Screens

struct InkEssaysListView: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let workID: Int

    @State private var response: InkEssaysResponseDTO?
    @State private var warning: InkWorkDetailDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    var body: some View {
        let essays = response?.essays ?? []
        VStack(spacing: 0) {
            InkSubpageHeader(
                "作者随笔",
                subtitle: essays.isEmpty ? nil : "共 \(essays.count) 篇创作札记"
            )

            BentoListPage("", onRefresh: { await reload(force: true) }) {
                if let warning {
                    InkRestrictionPrompt(context: context, workID: workID, challenge: warning.warningChallenge,
                        message: warning.warningMessage) { await reload(force: true) }
                } else if loading && response == nil {
                    BentoLoadingView("正在加载随笔…")
                } else if let errorMessage, response == nil {
                    BentoErrorState(message: errorMessage) {
                        Task { await reload(force: true) }
                    }
                } else if essays.isEmpty {
                    BentoEmptyState(
                        symbol: "doc.richtext",
                        title: "暂无作者随笔",
                        message: "作者发布创作谈、番外说明或世界观札记后会显示在这里。"
                    )
                } else {
                    ForEach(essays) { essay in
                        NavigationLink(value: InkRoute.essayDetail(workID: workID, essayID: essay.id)) {
                            BentoCard {
                                Text(
                                    InkFormatters.essayScopeCaption(
                                        scope: essay.normalizedScope,
                                        workType: response?.workType,
                                        unitLabel: response?.unitLabel,
                                        targetName: essay.targetName
                                    )
                                )
                                .bentoType(.meta)
                                .foregroundStyle(palette.accent.color)

                                HStack(spacing: 6) {
                                    if essay.pinned {
                                        InkBadge(text: "置顶", tone: .accent)
                                    }
                                    Text(essay.title.nilIfBlank ?? "未命名随笔")
                                        .bentoType(.cardTitle)
                                        .lineLimit(2)
                                }
                                if let summary = essay.resolvedExcerpt {
                                    Text(summary)
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                        .lineLimit(3)
                                }
                                let timeText = InkFormatters.relativeTime(essay.publishedAt ?? essay.updatedAt)
                                if !timeText.isEmpty {
                                    Text(timeText)
                                        .bentoType(.meta)
                                        .foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reload(force: false) }
    }

    private func reload(force: Bool) async {
        loading = response == nil
        errorMessage = nil
        do {
            let detail = try await context.workRepository.getWorkDetail(workID: workID, force: force)
            warning = detail.requiresWarning ? detail : nil
            response = detail.requiresWarning ? nil : try await context.workRepository.listEssays(workID: workID, force: force)
        } catch {
            response = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}

struct InkEssayDetailView: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let workID: Int
    let essayID: Int

    @State private var essay: InkEssayDetailDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader(
                essay?.title.nilIfBlank ?? "作者随笔",
                subtitle: essay.map { InkFormatters.relativeTime($0.publishedAt ?? $0.updatedAt) }?.nilIfBlank
            )

            BentoListPage("", onRefresh: { await reload(force: true) }) {
                if loading && essay == nil {
                    BentoLoadingView("正在加载随笔正文…")
                } else if let errorMessage, essay == nil {
                    BentoErrorState(message: errorMessage) {
                        Task { await reload(force: true) }
                    }
                } else if let essay {
                    if essay.requiresWarning {
                        InkRestrictionPrompt(context: context, workID: workID, challenge: essay.warningChallenge,
                            message: essay.warningMessage ?? essay.moderation?.reason,
                            subject: "essay:\(essayID)") { await reload(force: true) }
                    } else {
                        InkBadge(
                            text: InkFormatters.essayScopeCaption(
                                scope: essay.normalizedScope,
                                workType: essay.workType,
                                unitLabel: essay.unitLabel,
                                targetName: essay.targetName
                            ),
                            tone: .accent
                        )
                        Text(essay.title.nilIfBlank ?? "作者随笔")
                            .bentoType(.pageTitle)
                        BentoMarkdownView(essay.resolvedBody)
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reload(force: false) }
    }

    private func reload(force: Bool) async {
        loading = essay == nil
        errorMessage = nil
        do {
            essay = try await context.workRepository.getEssay(workID: workID, essayID: essayID, force: force)
        } catch {
            essay = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}

// MARK: - Colophon & Backstage (AI Disclosure + Material Repo Viewer)

struct InkBackstageView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.openURL) private var openURL
    let context: InkAppContext
    let workID: Int

    @State private var work: InkWorkDetailDTO?
    @State private var warning: InkWorkDetailDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    @State private var repoTree: InkMaterialRepoTreeDTO?
    @State private var repoLoading = false
    @State private var repoError: String?
    @State private var currentDir = ""
    @State private var previewFile: InkMaterialRepoFileDTO?
    @State private var previewLoadingPath: String?
    @State private var lightboxImage: (url: String, title: String)?

    var body: some View {
        let hasMaterialRepo = work?.metadata.materialRepo.nilIfBlank != nil
        let visibleEntries: [InkMaterialRepoEntryDTO] = {
            let all = repoTree?.entries ?? []
            return all.filter { entry in
                let parent = entry.path.contains("/")
                    ? String(entry.path[..<entry.path.lastIndex(of: "/")!])
                    : ""
                return parent == currentDir
            }
            .sorted { lhs, rhs in
                if (lhs.type == "dir") != (rhs.type == "dir") {
                    return lhs.type == "dir"
                }
                return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
            }
        }()

        VStack(spacing: 0) {
            InkSubpageHeader("创作声明与幕后资料", subtitle: work?.title)

            BentoListPage("", onRefresh: { await reloadWork(force: true) }) {
                if let warning {
                    InkRestrictionPrompt(context: context, workID: workID, challenge: warning.warningChallenge,
                        message: warning.warningMessage) { await reloadWork(force: true) }
                } else if loading && work == nil {
                    BentoLoadingView("正在加载声明资料…")
                } else if let errorMessage, work == nil {
                    BentoErrorState(message: errorMessage) {
                        Task { await reloadWork(force: true) }
                    }
                } else if let work {
                    BentoCard {
                        Text("AI 参与声明").bentoType(.sectionTitle)
                        Text("披露创作事实，便于读者了解成稿方式")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                        let aiBadge = InkFormatters.aiLevelBadge(work.aiLevel ?? work.metadata.aiLevel, type: work.type) ?? "未声明"
                        HStack {
                            Text("创作方式").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            InkBadge(text: aiBadge, tone: .accent)
                        }
                        if work.isGallery && (work.metadata.aiOutlineMode?.nilIfBlank != nil || work.metadata.aiVisualMode?.nilIfBlank != nil) {
                            Text("脚本/构思：\(InkFormatters.aiSourceLabel(work.metadata.aiOutlineMode)) · 画面绘制：\(InkFormatters.aiSourceLabel(work.metadata.aiVisualMode))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                        if let decl = work.metadata.aiDeclaration.nilIfBlank {
                            Text(decl)
                                .bentoType(.body)
                                .padding(10)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                        }
                    }

                    BentoCard {
                        Text("版权与许可协议").bentoType(.sectionTitle)
                        let license = InkFormatters.licenseLabel(work.rights.license.nilIfBlank ?? work.metadata.license)
                        Text(license).bentoType(.bodyMedium)
                        if let note = (work.rights.note.nilIfBlank ?? work.metadata.licenseNote.nilIfBlank) {
                            Text(note)
                                .bentoType(.body)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                        if let ver = work.rights.agreementVersion?.nilIfBlank {
                            Text("发布协议版本：\(ver)")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                    }

                    if hasMaterialRepo {
                        BentoCard {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("公开素材仓库").bentoType(.sectionTitle)
                                    let repoLabel = repoTree.map {
                                        "\($0.repo.label.nilIfBlank ?? $0.repo.provider) · \($0.repo.owner)/\($0.repo.name) (\($0.repo.branch))"
                                    } ?? work.metadata.materialRepo
                                    Text(repoLabel)
                                        .bentoType(.mono)
                                        .foregroundStyle(palette.textSecondary.color)
                                        .lineLimit(1)
                                }
                                Spacer()
                                Button {
                                    Task { await loadRepoTree(force: true) }
                                } label: {
                                    Image(systemName: "arrow.clockwise")
                                        .frame(width: 32, height: 32)
                                }
                                .buttonStyle(.plain)
                                .disabled(repoLoading)

                                if let extStr = (repoTree?.repo.url.nilIfBlank ?? (work.metadata.materialRepo.hasPrefix("http") ? work.metadata.materialRepo : nil)),
                                   let extURL = URL(string: extStr) {
                                    Button {
                                        openURL(extURL)
                                    } label: {
                                        Image(systemName: "arrow.up.right.square")
                                            .foregroundStyle(palette.accent.color)
                                            .frame(width: 32, height: 32)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }

                            if !currentDir.isEmpty {
                                Button {
                                    if let idx = currentDir.lastIndex(of: "/") {
                                        currentDir = String(currentDir[..<idx])
                                    } else {
                                        currentDir = ""
                                    }
                                } label: {
                                    HStack(spacing: 6) {
                                        Image(systemName: "chevron.left")
                                        Text("/\(currentDir)").bentoType(.mono).lineLimit(1)
                                        Spacer()
                                    }
                                    .foregroundStyle(palette.accent.color)
                                    .padding(8)
                                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            }

                            if repoLoading && repoTree == nil {
                                BentoLoadingView("正在读取仓库目录…")
                            } else if let repoError, repoTree == nil {
                                BentoErrorState(message: repoError) {
                                    Task { await loadRepoTree(force: true) }
                                }
                            } else if visibleEntries.isEmpty {
                                Text("当前目录下暂无可浏览文件。")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textMuted.color)
                            } else {
                                ForEach(visibleEntries) { entry in
                                    Button {
                                        handleRepoEntryTap(entry)
                                    } label: {
                                        HStack(spacing: 10) {
                                            Image(systemName: repoEntryIcon(entry))
                                                .foregroundStyle((entry.type == "dir" ? palette.accent : palette.textSecondary).color)
                                            Text(entry.name)
                                                .bentoType(.body)
                                                .lineLimit(1)
                                            Spacer()
                                            if previewLoadingPath == entry.path {
                                                ProgressView().scaleEffect(0.75)
                                            } else if entry.type != "dir" && entry.size > 0 {
                                                Text(InkFormatters.formatFileSize(entry.size))
                                                    .bentoType(.meta)
                                                    .foregroundStyle(palette.textMuted.color)
                                            }
                                            Image(systemName: "chevron.right")
                                                .font(.caption2)
                                                .foregroundStyle(palette.textMuted.color)
                                        }
                                        .padding(.vertical, 8)
                                    }
                                    .buttonStyle(.plain)
                                    BentoDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reloadWork(force: false) }
        .sheet(isPresented: Binding(get: { previewFile != nil }, set: { if !$0 { previewFile = nil } })) {
            if let file = previewFile {
                NavigationStack {
                    ScrollView {
                        VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                            Text("\(file.path) · \(InkFormatters.formatFileSize(file.size))")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                            if file.kind == "markdown" {
                                BentoMarkdownView(file.content)
                            } else {
                                ScrollView(.horizontal, showsIndicators: true) {
                                    Text(file.content)
                                        .bentoType(.mono)
                                        .textSelection(.enabled)
                                        .padding(12)
                                }
                                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                            }
                            if let blob = file.blobURL?.nilIfBlank, let url = URL(string: blob) {
                                Button("在原仓库查看完整文件") {
                                    openURL(url)
                                }
                                .buttonStyle(BentoSecondaryButtonStyle())
                            }
                        }
                        .padding(BentoSpacing.inset)
                    }
                    .background(palette.canvas.color)
                    .navigationTitle(file.name.nilIfBlank ?? file.path)
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("关闭") { previewFile = nil }
                        }
                    }
                }
            }
        }
        .fullScreenCover(
            isPresented: Binding(get: { lightboxImage != nil }, set: { if !$0 { lightboxImage = nil } })
        ) {
            if let img = lightboxImage {
                InkImageLightbox(
                    workID: workID,
                    mediaID: nil,
                    imageURLString: img.url,
                    title: img.title,
                    mediaIndex: nil,
                    onDismiss: { lightboxImage = nil }
                )
            }
        }
    }

    private func repoEntryIcon(_ entry: InkMaterialRepoEntryDTO) -> String {
        if entry.type == "dir" { return "folder.fill" }
        switch entry.kind {
        case "image": return "photo"
        case "markdown", "text": return "doc.text"
        default: return "doc"
        }
    }

    private func handleRepoEntryTap(_ entry: InkMaterialRepoEntryDTO) {
        if entry.type == "dir" {
            currentDir = entry.path
        } else if entry.kind == "image" {
            lightboxImage = (context.endpoints.materialRepoRawURLString(workID: workID, path: entry.path), entry.name)
        } else if entry.previewable && !entry.tooLarge {
            Task {
                previewLoadingPath = entry.path
                if let loaded = try? await context.workRepository.getMaterialRepoFile(workID: workID, path: entry.path) {
                    previewFile = loaded
                }
                previewLoadingPath = nil
            }
        } else if let ext = (entry.blobURL?.nilIfBlank ?? entry.rawExternalURL?.nilIfBlank),
                  let url = URL(string: ext) {
            openURL(url)
        }
    }

    private func reloadWork(force: Bool) async {
        loading = work == nil
        errorMessage = nil
        do {
            let loaded = try await context.workRepository.getWorkDetail(workID: workID, force: force)
            warning = loaded.requiresWarning ? loaded : nil
            work = loaded.requiresWarning ? nil : loaded
            if !loaded.requiresWarning, loaded.metadata.materialRepo.nilIfBlank != nil {
                await loadRepoTree(force: force)
            }
        } catch {
            warning = nil
            work = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func loadRepoTree(force: Bool) async {
        repoLoading = true
        repoError = nil
        do {
            repoTree = try await context.workRepository.getMaterialRepoTree(workID: workID, forceRefresh: force)
        } catch {
            repoError = InkErrorMapper.describe(error)
        }
        repoLoading = false
    }
}

// MARK: - Spoiler-Projected Characters & Worldbuilding Lore Drawer

struct InkSupplementalDrawerSheet: View {
    private enum SupplementalTab: String, CaseIterable {
        case all = "全部"
        case characters = "角色"
        case lore = "设定"
    }

    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let workID: Int
    let currentNodeID: String?
    let currentNodeTitle: String?
    let onOpenCharacterDiscussion: (InkCharacterDTO) -> Void
    let onDismiss: () -> Void

    @State private var tab: SupplementalTab = .all
    @State private var projectedWork: InkWorkDetailDTO?
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var lightboxTarget: (mediaID: String?, url: String, title: String)?

    var body: some View {
        let characters = projectedWork?.metadata.characters ?? []
        let loreList = projectedWork?.metadata.lore ?? []

        NavigationStack {
            VStack(spacing: 0) {
                if !characters.isEmpty || !loreList.isEmpty {
                    Picker("角色与设定", selection: $tab) {
                        Text("全部 (\(characters.count + loreList.count))").tag(SupplementalTab.all)
                        Text("角色 (\(characters.count))").tag(SupplementalTab.characters)
                        Text("设定 (\(loreList.count))").tag(SupplementalTab.lore)
                    }
                    .pickerStyle(.segmented)
                    .padding(BentoSpacing.inset)
                    BentoDivider()
                }

                if let projectedWork, !projectedWork.requiresWarning {
                    InkAdditionalWarnings(context: context, workID: workID, media: projectedWork.mediaDelivery,
                        supplemental: projectedWork.supplementalWarnings) { await loadProjected(force: true) }
                }
                if loading && projectedWork == nil {
                    BentoLoadingView("正在按当前章节解锁设定…")
                    Spacer()
                } else if let errorMessage, projectedWork == nil {
                    BentoErrorState(message: errorMessage) {
                        Task { await loadProjected(force: true) }
                    }
                    .padding(BentoSpacing.inset)
                    Spacer()
                } else if let warning = projectedWork, warning.requiresWarning {
                    InkRestrictionPrompt(context: context, workID: workID, challenge: warning.warningChallenge,
                        message: warning.warningMessage, subject: currentNodeID ?? "") { await loadProjected(force: true) }
                    Spacer()
                } else if characters.isEmpty && loreList.isEmpty {
                    BentoEmptyState(
                        symbol: "person.2.crop.square.stack",
                        title: "当前进度暂无已解锁角色或设定",
                        message: "随着阅读推进，作者设定的角色档案与世界观词条会自动解锁防剧透内容。"
                    )
                    .padding(BentoSpacing.inset)
                    Spacer()
                } else {
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                            if (tab == .all || tab == .characters) && !characters.isEmpty {
                                ForEach(characters) { ch in
                                    characterCard(ch)
                                }
                            }
                            if (tab == .all || tab == .lore) && !loreList.isEmpty {
                                ForEach(loreList) { entry in
                                    loreCard(entry)
                                }
                            }
                        }
                        .padding(BentoSpacing.inset)
                    }
                }
            }
            .background(palette.canvas.color)
            .navigationTitle("角色与世界设定")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭", action: onDismiss)
                }
            }
            .task {
                await loadProjected(force: false)
            }
            .fullScreenCover(
                isPresented: Binding(get: { lightboxTarget != nil }, set: { if !$0 { lightboxTarget = nil } })
            ) {
                if let item = lightboxTarget {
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
        }
    }

    private func characterCard(_ ch: InkCharacterDTO) -> some View {
        let portraitURL = ch.mediaID?.nilIfBlank.flatMap { mid in
            projectedWork?.resolveMediaURLString(mediaID: mid, endpoints: context.endpoints)
        }
        let unlockedIlls = ch.illustrations.filter { !$0.locked && ($0.mediaID?.nilIfBlank != nil) }
        let unlockedEntries = ch.hiddenEntries.filter { !$0.locked && ($0.body?.nilIfBlank != nil) }
        let lockedCount = ch.illustrations.filter(\.locked).count + ch.hiddenEntries.filter(\.locked).count

        return BentoCard {
            HStack(alignment: .top, spacing: BentoSpacing.gap) {
                if let portraitURL {
                    Button {
                        lightboxTarget = (ch.mediaID, portraitURL, ch.name)
                    } label: {
                        InkMediaImageView(
                            workID: workID,
                            mediaID: ch.mediaID,
                            remoteURLString: portraitURL,
                            contentMode: .fill,
                            mediaIndex: context.offlineStorage.mediaIndex
                        )
                        .frame(width: 68, height: 90)
                        .clipShape(RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

                VStack(alignment: .leading, spacing: 5) {
                    HStack {
                        Text(ch.name.nilIfBlank ?? "未命名角色")
                            .bentoType(.cardTitle)
                        InkBadge(
                            text: InkFormatters.characterRoleLabel(ch.role),
                            tone: ch.role == "PROTAGONIST" ? .accent : .neutral
                        )
                        Spacer()
                        Button {
                            onOpenCharacterDiscussion(ch)
                        } label: {
                            Label("讨论", systemImage: "bubble.left")
                                .bentoType(.meta)
                                .foregroundStyle(palette.accent.color)
                        }
                        .buttonStyle(.plain)
                    }
                    if !ch.aliases.isEmpty {
                        Text("别称：\(ch.aliases.joined(separator: " / "))")
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                    }
                    if let sum = ch.summary.nilIfBlank {
                        Text(sum)
                            .bentoType(.body)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                }
            }

            if !unlockedIlls.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(unlockedIlls) { ill in
                            if let mid = ill.mediaID,
                               let url = projectedWork?.resolveMediaURLString(mediaID: mid, endpoints: context.endpoints) {
                                Button {
                                    lightboxTarget = (mid, url, ill.title?.nilIfBlank ?? ill.caption?.nilIfBlank ?? ch.name)
                                } label: {
                                    InkMediaImageView(
                                        workID: workID,
                                        mediaID: mid,
                                        remoteURLString: url,
                                        contentMode: .fill,
                                        mediaIndex: context.offlineStorage.mediaIndex
                                    )
                                    .frame(width: 72, height: 96)
                                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
            }

            forEntryList(unlockedEntries)

            if lockedCount > 0 {
                HStack(spacing: 4) {
                    Image(systemName: "lock.fill")
                    Text("另有 \(lockedCount) 条后续剧情档案将在读到对应章节后解锁")
                }
                .bentoType(.meta)
                .foregroundStyle(palette.textMuted.color)
            }
        }
    }

    @ViewBuilder
    private func forEntryList(_ entries: [InkHiddenEntryDTO]) -> some View {
        ForEach(entries) { hidden in
            if let body = hidden.body?.nilIfBlank {
                Text(body)
                    .bentoType(.caption)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
            }
        }
    }

    private func loreCard(_ lore: InkLoreEntryDTO) -> some View {
        let unlockedContents = lore.contents.filter { !$0.locked && ($0.body?.nilIfBlank != nil) }
        let lockedCount = lore.contents.filter(\.locked).count + (lore.locked ? 1 : 0)

        return BentoCard {
            HStack {
                Text(lore.name?.nilIfBlank ?? "设定词条")
                    .bentoType(.cardTitle)
                if let cat = lore.category?.nilIfBlank {
                    InkBadge(text: cat, tone: .neutral)
                }
            }
            if lore.locked {
                HStack(spacing: 4) {
                    Image(systemName: "lock.fill")
                    Text("该词条将在后续章节解锁")
                }
                .bentoType(.caption)
                .foregroundStyle(palette.textMuted.color)
            } else {
                ForEach(unlockedContents) { item in
                    VStack(alignment: .leading, spacing: 4) {
                        if let t = item.title?.nilIfBlank {
                            Text(t).bentoType(.bodyMedium)
                        }
                        if let b = item.body?.nilIfBlank {
                            Text(b)
                                .bentoType(.body)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                }
                if lockedCount > 0 {
                    HStack(spacing: 4) {
                        Image(systemName: "lock.fill")
                        Text("另有 \(lockedCount) 条设定随后续阅读进度解锁")
                    }
                    .bentoType(.meta)
                    .foregroundStyle(palette.textMuted.color)
                }
            }
        }
    }

    private func loadProjected(force: Bool) async {
        loading = projectedWork == nil
        errorMessage = nil
        do {
            projectedWork = try await context.workRepository.getWorkDetail(
                workID: workID,
                atNode: currentNodeID,
                force: force
            )
        } catch {
            projectedWork = nil
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}
#endif
