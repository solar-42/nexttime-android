package cc.solar42.nexttime

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

@Composable internal fun Settings(store:Store,j:Journal,tools:(String)->Unit,exchange:(ExchangeEntry)->Unit,trash:()->Unit) {
    val profile={ tools("页面横幅与头像") }
    val identity=remember(j.desk) { j.settings() }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) { store.openDocument(uri); exchange(ExchangeEntry.Import) }
    }
    var resetting by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact=maxHeight<820.dp
        Column {
            Text("设置",Modifier.padding(start=20.dp,top=4.dp,bottom=if(compact) 5.dp else 10.dp).semantics { heading() },
                fontFamily=titleFace,fontSize=36.sp,lineHeight=48.sp,letterSpacing=2.sp)
            LazyColumn(contentPadding=PaddingValues(start=19.dp,end=19.dp,top=9.dp,bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(if(compact) 12.dp else 16.dp)) {
                item {
                    Box(contentAlignment=Alignment.TopCenter) {
                        SettingsGroup {
                            Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=profile).padding(horizontal=16.dp,vertical=if(compact) 14.dp else 16.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                Avatar(identity,52)
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                    Text(identity.displayName,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                    Caption("个人观演日记 · 本机保存")
                                }
                                Chevron()
                            }
                        }
                        Box(Modifier.offset(y=(-7).dp).rotateTape())
                    }
                }
                item {
                    SettingsGroup {
                        Setting("演出资料更新",R.drawable.ic_setting_sync,0xFF32B965,store.catalog.version?.let { "r$it" }.orEmpty()) { tools("演出资料更新") }
                        Rule()
                        Setting("导入 .nexttime 文件",R.drawable.ic_setting_import,0xFF1482F6,arrow=false,enabled=!store.saving) {
                            runCatching { open.launch(arrayOf("*/*")) }.onFailure { store.notice="无法启动文件选择器。" }
                        }
                        Rule()
                        Setting("制作歌手演出档案",R.drawable.ic_setting_pencil,0xFFF24B44) { tools("制作歌手演出档案") }
                    }
                    SettingsFootnote("公共演出资料来自 fddm，来源与许可见「演出资料更新」。回忆与素材保存在本机。")
                }
                item {
                    SettingsGroup {
                        Setting("媒体库",R.drawable.ic_media_library,0xFFFA941C) { tools("媒体库") }
                        Rule()
                        Setting("收到的回忆",R.drawable.ic_intake,0xFF25AFB6,j.inbox.size.takeIf { it>0 }?.toString().orEmpty()) { exchange(ExchangeEntry.Inbox) }
                        Rule()
                        val deleted=remember(j) { j.memories.count { it.deletedAt>0 }+j.bin.size }
                        Setting("最近删除",R.drawable.ic_setting_bin,0xFF909297,deleted.takeIf { it>0 }?.toString().orEmpty(),action=trash)
                    }
                }
                item {
                    SettingsGroup {
                        Appearance(store,j)
                        Rule()
                        Setting("主题色",R.drawable.ic_setting_palette,0xFF32B965,extra={
                            Row(Modifier.semantics { contentDescription=themes[j.theme] },horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                themes.indices.forEach { Box(Modifier.size(14.dp).background(swatch(it),CircleShape)) }
                            }
                        }) { tools("主题色") }
                        Rule()
                        Setting("页面横幅与头像",R.drawable.ic_setting_photos,0xFFED4075,action=profile)
                    }
                }
                item {
                    SettingsGroup {
                        Setting("隐私与帮助",R.drawable.ic_setting_help,0xFF909297) { tools("隐私与帮助") }
                        Rule()
                        Setting("关于 NextTime",R.drawable.ic_setting_info,0xFF605BDA,if(store.updates.available!=null) "有新版本" else BuildConfig.VERSION_NAME) { tools("关于 NextTime") }
                    }
                }
                item {
                    SettingsGroup {
                        TextButton({ resetting=true },Modifier.fillMaxWidth(),enabled=!store.saving && !store.catalog.busy,
                            colors=ButtonDefaults.textButtonColors(contentColor=colors.error)) { Text("重置应用",fontSize=16.sp) }
                    }
                    SettingsFootnote("仅清除本机日记和私有素材。此操作不可撤销，也不会放入“最近删除”。建议先导出需要保留的回忆。")
                }
            }
        }
    }
    if(resetting) ResetDialog(store) { resetting=false }
}

