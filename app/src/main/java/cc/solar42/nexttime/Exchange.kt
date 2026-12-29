package cc.solar42.nexttime

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ExchangeEntry { Home, Select, All, Inbox, Import }

@Composable fun Exchange(store: Store,j: Journal,entry:ExchangeEntry,back:()->Unit) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(),store::openDocument)
    var page by rememberSaveable(entry) { mutableStateOf(when(entry) {
        ExchangeEntry.Home, ExchangeEntry.Import -> ""
        ExchangeEntry.Inbox -> "收件箱"
        ExchangeEntry.Select, ExchangeEntry.All -> "导出回忆"
    }) }
    val plan = store.preview
    val bytes = store.outgoing
    val busy = store.saving
    // A direct file pick has no intermediate exchange menu in its back stack.
    if(entry==ExchangeEntry.Import && plan==null && !busy) {
        LaunchedEffect(Unit) { back() }
        return
    }
    val leave:()->Unit = {
        if (!busy) when {
            plan!=null || bytes!=null -> store.clearTransfer()
            page=="导出回忆" && entry==ExchangeEntry.Inbox -> page=""
            page.isEmpty() && entry==ExchangeEntry.Inbox -> page="收件箱"
            page.isNotEmpty() && entry==ExchangeEntry.Home -> page=""
            else -> back()
        }
    }
    BackHandler { leave() }
    Column {
        BackRow(when {
            plan!=null || entry==ExchangeEntry.Import -> "导入预览"
            page=="收件箱" -> "收到的回忆"
            else -> page.ifEmpty { "回忆互通" }
        },leave) {
            if(page=="收件箱" && entry==ExchangeEntry.Inbox && plan==null)
                TextButton({ page="" },enabled=!busy) { Text("回忆互通") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            plan!=null -> ImportPreview(j,plan,store)
            entry==ExchangeEntry.Import -> Unit
            page=="导出回忆" -> ExportSelection(j,store,entry==ExchangeEntry.All)
            page=="收件箱" -> Inbox(j,store)
            else -> LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
                item { Panel {
                    Heading("打开 .nexttime 文件")
                    Caption("先核对内容，再决定收下或恢复。支持演出档案、单场分享、多人回忆备份。")
                    Button({ open.launch(arrayOf("*/*")) },Modifier.fillMaxWidth(),enabled=!busy) { Text("选择文件") }
                } }
                item { Panel {
                    Heading("导出我的回忆")
                    Caption("可选 ${j.active.size} 条，包含观演标记和关联的演出档案。可另选收件，不含最近删除、收藏或设置。")
                    OutlinedButton({ page="导出回忆" },Modifier.fillMaxWidth(),enabled=!busy && (j.active.isNotEmpty() || j.inbox.any { it.sender.isNotEmpty() })) { Text("选择回忆") }
                } }
                item { Panel(Modifier.clickable(enabled=!busy) { page="收件箱" }) {
                    Heading("收件箱  ·  ${j.inbox.size} 条")
                    Caption("可以关联或复制到自己的回忆，不会改变你的足迹。")
                } }
                item { Caption("文件未加密，请只交给信任的人。原始媒体可能包含拍摄位置。选择云盘时，文件会经由相应服务。") }
            }
        }
    }
}

@Composable private fun Option(label:String,on:Boolean,enabled:Boolean=true,change:(Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f)); Switch(on,change,enabled=enabled)
    }
}

