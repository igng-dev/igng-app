package net.igng.ink.feature.reader

/**
 * Pure predicates for the reader's chapter loader.
 *
 * The loader keeps two ids in flight: the *requested* chapter (`activeNodeId`) and the chapter whose
 * payload is actually on screen (`nodeDetail.node.id`). A failed request used to leave the requested
 * id ahead of the loaded content forever, and every following page turn returned early because the
 * target already matched the requested id — silently bricking page turns at the chapter boundary.
 */
internal object ReaderChapterNavigation {

    /**
     * True when a navigation request for [requestedNodeId] must force a fresh reload instead of being
     * treated as a no-op: the id was already requested, its payload never arrived, and no request is
     * currently in flight.
     */
    fun shouldForceReload(
        requestedNodeId: String?,
        loadedNodeId: String?,
        loading: Boolean,
    ): Boolean {
        if (requestedNodeId.isNullOrBlank()) return false
        if (requestedNodeId == loadedNodeId) return false
        return !loading
    }

    /** True while the requested chapter differs from the content currently rendered. */
    fun isTransitioning(
        requestedNodeId: String?,
        loadedNodeId: String?,
    ): Boolean = !requestedNodeId.isNullOrBlank() &&
        loadedNodeId != null &&
        requestedNodeId != loadedNodeId
}
