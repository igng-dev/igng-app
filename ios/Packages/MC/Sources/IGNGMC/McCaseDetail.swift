#if os(iOS)
import SwiftUI
import IGNGCore

struct McCaseDetail: View {
    let services: McServices
    let code: String
    let admin: Bool
    @State private var tab = "概览"

    var body: some View {
        McSubpageScaffold(title: admin ? "案件详情" : "处罚详情", subtitle: code, onRefresh: { await refresh() }) {
            if !admin || services.bootstrapStore.allows(.discipline) {
                AdminList(refreshID: services.changes.discipline) { () async throws -> McDiscipline.Dossier in
                    let prefix = admin ? McDiscipline.admin : McDiscipline.player
                    return try await services.player.http.get("\(prefix)/\(code)", requireAuth: true)
                } content: { data in
                    let item = data.record
                    let canWrite = admin && services.bootstrapStore.allows(.handleCases) && data.access?.can_manage_discipline == true
                    BentoCard {
                        Text(item.title).bentoType(.sectionTitle)
                        HStack {
                            McBadge(McDiscipline.label(item.status), tone: .accent)
                            Text("\(item.server_name) · 规则 v\(item.rulebook_version ?? 0)").bentoType(.caption)
                        }
                        if let id = item.source_ticket_id, services.bootstrapStore.allows(.tickets) {
                            McRouteLink(route: .ticketDetail(ticketID: id, context: .admin)) { Text("来源工单 #\(id)") }
                        }
                    }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach(admin ? ["概览", "材料与证据", "聊天", "裁决", "申诉复议", "执行记录", "操作记录"] : ["概览", "材料与证据", "申诉进度"], id: \.self) { name in
                                Button { tab = name } label: { McBadge(name, tone: tab == name ? .accent : .neutral) }
                            }
                        }
                    }
                    switch tab {
                    case "材料与证据": messages(item, canWrite: canWrite)
                    case "聊天": chat(data)
                    case "裁决":
                        if canWrite { McVerdict(services: services, item: item, operatorID: data.operator_id,
                            owner: data.access?.can_approve_high_risk_verdict == true && services.bootstrapStore.allows(.approve)) }
                        evaluations(item)
                    case "申诉复议", "申诉进度": appeals(item, canWrite: canWrite)
                    case "执行记录": sanctions(item, canWrite: canWrite)
                    case "操作记录": events(item)
                    default:
                        overview(item, canWrite: canWrite)
                        sanctions(item, canWrite: canWrite)
                    }
                }
            } else { BentoErrorState(message: "当前账号无裁决查看权限") }
        }
    }

    private func refresh() async { services.changes.discipline = UUID() }

    @ViewBuilder private func overview(_ item: McDiscipline.Record, canWrite: Bool) -> some View {
        ForEach(item.groups ?? []) { group in
            BentoCard {
                Text(group.name).bentoType(.cardTitle)
                ForEach(group.subjects ?? []) { subject in
                    Text("\(subject.mc_username) · 历史记分 \(subject.prior_points ?? 0) · 封禁 \(subject.prior_ban_count ?? 0) · 禁言 \(subject.prior_mute_count ?? 0)")
                }
                if let suggestion = group.ai_recommendation {
                    Text("辅助建议 · \(McDiscipline.label(suggestion.base_punishment_type ?? "待确认")) \(suggestion.base_duration_label ?? "") · \(suggestion.primary_rule_code ?? "")")
                }
                ForEach(Array((group.decisions ?? []).enumerated()), id: \.offset) { _, row in
                    Text("\(row.mc_username) · \(McDiscipline.label(row.punishment_type))")
                    if let reason = row.reason_text { Text(reason) }
                }
            }
        }
        if canWrite && item.isDraft {
            McGroupUpdate(services: services, item: item)
        }
        ForEach(Array((item.cited_rules ?? []).enumerated()), id: \.offset) { _, rule in
            BentoCard {
                Text("\(rule.code ?? "") · \(rule.title)").bentoType(.cardTitle)
                if let summary = rule.summary { Text(summary) }
            }
        }
    }

    @ViewBuilder private func messages(_ item: McDiscipline.Record, canWrite: Bool) -> some View {
        if canWrite, item.status != "voided" { McCaseMessageForm(services: services, item: item) }
        ForEach(item.messages ?? []) { message in
            BentoCard {
                HStack {
                    Text(message.sender_label ?? message.sender_real_name ?? message.public_alias ?? "系统").bentoType(.cardTitle)
                    if let visibility = message.visibility { McBadge(McDiscipline.label(visibility)) }
                }
                Text(IgngFormatters.shortDateTime(message.created_at)).bentoType(.caption)
                if let content = message.content { Text(content).textSelection(.enabled) }
                ForEach(message.attachments) { file in
                    McEvidenceView(services: services, id: message.id, file: file)
                }
                if (message.legacy_evidence_pending ?? 0) > 0 {
                    McLegacyEvidence(services: services, item: item, message: message, canWrite: canWrite)
                }
            }
        }
    }

    @ViewBuilder private func chat(_ data: McDiscipline.Dossier) -> some View {
        Text(data.chatlog_status == "unavailable" ? "聊天服务暂时不可用" : "仅作核查线索，聊天记录尚未核实。")
        ForEach(data.recent_chatlogs ?? []) { line in
            BentoCard {
                Text("\(line.player_name) · \(IgngFormatters.shortDateTime(line.sent_at))").bentoType(.caption)
                Text(line.content)
            }
        }
    }

    @ViewBuilder private func events(_ item: McDiscipline.Record) -> some View {
        ForEach(item.events ?? []) { event in
            BentoCard {
                Text("\(event.actor_name ?? "系统") · \(event.event_type)").bentoType(.cardTitle)
                Text(IgngFormatters.shortDateTime(event.created_at)).bentoType(.caption)
                if let reason = event.reason { Text(reason) }
            }
        }
    }

    @ViewBuilder private func evaluations(_ item: McDiscipline.Record) -> some View {
        ForEach(item.evaluations ?? []) { row in
            Text("评定 #\(row.id) · \(row.status)\(row.degraded == true ? " · 降级" : "") · \(IgngFormatters.shortDateTime(row.created_at))")
                .bentoType(.caption)
        }
    }

    @ViewBuilder private func sanctions(_ item: McDiscipline.Record, canWrite: Bool) -> some View {
        if tab == "执行记录", item.sanctions.isEmpty { Text("暂未产生处分") }
        ForEach(item.sanctions) { row in
            BentoCard {
                Text(row.summary).bentoType(.cardTitle)
                McBadge(McDiscipline.label(row.sync_status), tone: ["confirmed", "synced"].contains(row.sync_status) ? .success : .warning)
                Text("\(IgngFormatters.fullDateTime(row.starts_at)) — \(IgngFormatters.fullDateTime(row.ends_at, emptyFallback: "长期"))").bentoType(.caption)
                if let points = row.violation_points { Text("记 \(points) 分 \(row.points_waived == true ? "（已豁免）" : "")") }
                if let time = row.last_synced_at { Text("最近核验 \(IgngFormatters.fullDateTime(time))") }
                ForEach(Array((row.execution_actions ?? []).enumerated()), id: \.offset) { _, action in
                    Text("\(action.action_type) · \(action.server_scope ?? "—") · \(McDiscipline.label(action.status))\n队列 \(action.queue_id ?? "—") · LiteBans \(action.litebans_id ?? "—")")
                }
                if !admin, let choice = item.appeal_choices?.first(where: { $0.sanction_id == row.id }) {
                    Text("可用申诉轮次 \(max(0, choice.max_rounds - choice.rounds_used)) / \(choice.max_rounds)").bentoType(.caption)
                    if choice.can_appeal {
                        McPlayerAppeal(services: services, item: item, choice: choice)
                    }
                }
                if canWrite && (row.adjustable || row.canSync) { McAdjustment(services: services, item: item, sanction: row) }
            }
        }
    }

    @ViewBuilder private func appeals(_ item: McDiscipline.Record, canWrite: Bool) -> some View {
        if item.appeals?.isEmpty != false { Text("暂无申诉记录") }
        ForEach(item.appeals ?? []) { row in
            BentoCard {
                Text("第 \(row.round_no) 轮 · \(McDiscipline.label(row.status))").bentoType(.cardTitle)
                Text(IgngFormatters.fullDateTime(row.created_at)).bentoType(.caption)
                Text(row.reason)
                if let result = row.resolution_note { Text("复议结果 · \(result)") }
                if row.open && canWrite { McAdjustment(services: services, item: item, appeal: row) }
            }
        }
    }
}

