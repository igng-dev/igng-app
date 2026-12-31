#if os(iOS)
import IGNGCore
import SwiftUI
import UIKit

// MARK: - Typed Navigation Routes

public enum InkRoute: Hashable, Sendable {
    case search(initialType: String? = nil)
    case history
    case downloads
    case stats
    case followedAuthors
    case author(Int)
    case workDetail(Int)
    case reader(
        workID: Int,
        nodeID: String? = nil,
        explicitNode: Bool = false,
        targetBlockID: String? = nil,
        targetCharOffset: Int = 0,
        targetPageID: String? = nil,
        targetPageIndex: Int? = nil
    )
    case essays(Int)
    case essayDetail(workID: Int, essayID: Int)
    case backstage(Int)
    case appeals
    case creator
    case appSettings
    case loginDevices
    case exploreTag(workType: String, tag: String)
}

public struct InkReaderPresentation: Identifiable, Equatable, Sendable {
    public let id = UUID()
    public let workID: Int
    public let nodeID: String?
    public let explicitNode: Bool
    public let localOnly: Bool
    public let targetBlockID: String?
    public let targetCharOffset: Int
    public let targetPageID: String?
    public let targetPageIndex: Int?

    public init(
        workID: Int,
        nodeID: String? = nil,
        explicitNode: Bool = false,
        localOnly: Bool = false,
        targetBlockID: String? = nil,
        targetCharOffset: Int = 0,
        targetPageID: String? = nil,
        targetPageIndex: Int? = nil
    ) {
        self.workID = workID
        self.nodeID = nodeID
        self.explicitNode = explicitNode
        self.localOnly = localOnly
        self.targetBlockID = targetBlockID
        self.targetCharOffset = targetCharOffset
        self.targetPageID = targetPageID
        self.targetPageIndex = targetPageIndex
    }
}

@MainActor
@Observable
public final class InkNavigationCoordinator {
    public var activeReader: InkReaderPresentation?
    public var toast: BentoToastMessage?

    public init() {}

    public func openReader(
        workID: Int,
        nodeID: String? = nil,
        explicitNode: Bool = false,
        localOnly: Bool = false,
        targetBlockID: String? = nil,
        targetCharOffset: Int = 0,
        targetPageID: String? = nil,
        targetPageIndex: Int? = nil
    ) {
        activeReader = InkReaderPresentation(
            workID: workID,
            nodeID: nodeID,
            explicitNode: explicitNode,
            localOnly: localOnly,
            targetBlockID: targetBlockID,
            targetCharOffset: targetCharOffset,
            targetPageID: targetPageID,
            targetPageIndex: targetPageIndex
        )
    }

    public func showToast(_ text: String, kind: BentoToastMessage.Kind = .info) {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        toast = BentoToastMessage(text, kind: kind)
    }
}

// MARK: - Subpage Header & Badges

struct InkSubpageHeader<Trailing: View>: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.bentoPalette) private var palette
    let title: String
    let subtitle: String?
    let onBack: (() -> Void)?
    let trailing: Trailing

    init(
        _ title: String,
        subtitle: String? = nil,
        onBack: (() -> Void)? = nil,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.title = title
        self.subtitle = subtitle
        self.onBack = onBack
        self.trailing = trailing()
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: BentoSpacing.small) {
                Button {
                    if let onBack {
                        onBack()
                    } else {
                        dismiss()
                    }
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(palette.textPrimary.color)
                        .frame(width: 38, height: 38)
                        .background(palette.tileSoft.color, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("返回")

                VStack(alignment: .leading, spacing: 1) {
                    Text(title)
                        .bentoType(.subpageTitle)
                        .lineLimit(1)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .bentoType(.meta)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 4)
                trailing
            }
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.vertical, 10)
            BentoDivider()
        }
        .background(palette.canvas.color)
        .toolbar(.hidden, for: .navigationBar)
    }
}

extension InkSubpageHeader where Trailing == EmptyView {
    init(_ title: String, subtitle: String? = nil) {
        self.init(title, subtitle: subtitle, trailing: { EmptyView() })
    }
}

struct InkBadge: View {
    enum Tone { case accent, success, warning, danger, neutral }

    @Environment(\.bentoPalette) private var palette
    let text: String
    var tone: Tone = .accent

    var body: some View {
        let fg: Color = switch tone {
        case .accent: palette.accent.color
        case .success: palette.success.color
        case .warning: palette.warning.color
        case .danger: palette.danger.color
        case .neutral: palette.textSecondary.color
        }
        let bg: Color = switch tone {
        case .accent: palette.accentSoft.color
        case .success: palette.successBg.color
        case .warning: palette.warningBg.color
        case .danger: palette.dangerBg.color
        case .neutral: palette.tileSoft.color
        }
        Text(text)
            .bentoType(.badge)
            .foregroundStyle(fg)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(bg, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
    }
}

// MARK: - Offline-Aware Fixed-Ratio Cover & Media Views (Fixes I5)

/// A cover can require confirmation independently of the manuscript. Never
/// render its placeholder as an image or reuse an offline cover while gated.
private struct InkRestrictedCover: View {
    @Environment(InkAppContext.self) private var context
    @Environment(\.scenePhase) private var phase
    let workID: Int
    @State private var image: URL?
    @State private var confirmedDelivery: InkMediaDeliveryDTO?
    @State private var warning: InkMediaDeliveryDTO?
    @State private var notice: String?
    @State private var request = 0
    @State private var loading = false

