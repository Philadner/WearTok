package uk.me.phi.weartok.ui

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.FrameLayout
import kotlin.math.*

internal enum class Control { PREVIOUS, PLAY, NEXT, VOLUME }

/** Draw in a 456-unit square, centred and scaled for each watch. */
internal class PlayerOverlay(
    context: Context,
    private val accent: Int,
    private val volume: PlaybackVolume,
    private val touch: (MotionEvent) -> Boolean,
    press: (Control) -> Unit
) : FrameLayout(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val path = Path()
    private val buttons = Control.entries.associateWith { id ->
        View(context).apply {
            isFocusable = true
            contentDescription = when (id) {
                Control.PREVIOUS -> "Previous video"
                Control.PLAY -> "Play or pause"
                Control.NEXT -> "Next video"
                Control.VOLUME -> "Use crown for volume"
            }
            setOnClickListener { press(id) }
            this@PlayerOverlay.addView(this, LayoutParams(1,1))
        }
    }
    var showing = false
        private set
    var volumeMode = false
        private set
    var duration = 0L
    var position = 0L
    var playing = false
    var preview: Float? = null
    private var prominent = false
    private val fade = Runnable { prominent = false; invalidate() }
    private val factor get() = min(width,height) / 456f

    init {
        setWillNotDraw(false)
        setOnClickListener { show(!showing) }
        show(false)
    }

    override fun dispatchTouchEvent(event: MotionEvent) = touch(event)
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((id, button) in buttons) {
            val x = width / 2 + (when (id) {
                Control.PREVIOUS -> -153
                Control.NEXT -> 153
                else -> 0
            } * factor).roundToInt()
            val y = height / 2 + if (id == Control.VOLUME) (152 * factor).roundToInt() else 0
            val h = (48 * factor).roundToInt()
            button.layout(x-h,y-h,x+h,y+h)
        }
    }

    fun show(value: Boolean) {
        showing = value
        contentDescription = if (value) "Hide playback controls" else "Show playback controls"
        buttons.values.forEach { it.visibility = if (value) VISIBLE else INVISIBLE }
        invalidate()
    }

    fun toggleMode() {
        volumeMode = !volumeMode
        buttons.getValue(Control.VOLUME).contentDescription =
            if (volumeMode) "Use crown to skip videos" else "Use crown for volume"
        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        flashVolume()
    }

    fun flashVolume() {
        prominent = true
        removeCallbacks(fade)
        postDelayed(fade, 1700)
        invalidate()
    }

    fun ringHit(x: Float, y: Float) = showing && duration > 0 &&
        abs(hypot(x-width/2f, y-height/2f) / factor - 90) < 19

    fun angle(x: Float, y: Float) = ringPosition(x-width/2f, y-height/2f, preview)

    fun tap(x: Float, y: Float) {
        if (volumeMode && abs(x-width/2f)<=70*factor && abs(y-height/2f-152*factor)<=48*factor) {
            buttons.getValue(Control.VOLUME).performClick()
            return
        }
        val target = buttons.values.firstOrNull { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }
        if (target == null) performClick() else target.performClick()
    }

    private fun fill(color: Int) {
        ink.style = Paint.Style.FILL
        ink.color = color
    }

    private fun stroke(color: Int, thickness: Float) {
        ink.style = Paint.Style.STROKE
        ink.color = color
        ink.strokeWidth = thickness
    }

    private fun triangle(c: Canvas, left: Float, right: Float, half: Float) {
        path.reset()
        path.moveTo(left,-half)
        path.lineTo(right,0f)
        path.lineTo(left,half)
        path.close()
        c.drawPath(path,ink)
    }

    private fun arc(c: Canvas, r: Float, from: Float, degrees: Float, thumb: Boolean) {
        c.drawArc(-r,-r,r,r,from,degrees,false,ink)
        if (thumb) {
            val a = Math.toRadians((from+degrees).toDouble())
            fill(Color.WHITE)
            c.drawCircle(r*cos(a).toFloat(),r*sin(a).toFloat(),6.5f,ink)
        }
    }

    private fun speaker(c: Canvas, color: Int) {
        fill(color)
        c.drawRect(-15f,-6f,-6f,6f,ink)
        triangle(c,0f,-13f,14f)
        stroke(color,3f)
        if (volume.audible) {
            c.drawArc(-6f,-10f,14f,10f,-54f,108f,false,ink)
            c.drawArc(-12f,-16f,20f,16f,-54f,108f,false,ink)
        } else {
            c.drawLine(7f,-5f,17f,5f,ink)
            c.drawLine(7f,5f,17f,-5f,ink)
        }
    }

    private fun time(ms: Long): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return (seconds/60).toString() + ":" + (seconds%60).toString().padStart(2,'0')
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (!showing && !prominent && !volumeMode) return
        c.save()
        c.translate(width/2f,height/2f)
        c.scale(factor,factor)
        if (showing) {
            c.drawColor(0xA6080B12.toInt())
            val fraction = preview ?: (position.toFloat()/duration.coerceAtLeast(1)).coerceIn(0f,1f)
            if (duration > 0) {
                fill(Color.WHITE)
                ink.textSize = 25f
                c.drawText(time((fraction*duration).toLong())+"  /  "+time(duration),0f,-130f,ink)
                stroke(0x70FFFFFF,7f)
                arc(c,90f,-90f,360f,false)
                stroke(accent,if (preview == null) 7f else 10f)
                arc(c,90f,-90f,360f*fraction,true)
            }
            fill(Color.WHITE)
            c.drawCircle(0f,0f,69f,ink)
            fill(0xFF11141B.toInt())
            if (playing) {
                c.drawRoundRect(-23f,-29f,-7f,29f,4f,4f,ink)
                c.drawRoundRect(7f,-29f,23f,29f,4f,4f,ink)
            } else triangle(c,-20f,35f,31f)
            fill(Color.WHITE)
            for (i in -1..1 step 2) {
                c.save()
                c.translate(i*153f,0f)
                c.scale(i.toFloat(),1f)
                triangle(c,-21f,11f,22f)
                c.drawRoundRect(12f,-22f,21f,22f,3f,3f,ink)
                c.restore()
            }
        }
        if (showing || prominent) {
            c.save()
            c.translate(0f,152f)
            val wide = volumeMode || !showing
            val w = if (wide) 69f else 39f
            fill(if (volumeMode) accent else 0xE6262932.toInt())
            c.drawRoundRect(-w,-35f,w,35f,35f,35f,ink)
            val fg = if (volumeMode) Color.BLACK else Color.WHITE
            if (wide) {
                fill(fg)
                ink.textSize = 23f
                c.drawText(volume.percent.toString()+"%",22f,8f,ink)
                c.translate(-35f,0f)
            }
            speaker(c,fg)
            c.restore()
        }
        if (volumeMode) {
            stroke(0xC00B0D12.toInt(),15f)
            arc(c,216f,43f,-86f,false)
            stroke(0xFF727680.toInt(),5f)
            arc(c,216f,43f,-86f,false)
            stroke(accent,6f)
            arc(c,216f,43f,-.86f*volume.percent,true)
        }
        c.restore()
    }
}
