package uk.me.phi.weartok.phone

import java.net.URI
import org.json.JSONObject

/** No arbitrary URLs, scripts, selectors, or queued commands in the watch protocol. */
internal data class SocialRequest(
    val site: FeedSite,
    val url: String,
    val action: String,
    val value: String
) {
    val sharing get() = action=="recents" || action=="share"
    val writes get() = action !in setOf("comments","recents","status")
    val page get() = url

    fun matches(location: String?): Boolean = runCatching {
        val uri = URI(location ?: return false)
        uri.scheme=="https" && uri.rawAuthority=="www.tiktok.com" &&
            uri.rawPath.trimEnd('/')==URI(url).rawPath
    }.getOrDefault(false)

    fun arguments(): String = JSONObject().put("url",url).put("action",action).put("value",value).toString()

    companion object {
        private val handle = Regex("[a-zA-Z0-9_.]{1,24}")
        private val unsafe = Regex("[\\u0000-\\u001F\\u007F\\u202A-\\u202E\\u2066-\\u2069]")
        fun parse(data: ByteArray): SocialRequest? = runCatching {
            if (data.size !in 1..2048) return null
            val input = JSONObject(data.decodeToString(throwOnInvalidSequence=true))
            val url = input.getString("url")
            val video = VideoHandoff.parse(url.toByteArray()) ?: return null
            if (url != video.url) return null
            val site = FeedSite.TIKTOK
            if (site == FeedSite.TIKTOK && !url.startsWith("https://www.tiktok.com/@")) return null
            val action = input.getString("action")
            val value = input.optString("value")
            if (action !in setOf("comments","recents","status") && input.opt("confirmed") != true) return null
            when (action) {
                "like", "follow", "save", "status" -> require(value.isEmpty())
                "comments" -> require(value.isEmpty() || value.matches(Regex("[0-9]{1,7}")))
                "post" -> require(value.isNotBlank() && value.length <= 150 && !unsafe.containsMatchIn(value))
                "recents" -> require(site == FeedSite.TIKTOK && value.isEmpty())
                "share" -> require(site == FeedSite.TIKTOK && Regex("[0-9a-f]{64}").matches(value))
                "send" -> require(site == FeedSite.TIKTOK && handle.matches(value))
                else -> return null
            }
            SocialRequest(site,url,action,value)
        }.getOrNull()
    }
}
