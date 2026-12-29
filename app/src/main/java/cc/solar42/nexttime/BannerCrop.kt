package cc.solar42.nexttime

import org.json.JSONObject

internal const val bannerRatio = 16f / 9f
internal data class PhotoFrame(val left:Float, val top:Float, val width:Float, val height:Float)

// Pan is measured in viewport widths, not device pixels. Settings preview, live
// cropper and page header therefore show the same bounds after rotation, too.
internal data class BannerCrop(val zoom:Float=1f, val x:Float=0f, val y:Float=0f, val fit:Boolean=false) {
    fun frame(w:Int,h:Int,width:Float):PhotoFrame {
        require(w>0 && h>0 && width>0)
        val height=width/bannerRatio
        val scale=if(fit) minOf(width/w,height/h) else maxOf(width/w,height/h)*zoom.coerceIn(1f,4f)
        val dw=w*scale; val dh=h*scale
        fun origin(span:Float, offset:Float):Float = if(fit) span/2 else (span/2 + offset*width).coerceIn(minOf(span,0f),0f)
        return PhotoFrame(origin(width-dw,x),origin(height-dh,y),dw,dh)
    }
    fun adjust(w:Int,h:Int,width:Float,dx:Float,dy:Float,factor:Float):BannerCrop {
        if(fit || width<=0) return this
        val z=(zoom*factor).coerceIn(1f,4f)
        val centered=BannerCrop(z).frame(w,h,1f)
        val limitX=maxOf(0f,-centered.left); val limitY=maxOf(0f,-centered.top)
        return BannerCrop(z,(x*z/zoom+dx/width).coerceIn(-limitX,limitX),
            (y*z/zoom+dy/width).coerceIn(-limitY,limitY))
    }
    fun write(photo:JSONObject):JSONObject = JSONObject(photo.toString()).put("framing",
        obj("zoom" to zoom,"x" to x,"y" to y,"fit" to fit))
    companion object {
        fun read(photo:JSONObject):BannerCrop {
            val r=photo.optJSONObject("framing") ?: return BannerCrop()
            fun number(key:String, fallback:Float)=r.optDouble(key,fallback.toDouble()).toFloat().takeIf { it.isFinite() } ?: fallback
            return BannerCrop(number("zoom",1f).coerceIn(1f,4f),number("x",0f),number("y",0f),r.optBoolean("fit"))
        }
    }
}
