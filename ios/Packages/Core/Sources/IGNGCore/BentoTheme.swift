import Observation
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

// Width thresholds and spacing mirror IgngAdaptiveScaffold, including Split View.
enum BentoWindow: Equatable, Sendable {
    case compact, medium, expanded, large

    init(width: CGFloat) {
        switch width {
        case 1200...: self = .large
        case 840...: self = .expanded
        case 600...: self = .medium
        default: self = .compact
        }
    }

    var margin: CGFloat {
        switch self {
        case .compact: 16
        case .medium, .expanded: 24
        case .large: 32
        }
    }

    var gap: CGFloat {
        switch self {
        case .compact: 12
        case .medium: 16
        case .expanded: 20
        case .large: 24
        }
    }

    func listWidth(in size: CGSize, fontScale: CGFloat) -> CGFloat? {
        let available = size.width - navigationWidth - 2 * margin
        guard size.height >= 480, available >= 300 + gap + 440, fontScale < 2 else { return nil }
        return max(300, min(400, available * 0.34, available - gap - 440))
    }

    var navigationWidth: CGFloat {
        switch self {
        case .compact, .medium: 0
        case .expanded: 80
        case .large: 240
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

    public var microAnimation: Animation? {
        self == .reduced ? nil : .timingCurve(Self.ease, duration: Double(timing.micro) / 1000)
    }

    public var normalAnimation: Animation? {
        self == .reduced ? nil : .timingCurve(Self.ease, duration: Double(timing.normal) / 1000)
    }
}

/// Consolidated appearance, motion, and haptics preferences store backed by `UserDefaults`,
/// eliminating duplicate `@AppStorage` observers across the view tree.
@MainActor
@Observable
public final class BentoPreferencesStore {
    private let defaults: UserDefaults
    private let appearanceKey = "appearance"
    private let motionKey = "motion"
    private let hapticsKey = "haptics"

    public var appearance: BentoAppearance {
        didSet { defaults.set(appearance.rawValue, forKey: appearanceKey) }
    }

    public var motion: BentoMotion {
        didSet { defaults.set(motion.rawValue, forKey: motionKey) }
    }

    public var haptics: Bool {
        didSet { defaults.set(haptics, forKey: hapticsKey) }
    }

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let rawAppearance = defaults.string(forKey: appearanceKey)
        self.appearance = rawAppearance.flatMap(BentoAppearance.init(rawValue:)) ?? .system
        let rawMotion = defaults.string(forKey: motionKey)
        self.motion = rawMotion.flatMap(BentoMotion.init(rawValue:)) ?? .full
        if defaults.object(forKey: hapticsKey) == nil {
            self.haptics = true
        } else {
            self.haptics = defaults.bool(forKey: hapticsKey)
        }
    }
}

public extension EnvironmentValues {
    @Entry internal var bentoWindow: BentoWindow = .compact
    @Entry var bentoListWidth: CGFloat? = nil
    @Entry var bentoPalette: BentoPalette = .light
    @Entry var bentoMotion: BentoMotion = .full
    @Entry var bentoHaptics = true
    @Entry var bentoTabActive = true
    @Entry var bentoHttpClient: IgngHttpClient? = nil
}

public struct BentoTheme<Content: View>: View {
    @Environment(\.colorScheme) private var system
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var ownedPreferences = BentoPreferencesStore()
    private let externalPreferences: BentoPreferencesStore?
    private let content: Content

    public init(preferences: BentoPreferencesStore? = nil, @ViewBuilder content: () -> Content) {
        self.externalPreferences = preferences
        self.content = content()
    }

    public var body: some View {
        let preferences = externalPreferences ?? ownedPreferences
        let palette = preferences.appearance.palette(system: system)
        content
            .environment(\.bentoPalette, palette)
            .environment(\.bentoMotion, preferences.motion.resolved(reduceMotion: reduced))
            .environment(\.bentoHaptics, preferences.haptics)
            .environment(preferences)
            .foregroundStyle(palette.textPrimary.color)
            .tint(palette.accent.color)
            .preferredColorScheme(preferences.appearance.scheme)
    }
}
