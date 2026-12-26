#if os(iOS)
import IGNGCore
import SwiftUI
import UIKit
import WebKit

private struct MapTargetItem: Identifiable, Equatable {
    let family: McServerFamilyDTO
    let season: McServerSeasonDTO
    var id: String { "\(family.slug):\(season.slug)" }
    var isSnapshot: Bool { season.isSnapshotMap }
    var isArchived: Bool { season.isArchivedMap }
}

public struct McWorldMapView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHttpClient) private var httpClient
    @Environment(\.openURL) private var openURL

    private let services: McServices
    private let initialFamilySlug: String?
    private let initialSeasonSlug: String?

    @State private var families: [McServerFamilyDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var selectedKey: String?
    @State private var showSwitcher = false
    @State private var reloadTick = 0

    public init(services: McServices, initialFamilySlug: String? = nil, initialSeasonSlug: String? = nil) {
        self.services = services
        self.initialFamilySlug = initialFamilySlug
        self.initialSeasonSlug = initialSeasonSlug
    }

    private var targets: [MapTargetItem] {
        families.flatMap { fam in
            fam.allKnownSeasons
                .filter(\.hasViewableMap)
                .map { MapTargetItem(family: fam, season: $0) }
        }
    }

    private var selected: MapTargetItem? {
        if let selectedKey, let hit = targets.first(where: { $0.id == selectedKey }) {
            return hit
        }
        return targets.first(where: {
            $0.family.slug == initialFamilySlug && (initialSeasonSlug == nil || $0.season.slug == initialSeasonSlug)
        }) ?? targets.first(where: { !$0.isSnapshot && !$0.isArchived })
            ?? targets.first(where: { !$0.isSnapshot })
            ?? targets.first
    }

    public var body: some View {
        ZStack(alignment: .top) {
            palette.canvas.color.ignoresSafeArea()

            if loading && targets.isEmpty {
                BentoLoadingView("正在加载服务器地图列表…")
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if let errorMessage, targets.isEmpty {
                BentoErrorState(title: "地图列表加载失败", message: errorMessage) {
                    Task { await loadTargets(force: true) }
                }
                .padding(BentoSpacing.inset)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if let current = selected {
                if current.isSnapshot {
                    McSnapshotMapCanvas(
                        urls: services.endpoints.snapshotMapURLs(seasonSlug: current.season.slug),
                        title: "\(current.family.name) \(current.season.label)",
                        httpClient: httpClient
                    )
                    .id(current.id)
                } else if let url = services.endpoints.liveMapWebURL(
                    familySlug: current.family.slug,
                    seasonSlug: current.season.slug
                ) {
                    McLiveMapWebView(url: url, reloadTick: reloadTick)
                        .id(current.id)
                }
            } else {
                BentoEmptyState(
                    symbol: "map",
                    title: "暂无可查看的服务器地图",
                    message: "当前没有已配置的实时地图或历史周目快照。"
                )
                .padding(BentoSpacing.inset)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            topIsland
        }
        .toolbar(.hidden, for: .navigationBar)
        .task {
            await loadTargets(force: false)
        }
        .sheet(isPresented: $showSwitcher) {
            switcherSheet
        }
    }

    private var topIsland: some View {
        HStack(spacing: BentoSpacing.small) {
            Button {
                dismiss()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(palette.textPrimary.color)
                    .frame(width: 40, height: 40)
                    .background(palette.glassBar.color, in: Circle())
                    .overlay(Circle().strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
            }
            .accessibilityLabel("返回")

            Button {
                showSwitcher = true
            } label: {
                let shape = Capsule()
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(selected.map { "\($0.family.name) · \($0.season.label.isEmpty ? $0.season.slug : $0.season.label)" } ?? "选择地图")
                            .bentoType(.bodyMedium)
                            .foregroundStyle(palette.textPrimary.color)
                            .lineLimit(1)
                        Text(mapSubtitle)
                            .bentoType(.badge)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.down")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.textSecondary.color)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(palette.glassBar.color, in: shape)
                .overlay(shape.strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
            }
            .disabled(targets.isEmpty)

            if let current = selected, !current.isSnapshot {
                Button {
                    reloadTick += 1
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(palette.textPrimary.color)
                        .frame(width: 40, height: 40)
                        .background(palette.glassBar.color, in: Circle())
                        .overlay(Circle().strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
                }
                .accessibilityLabel("刷新地图")

                if let url = services.endpoints.liveMapWebURL(
                    familySlug: current.family.slug,
                    seasonSlug: current.season.slug
                ) {
                    Button {
                        openURL(url)
                    } label: {
                        Image(systemName: "safari")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(palette.textPrimary.color)
                            .frame(width: 40, height: 40)
                            .background(palette.glassBar.color, in: Circle())
                            .overlay(Circle().strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
                    }
                    .accessibilityLabel("在浏览器中打开")
                }
            }
        }
        .padding(.horizontal, BentoSpacing.inset)
        .padding(.top, BentoSpacing.small)
    }

    private var mapSubtitle: String {
        guard let selected else { return "服务器地图" }
        if selected.isSnapshot { return "历史快照 · 双指围绕焦点缩放" }
        if selected.isArchived { return "归档交互地图（中继存档）" }
        return "实时 Conflux 地图"
    }

    private var switcherSheet: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(spacing: BentoSpacing.small) {
                    ForEach(targets) { item in
                        let isSelected = item == selected
                        Button {
                            selectedKey = item.id
                            showSwitcher = false
                        } label: {
                            BentoCard(soft: !isSelected) {
                                HStack {
                                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                                        Text("\(item.family.name) · \(item.season.label.isEmpty ? item.season.slug : item.season.label)")
                                            .bentoType(.cardTitle)
                                        let meta = [item.season.version, McFormatters.seasonStateLabel(item.season.state)]
                                            .compactMap { $0 }
                                            .filter { !$0.isEmpty }
                                            .joined(separator: " · ")
                                        Text(meta)
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                    }
                                    Spacer(minLength: 0)
                                    if item.isSnapshot {
                                        McBadge("历史快照", tone: .neutral)
                                    } else if item.isArchived {
                                        McBadge("归档地图", tone: .accent)
                                    } else {
                                        McBadge("实时地图", tone: .success)
                                    }
                                }
                            }
                        }
                        .buttonStyle(BentoCardButtonStyle())
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color.ignoresSafeArea())
            .navigationTitle("切换服务器地图")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { showSwitcher = false }
                }
            }
        }
    }

    private func loadTargets(force: Bool) async {
        loading = families.isEmpty
        errorMessage = nil
        do {
            families = try await services.explore.fetchHomeFamilies(force: force)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

// MARK: - Cached Snapshot Image Viewport (Zero Per-Frame Canvas Loop, Clamped Pan & Focal Zoom)

private struct McSnapshotMapCanvas: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion

    let urls: [URL]
    let title: String
    let httpClient: IgngHttpClient?

    @State private var cachedImage: UIImage?
    @State private var loading = true
    @State private var failed = false

    @State private var zoom: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var dragBase: CGSize = .zero
    @State private var isDragging = false
    @State private var pinchStartZoom: CGFloat = 1
    @State private var pinchStartOffset: CGSize = .zero
    @State private var isPinching = false

    var body: some View {
        GeometryReader { proxy in
            let viewport = proxy.size
            ZStack(alignment: .bottomTrailing) {
                palette.canvas.color.ignoresSafeArea()

                if loading {
                    BentoLoadingView("正在加载历史快照…")
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if failed || cachedImage == nil {
                    BentoEmptyState(
                        symbol: "photo",
                        title: "历史地图快照尚未生成",
                        message: "\(title) 暂无静态快照图像。"
                    )
                    .padding(BentoSpacing.inset)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if let image = cachedImage {
                    Image(uiImage: image)
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                        .frame(width: viewport.width, height: viewport.height)
                        .scaleEffect(zoom)
                        .offset(offset)
                        .onChange(of: viewport) { _, size in
                            offset = McMapViewportMath.clampedOffset(offset, scale: zoom, viewportSize: size, imageSize: image.size)
                            isDragging = false
                            isPinching = false
                        }
                        .clipped()
                        .contentShape(Rectangle())
                        .onTapGesture(count: 2) {
                            withAnimation(motion.dock) {
                                if zoom > 1.2 {
                                    zoom = 1
                                    offset = .zero
                                } else {
                                    zoom = 2.6
                                }
                            }
                        }
                        .gesture(
                            DragGesture()
                                .onChanged { value in
                                    if !isDragging {
                                        isDragging = true
                                        dragBase = offset
                                    }
                                    let proposed = CGSize(
                                        width: dragBase.width + value.translation.width,
                                        height: dragBase.height + value.translation.height
                                    )
                                    offset = McMapViewportMath.clampedOffset(proposed, scale: zoom, viewportSize: viewport, imageSize: image.size)
                                }
                                .onEnded { _ in
                                    isDragging = false
                                }
                        )
                        .simultaneousGesture(
                            MagnifyGesture()
                                .onChanged { value in
                                    if !isPinching {
                                        isPinching = true
                                        pinchStartZoom = zoom
                                        pinchStartOffset = offset
                                    }
                                    let anchor = CGPoint(
                                        x: value.startAnchor.x * viewport.width,
                                        y: value.startAnchor.y * viewport.height
                                    )
                                    let updated = McMapViewportMath.anchoredZoom(
                                        currentZoom: pinchStartZoom,
                                        currentOffset: pinchStartOffset,
                                        pinchScale: value.magnification,
                                        anchor: anchor,
                                        viewportSize: viewport,
                                        imageSize: image.size
                                    )
                                    zoom = updated.zoom
                                    offset = updated.offset
                                }
                                .onEnded { _ in
                                    isPinching = false
                                }
                        )

                    if zoom > 1.02 {
                        Button("重置视角") {
                            withAnimation(motion.dock) {
                                zoom = 1
                                offset = .zero
                            }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        .padding(BentoSpacing.inset)
                    }
                }
            }
        }
        .task(id: urls) {
            await loadSnapshot()
        }
    }

    private func loadSnapshot() async {
        loading = true
        failed = false
        cachedImage = nil
        for url in urls {
            do {
                let data: Data
                if let httpClient {
                    data = try await httpClient.mediaData(url: url, allowAnonymousFallback: true)
                } else {
                    let (bytes, _) = try await URLSession.shared.data(from: url)
                    data = bytes
                }
                if let uiImage = UIImage(data: data) {
                    zoom = 1
                    offset = .zero
                    cachedImage = uiImage
                    loading = false
                    return
                }
            } catch {
                continue
            }
        }
        loading = false
        failed = true
    }
}

// MARK: - Live Conflux WebView

private struct McLiveMapWebView: View {
    let url: URL
    let reloadTick: Int
    @State private var isLoading = true
    @State private var failed = false
    @State private var retry = 0

    var body: some View {
        ZStack {
            MapWebViewRepresentable(url: url, reloadTick: reloadTick + retry, isLoading: $isLoading, failed: $failed)
                .ignoresSafeArea(edges: .bottom)
            if isLoading {
                BentoLoadingView("正在加载实时地图…")
                    .allowsHitTesting(false)
            } else if failed {
                BentoErrorState(message: "实时地图加载失败") { retry += 1 }
            }
        }
    }
}

private struct MapWebViewRepresentable: UIViewRepresentable {
    let url: URL
    let reloadTick: Int
    @Binding var isLoading: Bool
    @Binding var failed: Bool

    func makeCoordinator() -> Coordinator {
        Coordinator(isLoading: $isLoading, failed: $failed)
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.navigationDelegate = context.coordinator
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        context.coordinator.load(webView, url: url, tick: reloadTick)
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate {
        @Binding var isLoading: Bool
        @Binding var failed: Bool
        private var requestedURL: URL?
        private var lastTick: Int?
        private var active: WKNavigation?

        init(isLoading: Binding<Bool>, failed: Binding<Bool>) {
            _isLoading = isLoading
            _failed = failed
        }

        func load(_ webView: WKWebView, url: URL, tick: Int) {
            guard requestedURL != url || lastTick != tick else { return }
            requestedURL = url
            lastTick = tick
            active = webView.load(URLRequest(url: url))
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            guard active === navigation else { return }
            failed = false
            isLoading = true
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard active === navigation else { return }
            failed = false
            isLoading = false
            let cssScript = "(function(){var s=document.createElement('style');s.innerHTML='.igng-sh,.igng-map-island--snapshot,.igng-map-island{display:none!important;}';document.head.appendChild(s);})();"
            webView.evaluateJavaScript(cssScript, completionHandler: nil)
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            self.webView(webView, didFail: navigation, withError: error)
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            guard active === navigation else { return }
            failed = true
            isLoading = false
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction,
            decisionHandler: @escaping @MainActor @Sendable (WKNavigationActionPolicy) -> Void
        ) {
            guard let target = navigationAction.request.url else {
                decisionHandler(.cancel)
                return
            }
            if target.host?.lowercased() == "mc.igng.net" || target.scheme == "about" {
                decisionHandler(.allow)
            } else {
                decisionHandler(.cancel)
            }
        }
    }
}
#endif
