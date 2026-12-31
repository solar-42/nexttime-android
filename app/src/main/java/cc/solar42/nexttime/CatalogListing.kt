package cc.solar42.nexttime

// Display identity only. Never store it in place of an archive or memory binding.
private const val manualPrefix="local:fddm:"
private val eventUUID=Regex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
internal fun showKey(id:String):String {
    if(!id.startsWith(manualPrefix)) return id
    return id.removePrefix(manualPrefix).takeIf(eventUUID::matches) ?: id
}
internal val Memory.visitKey get()=if(eventId.isEmpty()) "memory:$id" else showKey(eventId)
internal class CatalogListing(rows:List<Show>) {
    private val raw=rows.associateBy { it.id }
    val shows=rows.filter { row -> val key=showKey(row.id); row.id==key || key !in raw }.sortedByDescending { it.date }
    fun find(id:String):Show? {
        val key=showKey(id)
        return raw[key] ?: raw["$manualPrefix$key"]?.takeIf { eventUUID.matches(key) }
    }
    fun localCopy(id:String):Show? {
        val key=showKey(id)
        return if(key in raw && eventUUID.matches(key)) raw["$manualPrefix$key"] else null
    }
}
internal fun Show.isFavorite(favorites:Set<String>):Boolean {
    val key=showKey(id)
    return key in favorites || (eventUUID.matches(key) && "$manualPrefix$key" in favorites)
}
internal fun Journal.toggleFavorite(show:Show):Journal {
    val key=showKey(show.id)
    return copy(favorites=if(show.isFavorite(favorites)) favorites.filterNot { showKey(it)==key }.toSet() else favorites+show.id)
}
internal fun Journal.forShow(id:String)=active.filter { it.visitKey==showKey(id) }.sortedBy { it.eventId!=it.visitKey }
