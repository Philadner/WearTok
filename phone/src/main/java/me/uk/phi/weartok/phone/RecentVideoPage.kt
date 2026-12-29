package me.uk.phi.weartok.phone

import android.os.*
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/** Main thread only. Keep paused views in memory while the linked watch is browsing. */
internal class PausedPage {
    private val main=Handler(Looper.getMainLooper())
    private var page: WebView?=null
    private var until=0L
    private var link=0L
    private val expired=Runnable { clear() }
    var previous=emptySet<String>()
        private set

    fun clear() {
        main.removeCallbacks(expired)
        val view=page
        page=null
        previous=emptySet()
        view?.destroy()
    }

    fun touch(deadline:Long) {
        if (page==null) return
        if (link!=deadline) return clear()
        main.removeCallbacks(expired)
        until=minOf(deadline,SystemClock.elapsedRealtime()+65_000L)
        main.postDelayed(expired,(until-SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }

    fun take(deadline:Long, matches:(String?)->Boolean):WebView? {
        val view=page ?: return null
        if (deadline!=link || SystemClock.elapsedRealtime()>=until || !matches(view.url)) {
            clear()
            return null
        }
        main.removeCallbacks(expired)
        page=null
        return view
    }

    fun keep(view:WebView, site:FeedSite, deadline:Long, links:Set<String> = emptySet()) {
        clear()
        previous=links
        page=view
        link=deadline
        view.webViewClient=object:FeedClient(site,true) {
            override fun acceptsPage(url:String)=false
            override fun onRenderProcessGone(v:WebView,detail:RenderProcessGoneDetail):Boolean {
                if (page===v) clear()
                return true
            }
        }
        view.onPause()
        touch(deadline)
    }
}

internal object BrowserPages {
    val video=PausedPage()
    val share=PausedPage()
    val feed=PausedPage()
    val preview=FeedPreview()
    fun clear() { video.clear(); share.clear(); feed.clear(); preview.clear() }
}

/** A heartbeat extends existing pages. It never opens a page or renews a link. */
class BrowserPresence : WearableListenerService() {
    override fun onMessageReceived(event:MessageEvent) {
        if (event.data.isNotEmpty()) return
        val site=FeedSite.entries.firstOrNull { event.path=="/weartok/browsing/v1/"+it.key } ?: return
        Handler(Looper.getMainLooper()).post {
            BrowserPages.feed.touch(FeedLink.deadline(this,site,false))
            val social=FeedLink.deadline(this,site,true)
            BrowserPages.video.touch(social)
            BrowserPages.share.touch(social)
        }
    }
}
