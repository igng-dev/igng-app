package net.igng.mcstatus.core.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.igng.mcstatus.core.data.AuthRepository
import net.igng.mcstatus.core.model.SiteEndpoints
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.IgngLocalJsonCache
import net.igng.core.data.IgngSwrCache
import net.igng.core.model.V1Id
import net.igng.mcstatus.core.data.ApiClient
import net.igng.core.network.CredentialEnvelopeSeal
import net.igng.core.network.SealedCredential
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Atomic JSON file cache delegating to shared [IgngLocalJsonCache] in `:core:data`. */
class LocalJsonCache(context: Context, folderName: String) {
    private val delegate = IgngLocalJsonCache(context, folderName, useCacheDir = false)

    suspend fun write(key: String, raw: String) = delegate.write(key, raw)
    suspend fun read(key: String): String? = delegate.read(key)
    suspend fun delete(key: String) = delegate.delete(key)
    suspend fun clearAll() = delegate.clearAll()
    suspend fun sizeBytes(): Long = delegate.sizeBytes()
}

/**
 * All API traffic in `ExploreRepository` hits the unified v1 gateway (`${endpoints.api}/api/v1`).
 */
class ExploreRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val cache: LocalJsonCache,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchHomeFamilies(): List<ServerFamilyDto> {
        val raw = api.get("${endpoints.api}/api/v1/mc/servers", allowAnonymousFallback = true)
        val decoded = json.decodeFromString<HomeServersResponse>(raw).families
        cache.write("home_families_v1", raw)
        return decoded
    }

    suspend fun readCachedFamilies(): List<ServerFamilyDto> =
        cache.read("home_families_v1")?.let { raw ->
            runCatching { json.decodeFromString<HomeServersResponse>(raw).families }.getOrNull()
        }.orEmpty()

    suspend fun fetchMotd(serverId: Int): MotdResponse {
        val sid = V1Id.format("srv", serverId)
        return json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/servers/$sid/motd", allowAnonymousFallback = true))
    }

    suspend fun search(query: String): List<SearchResultItem> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val url = "${endpoints.api}/api/v1/mc/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", trimmed)
            .build().toString()
        return json.decodeFromString<GlobalSearchResponse>(api.get(url, allowAnonymousFallback = true)).results
    }

    suspend fun fetchPlayerProfile(igngId: Int): PublicPlayerProfileResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/users/${V1Id.format("usr", igngId)}/mc-profile", allowAnonymousFallback = true))

    suspend fun fetchPlayerProfileStats(igngId: Int): VanillaStatsResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/users/${V1Id.format("usr", igngId)}/mc-stats", allowAnonymousFallback = true))

    suspend fun fetchPlayerProfileMedals(igngId: Int): MedalProfileDto =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/users/${V1Id.format("usr", igngId)}/mc-medals", allowAnonymousFallback = true))

    suspend fun fetchMcCharacter(username: String): McCharacterProfileResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/characters/${Uri.encode(username)}", allowAnonymousFallback = true))

    suspend fun fetchPublicLands(serverId: Int? = null): List<HallLandDto> {
        val url = "${endpoints.api}/api/v1/mc/hall/lands".toHttpUrl().newBuilder()
            .apply { if (serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId)) }
            .build().toString()
        return json.decodeFromString<HallLandsResponse>(api.get(url, allowAnonymousFallback = true)).data
    }

    suspend fun fetchPublicFakePlayers(): List<HallFakePlayerDto> =
        json.decodeFromString<HallFakePlayersResponse>(api.get("${endpoints.api}/api/v1/mc/hall/fake-players", allowAnonymousFallback = true)).data

    suspend fun fetchPublicTickets(query: String = "", includeClosed: Boolean = true, page: Int = 1): TicketListResponse {
        val url = "${endpoints.api}/api/v1/mc/hall/tickets".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("page_size", "24")
            .addQueryParameter("include_closed", includeClosed.toString())
            .apply { if (query.isNotBlank()) addQueryParameter("q", query.trim()) }
            .build().toString()
        return json.decodeFromString(api.get(url, allowAnonymousFallback = true))
    }

    suspend fun fetchPublicTicketDetail(id: Int): TicketDetailDto =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/hall/tickets/${V1Id.format("tk", id)}", allowAnonymousFallback = true))

    suspend fun fetchPublicPerfectRoster(): PublicPerfectRosterResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/perfect", allowAnonymousFallback = true))
}

class StatusRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchPublicStatus(): PublicStatusResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/status", allowAnonymousFallback = true))

    suspend fun fetchPublicHistory(
        preset: StatusRangePreset,
        serverId: Int? = null,
    ): PublicStatusHistoryResponse {
        val end = Instant.now()
        val start = end.minus(preset.hours, ChronoUnit.HOURS)
        val url = "${endpoints.api}/api/v1/mc/status/history".toHttpUrl().newBuilder()
            .addQueryParameter("start", start.toString())
            .addQueryParameter("end", end.toString())
            .apply { if (serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId)) }
            .build().toString()
        return json.decodeFromString(api.get(url, allowAnonymousFallback = true))
    }
}

class ChatRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchSources(): ChatSourcesResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/chat/sources", allowAnonymousFallback = true))

    suspend fun fetchMessages(
        source: String,
        serverId: Int? = null,
        groupId: String? = null,
        query: String = "",
        senderId: String = "",
        atAll: Boolean = false,
        kind: String = "",
        beforeId: String? = null,
        aroundId: String? = null,
        start: String? = null,
        end: String? = null,
        limit: Int = 80,
    ): ChatLogsResponse {
        val v1Source = if (source == "qq") "qq" else "server"
        val url = "${endpoints.api}/api/v1/chat/messages".toHttpUrl().newBuilder()
            .addQueryParameter("source", v1Source)
            .addQueryParameter("limit", limit.coerceIn(1, 200).toString())
            .apply {
                if (v1Source == "qq" && !groupId.isNullOrBlank()) addQueryParameter("group_id", groupId)
                if (v1Source == "server" && serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId))
                if (query.isNotBlank()) addQueryParameter("q", query.trim())
                if (senderId.isNotBlank()) addQueryParameter("sender_id", senderId.trim())
                if (v1Source == "qq" && atAll) addQueryParameter("at_all", "true")
                if (v1Source == "qq" && kind.isNotBlank()) addQueryParameter("kind", kind)
                if (!beforeId.isNullOrBlank()) addQueryParameter("before_id", beforeId)
                if (!aroundId.isNullOrBlank()) addQueryParameter("around_id", aroundId)
                if (!start.isNullOrBlank()) addQueryParameter("start", start)
                if (!end.isNullOrBlank()) addQueryParameter("end", end)
            }
            .build().toString()
        return json.decodeFromString(api.get(url, allowAnonymousFallback = true))
    }

    suspend fun fetchForwardDetail(messageId: String): ChatForwardResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/chat/messages/${Uri.encode(messageId)}/forward", allowAnonymousFallback = true))

    /**
     * Today's chat usage aligned with bot `/使用量`. Requires a signed-in account;
     * old sites without this v1 endpoint return 404 and callers degrade to the
     * unavailable state without affecting normal chat loading.
     */
    suspend fun fetchChatUsage(groupId: String): ChatUsageResponse {
        val url = "${endpoints.api}/api/v1/chat/usage".toHttpUrl().newBuilder()
            .addQueryParameter("source", "qq")
            .addQueryParameter("group_id", groupId)
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    /**
     * Downloads a binary chat attachment (audio/video/file) via the trusted OkHttpClient
     * (attaching `X-Client-*` and Bearer token strictly for `www.igng.net`) into [cacheDir].
     */
    suspend fun downloadMediaToCache(
        cacheDir: File,
        cacheKey: String,
        pathOrUrl: String,
        extension: String = "bin",
    ): File = withContext(Dispatchers.IO) {
        val resolvedUrl = endpoints.resolveApiMediaUrl(pathOrUrl)
            ?: throw IllegalArgumentException("媒体地址无效")
        val mediaDir = File(cacheDir, "igng_chat_media").apply { mkdirs() }
        val safeKey = cacheKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val safeExt = extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "bin" }
        val target = File(mediaDir, "$safeKey.$safeExt")
        if (target.exists() && target.length() > 0L) return@withContext target
        api.downloadToFile(
            url = resolvedUrl,
            targetFile = target,
            allowAnonymousFallback = true,
        )
    }
}

class WikiRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val cache: LocalJsonCache,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchCatalog(kb: String = "IGNGmc"): WikiCatalogResponse {
        val url = "${endpoints.api}/api/v1/wiki/catalog".toHttpUrl().newBuilder()
            .addQueryParameter("kb", kb)
            .build().toString()
        val raw = api.get(url, allowAnonymousFallback = true)
        val decoded = json.decodeFromString<WikiCatalogResponse>(raw)
        cache.write("wiki_catalog_v1_$kb", raw)
        return decoded
    }

    suspend fun readCachedCatalog(kb: String = "IGNGmc"): WikiCatalogResponse? =
        cache.read("wiki_catalog_v1_$kb")?.let { raw ->
            runCatching { json.decodeFromString<WikiCatalogResponse>(raw) }.getOrNull()
        }

    suspend fun fetchPage(pageId: Int, kb: String = "IGNGmc"): WikiPageDetail {
        val url = "${endpoints.api}/api/v1/wiki/pages/$pageId".toHttpUrl().newBuilder()
            .addQueryParameter("kb", kb)
            .build().toString()
        val raw = api.get(url, allowAnonymousFallback = true)
        val decoded = json.decodeFromString<WikiPageResponse>(raw).page
        cache.write("wiki_page_v1_${kb}_$pageId", raw)
        return decoded
    }

    suspend fun readCachedPage(pageId: Int, kb: String = "IGNGmc"): WikiPageDetail? =
        cache.read("wiki_page_v1_${kb}_$pageId")?.let { raw ->
            runCatching { json.decodeFromString<WikiPageResponse>(raw).page }.getOrNull()
        }
}

class PlayerRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val authRepository: AuthRepository,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchBoundAccounts(): List<BoundMcAccountDto> =
        json.decodeFromString<BoundMcAccountsResponse>(api.get("${endpoints.api}/api/v1/mc/accounts")).data

    suspend fun fetchAccountDetails(username: String, page: Int = 1, pageSize: Int = 20): McCharacterDetailsResponse {
        val url = "${endpoints.api}/api/v1/mc/accounts/${Uri.encode(username)}".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("page_size", pageSize.coerceIn(1, 50).toString())
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    suspend fun fetchLoginRecords(
        username: String? = null,
        serverId: Int? = null,
        page: Int = 1,
        pageSize: Int = 20,
    ): McLoginRecordsResponse {
        val url = "${endpoints.api}/api/v1/mc/login-records".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("page_size", pageSize.coerceIn(1, 50).toString())
            .apply {
                if (!username.isNullOrBlank()) addQueryParameter("username", username.trim())
                if (serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId))
            }
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    suspend fun toggleAccountPublic(mcUsername: String, isPublic: Boolean): McActionResult {
        val body = buildJsonObject { put("is_public", isPublic) }
        val res: McActionResult = json.decodeFromString(
            api.patch("${endpoints.api}/api/v1/mc/accounts/${Uri.encode(mcUsername)}", body.toString()),
        )
        swrCache.markStale(McCacheTags.PLAYER_ACCOUNTS, McCacheTags.BOOTSTRAP)
        return res
    }

    suspend fun unbindAccount(mcUsername: String) {
        api.delete("${endpoints.api}/api/v1/mc/accounts/${Uri.encode(mcUsername)}")
        swrCache.markStale(McCacheTags.PLAYER_ACCOUNTS, McCacheTags.BOOTSTRAP)
    }

    /**
     * Step-up encrypted game password reset via `PATCH /api/v1/mc/accounts/{username}`.
     * Uses `old_password` + `new_password` sealed with RSA-OAEP-256 + AES-256-GCM from `/api/v1/auth/crypto`.
     */
    suspend fun resetGamePassword(
        mcUsername: String,
        currentCredential: String,
        nextCredential: String,
    ): McActionResult {
        val challenge = authRepository.fetchCryptoChallenge()
        val sealed = CredentialEnvelopeSeal.seal(
            challenge = challenge,
            fields = mapOf(
                "old_password" to currentCredential,
                "new_password" to nextCredential,
            ),
        )
        val body = buildJsonObject {
            put("credential", json.encodeToJsonElement(SealedCredential.serializer(), sealed))
        }
        return json.decodeFromString(
            api.patch("${endpoints.api}/api/v1/mc/accounts/${Uri.encode(mcUsername)}", body.toString()),
        )
    }

    suspend fun fetchLands(serverId: String? = null, keyword: String = "", page: Int = 1): PlayerLandsResponse {
        val url = "${endpoints.api}/api/v1/mc/lands".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("page_size", "30")
            .apply {
                if (!serverId.isNullOrBlank() && serverId != "all") {
                    val normalized = if (serverId.startsWith("srv_")) serverId else serverId.toIntOrNull()?.let { V1Id.format("srv", it) }
                    if (normalized != null) addQueryParameter("server_id", normalized)
                }
                if (keyword.isNotBlank()) addQueryParameter("q", keyword.trim())
            }
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    suspend fun updateLand(landId: Int, isPublic: Boolean? = null, description: String? = null): McActionResult {
        val body = buildJsonObject {
            isPublic?.let { put("is_public", it) }
            description?.let { put("description", it) }
        }
        val res: McActionResult = json.decodeFromString(
            api.patch("${endpoints.api}/api/v1/mc/lands/${V1Id.format("land", landId)}", body.toString()),
        )
        swrCache.markStale(McCacheTags.LANDS, McCacheTags.HALL)
        return res
    }

    suspend fun fetchTeleports(serverId: Int? = null): List<PlayerTeleportDto> {
        val url = "${endpoints.api}/api/v1/mc/teleport-homes".toHttpUrl().newBuilder()
            .apply { if (serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId)) }
            .build().toString()
        return json.decodeFromString<PlayerTeleportsResponse>(api.get(url)).data
    }

    suspend fun fetchFakePlayers(serverId: Int? = null): List<PlayerFakePlayerDto> {
        val url = "${endpoints.api}/api/v1/mc/fake-players".toHttpUrl().newBuilder()
            .apply { if (serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId)) }
            .build().toString()
        return json.decodeFromString<PlayerFakePlayersResponse>(api.get(url)).data
    }

    suspend fun fetchVaultOverview(): VaultOverviewResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/vaults"))

    suspend fun fetchVaultItems(vaultId: String, query: String = "", page: Int = 1): VaultItemsResponse {
        val url = "${endpoints.api}/api/v1/mc/vaults/${Uri.encode(vaultId)}/items".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("page_size", "30")
            .apply { if (query.isNotBlank()) addQueryParameter("search", query.trim()) }
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    suspend fun fetchVaultHistory(vaultId: String, page: Int = 1): VaultHistoryResponse {
        val url = "${endpoints.api}/api/v1/mc/vaults/${Uri.encode(vaultId)}/operations".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            .addQueryParameter("page_size", "20")
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    suspend fun fetchVaultTrace(operationId: String): VaultTraceResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/vault-operations/${Uri.encode(operationId)}/events"))

    suspend fun fetchVanillaStats(serverId: Int? = null, character: String? = null): VanillaStatsResponse {
        val url = "${endpoints.api}/api/v1/mc/stats".toHttpUrl().newBuilder()
            .apply {
                if (serverId != null) addQueryParameter("server_id", V1Id.format("srv", serverId))
                if (!character.isNullOrBlank()) addQueryParameter("character", character)
            }
            .build().toString()
        return json.decodeFromString(api.get(url))
    }

    suspend fun fetchMedals(): MedalProfileDto =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/medals"))

    suspend fun renameCustomMedal(mcUsername: String, customName: String): McActionResult {
        val body = buildJsonObject {
            put("username", mcUsername)
            put("custom_name", customName)
        }
        val res: McActionResult = json.decodeFromString(
            api.patch("${endpoints.api}/api/v1/mc/medals/custom-name", body.toString()),
        )
        swrCache.markStale(McCacheTags.MEDALS)
        return res
    }

    suspend fun fetchPersonalPerfect(): PersonalPerfectResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/perfect/me"))

    suspend fun fetchPermissions(): PlayerPermissionsResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/permissions"))

    suspend fun fetchPermissionInsights(): PermissionInsightsResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/permissions/insights"))
}

class TicketRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val draftCache: LocalJsonCache,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchList(
        relation: String = "all",
        includeClosed: Boolean = false,
        query: String = "",
        page: Int = 1,
    ): TicketListResponse = list(
        TicketQuery(relation = relation, status = if (includeClosed) "" else "open", text = query),
        page,
    )

    suspend fun list(filters: TicketQuery, page: Int): TicketListResponse =
        json.decodeFromString(api.get(filters.url(endpoints.api, page)))

    suspend fun messages(id: Int, admin: Boolean, page: Int): MessagePage {
        val path = if (admin) "mc/admin/tickets" else "tickets"
        return json.decodeFromString(api.get("${endpoints.api}/api/v1/$path/tk_$id/messages?page=$page&page_size=100"))
    }

    suspend fun editMessage(id: Int, message: TicketMessageDto, content: String) {
        val body = buildJsonObject {
            put("content", content)
            put("edit_count", message.editCount)
        }
        api.post("${endpoints.api}/api/v1/tickets/tk_$id/messages/${Uri.encode(message.id)}/edit", body.toString())
        swrCache.markStale(McCacheTags.TICKETS, McCacheTags.HALL, McCacheTags.ADMIN)
    }

    suspend fun revisions(id: Int, messageId: String, before: Long?): RevisionPage {
        val url = "${endpoints.api}/api/v1/tickets/tk_$id/messages/${Uri.encode(messageId)}/revisions"
        return json.decodeFromString(api.get(url + (before?.let { "?before=$it" } ?: "")))
    }

    suspend fun fetchOptions(): TicketOptionsResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/ticket-options"))

    suspend fun searchPlayers(query: String): List<TicketPlayerOption> {
        if (query.trim().length < 2) return emptyList()
        val url = "${endpoints.api}/api/v1/mc-players".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .build().toString()
        return json.decodeFromString<TicketPlayersResponse>(api.get(url)).data
    }

    suspend fun fetchDetail(id: Int): TicketDetailDto =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/tickets/${V1Id.format("tk", id)}"))

    suspend fun createTicket(payload: CreateTicketPayload, userId: Long): Int {
        val raw = api.post(
            "${endpoints.api}/api/v1/tickets",
            json.encodeToString(CreateTicketPayload.serializer(), payload),
        )
        val detail = json.decodeFromString<TicketDetailDto>(raw)
        draftCache.delete("ticket_new_draft_$userId")
        swrCache.put(
            key = McCacheKeys.ticketDetail(detail.id),
            data = detail,
            scope = IgngCacheScope.USER_ONLY,
            tags = setOf(McCacheTags.TICKETS),
        )
        swrCache.markStale(McCacheTags.TICKETS, McCacheTags.HALL, McCacheTags.ADMIN)
        return detail.id
    }

    suspend fun updateTicket(id: Int, etag: String, payload: UpdateTicketPayload): TicketDetailDto {
        val updated: TicketDetailDto = json.decodeFromString(
            api.patch(
                url = "${endpoints.api}/api/v1/tickets/${V1Id.format("tk", id)}",
                body = json.encodeToString(UpdateTicketPayload.serializer(), payload),
                ifMatch = etag,
            ),
        )
        swrCache.put(
            key = McCacheKeys.ticketDetail(id),
            data = updated,
            scope = IgngCacheScope.USER_ONLY,
            tags = setOf(McCacheTags.TICKETS),
        )
        swrCache.markStale(McCacheTags.TICKETS, McCacheTags.HALL, McCacheTags.ADMIN)
        return updated
    }

    suspend fun reply(id: Int, content: String, attachmentMediaIds: List<String> = emptyList()) {
        val body = buildJsonObject {
            put("content", content)
            if (attachmentMediaIds.isNotEmpty()) {
                put(
                    "attachment_ids",
                    buildJsonArray { attachmentMediaIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } },
                )
            }
        }
        api.post("${endpoints.api}/api/v1/tickets/${V1Id.format("tk", id)}/messages", body.toString())
        swrCache.markStale(McCacheTags.TICKETS, McCacheTags.HALL, McCacheTags.ADMIN)
    }

    suspend fun close(id: Int): TicketDetailDto {
        val updated: TicketDetailDto = json.decodeFromString(
            api.post("${endpoints.api}/api/v1/tickets/${V1Id.format("tk", id)}/close", "{}"),
        )
        swrCache.put(
            key = McCacheKeys.ticketDetail(id),
            data = updated,
            scope = IgngCacheScope.USER_ONLY,
            tags = setOf(McCacheTags.TICKETS),
        )
        swrCache.markStale(McCacheTags.TICKETS, McCacheTags.HALL, McCacheTags.ADMIN)
        return updated
    }

    suspend fun reopen(id: Int): TicketDetailDto {
        val updated: TicketDetailDto = json.decodeFromString(
            api.post("${endpoints.api}/api/v1/tickets/${V1Id.format("tk", id)}/reopen", "{}"),
        )
        swrCache.put(
            key = McCacheKeys.ticketDetail(id),
            data = updated,
            scope = IgngCacheScope.USER_ONLY,
            tags = setOf(McCacheTags.TICKETS),
        )
        swrCache.markStale(McCacheTags.TICKETS, McCacheTags.HALL, McCacheTags.ADMIN)
        return updated
    }

    suspend fun uploadAttachment(fileName: String, mimeType: String, bytes: ByteArray): UploadedMediaDto {
        val raw = api.uploadImage(
            url = "${endpoints.api}/api/v1/media",
            fileName = fileName,
            mimeType = mimeType,
            bytes = bytes,
            extraFields = mapOf("purpose" to "ticket_attachment"),
        )
        return json.decodeFromString<UploadedMediaDto>(raw)
    }

    suspend fun saveDraft(userId: Long, draft: TicketDraft) {
        draftCache.write("ticket_new_draft_$userId", json.encodeToString(TicketDraft.serializer(), draft))
    }

    suspend fun readDraft(userId: Long): TicketDraft? =
        draftCache.read("ticket_new_draft_$userId")?.let { raw ->
            runCatching { json.decodeFromString<TicketDraft>(raw) }.getOrNull()
        }

    suspend fun downloadAttachment(id: String, file: File) =
        api.downloadToFile(endpoints.mediaContentUrl(id), file)
}

