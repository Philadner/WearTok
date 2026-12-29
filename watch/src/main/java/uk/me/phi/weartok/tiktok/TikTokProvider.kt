package uk.me.phi.weartok.tiktok

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URI

/** Keep this in memory. The stream URL and anonymous playback headers expire. */
class TikTokClip(
    val id: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String,
    val sourceUrl: String,
    val streamUrl: String,
    val headers: Map<String, String>,
    val counts: TikTokCounts
)

data class TikTokCounts(val likes:Long?, val comments:Long?, val saves:Long?, val shares:Long?) {
    companion object {
        internal fun from(post:JSONObject):TikTokCounts {
            val stats=post.optJSONObject("stats")
            val newer=post.optJSONObject("statsV2")
            fun count(field:String):Long? {
                fun read(source:JSONObject?)=source?.optString(field)?.toLongOrNull()?.takeIf { it>=0 }
                return read(newer) ?: read(stats)
            }
            return TikTokCounts(count("diggCount"),count("commentCount"),count("collectCount"),count("shareCount"))
        }
    }
}

/**
 * Public, signed-out videos. Perform all network calls on a worker thread.
 * A creator card supplies a whole batch in one request. Shared links can be
 * refreshed independently, even when the clip has fallen off the card.
 */
object TikTokProvider {
    private const val SITE = "https://www.tiktok.com"
    private const val AGENT = "Wrist/1.0 (Wear OS)"
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val PAGE_STATE = "__UNIVERSAL_DATA_FOR_REHYDRATION__"
    private val handle = Regex("[A-Za-z0-9._]{1,32}")
    private val videoPath = Regex("/@([A-Za-z0-9._]{1,32})/video/([0-9]{15,20})/?")
    private val shortPath = Regex("/[A-Za-z0-9_-]{4,64}/?")
    private val mainHosts = setOf("www.tiktok.com", "tiktok.com", "m.tiktok.com")
    private val shortHosts = setOf("vm.tiktok.com", "vt.tiktok.com")
    private val mediaDomains = listOf("tiktok.com", "tiktokcdn.com", "tiktokcdn-eu.com", "tiktokcdn-us.com")

