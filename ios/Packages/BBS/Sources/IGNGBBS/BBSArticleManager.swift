#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSArticleManager: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.dismiss) private var dismiss
    let post: BBSPostSummaryDTO
    let trashed: Bool

    @State private var detail: BBSCreatorPostDetailDTO?
    @State private var busy = false
    @State private var error: String?
    @State private var confirmation: Confirmation?
    @State private var query = ""
    @State private var candidates: [BBSUserBriefDTO] = []
    @State private var permission = "edit"
    @State private var plan = Date.now
    @State private var authorLimited = false
    @State private var allowLateRelease = false

    private struct Confirmation {
        let title: String
        let run: @MainActor () async throws -> Void
    }

    var body: some View {
        NavigationStack {
            Form {
                if let error { Text(error).foregroundStyle(.red) }
                Section { Text(post.title).bentoType(.cardTitle) }
                if trashed {
                    Button("恢复到草稿") {
                        confirm("恢复为草稿，不自动发布？") {
                            try await request(.restore, version: post.workspaceVersion)
                        }
                    }
                } else if let detail {
                    if detail.isOwner {
                        if bbs.bootstrap?.articleSchedulingEnabled == true { schedule(detail) }
                        collaborators(detail)
                    }
                    actions(detail)
                } else if error == nil {
                    ProgressView()
                } else {
                    Button("重试") { Task { await load() } }
                }
            }
            .disabled(busy)
            .interactiveDismissDisabled(busy)
            .navigationTitle("管理文章")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("完成") { dismiss() }.disabled(busy) }
            }
            .task { if !trashed { await load() } }
            .alert(confirmation?.title ?? "", isPresented: Binding(
                get: { confirmation != nil }, set: { if !$0 { confirmation = nil } }
            ), presenting: confirmation) { item in
                Button("取消", role: .cancel) {}
                Button("确认") { submit(item.run) }
            }
        }
    }

    private func schedule(_ detail: BBSCreatorPostDetailDTO) -> some View {
        Section("定时发布") {
            if let scheduled = detail.scheduled {
                Text(scheduled.title).bentoType(.bodyMedium)
                Text(scheduled.content).lineLimit(3).bentoType(.caption)
            }
            Toggle("限制查看本次发布的草稿", isOn: $authorLimited)
            Text("跳过本文审核，打开前会有提醒。仅自己可见时也会提醒。").bentoType(.caption)
            Toggle("允许最多延后 15 分钟发布", isOn: $allowLateRelease)
            Text("需要先审核时，等到结论再发。关闭后若错过指定时间，需要重新排期。").bentoType(.caption)
            DatePicker("北京时间", selection: $plan, displayedComponents: [.date, .hourAndMinute])
                .environment(\.timeZone, Self.beijing)
            if detail.scheduleVersion != nil {
                Button("修改时间") {
                    confirm("修改现有计划的时间和延迟选项，保留原发布版本？") {
                        try await request(.reschedule, version: detail.workspaceVersion, scheduled: plan)
                    }
                }.disabled(plan <= .now)
                if authorLimited {
                    Button("按限制查看立即发布") {
                        confirm("取消排期，跳过审核并立即发布云端已保存的草稿？") {
                            try await request(.submit, version: detail.workspaceVersion, replace: detail.scheduleVersion)
                        }
                    }.disabled(!detail.canPublish)
                }
                Button("取消定时", role: .destructive) {
                    confirm("取消当前定时发布计划？") { try await request(.cancel, version: detail.workspaceVersion) }
                }
            }
            Button(detail.scheduleVersion == nil ? "确认定时" : "用最新草稿替换定时计划") {
                confirm("将云端已保存的草稿安排在所选时间发布？") {
                    try await request(.schedule, version: detail.workspaceVersion, scheduled: plan,
                                      replace: detail.scheduleVersion)
                }
            }.disabled(plan <= .now || !detail.canPublish)
        }
    }

    @ViewBuilder private func collaborators(_ detail: BBSCreatorPostDetailDTO) -> some View {
        Section("邀请协作者") {
            TextField("搜索用户名或昵称", text: $query).submitLabel(.search)
                .onSubmit { search() }
                .onChange(of: query) { _, _ in candidates = [] }
            Button("查找用户") { search() }.disabled(trimmedQuery.isEmpty)
            Picker("协作权限", selection: $permission) {
                Text("编辑协作").tag("edit")
                Text("仅署名致谢").tag("view_credit")
            }.pickerStyle(.segmented)
            ForEach(candidates) { user in
                Button("邀请 \(user.displayName) (@\(user.username))") {
                    confirm("邀请 \(user.displayName) 协作？") {
                        try await bbs.creator.invite(user, to: post.id, permission: permission)
                        query = ""
                        await load()
                    }
                }
            }
        }
        if !detail.pendingInvites.isEmpty {
            Section("待回复邀请") {
                ForEach(detail.pendingInvites) { invite in
                    Text(invite.targetUser?.displayName ?? invite.counterparty?.displayName ?? invite.roleTitle)
                }
            }
        }
        if !detail.collaborators.isEmpty {
            Section("当前协作者") {
                ForEach(detail.collaborators) { person in
                    let name = person.user?.displayName ?? person.roleTitle
                    VStack(alignment: .leading, spacing: 8) {
                        Text("\(name) · \(person.roleTitle)")
                        let permission = person.permission == "edit" ? "view_credit" : "edit"
                        let label = permission == "edit" ? "允许编辑" : "改为仅署名"
                        Button(label) {
                            confirm("\(name) · \(label)？") {
                                try await bbs.creator.changePermission(permission, on: post.id, collaboratorID: person.id)
                                await load()
                            }
                        }
                        if person.permission == "edit" {
                            Button(person.canPublish ? "撤销发布权限" : "允许发布") {
                                confirm("更新 \(name) 的发布权限？") {
                                    try await bbs.creator.articleAction(post.id, .init(
                                        action: .permission, expectedVersion: detail.workspaceVersion,
                                        collaboratorID: person.id, canPublish: !person.canPublish
                                    ))
                                    await load()
                                }
                            }
                        }
                        Button("移除协作者", role: .destructive) {
                            confirm("移除协作者 \(name)？") {
                                try await bbs.creator.removeCollaborator(person, from: post.id)
                                await load()
                            }
                        }
                    }.buttonStyle(.borderless)
                }
            }
        }
    }

    private func actions(_ detail: BBSCreatorPostDetailDTO) -> some View {
        Section("文章操作") {
            if detail.canEdit && detail.moderationStatus == "pending" && detail.scheduleVersion == nil {
                Button("撤回送审") {
                    confirm("撤回当前送审内容？") {
                        try await bbs.creator.withdrawSubmission(post.id)
                        bbs.showToast("已撤回送审", kind: .success)
                        dismiss()
                    }
                }
            }
            if detail.isOwner {
                Button("复制为私密草稿") {
                    confirm("复制这篇文章为新的私密草稿？") {
                        try await request(.copy, version: detail.workspaceVersion)
                    }
                }
                if detail.status == 0 {
                    Button("撤回为草稿", role: .destructive) {
                        confirm("停止公开展示并撤回为草稿？") {
                            try await request(.unpublish, version: detail.workspaceVersion)
                        }
                    }
                }
                Button("移入回收站", role: .destructive) {
                    confirm("停止公开展示并取消定时、审核与申诉？30 天内可恢复为草稿。") {
                        try await request(.trash, version: detail.workspaceVersion)
                    }
                }
            }
        }
    }

    private static let beijing = TimeZone(identifier: "Asia/Shanghai") ?? .gmt
    private var trimmedQuery: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func search() {
        let term = trimmedQuery
        guard !term.isEmpty else { return }
        submit {
            candidates = try await bbs.posts.searchUsers(query: term).data
            if candidates.isEmpty { error = "未找到匹配的用户" }
        }
    }

    private func confirm(_ title: String, run: @escaping @MainActor () async throws -> Void) {
        confirmation = Confirmation(title: title, run: run)
    }

    private func submit(_ run: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        error = nil
        Task {
            defer { busy = false }
            do { try await run() }
            catch { self.error = BBSErrorMapper.friendlyMessage(for: error) }
        }
    }

    private func request(_ action: BBSArticleAction.Action, version: Int, scheduled: Date? = nil, replace: Int? = nil) async throws {
        let result = try await bbs.creator.articleAction(post.id, .init(
            action: action, expectedVersion: version,
            replaceVersion: replace ?? ([.cancel, .reschedule].contains(action) ? detail?.scheduleVersion : nil),
            scheduledAt: scheduled?.ISO8601Format(),
            authorLimited: [.schedule, .submit].contains(action) ? authorLimited : nil,
            allowLateRelease: [.schedule, .reschedule].contains(action) ? allowLateRelease : nil
        ))
        guard result.postID == post.id else {
            error = "返回的文章编号不匹配，请刷新后核对。"
            return
        }
        bbs.showToast(action == .submit || action == .schedule ? result.publicationLabel : "文章操作已完成", kind: .success)
        dismiss()
    }

    private func load() async {
        error = nil
        do {
            let value = try await bbs.creator.getPostDetail(post.id)
            guard !Task.isCancelled else { return }
            detail = value
            authorLimited = value.authorLimited ?? false
            allowLateRelease = value.allowLateRelease ?? false
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = Self.beijing
            let tomorrow = calendar.date(byAdding: .day, value: 1, to: .now) ?? .now
            plan = value.scheduledAt.flatMap { try? Date($0, strategy: .iso8601) }
                ?? calendar.date(bySettingHour: 20, minute: 0, second: 0, of: tomorrow) ?? tomorrow
        } catch { self.error = BBSErrorMapper.friendlyMessage(for: error) }
    }
}
#endif
