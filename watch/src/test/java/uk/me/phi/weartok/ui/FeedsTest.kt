package uk.me.phi.weartok.ui

import org.junit.Assert.*
import org.junit.Test

class FeedsTest {
    private val foreign = """{"version":1,"items":[{"url":"https://example.com/watch?v=6718335390845095173","title":"Mars"}]}"""
    private val tt = """{"version":1,"items":[{"url":"https://www.tiktok.com/@scout2015/video/6718335390845095173","title":"Dog"}]}"""
    @Test fun acceptsValidFeeds() {
        assertTrue(validateFeed("tiktok",tt).contains("Dog"))
    }
    @Test fun neverMixesSources() {
        assertThrows(IllegalArgumentException::class.java){validateFeed("tiktok",foreign)}
        assertThrows(IllegalArgumentException::class.java){validateFeed("other",tt)}
    }
    @Test fun rejectsMalformedData() {
        assertThrows(IllegalArgumentException::class.java){validateFeed("tiktok",tt.replace("tiktok.com","tiktok.com.example.com"))}
        assertThrows(IllegalArgumentException::class.java){validateFeed("tiktok",tt.replace("6718335390845095173","6718335390845095173&extra=1"))}
        assertThrows(IllegalArgumentException::class.java){validateFeed("tiktok","""{"version":1,"items":[]}""")}
    }
}
