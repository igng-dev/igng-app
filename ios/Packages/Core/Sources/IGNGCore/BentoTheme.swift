import SwiftUI

public struct ARGB: Equatable, Sendable {
    public let value: UInt32
    public init(_ value: UInt32) { self.value = value }
    public var color: Color {
        func channel(_ shift: Int) -> Double { Double((value >> shift) & 255) / 255 }
        return Color(.sRGB, red: channel(16), green: channel(8), blue: channel(0), opacity: channel(24))
    }
}

public enum BentoAppearance: String, CaseIterable, Sendable {
    case system, light, dark

    public var scheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    public func palette(system: ColorScheme) -> BentoPalette {
        (scheme ?? system) == .dark ? .dark : .light
    }
}

extension BentoPalette {
    public enum Tone { case standard, warmPaper, inkDark }

    public func reader(_ tone: Tone) -> Self {
        switch tone {
        case .standard: return self
        case .inkDark: return .dark
        case .warmPaper:
            var paper = self
            paper.canvas = warmPaperCanvas
            paper.textPrimary = warmPaperText
            paper.textSecondary = warmPaperSecondary
            paper.tile = ARGB(isDark ? 0xFF211C16 : 0xFFFFFDF8)
            paper.tileSoft = ARGB(isDark ? 0xFF28221A : 0xFFF5EFE3)
            paper.codeBackground = ARGB(isDark ? 0xFF1A1611 : 0xFFF0E8DA)
            return paper
        }
    }
}

public enum BentoSpacing {
    // Recurring increments in IgngComponents.kt, expressed in points.
    public static let tight: CGFloat = 4
    public static let small: CGFloat = 8
    public static let gap: CGFloat = 12
    public static let inset: CGFloat = 16
    public static let section: CGFloat = 24
}

public struct BentoType: Sendable {
    public let size, height: CGFloat
    public let weight: Font.Weight
    public let tracking: CGFloat
    public let tabular, mono: Bool
}

private struct Typography: ViewModifier {
    let style: BentoType
    @ScaledMetric private var scale: CGFloat = 1

    func body(content: Content) -> some View {
        let font = Font.system(size: style.size * scale, weight: style.weight,
                               design: style.mono ? .monospaced : .default)
        content.font(style.tabular ? font.monospacedDigit() : font)
            .tracking(style.tracking * scale)
            .lineSpacing(max(0, style.height - style.size * 1.2) * scale)
    }
}

public extension View {
    func bentoType(_ style: BentoType) -> some View { modifier(Typography(style: style)) }
}

public enum BentoMotion: String, CaseIterable, Sendable {
    case full, calm, reduced

    public struct Timing: Equatable, Sendable {
        public let micro, normal, macro, ambient: Int
    }

    public var timing: Timing {
        switch self {
        case .full: Self.fullTiming
        case .calm: Self.calmTiming
        case .reduced: Timing(micro: 0, normal: 0, macro: 0, ambient: 0)
        }
    }

    public func resolved(reduceMotion: Bool) -> Self { reduceMotion ? .reduced : self }

    public func staggerMilliseconds(index: Int) -> Int {
        self == .reduced ? 0 : min(5, max(0, index)) * 32
    }

    public var dock: Animation? {
        switch self {
        case .reduced: nil
        case .calm: .timingCurve(Self.ease, duration: 0.21)
        case .full: .interpolatingSpring(mass: 1, stiffness: 460, damping: 2 * sqrt(460))
        }
    }
}

public extension EnvironmentValues {
    @Entry var bentoPalette: BentoPalette = .light
    @Entry var bentoMotion: BentoMotion = .full
    @Entry var bentoHaptics = true
}

public struct BentoTheme<Content: View>: View {
    @Environment(\.colorScheme) private var system
    @Environment(\.accessibilityReduceMotion) private var reduced
    @AppStorage("appearance") private var appearance = BentoAppearance.system
    @AppStorage("motion") private var motion = BentoMotion.full
    @AppStorage("haptics") private var haptics = true
    private let content: Content

    public init(@ViewBuilder content: () -> Content) { self.content = content() }

    public var body: some View {
        let palette = appearance.palette(system: system)
        content.environment(\.bentoPalette, palette)
            .environment(\.bentoMotion, motion.resolved(reduceMotion: reduced))
            .environment(\.bentoHaptics, haptics)
            .foregroundStyle(palette.textPrimary.color)
            .tint(palette.accent.color)
            .preferredColorScheme(appearance.scheme)
    }
}
