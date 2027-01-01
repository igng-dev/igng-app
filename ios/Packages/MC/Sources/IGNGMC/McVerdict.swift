#if os(iOS)
import IGNGCore
import SwiftUI

struct McNewCase: View {
    let services: McServices
    let ticketID: Int?
    let hold: McDiscipline.Hold?
    @State private var servers: [McDiscipline.Server] = []
    @State private var server = 0
    @State private var title = ""
    @State private var groups: [McGroupDraft] = [.init()]
    @State private var contents = ""
    @State private var confirm = false
    @State private var reason = ""
    @State private var evaluate = true
    @State private var attachments: [String] = []
    @State private var uploading = false
    @State private var created: String?
    @State private var error: String?
    @State private var ready = false
    @State private var saving = false

    var body: some View {
        McSubpageScaffold(title: "新建案件") {
            if !services.bootstrapStore.allows(.handleCases) {
                BentoErrorState(message: "需要裁决办理权限")
            } else if let created {
                McRouteLink(route: .dossier(created, admin: true)) {
                    Label("立案成功 · 查看 \(created)", systemImage: "checkmark.seal")
                }
            } else if !ready {
                if let error { BentoErrorState(message: error) { Task { await load() } } }
                else { BentoSkeletonCard(lines: 4) }
            } else {
                details.disabled(saving).textFieldStyle(.roundedBorder)
            }
        }.task { if !ready { await load() } }
    }

    @ViewBuilder private var details: some View {
        BentoCard {
            TextField("案件标题", text: $title)
            Picker("选择区服", selection: $server) {
                Text("请选择区服").tag(0)
                ForEach(servers) { entry in if let id = entry.server_id { Text(entry.name).tag(id) } }
            }
            if let ticketID {
                Toggle("确认将工单 #\(ticketID) 首条举报及附件导入内部卷宗", isOn: $confirm)
                TextField("如调整涉事对象，请说明原因", text: $reason, axis: .vertical)
            }
            if let hold { Text("来源隔离 · \(hold.id) · \(hold.target_name)") }
        }
        McGroupEditor(groups: $groups)
        BentoCard {
            TextField("补充案件材料", text: $contents, axis: .vertical)
            McEvidencePicker(services: services, code: nil, ids: $attachments, uploading: $uploading)
            Toggle("立案后触发辅助评定", isOn: $evaluate)
            Button("确认立案") { Task { await submit() } }
                .disabled(uploading || server == 0 || title.mcTrimmed.isEmpty || (ticketID != nil && !confirm)
                    || groups.contains { $0.input.players.isEmpty })
                .buttonStyle(BentoButtonStyle())
            if let error { BentoErrorBanner(message: error) }
        }
    }

    private func load() async {
        error = nil
        do {
            servers = try await services.player.cases(queue: "all").servers
            if let ticketID {
                let ticket = try await services.admin.fetchAdminTicketDetail(id: ticketID)
                guard ticket.canCreateDisciplineCase == true else { error = "该工单不能转案"; return }
                server = ticket.numericServerID ?? 0
                title = ticket.title
                groups[0].names = ticket.targets.compactMap(\.mcUsername).joined(separator: "、")
            } else if let hold {
                server = hold.server_id ?? 0
                title = "临时隔离 · \(hold.target_name)"
                groups[0].names = hold.target_name
                contents = hold.reason_text ?? ""
            }
            if server != 0 && (ticketID != nil || hold != nil) { servers = servers.filter { $0.server_id == server } }
            if !servers.contains(where: { $0.server_id == server }) { server = 0 }
            guard servers.contains(where: { $0.server_id != nil }) else { error = "来源区服不支持裁决"; return }
            ready = true
        } catch { self.error = McErrorMapper.message(for: error) }
    }

