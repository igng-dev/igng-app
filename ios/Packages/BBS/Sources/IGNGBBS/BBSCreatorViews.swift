#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSCreatorTab: View {
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    @State private var overview: BBSCreatorOverviewDTO?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("创作中心", onRefresh: { await load(force: true) }) {
            // Primary composer entry (available offline for local drafts too)
            NavigationLink {
                Editor()
            } label: {
                HStack(spacing: BentoSpacing.gap) {
                    Image(systemName: "square.and.pencil")
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(palette.onAccent.color)
                        .frame(width: 44, height: 44)
                        .background(palette.accent.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                    VStack(alignment: .leading, spacing: 2) {
                        Text("写新帖子").bentoType(.cardTitle)
                        Text(session.isSignedIn ? "支持 Markdown、图片上传与云端草稿" : "访客草稿仅在未登录时可见，发布请先登录再创作")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                    Spacer()
                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                }
                .padding(BentoSpacing.inset)
                .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.card, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: BentoRadius.card, style: .continuous)
                        .strokeBorder(palette.accent.color.opacity(0.35), lineWidth: BentoStroke.hairline)
                )
            }
            .buttonStyle(BentoCardButtonStyle())

            // Local drafts section
            if !bbs.draftStore.drafts.isEmpty {
                Text("本机草稿 (\(bbs.draftStore.drafts.count))")
                    .bentoType(.sectionLabel)
                    .foregroundStyle(palette.textSecondary.color)
                ForEach(bbs.draftStore.drafts) { draft in
                    NavigationLink {
                        Editor(existingPostId: draft.remotePostId, draftId: draft.id)
                    } label: {
                        BentoCard {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(draft.title.isEmpty ? "无标题草稿" : draft.title)
                                        .bentoType(.cardTitle)
                                        .lineLimit(1)
                                    Text(draft.content.isEmpty ? "暂无正文" : draft.content)
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                        .lineLimit(1)
                                }
                                Spacer()
                                Button {
                                    bbs.draftStore.delete(id: draft.id)
                                } label: {
                                    Image(systemName: "trash").foregroundStyle(palette.textMuted.color)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("删除草稿")
                            }
                        }
                    }
                    .buttonStyle(BentoCardButtonStyle())
                }
            }

            if !session.isSignedIn {
                BBSAuthRequiredCard(title: "登录解锁完整创作中心", message: "同步云端作品、专栏、系列、媒体库与审核进度。")
            } else {
                if isLoading && overview == nil {
                    BentoSkeletonCard(lines: 3)
                } else if let errorMessage, overview == nil {
                    BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
                } else if let overview {
                    BentoCard {
                        Text("数据概览").bentoType(.cardTitle)
                        HStack(spacing: BentoSpacing.gap) {
                            BBSStatCell(label: "已发布", value: "\(overview.totals.published)")
                            BBSStatCell(label: "草稿", value: "\(overview.totals.drafts)")
                            BBSStatCell(label: "审核中", value: "\(overview.totals.pending)")
                            BBSStatCell(label: "浏览", value: IgngFormatters.compactCount(overview.totals.views))
                        }
                        BentoDivider()
                        HStack {
                            Text("今日发帖额度：\(overview.dailyBudget.used)/\(overview.dailyBudget.limit)")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                            Spacer()
                            if overview.todos.rejectedPosts > 0 {
                                BBSBadge(text: "\(overview.todos.rejectedPosts) 篇待修改", tone: .danger)
                            }
                        }
                    }
                }

                BentoCard {
                    Text("创作管理").bentoType(.cardTitle)
                    BentoLink("我的作品", "草稿、已发布与审核中帖子", symbol: "doc.richtext") {
                        BBSCreatorPostsView()
                    }
                    BentoLink("专栏管理", "创建与管理我的专栏", symbol: "newspaper") {
                        BBSCreatorColumnsView()
                    }
                    BentoLink("系列管理", "组织连载与合集章节", symbol: "books.vertical") {
                        BBSCreatorSeriesView()
                    }
                    BentoLink("收到的评论", "查看读者在作品下的讨论", symbol: "bubble.left.and.bubble.right") {
                        BBSCreatorCommentsView()
                    }
                    BentoLink("协作邀请", "处理收到的合著邀请", symbol: "envelope.badge") {
                        BBSCreatorInvitesView()
                    }
                    BentoLink("审核与申诉", "查看审核结论并提交申诉", symbol: "checkmark.shield") {
                        BBSCreatorReviewsView()
                    }
                    BentoLink("媒体库", "管理已上传的图片与配额", symbol: "photo.on.rectangle") {
                        BBSCreatorMediaView()
                    }
                    if bbs.isAdmin {
                        BentoLink("社区管理台", "审核队列、举报与风险管理", symbol: "lock.shield") {
                            BBSAdminConsoleView()
                        }
                    }
                }
            }
        }
        .task(id: session.isSignedIn) {
            if session.isSignedIn { await load(force: false) }
        }
    }

    private func load(force: Bool) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            overview = try await bbs.creator.getOverview(force: force)
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

