package net.igng.ink.core.model

import net.igng.core.model.IgngCoreEndpoints

data class InkSiteEndpoints(
    val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    val ssoBaseUrl: String = DEFAULT_SSO_BASE_URL,
    val inkWebBaseUrl: String = DEFAULT_INK_WEB_BASE_URL,
    val bbsDashBaseUrl: String = DEFAULT_BBS_DASH_BASE_URL,
) : IgngCoreEndpoints {
    override val apiRoot: String get() = apiBaseUrl.trimEnd('/')
    override val ssoRoot: String get() = ssoBaseUrl.trimEnd('/')
    val inkWebRoot: String get() = inkWebBaseUrl.trimEnd('/')
    val bbsDashRoot: String get() = bbsDashBaseUrl.trimEnd('/')

    fun workMediaUrl(workId: Int, mediaId: String?): String? {
        val clean = mediaId?.trim()?.removePrefix("med_").orEmpty()
        if (clean.isEmpty()) return null
        return "$apiV1Base/ink/works/$workId/media/$clean"
    }

    fun materialRepoRawUrl(workId: Int, path: String): String {
        val encoded = java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20")
        return "$apiV1Base/ink/works/$workId/material-repo/raw?path=$encoded"
    }

    fun resolveMediaUrl(rawUrl: String?, workId: Int? = null): String? {
        val value = rawUrl?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.startsWith("https://") || value.startsWith("http://")) return value
        if (value.startsWith("/api/v1/")) return "$apiRoot$value"
        val legacyInkMedia = LEGACY_INK_MEDIA_RE.find(value)
        if (legacyInkMedia != null) {
            val wid = legacyInkMedia.groupValues[1]
            val mid = legacyInkMedia.groupValues[2]
            return "$apiV1Base/ink/works/$wid/media/$mid"
        }
        if (workId != null && RAW_HEX_RE.matches(value)) {
            return workMediaUrl(workId, value)
        }
        if (value.startsWith("/")) return "$inkWebRoot$value"
        return value
    }

    fun workWebUrl(workId: Int): String = "$inkWebRoot/works/$workId"
    fun chapterWebUrl(workId: Int, nodeId: String): String = "$inkWebRoot/works/$workId/read/$nodeId"
    fun backstageWebUrl(workId: Int? = null): String =
        if (workId != null) "$inkWebRoot/backstage?work=$workId" else "$inkWebRoot/backstage"
    fun rulesWebUrl(): String = "$inkWebRoot/rules"
    fun termsWebUrl(): String = "$inkWebRoot/terms"
    fun creatorStudioUrl(): String = "$bbsDashRoot/ink"

    companion object {
        const val DEFAULT_API_BASE_URL = "https://www.igng.net"
        const val DEFAULT_SSO_BASE_URL = "https://sso.igng.net"
        const val DEFAULT_INK_WEB_BASE_URL = "https://ink.igngbbs.net"
        const val DEFAULT_BBS_DASH_BASE_URL = "https://dash.igngbbs.net"
        const val CLIENT_ID = "igng_ink_android"
        const val OAUTH_REDIRECT_URI = "https://igng.net/oauth/android/ink"
        private val LEGACY_INK_MEDIA_RE = Regex("^/api/ink/works/(\\d+)/media/([a-zA-Z0-9_-]+)$")
        private val RAW_HEX_RE = Regex("^[a-fA-F0-9]{32}$")
    }
}
