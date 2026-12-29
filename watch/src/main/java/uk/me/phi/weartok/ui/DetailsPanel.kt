package uk.me.phi.weartok.ui

import android.content.Context
import android.graphics.Rect
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/** Reserve horizontal gestures inside the recipient strip for scrolling, never dismissal. */
internal class DetailsPanel(context:Context):FrameLayout(context) {
    lateinit var close:()->Unit
    lateinit var refresh:()->Unit
    val body=FrameLayout(context)
    private val density=resources.displayMetrics.density
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private val threshold=48*density
    private val icon=SocialIcon(context,"refresh",0).apply {
        visibility=INVISIBLE
        isClickable=false
        isFocusable=false
        contentDescription="Release to refresh"
    }
    var home=false
    var refreshable=false
    var strip:View?=null
    private var x=0f
    private var y=0f
    private var canPull=false
    private var canSlide=false
    private var armed=false
    private enum class Drag { DECIDE, CHILD, BACK, REFRESH }
    private var drag=Drag.CHILD
    var exiting=false
        private set

    init {
        addView(body,-1,-1)
        val side=(36*density).toInt()
        addView(icon,LayoutParams(side,side,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    private var opening=true
    private val screenWidth=resources.displayMetrics.widthPixels.toFloat()

    fun reveal(pixels:Float) {
        if (!exiting) translationX=(screenWidth-pixels).coerceIn(0f,screenWidth)
    }

    fun enter() {
        val duration=80L+(155*translationX/screenWidth).toLong()
        animate().translationX(0f).setDuration(duration).setInterpolator(DecelerateInterpolator())
            .withEndAction { opening=false }.start()
    }

    fun exit(finished:()->Unit) {
        if (exiting) return
        exiting=true
        animate().cancel()
        // A quick reversal can finish before the dialog's first layout pass.
        val remaining=(1f-translationX/screenWidth).coerceIn(0f,1f)
        animate().translationX(screenWidth).setDuration(70L+(115*remaining).toLong())
            .withEndAction(finished).start()
    }

    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if (opening || exiting) return true
        val action=event.actionMasked
        if (action==MotionEvent.ACTION_DOWN) {
            x=event.rawX
            y=event.rawY
            drag=if (home && translationX==0f) Drag.DECIDE else Drag.CHILD
            val rect=Rect()
            canSlide=strip?.let { it.getGlobalVisibleRect(rect) && rect.contains(event.rawX.toInt(),event.rawY.toInt()) }!=true
            canPull=refreshable && !body.getChildAt(0).canScrollVertically(-1)
        }
        val dx=event.rawX-x
        val dy=event.rawY-y
        if (drag==Drag.DECIDE && action==MotionEvent.ACTION_MOVE && maxOf(abs(dx),abs(dy))>slop) {
            drag=when {
                canSlide && dx>abs(dy)*1.3f -> Drag.BACK
                canPull && dy>abs(dx)*1.3f -> Drag.REFRESH
                else -> Drag.CHILD
            }
            if (drag!=Drag.CHILD) {
                val cancel=MotionEvent.obtain(event)
                cancel.action=MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                body.animate().cancel()
                icon.animate().cancel()
            }
        }
        if (drag==Drag.DECIDE || drag==Drag.CHILD) return super.dispatchTouchEvent(event)
        if (action==MotionEvent.ACTION_MOVE) {
            if (drag==Drag.BACK) translationX=dx.coerceAtLeast(0f)
            else {
                val ratio=(dy/threshold).coerceIn(0f,1.35f)
                body.translationY=ratio*threshold*.85f
                icon.visibility=VISIBLE
                icon.alpha=ratio.coerceAtMost(1f)
                icon.translationY=(ratio-.8f)*threshold
                icon.rotation=270*(ratio-1f)
                if (ratio>=1 && !armed) performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                armed=ratio>=1
            }
        }
        if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
            val release=action==MotionEvent.ACTION_UP
            if (drag==Drag.BACK) {
                if (release && dx>width*.22f) close()
                else animate().translationX(0f).setDuration(165).start()
            } else {
                body.animate().translationY(0f).setDuration(170).start()
                icon.animate().alpha(0f).setDuration(150).withEndAction { icon.visibility=INVISIBLE }.start()
                if (release && armed) refresh()
                armed=false
            }
            drag=Drag.CHILD
        }
        return true
    }
}
