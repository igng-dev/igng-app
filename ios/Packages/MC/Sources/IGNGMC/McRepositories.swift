import Foundation
import IGNGCore
import Observation

// MARK: - Cache Keys & Tags

public enum McCacheKeys {
    public static let bootstrap = "mc_bootstrap"
    public static let servers = "mc_servers"
    public static let status = "mc_status"
    public static func statusHistory(_ preset: McStatusRangePreset, serverID: Int? = nil) -> String {
        if let serverID { return "mc_status_history_\(preset.rawValue)_srv_\(serverID)" }
        return "mc_status_history_\(preset.rawValue)"
    }
    public static let chatSources = "mc_chat_sources"
    public static func chatLatest(source: String, targetID: String) -> String { "mc_chat_latest_\(source)_\(targetID)" }
    public static func wikiCatalog(_ kb: String = "IGNGmc") -> String { "mc_wiki_catalog_\(kb)" }
    public static func wikiPage(_ pageID: Int, kb: String = "IGNGmc") -> String { "mc_wiki_page_\(kb)_\(pageID)" }
    public static let hallFakes = "mc_hall_fakes"
    public static func hallLands(_ serverID: Int? = nil) -> String { "mc_hall_lands_\(serverID.map(String.init) ?? "all")" }
    public static let perfectPublic = "mc_perfect_public"
    public static let playerAccounts = "mc_player_accounts"
    public static let playerTeleports = "mc_player_teleports"
    public static let playerFakePlayers = "mc_player_fakes"
    public static func playerStats(_ serverID: Int?) -> String { "mc_player_stats_\(serverID.map(String.init) ?? "all")" }
    public static let playerMedals = "mc_player_medals"
    public static let playerPerfect = "mc_player_perfect"
    public static let playerPermissions = "mc_player_permissions"
    public static let playerPermissionInsights = "mc_player_permission_insights"
    public static let vaultOverview = "mc_vault_overview"
    public static func ticketsList(relation: String, includeClosed: Bool, query: String) -> String {
        "mc_tickets_\(relation)_\(includeClosed)_\(query)"
    }
    public static func ticketDetail(_ id: Int, context: McTicketContext) -> String { "mc_ticket_\(context.rawValue)_\(id)" }
    public static let adminTickets = "mc_admin_tickets"
    public static let adminTicketOverview = "mc_admin_ticket_overview"
    public static func adminPunishments(_ q: String) -> String { "mc_admin_punishments_\(q)" }
    public static let adminHistorian = "mc_admin_historian"
    public static let adminNodes = "mc_admin_nodes"
}

public enum McCacheTags {
    public static let bootstrap = "bootstrap"
    public static let servers = "servers"
    public static let status = "status"
    public static let chatSources = "chat_sources"
    public static let wiki = "wiki"
    public static let hall = "hall"
    public static let playerAccounts = "player_accounts"
    public static let lands = "lands"
    public static let medals = "medals"
    public static let tickets = "tickets"
    public static let admin = "admin"
}

// MARK: - Persistent Local Preferences (Wiki Progress/Bookmarks, Ticket Draft, Selected Server)

public final class McLocalStore: @unchecked Sendable {
    private let defaults: UserDefaults
    private static let draftLock = NSLock()
    private let lock = NSLock()

    private let lastServerKey = "mc_last_selected_server_key"
    private let ticketDraftKey: String
    private let wikiBookmarksKey = "mc_wiki_bookmarks_v1"
    private let wikiRecentsKey = "mc_wiki_recents_v1"
    private let wikiProgressKey = "mc_wiki_progress_v1"

    public init(userID: Int64?, defaults: UserDefaults = .standard) {
        ticketDraftKey = "mc_ticket_new_draft_v1." + (userID.map(String.init) ?? "guest")
        self.defaults = defaults
    }

    public func lastSelectedServerKey() -> String? {
        lock.withLock { defaults.string(forKey: lastServerKey) }
    }

    public func setLastSelectedServerKey(_ key: String) {
        lock.withLock { defaults.set(key, forKey: lastServerKey) }
    }

    var preferredQueue: McTicketQuery.Scope? {
        get { defaults.string(forKey: ticketDraftKey + ".queue").flatMap(McTicketQuery.Scope.init(rawValue:)) }
        set { defaults.set(newValue?.rawValue, forKey: ticketDraftKey + ".queue") }
    }

