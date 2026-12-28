import Foundation
import IGNGCore

/// Keep the selected node and its siblings together. A refreshed or filtered
/// directory must never lend its row indices to an already presented sheet.
struct InkManagedNode: Identifiable {
    let id: String
    let workID: Int
    let version: Int
    let row: InkJSONObject
    let siblings: [InkJSONObject]
    let index: Int
    let nodes: [InkJSONObject]
    let gallery: Bool

    init?(id: String, book: InkJSONObject, siblings: [InkJSONObject]) {
        guard !id.isEmpty, book.num("id") > 0,
              let index = siblings.firstIndex(where: { $0.str("id") == id }) else { return nil }
        self.id = id
        workID = book.num("id")
        version = book.num("version")
        row = siblings[index]
        self.siblings = siblings
        self.index = index
        nodes = book.rows("nodes")
        gallery = book.str("type") == "GALLERY"
    }

    var canDelete: Bool {
        row.str("kind") != "FOLDER" || !nodes.contains { $0.str("parentId") == id }
    }

    var destinations: [InkJSONObject] {
        guard ["CHAPTER", "IMAGE"].contains(row.str("kind")) else { return [] }
        var folders = nodes.filter {
            $0.str("space") != "SUPPLEMENTAL" && $0.str("kind") == "FOLDER"
                && $0.str("parentId").isEmpty && !$0.str("id").isEmpty
        }.sorted { $0.num("order") < $1.num("order") }
        if !gallery { folders.insert(["id": .string(""), "name": .string("根目录")], at: 0) }
        return folders.filter { $0.str("id") != row.str("parentId") }
    }

    func move(to parent: String) -> [InkJSONObject] {
        guard destinations.contains(where: { $0.str("id") == parent }) else { return [] }
        let children = nodes.filter { $0.str("space") != "SUPPLEMENTAL" && $0.str("parentId") == parent }
        guard let order = Self.nextOrder(children) else { return [] }
        return [["id": .string(id), "parentId": parent.isEmpty ? .null : .string(parent), "order": .int(order)]]
    }

    static func nextOrder(_ children: [InkJSONObject]) -> Int64? {
        let last = children.map { $0.num("order") }.max() ?? -1
        return last < Int.max ? Int64(last + 1) : nil
    }

    func reorder(to target: Int) -> [InkJSONObject] {
        guard siblings.indices.contains(target), index != target else { return [] }
        var copy = siblings
        let moved = copy.remove(at: index)
        copy.insert(moved, at: target)
        return copy.enumerated().compactMap { offset, entry in
            guard entry.num("order") != offset else { return nil }
            return ["id": .string(entry.str("id")), "order": .int(Int64(offset))]
        }
    }
}

#if os(iOS)
import SwiftUI

struct InkCreatorArtwork: View {
    let context: InkAppContext
    let workID: Int
    let mediaID: String
    @State private var image: UIImage?
    @State private var challenge: String?
    @State private var caption = "图片预览"
    @State private var refresh = 0

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().scaledToFit().accessibilityLabel("作品图片")
            } else if let challenge, let owner = context.activeUserID {
                Button("图片限制查看，确认查看") {
                    if context.creatorRepository.confirmImage(ownerID: owner, workID: workID, id: mediaID, challenge: challenge) {
                        refresh += 1
                    }
                }
            } else {
                Label(caption, systemImage: "photo").bentoType(.caption)
            }
        }
        .task(id: "\(workID):\(mediaID):\(refresh)") {
            image = nil
            challenge = nil
            caption = "图片预览"
            guard !mediaID.isEmpty, let owner = context.activeUserID, context.isCurrentAccount,
                  let response = try? await context.creatorRepository.creatorImage(
                    ownerID: owner, workID: workID, id: mediaID
                  ), !Task.isCancelled, context.isCurrentAccount else { return }
            switch response.state {
            case "WARN_IMAGE":
                challenge = response.challenge
                caption = "图片限制查看"
            case "LIMITED_PLACEHOLDER": caption = "图片限制查看"
            case "PENDING_PLACEHOLDER": caption = "图片正在审核"
            case "IMAGE", nil:
                guard let raw = await InkImageUploadHelper.prepareJPEG(from: response.data, maxDimension: 800),
                      !Task.isCancelled, context.isCurrentAccount else { return }
                image = UIImage(data: raw)
            default: caption = "图片不可用"
            }
        }
    }
}

struct InkNodeManagementSheet: View {
    enum Action {
        case save([InkJSONObject])
        case edit
        case delete
        case restore(revision: Int, base: Int)
    }

