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

private enum McTicketRelationFilter: String, CaseIterable, Identifiable {
    case all = "all"
    case mine = "mine"
    case participated = "participated"

    var id: String { rawValue }
    var label: String {
        switch self {
        case .all: "全部"
        case .mine: "我发起的"
        case .participated: "我参与的"
        }
    }
}

// MARK: - Tickets List

public struct McTicketsListView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var relation: McTicketRelationFilter = .all
    @State private var includeClosed = false
    @State private var query = ""
    @State private var tickets: [McTicketSummaryDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(
            title: "我的工单",
            subtitle: "IGNG MC 工单支持中心",
            onRefresh: { await load() },
            trailing: {
                NavigationLink(value: McRoute.createTicket(initialServerID: nil)) {
                    Label("新建", systemImage: "plus")
                        .bentoType(.badge)
                        .foregroundStyle(palette.onAccent.color)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(palette.accent.color, in: Capsule())
                }
                .buttonStyle(.plain)
            },
            header: {
                VStack(spacing: BentoSpacing.small) {
                    Picker("关系筛选", selection: $relation) {
                        ForEach(McTicketRelationFilter.allCases) { item in
                            Text(item.label).tag(item)
                        }
                    }
                    .pickerStyle(.segmented)

                    HStack(spacing: BentoSpacing.small) {
                        McSearchField($query, placeholder: "搜索工单标题…") {
                            Task { await load() }
                        }
                        Toggle("含已结单", isOn: $includeClosed)
                            .labelsHidden()
                            .accessibilityLabel("包含已结单工单")
                    }
                }
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.bottom, BentoSpacing.small)
            }
        ) {
            if loading && tickets.isEmpty {
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, tickets.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if tickets.isEmpty {
                BentoEmptyState(
                    symbol: "ticket",
                    title: "还没有工单",
                    message: "遇到游戏问题、举报或申诉时，可以创建一张工单。",
                    actionTitle: nil
                )
            } else {
                ForEach(tickets) { t in
                    McRouteLink(route: .ticketDetail(ticketID: t.id, context: .personal)) {
                        BentoCard {
                            HStack {
                                Text("#\(t.id) \(t.title)").bentoType(.cardTitle).lineLimit(1)
                                Spacer(minLength: 0)
                                McBadge(t.statusLabel, tone: t.isClosed ? .neutral : .success)
                            }
                            Text("\(t.typeLabel) · \(t.serverName ?? "全服") · 更新于 \(IgngFormatters.relativeTime(t.updatedAt))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }
        .task(id: "\(relation.rawValue):\(includeClosed)") {
            await load()
        }
    }

    private func load() async {
        loading = tickets.isEmpty
        errorMessage = nil
        do {
            tickets = try await services.ticket.fetchList(
                relation: relation.rawValue,
                includeClosed: includeClosed,
                query: query
            ).data
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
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
    @State private var editTitle = ""
    @State private var editType = ""

    public var body: some View {
        McSubpageScaffold(
            title: detail.map { "#\($0.id) \($0.title)" } ?? "工单 #\((ticketID))",
            subtitle: detail.map { "\($0.typeLabel) · \($0.statusLabel)" },
            onRefresh: { await load() },
            trailing: {
                if context == .personal, let detail, detail.canEdit {
                    Button("编辑") {
                        editTitle = detail.title
                        editType = detail.type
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
                    if !detail.targets.isEmpty {
                        Text("关联角色：\(detail.targets.compactMap(\.mcUsername).joined(separator: "、"))")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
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

                ForEach(detail.messages) { msg in
                    BentoCard(soft: msg.isAdmin) {
                        HStack {
                            Text(msg.authorName).bentoType(.bodyMedium)
                            if msg.isAdmin { McBadge("管理员", tone: .accent) }
                            Spacer()
                            if let ts = msg.createdAt {
                                Text(IgngFormatters.shortDateTime(ts))
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                        Text(msg.content).bentoType(.body).textSelection(.enabled)
                        ForEach(msg.attachments) { att in
                            if let url = services.ticket.http.endpoints.resolveMediaURL(att.url ?? services.ticket.http.endpoints.mediaContentURL(mediaID: att.id)) {
                                BentoAsyncImage(url: url, contentMode: .fit)
                                    .frame(maxWidth: 260, maxHeight: 180)
                                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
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
            NavigationStack {
                Form {
                    TextField("工单标题", text: $editTitle)
                    TextField("工单类型 (report/appeal/feedback)", text: $editType)
                }
                .navigationTitle("编辑工单")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { showEditSheet = false } }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存") {
                            Task {
                                guard let detail else { return }
                                do {
                                    self.detail = try await services.ticket.updateTicket(
                                        id: detail.id,
                                        etag: detail.etag,
                                        payload: McUpdateTicketPayload(title: editTitle, ticketType: editType, targets: nil, accessPolicy: nil)
                                    )
                                    showEditSheet = false
                                } catch {
                                    actionFeedback = McErrorMapper.message(for: error)
                                }
                            }
                        }
                    }
                }
            }
        }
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
            await load()
        } catch {
            actionFeedback = McErrorMapper.message(for: error)
        }
    }

    private func setClosed(_ closed: Bool) async {
        do {
            detail = try await operations.setClosed(closed)
        } catch {
            actionFeedback = McErrorMapper.message(for: error)
        }
    }

    private func load() async {
        loading = detail == nil
        errorMessage = nil
        do {
            detail = try await operations.detail()
        } catch {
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
                    Text("已添加：\(draft.targets.joined(separator: "、"))")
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
                    attachmentIDs: submitted.attachments?.map(\.id) ?? []
                )
            )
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

private extension McTicketOptionsResponse {
    var typesList: [String] {
        ticketTypes.isEmpty ? ["feedback", "report", "appeal"] : ticketTypes
    }
}

// MARK: - Admin Pocket Console (Role-Gated)

public struct McAdminConsoleView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    private enum Section: String, CaseIterable, Identifiable {
        case tickets = "工单"
        case audit = "玩家审计"
        case historian = "观察周报"
        case ops = "运维流量"
        var id: String { rawValue }
    }

    @State private var section: Section = .tickets
    @State private var adminTickets: [McTicketSummaryDTO] = []
    @State private var punishments: [McAdminPunishmentDTO] = []
    @State private var playerQuery = ""
    @State private var playerResults: [McAdminPlayerResultDTO] = []
    @State private var historianItems: [McHistorianItemDTO] = []
    @State private var historianDetail: McHistorianDetailResponse?
    @State private var nodesResponse: McAdminCurrentNodesResponse?
    @State private var trafficResponse: McTrafficAdminResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        let role = services.bootstrapStore.adminRole
        let isElevated = services.bootstrapStore.isElevatedAdmin
        let availableSections = Section.allCases.filter { $0 != .ops || isElevated }

        McSubpageScaffold(
            title: "管理控制台",
            subtitle: role?.label ?? "管理员权限",
            onRefresh: { await loadCurrentSection() },
            header: {
                Picker("模块", selection: $section) {
                    ForEach(availableSections) { s in
                        Text(s.rawValue).tag(s)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.bottom, BentoSpacing.small)
            }
        ) {
            if !services.bootstrapStore.isMcAdmin {
                BentoErrorState(title: "无访问权限", message: "当前账号未授予 MC 管理权限。")
            } else if loading {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage {
                BentoErrorState(message: errorMessage) { Task { await loadCurrentSection() } }
            } else {
                switch section {
                case .tickets:
                    if adminTickets.isEmpty {
                        BentoEmptyState(symbol: "ticket", title: "当前没有待处理工单")
                    } else {
                        ForEach(adminTickets) { t in
                            McRouteLink(route: .ticketDetail(ticketID: t.id, context: .admin)) {
                                BentoCard {
                                    HStack {
                                        Text("#\(t.id) \(t.title)").bentoType(.cardTitle).lineLimit(1)
                                        Spacer()
                                        McBadge(t.statusLabel, tone: t.isClosed ? .neutral : .success)
                                    }
                                    Text("\(t.typeLabel) · \(t.serverName ?? "全服")")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                            }
                        }
                    }
                case .audit:
                    McSearchField($playerQuery, placeholder: "输入玩家名或 UUID 搜索审计信息…") {
                        Task {
                            playerResults = (try? await services.admin.searchPlayers(query: playerQuery)) ?? []
                        }
                    }
                    ForEach(playerResults) { p in
                        BentoCard {
                            Text(p.mcUsername ?? p.displayName ?? "玩家").bentoType(.cardTitle)
                            Text("时长 \(p.playTimeFormatted) · 勋章 \(p.medalCount) · 挖掘 \(McFormatters.number64(p.blocksMined))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                    ForEach(punishments) { p in
                        BentoCard {
                            HStack {
                                Text("\(p.playerName ?? "") · \(p.type ?? "")").bentoType(.bodyMedium)
                                Spacer()
                                if p.isActive { McBadge("生效中", tone: .danger) }
                            }
                            Text(p.reason ?? "无理由").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                case .historian:
                    ForEach(historianItems) { item in
                        Button {
                            Task {
                                historianDetail = try? await services.admin.fetchHistorianDetail(id: item.id)
                            }
                        } label: {
                            BentoCard {
                                Text(item.title ?? item.periodStart).bentoType(.cardTitle)
                                Text("\(item.serverID) · \(item.periodKind)")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                case .ops:
                    if let nodes = nodesResponse {
                        ForEach(nodes.servers) { node in
                            BentoCard {
                                HStack {
                                    Text(node.serverName).bentoType(.cardTitle)
                                    Spacer()
                                    McBadge(node.status.overall, tone: node.status.overall == "healthy" ? .success : .warning)
                                }
                                if let perf = node.performance {
                                    Text("TPS \(McFormatters.decimal(perf.tps, digits: 1)) · CPU \(McFormatters.decimal(perf.cpuUsage, digits: 0, suffix: "%")) · 在线 \(perf.onlinePlayers ?? 0)")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                            }
                        }
                    }
                    if let traffic = trafficResponse {
                        BentoCard {
                            Text("24h 流量总计：\(IgngFormatters.formatBytes(traffic.totals.total))")
                                .bentoType(.cardTitle)
                            Text("上行 \(IgngFormatters.formatBytes(traffic.totals.tx)) · 下行 \(IgngFormatters.formatBytes(traffic.totals.rx))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }
        .task(id: section) {
            await loadCurrentSection()
        }
        .sheet(item: Binding(
            get: { historianDetail.map { HistorianBox(detail: $0) } },
            set: { if $0 == nil { historianDetail = nil } }
        )) { box in
            NavigationStack {
                ScrollView {
                    VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                        if let md = box.detail.run?.markdown, !md.isEmpty {
                            BentoMarkdownView(md)
                        } else if let summary = box.detail.run?.summary {
                            Text(summary).bentoType(.body)
                        }
                    }
                    .padding(BentoSpacing.inset)
                }
                .navigationTitle(box.detail.report?.title ?? "观察周报")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("关闭") { historianDetail = nil } } }
            }
        }
    }

    private func loadCurrentSection() async {
        guard services.bootstrapStore.isMcAdmin else {
            loading = false
            return
        }
        loading = true
        errorMessage = nil
        do {
            switch section {
            case .tickets:
                adminTickets = try await services.admin.fetchAdminTickets(includeClosed: false).data
            case .audit:
                punishments = try await services.admin.fetchPunishments().data
            case .historian:
                historianItems = try await services.admin.fetchHistorianReports().items
            case .ops:
                async let n = services.admin.fetchCurrentNodes()
                async let t = services.admin.fetchTraffic()
                nodesResponse = try await n
                trafficResponse = try await t
            }
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

private struct HistorianBox: Identifiable {
    let detail: McHistorianDetailResponse
    var id: String { detail.report?.id ?? UUID().uuidString }
}
#endif
