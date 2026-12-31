package cc.solar42.nexttime

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private fun <T> fetchUpdate(url:String,size:Int?=null,read:(InputStream)->T):T {
    val conn=URL(url).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects=false
        conn.connectTimeout=10000; conn.readTimeout=20000; conn.useCaches=false
        conn.setRequestProperty("Accept-Encoding","identity")
        check(conn.responseCode==200)
        val length=conn.contentLengthLong
        if(length>=0) require(if(size==null) length<=updateManifestLimit else length==size.toLong())
        return conn.inputStream.use(read)
    } finally { conn.disconnect() }
}

private fun PackageInfo.identity():ApkIdentity {
    val cert=requireNotNull(signingInfo?.apkContentsSigners?.singleOrNull())
    return ApkIdentity(packageName,longVersionCode,requireNotNull(versionName),cert.toByteArray().sha256())
}

internal class AppUpdateStore(private val app:Application,private val scope:CoroutineScope) {
    private val prefs=app.getSharedPreferences("app-update",0)
    private val folder=File(app.cacheDir,"updates")
    private fun apk(r:AppRelease)=File(folder,"verified/${r.sha256}.apk")
    private val current=BuildConfig.VERSION_CODE.toLong()
    val installable=BuildConfig.ONLINE && app.packageName==releasePackage && !BuildConfig.VERSION_NAME.contains('-')
    var automatic by mutableStateOf(BuildConfig.ONLINE && prefs.getBoolean("auto",false)); private set
    var checked by mutableLongStateOf(prefs.getLong("checked",0)); private set
    var available by mutableStateOf(runCatching {
        parseAppRelease(prefs.getString("latest",null).orEmpty().toByteArray()).takeIf { it.newerThan(current) }
    }.getOrNull()); private set
    var ready by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var progress by mutableIntStateOf(-1); private set
    var status by mutableStateOf(""); private set
    private var downloadJob:Job?=null

    init {
        // Keep the verified cache across a trip to system settings, not across upgrades.
        val keep=available?.let(::apk)
        busy=true
        scope.launch {
            try {
                ready=withContext(Dispatchers.IO) {
                    File(folder,"pending.apk").delete()
                    File(folder,"verified").listFiles()?.filterNot { it==keep }?.forEach { it.delete() }
                    keep?.isFile==true
                }
            } finally { busy=false }
            checkUpdate(false)
        }
    }
    fun auto(on:Boolean) {
        automatic=on && BuildConfig.ONLINE
        prefs.edit { putBoolean("auto",automatic) }
        if(automatic) checkUpdate(false)
    }
    fun checkUpdate(manual:Boolean) {
        if(!BuildConfig.ONLINE || busy) return
        val now=System.currentTimeMillis()
        if(!manual && !checkDue(automatic,prefs.getLong("attempt",0),now)) return
        prefs.edit { putLong("attempt",now) }
        busy=true; status="正在检查应用更新…"
        scope.launch {
            try {
                val raw=withContext(Dispatchers.IO) {
                    fetchUpdate("${updateSite}android-latest.json") { it.bounded(updateManifestLimit) }
                }
                val release=parseAppRelease(raw)
                val next=release.takeIf { it.newerThan(current) }
                val previous=available
                ready=withContext(Dispatchers.IO) {
                    if(previous!=null && previous.sha256!=next?.sha256) apk(previous).delete()
                    next!=null && apk(next).isFile
                }
                available=next; checked=System.currentTimeMillis()
                prefs.edit { putLong("checked",checked); putString("latest",raw.decodeToString()) }
                status=if(next==null) "暂无更高版本。" else ""
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { status="无法获取官网版本信息，请稍后重试。" }
            finally { busy=false }
        }
    }
    @Suppress("DEPRECATION")
    private fun verifyIdentity(r:AppRelease,file:File) {
        val pm=app.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val installed=pm.getPackageInfo(app.packageName,flags)
        val candidate=requireNotNull(pm.getPackageArchiveInfo(file.absolutePath,flags))
        r.requireUpgrade(installed.identity(),candidate.identity())
    }
    fun download() {
        val r=available ?: return
        if(!installable || busy) return
        busy=true; progress=0; status="正在下载…"
        downloadJob=scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val temp=File(folder,"pending.apk")
                    val final=apk(r)
                    try {
                        final.parentFile!!.mkdirs()
                        fetchUpdate(r.url,r.size) { input ->
                            temp.outputStream().use { out -> r.verifyBytes(input,out) { percent ->
                                ensureActive(); progress=percent
                            } }
                        }
                        ensureActive(); verifyIdentity(r,temp); ensureActive()
                        check(temp.renameTo(final))
                    } finally { temp.delete() }
                }
                ready=true; status="安装包已通过校验。"
            } catch(e:CancellationException) { status="已取消下载。"; throw e }
            catch(_:IllegalArgumentException) { status="安装包校验失败，已丢弃，请重新检查版本。" }
            catch(_:Exception) { status="下载失败，请检查网络和可用空间后重试。" }
            finally { progress=-1; busy=false; downloadJob=null }
        }
    }
    fun cancel() { downloadJob?.cancel() }
    fun allowed()=runCatching { app.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    fun permission(context:Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,"package:${app.packageName}".toUri()))
            status="授权后请再点「安装更新」。"
        } catch(_:Exception) { status="无法打开授权页面，请在系统设置中允许 NextTime 安装应用。" }
    }
    // Called in the screen's scope: leaving it cancels the hand-off to the installer.
    suspend fun install(context:Context) {
        val r=available ?: return
        if(!installable || busy || !ready || !allowed()) return
        busy=true; status="正在复核安装包…"
        val file=apk(r)
        try {
            withContext(Dispatchers.IO) {
                file.inputStream().use { input -> r.verifyBytes(input) { ensureActive() } }
                verifyIdentity(r,file)
            }
            try {
                val uri=FileProvider.getUriForFile(context,"${app.packageName}.exports",file)
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                status="请在系统安装界面确认更新。"
            } catch(_:Exception) { status="无法打开系统安装器，请检查系统设置或从官网下载。" }
        } catch(e:CancellationException) { status=""; throw e }
        catch(_:Exception) { ready=false; file.delete(); status="安装包已失效或校验失败，请重新下载。" }
        finally { busy=false }
    }
}
