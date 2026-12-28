#if os(iOS)
import IGNGCore
import ImageIO
import PhotosUI
import SwiftUI
import UIKit

/// Compose and preview use the same authenticated client as the reader. Image
/// confirmations live in memory only and never enter the saved article.
/// - Persists local drafts automatically via `BBSDraftStore`, supports `If-Match` optimistic locking,
///   submit/withdraw, and version history restoration.
struct Editor: View {
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette
    @Environment(\.dismiss) private var dismiss

    let existingPostId: String?
    let initialDraftId: String?
    let initialColumnId: String?

    @State private var draftId: String
    @State private var remotePostId: String?
    @State private var expectedVersion: Int?
    @State private var moderationStatus: String?
    @State private var title = ""
    @State private var content = ""
    @State private var summary = ""
    @State private var tagsText = ""
    @State private var selectedCategoryId: String = ""
    @State private var selectedColumnId: String?
    @State private var coverMediaId: String?
    @State private var commentsEnabled = true
    @State private var visibility = "public"
    @State private var authorLimited = false
    @State private var privateUploads = false
    @State private var limitedUploads = false
    @State private var scheduleVersion: Int?
    @State private var isOwner = true
    @State private var mediaUrls: [String: String] = [:]
    @State private var mediaMeta: [String: BBSMediaMetaDTO] = [:]

    @State private var mode: EditorMode = .compose
    @State private var isLoading = true
    @State private var initialized = false
    @State private var finished = false
    @State private var conflict: BBSCreatorPostDetailDTO?
    @State private var showConflict = false
    @State private var isSaving = false
    @State private var isUploadingMedia = false
    @State private var photo: PhotosPickerItem?
    @State private var coverPhoto: PhotosPickerItem?
    @State private var showMetadata = false
    @State private var showVersions = false
    @State private var myColumns: [BBSColumnSummaryDTO] = []
    @State private var errorMessage: String?

    enum EditorMode: String, CaseIterable, Identifiable {
        case compose = "编辑"
        case preview = "预览"
        var id: String { rawValue }
    }

    init(existingPostId: String? = nil, draftId: String? = nil, initialColumnId: String? = nil) {
        self.existingPostId = existingPostId
        self.initialDraftId = draftId
        self.initialColumnId = initialColumnId
        _draftId = State(initialValue: draftId ?? UUID().uuidString)
        _remotePostId = State(initialValue: existingPostId)
        _selectedColumnId = State(initialValue: initialColumnId)
    }

    var body: some View {
        VStack(spacing: 0) {
            Picker("编辑模式", selection: $mode) {
                ForEach(EditorMode.allCases) { item in
                    Text(item.rawValue).tag(item)
                }
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.vertical, BentoSpacing.small)
            .background(palette.canvas.color)

            if let errorMessage {
                BentoErrorBanner(message: errorMessage) {
                    self.errorMessage = nil
                }
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.bottom, BentoSpacing.small)
            }

            if isLoading {
                VStack {
                    BentoSkeletonCard(lines: 6)
                }
                .padding(BentoSpacing.inset)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .background(palette.canvas.color)
            } else if mode == .compose {
                composeBody
            } else {
                articlePreview
            }
        }
        .background(palette.canvas.color)
        .navigationTitle(remotePostId == nil ? "写帖子" : "编辑帖子")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                if isUploadingMedia {
                    ProgressView()
                }
                Button {
                    showMetadata = true
                } label: {
                    Image(systemName: "slider.horizontal.3")
                }
                .accessibilityLabel("文章设置")
                .disabled(isLoading)

                if remotePostId != nil {
                    Button {
                        showVersions = true
                    } label: {
                        Image(systemName: "clock.arrow.circlepath")
                    }
                    .accessibilityLabel("版本历史")
                    .disabled(isLoading || isSaving)
                }