    private func submit() async {
        guard !saving else { return }
        saving = true
        defer { saving = false }
        let body = McDiscipline.Create(title: title, server_id: server, source_ticket_id: ticketID,
            confirm_report_import: confirm, target_change_reason: reason.mcNonempty, source_hold_code: hold?.id,
            archive_expired_hold: hold?.status == "expired", groups: groups.map(\.input),
            initial_content: contents, initial_attachments: attachments, trigger_evaluation: evaluate)
        do {
            let result: McDiscipline.Outcome = try await services.player.http.post(McDiscipline.admin, body: body)
            created = result.case_code
            services.changes.discipline = UUID()
            services.changes.tickets = UUID()
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}

private struct McGroupDraft: Identifiable {
    let id = UUID()
    var name = "默认处罚组"
    var names = ""
    var input: McDiscipline.GroupInput {
        let players = names.components(separatedBy: CharacterSet(charactersIn: ",，、\n")).compactMap(\.mcNonempty)
        return .init(name: name, players: players)
    }
}

private struct McGroupEditor: View {
    @Binding var groups: [McGroupDraft]
    var body: some View {
        ForEach($groups) { $group in
            BentoCard {
                TextField("处罚组名称", text: $group.name)
                TextField("涉事游戏角色，多个用逗号分隔", text: $group.names, axis: .vertical)
                if groups.count > 1 { Button("移除此组") { groups.removeAll { $0.id == group.id } } }
            }
        }
        Button("增加处罚组") { groups.append(McGroupDraft(name: "处罚组 \(groups.count + 1)")) }
    }
}

struct McGroupUpdate: View {
    let services: McServices
    let item: McDiscipline.Record
    @State private var groups: [McGroupDraft] = []

    var body: some View {
        DisclosureGroup("调整分组与涉事玩家") {
            McGroupEditor(groups: $groups)
            McCaseSubmit(title: "保存分组", services: services,
                disabled: groups.isEmpty || groups.contains { $0.input.players.isEmpty },
                confirmation: "修改分组后需重新评定，确认继续？") {
                try await services.admin.http.postNoContent(item.adminPath + "/groups", body: ["groups": groups.map(\.input)])
            }
        }.textFieldStyle(.roundedBorder)
        .onAppear {
            groups = (item.groups ?? []).map { McGroupDraft(name: $0.name, names: ($0.subjects ?? []).map(\.mc_username).joined(separator: "、")) }
        }
    }
}

struct McVerdict: View {
    let services: McServices
    let item: McDiscipline.Record
    let operatorID: Int?
    let owner: Bool
    @State private var draft = McDiscipline.Verdict()
    @State private var frozen = McDiscipline.Verdict()
    @State private var preview: McDiscipline.Preview?
    @State private var busy = false
    @State private var error: String?
    @State private var reason = ""
    @State private var confirm = false

    var body: some View {
        if item.isDraft || item.status == "pending_approval" {
            if let preview {
                McVerdictPreview(plan: preview)
                Button("返回修改") { self.preview = nil }.disabled(busy)
                if let body = preview.confirmation(frozen, mayApprove: owner) {
                    let action = preview.waiting_approval == true ? "批准提案" : preview.requires_approval == true ? "提交服主审批" : "确认裁定"
                    Button(action) { confirm = true }.buttonStyle(BentoButtonStyle()).disabled(busy)
                        .confirmationDialog("已核对处罚对象、适用规则和范围？", isPresented: $confirm, titleVisibility: .visible) {
                            Button(action, role: .destructive) { Task { await publish(body) } }
                        }
                }
            } else {
                if item.isDraft { form.disabled(busy) }
                Button(busy ? "读取中…" : "预览裁决方案") { Task { await prepare() } }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(busy || (item.isDraft && !valid))
            }
            if let error { BentoErrorBanner(message: error) }
        }
        let canReopen = item.status == "voided" && item.enforced_at == nil &&
            (owner || (operatorID != nil && item.creator_user_id == operatorID))
        if preview == nil && (item.isDraft || item.status == "pending_approval" || canReopen) {
            DisclosureGroup(item.isDraft ? "作废草稿" : "恢复草稿") {
                if item.status == "pending_approval" { Text("仅提案人或服主可撤回审批") }
                TextField("请填写理由", text: $reason, axis: .vertical).textFieldStyle(.roundedBorder)
                McCaseSubmit(title: item.isDraft ? "作废案件" : "恢复草稿", services: services,
                    disabled: reason.mcTrimmed.isEmpty, confirmation: "确认变更案件状态？") {
                    struct Reopen: Encodable { let reason: String; let reopen: Bool }
                    if item.isDraft {
                        try await services.admin.http.postNoContent(item.adminPath + "/void", body: ["reason": reason])
                    } else {
                        let path = item.adminPath + (item.status == "voided" ? "/groups" : "/verdict")
                        try await services.admin.http.postNoContent(path, body: Reopen(reason: reason, reopen: true))
                    }
                }
            }
        }
    }

    private var valid: Bool {
        !draft.groups.isEmpty && !draft.public_verdict_summary.mcTrimmed.isEmpty &&
        draft.groups.allSatisfy { !$0.punishment_type.isEmpty && !$0.reason_text.mcTrimmed.isEmpty }
    }

    @ViewBuilder private var form: some View {
        McCaseSubmit(title: "请求辅助评定", services: services) {
            try await services.admin.http.postNoContent(item.adminPath + "/evaluate", body: [String: String]())
        }
        ForEach($draft.groups, id: \.group_id) { $penalty in
            if let group = item.groups?.first(where: { $0.id == penalty.group_id }) {
                McPenaltyForm(group: group, rules: item.applicable_rules ?? [], penalty: $penalty,
                              overrides: $draft.subject_overrides)
            }
        }
        TextField("给当事人的公开说明", text: $draft.public_verdict_summary, axis: .vertical)
            .textFieldStyle(.roundedBorder)
            .onAppear {
                guard draft.groups.isEmpty else { return }
                draft.groups = (item.groups ?? []).map { .init(group_id: $0.id) }
                draft.subject_overrides = (item.groups ?? []).flatMap { $0.subjects ?? [] }.map { .init(subject_id: $0.id) }
            }
    }

    private func prepare() async {
        guard !busy else { return }
        busy = true
        error = nil
        defer { busy = false }
        frozen = draft
        frozen.subject_overrides.removeAll { $0.punishment_type == nil && $0.override_reason?.mcNonempty == nil }
        do {
            preview = try await services.admin.http.post(item.adminPath + "/verdict", body: frozen)
        } catch { self.error = McErrorMapper.message(for: error) }
    }

    private func publish(_ body: McDiscipline.Verdict) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            try await services.admin.http.postNoContent(item.adminPath + "/verdict", body: body)
            services.changes.discipline = UUID()
            services.changes.tickets = UUID()
        } catch {
            preview = nil
            self.error = McErrorMapper.message(for: error) + "，请刷新并重新预览。"
        }
    }
}

