package me.uk.phi.weartok.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.ImageButton

internal class SocialIcon(context: Context, private val glyph: String, private val accent: Int) : ImageButton(context) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
        strokeWidth=2f
    }
    private val shape=Path()
    var status="off"
        set(value) {
            field=value
            isEnabled=value=="off" || value=="unknown"
            alpha=if (value=="loading" || value=="unknown") .48f else 1f
            invalidate()
        }
    init {
        val base=GradientDrawable().apply { setColor(0xFF242833.toInt());cornerRadius=200f }
        background=RippleDrawable(ColorStateList.valueOf(0x44FFFFFF),base,null)
        isFocusable=true
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val on=status=="on"
        c.save()
        c.translate(width/2f,height/2f)
        val scale=minOf(width,height)/44f
        c.scale(scale,scale)
        c.translate(-12f,-12f)
        ink.color=if (!on) Color.WHITE else when (glyph) {
            "like" -> 0xFFFF446A.toInt()
            "save" -> 0xFFFFD44E.toInt()
            else -> accent
        }
        ink.style=Paint.Style.STROKE
        shape.reset()
        when (glyph) {
            "like" -> {
                shape.moveTo(12f,21f)
                shape.cubicTo(9f,18f,2f,14f,2f,8f)
                shape.cubicTo(2f,2f,9f,1.5f,12f,6f)
                shape.cubicTo(15f,1.5f,22f,2f,22f,8f)
                shape.cubicTo(22f,14f,15f,18f,12f,21f)
                shape.close()
            }
            "save" -> {
                shape.moveTo(5f,21f); shape.lineTo(5f,5f); shape.quadTo(5f,3f,7f,3f)
                shape.lineTo(17f,3f); shape.quadTo(19f,3f,19f,5f); shape.lineTo(19f,21f)
                shape.lineTo(12f,16f); shape.close()
            }
            "comments" -> {
                shape.moveTo(5f,18f)
                shape.cubicTo(-1f,12f,3f,3f,12f,3f)
                shape.cubicTo(25f,3f,25f,21f,12f,21f)
                shape.quadTo(10f,21f,9f,20f)
                shape.lineTo(4f,22f)
                shape.close()
                for (x in listOf(8f,12f,16f)) c.drawPoint(x,12f,ink)
            }
            "share" -> {
                shape.moveTo(2f,20f)
                shape.quadTo(3f,8f,14f,8f)
                shape.lineTo(14f,3f)
                shape.lineTo(23f,11f)
                shape.lineTo(14f,19f)
                shape.lineTo(14f,14f)
                shape.quadTo(7f,14f,2f,20f)
                shape.close()
            }
            "refresh" -> {
                shape.addArc(3f,3f,21f,21f,10f,290f)
                shape.moveTo(11f,2f); shape.lineTo(17f,4f); shape.lineTo(14f,9f)
            }
            "follow" -> if (on) {
                shape.moveTo(4f,12f); shape.lineTo(10f,18f); shape.lineTo(20f,6f)
            } else {
                shape.moveTo(5f,12f); shape.lineTo(19f,12f)
                shape.moveTo(12f,5f); shape.lineTo(12f,19f)
            }
            "phone" -> {
                c.drawRoundRect(5.5f,2f,18.5f,22f,2.5f,2.5f,ink)
                c.drawLine(10.5f,18.5f,13.5f,18.5f,ink)
            }
            "fill","fit" -> {
                val edge=if (glyph=="fill") 3f else 9f
                val end=if (glyph=="fill") 9f else 3f
                repeat(4) {
                    c.drawLine(edge,edge,end,edge,ink)
                    c.drawLine(edge,edge,edge,end,ink)
                    c.rotate(90f,12f,12f)
                }
            }
        }
        if (on && (glyph=="like" || glyph=="save")) ink.style=Paint.Style.FILL_AND_STROKE
        c.drawPath(shape,ink)
        if (status=="unknown" || status=="loading") {
            ink.style=Paint.Style.FILL
            ink.color=0xFF242833.toInt()
            c.drawCircle(21f,20f,6f,ink)
            ink.color=Color.WHITE
            ink.textSize=10f
            ink.textAlign=Paint.Align.CENTER
            c.drawText(if (status=="unknown") "?" else "…",21f,23f,ink)
            ink.strokeWidth=2f
        }
        c.restore()
    }
}
