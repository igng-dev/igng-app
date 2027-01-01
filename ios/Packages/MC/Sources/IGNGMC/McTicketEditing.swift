import Foundation

extension McTicketAccessRule {
    static let groups = ["mc.tech.admin", "mc.discipline.admin", "mc.chat.admin"]
    static func label(_ code: String) -> String {
        switch code {
        case "mc.tech.admin": "技术管理"
        case "mc.discipline.admin": "裁决管理"
        case "mc.chat.admin": "社群管理"
        default: code
        }
    }

    var summary: String {
        let title: String
        switch scope {
        case "public": title = "公开"
        case "owner": title = "仅服主"
        case "staff": title = (groupCodes ?? []).map(Self.label).joined(separator: "、")
        default: title = groupCode == "mc.admin" ? "管理组" : Self.label(groupCode)
        }
        return title + (targetGroupEnabled ? " + 涉事玩家" : "")
    }

    static func staff(_ codes: [String] = groups) -> Self {
        var rule = Self(groupCode: "mc.admin", targetGroupEnabled: false)
        rule.scope = "staff"
        rule.groupCodes = codes
        return rule
    }

    mutating func setScope(_ value: String) {
        scope = value
        groupCode = value == "public" ? "PUBLIC" : value == "owner" ? "platform.superadmin" : "mc.admin"
        groupCodes = value == "staff" ? Self.groups : []
    }
}

extension McTicketAccessPolicy {
    static let staff = Self(view: .staff(), participate: .staff(), manage: .staff())
    static var owner: Self {
        var rule = McTicketAccessRule.staff()
        rule.setScope("owner")
        return Self(view: rule, participate: rule, manage: rule)
    }

    func error(hasTargets: Bool) -> String? {
        let all = [view, participate, manage]
        if all.contains(where: { $0.scope == "staff" && $0.groupCodes?.isEmpty != false }) { return "请选择至少一个管理组" }
        if !hasTargets && all.contains(where: \.targetGroupEnabled) { return "请先选择涉事玩家" }
        for (outer, inner) in zip(all, all.dropFirst()) {
            if inner.targetGroupEnabled && !outer.targetGroupEnabled { return "请先为涉事玩家授予上一级权限" }
            if outer.scope == "public" || inner.scope == "owner" { continue }
            if inner.scope == "public" || outer.scope == "owner" ||
                !Set(inner.groupCodes ?? []).isSubset(of: Set(outer.groupCodes ?? [])) {
                return "参与范围不能超出查看范围，管理范围不能超出参与范围"
            }
        }
        return nil
    }
}

#if os(iOS)
import SwiftUI
import IGNGCore

struct McPolicyEditor: View {
    @Binding var policy: McTicketAccessPolicy
    let manage: Bool
    let hasTargets: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: BentoSpacing.small) {
            if manage {
                HStack {
                    Button("默认管理组") { policy = .staff }
                    Button("仅服主") { policy = .owner }
                }.buttonStyle(.borderless)
            }
            rule("查看", $policy.view)
            rule("参与", $policy.participate)
            if manage {
                rule("管理", $policy.manage)
            } else {
                Text("管理 · \(policy.manage.summary)（限发起人或服主修改）").bentoType(.caption)
            }
            if let error = policy.error(hasTargets: hasTargets) { Text(error).foregroundStyle(.red).bentoType(.caption) }
        }
    }

    private func rule(_ title: String, _ value: Binding<McTicketAccessRule>) -> some View {
        DisclosureGroup("\(title) · \(value.wrappedValue.summary)") {
            Picker(title, selection: Binding(
                get: { value.wrappedValue.scope ?? "staff" },
                set: { value.wrappedValue.setScope($0) }
            )) {
                Text("公开").tag("public")
                Text("管理组").tag("staff")
                Text("仅服主").tag("owner")
            }.pickerStyle(.segmented)
            if value.wrappedValue.scope == "staff" {
                ForEach(McTicketAccessRule.groups, id: \.self) { code in
                    Toggle(McTicketAccessRule.label(code), isOn: Binding(
                        get: { value.wrappedValue.groupCodes?.contains(code) == true },
                        set: { selected in
                            var codes = Set(value.wrappedValue.groupCodes ?? [])
                            if selected { codes.insert(code) } else { codes.remove(code) }
                            value.wrappedValue.groupCodes = codes.sorted()
                        }
                    ))
                }
            }
            Toggle("包含涉事玩家", isOn: value.targetGroupEnabled)
        }
    }
}

