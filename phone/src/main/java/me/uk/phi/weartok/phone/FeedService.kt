package me.uk.phi.weartok.phone

import com.google.android.gms.tasks.Tasks
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import android.os.*
import android.view.View
import android.webkit.*
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.gms.wearable.WearableListenerService
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject

internal enum class FeedStep { WAIT, ADVANCE, RELOAD, SIGN_IN, VERIFY }

/** Keep slow pages alive, but give a settled blank layout one fresh navigation. */
internal fun emptyFeedStep(layout:String?, polls:Int, reloaded:Boolean):FeedStep = when (layout) {
    "verify" -> FeedStep.VERIFY
    "login" -> FeedStep.SIGN_IN
    "blank","cards" -> when {
        polls>=7 && !reloaded -> FeedStep.RELOAD
        polls%2==0 -> FeedStep.ADVANCE
        else -> FeedStep.WAIT
    }
    else -> FeedStep.WAIT
}

/** Wear OS starts this listener on demand. Reclaim a paused feed when the watch asks for more. */
class FeedService : WearableListenerService() {
    private val requestId = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val handler = Handler(Looper.getMainLooper())
    private var page: WebView? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private fun active(site: FeedSite) = FeedLink.remaining(this,site) > 0

    // This callback runs on the WearableListenerService worker. Keep the binding
    // alive until the reply has been submitted. Only the main thread touches WebView.
    override fun onMessageReceived(event: MessageEvent) {
        val site = FeedSite.entries.firstOrNull { event.path == "/weartok/feed/v1/" + it.key } ?: return
        if (event.data.size != 36) return
        val id = String(event.data, Charsets.UTF_8)
        if (!requestId.matches(id)) return
        val answer = CompletableFuture<JSONObject>()
        fun unlinked() = JSONObject().put("error","Link " + site.label + " on phone")
        if (!active(site)) answer.complete(unlinked())
        else handler.post {
            if (!answer.isDone) refresh(site) { answer.complete(it) }
        }
        val data = try {
            answer.get(17,TimeUnit.SECONDS)
        } catch (_: Exception) {
            answer.cancel(false)
            JSONObject().put("error","Phone refresh timed out")
        }
        val reply = if (active(site)) data else unlinked()
        runCatching {
            Tasks.await(Wearable.getMessageClient(this).sendMessage(event.sourceNodeId,
                "/weartok/feed-reply/v1/$id",reply.toString().toByteArray()),2,TimeUnit.SECONDS)
        }
    }

