package cc.solar42.nexttime

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

private const val catalogSource="https://github.com/solar-42/fddm"

@Composable internal fun SectionTitle(title:String) {
    Box(Modifier.padding(start=15.dp,bottom=6.dp).semantics { heading() }) { Caption(title) }
}
@Composable internal fun SettingsAction(title:String,enabled:Boolean=true,navigate:Boolean=false,action:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClick=action)
        .heightIn(min=48.dp).padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),color=when { !enabled -> colors.onSurfaceVariant; navigate -> colors.onSurface; else -> colors.primary })
        if(navigate) Chevron()
    }
}
@Composable internal fun SettingsSwitch(title:String,on:Boolean,enabled:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value=on,enabled=enabled,role=Role.Switch,onValueChange=change).heightIn(min=52.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(title,Modifier.weight(1f)); Switch(on,null,enabled=enabled)
    }
}
@Composable private fun Detail(label:String,value:String) {
    if(LocalDensity.current.fontScale>1.3f) {
        Column(Modifier.padding(horizontal=16.dp,vertical=10.dp)) { Text(label); Caption(value) }
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=16.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(label,Modifier.weight(1f)); Text(value,color=colors.onSurfaceVariant)
    }
}
@Composable private fun openLink(url:String):()->Unit {
    val context=LocalContext.current; val store=LocalStore.current
    return {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,url.toUri())) }.onFailure { store.notice="找不到能打开链接的应用。" }
    }
}
@Composable private fun Link(label:String,url:String) {
    SettingsAction("$label ↗",action=openLink(url))
}
@Composable private fun Note(title:String,body:String,actions:@Composable ColumnScope.()->Unit={}) {
    SectionTitle(title)
    SettingsGroup {
        Text(body,Modifier.padding(16.dp))
        actions()
    }
}

@Composable internal fun CatalogSettings(store:Store) {
    val c=store.catalog
    var rollback by remember { mutableStateOf(false) }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item {
            SettingsGroup {
                Detail("本机版本",c.version?.let { "fddm · r$it" } ?: "未安装")
                if(c.checkedAt>0L) {
                    Rule(16); Detail("上次检查",DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(c.checkedAt)))
                }
                if(BuildConfig.ONLINE) {
                    Rule(16); SettingsSwitch("自动更新",c.automatic,!c.busy,c::auto)
                    Rule(16); SettingsAction("检查更新",!c.busy) { c.checkUpdate(true) }
                }
                if(c.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Box(Modifier.padding(start=16.dp,end=16.dp,bottom=14.dp)) { Caption(c.status) }
            }
            SettingsFootnote(if(BuildConfig.ONLINE) "开启后，打开应用时会检查更新，成功后 24 小时内不再自动检查。只请求公开资料，不上传日记。离线时仍可使用本机资料。" else "此版本仅可使用本机资料，不联网检查更新。")
        }
        if(BuildConfig.ONLINE && c.canRevert) item {
            SettingsGroup { SettingsAction("恢复到 r${c.previous}",!c.busy) { rollback=true } }
            SettingsFootnote("只恢复公共演出资料，保留回忆与收藏。恢复后会关闭自动更新。")
        }
        item {
            Note("资料来源","演出资料整理自《房东的猫演出现场记录等资料全集》。感谢主要维护者蛋黄猫、Ray，以及共同整理、核对和分享资料的歌迷。") {
                Rule(16); Link("solar-42 / fddm · 资料与致谢","$catalogSource#特别致谢")
            }
            if(BuildConfig.ONLINE) SettingsFootnote("fddm.pyln.fun 提供公共资料，NextTime 在本机整理展示。")
        }
        item {
            Note("使用许可","CC BY 4.0 仅适用于 fddm 贡献者有权授权的原创整理成果。原表、视频等第三方内容仍按各自的许可使用。") {
                Rule(16); Link("fddm 数据使用说明","$catalogSource/blob/main/DATA_POLICY.md")
                Rule(16); Link("知识共享署名 4.0 国际","https://creativecommons.org/licenses/by/4.0/")
            }
        }
    }
    if(rollback) AlertDialog(onDismissRequest={ rollback=false },title={ Text("恢复到 r${c.previous}？") },
        text={ Text("将替换当前公共演出资料并关闭自动更新。你的回忆与收藏不受影响。") },
        dismissButton={ TextButton({ rollback=false }) { Text("取消") } },
        confirmButton={ TextButton({ rollback=false; c.checkUpdate(true,true) },enabled=!c.busy && c.canRevert) { Text("确认恢复") } })
}

