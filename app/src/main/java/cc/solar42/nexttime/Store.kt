package cc.solar42.nexttime

import android.app.Application
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class ExportFile(val file:File,val count:Int,val displayName:String="")

class Store(app: Application) : AndroidViewModel(app) {
    private val file = AtomicFile(File(app.noBackupFilesDir, "journal-v1.json"))
    private val mapConsent = MapConsent(File(app.noBackupFilesDir, "map-consent"))
    var mapAllowed by mutableStateOf(false); private set
    var journal by mutableStateOf<Journal?>(null); private set
    internal val catalog=CatalogStore(app,viewModelScope)
    private val combined=derivedStateOf { (catalog.shows+journal?.manual.orEmpty().flatMap { it.shows }).sortedByDescending { it.date } }
    val shows get()=combined.value
    val catalogStatus get()=catalog.status + journal?.manual.orEmpty().takeIf { it.isNotEmpty() }?.let { " · 手动档案 ${it.sumOf { c -> c.shows.size }} 场" }.orEmpty()
    val vault=File(app.noBackupFilesDir,"media")
    val stage=File(app.cacheDir,"incoming")
    val share=File(app.cacheDir,"share")
    private val resolver=app.contentResolver
    var editing by mutableStateOf<Memory?>(null)
    var draft by mutableStateOf<Memory?>(null)
    var incoming by mutableStateOf<List<Any>>(emptyList())
    var progress by mutableStateOf("")
    var previewFolder by mutableStateOf<File?>(null)
    var exportScope by mutableStateOf("library_export")
    var saving by mutableStateOf(false); private set
    var readFailed by mutableStateOf(false); private set
    var writeFailed by mutableStateOf(false)

    private var legacy = false
    var preview by mutableStateOf<Library?>(null); private set
    var outgoing by mutableStateOf<ExportFile?>(null); private set
    var notice by mutableStateOf("")

    init {
        viewModelScope.launch {
            try {
                mapAllowed = mapAvailable && withContext(Dispatchers.IO) { mapConsent.granted() }
                journal = withContext(Dispatchers.IO) {
                    stage.deleteRecursively()
                    share.listFiles().orEmpty().filter { System.currentTimeMillis()-it.lastModified()>86400000 }.forEach { it.delete() }
                    val loaded=if (!file.baseFile.exists() && !File("${file.baseFile}.bak").exists()) Journal()
                    else {
                        val text = file.readFully().decodeToString(throwOnInvalidSequence=true)
                        val original = Journal.decode(text)
                        legacy = org.json.JSONObject(text).getInt("version") == 1
                        original.purge(System.currentTimeMillis()).also { if (it != original) persist(it) }
                    }
                    clean(loaded); loaded
                }
            } catch (e: Exception) { readFailed = true }
        }
    }

    private fun clean(next:Journal) {
        val keep=next.mediaHashes()
        vault.listFiles().orEmpty().filter { it.name !in keep && (it.name.matches(Regex("[a-f0-9]{64}")) || it.name.startsWith("take-")) }.forEach { it.delete() }
    }

    private fun persist(next: Journal) {
        val bytes = next.encode().encodeToByteArray()
        support(bytes.size<=16*1024*1024,"本机记录过多，请分批整理后再试。")
        check(Journal.decode(bytes.decodeToString(),next.manual) == next)
        require(next.mediaHashes().all { vault.blob(it).isFile })
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        check(file.readFully().contentEquals(bytes))
        legacy = false
    }

