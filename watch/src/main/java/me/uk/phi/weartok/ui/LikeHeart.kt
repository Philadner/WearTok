package me.uk.phi.weartok.ui

import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.OvershootInterpolator

/** One red pulse per like gesture, independent of the phone response. */
internal class LikeHeart(context: Context) : View(context) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin=Paint.Join.ROUND }
    private val shape=Path().apply {
        moveTo(50f,91f)
        cubicTo(44f,85f,4f,58f,4f,32f)
        cubicTo(4f,7f,34f,0f,50f,20f)
        cubicTo(66f,0f,96f,7f,96f,32f)
        cubicTo(96f,58f,56f,85f,50f,91f)
        close()
    }
    private val hide=Runnable { animate().scaleX(.8f).scaleY(.8f).alpha(0f).setDuration(180).start() }

    init {
        alpha=0f
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun clear() {
        removeCallbacks(hide)
        animate().cancel()
        alpha=0f
    }

    fun pulse() {
        clear()
        scaleX=.48f
        scaleY=.48f
        alpha=1f
        animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(2f)).setDuration(260).start()
        postDelayed(hide,700)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.scale(width/100f,height/100f)
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=5f
        ink.color=0x66000000
        canvas.drawPath(shape,ink)
        ink.style=Paint.Style.FILL
        ink.color=0xFFFF2538.toInt()
        canvas.drawPath(shape,ink)
        canvas.restore()
    }
}