    var body: some View {
        Group {
            if let image {
                let local = context.offlineStorage.mediaIndex.localFileURL(workID: workID, remoteURL: image.absoluteString)
                BentoAsyncImage(url: image, contentMode: .fill, offlineFile: local, preferOffline: true)
                    .environment(\.bentoImageSession, InkCoverCache.allowsReuse(image, workID: workID, delivery: confirmedDelivery)
                        ? context.coverImages : nil)
            } else {
                VStack(spacing: 4) {
                    if loading { ProgressView() }
                    else { Image(systemName: "eye.slash") }
                    Text(notice ?? "查看封面").bentoType(.badge).multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(Rectangle())
                .highPriorityGesture(TapGesture().onEnded { open() })
                .accessibilityElement(children: .combine)
                .accessibilityLabel("封面限制查看，点按确认")
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { open() }
            }
        }
        .alert("封面限制查看", isPresented: Binding(
            get: { warning != nil }, set: { if !$0 { warning = nil } }
        ), presenting: warning) { delivery in
            Button("取消", role: .cancel) {}
            Button("确认查看") {
                guard context.isCurrentAccount,
                      context.workRepository.confirmReading(workID: workID, challenge: delivery.warningChallenge, subject: "cover")
                else { notice = "请重试"; return }
                open()
            }
        } message: { delivery in
            Text(delivery.warningMessage?.nilIfBlank ?? "此封面已标记为限制查看，是否继续？")
        }
        .task(id: "\(request):\(phase == .active)") {
            guard phase == .active, context.isCurrentAccount else { return }
            let silent = !loading
            guard !silent || (image == nil && context.workRepository.shouldRecheckCover(workID: workID)) else { return }
            defer { if !silent { loading = false } }
            do {
                let result = try await context.workRepository.getCover(workID: workID)
                guard !Task.isCancelled, context.isCurrentAccount, phase == .active else { return }
                if let url = context.endpoints.resolveMediaURL(result.imageURL, workID: workID) {
                    confirmedDelivery = result.coverDelivery
                    image = url
                } else if silent {
                    return
                } else if let delivery = result.coverDelivery, delivery.display == "WARN_IMAGE",
                          delivery.warningChallenge?.nilIfBlank != nil {
                    warning = delivery
                } else {
                    notice = result.coverDelivery?.display == "PENDING_PLACEHOLDER" ? "审核中" : "暂无封面"
                }
            } catch {
                if !silent && !Task.isCancelled { notice = "重试" }
            }
        }
        .onChange(of: phase) { _, phase in
            if phase == .background { image = nil; warning = nil }
        }
        .onDisappear { image = nil; warning = nil }
    }

    private func open() {
        guard !loading else { return }
        notice = nil
        loading = true
        request += 1
    }
}

struct InkCoverView: View {
    @Environment(InkAppContext.self) private var context
    @Environment(\.bentoPalette) private var palette
    let workID: Int?
    let coverURL: String?
    let mediaID: String?
    let title: String
    let isGallery: Bool
    let endpoints: InkSiteEndpoints
    let mediaIndex: InkOfflineMediaIndex?
    var preferOffline = false
    var cornerRadius: CGFloat = BentoRadius.xs
    var topBadge: String? = nil
    var hasUpdateDot: Bool = false
    var delivery: InkMediaDeliveryDTO? = nil

    var body: some View {
        let ratio: CGFloat = isGallery ? (3.0 / 4.0) : (2.0 / 3.0)
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        let raw = delivery?.url?.nilIfBlank ?? coverURL
        let resolvedString = endpoints.resolveMediaURLString(raw, workID: workID)
        let localFile = mediaIndex?.localFileURL(workID: workID, mediaID: mediaID, remoteURL: resolvedString ?? coverURL)

        Color.clear
            .aspectRatio(ratio, contentMode: .fit)
            .overlay {
                ZStack {
                    palette.tileSoft.color
                    if let workID, delivery?.display == "WARN_IMAGE" {
                        InkRestrictedCover(workID: workID)
                            .id("\(workID):\(raw ?? ""):\(delivery?.accessGeneration ?? 0):\(delivery?.generation ?? 0)")
                    } else if delivery?.display == "PENDING_PLACEHOLDER" {
                        Text("审核中").bentoType(.badge)
                    } else if delivery?.display == "UNAVAILABLE" || delivery?.display == "LIMITED_PLACEHOLDER" {
                        Image(systemName: "eye.slash")
                    } else if let remoteURL = resolvedString.flatMap(URL.init(string:)) {
                        let approved = InkCoverCache.allowsReuse(remoteURL, workID: workID, delivery: delivery)
                        let downloaded = approved ? context.offlineStorage.mediaIndex.localFileURL(
                            workID: workID, remoteURL: remoteURL.absoluteString
                        ) : localFile
                        BentoAsyncImage(
                            url: remoteURL,
                            contentMode: .fill,
                            fallbackSymbol: isGallery ? "photo.on.rectangle.angled" : "book.closed",
                            offlineFile: downloaded,
                            preferOffline: preferOffline || approved
                        )
                        .environment(\.bentoImageSession, approved ? context.coverImages : nil)
                    } else {
                        VStack(spacing: 4) {
                            Image(systemName: isGallery ? "photo.on.rectangle.angled" : "book.closed")
                                .font(.title3)
                                .foregroundStyle(palette.textMuted.color)
                            Text(String(title.prefix(4)))
                                .bentoType(.badge)
                                .foregroundStyle(palette.textMuted.color)
                                .lineLimit(1)
                        }
                        .padding(6)
                    }
                }
            }
            .clipShape(shape)
            .overlay(shape.strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
            .overlay(alignment: .topLeading) {
                if let topBadge, !topBadge.isEmpty {
                    Text(topBadge)
                        .bentoType(.badge)
                        .foregroundStyle(.white)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.black.opacity(0.62), in: RoundedRectangle(cornerRadius: 4, style: .continuous))
                        .padding(5)
                }
            }
            .overlay(alignment: .topTrailing) {
                if hasUpdateDot {
                    Circle()
                        .fill(palette.danger.color)
                        .frame(width: 9, height: 9)
                        .overlay(Circle().strokeBorder(palette.tile.color, lineWidth: 1.5))
                        .padding(5)
                }
            }
    }
}

struct InkMediaImageView: View {
    let workID: Int?
    let mediaID: String?
    let remoteURLString: String?
    let contentMode: ContentMode
    let fallbackSymbol: String
    let mediaIndex: InkOfflineMediaIndex?

    init(
        workID: Int? = nil,
        mediaID: String? = nil,
        remoteURLString: String?,
        contentMode: ContentMode = .fit,
        fallbackSymbol: String = "photo",
        mediaIndex: InkOfflineMediaIndex? = nil
    ) {
        self.workID = workID
        self.mediaID = mediaID
        self.remoteURLString = remoteURLString
        self.contentMode = contentMode
        self.fallbackSymbol = fallbackSymbol
        self.mediaIndex = mediaIndex
    }

