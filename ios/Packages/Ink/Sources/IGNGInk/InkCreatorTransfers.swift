import Foundation
import CryptoKit
import IGNGCore

struct InkTransferError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

enum InkTransferFiles {
    static func stage(_ url: URL, owner: Int64) async throws -> (URL, Int64) {
        try await Task.detached(priority: .userInitiated) {
            let access = url.startAccessingSecurityScopedResource()
            defer { if access { url.stopAccessingSecurityScopedResource() } }
            let handle = try FileHandle(forReadingFrom: url)
            defer { try? handle.close() }
            let root = try directory(owner: owner)
            let local = root.appendingPathComponent(UUID().uuidString)
            guard FileManager.default.createFile(atPath: local.path, contents: nil) else {
                throw InkTransferError("无法保留本机文件")
            }
            do {
                let output = try FileHandle(forWritingTo: local)
                defer { try? output.close() }
                var size: Int64 = 0
                while let bytes = try handle.read(upToCount: 65536), !bytes.isEmpty {
                    size += Int64(bytes.count)
                    guard size <= 500 * 1024 * 1024 else { throw InkTransferError("文件超过 500 MB") }
                    try output.write(contentsOf: bytes)
                }
                guard size > 0 else { throw InkTransferError("文件为空") }
                return (local, size)
            } catch {
                try? FileManager.default.removeItem(at: local)
                throw error
            }
        }.value
    }

    static func directory(owner: Int64) throws -> URL {
        var root = URL.applicationSupportDirectory.appending(path: "InkImports/\(owner)", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var flags = URLResourceValues()
        flags.isExcludedFromBackup = true
        try root.setResourceValues(flags)
        return root
    }

    static func chunk(url: URL, offset: Int, size: Int) async throws -> Data {
        guard offset >= 0, offset < size, size <= 500 * 1024 * 1024 else {
            throw InkTransferError("上传进度异常，请刷新")
        }
        let file = try FileHandle(forReadingFrom: url)
        defer { try? file.close() }
        guard try file.seekToEnd() == UInt64(size) else { throw InkTransferError("本机源文件已变化，请取消后重新导入") }
        try file.seek(toOffset: UInt64(offset))
        let count = min(size - offset, 4 * 1024 * 1024)
        guard let data = try file.read(upToCount: count), data.count == count else {
            throw InkTransferError("无法读取分片")
        }
        return data
    }

    static func verify(_ data: Data, artifact: InkJSONObject) throws {
        let size = artifact.num("fileBytes")
        guard !data.isEmpty, size == 0 || data.count == size else { throw InkTransferError("导出文件不完整") }
        if let expected = artifact.str("fileSha256").nilIfBlank {
            let actual = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
            guard expected.lowercased() == actual else { throw InkTransferError("导出校验失败") }
        }
    }
}

#if os(iOS)
import SwiftUI
import UniformTypeIdentifiers

private struct InkExportDocument: FileDocument {
    static let readableContentTypes = [UTType.data]
    let bytes: Data
    init(bytes: Data) { self.bytes = bytes }
    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw InkTransferError("文件读取失败") }
        bytes = data
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: bytes)
    }
}

struct InkCreatorTransferView: View {
    let context: InkAppContext
    let owner: Int64
    let workID: Int?
    let open: (Int) -> Void
    @Binding var busy: Bool
    @State private var options: InkJSONObject = [:]
    @State private var task: InkJSONObject = [:]
    @State private var format = ""
    @State private var selected: Set<String> = []
    @State private var choosing = false
    @State private var exporting = false
    @State private var document: InkExportDocument?
    @State private var failure: String?
    @State private var localName = ""
    private var key: String { workID.map { "export_\($0)" } ?? "import" }
    private var status: String { task.str("status") }
    private var id: String { task.str("id") }
    private var repository: InkCreatorRepository { context.creatorRepository }
    private var shelf: InkCreatorDraftShelf { context.creatorDraftShelf }