    // Ticket Draft
    public func saveTicketDraft(_ draft: McTicketDraft) {
        guard let data = try? JSONEncoder().encode(draft) else { return }
        Self.draftLock.withLock { defaults.set(data, forKey: ticketDraftKey) }
    }

    public func readTicketDraft() -> McTicketDraft? {
        let data = Self.draftLock.withLock { defaults.data(forKey: ticketDraftKey) }
        guard let data else { return nil }
        return try? JSONDecoder().decode(McTicketDraft.self, from: data)
    }

    @discardableResult
    public func clearTicketDraft(ifMatching submitted: McTicketDraft) -> Bool {
        Self.draftLock.withLock {
            guard let data = defaults.data(forKey: ticketDraftKey),
                  (try? JSONDecoder().decode(McTicketDraft.self, from: data)) == submitted else { return false }
            defaults.removeObject(forKey: ticketDraftKey)
            return true
        }
    }

    // Wiki Bookmarks & Recents & Progress
    public func bookmarkedWikiIDs() -> [Int] {
        lock.withLock { defaults.array(forKey: wikiBookmarksKey) as? [Int] ?? [] }
    }

    @discardableResult
    public func toggleWikiBookmark(_ pageID: Int) -> [Int] {
        lock.withLock {
            var list = defaults.array(forKey: wikiBookmarksKey) as? [Int] ?? []
            if let idx = list.firstIndex(of: pageID) {
                list.remove(at: idx)
            } else {
                list.insert(pageID, at: 0)
            }
            defaults.set(list, forKey: wikiBookmarksKey)
            return list
        }
    }

    public func recentWikiIDs() -> [Int] {
        lock.withLock { defaults.array(forKey: wikiRecentsKey) as? [Int] ?? [] }
    }

    @discardableResult
    public func recordWikiVisit(_ pageID: Int) -> [Int] {
        lock.withLock {
            var list = defaults.array(forKey: wikiRecentsKey) as? [Int] ?? []
            list.removeAll { $0 == pageID }
            list.insert(pageID, at: 0)
            if list.count > 12 { list = Array(list.prefix(12)) }
            defaults.set(list, forKey: wikiRecentsKey)
            return list
        }
    }

    public func wikiProgressMap() -> [Int: McWikiReadingProgress] {
        let data = lock.withLock { defaults.data(forKey: wikiProgressKey) }
        guard let data,
              let raw = try? JSONDecoder().decode([String: McWikiReadingProgress].self, from: data) else {
            return [:]
        }
        var mapped: [Int: McWikiReadingProgress] = [:]
        for (k, v) in raw {
            if let intKey = Int(k) { mapped[intKey] = v }
        }
        return mapped
    }

    public func saveWikiProgress(pageID: Int, ratio: Double) {
        lock.withLock {
            var raw: [String: McWikiReadingProgress] = [:]
            if let data = defaults.data(forKey: wikiProgressKey),
               let decoded = try? JSONDecoder().decode([String: McWikiReadingProgress].self, from: data) {
                raw = decoded
            }
            raw[String(pageID)] = McWikiReadingProgress(pageID: pageID, progressRatio: ratio)
            if let encoded = try? JSONEncoder().encode(raw) {
                defaults.set(encoded, forKey: wikiProgressKey)
            }
        }
    }
}

// MARK: - Repositories