    private fun https(raw: String): URI? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host == null || uri.rawAuthority != uri.host) return null
        return uri
    }

    /** Accept only post links. Never forward tracking parameters or arbitrary URLs. */
    fun parse(input: String): String? {
        val uri = https(input.trim().substringBefore('?').substringBefore('#')) ?: return null
        val path = uri.rawPath ?: return null
        return when (val host = uri.host.lowercase()) {
            in mainHosts -> when {
                videoPath.matches(path) -> SITE + path.trimEnd('/')
                path.startsWith("/t/") && shortPath.matches(path.removePrefix("/t")) ->
                    SITE + path.trimEnd('/') + "/"
                else -> null
            }
            in shortHosts -> if (shortPath.matches(path)) "https://$host" + path.trimEnd('/') + "/" else null
            else -> null
        }
    }

    fun creatorHandle(input: String): String? {
        val raw = input.trim()
        val name = if (raw.startsWith("https://")) {
            val uri = https(raw) ?: return null
            if (uri.host.lowercase() !in mainHosts || !uri.rawPath.startsWith("/@")) return null
            uri.rawPath.removePrefix("/@").removeSuffix("/")
        } else raw.removePrefix("@")
        return name.takeIf { handle.matches(it) && it.any(Char::isLetterOrDigit) }
    }

    fun resolve(input: String): TikTokClip {
        val url = requireNotNull(parse(input)) { "Use a public TikTok video link" }
        val page = fetch(url, followShortLink = true)
        val match = videoPath.matchEntire(page.uri.rawPath) ?: throw IOException("Open the full video link")
        val details = page.scope().optJSONObject("webapp.video-detail")
        val item = details?.optJSONObject("itemInfo")?.optJSONObject("itemStruct")
        return item?.let { page.clip(it) }?.takeIf { it.id == match.groupValues[2] }
            ?: throw IOException("This post has no public video")
    }

    fun discover(): List<TikTokClip> {
        val page = fetch("$SITE/foryou")
        val items = page.scope().optJSONObject("webapp.foryou.video")?.optJSONArray("itemList")
        return page.clips(items)
    }

    fun creator(input: String): List<TikTokClip> {
        val name = requireNotNull(creatorHandle(input)) { "Enter a TikTok @username" }
        val path = "/embed/@" + name.lowercase()
        val page = fetch(SITE + path)
        val profile = page.state("__FRONTITY_CONNECT_STATE__").optJSONObject("source")
            ?.optJSONObject("data")?.optJSONObject(path)
        return page.clips(profile?.optJSONArray("videoList"))
    }

    private fun mediaUrl(raw: String): URI? {
        val uri = https(raw) ?: return null
        val host = uri.host.lowercase()
        return uri.takeIf { mediaDomains.any { domain -> host == domain || host.endsWith(".$domain") } }
    }

    internal class Page(val uri: URI, private val html: String, private val cookies: CookieManager) {
        fun state(id: String): JSONObject {
            val marker = html.indexOf("id=\"$id\"")
            val start = if (marker >= 0) html.indexOf('>', marker) else -1
            val end = if (start >= 0) html.indexOf("</script>", start) else -1
            if (end <= start) throw IOException("TikTok did not return a public page")
            return JSONObject(html.substring(start + 1, end))
        }

        fun scope(): JSONObject = state(PAGE_STATE).optJSONObject("__DEFAULT_SCOPE__")
            ?: throw IOException("TikTok page format changed")

        fun clips(items: JSONArray?): List<TikTokClip> {
            val result = (0 until (items?.length() ?: 0)).mapNotNull { i ->
                items?.optJSONObject(i)?.let { clip(it) }
            }.distinctBy { it.id }
            if (result.isEmpty()) throw IOException("No public videos available here")
            return result
        }

        fun clip(post: JSONObject): TikTokClip? {
            if (post.optBoolean("privateItem") || post.optBoolean("isProhibited") ||
                post.optBoolean("takeDown") || post.optBoolean("forFriend") || post.has("imagePost")
            ) return null
            val id = post.optString("id")
            val author = post.optJSONObject("author")?.optString("uniqueId") ?: post.optString("authorUniqueId")
            val source = parse("$SITE/@$author/video/$id") ?: return null
            val video = post.optJSONObject("video") ?: post
            val stream = mediaUrl(video.optString("playAddr")) ?: return null
            val cover = mediaUrl(video.optString("cover", video.optString("coverUrl")))
            val headers = mutableMapOf("Referer" to "$SITE/", "User-Agent" to AGENT)
            // A new jar per page. Only pass cookies matching the playback host.
            if (stream.host.endsWith(".tiktok.com")) {
                val cookie = cookies.get(stream, emptyMap())["Cookie"]?.joinToString("; ").orEmpty()
                if (cookie.isNotBlank()) headers["Cookie"] = cookie
            }
            return TikTokClip(
                id, post.optString("desc").trim().ifBlank { "@$author" },
                "@$author", cover?.toString().orEmpty(), source, stream.toString(), headers, TikTokCounts.from(post)
            )
        }
    }

    private fun fetch(url: String, followShortLink: Boolean = false): Page {
        var uri = URI(url)
        val jar = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
        repeat(5) {
            val request = uri.toURL().openConnection() as HttpURLConnection
            try {
                request.instanceFollowRedirects = false
                request.useCaches = false
                request.connectTimeout = 8_000
                request.readTimeout = 10_000
                request.setRequestProperty("User-Agent", AGENT)
                request.setRequestProperty("Accept", "text/html")
                val code = request.responseCode
                jar.put(uri, request.headerFields)
                if (followShortLink && code in listOf(301, 302, 303, 307, 308)) {
                    val next = request.getHeaderField("Location")?.let { parse(uri.resolve(it).toString()) }
                        ?: throw IOException("Use the full TikTok video link")
                    uri = URI(next)
                } else {
                    if (code == 429) throw IOException("TikTok rate limit. Try again later.")
                    if (code != 200) throw IOException("TikTok unavailable ($code)")
                    val bytes = ByteArrayOutputStream()
                    request.inputStream.use { stream ->
                        val chunk = ByteArray(8192)
                        while (true) {
                            val n = stream.read(chunk)
                            if (n < 0) break
                            if (bytes.size() + n > MAX_BYTES) throw IOException("TikTok page too large")
                            bytes.write(chunk, 0, n)
                        }
                    }
                    return Page(uri, bytes.toString("UTF-8"), jar)
                }
            } finally {
                request.disconnect()
            }
        }
        throw IOException("Too many redirects, use a full video link")
    }
}
