package net.igng.ink.core.data

import java.security.MessageDigest
import net.igng.core.data.IgngFreshnessPolicy
import net.igng.core.data.jsonDiskCodec
import net.igng.ink.core.model.InkAuthorPageDto
import net.igng.ink.core.model.InkBookmarksResponseDto
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkEssayDetailDto
import net.igng.ink.core.model.InkEssaysResponseDto
import net.igng.ink.core.model.InkFollowingAuthorsDto
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLibraryStatsDto
import net.igng.ink.core.model.InkMaterialRepoFileDto
import net.igng.ink.core.model.InkMaterialRepoTreeDto
import net.igng.ink.core.model.InkMyModerationDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkRecommendResponseDto
import net.igng.ink.core.model.InkTagsResponseDto
import net.igng.ink.core.model.InkWorkDetailDto
import net.igng.ink.core.model.InkWorksListDto

object InkCacheTags {
    const val BOOTSTRAP = "ink_bootstrap"
    const val LIBRARY = "ink_library"
    const val STATS = "ink_stats"
    const val EXPLORE = "ink_explore"
    const val RECOMMEND = "ink_recommend"
    const val TAGS = "ink_tags"
    const val WORKS = "ink_works"
    const val NODES = "ink_nodes"
    const val COMMENTS = "ink_comments"
    const val AUTHORS = "ink_authors"
    const val ESSAYS = "ink_essays"
    const val MATERIAL_REPO = "ink_material_repo"
    const val SEARCH = "ink_search"
    const val APPEALS = "ink_appeals"
    const val DEVICES = "ink_devices"
    const val BOOKMARKS = "ink_bookmarks"

    fun work(workId: Int): String = "ink_work_$workId"
}

object InkCacheKeys {
    const val BOOTSTRAP = "ink:bootstrap"
    const val LIBRARY = "ink:library"
    const val FOLLOWING_AUTHORS = "ink:following_authors"
    const val TAGS = "ink:tags"
    const val MODERATION = "ink:moderation"
    const val DEVICES = "ink:devices"

    fun libraryStats(days: Int = 30): String = "ink:library:stats:$days"

    fun recommend(type: String?): String = "ink:recommend:${type ?: "ALL"}"

    fun works(
        type: String?,
        sortBy: String,
        tag: String?,
        query: String?,
        includeAiFull: Boolean,
    ): String = "ink:works:${type ?: "ALL"}:$sortBy:${tag.orEmpty().lowercase()}:${query.orEmpty().lowercase()}:$includeAiFull"

    fun search(type: String?, query: String): String =
        "ink:search:${type ?: "ALL"}:${query.trim().lowercase()}"

    fun workDetail(workId: Int, atNode: String? = null): String =
        if (atNode.isNullOrBlank()) "ink:work:$workId" else "ink:work:$workId:at:$atNode"

    fun nodeDetail(workId: Int, nodeId: String): String = "ink:node:$workId:$nodeId"

    fun bookmarks(workId: Int): String = "ink:work:$workId:bookmarks"

    fun authorPage(authorId: Int): String = "ink:author:$authorId"

    fun essays(workId: Int): String = "ink:essays:$workId"

    fun essayDetail(workId: Int, essayId: Int): String = "ink:essay:$workId:$essayId"

    fun materialRepoTree(workId: Int): String = "ink:material_repo:tree:$workId"

    fun materialRepoFile(workId: Int, path: String): String = "ink:material_repo:file:$workId:${path.trim()}"

    fun comments(
        workId: Int,
        targetType: String,
        nodeId: String? = null,
        blockId: String? = null,
        characterId: String? = null,
        includeSpoilers: Boolean = false,
    ): String = "ink:comments:$workId:$targetType:${nodeId.orEmpty()}:${blockId.orEmpty()}:${characterId.orEmpty()}:$includeSpoilers"
}

/**
 * Tiered freshness policies tailored to Ink's low-churn reading domain.
 * Combined with HTTP `If-None-Match` -> `304 Not Modified`, expired entries still revalidate
 * cheaply and silently in the background without blanking or flashing UI.
 */
object InkCachePolicies {
    val Shelf = IgngFreshnessPolicy(freshTtlMs = 300_000L)           // 5 min
    val Bootstrap = IgngFreshnessPolicy(freshTtlMs = 900_000L)       // 15 min
    val Explore = IgngFreshnessPolicy(freshTtlMs = 900_000L)         // 15 min
    val Recommend = IgngFreshnessPolicy(freshTtlMs = 1_800_000L)     // 30 min
    val Tags = IgngFreshnessPolicy(freshTtlMs = 21_600_000L)         // 6 hours
    val WorkDetail = IgngFreshnessPolicy(freshTtlMs = 900_000L)      // 15 min
    val Supplemental = IgngFreshnessPolicy(freshTtlMs = 1_800_000L)  // 30 min
    val Node = IgngFreshnessPolicy(freshTtlMs = 86_400_000L)         // 24 hours
    val Essays = IgngFreshnessPolicy(freshTtlMs = 1_800_000L)        // 30 min
    val EssayDetail = IgngFreshnessPolicy(freshTtlMs = 86_400_000L)  // 24 hours
    val MaterialTree = IgngFreshnessPolicy(freshTtlMs = 1_800_000L)  // 30 min
    val MaterialFile = IgngFreshnessPolicy(freshTtlMs = 3_600_000L)  // 1 hour
    val Author = IgngFreshnessPolicy(freshTtlMs = 900_000L)          // 15 min
    val Stats = IgngFreshnessPolicy(freshTtlMs = 600_000L)           // 10 min
    val Comments = IgngFreshnessPolicy(freshTtlMs = 120_000L)        // 2 min
    val Search = IgngFreshnessPolicy(freshTtlMs = 180_000L)          // 3 min
    val Moderation = IgngFreshnessPolicy(freshTtlMs = 120_000L)      // 2 min
    val Bookmarks = IgngFreshnessPolicy(freshTtlMs = 300_000L)       // 5 min
    val Devices = IgngFreshnessPolicy(freshTtlMs = 30_000L)          // 30 sec (never persisted to disk)

