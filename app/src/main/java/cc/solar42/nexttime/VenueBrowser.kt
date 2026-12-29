package cc.solar42.nexttime

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// The view is transient. The consent decision belongs to the installation.
class VenueBrowser {
    var showing by mutableStateOf(false)
        private set

    @Composable fun Button(pins: Pins, onBanner:Boolean=false) {
        if (!mapAvailable || pins.groups.isEmpty()) return
        var prompt by remember { mutableStateOf(false) }
        val store=LocalStore.current
        val open = { if (store.mapAllowed) showing=true else prompt=true }
        if(onBanner) BannerButton(Icons.Outlined.LocationOn,"地图") { open() }
        else OutlinedButton(open,contentPadding=PaddingValues(horizontal=14.dp)) {
            Icon(Icons.Outlined.LocationOn,null,Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("地图")
        }
        if (prompt) MapNotice(cancel={ prompt=false }, agree={ prompt=false; store.acceptMap { showing=true } })
    }

    @Composable fun Screen(title: String, pins: Pins, open: (String)->Unit) {
        if (!LocalStore.current.mapAllowed) { LaunchedEffect(Unit) { showing=false }; return }
        var selected by remember(pins) { mutableStateOf<VenueGroup?>(null) }
        val leave = { showing=false }
        BackHandler(onBack=leave)
        var satellite by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize()) {
            BackRow(title,leave) {
                TextButton({ satellite = !satellite }) { Text(if (satellite) "标准地图" else "卫星影像") }
                TextButton(leave) { Text("列表") }
            }
            Column(Modifier.padding(start=19.dp,end=19.dp,bottom=12.dp)) {
                val count = pins.groups.sumOf { it.events.size }
                Caption("${pins.venueCount} 个场馆 · $count 场演出" + if (pins.missing>0) " · 另有 ${pins.missing} 场仅在列表" else "")
            }
            VenueMap(pins.groups.map { it.marker },satellite) { index -> selected = pins.groups[index] }
        }
        selected?.let { group ->
            AlertDialog(onDismissRequest={ selected=null },title={ Heading(group.name) },text={
                LazyColumn(Modifier.heightIn(max=380.dp)) {
                    items(group.events,key={it.id}) { event ->
                        Column(Modifier.fillMaxWidth().clickable { selected=null; open(event.id) }.padding(vertical=13.dp)) {
                            Caption(event.date.ifBlank { "日期待定" })
                            if (group.venues.size > 1) Caption(event.venue)
                            Text(event.title,color=colors.onSurface)
                        }
                        HorizontalDivider()
                    }
                }
            },confirmButton={ TextButton({ selected=null }) { Text("回到地图") } })
        }
    }
}
