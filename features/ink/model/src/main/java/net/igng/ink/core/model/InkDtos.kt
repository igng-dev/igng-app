package net.igng.ink.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// -----------------------------------------------------------------------------
// Bootstrap & Common Metadata
// -----------------------------------------------------------------------------

@Serializable
data class InkBootstrapDto(
    @SerialName("api_version") val apiVersion: String = "1.23",
    @SerialName("contract_version") val contractVersion: String = "1.23.0",
    @SerialName("server_time") val serverTime: String = "",
    val urls: InkBootstrapUrlsDto = InkBootstrapUrlsDto(),
    @SerialName("report_reasons") val reportReasons: List<InkReportReasonDto> = emptyList(),
    @SerialName("appeal_grounds") val appealGrounds: List<InkAppealGroundDto> = emptyList(),
    val viewer: InkBootstrapViewerDto = InkBootstrapViewerDto(),
)

@Serializable
data class InkBootstrapUrlsDto(
    @SerialName("api_base_url") val apiBaseUrl: String = InkSiteEndpoints.DEFAULT_API_BASE_URL,
    @SerialName("sso_base_url") val ssoBaseUrl: String = InkSiteEndpoints.DEFAULT_SSO_BASE_URL,
    @SerialName("ink_web_url") val inkWebUrl: String = InkSiteEndpoints.DEFAULT_INK_WEB_BASE_URL,
    @SerialName("bbs_dash_url") val bbsDashUrl: String = InkSiteEndpoints.DEFAULT_BBS_DASH_BASE_URL,
)

@Serializable
data class InkReportReasonDto(
    val code: String = "",
    val title: String = "",
    val description: String = "",
    val severity: Int = 0,
)

@Serializable
data class InkAppealGroundDto(
    val code: String = "",
    val label: String = "",
)

@Serializable
data class InkBootstrapViewerDto(
    val authenticated: Boolean = false,
    val user: InkViewerUserDto? = null,
    @SerialName("following_authors_count") val followingAuthorsCount: Int = 0,
    @SerialName("shelf_updates_count") val shelfUpdatesCount: Int = 0,
)

@Serializable
data class InkViewerUserDto(
    val id: String = "",
    @SerialName("numeric_id") val numericId: Int = 0,
    val username: String = "",
    val nickname: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
) {
    val displayName: String get() = nickname.ifBlank { username.ifBlank { "用户" } }
}

@Serializable
data class InkAuthorBriefDto(
    val id: Int = 0,
    val username: String = "",
    val nickname: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
) {
    val displayName: String get() = nickname.ifBlank { username.ifBlank { "匿名作者" } }
}

@Serializable
data class InkRatingSummaryDto(
    val average: Double? = null,
    val count: Int = 0,
)

@Serializable
data class InkWorkStatsDto(
    @SerialName("total_readers") val totalReaders: Int = 0,
    @SerialName("weekly_readers") val weeklyReaders: Int = 0,
    @SerialName("shelf_count") val shelfCount: Int = 0,
)

@Serializable
data class InkMediaMetaDto(
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("mime_type") val mimeType: String? = null,
) {
    val aspectRatio: Float?
        get() = if (width > 0 && height > 0) (width.toFloat() / height.toFloat()).coerceIn(0.2f, 5f) else null
}

@Serializable
data class InkMediaDeliveryDto(
    val mode: String = "",
    val url: String? = null,
    val cacheable: Boolean = false,
    val transport: String? = null,
    val display: String? = null,
    @SerialName("access_generation") val accessGeneration: Long? = null,
    val generation: Long? = null,
    @SerialName("warning_challenge") val warningChallenge: String? = null,
    @SerialName("warning_message") val warningMessage: String? = null,
) {
    val permitsOffline: Boolean
        get() = cacheable && display == "IMAGE" && !url.isNullOrBlank()
}

// -----------------------------------------------------------------------------
// Discovery: Works, Recommendations, Tags, Authors
// -----------------------------------------------------------------------------

@Serializable
data class InkWorkMetadataDto(
    val title: String = "",
    val description: String = "",
    @SerialName("cover_id") val coverId: String? = null,
    @SerialName("ai_level") val aiLevel: String? = null,
    @SerialName("ai_outline_mode") val aiOutlineMode: String? = null,
    @SerialName("ai_visual_mode") val aiVisualMode: String? = null,
    @SerialName("ai_declaration") val aiDeclaration: String = "",
    val license: String = "",
    @SerialName("license_note") val licenseNote: String = "",
    @SerialName("material_repo") val materialRepo: String = "",
    val completion: String = "SERIAL",
    val tags: List<String> = emptyList(),
    @SerialName("gallery_format") val galleryFormat: String? = null,
    val characters: List<InkCharacterDto> = emptyList(),
    val lore: List<InkLoreEntryDto> = emptyList(),
)

@Serializable
data class InkCoverResponseDto(
    @SerialName("viewer_id") val viewerId: Long? = null,
    @SerialName("edition_version") val editionVersion: Int? = null,
    val visibility: String? = null,
    val favorite: Boolean? = null,
    val limited: Boolean? = null,
    @SerialName("cover_delivery") val coverDelivery: InkMediaDeliveryDto? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
)

@Serializable
data class InkWorkSummaryDto(
    val id: Int = 0,
    val type: String = "MANUSCRIPT",
    val visibility: String = "PUBLIC",
    @SerialName("is_owner") val isOwner: Boolean = false,
    @SerialName("edition_version") val editionVersion: Int = 0,
    val metadata: InkWorkMetadataDto = InkWorkMetadataDto(),
    @SerialName("ai_level") val aiLevel: String? = null,
    val author: InkAuthorBriefDto = InkAuthorBriefDto(),
    val rating: InkRatingSummaryDto = InkRatingSummaryDto(),
    val stats: InkWorkStatsDto = InkWorkStatsDto(),
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("node_count") val nodeCount: Int = 0,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("cover_delivery") val coverDelivery: InkMediaDeliveryDto? = null,
    val available: Boolean = true,
    val limited: Boolean = false,
    val recommendable: Boolean = false,
) {
    val canRecommend: Boolean
        get() = available && recommendable && visibility == "PUBLIC" && !limited && coverDelivery?.display != "WARN_IMAGE"
    val isGallery: Boolean get() = type == "GALLERY"
    val title: String get() = metadata.title.ifBlank { "未命名作品" }
}

