#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSProfileTab: View {
    @Environment(BentoTabRouter.self) private var router
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session

    var body: some View {
        BentoAccountPreferencesPage(
            signInDescription: "通过官方 SSO 页面完成授权，客户端不接触明文密码。登录后解锁点赞收藏、关注互动、云端草稿创作与实时通知。"
        ) {
            if session.isSignedIn {
                BentoCard {
                    Text("内容与创作").bentoType(.cardTitle)
                    BentoLink("我的收藏", "已收藏的帖子与教程", symbol: "bookmark") {
                        BBSFavoritesView()
                    }
                    BentoLink("关注与粉丝", "管理关注的社区成员", symbol: "person.2") {
                        BBSFollowingView()
                    }
                    BentoLink("阅读记录", "本机与云端同步的阅读进度", symbol: "clock.arrow.circlepath") {
                        BBSReadingHistoryView()
                    }
                    Button { router.select(2) } label: {
                        Label("创作中心", systemImage: "square.and.pencil")
                            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                    }
                    if bbs.isAdmin {
                        BentoLink("社区治理控制台", "审核、举报与风险管理", symbol: "lock.shield") {
                            BBSAdminConsoleView()
                        }
                    }
                }
            }
            BentoCard {
                Text(session.isSignedIn ? "社区与隐私" : "阅读与社区").bentoType(.cardTitle)
                if session.isSignedIn {
                    BentoLink("隐私与内容过滤", "简介、可见性与屏蔽规则", symbol: "hand.raised") {
                        BBSPrivacySettingsView()
                    }
                } else {
                    BentoLink("本地阅读记录", "查看本机阅读进度", symbol: "clock.arrow.circlepath") {
                        BBSReadingHistoryView()
                    }
                }
                BentoLink("社区规范与申诉准则", "查看发布规范与申诉说明", symbol: "shield.checkered") {
                    BBSRulesView()
                }
            }
        }
    }
}

