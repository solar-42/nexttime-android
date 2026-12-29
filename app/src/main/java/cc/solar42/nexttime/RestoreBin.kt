package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject

internal val Journal.bin get()=settings().list("bin")
private fun Journal.withBin(rows:List<JSONObject>)=configure {
    if(rows.isEmpty()) remove("bin") else put("bin",JSONArray(rows))
}
private fun trashRow(kind:String,now:Long,name:String)=obj("id" to newId(),"kind" to kind,"deletedAt" to now,"name" to name)

// Compare only when the user commits an edit, never on preview, undo, or cancellation.
internal fun Journal.saveEdit(next:Memory,now:Long=System.currentTimeMillis()):Journal {
    val old=active.find { it.id==next.id } ?: return save(next)
    if(old.extra==next.extra) return save(next)
    val after=next.fragments.associateBy { it.uid }
    val removed=mutableListOf<JSONObject>()
    val assets=old.assets.associateBy { it.uid }
    fun row(kind:String,uses:List<JSONObject>):JSONObject {
        val ids=uses.map { it.value("assetId") }.distinct()
        return trashRow(kind,now,old.title).put("parent",old.id).put("assets",JSONArray(ids.map(assets::getValue)))
    }
    val moved=(next.details().list("pendingMedia")+after.values.flatMap { it.rows("media") }).mapTo(mutableSetOf()) { it.uid }
    fun removedUses(before:List<JSONObject>,kept:List<JSONObject>,parent:String) {
        val ids=kept.map { it.uid }.toSet()
        for(use in before.filterNot { it.uid in ids || it.uid in moved }) removed+=row("use",listOf(use)).put("use",use).put("fragmentId",parent)
    }
    for(f in old.fragments) {
        val current=after[f.uid]
        if(current==null) removed+=row("fragment",f.rows("media")).put("fragment",f)
        else removedUses(f.rows("media"),current.rows("media"),f.uid)
    }
    removedUses(old.details().list("pendingMedia"),next.details().list("pendingMedia"),"")
    return if(removed.isEmpty()) save(next) else save(next).withBin(bin+removed)
}
internal fun Journal.discardVideo(url:String):Journal {
    val video=settings().list("videos").find { it.value("url")==url } ?: return this
    val row=trashRow("video",System.currentTimeMillis(),video.value("title")).put("row",video)
    return configure { put("videos",JSONArray(list("videos").filterNot { it.value("url")==url })) }.withBin(bin+row)
}
internal fun Journal.discardShelf(hash:String):Journal {
    val item=shelf.find { it.asset.hash==hash } ?: return this
    val row=trashRow("shelf",System.currentTimeMillis(),item.asset.value("name")).put("row",item)
    return configure { put("shelf",JSONArray(list("shelf").filterNot { it.asset.hash==hash })) }.withBin(bin+row)
}
internal fun Journal.erase(id:String)=withBin(bin.filterNot { it.uid==id })
internal fun Journal.eraseMemory(id:String):Journal {
    if(memories.none { it.id==id && it.deletedAt>0 }) return this
    return copy(memories=memories.filterNot { it.id==id },inbox=inbox.map { if(it.target==id) it.copy(target="") else it })
        .withBin(bin.filterNot { it.value("parent")==id })
}
internal fun Journal.purgeBin(now:Long,expired:Set<String>):Journal {
    val rows=bin
    val left=rows.filterNot { now-it.getLong("deletedAt")>=30L*86400000 || it.value("parent") in expired }
    val next=if(expired.isEmpty()) this else copy(inbox=inbox.map { if(it.target in expired) it.copy(target="") else it })
    return if(left.size==rows.size) next else next.withBin(left)
}
internal fun Journal.recoverOrNull(row:JSONObject):Journal? {
    val item=bin.singleOrNull { it.uid==row.uid } ?: return null
    val base=erase(item.uid)
    if(item.value("kind")=="video") {
        val v=item.getJSONObject("row"); val url=v.value("url")
        if(settings().list("videos").any { it.value("url")==url } || active.any { m ->
            val x=m.details(); (x.list("links")+x.optJSONObject("fields")?.list("links").orEmpty()).any { it.value("url")==url }
        }) return null
        return base.configure { put("videos",JSONArray(list("videos")+v)) }
    }
    if(item.value("kind")=="shelf") {
        val entry=item.getJSONObject("row")
        if(shelf.any { it.asset.hash==entry.asset.hash }) return null
        return base.configure { put("shelf",JSONArray(shelf+entry)) }
    }
    val parent=active.find { it.id==item.value("parent") } ?: return null
    val fragments=parent.fragments.toMutableList(); val assets=item.rows("assets")
    val existing=parent.assets.associateBy { it.uid }
    if(assets.any { existing[it.uid]?.hash?.let { hash -> hash!=it.hash }==true }) return null
    var updated=parent.copy(organized=false)
    if(item.value("kind")=="fragment") {
        val f=item.getJSONObject("fragment")
        if(fragments.any { it.uid==f.uid }) return null
        fragments+=f
    } else {
        val use=item.getJSONObject("use")
        val f=fragments.find { it.uid==item.value("fragmentId") }
        if(f==null) {
            val pending=parent.details().list("pendingMedia")
            if(pending.any { it.uid==use.uid }) return null
            updated=updated.editDetails { put("pendingMedia",JSONArray(pending+use)) }
        } else {
            if(f.rows("media").any { it.uid==use.uid }) return null
            f.getJSONArray("media").put(use); f.put("revisionId",newId()).put("updatedAt",timestamp())
        }
    }
    return base.save(updated.withClips(fragments,assets))
}
internal fun Journal.recover(row:JSONObject)=checkNotNull(recoverOrNull(row))
