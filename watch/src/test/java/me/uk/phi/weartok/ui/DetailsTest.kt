package me.uk.phi.weartok.ui

import org.junit.Assert.*
import org.junit.Test

class DetailsTest {
    private fun wrap(value:String,limit:Int=3)=captionLines(value,limit,{ i->if(i==0) 12f else 8f }) {
        it.codePointCount(0,it.length).toFloat()
    }

    @Test fun concentricLinesWrapAndExpandWithoutSplittingSurrogates() {
        assertEquals(listOf("A short line"),wrap("A short line"))
        val full="A short line small 🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈🐈"
        val rows=wrap(full)
        assertEquals(3,rows.size)
        assertTrue(rows.last().endsWith("…"))
        assertTrue(rows.drop(1).all { it.codePointCount(0,it.length)<=8 })
        val expanded=wrap(full,Int.MAX_VALUE)
        assertEquals(full.replace(" ",""),expanded.joinToString("").replace(" ",""))
        assertTrue(expanded.all { it.isNotBlank() && !it.last().isHighSurrogate() })
    }

    @Test fun resumeUsesTheSameQueueAndOffsetUntilExplicitRefresh() {
        fun item(id:String)=Item(id,"",url=id) { error("No media fetch in this test") }
        val session=ForYouSession()
        val feed=VideoQueue(listOf(item("one"),item("two")))
        assertNull(session.queue)
        session.replace(feed)
        session.remember(feed,1,5321)
        session.remember(VideoQueue(listOf(item("search"))),0,0)
        assertSame(feed,session.queue)
        assertEquals(1,session.index)
        assertEquals(5321L,session.positionMs)
        session.replace(VideoQueue(listOf(item("new"))))
        assertEquals(0,session.index)
        assertEquals(0L,session.positionMs)
    }

    @Test fun compactCountersDistinguishZeroAndMissing() {
        assertEquals("–",compactCount(null))
        assertEquals("0",compactCount(0))
        assertEquals("999",compactCount(999))
        assertEquals("1K",compactCount(1000))
        assertEquals("12.3K",compactCount(12345))
        assertEquals("999K",compactCount(999999))
        assertEquals("1.2M",compactCount(1234567))
        assertEquals("3.2B",compactCount(3200000000))
    }
}
