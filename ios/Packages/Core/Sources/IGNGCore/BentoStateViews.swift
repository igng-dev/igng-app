import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Loading / Skeleton

public struct BentoLoadingView: View {
    @Environment(\.bentoPalette) private var palette
    private let message: String?

    public init(_ message: String? = "正在加载…") {
        self.message = message
    }

    public var body: some View {
        VStack(spacing: BentoSpacing.gap) {
            ProgressView()
                .tint(palette.accent.color)
            if let message, !message.isEmpty {
                Text(message)
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 140)
        .padding(BentoSpacing.inset)
        .accessibilityElement(children: .combine)
    }
}

public struct BentoSkeletonBlock: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    @State private var pulse = false
    private let height: CGFloat
    private let cornerRadius: CGFloat

    public init(height: CGFloat = 16, cornerRadius: CGFloat = BentoRadius.xs) {
        self.height = height
        self.cornerRadius = cornerRadius
    }

    public var body: some View {
        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            .fill(palette.tileSoft.color)
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .opacity(motion == .reduced ? 0.85 : (pulse ? 0.52 : 0.96))
            .onAppear {
                guard motion != .reduced else { return }
                withAnimation(.easeInOut(duration: 0.95).repeatForever(autoreverses: true)) {
                    pulse = true
                }
            }
            .accessibilityHidden(true)
    }
}

public struct BentoSkeletonCard: View {
    private let lines: Int

    public init(lines: Int = 3) {
        self.lines = max(1, lines)
    }

    public var body: some View {
        BentoCard {
            BentoSkeletonBlock(height: 18, cornerRadius: BentoRadius.xs)
                .frame(maxWidth: 220, alignment: .leading)
            ForEach(0..<lines, id: \.self) { idx in
                BentoSkeletonBlock(height: 12, cornerRadius: BentoRadius.xs)
                    .frame(maxWidth: idx == lines - 1 ? 160 : .infinity, alignment: .leading)
            }
        }
    }
}

// MARK: - Empty / Error / Offline / Session States

public struct BentoEmptyState: View {
    @Environment(\.bentoPalette) private var palette
    private let symbol: String
    private let title: String
    private let message: String
    private let actionTitle: String?
    private let action: (() -> Void)?

    public init(
        symbol: String = "tray",
        title: String,
        message: String = "",
        actionTitle: String? = nil,
        action: (() -> Void)? = nil
    ) {
        self.symbol = symbol
        self.title = title
        self.message = message
        self.actionTitle = actionTitle
        self.action = action
    }

    public var body: some View {
        BentoCard(soft: true) {
            VStack(spacing: BentoSpacing.small) {
                Image(systemName: symbol)
                    .font(.system(size: 28, weight: .regular))
                    .foregroundStyle(palette.textMuted.color)
                Text(title)
                    .bentoType(.cardTitle)
                    .multilineTextAlignment(.center)
                if !message.isEmpty {
                    Text(message)
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                        .multilineTextAlignment(.center)
                }
                if let actionTitle, let action {
                    Button(actionTitle, action: action)
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        .padding(.top, BentoSpacing.tight)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, BentoSpacing.gap)
        }
    }
}

public struct BentoErrorState: View {
    @Environment(\.bentoPalette) private var palette
    private let title: String
    private let message: String
    private let requestID: String?
    private let retryTitle: String
    private let onRetry: (() -> Void)?

    public init(
        title: String = "加载失败",
        message: String,
        requestID: String? = nil,
        retryTitle: String = "重试",
        onRetry: (() -> Void)? = nil
    ) {
        self.title = title
        self.message = message
        self.requestID = requestID
        self.retryTitle = retryTitle
        self.onRetry = onRetry
    }

    public init(error: Error, title: String = "加载失败", onRetry: (() -> Void)? = nil) {
        self.title = title
        if let apiError = error as? ApiError {
            self.message = apiError.message
            self.requestID = apiError.requestID
        } else {
            self.message = error.localizedDescription
            self.requestID = nil
        }
        self.retryTitle = "重试"
        self.onRetry = onRetry
    }

    public var body: some View {
        BentoCard {
            VStack(alignment: .leading, spacing: BentoSpacing.small) {
                HStack(spacing: BentoSpacing.small) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundStyle(palette.danger.color)
                    Text(title).bentoType(.cardTitle)
                }
                Text(message)
                    .bentoType(.body)
                    .foregroundStyle(palette.textSecondary.color)
                if let requestID, !requestID.isEmpty {
                    Text("请求编号：\(requestID)")
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)
                        .textSelection(.enabled)
                }
                if let onRetry {
                    Button(retryTitle, action: onRetry)
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        .padding(.top, BentoSpacing.tight)
                }
            }
        }
    }
}