private data class PreviewCounts(val receive:Int,val restore:Int,val assets:Int,val others:Int,val restoreError:String?)
@Composable private fun ImportPreview(j:Journal,plan:Library,store:Store) {
    val busy=store.saving
    val c=plan.catalog
    val old=j.manual.find { it.dataset==c?.dataset }
    val duplicate=c!=null && (store.official(c) || old?.digest==c.digest)
    var takeCatalog by remember(plan) { mutableStateOf(c!=null && old==null) }
    var replacePublic by remember(plan) { mutableStateOf(false) }
    var takePrivate by remember(plan) { mutableStateOf(plan.items.isNotEmpty()) }
    var confirm by remember(plan) { mutableStateOf(false) }
    var replace by remember(plan) { mutableStateOf(emptySet<String>()) }
    val conflicts=remember(j) { j.inbox.associateBy { it.item.inboxKey } }
    val counts by produceState<PreviewCounts?>(null,j,plan) {
        value=withContext(Dispatchers.Default) {
            var error:String?=null
            val restored=try { j.accept(plan,true) } catch(e:LibraryProblem) { error=e.reason; j }
            PreviewCounts(j.accept(plan,false).inbox.size-j.inbox.size,restored.memories.size-j.memories.size,
                plan.items.sumOf { it.assets.size },plan.items.count { !plan.mine(it) },error)
        }
    }
    val usePublic=takeCatalog && !duplicate && c!=null
    val ready=!busy && (!usePublic || old==null || replacePublic)
    fun apply(restore:Boolean) {
        val includeMemories=takePrivate && (restore || (counts?.receive ?: 0)>0 || replace.isNotEmpty())
        store.applyPreview(restore,if(restore) emptySet() else replace,usePublic,includeMemories,replacePublic)
    }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        if(c!=null) item { Panel {
            Heading("演出档案 · ${c.shows.size} 场")
            Caption("${c.dataset} · "+c.shows.map { it.artist }.distinct().take(4).joinToString("、").ifEmpty { "公共资料" })
            if(duplicate) Caption("已有相同资料，无需重复导入。") else {
                Caption("单独保存在本机，不会覆盖官方资料和已保存的个人回忆。")
                Option("导入手动档案",takeCatalog,!busy) { takeCatalog=it; replacePublic=false }
                if(old!=null && takeCatalog) {
                    val changes=remember(c,old) {
                        val prior=old.shows.associateBy { it.id }; val incoming=c.shows.associateBy { it.id }
                        "新增 ${(incoming.keys-prior.keys).size} 场 · 更新 ${incoming.count { (id,s) -> id in prior && prior[id]!=s }} 场 · 移除 ${(prior.keys-incoming.keys).size} 场"
                    }
                    Caption(changes); Option("确认替换同名手动档案",replacePublic,!busy) { replacePublic=it }
                }
                c.shows.take(3).forEach { Caption("${it.date}  ${it.title}") }
            }
        } }
        if(plan.items.isNotEmpty()) item { Panel {
            Heading("回忆 · ${plan.items.size} 条")
            if(c!=null) Option("导入回忆",takePrivate,!busy) { takePrivate=it }
            counts?.let { n ->
                Caption("${n.assets} 项素材 · 含 ${plan.items.count { it.note.isNotEmpty() }} 条备忘。默认只收件，不计入足迹。已有回忆和最近删除不会被覆盖。")
                if(takePrivate && n.restoreError!=null) Text(n.restoreError,color=colors.error)
                if(takePrivate && n.restoreError==null && n.receive+n.restore+replace.size==0) Caption("暂无可新增的回忆。不同版本的收件可在下方逐条选择更新。")
            } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        } }
        item {
            val count=if(takePrivate) (counts?.receive ?: 0)+replace.size else 0
            Button({ apply(false) },Modifier.fillMaxWidth(),enabled=ready && (usePublic || count>0) && (!takePrivate || counts!=null)) {
                Text(when { usePublic && count>0 -> "导入档案并收件 $count 条"; usePublic -> "确认导入演出档案"; else -> "收进收件箱 · $count 条" })
            }
            val n=counts
            if(takePrivate && n!=null && n.restore>0) {
                OutlinedButton({ confirm=true },Modifier.fillMaxWidth(),enabled=ready) { Text((if(usePublic) "导入档案并" else "")+"恢复我的备份 · ${n.restore} 条") }
                if(n.others>0) Caption("另有 ${n.others} 条非本人完整回忆，只作为收件处理。")
            }
        }
        if(takePrivate) items(plan.items,key={ it.id }) { m ->
            LetterCard(m)
            val prior=conflicts[m.inboxKey]
            if(prior?.canUpdate(m,plan.author(m))==true) FilterChip(m.id in replace,{
                replace=if(m.id in replace) replace-m.id else replace+m.id
            },{ Text("仅收件时替换已有版本") },enabled=!busy)
        }
    }
    if(confirm) AlertDialog(onDismissRequest={ confirm=false },title={ Text("确认是你自己的备份？") },
        text={ Text("无法验证文件作者。仅恢复导出者的完整回忆，并按原标记更新足迹。相同且未关联的本人收件会转为个人回忆，其他作者的内容仍为收件。") },
        dismissButton={ TextButton({ confirm=false }) { Text("取消") } },
        confirmButton={ TextButton({ confirm=false; apply(true) },enabled=ready) { Text("确认恢复") } })
}

