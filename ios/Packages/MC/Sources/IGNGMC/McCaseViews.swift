#if os(iOS)
import SwiftUI
import IGNGCore
import UniformTypeIdentifiers
import QuickLook

struct McAppealGuide: View {
    let services: McServices
    var body: some View {
        BentoCard {
            Text("有案号？请针对具体处分申诉").bentoType(.cardTitle)
            AdminList(refreshID: services.changes.discipline) {
                try await services.player.myPunishments()
            } content: { result in
                ForEach(result.cases.filter { $0.can_appeal == true }.prefix(3)) { row in
                    McRouteLink(route: .dossier(row.id, admin: false)) { Text("\(row.id) · \(row.title)") }
                }
            }
            HStack {
                McRouteLink(route: .sanctions) { Text("我的处罚") }
                McRouteLink(route: .claim) { Text("用案号查询") }
            }
            Text("旧处罚没有案号，或因共用 IP 受限时，可以继续填写工单。").bentoType(.caption)
        }
    }
}

struct McClaim: View {
    let services: McServices
    @State private var code = ""
    @State private var username = ""
    @State private var password = ""
    @State private var verified: String?
    @State private var error: String?
    @State private var busy = false

    var body: some View {
        McSubpageScaffold(title: "用案号查询", subtitle: "案号可在游戏断开连接提示中找到") {
            if let verified {
                McRouteLink(route: .dossier(verified, admin: false)) {
                    Label("身份已核验 · 查看 \(verified)", systemImage: "checkmark.seal")
                }
            } else {
                BentoCard {
                    TextField("案号", text: $code)
                    TextField("游戏角色名", text: $username)
                    SecureField("该角色的进服密码", text: $password)
                    Text("进服密码加密后仅用于本次身份核验。").bentoType(.caption)
                    if let error { BentoErrorBanner(message: error) }
                    Button(busy ? "验证中…" : "验证角色") { Task { await submit() } }
                        .buttonStyle(BentoButtonStyle())
                        .disabled(code.mcTrimmed.isEmpty || username.mcTrimmed.isEmpty || password.isEmpty)
                }
                .disabled(busy)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .textFieldStyle(.roundedBorder)
            }
        }
    }

