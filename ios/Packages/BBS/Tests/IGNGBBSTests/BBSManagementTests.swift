#if os(iOS)
import IGNGCore
import SwiftUI
import Testing
import UIKit
@testable import IGNGBBS

@MainActor @Test func bbsManagementPagesRenderWithoutPermissions() {
    let session = IgngSessionManager(
        configuration: .init(clientID: "igng_bbs_ios", scheme: "net.igng.bbs"),
        sessionStore: KeychainSessionStore(backing: InMemorySessionBacking())
    )
    let service = BBSService(session: session)
    for page in [AnyView(BBSProfileTab()), AnyView(BBSAdminConsoleView())] {
        let host = UIHostingController(rootView: BentoRoot(session: session) {
            page.environment(service).environment(BentoTabRouter(tabCount: 4))
        })
        for width: CGFloat in [390, 768, 1024, 1280] {
            let size = host.sizeThatFits(in: CGSize(width: width, height: 844))
            #expect(size.width > 0 && size.height > 0)
        }
    }
}
#endif
