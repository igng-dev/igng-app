package net.igng.ink

import android.net.Uri
import kotlinx.serialization.Serializable

@Serializable
sealed interface InkRoute {
    // 4 Top-Level Tabs (Shelf is default start destination)
    @Serializable data object Shelf : InkRoute
    @Serializable data class Novels(val initialTag: String? = null) : InkRoute
    @Serializable data class Comics(val initialTag: String? = null) : InkRoute
    @Serializable data object Profile : InkRoute
    @Serializable data object Creator : InkRoute

    // Secondary Discovery & Library Flows
    @Serializable data class Search(val initialType: String? = null) : InkRoute
    @Serializable data object History : InkRoute
    @Serializable data object Downloads : InkRoute
    @Serializable data object Stats : InkRoute
    @Serializable data object FollowedAuthors : InkRoute
    @Serializable data class Author(val authorId: Int) : InkRoute

    // Work Detail, Reader, Essays & Backstage
    @Serializable data class WorkDetail(val workId: Int) : InkRoute
    @Serializable data class Reader(
        val workId: Int,
        val nodeId: String? = null,
        val explicitNode: Boolean = false,
        val targetBlockId: String? = null,
        val targetCharOffset: Int = 0,
        val targetPageId: String? = null,
        val targetPageIndex: Int? = null,
        val localCopy: Boolean = false,
    ) : InkRoute
    @Serializable data class Essays(val workId: Int) : InkRoute
    @Serializable data class EssayDetail(val workId: Int, val essayId: Int) : InkRoute
    @Serializable data class Backstage(val workId: Int) : InkRoute

    // Account, Moderation & Settings
    @Serializable data object Appeals : InkRoute
    @Serializable data object AppSettings : InkRoute
    @Serializable data object LoginDevices : InkRoute
}

object AppRoutes {
    fun resolveDeepLink(uri: Uri?): InkRoute? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val segments = uri.pathSegments.orEmpty()

        // Internal shortcuts: igngink://open/<target>
        if (scheme == "igngink" && host == "open") {
            return when (segments.firstOrNull()?.lowercase()) {
                "search" -> InkRoute.Search()
                "novels" -> InkRoute.Novels()
                "manga", "comics" -> InkRoute.Comics()
                "library", "shelf" -> InkRoute.Shelf
                "history" -> InkRoute.History
                "downloads", "offline" -> InkRoute.Downloads
                "stats" -> InkRoute.Stats
                "appeals" -> InkRoute.Appeals
                "settings" -> InkRoute.AppSettings
                else -> InkRoute.Shelf
            }
        }

        // Verified App Links: https://ink.igngbbs.net/...
        if ((scheme == "https" || scheme == "http") && host == "ink.igngbbs.net") {
            val first = segments.firstOrNull()?.lowercase() ?: return InkRoute.Shelf
            return when (first) {
                "library" -> InkRoute.Shelf
                "novels" -> InkRoute.Novels(initialTag = uri.getQueryParameter("tag"))
                "manga", "comics" -> InkRoute.Comics(initialTag = uri.getQueryParameter("tag"))
                "appeals" -> InkRoute.Appeals
                "authors" -> segments.getOrNull(1)?.toIntOrNull()?.let { InkRoute.Author(it) }
                "works" -> {
                    val workId = segments.getOrNull(1)?.toIntOrNull() ?: return null
                    when (segments.getOrNull(2)?.lowercase()) {
                        "read" -> {
                            val targetNodeId = segments.getOrNull(3)
                            InkRoute.Reader(
                                workId = workId,
                                nodeId = targetNodeId,
                                explicitNode = !targetNodeId.isNullOrBlank(),
                            )
                        }
                        "essays" -> {
                            val essayId = segments.getOrNull(3)?.toIntOrNull()
                            if (essayId != null) InkRoute.EssayDetail(workId, essayId) else InkRoute.Essays(workId)
                        }
                        "backstage" -> InkRoute.Backstage(workId)
                        else -> InkRoute.WorkDetail(workId)
                    }
                }
                else -> null
            }
        }

        return null
    }
}
