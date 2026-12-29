package cc.solar42.nexttime

import android.app.DatePickerDialog
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable fun Editor(original: Memory, j: Journal, store: Store, back: ()->Unit, saved: ()->Unit) {
    var draft by remember(original.id) { mutableStateOf(store.draft ?: original) }
    SideEffect { if(store.editing!=null) store.draft=draft }
    var prompt by rememberSaveable { mutableStateOf("") }
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    if (showCalendar) {
        val context=LocalContext.current
        DisposableEffect(context) {
            val initial=calendarStart(draft.date.trim(),LocalDate.now())
            val dialog=DatePickerDialog(context,{ _,year,month,day ->
                draft=draft.copy(date=LocalDate.of(year,month+1,day).toString())
            },initial.year,initial.monthValue-1,initial.dayOfMonth)
            dialog.setOnDismissListener { showCalendar=false }
            dialog.show()
            onDispose { dialog.setOnDismissListener(null); dialog.dismiss() }
        }
    }
    val exists = j.active.any { it.id==draft.id }
    val valid = validDate(draft.date.trim())
    val leave: ()->Unit = { if (!store.saving) { if (draft!=original) prompt="discard" else back() } }
    BackHandler { leave() }
    Column {
        BackRow(if (exists) "我的回忆" else "新建回忆",leave) {
            TextButton({
                val m = draft.copy(title=draft.title.trim(),date=draft.date.trim(),city=draft.city.trim(),venue=draft.venue.trim())
                store.change(j.saveEdit(m),saved)
            },enabled=!store.saving && draft.title.isNotBlank() && valid) { Text("保存") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(margins),verticalArrangement=spacing) {
            OutlinedTextField(draft.title,{ draft=draft.copy(title=it.take(256)) },Modifier.fillMaxWidth(),label={ Text("演出名称") },singleLine=true)
            OutlinedTextField(draft.date,{ if (it.length<=10) draft=draft.copy(date=it) },Modifier.fillMaxWidth(),label={ Text("演出日期") },singleLine=true,
                trailingIcon={ TextButton({ showCalendar=true },enabled=!store.saving) { Text("日历") } },
                isError=!valid,supportingText={ Text(if (valid) "可留空，或填写 2026、2026-12、2026-12-31" else "请填写有效日期，如 2026-12-31") })
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(draft.city,{ draft=draft.copy(city=it.take(100)) },Modifier.weight(1f),label={ Text("城市") },singleLine=true)
                OutlinedTextField(draft.venue,{ draft=draft.copy(venue=it.take(256)) },Modifier.weight(1.6f),label={ Text("场馆") },singleLine=true)
            }
            val places = j.active.filter { it.id!=draft.id && (it.city+it.venue).isNotBlank() }.distinctBy { it.city to it.venue }
            if (places.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                places.take(10).forEach { m -> AssistChip({ draft=draft.copy(city=m.city,venue=m.venue) },{ Text("${m.city} ${m.venue}".trim()) }) }
            }
            Panel {
                Heading("观演标记")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FilterChip(draft.wish,{ draft=draft.copy(wish=!draft.wish) },{ Text("想去") })
                    FilterChip(draft.organized,{ draft=draft.copy(organized=!draft.organized) },{ Text("已整理") })
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FilterChip(draft.offline,{ draft=draft.copy(offline=!draft.offline) },{ Text("线下看过") })
                    FilterChip(draft.online,{ draft=draft.copy(online=!draft.online) },{ Text("线上看过") })
                }
            }
            OutlinedTextField(draft.note,{ if (it.length<=20000) draft=draft.copy(note=it) },Modifier.fillMaxWidth(),minLines=4,label={ Text("备忘") },supportingText={ if (draft.note.length>=19000) Text("${draft.note.length} / 20000") },placeholder={ Text("还记得那天的哪一幕？") })
            FragmentPanel(store,j,draft) { draft=it }
            val related=j.inbox.filter { it.target==draft.id }
            if(related.isNotEmpty()) {
                var show by remember { mutableStateOf(false) }
                TextButton({ show=!show }) { Text(if(show) "收起关联收件" else "查看关联收件 · ${related.size} 条") }
                if(show) related.forEach { LetterCard(it.item) }
            }
            if(exists) SharePanel(store,original,draft==original)
            if (exists) TextButton({ prompt="delete" },Modifier.fillMaxWidth()) { Text("删除回忆",color=colors.error) }
        }
    }
    if (prompt.isNotEmpty()) {
        val delete = prompt=="delete"
        AlertDialog(onDismissRequest={ prompt="" },title={ Text(if (delete) "删除这条回忆？" else "放弃未保存的修改？") },
            text={ Text(if (delete) "可在设置的「最近删除」中恢复，保留 30 天。" else "返回后不会保留本次修改。") },
            dismissButton={ TextButton({ prompt="" }) { Text("取消") } },confirmButton={ TextButton({
                prompt=""
                if (delete) store.change(j.save(original.copy(deletedAt=System.currentTimeMillis())),back) else back()
            }) { Text(if (delete) "删除" else "放弃",color=colors.error) } })
    }
}

