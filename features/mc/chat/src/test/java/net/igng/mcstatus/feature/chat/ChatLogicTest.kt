package net.igng.mcstatus.feature.chat

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import net.igng.mcstatus.core.data.ChatAttachmentDto
import net.igng.mcstatus.core.data.ChatForwardChildDto
import net.igng.mcstatus.core.data.ChatGroupSourceDto
import net.igng.mcstatus.core.data.ChatLastMessageDto
import net.igng.mcstatus.core.data.ChatMessageDto
import net.igng.mcstatus.core.data.ChatPersonaDto
import net.igng.mcstatus.core.data.ChatQuotaSourceDto
import net.igng.mcstatus.core.data.ChatQuotaWindowDto
import net.igng.mcstatus.core.data.ChatQuotaWindowStatusDto
import net.igng.mcstatus.core.data.ChatQuotaWindowsDto
import net.igng.mcstatus.core.data.ChatUsageBreakdownDto
import net.igng.mcstatus.core.data.ChatUsageResponse
import net.igng.mcstatus.core.data.ChatUsageScopeDto
import net.igng.mcstatus.core.data.ChatYunyingStatusDto
import net.igng.mcstatus.core.data.ChatSenderBadgeDto
import net.igng.mcstatus.core.data.ChatSenderProfileDto
import net.igng.mcstatus.core.data.ChatServerSourceDto
import net.igng.mcstatus.core.data.ChatSourcesResponse
import net.igng.mcstatus.core.data.ChatStructurePartDto
import net.igng.core.model.SavedAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLogicTest {

    @Test
    fun unifiedSessionsSortByLatestAcrossAllPlatformsAndFilterByTabs() {
        val sources = ChatSourcesResponse(
            servers = listOf(
                ChatServerSourceDto(
                    serverId = "srv_3",
                    numericServerId = 3,
                    name = "生存服 S6",
                    lastMessageAt = "2026-11-22T12:10:00Z",
                    lastPreview = "§a主城修好了",
                    lastMessage = ChatLastMessageDto(sender = "Steve", content = "§a主城修好了", createdAt = "2026-11-22T12:10:00Z"),
                ),
            ),
            qqGroups = listOf(
                ChatGroupSourceDto(
                    id = "885647215",
                    name = "IGNG 1群",
                    platform = "qq",
                    lastMessageAt = "2026-11-22T12:00:00Z",
                    lastMessage = ChatLastMessageDto(sender = "Alice", content = "晚上打龙", createdAt = "2026-11-22T12:00:00Z"),
                ),
                ChatGroupSourceDto(
                    id = "700000000000101",
                    name = "IGNG 微信群",
                    platform = "wechat",
                    lastMessageAt = "2026-11-22T12:20:00Z",
                    lastMessage = ChatLastMessageDto(sender = "云萤", content = "收到啦", createdAt = "2026-11-22T12:20:00Z"),
                ),
            ),
            privateChats = listOf(
                ChatGroupSourceDto(
                    id = "-10001",
                    name = "Alice",
                    platform = "qq",
                    isPrivate = true,
                    lastMessageAt = "2026-11-22T11:30:00Z",
                ),
            ),
            authenticated = true,
        )

        val unified = buildUnifiedSessions(sources)
        assertEquals(4, unified.size)
        // Newest first: WeChat (12:20) -> MC (12:10) -> QQ Group (12:00) -> QQ Private (11:30)
        assertEquals(ChatSessionKind.WECHAT_GROUP, unified[0].kind)
        assertEquals(ChatSessionKind.MC_SERVER, unified[1].kind)
        assertEquals("Steve: 主城修好了", unified[1].formattedPreview)
        assertEquals(ChatSessionKind.QQ_GROUP, unified[2].kind)
        assertEquals(ChatSessionKind.QQ_PRIVATE, unified[3].kind)
        // Synthetic WeChat IDs are never exposed as displayNumber
        assertNull(unified[0].displayNumber)
        assertEquals("885647215", unified[2].displayNumber)

        assertEquals(4, filterSessions(unified, ChatSessionTab.ALL, "").size)
        assertEquals(2, filterSessions(unified, ChatSessionTab.QQ, "").size)
        assertEquals(1, filterSessions(unified, ChatSessionTab.WECHAT, "").size)
        assertEquals(1, filterSessions(unified, ChatSessionTab.MC, "").size)
        assertEquals(1, filterSessions(unified, ChatSessionTab.PRIVATE, "").size)
    }

    @Test
    fun timelineGroupsConsecutiveMessagesWithinFiveMinutesAndEmitsPatNotice() {
        val account = SavedAccount(userId = 1024L, username = "alice", nickname = "Alice", accessToken = "tok")
        val profiles = mapOf(
            "qq:10001" to ChatSenderProfileDto(
                bound = true,
                igngId = 1024,
                igngNickname = "Alice",
                badges = listOf(ChatSenderBadgeDto("pro", "云萤 Pro", "pro")),
            ),
        )
        val messages = listOf(
            ChatMessageDto(
                id = "qq-1",
                source = "qq",
                platform = "qq",
                groupId = "885647215",
                senderId = "10001",
                senderName = "Alice",
                content = "第一条",
                createdAt = "2026-11-22T12:00:00Z",
            ),
            ChatMessageDto(
                id = "qq-2",
                source = "qq",
                platform = "qq",
                groupId = "885647215",
                senderId = "10001",
                senderName = "Alice",
                content = "第二条",
                createdAt = "2026-11-22T12:02:00Z",
            ),
            ChatMessageDto(
                id = "qq-3",
                source = "qq",
                platform = "wechat",
                groupId = "700000000000101",
                senderId = "700000000000202",
                senderName = "Bob",
                content = "Bob 拍了拍 Alice",
                messageStructure = listOf(
                    ChatStructurePartDto(type = "card", cardType = "pat", title = "Bob 拍了拍 Alice"),
                ),
                createdAt = "2026-11-22T12:03:00Z",
            ),
            ChatMessageDto(
                id = "qq-4",
                source = "qq",
                platform = "qq",
                groupId = "885647215",
                senderId = "10001",
                senderName = "Alice",
                content = "十分钟后",
                createdAt = "2026-11-22T12:15:00Z",
            ),
        )

        val timeline = buildChatTimeline(messages, profiles, account, emptySet(), ZoneOffset.UTC)
        assertTrue(timeline[0] is ChatTimelineItem.DayHeader)
        val firstGroup = timeline[1] as ChatTimelineItem.MessageGroup
        assertEquals(2, firstGroup.messages.size)
        assertTrue(firstGroup.sender.isMine)
        assertTrue(timeline[2] is ChatTimelineItem.SystemNotice)
        assertEquals("Bob 拍了拍 Alice", (timeline[2] as ChatTimelineItem.SystemNotice).text)
        assertTrue(timeline[3] is ChatTimelineItem.TimeDivider)
        val secondGroup = timeline[4] as ChatTimelineItem.MessageGroup
        assertEquals(1, secondGroup.messages.size)
    }

    @Test
    fun extractMessageDisplayStripsPlaceholdersAndKeepsWeChatFallback() {
        val qqWithImage = ChatMessageDto(
            id = "qq-10",
            source = "qq",
            platform = "qq",
            content = "[图片] 看看这个 [文件: guide.pdf]",
            attachments = listOf(
                ChatAttachmentDto(index = 0, kind = "image", url = "/api/v1/chat/media/qq-10/0"),
                ChatAttachmentDto(index = 1, kind = "file", name = "guide.pdf", url = "/api/v1/chat/media/qq-10/1"),
            ),
        )
        val parsedQq = extractMessageDisplay(qqWithImage)
        assertEquals("看看这个", parsedQq.text)
        assertEquals(1, parsedQq.images.size)
        assertEquals(1, parsedQq.files.size)
        assertEquals(0, parsedQq.missingImages)

        val wechatNoMedia = ChatMessageDto(
            id = "qq-11",
            source = "qq",
            platform = "wechat",
            content = "[图片] 微信原图暂未落盘",
            attachments = emptyList(),
        )
        val parsedWx = extractMessageDisplay(wechatNoMedia)
        assertEquals("[图片] 微信原图暂未落盘", parsedWx.text)
        assertEquals(0, parsedWx.missingImages)
    }

    @Test
    fun anonymousMaskedQqNeverQueriesQlogoAndSafeUrlRejectsJavascript() {
        val maskedMsg = ChatMessageDto(
            id = "qq-20",
            source = "qq",
            platform = "qq",
            senderId = "12***89",
            senderName = "QQ 12***89",
            content = "hi",
        )
        val sender = resolveChatSender(maskedMsg, emptyMap(), activeAccount = null)
        assertNull(sender.avatarUrl)
        assertFalse(sender.isMine)

        assertNull(ChatPlatformRules.safeExternalUrl("javascript:alert(1)"))
        assertEquals("https://www.igng.net", ChatPlatformRules.safeExternalUrl("https://www.igng.net"))
        assertEquals("qq-90001", ChatPlatformRules.parseLocateMessageId("#90001", "qq"))
        assertEquals("42", ChatPlatformRules.parseLocateMessageId("#42", "server"))
    }

    @Test
    fun stripsMd5StickersEnglishPlaceholdersAndHumanizesHashedNames() {
        // WeChat image with md5 token and attachment strips raw English md5 text cleanly
        val wxWithImg = ChatMessageDto(
            id = "qq-30",
            source = "qq",
            platform = "wechat",
            content = "[图片 md5=61af10c689121897d1226702df40e766] 附言",
            attachments = listOf(
                ChatAttachmentDto(index = 0, kind = "image", url = "/api/v1/chat/media/qq-30/0"),
            ),
        )
        val parsedWxWithImg = extractMessageDisplay(wxWithImg)
        assertEquals("附言", parsedWxWithImg.text)
        assertEquals(1, parsedWxWithImg.images.size)
        assertEquals(0, parsedWxWithImg.missingImages)

        // WeChat image without extracted media humanizes md5 token into clean Chinese `[图片]`
        val wxMissingImg = ChatMessageDto(
            id = "qq-31",
            source = "qq",
            platform = "wechat",
            content = "[图片 md5=61af10c689121897d1226702df40e766]",
            attachments = emptyList(),
        )
        val parsedWxMissing = extractMessageDisplay(wxMissingImg)
        assertEquals("[图片]", parsedWxMissing.text)
        assertFalse(parsedWxMissing.text.contains("md5"))

        // English segment fallbacks and sticker/video/audio placeholders
        val engMedia = ChatMessageDto(
            id = "qq-32",
            source = "qq",
            platform = "qq",
            content = "[贴纸: 开心] [image] [video] [record] 说明",
            attachments = listOf(
                ChatAttachmentDto(index = 0, kind = "sticker", url = "/api/v1/chat/media/qq-32/0"),
                ChatAttachmentDto(index = 1, kind = "file", mimeType = "image/webp", url = "/api/v1/chat/media/qq-32/1"),
                ChatAttachmentDto(index = 2, kind = "video", url = "/api/v1/chat/media/qq-32/2"),
                ChatAttachmentDto(index = 3, kind = "voice", url = "/api/v1/chat/media/qq-32/3"),
            ),
        )
        val parsedEng = extractMessageDisplay(engMedia)
        assertEquals("说明", parsedEng.text)
        assertEquals(2, parsedEng.images.size)
        assertEquals(1, parsedEng.videos.size)
        assertEquals(1, parsedEng.audios.size)
        assertEquals(0, parsedEng.files.size)

        // Machine-generated hash filenames become friendly Chinese titles while real filenames stay
        assertEquals(
            "聊天图片",
            friendlyMediaDisplayName(
                "-2105710147_C56BF959425841EA94464B9E3A3A7660_348b7b5badc340d7a72d78ed81908f6a.webp",
                "聊天图片",
            ),
        )
        assertEquals("聊天图片", friendlyMediaDisplayName("face_277.webp", "聊天图片"))
        assertEquals("服务器必装材质.zip", friendlyMediaDisplayName("服务器必装材质.zip", "聊天文件"))
    }

    @Test
    fun resolvesMcFirstPartyAvatarProxyAndUpgradesHttpQlogo() {
        val mcMsg = ChatMessageDto(
            id = "mc-1",
            source = "server",
            platform = "mc",
            senderName = "Tianning",
            content = "hi",
        )
        val mcSender = resolveChatSender(mcMsg, emptyMap(), activeAccount = null)
        assertEquals("/api/v1/mc/avatars/Tianning?size=64", mcSender.avatarUrl)
        assertTrue(mcSender.fallbackAvatarUrls.any { it.contains("minotar.net") })
        assertTrue(mcSender.fallbackAvatarUrls.any { it.contains("mc-heads.net") })

        val wxMsg = ChatMessageDto(
            id = "qq-40",
            source = "qq",
            platform = "wechat",
            senderId = "700000000000202",
            senderName = "Bob",
            content = "hello",
        )
        val wxProfiles = mapOf(
            "wechat:700000000000202" to ChatSenderProfileDto(
                avatarUrl = "http://wx.qlogo.cn/mmhead/ver_1/abc/0",
            ),
        )
        val wxSender = resolveChatSender(wxMsg, wxProfiles, activeAccount = null)
        assertEquals("https://wx.qlogo.cn/mmhead/ver_1/abc/0", wxSender.avatarUrl)

        val sources = ChatSourcesResponse(
            qqGroups = listOf(
                ChatGroupSourceDto(id = "885647215", name = "IGNGmc1群", platform = "qq"),
            ),
        )
        val sessions = buildUnifiedSessions(sources)
        assertEquals("https://p.qlogo.cn/gh/885647215/885647215/100", sessions.first().avatarUrl)
    }

    @Test
    fun prioritizesPlatformNativeAvatarAndNativeNicknamePlanAIncludingForwards() {
        // Bound QQ user: QQ avatar FIRST (not site avatar), QQ group nickname FIRST, IGNG nickname as secondary
        val qqMsg = ChatMessageDto(
            id = "qq-50",
            source = "qq",
            platform = "qq",
            senderId = "1094950020",
            senderName = "群里的星河",
            content = "hello",
        )
        val profiles = mapOf(
            "qq:1094950020" to ChatSenderProfileDto(
                bound = true,
                igngId = 101,
                igngNickname = "IGNG星河",
                avatarUrl = "https://img.igng.net/avatars/site.webp",
            ),
            "wechat:700000000000202" to ChatSenderProfileDto(
                bound = true,
                igngId = 202,
                igngNickname = "IGNG小周",
                platformNickname = "微信小周",
                avatarUrl = "https://wx.qlogo.cn/mmhead/ver_1/zhou/0",
            ),
        )
        val qqSender = resolveChatSender(qqMsg, profiles, activeAccount = null)
        assertEquals("群里的星河", qqSender.displayName)
        assertEquals("IGNG: IGNG星河", qqSender.secondaryName)
        assertEquals("https://q1.qlogo.cn/g?b=qq&nk=1094950020&s=100", qqSender.avatarUrl)

        // WeChat user with empty message snapshot falls back to profile.platformNickname first
        val wxMsg = ChatMessageDto(
            id = "qq-51",
            source = "qq",
            platform = "wechat",
            senderId = "700000000000202",
            senderName = "",
            content = "hi",
        )
        val wxSender = resolveChatSender(wxMsg, profiles, activeAccount = null)
        assertEquals("微信小周", wxSender.displayName)
        assertEquals("IGNG: IGNG小周", wxSender.secondaryName)
        assertEquals("https://wx.qlogo.cn/mmhead/ver_1/zhou/0", wxSender.avatarUrl)

        // Forward child with numeric QQ placeholder resolves from profiles and uses QQ avatar
        val fwdChild = ChatForwardChildDto(senderId = "1094950020", nickname = "1094950020", content = "测试")
        val fwdSender = resolveForwardChildSender(fwdChild, profiles, defaultPlatform = "qq")
        assertEquals("IGNG星河", fwdSender.displayName)
        assertEquals("https://q1.qlogo.cn/g?b=qq&nk=1094950020&s=100", fwdSender.avatarUrl)

        // Anonymous forward child with masked senderId never queries qlogo
        val anonChild = ChatForwardChildDto(senderId = "109***20", nickname = "星河", content = "测试")
        val anonSender = resolveForwardChildSender(anonChild, emptyMap(), defaultPlatform = "qq")
        assertEquals("星河", anonSender.displayName)
        assertNull(anonSender.avatarUrl)
    }

    @Test
    fun parsesOffsetIsoTimestampsAndFormatsSessionAndDividerLabelsConsistently() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 11, 27)

        // +08:00 offset must equal the corresponding UTC instant (never corrupted by appending 'Z')
        val utcMs = parseIsoEpochMillis("2026-11-26T13:15:00Z")
        val offsetMs = parseIsoEpochMillis("2026-11-26T21:15:00+08:00")
        val spaceNaiveUtcMs = parseIsoEpochMillis("2026-11-26 13:15:00")
        assertTrue(utcMs > 0L)
        assertEquals(utcMs, offsetMs)
        assertEquals(utcMs, spaceNaiveUtcMs)
        assertEquals(0L, parseIsoEpochMillis("not-a-timestamp"))

        // Session list timestamps keep "昨天" for yesterday
        assertEquals("17:05", formatSessionTime("2026-11-27T09:05:00Z", shanghai, today))
        assertEquals("昨天", formatSessionTime("2026-11-26T13:15:00Z", shanghai, today))
        assertEquals("11/25", formatSessionTime("2026-11-25T13:15:00Z", shanghai, today))
        assertEquals("2025/12", formatSessionTime("2025-12-31T08:00:00Z", shanghai, today))

        // Time dividers carry day prefix for non-today messages so yesterday's 03:20/21:15 never looks like today
        assertEquals("17:05", formatTimeDividerLabel("2026-11-27T09:05:00Z", shanghai, today))
        assertEquals("昨天 21:15", formatTimeDividerLabel("2026-11-26T21:15:00+08:00", shanghai, today))
        assertEquals("昨天 03:20", formatTimeDividerLabel("2026-11-25T19:20:00Z", shanghai, today))
        assertEquals("11月25日 09:30", formatTimeDividerLabel("2026-11-25T01:30:00Z", shanghai, today))
    }

    @Test
    fun mergeChatMessagesMaintainsStrictOrderAndExtractsFallbackForEmptyBubbles() {
        val mixed = listOf(
            ChatMessageDto(id = "qq-3", source = "qq", content = "newest", createdAt = "2026-11-27T09:00:00Z"),
            ChatMessageDto(id = "qq-1", source = "qq", content = "missing ts", createdAt = null),
            ChatMessageDto(id = "qq-2", source = "qq", content = "offset", createdAt = "2026-11-26T21:15:00+08:00"),
        )
        val merged = mergeChatMessages(emptyList(), mixed, pruneWindow = false)
        assertEquals(listOf("qq-1", "qq-2", "qq-3"), merged.map { it.id })

        // Stripped-to-empty special structure never produces a blank invisible bubble
        val quoteOnlyLink = ChatMessageDto(
            id = "qq-60",
            source = "qq",
            platform = "qq",
            content = "[链接]",
            messageStructure = listOf(ChatStructurePartDto(type = "card", cardType = "quote", title = "Bob", description = "hi")),
        )
        val parsed = extractMessageDisplay(quoteOnlyLink)
        assertEquals("[链接]", parsed.text)

        val trulyEmpty = ChatMessageDto(
            id = "qq-61",
            source = "qq",
            platform = "qq",
            content = "",
            messageStructure = listOf(ChatStructurePartDto(type = "unknown")),
        )
        assertEquals("[暂不支持显示的消息]", extractMessageDisplay(trulyEmpty).text)
    }

    @Test
    fun patchChatSourcesAdvancesLatestMessageAndIgnoresOlderSnapshot() {
        val initial = ChatSourcesResponse(
            qqGroups = listOf(
                ChatGroupSourceDto(
                    id = "121183016",
                    name = "技术群",
                    platform = "qq",
                    lastMessageAt = "2026-11-26T12:00:00Z",
                    lastPreview = "旧消息",
                ),
            ),
        )
        val newerMsg = ChatMessageDto(
            id = "qq-999",
            source = "qq",
            platform = "qq",
            groupId = "121183016",
            senderName = "Alice",
            content = "刚刚的新消息",
            createdAt = "2026-11-27T09:00:00Z",
        )
        val updated = patchChatSourcesWithLatestMessage(
            sources = initial,
            source = "qq",
            targetId = "121183016",
            latest = newerMsg,
            persona = ChatPersonaDto(id = "yunying", label = "云萤"),
        )
        assertEquals("2026-11-27T09:00:00Z", updated.qqGroups.first().lastMessageAt)
        assertEquals("刚刚的新消息", updated.qqGroups.first().lastMessage?.content)
        assertEquals("云萤", updated.qqGroups.first().persona?.label)

        // Older message must not regress the cached latest timestamp
        val olderMsg = newerMsg.copy(id = "qq-100", content = "更早的消息", createdAt = "2026-11-25T09:00:00Z")
        val unchanged = patchChatSourcesWithLatestMessage(updated, "qq", "121183016", olderMsg, null)
        assertEquals("2026-11-27T09:00:00Z", unchanged.qqGroups.first().lastMessageAt)
    }

    @Test
    fun yunyingHeadlineDerivesFromUnifiedBaseAndXingqingModeIgnoringLegacyCatgirlSummary() {
        assertEquals(
            "云萤",
            yunyingStatusHeadline(
                ChatYunyingStatusDto(
                    available = true,
                    base = ChatPersonaDto(id = "yunying", label = "云萤"),
                    summaryLabel = "猫娘模式",
                    xingqingMode = false,
                ),
            ),
        )
        assertEquals(
            "性情模式",
            yunyingStatusHeadline(
                ChatYunyingStatusDto(
                    available = true,
                    base = ChatPersonaDto(id = "yunying", label = "云萤"),
                    summaryLabel = "猫娘·性情",
                    xingqingMode = true,
                ),
            ),
        )
        assertEquals("已暂停", yunyingStatusHeadline(ChatYunyingStatusDto(paused = true)))
        assertEquals("云萤", yunyingStatusHeadline(null, ChatPersonaDto(id = "yunying", label = "云萤")))
        assertEquals("云萤", yunyingStatusHeadline(null, null))
    }

    @Test
    fun chatUsageScopeAndQuotaFormattingKeepsZeroUnknownPartialAndUnavailableDistinct() {
        assertEquals("不可用（用量账本查询失败）", describeChatUsageScope(null))
        assertEquals("不可用（用量账本查询失败）", describeChatUsageScope(ChatUsageScopeDto(ok = false)))
        assertEquals("不可用（站点尚未提供全 bot 合计）", describeChatUsageTotal(null))
        assertEquals("不可用（用量账本查询失败）", describeChatUsageTotal(ChatUsageScopeDto(ok = false)))
        assertEquals("2 轮，34 tokens", describeChatUsageTotal(ChatUsageScopeDto(ok = true, jobs = 2, totalTokens = 34)))
        assertEquals("0 轮，0 tokens", describeChatUsageScope(ChatUsageScopeDto(ok = true)))
        assertEquals(
            "2 轮，1234 tokens（另有 1 次请求未上报用量，未计入）",
            describeChatUsageScope(ChatUsageScopeDto(ok = true, jobs = 2, totalTokens = 1234, unknownAttempts = 1)),
        )
        assertEquals(
            "3 轮，50 tokens（另有 2 轮未上报用量，未计入）",
            describeChatUsageScope(ChatUsageScopeDto(ok = true, jobs = 3, totalTokens = 50, unknownJobs = 2)),
        )
        assertEquals("80%", formatChatUsagePercent(80.0))
        assertEquals("94.45%", formatChatUsagePercent(94.45))
        assertEquals("未知", formatChatUsagePercent(Double.NaN))

        val reset = ChatQuotaWindowDto(remainingPercent = 80.0, resetAt = "2026-11-22T13:00:00Z")
        assertEquals("11-22 21:00", formatChatQuotaReset(reset))
        assertEquals("约 1 天", formatChatQuotaReset(ChatQuotaWindowDto(resetText = "约 1 天")))
        assertEquals("未知", formatChatQuotaReset(null))
        assertEquals("5小时：剩余 80%（重置 11-22 21:00）", describeChatQuotaWindowStatus("5小时", ChatQuotaWindowStatusDto(state = "ok", reason = "ok", window = reset)))
        assertEquals(
            "5小时：不可用（运行时额度端点返回重定向）",
            describeChatQuotaWindowStatus("5小时", ChatQuotaWindowStatusDto(state = "unavailable", reason = "runtime_redirect")),
        )
        assertEquals(
            "每周：不可用（官方只读未提供该窗口）",
            describeChatQuotaWindowStatus("每周", ChatQuotaWindowStatusDto(state = "unavailable", reason = "window_missing")),
        )

        assertEquals(
            "Codex 运行时账号：不可用（未配置 Bot 运行时额度来源）",
            describeChatQuotaSource("Codex 运行时账号", ChatQuotaSourceDto(provider = "codex", state = "unconfigured", reason = "runtime_source_unconfigured")),
        )
        assertEquals(
            "AGY Gemini 运行时账号：不可用（官方只读额度查询失败）",
            describeChatQuotaSource("AGY Gemini 运行时账号", ChatQuotaSourceDto(provider = "agy", state = "unavailable", reason = "upstream_error")),
        )
        assertEquals(
            "AGY Gemini 运行时账号：不可用（当前 Bot 运行引擎未使用该 provider）",
            describeChatQuotaSource("AGY Gemini 运行时账号", ChatQuotaSourceDto(provider = "agy", state = "unavailable", reason = "provider_not_active")),
        )

        val codex = ChatQuotaSourceDto(
            provider = "codex",
            state = "ok",
            reason = "ok",
            windows = ChatQuotaWindowsDto(
                fiveHour = ChatQuotaWindowStatusDto(
                    state = "ok", reason = "ok",
                    window = ChatQuotaWindowDto(remainingPercent = 80.0, resetAt = "2026-11-22T13:00:00Z"),
                ),
                weekly = ChatQuotaWindowStatusDto(
                    state = "ok", reason = "ok",
                    window = ChatQuotaWindowDto(remainingPercent = 40.0, resetText = "3天"),
                ),
            ),
        )
        val summary = describeChatQuotaSource("Codex 运行时账号", codex)
        assertEquals("Codex 运行时账号：5小时：剩余 80%（重置 11-22 21:00）；每周：剩余 40%（重置 3天）", summary)
        assertTrue(summary.contains("账号池") == false && summary.contains("C-") == false)

        val agy = describeChatQuotaSource(
            "AGY Gemini 运行时账号",
            ChatQuotaSourceDto(
                provider = "agy",
                state = "ok",
                reason = "ok",
                groupName = "Gemini Models",
                windows = ChatQuotaWindowsDto(
                    fiveHour = ChatQuotaWindowStatusDto(state = "unavailable", reason = "window_missing"),
                    weekly = ChatQuotaWindowStatusDto(
                        state = "ok", reason = "ok",
                        window = ChatQuotaWindowDto(remainingPercent = 94.45, resetAt = "2026-11-24T06:04:43Z"),
                    ),
                ),
            ),
        )
        assertEquals(
            "AGY Gemini 运行时账号 · Gemini Models：5小时：不可用（官方只读未提供该窗口）；每周：剩余 94.45%（重置 11-24 14:04）",
            agy,
        )
    }

    @Test
    fun groupAndPrivateUsageDetailsRenderSameSectionsRegardlessOfPrivilegedFlag() {
        val response = ChatUsageResponse(
            timezone = "Asia/Shanghai",
            day = "2026-12-18",
            conversationType = "group",
            privileged = false,
            usage = ChatUsageBreakdownDto(
                session = ChatUsageScopeDto(ok = true, jobs = 2, totalTokens = 1234, unknownAttempts = 1),
                total = ChatUsageScopeDto(ok = true, jobs = 7, totalTokens = 5678, unknownJobs = 2),
            ),
            codex = ChatQuotaSourceDto(
                provider = "codex",
                state = "ok",
                reason = "ok",
                windows = ChatQuotaWindowsDto(
                    fiveHour = ChatQuotaWindowStatusDto(
                        state = "ok", reason = "ok",
                        window = ChatQuotaWindowDto(remainingPercent = 80.0, resetAt = "2026-11-22T13:00:00Z"),
                    ),
                    weekly = ChatQuotaWindowStatusDto(
                        state = "ok", reason = "ok",
                        window = ChatQuotaWindowDto(remainingPercent = 40.0, resetText = "3天"),
                    ),
                ),
            ),
            agy = ChatQuotaSourceDto(provider = "agy", state = "unconfigured", reason = "runtime_source_unconfigured"),
        )
        val group = chatUsageSectionText(response, isPrivate = false)
        assertEquals("当前群会话今日消耗：2 轮，1234 tokens（另有 1 次请求未上报用量，未计入）", group.session)
        assertEquals("全 bot 聊天模块今日：7 轮，5678 tokens（另有 2 轮未上报用量，未计入）", group.total)
        assertEquals("Codex 运行时账号：5小时：剩余 80%（重置 11-22 21:00）；每周：剩余 40%（重置 3天）", group.codex)
        assertEquals("AGY Gemini 运行时账号：不可用（未配置 Bot 运行时额度来源）", group.agy)
        assertTrue(group.codex.contains("AGY") == false && !group.codex.contains("email"))

        // Admin/private and ordinary/group callers receive the same sections;
        // the legacy privileged flag is ignored for display.
        val sameForAdmin = chatUsageSectionText(response.copy(privileged = true), isPrivate = false)
        assertEquals(group, sameForAdmin)
        val private = chatUsageSectionText(response.copy(privileged = false), isPrivate = true)
        assertEquals("当前私聊会话今日消耗：2 轮，1234 tokens（另有 1 次请求未上报用量，未计入）", private.session)
        assertEquals(group.total, private.total)
        assertEquals(group.codex, private.codex)
        assertEquals(group.agy, private.agy)

        // Old site shape (accounts/groups only, no windows): new client must not
        // show pool content or crash; quota defaults to unavailable while daily
        // usage still renders normally.
        val legacySiteQuota = ChatQuotaSourceDto(state = "ok", provider = "", reason = "upstream_error")
        val legacyQuotaText = describeChatQuotaSource("Codex 运行时账号", legacySiteQuota)
        assertEquals("Codex 运行时账号：5小时：不可用（官方只读额度查询失败）；每周：不可用（官方只读额度查询失败）", legacyQuotaText)
        assertTrue(legacyQuotaText.contains("账号池") == false && legacyQuotaText.contains("C-") == false)

        // Old site response without total/quota fields still fails closed with a reason.
        val oldSite = chatUsageSectionText(
            ChatUsageResponse(
                timezone = "Asia/Shanghai",
                day = "2026-12-18",
                conversationType = "group",
                usage = ChatUsageBreakdownDto(session = ChatUsageScopeDto(ok = true, jobs = 1, totalTokens = 5)),
            ),
            isPrivate = false,
        )
        assertEquals("全 bot 聊天模块今日：不可用（站点尚未提供全 bot 合计）", oldSite.total)
        assertEquals("Codex 运行时账号：不可用（未配置 Bot 运行时额度来源）", oldSite.codex)
    }
}
