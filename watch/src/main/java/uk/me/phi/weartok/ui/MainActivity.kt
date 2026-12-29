package uk.me.phi.weartok.ui

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedDispatcher
import java.io.File
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val pool = Executors.newFixedThreadPool(3)
    private val images = Executors.newFixedThreadPool(2)
    @Volatile private var screen = 0
    private lateinit var column: LinearLayout
    private lateinit var scroll: ScrollView
    private var back: () -> Unit = { finish() }
    private val mode="tiktok"
    private val accent get() = Color.parseColor(Clips.accent)
    private val muted = 0xFFB9BBCC.toInt()
    private var player: Theater? = null
    private var remote: Remote? = null
    private var resultList: ListView? = null
    private var session: VideoQueue? = null
    private val quickSend=QuickSendCache()
    private val forYou=ForYouSession()
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    private val browsing=object:Runnable {
        override fun run() {
            if (session!=null && remote==null) {
                val source=mode
                pool.execute { runCatching { Feeds(applicationContext).browsing(source) } }
            }
            main.postDelayed(this,30_000L)
        }
    }
    private val size get() = resources.displayMetrics.widthPixels
    private fun dp(n:Int) = (resources.displayMetrics.density*n).toInt()

    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        File(getExternalFilesDir(null),"inbox/$mode").mkdirs()
        launch(intent)
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launch(intent)
    }
    private fun launch(i:Intent) {
        val url = i.getStringExtra("mirror").orEmpty()
        when {
            url.matches(Regex("http://127[.]0[.]0[.]1:18761/[0-9a-f]{32}/live[.]m3u8")) ->
                play(VideoQueue(listOf(Item("Live tab","Desktop"){ Stream(url) })),0,::menu,url)
            i.getBooleanExtra("home",false) -> queue(true)
            i.getBooleanExtra("inbox",false) -> queue(false)
            else -> modes()
        }
    }
    private fun clear() {
        screen++
        player?.let { current ->
            forYou.remember(session,current.currentIndex,current.elapsedMs)
        }
        session?.changed=null
        session=null
        resultList=null
        player?.close()
        player=null
        remote?.stop()
        remote=null
    }
    private fun list(previous:()->Unit) {
        clear()
        back=previous
        scroll=ScrollView(this).apply {
            setBackgroundColor(0xFF090B11.toInt())
            isVerticalScrollBarEnabled=true
            scrollBarStyle=View.SCROLLBARS_INSIDE_OVERLAY
            scrollBarDefaultDelayBeforeFade=1400
            isFocusableInTouchMode=true
            isFillViewport=true
        }
        column=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            setPadding(size/10,size/8,size/10,size/7)
        }
        scroll.addView(column,ViewGroup.LayoutParams(-1,-2))
        setContentView(scroll)
        scroll.requestFocus()
    }

    private fun label(s:String,sp:Int=13,color:Int=Color.WHITE):TextView =
        TextView(this).apply {
            text=s
            textSize=sp.toFloat()
            setTextColor(color)
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            gravity=Gravity.CENTER
            setPadding(dp(5),dp(3),dp(5),dp(4))
            column.addView(this, LinearLayout.LayoutParams(-1,-2))
        }
    private fun pill(text:String,tint:Int?=null,action:()->Unit):TextView =
        label(text,15,if (tint==null) Color.WHITE else Color.BLACK).apply {
            background=GradientDrawable().apply {
                cornerRadius=dp(32).toFloat()
                setColor(tint ?: 0xFF212430.toInt())
            }
            minHeight=dp(43)
            maxLines=2
            ellipsize=TextUtils.TruncateAt.END
            (layoutParams as LinearLayout.LayoutParams).topMargin=dp(5)
            setOnClickListener { action() }
        }

    private fun modes() {
        list { finish() }
        column.setPadding(size/7,size/13,size/7,size/9)
        label("WearTok",17).typeface=Typeface.DEFAULT_BOLD
        pill("♫   TikTok",Color.parseColor(Clips.accent)) { menu() }
        pill("Remote",0xFFBBABFF.toInt()){remoteMenu()}.apply {
            layoutParams.width=(size*.58f).toInt()
        }
    }

    private fun remoteMenu() {
        list(::modes)
        label("Remote",19)
        pill("Phone  ·  TikTok",Color.parseColor(Clips.accent)){ controls("phone") }
        pill("PC  ·  Media",0xFFB9ACFF.toInt()){ controls("pc") }
    }

    private fun controls(target:String) {
        list(::remoteMenu)
        label(if(target=="phone") "Phone  ·  TikTok" else "PC  ·  Media",14)
        val status=label("Double pinch for next",12,muted)
        val controller=Remote(this,target,status)
        remote=controller
        controller.start()
        pill("Next",if(target=="phone") Color.parseColor(Clips.accent) else 0xFFB9ACFF.toInt()){controller.send("next")}
        pill("Previous"){controller.send("previous")}
        if (target=="pc") pill("Play / pause"){controller.send("toggle")}
        pill("Volume +"){controller.send("volume-up")}
        pill("Volume −"){controller.send("volume-down")}
        pill("Done",action=::remoteMenu)
    }

    private fun menu() {
        list(::modes)
        label("TikTok",19,accent)
        pill("For You",accent){ queue(true) }
        pill(Clips.hint){ searchBox() }
        pill("Inbox"){ queue(false) }
        pill("Refresh feed"){ refreshOptions() }
        pill("Public clips"){ fetch("") }
        label("CREATORS",10,muted).letterSpacing=.12f
        Clips.picks.forEach { (label, query) -> pill(label){ fetch(query) } }
        pill("Main menu"){ modes() }
        pill("Controls"){
            list(::menu)
            label("Controls",17,accent)
            label("Swipe up or turn the crown for next. Swipe down for previous. Tap for controls. Double-tap the video to like it. Drag the ring to seek. Tap the speaker or triple-tap to switch the crown between video and volume. Hold for 2× speed and release to return to normal. Swipe left for reactions, sharing and comments. Pull down there to refresh. Pinch the screen to fit or fill. Double pinch your fingers to advance on supported watches.",13)
            pill("Back",accent,::menu)
        }
    }

    private fun searchBox() {
        list(::menu)
        label("Creator",16,accent)
        val input=EditText(this).apply {
            hint="@username"
            textSize=15f
            gravity=Gravity.CENTER
            isSingleLine=true
            imeOptions=EditorInfo.IME_ACTION_SEARCH
        }
        column.addView(input, LinearLayout.LayoutParams(-1,dp(48)))
        fun submit() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
            fetch(q)
        }
        input.setOnEditorActionListener { _,_,_ -> submit(); true }
        pill("Go",accent){submit()}
        input.requestFocus()
        input.postDelayed({ if (input.isAttachedToWindow) getSystemService(InputMethodManager::class.java).showSoftInput(input,0) },180)
    }

    private fun refreshOptions() {
        list(::menu)
        val source=mode
        val feeds=Feeds(applicationContext)
        label("For You",17,accent)
        pill("From phone",accent) {
            load("Phone feed",{ feeds.refresh(source,false) },"Link the matching feed in the phone app, then try again.",true,true){feeds.next(source,false)}
        }
        if (feeds.desktopLinked(source)) pill("From PC") {
            load("PC feed",{ feeds.refresh(source,true) },"Check the linked browser tab and try again.",true,true){feeds.next(source,true)}
        }
        pill("Last sync"){ queue(true,lastSync=true) }
        pill("Back",action=::menu)
    }

    private fun queue(home:Boolean,lastSync:Boolean=false) {
        if (home && !lastSync) {
            val previous=forYou.queue
            if (previous!=null) {
                play(previous,forYou.index,::menu,offsetMs=forYou.positionMs)
                return
            }
        }
        val name=if (!home) "Inbox" else "For You"
        val source=mode
        val feeds=Feeds(applicationContext)
        if (home && !lastSync && !feeds.desktopLinked(source)) {
            load("For You",{
                try { feeds.next(source,false) }
                catch (failure:FeedUnavailable) {
                    inbox(source,true).ifEmpty { throw failure }
                }
            },"Link TikTok For You on your phone.",true,true) { feeds.next(source,false) }
            return
        }
        if (home && !lastSync && feeds.desktopLinked(source)) {
            list(::menu)
            label(name,17,accent)
            pill("Refresh from PC",accent){
                load("PC feed",{ Feeds(applicationContext).refresh(source,true) },"Check your linked feed tab.",true,true){Feeds(applicationContext).next(source,true)}
            }
            pill("Last sync"){ load(name,{ inbox(source,true) },"Refresh the feed first.",isForYou=true){Feeds(applicationContext).next(source,true)} }
            pill("Back",action=::menu)
            return
        }
        load(name, { inbox(source,home) }, if (home)
            "Send your " + ("TikTok For You") + " feed from the phone or desktop companion." else "Share a video with WearTok on your phone or desktop.",
            isForYou=home,more=if (home) ({ Feeds(applicationContext).next(source,false) }) else null)
    }

    private fun fetch(query:String) {
        val request={ Clips.load(query) }
        load(query.ifBlank { "Public clips" }, request,
            "No public clips. Try a different creator or send a link.",
            more=if (query.isBlank()) request else null)
    }

    private fun load(title:String,request:()->List<Item>,empty:String,linked:Boolean=false,isForYou:Boolean=false,more:(()->List<Item>)?=null) {
        list(::menu)
        label(title.take(35),16,accent)
        column.addView(ProgressBar(this),LinearLayout.LayoutParams(dp(38),dp(38)))
        label("Loading…",12,muted)
        val token=screen
        pool.execute {
            val result=runCatching(request)
            runOnUiThread {
                if (token!=screen || isDestroyed) return@runOnUiThread
                val items=result.getOrNull().orEmpty()
                if (items.isEmpty()) {
                    list(::menu)
                    label(title.take(30),16,accent)
                    val detail=(result.exceptionOrNull() as? FeedUnavailable)?.message
                    label(detail ?: if (result.isFailure && !linked) "Couldn’t load videos. Check the connection or try later." else empty,13,muted)
                    if (!linked && (title=="Home" || title=="For You")) pill("Refresh feed",accent){refreshOptions()}
                    else pill("Retry",accent){load(title,request,empty,linked,isForYou,more)}
                    pill("Back",action=::menu)
                } else {
                    val queue=VideoQueue(items,more)
                    if (isForYou) {
                        forYou.replace(queue)
                        play(queue,0,::menu)
                    } else play(queue,0,{results(title,queue)})
                }
            }
        }
    }

    private fun results(title:String, items:VideoQueue, first:Int=0, offset:Int=0) {
        clear()
        back=::menu
        session=items
        val token=screen
        val view=ListView(this).apply {
            setBackgroundColor(0xFF090B11.toInt())
            isVerticalScrollBarEnabled=true
            scrollBarStyle=View.SCROLLBARS_INSIDE_OVERLAY
            scrollBarDefaultDelayBeforeFade=1400
            isFocusableInTouchMode=true
            divider=null
            dividerHeight=dp(5)
            setPadding(size/10,size/8,size/10,size/7)
            clipToPadding=false
        }
        resultList=view
        fun caption(name:String)=TextView(this).apply {
            text=name
            gravity=Gravity.CENTER
            textSize=15f
            setTextColor(accent)
            setPadding(dp(6),dp(10),dp(6),dp(10))
            minHeight=dp(44)
        }
        view.addHeaderView(caption(title.take(30)),null,false)
        val footer=caption("")
        view.addFooterView(footer,null,false)
        view.addFooterView(caption("Menu").apply { setOnClickListener { menu() } },null,false)
        fun card(index:Int):View {
            val item=items[index]
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                gravity=Gravity.CENTER
                setPadding(dp(6),dp(6),dp(6),dp(7))
                background=GradientDrawable().apply { cornerRadius=dp(19).toFloat(); setColor(0xFF20232E.toInt()) }
                setOnClickListener {
                    val pos=view.firstVisiblePosition
                    val top=(view.getChildAt(0)?.top ?: view.paddingTop)-view.paddingTop
                    play(items,index,{results(title,items,pos,top)})
                }
            }

            val image=item.thumbnail
            if (image.startsWith("https://")) {
                val thumb=ImageView(this).apply { scaleType=ImageView.ScaleType.CENTER_CROP; clipToOutline=true
                    background=GradientDrawable().apply { cornerRadius=dp(14).toFloat(); setColor(Color.BLACK) }
                }
                row.addView(thumb,LinearLayout.LayoutParams(-1,(size*.38).toInt()))
                images.execute {
                    if (token!=screen) return@execute
                    val bitmap=runCatching {
                        val c=URL(image).openConnection()
                        c.connectTimeout=4000
                        c.readTimeout=5000
                        c.getInputStream().use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                    runOnUiThread { if (token==screen) thumb.setImageBitmap(bitmap) }
                }
            }
            fun line(s:String,sp:Int,color:Int,lines:Int) {
                row.addView(TextView(this).apply {
                    text=s; textSize=sp.toFloat(); setTextColor(color)
                    gravity=Gravity.CENTER; maxLines=lines; ellipsize=TextUtils.TruncateAt.END
                    setPadding(dp(3),dp(3),dp(3),0)
                })
            }
            line(item.title,14,Color.WHITE,3)
            line(item.subtitle,11,muted,1)
            return row
        }
        val adapter=object:BaseAdapter() {
            override fun getCount()=items.size
            override fun getItem(position:Int)=items[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
                val item=getItem(position)
                if (convertView!=null && convertView.tag===item) return convertView
                return card(position).apply { tag=item }
            }
        }
        fun updateFooter() {
            footer.visibility=if (items.expandable) View.VISIBLE else View.GONE
            footer.text=items.problem?.let { "$it · Retry" } ?: "Loading…"
        }
        footer.setOnClickListener {
            items.extend(pool,mainExecutor,true)
            updateFooter()
        }
        items.changed={
            updateFooter()
            adapter.notifyDataSetChanged()
        }
        updateFooter()
        view.adapter=adapter
        view.setSelectionFromTop(first,offset)
        view.setOnScrollListener(object:AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v:AbsListView,state:Int) {}
            override fun onScroll(v:AbsListView,start:Int,visible:Int,total:Int) {
                if (visible>0 && token==screen && start+visible>=items.size-1)
                    items.extend(pool,mainExecutor)
            }
        })
        setContentView(view)
        view.requestFocus()
    }

    private fun play(items:VideoQueue, start:Int, previous:()->Unit, mirror:String?=null, offsetMs:Long=0L) {
        clear()
        session=items
        back=previous
        player=Theater(this,items,accent,mirror,pool,quickSend,previous)
        items.active=true
        player!!.open(start,offsetMs)
    }

    override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean {
        if (event.action==MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val delta=-event.getAxisValue(MotionEvent.AXIS_SCROLL)
            if (delta!=0f) player?.rotate(delta,event.eventTime) ?: resultList?.scrollListBy((delta*dp(34)).toInt()) ?: scroll.scrollBy(0,(delta*dp(34)).toInt())
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }
    override fun onPause() { main.removeCallbacks(browsing); session?.active=false; remote?.stop(); player?.pause(); super.onPause() }
    override fun onResume() { super.onResume(); browsing.run(); session?.active=true; remote?.start(); player?.resume() }
    override fun onDestroy() { clear(); quickSend.clear(); pool.shutdownNow(); images.shutdownNow(); super.onDestroy() }
}
