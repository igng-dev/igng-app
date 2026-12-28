#if os(iOS)
import IGNGCore
import SwiftUI

struct InkCreatorReviewDetail: View {
    let context: InkAppContext
    let workID: Int
    let submissionID: String
    let onComplete: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var snapshot: InkJSONObject = [:]
    @State private var reason = ""
    @State private var grounds = "MISREAD"
    @State private var failure: String?
    @State private var busy = false
    @State private var confirmWithdraw = false
    @State private var confirmAppeal = false

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader("审核详情")
            BentoListPage("", onRefresh: { await load() }) {
                if busy { ProgressView() }
                if let failure { BentoErrorState(message: failure) { Task { await load() } } }
                if !snapshot.isEmpty {
                    BentoCard {
                        Text("\(snapshot.str("displayName")) · v\(snapshot.num("version"))").bentoType(.cardTitle)
                        Text("\(snapshot.str("status")) · \(snapshot.str("createdAt").prefix(10))").bentoType(.caption)
                        Text(snapshot.str("reason").nilIfBlank ?? snapshot.sub("disposition").str("reason"))
                        Text(summary).textSelection(.enabled)
                    }
                    if snapshot.sub("actions").flag("canWithdraw") {
                        Button("撤回审核", role: .destructive) { confirmWithdraw = true }
                            .disabled(busy)
                    }
                    if snapshot.sub("actions").flag("canAppeal") {
                        BentoCard {
                            Picker("申诉依据", selection: $grounds) {
                                Text("内容误读").tag("MISREAD")
                                Text("上下文").tag("CONTEXT")
                                Text("条款不适用").tag("WRONG_RULE")
                                Text("有证明").tag("HAVE_PROOF")
                                Text("其他").tag("OTHER")
                            }
                            TextField("申诉理由", text: $reason, axis: .vertical).lineLimit(4...10)
                            Button("提交申诉") { confirmAppeal = true }
                                .buttonStyle(BentoButtonStyle()).disabled(busy || reason.nilIfBlank == nil)
                        }
                    }
                }
            }
        }
        .interactiveDismissDisabled(busy)
        .task { await load() }
        .alert("撤回这次审核？", isPresented: $confirmWithdraw) {
            Button("取消", role: .cancel) {}
            Button("确认", role: .destructive) { Task { await submit(appeal: false) } }
        } message: { Text("草稿将保留，可编辑后再次提交。") }
        .alert("提交申诉？", isPresented: $confirmAppeal) {
            Button("取消", role: .cancel) {}
            Button("确认") { Task { await submit(appeal: true) } }
        } message: { Text("申诉将进入自动复核，请确认已写清理由。") }
    }

    private var summary: String {
        let payload = snapshot.sub("snapshotPayload")
        var paragraphs = ["name", "summary", "authorNote"].map { payload.str($0) }
        for block in payload.rows("blocks") {
            paragraphs.append(block.str("type") == "text"
                ? block.rows("runs").map { $0.str("text") }.joined()
                : (block.str("caption").nilIfBlank ?? "〔插图或分隔线〕"))
        }
        for row in payload.rows("contents") + payload.rows("hiddenEntries") {
            paragraphs.append(row.str("title") + " " + row.str("body"))
        }
        return paragraphs.compactMap(\.nilIfBlank).joined(separator: "\n").nilIfBlank
            ?? payload.str("markdown").nilIfBlank ?? payload.str("description")
    }

    private func load() async {
        guard !busy, let owner = context.activeUserID, context.isCurrentAccount else { return }
        busy = true
        failure = nil
        defer { busy = false }
        do {
            snapshot = try await context.creatorRepository.query(
                ownerID: owner, op: "submission", workID: workID, id: submissionID
            )
        } catch { failure = InkErrorMapper.describe(error) }
    }

    private func submit(appeal: Bool) async {
        guard !busy, let owner = context.activeUserID, context.isCurrentAccount else { return }
        let id = snapshot.num("snapshotId") > 0 ? snapshot.num("snapshotId") : snapshot.num("targetId")
        guard id > 0 else { failure = "该记录暂无审核快照"; return }
        let input: InkJSONObject = appeal ? [
            "targetType": .string("SNAPSHOT"), "targetId": .int(Int64(id)),
            "reason": .string(reason), "grounds": .string(grounds)
        ] : [
            "snapshotId": .int(Int64(id)), "resourceId": .string(snapshot.str("resourceId")),
            "resourceType": .string(snapshot.str("resourceType"))
        ]
        busy = true
        defer { busy = false }
        do {
            _ = try await context.creatorRepository.command(
                ownerID: owner, op: appeal ? "appeal" : "withdraw", workID: workID, input: input
            )
            dismiss()
            onComplete()
        } catch { failure = InkErrorMapper.describe(error) }
    }
}
#endif
