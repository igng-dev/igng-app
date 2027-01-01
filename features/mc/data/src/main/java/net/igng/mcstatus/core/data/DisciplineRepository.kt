package net.igng.mcstatus.core.data

import android.net.Uri
import java.io.File
import kotlinx.serialization.json.*
import net.igng.core.data.IgngSwrCache
import net.igng.core.network.CredentialEnvelopeSeal
import net.igng.core.network.SealedCredential
import net.igng.mcstatus.core.model.SiteEndpoints
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Dossier and evidence are private, ephemeral and never written to the shared SWR cache. */
class DisciplineRepository(
    endpoints: SiteEndpoints,
    private val api: ApiClient,
    private val auth: AuthRepository,
    private val cache: IgngSwrCache,
) {
    private val player = "${endpoints.api}/api/v1/mc/discipline"
    private val admin = "${endpoints.api}/api/v1/mc/admin/discipline"

    private suspend fun get(path: String, vararg query: Pair<String, String>): JsonObject {
        val builder = path.toHttpUrl().newBuilder()
        query.forEach { (k, value) -> if (value.isNotBlank()) builder.addQueryParameter(k, value.trim()) }
        return api.json.parseToJsonElement(api.get(builder.build().toString())).jsonObject
    }

    suspend fun mine() = get(player)
    suspend fun detail(caseCode: String, managing: Boolean) =
        get("${if (managing) admin else player}/${Uri.encode(caseCode)}")

    suspend fun queue(queue: String = "todo", page: Int = 1, text: String = "", profile: String = "", status: String = "") =
        get(admin, "queue" to queue, "page" to page.toString(), "page_size" to "20",
            "q" to text, "rule_profile" to profile, "status" to status)

    suspend fun rules() = get("$admin/rules")
    suspend fun inspect(name: String) = get("$admin/players/inspect", "q" to name)
    suspend fun evidence(code: String, message: Int) = get("$admin/${Uri.encode(code)}/evidence/$message")
    suspend fun hold(code: String) = get("$admin/holds/${Uri.encode(code)}")

    private suspend fun post(path: String, body: JsonObject): JsonObject {
        val response = api.json.parseToJsonElement(api.post(path, body.toString())).jsonObject
        if (response["dry_run"] != JsonPrimitive(true)) cache.markStale(McCacheTags.TICKETS, McCacheTags.ADMIN)
        return response
    }

    suspend fun claim(code: String, username: String, password: String): JsonObject {
        val envelope = CredentialEnvelopeSeal.seal(auth.fetchCryptoChallenge(), mapOf("mc_password" to password))
        return post("$player/claim", buildJsonObject {
            put("case_code", code)
            put("mc_username", username)
            put("credential", api.json.encodeToJsonElement(SealedCredential.serializer(), envelope))
        })
    }

    suspend fun appeal(code: String, body: JsonObject) = post("$player/${Uri.encode(code)}/appeals", body)
    suspend fun create(body: JsonObject) = post(admin, body)
    suspend fun publish(body: JsonObject) = post("$admin/rules", body)
    suspend fun act(code: String, action: String, body: JsonObject): JsonObject {
        require(action.matches(Regex("messages|groups|void|evaluate|verdict|(?:appeals|sanctions|evidence)/[0-9]+")))
        return post("$admin/${Uri.encode(code)}/$action", body)
    }

    suspend fun upload(code: String, name: String, mime: String, bytes: ByteArray): String {
        val suffix = if (code.isEmpty()) "" else "?case_code=${Uri.encode(code)}"
        val raw = api.uploadMultipart("$player/media$suffix", "file", name, mime, bytes)
        return api.json.parseToJsonElement(raw).jsonObject.getValue("id").jsonPrimitive.content
    }

    suspend fun download(message: Int, mediaId: String, file: File) =
        api.downloadToFile("$player/media/$message/${Uri.encode(mediaId)}", file)
}
