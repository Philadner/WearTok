package me.uk.phi.weartok.ui

import android.app.Activity
import android.app.Dialog
import android.app.KeyguardManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedDispatcher
import org.json.JSONObject
import java.util.concurrent.Executor

/** Activity-only. Never persisted, and never used as authority for a send. */
internal class QuickSendCache {
    val shares=ShareGate(android.os.SystemClock::elapsedRealtime)
    private val rows=RecipientSuggestions(android.os.SystemClock::elapsedRealtime)
    private val timer=android.os.Handler(android.os.Looper.getMainLooper())
    private val expire=Runnable { clear() }
    fun get(target:String)=rows.get(target)
    fun put(target:String,value:org.json.JSONArray) {
        rows.put(target,value)
        timer.removeCallbacks(expire)
        timer.postDelayed(expire,RecipientSuggestions.TTL)
    }
    fun clear() { timer.removeCallbacks(expire); rows.clear() }
}

/** A menu belongs to one video. Only typed comments and handles need a review screen. */
internal class ActionMenu(
    private val activity: Activity,
    private val item: Item,
    private val url: String?,
    private val accent: Int,
    private val jobs: Executor,
    private val fill: Boolean,
    private val quickSend: QuickSendCache,
    private val social: SocialWorker,
    private val status: BezelStatus,
    private val zoom: () -> Unit
) : Dialog(activity,android.R.style.Theme_Material_NoActionBar_Fullscreen) {
    private val feed = Feeds(activity.applicationContext)
    private val panel=DetailsPanel(context).apply {
        close={ this@ActionMenu.dismiss() }
        refresh={
            social.invalidate()
            quickSend.clear()
            showHome(true)
        }
    }
    private val body=panel.body
    private val scroll = ScrollView(context)
    private val column = LinearLayout(context)
    private var back: () -> Unit = { dismiss() }
    private var revision = 0
    private var commentView:ListView?=null
    private val size = context.resources.displayMetrics.widthPixels
    private fun dp(n: Int) = (context.resources.displayMetrics.density*n).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setWindowAnimations(0)
        scroll.overScrollMode=View.OVER_SCROLL_NEVER
        scroll.setBackgroundColor(0xFF090B11.toInt())
        scroll.isFillViewport = true
        scroll.isFocusableInTouchMode = true
        scroll.isVerticalScrollBarEnabled = true
        scroll.scrollBarDefaultDelayBeforeFade = 1500
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER
        column.setPadding(size/9,size/7,size/9,size/7)
        scroll.addView(column,ViewGroup.LayoutParams(-1,-2))
        body.addView(scroll,-1,-1)
        status.attachTo(panel)
        setContentView(panel)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        home()
    }

    // Preserve the player's touch stream until the original pointer lifts.
    private val previewFlags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

    fun reveal(pixels:Float) {
        panel.reveal(pixels)
        if (!isShowing) {
            window?.addFlags(previewFlags)
            show()
        }
    }

    fun settleOpen() {
        if (panel.exiting || !isShowing) return
        window?.clearFlags(previewFlags)
        panel.enter()
    }

    override fun dismiss() {
        if (!isShowing || !panel.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) {
            closeNow()
            return
        }
        if (panel.exiting) return
        revision++
        panel.exit { closeNow() }
    }

    fun closeNow() {
        panel.animate().cancel()
        super.dismiss()
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action==MotionEvent.ACTION_SCROLL && e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val amount=(-e.getAxisValue(MotionEvent.AXIS_SCROLL)*dp(34)).toInt()
            commentView?.scrollListBy(amount) ?: scroll.scrollBy(0,amount)
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }

    private fun screen(title: String, previous: () -> Unit = { dismiss() }) {
        revision++
        updateCaption=null
        panel.home=false
        panel.strip=null
        column.gravity=Gravity.CENTER
        column.setPadding(size/9,size/7,size/9,size/7)
        if (commentView!=null) {
            commentView=null
            body.removeAllViews()
            body.addView(scroll,-1,-1)
        }
        back = previous
        column.removeAllViews()
        scroll.requestFocus()
        scroll.scrollTo(0,0)
        if (title.isNotEmpty()) line(title,16,accent).typeface=Typeface.DEFAULT_BOLD
    }

    private fun line(name: String,sp: Int=13,color: Int=Color.WHITE): TextView =
        TextView(context).apply {
            text = name
            textSize = sp.toFloat()
            setTextColor(color)
            gravity = Gravity.CENTER
            setPadding(dp(5),dp(4),dp(5),dp(4))
            column.addView(this,LinearLayout.LayoutParams(-1,-2))
        }

    private fun button(name: String, primary: Boolean=false, click: () -> Unit) {
        val version=revision
        line(name,14,if (primary) Color.BLACK else Color.WHITE).apply {
            minHeight=dp(43)
            (layoutParams as LinearLayout.LayoutParams).topMargin=dp(5)
            background=GradientDrawable().apply {
                cornerRadius=dp(28).toFloat()
                setColor(if (primary) accent else 0xFF242735.toInt())
            }
            setOnClickListener { if (version==revision && isShowing) click() }
        }
    }

    private fun row(h: Int) = LinearLayout(context).apply {
        gravity=Gravity.CENTER
        column.addView(this,LinearLayout.LayoutParams(-1,dp(h)))
    }

    private fun icon(parent: LinearLayout, glyph: String, name: String, width: Int=68): SocialIcon {
        return SocialIcon(context,glyph,accent).apply {
            contentDescription=name
            parent.addView(this,LinearLayout.LayoutParams(dp(width),dp(44)).apply {
                setMargins(dp(3),dp(2),dp(3),dp(2))
            })
        }
    }

    private fun portrait(v: TextView,name: String,photo: String) {
        v.gravity=Gravity.CENTER
        v.textSize=17f
        v.setTextColor(Color.BLACK)
        v.background=GradientDrawable().apply { shape=GradientDrawable.OVAL; setColor(accent) }
        v.clipToOutline=true
        val bitmap=runCatching {
            val bytes=android.util.Base64.decode(photo,android.util.Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        }.getOrNull()
        if (bitmap!=null) {
            v.text=""
            v.foreground=android.graphics.drawable.BitmapDrawable(v.resources,bitmap).apply { gravity=Gravity.FILL }
        } else {
            val initial=name.removePrefix("@").ifEmpty { "?" }
            v.text=initial.substring(0,initial.offsetByCodePoints(0,1)).uppercase()
        }
    }

    private fun read(action: String, result: (JSONObject?) -> Unit) {
        val version=revision
        val target=requireNotNull(url)
        val response=if (action=="status") social.status(target) else
            java.util.concurrent.CompletableFuture.supplyAsync({
                runCatching { feed.social(target,action,"",false) }.getOrNull()
            },jobs)
        response.whenCompleteAsync({ data,_ ->
            if (isShowing && version==revision && !activity.isDestroyed) {
                val peers=data?.optJSONArray("peers")
                val flags=data?.optJSONObject("flags")
                val known=listOf("like","save","follow").count { flags?.optString(it) in setOf("on","off") }
                val photos=if (action=="status") {
                    if (data?.optJSONObject("creator")?.optString("photo").isNullOrBlank()) 0 else 1
                } else (0 until (peers?.length() ?: 0)).count {
                    !peers?.optJSONObject(it)?.optString("photo").isNullOrBlank()
                }
                android.util.Log.d("WearTokPage","Menu $action items="+(peers?.length() ?: known)+" thumbnails="+photos)
                result(data)
            }
        },activity.mainExecutor)
    }

    private fun contacts() {
        val version=revision
        val target=requireNotNull(url)
        val box=FrameLayout(context)
        column.addView(box,LinearLayout.LayoutParams(-1,dp(61)))
        val strip=HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled=false
            overScrollMode=View.OVER_SCROLL_NEVER
        }
        panel.strip=strip
        val peopleRow=LinearLayout(context).apply {
            gravity=Gravity.CENTER_VERTICAL
            setPadding(size/9,0,size/9,0)
        }
        strip.addView(peopleRow,FrameLayout.LayoutParams(-2,-1))
        box.addView(strip,-1,-1)
        val loading=ProgressBar(context).apply {
            indeterminateTintList=android.content.res.ColorStateList.valueOf(accent)
        }
        box.addView(loading,FrameLayout.LayoutParams(dp(25),dp(25),Gravity.CENTER))
        fun tile(name:String,key:String?,picture:String="") {
            val manual=key==null
            val card=LinearLayout(context).apply {
                orientation=LinearLayout.VERTICAL
                gravity=Gravity.CENTER
                contentDescription=if (manual) "Use @handle" else "Share video now with $name"
                setOnClickListener {
                    if (version!=revision || !isShowing || !unlocked()) return@setOnClickListener
                    if (key==null) {
                        compose(true)
                        return@setOnClickListener
                    }
                    if (!quickSend.shares.start(target,key)) return@setOnClickListener
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    send("share","Sharing video…",finish={ quickSend.shares.finish(target,key) }) {
                        feed.social(target,"share",key,true).optString("message")
                    }
                }
            }
            val photo=TextView(context)
            if (manual) {
                photo.apply {
                    gravity=Gravity.CENTER
                    text="@"
                    textSize=22f
                    setTextColor(Color.WHITE)
                    background=GradientDrawable().apply { shape=GradientDrawable.OVAL; setColor(0xFF2474EA.toInt()) }
                }
            } else portrait(photo,name,picture)
            card.addView(photo,LinearLayout.LayoutParams(dp(41),dp(41)))
            if (!manual) card.addView(TextView(context).apply {
                text=name; maxLines=1; textSize=11f
                setTextColor(Color.WHITE); gravity=Gravity.CENTER
                ellipsize=TextUtils.TruncateAt.END
            },LinearLayout.LayoutParams(-1,dp(18)))
            peopleRow.addView(card,LinearLayout.LayoutParams(maxOf(size/4,dp(47)),-1))
        }
        fun render(response:JSONObject?) {
            loading.visibility=View.GONE
            val people=response?.optJSONArray("peers")
            if (people!=null) for (i in 0 until minOf(people.length(),12)) {
                val person=people.optJSONObject(i) ?: continue
                val name=person.optString("name")
                val key=person.optString("key")
                if (name.isBlank() || !key.matches(Regex("[0-9a-f]{64}"))) continue
                tile(name,key,person.optString("photo"))
            }
            if (peopleRow.childCount==0) {
                peopleRow.addView(TextView(context).apply {
                    textSize=12f
                    setText(me.uk.phi.weartok.R.string.pull_to_refresh)
                    gravity=Gravity.CENTER
                    setTextColor(0xFFCED2DE.toInt())
                },LinearLayout.LayoutParams(size/2,-1))
                if (!status.isShown) status.show(ActionResult("Sharing · Details",
                    response?.optString("message") ?: "Share suggestions unavailable"))
            }
            tile("",null)
        }
        val cached=quickSend.get(target)
        if (cached!=null) {
            android.util.Log.d("WearTokPage","Menu cached recipients items="+cached.length())
            render(JSONObject().put("peers",cached))
        } else read("recents") { response ->
            response?.optJSONArray("peers")?.takeIf { it.length()>0 }?.let { quickSend.put(target,it) }
            render(response)
        }
    }

    private var post:PostDetails?=null
    private var updateCaption:((PostDetails)->Unit)?=null
    fun updatePost(details:PostDetails) {
        if (details.canonical!=url) return
        post=details
        updateCaption?.invoke(details)
        val n=with(details.counts) { listOfNotNull(likes,comments,saves,shares).size }
        android.util.Log.d("WearTokPage","Post counts available="+n)
    }

    private fun home()=showHome(false)

    private fun showHome(refresh:Boolean) {
        screen("")
        val url=this.url
        panel.home=true
        panel.refreshable=url!=null && "/video/" in url
        column.gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL
        column.setPadding(0,0,0,size/6)
        val caption=ArcCaption(context).apply { text=item.title }
        column.addView(caption,LinearLayout.LayoutParams(-1,-2))
        if (url!=null && "/video/" in url) {
            run {
                val handle=url.substringAfter("tiktok.com/").substringBefore("/")
                val counts=PostCounts(context)
                column.addView(counts,LinearLayout.LayoutParams(-1,-2))
                caption.onExpansion={ expanded -> counts.visibility=if (expanded) View.VISIBLE else View.GONE }
                updateCaption={ data ->
                    if (data.caption.isNotBlank() && data.caption!=handle)
                        caption.text=data.caption
                    counts.bind(data.counts)
                }
                post?.let { updateCaption?.invoke(it) }
                contacts()
            }
            val reactions=row(51)
            val cell=minOf(54,(size/context.resources.displayMetrics.density*.24f).toInt())
            val like=icon(reactions,"like","Like",cell)
            val save=icon(reactions,"save","Favourite",cell)
            icon(reactions,"comments","Read comments",cell).setOnClickListener { comments(url) }
            val profile=row(52).apply { setPadding(size/9,0,size/9,0) }
            val photo=TextView(context)
            val creator=TextView(context).apply {
                text=url.substringAfter("tiktok.com/").substringBefore("/")
                textSize=12f
                maxLines=2
                ellipsize=TextUtils.TruncateAt.END
                setPadding(dp(5),0,dp(3),0)
                setTextColor(Color.WHITE)
            }
            portrait(photo,creator.text.toString(),"")
            profile.addView(photo,LinearLayout.LayoutParams(dp(32),dp(32)))
            profile.addView(creator,LinearLayout.LayoutParams(0,-2,1f))
            val follow=icon(profile,"follow","Follow",43)
            val buttons=mapOf("like" to like,"save" to save,"follow" to follow)
            val labels=buttons.mapValues { it.value.contentDescription.toString() }
            buttons.values.forEach { it.status="loading" }
            val version=revision
            fun mark(key:String,value:String) {
                val control=buttons.getValue(key)
                control.status=value
                if (key=="save" && value in setOf("loading","on","off","unknown"))
                    android.util.Log.d("WearTokAction","bookmark "+if (value=="on" || value=="off") "known" else value)
                control.contentDescription=labels[key]+" · "+value
            }
            if (refresh) status.hint("Refreshing…")
            read("status") { response ->
                val flags=response?.optJSONObject("flags")
                for (key in buttons.keys) mark(key,flags?.optString(key,"unknown") ?: "unknown")
                val who=response?.optJSONObject("creator")
                if (who!=null) {
                    val name=who.optString("name").ifBlank { creator.text.toString() }
                    creator.text=name
                    portrait(photo,name,who.optString("photo"))
                    who.optString("caption").takeIf { it.isNotBlank() && (post==null || it.length>caption.text.length) }?.let { caption.text=it }
                }
                if (flags==null && (refresh || !status.isShown)) {
                    status.show(ActionResult.from("status",response?.optString("message") ?: "Check phone link"))
                } else if (refresh && flags!=null) status.show(ActionResult("Status refreshed"))
            }
            for ((key,control) in buttons) {
                control.setOnClickListener {
                    if (version!=revision || !isShowing || !unlocked()) return@setOnClickListener
                    if (control.status=="unknown") {
                        social.invalidateControls()
                        mark(key,"loading")
                        read("status") { response ->
                            val state=response?.optJSONObject("flags")?.optString(key,"unknown") ?: "unknown"
                            mark(key,state)
                            if (state=="off") status.hint("Tap again to "+labels.getValue(key).lowercase())
                            if (state=="unknown") status.show(ActionResult.from(key,
                                response?.optString("message")?.takeUnless { it=="Status" } ?: "Still unavailable. Try another video."))
                        }
                        return@setOnClickListener
                    }
                    if (control.status!="off") return@setOnClickListener
                    mark(key,"loading")
                    control.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    send(key,labels.getValue(key)+"…",{ result ->
                        social.reaction(url,key,result.error==null)
                        if (version==revision && isShowing) mark(key,if (result.error==null) "on" else "unknown")
                    }) { feed.social(requireNotNull(url),key,"",true).optString("message") }
                }
            }
        }
        val tools=row(51)
        if (item.url.isNotEmpty()) {
            icon(tools,"phone","Open on phone").setOnClickListener {
                send("phone","Sending to phone…") { feed.openOnPhone(item.url) }
            }
        }
        icon(tools,if (fill) "fit" else "fill",if (fill) "Fit video" else "Fill screen")
            .setOnClickListener { zoom(); dismiss() }
    }

    private fun compose(dm: Boolean, initial: String="") {
        screen(if (dm) "Send video" else "Comment",::home)
        val input=EditText(context).apply {
            hint=if (dm) "@username" else "Your comment"
            setText(initial)
            setSelection(text.length)
            textSize=14f
            gravity=Gravity.CENTER
            inputType=InputType.TYPE_CLASS_TEXT or if (dm) InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters=arrayOf(InputFilter.LengthFilter(if (dm) 25 else 150))
            imeOptions=EditorInfo.IME_ACTION_DONE
        }
        column.addView(input,LinearLayout.LayoutParams(-1,dp(50)))
        val hint=line(if (dm) "Exact TikTok handle" else "Up to 150 characters",12,0xFFBEC0CA.toInt())
        fun review() {
            val raw=input.text.toString().trim()
            val value=if (dm) raw.removePrefix("@") else raw
            if (value.isBlank() || (dm && !Regex("[A-Za-z0-9_.]{1,24}").matches(value))) {
                hint.text=if (dm) "Enter a valid handle" else "Enter a comment"
                return
            }
            context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
            confirm(if (dm) "send" else "post",if (dm) "Send video" else "Post comment",value)
        }
        input.setOnEditorActionListener { _,id,_ ->
            if (id==EditorInfo.IME_ACTION_DONE) { review(); true } else false
        }
        button("Review",true,::review)
        button("Cancel",click=::home)
    }

    private fun confirm(action: String, title: String, value: String) {
        val target=requireNotNull(url)
        screen("$title?",::home)
        line(item.title,13).apply { maxLines=3; ellipsize=TextUtils.TruncateAt.END }
        line(target.substringAfter("tiktok.com/").substringBefore("/video/"),12,accent)
        if (action=="send") line("To @$value",15)
        if (action=="post") line(value,15)
        line("TikTok account on phone",12,0xFFBEC0CA.toInt())
        button("Cancel",click=::home)
        button("Edit") { compose(action=="send",value) }
        button(title,true) {
            if (!unlocked()) return@button
            send(action,if (action=="send") "Sharing video…" else "Posting comment…") {
                feed.social(target,action,value,true).optString("message")
            }
            home()
        }
    }

    private fun unlocked():Boolean {
        if (!activity.getSystemService(KeyguardManager::class.java).isDeviceLocked) return true
        status.show(ActionResult("Locked · Tap for details","Unlock the watch first."))
        return false
    }

    private fun send(action:String, pending:String, finish:(ActionResult)->Unit={}, request:()->String) {
        status.pending(pending)
        jobs.execute {
            val reply=runCatching(request).getOrNull()
            val result=ActionResult.from(action,reply)
            activity.runOnUiThread {
                if (action=="post" && url!=null) social.invalidateComments(url)
                if (reply?.startsWith("Recipient changed")==true) quickSend.clear()
                finish(result)
                if (!activity.isDestroyed) status.show(result)
            }
        }
    }

    private fun comments(target:String) {
        screen("",::home)
        val version=revision
        val rows=mutableListOf<Pair<String,String>>()
        val seen=mutableSetOf<Pair<String,String>>()
        val list=ListView(context).apply {
            setBackgroundColor(0xFF090B11.toInt())
            setPadding(size/10,size/7,size/10,size/7)
            clipToPadding=false
            divider=null
            dividerHeight=dp(6)
            isVerticalScrollBarEnabled=true
            isFocusableInTouchMode=true
        }
        fun heading(label:String)=TextView(context).apply {
            text=label
            gravity=Gravity.CENTER
            textSize=14f
            typeface=Typeface.DEFAULT_BOLD
            minHeight=dp(40)
            setTextColor(accent)
        }
        val footer=heading("Loading comments…")
        list.addHeaderView(heading("Write comment").apply {
            setTextColor(Color.BLACK)
            background=GradientDrawable().apply { setColor(accent); cornerRadius=dp(24).toFloat() }
            setOnClickListener { if (version==revision && isShowing) compose(false) }
        })
        list.addFooterView(footer)
        val adapter=object:BaseAdapter() {
            override fun getCount()=rows.size
            override fun getItem(position:Int)=rows[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun isEnabled(position:Int)=false
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
                val card=convertView as? LinearLayout ?: LinearLayout(context).apply {
                    orientation=LinearLayout.VERTICAL
                    setPadding(dp(12),dp(9),dp(12),dp(10))
                    background=GradientDrawable().apply {
                        setColor(0xFF1C202B.toInt())
                        cornerRadius=dp(16).toFloat()
                    }
                    addView(TextView(context).apply {
                        typeface=Typeface.DEFAULT_BOLD
                        textSize=13f
                        setTextColor(accent)
                        setPadding(0,0,0,dp(3))
                    })
                    addView(TextView(context).apply { textSize=14f; setTextColor(Color.WHITE) })
                }
                val (name,body)=getItem(position)
                (card.getChildAt(0) as TextView).text=name.ifBlank { "Author unavailable" }
                (card.getChildAt(1) as TextView).text=body
                return card
            }
        }
        var offset=0
        var loading=false
        var auto=true
        fun loadMore() {
            if (loading || version!=revision || !isShowing) return
            loading=true
            footer.text=if (rows.isEmpty()) "Loading comments…" else "Loading more…"
            val start=offset
            val page=if (start==0) social.firstComments(target) else
                java.util.concurrent.CompletableFuture.supplyAsync({
                    runCatching { feed.social(target,"comments",start.toString(),false) }.getOrNull()
                },jobs)
            page.whenCompleteAsync({ response,_ ->
                if (!isShowing || revision!=version || activity.isDestroyed) return@whenCompleteAsync
                loading=false
                val batch=response?.optJSONArray("comments")
                if (batch==null) {
                    auto=false
                    footer.setText(me.uk.phi.weartok.R.string.retry_comments)
                    status.show(ActionResult("Comments · Details",response?.optString("message") ?: "No reply from phone"))
                    return@whenCompleteAsync
                }
                val before=rows.size
                for (i in 0 until minOf(batch.length(),12)) {
                    val row=batch.optJSONObject(i) ?: continue
                    val entry=row.optString("author").take(50) to row.optString("body").take(350)
                    if (entry.second.isNotBlank() && seen.add(entry)) rows.add(entry)
                }
                offset=start+batch.length()
                auto=rows.size>before && response.optBoolean("more")
                footer.text=if (auto) "More comments" else "Check for more"
                android.util.Log.d("WearTokPage","Menu comments items="+rows.size+" named="+rows.count { it.first.isNotBlank() })
                adapter.notifyDataSetChanged()
            },activity.mainExecutor)
        }
        footer.setOnClickListener { loadMore() }
        list.adapter=adapter
        commentView=list
        body.removeAllViews()
        body.addView(list,-1,-1)
        list.requestFocus()
        list.setOnScrollListener(object:AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view:AbsListView,state:Int) {}
            override fun onScroll(view:AbsListView,first:Int,visible:Int,total:Int) {
                if (auto && visible>0 && first+visible>=total-3) loadMore()
            }
        })
        loadMore()
    }
}
