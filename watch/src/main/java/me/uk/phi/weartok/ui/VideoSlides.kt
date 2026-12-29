package me.uk.phi.weartok.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only the current page owns a player. Covers and offline frames live in memory. */
internal class VideoSlides(
    private val context: Context,
    private val queue: VideoQueue,
    private val accent: Int,
    private val switch: (Int) -> Unit
) {
    val stage = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
    private val neighbor = FrameLayout(context).apply {
        visibility = View.INVISIBLE
        setBackgroundColor(Color.BLACK)
    }
    private val poster = ImageView(context)
    private val cover = ImageView(context)
    private val wheel = spinner()
    private val loader = Executors.newSingleThreadExecutor()
    private val images = android.util.LruCache<Int,Bitmap>(4)
    private val pending = mutableSetOf<Int>()
    private var current = 0
    private var target = -1
    private var offset = 0f
    private var animation: ValueAnimator? = null
    private var closed = false
    var committed = false
        private set
    val moving get() = offset != 0f || animation != null

    fun attach(root: FrameLayout, loading: FrameLayout) {
        root.addView(stage,-1,-1)
        root.addView(neighbor,-1,-1)
        neighbor.addView(poster,-1,-1)
        neighbor.addView(wheel)
        loading.addView(cover,0,FrameLayout.LayoutParams(-1,-1))
    }

    private fun spinner() = ProgressBar(context).apply {
        indeterminateTintList = android.content.res.ColorStateList.valueOf(accent)
        val side = (34 * resources.displayMetrics.density).toInt()
        layoutParams = FrameLayout.LayoutParams(side,side,Gravity.CENTER)
    }

    fun zoom(fill: Boolean) {
        val scale = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        cover.scaleType = scale
        poster.scaleType = scale
    }

    fun select(index: Int) {
        reset()
        current = index
        cover.setImageBitmap(images.get(index))
        if (index > 0) request(index-1)
    }

    fun request(index: Int, stream: Stream? = null) {
        if (closed || index !in 0 until queue.size || images.get(index) != null || index in pending) return
        val item = queue[index]
        val local = item.url.isEmpty()
        val url = stream?.poster?.takeIf { it.isNotBlank() } ?: item.thumbnail
        if (!local && !url.startsWith("https://")) return
        pending.add(index)
        loader.execute {
            val bitmap = runCatching {
                if (local) localFrame(stream ?: item.play()) else download(url)
            }.getOrNull()
            context.mainExecutor.execute {
                pending.remove(index)
                if (!closed && bitmap != null && abs(index-current) <= 2) {
                    images.put(index,bitmap)
                    if (target == index) showNeighbor(index)
                    if (current == index) cover.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun localFrame(stream: Stream): Bitmap? {
        val uri = Uri.parse(stream.url)
        if (uri.scheme != "content" && uri.scheme != "file") return null
        return MediaMetadataRetriever().use {
            it.setDataSource(context,uri)
            it.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,480,480)
        }
    }

    private fun download(url: String): Bitmap? {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 3500
            connection.readTimeout = 4000
            if (connection.responseCode != 200) return null
            val bytes = connection.inputStream.use { it.readNBytes(2_000_001) }
            if (bytes.size > 2_000_000) return null
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                val size = info.size
                val factor = (600f / maxOf(size.width,size.height)).coerceAtMost(1f)
                decoder.setTargetSize((size.width*factor).roundToInt(),(size.height*factor).roundToInt())
            }
        } finally { connection.disconnect() }
    }

    private fun showNeighbor(index: Int) {
        target = index
        val bitmap = images.get(index)
        poster.setImageBitmap(bitmap)
        wheel.visibility = if (bitmap == null) View.VISIBLE else View.GONE
    }

    private fun draw(position: Float) {
        offset = position
        val direction = if (position > 0) 1 else -1
        val index = current + direction
        val height = stage.height.toFloat()
        stage.translationY = -height * position
        if (position == 0f || index < 0 || (index >= queue.size && !queue.expandable)) {
            neighbor.visibility = View.INVISIBLE
            return
        }
        if (target != index) {
            showNeighbor(index)
            request(index)
        }
        neighbor.translationY = height * (direction - position)
        neighbor.visibility = View.VISIBLE
    }

    /** Returns true once the automatic finish has started. */
    fun drag(fraction: Float, velocity: Float): Boolean {
        if (committed) return true
        cancelAnimation()
        val allowed = if (fraction > 0) current+1 < queue.size || queue.expandable else current > 0
        if (!allowed) {
            draw(PageMotion.resisted(fraction))
            return false
        }
        draw(fraction.coerceIn(-1f,1f))
        val direction = PageMotion.commit(offset,velocity)
        if (direction == 0) return false
        stage.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        settle(direction,velocity)
        return true
    }

    /** Pinch already supplied the haptic. Start the normal page animation from rest. */
    fun advance() {
        if (!closed && !committed) settle(1,1.5f)
    }

    fun rebound() {
        if (!committed && moving) settle(0,0f)
    }

    private fun settle(direction: Int, speed: Float) {
        cancelAnimation()
        committed = direction != 0
        animation = ValueAnimator.ofFloat(offset,direction.toFloat()).apply {
            duration = if (direction == 0) 180L else (280 - 32*abs(speed)).toLong().coerceIn(135L,260L)
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { draw(it.animatedValue as Float) }
            addListener(object: AnimatorListenerAdapter() {
                override fun onAnimationEnd(anim: Animator) {
                    if (animation !== anim) return
                    animation = null
                    reset()
                    if (direction != 0) switch(direction)
                }
            })
        }
        animation?.start()
    }

    private fun cancelAnimation() {
        val old = animation
        animation = null
        old?.cancel()
    }

    fun reset() {
        cancelAnimation()
        committed = false
        target = -1
        draw(0f)
    }

    fun close() {
        closed = true
        reset()
        loader.shutdownNow()
        images.evictAll()
    }
}
