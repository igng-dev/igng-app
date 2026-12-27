#if os(iOS)
import Observation
import SwiftUI

/// Per-tab navigation coordinator supporting `NavigationPath` preservation,
/// tap-active-tab-to-pop-to-root, and lazy first-visit mounting.
@MainActor
@Observable
public final class BentoTabRouter {
    public private(set) var selection: Int = 0
    public var paths: [NavigationPath]
    public var visitedTabs: Set<Int> = [0]
    public var reselectCount: Int = 0

    public init(tabCount: Int) {
        self.paths = Array(repeating: NavigationPath(), count: max(1, tabCount))
    }

    public func ensureCapacity(_ count: Int) {
        guard count > paths.count else { return }
        paths.append(contentsOf: Array(repeating: NavigationPath(), count: count - paths.count))
    }

    public func select(_ index: Int) {
        guard paths.indices.contains(index) else { return }
        if selection == index {
            if !paths[index].isEmpty {
                paths[index] = NavigationPath()
            } else {
                reselectCount += 1
            }
        } else {
            selection = index
            visitedTabs.insert(index)
        }
    }

    public func popToRoot(_ index: Int? = nil) {
        let target = index ?? selection
        guard paths.indices.contains(target) else { return }
        paths[target] = NavigationPath()
    }
}

public struct BentoRoot<Content: View>: View {
    @State private var session: IgngSessionManager
    @State private var preferences = BentoPreferencesStore()
    @State private var toast: BentoToastMessage?
    private let content: Content

    public init(
        auth: OAuthConfiguration,
        endpoints: IgngEndpoints = .production,
        scopes: String? = nil,
        errorMessageMapper: IgngHttpClient.ErrorMessageMapper? = nil,
        @ViewBuilder content: () -> Content
    ) {
        _session = State(
            initialValue: IgngSessionManager(
                configuration: auth,
                endpoints: endpoints,
                scopes: scopes,
                errorMessageMapper: errorMessageMapper
            )
        )
        self.content = content()
    }

    public init(session: IgngSessionManager, @ViewBuilder content: () -> Content) {
        _session = State(initialValue: session)
        self.content = content()
    }

    public var body: some View {
        BentoTheme(preferences: preferences) {
            content
                .id(session.signedInUserID)
                .environment(session)
                .environment(\.bentoHttpClient, session.httpClient)
                .bentoToast($toast)
        }
        .onOpenURL { url in
            Task { await session.handleCallbackURL(url) }
        }
        .task {
            if session.isSignedIn {
                await session.refreshProfile()
            }
        }
        .onChange(of: session.expiration, initial: true) { _, event in
            toast = event.map { BentoToastMessage($0.message, kind: .warning) }
        }
    }
}

/// Shared "我的" account & preferences page backed by real `IgngSessionManager` OAuth 2.1 PKCE.
public struct BentoAccountPreferencesPage<ExtraContent: View>: View {
    @Environment(\.bentoPalette) private var palette
    private let extraContent: ExtraContent
    private let signInDescription: String
    private let openSettings: (() -> Void)?

    public init(
        signInDescription: String = "使用 IGNG 统一账号登录，同步个人资料、收藏与创作内容。",
        openSettings: (() -> Void)? = nil,
        @ViewBuilder extraContent: () -> ExtraContent
    ) {
        self.extraContent = extraContent()
        self.signInDescription = signInDescription
        self.openSettings = openSettings
    }

    public var body: some View {
        BentoPage("") {
            HStack {
                Text("我的").bentoType(.pageTitle).accessibilityAddTraits(.isHeader)
                Spacer()
                Group {
                    if let openSettings {
                        Button(action: openSettings) { settingsIcon }
                    } else {
                        NavigationLink { BentoAccountSettings() } label: { settingsIcon }
                    }
                }
                .buttonStyle(.plain)
                .accessibilityLabel("设置")
            }
            BentoSessionCard(signInDescription: signInDescription, compact: true)
            extraContent
        }
    }