struct BBSCreatorPostsView: View {
    @Environment(BBSService.self) private var bbs
    @State private var filter = "all"
    @State private var posts: [BBSPostSummaryDTO] = []
    @State private var page = 1
    @State private var hasMore = false
    @State private var isLoading = false
    @State private var errorMessage: String?

    private let filters: [(id: String, label: String)] = [
        ("all", "全部"), ("published", "已发布"), ("draft", "草稿"), ("pending", "审核中"), ("rejected", "未通过")
    ]

    var body: some View {
        BentoListPage("我的作品", onRefresh: { await load(reset: true) }) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: BentoSpacing.small) {
                    ForEach(filters, id: \.id) { item in
                        BBSFilterChip(title: item.label, selected: filter == item.id) { filter = item.id }
                    }
                }
            }
        } content: {
            if isLoading && posts.isEmpty {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
            } else if let errorMessage, posts.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load(reset: true) } }
            } else if posts.isEmpty {
                BentoEmptyState(symbol: "doc.text", title: "暂无作品", message: "点击右上角开始创作。")
            } else {
                ForEach(posts) { post in
                    NavigationLink {
                        Editor(existingPostId: post.id)
                    } label: {
                        BBSPostCard(post: post, endpoints: bbs.endpoints, showStatusBadge: true)
                    }
                    .buttonStyle(BentoCardButtonStyle())
                    .contextMenu {
                        NavigationLink("预览帖子") { BBSPostDetailView(postId: post.id) }
                        Button("删除帖子", role: .destructive) {
                            Task { await deletePost(post.id) }
                        }
                    }
                    .onAppear {
                        if post.id == posts.last?.id && hasMore { Task { await load(reset: false) } }
                    }
                }
            }
        }
        .navigationTitle("我的作品")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                NavigationLink { Editor() } label: { Image(systemName: "plus") }
                    .accessibilityLabel("新建帖子")
            }
        }
        .task(id: filter) { await load(reset: true) }
    }

    private func load(reset: Bool) async {
        isLoading = reset
        errorMessage = nil
        defer { isLoading = false }
        do {
            let res = try await bbs.creator.listPosts(filter: filter, page: reset ? 1 : page + 1)
            if reset { posts = res.data } else {
                let ids = Set(posts.map(\.id))
                posts.append(contentsOf: res.data.filter { !ids.contains($0.id) })
            }
            page = res.pagination.page
            hasMore = res.pagination.hasMore
        } catch {
            if reset && posts.isEmpty { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
        }
    }

    private func deletePost(_ postId: String) async {
        do {
            try await bbs.creator.deletePost(postId)
            posts.removeAll { $0.id == postId }
            bbs.showToast("已删除帖子", kind: .success)
        } catch {
            bbs.showError(error)
        }
    }
}

