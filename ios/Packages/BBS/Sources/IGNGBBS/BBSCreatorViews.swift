#if os(iOS)
import IGNGCore
import SwiftUI
import PhotosUI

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

    @State private var selection: BBSPostSummaryDTO?
    @State private var request = UUID()
    @State private var search = ""
    @State private var query = ""

    private var filters: [(id: String, label: String)] {
        let all = [
            ("all", "全部"), ("scheduled", "定时发布"), ("trash", "回收站"), ("published", "已发布"),
            ("draft", "草稿"), ("pending", "审核中"), ("rejected", "未通过"), ("collab", "参与协作")
        ]
        return all.filter { $0.0 != "scheduled" || bbs.bootstrap?.articleSchedulingEnabled == true }
    }

    var body: some View {
        BentoListPage("", onRefresh: { await load(reset: true) }) {
            TextField("搜索标题或正文", text: $search)
                .textFieldStyle(.roundedBorder)
                .submitLabel(.search)
                .onSubmit { query = search.trimmingCharacters(in: .whitespacesAndNewlines) }
                .onChange(of: search) { _, value in if value.isEmpty { query = "" } }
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
                    VStack(alignment: .leading, spacing: BentoSpacing.small) {
                        let card = BBSPostCard(post: post, endpoints: bbs.endpoints, showStatusBadge: true)
                        if filter != "trash" && post.canEdit {
                            NavigationLink { Editor(existingPostId: post.id) } label: { card }
                                .buttonStyle(BentoCardButtonStyle())
                        } else {
                            card
                        }
                        if let progress = BBSFormatters.creatorProgress(post) {
                            Text(progress).bentoType(.caption)
                        }
                        HStack {
                            if filter != "trash", post.status == 0 {
                                NavigationLink("预览帖子") { BBSPostDetailView(postId: post.id) }
                            }
                            Spacer()
                            if post.isOwner || post.canEdit {
                                Button(filter == "trash" ? "恢复到草稿" : "管理文章") { selection = post }
                            }
                        }.bentoType(.caption)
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
        .task(id: [filter, query]) {
            posts = []
            await load(reset: true)
        }
        .sheet(item: $selection, onDismiss: { Task { await load(reset: true) } }) { post in
            BBSArticleManager(post: post, trashed: filter == "trash")
        }
    }

    private func load(reset: Bool) async {
        if !reset && (isLoading || !hasMore) { return }
        let current = UUID()
        request = current
        isLoading = true
        errorMessage = nil
        defer { if request == current { isLoading = false } }
        do {
            let res = try await bbs.creator.listPosts(filter: filter, page: reset ? 1 : page + 1, query: query)
            guard request == current, !Task.isCancelled else { return }
            if reset { posts = res.data } else {
                var ids = Set(posts.map(\.id))
                posts.append(contentsOf: res.data.filter { ids.insert($0.id).inserted })
            }
            page = res.pagination.page
            hasMore = res.pagination.hasMore
        } catch {
            guard request == current, !Task.isCancelled else { return }
            if reset && posts.isEmpty { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
            else { bbs.showError(error) }
        }
    }
}

struct BBSCreatorColumnsView: View {
    @Environment(BBSService.self) private var bbs
    @State private var columns: [BBSColumnSummaryDTO] = []
    @State private var showCreate = false
    @State private var events: [BBSColumnEvent] = []
    @State private var managing: BBSColumnSummaryDTO?
    @State private var deleting: BBSColumnSummaryDTO?
    @State private var busy = false
    @State private var newName = ""
    @State private var newSlug = ""
    @State private var newDesc = ""
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("", onRefresh: { await load() }) {
            if !events.isEmpty {
                Text("待回应专栏申请与邀请（\(events.count)）").bentoType(.sectionLabel)
                ForEach(events) { event in
                    BentoCard {
                        Text("\(event.column?.name ?? "专栏") · \(event.type)").bentoType(.bodyMedium)
                        if let user = event.initiator { Text(user.displayName).bentoType(.caption) }
                        if let message = event.message { Text(message).bentoType(.caption) }
                        HStack {
                            Button("拒绝", role: .destructive) { respond(event, accept: false) }
                            Spacer()
                            Button("接受") { respond(event, accept: true) }
                        }
                    }
                }
            }
            Text("我管理的专栏（\(columns.count)）").bentoType(.sectionLabel)
            if isLoading && columns.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, columns.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if columns.isEmpty {
                BentoEmptyState(symbol: "newspaper", title: "还没有创建专栏", message: "创建专栏聚合你的主题内容。")
            } else {
                ForEach(columns) { col in
                    BentoCard {
                        BentoLink(col.name, "\(col.postCount) 篇 · \(col.memberCount) 成员 · \(col.subscriberCount) 订阅", symbol: "newspaper") {
                            BBSColumnDetailView(columnIdOrSlug: col.slug.isEmpty ? col.id : col.slug)
                        }
                        if col.myRole == "creator" || col.myRole == "manager" {
                            HStack {
                                Button("专栏管理") { managing = col }
                                Spacer()
                                if col.myRole == "creator" {
                                    Button("删除专栏", role: .destructive) { deleting = col }
                                }
                            }
                            .bentoType(.caption)
                        }
                    }
                }
            }
        }
        .disabled(busy)
        .sheet(item: $managing, onDismiss: { Task { await load() } }) { col in
            BBSColumnApprovals(column: col)
        }
        .alert("删除专栏「\(deleting?.name ?? "")」？", isPresented: Binding(
            get: { deleting != nil }, set: { if !$0 { deleting = nil } }
        ), presenting: deleting) { col in
            Button("取消", role: .cancel) {}
            Button("删除专栏", role: .destructive) {
                perform { try await bbs.creator.deleteColumn(col.id) }
            }
        } message: { _ in
            Text("删除后成员与订阅关系将被解散，专栏内的文章不会丢失。")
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

    private func respond(_ event: BBSColumnEvent, accept: Bool) {
        perform { try await bbs.creator.respond(to: event, accept: accept) }
    }

    private func perform(_ action: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                try await action()
                await load()
            } catch { bbs.showError(error) }
        }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        async let pending = bbs.creator.columnEvents()
        do {
            columns = try await bbs.creator.listColumns().data
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
        do { events = try await pending } catch { if !Task.isCancelled { bbs.showError(error) } }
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
    @State private var managing: BBSSeriesSummaryDTO?
    @State private var deleting: BBSSeriesSummaryDTO?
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
                            Button("管理") { managing = item }
                            Button(role: .destructive) { deleting = item } label: {
                                Image(systemName: "trash").foregroundStyle(palette.textMuted.color)
                            }
                            .accessibilityLabel("删除系列")
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
        .sheet(item: $managing, onDismiss: { Task { await load() } }) { BBSSeriesManager(series: $0) }
        .alert("删除系列「\(deleting?.name ?? "")」？", isPresented: Binding(
            get: { deleting != nil }, set: { if !$0 { deleting = nil } }
        ), presenting: deleting) { item in
            Button("取消", role: .cancel) {}
            Button("删除", role: .destructive) {
                Task {
                    do {
                        try await bbs.creator.deleteSeries(item.id)
                        seriesList.removeAll { $0.id == item.id }
                    } catch { bbs.showError(error) }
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
    @State private var appealTarget: BBSCreatorReviewItemDTO?
    @State private var appeals: [BBSAppealDTO] = []
    @State private var nextPage: Int?
    @State private var loadingAppeals = false
    @State private var appealError: String?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("", onRefresh: { await load() }) {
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
                                BBSBadge(text: item.outcome ?? item.status, tone: item.outcome == "rejected" ? .danger : .muted)
                            }
                            if let reason = item.rejectionReason, !reason.isEmpty {
                                Text("原因：\(reason)").bentoType(.caption).foregroundStyle(palette.danger.color)
                            }
                            if let suggestion = item.suggestion, !suggestion.isEmpty {
                                Text("建议：\(suggestion)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            }
                            if item.hasPendingAppeal {
                                BBSBadge(text: "申诉处理中", tone: .warning)
                            } else if item.outcome == "rejected" {
                                Button("发起申诉") { appealTarget = item }
                                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                }
                if !appeals.isEmpty {
                    Text("我的申诉记录（\(appeals.count)）").bentoType(.sectionLabel)
                    ForEach(appeals) { appeal in
                        BentoCard {
                            Text("第 \(appeal.round)/\(appeal.maxRounds) 轮申诉 · \(appeal.targetId)").bentoType(.bodyMedium)
                            BBSBadge(text: appeal.status, tone: .muted)
                            Text("申诉陈述：\(appeal.reason)").bentoType(.caption)
                            if let reply = appeal.reply {
                                Text("回复：\(reply)").bentoType(.caption)
                            }
                        }
                    }
                }
                if let appealError { Text(appealError).bentoType(.caption) }
                if loadingAppeals { ProgressView() }
                else if let nextPage {
                    Button(appealError == nil ? "加载更多申诉" : "重新加载申诉") {
                        Task { await loadAppeals(nextPage) }
                    }
                }
            }
        }
        .sheet(item: $appealTarget) { target in
            BBSAppealForm(grounds: bbs.appealGrounds) { reason, grounds in
                let result = try await bbs.creator.submitAppeal(.init(
                    targetType: target.targetType, targetId: target.targetId, reason: reason, grounds: grounds
                ))
                bbs.showToast("申诉已提交（第 \(result.round)/\(result.maxRounds) 轮）", kind: .success)
                await load()
            }
        }
        .navigationTitle("审核与申诉")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do {
            data = try await bbs.creator.listReviews(includePassed: true)
            appeals = data?.appeals ?? []
            await loadAppeals(1)
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
    private func loadAppeals(_ page: Int) async {
        guard !loadingAppeals else { return }
        loadingAppeals = true
        defer { loadingAppeals = false }
        do {
            let result = try await bbs.creator.appeals(page: page)
            if page == 1 { appeals.removeAll() }
            var seen = Set(appeals.map(\.id))
            appeals.append(contentsOf: result.data.filter { seen.insert($0.id).inserted })
            nextPage = result.pagination.hasMore ? page + 1 : nil
            appealError = nil
        } catch {
            appealError = BBSErrorMapper.friendlyMessage(for: error)
            nextPage = page
        }
    }
}

struct BBSMediaAccessOptions: View {
    @Binding var privateFile: Bool
    @Binding var limited: Bool

    var body: some View {
        Toggle("图片设为私密", isOn: $privateFile)
        Text("仅你可单独查看。文章公开或部分可见时，获准阅读的人仍能看到封面和文内配图。").bentoType(.caption)
        Toggle("图片限制查看", isOn: $limited)
        Text("跳过图片审核，单独打开前会有提醒，自己也需要确认。").bentoType(.caption)
    }
}

private struct BBSMediaChoice: Equatable {
    var privateFile = false
    var limited = false
}

private struct BBSMediaUploadSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    let images: [PhotosPickerItem]
    let finished: () async -> Void
    @State private var defaults = BBSMediaChoice()
    @State private var overrides: [Int: BBSMediaChoice] = [:]
    @State private var results: [Int: String] = [:]
    @State private var busy = false

    var body: some View {
        NavigationStack {
            Form {
                Section("本次上传的默认设置") {
                    BBSMediaAccessOptions(privateFile: $defaults.privateFile, limited: $defaults.limited)
                }
                ForEach(images.indices, id: \.self) { index in
                    Section("第 \(index + 1) 张") {
                        if let result = results[index] {
                            Text(result)
                        } else if images.count > 1 {
                            if overrides[index] != nil {
                                let option = Binding(get: { overrides[index] ?? defaults }, set: { overrides[index] = $0 })
                                BBSMediaAccessOptions(privateFile: option.privateFile, limited: option.limited)
                                Button("恢复默认") { overrides[index] = nil }
                            } else {
                                Button("单独设置") { overrides[index] = defaults }
                            }
                        }
                    }
                }
            }
            .disabled(busy || !results.isEmpty)
            .interactiveDismissDisabled(busy)
            .navigationTitle("上传图片")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(results.isEmpty ? "取消" : "完成") { dismiss() }.disabled(busy)
                }
                ToolbarItem(placement: .confirmationAction) {
                    if results.isEmpty || busy {
                        Button(busy ? "上传中…" : "上传 \(images.count) 张") { Task { await upload() } }.disabled(busy)
                    }
                }
            }
        }
    }

    private func upload() async {
        guard !busy else { return }
        let generation = session.sessionGeneration
        busy = true
        defer { busy = false }
        for (index, item) in images.enumerated() {
            let option = overrides[index] ?? defaults
            do {
                guard let data = try await item.loadTransferable(type: Data.self) else {
                    results[index] = "无法读取所选图片"
                    continue
                }
                guard !Task.isCancelled, generation == session.sessionGeneration else { return }
                let type = item.supportedContentTypes.first
                let ext = type?.preferredFilenameExtension ?? "jpg"
                let result = try await bbs.creator.uploadMedia(
                    fileName: "image_\(index + 1).\(ext)", mimeType: type?.preferredMIMEType ?? "image/jpeg", data: data,
                    privateFile: option.privateFile, authorLimited: option.limited
                )
                results[index] = result.accessLabel
            } catch {
                results[index] = BBSErrorMapper.friendlyMessage(for: error)
            }
        }
        await finished()
    }
}

private struct BBSMediaDetailSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(BBSService.self) private var bbs
    let file: BBSCreatorMediaFileDTO
    let refresh: () async -> Void
    @State private var confirmed = false
    @State private var syncNotice: String?
    @State private var privateFile = false
    @State private var limited = false
    @State private var errorMessage: String?
    @State private var saving = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if file.needsWarning && !confirmed {
                        Label("图片限制查看", systemImage: "exclamationmark.triangle")
                        Text(file.warningMessage ?? "这张图片可能包含敏感内容，继续后可查看原图。")
                        Button("继续查看") {
                            guard let url = bbs.endpoints.resolveMediaURL(file.url),
                                  bbs.creator.http.reviewSession.confirm(url, challenge: file.warningChallenge)
                            else { errorMessage = "请刷新媒体库后重试。"; return }
                            confirmed = true
                        }
                    } else {
                        BentoAsyncImage(url: bbs.endpoints.resolveMediaURL(file.url), contentMode: .fit)
                            .frame(maxWidth: .infinity, minHeight: 220)
                    }
                }
                Section("图片设置") {
                    BBSMediaAccessOptions(privateFile: $privateFile, limited: $limited)
                    Text("修改会影响引用这张图片的所有内容。已下载的副本无法收回。").bentoType(.caption)
                    if let errorMessage { Text(errorMessage).foregroundStyle(.red) }
                }
            }
            .disabled(saving)
            .interactiveDismissDisabled(saving)
            .navigationTitle(file.accessLabel)
            .alert("图片设置已保存", isPresented: Binding(
                get: { syncNotice != nil }, set: { if !$0 { syncNotice = nil } }
            )) {
                Button("知道了") { dismiss() }
            } message: {
                Text(syncNotice ?? "")
            }
            .navigationBarTitleDisplayMode(.inline)
            .onAppear { privateFile = file.isPrivate; limited = file.authorLimited == true }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("返回") { dismiss() }.disabled(saving) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { Task { await save() } }.disabled(saving || file.accessGeneration == nil)
                }
            }
        }
    }

    private func save() async {
        guard let generation = file.accessGeneration, !saving else { return }
        saving = true
        defer { saving = false }
        do {
            let saved = try await bbs.creator.changeMediaAccess(
                file.id, generation: generation, privateFile: privateFile, authorLimited: limited
            )
            await refresh()
            if let message = saved.accessSyncNotice {
                syncNotice = message
            } else {
                dismiss()
            }
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
            await refresh()
        }
    }
}

