package cc.solar42.nexttime

import android.app.Application
import android.util.AtomicFile
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File

internal class CatalogStore(private val app:Application,private val scope:CoroutineScope) {
    private val prefs=app.getSharedPreferences("catalog",0)
    private val folder=File(app.noBackupFilesDir,"catalog")
    private var current by mutableStateOf<Mirror?>(null)
    val version get()=current?.version
    val digest get()=current?.hash
    var checkedAt by mutableLongStateOf(prefs.getLong("last",0)); private set
    var previous by mutableIntStateOf(prefs.getInt("previous",0)); private set
    private var lastAttempt=0L
    var seed by mutableStateOf(emptyList<Show>()); private set
    var shows by mutableStateOf(emptyList<Show>()); private set
    var status by mutableStateOf("正在读取演出档案…"); private set
    var busy by mutableStateOf(true); private set
    var automatic by mutableStateOf(BuildConfig.ONLINE && prefs.getBoolean("auto",false)); private set
    val canRevert get()=previous>0
    private fun cached(v:Int)=AtomicFile(File(folder,"r$v"))
    private fun load(v:Int):Mirror {
        if(v!=8) return Mirror.decode(cached(v).readFully()).also { require(it.version==v) }
        return refresh(null) { path ->
            val name=when { path=="latest.json" -> "channel"; path.endsWith("manifest.json") -> "manifest"; else -> "snapshot" }
            app.assets.open("fddm-seed-$name.bin").use { it.readBytes() }.also {
                if(name=="channel") require(it.sha256()=="528d7c76aea2689c97a56ac96ff71c5711d2a2a82ec9fac551a579ec0508b4e1")
            }
        }.also { require(it.version==8) }
    }
    private fun label()=current?.let { "房东的猫 · r${it.version} · ${shows.size} 场" } ?: "此版本未内置演出档案"
    init {
        scope.launch {
            try {
                val base=withContext(Dispatchers.IO) { if("fddm-seed-channel.bin" in app.assets.list("").orEmpty()) load(8) else null }
                current=base; seed=withContext(Dispatchers.Default) { base?.shows().orEmpty() }; shows=seed
                val version=prefs.getInt("active",8)
                if(version!=8) {
                    val cached=withContext(Dispatchers.IO) { load(version).let { it to it.shows() } }
                    current=cached.first; shows=cached.second
                }
                status=label()
            } catch(_:Exception) { status="${label()} · 档案校验失败，个人回忆仍可使用。" }
            finally { busy=false }
            checkUpdate(false)
        }
    }
    fun auto(enabled:Boolean) {
        automatic=enabled; prefs.edit().putBoolean("auto",enabled).apply()
        if(enabled) checkUpdate(false)
    }
    fun checkUpdate(manual:Boolean,revert:Boolean=false) {
        if(!BuildConfig.ONLINE || busy) return
        val now=System.currentTimeMillis()
        if(!manual && (!automatic || now-prefs.getLong("last",0) in 0L until 86400000L || now-lastAttempt in 0L until 900000L)) return
        lastAttempt=now; busy=true; val old=current
        scope.launch {
            try {
                val (next,list)=withContext(Dispatchers.IO) {
                    val next=if(revert) load(prefs.getInt("previous",8)) else refresh(old,::downloadCatalog)
                    val list=if(next===old) shows else next.shows()
                    require(list.isNotEmpty())
                    if(!revert && next!==old) {
                        val dest=cached(next.version); val data=next.bytes(); val out=dest.startWrite()
                        try { out.write(data); dest.finishWrite(out) } catch(e:Exception) { dest.failWrite(out); throw e }
                        require(dest.readFully().contentEquals(data))
                    }
                    val edit=prefs.edit().putInt("active",next.version)
                    if(revert) edit.remove("previous").putBoolean("auto",false).remove("last")
                    else {
                        edit.putLong("last",now)
                        if(old!=null && next!==old) edit.putInt("previous",old.version)
                    }
                    check(edit.commit()); next to list
                }
                if(revert) automatic=false
                previous=prefs.getInt("previous",0); checkedAt=prefs.getLong("last",0)
                current=next; shows=list
                status=label()+when { revert -> " · 已回退"; old===next -> " · 未发现新版"; else -> " · 已更新" }
                withContext(Dispatchers.IO) {
                    val keep=setOf("r${next.version}","r${prefs.getInt("previous",8)}")
                    folder.listFiles().orEmpty().filter { it.name !in keep }.forEach { it.delete() }
                }
            } catch(_:Exception) { status="${label()} · 检查失败，已保留当前档案" }
            finally { busy=false }
        }
    }
}
