package me.uk.phi.weartok.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.os.Message
import android.os.SystemClock
import android.content.Intent
import android.content.Context
import android.net.Uri
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.URI
import org.json.JSONArray

/** One fixed website per browser. Only these canonical feed routes permit export. */
internal enum class FeedSite(
    val key: String, val label: String, val home: String, val header: String
) {
    TIKTOK("tiktok", "TikTok For You", "https://www.tiktok.com/foryou", "WEARTOK_FYP_V1");

    companion object {
        fun from(key: String?) = entries.firstOrNull { it.key == key }
    }

    private fun hostOf(url: String?): String? {
        val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        return host.takeIf { uri.scheme == "https" && uri.rawAuthority == it }
    }

    fun allowedHost(url: String?): String? = runCatching {
        Uri.parse(url ?: return null).takeIf { it.scheme == "https" }?.host
    }.getOrNull()

    fun isFeed(url: String?): Boolean {
        val host = hostOf(url) ?: return false
        if (host !in setOf("$key.com", "www.$key.com", "m.$key.com")) return false
        val path = URI(url).rawPath
        return path == "/" || (this == TIKTOK && (path == "/foryou" || path == "/foryou/"))
    }

    /** No native JS bridge. The expression reads visible titles and public links only. */
    fun read(web: WebView, done: (List<Pair<String, String>>) -> Unit) {
        if (!isFeed(web.url)) return done(emptyList())
        val source = web.context.assets.open("home.js").bufferedReader().use { it.readText() }
        val call = "collectFyp()"
        web.evaluateJavascript("(() => {\n$source\nreturn $call;\n})()") { value ->
            if (value == null || value.length > 65_536 || !isFeed(web.url)) {
                done(emptyList())
                return@evaluateJavascript
            }
            val result = runCatching {
                val rows = JSONArray(value)
                val input = buildString {
                    append(header)
                    for (i in 0 until minOf(rows.length(), 40)) {
                        val row = rows.optJSONObject(i) ?: continue
                        val url = row.optString("url")
                        val title = row.optString("title")
                        if (url.any(Char::isWhitespace) || '\r' in title || '\n' in title) continue
                        append("\n$url $title")
                    }
                }
                HomeImport.parse(input)
            }.getOrDefault(emptyList())
            done(result)
        }
    }

    fun desktop(context: Context) = this == TIKTOK &&
        context.getSharedPreferences("browser", Context.MODE_PRIVATE).getBoolean("desktopTikTok", true)

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView, popup: Boolean = false) {
        web.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            if (!popup && desktop(web.context)) {
                useWideViewPort = true
                loadWithOverviewMode = true
                val engine = WebSettings.getDefaultUserAgent(web.context)
                    .substringAfter("AppleWebKit/").replace(" Mobile ", " ")
                userAgentString = "Mozilla/5.0 (X11; Linux; wv) AppleWebKit/$engine WearTok/0.1"
                if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                    val meta = UserAgentMetadata.Builder(WebSettingsCompat.getUserAgentMetadata(this))
                        .setMobile(false).build()
                    WebSettingsCompat.setUserAgentMetadata(this,meta)
                }
            }
            mediaPlaybackRequiresUserGesture = true
            domStorageEnabled = true
            javaScriptEnabled = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.setDownloadListener { _, _, _, _, _ -> }
    }
}

internal open class FeedClient(private val site: FeedSite, private val background: Boolean) : WebViewClient() {
    protected open fun blocked() {}

    protected open fun acceptsPage(url: String) = site.isFeed(url)

    private fun reject(request: WebResourceRequest): Boolean {
        val uri = request.url
        if (uri.scheme != "https") return true
        return background && request.isForMainFrame && !acceptsPage(uri.toString())
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val deny = reject(request)
        if (deny && request.isForMainFrame) blocked()
        return deny
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val media = background && (request.requestHeaders["Accept"].orEmpty().let {
            it.startsWith("audio/") || it.startsWith("video/")
        } ||
            request.url.path.orEmpty().endsWith(".mp4", true))
        if (!media && !reject(request)) return null
        return WebResourceResponse("text/plain", "utf-8", 403, "Unavailable", emptyMap(), null)
    }
}

class BrowserActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var site: FeedSite
    private lateinit var address: TextView
    private lateinit var status: TextView
    private lateinit var send: Button
    private lateinit var link: Button
    private var duration = LinkDuration.DAY
    private var allowActions = false
    private val tick = object : Runnable {
        override fun run() {
            if (disposed) return
            updateLink()
            main.postDelayed(this,15_000)
        }
    }
    private var loaded = false
    private var disposed = false
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        allowActions = state?.getBoolean("allowActions") == true
        duration = LinkDuration.entries.firstOrNull { it.name == state?.getString("duration") } ?: LinkDuration.DAY
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        site = FeedSite.from(intent.getStringExtra("mode")) ?: return finish()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101019.toInt())
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        fun row() = LinearLayout(this).also { layout.addView(it, -1, -2) }
        fun LinearLayout.action(label: String, click: () -> Unit) = Button(this@BrowserActivity).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setOnClickListener { click() }
        }.also { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        address = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(12, 20, 12, 8)
        }
        layout.addView(address, -1, -2)
        val top = row()
        top.action("Back") { back() }
        top.action("Feed") { web.loadUrl(site.home) }
        top.action("Reload") { web.reload() }
        top.action("Clear") { clearSites() }
        if (site==FeedSite.TIKTOK) {
            val actions = row()
            actions.action(if (site.desktop(this)) "Use mobile" else "Use desktop") {
                getSharedPreferences("browser", Context.MODE_PRIVATE).edit()
                    .putBoolean("desktopTikTok", !site.desktop(this)).apply()
                recreate()
            }
            actions.action("Log in") { web.loadUrl("https://www.tiktok.com/login") }
            actions.action("Email / phone") { web.loadUrl("https://www.tiktok.com/login/phone-or-email") }
        }
        web = WebView(this)
        site.configure(web)
        if (site == FeedSite.TIKTOK) {
            web.settings.setSupportMultipleWindows(true)
            web.webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView, dialog: Boolean, userGesture: Boolean, resultMsg: Message): Boolean {
                    if (!userGesture || isFinishing || disposed || loginDialog != null) return false
                    return openPopup(resultMsg)
                }
            }
        }
        web.webViewClient = object : FeedClient(site, false) {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                navigate(request)
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                loaded = false
                updatePage(url)
            }
            override fun onPageCommitVisible(view: WebView, url: String) {
                loaded = true
                updatePage(url)
                schedulePreview()
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, reload: Boolean) {
                updatePage(url)
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                dispose()
                finish()
                return true
            }
        }
        layout.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        status = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(0xFFCEC0FF.toInt())
            setPadding(16, 10, 16, 10)
        }
        layout.addView(status, -1, -2)
        val bottom = row()
        send = bottom.action("Send feed") { sendOnce() }
        link = bottom.action("Link watch") { linkOrStop() }
        bottom.action("Close") { finish() }
        setContentView(layout)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        updatePage(site.home)
        web.loadUrl(site.home)
    }

    private var loginDialog: Dialog? = null

    // Forward HTTPS navigation to the regular WebView. Never forward arbitrary
    // intent extras or automatically open an app on a background redirect.
    private fun navigate(request: WebResourceRequest): Boolean {
        val uri = request.url
        if (uri.scheme == "https" || uri.toString() == "about:blank") return false
        if (!request.isForMainFrame || !request.hasGesture()) return true
        val destination = if (uri.scheme == "intent") {
            runCatching { Intent.parseUri(uri.toString(),Intent.URI_INTENT_SCHEME).data }.getOrNull()
        } else uri
        if (destination != null && destination.scheme in setOf("https","tiktok","snssdk1233","snssdk1180","market")) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW,destination).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(this,"No app installed for this link",Toast.LENGTH_SHORT).show()
            }
        } else Toast.makeText(this,"This link needs a secure web address",Toast.LENGTH_SHORT).show()
        return true
    }

    // Provide window.opener and window.close for the site's own login flow.
    // The popup has the platform WebView identity, no feed reader or native JS bridge.
    private fun openPopup(result: Message): Boolean {
        val transport = result.obj as? WebView.WebViewTransport ?: return false
        val dialog = Dialog(this,android.R.style.Theme_Material_NoActionBar)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        val bar = LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        val host = TextView(this).apply {
            text = "Connecting…"
            textSize = 15f
            setPadding(20,18,12,18)
            setTextColor(Color.WHITE)
        }
        bar.addView(host,LinearLayout.LayoutParams(0,-2,1f))
        bar.addView(Button(this).apply {
            text="Close"
            isAllCaps=false
            setOnClickListener { dialog.dismiss() }
        })
        column.addView(bar)
        val child=WebView(this)
        site.configure(child,popup=true)
        child.webViewClient=object : FeedClient(site,false) {
            override fun shouldOverrideUrlLoading(view:WebView, request:WebResourceRequest)=navigate(request)
            override fun onPageStarted(view:WebView,url:String,icon:Bitmap?) {
                host.text=site.allowedHost(url)?.let { "https://$it" } ?: "Connecting…"
            }
            override fun onPageFinished(view:WebView,url:String) {
                host.text=site.allowedHost(view.url)?.let { "https://$it" } ?: "Connecting…"
            }
            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean {
                dialog.dismiss()
                return true
            }
        }
        child.webChromeClient=object : WebChromeClient() {
            override fun onCloseWindow(window:WebView) { dialog.dismiss() }
        }
        column.addView(child,LinearLayout.LayoutParams(-1,0,1f))
        dialog.setContentView(column)
        dialog.setOnDismissListener {
            loginDialog=null
            column.removeView(child)
            child.destroy()
            if (!disposed) web.requestFocus()
        }
        loginDialog=dialog
        dialog.show()
        dialog.window?.setLayout(-1,-1)
        transport.webView=child
        result.sendToTarget()
        return true
    }

    private fun updatePage(url: String?) {
        val host = site.allowedHost(url)
        address.text = host?.let { "https://$it" } ?: "Page blocked"
        send.isEnabled = loaded && site.isFeed(url)
        status.text = when {
            host == null -> "Use Feed to return."
            !loaded -> "Loading…"
            !site.isFeed(url) -> "After signing in, tap Feed to link this site to your watch."
            site.desktop(this) -> "Desktop site · Pinch to zoom. Tap Log in to choose an account."
            else -> "Scroll to load videos. Only titles and links are shared."
        }
        updateLink()
    }

    private val previewTask = Runnable { capturePreview(0) }

    private fun schedulePreview() {
        main.removeCallbacks(previewTask)
        main.postDelayed(previewTask,500)
    }

    private fun capturePreview(attempt:Int) {
        if (disposed || !loaded || loginDialog!=null || !site.isFeed(web.url)) return
        val link=FeedLink.deadline(this,site,false)
        if (link==0L) return
        site.read(web) { clips ->
            if (disposed || !site.isFeed(web.url) || FeedLink.deadline(this,site,false)!=link) return@read
            android.util.Log.d("WearTokFeed","Setup links="+clips.size)
            if (clips.isNotEmpty()) {
                BrowserPages.preview.offer(link,SystemClock.elapsedRealtime(),clips)
                status.text="Linked · ${clips.size} videos ready"
            } else if (attempt<3) {
                main.postDelayed({ capturePreview(attempt+1) },1300)
            }
        }
    }

    private fun sendOnce() {
        send.isEnabled = false
        site.read(web) { videos ->
            if (disposed || isFinishing) return@read
            send.isEnabled = true
            if (videos.isEmpty()) {
                status.text = "No video links found. Try scrolling or sharing individual links."
                return@read
            }
            val text = videos.joinToString("\n", prefix = site.header + "\n") { (title, url) -> "$url $title" }
            setResult(RESULT_OK, Intent().putExtra("feed", text))
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("duration",duration.name)
        outState.putBoolean("allowActions",allowActions)
        super.onSaveInstanceState(outState)
    }

    private fun updateLink() {
        val minutes = (FeedLink.remaining(this,site)+59_999L)/60_000L
        val time = if (minutes<60) "${minutes}m" else "${minutes/60}h ${minutes%60}m"
        link.text = if (minutes>0) "Stop · $time" else "Link watch"
        link.isEnabled = minutes>0 || send.isEnabled
    }

    private fun linkOrStop() {
        if (FeedLink.remaining(this,site)>0) {
            FeedLink.stop(this)
            main.postDelayed({ updateLink() }, 350)
            return
        }
        val options = android.widget.RadioGroup(this).apply {
            val inset = (20*resources.displayMetrics.density).toInt()
            setPadding(inset,0,inset,0)
            LinkDuration.entries.forEach { choice ->
                addView(android.widget.RadioButton(this@BrowserActivity).apply {
                    id = android.view.View.generateViewId()
                    text = choice.label
                    isChecked = choice == duration
                    setOnClickListener { duration = choice }
                })
            }
        }
        val check = android.widget.CheckBox(this).apply {
            text = "Allow watch actions · Like, favourite, follow, comments, show up to 12 Share suggestions and their photos, share videos by DM"
        }
        val choices = android.widget.ScrollView(this).apply {
            addView(LinearLayout(this@BrowserActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(options)
                addView(check,LinearLayout.LayoutParams(-1,-2).apply {
                    val inset = (20*resources.displayMetrics.density).toInt()
                    setMargins(inset,0,inset,inset)
                })
            })
        }
        AlertDialog.Builder(this).setTitle("Link " + site.label + "?")
            .setMessage("Keep the watch link running with a foreground service, even while locked. This can use more battery. When enabled, likes, follows and account saves take one gesture. Tap a suggested photo to share immediately. Review typed comments and handles before sending. Stop from the notification.")
            .setView(choices)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Link") { _, _ ->
                allowActions = check.isChecked
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 71)
                else startLink()
            }.show()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 71 && results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startLink()
        else status.text = "Allow notifications to see and stop a background link."
    }

    private fun startLink() {
        if (!loaded || !site.isFeed(web.url) || disposed) return
        if (getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled() != true) {
            status.text = "Enable notifications for WearTok to link."
            return
        }
        try {
            FeedLink.start(this,site,duration,allowActions)
            main.postDelayed({ updateLink() }, 500)
            schedulePreview()
        } catch (_: RuntimeException) {
            status.text = "Android couldn’t start the link. Use Send feed instead."
        }
    }

    private fun clearSites() {
        AlertDialog.Builder(this).setTitle("Clear browser data?")
            .setMessage("Stop the link and remove cookies, site storage and cache from the WearTok browser. Sent links stay on the watch.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                FeedLink.stop(this)
                web.stopLoading()
                web.clearCache(true)
                web.clearHistory()
                dispose()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies {
                    Toast.makeText(applicationContext, "Browser data cleared", Toast.LENGTH_SHORT).show()
                }
                finish()
            }.show()
    }

    private fun back() { if (!disposed && web.canGoBack()) web.goBack() else finish() }

    // The signed-in setup tab is separate from short-lived watch requests.
    // Keep sign-in forms and popups intact. Release only a linked, hidden feed.
    private val sleepTab = Runnable {
        if (!disposed && !isFinishing && loginDialog == null && site.isFeed(web.url) &&
            FeedLink.remaining(this,site) > 0) {
            dispose()
            finish()
        }
    }

    override fun onStart() {
        super.onStart()
        main.removeCallbacks(sleepTab)
    }

    override fun onStop() {
        if (::web.isInitialized && !disposed && !isFinishing && !isChangingConfigurations &&
            loginDialog == null && site.isFeed(web.url) && FeedLink.remaining(this,site) > 0) {
            main.postDelayed(sleepTab,45_000L)
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized && !disposed) {
            web.onResume()
            if (loaded) schedulePreview()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(web, false)
            tick.run()
        }
    }
    override fun onPause() {
        main.removeCallbacks(tick)
        if (::web.isInitialized && !disposed) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(web, true)
            web.onPause()
        }
        super.onPause()
    }
    private fun dispose() {
        if (!::web.isInitialized || disposed) return
        disposed = true
        loginDialog?.dismiss()
        main.removeCallbacksAndMessages(null)
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
    }
    override fun onDestroy() {
        dispose()
        super.onDestroy()
    }
}
