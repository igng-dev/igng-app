#if os(iOS)
import SwiftUI

@MainActor @Observable
private final class CallbackDemo {
    let configuration: OAuthConfiguration
    private(set) var pending: OAuthRequest?
    private(set) var message = "仅在本机验证回调，未连接账号服务。"

    init(_ configuration: OAuthConfiguration) { self.configuration = configuration }

    func begin() {
        pending = OAuthRequest(configuration: configuration)
        message = "等待模拟授权"
    }

    func receive(_ url: URL) {
        guard let result = pending?.consume(url) else {
            message = "回调无效或已过期"
            return
        }
        pending = nil
        switch result {
        case .authorized: message = "模拟回调验证通过，未登录真实账号。"
        case .denied: message = "授权已拒绝"
        }
    }

    func simulate() {
        guard let pending,
              let url = URL(string: configuration.redirectURI + "?state=\(pending.state)&code=demo") else { return }
        receive(url)
    }

    func cancel() {
        pending?.cancel()
        pending = nil
        message = "已取消"
    }
}

public struct BentoRoot<Content: View>: View {
    @State private var demo: CallbackDemo
    private let content: Content

    public init(auth: OAuthConfiguration, @ViewBuilder content: () -> Content) {
        _demo = State(initialValue: CallbackDemo(auth))
        self.content = content()
    }

    public var body: some View {
        BentoTheme { content.environment(demo) }
            .onOpenURL { demo.receive($0) }
    }
}

private struct Preferences: View {
    @Environment(CallbackDemo.self) private var demo
    @Environment(\.bentoPalette) private var palette
    @AppStorage("appearance") private var appearance = BentoAppearance.system
    @AppStorage("motion") private var motion = BentoMotion.full
    @AppStorage("haptics") private var haptics = true

    var body: some View {
        BentoPage("我的") {
            BentoCard {
                Label("外观与交互", systemImage: "paintpalette").bentoType(.cardTitle)
                Picker("主题", selection: $appearance) {
                    Text("跟随系统").tag(BentoAppearance.system)
                    Text("浅色").tag(BentoAppearance.light)
                    Text("深色").tag(BentoAppearance.dark)
                }
                .pickerStyle(.segmented)
                HStack {
                    Text("动效")
                    Spacer()
                    Picker("动效", selection: $motion) {
                        Text("完整").tag(BentoMotion.full)
                        Text("舒缓").tag(BentoMotion.calm)
                        Text("减少").tag(BentoMotion.reduced)
                    }.labelsHidden()
                }
                BentoDivider()
                Toggle("触感反馈", isOn: $haptics)
            }
            BentoCard {
                Label("模拟登录", systemImage: "person.crop.circle").bentoType(.cardTitle)
                Text(demo.message).foregroundStyle(palette.textSecondary.color)
                if demo.pending != nil {
                    Button("模拟返回", action: demo.simulate).buttonStyle(BentoButtonStyle())
                    Button("取消", action: demo.cancel).frame(minHeight: 44)
                } else {
                    Button("开始验证", action: demo.begin).buttonStyle(BentoButtonStyle())
                }
            }
        }
    }
}

public struct BentoTab {
    let title: String
    let icon: String
    public init(_ title: String, _ icon: String) {
        self.title = title
        self.icon = icon
    }
}

public struct BentoTabs<Content: View>: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    @Environment(\.bentoHaptics) private var haptics
    @State private var selection = 0
    @Namespace private var indicator
    @ScaledMetric(relativeTo: .caption2) private var labelSize = 10.5
    private let tabs: [BentoTab]
    private let content: (Int) -> Content

    public init(_ tabs: [BentoTab], @ViewBuilder content: @escaping (Int) -> Content) {
        self.tabs = tabs + [BentoTab("我的", "person")]
        self.content = content
    }

    public var body: some View {
        ZStack {
            ForEach(tabs.indices, id: \.self) { index in
                NavigationStack {
                    Group {
                        if index == tabs.count - 1 { Preferences() }
                        else { content(index) }
                    }
                    .toolbar(.hidden, for: .navigationBar)
                }
                .opacity(index == selection ? 1 : 0)
                .allowsHitTesting(index == selection)
                .accessibilityHidden(index != selection)
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 4) { dock }
        .sensoryFeedback(.selection, trigger: selection) { _, _ in haptics }
    }

    private var dock: some View {
        HStack(spacing: 0) {
            ForEach(tabs.indices, id: \.self) { index in
                let selected = index == selection
                let tab = tabs[index]
                Button {
                    selection = index
                } label: {
                    VStack(spacing: 2) {
                        Image(systemName: tab.icon)
                            .symbolVariant(selected ? .fill : .none)
                            .font(.system(size: 21))
                            .frame(width: 50, height: 28)
                            .background {
                                if selected {
                                    Capsule().fill(palette.accentSoft.color)
                                        .matchedGeometryEffect(id: "pill", in: indicator)
                                }
                            }
                        Text(tab.title).font(.system(size: labelSize, weight: .medium))
                    }
                    .frame(maxWidth: .infinity, minHeight: 58)
                    .contentShape(Rectangle())
                }
                .foregroundStyle((selected ? palette.accent : palette.textSecondary).color)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .animation(motion.dock, value: selection)
        .background(palette.glassBar.color)
        .overlay(alignment: .top) { BentoDivider() }
    }
}
#endif
