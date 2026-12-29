package me.uk.phi.weartok.phone

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SocialRequestTest {
    private val foreign="https://example.com/watch?v=abcdefghijk"
    private val tt="https://www.tiktok.com/@example/video/1234567890123456789"
    private fun request(url:String, action:String="like", value:String="", yes:Boolean=true) =
        SocialRequest.parse(JSONObject().put("url",url).put("action",action)
            .put("value",value).put("confirmed",yes).toString().toByteArray())

    @Test fun writesRequireReviewAndARecognisedAction() {
        assertNull(request(tt,yes=false))
        assertNull(request(tt,"post","Test",false))
        assertNotNull(request(tt,"comments",yes=false))
        assertNotNull(request(tt,"comments","12",false))
        assertNull(request(tt,"comments","-1",false))
        assertNull(request(tt,"comments","any",false))
        assertNull(request(tt,"unknown"))
        assertNull(request(tt,"like","unexpected"))
        assertNull(request(tt,"send","@"))
        assertNull(request(foreign,"send","example"))
        assertNotNull(request(tt,"send","example"))
        assertNull(request(tt,"post"," "))
        assertNull(request(tt,"post","x".repeat(151)))
        assertNull(request(tt,"post","bad\nvalue"))
        assertNotNull(request(tt,"post","A quote \" and emoji 🙂"))
    }

    @Test fun pageIdentityIsFixed() {
        val clip=request(tt)!!
        assertTrue(clip.matches("$tt?lang=en"))
        assertFalse(clip.matches(tt.replace("@example","@other")))
        assertNull(request(tt+"?foo"))
        assertNull(request("https://vm.tiktok.com/test123/"))
    }

    @Test fun sharePickerUsesOpaqueKeysAndStaysOnTheVideo() {
        val peer="fake-avatar-id"
        val key=Recipients.key(peer)
        val list=org.json.JSONArray().put(JSONObject().put("identity",peer))
        val result=JSONObject().put("peers",list)
        assertEquals(peer,Recipients.match(result,key))
        assertNull(Recipients.match(result,Recipients.key("wrong")))
        assertTrue(Recipients.allowedPhoto("https://p16.tiktokcdn.com/a.jpg"))
        assertFalse(Recipients.allowedPhoto("https://p16.tiktokcdn.com.evil.invalid/a.jpg"))
        assertFalse(Recipients.allowedPhoto("https://p16.tiktokcdn.com@127.0.0.1/a.jpg"))
        assertFalse(Recipients.allowedPhoto("http://p16.tiktokcdn.com/a.jpg"))
        assertNull(request(tt,"chat",key))
        assertNull(request(tt,"share",key,false))
        assertNull(request(foreign,"share",key))
        val share=request(tt,"share",key)!!
        assertTrue(share.sharing && share.writes)
        assertEquals(tt,share.page)
        assertFalse(share.matches("https://www.tiktok.com/messages?lang=en"))
        assertFalse(share.matches(tt+"0"))
        assertTrue(share.matches(tt))
        val menu=request(tt,"recents",yes=false)!!
        assertTrue(menu.sharing && !menu.writes)
        assertEquals(tt,menu.page)
        assertNull(request(foreign,"recents",yes=false))
    }

    @Test fun oversizedPicturesCannotDropTheShareRow() {
        val peers=org.json.JSONArray()
        repeat(12) { i-> peers.put(JSONObject().put("name","Person $i").put("key",Recipients.key("id$i"))
            .put("photo","A".repeat(6400))) }
        val reply=JSONObject().put("peers",peers)
        Recipients.fitReply(reply)
        assertTrue(reply.toString().toByteArray().size<=65536)
        assertEquals(12,peers.length())
        assertEquals(Recipients.key("id11"),peers.getJSONObject(11).getString("key"))
        assertFalse(peers.getJSONObject(0).getString("photo").isBlank())
    }
}
