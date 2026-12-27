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
    @State private var playerQuery = ""
    @State private var submittedQuery = ""
    @State private var rangeHours = 24
    @State private var refreshID = UUID()

    private var availableSections: [Section] {
        Section.allCases.filter { $0 != .ops || services.bootstrapStore.isElevatedAdmin }
    }

    private var activeSection: Section {
        availableSections.contains(section) ? section : .tickets
    }

    public var body: some View {
        McSubpageScaffold(
            title: "管理控制台",
            subtitle: "\(services.bootstrapStore.adminRole?.label ?? "管理员") · 移动端高频运维",
            onRefresh: { await refresh() },
            header: {
                if services.bootstrapStore.isMcAdmin {
                    Picker("模块", selection: Binding(get: { activeSection }, set: { section = $0 })) {
                        ForEach(availableSections) { Text($0.rawValue).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .padding(.horizontal, BentoSpacing.inset)
                    .padding(.bottom, BentoSpacing.small)
                }
            }
        ) {
            if services.bootstrapStore.isMcAdmin {
                switch activeSection {
                case .tickets:
                    AdminList(refreshID: refreshID) {
                        try await services.admin.fetchAdminTickets()
                    } content: { response in
                        if response.data.isEmpty {
                            BentoEmptyState(symbol: "ticket", title: "一切正常", message: "当前没有待处理的全站工单。")
                        } else {
                            ForEach(response.data) { ticket in
                                McRouteLink(route: .ticketDetail(ticketID: ticket.id, context: .admin)) {
                                    BentoCard {
                                        HStack {
                                            Text("#\(ticket.id) \(ticket.title)").bentoType(.cardTitle).lineLimit(1)
                                            Spacer()
                                            McBadge(ticket.typeLabel, tone: .accent)
                                        }
                                        let creator = ticket.targets.first?.mcUsername ?? McTicketLabels.relationLabel(ticket.relation)
                                        Text("\(creator) · \(ticket.serverName ?? "全服") · \(IgngFormatters.relativeTime(ticket.updatedAt))")
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                    }
                                }
                            }
                        }
                    }
                case .audit:
                    audit
                case .historian:
                    AdminList(refreshID: refreshID) {
                        try await services.admin.fetchHistorianReports()
                    } content: { reports in
                        HistorianReports(repository: services.admin, reports: reports)
                    }
                case .ops:
                    operations
                }
            } else {
                BentoErrorState(title: "无访问权限", message: "当前账号未授予 MC 管理权限。")
            }
        }
        .onChange(of: availableSections) { _, available in
            if !available.contains(section) { section = .tickets }
        }
    }

    private func refresh() async {
        refreshID = UUID()
    }

    @ViewBuilder private var audit: some View {
        McSearchField($playerQuery, placeholder: "输入玩家名或账号搜索审计记录，回车查询") {
            submittedQuery = playerQuery.trimmingCharacters(in: .whitespacesAndNewlines)
            refreshID = UUID()
        }
        .onChange(of: playerQuery) { _, query in
            if query.isEmpty, !submittedQuery.isEmpty {
                submittedQuery = ""
                refreshID = UUID()
            }
        }

        if submittedQuery.count >= 2 {
            AdminList(refreshID: refreshID) {
                try await services.admin.searchPlayers(query: submittedQuery)
            } content: { players in
                if !players.isEmpty {
                    Text("匹配玩家").bentoType(.sectionTitle)
                    ForEach(players) { player in
                        BentoCard {
                            HStack {
                                Text(player.mcUsername ?? player.displayName ?? "玩家").bentoType(.cardTitle)
                                Spacer()
                                McBadge(
                                    player.hasBoundMc ? "已绑定" : (player.kind == "igng" ? "IGNG 账户" : "MC 角色"),
                                    tone: player.hasBoundMc ? .success : .neutral
                                )
                            }
                            let duration = player.playTimeFormatted.isEmpty
                                ? McFormatters.playTime(seconds: player.playTimeSeconds) : player.playTimeFormatted
                            Text("游玩 \(duration) · 勋章 \(player.medalCount) · 挖掘 \(McFormatters.number64(player.blocksMined))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }

        AdminList(refreshID: refreshID) {
            try await services.admin.fetchPunishments(search: submittedQuery)
        } content: { response in
            Text("近期处罚记录 · 共 \(response.pagination.total) 条").bentoType(.sectionTitle)
            if response.data.isEmpty {
                BentoEmptyState(symbol: "magnifyingglass", title: "没有匹配的处罚记录")
            }
            // Ban and mute records may have the same numeric ID.
            ForEach(Array(response.data.enumerated()), id: \.offset) { _, record in
                BentoCard {
                    HStack {
                        Text(record.playerName ?? "未知玩家").bentoType(.cardTitle)
                        Spacer()
                        if record.isActive { McBadge("生效中", tone: .danger) }
                        McBadge(record.type ?? "处罚", tone: .warning)
                    }
                    Text(record.reason ?? "无理由说明").bentoType(.body).foregroundStyle(palette.textSecondary.color)
                    Text("执行人：\(record.adminName ?? "系统") · \(IgngFormatters.shortDateTime(record.startedAt))")
                        .bentoType(.badge).foregroundStyle(palette.textMuted.color)
                }
            }
        }
    }

    @ViewBuilder private var operations: some View {
        Picker("统计范围", selection: $rangeHours) {
            Text("1小时").tag(1)
            Text("今天").tag(0)
            Text("24小时").tag(24)
            Text("近7天").tag(168)
        }
        .pickerStyle(.segmented)

        AdminList(refreshID: refreshID) {
            try await services.admin.fetchTraffic(rangeHours: rangeHours)
        } content: { traffic in
            HStack {
                trafficMetric("总流量", traffic.totals.total)
                trafficMetric("出站 TX", traffic.totals.tx)
                trafficMetric("入站 RX", traffic.totals.rx)
            }
            if !traffic.topIPs.isEmpty {
                BentoCard {
                    Text("Top 来源 IP 流量").bentoType(.cardTitle)
                    Text(traffic.sourceLabel ?? "后端流量").bentoType(.caption)
                    let maxTotal = max(traffic.topIPs.map(\.total).max() ?? 1, 1)
                    ForEach(traffic.topIPs.prefix(10)) { item in
                        HStack {
                            Text(item.ip).bentoType(.mono).textSelection(.enabled)
                            Spacer()
                            Text(IgngFormatters.formatBytes(item.total)).bentoType(.caption)
                        }
                        ProgressView(value: Double(max(0, item.total)), total: Double(maxTotal))
                    }
                }
            }
        }
        .id(rangeHours)

        AdminList(refreshID: refreshID) {
            try await services.admin.fetchCurrentNodes()
        } content: { nodes in
            Text("探针与服务器实时健康").bentoType(.sectionTitle)
            Text(nodes.collector?.label ?? "\(nodes.servers.count) 台启用服务器").bentoType(.caption)
            ForEach(nodes.servers) { node in
                BentoCard {
                    HStack {
                        Text(node.serverName.isEmpty ? node.serverID : node.serverName).bentoType(.cardTitle)
                        Spacer()
                        let status = node.status.overall
                        McBadge(status, tone: status == "healthy" ? .success : (status == "degraded" ? .warning : .danger))
                    }
                    Text("TPS \(McFormatters.decimal(node.performance?.tps)) · 玩家 \(McFormatters.number(node.performance?.onlinePlayers)) · 网络 \(node.status.network)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }
            }
        }
    }

    private func trafficMetric(_ title: String, _ bytes: Int64) -> some View {
        BentoCard {
            Text(title).bentoType(.badge).foregroundStyle(palette.textSecondary.color)
            Text(IgngFormatters.formatBytes(bytes)).bentoType(.metricMedium).minimumScaleFactor(0.65).lineLimit(1)
        }
    }
}

// Each panel owns its request. A slow or failed secondary API must not hide the
// other panels, and a response for a previous query must not replace this one.
private struct AdminList<Value: Sendable, Content: View>: View {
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

private struct HistorianReports: View {
    let repository: McAdminRepository
    let reports: McHistorianListResponse
    @State private var selected: McHistorianItemDTO?

    var body: some View {
        if reports.items.isEmpty {
            BentoEmptyState(symbol: "doc.text", title: "还没有服务器观察周报")
        }
        ForEach(reports.items) { report in
            Button { selected = report } label: {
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
                            try await repository.fetchHistorianDetail(id: report.id)
                        } content: { response in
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
