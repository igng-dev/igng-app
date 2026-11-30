package net.igng.ink.core.data

import net.igng.core.data.IgngFreshnessPolicy
import net.igng.core.data.jsonDiskCodec
import net.igng.ink.core.model.InkBootstrapDto
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkRecommendResponseDto
import net.igng.ink.core.model.InkTagsResponseDto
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
    const val APPEALS = "ink_appeals"
    const val DEVICES = "ink_devices"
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

    fun workDetail(workId: Int, atNode: String? = null): String =
        if (atNode.isNullOrBlank()) "ink:work:$workId" else "ink:work:$workId:at:$atNode"

    fun nodeDetail(workId: Int, nodeId: String): String = "ink:node:$workId:$nodeId"

    fun authorPage(authorId: Int): String = "ink:author:$authorId"

    fun essays(workId: Int): String = "ink:essays:$workId"
}

object InkCachePolicies {
    val Realtime = IgngFreshnessPolicy(freshTtlMs = 20_000L)
    val Bootstrap = IgngFreshnessPolicy(freshTtlMs = 45_000L)
    val Standard = IgngFreshnessPolicy(freshTtlMs = 60_000L)
    val Detail = IgngFreshnessPolicy(freshTtlMs = 180_000L)
    val Node = IgngFreshnessPolicy(freshTtlMs = 600_000L)
    val Static = IgngFreshnessPolicy(freshTtlMs = 900_000L)
}

object InkDiskCodecs {
    val BOOTSTRAP = jsonDiskCodec("ink_bootstrap_v1", InkBootstrapDto.serializer())
    val LIBRARY = jsonDiskCodec("ink_library_v1", InkLibraryDto.serializer())
    val DEFAULT_NOVELS = jsonDiskCodec("ink_works_novels_updated", InkWorksListDto.serializer())
    val DEFAULT_COMICS = jsonDiskCodec("ink_works_comics_updated", InkWorksListDto.serializer())
    val RECOMMEND_NOVELS = jsonDiskCodec("ink_rec_novels", InkRecommendResponseDto.serializer())
    val RECOMMEND_COMICS = jsonDiskCodec("ink_rec_comics", InkRecommendResponseDto.serializer())
    val TAGS = jsonDiskCodec("ink_tags_v1", InkTagsResponseDto.serializer())

    fun chapterNode(workId: Int, nodeId: String) =
        jsonDiskCodec("ink_ch_${workId}_${nodeId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}", InkNodeDetailDto.serializer())
}
