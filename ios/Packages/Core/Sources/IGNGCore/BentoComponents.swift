import SwiftUI

public struct BentoCard<Content: View>: View {
    @Environment(\.bentoPalette) private var palette
    private let soft: Bool
    private let content: Content

    public init(soft: Bool = false, @ViewBuilder content: () -> Content) {
        self.soft = soft
        self.content = content()
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.card)
        VStack(alignment: .leading, spacing: BentoSpacing.small) { content }
            .padding(BentoSpacing.inset)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background((soft ? palette.tileSoft : palette.tile).color, in: shape)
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
    public init() {}

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label.bentoType(.bodyMedium)
            .frame(maxWidth: .infinity, minHeight: 44)
            .foregroundStyle(palette.onAccent.color)
            .background((configuration.isPressed ? palette.accentHover : palette.accent).color,
                        in: RoundedRectangle(cornerRadius: BentoRadius.control))
            .scaleEffect(configuration.isPressed && motion != .reduced ? 0.99 : 1)
            .animation(motion == .reduced ? nil : .timingCurve(BentoMotion.ease, duration: Double(motion.timing.micro) / 1000),
                       value: configuration.isPressed)
    }
}

public struct BentoPage<Content: View>: View {
    @Environment(\.bentoPalette) private var palette
    private let title: String
    private let content: Content

    public init(_ title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: BentoSpacing.gap) {
                Text(title).bentoType(.pageTitle).accessibilityAddTraits(.isHeader)
                content
            }
            .padding(BentoSpacing.inset)
            .frame(maxWidth: 840)
            .frame(maxWidth: .infinity)
        }
        .background(palette.canvas.color.ignoresSafeArea())
        .bentoType(.body)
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
                        .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner))
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        Text(title).bentoType(.cardTitle)
                        Text(subtitle).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                }
            }
        }
        .buttonStyle(.plain)
    }
}