private data class Adoption(val letter:Letter,val fragment:String="",val asset:String="") {
    val label get()=when { fragment!="" -> "复制片段"; asset!="" -> "复制素材"; else -> "关联回忆" }
}
@Composable internal fun LetterCard(m:Memory,showMedia:Boolean=true,actions:@Composable ()->Unit={}) {
    Panel {
        Heading(m.title)
        Caption(listOf(m.date,m.city,m.venue,m.stamp).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "日期待定" })
        if(m.note.isNotEmpty()) { Dash(); Text(m.note) }
        ReceivedDetails(m,showMedia); actions()
    }
}

@Composable private fun Inbox(j:Journal,store:Store) {
    var remove by remember { mutableStateOf<Letter?>(null) }
    var action by remember { mutableStateOf<Adoption?>(null) }
    val targets=remember(j) { j.active.associateBy { it.id } }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Caption(if(j.inbox.isEmpty()) "还没有收到的回忆。" else "观演标记来自对方。关联或复制不会改变你的足迹。") }
        items(j.inbox,key={ it.item.inboxKey }) { l -> LetterCard(l.item,showMedia=false) {
            Dash()
            targets[l.target]?.let { Caption("已关联 · ${it.title}") }
            if(l.target.isNotEmpty() && l.target !in targets) Caption("关联的回忆在最近删除中")
            OutlinedButton({ action=Adoption(l) },enabled=!store.saving) { Text(if(l.target.isEmpty()) "关联到我的回忆" else "更改关联") }
            for(f in l.item.fragments) TextButton({ action=Adoption(l,fragment=f.uid) },enabled=!store.saving) {
                Text("复制片段 · "+f.value("title").ifBlank { f.value("text").take(30).ifBlank { "照片或视频" } },maxLines=2)
            }
            if(l.item.assets.isNotEmpty()) LazyRow(horizontalArrangement=spacing) { items(l.item.assets,key={ it.uid }) { a ->
                Column { Thumbnail(a); TextButton({ action=Adoption(l,asset=a.uid) },enabled=!store.saving) { Text("复制这项") } }
            } }
            TextButton({ remove=l },enabled=!store.saving) { Text("移除收件",color=colors.error) }
        } }
    }
    action?.let { a ->
        var query by remember { mutableStateOf("") }
        val options=remember(targets,a,query) { targets.values.filter { "${it.title} ${it.date} ${it.venue} ${it.city}".contains(query.trim(),true) }.sortedByDescending { it.id==a.letter.target } }
        fun choose(m:Memory) { store.change(j.adopt(a.letter,m,a.fragment,a.asset)) { action=null; store.notice="已${a.label} · ${m.title}" } }
        AlertDialog(onDismissRequest={ action=null },title={ Text(a.label) },text={ Column {
            Caption("选择后将关联到该回忆。复制保留来源，不复制对方的备忘和观演标记。单项素材会放入待整理。")
            Search(query,"搜索我的回忆") { query=it }
            LazyColumn(Modifier.heightIn(max=340.dp)) {
                item { TextButton({ choose(a.letter.newTarget()) },enabled=!store.saving) { Text("＋ 新建「${a.letter.item.title}」") } }
                items(options,key={ it.id }) { m -> Column(Modifier.fillMaxWidth().clickable(enabled=!store.saving) { choose(m) }.padding(vertical=10.dp)) {
                    Text(m.title); Caption((if(m.id==a.letter.target) "当前关联 · " else "")+m.date+" "+m.city)
                } }
            }
        } },confirmButton={ TextButton({ action=null }) { Text("取消") } })
    }
    remove?.let { l -> AlertDialog(onDismissRequest={ remove=null },title={ Text("移除这条收件？") },
        text={ Text("仅移除本机收件，不进入最近删除。原文件和已复制到个人回忆的内容不会改变。") },
        dismissButton={ TextButton({ remove=null }) { Text("取消") } },
        confirmButton={ TextButton({ store.change(j.copy(inbox=j.inbox-l)) { remove=null } },enabled=!store.saving) { Text("移除") } }) }
}

