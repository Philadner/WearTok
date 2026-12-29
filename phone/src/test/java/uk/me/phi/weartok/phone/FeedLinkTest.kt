package uk.me.phi.weartok.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedLinkTest {
    @Test fun dayHasHardExpiry() {
        val start=132_000L
        val expiry=start+LinkDuration.DAY.millis
        assertEquals(86_400_000L,linkRemaining("tiktok","tiktok",expiry,start))
        assertEquals(1L,linkRemaining("tiktok","tiktok",expiry,expiry-1))
        assertEquals(0L,linkRemaining("tiktok","tiktok",expiry,expiry))
        assertEquals(0L,linkRemaining("tiktok","tiktok",expiry,expiry+1))
    }

    @Test fun wrongSiteMissingOrInvalidDeadlineNeverAuthorizes() {
        assertEquals(0L,linkRemaining("other","tiktok",1000L,100L))
        assertEquals(0L,linkRemaining("other",null,1000L,100L))
        assertEquals(0L,linkRemaining("other","other",Long.MAX_VALUE,100L))
        assertEquals(listOf(15,60,180,1440),LinkDuration.entries.map { it.minutes })
    }
}
