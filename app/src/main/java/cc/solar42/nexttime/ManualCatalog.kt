package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject

// A manual snapshot has no release cursor. Namespace its local keys, even when
// an imported file uses the same dataset and UUIDs as the official mirror.
data class ManualCatalog(val raw:String) {
    private val part by lazy { JSONObject(raw) }
    val dataset get()=part.value("datasetId")
    val digest get()=part.value("recordSetSha256")
    val rows by lazy { part.rows("records") }
    private val media by lazy { rows.filter { it.value("kind")=="media" }.associateBy { it.uid } }
    fun pictures(show:Show):List<JSONObject> {
        if(media.isEmpty()) return emptyList()
        val event=JSONObject(show.baseline).getJSONObject("data")
        return event.list("media").sortedByDescending { it.value("mediaId")==event.value("coverMediaId") }.mapNotNull { use ->
            val row=media.getValue(use.value("mediaId")); val data=row.getJSONObject("data")
            if(data.value("availability")!="hosted") return@mapNotNull null
            val variants=data.rows("files"); val image=variants.find { it.value("role")=="display" } ?: variants.first()
            obj("id" to row.uid,"kind" to "photo","name" to data.value("title"),"blobSha256" to image.value("sha256"),"bytes" to image.getLong("bytes"),"mimeType" to image.value("mimeType"))
        }
    }
    val shows by lazy {
        val titles=rows.associate { it.uid to it.optJSONObject("data")?.let { d -> d.value("name").ifBlank { d.value("title") } }.orEmpty() }
        projectShows(rows,0).map { s ->
            val record=JSONObject(s.baseline); val d=record.getJSONObject("data")
            val names=d.getJSONArray("artistIds")
            val artists=List(names.length()) { titles.getValue(names.getString(it)).also { name -> require(name.isNotBlank()) } }
            val fields=eventFields(Memory(title=s.title,date=s.date,city=if(s.online) "" else s.city,venue=s.venue),record)
            fields.put("artistNames",JSONArray(artists))
            val entries=d.rows("setlist").associateBy { it.uid }
            val tracks=fields.rows("setlist").sortedBy { it.getInt("position") }.map { song ->
                val ids=entries.getValue(song.uid).optJSONArray("performerIds") ?: JSONArray()
                song.put("performerNames",JSONArray(List(ids.length()) { titles.getValue(ids.getString(it)) }))
                val parts=song.rows("parts").map { part ->
                    val title=part.value("title").ifBlank { part.value("titleText") }.ifBlank { titles[part.value("songId")] ?: "曲名待考" }
                    obj("songId" to part.opt("songId"),"title" to title,"recordingId" to part.opt("recordingId"))
                }
                song.put("parts",JSONArray(parts))
                parts.joinToString(" / ") { it.value("title") }
            }
            require(s.title.isNotBlank() && s.title.length<=256 && s.city.length<=100 && s.venue.length<=256 && validDate(s.date))
            s.copy(id="local:$dataset:${s.id}",artist=artists.joinToString(" / "),songs=tracks,manualFields=canonical(fields))
        }
    }
    val files by lazy {
        val entries=sortedMapOf<String,JSONObject>()
        for(row in rows.filter { it.value("kind")=="media" }) for(f in row.getJSONObject("data").rows("files")) {
            val hash=f.value("sha256"); val mime=f.value("mimeType"); val n=f.getLong("bytes")
            require(hash.matches(Regex("[0-9a-f]{64}")) && mime in setOf("image/jpeg","image/png","image/webp") && n in 1..2147483648L)
            val w=f.getLong("width"); val h=f.getLong("height"); require(w in 1L..40000000L && h in 1L..40000000L/w)
            val entry=obj("partition" to "public","sha256" to hash,"mimeType" to mime,"bytes" to n)
            val prior=entries.put(hash,entry); require(prior==null || canonical(prior)==canonical(entry))
        }
        entries.values.toList()
    }
    fun verify() {
        require(part.value("format")=="nexttime.public-partition" && part.getInt("schemaVersion")==1 && part.value("coverage")=="full")
        require(dataset.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}")))
        val records=linkedMapOf<String,String>(); var last=""
        for(row in rows) {
            checkId(row.uid); require(row.uid>last && row.getInt("revision")>0); last=row.uid
            records[last]=canonical(row)
        }
        Mirror(0,digest,records)
        shows.forEach { it.videos; it.draft(); pictures(it) }
        files
    }
}

internal fun Journal.install(catalog:ManualCatalog,replace:Boolean):Journal {
    val old=manual.find { it.dataset==catalog.dataset }
    if(old!=null && (!replace || old.digest==catalog.digest)) return this
    return copy(manual=manual.filterNot { it.dataset==catalog.dataset }+catalog)
}
