package me.uk.phi.weartok.tiktok

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.CookieManager
import java.net.URI

class TikTokProviderTest {
    private val id = "1234567890123456789"
    private val site = URI("https://www.tiktok.com/")
    private val canonical = "https://www.tiktok.com/@a.name/video/$id"
    private val jar = CookieManager()
    private val page = TikTokProvider.Page(site, "", jar)

    @Test fun normalizesPublicLinks() {
        assertEquals(canonical, TikTokProvider.parse("https://m.tiktok.com/@a.name/video/$id/?ref=abc"))
        for (host in listOf("vt", "vm")) {
            val short = "https://$host.tiktok.com/ZZa2B3c4/"
            assertEquals(short, TikTokProvider.parse(short + "?tracking=off"))
        }
        val share = "https://www.tiktok.com/t/ZZa2B3c4/"
        assertEquals(share, TikTokProvider.parse(share + "#fragment"))
    }

    @Test fun rejectsForeignHostsAndUnexpectedPaths() {
        listOf(
            canonical.replace("https:", "http:"),
            canonical.replace(".com/", ".com.evil.test/"),
            canonical.replace(".com/", ".com@evil.test/"),
            canonical.replace(".com/", ".com:8080/"),
            canonical.replace("video/", "video/%2F"),
            "https://www.tiktok.com/@a.name/video/2",
            "https://vt.tiktok.com/../../bad",
            "https://www.tiktok.com/t/https://example.com",
            "https://www.tiktok.com/@a.name"
        ).forEach { assertNull(it, TikTokProvider.parse(it)) }
    }

    @Test fun acceptsOnlyCreatorHandlesAndProfileLinks() {
        for (name in listOf("a.name", "@a.name", "https://www.tiktok.com/@a.name/?lang=en")) {
            assertEquals("a.name", TikTokProvider.creatorHandle(name))
        }
        for (name in listOf("@", "@..", "@abc/def", "https://evil.test/@a.name", canonical)) {
            assertNull(TikTokProvider.creatorHandle(name))
        }
    }

    private fun post(stream: String = "https://v16.tiktokcdn-eu.com/video.mp4") =
        JSONObject().put("id", id).put("authorUniqueId", "a.name").put("playAddr", stream)

    @Test fun skipsRestrictedPostsAndDeduplicatesProfileCards() {
        val clips = page.clips(
            JSONArray().put(post().put("privateItem", true)).put(post().put("takeDown", true))
                .put(post().put("forFriend", true)).put(post().put("imagePost", JSONObject()))
                .put(post().put("desc", "Example")).put(post())
        )
        assertEquals("Example", clips.single().title)
        assertEquals(canonical, clips.single().sourceUrl)
        assertEquals("@a.name", clips.single().author)
    }

    @Test fun acceptsNestedVideoAndKeepsCookiesScoped() {
        jar.put(site, mapOf("Set-Cookie" to listOf("example=abc; Domain=.tiktok.com; Secure; Path=/")))
        val entry = JSONObject().put("id", id)
            .put("author", JSONObject().put("uniqueId", "a.name"))
            .put("video", JSONObject().put("playAddr", "https://v16.tiktok.com/video.mp4"))
        assertEquals("example=abc", page.clip(entry)!!.headers["Cookie"])
        assertFalse(page.clip(post())!!.headers.containsKey("Cookie"))
        assertNull(page.clip(post("https://exampletiktok.com/")))
        assertNull(page.clip(post("http://v16.tiktok.com/")))
    }

    @Test fun readsOnlyTheExpectedPageState() {
        val html = """<script id="other">{}</script><script id="__UNIVERSAL_DATA_FOR_REHYDRATION__"
            type="application/json">{"__DEFAULT_SCOPE__":{"a":123}}</script>"""
        assertEquals(123, TikTokProvider.Page(site, html, jar).scope().getInt("a"))
        assertThrows(IOException::class.java) { page.scope() }
        assertThrows(IOException::class.java) { page.clips(JSONArray()) }
    }

    @Test fun readsPostCountsIncludingZeroWithoutInventingMissingCounts() {
        val older=JSONObject().put("diggCount",32).put("commentCount",0)
            .put("shareCount","251").put("collectCount","-1")
        val newer=JSONObject().put("diggCount","3200000000").put("collectCount","45")
        assertEquals(TikTokCounts(3200000000L,0L,45L,251L),
            page.clip(post().put("stats",older).put("statsV2",newer))!!.counts)
        assertNull(page.clip(post().put("stats",older))!!.counts.saves)
        assertEquals(TikTokCounts(null,null,null,null),page.clip(post())!!.counts)
    }
}
