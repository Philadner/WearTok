package uk.me.phi.weartok.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoHandoffTest {
    private val id = "123e4567-e89b-12d3-a456-426614174000"
    private val tiktok = "https://www.tiktok.com/@some.name/video/6718335390845095173"

    @Test fun routeRequiresOneUuid() {
        val route = "/weartok/open/v1/$id"
        assertEquals(id, VideoHandoff.idFor(route))
        assertNull(VideoHandoff.idFor("$route/next"))
        assertNull(VideoHandoff.idFor("/weartok/open/v1/invalid"))
        assertNull(VideoHandoff.idFor("/weartok/remote/v1/$id"))
    }

    @Test fun acceptsCanonicalAndShortTikTokLinks() {
        for (url in listOf(tiktok, "https://vt.tiktok.com/Z123a/", "https://vm.tiktok.com/Xyz_2",
            "https://www.tiktok.com/t/foo123/")) {
            assertEquals(VideoHandoff.Video("TikTok", url), VideoHandoff.parse(url.toByteArray()))
        }
    }

    @Test fun rejectsNonVideoLinksAndAmbiguousInput() {
        for (url in listOf(
            "", "intent://tiktok.com/", "https://www.tiktok.com/@person", "file:///sdcard/files",
            tiktok.replace("https:", "http:"), tiktok.replace("www.", "user@www."),
            tiktok.replace(".com/", ".com.evil.test/"), tiktok.replace(".com/", ".com:8443/"),
            tiktok.dropLast(9), tiktok + "&redirect=https://example.org", "$tiktok\n",
            tiktok.replace("video/", "video/%2F"), "$tiktok#test", "$tiktok trailing",
            "https://vt.tiktok.com/../../x", "https://www.tiktok.com/t/abcd/?param=bad"
        )) assertNull(url, VideoHandoff.parse(url.toByteArray()))
        assertNull(VideoHandoff.parse(ByteArray(1024)))
        assertNull(VideoHandoff.parse(tiktok.toByteArray() + byteArrayOf(0x80.toByte())))
    }
}
