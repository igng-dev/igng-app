package net.igng.mcstatus.core.data

import net.igng.mcstatus.core.model.McAccess
import net.igng.mcstatus.core.model.McAdminRole
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.igng.core.auth.OAuthTokenResponse
import net.igng.core.model.CoreDailyLoginDto
import net.igng.core.model.CoreFamilyHandoffResponse
import net.igng.core.network.IgngJson
import net.igng.mcstatus.core.model.BootstrapResponse
import net.igng.mcstatus.core.data.ApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract drift guard: deserializes EVERY golden JSON fixture exported directly from
 * `IGNG站点/contracts/fixtures/igngmc-v1/` using the production Kotlin DTOs.
 */
class DtoDeserializationTest {

    private val json = IgngJson.instance

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/v1/$name")) {
            "Missing golden fixture: fixtures/v1/$name"
        }.bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun decodesTicketActorWithHiddenIdentity() {
        val actor = json.decodeFromString<TicketActorDto>("""{"id":null,"display_name":"匿名"}""")
        assertTrue(actor.id == null)
        assertEquals("匿名", actor.displayName)
    }

    @Test
    fun decodesBootstrapAndOAuthTokenFixtures() {
        val boot = json.decodeFromString<BootstrapResponse>(fixture("bootstrap.json"))
        assertEquals("1.22", boot.apiVersion)
        val access = McAccess.resolve(boot.viewer, null)
        assertTrue(access.roles.containsAll(setOf(McAdminRole.DISCIPLINE, McAdminRole.SUPERADMIN, McAdminRole.TECHADMIN)))
        assertTrue(access.allows("canManageDiscipline"))
        assertFalse(access.copy(capabilities = mapOf("canManageDiscipline" to false)).allows("canManageDiscipline"))
        assertTrue(McAccess.resolve(null, McAdminRole.CHAT).allows("canAccessAdminConsole"))
        assertFalse(McAccess.resolve(null, McAdminRole.CHAT).allows("canAccessOps"))
        assertEquals("https://www.igng.net", boot.urls.apiBaseUrl)
        assertTrue(boot.features.loginHistory.available)
        assertTrue(boot.features.penaltyHistory.available)
        assertTrue(boot.viewer.authenticated)
        assertEquals(1024, boot.viewer.user?.resolvedNumericId)
        assertEquals("SUPERADMIN", boot.viewer.adminRole)
        assertEquals(1, boot.viewer.boundMcAccounts.size)
        assertTrue(boot.viewer.boundMcAccounts.first().verified)
        assertEquals("ingame_verify", boot.viewer.boundMcAccounts.first().uuidProvenance)

        val token = json.decodeFromString<OAuthTokenResponse>(fixture("oauth_token.json"))
        assertEquals("Bearer", token.tokenType)
        assertEquals("2027-09-23T12:00:00Z", token.androidSessionLimit)
        assertEquals(3600L, token.expiresIn)
        assertFalse(token.accessToken.isNullOrBlank())
        assertFalse(token.refreshToken.isNullOrBlank())
        assertEquals(1024L, token.user?.id)

        val dailyDto = json.decodeFromString<CoreDailyLoginDto>(fixture("daily_login.json"))
        assertTrue(dailyDto.awarded)
        assertEquals(1250, dailyDto.exp)
        assertEquals(13, dailyDto.level)
        assertEquals(1.25, dailyDto.multiplier, 0.0001)

        val handoff = json.decodeFromString<CoreFamilyHandoffResponse>(fixture("family_handoff.json"))
        assertTrue(handoff.code.isNotBlank())
        assertEquals(60, handoff.expiresIn)
        assertEquals("igng_mc_android", handoff.targetClientId)
        assertEquals("igngmc://auth/callback", handoff.redirectUri)
        assertTrue(handoff.expiresAt.isNotBlank())

        val errObj = json.parseToJsonElement(fixture("error_envelope.json")).jsonObject
        val nested = errObj["error"]?.jsonObject
        assertEquals("ticket.not_found", nested?.get("code")?.jsonPrimitive?.content)
        assertFalse(nested?.get("message")?.jsonPrimitive?.content.isNullOrBlank())
    }

    @Test
    fun decodesServersMotdStatusAndHistoryFixtures() {
        val catalog = json.decodeFromString<HomeServersResponse>(fixture("servers.json"))
        assertEquals(1, catalog.families.size)
        val family = catalog.families.first()
        assertEquals("survival", family.slug)
        assertEquals(3, family.primarySeason?.serverId)
        assertEquals("Dominion 领地插件", family.primarySeason?.plugins?.first()?.label)
        assertEquals("https://dominion.lunadeer.cn/", family.primarySeason?.plugins?.first()?.href)
        assertEquals("885647215", family.primarySeason?.plugins?.getOrNull(1)?.value)
        assertEquals("主世界", family.primarySeason?.worlds?.first()?.label)
        assertEquals("world", family.primarySeason?.worlds?.first()?.world)
        assertTrue(family.allKnownSeasons.isNotEmpty())
        assertEquals(1, catalog.servers.size)

        // Legacy string arrays remain backwards-compatible
        val legacySeason = json.decodeFromString<ServerSeasonDto>(
            """{"slug":"legacy","plugins":["OneWayVault"],"worlds":["world"]}""",
        )
        assertEquals("OneWayVault", legacySeason.plugins.first().label)
        assertEquals("world", legacySeason.worlds.first().world)

        val motd = json.decodeFromString<MotdResponse>(fixture("server_motd.json"))
        assertEquals("srv_3", motd.serverId)
        assertTrue(motd.online)
        assertEquals(18, motd.players?.online)

        val status = json.decodeFromString<PublicStatusResponse>(fixture("status_public.json"))
        assertEquals("fresh", status.collector?.freshness)
        assertEquals(1, status.servers.size)
        val srv = status.servers.first()
        assertEquals(3, srv.id)
        assertEquals("srv_3", srv.resolvedServerId)
        assertEquals(18, srv.onlinePlayers)
        assertEquals(19.95, srv.tps ?: 0.0, 0.001)
        assertEquals(0.5, srv.packetLossPct ?: 0.0, 0.001)

        val history = json.decodeFromString<PublicStatusHistoryResponse>(fixture("status_history.json"))
        assertEquals(15, history.bucketMinutes)
        val series = history.seriesFor(3)
        assertNotNull(series)
        assertEquals(1, series?.latencies?.size)
        assertEquals(0.5, series?.latencies?.first()?.packet_loss_pct ?: 0.0, 0.001)
        assertEquals(1, series?.performance?.size)
        assertEquals(18, series?.performance?.first()?.online_players)
        assertEquals(1, series?.statusGrid?.size)
        assertEquals("good", series?.statusGrid?.first()?.status)
        assertTrue(series?.statusGrid?.first()?.coverageLabel?.startsWith("正常") == true)
    }

    @Test
    fun verifiesDisciplineListsAndDossiers() {
        val mine = json.parseToJsonElement(fixture("discipline_list.json")).jsonObject
        val claim = json.parseToJsonElement(fixture("discipline_detail.json")).jsonObject.getValue("case").jsonObject
        val queue = json.parseToJsonElement(fixture("discipline_queue.json")).jsonObject
        val detail = json.parseToJsonElement(fixture("discipline_dossier.json")).jsonObject
        val admin = detail.getValue("case").jsonObject
        assertEquals(claim["case_code"], mine.getValue("cases").jsonArray.first().jsonObject["case_code"])
        assertEquals(admin["case_code"], queue.getValue("cases").jsonArray.first().jsonObject["case_code"])
        assertEquals("2048", admin.getValue("source_ticket_id").jsonPrimitive.content)
        assertTrue(detail.getValue("access").jsonObject.getValue("can_manage_discipline").jsonPrimitive.content.toBoolean())
        assertNull(claim["source_ticket_id"])
        assertNull(claim["events"])
        assertEquals(claim.getValue("sanctions").jsonArray.first().jsonObject["id"],
            claim.getValue("appeal_choices").jsonArray.first().jsonObject["sanction_id"])
        assertEquals("confirmed", admin.getValue("sanctions").jsonArray.first().jsonObject.getValue("sync_status").jsonPrimitive.content)
    }

    @Test
    fun verifiesScopeAndPagingParameters() {
        val base = "https://www.igng.net"
        val queue = TicketQuery(admin = true, relation = "participated", text = "A&B", server = "srv_4")
        val all = queue.url(base, 5)
        assertTrue(all.contains("/api/v1/mc/admin/tickets?"))
        assertFalse(all.contains("relation="))
        assertFalse(all.contains("ticket_status="))
        assertTrue(all.contains("page=5"))
        assertTrue(all.contains("include_closed=true"))
        assertTrue(all.contains("q=A%26B"))
        assertTrue(queue.copy(pending = true).url(base, 1).contains("ticket_status=open"))
        val eligible = TicketQuery(relation = "eligible", status = "closed").url(base, 2)
        assertTrue(eligible.contains("relation=eligible"))
        assertTrue(eligible.contains("ticket_status=closed"))
        assertFalse(eligible.contains("include_closed="))
    }

    @Test
    fun decodesTicketsFixtures() {
        val list = json.decodeFromString<TicketListResponse>(fixture("tickets_list.json"))
        assertEquals(1, list.total)
        assertEquals(2048, list.resolvedTickets.first().id)
        assertEquals("appeal", list.resolvedTickets.first().type)
        assertEquals("申诉", list.resolvedTickets.first().typeLabel)
        assertEquals("open", list.resolvedTickets.first().status)

        val detail = json.decodeFromString<TicketDetailDto>(fixture("ticket_detail.json"))
        assertEquals(2048, detail.id)
        assertEquals("\"tk-2048-16a3c03f\"", detail.etag)
        assertEquals("Alice", list.data.first().creatorName)
        assertEquals("请协助核实", list.data.first().preview)
        assertTrue(detail.canManagePolicy && detail.canManageAdminPolicy)
        assertEquals(listOf("mc.discipline.admin"), detail.accessPolicy.manage.groupCodes)
        assertTrue(detail.messages.first().isMine)
        assertFalse(detail.canCreateCase)
        assertNull(detail.accessPolicy.validationError(true))
        assertNotNull(detail.accessPolicy.validationError(false))
        assertNotNull(detail.accessPolicy.copy(manage = detail.accessPolicy.view).validationError(true))
        assertTrue(detail.effectiveCanReply)
        assertTrue(detail.effectiveCanEdit)
        assertTrue(detail.effectiveCanClose)
        assertFalse(detail.effectiveCanReopen)
        assertEquals("Alice", detail.creatorName)
        assertEquals(1, detail.messages.size)
        assertEquals("med_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", detail.messages.first().attachments.first().resolvedMediaId)
    }

    @Test
    fun decodesPlayerAssetsStatsMedalsPermissionsAndPerfectFixtures() {
        val accounts = json.decodeFromString<BoundMcAccountsResponse>(fixture("mc_accounts.json"))
        assertEquals(1, accounts.data.size)
        val firstAccount = accounts.data.first()
        assertEquals("Alice_CN", firstAccount.resolvedName)
        assertTrue(firstAccount.isPublic)
        assertTrue(firstAccount.verified)
        assertEquals("ingame_verify", firstAccount.uuidProvenance)
        assertTrue(firstAccount.loginHistoryAvailable)
        assertTrue(firstAccount.penaltyHistoryAvailable)

        val accountDetail = json.decodeFromString<McCharacterDetailsResponse>(fixture("mc_account_detail.json"))
        assertTrue(accountDetail.loginHistoryAvailable)
        assertTrue(accountDetail.penaltyHistoryAvailable)
        assertTrue(accountDetail.account?.verified == true)
        assertNull(accountDetail.activePenalty?.ban)
        assertEquals(19, accountDetail.activePenalty?.mute?.id)
        assertEquals(1, accountDetail.history.size)
        assertEquals("*", accountDetail.history.first().serverScope)
        assertFalse(accountDetail.history.first().predatesRegistration)

        val loginRecords = json.decodeFromString<McLoginRecordsResponse>(fixture("mc_login_records.json"))
        assertEquals(1, loginRecords.data.size)
        assertEquals("lgn_881204", loginRecords.data.first().recordId)
        assertEquals(9, loginRecords.data.first().serverId)
        assertTrue(loginRecords.data.first().isSuccess)
        assertEquals("2026-11-22T00:00:00Z", loginRecords.historySince)
        assertTrue(loginRecords.unverifiedAccounts.isEmpty())

        val lands = json.decodeFromString<PlayerLandsResponse>(fixture("mc_lands.json"))
        assertEquals(1, lands.total)
        val land = lands.records.first()
        assertEquals(4091, land.id)
        assertEquals(3, land.server_id)
        assertTrue(land.can_edit)
        assertTrue(land.is_public)

        val stats = json.decodeFromString<VanillaStatsResponse>(fixture("stats.json"))
        assertTrue(stats.available)
        assertEquals(36000L, stats.summary.playTimeSeconds)
        assertEquals(12345L, stats.summary.blocksMined)
        assertEquals(3, stats.servers.first().serverId)
        assertEquals("石头", stats.topMined.first().label)

        val medals = json.decodeFromString<MedalProfileDto>(fixture("medals.json"))
        assertEquals(1, medals.allActiveMedals.size)
        assertEquals("开服元老", medals.allActiveMedals.first().name)
        assertEquals("Alice_CN", medals.customMedals.first().ownerName)
        assertEquals("星辰旅者", medals.customMedals.first().customName)

        val perms = json.decodeFromString<PlayerPermissionsResponse>(fixture("mc_permissions.json"))
        assertEquals("luck_perms", perms.source)
        assertEquals(1, perms.accounts.size)
        assertEquals("essentials.home", perms.accounts.first().groups.first().permissions.first().nodeKey)
        assertTrue(perms.accounts.first().independentPermissions.first().value)

        val perfect = json.decodeFromString<PublicPerfectRosterResponse>(fixture("perfect_public.json"))
        assertEquals(5, perfect.total)
        assertEquals(5, perfect.resolvedTotal)
        assertEquals(1, perfect.members.size)
        assertEquals(1024, perfect.members.first().igngId)
        assertEquals("No.001", perfect.members.first().memberNoLabel)
        assertEquals("优秀建筑", perfect.members.first().qualificationLabel)
        assertEquals("增加可用领地数量", perfect.benefits.first().summary)
        assertEquals("lands", perfect.rules.first().benefit)
        assertTrue(perfect.rules.first().text.isNotBlank())
        assertEquals("building", perfect.criteria.first().key)
        assertEquals("优秀建筑", perfect.criteria.first().title)

        // Personal perfect supports both object rules/criteria and legacy string arrays
        val personalPerfect = json.decodeFromString<PersonalPerfectResponse>(
            """{"has_perfect":true,"holders":[{"username":"Alice_CN","is_holder":true,"member_no_label":"No.001"}],"rules":[{"benefit":"lands","text":"合规建领地"},"遵守规范"],"criteria":[{"key":"building","title":"建筑","text":"原创"},"活跃"]}""",
        )
        assertTrue(personalPerfect.hasPerfect)
        assertEquals(2, personalPerfect.rules.size)
        assertEquals("合规建领地", personalPerfect.rules[0].text)
        assertEquals("遵守规范", personalPerfect.rules[1].text)
        assertEquals(2, personalPerfect.criteria.size)
        assertEquals("建筑", personalPerfect.criteria[0].title)
        assertEquals("活跃", personalPerfect.criteria[1].text)
    }

    @Test
    fun decodesChatUsageFixtureWithSingleRuntimeAccountWindowsAndUnavailableDefaults() {
        val usage = json.decodeFromString<ChatUsageResponse>(fixture("chat_usage.json"))
        assertEquals("Asia/Shanghai", usage.timezone)
        assertEquals("2026-11-22", usage.day)
        assertEquals("private", usage.conversationType)
        assertTrue(usage.privileged)
        assertEquals(true, usage.usage.session?.ok)
        assertEquals(2, usage.usage.session?.jobs)
        assertEquals(1234L, usage.usage.session?.totalTokens)
        assertEquals(1, usage.usage.session?.unknownAttempts)
        assertEquals(7, usage.usage.total?.jobs)
        assertEquals(5678L, usage.usage.total?.totalTokens)
        assertEquals("codex", usage.codex?.provider)
        assertEquals("ok", usage.codex?.state)
        assertEquals("ok", usage.codex?.reason)
        assertEquals("", usage.codex?.groupName)
        assertEquals("ok", usage.codex?.windows?.fiveHour?.state)
        assertEquals(80.0, usage.codex?.windows?.fiveHour?.window?.remainingPercent ?: 0.0, 0.0001)
        assertEquals(40.0, usage.codex?.windows?.weekly?.window?.remainingPercent ?: 0.0, 0.0001)
        assertEquals("agy", usage.agy?.provider)
        assertEquals("ok", usage.agy?.state)
        assertEquals("Gemini Models", usage.agy?.groupName)
        assertEquals("unavailable", usage.agy?.windows?.fiveHour?.state)
        assertEquals("window_missing", usage.agy?.windows?.fiveHour?.reason)
        assertNull(usage.agy?.windows?.fiveHour?.window)
        assertEquals(94.45, usage.agy?.windows?.weekly?.window?.remainingPercent ?: 0.0, 0.0001)

        // Old sites/API or default config: missing fields decode safely and stay fail-closed.
        val oldApi = json.decodeFromString<ChatUsageResponse>("{}")
        assertEquals("Asia/Shanghai", oldApi.timezone)
        assertEquals(false, oldApi.privileged)
        assertNull(oldApi.usage.session)
        assertNull(oldApi.codex)
        val defaultQuota = json.decodeFromString<ChatQuotaSourceDto>("{\"state\":\"unconfigured\",\"reason\":\"runtime_source_unconfigured\"}")
        assertEquals("unconfigured", defaultQuota.state)
        assertEquals("runtime_source_unconfigured", defaultQuota.reason)
        assertEquals("unavailable", defaultQuota.windows.fiveHour.state)
        assertEquals("upstream_error", defaultQuota.windows.fiveHour.reason)
        assertNull(defaultQuota.windows.fiveHour.window)
        // Legacy pool fields are ignored (unknown keys), never resurrecting pool accounts.
        val legacy = json.decodeFromString<ChatQuotaSourceDto>("{\"state\":\"ok\",\"accounts\":[{\"alias\":\"C-abc\"}]}")
        assertEquals("ok", legacy.state)
        assertEquals("unavailable", legacy.windows.fiveHour.state)
        assertNull(legacy.windows.fiveHour.window)
    }

    @Test
    fun decodesLegacyV32602SiteUsageResponseSafelyWithoutPoolLeak() {
        // Released site v3.26.2 returned only state/accounts/failures/groups.
        // The new client ignores the legacy pool-shaped fields, keeps daily
        // usage intact and defaults quota windows to unavailable.
        val legacy = """{
          "generated_at": "2026-11-22T12:00:00.000Z",
          "timezone": "Asia/Shanghai",
          "day": "2026-11-22",
          "conversation_type": "private",
          "privileged": true,
          "usage": {
            "session": {"ok": true, "jobs": 2, "total_tokens": 1234, "unknown_jobs": 0, "unknown_attempts": 1},
            "total": {"ok": true, "jobs": 7, "total_tokens": 5678, "unknown_jobs": 1, "unknown_attempts": 2}
          },
          "codex": {
            "state": "ok", "failures": 0,
            "accounts": [{
              "alias": "C-legacy-pool-item", "unavailable": false,
              "groups": [{"name": "", "five_hour": {"remaining_percent": 80, "reset_at": "2026-11-22T13:00:00.000Z", "reset_text": ""}, "weekly": null, "other": []}]
            }]
          },
          "agy": {
            "state": "unavailable", "failures": 1,
            "accounts": [{"alias": "G-legacy-pool-item", "unavailable": true, "groups": []}]
          }
        }""".trimIndent()
        val usage = json.decodeFromString<ChatUsageResponse>(legacy)
        assertEquals("Asia/Shanghai", usage.timezone)
        assertEquals("2026-11-22", usage.day)
        assertTrue(usage.privileged)
        assertEquals(2, usage.usage.session?.jobs)
        assertEquals(1234L, usage.usage.session?.totalTokens)
        assertEquals(7, usage.usage.total?.jobs)
        assertEquals(5678L, usage.usage.total?.totalTokens)
        assertEquals("ok", usage.codex?.state)
        assertEquals("", usage.codex?.provider)
        assertEquals("unavailable", usage.codex?.windows?.fiveHour?.state)
        assertEquals("upstream_error", usage.codex?.windows?.fiveHour?.reason)
        assertNull(usage.codex?.windows?.fiveHour?.window)
        assertEquals("unavailable", usage.agy?.state)
        assertNull(usage.agy?.windows?.weekly?.window)
    }

    @Test
    fun decodesChatAndWikiFixtures() {
        val sources = json.decodeFromString<ChatSourcesResponse>(fixture("chat_sources.json"))
        assertEquals(3, sources.servers.first().id)
        assertEquals("Alice_CN", sources.servers.first().lastMessage?.sender)
        assertEquals("主城东门修好了", sources.servers.first().lastPreview)
        assertEquals(2, sources.qqGroups.size)
        assertEquals("123456789", sources.qqGroups.first().id)
        assertEquals("https://p.qlogo.cn/gh/123456789/123456789/100", sources.qqGroups.first().avatarUrl)
        assertEquals(420, sources.qqGroups.first().messageCount)
        assertEquals("wechat", sources.qqGroups[1].platform)
        assertEquals("https://img.igng.net/avatars/wx-group.webp", sources.qqGroups[1].avatarUrl)
        assertEquals("云萤", sources.qqGroups[1].persona?.label)
        assertEquals(1, sources.privateChats.size)
        assertEquals("-10001", sources.privateChats.first().id)
        assertTrue(sources.privateChats.first().isPrivate)

        val messages = json.decodeFromString<ChatLogsResponse>(fixture("chat_messages.json"))
        assertTrue(messages.hasMore)
        assertEquals("yunying", messages.persona?.id)
        val status = messages.yunyingStatus
        assertNotNull(status)
        assertTrue(status!!.available)
        assertTrue(status.xingqingMode)
        assertEquals("性情模式", status.summaryLabel)
        assertEquals(listOf("yunying", "xingqing"), status.activeModes.map { it.key })
        assertEquals("云萤", status.base?.label)
        assertEquals(true, status.chatModeEnabled)
        assertFalse(status.paused)
        assertEquals("lurk", status.activity?.wakeMode)
        assertEquals("自然潜水", status.activity?.wakeModeLabel)
        assertEquals("drive", status.mood?.profile)
        assertEquals("黏人", status.mood?.modeLabel)
        assertTrue(status.mood?.detailed == true)
        assertEquals(7, status.mood?.dimensions?.size)
        assertEquals("praise", status.mood?.recentEvents?.firstOrNull()?.name)
        assertEquals(1024, messages.senderProfiles["qq:10001"]?.igngId)
        assertEquals("https://q1.qlogo.cn/g?b=qq&nk=10001&s=100", messages.senderProfiles["qq:10001"]?.avatarUrl)
        assertEquals("https://img.igng.net/avatars/a.webp", messages.senderProfiles["qq:10001"]?.igngAvatarUrl)
        assertEquals("云萤 Pro", messages.senderProfiles["qq:10001"]?.badges?.firstOrNull()?.label)
        assertEquals("微信群友小陈", messages.senderProfiles["wechat:700000000000101"]?.platformNickname)
        assertEquals("https://wx.qlogo.cn/mmhead/ver_1/sample/0", messages.senderProfiles["wechat:700000000000101"]?.avatarUrl)
        assertEquals("/api/v1/mc/avatars/Alice_CN?size=64", messages.senderProfiles["player:alice_cn"]?.avatarUrl)
        val msg = messages.messages.first()
        assertEquals("qq-90001", msg.id)
        assertEquals("Alice", msg.player_name)
        assertTrue(msg.is_at_all)
        assertTrue(msg.has_forward)
        assertEquals("Bob", msg.replyTo?.senderName)
        assertEquals(2, msg.messageStructure.size)
        assertEquals("/api/v1/chat/media/qq-90001/0", msg.allAttachments.first().url)
        assertEquals("/api/v1/chat/media/qq-90001/0?variant=thumb", msg.allAttachments.first().thumbUrl)
        assertEquals("末影龙坐标 0, 64, 0", msg.allAttachments.first().ocrText)

        val forward = json.decodeFromString<ChatForwardResponse>(fixture("chat_forward.json"))
        assertEquals("qq-90001", forward.messageId)
        assertEquals(2, forward.resolvedNodes.size)
        assertEquals(2, forward.structure.first().children.size)
        assertEquals("Alice", forward.structure.first().children.first().nickname)
        assertEquals(1, forward.structure.first().children.first().attachments.first().index)
        assertEquals("/api/v1/chat/media/qq-90001/1", forward.structure.first().children.first().attachments.first().url)
        assertEquals("https://q1.qlogo.cn/g?b=qq&nk=10001&s=100", forward.senderProfiles["qq:10001"]?.avatarUrl)

        val wikiCatalog = json.decodeFromString<WikiCatalogResponse>(fixture("wiki_catalog.json"))
        assertEquals("IGNGmc", wikiCatalog.knowledgeBase?.slug)
        assertEquals(2, wikiCatalog.pages.size)
        assertEquals(10, wikiCatalog.pages.first().id)

        val wikiPage = json.decodeFromString<WikiPageResponse>(fixture("wiki_page.json"))
        assertEquals(11, wikiPage.page.id)
        assertEquals("新手入门", wikiPage.page.title)
        assertTrue(wikiPage.page.content.contains("新手入门"))
    }

    @Test
    fun decodesVaultHistorianNodesAndTrafficV1Payloads() {
        val vaultRaw = """
            {
              "data": [
                {
                  "group_key": "fp-1",
                  "material": "minecraft:netherite_pickaxe",
                  "material_name": "下界合金镐",
                  "display_name": "§b星辉镐",
                  "has_custom_name": true,
                  "total_amount": 2,
                  "entry_count": 2,
                  "enchantments": [{"id": "efficiency", "level": 5}],
                  "enchantment_labels": ["效率 V", "经验修补"]
                }
              ],
              "pagination": {"page": 1, "page_size": 30, "total": 1, "total_pages": 1},
              "meta": {"available": true, "truncated": false, "scanned": 2}
            }
        """.trimIndent()
        val vault = json.decodeFromString<VaultItemsResponse>(vaultRaw)
        assertTrue(vault.available)
        assertEquals("§b星辉镐", vault.groups.first().title)
        assertEquals(2, vault.groups.first().enchantmentLabels.size)

        val historianRaw = """
            {
              "role": "superadmin",
              "servers": [{"server_id": "srv_3", "server_name": "生存服"}],
              "items": [{"report_id": "rep-1", "server_id": "srv_3", "period_type": "weekly", "period_start": "2026-11-16", "status": "succeeded"}]
            }
        """.trimIndent()
        val historian = json.decodeFromString<HistorianListResponse>(historianRaw)
        assertEquals("生存服", historian.servers.first().serverName)
        assertEquals("rep-1", historian.items.first().id)

        val nodesRaw = """
            {
              "role": "superadmin",
              "generated_at": "2026-11-22T12:00:00Z",
              "servers": [
                {
                  "server_id": "srv_3",
                  "numeric_server_id": 3,
                  "server_name": "生存服",
                  "status": {"overall": "healthy", "liveness": "online", "performance": "healthy", "network": "healthy"},
                  "performance": {"tps": 19.9, "online_players": 12}
                }
              ]
            }
        """.trimIndent()
        val nodes = json.decodeFromString<AdminCurrentNodesResponse>(nodesRaw)
        assertEquals(1, nodes.servers.size)
        assertEquals(19.9, nodes.servers.first().performance?.tps ?: 0.0, 0.001)

        val trafficRaw = """
            {
              "role": "superadmin",
              "bucket_seconds": 1800,
              "source": "backend",
              "source_label": "后端流量",
              "totals": {"tx_bytes": 1048576, "rx_bytes": 2097152, "total_bytes": 3145728},
              "top_ips": [{"ip": "198.51.100.10", "tx_bytes": 1000, "rx_bytes": 2000, "total_bytes": 3000}]
            }
        """.trimIndent()
        val traffic = json.decodeFromString<TrafficAdminResponse>(trafficRaw)
        assertEquals(3145728L, traffic.totals.total)
        assertEquals("198.51.100.10", traffic.topIps.first().ip)
    }

    @Test
    fun resolvesArchivedAndRetiredMapModesCorrectly() {
        val archived = ServerSeasonDto(slug = "s2", state = "retired", mapMode = "archived", hasMap = true)
        assertTrue(archived.hasViewableMap)
        assertTrue(archived.isArchivedMap)
        assertFalse(archived.isSnapshotMap)

        val snapshot = ServerSeasonDto(slug = "s1", state = "retired", mapMode = "snapshot", hasMap = true)
        assertTrue(snapshot.hasViewableMap)
        assertFalse(snapshot.isArchivedMap)
        assertTrue(snapshot.isSnapshotMap)

        val retiredWithoutMap = ServerSeasonDto(slug = "s0", state = "retired", mapMode = "none", hasMap = false)
        assertFalse(retiredWithoutMap.hasViewableMap)
        assertFalse(retiredWithoutMap.isArchivedMap)
        assertFalse(retiredWithoutMap.isSnapshotMap)
    }

    @Test
    fun serializesTicketPatchAndAccessPolicyWithRequiredKeys() {
        val partialRaw = ApiClient.DefaultJson.encodeToString(
            UpdateTicketPayload.serializer(),
            UpdateTicketPayload(title = "修改后的标题"),
        )
        val partialObj = ApiClient.DefaultJson.parseToJsonElement(partialRaw).jsonObject
        assertEquals("修改后的标题", partialObj["title"]?.jsonPrimitive?.content)
        assertNull(partialObj["ticket_type"])
        assertNull(partialObj["targets"])
        assertNull(partialObj["access_policy"])

        val policyRaw = ApiClient.DefaultJson.encodeToString(
            UpdateTicketPayload.serializer(),
            UpdateTicketPayload(accessPolicy = TicketAccessPolicy()),
        )
        val policyObj = ApiClient.DefaultJson.parseToJsonElement(policyRaw).jsonObject["access_policy"]?.jsonObject
        assertNotNull(policyObj)
        for (action in listOf("view", "participate", "manage")) {
            val rule = policyObj?.get(action)?.jsonObject
            assertNotNull("Missing action $action", rule)
            assertEquals("mc.admin", rule?.get("group_code")?.jsonPrimitive?.content)
            assertNotNull("Missing target_group_enabled for $action", rule?.get("target_group_enabled"))
        }
        assertEquals("false", policyObj?.get("manage")?.jsonObject?.get("target_group_enabled")?.jsonPrimitive?.content)
    }
}