@Composable internal fun Avatar(x:JSONObject,size:Int) {
    val photo=x.optJSONObject("avatar")
    val modifier=Modifier.size(size.dp).clip(CircleShape)
    if(photo!=null) Picture(photo,modifier,limit=320)
    else Box(modifier.background(colors.primary.copy(alpha=.09f)),contentAlignment=Alignment.Center) {
        val textSize=with(LocalDensity.current) { (size*.55f).dp.toSp() }
        Text(x.avatarEmoji,fontSize=textSize,lineHeight=textSize,maxLines=1)
    }
}

@Composable internal fun SettingsGroup(content:@Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=colors.surface) { Column(content=content) }
}
@Composable internal fun SettingsFootnote(text:String) {
    Text(text,Modifier.padding(start=13.dp,end=13.dp,top=7.dp),fontSize=13.sp,lineHeight=18.sp,color=colors.onSurfaceVariant)
}
@Composable internal fun Rule(inset:Int=56) {
    HorizontalDivider(Modifier.padding(start=inset.dp),thickness=.5.dp,color=colors.onSurfaceVariant.copy(alpha=.22f))
}
@Composable internal fun Chevron(picker:Boolean=false) {
    Icon(painterResource(if(picker) R.drawable.ic_setting_choice else R.drawable.ic_setting_next),null,
        Modifier.size(17.dp),tint=colors.onSurfaceVariant.copy(alpha=.65f))
}
@Composable private fun Setting(title:String,icon:Int,tint:Long,value:String="",arrow:Boolean=true,picker:Boolean=false,
                                enabled:Boolean=true,extra:@Composable ()->Unit={},action:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClick=action).heightIn(min=48.dp)
        .padding(start=16.dp,end=13.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically) {
        val color=Color(tint)
        Box(Modifier.size(28.dp).background(Brush.verticalGradient(listOf(lerp(color,Color.White,.17f),color)),RoundedCornerShape(7.dp)),Alignment.Center) {
            Icon(painterResource(icon),null,Modifier.size(19.dp),tint=Color.White)
        }
        Spacer(Modifier.width(12.dp))
        if(value.isNotEmpty() && LocalDensity.current.fontScale>1.3f) {
            Column(Modifier.weight(1f)) { Text(title); Caption(value) }
        } else {
            Text(title,Modifier.weight(1f))
            if(value.isNotEmpty()) Text(value,color=colors.onSurfaceVariant,fontSize=15.sp)
        }
        extra()
        if(arrow) { Spacer(Modifier.width(5.dp)); Chevron(picker) }
    }
}

@Composable private fun Appearance(store:Store,j:Journal) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Setting("外观",R.drawable.ic_setting_appearance,0xFFA853D8,appearances[j.appearance],picker=true,enabled=!store.saving) { expanded=true }
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(expanded,{ expanded=false },containerColor=colors.surface) {
                appearances.forEachIndexed { i,name ->
                    DropdownMenuItem({ Text(name) },{
                        expanded=false
                        if(i!=j.appearance) store.change(j.copy(appearance=i))
                    },trailingIcon={ if(i==j.appearance) Icon(Icons.Default.Check,"已选择",tint=colors.primary) })
                }
            }
        }
    }
}

@Composable internal fun ThemePicker(store:Store,j:Journal) {
    val offset=if(colors.background.luminance()<.5f) 4 else 0
    Column(Modifier.verticalScroll(rememberScrollState()).padding(margins).selectableGroup()) {
        SettingsGroup {
            themes.forEachIndexed { i,name ->
                val accent=swatch(i)
                Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=7.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(palette[i][offset])).selectable(j.theme==i,enabled=!store.saving,role=Role.RadioButton) {
                        if(i!=j.theme) store.change(j.copy(theme=i))
                    }.padding(13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(28.dp).background(accent,CircleShape))
                    Text(name,Modifier.weight(1f))
                    if(j.theme==i) Icon(Icons.Default.Check,null,tint=accent)
                }
            }
        }
    }
}

@Composable private fun ResetDialog(store:Store,dismiss:()->Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest=dismiss,title={ Text("清空本机日记？") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("将永久移除回忆、收件、最近删除、私有素材、收藏与个人设置，并关闭自动更新。不会删除系统相册、外部导出文件和内置演出档案。手动导入的档案也会清除。")
            Text("此操作无法撤销。请确认已备份，再输入「清空本机日记」。")
            OutlinedTextField(text,{ text=it },singleLine=true,label={ Text("确认文字") })
        }
    },dismissButton={ TextButton(dismiss) { Text("取消") } },confirmButton={
        TextButton({ dismiss(); store.reset() },enabled=text=="清空本机日记" && !store.saving && !store.catalog.busy,
            colors=ButtonDefaults.textButtonColors(contentColor=colors.error)) { Text("永久清空") }
    })
}
