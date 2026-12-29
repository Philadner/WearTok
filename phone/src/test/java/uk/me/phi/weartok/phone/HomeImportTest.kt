package uk.me.phi.weartok.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeImportTest {
    private val fyp = "WEARTOK_FYP_V1"
    private val tt = "https://www.tiktok.com/@example.test/video/1234567890123456789"

    @Test fun keepsFirstTitleForEachVideoInOrder() {
        val second = "https://www.tiktok.com/@test/video/2234567890123456789"
        val input = "\uFEFF$fyp\r\n$tt 🚀  Mars\r\n$tt Duplicate\r\n$second Test\tclip\r\n"
        assertEquals(listOf("🚀 Mars" to tt, "Test clip" to second), HomeImport.parse(input))
        assertEquals(listOf("Mars" to tt), HomeImport.parse("$fyp\n$tt Mars\n$tt Duplicate"))
    }

    @Test fun rejectsInvalidLinksAndMixedSources() {
        for (text in listOf("", tt, "$fyp\n$tt", "$fyp\n$tt/ Test", "$fyp\n$tt?tracking=1 Title",
            "$fyp\nhttps://www.tiktok.com.evil/@test/video/1234567890123456789 Title",
            "WEARTOK_FYP_V2\n$tt Title", "$fyp\nhttps://www.tiktok.com/@test/video/1234 test")) {
            assertTrue(HomeImport.parse(text).isEmpty())
        }
    }

    @Test fun limitsUnicodeTitleLengthAndBatchSize() {
        val title = "😀".repeat(120)
        assertEquals(title, HomeImport.parse("$fyp\n$tt $title").single().first)
        assertTrue(HomeImport.parse("$fyp\n$tt $title!").isEmpty())
        val lines = (1..50).joinToString("\n") {
            "https://www.tiktok.com/@test/video/" + it.toString().padStart(19, '0') + " Test"
        }
        assertEquals(40, HomeImport.parse("$fyp\n$lines").size)
        assertTrue(HomeImport.parse("$fyp\n$tt Test\n" + "x".repeat(16_384)).isEmpty())
    }
}