public struct BentoErrorBanner: View {
    @Environment(\.bentoPalette) private var palette
    private let message: String
    private let onRetry: (() -> Void)?
    private let onDismiss: (() -> Void)?

    public init(message: String, onRetry: (() -> Void)? = nil, onDismiss: (() -> Void)? = nil) {
        self.message = message
        self.onRetry = onRetry
        self.onDismiss = onDismiss
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
        HStack(spacing: BentoSpacing.small) {
            Image(systemName: "exclamationmark.circle.fill")
                .foregroundStyle(palette.danger.color)
            Text(message)
                .bentoType(.caption)
                .foregroundStyle(palette.textPrimary.color)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let onRetry {
                Button("重试", action: onRetry)
                    .bentoType(.badge)
                    .foregroundStyle(palette.danger.color)
            }
            if let onDismiss {
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.textMuted.color)
                }
                .accessibilityLabel("关闭提示")
            }
        }
        .padding(.horizontal, BentoSpacing.gap)
        .padding(.vertical, BentoSpacing.small)
        .background(palette.dangerBg.color, in: shape)
        .overlay(shape.strokeBorder(palette.danger.color.opacity(0.25), lineWidth: BentoStroke.hairline))
    }
}

public struct BentoOfflineBanner: View {
    @Environment(\.bentoPalette) private var palette
    private let message: String
    private let onRetry: (() -> Void)?

    public init(_ message: String = "当前处于离线状态，展示的是缓存内容", onRetry: (() -> Void)? = nil) {
        self.message = message
        self.onRetry = onRetry
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
        HStack(spacing: BentoSpacing.small) {
            Image(systemName: "wifi.slash")
                .foregroundStyle(palette.warning.color)
            Text(message)
                .bentoType(.caption)
                .foregroundStyle(palette.textPrimary.color)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let onRetry {
                Button("刷新", action: onRetry)
                    .bentoType(.badge)
                    .foregroundStyle(palette.warning.color)
            }
        }
        .padding(.horizontal, BentoSpacing.gap)
        .padding(.vertical, BentoSpacing.small)
        .background(palette.warningBg.color, in: shape)
        .overlay(shape.strokeBorder(palette.warning.color.opacity(0.25), lineWidth: BentoStroke.hairline))
    }
}

public struct BentoSessionBanner: View {
    @Environment(\.bentoPalette) private var palette
    private let message: String
    private let buttonTitle: String
    private let onSignIn: () -> Void

    public init(
        message: String = "登录状态已失效，请重新登录以继续操作",
        buttonTitle: String = "重新登录",
        onSignIn: @escaping () -> Void
    ) {
        self.message = message
        self.buttonTitle = buttonTitle
        self.onSignIn = onSignIn
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
        HStack(spacing: BentoSpacing.small) {
            Image(systemName: "person.badge.key")
                .foregroundStyle(palette.accent.color)
            Text(message)
                .bentoType(.caption)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(buttonTitle, action: onSignIn)
                .bentoType(.badge)
                .foregroundStyle(palette.accent.color)
        }
        .padding(.horizontal, BentoSpacing.gap)
        .padding(.vertical, BentoSpacing.small)
        .background(palette.accentSoft.color, in: shape)
        .overlay(shape.strokeBorder(palette.accent.color.opacity(0.25), lineWidth: BentoStroke.hairline))
    }
}

public struct BentoPaginationFooter: View {
    @Environment(\.bentoPalette) private var palette
    public enum State: Equatable {
        case idle
        case loading
        case error(String)
        case end(String)
    }

    private let state: State
    private let onRetry: (() -> Void)?

    public init(_ state: State, onRetry: (() -> Void)? = nil) {
        self.state = state
        self.onRetry = onRetry
    }

    public var body: some View {
        Group {
            switch state {
            case .idle:
                EmptyView()
            case .loading:
                HStack(spacing: BentoSpacing.small) {
                    ProgressView().scaleEffect(0.85)
                    Text("加载更多…").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, BentoSpacing.gap)
            case .error(let msg):
                VStack(spacing: BentoSpacing.tight) {
                    Text(msg).bentoType(.caption).foregroundStyle(palette.danger.color)
                    if let onRetry {
                        Button("重试加载", action: onRetry)
                            .bentoType(.badge)
                            .foregroundStyle(palette.accent.color)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, BentoSpacing.gap)
            case .end(let label):
                Text(label)
                    .bentoType(.meta)
                    .foregroundStyle(palette.textMuted.color)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, BentoSpacing.gap)
            }
        }
    }
}

// MARK: - Toast

