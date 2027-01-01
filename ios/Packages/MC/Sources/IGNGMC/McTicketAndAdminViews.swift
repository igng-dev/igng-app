#if os(iOS)
import IGNGCore
import PhotosUI
import SwiftUI
import UIKit

private enum McTicketPhotoHelper {
    nonisolated static func downsampleJPEG(_ data: Data) -> Data? {
        guard let image = UIImage(data: data) else { return nil }
        let maxDim: CGFloat = 1600
        let size = image.size
        let scale = min(1, maxDim / max(size.width, size.height))
        let targetSize = CGSize(width: size.width * scale, height: size.height * scale)
        let renderer = UIGraphicsImageRenderer(size: targetSize)
        let resized = renderer.image { _ in
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
        return resized.jpegData(compressionQuality: 0.82)
    }
}

private struct McTicketPhotoPicker: View {
    let repository: McTicketRepository
    @Binding var upload: McTicketUpload<PhotosPickerItem>
    @Binding var attachments: [McUploadedMediaDTO]

    var body: some View {
        let label = upload.attempt == nil ? "添加图片 (\(attachments.count))" : "上传中…"
        VStack(alignment: .leading) {
            PhotosPicker(selection: Binding(
                get: { upload.item },
                set: { if let item = $0 { upload.select(item) } }
            ), matching: .images) {
                Label(label, systemImage: "photo.badge.plus")
                    .font(.caption.weight(.medium))
            }
            .disabled(!upload.canSubmit)

            if upload.canSubmit, !attachments.isEmpty {
                Button("移除最后一张") { _ = attachments.popLast() }
                    .font(.caption)
            }
            if let error = upload.error, let item = upload.item {
                Text(error).bentoType(.caption)
                HStack {
                    Button("重试") { upload.select(item) }
                    Button("移除") { upload = .init() }
                }
            }
        }
        .task(id: upload.attempt) { [attempt = upload.attempt] in
            guard let attempt, attempt == upload.attempt, let item = upload.item else { return }
            do {
                guard let raw = try await item.loadTransferable(type: Data.self) else {
                    throw URLError(.cannotDecodeRawData)
                }
                let compressed = await Task.detached(priority: .userInitiated) {
                    McTicketPhotoHelper.downsampleJPEG(raw)
                }.value
                guard let jpeg = compressed else { throw URLError(.cannotDecodeContentData) }
                try Task.checkCancellation()
                let result = try await repository.uploadAttachment(
                    fileName: "ticket_\(attempt.uuidString).jpg", mimeType: "image/jpeg", data: jpeg
                )
                try Task.checkCancellation()
                guard !result.id.isEmpty else { throw URLError(.badServerResponse) }
                if upload.finish(attempt) { attachments.append(result) }
            } catch {
                upload.fail(attempt, message: Task.isCancelled ? "上传已取消" : McErrorMapper.message(for: error))
            }
        }
    }
}

// MARK: - Ticket Detail & Reply + Image Upload + ETag Edit

public struct McTicketDetailView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let ticketID: Int
    let context: McTicketContext

    private var operations: McTicketOperations {
        McTicketOperations(id: ticketID, context: context, explore: services.explore,
                           personal: services.ticket, admin: services.admin)
    }

    @State private var detail: McTicketDetailDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    @State private var replyText = ""
    @State private var upload = McTicketUpload<PhotosPickerItem>()
    @State private var pendingAttachments: [McUploadedMediaDTO] = []
    @State private var sendingReply = false
    @State private var actionFeedback: String?

    @State private var showEditSheet = false
    @State private var editing: McTicketMessageDTO?
    @State private var history: [McTicketMessageDTO] = []
    @State private var nextPage: Int? = 1
    @State private var paging = false
    @State private var request = UUID()

