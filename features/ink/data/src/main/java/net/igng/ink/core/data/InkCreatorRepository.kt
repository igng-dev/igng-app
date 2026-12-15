package net.igng.ink.core.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngHttpClient

class InkCreatorRepository(private val http: IgngHttpClient, private val ownerId: Long) {
    private val owner get() = ownerId.toString()
    suspend fun query(op: String, workId: Int? = null, id: String? = null, extra: Map<String, String?> = emptyMap()): ApiResult<JsonObject> =
        http.get("ink/creator", buildMap {
            put("owner", owner); put("op", op)
            workId?.let { put("work", it.toString()) }; id?.let { put("id", it) }; putAll(extra)
        }, requireAuth = true)
    suspend fun command(op: String, workId: Int? = null, id: String? = null, input: JsonObject = buildJsonObject {}): ApiResult<JsonObject> =
        http.post("ink/creator", buildJsonObject {
            put("owner", owner); put("op", op); workId?.let { put("work", it) }; id?.let { put("id", it) }; put("input", input)
        }, requireAuth = true)
    suspend fun saveNode(workId: Int, nodeId: String, version: Int, node: JsonObject): ApiResult<JsonObject> =
        command("edit", workId, nodeId, buildJsonObject { put("baseVersion", version); put("bodyFormatVersion", 2); put("node", node) })
    suspend fun submit(workId: Int, version: Int, nodeIds: List<String>): ApiResult<JsonObject> =
        command("submit", workId, input = buildJsonObject {
            put("version", version); put("nodeIds", buildJsonArray { nodeIds.forEach { add(JsonPrimitive(it)) } }); put("metadata", true)
            put("rightsAccepted", true); put("idempotencyKey", java.util.UUID.randomUUID().toString())
        })

    suspend fun uploadImage(fileName: String, mimeType: String, bytes: ByteArray): ApiResult<JsonObject> =
        http.uploadMultipart(
            path = "ink/creator/upload",
            fieldName = "file",
            fileName = fileName,
            mimeType = mimeType,
            bytes = bytes,
            extraFields = mapOf("owner" to owner),
        )
}