struct BBSUserProfileView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    let userIdOrUsername: String

    @State private var profile: BBSUserProfileDTO?
    @State private var isLoading = false
    @State private var isUpdating = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("", onRefresh: { await load(force: true) }) {
            if isLoading && profile == nil {
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, profile == nil {
                BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
            } else if let profile {
                BentoCard {
                    HStack(spacing: BentoSpacing.gap) {
                        BBSAvatar(profile.user.avatarUrl, size: 60, endpoints: bbs.endpoints)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(profile.user.displayName).bentoType(.subpageTitle)
                            Text("@\(profile.user.username) · Lv.\(profile.level)")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        Spacer(minLength: 0)
                    }
                    if let bio = profile.user.bio, !bio.isEmpty {
                        Text(bio).bentoType(.body).foregroundStyle(palette.textSecondary.color)
                    }
                    HStack(spacing: BentoSpacing.gap) {
                        BBSStatCell(label: "帖子", value: IgngFormatters.compactCount(profile.stats.posts))
                        BBSStatCell(label: "粉丝", value: IgngFormatters.compactCount(profile.stats.followers))
                        BBSStatCell(label: "关注", value: IgngFormatters.compactCount(profile.stats.following))
                        BBSStatCell(label: "获赞", value: IgngFormatters.compactCount(profile.stats.totalLikes))
                    }
                    if !profile.viewerState.isSelf {
                        BentoDivider()
                        HStack(spacing: BentoSpacing.small) {
                            Button(profile.viewerState.isFollowing ? "已关注" : "关注") {
                                Task { await toggleFollow(profile) }
                            }
                            .buttonStyle(BentoButtonStyle(compact: true))
                            .disabled(isUpdating)

                            Button(profile.viewerState.blockView ? "取消屏蔽" : "屏蔽内容") {
                                Task { await toggleBlock(profile) }
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            .disabled(isUpdating)
                        }
                    }
                }
            }
        } content: {
            if let profile {
                Text("发布的文章").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                if profile.posts.isEmpty {
                    BentoEmptyState(symbol: "doc.text", title: "暂无公开文章", message: "该用户还没有发布公开帖子。")
                } else {
                    ForEach(profile.posts) { post in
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
        .navigationTitle(profile?.user.displayName ?? "用户主页")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: userIdOrUsername) { await load(force: false) }
    }

    private func load(force: Bool) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            profile = try await bbs.profile.getUserProfile(userIdOrUsername, force: force)
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func toggleFollow(_ current: BBSUserProfileDTO) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isUpdating = true
        defer { isUpdating = false }
        do {
            let res = try await bbs.profile.toggleFollow(current.user.id)
            profile?.viewerState.isFollowing = res.following
            profile?.stats.followers = res.followerCount
            bbs.showToast(res.following ? "已关注" : "已取消关注", kind: .success)
        } catch {
            bbs.showError(error)
        }
    }

    private func toggleBlock(_ current: BBSUserProfileDTO) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isUpdating = true
        defer { isUpdating = false }
        do {
            let generation = session.sessionGeneration
            let latest = try await bbs.profile.blockState(current.user.id)
            guard session.sessionGeneration == generation, session.signedInUserID == bbs.currentUserID,
                  !current.user.id.isEmpty, latest.user.id == current.user.id else { throw CancellationError() }
            let enabled = !current.viewerState.blockView
            if latest.flags.blockView != enabled {
                if let rule = latest.settingViewBlock(enabled) {
                    _ = try await bbs.profile.upsertBlockRule(rule)
                } else {
                    try await bbs.profile.deleteBlockRule(current.user.id)
                }
            }
            bbs.showToast(current.viewerState.blockView ? "已取消屏蔽" : "已屏蔽该用户内容", kind: .success)
            await load(force: true)
        } catch {
            bbs.showError(error)
        }
    }
}

struct BBSFavoritesView: View {
    @Environment(BBSService.self) private var bbs
    @State private var items: [BBSFavoriteItemDTO] = []
    @State private var page = 1
    @State private var hasMore = false
    @State private var isLoading = false
    @State private var isLoadingMore = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("我的收藏", onRefresh: { await load(reset: true) }) {
            if isLoading && items.isEmpty {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
            } else if let errorMessage, items.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load(reset: true) } }
            } else if items.isEmpty {
                BentoEmptyState(symbol: "bookmark", title: "还没有收藏", message: "在帖子详情点击收藏后可在这里快速回顾。")
            } else {
                ForEach(items) { item in
                    NavigationLink {
                        BBSPostDetailView(postId: item.post.id)
                    } label: {
                        BBSPostCard(post: item.post, endpoints: bbs.endpoints)
                    }
                    .buttonStyle(BentoCardButtonStyle())
                    .onAppear {
                        if item.id == items.last?.id && hasMore && !isLoadingMore {
                            Task { await load(reset: false) }
                        }
                    }
                }
                if isLoadingMore { BentoPaginationFooter(.loading) }
            }
        }
        .navigationTitle("我的收藏")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load(reset: true) }
    }

    private func load(reset: Bool) async {
        if reset { isLoading = true; errorMessage = nil; page = 1 } else {
            guard !isLoadingMore && hasMore else { return }
            isLoadingMore = true
        }
        defer { isLoading = false; isLoadingMore = false }
        do {
            let res = try await bbs.profile.listFavorites(page: reset ? 1 : page + 1)
            if reset { items = res.data } else {
                let ids = Set(items.map(\.id))
                items.append(contentsOf: res.data.filter { !ids.contains($0.id) })
            }
            page = res.pagination.page
            hasMore = res.pagination.hasMore
        } catch {
            if reset && items.isEmpty { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
        }
    }
}

