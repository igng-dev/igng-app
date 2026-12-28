package net.igng.ink.core.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngHttpClient

// A legacy gateway validates the envelope strictly but passes input through.
// Never retry a rejected publication without this marker.
private val reviewOperations = setOf("create", "submit", "visibility", "importCommit", "publishMedia", "rightsVerification", "essayShow")

internal fun creatorCommandBody(owner: String, op: String, workId: Int?, id: String?, input: JsonObject) =
    buildJsonObject {
        put("owner", owner)
        put("op", op)
        if (op in reviewOperations) put("review_policy", 1)
        workId?.let { put("work", it) }
        id?.let { put("id", it) }
        put("input", input)
    }

class InkCreatorRepository(private val http: IgngHttpClient, private val ownerId: Long) {
    private val owner get() = ownerId.toString()
    suspend fun query(op: String, workId: Int? = null, id: String? = null, extra: Map<String, String?> = emptyMap()): ApiResult<JsonObject> =
        http.get("ink/creator", buildMap {
            put("owner", owner); put("op", op)
            workId?.let { put("work", it.toString()) }; id?.let { put("id", it) }; putAll(extra)
        }, requireAuth = true)
    suspend fun command(op: String, workId: Int? = null, id: String? = null, input: JsonObject = buildJsonObject {}): ApiResult<JsonObject> =
        http.post("ink/creator", creatorCommandBody(owner, op, workId, id, input), requireAuth = true)
    suspend fun saveNode(workId: Int, nodeId: String, version: Int, node: JsonObject): ApiResult<JsonObject> =
        command("edit", workId, nodeId, buildJsonObject { put("baseVersion", version); put("bodyFormatVersion", 2); put("node", node) })
    suspend fun uploadImage(fileName: String, mimeType: String, bytes: ByteArray, key: String = java.util.UUID.randomUUID().toString(), fields: Map<String, String> = emptyMap()): ApiResult<JsonObject> =
        http.uploadMultipart(
            path = "ink/creator/upload",
            fieldName = "file",
            fileName = fileName,
            mimeType = mimeType,
            bytes = bytes,
            extraFields = fields + ("owner" to owner), idempotencyKey = key,
        )
    private fun fileURL(op: String, workId: Int, id: String) =
        http.buildUrl("ink/creator/file", mapOf("op" to op, "owner" to owner, "work" to workId.toString(), "id" to id))

    fun confirmImage(workId: Int, id: String, challenge: String?): Boolean =
        http.reviewSession.confirm(fileURL("image", workId, id), challenge)

    suspend fun file(op: String, workId: Int, id: String, onImageState: ((String?, String?) -> Unit)? = null): ByteArray =
        http.getBytes(fileURL(op, workId, id), onImageState = onImageState)
    suspend fun download(workId: Int, id: String, target: java.io.File) = http.downloadToFile(
        http.buildUrl("ink/creator/file", mapOf("op" to "export", "owner" to owner, "work" to workId.toString(), "id" to id)),
        target,
    )
}
