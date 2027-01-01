#if os(iOS)
import Foundation

public enum McRoute: Hashable, Sendable {
    // Public discovery
    case globalSearch
    case statusWall
    case worldMap(familySlug: String? = nil, seasonSlug: String? = nil)
    case familyDetail(familySlug: String)
    case playerPassport(igngID: Int)
    case mcCharacter(username: String)
    case communityHall(initialServerID: Int? = nil, initialTab: String = "lands")
    case perfectRoster
    case wikiArticle(pageID: Int, resumeProgress: Bool = false)

    // Chat
    case communityChannels
    case chatConversation(
        source: String,
        targetID: String,
        platform: String,
        isPrivate: Bool = false,
        title: String = "",
        avatarURL: String? = nil,
        isAdminGroup: Bool = false,
        isTechGroup: Bool = false,
        personaLabel: String? = nil,
        personaDescription: String? = nil
    )

    // Player Center
    case characters
    case vault
    case lands(initialServerID: Int? = nil)
    case teleports(initialServerID: Int? = nil)
    case fakePlayers(initialServerID: Int? = nil)
    case vanillaStats(initialServerID: Int? = nil)
    case medals
    case personalPerfect
    case permissions
    case loginActivity
    case loginDevices

    // Tickets
    case tickets
    case ticketQueue(McTicketQuery)
    case ticketRanking
    case ticketDetail(ticketID: Int, context: McTicketContext)
    case createTicket(initialServerID: Int? = nil)

    // Admin Pocket Console
    case adminConsole
    case adminModule(McAdminModule)
    case cases(String)
    case sanctions
    case claim
    case dossier(String, admin: Bool)
    case createCase(ticketID: Int? = nil, hold: McDiscipline.Hold? = nil)
    case rulebook
}
#endif
