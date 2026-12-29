#if os(iOS)
import IGNGCore
import ImageIO
import PhotosUI
import SwiftUI
import UIKit

// MARK: - Off-MainActor Image Downsampler & JPEG Encoder

enum InkImageUploadHelper {
    nonisolated static func prepareJPEG(
        from rawData: Data,
        maxDimension: Int = 1600,
        quality: CGFloat = 0.84
    ) async -> Data? {
        await Task.detached(priority: .userInitiated) {
            let cfData = rawData as CFData
            guard let source = CGImageSourceCreateWithData(cfData, nil) else {
                return UIImage(data: rawData)?.jpegData(compressionQuality: quality)
            }
            let options: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceShouldCacheImmediately: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: maxDimension
            ]
            guard let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
                return UIImage(data: rawData)?.jpegData(compressionQuality: quality)
            }
            return UIImage(cgImage: cgImage).jpegData(compressionQuality: quality)
        }.value
    }
}

// MARK: - Tab 4: Profile & Account Hub

struct InkProfileTabView: View {
    @Environment(BentoTabRouter.self) private var router
    @Environment(\.bentoPalette) private var palette
    @Environment(\.openURL) private var openURL
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var statsSummary: InkReadingStatsSummaryDTO?

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    var body: some View {
        let offlineCount = context.downloadManager.catalog.count
        let offlineBytes = context.downloadManager.catalog.values.reduce(Int64(0)) { $0 + $1.totalBytes }
        let activeDownloads = context.downloadManager.tasks.values.filter(\.isActive).count
        let offlineSubtitle: String = {
            if activeDownloads > 0 { return "正在下载 \(activeDownloads) 部作品" }
            if offlineCount > 0 { return "已离线 \(offlineCount) 本 · \(InkFormatters.formatStorageSize(offlineBytes))" }
            return "无网环境下阅读小说与漫画"
        }()
        let followingCount = context.bootstrap?.viewer.followingAuthorsCount ?? 0

        BentoAccountPreferencesPage(
            signInDescription: "登录 IGNG 账户后可跨设备同步书架、阅读进度、30 天阅读统计、评分书评与关注作者更新提醒。",
            openSettings: { router.paths[router.selection].append(InkRoute.appSettings) }
        ) {
            if isAuthenticated, let summary = statsSummary {
                BentoCard(soft: true) {
                    HStack {
                        InkBadge(
                            text: "今日阅读 \(InkFormatters.formatDuration(summary.todaySeconds)) · 连续 \(summary.streakDays) 天",
                            tone: .accent
                        )
                        Spacer()
                        NavigationLink(value: InkRoute.stats) {
                            Text("查看统计 ▸")
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            VStack(alignment: .leading, spacing: BentoSpacing.small) {
                Text(isAuthenticated ? "阅读与互动" : "阅读与规范")
                    .bentoType(.sectionTitle)

                profileNavRow(
                    route: .downloads,
                    title: "离线下载",
                    subtitle: offlineSubtitle,
                    symbol: "arrow.down.circle"
                )
                profileNavRow(
                    route: .history,
                    title: isAuthenticated ? "阅读历史" : "本地阅读历史",
                    subtitle: "查看与管理最近读过的章节记录",
                    symbol: "clock.arrow.circlepath"
                )

                if context.session.isSignedIn {
                    profileNavRow(
                        route: .stats,
                        title: "阅读统计",
                        subtitle: statsSummary.map { "累计读过 \($0.worksReadCount) 本 · 完读 \($0.completedChapters) 节" } ?? "近 30 天每日阅读投入与分布",
                        symbol: "chart.bar.xaxis"
                    )
                    profileNavRow(
                        route: .followedAuthors,
                        title: "关注的作者",
                        subtitle: followingCount > 0 ? "已关注 \(followingCount) 位创作者" : "查看关注作者与最新作品",
                        symbol: "person.2"
                    )
                    profileNavRow(
                        route: .appeals,
                        title: "我的申诉与审核记录",
                        subtitle: "查看书评、评论状态与发起复核申诉",
                        symbol: "checkmark.shield"
                    )

                    profileNavRow(
                        route: .creator,
                        title: "创作中心",
                        subtitle: "撰写小说章节、上传漫画、管理随笔与送审发布",
                        symbol: "square.and.pencil"
                    )
                }
            }

            BentoCard {
                Label("规范与条款", systemImage: "doc.text")
                    .bentoType(.cardTitle)

                if let rulesURL = context.endpoints.rulesWebURL() {
                    Button {
                        openURL(rulesURL)
                    } label: {
                        HStack {
                            Text("IGNG Ink 社区规则").bentoType(.body)
                            Spacer()
                            Image(systemName: "arrow.up.right.square")
                                .font(.caption)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }

                BentoDivider()

                if let termsURL = context.endpoints.termsWebURL() {
                    Button {
                        openURL(termsURL)
                    } label: {
                        HStack {
                            Text("服务条款与隐私说明").bentoType(.body)
                            Spacer()
                            Image(systemName: "arrow.up.right.square")
                                .font(.caption)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .task(id: context.activeUserID) {
            if isAuthenticated,
               let loaded = try? await context.libraryRepository.getReadingStats(days: 30) {
                statsSummary = loaded.summary
            } else {
                statsSummary = nil
            }
        }
    }

    private func profileNavRow(
        route: InkRoute,
        title: String,
        subtitle: String,
        symbol: String
    ) -> some View {
        NavigationLink(value: route) {
            BentoCard {
                HStack(spacing: BentoSpacing.gap) {
                    Image(systemName: symbol)
                        .font(.title3)
                        .foregroundStyle(palette.accent.color)
                        .frame(width: 40, height: 40)
                        .background(
                            palette.accentSoft.color,
                            in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous)
                        )
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        Text(title).bentoType(.cardTitle)
                        Text(subtitle)
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                }
            }
        }
        .buttonStyle(BentoCardButtonStyle())
    }
}

// MARK: - Followed Authors Screen

struct InkFollowedAuthorsView: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var authors: [InkFollowingAuthorItemDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var busyIDs: Set<Int> = []

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader(
                "关注的作者",
                subtitle: authors.isEmpty ? nil : "共 \(authors.count) 位"
            )

            BentoListPage("", onRefresh: { await reload(force: true) }) {
                if !isAuthenticated {
                    BentoEmptyState(
                        symbol: "person.2",
                        title: "请先登录 IGNG 账户",
                        message: "登录后可查看关注的作者与作品更新动态。",
                        actionTitle: "立即登录"
                    ) {
                        Task { await context.session.signIn() }
                    }
                } else if loading && authors.isEmpty {
                    BentoLoadingView("正在读取关注列表…")
                } else if let errorMessage, authors.isEmpty {
                    BentoErrorState(message: errorMessage) {
                        Task { await reload(force: true) }
                    }
                } else if authors.isEmpty {
                    BentoEmptyState(
                        symbol: "person.badge.plus",
                        title: "还没有关注的作者",
                        message: "在作品详情页点击作者名进入主页即可关注。"
                    )
                } else {
                    ForEach(authors) { author in
                        BentoCard {
                            HStack(spacing: BentoSpacing.gap) {
                                NavigationLink(value: InkRoute.author(author.id)) {
                                    HStack(spacing: BentoSpacing.gap) {
                                        BentoAsyncImage(
                                            url: context.endpoints.resolveMediaURL(author.avatarURL),
                                            fallbackSymbol: "person.fill"
                                        )
                                        .frame(width: 44, height: 44)
                                        .clipShape(Circle())

                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(author.displayName).bentoType(.cardTitle).lineLimit(1)
                                            Text("@\(author.username) · \(author.worksCount) 部公开作品")
                                                .bentoType(.caption)
                                                .foregroundStyle(palette.textSecondary.color)
                                                .lineLimit(1)
                                        }
                                    }
                                }
                                .buttonStyle(.plain)

                                Spacer()

                                Button(busyIDs.contains(author.id) ? "处理中…" : "取消关注") {
                                    Task { await unfollow(author) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                                .disabled(busyIDs.contains(author.id))
                            }

                            if let latest = author.latestWork {
                                NavigationLink(value: InkRoute.workDetail(latest.id)) {
                                    HStack {
                                        Text("最新：\(latest.title)")
                                            .bentoType(.caption)
                                            .lineLimit(1)
                                        Spacer()
                                        Text(InkFormatters.relativeTime(latest.updatedAt))
                                            .bentoType(.meta)
                                            .foregroundStyle(palette.textMuted.color)
                                    }
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 7)
                                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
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
    }

    private func reload(force: Bool) async {
        guard isAuthenticated else {
            loading = false
            return
        }
        loading = authors.isEmpty
        errorMessage = nil
        do {
            authors = try await context.discoverRepository.listFollowingAuthors(force: force).authors
        } catch {
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func unfollow(_ author: InkFollowingAuthorItemDTO) async {
        busyIDs.insert(author.id)
        do {
            _ = try await context.discoverRepository.toggleFollowAuthor(authorID: author.id, follow: false)
            authors.removeAll { $0.id == author.id }
            nav.showToast("已取消关注 \(author.displayName)", kind: .success)
        } catch {
            nav.showToast(InkErrorMapper.describe(error), kind: .error)
        }
        busyIDs.remove(author.id)
    }
}

// MARK: - Moderation & Appeals Screen

struct InkAppealsView: View {
    private enum AppealsTab: String, CaseIterable {
        case comments = "评论记录"
        case ratings = "评分记录"
    }

    private struct AppealSheetTarget: Identifiable {
        var id: String { "\(targetType)_\(item.id)" }
        let targetType: String
        let item: InkModeratedItemDTO
    }

    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var tab: AppealsTab = .comments
    @State private var moderation: InkMyModerationDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    @State private var appealTarget: AppealSheetTarget?
    @State private var selectedGrounds: Set<String> = []
    @State private var appealReason = ""
    @State private var submitting = false

    private var isAuthenticated: Bool {
        context.session.isSignedIn && !context.session.authStatus.requiresReauth
    }

    var body: some View {
        let items = tab == .comments ? (moderation?.comments ?? []) : (moderation?.ratings ?? [])

        VStack(spacing: 0) {
            InkSubpageHeader("我的申诉与审核记录")

            if isAuthenticated {
                Picker("审核分类", selection: $tab) {
                    Text("评论记录 (\(moderation?.comments.count ?? 0))").tag(AppealsTab.comments)
                    Text("评分记录 (\(moderation?.ratings.count ?? 0))").tag(AppealsTab.ratings)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.top, 10)
            }

            BentoListPage("", onRefresh: { await reload(force: true) }) {
                if !isAuthenticated {
                    BentoEmptyState(
                        symbol: "checkmark.shield",
                        title: "请先登录 IGNG 账户",
                        message: "登录后可查看你的评论与评分审核状态并提交申诉。",
                        actionTitle: "立即登录"
                    ) {
                        Task { await context.session.signIn() }
                    }
                } else if loading && moderation == nil {
                    BentoLoadingView("正在加载审核记录…")
                } else if let errorMessage, moderation == nil {
                    BentoErrorState(message: errorMessage) {
                        Task { await reload(force: true) }
                    }
                } else if items.isEmpty {
                    BentoEmptyState(
                        symbol: "checkmark.seal",
                        title: "暂无异常审核记录",
                        message: "你的\(tab.rawValue)目前均处于正常状态。"
                    )
                } else {
                    ForEach(items) { item in
                        BentoCard {
                            HStack {
                                if item.workID > 0 {
                                    NavigationLink(value: InkRoute.workDetail(item.workID)) {
                                        Text(item.workTitle.nilIfBlank ?? "作品 #\(item.workID)")
                                            .bentoType(.cardTitle)
                                            .foregroundStyle(palette.accent.color)
                                            .lineLimit(1)
                                    }
                                    .buttonStyle(.plain)
                                } else {
                                    Text(item.workTitle.nilIfBlank ?? "作品")
                                        .bentoType(.cardTitle)
                                }
                                Spacer()
                                InkBadge(
                                    text: statusLabel(item.status),
                                    tone: item.status == "PENDING" ? .warning : .danger
                                )
                            }

                            if let text = item.text.nilIfBlank {
                                Text(text)
                                    .bentoType(.body)
                                    .lineLimit(4)
                            }

                            let detailReason = [
                                item.clause?.nilIfBlank.map { "条款：\($0)" },
                                item.reason?.nilIfBlank.map { "说明：\($0)" }
                            ].compactMap { $0 }.joined(separator: " · ")
                            if !detailReason.isEmpty {
                                Text(detailReason)
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.danger.color)
                            }

                            if let latestAppeal = item.appeals.first {
                                let decisionPart = latestAppeal.decisionReason?.nilIfBlank.map { " · 复核意见：\($0)" } ?? ""
                                Text("申诉状态：\(latestAppeal.status)\(decisionPart)")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                                    .padding(8)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
                            }

                            if item.canAppeal {
                                Button("发起申诉") {
                                    selectedGrounds.removeAll()
                                    appealReason = ""
                                    appealTarget = AppealSheetTarget(
                                        targetType: tab == .comments ? "COMMENT" : "RATING",
                                        item: item
                                    )
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reload(force: false) }
        .sheet(item: $appealTarget) { target in
            let grounds = context.bootstrap?.appealGrounds ?? []
            NavigationStack {
                ScrollView {
                    VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                        if !grounds.isEmpty {
                            Text("选择申诉依据（可多选）").bentoType(.sectionTitle)
                            let cols = [GridItem(.adaptive(minimum: 110), spacing: 8)]
                            LazyVGrid(columns: cols, alignment: .leading, spacing: 8) {
                                ForEach(grounds) { g in
                                    let selected = selectedGrounds.contains(g.code)
                                    Button {
                                        if selected { selectedGrounds.remove(g.code) } else { selectedGrounds.insert(g.code) }
                                    } label: {
                                        Text(g.label.nilIfBlank ?? g.code)
                                            .bentoType(.caption)
                                            .foregroundStyle((selected ? palette.onAccent : palette.textSecondary).color)
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 6)
                                            .frame(maxWidth: .infinity)
                                            .background(
                                                (selected ? palette.accent : palette.tile).color,
                                                in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous)
                                            )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }

                        Text("补充申诉说明").bentoType(.sectionTitle)
                        TextField("请简述复核理由…", text: $appealReason, axis: .vertical)
                            .lineLimit(3...6)
                            .padding(12)
                            .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                        Button(submitting ? "正在提交…" : "提交申诉") {
                            Task {
                                submitting = true
                                do {
                                    _ = try await context.workRepository.submitAppeal(
                                        InkCreateAppealRequest(
                                            targetType: target.targetType,
                                            targetID: target.item.id,
                                            grounds: Array(selectedGrounds),
                                            reason: appealReason.trimmingCharacters(in: .whitespacesAndNewlines)
                                        )
                                    )
                                    appealTarget = nil
                                    await reload(force: true)
                                    nav.showToast("申诉已提交，请留意审核状态更新", kind: .success)
                                } catch {
                                    nav.showToast(InkErrorMapper.describe(error), kind: .error)
                                }
                                submitting = false
                            }
                        }
                        .buttonStyle(BentoButtonStyle())
                        .disabled(submitting || appealReason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                    .padding(BentoSpacing.inset)
                }
                .background(palette.canvas.color)
                .navigationTitle("提交复核申诉")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("取消") { appealTarget = nil }
                    }
                }
            }
        }
    }

    private func statusLabel(_ status: String) -> String {
        switch status {
        case "REJECTED": return "未通过"
        case "PENDING": return "审核中"
        case "HIDDEN": return "已隐藏"
        default: return status
        }
    }

    private func reload(force: Bool) async {
        guard isAuthenticated else {
            loading = false
            return
        }
        loading = moderation == nil
        errorMessage = nil
        do {
            moderation = try await context.workRepository.getMyModeration(force: force)
        } catch {
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }
}

// MARK: - App Settings & Login Devices Screens

struct InkAppSettingsView: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var showReaderSettings = false
    @State private var swrDiskBytes: Int64 = 0

    var body: some View {
        let prefs = context.localStore.preferences
        let offlineCount = context.downloadManager.catalog.count
        let offlineBytes = context.downloadManager.catalog.values.reduce(Int64(0)) { $0 + $1.totalBytes }

        VStack(spacing: 0) {
            InkSubpageHeader("设置")

            // Keep the small settings form mounted as its profile editor scrolls into view.
            BentoPage("") {
                BentoSessionCard()
                BentoAppearanceCard()
                BentoCard {
                    Text("默认阅读偏好").bentoType(.cardTitle)
                    Text("\(prefs.readerThemeID.label) · \(Int(prefs.fontSizePt.rounded()))pt · \(prefs.novelFlipMode.label) / \(prefs.comicReadMode.label)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                    Button("调整默认阅读器排版与交互") {
                        showReaderSettings = true
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())
                }

                BentoCard {
                    Text("离线下载与存储").bentoType(.cardTitle)
                    Toggle(
                        "仅在 Wi-Fi 下自动下载",
                        isOn: Binding(
                            get: { prefs.downloadWifiOnly },
                            set: { v in
                                context.localStore.updatePreferences { $0.downloadWifiOnly = v }
                                context.downloadManager.networkPolicyChanged()
                            }
                        )
                    )
                    Text("开启后在移动网络点击下载时会弹窗提示，避免误耗流量。")
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)

                    BentoDivider()

                    NavigationLink(value: InkRoute.downloads) {
                        HStack {
                            Text("管理本机离线作品").bentoType(.bodyMedium)
                            Spacer()
                            Text(offlineCount > 0 ? "\(offlineCount) 本 · \(InkFormatters.formatStorageSize(offlineBytes))" : "暂无")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                            Image(systemName: "chevron.right")
                                .font(.caption)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    BentoDivider()

                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("临时接口与封面缓存").bentoType(.bodyMedium)
                            Text("占用 \(InkFormatters.formatStorageSize(swrDiskBytes))（不含离线下载作品）")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        Spacer()
                        Button("清理缓存") {
                            Task {
                                await context.session.swrCache.clearAll()
                                swrDiskBytes = await context.session.swrCache.diskSizeBytes()
                                nav.showToast("已清理临时缓存", kind: .success)
                            }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    }
                }

                if context.session.isSignedIn, !context.session.authStatus.requiresReauth {
                    BentoProfileEditor()
                        .onChange(of: context.session.activeAccount?.username) { _, _ in
                            Task { await context.refreshBootstrap(force: true) }
                        }
                        .onChange(of: context.session.activeAccount?.avatarURL) { _, _ in
                            Task { await context.refreshBootstrap(force: true) }
                        }
                    BentoCard {
                        NavigationLink(value: InkRoute.loginDevices) {
                            HStack {
                                Label("登录设备管理", systemImage: "iphone.gen3")
                                    .bentoType(.bodyMedium)
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task {
            swrDiskBytes = await context.session.swrCache.diskSizeBytes()
        }
        .sheet(isPresented: $showReaderSettings) {
            InkReaderSettingsSheet(
                localStore: context.localStore,
                isGallery: nil,
                onDismiss: { showReaderSettings = false }
            )
        }
    }
}

// MARK: - Creator Studio

struct InkCreatorView: View {
    private enum StudioPanel: String {
        case home = "创作中心"
        case book = "作品目录"
        case edit = "章节编辑"
        case profile = "作品资料"
        case essays = "作者随笔"
        case submit = "发布与送审"
        case reviews = "审核记录"
        case access = "读者权限"
        case analytics = "创作数据"
        case importBook = "导入作品"
        case exportBook = "导出作品"
        case queue = "上传队列"
    }

    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator
    @Environment(\.dismiss) private var dismiss

    @State private var panel: StudioPanel = .home
    @State private var busy = false
    @State private var noticeMessage: String?
    @State private var isOfflineCopy = false

    // Home list state
    @State private var works: [InkJSONObject] = []
    @State private var nextCursor = ""
    @State private var searchQuery = ""
    @State private var statusFilter = "ALL"
    @State private var showCreateWorkSheet = false
    @State private var createLimited = false
    @State private var illustrationOptions = InkImageOptions()
    @State private var coverOptions = InkImageOptions()
    @State private var submissionOptions = InkSubmissionOptions(limited: false)
    @State private var lastReceipt: InkJSONObject = [:]
    @State private var accessInfo: InkJSONObject = [:]
    @State private var accessLimited = false
    @State private var selectedPrivateImages = Set<String>()
    @State private var confirmImages = false
    @State private var createTitle = ""
    @State private var createType = "MANUSCRIPT"
    @State private var createReqID = UUID().uuidString

    // Active book draft state
    @State private var book: InkJSONObject = [:]
    @State private var currentFolderID = ""
    @State private var showSupplementalSpace = false
    @State private var showNewNodeAlert = false
    @State private var newNodeKind = "CHAPTER"
    @State private var newNodeName = ""
    @State private var managingNode: InkManagedNode?
    @State private var directorySearch = ""
    @State private var comicUploadPhotos: [PhotosPickerItem] = []

    // Node editor state
    @State private var acknowledgedDraft: InkNodeDraft?
    @State private var editingNodeID = ""
    @State private var editingNodeBaseVersion = 1
    @State private var editingNode: InkJSONObject = [:]
    @State private var remoteConflictNode: InkJSONObject?
    @State private var inlineImagePhoto: PhotosPickerItem?

    // Metadata profile state
    @State private var metaDraft: InkJSONObject = [:]
    @State private var metaTagsString = ""
    @State private var coverUploadPhoto: PhotosPickerItem?

    // Essays state
    @State private var creatorEssays: [InkJSONObject] = []
    @State private var essayDraft: InkJSONObject?

    // Submit state
    @State private var submitVisibility = "PRIVATE"
    @State private var dirtyNodes: Set<String> = []
    @State private var submissionReady = false
    @State private var confirmSubmission = false
    @State private var submitIncludeMetadata = true
    @State private var submitReviewOnly = false
    @State private var submitNodeIDs: Set<String> = []
    @State private var submitEssayIDs: Set<Int> = []
    @State private var submitAcceptedRights = false

    // Reviews, Access & Analytics state
    @State private var reviewTab = "processing"
    @State private var reviewCards: [InkJSONObject] = []
    @State private var reviewCursor = ""
    @State private var reviewSelection: ReviewSelection?
    private struct ReviewSelection: Identifiable { let id: String }
    @State private var confirmUnpublish = false
    @State private var viewers: [InkJSONObject] = []
    @State private var invites: [InkJSONObject] = []
    @State private var links: [InkJSONObject] = []
    @State private var analyticsRange = "30d"
    @State private var analyticsData: InkJSONObject = [:]
    @State private var visibilityAccepted = false
    @State private var downloadConsent = false
    @State private var accessVisibility = "PRIVATE"
    @State private var accessInviteNames = ""
    @State private var accessInviteURL = ""
    @State private var accessAllowDownload = false

    private var ownerID: Int64? {
        context.isCurrentAccount ? context.activeUserID : nil
    }

    private var activeWorkID: Int {
        book.num("id")
    }

    var body: some View {
        VStack(spacing: 0) {
            studioTopBar

            if busy {
                ProgressView()
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 4)
            }
            if let noticeMessage, !noticeMessage.isEmpty {
                BentoErrorBanner(message: noticeMessage, onDismiss: { self.noticeMessage = nil })
                    .padding(.horizontal, BentoSpacing.inset)
                    .padding(.top, 6)
            }

            if ownerID == nil {
                BentoPage("") {
                    BentoEmptyState(
                        symbol: "square.and.pencil",
                        title: "登录后使用 Ink 创作中心",
                        message: "创建私密书稿、编辑小说与漫画章节、管理角色设定与提交审核发布。",
                        actionTitle: "登录 IGNG 账号"
                    ) {
                        Task { await context.session.signIn() }
                    }
                }
            } else {
                switch panel {
                case .home:
                    studioWorksHomeView
                case .book:
                    studioDirectoryView
                case .edit:
                    studioNodeEditorView
                case .profile:
                    studioMetadataView
                case .essays:
                    studioEssaysView
                case .submit:
                    studioSubmitView
                case .reviews:
                    studioReviewsView
                case .access:
                    studioAccessView
                case .analytics:
                    studioAnalyticsView
                case .queue:
                    if let queue = context.uploadQueue {
                        InkComicQueueView(queue: queue) { job in
                            Task {
                                await openWorkDraft(workID: job.work, targetPanel: .book)
                                guard panel == .book, activeWorkID == job.work else { return }
                                showSupplementalSpace = false
                                currentFolderID = book.rows("nodes").contains { $0.str("id") == job.folder } ? job.folder : ""
                            }
                        }
                        .disabled(busy)
                    }
                case .importBook, .exportBook:
                    if let owner = ownerID {
                        InkCreatorTransferView(
                            context: context, owner: owner,
                            workID: panel == .exportBook ? activeWorkID : nil,
                            open: { id in Task { await openWorkDraft(workID: id, targetPanel: .book) } },
                            busy: $busy
                        )
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task(id: ownerID) {
            if ownerID != nil {
                await loadWorksHome(loadMore: false)
            }
        }
    }

    @ViewBuilder
    private var studioTopBar: some View {
        let titleText: String = {
            if panel == .book {
                return book.sub("metadata").str("title").nilIfBlank ?? "未命名作品"
            }
            return panel.rawValue
        }()
        InkSubpageHeader(
            titleText,
            subtitle: isOfflineCopy ? "离线草稿副本" : nil,
            onBack: { if !busy { handleStudioBack() } }
        ) {
            switch panel {
            case .edit:
                Button("同步") { Task { await saveEditingNodeToCloud() } }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(busy || remoteConflictNode != nil)
            case .book:
                Button("发布") { prepareSubmitPanel() }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(busy || isOfflineCopy)
            case .home:
                if ownerID != nil {
                    Button("刷新") { Task { await loadWorksHome(loadMore: false) } }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        .disabled(busy)
                }
            default:
                EmptyView()
            }
        }
    }

    private func handleStudioBack() {
        switch panel {
        case .home:
            dismiss()
        case .importBook:
            panel = .home
        case .queue:
            if activeWorkID == 0 { panel = .home }
            else { Task { await openWorkDraft(workID: activeWorkID, targetPanel: .book) } }
        case .edit:
            Task {
                guard !busy, let current = draftSnapshot else { return }
                busy = true
                defer { busy = false }
                do {
                    try await persistLocalNodeBackup(current, acknowledged: acknowledgedDraft)
                } catch {
                    noticeMessage = "本机草稿保存失败，仍可继续编辑。\(error.localizedDescription)"
                    return
                }
                guard current == draftSnapshot else { return }
                panel = .book
                if activeWorkID > 0 {
                    await openWorkDraft(workID: activeWorkID, targetPanel: .book)
                }
            }
        case .book:
            if !currentFolderID.isEmpty {
                currentFolderID = ""
            } else {
                book = [:]
                showSupplementalSpace = false
                directorySearch = ""
                panel = .home
                Task { await loadWorksHome(loadMore: false) }
            }
        default:
            panel = .book
        }
    }

    // MARK: 1. Works Home Panel

    private var studioWorksHomeView: some View {
        let statuses: [(String, String)] = [
            ("ALL", "全部"),
            ("DRAFT", "草稿"),
            ("PENDING", "审核中"),
            ("REJECTED", "需处理"),
            ("PUBLISHED", "已发布"),
            ("HIDDEN", "已隐藏")
        ]

        return BentoListPage("", onRefresh: { await loadWorksHome(loadMore: false) }) {
            HStack {
                Button("新建作品") {
                    createTitle = ""
                    createLimited = false
                    createType = "MANUSCRIPT"
                    createReqID = UUID().uuidString
                    showCreateWorkSheet = true
                }
                .buttonStyle(BentoButtonStyle(compact: true))
                .disabled(busy)
                Button("上传队列") { panel = .queue }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    .disabled(busy)
                Button("导入") { panel = .importBook }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    .disabled(busy)
            }
            HStack(spacing: 8) {
                TextField("搜索我的作品…", text: $searchQuery)
                    .submitLabel(.search)
                    .onSubmit { Task { await loadWorksHome(loadMore: false) } }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                Button("搜索") {
                    Task { await loadWorksHome(loadMore: false) }
                }
                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(statuses, id: \.0) { code, label in
                        let selected = statusFilter == code
                        Button {
                            statusFilter = code
                            Task { await loadWorksHome(loadMore: false) }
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
        } content: {
            if works.isEmpty && !busy {
                BentoEmptyState(
                    symbol: "book.pages",
                    title: "还没有创作作品",
                    message: "点击「新建作品」开始创建私密小说或漫画书稿。",
                    actionTitle: "新建私密作品"
                ) {
                    createTitle = ""
                    createLimited = false
                    createReqID = UUID().uuidString
                    showCreateWorkSheet = true
                }
            } else {
                ForEach(Array(works.enumerated()), id: \.offset) { _, item in
                    let wid = item.num("id")
                    let isGal = item.str("type") == "GALLERY"
                    let title = item.sub("metadata").str("title").nilIfBlank ?? "未命名作品"
                    let lastNode = item.sub("lastNode")

                    BentoCard {
                        Button {
                            Task { await openWorkDraft(workID: wid, targetPanel: .book) }
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 4) {
                                    HStack(spacing: 6) {
                                        Text(title).bentoType(.cardTitle).lineLimit(1)
                                        if item.flag("hasPendingReview") {
                                            InkBadge(text: "审核中", tone: .warning)
                                        }
                                    }
                                    let unit = isGal ? "话" : "章"
                                    Text("\(isGal ? "漫画 / 画集" : "小说") · \(item.num("leafCount")) \(unit)")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .foregroundStyle(palette.textMuted.color)
                            }
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        if let lastID = lastNode.str("id").nilIfBlank {
                            Button("继续编辑 · \(String((lastNode.str("name").nilIfBlank ?? "章节").prefix(16)))") {
                                Task {
                                    await openWorkDraft(workID: wid, targetPanel: .book)
                                    guard activeWorkID == wid, panel == .book else { return }
                                    if isGal {
                                        currentFolderID = lastID
                                    } else {
                                        await openNodeEditor(nodeID: lastID)
                                    }
                                }
                            }
                            .bentoType(.caption)
                            .foregroundStyle(palette.accent.color)
                        }
                    }
                }

                if !nextCursor.isEmpty {
                    Button("加载更多") {
                        Task { await loadWorksHome(loadMore: true) }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())
                    .disabled(busy)
                }
            }
        }
        .sheet(isPresented: $showCreateWorkSheet) {
            NavigationStack {
                BentoPage("新建私密作品") {
                    BentoCard {
                        Picker("作品类型", selection: $createType) {
                            Text("小说").tag("MANUSCRIPT")
                            Text("漫画").tag("COMIC")
                            Text("画集").tag("COLLECTION")
                        }
                        .pickerStyle(.segmented)

                        InkWorkRestriction(limited: $createLimited)
                            .onChange(of: createLimited) { _, _ in createReqID = UUID().uuidString }
                        TextField("输入作品名称…", text: $createTitle)
                            .onChange(of: createTitle) { _, _ in createReqID = UUID().uuidString }
                            .padding(10)
                            .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    }

                    Button(busy ? "正在创建…" : "创建私密书稿") {
                        Task { await createNewWork() }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(busy || createTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("取消") { showCreateWorkSheet = false }
                    }
                }
            }
            .presentationDetents([.medium])
        }
    }

    // MARK: 2. Book Directory & Supplemental Panel

    private var studioDirectoryView: some View {
        let isGal = book.str("type") == "GALLERY"
        let allNodes = book.rows("nodes")
        let entries: [InkJSONObject] = {
            if showSupplementalSpace {
                return allNodes.filter { $0.str("space") == "SUPPLEMENTAL" }
                    .sorted { $0.num("order") < $1.num("order") }
            }
            return allNodes.filter {
                $0.str("space") != "SUPPLEMENTAL" && $0.str("parentId") == currentFolderID
            }
            .sorted { $0.num("order") < $1.num("order") }
        }()
        let parentFolder = allNodes.first { $0.str("id") == currentFolderID }

        let workID = activeWorkID
        return BentoListPage("", onRefresh: {
            if workID > 0 {
                await openWorkDraft(workID: workID, targetPanel: .book)
            }
        }) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    studioChip("目录", selected: !showSupplementalSpace) {
                        showSupplementalSpace = false
                        currentFolderID = ""
                    }
                    studioChip("角色与设定", selected: showSupplementalSpace) {
                        showSupplementalSpace = true
                        currentFolderID = ""
                    }
                    studioChip("作品资料", selected: false) { prepareMetadataPanel() }
                    studioChip("作者随笔", selected: false) { prepareEssaysPanel() }
                    studioChip("审核记录", selected: false) {
                        panel = .reviews
                        Task { await loadCreatorReviews() }
                    }
                    studioChip("读者权限", selected: false) {
                        accessInviteNames = ""
                        accessInviteURL = ""
                        visibilityAccepted = false
                        downloadConsent = false
                        accessVisibility = book.str("visibility").nilIfBlank ?? "PRIVATE"
                        accessLimited = book.flag("authorLimited")
                        selectedPrivateImages = []
                        accessInfo = [:]
                        accessAllowDownload = book.sub("download").flag("allowedForReaders")
                        panel = .access
                    }
                    studioChip("上传队列", selected: false) { panel = .queue }
                    studioChip("导出作品", selected: false) { panel = .exportBook }
                    studioChip("创作数据", selected: false) {
                        panel = .analytics
                        Task { await loadCreatorAnalytics() }
                    }
                }
            }

            HStack(spacing: 8) {
                if showSupplementalSpace {
                    Button("新建角色") {
                        newNodeKind = "CHARACTER"
                        newNodeName = ""
                        showNewNodeAlert = true
                    }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(busy || isOfflineCopy)

                    Button("新建设定") {
                        newNodeKind = "LORE"
                        newNodeName = ""
                        showNewNodeAlert = true
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    .disabled(busy || isOfflineCopy)
                } else {
                    if parentFolder != nil {
                        Button("‹ 返回上层") { currentFolderID = "" }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    }
                    if !isGal {
                        Button("新建章节") {
                            newNodeKind = "CHAPTER"
                            newNodeName = ""
                            showNewNodeAlert = true
                        }
                        .buttonStyle(BentoButtonStyle(compact: true))
                        .disabled(busy || isOfflineCopy)
                    }
                    if parentFolder == nil {
                        Button(isGal ? "新建一话" : "新建分卷") {
                            newNodeKind = "FOLDER"
                            newNodeName = ""
                            showNewNodeAlert = true
                        }
                        .buttonStyle(isGal ? AnyButtonStyle(BentoButtonStyle(compact: true)) : AnyButtonStyle(BentoSecondaryButtonStyle(compact: true)))
                        .disabled(busy || isOfflineCopy)
                    }
                    if isGal && parentFolder != nil {
                        PhotosPicker(selection: $comicUploadPhotos, maxSelectionCount: 20, selectionBehavior: .ordered, matching: .images) { [palette] in
                            Text("添加画页")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(palette.onAccent.color)
                                .padding(.horizontal, 14)
                                .padding(.vertical, 10)
                                .background(palette.accent.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                        }
                        .buttonStyle(.plain)
                        .disabled(busy || isOfflineCopy)
                    }
                }
                Spacer()
            }
        } content: {
            if let parentFolder {
                Text("\(parentFolder.str("name")) · \(entries.count) \(isGal ? "页" : "章")")
                    .bentoType(.sectionTitle)
            }

            if entries.count > 8 || !directorySearch.isEmpty {
                TextField("在当前目录查找", text: $directorySearch)
                    .textFieldStyle(.roundedBorder)
            }
            if entries.isEmpty {
                BentoEmptyState(
                    symbol: "folder",
                    title: "当前目录为空",
                    message: isGal && parentFolder != nil ? "点击「添加画页」按顺序添加本话图片。" : "点击上方按钮新建章节或分卷。"
                )
            } else {
                ForEach(entries.enumerated().filter {
                    directorySearch.isEmpty || $0.element.str("name").localizedCaseInsensitiveContains(directorySearch)
                }, id: \.offset) { idx, row in
                    let kind = row.str("kind")
                    let rowID = row.str("id")
                    BentoCard {
                        HStack {
                            Button {
                                if kind == "FOLDER" {
                                    currentFolderID = rowID
                                } else if kind == "IMAGE" {
                                    managingNode = InkManagedNode(id: rowID, book: book, siblings: entries)
                                } else {
                                    Task { await openNodeEditor(nodeID: rowID) }
                                }
                            } label: {
                                if kind == "IMAGE" {
                                    InkCreatorArtwork(context: context, workID: workID, mediaID: row.str("mediaId"))
                                        .frame(width: 72, height: 72)
                                }
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(row.str("name").nilIfBlank ?? "未命名")
                                        .bentoType(.cardTitle)
                                    let sub: String = {
                                        switch kind {
                                        case "FOLDER":
                                            let childCount = allNodes.filter { $0.str("parentId") == rowID }.count
                                            return isGal ? "漫画话 · \(childCount) 页" : "分卷 · \(childCount) 章"
                                        case "CHARACTER": return "角色档案"
                                        case "LORE": return "世界观设定"
                                        case "IMAGE": return "第 \(idx + 1) 页"
                                        default: return "\(row.num("chars")) 字"
                                        }
                                    }()
                                    Text(sub)
                                        .bentoType(.meta)
                                        .foregroundStyle(palette.textMuted.color)
                                }
                            }
                            .buttonStyle(.plain)

                            Spacer()

                            Button {
                                managingNode = InkManagedNode(id: rowID, book: book, siblings: entries)
                            } label: {
                                Text("更多")
                                    .frame(minWidth: 44, minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            .accessibilityLabel("管理" + row.str("name"))
                            .bentoType(.caption)
                            .foregroundStyle(palette.accent.color)
                        }
                    }
                }
            }
        }
        .alert("新建内容", isPresented: $showNewNodeAlert) {
            TextField("输入标题…", text: $newNodeName)
            Button("创建") {
                Task { await createDirectoryNode(kind: newNodeKind, name: newNodeName, currentEntries: entries) }
            }
            Button("取消", role: .cancel) {}
        }
        .disabled(busy)
        .onChange(of: currentFolderID) { _, _ in directorySearch = "" }
        .onChange(of: showSupplementalSpace) { _, _ in directorySearch = "" }
        .sheet(item: $managingNode) { node in
            InkNodeManagementSheet(context: context, node: node, readOnly: isOfflineCopy) { action in
                managingNode = nil
                guard !busy, !isOfflineCopy, node.workID == activeWorkID,
                      node.version == book.num("version") else {
                    noticeMessage = "目录已变化，请刷新后重试。"
                    return
                }
                Task {
                    switch action {
                    case .save(let changes):
                        if !changes.isEmpty { await saveDirectoryChanges(changes: changes) }
                    case .edit:
                        await openNodeEditor(nodeID: node.id)
                    case .delete:
                        if node.canDelete { await saveDirectoryChanges(deletedIDs: [node.id]) }
                    case .restore(let revision, let base):
                        await restoreNodeRevision(nodeID: node.id, revisionID: revision, currentVersion: base)
                    }
                }
            }
        }
        .sheet(isPresented: Binding(
            get: { !comicUploadPhotos.isEmpty }, set: { if !$0 { comicUploadPhotos = [] } }
        )) {
            if let queue = context.uploadQueue, let parentFolder {
                InkComicOrderSheet(
                    queue: queue, work: workID, folder: currentFolderID,
                    title: book.sub("metadata").str("title") + " · " + parentFolder.str("name"),
                    submitted: { comicUploadPhotos = []; panel = .queue },
                    items: $comicUploadPhotos
                )
            }
        }
    }

    // MARK: 3. Chapter & Supplemental Node Editor Panel

    private var studioNodeEditorView: some View {
        let kind = editingNode.str("kind")
        let blocks = editingNode.rows("blocks")
        let charCount = blocks.reduce(0) { acc, blk in
            acc + blk.rows("runs").reduce(0) { $0 + $1.str("text").count }
        }

        return BentoListPage("") {
            if let remote = remoteConflictNode {
                BentoCard {
                    Text("另一设备更新了这份草稿").bentoType(.cardTitle)
                    Text("云端版本 v\(remote.num("version")) 与本机草稿不一致，请选择要采用的版本。")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                    HStack(spacing: 10) {
                        Button("采用云端版本") {
                            editingNode = remote.sub("node")
                            editingNodeBaseVersion = max(1, remote.num("version"))
                            acknowledgedDraft = draftSnapshot
                            remoteConflictNode = nil
                        }
                        .buttonStyle(BentoSecondaryButtonStyle())

                        Button("保留本机并覆盖") {
                            editingNodeBaseVersion = max(1, remote.num("version"))
                            remoteConflictNode = nil
                            Task { await saveEditingNodeToCloud() }
                        }
                        .buttonStyle(BentoButtonStyle())
                    }
                }
            }

            BentoCard {
                TextField(
                    kind == "CHARACTER" ? "角色名称" : (kind == "LORE" ? "设定词条名称" : "章节标题"),
                    text: Binding(
                        get: { editingNode.str("name") },
                        set: { v in editingNode = editingNode.changing(["name": .string(v)]) }
                    )
                )
                .bentoType(.sectionTitle)

                if kind == "CHAPTER" || kind == "FOLDER" {
                    let pub = editingNode.sub("publication")
                    HStack(spacing: 8) {
                        TextField(
                            "编号（如 第 1 章）",
                            text: Binding(
                                get: { pub.str("number") },
                                set: { v in
                                    editingNode = editingNode.changing([
                                        "publication": .object(pub.changing(["number": .string(v)]))
                                    ])
                                }
                            )
                        )
                        .padding(8)
                        .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))

                        Picker(
                            "类型",
                            selection: Binding(
                                get: { pub.str("category").nilIfBlank ?? "MAIN" },
                                set: { v in
                                    editingNode = editingNode.changing([
                                        "publication": .object(pub.changing(["category": .string(v)]))
                                    ])
                                }
                            )
                        ) {
                            Text("正文").tag("MAIN")
                            Text("番外").tag("EXTRA")
                            Text("公告").tag("ANNOUNCEMENT")
                        }
                        .pickerStyle(.menu)
                    }
                }
            }

            if kind == "CHAPTER" {
                HStack(spacing: 8) {
                    Text("\(charCount) 字")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                    Spacer()
                    Button("+ 段落") {
                        appendEditorBlock(makeParagraphBlock())
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                    Button("+ 分隔线") {
                        appendEditorBlock(["id": .string(UUID().uuidString), "type": .string("divider")])
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                    PhotosPicker(selection: $inlineImagePhoto, matching: .images) { [palette] in
                        Text("+ 插图")
                            .font(.caption.weight(.medium))
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .disabled(busy)
                }
            }
        } content: {
            if kind == "CHAPTER" {
                DisclosureGroup("新插图的可见范围") {
                    InkImageOptionsForm(options: $illustrationOptions)
                }
                ForEach(Array(blocks.enumerated()), id: \.offset) { idx, blk in
                    let bType = blk.str("type")
                    BentoCard {
                        if bType == "divider" {
                            HStack {
                                Text("—— 分隔线 ——")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textMuted.color)
                                Spacer()
                                Button("移除") { removeEditorBlock(at: idx) }
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.danger.color)
                            }
                        } else if bType == "image" {
                            HStack {
                                Label("插图 (\(String(blk.str("mediaId").prefix(8))))", systemImage: "photo")
                                    .bentoType(.bodyMedium)
                                Spacer()
                                Button("移除") { removeEditorBlock(at: idx) }
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.danger.color)
                            }
                            TextField(
                                "图注（可选）",
                                text: Binding(
                                    get: { blk.str("caption") },
                                    set: { v in updateEditorBlock(at: idx, block: blk.changing(["caption": .string(v)])) }
                                )
                            )
                            .bentoType(.caption)
                        } else {
                            let textVal = blk.rows("runs").map { $0.str("text") }.joined()
                            let supportsEditing = InkNodeDraft.supportsEditing(blk)
                            let curStyle = blk.str("style").nilIfBlank ?? "paragraph"
                            HStack {
                                Picker(
                                    "段落样式",
                                    selection: Binding(
                                        get: { curStyle },
                                        set: { st in
                                            updateEditorBlock(
                                                at: idx,
                                                block: blk.changing(["style": .string(st), "level": .int(2)])
                                            )
                                        }
                                    )
                                ) {
                                    Text("正文").tag("paragraph")
                                    Text("小标题").tag("heading")
                                    Text("引用").tag("quote")
                                }
                                .pickerStyle(.segmented)
                                .disabled(!supportsEditing)

                                if blocks.count > 1 {
                                    Button {
                                        removeEditorBlock(at: idx)
                                    } label: {
                                        Image(systemName: "trash")
                                            .font(.caption)
                                            .foregroundStyle(palette.textMuted.color)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }

                            TextField(
                                "从这里开始写作…",
                                text: Binding(
                                    get: { textVal },
                                    set: { nextText in
                                        updateEditorBlock(
                                            at: idx,
                                            block: blk.changing([
                                                "runs": .array(InkNodeDraft.editing(blk.rows("runs"), text: nextText).map(InkJSONValue.object))
                                            ])
                                        )
                                    }
                                ),
                                axis: .vertical
                            )
                            .lineLimit(3...24)
                            .disabled(!supportsEditing)
                            .bentoType(.body)
                            if !supportsEditing {
                                Text("此段包含暂不支持的格式，仅可阅读。").bentoType(.caption)
                            }
                        }
                    }
                }

                BentoCard(soft: true) {
                    Text("作者的话（可选）").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    TextField(
                        "写给本章读者的话…",
                        text: Binding(
                            get: { editingNode.str("authorNote") },
                            set: { v in editingNode = editingNode.changing(["authorNote": .string(v)]) }
                        ),
                        axis: .vertical
                    )
                    .lineLimit(2...6)
                }
            } else if kind == "FOLDER" {
                BentoCard {
                    TextField("作者的话", text: Binding(
                        get: { editingNode.str("authorNote") },
                        set: { editingNode["authorNote"] = .string($0) }
                    ), axis: .vertical)
                    .lineLimit(3...8)
                }
            } else if kind == "CHARACTER" || kind == "LORE" {
                BentoCard {
                    if kind == "CHARACTER" {
                        Picker(
                            "角色定位",
                            selection: Binding(
                                get: { editingNode.str("role").nilIfBlank ?? "MAIN" },
                                set: { v in editingNode = editingNode.changing(["role": .string(v)]) }
                            )
                        ) {
                            Text("主角").tag("MAIN")
                            Text("配角").tag("SUPPORTING")
                            Text("其他").tag("OTHER")
                        }
                        .pickerStyle(.segmented)

                        TextField(
                            "角色公开简介…",
                            text: Binding(
                                get: { editingNode.str("summary") },
                                set: { v in editingNode = editingNode.changing(["summary": .string(v)]) }
                            ),
                            axis: .vertical
                        )
                        .lineLimit(3...8)
                    } else {
                        TextField(
                            "设定分类（如 地理 / 势力）",
                            text: Binding(
                                get: { editingNode.str("category") },
                                set: { v in editingNode = editingNode.changing(["category": .string(v)]) }
                            )
                        )
                    }
                }
            }
        }
        .task(id: draftSnapshot) {
            guard let snapshot = draftSnapshot, snapshot != acknowledgedDraft else { return }
            do {
                try await Task.sleep(for: .milliseconds(180))
                guard snapshot == draftSnapshot else { return }
                try await persistLocalNodeBackup(snapshot, acknowledged: acknowledgedDraft)
                try await Task.sleep(for: .milliseconds(1620))
                guard snapshot == draftSnapshot, !busy, !isOfflineCopy, remoteConflictNode == nil else { return }
                // Editing again cancels the debounce task, never a write already in flight.
                Task { await saveEditingNodeToCloud() }
            } catch is CancellationError {
            } catch { noticeMessage = "本机草稿保存失败，请检查存储空间。" }
        }
        .task(id: inlineImagePhoto) {
            guard let item = inlineImagePhoto, !busy, let source = draftSnapshot else { return }
            busy = true
            defer {
                if inlineImagePhoto == item { inlineImagePhoto = nil }
                busy = false
            }
            guard let raw = try? await item.loadTransferable(type: Data.self),
                  let jpeg = await InkImageUploadHelper.prepareJPEG(from: raw, maxDimension: 1400) else {
                noticeMessage = "插图读取失败"
                return
            }
            guard !Task.isCancelled, let current = draftSnapshot, source.matchesEditor(current) else { return }
            do {
                let uploaded = try await context.creatorRepository.uploadImage(
                    ownerID: source.owner,
                    fileName: "illustration.jpg",
                    mimeType: "image/jpeg",
                    data: jpeg, fields: illustrationOptions.fields
                )
                guard !Task.isCancelled, let live = draftSnapshot, source.matchesEditor(live) else { return }
                let mid = try InkCreatorRepository.mediaID(uploaded)
                if !mid.isEmpty {
                    appendEditorBlock([
                        "id": .string(UUID().uuidString),
                        "type": .string("image"),
                        "mediaId": .string(mid)
                    ])
                }
            } catch {
                noticeMessage = InkErrorMapper.describe(error)
            }
        }
    }

    // MARK: 4. Work Metadata Profile Panel

    private var studioMetadataView: some View {
        return BentoListPage("") {
            BentoCard {
                Text("作品基本资料").bentoType(.cardTitle)

                if let cover = metaDraft.str("coverId").nilIfBlank {
                    InkCreatorArtwork(context: context, workID: activeWorkID, mediaID: cover)
                        .frame(maxWidth: .infinity, maxHeight: 180)
                    Button("移除封面") { metaDraft["coverId"] = .string("") }
                }
                InkImageOptionsForm(options: $coverOptions)
                HStack {
                    PhotosPicker(selection: $coverUploadPhoto, matching: .images) { [palette, metaDraft] in
                        Text(metaDraft.str("coverId").isEmpty ? "上传作品封面" : "更换封面（已设置）")
                            .font(.caption.weight(.medium))
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    Spacer()
                }

                TextField(
                    "作品名称",
                    text: Binding(
                        get: { metaDraft.str("title") },
                        set: { v in metaDraft = metaDraft.changing(["title": .string(v)]) }
                    )
                )
                .padding(10)
                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                TextField(
                    "作品简介",
                    text: Binding(
                        get: { metaDraft.str("description") },
                        set: { v in metaDraft = metaDraft.changing(["description": .string(v)]) }
                    ),
                    axis: .vertical
                )
                .lineLimit(4...8)
                .padding(10)
                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                TextField("题材标签（逗号分隔）", text: $metaTagsString)
                    .padding(10)
                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                Picker(
                    "连载状态",
                    selection: Binding(
                        get: { metaDraft.str("completion").nilIfBlank ?? "SERIAL" },
                        set: { v in metaDraft = metaDraft.changing(["completion": .string(v)]) }
                    )
                ) {
                    Text("连载中").tag("SERIAL")
                    Text("已完结").tag("COMPLETED")
                    Text("断更").tag("DISCONTINUED")
                }
                .pickerStyle(.segmented)
            }

            InkRightsEditor(metadata: $metaDraft, locked: book.flag("originLocked"))
            BentoCard {
                Text("AI 披露与许可协议").bentoType(.cardTitle)
                Picker(
                    "AI 参与程度",
                    selection: Binding(
                        get: { metaDraft.str("aiLevel").nilIfBlank ?? "LOW_OR_NONE" },
                        set: { v in metaDraft = metaDraft.changing(["aiLevel": .string(v)]) }
                    )
                ) {
                    Text("人工主导").tag("LOW_OR_NONE")
                    Text("人工构思+AI").tag("AI_WRITING")
                    Text("AI 主导").tag("AI_FULL")
                }
                .pickerStyle(.segmented)

                TextField(
                    "AI 参与事实说明（可选）",
                    text: Binding(
                        get: { metaDraft.str("aiDeclaration") },
                        set: { v in metaDraft = metaDraft.changing(["aiDeclaration": .string(v)]) }
                    ),
                    axis: .vertical
                )
                .lineLimit(2...4)

                Picker(
                    "许可协议",
                    selection: Binding(
                        get: { metaDraft.str("license").nilIfBlank ?? "RESERVED" },
                        set: { v in metaDraft = metaDraft.changing(["license": .string(v)]) }
                    )
                ) {
                    if metaDraft.str("creationOrigin") == "REPRINT" {
                        Text("CC BY").tag("BY")
                    } else {
                        Text("保留权利").tag("RESERVED")
                    }
                    Text("CC BY-NC-ND").tag("BY-NC-ND")
                    Text("CC BY-NC-SA").tag("BY-NC-SA")
                    Text("CC BY-SA").tag("BY-SA")
                }
                .pickerStyle(.menu)
                .disabled(book.flag("licenseLocked") ||
                          (metaDraft.str("creationOrigin") == "REPRINT" && metaDraft.str("reprintBasis") != "OPEN_LICENSE"))

                TextField(
                    "公开素材仓库 URL（GitHub / Gitee，可选）",
                    text: Binding(
                        get: { metaDraft.str("materialRepo") },
                        set: { v in metaDraft = metaDraft.changing(["materialRepo": .string(v)]) }
                    )
                )
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            }

            Button(busy ? "正在保存…" : "保存作品资料") {
                Task { await saveMetadataProfile() }
            }
            .buttonStyle(BentoButtonStyle())
            .disabled(busy || metaDraft.str("title").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .task(id: coverUploadPhoto) {
            guard let item = coverUploadPhoto, let uid = ownerID else { return }
            let work = activeWorkID
            busy = true
            defer {
                busy = false
                if coverUploadPhoto == item { coverUploadPhoto = nil }
            }
            guard let raw = try? await item.loadTransferable(type: Data.self),
                  let jpeg = await InkImageUploadHelper.prepareJPEG(from: raw, maxDimension: 1600) else {
                noticeMessage = "封面读取失败"
                return
            }
            guard !Task.isCancelled, uid == ownerID, work == activeWorkID else { return }
            do {
                let uploaded = try await context.creatorRepository.uploadImage(
                    ownerID: uid, fileName: "cover.jpg", mimeType: "image/jpeg", data: jpeg, fields: coverOptions.fields
                )
                guard !Task.isCancelled, uid == ownerID, work == activeWorkID else { return }
                metaDraft["coverId"] = .string(try InkCreatorRepository.mediaID(uploaded))
                nav.showToast("封面已上传，请点击保存资料", kind: .success)
            } catch { noticeMessage = InkErrorMapper.describe(error) }
        }
    }

    // MARK: 5. Author Essays Panel

    private var studioEssaysView: some View {
        BentoListPage("") {
            if let note = essayDraft {
                BentoCard {
                    TextField(
                        "随笔标题",
                        text: Binding(
                            get: { note.str("title") },
                            set: { v in essayDraft = note.changing(["title": .string(v)]) }
                        )
                    )
                    .bentoType(.sectionTitle)

                    Picker(
                        "展示位置",
                        selection: Binding(
                            get: { note.str("scope").nilIfBlank ?? "WORK" },
                            set: { v in essayDraft = note.changing(["scope": .string(v), "nodeId": .null]) }
                        )
                    ) {
                        Text("全书随笔").tag("WORK")
                        Text("章节随笔").tag("CHAPTER")
                        if book.str("type") != "GALLERY" { Text("分卷随笔").tag("VOLUME") }
                    }
                    .pickerStyle(.segmented)

                    if note.str("scope") != "WORK" {
                        let kind = note.str("scope") == "VOLUME" || book.str("type") == "GALLERY" ? "FOLDER" : "CHAPTER"
                        let targets = book.rows("nodes").filter { $0.str("kind") == kind && $0.str("space") != "SUPPLEMENTAL" }
                        Picker("关联目录", selection: Binding(
                            get: { note.str("nodeId") },
                            set: { essayDraft = note.changing(["nodeId": .string($0)]) }
                        )) {
                            Text("请选择").tag("")
                            ForEach(Array(targets.enumerated()), id: \.offset) { _, row in
                                Text(row.str("name")).tag(row.str("id"))
                            }
                        }
                    }

                    TextField(
                        "随笔正文（支持 Markdown）…",
                        text: Binding(
                            get: { note.str("markdown") },
                            set: { v in essayDraft = note.changing(["markdown": .string(v)]) }
                        ),
                        axis: .vertical
                    )
                    .lineLimit(6...20)

                    HStack(spacing: 10) {
                        Button("取消") { essayDraft = nil }
                            .buttonStyle(BentoSecondaryButtonStyle())

                        Button("保存随笔") {
                            Task { await saveCreatorEssay(note) }
                        }
                        .buttonStyle(BentoButtonStyle())
                        .disabled(busy || note.str("title").nilIfBlank == nil ||
                                  (note.str("scope") != "WORK" && note.str("nodeId").isEmpty))
                    }
                }
            } else {
                Button("撰写新随笔") {
                    essayDraft = ["scope": .string("WORK"), "title": .string(""), "markdown": .string("")]
                }
                .buttonStyle(BentoButtonStyle())

                if creatorEssays.isEmpty && !busy {
                    BentoEmptyState(symbol: "doc.richtext", title: "暂无随笔草稿")
                } else {
                    ForEach(Array(creatorEssays.enumerated()), id: \.offset) { _, ess in
                        BentoCard {
                            Button {
                                essayDraft = ess
                            } label: {
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(ess.str("title").nilIfBlank ?? "未命名随笔")
                                        .bentoType(.cardTitle)
                                    Text(ess.str("excerpt").nilIfBlank ?? ess.str("markdown"))
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                        .lineLimit(2)
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    // MARK: 6. Submit & Publish Panel

    private var studioSubmitView: some View {
        let isGal = book.str("type") == "GALLERY"
        let submittableRows = book.rows("nodes").filter {
            $0.str("kind") != "IMAGE" && (isGal || $0.str("kind") != "FOLDER")
        }
        let firstPublish = book.num("publicEditionVersion") == 0

        return BentoListPage("") {
            BentoCard {
                Text("送审与发布 · v\(book.num("version"))").bentoType(.cardTitle)
                Text("提交云端草稿，未同步的本机内容不会发布。").bentoType(.caption)
                if !dirtyNodes.isEmpty {
                    Text("有 \(dirtyNodes.count) 项尚未同步，请先打开对应内容解决冲突或重试。")
                        .bentoType(.caption)
                }
                if firstPublish {
                    Toggle("仅送审所选内容，暂不公开", isOn: $submitReviewOnly)
                        .onChange(of: submitReviewOnly) { _, review in
                            submitIncludeMetadata = !review
                            submitAcceptedRights = false
                        }
                    if !submitReviewOnly {
                        Picker("公开范围", selection: $submitVisibility) {
                            Text("仅自己").tag("PRIVATE")
                            Text("部分可见").tag("PARTIAL")
                            Text("公开").tag("PUBLIC")
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: submitVisibility) { _, _ in submitAcceptedRights = false }
                    }
                }
                if !submitReviewOnly {
                    Toggle("包含作品基本资料更新", isOn: $submitIncludeMetadata)
                    InkWorkRestriction(limited: $submissionOptions.limited)
                        .onChange(of: submissionOptions.limited) { _, _ in submitAcceptedRights = false }
                    Text("仅本次所选内容").bentoType(.cardTitle)
                    InkItemLabelPicker(name: "批量限制查看", batch: .keep, choice: $submissionOptions.batch)
                        .onChange(of: submissionOptions.batch) { _, _ in
                            submissionOptions.nodes.removeAll()
                            submissionOptions.essays.removeAll()
                        }
                    Text("可逐项调整。整作自标期间仍继承整作警告，图片单独设置。常规更新先发布后审核，需先审的内容按回执等待。")
                        .bentoType(.caption)
                    if submitVisibility != "PRIVATE" {
                        Text("有阅读权限的人可在作品中查看私图。仅在需要单独公开图片时更改图片权限。").bentoType(.caption)
                    }
                }
                HStack {
                    Button("全选章节") {
                        submitNodeIDs = Set(submittableRows.map { $0.str("id") }).subtracting(dirtyNodes)
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    Button("清空") {
                        submitNodeIDs.removeAll()
                        submitEssayIDs.removeAll()
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                }
            }

            ForEach(Array(submittableRows.enumerated()), id: \.offset) { _, row in
                let rid = row.str("id")
                let checked = submitNodeIDs.contains(rid)
                Button {
                    if checked { submitNodeIDs.remove(rid) } else { submitNodeIDs.insert(rid) }
                } label: {
                    BentoCard(soft: !checked) {
                        HStack {
                            Image(systemName: checked ? "checkmark.square.fill" : "square")
                                .foregroundStyle((checked ? palette.accent : palette.textMuted).color)
                            Text(row.str("name").nilIfBlank ?? rid)
                                .bentoType(.body)
                            if dirtyNodes.contains(rid) { InkBadge(text: "未同步", tone: .warning) }
                            Spacer()
                        }
                    }
                }
                .buttonStyle(.plain)
                .disabled(!submissionReady || dirtyNodes.contains(rid))
                if checked && !submitReviewOnly {
                    InkItemLabelPicker(name: "当前内容", batch: submissionOptions.batch, choice: Binding(
                        get: { submissionOptions.nodes[rid] ?? submissionOptions.batch },
                        set: { submissionOptions.nodes[rid] = $0 }
                    ))
                }
            }

            if !submitReviewOnly {
                ForEach(Array(creatorEssays.enumerated()), id: \.offset) { _, essay in
                    let id = essay.num("id")
                    Toggle(essay.str("title").nilIfBlank ?? "未命名随笔", isOn: Binding(
                        get: { submitEssayIDs.contains(id) },
                        set: { value in
                            if value { submitEssayIDs.insert(id) } else { submitEssayIDs.remove(id) }
                        }
                    ))
                    if submitEssayIDs.contains(id) {
                        InkItemLabelPicker(name: "随笔", batch: submissionOptions.batch, choice: Binding(
                            get: { submissionOptions.essays[String(id)] ?? submissionOptions.batch },
                            set: { submissionOptions.essays[String(id)] = $0 }
                        ))
                    }
                }
            }

            BentoCard {
                Text("当前授权 · " + (book.sub("metadata").str("license").nilIfBlank ?? "尚未选择"))
                Text("全书正文、插图、角色与设定共用一个许可。首次发布后授权将锁定，已合法授出的 CC 许可不可撤回。")
                    .bentoType(.caption)
                Toggle("我已阅读并确认拥有所选范围内的发布和授权权利", isOn: $submitAcceptedRights)
                Button("核对提交内容") { confirmSubmission = true }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(!submissionReady || busy || !submitAcceptedRights ||
                        (submitNodeIDs.isEmpty && (submitReviewOnly || (submitEssayIDs.isEmpty && !submitIncludeMetadata))))
            }
        }
        .alert(submitReviewOnly ? "仅提交审核？" : "确认提交发布？", isPresented: $confirmSubmission) {
            Button("取消", role: .cancel) {}
            Button("确认") { Task { await executeCreatorSubmit(firstPublish: firstPublish) } }
        } message: {
            let scope = ["PUBLIC": "公开", "PRIVATE": "仅自己", "PARTIAL": "部分可见"][submitVisibility] ?? submitVisibility
            Text("内容 \(submitNodeIDs.count) 项，随笔 \(submitReviewOnly ? 0 : submitEssayIDs.count) 篇。\((!submitReviewOnly && submitIncludeMetadata) ? "包含作品资料。" : "")\(submitReviewOnly ? "暂不发布。" : "范围为" + scope + "。自标项跳过内容审核，分项生效。")")
        }
    }

    // MARK: 7. Reviews, Access & Analytics Panels

    private var studioReviewsView: some View {
        BentoListPage("", onRefresh: { await loadCreatorReviews() }) {
            Picker("状态", selection: $reviewTab) {
                Text("处理中").tag("processing")
                Text("需处理").tag("action")
                Text("历史记录").tag("history")
            }
            .pickerStyle(.segmented)
            .onChange(of: reviewTab) { _, _ in
                Task { await loadCreatorReviews() }
            }
        } content: {
            if !lastReceipt.rows("snapshots").isEmpty {
                BentoCard {
                    Text("本次提交回执").bentoType(.cardTitle)
                    ForEach(Array(lastReceipt.rows("snapshots").enumerated()), id: \.offset) { _, item in
                        let candidate = item.str("candidateVersion").nilIfBlank ?? item.str("version")
                        let reader = item.str("readerVersion").nilIfBlank ?? "尚未开放"
                        Text(item.str("displayName") + " · 候选版 " + candidate + " · 读者版 " + reader).bentoType(.caption)
                        Text(item.releaseLabel).bentoType(.body)
                    }
                    Button("调整发布选项") { prepareSubmitPanel() }
                    Button("编辑授权资料") { prepareMetadataPanel() }
                }
            }
            if reviewCards.isEmpty && !busy {
                BentoEmptyState(symbol: "checkmark.circle", title: "当前分类暂无审核记录")
            } else {
                ForEach(Array(reviewCards.enumerated()), id: \.offset) { _, card in
                    BentoCard {
                        Text(card.str("displayName").nilIfBlank ?? "送审记录")
                            .bentoType(.cardTitle)
                        Text("\(card.str("resourceTypeLabel")) · \(card.str("status")) · \(String(card.str("createdAt").prefix(10)))")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                        if let reason = card.str("reason").nilIfBlank {
                            Text(reason).bentoType(.caption).foregroundStyle(palette.danger.color)
                        }
                        if let id = card.str("id").nilIfBlank, !card.str("snapshotId").isEmpty {
                            Button("查看审核详情") { reviewSelection = ReviewSelection(id: id) }
                        }
                    }
                }
                if !reviewCursor.isEmpty {
                    Button("加载更多") { Task { await loadCreatorReviews(more: true) } }
                        .disabled(busy)
                }
            }
        }
        .sheet(item: $reviewSelection) { selection in
            InkCreatorReviewDetail(context: context, workID: activeWorkID, submissionID: selection.id) {
                Task { await loadCreatorReviews() }
            }
        }
    }

    private func loadAccessInfo() async {
        guard let ownerID else { return }
        let work = activeWorkID
        do {
            let result = try await context.creatorRepository.query(ownerID: ownerID, op: "visibility", workID: work)
            guard !Task.isCancelled, self.ownerID == ownerID, activeWorkID == work else { return }
            accessInfo = result
        } catch { noticeMessage = InkErrorMapper.describe(error) }
    }

    @ViewBuilder private var rightsAndMediaCard: some View {
        let images = accessInfo.rows("privateMedia")
        if let reason = accessInfo.str("reprintComplianceReason").nilIfBlank {
            Text(reason).bentoType(.caption)
        }
        if accessInfo.flag("canRequestRightsVerification") {
            Button("请求核实转载凭据") {
                Task {
                    guard let id = accessInfo["reprintCheckId"],
                          await runCreatorCommand(op: "rightsVerification", input: ["checkId": id]) else { return }
                    await loadAccessInfo()
                    noticeMessage = "转载凭据核实请求已提交"
                }
            }
        }
        if !images.isEmpty {
            BentoCard {
                Text("作品引用的私图").bentoType(.cardTitle)
                Text("获准阅读的人可在作品中查看私图。只勾选需要单独公开的图片，每次最多 50 张。").bentoType(.caption)
                ForEach(Array(images.enumerated()), id: \.offset) { _, item in
                    let id = item.str("id")
                    HStack {
                        InkCreatorArtwork(context: context, workID: activeWorkID, mediaID: id).frame(width: 92, height: 92)
                        Toggle((item.flag("authorLimited") ? "限制查看 · " : "私图 · ") + String(id.suffix(8)), isOn: Binding(
                            get: { selectedPrivateImages.contains(id) },
                            set: { active in
                                if active, selectedPrivateImages.count < 50 { selectedPrivateImages.insert(id) }
                                if !active { selectedPrivateImages.remove(id) }
                            }
                        ))
                    }
                }
                Button("公开已选图片（\(selectedPrivateImages.count)）") { confirmImages = true }
                    .disabled(selectedPrivateImages.isEmpty)
                    .alert("确认公开这些图片？", isPresented: $confirmImages) {
                        Button("取消", role: .cancel) {}
                        Button("确认公开") {
                            Task {
                                let selected = images.filter { selectedPrivateImages.contains($0.str("id")) }
                                let items = selected.map { InkJSONValue.object([
                                    "id": .string($0.str("id")), "accessGeneration": $0["accessGeneration"] ?? .null
                                ]) }
                                guard await runCreatorCommand(op: "publishMedia", input: ["items": .array(items)].withIntent(accessInfo)) else { return }
                                selectedPrivateImages = []
                                await loadAccessInfo()
                                noticeMessage = "已更新图片范围，未选中的图片仍为私密"
                            }
                        }
                    } message: {
                        Text("保留原有限制查看标记。其他文章或作品对同一张图片的引用也会按公开图展示。")
                    }
            }
        }
    }

    private var studioAccessView: some View {
        BentoListPage("") {
            BentoCard {
                Text("可见范围").bentoType(.cardTitle)
                Picker("谁可以阅读", selection: $accessVisibility) {
                    Text("仅自己").tag("PRIVATE")
                    Text("部分可见").tag("PARTIAL")
                    Text("公开").tag("PUBLIC")
                }
                .pickerStyle(.segmented)

                .onChange(of: accessVisibility) { _, _ in visibilityAccepted = false }

                InkWorkRestriction(limited: $accessLimited)
                    .onChange(of: accessLimited) { _, _ in visibilityAccepted = false }
                if accessVisibility != book.str("visibility") || accessLimited != book.flag("authorLimited") {
                    Toggle("我确认拥有本作的发布与授权权利", isOn: $visibilityAccepted)
                    Button("保存可见范围") {
                        Task {
                            guard await runCreatorCommand(
                                op: "visibility",
                                input: ["visibility": .string(accessVisibility), "rightsAccepted": .bool(visibilityAccepted),
                                        "authorLimited": .bool(accessLimited),
                                        "expectedVersion": .int(Int64(book.num("version")))].withIntent(book)
                            ) else { return }
                            visibilityAccepted = false
                            await openWorkDraft(workID: activeWorkID, targetPanel: .access)
                            accessLimited = book.flag("authorLimited")
                            accessVisibility = book.str("visibility")
                            await loadAccessInfo()
                            noticeMessage = book.str("pendingVisibility").isEmpty
                                ? "阅读设置已更新，待补审内容仍会显示警告" : "等待发布条件满足后切换范围"
                        }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(busy || !visibilityAccepted)
                }
            }

            rightsAndMediaCard
            if book.str("visibility") == "PARTIAL" {
                BentoCard {
                    Text("已授权读者").bentoType(.cardTitle)
                    ForEach(Array(viewers.enumerated()), id: \.offset) { _, person in
                        Button("移除 " + person.str("username"), role: .destructive) {
                            Task { await updateAccess("removeViewer", id: person.str("id").nilIfBlank ?? person.str("userId")) }
                        }
                    }
                    Text("邀请特定读者").bentoType(.cardTitle)
                    TextField("输入用户名（逗号分隔）", text: $accessInviteNames)
                        .padding(10)
                        .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    Button("发送邀请") {
                        let names = splitParts(accessInviteNames)
                        Task {
                            guard await runCreatorCommand(
                                op: "invite",
                                input: ["usernames": .array(names.map(InkJSONValue.string))]
                            ) else { return }
                            accessInviteNames = ""
                            await loadAccess()
                            nav.showToast("已发送阅读邀请", kind: .success)
                        }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())
                    .disabled(accessInviteNames.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                    ForEach(Array(invites.enumerated()), id: \.offset) { _, invite in
                        if invite.str("status") == "PENDING" {
                            Button("撤回邀请 " + invite.str("username")) {
                                Task { await updateAccess("revoke", id: invite.str("id")) }
                            }
                        }
                    }
                    Button("生成 24 小时单次邀请链接") { Task { await createInviteLink() } }
                        .buttonStyle(BentoSecondaryButtonStyle())
                    ForEach(Array(links.enumerated()), id: \.offset) { _, link in
                        if link.str("status") == "ACTIVE" {
                            Button("撤销链接 " + link.str("tokenPrefix")) {
                                Task { await updateAccess("unlink", id: link.str("id")) }
                            }
                        }
                    }

                    if !accessInviteURL.isEmpty {
                        Text(accessInviteURL)
                            .bentoType(.mono)
                            .textSelection(.enabled)
                    }
                }
            }

            BentoCard {
                Text("离线下载权限").bentoType(.cardTitle)
                Toggle("允许读者离线缓存本作", isOn: $accessAllowDownload)
                    .onChange(of: accessAllowDownload) { _, _ in downloadConsent = false }
                Toggle("我确认拥有相应授权，了解已下载的文件无法收回", isOn: $downloadConsent)
                Button("保存下载权限") {
                    Task {
                        guard await runCreatorCommand(
                            op: "download",
                            input: ["allowDownload": .bool(accessAllowDownload), "consentAccepted": .bool(downloadConsent)]
                        ) else { return }
                        downloadConsent = false
                        nav.showToast("离线权限已更新", kind: .success)
                    }
                }
                .buttonStyle(BentoSecondaryButtonStyle())
                .disabled(busy || !downloadConsent)
            }
            if book.num("publicEditionVersion") > 0 {
                Button("下架作品", role: .destructive) { confirmUnpublish = true }
            }
        }
        .disabled(busy || isOfflineCopy)
        .task(id: book.str("visibility")) {
            viewers = []
            invites = []
            links = []
            await loadAccessInfo()
            if book.str("visibility") == "PARTIAL" { await loadAccess() }
        }
        .alert("确认下架作品？", isPresented: $confirmUnpublish) {
            Button("取消", role: .cancel) {}
            Button("下架", role: .destructive) {
                Task {
                    guard await runCreatorCommand(op: "unpublish") else { return }
                    await openWorkDraft(workID: activeWorkID, targetPanel: .book)
                }
            }
        } message: { Text("读者将无法继续在线阅读本作。") }
    }

    private func loadAccess() async {
        guard let uid = ownerID else { return }
        let work = activeWorkID
        let repo = context.creatorRepository
        busy = true
        defer { busy = false }
        do {
            async let people = repo.query(ownerID: uid, op: "viewers", workID: work)
            async let invitations = repo.query(ownerID: uid, op: "invites", workID: work)
            async let urls = repo.query(ownerID: uid, op: "links", workID: work)
            let result = try await (people, invitations, urls)
            guard !Task.isCancelled, work == activeWorkID, ownerID == uid else { return }
            viewers = result.0.rows("viewers")
            invites = result.1.rows("invites")
            links = result.2.rows("links")
        } catch { noticeMessage = InkErrorMapper.describe(error) }
    }

    private func updateAccess(_ op: String, id: String) async {
        guard !id.isEmpty, await runCreatorCommand(op: op, id: id) else { return }
        if op == "unlink" { accessInviteURL = "" }
        await loadAccess()
    }

    private func createInviteLink() async {
        guard let uid = ownerID, !busy, !isOfflineCopy else { return }
        busy = true
        defer { busy = false }
        do {
            let result = try await context.creatorRepository.command(
                ownerID: uid, op: "link", workID: activeWorkID,
                input: ["expiresInHours": .int(24), "maxUses": .int(1)]
            )
            accessInviteURL = result.str("inviteUrl")
            await loadAccess()
        } catch { noticeMessage = InkErrorMapper.describe(error) }
    }

    private var studioAnalyticsView: some View {
        let overview = analyticsData.sub("overview")
        let chapters = analyticsData.rows("chapters")

        return BentoListPage("", onRefresh: { await loadCreatorAnalytics() }) {
            Picker("时间范围", selection: $analyticsRange) {
                Text("近 7 天").tag("7d")
                Text("近 30 天").tag("30d")
                Text("近 90 天").tag("90d")
                Text("累计").tag("all")
            }
            .pickerStyle(.segmented)
            .onChange(of: analyticsRange) { _, _ in
                Task { await loadCreatorAnalytics() }
            }
        } content: {
            if busy {
                BentoLoadingView("正在加载统计…")
            } else if overview.isEmpty {
                BentoEmptyState(symbol: "chart.bar", title: "暂无阅读统计")
            } else {
                BentoCard {
                    Text("总览指标").bentoType(.cardTitle)
                    let period = overview.sub("period")
                    Text("期间新增读者 \(period.num("newReaderUv")) · 阅读人数 \(period.num("readerUv")) · 新增收藏 \(period.num("shelfAdds"))")
                        .bentoType(.caption)
                    if analyticsData.flag("privacyFolded") {
                        Text("读者较少，部分明细已按隐私规则隐藏。").bentoType(.caption)
                    }
                    Text("累计读者 \(overview.num("totalReaders")) · 阅读 \(overview.num("totalViews"))")
                        .bentoType(.bodyMedium)
                    Text("书架收藏 \(overview.num("shelfCount")) · 离线下载 \(overview.num("downloadCount"))")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }

            }
            ForEach(Array(chapters.enumerated()), id: \.offset) { _, ch in
                BentoCard {
                    Text(ch.str("name").nilIfBlank ?? "章节").bentoType(.cardTitle)
                    let rate = ch.str("completionRate").nilIfBlank.map { "\($0)%" } ?? "—"
                    Text("读者 \(ch.num("uv")) · 浏览 \(ch.num("pv")) · 完读率 \(rate)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }
            }
        }
    }

    // MARK: Studio Helper Actions

    private func studioChip(_ title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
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

    private func loadWorksHome(loadMore: Bool) async {
        guard let uid = ownerID else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        let canCache = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && statusFilter == "ALL"
        do {
            let res = try await context.creatorRepository.query(
                ownerID: uid,
                op: "works",
                extra: [
                    "q": searchQuery.nilIfBlank,
                    "status": statusFilter,
                    "cursor": loadMore ? nextCursor.nilIfBlank : nil
                ]
            )
            let incoming = res.rows("works")
            if loadMore {
                let existing = Set(works.map { $0.str("id") })
                works.append(contentsOf: incoming.filter { !existing.contains($0.str("id")) })
            } else {
                works = incoming
            }
            nextCursor = res.str("nextCursor")
            isOfflineCopy = false
            if canCache {
                try await context.creatorDraftShelf.put(
                    ownerID: uid,
                    key: "works",
                    value: ["works": .array(works.map(InkJSONValue.object))]
                )
            }
        } catch {
            if InkErrorMapper.wrap(error).isNetworkOrServer, canCache && !loadMore, let cached = await context.creatorDraftShelf.read(ownerID: uid, key: "works") {
                works = cached.rows("works")
                isOfflineCopy = true
            }
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func createNewWork() async {
        guard let uid = ownerID, let title = createTitle.nilIfBlank else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        let isNovel = createType == "MANUSCRIPT"
        var meta: InkJSONObject = ["title": .string(title)]
        if !isNovel {
            meta["galleryFormat"] = .string(createType)
        }
        do {
            let res = try await context.creatorRepository.command(
                ownerID: uid,
                op: "create",
                input: [
                    "creationRequestId": .string(createReqID),
                    "authorLimited": .bool(createLimited),
                    "visibility": .string("PRIVATE"),
                    "type": .string(isNovel ? "MANUSCRIPT" : "GALLERY"),
                    "metadata": .object(meta)
                ]
            )
            showCreateWorkSheet = false
            let newID = res.num("id")
            if newID > 0 {
                await openWorkDraft(workID: newID, targetPanel: .book)
            } else {
                await loadWorksHome(loadMore: false)
            }
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func openWorkDraft(workID: Int, targetPanel: StudioPanel) async {
        if activeWorkID != workID {
            lastReceipt = [:]
            illustrationOptions = InkImageOptions()
            coverOptions = InkImageOptions()
        }
        guard let uid = ownerID, workID > 0 else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        let shelfKey = "book_\(workID)"
        do {
            let draft = try await context.creatorRepository.query(ownerID: uid, op: "draft", workID: workID)
            guard draft.num("bodyFormatVersion") == 2, draft.num("id") == workID else {
                noticeMessage = "请更新应用后再编辑"
                return
            }
            do { try await context.creatorDraftShelf.put(ownerID: uid, key: shelfKey, value: draft) }
            catch { noticeMessage = "无法缓存作品，请检查本机存储空间。" }
            guard ownerID == uid else { return }
            book = draft
            if !draft.rows("nodes").contains(where: { $0.str("id") == currentFolderID }) { currentFolderID = "" }
            isOfflineCopy = false
            panel = targetPanel
        } catch {
            if InkErrorMapper.wrap(error).isNetworkOrServer,
               let cached = await context.creatorDraftShelf.read(ownerID: uid, key: shelfKey),
               cached.num("bodyFormatVersion") == 2, cached.num("id") == workID {
                book = cached
                isOfflineCopy = true
                panel = targetPanel
            }
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func createDirectoryNode(kind: String, name: String, currentEntries: [InkJSONObject]) async {
        guard let clean = name.nilIfBlank else { return }
        let prefix: String = switch kind {
        case "CHARACTER": "sup-c-"
        case "LORE": "sup-l-"
        default: ""
        }
        let nodeID = prefix + UUID().uuidString
        guard let nextOrder = InkManagedNode.nextOrder(currentEntries) else { return }
        var node: InkJSONObject = [
            "id": .string(nodeID),
            "parentId": currentFolderID.isEmpty ? .null : .string(currentFolderID),
            "kind": .string(kind),
            "order": .int(Int64(nextOrder)),
            "space": .string(showSupplementalSpace ? "SUPPLEMENTAL" : "BODY"),
            "name": .string(clean)
        ]
        if kind == "CHAPTER" {
            node["formatVersion"] = .int(2)
            node["blocks"] = .array([.object(makeParagraphBlock())])
        } else if kind == "CHARACTER" {
            node["role"] = .string("OTHER")
            node["hiddenEntries"] = .array([])
        } else if kind == "LORE" {
            node["contents"] = .array([])
        }

        guard await saveDirectoryChanges(changes: [node]) else { return }
        if kind == "FOLDER" {
            currentFolderID = nodeID
        } else {
            await openNodeEditor(nodeID: nodeID)
        }
    }

    @discardableResult
    private func saveDirectoryChanges(
        changes: [InkJSONObject] = [],
        deletedIDs: [String] = [],
        metadata: InkJSONObject? = nil
    ) async -> Bool {
        guard !isOfflineCopy, let uid = ownerID, activeWorkID > 0 else { return false }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        var payload: InkJSONObject = [
            "version": .int(Int64(book.num("version"))),
            "bodyFormatVersion": .int(2),
            "changes": .array(changes.map(InkJSONValue.object)),
            "deletedIds": .array(deletedIDs.map(InkJSONValue.string))
        ]
        if let metadata {
            payload["metadata"] = .object(metadata)
        }
        do {
            _ = try await context.creatorRepository.command(
                ownerID: uid,
                op: "save",
                workID: activeWorkID,
                input: payload
            )
            await openWorkDraft(workID: activeWorkID, targetPanel: .book)
            return true
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
            return false
        }
    }

    private func restoreNodeRevision(nodeID: String, revisionID: Int, currentVersion: Int) async {
        guard let uid = ownerID else { return }
        busy = true
        defer { busy = false }
        do {
            _ = try await context.creatorRepository.command(
                ownerID: uid,
                op: "restore",
                workID: activeWorkID,
                id: nodeID,
                input: [
                    "nodeRevisionId": .int(Int64(revisionID)),
                    "workVersion": .int(Int64(book.num("version"))),
                    "baseVersion": .int(Int64(currentVersion))
                ]
            )
            await openWorkDraft(workID: activeWorkID, targetPanel: .book)
            nav.showToast("已恢复历史版本", kind: .success)
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func openNodeEditor(nodeID: String) async {
        guard !busy, let uid = ownerID, activeWorkID > 0 else { return }
        let workID = activeWorkID
        busy = true
        noticeMessage = nil
        remoteConflictNode = nil
        acknowledgedDraft = nil
        defer { busy = false }

        let localKey = "node_\(activeWorkID)_\(nodeID)"
        let localSaved = await context.creatorDraftShelf.read(ownerID: uid, key: localKey)

        guard ownerID == uid, activeWorkID == workID else { return }
        do {
            let remote = try await context.creatorRepository.query(
                ownerID: uid,
                op: "node",
                workID: workID,
                id: nodeID
            )
            guard ownerID == uid, activeWorkID == workID else { return }
            guard InkNodeDraft.isCompatible(remote, nodeID: nodeID) else {
                noticeMessage = "正文格式暂不兼容，请更新应用"
                return
            }
            let remoteVer = remote.num("version")
            var remoteNode = remote.sub("node")
            if remoteNode.str("kind") == "CHAPTER" && remoteNode.rows("blocks").isEmpty {
                remoteNode["blocks"] = .array([.object(makeParagraphBlock())])
            }

            if let localSaved, localSaved.flag("dirty") {
                editingNodeID = nodeID
                editingNode = localSaved.sub("node")
                editingNodeBaseVersion = max(1, localSaved.num("baseVersion"))
                if editingNodeBaseVersion != remoteVer {
                    remoteConflictNode = remote
                }
            } else {
                editingNodeID = nodeID
                editingNode = remoteNode
                editingNodeBaseVersion = remoteVer
            }
            panel = .edit
            if localSaved?.flag("dirty") != true { acknowledgedDraft = draftSnapshot }
        } catch {
            guard ownerID == uid, activeWorkID == workID else { return }
            if InkErrorMapper.wrap(error).isNetworkOrServer, let localSaved {
                editingNodeID = nodeID
                editingNode = localSaved.sub("node")
                editingNodeBaseVersion = max(1, localSaved.num("baseVersion"))
                panel = .edit
            }
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private var draftSnapshot: InkNodeDraft? {
        guard context.isCurrentAccount, let uid = ownerID, activeWorkID > 0,
              !editingNodeID.isEmpty, panel == .edit else { return nil }
        return InkNodeDraft(owner: uid, generation: context.session.sessionGeneration,
                            work: activeWorkID, nodeID: editingNodeID,
                            version: editingNodeBaseVersion, node: editingNode)
    }

    private func saveEditingNodeToCloud() async {
        guard !busy, remoteConflictNode == nil, let submitted = draftSnapshot else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }
        do {
            try await persistLocalNodeBackup(submitted)
            guard let current = draftSnapshot, submitted.matchesEditor(current) else { return }
            let saved = try await context.creatorRepository.saveNode(
                ownerID: submitted.owner,
                workID: submitted.work,
                nodeID: submitted.nodeID,
                baseVersion: submitted.version,
                node: submitted.node
            )
            guard let live = draftSnapshot, submitted.matchesEditor(live), submitted.version == live.version else { return }
            guard let version = submitted.acknowledgedVersion(in: saved) else {
                noticeMessage = "同步回执异常，本机草稿已保留，请刷新后重试。"
                return
            }
            editingNodeBaseVersion = version
            let acknowledged = InkNodeDraft(owner: submitted.owner, generation: submitted.generation,
                work: submitted.work, nodeID: submitted.nodeID, version: editingNodeBaseVersion, node: submitted.node)
            acknowledgedDraft = acknowledged
            while let next = draftSnapshot, acknowledged.matchesEditor(next) {
                try await persistLocalNodeBackup(next, acknowledged: acknowledged)
                guard next == draftSnapshot else { continue }
                if next == acknowledged {
                    nav.showToast("章节已同步至云端草稿", kind: .success)
                } else {
                    noticeMessage = "保存期间产生的新编辑已暂存到本机，请再次同步。"
                }
                break
            }
        } catch {
            if InkErrorMapper.wrap(error).statusCode == 409,
               let fresh = try? await context.creatorRepository.query(
                   ownerID: submitted.owner, op: "node", workID: submitted.work, id: submitted.nodeID
               ), InkNodeDraft.isCompatible(fresh, nodeID: submitted.nodeID),
               let live = draftSnapshot, submitted.matchesEditor(live) {
                remoteConflictNode = fresh
            }
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func persistLocalNodeBackup(_ snapshot: InkNodeDraft, acknowledged: InkNodeDraft? = nil) async throws {
        try await context.creatorDraftShelf.put(
            ownerID: snapshot.owner,
            key: "node_\(snapshot.work)_\(snapshot.nodeID)",
            value: snapshot.backup(acknowledged: acknowledged)
        )
    }

    private func makeParagraphBlock() -> InkJSONObject {
        [
            "id": .string(UUID().uuidString),
            "type": .string("text"),
            "runs": .array([.object(["text": .string("")])])
        ]
    }

    private func appendEditorBlock(_ block: InkJSONObject) {
        var blocks = editingNode.rows("blocks")
        blocks.append(block)
        editingNode = editingNode.changing([
            "blocks": .array(blocks.map(InkJSONValue.object)),
            "formatVersion": .int(2)
        ])
    }

    private func updateEditorBlock(at index: Int, block: InkJSONObject) {
        var blocks = editingNode.rows("blocks")
        guard blocks.indices.contains(index) else { return }
        blocks[index] = block
        editingNode = editingNode.changing([
            "blocks": .array(blocks.map(InkJSONValue.object)),
            "formatVersion": .int(2)
        ])
    }

    private func removeEditorBlock(at index: Int) {
        var blocks = editingNode.rows("blocks")
        guard blocks.indices.contains(index) else { return }
        blocks.remove(at: index)
        if blocks.isEmpty {
            blocks.append(makeParagraphBlock())
        }
        editingNode = editingNode.changing([
            "blocks": .array(blocks.map(InkJSONValue.object)),
            "formatVersion": .int(2)
        ])
    }

    private func prepareMetadataPanel() {
        let meta = book.sub("metadata")
        metaDraft = meta
        metaTagsString = meta.strings("tags").joined(separator: "，")
        panel = .profile
    }

    private func saveMetadataProfile() async {
        let tags = splitParts(metaTagsString)
        let updated = metaDraft.changing(["tags": .array(tags.map(InkJSONValue.string))])
        guard await saveDirectoryChanges(metadata: updated) else { return }
        nav.showToast("作品资料已保存", kind: .success)
    }

    private func prepareEssaysPanel() {
        essayDraft = nil
        panel = .essays
        Task {
            guard let uid = ownerID else { return }
            if let res = try? await context.creatorRepository.query(ownerID: uid, op: "essays", workID: activeWorkID) {
                creatorEssays = res.rows("essays")
            }
        }
    }

    private func saveCreatorEssay(_ note: InkJSONObject) async {
        guard let uid = ownerID else { return }
        busy = true
        defer { busy = false }
        do {
            _ = try await context.creatorRepository.command(
                ownerID: uid,
                op: note.str("id").isEmpty ? "essaySave" : "essayEdit",
                workID: activeWorkID,
                id: note.str("id").nilIfBlank,
                input: note.filter { ["scope", "nodeId", "title", "markdown", "version", "position"].contains($0.key) }
            )
            essayDraft = nil
            if let res = try? await context.creatorRepository.query(ownerID: uid, op: "essays", workID: activeWorkID) {
                creatorEssays = res.rows("essays")
            }
            nav.showToast("随笔已保存", kind: .success)
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func prepareSubmitPanel() {
        let isGal = book.str("type") == "GALLERY"
        let rows = book.rows("nodes").filter {
            $0.str("kind") != "IMAGE" && (isGal || $0.str("kind") != "FOLDER")
        }
        submitVisibility = book.str("visibility").nilIfBlank ?? "PRIVATE"
        submissionOptions = InkSubmissionOptions(limited: book.flag("authorLimited"))
        submitIncludeMetadata = book.num("publicEditionVersion") == 0
        submitReviewOnly = false
        submissionReady = false
        dirtyNodes = []
        submitNodeIDs = []
        submitEssayIDs = []
        submitAcceptedRights = false
        creatorEssays = []
        panel = .submit
        Task {
            guard let uid = ownerID else { return }
            let workID = activeWorkID
            do {
                var dirty = Set<String>()
                for row in rows {
                    let id = row.str("id")
                    if await context.creatorDraftShelf.read(ownerID: uid, key: "node_\(workID)_\(id)")?.flag("dirty") == true {
                        dirty.insert(id)
                    }
                }
                let res = try await context.creatorRepository.query(ownerID: uid, op: "essays", workID: workID)
                guard activeWorkID == workID, ownerID == uid, panel == .submit else { return }
                dirtyNodes = dirty
                submitNodeIDs.subtract(dirty)
                creatorEssays = res.rows("essays")
                submissionReady = true
            } catch {
                noticeMessage = InkErrorMapper.describe(error)
            }
        }
    }

    private func executeCreatorSubmit(firstPublish: Bool) async {
        guard let uid = ownerID, !busy, submissionReady, submitAcceptedRights,
              !isOfflineCopy, dirtyNodes.isDisjoint(with: submitNodeIDs) else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        var payload: InkJSONObject = [
            "version": .int(Int64(book.num("version"))),
            "metadata": .bool(!submitReviewOnly && submitIncludeMetadata),
            "nodeIds": .array(submitNodeIDs.sorted().map(InkJSONValue.string)),
            "essayIds": .array(submitReviewOnly ? [] : submitEssayIDs.sorted().map { InkJSONValue.int(Int64($0)) }),
            "rightsAccepted": .bool(submitAcceptedRights),
            "reviewOnly": .bool(submitReviewOnly)
        ]
        if firstPublish && !submitReviewOnly { payload["targetVisibility"] = .string(submitVisibility) }
        if !submitReviewOnly {
            payload = payload.changing(submissionOptions.fields(selected: submitNodeIDs, notes: submitEssayIDs))
        }
        payload = payload.withIntent(book)
        do {
            let key = "submit_\(activeWorkID)"
            let pending = await context.creatorDraftShelf.read(ownerID: uid, key: key)
            let requestID = pending?.sub("selection") == payload ? pending?.str("id").nilIfBlank : nil
            let id = requestID ?? UUID().uuidString
            try await context.creatorDraftShelf.put(ownerID: uid, key: key, value: [
                "id": .string(id), "selection": .object(payload)
            ])
            guard ownerID == uid else { return }
            payload["idempotencyKey"] = .string(id)
            lastReceipt = try await context.creatorRepository.command(
                ownerID: uid,
                op: "submit",
                workID: activeWorkID,
                input: payload
            )
            await context.creatorDraftShelf.delete(ownerID: uid, key: key)
            nav.showToast(submitReviewOnly ? "已提交所选内容，暂不发布" : "提交完成，请查看逐项回执", kind: .success)
            await openWorkDraft(workID: activeWorkID, targetPanel: .reviews)
            reviewTab = "processing"
            panel = .reviews
            await loadCreatorReviews()
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func loadCreatorReviews(more: Bool = false) async {
        guard let uid = ownerID, activeWorkID > 0 else { return }
        let work = activeWorkID
        let tab = reviewTab
        if !more {
            reviewCards = []
            reviewCursor = ""
        }
        busy = true
        defer { if tab == reviewTab { busy = false } }
        do {
            let page = try await context.creatorRepository.query(
                ownerID: uid, op: "reviews", workID: work,
                extra: ["workId": "\(work)", "tab": tab, "cursor": reviewCursor.nilIfBlank]
            )
            guard ownerID == uid, work == activeWorkID, tab == reviewTab else { return }
            reviewCards.append(contentsOf: page.rows("submissions"))
            reviewCursor = page.str("nextCursor")
        } catch { noticeMessage = InkErrorMapper.describe(error) }
    }

    private func loadCreatorAnalytics() async {
        guard let uid = ownerID, activeWorkID > 0 else { return }
        busy = true
        defer { busy = false }
        analyticsData = [:]
        noticeMessage = nil
        do {
            analyticsData = try await context.creatorRepository.query(
                ownerID: uid, op: "analytics", workID: activeWorkID, extra: ["range": analyticsRange]
            )
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    @discardableResult
    private func runCreatorCommand(op: String, id: String? = nil, input: InkJSONObject = [:]) async -> Bool {
        guard !isOfflineCopy, let uid = ownerID, activeWorkID > 0 else { return false }
        busy = true
        defer { busy = false }
        do {
            _ = try await context.creatorRepository.command(
                ownerID: uid,
                op: op,
                workID: activeWorkID,
                id: id,
                input: input
            )
            return true
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
            return false
        }
    }

    private func splitParts(_ raw: String) -> [String] {
        raw.components(separatedBy: CharacterSet(charactersIn: ",，、\n"))
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
    }
}

private struct AnyButtonStyle: ButtonStyle {
    private let builder: (Configuration) -> AnyView

    init<S: ButtonStyle>(_ style: S) {
        self.builder = { AnyView(style.makeBody(configuration: $0)) }
    }

    func makeBody(configuration: Configuration) -> some View {
        builder(configuration)
    }
}
#endif