private data class DeletedRow(val id:String,val time:Long,val label:String,val title:String,
                              val memory:Memory?=null,val entry:org.json.JSONObject?=null)
@Composable fun Trash(j: Journal,store: Store,back: ()->Unit) {
    val rows=remember(j) {
        val all=j.memories.filter { it.deletedAt>0L }.map { DeletedRow(it.id,it.deletedAt,"整场回忆",it.title,memory=it) }
        val parts=j.bin.map { row ->
            val kind=when(row.value("kind")) { "fragment" -> "回忆片段"; "shelf" -> "素材库"; "video" -> "视频链接"; else -> "回忆素材" }
            DeletedRow(row.uid,row.getLong("deletedAt"),kind,row.value("name"),entry=row)
        }
        (all+parts).sortedByDescending { it.time }
    }
    var remove by remember { mutableStateOf<DeletedRow?>(null) }
    Column {
        BackRow("最近删除",back)
        LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
            item { Caption(if(rows.isEmpty()) "没有最近删除的内容" else "保留 30 天。恢复片段或素材前，请先恢复所属回忆。") }
            items(rows,key={ it.id }) { row -> Panel {
                val days=(30-(System.currentTimeMillis()-row.time)/86400000L).coerceIn(0,30)
                Caption("${row.label} · 剩余约 $days 天")
                Heading(row.title)
                row.memory?.let { Caption(it.date.ifBlank { "日期待定" }); ClipSummary(it) }
                row.entry?.let { e ->
                    e.optJSONObject("fragment")?.let { f -> Text(f.value("title").ifBlank { f.value("text") }.take(120)) }
                    when(e.value("kind")) {
                        "shelf" -> Thumbnail(e.getJSONObject("row").asset)
                        "video" -> Caption(e.getJSONObject("row").value("url"))
                        else -> MediaStrip(e.rows("assets"))
                    }
                }
                Row(horizontalArrangement=spacing) {
                    OutlinedButton({
                        val next=row.memory?.let { j.save(it.copy(deletedAt=0L)) } ?: row.entry?.let { j.recoverOrNull(it) }
                        if(next==null) store.notice="请先恢复所属回忆，并检查是否已有相同内容。" else store.change(next)
                    },enabled=!store.saving) { Text("恢复") }
                    TextButton({ remove=row },enabled=!store.saving) { Text("永久删除",color=colors.error) }
                }
            } }
        }
    }
    remove?.let { row -> AlertDialog(onDismissRequest={ remove=null },title={ Text("永久删除${row.label}？") },
        text={ Text("「${row.title}」将无法恢复。"+(if(row.memory!=null) "所属的已删除片段和素材也会一起清除。" else "")+"不影响系统相册或其他回忆。") },
        dismissButton={ TextButton({ remove=null }) { Text("取消") } },confirmButton={ TextButton({
            store.change(if(row.memory!=null) j.eraseMemory(row.id) else j.erase(row.id)) { remove=null }
        },enabled=!store.saving) { Text("永久删除",color=colors.error) } }) }
}
