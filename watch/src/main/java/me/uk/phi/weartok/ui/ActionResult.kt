package me.uk.phi.weartok.ui

/** A green result requires a positive reply for this exact action. */
internal data class ActionResult(val label:String, val error:String?=null) {
    companion object {
        fun from(action:String, reply:String?):ActionResult {
            val message=reply?.takeIf { it.isNotBlank() } ?: if (action=="phone")
                "Check the phone connection." else "No reply from phone. Check before retrying."
            val state=message.removePrefix("Already active · ")
            val success=when (action) {
                "share","send" -> if (message=="TikTok reports sent") "Video shared" else null
                "post" -> message.takeIf { it=="Comment posted" || it=="Comment visible" }
                "phone" -> message.takeIf { it=="Tap phone notification" }
                "like" -> state.takeIf { it=="Liked" }
                "save" -> state.takeIf { it=="Favourited" }
                "follow" -> state.takeIf { it=="Following" }
                else -> null
            }
            if (success!=null) return ActionResult(success)
            val name=when (action) {
                "share","send" -> "Share"
                "post" -> "Comment"
                "phone" -> "Phone"
                "like" -> "Like"
                "save" -> "Save"
                "follow" -> "Follow"
                else -> "Status"
            }
            return ActionResult("$name · Tap for details",message)
        }
    }
}

/** Owned by the player, so reopening the menu cannot repeat a pending share. UI thread only. */
internal class ShareGate(private val clock:()->Long) {
    private val blocked=mutableMapOf<Pair<String,String>,Long>()
    fun start(video:String, recipient:String):Boolean {
        val now=clock()
        blocked.entries.removeAll { it.value<=now }
        return blocked.putIfAbsent(video to recipient,Long.MAX_VALUE)==null
    }
    fun finish(video:String, recipient:String) {
        blocked[video to recipient]=clock()+3000L
    }
}