    var body: some View {
        BentoListPage("") {
            if let failure { BentoErrorState(message: failure) { Task { await initialize() } } }
            if let workID { exportControls(workID) }
            else if task.isEmpty {
                BentoCard {
                    Text("从文件创建私密作品").bentoType(.cardTitle)
                    Text("支持 TXT、Markdown、DOCX、EPUB、MOBI、AZW3、PDF、CBZ、CBR 和 ZIP。文件将上传解析，确认预览后才创建作品。")
                    Button("选择文件") { choosing = true }.buttonStyle(BentoButtonStyle())
                }
            }
            if !task.isEmpty {
                BentoCard {
                    Text(task.str("fileName")).bentoType(.cardTitle)
                    Text(task.str("stageLabel") + " " + task.str("errorMessage"))
                    if workID == nil { importControls }
                    Button("刷新") { Task { await perform { try await refresh(id) } } }
                }
            }
        }
        .disabled(busy)
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.data]) { result in
            Task { await perform { try await startImport(result.get()) } }
        }
        .fileExporter(isPresented: $exporting, document: document, contentType: .data,
                      defaultFilename: task.str("fileName")) { result in
            document = nil
            if case .failure(let error) = result { failure = error.localizedDescription }
        }
        .task { await initialize() }
        .task(id: id) {
            while !Task.isCancelled, !id.isEmpty {
                do { try await Task.sleep(for: .milliseconds(2500)) } catch { return }
                if ["PARSING", "COMMITTING", "QUEUED", "BUILDING"].contains(status), !busy, failure == nil {
                    await perform { try await refresh(id) }
                }
            }
        }
    }

    @ViewBuilder private var importControls: some View {
        if status == "UPLOADING" {
            ProgressView(value: Double(task.num("uploadedBytes")), total: Double(max(1, task.num("fileBytes"))))
            Button("继续上传") { Task { await perform { try await refresh(id); try await upload() } } }
        } else if status == "PREVIEW_READY" {
            InkImportPreview(job: task) { fields in
                Task { await perform {
                    task = try await repository.command(
                        ownerID: owner, op: "importCommit", id: id, input: fields
                    ).sub("job")
                } }
            }
        } else if status == "COMPLETED" {
            Button("打开导入作品") {
                let work = task.num("workId")
                Task { await clear(); open(work) }
            }
        }
        Button(status == "COMPLETED" ? "完成" : "取消导入") {
            Task { await perform {
                if !["COMPLETED", "FAILED", "CANCELLED", "EXPIRED"].contains(status) {
                    _ = try await repository.command(ownerID: owner, op: "importCancel", id: id)
                }
                await clear()
            } }
        }
    }

    private func exportControls(_ work: Int) -> some View {
        BentoCard {
            Text("导出已发布版本。未勾选时导出全部可用内容。")
            Picker("格式", selection: $format) {
                ForEach(options.sub("policy").rows("formats").map { $0.str("key") }, id: \.self) {
                    Text($0).tag($0)
                }
            }
            ForEach(Array(options.rows("units").enumerated()), id: \.offset) { _, unit in
                let node = unit.str("id")
                Toggle(unit.str("title"), isOn: Binding(
                    get: { selected.contains(node) },
                    set: { if $0 { selected.insert(node) } else { selected.remove(node) } }
                ))
            }
            Button("生成文件") {
                Task { await perform {
                    let scope: InkJSONObject = [
                        "mode": .string(selected.isEmpty ? "FULL" : "NODES"),
                        "nodeIds": .array(selected.sorted().map(InkJSONValue.string))
                    ]
                    task = try await repository.command(ownerID: owner, op: "export", workID: work, input: [
                        "format": .string(format), "scope": .object(scope)
                    ]).sub("artifact")
                    guard !id.isEmpty else { throw InkTransferError("导出任务创建失败") }
                    try await shelf.put(ownerID: owner, key: key, value: ["id": .string(id)])
                } }
            }.disabled(format.isEmpty)
            if status == "READY" {
                Button("保存到设备") {
                    Task { await perform {
                        let data = try await repository.fetchFileData(ownerID: owner, op: "export", workID: work, id: id)
                        let artifact = task
                        try await Task.detached { try InkTransferFiles.verify(data, artifact: artifact) }.value
                        guard context.isCurrentAccount else { return }
                        document = InkExportDocument(bytes: data)
                        exporting = true
                    } }
                }
            }
        }
    }

    private func initialize() async {
        await perform {
            if let workID {
                options = try await repository.query(ownerID: owner, op: "exports", workID: workID)
                format = options.sub("policy").rows("formats").first?.str("key") ?? ""
            }
            if let saved = await shelf.read(ownerID: owner, key: key), let last = saved.str("id").nilIfBlank {
                localName = saved.str("file")
                try await refresh(last)
            }
        }
    }

    private func refresh(_ jobID: String) async throws {
        let result = try await repository.query(ownerID: owner, op: workID == nil ? "importStatus" : "exportStatus",
                                                workID: workID, id: jobID)
        let updated = result.sub(workID == nil ? "job" : "artifact")
        guard updated.str("id") == jobID else { throw InkTransferError("任务信息不完整") }
        task = updated
    }

    private func startImport(_ source: URL) async throws {
        let (local, size) = try await InkTransferFiles.stage(source, owner: owner)
        do {
            guard context.isCurrentAccount else { throw CancellationError() }
            let response = try await repository.command(ownerID: owner, op: "importInit", input: [
                "mode": .string("CREATE_WORK"), "fileName": .string(source.lastPathComponent), "fileBytes": .int(size)
            ])
            let job = response.sub("job")
            guard let jobID = job.str("id").nilIfBlank else { throw InkTransferError("导入任务创建失败") }
            localName = local.lastPathComponent
            try await shelf.put(ownerID: owner, key: key, value: ["id": .string(jobID), "file": .string(localName)])
            task = job
        } catch {
            try? FileManager.default.removeItem(at: local)
            throw error
        }
        try await upload()
    }

    private func upload() async throws {
        guard UUID(uuidString: localName) != nil else { throw InkTransferError("本机源文件已丢失，请取消后重新导入") }
        let file = try InkTransferFiles.directory(owner: owner).appendingPathComponent(localName)
        while status == "UPLOADING" {
            let offset = task.num("uploadedBytes")
            let size = task.num("fileBytes")
            let data = try await InkTransferFiles.chunk(url: file, offset: offset, size: size)
            guard context.isCurrentAccount, !Task.isCancelled else { throw CancellationError() }
            let result = try await repository.uploadImage(
                ownerID: owner, fileName: "chunk.bin", mimeType: "application/octet-stream", data: data,
                fields: ["job": id, "offset": "\(offset)", "finalize": data.count + offset == size ? "1" : "0"]
            ).sub("job")
            guard result.str("id") == id, !result.str("status").isEmpty,
                  result.num("uploadedBytes") > offset || result.str("status") != "UPLOADING" else {
                throw InkTransferError("分片未被接收")
            }
            task = result
        }
        try? FileManager.default.removeItem(at: file)
    }

    private func clear() async {
        if UUID(uuidString: localName) != nil, let root = try? InkTransferFiles.directory(owner: owner) {
            try? FileManager.default.removeItem(at: root.appendingPathComponent(localName))
        }
        await shelf.delete(ownerID: owner, key: key)
        task = [:]
    }

    private func perform(_ body: () async throws -> Void) async {
        guard !busy, context.isCurrentAccount else { return }
        busy = true
        failure = nil
        defer { busy = false }
        do { try await body() }
        catch is CancellationError {}
        catch { failure = error is ApiError ? InkErrorMapper.describe(error) : error.localizedDescription }
    }
}

