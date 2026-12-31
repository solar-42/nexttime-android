package cc.solar42.nexttime

import org.json.JSONObject
import java.util.Locale

data class VenuePoint(val latitude: Double, val longitude: Double, val system: String)

// Bad or approximate coordinates must never make an otherwise valid show disappear.
fun venuePoint(location: JSONObject): VenuePoint? {
    if (location.optString("mode") != "physical") return null
    val raw = location.optJSONObject("coordinates") ?: return null
    if (raw.optString("precision") != "venue") return null
    val lat = (raw.opt("latitude") as? Number)?.toDouble() ?: return null
    val lon = (raw.opt("longitude") as? Number)?.toDouble() ?: return null
    val system = raw.optString("system")
    when (system) {
        "GCJ02" -> if (lat !in 0.8293..55.8271 || lon !in 72.004..137.8347) return null
        "WGS84" -> if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        else -> return null
    }
    return VenuePoint(lat,lon,system)
}

data class MapEvent(val id: String, val title: String, val date: String, val venue: String, val point: VenuePoint)
data class VenueMarker(val point: VenuePoint, val count: Int)
data class VenueGroup(val events: List<MapEvent>) {
    val marker = VenueMarker(events.first().point,events.size)
    val venues = events.map { it.venue }.distinct()
    val name = if (venues.size > 1) "此处的 ${venues.size} 个场馆" else venues.single().ifBlank { "场馆" }
}
data class Pins(val groups: List<VenueGroup>, val missing: Int) {
    val venueCount = groups.sumOf { it.venues.size }
}

private fun groupPins(total: Int, events: List<MapEvent>): Pins {
    val groups = events.groupBy {
        val p = it.point
        // Same precision as iOS, but don't merge different source coordinate systems.
        // One tappable marker even when two venue names share a location.
        p.system to String.format(Locale.ROOT,"%.4f/%.4f",p.latitude,p.longitude)
    }.values.map(::VenueGroup)
    return Pins(groups, total - events.size)
}

fun catalogPins(results: List<Show>) = groupPins(results.size, results.mapNotNull { show ->
    if (show.online || show.point == null) null
    else MapEvent(show.id,show.title,show.date,show.venue,show.point)
})

fun visitPins(visits: List<Memory>, shows: List<Show>): Pins {
    val sources = shows.associateBy { it.id }
    return groupPins(visits.size, visits.mapNotNull { m ->
        val pinned=m.details().optJSONObject("baseline")?.getJSONObject("data")?.getJSONObject("location")
        if(pinned!=null) {
            if(pinned.value("city")!=m.city || pinned.value("venue")!=m.venue || pinned.value("mode")=="online") return@mapNotNull null
            return@mapNotNull venuePoint(pinned)?.let { MapEvent(m.id,m.title,m.date,m.venue,it) }
        }
        val s = sources[m.visitKey] ?: return@mapNotNull null
        if (s.online || s.point == null || s.city != m.city || s.venue != m.venue) null
        else MapEvent(m.id,m.title,m.date,m.venue,s.point)
    })
}