@Composable internal fun CatalogGuide() {
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Note("1. 准备公开资料","在表格里每场演出写一行，记录歌手、场次、日期、城市、场馆和来源链接。同一天的不同场次分开写。移除个人备忘、票据和私人照片。") }
        item {
            SectionTitle("2. 制作 .nexttime 档案")
            SettingsGroup {
                SelectionContainer { Text("请阅读 $catalogSource 的文件规范和打包工具，从表格中提取演出信息。保留同日不同场次，不猜测缺失信息。生成只含公开演出资料的 .nexttime 文件，用仓库工具校验，并列出需要核对的内容。",Modifier.padding(16.dp)) }
                Rule(16); Link("查看 fddm 文件规范和示例",catalogSource)
            }
            SettingsFootnote("长按复制上面的要求，可交给 AI 助手处理公开表格。")
        }
        item { Note("3. 核对与使用","在设置中选择「导入 .nexttime 文件」，核对歌手、场次和资料集后导入。手动档案与官方资料独立；更新同名档案需再次确认，不会修改已保存的回忆。") }
    }
}

@Composable internal fun Help(open:(String)->Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(margins)) {
        SettingsGroup {
            SettingsAction("隐私政策",navigate=true) { open("隐私政策") }; Rule(16)
            SettingsAction("使用帮助",navigate=true) { open("使用帮助") }; Rule(16)
            SettingsAction("字体许可",navigate=true) { open("字体许可") }
        }
    }
}
@Composable internal fun Privacy() {
    val store=LocalStore.current
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Note("本机保存","日记、收件、照片和视频副本保存在本机，不会自动同步到云端。仅在你点按粘贴时读取剪贴板。重置或卸载会清除本机日记，请先导出需要保留的回忆。") }
        if(BuildConfig.ONLINE) {
            item { Note("应用更新","检查版本和下载 APK 会访问 nexttime.solar42.cc，不上传回忆或素材。自动检查默认关闭，开启后最多每天检查一次。仅在你主动下载并确认安装时才会请求系统安装授权。") }
            item { Note("演出资料","检查更新会访问 fddm.pyln.fun，不上传日记或素材。自动更新默认关闭，可在「演出资料更新」中调整。") }
            item { Note("场馆地图","同意后使用高德地图 SDK 展示场馆，传入场馆坐标，不传入日记文字或照片，也不申请手机定位权限。高德可能收集地图经纬度、IP 地址、网络、设备标识（如 OAID）、传感器、系统和应用版本等信息。本机记住你的选择，撤回后下次打开地图会重新询问。") {
                Rule(16); Detail("本机地图授权",if(store.mapAllowed) "已同意" else "未同意")
                if(store.mapAllowed) {
                    Rule(16); SettingsAction("撤回同意",enabled=!store.saving) { store.revokeMap() }
                }
                Rule(16); Link("高德开放平台隐私权政策","https://lbs.amap.com/pages/privacy/")
            } }
        }
        item { Note("导入、分享与外部链接","文件、链接和分享内容由你选定的应用处理。导出文件没有加密，原始媒体可能包含拍摄位置。隐藏昵称不会移除作者标识。请仅把文件交给信任的人。") }
    }
}
@Composable internal fun Support() {
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Note("开始记录","在「回忆」新建，或从「演出」选择一场。日期和场馆可以稍后再补。编辑片段时先导入素材，勾选并完成后再保存回忆。") }
        item { Note("整理照片和链接","打开「媒体库」右上角的「整理」，可选择照片、视频或粘贴 B 站分享文字。完整链接能唯一匹配时会关联演出，短链请到「待整理素材」中选场。关联不代表到场。") }
        item { Note("分享与收件","在已保存的回忆中分享单场。在设置中选择「导入 .nexttime 文件」，先预览再收件。收件不计入足迹，可关联到自己的回忆，或复制片段、照片和视频。默认不导出收件。") }
        item { Note("换机恢复","在「回忆」右上角的更多菜单中选择导出或导出全部，也可从「收到的回忆」进入「回忆互通」。核对备份后，在新设备导入并选择恢复自己的备份。可选是否包含备忘、照片视频和收件。其他作者的回忆仍为收件。不含独立素材库、最近删除、收藏或设置。") }
    }
}
@Composable internal fun FontLicense() {
    val context=LocalContext.current
    val paragraphs=remember { context.assets.open("NotoSerifSC-LICENSE.txt").bufferedReader().use { it.readText().split("\n\n") } }
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Heading("Noto Serif SC · SIL OFL 1.1") }
        items(paragraphs.size) { Caption(paragraphs[it]) }
    }
}
@Composable internal fun About(open:(String)->Unit) {
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item {
            SectionTitle("关于 NextTime")
            SettingsGroup {
                Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Image(painterResource(R.drawable.nexttime_art),null,Modifier.size(48.dp).clip(RoundedCornerShape(11.dp)))
                    Column { Heading("NextTime"); Caption("个人观演日记") }
                }
                Rule(16); Detail("版本","${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                if(BuildConfig.ONLINE) {
                    val release=LocalStore.current.updates.available
                    Rule(16); SettingsAction(release?.let { "应用更新 · 发现 ${it.name}" } ?: "应用更新",navigate=true) { open("应用更新") }
                }
                Rule(16); SettingsAction("本次更新",navigate=true) { open("本次更新") }
            }
        }
        item {
            SectionTitle("开发者")
            SettingsGroup {
                Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=openLink("https://space.bilibili.com/3493139880872318")).padding(16.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Image(painterResource(R.drawable.solar42_avatar),null,Modifier.size(48.dp).clip(CircleShape),contentScale=ContentScale.Crop)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Heading("来自 B 站的 Solar42")
                        Caption("访问哔哩哔哩个人空间")
                    }
                    Text("↗",color=colors.primary)
                }
            }
        }
        item { SettingsFootnote("回忆保存在本机，卸载会清除回忆，请妥善保存原始媒体和导出文件。") }
    }
}
@Composable internal fun ReleaseNotes() {
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item { Note("${BuildConfig.VERSION_NAME} · 演出与足迹","同一场官方与手动导入的演出只显示一次，收藏和足迹不重复计数。可在详情查看原资料和两份回忆。") }
        if(BuildConfig.ONLINE) item { Note("应用更新","在「关于 NextTime → 应用更新」检查官网新版本。正式版可下载安装包，经校验后由系统确认安装。") }
        item { Note("个人观演日记","在回忆中整理片段、照片、视频和链接，在足迹中回看线下与线上演出。移除的回忆和片段可在最近删除中保留 30 天。") }
        item { Note("回忆互通","导出一场或多场回忆，在另一台设备恢复自己的备份，也可以把朋友发来的回忆存为收件。导出文件未加密，请妥善保管。") }
        item { Note("B 站分享","接收系统分享或粘贴链接时可以核对、补填视频标题。只在本机整理，不自动访问视频页面。") }
        if (mapAvailable) item { Note("场馆地图","首次同意后，足迹和演出共用本机选择。可在「隐私与帮助 → 隐私政策」里撤回。") }
        item { Note("演出档案","按歌手、年份和城市筛选场次。也可以从设置导入其他歌手的 .nexttime 档案。") }
    }
}