private struct InkImportPreview: View {
    let job: InkJSONObject
    let commit: (InkJSONObject) -> Void
    @State private var title = ""
    @State private var summary = ""
    @State private var medium = "MANUSCRIPT"
    @State private var gallery = "COMIC"
    @State private var origin = "ORIGINAL"
    @State private var limited = false
    @State private var mediaLimited = false
    @State private var author = ""
    @State private var cover = false
    @State private var excluded: Set<Int> = []
    @State private var names: InkJSONObject = [:]
    private var preview: InkJSONObject { job.sub("preview") }

    var body: some View {
        let first = preview.rows(medium == "GALLERY" ? "episodes" : "chapters")
        let units = first.isEmpty ? preview.rows(medium == "GALLERY" ? "chapters" : "episodes") : first
        let indices = units.enumerated().map { Int($0.element.str("index")) ?? $0.offset }
        Group {
            ForEach(preview.strings("warnings"), id: \.self) { Text($0) }
            TextField("作品名", text: $title)
            TextField("简介", text: $summary, axis: .vertical)
            Picker("类型", selection: $medium) {
                Text("小说").tag("MANUSCRIPT")
                Text("图集").tag("GALLERY")
            }
            .onChange(of: medium) { _, _ in excluded = []; names = [:] }
            if medium == "GALLERY" {
                Picker("图集类型", selection: $gallery) {
                    Text("漫画").tag("COMIC")
                    Text("画集").tag("COLLECTION")
                }
            }
            Picker("来源", selection: $origin) {
                Text("原创").tag("ORIGINAL")
                Text("转载").tag("REPRINT")
            }
            if origin == "REPRINT" { TextField("原作者", text: $author) }
            InkWorkRestriction(limited: $limited)
            Toggle("同时将本次导入的私图标为限制查看", isOn: $mediaLimited)
            Text("导入后作品和图片均为私密。分享作品时，获准阅读的人仍能看到封面和插图。转载需在资料页补全来源与依据。").bentoType(.caption)
            if preview.sub("cover").flag("available") { Toggle("自动裁剪书中封面", isOn: $cover) }
            Text("选择导入内容 · \(units.count - excluded.count) 项")
            ScrollView {
                LazyVStack {
                    ForEach(Array(units.enumerated()), id: \.offset) { offset, item in
                        let idx = indices[offset]
                        let key = String(idx)
                        Toggle(isOn: Binding(
                            get: { !excluded.contains(idx) },
                            set: { if $0 { excluded.remove(idx) } else { excluded.insert(idx) } }
                        )) {
                            TextField("第 \(offset + 1) 项", text: Binding(
                                get: { names[key]?.stringValue ?? item.str("name") },
                                set: { names[key] = .string($0) }
                            ))
                        }
                    }
                }
            }.frame(height: min(360, CGFloat(units.count) * 52))
            Button("确认导入") {
                let selected = indices.filter { !excluded.contains($0) }.map { InkJSONValue.int(Int64($0)) }
                commit([
                    "title": .string(title), "description": .string(summary), "type": .string(medium),
                    "galleryFormat": .string(gallery), "visibility": .string("PRIVATE"),
                    "authorLimited": .bool(limited), "mediaAuthorLimited": .bool(mediaLimited),
                    "creationOrigin": .string(origin), "reprintOriginalAuthor": .string(author),
                    "coverMode": .string(cover ? "AUTO_CROP" : "NONE"),
                    "includedIndices": selected.isEmpty ? .null : .array(selected), "renameMap": .object(names)
                ])
            }
            .buttonStyle(BentoButtonStyle())
            .disabled(title.nilIfBlank == nil || (!units.isEmpty && excluded.count == units.count))
        }
        .onAppear {
            let metadata = preview.sub("metadata")
            title = metadata.str("title").nilIfBlank ?? (job.str("fileName") as NSString).deletingPathExtension
            summary = metadata.str("description")
            medium = job.str("detectedType").nilIfBlank ?? "MANUSCRIPT"
            gallery = preview.str("galleryFormat").nilIfBlank ?? "COMIC"
            author = metadata.str("originalAuthor")
            cover = preview.sub("cover").flag("available")
        }
    }
}
#endif
