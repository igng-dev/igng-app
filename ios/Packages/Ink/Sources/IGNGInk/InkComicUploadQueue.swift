import Foundation
import IGNGCore
import Observation

struct InkComicBatch: Codable, Identifiable, Equatable, Sendable {
    struct Page: Codable, Identifiable, Equatable, Sendable {
        let id: UUID
        var mediaID: String?
        var imageOptions: InkImageOptions?
    }

    enum Status: String, Codable, Sendable {
        case waiting = "等待上传", uploading = "正在上传", saving = "正在保存排页"
        case retry = "等待重试", paused = "已暂停", completed = "已完成"
    }

    let id: UUID
    let work: Int
    let folder: String
    let title: String
    let unmeteredOnly: Bool
    var pages: [Page]
    var status: Status = .waiting
    var attempts = 0
    var reason: String?
    var finished: Int { pages.filter { $0.mediaID != nil }.count }
    var eligible: Bool { status != .paused && status != .completed }

    func changes(in draft: InkJSONObject) throws -> [InkJSONObject] {
        guard draft.num("bodyFormatVersion") == 2, draft.num("id") == work, draft.num("version") > 0 else {
            throw InkTransferError("作品或版本信息有误，请刷新目录")
        }
        let nodes = draft.rows("nodes")
        guard !folder.isEmpty, nodes.contains(where: {
            $0.str("id") == folder && $0.str("kind") == "FOLDER" && $0.str("parentId").isEmpty
        }) else { throw InkTransferError("目标话已删除，请重新排页") }
        guard !pages.isEmpty, pages.allSatisfy({ $0.mediaID?.nilIfBlank != nil }) else {
            throw InkTransferError("画页未全部上传")
        }
        let ids = Set(pages.map { $0.id.uuidString.lowercased() })
        let existing = nodes.filter { ids.contains($0.str("id")) }
        // The previous save may have committed just before suspension. Recognize
        // complete matches, but never blindly resubmit a partially changed batch.
        if !existing.isEmpty {
            guard existing.count == pages.count, pages.allSatisfy({ page in
                existing.contains { $0.str("id") == page.id.uuidString.lowercased() &&
                    $0.str("mediaId") == page.mediaID && $0.str("parentId") == folder }
            }) else { throw InkTransferError("页面已变化，请先核对目录") }
            return []
        }
        let children = nodes.filter { $0.str("parentId") == folder && $0.str("space") != "SUPPLEMENTAL" }
        guard let offset = InkManagedNode.nextOrder(children), offset >= 0, offset < Int.max - pages.count else {
            throw InkTransferError("画页顺序异常")
        }
        return pages.enumerated().map { index, page in
            let order = offset + Int64(index)
            return [
                "id": .string(page.id.uuidString.lowercased()), "parentId": .string(folder), "order": .int(order),
                "name": .string("第\(order + 1)页"), "kind": .string("IMAGE"), "space": .string("BODY"),
                "mediaId": .string(page.mediaID ?? "")
            ]
        }
    }
}

