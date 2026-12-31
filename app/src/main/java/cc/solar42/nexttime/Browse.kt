package cc.solar42.nexttime

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

@Composable fun Memories(j: Journal, today: LocalDate, edit: (Memory)->Unit, export: (ExchangeEntry)->Unit, tools:(String)->Unit, browse: ()->Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    val all = remember(j) { j.active }
    val pending by produceState<Int?>(null,j) {
        value=withContext(Dispatchers.Default) { j.pendingAssets().size+j.settings().list("videos").size }
    }
    val next = if (query+status+year+city == "") j.upcoming(today).firstOrNull() else null
    val matches = all.filter { m ->
        val wish = m.wish && !m.online && !m.offline
        m.title.contains(query.trim(),true) && (city.isEmpty() || m.city==city) && m.date.startsWith(year) &&
            when(status) { "想去" -> wish; "待整理" -> !wish && !m.organized; else -> true }
    }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item {
            Header(0) { onImage ->
                val add={ edit(Memory()) }
                if(onImage) BannerButton(Icons.Outlined.Add,"新建回忆",add)
                else if(all.isNotEmpty()) FilledIconButton(add) { Icon(Icons.Outlined.Add,"新建回忆") }
                if(all.isNotEmpty()) Box {
                    var menu by remember { mutableStateOf(false) }
                    if(onImage) BannerButton(Icons.Outlined.MoreVert,"更多操作") { menu=true }
                    else IconButton({ menu=true }) { Icon(Icons.Outlined.MoreVert,"更多操作") }
                    DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                        DropdownMenuItem({ Text("选择导出…") },{ menu=false; export(ExchangeEntry.Select) })
                        DropdownMenuItem({ Text("导出全部回忆") },{ menu=false; export(ExchangeEntry.All) })
                    }
                }
            }
        }
        if (next!=null) item {
            val days = next.days(today)
            Ticket(next,if (days==0L) "下一场 · 就在今天" else "下一场 · 还有 $days 天") { edit(next) }
        }
        item {
            Surface(shape=MaterialTheme.shapes.large,color=colors.surface,border=BorderStroke(1.dp,colors.outlineVariant)) {
                Column {
                    for((name,icon) in listOf("待整理素材" to R.drawable.ic_intake,"媒体库" to R.drawable.ic_media_library)) {
                        Row(Modifier.fillMaxWidth().clickable { tools(name) }.heightIn(min=48.dp).padding(horizontal=16.dp),
                            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(painterResource(icon),null,Modifier.size(21.dp),tint=colors.primary)
                            Text(name,Modifier.weight(1f))
                            if(name=="待整理素材") Caption(pending?.toString().orEmpty())
                            Text("›",color=colors.onSurfaceVariant,fontSize=21.sp)
                        }
                        if(name=="待整理素材") HorizontalDivider(Modifier.padding(start=47.dp),color=colors.outlineVariant)
                    }
                }
            }
        }
        if (all.isEmpty()) item {
            Box(contentAlignment=Alignment.TopCenter) {
                Panel(Modifier.padding(top=10.dp)) {
                    Icon(Icons.Outlined.FavoriteBorder,null,Modifier.size(31.dp),tint=colors.primary)
                    Text("记录你的第一场演出",fontWeight=FontWeight.Bold,fontSize=21.sp)
                    Caption("把计划、现场和散场后的心情留在这里。")
                    Dash()
                    Button(browse,Modifier.fillMaxWidth()) { Text("从演出档案选择") }
                    OutlinedButton({ edit(Memory()) },Modifier.fillMaxWidth()) { Text("自己新建回忆") }
                    TextButton({ export(ExchangeEntry.Home) },Modifier.fillMaxWidth()) { Text("导入 .nexttime 文件") }
                }
                Box(Modifier.rotateTape())
            }
        } else {
            item {
                Column {
                    Search(query,"搜索演出名称") { query=it }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Picker("状态",status,listOf("想去","待整理")) { status=it }
                        Picker("年份",year,all.map { it.date.take(4) }.distinct().filter(String::isNotEmpty)) { year=it }
                        Picker("城市",city,all.map { it.city }.distinct().filter(String::isNotEmpty)) { city=it }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Caption("共 ${matches.size} 条回忆")
                        if((query+status+year+city).isNotEmpty()) {
                            Spacer(Modifier.weight(1f))
                            TextButton({ query=""; status=""; year=""; city="" }) { Text("清除筛选") }
                        }
                    }
                }
            }
            if(matches.isEmpty()) item { Panel { Heading("没有符合条件的演出"); Caption("试试其他分类或筛选条件。") } }
            items(matches,key={ it.id }) { m ->
                Panel(Modifier.clickable { edit(m) }) {
                    Heading(m.title)
                    Caption(listOf(m.date.ifBlank { "日期待定" },m.city,m.venue).filter(String::isNotBlank).joinToString(" · "))
                    if(m.extra!="{}") ClipSummary(m)
                    if (m.note.isNotBlank()) Text(m.note,maxLines=3,fontSize=15.sp)
                    if (m.stamp.isNotEmpty()) Text(m.stamp,color=colors.error,fontSize=13.sp)
                }
            }
        }
    }
}