    private var settingsIcon: some View {
        Image(systemName: "gearshape")
            .font(.system(size: 22))
            .foregroundStyle(palette.textPrimary.color)
            .frame(width: 44, height: 44)
            .contentShape(Rectangle())
    }
}

struct BentoAccountSettings: View {
    @Environment(IgngSessionManager.self) private var session

    var body: some View {
        BentoPage("") {
            BentoSessionCard()
            if session.isSignedIn {
                BentoProfileEditor()
                BentoLink("登录设备管理", "查看、重命名或下线设备", symbol: "iphone.gen3") {
                    BentoLoginDevicesView()
                }
            }
            BentoAppearanceCard()
        }
        .navigationTitle("设置")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
    }
}

public struct BentoAppearanceCard: View {
    @Environment(BentoPreferencesStore.self) private var preferences
    public init() {}

    public var body: some View {
        @Bindable var prefs = preferences
        BentoCard {
            Label("外观与交互", systemImage: "paintpalette").bentoType(.cardTitle)
            Picker("主题", selection: $prefs.appearance) {
                Text("跟随系统").tag(BentoAppearance.system)
                Text("浅色").tag(BentoAppearance.light)
                Text("深色").tag(BentoAppearance.dark)
            }
            .pickerStyle(.segmented)
            HStack {
                Text("动效")
                Spacer()
                Picker("动效", selection: $prefs.motion) {
                    Text("完整").tag(BentoMotion.full)
                    Text("舒缓").tag(BentoMotion.calm)
                    Text("减少").tag(BentoMotion.reduced)
                }
                .labelsHidden()
            }
            BentoDivider()
            Toggle("触感反馈", isOn: $prefs.haptics)
        }
    }
}