private struct McPenaltyForm: View {
    let group: McDiscipline.Group
    let rules: [McDiscipline.Rule]
    @Binding var penalty: McDiscipline.Verdict.Penalty
    @Binding var overrides: [McDiscipline.Verdict.Override]

    var body: some View {
        BentoCard {
            Text(group.name).bentoType(.cardTitle)
            Text((group.subjects ?? []).map(\.mc_username).joined(separator: "、"))
            Picker("处分", selection: $penalty.punishment_type) {
                Text("请选择").tag("")
                ForEach(["none", "warn", "mute", "ban"], id: \.self) { Text(McDiscipline.label($0)).tag($0) }
            }.onChange(of: penalty.punishment_type) {
                penalty.duration_seconds = 0
                penalty.ip_enforcement_mode = "account_only"
                penalty.apply_escalation = false
            }
            if ["ban", "mute"].contains(penalty.punishment_type) {
                TextField("时长（秒，-1 为永久）", value: $penalty.duration_seconds, format: .number)
                    .onChange(of: penalty.duration_seconds) { if penalty.duration_seconds != -1 { penalty.ip_enforcement_mode = "account_only" } }
                Text("基准时长（秒），-1 表示永久").bentoType(.caption)
                Picker("执行范围", selection: $penalty.ip_enforcement_mode) {
                    Text("仅账号").tag("account_only")
                    Text("账号和 IP").tag("account_and_ip")
                    if penalty.duration_seconds == -1 { Text("账号永久，IP 限期").tag("account_perm_ip_timed") }
                }
                Toggle("按累犯规则调整时长", isOn: $penalty.apply_escalation)
            }
            DisclosureGroup("适用条款 · 首选为主条款") {
                ForEach(Array(rules.enumerated()), id: \.offset) { _, rule in
                    if let code = rule.rule_code {
                        Toggle(rule.title, isOn: Binding(get: { penalty.rule_codes.contains(code) }, set: { checked in
                            if checked { penalty.rule_codes.append(code) }
                            else { penalty.rule_codes.removeAll { $0 == code } }
                        }))
                    }
                }
            }
            TextField("游戏内可见的理由", text: $penalty.reason_text, axis: .vertical)
            TextField("调整建议的理由", text: $penalty.override_reason, axis: .vertical)
            DisclosureGroup("逐人调整") {
                ForEach($overrides, id: \.subject_id) { $value in
                    if let subject = group.subjects?.first(where: { $0.id == value.subject_id }) {
                        Text(subject.mc_username).bentoType(.cardTitle)
                        Picker("个人处分", selection: $value.punishment_type) {
                            Text("沿用组内方案").tag(String?.none)
                            ForEach(["none", "warn", "mute", "ban"], id: \.self) { Text(McDiscipline.label($0)).tag(Optional($0)) }
                        }.onChange(of: value.punishment_type) { value.duration_seconds = nil }
                        if ["ban", "mute"].contains(value.punishment_type ?? "") {
                            TextField("时长（秒）", value: $value.duration_seconds, format: .number)
                        }
                        TextField("逐人调整理由", text: Binding(get: { value.override_reason ?? "" }, set: { value.override_reason = $0.mcNonempty }))
                    }
                }
            }
        }.textFieldStyle(.roundedBorder)
    }
}