public struct BentoToastMessage: Equatable, Identifiable, Sendable {
    public enum Kind: Sendable { case info, success, warning, error }
    public let id = UUID()
    public let text: String
    public let kind: Kind

    public init(_ text: String, kind: Kind = .info) {
        self.text = text
        self.kind = kind
    }
}

public struct BentoToastOverlay: ViewModifier {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    @Binding var toast: BentoToastMessage?

    public func body(content: Content) -> some View {
        content.overlay(alignment: .top) {
            if let toast {
                let color: Color = switch toast.kind {
                case .info: palette.accent.color
                case .success: palette.success.color
                case .warning: palette.warning.color
                case .error: palette.danger.color
                }
                let shape = Capsule()
                HStack(spacing: BentoSpacing.small) {
                    Circle().fill(color).frame(width: 7, height: 7)
                    Text(toast.text).bentoType(.caption).foregroundStyle(palette.textPrimary.color)
                }
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.vertical, 10)
                .background(palette.tile.color, in: shape)
                .overlay(shape.strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
                .shadow(color: Color.black.opacity(palette.isDark ? 0.35 : 0.10), radius: 12, y: 4)
                .padding(.top, BentoSpacing.small)
                .padding(.horizontal, BentoSpacing.inset)
                .transition(motion == .reduced ? .identity : .move(edge: .top).combined(with: .opacity))
                .onTapGesture {
                    withAnimation(motion.microAnimation) { self.toast = nil }
                }
                .task(id: toast.id) {
                    try? await Task.sleep(for: .seconds(3))
                    guard !Task.isCancelled else { return }
                    withAnimation(motion.microAnimation) {
                        if self.toast?.id == toast.id { self.toast = nil }
                    }
                }
            }
        }
        .animation(motion.normalAnimation, value: toast?.id)
    }
}

public extension View {
    func bentoToast(_ toast: Binding<BentoToastMessage?>) -> some View {
        modifier(BentoToastOverlay(toast: toast))
    }
}

// MARK: - Trusted-Host Async Image

/// One owner per reader presentation. In-flight requests outlive recycled cells,
/// while encoded image bytes are backed by anonymous temporary files so the OS
/// can reclaim decoded pixels and page data back in without another HTTP request.
public actor BentoImageSession {
    public nonisolated let localOnly: Bool
    private typealias Result = (data: Data, state: String?)
    private var images: [URL: Data] = [:]
    private var pending: [URL: Task<Result, Error>] = [:]

    public typealias Loader = @Sendable (URL, IgngHttpClient) async throws -> (data: Data, state: String?)
    private let loader: Loader?

    public init(localOnly: Bool = false, loader: Loader? = nil) {
        self.localOnly = localOnly
        self.loader = loader
    }

    public func image(url: URL, client: IgngHttpClient) async throws -> (data: Data, state: String?) {
        guard !localOnly else { throw CocoaError(.fileReadNoSuchFile) }
        if let bytes = images[url] { return (bytes, "IMAGE") }
        if let task = pending[url] { return try await task.value }
        let task = Task<Result, Error> { [loader] in
            if let loader { return try await loader(url, client) }
            let result = try await client.mediaResponse(url: url, allowAnonymousFallback: !url.path.hasPrefix("/api/v1/"))
            return (result.data, result.state)
        }
        pending[url] = task
        defer { pending[url] = nil }
        let result = try await task.value
        if loader == nil, result.state == "IMAGE", !result.data.isEmpty {
            images[url] = mapped(result.data)
        }
        return result
    }

    private func mapped(_ bytes: Data) -> Data? {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: file) }
        do {
            try bytes.write(to: file)
            return try Data(contentsOf: file, options: .alwaysMapped)
        } catch {
            // Keep rendering if temporary storage is unavailable; don't retain
            // unbounded heap buffers when the disk is full.
            return nil
        }
    }
}

private struct BentoImageSessionKey: EnvironmentKey {
    static let defaultValue: BentoImageSession? = nil
}

public extension EnvironmentValues {
    var bentoImageSession: BentoImageSession? {
        get { self[BentoImageSessionKey.self] }
        set { self[BentoImageSessionKey.self] = newValue }
    }
}

