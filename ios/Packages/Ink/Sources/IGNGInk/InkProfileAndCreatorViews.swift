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
    @Environment(\.bentoPalette) private var palette
    @Environment(\.openURL) private var openURL
    @Environment(BentoTabRouter.self) private var tabRouter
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

        BentoAccountPreferencesPage {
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
                Text("阅读与书库")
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

                    Button {
                        tabRouter.select(3)
                    } label: {
                        BentoCard {
                            HStack(spacing: BentoSpacing.gap) {
                                Image(systemName: "square.and.pencil")
                                    .font(.title3)
                                    .foregroundStyle(palette.accent.color)
                                    .frame(width: 40, height: 40)
                                    .background(
                                        palette.accentSoft.color,
                                        in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous)
                                    )
                                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                                    Text("创作中心").bentoType(.cardTitle)
                                    Text("撰写小说章节、上传漫画、管理随笔与送审发布")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                                Spacer(minLength: 0)
                                Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                    .buttonStyle(BentoCardButtonStyle())
                }

                profileNavRow(
                    route: .appSettings,
                    title: "阅读偏好与账号安全",
                    subtitle: "默认阅读排版、离线网络策略、头像昵称与登录设备",
                    symbol: "slider.horizontal.3"
                )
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
                        .padding(.vertical, 4)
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
                        .padding(.vertical, 4)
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
    @State private var usernameDraft = ""
    @State private var savingUsername = false
    @State private var avatarPhoto: PhotosPickerItem?
    @State private var uploadingAvatar = false
    @State private var swrDiskBytes: Int64 = 0

    var body: some View {
        let prefs = context.localStore.preferences
        let offlineCount = context.downloadManager.catalog.count
        let offlineBytes = context.downloadManager.catalog.values.reduce(Int64(0)) { $0 + $1.totalBytes }

        VStack(spacing: 0) {
            InkSubpageHeader("阅读偏好与账号安全")

            BentoListPage("") {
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

                if let account = context.session.activeAccount, !context.session.authStatus.requiresReauth {
                    BentoCard {
                        Text("账号资料与安全").bentoType(.cardTitle)

                        HStack(spacing: 12) {
                            BentoAsyncImage(
                                url: context.endpoints.resolveMediaURL(account.avatarURL),
                                fallbackSymbol: "person.fill"
                            )
                            .frame(width: 48, height: 48)
                            .clipShape(Circle())

                            PhotosPicker(selection: $avatarPhoto, matching: .images) { [palette, uploadingAvatar] in
                                Text(uploadingAvatar ? "正在上传头像…" : "更换头像")
                                    .font(.caption.weight(.medium))
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 8)
                                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                            }
                            .buttonStyle(.plain)
                            .disabled(uploadingAvatar)
                        }

                        HStack(spacing: 8) {
                            TextField("用户名", text: $usernameDraft)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(.horizontal, 12)
                                .padding(.vertical, 9)
                                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                            Button(savingUsername ? "保存中" : "更新用户名") {
                                Task { await saveUsername() }
                            }
                            .buttonStyle(BentoButtonStyle(compact: true))
                            .disabled(savingUsername || usernameDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }

                        BentoDivider()

                        NavigationLink(value: InkRoute.loginDevices) {
                            HStack {
                                Label("登录设备管理", systemImage: "iphone.gen3")
                                    .bentoType(.bodyMedium)
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task {
            usernameDraft = context.session.activeAccount?.username ?? ""
            swrDiskBytes = await context.session.swrCache.diskSizeBytes()
        }
        .task(id: avatarPhoto) {
            guard let item = avatarPhoto else { return }
            uploadingAvatar = true
            defer {
                uploadingAvatar = false
                avatarPhoto = nil
            }
            guard let raw = try? await item.loadTransferable(type: Data.self),
                  let jpeg = await InkImageUploadHelper.prepareJPEG(from: raw, maxDimension: 640, quality: 0.86) else {
                nav.showToast("头像图片读取失败", kind: .error)
                return
            }
            do {
                _ = try await context.session.accountRepository.uploadAvatar(
                    fileName: "avatar.jpg",
                    mimeType: "image/jpeg",
                    data: jpeg
                )
                await context.session.refreshProfile()
                await context.refreshBootstrap(force: true)
                nav.showToast("头像已更新", kind: .success)
            } catch {
                nav.showToast(InkErrorMapper.describe(error), kind: .error)
            }
        }
        .sheet(isPresented: $showReaderSettings) {
            InkReaderSettingsSheet(
                localStore: context.localStore,
                isGallery: nil,
                onDismiss: { showReaderSettings = false }
            )
        }
    }

    private func saveUsername() async {
        let clean = usernameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        savingUsername = true
        do {
            _ = try await context.session.accountRepository.updateUsername(clean)
            await context.session.refreshProfile()
            await context.refreshBootstrap(force: true)
            nav.showToast("用户名已更新", kind: .success)
        } catch {
            nav.showToast(InkErrorMapper.describe(error), kind: .error)
        }
        savingUsername = false
    }
}

struct InkLoginDevicesView: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    @State private var devices: [CoreDeviceSessionDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var renamingDevice: CoreDeviceSessionDTO?
    @State private var renameDraft = ""
    @State private var busyIDs: Set<String> = []

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader(
                "登录设备管理",
                subtitle: devices.isEmpty ? nil : "共 \(devices.count) 台活跃设备"
            )

            BentoListPage("", onRefresh: { await reload() }) {
                if loading && devices.isEmpty {
                    BentoLoadingView("正在读取登录设备…")
                } else if let errorMessage, devices.isEmpty {
                    BentoErrorState(message: errorMessage) {
                        Task { await reload() }
                    }
                } else if devices.isEmpty {
                    BentoEmptyState(symbol: "iphone", title: "暂无设备记录")
                } else {
                    ForEach(devices) { device in
                        BentoCard {
                            HStack {
                                Text(device.deviceName.nilIfBlank ?? "未知设备")
                                    .bentoType(.cardTitle)
                                if device.isCurrent {
                                    InkBadge(text: "当前设备", tone: .success)
                                }
                                Spacer()
                            }
                            let metaParts = [
                                device.clientLabel?.nilIfBlank,
                                device.lastActiveAt.map { "活跃于 \(InkFormatters.relativeTime($0))" }?.nilIfBlank
                            ].compactMap { $0 }.joined(separator: " · ")
                            if !metaParts.isEmpty {
                                Text(metaParts)
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            HStack(spacing: 12) {
                                Button("重命名") {
                                    renameDraft = device.deviceName
                                    renamingDevice = device
                                }
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)

                                if !device.isCurrent {
                                    Button("下线此设备") {
                                        Task { await revoke(device) }
                                    }
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.danger.color)
                                    .disabled(busyIDs.contains(device.id))
                                }
                            }
                        }
                    }
                }
            }
        }
        .background(palette.canvas.color)
        .task { await reload() }
        .alert(
            "重命名设备",
            isPresented: Binding(get: { renamingDevice != nil }, set: { if !$0 { renamingDevice = nil } })
        ) {
            TextField("设备名称", text: $renameDraft)
            Button("保存") {
                if let target = renamingDevice {
                    renamingDevice = nil
                    Task { await rename(target, to: renameDraft) }
                }
            }
            Button("取消", role: .cancel) { renamingDevice = nil }
        }
    }

    private func reload() async {
        loading = devices.isEmpty
        errorMessage = nil
        do {
            devices = try await context.session.accountRepository.listDevices().data
        } catch {
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func rename(_ device: CoreDeviceSessionDTO, to rawName: String) async {
        guard let clean = rawName.nilIfBlank else { return }
        busyIDs.insert(device.id)
        do {
            let updated = try await context.session.accountRepository.renameDevice(deviceID: device.id, newName: clean)
            devices = devices.map { $0.id == device.id ? updated : $0 }
            nav.showToast("设备名称已更新", kind: .success)
        } catch {
            nav.showToast(InkErrorMapper.describe(error), kind: .error)
        }
        busyIDs.remove(device.id)
    }

    private func revoke(_ device: CoreDeviceSessionDTO) async {
        busyIDs.insert(device.id)
        do {
            try await context.session.accountRepository.revokeDevice(deviceID: device.id)
            devices.removeAll { $0.id == device.id }
            nav.showToast("已下线该设备", kind: .success)
        } catch {
            nav.showToast(InkErrorMapper.describe(error), kind: .error)
        }
        busyIDs.remove(device.id)
    }
}

// MARK: - Tab 3 / Subroute: Native Creator Studio

struct InkCreatorTabView: View {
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
    }

    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let nav: InkNavigationCoordinator
    var isPushedSubpage: Bool = false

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
    @State private var managingNode: InkJSONObject?
    @State private var renameNodeDraft = ""
    @State private var historyResult: InkJSONObject?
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
    @State private var submitVisibility = "PUBLIC"
    @State private var submitIncludeMetadata = true
    @State private var submitReviewOnly = false
    @State private var submitNodeIDs: Set<String> = []
    @State private var submitEssayIDs: Set<Int> = []
    @State private var submitAcceptedRights = false

    // Reviews, Access & Analytics state
    @State private var reviewTab = "processing"
    @State private var reviewCards: [InkJSONObject] = []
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
        if panel != .home || isPushedSubpage {
            InkSubpageHeader(
                titleText,
                subtitle: isOfflineCopy ? "离线草稿副本" : nil,
                onBack: {
                    handleStudioBack()
                }
            ) {
                switch panel {
                case .edit:
                    Button("保存同步") {
                        Task { await saveEditingNodeToCloud() }
                    }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(busy)
                case .book:
                    Button("送审/发布") {
                        prepareSubmitPanel()
                    }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(busy || isOfflineCopy)
                default:
                    EmptyView()
                }
            }
        } else {
            HStack {
                Text("创作中心").bentoType(.pageTitle)
                Spacer()
                if ownerID != nil {
                    Button("新建作品") {
                        createTitle = ""
                        createType = "MANUSCRIPT"
                        createReqID = UUID().uuidString
                        showCreateWorkSheet = true
                    }
                    .buttonStyle(BentoButtonStyle(compact: true))
                }
            }
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.top, 10)
            .padding(.bottom, 4)
        }
    }

    private func handleStudioBack() {
        switch panel {
        case .home:
            break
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
                    message: "点击右上角「新建作品」开始创建私密小说或漫画书稿。",
                    actionTitle: "新建私密作品"
                ) {
                    createTitle = ""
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

                        TextField("输入作品名称…", text: $createTitle)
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
                    studioChip("正文目录", selected: !showSupplementalSpace) {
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
                        visibilityAccepted = false
                        downloadConsent = false
                        accessVisibility = book.str("visibility").nilIfBlank ?? "PRIVATE"
                        accessAllowDownload = book.sub("download").flag("allowedForReaders")
                        panel = .access
                    }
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
                        PhotosPicker(selection: $comicUploadPhotos, maxSelectionCount: 20, matching: .images) { [palette] in
                            Text("上传画页")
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

            if entries.isEmpty {
                BentoEmptyState(
                    symbol: "folder",
                    title: "当前目录为空",
                    message: isGal && parentFolder != nil ? "点击「上传画页」按顺序添加本话图片。" : "点击上方按钮新建章节或分卷。"
                )
            } else {
                ForEach(Array(entries.enumerated()), id: \.offset) { idx, row in
                    let kind = row.str("kind")
                    let rowID = row.str("id")
                    BentoCard {
                        HStack {
                            Button {
                                if kind == "FOLDER" {
                                    currentFolderID = rowID
                                } else if kind == "IMAGE" {
                                    renameNodeDraft = row.str("name")
                                    managingNode = row
                                } else {
                                    Task { await openNodeEditor(nodeID: rowID) }
                                }
                            } label: {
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

                            Button("管理") {
                                renameNodeDraft = row.str("name")
                                managingNode = row
                            }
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
        .sheet(isPresented: Binding(get: { managingNode != nil }, set: { if !$0 { managingNode = nil } })) {
            if let row = managingNode {
                nodeManagementSheet(row: row, siblingEntries: entries)
            }
        }
        .sheet(isPresented: Binding(get: { historyResult != nil }, set: { if !$0 { historyResult = nil } })) {
            if let hist = historyResult {
                nodeHistorySheet(hist)
            }
        }
        .task(id: comicUploadPhotos.count) {
            guard !comicUploadPhotos.isEmpty else { return }
            let items = comicUploadPhotos
            comicUploadPhotos = []
            await uploadComicPages(items: items, existingCount: entries.count)
        }
    }

    private func nodeManagementSheet(row: InkJSONObject, siblingEntries: [InkJSONObject]) -> some View {
        let rowID = row.str("id")
        let idx = siblingEntries.firstIndex { $0.str("id") == rowID } ?? -1
        let isGal = book.str("type") == "GALLERY"

        return NavigationStack {
            BentoPage("管理节点") {
                BentoCard {
                    TextField("标题名称", text: $renameNodeDraft)
                        .padding(10)
                        .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    Button("保存重命名") {
                        let clean = renameNodeDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !clean.isEmpty else { return }
                        managingNode = nil
                        Task {
                            await saveDirectoryChanges(changes: [["id": .string(rowID), "name": .string(clean)]])
                        }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(renameNodeDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                BentoCard {
                    HStack(spacing: 10) {
                        Button("上移") {
                            managingNode = nil
                            let changes = reorderChanges(entries: siblingEntries, from: idx, to: idx - 1)
                            Task { await saveDirectoryChanges(changes: changes) }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle())
                        .disabled(idx <= 0)

                        Button("下移") {
                            managingNode = nil
                            let changes = reorderChanges(entries: siblingEntries, from: idx, to: idx + 1)
                            Task { await saveDirectoryChanges(changes: changes) }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle())
                        .disabled(idx < 0 || idx >= siblingEntries.count - 1)
                    }

                    if isGal && row.str("kind") == "FOLDER" {
                        Button("编辑话数与作者的话") {
                            managingNode = nil
                            Task { await openNodeEditor(nodeID: rowID) }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle())
                    }

                    Button("查看历史版本") {
                        managingNode = nil
                        Task { await loadNodeHistory(nodeID: rowID) }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())

                    Button("删除此条目", role: .destructive) {
                        managingNode = nil
                        Task { await saveDirectoryChanges(deletedIDs: [rowID]) }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())
                }
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { managingNode = nil }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func nodeHistorySheet(_ result: InkJSONObject) -> some View {
        let revisions = result.rows("revisions")
        let nodeID = result.str("nodeId")
        let curVer = result.num("currentVersion")

        return NavigationStack {
            BentoListPage("历史版本") {
                if revisions.isEmpty {
                    BentoEmptyState(symbol: "clock", title: "暂无历史版本")
                } else {
                    ForEach(Array(revisions.enumerated()), id: \.offset) { _, rev in
                        BentoCard {
                            Text("\(rev.str("name")) · v\(rev.num("version"))")
                                .bentoType(.cardTitle)
                            Text("\(String(rev.str("createdAt").prefix(10))) · \(rev.str("preview"))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                                .lineLimit(2)
                            Button("恢复此版本") {
                                historyResult = nil
                                Task {
                                    await restoreNodeRevision(
                                        nodeID: nodeID,
                                        revisionID: rev.num("id"),
                                        currentVersion: curVer
                                    )
                                }
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        }
                    }
                }
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { historyResult = nil }
                }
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
                    data: jpeg,
                    fields: ["work": "\(source.work)"]
                )
                guard !Task.isCancelled, let live = draftSnapshot, source.matchesEditor(live) else { return }
                let mid = uploaded.str("mediaId").nilIfBlank ?? uploaded.str("id")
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
        let isGal = book.str("type") == "GALLERY"

        return BentoListPage("") {
            BentoCard {
                Text("作品基本资料").bentoType(.cardTitle)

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
                    Text("保留权利").tag("RESERVED")
                    Text("CC BY-NC-ND").tag("BY-NC-ND")
                    Text("CC BY-NC-SA").tag("BY-NC-SA")
                    Text("CC BY-SA").tag("BY-SA")
                }
                .pickerStyle(.menu)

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
            coverUploadPhoto = nil
            busy = true
            defer { busy = false }
            guard let raw = try? await item.loadTransferable(type: Data.self),
                  let jpeg = await InkImageUploadHelper.prepareJPEG(from: raw, maxDimension: isGal ? 1200 : 1000) else {
                return
            }
            if let uploaded = try? await context.creatorRepository.uploadImage(
                ownerID: uid,
                fileName: "cover.jpg",
                mimeType: "image/jpeg",
                data: jpeg,
                fields: ["work": "\(activeWorkID)"]
            ) {
                let cid = uploaded.str("mediaId").nilIfBlank ?? uploaded.str("id")
                if !cid.isEmpty {
                    metaDraft = metaDraft.changing(["coverId": .string(cid)])
                    nav.showToast("封面已上传，请点击保存资料", kind: .success)
                }
            }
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
                if firstPublish {
                    Toggle("仅送审所选内容，暂不公开", isOn: $submitReviewOnly)
                    if !submitReviewOnly {
                        Picker("公开范围", selection: $submitVisibility) {
                            Text("仅自己").tag("PRIVATE")
                            Text("部分可见").tag("PARTIAL")
                            Text("公开").tag("PUBLIC")
                        }
                        .pickerStyle(.segmented)
                    }
                }
                if !submitReviewOnly {
                    Toggle("包含作品基本资料更新", isOn: $submitIncludeMetadata)
                }
                HStack {
                    Button("全选章节") {
                        submitNodeIDs = Set(submittableRows.map { $0.str("id") })
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    Button("清空") {
                        submitNodeIDs.removeAll()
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
                            Spacer()
                        }
                    }
                }
                .buttonStyle(.plain)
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
                }
            }

            BentoCard {
                Toggle("我确认拥有所选内容的发布与授权权利，并同意 Ink 社区规范", isOn: $submitAcceptedRights)
                Button(busy ? "正在提交…" : "确认提交审核") {
                    Task { await executeCreatorSubmit(firstPublish: firstPublish) }
                }
                .buttonStyle(BentoButtonStyle())
                .disabled(busy || !submitAcceptedRights || (submitNodeIDs.isEmpty && (submitReviewOnly || (submitEssayIDs.isEmpty && !submitIncludeMetadata))))
            }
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
                    }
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

                if accessVisibility != book.str("visibility") {
                    Toggle("我确认拥有本作的发布与授权权利", isOn: $visibilityAccepted)
                    Button("保存可见范围") {
                        Task {
                            guard await runCreatorCommand(
                                op: "visibility",
                                input: ["visibility": .string(accessVisibility), "rightsAccepted": .bool(visibilityAccepted)]
                            ) else { return }
                            visibilityAccepted = false
                            await openWorkDraft(workID: activeWorkID, targetPanel: .access)
                        }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(busy || !visibilityAccepted)
                }
            }

            if book.str("visibility") == "PARTIAL" {
                BentoCard {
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
                            nav.showToast("已发送阅读邀请", kind: .success)
                        }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())
                    .disabled(accessInviteNames.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                    Button("生成 24 小时单次邀请链接") {
                        Task {
                            if let uid = ownerID,
                               let res = try? await context.creatorRepository.command(
                                   ownerID: uid,
                                   op: "link",
                                   workID: activeWorkID,
                                   input: ["expiresInHours": .int(24), "maxUses": .int(1)]
                               ) {
                                accessInviteURL = res.str("inviteUrl")
                            }
                        }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())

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
        }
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
            if canCache && !loadMore, let cached = await context.creatorDraftShelf.read(ownerID: uid, key: "works") {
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
        guard let uid = ownerID, workID > 0 else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        let shelfKey = "book_\(workID)"
        do {
            let draft = try await context.creatorRepository.query(ownerID: uid, op: "draft", workID: workID)
            book = draft
            isOfflineCopy = false
            try await context.creatorDraftShelf.put(ownerID: uid, key: shelfKey, value: draft)
            panel = targetPanel
        } catch {
            if let cached = await context.creatorDraftShelf.read(ownerID: uid, key: shelfKey) {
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
        let nextOrder = (currentEntries.map { $0.num("order") }.max() ?? -1) + 1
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
            node["role"] = .string("MAIN")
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

    private func uploadComicPages(items: [PhotosPickerItem], existingCount: Int) async {
        guard let uid = ownerID, activeWorkID > 0, !currentFolderID.isEmpty else { return }
        busy = true
        defer { busy = false }

        var newNodes: [InkJSONObject] = []
        var orderCursor = existingCount
        for item in items {
            guard let raw = try? await item.loadTransferable(type: Data.self),
                  let jpeg = await InkImageUploadHelper.prepareJPEG(from: raw, maxDimension: 1800, quality: 0.86),
                  let uploaded = try? await context.creatorRepository.uploadImage(
                      ownerID: uid,
                      fileName: "page_\(orderCursor + 1).jpg",
                      mimeType: "image/jpeg",
                      data: jpeg,
                      fields: ["work": "\(activeWorkID)"]
                  ) else {
                continue
            }
            let mid = uploaded.str("mediaId").nilIfBlank ?? uploaded.str("id")
            guard !mid.isEmpty else { continue }
            newNodes.append([
                "id": .string(UUID().uuidString),
                "parentId": .string(currentFolderID),
                "kind": .string("IMAGE"),
                "space": .string("BODY"),
                "order": .int(Int64(orderCursor)),
                "name": .string("第 \(orderCursor + 1) 页"),
                "mediaId": .string(mid)
            ])
            orderCursor += 1
        }
        if !newNodes.isEmpty {
            guard await saveDirectoryChanges(changes: newNodes) else { return }
            nav.showToast("已上传 \(newNodes.count) 页漫画", kind: .success)
        }
    }

    @discardableResult
    private func saveDirectoryChanges(
        changes: [InkJSONObject] = [],
        deletedIDs: [String] = [],
        metadata: InkJSONObject? = nil
    ) async -> Bool {
        guard let uid = ownerID, activeWorkID > 0 else { return false }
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

    private func reorderChanges(entries: [InkJSONObject], from: Int, to: Int) -> [InkJSONObject] {
        guard entries.indices.contains(from), entries.indices.contains(to) else { return [] }
        var copy = entries
        let moved = copy.remove(at: from)
        copy.insert(moved, at: to)
        var diffs: [InkJSONObject] = []
        for (idx, row) in copy.enumerated() where row.num("order") != idx {
            diffs.append(["id": .string(row.str("id")), "order": .int(Int64(idx))])
        }
        return diffs
    }

    private func loadNodeHistory(nodeID: String) async {
        guard let uid = ownerID else { return }
        busy = true
        defer { busy = false }
        do {
            historyResult = try await context.creatorRepository.query(
                ownerID: uid,
                op: "history",
                workID: activeWorkID,
                id: nodeID
            )
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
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
            let remoteVer = max(1, remote.num("version"))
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
            if let localSaved {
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
        guard !busy, let submitted = draftSnapshot else { return }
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
                node: submitted.node.changing(["formatVersion": .int(2)])
            )
            guard let live = draftSnapshot, submitted.matchesEditor(live), submitted.version == live.version else { return }
            editingNodeBaseVersion = max(submitted.version + 1, saved.num("version"))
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
        submitVisibility = book.str("visibility").nilIfBlank ?? "PUBLIC"
        submitIncludeMetadata = book.num("publicEditionVersion") == 0
        submitReviewOnly = false
        submitNodeIDs = Set(rows.map { $0.str("id") })
        submitEssayIDs = []
        submitAcceptedRights = false
        creatorEssays = []
        panel = .submit
        Task {
            guard let uid = ownerID else { return }
            let workID = activeWorkID
            do {
                let res = try await context.creatorRepository.query(ownerID: uid, op: "essays", workID: workID)
                guard activeWorkID == workID else { return }
                creatorEssays = res.rows("essays")
            } catch {
                noticeMessage = InkErrorMapper.describe(error)
            }
        }
    }

    private func executeCreatorSubmit(firstPublish: Bool) async {
        guard let uid = ownerID else { return }
        busy = true
        noticeMessage = nil
        defer { busy = false }

        var payload: InkJSONObject = [
            "version": .int(Int64(book.num("version"))),
            "metadata": .bool(!submitReviewOnly && submitIncludeMetadata),
            "nodeIds": .array(Array(submitNodeIDs).map(InkJSONValue.string)),
            "essayIds": .array(submitReviewOnly ? [] : Array(submitEssayIDs).map { InkJSONValue.int(Int64($0)) }),
            "rightsAccepted": .bool(submitAcceptedRights),
            "reviewOnly": .bool(submitReviewOnly),
            "idempotencyKey": .string(UUID().uuidString)
        ]
        if firstPublish && !submitReviewOnly {
            payload["targetVisibility"] = .string(submitVisibility)
        }
        do {
            _ = try await context.creatorRepository.command(
                ownerID: uid,
                op: "submit",
                workID: activeWorkID,
                input: payload
            )
            nav.showToast("已提交审核", kind: .success)
            panel = .reviews
            await loadCreatorReviews()
        } catch {
            noticeMessage = InkErrorMapper.describe(error)
        }
    }

    private func loadCreatorReviews() async {
        guard let uid = ownerID, activeWorkID > 0 else { return }
        busy = true
        defer { busy = false }
        if let res = try? await context.creatorRepository.query(
            ownerID: uid,
            op: "reviews",
            workID: activeWorkID,
            extra: ["workId": "\(activeWorkID)", "tab": reviewTab]
        ) {
            reviewCards = res.rows("submissions")
        }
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
        guard let uid = ownerID, activeWorkID > 0 else { return false }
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
