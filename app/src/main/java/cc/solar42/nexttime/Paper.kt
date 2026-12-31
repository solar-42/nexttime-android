package cc.solar42.nexttime

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val margins = PaddingValues(horizontal=19.dp,vertical=16.dp)
val spacing = Arrangement.spacedBy(14.dp)
internal val subtitles = listOf("由于时间与地域的关系，我们再见不会超过三十次", "倒数 计时，怎样相见才能更有意思", "祝大家都能见到相见的人", "NextTime  ·  我的观演日记")

@Composable fun Header(tab: Int, action: @Composable (Boolean) -> Unit = {}) {
    val j=LocalStore.current.journal
    val asset=remember(j,tab) { if(tab<3) j?.settings()?.optJSONObject("banner$tab") else null }
    if(asset!=null) { PageBanner(tab,asset,action); return }
    Column(Modifier.fillMaxWidth().padding(top=8.dp,bottom=6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(pages[tab],Modifier.weight(1f),fontFamily=titleFace,fontSize=36.sp,lineHeight=48.sp,letterSpacing=2.sp)
            action(false)
        }
        Text(subtitles[tab],color=colors.onSurfaceVariant,fontSize=13.sp,lineHeight=20.sp,modifier=Modifier.padding(top=6.dp))
    }
}

@Composable fun BackRow(name: String, back: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp), verticalAlignment=Alignment.CenterVertically) {
        IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,"返回") }
        Text(name,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp)
        action()
    }
}

@Composable fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape=RoundedCornerShape(19.dp),color=colors.surface,
        border=BorderStroke(1.dp,colors.outlineVariant)) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
}

@Composable fun Caption(value: String) = Text(value,color=colors.onSurfaceVariant,fontSize=13.sp,lineHeight=20.sp)
@Composable fun Heading(value: String) = Text(value,fontSize=17.sp,fontWeight=FontWeight.Bold)

@Composable fun Dash() {
    val ink = colors.primary.copy(alpha=.38f)
    Canvas(Modifier.fillMaxWidth().padding(vertical=6.dp).height(1.dp)) {
        drawLine(ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx())))
    }
}

@Composable fun Ticket(m: Memory, label: String, show: Show?=null, open: (() -> Unit)?=null) {
    Box(contentAlignment=Alignment.TopCenter) {
        Panel(Modifier.padding(top=9.dp).then(if (open!=null) Modifier.clickable(onClick=open) else Modifier)) {
            Text(label,color=colors.primary,letterSpacing=1.sp,fontSize=14.sp,fontWeight=FontWeight.Medium)
            Text(m.title,fontSize=22.sp,lineHeight=31.sp,fontWeight=FontWeight.Bold)
            val location = listOf(if (show?.online==true) "线上" else m.city,m.venue,show?.category.orEmpty()).filter { it.isNotBlank() }
            if (location.isNotEmpty()) Caption(location.joinToString(" · "))
            Dash()
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) { Caption("日期"); Text(m.date.replace('-','.').ifEmpty { "待定" },fontWeight=FontWeight.SemiBold,fontSize=15.sp) }
                if (show!=null) {
                    if (show.time.isNotEmpty()) Column { Caption("开演"); Text(show.time) }
                    Column { Caption("档案"); Text(if(show.version==0) "手动" else "r${show.version}") }
                } else if (m.stamp.isNotEmpty()) {
                    Text(m.stamp,Modifier.widthIn(max=155.dp).rotate(-3f).border(1.dp,colors.error,RoundedCornerShape(5.dp)).padding(horizontal=7.dp,vertical=4.dp),
                        color=colors.error,fontSize=12.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold)
                }
            }
        }
        Box(Modifier.rotateTape())
    }
}

@Composable fun Search(value: String, hint: String, change: (String) -> Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),singleLine=true,placeholder={ Text(hint) },
        leadingIcon={ Icon(Icons.Outlined.Search,null) },trailingIcon=if (value.isEmpty()) null else { { IconButton({ change("") }) { Icon(Icons.Outlined.Close,"清除搜索") } } },
        shape=RoundedCornerShape(17.dp),colors=OutlinedTextFieldDefaults.colors(unfocusedContainerColor=colors.surface,unfocusedBorderColor=colors.outlineVariant))
}

@Composable fun Picker(name: String, value: String, options: List<String>, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(value.isNotEmpty(),{ expanded=true },label={ Text(value.ifEmpty { name }) },trailingIcon={ Icon(Icons.Outlined.ArrowDropDown,null,Modifier.size(17.dp)) })
        DropdownMenu(expanded,{ expanded=false },Modifier.heightIn(max=360.dp)) {
            (listOf("")+options).forEach { option ->
                DropdownMenuItem({ Text(option.ifEmpty { "全部$name" }) },{ select(option); expanded=false })
            }
        }
    }
}

fun Modifier.rotateTape() = rotate(-3f).size(76.dp,17.dp).background(Color(0x96D9C58C),RoundedCornerShape(2.dp))