struct McCaseSubmit: View {
    let title: String
    let services: McServices
    var disabled = false
    var confirmation: String?
    let execute: () async throws -> Void
    @State private var busy = false
    @State private var confirm = false
    @State private var error: String?

    var body: some View {
        Button(busy ? "提交中…" : title) {
            if confirmation != nil { confirm = true } else { Task { await submit() } }
        }
        .buttonStyle(BentoButtonStyle(compact: true))
        .disabled(busy || disabled)
        .confirmationDialog(confirmation ?? title, isPresented: $confirm, titleVisibility: .visible) {
            Button(title, role: .destructive) { Task { await submit() } }
        }
        if let error { BentoErrorBanner(message: error) }
    }

    private func submit() async {
        guard !busy, !disabled else { return }
        busy = true
        defer { busy = false }
        do {
            try await execute()
            error = nil
            services.changes.discipline = UUID()
            services.changes.tickets = UUID()
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}

private struct McPlayerAppeal: View {
    struct Payload: Encodable {
        let sanction_id: Int
        let reason: String
        let attachments: [String]
    }
    let services: McServices
    let item: McDiscipline.Record
    let choice: McDiscipline.Choice
    @State private var reason = ""
    @State private var attachments: [String] = []
    @State private var uploading = false

    var body: some View {
        DisclosureGroup("提出申诉") {
            TextField("申诉理由，至少 10 字", text: $reason, axis: .vertical).textFieldStyle(.roundedBorder)
            McEvidencePicker(services: services, code: item.id, ids: $attachments, uploading: $uploading)
            ForEach(item.invalid_appeal_reasons ?? [], id: \.self) { Text($0).bentoType(.caption) }
            McCaseSubmit(title: "提交申诉", services: services, disabled: uploading || !(10...6000).contains(reason.mcTrimmed.count),
                confirmation: "提交后本项处分还可申诉 \(choice.max_rounds - choice.rounds_used - 1) 次。") {
                try await services.player.http.postNoContent("\(McDiscipline.player)/\(item.id)/appeals",
                    body: Payload(sanction_id: choice.sanction_id, reason: reason.mcTrimmed, attachments: attachments))
            }
        }
    }
}

private struct McCaseMessageForm: View {
    struct Payload: Encodable {
        let content, visibility: String
        let attachments: [String]
        let trigger_evaluation, acknowledge_pii: Bool
        let appeal_id: Int?
    }
    let services: McServices
    let item: McDiscipline.Record
    @State private var text = ""
    @State private var visibility = "internal_note"
    @State private var evaluate = false
    @State private var confirm = false
    @State private var appeal: Int?
    @State private var attachments: [String] = []
    @State private var uploading = false

    var body: some View {
        BentoCard {
            Picker("材料范围", selection: $visibility) {
                ForEach(item.isDraft || item.status == "appealing" ? ["internal_note", "internal_evidence", "case_record"] : ["internal_note"], id: \.self) { Text(McDiscipline.label($0)).tag($0) }
            }.pickerStyle(.segmented)
            if item.status == "appealing" && visibility != "internal_note" {
                Picker("针对申诉", selection: $appeal) {
                    Text("请选择").tag(Int?.none)
                    ForEach((item.appeals ?? []).filter(\.open)) { Text("申诉 #\($0.id)").tag(Optional($0.id)) }
                }
            }
            TextField("补充材料或说明", text: $text, axis: .vertical).textFieldStyle(.roundedBorder)
            McEvidencePicker(services: services, code: item.id, ids: $attachments, uploading: $uploading)
            if visibility != "internal_note" { Toggle("触发辅助评定", isOn: $evaluate) }
            if visibility == "case_record" { Toggle("已核实材料适合公开，不含隐私信息", isOn: $confirm) }
            McCaseSubmit(title: "发送材料", services: services,
                disabled: uploading || (text.mcTrimmed.isEmpty && attachments.isEmpty) || (item.status == "appealing" && visibility != "internal_note" && appeal == nil),
                confirmation: visibility == "case_record" ? "此说明将对当事人公开，确认发送？" : nil) {
                try await services.player.http.postNoContent(item.adminPath + "/messages", body: Payload(
                    content: text, visibility: visibility, attachments: attachments,
                    trigger_evaluation: visibility != "internal_note" && evaluate, acknowledge_pii: visibility == "case_record" && confirm,
                    appeal_id: visibility == "internal_note" ? nil : appeal))
            }
        }
    }
}

private struct McAdjustment: View {
    struct Resolution: Encodable {
        let outcome, resolution_note, expected_appeal_status: String
        let expected_evaluation_id: Int?
        let manual_review_reason, same_admin_reason: String?
        let new_duration_seconds: Int?
    }
    struct Change: Encodable {
        let action, reason: String
        let waive_points: Bool
        let new_duration_seconds: Int?
        let new_punishment_type: String?
    }
    let services: McServices
    let item: McDiscipline.Record
    var sanction: McDiscipline.Sanction?
    var appeal: McDiscipline.Appeal?
    @State private var action = ""
    @State private var duration = 0
    @State private var type = "mute"
    @State private var reason = ""
    @State private var review = ""
    @State private var waive = false

    var body: some View {
        DisclosureGroup(appeal != nil ? "处理复议" : "调整与核验") {
            if let appeal {
                McCaseSubmit(title: "请求申诉评定", services: services) {
                    try await services.admin.http.postNoContent(item.adminPath + "/evaluate", body: ["appeal_id": appeal.id])
                }
            }
            Picker("操作", selection: $action) {
                Text("请选择").tag("")
                if appeal != nil {
                    Text("维持原判").tag("upheld")
                    Text("减轻处罚").tag("reduced")
                    Text("撤销处罚").tag("overturned")
                } else {
                    if sanction?.adjustable == true {
                        if sanction?.punishment_type != "warn" { Text("减轻处罚").tag("reduce") }
                        Text("赦免").tag("pardon")
                        Text("撤销").tag("overturn")
                    }
                    if sanction?.canSync == true {
                        if sanction?.can_reconcile_execution == true {
                            Text("核验游戏回执").tag("reconcile_sync")
                        } else { Text("重试游戏执行").tag("retry_sync") }
                    }
                }
            }
            if action.hasPrefix("reduce") {
                if sanction != nil {
                    Picker("新类型", selection: $type) {
                        Text("禁言").tag("mute")
                        if sanction?.punishment_type == "ban" { Text("封禁").tag("ban") }
                    }
                }
                TextField("新时长（秒）", value: $duration, format: .number).keyboardType(.numberPad)
            }
            if action == "pardon" { Toggle("豁免记分", isOn: $waive) }
            if !action.hasSuffix("_sync") { TextField("处理理由", text: $reason, axis: .vertical) }
            if appeal != nil { TextField("人工复审或同人复审理由", text: $review, axis: .vertical) }
            McCaseSubmit(title: "确认处理", services: services,
                disabled: action.isEmpty || (!action.hasSuffix("_sync") && reason.mcTrimmed.isEmpty),
                confirmation: "确认对 \(item.id) 执行当前操作？") {
                if let appeal {
                    try await services.admin.http.postNoContent(item.adminPath + "/appeals/\(appeal.id)",
                        body: Resolution(outcome: action, resolution_note: reason, expected_appeal_status: appeal.status,
                            expected_evaluation_id: appeal.ai_evaluation_id, manual_review_reason: review.mcNonempty,
                            same_admin_reason: review.mcNonempty, new_duration_seconds: action == "reduced" ? duration : nil))
                } else if let sanction {
                    try await services.admin.http.postNoContent(item.adminPath + "/sanctions/\(sanction.id)",
                        body: Change(action: action, reason: reason, waive_points: action == "pardon" && waive,
                            new_duration_seconds: action == "reduce" ? duration : nil,
                            new_punishment_type: action == "reduce" ? type : nil))
                }
            }
        }.textFieldStyle(.roundedBorder)
    }
}

private struct McLegacyEvidence: View {
    struct Review: Decodable {
        struct Attachment: Decodable { let media_id, status: String }
        let evidence: [Attachment]
    }

    let services: McServices
    let item: McDiscipline.Record
    let message: McDiscipline.Message
    let canWrite: Bool
    @State private var expanded = false
    private var path: String { "\(item.adminPath)/evidence/\(message.id)" }

    var body: some View {
        DisclosureGroup("核验历史附件", isExpanded: $expanded) {
            if expanded {
                AdminList(refreshID: services.changes.discipline) { () async throws -> Review in
                    try await services.admin.http.get(path, requireAuth: true)
                } content: { review in
                    ForEach(review.evidence, id: \.media_id) { entry in
                        Text("\(entry.media_id) · \(entry.status)").bentoType(.caption)
                        if canWrite && item.enforced_at == nil && ["verified_owner", "verified_report"].contains(entry.status) {
                            McCaseSubmit(title: "补建证据引用", services: services, confirmation: "确认这项材料的来源并加入案卷？") {
                                try await services.admin.http.postNoContent(path, body: ["media_id": entry.media_id])
                            }
                        }
                    }
                }
            }
        }
    }
}
#endif