    var body: some View {
        let localFile = mediaIndex?.localFileURL(workID: workID, mediaID: mediaID, remoteURL: remoteURLString)
        BentoAsyncImage(
            url: remoteURLString.flatMap(URL.init(string:)),
            contentMode: contentMode,
            fallbackSymbol: fallbackSymbol,
            offlineFile: localFile,
            preferOffline: true
        )
    }
}

// MARK: - Reusable Work Cards & Rows

struct InkWorkGridCard: View {
    @Environment(\.bentoPalette) private var palette
    let work: InkWorkSummaryDTO
    let endpoints: InkSiteEndpoints
    let mediaIndex: InkOfflineMediaIndex?

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            InkCoverView(
                workID: work.id,
                coverURL: work.coverURL,
                mediaID: work.metadata.coverID,
                title: work.title,
                isGallery: work.isGallery,
                endpoints: endpoints,
                mediaIndex: work.visibility == "PUBLIC" && !work.limited ? mediaIndex : nil,
                cornerRadius: BentoRadius.sm,
                topBadge: work.metadata.completion == "COMPLETED" ? "完结" : nil,
                delivery: work.coverDelivery
            )
            if let label = work.audienceLabel { InkBadge(text: label, tone: .warning) }
            Text(work.title)
                .bentoType(.bodyMedium)
                .foregroundStyle(palette.textPrimary.color)
                .lineLimit(1)
            HStack(spacing: 4) {
                Text(work.author.displayName)
                    .bentoType(.meta)
                    .foregroundStyle(palette.textSecondary.color)
                    .lineLimit(1)
                Spacer(minLength: 0)
                if work.rating.count > 0 {
                    Image(systemName: "star.fill")
                        .font(.system(size: 10))
                        .foregroundStyle(palette.warning.color)
                    Text(InkFormatters.formatRating(work.rating))
                        .bentoType(.meta)
                        .foregroundStyle(palette.warning.color)
                }
            }
        }
    }
}

struct InkWorkListRow: View {
    @Environment(\.bentoPalette) private var palette
    let work: InkWorkSummaryDTO
    let endpoints: InkSiteEndpoints
    let mediaIndex: InkOfflineMediaIndex?

    var body: some View {
        BentoCard {
            HStack(alignment: .top, spacing: BentoSpacing.gap) {
                InkCoverView(
                    workID: work.id,
                    coverURL: work.coverURL,
                    mediaID: work.metadata.coverID,
                    title: work.title,
                    isGallery: work.isGallery,
                    endpoints: endpoints,
                    mediaIndex: work.visibility == "PUBLIC" && !work.limited ? mediaIndex : nil,
                    cornerRadius: BentoRadius.xs,
                    delivery: work.coverDelivery
                )
                .frame(width: 68)

                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        Text(work.title)
                            .bentoType(.cardTitle)
                            .foregroundStyle(palette.textPrimary.color)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                        if work.rating.count > 0 {
                            HStack(spacing: 2) {
                                Image(systemName: "star.fill")
                                    .font(.system(size: 11))
                                Text(InkFormatters.formatRating(work.rating))
                                    .bentoType(.caption)
                            }
                            .foregroundStyle(palette.warning.color)
                        }
                    }

                    if let label = work.audienceLabel { InkBadge(text: label, tone: .warning) }
                    let unit = InkFormatters.episodeUnitLabel(work.type, galleryFormat: work.metadata.galleryFormat)
                    Text("\(work.author.displayName) · \(InkFormatters.completionLabel(work.metadata.completion, type: work.type)) · \(work.nodeCount) \(unit)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                        .lineLimit(1)

                    if !work.metadata.description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Text(work.metadata.description.trimmingCharacters(in: .whitespacesAndNewlines))
                            .bentoType(.caption)
                            .foregroundStyle(palette.textMuted.color)
                            .lineLimit(2)
                    }

                    if !work.metadata.tags.isEmpty {
                        HStack(spacing: 6) {
                            ForEach(Array(work.metadata.tags.prefix(3)), id: \.self) { tag in
                                InkBadge(text: "#\(tag)", tone: .neutral)
                            }
                        }
                    }
                }
            }
        }
    }
}

// MARK: - Fullscreen Zoomable Image Lightbox

struct InkImageLightbox: View {
    let workID: Int?
    let mediaID: String?
    let imageURLString: String
    let title: String
    let mediaIndex: InkOfflineMediaIndex?
    let onDismiss: () -> Void

    @State private var scale: CGFloat = 1.0
    @State private var lastScale: CGFloat = 1.0
    @State private var offset: CGSize = .zero
    @State private var lastOffset: CGSize = .zero

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.black.ignoresSafeArea()

                InkMediaImageView(
                    workID: workID,
                    mediaID: mediaID,
                    remoteURLString: imageURLString,
                    contentMode: .fit,
                    mediaIndex: mediaIndex
                )
                .scaleEffect(scale)
                .offset(offset)
                .gesture(
                    MagnifyGesture()
                        .onChanged { value in
                            let raw = lastScale * value.magnification
                            scale = min(4.0, max(1.0, raw))
                            if scale <= 1.02 {
                                offset = .zero
                                lastOffset = .zero
                            }
                        }
                        .onEnded { _ in
                            if scale <= 1.05 {
                                withAnimation(.easeOut(duration: 0.18)) {
                                    scale = 1.0
                                    offset = .zero
                                }
                                lastScale = 1.0
                                lastOffset = .zero
                            } else {
                                lastScale = scale
                            }
                        }
                )
                .simultaneousGesture(
                    DragGesture()
                        .onChanged { drag in
                            guard scale > 1.05 else { return }
                            let maxX = (geo.size.width * (scale - 1)) / 2
                            let maxY = (geo.size.height * (scale - 1)) / 2
                            let nextX = min(maxX, max(-maxX, lastOffset.width + drag.translation.width))
                            let nextY = min(maxY, max(-maxY, lastOffset.height + drag.translation.height))
                            offset = CGSize(width: nextX, height: nextY)
                        }
                        .onEnded { _ in
                            lastOffset = offset
                        }
                )
                .onTapGesture(count: 2) {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        if scale > 1.05 {
                            scale = 1.0
                            lastScale = 1.0
                            offset = .zero
                            lastOffset = .zero
                        } else {
                            scale = 2.2
                            lastScale = 2.2
                        }
                    }
                }

                VStack {
                    HStack {
                        Text(title)
                            .bentoType(.bodyMedium)
                            .foregroundStyle(.white)
                            .lineLimit(1)
                        Spacer()
                        Button(action: onDismiss) {
                            Image(systemName: "xmark.circle.fill")
                                .font(.title2)
                                .foregroundStyle(.white.opacity(0.9))
                        }
                        .accessibilityLabel("关闭预览")
                    }
                    .padding(.horizontal, BentoSpacing.inset)
                    .padding(.top, 12)
                    Spacer()
                }
            }
        }
    }
}

