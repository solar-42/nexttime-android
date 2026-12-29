package cc.solar42.nexttime

import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

internal fun sizeText(n:Long)=if(n<1048576) "${(n+1023)/1024} KB" else "%.1f MB".format(n/1048576.0)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val decoderPool=Dispatchers.IO.limitedParallelism(2)
@Composable internal fun Picture(a:JSONObject,modifier:Modifier,folder:File=LocalStore.current.vault,limit:Int=320,full:Boolean=false) {
    val file=folder.blob(a.hash); val video=a.getString("kind")=="video"
    var failed by remember(file) { mutableStateOf(false) }
    val image by produceState<android.graphics.Bitmap?>(null,file,limit) {
        value=withContext(decoderPool) {
            try {
                if(video) {
                    val r=MediaMetadataRetriever()
                    try { r.setDataSource(file.absolutePath); r.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,limit,limit) }
                    finally { r.release() }
                } else ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d,info,_ ->
                    val w=info.size.width; val h=info.size.height; val scale=minOf(1f,limit.toFloat()/maxOf(w,h))
                    d.setTargetSize(maxOf(1,(w*scale).toInt()),maxOf(1,(h*scale).toInt()))
                }
            } catch(_:Exception) { null }
        }
        failed=value==null
    }
    Box(modifier.background(colors.surfaceVariant),contentAlignment=Alignment.Center) {
        image?.let { Image(it.asImageBitmap(),if(video) "视频预览" else "照片",Modifier.fillMaxSize(),contentScale=if(full) ContentScale.Fit else ContentScale.Crop) }
        if(failed) Caption("无法预览")
        if(video) {
            val sec=(a.optLong("durationMs")+999)/1000
            Text("▶ %d:%02d".format(sec/60,sec%60),Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(.65f)).padding(3.dp),color=Color.White,style=MaterialTheme.typography.labelSmall)
        }
    }
}
@Composable internal fun Thumbnail(a:JSONObject,folder:File=LocalStore.current.vault) {
    var open by remember(a.hash) { mutableStateOf(false) }
    Picture(a,Modifier.size(82.dp).clip(RoundedCornerShape(12.dp)).clickable { open=true },folder)
    if(open) Dialog({ open=false },properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center) {
            if(a.getString("kind")=="video") {
                var failed by remember { mutableStateOf(false) }
                if(failed) Text("无法播放此格式，请保留原件。",color=Color.White)
                else AndroidView(factory={ context -> VideoView(context).apply {
                    setMediaController(MediaController(context)); setOnErrorListener { _,_,_ -> failed=true; true }
                    setVideoPath(folder.blob(a.hash).absolutePath); start()
                } },modifier=Modifier.fillMaxWidth(),onRelease={ it.stopPlayback() })
            } else {
                var zoom by remember { mutableFloatStateOf(1f) }; var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                Picture(a,Modifier.fillMaxSize().pointerInput(Unit) { detectTransformGestures { _,pan,factor,_ ->
                    zoom=(zoom*factor).coerceIn(1f,5f); offset=if(zoom==1f) androidx.compose.ui.geometry.Offset.Zero else offset+pan
                } }.graphicsLayer { scaleX=zoom; scaleY=zoom; translationX=offset.x; translationY=offset.y },folder,2048,true)
            }
            TextButton({ open=false },Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).background(Color.Black.copy(.6f))) { Text("关闭",color=Color.White) }
        }
    }
}
@Composable internal fun MediaStrip(assets:List<JSONObject>,folder:File=LocalStore.current.vault) {
    if(assets.isNotEmpty()) LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) { items(assets) { Thumbnail(it,folder) } }
}
@Composable internal fun AddFiles(store:Store) {
    val album=rememberLauncherForActivityResult(PickMultipleVisualMedia(100)) { store.importFiles(it) }
    val files=rememberLauncherForActivityResult(OpenMultipleDocuments()) { store.importFiles(it) }
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ runCatching { album.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }.onFailure { store.notice="系统相册不可用，请从文件选择。" } },enabled=!store.saving) { Text("从相册添加") }
        OutlinedButton({ runCatching { files.launch(arrayOf("image/*","video/*")) }.onFailure { store.notice="无法启动文件选择器。" } },enabled=!store.saving) { Text("从文件添加") }
    }
}
@Composable fun ClipSummary(m:Memory) {
    val x=remember(m) { m.details() }; val count=x.list("fragments").size; val media=x.list("assets").size; val links=x.list("links").size
    if(count+media+links>0) Caption(listOfNotNull(if(count>0) "$count 个片段" else null,if(media>0) "$media 项素材" else null,if(links>0) "$links 条链接" else null).joinToString("  ·  "))
}
@Composable fun ReceivedDetails(m:Memory,showMedia:Boolean=true) {
    val store=LocalStore.current; val x=remember(m) { m.details() }
    if(x.optString("author").isNotBlank()) Caption("来自 ${x.getString("author")}")
    for(f in x.list("fragments")) {
        Dash(); Heading(f.getString("title").ifEmpty { "片段" }); Text(f.getString("text"))
        f.list("links").forEach { Caption(it.optString("url")) }
    }
    x.optJSONObject("fields")?.list("links")?.forEach { Caption(it.optString("title")+"\n"+it.optString("url")) }
    if(showMedia) MediaStrip(x.list("assets"),store.previewFolder ?: store.vault)
}
@Composable fun FragmentPanel(store:Store,j:Journal,m:Memory,update:(Memory)->Unit) {
    val clips=remember(m.extra) { m.fragments }; val assets=remember(m.extra) { m.assets }
    val pending=remember(m.extra) { m.details().list("pendingMedia") }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    Panel {
        Heading("回忆片段  ·  ${clips.size}")
        for(f in clips) {
            Dash(); val ids=f.rows("media").map { it.getString("assetId") }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(f.getString("title").ifBlank { "片段" },Modifier.weight(1f)); TextButton({ selected=f }) { Text("编辑") }
            }
            if(f.getString("text").isNotBlank()) Text(f.getString("text"))
            f.list("attribution").lastOrNull()?.value("description")?.takeIf { it.isNotBlank() }?.let { Caption(it) }
            MediaStrip(assets.filter { it.uid in ids })
        }
        if(pending.isNotEmpty()) {
            Caption("待整理素材 · 可在编辑片段时选用")
            LazyRow(horizontalArrangement=spacing) { items(pending,key={ it.uid }) { use -> Column {
                Thumbnail(assets.first { it.uid==use.value("assetId") })
                TextButton({ update(m.editDetails { put("pendingMedia",org.json.JSONArray(pending-use)) }.withClips(clips)) }) { Text("移除") }
            } } }
        }
        OutlinedButton({ selected=clip("","") },Modifier.fillMaxWidth()) { Text("添加片段、照片或视频") }
        val x=m.details()
        val links=(x.list("links")+x.optJSONObject("fields")?.list("links").orEmpty()).distinctBy { it.optString("url") }
        for(l in links) {
            Caption(l.getString("title")); val url=l.getString("url")
            androidx.compose.foundation.text.selection.SelectionContainer { Text(url,style=MaterialTheme.typography.bodySmall) }
            parseVideo(url)?.let { link -> OpenVideo(link) }
        }
    }
    selected?.let { f ->
        val existing=clips.any { it.uid==f.uid }
        var title by remember { mutableStateOf(f.getString("title")) }; var text by remember { mutableStateOf(f.getString("text")) }
        val original=f.rows("media").associateBy { it.getString("assetId") }
        var chosen by remember { mutableStateOf(original.keys.toSet()) }
        val options=remember(j,m,f) {
            val used=assets.mapTo(mutableSetOf()) { it.hash }
            val ids=original.keys+pending.map { it.value("assetId") }
            assets.filter { it.uid in ids }+j.shelf.map { it.asset }.filter { used.add(it.hash) }
        }
        Dialog({ selected=null },properties=DialogProperties(usePlatformDefaultWidth=false)) {
            Surface(Modifier.fillMaxSize(),color=colors.background) {
                Column(Modifier.safeDrawingPadding().imePadding()) {
                    BackRow("编辑片段",{ selected=null }) {
                        TextButton({
                            val media=options.filter { it.uid in chosen }
                            val changed=JSONObject(f.toString()).put("title",title.trim()).put("text",text).put("revisionId",newId()).put("updatedAt",timestamp())
                                .put("media",org.json.JSONArray(media.map { a -> original[a.uid] ?: pending.find { it.value("assetId")==a.uid } ?: usage(a) }))
                            if(changed.value("coverAssetId") !in chosen) changed.put("coverAssetId",JSONObject.NULL)
                            val list=if(existing) clips.map { if(it.uid==f.uid) changed else it } else clips+changed
                            val assigned=m.editDetails { put("pendingMedia",org.json.JSONArray(pending.filterNot { it.value("assetId") in chosen })) }
                            update(assigned.withClips(list,media)); selected=null
                        },enabled=!store.saving && (title.isNotBlank() || text.isNotBlank() || chosen.isNotEmpty())) { Text("完成") }
                    }
                    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
                        item { OutlinedTextField(title,{ title=it.take(180) },Modifier.fillMaxWidth(),label={ Text("片段标题") }) }
                        item { OutlinedTextField(text,{ text=it.take(10000) },Modifier.fillMaxWidth(),minLines=3,label={ Text("那一刻") }) }
                        item { Caption("已选 ${chosen.size} 项 · 新增素材会独立保存在本机素材库。完成后请保存回忆。"); AddFiles(store) }
                        items(options,key={ it.uid }) { a -> Row(Modifier.fillMaxWidth().clickable { chosen=if(a.uid in chosen) chosen-a.uid else chosen+a.uid },verticalAlignment=Alignment.CenterVertically) {
                            Thumbnail(a); Text("${a.getString("name")} · ${sizeText(a.getLong("bytes"))}",Modifier.padding(12.dp).weight(1f)); Checkbox(a.uid in chosen,null)
                        } }
                        if(existing) item { TextButton({ update(m.withClips(clips.filterNot { it.uid==f.uid })); selected=null }) { Text("移除片段",color=colors.error) } }
                    }
                }
            }
        }
    }
}