struct BBSFollowingView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var tab = "following"
    @State private var items: [BBSFollowingItemDTO] = []
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("关注与粉丝", onRefresh: { await load() }) {
            HStack(spacing: BentoSpacing.small) {
                BBSFilterChip(title: "我关注的", selected: tab == "following") { tab = "following" }
                BBSFilterChip(title: "我的粉丝", selected: tab == "followers") { tab = "followers" }
            }
        } content: {
            if isLoading && items.isEmpty {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 1) }
            } else if let errorMessage, items.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if items.isEmpty {
                BentoEmptyState(symbol: "person.2", title: tab == "following" ? "暂无关注" : "暂无粉丝", message: "在帖子或主页中关注感兴趣的作者。")
            } else {
                ForEach(items) { item in
                    NavigationLink {
                        BBSUserProfileView(userIdOrUsername: item.user.id)
                    } label: {
                        BentoCard {
                            HStack(spacing: BentoSpacing.gap) {
                                BBSAvatar(item.user.avatarUrl, size: 40, endpoints: bbs.endpoints)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(item.user.displayName).bentoType(.cardTitle)
                                    Text("@\(item.user.username)").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                    .buttonStyle(BentoCardButtonStyle())
                }
            }
        }
        .navigationTitle("关注与粉丝")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: tab) { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            let res = try await bbs.profile.listFollowing(tab: tab)
            items = res.data
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

struct BBSReadingHistoryView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var cache = BBSReadingCache()
    @State private var isSyncing = false

    var body: some View {
        BentoListPage("阅读历史", onRefresh: { await sync() }) {
            if cache.offline {
                BentoOfflineBanner { Task { await sync() } }
            }
            BentoCard(soft: true) {
                HStack {
                    Text(cache.paused ? "记录已暂停" : "正在记录阅读进度").bentoType(.bodyMedium)
                    Spacer()
                    Button(cache.paused ? "恢复" : "暂停") {
                        Task {
                            _ = await bbs.readingStore.control(userID: bbs.currentUserID, action: cache.paused ? "resume" : "pause")
                            await reloadLocal()
                        }
                    }
                    .bentoType(.caption)
                    .foregroundStyle(palette.accent.color)
                }
                if !cache.entries.isEmpty {
                    BentoDivider()
                    Button("清空全部记录", role: .destructive) {
                        Task {
                            let cleared = await bbs.readingStore.control(userID: bbs.currentUserID, action: "clear")
                            await reloadLocal()
                            bbs.showToast(cleared ? "已清空阅读历史" : "清空失败，请检查网络后重试", kind: cleared ? .success : .warning)
                        }
                    }
                    .bentoType(.caption)
                }
            }

            if !cache.conflicts.isEmpty {
                Text("同步冲突").bentoType(.sectionLabel).foregroundStyle(palette.warning.color)
                ForEach(cache.conflicts) { conflict in
                    BentoCard {
                        Text(conflict.local.title).bentoType(.cardTitle)
                        Text("本机进度与云端记录不一致，请选择保留哪一份。").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                        HStack(spacing: BentoSpacing.small) {
                            Button("保留本机") {
                                if let uid = bbs.currentUserID {
                                    Task {
                                        await bbs.readingStore.resolve(userID: uid, conflict: conflict, keepLocal: true)
                                        await sync()
                                    }
                                }
                            }
                            .buttonStyle(BentoButtonStyle(compact: true))
                            Button("保留云端") {
                                if let uid = bbs.currentUserID {
                                    Task {
                                        await bbs.readingStore.resolve(userID: uid, conflict: conflict, keepLocal: false)
                                        await reloadLocal()
                                    }
                                }
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        }
                    }
                }
            }
        } content: {
            if cache.entries.isEmpty {
                BentoEmptyState(symbol: "clock.arrow.circlepath", title: "暂无阅读记录", message: "阅读过的帖子会保存在这里，登录后自动跨设备同步。")
            } else {
                ForEach(cache.entries) { entry in
                    NavigationLink {
                        BBSPostDetailView(postId: entry.postId, resumeRatio: entry.completed ? nil : entry.progressRatio)
                    } label: {
                        BentoCard {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(entry.title).bentoType(.cardTitle).lineLimit(2)
                                    Text("\(entry.authorName) · \(Int((entry.progressRatio * 100).rounded()))%")
                                        .bentoType(.meta)
                                        .foregroundStyle(palette.textMuted.color)
                                }
                                Spacer()
                                Button {
                                    Task {
                                        cache = await bbs.readingStore.remove(userID: bbs.currentUserID, entry: entry)
                                        if let uid = bbs.currentUserID {
                                            cache = await bbs.readingStore.synchronize(userID: uid)
                                        }
                                    }
                                } label: {
                                    Image(systemName: "trash")
                                        .foregroundStyle(palette.textMuted.color)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("移除记录")
                            }
                        }
                    }
                    .buttonStyle(BentoCardButtonStyle())
                }
            }
        }
        .navigationTitle("阅读历史")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await reloadLocal()
            if bbs.currentUserID != nil {
                await sync()
            }
        }
    }

    private func reloadLocal() async {
        cache = await bbs.readingStore.loadCache(userID: bbs.currentUserID)
    }

    private func sync() async {
        guard let uid = bbs.currentUserID, !isSyncing else {
            await reloadLocal()
            return
        }
        isSyncing = true
        defer { isSyncing = false }
        cache = await bbs.readingStore.synchronize(userID: uid)
    }
}