// MARK: - TOC & Bookmarks Sheet

struct InkTocAndBookmarksSheet: View {
    enum Tab: String, CaseIterable {
        case directory = "目录"
        case bookmarks = "书签"
    }

    @Environment(\.bentoPalette) private var palette
    let work: InkWorkDetailDTO
    let currentNodeID: String?
    let bookmarks: [InkBookmarkDTO]
    let downloadedNodeIDs: Set<String>
    let onSelectNode: (InkDirectoryNodeDTO) -> Void
    let onSelectBookmark: (InkBookmarkDTO) -> Void
    let onDeleteBookmark: (InkBookmarkDTO) -> Void
    let onDismiss: () -> Void

    @State private var tab: Tab = .directory
    @State private var reversedOrder = false

    var body: some View {
        let readable = work.readableDirectoryNodes()
        let ordered = reversedOrder ? Array(readable.reversed()) : readable

        NavigationStack {
            VStack(spacing: 0) {
                HStack {
                    Picker("目录与书签", selection: $tab) {
                        ForEach(Tab.allCases, id: \.self) { t in
                            let label = t == .bookmarks && !bookmarks.isEmpty ? "书签 (\(bookmarks.count))" : t.rawValue
                            Text(label).tag(t)
                        }
                    }
                    .pickerStyle(.segmented)

                    if tab == .directory {
                        Button {
                            reversedOrder.toggle()
                        } label: {
                            Label(reversedOrder ? "倒序" : "正序", systemImage: "arrow.up.arrow.down")
                                .bentoType(.caption)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(palette.tileSoft.color, in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(BentoSpacing.inset)

                BentoDivider()

                if tab == .directory {
                    if ordered.isEmpty {
                        BentoEmptyState(symbol: "list.bullet", title: "暂无可读章节", message: "作者尚未发布公开章节。")
                            .padding(BentoSpacing.inset)
                        Spacer()
                    } else {
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 0) {
                                ForEach(ordered) { node in
                                    let review = work.reviews[node.id]
                                    let banned = review?.level == "BANNED"
                                    let isCurrent = node.id == currentNodeID
                                    let isDownloaded = downloadedNodeIDs.contains(node.id)
                                    let prog = work.chapterProgress[node.id]

                                    Button {
                                        if !banned {
                                            onSelectNode(node)
                                        }
                                    } label: {
                                        HStack(spacing: BentoSpacing.small) {
                                            if isCurrent {
                                                Circle()
                                                    .fill(palette.accent.color)
                                                    .frame(width: 7, height: 7)
                                            }
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(InkFormatters.displayNodeTitle(node))
                                                    .bentoType(isCurrent ? .bodyMedium : .body)
                                                    .foregroundStyle(
                                                        banned
                                                            ? palette.textMuted.color
                                                            : (isCurrent ? palette.accent.color : palette.textPrimary.color)
                                                    )
                                                    .lineLimit(1)
                                                HStack(spacing: 8) {
                                                    if let chars = node.chars, chars > 0 {
                                                        Text("\(chars) 字").bentoType(.meta)
                                                    } else if let imgs = node.imageCount, imgs > 0 {
                                                        Text("\(imgs) 页").bentoType(.meta)
                                                    }
                                                    if let prog, prog.maxCoverage > 0 {
                                                        Text(prog.completed ? "已读完" : "已读 \(prog.maxCoverage)%")
                                                            .bentoType(.meta)
                                                    }
                                                }
                                                .foregroundStyle(palette.textMuted.color)
                                            }
                                            Spacer()
                                            if let restricted = InkFormatters.restrictedNodeLabel(review: review, node: node) {
                                                InkBadge(text: restricted, tone: banned ? .danger : .warning)
                                            }
                                            if isDownloaded {
                                                Image(systemName: "arrow.down.circle.fill")
                                                    .foregroundStyle(palette.success.color)
                                                    .font(.caption)
                                            }
                                        }
                                        .padding(.horizontal, BentoSpacing.inset)
                                        .padding(.vertical, 12)
                                        .contentShape(Rectangle())
                                    }
                                    .buttonStyle(.plain)
                                    .disabled(banned)
                                    BentoDivider()
                                }
                            }
                        }
                    }
                } else {
                    if bookmarks.isEmpty {
                        BentoEmptyState(
                            symbol: "bookmark",
                            title: "暂无书签",
                            message: "在阅读器顶部菜单点击书签图标，即可记录当前段落或画页。"
                        )
                        .padding(BentoSpacing.inset)
                        Spacer()
                    } else {
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: BentoSpacing.small) {
                                ForEach(bookmarks) { bm in
                                    BentoCard {
                                        HStack {
                                            Text(bm.chapterTitle.nilIfBlank ?? "书签")
                                                .bentoType(.bodyMedium)
                                                .foregroundStyle(palette.accent.color)
                                            if bm.localOnly {
                                                InkBadge(text: "本机待同步", tone: .neutral)
                                            }
                                            Spacer()
                                            Button {
                                                onDeleteBookmark(bm)
                                            } label: {
                                                Image(systemName: "trash")
                                                    .font(.caption)
                                                    .foregroundStyle(palette.textMuted.color)
                                            }
                                            .buttonStyle(.plain)
                                            .accessibilityLabel("删除书签")
                                        }
                                        if !bm.excerpt.isEmpty {
                                            Text(bm.excerpt)
                                                .bentoType(.body)
                                                .foregroundStyle(palette.textPrimary.color)
                                                .lineLimit(2)
                                        }
                                        HStack {
                                            Text(String(format: "章节进度 %.0f%%", bm.progressRatio * 100))
                                                .bentoType(.meta)
                                                .foregroundStyle(palette.textMuted.color)
                                            Spacer()
                                            Button("跳转至此") {
                                                onSelectBookmark(bm)
                                            }
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.accent.color)
                                        }
                                    }
                                }
                            }
                            .padding(BentoSpacing.inset)
                        }
                    }
                }
            }
            .background(palette.canvas.color)
            .navigationTitle(work.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭", action: onDismiss)
                }
            }
        }
    }
}