    fun change(next: Journal, done: () -> Unit = {}) {
        if (saving || journal == null) return
        saving = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { persist(next); clean(next) }
                journal = next
            } catch (e: Exception) {
                writeFailed = true
                return@launch
            } finally { saving = false }
            done()
        }
    }

    private fun <T> transfer(error:String, work:()->T, done:(T)->Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try { done(withContext(Dispatchers.IO) { work() }) }
            catch (e: CancellationException) { throw e }
            catch (e: LibraryProblem) { notice=e.reason }
            catch (_: Exception) { notice=error }
            finally { saving=false; progress="" }
        }
    }

    fun clearTransfer(keepShare:Boolean=false) {
        preview=null; val dir=previewFolder; previewFolder=null
        val f=outgoing?.file; outgoing=null
        viewModelScope.launch(Dispatchers.IO) { dir?.deleteRecursively(); if(!keepShare) f?.delete() }
    }
    fun prepare(items:List<Memory>,notes:Boolean,scope:String="library_export",chosen:Set<String> = emptySet(),
                media:Boolean=true,letters:List<Letter> = emptyList(),filename:String="") {
        val current=journal ?: return
        val seed=catalog.seed; exportScope=scope
        transfer("未能生成文件。请检查素材、存储空间与档案完整性。", {
            share.mkdirs(); val target=File(share,"NextTime-${newId()}.nexttime")
            if(legacy) persist(current)
            try {
                ExportFile(target,writePackage(current,items,seed,notes,scope,chosen,vault,target,media,letters),filename)
            } catch(e:Exception) { target.delete(); throw e }
        }) { outgoing=it }
    }
    internal fun prepareCard(card:EventCard) {
        val theme=journal?.theme ?: return
        transfer("无法生成图片，请检查可用空间。", {
            share.mkdirs(); val target=File(share,"NextTime-${newId()}.png")
            card.writePng(theme,target); ExportFile(target,0)
        }) { outgoing=it }
    }
    fun writeDocument(uri:Uri?) {
        val source=outgoing?.file; outgoing=null
        if(uri==null) { source?.delete(); return }
        if(source==null) { notice="导出中断，请重新选择。"; return }
        transfer("未能确认文件已完整写入，请勿使用未验证的文件。", {
            try {
                require(uri.scheme=="content")
                val hash=checkNotNull(resolver.openOutputStream(uri,"wt")).use { out -> source.inputStream().use { it.streamTo(out,source.length(),true) } }
                checkNotNull(resolver.openInputStream(uri)).use { check(it.streamTo(discard,source.length(),true)==hash && it.read()==-1) }
            } finally { source.delete() }
        }) { notice="已导出并回读校验通过。文件未加密，请妥善保管。" }
    }
    fun openDocument(uri:Uri?) {
        if(uri==null) return
        val dir=File(stage,newId())
        transfer("文件损坏、超出容量、格式不支持或读取授权失效。未导入任何回忆。", {
            require(uri.scheme=="content")
            try { checkNotNull(resolver.openInputStream(uri)).use { readPackage(it,dir) } }
            catch(e:Exception) { dir.deleteRecursively(); throw e }
        }) { previewFolder=dir; preview=it }
    }
    internal fun official(c:ManualCatalog)=c.dataset=="fddm" && c.digest==catalog.digest
    fun applyPreview(restore:Boolean,replace:Set<String>,usePublic:Boolean,usePrivate:Boolean,replacePublic:Boolean) {
        val plan=preview ?: return; val current=journal ?: return; val dir=previewFolder ?: return
        val archive=plan.catalog?.takeIf { usePublic && !official(it) }
        transfer("保存未确认，请检查文件与存储空间后再试。", {
            val base=if(archive!=null) current.install(archive,replacePublic) else current
            val next=if(usePrivate) base.accept(plan,restore,replace) else base
            if(next!=current) {
                next.checkImportBudget(); vault.mkdirs(); val keep=next.mediaHashes()
                for(src in dir.listFiles().orEmpty()) if(src.name in keep) {
                    val dest=vault.blob(src.name)
                    if(dest.isFile && dest.fingerprint()==src.name) continue
                    val tmp=File.createTempFile("take-",null,vault)
                    try {
                        src.copyTo(tmp,overwrite=true); require(tmp.fingerprint()==src.name); check(tmp.renameTo(dest))
                    } finally { tmp.delete() }
                }
                persist(next); clean(next)
            }
            val before=current.inbox.associateBy { it.item.inboxKey }
            val received=next.inbox.count { it.item.inboxKey !in before }
            val updated=next.inbox.count { it.item.inboxKey in before && it!=before[it.item.inboxKey] }
            val restored=next.memories.size-current.memories.size
            val summary=buildList {
                if(base!=current) add("已导入手动档案 ${archive!!.shows.size} 场")
                if(restored>0) add("恢复 $restored 条个人回忆")
                if(received>0) add("新增收件 $received 条")
                if(updated>0) add("更新收件 $updated 条")
                val skipped=plan.items.size-received-updated-restored
                if(usePrivate && skipped>0) add("跳过 $skipped 条")
            }.joinToString("，").ifEmpty { "没有需要导入的内容" }
            next to summary
        }) { (next,summary) -> journal=next; clearTransfer(); notice="$summary。" }
    }
    internal fun saveBanner(tab:Int,image:android.graphics.Bitmap,previous:JSONObject?,crop:BannerCrop,done:()->Unit) {
        val current=journal ?: return
        require(tab in 0..2)
        transfer("无法保存横幅，请检查存储空间后重试。", {
            val asset=previous ?: storeBanner(vault,image)
            val next=current.configure { put("banner$tab",crop.write(asset)) }
            persist(next); clean(next); next
        }) { journal=it; done() }
    }
    fun importFiles(uris:List<Uri>,profile:String?=null) {
        val current=journal ?: return
        if(uris.isEmpty() || saving) return
        if(uris.size>100) { notice="每批最多 100 项，请分批选择。"; return }
        val app=getApplication<Application>()
        transfer("导入中断，请检查空间并重新选择。", {
            val failed=mutableListOf<Int>(); val rows=mutableListOf<JSONObject>()
            val known=current.shelf.map { it.asset.hash }.toMutableSet()
            for((i,u) in uris.withIndex()) {
                progress="正在复制 ${i+1} / ${uris.size}"
                try {
                    val row=importAsset(app,u,vault,current.owner)
                    if(profile!=null) require(row.asset.getString("kind")=="photo")
                    if(profile!=null || known.add(row.asset.hash)) rows+=row
                } catch(_:Exception) { failed+=i+1 }
            }
            val next=current.configure {
                if(profile!=null) rows.firstOrNull()?.let { put(profile,it.asset) }
                else put("shelf",JSONArray(rows+current.shelf))
            }
            persist(next); clean(next)
            val problems=if(failed.isEmpty()) "" else "\n第 ${failed.joinToString()} 项未导入，请检查格式、权限或可用空间后重试。"
            next to (if(profile!=null && failed.isEmpty()) "" else "新增 ${rows.size} 项，重复 ${uris.size-rows.size-failed.size} 项。$problems")
        }) { journal=it.first; notice=it.second }
    }
    fun video(link:Video) {
        val current=journal ?: return
        val catalog=shows
        transfer("无法整理链接，请稍后重试。", {
            val pub=catalog.filter { s -> s.videos.any { it.url==link.url } }
            val personal=current.active.filter { m -> val x=m.details(); (x.list("links")+x.optJSONObject("fields")?.list("links").orEmpty()).any { parseVideo(it.getString("url"))?.url==link.url } }
            val id=matchVideo(link,pub.map { it.id },personal.map { it.eventId.ifEmpty { it.id } })
            val existing=current.active.filter { it.eventId.ifEmpty { it.id }==id }
            val target=existing.singleOrNull() ?: pub.singleOrNull()?.takeIf { id==it.id && current.memories.none { m -> m.eventId==id } }?.draft()
            val next=current.fileVideo(link,target)
            if(next!=current) persist(next)
            next to when { next==current -> "该链接已保存"; target==null && current.memories!=next.memories -> "已补全回忆中的视频标题"; target==null -> "已放入待整理，未展开链接"; else -> "已关联「${target.title}」，未更改观演标记" }
        }) { journal=it.first; notice=it.second }
    }
    fun acceptMap(open: () -> Unit) {
        transfer("未能保存地图选择，请稍后重试。", { mapConsent.accept() }) {
            mapAllowed = true
            open()
        }
    }
    private fun forgetMap() {
        if (!mapAllowed) return
        mapAllowed = false
        if (!revokeMapSdk(getApplication())) notice="已关闭地图，请重新启动应用以完成撤回。"
    }
    fun revokeMap() {
        transfer("未能撤回地图同意，请稍后重试。", { mapConsent.clear() }) { forgetMap() }
    }
    fun reset() {
        val fresh=Journal()
        transfer("重置未完成，请重新打开应用检查本机数据。", {
            persist(fresh); clean(fresh); val ok=stage.deleteRecursively() && share.deleteRecursively()
            val cleared = runCatching { mapConsent.clear() }.isSuccess
            cleared && ok && vault.listFiles().isNullOrEmpty()
        }) { ok ->
            journal=fresh; incoming=emptyList(); editing=null; draft=null; clearTransfer(); catalog.auto(false)
            notice=if(ok) "已清空本机日记和私有素材。" else "日记已清空，仍有文件待清理，请重新执行重置。"
            forgetMap()
        }
    }
}
