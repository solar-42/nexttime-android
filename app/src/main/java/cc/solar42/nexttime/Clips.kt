package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

// Immutable journal rows own a canonical, detached copy of the exchange metadata.
// Binary content lives outside the journal, keyed only by its verified digest.
fun Memory.details() = JSONObject(extra)
fun Memory.editDetails(change:JSONObject.()->Unit) = copy(extra=canonical(details().apply(change)))
fun Journal.settings() = JSONObject(desk)
fun Journal.configure(change:JSONObject.()->Unit) = copy(desk=canonical(settings().apply(change)))
fun JSONObject.list(key:String) = if(has(key)) rows(key) else emptyList()
val Memory.fragments get() = details().list("fragments")
val Memory.assets get() = details().list("assets")
val Journal.shelf get() = settings().list("shelf")
val JSONObject.uid get() = getString("id")
val JSONObject.hash get() = getString("blobSha256")
fun unknownTime() = obj("precision" to "unknown","timeZone" to null,"value" to null)
fun usage(asset:JSONObject) = obj("id" to newId(),"assetId" to asset.uid,"caption" to "")
fun clip(title:String,text:String,media:List<JSONObject> = emptyList()):JSONObject {
    val now=timestamp()
    return obj("id" to newId(),"createdAt" to now,"updatedAt" to now,"revisionId" to newId(),
        "title" to title,"text" to text,"stage" to "other","place" to "","occurredAt" to unknownTime(),
        "links" to JSONArray(),"media" to JSONArray(media.map(::usage)),"coverAssetId" to null,"attribution" to JSONArray())
}
fun Memory.withClips(clips:List<JSONObject>,add:List<JSONObject> = emptyList()) = editDetails {
    put("fragments",JSONArray(clips))
    val used=(clips.flatMap { it.rows("media") }+list("pendingMedia")+list("publicMedia")).map { it.getString("assetId") }.toSet()
    put("assets",JSONArray((list("assets")+add).distinctBy { it.uid }.filter { it.uid in used }))
    if (value("coverAssetId") !in used) remove("coverAssetId")
}

data class Video(val url:String,val title:String)
private val videoPattern=Regex("""(?<![a-zA-Z0-9_:/?=&.%-])https?://(?:(?:(?:www|m)\.)?bilibili\.com/video/BV[a-zA-Z0-9]{10}|b23\.tv/[a-zA-Z0-9_-]{1,128})/?(?:\?[^\s。，、！？】<>]*)?(?=$|[\s。，、！？】<>）)\]#])""")
fun parseVideo(text:String):Video? {
    if(text.length>8192 || text.toByteArray().size>8192 || text.split("://").size!=2) return null
    val hit=videoPattern.find(text) ?: return null
    val path=hit.value.substringAfter("://").substringBefore('?').trimEnd('/')
    val query=hit.value.substringAfter('?',"").substringBefore('#')
    val pages=try { query.split('&').filter { URLDecoder.decode(it.substringBefore('='),"UTF-8")=="p" }
        .map { URLDecoder.decode(it.substringAfter('=',""),"UTF-8").toIntOrNull() ?: return null } } catch (_:IllegalArgumentException) { return null }
    if(pages.size>1 || pages.any { it<1 }) return null
    val url=if(path.startsWith("b23.tv/")) "https://$path" else "https://www.bilibili.com/"+path.substringAfter('/')
    val title=shareTitle(text.take(hit.range.first)) ?: VIDEO_PLACEHOLDER
    return Video(url+(pages.singleOrNull()?.takeIf { it>1 }?.let { "?p=$it" } ?: ""),title)
}
fun matchVideo(link:Video,publicIds:List<String>,personalIds:List<String>) =
    if(link.url.startsWith("https://b23.tv/")) null else (publicIds+personalIds).map(::showKey).distinct().singleOrNull()

private fun Memory.hasVideo(video:Video):Boolean {
    val x=details()
    // A manual draft inherits fields from its archive. Only user links survive supersession.
    val fields=if(eventId.startsWith("local:fddm:")) emptyList() else x.optJSONObject("fields")?.list("links").orEmpty()
    return (x.list("links")+fields).any { parseVideo(it.getString("url"))?.url==video.url }
}
internal fun Journal.videoTarget(link:Video,shows:List<Show>):Memory? {
    val public=shows.filter { s -> s.videos.any { it.url==link.url } }
    val personal=active.filter { it.hasVideo(link) }
    val key=matchVideo(link,public.map { it.id },personal.map { it.visitKey }) ?: return null
    val existing=memories.filter { it.visitKey==key }
    return if(existing.isEmpty()) public.singleOrNull()?.draft() else existing.filter { it.deletedAt==0L }.singleOrNull()
}

