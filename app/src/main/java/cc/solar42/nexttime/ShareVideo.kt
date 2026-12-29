package cc.solar42.nexttime

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val VIDEO_PLACEHOLDER = "B 站视频"
private val platformSuffix = Regex("""[-–—_]\s*(?:哔哩哔哩(?:_bilibili)?|bilibili)$""",RegexOption.IGNORE_CASE)
private val genericTitles = setOf("哔哩哔哩","bilibili","哔哩哔哩_bilibili","分享视频","视频分享","网页链接","b站视频","复制打开哔哩哔哩","分享自哔哩哔哩")

// Inspect only the caption before the URL or an explicit title, never query parameters.
internal fun shareTitle(value:String):String? {
    if(value.length>8192 || "://" in value) return null
    val caption=value.trim().removePrefix("分享自哔哩哔哩：").trim()
    var title=caption.replace(platformSuffix,"").trim()
    if(title.startsWith("【")) {
        var depth=0
        val end=title.indexOfFirst { c ->
            when(c) { '【' -> depth++; '】' -> depth-- }
            depth==0
        }
        if(end<0) return null
        val tail=title.substring(end+1).trim()
        if(tail.isEmpty() || tail.startsWith("复制打开") || tail.startsWith("复制这条信息")) {
            title=title.substring(1,end).trim().replace(platformSuffix,"").trim()
        }
    }
    return title.takeIf { it.length in 1..180 && it.none(Char::isISOControl) &&
        it.lowercase().replace(" ","") !in genericTitles && !it.startsWith("www.",ignoreCase=true) }
}

// Android can repeat a link in the body and ClipData, with its title in a separate field.
internal fun sharedVideo(values:List<String>,titles:List<String> = emptyList()):Video? {
    if(values.any { it.length>8192 || it.toByteArray().size>8192 }) return null
    val (sources,captions)=values.distinct().partition { "://" in it }
    val links=sources.map { parseVideo(it) ?: return null }
    val link=links.firstOrNull() ?: return null
    if(links.any { it.url!=link.url }) return null
    val title=links.firstOrNull { it.title!=VIDEO_PLACEHOLDER }?.title
        ?: (titles+captions).firstNotNullOfOrNull(::shareTitle) ?: VIDEO_PLACEHOLDER
    return link.copy(title=title)
}

internal fun catalogVideoTitle(url:String,shows:List<Show>):String? = shows.asSequence()
    .flatMap { it.videos }.filter { it.url==url }.mapNotNull { shareTitle(it.title) }
    .distinct().take(2).singleOrNull()

private fun CharSequence.bounded() = take(8193).toString()
internal fun ClipData?.readVideo(intent:Intent?=null):Video? {
    val texts=mutableListOf<String>()
    intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { texts+=it.bounded() }
    if(this!=null) {
        if(itemCount>12) return null
        for(i in 0 until itemCount) {
            val item=getItemAt(i)
            item.text?.let { texts+=it.bounded() }
            // Do not coerce text, read content providers or follow redirects.
            item.uri?.takeIf { it.scheme=="https" || it.scheme=="http" }?.let { texts+=it.toString() }
        }
    }
    return sharedVideo(texts,listOfNotNull(intent?.getCharSequenceExtra(Intent.EXTRA_TITLE)?.bounded(),
        intent?.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.bounded()))
}

@Composable internal fun VideoPreview(video:Video,store:Store,dismiss:()->Unit) {
    val shows=store.shows
    val lookup=video.title==VIDEO_PLACEHOLDER
    var edited by remember(video) { mutableStateOf<String?>(null) }
    var suggested by remember(video,shows) { mutableStateOf<String?>(null) }
    var searching by remember(video,shows) { mutableStateOf(lookup && shows.isNotEmpty()) }
    LaunchedEffect(video,shows) {
        if (searching) {
            suggested=withContext(Dispatchers.Default) { runCatching { catalogVideoTitle(video.url,shows) }.getOrNull() }
            searching=false
        }
    }
    val title=edited ?: if(lookup) suggested.orEmpty() else video.title
    val invalid=title.isNotBlank() && (title.any(Char::isISOControl) || "://" in title)
    AlertDialog(onDismissRequest=dismiss,title={ Text("保存 B 站链接？") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title,{ if(it.length<=180) edited=it },Modifier.fillMaxWidth(),label={ Text("视频标题（选填）") },
                placeholder={ Text(VIDEO_PLACEHOLDER) },isError=invalid,maxLines=4)
            if(invalid) Caption("请填写单行标题，不含网址。")
            else if(lookup && edited==null) Caption(when {
                store.catalog.busy || searching -> "正在核对本机演出资料…"
                suggested!=null -> "标题来自本机演出资料。"
                else -> "未识别到标题，可以手动补填。"
            })
            Text(video.url,style=MaterialTheme.typography.bodySmall)
            Caption(if(video.url.startsWith("https://b23.tv/")) "短链接会放入待整理，不会自动访问视频。" else "唯一匹配时会关联演出，不会标记为看过。")
        }
    },dismissButton={ TextButton(dismiss) { Text("忽略") } },confirmButton={
        TextButton({ dismiss(); store.video(video.copy(title=title.trim().ifBlank { VIDEO_PLACEHOLDER })) },
            enabled=!invalid && !searching && !store.saving && !store.catalog.busy) { Text("保存") }
    })
}
