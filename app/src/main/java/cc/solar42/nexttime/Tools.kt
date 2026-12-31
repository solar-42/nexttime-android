package cc.solar42.nexttime

import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject

@Composable fun Tools(page:String,store:Store,j:Journal,edit:(Memory)->Unit,back:()->Unit) {
    var child by rememberSaveable(page) { mutableStateOf("") }
    val leave:()->Unit={ if(!store.saving) { if(child.isNotEmpty()) child="" else back() } }
    BackHandler { leave() }
    val current=child.ifEmpty { page }
    val states=rememberSaveableStateHolder()
    Column {
        BackRow(current,leave) {
            if(current=="媒体库") TextButton({ child="素材与待整理" }) { Text("整理") }
        }
        states.SaveableStateProvider(current) {
            when(current) {
                "媒体库" -> MediaLibrary(store,j,edit) { child="待整理素材" }
                "待整理素材" -> Desk(store,j,unassigned=true)
                "素材与待整理" -> Desk(store,j)
                "页面横幅与头像" -> Profile(store,j)
                "主题色" -> ThemePicker(store,j)
                "演出资料更新" -> CatalogSettings(store)
                "制作歌手演出档案" -> CatalogGuide()
                "隐私与帮助" -> Help { child=it }
                "关于 NextTime" -> About { child=it }
                "隐私政策" -> Privacy()
                "使用帮助" -> Support()
                "应用更新" -> AppUpdateSettings(store.updates)
                "本次更新" -> ReleaseNotes()
                "字体许可" -> FontLicense()
            }
        }
    }
}
@Composable private fun Profile(store:Store,j:Journal) {
    val x=remember(j.desk) { j.settings() }; var name by rememberSaveable { mutableStateOf(x.optString("nickname")) }
    var slot by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    var reframe by rememberSaveable { mutableStateOf(false) }
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null && slot=="avatar") store.importFiles(listOf(uri),slot)
        else if(uri!=null && slot.startsWith("banner")) selected=uri
    }
    val old=if(reframe) x.optJSONObject(slot) else null
    val source=selected ?: old?.let { store.vault.blob(it.hash) }
    if(source!=null) FrameBanner(slot.last().digitToInt(),source,old,store) { selected=null; reframe=false }
    var emojis by remember { mutableStateOf(false) }
    var replacePhoto by remember { mutableStateOf<String?>(null) }
    fun choose(key:String) {
        slot=key
        runCatching { pick.launch(arrayOf("image/*")) }.onFailure { store.notice="无法启动文件选择器。" }
    }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item {
            SectionTitle("分享署名")
            SettingsGroup {
                Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Avatar(x,64)
                    BasicTextField(name,{ if(it.length<=50) name=it },Modifier.weight(1f),singleLine=true,
                        textStyle=MaterialTheme.typography.bodyLarge.copy(color=colors.onSurface),cursorBrush=SolidColor(colors.primary),
                        decorationBox={ field ->
                            Column(Modifier.heightIn(min=48.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Caption("我的昵称")
                                Box {
                                    if(name.isEmpty()) Text("听歌的人",color=colors.onSurfaceVariant)
                                    field()
                                }
                            }
                        })
                }
                Rule(16)
                SettingsAction("选取 emoji",!store.saving) { emojis=true }
                Rule(16)
                SettingsAction("选取照片",!store.saving) { choose("avatar") }
                if(x.has("avatar")) {
                    Rule(16)
                    SettingsAction("移除照片头像",!store.saving) { store.change(j.configure { remove("avatar") }) }
                }
                Rule(16)
                SettingsAction("保存昵称",!store.saving) {
                    store.change(j.configure { put("nickname",name.trim()) }) { name=name.trim(); store.notice="昵称已保存" }
                }
                Rule(16)
                SettingsSwitch("分享时隐藏昵称",x.optBoolean("anonymous",true),!store.saving) { store.change(j.configure { put("anonymous",it) }) }
            }
            SettingsFootnote("昵称留空时本机显示「听歌的人」。隐藏或未填写昵称时，分享署名为「NextTime 用户」。文件仍含作者标识，头像和横幅仅保存在本机。")
        }
        items(3) { i ->
            val key="banner$i"; val image=x.optJSONObject(key)
            SectionTitle(pages[i]+"横幅")
            SettingsGroup {
                if(image!=null) Box(Modifier.padding(14.dp)) { BannerPreview(image) }
                SettingsAction(if(image==null) "选择照片" else "更换照片",!store.saving) { choose(key) }
                if(image!=null) {
                    Rule(16)
                    SettingsAction("调整取景",!store.saving) { slot=key; reframe=true }
                    Rule(16)
                    SettingsAction("移除横幅",!store.saving) { store.change(j.configure { remove(key) }) }
                }
            }
            if(i==0) SettingsFootnote("建议使用 16:9 照片，可拖动调整或完整显示。")
        }
    }
    if(emojis) AlertDialog(onDismissRequest={ emojis=false },title={ Text("选取 emoji") },text={
        BoxWithConstraints {
            val count=(maxWidth/48.dp).toInt().coerceIn(1,5)
            val cell=maxWidth/count
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for(row in avatarChoices.chunked(count)) Row(Modifier.fillMaxWidth()) {
                    for(emoji in row) Box(Modifier.width(cell).height(50.dp).clip(CircleShape)
                        .clickable(enabled=!store.saving) {
                            emojis=false
                            if(x.has("avatar")) replacePhoto=emoji else store.change(j.withEmoji(emoji))
                        },Alignment.Center) {
                        Text(emoji,fontSize=with(LocalDensity.current) { 25.dp.toSp() },maxLines=1)
                    }
                }
            }
        }
    },confirmButton={ TextButton({ emojis=false }) { Text("取消") } })
    replacePhoto?.let { emoji ->
        AlertDialog(onDismissRequest={ replacePhoto=null },title={ Text("改用 $emoji 作为头像？") },
            text={ Text("将移除当前照片头像，不会修改系统相册、横幅或回忆。") },
            dismissButton={ TextButton({ replacePhoto=null }) { Text("取消") } },
            confirmButton={ TextButton({ replacePhoto=null; store.change(j.withEmoji(emoji)) },enabled=!store.saving) { Text("更换") } })
    }
}
@Composable fun OpenVideo(video:Video) {
    val context=LocalContext.current; val store=LocalStore.current
    TextButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,video.url.toUri())) }.onFailure { store.notice="找不到能打开链接的应用。" } }) { Text("打开 B 站链接 ↗") }
}
@Composable private fun Desk(store:Store,j:Journal,unassigned:Boolean=false) {
    val context=LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(if(unassigned) 1 else 0) }; var query by rememberSaveable { mutableStateOf("") }
    var pasted by remember { mutableStateOf<Video?>(null) }
    pasted?.let { VideoPreview(it,store) { pasted=null } }
    var selection by remember { mutableStateOf<JSONObject?>(null) }; var video by remember { mutableStateOf<Video?>(null) }
    var remove by remember { mutableStateOf<JSONObject?>(null) }; var batch by remember { mutableStateOf(false) }
    val library=remember(j) {
        val linked=j.active.flatMap { it.assets }.filter { it.isNull("publicSource") }.map { obj("asset" to it,"day" to "") }
        (j.shelf+linked).distinctBy { it.asset.hash }
    }
    val suggestions=remember(j) { j.suggestions() }; val x=remember(j) { j.settings() }
    val shelfHashes=remember(j) { j.shelf.map { it.asset.hash }.toSet() }
    val used=remember(j) { j.memories.flatMap { it.assets }.map { it.hash }.toSet() }
    val rows=remember(j,tab) { library.filter { r ->
        if(tab==4) r.optBoolean("ignored") else !r.optBoolean("ignored") && when(tab) {
            1 -> r.asset.hash !in used; 2 -> r.asset.getString("kind")=="photo"; 3 -> r.asset.getString("kind")=="video"; else -> true
        }
    } }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Panel {
            Heading("B 站链接")
            Caption("唯一匹配时关联演出，不标记为看过。短链和匹配不明确的链接留在这里。")
            OutlinedButton({
                pasted=runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip.readVideo() }.getOrNull()
                if(pasted==null) store.notice="请提供一条有效的 B 站视频链接或分享文案。"
            },enabled=!store.saving && !store.catalog.busy) { Text("粘贴并预览链接") }
            for(l in x.list("videos")) {
                Dash(); Text(l.getString("title")); Caption(l.getString("url"))
                val v=Video(l.getString("url"),l.getString("title"))
                Row { TextButton({ video=v }) { Text("关联回忆") }; OpenVideo(v)
                    TextButton({ store.change(j.discardVideo(v.url)) }) { Text("移至最近删除") } }
            }
        } }
        item { Panel {
            Heading("本机素材  ·  ${library.size}"); Caption("保留原文件副本，不会修改系统相册。中断后请重选，同一文件不会重复添加。")
            AddFiles(store)
            if(suggestions.isNotEmpty()) OutlinedButton({ batch=true }) { Text("核对拍摄日期匹配  ·  ${suggestions.values.sumOf { it.size }} 项") }
            if(x.list("undo").isNotEmpty()) TextButton({ store.change(j.undoBatch()) { store.notice="已撤销上批关联，跳过后续编辑和删除的回忆。" } }) { Text("撤销上批关联") }
        } }
        item { Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("全部","未关联","照片","视频","已忽略").forEachIndexed { i,t -> FilterChip(tab==i,{ tab=i },{ Text(t) }) }
        } }
        if(rows.isEmpty()) item { Caption("这里还没有素材") }
        items(rows,key={ it.asset.hash }) { r ->
            val a=r.asset; val ignored=r.optBoolean("ignored"); val shelved=a.hash in shelfHashes
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Thumbnail(a); Column { Heading(a.getString("name")); Caption(r.optString("day").ifBlank { "拍摄日未知" }+" · "+sizeText(a.getLong("bytes")))
                        Caption(if(a.hash in used) "已关联，可跨场复用" else "待整理") }
                }
                Row {
                    TextButton({ selection=a }) { Text("关联回忆") }
                    if(shelved) {
                        TextButton({ store.change(j.configure { put("shelf",JSONArray(list("shelf").map { if(it.asset.hash==a.hash) it.put("ignored",!ignored) else it })) }) }) { Text(if(ignored) "恢复" else "忽略") }
                        TextButton({ remove=a }) { Text("移出素材库") }
                    }
                }
            }
        }
    }
    if(batch) AlertDialog(onDismissRequest={ batch=false },title={ Text("按拍摄日关联？") },text={ Column(Modifier.verticalScroll(rememberScrollState())) {
        Caption("仅匹配当天唯一的一条回忆。日期缺失、跨日或同日多场请手动核对。")
        for(m in j.active.filter { it.id in suggestions }) { Text("${m.date} · ${m.title}"); LazyRow { items(suggestions.getValue(m.id)) { Thumbnail(it) } } }
    } },dismissButton={ TextButton({ batch=false }) { Text("取消") } },confirmButton={ TextButton({ store.change(j.attach(suggestions)) { batch=false } }) { Text("关联以上素材") } })
    if(selection!=null || video!=null) {
        val close={ selection=null; video=null; query="" }
        AlertDialog(onDismissRequest=close,title={ Text("关联到回忆") },text={ Column {
            Search(query,"搜索已有回忆") { query=it }
            if(j.active.isEmpty()) Caption("请先在回忆页创建一条记录。")
            LazyColumn { items(j.active.filter { it.title.contains(query,true) }) { m ->
                TextButton({ val next=video?.let { j.fileVideo(it,m) } ?: j.attach(mapOf(m.id to listOfNotNull(selection)))
                    if(next==j) { store.notice="这条回忆已有关联"; close() } else store.change(next,close)
                },enabled=!store.saving) { Text("${m.date}  ${m.title}") }
            } }
        } },confirmButton={ TextButton(close) { Text("取消") } })
    }
    remove?.let { a -> AlertDialog(onDismissRequest={ remove=null },title={ Text("移出素材库？") },text={ Text("可在最近删除中恢复，保留 30 天。不影响回忆、收件或系统相册。") },
        dismissButton={ TextButton({ remove=null }) { Text("取消") } },confirmButton={ TextButton({ store.change(j.discardShelf(a.hash)) { remove=null } }) { Text("移出") } }) }
}