    // Backward-compatible aliases
    val Realtime = Devices
    val Standard = Stats
    val Detail = WorkDetail
    val Static = Tags
}

object InkDiskCodecs {
    // Persistent core snapshots (`filesDir/igngink_persistent_cache`)
    val BOOTSTRAP = jsonDiskCodec("ink_bootstrap_v1", InkBootstrapDto.serializer())
    val LIBRARY = jsonDiskCodec("ink_library_v2", InkLibraryDto.serializer(), allowUserOnlyDisk = true)
    val LIBRARY_STATS_30 = jsonDiskCodec("ink_stats_30_v1", InkLibraryStatsDto.serializer(), allowUserOnlyDisk = true)
    val FOLLOWING_AUTHORS = jsonDiskCodec("ink_following_authors_v1", InkFollowingAuthorsDto.serializer(), allowUserOnlyDisk = true)
    val MODERATION = jsonDiskCodec("ink_moderation_v1", InkMyModerationDto.serializer(), allowUserOnlyDisk = true)
    val DEFAULT_NOVELS = jsonDiskCodec("ink_works_v2_novels_updated", InkWorksListDto.serializer())
    val DEFAULT_NOVELS_NEW = jsonDiskCodec("ink_works_v2_novels_new", InkWorksListDto.serializer())
    val DEFAULT_COMICS = jsonDiskCodec("ink_works_v2_comics_updated", InkWorksListDto.serializer())
    val DEFAULT_COMICS_NEW = jsonDiskCodec("ink_works_v2_comics_new", InkWorksListDto.serializer())
    val RECOMMEND_NOVELS = jsonDiskCodec("ink_rec_novels", InkRecommendResponseDto.serializer())
    val RECOMMEND_COMICS = jsonDiskCodec("ink_rec_comics", InkRecommendResponseDto.serializer())
    val TAGS = jsonDiskCodec("ink_tags_v1", InkTagsResponseDto.serializer())

    // Bounded LRU content snapshots (`cacheDir/igngink_content_cache`, 32 MB / 300 files)
    fun workDetail(workId: Int, atNode: String? = null) = jsonDiskCodec(
        diskKey = if (atNode.isNullOrBlank()) {
            "ink_work_$workId"
        } else {
            "ink_work_${workId}_at_${sanitizeSegment(atNode)}"
        },
        serializer = InkWorkDetailDto.serializer(),
        useContentDisk = true,
    )

    // A previous account epoch or an old unverified chapter file must never be reused.
    fun chapterPrefix(workId: Int) = "ink_text_v2_${workId}_"

    fun chapterNode(workId: Int, nodeId: String, sessionStamp: String) = jsonDiskCodec(
        diskKey = "${chapterPrefix(workId)}${shortHash(nodeId)}_${shortHash(sessionStamp)}",
        serializer = InkNodeDetailDto.serializer(),
        useContentDisk = true,
    )

    fun authorPage(authorId: Int) = jsonDiskCodec(
        diskKey = "ink_author_v2_$authorId",
        serializer = InkAuthorPageDto.serializer(),
        useContentDisk = true,
    )

    fun essays(workId: Int) = jsonDiskCodec(
        diskKey = "ink_essays_$workId",
        serializer = InkEssaysResponseDto.serializer(),
        useContentDisk = true,
    )

    fun essayDetail(workId: Int, essayId: Int) = jsonDiskCodec(
        diskKey = "ink_essay_${workId}_$essayId",
        serializer = InkEssayDetailDto.serializer(),
        useContentDisk = true,
    )

    fun materialRepoTree(workId: Int) = jsonDiskCodec(
        diskKey = "ink_mat_tree_$workId",
        serializer = InkMaterialRepoTreeDto.serializer(),
        useContentDisk = true,
    )

    fun materialRepoFile(workId: Int, path: String) = jsonDiskCodec(
        diskKey = "ink_mat_file_${workId}_${shortHash(path.trim())}",
        serializer = InkMaterialRepoFileDto.serializer(),
        useContentDisk = true,
    )

    fun bookmarks(workId: Int) = jsonDiskCodec(
        diskKey = "ink_bookmarks_$workId",
        serializer = InkBookmarksResponseDto.serializer(),
        allowUserOnlyDisk = true,
        useContentDisk = true,
    )

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)

    private fun shortHash(raw: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
