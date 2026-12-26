#if os(iOS)
import IGNGCore
import SwiftUI
import UIKit

// MARK: - Badges & Copy Pill

public struct McBadge: View {
    public enum Tone { case neutral, accent, success, warning, danger }
    @Environment(\.bentoPalette) private var palette
    private let text: String
    private let tone: Tone
    private let customColor: Color?

    public init(_ text: String, tone: Tone = .neutral, customColor: Color? = nil) {
        self.text = text
        self.tone = tone
        self.customColor = customColor
    }

    public var body: some View {
        let fg: Color = customColor ?? {
            switch tone {
            case .neutral: palette.textSecondary.color
            case .accent: palette.accent.color
            case .success: palette.success.color
            case .warning: palette.warning.color
            case .danger: palette.danger.color
            }
        }()
        let bg: Color = customColor?.opacity(0.14) ?? {
            switch tone {
            case .neutral: palette.tileSoft.color
            case .accent: palette.accentSoft.color
            case .success: palette.successBg.color
            case .warning: palette.warningBg.color
            case .danger: palette.dangerBg.color
            }
        }()
        Text(text)
            .bentoType(.badge)
            .foregroundStyle(fg)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(bg, in: RoundedRectangle(cornerRadius: BentoRadius.badge, style: .continuous))
    }
}

public struct McCopyPill: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHaptics) private var haptics
    @State private var copied = false
    private let value: String
    private let label: String

    public init(value: String, label: String? = nil) {
        self.value = value
        self.label = label ?? value
    }

    public var body: some View {
        Button {
            UIPasteboard.general.string = value
            copied = true
            Task {
                try? await Task.sleep(for: .seconds(1.5))
                copied = false
            }
        } label: {
            let shape = RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
            HStack(spacing: BentoSpacing.small) {
                Image(systemName: copied ? "checkmark" : "doc.on.doc")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(copied ? palette.success.color : palette.accent.color)
                Text(copied ? "已复制：\(value)" : label)
                    .bentoType(.mono)
                    .foregroundStyle(palette.textPrimary.color)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, BentoSpacing.gap)
            .padding(.vertical, 10)
            .background(palette.tileSoft.color, in: shape)
            .overlay(shape.strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
        }
        .buttonStyle(.plain)
        .sensoryFeedback(.success, trigger: copied) { _, isNow in haptics && isNow }
    }
}

// MARK: - Subpage Header & Lazy Scroll Scaffold

public struct McSubpageScaffold<Header: View, Trailing: View, Content: View>: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.bentoPalette) private var palette

    private let title: String
    private let subtitle: String?
    private let onRefresh: (@Sendable () async -> Void)?
    private let trailing: Trailing
    private let header: Header
    private let content: Content

    public init(
        title: String,
        subtitle: String? = nil,
        onRefresh: (@Sendable () async -> Void)? = nil,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() },
        @ViewBuilder header: () -> Header = { EmptyView() },
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.subtitle = subtitle
        self.onRefresh = onRefresh
        self.trailing = trailing()
        self.header = header()
        self.content = content()
    }

    public var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: BentoSpacing.gap) {
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(palette.textPrimary.color)
                        .frame(width: 36, height: 36)
                        .background(palette.tile.color, in: Circle())
                        .overlay(Circle().strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
                }
                .accessibilityLabel("返回")

                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .bentoType(.subpageTitle)
                        .lineLimit(1)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                trailing
            }
            .padding(.horizontal, BentoSpacing.inset)
            .padding(.vertical, BentoSpacing.small)
            .background(palette.canvas.color)

            header

            let scroll = ScrollView {
                LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    content
                }
                .padding(BentoSpacing.inset)
                .frame(maxWidth: 840)
                .frame(maxWidth: .infinity)
            }
            .background(palette.canvas.color)

            if let onRefresh {
                scroll.refreshable {
                    await onRefresh()
                }
            } else {
                scroll
            }
        }
        .background(palette.canvas.color.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }
}

// MARK: - Interactive Status Chart (Index-Guarded Drag + Dynamic Domain)

public struct McChartSample: Equatable, Identifiable, Sendable {
    public let id: Int
    public let label: String
    public let value: Double
    public let detail: String

    public init(id: Int, label: String, value: Double, detail: String = "") {
        self.id = id
        self.label = label
        self.value = value
        self.detail = detail
    }
}