/// Image loader that reuses `IgngHttpClient.mediaData` (when injected in environment) so trusted
/// IGNG media hosts receive Bearer auth and safe anonymous fallback without leaking tokens to CDNs.
public struct BentoAsyncImage: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    @Environment(\.bentoHttpClient) private var httpClient

    private let url: URL?
    private let contentMode: ContentMode
    private let fallbackSymbol: String
    @Environment(\.bentoImageSession) private var imageSession
    private let offlineFile: URL?
    private let preferOffline: Bool
    @State private var imageNotice: String?

    #if canImport(UIKit)
    @State private var loadedImage: UIImage?
    @State private var loadedURL: URL?
    #endif
    @State private var failed = false

    public init(url: URL?, contentMode: ContentMode = .fill, fallbackSymbol: String = "photo", offlineFile: URL? = nil, preferOffline: Bool = false) {
        self.preferOffline = preferOffline
        self.offlineFile = offlineFile
        self.url = url
        self.contentMode = contentMode
        self.fallbackSymbol = fallbackSymbol
    }

    public var body: some View {
        ZStack {
            palette.tileSoft.color
            #if canImport(UIKit)
            if let loadedImage {
                Image(uiImage: loadedImage)
                    .resizable()
                    .aspectRatio(contentMode: contentMode)
                    .transition(motion == .reduced ? .identity : .opacity)
            } else if let imageNotice {
                Label(imageNotice, systemImage: "eye.slash").bentoType(.caption)
            } else if failed || url == nil {
                Image(systemName: fallbackSymbol)
                    .font(.title3)
                    .foregroundStyle(palette.textMuted.color)
            } else {
                BentoSkeletonBlock(height: 16, cornerRadius: 0)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            #else
            if failed || url == nil {
                Image(systemName: fallbackSymbol)
                    .font(.title3)
                    .foregroundStyle(palette.textMuted.color)
            } else {
                BentoSkeletonBlock(height: 16, cornerRadius: 0)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            #endif
        }
        .clipped()
        .task(id: url) {
            await load()
        }
    }

    private func load() async {
        #if canImport(UIKit)
        if imageSession != nil, loadedImage != nil, loadedURL == url { return }
        loadedURL = url
        loadedImage = nil
        if preferOffline || imageSession?.localOnly == true {
            if let offlineFile, let image = UIImage(contentsOfFile: offlineFile.path) {
                loadedImage = image
                return
            }
            if imageSession?.localOnly == true { failed = true; return }
        }
        #endif
        failed = false
        imageNotice = nil
        guard let url else { return }
        do {
            let data: Data
            if let httpClient {
                let result: (data: Data, state: String?)
                if let imageSession {
                    result = try await imageSession.image(url: url, client: httpClient)
                } else {
                    let response = try await httpClient.mediaResponse(url: url, allowAnonymousFallback: !url.path.hasPrefix("/api/v1/"))
                    result = (response.data, response.state)
                }
                guard !Task.isCancelled else { return }
                switch result.state {
                case "PENDING_PLACEHOLDER": imageNotice = "图片正在审核"
                case "WARN_IMAGE", "LIMITED_PLACEHOLDER": imageNotice = "图片限制查看"
                case "UNAVAILABLE": imageNotice = "图片不可用"
                default: break
                }
                guard imageNotice == nil else { return }
                data = result.data
            } else {
                guard !url.path.hasPrefix("/api/v1/") else { failed = true; return }
                let (bytes, _) = try await URLSession.shared.data(from: url)
                data = bytes
            }
            guard !Task.isCancelled else { return }
            #if canImport(UIKit)
            if let image = UIImage(data: data) {
                withAnimation(motion.microAnimation) {
                    loadedImage = image
                }
            } else {
                failed = true
            }
            #else
            if data.isEmpty { failed = true }
            #endif
        } catch {
            guard !Task.isCancelled else { return }
            #if canImport(UIKit)
            if let error = error as? ApiError, error.statusCode == 0, error.errorCode == "network.offline",
               let offlineFile, let image = UIImage(contentsOfFile: offlineFile.path) {
                loadedImage = image
                return
            }
            #endif
            failed = true
        }
    }
}

// MARK: - Foreground Polling

/// Polls only when the view is mounted, `scenePhase == .active`, and the owning tab is active.
private struct BentoForegroundPollingModifier: ViewModifier {
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.bentoTabActive) private var tabActive
    let interval: Duration
    let enabled: Bool
    let action: @Sendable () async -> Void

    func body(content: Content) -> some View {
        let shouldPoll = enabled && scenePhase == .active && tabActive
        content.task(id: shouldPoll) {
            guard shouldPoll else { return }
            while !Task.isCancelled {
                await action()
                do {
                    try await Task.sleep(for: interval)
                } catch {
                    break
                }
            }
        }
    }
}

public extension View {
    func bentoForegroundPolling(
        interval: Duration = .seconds(30),
        enabled: Bool = true,
        action: @escaping @Sendable () async -> Void
    ) -> some View {
        modifier(BentoForegroundPollingModifier(interval: interval, enabled: enabled, action: action))
    }
}
