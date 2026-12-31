package cc.solar42.nexttime

import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model:Store by viewModels()
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); queue(intent) }
    override fun onResume() { super.onResume(); model.catalog.checkUpdate(false); model.updates.checkUpdate(false) }
    private fun queue(intent:Intent,initial:Boolean=false) {
        try {
            val items:List<Any> = when(intent.action) {
                Intent.ACTION_VIEW -> listOfNotNull(intent.data)
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent,Intent.EXTRA_STREAM,Uri::class.java).orEmpty()
                Intent.ACTION_SEND -> if(intent.type=="text/plain") {
                    // After an upgrade Android may reconstruct the old task's SEND without its payload,
                    // followed by the real launch in onNewIntent. Do not let that shell obscure a new share.
                    if(initial && intent.clipData==null && !intent.hasExtra(Intent.EXTRA_TEXT) &&
                        !intent.hasExtra(Intent.EXTRA_TITLE) && !intent.hasExtra(Intent.EXTRA_SUBJECT)) return
                    val video=intent.clipData.readVideo(intent)
                    if(video==null) {
                        model.notice=if(intent.clipData==null && intent.getCharSequenceExtra(Intent.EXTRA_TEXT).isNullOrBlank())
                            "未收到分享正文。请重新分享，或复制链接后到「回忆 → 待整理素材」粘贴。"
                        else "请一次分享一条有效的 B 站视频链接。"
                        return
                    }
                    listOf(video)
                }
                    else listOfNotNull(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java))
                else -> return
            }
            require(items.isNotEmpty() && items.size+model.incoming.size<=12)
            items.filterIsInstance<Uri>().forEach {
                require(it.toString().length<=8192 && it.scheme=="content" && it.authority!="$packageName.exports" && intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
            }
            model.incoming=(model.incoming+items).distinct()
        } catch(_:Exception) { model.notice="无法读取分享，请从设置中选择文件或粘贴链接。" }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null) queue(intent,initial=true)
        enableEdgeToEdge()
        setContent {
            val store: Store = viewModel()
            val journal = store.journal
            PaperTheme(journal) { dark ->
                LaunchedEffect(dark) {
                    val bars = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT,TRANSPARENT)
                    enableEdgeToEdge(bars,bars)
                }
                if (journal != null) CompositionLocalProvider(LocalStore provides store) { Diary(store,journal) } else Box(Modifier.fillMaxSize(),Alignment.Center) {
                    if (store.readFailed) Text("无法读取本机回忆，已停止写入。请勿卸载应用或清除数据。",Modifier.padding(30.dp))
                    else CircularProgressIndicator()
                }
            }
        }
    }
}

internal val LocalStore=staticCompositionLocalOf<Store> { error("Store unavailable") }
val pages = listOf("回忆", "足迹", "演出", "设置")
private val icons = listOf(Icons.Outlined.FavoriteBorder, Icons.Outlined.LocationOn, Icons.Outlined.DateRange, Icons.Outlined.Settings)

@Composable private fun Diary(store: Store, j: Journal) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showId by rememberSaveable { mutableStateOf("") }
    var exchange by rememberSaveable { mutableStateOf<ExchangeEntry?>(null) }
    var trash by rememberSaveable { mutableStateOf(false) }
    var tools by rememberSaveable { mutableStateOf("") }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { today = LocalDate.now(); delay(30000) } }
    val states = rememberSaveableStateHolder()
    val original = store.editing
    val subpage = tools.isNotEmpty() || exchange!=null || showId.isNotEmpty() || trash || original != null
    val edit: (Memory) -> Unit = { store.editing=it; store.draft=it }
    BackHandler(subpage || tab != 0) {
        if (!store.saving) when {
            original != null -> Unit // Editor handles unsaved changes.
            tools.isNotEmpty() -> tools=""
            exchange!=null -> exchange = null
            trash -> trash = false
            showId.isNotEmpty() -> showId = ""
            else -> tab = 0
        }
    }
    Scaffold(bottomBar = {
        if (!subpage) NavigationBar(containerColor=colors.surface, tonalElevation=0.dp) {
            pages.forEachIndexed { index, title ->
                NavigationBarItem(tab==index, { tab=index }, { Icon(icons[index],null) }, label={ Text(title) },
                    colors=NavigationBarItemDefaults.colors(selectedIconColor=colors.primary,selectedTextColor=colors.primary))
            }
        }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(), contentAlignment=Alignment.TopCenter) {
            Box(Modifier.widthIn(max=680.dp).fillMaxSize()) {
                when {
                    original != null -> Editor(original,j,store,
                        back={ store.editing=null; store.draft=null }, saved={ store.editing=null; store.draft=null; if (showId.isNotEmpty()) { showId=""; tab=0 } })
                    tools=="媒体库" -> states.SaveableStateProvider("library") {
                        Tools(tools,store,j,edit) { tools="" }
                    }
                    tools.isNotEmpty() -> Tools(tools,store,j,edit) { tools="" }
                    exchange!=null -> Exchange(store,j,requireNotNull(exchange)) { exchange=null }
                    trash -> Trash(j,store) { trash=false }
                    showId.isNotEmpty() -> states.SaveableStateProvider("detail-$showId") {
                        Detail(store.listing.find(showId),store,j,edit) { showId="" }
                    }
                    else -> states.SaveableStateProvider(tab) {
                        when (tab) {
                            0 -> Memories(j,today,edit,{ exchange=it },{ tools=it }) { tab=2 }
                            1 -> Footprints(j,store.catalog.seed,edit)
                            2 -> Catalog(store,j) { showId=it }
                            3 -> Settings(store,j,{ tools=it },{ exchange=it }) { trash=true }
                        }
                    }
                }
            }
        }
    }
    val incoming=store.incoming.firstOrNull()
    if(incoming!=null && original==null && store.preview==null && store.outgoing==null && !store.saving && store.notice.isEmpty()) {
        val drop={ store.incoming=store.incoming.drop(1) }
        when(incoming) {
            is Video -> VideoPreview(incoming,store,drop)
            is Uri -> AlertDialog(onDismissRequest=drop,title={ Text("预览分享的文件？") },
                text={ Text("待处理 ${store.incoming.size} 项。确认导入前不会写入日记。") },
                dismissButton={ TextButton(drop) { Text("忽略") } },confirmButton={ TextButton({
                    drop(); tools=""; trash=false; showId=""; exchange=ExchangeEntry.Home; store.openDocument(incoming)
                }) { Text("预览") } })
        }
    }
    if(store.saving && store.progress.isNotEmpty()) AlertDialog(onDismissRequest={},text={ Text(store.progress) },confirmButton={})
    if(store.notice.isNotEmpty()) AlertDialog(onDismissRequest={ store.notice="" },text={ Text(store.notice) },confirmButton={ TextButton({ store.notice="" }) { Text("知道了") } })
    Outgoing(store)
    if (store.writeFailed) AlertDialog(onDismissRequest={ store.writeFailed=false },title={ Text("保存未确认") },
        text={ Text("请检查存储空间并重试。") },confirmButton={ TextButton({ store.writeFailed=false }) { Text("知道了") } })
}
