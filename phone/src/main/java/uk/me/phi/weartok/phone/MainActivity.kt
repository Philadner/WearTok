package uk.me.phi.weartok.phone

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.*
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.*
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var form: LinearLayout
    private lateinit var status: TextView
    private lateinit var input: EditText
    private var file: Uri? = null
    private val purple = Color.rgb(190,171,255)
    private fun dp(n:Int) = (resources.displayMetrics.density * n).toInt()
    private fun label(s:String, size:Int=16): TextView = TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(0xFFE4E3EF.toInt())
        setPadding(0,dp(10),0,dp(10))
        form.addView(this)
    }
    private fun button(s:String, primary:Boolean=false, action:()->Unit) {
        form.addView(Button(this).apply {
            text = s
            isAllCaps = false
            setTextColor(if (primary) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                setColor(if (primary) purple else 0xFF282A39.toInt())
            }
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(10) })
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val scroll = ScrollView(this)
        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24),dp(54),dp(24),dp(60))
        }
        scroll.setBackgroundColor(0xFF101019.toInt())
        scroll.addView(form)
        setContentView(scroll)
        label("WEARTOK   /   PHONE",13).apply { setTextColor(purple); letterSpacing = .14f }
        label("Send to watch",32).setTypeface(Typeface.DEFAULT_BOLD)
        label("Share from TikTok, paste a link, or send a video for offline playback.")
        input = EditText(this).apply { hint = "Paste a video link"; maxLines = 3 }
        form.addView(input)
        button("Choose offline video  ·  up to 64 MiB") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"),24)
        }
        button("Send to watch",true) {
            val batch = HomeImport.parse(input.text.toString().trim())
            if (batch.isNotEmpty()) {
                val items = org.json.JSONArray()
                for ((title, url) in batch) items.put(org.json.JSONObject().put("title",title).put("url",url))
                val home = org.json.JSONObject().put("version",1).put("items",items).toString()
                submit("Home","","tiktok",null,home)
                return@button
            }
            val uri = file
            val link = Regex("https://[^\\s]+").find(input.text)?.value.orEmpty()
            if (uri != null && input.text.isBlank()) {
            } else {
                val host = Uri.parse(link).host.orEmpty().lowercase()
                val site = when {
                    host == "tiktok.com" || host.endsWith(".tiktok.com") -> "tiktok"
                    else -> { status.text = "Choose a video or paste a TikTok link."; return@button }
                }
                submit(intent.getStringExtra(Intent.EXTRA_SUBJECT)?.take(120) ?: "Shared video", link, site, null)
            }
        }
        status = label("Install WearTok on your watch first. Open Inbox on the watch after sending.").apply { setTextColor(purple) }
        label("Your feed",22).setTypeface(Typeface.DEFAULT_BOLD)
        label("Sign in to TikTok to send your For You feed or link your watch.",14)
        fun browser(mode:String) {
            startActivityForResult(Intent(this,BrowserActivity::class.java).putExtra("mode",mode),25)
        }
        button("TikTok For You") { browser("tiktok") }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            button("Enable links from watch") {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),42)
            }
        }
        label("Remote",22).setTypeface(Typeface.DEFAULT_BOLD)
        button("Set up TikTok control") { RemoteSetup.open(this) }
        button("Link a PC") { PcRemote.setup(this) }
        label("The watch keeps the latest 80 items, up to 512 MiB.",14)
        readShare(intent)
    }
    private fun submit(title:String, url:String, dest:String, video:Uri?, home:String?=null) {
        status.text = "Preparing transfer…"
        worker.execute {
            val id = UUID.randomUUID().toString()
            val tmp = File(cacheDir,id)
            val result = runCatching {
                val req = PutDataMapRequest.create("/weartok/v1/$id")
                req.dataMap.apply {
                    putString("title",title)
                    if (home != null) {
                        putString("home",home)
                        putLong("sent",System.currentTimeMillis())
                    }
                    putString("target",dest)
                    putString("url",url)
                    if (video != null) {
                        contentResolver.openInputStream(video)!!.use { src ->
                            tmp.outputStream().use { out ->
                                val block = ByteArray(65536)
                                var bytes = 0L
                                while (true) {
                                    val n = src.read(block)
                                    if (n < 0) break
                                    bytes += n
                                    require(bytes <= 64L*1024*1024) { "Choose a video under 64 MiB." }
                                    out.write(block,0,n)
                                }
                                require(bytes > 0) { "Empty video" }
                            }
                        }
                        putAsset("video",Asset.createFromUri(Uri.fromFile(tmp)))
                    }
                }
                Tasks.await(Wearable.getDataClient(this).putDataItem(req.asPutDataRequest().setUrgent()),120,TimeUnit.SECONDS)
                "Queued for " + "TikTok" + (if (home != null) ". Open your personal feed after sync." else ". Open Inbox after sync.")
            }.getOrElse { if (it is IllegalArgumentException) it.message else "Transfer failed. Check Play services and pairing." }
            tmp.delete()
            runOnUiThread { status.text = result }
        }
    }
    override fun onNewIntent(next:Intent) { super.onNewIntent(next); setIntent(next); readShare(next) }
    private fun readShare(intent:Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        input.setText(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        @Suppress("DEPRECATION")
        file = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.takeIf { it.scheme == "content" }
        if (file != null) { input.text.clear(); status.text = "Video ready. Tap Send to watch." }
    }
    @Deprecated("Activity result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode==25 && resultCode==RESULT_OK) {
            val feed=data?.getStringExtra("feed") ?: return
            val batch=HomeImport.parse(feed)
            if (batch.isEmpty()) return
            file=null
            input.setText(feed)
            status.text="Review the " + batch.size + " links above, then tap Send to watch."
            (form.parent as ScrollView).smoothScrollTo(0,0)
        } else if (requestCode==24 && resultCode==RESULT_OK) {
            file=data?.data
            input.text.clear()
            status.text="Video ready. Tap Send to watch."
        }
    }
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