public final class McExploreRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func fetchHomeFamilies(force: Bool = false) async throws -> [McServerFamilyDTO] {
        if !force, let cached = await swrCache.hydrateFromDisk(
            key: McCacheKeys.servers,
            as: [McServerFamilyDTO].self,
            scope: .public,
            tags: [McCacheTags.servers],
            diskKey: McCacheKeys.servers
        ), cached.isFresh(policy: .static) {
            return cached.data
        }
        return try await swrCache.fetch(
            key: McCacheKeys.servers,
            scope: .public,
            policy: .static,
            tags: [McCacheTags.servers],
            force: force,
            diskKey: McCacheKeys.servers
        ) {
            let resp: McHomeServersResponse = try await self.http.get("/mc/servers", requireAuth: false)
            return resp.families
        }
    }

    public func fetchMotd(serverID: Int) async throws -> McMotdResponse {
        try await http.get("/mc/servers/\(V1ID.format(prefix: "srv", id: serverID))/motd", requireAuth: false)
    }

    public func search(query: String) async throws -> [McSearchResultItem] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return [] }
        let resp: McGlobalSearchResponse = try await http.get("/mc/search", query: ["q": trimmed], requireAuth: false)
        return resp.results
    }

    public func fetchPlayerProfile(igngID: Int) async throws -> McPublicPlayerProfileResponse {
        try await http.get("/users/\(V1ID.user(igngID))/mc-profile", requireAuth: false)
    }

    public func fetchPlayerProfileStats(igngID: Int) async throws -> McVanillaStatsResponse {
        try await http.get("/users/\(V1ID.user(igngID))/mc-stats", requireAuth: false)
    }

    public func fetchPlayerProfileMedals(igngID: Int) async throws -> McMedalProfileDTO {
        try await http.get("/users/\(V1ID.user(igngID))/mc-medals", requireAuth: false)
    }

    public func fetchMcCharacter(username: String) async throws -> McCharacterProfileResponse {
        let encoded = username.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? username
        return try await http.get("/mc/characters/\(encoded)", requireAuth: false)
    }

    public func fetchPublicLands(serverID: Int? = nil) async throws -> [McHallLandDTO] {
        let query: [String: String?] = serverID.map { ["server_id": V1ID.format(prefix: "srv", id: $0)] } ?? [:]
        let resp: McHallLandsResponse = try await http.get("/mc/hall/lands", query: query, requireAuth: false)
        return resp.data
    }

    public func fetchPublicFakePlayers() async throws -> [McHallFakePlayerDTO] {
        let resp: McHallFakePlayersResponse = try await http.get("/mc/hall/fake-players", requireAuth: false)
        return resp.data
    }

    public func fetchPublicTickets(query: String = "", includeClosed: Bool = true, page: Int = 1) async throws -> McTicketListResponse {
        try await http.get(
            "/mc/hall/tickets",
            query: [
                "page": String(max(1, page)),
                "page_size": "24",
                "include_closed": String(includeClosed),
                "q": query.trimmingCharacters(in: .whitespacesAndNewlines)
            ],
            requireAuth: false
        )
    }

    public func fetchPublicTicketDetail(id: Int) async throws -> McTicketDetailDTO {
        try await http.get("/mc/hall/tickets/\(V1ID.format(prefix: "tk", id: id))", requireAuth: false)
    }

    public func fetchPublicPerfectRoster() async throws -> McPublicPerfectRosterResponse {
        try await http.get("/mc/perfect", requireAuth: false)
    }
}

public final class McStatusRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func fetchPublicStatus(force: Bool = false) async throws -> McPublicStatusResponse {
        try await swrCache.fetch(
            key: McCacheKeys.status,
            scope: .public,
            policy: .realtime,
            tags: [McCacheTags.status],
            force: force,
            diskKey: McCacheKeys.status
        ) {
            let resp: McPublicStatusResponse = try await self.http.get("/mc/status", requireAuth: false)
            return resp
        }
    }

    public func fetchPublicHistory(
        preset: McStatusRangePreset,
        serverID: Int? = nil,
        force: Bool = false
    ) async throws -> McPublicStatusHistoryResponse {
        let key = McCacheKeys.statusHistory(preset, serverID: serverID)
        return try await swrCache.fetch(
            key: key,
            scope: .public,
            policy: .realtime,
            tags: [McCacheTags.status],
            force: force
        ) {
            let end = Date()
            let start = end.addingTimeInterval(-Double(preset.hours) * 3600)
            let iso = ISO8601DateFormatter()
            iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            var q: [String: String?] = [
                "start": iso.string(from: start),
                "end": iso.string(from: end)
            ]
            if let serverID {
                q["server_id"] = V1ID.format(prefix: "srv", id: serverID)
            }
            return try await self.http.get("/mc/status/history", query: q, requireAuth: false)
        }
    }
}