private struct McVerdictPreview: View {
    let plan: McDiscipline.Preview
    var body: some View {
        Text("确认处罚范围").bentoType(.sectionTitle)
        ForEach(plan.blockers ?? [], id: \.self) { Text($0).foregroundStyle(.red) }
        ForEach(plan.warnings ?? [], id: \.self) { Text($0).foregroundStyle(.orange) }
        ForEach(Array(plan.groups.enumerated()), id: \.offset) { _, group in
            BentoCard {
                Text(group.group_name ?? "处罚组").bentoType(.cardTitle)
                Text(group.rule_codes?.joined(separator: "、") ?? "无条款")
                ForEach(Array(group.subjects.enumerated()), id: \.offset) { _, person in
                    Text("\(person.mc_username) · \(McDiscipline.label(person.punishment_type)) · \(person.duration_label ?? "")")
                    Text("\(person.server_scope ?? "—") · \(McDiscipline.label(person.ip_enforcement_mode ?? "")) · 记 \(person.violation_points ?? 0) 分")
                    if let formula = person.formula_label { Text(formula).bentoType(.caption) }
                    if let reason = person.subject_override_reason { Text(reason) }
                }
                if let reason = group.reason_text { Text("游戏内理由 · \(reason)") }
            }
        }
        Text(plan.public_verdict_summary ?? "未填写裁决说明")
    }
}

struct McRulebook: View {
    let services: McServices
    var body: some View {
        McSubpageScaffold(title: "裁量规则库") {
            if services.bootstrapStore.allows(.discipline) {
                AdminList(refreshID: services.changes.discipline) { () async throws -> McDiscipline.Rules in
                    try await services.admin.http.get(McDiscipline.admin + "/rules", requireAuth: true)
                } content: { result in
                    McRulesForm(services: services, book: result.rulebook, permitted: result.access?.can_manage_discipline_rules == true)
                }
            }
        }
    }
}

private struct McRulesForm: View {
    struct Payload: Encodable {
        let title, summary: String
        let rules: [McDiscipline.Rule]
        let config: McDiscipline.Rules.Config
    }
    let services: McServices
    let book: McDiscipline.Rules.Book
    let permitted: Bool
    @State private var config: McDiscipline.Rules.Config
    @State private var rules: [McDiscipline.Rule]

    init(services: McServices, book: McDiscipline.Rules.Book, permitted: Bool) {
        self.services = services
        self.book = book
        self.permitted = permitted
        _config = State(initialValue: book.config)
        _rules = State(initialValue: book.rules)
    }
    @State private var title = ""
    @State private var summary = ""
    private var editable: Bool { permitted && services.bootstrapStore.allows(.rules) }

    var body: some View {
        Text("v\(book.version) · \(book.title)").bentoType(.sectionTitle)
        if let summary = book.summary { Text(summary) }
        ForEach($rules, id: \.rule_code) { $rule in
            BentoCard {
                DisclosureGroup(rule.title) {
                    Text("\(rule.rule_code ?? "—") · \(McDiscipline.label(rule.punishment_type ?? "")) · \(rule.points ?? 0) 分")
                    if let text = rule.summary { Text(text) }
                    if let text = rule.true_criteria { Text("成立条件 · \(text)") }
                    if let text = rule.false_criteria { Text("排除条件 · \(text)") }
                    if editable {
                        TextField("标题", text: $rule.title)
                        TextField("摘要", text: Binding(get: { rule.summary ?? "" }, set: { rule.summary = $0 }), axis: .vertical)
                        Stepper("分数 \(rule.points ?? 0)", value: Binding(get: { rule.points ?? 0 }, set: { rule.points = $0 }), in: 0...20)
                        Toggle("启用", isOn: Binding(get: { rule.enabled == true }, set: { rule.enabled = $0 }))
                    }
                }
            }
        }
        if editable {
            Stepper("申诉上限 \(config.max_appeal_rounds) 轮", value: $config.max_appeal_rounds, in: 1...5)
            Stepper("常规处罚期限 \(config.admin_soft_cap_days) 天", value: $config.admin_soft_cap_days, in: 1...365)
            Toggle("高危裁决须审批", isOn: $config.require_approval_for_high_risk)
            TextField("版本标题", text: $title)
            TextField("修改说明", text: $summary, axis: .vertical)
            McCaseSubmit(title: "发布新版本", services: services, disabled: title.mcTrimmed.isEmpty || rules.isEmpty,
                confirmation: "确认将这 \(rules.count) 条规则发布为新的裁量版本？") {
                let current: McDiscipline.Rules = try await services.admin.http.get(McDiscipline.admin + "/rules", requireAuth: true)
                guard current.rulebook.version == book.version else {
                    throw NSError(domain: "MC", code: 409, userInfo: [NSLocalizedDescriptionKey: "规则库已更新，请重新进入并核对。"])
                }
                try await services.admin.http.postNoContent(McDiscipline.admin + "/rules",
                    body: Payload(title: title, summary: summary, rules: rules, config: config))
            }
        }
    }
}
#endif