struct BBSCreatorMediaView: View {
    @Environment(IgngSessionManager.self) private var session
    @State private var selectedFiles: [PhotosPickerItem] = []
    @State private var showUpload = false
    @State private var selectedMedia: BBSCreatorMediaFileDTO?
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette
    @State private var media: BBSCreatorMediaListDTO?
    @State private var appealTarget: BBSCreatorMediaFileDTO?
    @State private var page = 1
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("", onRefresh: { await load() }) {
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
                                Button {
                                    selectedMedia = file
                                } label: {
                                    VStack {
                                        if file.needsWarning {
                                            Label("限制查看", systemImage: "eye.slash").frame(minHeight: 80)
                                        } else {
                                            BentoAsyncImage(url: bbs.endpoints.resolveMediaURL(file.url), contentMode: .fill)
                                                .aspectRatio(4 / 3, contentMode: .fill)
                                                .frame(maxWidth: .infinity)
                                                .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                                        }
                                        Text(file.accessLabel + " · 设置").bentoType(.caption)
                                    }
                                }.buttonStyle(.plain)
                                Text("\(file.width)×\(file.height)")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                                if file.auditStatus == "rejected" || file.auditStatus == "flagged" {
                                    BBSBadge(text: file.auditStatus == "rejected" ? "未通过" : "待复核", tone: .danger)
                                    if let reason = file.auditReason { Text(reason).bentoType(.caption) }
                                    if file.appealStatus == "pending" {
                                        Text("申诉处理中").bentoType(.meta)
                                    } else {
                                        Button("申诉图片") { appealTarget = file }
                                    }
                                }
                            }
                        }
                    }
                }
                if page > 1 || media.pagination.hasMore {
                    HStack {
                        Button("上一页") { page -= 1 }.disabled(page == 1)
                        Spacer()
                        Text("第 \(page) 页").bentoType(.caption)
                        Spacer()
                        Button("下一页") { page += 1 }.disabled(!media.pagination.hasMore)
                    }.disabled(isLoading)
                }
            }
        }
        .sheet(item: $appealTarget) { file in
            BBSAppealForm(grounds: nil) { reason, _ in
                _ = try await bbs.creator.appealMedia(file.id, reason: reason)
                bbs.showToast("图片申诉已提交", kind: .success)
                await load()
            }
        }
        .navigationTitle("媒体库")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                PhotosPicker(selection: $selectedFiles, maxSelectionCount: 10, selectionBehavior: .ordered, matching: .images) {
                    Label("上传图片", systemImage: "photo.badge.plus")
                }
            }
        }
        .onChange(of: selectedFiles) { _, files in showUpload = !files.isEmpty }
        .sheet(isPresented: $showUpload, onDismiss: { selectedFiles = [] }) {
            BBSMediaUploadSheet(images: selectedFiles) { await load() }
        }
        .sheet(item: $selectedMedia) { file in
            BBSMediaDetailSheet(file: file) { await load() }
        }
        .task(id: "\(page):\(session.sessionGeneration)") {
            media = nil
            selectedMedia = nil
            appealTarget = nil
            selectedFiles = []
            await load()
        }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do {
            let response = try await bbs.creator.listMedia(page: page)
            guard !Task.isCancelled else { return }
            media = response
        } catch {
            guard !Task.isCancelled else { return }
            media = nil
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

private struct BBSAppealForm: View {
    @Environment(\.dismiss) private var dismiss
    @State private var groundsCode: String?
    @State private var reason = ""
    @State private var busy = false
    @State private var errorMessage: String?
    let grounds: [BBSAppealGroundDTO]?
    let send: @MainActor (String, String) async throws -> Void

    private var text: String { reason.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var code: String { groundsCode ?? grounds?.first?.code ?? "OTHER" }

    var body: some View {
        NavigationStack {
            Form {
                if let grounds, !grounds.isEmpty {
                    Picker("申诉事由分类", selection: Binding(get: { code }, set: { groundsCode = $0 })) {
                        ForEach(grounds) { ground in Text(ground.label).tag(ground.code) }
                    }
                }
                Section(grounds == nil ? "申诉说明" : "具体申诉陈述（至少 4 个字符）") {
                    TextField("请说明具体申诉理由与上下文…", text: $reason, axis: .vertical)
                        .lineLimit(4...10)
                }
                if let errorMessage { Text(errorMessage).foregroundStyle(.red) }
            }
            .disabled(busy)
            .navigationTitle(grounds == nil ? "提交图片审核申诉" : "提交内容复核申诉")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() }.disabled(busy) }
                ToolbarItem(placement: .confirmationAction) {
                    Button(busy ? "提交中…" : "提交申诉") {
                        busy = true
                        Task {
                            defer { busy = false }
                            do {
                                try await send(text, code)
                                dismiss()
                            } catch { errorMessage = BBSErrorMapper.friendlyMessage(for: error) }
                        }
                    }.disabled(busy || text.count < (grounds == nil ? 1 : 4))
                }
            }
            .interactiveDismissDisabled(busy)
        }
    }
}
#endif