@Composable internal fun MediaLibrary(store:Store,j:Journal,edit:(Memory)->Unit,sort:()->Unit) {
    var filter by rememberSaveable { mutableStateOf(MediaFilter.All) }
    val groups by produceState<List<MediaGroup>?>(null,j,filter) {
        value=null
        value=withContext(Dispatchers.Default) { j.mediaGroups(filter) }
    }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for(option in MediaFilter.entries) FilterChip(option==filter,{ filter=option },{ Text(option.label) })
            }
            AddFiles(store)
        }
        val rows=groups
        if(rows==null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if(rows.isEmpty()) item { Panel {
            Heading("没有符合条件的素材")
            Caption("这里按演出显示本机的照片和视频。新添加的素材可在「未关联」中整理。")
        } }
        else items(rows,key={ it.memory?.id ?: "pending" }) { group ->
            val m=group.memory
            Panel {
                Row(Modifier.fillMaxWidth().clickable { if(m==null) sort() else edit(m) }.heightIn(min=48.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Heading(m?.title ?: "未关联 · 去整理")
                        Caption(listOfNotNull(m?.date?.ifBlank { null },"${group.assets.size} 项素材").joinToString(" · "))
                    }
                    Text("›",color=colors.onSurfaceVariant)
                }
                MediaStrip(group.assets)
            }
        }
    }
}
