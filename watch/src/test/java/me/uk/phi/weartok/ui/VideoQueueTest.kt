package me.uk.phi.weartok.ui

import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class VideoQueueTest {
    private val now=Executor { it.run() }
    private fun item(url:String)=Item("Video","",url=url) { error("Should never load media") }
    private val first=item("https://www.tiktok.com/@mock/video/1111111111111111111")
    private val same=item("https://www.tiktok.com/@mock/video/1111111111111111111")
    private val second=item("https://www.tiktok.com/@mock/video/2222222222222222222")

    @Test fun overlappingBatchesAppendOnce() {
        val tasks=mutableListOf<Runnable>()
        val worker=Executor { tasks.add(it) }
        val queue=VideoQueue(listOf(first)) { listOf(same,second,second) }
        queue.extend(worker,now)
        queue.extend(worker,now,true)
        assertTrue(queue.loading)
        tasks.single().run()
        assertFalse(queue.loading)
        assertEquals(2,queue.size)
        assertSame(first,queue[0])
        assertSame(second,queue[1])
    }

    @Test fun duplicatesRetryOnceThenWaitForUser() {
        var calls=0
        val queue=VideoQueue(listOf(first)) { if (++calls<3) listOf(same) else listOf(second) }
        queue.changed={}
        queue.extend(now,now)
        assertNotNull(queue.problem)
        queue.extend(now,now)
        assertEquals(2,calls)
        queue.extend(now,now,true)
        assertEquals(2,queue.size)
        assertNull(queue.problem)
    }

    @Test fun temporaryEmptyPhonePageRecoversAndFiltersTikTokIds() {
        val post=item("https://www.tiktok.com/@creator/video/1234567890123456789")
        val duplicate=item(post.url+"?test")
        var calls=0
        val queue=VideoQueue(listOf(post)) {
            if (++calls==1) throw FeedUnavailable("No links. Check phone feed")
            listOf(duplicate,item(post.url.replace("89","55")))
        }
        queue.changed={}
        queue.extend(now,now)
        assertEquals(2,queue.size)
        assertNull(queue.problem)
    }

    @Test fun finiteAndDisconnectedSourcesStayIntact() {
        val local=VideoQueue(listOf(first))
        assertFalse(local.expandable)
        val search=VideoQueue(listOf(first)) { emptyList() }
        search.extend(now,now)
        assertFalse(search.expandable)
        val phone=VideoQueue(listOf(first)) { throw FeedUnavailable("Link on phone") }
        phone.extend(now,now)
        assertSame(first,phone[0])
        assertEquals("Link on phone",phone.problem)
    }

    @Test fun recoverAfterTimeoutWithoutReplacingSessionOrLoadingWhilePaused() {
        var calls=0
        val queue=VideoQueue(listOf(first)) {
            if (++calls==1) throw FeedUnavailable("Phone refresh timed out")
            listOf(same,second)
        }
        queue.extend(now,now,retryOnce=false)
        assertTrue(queue.canRetry)
        queue.active=false
        queue.extend(now,now,retry=queue.canRetry,retryOnce=false)
        assertEquals(1,calls)
        queue.active=true
        queue.extend(now,now,retry=queue.canRetry,retryOnce=false)
        assertFalse(queue.canRetry)
        assertSame(first,queue[0])
        assertSame(second,queue[1])
        assertNull(queue.problem)
    }

    @Test fun expiredLinkDoesNotScheduleMorePhoneRequests() {
        var calls=0
        val queue=VideoQueue(listOf(first)) { calls++; throw FeedUnavailable("Link TikTok For You on phone") }
        queue.changed={}
        queue.extend(now,now)
        assertFalse(queue.canRetry)
        assertEquals(1,calls)
    }

    @Test fun smallPagesFillAheadWithoutWaitingForTheNextSwipe() {
        var calls=0
        val queue=VideoQueue(listOf(first,second)) {
            calls++
            listOf(item("https://www.tiktok.com/@creator/video/"+(1234567890123456000L+calls)))
        }
        val tasks=mutableListOf<Runnable>()
        val executor=Executor { tasks.add(it) }
        repeat(7) {
            assertTrue(queue.needsPage(0,8))
            queue.extend(executor,now,retryOnce=false)
            assertFalse(queue.needsPage(0,8))
            tasks.removeAt(0).run()
        }
        assertFalse(queue.needsPage(0,8))
        assertTrue(queue.needsPage(1,8))
        queue.active=false
        assertFalse(queue.needsPage(1,8))
        assertEquals(7,calls)
    }

    @Test fun refillStopsAtAnEmptyPageOrARevokedLink() {
        val ended=VideoQueue(listOf(first)) { emptyList() }
        ended.extend(now,now)
        assertFalse(ended.needsPage(0,8))
        val revoked=VideoQueue(listOf(first)) { throw FeedUnavailable("Link TikTok For You on phone") }
        revoked.extend(now,now)
        assertFalse(revoked.needsPage(0,8))
    }
}
