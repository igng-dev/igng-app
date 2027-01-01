package net.igng.mcstatus.core.data

import okhttp3.HttpUrl.Companion.toHttpUrl

data class TicketQuery(
    val admin: Boolean = false,
    val relation: String = "all",
    val text: String = "",
    val status: String = "",
    val type: String = "",
    val server: String = "",
    val sort: String = "-updated_at",
    val from: String = "",
    val to: String = "",
    val creator: String = "",
    val player: String = "",
    val creatorId: String = "",
    val pending: Boolean = false,
) {
    internal fun url(base: String, page: Int): String {
        val path = if (admin) "mc/admin/tickets" else "tickets"
        val builder = "$base/api/v1/$path".toHttpUrl().newBuilder()
        fun add(key: String, value: String) {
            if (value.isNotBlank()) builder.addQueryParameter(key, value.trim())
        }
        add("page", page.coerceAtLeast(1).toString())
        add("page_size", "25")
        add("ticket_type", type)
        add("server_id", server)
        add("created_from", from)
        add("created_to", to)
        if (sort != "-updated_at") add("sort", sort)
        add("q", text)
        add("ticket_status", if (admin && pending) "open" else status)
        if (admin) {
            add("include_closed", (status != "open" && !pending).toString())
            if (pending) add("pending_reply", "true")
            add("creator", creator)
            add("creator_id", creatorId)
            add("player", player)
        } else if (relation != "all") {
            add("relation", if (relation == "mine") "created" else relation)
        }
        return builder.build().toString()
    }
}

val ticketStaff = mapOf(
    "mc.tech.admin" to "技术管理",
    "mc.discipline.admin" to "裁决管理",
    "mc.chat.admin" to "社群管理",
)

fun TicketAccessRule.normalized(): TicketAccessRule {
    val kind = scope?.lowercase() ?: when (groupCode) {
        "PUBLIC" -> "public"
        "platform.superadmin" -> "owner"
        else -> "staff"
    }
    val groups = when {
        kind != "staff" -> emptyList()
        groupCodes.isNotEmpty() -> groupCodes
        groupCode in ticketStaff -> listOfNotNull(groupCode)
        groupCode == "mc.admin" -> ticketStaff.keys.toList()
        else -> emptyList()
    }
    return TicketAccessRule(targetGroupEnabled = targetGroupEnabled, scope = kind, groupCodes = groups)
}

fun TicketAccessPolicy.validationError(hasPlayers: Boolean): String? {
    val rules = listOf(view, participate, manage).map { it.normalized() }
    if (rules.any { it.scope == "staff" && it.groupCodes.isEmpty() }) return "请为每项权限选择管理组"
    if (!hasPlayers && rules.any { it.targetGroupEnabled }) return "请先填写涉事角色，或关闭涉事角色权限"
    rules.zipWithNext().forEach { (outer, inner) ->
        val includes = outer.scope == "public" || inner.scope == "owner" ||
            (inner.scope == "staff" && outer.scope == "staff" && outer.groupCodes.containsAll(inner.groupCodes))
        if (!includes || (inner.targetGroupEnabled && !outer.targetGroupEnabled)) {
            return "管理者必须能参与，参与者必须能查看，请检查各组及涉事角色权限"
        }
    }
    return null
}
