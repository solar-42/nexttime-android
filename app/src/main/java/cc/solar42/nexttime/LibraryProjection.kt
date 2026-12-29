package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject

internal fun emptyLibrary(owner:String)=obj("format" to "nexttime.private-partition","schemaVersion" to 1,
    "exporterId" to owner,"scope" to "library_export","rootEventIds" to JSONArray(),
    "content" to obj("format" to "nexttime.content","schemaVersion" to 2).apply {
        for(k in listOf("events","authors","assets","memories","eventBindings","overrides","publicSnapshots")) put(k,JSONArray())
    })

// Rebuild a single received slice, never attach the sender's whole original package.
private fun Letter.slice():Pair<JSONObject,JSONObject> {
    val x=item.details(); val baseline=x.optJSONObject("baseline")
    val ref=baseline?.let { obj("recordId" to it.uid,"revision" to it.getInt("revision"),"datasetId" to "fddm",
        "releaseVersion" to x.getInt("release"),"recordSha256" to canonical(it).toByteArray().sha256()) }
    val event=obj("id" to item.localEvent,"revisionId" to item.eventRevision,"authorId" to x.value("eventWriter").ifBlank { sender },
        "fields" to x.getJSONObject("fields"),"publicRef" to ref,"publicMedia" to x.getJSONArray("publicMedia"),"coverAssetId" to x.get("publicCover"),
        "createdAt" to x.get("eventCreated"),"updatedAt" to x.get("eventUpdated"))
    val extent=x.value("extent").ifEmpty { if(x.value("scope")=="fragments") "fragments" else "full" }
    val memory=obj("id" to item.id,"revisionId" to item.revision,"eventId" to item.localEvent,"authorId" to sender,
        "createdAt" to item.created,"updatedAt" to item.updated,"extent" to extent,"derivedFromRevisionId" to x.opt("derivedFromRevisionId"),
        "note" to item.note.ifEmpty { null },"flags" to if(extent=="fragments") null else obj("wish" to item.wish,
            "organized" to item.organized,"offline" to item.offline,"online" to item.online))
    for(k in listOf("fragments","pendingMedia","personalTitle","coverAssetId","attribution")) memory.put(k,x.get(k))
    return event to memory
}

internal fun finishProjection(part:JSONObject,j:Journal,selected:List<Memory>,letters:List<Letter>,media:Boolean,notes:Boolean) {
    val body=part.getJSONObject("content")
    val authors=body.rows("authors").associateBy { it.uid }.toMutableMap()
    val events=body.rows("events").associateBy { it.uid }.toMutableMap()
    val memories=body.rows("memories").toMutableList()
    val files=body.rows("assets").associateBy { it.uid }.toMutableMap()
    val snapshots=body.rows("publicSnapshots").associateBy { canonical(it.getJSONObject("reference")) }.toMutableMap()
    val targets=selected.associate { it.id to it.localEvent }
    fun add(map:MutableMap<String,JSONObject>,value:JSONObject,key:String=value.uid) {
        val old=map.put(key,value)
        support(old==null || canonical(old)==canonical(value),"同一标识有不同版本，请分批导出或关闭「包含收到的回忆」。")
    }
    fun names(x:JSONObject) {
        for(a in x.list("credits")) if(a.uid!=j.owner) authors.putIfAbsent(a.uid,a)
    }
    for(m in selected) names(m.details())
    val memoryIds=memories.mapTo(mutableSetOf()) { it.uid }
    for(l in letters) {
        support(memoryIds.add(l.item.id),"同一回忆含多个收件版本，请分批导出或关闭「包含收到的回忆」。")
        support(l in j.inbox && l.sender.isNotEmpty() && l.sender!=j.owner,"收件与本人身份重合，请关闭「包含收到的回忆」。")
        val x=l.item.details(); val (event,memory)=l.slice()
        names(x); authors[l.sender]=obj("id" to l.sender,"displayName" to x.value("author"))
        add(events,event); memories+=memory
        for(a in x.rows("assets")) add(files,a)
        val ref=event.optJSONObject("publicRef")
        if(ref!=null) add(snapshots,obj("reference" to ref,"record" to x.get("baseline")),canonical(ref))
        for(s in x.list("otherSnapshots")) add(snapshots,s,canonical(s.getJSONObject("reference")))
        targets[l.target]?.let { body.getJSONArray("eventBindings").put(obj("memoryId" to l.item.id,"eventId" to it,"authorId" to j.owner)) }
    }
    if(!media) for(e in events.values) e.put("publicMedia",JSONArray()).put("coverAssetId",JSONObject.NULL)
    for(m in memories) {
        var changed=false
        if(!notes && !m.isNull("note")) { m.put("note",JSONObject.NULL); changed=true }
        if(!media) {
            if(m.rows("pendingMedia").isNotEmpty()) changed=true
            m.put("pendingMedia",JSONArray()).put("coverAssetId",JSONObject.NULL)
            for(f in m.rows("fragments")) if(f.rows("media").isNotEmpty()) {
                f.put("media",JSONArray()).put("coverAssetId",JSONObject.NULL).put("revisionId",newId()); changed=true
            }
        }
        if(changed) m.put("revisionId",newId())
    }
    if(!media) {
        files.clear()
        val keep=events.values.mapNotNull { it.optJSONObject("publicRef")?.let(::canonical) }.toMutableSet()
        val sources=keep.flatMap { snapshots.getValue(it).getJSONObject("record").list("sources") }.map { it.value("sourceId") }.toSet()
        snapshots.entries.removeAll { (k,v) -> k !in keep && v.getJSONObject("record").uid !in sources }
    }
    val owners=events.values+memories+memories.flatMap { it.rows("fragments") }+files.values
    val required=(owners+owners.flatMap { it.list("attribution") }).map { it.value("authorId") }.filter { it.isNotEmpty() }.distinct()
    val names=required.map { authors[it] ?: obj("id" to it,"displayName" to "NextTime 用户") }
    body.put("authors",JSONArray(names)).put("events",JSONArray(events.values.toList())).put("memories",JSONArray(memories))
        .put("assets",JSONArray(files.values.toList())).put("publicSnapshots",JSONArray(snapshots.values.toList()))
    part.put("rootEventIds",JSONArray(events.keys.toList()))
}