struct BBSPrivacySettingsView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var settings: BBSUserSettingsDTO?
    @State private var bio = ""
    @State private var allowFollowers = true
    @State private var allowFavorites = true
    @State private var hideAi = false
    @State private var isLoading = false
    @State private var isSaving = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("隐私与屏蔽", onRefresh: { await load() }) {
            if isLoading && settings == nil {
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, settings == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let settings {
                BentoCard {
                    Text("个人简介").bentoType(.cardTitle)
                    TextField("介绍一下自己…", text: $bio, axis: .vertical)
                        .lineLimit(2...5)
                        .padding(BentoSpacing.small)
                        .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    BentoDivider()
                    Toggle("公开粉丝与关注列表", isOn: $allowFollowers)
                    Toggle("公开收藏列表", isOn: $allowFavorites)
                    Toggle("信息流隐藏 AI 生成内容", isOn: $hideAi)
                    Button(isSaving ? "保存中…" : "保存设置") {
                        Task { await save() }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(isSaving)
                }

                Text("屏蔽名单 (\(settings.blockRules.count))")
                    .bentoType(.sectionLabel)
                    .foregroundStyle(palette.textSecondary.color)
                if settings.blockRules.isEmpty {
                    BentoEmptyState(symbol: "hand.raised", title: "没有屏蔽规则", message: "在用户主页可屏蔽指定用户的内容。")
                } else {
                    ForEach(settings.blockRules) { rule in
                        BentoCard {
                            HStack {
                                BBSAvatar(rule.targetUser.avatarUrl, size: 32, endpoints: bbs.endpoints)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(rule.targetUser.displayName).bentoType(.bodyMedium)
                                    Text("@\(rule.targetUser.username)").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                }
                                Spacer()
                                Button("解除") {
                                    Task { await unblock(rule.targetUser.id) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("隐私与屏蔽")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            let dto = try await bbs.profile.getMySettings()
            settings = dto
            bio = dto.bio
            allowFollowers = dto.allowFollowersVisibility
            allowFavorites = dto.allowFavoritesVisibility
            hideAi = dto.preferences.hideAi
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func save() async {
        isSaving = true
        defer { isSaving = false }
        do {
            let updated = try await bbs.profile.updateMySettings(
                BBSUpdateMySettingsRequest(
                    bio: bio,
                    allowFollowersVisibility: allowFollowers,
                    allowFavoritesVisibility: allowFavorites,
                    preferences: BBSUpdateUserPreferencesPatch(hideAi: hideAi)
                )
            )
            settings = updated
            bbs.showToast("已保存隐私设置", kind: .success)
        } catch {
            bbs.showError(error)
        }
    }

    private func unblock(_ userId: String) async {
        do {
            try await bbs.profile.deleteBlockRule(userId)
            bbs.showToast("已解除屏蔽", kind: .success)
            await load()
        } catch {
            bbs.showError(error)
        }
    }
}
#endif
