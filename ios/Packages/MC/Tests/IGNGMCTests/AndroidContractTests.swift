#if os(macOS)
import Foundation
import IGNGCore
import Testing
@testable import IGNGMC

// The iOS simulator cannot read fixtures from the host checkout.
private func fixture<T: Decodable>(_ name: String, _ type: T.Type) throws -> T {
    let root = (0..<6).reduce(URL(fileURLWithPath: #filePath)) { url, _ in url.deletingLastPathComponent() }
    let file = root.appendingPathComponent("features/mc/data/src/test/resources/fixtures/v1/\(name).json")
    return try IgngJSON.makeDecoder().decode(type, from: Data(contentsOf: file))
}

@Test func mcAccountAndErrorContracts() throws {
    let response = try fixture("oauth_token", OAuthTokenResponseDTO.self)
    #expect(!response.sessionID.isEmpty)
    #expect(response.refreshToken?.isEmpty == false)
    #expect(try fixture("daily_login", CoreDailyLoginDTO.self).multiplier == 1.25)
    #expect(try fixture("error_envelope", ApiErrorEnvelopeDTO.self).requestID != nil)
}

@Test func mcPublicContracts() throws {
    let viewer = try fixture("bootstrap", McBootstrapResponse.self).viewer
    #expect(viewer.resolvedAdminRole == .superAdmin)
    #expect(viewer.isElevatedAdmin)
    #expect(try fixture("servers", McHomeServersResponse.self).families.first?.primarySeason?.serverID == 3)
    #expect(try fixture("server_motd", McMotdResponse.self).players?.online == 18)
    #expect(try fixture("status_public", McPublicStatusResponse.self).byServerID[3]?.onlinePlayers == 18)
    #expect(try fixture("status_history", McPublicStatusHistoryResponse.self).series(for: 3)?.performance.count == 1)
    #expect(try fixture("perfect_public", McPublicPerfectRosterResponse.self).members.count == 1)
}

@Test func mcChatAndWikiContracts() throws {
    #expect(try fixture("chat_sources", McChatSourcesResponse.self).qqGroups.count == 2)
    #expect(try fixture("chat_messages", McChatLogsResponse.self).yunyingStatus?.xingqingMode == true)
    #expect(try fixture("chat_forward", McChatForwardResponse.self).structure.first?.children.count == 2)
    let usage = try fixture("chat_usage", McChatUsageResponse.self)
    #expect(usage.codex?.windows.fiveHour.window?.remainingPercent == 80)
    #expect(usage.agy?.windows.weekly.window?.remainingPercent == 94.45)
    #expect(try fixture("wiki_catalog", McWikiCatalogResponse.self).pages.count == 2)
    #expect(try fixture("wiki_page", McWikiPageResponse.self).page.id == 11)
}

@Test func mcPlayerAndTicketContracts() throws {
    #expect(try fixture("mc_accounts", McBoundAccountsResponse.self).data.first?.verified == true)
    #expect(try fixture("mc_account_detail", McCharacterDetailsResponse.self).penalties.data.count == 1)
    #expect(try fixture("mc_login_records", McLoginRecordsResponse.self).data.first?.recordID == "lgn_881204")
    #expect(try fixture("mc_lands", McPlayerLandsResponse.self).data.first?.id == 4091)
    #expect(try fixture("mc_permissions", McPlayerPermissionsResponse.self).accounts.count == 1)
    #expect(try fixture("medals", McMedalProfileDTO.self).customMedals.count == 1)
    #expect(try fixture("stats", McVanillaStatsResponse.self).overview.playTimeSeconds == 36_000)
    let ticket = try fixture("ticket_detail", McTicketDetailDTO.self)
    #expect(try fixture("tickets_list", McTicketListResponse.self).data.first?.id == ticket.id)
    #expect(ticket.canReply && ticket.canClose && !ticket.canReopen)
    #expect(ticket.messages.first?.attachments.count == 1)
}
@Test func mcDisciplineContracts() throws {
    let mine = try fixture("discipline_list", McDiscipline.Mine.self)
    let detail = try fixture("discipline_detail", McDiscipline.Dossier.self)
    let queue = try fixture("discipline_queue", McDiscipline.Queue.self)
    let dossier = try fixture("discipline_dossier", McDiscipline.Dossier.self)
    #expect(mine.cases.first?.id == detail.record.id)
    #expect(detail.record.appeal_choices?.first?.sanction_id == detail.record.sanctions.first?.id)
    #expect(detail.record.messages?.first?.sender_real_name == nil)
    #expect(queue.cases.first?.id == dossier.record.id)
    #expect(dossier.record.sanctions.first?.execution_actions?.first?.queue_id == "23")
}
#endif