// MARK: - Offline Chapter Download Picker Sheet

/// A cached reading snapshot may outlive the permission to download new chapters.
struct InkDownloadAccessSheet: View {
    let context: InkAppContext
    let workID: Int
    let currentNodeID: String?
    let onOpenDownloads: (() -> Void)?
    let onShowToast: (String) -> Void
    let onDismiss: () -> Void

    @State private var detail: InkWorkDetailDTO?
    @State private var failure: String?

    var body: some View {
        Group {
            if let detail {
                InkOfflineDownloadSheet(context: context, work: detail, currentNodeID: currentNodeID,
                                        onOpenDownloads: onOpenDownloads, onShowToast: onShowToast, onDismiss: onDismiss)
            } else if let failure {
                BentoErrorState(title: "无法新增下载", message: failure, retryTitle: "关闭", onRetry: onDismiss)
            } else {
                BentoLoadingView("正在检查下载权限…")
            }
        }
        .task(id: workID) {
            guard detail == nil, failure == nil, context.isCurrentAccount else { return }
            do {
                let fresh = try await context.workRepository.getWorkDetail(workID: workID, force: true)
                guard !Task.isCancelled, context.isCurrentAccount else { return }
                if fresh.requiresWarning {
                    failure = "请先在作品详情确认查看限制内容"
                } else if fresh.id == workID, fresh.permitsOffline {
                    detail = fresh
                } else {
                    failure = "本作品目前仅支持在线阅读"
                }
            } catch {
                if !Task.isCancelled { failure = InkErrorMapper.describe(error) }
            }
        }
    }
}

struct InkOfflineDownloadSheet: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let work: InkWorkDetailDTO
    let currentNodeID: String?
    let onOpenDownloads: (() -> Void)?
    let onShowToast: (String) -> Void
    let onDismiss: () -> Void

    @State private var resolvedPages: [String: Int] = [:]
    @State private var selectedNodeIDs: Set<String> = []
    @State private var initialized = false
    @State private var confirmMetered = false

    var body: some View {
        let readable = work.readableDirectoryNodes()
        let downloaded = context.downloadManager.completedNodesByWork[work.id] ?? []
        let unit = InkFormatters.episodeUnitLabel(work.type, galleryFormat: work.metadata.galleryFormat)
        let pages = work.comicPageCounts.merging(resolvedPages) { _, exact in exact }
        let hasMissingPages = work.isGallery && selectedNodeIDs.contains { pages[$0] == nil }
        let estimate = InkOfflineDownloadEstimate.estimate(
            work: work,
            selectedNodeIDs: Array(selectedNodeIDs),
            alreadyDownloadedIDs: downloaded,
            resolvedPages: resolvedPages
        )

        NavigationStack {
            VStack(spacing: 0) {
                Text("离线副本仅限当前账号使用。已下载的章节会一直保留，补下只会添加新章节。")
                    .bentoType(.caption)
                    .padding(.horizontal, BentoSpacing.inset)
                HStack(spacing: BentoSpacing.small) {
                    Button("全选未下") {
                        selectedNodeIDs = Set(work.undownloadedNodeIDs(excluding: downloaded))
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                    if let cur = currentNodeID,
                       let startIdx = readable.firstIndex(where: { $0.id == cur }) {
                        Button("从当前往后") {
                            let slice = readable[startIdx...]
                                .filter { work.canDownload($0.id) && !downloaded.contains($0.id) }
                                .map(\.id)
                            selectedNodeIDs = Set(slice)
                        }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                    }

                    Spacer()

                    if let onOpenDownloads {
                        Button("离线管理") {
                            onDismiss()
                            onOpenDownloads()
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)
                    }
                }
                .padding(BentoSpacing.inset)

                BentoDivider()

                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(readable) { node in
                            let banned = !work.canDownload(node.id)
                            let isDone = downloaded.contains(node.id)
                            let isSelected = selectedNodeIDs.contains(node.id)

                            Button {
                                guard !banned, !isDone else { return }
                                if isSelected {
                                    selectedNodeIDs.remove(node.id)
                                } else {
                                    selectedNodeIDs.insert(node.id)
                                }
                            } label: {
                                HStack(spacing: BentoSpacing.small) {
                                    Image(systemName: isDone ? "checkmark.circle.fill" : (isSelected ? "checkmark.square.fill" : "square"))
                                        .foregroundStyle(
                                            isDone
                                                ? palette.success.color
                                                : (isSelected ? palette.accent.color : palette.textMuted.color)
                                        )
                                    Text(InkFormatters.displayNodeTitle(node))
                                        .bentoType(.body)
                                        .foregroundStyle(banned ? palette.textMuted.color : palette.textPrimary.color)
                                        .lineLimit(1)
                                    Spacer()
                                    if let count = pages[node.id] {
                                        Text("\(count) 页").bentoType(.caption)
                                    }
                                    if isDone {
                                        InkBadge(text: "已离线", tone: .success)
                                    } else if banned {
                                        InkBadge(text: "仅在线", tone: .warning)
                                    }
                                }
                                .padding(.horizontal, BentoSpacing.inset)
                                .padding(.vertical, 11)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .disabled(banned || isDone)
                            BentoDivider()
                        }
                    }
                }

                BentoDivider()
                VStack(alignment: .leading, spacing: BentoSpacing.small) {
                    if work.isGallery, estimate.toDownloadCount > 0 {
                        Text(hasMissingPages ? "部分页数待联网核实" : "已选 \(estimate.estimatedImageCount) 页")
                            .bentoType(.body)
                    }
                    Text(estimate.toDownloadCount > 0
                        ? "将新增下载 \(estimate.toDownloadCount) \(unit)" +
                            (hasMissingPages ? "" : " · 预计占用 \(InkFormatters.formatStorageSize(estimate.estimatedBytes))")
                        : "请选择尚未离线的章节")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)

                    Button("加入离线下载队列") {
                        enqueue(allowMeteredOnce: false)
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(estimate.toDownloadCount <= 0)
                }
                .padding(BentoSpacing.inset)
                .background(palette.tile.color)
            }
            .background(palette.canvas.color)
            .navigationTitle("离线缓存 · \(work.title)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭", action: onDismiss)
                }
            }
            .onAppear {
                guard !initialized else { return }
                initialized = true
                selectedNodeIDs = Set(
                    readable
                        .filter { work.canDownload($0.id) && !downloaded.contains($0.id) }
                        .prefix(20)
                        .map(\.id)
                )
            }
            .task(id: work.id) {
                let missing = try? await context.downloadManager.missingComicPages(
                    work: work, ids: work.undownloadedNodeIDs(excluding: downloaded)
                )
                resolvedPages = missing?.mapValues { $0.pages.count } ?? [:]
            }
            .alert("当前使用移动网络", isPresented: $confirmMetered) {
                Button("本次允许移动网络下载") {
                    enqueue(allowMeteredOnce: true, bypassMeteredPrompt: true)
                }
                Button("等待 Wi-Fi 自动下载") {
                    enqueue(allowMeteredOnce: false, bypassMeteredPrompt: true)
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text(hasMissingPages ? "当前开启了「仅 Wi-Fi 下载」，本次流量待核实。" :
                    "当前开启了「仅 Wi-Fi 下载」，预计消耗流量约 \(InkFormatters.formatStorageSize(estimate.estimatedBytes))。")
            }
        }
    }

    private func enqueue(allowMeteredOnce: Bool, bypassMeteredPrompt: Bool = false) {
        if !bypassMeteredPrompt,
           context.localStore.preferences.downloadWifiOnly,
           context.downloadManager.isMeteredNetwork(),
           !allowMeteredOnce {
            confirmMetered = true
            return
        }
        let completed = context.downloadManager.completedNodesByWork[work.id] ?? []
        let ordered = work.undownloadedNodeIDs(excluding: completed).filter { selectedNodeIDs.contains($0) }
        let pages = work.comicPageCounts.merging(resolvedPages) { _, exact in exact }
        guard !ordered.isEmpty else { return }
        context.downloadManager.enqueueDownload(
            workID: work.id,
            workTitle: work.title,
            workType: work.type,
            nodeIDs: ordered,
            allowMeteredOnce: allowMeteredOnce,
            pageCount: ordered.reduce(0) { $0 + (pages[$1] ?? 0) }
        )
        onShowToast("已加入离线下载队列（\(ordered.count) 节）")
        onDismiss()
    }
}

