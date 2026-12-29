package me.uk.phi.weartok.phone

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionTraceTest {
    @Test fun diagnosticCodesExcludePageTextAndUserData() {
        fun code(message:String)=ActionTrace.outcome(JSONObject().put("message",message))
        assertEquals("unavailable",code("User name or URL"))
        assertEquals("unverified",code("Share unverified. Check TikTok before retrying."))
        assertEquals("rejected",code("TikTok couldn’t save this video."))
        assertEquals("success",code("Favourited"))
        assertEquals("save_unknown",ActionTrace.outcome(JSONObject().put("flags",JSONObject().put("save","unknown"))))
        assertEquals("save_known",ActionTrace.outcome(JSONObject().put("flags",JSONObject().put("save","off"))))
    }
}
