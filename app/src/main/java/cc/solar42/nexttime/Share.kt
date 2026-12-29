package cc.solar42.nexttime

import android.content.ClipData
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.time.LocalDate

@Composable fun Outgoing(store:Store) {
    val context=LocalContext.current
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"),store::writeDocument)
    val createImage=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png"),store::writeDocument)
    val out=store.outgoing ?: return
    val png=out.file.extension=="png"
    AlertDialog(onDismissRequest={ store.clearTransfer() },title={ Text(if(png) "演出图片" else "导出 .nexttime") },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(png) {
                val preview by produceState<android.graphics.Bitmap?>(null,out.file) {
                    value=withContext(Dispatchers.IO) { BitmapFactory.decodeFile(out.file.path,BitmapFactory.Options().apply { inSampleSize=2 }) }
                }
                preview?.let { Image(it.asImageBitmap(),"待分享的演出图片",Modifier.fillMaxWidth().aspectRatio(.8f)) }
            } else {
                Text("${sizeText(out.file.length())} · ${out.count} 项去重素材 · 未加密")
                Caption("原始照片和视频可能含位置和时间信息。请只交给信任的人。")
            }
            TextButton({
                try {
                    val uri=FileProvider.getUriForFile(context,"${context.packageName}.exports",out.file,out.displayName.ifBlank { out.file.name })
                    val send=Intent(Intent.ACTION_SEND).apply {
                        type=if(png) "image/png" else "application/octet-stream"; putExtra(Intent.EXTRA_STREAM,uri); clipData=ClipData.newRawUri("NextTime",uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send,"分享回忆")); store.clearTransfer(true)
                } catch(_:Exception) { store.notice="无法启动分享，请尝试保存到文件。" }
            }) { Text("通过系统分享") }
        }
    },dismissButton={ TextButton({ store.clearTransfer() }) { Text("取消") } },
        confirmButton={ TextButton({ try {
            if(png) createImage.launch("NextTime-${LocalDate.now()}.png") else create.launch(out.displayName.ifBlank { "NextTime-${LocalDate.now()}.nexttime" })
        } catch(_:Exception) { store.notice="无法打开系统文件选择器。" } }) { Text("保存到文件") } })
}
@Composable fun SharePanel(store:Store,m:Memory,saved:Boolean) {
    var open by remember { mutableStateOf(false) }; var selected by remember { mutableStateOf(emptySet<String>()) }
    OutlinedButton({ open=true },Modifier.fillMaxWidth(),enabled=saved && !store.saving) { Text(if(saved) "分享这一场" else "保存后可分享") }
    if(open) AlertDialog(onDismissRequest={ open=false },title={ Text("分享这一场") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Caption("图片只显示演出名称、日期和地点。")
            OutlinedButton({ open=false; store.prepareCard(m.card()) },Modifier.fillMaxWidth()) { Text("预览演出图片") }
            Dash(); Caption("仅演出文件保留演出资料和公共照片，不含你的片段、备忘和观演标记。")
            OutlinedButton({ open=false; store.prepare(listOf(m),false,"public_event") },Modifier.fillMaxWidth()) { Text("仅演出") }
            if(m.fragments.isNotEmpty()) {
                Dash(); Caption("选择片段 · 不含备忘和观演标记")
                for(f in m.fragments) Row(Modifier.clickable { selected=if(f.uid in selected) selected-f.uid else selected+f.uid },verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(f.uid in selected,null); Text(f.getString("title").ifBlank { f.getString("text").ifBlank { "照片或视频" } },Modifier.padding(10.dp),maxLines=2)
                }
                OutlinedButton({ open=false; store.prepare(listOf(m),false,"fragments",selected) },Modifier.fillMaxWidth(),enabled=selected.isNotEmpty()) { Text("仅分享选中片段") }
            }
            Dash(); Caption("完整回忆包含私人备忘、标记、链接和素材。")
            Button({ open=false; store.prepare(listOf(m),true,"full_event") },Modifier.fillMaxWidth()) { Text("分享完整回忆") }
        }
    },confirmButton={ TextButton({ open=false }) { Text("取消") } })
}
