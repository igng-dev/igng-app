import Foundation
import IGNGCore
import SwiftUI

// MARK: - Deep Link Resolver (Matches Android AppRoutes.kt)

public enum InkDeepLinkResolver {
    #if os(iOS)
    public static func resolve(_ url: URL) -> (tabIndex: Int?, route: InkRoute?) {
        let scheme = url.scheme?.lowercased() ?? ""
        let host = url.host?.lowercased() ?? ""
        let segments = url.pathComponents.filter { $0 != "/" }

        // OAuth callbacks are handled by BentoRoot / IgngSessionManager
        if host == "auth" || url.path.lowercased().contains("/auth/callback") {
            return (nil, nil)
        }

        // Custom shortcuts: igngink://open/<target> or net.igng.ink://open/<target>
        if (scheme == "igngink" || scheme == "net.igng.ink") && host == "open" {
            switch segments.first?.lowercased() {
            case "search": return (nil, .search())
            case "novels": return (1, nil)
            case "manga", "comics": return (2, nil)
            case "creator": return (3, .creator)
            case "profile": return (3, nil)
            case "library", "shelf": return (0, nil)
            case "history": return (nil, .history)
            case "downloads", "offline": return (nil, .downloads)
            case "stats": return (nil, .stats)
            case "appeals": return (nil, .appeals)
            case "settings": return (nil, .appSettings)
            default: return (0, nil)
            }
        }

        // Universal Links: https://ink.igngbbs.net/...
        if (scheme == "https" || scheme == "http") && host == "ink.igngbbs.net" {
            guard let first = segments.first?.lowercased() else { return (0, nil) }
            let queryItems = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
            let tagParam = queryItems.first(where: { $0.name == "tag" })?.value?.nilIfBlank

            switch first {
            case "library":
                return (0, nil)
            case "novels":
                if let tagParam { return (1, .exploreTag(workType: "MANUSCRIPT", tag: tagParam)) }
                return (1, nil)
            case "manga", "comics":
                if let tagParam { return (2, .exploreTag(workType: "GALLERY", tag: tagParam)) }
                return (2, nil)
            case "appeals":
                return (nil, .appeals)
            case "authors":
                if segments.count > 1, let authorID = Int(segments[1]) {
                    return (nil, .author(authorID))
                }
            case "works":
                guard segments.count > 1, let workID = Int(segments[1]) else { return (nil, nil) }
                let sub = segments.count > 2 ? segments[2].lowercased() : ""
                switch sub {
                case "read":
                    let targetNode = segments.count > 3 ? segments[3].nilIfBlank : nil
                    return (nil, .reader(workID: workID, nodeID: targetNode, explicitNode: targetNode != nil))
                case "essays":
                    if segments.count > 3, let essayID = Int(segments[3]) {
                        return (nil, .essayDetail(workID: workID, essayID: essayID))
                    }
                    return (nil, .essays(workID))
                case "backstage":
                    return (nil, .backstage(workID))
                default:
                    return (nil, .workDetail(workID))
                }
            default:
                break
            }
        }
        return (nil, nil)
    }
    #endif
}

// MARK: - IGNG Ink Public Root View

#if os(iOS)
public struct InkHome: View {
    @Environment(IgngSessionManager.self) private var session

    public init() {}

    public var body: some View {
        InkSessionHost(session: session)
            .id(session.isSignedIn ? session.activeAccount?.userID : nil)
            .id(session.sessionGeneration)
    }
}

private struct InkSessionHost: View {
    @Environment(\.scenePhase) private var scenePhase
    let session: IgngSessionManager

    @State private var appContext: InkAppContext
    @State private var navCoordinator = InkNavigationCoordinator()

    init(session: IgngSessionManager) {
        self.session = session
        _appContext = State(initialValue: InkAppContext(session: session))
    }

    var body: some View {
        InkTabShell(context: appContext, nav: navCoordinator)
            .bentoToast(
                Binding(
                    get: { navCoordinator.toast },
                    set: { navCoordinator.toast = $0 }
                )
            )
            .fullScreenCover(item: $navCoordinator.activeReader) { presentation in
                InkReaderModalHost(
                    context: appContext,
                    nav: navCoordinator,
                    presentation: presentation,
                    onDismiss: { navCoordinator.activeReader = nil }
                )
            }
            .environment(appContext)
            .task { await appContext.start() }
            .task(id: scenePhase) {
                switch scenePhase {
                case .active: await appContext.uploadQueue?.activate()
                case .background: appContext.uploadQueue?.suspend()
                default: break
                }
            }
            .onDisappear { appContext.uploadQueue?.suspend() }
    }
}

