#if os(iOS)
import IGNGCore
import SwiftUI

public struct MCHome: View {
    @Environment(IgngSessionManager.self) private var session
    public init() {}

    public var body: some View {
        McAccountHome().id(session.signedInUserID)
    }
}

private struct McAccountHome: View {
    @Environment(IgngSessionManager.self) private var session
    @State private var services: McServices?

    public var body: some View {
        Group {
            if let services {
                MCRootTabs(services: services)
                    .task(id: session.activeAccount?.userID) {
                        await services.bootstrapStore.refresh(http: session.httpClient)
                    }
            } else {
                BentoLoadingView("正在初始化 IGNG MC…")
                    .task {
                        if services == nil {
                            services = McServices(session: session)
                        }
                    }
            }
        }
    }
}

private struct MCRootTabs: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.scenePhase) private var scenePhase
    let services: McServices

    var body: some View {
        BentoTabs(
            [
                .init("游玩", "gamecontroller"),
                .init("聊天", "bubble.left.and.bubble.right"),
                .init("百科", "book"),
                .init("我的", "person")
            ],
            includesAccountTab: false
        ) { tab in
            Group {
                switch tab {
                case 0:
                    McExploreRootView(services: services)
                case 1:
                    McChatRootView(services: services)
                case 2:
                    McWikiCatalogView(services: services)
                default:
                    McPlayerCenterRootView(services: services)
                }
            }
            .navigationDestination(for: McRoute.self) { route in
                McRouteDestinationView(route: route, services: services)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                Task { await services.bootstrapStore.refresh(http: session.httpClient) }
            }
        }
    }
}

private struct McRouteDestinationView: View {
    let route: McRoute
    let services: McServices

    var body: some View {
        switch route {
        case .globalSearch:
            McGlobalSearchView(services: services)
        case .statusWall:
            McStatusWallView(services: services)
        case .worldMap(let familySlug, let seasonSlug):
            McWorldMapView(services: services, initialFamilySlug: familySlug, initialSeasonSlug: seasonSlug)
        case .familyDetail(let familySlug):
            McFamilyDetailView(services: services, familySlug: familySlug)
        case .playerPassport(let igngID):
            McPlayerPassportView(services: services, igngID: igngID)
        case .mcCharacter(let username):
            McCharacterPublicView(services: services, username: username)
        case .communityHall(let serverID, let tab):
            McCommunityHallView(services: services, initialServerID: serverID, initialTab: tab)
        case .perfectRoster:
            McPerfectRosterView(services: services)
        case .wikiArticle(let pageID, let resumeProgress):
            McWikiArticleView(services: services, pageID: pageID, resumeProgress: resumeProgress)
        case .communityChannels:
            McCommunityChannelsView(services: services)
        case .chatConversation(let source, let targetID, let platform, let isPrivate, let title, let avatarURL, let isAdminGroup, let isTechGroup, let personaLabel, let personaDescription):
            McChatConversationView(
                services: services,
                source: source,
                targetID: targetID,
                platform: platform,
                isPrivate: isPrivate,
                title: title,
                avatarURL: avatarURL,
                isAdminGroup: isAdminGroup,
                isTechGroup: isTechGroup,
                personaLabel: personaLabel,
                personaDescription: personaDescription
            )
        case .characters:
            McCharactersView(services: services)
        case .vault:
            McVaultView(services: services)
        case .lands(let serverID):
            McLandsView(services: services, initialServerID: serverID)
        case .teleports(let serverID):
            McTeleportsView(services: services, initialServerID: serverID)
        case .fakePlayers(let serverID):
            McFakePlayersView(services: services, initialServerID: serverID)
        case .vanillaStats(let serverID):
            McVanillaStatsView(services: services, initialServerID: serverID)
        case .medals:
            McMedalsView(services: services)
        case .personalPerfect:
            McPersonalPerfectView(services: services)
        case .permissions:
            McPermissionsView(services: services)
        case .loginActivity:
            McLoginActivityView(services: services)
        case .loginDevices:
            BentoLoginDevicesView()
        case .tickets:
            McTicketsListView(services: services)
        case .ticketQueue(let filter):
            McTicketsListView(services: services, initial: filter)
        case .ticketRanking:
            McTicketRanking(services: services)
        case .ticketDetail(let ticketID, let context):
            McTicketDetailView(services: services, ticketID: ticketID, context: context)
        case .createTicket(let serverID):
            McCreateTicketView(services: services, initialServerID: serverID)
        case .adminModule(let module):
            McAdminModuleView(services: services, module: module)
        case .cases(let queue):
            McCaseQueue(services: services, queue: queue)
        case .sanctions:
            McSanctions(services: services)
        case .claim:
            McClaim(services: services)
        case .dossier(let code, let admin):
            McCaseDetail(services: services, code: code, admin: admin)
        case .createCase(let ticketID, let hold):
            McNewCase(services: services, ticketID: ticketID, hold: hold)
        case .rulebook:
            McRulebook(services: services)
        case .adminConsole:
            McAdminConsoleView(services: services)
        }
    }
}
#endif