class AdminRepository(
    private val endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val json: Json = api.json,
    val swrCache: IgngSwrCache = IgngSwrCache(),
) {
    suspend fun fetchTicketOverview(): AdminTicketOverviewResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/admin/tickets/overview"))

    suspend fun ticketRanking(mode: String, page: Int): RankingPage =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/admin/tickets/players?mode=$mode&page=$page&page_size=25"))

    suspend fun editAdminTicket(id: Int, etag: String, payload: UpdateTicketPayload) {
        api.patch(
            url = "${endpoints.api}/api/v1/mc/admin/tickets/tk_$id",
            body = json.encodeToString(UpdateTicketPayload.serializer(), payload),
            ifMatch = etag,
        )
        swrCache.markStale(McCacheTags.ADMIN, McCacheTags.TICKETS, McCacheTags.HALL)
    }

    suspend fun fetchAdminTicketDetail(id: Int): TicketDetailDto =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/admin/tickets/${V1Id.format("tk", id)}"))

    suspend fun replyAdminTicket(id: Int, content: String, attachmentMediaIds: List<String> = emptyList()) {
        val body = buildJsonObject {
            put("content", content)
            if (attachmentMediaIds.isNotEmpty()) {
                put(
                    "attachment_ids",
                    buildJsonArray { attachmentMediaIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } },
                )
            }
        }
        api.post("${endpoints.api}/api/v1/mc/admin/tickets/${V1Id.format("tk", id)}/messages", body.toString())
        swrCache.markStale(McCacheTags.ADMIN, McCacheTags.TICKETS, McCacheTags.HALL)
    }

    suspend fun closeAdminTicket(id: Int): TicketDetailDto {
        val res: TicketDetailDto = json.decodeFromString(
            api.post("${endpoints.api}/api/v1/mc/admin/tickets/${V1Id.format("tk", id)}/close", "{}"),
        )
        swrCache.markStale(McCacheTags.ADMIN, McCacheTags.TICKETS, McCacheTags.HALL)
        return res
    }

    suspend fun reopenAdminTicket(id: Int): TicketDetailDto {
        val res: TicketDetailDto = json.decodeFromString(
            api.post("${endpoints.api}/api/v1/mc/admin/tickets/${V1Id.format("tk", id)}/reopen", "{}"),
        )
        swrCache.markStale(McCacheTags.ADMIN, McCacheTags.TICKETS, McCacheTags.HALL)
        return res
    }

    private suspend inline fun <reified T> load(path: String, vararg params: Pair<String, String>): T {
        val builder = "${endpoints.api}/api/v1/mc/admin/$path".toHttpUrl().newBuilder()
        params.forEach { (key, value) -> if (value.isNotBlank()) builder.addQueryParameter(key, value.trim()) }
        return json.decodeFromString(api.get(builder.build().toString()))
    }

    suspend fun players(query: String, scope: String, server: String): AdminPlayerSearchResponse =
        load("players/search", "q" to query, "scope" to scope, "server_id" to server, "limit" to "100")

    suspend fun insights(section: String, query: String, page: Int): InsightPage =
        load("insights", "section" to section, "q" to query, "page" to page.toString(), "page_size" to "25")

    suspend fun punishments(
        query: String, searchBy: String, page: Int, type: String, from: String, to: String,
    ): AdminPunishmentsResponse = load(
        "punishments", "q" to query, "page" to page.toString(), "page_size" to "25",
        "search_by" to searchBy, "type" to type, "started_from" to from, "started_to" to to,
    )

    suspend fun reports(server: String, period: String, status: String, cursor: String): HistorianListResponse =
        load("historian", "server_id" to server, "period_type" to period, "status" to status, "cursor" to cursor)

    suspend fun reportDetail(id: String, run: String): HistorianDetailResponse =
        load("historian/${Uri.encode(id)}", "run" to run)

    suspend fun fetchAdminCurrentNodes(): AdminCurrentNodesResponse =
        json.decodeFromString(api.get("${endpoints.api}/api/v1/mc/admin/status/nodes"))

    suspend fun fetchAdminTraffic(rangeHours: Long, ip: String, server: String, source: String): TrafficAdminResponse {
        val end = Instant.now()
        val start = if (rangeHours == 0L) {
            LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant()
        } else {
            end.minus(rangeHours, ChronoUnit.HOURS)
        }
        val url = "${endpoints.api}/api/v1/mc/admin/status/traffic".toHttpUrl().newBuilder()
            .addQueryParameter("start", start.toString())
            .addQueryParameter("end", end.toString())
            .addQueryParameter("source", source)
            .apply { if (server.isNotEmpty()) addQueryParameter("server_ids", server) }
            .addQueryParameter("limit", "25")
            .apply { if (ip.isNotBlank()) addQueryParameter("ip", ip.trim()) }
            .build().toString()
        return json.decodeFromString(api.get(url))
    }
}