// MARK: - Discussion & Rating Sheet

struct InkDiscussionSheet: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let workID: Int
    let editionVersion: Int
    let targetType: String // WORK | CHAPTER | VOLUME | BLOCK | IMAGE | CHARACTER
    let title: String
    let subtitle: String?
    var nodeID: String? = nil
    var blockID: String? = nil
    var characterID: String? = nil
    var qualification: InkReadingQualificationDTO? = nil
    let isWorkOwner: Bool
    let onRequireLogin: () -> Void
    let onPosted: () -> Void
    let onDismiss: () -> Void

    @State private var response: InkCommentsResponseDTO?
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var includeSpoilers = false

    @State private var draftText = ""
    @State private var draftSpoiler = false
    @State private var replyTarget: InkCommentItemDTO?
    @State private var ratingScore: Int = 0
    @State private var submitting = false
    @State private var statusBanner: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if let statusBanner {
                    BentoErrorBanner(message: statusBanner, onDismiss: { self.statusBanner = nil })
                        .padding(.horizontal, BentoSpacing.inset)
                        .padding(.top, 8)
                }

                ScrollView {
                    LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                        if targetType == "WORK" {
                            ratingComposerCard
                        }

                        if let hidden = response?.hiddenSpoilerCount, hidden > 0 || includeSpoilers {
                            HStack {
                                Text(includeSpoilers ? "已展示含剧透讨论" : "已自动折叠 \(hidden) 条剧透评论")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                                Spacer()
                                Button(includeSpoilers ? "隐藏剧透" : "显示剧透") {
                                    includeSpoilers.toggle()
                                    context.localStore.setShowSpoilers(workID: workID, show: includeSpoilers)
                                    Task { await loadComments() }
                                }
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                            }
                            .padding(.horizontal, 4)
                        }

                        if loading && response == nil {
                            BentoLoadingView("正在加载讨论…")
                        } else if let errorMessage, response == nil {
                            BentoErrorState(message: errorMessage) {
                                Task { await loadComments() }
                            }
                        } else if let comments = response?.comments, !comments.isEmpty {
                            ForEach(comments) { item in
                                commentCard(item)
                            }
                            if let cursor = response?.nextCursor, !cursor.isEmpty {
                                Button("加载更多评论") {
                                    Task { await loadMore(cursor: cursor) }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle())
                            }
                        } else {
                            BentoEmptyState(
                                symbol: "bubble.left.and.bubble.right",
                                title: "还没有人留言",
                                message: "写下第一条读后感或段落吐槽吧。"
                            )
                        }
                    }
                    .padding(BentoSpacing.inset)
                }

                BentoDivider()
                commentComposerBar
            }
            .background(palette.canvas.color)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭", action: onDismiss)
                }
            }
            .task {
                includeSpoilers = context.localStore.showSpoilers(workID: workID)
                await loadComments()
            }
        }
    }

    @ViewBuilder
    private var ratingComposerCard: some View {
        BentoCard(soft: true) {
            HStack {
                Label("作品评分", systemImage: "star.circle")
                    .bentoType(.cardTitle)
                Spacer()
                if let mine = response?.mine, let sc = mine.score {
                    InkBadge(text: "我的评分 \(sc) 星", tone: .accent)
                }
            }

            if let qualification, !qualification.qualified && !isWorkOwner {
                Text("需达到有效阅读进度与时长门槛（已读 \(Int(qualification.percent))%，累计 \(InkFormatters.formatDuration(qualification.seconds))）后可提交评分。")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
            } else if !isWorkOwner {
                HStack(spacing: 8) {
                    ForEach(1...5, id: \.self) { star in
                        Button {
                            ratingScore = (ratingScore == star) ? 0 : star
                        } label: {
                            Image(systemName: star <= ratingScore ? "star.fill" : "star")
                                .font(.title3)
                                .foregroundStyle(star <= ratingScore ? palette.warning.color : palette.textMuted.color)
                        }
                        .buttonStyle(.plain)
                    }
                    Spacer()
                    if ratingScore > 0 {
                        Text("\(ratingScore) 星 · 填写下方短评后点击发送")
                            .bentoType(.meta)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                }
            }
        }
    }

    private func commentCard(_ item: InkCommentItemDTO) -> some View {
        BentoCard {
            HStack(spacing: 6) {
                Text(item.user?.displayName ?? "读者")
                    .bentoType(.bodyMedium)
                if item.isAuthor {
                    InkBadge(text: "作者", tone: .accent)
                }
                if let score = item.score, score > 0 {
                    InkBadge(text: "\(score)★", tone: .warning)
                }
                if item.spoiler {
                    InkBadge(text: "剧透", tone: .danger)
                }
                Spacer()
                Text(InkFormatters.relativeTime(item.createdAt))
                    .bentoType(.meta)
                    .foregroundStyle(palette.textMuted.color)
            }

            if let ctx = item.context?.nilIfBlank {
                HStack(spacing: 8) {
                    RoundedRectangle(cornerRadius: 2, style: .continuous)
                        .fill(palette.quoteBar.color)
                        .frame(width: 3)
                    Text(ctx)
                        .bentoType(.caption)
                        .foregroundStyle(palette.textMuted.color)
                        .lineLimit(2)
                }
                .padding(.vertical, 2)
            }

            if item.redacted {
                Text(item.redactedReason?.nilIfBlank ?? "该评论不可见")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textMuted.color)
            } else if let text = item.text?.nilIfBlank {
                Text(text)
                    .bentoType(.body)
                    .foregroundStyle(palette.textPrimary.color)
            }

            HStack(spacing: 16) {
                Button {
                    Task { await toggleLike(item) }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: item.liked ? "hand.thumbsup.fill" : "hand.thumbsup")
                        Text("\(item.counts.likes)")
                    }
                    .bentoType(.meta)
                    .foregroundStyle(item.liked ? palette.accent.color : palette.textSecondary.color)
                }
                .buttonStyle(.plain)

                Button("回复") {
                    replyTarget = item
                }
                .bentoType(.meta)
                .foregroundStyle(palette.textSecondary.color)

                if (isWorkOwner || response?.isWorkOwner == true) && !item.spoiler {
                    Button("标为剧透") {
                        Task {
                            _ = try? await context.workRepository.markCommentSpoiler(workID: workID, commentID: item.id)
                            await loadComments()
                        }
                    }
                    .bentoType(.meta)
                    .foregroundStyle(palette.warning.color)
                }
            }

            if !item.replies.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    ForEach(item.replies) { reply in
                        HStack(alignment: .top, spacing: 6) {
                            Text("\(reply.user?.displayName ?? "读者")：")
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                            Text(reply.text ?? "")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textPrimary.color)
                        }
                    }
                }
                .padding(8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.xs, style: .continuous))
            }
        }
    }

    private var commentComposerBar: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let replyTarget {
                HStack {
                    Text("回复 @\(replyTarget.user?.displayName ?? "读者")")
                        .bentoType(.meta)
                        .foregroundStyle(palette.accent.color)
                    Spacer()
                    Button("取消回复") { self.replyTarget = nil }
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)
                }
            }
            HStack(spacing: 8) {
                TextField(
                    ratingScore > 0 ? "写下你的评分短评…" : "发表评论…",
                    text: $draftText,
                    axis: .vertical
                )
                .lineLimit(1...4)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                Toggle("剧透", isOn: $draftSpoiler)
                    .labelsHidden()
                    .toggleStyle(.button)
                    .bentoType(.badge)

                Button(submitting ? "发送中" : "发送") {
                    Task { await submitPost() }
                }
                .buttonStyle(BentoButtonStyle(compact: true))
                .disabled(submitting || draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        .padding(BentoSpacing.inset)
        .background(palette.tile.color)
    }

    private func loadComments() async {
        loading = true
        errorMessage = nil
        do {
            let res = try await context.workRepository.listComments(
                workID: workID,
                targetType: targetType,
                nodeID: nodeID,
                blockID: blockID,
                characterID: characterID,
                includeSpoilers: includeSpoilers
            )
            response = res
        } catch {
            errorMessage = InkErrorMapper.describe(error)
        }
        loading = false
    }

    private func loadMore(cursor: String) async {
        guard let more = try? await context.workRepository.listComments(
            workID: workID,
            targetType: targetType,
            nodeID: nodeID,
            blockID: blockID,
            characterID: characterID,
            includeSpoilers: includeSpoilers,
            cursor: cursor
        ) else { return }
        if var current = response {
            current.comments.append(contentsOf: more.comments)
            current.nextCursor = more.nextCursor
            response = current
        }
    }

    private func toggleLike(_ item: InkCommentItemDTO) async {
        guard context.session.isSignedIn else {
            onRequireLogin()
            return
        }
        do {
            let res = try await context.workRepository.toggleCommentLike(
                workID: workID,
                commentID: item.id,
                liked: !item.liked
            )
            if var cur = response {
                cur.comments = cur.comments.map { row in
                    guard row.id == item.id else { return row }
                    var next = row
                    next.liked = res.liked
                    next.counts.likes = res.likes ?? max(0, row.counts.likes + (res.liked ? 1 : -1))
                    return next
                }
                response = cur
            }
        } catch {
            statusBanner = InkErrorMapper.describe(error)
        }
    }

    private func submitPost() async {
        guard context.session.isSignedIn else {
            onRequireLogin()
            return
        }
        let clean = draftText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        submitting = true
        statusBanner = nil
        do {
            if targetType == "WORK" && ratingScore > 0 && replyTarget == nil {
                _ = try await context.workRepository.submitRating(
                    workID: workID,
                    request: InkSubmitRatingRequest(score: ratingScore, text: clean, spoiler: draftSpoiler)
                )
            } else {
                _ = try await context.workRepository.createComment(
                    workID: workID,
                    request: InkCreateCommentRequest(
                        targetType: targetType,
                        nodeID: nodeID,
                        blockID: blockID,
                        characterID: characterID,
                        parentID: replyTarget?.id,
                        editionVersion: editionVersion,
                        text: clean,
                        spoiler: draftSpoiler
                    )
                )
            }
            draftText = ""
            ratingScore = 0
            replyTarget = nil
            onPosted()
            await loadComments()
        } catch {
            statusBanner = InkErrorMapper.describe(error)
        }
        submitting = false
    }
}

