package cc.solar42.nexttime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private fun decodeBanner(context:Context, source:Any):Bitmap {
    val input=when(source) {
        is File -> ImageDecoder.createSource(source)
        is Uri -> { require(source.scheme=="content"); ImageDecoder.createSource(context.contentResolver,source) }
        else -> error("Unknown banner source")
    }
    return ImageDecoder.decodeBitmap(input) { decoder,info,_ ->
        val w=info.size.width; val h=info.size.height
        val scale=minOf(1f,2048f/maxOf(w,h))
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        decoder.setTargetSize(maxOf(1,(w*scale).toInt()),maxOf(1,(h*scale).toInt()))
    }
}

// Only pixels are re-encoded, never EXIF, GPS or the original file name.
internal fun storeBanner(folder:File, image:Bitmap):JSONObject {
    folder.mkdirs()
    val temp=File.createTempFile("take-",".jpg",folder)
    try {
        val md=digest()
        java.security.DigestOutputStream(temp.outputStream().buffered(),md).use {
            check(image.compress(Bitmap.CompressFormat.JPEG,92,it))
        }
        val hash=md.hex(); val target=folder.blob(hash)
        if(!target.exists()) check(temp.renameTo(target))
        return obj("id" to newId(),"kind" to "photo","blobSha256" to hash,
            "width" to image.width,"height" to image.height,"mimeType" to "image/jpeg")
    } finally { temp.delete() }
}

@Composable private fun LoadBanner(source:Any,content:@Composable (Bitmap)->Unit) = key(source) {
    val context=LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val image by produceState<Bitmap?>(null,source) {
        value=withContext(Dispatchers.IO) { try { decodeBanner(context,source) } catch(_:Exception) { null } }
        failed=value==null
    }
    val loaded=image
    if(loaded!=null) content(loaded)
    else Box(Modifier.fillMaxWidth().aspectRatio(bannerRatio).background(colors.surfaceVariant),contentAlignment=Alignment.Center) {
        if(failed) Caption("无法读取横幅，请重新选择照片。") else CircularProgressIndicator(Modifier.size(24.dp))
    }
}

@Composable private fun BannerPicture(image:Bitmap,crop:BannerCrop,modifier:Modifier=Modifier) {
    val paint=remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    Canvas(modifier.fillMaxWidth().aspectRatio(bannerRatio).background(Color(0xff222321))) {
        val frame=crop.frame(image.width,image.height,size.width)
        drawContext.canvas.nativeCanvas.drawBitmap(image,null,
            RectF(frame.left,frame.top,frame.left+frame.width,frame.top+frame.height),paint)
    }
}

@Composable internal fun BannerPreview(asset:JSONObject) {
    Box(Modifier.clip(RoundedCornerShape(12.dp))) {
        LoadBanner(LocalStore.current.vault.blob(asset.hash)) { BannerPicture(it,BannerCrop.read(asset)) }
    }
}

@Composable internal fun BannerButton(icon:ImageVector,label:String,click:()->Unit) {
    IconButton(click,modifier=Modifier.size(48.dp)) {
        Box(Modifier.size(43.dp).background(Color.Black.copy(.60f),CircleShape),contentAlignment=Alignment.Center) {
            Icon(icon,label,Modifier.size(22.dp),tint=Color.White)
        }
    }
}

@Composable private fun BoxScope.BannerTitle(tab:Int,outside:Boolean) {
    val density=LocalDensity.current
    val shadow=Shadow(Color.Black.copy(.4f),Offset(0f,2f),3f)
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().drawBehind {
        val fade=68.dp.toPx()
        val gradient=Brush.verticalGradient(0f to Color.Transparent, fade/(fade+size.height) to Color.Black.copy(.56f),
            1f to Color.Black.copy(.76f),startY=-fade,endY=size.height)
        drawRect(gradient,Offset(0f,-fade),Size(size.width,size.height+fade))
    }.padding(start=16.dp,end=16.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        val titleSize=with(density) { minOf(36.sp.toDp(),40.dp).toSp() }
        val titleHeight=with(density) { minOf(45.sp.toDp(),50.dp).toSp() }
        Text(pages[tab],Modifier.semantics { heading() },style=TextStyle(fontFamily=titleFace,fontSize=titleSize,
            lineHeight=titleHeight,letterSpacing=2.sp,color=Color.White,shadow=shadow))
        if(!outside) Text(subtitles[tab],style=TextStyle(fontSize=13.sp,lineHeight=18.sp,color=Color.White,shadow=shadow))
    }
}

