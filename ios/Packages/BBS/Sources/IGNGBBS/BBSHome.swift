#if os(iOS)
import IGNGCore
import SwiftUI

public struct BBSHome: View {
    public init() {}

    public var body: some View {
        BBSSessionHost()
    }
}

private struct BBSSessionHost: View {
    @Environment(IgngSessionManager.self) private var session
    @State private var service: BBSService?

    var body: some View {
        Group {
            if let service {
                BBSTabShell(service: service)
                    .environment(service)
            } else {
                BentoLoadingView("正在准备 IGNG BBS…")
            }
        }
        .task {
            if service == nil {
                service = BBSService(session: session)
            }
        }
    }
}

private struct BBSTabShell: View {
    @Bindable var service: BBSService
    @Environment(IgngSessionManager.self) private var session

    var body: some View {
        BentoTabs(
            [
                .init("首页", "house"),
                .init("专栏", "newspaper"),
                .init("创作", "square.and.pencil"),
                .init("我的", "person")
            ],
            includesAccountTab: false
        ) { tab in
            switch tab {
            case 0:
                BBSFeedTab()
            case 1:
                BBSColumnsTab()
            case 2:
                BBSCreatorTab()
            default:
                BBSProfileTab()
            }
        }
        .bentoToast($service.toast)
        .task(id: session.isSignedIn) {
            await service.loadBootstrap(force: false)
        }
        .bentoForegroundPolling(interval: .seconds(60), enabled: session.isSignedIn) {
            await service.pollUnreadCount()
        }
    }
}
#endif