struct BBSCreatorColumnsView: View {
    @Environment(BBSService.self) private var bbs
    @State private var columns: [BBSColumnSummaryDTO] = []
    @State private var showCreate = false
    @State private var newName = ""
    @State private var newSlug = ""
    @State private var newDesc = ""
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("专栏管理", onRefresh: { await load() }) {
            if isLoading && columns.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, columns.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if columns.isEmpty {
                BentoEmptyState(symbol: "newspaper", title: "还没有创建专栏", message: "创建专栏聚合你的主题内容。")
            } else {
                ForEach(columns) { col in
                    BentoLink(col.name, "\(col.postCount) 篇文章 · \(col.memberCount) 成员", symbol: "newspaper") {
                        BBSColumnDetailView(columnIdOrSlug: col.slug.isEmpty ? col.id : col.slug)
                    }
                }
            }
        }
        .navigationTitle("专栏管理")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { showCreate = true } label: { Image(systemName: "plus") }
                    .accessibilityLabel("创建专栏")
            }
        }
        .sheet(isPresented: $showCreate) {
            NavigationStack {
                BentoPage("创建专栏") {
                    BentoCard {
                        TextField("专栏名称", text: $newName)
                        BentoDivider()
                        TextField("Slug（英文短链，如 photo-notes）", text: $newSlug)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        BentoDivider()
                        TextField("简介（可选）", text: $newDesc, axis: .vertical).lineLimit(2...4)
                    }
                    Button("创建") { Task { await create() } }
                        .buttonStyle(BentoButtonStyle())
                        .disabled(newName.trimmingCharacters(in: .whitespaces).isEmpty || newSlug.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { showCreate = false } }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do {
            columns = try await bbs.creator.listColumns().data
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func create() async {
        do {
            _ = try await bbs.creator.createColumn(
                BBSCreateCreatorColumnRequest(
                    name: newName.trimmingCharacters(in: .whitespaces),
                    slug: newSlug.trimmingCharacters(in: .whitespaces),
                    description: newDesc.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : newDesc
                )
            )
            newName = ""; newSlug = ""; newDesc = ""
            showCreate = false
            bbs.showToast("专栏已创建", kind: .success)
            await load()
        } catch {
            bbs.showError(error)
        }
    }
}

struct BBSCreatorSeriesView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var seriesList: [BBSSeriesSummaryDTO] = []
    @State private var showCreate = false
    @State private var newName = ""
    @State private var newSlug = ""
    @State private var newDesc = ""
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("系列管理", onRefresh: { await load() }) {
            if isLoading && seriesList.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, seriesList.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if seriesList.isEmpty {
                BentoEmptyState(symbol: "books.vertical", title: "暂无系列", message: "可将连载或相关帖子归入同一个系列。")
            } else {
                ForEach(seriesList) { item in
                    BentoCard {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(item.name).bentoType(.cardTitle)
                                Text("\(item.postCount) 篇 · \(IgngFormatters.compactCount(item.views)) 浏览")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                            Spacer()
                            Button(role: .destructive) {
                                Task {
                                    do {
                                        try await bbs.creator.deleteSeries(item.id)
                                        seriesList.removeAll { $0.id == item.id }
                                    } catch { bbs.showError(error) }
                                }
                            } label: {
                                Image(systemName: "trash").foregroundStyle(palette.textMuted.color)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
        .navigationTitle("系列管理")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { showCreate = true } label: { Image(systemName: "plus") }
                    .accessibilityLabel("创建系列")
            }
        }
        .sheet(isPresented: $showCreate) {
            NavigationStack {
                BentoPage("创建系列") {
                    BentoCard {
                        TextField("系列名称", text: $newName)
                        BentoDivider()
                        TextField("Slug（英文短链）", text: $newSlug)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        BentoDivider()
                        TextField("简介（可选）", text: $newDesc, axis: .vertical).lineLimit(2...4)
                    }
                    Button("创建") { Task { await create() } }
                        .buttonStyle(BentoButtonStyle())
                        .disabled(newName.trimmingCharacters(in: .whitespaces).isEmpty || newSlug.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { showCreate = false } }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do { seriesList = try await bbs.creator.listSeries().data } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func create() async {
        do {
            _ = try await bbs.creator.createSeries(
                BBSCreateSeriesRequest(
                    name: newName.trimmingCharacters(in: .whitespaces),
                    slug: newSlug.trimmingCharacters(in: .whitespaces),
                    description: newDesc.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : newDesc
                )
            )
            newName = ""; newSlug = ""; newDesc = ""; showCreate = false
            await load()
        } catch { bbs.showError(error) }
    }
}

struct BBSCreatorCommentsView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var comments: [BBSCreatorCommentDTO] = []
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("收到的评论", onRefresh: { await load() }) {
            if isLoading && comments.isEmpty {
                ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
            } else if let errorMessage, comments.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if comments.isEmpty {
                BentoEmptyState(symbol: "bubble.right", title: "暂无评论", message: "读者发表评论后会显示在这里。")
            } else {
                ForEach(comments) { item in
                    let card = BentoCard {
                        HStack {
                            Text(item.author?.displayName ?? "匿名用户").bentoType(.caption).fontWeight(.medium)
                            Spacer()
                            if let created = item.createdAt {
                                Text(IgngFormatters.relativeTime(created)).bentoType(.meta).foregroundStyle(palette.textMuted.color)
                            }
                        }
                        Text(item.content).bentoType(.body)
                        Text("来自《\(item.postTitle)》").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                    }
                    if let postId = item.postId, !postId.isEmpty {
                        NavigationLink { BBSPostDetailView(postId: postId) } label: { card }
                            .buttonStyle(BentoCardButtonStyle())
                    } else { card }
                }
            }
        }
        .navigationTitle("收到的评论")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do { comments = try await bbs.creator.listComments().data } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

struct BBSCreatorInvitesView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var invites: BBSCreatorInvitesDTO?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("协作邀请", onRefresh: { await load() }) {
            if isLoading && invites == nil {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, invites == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let invites {
                if invites.received.isEmpty && invites.sent.isEmpty {
                    BentoEmptyState(symbol: "envelope", title: "暂无协作邀请", message: "收到或发出的合著邀请会显示在这里。")
                } else {
                    if !invites.received.isEmpty {
                        Text("收到的邀请").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        ForEach(invites.received) { inv in
                            BentoCard {
                                Text(inv.postTitle).bentoType(.cardTitle)
                                Text("角色：\(inv.roleTitle) · \(BBSFormatters.inviteStatusLabel(inv.status))")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                                if inv.status == "pending" {
                                    HStack(spacing: BentoSpacing.small) {
                                        Button("接受") { Task { await respond(inv.id, action: "accept") } }
                                            .buttonStyle(BentoButtonStyle(compact: true))
                                        Button("拒绝") { Task { await respond(inv.id, action: "decline") } }
                                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                                    }
                                }
                            }
                        }
                    }
                    if !invites.sent.isEmpty {
                        Text("发出的邀请").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        ForEach(invites.sent) { inv in
                            BentoCard {
                                Text(inv.postTitle).bentoType(.cardTitle)
                                Text("角色：\(inv.roleTitle) · \(BBSFormatters.inviteStatusLabel(inv.status))")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("协作邀请")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do { invites = try await bbs.creator.listInvites() } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func respond(_ id: String, action: String) async {
        do {
            _ = try await bbs.creator.respondInvite(id, action: action)
            bbs.showToast(action == "accept" ? "已接受邀请" : "已拒绝邀请", kind: .success)
            await load()
        } catch { bbs.showError(error) }
    }
}

struct BBSCreatorReviewsView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var data: BBSCreatorReviewsResponseDTO?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("审核与申诉", onRefresh: { await load() }) {
            if isLoading && data == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, data == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let data {
                if data.reviews.isEmpty {
                    BentoEmptyState(symbol: "checkmark.shield", title: "暂无审核记录", message: "提交内容审核后可在这里跟踪结论。")
                } else {
                    ForEach(data.reviews) { item in
                        BentoCard {
                            HStack {
                                Text(item.targetTitle.isEmpty ? item.targetId : item.targetTitle).bentoType(.cardTitle).lineLimit(1)
                                Spacer()
                                BBSBadge(text: item.status, tone: item.status == "rejected" ? .danger : .muted)
                            }
                            if let reason = item.rejectionReason, !reason.isEmpty {
                                Text("原因：\(reason)").bentoType(.caption).foregroundStyle(palette.danger.color)
                            }
                            if let suggestion = item.suggestion, !suggestion.isEmpty {
                                Text("建议：\(suggestion)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("审核与申诉")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do { data = try await bbs.creator.listReviews(includePassed: true) } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

struct BBSCreatorMediaView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var media: BBSCreatorMediaListDTO?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("媒体库", onRefresh: { await load() }) {
            if isLoading && media == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, media == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let media {
                BentoCard(soft: true) {
                    let usedMB = Double(media.quota.usedBytes) / 1_048_576
                    let limitMB = max(1, Double(media.quota.limitBytes) / 1_048_576)
                    Text(String(format: "已使用 %.1f MB / %.0f MB", usedMB, limitMB))
                        .bentoType(.caption)
                    ProgressView(value: min(1, usedMB / limitMB))
                }

                if media.data.isEmpty {
                    BentoEmptyState(symbol: "photo", title: "暂无媒体文件", message: "在编辑器中插入图片后会自动归档到这里。")
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: BentoSpacing.small)], spacing: BentoSpacing.small) {
                        ForEach(media.data) { file in
                            BentoCard {
                                BentoAsyncImage(url: bbs.endpoints.resolveMediaURL(file.url), contentMode: .fill)
                                    .aspectRatio(4 / 3, contentMode: .fill)
                                    .frame(maxWidth: .infinity)
                                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                                Text("\(file.width)×\(file.height)")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("媒体库")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do { media = try await bbs.creator.listMedia() } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}
#endif