@Composable fun Footprints(j: Journal, shows: List<Show>, edit: (Memory)->Unit) {
    val visits = remember(j) { j.visits(false) }
    val pins = remember(visits,shows) { visitPins(visits,shows) }
    val list = rememberLazyListState()
    val map = remember { VenueBrowser() }
    if (map.showing) {
        map.Screen("足迹地图", pins) { id -> visits.find { it.id == id }?.let(edit) }
        return
    }
    LazyColumn(state=list,contentPadding=margins,verticalArrangement=spacing) {
        item { Header(1) { map.Button(pins,it) } }
        item {
            Panel {
                Row {
                    listOf("线下演出" to visits.size,"到过城市" to j.cities.size,"陪伴年份" to j.years.size).forEach { (label,n) ->
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text("$n",fontSize=30.sp,lineHeight=40.sp,color=colors.primary,fontWeight=FontWeight.Bold)
                            Caption(label)
                        }
                    }
                }
                Dash(); Caption("线上看过 ${j.visits(true).size} 场，不计入线下足迹。")
            }
        }
        if (visits.isEmpty()) item { Panel { Heading("现场足迹会出现在这里"); Caption("在回忆中标记「线下看过」，即可加入足迹。") } }
        if (pins.missing > 0 && shows.isNotEmpty()) item { Caption("${pins.missing} 场暂无匹配的场馆坐标，仅在列表显示。") }
        visits.groupBy { it.city.trim().ifBlank { "城市待定" } }.forEach { (city,group) ->
            item { Heading("$city · ${group.size} 场") }
            items(group,key={ it.id }) { m -> Panel(Modifier.clickable { edit(m) }) { Heading(m.title); Caption("${m.date.ifEmpty { "日期待定" }}   ${m.venue}") } }
        }
    }
}