@Composable private fun ExportSelection(j:Journal,store:Store,selectAll:Boolean) {
    val all=remember(j) { j.active }
    var query by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("NextTime-${LocalDate.now()}") }
    var notes by rememberSaveable { mutableStateOf(true) }
    var media by rememberSaveable { mutableStateOf(true) }
    var received by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf<List<String>>(if(selectAll) all.map { it.id } else emptyList()) }
    val ids=remember(selection) { selection.toSet() }
    val selected=remember(all,ids) { all.filter { it.id in ids } }
    val letters=remember(j,selected,received) { if(received) j.selectedLetters(selected,selected.size==all.size) else emptyList() }
    val results=remember(all,query) { all.filter { "${it.title} ${it.city} ${it.venue} ${it.date}".contains(query.trim(),true) } }
    val enabled=!store.saving && store.outgoing==null
    val filename=name.trim().removeSuffix(".nexttime").trim(' ','.')
    Column(Modifier.padding(horizontal=19.dp).imePadding()) {
        LazyColumn(Modifier.weight(1f),verticalArrangement=spacing) {
            item { Column {
                OutlinedTextField(name,{ name=it.filterNot { c -> c.isISOControl() || c in "/\\:*?\"<>|" }.take(64) },Modifier.fillMaxWidth(),singleLine=true,label={ Text("文件名") },suffix={ Text(".nexttime") })
                Option("包含照片和视频",media,enabled) { media=it }
                Option("包含私人备忘",notes,enabled) { notes=it }
                if(j.inbox.isNotEmpty()) {
                    Option("包含收到的回忆",received,enabled) { received=it }
                    if(received) Caption("全选时包含未关联的收件；部分选择只包含关联到所选场次的收件。仅演出分享不含作者回忆。")
                }
                Caption("文件未加密，包含观演标记。搜索不会清除已选项。")
                Search(query,"搜索演出、地点或年份") { query=it }
                Row {
                    TextButton({ selection=ArrayList(ids+results.map { it.id }) },enabled=enabled) { Text("全选当前结果") }
                    TextButton({ selection=emptyList() },enabled=enabled) { Text("全部取消") }
                }
            } }
            items(results,key={ it.id }) { m ->
                val checked=m.id in ids
                Row(Modifier.fillMaxWidth().clickable(enabled=enabled) {
                    selection=ArrayList(if(checked) ids-m.id else ids+m.id)
                }.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked,null,Modifier.padding(end=12.dp)); Column { Heading(m.title); Caption(m.date.ifEmpty { "日期待定" }) }
                }
            }
            if(results.isEmpty()) item { Caption("没有匹配的个人回忆") }
        }
        Button({ store.prepare(selected,notes,media=media,letters=letters,filename="$filename.nexttime") },Modifier.fillMaxWidth().padding(vertical=14.dp),enabled=enabled && filename.isNotEmpty() && selected.size+letters.size>0) {
            Text("导出 ${selected.size} 条回忆"+if(received) " · ${letters.size} 条收件" else "")
        }
    }
}