    private func submit() async {
        guard !busy else { return }
        busy = true
        defer { busy = false; password = "" }
        do {
            verified = try await services.player.claim(code: code, username: username, password: password).case_code
            services.changes.discipline = UUID()
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}

struct McSanctions: View {
    let services: McServices
    var body: some View {
        McSubpageScaffold(title: "我的处罚与申诉", onRefresh: { await refresh() }, trailing: {
            McRouteLink(route: .claim) { Text("案号查询") }
        }) {
            AdminList(refreshID: services.changes.discipline) {
                try await services.player.myPunishments()
            } content: { result in
                let credit = result.credit_summary
                BentoCard {
                    Text("有效记分 \(credit.active_points) 分").bentoType(.sectionTitle)
                    Text("有效封禁 \(credit.active_ban_count) 次 · 禁言 \(credit.active_mute_count) 次")
                    if let date = credit.next_point_decay_at { Text("下次减分 \(IgngFormatters.fullDateTime(date))").bentoType(.caption) }
                }
                if result.cases.isEmpty { BentoEmptyState(symbol: "shield", title: "暂无处罚记录") }
                ForEach([true, false], id: \.self) { active in
                    Text(active ? "当前处罚" : "历史记录").bentoType(.sectionTitle)
                    ForEach(result.cases) { row in
                        let penalties = row.sanctions.filter { $0.active() == active }
                        if !penalties.isEmpty || (!active && row.sanctions.isEmpty) {
                            McRouteLink(route: .dossier(row.id, admin: false)) {
                                BentoCard {
                                    Text(row.title).bentoType(.cardTitle)
                                    Text("\(row.server_name) · \(row.id)").bentoType(.caption)
                                    ForEach(penalties) { sanction in
                                        Text(sanction.summary)
                                        if let until = sanction.ends_at { Text("至 \(IgngFormatters.fullDateTime(until))").bentoType(.caption) }
                                        McBadge(McDiscipline.label(sanction.sync_status))
                                    }
                                    if row.can_appeal == true { McBadge("可申诉", tone: .accent) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private func refresh() async { services.changes.discipline = UUID() }
}

struct McCaseQueue: View {
    let services: McServices
    @State var queue = "todo"
    @State private var search = ""
    @State private var query = ""
    @State private var profile = ""
    @State private var status = ""
    @State private var page = 1
    @Environment(\.horizontalSizeClass) private var size
    @State private var selected: String?
    @State private var canCreate = false

    private var access: McBootstrapStore { services.bootstrapStore }

    var body: some View {
        if access.allows(.discipline) {
            HStack(spacing: 0) {
                McSubpageScaffold(title: "秩序裁决", onRefresh: { await refresh() }, trailing: {
                    if access.allows(.handleCases) && canCreate {
                        McRouteLink(route: .createCase()) { Label("立案", systemImage: "plus") }
                    }
                }) {
                    McSearchField($search, placeholder: "案号、标题或玩家") { query = search.mcTrimmed; page = 1 }
                        .onChange(of: search) { if search.isEmpty { query = ""; page = 1 } }
                    HStack {
                        Picker("区服", selection: $profile) {
                            Text("全部区服").tag("")
                            Text("纯净服").tag("clear")
                            Text("作弊服").tag("ban")
                        }.onChange(of: profile) { page = 1 }
                        Picker("状态", selection: $status) {
                            Text("全部状态").tag("")
                            ForEach(["draft", "evaluating", "pending_approval", "enforcing", "enforced", "appealing", "modified", "pardoned", "overturned", "expired", "voided"], id: \.self) {
                                Text(McDiscipline.label($0)).tag($0)
                            }
                        }.onChange(of: status) { page = 1 }
                        Spacer()
                        McRouteLink(route: .rulebook) { Text("规则库") }
                    }
                    AdminList(refreshID: services.changes.discipline) {
                        try await services.player.cases(queue: queue, profile: profile, status: status, search: query, page: page)
                    } content: { result in
                        queueContents(result).onAppear { canCreate = result.access?.can_manage_discipline == true }
                    }.id([queue, profile, status, query, String(page)])
                }
                .frame(maxWidth: size == .regular && selected != nil ? 360 : .infinity)
                if size == .regular, let selected {
                    Divider()
                    McCaseDetail(services: services, code: selected, admin: true)
                        .id(selected)
                }
            }
        } else { BentoErrorState(message: "没有裁决查看权限") }
    }

    private func refresh() async { services.changes.discipline = UUID() }

    @ViewBuilder private func queueContents(_ result: McDiscipline.Queue) -> some View {
        let counts = result.summary
        ScrollView(.horizontal, showsIndicators: false) {
            HStack {
                chip("待处理", counts.todo_count + result.open_holds.count, "todo")
                chip("取证中", counts.draft_count, "draft")
                chip("待审批", counts.pending_approval_count, "approval")
                chip("执行异常", counts.sync_case_count, "sync")
                chip("全部", counts.total_cases, "all")
            }
        }
        if queue == "todo" && page == 1 {
            ForEach(result.open_holds) { hold in
                BentoCard {
                    Text("临时隔离 · \(hold.target_name)").bentoType(.cardTitle)
                    Text(hold.reason_text ?? hold.hold_code)
                    if access.allows(.handleCases), result.access?.can_manage_discipline == true, hold.verified == true, hold.server_id != nil, ["open", "expired"].contains(hold.status) {
                        McRouteLink(route: .createCase(hold: hold)) { Text(hold.status == "expired" ? "补录隔离" : "转为案件") }
                    }
                }
            }
        }
        McPager(page: $page, pagination: .init(page: result.page, pageSize: result.page_size, total: result.total, totalPages: result.total_pages))
        if result.cases.isEmpty { BentoEmptyState(symbol: "tray", title: "暂无匹配案件") }
        ForEach(result.cases) { item in
            let card = BentoCard {
                HStack {
                    Text(item.title).bentoType(.cardTitle)
                    Spacer()
                    McBadge(McDiscipline.label(item.status), tone: .accent)
                }
                Text("\(item.id) · \(item.server_name)").bentoType(.caption)
                Text(item.groups?.flatMap { $0.subjects ?? [] }.map(\.mc_username).joined(separator: "、") ?? "").lineLimit(2)
                if let ticket = item.source_ticket_id { Text("来源工单 #\(ticket)").bentoType(.caption) }
            }
            if size == .regular {
                Button { selected = item.id } label: { card }.buttonStyle(BentoCardButtonStyle())
            } else {
                McRouteLink(route: .dossier(item.id, admin: true)) { card }
            }
        }
    }

    private func chip(_ text: String, _ count: Int, _ value: String) -> some View {
        Button { queue = value; status = ""; page = 1 } label: {
            McBadge("\(text) \(count)", tone: queue == value ? .accent : .neutral)
        }
    }
}

struct McEvidencePicker: View {
    let services: McServices
    let code: String?
    @Binding var ids: [String]
    @Binding var uploading: Bool
    @State private var show = false
    @State private var error: String?

    var body: some View {
        VStack(alignment: .leading) {
            Button { show = true } label: {
                Label(uploading ? "上传中…" : "添加证据 · 已上传 \(ids.count)", systemImage: "paperclip")
            }.disabled(uploading || ids.count >= 20)
            if !ids.isEmpty { Button("移除最后一项") { _ = ids.popLast() }.disabled(uploading) }
            if let error { Text(error).foregroundStyle(.red) }
        }
        .buttonStyle(.borderless)
        .fileImporter(isPresented: $show, allowedContentTypes: [.image, .movie, .audio]) { result in
            do {
                let url = try result.get()
                Task { await upload(url) }
            } catch { self.error = McErrorMapper.message(for: error) }
        }
    }

    private func upload(_ url: URL) async {
        struct Media: Decodable { let id: String }
        guard !uploading else { return }
        uploading = true
        defer { uploading = false }
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }
        do {
            let type = UTType(filenameExtension: url.pathExtension)
            let mime = type?.preferredMIMEType ?? "application/octet-stream"
            let maximumSize = 25 * 1_024 * 1_024
            guard let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= maximumSize else {
                error = "证据附件不可超过 25 MiB。"
                return
            }
            let data = try await Task.detached { try Data(contentsOf: url, options: .mappedIfSafe) }.value
            guard data.count <= maximumSize else { throw URLError(.dataLengthExceedsMaximum) }
            let path = McDiscipline.player + "/media" + (code.map { "?case_code=\($0)" } ?? "")
            let media: Media = try await services.player.http.uploadMultipart(path,
                fieldName: "file", fileName: url.lastPathComponent, mimeType: mime, data: data)
            ids.append(media.id)
            error = nil
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}

struct McEvidenceView: View {
    let services: McServices
    let id: Int
    let file: McDiscipline.Message.File
    @State private var preview: URL?
    @State private var error: String?
    @State private var busy = false

    var body: some View {
        Button {
            Task { await open() }
        } label: {
            Label(busy ? "正在核验并读取…" : file.original_name, systemImage: "paperclip")
        }
        .disabled(busy)
        .quickLookPreview($preview)
        .onChange(of: preview) { old, _ in if let old { try? FileManager.default.removeItem(at: old) } }
        .onDisappear { if let preview { try? FileManager.default.removeItem(at: preview) } }
        if let error { Text(error).foregroundStyle(.red) }
        if let text = file.transcript_text { Text(text).bentoType(.caption) }
    }

    private func open() async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let data = try await services.player.http.getRaw("\(McDiscipline.player)/media/\(id)/\(file.id)", requireAuth: true)
            let ext = UTType(mimeType: file.mime_type)?.preferredFilenameExtension ?? "bin"
            let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString).appendingPathExtension(ext)
            try data.write(to: url, options: [.atomic, .completeFileProtection])
            preview = url
            error = nil
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}
#endif