// MARK: - Report Sheet

struct InkReportSheet: View {
    @Environment(\.bentoPalette) private var palette
    let title: String
    let reasons: [InkReportReasonDTO]
    let onSubmit: (String?, String) async throws -> Void
    let onDismiss: () -> Void

    @State private var selectedCode: String = "SPOILER"
    @State private var detail: String = ""
    @State private var submitting = false
    @State private var errorMessage: String?

    private var effectiveReasons: [InkReportReasonDTO] {
        if !reasons.isEmpty { return reasons }
        return [
            InkReportReasonDTO(code: "SPOILER", title: "未标注剧透", description: "包含未标注的关键情节剧透"),
            InkReportReasonDTO(code: "COPYRIGHT", title: "侵权搬运", description: "未经授权搬运或抄袭"),
            InkReportReasonDTO(code: "OTHER", title: "其他问题", description: "其他违反社区规则的情形")
        ]
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    if let errorMessage {
                        BentoErrorBanner(message: errorMessage, onDismiss: { self.errorMessage = nil })
                    }
                    Text("选择举报类型").bentoType(.sectionTitle)
                    ForEach(effectiveReasons) { item in
                        let selected = selectedCode == item.code
                        Button {
                            selectedCode = item.code
                        } label: {
                            BentoCard(soft: !selected) {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.title).bentoType(.bodyMedium)
                                        if !item.description.isEmpty {
                                            Text(item.description)
                                                .bentoType(.caption)
                                                .foregroundStyle(palette.textSecondary.color)
                                        }
                                    }
                                    Spacer()
                                    Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(selected ? palette.accent.color : palette.textMuted.color)
                                }
                            }
                        }
                        .buttonStyle(.plain)
                    }

                    Text("补充说明").bentoType(.sectionTitle)
                    TextField("请简述具体问题…", text: $detail, axis: .vertical)
                        .lineLimit(3...6)
                        .padding(12)
                        .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))

                    Button(submitting ? "正在提交…" : "提交举报") {
                        Task {
                            submitting = true
                            errorMessage = nil
                            do {
                                try await onSubmit(selectedCode, detail.trimmingCharacters(in: .whitespacesAndNewlines))
                                onDismiss()
                            } catch {
                                errorMessage = InkErrorMapper.describe(error)
                            }
                            submitting = false
                        }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(submitting || detail.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("取消", action: onDismiss)
                }
            }
            .onAppear {
                if let first = effectiveReasons.first {
                    selectedCode = first.code
                }
            }
        }
    }
}

