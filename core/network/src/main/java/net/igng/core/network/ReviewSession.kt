package net.igng.core.network

import java.util.UUID
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * In-memory, generation-bound confirmations. Only explicit user actions call [confirm].
 * The gateway revalidates the signed revision and the viewer on every GET.
 */
class ReviewSession internal constructor(
    apiBase: String,
    private val generation: () -> Int,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val base = apiBase.toHttpUrlOrNull()
    private var owner = generation()
    private var sessionId = UUID.randomUUID().toString()
    private data class Grant(
        val target: String,
        val subject: String?,
        val challenge: String,
        val expires: Long,
        var attachments: Set<String> = emptySet(),
    )
    private val grants = mutableListOf<Grant>()

    private fun syncOwner() {
        val current = generation()
        if (owner != current) {
            owner = current
            sessionId = UUID.randomUUID().toString()
            grants.clear()
        }
        val time = now()
        grants.removeAll { it.expires <= time }
    }

    private fun key(url: HttpUrl?): String? {
        if (base == null || url == null || url.scheme != base.scheme ||
            (!url.isHttps && base.host != "localhost") || url.host != base.host || url.port != base.port ||
            url.username.isNotEmpty() || url.password.isNotEmpty() || !url.encodedPath.startsWith(base.encodedPath + "/")
        ) return null
        return url.newBuilder().fragment(null).build().toString()
    }

    /** Use a non-null subject for a server-defined hierarchy sharing one resource base URL. */
    @Synchronized
    fun confirm(target: String, challenge: String?, subject: String? = null): Boolean {
        syncOwner()
        val url = key(target.toHttpUrlOrNull()) ?: return false
        if (challenge.isNullOrEmpty() || challenge.length > 4096 || challenge.any { it !in '!'..'~' }) return false
        val parts = challenge.split(',')
        if (parts.size > 8 || parts.any { it.isEmpty() }) return false
        // A second challenge for the same work can add a volume or node to a prior confirmation.
        grants.removeAll { it.target == url && it.subject == subject && (subject == null || it.challenge == challenge) }
        grants.add(Grant(url, subject, challenge, now() + 30 * 60_000))
        if (grants.size > 96) grants.removeAt(0)
        return true
    }

    /** An explicit change to a saved consent supersedes the visit's temporary confirmations. */
    @Synchronized
    fun forget(target: String) {
        syncOwner()
        val url = key(target.toHttpUrlOrNull()) ?: return
        grants.removeAll { it.target == url }
    }

    /** A hint for revalidation only. A server response is still required before display. */
    @Synchronized
    fun hasConfirmation(target: String, subjects: Set<String>): Boolean {
        syncOwner()
        val url = key(target.toHttpUrlOrNull()) ?: return false
        return grants.any { it.target == url && it.subject != null && it.subject in subjects }
    }

    /** Only the exact, versioned URLs returned after successful reauthorization inherit the grant. */
    @Synchronized
    fun bindAttachments(target: String, urls: Collection<String>) {
        syncOwner()
        grants.lastOrNull { it.subject == null && it.target == key(target.toHttpUrlOrNull()) }
            ?.attachments = urls.mapNotNull { key(it.toHttpUrlOrNull()) }.toSet()
    }

    @Synchronized
    internal fun headers(url: HttpUrl): Map<String, String> {
        syncOwner()
        val target = key(url) ?: return emptyMap()
        val matches = grants.asReversed().filter {
            target == it.target || target in it.attachments || (it.subject != null &&
                (target.startsWith(it.target + "/") || target.startsWith(it.target + "?")))
        }.sortedByDescending { it.subject == "" }
        val ack = StringBuilder()
        val tokens = matches.asSequence().flatMap { it.challenge.split(',') }.distinct().take(8)
        for (token in tokens) {
            if (ack.length + token.length + 1 > 4096) break
            if (ack.isNotEmpty()) ack.append(',')
            ack.append(token)
        }
        return buildMap {
            put(SESSION_HEADER, sessionId)
            if (ack.isNotEmpty()) put(ACK_HEADER, ack.toString())
        }
    }

    internal companion object {
        const val SESSION_HEADER = "X-IGNG-Review-Session"
        const val ACK_HEADER = "X-IGNG-Review-Ack"
    }
}