@Composable private fun BannerLayout(tab:Int,modifier:Modifier=Modifier,actions:@Composable ()->Unit={},picture:@Composable ()->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale=LocalDensity.current.fontScale
        // Leave room for the action row and a wrapped caption on compact screens.
        val outside=scale>=1.4f || maxWidth<270.dp || (maxWidth<315.dp && scale>1.1f)
        Column {
            Box(modifier.fillMaxWidth().aspectRatio(bannerRatio).clip(RoundedCornerShape(18.dp)).background(Color.DarkGray)) {
                picture()
                BannerTitle(tab,outside)
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) { actions() }
            }
            if(outside) Box(Modifier.padding(horizontal=12.dp,vertical=9.dp)) { Caption(subtitles[tab]) }
        }
    }
}

@Composable internal fun PageBanner(tab:Int,asset:JSONObject,action:@Composable (Boolean)->Unit) {
    BannerLayout(tab,actions={ action(true) }) {
        LoadBanner(LocalStore.current.vault.blob(asset.hash)) { BannerPicture(it,BannerCrop.read(asset)) }
    }
}

@Composable internal fun FrameBanner(tab:Int,source:Any,previous:JSONObject?,store:Store,close:()->Unit) {
    val initial=previous?.let(BannerCrop::read) ?: BannerCrop()
    var zoom by rememberSaveable { mutableFloatStateOf(initial.zoom) }
    var x by rememberSaveable { mutableFloatStateOf(initial.x) }
    var y by rememberSaveable { mutableFloatStateOf(initial.y) }
    var fit by rememberSaveable { mutableStateOf(initial.fit) }
    fun crop()=BannerCrop(zoom,x,y,fit)
    fun update(c:BannerCrop) { zoom=c.zoom; x=c.x; y=c.y; fit=c.fit }
    val cancel={ if(!store.saving) close() }
    Dialog(cancel,properties=DialogProperties(usePlatformDefaultWidth=false,dismissOnClickOutside=false)) {
        Surface(Modifier.fillMaxSize(),color=colors.background) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(cancel,enabled=!store.saving) { Text("取消") }
                    Spacer(Modifier.weight(1f)); Heading("调整${pages[tab]}横幅"); Spacer(Modifier.weight(1f))
                    TextButton({ update(BannerCrop()) },enabled=!store.saving) { Text("重置") }
                }
                Column(Modifier.widthIn(max=640.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    LoadBanner(source) { image ->
                        var width by remember { mutableFloatStateOf(1f) }
                        fun adjust(dx:Float,dy:Float,factor:Float=1f) {
                            update(crop().adjust(image.width,image.height,width,dx,dy,factor))
                        }
                        BannerLayout(tab,Modifier.onSizeChanged { width=it.width.toFloat() }
                            .pointerInput(image,fit,store.saving) {
                                if(!fit && !store.saving) detectTransformGestures { _,pan,factor,_ -> adjust(pan.x,pan.y,factor) }
                            }) {
                            BannerPicture(image,crop())
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            FilterChip(!fit,{ fit=false },{ Text("填满横幅") },enabled=!store.saving)
                            FilterChip(fit,{ fit=true },{ Text("完整显示") },enabled=!store.saving)
                        }
                        if(fit) Caption("保留整张照片，比例不同的部分留边。") else {
                            Caption("拖动照片调整位置，双指缩放，或用下方控件微调。")
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("缩放"); Slider(zoom,{ adjust(0f,0f,it/zoom) },Modifier.padding(horizontal=12.dp).weight(1f),
                                    enabled=!store.saving,valueRange=1f..4f); Text("%.1f×".format(zoom))
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                                for((label,dx,dy) in listOf(Triple("左移",-1,0),Triple("右移",1,0),Triple("上移",0,-1),Triple("下移",0,1))) {
                                    TextButton({ adjust(dx*width/20,dy*width/20) },enabled=!store.saving) { Text(label) }
                                }
                            }
                        }
                        Button({ store.saveBanner(tab,image,previous,crop(),close) },Modifier.fillMaxWidth(),enabled=!store.saving) {
                            Text(if(store.saving) "正在保存…" else "保存横幅")
                        }
                        Caption("16:9 横幅仅保存在本机，不修改相册原件，也不随回忆分享。")
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}