private struct InkTabShell: View {
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    private let tabs: [BentoTab] = [
        BentoTab("书架", "books.vertical"),
        BentoTab("小说", "book.pages"),
        BentoTab("漫画", "photo.on.rectangle.angled"),
        BentoTab("我的", "person")
    ]

    var body: some View {
        BentoTabs(tabs, includesAccountTab: false) { index in
            InkTabRootView(index: index, context: context, nav: nav)
                .navigationDestination(for: InkRoute.self) { route in
                    InkRouteDestinationView(context: context, nav: nav, route: route)
                }
        }
    }
}

private struct InkTabRootView: View {
    @Environment(BentoTabRouter.self) private var router
    let index: Int
    let context: InkAppContext
    let nav: InkNavigationCoordinator

    var body: some View {
        Group {
            switch index {
            case 0:
                InkShelfTabView(context: context, nav: nav)
            case 1:
                InkExploreTabView(context: context, workType: "MANUSCRIPT")
            case 2:
                InkExploreTabView(context: context, workType: "GALLERY")
            default:
                InkProfileTabView(context: context, nav: nav)
            }
        }
        .onOpenURL { url in
            guard index == router.selection else { return }
            let resolved = InkDeepLinkResolver.resolve(url)
            if let tab = resolved.tabIndex {
                router.select(tab)
            }
            if let route = resolved.route {
                if case .reader(let wid, let nid, let exp, let bid, let off, let pid, let pidx) = route {
                    nav.openReader(
                        workID: wid,
                        nodeID: nid,
                        explicitNode: exp,
                        targetBlockID: bid,
                        targetCharOffset: off,
                        targetPageID: pid,
                        targetPageIndex: pidx
                    )
                } else {
                    let targetTab = resolved.tabIndex ?? router.selection
                    router.ensureCapacity(targetTab + 1)
                    router.paths[targetTab].append(route)
                }
            }
        }
    }
}

struct InkRouteDestinationView: View {
    @Environment(\.dismiss) private var dismiss
    let context: InkAppContext
    let nav: InkNavigationCoordinator
    let route: InkRoute

    var body: some View {
        switch route {
        case .search(let initialType):
            InkSearchView(context: context, initialType: initialType)

        case .history:
            InkReadingHistoryView(context: context, nav: nav)

        case .downloads:
            InkDownloadsView(context: context, nav: nav)

        case .stats:
            InkReadingStatsView(context: context)

        case .followedAuthors:
            InkFollowedAuthorsView(context: context, nav: nav)

        case .author(let authorID):
            InkAuthorView(context: context, authorID: authorID)

        case .workDetail(let workID):
            InkWorkDetailView(context: context, nav: nav, workID: workID)

        case .reader(let workID, let nodeID, let explicitNode, let blockID, let charOffset, let pageID, let pageIndex):
            Color.clear
                .onAppear {
                    dismiss()
                    nav.openReader(
                        workID: workID,
                        nodeID: nodeID,
                        explicitNode: explicitNode,
                        targetBlockID: blockID,
                        targetCharOffset: charOffset,
                        targetPageID: pageID,
                        targetPageIndex: pageIndex
                    )
                }

        case .essays(let workID):
            InkEssaysListView(context: context, workID: workID)

        case .essayDetail(let workID, let essayID):
            InkEssayDetailView(context: context, workID: workID, essayID: essayID)

        case .backstage(let workID):
            InkBackstageView(context: context, workID: workID)

        case .appeals:
            InkAppealsView(context: context, nav: nav)

        case .creator:
            InkCreatorView(context: context, nav: nav)

        case .appSettings:
            InkAppSettingsView(context: context, nav: nav)

        case .loginDevices:
            BentoLoginDevicesView()

        case .exploreTag(let workType, let tag):
            InkExploreTabView(
                context: context,
                workType: workType,
                initialTag: tag,
                isPushedSubpage: true
            )
        }
    }
}
#else
public struct InkHome: Sendable {
    public init() {}
}
#endif
