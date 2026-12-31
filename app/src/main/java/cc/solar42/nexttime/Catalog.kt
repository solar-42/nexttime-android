package cc.solar42.nexttime

import org.json.JSONObject
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

data class Show(val id: String, val title: String, val date: String, val city: String, val venue: String,
                val artist: String, val online: Boolean = false, val songs: List<String> = emptyList(),
                val category: String = "", val time: String = "", val address: String = "", val point: VenuePoint? = null,
                val baseline: String = "", val version:Int=8, val manualFields:String="") {
    val place get() = if (online) "线上" else city.ifBlank { "位置未知" }
    val searchable = (listOf(title,date,place,venue,artist,category,address) + songs).joinToString("\n")
    internal val videos:List<Video> by lazy {
        if (baseline.isEmpty()) emptyList() else JSONObject(baseline).getJSONObject("data").list("links").mapNotNull { link ->
            parseVideo(link.value("url"))?.copy(title=link.value("label").ifBlank { VIDEO_PLACEHOLDER })
        }
    }
    fun draft() = Memory(eventId=id, title=title,date=date,city=if (online) "" else city,venue=venue,
        extra=when(version) {
            8 -> "{}"
            0 -> canonical(obj("baseline" to JSONObject(baseline),"fields" to JSONObject(manualFields)))
            else -> canonical(obj("baseline" to JSONObject(baseline),"release" to version))
        })
}

data class Filters(val query: String = "", val artist: String = "", val year: String = "",
                   val place: String = "", val favoritesOnly: Boolean = false) {
    fun matches(show: Show, favorites: Set<String>) = (!favoritesOnly || show.isFavorite(favorites)) &&
        (artist.isEmpty() || artist == show.artist) && show.date.startsWith(year) &&
        (place.isEmpty() || place == show.place) && show.searchable.contains(query.trim(), ignoreCase=true)
}

fun ByteArray.sha256() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
private fun JSONObject.text(name: String) = if (isNull(name)) "" else getString(name).trim()

fun readCatalog(read: (String) -> ByteArray): List<Show> {
    fun checked(name: String, ref: JSONObject): ByteArray = read(name).also {
        require(it.size == ref.getInt("bytes") && it.sha256() == ref.getString("sha256"))
    }
    val channel = read("channel")
    require(channel.sha256() == "528d7c76aea2689c97a56ac96ff71c5711d2a2a82ec9fac551a579ec0508b4e1")
    val manifest = JSONObject(checked("manifest",JSONObject(channel.decodeToString()).getJSONObject("manifest")).decodeToString())
    val ref = manifest.getJSONObject("snapshot")
    val raw = GZIPInputStream(checked("snapshot",ref).inputStream()).use { it.readBytes() }
    require(raw.size == ref.getInt("uncompressedBytes"))
    val rows = raw.decodeToString().lineSequence().filter { it.isNotBlank() }.map { JSONObject(it) }.toList()
    require(rows.size == manifest.getInt("activeRecordCount") && rows.distinctBy { it.getString("id") }.size == rows.size)
    return projectShows(rows,8).also { require(it.size==597) }
}

internal fun projectShows(rows:List<JSONObject>,version:Int):List<Show> {
    val artists = rows.filter { it.text("kind") == "artist" }.associate { it.text("id") to it.getJSONObject("data").text("name") }
    return rows.filter { it.text("kind") == "event" }.map { row ->
        val data = row.getJSONObject("data")
        val location = data.getJSONObject("location")
        val time = data.getJSONObject("time")
        val songs = data.optJSONArray("setlist")?.objects().orEmpty().sortedBy { it.getInt("position") }.map { song ->
            song.getJSONArray("parts").objects().joinToString(" / ") { it.text("title") }
        }
        val date = time.text("date")
        val clock = time.text("startsAt").takeIf { it.startsWith(date+"T") && it.length >= 16 }?.substring(11,16).orEmpty()
        Show(row.text("id"),data.text("title"),date,location.text("city"),location.text("venue"),
            artists.getValue(data.getJSONArray("artistIds").getString(0)),location.text("mode")=="online",
            songs,data.text("originalType"),clock,location.text("address"),venuePoint(location),row.toString(),version)
    }.sortedByDescending { it.date }
}