/// One atomic manifest per batch. Private page images stay out of iCloud
/// backups and are discarded only after a successful directory commit.
actor InkComicBatchStore {
    private var root: URL

    init(owner: Int64, base: URL = .applicationSupportDirectory) {
        root = base.appending(path: "InkComicUploads/\(owner)", directoryHint: .isDirectory)
    }

    private func prepare() throws {
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try root.setResourceValues(values)
    }

    private func manifest(_ id: UUID) -> URL { root.appendingPathComponent(id.uuidString + ".json") }
    private func file(_ id: UUID) -> URL { root.appendingPathComponent(id.uuidString + ".jpg") }

    func load() throws -> [InkComicBatch] {
        try prepare()
        let urls = try FileManager.default.contentsOfDirectory(
            at: root, includingPropertiesForKeys: [.creationDateKey]
        ).filter { $0.pathExtension == "json" }
        return try urls.sorted {
            let left = try $0.resourceValues(forKeys: [.creationDateKey]).creationDate ?? .distantPast
            let right = try $1.resourceValues(forKeys: [.creationDateKey]).creationDate ?? .distantPast
            return left < right
        }.map { try JSONDecoder().decode(InkComicBatch.self, from: Data(contentsOf: $0)) }
    }

    func write(_ batch: InkComicBatch) throws {
        try prepare()
        try JSONEncoder().encode(batch).write(to: manifest(batch.id), options: [.atomic])
    }

    func stage(_ bytes: Data, page: UUID) throws {
        try prepare()
        try bytes.write(to: file(page), options: [.atomic])
    }

    func bytes(_ page: UUID) throws -> Data { try Data(contentsOf: file(page)) }

    func removePages(_ pages: [InkComicBatch.Page]) {
        for page in pages { try? FileManager.default.removeItem(at: file(page.id)) }
    }

    func remove(_ id: UUID) throws { try FileManager.default.removeItem(at: manifest(id)) }
}

@MainActor @Observable
final class InkComicUploadQueue {
    private(set) var jobs: [InkComicBatch] = []
    private(set) var message: String?
    private let owner: Int64
    private let repository: InkCreatorRepository
    let store: InkComicBatchStore
    private let network: any InkNetworkInspecting
    private let accountMatches: @MainActor () -> Bool
    private var ready = false
    private var active = false
    @ObservationIgnored private var worker: Task<Void, Never>?
    private var running: UUID?

    init(owner: Int64, repository: InkCreatorRepository,
         network: any InkNetworkInspecting = SystemInkNetworkInspector(),
         store: InkComicBatchStore? = nil, accountMatches: @escaping @MainActor () -> Bool) {
        self.owner = owner
        self.repository = repository
        self.network = network
        self.store = store ?? InkComicBatchStore(owner: owner)
        self.accountMatches = accountMatches
        network.observeChanges { [weak self] in
            Task { @MainActor in self?.networkChanged() }
        }
    }

    func activate() async {
        active = true
        if !ready {
            do {
                jobs = try await store.load()
                for index in jobs.indices where jobs[index].eligible { jobs[index].status = .waiting }
                ready = true
            } catch { message = "读取上传队列失败，请检查本机存储空间。" }
        }
        schedule()
    }

    func suspend() {
        active = false
        worker?.cancel()
    }

    func enqueue(_ batch: InkComicBatch) async throws {
        guard ready, accountMatches() else { throw InkTransferError("队列尚未就绪，请重试") }
        try await store.write(batch)
        jobs.append(batch)
        schedule()
    }

    func pause(_ id: UUID) async {
        guard let index = jobs.firstIndex(where: { $0.id == id }), jobs[index].eligible else { return }
        if running == id { worker?.cancel() }
        jobs[index].status = .paused
        jobs[index].reason = nil
        do { try await store.write(jobs[index]) }
        catch { message = "无法保存暂停状态" }
    }

    func resume(_ id: UUID) async {
        guard let index = jobs.firstIndex(where: { $0.id == id }), jobs[index].status == .paused else { return }
        jobs[index].status = .waiting
        jobs[index].attempts = 0
        jobs[index].reason = nil
        do { try await store.write(jobs[index]); schedule() }
        catch { message = "无法保存上传状态" }
    }

    func clear(_ id: UUID) async {
        guard jobs.contains(where: { $0.id == id && $0.status == .completed }) else { return }
        do {
            try await store.remove(id)
            jobs.removeAll { $0.id == id }
        } catch { message = "清除记录失败" }
    }

    private func networkChanged() {
        if let current = jobs.first(where: { $0.id == running }), !canRun(current) { worker?.cancel() }
        schedule()
    }

    private func canRun(_ job: InkComicBatch) -> Bool {
        active && accountMatches() && job.eligible && network.isConnected() &&
            (!job.unmeteredOnly || !network.isMetered())
    }