public final class McChatRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func fetchSources(force: Bool = false) async throws -> McChatSourcesResponse {
        try await swrCache.fetch(
            key: McCacheKeys.chatSources,
            scope: .sessionAware,
            policy: IgngFreshnessPolicy(freshTTL: 20),
            tags: [McCacheTags.chatSources],
            force: force,
            diskKey: McCacheKeys.chatSources
        ) {
            let resp: McChatSourcesResponse = try await self.http.get("/chat/sources", requireAuth: false)
            return resp
        }
    }

    static func dayRange(_ date: Date, calendar: Calendar = .current) -> (start: String, end: String)? {
        guard let interval = calendar.dateInterval(of: .day, for: date) else { return nil }
        let start = interval.start.ISO8601Format()
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let end = iso.string(from: interval.end.addingTimeInterval(-0.001))
        return (start, end)
    }

    public func fetchMessages(
        source: String,
        serverID: Int? = nil,
        groupID: String? = nil,
        query: String = "",
        senderID: String = "",
        atAll: Bool = false,
        kind: String = "",
        beforeID: String? = nil,
        aroundID: String? = nil,
        day: Date? = nil,
        limit: Int = 80
    ) async throws -> McChatLogsResponse {
        let v1Source = source == "qq" ? "qq" : "server"
        var params: [String: String?] = [
            "source": v1Source,
            "limit": String(min(200, max(1, limit)))
        ]
        if v1Source == "qq", let groupID, !groupID.isEmpty {
            params["group_id"] = groupID
        }
        if v1Source == "server", let serverID {
            params["server_id"] = V1ID.format(prefix: "srv", id: serverID)
        }
        let trimmedQ = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedQ.isEmpty { params["q"] = trimmedQ }
        let trimmedSender = senderID.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedSender.isEmpty { params["sender_id"] = trimmedSender }
        if v1Source == "qq" && atAll { params["at_all"] = "true" }
        if v1Source == "qq" && !kind.isEmpty { params["kind"] = kind }
        if let day, let range = Self.dayRange(day) {
            params["start"] = range.start
            params["end"] = range.end
        }
        if let beforeID, !beforeID.isEmpty { params["before_id"] = beforeID }
        if let aroundID, !aroundID.isEmpty { params["around_id"] = aroundID }

        return try await http.get("/chat/messages", query: params, requireAuth: false)
    }

    public func fetchForwardDetail(messageID: String) async throws -> McChatForwardResponse {
        let encoded = messageID.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? messageID
        return try await http.get("/chat/messages/\(encoded)/forward", requireAuth: false)
    }

    public func fetchChatUsage(groupID: String) async throws -> McChatUsageResponse {
        try await http.get("/chat/usage", query: ["source": "qq", "group_id": groupID], requireAuth: true)
    }
}

public final class McWikiRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func fetchCatalog(kb: String = "IGNGmc", force: Bool = false) async throws -> McWikiCatalogResponse {
        let key = McCacheKeys.wikiCatalog(kb)
        if !force, let cached = await swrCache.hydrateFromDisk(
            key: key,
            as: McWikiCatalogResponse.self,
            scope: .public,
            tags: [McCacheTags.wiki],
            diskKey: key
        ), cached.isFresh(policy: .static) {
            return cached.data
        }
        return try await swrCache.fetch(
            key: key,
            scope: .public,
            policy: .static,
            tags: [McCacheTags.wiki],
            force: force,
            diskKey: key
        ) {
            let resp: McWikiCatalogResponse = try await self.http.get("/wiki/catalog", query: ["kb": kb], requireAuth: false)
            return resp
        }
    }

    public func fetchPage(pageID: Int, kb: String = "IGNGmc", force: Bool = false) async throws -> McWikiPageDetail {
        let key = McCacheKeys.wikiPage(pageID, kb: kb)
        if !force, let cached = await swrCache.hydrateFromDisk(
            key: key,
            as: McWikiPageDetail.self,
            scope: .public,
            tags: [McCacheTags.wiki],
            diskKey: key
        ), cached.isFresh(policy: .static) {
            return cached.data
        }
        return try await swrCache.fetch(
            key: key,
            scope: .public,
            policy: .static,
            tags: [McCacheTags.wiki],
            force: force,
            diskKey: key
        ) {
            let resp: McWikiPageResponse = try await self.http.get("/wiki/pages/\(pageID)", query: ["kb": kb], requireAuth: false)
            return resp.page
        }
    }
}

