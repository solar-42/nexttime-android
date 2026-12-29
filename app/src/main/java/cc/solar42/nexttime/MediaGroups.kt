package cc.solar42.nexttime

import org.json.JSONObject

internal enum class MediaFilter(val label:String) { All("全部"), Photo("照片"), Video("视频"), Pending("未关联") }
internal data class MediaGroup(val memory:Memory?,val assets:List<JSONObject>)

// A shelf row stays on disk when attached. Hide it from the inbox, but keep
// every active performance that uses it. Trash is not a source of suggestions.
internal fun Journal.pendingAssets():List<JSONObject> {
    val rows=shelf.filterNot { it.optBoolean("ignored") }
    if(rows.isEmpty()) return emptyList()
    val used=memories.asSequence().flatMap { it.assets }.map { it.hash }.toSet()
    return rows.map { it.asset }.filterNot { it.hash in used }.distinctBy { it.hash }
}

internal fun Journal.mediaGroups(filter:MediaFilter):List<MediaGroup> = buildList {
    fun group(memory:Memory?,items:List<JSONObject>) {
        val visible=items.filter { when(filter) {
            MediaFilter.Photo -> it.optString("kind")=="photo"
            MediaFilter.Video -> it.optString("kind")=="video"
            else -> true
        } }.distinctBy { it.hash }
        if(visible.isNotEmpty()) add(MediaGroup(memory,visible))
    }
    group(null,pendingAssets())
    if(filter==MediaFilter.Pending) return@buildList
    for(m in active.sortedWith(compareByDescending<Memory> { it.date }.thenByDescending { it.created })) {
        if(m.extra=="{}") continue
        val details=m.details()
        val byId=details.list("assets").associateBy { it.uid }
        val usages=details.list("pendingMedia")+details.list("fragments").flatMap { it.list("media") }
        group(m,usages.mapNotNull { byId[it.getString("assetId")] })
    }
}