// MARK: - Offline Per-Chapter Storage Cleanup Sheet

struct InkOfflineManageChaptersSheet: View {
    @Environment(\.bentoPalette) private var palette
    let context: InkAppContext
    let workID: Int
    let workTitle: String
    let onShowToast: (String) -> Void
    let onDismiss: () -> Void

    @State private var manifest: InkOfflineWorkManifest?
    @State private var selectedNodeIDs: Set<String> = []
    @State private var busy = false

    private var completedRecords: [InkOfflineNodeRecord] {
        guard let manifest else { return [] }
        return manifest.nodes.values
            .filter(\.complete)
            .sorted { $0.downloadedAtMs < $1.downloadedAtMs }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if completedRecords.isEmpty {
                    BentoEmptyState(
                        symbol: "checkmark.circle",
                        title: "没有已缓存章节",
                        message: "该作品暂无可清理的离线章节。"
                    )
                    .padding(BentoSpacing.inset)
                    Spacer()
                } else {
                    HStack {
                        Button(selectedNodeIDs.count == completedRecords.count ? "取消全选" : "全选") {
                            if selectedNodeIDs.count == completedRecords.count {
                                selectedNodeIDs.removeAll()
                            } else {
                                selectedNodeIDs = Set(completedRecords.map(\.nodeID))
                            }
                        }
                        .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        Spacer()
                        let selectedBytes = completedRecords
                            .filter { selectedNodeIDs.contains($0.nodeID) }
                            .reduce(Int64(0)) { $0 + $1.byteSize }
                        if selectedBytes > 0 {
                            Text("可释放 \(InkFormatters.formatStorageSize(selectedBytes))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                    .padding(BentoSpacing.inset)

                    BentoDivider()

                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 0) {
                            ForEach(completedRecords, id: \.nodeID) { rec in
                                let selected = selectedNodeIDs.contains(rec.nodeID)
                                Button {
                                    if selected {
                                        selectedNodeIDs.remove(rec.nodeID)
                                    } else {
                                        selectedNodeIDs.insert(rec.nodeID)
                                    }
                                } label: {
                                    HStack(spacing: BentoSpacing.small) {
                                        Image(systemName: selected ? "checkmark.square.fill" : "square")
                                            .foregroundStyle((selected ? palette.danger : palette.textMuted).color)
                                        Text(rec.title.nilIfBlank ?? rec.nodeID)
                                            .bentoType(.body)
                                            .lineLimit(1)
                                        Spacer()
                                        Text(InkFormatters.formatStorageSize(rec.byteSize))
                                            .bentoType(.meta)
                                            .foregroundStyle(palette.textMuted.color)
                                    }
                                    .padding(.horizontal, BentoSpacing.inset)
                                    .padding(.vertical, 11)
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                BentoDivider()
                            }
                        }
                    }

                    BentoDivider()
                    Button(busy ? "正在清理…" : "删除所选离线章节（\(selectedNodeIDs.count)）") {
                        Task {
                            busy = true
                            let targets = Array(selectedNodeIDs)
                            await context.downloadManager.deleteOfflineNodes(workID: workID, nodeIDs: targets)
                            manifest = await context.offlineStorage.readManifest(workID: workID)
                            selectedNodeIDs.removeAll()
                            busy = false
                            onShowToast("已清理 \(targets.count) 个离线章节")
                            if manifest == nil || (manifest?.completedNodeIDs().isEmpty == true) {
                                onDismiss()
                            }
                        }
                    }
                    .buttonStyle(BentoButtonStyle())
                    .disabled(busy || selectedNodeIDs.isEmpty)
                    .padding(BentoSpacing.inset)
                }
            }
            .background(palette.canvas.color)
            .navigationTitle("管理章节 · \(workTitle)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭", action: onDismiss)
                }
            }
            .task {
                manifest = await context.offlineStorage.readManifest(workID: workID)
            }
        }
    }
}
#endif
