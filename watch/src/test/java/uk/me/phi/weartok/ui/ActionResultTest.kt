package uk.me.phi.weartok.ui

import org.junit.Assert.*
import org.junit.Test

class ActionResultTest {
    @Test fun onlyAnExplicitShareReceiptTurnsGreen() {
        for (action in listOf("share","send")) {
            assertEquals(ActionResult("Video shared"),ActionResult.from(action,"TikTok reports sent"))
            for (reply in listOf(null,"","Share unverified. Check TikTok before retrying.",
                "Recipient changed. Refresh status.","Send unavailable. Check TikTok.","Liked","submitted")) {
                val result=ActionResult.from(action,reply)
                assertTrue(result.label.startsWith("Share"))
                assertFalse(result.error.isNullOrBlank())
            }
        }
    }

    @Test fun namesTheActionForEachReply() {
        for ((action,reply) in listOf("like" to "Liked","save" to "Favourited",
            "follow" to "Following","post" to "Comment posted",
            "post" to "Comment visible","phone" to "Tap phone notification")) {
            assertEquals(ActionResult(reply),ActionResult.from(action,reply))
            assertNotNull(ActionResult.from(action,"TikTok reports sent").error)
        }
        assertEquals(ActionResult("Liked"),ActionResult.from("like","Already active · Liked"))
        assertNotNull(ActionResult.from("like","Already active · Following").error)
    }

    @Test fun fullErrorIsRetainedOutsideTheShortLabel() {
        val message="Check before retrying. ".repeat(20)
        val result=ActionResult.from("save",message)
        assertTrue(result.label.startsWith("Save"))
        assertEquals(message,result.error)
    }

    @Test fun repeatedTapCannotSendTwiceEvenAfterASlowResponse() {
        var now=0L
        val gate=ShareGate { now }
        val sends=mutableListOf<String>()
        fun tap(video:String,recipient:String) {
            if (gate.start(video,recipient)) sends.add("$video/$recipient")
        }
        tap("clip","alice")
        tap("clip","alice")
        now+=20000
        tap("clip","alice")
        gate.finish("clip","alice")
        now+=500
        tap("clip","alice")
        tap("clip","bob")
        tap("next","alice")
        assertEquals(listOf("clip/alice","clip/bob","next/alice"),sends)
        now+=3000
        assertTrue(gate.start("clip","alice"))
    }
}