public final class McPlayerRepository: Sendable {
    public let http: IgngHttpClient
    public let accountRepository: IgngAccountRepository
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, accountRepository: IgngAccountRepository, swrCache: IgngSwrCache) {
        self.http = http
        self.accountRepository = accountRepository
        self.swrCache = swrCache
    }

    public func fetchBoundAccounts(force: Bool = false) async throws -> [McBoundAccountDTO] {
        try await swrCache.fetch(
            key: McCacheKeys.playerAccounts,
            scope: .userOnly,
            policy: .standard,
            tags: [McCacheTags.playerAccounts],
            force: force
        ) {
            let resp: McBoundAccountsResponse = try await self.http.get("/mc/accounts", requireAuth: true)
            return resp.data
        }
    }

    public func fetchAccountDetails(username: String, page: Int = 1, pageSize: Int = 20) async throws -> McCharacterDetailsResponse {
        let encoded = username.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? username
        return try await http.get(
            "/mc/accounts/\(encoded)",
            query: ["page": String(max(1, page)), "page_size": String(min(50, max(1, pageSize)))],
            requireAuth: true
        )
    }

    public func fetchLoginRecords(username: String? = nil, serverID: Int? = nil, page: Int = 1, pageSize: Int = 20) async throws -> McLoginRecordsResponse {
        var q: [String: String?] = [
            "page": String(max(1, page)),
            "page_size": String(min(50, max(1, pageSize)))
        ]
        if let username, !username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            q["username"] = username.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if let serverID {
            q["server_id"] = V1ID.format(prefix: "srv", id: serverID)
        }
        return try await http.get("/mc/login-records", query: q, requireAuth: true)
    }

    public func toggleAccountPublic(mcUsername: String, isPublic: Bool) async throws -> McActionResult {
        struct Body: Encodable, Sendable {
            let isPublic: Bool
            enum CodingKeys: String, CodingKey { case isPublic = "is_public" }
        }
        let encoded = mcUsername.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? mcUsername
        let res: McActionResult = try await http.patch("/mc/accounts/\(encoded)", body: Body(isPublic: isPublic))
        await swrCache.markStale(tags: McCacheTags.playerAccounts, McCacheTags.bootstrap)
        return res
    }

    public func unbindAccount(mcUsername: String) async throws {
        let encoded = mcUsername.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? mcUsername
        try await http.deleteNoContent("/mc/accounts/\(encoded)")
        await swrCache.markStale(tags: McCacheTags.playerAccounts, McCacheTags.bootstrap)
    }

    /// Step-up encrypted game password reset via `PATCH /api/v1/mc/accounts/{username}` using RSA-OAEP-256 + AES-256-GCM.
    public func resetGamePassword(mcUsername: String, currentCredential: String, nextCredential: String) async throws -> McActionResult {
        struct Body: Encodable, Sendable {
            let credential: SealedCredential
        }
        let challenge = try await accountRepository.fetchCryptoChallenge()
        let sealed = try CredentialEnvelopeSeal.seal(
            challenge: challenge,
            fields: [
                "old_password": currentCredential,
                "new_password": nextCredential
            ]
        )
        let encoded = mcUsername.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? mcUsername
        return try await http.patch("/mc/accounts/\(encoded)", body: Body(credential: sealed))
    }

    public func fetchLands(serverID: Int? = nil, keyword: String = "", page: Int = 1) async throws -> McPlayerLandsResponse {
        var q: [String: String?] = [
            "page": String(max(1, page)),
            "page_size": "30"
        ]
        if let serverID {
            q["server_id"] = V1ID.format(prefix: "srv", id: serverID)
        }
        let trimmed = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { q["q"] = trimmed }
        return try await http.get("/mc/lands", query: q, requireAuth: true)
    }

    public func updateLand(landID: Int, isPublic: Bool? = nil, description: String? = nil) async throws -> McActionResult {
        struct Body: Encodable, Sendable {
            let isPublic: Bool?
            let description: String?
            enum CodingKeys: String, CodingKey {
                case isPublic = "is_public"
                case description
            }
        }
        let res: McActionResult = try await http.patch(
            "/mc/lands/\(V1ID.format(prefix: "land", id: landID))",
            body: Body(isPublic: isPublic, description: description)
        )
        await swrCache.markStale(tags: McCacheTags.lands, McCacheTags.hall)
        return res
    }

    public func fetchTeleports(serverID: Int? = nil) async throws -> [McPlayerTeleportDTO] {
        let q: [String: String?] = serverID.map { ["server_id": V1ID.format(prefix: "srv", id: $0)] } ?? [:]
        let resp: McPlayerTeleportsResponse = try await http.get("/mc/teleport-homes", query: q, requireAuth: true)
        return resp.data
    }

    public func fetchFakePlayers(serverID: Int? = nil) async throws -> [McPlayerFakePlayerDTO] {
        let q: [String: String?] = serverID.map { ["server_id": V1ID.format(prefix: "srv", id: $0)] } ?? [:]
        let resp: McPlayerFakePlayersResponse = try await http.get("/mc/fake-players", query: q, requireAuth: true)
        return resp.data
    }

    public func fetchVaultOverview() async throws -> McVaultOverviewResponse {
        try await http.get("/mc/vaults", requireAuth: true)
    }

    public func fetchVaultItems(vaultID: String, query: String = "", page: Int = 1) async throws -> McVaultItemsResponse {
        let encoded = vaultID.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? vaultID
        var q: [String: String?] = [
            "page": String(max(1, page)),
            "page_size": "30"
        ]
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { q["search"] = trimmed }
        return try await http.get("/mc/vaults/\(encoded)/items", query: q, requireAuth: true)
    }

    public func fetchVaultHistory(vaultID: String, page: Int = 1) async throws -> McVaultHistoryResponse {
        let encoded = vaultID.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? vaultID
        return try await http.get(
            "/mc/vaults/\(encoded)/operations",
            query: ["page": String(max(1, page)), "page_size": "20"],
            requireAuth: true
        )
    }

    public func fetchVaultTrace(operationID: String) async throws -> McVaultTraceResponse {
        let encoded = operationID.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? operationID
        return try await http.get("/mc/vault-operations/\(encoded)/events", requireAuth: true)
    }

    public func fetchVanillaStats(serverID: Int? = nil, character: String? = nil) async throws -> McVanillaStatsResponse {
        var q: [String: String?] = [:]
        if let serverID { q["server_id"] = V1ID.format(prefix: "srv", id: serverID) }
        if let character, !character.isEmpty { q["character"] = character }
        return try await http.get("/mc/stats", query: q, requireAuth: true)
    }

    public func fetchMedals() async throws -> McMedalProfileDTO {
        try await http.get("/mc/medals", requireAuth: true)
    }

    public func renameCustomMedal(mcUsername: String, customName: String) async throws -> McActionResult {
        struct Body: Encodable, Sendable {
            let username: String
            let customName: String
            enum CodingKeys: String, CodingKey {
                case username
                case customName = "custom_name"
            }
        }
        let res: McActionResult = try await http.patch(
            "/mc/medals/custom-name",
            body: Body(username: mcUsername, customName: customName)
        )
        await swrCache.markStale(tags: McCacheTags.medals)
        return res
    }

    public func fetchPersonalPerfect() async throws -> McPersonalPerfectResponse {
        try await http.get("/mc/perfect/me", requireAuth: true)
    }

    public func fetchPermissions() async throws -> McPlayerPermissionsResponse {
        try await http.get("/mc/permissions", requireAuth: true)
    }

    public func fetchPermissionInsights() async throws -> McPermissionInsightsResponse {
        try await http.get("/mc/permissions/insights", requireAuth: true)
    }
}