struct McEditTicket: View {
    @Environment(\.dismiss) private var dismiss
    let operations: McTicketOperations
    let original: McTicketDetailDTO
    let saved: (McTicketDetailDTO) -> Void
    @State private var title: String
    @State private var type: String
    @State private var targets: String
    @State private var policy: McTicketAccessPolicy
    @State private var error: String?
    @State private var saving = false

    init(operations: McTicketOperations, original: McTicketDetailDTO, saved: @escaping (McTicketDetailDTO) -> Void) {
        self.operations = operations
        self.original = original
        self.saved = saved
        _title = State(initialValue: original.title)
        _type = State(initialValue: original.type)
        _targets = State(initialValue: original.targets.compactMap(\.mcUsername).joined(separator: ", "))
        _policy = State(initialValue: original.accessPolicy)
    }

    private var names: [String] {
        targets.components(separatedBy: CharacterSet(charactersIn: ",，、\n")).compactMap(\.mcNonempty)
    }

    var body: some View {
        NavigationStack {
            Form {
                TextField("工单标题", text: $title)
                Picker("类型", selection: $type) {
                    ForEach(["feedback", "report", "appeal"], id: \.self) { Text(McTicketLabels.typeLabel($0)).tag($0) }
                }
                TextField("涉事玩家，多个用逗号分隔", text: $targets, axis: .vertical)
                if original.canManagePolicy == true {
                    Section("权限分配") {
                        McPolicyEditor(policy: $policy, manage: original.canManageAdminPolicy == true, hasTargets: !names.isEmpty)
                    }
                }
                if let error { Text(error).foregroundStyle(.red) }
            }
            .navigationTitle("编辑工单")
            .disabled(saving)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { Task { await save() } }
                    .disabled(saving || title.mcTrimmed.isEmpty || policy.error(hasTargets: !names.isEmpty) != nil)
                }
            }
        }
    }

    private func save() async {
        guard !saving else { return }
        saving = true
        defer { saving = false }
        let changes = McUpdateTicketPayload(title: title.mcTrimmed, ticketType: type,
            targets: names == original.targets.compactMap(\.mcUsername) ? nil : names,
            accessPolicy: policy == original.accessPolicy ? nil : policy)
        do {
            saved(try await operations.update(etag: original.etag, changes: changes))
            dismiss()
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}

struct McMessageEditor: View {
    @Environment(\.dismiss) private var dismiss
    let operations: McTicketOperations
    let message: McTicketMessageDTO
    let allowEdit: Bool
    let saved: () async -> Void
    @State private var text = ""
    @State private var history: [McTicketRevisions.Revision] = []
    @State private var before: Int?
    @State private var error: String?
    @State private var busy = false

    var body: some View {
        NavigationStack {
            Form {
                if allowEdit {
                    TextEditor(text: $text).frame(minHeight: 140)
                    Button("保存修改") {
                        Task {
                            guard !busy else { return }
                            busy = true
                            defer { busy = false }
                            do {
                                try await operations.edit(message, text: text.mcTrimmed)
                                await saved()
                                dismiss()
                            } catch { self.error = McErrorMapper.message(for: error) }
                        }
                    }.disabled(busy || text.mcTrimmed.isEmpty || text == message.content)
                } else { Text(message.content) }
                if let error { Text(error).foregroundStyle(.red) }
                Section("修改历史") {
                    ForEach(history) { row in
                        VStack(alignment: .leading) {
                            Text(IgngFormatters.shortDateTime(row.created_at)).bentoType(.caption)
                            Text(row.previous_content)
                        }
                    }
                    if before != nil || (history.isEmpty && (message.editCount ?? 0) > 0) {
                        Button("加载更早记录") { Task { await load() } }.disabled(busy)
                    }
                }
            }
            .navigationTitle("工单消息")
            .toolbar { Button("关闭") { dismiss() } }
            .task {
                text = message.content
                if (message.editCount ?? 0) > 0 { await load() }
            }
        }
    }

    private func load() async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let result = try await operations.revisions(message, before: before)
            history.append(contentsOf: result.revisions)
            before = result.next_before
            error = nil
        } catch { self.error = McErrorMapper.message(for: error) }
    }
}
#endif
