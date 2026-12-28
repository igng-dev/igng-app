#if os(iOS)
import ImageIO
import PhotosUI
import SwiftUI

/// A single editor for all clients using the shared profile endpoints.
public struct BentoProfileEditor: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette
    @State private var username = ""
    @State private var selection: PhotosPickerItem?
    @State private var saving = false
    @State private var error: String?
    @State private var success: String?

    public init() {}

    public var body: some View {
        if session.isSignedIn, let account = session.activeAccount {
            BentoCard {
                Label("个人资料", systemImage: "person.crop.circle").bentoType(.cardTitle)
                if let error {
                    BentoErrorBanner(message: error, onDismiss: { self.error = nil })
                }
                if let success { Text(success).bentoType(.caption).foregroundStyle(palette.success.color) }
                HStack {
                    BentoAsyncImage(
                        url: session.httpClient.endpoints.resolveMediaURL(account.avatarURL),
                        fallbackSymbol: "person.fill"
                    )
                    .frame(width: 48, height: 48)
                    .clipShape(Circle())
                    PhotosPicker(selection: $selection, matching: .images) {
                        Text("更换头像")
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    if saving { ProgressView() }
                }
                BentoDivider()
                HStack {
                    TextField("用户名", text: $username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .textFieldStyle(.roundedBorder)
                    Button("更新用户名") {
                        let name = trimmed
                        Task { await save(userID: account.userID, username: name) }
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    .disabled(trimmed.isEmpty || trimmed == account.username)
                }
            }
            .disabled(saving)
            .onAppear { username = account.username }
            .onChange(of: selection) { _, item in
                if let item { Task { await save(userID: account.userID, photo: item) } }
            }
        }
    }

    private var trimmed: String { username.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func save(userID: Int64, username: String? = nil, photo: PhotosPickerItem? = nil) async {
        guard !saving, session.signedInUserID == userID else { return }
        let generation = session.sessionGeneration
        saving = true
        error = nil
        success = nil
        defer { saving = false; selection = nil }
        do {
            if let photo {
                guard let data = try await photo.loadTransferable(type: Data.self),
                      let jpeg = await Self.avatarJPEG(data) else {
                    error = "无法读取头像，请重新选择图片"
                    return
                }
                guard generation == session.sessionGeneration else { return }
                _ = try await session.accountRepository.uploadAvatar(
                    fileName: "avatar.jpg", mimeType: "image/jpeg", data: jpeg
                )
            } else if let username {
                _ = try await session.accountRepository.updateUsername(username)
            }
            guard generation == session.sessionGeneration else { return }
            await session.refreshProfile()
            success = photo == nil ? "用户名已更新" : "头像已更新"
        } catch {
            self.error = error.localizedDescription
        }
    }

    // Downsample before decoding a full camera image, apply orientation and omit EXIF.
    private nonisolated static func avatarJPEG(_ data: Data) async -> Data? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: 1024
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image).jpegData(compressionQuality: 0.88)
    }
}

public struct BentoLoginDevicesView: View {
    public init() {}
    @State private var revokeTarget: CoreDeviceSessionDTO?
    @State private var page = 1
    @State private var totalPages = 1

    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    @State private var devices: [CoreDeviceSessionDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var renameTarget: CoreDeviceSessionDTO?
    @State private var newDeviceName = ""
    @State private var changingID: String?
    @State private var success: String?
    @State private var requestID = UUID()

    public var body: some View {
        BentoListPage("", onRefresh: { await load() }) {
            if let success { Text(success).bentoType(.caption) }
            if let errorMessage, !devices.isEmpty {
                BentoErrorBanner(message: errorMessage, onDismiss: { self.errorMessage = nil })
            }
            if loading && devices.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, devices.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if devices.isEmpty {
                BentoEmptyState(symbol: "iphone", title: "暂无在线设备记录")
            } else {
                ForEach(devices) { dev in
                    BentoCard {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(dev.deviceName.isEmpty ? "未知设备" : dev.deviceName).bentoType(.cardTitle)
                                Text(dev.lastActiveAt.map { "最近活跃：\(IgngFormatters.relativeTime($0))" } ?? "")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            Spacer()
                            if changingID == dev.id { ProgressView() }
                            if dev.isCurrent { Text("当前设备").bentoType(.badge).foregroundStyle(palette.success.color) }
                        }
                        HStack(spacing: BentoSpacing.small) {
                            Button("重命名") {
                                errorMessage = nil
                                renameTarget = dev
                                newDeviceName = dev.deviceName
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            if !dev.isCurrent {
                                Button("下线") { revokeTarget = dev }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                    .disabled(changingID != nil || loading)
                }
                if totalPages > 1 {
                    HStack {
                        Button("上一页") { Task { await load(page - 1) } }.disabled(page <= 1)
                        Spacer()
                        Text("\(page) / \(totalPages)").bentoType(.meta)
                        Spacer()
                        Button("下一页") { Task { await load(page + 1) } }.disabled(page >= totalPages)
                    }
                    .disabled(loading || changingID != nil)
                }
            }
        }
        .navigationTitle("登录设备管理")
        .toolbar(.visible, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .alert("确认让此设备下线？", isPresented: Binding(
            get: { revokeTarget != nil }, set: { if !$0 { revokeTarget = nil } }
        ), presenting: revokeTarget) { device in
            Button("下线", role: .destructive) { Task { await mutate(device: device, name: nil) } }
            Button("取消", role: .cancel) {}
        } message: { device in
            Text(device.deviceName)
        }
        .sheet(item: $renameTarget) { dev in
            NavigationStack {
                Form {
                    if let errorMessage { Text(errorMessage).foregroundStyle(.red) }
                    TextField("设备名称", text: $newDeviceName).disabled(changingID != nil)
                }
                .navigationTitle("重命名设备")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { renameTarget = nil } }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存") {
                            Task {
                                await mutate(device: dev, name: newDeviceName.trimmingCharacters(in: .whitespacesAndNewlines))
                            }
                        }
                        .disabled(changingID != nil || newDeviceName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            }
        }
    }

    private func mutate(device: CoreDeviceSessionDTO, name: String?) async {
        guard changingID == nil else { return }
        changingID = device.id
        defer { changingID = nil }
        success = nil
        errorMessage = nil
        do {
            if let name {
                let renamed = try await session.accountRepository.renameDevice(deviceID: device.id, newName: name)
                devices = devices.map { $0.id == device.id ? renamed : $0 }
                renameTarget = nil
                success = "已重命名设备"
            } else {
                try await session.accountRepository.revokeDevice(deviceID: device.id)
                devices.removeAll { $0.id == device.id }
                success = "设备已下线"
            }
            await load(devices.isEmpty ? max(1, page - 1) : page)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func load(_ requestedPage: Int? = nil) async {
        let next = requestedPage ?? page
        let request = UUID()
        requestID = request
        loading = true
        errorMessage = nil
        do {
            let refreshed = try await session.accountRepository.listDevices(page: next)
            guard request == requestID else { return }
            devices = refreshed.data
            page = next
            totalPages = refreshed.pagination.totalPages
        } catch {
            guard request == requestID else { return }
            errorMessage = error.localizedDescription
        }
        loading = false
    }
}
#endif