private struct McTicketReply: Encodable, Sendable {
    let content: String
    let attachmentIDs: [String]?
    enum CodingKeys: String, CodingKey {
        case content
        case attachmentIDs = "attachment_ids"
    }
}

public final class McTicketRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache
    public let store: McLocalStore

    public init(http: IgngHttpClient, swrCache: IgngSwrCache, store: McLocalStore) {
        self.http = http
        self.swrCache = swrCache
        self.store = store
    }

    public func fetchList(relation: String = "all", includeClosed: Bool = false, query: String = "", page: Int = 1) async throws -> McTicketListResponse {
        var q: [String: String?] = [
            "page": String(max(1, page)),
            "page_size": "25"
        ]
        switch relation.lowercased() {
        case "mine", "created": q["relation"] = "created"
        case "participated": q["relation"] = "participated"
        case "viewed": q["relation"] = "viewed"
        default: break
        }
        if !includeClosed { q["ticket_status"] = "open" }
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { q["q"] = trimmed }
        return try await http.get("/tickets", query: q, requireAuth: true)
    }

    public func fetchOptions() async throws -> McTicketOptionsResponse {
        try await http.get("/ticket-options", requireAuth: true)
    }

    public func searchPlayers(query: String) async throws -> [McTicketPlayerOption] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return [] }
        let resp: McTicketPlayersResponse = try await http.get("/mc-players", query: ["q": trimmed], requireAuth: true)
        return resp.data
    }

    public func fetchDetail(id: Int) async throws -> McTicketDetailDTO {
        try await http.get("/tickets/\(V1ID.format(prefix: "tk", id: id))", requireAuth: true)
    }

    public func createTicket(_ payload: McCreateTicketPayload) async throws -> McTicketDetailDTO {
        let detail: McTicketDetailDTO = try await http.post("/tickets", body: payload)
        await swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
        return detail
    }

    public func updateTicket(id: Int, etag: String, payload: McUpdateTicketPayload) async throws -> McTicketDetailDTO {
        let detail: McTicketDetailDTO = try await http.patch(
            "/tickets/\(V1ID.format(prefix: "tk", id: id))",
            body: payload,
            ifMatch: etag
        )
        await swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
        return detail
    }

    public func reply(id: Int, content: String, attachmentMediaIDs: [String] = []) async throws {
        try await http.postNoContent(
            "/tickets/\(V1ID.format(prefix: "tk", id: id))/messages",
            body: McTicketReply(content: content, attachmentIDs: attachmentMediaIDs.isEmpty ? nil : attachmentMediaIDs)
        )
        await swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
    }

    public func close(id: Int) async throws -> McTicketDetailDTO {
        let updated: McTicketDetailDTO = try await http.postEmpty("/tickets/\(V1ID.format(prefix: "tk", id: id))/close")
        await swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
        return updated
    }

    public func reopen(id: Int) async throws -> McTicketDetailDTO {
        let updated: McTicketDetailDTO = try await http.postEmpty("/tickets/\(V1ID.format(prefix: "tk", id: id))/reopen")
        await swrCache.markStale(tags: McCacheTags.tickets, McCacheTags.hall, McCacheTags.admin)
        return updated
    }

    public func uploadAttachment(fileName: String, mimeType: String, data: Data) async throws -> McUploadedMediaDTO {
        try await http.uploadMultipart(
            "/media",
            fieldName: "file",
            fileName: fileName,
            mimeType: mimeType,
            data: data,
            extraFields: ["purpose": "ticket_attachment"]
        )
    }
}

