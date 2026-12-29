package uk.me.phi.weartok.ui

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor

class SocialWorkerTest {
    private val tasks=mutableListOf<Runnable>()
    private val work=Executor { tasks.add(it) }
    private var now=100L
    private fun status(flag:String)=JSONObject().put("flags",JSONObject().put("save",flag))

    @Test fun menuJoinsPreparationAndExpiresStaleState() {
        val social=SocialWorker(work,{now}) { status("off") }
        val read=social.status("current")
        assertSame(read,social.status("current"))
        tasks.single().run()
        assertSame(read,social.status("current"))
        now+=30001
        assertNotSame(read,social.status("current"))
    }

    @Test fun skippingAndLeavingDropQueuedWork() {
        val requests=mutableListOf<String>()
        val social=SocialWorker(work,{now}) { requests.add(it);status("on") }
        val stale=social.status("old")
        val current=social.status("current")
        tasks.forEach { it.run() }
        assertNull(stale.get())
        assertNotNull(current.get())
        assertEquals(listOf("current"),requests)
        social.status("leaving")
        social.invalidate()
        tasks.last().run()
        assertEquals(listOf("current"),requests)
    }

    @Test fun failedOrUnknownReadsAreNotReused() {
        var count=0
        val social=SocialWorker(Executor { it.run() },{now}) {
            count++
            if (count==1) error("No phone")
            status(if(count==2) "unknown" else "on")
        }
        assertNull(social.status("video").get())
        assertEquals("unknown",social.status("video").get()!!.getJSONObject("flags").getString("save"))
        assertEquals("on",social.status("video").get()!!.getJSONObject("flags").getString("save"))
        assertEquals(3,count)
    }

    @Test fun partialStatusRetainsCreatorAndConfirmedChanges() {
        val social=SocialWorker(Executor { it.run() },{now}) {
            status("unknown").put("creator",JSONObject().put("photo","image"))
        }
        val first=social.status("a")
        assertSame(first,social.status("a"))
        social.reaction("a","like",true)
        val updated=social.status("a").get()!!
        assertEquals("on",updated.getJSONObject("flags").getString("like"))
        assertEquals("image",updated.getJSONObject("creator").getString("photo"))
        assertFalse(first.get()!!.getJSONObject("flags").has("like"))
        assertFalse(social.status("b").get()!!.getJSONObject("flags").has("like"))
    }

    @Test fun commentsJoinInFlightAndExpireAfterPostingOrTimeout() {
        val requests=mutableListOf<String>()
        val social=SocialWorker(work,{now},work,{
            requests.add(it)
            JSONObject().put("comments",org.json.JSONArray().put("comment"))
        }) { status("on") }
        val old=social.firstComments("old")
        val read=social.firstComments("current")
        assertSame(read,social.firstComments("current"))
        tasks.forEach { it.run() }
        assertNull(old.get())
        assertEquals(listOf("current"),requests)
        assertSame(read,social.firstComments("current"))
        social.invalidateComments("current")
        val newer=social.firstComments("current")
        assertNotSame(read,newer)
        tasks.last().run()
        now+=30000
        assertNotSame(newer,social.firstComments("current"))
        social.invalidate()
        tasks.last().run()
        assertEquals(2,requests.size)
    }
}
