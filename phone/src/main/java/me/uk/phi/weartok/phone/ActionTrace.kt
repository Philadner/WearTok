package me.uk.phi.weartok.phone

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject

/** Keep a short history of fixed event codes in the debug app's private storage.
 * No page text, identifiers, pictures, URLs, exception strings or request bodies.
 */
internal class ActionTrace(private val app: Context, private val action:String) {
    private val enabled=app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
        action in setOf("status","recents","share","save")
    private val start=SystemClock.elapsedRealtime()
    private val history=mutableListOf<String>()

    @Synchronized fun stage(value:String) {
        if (!enabled || value !in codes || value==history.lastOrNull() || history.size>=24) return
        history.add(value)
        Log.d("WearTokAction","$action $value")
    }

    @Synchronized fun complete(reply:JSONObject) {
        if (!enabled) return
        stage(outcome(reply))
        val now=SystemClock.elapsedRealtime()
        val entry="$action ${now-start}ms "+history.joinToString(" ")
        synchronized(lock) {
            val prefs=app.getSharedPreferences("action_trace",Context.MODE_PRIVATE)
            val history=if (now-prefs.getLong("time",0L) in 0L..900_000L)
                prefs.getString("steps","").orEmpty().lines().filter { it.isNotBlank() }.takeLast(19)
            else emptyList()
            prefs.edit().putLong("time",now).putString("steps",(history+entry).joinToString("\n")).apply()
        }
    }

    companion object {
        private val lock=Any()
        private val codes=setOf("received","expired","fresh","resumed","ready","timeout","navigation","renderer",
            "invalid_page","sharing","choose","matched","checked","sent","confirming","submitted","verify",
            "missing","multiple","unlabelled","disabled","available","active","not_active","unavailable",
            "wrong_page","signin","mismatch","rejected","unverified","success","already","no_match",
            "picker","sheet_closed","sheet_open","editor","send_visible","dialog","blocked_selection",
            "save_known","save_unknown","recipients","no_reply","failed","share_open","no_share","settling")
        internal fun outcome(result:JSONObject):String {
            if (result.has("flags")) return if(result.optJSONObject("flags")?.optString("save") in setOf("on","off"))
                "save_known" else "save_unknown"
            if (result.has("peers")) return "recipients"
            val message=result.optString("message")
            return when {
                message=="TikTok reports sent" || message=="Favourited" -> "success"
                message.startsWith("Already active") -> "already"
                message.startsWith("Share unverified") || message.startsWith("Couldn’t verify") -> "unverified"
                message.startsWith("TikTok couldn’t") -> "rejected"
                message.startsWith("Recipient changed") -> "mismatch"
                message.startsWith("Check selection") -> "blocked_selection"
                message in setOf("Wrong video","Video changed") -> "wrong_page"
                message.startsWith("Sign in") -> "signin"
                message.startsWith("On phone") || message.startsWith("Link ended") -> "expired"
                else -> "unavailable"
            }
        }
    }
}
