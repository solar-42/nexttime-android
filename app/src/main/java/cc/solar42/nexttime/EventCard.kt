package cc.solar42.nexttime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.io.File

// A card is rendered from this explicit allowlist, never from an editor screenshot.
internal data class EventCard(val title:String,val date:String,val place:String)
internal fun Memory.card()=EventCard(title,date.replace('-','.').ifBlank { "日期待定" },
    listOf(city,venue).filter(String::isNotBlank).joinToString(" · ").ifBlank { "地点待定" })

internal fun EventCard.writePng(theme:Int,file:File) {
    val (paper,card,accent,stamp)=palette[theme].map(Long::toInt)
    val image=Bitmap.createBitmap(1080,1350,Bitmap.Config.ARGB_8888)
    try {
        val c=Canvas(image); c.drawColor(paper)
        val p=TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.color=card; c.drawRoundRect(68f,100f,1012f,1250f,44f,44f,p)
        c.save(); c.rotate(-3f,540f,100f); p.color=0x96D9C58C.toInt()
        c.drawRect(425f,74f,655f,126f,p); c.restore()
        fun text(value:String,y:Float,size:Float,color:Int,lines:Int=1,bold:Boolean=false) {
            p.color=color; p.textSize=size
            p.typeface=if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val layout=StaticLayout.Builder.obtain(value,0,value.length,p,812).setMaxLines(lines)
                .setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
            c.save(); c.translate(134f,y); layout.draw(c); c.restore()
        }
        text("NextTime   /   演出手记",188f,38f,accent,bold=true)
        text(date,334f,62f,accent,bold=true)
        text(title,464f,84f,0xFF292C26.toInt(),4,true)
        p.color=accent; p.strokeWidth=3f; p.pathEffect=DashPathEffect(floatArrayOf(14f,11f),0f)
        c.drawLine(134f,947f,946f,947f,p); p.pathEffect=null
        p.color=paper; for(x in listOf(68f,1012f)) c.drawCircle(x,947f,24f,p)
        text(place,1006f,44f,accent,2)
        text("下次见。",1150f,34f,stamp,bold=true)
        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
    } catch(e:Exception) { file.delete(); throw e }
    finally { image.recycle() }
}