@Composable fun Catalog(store: Store,j: Journal,open: (String)->Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var artist by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf("") }
    var favorites by rememberSaveable { mutableStateOf(false) }
    val filters = Filters(query,artist,year,place,favorites)
    val shows = store.shows
    val results = remember(shows,filters,j.favorites) { shows.filter { filters.matches(it,j.favorites) } }
    val list = rememberLazyListState()
    val pins = remember(results) { catalogPins(results) }
    val map = remember { VenueBrowser() }
    if (map.showing) {
        map.Screen("演出地图",pins,open)
        return
    }
    LazyColumn(state=list,contentPadding=margins,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Header(2) { map.Button(pins,it) } }
        item { Caption(store.catalogStatus) }
        if (shows.isNotEmpty()) {
            item {
                Column {
                    Search(query,"搜索演出、场馆或歌名") { query=it }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                        IconToggleButton(favorites,{ favorites=it }) { Icon(if (favorites) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,"只看收藏",tint=colors.primary) }
                        Picker("歌手",artist,shows.map { it.artist }.distinct()) { artist=it }
                        Picker("年份",year,shows.map { it.date.take(4) }.distinct()) { year=it }
                        Picker("城市",place,shows.map { it.place }.distinct().sorted()) { place=it }
                    }
                    if (filters!=Filters()) Row(verticalAlignment=Alignment.CenterVertically) {
                        Caption("找到 ${results.size} 场"); Spacer(Modifier.weight(1f))
                        TextButton({ query=""; artist=""; year=""; place=""; favorites=false }) { Text("清除筛选") }
                    }
                }
            }
            items(results,key={ it.id }) { s ->
                Panel(Modifier.clickable { open(s.id) }) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(s.date.replace('-','.')+"   /   "+s.place,Modifier.weight(1f),fontSize=13.sp,color=colors.primary,fontWeight=FontWeight.SemiBold)
                        if (s.isFavorite(j.favorites)) Icon(Icons.Outlined.Favorite,"已收藏",Modifier.size(18.dp),tint=colors.error)
                    }
                    Heading(s.title)
                    if (s.venue.isNotEmpty()) Caption(s.venue)
                    if (query.isNotBlank()) s.songs.firstOrNull { it.contains(query.trim(),true) }?.let { Caption("♪  $it") }
                }
            }
        }
    }
}

@Composable fun Detail(primary: Show?,store: Store,j: Journal,edit: (Memory)->Unit,back: ()->Unit) {
    val copy=primary?.let { store.listing.localCopy(it.id) }
    var local by rememberSaveable(primary?.id) { mutableStateOf(false) }
    val viewingCopy=local && copy!=null
    val s=if(viewingCopy) copy else primary
    androidx.activity.compose.BackHandler(viewingCopy) { local=false }
    Column {
        BackRow(if(viewingCopy) "本地导入的资料" else "演出档案",{ if(viewingCopy) local=false else back() }) {
            if (s!=null) {
                val saved = s.isFavorite(j.favorites)
                IconButton({ store.change(j.toggleFavorite(s)) },enabled=!store.saving) {
                    Icon(if (saved) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,if (saved) "取消收藏" else "收藏",tint=colors.error)
                }
            }
        }
        if (s==null) { Text(store.catalogStatus,Modifier.padding(margins)); return@Column }
        val existing = remember(j,s.id) { j.forShow(s.id) }
        val videos=remember(s) { s.videos.distinctBy { it.url } }
        LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
            item { Ticket(s.draft(),s.artist,s) }
            if(s.version==0) item {
                val manual=j.manual.firstOrNull { s.id.startsWith("local:${it.dataset}:") }
                Caption("手动档案 · ${manual?.dataset.orEmpty()}")
                MediaStrip(remember(s,manual) { manual?.pictures(s).orEmpty() })
            }
            if(copy!=null) item { OutlinedButton({ local=!local },Modifier.fillMaxWidth()) {
                Text(if(viewingCopy) "返回官方档案" else "查看本地导入的资料")
            } }
            if(existing.isEmpty()) item { Button({ edit(s.draft()) },Modifier.fillMaxWidth().heightIn(min=50.dp)) { Text("记一条回忆") } }
            items(existing,key={ it.id }) { m ->
                Button({ edit(m) },Modifier.fillMaxWidth().heightIn(min=50.dp)) {
                    Text(if(existing.size==1) "打开我的回忆" else if(m.eventId.startsWith("local:")) "打开我的回忆 · 手动档案" else "打开我的回忆 · 官方档案")
                }
            }
            if (s.address.isNotEmpty()) item { Caption(s.address) }
            if(videos.isNotEmpty()) item { Panel {
                Heading("相关视频")
                for(video in videos) { Text(video.title); OpenVideo(video) }
            } }
            item { Heading(if (s.songs.isEmpty()) "暂无曲目记录" else "演出歌单 · ${s.songs.size} 首") }
            itemsIndexed(s.songs) { index,song ->
                Row(Modifier.padding(horizontal=4.dp)) { Text((index+1).toString().padStart(2,'0'),Modifier.width(42.dp),color=colors.primary); Text(song) }
                HorizontalDivider(Modifier.padding(top=12.dp))
            }
        }
    }
}
