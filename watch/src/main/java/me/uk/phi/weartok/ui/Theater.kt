package me.uk.phi.weartok.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.CompletableFuture
import org.json.JSONObject
import kotlin.math.abs

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class Theater(
    private val activity:Activity,
    private val queue:VideoQueue,
    private val accent:Int,
    private val mirror:String?,
    private val worker:java.util.concurrent.Executor,
    private val quickSend:QuickSendCache,
    private val exit:()->Unit
) {
    private val jobs=Executors.newFixedThreadPool(3)
    private val socialJobs=Executors.newSingleThreadExecutor()
    private val commentJobs=Executors.newSingleThreadExecutor()
    private val feed=Feeds(activity.applicationContext)
    private val social=SocialWorker(socialJobs,android.os.SystemClock::elapsedRealtime,commentJobs,
        { feed.social(it,"comments","0",false) }) { feed.social(it,"status","",false) }
    private var prepared:CompletableFuture<JSONObject?>?=null

    private fun canPrepare()=active && !closed && !failed && !waiting && actions==null &&
        mirror==null && root.hasWindowFocus() && !activity.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked

    private val warmControls=Runnable {
        if (canPrepare()) socialTarget()?.let { target ->
            prepared=social.status(target)
            android.util.Log.d("WearTokPage","Preparing controls")
        }
    }
    private val warmComments=Runnable {
        val lookup=prepared ?: return@Runnable
        val target=socialTarget() ?: return@Runnable
        lookup.thenAcceptAsync({ response ->
            if (lookup===prepared && canPrepare() && player?.isPlaying==true &&
                response?.optJSONObject("flags")!=null && target==socialTarget()) {
                val first=social.firstComments(target)
                first.thenAccept { page ->
                    val count=page?.optJSONArray("comments")?.length() ?: 0
                    android.util.Log.d("WearTokPage","Prepared comments items="+count)
                }
            }
        },activity.mainExecutor)
    }
    private fun resetPreparation() {
        root.removeCallbacks(warmControls)
        root.removeCallbacks(warmComments)
        prepared=null
        social.invalidate()
    }
    private val root=FrameLayout(activity)
    private val slides=VideoSlides(activity,queue,accent,::step)
    private val video=activity.layoutInflater.inflate(me.uk.phi.weartok.R.layout.video_surface,slides.stage,false) as PlayerView
    private val resolvedPosts=android.util.LruCache<Int,PostDetails>(5)
    private val upcoming=Upcoming(activity,jobs,::mediaSource) { position,stream ->
        stream.details?.let { post ->
            resolvedPosts.put(position,post)
            if (position==index) actions?.updatePost(post)
        }
        if (mirror==null) slides.request(position,stream)
    }
    private val loading=FrameLayout(activity).apply {
        setBackgroundColor(Color.BLACK)
        val side=(activity.resources.displayMetrics.density*34).toInt()
        val wheel=ProgressBar(activity).apply {
            indeterminateTintList=android.content.res.ColorStateList.valueOf(accent)
        }
        addView(wheel,FrameLayout.LayoutParams(side,side,Gravity.CENTER))
        contentDescription="Loading video"
    }
    private var player:ExoPlayer?=null
    private val pincher=Pinch(activity,::pinchNext)
    private val prefs=activity.getSharedPreferences("player",Context.MODE_PRIVATE)
    private val key="fill.clips"
    private val volume=PlaybackVolume()
    private val overlay=PlayerOverlay(activity,accent,volume,::touch,::press)
    private val heart=LikeHeart(activity)
    private val status=BezelStatus(activity)
    private val liking=mutableSetOf<String>()
    private val taps=TapSequence()
    private var pending:Runnable?=null
    private var waiting=false
    private var ring=false
    private val hideControls=Runnable {
        if (player?.playWhenReady==true) overlay.show(false)
    }
    private val progress=object:Runnable {
        override fun run() {
            if (!active || closed || !overlay.showing) return
            val current=player ?: return
            overlay.duration=if (mirror==null && current.isCurrentMediaItemSeekable)
                current.duration.coerceAtLeast(0) else 0L
            overlay.position=current.currentPosition
            overlay.playing=current.playWhenReady
            overlay.invalidate()
            if (current.playWhenReady) root.postDelayed(this,200)
        }
    }
    private var fill=prefs.getBoolean(key,true)
    private var index=0
    val currentIndex get()=index
    private var initialPosition=0L
    val elapsedMs get()=player?.currentPosition ?: initialPosition
    private var generation=0
    private var actions:ActionMenu?=null
    private var revealing:ActionMenu?=null

    private fun cancelReveal() {
        val menu=revealing ?: return
        revealing=null
        menu.dismiss()
    }
    private var failed=false
    private var closed=false
    private var active=true
    private val crown=CrownMotion()
    private val releaseCrown=Runnable { slides.rebound() }
    private val slop=ViewConfiguration.get(activity).scaledTouchSlop
    private var velocity:VelocityTracker?=null
    private var dragging=false
    private var ignoreTouch=false
    private var x=0f
    private var y=0f
    private var startDistance=0f
    private var scaling=false
    private val density=activity.resources.displayMetrics.density

    private val speedHold=SpeedHold(
        { task,delay -> root.postDelayed(task,delay) },
        { task -> root.removeCallbacks(task) },
        start={
            val current=player
            if (current==null || !current.isPlaying || !active || closed || actions!=null ||
                !root.hasWindowFocus() || !current.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) false
            else {
                cancelTap()
                current.setPlaybackSpeed(2f)
                overlay.show(false)
                status.speed(true)
                root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                true
            }
        },
        restore={
            player?.setPlaybackSpeed(1f)
            status.speed(false)
        }
    )

    fun open(start:Int,offsetMs:Long=0L) {
        root.setBackgroundColor(Color.BLACK)
        slides.attach(root,loading)
        slides.stage.addView(video,FrameLayout.LayoutParams(-1,-1))
        slides.stage.addView(loading,FrameLayout.LayoutParams(-1,-1))
        video.useController=false
        video.setKeepContentOnPlayerReset(false)
        root.addView(overlay,FrameLayout.LayoutParams(-1,-1))
        val side=(68*density).toInt()
        root.addView(heart,FrameLayout.LayoutParams(side,side,Gravity.CENTER))
        status.attachTo(root)
        queue.changed={
            android.util.Log.d("WearTok","Queue size="+queue.size+" ready="+(queue.problem==null))
            if (queue.problem==null) attempts=0
            if (active && !closed && queue.canRetry && queue.needsPage(index,linkTarget) && attempts<2) {
                // Let the phone recover without a per-frame poll or a second overlapping request.
                root.removeCallbacks(refillPage)
                if (waiting) status.hint("Retrying feed…")
                root.postDelayed(refillPage,if (++attempts==1) 1800L else 5500L)
            } else if (waiting && active && !closed) {
                waiting=false
                if (index+1<queue.size) select(index+1) else endNote()
            } else if (active && !closed && mirror==null) {
                if (player?.isPlaying==true) upcoming.prepareNext(queue)
                if (queue.problem==null && queue.needsPage(index,linkTarget)) {
                    root.removeCallbacks(refillPage)
                    root.postDelayed(refillPage,750L)
                }
            }
        }
        root.isFocusableInTouchMode=true
        root.isClickable=true
        activity.setContentView(root)
        root.requestFocus()
        zoom(fill,false)
        pincher.start()
        select(start,offsetMs)
    }

    private fun zoom(value:Boolean, notify:Boolean=true) {
        fill=value
        slides.zoom(fill)
        video.resizeMode=if (value) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        if (notify) {
            prefs.edit().putBoolean(key,value).apply()
            status.hint(if (value) "Fill screen" else "Fit video")
        }
    }

    private fun controls() {
        root.removeCallbacks(progress)
        root.removeCallbacks(hideControls)
        if (overlay.showing) {
            progress.run()
            root.postDelayed(hideControls,3400)
        }
    }

    private fun press(control:Control) {
        when (control) {
            Control.PLAY -> toggle()
            Control.PREVIOUS -> step(-1)
            Control.NEXT -> step(1)
            Control.VOLUME -> toggleCrownMode()
        }
        controls()
    }

    private fun adjust(change:()->Unit) {
        val before=volume.audible
        change()
        player?.let {
            if (before!=volume.audible) it.setAudioAttributes(AudioAttributes.DEFAULT,volume.audible)
            it.volume=volume.gain
        }
        overlay.flashVolume()
        controls()
    }

    private fun cancelTap() {
        pending?.let { root.removeCallbacks(it) }
        pending=null
        taps.reset()
    }

    private fun tapped(e:MotionEvent) {
        pending?.let { root.removeCallbacks(it) }
        pending=null
        val px=e.x
        val py=e.y
        val count=taps.tap(e.eventTime,px,py,36*density)
        when {
            count==3 -> {
                overlay.show(false)
                toggleCrownMode()
            }
            count==2 && !failed && mirror==null && !overlay.showing -> {
                pending=Runnable {
                    pending=null
                    taps.reset()
                    like()
                }.also { root.postDelayed(it,TapSequence.GAP) }
            }
            count==1 -> {
                val fraction=if (ring) overlay.angle(px,py) else null
                pending=Runnable {
                    pending=null
                    taps.reset()
                    when {
                        failed -> select(index)
                        !overlay.showing -> {
                            overlay.performClick()
                        }
                        fraction!=null -> seek(fraction)
                        else -> overlay.tap(px,py)
                    }
                    controls()
                }.also { root.postDelayed(it,TapSequence.GAP) }
            }
        }
        controls()
    }

    private fun seek(value:Float) {
        if (overlay.duration>0) player?.seekTo((value*overlay.duration).toLong().coerceAtMost(overlay.duration-1))
    }

    private fun endTracking() {
        cancelReveal()
        speedHold.cancel()
        velocity?.recycle()
        velocity=null
        dragging=false
        ignoreTouch=false
    }

    private fun slideTouch(e:MotionEvent):Boolean {
        val dy=e.y-y
        if (!dragging) {
            if (abs(dy)<=slop || abs(dy)<=abs(e.x-x)) return false
            dragging=true
            cancelTap()
            overlay.show(false)
        }
        val h=root.height.coerceAtLeast(1).toFloat()
        velocity?.computeCurrentVelocity(1000)
        val speed=-(velocity?.yVelocity ?: 0f)/h
        if (slides.drag(-dy/h,speed)) ignoreTouch=true
        return true
    }

    private fun touch(e:MotionEvent):Boolean {
        if (e.actionMasked==MotionEvent.ACTION_DOWN) {
            endTracking()
            ignoreTouch=slides.committed || actions!=null
            if (!ignoreTouch) {
                resetCrown()
                velocity=VelocityTracker.obtain()
            }
        }
        if (ignoreTouch) {
            if (e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) endTracking()
            return true
        }
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x=e.x; y=e.y; scaling=false
                pending?.let { root.removeCallbacks(it) }
                pending=null
                root.removeCallbacks(hideControls)
                ring=overlay.ringHit(x,y)
                if (!ring && mirror==null && !failed && player?.isPlaying==true) speedHold.arm()
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount==2) {
                cancelReveal()
                speedHold.cancel()
                cancelTap()
                slides.reset()
                dragging=false
                scaling=true
                ring=false
                overlay.preview=null
                startDistance=distance(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (speedHold.active) return true
                if (kotlin.math.hypot(e.x-x,e.y-y)>slop) speedHold.cancel()
                if (scaling && e.pointerCount==2 && startDistance>0) {
                    val ratio=distance(e)/startDistance
                    if (ratio>1.15 && !fill) zoom(true)
                    if (ratio<.85 && fill) zoom(false)
                } else if (ring && (overlay.preview!=null || kotlin.math.hypot(e.x-x,e.y-y)>4*density)) {
                    cancelTap()
                    overlay.preview=overlay.angle(e.x,e.y)
                    overlay.invalidate()
                } else if (!scaling && !ring && mirror==null) {
                    val dx=e.x-x
                    when {
                        revealing!=null -> revealing?.reveal(-dx)
                        !dragging && DetailsSwipe.starts(dx,e.y-y,slop) -> beginReveal(-dx)
                        else -> slideTouch(e)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val dx=e.x-x
                val dy=e.y-y
                val tap=!scaling && overlay.preview==null && abs(dx)<16*density && abs(dy)<16*density
                val held=e.eventTime-e.downTime>=SpeedHold.DELAY
                if (!tap || held || speedHold.active) cancelTap()
                when {
                    speedHold.active || scaling -> Unit
                    overlay.preview!=null -> {
                        seek(overlay.angle(e.x,e.y))
                        overlay.preview=null
                    }
                    revealing!=null -> finishReveal(-dx)
                    !ring && mirror==null && slideTouch(e) -> slides.rebound()
                    mirror!=null && abs(dy)>26*density && abs(dy)>abs(dx) -> step(if (dy<0) 1 else -1)
                    dx>48*density -> exit()
                    !ring && mirror==null && DetailsSwipe.starts(dx,dy,slop) -> {
                        beginReveal(-dx)
                        finishReveal(-dx)
                    }
                    tap && !held -> tapped(e)
                }
                ring=false
                endTracking()
                controls()
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTap()
                slides.rebound()
                endTracking()
                overlay.preview=null
                ring=false
                controls()
            }
        }
        return true
    }

    private fun distance(e:MotionEvent) = kotlin.math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1))

    private fun socialTarget():String? {
        val url=queue[index].url
        if (url.isEmpty()) return null
        return resolvedPosts.get(index)?.canonical ?: me.uk.phi.weartok.tiktok.TikTokProvider.parse(url)?.takeIf { "/video/" in it }
    }

    private fun like() {
        if (!active || closed || !root.hasWindowFocus() ||
            activity.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return
        val target=socialTarget() ?: return status.show(ActionResult.from("like","No public link"))
        heart.pulse()
        if (!liking.add(target)) return
        val token=generation
        jobs.execute {
            val reply=runCatching {
                Feeds(activity.applicationContext).social(target,"like","",true).optString("message")
            }.getOrNull() ?: "Like unverified. Check before retrying."
            root.post {
                liking.remove(target)
                if (!closed && active && token==generation) {
                    val result=ActionResult.from("like",reply)
                    social.reaction(target,"like",result.error==null)
                    status.show(result)
                }
            }
        }
    }

    private fun finishReveal(pixels:Float) {
        val menu=revealing ?: return
        velocity?.computeCurrentVelocity(1000)
        val width=root.width.coerceAtLeast(1).toFloat()
        val speed=-(velocity?.xVelocity ?: 0f)/width
        if (DetailsSwipe.opens(pixels/width,speed)) {
            revealing=null
            menu.reveal(pixels)
            menu.settleOpen()
        } else cancelReveal()
    }

    private fun beginReveal(pixels:Float) {
        if (actions!=null || !active || closed) return
        cancelTap()
        speedHold.cancel()
        val item=queue[index]
        waiting=false
        overlay.show(false)
        val playing=player?.playWhenReady ?: !failed
        player?.pause()
        val target=socialTarget()
        val token=generation
        val menu=ActionMenu(activity,item,target,accent,jobs,fill,quickSend,social,status,
            zoom={ zoom(!fill) })
        actions=menu
        revealing=menu
        menu.setOnDismissListener {
            if (revealing===menu) revealing=null
            if (actions===menu) {
                actions=null
                if (!closed) status.attachTo(root)
                if (playing && active && !closed && generation==token) player?.play()
            }
        }
        menu.reveal(pixels)
        resolvedPosts.get(index)?.let(menu::updatePost)
    }

    private fun toggle() {
        when {
            failed -> select(index)
            mirror!=null -> command("toggle")
            else -> player?.let {
                if (it.playWhenReady) it.pause() else it.play()
            }
        }
    }

    private fun toggleCrownMode() {
        resetCrown()
        overlay.toggleMode()
    }

    private fun resetCrown() {
        root.removeCallbacks(releaseCrown)
        crown.reset()
        slides.reset()
    }

    fun rotate(delta:Float,time:Long) {
        if (actions!=null || !active || closed || slides.committed || velocity!=null) return
        if (overlay.volumeMode) return adjust { volume.turn(delta) }
        if (!crown.turn(delta,time)) return
        cancelTap()
        root.removeCallbacks(releaseCrown)
        if (mirror!=null) {
            val direction=PageMotion.commit(crown.offset,crown.velocity)
            if (direction!=0) {
                crown.lock()
                root.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                step(direction)
            }
            return
        }
        if (slides.drag(crown.offset,crown.velocity)) {
            crown.lock()
            overlay.show(false)
        } else root.postDelayed(releaseCrown,CrownMotion.IDLE)
    }

    private val linkTarget=8
    private var attempts=0
    private val refillPage=Runnable {
        if (active && !closed && queue.needsPage(index,linkTarget))
            queue.extend(worker,activity.mainExecutor,retry=queue.canRetry,retryOnce=false)
    }

    private fun fetchAhead() {
        root.removeCallbacks(refillPage)
        attempts=0
        refillPage.run()
    }

    private fun endNote() {
        loading.visibility=View.GONE
        player?.takeIf { it.playbackState==Player.STATE_ENDED }?.let {
            it.pause()
            it.seekTo(0)
        }
        val reason=queue.problem
        if (reason!=null) status.show(ActionResult("Feed · Tap for details","$reason\nSwipe up to retry"))
        else status.hint("End of queue")
    }

    private fun pinchNext() {
        if (actions!=null || !active || closed || velocity!=null || slides.committed || waiting) return
        if (mirror!=null || (index+1>=queue.size && !queue.expandable)) return step(1)
        cancelTap()
        resetCrown()
        overlay.show(false)
        android.util.Log.d("WearTok","Pinch slide")
        slides.advance()
    }

    private fun step(direction:Int) {
        if (actions!=null || closed || !active || slides.committed) return
        slides.reset()
        cancelTap()
        waiting=false
        if (mirror!=null) return command(if (direction>0) "next" else "previous")
        val target=index+direction
        when {
            target<0 -> status.hint("First video")
            target<queue.size -> select(target)
            queue.expandable -> {
                overlay.show(false)
                waiting=true
                // Keep looping the last clip during a slow phone refresh.
                status.hint("Loading more videos…")
                attempts=0
                root.removeCallbacks(refillPage)
                queue.extend(worker,activity.mainExecutor,retry=true,retryOnce=false)
            }
            else -> endNote()
        }
    }

    private fun command(action:String) {
        val base=mirror?.substringBeforeLast('/') ?: return
        jobs.execute {
            val ok=runCatching {
                val c=URL("$base/$action").openConnection() as HttpURLConnection
                try {
                    c.requestMethod="POST"
                    c.instanceFollowRedirects=false
                    c.connectTimeout=2500
                    c.readTimeout=3500
                    c.responseCode==204
                } finally { c.disconnect() }
            }.getOrDefault(false)
            if (!ok) root.post { if (!closed) status.hint("Link the desktop extension") }
        }
    }

    private fun select(i:Int,offsetMs:Long=0L) {
        speedHold.cancel()
        if (velocity!=null) ignoreTouch=true
        status.clearVideoNotice()
        initialPosition=offsetMs
        resetPreparation()
        generation++
        val token=generation
        index=i
        heart.clear()
        slides.select(i)
        android.util.Log.d("WearTok","Playing item "+(i+1)+" of "+queue.size)
        waiting=false
        cancelTap()
        overlay.preview=null
        overlay.duration=0
        overlay.show(false)
        ring=false
        controls()
        release()
        fetchAhead()
        val item=queue[i]
        failed=false
        loading.visibility=View.VISIBLE
        // Start alongside video resolution. Skip clips flicked past immediately.
        if (active && mirror==null) root.postDelayed(warmControls,350L)
        root.keepScreenOn=active
        root.postDelayed({ if (token==generation && player?.isPlaying!=true) root.keepScreenOn=false },45000)
        upcoming.select(i,item) { source, reused ->
            if (!closed && token==generation) {
                if (source==null) fail("Video unavailable")
                else runCatching { startStream(source,token,reused) }.onFailure { fail("Couldn’t start") }
            }
        }
    }

    private fun mediaSource(stream:Stream):MediaSource {
        val network=DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(stream.headers).setConnectTimeoutMs(12000).setReadTimeoutMs(18000)
        val sources=DefaultMediaSourceFactory(DefaultDataSource.Factory(activity,network))
        val image=sources.createMediaSource(MediaItem.fromUri(stream.url))
        return if (stream.audio==null) image else
            MergingMediaSource(image,sources.createMediaSource(MediaItem.fromUri(stream.audio)))
    }

    private fun startStream(source:MediaSource, token:Int, reused:Boolean) {
        val current=upcoming.player()
        current.volume=volume.gain
        player=current
        video.player=current
        zoom(fill,false)
        current.setAudioAttributes(AudioAttributes.DEFAULT,volume.audible)
        current.setHandleAudioBecomingNoisy(true)
        current.repeatMode=if (mirror==null) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        current.addListener(object:Player.Listener {
            override fun onPlayerError(error:PlaybackException) {
                if (generation==token) {
                    android.util.Log.w("WearTok","Player: "+error.errorCodeName)
                    if (reused && active) root.post {
                        if (!closed && generation==token) select(index,initialPosition)
                    } else fail("Playback failed")
                }
            }
            override fun onRenderedFirstFrame() {
                if (generation==token) loading.visibility=View.GONE
            }
            override fun onIsPlayingChanged(isPlaying:Boolean) {
                if (generation!=token) return
                root.keepScreenOn=active && (isPlaying || current.playWhenReady && current.playbackState==Player.STATE_BUFFERING)
                root.removeCallbacks(warmComments)
                if (isPlaying && !waiting && active && mirror==null) {
                    // Short links can need the stream resolver before their canonical URL is known.
                    if (prepared==null && root.handler?.hasCallbacks(warmControls)!=true) root.post(warmControls)
                    root.postDelayed(warmComments,1500L)
                    upcoming.prepareNext(queue)
                }
                controls()
            }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean, reason:Int) {
                if (generation!=token) return
                if (!playWhenReady) {
                    speedHold.cancel()
                    root.keepScreenOn=false
                }
                controls()
            }
            override fun onPlaybackStateChanged(state:Int) {
                if (generation!=token) return
                if (state==Player.STATE_READY && overlay.showing) controls()
                if (state==Player.STATE_ENDED) {
                    if (slides.moving || dragging) {
                        current.pause()
                        current.seekTo(0)
                    } else if (overlay.preview==null && active && (index+1<queue.size || queue.expandable)) step(1)
                    else { current.pause(); current.seekTo(0); overlay.show(true); controls() }
                }
            }
        })
        if (initialPosition>0) current.setMediaSource(source,initialPosition)
        else current.setMediaSource(source)
        current.playWhenReady=active && actions==null
        current.prepare()
    }

    private fun fail(reason:String) {
        speedHold.cancel()
        overlay.show(false)
        loading.visibility=View.GONE
        cancelTap()
        failed=true
        root.keepScreenOn=false
        status.show(ActionResult("Video · Tap for details","$reason\nTap the video to retry or swipe for the next one."))
    }
    private fun release() {
        video.player=null
        player?.release()
        player=null
        root.keepScreenOn=false
    }
    fun pause() {
        resetPreparation()
        root.removeCallbacks(refillPage)
        resetCrown()
        endTracking()
        active=false
        upcoming.discard()
        waiting=false
        cancelTap()
        overlay.preview=null
        root.removeCallbacks(progress)
        root.removeCallbacks(hideControls)
        player?.pause()
        root.keepScreenOn=false
        pincher.stop()
    }
    fun resume() {
        active=true
        fetchAhead()
        pincher.start()
        if (player?.playWhenReady==false && !failed) { overlay.show(true); controls() }
    }
    fun close() {
        closed=true
        status.close()
        resetPreparation()
        socialJobs.shutdownNow()
        commentJobs.shutdownNow()
        root.removeCallbacks(refillPage)
        revealing=null
        actions?.closeNow()
        actions=null
        root.removeCallbacks(releaseCrown)
        endTracking()
        heart.clear()
        slides.close()
        cancelTap()
        root.removeCallbacks(progress)
        root.removeCallbacks(hideControls)
        generation++
        pincher.stop()
        release()
        upcoming.close()
        jobs.shutdownNow()
    }
}