public final class McAdminRepository: Sendable {
    public let http: IgngHttpClient
    public let swrCache: IgngSwrCache

    public init(http: IgngHttpClient, swrCache: IgngSwrCache) {
        self.http = http
        self.swrCache = swrCache
    }

    public func fetchTicketOverview() async throws -> McAdminTicketOverviewResponse {
        try await http.get("/mc/admin/tickets/overview", requireAuth: true)
    }

    public func fetchAdminTickets(includeClosed: Bool = false, query: String = "", page: Int = 1) async throws -> McTicketListResponse {
        var q: [String: String?] = [
            "page": String(max(1, page)),
            "page_size": "25",
            "include_closed": String(includeClosed)
        ]
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { q["q"] = trimmed }
        return try await http.get("/mc/admin/tickets", query: q, requireAuth: true)
    }

    public func fetchAdminTicketDetail(id: Int) async throws -> McTicketDetailDTO {
        try await http.get("/mc/admin/tickets/\(V1ID.format(prefix: "tk", id: id))", requireAuth: true)
    }

    public func replyAdminTicket(id: Int, content: String, attachmentMediaIDs: [String] = []) async throws {
        try await http.postNoContent(
            "/mc/admin/tickets/\(V1ID.format(prefix: "tk", id: id))/messages",
            body: McTicketReply(content: content, attachmentIDs: attachmentMediaIDs.isEmpty ? nil : attachmentMediaIDs)
        )
        await swrCache.markStale(tags: McCacheTags.admin, McCacheTags.tickets, McCacheTags.hall)
    }

    public func closeAdminTicket(id: Int) async throws -> McTicketDetailDTO {
        let res: McTicketDetailDTO = try await http.postEmpty("/mc/admin/tickets/\(V1ID.format(prefix: "tk", id: id))/close")
        await swrCache.markStale(tags: McCacheTags.admin, McCacheTags.tickets, McCacheTags.hall)
        return res
    }

    public func reopenAdminTicket(id: Int) async throws -> McTicketDetailDTO {
        let res: McTicketDetailDTO = try await http.postEmpty("/mc/admin/tickets/\(V1ID.format(prefix: "tk", id: id))/reopen")
        await swrCache.markStale(tags: McCacheTags.admin, McCacheTags.tickets, McCacheTags.hall)
        return res
    }

