#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSPostDetailView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHaptics) private var haptics

    let postId: String
    var embedded: Bool = false
    var resumeRatio: Float?
    var targetCommentID: String?
    var openComments = false
    @State private var commentAnchor: String?
    @State private var commentRequest = UUID()
    @State private var loadingComments = false
    @State private var commentError: String?
    @State private var resumed = false

    @State private var post: BBSPostDetailDTO?
    @State private var confirmedImages: Set<String> = []
    @State private var comments: [BBSCommentDTO] = []
    @State private var commentsPage = 1
    @State private var commentsHasMore = false
    @State private var commentSort = BBSCommentSort.oldest
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var isLiking = false
    @State private var isFavoriting = false
    @State private var isFollowing = false
    @State private var commentDraft = ""
    @State private var replyTo: BBSCommentDTO?
    @State private var isSubmittingComment = false
    @State private var showReportSheet = false
    @State private var reportTarget: (type: String, id: String)?
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.bentoTabActive) private var tabActive
    @State private var visit = BBSReadingVisit()
    @State private var articleFrame = CGRect.zero
    @State private var viewportHeight: CGFloat = 0
    @State private var didRecordView = false

    var body: some View {
        let content = BentoListPage(embedded ? (post?.title ?? "") : "", onRefresh: { await loadDetail(force: true) }) {
            if isLoading && post == nil {
                BentoSkeletonCard(lines: 6)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, post == nil {
                BentoErrorState(message: errorMessage) {
                    Task { await loadDetail(force: true) }
                }
            } else if let post, post.requiresWarning {
                warningCard(post)
            } else if let post {
                if embedded {
                    HStack(spacing: BentoSpacing.gap) {
                        Spacer()
                        detailActions(post)
                    }
                    .font(.title3)
                }
                headerCard(post)
                bodyCard(post).id("article-body")
                if let series = post.series {
                    seriesNavCard(series)
                }
                actionsBar(post)
                commentsHeader(post).id("comments")
            }
        } content: {
            if let post, !post.requiresWarning {
                if !post.commentsEnabled {
                    BentoEmptyState(symbol: "bubble.left.and.exclamationmark.bubble.right", title: "评论已关闭", message: "作者已关闭本文评论。")
                } else if loadingComments && comments.isEmpty {
                    BentoSkeletonCard(lines: 2)
                } else if let commentError, comments.isEmpty {
                    BentoErrorState(message: commentError) { Task { await loadComments(reset: true) } }
                } else if comments.isEmpty {
                    BentoEmptyState(symbol: "bubble.right", title: "还没有评论", message: "写下你的第一条想法吧。")
                } else {
                    ForEach(comments) { comment in
                        commentCard(comment, post: post)
                            .id(comment.id)
                            .onAppear {
                                if comment.id == comments.last?.id && commentsHasMore {
                                    Task { await loadComments(reset: false) }
                                }
                            }
                    }
                    if loadingComments {
                        BentoPaginationFooter(.loading)
                    } else if let commentError {
                        BentoPaginationFooter(.error(commentError)) { Task { await loadComments(reset: false) } }
                    } else if !commentsHasMore {
                        BentoPaginationFooter(.end("已显示全部评论"))
                    }
                }
                if post.commentsEnabled {
                    commentComposer(post)
                }
            }
        }
        .navigationTitle(post?.title ?? "帖子详情")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !embedded, let post, !post.requiresWarning {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    detailActions(post)
                }
            }
        }
        .sheet(isPresented: $showReportSheet) {
            if let target = reportTarget {
                BBSReportSheet(targetType: target.type, targetId: target.id)
            }
        }
        .sensoryFeedback(.impact(weight: .light), trigger: post?.viewerState.isLiked) { _, _ in haptics }
        .task(id: "\(postId):\(session.signedInUserID ?? 0)") {
            post = nil
            comments = []
            didRecordView = false
            await loadDetail(force: false)
        }
        .onChange(of: commentSort) { _, _ in
            Task { await loadComments(reset: true) }
        }
        .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { height in
            viewportHeight = height
            updateVisit()
        }
        .onAppear { updateVisit() }
        .onChange(of: scenePhase) { _, _ in updateVisit() }
        .onChange(of: tabActive) { _, _ in updateVisit() }
        .onChange(of: showReportSheet) { _, _ in updateVisit() }
        .onDisappear {
            recordReadingProgressOnExit()
        }
        return ScrollViewReader { scroll in
            content.onChange(of: commentAnchor) { _, anchor in
                if let anchor { scroll.scrollTo(anchor, anchor: .top) }
            }.onChange(of: articleFrame.height) { _, height in
                guard !resumed, height > 0, let resumeRatio, resumeRatio > 0 else { return }
                resumed = true
                scroll.scrollTo("article-body", anchor: UnitPoint(x: 0.5, y: CGFloat(min(resumeRatio, 1))))
            }
        }
    }

    @ViewBuilder
    private func warningCard(_ detail: BBSPostDetailDTO) -> some View {
        BentoCard {
            Label("限制查看", systemImage: "exclamationmark.triangle").font(.headline)
            Text(detail.warningMessage ?? detail.restrictedReason ?? "本文及附图可能包含敏感或尚未审核的内容。继续后会在本次阅读中显示。")
            HStack {
                Button("返回") { dismiss() }
                Spacer()
                if let challenge = detail.warningChallenge, !challenge.isEmpty {
                    Button("继续阅读") {
                        guard bbs.posts.confirmWarning(postId, challenge: challenge) else { return }
                        Task { await loadDetail(force: true) }
                    }
                    .disabled(isLoading)
                } else if let url = URL(string: detail.webUrl ?? "https://www.igngbbs.net/post/\(detail.numericId)") {
                    Link("前往网页", destination: url)
                }
            }
        }
    }

    @ViewBuilder
    private func detailActions(_ post: BBSPostDetailDTO) -> some View {
        if post.viewerState.canEdit {
            NavigationLink {
                Editor(existingPostId: post.id)
            } label: {
                Image(systemName: "square.and.pencil")
            }
            .accessibilityLabel("编辑帖子")
        }
        Menu {
            if let web = post.webUrl, let url = URL(string: web) {
                ShareLink(item: url) {
                    Label("分享链接", systemImage: "square.and.arrow.up")
                }
            }
            Button(role: .destructive) {
                reportTarget = ("post", post.id)
                showReportSheet = true
            } label: {
                Label("举报内容", systemImage: "flag")
            }
        } label: {
            Image(systemName: "ellipsis.circle")
        }
    }

    @ViewBuilder
    private func headerCard(_ post: BBSPostDetailDTO) -> some View {
        BentoCard {
            if !embedded {
                Text(post.title)
                    .bentoType(.pageTitle)
                    .accessibilityAddTraits(.isHeader)
            }

            HStack(spacing: BentoSpacing.gap) {
                if let author = post.author {
                    NavigationLink {
                        BBSUserProfileView(userIdOrUsername: author.id)
                    } label: {
                        HStack(spacing: BentoSpacing.small) {
                            BBSAvatar(author.avatarUrl, size: 36, endpoints: bbs.endpoints)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(author.displayName).bentoType(.bodyMedium)
                                Text("\(IgngFormatters.relativeTime(post.createdAt)) · \(post.readingMinutes) 分钟阅读")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                }
                Spacer(minLength: 0)
                if let author = post.author, !post.viewerState.isOwner {
                    Button {
                        Task { await toggleFollow(author.id) }
                    } label: {
                        Text(post.viewerState.isFollowingAuthor ? "已关注" : "关注")
                            .bentoType(.badge)
                            .foregroundStyle((post.viewerState.isFollowingAuthor ? palette.textSecondary : palette.onAccent).color)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(
                                (post.viewerState.isFollowingAuthor ? palette.tileSoft : palette.accent).color,
                                in: Capsule()
                            )
                    }
                    .buttonStyle(.plain)
                    .disabled(isFollowing)
                }
            }

            ForEach(imageWarnings(post), id: \.self) { id in
                Text(post.mediaMeta[id]?.warningMessage ?? "这张图片已设为限制查看。").bentoType(.caption)
                Button("确认查看图片 · " + String(id.suffix(6))) {
                    if let raw = post.mediaUrls[id], let url = bbs.endpoints.resolveMediaURL(raw),
                       bbs.posts.http.reviewSession.confirm(url, challenge: post.mediaMeta[id]?.warningChallenge) {
                        confirmedImages.insert(id)
                    } else { Task { await loadDetail(force: true) } }
                }
            }

            if post.mediaMeta.values.contains(where: {
                $0.display == "LIMITED_PLACEHOLDER" || $0.display == "PENDING_PLACEHOLDER"
            }) {
                Text("部分图片限制查看或待审核，可在账户安全中调整图片显示设置。").bentoType(.meta)
            }

            if let modStatus = BBSFormatters.moderationLabel(post.moderationStatus), post.moderationStatus != "approved" {
                HStack(spacing: BentoSpacing.small) {
                    BBSBadge(text: modStatus, tone: post.moderationStatus == "rejected" ? .danger : .warning)
                    if let rejection = post.rejectionReason, !rejection.isEmpty {
                        Text(rejection).bentoType(.meta).foregroundStyle(palette.danger.color)
                    }
                }
            }

            if let coverUrl = post.coverUrl, !imageWarnings(post).contains(where: { post.mediaUrls[$0] == coverUrl }),
               let url = bbs.endpoints.resolveMediaURL(coverUrl) {
                BentoAsyncImage(url: url, contentMode: .fill)
                    .aspectRatio(16 / 9, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
            }
        }
    }

    private func imageWarnings(_ post: BBSPostDetailDTO) -> [String] {
        post.mediaMeta.keys.filter { post.mediaMeta[$0]?.display == "WARN_IMAGE" && !confirmedImages.contains($0) }.sorted()
    }

    @ViewBuilder
    private func bodyCard(_ post: BBSPostDetailDTO) -> some View {
        BentoCard {
            let resolvedMarkdown = BBSMediaResolver.resolveMarkdown(
                post.content,
                mediaUrls: post.mediaUrls.filter { !imageWarnings(post).contains($0.key) },
                endpoints: bbs.endpoints
            )
            BentoMarkdownView(resolvedMarkdown, endpoints: bbs.endpoints)
                .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .scrollView) }) { frame in
                    articleFrame = frame
                    updateVisit()
                }
                .onDisappear {
                    articleFrame = .zero
                    updateVisit()
                }

            if !post.tags.isEmpty || post.category != nil || post.column != nil {
                BentoDivider()
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: BentoSpacing.small) {
                        if let category = post.category {
                            NavigationLink {
                                BBSFilteredPostsView(title: category.name, categorySlug: category.slug, tag: nil)
                            } label: {
                                BBSBadge(text: category.name, tone: .accent)
                            }
                            .buttonStyle(.plain)
                        }
                        if let column = post.column {
                            NavigationLink {
                                BBSColumnDetailView(columnIdOrSlug: column.slug.isEmpty ? column.id : column.slug)
                            } label: {
                                BBSBadge(text: "专栏 · \(column.name)", tone: .muted)
                            }
                            .buttonStyle(.plain)
                        }
                        ForEach(post.tags, id: \.self) { tag in
                            NavigationLink {
                                BBSFilteredPostsView(title: "#\(tag)", categorySlug: nil, tag: tag)
                            } label: {
                                BBSBadge(text: "#\(tag)", tone: .muted)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func seriesNavCard(_ series: BBSPostSeriesNavDTO) -> some View {
        BentoCard(soft: true) {
            HStack {
                Label(series.name, systemImage: "books.vertical").bentoType(.cardTitle)
                Spacer()
                Text("\(series.currentIndex + 1)/\(max(1, series.totalChapters))")
                    .bentoType(.meta)
                    .foregroundStyle(palette.textMuted.color)
            }
            HStack(spacing: BentoSpacing.small) {
                if let prev = series.prevPost {
                    NavigationLink {
                        BBSPostDetailView(postId: prev.id)
                    } label: {
                        Text("← \(prev.title)")
                            .bentoType(.caption)
                            .lineLimit(1)
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                }
                Spacer(minLength: 0)
                if let next = series.nextPost {
                    NavigationLink {
                        BBSPostDetailView(postId: next.id)
                    } label: {
                        Text("\(next.title) →")
                            .bentoType(.caption)
                            .lineLimit(1)
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                }
            }
        }
    }

    @ViewBuilder
    private func actionsBar(_ post: BBSPostDetailDTO) -> some View {
        BentoCard {
            HStack(spacing: BentoSpacing.gap) {
                Button {
                    Task { await toggleLike(post) }
                } label: {
                    Label(
                        IgngFormatters.compactCount(post.likeCount),
                        systemImage: post.viewerState.isLiked ? "heart.fill" : "heart"
                    )
                    .foregroundStyle((post.viewerState.isLiked ? palette.danger : palette.textSecondary).color)
                    .frame(maxWidth: .infinity, minHeight: 40)
                }
                .buttonStyle(.plain)
                .disabled(isLiking)

                Button {
                    Task { await toggleFavorite(post) }
                } label: {
                    Label(
                        post.viewerState.isFavorited ? "已收藏" : "收藏",
                        systemImage: post.viewerState.isFavorited ? "bookmark.fill" : "bookmark"
                    )
                    .foregroundStyle((post.viewerState.isFavorited ? palette.accent : palette.textSecondary).color)
                    .frame(maxWidth: .infinity, minHeight: 40)
                }
                .buttonStyle(.plain)
                .disabled(isFavoriting)

                Label(IgngFormatters.compactCount(post.views), systemImage: "eye")
                    .foregroundStyle(palette.textMuted.color)
                    .frame(maxWidth: .infinity, minHeight: 40)
            }
            .bentoType(.caption)
        }
    }

    @ViewBuilder
    private func commentsHeader(_ post: BBSPostDetailDTO) -> some View {
        HStack {
            Text("评论 (\(post.commentCount))").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
            Spacer()
            ForEach(BBSCommentSort.allCases, id: \.self) { sort in
                BBSFilterChip(title: sort.label, selected: commentSort == sort) { commentSort = sort }
            }
        }
    }

    @ViewBuilder
    private func commentCard(_ comment: BBSCommentDTO, post: BBSPostDetailDTO) -> some View {
        BentoCard {
            HStack(spacing: BentoSpacing.small) {
                BBSAvatar(comment.author?.avatarUrl, size: 28, endpoints: bbs.endpoints)
                VStack(alignment: .leading, spacing: 1) {
                    Text(comment.author?.displayName ?? "匿名用户").bentoType(.caption).fontWeight(.medium)
                    Text(IgngFormatters.relativeTime(comment.createdAt)).bentoType(.meta).foregroundStyle(palette.textMuted.color)
                }
                Spacer()
                if comment.folded {
                    BBSBadge(text: "已折叠", tone: .muted)
                }
            }
            Text(comment.content)
                .bentoType(.body)
                .foregroundStyle(comment.folded ? palette.textMuted.color : palette.textPrimary.color)
            HStack(spacing: BentoSpacing.gap) {
                Button {
                    Task { await toggleCommentLike(comment) }
                } label: {
                    Label(
                        IgngFormatters.compactCount(comment.likeCount),
                        systemImage: comment.isLiked ? "heart.fill" : "heart"
                    )
                    .bentoType(.meta)
                    .foregroundStyle((comment.isLiked ? palette.danger : palette.textMuted).color)
                }
                .buttonStyle(.plain)

                if post.commentsEnabled {
                    Button {
                        replyTo = comment
                    } label: {
                        Text("回复").bentoType(.meta).foregroundStyle(palette.textSecondary.color)
                    }
                    .buttonStyle(.plain)
                }

                if comment.canDelete {
                    Button(role: .destructive) {
                        Task { await deleteComment(comment) }
                    } label: {
                        Text("删除").bentoType(.meta).foregroundStyle(palette.danger.color)
                    }
                    .buttonStyle(.plain)
                } else {
                    Button {
                        reportTarget = ("comment", comment.id)
                        showReportSheet = true
                    } label: {
                        Text("举报").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                    }
                    .buttonStyle(.plain)
                }
                Spacer()
            }

            if !comment.replies.isEmpty {
                VStack(alignment: .leading, spacing: BentoSpacing.small) {
                    ForEach(comment.replies) { reply in
                        HStack(alignment: .top, spacing: BentoSpacing.small) {
                            RoundedRectangle(cornerRadius: 1.5).fill(palette.lineStrong.color).frame(width: 2)
                            VStack(alignment: .leading, spacing: 2) {
                                HStack {
                                    Text(reply.author?.displayName ?? "匿名用户").bentoType(.meta).fontWeight(.medium)
                                    Text(IgngFormatters.relativeTime(reply.createdAt)).bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                }
                                Text(reply.content).bentoType(.caption)
                            }
                        }
                    }
                }
                .padding(.top, BentoSpacing.tight)
            }
        }
    }

    @ViewBuilder
    private func commentComposer(_ post: BBSPostDetailDTO) -> some View {
        BentoCard(soft: true) {
            if !session.isSignedIn {
                HStack {
                    Text("登录后可发表评论与回复").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    Spacer()
                    Button("登录") { Task { await session.signIn() } }
                        .buttonStyle(BentoButtonStyle(compact: true))
                }
            } else {
                if let replyTo {
                    HStack {
                        Text("回复 @\(replyTo.author?.displayName ?? "用户")")
                            .bentoType(.meta)
                            .foregroundStyle(palette.accent.color)
                        Spacer()
                        Button("取消") { self.replyTo = nil }.bentoType(.meta)
                    }
                }
                TextField("写下你的评论…", text: $commentDraft, axis: .vertical)
                    .lineLimit(2...6)
                    .textFieldStyle(.plain)
                    .padding(BentoSpacing.small)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                            .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                    )
                Button(isSubmittingComment ? "发送中…" : "发送评论") {
                    Task { await submitComment(post) }
                }
                .buttonStyle(BentoButtonStyle())
                .disabled(isSubmittingComment || commentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
    }

    // MARK: - Data Actions

    private func loadDetail(force: Bool) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            let detail = try await bbs.posts.getPostDetail(postId, force: force)
            try Task.checkCancellation()
            confirmedImages = []
            post = detail
            guard !detail.requiresWarning else {
                comments = []
                commentRequest = UUID()
                return
            }
            if !didRecordView {
                didRecordView = true
                if let viewRes = try? await bbs.posts.recordView(postId), viewRes.views > 0 {
                    post?.views = viewRes.views
                }
            }
            await loadComments(reset: true)
        } catch {
            guard !Task.isCancelled else { return }
            post = nil
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func loadComments(reset: Bool) async {
        guard let post, !post.requiresWarning else { return }
        if !reset && (loadingComments || !commentsHasMore) { return }
        let request = UUID()
        commentRequest = request
        let sort = commentSort
        loadingComments = true
        commentError = nil
        defer { if request == commentRequest { loadingComments = false } }
        let target = reset && commentAnchor == nil ? targetCommentID : nil
        do {
            let res = try await bbs.posts.listComments(
                postId: postId, page: reset ? 1 : commentsPage + 1, pageSize: 30,
                sortBy: sort.rawValue, targetId: target
            )
            guard request == commentRequest, sort == commentSort, !Task.isCancelled else { return }
            if reset {
                comments = res.data
            } else {
                var ids = Set(comments.map(\.id))
                comments.append(contentsOf: res.data.filter { ids.insert($0.id).inserted })
            }
            commentsPage = res.pagination.page
            commentsHasMore = res.pagination.hasMore
            if let target {
                commentAnchor = res.rootID(containing: target) ?? "comments"
            } else if openComments && commentAnchor == nil {
                commentAnchor = "comments"
            }
        } catch {
            guard request == commentRequest, !Task.isCancelled else { return }
            if reset { comments = [] }
            commentError = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func toggleLike(_ current: BBSPostDetailDTO) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isLiking = true
        defer { isLiking = false }
        do {
            let res = try await bbs.posts.toggleLike(current.id)
            post?.likeCount = res.likeCount
            post?.viewerState.isLiked = res.liked
        } catch {
            bbs.showError(error)
        }
    }

    private func toggleFavorite(_ current: BBSPostDetailDTO) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isFavoriting = true
        defer { isFavoriting = false }
        do {
            let res = try await bbs.posts.toggleFavorite(current.id)
            post?.viewerState.isFavorited = res.favorited
            bbs.showToast(res.favorited ? "已加入收藏" : "已取消收藏", kind: .success)
        } catch {
            bbs.showError(error)
        }
    }

    private func toggleFollow(_ userId: String) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        isFollowing = true
        defer { isFollowing = false }
        do {
            let res = try await bbs.profile.toggleFollow(userId)
            post?.viewerState.isFollowingAuthor = res.following
            bbs.showToast(res.following ? "已关注作者" : "已取消关注", kind: .success)
        } catch {
            bbs.showError(error)
        }
    }

    private func toggleCommentLike(_ comment: BBSCommentDTO) async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        do {
            let res = try await bbs.posts.toggleCommentLike(comment.id)
            if let idx = comments.firstIndex(where: { $0.id == comment.id }) {
                comments[idx].isLiked = res.liked
                comments[idx].likeCount = res.likeCount
            }
        } catch {
            bbs.showError(error)
        }
    }

    private func submitComment(_ current: BBSPostDetailDTO) async {
        let content = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !content.isEmpty else { return }
        isSubmittingComment = true
        defer { isSubmittingComment = false }
        do {
            let res = try await bbs.posts.createComment(
                postId: current.id,
                request: BBSCreateCommentRequest(content: content, parentId: replyTo?.id)
            )
            commentDraft = ""
            replyTo = nil
            if res.reviewPending {
                bbs.showToast("评论已提交，正在审核中", kind: .info)
            } else {
                post?.commentCount += 1
                bbs.showToast("评论已发布", kind: .success)
                await loadComments(reset: true)
            }
        } catch {
            bbs.showError(error)
        }
    }

    private func deleteComment(_ comment: BBSCommentDTO) async {
        do {
            try await bbs.posts.deleteComment(comment.id)
            comments.removeAll { $0.id == comment.id }
            if let count = post?.commentCount, count > 0 {
                post?.commentCount = count - 1
            }
            bbs.showToast("已删除评论", kind: .success)
        } catch {
            bbs.showError(error)
        }
    }

    private func updateVisit() {
        visit.observe(
            frame: articleFrame, height: viewportHeight,
            active: scenePhase == .active && tabActive && !showReportSheet,
            now: ProcessInfo.processInfo.systemUptime
        )
    }

    private func recordReadingProgressOnExit() {
        guard let post, !post.requiresWarning, let progress = visit.finish(
            previous: post.readingProgress, now: ProcessInfo.processInfo.systemUptime
        ) else { return }
        let entry = BBSLocalReadingEntry(
            postId: post.id,
            numericId: post.numericId,
            title: post.title,
            authorName: post.author?.displayName ?? "匿名用户",
            categoryName: post.category?.name,
            progressRatio: Float(progress.percent) / 100,
            visitedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            anchor: progress.anchor,
            revision: post.readingState?.revision ?? 0,
            postVersion: post.readingState?.postVersion ?? 0,
            completed: progress.completed,
            maxPercent: progress.maxPercent,
            series: post.series?.name,
            nextPost: post.series?.nextPost
        )
        let uid = bbs.currentUserID
        let state = post.readingState
        let store = bbs.readingStore
        Task {
            await store.record(userID: uid, state: state, entry: entry, seconds: progress.seconds, visit: true)
            bbs.readingRevision = UUID()
            if let uid, uid == bbs.session.signedInUserID { _ = await store.synchronize(userID: uid) }
        }
    }
}

struct BBSReportSheet: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    let targetType: String
    let targetId: String

    @State private var selectedCode = "OTHER"
    @State private var details = ""
    @State private var isSubmitting = false

    var body: some View {
        NavigationStack {
            BentoPage("举报内容") {
                let reasons = bbs.reportReasons.isEmpty
                    ? [BBSReportReasonDTO(code: "OTHER", title: "其他问题", description: "违规或不适合展示的内容")]
                    : bbs.reportReasons
                ForEach(reasons) { reason in
                    Button {
                        selectedCode = reason.code
                    } label: {
                        BentoCard(soft: selectedCode == reason.code) {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(reason.title).bentoType(.cardTitle)
                                    if !reason.description.isEmpty {
                                        Text(reason.description).bentoType(.meta)
                                    }
                                }
                                Spacer()
                                if selectedCode == reason.code {
                                    Image(systemName: "checkmark.circle.fill")
                                }
                            }
                        }
                    }
                    .buttonStyle(.plain)
                }
                BentoCard {
                    Text("补充说明（可选）").bentoType(.sectionLabel)
                    TextField("请描述具体情况…", text: $details, axis: .vertical)
                        .lineLimit(3...6)
                }
                Button(isSubmitting ? "提交中…" : "提交举报") {
                    Task { await submit() }
                }
                .buttonStyle(BentoButtonStyle())
                .disabled(isSubmitting)
            }
            .navigationTitle("举报")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
            }
        }
        .onAppear {
            if let first = bbs.reportReasons.first?.code {
                selectedCode = first
            }
        }
    }

    private func submit() async {
        isSubmitting = true
        defer { isSubmitting = false }
        do {
            _ = try await bbs.posts.submitReport(
                BBSCreateReportRequest(
                    targetType: targetType,
                    targetId: targetId,
                    reasonCode: selectedCode,
                    reason: details.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : details
                )
            )
            bbs.showToast("举报已提交，感谢你的反馈", kind: .success)
            dismiss()
        } catch {
            bbs.showError(error)
        }
    }
}
#endif