public struct BentoSessionCard: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette
    @State private var confirmSignOut = false
    private let signInDescription: String
    private let compact: Bool

    public init(signInDescription: String = "登录后可同步个人资料与设备。", compact: Bool = false) {
        self.signInDescription = signInDescription
        self.compact = compact
    }

    public var body: some View {
        BentoCard {
            if session.activeAccount == nil {
                Text("登录你的 IGNG 账户").bentoType(.pageTitle)
            } else if !compact {
                Label("IGNG 账户与多端切换", systemImage: "person.crop.circle").bentoType(.cardTitle)
            }

            if case .error(let message) = session.authState {
                BentoErrorBanner(message: message) {
                    session.setAuthStateIdle()
                }
            }

            if let account = session.activeAccount {
                HStack(spacing: BentoSpacing.gap) {
                    BentoAsyncImage(
                        url: session.httpClient.endpoints.resolveMediaURL(account.avatarURL),
                        fallbackSymbol: "person.fill"
                    )
                    .frame(width: 48, height: 48)
                    .clipShape(Circle())
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        Text(account.displayName).bentoType(.cardTitle)
                        Text("@\(account.username)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                    Spacer(minLength: 0)
                    if session.authStatus.requiresReauth {
                        Text("需重新登录")
                            .bentoType(.badge)
                            .foregroundStyle(palette.warning.color)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(palette.warningBg.color, in: Capsule())
                    }
                }

                if !compact && session.accounts.count > 1 {
                    BentoDivider()
                    Text("已保存账号").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(session.accounts) { item in
                        Button {
                            Task { await session.switchAccount(userID: item.userID) }
                        } label: {
                            HStack {
                                Text(item.displayName).bentoType(.bodyMedium)
                                Text("@\(item.username)").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                Spacer()
                                if item.userID == account.userID {
                                    Image(systemName: "checkmark.circle.fill").foregroundStyle(palette.accent.color)
                                }
                            }
                            .frame(minHeight: 40)
                        }
                        .buttonStyle(.plain)
                    }
                }

                if !compact || session.authStatus.requiresReauth {
                    BentoDivider()
                    HStack(spacing: BentoSpacing.small) {
                        if session.authStatus.requiresReauth {
                            Button("重新登录") {
                                Task { await session.signIn(forceSwitchAccount: false) }
                            }
                            .buttonStyle(BentoButtonStyle())
                        } else {
                            Button("切换账号") {
                                Task { await session.signIn(forceSwitchAccount: true) }
                            }
                            .buttonStyle(BentoSecondaryButtonStyle())
                        }
                        Button("退出登录") { confirmSignOut = true }
                        .confirmationDialog("退出当前账户？", isPresented: $confirmSignOut, titleVisibility: .visible) {
                            Button("退出登录", role: .destructive) {
                                Task { await session.signOut(removeFromVault: true) }
                            }
                            Button("取消", role: .cancel) {}
                        }
                        .buttonStyle(BentoSecondaryButtonStyle())
                    }
                }
            } else {
                Text(signInDescription)
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
                if case .busy(let status) = session.authState {
                    HStack(spacing: BentoSpacing.small) {
                        ProgressView()
                        Text(status).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                    .frame(maxWidth: .infinity, minHeight: 44)
                } else {
                    Button("登录 IGNG 账号") {
                        Task { await session.signIn() }
                    }
                    .buttonStyle(BentoButtonStyle())
                }
            }
        }
    }
}

public extension BentoAccountPreferencesPage where ExtraContent == EmptyView {
    init() {
        self.init(extraContent: { EmptyView() })
    }
}

public struct BentoTab: Sendable {
    public let title: String
    public let icon: String

    public init(_ title: String, _ icon: String) {
        self.title = title
        self.icon = icon
    }
}

/// Adaptive Bento tab container:
/// - Fixed dock, floating pill, rail or sidebar based on usable window width
/// - Per-tab `NavigationPath` preservation & tap-to-pop-root
/// - Lazy first-visit tab mounting + `\.bentoTabActive` lifecycle signal
/// - Coordinated smooth transitions obeying `BentoMotion`
public struct BentoTabs<Content: View>: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    @Environment(\.bentoHaptics) private var haptics
    @State private var pushedTabs: Set<Int> = []
    @State private var router: BentoTabRouter
    @Namespace private var indicator
    @ScaledMetric private var fontScale: CGFloat = 1
    @ScaledMetric(relativeTo: .caption2) private var labelSize = 10.5

    private let tabs: [BentoTab]
    private let includesAccountTab: Bool
    private let content: (Int) -> Content

    public init(
        _ tabs: [BentoTab],
        includesAccountTab: Bool = true,
        @ViewBuilder content: @escaping (Int) -> Content
    ) {
        let resolved = includesAccountTab ? tabs + [BentoTab("我的", "person")] : tabs
        self.tabs = resolved
        self.includesAccountTab = includesAccountTab
        self.content = content
        _router = State(initialValue: BentoTabRouter(tabCount: resolved.count))
    }

    public var body: some View {
        GeometryReader { proxy in
            let window = BentoWindow(width: proxy.size.width)
            let atRoot = router.paths[router.selection].isEmpty && !pushedTabs.contains(router.selection)
            HStack(spacing: 0) {
                if atRoot && window.navigationWidth > 0 {
                    sideNavigation(window)
                }
                tabStack
                    .safeAreaInset(edge: .bottom, spacing: 0) {
                        if atRoot && window.navigationWidth == 0 {
                            if window == .medium {
                                dock.frame(maxWidth: 480).clipShape(Capsule()).padding(.bottom, 3)
                            } else {
                                dock.padding(.top, 4)
                            }
                        }
                    }
            }
            .environment(\.bentoWindow, window)
            .environment(\.bentoListWidth, window.listWidth(in: proxy.size, fontScale: fontScale))
        }
        .environment(router)
        .sensoryFeedback(.selection, trigger: router.selection) { _, _ in haptics }
    }

    private var tabStack: some View {
        ZStack {
            ForEach(tabs.indices, id: \.self) { index in
                if router.visitedTabs.contains(index) {
                    let isActive = index == router.selection
                    NavigationStack(path: pathBinding(for: index)) {
                        Group {
                            if includesAccountTab && index == tabs.count - 1 {
                                BentoAccountPreferencesPage()
                            } else {
                                content(index)
                            }
                        }
                        .toolbar(.hidden, for: .navigationBar)
                        // Direct NavigationLinks do not update NavigationPath.
                        .onAppear { pushedTabs.remove(index) }
                        .onDisappear { pushedTabs.insert(index) }
                    }
                    .environment(\.bentoTabActive, isActive)
                    .opacity(isActive ? 1 : 0)
                    .allowsHitTesting(isActive)
                    .accessibilityHidden(!isActive)
                    .zIndex(isActive ? 1 : 0)
                }
            }
        }
        .animation(motion.microAnimation, value: router.selection)
    }

    private func pathBinding(for index: Int) -> Binding<NavigationPath> {
        Binding(
            get: {
                router.paths[index]
            },
            set: { newValue in
                router.paths[index] = newValue
            }
        )
    }

    private var dock: some View {
        HStack(spacing: 0) {
            ForEach(tabs.indices, id: \.self) { index in
                let selected = index == router.selection
                let tab = tabs[index]
                Button {
                    router.select(index)
                } label: {
                    VStack(spacing: 2) {
                        Image(systemName: tab.icon)
                            .symbolVariant(selected ? .fill : .none)
                            .font(.system(size: 21))
                            .frame(width: 50, height: 28)
                            .background {
                                if selected {
                                    Capsule()
                                        .fill(palette.accentSoft.color)
                                        .matchedGeometryEffect(id: "pill", in: indicator)
                                }
                            }
                        Text(tab.title)
                            .font(.system(size: labelSize, weight: selected ? .semibold : .medium))
                            .lineLimit(1)
                    }
                    .padding(.top, 6)
                    .frame(maxWidth: .infinity, minHeight: 58, alignment: .top)
                    .contentShape(Rectangle())
                }
                .keyboardShortcut(KeyEquivalent(Character(String((index + 1) % 10))), modifiers: .command)
                .foregroundStyle((selected ? palette.accent : palette.textMuted).color)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .padding(.horizontal, 8)
        .animation(motion.dock, value: router.selection)
        .background(palette.glassBar.color)
        .overlay(alignment: .top) { BentoDivider() }
    }

    private func sideNavigation(_ window: BentoWindow) -> some View {
        let sidebar = window == .large
        let layout = sidebar ? AnyLayout(HStackLayout(spacing: 16)) : AnyLayout(VStackLayout(spacing: 4))
        return ScrollView {
            VStack(spacing: BentoSpacing.small) {
                ForEach(tabs.indices, id: \.self) { index in
                    let selected = index == router.selection
                    let tab = tabs[index]
                    Button {
                        router.select(index)
                    } label: {
                        layout {
                            Image(systemName: tab.icon)
                                .symbolVariant(selected ? .fill : .none)
                                .font(.system(size: 21))
                                .frame(width: 24, height: 24)
                            Text(tab.title)
                                .bentoType(sidebar ? .body : .caption)
                                .multilineTextAlignment(.center)
                        }
                        .padding(.horizontal, sidebar ? 16 : 0)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity, minHeight: 48, alignment: sidebar ? .leading : .center)
                        .background {
                            if selected {
                                RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                                    .fill(palette.accentSoft.color)
                                    .matchedGeometryEffect(id: "sideSelection", in: indicator)
                            }
                        }
                        .contentShape(Rectangle())
                    }
                    .keyboardShortcut(KeyEquivalent(Character(String((index + 1) % 10))), modifiers: .command)
                    .foregroundStyle((selected ? palette.accent : palette.textSecondary).color)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            .padding(.vertical, 16)
            .padding(.horizontal, sidebar ? 12 : 6)
        }
        .frame(width: window.navigationWidth)
        .animation(motion.dock, value: router.selection)
        .background(palette.glassBar.color)
        .overlay(alignment: .trailing) {
            palette.line.color.frame(width: BentoStroke.hairline)
        }
    }
}
#endif