    public func searchPlayers(query: String) async throws -> [McAdminPlayerResultDTO] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return [] }
        let resp: McAdminPlayerSearchResponse = try await http.get("/mc/admin/players/search", query: ["q": trimmed], requireAuth: true)
        return resp.results
    }

    public func fetchPunishments(search: String = "", page: Int = 1) async throws -> McAdminPunishmentsResponse {
        var q: [String: String?] = ["page": String(max(1, page)), "page_size": "25"]
        let trimmed = search.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { q["q"] = trimmed }
        return try await http.get("/mc/admin/punishments", query: q, requireAuth: true)
    }

    public func fetchHistorianReports(server: String? = nil, kind: String? = nil, status: String? = nil, cursor: String? = nil) async throws -> McHistorianListResponse {
        try await http.get("/mc/admin/historian", query: ["server_id": server, "period_type": kind, "status": status, "cursor": cursor], requireAuth: true)
    }

    public func fetchHistorianDetail(id: String, run: String? = nil) async throws -> McHistorianDetailResponse {
        let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
        return try await http.get("/mc/admin/historian/\(encoded)", query: ["run": run], requireAuth: true)
    }

    public func fetchCurrentNodes() async throws -> McAdminCurrentNodesResponse {
        try await http.get("/mc/admin/status/nodes", requireAuth: true)
    }

    public func fetchTraffic(rangeHours: Int = 24, ip: String = "", serverID: String? = nil) async throws -> McTrafficAdminResponse {
        let end = Date()
        let start = rangeHours == 0
            ? Calendar.current.startOfDay(for: end)
            : end.addingTimeInterval(-Double(rangeHours) * 3600)
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        var q: [String: String?] = [
            "start": iso.string(from: start),
            "end": iso.string(from: end),
            "source": "backend",
            "server_ids": serverID,
            "limit": "25"
        ]
        let trimmed = ip.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { q["ip"] = trimmed }
        return try await http.get("/mc/admin/status/traffic", query: q, requireAuth: true)
    }
}

// MARK: - Service Container & Bootstrap

@MainActor
@Observable
public final class McBootstrapStore {
    public private(set) var bootstrap: McBootstrapResponse?
    public private(set) var isRefreshing = false

    public var adminRole: McAdminRole? { bootstrap?.viewer.resolvedAdminRole }
    public var isMcAdmin: Bool { allows(.adminConsole) }
    public var isElevatedAdmin: Bool { allows(.ops) }
    func allows(_ capability: McCapability) -> Bool { bootstrap?.viewer.allows(capability) == true }
    public var boundUsernames: [String] { bootstrap?.viewer.boundMcAccounts.map(\.username) ?? [] }

    public init() {}

    public func refresh(http: IgngHttpClient) async {
        guard !isRefreshing else { return }
        isRefreshing = true
        defer { isRefreshing = false }
        if let resp: McBootstrapResponse = try? await http.get("/mc/bootstrap", requireAuth: false, suppressAuthNotify: true) {
            bootstrap = resp
        }
    }

    public func clear() {
        bootstrap = nil
    }
}

@MainActor
@Observable
public final class McServices {
    public let endpoints = McSiteEndpoints.production
    public let localStore: McLocalStore
    public let bootstrapStore = McBootstrapStore()

    public let explore: McExploreRepository
    public let status: McStatusRepository
    public let chat: McChatRepository
    public let wiki: McWikiRepository
    public let player: McPlayerRepository
    public let ticket: McTicketRepository
    public let admin: McAdminRepository
    let changes = McMutationLog()

    public init(session: IgngSessionManager) {
        self.localStore = McLocalStore(userID: session.signedInUserID)
        let http = session.httpClient
        let cache = session.swrCache
        self.explore = McExploreRepository(http: http, swrCache: cache)
        self.status = McStatusRepository(http: http, swrCache: cache)
        self.chat = McChatRepository(http: http, swrCache: cache)
        self.wiki = McWikiRepository(http: http, swrCache: cache)
        self.player = McPlayerRepository(http: http, accountRepository: session.accountRepository, swrCache: cache)
        self.ticket = McTicketRepository(http: http, swrCache: cache, store: localStore)
        self.admin = McAdminRepository(http: http, swrCache: cache)
    }
}