val JSONObject.asset get() = getJSONObject("asset")
fun Journal.suggestions():Map<String,List<JSONObject>> {
    val byDate=active.filter { it.date.length==10 }.groupBy { it.date }
    val used=memories.flatMap { it.assets }.map { it.hash }.toSet()
    return shelf.filter { !it.optBoolean("ignored") && it.asset.hash !in used && byDate[it.optString("day")]?.size==1 }
        .groupBy({ byDate.getValue(it.getString("day")).single().id },{ it.asset })
}
fun Journal.attach(batch:Map<String,List<JSONObject>>):Journal {
    var result=this; val undo=JSONArray()
    for(m in active) {
        val known=m.assets.map { it.hash }.toSet()
        val add=batch[m.id].orEmpty().distinctBy { it.hash }.filter { it.hash !in known }
        if(add.isEmpty()) continue
        val f=clip("现场","",add)
        result=result.save(m.withClips(m.fragments+f,add))
        undo.put(obj("before" to m.json(),"revision" to result.memories.last().revision))
    }
    return if(undo.length()==0) this else result.configure { put("undo",undo) }
}
fun Journal.undoBatch():Journal {
    val before=settings().list("undo").associate { it.getString("revision") to Memory.read(it.getJSONObject("before")) }
    val rows=memories.map { m -> before[m.revision]?.takeIf { it.id==m.id && m.deletedAt==0L } ?: m }
    return copy(memories=rows).configure { remove("undo") }
}
fun Journal.fileVideo(video:Video,target:Memory?):Journal {
    fun merged(rows:List<JSONObject>):JSONArray {
        val match=rows.find { it.getString("url")==video.url }
        if(match!=null) {
            if(match.getString("title")==VIDEO_PLACEHOLDER) match.put("title",video.title)
            return JSONArray(rows)
        }
        return JSONArray(rows+obj("url" to video.url,"title" to video.title))
    }
    if(target==null) {
        // Long links already passed through videoTarget. A null result must stay pending,
        // even if exactly one of several possible memories has a placeholder title.
        val filed=if(video.url.startsWith("https://b23.tv/")) active.filter { it.hasVideo(video) } else emptyList()
        if(filed.isNotEmpty()) {
            // A previously assigned short link must not create a second pending item.
            val known=filed.singleOrNull() ?: return this
            if(video.title==VIDEO_PLACEHOLDER || known.details().list("links").none {
                it.getString("url")==video.url && it.optString("title")==VIDEO_PLACEHOLDER
            }) return this
            return save(known.editDetails { put("links",merged(list("links"))) })
        }
        return configure { put("videos",merged(list("videos"))) }
    }
    return save(target.editDetails { put("links",merged(list("links"))) }).configure {
        put("videos",JSONArray(list("videos").filter { it.getString("url")!=video.url }))
    }
}
private val digestPattern=Regex("[0-9a-f]{64}")
internal fun Journal.collectMediaHashes():Set<String> = buildSet {
    fun assetRef(a:JSONObject) {
        checkId(a.uid)
        require(digestPattern.matches(a.hash))
        add(a.hash)
    }
    fun inspect(m:Memory) {
        val x=m.details()
        val assets=x.list("assets"); val ids=assets.map { it.uid }.toSet()
        require(ids.size==assets.size)
        assets.forEach(::assetRef)
        val usage=x.list("publicMedia")+x.list("pendingMedia")+x.list("fragments").flatMap { it.rows("media") }
        require(usage.map { it.getString("assetId") }.toSet()==ids)
    }
    memories.forEach(::inspect); inbox.forEach { inspect(it.item) }
    val x=settings()
    manual.forEach { catalog -> catalog.files.forEach { add(it.value("sha256")) } }
    for(row in x.list("bin")) {
        checkId(row.uid); require(row.getLong("deletedAt")>0)
        when(row.value("kind")) {
            "video" -> require(row.getJSONObject("row").value("url").isNotEmpty())
            "shelf" -> assetRef(row.getJSONObject("row").asset)
            "fragment", "use" -> {
                val uses=if(row.has("fragment")) row.getJSONObject("fragment").rows("media") else listOf(row.getJSONObject("use"))
                require(uses.map { it.value("assetId") }.toSet()==row.rows("assets").map { it.uid }.toSet())
                row.rows("assets").forEach(::assetRef)
            }
            else -> error("Unknown deleted item")
        }
    }
    x.list("shelf").forEach { assetRef(it.asset) }
    for(row in x.list("undo")) {
        val before=row.getJSONObject("before"); require(before.get("extra") is String)
        inspect(Memory.read(before))
    }
    for(key in listOf("avatar","banner0","banner1","banner2")) if(x.has(key)) assetRef(x.getJSONObject(key))
}
