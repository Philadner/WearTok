package me.uk.phi.weartok.ui

import android.content.Context
import android.app.Dialog
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.*
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.*

/** One strip follows the player into and out of its action menu. */
internal class BezelStatus(context:Context):View(context) {
    private val timer=Handler(Looper.getMainLooper())
    private val hide=Runnable { visibility=GONE; contentDescription=null; error=null }
    private val ink=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        letterSpacing=.055f
    }
    private val shade=Paint()
    private val backing=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE
        strokeCap=Paint.Cap.ROUND
        color=0xAD48141E.toInt()
    }
    private val path=Path()
    private var label=""
    private var error:String?=null
    private var halfAngle=0f
    private var details:Dialog?=null
    private var closed=false

    init {
        visibility=GONE
        accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE
        setOnClickListener { error?.let { showDetails(it) } }
    }

    fun attachTo(container:FrameLayout) {
        (parent as? ViewGroup)?.removeView(this)
        container.addView(this,FrameLayout.LayoutParams(-1,resources.displayMetrics.widthPixels*46/100,Gravity.TOP))
    }

    fun pending(text:String) = display(text,null,Color.WHITE,0)
    fun hint(text:String) = display(text,null,Color.WHITE,2600)
    fun speed(active:Boolean) {
        if (active && error==null) pending("2× speed")
        else if (!active && label=="2× speed") hide.run()
    }
    fun clearVideoNotice() {
        if (label=="Video · Tap for details" || label=="Feed · Tap for details" || label=="Loading more videos…" || label=="Retrying feed…") {
            timer.removeCallbacks(hide)
            hide.run()
        }
    }
    fun show(result:ActionResult) {
        if (result.error==null) display(result.label,null,0xFF69F5A6.toInt(),2600)
        else display(result.label,result.error,0xFFFF8790.toInt(),9000)
    }

    private fun display(text:String, message:String?, tint:Int, duration:Long) {
        if (closed) return
        timer.removeCallbacks(hide)
        label=text
        error=message
        ink.color=tint
        isClickable=message!=null
        isFocusable=isClickable
        visibility=VISIBLE
        contentDescription=text
        invalidate()
        if (duration>0) timer.postDelayed(hide,duration)
    }

    fun close() {
        closed=true
        timer.removeCallbacks(hide)
        details?.dismiss()
        hide.run()
    }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        if (w==0) return
        shade.shader=LinearGradient(0f,0f,0f,w*.24f,
            0x46000000,Color.TRANSPARENT,Shader.TileMode.CLAMP)
        ink.setShadowLayer(w*.008f,0f,w*.002f,0xD9000000.toInt())
        ink.textSize=w*.054f
        backing.strokeWidth=w*.108f
    }

    override fun onDraw(canvas:Canvas) {
        val c=width/2f
        val radius=width*.402f
        canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),shade)
        val text=TextUtils.ellipsize(label,ink,radius*2.22f,TextUtils.TruncateAt.END).toString()
        val length=ink.measureText(text)
        halfAngle=(length/2f+width*.012f)/radius
        val degrees=Math.toDegrees(halfAngle.toDouble()).toFloat()
        if (error!=null) {
            val r=radius-(ink.ascent()+ink.descent())/2
            canvas.drawArc(c-r,c-r,c+r,c+r,270f-degrees,2*degrees,false,backing)
        }
        path.reset()
        path.addArc(c-radius,c-radius,c+radius,c+radius,195f,150f)
        canvas.drawTextOnPath(text,path,radius*Math.toRadians(75.0).toFloat()-length/2f,0f,ink)
    }

    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        // Pass through the centre of the arc and all non-interactive feedback.
        if (!isClickable) return false
        if (event.actionMasked==MotionEvent.ACTION_DOWN) {
            val x=event.x-width/2f
            val y=width/2f-event.y
            if (hypot(x,y)<width*.34f || abs(atan2(x,y))>halfAngle+.14f) return false
        }
        return super.dispatchTouchEvent(event)
    }

    private fun showDetails(message:String) {
        if (details!=null) return
        val scroll=ScrollView(context)
        val dialog=object:Dialog(context,android.R.style.Theme_Material_NoActionBar_Fullscreen) {
            override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean {
                if (event.action==MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
                    scroll.scrollBy(0,(-event.getAxisValue(MotionEvent.AXIS_SCROLL)*width*.15f).toInt())
                    return true
                }
                return super.dispatchGenericMotionEvent(event)
            }
        }
        details=dialog
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val pad=width/7
        scroll.isFillViewport=true
        scroll.setBackgroundColor(0xFF090B11.toInt())
        scroll.addView(TextView(context).apply {
            setPadding(pad,pad,pad,pad)
            gravity=Gravity.CENTER
            textSize=15f
            setTextColor(Color.WHITE)
            text=resources.getString(me.uk.phi.weartok.R.string.action_details,message)
            setOnClickListener { dialog.dismiss() }
        },-1,-2)
        dialog.setContentView(scroll)
        dialog.setOnDismissListener { details=null }
        dialog.show()
        timer.removeCallbacks(hide)
        hide.run()
    }
}
