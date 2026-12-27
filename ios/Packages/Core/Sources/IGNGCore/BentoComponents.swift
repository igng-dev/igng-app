import SwiftUI

public struct BentoCard<Content: View>: View {
    @Environment(\.bentoPalette) private var palette
    private let soft: Bool
    private let pressed: Bool
    private let content: Content

    public init(soft: Bool = false, pressed: Bool = false, @ViewBuilder content: () -> Content) {
        self.soft = soft
        self.pressed = pressed
        self.content = content()
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.card, style: .continuous)
        let fill = pressed ? palette.tilePressed : (soft ? palette.tileSoft : palette.tile)
        VStack(alignment: .leading, spacing: BentoSpacing.small) { content }
            .padding(BentoSpacing.inset)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(fill.color, in: shape)
            .overlay(shape.strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
    }
}

public struct BentoDivider: View {
    @Environment(\.bentoPalette) private var palette
    public init() {}
    public var body: some View { palette.line.color.frame(height: BentoStroke.hairline) }
}

public struct BentoButtonStyle: ButtonStyle {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    private let compact: Bool

    public init(compact: Bool = false) {
        self.compact = compact
    }

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .bentoType(.bodyMedium)
            .frame(maxWidth: compact ? nil : .infinity, minHeight: 44)
            .padding(.horizontal, compact ? BentoSpacing.inset : 0)
            .foregroundStyle(palette.onAccent.color)
            .background(
                (configuration.isPressed ? palette.accentHover : palette.accent).color,
                in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
            )
            .scaleEffect(configuration.isPressed && motion != .reduced ? 0.99 : 1)
            .animation(motion.microAnimation, value: configuration.isPressed)
    }
}

public struct BentoSecondaryButtonStyle: ButtonStyle {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    private let compact: Bool

    public init(compact: Bool = false) {
        self.compact = compact
    }

    public func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
        configuration.label
            .bentoType(.bodyMedium)
            .frame(maxWidth: compact ? nil : .infinity, minHeight: 44)
            .padding(.horizontal, compact ? BentoSpacing.inset : 0)
            .foregroundStyle(palette.textPrimary.color)
            .background((configuration.isPressed ? palette.tilePressed : palette.tileSoft).color, in: shape)
            .overlay(shape.strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
            .scaleEffect(configuration.isPressed && motion != .reduced ? 0.99 : 1)
            .animation(motion.microAnimation, value: configuration.isPressed)
    }
}

/// Interactive press feedback style for card rows and navigation links.
public struct BentoCardButtonStyle: ButtonStyle {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion

    public init() {}

    public func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.card, style: .continuous)
        configuration.label
            .background(
                configuration.isPressed ? palette.tilePressed.color : Color.clear,
                in: shape
            )
            .overlay(
                configuration.isPressed ? palette.tilePressed.color.opacity(0.28) : Color.clear,
                in: shape
            )
            .scaleEffect(configuration.isPressed && motion != .reduced ? 0.99 : 1)
            .animation(motion.microAnimation, value: configuration.isPressed)
    }
}

public struct BentoPage<Content: View>: View {
    @Environment(\.bentoWindow) private var window
    @Environment(\.bentoPalette) private var palette
    private let title: String
    private let content: Content

    public init(_ title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: window.gap) {
                if !title.isEmpty { Text(title).bentoType(.pageTitle).accessibilityAddTraits(.isHeader) }
                content
            }
            .padding(.horizontal, window.margin)
            .padding(.vertical, BentoSpacing.inset)
            .frame(maxWidth: 760)
            .frame(maxWidth: .infinity)
        }
        .background(palette.canvas.color.ignoresSafeArea())
        .bentoType(.body)
    }
}

/// Lazy-scrolling Bento page designed for unbounded feeds, comments, chapters, and chat lists.
/// Uses `LazyVStack` to prevent eager row instantiation and supports pull-to-refresh natively.
public struct BentoListPage<Header: View, Content: View>: View {
    @Environment(\.bentoWindow) private var window
    @Environment(\.bentoPalette) private var palette
    private let title: String
    private let maxWidth: CGFloat
    private let spacing: CGFloat?
    private let onRefresh: (@Sendable () async -> Void)?
    private let header: Header
    private let content: Content

    public init(
        _ title: String,
        maxWidth: CGFloat = 760,
        spacing: CGFloat? = nil,
        onRefresh: (@Sendable () async -> Void)? = nil,
        @ViewBuilder header: () -> Header,
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.maxWidth = maxWidth
        self.spacing = spacing
        self.onRefresh = onRefresh
        self.header = header()
        self.content = content()
    }

    public var body: some View {
        let scroll = ScrollView {
            LazyVStack(alignment: .leading, spacing: spacing ?? window.gap) {
                if !title.isEmpty {
                    Text(title).bentoType(.pageTitle).accessibilityAddTraits(.isHeader)
                }
                header
                content
            }
            .padding(.horizontal, window.margin)
            .padding(.vertical, BentoSpacing.inset)
            .frame(maxWidth: maxWidth)
            .frame(maxWidth: .infinity)
        }
        .background(palette.canvas.color.ignoresSafeArea())
        .bentoType(.body)

        if let onRefresh {
            scroll.refreshable {
                await onRefresh()
            }
        } else {
            scroll
        }
    }
}

public extension BentoListPage where Header == EmptyView {
    init(
        _ title: String,
        maxWidth: CGFloat = 760,
        spacing: CGFloat? = nil,
        onRefresh: (@Sendable () async -> Void)? = nil,
        @ViewBuilder content: () -> Content
    ) {
        self.init(
            title,
            maxWidth: maxWidth,
            spacing: spacing,
            onRefresh: onRefresh,
            header: { EmptyView() },
            content: content
        )
    }
}

public struct BentoLink<Destination: View>: View {
    @Environment(\.bentoPalette) private var palette
    private let title: String
    private let subtitle: String
    private let symbol: String
    private let destination: () -> Destination

    public init(_ title: String, _ subtitle: String, symbol: String,
                @ViewBuilder destination: @escaping () -> Destination) {
        self.title = title
        self.subtitle = subtitle
        self.symbol = symbol
        self.destination = destination
    }

    public var body: some View {
        NavigationLink(destination: destination) {
            BentoCard {
                HStack(spacing: BentoSpacing.gap) {
                    Image(systemName: symbol).font(.title3)
                        .foregroundStyle(palette.accent.color)
                        .frame(width: 40, height: 40)
                        .background(
                            palette.accentSoft.color,
                            in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous)
                        )
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        Text(title).bentoType(.cardTitle)
                        Text(subtitle).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                }
            }
        }
        .buttonStyle(BentoCardButtonStyle())
    }
}
