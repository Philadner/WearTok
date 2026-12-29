package uk.me.phi.weartok.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import uk.me.phi.weartok.tiktok.TikTokCounts

internal fun compactCount(count:Long?):String {
    if (count==null) return "–"
    if (count<1000) return count.toString()
    val (unit,suffix)=when {
        count>=1_000_000_000 -> 1_000_000_000L to "B"
        count>=1_000_000 -> 1_000_000L to "M"
        else -> 1000L to "K"
    }
    val whole=count/unit
    val tenth=count%unit/(unit/10)
    return if (whole<100 && tenth!=0L) "$whole.$tenth$suffix" else "$whole$suffix"
}

/** A read-only summary. The real action buttons stay below the recipient strip. */
internal class PostCounts(context:Context):LinearLayout(context) {
    private val fields=mutableListOf<TextView>()
    private val names=listOf("Likes","Comments","Saves","Shares")
    init {
        visibility=GONE
        val width=resources.displayMetrics.widthPixels
        gravity=Gravity.CENTER
        setPadding(width/14,0,width/14,width/23)
        for (glyph in listOf("like","comments","save","share")) {
            val cell=LinearLayout(context).apply {
                gravity=Gravity.CENTER
                orientation=VERTICAL
            }
            val icon=SocialIcon(context,glyph,Color.WHITE).apply {
                background=null
                isClickable=false
                isFocusable=false
                importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            cell.addView(icon,width/7,width/7)
            val number=TextView(context).apply {
                gravity=Gravity.CENTER
                setTextColor(Color.WHITE)
                typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
                maxLines=1
                setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
            fields.add(number)
            cell.addView(number,-1,width/11)
            addView(cell,LayoutParams(0,-2,1f))
        }
        bind(null)
    }

    fun bind(counts:TikTokCounts?) {
        val values=listOf(counts?.likes,counts?.comments,counts?.saves,counts?.shares)
        fields.forEachIndexed { i,field ->
            field.text=compactCount(values[i])
            field.contentDescription=names[i]+" "+(values[i]?.toString() ?: "unavailable")
        }
    }
}