@Serializable
data class InkWorksListDto(
    val works: List<InkWorkSummaryDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class InkRecommendEntryDto(
    val id: Int = 0,
    val type: String = "MANUSCRIPT",
    val title: String = "",
    val description: String = "",
    @SerialName("cover_url") val coverUrl: String? = null,
    val author: InkAuthorBriefDto = InkAuthorBriefDto(),
    val rating: InkRatingSummaryDto = InkRatingSummaryDto(),
    val completion: String = "SERIAL",
    val tags: List<String> = emptyList(),
    val reason: String? = null,
) {
    val isGallery: Boolean get() = type == "GALLERY"
}

@Serializable
data class InkRecommendResponseDto(
    val entries: List<InkRecommendEntryDto> = emptyList(),
)

@Serializable
data class InkTagItemDto(
    val id: Int = 0,
    val name: String = "",
    val normalized: String = "",
    val count: Int = 0,
)

@Serializable
data class InkTagsResponseDto(
    val tags: List<InkTagItemDto> = emptyList(),
)

@Serializable
data class InkAuthorPageDto(
    val author: InkAuthorBriefDto = InkAuthorBriefDto(),
    val followers: Int = 0,
    val following: Boolean = false,
    val works: List<InkWorkSummaryDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class InkFollowToggleResponseDto(
    val following: Boolean = false,
)

@Serializable
data class InkFollowingAuthorLatestWorkDto(
    val id: Int = 0,
    val type: String = "MANUSCRIPT",
    val title: String = "",
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class InkFollowingAuthorItemDto(
    val id: Int = 0,
    val username: String = "",
    val nickname: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("works_count") val worksCount: Int = 0,
    @SerialName("followed_at") val followedAt: String? = null,
    @SerialName("latest_work") val latestWork: InkFollowingAuthorLatestWorkDto? = null,
) {
    val displayName: String get() = nickname.ifBlank { username.ifBlank { "作者" } }
}

@Serializable
data class InkFollowingAuthorsDto(
    val authors: List<InkFollowingAuthorItemDto> = emptyList(),
)

// -----------------------------------------------------------------------------
// Personal Library, Reading Progress, & 30-Day Reading Stats
// -----------------------------------------------------------------------------

@Serializable
data class InkShelfWorkRefDto(
    val id: Int = 0,
    val type: String = "MANUSCRIPT",
    val title: String = "",
    val status: String = "PUBLISHED",
    val visibility: String = "PUBLIC",
    @SerialName("edition_version") val editionVersion: Int = 0,
    val available: Boolean = true,
    @SerialName("access_state") val accessState: String = "AVAILABLE",
    @SerialName("status_reason") val statusReason: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val author: InkAuthorBriefDto? = null,
    @SerialName("node_count") val nodeCount: Int = 0,
    @SerialName("first_node_id") val firstNodeId: String? = null,
    @SerialName("cover_delivery") val coverDelivery: InkMediaDeliveryDto? = null,
    val limited: Boolean = false,
    val recommendable: Boolean = false,
) {
    val isGallery: Boolean get() = type == "GALLERY"
}

@Serializable
data class InkLibraryProgressDto(
    val work: InkShelfWorkRefDto = InkShelfWorkRefDto(),
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("read_node_id") val readNodeId: String? = null,
    @SerialName("node_title") val nodeTitle: String? = null,
    @SerialName("node_index") val nodeIndex: Int? = null,
    @SerialName("node_total") val nodeTotal: Int? = null,
    val seconds: Int = 0,
    @SerialName("completed_node_count") val completedNodeCount: Int = 0,
    @SerialName("is_finished") val isFinished: Boolean = false,
    @SerialName("is_caught_up") val isCaughtUp: Boolean = false,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    @SerialName("last_read_at") val lastReadAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val targetNodeId: String? get() = readNodeId ?: nodeId ?: work.firstNodeId
    val progressRatio: Float?
        get() = if (nodeIndex != null && nodeTotal != null && nodeTotal > 0) {
            (nodeIndex.toFloat() / nodeTotal.toFloat()).coerceIn(0f, 1f)
        } else null
}

@Serializable
data class InkLibraryFavoriteDto(
    val id: Int = 0,
    val type: String = "MANUSCRIPT",
    val title: String = "",
    val status: String = "PUBLISHED",
    val visibility: String = "PUBLIC",
    @SerialName("edition_version") val editionVersion: Int = 0,
    val available: Boolean = true,
    @SerialName("access_state") val accessState: String = "AVAILABLE",
    @SerialName("status_reason") val statusReason: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val author: InkAuthorBriefDto? = null,
    @SerialName("node_count") val nodeCount: Int = 0,
    @SerialName("first_node_id") val firstNodeId: String? = null,
    @SerialName("read_node_id") val readNodeId: String? = null,
    @SerialName("has_progress") val hasProgress: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("seen_at") val seenAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("has_update") val hasUpdate: Boolean = false,
    @SerialName("cover_delivery") val coverDelivery: InkMediaDeliveryDto? = null,
    @SerialName("is_owner") val isOwner: Boolean = false,
    val limited: Boolean = false,
    val recommendable: Boolean = false,
) {
    val isGallery: Boolean get() = type == "GALLERY"
    val targetNodeId: String? get() = readNodeId ?: firstNodeId
    val progressNodeId: String? get() = readNodeId?.takeIf { hasProgress && it.isNotBlank() }
}

@Serializable
data class InkFollowingUpdateDto(
    val id: Int = 0,
    val title: String = "",
    val visibility: String = "PUBLIC",
    @SerialName("updated_at") val updatedAt: String? = null,
    val author: InkAuthorBriefDto = InkAuthorBriefDto(),
)

@Serializable
data class InkLibraryDto(
    val progress: List<InkLibraryProgressDto> = emptyList(),
    val favorites: List<InkLibraryFavoriteDto> = emptyList(),
    @SerialName("following_updates") val followingUpdates: List<InkFollowingUpdateDto> = emptyList(),
    @SerialName("personal_works") val personalWorks: List<InkLibraryFavoriteDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
) {
    fun personalBooks(owned: Boolean): List<InkLibraryFavoriteDto> =
        personalWorks.filter { it.available && it.isOwner == owned }

    /** A local pending position must not resurrect a book the server has revoked. */
    private val unavailableIds: Set<Int> by lazy {
        buildSet {
            favorites.forEach { if (!it.available) add(it.id) }
            personalWorks.forEach { if (!it.available) add(it.id) }
            progress.forEach { if (!it.work.available) add(it.work.id) }
        }
    }

    fun allowsResume(workId: Int): Boolean = workId !in unavailableIds
}

@Serializable
data class InkReadingStatsSummaryDto(
    @SerialName("today_seconds") val todaySeconds: Int = 0,
    @SerialName("week_seconds") val weekSeconds: Int = 0,
    @SerialName("streak_days") val streakDays: Int = 0,
    @SerialName("lifetime_ink_seconds") val lifetimeInkSeconds: Int = 0,
    @SerialName("works_read_count") val worksReadCount: Int = 0,
    @SerialName("completed_chapters") val completedChapters: Int = 0,
)

@Serializable
data class InkReadingStatsBreakdownDto(
    @SerialName("ink_novel") val inkNovel: Int = 0,
    @SerialName("ink_gallery") val inkGallery: Int = 0,
    val bbs: Int = 0,
)

@Serializable
data class InkReadingDailyBarDto(
    val date: String = "",
    @SerialName("total_seconds") val totalSeconds: Int = 0,
    @SerialName("ink_novel") val inkNovel: Int = 0,
    @SerialName("ink_gallery") val inkGallery: Int = 0,
    val bbs: Int = 0,
)

@Serializable
data class InkLibraryStatsDto(
    val summary: InkReadingStatsSummaryDto = InkReadingStatsSummaryDto(),
    val breakdown: InkReadingStatsBreakdownDto = InkReadingStatsBreakdownDto(),
    val daily: List<InkReadingDailyBarDto> = emptyList(),
)

// -----------------------------------------------------------------------------
// Work Detail, Directory, Supplemental Characters & Lore
// -----------------------------------------------------------------------------

@Serializable
data class InkNodePublicationDto(
    val category: String = "MAIN",
    val number: String? = null,
)

@Serializable
data class InkDirectoryNodeDto(
    val id: String = "",
    val space: String = "BODY",
    val kind: String = "CHAPTER",
    @SerialName("parent_id") val parentId: String? = null,
    val name: String = "",
    val order: Int = 0,
    val publication: InkNodePublicationDto? = null,
    val chars: Int? = null,
    @SerialName("image_count") val imageCount: Int? = null,
)

@Serializable
data class InkNodeReviewStatusDto(
    val level: String = "PASSED",
    val reason: String? = null,
    @SerialName("access_state") val accessState: String? = null,
)

@Serializable
data class InkChapterProgressDto(
    @SerialName("max_coverage") val maxCoverage: Int = 0,
    @SerialName("active_seconds") val activeSeconds: Int = 0,
    val completed: Boolean = false,
    @SerialName("last_read_at") val lastReadAt: String? = null,
)

@Serializable
data class InkWorkRightsDto(
    val license: String = "",
    val note: String = "",
    @SerialName("agreement_version") val agreementVersion: String? = null,
    @SerialName("accepted_at") val acceptedAt: String? = null,
)

@Serializable
data class InkReadingPositionDto(
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("block_id") val blockId: String? = null,
    val offset: Double = 0.0,
)

@Serializable
data class InkReadingQualificationDto(
    val qualified: Boolean = false,
    val read: Double = 0.0,
    val total: Double = 0.0,
    val percent: Double = 0.0,
    @SerialName("required_coverage") val requiredCoverage: Double = 0.0,
    @SerialName("required_seconds") val requiredSeconds: Int = 30,
    val seconds: Int = 0,
    @SerialName("online_seconds") val onlineSeconds: Int = 0,
    @SerialName("offline_seconds") val offlineSeconds: Int = 0,
    @SerialName("credited_offline_seconds") val creditedOfflineSeconds: Int = 0,
    @SerialName("min_online_seconds") val minOnlineSeconds: Int = 0,
)

@Serializable
data class InkCharacterIllustrationDto(
    val id: String = "",
    val locked: Boolean = false,
    @SerialName("media_id") val mediaId: String? = null,
    val title: String? = null,
    val caption: String? = null,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class InkHiddenEntryDto(
    val id: String = "",
    val locked: Boolean = false,
    val body: String? = null,
)

@Serializable
data class InkCharacterDto(
    val id: String = "",
    val name: String = "",
    val role: String = "OTHER",
    val aliases: List<String> = emptyList(),
    val summary: String = "",
    @SerialName("media_id") val mediaId: String? = null,
    @SerialName("cover_width") val coverWidth: Int? = null,
    @SerialName("cover_height") val coverHeight: Int? = null,
    val illustrations: List<InkCharacterIllustrationDto> = emptyList(),
    @SerialName("hidden_entries") val hiddenEntries: List<InkHiddenEntryDto> = emptyList(),
)

@Serializable
data class InkLoreContentDto(
    val id: String = "",
    val locked: Boolean = false,
    val title: String? = null,
    val body: String? = null,
    @SerialName("total_illustrations") val totalIllustrations: Int = 0,
    val illustrations: List<InkCharacterIllustrationDto> = emptyList(),
)

@Serializable
data class InkLoreEntryDto(
    val id: String = "",
    val locked: Boolean = false,
    val name: String? = null,
    val category: String? = null,
    @SerialName("total_contents") val totalContents: Int = 0,
    val contents: List<InkLoreContentDto> = emptyList(),
)

@Serializable
data class InkSupplementalWarningDto(
    val id: String,
    val name: String? = null,
    val kind: String? = null,
    @SerialName("warning_challenge") val warningChallenge: String? = null,
    @SerialName("warning_message") val warningMessage: String? = null,
)

@Serializable
data class InkWorkDetailDto(
    val id: Int = 0,
    val type: String = "MANUSCRIPT",
    val visibility: String = "PUBLIC",
    @SerialName("is_owner") val isOwner: Boolean = false,
    @SerialName("edition_version") val editionVersion: Int = 1,
    @SerialName("revision_id") val revisionId: Int = 1,
    val metadata: InkWorkMetadataDto = InkWorkMetadataDto(),
    @SerialName("media_meta") val mediaMeta: Map<String, InkMediaMetaDto> = emptyMap(),
    @SerialName("media_delivery") val mediaDelivery: Map<String, InkMediaDeliveryDto> = emptyMap(),
    @SerialName("media_urls") val mediaUrls: Map<String, String> = emptyMap(),
    @SerialName("supplemental_position") val supplementalPosition: String? = null,
    @SerialName("ai_level") val aiLevel: String? = null,
    val nodes: List<InkDirectoryNodeDto> = emptyList(),
    val reviews: Map<String, InkNodeReviewStatusDto> = emptyMap(),
    val moderation: InkNodeReviewStatusDto = InkNodeReviewStatusDto("NORMAL", null),
    @SerialName("reading_sequence") val readingSequence: List<String> = emptyList(),
    @SerialName("directory_sequence") val directorySequence: List<String> = emptyList(),
    val rights: InkWorkRightsDto = InkWorkRightsDto(),
    @SerialName("submitted_at") val submittedAt: String? = null,
    val author: InkAuthorBriefDto = InkAuthorBriefDto(),
    val rating: InkRatingSummaryDto = InkRatingSummaryDto(),
    val stats: InkWorkStatsDto = InkWorkStatsDto(),
    @SerialName("chapter_progress") val chapterProgress: Map<String, InkChapterProgressDto> = emptyMap(),
    val favorite: Boolean = false,
    @SerialName("cover_url") val coverUrl: String? = null,
    val position: InkReadingPositionDto? = null,
    val reading: InkReadingQualificationDto? = null,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    @SerialName("is_caught_up") val isCaughtUp: Boolean = false,
    val limited: Boolean = false,
    @SerialName("access_state") val accessState: String? = null,
    @SerialName("warning_challenge") val warningChallenge: String? = null,
    @SerialName("warning_message") val warningMessage: String? = null,
    @SerialName("supplemental_warnings") val supplementalWarnings: List<InkSupplementalWarningDto> = emptyList(),
    @SerialName("supplemental_limited") val supplementalLimited: Boolean = false,
    @SerialName("offline_allowed") val offlineAllowed: Boolean = false,
    @SerialName("protected_offline_until") val protectedOfflineUntil: Long? = null,
    @SerialName("shelf_warning") val shelfWarning: Boolean = false,
    @SerialName("cover_delivery") val coverDelivery: InkMediaDeliveryDto? = null,
    @kotlinx.serialization.Transient val fromDownload: Boolean = false,
) {
    val requiresWarning: Boolean
        get() = accessState?.let { it != "ALLOW" } ?: (limited || moderation.level == "LIMITED")
    val needsShelfConfirmation: Boolean
        get() = !favorite && (shelfWarning || requiresWarning || limited || moderation.level == "LIMITED" ||
            coverDelivery?.display == "WARN_IMAGE" || supplementalLimited || supplementalWarnings.isNotEmpty() ||
            mediaDelivery.values.any { it.display == "WARN_IMAGE" } || reviews.values.any { it.level == "LIMITED" })

    // A private download grant never authorizes shared preview, automatic caching or excerpts.
    val permitsProtectedOffline: Boolean
        get() = (protectedOfflineUntil ?: 0L) > System.currentTimeMillis() / 1000L &&
            accessState == "ALLOW" && warningChallenge == null && moderation.level !in setOf("BANNED", "HIDDEN")

    val permitsOffline: Boolean
        get() = if (protectedOfflineUntil != null) permitsProtectedOffline
            else offlineAllowed && permitsOnlinePreview && (coverDelivery == null || coverDelivery.display == "IMAGE")
    val canOpenDownloadSheet: Boolean
        get() = fromDownload || permitsOffline

    val permitsOnlinePreview: Boolean
        get() = visibility == "PUBLIC" && !supplementalLimited && supplementalWarnings.isEmpty() &&
            accessState == "ALLOW" && !limited && warningChallenge == null &&
            mediaDelivery.values.none { it.warningChallenge != null } &&
            moderation.level !in setOf("LIMITED", "BANNED", "HIDDEN")

    /** This only guides automatic navigation. The chapter response remains authoritative. */
    fun needsChapterPrompt(id: String): Boolean {
        var current = id
        val seen = mutableSetOf<String>()
        while (current.isNotBlank()) {
            if (!seen.add(current)) return true
            val review = reviews[current]
            if (review?.accessState == "WARNING" ||
                (review?.level == "LIMITED" && review.accessState != "ALLOW")) return true
            current = nodes.firstOrNull { it.id == current }?.parentId.orEmpty()
        }
        return false
    }

    fun mayKeepExcerpt(nodeId: String): Boolean =
        reviews[nodeId]?.level == "PASSED" && canPreviewNode(nodeId)

    /** Old bookmarks and cloud results may predate a withdrawal or a warning. */
    fun visibleBookmarks(entries: List<InkBookmarkDto>): List<InkBookmarkDto> {
        if (entries.isEmpty() || accessState != "ALLOW" || requiresWarning) return emptyList()
        val byId = nodes.associateBy { it.id }
        return entries.mapNotNull { entry ->
            if (entry.workId != id || entry.nodeId.isBlank()) return@mapNotNull null
            var current = entry.nodeId
            val seen = mutableSetOf<String>()
            var keep = permitsOnlinePreview
            while (current.isNotBlank()) {
                if (!seen.add(current)) return@mapNotNull null
                val node = byId[current] ?: return@mapNotNull null
                val review = reviews[current]
                if (review?.level in setOf("HIDDEN", "BANNED") ||
                    review?.accessState == "WARNING" ||
                    (review?.level == "LIMITED" && review.accessState != "ALLOW")) return@mapNotNull null
                if (review?.level != "PASSED") keep = false
                current = node.parentId.orEmpty()
            }
            if (keep) entry else entry.copy(excerpt = "")
        }
    }

    fun canDownloadNode(id: String): Boolean = permitsOffline && allowsPath(id, permitsProtectedOffline)

    /** Only for reading an existing copy. Download grants govern writes, never stored bytes. */
    fun canReadDownloadedNode(chapter: InkNodeDetailDto): Boolean =
        accessState == "ALLOW" && warningChallenge == null && moderation.level !in setOf("BANNED", "HIDDEN") &&
            (favorite || (!limited && !chapter.limited && chapter.review.level != "LIMITED")) &&
            editionVersion == chapter.editionVersion && chapter.permitsDownload(protectedDownload = true) &&
            allowsPath(chapter.node.id, protectedDownload = favorite)

    fun canPreviewNode(id: String): Boolean = permitsOnlinePreview && allowsPath(id, false)

    private fun allowsPath(id: String, protectedDownload: Boolean): Boolean {
        if (id.isBlank()) return false
        val seen = mutableSetOf<String>()
        var current = id
        while (current.isNotBlank()) {
            val review = reviews[current]
            if (!seen.add(current) || review?.accessState?.let { it != "ALLOW" } == true ||
                review?.level in setOf("BANNED", "HIDDEN") ||
                (review?.level == "LIMITED" && (!protectedDownload || review.accessState != "ALLOW"))) return false
            val entry = nodes.firstOrNull { it.id == current } ?: return false
            current = entry.parentId.orEmpty()
        }
        return true
    }

    val isGallery: Boolean get() = type == "GALLERY"
    val title: String get() = metadata.title.ifBlank { "未命名作品" }

    /**
     * Ordered readable chapters (novels) or episodes (comics) derived from `readingSequence`
     * with safe fallback when `readingSequence` is absent.
     */
    fun readableDirectoryNodes(): List<InkDirectoryNodeDto> {
        val map = nodes.associateBy { it.id }
        return if (readingSequence.isNotEmpty()) {
            readingSequence.mapNotNull { map[it] }.filter { it.kind != "VOLUME" }
        } else {
            nodes.filter { node ->
                node.kind != "VOLUME" &&
                    if (isGallery) {
                        node.kind == "FOLDER" || (node.kind == "IMAGE" && node.parentId.isNullOrBlank())
                    } else {
                        node.kind != "FOLDER"
                    }
            }.sortedBy { it.order }
        }
    }

    /** A gallery downloads whole episodes. IMAGE children are pages, never separate tasks. */
    fun downloadPageCounts(): Map<String, Int> {
        val pages = nodes.asSequence()
            .filter { it.space == "BODY" && it.kind == "IMAGE" && it.parentId != null }
            .distinctBy { it.id }.groupingBy { it.parentId }.eachCount()
        return readableDirectoryNodes().associate { node ->
            node.id to when {
                node.kind == "IMAGE" -> 1
                else -> pages[node.id] ?: (node.imageCount ?: 0).coerceAtLeast(0)
            }
        }
    }

    /**
     * Resolves a chapter/episode/comic-page `nodeId` to its readable chapter/episode ID.
     * For comics, server progress stores `IMAGE` page IDs (`pg_...`) whose `parentId` is the episode (`ep_...`).
     */
    fun resolveEpisodeNodeId(rawNodeId: String?): String? {
        val clean = rawNodeId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val readable = readableDirectoryNodes()
        if (readable.any { it.id == clean }) return clean
        val matched = nodes.firstOrNull { it.id == clean }
        if (matched != null && !matched.parentId.isNullOrBlank() && readable.any { it.id == matched.parentId }) {
            return matched.parentId
        }
        return clean
    }

    /**
     * Extracts the specific comic page ID (`pg_...`) when `rawNodeId` points to an `IMAGE` node
     * nested inside a comic episode `FOLDER`.
     */
    fun resolveComicPageId(rawNodeId: String?): String? {
        if (!isGallery) return null
        val clean = rawNodeId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val matched = nodes.firstOrNull { it.id == clean } ?: return null
        return if (matched.kind == "IMAGE" && !matched.parentId.isNullOrBlank()) matched.id else null
    }

    /**
     * Resolves only URLs supplied by the work-scoped `media_delivery` or `media_urls`.
     */
    fun resolveMediaUrl(mediaId: String?, endpoints: InkSiteEndpoints): String? {
        val clean = mediaId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (requiresWarning) return null
        val delivery = mediaDelivery[clean] ?: mediaDelivery[clean.removePrefix("med_")]
        if (delivery?.display == "UNAVAILABLE" || delivery?.display == "WARN_IMAGE") return null
        val direct = if (delivery != null) delivery.url else mediaUrls[clean]
        return direct?.let { endpoints.resolveMediaUrl(it, id) }
    }
}

// -----------------------------------------------------------------------------
// Reader Node Content (Body Format v2 + Comic Pages + Heartbeat)
// -----------------------------------------------------------------------------

@Serializable
data class InkTextMarksDto(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val color: String? = null,
    val font: String? = null,
)

@Serializable
data class InkTextRunDto(
    val text: String = "",
    val marks: InkTextMarksDto? = null,
)

@Serializable
data class InkBodyBlockDto(
    val id: String = "",
    val type: String = "text", // text | image | divider
    val style: String? = null, // null | heading | quote
    val level: Int? = null,    // 2 | 3 when style == heading
    val runs: List<InkTextRunDto> = emptyList(),
    @SerialName("media_id") val mediaId: String? = null,
    val caption: String? = null,
    val alt: String? = null,
) {
    fun plainText(): String = runs.joinToString(separator = "") { it.text }
}

@Serializable
data class InkNodePayloadDto(
    val id: String = "",
    val space: String = "BODY",
    val kind: String = "CHAPTER",
    @SerialName("parent_id") val parentId: String? = null,
    val name: String = "",
    @SerialName("format_version") val formatVersion: Int = 1,
    val publication: InkNodePublicationDto? = null,
    val blocks: List<InkBodyBlockDto> = emptyList(),
)

@Serializable
data class InkComicPageDto(
    val id: String = "",
    val name: String = "",
    @SerialName("media_id") val mediaId: String = "",
    val caption: String? = null,
    val alt: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val url: String? = null,
)

@Serializable
data class InkReadingUnitDto(
    val id: String = "",
    @SerialName("block_id") val blockId: String? = null,
    @SerialName("node_id") val nodeId: String? = null,
    val weight: Double = 1.0,
)

@Serializable
data class InkNodeCommentCountsDto(
    val chapter: Int = 0,
    val blocks: Map<String, Int> = emptyMap(),
    val images: Map<String, Int> = emptyMap(),
)

@Serializable
data class InkNodeDetailDto(
    @SerialName("edition_version") val editionVersion: Int = 1,
    @SerialName("revision_id") val revisionId: Int = 1,
    @SerialName("redirect_node_id") val redirectNodeId: String? = null,
    @SerialName("page_id") val pageId: String? = null,
    val node: InkNodePayloadDto = InkNodePayloadDto(),
    val review: InkNodeReviewStatusDto = InkNodeReviewStatusDto("PASSED", null),
    val pages: List<InkComicPageDto> = emptyList(),
    val units: List<InkReadingUnitDto> = emptyList(),
    @SerialName("comment_counts") val commentCounts: InkNodeCommentCountsDto = InkNodeCommentCountsDto(),
    @SerialName("media_meta") val mediaMeta: Map<String, InkMediaMetaDto> = emptyMap(),
    @SerialName("media_delivery") val mediaDelivery: Map<String, InkMediaDeliveryDto> = emptyMap(),
    @SerialName("media_urls") val mediaUrls: Map<String, String> = emptyMap(),
    val previous: String? = null,
    val next: String? = null,
    val limited: Boolean = false,
    @SerialName("access_state") val accessState: String? = null,
    @SerialName("warning_challenge") val warningChallenge: String? = null,
    @SerialName("warning_message") val warningMessage: String? = null,
    @kotlinx.serialization.Transient val fromDownload: Boolean = false,
) {
    val requiresWarning: Boolean
        get() = accessState?.let { it != "ALLOW" } ?: (limited || review.level == "LIMITED")
    val permitsOffline: Boolean
        get() = accessState == "ALLOW" && !limited && warningChallenge == null &&
            mediaDelivery.values.none { it.warningChallenge != null } &&
            review.level !in setOf("LIMITED", "BANNED", "HIDDEN")

    fun permitsDownload(protectedDownload: Boolean): Boolean =
        if (!protectedDownload) permitsOffline
        else accessState == "ALLOW" && warningChallenge == null && review.level !in setOf("BANNED", "HIDDEN") &&
            (review.accessState == null || review.accessState == "ALLOW") &&
            mediaDelivery.values.none { it.warningChallenge != null }

    fun resolvePageUrl(workId: Int, page: InkComicPageDto, endpoints: InkSiteEndpoints): String? {
        if (requiresWarning) return null
        if (mediaDelivery.isNotEmpty() || mediaUrls.isNotEmpty()) {
            return resolveMediaUrl(workId, page.mediaId, endpoints)
        }
        // Legacy payloads may carry only a page URL. Respect the same controlled gateway.
        return endpoints.resolveMediaUrl(page.url, workId)?.takeIf {
            it.startsWith(endpoints.apiV1Base + "/ink/works/$workId/media/")
        }
    }

    fun resolveMediaUrl(workId: Int, mediaId: String, endpoints: InkSiteEndpoints): String? {
        val clean = mediaId.trim()
        if (clean.isEmpty()) return null
        if (requiresWarning) return null
        val delivery = mediaDelivery[clean] ?: mediaDelivery[clean.removePrefix("med_")]
        if (delivery?.display == "UNAVAILABLE" || delivery?.display == "WARN_IMAGE") return null
        val direct = if (delivery != null) delivery.url else mediaUrls[clean]
        return direct?.let { endpoints.resolveMediaUrl(it, workId) }
    }
}

@Serializable
data class InkNodesBatchDto(
    @SerialName("edition_version") val editionVersion: Int = 1,
    @SerialName("revision_id") val revisionId: Int = 1,
    val total: Int = 0,
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_offset") val nextOffset: Int? = null,
    val nodes: Map<String, InkNodeDetailDto> = emptyMap(),
    @SerialName("media_meta") val mediaMeta: Map<String, InkMediaMetaDto> = emptyMap(),
    @SerialName("media_delivery") val mediaDelivery: Map<String, InkMediaDeliveryDto> = emptyMap(),
    @SerialName("media_urls") val mediaUrls: Map<String, String> = emptyMap(),
)

@Serializable
data class InkReaderBundleDto(
    val work: InkWorkDetailDto = InkWorkDetailDto(),
    val node: InkNodeDetailDto? = null,
    @SerialName("resolved_node_id") val resolvedNodeId: String? = null,
    val bookmarks: List<InkBookmarkDto> = emptyList(),
)

@Serializable
data class InkReadingOpenDto(
    val id: String = "",
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("edition_version") val editionVersion: Int? = null,
    @SerialName("revision_id") val revisionId: Int? = null,
    val sequence: Int = 0,
    @SerialName("server_time_ms") val serverTimeMs: Long? = null,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val position: InkReadingPositionDto? = null,
    val reading: InkReadingQualificationDto? = null,
) {
    val resolvedSessionId: String get() = sessionId?.ifBlank { null } ?: id
}

@Serializable
data class InkReadingHeartbeatResponseDto(
    val ok: Boolean = true,
    val duplicate: Boolean = false,
    val sequence: Int = 0,
    @SerialName("server_time_ms") val serverTimeMs: Long? = null,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val reading: InkReadingQualificationDto? = null,
)

// -----------------------------------------------------------------------------
// Reading Progress v2 (CanonicalLocator, Sync, Batch, Conflict & SSE)
// -----------------------------------------------------------------------------

@Serializable
data class InkTextQuoteDto(
    val prefix: String = "",
    val exact: String = "",
)

@Serializable
data class InkCanonicalLocatorDto(
    val schema: Int = 2,
    val kind: String = "novel",
    @SerialName("node_id") val nodeId: String = "",
    @SerialName("episode_id") val episodeId: String? = null,
    @SerialName("page_id") val pageId: String? = null,
    @SerialName("page_index") val pageIndex: Int? = null,
    @SerialName("page_fraction") val pageFraction: Double? = null,
    @SerialName("spread_end_page_id") val spreadEndPageId: String? = null,
    @SerialName("block_id") val blockId: String? = null,
    @SerialName("char_offset") val charOffset: Int? = null,
    @SerialName("block_fraction") val blockFraction: Double? = null,
    @SerialName("text_quote") val textQuote: InkTextQuoteDto? = null,
    @SerialName("chapter_progress") val chapterProgress: Double = 0.0,
    @SerialName("book_progress") val bookProgress: Double = 0.0,
) {
    val effectiveEpisodeId: String
        get() = if (kind == "comic") {
            episodeId?.takeIf { it.isNotBlank() } ?: nodeId
        } else {
            nodeId
        }

    val effectiveOffset: Double
        get() = if (kind == "comic") {
            (pageFraction ?: 0.0).coerceIn(0.0, 1.0)
        } else {
            (blockFraction ?: 0.0).coerceIn(0.0, 1.0)
        }

    fun toLegacyPosition(): InkReadingPositionDto = InkReadingPositionDto(
        nodeId = if (kind == "comic") (pageId?.takeIf { it.isNotBlank() } ?: nodeId) else nodeId,
        blockId = if (kind == "comic") null else blockId?.takeIf { it.isNotBlank() },
        offset = effectiveOffset,
    )
}

@Serializable
data class InkDeviceSummaryDto(
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("device_name") val deviceName: String = "",
    val platform: String = "unknown",
)

@Serializable
data class InkOtherActiveDeviceDto(
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("device_name") val deviceName: String = "",
    val platform: String = "unknown",
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    val intent: String = "LINEAR_READ",
    val locator: InkCanonicalLocatorDto? = null,
    @SerialName("calibrated_at") val calibratedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class InkReadingConflictDto(
    val reason: String = "DIVERGENT_INTENT",
    val local: InkCanonicalLocatorDto? = null,
    val remote: InkCanonicalLocatorDto? = null,
    @SerialName("remote_device_id") val remoteDeviceId: String? = null,
    @SerialName("remote_device_name") val remoteDeviceName: String = "",
    @SerialName("remote_cursor_seq") val remoteCursorSeq: Long = 0L,
    @SerialName("remote_epoch") val remoteEpoch: Int = 1,
    @SerialName("remote_updated_at") val remoteUpdatedAt: String? = null,
)

@Serializable
data class InkReadingStateDto(
    @SerialName("work_id") val workId: Int = 0,
    @SerialName("edition_version") val editionVersion: Int = 0,
    @SerialName("server_time_ms") val serverTimeMs: Long = 0L,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val position: InkReadingPositionDto? = null,
    @SerialName("last_device") val lastDevice: InkDeviceSummaryDto? = null,
    @SerialName("last_intent") val lastIntent: String = "LINEAR_READ",
    @SerialName("last_read_at") val lastReadAt: String? = null,
    @SerialName("history_cleared_at") val historyClearedAt: String? = null,
    @SerialName("hidden_from_history") val hiddenFromHistory: Boolean = false,
    @SerialName("other_active_devices") val otherActiveDevices: List<InkOtherActiveDeviceDto> = emptyList(),
    val reading: InkReadingQualificationDto? = null,
)

@Serializable
data class InkChapterDeltaRequest(
    @SerialName("node_id") val nodeId: String,
    @SerialName("max_coverage") val maxCoverage: Int = 0,
    @SerialName("active_seconds") val activeSeconds: Int = 0,
    val completed: Boolean = false,
)

@Serializable
data class InkReadingSyncMetricsRequest(
    @SerialName("active_ms") val activeMs: Long = 0L,
    @SerialName("page_turns") val pageTurns: Int = 0,
    val offline: Boolean = false,
)

@Serializable
data class InkReadingSyncTimingRequest(
    @SerialName("calibrated_at_ms") val calibratedAtMs: Long,
    @SerialName("clock_confidence") val clockConfidence: String = "HIGH",
)

@Serializable
data class InkReadingSyncRequest(
    @SerialName("op_id") val opId: String? = null,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String? = null,
    val platform: String = "android",
    @SerialName("mutation_seq") val mutationSeq: Long = 0L,
    @SerialName("edition_version") val editionVersion: Int = 0,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("base_cursor_seq") val baseCursorSeq: Long = 0L,
    @SerialName("base_locator") val baseLocator: InkCanonicalLocatorDto? = null,
    @SerialName("local_changed") val localChanged: Boolean = true,
    val intent: String = "LINEAR_READ",
    val locator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val metrics: InkReadingSyncMetricsRequest = InkReadingSyncMetricsRequest(),
    val timing: InkReadingSyncTimingRequest? = null,
    @SerialName("chapter_deltas") val chapterDeltas: List<InkChapterDeltaRequest> = emptyList(),
)

@Serializable
data class InkReadingSyncBatchItemRequest(
    @SerialName("work_id") val workId: Int,
    @SerialName("op_id") val opId: String? = null,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String? = null,
    val platform: String = "android",
    @SerialName("mutation_seq") val mutationSeq: Long = 0L,
    @SerialName("edition_version") val editionVersion: Int = 0,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("base_cursor_seq") val baseCursorSeq: Long = 0L,
    @SerialName("base_locator") val baseLocator: InkCanonicalLocatorDto? = null,
    @SerialName("local_changed") val localChanged: Boolean = true,
    val intent: String = "LINEAR_READ",
    val locator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val metrics: InkReadingSyncMetricsRequest = InkReadingSyncMetricsRequest(),
    val timing: InkReadingSyncTimingRequest? = null,
    @SerialName("chapter_deltas") val chapterDeltas: List<InkChapterDeltaRequest> = emptyList(),
)

@Serializable
data class InkReadingSyncBatchRequest(
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String? = null,
    val platform: String = "android",
    val items: List<InkReadingSyncBatchItemRequest> = emptyList(),
)

@Serializable
data class InkReadingSyncResponseDto(
    @SerialName("work_id") val workId: Int = 0,
    @SerialName("edition_version") val editionVersion: Int = 0,
    @SerialName("server_time_ms") val serverTimeMs: Long = 0L,
    val status: String = "ACCEPTED",
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val position: InkReadingPositionDto? = null,
    @SerialName("last_device") val lastDevice: InkDeviceSummaryDto? = null,
    val winner: String? = null,
    val silent: Boolean = true,
    @SerialName("keep_local_view") val keepLocalView: Boolean = false,
    @SerialName("undo_locator") val undoLocator: InkCanonicalLocatorDto? = null,
    val conflict: InkReadingConflictDto? = null,
    @SerialName("audited_offline_seconds") val auditedOfflineSeconds: Int = 0,
    @SerialName("unlocked_characters") val unlockedCharacters: List<String> = emptyList(),
    val reading: InkReadingQualificationDto? = null,
    val replayed: Boolean = false,
    val error: String? = null,
)

@Serializable
data class InkReadingSyncBatchResponseDto(
    @SerialName("server_time_ms") val serverTimeMs: Long = 0L,
    val results: List<InkReadingSyncResponseDto> = emptyList(),
)

@Serializable
data class InkReadingResolveRequest(
    val action: String,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String? = null,
    val platform: String = "android",
    @SerialName("ack_cursor_seq") val ackCursorSeq: Long? = null,
    val locator: InkCanonicalLocatorDto? = null,
)

@Serializable
data class InkReadingResolveResponseDto(
    @SerialName("work_id") val workId: Int = 0,
    val action: String = "",
    @SerialName("server_time_ms") val serverTimeMs: Long = 0L,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    val position: InkReadingPositionDto? = null,
)

@Serializable
data class InkReadingSseEventDto(
    val type: String = "cursor_updated",
    @SerialName("work_id") val workId: Int = 0,
    @SerialName("cursor_seq") val cursorSeq: Long = 0L,
    @SerialName("reading_epoch") val readingEpoch: Int = 1,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String = "",
    val platform: String = "unknown",
    val intent: String = "LINEAR_READ",
    @SerialName("active_locator") val activeLocator: InkCanonicalLocatorDto? = null,
    @SerialName("furthest_locator") val furthestLocator: InkCanonicalLocatorDto? = null,
    @SerialName("server_time_ms") val serverTimeMs: Long = 0L,
)

@Serializable
data class InkFavoriteResponseDto(
    val favorite: Boolean = false,
)

@Serializable
data class InkOkResponseDto(
    val ok: Boolean = true,
)

// -----------------------------------------------------------------------------
// Comments, Ratings, Essays, Material Repo, Appeals
// -----------------------------------------------------------------------------

@Serializable
data class InkCommentCountsDto(
    val likes: Int = 0,
)

@Serializable
data class InkCommentMediaDto(
    val id: String = "",
    val url: String = "",
)

@Serializable
data class InkOwnRatingDto(
    val id: Int? = null,
    val score: Int? = null,
    val text: String? = null,
    val spoiler: Boolean = false,
    @SerialName("spoiler_source") val spoilerSource: String = "NONE",
    @SerialName("spoiler_status") val spoilerStatus: String = "NONE",
    val status: String? = null,
    val reason: String? = null,
)

@Serializable
data class InkCommentItemDto(
    val id: Int = 0,
    @SerialName("work_id") val workId: Int = 0,
    @SerialName("target_type") val targetType: String = "WORK",
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("block_id") val blockId: String? = null,
    @SerialName("parent_id") val parentId: Int? = null,
    @SerialName("root_id") val rootId: Int? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val status: String = "APPROVED",
    val text: String? = null,
    val spoiler: Boolean = false,
    @SerialName("spoiler_source") val spoilerSource: String = "NONE",
    @SerialName("spoiler_status") val spoilerStatus: String = "NONE",
    @SerialName("is_own") val isOwn: Boolean = false,
    @SerialName("is_author") val isAuthor: Boolean = false,
    @SerialName("rating_id") val ratingId: Int? = null,
    val score: Int? = null,
    val redacted: Boolean = false,
    @SerialName("redacted_reason") val redactedReason: String? = null,
    @SerialName("inherited_spoiler") val inheritedSpoiler: Boolean = false,
    val folded: Boolean = false,
    val user: InkAuthorBriefDto? = null,
    val media: List<InkCommentMediaDto> = emptyList(),
    val counts: InkCommentCountsDto = InkCommentCountsDto(),
    val liked: Boolean = false,
    @SerialName("original_changed") val originalChanged: Boolean = false,
    /** Frozen original paragraph/image context; populated when the anchored block has since changed. */
    val context: String? = null,
    val replies: List<InkCommentItemDto> = emptyList(),
    @SerialName("hidden_reply_count") val hiddenReplyCount: Int = 0,
)

@Serializable
data class InkCommentsResponseDto(
    val comments: List<InkCommentItemDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("hidden_spoiler_count") val hiddenSpoilerCount: Int = 0,
    @SerialName("include_spoilers") val includeSpoilers: Boolean = false,
    @SerialName("is_work_owner") val isWorkOwner: Boolean = false,
    val mine: InkOwnRatingDto? = null,
)

@Serializable
data class InkCommentLikeResponseDto(
    val liked: Boolean = false,
    val likes: Int? = null,
)

@Serializable
data class InkRatingSubmitResponseDto(
    val id: Int = 0,
    val status: String = "PENDING",
    val spoiler: Boolean = false,
)

@Serializable
data class InkEssaySummaryDto(
    val id: Int = 0,
    @SerialName("work_id") val workId: Int = 0,
    val title: String = "",
    val excerpt: String? = null,
    val summary: String? = null,
    val scope: String = "WORK",
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("target_name") val targetName: String? = null,
    val position: Int? = null,
    val limited: Boolean = false,
    val moderation: InkNodeReviewStatusDto? = null,
    val pinned: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val normalizedScope: String get() = scope.trim().uppercase()
    val resolvedExcerpt: String?
        get() = excerpt?.trim()?.takeIf { it.isNotEmpty() }
            ?: summary?.trim()?.takeIf { it.isNotEmpty() }
}

@Serializable
data class InkEssaysResponseDto(
    val essays: List<InkEssaySummaryDto> = emptyList(),
    @SerialName("work_type") val workType: String? = null,
    @SerialName("unit_label") val unitLabel: String? = null,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class InkEssayDetailDto(
    val id: Int = 0,
    @SerialName("work_id") val workId: Int = 0,
    val title: String = "",
    val markdown: String = "",
    val content: String? = null,
    val excerpt: String? = null,
    val scope: String = "WORK",
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("target_name") val targetName: String? = null,
    @SerialName("work_type") val workType: String? = null,
    @SerialName("unit_label") val unitLabel: String? = null,
    val limited: Boolean = false,
    val moderation: InkNodeReviewStatusDto? = null,
    val pinned: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("media_delivery") val mediaDelivery: Map<String, InkMediaDeliveryDto> = emptyMap(),
    @SerialName("media_urls") val mediaUrls: Map<String, String> = emptyMap(),
    @SerialName("access_state") val accessState: String? = null,
    @SerialName("warning_challenge") val warningChallenge: String? = null,
    @SerialName("warning_message") val warningMessage: String? = null,
) {
    val requiresWarning: Boolean
        get() = accessState?.let { it != "ALLOW" } ?: (limited || moderation?.level == "LIMITED")
    val normalizedScope: String get() = scope.trim().uppercase()
    val resolvedBody: String get() = markdown.ifBlank { content.orEmpty() }

    fun resolveAttachment(raw: String, endpoints: InkSiteEndpoints): String {
        val id = Regex("(?:/i/|/p/|/media/(?:med_)?)([a-fA-F0-9]{32})").find(raw)?.groupValues?.get(1)?.lowercase()
            ?: return endpoints.resolveMediaUrl(raw) ?: raw
        val delivery = mediaDelivery[id]
        val url = if (delivery != null) delivery.url else mediaUrls[id]
        return if (requiresWarning || delivery?.display == "UNAVAILABLE") "about:blank#unavailable"
        else endpoints.resolveMediaUrl(url) ?: "about:blank#unavailable"
    }
}

@Serializable
data class InkMaterialRepoInfoDto(
    val provider: String = "",
    val owner: String = "",
    val name: String = "",
    val branch: String = "main",
    val label: String = "",
    val url: String = "",
)

@Serializable
data class InkMaterialRepoEntryDto(
    val path: String = "",
    val name: String = "",
    val type: String = "file", // dir | file
    val kind: String = "other", // markdown | image | text | other | dir
    @SerialName("kind_label") val kindLabel: String? = null,
    val size: Long = 0L,
    val previewable: Boolean = false,
    @SerialName("too_large") val tooLarge: Boolean = false,
    @SerialName("blob_url") val blobUrl: String? = null,
    @SerialName("raw_external_url") val rawExternalUrl: String? = null,
)

@Serializable
data class InkMaterialRepoTreeDto(
    val repo: InkMaterialRepoInfoDto = InkMaterialRepoInfoDto(),
    val entries: List<InkMaterialRepoEntryDto> = emptyList(),
    val truncated: Boolean = false,
)

@Serializable
data class InkMaterialRepoFileDto(
    val path: String = "",
    val name: String = "",
    val kind: String = "text",
    val content: String = "",
    val size: Long = 0L,
    @SerialName("blob_url") val blobUrl: String? = null,
)

@Serializable
data class InkAppealRecordDto(
    val id: Int = 0,
    val status: String = "PENDING",
    val reason: String = "",
    val decision: String? = null,
    @SerialName("decision_reason") val decisionReason: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class InkModeratedItemDto(
    val id: Int = 0,
    @SerialName("work_id") val workId: Int = 0,
    @SerialName("work_title") val workTitle: String = "",
    val text: String = "",
    val score: Int? = null,
    val status: String = "REJECTED",
    val folded: Boolean = false,
    val reason: String? = null,
    val clause: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val appeals: List<InkAppealRecordDto> = emptyList(),
    @SerialName("can_appeal") val canAppeal: Boolean = false,
)

@Serializable
data class InkMyModerationDto(
    val comments: List<InkModeratedItemDto> = emptyList(),
    val ratings: List<InkModeratedItemDto> = emptyList(),
)

// -----------------------------------------------------------------------------
// Reader Bookmarks (Cloud-synced + Guest local fallback)
// -----------------------------------------------------------------------------

@Serializable
data class InkBookmarkDto(
    val id: Long = 0L,
    @SerialName("work_id") val workId: Int = 0,
    @SerialName("node_id") val nodeId: String = "",
    @SerialName("block_id") val blockId: String? = null,
    @SerialName("char_offset") val charOffset: Int = 0,
    @SerialName("page_id") val pageId: String? = null,
    @SerialName("page_index") val pageIndex: Int? = null,
    @SerialName("progress_ratio") val progressRatio: Double = 0.0,
    @SerialName("chapter_title") val chapterTitle: String = "",
    val excerpt: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val localOnly: Boolean = false,
)

@Serializable
data class InkBookmarksResponseDto(
    val bookmarks: List<InkBookmarkDto> = emptyList(),
)

@Serializable
data class InkCreateBookmarkRequest(
    @SerialName("node_id") val nodeId: String,
    @SerialName("block_id") val blockId: String? = null,
    @SerialName("char_offset") val charOffset: Int = 0,
    @SerialName("page_id") val pageId: String? = null,
    @SerialName("page_index") val pageIndex: Int? = null,
    @SerialName("progress_ratio") val progressRatio: Double = 0.0,
    @SerialName("chapter_title") val chapterTitle: String = "",
    val excerpt: String = "",
)

@Serializable
data class InkCreateBookmarkResponseDto(
    val bookmark: InkBookmarkDto = InkBookmarkDto(),
    val created: Boolean = true,
)

// -----------------------------------------------------------------------------
// Request DTOs
// -----------------------------------------------------------------------------

@Serializable
data class InkFavoriteRequest(
    val favorite: Boolean,
    @SerialName("confirm_limited") val confirmLimited: Boolean? = null,
)

@Serializable
data class InkFollowAuthorRequest(val follow: Boolean)

@Serializable
data class InkVisibleRangeRequest(
    val id: String,
    val start: Double,
    val end: Double,
)

@Serializable
data class InkReadingHeartbeatRequest(
    @SerialName("session_id") val sessionId: String,
    @SerialName("edition_version") val editionVersion: Int? = null,
    val sequence: Int,
    val active: Boolean = true,
    @SerialName("active_seconds") val activeSeconds: Double,
    @SerialName("lease_only") val leaseOnly: Boolean? = null,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String? = null,
    val platform: String? = null,
    val visible: List<InkVisibleRangeRequest> = emptyList(),
    val position: InkReadingPositionDto? = null,
    val locator: InkCanonicalLocatorDto? = null,
)

@Serializable
data class InkLocalProgressMergeEntry(
    @SerialName("work_id") val workId: Int,
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("block_id") val blockId: String? = null,
    val offset: Double = 0.0,
    val seconds: Int = 0,
    @SerialName("updated_at") val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class InkMergeLocalProgressRequest(
    val entries: List<InkLocalProgressMergeEntry>,
)

@Serializable
data class InkCreateCommentRequest(
    @SerialName("target_type") val targetType: String,
    @SerialName("node_id") val nodeId: String? = null,
    @SerialName("block_id") val blockId: String? = null,
    @SerialName("character_id") val characterId: String? = null,
    @SerialName("parent_id") val parentId: Int? = null,
    @SerialName("edition_version") val editionVersion: Int? = null,
    val text: String,
    val spoiler: Boolean = false,
)

@Serializable
data class InkCommentLikeRequest(val liked: Boolean)

@Serializable
data class InkSubmitRatingRequest(
    val score: Int,
    val text: String,
    val spoiler: Boolean = false,
)

@Serializable
data class InkCreateReportRequest(
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    val reason: String,
    @SerialName("reason_code") val reasonCode: String? = null,
)

@Serializable
data class InkCreateAppealRequest(
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: Int,
    val grounds: List<String> = emptyList(),
    val reason: String,
)

@Serializable
data class InkTelemetryEventRequest(
    val type: String,
    @SerialName("target_id") val targetId: String? = null,
    val label: String? = null,
    val seconds: Int? = null,
)

@Serializable
data class InkTelemetryBatchRequest(
    val events: List<InkTelemetryEventRequest>,
    @SerialName("reading_mode") val readingMode: String? = null,
)