@Composable internal fun AppUpdateSettings(u:AppUpdateStore) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var permission by remember { mutableStateOf(false) }
    val release=u.available
    LazyColumn(contentPadding=margins,verticalArrangement=spacing) {
        item {
            SettingsGroup {
                Detail("当前版本","${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                if(u.checked>0) {
                    Rule(16); Detail("上次检查",DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(u.checked)))
                }
                Rule(16); SettingsSwitch("自动检查新版本",u.automatic,!u.busy,u::auto)
                Rule(16); SettingsAction("检查应用更新",!u.busy,action={ u.checkUpdate(true) })
            }
            SettingsFootnote("开启后，打开应用时每天最多向 nexttime.solar42.cc 自动检查一次，不会自动下载安装包。演出资料请在「演出资料更新」中更新。")
        }
        if(u.status.isNotEmpty()) item { Caption(u.status) }
        if(release!=null) item {
            val size="%.1f".format(release.size/1048576.0)
            Note("新版本 ${release.name} · $size MB",release.notes) {
                Rule(16)
                when {
                    !u.installable -> Text("测试版不能覆盖安装官网正式版。",Modifier.padding(16.dp))
                    u.progress>=0 -> {
                        LinearProgressIndicator(progress={ u.progress/100f },modifier=Modifier.fillMaxWidth())
                        SettingsAction("取消下载 · ${u.progress}%",action=u::cancel)
                    }
                    u.ready -> SettingsAction("安装更新",!u.busy) {
                        if(!u.allowed()) permission=true else scope.launch { u.install(context) }
                    }
                    else -> SettingsAction("下载安装包",!u.busy,action=u::download)
                }
            }
            if(u.installable) SettingsFootnote("建议使用 Wi-Fi。下载后会核对文件、包名、版本和签名，再由系统确认覆盖安装。无需卸载原应用。")
        }
        item { SettingsGroup { Link("前往官网下载","https://nexttime.solar42.cc/versions/") } }
    }
    if(permission) AlertDialog(onDismissRequest={ permission=false },title={ Text("允许安装更新？") },
        text={ Text("请在系统设置中允许 NextTime 安装应用，返回后再点「安装更新」。完成后可随时撤销授权。") },
        confirmButton={ TextButton({ permission=false; u.permission(context) }) { Text("前往设置") } },
        dismissButton={ TextButton({ permission=false }) { Text("取消") } })
}