public struct McInteractiveChartCard: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHaptics) private var haptics
    @State private var selectedIndex: Int?

    private let title: String
    private let samples: [McChartSample]
    private let lineColor: Color
    private let referenceValue: Double?
    private let referenceLabel: String?
    private let fixedMinY: Double?
    private let fixedMaxY: Double?
    private let valueFormatter: (Double) -> String
    private let isLoading: Bool

    public init(
        title: String,
        samples: [McChartSample],
        lineColor: Color? = nil,
        referenceValue: Double? = nil,
        referenceLabel: String? = nil,
        fixedMinY: Double? = nil,
        fixedMaxY: Double? = nil,
        isLoading: Bool = false,
        valueFormatter: @escaping (Double) -> String
    ) {
        self.title = title
        self.samples = samples
        self.lineColor = lineColor ?? Color.accentColor
        self.referenceValue = referenceValue
        self.referenceLabel = referenceLabel
        self.fixedMinY = fixedMinY
        self.fixedMaxY = fixedMaxY
        self.isLoading = isLoading
        self.valueFormatter = valueFormatter
    }

    public var body: some View {
        let domain = McChartMath.computeDomain(
            values: samples.map(\.value),
            referenceValue: referenceValue,
            fixedMin: fixedMinY,
            fixedMax: fixedMaxY
        )
        let activeIdx = (selectedIndex ?? (samples.count - 1)).clamped(to: 0...max(0, samples.count - 1))
        let activeSample = samples.indices.contains(activeIdx) ? samples[activeIdx] : nil

        BentoCard {
            HStack(alignment: .firstTextBaseline) {
                Text(title).bentoType(.cardTitle)
                Spacer(minLength: 0)
                if let referenceLabel, !referenceLabel.isEmpty {
                    Text(referenceLabel)
                        .bentoType(.badge)
                        .foregroundStyle(palette.textMuted.color)
                }
            }

            if let activeSample {
                HStack(alignment: .firstTextBaseline, spacing: BentoSpacing.small) {
                    Text(valueFormatter(activeSample.value))
                        .bentoType(.metricMedium)
                        .foregroundStyle(palette.textPrimary.color)
                    Text(activeSample.label)
                        .bentoType(.meta)
                        .foregroundStyle(palette.textSecondary.color)
                    if !activeSample.detail.isEmpty {
                        Text(activeSample.detail)
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                    }
                }
            } else {
                Text(isLoading ? "加载数据中…" : "暂无趋势数据")
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
            }

            Group {
                if isLoading && samples.isEmpty {
                    BentoSkeletonBlock(height: 132, cornerRadius: BentoRadius.inner)
                } else if samples.isEmpty {
                    RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous)
                        .fill(palette.tileSoft.color)
                        .overlay(
                            Text("该时间段内暂无采样点")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textMuted.color)
                        )
                } else {
                    GeometryReader { proxy in
                        let width = proxy.size.width
                        let height = proxy.size.height
                        let step = samples.count > 1 ? width / CGFloat(samples.count - 1) : width

                        Canvas { context, size in
                            if let ref = referenceValue {
                                let refY = domain.normalizedY(for: ref) * size.height
                                var refPath = Path()
                                refPath.move(to: CGPoint(x: 0, y: refY))
                                refPath.addLine(to: CGPoint(x: size.width, y: refY))
                                context.stroke(
                                    refPath,
                                    with: .color(palette.lineStrong.color),
                                    style: StrokeStyle(lineWidth: 1, dash: [4, 4])
                                )
                            }

                            var line = Path()
                            for (index, item) in samples.enumerated() {
                                let x = samples.count == 1 ? size.width / 2 : CGFloat(index) * step
                                let y = domain.normalizedY(for: item.value) * size.height
                                let point = CGPoint(x: x, y: y)
                                if index == 0 { line.move(to: point) } else { line.addLine(to: point) }
                            }
                            context.stroke(
                                line,
                                with: .color(lineColor),
                                style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)
                            )

                            let selX = samples.count == 1 ? size.width / 2 : CGFloat(activeIdx) * step
                            let selY = domain.normalizedY(for: samples[activeIdx].value) * size.height
                            var guide = Path()
                            guide.move(to: CGPoint(x: selX, y: 0))
                            guide.addLine(to: CGPoint(x: selX, y: size.height))
                            context.stroke(guide, with: .color(palette.lineStrong.color), lineWidth: 1)

                            context.fill(
                                Path(ellipseIn: CGRect(x: selX - 4.5, y: selY - 4.5, width: 9, height: 9)),
                                with: .color(lineColor)
                            )
                        }
                        .contentShape(Rectangle())
                        .gesture(
                            DragGesture(minimumDistance: 0)
                                .onChanged { value in
                                    guard let next = McChartMath.selectedIndex(
                                        locationX: value.location.x,
                                        width: width,
                                        count: samples.count
                                    ), next != selectedIndex else { return }
                                    selectedIndex = next
                                }
                        )
                    }
                    .accessibilityElement()
                    .accessibilityLabel(title)
                    .accessibilityValue(activeSample.map { "\($0.label)，\(valueFormatter($0.value))" } ?? "无数据")
                    .accessibilityAdjustableAction { direction in
                        guard !samples.isEmpty else { return }
                        let current = selectedIndex ?? (samples.count - 1)
                        let next = (current + (direction == .increment ? 1 : -1)).clamped(to: 0...(samples.count - 1))
                        if next != selectedIndex { selectedIndex = next }
                    }
                }
            }
            .frame(height: 132)
            .sensoryFeedback(.selection, trigger: selectedIndex) { _, newValue in
                haptics && newValue != nil
            }
        }
    }
}

private extension Comparable {
    func clamped(to limits: ClosedRange<Self>) -> Self {
        min(limits.upperBound, max(limits.lowerBound, self))
    }
}

// MARK: - Inline Search Field

public struct McSearchField: View {
    @Environment(\.bentoPalette) private var palette
    @Binding private var text: String
    private let placeholder: String
    private let onSubmit: () -> Void

    public init(_ text: Binding<String>, placeholder: String = "搜索…", onSubmit: @escaping () -> Void = {}) {
        self._text = text
        self.placeholder = placeholder
        self.onSubmit = onSubmit
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
        HStack(spacing: BentoSpacing.small) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(palette.textMuted.color)
            TextField(placeholder, text: $text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .onSubmit(onSubmit)
            if !text.isEmpty {
                Button {
                    text = ""
                    onSubmit()
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(palette.textMuted.color)
                }
                .accessibilityLabel("清空搜索")
            }
        }
        .padding(.horizontal, BentoSpacing.gap)
        .frame(height: 42)
        .background(palette.tile.color, in: shape)
        .overlay(shape.strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
    }
}

// MARK: - Navigation Helper

public struct McRouteLink<Content: View>: View {
    private let route: McRoute
    private let content: Content

    public init(route: McRoute, @ViewBuilder content: () -> Content) {
        self.route = route
        self.content = content()
    }

    public var body: some View {
        NavigationLink(value: route) {
            content
        }
        .buttonStyle(BentoCardButtonStyle())
    }
}
#endif
