package uk.me.phi.weartok.ui

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.Layout
import android.text.StaticLayout
import android.view.View
import java.text.BreakIterator
import kotlin.math.*

/** Wrap to the measured length of each arc. Break long tags only at character boundaries. */
internal fun captionLines(text:String, limit:Int, available:(Int)->Float, measure:(String)->Float):List<String> {
    var remaining=text.replace(Regex("\\s+")," ").trim()
    val lines=mutableListOf<String>()
    val breaks=BreakIterator.getCharacterInstance()
    while (remaining.isNotEmpty() && lines.size<limit) {
        val width=available(lines.size)
        if (measure(remaining)<=width) {
            lines.add(remaining)
            break
        }
        val suffix=if (lines.size==limit-1) "…" else ""
        breaks.setText(remaining)
        var end=breaks.first()
        var space=0
        while (true) {
            val next=breaks.next()
            if (next==BreakIterator.DONE) break
            if (end>0 && measure(remaining.substring(0,next)+suffix)>width) break
            end=next
            if (remaining[end-1]==' ') space=end
        }
        val cut=if (space>end/2 && remaining.getOrNull(end)!=' ') space else end
        lines.add(remaining.take(cut).trimEnd()+suffix)
        remaining=remaining.drop(cut).trimStart()
    }
    return lines
}

internal class ArcCaption(context:Context):View(context) {
    private val ink=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        color=Color.WHITE
        letterSpacing=.036f
    }
    private val path=Path()
    private var rows=emptyList<String>()
    var onExpansion:(Boolean)->Unit={}
    private var expanded=false
    private var paragraph:StaticLayout?=null
    var text=""
        set(value) {
            if (field==value) return
            field=value
            contentDescription=value
            requestLayout()
            invalidate()
        }

    init {
        setOnClickListener {
            expanded=!expanded
            onExpansion(expanded)
            requestLayout()
            invalidate()
        }
    }

    private fun radius(i:Int,w:Int)=w*(.406f-.077f*i)
    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val w=MeasureSpec.getSize(widthSpec)
        if (w<=0) { setMeasuredDimension(0,0); return }
        if (expanded) {
            ink.textSize=w*.061f
            ink.letterSpacing=.01f
            val block=StaticLayout.Builder.obtain(text,0,text.length,ink,(w*.76f).roundToInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(w*.011f,1f)
                .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                .build()
            paragraph=block
            setMeasuredDimension(w,block.height+(w*.215f).roundToInt())
            return
        }
        paragraph=null
        ink.textSize=w*.055f
        ink.letterSpacing=.036f
        rows=captionLines(text,3,
            { radius(it,w)*2.02f },{ ink.measureText(it) })
        // A short string occupies just the crown of its circle. Fit the row below
        // the actual lowest letter rather than reserving three full semicircles.
        var bottom=w*.20f
        rows.forEachIndexed { i,line ->
            val r=radius(i,w)
            val angle=ink.measureText(line)/(2f*r)
            bottom=max(bottom,w*.5f-(r-ink.descent())*cos(angle)+w*.016f)
        }
        setMeasuredDimension(w,bottom.roundToInt())
    }

    override fun onDraw(canvas:Canvas) {
        paragraph?.let { block ->
            canvas.save()
            canvas.translate((width-block.width)/2f,width*.158f)
            block.draw(canvas)
            canvas.restore()
            return
        }
        val x=width/2f
        rows.forEachIndexed { i,line ->
            val r=radius(i,width)
            val y=x
            path.reset()
            path.addArc(x-r,y-r,x+r,y+r,202f,136f)
            val offset=r*Math.toRadians(68.0).toFloat()-ink.measureText(line)/2f
            canvas.drawTextOnPath(line,path,offset,0f,ink)
        }
    }
}