                Menu {
                    Button("保存草稿") { Task { await saveDraft(showFeedback: true) } }
                    Button(scheduleVersion == nil ? "提交发布" : "替换定时计划并立即发布") {
                        Task { await submitPost() }
                    }
                    if moderationStatus == "pending" {
                        Button("撤回审核", role: .destructive) { Task { await withdraw() } }
                    }
                    if remotePostId == nil {
                        Button("丢弃本机草稿", role: .destructive) {
                            finished = true
                            bbs.draftStore.delete(id: draftId)
                            dismiss()
                        }
                    }
                } label: {
                    Text(isSaving ? "处理中…" : "发布")
                        .fontWeight(.semibold)
                }
                .disabled(isLoading || isSaving || isUploadingMedia || photo != nil || coverPhoto != nil)
            }

            ToolbarItemGroup(placement: .keyboard) {
                keyboardToolbar
            }
        }
        .confirmationDialog("云端草稿已更新", isPresented: $showConflict, titleVisibility: .visible) {
            if let conflict {
                Button("继续编辑本机版本") {
                    expectedVersion = conflict.workspaceVersion
                    self.conflict = nil
                    errorMessage = nil
                    persistLocalDraft()
                }
                Button("用云端版本替换本机草稿", role: .destructive) {
                    applyRemoteDetail(conflict)
                    self.conflict = nil
                    errorMessage = nil
                    persistLocalDraft()
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("继续编辑本机版本后，再次保存将以本机内容覆盖云端草稿。")
        }
        .sheet(isPresented: $showMetadata) {
            metadataSheet
        }
        .sheet(isPresented: $showVersions) {
            if let remotePostId {
                BBSVersionHistorySheet(postId: remotePostId, expectedVersion: expectedVersion) { restored in
                    conflict = nil
                    applyRemoteDetail(restored)
                    persistLocalDraft()
                    bbs.showToast("已恢复到所选版本", kind: .success)
                }
            }
        }
        .task {
            await initializeEditor()
        }
        .task(id: photo) {
            guard let photo else { return }
            defer { self.photo = nil }
            await uploadSelectedImage(photo, asCover: false)
        }
        .task(id: coverPhoto) {
            guard let coverPhoto else { return }
            defer { self.coverPhoto = nil }
            await uploadSelectedImage(coverPhoto, asCover: true)
        }
        .onChange(of: draftSnapshot) { before, after in
            // Acknowledgements already persist their link. An old editor must
            // never save its entire snapshot just because the version changed.
            if !before.sameEdits(as: after) { persistLocalDraft() }
        }
    }

    private var composeBody: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                TextField("请输入标题…", text: $title, axis: .vertical)
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(palette.textPrimary.color)
                    .lineLimit(1...3)

                BentoDivider()

                HStack(spacing: BentoSpacing.small) {
                    if let category = bbs.categories.first(where: { $0.id == selectedCategoryId }) {
                        BBSBadge(text: category.name, tone: .accent)
                    }
                    if let coverMediaId, !coverMediaId.isEmpty {
                        BBSBadge(text: "已设封面", tone: .success)
                    }
                    if let status = BBSFormatters.moderationLabel(moderationStatus) {
                        BBSBadge(text: status, tone: moderationStatus == "rejected" ? .danger : .warning)
                    }
                    Spacer()
                    PhotosPicker(selection: $photo, matching: .images) { [accent = palette.accent.color] in
                        Label("插图", systemImage: "photo.badge.plus")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(accent)
                    }
                    .disabled(isUploadingMedia)
                }

                TextEditor(text: $content)
                    .font(.body)
                    .foregroundStyle(palette.textPrimary.color)
                    .scrollContentBackground(.hidden)
                    .frame(minHeight: 380)
                    .overlay(alignment: .topLeading) {
                        if content.isEmpty {
                            Text("开始写作… 支持 Markdown 语法与图片上传")
                                .font(.body)
                                .foregroundStyle(palette.textMuted.color)
                                .padding(.top, 8)
                                .padding(.leading, 5)
                                .allowsHitTesting(false)
                        }
                    }
            }
            .padding(BentoSpacing.inset)
            .frame(maxWidth: 820, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively)
    }

    private var keyboardToolbar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 14) {
                toolbarButton("H2") { insertSnippet("\n## ") }
                toolbarButton("B") { insertSnippet("**粗体**") }
                toolbarButton("I") { insertSnippet("*斜体*") }
                toolbarButton("引用") { insertSnippet("\n> ") }
                toolbarButton("代码") { insertSnippet("\n```\n\n```\n") }
                toolbarButton("列表") { insertSnippet("\n- ") }
                toolbarButton("链接") { insertSnippet("[链接文字](https://)") }
                PhotosPicker(selection: $photo, matching: .images) {
                    Label("图片", systemImage: "photo")
                        .font(.caption.weight(.medium))
                }
                .disabled(isUploadingMedia)
            }
        }
    }

    private var metadataSheet: some View {
        NavigationStack {
            BentoPage("文章设置") {
                BentoCard {
                    Text("分区").bentoType(.sectionLabel)
                    Picker("分区", selection: $selectedCategoryId) {
                        ForEach(bbs.categories) { cat in
                            Text(cat.name).tag(cat.id)
                        }
                    }
                    .pickerStyle(.menu)

                    if !myColumns.isEmpty {
                        BentoDivider()
                        Text("所属专栏").bentoType(.sectionLabel)
                        Picker("专栏", selection: Binding(
                            get: { selectedColumnId ?? "" },
                            set: { selectedColumnId = $0.isEmpty ? nil : $0 }
                        )) {
                            Text("不加入专栏").tag("")
                            ForEach(myColumns) { col in
                                Text(col.name).tag(col.id)
                            }
                        }
                        .pickerStyle(.menu)
                    }

                    BentoDivider()
                    Text("标签（用逗号分隔）").bentoType(.sectionLabel)
                    TextField("例如：摄影, 教程, 讨论", text: $tagsText)

                    BentoDivider()
                    Text("摘要（可选）").bentoType(.sectionLabel)
                    TextField("简短概括文章内容…", text: $summary, axis: .vertical)
                        .lineLimit(2...4)
                }

                BentoCard {
                    Text("封面与选项").bentoType(.sectionLabel)
                    coverPreview
                    PhotosPicker(selection: $coverPhoto, matching: .images) { [hasCover = coverMediaId != nil] in
                        Label(hasCover ? "更换封面图" : "上传封面图", systemImage: "photo")
                    }
                    .disabled(isUploadingMedia)
                    BentoDivider()
                    Toggle("允许评论", isOn: $commentsEnabled)
                    BentoDivider()
                    Picker("可见性", selection: $visibility) {
                        Text("公开").tag("public")
                        Text("仅粉丝").tag("followers")
                        Text("仅关注").tag("following")
                        Text("仅自己").tag("private")
                    }
                    .pickerStyle(.segmented)
                    .disabled(!isOwner)
                    if isOwner {
                        Toggle("限制查看本文", isOn: $authorLimited)
                        Text("跳过本文审核，打开前会有提醒。仅自己可见时也会提醒，不修改已上传图片。").bentoType(.caption)
                    }
                    BentoDivider()
                    Text("接下来上传的插图和封面").bentoType(.sectionLabel)
                    BBSMediaAccessOptions(privateFile: $privateUploads, limited: $limitedUploads)
                }
            }
            .navigationTitle("文章设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") {
                        persistLocalDraft()
                        showMetadata = false
                    }
                }
            }
        }
    }

    private func toolbarButton(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.caption.weight(.semibold))
                .foregroundStyle(palette.textPrimary.color)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func insertSnippet(_ snippet: String) {
        content += snippet
    }

    private var parsedTags: [String] {
        tagsText
            .split { $0 == "," || $0 == "，" }
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
    }

    // MARK: - Lifecycle & Persistence

    private func initializeEditor() async {
        guard !initialized else { return }
        initialized = true
        defer { isLoading = false }
        bbs.draftStore.reload()
        let local = initialDraftId.flatMap { bbs.draftStore.draft(id: $0) }
            ?? existingPostId.flatMap { bbs.draftStore.draft(remotePostId: $0) }
        if let local { applyLocalDraft(local) }

        if bbs.categories.isEmpty { await bbs.loadBootstrap(force: false) }
        if selectedCategoryId.isEmpty, let first = bbs.categories.first?.id {
            selectedCategoryId = first
        }
        if session.isSignedIn {
            myColumns = (try? await bbs.creator.listColumns().data) ?? []
        }
        if let remotePostId, session.isSignedIn {
            do {
                let detail = try await bbs.creator.getPostDetail(remotePostId)
                guard detail.id == remotePostId else { throw BBSLocalDraft.DraftError.invalidResponse }
                isOwner = detail.isOwner
                scheduleVersion = detail.scheduleVersion
                if let latest = bbs.draftStore.localForReload(id: draftId, detail: detail) {
                    applyLocalDraft(latest)
                    guard (latest.expectedVersion ?? -1) <= detail.workspaceVersion else { return }
                    mediaUrls = detail.mediaUrls
                    mediaMeta = detail.mediaMeta
                    moderationStatus = detail.moderationStatus
                    if latest.expectedVersion != detail.workspaceVersion {
                        conflict = detail
                        errorMessage = "云端版本与本机不同。已保留本机草稿，保存前请选择版本。"
                    }
                } else if local == nil {
                    applyRemoteDetail(detail)
                }
            } catch {
                errorMessage = BBSErrorMapper.friendlyMessage(for: error)
            }
        }
    }

    private func applyLocalDraft(_ draft: BBSLocalDraft) {
        draftId = draft.id
        remotePostId = draft.remotePostId
        expectedVersion = draft.expectedVersion
        title = draft.title
        content = draft.content
        summary = draft.summary
        tagsText = draft.tags.joined(separator: ", ")
        if let cat = draft.categoryId, !cat.isEmpty { selectedCategoryId = cat }
        selectedColumnId = draft.columnId
        coverMediaId = draft.coverMediaId
        commentsEnabled = draft.commentsEnabled
        visibility = draft.visibility
        authorLimited = draft.authorLimited ?? false
        limitedUploads = draft.limitedUploads ?? false
        privateUploads = draft.privateUploads ?? false
    }

    private func applyRemoteDetail(_ detail: BBSCreatorPostDetailDTO) {
        remotePostId = detail.id
        expectedVersion = detail.workspaceVersion
        moderationStatus = detail.moderationStatus
        title = detail.draft?.title ?? detail.title
        content = detail.draft?.content ?? detail.content
        summary = detail.draft?.summary ?? detail.summary ?? ""
        tagsText = (detail.draft?.tags ?? detail.tags).joined(separator: ", ")
        if let cat = detail.draft?.categoryId ?? detail.category?.id, !cat.isEmpty {
            selectedCategoryId = cat
        }
        selectedColumnId = detail.column?.id
        coverMediaId = detail.draft?.coverMediaId ?? detail.coverMediaId
        commentsEnabled = detail.commentsEnabled
        visibility = detail.draftVisibility
        isOwner = detail.isOwner
        scheduleVersion = detail.scheduleVersion
        authorLimited = detail.draftAuthorLimited
        mediaUrls = detail.mediaUrls
        mediaMeta = detail.mediaMeta
    }

    private var draftSnapshot: BBSLocalDraft {
        BBSLocalDraft(
            id: draftId, remotePostId: remotePostId, expectedVersion: expectedVersion,
            title: title, content: content, summary: summary, tags: parsedTags,
            categoryId: selectedCategoryId.isEmpty ? nil : selectedCategoryId,
            columnId: selectedColumnId, coverMediaId: coverMediaId,
            commentsEnabled: commentsEnabled, visibility: visibility,
            authorLimited: isOwner ? authorLimited : nil, limitedUploads: limitedUploads, privateUploads: privateUploads,
            updatedAt: .distantPast
        )
    }

    private func persistLocalDraft() {
        guard !isLoading, !finished else { return }
        if remotePostId != nil, expectedVersion == nil, title.isEmpty, content.isEmpty { return }
        bbs.draftStore.save(draftSnapshot)
    }

    private static func rawID(_ value: String) -> String {
        value.hasPrefix("med_") ? String(value.dropFirst(4)) : value
    }

    private func needsConfirmation(_ id: String) -> Bool {
        let info = mediaMeta[Self.rawID(id)]
        return info?.display == "WARN_IMAGE" || info?.accessState == "WARNING"
    }

    @ViewBuilder
    private func imageWarning(_ id: String) -> some View {
        if let warning = mediaMeta[id] {
            Text(warning.warningMessage ?? "这张图片已设为限制查看。").bentoType(.caption)
            Button("确认查看图片 · \(id.suffix(6))") {
                guard let url = bbs.endpoints.resolveMediaURL(mediaUrls[id]),
                      bbs.creator.http.reviewSession.confirm(url, challenge: warning.warningChallenge) else {
                    errorMessage = "图片确认已失效，请保存草稿并重新打开。"
                    return
                }
                mediaMeta.removeValue(forKey: id)
            }
            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
        }
    }

    @ViewBuilder
    private var coverPreview: some View {
        if let coverMediaId {
            let id = Self.rawID(coverMediaId)
            if needsConfirmation(id) {
                imageWarning(id)
            } else if let url = bbs.endpoints.resolveMediaURL(mediaUrls[id]) {
                BentoAsyncImage(url: url, contentMode: .fit)
                    .aspectRatio(16 / 9, contentMode: .fit)
                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
            }
        }
    }

    private var articlePreview: some View {
        let hidden = mediaMeta.keys.filter { needsConfirmation($0) }.sorted()
        let markdown = BBSMediaResolver.resolveMarkdown(
            content, mediaUrls: mediaUrls.filter { !needsConfirmation($0.key) }, endpoints: bbs.endpoints)
        return ScrollView {
            VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                Text(title).font(.title2.weight(.semibold))
                coverPreview
                ForEach(hidden, id: \.self) { id in
                    if id != coverMediaId.map(Self.rawID) && content.contains(id) {
                        imageWarning(id)
                    }
                }
                BentoMarkdownView(markdown, endpoints: bbs.endpoints)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(BentoSpacing.inset)
        }
    }

    // MARK: - Off-MainActor Image Processing & Real Upload

    private func uploadSelectedImage(_ item: PhotosPickerItem, asCover: Bool) async {
        guard session.isSignedIn else {
            errorMessage = "请先登录后再上传图片。"
            return
        }
        isUploadingMedia = true
        errorMessage = nil
        defer { isUploadingMedia = false }
        do {
            guard let rawData = try await item.loadTransferable(type: Data.self) else {
                errorMessage = "无法读取所选图片，请重试。"
                return
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                Self.prepareJPEG(from: rawData, maxPixelSize: asCover ? 1600 : 1280, quality: 0.82)
            }.value
            guard let prepared else {
                errorMessage = "图片解码失败，请更换格式后重试。"
                return
            }
            try Task.checkCancellation()
            let uploaded = try await bbs.creator.uploadMedia(
                fileName: prepared.fileName,
                mimeType: prepared.mimeType,
                data: prepared.data, privateFile: privateUploads, authorLimited: limitedUploads
            )
            let id = uploaded.rawId.isEmpty ? Self.rawID(uploaded.id) : uploaded.rawId
            mediaUrls[id] = uploaded.url
            mediaMeta[id] = BBSMediaMetaDTO(upload: uploaded)
            if asCover {
                coverMediaId = uploaded.id
                bbs.showToast("封面已上传", kind: .success)
            } else {
                let md = "\n![](\(uploaded.resolvedMarkdownLink))\n"
                content += md
                bbs.showToast("图片已插入", kind: .success)
            }
        } catch {
            if !Task.isCancelled {
                errorMessage = BBSErrorMapper.friendlyMessage(for: error)
            }
        }
    }

    nonisolated private static func prepareJPEG(
        from data: Data,
        maxPixelSize: CGFloat,
        quality: CGFloat
    ) -> (data: Data, mimeType: String, fileName: String)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                  kCGImageSourceCreateThumbnailFromImageAlways: true,
                  kCGImageSourceCreateThumbnailWithTransform: true,
                  kCGImageSourceThumbnailMaxPixelSize: maxPixelSize
              ] as CFDictionary),
              let jpeg = UIImage(cgImage: image).jpegData(compressionQuality: quality) else {
            return nil
        }
        return (jpeg, "image/jpeg", "bbs-\(UUID().uuidString.prefix(8)).jpg")
    }

    // MARK: - Save / Submit / Withdraw

    @discardableResult
    private func saveDraft(showFeedback: Bool) async -> BBSLocalDraft? {
        guard !isSaving, !isLoading else { return nil }
        persistLocalDraft()
        let trimmedTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard session.isSignedIn else {
            if showFeedback { bbs.showToast("已保存到本机草稿", kind: .success) }
            return nil
        }
        if conflict != nil {
            showConflict = true
            return nil
        }
        guard session.signedInUserID == bbs.currentUserID else { return nil }
        let generation = session.sessionGeneration
        guard !trimmedTitle.isEmpty else {
            errorMessage = "请先填写文章标题。"
            return nil
        }
        guard let submitted = bbs.draftStore.draft(id: draftId), submitted.categoryId != nil else {
            errorMessage = "未能加载社区分区，请稍后重试。"
            return nil
        }
        isSaving = true
        errorMessage = nil
        defer { isSaving = false }
        do {
            let result = try await submitted.saveRemote(
                create: { try await bbs.creator.createPost($0) },
                update: { id, request in
                    guard session.signedInUserID == bbs.currentUserID,
                          generation == session.sessionGeneration else { throw CancellationError() }
                    return try await bbs.creator.updatePost(id, request: request)
                },
                linked: { detail in
                    bbs.draftStore.link(detail, to: submitted.id)
                    remotePostId = detail.id
                    expectedVersion = detail.workspaceVersion
                    scheduleVersion = detail.scheduleVersion
                    moderationStatus = detail.moderationStatus
                    mediaUrls.merge(detail.mediaUrls) { _, new in new }
                    mediaMeta.merge(detail.mediaMeta) { _, new in new }
                }
            )
            guard generation == session.sessionGeneration,
                  submitted.sameEdits(as: draftSnapshot),
                  let current = bbs.draftStore.draft(id: submitted.id),
                  current.remotePostId == result.id, current.expectedVersion == result.workspaceVersion,
                  current.editRevision == submitted.editRevision else {
                errorMessage = "保存期间有新编辑，请再次保存后提交。"
                return nil
            }
            if showFeedback { bbs.showToast("草稿已保存", kind: .success) }
            return current
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
            return nil
        }
    }

    private func submitPost() async {
        guard session.isSignedIn else {
            await session.signIn()
            return
        }
        guard !content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            errorMessage = "请先填写文章正文。"
            return
        }
        let generation = session.sessionGeneration
        guard let saved = await saveDraft(showFeedback: false), let postID = saved.remotePostId,
              generation == session.sessionGeneration, session.signedInUserID == bbs.currentUserID,
              saved.sameEdits(as: draftSnapshot) else { return }
        isSaving = true
        defer { isSaving = false }
        do {
            guard let version = saved.expectedVersion else { throw BBSLocalDraft.DraftError.invalidResponse }
            let res = try await bbs.creator.articleAction(postID, .init(
                action: .submit, expectedVersion: version, replaceVersion: scheduleVersion,
                authorLimited: saved.authorLimited
            ))
            guard generation == session.sessionGeneration, res.postID == postID else {
                errorMessage = "未确认发布结果，已保留本机草稿。"
                return
            }
            guard saved.sameEdits(as: draftSnapshot), bbs.draftStore.deleteSubmitted(saved) else {
                errorMessage = "上一版本已提交，已保留后续编辑。"
                return
            }
            finished = true
            bbs.showToast(res.publicationLabel, kind: res.publicationState == "WAIT_REVIEW" ? .info : .success)
            dismiss()
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func withdraw() async {
        guard let remotePostId else { return }
        isSaving = true
        defer { isSaving = false }
        do {
            try await bbs.creator.withdrawSubmission(remotePostId)
            moderationStatus = nil
            bbs.showToast("已撤回审核", kind: .success)
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}

// MARK: - Version History Sheet

private struct BBSVersionHistorySheet: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    let postId: String
    let expectedVersion: Int?
    let onRestore: (BBSCreatorPostDetailDTO) -> Void

    @State private var versions: [BBSPostVersionDTO] = []
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            BentoListPage("版本历史") {
                if isLoading {
                    BentoSkeletonCard(lines: 3)
                } else if let errorMessage {
                    BentoErrorState(message: errorMessage) { Task { await load() } }
                } else if versions.isEmpty {
                    BentoEmptyState(symbol: "clock", title: "暂无历史版本", message: "保存并发布后会记录可回滚的版本。")
                } else {
                    ForEach(versions) { version in
                        BentoCard {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("v\(version.revisionNo) · \(version.title)").bentoType(.cardTitle)
                                    if let date = version.publishedAt {
                                        Text(IgngFormatters.fullDateTime(date)).bentoType(.meta)
                                    }
                                }
                                Spacer()
                                Button("恢复") {
                                    Task { await restore(version.revisionNo) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                }
            }
            .navigationTitle("版本历史")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { Button("关闭") { dismiss() } }
            }
            .task { await load() }
        }
    }

    private func load() async {
        isLoading = true; errorMessage = nil
        defer { isLoading = false }
        do { versions = try await bbs.creator.listVersions(postId).data } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func restore(_ revisionNo: Int) async {
        do {
            let restored = try await bbs.creator.restoreVersion(postId, revisionNo: revisionNo, expectedVersion: expectedVersion)
            onRestore(restored)
            dismiss()
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }
}
#endif