    private fun refresh(site: FeedSite, reply: (JSONObject) -> Unit) {
        fun error(reason: String) {
            android.util.Log.d("WearTokFeed",reason)
            reply(JSONObject().put("error", reason))
        }
        if (page != null) return error("Already refreshing")
        val deadline=FeedLink.deadline(this,site,false)
        if (deadline==0L) return error("Feed link stopped")
        fun batch(clips:List<Pair<String,String>>):JSONObject {
            val items=JSONArray()
            clips.forEach { (title,url) -> items.put(JSONObject().put("title",title).put("url",url)) }
            return JSONObject().put("version",1).put("items",items)
        }
        val preview=BrowserPages.preview.take(deadline,SystemClock.elapsedRealtime())
        if (preview.isNotEmpty()) {
            android.util.Log.d("WearTokFeed","Setup sync returned "+preview.size+" links")
            return reply(batch(preview))
        }
        val cached=BrowserPages.feed.take(deadline,site::isFeed)
        val previous=if(cached!=null) BrowserPages.feed.previous else emptySet()
        val view = cached ?: runCatching { WebView(applicationContext) }.getOrNull() ?: return error("Open the feed on phone")
        page = view
        fun fail(reason: String) {
            if (page !== view) return
            closePage()
            error(reason)
        }
        var started=false
        var polls=0
        val recovering=cached!=null && previous.isEmpty()
        var continuing=cached!=null && !recovering
        var reloaded=false
        fun advance() {
            val selector="article,[data-e2e=feed-item],[data-e2e=recommend-list-item-container]"
            view.evaluateJavascript("""(() => {
                const cards=document.querySelectorAll('$selector');
                const articles=[...document.querySelectorAll("article")];
                const current=articles.findIndex(card=>{
                    const r=card.getBoundingClientRect();
                    return Math.min(innerHeight,r.bottom)-Math.max(0,r.top)>innerHeight/2;
                });
                const active=articles[current];
                const shared=active && !active.querySelector("a[href]") &&
                    active.parentElement?.parentElement?.querySelector('[data-e2e="video-author-avatar"]');
                const target=shared ? articles[current+1] : cards[cards.length-1];
                if(target) target.scrollIntoView({block:shared?"center":"end",behavior:"instant"});
                else window.dispatchEvent(new Event("resize"));
                window.dispatchEvent(new Event("scroll"));
            })()""",null)
        }
        fun read() {
            if (page !== view) return
            if (FeedLink.deadline(this,site,false)!=deadline) return fail("Feed link stopped")
            if (!site.isFeed(view.url)) return fail("Check sign-in on phone")
            site.read(view) onClips@ { clips ->
                if (page !== view) return@onClips
                if (FeedLink.deadline(this,site,false)!=deadline) return@onClips fail("Feed link stopped")
                polls++
                fun reload() {
                    view.settings.loadsImagesAutomatically=true
                    reloaded=true
                    continuing=false
                    started=false
                    polls=0
                    view.loadUrl(site.home)
                    handler.postDelayed({
                        if (page===view && !started && site.isFeed(view.url)) { started=true; read() }
                    },2300)
                }
                if (continuing && clips.isNotEmpty() && clips.none { it.second !in previous }) {
                    if (polls<5) {
                        // Allow the fixed creator panel to catch up with a settling swipe.
                        if (polls%2==0) advance()
                        handler.postDelayed({ read() },600)
                    } else reload()
                } else if (clips.isEmpty()) {
                    // Inspect layout state only. Never return page text, cookies or account data.
                    view.evaluateJavascript("""(() => {
                        const visible=s=>[...document.querySelectorAll(s)].some(e=>e.getClientRects().length);
                        if (visible('#captcha_container,[id^=captcha-verify],iframe[src*="captcha"]')) return "verify";
                        if (visible('[data-e2e=login-modal],[data-e2e=login-title]')) return "login";
                        if (document.readyState==="loading") return "loading";
                        return document.querySelector('article,[data-e2e=feed-item],[data-e2e=recommend-list-item-container]') ? "cards" : "blank";
                    })()""") probe@ { state ->
                        if (page!==view) return@probe
                        if (FeedLink.deadline(this,site,false)!=deadline) return@probe fail("Feed link stopped")
                        when (val step=emptyFeedStep(state?.trim('"'),polls,reloaded)) {
                            FeedStep.VERIFY -> fail("Complete TikTok verification on phone")
                            FeedStep.SIGN_IN -> fail("Check TikTok sign-in on phone")
                            FeedStep.RELOAD -> {
                                android.util.Log.d("WearTokFeed","Blank For You page, refreshing once")
                                reload()
                            }
                            FeedStep.ADVANCE, FeedStep.WAIT -> {
                                if (step==FeedStep.ADVANCE) advance()
                                handler.postDelayed({ read() },700)
                            }
                        }
                    }
                } else {
                    android.util.Log.d("WearTokFeed","Sync returned "+clips.size+" links")
                    if (FeedLink.deadline(this,site,false)==deadline) {
                        BrowserPages.feed.keep(view,site,deadline,clips.map { it.second }.toSet())
                        page=null
                    }
                    reply(batch(clips))
                    closePage()
                }
            }
        }
        handler.postDelayed({
            if (page!==view) return@postDelayed
            // A late navigation can consume nearly the whole reply budget. Give the
            // next read one chance to resume it instead of starting cold every time.
            if (!recovering && site.isFeed(view.url) &&
                FeedLink.deadline(this,site,false)==deadline && (reloaded || polls<3)) {
                BrowserPages.feed.keep(view,site,deadline)
                page=null
                closePage()
                error("No links. Waiting for TikTok")
            } else fail("No links. Check phone feed")
        }, 15_000)
        try {
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WearTok:feed").apply { acquire(16_000) }
            if (cached==null) site.configure(view)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, true)
            view.settings.loadsImagesAutomatically = false
            view.settings.cacheMode = WebSettings.LOAD_DEFAULT
            view.webViewClient = object : FeedClient(site, true) {
                override fun blocked() {
                    handler.post { fail("Check sign-in on phone") }
                }
                override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    if (!site.isFeed(url)) blocked()
                }
                private fun startReading(url:String) {
                    if (!site.isFeed(url)) return blocked()
                    if (!started) {
                        started=true
                        handler.postDelayed({ read() }, 700)
                    }
                }
                override fun onPageCommitVisible(v:WebView, url:String) = startReading(url)
                override fun onPageFinished(v: WebView, url: String) = startReading(url)
                override fun onReceivedHttpError(v:WebView, request:WebResourceRequest, response:WebResourceResponse) {
                    if (!request.isForMainFrame) return
                    val reason=when (response.statusCode) {
                        429 -> "TikTok is limiting requests. Try later."
                        401,403 -> "Check TikTok sign-in on phone"
                        else -> "Feed unavailable on phone"
                    }
                    handler.post { fail(reason) }
                }
                override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) handler.post { fail("Feed unavailable on phone") }
                }
                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                    fail("Reopen the feed on phone")
                    return true
                }
            }
            // Detached WebViews need a viewport for the same card selectors used by the phone.
            val display = resources.displayMetrics
            view.measure(View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(display.heightPixels, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, display.widthPixels, display.heightPixels)
            if (cached!=null) {
                started=true
                view.onResume()
                if (!recovering) advance()
                handler.postDelayed({ read() },650)
                return
            }
            view.loadUrl(site.home)
            // A heavy page may keep loading scripts even after its initial posts arrive.
            handler.postDelayed({
                if (page===view && !started && site.isFeed(view.url)) {
                    started=true
                    read()
                }
            },2300)
        } catch (_: RuntimeException) {
            fail("Open the feed on phone")
        }
    }

    private fun closePage() {
        handler.removeCallbacksAndMessages(null)
        val current = page
        page = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        current?.destroy()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        closePage()
        super.onDestroy()
    }
}