    public var body: some View {
        McSubpageScaffold(
            title: detail.map { "#\($0.id) \($0.title)" } ?? "工单 #\((ticketID))",
            subtitle: detail.map { "\($0.typeLabel) · \($0.statusLabel)" },
            onRefresh: { await load() },
            trailing: {
                if context.canRespond, let detail, detail.canEdit {
                    Button("编辑") {
                        showEditSheet = true
                    }
                    .bentoType(.badge)
                    .foregroundStyle(palette.accent.color)
                }
            }
        ) {
            if let actionFeedback {
                BentoCard(soft: true) {
                    Text(actionFeedback).bentoType(.caption).foregroundStyle(palette.accent.color)
                }
            }

            if loading && detail == nil {
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, detail == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let detail {
                BentoCard {
                    HStack {
                        McBadge(detail.statusLabel, tone: detail.isClosed ? .neutral : .success)
                        McBadge(detail.typeLabel, tone: .accent)
                        if let srv = detail.serverName { McBadge(srv, tone: .neutral) }
                        Spacer(minLength: 0)
                    }
                    if let creator = detail.creator?.displayName {
                        Text("发起人 · \(creator)  \(IgngFormatters.shortDateTime(detail.createdAt))").bentoType(.caption)
                    }
                    if context.canRespond {
                        DisclosureGroup("工单权限") {
                            Text("查看 · \(detail.accessPolicy.view.summary)")
                            Text("参与 · \(detail.accessPolicy.participate.summary)")
                            Text("管理 · \(detail.accessPolicy.manage.summary)")
                        }.bentoType(.caption)
                    }
                    if !detail.targets.isEmpty {
                        Text("关联角色：\(detail.targets.compactMap(\.mcUsername).joined(separator: "、"))")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                    if context.canRespond, let code = detail.caseCode, services.bootstrapStore.allows(.discipline) {
                        McRouteLink(route: .dossier(code, admin: true)) { Text("查看关联案件 \(code)") }
                    } else if context.canRespond, detail.canCreateDisciplineCase == true, services.bootstrapStore.allows(.handleCases) {
                        McRouteLink(route: .createCase(ticketID: detail.id)) { Label("转为裁决案件", systemImage: "scale.3d") }
                    }
                    if context.canRespond, detail.canClose || detail.canReopen {
                        HStack {
                            if detail.canClose && !detail.isClosed {
                                Button("结单") {
                                    Task { await setClosed(true) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                            if detail.canReopen && detail.isClosed {
                                Button("重新开启") {
                                    Task { await setClosed(false) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                }

                if context.canRespond, detail.truncatedMessages, nextPage != nil {
                    Button(paging ? "正在读取…" : "加载历史消息（已加载 \(history.count) 条）") {
                        Task { await loadHistory() }
                    }.disabled(paging)
                }
                let loadedIDs = Set(history.map(\.id))
                ForEach(history + detail.messages.filter { !loadedIDs.contains($0.id) }) { msg in
                    BentoCard(soft: msg.isAdmin) {
                        HStack {
                            Text(msg.authorName).bentoType(.bodyMedium)
                            if msg.isAdmin { McBadge(McAdminRole.fromWire(msg.authorRole)?.label ?? "管理员", tone: .accent) }
                            if let authorID = msg.author?.id, authorID == detail.creator?.id { McBadge("发起人") }
                            Spacer()
                            if let ts = msg.createdAt {
                                Text(IgngFormatters.shortDateTime(ts))
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                        Text(msg.content).bentoType(.body).textSelection(.enabled)
                        if context.canRespond, (msg.isMine == true && !detail.isClosed) || (msg.editCount ?? 0) > 0 {
                            Button((msg.editCount ?? 0) > 0 ? "已编辑 \(msg.editCount ?? 0) 次 · 查看历史" : "编辑消息") { editing = msg }
                                .bentoType(.caption)
                        }
                        ForEach(msg.attachments) { att in
                            if let url = services.ticket.http.endpoints.resolveMediaURL(att.url ?? services.ticket.http.endpoints.mediaContentURL(mediaID: att.id)) {
                                if att.contentType?.hasPrefix("image/") != false {
                                    BentoAsyncImage(url: url, contentMode: .fit)
                                    .frame(maxWidth: 260, maxHeight: 180)
                                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                                }
                                Link(att.contentType?.hasPrefix("video/") == true ? "播放视频" : "打开附件", destination: url)
                            }
                        }
                    }
                }

                if context.canRespond, detail.canReply {
                    BentoCard {
                        Text("回复工单").bentoType(.cardTitle)
                        TextEditor(text: $replyText)
                            .disabled(sendingReply)
                            .frame(minHeight: 84)
                            .padding(6)
                            .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))

                        if !pendingAttachments.isEmpty {
                            Text("已上传附件：\(pendingAttachments.count) 个")
                                .bentoType(.caption)
                                .foregroundStyle(palette.success.color)
                        }

                        HStack {
                            if context.supportsAttachments {
                                McTicketPhotoPicker(repository: services.ticket, upload: $upload, attachments: $pendingAttachments)
                                    .disabled(sendingReply)
                            }
                            Spacer()

                            Button(sendingReply ? "发送中…" : "发送回复") {
                                Task { await sendReply() }
                            }
                            .buttonStyle(BentoButtonStyle(compact: true))
                            .disabled(sendingReply || !upload.canSubmit || replyText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                }
            }
        }
        .task { await load() }
        .sheet(isPresented: $showEditSheet) {
            if let detail {
                McEditTicket(operations: operations, original: detail) { updated in
                    self.detail = updated
                    invalidateHistory()
                    services.changes.tickets = UUID()
                }
            }
        }
        .sheet(item: $editing) { message in
            McMessageEditor(operations: operations, message: message,
                allowEdit: message.isMine == true && detail?.isClosed == false) {
                    services.changes.tickets = UUID()
                    await load()
                }
        }
    }

    private func invalidateHistory() {
        request = UUID()
        history = []
        nextPage = 1
        paging = false
    }

    private func loadHistory() async {
        guard let page = nextPage, !paging else { return }
        let current = request
        paging = true
        defer { if current == request { paging = false } }
        do {
            let value = try await operations.history(page: page)
            guard request == current else { return }
            var ids = Set(history.map(\.id))
            history += value.data.filter { ids.insert($0.id).inserted }
            nextPage = page < value.pagination.totalPages ? page + 1 : nil
        } catch { actionFeedback = McErrorMapper.message(for: error) }
    }

    private func sendReply() async {
        let trimmed = replyText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard context.canRespond, !sendingReply, upload.canSubmit, !trimmed.isEmpty else { return }
        sendingReply = true
        defer { sendingReply = false }
        do {
            try await operations.reply(trimmed, attachments: pendingAttachments.map(\.id))
            replyText = ""
            pendingAttachments = []
            services.changes.tickets = UUID()
            await load()
        } catch {
            actionFeedback = McErrorMapper.message(for: error)
        }
    }

    private func setClosed(_ closed: Bool) async {
        do {
            detail = try await operations.setClosed(closed)
            invalidateHistory()
            services.changes.tickets = UUID()
        } catch {
            actionFeedback = McErrorMapper.message(for: error)
        }
    }

    private func load() async {
        invalidateHistory()
        let current = request
        loading = detail == nil
        errorMessage = nil
        do {
            let result = try await operations.detail()
            guard current == request else { return }
            detail = result
            actionFeedback = nil
        } catch {
            guard current == request else { return }
            detail = nil
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

// MARK: - Create Ticket (Options, Player Search, Attachments, Draft Persistence)

public struct McCreateTicketView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.bentoPalette) private var palette

    let services: McServices
    let initialServerID: Int?

    @State private var options: McTicketOptionsResponse?
    @State private var draft = McTicketDraft()

    private var edits: Binding<McTicketDraft> {
        Binding(get: { draft }, set: { updated in
            guard restored, draft != updated else { return }
            draft = updated
            draft.revision = UUID()
            draft.savedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
            draft.serverScope = draft.serverID == nil ? "all" : "specific"
            services.localStore.saveTicketDraft(draft)
        })
    }

    @State private var restored = false
    @State private var playerQuery = ""
    @State private var playerSuggestions: [McTicketPlayerOption] = []

    @State private var upload = McTicketUpload<PhotosPickerItem>()
    @State private var submitting = false
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "创建工单", subtitle: "自动保存本地草稿") {
            if let errorMessage {
                BentoErrorBanner(message: errorMessage, onDismiss: { self.errorMessage = nil })
            }

            BentoCard {
                Text("工单类型与服务器").bentoType(.cardTitle)
                let types = options?.typesList ?? ["feedback", "report", "appeal"]
                Picker("类型", selection: edits.type) {
                    ForEach(types, id: \.self) { t in
                        Text(McTicketLabels.typeLabel(t)).tag(t)
                    }
                }
                .pickerStyle(.segmented)

                if let servers = options?.servers, !servers.isEmpty {
                    Picker("关联服务器", selection: edits.serverID) {
                        Text("全服").tag(Optional<String>.none)
                        ForEach(servers) { srv in
                            Text(srv.name).tag(Optional(srv.v1ID))
                        }
                    }
                }
            }

            if draft.type == "appeal" { McAppealGuide(services: services) }
            BentoCard {
                Text("权限分配").bentoType(.cardTitle)
                McPolicyEditor(policy: Binding(get: { draft.accessPolicy ?? .staff },
                    set: { edits.wrappedValue.accessPolicy = $0 }), manage: true, hasTargets: !draft.targets.isEmpty)
            }

            BentoCard {
                Text("标题与内容").bentoType(.cardTitle)
                TextField("简明描述问题或诉求", text: edits.title)
                    .padding(10)
                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))

                TextEditor(text: edits.content)
                    .frame(minHeight: 140)
                    .padding(6)
                    .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
            }

            BentoCard {
                Text("关联 MC 玩家（可选）").bentoType(.cardTitle)
                McSearchField($playerQuery, placeholder: "输入玩家名添加关联…")
                ForEach(playerSuggestions) { p in
                    Button("+ \(p.username)") {
                        if !draft.targets.contains(p.username) { edits.wrappedValue.targets.append(p.username) }
                        playerQuery = ""
                        playerSuggestions = []
                    }
                    .bentoType(.caption)
                }
                if !draft.targets.isEmpty {
                    ForEach(draft.targets, id: \.self) { name in
                        Button("移除 \(name)") { edits.wrappedValue.targets.removeAll { $0 == name } }
                    }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)
                }
            }

            BentoCard {
                HStack {
                    McTicketPhotoPicker(
                        repository: services.ticket,
                        upload: $upload,
                        attachments: Binding(get: { draft.attachments ?? [] }, set: { edits.wrappedValue.attachments = $0 })
                    )
                    .disabled(submitting)
                    Spacer()
                    Button(submitting ? "提交中…" : "提交工单") {
                        Task { await submit() }
                    }
                    .buttonStyle(BentoButtonStyle(compact: true))
                    .disabled(!canSubmit)
                }
            }
        }
        .task {
            if !restored {
                restored = true
                if let saved = services.localStore.readTicketDraft() {
                    draft = saved
                    if draft.draftID == nil { draft.draftID = UUID() }
                } else if let initialServerID {
                    draft.serverID = V1ID.format(prefix: "srv", id: initialServerID)
                    draft.serverScope = "specific"
                }
            }
            options = try? await services.ticket.fetchOptions()
        }
        .task(id: playerQuery) {
            guard playerQuery.trimmingCharacters(in: .whitespacesAndNewlines).count >= 2 else {
                playerSuggestions = []
                return
            }
            let query = playerQuery
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            let results = (try? await services.ticket.searchPlayers(query: query)) ?? []
            if !Task.isCancelled, playerQuery == query { playerSuggestions = results }
        }
    }

    private var canSubmit: Bool {
        restored && !submitting && upload.canSubmit
            && draft.accessPolicy?.error(hasTargets: !draft.targets.isEmpty) == nil
            && !draft.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && !draft.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private func submit() async {
        guard canSubmit else { return }
        let submitted = draft
        services.localStore.saveTicketDraft(submitted)
        submitting = true
        errorMessage = nil
        defer { submitting = false }
        do {
            _ = try await services.ticket.createTicket(
                McCreateTicketPayload(
                    title: submitted.title.trimmingCharacters(in: .whitespacesAndNewlines),
                    content: submitted.content.trimmingCharacters(in: .whitespacesAndNewlines),
                    ticketType: submitted.type,
                    serverScope: submitted.serverID == nil ? "all" : "specific",
                    serverID: submitted.serverID,
                    targets: submitted.targets,
                    attachmentIDs: submitted.attachments?.map(\.id) ?? [],
                    accessPolicy: submitted.accessPolicy
                )
            )
            services.changes.tickets = UUID()
            if draft == submitted {
                services.localStore.clearTicketDraft(ifMatching: submitted)
                dismiss()
            } else {
                errorMessage = "已提交先前版本，当前编辑仍保留为草稿。"
            }
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
    }
}

extension McTicketOptionsResponse {
    var typesList: [String] {
        ticketTypes.isEmpty ? ["feedback", "report", "appeal"] : ticketTypes
    }
}

// Each panel owns its request. A slow or failed secondary API must not hide the
// other panels, and a response for a previous query must not replace this one.
struct AdminList<Value: Sendable, Content: View>: View {
    let refreshID: UUID
    let load: () async throws -> Value
    @ViewBuilder let content: (Value) -> Content
    @State private var result: Result<Value, Error>?
    @State private var retryID = UUID()

    var body: some View {
        Group {
            switch result {
            case .success(let value):
                content(value)
            case .failure(let error):
                BentoErrorState(error: error) { retryID = UUID() }
            case nil:
                BentoSkeletonCard(lines: 3)
            }
        }
        .task(id: [refreshID, retryID]) {
            result = nil
            do {
                let value = try await load()
                if !Task.isCancelled { result = .success(value) }
            } catch {
                if !Task.isCancelled { result = .failure(error) }
            }
        }
    }
}

struct HistorianReports: View {
    let repository: McAdminRepository
    let reports: McHistorianListResponse
    @State private var selected: McHistorianItemDTO?
    @State private var runID: String?

    var body: some View {
        if reports.items.isEmpty {
            BentoEmptyState(symbol: "doc.text", title: "还没有服务器观察周报")
        }
        ForEach(reports.items) { report in
            Button { runID = nil; selected = report } label: {
                BentoCard {
                    HStack {
                        let name = reports.servers.first { $0.serverID == report.serverID }?.serverName
                        Text("\(name ?? report.serverID) · \(report.periodStart)").bentoType(.cardTitle)
                        Spacer()
                        McBadge(report.status ?? report.periodKind,
                                tone: ["succeeded", "completed"].contains(report.status ?? "") ? .success : .neutral)
                    }
                    if let title = report.title, !title.isEmpty { Text(title).bentoType(.body).lineLimit(3) }
                }
            }
            .buttonStyle(BentoCardButtonStyle())
        }
        .sheet(item: $selected) { report in
            NavigationStack {
                ScrollView {
                    VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                        AdminList(refreshID: reportRequestID) {
                            try await repository.fetchHistorianDetail(id: report.id, run: runID)
                        } content: { response in
                            if let runs = response.runs, !runs.isEmpty {
                                Picker("版本", selection: $runID) {
                                    Text("当前版本").tag(String?.none)
                                    ForEach(runs, id: \.runID) { run in
                                        Text("\(IgngFormatters.shortDateTime(run.createdAt)) · \(run.status ?? "—")").tag(Optional(run.runID))
                                    }
                                }.onChange(of: runID) { reportRequestID = UUID() }
                            }
                            if let run = response.run {
                                if let summary = run.summary, !summary.isEmpty { Text(summary).bentoType(.body) }
                                if !run.observations.isEmpty {
                                    Text("关键观察项").bentoType(.sectionTitle)
                                    ForEach(Array(run.observations.enumerated()), id: \.offset) { _, observation in
                                        BentoCard {
                                            Text(observation.title ?? observation.category ?? "观察").bentoType(.cardTitle)
                                            Text(observation.detail ?? observation.summary ?? "").bentoType(.body)
                                        }
                                    }
                                }
                                if let markdown = run.markdown, !markdown.isEmpty { BentoMarkdownView(markdown) }
                                if let error = run.error { BentoErrorBanner(message: error) }
                            } else {
                                BentoEmptyState(symbol: "doc.text", title: "暂无周报内容")
                            }
                        }
                    }
                    .padding(BentoSpacing.inset)
                }
                .navigationTitle(report.title ?? "周报 \(report.periodStart)")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("关闭") { selected = nil } } }
            }
        }
    }

    @State private var reportRequestID = UUID()
}
#endif
