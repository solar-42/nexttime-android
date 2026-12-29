package cc.solar42.nexttime

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.net.toUri
import androidx.core.graphics.createBitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.CoordinateConverter
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.MarkerOptions
import kotlinx.coroutines.delay

val mapAvailable = true

internal fun revokeMapSdk(context: Context) = runCatching {
    MapsInitializer.updatePrivacyAgree(context,false)
}.isSuccess

@Composable fun MapNotice(cancel: ()->Unit, agree: ()->Unit) {
    val context = LocalContext.current
    var linkFailed by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest=cancel, title={ Text("使用高德地图？") }, text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("同意后，NextTime 将联网使用北京高德图强科技有限公司的高德地图 SDK，展示场馆位置。你也可以只看离线列表。")
            Text("我们向地图传入场馆坐标，不传入回忆文字或照片，也不申请手机定位权限。")
            Text("高德可能采集地图经纬度、IP 地址、网络与传感器信息、设备标识（如 OAID）、设备型号、系统和应用版本等信息。")
            Text("同意后本机不再重复询问，可在「设置 → 隐私与帮助 → 隐私政策」中撤回。")
            TextButton({
                val intent = Intent(Intent.ACTION_VIEW, "https://lbs.amap.com/pages/privacy/".toUri())
                linkFailed = runCatching { context.startActivity(intent) }.isFailure
            }) { Text("阅读《高德开放平台隐私权政策》") }
            if (linkFailed) Caption("请在浏览器打开 lbs.amap.com/pages/privacy/")
        }
    },confirmButton={ TextButton(agree) { Text("同意并打开地图") } },
        dismissButton={ TextButton(cancel) { Text("只看列表") } })
}

private fun VenuePoint.onMap(context: Context): LatLng {
    val raw = LatLng(latitude,longitude)
    if (system == "GCJ02") return raw
    check(system == "WGS84")
    return checkNotNull(CoordinateConverter(context).from(CoordinateConverter.CoordType.GPS).coord(raw).convert())
}

private fun pinIcon(context: Context, ink: Int, count: Int): Bitmap {
    val size = (context.resources.displayMetrics.density * (if (count > 1) 29 else 21)).toInt()
    val bitmap = createBitmap(size,size)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    fun dot(scale: Float, color: Int) {
        paint.color = color
        canvas.drawCircle(r,r,r*scale,paint)
    }
    dot(1f,0x38000000); dot(.87f,0xffffffff.toInt()); dot(.74f,ink)
    if (count == 1) dot(.26f,0xffffffff.toInt()) else {
        paint.color = 0xffffffff.toInt()
        paint.textSize = r * if (count >= 10) .68f else .86f
        paint.isFakeBoldText = true
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(count.toString(),r,r-(paint.ascent()+paint.descent())/2,paint)
    }
    return bitmap
}

private class MapSession(val view: TextureMapView, private val owner: LifecycleOwner) : DefaultLifecycleObserver {
    private var resumed = false
    private var closed = false
    override fun onResume(owner: LifecycleOwner) {
        if (!closed && !resumed) { view.onResume(); resumed=true }
    }
    override fun onPause(owner: LifecycleOwner) {
        if (resumed) { view.onPause(); resumed=false }
    }
    override fun onDestroy(owner: LifecycleOwner) = close()
    fun close() {
        if (closed) return
        closed=true
        owner.lifecycle.removeObserver(this)
        onPause(owner)
        view.onDestroy()
    }

    fun start(markers: List<VenueMarker>, ink: Int, select: (Int)->Unit, ready: ()->Unit) {
        view.onCreate(null)
        val map = checkNotNull(view.map)
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false
        val icons = markers.map { it.count }.distinct().associateWith { count ->
            BitmapDescriptorFactory.fromBitmap(pinIcon(view.context,ink,count))
        }
        val coords = markers.map { it.point.onMap(view.context) }
        coords.forEachIndexed { index, pos ->
            val icon = icons.getValue(markers[index].count)
            val marker = checkNotNull(map.addMarker(MarkerOptions().position(pos).icon(icon).anchor(.5f,.5f)))
            marker.setObject(index)
        }
        map.setOnMarkerClickListener { marker ->
            val index = marker.getObject() as? Int
            if (!closed && index != null) select(index)
            true
        }
        map.setOnMapLoadedListener {
            if (!closed) {
                val camera = if (coords.distinct().size == 1) CameraUpdateFactory.newLatLngZoom(coords.first(),15f)
                else {
                    val bounds = LatLngBounds.Builder().apply { coords.forEach { include(it) } }.build()
                    CameraUpdateFactory.newLatLngBounds(bounds,(36 * view.resources.displayMetrics.density).toInt())
                }
                map.moveCamera(camera)
                ready()
            }
        }
        owner.lifecycle.addObserver(this)
    }
}

@Composable fun VenueMap(markers: List<VenueMarker>, satellite: Boolean, select: (Int)->Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val ink = colors.primary.toArgb()
    val onSelect by rememberUpdatedState(select)
    var attempt by remember { mutableIntStateOf(0) }
    key(owner,markers,attempt) {
        var loaded by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var session by remember { mutableStateOf<MapSession?>(null) }
        if (!failed) DisposableEffect(Unit) {
            try {
                val cm = context.getSystemService(ConnectivityManager::class.java)
                check(cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
                MapsInitializer.updatePrivacyShow(context,true,true)
                MapsInitializer.updatePrivacyAgree(context,true)
                MapsInitializer.setProtocol(MapsInitializer.HTTPS)
                val view = TextureMapView(context)
                session = MapSession(view,owner)
                session?.start(markers,ink,{ onSelect(it) }) { loaded=true }
            } catch (_: Exception) { failed=true }
              catch (_: LinkageError) { failed=true }
            onDispose { session?.close() }
        }
        LaunchedEffect(loaded,failed) {
            if (!loaded && !failed) { delay(16000); failed=true }
        }
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            if (failed) {
                Column(Modifier.padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Heading("暂时无法加载地图")
                    Caption("请检查网络后重试，或返回列表查看演出。")
                    TextButton({ attempt++ }) { Text("重新加载") }
                }
            } else {
                session?.let { active ->
                    AndroidView(factory={ active.view },modifier=Modifier.fillMaxSize(),update={
                        val type = if (satellite) AMap.MAP_TYPE_SATELLITE else AMap.MAP_TYPE_NORMAL
                        if (it.map.mapType != type) it.map.mapType = type
                    })
                }
                if (!loaded) CircularProgressIndicator()
            }
        }
    }
}
