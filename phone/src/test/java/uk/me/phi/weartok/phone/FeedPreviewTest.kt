package uk.me.phi.weartok.phone

import org.junit.Assert.*
import org.junit.Test

class FeedPreviewTest {
    private val first="first" to "a"
    private val next="next" to "b"

    @Test fun immediateStartDoesNotRepeatTheSetupFeed() {
        val preview=FeedPreview()
        preview.offer(100000,1,listOf(first))
        assertEquals(listOf(first),preview.take(100000,2))
        assertTrue(preview.take(100000,3).isEmpty())
        preview.offer(100000,4,listOf(first,next))
        assertEquals(listOf(next),preview.take(100000,5))
    }

    @Test fun neverReplaysExpiredStoppedOrReplacedLinks() {
        val preview=FeedPreview()
        for ((link,time) in listOf(100000L to 60001L,200000L to 2L,0L to 2L)) {
            preview.offer(100000,1,listOf(first))
            assertTrue(preview.take(link,time).isEmpty())
        }
        preview.offer(15,1,listOf(first))
        assertTrue(preview.take(15,15).isEmpty())
        preview.offer(100,1,listOf(first))
        preview.clear()
        assertTrue(preview.take(100,3).isEmpty())
    }
}
