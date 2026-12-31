package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject

// target is a local memory ID, never a claim that the sender attended on our behalf.
data class Letter(val sender:String,val item:Memory,val target:String="")
// RC04 stored scope, but did not store extent separately.
internal val Memory.inboxKey:String get() {
    val x=details()
    return if(x.value("extent")=="fragments" || x.value("scope")=="fragments") "$id:fragments" else id
}
internal fun Letter.canUpdate(m:Memory,author:String) = sender.isNotEmpty() && sender==author &&
    item.inboxKey==m.id && m.inboxKey==m.id && item.revision!=m.revision

data class Library(val sender:String,val items:List<Memory>,val scope:String="library_export",
                   val catalog:ManualCatalog?=null,val bindings:Map<String,String> = emptyMap()) {
    fun author(m:Memory)=m.details().value("writer").ifEmpty { sender }
    fun mine(m:Memory)=scope=="library_export" && author(m)==sender && m.details().value("extent")!="fragments"
}

fun Journal.accept(plan:Library,restore:Boolean,replace:Set<String> = emptySet()):Journal {
    if(restore && (plan.scope!="library_export" || plan.items.none(plan::mine))) return this
    val records=memories.associateBy { it.id }.toMutableMap()
    val events=memories.associateBy { it.localEvent }.toMutableMap()
    val refs=memories.filter { it.eventId.isNotEmpty() }.associateBy { it.eventId }.toMutableMap()
    val fragments=memories.flatMap { it.fragments }.mapTo(mutableSetOf()) { it.uid }
    bin.mapNotNullTo(fragments) { it.optJSONObject("fragment")?.uid }
    val letters=inbox.associateBy { it.item.inboxKey }.toMutableMap()
    // Compare the complete retained asset, not just its file hash. Do not modify
    // the live journal if even one incoming ID names different content.
    val assets by lazy {
        val map=mutableMapOf<String,JSONObject>()
        fun retain(a:JSONObject) { map[a.uid]=a }
        memories.forEach { it.assets.forEach(::retain) }
        shelf.forEach { retain(it.asset) }
        bin.forEach { row ->
            row.list("assets").forEach(::retain)
            if(row.value("kind")=="shelf") retain(row.getJSONObject("row").asset)
        }
        map
    }
    val mine=if(restore) plan.items.filter(plan::mine) else emptyList()
    val owned=mine.mapTo(mutableSetOf()) { it.id }
    for(m in mine) {
        if(m.id in records || m.localEvent in events || m.eventId in refs || m.fragments.any { it.uid in fragments }) continue
        if("${m.id}:fragments" in letters || (m.id in letters && letters[m.id]!=Letter(plan.sender,m))) continue
        for(asset in m.assets) {
            val old=assets.put(asset.uid,asset)
            support(old==null || canonical(old)==canonical(asset),"本机同一素材已有其他版本，无法恢复。未更改任何回忆。")
        }
        letters.remove(m.id); records[m.id]=m; events[m.localEvent]=m
        if(m.eventId.isNotEmpty()) refs[m.eventId]=m
        m.fragments.mapTo(fragments) { it.uid }
    }
    val byShow=records.values.filter { it.eventId.isNotEmpty() && it.deletedAt==0L }.groupBy { it.visitKey }
    for(m in plan.items) {
        if(m.id in owned || m.id in records) continue
        val key=m.inboxKey; val prior=letters[key]; val sender=plan.author(m)
        if(prior!=null && (restore || m.id !in replace || !prior.canUpdate(m,sender))) continue
        val linked=events[plan.bindings[m.id]] ?: events[m.localEvent] ?: byShow[m.visitKey]?.singleOrNull()
        letters[key]=Letter(sender,m,prior?.target ?: linked?.takeIf { it.deletedAt==0L }?.id.orEmpty())
    }
    return copy(memories=records.values.toList(),inbox=letters.values.toList(),
        owner=if(memories.isEmpty() && inbox.isEmpty() && records.isNotEmpty() && shelf.isEmpty() && bin.isEmpty() && settings().list("videos").isEmpty()) plan.sender else owner)
}

internal fun Journal.selectedLetters(selected:List<Memory>,all:Boolean):List<Letter> {
    val ids=selected.mapTo(mutableSetOf()) { it.id }
    return inbox.filter { it.sender.isNotEmpty() && (all || it.target in ids) }
}

internal fun Letter.newTarget()=Memory(title=item.title,date=item.date,city=item.city,venue=item.venue).editDetails {
    item.details().optJSONObject("fields")?.let { put("fields",it) }
}
internal fun Journal.adopt(letter:Letter,target:Memory,fragment:String="",asset:String=""):Journal {
    require(letter in inbox && (fragment.isEmpty() || asset.isEmpty()))
    require(memories.none { it.id==target.id && it!=target } && target.deletedAt==0L)
    val x=letter.item.details(); val assets=x.list("assets").associateBy { it.uid }
    val now=timestamp(); val copies=mutableListOf<JSONObject>()
    fun credits(raw:JSONObject):JSONArray {
        val refs=raw.rows("attribution")
        if(letter.sender.isEmpty()) return JSONArray(refs)
        val source=obj("authorId" to letter.sender,"objectId" to raw.uid,"revisionId" to raw.value("revisionId"),
            "description" to "来自 ${x.value("author").ifBlank { "NextTime 用户" }} 的回忆","url" to null)
        return JSONArray(refs+source)
    }
    fun copyAsset(id:String):JSONObject {
        val raw=assets.getValue(id)
        val copy=JSONObject(raw.toString()).put("id",newId()).put("revisionId",newId()).put("authorId",owner)
            .put("publicSource",JSONObject.NULL).put("attribution",credits(raw)).put("createdAt",now).put("updatedAt",now).put("occurredAt",unknownTime())
        copies+=copy
        return usage(copy)
    }
    var row=target
    if(fragment.isNotEmpty() || asset.isNotEmpty()) {
        val clips=target.fragments.toMutableList()
        if(fragment.isNotEmpty()) {
            val raw=x.rows("fragments").single { it.uid==fragment }
            val uses=raw.rows("media").map { copyAsset(it.value("assetId")).put("caption",it.value("caption")) }
            clips+=JSONObject(raw.toString()).put("id",newId()).put("revisionId",newId()).put("createdAt",now).put("updatedAt",now)
                .put("attribution",credits(raw)).put("media",JSONArray(uses)).put("coverAssetId",JSONObject.NULL)
        } else row=row.editDetails { put("pendingMedia",JSONArray(list("pendingMedia")+copyAsset(asset))) }
        row=row.withClips(clips,copies).copy(organized=false)
    }
    val updated=if(row in memories) this else save(row)
    return updated.copy(inbox=inbox.map { if(it==letter) it.copy(target=row.id) else it })
}