    private func schedule() {
        guard ready, worker == nil, let next = jobs.first(where: { canRun($0) }) else { return }
        running = next.id
        worker = Task { [weak self] in
            guard let self else { return }
            await self.run(next)
            self.running = nil
            self.worker = nil
            self.schedule()
        }
    }

    private func checkpoint(_ job: InkComicBatch) async throws {
        try Task.checkCancellation()
        guard accountMatches(), let index = jobs.firstIndex(where: { $0.id == job.id }),
              jobs[index].eligible else { throw CancellationError() }
        jobs[index] = job
        try await store.write(job)
    }

    private func run(_ initial: InkComicBatch) async {
        var job = initial
        do {
            for index in job.pages.indices where job.pages[index].mediaID == nil {
                job.status = .uploading
                job.reason = nil
                try await checkpoint(job)
                let page = job.pages[index].id
                let data = try await store.bytes(page)
                guard !Task.isCancelled, canRun(job) else { throw CancellationError() }
                let result = try await repository.uploadImage(
                    ownerID: owner, fileName: "\(page.uuidString).jpg", mimeType: "image/jpeg",
                    data: data, fields: (job.pages[index].imageOptions ?? InkImageOptions()).fields,
                    idempotencyKey: page.uuidString.lowercased()
                )
                job.pages[index].mediaID = try InkCreatorRepository.mediaID(result)
                try await checkpoint(job)
            }
            job.status = .saving
            try await checkpoint(job)
            guard !Task.isCancelled, canRun(job) else { throw CancellationError() }
            let draft = try await repository.query(ownerID: owner, op: "draft", workID: job.work)
            let changes = try job.changes(in: draft)
            if !changes.isEmpty {
                guard !Task.isCancelled, canRun(job) else { throw CancellationError() }
                _ = try await repository.command(ownerID: owner, op: "save", workID: job.work, input: [
                    "version": .int(Int64(draft.num("version"))), "bodyFormatVersion": .int(2),
                    "changes": .array(changes.map(InkJSONValue.object))
                ])
            }
            job.status = .completed
            try await checkpoint(job)
            await store.removePages(job.pages)
        } catch {
            guard !Task.isCancelled, !(error is CancellationError), accountMatches() else { return }
            let api = error as? ApiError
            let transient = api?.isNetworkOrServer == true || api?.statusCode == 409 || api?.statusCode == 429
            let retry = transient && job.attempts < 5
            job.reason = api?.message ?? error.localizedDescription
            job.status = retry ? .retry : .paused
            job.attempts += 1
            do {
                try await checkpoint(job)
                if retry {
                    try await Task.sleep(for: .seconds(max(api?.retryAfterSeconds ?? 0, 1 << job.attempts)))
                }
            } catch is CancellationError {
            } catch { message = "更新上传队列失败，请检查本机存储空间。" }
        }
    }
}

#if os(iOS)
import SwiftUI
import PhotosUI

struct InkComicOrderSheet: View {
    let queue: InkComicUploadQueue
    let work: Int
    let folder: String
    let title: String
    let submitted: () -> Void
    @Binding var items: [PhotosPickerItem]
    @Environment(\.dismiss) private var dismiss
    @State private var unmetered = false
    @State private var defaults = InkImageOptions()
    @State private var overrides: [PhotosPickerItem: InkImageOptions] = [:]
    @State private var busy = false
    @State private var errorMessage: String?