    let context: InkAppContext
    let node: InkManagedNode
    let readOnly: Bool
    let apply: (Action) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var confirmDelete = false
    @State private var history: InkJSONObject?
    @State private var restoreID: Int?
    @State private var failure: String?
    @State private var loading = false

    init(context: InkAppContext, node: InkManagedNode, readOnly: Bool, apply: @escaping (Action) -> Void) {
        self.context = context
        self.node = node
        self.readOnly = readOnly
        self.apply = apply
        _name = State(initialValue: node.row.str("name"))
    }

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader(history == nil ? "管理内容" : "历史版本", onBack: {
                if history != nil { history = nil } else { dismiss() }
            }) {
                Button("完成") { dismiss() }
            }
            if let history {
                revisions(history)
            } else {
                actions
            }
        }
        .presentationDetents([.medium, .large])
    }

    private var actions: some View {
        BentoListPage("") {
            if node.row.str("kind") == "IMAGE" {
                InkCreatorArtwork(context: context, workID: node.workID, mediaID: node.row.str("mediaId"))
                    .frame(maxWidth: .infinity, maxHeight: 280)
            }
            if readOnly {
                Text("请联网刷新目录后再操作").bentoType(.caption)
            }
            BentoCard {
                TextField("名称", text: $name).textFieldStyle(.roundedBorder)
                HStack {
                    Button("重命名") {
                        guard let clean = name.nilIfBlank else { return }
                        apply(.save([["id": .string(node.id), "name": .string(clean)]]))
                    }
                    .disabled(name.nilIfBlank == nil || name.nilIfBlank == node.row.str("name"))
                    Button("上移") { apply(.save(node.reorder(to: node.index - 1))) }
                        .disabled(node.index == 0)
                    Button("下移") { apply(.save(node.reorder(to: node.index + 1))) }
                        .disabled(node.index == node.siblings.count - 1)
                }
                .buttonStyle(BentoSecondaryButtonStyle())
                if !node.destinations.isEmpty {
                    Menu("移动到") {
                        ForEach(Array(node.destinations.enumerated()), id: \.offset) { _, destination in
                            Button(destination.str("name").nilIfBlank ?? "未命名") {
                                apply(.save(node.move(to: destination.str("id"))))
                            }
                        }
                    }
                }
                if node.gallery && node.row.str("kind") == "FOLDER" {
                    Button("话数与作者的话") { apply(.edit) }
                }
                Button("历史版本") { Task { await loadHistory() } }
                if loading { ProgressView() }
                if let failure { Text(failure).bentoType(.caption) }
                Button("删除", role: .destructive) { confirmDelete = true }
                    .disabled(!node.canDelete)
                if !node.canDelete { Text("请先移走或删除目录内的内容。").bentoType(.caption) }
            }
            .disabled(loading || readOnly)
        }
        .alert("删除「\(node.row.str("name"))」？", isPresented: $confirmDelete) {
            Button("取消", role: .cancel) {}
            Button("删除", role: .destructive) { apply(.delete) }
        } message: { Text("云端草稿中的这条内容将被移除。") }
    }

    private func revisions(_ result: InkJSONObject) -> some View {
        BentoListPage("") {
            if result.rows("revisions").isEmpty {
                BentoEmptyState(symbol: "clock", title: "暂无历史版本")
            }
            ForEach(Array(result.rows("revisions").enumerated()), id: \.offset) { _, rev in
                BentoCard {
                    Text("\(rev.str("name")) · v\(rev.num("version"))").bentoType(.cardTitle)
                    Text("\(String(rev.str("createdAt").prefix(10))) · \(rev.str("preview"))")
                        .bentoType(.caption).lineLimit(2)
                    Button("恢复此版本") { restoreID = rev.num("id") }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        .disabled(readOnly || rev.num("id") <= 0 || result.num("currentVersion") <= 0)
                }
            }
        }
        .alert("恢复历史版本？", isPresented: Binding(
            get: { restoreID != nil }, set: { if !$0 { restoreID = nil } }
        ), presenting: restoreID) { id in
            Button("取消", role: .cancel) {}
            Button("恢复", role: .destructive) { apply(.restore(revision: id, base: result.num("currentVersion"))) }
        } message: { _ in Text("当前云端草稿将被替换，已发布内容不变。") }
    }

    private func loadHistory() async {
        guard !loading, let owner = context.activeUserID, context.isCurrentAccount else { return }
        loading = true
        failure = nil
        defer { loading = false }
        do {
            let response = try await context.creatorRepository.query(
                ownerID: owner, op: "history", workID: node.workID, id: node.id
            )
            guard response.str("nodeId") == node.id else {
                failure = "历史版本不匹配，请刷新目录后重试。"
                return
            }
            history = response
        } catch { failure = InkErrorMapper.describe(error) }
    }
}
#endif
