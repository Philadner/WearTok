package me.uk.phi.weartok.phone

import android.content.Context
import android.os.*
import android.view.View
import android.webkit.*
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.*
import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Paired watch requests are scoped to a single video and the current link. */
class RecentChatsService : SocialService()
class StatusService : SocialService()

open class SocialService : WearableListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var page: WebView? = null
    private var lock: PowerManager.WakeLock? = null

    companion object {
        private val path = Regex("/weartok/(?:social|recents|status)/v1/([a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})")
        private val seen = LinkedHashSet<String>()
        @Synchronized private fun accept(id: String): Boolean {
            if (!seen.add(id)) return false
            if (seen.size > 128) seen.remove(seen.first())
            return true
        }
    }

    private fun message(text: String) = JSONObject().put("message",text)
    private val uncertain get() = message("Couldn’t verify. Check before retrying.")

    override fun onMessageReceived(event: MessageEvent) {
        val id = path.matchEntire(event.path)?.groupValues?.get(1) ?: return
        val request = SocialRequest.parse(event.data) ?: return
        if ((this is RecentChatsService) != (request.action=="recents")) return
        if ((this is StatusService) != (request.action=="status")) return
        val trace=ActionTrace(this,request.action)
        trace.stage("received")
        val deadline = FeedLink.deadline(this,request.site,true)
        val answer = CompletableFuture<JSONObject>()
        val timeout = SystemClock.elapsedRealtime()+18_000
        fun authorized() = deadline != 0L && FeedLink.deadline(this,request.site,true) == deadline
        if (!accept(id)) return
        if (!authorized()) {
            answer.complete(message("On phone, link this feed with Allow watch actions."))
        } else main.post {
            if (!answer.isDone) {
                runCatching {
                    open(request,deadline,trace,{ !answer.isDone && SystemClock.elapsedRealtime()<timeout && authorized() }) {
                        answer.complete(it)
                    }
                }.onFailure { closePage(); answer.complete(uncertain) }
            }
        }
        val result = try { answer.get(19,TimeUnit.SECONDS) }
        catch (_: Exception) {
            trace.stage("timeout")
            answer.cancel(false)
            main.post { closePage() }
            uncertain
        }
        if (request.action=="recents" && result.has("peers") && authorized()) {
            Recipients.prepare(result)
        }
        if (request.action=="status" && authorized()) Recipients.creator(result)
        val reply = if (deadline != 0L && !authorized()) message("Link ended. Check before retrying.") else result
        trace.complete(reply)
        runCatching {
            Tasks.await(Wearable.getMessageClient(this).sendMessage(event.sourceNodeId,
                "/weartok/social-reply/v1/$id",reply.toString().toByteArray()),2,TimeUnit.SECONDS)
        }
    }

    private fun open(request: SocialRequest, deadline:Long, trace:ActionTrace, allowed: () -> Boolean, reply: (JSONObject) -> Unit) {
        if (!allowed() || page != null) return reply(message("Check watch link"))
        val code = assets.open("social.js").bufferedReader().use { it.readText() }
        val cache=if(request.sharing) BrowserPages.share else BrowserPages.video
        val recent=cache.take(deadline,request::matches)
        trace.stage(if (recent==null) "fresh" else "resumed")
        val view = recent ?: WebView(applicationContext)
        page = view
        lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"WearTok:action").apply { acquire(19_000) }
        var state = JSONObject().put("step","start")
        var started = false
        var evaluating = false
        fun finish(result: JSONObject) {
            if (page !== view) return
            if (!request.writes) {
                val count=result.optJSONArray("comments")?.length() ?: result.optJSONArray("peers")?.length()
                    ?: result.optJSONObject("flags")?.length() ?: 0
                android.util.Log.d("WearTokPage","Browser read complete, items="+count)
            }
            if (!request.writes && allowed() && request.matches(view.url) &&
                (result.has("comments") || result.has("peers") ||
                    (result.has("flags") && result.optJSONObject("flags")?.optString("save")!="unknown"))) {
                cache.keep(view,request.site,deadline)
                page=null
            }
            closePage()
            reply(result)
        }
        fun stopped() = finish(if (request.writes && (evaluating || state.optString("step") in setOf("sent","submitted")))
            uncertain else message(when (request.action) {
                "comments" -> "No comments loaded. Try again or check a different post."
                "recents" -> "No recipients on TikTok’s Share menu."
                "status" -> "Status unavailable. Tap to refresh."
                "share" -> if (state.optString("step")=="confirming") "Send unavailable. Check TikTok." else "No matching TikTok share option. Refresh status."
                "save" -> "Bookmark unavailable. Try refreshing status."
                else -> "Control unavailable. Check sign-in or video."
            }))
        fun runStep() {
            if (page !== view) return
            if (!allowed() || !request.matches(view.url)) return stopped()
            evaluating = true
            val expression = "("+code+")("+request.arguments()+","+state.toString()+")"
            view.evaluateJavascript(expression) { raw ->
                if (page !== view) return@evaluateJavascript
                if (!allowed() || !request.matches(view.url)) return@evaluateJavascript stopped()
                val result = runCatching { JSONObject(raw) }.getOrNull() ?: return@evaluateJavascript stopped()
                if (result.optString("step")!=state.optString("step")) trace.stage(result.optString("step"))
                trace.stage(result.optString("diagnostic"))
                if (request.action=="share" && result.has("peers")) {
                    val matched=Recipients.match(result,request.value)
                    if (matched==null) return@evaluateJavascript finish(message("Recipient changed. Refresh status."))
                    trace.stage("matched")
                    state=JSONObject().put("step","choose").put("peer",matched)
                    evaluating=false
                    main.post { runStep() }
                    return@evaluateJavascript
                }
                if (result.has("message")) {
                    // A fast local icon change can precede the site's network request.
                    // Keep the browser alive through that update, without clicking again.
                    if (request.action=="save" && result.optString("message")=="Favourited" &&
                        state.optString("step")=="sent" && !state.optBoolean("verified")) {
                        evaluating=false
                        main.postDelayed({ if (page===view) runStep() },1200)
                        trace.stage("verify")
                        state.put("verified",true)
                        return@evaluateJavascript
                    }
                    return@evaluateJavascript finish(result)
                }
                if (!result.has("step")) return@evaluateJavascript stopped()
                evaluating = false
                state = result
                main.postDelayed({ runStep() },if (request.writes) 400L else 300L)
            }
        }
        fun start(url: String) {
            if (page !== view || started || !request.matches(url)) return
            started = true
            main.postDelayed({ runStep() },300)
        }
        if (recent==null) request.site.configure(view)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view,true)
        view.settings.loadsImagesAutomatically = request.sharing || request.action=="status" || request.action=="save"
        view.webViewClient = object : FeedClient(request.site,true) {
            override fun acceptsPage(url: String) = request.matches(url)
            override fun blocked() { main.post { trace.stage("navigation"); stopped() } }
            override fun onPageStarted(v: WebView,url: String,icon: android.graphics.Bitmap?) {
                // A slow first navigation may be reported after the read fallback fired.
                // Never allow a second navigation during an account write.
                if (!request.matches(url) || (started && request.writes)) blocked()
            }
            override fun onPageCommitVisible(v: WebView,url: String) = start(url)
            override fun onPageFinished(v: WebView,url: String) = start(url)
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                stopped()
                return true
            }
        }
        val metrics = resources.displayMetrics
        view.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,View.MeasureSpec.EXACTLY))
        view.layout(0,0,metrics.widthPixels,metrics.heightPixels)
        main.postDelayed({ trace.stage("timeout"); stopped() },17_500)
        if (recent!=null) {
            started=true
            view.onResume()
            main.post { runStep() }
            return
        }
        view.loadUrl(request.page)
        // A detached browser may never report a visible commit on a media-heavy page.
        main.postDelayed({ if (page === view && !started) start(view.url.orEmpty()) },2300)
    }

    private fun closePage() {
        main.removeCallbacksAndMessages(null)
        val view = page
        page = null
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        view?.destroy()
    }

    override fun onDestroy() {
        closePage()
        super.onDestroy()
    }
}