    var body: some View {
        VStack(spacing: 0) {
            InkSubpageHeader("确认顺序 · \(items.count) 页") {
                Button("加入队列") { Task { await enqueue() } }
                    .disabled(busy || items.isEmpty)
            }
            BentoListPage("") {
                Toggle("仅在非计费网络上传", isOn: $unmetered)
                Text("本批图片默认设置").bentoType(.cardTitle)
                InkImageOptionsForm(options: $defaults).onChange(of: defaults) { _, _ in overrides = [:] }
                if busy { ProgressView() }
                if let errorMessage { Text(errorMessage).bentoType(.caption) }
                ForEach(Array(items.enumerated()), id: \.element) { index, item in
                    BentoCard {
                        HStack {
                            Text("\(index + 1)").bentoType(.meta)
                            InkPageThumbnail(item: item).frame(width: 60, height: 60)
                            Spacer()
                            Button("上移") { move(item, by: -1) }.disabled(index == 0)
                            Button("下移") { move(item, by: 1) }.disabled(index == items.count - 1)
                            Button("移除", role: .destructive) { items.removeAll { $0 == item } }
                        }
                        InkImageOptionsForm(options: Binding(
                            get: { overrides[item] ?? defaults }, set: { overrides[item] = $0 }
                        ))
                    }
                }
            }
        }
        .disabled(busy)
        .interactiveDismissDisabled(busy)
    }

    private func move(_ item: PhotosPickerItem, by delta: Int) {
        guard let index = items.firstIndex(of: item), items.indices.contains(index + delta) else { return }
        items.swapAt(index, index + delta)
    }

    private func enqueue() async {
        guard !busy, !items.isEmpty else { return }
        busy = true
        defer { busy = false }
        var pages: [InkComicBatch.Page] = []
        do {
            for item in items {
                guard let raw = try await item.loadTransferable(type: Data.self) else {
                    throw InkTransferError("无法读取图片")
                }
                guard raw.count <= 24 * 1024 * 1024 else { throw InkTransferError("单张图片不能超过 24 MB") }
                guard let jpeg = await InkImageUploadHelper.prepareJPEG(from: raw, maxDimension: 2400, quality: 0.92)
                    else { throw InkTransferError("图片解码失败") }
                let id = UUID()
                try await queue.store.stage(jpeg, page: id)
                pages.append(InkComicBatch.Page(id: id, imageOptions: overrides[item] ?? defaults))
            }
            let job = InkComicBatch(id: UUID(), work: work, folder: folder, title: title,
                                    unmeteredOnly: unmetered, pages: pages)
            try await queue.enqueue(job)
            dismiss()
            submitted()
        } catch {
            await queue.store.removePages(pages)
            errorMessage = error.localizedDescription
        }
    }
}

private struct InkPageThumbnail: View {
    let item: PhotosPickerItem
    @State private var image: UIImage?

    var body: some View {
        Group {
            if let image { Image(uiImage: image).resizable().scaledToFit() }
            else { Image(systemName: "photo") }
        }
        .task(id: item) {
            if let data = try? await item.loadTransferable(type: Data.self),
               let jpeg = await InkImageUploadHelper.prepareJPEG(from: data, maxDimension: 150),
               !Task.isCancelled { image = UIImage(data: jpeg) }
        }
    }
}

struct InkComicQueueView: View {
    let queue: InkComicUploadQueue
    let open: (InkComicBatch) -> Void

    var body: some View {
        BentoListPage("") {
            if let message = queue.message { Text(message) }
            if queue.jobs.isEmpty {
                BentoEmptyState(symbol: "photo.stack", title: "暂无上传任务", message: "在漫画目录中打开一话即可添加画页。")
            }
            ForEach(queue.jobs.reversed()) { job in
                BentoCard {
                    Text(job.title).bentoType(.cardTitle)
                    Text("\(job.status.rawValue) · \(job.finished)/\(job.pages.count)").bentoType(.caption)
                    if job.unmeteredOnly { Text("仅在非计费网络上传").bentoType(.caption) }
                    if let reason = job.reason { Text(reason).bentoType(.caption) }
                    ProgressView(value: Double(job.finished), total: Double(max(job.pages.count, 1)))
                    HStack {
                        Button("打开目录") { open(job) }
                        if job.status == .completed {
                            Button("清除记录") { Task { await queue.clear(job.id) } }
                        } else if job.status == .paused {
                            Button("继续") { Task { await queue.resume(job.id) } }
                        } else {
                            Button("暂停") { Task { await queue.pause(job.id) } }
                        }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle())
                }
            }
        }
    }
}
#endif
